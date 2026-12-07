@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.erikraft.tool

import android.app.Activity
import android.net.Uri
import android.os.Process
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BackupRestoreScreen(
    initialBackupUri: String?,
    onInitialBackupHandled: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedImportUri by remember { mutableStateOf<Uri?>(null) }
    var showImportConfirmation by remember { mutableStateOf(false) }
    var isExporting by remember { mutableStateOf(false) }
    val restoreState by ErikrafTBackupArchive.restoreProcessState.collectAsState()
    val isWorking = isExporting || restoreState.isRunning || restoreState.restartRequired
    val restartRequired = restoreState.restartRequired
    BackHandler(enabled = isWorking || restartRequired) { }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ErikrafTBackupArchive.MIME_TYPE)
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isExporting = true
                statusMessage = null
                runCatching {
                    withContext(Dispatchers.IO) {
                        ErikrafTBackupArchive.createBackup(context, uri)
                    }
                }.onSuccess { summary ->
                    statusMessage = context.getString(
                        R.string.backup_restore_export_success,
                        summary.fileCount,
                        summary.pluginCount
                    )
                }.onFailure { error ->
                    statusMessage = context.getString(
                        R.string.backup_restore_error,
                        error.localizedMessage ?: error.javaClass.simpleName
                    )
                }
                isExporting = false
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            selectedImportUri = uri
            showImportConfirmation = true
        }
    }

    LaunchedEffect(initialBackupUri) {
        val rawUri = initialBackupUri ?: return@LaunchedEffect
        selectedImportUri = Uri.parse(rawUri)
        showImportConfirmation = true
        onInitialBackupHandled()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(horizontal = 18.dp, vertical = 12.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, enabled = !isWorking && !restartRequired) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
            }
            Text(
                text = stringResource(R.string.backup_restore_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        }

        Text(
            text = stringResource(R.string.backup_restore_summary),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Backup,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.backup_restore_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Button(
                    onClick = {
                        val timestamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                        exportLauncher.launch("ErikrafT-" + timestamp + ErikrafTBackupArchive.FILE_EXTENSION)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isWorking && !restartRequired
                ) {
                    Icon(Icons.Default.Backup, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.backup_restore_export))
                }

                OutlinedButton(
                    onClick = {
                        importLauncher.launch(
                            arrayOf(
                                ErikrafTBackupArchive.MIME_TYPE,
                                "application/octet-stream",
                                "*/*"
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isWorking && !restartRequired
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.backup_restore_import))
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Text(
                text = stringResource(R.string.backup_restore_safety),
                modifier = Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (isWorking) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator()
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.backup_restore_working))
            }
        }

        if (restartRequired && statusMessage == null) {
            Text(
                text = stringResource(
                    R.string.backup_restore_import_success,
                    restoreState.restoredFileCount
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        statusMessage?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        if (restartRequired) {
            Button(
                onClick = {
                    (context as? Activity)?.finishAffinity()
                    Process.killProcess(Process.myPid())
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.backup_restore_close_app))
            }
        }

        Spacer(Modifier.height(8.dp))
    }

    if (showImportConfirmation) {
        AlertDialog(
            onDismissRequest = {
                if (!isWorking && !restartRequired) {
                    showImportConfirmation = false
                    selectedImportUri = null
                }
            },
            title = { Text(stringResource(R.string.backup_restore_confirm_title)) },
            text = { Text(stringResource(R.string.backup_restore_confirm_message)) },
            confirmButton = {
                TextButton(
                    enabled = !isWorking && !restartRequired && selectedImportUri != null,
                    onClick = {
                        val uri = selectedImportUri
                        showImportConfirmation = false
                        if (uri != null) {
                            scope.launch {
                                statusMessage = null
                                runCatching {
                                    withContext(Dispatchers.IO) {
                                        ErikrafTBackupArchive.restoreBackup(context, uri)
                                    }
                                }.onSuccess { summary ->
                                    statusMessage = context.getString(
                                        R.string.backup_restore_import_success,
                                        summary.fileCount
                                    )
                                }.onFailure { error ->
                                    statusMessage = context.getString(
                                        R.string.backup_restore_error,
                                        error.localizedMessage ?: error.javaClass.simpleName
                                    )
                                }
                                selectedImportUri = null
                            }
                        }
                    }
                ) {
                    Text(stringResource(R.string.backup_restore_confirm_import))
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isWorking && !restartRequired,
                    onClick = {
                        showImportConfirmation = false
                        selectedImportUri = null
                    }
                ) {
                    Text(stringResource(R.string.backup_restore_cancel))
                }
            }
        )
    }
}
