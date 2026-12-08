package com.erikraft.desktop.tools;

import com.erikraft.desktop.core.ConfigStore;
import com.erikraft.desktop.core.Os;
import java.util.function.Consumer;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;

/** Services a tool may use: config, background work, notifications and the owning frame. */
public final class ToolContext {
    private final JFrame owner;
    private Runnable onThemeChanged = () -> {};

    public ToolContext(JFrame owner) {
        this.owner = owner;
    }

    public JFrame owner() {
        return owner;
    }

    /** Registered by the shell so a tool (e.g. Settings) can rebuild the UI after a theme change. */
    public void setOnThemeChanged(Runnable action) {
        this.onThemeChanged = action == null ? () -> {} : action;
    }

    public void applyTheme() {
        onThemeChanged.run();
    }

    public ConfigStore config() {
        return ConfigStore.instance();
    }

    public void notifyUser(String summary, String body) {
        Os.notify(summary, body);
    }

    /** Runs {@code work} off the EDT and delivers its result on the EDT. */
    public <T> void background(SupplierWithException<T> work, Consumer<T> onDone, Consumer<Throwable> onError) {
        SwingWorker<T, Void> worker = new SwingWorker<>() {
            @Override
            protected T doInBackground() throws Exception {
                return work.get();
            }

            @Override
            protected void done() {
                try {
                    onDone.accept(get());
                } catch (Exception e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    if (onError != null) onError.accept(cause);
                }
            }
        };
        worker.execute();
    }

    public interface SupplierWithException<T> {
        T get() throws Exception;
    }

    public static void onEdt(Runnable runnable) {
        if (SwingUtilities.isEventDispatchThread()) runnable.run();
        else SwingUtilities.invokeLater(runnable);
    }
}
