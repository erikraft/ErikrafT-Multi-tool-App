package com.erikraft.desktop.core;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Properties;

/** Typed, persisted application preferences under the XDG config directory. */
public final class ConfigStore {
    private static final ConfigStore INSTANCE = new ConfigStore();

    private final Properties properties = new Properties();
    private final File file = AppPaths.configFile();

    private ConfigStore() {
        load();
    }

    public static ConfigStore instance() {
        return INSTANCE;
    }

    public synchronized void load() {
        if (!file.isFile()) return;
        try (InputStream in = new FileInputStream(file)) {
            properties.load(in);
        } catch (IOException e) {
            Log.error("Could not read config", e);
        }
    }

    public synchronized String get(String key, String fallback) {
        return properties.getProperty(key, fallback);
    }

    public synchronized boolean getBoolean(String key, boolean fallback) {
        String value = properties.getProperty(key);
        return value == null ? fallback : Boolean.parseBoolean(value);
    }

    public synchronized int getInt(String key, int fallback) {
        String value = properties.getProperty(key);
        if (value == null) return fallback;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public synchronized float getFloat(String key, float fallback) {
        String value = properties.getProperty(key);
        if (value == null) return fallback;
        try {
            return Float.parseFloat(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public synchronized void set(String key, String value) {
        if (value == null) properties.remove(key);
        else properties.setProperty(key, value);
    }

    public synchronized void setBoolean(String key, boolean value) {
        set(key, Boolean.toString(value));
    }

    public synchronized void setInt(String key, int value) {
        set(key, Integer.toString(value));
    }

    public synchronized void setFloat(String key, float value) {
        set(key, Float.toString(value));
    }

    public synchronized void save() {
        try {
            File parent = file.getParentFile();
            if (parent != null) parent.mkdirs();
            try (OutputStream out = new FileOutputStream(file)) {
                properties.store(out, "ErikrafT Multi-tool desktop configuration");
            }
        } catch (IOException e) {
            Log.error("Could not write config", e);
        }
    }
}
