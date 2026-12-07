package com.erikraft.desktop.core;

import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.io.IOException;

/** Thin wrappers over Linux desktop integration (notifications, links, clipboard). */
public final class Os {
    private Os() {}

    public static boolean commandExists(String command) {
        String path = System.getenv("PATH");
        if (path == null) return false;
        for (String dir : path.split(":")) {
            java.io.File candidate = new java.io.File(dir, command);
            if (candidate.isFile() && candidate.canExecute()) return true;
        }
        return false;
    }

    public static void notify(String summary, String body) {
        if (commandExists("notify-send")) {
            try {
                new ProcessBuilder("notify-send", "--app-name=ErikrafT Multi-tool", summary, body)
                    .redirectErrorStream(true)
                    .start();
            } catch (IOException e) {
                Log.warn("notify-send failed: " + e.getMessage());
            }
        }
    }

    public static void openUri(String uri) {
        try {
            java.awt.Desktop desktop = java.awt.Desktop.isDesktopSupported()
                ? java.awt.Desktop.getDesktop() : null;
            if (desktop != null && desktop.isSupported(java.awt.Desktop.Action.BROWSE)) {
                desktop.browse(java.net.URI.create(uri));
                return;
            }
        } catch (Exception ignored) {
            // fall through to xdg-open
        }
        if (commandExists("xdg-open")) {
            try {
                new ProcessBuilder("xdg-open", uri).start();
            } catch (IOException e) {
                Log.warn("xdg-open failed: " + e.getMessage());
            }
        }
    }

    public static void copyToClipboard(String text) {
        Toolkit.getDefaultToolkit().getSystemClipboard()
            .setContents(new StringSelection(text == null ? "" : text), null);
    }
}
