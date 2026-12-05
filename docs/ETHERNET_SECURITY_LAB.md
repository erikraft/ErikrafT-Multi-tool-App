# Ethernet Security Lab — Technical Proposal

> Status: proposal and implementation boundary. This document does not claim that packet capture or attack generation is implemented.

## Summary

Add an **Ethernet Security Lab** for Android phones connected to supported USB-C/USB-A Ethernet adapters. The first milestone is diagnostic: discover the active wired network, report adapter/network capabilities, monitor link changes and reachability, and present defensive indicators for DHCP exhaustion, ARP instability, and suspicious MAC-table behavior only when trustworthy telemetry is available.

The app remains Android-first. iOS is a separate future project: SCNetworkInterface does not grant raw Ethernet frame access to ordinary App Store applications.

## Scope and safety boundary

Included:
- Active Ethernet discovery and network validation.
- Addresses, routes, DNS, gateway reachability, and DHCP metadata only where Android exposes them.
- Passive anomaly indicators from supported capture sources, managed-switch telemetry, or user-imported PCAP files.
- Offline simulations using synthetic events and counters without transmitting frames.
- Arduino/ESP32 serial telemetry and documented Flipper RPC/CLI interoperability.

Excluded:
- DHCP pool exhaustion, forged ARP floods, CAM/MAC exhaustion, raw Ethernet injection, or traffic generators intended to degrade a network.
- BLE advertising spam or deceptive prompts to nearby people.

The detector must never claim to observe ARP/CAM state when its source cannot expose it. Display **Unavailable** rather than infer.

## Platform constraints

### Android
- Use ConnectivityManager and NetworkCapabilities to identify the active Ethernet transport.
- Use NetworkInterface to enumerate interfaces and addresses; interface presence alone does not prove it carries the active default route.
- Use LinkProperties for addresses, routes, DNS servers, and interface name.
- Normal app sockets use the Android network stack; they do not provide arbitrary Layer 2 access.
- VpnService can provide user-consented IP-layer observation for traffic routed through the VPN. It does not expose arbitrary Ethernet headers or switch CAM tables.
- USB Host support depends on the phone, kernel, and network driver. A generic USB Ethernet dongle is not automatically compatible.
- Root/raw sockets are not part of the baseline. Never silently fall back to Wi-Fi or cellular when Ethernet is absent.

### iOS
This repository currently builds Android only. SCNetworkInterface is not a public raw Ethernet injection API. A future iOS companion should use supported Network.framework diagnostics and documented accessory protocols; do not promise raw sockets, promiscuous capture, or injection without a documented entitlement and hardware path.

## Detection model

| Signal | Safe detector behavior | Evidence required |
| --- | --- | --- |
| DHCP exhaustion | Flag repeated DHCP failures, NAKs, or lease-allocation errors only when visible in an authorized capture/log source. | DHCP server logs or a capture source exposing DHCP. |
| ARP instability | Count conflicting IP-to-MAC observations and gratuitous ARP bursts in an authorized capture. | Ethernet/ARP-capable capture; VPNService alone is insufficient. |
| MAC/CAM pressure | Report switch-provided MAC-table utilization, port-security events, or an imported managed-switch diagnostic only. | Authenticated switch telemetry/API or administrator-provided export. |
| Link instability | Track Ethernet transport availability, interface changes, and reachability transitions. | Android connectivity callbacks and LinkProperties. |

Use rolling windows, bounded memory, and conservative heuristic thresholds. No automatic remediation should disable ports, renew leases, or change router configuration.

## UI proposal

- Adapter card: interface name, link state, adapter/driver details if available, addresses, gateway, DNS, and capability state.
- Modes: **Diagnostics** and **Offline simulation**. No attack mode.
- Start/Stop monitoring with immediate cancellation.
- Counters: observed events, DHCP anomalies, ARP conflicts, link transitions, and capture source. Display N/A when unsupported.
- Target: active Ethernet network and gateway; never substitute another transport silently.
- Status: Ready, Monitoring, No Ethernet, Permission required, Unsupported capture source, or Error.
- Export: redacted JSON/CSV with timestamps, source, app version, and limitations.

## Android implementation sketch

Safe Kotlin building block: discover the active Ethernet network and report its properties. It does not open raw sockets or transmit packets.

~~~kotlin
package com.erikraft.tool.network.ethernet

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities

data class EthernetSnapshot(
    val network: Network,
    val interfaceName: String?,
    val addresses: List<String>,
    val routes: List<String>,
    val dnsServers: List<String>,
)

class EthernetDiagnostics(context: Context) {
    private val connectivity =
        context.getSystemService(ConnectivityManager::class.java)

    fun snapshot(): EthernetSnapshot? {
        val network = connectivity.activeNetwork ?: return null
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return null
        if (!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
            return null
        }

        val link = connectivity.getLinkProperties(network) ?: return null
        return EthernetSnapshot(
            network = network,
            interfaceName = link.interfaceName,
            addresses = link.linkAddresses.map { it.toString() },
            routes = link.routes.map { it.toString() },
            dnsServers = link.dnsServers.map { it.hostAddress.orEmpty() },
        )
    }
}
~~~

Production integration must dispatch connectivity callbacks to a lifecycle-aware owner, unregister callbacks on disposal, and avoid retaining stale Network objects after link changes. Validate all external input and imported capture metadata with typed models, size limits, and strict parsing.

## Implemented diagnostics

The current screen reads interface state, runs one DNS lookup and one TCP connection
attempt bound to the wired network, samples interface byte counters on API 31+, and reads
a snapshot of the kernel ARP neighbour table for the detected interface. Duplicate
IP-to-MAC mappings are reported by `ArpConflictDetector` as a passive observation: they
can be caused by failover or an adapter change and are not proof of spoofing. The ARP view
never transmits frames and never attempts remediation.

## Permissions

- ACCESS_NETWORK_STATE: required to inspect active network and capabilities.
- INTERNET: only if the feature performs gateway/service reachability or remote diagnostics using normal sockets.
- No location permission is inherently required merely to inspect Ethernet transport state. Existing Wi-Fi scan features may have separate requirements.
- FOREGROUND_SERVICE and an appropriate foreground-service type may be needed only for a genuinely long-running monitoring session that meets Android policy requirements.
- **USB Host mode** (the phone is the host and the Ethernet adapter/USB peripheral is the device): Android uses `UsbDevice` APIs. If the app communicates with the peripheral directly through the USB Host API, request per-device access with `UsbManager.requestPermission(usbDevice, pendingIntent)`. A standard USB Ethernet adapter handled by the Android kernel/network stack normally appears as an Ethernet network; this diagnostic module should use the network APIs and does not need to claim USB-device permission merely to inspect that network.
- **USB accessory mode** (the external hardware is the host and the phone is the accessory): Android uses `UsbAccessory` APIs. If the app communicates with the accessory through the USB accessory API, request access with `UsbManager.requestPermission(usbAccessory, pendingIntent)`. This is a different connection role and is not the normal mode for a phone-connected USB Ethernet adapter.

Do not add root, CAP_NET_RAW, or packet-injection permissions to the baseline. Android apps cannot obtain Linux capabilities merely by declaring them in the manifest.

## Arduino and ESP32 bridge

Reuse the existing USB-serial session layer described in DEVICE_INTEROPERABILITY.md. Add a typed telemetry protocol only after selecting and testing exact board firmware. Suggested messages: adapter identity, link state, counters, and sensor telemetry. Validate message length, schema version, numeric ranges, and checksum; cap queues and provide cancellation/reconnect handling. Do not send attack commands.

## Flipper Zero / Flipper One interoperability

Treat Flipper connectivity as a separate transport/backend, not a generic USB serial feature. Begin with documented RPC/CLI operations and read-only device information. Negotiate protocol/firmware versions, validate responses, and use fixtures captured from supported firmware versions. Do not assume Flipper One shares the same transport or firmware API as Flipper Zero. Firmware flashing, arbitrary command execution, and unsupported app formats are out of scope.

## BLE companion behavior

A future BLE companion may advertise a clearly labelled, user-configured demo beacon for owned test devices, with a short duration, explicit start/stop, and visible device identity. A custom text field may be displayed locally or sent to an explicitly paired/consenting test device through a documented GATT characteristic. Do not implement unsolicited BLE spam or deceptive “Add [Name] to contact list” prompts to nearby people.

## Dependencies

No packet-injection or capture dependency is required for the first milestone. Use Android platform APIs for network state. If PCAP import is added later, select a maintained parser after reviewing its license, parser limits, malformed-file handling, and fuzz tests. External capture hardware needs a documented protocol and tested compatibility matrix.

## Test plan

1. Unit-test transport selection, null/stale network handling, interface parsing, and typed event aggregation with fake inputs.
2. Test no adapter, unsupported adapter, supported USB Ethernet, unplug/replug, DHCP unavailable, static IP, IPv4-only, and dual-stack networks.
3. Verify the module never reports Ethernet when the active network is Wi-Fi/cellular.
4. Verify counters remain N/A when their source cannot expose the corresponding protocol.
5. Test imported PCAP parsing with sanitized fixtures and malformed/oversized files.
6. Test real supported phones/adapters and record model, Android build, adapter VID/PID, driver, and test date.
7. Validate detectors with synthetic fixtures and offline simulations; no DoS test is part of this PR.

## Acceptance criteria

- No attack/flood/spam traffic is generated.
- Ethernet detection is based on the active Android network, not interface-name guesses.
- Monitoring is cancellable, bounded, lifecycle-aware, and does not silently change network routes.
- Unsupported capabilities are explicit and counters never fabricate observations.
- Unit tests cover parser/state logic; real-device compatibility remains unverified until evidence is recorded.
- Existing tools and project licensing/attribution remain unchanged.
