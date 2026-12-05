# Ethernet Diagnostics, BLE Contact Sharing, and Hardware Bridge

## Ethernet Security Lab

The existing Ethernet screens are reused: Android Ethernet transport detection, link properties, DNS resolution over the selected network, a single bounded TCP connectivity check, and interface byte-counter sampling where available.

This implementation does not generate DHCP starvation, ARP spoofing/flooding, or CAM-table exhaustion traffic. It focuses on passive diagnostics and non-disruptive connectivity checks.

## BLE Contact Sharing

The contact form creates a validated vCard and QR code. Its optional BLE advertisement exposes only a caller-selected service UUID; it never broadcasts contact details. Personal information is shared separately only after the user explicitly chooses Share or presents the QR code to a recipient.

Generic BLE advertisements cannot force iOS or Android to open native contact prompts. Contact import remains receiver-mediated.

## Hardware Bridge

The initial bridge supports USB Host serial devices recognized by the existing usb-serial driver. Android permission is requested per device, and writes use the existing bounded UsbSerialSession queue.

Arduino example commands: LED_ON, LED_OFF, READ_SENSOR, GET_STATUS. A compatible sketch must implement these commands.

Flipper Zero commands are restricted to read-only CLI queries: help, device_info, power info, and storage info. Availability and output vary by firmware. This is not a universal Flipper firmware API and does not expose radio attack operations.

Flipper One presents a Linux USB gadget console. The bridge maps a short allowlist of
side-effect-free inspection commands (`UNAME`, `IP_ADDR`, `DISK`, `UPTIME`,
`UPTIME_INFO`) to their Linux equivalents. It is not a shell: arbitrary commands,
command chaining, and control characters are rejected before any bytes are written.
Deeper administration belongs in an SSH client. Flipper One is pre-release hardware and
its network capabilities may change.

## Platform requirements

- Android minSdk 26 (the repository's current baseline).
- USB OTG and a supported USB serial chipset for wired hardware.
- BLE advertising hardware and BLUETOOTH_ADVERTISE runtime permission on Android 12+.
- No root is required for the implemented features.

## Validation

Unit tests cover contact validation and command allowlisting. Physical-device tests remain necessary for USB adapters, Arduino sketches, Flipper firmware versions, and BLE advertising support.
