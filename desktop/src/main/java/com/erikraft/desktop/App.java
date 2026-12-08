package com.erikraft.desktop;

import com.erikraft.desktop.core.AppPaths;
import com.erikraft.desktop.core.ConfigStore;
import com.erikraft.desktop.core.Log;
import com.erikraft.desktop.ui.MainWindow;
import com.erikraft.desktop.ui.Theme;
import com.erikraft.desktop.ui.Ui;
import java.awt.Color;
import javax.swing.UIManager;

/** Entry point for the Linux Desktop edition. */
public final class App {
    public static void main(String[] args) {
        if (args.length > 0 && args[0].equals("--selftest")) {
            System.exit(SelfTest.run());
        }
        try {
            AppPaths.ensureDirectories();
            ConfigStore config = ConfigStore.instance();
            Theme.dark = config.getBoolean("darkTheme", true);
            Theme.accent = accentFor(config.get("accent", "Green"));
            applyLookAndFeel();
            Log.info("ErikrafT Multi-tool desktop starting");
            new MainWindow().show();
        } catch (Throwable error) {
            Log.error("Fatal startup error", error);
            javax.swing.JOptionPane.showMessageDialog(null,
                "ErikrafT Multi-tool could not start:\n" + error,
                "Startup error", javax.swing.JOptionPane.ERROR_MESSAGE);
            System.exit(1);
        }
    }

    public static Color accentFor(String name) {
        return switch (name == null ? "Green" : name) {
            case "Cyan" -> Theme.NEON_CYAN;
            case "Magenta" -> Theme.NEON_MAGENTA;
            case "Amber" -> Theme.AMBER;
            default -> Theme.NEON_GREEN;
        };
    }

    private static void applyLookAndFeel() {
        try {
            UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
        } catch (Exception ignored) {
            // keep the default
        }
        UIManager.put("Panel.background", Theme.background());
        UIManager.put("OptionPane.background", Theme.surface());
        UIManager.put("OptionPane.messageForeground", Theme.text());
        UIManager.put("Label.foreground", Theme.text());
        UIManager.put("ComboBox.background", Theme.surfaceHigh());
        UIManager.put("ComboBox.foreground", Theme.text());
        UIManager.put("TextField.background", Theme.surfaceHigh());
        UIManager.put("TextField.foreground", Theme.text());
        UIManager.put("TextArea.background", Theme.surfaceHigh());
        UIManager.put("TextArea.foreground", Theme.text());
        UIManager.put("CheckBox.foreground", Theme.text());
        UIManager.put("CheckBox.background", Theme.background());
        UIManager.put("ProgressBar.background", Theme.surfaceHigh());
        UIManager.put("ProgressBar.foreground", Theme.accent());
        UIManager.put("Slider.background", Theme.background());
        UIManager.put("ScrollBar.thumb", Theme.border());
    }
}
