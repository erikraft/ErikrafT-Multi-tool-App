package com.erikraft.tool.tiles

import android.content.Context
import android.content.pm.PackageManager
import com.erikraft.tool.RootUtils
import com.erikraft.tool.ShizukuHelper
import com.erikraft.tool.chat.AccessibilityInspectorService
import org.json.JSONObject
import rikka.shizuku.Shizuku

/**
 * Shared implementation behind the Quick Settings tiles.
 *
 * Android does not let a normal app stop another app. The engine therefore uses, in order:
 *
 *  1. **Shizuku** (shell UID, user-approved) — `am force-stop`, `am kill-all`, `input keyevent`;
 *  2. **root** (`su -c ...`) — same commands;
 *  3. **accessibility** — only for the HOME action, which is enough to minimize.
 *
 * When none of those exist the tile says so instead of pretending the action worked.
 */
object AppControlEngine {

    private val SHIZUKU_READY: Boolean
        get() = runCatching {
            Shizuku.pingBinder() &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)

    data class ActionOutcome(val ok: Boolean, val message: String)

    private data class CommandResult(
        val ok: Boolean,
        val backend: String,
        val output: String,
        val error: String,
    )

    val hasPrivilegedBackend: Boolean
        get() = SHIZUKU_READY || runCatching { RootUtils.isRooted() }.getOrDefault(false)

    fun backendLabel(): String = when {
        SHIZUKU_READY -> "Shizuku"
        runCatching { RootUtils.isRooted() }.getOrDefault(false) -> "root"
        isAccessibilityReady() -> "acessibilidade"
        else -> "nenhum"
    }

    fun isAccessibilityReady(): Boolean = AccessibilityInspectorService.isConnected()

    /** Runs a shell command through Shizuku first, then root. Never on the main thread. */
    private fun runShell(command: String): CommandResult {
        if (SHIZUKU_READY) {
            val raw = ShizukuHelper.runShellCommandWithOutput(command)
            val json = runCatching { JSONObject(raw) }.getOrNull()
            if (json != null) {
                val code = json.optInt("code", -1)
                return CommandResult(
                    ok = code == 0,
                    backend = "Shizuku",
                    output = json.optString("out"),
                    error = json.optString("err").ifBlank { if (code == 0) "" else "código $code" },
                )
            }
        }
        if (runCatching { RootUtils.isRooted() }.getOrDefault(false)) {
            val (code, output) = RootUtils.executeRootCommand(command)
            return CommandResult(
                ok = code == 0,
                backend = "root",
                output = output,
                error = if (code == 0) "" else output.ifBlank { "código $code" },
            )
        }
        return CommandResult(false, "nenhum", "", "Ative Shizuku ou root para esta ação.")
    }

    fun minimize(): ActionOutcome {
        if (AccessibilityInspectorService.performHome()) {
            return ActionOutcome(true, "Tela inicial aberta (acessibilidade).")
        }
        val result = runShell("input keyevent KEYCODE_HOME")
        return if (result.ok) {
            ActionOutcome(true, "Tela inicial aberta (${result.backend}).")
        } else {
            ActionOutcome(false, result.error.ifBlank { "Sem acesso para minimizar." })
        }
    }

    fun closeForeground(context: Context): ActionOutcome {
        if (!hasPrivilegedBackend) {
            return ActionOutcome(false, "Ative Shizuku ou root para fechar outro app.")
        }
        val pkg = foregroundPackage()
            ?: return ActionOutcome(false, "Não foi possível identificar o app em primeiro plano.")
        if (pkg == context.packageName) {
            return ActionOutcome(false, "O ErikrafT está em primeiro plano; abra outro app.")
        }
        if (isProtectedPackage(pkg)) {
            return ActionOutcome(false, "Nenhum app de terceiros em primeiro plano.")
        }
        val result = runShell("am force-stop ${shellQuote(pkg)}")
        return if (result.ok) {
            ActionOutcome(true, "App encerrado: $pkg (${result.backend}).")
        } else {
            ActionOutcome(false, result.error.ifBlank { "Falha ao encerrar $pkg." })
        }
    }

    fun killBackground(): ActionOutcome {
        if (!hasPrivilegedBackend) {
            return ActionOutcome(false, "Ative Shizuku ou root para encerrar processos.")
        }
        val result = runShell("am kill-all")
        return if (result.ok) {
            ActionOutcome(true, "Processos em segundo plano encerrados (${result.backend}).")
        } else {
            ActionOutcome(false, result.error.ifBlank { "Falha ao encerrar processos." })
        }
    }

    fun killEverything(context: Context): ActionOutcome {
        if (!hasPrivilegedBackend) {
            return ActionOutcome(false, "Ative Shizuku ou root para encerrar apps e processos.")
        }
        val pkg = foregroundPackage()
        val parts = mutableListOf<String>()
        if (pkg != null && pkg != context.packageName && !isProtectedPackage(pkg)) {
            val stop = runShell("am force-stop ${shellQuote(pkg)}")
            if (!stop.ok) return ActionOutcome(false, stop.error.ifBlank { "Falha ao encerrar $pkg." })
            parts += "app $pkg"
        }
        val killAll = runShell("am kill-all")
        if (!killAll.ok) return ActionOutcome(false, killAll.error.ifBlank { "Falha ao encerrar processos." })
        parts += "processos em segundo plano"
        return ActionOutcome(true, "Encerrado: ${parts.joinToString(" + ")}.")
    }

    /** Reads the resumed activity through the privileged shell and extracts its package. */
    fun foregroundPackage(): String? {
        val result = runShell("dumpsys activity activities")
        if (!result.ok) return null
        return parseForegroundPackage(result.output)
    }

    fun parseForegroundPackage(dump: String): String? {
        for (pattern in foregroundPatterns) {
            val pkg = pattern.find(dump)?.groupValues?.getOrNull(1)
            if (!pkg.isNullOrBlank()) return pkg
        }
        return null
    }

    private val foregroundPatterns = listOf(
        Regex("""topResumedActivity=ActivityRecord\{[^}]*?\s([A-Za-z][A-Za-z0-9_.]*)/"""),
        Regex("""mResumedActivity[:=]\s*ActivityRecord\{[^}]*?\s([A-Za-z][A-Za-z0-9_.]*)/"""),
        Regex("""ResumedActivity[:=]\s*ActivityRecord\{[^}]*?\s([A-Za-z][A-Za-z0-9_.]*)/"""),
        Regex("""mFocusedApp=ActivityRecord\{[^}]*?\s([A-Za-z][A-Za-z0-9_.]*)/"""),
    )

    private val protectedPackages = setOf(
        "com.android.systemui",
        "com.android.launcher3",
        "com.google.android.apps.nexuslauncher",
        "com.sec.android.app.launcher",
        "com.miui.home",
        "com.oppo.launcher",
        "com.vivo.launcher",
        "com.huawei.android.launcher",
        "com.android.launcher",
    )

    fun isProtectedPackage(pkg: String): Boolean =
        pkg in protectedPackages ||
            pkg.contains("launcher", ignoreCase = true) ||
            pkg.contains("systemui", ignoreCase = true)

    private fun shellQuote(value: String): String =
        "'" + value.replace("'", "'\\''") + "'"
}
