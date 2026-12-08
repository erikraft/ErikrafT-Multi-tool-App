package com.erikraft.tool.smartplug

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.MaterialCard
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val NeonGreen = Color(0xFF39FF14)
private val PlugGrey = Color(0xFF4A4F55)

private val WeekdayLabels = listOf(
    1 to "Seg", 2 to "Ter", 3 to "Qua", 4 to "Qui", 5 to "Sex", 6 to "Sáb", 7 to "Dom",
)

private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartPlugScreen(navController: NavController) {
    val viewModel: SmartPlugViewModel = viewModel()
    val state by viewModel.state.collectAsState()
    var editorTarget by remember { mutableStateOf<PlugSchedule?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    val accent = MaterialTheme.colorScheme.primary

    BlurHeaderBox(
        title = "Tomada Inteligente",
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
                PowerCard(
                    isOn = state.isOn,
                    powerKnown = state.powerKnown,
                    busy = state.busy,
                    lastSource = state.lastSource,
                    lastChangedAt = state.lastChangedAt,
                    onToggle = { viewModel.togglePower() },
                    onRefresh = { viewModel.refreshStatus() },
                )
            }

            item {
                ConnectionCard(
                    connection = state.connection,
                    accent = accent,
                    onSave = { viewModel.saveConnection(it) },
                )
            }

            if (state.message.isNotBlank() || state.error != null) {
                item {
                    MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = accent) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (state.busy) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = accent,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(state.message, style = MaterialTheme.typography.bodySmall)
                                }
                            } else if (state.message.isNotBlank()) {
                                Text(
                                    state.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            state.error?.let { message ->
                                Text(
                                    message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }

            item {
                MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = accent) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Schedule, null, tint = accent, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Agendamentos",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                "${state.activeSchedules}/${state.schedules.size} ativos",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            "Cada agendamento liga ou desliga a tomada no horário escolhido e envia uma notificação.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        state.nextSchedule?.let { next ->
                            Text(
                                "Próximo: ${next.timeLabel} · ${if (next.turnOn) "ligar" else "desligar"} · ${next.days.weekdayLabel()}",
                                style = MaterialTheme.typography.labelMedium,
                                color = NeonGreen,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Button(
                            onClick = {
                                editorTarget = null
                                showEditor = true
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Adicionar agendamento")
                        }
                    }
                }
            }

            if (state.schedules.isEmpty()) {
                item {
                    Text(
                        "Nenhum agendamento configurado.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else {
                items(state.schedules, key = { it.id }) { schedule ->
                    ScheduleCard(
                        schedule = schedule,
                        isNext = schedule.id == state.nextSchedule?.id,
                        accent = accent,
                        onEnabledChange = { viewModel.setScheduleEnabled(schedule.id, it) },
                        onEdit = {
                            editorTarget = schedule
                            showEditor = true
                        },
                        onDelete = { viewModel.deleteSchedule(schedule.id) },
                    )
                }
            }
        }
    }

    if (showEditor) {
        ScheduleEditorDialog(
            initial = editorTarget,
            onDismiss = { showEditor = false },
            onConfirm = { hour, minute, days, turnOn ->
                val target = editorTarget
                if (target == null) {
                    viewModel.addSchedule(hour, minute, days, turnOn)
                } else {
                    viewModel.updateSchedule(
                        target.copy(hour = hour, minute = minute, days = days, turnOn = turnOn),
                    )
                }
                showEditor = false
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConnectionCard(
    connection: PlugConnection,
    accent: Color,
    onSave: (PlugConnection) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    var deviceId by remember(connection.deviceId) { mutableStateOf(connection.deviceId) }
    var ip by remember(connection.ip) { mutableStateOf(connection.ip) }
    var localKey by remember(connection.localKey) { mutableStateOf(connection.localKey) }
    var version by remember(connection.version) { mutableStateOf(connection.version) }
    var port by remember(connection.port) { mutableStateOf(connection.port.toString()) }
    var dp by remember(connection.dp) { mutableStateOf(connection.dp.toString()) }

    val draft = PlugConnection(
        deviceId = deviceId.trim(),
        ip = ip.trim(),
        localKey = localKey.trim(),
        version = version,
        port = port.toIntOrNull() ?: 0,
        dp = dp.toIntOrNull() ?: 0,
    )
    val validation = draft.validationError()

    MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = accent) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Settings, null, tint = accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "Conexão da tomada",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (connection.isComplete) "configurada" else "não configurada",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (connection.isComplete) NeonGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "Controle local via protocolo Tuya (TCP 6668). A local key fica só neste aparelho.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "Ocultar campos" else "Configurar device ID, IP e local key")
            }
            if (expanded) {
                OutlinedTextField(
                    value = deviceId,
                    onValueChange = { deviceId = it.trim().take(64) },
                    label = { Text("Device ID") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = ip,
                    onValueChange = { ip = it.trim().take(15) },
                    label = { Text("IP local (ex.: 192.168.1.50)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = localKey,
                    onValueChange = { localKey = it.trim().take(16) },
                    label = { Text("Local key (16 caracteres)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = port,
                        onValueChange = { port = it.filter(Char::isDigit).take(5) },
                        label = { Text("Porta") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = dp,
                        onValueChange = { dp = it.filter(Char::isDigit).take(3) },
                        label = { Text("DP") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlugConnection.SUPPORTED_VERSIONS.forEach { candidate ->
                        FilterChip(
                            selected = version == candidate,
                            onClick = { version = candidate },
                            label = { Text("v$candidate") },
                        )
                    }
                }
                validation?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Button(
                    onClick = { onSave(draft) },
                    enabled = validation == null,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Salvar conexão")
                }
            }
        }
    }
}

@Composable
private fun PowerCard(
    isOn: Boolean,
    powerKnown: Boolean,
    busy: Boolean,
    lastSource: String,
    lastChangedAt: Long,
    onToggle: () -> Unit,
    onRefresh: () -> Unit,
) {
    val transition = rememberInfiniteTransition(label = "plug-pulse")
    val pulse by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "plug-pulse-scale",
    )
    val background by animateColorAsState(
        targetValue = if (isOn) NeonGreen.copy(alpha = 0.14f) else PlugGrey.copy(alpha = 0.18f),
        label = "plug-background",
    )
    val borderColor by animateColorAsState(
        targetValue = if (isOn) NeonGreen else PlugGrey,
        label = "plug-border",
    )
    val statusColor by animateColorAsState(
        targetValue = if (isOn) NeonGreen else PlugGrey,
        label = "plug-status",
    )

    MaterialCard(
        modifier = Modifier.fillMaxWidth(),
        accentColor = borderColor,
        contentPadding = 20.dp,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "Tomada Inteligente",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Black,
            )
            Spacer(Modifier.height(18.dp))
            Box(
                modifier = Modifier
                    .size(168.dp)
                    .scale(if (isOn) pulse else 1f)
                    .background(
                        Brush.radialGradient(
                            listOf(background, Color.Transparent),
                        ),
                        CircleShape,
                    )
                    .border(3.dp, borderColor, CircleShape)
                    .clickable { onToggle() },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.PowerSettingsNew,
                        contentDescription = "Alternar tomada",
                        tint = statusColor,
                        modifier = Modifier.size(56.dp),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (isOn) "LIGADA" else "DESLIGADA",
                        color = statusColor,
                        fontWeight = FontWeight.Black,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                when {
                    !powerKnown -> "Estado desconhecido — configure a tomada e atualize."
                    isOn -> "Relé ligado · consumo ativo"
                    else -> "Relé desligado · em espera"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                buildString {
                    append(if (lastSource == "schedule") "Última alteração por agendamento" else "Última alteração manual")
                    if (lastChangedAt > 0) {
                        append(" · ")
                        append(formatTime(lastChangedAt))
                    }
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onToggle,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(if (isOn) "Desligar tomada" else "Ligar tomada")
                }
                OutlinedButton(
                    onClick = onRefresh,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Refresh, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Atualizar")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScheduleCard(
    schedule: PlugSchedule,
    isNext: Boolean,
    accent: Color,
    onEnabledChange: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = accent) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .background(
                            if (schedule.enabled) {
                                if (isNext) NeonGreen else accent
                            } else {
                                PlugGrey
                            },
                            CircleShape,
                        )
                        .alpha(if (schedule.enabled) 1f else 0.5f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    schedule.timeLabel,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Black,
                    color = if (schedule.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (schedule.turnOn) "LIGAR" else "DESLIGAR",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (schedule.turnOn) NeonGreen else MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.weight(1f))
                Switch(checked = schedule.enabled, onCheckedChange = onEnabledChange)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                schedule.days.sorted().forEach { day ->
                    val label = WeekdayLabels.firstOrNull { it.first == day }?.second ?: day.toString()
                    Box(
                        modifier = Modifier
                            .background(
                                accent.copy(alpha = 0.16f),
                                RoundedCornerShape(6.dp),
                            )
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(label, style = MaterialTheme.typography.labelSmall, color = accent)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = onEdit) {
                    Icon(Icons.Default.Edit, contentDescription = "Editar", tint = accent)
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "Excluir",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ScheduleEditorDialog(
    initial: PlugSchedule?,
    onDismiss: () -> Unit,
    onConfirm: (hour: Int, minute: Int, days: Set<Int>, turnOn: Boolean) -> Unit,
) {
    val timeState = rememberTimePickerState(
        initialHour = initial?.hour ?: 8,
        initialMinute = initial?.minute ?: 0,
        is24Hour = true,
    )
    var days by remember { mutableStateOf(initial?.days ?: setOf(1, 2, 3, 4, 5)) }
    var turnOn by remember { mutableStateOf(initial?.turnOn ?: true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Novo agendamento" else "Editar agendamento") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TimeInput(state = timeState)
                Text("Dias da semana", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    WeekdayLabels.forEach { (value, label) ->
                        FilterChip(
                            selected = value in days,
                            onClick = {
                                days = if (value in days) days - value else days + value
                            },
                            label = { Text(label) },
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (turnOn) "Ligar às ${"%02d:%02d".format(timeState.hour, timeState.minute)}"
                        else "Desligar às ${"%02d:%02d".format(timeState.hour, timeState.minute)}",
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = turnOn, onCheckedChange = { turnOn = it })
                }
                if (days.isEmpty()) {
                    Text(
                        "Selecione pelo menos um dia.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = days.isNotEmpty(),
                onClick = {
                    onConfirm(timeState.hour, timeState.minute, days, turnOn)
                },
            ) { Text("Salvar") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        },
    )
}

private fun formatTime(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(timeFormatter)

private fun Set<Int>.weekdayLabel(): String =
    sorted().joinToString(", ") { value ->
        WeekdayLabels.firstOrNull { it.first == value }?.second ?: value.toString()
    }
