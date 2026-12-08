package com.erikraft.tool.vulnerabilities

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.erikraft.tool.R

/**
 * Best-effort Quick Share / Nearby Share forced-send probe.
 *
 * There is no public API to force a Quick Share transfer, so this manager deliberately:
 *  1. exposes the real payload (text and/or a file) through FileProvider,
 *  2. probes the known Nearby Share / Samsung Quick Share packages, and
 *  3. falls back to the system share sheet.
 *
 * APKs keep their `application/vnd.android.package-archive` MIME type so the receiving target
 * is offered the installer instead of a generic octet stream. Every resolved target and every
 * failure is reported to the live log.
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
        payload: SharePayload,
        log: (String) -> Unit,
    ): Boolean {
        val context = activity.applicationContext
        val file = payload.file
        val uri: Uri? = file?.let {
            runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.provider", it)
            }.getOrElse { error ->
                log("Falha ao expor o arquivo via FileProvider: ${error.localizedMessage}")
                return false
            }
        }

        val share = Intent(Intent.ACTION_SEND).apply {
            type = if (file != null) payload.mimeType else "text/plain"
            if (payload.text.isNotBlank()) putExtra(Intent.EXTRA_TEXT, payload.text)
            if (uri != null) {
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri(payload.displayName ?: "Quick Share payload", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            putExtra(
                Intent.EXTRA_SUBJECT,
                payload.displayName ?: context.getString(R.string.vuln_quickshare_subject),
            )
        }

        if (file != null) {
            log("Payload pronto: ${payload.displayName ?: file.name} · ${formatBytes(file.length())} · ${payload.mimeType}.")
        } else {
            log("Payload pronto: ${payload.text.length} caracteres de texto.")
        }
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
