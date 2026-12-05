# Ethernet security diagnostics and BLE contact sharing

## Scope

This change adds passive Ethernet neighbor inspection and a validated vCard payload
foundation. It deliberately does not implement network disruption or unsolicited BLE
prompts. The existing Ethernet diagnostics screen remains the entry point for wired-network
inspection.

## Ethernet capabilities

- Detect Android Ethernet networks and interfaces through ConnectivityManager.
- Keep the existing network-bound DNS/TCP probes and read-only interface counters.
- Read complete IPv4 neighbor entries from /proc/net/arp when Android exposes that procfs
  file. Filter by interface and discard incomplete or malformed entries.
- Treat the result as a best-effort ARP cache snapshot. It is not packet capture, does not
  prove a device is online, and cannot reliably detect ARP spoofing by itself.

DHCP lease exhaustion, ARP flooding/spoofing, and CAM/MAC flooding are excluded because they
can interrupt connectivity for every client on a shared LAN. For authorized validation, use
an isolated lab, managed-switch/router diagnostics, and a purpose-built traffic generator with
explicit rate limits and a recovery plan.

## Android and iOS constraints

- Android NetworkInterface and ConnectivityManager expose interface metadata and routing
  state, not arbitrary Ethernet frame injection.
- ACCESS_NETWORK_STATE is needed for network state; INTERNET is already declared for network
  probes. Neither grants raw packet injection.
- Raw Ethernet sockets / packet injection generally require privileged access, a compatible
  kernel/driver, or a separate hardware adapter API. This implementation requests no root,
  Shizuku, VPN, or packet-capture privileges.
- iOS does not expose general Ethernet frame injection or unrestricted SCNetworkInterface
  access to ordinary App Store applications. A portable iOS implementation must stay within
  Network.framework / supported accessory APIs and their limitations.

## BLE contact sharing

BleContactPayload creates a bounded vCard 3.0 payload from manually entered fields. It does
not access the address book, advertise personal data, scan for devices, or send anything.

A transport implementation must use an explicit receiver-accepted session:
1. The sender chooses a nearby peer and taps **Send contact**.
2. The receiver's companion app displays the sender and requested fields.
3. The receiver taps **Accept** before the GATT server sends the payload.
4. Both sides display completion/cancel state; the sender can stop at any time.
5. No background auto-accept, contact-list harvesting, unsolicited link prompts, or automatic
   URL opening is permitted.

A custom message such as "Add [name] to your contacts" may be shown in the receiver's
confirmation screen. It must not be broadcast as a forced system notification. Links must be
displayed as inert text and opened only after the receiver explicitly taps them.

### Cross-platform interoperability

BLE advertisements are discovery hints, not a reliable channel for full contact records.
Legacy advertisements have a small payload budget. Use a documented GATT service and
characteristic protocol for data transfer. Android-to-Android can use an app-hosted GATT server;
iOS requires a companion app using CoreBluetooth and user-visible permission/confirmation.
Stock iOS, Samsung, Xiaomi, Vivo, and Android system UIs will not universally display arbitrary
custom contact prompts from a third-party BLE advertiser.

## Permissions

Already present in the Android manifest:
- ACCESS_NETWORK_STATE
- INTERNET
- BLUETOOTH_SCAN
- BLUETOOTH_CONNECT
- BLUETOOTH_ADVERTISE

Runtime Bluetooth permissions still need to be requested according to Android API level.
READ_CONTACTS is not required by this manually-entered payload codec. No new permissions are
added by this change.

## Validation

Run:

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
./gradlew :app:assembleDebug
```

Hardware validation should use a phone with a supported USB-C/OTG Ethernet adapter connected
to an isolated test router or managed switch. Confirm that the interface is visible, compare
the ARP snapshot with the router's client table, and verify DNS/TCP probes. Do not run flooding
tests against a household, campus, workplace, or public network.

For BLE, use two devices with the companion app installed. Verify that no payload is sent until
the receiver accepts, and test reject, timeout, disconnect, cancellation, malformed payload, and
oversized payload paths. A system-level contact prompt cannot be assumed on stock iOS or Android.
