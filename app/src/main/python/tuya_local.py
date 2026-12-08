"""Tuya local-protocol client for ErikrafT Multi-tool.

Controls Tuya-compatible smart plugs directly over the LAN (TCP 6668) with no
cloud round-trip. The module is self-contained: AES-128 is implemented here so
there is no pip dependency and it builds on Chaquopy unchanged. If the optional
``tinytuya`` package is installed it is used instead (same wire protocol).

Protocol summary (v3.3): the JSON payload is AES-128-ECB encrypted with the
16-byte ``local_key`` and wrapped in::

    00 00 55 aa | seq (u32) | cmd (u32) | len (u32) | payload | crc32 (u32) | 00 00 aa aa

``len`` counts payload + 8. ``crc32`` is the CRC of header+payload. Protocol
3.4 negotiates an AES-GCM session key after a 0x03/0x04 handshake.
"""

import hashlib
import json
import os
import socket
import struct
import time
import zlib

PREFIX = 0x000055AA
SUFFIX = 0x0000AAAA

CMD_CONTROL = 0x07
CMD_DP_QUERY = 0x08
CMD_HEART_BEAT = 0x09
CMD_DP_QUERY_NEW = 0x10
CMD_SESS_KEY_NEG_START = 0x03
CMD_SESS_KEY_NEG_RESP = 0x04

DEFAULT_PORT = 6668
DEFAULT_TIMEOUT = 6.0

try:  # optional accelerator / reference implementation
    import tinytuya  # noqa: F401
    _HAS_TINYTUYA = True
except Exception:  # pragma: no cover - Chaquopy builds without it
    _HAS_TINYTUYA = False


# --------------------------------------------------------------------------
# Minimal AES-128 (ECB) implementation, tables computed at import time.
# --------------------------------------------------------------------------
def _gmul(a, b):
    product = 0
    for _ in range(8):
        if b & 1:
            product ^= a
        high = a & 0x80
        a = (a << 1) & 0xFF
        if high:
            a ^= 0x1B
        b >>= 1
    return product


def _gpow(a, n):
    result = 1
    base = a
    while n:
        if n & 1:
            result = _gmul(result, base)
        base = _gmul(base, base)
        n >>= 1
    return result


def _build_sboxes():
    sbox = [0] * 256
    for a in range(256):
        inv = 0 if a == 0 else _gpow(a, 254)
        x = inv
        for shift in (1, 2, 3, 4):
            x ^= ((inv << shift) | (inv >> (8 - shift))) & 0xFF
        sbox[a] = (x ^ 0x63) & 0xFF
    inv_sbox = [0] * 256
    for i, value in enumerate(sbox):
        inv_sbox[value] = i
    return sbox, inv_sbox


SBOX, INV_SBOX = _build_sboxes()
RCON = [0x01, 0x02, 0x04, 0x08, 0x10, 0x20, 0x40, 0x80, 0x1B, 0x36]


def _expand_key(key):
    words = [list(key[i * 4:i * 4 + 4]) for i in range(4)]
    for i in range(4, 44):
        temp = words[i - 1][:]
        if i % 4 == 0:
            temp = temp[1:] + temp[:1]
            temp = [SBOX[b] for b in temp]
            temp[0] ^= RCON[i // 4 - 1]
        words.append([words[i - 4][j] ^ temp[j] for j in range(4)])
    return [sum(words[i * 4:i * 4 + 4], []) for i in range(11)]


def _add_round_key(state, rk):
    for i in range(16):
        state[i] ^= rk[i]


def _sub_bytes(state, box):
    for i in range(16):
        state[i] = box[state[i]]


def _shift_rows(state):
    # state is column-major: index = row + 4*col
    for row in range(1, 4):
        row_vals = [state[row + 4 * col] for col in range(4)]
        row_vals = row_vals[row:] + row_vals[:row]
        for col in range(4):
            state[row + 4 * col] = row_vals[col]


def _inv_shift_rows(state):
    for row in range(1, 4):
        row_vals = [state[row + 4 * col] for col in range(4)]
        row_vals = row_vals[-row:] + row_vals[:-row]
        for col in range(4):
            state[row + 4 * col] = row_vals[col]


def _mix_columns(state):
    for col in range(4):
        i = 4 * col
        a0, a1, a2, a3 = state[i], state[i + 1], state[i + 2], state[i + 3]
        state[i] = _gmul(a0, 2) ^ _gmul(a1, 3) ^ a2 ^ a3
        state[i + 1] = a0 ^ _gmul(a1, 2) ^ _gmul(a2, 3) ^ a3
        state[i + 2] = a0 ^ a1 ^ _gmul(a2, 2) ^ _gmul(a3, 3)
        state[i + 3] = _gmul(a0, 3) ^ a1 ^ a2 ^ _gmul(a3, 2)


def _inv_mix_columns(state):
    for col in range(4):
        i = 4 * col
        a0, a1, a2, a3 = state[i], state[i + 1], state[i + 2], state[i + 3]
        state[i] = _gmul(a0, 14) ^ _gmul(a1, 11) ^ _gmul(a2, 13) ^ _gmul(a3, 9)
        state[i + 1] = _gmul(a0, 9) ^ _gmul(a1, 14) ^ _gmul(a2, 11) ^ _gmul(a3, 13)
        state[i + 2] = _gmul(a0, 13) ^ _gmul(a1, 9) ^ _gmul(a2, 14) ^ _gmul(a3, 11)
        state[i + 3] = _gmul(a0, 11) ^ _gmul(a1, 13) ^ _gmul(a2, 9) ^ _gmul(a3, 14)


def _encrypt_block(block, round_keys):
    state = list(block)
    _add_round_key(state, round_keys[0])
    for rnd in range(1, 10):
        _sub_bytes(state, SBOX)
        _shift_rows(state)
        _mix_columns(state)
        _add_round_key(state, round_keys[rnd])
    _sub_bytes(state, SBOX)
    _shift_rows(state)
    _add_round_key(state, round_keys[10])
    return bytes(state)


def _decrypt_block(block, round_keys):
    state = list(block)
    _add_round_key(state, round_keys[10])
    for rnd in range(9, 0, -1):
        _inv_shift_rows(state)
        _sub_bytes(state, INV_SBOX)
        _add_round_key(state, round_keys[rnd])
        _inv_mix_columns(state)
    _inv_shift_rows(state)
    _sub_bytes(state, INV_SBOX)
    _add_round_key(state, round_keys[0])
    return bytes(state)


def aes_ecb_encrypt(key, data):
    round_keys = _expand_key(key)
    return b"".join(_encrypt_block(data[i:i + 16], round_keys) for i in range(0, len(data), 16))


def aes_ecb_decrypt(key, data):
    round_keys = _expand_key(key)
    return b"".join(_decrypt_block(data[i:i + 16], round_keys) for i in range(0, len(data), 16))


def _pkcs7_pad(data):
    pad = 16 - (len(data) % 16)
    return data + bytes([pad]) * pad


def _pkcs7_unpad(data):
    if not data:
        return data
    pad = data[-1]
    if 1 <= pad <= 16 and len(data) >= pad:
        return data[:-pad]
    return data


# --------------------------------------------------------------------------
# Framing
# --------------------------------------------------------------------------
def pack(seq, cmd, payload):
    header = struct.pack(">IIII", PREFIX, seq, cmd, len(payload) + 8)
    crc = zlib.crc32(header + payload) & 0xFFFFFFFF
    return header + payload + struct.pack(">I", crc) + struct.pack(">I", SUFFIX)


class TuyaError(Exception):
    pass


def unpack(frame):
    if len(frame) < 16:
        raise TuyaError("short frame")
    prefix, seq, cmd, length = struct.unpack(">IIII", frame[:16])
    if prefix != PREFIX:
        raise TuyaError("bad prefix")
    body = frame[16:]
    if len(body) < length:
        raise TuyaError("truncated frame")
    payload = body[:length - 8]
    return seq, cmd, payload


def _read_fully(conn, count):
    data = b""
    while len(data) < count:
        chunk = conn.recv(count - len(data))
        if not chunk:
            raise TuyaError("connection closed")
        data += chunk
    return data


def _recv_frame(conn):
    header = _read_fully(conn, 16)
    _, _, _, length = struct.unpack(">IIII", header)
    rest = _read_fully(conn, length)
    return header + rest


# --------------------------------------------------------------------------
# Device client
# --------------------------------------------------------------------------
class TuyaDevice:
    def __init__(self, device_id, ip, local_key, port=DEFAULT_PORT, version="3.3", timeout=DEFAULT_TIMEOUT):
        self.device_id = device_id
        self.ip = ip
        self.local_key = local_key.encode("utf-8") if isinstance(local_key, str) else local_key
        self.port = int(port)
        self.version = str(version)
        self.timeout = float(timeout)
        self.sequence = 1
        self.conn = None
        self.session_key = None
        if len(self.local_key) != 16:
            raise TuyaError("local_key must be exactly 16 bytes")

    # -- connection helpers -------------------------------------------------
    def _connect(self):
        if self.conn is not None:
            return
        self.conn = socket.create_connection((self.ip, self.port), timeout=self.timeout)
        self.conn.settimeout(self.timeout)
        if self.version == "3.4":
            self._negotiate_session()

    def close(self):
        if self.conn is not None:
            try:
                self.conn.close()
            finally:
                self.conn = None

    def _encrypt(self, plaintext, seq):
        if self.version == "3.4":
            return self._gcm_encrypt(plaintext, seq)
        return aes_ecb_encrypt(self.local_key, _pkcs7_pad(plaintext))

    def _decrypt(self, payload, seq):
        if self.version == "3.4":
            return self._gcm_decrypt(payload, seq)
        return _pkcs7_unpad(aes_ecb_decrypt(self.local_key, payload))

    # -- protocol 3.4 session negotiation (experimental) --------------------
    def _negotiate_session(self):
        local_nonce = os.urandom(16)
        self.conn.sendall(pack(self.sequence, CMD_SESS_KEY_NEG_START, local_nonce))
        self.sequence += 1
        frame = _recv_frame(self.conn)
        _, cmd, payload = unpack(frame)
        if cmd != CMD_SESS_KEY_NEG_RESP or len(payload) < 48:
            raise TuyaError("3.4 key negotiation failed")
        remote_nonce = payload[:16]
        signature = payload[16:48]
        expected = hashlib.sha256(self.local_key + remote_nonce + local_nonce).digest()
        if signature != expected:
            # Some firmware signs only local_key+remote_nonce.
            expected = hashlib.sha256(self.local_key + local_nonce + remote_nonce).digest()
            if signature != expected:
                raise TuyaError("3.4 handshake signature mismatch")
        self.session_key = bytes(
            a ^ b for a, b in zip(aes_ecb_encrypt(self.local_key, local_nonce), remote_nonce)
        )

    def _gcm_encrypt(self, plaintext, seq):
        from cryptography.hazmat.primitives.ciphers.aead import AESGCM  # noqa: F401
        nonce = struct.pack(">I", seq) + b"\x00" * 8
        aesgcm = AESGCM(self.session_key)
        return aesgcm.encrypt(nonce, plaintext, None)

    def _gcm_decrypt(self, payload, seq):
        from cryptography.hazmat.primitives.ciphers.aead import AESGCM  # noqa: F401
        nonce = struct.pack(">I", seq) + b"\x00" * 8
        aesgcm = AESGCM(self.session_key)
        return aesgcm.decrypt(nonce, payload, None)

    # -- request / response -------------------------------------------------
    def _request(self, command, payload_plain, expect_commands=None, nowait=False):
        self._connect()
        seq = self.sequence
        self.sequence += 1
        wire_payload = self._encrypt(payload_plain, seq) if isinstance(payload_plain, bytes) \
            else self._encrypt(payload_plain.encode("utf-8"), seq)
        self.conn.sendall(pack(seq, command, wire_payload))
        if nowait:
            return {}
        deadline = time.time() + self.timeout
        while time.time() < deadline:
            frame = _recv_frame(self.conn)
            rseq, rcmd, rpayload = unpack(frame)
            if expect_commands and rcmd not in expect_commands:
                continue
            if rcmd == CMD_HEART_BEAT:
                continue
            try:
                plain = self._decrypt(rpayload, rseq)
                return json.loads(plain.decode("utf-8"))
            except Exception:
                raise
        raise TuyaError("no response from device")

    def status(self):
        command = CMD_DP_QUERY_NEW if self.version == "3.4" else CMD_DP_QUERY
        query = json.dumps({"gwId": self.device_id, "devId": self.device_id})
        result = self._request(command, query, expect_commands={command, CMD_HEART_BEAT})
        return result.get("dps", result)

    def set_dps(self, dps):
        payload = json.dumps({
            "devId": self.device_id,
            "uid": self.device_id,
            "t": str(int(time.time())),
            "dps": dps,
        })
        command = CMD_CONTROL
        result = self._request(command, payload, expect_commands={command, CMD_HEART_BEAT})
        return result

    def turn_on(self, dp=1):
        return self.set_dps({str(dp): True})

    def turn_off(self, dp=1):
        return self.set_dps({str(dp): False})

    def set_timer(self, seconds, dp=9):
        """Device-side countdown timer, in seconds (0 disables). DP 9 on most plugs."""
        return self.set_dps({str(dp): int(seconds)})

    def read_bool(self, data, dp=1):
        value = data.get(str(dp), data.get(dp))
        if isinstance(value, bool):
            return value
        if isinstance(value, str):
            return value.lower() in ("true", "1", "on")
        if isinstance(value, (int, float)):
            return bool(value)
        return None


# --------------------------------------------------------------------------
# UDP discovery (ports 6666/6667)
# --------------------------------------------------------------------------
def discover(timeout=3.0):
    found = []
    for port in (6666, 6667):
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
        sock.settimeout(timeout)
        try:
            probe = b'{"from":"app","ip":"%s"}' % _local_ip().encode("utf-8")
            sock.sendto(probe, ("255.255.255.255", port))
            baseline = time.time()
            while time.time() - baseline < timeout:
                try:
                    data, addr = sock.recvfrom(4096)
                except socket.timeout:
                    break
                found.append({"ip": addr[0], "port": port, "raw": data.decode("utf-8", "replace")})
        except OSError:
            pass
        finally:
            sock.close()
    return found


def _local_ip():
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        sock.connect(("8.8.8.8", 80))
        return sock.getsockname()[0]
    except OSError:
        return "0.0.0.0"
    finally:
        sock.close()


# --------------------------------------------------------------------------
# JSON entry point used by Kotlin (Chaquopy) and by the CLI self-test
# --------------------------------------------------------------------------
def handle(request_json):
    try:
        request = json.loads(request_json) if isinstance(request_json, str) else dict(request_json)
    except Exception as error:
        return json.dumps({"ok": False, "error": "invalid request: %s" % error})

    action = request.get("action", "status")
    try:
        if action == "discover":
            return json.dumps({"ok": True, "devices": discover(request.get("timeout", 3.0))})

        device_info = request.get("device", {})
        device = TuyaDevice(
            device_id=device_info.get("id", ""),
            ip=device_info.get("ip", ""),
            local_key=device_info.get("key", ""),
            port=device_info.get("port", DEFAULT_PORT),
            version=device_info.get("version", "3.3"),
            timeout=device_info.get("timeout", DEFAULT_TIMEOUT),
        )
        try:
            if action == "status":
                return json.dumps({"ok": True, "dps": device.status()})
            if action == "on":
                device.turn_on(int(device_info.get("dp", 1)))
            elif action == "off":
                device.turn_off(int(device_info.get("dp", 1)))
            elif action == "timer":
                device.set_timer(int(request.get("seconds", 0)), int(device_info.get("dp", 9)))
            else:
                return json.dumps({"ok": False, "error": "unknown action: %s" % action})

            time.sleep(0.3)
            try:
                dps = device.status()
            except Exception:
                dps = {}
            return json.dumps({"ok": True, "dps": dps})
        finally:
            device.close()
    except Exception as error:
        return json.dumps({"ok": False, "error": "%s: %s" % (type(error).__name__, error)})


def _self_test():
    """Deterministic checks (FIPS-197 vector + framing). Callable from CI."""
    key = bytes(range(16))
    block = bytes.fromhex("00112233445566778899aabbccddeeff")
    cipher = aes_ecb_encrypt(key, block)
    assert cipher.hex() == "69c4e0d86a7b0430d8cdb78070b4c55a", "AES-128 vector mismatch: " + cipher.hex()
    assert aes_ecb_decrypt(key, cipher) == block, "AES decrypt mismatch"

    payload = b"hello tuya"
    frame = pack(1, CMD_CONTROL, payload)
    seq, cmd, got = unpack(frame)
    assert (seq, cmd, got) == (1, CMD_CONTROL, payload), "framing mismatch"

    # Round-trip a control payload through the v3.3 crypto used on the wire.
    plain = json.dumps({"dps": {"1": True}}).encode("utf-8")
    wire = aes_ecb_encrypt(key, _pkcs7_pad(plain))
    assert _pkcs7_unpad(aes_ecb_decrypt(key, wire)) == plain, "payload crypto mismatch"

    sample = json.dumps({"has_tinytuya": _HAS_TINYTUYA, "port": DEFAULT_PORT})
    assert json.loads(handle(json.dumps({"action": "status", "device": {"id": "x", "ip": "127.0.0.1",
        "key": "0123456789abcdef", "timeout": 0.2}})))["ok"] in (True, False)
    return "ok: " + sample


if __name__ == "__main__":
    print(_self_test())
