package com.erikraft.tool.chat

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Accessibility
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.erikraft.tool.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccessibilityInspectorScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val nodes by AccessibilityInspectorService.latestSnapshot.collectAsState()
    val connected by AccessibilityInspectorService.isServiceConnected.collectAsState()
    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.accessibility_inspector_title)) }, navigationIcon = {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back)) }
    }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.accessibility_inspector_summary))
            Button(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Accessibility, contentDescription = null); Spacer(Modifier.width(8.dp))
                Text(stringResource(if (connected) R.string.accessibility_inspector_manage else R.string.accessibility_inspector_enable))
            }
            Text(stringResource(if (connected) R.string.accessibility_inspector_connected else R.string.accessibility_inspector_service_hint), style = MaterialTheme.typography.bodySmall)
            if (nodes.isEmpty()) Text(stringResource(R.string.accessibility_inspector_empty))
            else {
                Text(stringResource(R.string.accessibility_inspector_captured, nodes.size), style = MaterialTheme.typography.titleMedium)
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(nodes) { node ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(node.text.ifBlank { node.description.ifBlank { node.className } }, style = MaterialTheme.typography.titleSmall)
                                Text(stringResource(R.string.accessibility_inspector_app, node.packageName), style = MaterialTheme.typography.bodySmall)
                                Text(stringResource(R.string.accessibility_inspector_class, node.className), style = MaterialTheme.typography.bodySmall)
                                if (node.viewId.isNotBlank()) Text(stringResource(R.string.accessibility_inspector_id, node.viewId), style = MaterialTheme.typography.bodySmall)
                                if (node.description.isNotBlank()) Text(stringResource(R.string.accessibility_inspector_description, node.description), style = MaterialTheme.typography.bodySmall)
                                Text(stringResource(R.string.accessibility_inspector_bounds, node.bounds, node.clickable.toString(), node.focusable.toString()), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
