package com.erikraft.tool.whatsapp

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.MaterialCard
import com.erikraft.tool.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun WhatsAppArchiveScreen(navController: NavController) {
    val context = LocalContext.current
    val messages by WhatsAppArchive.messages.collectAsState()
    val accent = MaterialTheme.colorScheme.primary
    var listenerEnabled by remember { mutableStateOf(isNotificationListenerEnabled(context)) }
    var allFiles by remember { mutableStateOf(hasAllFilesAccess()) }
    var legacyStorage by remember { mutableStateOf(hasLegacyStoragePermission(context)) }
    val watcherRunning by WhatsAppMediaWatcherService.running.collectAsState()
    var refreshTick by remember { mutableIntStateOf(0) }
    val storageReady = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) allFiles else legacyStorage

    WhatsAppArchive.init(context)

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, refreshTick) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                listenerEnabled = isNotificationListenerEnabled(context)
                allFiles = hasAllFilesAccess()
                legacyStorage = hasLegacyStoragePermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    val legacyStoragePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> legacyStorage = granted }

    fun startWatcher() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val intent = Intent(context, WhatsAppMediaWatcherService::class.java)
        ContextCompat.startForegroundService(context, intent)
    }

    BlurHeaderBox(
        title = stringResource(R.string.archive_title),
        onBack = { navController.popBackStack() },
        accentColor = accent,
    ) { headerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = headerPadding + 12.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = accent) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(R.string.archive_intro),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        StatusLine(
                            label = stringResource(R.string.archive_listener_status),
                            value = stringResource(
                                if (listenerEnabled) R.string.archive_status_on else R.string.archive_status_off,
                            ),
                            active = listenerEnabled,
                            accent = accent,
                        )
                        StatusLine(
                            label = stringResource(
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                    R.string.archive_storage_status
                                } else {
                                    R.string.archive_legacy_storage_status
                                },
                            ),
                            value = stringResource(
                                if (storageReady) R.string.archive_status_on else R.string.archive_status_off,
                            ),
                            active = storageReady,
                            accent = accent,
                        )
                        StatusLine(
                            label = stringResource(R.string.archive_watcher_status),
                            value = if (watcherRunning) {
                                stringResource(R.string.archive_status_on)
                            } else {
                                stringResource(R.string.archive_status_off)
                            },
                            active = watcherRunning,
                            accent = accent,
                        )
                        OutlinedButton(
                            onClick = { openNotificationListenerSettings(context) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Default.Notifications, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.archive_grant_listener))
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            OutlinedButton(
                                onClick = { openAllFilesAccessSettings(context) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Default.Folder, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.archive_grant_storage))
                            }
                        } else if (!legacyStorage) {
                            OutlinedButton(
                                onClick = { legacyStoragePermission.launch(Manifest.permission.READ_EXTERNAL_STORAGE) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Default.Folder, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.archive_grant_legacy_storage))
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { startWatcher() },
                                modifier = Modifier.weight(1f),
                                enabled = storageReady && !watcherRunning,
                            ) {
                                Text(stringResource(R.string.archive_start_watcher))
                            }
                            OutlinedButton(
                                onClick = {
                                    context.stopService(Intent(context, WhatsAppMediaWatcherService::class.java))
                                },
                                modifier = Modifier.weight(1f),
                                enabled = watcherRunning,
                            ) {
                                Text(stringResource(R.string.archive_stop_watcher))
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                listenerEnabled = isNotificationListenerEnabled(context)
                                allFiles = hasAllFilesAccess()
                                legacyStorage = hasLegacyStoragePermission(context)
                                refreshTick++
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Default.Refresh, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.archive_refresh))
                        }
                    }
                }
            }

            item {
                MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = accent) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(R.string.whatsapp_media_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            stringResource(R.string.whatsapp_media_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = { navController.navigate("other/whatsapp_media") },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Default.Folder, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.whatsapp_media_open))
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.archive_captured, messages.size),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    if (messages.isNotEmpty()) {
                        OutlinedButton(onClick = { WhatsAppArchive.clear(context) }) {
                            Icon(Icons.Default.Delete, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.archive_clear))
                        }
                    }
                }
            }

            if (messages.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.archive_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(messages, key = { it.id }) { message ->
                    ArchivedMessageCard(message = message, accent = accent)
                }
            }
        }
    }
}

@Composable
private fun StatusLine(label: String, value: String, active: Boolean, accent: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        Text(
            value,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = if (active) accent else MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun ArchivedMessageCard(message: ArchivedMessage, accent: androidx.compose.ui.graphics.Color) {
    val formatter = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }
    MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = accent) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        message.sender,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        formatter.format(Date(message.postTime)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val badge = when {
                    message.uncertain -> stringResource(R.string.archive_badge_uncertain)
                    message.deleted -> stringResource(R.string.archive_badge_deleted)
                    message.removed -> stringResource(R.string.archive_badge_removed)
                    message.kind == "media" -> stringResource(R.string.archive_badge_media)
                    else -> null
                }
                if (badge != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = accent.copy(alpha = 0.16f),
                    ) {
                        Text(
                            badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Text(
                message.text,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis,
            )
            message.mediaPath?.let { path ->
                Text(
                    path,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun hasLegacyStoragePermission(context: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
