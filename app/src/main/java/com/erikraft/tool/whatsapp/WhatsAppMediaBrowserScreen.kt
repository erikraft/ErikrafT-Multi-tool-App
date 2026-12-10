package com.erikraft.tool.whatsapp

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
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

@Composable
fun WhatsAppMediaBrowserScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var category by remember { mutableStateOf(WaMediaCategory.IMAGES) }
    var items by remember { mutableStateOf<List<WhatsAppMediaBrowser.Item>>(emptyList()) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var hasAccess by remember { mutableStateOf(WhatsAppMediaBrowser.hasAccess(context)) }
    var rootPaths by remember { mutableStateOf(WhatsAppMediaBrowser.availableRootPaths()) }
    val language = LocalConfiguration.current.locales[0].language
    val totalBytes = remember(items) { items.sumOf { it.sizeBytes } }

    suspend fun reload() {
        loading = true
        val result = withContext(Dispatchers.IO) { WhatsAppMediaBrowser.scan(category) }
        items = result
        selected = emptySet()
        rootPaths = withContext(Dispatchers.IO) { WhatsAppMediaBrowser.availableRootPaths() }
        loading = false
    }

    LaunchedEffect(category, hasAccess) {
        if (hasAccess) reload()
    }

    BlurHeaderBox(
        title = stringResource(R.string.whatsapp_media_title),
        onBack = { navController.popBackStack() },
    ) { headerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = headerPadding + 12.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                MaterialCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(R.string.whatsapp_media_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!hasAccess) {
                            Text(
                                stringResource(R.string.whatsapp_media_need_access),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Button(
                                onClick = {
                                    openAllFilesAccessSettings(context)
                                    hasAccess = WhatsAppMediaBrowser.hasAccess(context)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.archive_grant_storage))
                            }
                        }
                        Text(
                            stringResource(R.string.whatsapp_media_roots, rootPaths.size),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        rootPaths.forEach { root ->
                            Text(
                                root,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    WaMediaCategory.entries.forEach { entry ->
                        FilterChip(
                            selected = category == entry,
                            onClick = { category = entry },
                            label = { Text(entry.label(language)) },
                        )
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.whatsapp_media_count, items.size, WhatsAppMediaBrowser.formatSize(totalBytes)),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(onClick = { scope.launch { reload() } }) {
                        Icon(Icons.Default.Refresh, null, modifier = Modifier.size(18.dp))
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { selected = items.map { it.path }.toSet() },
                        enabled = items.isNotEmpty(),
                    ) { Text(stringResource(R.string.whatsapp_media_select_all)) }
                    OutlinedButton(
                        onClick = {
                            val chosen = items.filter { it.path in selected }
                            scope.launch {
                                status = deleteAndReport(context, chosen)
                                reload()
                            }
                        },
                        enabled = selected.isNotEmpty(),
                    ) {
                        Icon(Icons.Default.Delete, null, modifier = Modifier.size(16.dp))
                        Text("  " + stringResource(R.string.whatsapp_media_delete_selected, selected.size))
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val all = withContext(Dispatchers.IO) { WhatsAppMediaBrowser.scan(category) }
                                status = deleteAndReport(context, all)
                                reload()
                            }
                        },
                        enabled = items.isNotEmpty(),
                    ) { Text(stringResource(R.string.whatsapp_media_delete_category)) }
                }
            }
            if (loading) {
                item {
                    Text(
                        stringResource(R.string.whatsapp_media_loading),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (!loading && items.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.whatsapp_media_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(items, key = { it.path }) { item ->
                val isSelected = item.path in selected
                MaterialCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selected = if (isSelected) selected - item.path else selected + item.path
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = isSelected,
                            onCheckedChange = { checked ->
                                selected = if (checked) selected + item.path else selected - item.path
                            },
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                item.name,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                WhatsAppMediaBrowser.formatSize(item.sizeBytes) + " · " +
                                    WhatsAppMediaBrowser.formatDate(item.modifiedMillis),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            status?.let {
                item {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

private suspend fun deleteAndReport(context: Context, items: List<WhatsAppMediaBrowser.Item>): String {
    if (items.isEmpty()) {
        return context.getString(R.string.whatsapp_media_nothing_selected)
    }
    val result = withContext(Dispatchers.IO) { WhatsAppMediaBrowser.delete(items) }
    return context.getString(
        R.string.whatsapp_media_deleted,
        result.deleted,
        WhatsAppMediaBrowser.formatSize(result.freedBytes),
        result.failed,
    )
}
