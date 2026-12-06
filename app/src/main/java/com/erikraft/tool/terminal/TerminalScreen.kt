package com.erikraft.tool.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

private const val MAX_COMMAND_LENGTH = 2_048
private const val MAX_OUTPUT_BYTES = 64 * 1024
private const val COMMAND_TIMEOUT_SECONDS = 15L

private data class TerminalEntry(
    val command: String,
    val output: String,
    val exitCode: Int?,
    val timedOut: Boolean = false,
)

@Composable
fun TerminalScreen(navController: NavController) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val workspace = remember {
        File(context.filesDir, "terminal-workspace").apply { mkdirs() }
    }
    var currentDirectory by remember { mutableStateOf(workspace) }
    var command by remember { mutableStateOf("") }
    var isRunning by remember { mutableStateOf(false) }
    val entries = remember { mutableStateListOf<TerminalEntry>() }

    fun append(entry: TerminalEntry) {
        entries += entry
        while (entries.size > 100) entries.removeAt(0)
    }

    fun runCommand() {
        val value = command.trim()
        if (value.isEmpty() || isRunning) return
        if (value.length > MAX_COMMAND_LENGTH) {
            append(TerminalEntry(value.take(120), "Comando excede o limite de 2.048 caracteres.", 2))
            command = ""
            return
        }
        command = ""
        if (value == "clear") {
            entries.clear()
            return
        }
        if (value == "help") {
            append(
                TerminalEntry(
                    value,
                    "Comandos internos:\\n  help  — mostra esta ajuda\\n  pwd   — mostra o diretório atual\\n  cd DIR — muda o diretório\\n  clear — limpa o terminal\\n\\nOs demais comandos são executados por /system/bin/sh com as permissões do app.",
                    0,
                ),
            )
            return
        }
        if (value == "pwd") {
            append(TerminalEntry(value, currentDirectory.absolutePath, 0))
            return
        }
        if (value == "cd" || value.startsWith("cd ")) {
            val destination = value.removePrefix("cd").trim().removeSurrounding("\"").ifBlank { workspace.absolutePath }
            val target = if (File(destination).isAbsolute) File(destination) else File(currentDirectory, destination)
            if (target.isDirectory) {
                currentDirectory = target.canonicalFile
                append(TerminalEntry(value, currentDirectory.absolutePath, 0))
            } else {
                append(TerminalEntry(value, "Diretório não encontrado: $destination", 1))
            }
            return
        }

        isRunning = true
        append(TerminalEntry(value, "Executando…", null))
        val entryIndex = entries.lastIndex
        val runDirectory = currentDirectory
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                executeCommand(value, runDirectory)
            }
            if (entryIndex in entries.indices) {
                entries[entryIndex] = TerminalEntry(
                    command = value,
                    output = result.output,
                    exitCode = result.exitCode,
                    timedOut = result.timedOut,
                )
            }
            isRunning = false
        }
    }

    BlurHeaderBox(
        title = "Terminal / Shell",
        onBack = { navController.popBackStack() },
    ) { headerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .padding(top = headerPadding + 12.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MaterialCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Shell local do Android",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "Os comandos são executados pelo usuário do próprio app, sem elevação automática para root. Não execute comandos que você não reconhece.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Diretório: ${currentDirectory.absolutePath}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }

            MaterialCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = true),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .background(Color(0xFF090D14), RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        "ErikrafT Shell  ·  Android",
                        color = Color(0xFFFF922E),
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                    )
                    if (entries.isEmpty()) {
                        Text(
                            "Digite help para ver os comandos comuns do Android.",
                            color = Color(0xFF9AA7B8),
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                    entries.forEach { entry ->
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                "$ ${entry.command}",
                                color = Color(0xFF8DB7FF),
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                entry.output.ifBlank { "(sem saída)" },
                                color = if (entry.exitCode != null && entry.exitCode != 0) Color(0xFFFF8B8B) else Color(0xFFD4DCE8),
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            if (entry.exitCode != null) {
                                Text(
                                    "exit ${entry.exitCode}" + if (entry.timedOut) " · timeout" else "",
                                    color = Color(0xFF78869B),
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = command,
                    onValueChange = { command = it.take(MAX_COMMAND_LENGTH) },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    enabled = !isRunning,
                    label = { Text("Comando") },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                )
                Button(
                    onClick = { runCommand() },
                    enabled = !isRunning && command.isNotBlank(),
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    Text(if (isRunning) "…" else "Executar")
                }
            }
            Text(
                "Limites por comando: 15 s e 64 KiB de saída. O shell tem as permissões normais do processo Android.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private data class CommandResult(
    val output: String,
    val exitCode: Int,
    val timedOut: Boolean,
)

private fun executeCommand(command: String, directory: File): CommandResult {
    val process = try {
        ProcessBuilder("/system/bin/sh", "-c", command)
            .directory(directory)
            .redirectErrorStream(true)
            .apply {
                environment()["HOME"] = directory.absolutePath
                environment()["TMPDIR"] = directory.absolutePath
            }
            .start()
    } catch (error: Exception) {
        return CommandResult(error.localizedMessage ?: "Não foi possível iniciar o shell.", 127, false)
    }

    val output = ByteArrayOutputStream()
    runCatching { process.outputStream.close() }
    val reader = Thread {
        runCatching {
            process.inputStream.use { input ->
                val buffer = ByteArray(4096)
                var stored = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    val remaining = (MAX_OUTPUT_BYTES - stored).coerceAtLeast(0)
                    val writeCount = minOf(count, remaining)
                    if (writeCount > 0) {
                        synchronized(output) { output.write(buffer, 0, writeCount) }
                        stored += writeCount
                    }
                }
            }
        }
    }.apply {
        name = "ErikrafT-terminal-output"
        isDaemon = true
        start()
    }

    val completed = try {
        process.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
        false
    }
    if (!completed) {
        process.destroy()
        if (process.isAlive) process.destroyForcibly()
    }
    runCatching { reader.join(1_000) }

    val bytes = synchronized(output) { output.toByteArray() }
    var text = String(bytes, Charsets.UTF_8)
    if (bytes.size >= MAX_OUTPUT_BYTES) text += "\n[saída limitada a 64 KiB]"
    if (!completed) text += "\n[comando interrompido após 15 segundos]"
    return CommandResult(
        output = text.trimEnd(),
        exitCode = if (completed) runCatching { process.exitValue() }.getOrDefault(124) else 124,
        timedOut = !completed,
    )
}
