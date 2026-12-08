package com.erikraft.desktop.tools.net;

import com.erikraft.desktop.tools.AbstractTool;
import com.erikraft.desktop.tools.Tool;
import com.erikraft.desktop.tools.ToolContext;
import com.erikraft.desktop.tools.ToolRegistry;
import com.erikraft.desktop.ui.Ui;
import java.awt.BorderLayout;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;

/** Networking tools that work offline or against reachable hosts/servers. */
public final class NetTools {
    private NetTools() {}

    public static List<Tool> all() {
        return List.of(
            new PortScannerTool(),
            new PingTool(),
            new DnsTool(),
            new LanScannerTool(),
            new TlsInspectorTool());
    }

    /** TCP connect scanner: bounded, concurrent, reports only open ports. */
    static final class PortScannerTool extends AbstractTool {
        PortScannerTool() {
            super("net.portscan", ToolRegistry.NETWORK, "Port Scanner",
                "Concurrent TCP connect scan of a host and a port range.");
        }

        @Override
        public JComponent build(ToolContext ctx) {
            JPanel root = new JPanel(new BorderLayout(0, 8));
            root.setOpaque(false);
            root.add(header("Host plus a spec like 1-1024,3389,5900. Each open port is a completed TCP handshake."), BorderLayout.NORTH);

            JTextField host = Ui.textField("192.168.0.1");
            JTextField ports = Ui.textField("1-1024");
            JTextField timeout = Ui.textField("300");
            JButton scan = Ui.button("Scan");
            JTextArea out = Ui.outputArea(18);

            JPanel controls = toolbar();
            controls.add(host); host.setColumns(16);
            controls.add(ports); ports.setColumns(14);
            controls.add(Ui.dim("timeout ms")); controls.add(timeout); timeout.setColumns(5);
            controls.add(scan);

            scan.addActionListener(e -> {
                String h = host.getText().trim();
                if (h.isEmpty()) { out.append("Enter a host.\n"); return; }
                List<Integer> targets;
                try {
                    targets = parsePorts(ports.getText());
                } catch (IllegalArgumentException ex) {
                    out.append("Invalid ports: " + ex.getMessage() + "\n");
                    return;
                }
                int t = parseTimeout(timeout.getText());
                out.setText("");
                scan.setEnabled(false);
                long start = System.currentTimeMillis();
                ctx.background(() -> {
                    List<Integer> open = scanPorts(h, targets, t);
                    return open;
                }, open -> {
                    out.append("Open ports on " + h + " (" + open.size() + "):\n");
                    if (open.isEmpty()) out.append("  none\n");
                    for (int p : open) out.append("  " + p + "  " + serviceName(p) + "\n");
                    out.append("\nCompleted in " + (System.currentTimeMillis() - start) + " ms\n");
                    scan.setEnabled(true);
                }, err -> {
                    out.append("Scan failed: " + err.getMessage() + "\n");
                    scan.setEnabled(true);
                });
            });

            JPanel center = new JPanel(new BorderLayout());
            center.setOpaque(false);
            center.add(controls, BorderLayout.NORTH);
            center.add(Ui.scroll(out), BorderLayout.CENTER);
            root.add(center, BorderLayout.CENTER);
            return root;
        }

        private static List<Integer> scanPorts(String host, List<Integer> ports, int timeoutMs) {
            ConcurrentLinkedQueue<Integer> open = new ConcurrentLinkedQueue<>();
            int threads = Math.max(8, Math.min(128, ports.size() / 4 + 8));
            ExecutorService pool = Executors.newFixedThreadPool(threads);
            for (int port : ports) {
                pool.submit(() -> {
                    try (Socket socket = new Socket()) {
                        socket.connect(new InetSocketAddress(host, port), timeoutMs);
                        open.add(port);
                    } catch (IOException ignored) {
                        // closed / filtered
                    }
                });
            }
            pool.shutdown();
            try {
                pool.awaitTermination(Math.max(5, timeoutMs / 1000 * 3), TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            List<Integer> sorted = new ArrayList<>(open);
            sorted.sort(Integer::compareTo);
            return sorted;
        }
    }

    /** Reachability test using ICMP (when permitted) with a TCP fallback on common ports. */
    static final class PingTool extends AbstractTool {
        PingTool() {
            super("net.ping", ToolRegistry.NETWORK, "Host Alive",
                "Checks whether a host answers, alternating ICMP and common TCP ports.");
        }

        @Override
        public JComponent build(ToolContext ctx) {
            JPanel root = new JPanel(new BorderLayout(0, 8));
            root.setOpaque(false);
            root.add(header("An unreachable result can mean a firewall drop, not necessarily a dead host."), BorderLayout.NORTH);
            JTextField host = Ui.textField("example.com");
            JButton go = Ui.button("Check");
            JTextArea out = Ui.outputArea(14);
            JPanel controls = toolbar();
            controls.add(host); host.setColumns(24);
            controls.add(go);
            go.addActionListener(e -> {
                String h = host.getText().trim();
                if (h.isEmpty()) return;
                out.setText("");
                go.setEnabled(false);
                ctx.background(() -> {
                    StringBuilder sb = new StringBuilder();
                    try {
                        InetAddress[] addresses = InetAddress.getAllByName(h);
                        for (InetAddress address : addresses) {
                            sb.append(address.getHostAddress()).append('\n');
                            sb.append("  ICMP/TCP isReachable: ")
                              .append(address.isReachable(1500)).append('\n');
                            int[] ports = {80, 443, 22, 53};
                            for (int port : ports) {
                                try (Socket socket = new Socket()) {
                                    socket.connect(new InetSocketAddress(address, port), 800);
                                    sb.append("  TCP ").append(port).append(": open\n");
                                } catch (IOException ignored) {
                                    sb.append("  TCP ").append(port).append(": closed/filtered\n");
                                }
                            }
                        }
                    } catch (IOException ex) {
                        sb.append("Lookup failed: ").append(ex.getMessage()).append('\n');
                    }
                    return sb.toString();
                }, text -> {
                    out.append(text);
                    go.setEnabled(true);
                }, err -> {
                    out.append("Error: " + err.getMessage() + "\n");
                    go.setEnabled(true);
                });
            });
            JPanel center = new JPanel(new BorderLayout());
            center.setOpaque(false);
            center.add(controls, BorderLayout.NORTH);
            center.add(Ui.scroll(out), BorderLayout.CENTER);
            root.add(center, BorderLayout.CENTER);
            return root;
        }
    }

    /** Forward and reverse DNS lookups. */
    static final class DnsTool extends AbstractTool {
        DnsTool() {
            super("net.dns", ToolRegistry.NETWORK, "DNS Lookup",
                "Resolves names to addresses and addresses back to names.");
        }

        @Override
        public JComponent build(ToolContext ctx) {
            JPanel root = new JPanel(new BorderLayout(0, 8));
            root.setOpaque(false);
            root.add(header("Accepts a hostname or a literal IP address."), BorderLayout.NORTH);
            JTextField query = Ui.textField("example.com");
            JButton go = Ui.button("Resolve");
            JTextArea out = Ui.outputArea(14);
            JPanel controls = toolbar();
            controls.add(query); query.setColumns(28);
            controls.add(go);
            go.addActionListener(e -> {
                String q = query.getText().trim();
                if (q.isEmpty()) return;
                out.setText("");
                go.setEnabled(false);
                ctx.background(() -> {
                    StringBuilder sb = new StringBuilder();
                    try {
                        InetAddress[] addresses = InetAddress.getAllByName(q);
                        for (InetAddress address : addresses) {
                            sb.append(address.getHostAddress())
                              .append("  ←  ").append(address.getCanonicalHostName())
                              .append('\n');
                        }
                    } catch (IOException ex) {
                        sb.append("Lookup failed: ").append(ex.getMessage()).append('\n');
                    }
                    return sb.toString();
                }, text -> { out.append(text); go.setEnabled(true); },
                   err -> { out.append("Error: " + err.getMessage() + "\n"); go.setEnabled(true); });
            });
            JPanel center = new JPanel(new BorderLayout());
            center.setOpaque(false);
            center.add(controls, BorderLayout.NORTH);
            center.add(Ui.scroll(out), BorderLayout.CENTER);
            root.add(center, BorderLayout.CENTER);
            return root;
        }
    }

    /** Sweeps local IPv4 subnets for live hosts. */
    static final class LanScannerTool extends AbstractTool {
        LanScannerTool() {
            super("net.lan", ToolRegistry.NETWORK, "LAN Scanner",
                "Discovers the local /24 subnets and probes each host.");
        }

        @Override
        public JComponent build(ToolContext ctx) {
            JPanel root = new JPanel(new BorderLayout(0, 8));
            root.setOpaque(false);
            root.add(header("Enable the interface you want to scan; a /24 sweep probes up to 254 hosts."), BorderLayout.NORTH);
            JTextField subnet = Ui.textField("auto (e.g. 192.168.1)");
            JButton scan = Ui.button("Scan LAN");
            JTextArea out = Ui.outputArea(16);
            JPanel controls = toolbar();
            controls.add(subnet); subnet.setColumns(20);
            controls.add(scan);
            scan.addActionListener(e -> {
                out.setText("");
                scan.setEnabled(false);
                String requested = subnet.getText().trim();
                ctx.background(() -> {
                    Set<String> prefixes = new LinkedHashSet<>();
                    if (!requested.isEmpty()) {
                        prefixes.add(requested.endsWith(".") ? requested.substring(0, requested.length() - 1) : requested);
                    } else {
                        prefixes.addAll(localSubnets());
                    }
                    StringBuilder sb = new StringBuilder();
                    if (prefixes.isEmpty()) sb.append("No IPv4 interface found.\n");
                    for (String prefix : prefixes) {
                        sb.append("Sweeping ").append(prefix).append(".0/24\n");
                        ExecutorService pool = Executors.newFixedThreadPool(64);
                        ConcurrentLinkedQueue<String> found = new ConcurrentLinkedQueue<>();
                        for (int i = 1; i <= 254; i++) {
                            String ip = prefix + "." + i;
                            pool.submit(() -> {
                                try {
                                    InetAddress address = InetAddress.getByName(ip);
                                    if (address.isReachable(350)) {
                                        found.add(ip + "  " + address.getCanonicalHostName());
                                    }
                                } catch (IOException ignored) {
                                    // host down / filtered
                                }
                            });
                        }
                        pool.shutdown();
                        try { pool.awaitTermination(30, TimeUnit.SECONDS); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
                        List<String> sorted = new ArrayList<>(found);
                        sorted.sort(String::compareTo);
                        if (sorted.isEmpty()) sb.append("  no hosts answered\n");
                        for (String host : sorted) sb.append("  ").append(host).append('\n');
                    }
                    return sb.toString();
                }, text -> { out.append(text); scan.setEnabled(true); },
                   err -> { out.append("Error: " + err.getMessage() + "\n"); scan.setEnabled(true); });
            });
            JPanel center = new JPanel(new BorderLayout());
            center.setOpaque(false);
            center.add(controls, BorderLayout.NORTH);
            center.add(Ui.scroll(out), BorderLayout.CENTER);
            root.add(center, BorderLayout.CENTER);
            return root;
        }
    }

    /** Connects and dumps the TLS certificate chain. */
    static final class TlsInspectorTool extends AbstractTool {
        TlsInspectorTool() {
            super("net.tls", ToolRegistry.NETWORK, "TLS Inspector",
                "Shows the certificate chain and validity of an HTTPS endpoint.");
        }

        @Override
        public JComponent build(ToolContext ctx) {
            JPanel root = new JPanel(new BorderLayout(0, 8));
            root.setOpaque(false);
            root.add(header("Provides independent verification data for the site you are inspecting."), BorderLayout.NORTH);
            JTextField host = Ui.textField("example.com");
            JTextField port = Ui.textField("443");
            JButton go = Ui.button("Inspect");
            JTextArea out = Ui.outputArea(16);
            JPanel controls = toolbar();
            controls.add(host); host.setColumns(20);
            controls.add(port); port.setColumns(5);
            controls.add(go);
            go.addActionListener(e -> {
                String h = host.getText().trim();
                int p = parseTimeout(port.getText());
                if (h.isEmpty()) return;
                out.setText("");
                go.setEnabled(false);
                ctx.background(() -> {
                    StringBuilder sb = new StringBuilder();
                    try (SSLSocket socket = (SSLSocket) SSLSocketFactory.getDefault()
                             .createSocket(h, p <= 0 ? 443 : p)) {
                        socket.startHandshake();
                        java.security.cert.Certificate[] chain = socket.getSession().getPeerCertificates();
                        for (java.security.cert.Certificate cert : chain) {
                            if (cert instanceof X509Certificate x) {
                                sb.append("Subject : ").append(x.getSubjectX500Principal()).append('\n');
                                sb.append("Issuer  : ").append(x.getIssuerX500Principal()).append('\n');
                                sb.append("Serial  : ").append(x.getSerialNumber().toString(16)).append('\n');
                                sb.append("Valid   : ").append(x.getNotBefore()).append(" → ").append(x.getNotAfter()).append('\n');
                                long days = Duration.between(java.time.Instant.now(), x.getNotAfter().toInstant()).toDays();
                                sb.append("Expires in ").append(days).append(days < 0 ? " days (EXPIRED)" : " days").append('\n');
                                try {
                                    sb.append("SANs    : ").append(String.join(", ", x.getSubjectAlternativeNames() == null
                                        ? List.of() : x.getSubjectAlternativeNames().stream()
                                            .map(entry -> String.valueOf(entry.get(1))).toList())).append('\n');
                                } catch (Exception ignored) {
                                    // SANs optional
                                }
                                sb.append('\n');
                            }
                        }
                    } catch (Exception ex) {
                        sb.append("TLS inspection failed: ").append(ex.getMessage()).append('\n');
                    }
                    return sb.toString();
                }, text -> { out.append(text); go.setEnabled(true); },
                   err -> { out.append("Error: " + err.getMessage() + "\n"); go.setEnabled(true); });
            });
            JPanel center = new JPanel(new BorderLayout());
            center.setOpaque(false);
            center.add(controls, BorderLayout.NORTH);
            center.add(Ui.scroll(out), BorderLayout.CENTER);
            root.add(center, BorderLayout.CENTER);
            return root;
        }
    }

    public static List<Integer> parsePorts(String spec) {
        Set<Integer> ports = new LinkedHashSet<>();
        for (String part : spec.split(",")) {
            part = part.trim();
            if (part.isEmpty()) continue;
            if (part.contains("-")) {
                String[] bounds = part.split("-", 2);
                int lo = Integer.parseInt(bounds[0].trim());
                int hi = Integer.parseInt(bounds[1].trim());
                if (lo < 1 || hi > 65535 || lo > hi) throw new IllegalArgumentException(part);
                for (int p = lo; p <= hi; p++) {
                    ports.add(p);
                    if (ports.size() > 5000) throw new IllegalArgumentException("too many ports (limit 5000)");
                }
            } else {
                int p = Integer.parseInt(part);
                if (p < 1 || p > 65535) throw new IllegalArgumentException(part);
                ports.add(p);
            }
        }
        if (ports.isEmpty()) throw new IllegalArgumentException("empty");
        return new ArrayList<>(ports);
    }

    static int parseTimeout(String value) {
        try {
            int t = Integer.parseInt(value.trim());
            return Math.max(50, Math.min(10_000, t));
        } catch (Exception e) {
            return 300;
        }
    }

    static Set<String> localSubnets() {
        Set<String> prefixes = new LinkedHashSet<>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addresses = ni.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress address = addresses.nextElement();
                    if (address instanceof java.net.Inet4Address && !address.isLoopbackAddress()) {
                        String ip = address.getHostAddress();
                        prefixes.add(ip.substring(0, ip.lastIndexOf('.')));
                    }
                }
            }
        } catch (Exception ignored) {
            // no interfaces discovered
        }
        return prefixes;
    }

    static String serviceName(int port) {
        return switch (port) {
            case 21 -> "ftp";
            case 22 -> "ssh";
            case 23 -> "telnet";
            case 25 -> "smtp";
            case 53 -> "dns";
            case 80 -> "http";
            case 110 -> "pop3";
            case 143 -> "imap";
            case 443 -> "https";
            case 445 -> "smb";
            case 3306 -> "mysql";
            case 3389 -> "rdp";
            case 5432 -> "postgres";
            case 5900 -> "vnc";
            case 6379 -> "redis";
            case 8080 -> "http-alt";
            default -> "";
        };
    }
}
