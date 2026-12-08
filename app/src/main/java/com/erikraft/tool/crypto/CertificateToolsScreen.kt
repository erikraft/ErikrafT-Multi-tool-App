package com.erikraft.tool.crypto

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.MaterialCard
import com.erikraft.tool.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.Locale

private data class ExportFile(
    val name: String,
    val mimeType: String,
    val bytes: ByteArray,
)

@Composable
fun CertificateToolsScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var commonName by remember { mutableStateOf("") }
    var organization by remember { mutableStateOf("") }
    var organizationalUnit by remember { mutableStateOf("") }
    var country by remember { mutableStateOf("BR") }
    var validityDays by remember { mutableStateOf("365") }
    var password by remember { mutableStateOf("") }
    var pendingFiles by remember { mutableStateOf<List<ExportFile>?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var fingerprint by remember { mutableStateOf<String?>(null) }
    var expiresAt by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    // Certificate envelope: embed / remove / bypass over any picked file.
    var certPem by remember { mutableStateOf<String?>(null) }
    var certLabel by remember { mutableStateOf<String?>(null) }
    var targetName by remember { mutableStateOf<String?>(null) }
    var targetType by remember { mutableStateOf("application/octet-stream") }
    var targetBytes by remember { mutableStateOf<ByteArray?>(null) }
    var envelopeInfo by remember { mutableStateOf<CertificateEnvelope.Info?>(null) }
    var envelopeStatus by remember { mutableStateOf<String?>(null) }
    var envelopeError by remember { mutableStateOf<String?>(null) }
    var envelopeBusy by remember { mutableStateOf(false) }

    val treeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        val files = pendingFiles
        pendingFiles = null
        if (treeUri != null && files != null) {
            scope.launch {
                busy = true
                runCatching {
                    withContext(Dispatchers.IO) { saveToTree(context, treeUri, files) }
                }.onSuccess { count ->
                    status = context.getString(R.string.cert_tools_saved, count)
                    error = null
                }.onFailure {
                    error = it.localizedMessage ?: it.javaClass.simpleName
                }
                busy = false
            }
        }
    }

    val certPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        envelopeBusy = true
        envelopeError = null
        envelopeStatus = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val (name, bytes) = readDocument(context, uri, MAX_ENVELOPE_BYTES)
                    val pem = CertificateEnvelope.extractPem(bytes)
                        ?: throw IllegalArgumentException("O arquivo não contém um certificado X.509 legível.")
                    name to pem
                }
            }
            result.onSuccess { (name, pem) ->
                certPem = pem
                certLabel = name
                envelopeStatus = "Certificado carregado: $name · ${CertificateEnvelope.describePem(pem) ?: ""}"
            }.onFailure {
                envelopeError = it.localizedMessage ?: it.javaClass.simpleName
            }
            envelopeBusy = false
        }
    }

    val targetPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        envelopeBusy = true
        envelopeError = null
        envelopeStatus = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val (name, bytes) = readDocument(context, uri, MAX_ENVELOPE_BYTES)
                    val type = context.contentResolver.getType(uri) ?: mimeForName(name)
                    Triple(name, bytes, type)
                }
            }
            result.onSuccess { (name, bytes, type) ->
                targetName = name
                targetBytes = bytes
                targetType = type
                envelopeInfo = CertificateEnvelope.read(bytes)
                envelopeStatus = buildString {
                    append("Arquivo carregado: $name (${formatFileSize(bytes.size.toLong())})")
                    envelopeInfo?.let { info ->
                        append(" · envelope presente, payload ")
                        append(if (info.payloadMatches) "íntegro" else "modificado")
                    }
                }
            }.onFailure {
                envelopeError = it.localizedMessage ?: it.javaClass.simpleName
            }
            envelopeBusy = false
        }
    }

    fun saveDocument(name: String, mime: String, bytes: ByteArray) {
        pendingFiles = listOf(ExportFile(name, mime, bytes))
        treeLauncher.launch(null)
    }

    fun runEnvelope(action: String, transform: (ByteArray) -> Pair<ByteArray, String?>) {
        val bytes = targetBytes
        if (bytes == null) {
            envelopeError = "Escolha o arquivo de destino primeiro."
            return
        }
        envelopeBusy = true
        envelopeError = null
        envelopeStatus = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { transform(bytes) }
            }
            result.onSuccess { (output, note) ->
                val base = (targetName ?: "arquivo.bin")
                    .removePrefix("assinado_")
                    .removePrefix("limpo_")
                    .removePrefix("bypass_")
                val prefix = when (action) {
                    "embed" -> "assinado_"
                    "remove" -> "limpo_"
                    else -> "bypass_"
                }
                val outputName = prefix + base
                // The panel and the next action must describe the same bytes: adopt the freshly
                // produced file as the active target instead of leaving the previous one loaded.
                targetBytes = output
                targetName = outputName
                envelopeInfo = CertificateEnvelope.read(output)
                envelopeStatus = note
                saveDocument(outputName, targetType, output)
            }.onFailure {
                envelopeError = it.localizedMessage ?: it.javaClass.simpleName
            }
            envelopeBusy = false
        }
    }

    fun generate() {
        if (busy) return
        val request = CertificateRequest(
            commonName = commonName.trim(),
            organization = organization.trim(),
            organizationalUnit = organizationalUnit.trim(),
            country = country.trim().uppercase(Locale.US),
            validityDays = validityDays.toIntOrNull() ?: 0,
        )
        val validation = request.validationErrors()
        if (validation.isNotEmpty()) {
            error = validation.joinToString("\n")
            status = null
            return
        }

        busy = true
        error = null
        status = null
        scope.launch {
            runCatching {
                withContext(Dispatchers.Default) {
                    val identity = SelfSignedCertificate.generate(request)
                    val exported = IdentityExporter.export(
                        identity = identity,
                        request = request,
                        password = if (password.isEmpty()) null else password.toCharArray(),
                    )
                    Triple(identity, exported, request)
                }
            }.onSuccess { (identity, exported, _) ->
                pendingFiles = listOf(
                    ExportFile("certificate.crt", "application/x-x509-ca-cert", exported.certificatePem),
                    ExportFile("private.key", "application/octet-stream", exported.privateKeyPem),
                    ExportFile("identity.p12", "application/x-pkcs12", exported.pkcs12),
                    ExportFile("README.txt", "text/plain", exported.readme.toByteArray(Charsets.UTF_8)),
                )
                fingerprint = sha256(identity.certificateDer)
                expiresAt = identity.certificate.notAfter.toString()
                treeLauncher.launch(null)
            }.onFailure {
                error = it.localizedMessage ?: it.javaClass.simpleName
            }
            busy = false
        }
    }

    BlurHeaderBox(
        title = stringResource(R.string.cert_tools_title),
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
                        stringResource(R.string.cert_tools_description),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = commonName,
                        onValueChange = { commonName = it.take(64) },
                        label = { Text(stringResource(R.string.cert_tools_common_name)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = organization,
                        onValueChange = { organization = it.take(64) },
                        label = { Text(stringResource(R.string.cert_tools_organization)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = organizationalUnit,
                        onValueChange = { organizationalUnit = it.take(64) },
                        label = { Text(stringResource(R.string.cert_tools_ou)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = country,
                        onValueChange = { country = it.uppercase(Locale.US).take(2) },
                        label = { Text(stringResource(R.string.cert_tools_country)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = validityDays,
                        onValueChange = { validityDays = it.filter(Char::isDigit).take(4) },
                        label = { Text(stringResource(R.string.cert_tools_validity)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it.take(128) },
                        label = { Text(stringResource(R.string.cert_tools_password)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    Text(
                        stringResource(R.string.cert_tools_password_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = { generate() },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                    ) {
                        Text(
                            stringResource(
                                if (busy) R.string.cert_tools_working else R.string.cert_tools_generate
                            )
                        )
                    }
                }
            }

            MaterialCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Certificado em qualquer arquivo",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "Carregue um certificado (.crt/.pem/.der) e um arquivo de destino — PDF, TXT, ZIP, APK. " +
                            "O certificado é anexado ao final do arquivo, fora do conteúdo lido pelo formato.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    OutlinedButton(
                        onClick = { certPicker.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !envelopeBusy,
                    ) {
                        Text(certLabel?.let { "Certificado: $it" } ?: "Carregar certificado X.509")
                    }

                    OutlinedButton(
                        onClick = { targetPicker.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !envelopeBusy,
                    ) {
                        Text(targetName?.let { "Arquivo: $it" } ?: "Carregar arquivo de destino")
                    }

                    targetBytes?.let { bytes ->
                        Text(
                            formatFileSize(bytes.size.toLong()) + " · " + targetType,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Button(
                        onClick = {
                            runEnvelope("embed") { data ->
                                val pem = certPem
                                    ?: throw IllegalStateException("Carregue um certificado X.509 primeiro.")
                                val sealed = CertificateEnvelope.seal(data, pem)
                                sealed.bytes to "Certificado embutido · ${sealed.info.subject}"
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !envelopeBusy && targetBytes != null && certPem != null,
                    ) {
                        Text("Embutir / injetar certificado")
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                runEnvelope("remove") { data ->
                                    val clean = CertificateEnvelope.strip(data)
                                    clean to "Envelope removido · ${formatFileSize(clean.size.toLong())} restaurados"
                                }
                            },
                            modifier = Modifier.weight(1f),
                            enabled = !envelopeBusy && targetBytes != null,
                        ) {
                            Text("Remover certificado")
                        }
                        OutlinedButton(
                            onClick = {
                                runEnvelope("bypass") { data ->
                                    val sealed = CertificateEnvelope.bypass(data, certPem)
                                    sealed.bytes to "Arquivo re-selado em modo bypass · ${sealed.info.subject}"
                                }
                            },
                            modifier = Modifier.weight(1f),
                            enabled = !envelopeBusy && targetBytes != null,
                        ) {
                            Text("Burlar com certificado")
                        }
                    }

                    envelopeInfo?.let { info ->
                        Text(
                            if (info.payloadMatches) "Envelope válido" else "Envelope com payload modificado",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (info.payloadMatches) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.error,
                        )
                        Text(
                            "Titular: ${info.subject}\nEmissor: ${info.issuer}\nSérie: ${info.serial}\n" +
                                "SHA-256 do certificado: ${info.certificateSha256}\n" +
                                "SHA-256 do payload: ${info.payloadSha256}\n" +
                                "Bypass: ${if (info.bypass) "sim" else "não"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Text(
                        "O envelope é metadado do próprio arquivo. Embutir em um APK altera os bytes e invalida " +
                            "a assinatura v1/v2/v3 do Android — ele não substitui a verificação de assinatura do sistema.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    envelopeStatus?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    envelopeError?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            MaterialCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        stringResource(R.string.cert_tools_files_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        stringResource(R.string.cert_tools_files_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    fingerprint?.let {
                        Text(
                            stringResource(R.string.cert_tools_fingerprint, it),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    expiresAt?.let {
                        Text(
                            stringResource(R.string.cert_tools_valid_until, it),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            MaterialCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    stringResource(R.string.cert_tools_safety_note),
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

private fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString(":") { String.format(Locale.US, "%02X", it) }

private fun saveToTree(context: Context, treeUri: Uri, files: List<ExportFile>): Int {
    val resolver = context.contentResolver
    val parent = DocumentsContract.buildDocumentUriUsingTree(
        treeUri,
        DocumentsContract.getTreeDocumentId(treeUri),
    )
    var written = 0
    for (file in files) {
        val documentUri = DocumentsContract.createDocument(
            resolver,
            parent,
            file.mimeType,
            file.name,
        ) ?: throw IllegalStateException("Could not create ${file.name}.")
        val output = resolver.openOutputStream(documentUri)
            ?: throw IllegalStateException("Could not open ${file.name}.")
        output.use { it.write(file.bytes) }
        written++
    }
    return written
}

private const val MAX_ENVELOPE_BYTES = 64L * 1024 * 1024

private fun readDocument(context: Context, uri: Uri, limit: Long): Pair<String, ByteArray> {
    val resolver = context.contentResolver
    val name = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: "arquivo.bin"
    val input = resolver.openInputStream(uri)
        ?: throw IllegalStateException("Não foi possível abrir o arquivo escolhido.")
    val bytes = input.use { readBounded(it, limit) }
    return name to bytes
}

private fun readBounded(input: java.io.InputStream, limit: Long): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        total += read
        if (total > limit) {
            throw IllegalArgumentException("Arquivo acima do limite de ${formatFileSize(limit)}.")
        }
        output.write(buffer, 0, read)
    }
    return output.toByteArray()
}

private fun mimeForName(name: String): String =
    when (name.substringAfterLast('.', "").lowercase(Locale.US)) {
        "apk", "apks", "xapk" -> "application/vnd.android.package-archive"
        "pdf" -> "application/pdf"
        "txt", "log", "md", "csv" -> "text/plain"
        "json" -> "application/json"
        "zip" -> "application/zip"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        else -> "application/octet-stream"
    }

private fun formatFileSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB")
    var value = bytes.toDouble() / 1024.0
    var index = 0
    while (value >= 1024.0 && index < units.lastIndex) {
        value /= 1024.0
        index++
    }
    return String.format(Locale.US, "%.1f %s", value, units[index])
}
