package com.erikraft.desktop.music;

import com.erikraft.desktop.core.AppPaths;
import com.erikraft.desktop.core.Log;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.FloatControl;

/**
 * Looping background music for the app and the graphical installer.
 *
 * <p>Reproduces the Android theme behaviour (loop, ~0.35 initial volume, two selectable tracks)
 * without the Android {@code MediaPlayer}. MP3 is transcoded to WAV at build time so only the
 * JDK's built-in audio engine is required at runtime. A single {@link Clip} is ever created, so
 * two players can never overlap. Every failure degrades to silence and never blocks the caller.
 */
public final class MusicPlayer {
    public static final String MAIN = "main";
    public static final String CLASSIC = "classic";

    public record Track(String id, String title, String file) {}

    public interface Listener {
        void onMusicChanged(MusicPlayer player);
    }

    private static final MusicPlayer INSTANCE = new MusicPlayer();

    private final List<Track> tracks = List.of(
        new Track(MAIN, "ErikrafT Theme (main)", "theme-main.wav"),
        new Track(CLASSIC, "ErikrafT Theme (classic)", "theme-classic.wav"));

    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private Clip clip;
    private boolean available = true;
    private boolean playing;
    private boolean muted;
    private float volume = 0.35f;
    private int trackIndex = 0;

    private MusicPlayer() {}

    public static MusicPlayer instance() {
        return INSTANCE;
    }

    public List<Track> tracks() {
        return tracks;
    }

    public boolean isAvailable() {
        return available;
    }

    public boolean isPlaying() {
        return playing;
    }

    public boolean isMuted() {
        return muted;
    }

    public float volume() {
        return volume;
    }

    public int trackIndex() {
        return trackIndex;
    }

    public void setVolume(float value) {
        this.volume = Math.max(0f, Math.min(1f, value));
        applyGain();
        fire();
    }

    public void setMuted(boolean value) {
        this.muted = value;
        applyGain();
        fire();
    }

    public void toggleMute() {
        setMuted(!muted);
    }

    /** Starts looping the selected track from the beginning, replacing any current playback. */
    public synchronized void play() {
        try {
            releaseClip();
            AudioInputStream in = openTrack(tracks.get(trackIndex));
            if (in == null) {
                available = false;
                Log.warn("Theme audio asset not found: " + tracks.get(trackIndex).file());
                fire();
                return;
            }
            clip = AudioSystem.getClip();
            clip.open(in);
            clip.loop(Clip.LOOP_CONTINUOUSLY);
            playing = true;
            available = true;
            applyGain();
            Log.info("Theme music started: " + tracks.get(trackIndex).title());
        } catch (Throwable error) {
            available = false;
            playing = false;
            Log.warn("Theme music unavailable: " + error.getMessage());
        }
        fire();
    }

    public synchronized void selectTrack(int index) {
        if (index < 0 || index >= tracks.size()) return;
        boolean wasPlaying = playing;
        trackIndex = index;
        if (wasPlaying) {
            play();
        } else {
            fire();
        }
    }

    public synchronized void stop() {
        try {
            if (clip != null) {
                clip.stop();
                clip.setFramePosition(0);
            }
        } catch (Throwable ignored) {
            // best effort
        }
        playing = false;
        fire();
    }

    /** Fully releases the audio device. Called when the window closes. */
    public synchronized void close() {
        releaseClip();
        playing = false;
        fire();
    }

    public void addListener(Listener listener) {
        listeners.add(listener);
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    private void releaseClip() {
        if (clip != null) {
            try {
                if (clip.isRunning()) clip.stop();
                clip.flush();
                clip.close();
            } catch (Throwable ignored) {
                // best effort
            }
            clip = null;
        }
        playing = false;
    }

    private void applyGain() {
        if (clip == null) return;
        try {
            FloatControl gain = (FloatControl) clip.getControl(FloatControl.Type.MASTER_GAIN);
            float linear = muted ? 0f : volume;
            float db;
            if (linear <= 0.0001f) {
                db = gain.getMinimum();
            } else {
                db = (float) (20.0 * Math.log10(linear));
                db = Math.max(gain.getMinimum(), Math.min(gain.getMaximum(), db));
            }
            gain.setValue(db);
        } catch (Throwable noGainControl) {
            // Line has no gain control: fall back to stop/start for mute only.
            try {
                if (muted && clip.isRunning()) clip.stop();
                else if (!muted && !clip.isRunning()) clip.start();
            } catch (Throwable ignored) {
                // ignore
            }
        }
    }

    private AudioInputStream openTrack(Track track) {
        // 1) External override directory (development / portable bundle).
        Path dir = audioDir();
        if (dir != null) {
            Path file = dir.resolve(track.file());
            if (Files.isRegularFile(file)) {
                try {
                    return AudioSystem.getAudioInputStream(new BufferedInputStream(Files.newInputStream(file)));
                } catch (Throwable e) {
                    Log.warn("Could not open " + file + ": " + e.getMessage());
                }
            }
        }
        // 2) Classpath resource bundled inside the jar.
        InputStream stream = MusicPlayer.class.getResourceAsStream("/audio/" + track.file());
        if (stream == null) return null;
        try {
            return AudioSystem.getAudioInputStream(new BufferedInputStream(stream));
        } catch (Throwable e) {
            Log.warn("Could not decode bundled track: " + e.getMessage());
            return null;
        }
    }

    private Path audioDir() {
        String override = System.getenv("ERIKRAFT_AUDIO_DIR");
        if (override != null && !override.isBlank()) {
            Path p = Path.of(override);
            if (Files.isDirectory(p)) return p;
        }
        Path home = AppPaths.installHome();
        if (home != null) {
            Path share = home.resolve("share").resolve("audio");
            if (Files.isDirectory(share)) return share;
        }
        return null;
    }

    private void fire() {
        for (Listener listener : listeners) {
            try {
                listener.onMusicChanged(this);
            } catch (Throwable ignored) {
                // a broken listener must not stop playback
            }
        }
        // Persist the user's music preferences.
        com.erikraft.desktop.core.ConfigStore cfg = com.erikraft.desktop.core.ConfigStore.instance();
        cfg.setFloat("musicVolume", volume);
        cfg.setBoolean("musicMuted", muted);
        cfg.setInt("musicTrack", trackIndex);
        cfg.save();
    }

    /** Convenience for callers that only need a File (used by the installer copy step). */
    public File fileFor(Track track) {
        Path dir = audioDir();
        return dir == null ? null : dir.resolve(track.file()).toFile();
    }
}
