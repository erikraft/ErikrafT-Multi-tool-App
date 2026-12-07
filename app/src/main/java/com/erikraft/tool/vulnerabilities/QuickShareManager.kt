package com.erikraft.tool.vulnerabilities

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.erikraft.tool.R
import java.io.File

/**
 * Best-effort Quick Share / Nearby Share forced-send probe.
 *
 * There is no public API to force a Quick Share transfer, so this manager deliberately:
 *  1. builds a real shareable payload file (FileProvider),
 *  2. probes the known Nearby Share / Samsung Quick Share packages, and
 *  3. falls back to the system share sheet.
 *
 * Every resolved target and every failure is reported to the live log. The CVE labels in the
 * UI are informational references for the transfer stacks this probe exercises.
 */
object QuickShareManager {

    private val knownTargets = listOf(
        "com.google.android.gms" to "Google Nearby Share",
        "com.samsung.android.app.sharelive" to "Samsung Quick Share",
        "com.samsung.android.app.share" to "Samsung Share",
        "com.google.android.apps.nbu.files" to "Files by Google",
    )

    fun forceSend(
        activity: android.app.Activity,
        payload: String,
        log: (String) -> Unit,
    ): Boolean {
        val context = activity.applicationContext
        // A distinct file per send: the share URI must keep resolving to this send's payload
        // even after later sends, so these files are never overwritten or deleted here.
        val file = runCatching {
            File(
                activity.cacheDir,
                "quickshare-probe-${System.currentTimeMillis()}-${java.util.UUID.randomUUID()}.txt",
            ).apply {
                writeText(payload)
            }
        }.getOrElse { error ->
            log("Falha ao preparar payload: ${error.localizedMessage ?: "erro desconhecido"}")
            return false
        }

        val uri: Uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
        }.getOrElse { error ->
            log("Falha ao expor o arquivo via FileProvider: ${error.localizedMessage}")
            return false
        }

        val share = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, payload)
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.vuln_quickshare_subject))
            clipData = ClipData.newRawUri("Quick Share probe", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        log("Payload pronto (${payload.length} caracteres, ${file.length()} bytes).")
        log("Sondando canais Nearby/Quick Share…")

        knownTargets.forEach { (packageName, label) ->
            val installed = runCatching {
                context.packageManager.getPackageInfo(packageName, 0)
            }.isSuccess
            if (!installed) {
                log("· $label: pacote não encontrado.")
                return@forEach
            }
            val explicit = Intent(share).setPackage(packageName)
            val resolves = runCatching { explicit.resolveActivity(context.packageManager) != null }
                .getOrDefault(false)
            if (!resolves) {
                log("· $label: instalado, sem componente para ACTION_SEND.")
                return@forEach
            }
            val launched = runCatching { activity.startActivity(explicit) }.isSuccess
            if (launched) {
                log("· $label: intent de transferência enviado.")
                return true
            } else {
                log("· $label: intent recusado pelo sistema.")
            }
        }

        val chooser = Intent.createChooser(share, context.getString(R.string.vuln_quickshare_chooser))
        return runCatching {
            activity.startActivity(chooser)
            log("Nenhum canal direto aceitou o payload; share sheet aberto como fallback.")
            true
        }.getOrElse { error ->
            log("Falha ao abrir o share sheet: ${error.localizedMessage ?: "erro desconhecido"}")
            false
        }
    }
}
