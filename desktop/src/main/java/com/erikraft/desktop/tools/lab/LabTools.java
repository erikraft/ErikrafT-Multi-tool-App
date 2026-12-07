package com.erikraft.desktop.tools.lab;

import com.erikraft.desktop.core.AppPaths;
import com.erikraft.desktop.tools.AbstractTool;
import com.erikraft.desktop.tools.Tool;
import com.erikraft.desktop.tools.ToolContext;
import com.erikraft.desktop.tools.ToolRegistry;
import com.erikraft.desktop.ui.Theme;
import com.erikraft.desktop.ui.Ui;
import java.awt.BorderLayout;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.util.List;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JTextArea;

/** Security-lab tools: the Zip Bomb generator plus an honest Android-only compatibility report. */
public final class LabTools {
    private LabTools() {}

    public static List<Tool> all() {
        return List.of(new ZipBombTool(), new AndroidOnlyTool());
    }

    static final class ZipBombTool extends AbstractTool {
        private record Preset(String label, long bytes, boolean real) {}

        private static final long REAL_LIMIT = 10L * 1024 * 1024 * 1024;

        private static final List<Preset> PRESETS = List.of(
            new Preset("Light · 100 MB", 100L * 1024 * 1024, true),
            new Preset("Medium · 1 GB", 1024L * 1024 * 1024, true),
            new Preset("Heavy · 10 GB", 10L * 1024 * 1024 * 1024, true),
            new Preset("Nested demo · ≥ 50 GB", 0, false));

        ZipBombTool() {
            super("lab.zipbomb", ToolRegistry.LAB, "Zip Bomb",
                "Writes a DEFLATE archive that expands to a controlled size; larger tiers are nested demos.");
        }

        @Override
        public JComponent build(ToolContext ctx) {
            JPanel root = new JPanel(new BorderLayout(0, 10));
            root.setOpaque(false);
            root.add(header("Real tiers up to 10 GiB are written for true; larger tiers emit a bounded nested sample and explain it."), BorderLayout.NORTH);
            root.add(Ui.banner(Theme.RED,
                "A zip bomb can exhaust disk, memory and CPU when extracted. Never extract the generated file on a machine you care about."),
                BorderLayout.NORTH);

            JComboBox<Preset> preset = new JComboBox<>(PRESETS.toArray(new Preset[0]));
            JButton generate = Ui.button("Generate ZIP");
            JProgressBar progress = new JProgressBar(0, 1000);
            progress.setStringPainted(true);
            JTextArea log = Ui.outputArea(10);

            JPanel controls = toolbar();
            controls.add(preset);
            controls.add(generate);

            generate.addActionListener(e -> {
                Preset selected = (Preset) preset.getSelectedItem();
                if (selected == null) return;
                File dir = AppPaths.defaultDownloadDir().resolve("DolphyZipBombs").toFile();
                File out = new File(dir, "dolphy-zipbomb-" + System.currentTimeMillis() + ".zip");
                log.setText("Generating " + selected.label + " → " + out.getAbsolutePath() + "\n");
                generate.setEnabled(false);
                ctx.background(() -> {
                    if (selected.real) writeReal(out, selected.bytes, p -> progress.setValue((int) (p * 1000)));
                    else writeNested(out, log);
                    return null;
                }, ignored -> {
                    progress.setValue(1000);
                    log.append("Done: " + out.getAbsolutePath() + "  (" + out.length() + " bytes)\n");
                    generate.setEnabled(true);
                }, err -> {
                    log.append("Failed: " + err.getMessage() + "\n");
                    generate.setEnabled(true);
                });
            });

            JPanel center = new JPanel(new BorderLayout(0, 8));
            center.setOpaque(false);
            center.add(controls, BorderLayout.NORTH);
            JPanel body = new JPanel(new BorderLayout(0, 8));
            body.setOpaque(false);
            body.add(progress, BorderLayout.NORTH);
            body.add(Ui.scroll(log), BorderLayout.CENTER);
            center.add(body, BorderLayout.CENTER);
            root.add(center, BorderLayout.CENTER);
            return root;
        }

        private static void writeReal(File out, long total, java.util.function.DoubleConsumer progress) throws Exception {
            out.getParentFile().mkdirs();
            byte[] zeros = new byte[1 << 20];
            try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(out), 1 << 16))) {
                zip.setLevel(Deflater.BEST_COMPRESSION);
                zip.putNextEntry(new ZipEntry("dolphy-zero-fill.bin"));
                long written = 0;
                while (written < total) {
                    int chunk = (int) Math.min(zeros.length, total - written);
                    zip.write(zeros, 0, chunk);
                    written += chunk;
                    if (written % (16L * 1024 * 1024) < zeros.length) progress.accept(written / (double) total);
                }
                zip.closeEntry();
            }
            progress.accept(1.0);
        }

        private static void writeNested(File out, JTextArea log) throws Exception {
            out.getParentFile().mkdirs();
            byte[] seed = buildSeed();
            byte[] layerA = wrap(seed, 8, 1);
            byte[] layerB = wrap(layerA, 8, 2);
            try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(out))) {
                zip.setLevel(Deflater.BEST_COMPRESSION);
                zip.putNextEntry(new ZipEntry("PLANO-DE-EXPANSAO.txt"));
                zip.write(("ErikrafT Zip Bomb (nested demo)\nFan-out: 8\nLayers: 2\n" +
                    "Sample expansion: ~" + (seed.length * 64L) + " bytes\n").getBytes());
                zip.closeEntry();
                zip.putNextEntry(new ZipEntry("camada-final.zip"));
                zip.write(layerB);
                zip.closeEntry();
            }
            log.append("Nested demonstration written (bounded sample).\n");
        }

        private static byte[] buildSeed() throws Exception {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(out)) {
                zip.setLevel(Deflater.BEST_COMPRESSION);
                zip.putNextEntry(new ZipEntry("seed.bin"));
                zip.write(new byte[1 << 20]);
                zip.closeEntry();
            }
            return out.toByteArray();
        }

        private static byte[] wrap(byte[] inner, int fanOut, int depth) throws Exception {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(out)) {
                zip.setLevel(Deflater.BEST_COMPRESSION);
                for (int i = 0; i < fanOut; i++) {
                    zip.putNextEntry(new ZipEntry("camada-" + depth + "/copia-" + i + ".zip"));
                    zip.write(inner);
                    zip.closeEntry();
                }
            }
            return out.toByteArray();
        }
    }

    /** A truthful status matrix for the features that cannot run on Linux. */
    static final class AndroidOnlyTool extends AbstractTool {
        AndroidOnlyTool() {
            super("lab.compat", ToolRegistry.LAB, "Desktop Compatibility",
                "Which Android features exist, were adapted, or are unavailable on Linux.");
        }

        @Override
        public JComponent build(ToolContext ctx) {
            JPanel root = new JPanel(new BorderLayout(0, 8));
            root.setOpaque(false);
            root.add(header("Nothing here is faked: unavailable features state why and what a desktop alternative would be."), BorderLayout.NORTH);
            JTextArea out = Ui.outputArea(24);
            out.setText(REPORT);
            out.setCaretPosition(0);
            root.add(Ui.scroll(out), BorderLayout.CENTER);
            return root;
        }

        private static final String REPORT = """
            ADAPTED TO LINUX DESKTOP (fully working)
              Downloads (chunked HTTP Range)        native port, progress grid
              Port scanner / host alive / DNS       native java.net
              HTTP request + stress lab             native java.net.http (bounded)
              TLS inspector                         native SSLSocket
              LAN scanner                           native interface enumeration + isReachable
              Hash / HMAC / encoders / hex viewer   native java.security
              AES-GCM / password generator          native javax.crypto
              Certificate generator                 OpenSSL (declared dependency)
              ZIP create/extract + Zip Bomb         native java.util.zip
              Secure erase                          native overwrite passes
              System info                           native OS/CPU/memory
              Smart Plug (simulated + schedules)    native scheduler + notify-send
              Theme music / mute / tracks           WS (javax.sound, offline)

            REQUIRES HARDWARE NOT PRESENT ON A PC (unavailable, not simulated)
              NFC read/write/emulation (HCE)        needs an NFC reader; Linux libnfc + PC/SC could bridge a USB reader
              Android Beam (CVE-2019-2114)          removed from modern Android; no desktop target
              Infrared transmit/jam                 needs an IR blaster; LIRC + a USB IR dongle could bridge
              Bluetooth LE spam / exploits          needs an adapter; BlueZ could bridge but the device exploits have no PC peer
              BLE smart lights / contacts / chat    needs BLE peers
              HID over USB/Bluetooth                could be done via USB gadget mode on specific hardware; not generic
              USB serial / hardware bridge          needs the specific device; /dev/ttyUSB + jSerialComm could bridge
              Shizuku / root-only packet tools      Android-specific privilege model
              Accessibility inspector of apps       Android AccessibilityService; AT-SPI is a different API
              Camera network scan / MyCam          desktop cameras exist but the OS apps are the sane choice
              DLNA / Chromecast casting             needs the media3/cast stack; VLC or gnome-network-displays is the desktop path
              Wi-Fi Direct / Quick Share            no OS-level equivalent
              Wi-Fi IPP printer over Android Wi-Fi  CUPS is the desktop print path

            PARTIALLY ADAPTED
              BitTorrent download                   handed to a system client (libtorrent native not bundled)
              Plugins (.dolphyplugin Python)        a reduced desktop runner executes plugins; the Compose
                                                    UI renderer and DEX/Java-bridge APIs are Android-only
              PDF payload reports                   use the system tools / LibreOffice; reportlab path is Python+Chaquopy
              Terminal / shell                      the desktop already has full shells; the in-app terminal is optional
            """;
    }
}
