package com.erikraft.desktop.core;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** Minimal append-only logger. Never records secrets; tool logs keep their own buffers. */
public final class Log {
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");
    private static final Object LOCK = new Object();

    private Log() {}

    public static void info(String message) {
        write("INFO", message, null);
    }

    public static void warn(String message) {
        write("WARN", message, null);
    }

    public static void error(String message, Throwable error) {
        write("ERROR", message, error);
    }

    private static void write(String level, String message, Throwable error) {
        String line = TS.format(LocalDateTime.now()) + " [" + level + "] " + message;
        synchronized (LOCK) {
            System.err.println(line);
            if (error != null) {
                StringWriter sw = new StringWriter();
                error.printStackTrace(new PrintWriter(sw));
                System.err.print(sw);
            }
            try {
                Files.createDirectories(AppPaths.stateDir());
                StringBuilder sb = new StringBuilder(line).append(System.lineSeparator());
                if (error != null) {
                    StringWriter sw = new StringWriter();
                    error.printStackTrace(new PrintWriter(sw));
                    sb.append(sw);
                }
                Files.writeString(
                    AppPaths.logFile(),
                    sb.toString(),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException ignored) {
                // Logging must never break the app.
            }
        }
    }
}
