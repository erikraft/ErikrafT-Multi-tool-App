/*
 * ethdos — frame injector for the ErikrafT Multi-tool wired lab.
 *
 * Reads length-prefixed Ethernet frames from stdin and transmits them on one interface.
 * This is the piece that needs CAP_NET_RAW: Android apps cannot open AF_PACKET in their own
 * process, so the app streams frames here through `su`.
 *
 * Wire format on stdin: 4-byte big-endian length, then that many frame bytes.
 * Diagnostics go to stderr as "STAT <sent> <failed>" and "DONE <sent> <failed>" on exit.
 */
#define _GNU_SOURCE
#include <arpa/inet.h>
#include <errno.h>
#include <linux/if_packet.h>
#include <net/ethernet.h>
#include <net/if.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <unistd.h>

#define MAX_FRAME 9216
#define STAT_EVERY 1000

static volatile sig_atomic_t g_stop = 0;

static void on_signal(int signo) {
    (void)signo;
    g_stop = 1;
}

static int read_exact(int fd, void *buffer, size_t length) {
    uint8_t *cursor = buffer;
    size_t done = 0;
    while (done < length) {
        ssize_t got = read(fd, cursor + done, length - done);
        if (got == 0) return 0;
        if (got < 0) {
            if (errno == EINTR) continue;
            return -1;
        }
        done += (size_t)got;
    }
    return 1;
}

static void usage(const char *program) {
    fprintf(stderr, "usage: %s --iface NAME [--mtu BYTES]\n", program);
}

int main(int argc, char **argv) {
    const char *iface = NULL;
    int mtu = 1500;
    for (int i = 1; i < argc; i++) {
        if (strcmp(argv[i], "--iface") == 0 && i + 1 < argc) {
            iface = argv[++i];
        } else if (strcmp(argv[i], "--mtu") == 0 && i + 1 < argc) {
            mtu = atoi(argv[++i]);
        } else {
            usage(argv[0]);
            return 2;
        }
    }
    if (iface == NULL || mtu < 64 || mtu > MAX_FRAME) {
        usage(argv[0]);
        return 2;
    }

    unsigned int index = if_nametoindex(iface);
    if (index == 0) {
        fprintf(stderr, "no such interface: %s\n", iface);
        return 2;
    }

    int fd = socket(AF_PACKET, SOCK_RAW, htons(ETH_P_ALL));
    if (fd < 0) {
        fprintf(stderr, "socket: %s\n", strerror(errno));
        return 1;
    }
    int send_buffer = 4 * 1024 * 1024;
    if (setsockopt(fd, SOL_SOCKET, SO_SNDBUF, &send_buffer, sizeof(send_buffer)) != 0) {
        fprintf(stderr, "warning: SO_SNDBUF: %s\n", strerror(errno));
    }

    struct sockaddr_ll destination;
    memset(&destination, 0, sizeof(destination));
    destination.sll_family = AF_PACKET;
    destination.sll_protocol = htons(ETH_P_ALL);
    destination.sll_ifindex = (int)index;

    struct sigaction action;
    memset(&action, 0, sizeof(action));
    action.sa_handler = on_signal;
    sigaction(SIGINT, &action, NULL);
    sigaction(SIGTERM, &action, NULL);
    signal(SIGPIPE, SIG_IGN);

    uint64_t sent = 0;
    uint64_t failed = 0;
    uint8_t frame[MAX_FRAME];

    while (!g_stop) {
        uint32_t length_be = 0;
        int status = read_exact(STDIN_FILENO, &length_be, sizeof(length_be));
        if (status == 0) break;
        if (status < 0) {
            fprintf(stderr, "stdin: %s\n", strerror(errno));
            failed++;
            break;
        }
        uint32_t length = ntohl(length_be);
        if (length < 14 || length > (uint32_t)(mtu + 14)) {
            fprintf(stderr, "bad frame length %u (mtu %d)\n", length, mtu);
            failed++;
            break;
        }
        status = read_exact(STDIN_FILENO, frame, length);
        if (status <= 0) {
            fprintf(stderr, "short frame on stdin\n");
            failed++;
            break;
        }

        ssize_t written = sendto(fd, frame, length, 0, (struct sockaddr *)&destination, sizeof(destination));
        if (written < 0) {
            if (errno == ENOBUFS || errno == EAGAIN) {
                usleep(500);
                written = sendto(fd, frame, length, 0, (struct sockaddr *)&destination, sizeof(destination));
            }
            if (written < 0) {
                failed++;
                if (failed <= 5) fprintf(stderr, "sendto: %s\n", strerror(errno));
                continue;
            }
        }
        sent++;
        if (sent % STAT_EVERY == 0) {
            fprintf(stderr, "STAT %llu %llu\n", (unsigned long long)sent, (unsigned long long)failed);
            fflush(stderr);
        }
    }

    close(fd);
    fprintf(stderr, "DONE %llu %llu\n", (unsigned long long)sent, (unsigned long long)failed);
    return failed == 0 ? 0 : 1;
}
