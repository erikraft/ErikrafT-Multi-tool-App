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
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccessibilityInspectorScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val nodes by AccessibilityInspectorService.latestSnapshot.collectAsState()
    val connected by AccessibilityInspectorService.isServiceConnected.collectAsState()
    Scaffold(topBar = { TopAppBar(title = { Text("Analisador de interfaces") }, navigationIcon = {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar") }
    }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Inspeciona a árvore de acessibilidade da tela aberta: textos, descrições, classes, IDs e limites dos componentes. Não lê o código-fonte interno nem dados protegidos dos apps.")
            Button(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Accessibility, contentDescription = null); Spacer(Modifier.width(8.dp))
                Text(if (connected) "Gerenciar Acessibilidade" else "Habilitar Acessibilidade")
            }
            Text(if (connected) "Serviço conectado" else "Ative o serviço do ErikrafT Multi-tool nas configurações de Acessibilidade.", style = MaterialTheme.typography.bodySmall)
            if (nodes.isEmpty()) Text("Abra outro aplicativo após habilitar o serviço para capturar os componentes.")
            else {
                Text("${nodes.size} componentes capturados", style = MaterialTheme.typography.titleMedium)
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(nodes) { node ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(node.text.ifBlank { node.description.ifBlank { node.className } }, style = MaterialTheme.typography.titleSmall)
                                Text("App: ${node.packageName}", style = MaterialTheme.typography.bodySmall)
                                Text("Classe: ${node.className}", style = MaterialTheme.typography.bodySmall)
                                if (node.viewId.isNotBlank()) Text("ID: ${node.viewId}", style = MaterialTheme.typography.bodySmall)
                                if (node.description.isNotBlank()) Text("Descrição: ${node.description}", style = MaterialTheme.typography.bodySmall)
                                Text("Limites: ${node.bounds} • clicável: ${node.clickable} • foco: ${node.focusable}", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
