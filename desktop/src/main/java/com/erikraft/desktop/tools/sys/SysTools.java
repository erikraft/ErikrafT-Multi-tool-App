package com.erikraft.desktop.tools.sys;

import com.erikraft.desktop.core.AppPaths;
import com.erikraft.desktop.core.ConfigStore;
import com.erikraft.desktop.core.Log;
import com.erikraft.desktop.core.Os;
import com.erikraft.desktop.music.MusicPlayer;
import com.erikraft.desktop.tools.AbstractTool;
import com.erikraft.desktop.tools.Tool;
import com.erikraft.desktop.tools.ToolContext;
import com.erikraft.desktop.tools.ToolRegistry;
import com.erikraft.desktop.ui.Theme;
import com.erikraft.desktop.ui.Ui;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.JTextArea;

/** System information, a plugin runner, appearance/settings and the about screen. */
public final class SysTools {
    private SysTools() {}

    public static List<Tool> all() {
        return List.of(new SystemInfoTool(), new PluginTool(), new SettingsTool(), new AboutTool());
    }

    static final class SystemInfoTool extends AbstractTool {
        SystemInfoTool() {
            super("sys.info", ToolRegistry.SYSTEM, "System Info",
                "Operating system, hardware, Java runtime and where data is stored.");
        }

        @Override
        public JComponent build(ToolContext ctx) {
            JPanel root = new JPanel(new BorderLayout(0, 8));
            root.setOpaque(false);
            root.add(header("Values are read live from the JVM and the running kernel."), BorderLayout.NORTH);
            JTextArea out = Ui.outputArea(20);
            Runtime rt = Runtime.getRuntime();
            String text = "OS          : " + System.getProperty("os.name") + " " + System.getProperty("os.version")
                + " (" + System.getProperty("os.arch") + ")\n"
                + "Processors  : " + rt.availableProcessors() + "\n"
                + "Heap max    : " + (rt.maxMemory() / (1024 * 1024)) + " MiB\n"
                + "Heap used   : " + ((rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)) + " MiB\n"
                + "Java        : " + System.getProperty("java.vendor") + " " + System.getProperty("java.version") + "\n"
                + "User        : " + System.getProperty("user.name") + "\n"
                + "Config dir  : " + AppPaths.configDir() + "\n"
                + "Data dir    : " + AppPaths.dataDir() + "\n"
                + "Cache dir   : " + AppPaths.cacheDir() + "\n"
                + "Log file    : " + AppPaths.logFile() + "\n"
                + "Audio       : " + (MusicPlayer.instance().isAvailable() ? "output device available" : "no audio device detected") + "\n";
            out.setText(text);
            JPanel center = new JPanel(new BorderLayout(0, 8));
            center.setOpaque(false);
            JButton openData = Ui.ghostButton("Open data folder");
            openData.addActionListener(e -> Os.openUri("file://" + AppPaths.dataDir()));
            JPanel controls = toolbar();
            controls.add(openData);
            center.add(controls, BorderLayout.NORTH);
            center.add(Ui.scroll(out), BorderLayout.CENTER);
            root.add(center, BorderLayout.CENTER);
            return root;
        }
    }

    /** Reduced plugin runner: executes Python plugins and shows their output. */
    static final class PluginTool extends AbstractTool {
        PluginTool() {
            super("sys.plugins", ToolRegistry.SYSTEM, "Plugins",
                "Runs .py plugins from the data directory and shows their output.");
        }

        @Override
        public JComponent build(ToolContext ctx) {
            JPanel root = new JPanel(new BorderLayout(0, 8));
            root.setOpaque(false);
            root.add(header("The Android UI/DEX bridge is not available; plugins run as plain Python processes."), BorderLayout.NORTH);
            JComboBox<String> plugins = new JComboBox<>();
            JButton refresh = Ui.ghostButton("Refresh");
            JButton run = Ui.button("Run");
            JButton sample = Ui.ghostButton("Create sample");
            JTextArea out = Ui.outputArea(16);

            Runnable reload = () -> {
                plugins.removeAllItems();
                Path dir = AppPaths.pluginsDir();
                File[] files = dir.toFile().listFiles((d, n) -> n.endsWith(".py") || n.endsWith(".dolphyplugin") || n.endsWith(".erikraftplugin"));
                if (files != null) for (File f : files) plugins.addItem(f.getName());
                out.setText("Plugins directory: " + dir + "\n");
                if (plugins.getItemCount() == 0) out.append("No plugins found. Use \"Create sample\" to add one.\n");
            };
            refresh.addActionListener(e -> reload.run());
            sample.addActionListener(e -> {
                try {
                    Files.createDirectories(AppPaths.pluginsDir());
                    Files.writeString(AppPaths.pluginsDir().resolve("hello.py"),
                        "print('Hello from an ErikrafT desktop plugin')\n"
                        + "import os\n"
                        + "print('data dir:', os.environ.get('ERIKRAFT_DATA_DIR'))\n",
                        StandardCharsets.UTF_8);
                    reload.run();
                } catch (Exception ex) {
                    out.setText("Could not create sample: " + ex.getMessage());
                }
            });
            run.addActionListener(e -> {
                String name = (String) plugins.getSelectedItem();
                if (name == null) return;
                if (!Os.commandExists("python3")) {
                    out.setText("python3 was not found. Install Python 3 to run plugins.");
                    return;
                }
                File file = AppPaths.pluginsDir().resolve(name).toFile();
                out.setText("Running " + name + "…\n");
                ctx.background(() -> runPlugin(file), text -> out.setText(text),
                    err -> out.setText("Plugin failed: " + err.getMessage()));
            });
            reload.run();

            JPanel controls = toolbar();
            controls.add(plugins); plugins.setPreferredSize(new java.awt.Dimension(220, 30));
            controls.add(refresh); controls.add(sample); controls.add(run);
            JPanel center = new JPanel(new BorderLayout(0, 8));
            center.setOpaque(false);
            center.add(controls, BorderLayout.NORTH);
            center.add(Ui.scroll(out), BorderLayout.CENTER);
            root.add(center, BorderLayout.CENTER);
            return root;
        }

        private static String runPlugin(File file) throws Exception {
            ProcessBuilder builder = new ProcessBuilder("python3", file.getAbsolutePath());
            builder.redirectErrorStream(true);
            builder.environment().put("ERIKRAFT_DATA_DIR", AppPaths.dataDir().toString());
            builder.environment().put("ERIKRAFT_CONFIG_DIR", AppPaths.configDir().toString());
            Process process = builder.start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!process.waitFor(60, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return output + "\n[timed out after 60 s]";
            }
            return output;
        }
    }

    static final class SettingsTool extends AbstractTool {
        SettingsTool() {
            super("sys.settings", ToolRegistry.SYSTEM, "Appearance & Music",
                "Theme, accent colour and the looping theme music.");
        }

        @Override
        public JComponent build(ToolContext ctx) {
            JPanel root = new JPanel(new BorderLayout(0, 10));
            root.setOpaque(false);
            root.add(header("Changes are saved to the config directory and applied immediately."), BorderLayout.NORTH);

            JPanel body = Ui.column();

            JPanel themeCard = Ui.card();
            themeCard.setLayout(new BorderLayout(0, 8));
            themeCard.add(Ui.heading("Appearance"), BorderLayout.NORTH);
            JPanel themeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
            themeRow.setOpaque(false);
            JButton dark = Ui.button("Dark");
            JButton light = Ui.ghostButton("Light");
            JComboBox<String> accent = new JComboBox<>(new String[]{"Green", "Cyan", "Magenta", "Amber"});
            themeRow.add(dark); themeRow.add(light);
            themeRow.add(new JLabel("Accent")); themeRow.add(accent);
            themeCard.add(themeRow, BorderLayout.CENTER);
            dark.addActionListener(e -> { Theme.dark = true; ConfigStore.instance().setBoolean("darkTheme", true); saveAndApply(ctx); });
            light.addActionListener(e -> { Theme.dark = false; ConfigStore.instance().setBoolean("darkTheme", false); saveAndApply(ctx); });
            accent.addActionListener(e -> {
                Theme.accent = switch ((String) accent.getSelectedItem()) {
                    case "Cyan" -> Theme.NEON_CYAN;
                    case "Magenta" -> Theme.NEON_MAGENTA;
                    case "Amber" -> Theme.AMBER;
                    default -> Theme.NEON_GREEN;
                };
                ConfigStore.instance().set("accent", (String) accent.getSelectedItem());
                saveAndApply(ctx);
            });

            JPanel musicCard = Ui.card();
            musicCard.setLayout(new BorderLayout(0, 8));
            musicCard.add(Ui.heading("Theme music"), BorderLayout.NORTH);
            JPanel musicRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
            musicRow.setOpaque(false);
            JButton play = Ui.button("Play");
            JButton stop = Ui.ghostButton("Stop");
            MusicPlayer music = MusicPlayer.instance();
            JComboBox<String> track = new JComboBox<>(music.tracks().stream().map(MusicPlayer.Track::title).toArray(String[]::new));
            track.setSelectedIndex(music.trackIndex());
            JSlider volume = new JSlider(0, 100, Math.round(music.volume() * 100));
            volume.setPreferredSize(new java.awt.Dimension(160, 30));
            JButton mute = Ui.ghostButton(music.isMuted() ? "Unmute" : "Mute");
            musicRow.add(play); musicRow.add(stop); musicRow.add(track); musicRow.add(volume); musicRow.add(mute);
            musicCard.add(musicRow, BorderLayout.CENTER);
            play.addActionListener(e -> music.play());
            stop.addActionListener(e -> music.stop());
            track.addActionListener(e -> music.selectTrack(track.getSelectedIndex()));
            volume.addChangeListener(e -> music.setVolume(volume.getValue() / 100f));
            mute.addActionListener(e -> {
                music.toggleMute();
                mute.setText(music.isMuted() ? "Unmute" : "Mute");
            });

            body.add(themeCard);
            Ui.spacer(body, 10);
            body.add(musicCard);

            JPanel center = new JPanel(new BorderLayout());
            center.setOpaque(false);
            center.add(body, BorderLayout.NORTH);
            root.add(center, BorderLayout.CENTER);
            return root;
        }

        private static void saveAndApply(ToolContext ctx) {
            ConfigStore.instance().save();
            ctx.applyTheme();
        }
    }

    static final class AboutTool extends AbstractTool {
        AboutTool() {
            super("sys.about", ToolRegistry.SYSTEM, "About",
                "Version, ecosystem links and local backup guidance.");
        }

        @Override
        public JComponent build(ToolContext ctx) {
            JPanel root = new JPanel(new BorderLayout(0, 8));
            root.setOpaque(false);
            root.add(header("ErikrafT Multi-tool — Linux Desktop edition"), BorderLayout.NORTH);
            JTextArea out = Ui.outputArea(18);
            out.setText("""
                ErikrafT Multi-tool - Desktop (Linux)
                Version: 3.2-desktop

                Source : https://github.com/erikraft/ErikrafT-Multi-tool-App
                Releases: https://github.com/erikraft/ErikrafT-Multi-tool-App/releases
                Source ZIP: https://github.com/erikraft/ErikrafT-Multi-tool-App/archive/refs/heads/main.zip

                This desktop build ports the offline and network tools of the Android app.
                Hardware-only features (NFC, IR, BLE, USB HID, casting) are documented as
                unavailable in the Security Lab > Desktop Compatibility tool.
                """);
            JButton site = Ui.button("Open project page");
            site.addActionListener(e -> Os.openUri("https://github.com/erikraft/ErikrafT-Multi-tool-App"));
            JPanel controls = toolbar();
            controls.add(site);
            JPanel center = new JPanel(new BorderLayout(0, 8));
            center.setOpaque(false);
            center.add(controls, BorderLayout.NORTH);
            center.add(Ui.scroll(out), BorderLayout.CENTER);
            root.add(center, BorderLayout.CENTER);
            return root;
        }
    }
}
