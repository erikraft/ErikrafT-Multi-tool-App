package com.erikraft.desktop.tools.iot;

import com.erikraft.desktop.core.Json;
import com.erikraft.desktop.core.Log;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.CRC32;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Tuya local-protocol client (Linux desktop port, no external dependencies).
 *
 * <p>v3.3 encrypts the JSON payload with AES-128-ECB using the 16-byte local key.
 * v3.4 negotiates an AES-GCM session key after the 0x03/0x04 handshake. Frames are
 * {@code 000055AA | seq | cmd | len | payload | crc32 | 0000AAAA}.
 */
public final class TuyaClient implements Closeable {
    public static final int PREFIX = 0x000055AA;
    public static final int SUFFIX = 0x0000AAAA;
    public static final int CMD_CONTROL = 0x07;
    public static final int CMD_DP_QUERY = 0x08;
    public static final int CMD_HEART_BEAT = 0x09;
    public static final int CMD_DP_QUERY_NEW = 0x10;
    public static final int CMD_SESS_KEY_NEG_START = 0x03;
    public static final int CMD_SESS_KEY_NEG_RESP = 0x04;

    public record Result(boolean ok, Map<String, Object> dps, String error) {
        public boolean power() {
            Object value = dps.get("1");
            if (value instanceof Boolean b) return b;
            if (value instanceof Number n) return n.intValue() != 0;
            if (value instanceof String s) return s.equalsIgnoreCase("true") || s.equals("1");
            return false;
        }
    }

    private final String deviceId;
    private final String ip;
    private final byte[] localKey;
    private final int port;
    private final String version;
    private final int timeoutMs;
    private int sequence = 1;
    private Socket socket;
    private byte[] sessionKey;

    public TuyaClient(String deviceId, String ip, String localKey, int port, String version, int timeoutMs) {
        if (localKey == null || localKey.length() != 16) {
            throw new IllegalArgumentException("local_key must be exactly 16 bytes");
        }
        this.deviceId = deviceId;
        this.ip = ip;
        this.localKey = localKey.getBytes(StandardCharsets.UTF_8);
        this.port = port <= 0 ? 6668 : port;
        this.version = version == null ? "3.3" : version;
        this.timeoutMs = timeoutMs <= 0 ? 6000 : timeoutMs;
    }

    // ---- public operations -------------------------------------------------
    public Result status() throws IOException {
        int command = version.equals("3.4") ? CMD_DP_QUERY_NEW : CMD_DP_QUERY;
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("gwId", deviceId);
        request.put("devId", deviceId);
        return dispatch(command, Json.write(request));
    }

    public Result setDps(Map<String, Object> dps) throws IOException {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("devId", deviceId);
        request.put("uid", deviceId);
        request.put("t", Long.toString(System.currentTimeMillis() / 1000));
        request.put("dps", dps);
        return dispatch(CMD_CONTROL, Json.write(request));
    }

    public Result turnOn(int dp) throws IOException {
        return setDps(Map.of(Integer.toString(dp), true));
    }

    public Result turnOff(int dp) throws IOException {
        return setDps(Map.of(Integer.toString(dp), false));
    }

    public Result setTimer(int seconds, int dp) throws IOException {
        return setDps(Map.of(Integer.toString(dp), seconds));
    }

    private Result dispatch(int command, String plaintextJson) throws IOException {
        connect();
        int seq = sequence++;
        byte[] wire = encrypt(plaintextJson.getBytes(StandardCharsets.UTF_8), seq);
        socket.getOutputStream().write(pack(seq, command, wire));
        socket.getOutputStream().flush();
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            byte[] frame = readFrame();
            Frame parsed = unpack(frame);
            if (parsed.command() == CMD_HEART_BEAT) continue;
            try {
                byte[] plain = decrypt(parsed.payload(), parsed.sequence());
                Map<String, Object> json = Json.parseObject(new String(plain, StandardCharsets.UTF_8));
                Map<String, Object> dps = Json.asObject(json.get("dps"));
                return new Result(true, dps, null);
            } catch (Exception error) {
                return new Result(false, Map.of(), error.getMessage());
            }
        }
        return new Result(false, Map.of(), "no response from device");
    }

    // ---- connection --------------------------------------------------------
    private void connect() throws IOException {
        if (socket != null && !socket.isClosed()) return;
        socket = new Socket();
        socket.connect(new InetSocketAddress(ip, port), timeoutMs);
        socket.setSoTimeout(timeoutMs);
        if (version.equals("3.4")) negotiateSession();
    }

    private void negotiateSession() throws IOException {
        byte[] localNonce = randomBytes();
        socket.getOutputStream().write(pack(sequence++, CMD_SESS_KEY_NEG_START, localNonce));
        socket.getOutputStream().flush();
        Frame parsed = unpack(readFrame());
        if (parsed.command() != CMD_SESS_KEY_NEG_RESP || parsed.payload().length < 48) {
            throw new IOException("3.4 key negotiation failed");
        }
        byte[] payload = parsed.payload();
        byte[] remoteNonce = java.util.Arrays.copyOfRange(payload, 0, 16);
        byte[] signature = java.util.Arrays.copyOfRange(payload, 16, 48);
        byte[] expected = sha256(concat(localKey, remoteNonce, localNonce));
        if (!MessageDigest.isEqual(signature, expected)) {
            expected = sha256(concat(localKey, localNonce, remoteNonce));
            if (!MessageDigest.isEqual(signature, expected)) {
                throw new IOException("3.4 handshake signature mismatch");
            }
        }
        byte[] cipherNonce = aesEcb(localKey, localNonce, true);
        sessionKey = new byte[16];
        for (int i = 0; i < 16; i++) sessionKey[i] = (byte) (cipherNonce[i] ^ remoteNonce[i]);
    }

    // ---- crypto ------------------------------------------------------------
    private byte[] encrypt(byte[] plaintext, int seq) throws IOException {
        if (version.equals("3.4")) return gcm(plaintext, seq, true);
        return aesEcb(localKey, pkcs7Pad(plaintext), true);
    }

    private byte[] decrypt(byte[] payload, int seq) throws IOException {
        if (version.equals("3.4")) return gcm(payload, seq, false);
        return pkcs7Unpad(aesEcb(localKey, payload, false));
    }

    private byte[] gcm(byte[] data, int seq, boolean encrypt) throws IOException {
        try {
            byte[] nonce = new byte[12];
            nonce[0] = (byte) (seq >>> 24);
            nonce[1] = (byte) (seq >>> 16);
            nonce[2] = (byte) (seq >>> 8);
            nonce[3] = (byte) seq;
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(encrypt ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE,
                new SecretKeySpec(sessionKey, "AES"), new GCMParameterSpec(128, nonce));
            return cipher.doFinal(data);
        } catch (Exception error) {
            throw new IOException("GCM failure: " + error.getMessage());
        }
    }

    public static byte[] aesEcb(byte[] key, byte[] data, boolean encrypt) throws IOException {
        try {
            Cipher cipher = Cipher.getInstance("AES/ECB/NoPadding");
            cipher.init(encrypt ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"));
            return cipher.doFinal(data);
        } catch (Exception error) {
            throw new IOException("AES failure: " + error.getMessage());
        }
    }

    // ---- framing -----------------------------------------------------------
    public static byte[] pack(int seq, int command, byte[] payload) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeInt(out, PREFIX);
        writeInt(out, seq);
        writeInt(out, command);
        writeInt(out, payload.length + 8);
        out.writeBytes(payload);
        CRC32 crc = new CRC32();
        crc.update(out.toByteArray());
        writeInt(out, (int) crc.getValue());
        writeInt(out, SUFFIX);
        return out.toByteArray();
    }

    public record Frame(int sequence, int command, byte[] payload) {}

    public static Frame unpack(byte[] frame) throws IOException {
        if (frame.length < 16) throw new IOException("short frame");
        if (readInt(frame, 0) != PREFIX) throw new IOException("bad prefix");
        int seq = readInt(frame, 4);
        int command = readInt(frame, 8);
        int length = readInt(frame, 12);
        if (frame.length < 16 + length) throw new IOException("truncated frame");
        byte[] payload = java.util.Arrays.copyOfRange(frame, 16, 16 + length - 8);
        return new Frame(seq, command, payload);
    }

    private byte[] readFrame() throws IOException {
        DataInputStream in = new DataInputStream(socket.getInputStream());
        byte[] header = new byte[16];
        in.readFully(header);
        int length = readInt(header, 12);
        byte[] rest = new byte[length];
        in.readFully(rest);
        byte[] frame = new byte[16 + length];
        System.arraycopy(header, 0, frame, 0, 16);
        System.arraycopy(rest, 0, frame, 16, length);
        return frame;
    }

    // ---- helpers -----------------------------------------------------------
    private static byte[] pkcs7Pad(byte[] data) {
        int pad = 16 - (data.length % 16);
        byte[] out = java.util.Arrays.copyOf(data, data.length + pad);
        for (int i = data.length; i < out.length; i++) out[i] = (byte) pad;
        return out;
    }

    private static byte[] pkcs7Unpad(byte[] data) {
        if (data.length == 0) return data;
        int pad = data[data.length - 1] & 0xFF;
        if (pad < 1 || pad > 16 || pad > data.length) return data;
        return java.util.Arrays.copyOf(data, data.length - pad);
    }

    private static byte[] sha256(byte[] data) throws IOException {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (Exception error) {
            throw new IOException("SHA-256 unavailable");
        }
    }

    private static byte[] concat(byte[]... parts) {
        int size = 0;
        for (byte[] part : parts) size += part.length;
        byte[] out = new byte[size];
        int offset = 0;
        for (byte[] part : parts) {
            System.arraycopy(part, 0, out, offset, part.length);
            offset += part.length;
        }
        return out;
    }

    private static byte[] randomBytes() {
        byte[] bytes = new byte[16];
        new java.security.SecureRandom().nextBytes(bytes);
        return bytes;
    }

    private static void writeInt(ByteArrayOutputStream out, int value) {
        out.write((value >>> 24) & 0xFF);
        out.write((value >>> 16) & 0xFF);
        out.write((value >>> 8) & 0xFF);
        out.write(value & 0xFF);
    }

    private static int readInt(byte[] data, int offset) {
        return ((data[offset] & 0xFF) << 24) | ((data[offset + 1] & 0xFF) << 16)
            | ((data[offset + 2] & 0xFF) << 8) | (data[offset + 3] & 0xFF);
    }

    @Override
    public void close() {
        try {
            if (socket != null) socket.close();
        } catch (IOException error) {
            Log.warn("Could not close Tuya socket: " + error.getMessage());
        } finally {
            socket = null;
        }
    }

    /** Deterministic checks reused by the app self-test. */
    public static String selfTest() throws IOException {
        byte[] key = new byte[16];
        for (int i = 0; i < 16; i++) key[i] = (byte) i;
        byte[] block = hex("00112233445566778899aabbccddeeff");
        String cipher = toHex(aesEcb(key, block, true));
        if (!cipher.equals("69c4e0d86a7b0430d8cdb78070b4c55a")) {
            throw new IllegalStateException("AES-128 vector mismatch: " + cipher);
        }
        byte[] payload = "hello tuya".getBytes(StandardCharsets.UTF_8);
        Frame frame = unpack(pack(1, CMD_CONTROL, payload));
        if (frame.sequence() != 1 || frame.command() != CMD_CONTROL
            || !java.util.Arrays.equals(frame.payload(), payload)) {
            throw new IllegalStateException("framing mismatch");
        }
        return "ok";
    }

    private static byte[] hex(String value) {
        byte[] out = new byte[value.length() / 2];
        for (int i = 0; i < out.length; i++) out[i] = (byte) Integer.parseInt(value.substring(i * 2, i * 2 + 2), 16);
        return out;
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
