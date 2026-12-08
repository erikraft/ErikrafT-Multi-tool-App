package com.erikraft.tool.tiles

import com.erikraft.tool.R

/** "Minimizar" tile: goes to the launcher without touching the app process. */
class MinimizeAppTileService : AppControlTileService() {
    override fun tileLabel(): String = getString(R.string.tile_minimize_label)

    override fun executeBlocking(): AppControlEngine.ActionOutcome {
        if (!AppControlEngine.isAccessibilityReady() && !AppControlEngine.hasPrivilegedBackend) {
            return AppControlEngine.ActionOutcome(true, getString(R.string.tile_minimize_done))
        }
        return AppControlEngine.minimize()
    }

    override fun onSuccess() = minimizeToHome()
}

/** "Fechar app" tile: force-stops the resumed package, then shows the launcher. */
class CloseAppTileService : AppControlTileService() {
    override fun tileLabel(): String = getString(R.string.tile_close_label)

    override fun executeBlocking(): AppControlEngine.ActionOutcome =
        AppControlEngine.closeForeground(applicationContext)

    override fun onSuccess() = minimizeToHome()
}

/** "Matar processos" tile: `am kill-all` (background processes only). */
class KillProcessesTileService : AppControlTileService() {
    override fun tileLabel(): String = getString(R.string.tile_kill_label)

    override fun executeBlocking(): AppControlEngine.ActionOutcome =
        AppControlEngine.killBackground()
}

/** "Encerrar tudo" tile: force-stops the resumed app and then kills background processes. */
class KillEverythingTileService : AppControlTileService() {
    override fun tileLabel(): String = getString(R.string.tile_kill_all_label)

    override fun executeBlocking(): AppControlEngine.ActionOutcome =
        AppControlEngine.killEverything(applicationContext)

    override fun onSuccess() = minimizeToHome()
}
