# Flipper interoperability

ErikrafT Multi-tool borrows the Flipper Zero workflow — capture, store, inspect, replay — while
being explicit about what a phone can and cannot do. This page covers the modules added for that
workflow and the hardware each one needs.

## Capture Vault

The Capture Vault stores Flipper-format text captures in the app's private storage and reads them
back without a database.

| Category | Extension | Fields read |
| --- | --- | --- |
| Infrared | `.ir` | name, type, protocol, address/command, raw timings |
| Sub-GHz | `.sub` | Frequency, Preset, Protocol, Bit, Key, TE |
| NFC | `.nfc` | Device type, UID, ATQA/SAK, dump blocks |
| 125 kHz RFID | `.rfid` | Key type, Data |
| iButton | `.ibtn` | Key type, Data |
| Bad USB | `.txt` | DuckyScript source |

Storage: `filesDir/vault/<category>/`.

Import sources:

- a file picked with the system document picker;
- an HTTP(S) URL;
- the `Flipper-IRDB-main` library bundled in the APK (`Import IRDB`), bounded to 3000 files.

The parser tolerates `#` comments and reports malformed lines as warnings instead of failing the
whole file. Serialization is plain `key: value` text, so captures stay compatible with the Flipper
ecosystem.

## Signal Lab

Live readout of the phone's own sensors:

- magnetometer / EMF magnitude and vector;
- compass heading from the rotation vector;
- ambient light;
- proximity;
- IR emitter test (NEC-style frame at 38 kHz) when the device exposes `ConsumerIrManager`.

No accessory is required. A device without a given sensor simply shows “waiting”.

## Native utilities

### Bad USB scripts

Read-only browser for the DuckyScript payloads bundled under `assets/bad_usb_scripts`. It shows and
copies the source; execution stays with the HID tool and a compatible device.

### Captive Portal Lab

Serves one of the bundled `assets/captive_portal/*.html` pages over HTTP from the phone (port 8080)
and lists the local IPv4 addresses to point another device at. It serves pages; it does not hijack
DNS or intercept traffic.

### Wi-Fi Analyzer

Scans nearby access points (SSID, BSSID, RSSI, channel, capabilities). It requires the declared
location permission and location services, matching Android's scan-results policy.

### BLE Serial Bridge

Generic BLE-UART client: scan, connect, discover services, pick the first writable and first
notify/indicate characteristic, and exchange raw lines. This covers the Flipper Zero BLE serial
profile and generic BLE-UART boards without assuming a vendor-specific RPC schema.

## EPH1 hardware bridge

Phones cannot transmit Sub-GHz, read 125 kHz RFID, or drive 1-Wire. EPH1 is the framed protocol
between the app and a companion board (ESP32 or Raspberry Pi) that owns those radios. The app-side
encoder/decoder is implemented and unit-tested; the board needs matching firmware.

Frame layout:

```
0..3   "EPH1"
4      version (1)
5      sequence
6      command
7..8   payload length, little-endian
9..N   payload
N..N+1 CRC-16/CCITT-FALSE (poly 0x1021, init 0xFFFF) over bytes 0..N-1, little-endian
```

Decoder rules: bad magic, wrong version, unknown command, oversized payload, truncated frame or a
CRC mismatch all return `null` (fail closed).

Commands:

| Code | Command | Payload |
| --- | --- | --- |
| 0x01 | PING | — |
| 0x02 | DEVICE_INFO | — |
| 0x10 | CC1101_RX_START | frequency (4 bytes LE), modulation |
| 0x11 | CC1101_RX_STOP | — |
| 0x12 | CC1101_TX | raw timing/key bytes |
| 0x20 | ONEWIRE_READ | — |
| 0x21 | ONEWIRE_EMULATE | 8-byte ROM |
| 0x30 | SDR_TUNE | frequency (4 bytes LE) |

The existing USB-Serial transport (`UsbSerialSession`) carries the frames. The Hardware Bridge
screen can send `PING`, `DEVICE_INFO`, `CC1101_RX_START` and `ONEWIRE_READ`, and decodes incoming
frames in the log.

## Not in this delivery

These require physical hardware and/or firmware that cannot be validated in CI, so they are
documented rather than claimed:

- Flipper Zero protobuf RPC (the BLE serial transport is in, but the vendor RPC schema is not
  implemented) and the Flipper One companion screen;
- CC1101 / 1-Wire / EM4100 firmware for the companion board;
- SDR (RTL-SDR/HackRF) spectrum and IQ replay;
- MIFARE Classic key recovery and NTAG/Amiibo emulation (Android HCE cannot emulate those);
- Wi-Fi monitor mode, handshake capture and captive-portal lab;
- BLE sniffer and HID-over-GATT tooling.

## Capability matrix

| Capability | Phone alone | With accessory |
| --- | --- | --- |
| IR transmit | If `consumerir` is present | USB IR transmitter |
| IR learn | No | USB IR receiver |
| NFC read/write (NDEF) | Yes | — |
| NFC ISO-DEP emulation (HCE) | Yes | — |
| MIFARE Classic / NTAG emulation | No | PN532 / Chameleon / Proxmark |
| Sub-GHz TX/RX | No | CC1101 via EPH1 |
| 125 kHz RFID | No | EM4095 / RDM6300 via EPH1 |
| iButton | No | 1-Wire via EPH1 |
| SDR | No | RTL-SDR / HackRF over USB |
| BLE scan/advertise | Yes | — |
| BLE sniffer | No | nRF52840 |
| Wi-Fi monitor mode | No | USB adapter |