package com.erikraft.tool.tiles

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Base for the Quick Settings tiles. Actions run on a worker thread because they shell out to
 * Shizuku/root; the tile is repainted on the main thread with the real result.
 */
abstract class AppControlTileService : TileService() {

    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)

    protected abstract fun tileLabel(): String

    /**
     * Blocking action; runs on a worker thread. Return [AppControlEngine.ActionOutcome] with the
     * message shown on the tile and in the toast.
     */
    protected abstract fun executeBlocking(): AppControlEngine.ActionOutcome

    /** Called on the main thread after a successful action, e.g. to collapse to home. */
    protected open fun onSuccess() = Unit

    protected open fun readySubtitle(): String = getString(com.erikraft.tool.R.string.tile_ready)

    override fun onStartListening() {
        super.onStartListening()
        publish(readySubtitle(), Tile.STATE_INACTIVE)
    }

    override fun onTileAdded() {
        super.onTileAdded()
        publish(readySubtitle(), Tile.STATE_INACTIVE)
    }

    override fun onClick() {
        if (!running.compareAndSet(false, true)) return
        publish(getString(com.erikraft.tool.R.string.tile_running), Tile.STATE_ACTIVE)
        executor.execute {
            val outcome = runCatching { executeBlocking() }.getOrElse { error ->
                AppControlEngine.ActionOutcome(
                    false,
                    error.localizedMessage ?: error.javaClass.simpleName,
                )
            }
            main.post {
                running.set(false)
                publish(outcome.message, Tile.STATE_INACTIVE)
                Toast.makeText(this, outcome.message, Toast.LENGTH_SHORT).show()
                if (outcome.ok) {
                    runCatching { onSuccess() }
                }
            }
        }
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun publish(subtitle: String, state: Int) {
        val tile = qsTile ?: return
        tile.label = tileLabel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = subtitle.take(48)
        }
        tile.state = state
        runCatching { tile.updateTile() }
    }

    /** Opens the launcher from a tile, which is the sanctioned way to minimize the foreground app. */
    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    protected fun minimizeToHome() {
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching {
            if (Build.VERSION.SDK_INT >= 34) {
                val pending = PendingIntent.getActivity(
                    this,
                    0,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                startActivityAndCollapse(pending)
            } else {
                startActivityAndCollapse(intent)
            }
        }
    }
}
