package com.erikraft.tool.vault

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.MaterialCard
import com.erikraft.tool.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Unified Flipper-style capture vault. Reads and writes the real on-device text formats
 * (`.ir`, `.sub`, `.nfc`, `.rfid`, `.ibtn`, Bad USB `.txt`) and can pull a capture from a picked
 * file, an HTTP(S) URL, or the Flipper-IRDB library bundled in the APK assets. Captures can be
 * copied, exported to a document provider, or deleted.
 */
@Composable
fun VaultScreen(navController: NavController) {
    val context = LocalContext.current
    val repository = remember(context) { VaultRepository(context) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var category by remember { mutableStateOf(CaptureCategory.INFRARED) }
    var items by remember { mutableStateOf<List<FlipperCapture>>(emptyList()) }
    var status by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<FlipperCapture?>(null) }
    // Only the identity survives activity recreation; the capture content is re-read on export.
    var pendingExportCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingExportName by rememberSaveable { mutableStateOf<String?>(null) }
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var refreshGeneration by remember { mutableIntStateOf(0) }

    fun refresh(target: CaptureCategory = category) {
        val generation = ++refreshGeneration
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { repository.list(target) }
            // Ignore a result that belongs to a category the user already left.
            if (generation == refreshGeneration && category == target) {
                items = loaded
            }
        }
    }

    LaunchedEffect(category) { refresh(category) }

    val exportLauncher = rememberLauncherForActivityResult(
        // Binary MIME keeps the capture's own extension (.sub, .ir, ...) instead of forcing .txt.
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        val categoryKey = pendingExportCategory
        val fileName = pendingExportName
        pendingExportCategory = null
        pendingExportName = null
        val exportCategory = categoryKey?.let(CaptureCategory::fromKey)
        if (uri == null || exportCategory == null || fileName == null) {
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val output = context.contentResolver.openOutputStream(uri)
                        ?: error("Could not open the destination file.")
                    output.use { stream ->
                        repository.export(exportCategory, fileName, stream).getOrThrow()
                    }
                }
            }
            result
                .onSuccess { status = context.getString(R.string.vault_exported, fileName) }
                .onFailure { status = it.localizedMessage ?: it.javaClass.simpleName }
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            val result = withContext(Dispatchers.IO) { repository.importUri(category, uri) }
            busy = false
            result
                .onSuccess { imported ->
                    category = imported.category
                    status = context.getString(R.string.vault_imported, imported.fileName)
                    refresh(imported.category)
                }
                .onFailure { status = it.localizedMessage ?: it.javaClass.simpleName }
        }
    }

    BlurHeaderBox(
        title = stringResource(R.string.vault_title),
        onBack = { navController.popBackStack() },
        accentColor = MaterialTheme.colorScheme.primary,
    ) { headerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = headerPadding + 12.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                MaterialCard(
                    modifier = Modifier.fillMaxWidth(),
                    accentColor = MaterialTheme.colorScheme.primary,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(stringResource(R.string.vault_desc), style = MaterialTheme.typography.bodyMedium)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CaptureCategory.entries.forEach { entry ->
                                FilterChip(
                                    selected = entry == category,
                                    onClick = { category = entry },
                                    label = { Text(entry.displayName) },
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { filePicker.launch(arrayOf("*/*")) },
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                            ) { Text(stringResource(R.string.vault_import_file)) }
                            Button(
                                onClick = {
                                    scope.launch {
                                        busy = true
                                        val imported = withContext(Dispatchers.IO) {
                                            repository.importBundledIrLibrary()
                                        }
                                        busy = false
                                        category = CaptureCategory.INFRARED
                                        status = context.getString(
                                            R.string.vault_imported_library,
                                            imported,
                                        )
                                        refresh(CaptureCategory.INFRARED)
                                    }
                                },
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                            ) { Text(stringResource(R.string.vault_import_library)) }
                        }
                        OutlinedTextField(
                            value = url,
                            onValueChange = { url = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.vault_url_hint)) },
                            singleLine = true,
                        )
                        Button(
                            onClick = {
                                val target = url.trim()
                                scope.launch {
                                    busy = true
                                    val result = withContext(Dispatchers.IO) {
                                        repository.importUrl(category, target)
                                    }
                                    busy = false
                                    result
                                        .onSuccess { imported ->
                                            category = imported.category
                                            status = context.getString(
                                                R.string.vault_imported,
                                                imported.fileName,
                                            )
                                            url = ""
                                            refresh(imported.category)
                                        }
                                        .onFailure {
                                            status = it.localizedMessage ?: it.javaClass.simpleName
                                        }
                                }
                            },
                            enabled = !busy && url.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.vault_import_url)) }
                        status?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item {
                Text(
                    stringResource(R.string.vault_count, items.size),
                    fontWeight = FontWeight.Bold,
                )
            }

            if (items.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.vault_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(
                    items = items,
                    key = { capture -> capture.category.key + "/" + capture.fileName },
                ) { capture ->
                    MaterialCard(
                        modifier = Modifier.fillMaxWidth(),
                        containerType = "low",
                        onClick = { selected = capture },
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(capture.title, fontWeight = FontWeight.SemiBold)
                            Text(
                                capture.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                capture.fileName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    selected?.let { capture ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(capture.title) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (capture.fields.isEmpty()) {
                        Text(capture.raw.take(4000), style = MaterialTheme.typography.bodySmall)
                    } else {
                        capture.fields.take(40).forEach { field ->
                            Text(
                                "${field.key}: ${field.value}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(capture.raw))
                        selected = null
                    }) { Text(stringResource(R.string.vault_copy)) }
                    TextButton(onClick = {
                        pendingExportCategory = capture.category.key
                        pendingExportName = capture.fileName
                        selected = null
                        exportLauncher.launch(capture.fileName)
                    }) { Text(stringResource(R.string.vault_export)) }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            repository.delete(capture.category, capture.fileName)
                        }
                        selected = null
                        refresh()
                    }
                }) { Text(stringResource(R.string.vault_delete)) }
            },
        )
    }
}
