package com.erikraft.tool.tuya

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.MaterialCard

private val NeonGreen = Color(0xFF39FF14)
private val PlugGrey = Color(0xFF4A4F55)
private val WeekdayLabels = listOf(
    1 to "Seg", 2 to "Ter", 3 to "Qua", 4 to "Qui", 5 to "Sex", 6 to "Sáb", 7 to "Dom",
)

/**
 * Tuya smart plug control: local-key configuration, manual on/off over DP 1, a
 * device-side countdown timer over DP 9 and weekly schedules that fire through
 * the local protocol.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TuyaPlugScreen(navController: NavController) {
    val viewModel: TuyaPlugViewModel = viewModel()
    val state by viewModel.state.collectAsState()
    val accent = MaterialTheme.colorScheme.primary
    var showEditor by remember { mutableStateOf(false) }
    var editorTarget by remember { mutableStateOf<TuyaSchedule?>(null) }

    BlurHeaderBox(
        title = "Tomada Tuya",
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
                DeviceConfigCard(state.config, accent, onSave = viewModel::saveConfig)
            }
            item {
                PowerCard(
                    state = state,
                    accent = accent,
                    onToggle = { viewModel.setPower(it) },
                    onRefresh = { viewModel.refreshStatus() },
                )
            }
            item {
                TimerCard(state = state, accent = accent, onSetTimer = { viewModel.setTimer(it) })
            }
            item {
                SchedulesHeaderCard(
                    count = state.schedules.size,
                    active = state.schedules.count { it.enabled },
                    accent = accent,
                    onAdd = {
                        editorTarget = null
                        showEditor = true
                    },
                )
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
                    viewModel.updateSchedule(target.copy(hour = hour, minute = minute, days = days, turnOn = turnOn))
                }
                showEditor = false
            },
        )
    }
}

@Composable
private fun DeviceConfigCard(
    config: TuyaDeviceConfig,
    accent: Color,
    onSave: (String, String, String, String, Int) -> Unit,
) {
    var deviceId by remember(config) { mutableStateOf(config.deviceId) }
    var ip by remember(config) { mutableStateOf(config.ip) }
    var localKey by remember(config) { mutableStateOf(config.localKey) }
    var port by remember(config) { mutableStateOf(config.port.toString()) }
    var version by remember(config) { mutableStateOf(config.version) }

    MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = accent) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.PowerSettingsNew, null, tint = accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Dispositivo", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Text(
                "Device ID, IP e Local Key (16 caracteres). A chave fica apenas neste aparelho.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = deviceId,
                onValueChange = { deviceId = it },
                label = { Text("Device ID") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = ip,
                onValueChange = { ip = it },
                label = { Text("IP local (ex.: 192.168.1.50)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = localKey,
                onValueChange = { localKey = it },
                label = { Text("Local Key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it.filter { ch -> ch.isDigit() }.take(5) },
                    label = { Text("Porta") },
                    singleLine = true,
                    modifier = Modifier.width(120.dp),
                )
                FilterChip(selected = version == "3.3", onClick = { version = "3.3" }, label = { Text("v3.3") })
                FilterChip(selected = version == "3.4", onClick = { version = "3.4" }, label = { Text("v3.4") })
            }
            Button(
                onClick = { onSave(deviceId, ip, localKey, version, port.toIntOrNull() ?: 6668) },
                enabled = deviceId.isNotBlank() && ip.isNotBlank() && localKey.length == 16,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Salvar e conectar")
            }
        }
    }
}

@Composable
private fun PowerCard(
    state: TuyaState,
    accent: Color,
    onToggle: (Boolean) -> Unit,
    onRefresh: () -> Unit,
) {
    val statusColor = when {
        state.lastError != null -> MaterialTheme.colorScheme.error
        !state.powerKnown -> PlugGrey
        state.isOn -> NeonGreen
        else -> PlugGrey
    }
    MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = statusColor, contentPadding = 20.dp) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(140.dp)
                    .background(statusColor.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Default.PowerSettingsNew,
                    contentDescription = "Estado da tomada",
                    tint = statusColor,
                    modifier = Modifier.size(56.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                when {
                    !state.powerKnown -> "DESCONHECIDO"
                    state.isOn -> "LIGADA"
                    else -> "DESLIGADA"
                },
                color = statusColor,
                fontWeight = FontWeight.Black,
                style = MaterialTheme.typography.titleLarge,
            )
            Spacer(Modifier.height(8.dp))
            Switch(
                checked = state.isOn,
                onCheckedChange = onToggle,
                enabled = state.config.isComplete && !state.busy,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                state.message.ifBlank { "Toque para ligar ou desligar." },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.dps.isNotEmpty()) {
                Text(
                    state.dps.entries.joinToString(" · ") { "${it.key}=${it.value}" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = onRefresh, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Refresh, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Ler status")
            }
        }
    }
}

@Composable
private fun TimerCard(state: TuyaState, accent: Color, onSetTimer: (Int) -> Unit) {
    var minutes by remember { mutableStateOf("10") }
    MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = accent) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Timer, null, tint = accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Timer do dispositivo (DP 9)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Text(
                "Contagem regressiva no próprio dispositivo, em minutos. Use 0 para cancelar.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = minutes,
                    onValueChange = { minutes = it.filter { ch -> ch.isDigit() }.take(4) },
                    label = { Text("Minutos") },
                    singleLine = true,
                    modifier = Modifier.width(140.dp),
                )
                Button(
                    onClick = { onSetTimer((minutes.toIntOrNull() ?: 0).coerceIn(0, 86400) * 60) },
                    enabled = state.config.isComplete && !state.busy,
                ) { Text("Aplicar") }
                OutlinedButton(
                    onClick = { onSetTimer(0) },
                    enabled = state.config.isComplete && !state.busy,
                ) { Text("Cancelar") }
            }
        }
    }
}

@Composable
private fun SchedulesHeaderCard(count: Int, active: Int, accent: Color, onAdd: () -> Unit) {
    MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = accent) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Schedule, null, tint = accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Agendamentos", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("$active/$count ativos", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                "Cada agendamento liga ou desliga a tomada via DP 1 no horário escolhido.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Adicionar agendamento")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScheduleCard(
    schedule: TuyaSchedule,
    accent: Color,
    onEnabledChange: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = accent) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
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
                            .background(accent.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(label, style = MaterialTheme.typography.labelSmall, color = accent)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, contentDescription = "Editar", tint = accent) }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Excluir", tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ScheduleEditorDialog(
    initial: TuyaSchedule?,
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
                            onClick = { days = if (value in days) days - value else days + value },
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
                    Text("Selecione pelo menos um dia.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = days.isNotEmpty(), onClick = { onConfirm(timeState.hour, timeState.minute, days, turnOn) }) {
                Text("Salvar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        },
    )
}
