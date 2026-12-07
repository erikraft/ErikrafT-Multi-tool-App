package com.erikraft.desktop.core;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Resolves the application's on-disk locations following the XDG Base Directory
 * Specification, and locates the bundled runtime assets when running from an
 * installed tree.
 */
public final class AppPaths {
    public static final String APP_DIR_NAME = "erikraft-multitool";

    private AppPaths() {}

    private static String env(String key) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? null : value;
    }

    private static Path home() {
        return Paths.get(System.getProperty("user.home", "."));
    }

    private static Path xdg(String envKey, String fallback) {
        String value = env(envKey);
        return value != null ? Paths.get(value) : home().resolve(fallback);
    }

    public static Path configDir() {
        return xdg("XDG_CONFIG_HOME", ".config").resolve(APP_DIR_NAME);
    }

    public static Path dataDir() {
        String override = env("ERIKRAFT_DATA_DIR");
        if (override != null) return Paths.get(override);
        return xdg("XDG_DATA_HOME", ".local/share").resolve(APP_DIR_NAME);
    }

    public static Path cacheDir() {
        return xdg("XDG_CACHE_HOME", ".cache").resolve(APP_DIR_NAME);
    }

    public static Path stateDir() {
        return xdg("XDG_STATE_HOME", ".local/state").resolve(APP_DIR_NAME);
    }

    public static Path logFile() {
        return stateDir().resolve("erikraft.log");
    }

    public static Path pluginsDir() {
        return dataDir().resolve("plugins");
    }

    public static Path certificatesDir() {
        return dataDir().resolve("certificates");
    }

    public static Path backupDir() {
        return dataDir().resolve("backups");
    }

    public static Path defaultDownloadDir() {
        String configured = ConfigStore.instance().get("downloadDir", null);
        if (configured != null && !configured.isBlank()) return Paths.get(configured);
        Path xdgDownload = xdg("XDG_DOWNLOAD_DIR", "Downloads");
        return Files.isDirectory(xdgDownload) ? xdgDownload : home().resolve("Downloads");
    }

    /** Installed application tree (ERIKRAFT_HOME), or null when running from a dev checkout. */
    public static Path installHome() {
        String value = env("ERIKRAFT_HOME");
        if (value != null) {
            Path p = Paths.get(value);
            if (Files.isDirectory(p)) return p;
        }
        return null;
    }

    public static void ensureDirectories() {
        for (Path dir : new Path[]{
            configDir(), dataDir(), cacheDir(), stateDir(), pluginsDir(), certificatesDir(), backupDir()}) {
            try {
                Files.createDirectories(dir);
            } catch (Exception ignored) {
                // A missing directory only degrades the feature that needs it.
            }
        }
    }

    public static File configFile() {
        return configDir().resolve("config.properties").toFile();
    }
}
