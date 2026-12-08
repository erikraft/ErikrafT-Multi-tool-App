package com.erikraft.tool

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.erikraft.tool.plugin.PluginManager

/**
 * Read-only Passport directory: all destinations exposed by the Functions catalog,
 * plus core routes and installed plugins. It does not alter feature execution or XP rules.
 */
@Composable
internal fun PassportFeatureCatalog(navController: NavController?) {
    val context = LocalContext.current
    val sections = functionDestinationSections()
    val installedPlugins by PluginManager.plugins.collectAsState()

    val coreTools = listOf(
        "Bluetooth" to "bluetooth",
        "SSTV" to "other/sstv",
        "Terminal / Shell" to "other/terminal",
        "Downloads" to "other/downloads",
        "PDF Tools" to "other/pdf_tools",
        "QR Tools" to "other/qr_tools",
        "NFC Tools" to "other/nfc_tools",
        "Cards" to "other/nfc_card_lab",
        "Infrared" to "other/ir_flipper_home",
        "Tomada Inteligente" to "other/smart_plug",
        "Tomada Tuya" to "other/tuya_plug",
        "Zip Bomb" to "other/zipbomb",
        "Vulnerabilidades" to "other/vulnerabilities",
        "Android Beam" to "other/android_beam",
        "Quick Share" to "other/quickshare",
        "Plugin Manager" to "plugin_manager",
        "Plugin Store" to "plugin_store",
        "Plugin Security" to "plugin_security",
        "Backup and Restore" to "backup_restore",
    )

    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(R.string.passport_catalog_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold,
        )
        Text(
            stringResource(R.string.passport_catalog_summary),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(R.string.passport_catalog_core),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        coreTools.forEach { (label, route) ->
            SettingsItem(onClick = { navController?.navigate(route) { launchSingleTop = true } }) {
                Text(label, style = MaterialTheme.typography.bodyMedium)
            }
        }

        sections.forEach { (section, destinations) ->
            if (destinations.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(section, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                destinations.forEach { destination ->
                    SettingsItem(onClick = {
                        navController?.let { openFunctionDestination(destination, it, context) }
                    }) {
                        Column(Modifier.weight(1f)) {
                            Text(destination.title, style = MaterialTheme.typography.bodyMedium)
                            if (destination.isPlugin) {
                                Text(
                                    stringResource(R.string.passport_catalog_plugin_badge, destination.pluginId),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        Text(
            stringResource(R.string.passport_catalog_plugins_count, installedPlugins.size),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        if (installedPlugins.isEmpty()) {
            Text(
                stringResource(R.string.passport_catalog_plugins_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            installedPlugins.forEach { plugin ->
                SettingsItem(onClick = { navController?.navigate("plugin_manager") { launchSingleTop = true } }) {
                    Column(Modifier.weight(1f)) {
                        Text(plugin.manifest.name, style = MaterialTheme.typography.bodyMedium)
                        Text(plugin.manifest.id, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
