package com.erikraft.tool.documents

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.MaterialCard
import com.erikraft.tool.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

private const val MAX_INSPECT_BYTES = 8 * 1024 * 1024
private const val MAX_SCRIPT_CHARS = 100_000

@Composable
fun PdfToolsScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var title by remember { mutableStateOf("Payload source") }
    var payloadType by remember { mutableStateOf(R.string.pdf_tools_type_script) }
    val payloadTypes = listOf(
        R.string.pdf_tools_type_script,
        R.string.pdf_tools_type_automation,
        R.string.pdf_tools_type_sqli_xss,
        R.string.pdf_tools_type_malware_simulation,
    )
    var author by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var language by remember { mutableStateOf("Python") }
    var pendingScript by remember { mutableStateOf<String?>(null) }
    var pendingPdf by remember { mutableStateOf<ByteArray?>(null) }
    var report by remember { mutableStateOf<PdfInspection?>(null) }
    var inspectedName by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val createLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val bytes = pendingPdf
        pendingPdf = null
        if (uri != null && bytes != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) { writeBytes(context, uri, bytes) }
                }.onSuccess {
                    status = context.getString(R.string.pdf_tools_saved)
                    error = null
                }.onFailure {
                    error = it.localizedMessage ?: it.javaClass.simpleName
                }
            }
        }
    }

    val scriptSaveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val source = pendingScript
        pendingScript = null
        if (uri != null && source != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        writeBytes(context, uri, source.toByteArray(Charsets.UTF_8))
                    }
                }.onSuccess {
                    status = context.getString(R.string.script_studio_saved)
                    error = null
                }.onFailure {
                    error = it.localizedMessage ?: it.javaClass.simpleName
                }
            }
        }
    }

    val scriptOpenLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        val bytes = readBounded(context, uri, MAX_SCRIPT_CHARS + 1)
                        require(bytes.size <= MAX_SCRIPT_CHARS) {
                            context.getString(R.string.script_studio_too_large)
                        }
                        bytes.toString(Charsets.UTF_8)
                    }
                }.onSuccess {
                    body = it
                    status = context.getString(R.string.script_studio_loaded)
                    error = null
                }.onFailure {
                    error = it.localizedMessage ?: it.javaClass.simpleName
                }
                busy = false
            }
        }
    }

    val openLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        readBounded(context, uri, MAX_INSPECT_BYTES) to displayName(context, uri)
                    }
                }.onSuccess { (bytes, name) ->
                    report = PdfRiskInspector.inspect(bytes)
                    inspectedName = name
                    error = null
                }.onFailure {
                    error = it.localizedMessage ?: it.javaClass.simpleName
                }
                busy = false
            }
        }
    }

    BlurHeaderBox(
        title = stringResource(R.string.pdf_tools_title),
        onBack = { navController.popBackStack() },
    ) { headerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = headerPadding + 12.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MaterialCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        stringResource(R.string.pdf_tools_create_section),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it.take(120) },
                        label = { Text(stringResource(R.string.pdf_tools_document_title)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = author,
                        onValueChange = { author = it.take(80) },
                        label = { Text(stringResource(R.string.pdf_tools_author)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Text(
                        stringResource(R.string.pdf_tools_payload_type),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        payloadTypes.forEach { type ->
                            FilterChip(
                                selected = payloadType == type,
                                onClick = { payloadType = type },
                                label = { Text(stringResource(type)) },
                            )
                        }
                    }
                    Text(
                        stringResource(R.string.script_studio_language),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Python", "Shell", "JavaScript").forEach { option ->
                            FilterChip(
                                selected = language == option,
                                onClick = { language = option },
                                label = { Text(option) },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Kotlin", "Texto").forEach { option ->
                            FilterChip(
                                selected = language == option,
                                onClick = { language = option },
                                label = { Text(option) },
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { scriptOpenLauncher.launch(arrayOf("text/*", "application/octet-stream")) },
                            enabled = !busy,
                        ) { Text(stringResource(R.string.script_studio_open)) }
                        Button(
                            onClick = {
                                pendingScript = body
                                scriptSaveLauncher.launch(scriptFileName(title, language))
                            },
                            enabled = body.isNotBlank() && !busy,
                        ) { Text(stringResource(R.string.script_studio_save)) }
                    }
                    OutlinedTextField(
                        value = body,
                        onValueChange = { body = it.take(MAX_SCRIPT_CHARS) },
                        label = { Text(stringResource(R.string.pdf_tools_body)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 240.dp),
                        minLines = 12,
                        maxLines = 28,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        supportingText = {
                            Text(stringResource(R.string.script_studio_character_limit, body.length))
                        },
                    )
                    MaterialCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                stringResource(R.string.pdf_tools_preview),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                body.ifBlank { stringResource(R.string.pdf_tools_preview_empty) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.medium)
                                    .padding(12.dp),
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 12,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Button(
                        onClick = {
                            runCatching {
                                SimplePdfWriter.createPayloadReport(title, body, author, context.getString(payloadType) + " · " + language)
                            }.onSuccess { bytes ->
                                pendingPdf = bytes
                                createLauncher.launch(fileName(title))
                                error = null
                            }.onFailure { failure ->
                                error = failure.localizedMessage ?: failure.javaClass.simpleName
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy && body.isNotBlank(),
                    ) {
                        Text(stringResource(R.string.pdf_tools_generate))
                    }
                }
            }

            MaterialCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        stringResource(R.string.pdf_tools_inspect_section),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        stringResource(R.string.pdf_tools_inspect_help),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = { openLauncher.launch(arrayOf("application/pdf")) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                    ) {
                        Text(stringResource(R.string.pdf_tools_choose_pdf))
                    }

                    val current = report
                    if (current != null) {
                        if (inspectedName != null) {
                            Text(
                                inspectedName.orEmpty(),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        if (!current.looksLikePdf) {
                            Text(
                                stringResource(R.string.pdf_tools_not_pdf),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Text(
                            stringResource(verdictText(current.verdict)),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = verdictColor(current.verdict),
                        )
                        if (current.findings.isEmpty()) {
                            Text(
                                stringResource(R.string.pdf_tools_no_report),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            RiskGroup(PdfRisk.HIGH, current, R.string.pdf_tools_high_header)
                            RiskGroup(PdfRisk.MEDIUM, current, R.string.pdf_tools_medium_header)
                            RiskGroup(PdfRisk.BENIGN, current, R.string.pdf_tools_benign_header)
                        }
                    }
                }
            }

            MaterialCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    stringResource(R.string.pdf_tools_safety_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            status?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }
            error?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun RiskGroup(risk: PdfRisk, inspection: PdfInspection, headerRes: Int) {
    val findings = inspection.findingsFor(risk)
    if (findings.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(headerRes),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = verdictColor(risk),
        )
        findings.forEach { finding ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(finding.token, style = MaterialTheme.typography.bodyMedium)
                Text(
                    stringResource(R.string.pdf_tools_finding_count, finding.count),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun verdictText(risk: PdfRisk?): Int = when (risk) {
    PdfRisk.HIGH -> R.string.pdf_tools_verdict_high
    PdfRisk.MEDIUM -> R.string.pdf_tools_verdict_medium
    PdfRisk.BENIGN -> R.string.pdf_tools_verdict_benign
    null -> R.string.pdf_tools_no_report
}

@Composable
private fun verdictColor(risk: PdfRisk?): androidx.compose.ui.graphics.Color = when (risk) {
    PdfRisk.HIGH -> MaterialTheme.colorScheme.error
    PdfRisk.MEDIUM -> MaterialTheme.colorScheme.tertiary
    PdfRisk.BENIGN -> MaterialTheme.colorScheme.primary
    null -> MaterialTheme.colorScheme.onSurfaceVariant
}


private fun scriptFileName(title: String, language: String): String {
    val extension = when (language) {
        "Python" -> "py"
        "Shell" -> "sh"
        "JavaScript" -> "js"
        "Kotlin" -> "kt"
        else -> "txt"
    }
    val base = title.trim()
        .ifBlank { "script" }
        .replace(Regex("[^A-Za-z0-9._-]"), "_")
        .trim('_')
        .take(48)
        .ifBlank { "script" }
    return "$base.$extension"
}

private fun fileName(title: String): String {
    val base = title.trim()
        .ifBlank { "erikraft-payload-report" }
        .replace(Regex("[^A-Za-z0-9._-]"), "_")
        .trim('_')
        .take(48)
        .ifBlank { "document" }
    return "$base.pdf"
}

private fun readBounded(context: Context, uri: Uri, limit: Int): ByteArray {
    val input = context.contentResolver.openInputStream(uri)
        ?: throw IllegalStateException("Unable to open the selected file.")
    input.use { stream ->
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (total < limit) {
            val read = stream.read(buffer)
            if (read <= 0) break
            val take = minOf(read, limit - total)
            out.write(buffer, 0, take)
            total += take
        }
        return out.toByteArray()
    }
}

private fun writeBytes(context: Context, uri: Uri, bytes: ByteArray) {
    val output = context.contentResolver.openOutputStream(uri)
        ?: throw IllegalStateException("Unable to open the destination file.")
    output.use { it.write(bytes) }
}

private fun displayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
}.getOrNull() ?: uri.lastPathSegment
