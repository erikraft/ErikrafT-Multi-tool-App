package com.erikraft.tool.usb

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.MaterialCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val NeonAmber = Color(0xFFFFB020)

/**
 * Management screen for the O.MG cable (and any device exposing the same WebSocket API at
 * /d/ws/issue): connect, enumerate the payload slots and settings by reading flash, erase
 * the sensitive regions or trigger the cable's self-destruct.
 */
@Composable
fun OmgCableScreen(navController: NavController) {
    val accent = MaterialTheme.colorScheme.primary
    val scope = rememberCoroutineScope()
    val logScroll = rememberScrollState()

    var host by remember { mutableStateOf("192.168.4.1") }
    var port by remember { mutableStateOf("80") }
    var busy by remember { mutableStateOf(false) }
    var logText by remember { mutableStateOf("Ligue a tomada USB do cabo, conecte este aparelho ao Wi-Fi do cabo (ou à mesma rede) e informe o IP.\n") }
    var showDestroy by remember { mutableStateOf(false) }

    fun log(line: String) {
        logText = logText + line + "\n"
    }

    fun withCable(block: (OmgCableClient) -> Unit) {
        if (busy) return
        // Capture the address at the moment the action starts; later edits must not reroute it.
        val address = host.trim()
        val portValue = port.trim().toIntOrNull() ?: 80
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    OmgCableClient(address, portValue).use(block)
                }
            }
            result.onFailure { log("Falha: ${it.message ?: it.javaClass.simpleName}") }
            busy = false
        }
    }

    BlurHeaderBox(
        title = "Cabo O.MG",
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
                MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = NeonAmber) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Warning, null, tint = NeonAmber, modifier = Modifier.width(22.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Uso autorizado", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            "Conecta à API de gerenciamento do cabo O.MG (WebSocket em /d/ws/issue). Use apenas em cabos e redes que você possui ou está autorizado a testar.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item {
                MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = accent) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Endereço do cabo", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = host,
                                onValueChange = { host = it },
                                label = { Text("IP do cabo") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(0.7f),
                            )
                            OutlinedTextField(
                                value = port,
                                onValueChange = { port = it.filter { ch -> ch.isDigit() }.take(5) },
                                label = { Text("Porta") },
                                singleLine = true,
                                modifier = Modifier.width(110.dp),
                            )
                        }
                        FilterChip(
                            selected = false,
                            onClick = { host = "192.168.4.1"; port = "80" },
                            label = { Text("Padrão O.MG (192.168.4.1)") },
                        )
                        Button(
                            onClick = {
                                log("Testando $host:$port …")
                                withCable { client ->
                                    client.connect()
                                    val ok = client.echoTest()
                                    log(if (ok) "Cabo detectado e API respondendo." else "Conectou, mas a API não respondeu ao teste de eco.")
                                }
                            },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Default.Search, null)
                            Spacer(Modifier.width(6.dp))
                            Text("Detectar cabo")
                        }
                    }
                }
            }

            item {
                MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = accent) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Payloads e configuração", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "Lê os slots de payload e a configuração via FR (flash read). Slots vazios aparecem como EMPTY.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    log("Lendo flash …")
                                    withCable { client ->
                                        client.connect()
                                        if (!client.echoTest()) { log("API não respondeu."); return@withCable }
                                        log("boot enabled : " + hex(client.readFlash(0x7f800L, 4)))
                                        log("boot slot    : " + describe(client.readFlash(0x7f810L, 1024)))
                                        log("payload slot1: " + describe(client.readFlash(0xa9000L, 1024)))
                                        log("payload slot2: " + describe(client.readFlash(0xaa000L, 1024)))
                                        log("payload slot3: " + describe(client.readFlash(0xab000L, 1024)))
                                        log("IP externo   : " + hex(client.readFlash(0xb0000L, 4)))
                                    }
                                },
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Default.Refresh, null)
                                Spacer(Modifier.width(6.dp))
                                Text("Ler slots")
                            }
                            OutlinedButton(
                                onClick = {
                                    log("Apagando regiões sensíveis (CN1) …")
                                    withCable { client ->
                                        client.connect()
                                        client.eraseSensitive()
                                        log("CN1 enviado (comando submetido; apagamento não verificado).")
                                    }
                                },
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Default.Delete, null)
                                Spacer(Modifier.width(6.dp))
                                Text("Apagar dados")
                            }
                        }
                        OutlinedButton(
                            onClick = { showDestroy = true },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Autodestruição do cabo (CD1)", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            item {
                MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = accent, contentPadding = 0.dp) {
                    Column {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF0B0F14))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Text("LOG", color = accent, fontWeight = FontWeight.Black, style = MaterialTheme.typography.labelLarge)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(240.dp)
                                .background(Color(0xFF0B0F14))
                                .padding(12.dp)
                                .verticalScroll(logScroll),
                        ) {
                            Text(logText, color = Color(0xFF9AE6B4), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }

    if (showDestroy) {
        AlertDialog(
            onDismissRequest = { showDestroy = false },
            title = { Text("Autodestruição do cabo") },
            text = {
                Text("Isso envia CD1 e apaga o firmware/configuração do cabo de forma irreversível. Continuar apenas se o cabo for seu.")
            },
            confirmButton = {
                TextButton(onClick = {
                    showDestroy = false
                    log("Enviando CD1 (autodestruição) …")
                    withCable { client ->
                        client.connect()
                        client.destroy()
                        log("CD1 enviado.")
                    }
                }) { Text("Apagar cabo") }
            },
            dismissButton = { TextButton(onClick = { showDestroy = false }) { Text("Cancelar") } },
        )
    }
}

private fun hex(bytes: ByteArray): String =
    bytes.joinToString(" ") { String.format("%02X", it.toInt() and 0xFF) }

private fun describe(bytes: ByteArray): String {
    if (bytes.isEmpty()) return "EMPTY"
    val firstNull = bytes.indexOfFirst { it.toInt() == 0 }
    if (firstNull == 0) return "EMPTY"
    // Decide text vs binary before removing the null terminator so embedded zeros in a
    // binary payload stay visible in the hex output.
    val text = if (firstNull > 0) bytes.copyOfRange(0, firstNull) else bytes
    val isText = text.isNotEmpty() && text.all { byte ->
        val value = byte.toInt() and 0xFF
        value == 0x09 || value in 0x20..0x7E
    }
    return if (isText) String(text, Charsets.ISO_8859_1) else hex(bytes)
}
