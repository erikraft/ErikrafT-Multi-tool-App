package com.erikraft.tool

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.erikraft.tool.plugin.PluginManager
import com.erikraft.tool.plugin.model.OtherSections

private data class CatalogEntry(val label: String, val route: String)

private data class CatalogGroup(
    val key: String,
    val title: String,
    val destinations: List<FunctionDestination>,
)

/**
 * Collapsible Passport directory. Every category starts closed so the Passport
 * section and the statistics dialog stay short; the catalog does not alter
 * feature execution or XP rules.
 *
 * [compact] trims the paddings for the statistics dialog. [onNavigate] runs after
 * a destination is opened so the hosting dialog can dismiss itself.
 */
@Composable
internal fun PassportFeatureCatalog(
    navController: NavController?,
    compact: Boolean = false,
    onNavigate: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val sections = functionDestinationSections()
    val installedPlugins by PluginManager.plugins.collectAsState()
    val expanded = remember { mutableStateOf<Set<String>>(emptySet()) }

    fun toggle(key: String) {
        expanded.value = expanded.value.toMutableSet().apply {
            if (!add(key)) remove(key)
        }
    }

    fun open(route: String) {
        navController?.navigate(route) { launchSingleTop = true }
        onNavigate?.invoke()
    }

    val coreTools = listOf(
        CatalogEntry(stringResource(R.string.tool_bluetooth), "other/audio_scanner"),
        CatalogEntry(stringResource(R.string.tool_sstv), "other/sstv"),
        CatalogEntry(stringResource(R.string.tool_terminal), "other/terminal"),
        CatalogEntry(stringResource(R.string.tool_downloads), "other/downloads"),
        CatalogEntry(stringResource(R.string.tool_pdf), "other/pdf_tools"),
        CatalogEntry(stringResource(R.string.tool_qr), "other/qr_tools"),
    )

    val groups = buildList {
        add(
            CatalogGroup(
                key = "core",
                title = stringResource(R.string.passport_catalog_core),
                destinations = coreTools.map { entry ->
                    FunctionDestination(
                        icon = androidx.compose.material.icons.Icons.Default.Build,
                        title = entry.label,
                        description = "",
                        route = entry.route,
                        section = OtherSections.OTHER,
                    )
                },
            )
        )
        sections.forEach { (section, destinations) ->
            if (destinations.isEmpty()) return@forEach
            val title = when (section) {
                OtherSections.INFRARED -> stringResource(R.string.passport_catalog_section_infrared)
                OtherSections.BLUETOOTH -> stringResource(R.string.passport_catalog_section_bluetooth)
                OtherSections.OTHER -> stringResource(R.string.passport_catalog_section_other)
                else -> section
            }
            add(CatalogGroup(key = section, title = title, destinations = destinations))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = if (compact) 0.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 8.dp),
    ) {
        if (!compact) {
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
        }

        groups.forEach { group ->
            val isExpanded = group.key in expanded.value
            SettingsItem(onClick = { toggle(group.key) }) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            group.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (compact) {
                            Text(
                                stringResource(R.string.passport_catalog_count, group.destinations.size),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    IconButton(onClick = { toggle(group.key) }, modifier = Modifier.width(36.dp)) {
                        Icon(
                            imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = stringResource(
                                if (isExpanded) R.string.passport_catalog_collapse
                                else R.string.passport_catalog_expand,
                            ),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 8.dp, top = 4.dp, bottom = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 6.dp),
                ) {
                    group.destinations.forEach { destination ->
                        SettingsItem(onClick = {
                            if (navController == null) {
                                onNavigate?.invoke()
                            } else if (destination.route == "hid") {
                                openFunctionDestination(destination, navController, context)
                                onNavigate?.invoke()
                            } else {
                                open(destination.route)
                            }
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
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text(
            stringResource(R.string.passport_catalog_plugins_count, installedPlugins.size),
            style = MaterialTheme.typography.titleSmall,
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
                SettingsItem(onClick = { open("plugin_manager") }) {
                    Column(Modifier.weight(1f)) {
                        Text(plugin.manifest.name, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            plugin.manifest.id,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
