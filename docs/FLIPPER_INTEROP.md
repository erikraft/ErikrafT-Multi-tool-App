# Flipper interoperability

ErikrafT Multi-tool borrows the Flipper Zero workflow — capture, store, inspect, replay — while
being explicit about what a phone can and cannot do. This page covers the modules added for that
workflow, the protocols they speak, and the hardware each one needs.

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

A capture is written to a temporary file and committed with an atomic rename
(`ATOMIC_MOVE` + `REPLACE_EXISTING`, with a plain replacement fallback on filesystems that do not
support atomic moves); a failed write leaves the previous capture intact. File names are sanitized
and truncated deterministically. The short SHA-256 suffix is derived from the name with its
extension stripped, so the same capture imported from two different source folders (for example two
`config.txt` files) maps to the same target inside one category and the later import replaces the
earlier one. The list is rendered with a keyed `LazyColumn`, and the UI refreshes from a generation
counter after every import, save or delete.

The parser tolerates `#` comments and reports malformed lines as warnings instead of failing the
whole file. Serialization is plain `key: value` text, so captures stay compatible with the Flipper
ecosystem. The vault can export a capture through the Storage Access Framework.

## Signal Lab

Live readout of the phone's own sensors:

- magnetometer / EMF magnitude and vector;
- compass heading from the rotation vector;
- ambient light;
- proximity;
- IR emitter test (NEC-style frame at 38 kHz) when the device exposes `ConsumerIrManager`.

No accessory is required. A device without a given sensor simply shows “waiting”. Sensor callbacks
are registered while the screen is `RESUMED` and released when it is paused, and the readout starts
empty instead of showing stale values from a previous visit.

## Native utilities

### Bad USB scripts

Read-only browser for the DuckyScript payloads bundled under `assets/bad_usb_scripts`. It shows and
copies the source; execution stays with the HID tool and a compatible device.

### Captive Portal Lab

Serves one of the bundled `assets/captive_portal/*.html` pages over HTTP from the phone (port 8080)
and lists the local IPv4 addresses to point another device at. It serves pages; it does not hijack
DNS or intercept traffic. The page selector tracks the actually served page, and the address chip
shows a “no IPv4 address” message instead of an empty or malformed URL when the phone has no
suitable interface.

### Wi-Fi Analyzer

Scans nearby access points (SSID, BSSID, RSSI, channel, capabilities). It requests both
`ACCESS_FINE_LOCATION` and `ACCESS_COARSE_LOCATION` on Android 12+ (the platform accepts either for
scan results), starts a scan only when the request was accepted, and maps 5935 MHz to channel 2.
Location services must be enabled, matching Android's scan-results policy.

### BLE Serial Bridge and Flipper RPC

The bridge is a real GATT client, not a raw log window:

- scan and connect;
- discover services and select a writable characteristic plus a notify/indicate characteristic;
  the Flipper Zero UART pair is preferred, and the screen exposes advanced UUID fields for boards
  with a different layout;
- enable the CCCD explicitly and wait for `onDescriptorWrite` before reporting the session ready;
- negotiate the MTU and split outgoing payloads into `MTU - 3` chunks, serialized so an
  acknowledged write waits for `onCharacteristicWrite` and write-without-response chunks are paced;
- read `NOTIFY` versus `INDICATE` from the characteristic properties and write the matching CCCD
  value;
- match every callback to the session that produced it, so a late disconnect from an old
  connection cannot tear down a replacement one;
- surface the actual result of `writeCharacteristic`/`writeDescriptor` submissions instead of
  assuming success.

On top of that transport, the Flipper RPC client implements the vendor protobuf schema by hand (no
protobuf runtime dependency): varint-length framing, a `CompletableDeferred` per request, and a
varint decoder that tolerates a message split across notifications. The bridge screen can:

- read the device info;
- list and read files from the SD card and save `.sub`/`.ir`/`.nfc`/`.rfid`/`.ibtn`/`.txt`
  captures into the Capture Vault;
- stream the 128×64 1-bit screen;
- send d-pad/back/ok input;
- send raw text over the serial profile.

In RPC mode, notifications are parsed as varint-length-prefixed protobuf; the 128×64 screen frame
is expanded from the Flipper's eight vertical LSB-first pages, not row-major bitmap rows. The
raw-send control switches the receive path to raw-text mode, where notifications are decoded
incrementally as UTF-8 (including a character split across notifications) and logged as `RX`; RPC
framing is not applied in that mode.

## EPH1 hardware bridge

Phones cannot transmit Sub-GHz, read 125 kHz RFID, or drive 1-Wire. EPH1 is the framed protocol
between the app and a companion board (ESP32 or Raspberry Pi) that owns those radios. Both sides
are implemented: the app-side encoder/decoder is unit-tested, and
[`firmware/esp32_cc1101_bridge`](../firmware/esp32_cc1101_bridge) contains ESP32 firmware that
configures a CC1101 and a 1-Wire bus for real.

Frame layout:

```
0..3    "EPH1"
4       version (1)
5       sequence
6       command
7..8    payload length, little-endian
9..N-1  payload, where N = 9 + payload length
N..N+1  CRC-16/CCITT-FALSE (poly 0x1021, init 0xFFFF) over bytes 0..N-1, little-endian
```

Decoder rules: bad magic, wrong version, unknown command, oversized payload, truncated frame or a
CRC mismatch all return `null` (fail closed). The stream decoder keeps a bounded buffer and retains
an incomplete suffix, so a frame split across USB reads is reassembled without desynchronizing the
next one.

Commands:

| Code | Command | Payload |
| --- | --- | --- |
| 0x01 | PING | — |
| 0x02 | DEVICE_INFO | — (reply is UTF-8 text) |
| 0x10 | CC1101_RX_START | frequency (4 bytes LE), modulation |
| 0x11 | CC1101_RX_STOP | — |
| 0x12 | CC1101_TX | frequency (4 bytes LE), modulation, repeat, count (2 bytes LE), timings (2 bytes LE each) |
| 0x13 | CC1101_RX_EVENT | frequency (4 bytes LE), modulation, count (2 bytes LE), timings |
| 0x20 | ONEWIRE_READ | — (reply is the 8-byte ROM) |
| 0x21 | ONEWIRE_EMULATE | 8-byte ROM, or empty to stop |
| 0x30 | SDR_TUNE | frequency (4 bytes LE) |

Modulation values: `0` OOK/ASK, `1` 2-FSK, `2` GFSK. MSK requires packet mode and is rejected in
async serial mode. Frequencies must fall inside the CC1101 bands of 300–348, 387–464 and
779–928 MHz. `CC1101_TX` starts with an eight-byte prefix (frequency LE32, modulation, repeat,
count LE16) and the firmware reads the timings from offset 8; `CC1101_RX_EVENT` keeps its seven-byte
prefix (frequency LE32, modulation, count LE16). Durations are microseconds — the same model the
Flipper Zero uses for `.sub` files.

The existing USB-Serial transport (`UsbSerialSession`) carries the frames. The Hardware Bridge
screen sends `PING`, `DEVICE_INFO`, `CC1101_RX_START`, `CC1101_RX_STOP`, `CC1101_TX` and
`ONEWIRE_READ`, and decodes incoming `CC1101_RX_EVENT`/`ONEWIRE_READ` frames.

Firmware, pinout, build instructions and the command table are in
[`firmware/esp32_cc1101_bridge/README.md`](../firmware/esp32_cc1101_bridge/README.md).

## Not in this delivery

These require hardware, kernel support or vendor credentials that cannot be validated here, so they
are documented as planned rather than claimed as working:

- SDR receive/spectrum/IQ replay (RTL-SDR/HackRF). EPH1 has an `SDR_TUNE` slot reserved for a
  future SDR-capable board, but the reference ESP32 firmware answers `no-sdr`;
- MIFARE Classic key recovery and NTAG/Amiibo emulation (Android HCE cannot emulate those);
- Wi-Fi monitor mode, handshake capture and packet injection;
- BLE sniffer and HID-over-GATT tooling;
- EM4100/125 kHz LF front-end (the ESP32 firmware covers CC1101 and 1-Wire, not an EM4095 reader).

## Roadmap beyond this delivery

The items above are deliberately excluded because they need hardware or platform support, not
because they are missing UI. The intended order is:

1. **More EPH1 modules** — EM4095/RDM6300 for 125 kHz LF and an SDR-capable board (RTL-SDR/HackRF
   spectrum, ADS-B, POCSAG, IQ recording/replay). EPH1 already reserves `SDR_TUNE`; the reference
   ESP32 firmware answers `no-sdr` until such a board exists.
2. **BLE sniffer** — nRF52840 backend that streams pcap frames.
3. **Flipper One companion** — app as a remote screen/shell for a Linux/Raspberry Pi companion over
   Wi-Fi/BLE, with explicit authentication.
4. **Deep NFC and IR learn** — MIFARE Classic key recovery, NTAG/Amiibo, FeliCa/DESFire and NDEF
   editing through PN532/ACR122U, plus IR learning from a real remote. HCE cannot emulate those
   cards or receive IR.
5. **Plugin HAL** — protocol decoders and hardware modules exposed to the existing plugin system,
   plus capture sharing over QR, BLE or local Wi-Fi.

Items that are already software-only in this app (Bad USB browser, BLE HID, Wi-Fi analyzer,
captive-portal HTTP lab, network diagnostics, sensor readouts) are documented in their own
sections instead of being repeated here.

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
| iButton read/emulate | No | 1-Wire via EPH1 |
| SDR | No | RTL-SDR / HackRF over USB (planned) |
| BLE scan/advertise | Yes | — |
| BLE sniffer | No | nRF52840 |
| Wi-Fi monitor mode | No | USB adapter |

## Safety and legal notes

Only capture or replay signals you own or are explicitly authorized to test. Sub-GHz transmit
power, duty cycle and allowed frequencies depend on your jurisdiction; the reference firmware keeps
TX limited to the timings supplied in the request and clamps the repeat count. The Flipper RPC and
BLE bridge are generic transports: a writable/notify GATT pair is not a guarantee that the peer
speaks the Flipper schema.
