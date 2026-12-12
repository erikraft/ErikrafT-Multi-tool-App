package com.erikraft.tool.onboarding

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.MaterialCard
import com.erikraft.tool.R
import rikka.shizuku.Shizuku

private const val SHIZUKU_ONBOARDING_REQUEST_CODE = 4310

/**
 * First-run permission walkthrough. Every step explains the feature behind the permission
 * and lets the user skip it; nothing is requested without a tap.
 */
@Composable
fun PermissionsOnboardingScreen(
    onFinished: () -> Unit,
    onSkip: () -> Unit,
) {
    val context = LocalContext.current
    val accent = MaterialTheme.colorScheme.primary
    val sdk = Build.VERSION.SDK_INT
    val lifecycleOwner = LocalLifecycleOwner.current

    var refreshKey by remember { mutableIntStateOf(0) }
    var requestAttempted by remember { mutableStateOf(false) }
    val groups = remember(sdk) { AppPermissionCatalog.visibleAt(sdk) }

    fun isGranted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun isSpecialGranted(group: PermissionGroup): Boolean = when (group.id) {
        "all_files" -> Build.VERSION.SDK_INT < Build.VERSION_CODES.R ||
            runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
        "notification_access" -> isComponentEnabled(context, "enabled_notification_listeners",
            "${context.packageName}.whatsapp.WhatsAppNotificationListener")
        "accessibility_service" -> isComponentEnabled(context, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            "${context.packageName}.chat.AccessibilityInspectorService")
        "exact_alarms" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.ALARM_SERVICE) as? android.app.AlarmManager)
                ?.canScheduleExactAlarms() == true
        } else true
        "write_settings" -> runCatching { Settings.System.canWrite(context) }.getOrDefault(false)
        else -> false
    }

    fun groupGranted(group: PermissionGroup): Boolean = when (group.access) {
        PermissionAccess.RUNTIME -> if (group.grantedWhenAnyPermission) {
            group.permissions.any(::isGranted)
        } else group.permissions.all(::isGranted)
        PermissionAccess.SPECIAL -> isSpecialGranted(group)
        PermissionAccess.SHIZUKU -> runCatching {
            Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        PermissionAccess.MANUAL -> false
        PermissionAccess.AUTOMATIC, PermissionAccess.SYSTEM -> true
    }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        requestAttempted = true
        refreshKey++
    }

    // Returning from the special-access Settings screen should refresh the status.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshKey++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val grantedIds = remember(refreshKey, sdk) {
        groups.filter(::groupGranted).map { it.id }.toSet()
    }
    val requiredGroups = remember(groups) { groups.filter { !it.optional } }
    val requiredGranted = requiredGroups.count { it.id in grantedIds }
    val progress = if (requiredGroups.isEmpty()) 1f
    else requiredGranted.toFloat() / requiredGroups.size

    fun request(group: PermissionGroup) {
        when (group.access) {
            PermissionAccess.RUNTIME -> {
                val missing = group.permissions.filterNot(::isGranted)
                if (missing.isEmpty()) {
                    refreshKey++
                } else {
                    launcher.launch(missing.toTypedArray())
                }
            }
            PermissionAccess.SPECIAL -> {
                val action = group.settingsAction ?: return
                val intent = when (group.id) {
                    "all_files", "write_settings", "exact_alarms" -> Intent(action, Uri.parse("package:${context.packageName}"))
                    else -> Intent(action)
                }
                runCatching { context.startActivity(intent) }.onFailure { openAppSettings(context) }
            }
            PermissionAccess.SHIZUKU -> {
                val connected = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
                if (!connected) {
                    val launchIntent = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                    if (launchIntent != null) runCatching { context.startActivity(launchIntent) }
                    else Toast.makeText(context, R.string.perm_onboarding_shizuku_unavailable, Toast.LENGTH_LONG).show()
                } else if (runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)) {
                    refreshKey++
                } else {
                    runCatching { Shizuku.requestPermission(SHIZUKU_ONBOARDING_REQUEST_CODE) }
                        .onFailure { Toast.makeText(context, R.string.perm_onboarding_shizuku_unavailable, Toast.LENGTH_LONG).show() }
                }
            }
            PermissionAccess.MANUAL -> Unit
            PermissionAccess.AUTOMATIC, PermissionAccess.SYSTEM -> refreshKey++
        }
    }

    fun grantAllMissing() {
        val missing = AppPermissionCatalog.requestablePermissionsAt(sdk).filterNot(::isGranted)
        if (missing.isEmpty()) {
            refreshKey++
        } else {
            launcher.launch(missing.toTypedArray())
        }
    }

    BlurHeaderBox(
        title = stringResource(R.string.perm_onboarding_title),
        onBack = null,
        accentColor = accent,
    ) { headerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = headerPadding + 12.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                MaterialCard(
                    modifier = Modifier.fillMaxWidth(),
                    accentColor = accent,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            stringResource(R.string.perm_onboarding_heading),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            stringResource(R.string.perm_onboarding_intro),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            stringResource(
                                R.string.perm_onboarding_progress,
                                requiredGranted,
                                requiredGroups.size,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        LinearProgressIndicator(
                            progress = progress,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = accent,
                            trackColor = accent.copy(alpha = 0.15f),
                        )
                        Button(onClick = { grantAllMissing() }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.perm_onboarding_grant_all))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { refreshKey++ },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(stringResource(R.string.perm_onboarding_refresh))
                            }
                            Button(onClick = onFinished, modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.perm_onboarding_continue))
                            }
                        }
                        if (requestAttempted && groups.any { group ->
                            group.access == PermissionAccess.RUNTIME && !groupGranted(group)
                        }) {
                            Text(
                                stringResource(R.string.perm_onboarding_settings_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(onClick = { openAppSettings(context) }) {
                                Text(stringResource(R.string.perm_onboarding_open_settings))
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    stringResource(R.string.perm_onboarding_section_requests),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                )
            }

            items(groups.size) { index ->
                val group = groups[index]
                val granted = group.id in grantedIds
                PermissionCard(
                    group = group,
                    granted = granted,
                    accent = accent,
                    onRequest = { request(group) },
                )
            }

            item {
                TextButton(onClick = onSkip, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.perm_onboarding_skip))
                }
            }
        }
    }
}

@Composable
private fun PermissionCard(
    group: PermissionGroup,
    granted: Boolean,
    accent: androidx.compose.ui.graphics.Color,
    onRequest: () -> Unit,
) {
    val context = LocalContext.current
    var commandsExpanded by remember(group.id) { mutableStateOf(false) }
    val visibleCommands = if (commandsExpanded) group.commandRes else group.commandRes.take(4)
    MaterialCard(
        modifier = Modifier.fillMaxWidth(),
        accentColor = accent,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(group.titleRes),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (group.optional) {
                    Text(
                        stringResource(R.string.perm_onboarding_optional),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                stringResource(group.rationaleRes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            group.instructionsRes?.let { instructionsRes ->
                Text(
                    stringResource(instructionsRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            visibleCommands.forEach { commandRes ->
                val command = stringResource(commandRes)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        command,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    )
                    TextButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(
                                ClipData.newPlainText(
                                    context.getString(R.string.perm_onboarding_command_label),
                                    command,
                                ),
                            )
                            Toast.makeText(
                                context,
                                R.string.perm_onboarding_command_copied,
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                    ) {
                        Text(stringResource(R.string.perm_onboarding_copy_command))
                    }
                }
            }
            if (group.commandRes.size > 4) {
                TextButton(onClick = { commandsExpanded = !commandsExpanded }) {
                    Text(
                        stringResource(
                            if (commandsExpanded) R.string.perm_onboarding_show_fewer_commands
                            else R.string.perm_onboarding_show_all_commands,
                            group.commandRes.size,
                        ),
                    )
                }
            }
            if (group.access == PermissionAccess.MANUAL) {
                Text(
                    stringResource(R.string.perm_onboarding_manual_info),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold,
                )
            } else if (granted) {
                Text(
                    stringResource(
                        when (group.access) {
                            PermissionAccess.AUTOMATIC -> R.string.perm_onboarding_auto_installed
                            PermissionAccess.SYSTEM -> R.string.perm_onboarding_system_managed
                            else -> R.string.perm_onboarding_granted
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = accent,
                    fontWeight = FontWeight.SemiBold,
                )
            } else {
                Button(onClick = onRequest, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        stringResource(
                            when (group.access) {
                                PermissionAccess.SPECIAL -> R.string.perm_onboarding_open_special
                                PermissionAccess.SHIZUKU -> R.string.perm_onboarding_shizuku_action
                                else -> R.string.perm_onboarding_enable
                            }
                        )
                    )
                }
            }
        }
    }
}
private fun isComponentEnabled(context: Context, settingName: String, className: String): Boolean {
    val expected = ComponentName(context.packageName, className)
    val enabled = Settings.Secure.getString(context.contentResolver, settingName).orEmpty()
    return enabled.split(':').any { entry ->
        ComponentName.unflattenFromString(entry.trim()) == expected
    }
}

private fun openAppSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:${context.packageName}"),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}
