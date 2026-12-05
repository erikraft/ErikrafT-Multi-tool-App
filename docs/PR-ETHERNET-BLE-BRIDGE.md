# feat: Add Ethernet diagnostics, BLE contact sharing, and Hardware Bridge

> Pull-request draft for `erikraft/ErikrafT-Multi-tool-App`.
> Companion documents: `docs/ETHERNET_SECURITY_LAB.md`,
> `docs/HARDWARE_BRIDGE_AND_CONTACT_SHARING.md`, `docs/DEVICE_INTEROPERABILITY.md`.

## 1. Title

`feat: Add Ethernet diagnostics, BLE contact sharing, and Hardware Bridge`

The original request proposed the title *"Add Ethernet DoS, BLE Contact Spam, and
Hardware Bridge Modules"*. This PR keeps the three-module structure but scopes the
first two modules to their non-destructive, consent-based implementations. Section 3
explains exactly why, with the platform constraints that make the attack variants
unavailable to a normal Android application and the project-policy reasons that keep
them out of this fork.

## 2. Description

This PR expands the app in three directions that share one design rule: **the phone may
observe, display, and share its own data, but it must not degrade third-party networks or
push unsolicited prompts onto other people's devices.**

- **Ethernet Lab** — detects a USB-C/USB-A Ethernet adapter through the Android network
  stack, reports link properties, runs a single bounded DNS/TCP check through the wired
  network, samples interface counters, and now reads the kernel ARP neighbour table for
  the active wired interface and flags duplicate IP-to-MAC mappings as a passive
  diagnostic.
- **BLE Contact Sharing** — builds a validated vCard, renders a QR code, exposes an
  opt-in BLE service beacon that carries *only* a service UUID, and hands the vCard to
  the Android Sharesheet. Contact bytes are transmitted only by explicit user action.
- **Hardware Bridge** — talks to Arduino-compatible boards over USB Host serial, sends a
  small read-only command allowlist to Flipper Zero, and adds a read-only Linux-console
  mode for Flipper One. The bridge never becomes a generic shell for connected hardware.

The three modules reuse the existing `UsbSerialSession`, `BleContactPayload`, and
`EthernetDiagnosticsScreen` code instead of duplicating transport logic.

## 3. Scope decision: why this PR does not ship DoS or prompt-injection spam

This section is part of the technical review, not a disclaimer.

### 3.1 Ethernet DoS (DHCP starvation / ARP flood / MAC flooding)

A normal Android application cannot implement any of these as described:

| Requirement | Reality on stock Android |
| --- | --- |
| Send raw Ethernet frames (ARP, DHCP broadcast at L2) | Apps have no `CAP_NET_RAW`, no `AF_PACKET` socket, and no promiscuous access. `java.net.DatagramSocket` only emits normal UDP datagrams through the kernel; it cannot forge Ethernet headers or source MAC addresses. |
| Access the USB Ethernet adapter directly | The kernel network driver owns the adapter and exposes it as a normal `Network`. The app sees `ConnectivityManager`/`LinkProperties`, not the NIC. `UsbManager` access does not grant frame injection. |
| Exhaust a DHCP pool | Requires transmitting DHCP DISCOVERs with many distinct client MACs, i.e. L2 spoofing. Not possible from the app sandbox without root and a raw-socket path. |
| Overflow a switch CAM table | Requires thousands of frames with random source MACs. Same blocker. |

So the "mobile compatible, no root" premise is not achievable on Android. A root-only
implementation would additionally be a destructive traffic generator aimed at networks
the app cannot verify the user owns — the repository's stated product principles
(`README.md`, "Protect users") already exclude denial-of-service features. The module
therefore ships as **detection and diagnostics**, which is the part that is both
implementable and useful:

- Is the wired link up, and which interface carries the default route?
- Are addresses, gateway, DNS and MTU what the DHCP server handed out?
- Does the kernel ARP table show an IP claiming two different MACs?
- Are interface counters moving in a way that suggests a loop or a broadcast storm?

Those four questions answer the real operational need behind "DHCP starvation detector",
"ARP instability" and "MAC-table pressure" without generating traffic.

### 3.2 BLE "Add [Name] to contacts" prompt injection

The requested behaviour is also not reachable from a generic BLE advertisement:

- BLE advertising PDUs are **one-way** (ADV_IND/ADV_NONCONN_IND). They carry at most
  31 bytes of payload (extended advertising: more, but still receiver-filtered). They
  cannot open a native dialog by themselves.
- iOS "Proximity Pairing" / Continuity prompts are triggered by **Apple-defined
  manufacturer data** and are honoured only by Apple devices that validate the format.
  They are not a public cross-vendor contact API, and they are not a documented way to
  add a contact.
- Android **Fast Pair** requires Google-reserved model IDs and, for several flows,
  server-side validation of the device's anti-spoofing key. A random advertisement will
  be ignored or shown as a generic "device wants to pair" notification, not an
  "Add contact" card.
- Samsung / Xiaomi / Vivo quick-share and "nearby device" prompts are vendor-private
  services. There is no documented advertisement that makes them import an arbitrary
  contact.
- Even where a vendor prompt can be triggered, broadcasting it to every phone in range is
  unsolicited spam directed at people who did not opt in. That is excluded by the
  project principles and by basic user-protection design.

What this PR ships instead is the legitimate version of the same user story — *"send my
contact to someone who wants it"*:

1. The sender fills in name, phone, email and website.
2. The app validates and encodes a vCard 3.0 (`BleContactPayload`).
3. The receiver gets the card through the Android Sharesheet, a QR code, or an opt-in BLE
   service beacon that advertises only a UUID; the actual card is transferred only after
   the receiver acts on it.

## 4. Changes

### 4.1 New files

| File | Purpose |
| --- | --- |
| `app/src/main/java/com/erikraft/tool/network/ArpConflictDetector.kt` | Groups complete ARP-cache entries by (interface, IPv4) and reports duplicate IP-to-MAC mappings; bounded text formatter for the UI. |
| `app/src/test/java/com/erikraft/tool/network/ArpConflictDetectorTest.kt` | Unit tests for single-MAC, duplicate-MAC, cross-interface and ordering cases. |
| `docs/PR-ETHERNET-BLE-BRIDGE.md` | This document. |

### 4.2 Modified files

| File | Change |
| --- | --- |
| `network/EthernetDiagnosticsScreen.kt` | Adds an ARP-cache card: read-only snapshot for the detected interface, entry count, conflict list, bounded rendering. State resets when the interface is refreshed. |
| `hardware/bridge/HardwareBridgeProtocol.kt` | Adds `FLIPPER_ONE` target with a read-only Linux allowlist (`UNAME`, `IP_ADDR`, `DISK`, `UPTIME`, `UPTIME_INFO`). |
| `hardware/bridge/HardwareBridgeScreen.kt` | Adds the Flipper One target button. |
| `hardware/bridge/HardwareBridgeProtocolTest.kt` | Covers Flipper One mapping and rejects arbitrary shell input and command chaining. |
| `res/values/strings.xml` | New ARP and Flipper One strings. |

### 4.3 Dependencies

No new dependencies. The bridge uses the existing `usb-serial-for-android`
(`com.github.mik3y:usb-serial-for-android`) integration already present in
`UsbSerialSession`; BLE uses the platform `BluetoothLeAdvertiser`; ARP parsing uses
`/proc/net/arp` through the existing `ArpCacheSnapshot` helper.

## 5. Technical implementation details

### 5.1 Ethernet module

#### Adapter enumeration

`ConnectivityManager` is the only supported path. `NetworkInterface` is used to read
addresses; `LinkProperties` supplies routes, DNS and MTU. USB enumeration is *not* used to
open the NIC.

```kotlin
fun findEthernetNetwork(context: Context): Network? {
    val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
    return cm.allNetworks.firstOrNull { network ->
        cm.getNetworkCapabilities(network)
            ?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
    }
}

fun describe(context: Context): EthernetSnapshot? {
    val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
    val network = findEthernetNetwork(context) ?: return null
    val link = cm.getLinkProperties(network) ?: return null
    return EthernetSnapshot(
        network = network,
        interfaceName = link.interfaceName ?: return null,
        addresses = link.linkAddresses.map { it.toString() },
        gateway = link.routes.firstOrNull { it.isDefaultRoute }?.gateway?.hostAddress,
        dnsServers = link.dnsServers.mapNotNull { it.hostAddress },
        mtu = link.mtu,
    )
}
```

`TrafficStats.getRxBytes(iface)` / `getTxBytes(iface)` sample interface counters on API 31+.
They measure, they do not transmit.

#### Passive ARP conflict detection

The detector is pure Kotlin, so it is unit-testable without a device:

```kotlin
internal data class ArpConflict(
    val address: String,
    val interfaceName: String,
    val hardwareAddresses: List<String>,
)

internal fun detectArpConflicts(entries: List<ArpCacheEntry>): List<ArpConflict> =
    entries
        .groupBy { it.interfaceName to it.address }
        .mapNotNull { (key, group) ->
            val macs = group.map { it.hardwareAddress }.distinct().sorted()
            if (macs.size < 2) null
            else ArpConflict(key.second, key.first, macs)
        }
        .sortedWith(compareBy({ it.interfaceName }, { it.address }))
```

The UI states explicitly that a conflict may be a legitimate failover or adapter swap and
is not proof of spoofing. No automatic remediation is attempted.

#### What the UI exposes

- Interface name, addresses, gateway, DNS, MTU.
- One DNS lookup and one TCP connection attempt, both bound to the active Ethernet
  `Network` (`network.getByName` / `network.socketFactory`).
- 2-second RX/TX sample from interface counters.
- ARP snapshot with conflict highlighting.

### 5.2 BLE contact-sharing module

#### vCard construction (existing, validated)

```kotlin
val payload: ByteArray = BleContactPayload.encode(
    BleContact(
        displayName = name,
        phoneNumber = phone.ifBlank { null },
        emailAddress = email.ifBlank { null },
        websiteUrl = website.ifBlank { null },
    ),
)
```

The encoder enforces a 4 KiB cap, strips ISO control characters, requires at least one of
phone/email, and validates phone, email and absolute HTTP(S) URL formats.

#### Advertisement

The beacon is deliberately data-free:

```kotlin
val settings = AdvertiseSettings.Builder()
    .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_POWER)
    .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_LOW)
    .setConnectable(false)
    .setTimeout(0)
    .build()

val data = AdvertiseData.Builder()
    .addServiceUuid(ParcelUuid(serviceUuid))
    .setIncludeDeviceName(false)
    .build()

advertiser.startAdvertising(settings, data, callback)
```

Nothing in the advertisement identifies the sender, and no contact data is broadcast.
The receiver learns the UUID, decides to act, and then receives the card through the
Sharesheet or QR code.

#### Receiver-side transfer (next milestone, optional)

A follow-up can add a `BluetoothGattServer` that exposes one read characteristic with the
vCard and one write characteristic for an explicit `ACCEPT` token. The server starts only
after the user taps "Make me discoverable", stops on a 60-second timeout, and refuses
reads until the receiver writes the token. That keeps the transfer receiver-mediated
without relying on vendor prompt injection.

### 5.3 Hardware Bridge

#### Arduino over USB Host serial

```kotlin
val session = UsbSerialSession(context, listener)
usbManager.requestPermission(device, permissionIntent)

// after EXTRA_PERMISSION_GRANTED:
session.connect(device, UsbSerialSettings(baudRate = 115200))

// allowlisted command, newline-terminated
session.write(HardwareBridgeProtocol.encodeCommand(target, "GET_STATUS"))
```

The receiving sketch implements the matching verbs:

```cpp
// Arduino side (example contract)
void loop() {
  if (!Serial.available()) return;
  String cmd = Serial.readStringUntil('\n');
  cmd.trim();
  if (cmd == "LED_ON")       { digitalWrite(LED_BUILTIN, HIGH); Serial.println("OK LED_ON"); }
  else if (cmd == "LED_OFF") { digitalWrite(LED_BUILTIN, LOW);  Serial.println("OK LED_OFF"); }
  else if (cmd == "READ_SENSOR") { Serial.println(analogRead(A0)); }
  else if (cmd == "GET_STATUS")  { Serial.println("READY"); }
  else Serial.println("ERR UNKNOWN");
}
```

Writes go through the existing `BoundedWriteQueue` (4 KiB pending cap), so a misbehaving
sketch or a stalled USB endpoint cannot grow memory without bound.

#### Flipper Zero over USB serial

The Zero exposes a USB CDC serial console. The bridge sends only documented read-only CLI
queries:

```text
help
device_info
power info
storage info
```

These are text commands, not the protobuf RPC session. The protobuf path (`PB.Main` with
`PB_System.DeviceInfoRequest`, `PowerInfoRequest`, `PB_Storage.InfoRequest`) is the right
long-term integration and is described below as the next milestone.

#### Flipper One over USB gadget serial

Flipper One is a Linux computer (Rockchip RK3576, 8 cores, dual Gigabit Ethernet, Wi-Fi 6E,
M.2 Key B, GPIO, USB-C gadget). With a single USB-C cable it can present a network
adapter, a CDC-ACM serial port, mass storage, and SSH. This PR adds a `FLIPPER_ONE`
target whose allowlist is limited to side-effect-free inspection:

| App command | Sent to device |
| --- | --- |
| `UNAME` | `uname -a` |
| `IP_ADDR` | `ip -brief addr` |
| `DISK` | `df -h` |
| `UPTIME` | `uptime` |
| `UPTIME_INFO` | `uptime -p` |

The command field is not a shell: input is uppercased, matched against the map, and
rejected otherwise. `UNAME; reboot`, `rm -rf /`, and control characters all fail
validation (covered by tests). Deeper administration belongs in an SSH client, not in
this bridge.

#### Flipper Zero protobuf RPC (next milestone)

Flipper's protobuf RPC is the documented programmatic API. A future `FlipperRpc` client
should:

1. Open the USB CDC or BLE serial channel.
2. Frame each `PB.Main` message with the RPC start marker, a command byte and a varint
   length (the framing used by `flipperzero-protobuf`).
3. Use `command_id` to correlate responses and `has_next` for multi-part replies.
4. Restrict the exposed surface to read-only messages: `DeviceInfoRequest`,
   `PowerInfoRequest`, `Storage.InfoRequest`, `ProtobufVersionRequest`, `PingRequest`.
5. Decode into typed Kotlin models with size limits; never forward raw bytes to a shell.

This is intentionally not implemented in this PR because it requires a versioned
protobuf codec and hardware-in-the-loop testing against multiple firmware branches
(official, Unleashed, Momentum). Shipping a half-tested RPC client would be worse than the
current text allowlist.

## 6. UI/UX changes

No new top-level tab is required. The existing entries are extended:

- **Network → Ethernet diagnostics**
  - Existing interface card, DNS/TCP checks, traffic monitor.
  - New **ARP neighbour cache** card: "Read ARP cache" button, entry count, conflict
    badge, up to eight rendered rows, and a bounded conflict list.
  - Copy explains that the view is read-only and that conflicts are not proof of an
    attack.
- **Bluetooth → BLE Contact Share**
  - Contact form, "Generate contact card", QR preview, "Share vCard".
  - BLE section with service UUID field, start/stop beacon, and a note that only the UUID
    is advertised.
- **Hardware → Hardware Bridge**
  - Discover devices, connect/disconnect, target selector now with three options:
    Arduino, Flipper Zero, Flipper One (Linux console).
  - Command field with allowlist hint, send button, status line, and a scrollable log.
  - Safety note states that the bridge does not execute arbitrary shell commands or
    trigger radio attacks.

Interaction rules: every long operation is cancellable from the same screen, state resets
on interface change, and the log is capped (80 lines × 512 chars) to protect the UI thread.

## 7. Testing plan

### 7.1 Automated (JVM)

```bash
./gradlew :app:testDebugUnitTest --tests 'com.erikraft.tool.network.*' \
                                 --tests 'com.erikraft.tool.hardware.*' \
                                 --tests 'com.erikraft.tool.ble.contacts.*'
```

Covered by this PR:

- ARP parsing (existing) plus conflict grouping, cross-interface isolation, deterministic
  ordering, bounded formatting.
- Hardware command allowlist for Arduino, Flipper Zero, and Flipper One; rejection of
  arbitrary input, chained commands, and control characters.
- vCard validation and encoding (existing).

### 7.2 Manual — Ethernet

1. Connect a supported USB-C Ethernet adapter to a phone that exposes
   `TRANSPORT_ETHERNET`; confirm the interface card populates.
2. Attach the adapter to a lab switch/router you own.
3. Tap **Read ARP cache**; confirm entries appear or the "restricted by Android" message is
   shown. Never present "0 entries" as proof that the network is clean.
4. Trigger a legitimate IP conflict in the lab (two hosts, same static IP, different MACs)
   and confirm the conflict badge appears.
5. Run DNS/TCP checks and confirm they use the wired network, not Wi-Fi or cellular.

### 7.3 Manual — BLE

1. Generate a card with name + phone; confirm QR renders and Sharesheet opens.
2. Start the beacon on Android 12+ after granting `BLUETOOTH_ADVERTISE` and
   `BLUETOOTH_CONNECT`.
3. Scan from a second phone with a generic BLE scanner: confirm only the service UUID is
   visible, no contact data.
4. Repeat with a malformed email/phone and confirm validation fails.
5. Verify the beacon stops on screen exit (`DisposableEffect`).

### 7.4 Manual — Hardware bridge

- Arduino: flash the example contract sketch, connect over OTG, send each allowlisted
  command, confirm the RX log matches.
- Flipper Zero: connect over USB serial, send `device_info` and `power info`; confirm
  output across at least one official and one community firmware build.
- Flipper One: when hardware is available, connect the USB gadget serial port, send
  `UNAME`/`IP_ADDR`/`DISK`; confirm read-only queries and rejection of chained input.
- Disconnect mid-write and confirm the session reports an error without crashing.

## 8. Notes and limitations

- **Battery.** BLE advertising at low power and short TCP probes are cheap; continuous
  ARP polling is not. The ARP view is snapshot-on-demand, not a poller. A future monitor
  mode must be a foreground service with an explicit stop action.
- **Android version.** `minSdk` 26. Per-interface `TrafficStats` needs API 31+;
  `BLUETOOTH_ADVERTISE`/`CONNECT` runtime permissions apply on API 31+.
- **Hardware.** USB Host/OTG, adapter chipset support, and cable power are device-specific.
  `TRANSPORT_ETHERNET` is not universal.
- **Root.** None of the implemented features require root. Nothing silently falls back to
  Wi-Fi or cellular.
- **No denial of service.** DHCP starvation, ARP flooding, and CAM exhaustion are excluded
  by platform capability and by project policy. PRs that add them will be closed.
- **No BLE prompt injection.** Vendor "add contact" prompts are receiver-mediated and
  vendor-private. The module shares the user's own card with consent instead.
- **Flipper One is pre-release.** Monitor mode / packet injection are roadmap items, not
  guaranteed capabilities. The bridge only promises read-only inspection over the
  documented serial gadget.

## 9. Rollout

1. Land the ARP detector and Flipper One allowlist (this PR).
2. Add the GATT contact-transfer server behind an explicit opt-in toggle.
3. Add `FlipperRpc` with a versioned protobuf codec and hardware-in-the-loop tests.
4. Only then consider a foreground "network health monitor" that samples ARP and counters
   on a schedule and exports a redacted report.
