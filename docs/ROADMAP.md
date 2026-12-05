# ErikrafT Multi-tool — Product Roadmap

This document describes the intended expansion of the Android application. It is a product and engineering plan, not a statement that every listed module already exists.

## Goals

1. Make the phone a useful control and analysis interface for its built-in capabilities.
2. Extend the platform through explicit, testable accessory integrations.
3. Reuse a common device and session model instead of creating isolated adapters in every screen.
4. Make capability limitations visible before a user starts a tool.
5. Prioritize diagnostics, interoperability, and authorized lab research.

## 1. Radio, RFID, and physical interfaces

### Sub-GHz Studio — external radio required

- Device discovery and adapter diagnostics for supported USB radios such as CC1101-based boards.
- Receive-side spectrum/activity views where the adapter exposes suitable measurements.
- Capture and visualize signals from devices the user owns or is authorized to test.
- Protocol and modulation identification for supported formats.
- Local library for personal captures, metadata, notes, and device profiles.
- Transmission only where the hardware, local radio regulations, frequency plan, and authorization permit it.

**Acceptance criteria:** report exact adapter model/firmware, supported frequency ranges and modes; reject unsupported configurations; make receive/transmit state obvious; never imply that a generic USB radio is compatible.

### RFID 125 kHz — dedicated LF reader required

- Identify supported low-frequency RFID families and modulation formats.
- Read only data exposed by the selected tag and reader.
- Inspect supported memory layouts and tag metadata.
- Create a test-tag catalog for lab devices and owned tags.
- Provide compatibility results for known readers and adapters.

This module is not a payment-card or secure-access credential cloning feature.

### iButton / 1-Wire — external adapter required

- Discover supported 1-Wire devices.
- Read public/device-provided identifiers and accessible data.
- Diagnose bus presence, timing, and connection errors.
- Simulate documented test devices in a controlled lab, where the adapter supports it.

### GPIO & Electronics Lab — external development hardware required

- UART terminal and serial monitor.
- I²C device discovery and register inspection for devices the user controls.
- SPI diagnostics and supported device sessions.
- GPIO input/output controls for compatible boards.
- Sensor telemetry and pin-state visualization.
- JTAG/SWD integration through supported external debuggers.

## 2. NFC Studio

Build a coherent workspace around the phone's NFC controller and optional supported external readers.

| Tool | Planned scope |
| --- | --- |
| NFC Reader | Identify Android-reported tag technologies and inspect accessible identifiers, NDEF records, and tag metadata. |
| NFC Writer | Compose, validate, write, and read back NDEF records on compatible writable tags. |
| NFC Emulator | HCE for documented test applications and user-owned lab credentials, limited to Android-supported protocols. |
| NFC Analyzer | Present the data Android exposes and supported command/response exchanges from compatible lab hardware. |
| NFC Research Lab | Explain protocol families and authentication concepts with test cards, test keys, and sample traces. |
| Compatibility Database | Catalog tag ICs, supported technologies, memory characteristics, and phone/reader compatibility. |
| Batch Scanner | Scan multiple tags, label sessions, detect duplicates, and export non-secret metadata. |

**Hard limitation:** Android HCE does not provide universal card emulation and does not reproduce arbitrary physical UIDs, payment credentials, transit credentials, or proprietary secure-card behavior. No key extraction or brute-force workflow for real-world payment, transit, or access credentials is in scope.

## 3. Bluetooth & Wireless Lab

| Tool | Planned scope |
| --- | --- |
| BLE Scanner Pro | RSSI filters, time-series graphs, scan history, and manufacturer/service metadata. |
| GATT Explorer | Browse services, characteristics, descriptors, and permitted read/write/notify operations with clear permissions. |
| BLE Beacon Studio | Configure supported advertising payloads for owned development devices and test environments. |
| BLE Device Inspector | Summarize public advertisements, profiles, and compatibility information without claiming vulnerability from an identifier alone. |
| Bluetooth Classic Terminal | RFCOMM diagnostics and serial-style sessions with paired, compatible devices. |
| BLE Lab | Test connection stability, GATT behavior, and interoperability on owned devices. |
| HID Studio | Configure and validate the app's supported keyboard/mouse roles with an explicit receiver and pairing state. |
| BLE Packet Analyzer | Import captures from compatible external sniffers and annotate decoded traffic. |
| Bluetooth Profiles | Explain and inspect profiles exposed by Android and connected devices. |
| Device Compatibility | Record chipset, Android version, supported roles, and test results. |
| nRF Hardware Bridge | Integrate supported Nordic USB hardware/sniffers through a dedicated transport backend. |

The phone's built-in Bluetooth controller does not expose every over-the-air packet or low-level radio control. Passive capture features that require a sniffer must be labeled as external-hardware workflows.

## 4. Infrared Studio

The inherited app already browses remote libraries and transmits commands. Planned expansions:

- IR Receiver and IR Learning through a compatible USB receiver or future supported accessory.
- Raw waveform visualization with timing and carrier metadata where available.
- Protocol decoder for documented and tested formats.
- Signal editor and .ir import/export validation.
- Macro Studio for user-defined sequences and delays.
- Database manager with source, license, and update metadata.
- Device compatibility and transmitter/receiver diagnostics.

Do not show an active learning control when the connected hardware is transmit-only.

## 5. Wi-Fi & Network Lab

- **Ethernet Security Lab:** detect active USB Ethernet, inspect link/network properties, monitor supported defensive indicators, and provide offline DHCP/ARP/CAM simulations. No flooding or denial-of-service generation. See [ETHERNET_SECURITY_LAB.md](ETHERNET_SECURITY_LAB.md).

- **Wi-Fi Analyzer Pro:** display channel, signal, and link information actually exposed by the Android API.
- **Network Mapper:** discover hosts on networks the user is authorized to inspect; show method and scan coverage.
- **Router Inspector:** collect accessible local router metadata and link to official administration interfaces; do not attempt credential bypass.
- **DNS Inspector:** perform configurable DNS lookups and explain resolver results.
- **TLS Inspector:** inspect certificates and negotiated details for endpoints the user is authorized to test.
- **Port & Service Inspector:** inventory services on owned or authorized hosts, with conservative rate limits.
- **Network Speed Lab:** latency, jitter, packet loss, and throughput measurements.
- **Packet Capture:** use Android VPNService or supported external adapters, with a clear system consent flow and data-handling notice.
- **Wi-Fi Monitor Mode:** external adapter/driver integration only when the specific phone/kernel combination supports it.
- **ONVIF Explorer:** discover and manage compatible cameras belonging to the user.
- **MQTT Explorer:** inspect authorized brokers, topics, and device messages.
- **mDNS / SSDP Explorer:** discover local network services and devices.

Stock Android does not provide universal monitor mode. Root alone does not guarantee that the chipset or kernel supports it.

## 6. USB & Hardware Lab

- USB Inspector: enumerate supported USB devices and show VID, PID, interfaces, endpoints, and permission state where Android exposes them.
- USB Serial Terminal: UART/CDC sessions for supported chipsets and drivers.
- USB HID Tester: test reports and interoperability with explicitly selected devices.
- USB Protocol Monitor: inspect only transfers exposed by the Android USB Host API or supported hardware.
- USB Firmware Utility: update only documented accessories, using verified firmware and recovery guidance.
- Logic Analyzer: stream and decode channels from supported external analyzers.
- I²C Explorer and SPI Explorer: use compatible USB bridges with explicit voltage and pinout warnings.
- GPIO Controller: control development boards through documented adapters, not phone pins.
- JTAG / SWD Lab: connect to supported external debuggers and user-owned targets.

## 7. SDR Studio

Receive-side functionality is the first milestone:

- SDR device manager and compatibility checks.
- Spectrum analyzer and waterfall display.
- Frequency bookmarks and receive monitoring.
- Sample capture, metadata, and playback from recorded files.
- Modulation visualization and decoding only for supported formats.

Transmission is a separate, disabled-by-default capability. It requires transmit-capable hardware, a supported backend, regulatory checks, and user authorization. The app must never infer that a receive-only SDR can transmit.

## 8. HID & Computer Tools

- Bluetooth keyboard and mouse configuration/diagnostics.
- HID script editor with typed commands, previews, and explicit target selection.
- Macro recorder for a paired computer or user-owned test device.
- Keyboard layout and key-event tester.
- USB HID compatibility checks.
- WebAuthn/FIDO2 lab for relying parties and credentials controlled by the developer.
- USB gadget diagnostics only on devices whose kernel and gadget configuration expose the required functions.

No silent execution against unknown hosts. Automation should show the target, requested actions, and confirmation requirements before running.

## 9. Automotive, IoT, and Smart Home

### Automotive Lab

- OBD-II connection and adapter diagnostics.
- Supported live parameters and sensor readings.
- Diagnostic trouble code (DTC) reading and explanation.
- Session and trip telemetry export.
- Bluetooth/USB adapter compatibility profiles.

The first release should be read-only. Clearing codes, writing configuration, or commanding actuators needs a separate safety design and explicit user confirmation.

### IoT Lab

- ESP32/ESP8266 discovery and supported serial/BLE/Wi-Fi sessions.
- MQTT dashboard and topic explorer for authorized brokers.
- Home Assistant integration through documented authentication.
- Sensor monitor, serial console, and firmware upload for supported boards.
- BLE IoT interoperability tests.

### Smart Home

- Manage user-authorized integrations.
- Scenes and macros across supported services.
- Device state history and connectivity diagnostics.
- Clear per-integration permission and account scopes.

## 10. Cross-platform capabilities

### Universal Device Manager

One place to enumerate devices, connect/disconnect, inspect compatibility, view permissions, and report transport errors. Modules should request capabilities from this service instead of duplicating USB/Bluetooth discovery.

### Hardware Compatibility Center

A searchable catalog with tested phone models, Android versions, chipsets, adapters, firmware versions, supported operations, and known limitations. Distinguish verified, partially tested, and untested combinations.

### Session Recorder

Record timestamps, device identity, selected protocol, configuration, user annotations, and test results. Redact secrets by default; let users preview exports before sharing.

### Automation Studio

A typed flow model with triggers, actions, conditions, bounded retries, delays, cancellation, and per-step permissions. Flows must not bypass individual module safety checks.

### Plugin Marketplace

Do not launch an open marketplace until plugin isolation has been addressed. The current runtime executes plugins in the app process; a signature or manifest does not make code sandboxed. The target design needs a threat model, permission declarations, package integrity, review/revocation, and preferably a separate process or another enforceable isolation boundary.

### Research Reports

Export concise Markdown, JSON, and CSV reports first. PDF generation can follow once report schemas and redaction rules are stable. Include app version, device/adapter versions, test conditions, timestamps, and unsupported/failed checks.

## 11. Delivery phases

### Phase 1 — Foundation

- Create typed capability and connection models.
- Build the Universal Device Manager and Hardware Compatibility Center.
- Add session history and structured export.
- Audit plugin execution, permission boundaries, and crash recovery.
- Improve existing NFC, BLE scanner, and GATT flows without removing current features.

### Phase 2 — Native laboratories

- BLE Scanner Pro, GATT Explorer, BLE Beacon Studio, and Device Compatibility.
- NFC Studio for supported tags and owned lab credentials.
- Wi-Fi Analyzer and Network Mapper with Android API limitations stated.
- IR macros, signal metadata, and receiver-aware learning UI.
- HID diagnostics and Automation Studio foundations.

### Phase 3 — External hardware

- USB transport abstraction and accessory compatibility tests.
- USB Serial and USB device inspector improvements.
- Logic Analyzer and I²C/SPI bridges.
- Sub-GHz, RFID 125 kHz, iButton/1-Wire, and SDR receive backends.
- GPIO and JTAG/SWD integrations for documented hardware.

### Phase 4 — Ecosystem

- Secure plugin distribution after isolation work.
- Community-maintained compatibility and protocol metadata.
- ESP32/IoT and Home Assistant integrations.
- OBD-II read-only diagnostics.
- Report exports and reusable automation profiles.

## Definition of done for every module

A module is not complete merely because a screen exists. It must include:

1. A documented capability class and supported hardware/Android versions.
2. Runtime capability detection and a clear unavailable state.
3. Permission handling and typed validation of all external input.
4. Bounded operations, cancellation, and recoverable connection errors.
5. Unit tests for parsing/state logic and hardware-independent behavior.
6. A manual test matrix for at least one real supported device/accessory.
7. Data-retention, export, and safety notes appropriate to its protocol.

## Out of scope

- Payment, transit, or secure-access credential theft, cloning, or key recovery.
- Brute forcing real-world authentication keys or bypassing access controls.
- Radio jamming, denial-of-service, unsolicited pairing/advertising spam, or attacks against third-party devices.
- Claims of universal compatibility with phone NFC, Wi-Fi, Bluetooth, USB, or radio hardware.
