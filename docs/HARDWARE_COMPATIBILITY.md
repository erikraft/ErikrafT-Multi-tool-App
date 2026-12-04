# Hardware Compatibility Model

ErikrafT Multi-tool must distinguish what the Android device can do by itself from what needs an accessory or privileged system support. A feature should not appear as available until its runtime requirements have been checked.

## Capability classes

### Mobile Native

Uses Android APIs and hardware already present in the phone.

| Capability | Runtime requirements and limitations |
| --- | --- |
| BLE discovery and GATT | Bluetooth LE hardware, Android permissions, and support for the relevant role/profile. |
| BLE advertising | Controller support for advertising and payload limits. |
| NFC read/write | NFC controller, supported tag technology, writable memory, and required tag access. |
| NFC HCE | Android HCE support and a supported application-level protocol; not universal card emulation. |
| Wi-Fi diagnostics | Only information exposed by the current Android API, device, and OS version. |
| LAN discovery | Network access and router multicast/client-isolation behavior. |
| Ethernet network access | Android must recognize the USB-C/OTG Ethernet adapter and expose a wired network; adapter support and power depend on the phone and Android build. Network features using Android's default route follow the active wired connection. |
| IR transmission | A built-in IR transmitter; many phones do not have one. |
| Camera, microphone, sensors | Android permissions and the relevant physical sensor. |

### External Hardware

Requires a supported accessory, the Android USB Host API or another supported transport, and a device-specific backend.

| Tool family | Example accessory | Compatibility checks |
| --- | --- | --- |
| Sub-GHz | CC1101-based USB radio | VID/PID or protocol handshake, firmware, supported frequency range, receive/transmit capability, and regional rules. |
| RFID 125 kHz | LF RFID reader/writer | Chipset, tag family, modulation, accessible memory, and reader firmware. |
| NFC extension | PN532 or another supported NFC reader | Transport, firmware, supported technologies, and operation-specific limits. |
| iButton / 1-Wire | USB 1-Wire adapter | Adapter protocol, voltage, timing, and device family. |
| IR receive/learn | USB IR receiver | Actual receive support, carrier/timing resolution, and driver/protocol. |
| SDR | RTL-SDR or another supported receiver | USB support, sample rate, tuners, bandwidth, firmware, and power draw. |
| Serial | USB-UART / CDC bridge | USB interfaces, chipset driver, baud rates, and voltage level. |
| Arduino boards | USB-Serial driver supported by the app | USB Host, Android USB permission, recognized USB-UART interface, and a board-specific protocol. |
| Logic analysis | USB logic analyzer | Supported protocol, channel count, sample rate, and transfer bandwidth. |
| I²C / SPI / GPIO | Supported bridge or development board | Pinout, voltage, bus speed, firmware, and safe power limits. |
| Automotive | OBD-II adapter | Adapter protocol, ELM/STN compatibility, transport, and vehicle support. |
| Wi-Fi monitor mode | Supported USB Wi-Fi adapter | Android kernel driver, chipset, firmware, regulatory domain, and root requirements. |

### Privileged

Requires a compatible rooted device, kernel feature, system service, or vendor-specific implementation.

Examples include some Wi-Fi monitor-mode workflows, USB gadget/HID roles, low-level radio access, and bus interfaces exposed only by a custom kernel. Root access does not add missing hardware and does not guarantee a compatible driver.

## USB Host / OTG checklist

Before advertising USB compatibility, verify all of the following:

- The phone supports USB Host mode.
- The Android build exposes the connected device through UsbManager.
- The adapter receives enough power or has an appropriate powered hub.
- The adapter enumerates with stable interfaces/endpoints.
- The application requests and receives USB permission.
- A backend supports the actual chipset/protocol/firmware.
- The accessory survives disconnect/reconnect and interrupted transfers.
- The operation respects electrical limits, pinout, and voltage levels.

USB-C is a connector shape, not a compatibility guarantee.

### Removable storage and network adapters

USB mass-storage and microSD files should be selected through Android's Storage Access Framework. USB Ethernet must appear through Android's Ethernet network transport. USB Wi-Fi adapters and mobile broadband modems require a compatible chipset, kernel driver and device-specific integration; the USB-Serial backend does not provide modem management or arbitrary Wi-Fi driver support. See [Device interoperability](DEVICE_INTEROPERABILITY.md) for the detailed boundary.

## Required compatibility record

Each tested phone/accessory combination should record:

| Field | Description |
| --- | --- |
| Phone model | Manufacturer and exact model identifier. |
| Android build | Android version, API level, build fingerprint where appropriate. |
| Chipset / controller | Relevant Bluetooth, NFC, Wi-Fi, USB, or sensor chipset. |
| Accessory | Manufacturer, exact model, VID/PID, revision, and firmware. |
| Transport | Built-in API, USB Host, BLE, serial, or other supported link. |
| Capability | Specific operations tested, not a broad "supported" claim. |
| Result | Verified, partially verified, unsupported, or not tested. |
| Constraints | Permissions, root, kernel, power, regulatory, and protocol limits. |
| Test evidence | Date, app version, logs, and reproducible test notes. |

## UI requirements

- Show **Available**, **Needs accessory**, **Needs permission**, **Needs root/kernel support**, **Unsupported**, or **Not tested** as distinct states.
- Explain why a capability is unavailable and what evidence would be needed to support it.
- Do not show a transmit action when only receive hardware is detected, or vice versa.
- Re-check device state after reconnect, app resume, permission changes, and firmware changes.
- Keep compatibility claims tied to exact model and firmware combinations.
