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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.MaterialCard
import com.erikraft.tool.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val NeonGreen = Color(0xFF39FF14)
private val PlugGrey = Color(0xFF4A4F55)

private fun weekdayShort(value: Int): String =
    java.time.DayOfWeek.of(value).getDisplayName(TextStyle.SHORT, Locale.getDefault())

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
        title = stringResource(R.string.smart_plug_title),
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
                                stringResource(R.string.smart_plug_schedules),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                stringResource(R.string.smart_plug_active_count, state.activeSchedules, state.schedules.size),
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
                                stringResource(
                                    R.string.smart_plug_next,
                                    next.timeLabel,
                                    stringResource(if (next.turnOn) R.string.smart_plug_turn_on_verb else R.string.smart_plug_turn_off_verb),
                                    next.days.weekdayLabel(),
                                ),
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
                            Text(stringResource(R.string.smart_plug_add_schedule))
                        }
                    }
                }
            }

            if (state.schedules.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.smart_plug_no_schedules),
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
                    stringResource(R.string.smart_plug_connection),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    stringResource(if (connection.isComplete) R.string.smart_plug_configured else R.string.smart_plug_not_configured),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (connection.isComplete) NeonGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                stringResource(R.string.smart_plug_connection_summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { expanded = !expanded }) {
                Text(stringResource(if (expanded) R.string.smart_plug_hide_fields else R.string.smart_plug_show_fields))
            }
            if (expanded) {
                OutlinedTextField(
                    value = deviceId,
                    onValueChange = { deviceId = it.trim().take(64) },
                    label = { Text(stringResource(R.string.smart_plug_device_id)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = ip,
                    onValueChange = { ip = it.trim().take(15) },
                    label = { Text(stringResource(R.string.smart_plug_ip_local)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = localKey,
                    onValueChange = { localKey = it.trim().take(16) },
                    label = { Text(stringResource(R.string.smart_plug_local_key)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = port,
                        onValueChange = { port = it.filter(Char::isDigit).take(5) },
                        label = { Text(stringResource(R.string.smart_plug_port)) },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = dp,
                        onValueChange = { dp = it.filter(Char::isDigit).take(3) },
                        label = { Text(stringResource(R.string.smart_plug_dp)) },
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
                    Text(stringResource(R.string.smart_plug_save_connection))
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
                stringResource(R.string.smart_plug_title),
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
                        contentDescription = stringResource(R.string.smart_plug_toggle_description),
                        tint = statusColor,
                        modifier = Modifier.size(56.dp),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(if (isOn) R.string.smart_plug_on else R.string.smart_plug_off),
                        color = statusColor,
                        fontWeight = FontWeight.Black,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                when {
                    !powerKnown -> stringResource(R.string.smart_plug_state_unknown)
                    isOn -> stringResource(R.string.smart_plug_relay_on)
                    else -> stringResource(R.string.smart_plug_relay_off)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(10.dp))
            val lastChangeLabel = stringResource(
                if (lastSource == "schedule") R.string.smart_plug_last_schedule else R.string.smart_plug_last_manual,
            )
            Text(
                buildString {
                    append(lastChangeLabel)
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
                    Text(stringResource(if (isOn) R.string.smart_plug_turn_off else R.string.smart_plug_turn_on))
                }
                OutlinedButton(
                    onClick = onRefresh,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Refresh, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.smart_plug_refresh))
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
                    stringResource(if (schedule.turnOn) R.string.smart_plug_on else R.string.smart_plug_off),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (schedule.turnOn) NeonGreen else MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.weight(1f))
                Switch(checked = schedule.enabled, onCheckedChange = onEnabledChange)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                schedule.days.sorted().forEach { day ->
                    val label = weekdayShort(day)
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
                    Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.smart_plug_edit), tint = accent)
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = stringResource(R.string.smart_plug_delete),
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
        title = { Text(stringResource(if (initial == null) R.string.smart_plug_new_schedule else R.string.smart_plug_edit_schedule)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TimeInput(state = timeState)
                Text(stringResource(R.string.smart_plug_weekdays), style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    (1..7).forEach { value ->
                        FilterChip(
                            selected = value in days,
                            onClick = {
                                days = if (value in days) days - value else days + value
                            },
                            label = { Text(weekdayShort(value)) },
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(
                            if (turnOn) R.string.smart_plug_schedule_on_at else R.string.smart_plug_schedule_off_at,
                            "%02d:%02d".format(timeState.hour, timeState.minute),
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = turnOn, onCheckedChange = { turnOn = it })
                }
                if (days.isEmpty()) {
                    Text(
                        stringResource(R.string.smart_plug_select_day),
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
            ) { Text(stringResource(R.string.smart_plug_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

private fun formatTime(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(timeFormatter)

private fun Set<Int>.weekdayLabel(): String =
    sorted().joinToString(", ") { value -> weekdayShort(value) }
