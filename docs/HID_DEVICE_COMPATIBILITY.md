# BLE spam tuning, O.MG cable and HID device compatibility

This document covers three related changes:

1. reliability tuning for the BLE spam advertisers,
2. management of the **O.MG cable** over its local WebSocket API,
3. notes on **"Microlord operator"** compatibility and the generic HID/BadUSB path.

Use these tools only on devices, cables and networks you own or are explicitly authorised to test.

---

## 1. BLE spam reliability

Some phones advertise the first few payloads fine and then stall, so the spam "works, but takes
a while to start". The cause is the Bluetooth controller still tearing down the previous
advertise when the next one begins:

- `ADVERTISE_FAILED_ALREADY_STARTED` when a stop has not completed,
- `ADVERTISE_FAILED_TOO_MANY_ADVERTISERS` when several spam modes overlap,
- `ADVERTISE_FAILED_DATA_TOO_LARGE` when a payload does not fit the negotiated length.

### What changed

- **Serialized starts/stops.** Every `BluetoothAdvertiser` now shares one lock, so the
  per-spammer threads can no longer race each other on the single controller advertising engine.
- **Reclaim a stuck advertiser.** A start clears any previous active set first, and an
  `ALREADY_STARTED` failure immediately stops the old set so the next attempt can succeed.
- **Adaptive interval (`BleSpamTuner`).** Start failures are counted; after three consecutive
  failures the rotation interval (`Helper.delay`) widens automatically and then relaxes back
  toward the user's value after sustained success. This turns a permanently "slow" start into a
  short ramp on struggling controllers without slowing capable ones.
- **Extended → legacy fallback** still kicks in on `DATA_TOO_LARGE`, and now feeds the tuner too.

### Using it

The BLE spam screen (Bond spam card) has a **"Ajuste automático de compatibilidade"** switch:

- On (default): the interval adapts on its own; the current effective value is shown under the
  switch.
- Off: the delay slider value is used verbatim (fixed interval).

The preference is stored in `AppSettings` (`spam_autotune`, `spam_delay`).

---

## 2. O.MG cable

The O.MG cable exposes an **unencrypted WebSocket management API** on its Wi-Fi network. The
protocol (documented by the `mame82/nmap-omg-cable` project) is:

- Endpoint: `ws://<cable-ip>/d/ws/issue` (default AP IP `192.168.4.1`, port 80).
- Commands are tab-separated ASCII. The ones this app uses:

  | Command | Meaning |
  | --- | --- |
  | `FR<addr>\t<len>` | read flash: 8-digit zero-padded decimal address + 4-digit length |
  | `CN1` | erase the sensitive data regions (payloads, Wi-Fi settings) |
  | `CD1` | full erase — the cable's self-destruct |

  Useful flash addresses: boot-enabled `0x7f800`, boot slot `0x7f810`, payload slots
  `0xa9000` / `0xaa000` / `0xab000`, external IP `0xb0000`.

### App usage

1. Plug the cable's USB into power (the implant powers its Wi-Fi) and join its network, or place
   the phone on the same LAN as the cable.
2. **Other → Cabo O.MG**.
3. Enter the cable IP (default `192.168.4.1`) and press **Detectar cabo** — the app connects,
   performs the WebSocket upgrade and the echo test.
4. **Ler slots** dumps boot-enabled, the boot slot, the three payload slots and the external IP.
   Slot contents are shown as text when printable, otherwise as hex.
5. **Apagar dados** sends `CN1`; **Autodestruição** (with a confirmation dialog) sends `CD1`.

### Limitations (honest)

- The app reads and erases over the documented flash API. It does **not** ship a guessed
  DuckyScript→triplet encoder: payload authoring/upload uses the cable's own web UI, and the app
  shows slot contents raw (text or hex). If a verified triplet codec is wanted, it needs the
  firmware's `[cmd,mod,key]` command table.
- The management API is unauthenticated; the cable's own documentation treats the Wi-Fi network
  as the security boundary.

---

## 3. "Microlord operator"

I could not find a public specification for a device or firmware named **"Microlord operator"**
(GitHub search for `microlord` returns only unrelated personal repositories). So no API has been
invented for it. Two concrete compatibility paths exist today:

- **If it speaks the same esp82xx WebSocket API** as the O.MG cable, point the **Cabo O.MG** screen
  at its IP — that path is device-agnostic.
- **If it is a USB/BLE HID injector**, it is already covered by the app's HID stack:
  `hid/` (`HidPcWorkspace`, `UsbHostHidController`, `KeyboardService`) executes the
  `assets/bad_usb_scripts/*.txt` DuckyScript payloads through `DuckyUtils` over USB-host,
  Bluetooth HID or root.

To wire the exact Microlord interface, share the transport it uses (serial? HTTP? its own CLI?)
and the endpoint/commands, and the client will be added next to `OmgCableClient`.

---

## 4. Files

| Purpose | File |
| --- | --- |
| Adaptive BLE tuning | `app/src/main/java/com/erikraft/tool/BleSpamTuner.kt` |
| Advertiser reliability | `app/src/main/java/com/erikraft/tool/BluetoothAdvertiser.kt` |
| Tuner preference | `app/src/main/java/com/erikraft/tool/Helper.kt` |
| O.MG WebSocket client | `app/src/main/java/com/erikraft/tool/usb/OmgCableClient.kt` |
| O.MG screen | `app/src/main/java/com/erikraft/tool/usb/OmgCableScreen.kt` |
