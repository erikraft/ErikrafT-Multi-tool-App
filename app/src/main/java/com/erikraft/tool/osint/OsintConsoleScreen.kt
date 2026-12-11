package com.erikraft.tool.osint

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.launch

@Composable
fun OsintConsoleScreen(navController: NavController) {
    val context = LocalContext.current
    var input by remember { mutableStateOf("") }
    var output by remember { mutableStateOf("") }
    var isProcessing by remember { mutableStateOf(false) }
    var selectedCommand by remember { mutableStateOf<String?>(null) }

    val commands = remember { OsintEngine.getCommands() }
    val scope = remember { kotlinx.coroutines.MainScope() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("OSINT Investigação") },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Text("←", fontSize = 24.sp)
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    if (selectedCommand != null && input.isNotBlank()) {
                        isProcessing = true
                        scope.launch {
                            output = OsintEngine.execute(selectedCommand!!, input, context)
                            isProcessing = false
                        }
                    }
                },
                enabled = selectedCommand != null && input.isNotBlank() && !isProcessing
            ) {
                Text("Executar")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "Comandos disponíveis:",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            // Grid de comandos
            val rows = commands.chunked(3)
            rows.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    row.forEach { cmd ->
                        val isSelected = selectedCommand == cmd.command
                        OutlinedButton(
                            onClick = { selectedCommand = cmd.command },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                                    else MaterialTheme.colorScheme.surface
                            )
                        ) {
                            Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                                Text(cmd.command, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Text(cmd.label, fontSize = 10.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            if (selectedCommand != null) {
                val cmd = OsintEngine.getCommandBySlash(selectedCommand!!)
                Text(
                    "Comando selecionado: ${cmd?.label ?: selectedCommand}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )

                TextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text(cmd?.placeholder ?: "Digite...") },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(cmd?.description ?: "") }
                )
            }

            if (output.isNotBlank()) {
                Divider()
                Text(
                    "Resultado:",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = output,
                        modifier = Modifier.padding(12.dp),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp
                    )
                }
            }
        }
    }
}