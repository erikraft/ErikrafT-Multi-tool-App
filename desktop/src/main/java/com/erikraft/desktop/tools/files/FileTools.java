package com.erikraft.desktop.tools.files;

import com.erikraft.desktop.tools.AbstractTool;
import com.erikraft.desktop.tools.Tool;
import com.erikraft.desktop.tools.ToolContext;
import com.erikraft.desktop.tools.ToolRegistry;
import com.erikraft.desktop.ui.Ui;
import java.awt.BorderLayout;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextArea;
import javax.swing.JTextField;

/** Hashing, encoding, hex inspection, secure erase and ZIP archiving. */
public final class FileTools {
    private FileTools() {}

    public static List<Tool> all() {
        return List.of(new HashTool(), new EncoderTool(), new HexViewerTool(), new ShredderTool(), new ArchiveTool());
    }

    static final class HashTool extends AbstractTool {
        HashTool() {
            super("files.hash", ToolRegistry.FILES, "Hash & HMAC",
                "MD5, SHA-1, SHA-256, SHA-512 for text or a file, plus HMAC.");
        }

        @Override
        public JComponent build(ToolContext ctx) {
            JPanel root = new JPanel(new BorderLayout(0, 8));
            root.setOpaque(false);
            root.add(header("Hashing a file streams it; text is hashed as UTF-8."), BorderLayout.NORTH);
            JTextArea input = Ui.outputArea(5);
            input.setEditable(true);
            JPasswordField key = new JPasswordField();
            key.setColumns(16);
            JComboBox<String> algorithm = new JComboBox<>(new String[]{"SHA-256", "SHA-512", "SHA-1", "MD5"});
            JButton text = Ui.button("Hash text");
            JButton file = Ui.ghostButton("Hash file…");
            JButton hmac = Ui.ghostButton("HMAC text");
            JTextArea out = Ui.outputArea(10);
            JPanel controls = toolbar();
            controls.add(algorithm);
            controls.add(Ui.dim("HMAC key")); controls.add(key);
            controls.add(text); controls.add(file); controls.add(hmac);
            Runnable show = () -> { };
            text.addActionListener(e -> {
                try {
                    out.setText(digestHex(input.getText().getBytes(StandardCharsets.UTF_8),
                        (String) algorithm.getSelectedItem()) + "\n");
                } catch (Exception ex) { out.setText("Error: " + ex.getMessage() + "\n"); }
            });
            file.addActionListener(e -> {
                JFileChooser chooser = new JFileChooser();
                if (chooser.showOpenDialog(ctx.owner()) != JFileChooser.APPROVE_OPTION) return;
                File selected = chooser.getSelectedFile();
                out.setText("Hashing " + selected.getName() + "…\n");
                ctx.background(() -> hashFile(selected, (String) algorithm.getSelectedItem()),
                    value -> out.append(value + "\n"), err -> out.append("Error: " + err.getMessage() + "\n"));
            });
            hmac.addActionListener(e -> {
                try {
                    String k = new String(key.getPassword());
                    if (k.isEmpty()) { out.setText("Enter an HMAC key.\n"); return; }
                    Mac mac = Mac.getInstance("Hmac" + algorithm.getSelectedItem());
                    mac.init(new SecretKeySpec(k.getBytes(StandardCharsets.UTF_8), mac.getAlgorithm()));
                    out.setText(bytesToHex(mac.doFinal(input.getText().getBytes(StandardCharsets.UTF_8))) + "\n");
                } catch (Exception ex) { out.setText("Error: " + ex.getMessage() + "\n"); }
            });
            JPanel center = new JPanel(new BorderLayout(0, 8));
            center.setOpaque(false);
            center.add(controls, BorderLayout.NORTH);
            JPanel body = new JPanel(new BorderLayout(0, 8));
            body.setOpaque(false);
            body.add(Ui.scroll(input), BorderLayout.NORTH);
            body.add(Ui.scroll(out), BorderLayout.CENTER);
            center.add(body, BorderLayout.CENTER);
            root.add(center, BorderLayout.CENTER);
            return root;
        }

        private static String digestHex(byte[] data, String algorithm) throws Exception {
            return bytesToHex(MessageDigest.getInstance(algorithm).digest(data));
        }

        private static String hashFile(File file, String algorithm) throws Exception {
            MessageDigest digest = MessageDigest.getInstance(algorithm);
            try (var in = new FileInputStream(file)) {
                byte[] buffer = new byte[65_536];
                int read;
                while ((read = in.read(buffer)) >= 0) digest.update(buffer, 0, read);
            }
            return algorithm + "(" + file.getName() + ") = " + bytesToHex(digest.digest());
        }
    }

    static final class EncoderTool extends AbstractTool {
        EncoderTool() {
            super("files.codec", ToolRegistry.FILES, "Encoders",
                "Base64, hexadecimal and URL encode/decode.");
        }

        @Override
        public JComponent build(ToolContext ctx) {
            JPanel root = new JPanel(new BorderLayout(0, 8));
            root.setOpaque(false);
            root.add(header("Round-trips text through common encodings."), BorderLayout.NORTH);
            JTextArea input = Ui.outputArea(5);
            input.setEditable(true);
            JTextArea out = Ui.outputArea(6);
            JPanel controls = toolbar();
            JButton b64 = Ui.button("Base64 →");
            JButton b64d = Ui.ghostButton("← Base64");
            JButton hex = Ui.ghostButton("Hex →");
            JButton hexd = Ui.ghostButton("← Hex");
            JButton url = Ui.ghostButton("URL →");
            JButton urld = Ui.ghostButton("← URL");
            controls.add(b64); controls.add(b64d); controls.add(hex); controls.add(hexd); controls.add(url); controls.add(urld);
            b64.addActionListener(e -> out.setText(Base64.getEncoder().encodeToString(input.getText().getBytes(StandardCharsets.UTF_8))));
            b64d.addActionListener(e -> {
                try { out.setText(new String(Base64.getDecoder().decode(input.getText().trim()), StandardCharsets.UTF_8)); }
                catch (Exception ex) { out.setText("Invalid Base64"); }
            });
            hex.addActionListener(e -> out.setText(bytesToHex(input.getText().getBytes(StandardCharsets.UTF_8))));
            hexd.addActionListener(e -> {
                try { out.setText(new String(fromHex(input.getText().replaceAll("\\s", "")), StandardCharsets.UTF_8)); }
                catch (Exception ex) { out.setText("Invalid hex"); }
            });
            url.addActionListener(e -> out.setText(java.net.URLEncoder.encode(input.getText(), StandardCharsets.UTF_8)));
            urld.addActionListener(e -> out.setText(java.net.URLDecoder.decode(input.getText(), StandardCharsets.UTF_8)));
            JPanel center = new JPanel(new BorderLayout(0, 8));
            center.setOpaque(false);
            center.add(controls, BorderLayout.NORTH);
            JPanel body = new JPanel(new BorderLayout(0, 8));
            body.setOpaque(false);
            body.add(Ui.scroll(input), BorderLayout.NORTH);
            body.add(Ui.scroll(out), BorderLayout.CENTER);
            center.add(body, BorderLayout.CENTER);
            root.add(center, BorderLayout.CENTER);
            return root;
        }
    }

    static final class HexViewerTool extends AbstractTool {
        HexViewerTool() {
            super("files.hex", ToolRegistry.FILES, "Hex Viewer",
                "Shows the first 64 KiB of a file as a hex dump.");
        }

        @Override
        public JComponent build(ToolContext ctx) {
            JPanel root = new JPanel(new BorderLayout(0, 8));
            root.setOpaque(false);
            root.add(header("Binary-safe preview for inspecting headers and magic bytes."), BorderLayout.NORTH);
            JButton open = Ui.button("Open file…");
            JTextArea out = Ui.outputArea(20);
            JPanel controls = toolbar();
            controls.add(open);
            open.addActionListener(e -> {
                JFileChooser chooser = new JFileChooser();
                if (chooser.showOpenDialog(ctx.owner()) != JFileChooser.APPROVE_OPTION) return;
                File selected = chooser.getSelectedFile();
                ctx.background(() -> hexDump(selected, 64 * 1024), text -> { out.setText(text); out.setCaretPosition(0); },
                    err -> out.setText("Error: " + err.getMessage()));
            });
            JPanel center = new JPanel(new BorderLayout(0, 8));
            center.setOpaque(false);
            center.add(controls, BorderLayout.NORTH);
            center.add(Ui.scroll(out), BorderLayout.CENTER);
            root.add(center, BorderLayout.CENTER);
            return root;
        }

        private static String hexDump(File file, int limit) throws Exception {
            byte[] data = new byte[limit];
            int length;
            try (var in = new FileInputStream(file)) {
                length = in.readNBytes(data, 0, limit);
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < length; i += 16) {
                sb.append(String.format("%08x  ", i));
                StringBuilder ascii = new StringBuilder();
                for (int j = 0; j < 16; j++) {
                    if (i + j < length) {
                        int b = data[i + j] & 0xFF;
                        sb.append(String.format("%02x ", b));
                        ascii.append(b >= 32 && b < 127 ? (char) b : '.');
                    } else {
                        sb.append("   ");
                    }
                    if (j == 7) sb.append(' ');
                }
                sb.append(' ').append(ascii).append('\n');
            }
            return sb.toString();
        }
    }

    static final class ShredderTool extends AbstractTool {
        ShredderTool() {
            super("files.shred", ToolRegistry.FILES, "Secure Erase",
                "Overwrites a file with random and zero passes before deleting it.");
        }

        @Override
        public JComponent build(ToolContext ctx) {
            JPanel root = new JPanel(new BorderLayout(0, 8));
            root.setOpaque(false);
            root.add(header("This is irreversible. On flash storage overwrite is best-effort, not a guarantee."), BorderLayout.NORTH);
            JTextField passes = Ui.textField("3");
            JButton choose = Ui.button("Choose file and erase…");
            JTextArea out = Ui.outputArea(6);
            JPanel controls = toolbar();
            controls.add(Ui.dim("passes")); controls.add(passes); passes.setColumns(4);
            controls.add(choose);
            choose.addActionListener(e -> {
                JFileChooser chooser = new JFileChooser();
                if (chooser.showOpenDialog(ctx.owner()) != JFileChooser.APPROVE_OPTION) return;
                File selected = chooser.getSelectedFile();
                int p = Math.max(1, Math.min(10, HttpParse.parseInt(passes.getText(), 3)));
                ctx.background(() -> { shred(selected, p); return null; },
                    ignored -> out.append("Erased and deleted: " + selected.getAbsolutePath() + "\n"),
                    err -> out.append("Failed: " + err.getMessage() + "\n"));
            });
            JPanel center = new JPanel(new BorderLayout(0, 8));
            center.setOpaque(false);
            center.add(controls, BorderLayout.NORTH);
            center.add(Ui.scroll(out), BorderLayout.CENTER);
            root.add(center, BorderLayout.CENTER);
            return root;
        }

        private static void shred(File file, int passes) throws IOException {
            long length = file.length();
            SecureRandom random = new SecureRandom();
            try (var raf = new java.io.RandomAccessFile(file, "rw")) {
                byte[] buffer = new byte[65_536];
                for (int pass = 0; pass < passes; pass++) {
                    raf.seek(0);
                    long remaining = length;
                    while (remaining > 0) {
                        int size = (int) Math.min(buffer.length, remaining);
                        if (pass == passes - 1) java.util.Arrays.fill(buffer, 0, size, (byte) 0);
                        else random.nextBytes(java.util.Arrays.copyOf(buffer, size));
                        raf.write(buffer, 0, size);
                        remaining -= size;
                    }
                    raf.getFD().sync();
                }
            }
            if (!file.delete()) throw new IOException("Could not delete " + file);
        }
    }

    static final class ArchiveTool extends AbstractTool {
        ArchiveTool() {
            super("files.zip", ToolRegistry.FILES, "ZIP Archive",
                "Creates a ZIP from a folder or extracts an existing archive.");
        }

        @Override
        public JComponent build(ToolContext ctx) {
            JPanel root = new JPanel(new BorderLayout(0, 8));
            root.setOpaque(false);
            root.add(header("Zip Slip is blocked on extraction: entries escaping the target are rejected."), BorderLayout.NORTH);
            JButton zipDir = Ui.button("Create ZIP from folder…");
            JButton unzip = Ui.ghostButton("Extract ZIP…");
            JTextArea out = Ui.outputArea(10);
            JPanel controls = toolbar();
            controls.add(zipDir); controls.add(unzip);
            zipDir.addActionListener(e -> {
                JFileChooser chooser = new JFileChooser();
                chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
                if (chooser.showOpenDialog(ctx.owner()) != JFileChooser.APPROVE_OPTION) return;
                File dir = chooser.getSelectedFile();
                File outFile = new File(dir.getParentFile(), dir.getName() + ".zip");
                ctx.background(() -> { zipDirectory(dir, outFile); return null; },
                    ignored -> out.append("Created " + outFile.getAbsolutePath() + "\n"),
                    err -> out.append("Failed: " + err.getMessage() + "\n"));
            });
            unzip.addActionListener(e -> {
                JFileChooser chooser = new JFileChooser();
                if (chooser.showOpenDialog(ctx.owner()) != JFileChooser.APPROVE_OPTION) return;
                File zip = chooser.getSelectedFile();
                File target = new File(zip.getParentFile(), zip.getName() + ".extracted");
                ctx.background(() -> { extract(zip, target); return null; },
                    ignored -> out.append("Extracted to " + target.getAbsolutePath() + "\n"),
                    err -> out.append("Failed: " + err.getMessage() + "\n"));
            });
            JPanel center = new JPanel(new BorderLayout(0, 8));
            center.setOpaque(false);
            center.add(controls, BorderLayout.NORTH);
            center.add(Ui.scroll(out), BorderLayout.CENTER);
            root.add(center, BorderLayout.CENTER);
            return root;
        }

        private static void zipDirectory(File dir, File out) throws IOException {
            try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(out))) {
                var base = dir.toPath();
                try (var stream = Files.walk(base)) {
                    for (var path : stream.filter(Files::isRegularFile).toList()) {
                        String name = base.relativize(path).toString().replace(File.separatorChar, '/');
                        zip.putNextEntry(new ZipEntry(name));
                        Files.copy(path, zip);
                        zip.closeEntry();
                    }
                }
            }
        }

        private static void extract(File zipFile, File target) throws IOException {
            Files.createDirectories(target.toPath());
            try (ZipInputStream zip = new ZipInputStream(new FileInputStream(zipFile))) {
                ZipEntry entry;
                while ((entry = zip.getNextEntry()) != null) {
                    File resolved = new File(target, entry.getName()).getCanonicalFile();
                    if (!resolved.toPath().startsWith(target.getCanonicalFile().toPath())) {
                        throw new IOException("Blocked zip entry escaping target: " + entry.getName());
                    }
                    if (entry.isDirectory()) {
                        Files.createDirectories(resolved.toPath());
                    } else {
                        Files.createDirectories(resolved.getParentFile().toPath());
                        try (var out = new FileOutputStream(resolved)) {
                            zip.transferTo(out);
                        }
                    }
                }
            }
        }
    }

    static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
        return sb.toString();
    }

    static byte[] fromHex(String hex) {
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    /** Local parse helper to avoid a cross-package dependency. */
    static final class HttpParse {
        static int parseInt(String value, int fallback) {
            try { return Integer.parseInt(value.trim()); } catch (Exception e) { return fallback; }
        }
    }
}
