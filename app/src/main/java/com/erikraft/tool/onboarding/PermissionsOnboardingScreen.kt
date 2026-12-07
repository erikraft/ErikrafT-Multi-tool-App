package com.erikraft.tool.onboarding

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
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

    fun isAccessibilityEnabled(): Boolean = runCatching {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ).orEmpty()
        enabled.contains(context.packageName) && enabled.contains("AccessibilityInspectorService")
    }.getOrDefault(false)

    fun isShizukuGranted(): Boolean = runCatching {
        rikka.shizuku.Shizuku.pingBinder() &&
            rikka.shizuku.Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun isSpecialGranted(group: PermissionGroup): Boolean = when (group.specialCheck) {
        SpecialAccessCheck.WRITE_SETTINGS -> runCatching { Settings.System.canWrite(context) }
            .getOrDefault(false)
        SpecialAccessCheck.ACCESSIBILITY -> isAccessibilityEnabled()
        SpecialAccessCheck.SHIZUKU -> isShizukuGranted()
    }

    fun groupGranted(group: PermissionGroup): Boolean = when (group.access) {
        PermissionAccess.RUNTIME -> group.permissions.all(::isGranted)
        PermissionAccess.SPECIAL -> isSpecialGranted(group)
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
                val launchPackage = group.launchPackage
                val packageIntent = launchPackage?.let {
                    context.packageManager.getLaunchIntentForPackage(it)
                }
                if (packageIntent != null) {
                    packageIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(packageIntent) }
                        .onFailure { openAppSettings(context) }
                    return
                }
                val action = group.settingsAction ?: return
                val intent = Intent(action, Uri.parse("package:${context.packageName}"))
                runCatching { context.startActivity(intent) }
                    .onFailure { openAppSettings(context) }
            }
        }
    }

    fun grantAllMissing() {
        val missing = AppPermissionCatalog.recommendedPermissionsAt(sdk).filterNot(::isGranted)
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
                val covered = remember(sdk) { AppPermissionCatalog.coveredRuntimePermissions(sdk) }
                val specialPermissions = remember {
                    setOf(
                        android.Manifest.permission.WRITE_SETTINGS,
                        android.Manifest.permission.BIND_ACCESSIBILITY_SERVICE,
                        android.Manifest.permission.BIND_NFC_SERVICE,
                        "rikka.shizuku.permission.API_V23",
                        "moe.shizuku.privileged.api.permission.BIND_SHIZUKU_SERVICE",
                    )
                }
                val otherPermissions = remember(context, covered) {
                    AppPermissionCatalog.manifestPermissions(context.packageManager, context.packageName)
                        .filterNot { it in covered }
                        .filterNot { it in specialPermissions }
                        .distinct()
                        .sorted()
                }
                MaterialCard(
                    modifier = Modifier.fillMaxWidth(),
                    accentColor = accent,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(R.string.perm_onboarding_all_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            stringResource(R.string.perm_onboarding_all_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        otherPermissions.forEach { permission ->
                            val label = permission.substringAfterLast('.')
                            val permissionGranted = isGranted(permission)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                            ) {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    stringResource(
                                        if (permissionGranted) R.string.perm_onboarding_granted
                                        else R.string.perm_onboarding_not_granted
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (permissionGranted) accent
                                    else MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }

            item {
                MaterialCard(
                    modifier = Modifier.fillMaxWidth(),
                    accentColor = accent,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(R.string.perm_onboarding_auto_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            stringResource(R.string.perm_onboarding_auto_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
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
            if (granted) {
                Text(
                    stringResource(R.string.perm_onboarding_granted),
                    style = MaterialTheme.typography.bodyMedium,
                    color = accent,
                    fontWeight = FontWeight.SemiBold,
                )
            } else {
                Button(onClick = onRequest, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        stringResource(
                            if (group.access == PermissionAccess.SPECIAL) {
                                R.string.perm_onboarding_open_special
                            } else {
                                R.string.perm_onboarding_enable
                            }
                        )
                    )
                }
            }
        }
    }
}

private fun openAppSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:${context.packageName}"),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}
