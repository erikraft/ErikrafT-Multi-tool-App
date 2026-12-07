package com.erikraft.installer;

import com.erikraft.desktop.core.AppPaths;
import com.erikraft.desktop.core.Log;
import com.erikraft.desktop.core.Os;
import com.erikraft.desktop.music.MusicPlayer;
import com.erikraft.desktop.ui.RoundedPanel;
import com.erikraft.desktop.ui.Theme;
import com.erikraft.desktop.ui.Ui;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import javax.swing.Box;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JSlider;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/**
 * Custom graphical installer for the Linux Desktop edition.
 *
 * <p>The music system is part of this window: it starts looping when the installer opens, has a
 * header mute/sound control, a volume slider and a track selector, keeps a single player, runs
 * offline and never blocks installation. Preferences match the app (initial volume ~0.35).
 */
public final class InstallerApp {
    private final JFrame frame = new JFrame("ErikrafT Multi-tool — Setup");
    private final MusicPlayer music = MusicPlayer.instance();
    private JButton muteButton;
    private JProgressBar progress;
    private JTextArea log;
    private Path source;
    private JTextField prefixField;
    private JTextField dataField;
    private JCheckBox desktopEntry;

    public static void main(String[] args) {
        if (args.length > 0 && args[0].equals("--silent-install")) {
            String prefix = args.length > 1 ? args[1] : Path.of(System.getProperty("user.home"), ".local").toString();
            String dataDir = args.length > 2 ? args[2] : Path.of(System.getProperty("user.home"), ".local/share/erikraft-multitool").toString();
            System.exit(silentInstall(prefix, dataDir));
        }
        SwingUtilities.invokeLater(() -> new InstallerApp().start());
    }

    /** Headless install used by CI/tests: copies the bundle and registers the app without a GUI. */
    public static int silentInstall(String prefixValue, String dataDirValue) {
        Path source = locateSource();
        if (source == null) {
            System.out.println("silent-install: application bundle not found");
            return 1;
        }
        try {
            Path prefix = resolvePrefix(prefixValue);
            Path dest = prefix.resolve("erikraft-multitool");
            if (!dest.toAbsolutePath().normalize().equals(source.toAbsolutePath().normalize())) {
                copyTree(source, dest, f -> { });
            }
            Path bin = prefix.resolve("bin");
            Files.createDirectories(bin);
            Path launcher = bin.resolve("erikraft-multitool");
            String script = "#!/bin/sh\n"
                + "export ERIKRAFT_HOME=\"" + dest + "\"\n"
                + "export ERIKRAFT_DATA_DIR=\"" + dataDirValue + "\"\n"
                + "exec \"" + dest.resolve("bin").resolve("ErikrafT-Multi-tool") + "\" \"$@\"\n";
            Files.writeString(launcher, script, StandardCharsets.UTF_8);
            launcher.toFile().setExecutable(true);

            Path apps = Path.of(System.getProperty("user.home"), ".local/share/applications");
            Files.createDirectories(apps);
            Path icon = dest.resolve("share").resolve("erikraft-multitool.png");
            String iconLine = Files.isRegularFile(icon) ? "Icon=" + icon + "\n" : "Icon=utilities-terminal\n";
            String entry = "[Desktop Entry]\nType=Application\nName=ErikrafT Multi-tool\n"
                + "Comment=Offline and network security tools\n"
                + "Exec=" + launcher + " %U\n" + iconLine
                + "Terminal=false\nCategories=Utility;\n";
            Files.writeString(apps.resolve("erikraft-multitool.desktop"), entry, StandardCharsets.UTF_8);
            System.out.println("silent-install: OK -> " + launcher);
            return 0;
        } catch (Exception error) {
            System.out.println("silent-install: FAILED " + error);
            return 1;
        }
    }

    private void start() {
        AppPaths.ensureDirectories();
        source = locateSource();
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        frame.setMinimumSize(new Dimension(720, 520));
        frame.setSize(860, 600);
        frame.setLocationRelativeTo(null);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                shutdown();
            }
        });
        frame.setContentPane(buildContent());
        frame.setVisible(true);
        // Music starts automatically and loops until the installer closes.
        SwingUtilities.invokeLater(music::play);
    }

    private JPanel buildContent() {
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Theme.background());
        root.add(buildHeader(), BorderLayout.NORTH);
        root.add(buildBody(), BorderLayout.CENTER);
        root.add(buildFooter(), BorderLayout.SOUTH);
        return root;
    }

    /** Header carries the branding and the always-visible sound/mute control. */
    private JPanel buildHeader() {
        RoundedPanel header = new RoundedPanel(0, Theme.surface(), Theme.border());
        header.setLayout(new BorderLayout());
        header.setBorder(new javax.swing.border.EmptyBorder(14, 18, 14, 18));

        JPanel titles = new JPanel(new BorderLayout());
        titles.setOpaque(false);
        JLabel title = new JLabel("ErikrafT Multi-tool — Linux Setup");
        title.setFont(Ui.font(Font.BOLD, 18f));
        title.setForeground(Theme.text());
        JLabel subtitle = Ui.dim("Installs the desktop edition for your user account. No administrator rights needed.");
        titles.add(title, BorderLayout.NORTH);
        titles.add(subtitle, BorderLayout.SOUTH);
        header.add(titles, BorderLayout.WEST);

        JPanel audio = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        audio.setOpaque(false);

        muteButton = Ui.ghostButton(music.isMuted() ? "🔇" : "🔊");
        muteButton.setFont(Ui.font(Font.PLAIN, 16f));
        muteButton.addActionListener(e -> {
            music.toggleMute();
            muteButton.setText(music.isMuted() ? "🔇" : "🔊");
        });

        JComboBox<String> trackBox = new JComboBox<>(
            music.tracks().stream().map(MusicPlayer.Track::title).toArray(String[]::new));
        trackBox.setSelectedIndex(music.trackIndex());
        trackBox.addActionListener(e -> music.selectTrack(trackBox.getSelectedIndex()));

        JSlider volume = new JSlider(0, 100, Math.round(music.volume() * 100));
        volume.setPreferredSize(new Dimension(120, 28));
        volume.setOpaque(false);
        volume.addChangeListener(e -> music.setVolume(volume.getValue() / 100f));

        audio.add(new JLabel("♪"));
        audio.add(trackBox);
        audio.add(volume);
        audio.add(muteButton);
        header.add(audio, BorderLayout.EAST);
        return header;
    }

    private JPanel buildBody() {
        JPanel body = new JPanel();
        body.setBackground(Theme.background());
        body.setLayout(new javax.swing.BoxLayout(body, javax.swing.BoxLayout.Y_AXIS));
        body.setBorder(new javax.swing.border.EmptyBorder(18, 18, 8, 18));

        JPanel card = Ui.card();
        card.setLayout(new javax.swing.BoxLayout(card, javax.swing.BoxLayout.Y_AXIS));

        prefixField = Ui.textField("~/.local");
        prefixField.setText(Path.of(System.getProperty("user.home"), ".local").toString());
        dataField = Ui.textField("");
        dataField.setText(Path.of(System.getProperty("user.home"), ".local/share/erikraft-multitool").toString());
        desktopEntry = new JCheckBox("Create an application-menu shortcut", true);
        desktopEntry.setOpaque(false);
        desktopEntry.setForeground(Theme.text());

        card.add(row("Install to", prefixField));
        card.add(Box.createVerticalStrut(8));
        card.add(row("Data folder", dataField));
        card.add(Box.createVerticalStrut(8));
        card.add(desktopEntry);
        card.add(Box.createVerticalStrut(12));

        progress = new JProgressBar(0, 100);
        progress.setStringPainted(true);
        progress.setForeground(Theme.accent());
        progress.setBackground(Theme.surfaceHigh());
        card.add(progress);

        body.add(card);
        body.add(Box.createVerticalStrut(12));

        log = Ui.outputArea(10);
        log.setText("Source : " + (source == null ? "not found (running from a development build)" : source) + "\n"
            + "Music   : starts automatically, loops, and stops when this window closes.\n");
        body.add(Ui.scroll(log));
        return body;
    }

    private JPanel row(String label, JTextField field) {
        JPanel row = new JPanel(new BorderLayout(10, 0));
        row.setOpaque(false);
        JLabel name = Ui.dim(label);
        name.setPreferredSize(new Dimension(110, 28));
        row.add(name, BorderLayout.WEST);
        row.add(field, BorderLayout.CENTER);
        return row;
    }

    private JPanel buildFooter() {
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 12));
        footer.setBackground(Theme.background());
        JButton install = Ui.button("Install");
        JButton launch = Ui.ghostButton("Launch app");
        JButton close = Ui.ghostButton("Close");
        install.addActionListener(e -> install());
        launch.addActionListener(e -> launchApp());
        close.addActionListener(e -> shutdown());
        footer.add(close);
        footer.add(launch);
        footer.add(install);
        return footer;
    }

    private void install() {
        if (source == null) {
            log.append("\nCannot install: the application bundle was not found next to this installer.\n");
            return;
        }
        Path prefix = resolvePrefix(prefixField.getText());
        Path dest = prefix.resolve("erikraft-multitool");
        progress.setValue(0);
        log.append("\nInstalling to " + dest + "\n");
        Thread worker = new Thread(() -> {
            try {
                if (!dest.toAbsolutePath().normalize().equals(source.toAbsolutePath().normalize())) {
                    copyTree(source, dest, fraction -> SwingUtilities.invokeLater(() -> progress.setValue((int) (fraction * 100))));
                } else {
                    log.append("Already running from the destination; registering only.\n");
                }
                writeLauncher(prefix, dest);
                if (desktopEntry.isSelected()) writeDesktopEntry(prefix, dest);
                persistDataDir();
                SwingUtilities.invokeLater(() -> {
                    progress.setValue(100);
                    log.append("Done. You can launch the app from the menu or the button below.\n");
                    Os.notify("ErikrafT Multi-tool", "Installation finished");
                });
            } catch (Exception error) {
                Log.error("Install failed", error);
                SwingUtilities.invokeLater(() -> log.append("Install failed: " + error.getMessage() + "\n"));
            }
        }, "installer-worker");
        worker.setDaemon(true);
        worker.start();
    }

    private void persistDataDir() {
        String value = dataField.getText().trim();
        if (value.isEmpty()) return;
        com.erikraft.desktop.core.ConfigStore cfg = com.erikraft.desktop.core.ConfigStore.instance();
        Path configDir = AppPaths.configDir();
        try {
            Files.createDirectories(configDir);
            Path cfgFile = configDir.resolve("config.properties");
            String existing = Files.isRegularFile(cfgFile) ? Files.readString(cfgFile) : "";
            if (!existing.contains("dataDir=")) {
                Files.writeString(cfgFile, existing + "dataDir=" + value + "\n", StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            Log.warn("Could not persist data dir: " + e.getMessage());
        }
    }

    private void writeLauncher(Path prefix, Path dest) throws IOException {
        Path bin = prefix.resolve("bin");
        Files.createDirectories(bin);
        Path launcher = bin.resolve("erikraft-multitool");
        String script = "#!/bin/sh\n"
            + "export ERIKRAFT_HOME=\"" + dest + "\"\n"
            + "export ERIKRAFT_DATA_DIR=\"" + dataField.getText().trim() + "\"\n"
            + "exec \"" + dest.resolve("bin").resolve("ErikrafT-Multi-tool") + "\" \"$@\"\n";
        Files.writeString(launcher, script, StandardCharsets.UTF_8);
        launcher.toFile().setExecutable(true);
        log.append("Wrote launcher " + launcher + "\n");
    }

    private void writeDesktopEntry(Path prefix, Path dest) throws IOException {
        Path dir = Path.of(System.getProperty("user.home"), ".local/share/applications");
        Files.createDirectories(dir);
        Path icon = dest.resolve("share").resolve("erikraft-multitool.png");
        String iconLine = Files.isRegularFile(icon) ? "Icon=" + icon + "\n" : "Icon=utilities-terminal\n";
        String entry = "[Desktop Entry]\n"
            + "Type=Application\n"
            + "Name=ErikrafT Multi-tool\n"
            + "Comment=Offline and network security tools\n"
            + "Exec=" + prefix.resolve("bin").resolve("erikraft-multitool") + " %U\n"
            + iconLine
            + "Terminal=false\n"
            + "Categories=Utility;\n";
        Files.writeString(dir.resolve("erikraft-multitool.desktop"), entry, StandardCharsets.UTF_8);
        log.append("Wrote desktop entry.\n");
    }

    private void launchApp() {
        Path launcher = resolvePrefix(prefixField.getText()).resolve("bin").resolve("erikraft-multitool");
        try {
            new ProcessBuilder(launcher.toString()).start();
        } catch (IOException e) {
            log.append("Could not launch: " + e.getMessage() + "\n");
        }
    }

    /**
     * Resolves the installation prefix to an absolute, normalized path. Accepts an absolute
     * path unchanged, a relative path (resolved against the working directory) and a leading
     * {@code ~} (expanded to the user's home).
     */
    static Path resolvePrefix(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) {
            value = System.getProperty("user.home") + "/.local";
        } else if (value.equals("~") || value.startsWith("~/")) {
            value = System.getProperty("user.home") + value.substring(1);
        }
        return Path.of(value).toAbsolutePath().normalize();
    }

    private void shutdown() {
        music.close();
        frame.dispose();
        System.exit(0);
    }

    private static Path locateSource() {
        String home = System.getenv("ERIKRAFT_HOME");
        if (home != null) {
            Path p = Path.of(home);
            if (Files.isDirectory(p) && Files.isDirectory(p.resolve("bin"))) return p;
        }
        String javaHome = System.getProperty("java.home");
        if (javaHome != null) {
            Path jh = Path.of(javaHome);
            Path root = jh.getParent() == null ? null : jh.getParent().getParent();
            if (root != null && Files.isDirectory(root.resolve("bin"))) return root;
        }
        return null;
    }

    private static void copyTree(Path source, Path dest, java.util.function.DoubleConsumer onProgress) throws IOException {
        long count = countFiles(source);
        final long total = count == 0 ? 1 : count;
        long[] copied = {0};
        Files.walkFileTree(source, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Files.createDirectories(dest.resolve(source.relativize(dir).toString()));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Path target = dest.resolve(source.relativize(file).toString());
                Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
                copied[0]++;
                onProgress.accept(copied[0] / (double) total);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static long countFiles(Path source) throws IOException {
        long[] count = {0};
        Files.walkFileTree(source, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                count[0]++;
                return FileVisitResult.CONTINUE;
            }
        });
        return count[0];
    }
}
