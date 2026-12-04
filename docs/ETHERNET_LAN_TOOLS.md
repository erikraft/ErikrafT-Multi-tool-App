# Ethernet LAN tools

The Ethernet tools use Android's public connectivity APIs and operate on an Ethernet network only when Android exposes one with the `TRANSPORT_ETHERNET` transport.

## Available checks

- **Interface details:** interface name, assigned link addresses, default gateway, DNS servers, and MTU when available.
- **DNS lookup:** resolves one validated hostname or IPv4 literal through the selected Ethernet `Network`.
- **TCP connectivity:** opens one TCP connection to the entered host and port through that same `Network`, with a bounded connection timeout. It is not a port-range scanner.
- **Traffic counters:** reads interface RX/TX byte counters for a two-second sample on Android 12 (API 31) or newer. Android documents these counters as partial statistics, so they are useful for a rough rate estimate and not for packet capture or forensic analysis.

All user-entered host and port values are validated before use. The DNS and TCP checks are explicit user actions; the traffic sample only reads OS counters.

## USB Ethernet compatibility

A USB-C/OTG Ethernet adapter can work when the phone supports USB host mode and its Android kernel/ROM includes a driver for that adapter. Android must expose the resulting interface through `ConnectivityManager` as an Ethernet transport. The app cannot install missing kernel drivers or force an unsupported adapter to appear. Some phones may require a powered OTG hub.

If no Ethernet network is exposed, the Ethernet screens remain unavailable rather than silently routing tests over Wi-Fi or mobile data.

## Deliberate limitations

This Android implementation does **not** include Ethernet DoS/flooding, packet injection, MAC spoofing, VLAN frame injection, transparent Layer-2 bridging, promiscuous-mode capture, or MitM sniffing. These require capabilities and hardware/OS access that an ordinary Android application does not receive through public APIs, and several would disrupt or intercept other devices' traffic.

The Flipper One feature documentation describes dedicated hardware/network modes such as Ethernet bridging, passive sniffing, and layered LAN discovery. Those capabilities are not equivalent to what a regular Android phone plus an arbitrary USB adapter can safely expose.

## References

- [Android: Read network state](https://developer.android.com/develop/connectivity/network-ops/reading-network-state)
- [Android: Network API](https://developer.android.com/reference/android/net/Network)
- [Android: TrafficStats API](https://developer.android.com/reference/android/net/TrafficStats)
- [Flipper One: Network features](https://docs.flipper.net/one/general/features)
