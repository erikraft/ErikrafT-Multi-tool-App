package com.erikraft.tool

import android.media.MediaPlayer
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

internal object MusicThemeTrack {
    const val MAIN = "main"
    const val CLASSIC = "classic"

    fun assetName(track: String): String = when (track) {
        CLASSIC -> "music_theme_erikraft_multi-tool.mp3"
        else -> "music_theme_main_erikraft_multi-tool.mp3"
    }
}

private const val MUSIC_THEME_MAX_BYTES = 128L * 1024L * 1024L

@Composable
fun MusicThemePlayback(enabled: Boolean, track: String) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val trackAsset = MusicThemeTrack.assetName(track)

    DisposableEffect(context, lifecycleOwner, enabled, track) {
        if (!enabled) {
            onDispose { }
        } else {
            val lifecycle = lifecycleOwner.lifecycle
            val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            var disposed = false
            var prepared = false
            var shouldPlay = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            var mediaPlayer: MediaPlayer? = null
            var temporaryAudio: File? = null

            val lifecycleObserver = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> {
                        shouldPlay = true
                        if (prepared) {
                            runCatching { mediaPlayer?.let { if (!it.isPlaying) it.start() } }
                                .onFailure { Log.w("MusicThemePlayback", "Could not resume theme music", it) }
                        }
                    }
                    Lifecycle.Event.ON_STOP -> {
                        shouldPlay = false
                        runCatching { mediaPlayer?.let { if (it.isPlaying) it.pause() } }
                            .onFailure { Log.w("MusicThemePlayback", "Could not pause theme music", it) }
                    }
                    else -> Unit
                }
            }
            lifecycle.addObserver(lifecycleObserver)

            val copyJob = ioScope.launch {
                var copiedFile: File? = null
                try {
                    val outputFile = File.createTempFile("erikraft-theme-", ".mp3", context.cacheDir)
                    copiedFile = outputFile
                    context.assets.open(trackAsset).use { input ->
                        FileOutputStream(outputFile).use { output ->
                            val buffer = ByteArray(8192)
                            var totalBytes = 0L
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                totalBytes += read
                                if (totalBytes > MUSIC_THEME_MAX_BYTES) throw IOException("Theme music exceeds 128 MB.")
                                output.write(buffer, 0, read)
                            }
                            if (totalBytes == 0L) throw IOException("Theme music file is empty.")
                        }
                    }
                    withContext(Dispatchers.Main) {
                        if (disposed) {
                            outputFile.delete()
                        } else {
                            temporaryAudio = outputFile
                            val player = MediaPlayer()
                            mediaPlayer = player
                            player.isLooping = true
                            player.setVolume(0.35f, 0.35f)
                            player.setOnPreparedListener { preparedPlayer ->
                                prepared = true
                                if (!disposed && shouldPlay) {
                                    runCatching { preparedPlayer.start() }
                                        .onFailure { Log.w("MusicThemePlayback", "Could not start theme music", it) }
                                }
                            }
                            player.setOnErrorListener { _, what, extra ->
                                Log.w("MusicThemePlayback", "MediaPlayer error: $what/$extra")
                                true
                            }
                            player.setDataSource(outputFile.absolutePath)
                            player.prepareAsync()
                        }
                    }
                } catch (cancelled: CancellationException) {
                    copiedFile?.delete()
                    throw cancelled
                } catch (error: Exception) {
                    copiedFile?.delete()
                    withContext(Dispatchers.Main) {
                        if (!disposed) {
                            Log.w("MusicThemePlayback", "Theme music is unavailable", error)
                            Toast.makeText(context, context.getString(R.string.music_theme_missing_asset), Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }

            onDispose {
                disposed = true
                lifecycle.removeObserver(lifecycleObserver)
                copyJob.cancel()
                ioScope.cancel()
                mediaPlayer?.let { player ->
                    player.setOnPreparedListener(null)
                    player.setOnErrorListener(null)
                    runCatching { if (player.isPlaying) player.stop() }
                        .onFailure { Log.w("MusicThemePlayback", "Could not stop theme music player", it) }
                    runCatching { player.release() }
                        .onFailure { Log.w("MusicThemePlayback", "Could not release theme music player", it) }
                }
                mediaPlayer = null
                temporaryAudio?.delete()
            }
        }
    }
}
