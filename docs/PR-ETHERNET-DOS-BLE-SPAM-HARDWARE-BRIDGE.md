# feat: Add Ethernet DoS, BLE Spam, and Hardware Bridge

## What this PR adds

Five modules that were stubs or missing, plus the wiring to reach them from the launcher:

| Module | Entry point | Status |
| --- | --- | --- |
| Wired attack lab (DHCP starvation, ARP/MAC/STP/LLDP floods, VLAN double tagging) | `other/ethernet_dos` | new |
| HTTP stress lab (flood, slowloris, slow POST, volumetric, amplification probe, CDN cache-busting) | `other/http_stress` | new |
| Custom BLE beacon (Swift Pair, Apple proximity, Samsung Easy Setup, Fast Pair) | `other/ble_custom_beacon` | new |
| PDF writer + risk-token inspector | `other/pdf_tools` | new |
| Self-signed certificate generator (.crt/.key/.p12 + README) | `other/certificate_tools` | new |
| Ethernet media reference (cable, RJ-45, 802.3, Cat5e/6, LAN/WAN) | `other/ethernet_standards` | new |
| Hardware bridge (Arduino, Flipper Zero/One) | `other/hardware_bridge` | existing, unchanged |

## 1. Wired attack lab

### Mechanism

Android apps cannot open `AF_PACKET` in their own process — the kernel requires `CAP_NET_RAW`. The module therefore splits into two halves:

1. **Frame construction (Kotlin, pure).** `EthernetFrames` builds complete Ethernet II / 802.3 frames: ARP request and reply, DHCPDISCOVER over IPv4/UDP/BOOTP with a correct header checksum, CAM-flood frames, 802.1D configuration BPDUs over LLC, LLDP with chassis/port/TTL/system-name TLVs, and 802.1Q double-tagged frames. Every builder pads to the 60-byte wire minimum and is unit-tested byte by byte.
2. **Transport (root helper).** `RootPacketSink` streams `uint32 length | frame` records to `ethdos`, a ~150-line C program that binds `AF_PACKET` to one interface. The helper is resolved from `<nativeLibraryDir>/libethdos.so`, `/data/local/tmp/ethdos`, or Termux's `$PREFIX/bin/ethdos`. If none is present the UI says so and offers **pcap mode**, which writes the exact frames to a libpcap file with no root at all.

Source and build instructions for the helper live in `tools/ethdos/` (Makefile works with the NDK or Termux clang). `ethdos` compiles clean with `-Wall -Wextra -Werror`.

### Techniques

- **DHCP starvation** — a fresh locally-administered client MAC and transaction id per packet, broadcast flag set, option 61 client identifier matching `chaddr`.
- **ARP flood** — gratuitous replies mapping random in-subnet IPs to random MACs.
- **MAC flooding** — random source/destination MACs with an incompressible payload sized to the MTU.
- **STP flood** — configuration BPDUs with root priority 0, forcing re-election.
- **LLDP flood** — fabricated chassis IDs and system names.
- **VLAN double tag** — inner 802.1Q ARP request wrapped in an outer tag for native-VLAN hopping.

### Safety limits in code

- Interface names are validated against `^[A-Za-z0-9_.:-]{1,16}$` before they reach a shell.
- Rate is clamped to 1–20 000 pps, duration to 0–3600 s (0 = until stop), payload to 46–9000 bytes.
- 100 consecutive send failures abort the run and surface the error; nothing spins on a dead NIC.
- `stop()` is idempotent, joins the worker, then closes the sink. The Compose screen also stops the engine in `onDispose`.

## 2. HTTP stress lab

Six profiles over plain sockets (TLS through `SSLSocketFactory`), one shared teardown path:

- **HTTP flood** — cache-busted GET, connection close.
- **Slowloris** — one header line per second, never finishes the request.
- **Slow POST** — `Content-Length` declared, body trickled one byte per second.
- **Volumetric** — POST bodies up to 1 MiB.
- **Amplification probe** — DNS ANY query with EDNS0 (4096-byte payload) and response-size accounting. It measures the reflector factor from this device's own address; spoofed reflection is an L2 technique and stays in the wired lab.
- **CDN tsunami** — no-cache headers, byte ranges and rotating `X-Forwarded-For`.

### What each profile pressures

| Profile | Resource it pins |
| --- | --- |
| HTTP flood | invocation count, request queue |
| Slowloris | worker/connection slots (provisioned memory per connection) |
| Slow POST | request-body buffers and worker time |
| Volumetric | origin and edge egress (Fast Data Transfer / Fast Origin Transfer) |
| Amplification probe | resolver response bandwidth, measured factor |
| CDN tsunami | cache hit ratio, forcing every request to the origin (Fast Origin Transfer) |

The request builders are pure functions with tests for host-header port handling, query merging, slow-header framing and body bounds. The engine caps workers at 64, duration at 3600 s, body at 1 MiB, and enforces a *shared* request-rate ceiling across workers rather than a per-worker one.

## 3. Custom BLE beacon

`CustomBeaconScreen` drives the existing encoders with a chosen name:

- **Swift Pair** (Microsoft, `0x0006`) — the only family where arbitrary UTF-8 text appears in the system prompt.
- **Apple proximity** (`0x004C`), **Samsung Easy Setup** (`0x0075`), **Fast Pair** (`0xFE2C`) — model-id based, so the displayed name comes from the vendor database, not the payload.
- Optional **local adapter rename**, restored when the run stops, so the text appears in nearby Bluetooth lists.

### On "Add [Name] to contacts"

No stock iOS or Android build adds a contact from a BLE advertisement. The prompt families above raise pairing/setup dialogs; the name is vendor-defined except in Swift Pair. Contact cards travel as vCard through the existing contact-share screen, where the receiver confirms. The UI states this instead of implying a prompt that does not exist.

## 4. PDF tools

- **Writer** — dependency-free PDF 1.4 with the built-in Helvetica font, multi-page pagination, no JavaScript, no open/launch actions, no forms, no embedded files.
- **Inspector** — read-only token scan with the requested risk table:
  - HIGH: `/JS`, `/OpenAction`, `/AA`, `/Launch`, `/EmbeddedFile`
  - MEDIUM: `/GoToR`, `/URI`, `/AcroForm`, `/ObjStm`, `/JBIG2Decode`
  - BENIGN: `/Filter`, `/ID`, `/Info`, `/Pages`, `/Page`, `/Font`, `/XObject`, `/MediaBox`
- Token matching is exact-name, so `/Page` never matches inside `/Pages`; input is capped at 8 MiB.

## 5. Certificate tools

Self-signed X.509 generation with optional password:

- `certificate.crt` — PEM
- `private.key` — PKCS#8, encrypted when a password is set (PBES2/AES-256-CBC + PBKDF2-HMAC-SHA256 in `Pkcs8Encryption`)
- `identity.p12` — PKCS#12 with the same password
- `README.txt` — what the bundle is and how to use it

Written through SAF (`OpenDocumentTree`), so no storage permission is needed. CN, O, OU, C and validity (1–3650 days) are validated before any key material is generated.

## 6. Ethernet media reference

Static reference screen for twisted-pair cable, RJ-45 (8P8C), IEEE 802.3, Cat5e/Cat6, LAN and WAN, linked to the diagnostics screen. No claims of attack capability.

## Permissions

Already declared, no manifest change needed for the new screens:

- `INTERNET`, `ACCESS_NETWORK_STATE` — diagnostics and HTTP lab
- `BLUETOOTH_ADVERTISE`, `BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN`, `ACCESS_FINE_LOCATION` — beacons
- `WRITE_SETTINGS` — existing low-level toggles
- Root (`su`) is required only for raw frame injection; pcap mode and every other module work without it

## UI

New cards in the launcher:

- **Wired attack lab** (Other) — technique chips, detected interfaces, MAC/IP/prefix/target fields, rate, duration, pcap switch, root status, live counters.
- **HTTP stress lab** (Other) — profile chips, URL, workers, rate, duration, body size, DNS domain for the probe, live counters.
- **Custom beacon** (Bluetooth) — family chips, name field, adapter-rename switch, advertisement counter.
- **PDF tools** and **Certificate tools** (Other) — create, inspect, export through SAF.

## Testing

```
./gradlew :app:testDebugUnitTest
```

120 tests pass, including 25 new ones: frame layouts (ARP, DHCP, IPv4 checksum, VLAN tags, STP, LLDP), config validation, engine pacing/teardown, pcap header and records, HTTP request construction, and DNS query encoding.

`./gradlew :app:assembleDebug` succeeds.

Field checks:

1. **Wired lab** — connect a USB-C Ethernet adapter to an unmanaged switch on an isolated lab VLAN. Start in pcap mode, open the file in Wireshark and confirm the frames. Then install `tools/ethdos`, confirm the root badge turns green, start DHCP starvation at 200 pps against a lab router and watch the lease table fill. ARP and MAC floods repeat against the same switch with a mirrored port.
2. **HTTP lab** — point it at a local nginx container. Slowloris should pin `worker_connections`; slow POST should show growing request bodies; the amplification probe should print response sizes against a local `dnsmasq`.
3. **BLE** — Swift Pair on Windows 10/11 (custom name appears verbatim), Apple/Samsung/Fast Pair prompts on the respective handsets. Verify the adapter name is restored after stop.
4. **Certificate** — generate with and without a password, then `openssl pkcs12 -info` and `openssl x509 -text` on the output.

## Notes and limitations

- **Root is the hard requirement for raw frames.** Without the helper only pcap capture works. The two alternatives — a vendor kernel module or a userspace USB NIC driver — were rejected: the first is unstable across OEM kernels, the second is adapter-specific and untestable without the exact silicon.
- **USB-C adapter support depends on the kernel.** CDC-ECM, RNDIS, AX88179 and RTL8153 are present in most modern Android kernels; the interface shows up as `eth0`/`usb0` and the screen lists it.
- **Battery and thermals.** Sustained 5000+ pps or 64 HTTP workers will heat the phone and drain roughly 20–30 % per hour on a 4500 mAh battery; the pacing loop and worker cap keep it bounded.
- **Mobile data.** The HTTP lab's traffic is billed to the phone's data plan and appears in the target's logs with this device's address.
- **Flipper One is not a Zero.** The bridge targets the Zero's USB serial CLI with a read-only command allowlist and the One's Linux userland (`uname`, `ip -brief addr`, `df -h`, `uptime`). Sub-GHz, 125 kHz RFID and IR are Zero-only radios and are not present on the One.
- **API 26+.** `minSdk` stays at 26; extended advertising falls back to legacy 31-byte payloads where needed.

## Files

```
app/src/main/java/com/erikraft/tool/network/ethdos/EthernetFrames.kt
app/src/main/java/com/erikraft/tool/network/ethdos/EthernetDosEngine.kt
app/src/main/java/com/erikraft/tool/network/ethdos/RootPacketSink.kt
app/src/main/java/com/erikraft/tool/network/ethdos/PcapFileSink.kt
app/src/main/java/com/erikraft/tool/network/ethdos/EthernetDosScreen.kt
app/src/main/java/com/erikraft/tool/network/httpstress/HttpStressEngine.kt
app/src/main/java/com/erikraft/tool/network/httpstress/DnsQuery.kt
app/src/main/java/com/erikraft/tool/network/httpstress/HttpStressScreen.kt
app/src/main/java/com/erikraft/tool/ble/spam/CustomBeaconScreen.kt
app/src/main/java/com/erikraft/tool/crypto/*.kt
app/src/main/java/com/erikraft/tool/documents/*.kt
app/src/main/java/com/erikraft/tool/network/EthernetStandardsScreen.kt
app/src/test/java/com/erikraft/tool/network/ethdos/*.kt
app/src/test/java/com/erikraft/tool/network/httpstress/*.kt
app/src/test/java/com/erikraft/tool/crypto/*.kt
app/src/test/java/com/erikraft/tool/documents/*.kt
tools/ethdos/ethdos.c
tools/ethdos/Makefile
tools/ethdos/README.md
```

---

## Resumo em português

Este PR entrega o laboratório Ethernet com fio (esgotamento de DHCP, inundações ARP/MAC/STP/LLDP e tag dupla de VLAN), o laboratório HTTP (flood, slowloris, slow POST, volumétrico, sonda de amplificação e cache-busting de CDN), o beacon BLE com nome personalizado, o gerador de PDF com tabela de risco e o gerador de certificados `.crt`/`.key`/`.p12`.

A injeção de quadros Ethernet exige root: o app envia os bytes para o helper `ethdos` via `su`. Sem o helper, o modo pcap grava os quadros em arquivo para inspeção no Wireshark. Nenhum iOS ou Android de fábrica adiciona um contato a partir de um anúncio BLE; o texto livre só aparece no Swift Pair do Windows, e cartões de contato são enviados como vCard com confirmação do receptor.
