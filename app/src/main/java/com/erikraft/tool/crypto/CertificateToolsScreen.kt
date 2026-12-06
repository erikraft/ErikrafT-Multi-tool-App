package com.erikraft.tool.crypto

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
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
