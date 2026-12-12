<p align="center">
  <img src="docs/assets/Open_Graph_Image.jpg" alt="ErikrafT Multi-tool" width="100%">
</p>

# ErikrafT Multi-tool

**An Android-first toolbox for electronics, wireless protocols, hardware diagnostics, and connected-device research.**

ErikrafT Multi-tool is an independent Android project built from the open-source [Dolphy-App](https://github.com/unvoiddd/Dolphy-App). It aims to bring a broad set of practical analysis tools into one app, using the phone's built-in hardware where possible and supported USB accessories where necessary.

The project takes inspiration from compact multi-tool ecosystems such as Flipper Zero, but it is **not a Flipper product** and is not affiliated with Flipper Devices. A phone does not become a universal radio, RFID reader, logic analyzer, or SDR through software alone. Every feature must report its real hardware, Android-version, permission, and privilege requirements.

> **Project status:** version **3.0** (versionCode 30) contains the inherited Dolphy Android application, its existing tools, the on-device security laboratory (NFC Card Lab, MitM Lab and Web Injector), the offline utility modules (SSTV, terminal, downloads and script PDF studio) and the new PDF payload report generator. Reports are rendered by `reportlab` inside the app's bundled Python runtime through Chaquopy, with a dependency-free built-in writer as fallback. Version 3.0 also adds the selectable, looping app theme music, enabled by default. The broader laboratories in the roadmap remain proposals until their hardware backends and compatibility checks exist.

## Product principles

- **Be honest about capabilities.** Separate native phone features, external accessories, and root/kernel-dependent features.
- **Preserve working tools.** New modules should extend the existing application instead of replacing unrelated screens or removing functionality.
- **Design around hardware adapters.** Device discovery, connection lifecycle, capability reporting, and diagnostics should be reusable across modules.
- **Prefer research and diagnostics.** New tools should focus on devices and systems the user owns or is authorized to test.
- **Protect users.** Do not add credential theft, payment/transit-card cloning, unauthorized access, radio jamming, denial-of-service, or unsolicited spam features.
- **Keep the project open.** Preserve upstream attribution, GPL obligations, and the licenses of bundled assets and dependencies.

## Existing tools

The following describes the inherited baseline in this repository. Availability depends on the phone, Android version, permissions, and connected hardware.

| Area | Existing capabilities |
| --- | --- |
| Infrared | Browse remote-control collections, import .ir files, manage custom remotes, and transmit commands through a built-in IR transmitter or a supported USB transmitter. |
| Bluetooth / BLE | Discover nearby devices, inspect advertised data and GATT services, use supported advertising presets/custom payloads, and access device-specific tools where protocols are supported. |
| Nearby BLE chat | Nearby BLE messaging. The inherited chat does not provide application-level message encryption; do not use it for secrets. |
| NFC | Read supported tags, inspect exposed technologies and NDEF records, write or erase compatible writable NDEF tags, keep scan history, and emulate an NFC Forum Type 4 NDEF tag through Android HCE. The fork also ships a card laboratory for manual hex vaults, transport/EMV profiles and a simulated tap-to-pay terminal. |
| HID | Bluetooth keyboard/mouse features and supported scripts. USB gadget behavior requires compatible kernel/device support and may require root. |
| Network | Local-network discovery and diagnostics, supported Wi-Fi utilities, network-camera discovery/RTSP viewing, and IPP/IPPS printer discovery and printing. |
| QR and local pages | Generate supported QR payloads and host local audio pages on the phone's network interface. |
| Media | Cast supported local video through compatible Google Cast, DLNA, or browser receivers. |
| Plugins | Import `.dolphyplugin` or `.erikraftplugin` Python packages and extend the app through the inherited plugin API. |
| USB implants | Manage an O.MG cable over its local WebSocket API (detect, read payload slots, erase sensitive data, self-destruct) and drive HID/BadUSB payloads. See [docs/HID_DEVICE_COMPATIBILITY.md](docs/HID_DEVICE_COMPATIBILITY.md). |

### Flipper interoperability (Capture Vault, Signal Lab, EPH1)

The fork adds the first pieces of a Flipper-style capture workflow:

- **Capture Vault** — stores Flipper-format captures (`.ir`, `.sub`, `.nfc`, `.rfid`, `.ibtn`, Bad USB `.txt`) in app-private storage, with atomic writes, deterministic file names, SAF export, and import from a picked file, an HTTP(S) URL, or the bundled Flipper-IRDB library.
- **Signal Lab** — live magnetometer/EMF, compass, light and proximity readouts plus an IR-emitter test, with sensor callbacks tied to the screen lifecycle.
- **EPH1 hardware bridge** — a framed, CRC-checked protocol for a companion ESP32/RPi that provides Sub-GHz (CC1101) and 1-Wire/iButton. Both ends are implemented: the app codec plus the USB-Serial transport, and ESP32 firmware in [`firmware/esp32_cc1101_bridge`](firmware/esp32_cc1101_bridge) that configures a real CC1101 and 1-Wire bus. SDR remains a reserved, planned slot.
- **BLE Serial Bridge + Flipper RPC** — a session-owned GATT transport with configurable write/notify UUIDs, MTU-aware chunking, CCCD confirmation and notify/indicate selection, plus a hand-written Flipper RPC client for device info, SD-card file import into the vault, screen streaming, input and raw serial.
- **Bad USB scripts, Captive Portal Lab and Wi-Fi Analyzer** — browse the bundled DuckyScript payloads, serve the bundled captive-portal pages over HTTP, and scan nearby access points.

See [docs/FLIPPER_INTEROP.md](docs/FLIPPER_INTEROP.md) for formats, frame layout, commands, firmware details and the capability matrix (what a phone can and cannot do without an accessory).

### Security laboratory (ErikrafT fork)

The fork adds four on-device laboratories, reachable from **Other** and from **NFC Tools**:

- **NFC Card Lab** — local vault of transport and EMV profiles, manual UID/ATQA/SAK/sector-hex registration, import of the last NFC read, Host Card Emulation with per-APDU responses, and a virtual terminal with an APDU transcript. The EMV cryptogram is simulated; no real authorization is attempted.
- **MitM Lab** — HTTP/HTTPS interception proxy inside the app. It generates a local root CA, signs per-host leaf certificates, captures request/response headers and bodies, applies header/body rules, and can hold a request for live editing before forwarding. Export the CA from the screen and install it only on a test client.
- **Web Injector** — sends SQLi/XSS probe payloads to an authorized URL and classifies SQL error signatures, boolean/length/status differences, time delays, raw or encoded reflection, HTML context and CSP. It reports evidence; it does not claim exploitation.
- **Certificate Tools** — self-signed X.509 generation with `.crt`, `.key` and password-protected `.p12` export, reused by the MitM workflow. It also embeds a certificate envelope into any picked file (PDF, TXT, ZIP, APK), removes the envelope, and re-seals a modified file in bypass mode. The envelope is file metadata only: it does not defeat Android APK signature verification or a PKI trust decision.

All new code stays in the app process and uses Android APIs; no companion server is required. Use these tools only on devices, tags, accounts and networks you own or are explicitly authorized to test.

### Transfers and local automation

See [docs/LOCAL_TOOLS.md](docs/LOCAL_TOOLS.md) for protocol details and limits.

- **Vulnerabilities / Beam & Quick Share** — pick free text or a real file/APK. Android Beam (API ≤ 28) carries text as one NDEF MIME record and files through `setBeamPushUris`; Quick Share probes the Nearby/Samsung targets with an explicit `ACTION_SEND` and falls back to the system share sheet. Files are copied to the app cache and exposed through the existing `FileProvider`.
- **Smart Plug** — controls Tuya-compatible plugs over the local TCP 6668 protocol from Chaquopy, with device ID/IP/local-key settings, real on/off commands, state reads, and weekly schedules armed through `AlarmManager`. The local key stays on the device.
- **Quick Settings tiles** — Minimizar, Fechar app, Matar processos and Encerrar tudo. The tiles identify the resumed package through `dumpsys activity activities` and act through Shizuku or root (`am force-stop`, `am kill-all`), falling back to the accessibility HOME action for minimizing.

### Root, ADB and Shizuku

Root-only operations use the device's existing su/root manager; Shizuku operations require its separately started service and an explicit app grant. ADB is run from Android SDK Platform-Tools on a trusted computer—the Android app does not bundle adb, and adb shell is not root. The app terminal runs with the normal application identity. See [the complete Root, ADB and Shizuku command reference](docs/PRIVILEGED_ACCESS.md) and [permissions onboarding](docs/PERMISSIONS_ONBOARDING.md).

The Android app does not use Upstash Redis and does not require a Redis datastore or Upstash credentials. Feature-specific HTTP APIs, local protocols and device services are independent of that service.

### Important existing limitations

- IR learning requires a compatible receiver. A phone with only an IR transmitter cannot capture incoming signals.
- NFC HCE does not clone a physical card's UID, payment credentials, secure access credentials, or arbitrary card protocol. Card Lab profiles are synthetic; a real terminal will reject them.
- The MitM Lab terminates TLS only when the client trusts its exported CA. Certificate pinning, Android's app-level trust configuration and mutual TLS still block interception.
- The Web Injector reports evidence from the responses it receives. WAFs, CSP, rate limits and server-side validation can hide or block a payload; absence of a finding is not proof of safety.
- The virtual NFC terminal is a simulator. It never contacts an acquirer, never moves money and never stores a real PAN.
- Wi-Fi monitor mode is not universally available on stock Android. It depends on chipset, kernel/driver support, and sometimes root or an external adapter.
- USB-C does not guarantee USB Host/OTG, enough power, or driver compatibility.
- Plugins currently run inside the app process. The plugin system is **not** an operating-system sandbox; install only code from sources you trust.
- The launcher uses Android adaptive icon layers and a dedicated monochrome layer for Themed Icons on Android 13+ (API 33+). Themed tinting still depends on launcher support and the user's system setting.
- The installed Android application ID, Kotlin namespace, and component classes use `com.erikraft.tool`. Both `.dolphyplugin` and `.erikraftplugin` files are supported; manifest action identifiers use the new package prefix.

See [Hardware compatibility](docs/HARDWARE_COMPATIBILITY.md), [device interoperability](docs/DEVICE_INTEROPERABILITY.md) for Arduino/USB, Flipper boundaries, removable storage and network adapters, and [the roadmap](docs/ROADMAP.md) for proposed work.

## Planned laboratories

The roadmap expands the application in focused areas:

- **Sub-GHz Studio:** receive and analyze supported signals through compatible external radio hardware; manage personal test captures and authorized remotes.
- **RFID 125 kHz and iButton / 1-Wire:** identify supported lab tags and devices through dedicated adapters.
- **NFC Studio:** add a structured reader, NDEF writer, supported HCE test-card emulator, analyzer, research workspace, compatibility catalog, and batch scanner. The card vault, manual hex registration, transport/EMV emulation and virtual terminal shipped in 2.8 as **NFC Card Lab**; the remaining studio items are still planned.
- **Bluetooth & Wireless Lab:** improve BLE scanning, GATT exploration, beacon configuration, device inspection, RFCOMM diagnostics, HID testing, and external-sniffer integration.
- **Infrared Studio:** add supported receiving/learning hardware, raw signal visualization, protocol decoding, macro editing, and database management.
- **Wi-Fi & Network Lab:** improve network mapping, DNS/TLS inspection, authorized service inventory, network quality tests, packet capture through supported APIs, and IoT discovery.
- **USB & Electronics Lab:** provide USB inspection, serial terminals, HID compatibility tests, and integrations for external logic analyzers, I²C/SPI, GPIO, and JTAG/SWD tools.
- **SDR Studio:** add receive-side spectrum analysis, waterfall display, sample recording/playback, and compatible SDR device management.
- **Automotive, IoT, and Smart Home:** integrate OBD-II adapters, ESP32/ESP8266 development boards, MQTT, Home Assistant, sensor dashboards, and authorized device automation.
- **Flipper One companion:** use the app as a remote screen for a Linux/Raspberry Pi companion over Wi-Fi/BLE (shell, SDR, packet capture) once the transport and authentication are implemented.
- **Extra EPH1 modules:** EM4095/RDM6300 for 125 kHz LF, an SDR-capable companion (RTL-SDR/HackRF spectrum, ADS-B, POCSAG, IQ replay) and an nRF52840 BLE sniffer/pcap backend. EPH1 already reserves `SDR_TUNE`; the reference ESP32 firmware covers CC1101 and 1-Wire only.
- **Deep NFC and IR learn:** MIFARE Classic key recovery, NTAG/Amiibo, FeliCa/DESFire and NDEF editing through PN532/ACR122U, plus IR learning from a real remote. Both need external readers; HCE alone cannot emulate those tags.
- **Cyberdeck networking and sharing:** SSH client, remote shell/file server, port forwarding, protocol-decoder plugins with a hardware HAL, and capture sharing over QR/BLE/local Wi-Fi.
- **Platform services:** add a Universal Device Manager, Hardware Compatibility Center, Session Recorder, Automation Studio, safer plugin distribution, and exportable research reports.

The roadmap is intentionally staged. Hardware-dependent features will not be presented as working until the corresponding device backend and compatibility checks exist.

## Hardware capability model

Every tool should declare one of these requirement classes:

| Class | Meaning | Examples |
| --- | --- | --- |
| **Mobile Native** | Uses Android APIs and hardware already present in the phone. | BLE scanning, supported NFC operations, network diagnostics, built-in IR transmission. |
| **External Hardware** | Requires a supported USB/Bluetooth accessory and a working transport/backend. | Sub-GHz radios, 125 kHz LF readers, SDR receivers, USB-UART, logic analyzers, GPIO adapters. |
| **Privileged** | Depends on root, kernel features, drivers, or device-specific system support. | Some monitor-mode workflows, USB gadget functions, low-level radio or bus access. |

Root cannot add missing silicon, and an adapter cannot work without a compatible Android USB-host path and driver. Tools must expose unavailable requirements clearly rather than displaying misleading controls.

## Development roadmap

1. **Foundation:** device capability model, hardware compatibility catalog, reusable connection manager, session history/export, and a security review of the plugin boundary.
2. **Native laboratories:** improve BLE/GATT, NFC research for test tags, Wi-Fi/network diagnostics, IR workflows where receiving hardware exists, and authorized HID testing.
3. **External hardware:** introduce adapter backends for serial, Sub-GHz, LF RFID, SDR, logic analysis, and supported GPIO/bus tools.
4. **Ecosystem:** safer plugin distribution, community protocol metadata, automation flows, IoT/automotive integrations, and research reports.

Detailed milestones and acceptance criteria are tracked in [docs/ROADMAP.md](docs/ROADMAP.md).

## Build

The current Android application uses Kotlin, Jetpack Compose, Gradle 8.11.1, Android Gradle Plugin 8.9.1, and Chaquopy with Python 3.11. The app module compiles and targets SDK 36 and has a minimum SDK of API 26 (Android 8.0).

Use JDK 17, Android SDK 36, and a host CPython 3.11 on `PATH`. Chaquopy runs `buildPython` to install the bundled `reportlab` requirement, and the host interpreter's major.minor version must match the app's (3.11). Configure the SDK in local.properties or your environment, then run:

    ./gradlew testDebugUnitTest lintDebug assembleDebug bundleDebug

The debug APK and AAB use Android's debug signing key and can be generated without release-signing secrets. GitHub Actions also builds and uploads both files on pushes, pull requests, or a manual run; download them from the workflow run's **Artifacts** section.

Release builds use a dedicated keystore supplied through GitHub Actions secrets and are generated by the tagged/manual release workflow. See [docs/RELEASE_SIGNING.md](docs/RELEASE_SIGNING.md) for signing setup and release builds. Unit tests and lint do not replace validation on real phones, tags, radios, or adapters.

Network features that use Android's normal network stack follow the active system connection, including Ethernet when the phone, adapter, and Android build expose a compatible wired connection. Wi-Fi-specific functions still require Wi-Fi.

## Linux Desktop edition

A native Linux Desktop port of the offline and network tools lives in [`desktop/`](desktop/), distributed as an installable `.deb`. It bundles its own Java runtime (no JRE required on the host), ships a custom graphical installer with looping theme music, and keeps the Android project untouched. See [desktop/README.md](desktop/README.md) for the full architecture, feature matrix, build and packaging instructions.

    cd desktop && ./build.sh        # produces desktop/dist/erikraft-multitool_<version>_<arch>.deb

## Repository layout

- **app/src/main/java/com/erikraft/tool:** inherited Android app, navigation, shared UI, and root-level feature implementations.
- **com/erikraft/tool/nfc:** NFC operations and Android HCE support.
- **com/erikraft/tool/lab:** NFC card vault, transport/EMV APDU engine and virtual terminal.
- **com/erikraft/tool/mitm:** on-device HTTP/HTTPS interception proxy, rules and flow models.
- **com/erikraft/tool/inject:** SQLi/XSS probe engine.
- **com/erikraft/tool/nrf:** BLE scanning and device inspection.
- **com/erikraft/tool/chat:** nearby BLE chat.
- **com/erikraft/tool/hid:** HID functionality.
- **com/erikraft/tool/network:** network discovery and diagnostics.
- **com/erikraft/tool/plugin:** plugin runtime and integration.
- **com/erikraft/tool/printer, qr, and tvcast:** printing, QR/local pages, and media casting.
- **com/erikraft/tool/flipper, vault, hardware/bridge, sensors:** Flipper RPC/BLE transport, Flipper-format capture vault, EPH1 bridge codec/UI, and Signal Lab.
- **firmware/esp32_cc1101_bridge:** ESP32 + CC1101 + 1-Wire EPH1 companion firmware and wiring guide.
- **desktop:** native Linux Desktop port (Java/Swing) and its `.deb` packaging, independent from the Android build.
- **docs:** project, architecture, hardware compatibility, and plugin documentation.

The installed Android application ID, Gradle namespace, and Kotlin source package are all `com.erikraft.tool`. Because the application ID changed from the previous release, Android treats this as a separate app: it can coexist with an older installation, but it will not update that app or automatically inherit its private data. Export or back up data before switching.

## 💾 Local Backup & Project Evolution

To ensure you never lose access to the project or can continue development if the repository goes offline or undergoes any changes, we recommend maintaining local copies:

**Complete Source Code (For Developers):**

Download the source code ZIP file to have a complete local copy. This allows you to evolve the project, create custom builds, and have full control over the code, even if GitHub is offline. 
👉 [Download Source Code (ZIP)](https://github.com/erikraft/ErikrafT-Multi-tool-App/archive/refs/heads/main.zip)

**Final Application (For Users):**

To use the app directly on your device, always download the latest version of the Releases. If the main website becomes unavailable, you will have the updated APK at hand.
👉 [View Releases and Download APK](https://github.com/erikraft/ErikrafT-Multi-tool-App/releases)

## License and acknowledgements

This project is distributed under the [GNU General Public License v3.0](LICENSE). It is a fork of [unvoiddd/Dolphy-App](https://github.com/unvoiddd/Dolphy-App); upstream copyright, notices, and attribution must remain intact. Bundled assets and third-party dependencies retain their own licenses. Review their notices before redistribution.

Changes made in this fork should be clearly identified in source distributions, and releases must comply with GPL-3.0 requirements for corresponding source code and build instructions.
