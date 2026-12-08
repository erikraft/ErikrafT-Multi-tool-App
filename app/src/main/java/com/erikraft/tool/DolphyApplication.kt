package com.erikraft.tool

import android.app.Application
import android.content.Context
import com.erikraft.tool.plugin.PluginManager
import com.erikraft.tool.plugin.PluginDownloadPolicy

internal const val APP_STYLE_MODE_COMPACT = 1
private const val APP_STYLE_MODE_PREVIOUS_DEFAULT = 0

internal fun resolveMissingAppStyleMode(hasExistingAppData: Boolean): Int {
    return if (hasExistingAppData) APP_STYLE_MODE_PREVIOUS_DEFAULT else APP_STYLE_MODE_COMPACT
}

class DolphyApplication : Application() {

    override fun attachBaseContext(base: Context) {
        // Restore before AppLocale (and any later app component) reads SharedPreferences.
        ErikrafTBackupArchive.recoverPendingRestore(base)
        super.attachBaseContext(AppLocale.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        // Load the saved BLE spam interval / auto-tuning preference before any advertiser starts.
        Helper.loadDelay(this)
        migrateAppStyleMode()
        PluginDownloadPolicy.initialize(this)
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            val log = buildString {
                append("Thread: ")
                append(thread.name)
                append('\n')
                append("Time: ")
                append(java.time.Instant.now().toString())
                append('\n')
                append(android.util.Log.getStackTraceString(throwable))
            }
            runCatching { java.io.File(filesDir, "crash_stack.txt").writeText(log) }
            if (PluginManager.autoSafeModeOnCrash.value && PluginManager.hasRunningPlugins()) {
                PluginManager.activateSafeModeFromCrash(this, log)
            }
            previousHandler?.uncaughtException(thread, throwable)
        }
        try {
            PluginManager.initialize(this)
        } catch (t: Throwable) {
            android.util.Log.e("DolphyApplication", "Plugin init failed", t)
        }
    }
    private fun migrateAppStyleMode() {
        val preferences = getSharedPreferences("DolphyPrefs", Context.MODE_PRIVATE)
        if (preferences.contains("app_style_mode")) return

        // Existing installs have persisted app state from earlier versions; an empty
        // data area identifies a fresh install, which now defaults to Compact.
        val hasExistingAppData = preferences.all.isNotEmpty() ||
            filesDir.listFiles()?.isNotEmpty() == true ||
            databaseList().isNotEmpty()
        preferences.edit()
            .putInt("app_style_mode", resolveMissingAppStyleMode(hasExistingAppData))
            .apply()
    }

}

