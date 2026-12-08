package com.erikraft.desktop.tools.crypto;

import com.erikraft.desktop.core.AppPaths;
import com.erikraft.desktop.core.Os;
import com.erikraft.desktop.tools.AbstractTool;
import com.erikraft.desktop.tools.Tool;
import com.erikraft.desktop.tools.ToolContext;
import com.erikraft.desktop.tools.ToolRegistry;
import com.erikraft.desktop.ui.Ui;
import java.awt.BorderLayout;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;

/** AES-GCM, password generation and self-signed certificate creation (via OpenSSL). */
public final class CryptoTools {
    private CryptoTools() {}

    public static List<Tool> all() {
        return List.of(new AesTool(), new PasswordTool(), new CertificateTool());
    }

    static final class AesTool extends AbstractTool {
        AesTool() {
            super("crypto.aes", ToolRegistry.CRYPTO, "AES-GCM",
                "Password-based AES-256-GCM encryption with a random nonce.");
        }

        @Override
        public JComponent build(ToolContext ctx) {
            JPanel root = new JPanel(new BorderLayout(0, 8));
            root.setOpaque(false);
            root.add(header("PBKDF2 (120k iterations) derives the key; the nonce is stored beside the ciphertext."), BorderLayout.NORTH);
            JTextField password = Ui.textField("passphrase");
            JTextArea input = Ui.outputArea(5);
            input.setEditable(true);
            JTextArea out = Ui.outputArea(6);
            JButton encrypt = Ui.button("Encrypt");
            JButton decrypt = Ui.ghostButton("Decrypt");
            JPanel controls = toolbar();
            controls.add(Ui.dim("passphrase")); controls.add(password); password.setColumns(20);
            controls.add(encrypt); controls.add(decrypt);
            encrypt.addActionListener(e -> {
                try { out.setText(encrypt(password.getText(), input.getText())); }
                catch (Exception ex) { out.setText("Error: " + ex.getMessage()); }
            });
            decrypt.addActionListener(e -> {
                try { out.setText(decrypt(password.getText(), input.getText().trim())); }
                catch (Exception ex) { out.setText("Decryption failed (wrong passphrase or corrupt data)."); }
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

        private static String encrypt(String password, String plaintext) throws Exception {
            byte[] salt = new byte[16];
            byte[] nonce = new byte[12];
            SecureRandom random = new SecureRandom();
            random.nextBytes(salt);
            random.nextBytes(nonce);
            SecretKeySpec key = derive(password, salt);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, nonce));
            byte[] cipherText = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] payload = new byte[salt.length + nonce.length + cipherText.length];
            System.arraycopy(salt, 0, payload, 0, salt.length);
            System.arraycopy(nonce, 0, payload, salt.length, nonce.length);
            System.arraycopy(cipherText, 0, payload, salt.length + nonce.length, cipherText.length);
            return Base64.getEncoder().encodeToString(payload);
        }

        private static String decrypt(String password, String encoded) throws Exception {
            byte[] payload = Base64.getDecoder().decode(encoded);
            byte[] salt = java.util.Arrays.copyOfRange(payload, 0, 16);
            byte[] nonce = java.util.Arrays.copyOfRange(payload, 16, 28);
            byte[] cipherText = java.util.Arrays.copyOfRange(payload, 28, payload.length);
            SecretKeySpec key = derive(password, salt);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, nonce));
            return new String(cipher.doFinal(cipherText), StandardCharsets.UTF_8);
        }

        private static SecretKeySpec derive(String password, byte[] salt) throws Exception {
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            var spec = new PBEKeySpec(password.toCharArray(), salt, 120_000, 256);
            return new SecretKeySpec(factory.generateSecret(spec).getEncoded(), "AES");
        }
    }

    static final class PasswordTool extends AbstractTool {
        PasswordTool() {
            super("crypto.password", ToolRegistry.CRYPTO, "Password Generator",
                "Cryptographically strong passwords with selectable character classes.");
        }

        @Override
        public JComponent build(ToolContext ctx) {
            JPanel root = new JPanel(new BorderLayout(0, 8));
            root.setOpaque(false);
            root.add(header("Uses SecureRandom. Nothing is stored or sent anywhere."), BorderLayout.NORTH);
            JTextField length = Ui.textField("20");
            JCheckBox upper = new JCheckBox("A-Z", true);
            JCheckBox lower = new JCheckBox("a-z", true);
            JCheckBox digits = new JCheckBox("0-9", true);
            JCheckBox symbols = new JCheckBox("!@#$", true);
            for (JCheckBox box : new JCheckBox[]{upper, lower, digits, symbols}) box.setOpaque(false);
            JButton generate = Ui.button("Generate");
            JTextArea out = Ui.outputArea(4);
            JPanel controls = toolbar();
            controls.add(Ui.dim("length")); controls.add(length); length.setColumns(4);
            controls.add(upper); controls.add(lower); controls.add(digits); controls.add(symbols);
            controls.add(generate);
            generate.addActionListener(e -> {
                String alphabet = "";
                if (upper.isSelected()) alphabet += "ABCDEFGHJKLMNPQRSTUVWXYZ";
                if (lower.isSelected()) alphabet += "abcdefghijkmnopqrstuvwxyz";
                if (digits.isSelected()) alphabet += "23456789";
                if (symbols.isSelected()) alphabet += "!@#$%^&*()-_=+[]{}";
                if (alphabet.isEmpty()) { out.setText("Select at least one character class."); return; }
                int len = Math.max(4, Math.min(128, parse(length.getText(), 20)));
                StringBuilder pw = new StringBuilder();
                SecureRandom random = new SecureRandom();
                for (int i = 0; i < len; i++) pw.append(alphabet.charAt(random.nextInt(alphabet.length())));
                out.setText(pw.toString());
                Os.copyToClipboard(pw.toString());
            });
            JPanel center = new JPanel(new BorderLayout(0, 8));
            center.setOpaque(false);
            center.add(controls, BorderLayout.NORTH);
            center.add(Ui.scroll(out), BorderLayout.CENTER);
            root.add(center, BorderLayout.CENTER);
            return root;
        }
    }

    static final class CertificateTool extends AbstractTool {
        CertificateTool() {
            super("crypto.cert", ToolRegistry.CRYPTO, "Certificate Generator",
                "Creates a self-signed X.509 certificate, key and PKCS#12 bundle.");
        }

        @Override
        public JComponent build(ToolContext ctx) {
            JPanel root = new JPanel(new BorderLayout(0, 8));
            root.setOpaque(false);
            root.add(header("Written to the chosen folder as .crt, .key and .p12. OpenSSL performs the signing."), BorderLayout.NORTH);
            JTextField cn = Ui.textField("localhost");
            JTextField org = Ui.textField("ErikrafT");
            JTextField days = Ui.textField("825");
            JTextField dir = Ui.textField(AppPaths.certificatesDir().toString());
            JButton run = Ui.button("Generate");
            JTextArea out = Ui.outputArea(8);
            JPanel controls = toolbar();
            controls.add(Ui.dim("CN")); controls.add(cn); cn.setColumns(16);
            controls.add(Ui.dim("O")); controls.add(org); org.setColumns(12);
            controls.add(Ui.dim("days")); controls.add(days); days.setColumns(5);
            controls.add(dir); dir.setColumns(20);
            controls.add(run);
            run.addActionListener(e -> {
                if (!Os.commandExists("openssl")) {
                    out.setText("openssl was not found. Install it (apt install openssl) to generate certificates.");
                    return;
                }
                out.setText("Generating…\n");
                run.setEnabled(false);
                String command = cn.getText().trim();
                String organization = org.getText().trim();
                String validity = days.getText().trim();
                File target = new File(dir.getText().trim());
                ctx.background(() -> generate(command, organization, validity, target),
                    text -> { out.setText(text); run.setEnabled(true); },
                    err -> { out.append("Failed: " + err.getMessage() + "\n"); run.setEnabled(true); });
            });
            JPanel center = new JPanel(new BorderLayout(0, 8));
            center.setOpaque(false);
            center.add(controls, BorderLayout.NORTH);
            center.add(Ui.scroll(out), BorderLayout.CENTER);
            root.add(center, BorderLayout.CENTER);
            return root;
        }

        private static String generate(String cn, String org, String days, File dir) throws Exception {
            if (!dir.exists() && !dir.mkdirs()) throw new IllegalStateException("Cannot create " + dir);
            if (cn.isBlank() || cn.contains("/") || cn.contains("..")) throw new IllegalArgumentException("Invalid common name");
            File key = new File(dir, cn + ".key");
            File crt = new File(dir, cn + ".crt");
            File p12 = new File(dir, cn + ".p12");
            run("openssl", "req", "-x509", "-newkey", "rsa:2048", "-sha256", "-days", days,
                "-keyout", key.getAbsolutePath(), "-out", crt.getAbsolutePath(),
                "-subj", "/CN=" + cn + "/O=" + org, "-nodes");
            run("openssl", "pkcs12", "-export", "-inkey", key.getAbsolutePath(),
                "-in", crt.getAbsolutePath(), "-out", p12.getAbsolutePath(),
                "-passout", "pass:erikraft", "-name", cn);
            return "Certificate : " + crt.getAbsolutePath() + "\nPrivate key : " + key.getAbsolutePath()
                + "\nPKCS#12     : " + p12.getAbsolutePath() + " (password: erikraft)\n";
        }

        private static void run(String... command) throws Exception {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            int code = process.waitFor();
            if (code != 0) throw new IllegalStateException(String.join(" ", command) + " failed: " + output);
        }
    }

    static int parse(String value, int fallback) {
        try { return Integer.parseInt(value.trim()); } catch (Exception e) { return fallback; }
    }
}
