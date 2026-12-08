# Tuya smart plug — local control guide

How this project controls a Tuya-compatible smart plug from the LAN with no cloud
round-trip, and how to obtain the two secrets it needs: the **Device ID** (`gwId`)
and the 16-byte **Local Key**.

- Android: `app/src/main/python/tuya_local.py` (Chaquopy) + `com.erikraft.tool.tuya.*`
- Linux desktop: `desktop/.../tools/iot/TuyaClient.java` + `TuyaPlugTool.java`
- Both speak the same wire protocol; the key never leaves the device.

---

## 1. Obtaining the Device ID and Local Key

### 1a. Tuya IoT Platform (recommended, official)

1. Register at <https://iot.tuya.com> and create a **Cloud project**
   (Data Center region must match the app account region, e.g. `eu`, `us`, `in`, `cn`).
2. In the project, **Devices → Link Devices → Link with app account** and sign in with
   the *Smart Life / Tuya Smart* account that owns the plug. All its devices are listed.
3. Read the credentials through the OpenAPI. Authentication uses an HMAC-SHA256
   signature:

   ```
   t             = current time in milliseconds
   stringToSign  = client_id + [access_token] + t
   sign          = hex( HMAC_SHA256(stringToSign, client_secret) )
   headers       : client_id, sign, t, [access_token], sign_method: HMAC-SHA256
   ```

   Get a token:

   ```bash
   curl -s "https://openapi.tuyaeu.com/v1.0/token?grant_type=1" \
     -H "client_id: <CLIENT_ID>" \
     -H "t: <MILLIS>" \
     -H "sign: <HMAC_SHA256(client_id + t)>"
   ```

   List the linked devices (returns `id`, `local_key`, `ip`, `product_id`):

   ```bash
   curl -s "https://openapi.tuyaeu.com/v1.0/users/<UID>/devices" \
     -H "client_id: <CLIENT_ID>" -H "access_token: <TOKEN>" \
     -H "t: <MILLIS>" -H "sign: <HMAC_SHA256(client_id + token + t)>"
   ```

   Or query one device directly, which returns `local_key`:

   ```bash
   curl -s "https://openapi.tuyaeu.com/v1.0/devices/<DEVICE_ID>" \
     -H "client_id: <CLIENT_ID>" -H "access_token: <TOKEN>" \
     -H "t: <MILLIS>" -H "sign: <HMAC_SHA256(client_id + token + t)>"
   ```

### 1b. `tuya-cli` (quickest, uses the app credentials)

```bash
npm i -g @tuyapi/cli
tuya-cli wizard        # region + Smart Life email/password + app id
# prints id, key, name for every device on the account
```

### 1c. Intercepting the pairing traffic

The local key is handed to the device during activation, so it appears in the app's
network traffic. Newer Smart Life builds use TLS pinning, so a plain proxy usually
fails; prefer §1a. If you control the network, capture the DNS TLS traffic with your
own CA and the app in a test account, or use `mitmproxy` against an older app build.

### 1d. ESP-based plugs (offline, no account)

Older ESP8266/ESP32 plugs (before the 2021 firmware lockdown) can be flashed with
`tuya-convert`, which also prints the device ID. If you already flashed the device
or can reach its flash, dump and parse the config partition:

```bash
esptool.py --port /dev/ttyUSB0 read_flash 0x0 0x200000 dump.bin
python3 - <<'PY'
data = open("dump.bin","rb").read()
i = data.find(b'{"p":')
print(data[i:i+160])   # contains "uuid" (device id) and "key" (local key)
PY
```

### 1e. UDP discovery (finds the IP, sometimes the ID)

Both the app and desktop client can send the discovery probe to broadcast
ports **6666/6667**; the device answers with a JSON payload containing `gwId`
and `ip`. On firmware ≥ 1.4 the `gwId` is AES-encrypted with the product key.

---

## 2. Wire protocol and raw payloads

Frame (`>` = big-endian uint32):

```
00 00 55 AA | seq | cmd | len | payload | crc32 | 00 00 AA AA
```

- `len` = payload length + 8 (CRC + suffix)
- `crc32` = CRC-32 of `header + payload`
- v3.3: `payload` = AES-128-**ECB**(local_key, PKCS7(json)) — 16-byte key
- v3.4: a 0x03/0x04 handshake derives an AES-**GCM** session key, nonce = 4 bytes of
  `seq` + 8 zero bytes

Commands: `0x07` control · `0x08` query (v3.3) · `0x09` heartbeat · `0x10` query
(v3.4) · `0x03/0x04` v3.4 key negotiation.

The **plaintext JSON** before encryption:

| Action | Plaintext JSON | DP |
| --- | --- | --- |
| Turn on | `{"devId":"<id>","uid":"<id>","t":"<epoch>","dps":{"1":true}}` | `1` |
| Turn off | `{"devId":"<id>","uid":"<id>","t":"<epoch>","dps":{"1":false}}` | `1` |
| 10-minute timer | `{..."dps":{"9":600}}` | `9` seconds, `0` cancels |
| Countdown status | query response `{"dps":{"1":true,"9":0,...}}` | `1`, `9` |
| Query (v3.3) | `{"gwId":"<id>","devId":"<id>"}` | — |

On the wire the same "on" control is (illustrative; ciphertext depends on the key):

```
000055aa 00000001 00000007 00000030 <48-byte AES-ECB ciphertext> <crc32> 0000aaaa
```

Multi-gang plugs and some sensors use DP `1`, `2`, … for each gang; the client
accepts an explicit DP so you can target one gang.

> Note: true **weekly schedules** are not a portable local DP — the cloud computes an
> obfuscated schedule blob. This project therefore keeps the weekly schedule on the
> app side (in the repository/desktop scheduler) and applies `DP 1` at the right time,
> while the device-side **countdown timer (DP 9)** is set directly.

---

## 3. Python reference (tinytuya)

The shipped `tuya_local.py` has no external dependency (AES is implemented inside so
Chaquopy builds unchanged) and uses `tinytuya` automatically when it is installed.
The equivalent `tinytuya` script:

```python
import tinytuya

def _plug(device_id, ip, local_key, version="3.3"):
    d = tinytuya.OutletDevice(device_id, ip, local_key)
    d.set_version(float(version))
    d.set_socketTimeout(6)
    return d

def control(device_id, ip, local_key, on, version="3.3"):
    d = _plug(device_id, ip, local_key, version)
    return d.turn_on() if on else d.turn_off()

def status(device_id, ip, local_key, version="3.3"):
    return _plug(device_id, ip, local_key, version).status()  # {'dps': {'1': True, ...}}

def timer(device_id, ip, local_key, seconds, version="3.3"):
    return _plug(device_id, ip, local_key, version).set_dps({"9": int(seconds)})
```

To use `tinytuya` inside Chaquopy add `install("tinytuya")` (and its crypto backend)
to the `chaquopy` block in `app/build.gradle.kts`; the built-in module avoids that
need. On the desktop, `pip install tinytuya` is optional — the Java client is used.

---

## 4. 100% offline / cloud bypass

Once you hold the device ID, local key and IP, **all** control goes to the plug over
TCP **6668** and never touches Tuya servers.

1. **Pin the IP.** Give the plug a DHCP reservation (or a static IP) so the app's
   configuration stays valid.
2. **Keep it on the same LAN / VLAN.** The phone (or PC) and the plug must be able to
   reach each other on TCP 6668; mDNS/SSDP are not required.
3. **Block the device from the internet.** Either reserve the plug's MAC in the router
   firewall, or add an egress rule so it can only talk to the LAN:

   ```bash
   # On a Linux router/gateway (nftables): drop WAN traffic from the plug, keep LAN
   nft add rule inet filter forward ip saddr 192.168.1.50 oifname "wan0" drop
   ```

   With the cloud unreachable, the plug keeps answering local queries exactly as
   before. (Blocking DNS alone is not enough on some firmware; drop the route.)
4. **No INTERNET permission needed for local control.** The Android app still declares
   it for its other modules; the Tuya screen works on a LAN with no internet.

If the plug stops answering after a firmware update, the local key or protocol
version usually changed — re-read the key (§1) and try version 3.3 vs 3.4.

---

## 5. Where this is implemented

| Layer | File |
| --- | --- |
| Android Python protocol | `app/src/main/python/tuya_local.py` |
| Android Kotlin model/bridge/scheduler | `app/src/main/java/com/erikraft/tool/tuya/TuyaPlugModel.kt` |
| Android ViewModel | `app/src/main/java/com/erikraft/tool/tuya/TuyaPlugViewModel.kt` |
| Android Compose screen | `app/src/main/java/com/erikraft/tool/tuya/TuyaPlugScreen.kt` |
| Desktop Java client | `desktop/src/main/java/com/erikraft/desktop/tools/iot/TuyaClient.java` |
| Desktop Swing tool | `desktop/src/main/java/com/erikraft/desktop/tools/iot/TuyaPlugTool.java` |

The protocol code is verified by an AES-128 (FIPS-197) vector and a framing round-trip
in the desktop self-test (`erikraft-multitool --selftest`) and in `tuya_local._self_test()`.
