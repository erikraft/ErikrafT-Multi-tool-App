package com.erikraft.tool.winkey

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.MaterialCard

private val KeyGreen = Color(0xFF34C759)
private val KeyAmber = Color(0xFFFFB020)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WindowsKeyScreen(navController: NavController) {
    val clipboard = LocalClipboardManager.current
    var edition by remember { mutableStateOf(WindowsKeyGenerator.EDITIONS[0].name) }
    var count by remember { mutableStateOf("10") }
    var candidates by remember { mutableStateOf<List<WindowsKeyGenerator.CandidateKey>>(emptyList()) }
    val normalizedCount = (count.toIntOrNull()?.coerceIn(1, 50) ?: 10).toString()

    fun generate() {
        candidates = WindowsKeyGenerator.generate(edition, normalizedCount.toInt())
    }

    BlurHeaderBox(
        title = "Gerador de Chaves do Windows",
        content = { headerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
                    .padding(top = headerPadding),
            ) {
                Spacer(Modifier.height(12.dp))

        MaterialCard {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Edição do Windows", style = MaterialTheme.typography.titleMedium)

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    WindowsKeyGenerator.EDITIONS.forEach { e ->
                        FilterChip(
                            selected = edition == e.name,
                            onClick = { edition = e.name },
                            label = { Text(e.name) },
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Quantidade")
                    Spacer(Modifier.padding(horizontal = 8.dp))
                    OutlinedTextField(
                        value = count,
                        onValueChange = { count = it.filter(Char::isDigit).take(3) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }

                Button(
                    onClick = ::generate,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = KeyGreen),
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null)
                    Spacer(Modifier.padding(horizontal = 8.dp))
                    Text("Chutar $normalizedCount chaves")
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        if (candidates.isEmpty()) {
            MaterialCard {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Icons.Filled.Key, contentDescription = null, tint = KeyAmber)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Clique em “Chutar” para gerar chaves de ativação.\n" +
                            "Formato: XXXXX-XXXXX-XXXXX-XXXXX-XXXXX\n" +
                            "Cada caractere é alfanumérico (A–Z / 0–9).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(candidates) { candidate ->
                    MaterialCard {
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    candidate.key,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Spacer(Modifier.weight(1f))
                                if (!candidate.plausible) {
                                    Icon(
                                        Icons.Filled.Warning,
                                        contentDescription = null,
                                        tint = KeyAmber,
                                    )
                                }
                                IconButton(onClick = {
                                    clipboard.setText(AnnotatedString(candidate.key))
                                }) {
                                    Icon(
                                        Icons.Filled.ContentCopy,
                                        contentDescription = "Copiar",
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                candidate.reason,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
            }
        }
    )
}