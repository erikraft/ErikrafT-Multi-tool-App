# ESP32 CC1101 + 1-Wire EPH1 bridge

Companion firmware for the **EPH1 hardware bridge** in ErikrafT Multi-tool. The phone
cannot transmit Sub-GHz, read a 125 kHz/iButton tag over the air, or drive a 1-Wire
bus, so this board owns those radios and exposes them over USB serial using the same
framed protocol the app already speaks in `HardwareBridgeFrames.kt`.

This is real firmware, not a mock: it configures a CC1101 over SPI, timestamps every
level change on `GDO0` for RX, replays those timings for TX, and reads/emulates a
DS1990A iButton on a 1-Wire pin.

## Bill of materials

| Part | Notes |
| --- | --- |
| ESP32 dev module | Classic ESP32 (WROOM-32). ESP32-S3 needs a separate pin map and build environment. |
| CC1101 module | 315/433/868/915 MHz board with SPI + GDO0 exposed |
| 4.7 kΩ resistor | 1-Wire pull-up to 3.3 V |
| iButton reader | DS1990A contact reader, or a bare probe |
| 3.3 V supply | The CC1101 is **not** 5 V tolerant |

## Wiring

Default pins are defined at the top of `src/main.cpp`:

| Signal | ESP32 pin |
| --- | --- |
| CC1101 SCK | GPIO18 |
| CC1101 MISO | GPIO19 |
| CC1101 MOSI | GPIO23 |
| CC1101 CSN | GPIO5 |
| CC1101 GDO0 | GPIO4 |
| 1-Wire data | GPIO15 (4.7 kΩ pull-up to 3.3 V) |
| CC1101 VCC | 3.3 V |
| CC1101 GND | GND |

Keep the CC1101 antenna away from the ESP32 antenna. Power the CC1101 from a clean
3.3 V rail; brown-outs during TX show up as dropped frames.

## Build and flash

```bash
cd firmware/esp32_cc1101_bridge
pio run
pio run -t upload
pio device monitor
```

The board prints `[EPH1] ESP32 CC1101 bridge ready` at 115200 baud. In the app open
**Hardware Bridge → EPH1 bridge**, connect to the board's USB serial port and use
*Ping*, *Device info*, *Start RX* / *Stop RX*, *Test TX* and *1-Wire read*.

## Protocol

Frames are identical to `docs/FLIPPER_INTEROP.md`:

```
0..3   "EPH1"
4      version (1)
5      sequence
6      command
7..8   payload length, little-endian
9..N-1 payload
N..N+1 CRC-16/CCITT-FALSE (poly 0x1021, init 0xFFFF) over bytes 0..N-1, LE
```

### Commands implemented

| Code | Command | Request payload | Response |
| --- | --- | --- | --- |
| `0x01` | `PING` | — | `PING`, no payload |
| `0x02` | `DEVICE_INFO` | — | UTF-8 `ESP32 EPH1 CC1101 <version>` |
| `0x10` | `CC1101_RX_START` | freq LE32, modulation | empty ACK or `bad-*` |
| `0x11` | `CC1101_RX_STOP` | — | `CC1101_RX_EVENT` (if edges) + ACK |
| `0x12` | `CC1101_TX` | freq LE32, modulation, repeat, count LE16, timings LE16[] | empty ACK or `bad-*` |
| `0x13` | `CC1101_RX_EVENT` | — | freq LE32, modulation, count LE16, timings LE16[] |
| `0x20` | `ONEWIRE_READ` | — | 8-byte ROM (empty if no device) |
| `0x21` | `ONEWIRE_EMULATE` | 8-byte ROM | echoed ROM; empty payload disables |
| `0x30` | `SDR_TUNE` | freq LE32 | `no-sdr` (no SDR on this board) |

Modulation values: `0` OOK/ASK, `1` 2-FSK, `2` GFSK. MSK requires packet mode and is
rejected with `bad-modulation` because the bridge uses asynchronous serial transfer.
Frequencies are limited to the CC1101 bands of 300–348, 387–464 and 779–928 MHz.

### How RX works

`CC1101_RX_START` puts the CC1101 in asynchronous serial mode and attaches a
`CHANGE` interrupt to `GDO0`. Each edge stores the microseconds since the previous
edge (clamped to 65535). A burst is emitted when:

- the app sends `CC1101_RX_STOP` (answer uses the stop frame's sequence number), or
- the line stays quiet for 250 ms, or
- the on-board buffer reaches 508 timings.

This is the raw-timing model the Flipper Zero uses for `.sub` files, so captures can
be compared or replayed directly.

### How TX works

`CC1101_TX` switches `GDO0` to the asynchronous data input, keys the transmitter and
toggles the pin for each duration. The request has an eight-byte prefix (frequency
LE32, modulation, repeat, timing count LE16) followed by the durations. `repeat` is
clamped to 1–10 and every duration to at least 1 µs. TX is limited to the timings
supplied in the request; there is no stored replay library on the board.

### 1-Wire

`ONEWIRE_READ` runs a bus search and returns the first 8-byte ROM. The emulation path
answers a reset pulse with a presence pulse and clocks out the stored ROM on the
master's read slots. Emulation is best-effort and marked experimental: long cables
and slow masters can distort the slots, so read the real tag when accuracy matters.

## Safety

- Only operate on frequencies you are allowed to transmit on in your jurisdiction.
- The CC1101 PA is configured for roughly +10 dBm; do not connect a power amplifier
  or a DC-grounded antenna without a proper matching network.
- Replay only captures you own or have permission to use.
