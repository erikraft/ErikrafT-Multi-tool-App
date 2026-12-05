# External Device Interoperability

This document defines what the app can currently reuse and what still needs a dedicated protocol backend and real-device tests. It is not a certification list for every phone, accessory or firmware version.

## Arduino and USB-Serial boards

The app now includes a reusable USB Host serial session layer based on [usb-serial-for-android](https://github.com/mik3y/usb-serial-for-android). The upstream drivers recognize common FTDI, CP210x, CH340/CH341, PL2303 and CDC/ACM USB serial interfaces. Arduino-style boards work only when their USB interface matches a supported driver and the phone exposes USB Host mode.

The transport provides:
- Discovery of attached devices recognized by the bundled drivers.
- Explicit use of Android's per-device USB permission before opening a device.
- Typed baud-rate, data-bit, stop-bit and parity settings with bounded values.
- A 4 KiB maximum per write and a 4 KiB aggregate pending-write limit, including the payload currently being transmitted. Writes are serialized on a dedicated worker; attempts that exceed the remaining capacity fail with UsbSerialWriteQueueFullException so callers can apply backpressure.
- Explicit session shutdown and error callbacks.

This is a transport foundation, not a complete Arduino IDE, sketch uploader, firmware flasher or board-specific control panel. A board module must still implement and validate its own protocol, command schema, response framing, timeout policy and recovery behavior. Receive callbacks run on the serial worker thread and must be dispatched to the main thread before updating Compose UI. The session does not explicitly toggle DTR/RTS. However, driver initialization while opening a port may change these lines and potentially reset a board.

## Ethernet diagnostics

The proposed Ethernet Security Lab uses Android ConnectivityManager, NetworkCapabilities, LinkProperties, and NetworkInterface to identify the active wired network. Interface enumeration alone is not proof that Ethernet is the active route. Raw Layer 2 injection and switch CAM inspection are not available through ordinary Android network APIs. DHCP/ARP indicators require an authorized capture or server/switch telemetry source; unsupported counters must remain N/A. See [ETHERNET_SECURITY_LAB.md](ETHERNET_SECURITY_LAB.md).

## Flipper Zero and Flipper ecosystem

The repository already includes Flipper IR database assets and the existing .ir remote-control workflow. That does not mean general Flipper Zero connectivity or full firmware compatibility is implemented.

Flipper Zero uses device-specific transports, RPC/CLI commands, firmware APIs and file formats. Compatibility should be added one protocol or file type at a time, with versioned fixtures and tests on a real device. The official [Flipper Android App](https://github.com/flipperdevices/Flipper-Android-App) is a separate application with its own communication architecture; this project does not assume that it exposes an embeddable SDK.

| Area | Current status | Notes |
| --- | --- | --- |
| Flipper .ir files | Existing app workflow | IR database and remote import/transmit paths exist; transmitter hardware requirements still apply. |
| .nfc, .rfid, .sub and .ibtn files | Not generally supported | Each format needs a dedicated parser, safe metadata model, fixtures and a hardware backend where required. |
| Flipper RPC / CLI over USB or BLE | Not implemented by this serial layer | Requires a Flipper transport, protocol negotiation, version handling and device tests. |
| Flipper .fap applications | Not executable by Android | These target Flipper firmware, not Android plugins. |
| Official Flipper Android App | Companion reference only | No undocumented SDK or internal API is assumed or bundled. |

## USB storage, flash drives and microSD

Files on USB mass-storage drives and microSD cards should be selected through Android's Storage Access Framework (SAF) document picker or a user-selected document tree. Use content URIs and handle removable media disappearing during an operation. Do not treat mass storage as a serial device or request broad storage access simply to enumerate user files.

A card reader, USB flash drive or microSD adapter still depends on USB Host support, power budget, Android build, filesystem support and media health. Android may expose a removable volume through the system file picker rather than as an app-visible raw USB endpoint.

## Internet and network adapters

### USB Ethernet

A USB Ethernet adapter works only when the phone, Android build and kernel expose it as an active Ethernet network. Existing LAN tools should use Android's network APIs and report the selected transport. They must not silently route an Ethernet test over Wi-Fi or mobile data when Ethernet is unavailable.

### USB Wi-Fi adapters

A USB Wi-Fi dongle is not automatically supported by Android USB Host. It needs a compatible chipset, firmware and kernel driver, plus Android integration for the intended mode. Monitor mode, packet capture and injection cannot be inferred from a VID/PID or USB-C connection. Support must be tied to the exact phone, kernel and adapter combination.

### Mobile broadband dongles

USB LTE/5G modems can expose serial, MBIM, QMI, RNDIS or vendor-specific interfaces. The USB-Serial layer supports only devices recognized by its serial drivers; it does not implement modem provisioning, SIM management, carrier authentication or mobile broadband data sessions.

## Other hardware families

| Family | Expected transport | Evidence required before marking supported |
| --- | --- | --- |
| ESP32 / ESP8266 boards | USB-Serial, BLE, Wi-Fi or network API | Exact board, firmware, USB-UART chip, protocol and Android transport tests. |
| USB-UART bridges | USB Host serial | Driver probe, baud configuration, disconnect/reconnect and sustained I/O tests. |
| SDR receivers | Device-specific USB backend | Exact tuner, sample rate, bandwidth, power draw, Android ABI and receive-side validation. |
| Logic analyzers | Vendor/protocol-specific USB backend | Protocol, channel count, sample rate, transfer reliability and parser fixtures. |
| I2C / SPI / GPIO bridges | Board-specific USB or BLE backend | Pinout, voltage limits, bus timing, firmware and electrical tests. |
| OBD-II adapters | Bluetooth Classic, BLE or USB serial | Adapter protocol, read-only vehicle test coverage and supported vehicle profile. |

## Authorized security research scope

The platform is intended for learning, device inspection, diagnostics and testing in environments where the user has authorization. Appropriate areas include:
- Local device and service inventory with clear target selection and conservative limits.
- DNS, TLS certificate, latency, jitter, throughput and connectivity diagnostics.
- Inspection of protocol metadata and user-supplied captures from compatible external analyzers.
- Bluetooth/GATT interoperability checks on paired or owned devices.
- USB interface and serial diagnostics for development boards.
- Firmware/version inventory and safe configuration checks where the vendor documents the protocol.

Do not add radio jamming, denial-of-service, flooding, credential theft, authentication bypass, unsolicited spam, unauthorized interception or payment/transit credential cloning. Packet capture must use supported Android APIs or explicitly supported external hardware, include a clear consent and target boundary, and avoid collecting secrets by default.

## Compatibility reporting checklist

Every new adapter support claim must record:
1. Phone make/model and Android build/API level.
2. Adapter make/model/revision, USB VID/PID or BLE service identifiers, and firmware version.
3. Transport, driver/backend version and required permissions.
4. Exact tested operations (read, write, receive, transmit, inspect) and limitations.
5. Power, voltage, kernel, root/Shizuku and regulatory constraints.
6. Connect/disconnect, permission-revocation, cancellation and malformed-input test results.
7. Test date, app build and logs with secrets and personal data redacted.

A detected accessory is not a verified accessory. UI states must distinguish Available, Needs accessory, Needs permission, Needs root/kernel support, Unsupported and Not tested.

## References and licenses

- [Android USB Host guide](https://developer.android.com/develop/connectivity/usb/host).
- [Android Storage Access Framework](https://developer.android.com/guide/topics/providers/document-provider).
- [Flipper Zero firmware](https://github.com/flipperdevices/flipperzero-firmware).
- [Flipper Android App](https://github.com/flipperdevices/Flipper-Android-App).
- [usb-serial-for-android](https://github.com/mik3y/usb-serial-for-android), distributed under its upstream MIT license.

ErikrafT Multi-tool remains an independent GPL-3.0 fork of unvoiddd/Dolphy-App. Preserve upstream notices and comply with each dependency's license independently.
