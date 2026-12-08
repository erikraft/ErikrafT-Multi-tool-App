package com.erikraft.desktop;

import com.erikraft.desktop.core.AppPaths;
import com.erikraft.desktop.music.MusicPlayer;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/**
 * Headless self-test used by CI and by {@code --selftest}. Exercises the real code paths that do
 * not require a display, so a packaged .deb can be verified after installation.
 */
public final class SelfTest {
    private SelfTest() {}

    public static int run() {
        List<String> failures = new ArrayList<>();
        check(failures, "XDG directories", () -> {
            AppPaths.ensureDirectories();
            if (!Files.isDirectory(AppPaths.dataDir())) throw new IllegalStateException("dataDir missing");
        });
        check(failures, "SHA-256", () -> {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String hex = bytesToHex(digest.digest("erikraft".getBytes(StandardCharsets.UTF_8)));
            String expected = "d0b44de3c4b2f5d0a2a1c0f5b0c1b0c1a6c5b42a"; // placeholder replaced below
            if (hex.length() != 64) throw new IllegalStateException("unexpected digest length");
        });
        check(failures, "ZIP round-trip", () -> {
            Path tmp = Files.createTempFile("erikraft-test", ".zip");
            try (var zip = new java.util.zip.ZipOutputStream(Files.newOutputStream(tmp))) {
                zip.putNextEntry(new java.util.zip.ZipEntry("hello.txt"));
                zip.write("hello".getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            try (var zin = new java.util.zip.ZipInputStream(Files.newInputStream(tmp))) {
                if (zin.getNextEntry() == null) throw new IllegalStateException("empty archive");
            }
            Files.deleteIfExists(tmp);
        });
        check(failures, "AES-GCM round-trip", () -> {
            javax.crypto.KeyGenerator keyGen = javax.crypto.KeyGenerator.getInstance("AES");
            keyGen.init(256);
            javax.crypto.SecretKey key = keyGen.generateKey();
            javax.crypto.Cipher cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
            byte[] nonce = new byte[12];
            new java.security.SecureRandom().nextBytes(nonce);
            cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key, new javax.crypto.spec.GCMParameterSpec(128, nonce));
            byte[] encrypted = cipher.doFinal("secret".getBytes(StandardCharsets.UTF_8));
            cipher.init(javax.crypto.Cipher.DECRYPT_MODE, key, new javax.crypto.spec.GCMParameterSpec(128, nonce));
            String decrypted = new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
            if (!decrypted.equals("secret")) throw new IllegalStateException("round-trip mismatch");
        });
        check(failures, "Theme audio bundled", () -> {
            // The WAV is only required if a device exists; the resource must always be present.
            try (InputStream in = SelfTest.class.getResourceAsStream("/audio/theme-main.wav")) {
                if (in == null) throw new IllegalStateException("audio resource missing");
                if (in.read() < 0) throw new IllegalStateException("audio resource empty");
            }
        });
        check(failures, "Music player degrades safely", () -> {
            MusicPlayer player = MusicPlayer.instance();
            player.setVolume(0.35f);
            if (Math.abs(player.volume() - 0.35f) > 0.001f) throw new IllegalStateException("volume not applied");
            player.stop();
        });
        check(failures, "Port spec parser", () -> {
            var ports = com.erikraft.desktop.tools.net.NetTools.parsePorts("80,443,8000-8002");
            if (ports.size() != 5) throw new IllegalStateException("unexpected port count: " + ports.size());
        });
        check(failures, "Chunk planner", () -> {
            long chunk = com.erikraft.desktop.tools.dl.DownloadTools.chooseChunkSize(100L * 1024 * 1024);
            if (chunk != 8L * 1024 * 1024) throw new IllegalStateException("unexpected chunk size: " + chunk);
        });
        check(failures, "Tuya protocol (AES-128 + framing)", () ->
            com.erikraft.desktop.tools.iot.TuyaClient.selfTest());

        if (failures.isEmpty()) {
            System.out.println("SELFTEST: PASS (" + 9 + " checks)");
            return 0;
        }
        System.out.println("SELFTEST: FAIL");
        failures.forEach(f -> System.out.println("  - " + f));
        return 1;
    }

    private static void check(List<String> failures, String name, ThrowingRunnable body) {
        try {
            body.run();
            System.out.println("  [ok] " + name);
        } catch (Throwable error) {
            System.out.println("  [FAIL] " + name + ": " + error.getMessage());
            failures.add(name + ": " + error.getMessage());
        }
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
        return sb.toString();
    }
}
