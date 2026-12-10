package com.erikraft.tool.lab

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Nfc
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.erikraft.tool.AccentButton
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.DolphyToast
import com.erikraft.tool.MaterialCard
import com.erikraft.tool.R
import com.erikraft.tool.nfc.NfcViewModel
import com.erikraft.tool.nfc.db.NfcScanEntity
import java.util.Locale
import java.util.regex.Pattern
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun NfcCardLabScreen(navController: NavController, nfcViewModel: NfcViewModel) {
    val context = LocalContext.current
    val history by nfcViewModel.history.collectAsState()
    var cards by remember { mutableStateOf(CardLabStore.load(context)) }
    var activeId by remember { mutableStateOf(CardLabStore.activeId(context)) }
    var editing by remember { mutableStateOf<NfcCard?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var terminalCard by remember { mutableStateOf<NfcCard?>(null) }
    var deleteTarget by remember { mutableStateOf<NfcCard?>(null) }
    var confirmClearAll by remember { mutableStateOf(false) }

    fun refresh() {
        cards = CardLabStore.load(context)
        activeId = CardLabStore.activeId(context)
    }

    BlurHeaderBox(
        title = stringResource(R.string.lab_nfc_title),
        onBack = { navController.popBackStack() },
    ) { headerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = headerPadding + 12.dp,
                bottom = 140.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                MaterialCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AssistChip(onClick = {}, label = { Text("UID") }, leadingIcon = { androidx.compose.material3.Icon(Icons.Outlined.Nfc, null) })
                            AssistChip(onClick = {}, label = { Text("ATQA") })
                            AssistChip(onClick = {}, label = { Text("SAK") })
                            AssistChip(onClick = {}, label = { Text("EMV") })
                        }
                        Text(
                            text = stringResource(R.string.lab_nfc_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(R.string.lab_emulation_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            editing = null
                            showEditor = true
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        androidx.compose.material3.Icon(Icons.Outlined.Add, null)
                        Text("  " + stringResource(R.string.lab_add_card))
                    }
                    OutlinedButton(
                        onClick = {
                            val scan = history.firstOrNull()
                            if (scan == null) {
                                DolphyToast.show("Nenhuma leitura no histórico. Use NFC Tools → Read Tag.")
                            } else {
                                val imported = scan.toLabCard()
                                CardLabStore.upsert(context, imported)
                                refresh()
                                DolphyToast.show(context.getString(R.string.lab_imported))
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        androidx.compose.material3.Icon(Icons.Outlined.Download, null)
                        Text("  " + stringResource(R.string.lab_import_scan))
                    }
                }
            }

            if (cards.isNotEmpty()) {
                item {
                    OutlinedButton(onClick = { confirmClearAll = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.lab_remove_all, cards.size))
                    }
                }
            }

            if (cards.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.lab_no_cards),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            items(cards, key = { it.id }) { card ->
                MaterialCard(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { terminalCard = card },
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            androidx.compose.material3.Icon(
                                Icons.Outlined.CreditCard,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                "  ${card.label}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                if (card.kind == NfcCardKind.EMV) "EMV" else "TRANSIT",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text(
                            "UID ${spacedHex(card.uid)}   ATQA ${card.atqa}   SAK ${card.sak}",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            if (card.kind == NfcCardKind.EMV) {
                                "PAN ${maskPan(card.pan)}  exp ${card.expiry}  AID ${card.aid}"
                            } else {
                                "${card.transitSystem}  saldo ${card.balanceLabel}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (activeId == card.id) {
                            Text(
                                stringResource(R.string.lab_emulation_active, card.label),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        HorizontalDivider()
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                        ) {
                            OutlinedButton(onClick = { terminalCard = card }) {
                                Text(stringResource(R.string.lab_simulate_payment))
                            }
                            OutlinedButton(
                                onClick = {
                                    if (activeId == card.id) {
                                        CardLabStore.clearActive(context)
                                        DolphyToast.show(context.getString(R.string.lab_emulation_off))
                                    } else {
                                        CardLabStore.setActive(context, card)
                                    }
                                    refresh()
                                },
                            ) {
                                Text(
                                    if (activeId == card.id) stringResource(R.string.lab_stop_emulation)
                                    else stringResource(R.string.lab_emulate)
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    editing = card
                                    showEditor = true
                                },
                            ) { Text(stringResource(R.string.lab_edit)) }
                            OutlinedButton(onClick = { deleteTarget = card }) {
                                Text(stringResource(R.string.lab_delete))
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmClearAll) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            title = { Text(stringResource(R.string.lab_remove_all_title)) },
            text = { Text(stringResource(R.string.lab_remove_all_confirm)) },
            confirmButton = {
                TextButton(onClick = { CardLabStore.clearAll(context); refresh(); confirmClearAll = false }) {
                    Text(stringResource(R.string.lab_remove_all_action))
                }
            },
            dismissButton = { TextButton(onClick = { confirmClearAll = false }) { Text(stringResource(R.string.lab_cancel)) } },
        )
    }

    if (showEditor) {
        CardEditorDialog(
            initial = editing,
            onDismiss = { showEditor = false },
            onSave = { card ->
                CardLabStore.upsert(context, card)
                refresh()
                showEditor = false
                DolphyToast.show(context.getString(R.string.lab_card_saved))
            },
        )
    }

    terminalCard?.let { card ->
        TerminalDialog(card = card, onDismiss = { terminalCard = null })
    }

    deleteTarget?.let { card ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.lab_delete)) },
            text = { Text(stringResource(R.string.lab_delete_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        CardLabStore.delete(context, card.id)
                        refresh()
                        deleteTarget = null
                    },
                ) { Text(stringResource(R.string.lab_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text(stringResource(R.string.lab_cancel))
                }
            },
        )
    }
}

@Composable
private fun CardEditorDialog(
    initial: NfcCard?,
    onDismiss: () -> Unit,
    onSave: (NfcCard) -> Unit,
) {
    val base = initial ?: NfcCard(
        id = System.currentTimeMillis(),
        label = "",
        kind = NfcCardKind.TRANSIT,
        uid = "",
        atqa = "0400",
        sak = "08",
        balanceCents = 0,
    )
    var label by remember { mutableStateOf(base.label) }
    var kind by remember { mutableStateOf(base.kind) }
    var uid by remember { mutableStateOf(base.uid) }
    var atqa by remember { mutableStateOf(base.atqa) }
    var sak by remember { mutableStateOf(base.sak) }
    var blocks by remember { mutableStateOf(base.sectorBlocks.joinToString("\n")) }
    var system by remember { mutableStateOf(base.transitSystem) }
    var serial by remember { mutableStateOf(base.transitSerial) }
    var balance by remember { mutableStateOf(base.balanceCents.toString()) }
    var pan by remember { mutableStateOf(base.pan) }
    var expiry by remember { mutableStateOf(base.expiry) }
    var holder by remember { mutableStateOf(base.holder) }
    var aid by remember { mutableStateOf(base.aid) }
    var appLabel by remember { mutableStateOf(base.appLabel) }
    var notes by remember { mutableStateOf(base.notes) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (initial == null) stringResource(R.string.lab_add_card) else stringResource(R.string.lab_edit))
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 430.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(64) },
                    label = { Text(stringResource(R.string.lab_card_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = kind == NfcCardKind.TRANSIT,
                        onClick = { kind = NfcCardKind.TRANSIT },
                        label = { Text(stringResource(R.string.lab_transit)) },
                    )
                    FilterChip(
                        selected = kind == NfcCardKind.EMV,
                        onClick = { kind = NfcCardKind.EMV },
                        label = { Text(stringResource(R.string.lab_emv)) },
                    )
                }
                OutlinedTextField(
                    value = uid,
                    onValueChange = { uid = cleanHex(it) },
                    label = { Text("UID (hex)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = atqa,
                        onValueChange = { atqa = cleanHex(it) },
                        label = { Text("ATQA") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = sak,
                        onValueChange = { sak = cleanHex(it) },
                        label = { Text("SAK") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                    )
                }
                if (kind == NfcCardKind.TRANSIT) {
                    OutlinedTextField(
                        value = system,
                        onValueChange = { system = it.take(80) },
                        label = { Text("Sistema de transporte") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = serial,
                        onValueChange = { serial = it.take(32) },
                        label = { Text("Serial") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = balance,
                        onValueChange = { balance = it.filter(Char::isDigit).take(8) },
                        label = { Text(stringResource(R.string.lab_balance_cents)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                } else {
                    OutlinedTextField(
                        value = pan,
                        onValueChange = { pan = it.filter(Char::isDigit).take(19) },
                        label = { Text("PAN") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = expiry,
                            onValueChange = { expiry = it.filter(Char::isDigit).take(4) },
                            label = { Text("YYMM") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = holder,
                            onValueChange = { holder = it.take(26).uppercase(Locale.US) },
                            label = { Text("Titular") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                        )
                    }
                    OutlinedTextField(
                        value = aid,
                        onValueChange = { aid = cleanHex(it) },
                        label = { Text("AID") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = appLabel,
                        onValueChange = { appLabel = it.take(16) },
                        label = { Text("Application label") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                }
                OutlinedTextField(
                    value = blocks,
                    onValueChange = { blocks = it },
                    label = { Text(stringResource(R.string.lab_sector_blocks)) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    maxLines = 8,
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it.take(200) },
                    label = { Text(stringResource(R.string.lab_notes)) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                )
                if (kind == NfcCardKind.EMV) {
                    Text(
                        stringResource(R.string.lab_lab_only),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val blockList = blocks.lines().map { it.trim() }.filter { it.isNotEmpty() }
                    val problem = when {
                        label.isBlank() -> "Informe um nome."
                        uid.length < 4 || uid.length % 2 != 0 -> "UID hex inválido."
                        atqa.length % 2 != 0 || sak.length % 2 != 0 -> "ATQA/SAK hex inválido."
                        blockList.any { it.length % 2 != 0 || !it.matches(Regex("[0-9A-Fa-f]+")) } ->
                            "Bloco de setor inválido."
                        kind == NfcCardKind.EMV && (pan.length !in 12..19 || expiry.length != 4) ->
                            "PAN/validade inválidos."
                        else -> null
                    }
                    if (problem != null) {
                        error = problem
                        return@Button
                    }
                    onSave(
                        base.copy(
                            label = label.trim(),
                            kind = kind,
                            uid = uid.uppercase(Locale.US),
                            atqa = atqa.uppercase(Locale.US),
                            sak = sak.uppercase(Locale.US),
                            sectorBlocks = blockList.map { it.uppercase(Locale.US) },
                            transitSystem = system.trim(),
                            transitSerial = serial.trim(),
                            balanceCents = balance.toIntOrNull() ?: 0,
                            pan = pan,
                            expiry = expiry,
                            holder = holder,
                            aid = aid.uppercase(Locale.US),
                            appLabel = appLabel,
                            notes = notes.trim(),
                        )
                    )
                },
            ) { Text(stringResource(R.string.lab_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.lab_cancel)) }
        },
    )
}

@Composable
private fun TerminalDialog(card: NfcCard, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var amount by remember { mutableStateOf("500") }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var approved by remember { mutableStateOf<Boolean?>(null) }
    var transcript by remember { mutableStateOf<List<String>>(emptyList()) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.lab_terminal_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "${card.label} · ${if (card.kind == NfcCardKind.EMV) "EMV" else card.balanceLabel}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it.filter(Char::isDigit).take(8) },
                    label = { Text(stringResource(R.string.lab_amount_cents)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = !busy,
                )
                Button(
                    onClick = {
                        val cents = amount.toIntOrNull() ?: 0
                        busy = true
                        result = null
                        approved = null
                        transcript = emptyList()
                        scope.launch {
                            val session = CardApduEngine.Session()
                            val script = if (card.kind == NfcCardKind.EMV) {
                                CardApduEngine.emvScript()
                            } else {
                                CardApduEngine.transitScript()
                            }
                            val lines = ArrayList<String>()
                            for (apdu in script) {
                                val response = CardApduEngine.process(card, apdu, session)
                                lines += "→ $apdu\n← ${response.hex}\n  ${response.note}"
                                transcript = lines.toList()
                                delay(220)
                            }
                            val ok = if (card.kind == NfcCardKind.EMV) {
                                session.selected && lines.size >= 4
                            } else {
                                cents in 1..card.balanceCents
                            }
                            if (card.kind == NfcCardKind.TRANSIT) {
                                lines += if (ok) {
                                    "TERMINAL: saldo suficiente (${card.balanceLabel}) → aprovado"
                                } else {
                                    "TERMINAL: saldo insuficiente (${card.balanceLabel}) → negado"
                                }
                            } else {
                                lines += if (ok) {
                                    "TERMINAL: criptograma ARQC simulado aceito → aprovado"
                                } else {
                                    "TERMINAL: aplicativo não selecionado → negado"
                                }
                            }
                            transcript = lines.toList()
                            approved = ok
                            result = "R$ " + String.format(Locale.US, "%.2f", cents / 100.0)
                            busy = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy && (amount.toIntOrNull() ?: 0) > 0,
                ) {
                    Text(if (busy) stringResource(R.string.lab_running_test) else stringResource(R.string.lab_tap_terminal))
                }
                approved?.let {
                    Text(
                        if (it) stringResource(R.string.lab_approved) else stringResource(R.string.lab_declined),
                        color = if (it) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold,
                    )
                }
                result?.let {
                    Text(
                        "Valor: $it · ${stringResource(R.string.lab_terminal_hint)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (transcript.isNotEmpty()) {
                    Text(stringResource(R.string.lab_transcript), fontWeight = FontWeight.Bold)
                    Column(
                        modifier = Modifier
                            .heightIn(max = 220.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        transcript.forEach {
                            Text(
                                it,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(vertical = 3.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text(stringResource(R.string.lab_close))
            }
        },
    )
}

private fun NfcScanEntity.toLabCard(): NfcCard {
    val cleanUid = uidHex.replace(" ", "").replace(":", "")
    val info = emvInfo.orEmpty()
    fun field(name: String): String =
        Regex("(?m)^" + Regex.escape(name) + ":\\s*(.+)$").find(info)?.groupValues?.get(1)?.trim().orEmpty()
    val transcript = Regex("(?m)^APDU:[0-9A-Fa-f]+=[0-9A-Fa-f]+$")
        .findAll(info)
        .map { it.value }
        .toList()
    val blocks = Regex("(?m)^BLOCK:\\s*([0-9A-Fa-f]+)").findAll(info)
        .map { it.groupValues[1].uppercase(Locale.US) }
        .toList()
    val pan = field("PAN").ifBlank {
        val panMatch = Pattern.compile("\\b\\d{13,19}\\b").matcher(info)
        if (panMatch.find()) panMatch.group() else ""
    }
    val aid = field("AID").ifBlank { "A0000000031010" }
    val label = field("BANDEIRA")
    return NfcCard(
        id = System.currentTimeMillis(),
        label = "Leitura ${cleanUid.takeLast(8)}",
        kind = if (emvDetected || pan.isNotBlank()) NfcCardKind.EMV else NfcCardKind.TRANSIT,
        uid = cleanUid,
        atqa = field("ATQA").ifBlank { "0000" },
        sak = field("SAK").ifBlank { "00" },
        sectorBlocks = blocks.ifEmpty {
            ndefHex.orEmpty()
                .replace(" ", "")
                .chunked(32)
                .filter { it.isNotEmpty() }
                .take(8)
        },
        transitSystem = techListCsv,
        transitSerial = field("PAN").ifBlank { cleanUid.takeLast(8) },
        pan = pan,
        expiry = field("VALIDADE"),
        holder = field("TITULAR").ifBlank { "LEITURA NFC" },
        aid = aid,
        appLabel = label.ifBlank { field("Aplicativos").ifBlank { "NFC" } },
        apduTranscript = transcript,
        notes = buildString {
            append("Importado de uma leitura NFC em ")
            append(java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(java.util.Date(scannedAtMillis)))
            if (!ndefContent.isNullOrBlank()) append("\nNDEF: ${ndefContent.take(160)}")
            if (info.isNotBlank()) append("\nEMV: ${info.take(240)}")
            if (transcript.isNotEmpty()) append("\n${transcript.size} APDU reais gravados para emulação.")
        },
    )
}

private fun cleanHex(value: String): String =
    value.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }.take(64).uppercase(Locale.US)

private fun spacedHex(value: String): String =
    value.chunked(2).joinToString(" ")

private fun maskPan(value: String): String {
    if (value.length < 8) return value
    return value.take(4) + " **** **** " + value.takeLast(4)
}
