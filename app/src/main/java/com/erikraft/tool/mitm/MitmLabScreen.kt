package com.erikraft.tool.mitm

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.DolphyToast
import com.erikraft.tool.MaterialCard
import com.erikraft.tool.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun MitmLabScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by MitmProxyEngine.state.collectAsState()
    var port by remember { mutableStateOf(MitmStore.loadPort(context).toString()) }
    var rules by remember { mutableStateOf(MitmStore.loadRules(context)) }
    var interceptAll by remember { mutableStateOf(MitmStore.loadInterceptAll(context)) }
    var showRuleDialog by remember { mutableStateOf(false) }
    var selectedFlow by remember { mutableStateOf<CapturedFlow?>(null) }

    LaunchedEffect(Unit) {
        MitmProxyEngine.setRules(rules)
        MitmProxyEngine.setInterceptAll(interceptAll)
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val pem = MitmProxyEngine.caPem()
            if (pem == null) {
                DolphyToast.show(context.getString(R.string.lab_ca_not_ready))
                return@launch
            }
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    writeTextToTree(context, treeUri, "erikraft-mitm-ca.crt", pem)
                }.isSuccess
            }
            DolphyToast.show(
                context.getString(if (ok) R.string.lab_ca_exported else R.string.lab_ca_export_failed)
            )
        }
    }

    BlurHeaderBox(
        title = stringResource(R.string.lab_mitm_title),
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
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            stringResource(R.string.lab_mitm_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = port,
                                onValueChange = { port = it.filter(Char::isDigit).take(5) },
                                label = { Text(stringResource(R.string.lab_port)) },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                enabled = !state.running,
                            )
                            Button(
                                onClick = {
                                    if (state.running) {
                                        MitmProxyEngine.stop()
                                        DolphyToast.show(context.getString(R.string.lab_stopped))
                                    } else {
                                        val parsed = port.toIntOrNull() ?: 8888
                                        MitmStore.savePort(context, parsed)
                                        MitmProxyEngine.start(context, parsed)
                                    }
                                },
                            ) {
                                androidx.compose.material3.Icon(
                                    if (state.running) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                                    contentDescription = null,
                                )
                                Text("  " + stringResource(if (state.running) R.string.lab_stop else R.string.lab_start))
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (state.running) stringResource(R.string.lab_running)
                                else if (state.starting) "Iniciando…" else stringResource(R.string.lab_stopped),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (state.running) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            Text("0.0.0.0:${state.port}", fontFamily = FontFamily.Monospace)
                        }
                        state.error?.let {
                            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.lab_intercept_all), fontWeight = FontWeight.Medium)
                                Text(
                                    if (interceptAll) stringResource(R.string.lab_all_requests)
                                    else stringResource(R.string.lab_matching_rule),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = interceptAll,
                                onCheckedChange = {
                                    interceptAll = it
                                    MitmStore.saveInterceptAll(context, it)
                                },
                            )
                        }
                    }
                }
            }

            item {
                MaterialCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.Icon(
                                Icons.Outlined.Security,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                "  CA de interceptação",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            AssistChip(onClick = {}, label = { Text("SHA-256") })
                        }
                        Text(
                            state.caFingerprint ?: stringResource(R.string.lab_ca_not_ready),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { exportLauncher.launch(null) },
                                enabled = state.caFingerprint != null,
                                modifier = Modifier.weight(1f),
                            ) {
                                androidx.compose.material3.Icon(Icons.Outlined.Download, null)
                                Text("  " + stringResource(R.string.lab_export_ca))
                            }
                            OutlinedButton(
                                onClick = {
                                    DolphyToast.show(context.getString(R.string.lab_ca_hint))
                                },
                                modifier = Modifier.weight(1f),
                            ) { Text(stringResource(R.string.lab_install_ca)) }
                        }
                        Text(
                            stringResource(R.string.lab_ca_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.lab_rules),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { showRuleDialog = true }) {
                        Text(stringResource(R.string.lab_add_rule))
                    }
                }
            }

            if (rules.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.lab_no_rules),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            items(rules, key = { it.id }) { rule ->
                MaterialCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(rule.name, fontWeight = FontWeight.Bold)
                                Text(
                                    buildString {
                                        if (rule.hostContains.isNotBlank()) append("host~${rule.hostContains} ")
                                        if (rule.pathContains.isNotBlank()) append("path~${rule.pathContains} ")
                                        if (rule.intercept) append("· intercept")
                                    }.ifBlank { "todas as requisições" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = rule.enabled,
                                onCheckedChange = { checked ->
                                    rules = rules.map { if (it.id == rule.id) it.copy(enabled = checked) else it }
                                    MitmStore.saveRules(context, rules)
                                },
                            )
                            TextButton(
                                onClick = {
                                    rules = rules.filterNot { it.id == rule.id }
                                    MitmStore.saveRules(context, rules)
                                    DolphyToast.show(context.getString(R.string.lab_rule_deleted))
                                },
                            ) {
                                androidx.compose.material3.Icon(Icons.Outlined.Delete, contentDescription = null)
                            }
                        }
                        if (rule.setHeaderName.isNotBlank()) {
                            Text(
                                "+ ${rule.setHeaderName}: ${rule.setHeaderValue}",
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (rule.removeHeaderName.isNotBlank()) {
                            Text(
                                "- ${rule.removeHeaderName}",
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (rule.bodySearch.isNotBlank()) {
                            Text(
                                "body '${rule.bodySearch}' → '${rule.bodyReplace}'",
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.lab_flow_log) + " (${state.flows.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { MitmProxyEngine.clearFlows() }) {
                        Text(stringResource(R.string.lab_clear))
                    }
                }
            }

            if (state.flows.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.lab_no_flows),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            items(state.flows, key = { it.id }) { flow ->
                MaterialCard(modifier = Modifier.fillMaxWidth(), onClick = { selectedFlow = flow }) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                flow.method,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                "  ${flow.statusLabel}",
                                fontFamily = FontFamily.Monospace,
                                color = when {
                                    flow.dropped -> MaterialTheme.colorScheme.error
                                    flow.error != null -> MaterialTheme.colorScheme.error
                                    (flow.status ?: 0) >= 400 -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.primary
                                },
                            )
                            Text(
                                "  ${flow.durationMillis ?: 0} ms",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            if (flow.modified) {
                                Text("EDIT", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                            }
                        }
                        Text(
                            "${flow.host}${if ((flow.scheme == "https" && flow.port == 443) || (flow.scheme == "http" && flow.port == 80)) "" else ":${flow.port}"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            flow.path,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                        )
                        flow.error?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            item {
                Text(
                    stringResource(R.string.lab_mitm_limit),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (showRuleDialog) {
        RuleDialog(
            onDismiss = { showRuleDialog = false },
            onSave = { rule ->
                rules = rules + rule.copy(id = (rules.maxOfOrNull { it.id } ?: 0L) + 1L)
                MitmStore.saveRules(context, rules)
                showRuleDialog = false
                DolphyToast.show(context.getString(R.string.lab_rule_saved))
            },
        )
    }

    selectedFlow?.let { flow ->
        FlowDetailDialog(flow = flow, onDismiss = { selectedFlow = null })
    }

    state.pending?.let { pending ->
        PendingDialog(pending = pending)
    }
}

@Composable
private fun RuleDialog(onDismiss: () -> Unit, onSave: (MitmRule) -> Unit) {
    var name by remember { mutableStateOf("Regra local") }
    var host by remember { mutableStateOf("") }
    var path by remember { mutableStateOf("") }
    var intercept by remember { mutableStateOf(false) }
    var headerName by remember { mutableStateOf("") }
    var headerValue by remember { mutableStateOf("") }
    var removeHeader by remember { mutableStateOf("") }
    var bodySearch by remember { mutableStateOf("") }
    var bodyReplace by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.lab_add_rule)) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 430.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(48) },
                    label = { Text(stringResource(R.string.lab_rule_name)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it.take(80) },
                    label = { Text(stringResource(R.string.lab_host_contains)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = path,
                    onValueChange = { path = it.take(120) },
                    label = { Text(stringResource(R.string.lab_path_contains)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = intercept, onCheckedChange = { intercept = it })
                    Text(stringResource(R.string.lab_intercept_rule))
                }
                OutlinedTextField(
                    value = headerName,
                    onValueChange = { headerName = it.take(64) },
                    label = { Text(stringResource(R.string.lab_header_name)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = headerValue,
                    onValueChange = { headerValue = it.take(200) },
                    label = { Text(stringResource(R.string.lab_header_value)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = removeHeader,
                    onValueChange = { removeHeader = it.take(64) },
                    label = { Text("Remove header") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = bodySearch,
                    onValueChange = { bodySearch = it.take(200) },
                    label = { Text(stringResource(R.string.lab_body_search)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = bodyReplace,
                    onValueChange = { bodyReplace = it.take(200) },
                    label = { Text(stringResource(R.string.lab_body_replace)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        MitmRule(
                            id = 0L,
                            name = name.trim().ifBlank { "Regra" },
                            hostContains = host.trim(),
                            pathContains = path.trim(),
                            intercept = intercept,
                            setHeaderName = headerName.trim(),
                            setHeaderValue = headerValue,
                            removeHeaderName = removeHeader.trim(),
                            bodySearch = bodySearch,
                            bodyReplace = bodyReplace,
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
private fun PendingDialog(pending: PendingIntercept) {
    var method by remember(pending.flowId) { mutableStateOf(pending.method) }
    var path by remember(pending.flowId) {
        mutableStateOf(
            runCatching {
                val uri = android.net.Uri.parse(pending.url)
                val encodedPath = uri.encodedPath ?: "/"
                encodedPath + (uri.encodedQuery?.let { "?$it" } ?: "")
            }.getOrDefault("/")
        )
    }
    var headers by remember(pending.flowId) {
        mutableStateOf(pending.headers.joinToString("\n") { it.render() })
    }
    var body by remember(pending.flowId) { mutableStateOf(pending.body) }

    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.lab_pending)) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 430.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(pending.url, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = method,
                    onValueChange = { method = it.take(10).uppercase(Locale.US) },
                    label = { Text(stringResource(R.string.lab_method)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = path,
                    onValueChange = { path = it.take(500) },
                    label = { Text(stringResource(R.string.lab_path)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = headers,
                    onValueChange = { headers = it },
                    label = { Text(stringResource(R.string.lab_headers)) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 4,
                    maxLines = 8,
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text(stringResource(R.string.lab_body)) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    maxLines = 10,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsed = headers.lines().mapNotNull { line ->
                        val colon = line.indexOf(':')
                        if (colon <= 0) null else MitmHeader(line.substring(0, colon).trim(), line.substring(colon + 1).trim())
                    }
                    MitmProxyEngine.resolvePending(
                        InterceptDecision(
                            method = method.ifBlank { pending.method },
                            path = if (path.startsWith("/")) path else "/$path",
                            headers = parsed,
                            body = body,
                        )
                    )
                },
            ) { Text(stringResource(R.string.lab_forward)) }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    MitmProxyEngine.resolvePending(
                        InterceptDecision(
                            method = pending.method,
                            path = "/",
                            headers = pending.headers,
                            body = pending.body,
                            drop = true,
                        )
                    )
                },
            ) { Text(stringResource(R.string.lab_drop)) }
        },
    )
}

@Composable
private fun FlowDetailDialog(flow: CapturedFlow, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("${flow.method} ${flow.statusLabel}", fontFamily = FontFamily.Monospace)
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(flow.url, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                Text(
                    "${SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(flow.startedAtMillis))} · ${flow.durationMillis ?: 0} ms",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider()
                Text(stringResource(R.string.lab_request), fontWeight = FontWeight.Bold)
                Text(
                    flow.requestHeaders.joinToString("\n") { it.render() },
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                )
                flow.requestBody?.takeIf { it.isNotBlank() }?.let {
                    Text(it, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
                HorizontalDivider()
                Text(stringResource(R.string.lab_response), fontWeight = FontWeight.Bold)
                Text(
                    flow.responseHeaders.joinToString("\n") { it.render() },
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                )
                flow.responseBody?.takeIf { it.isNotBlank() }?.let {
                    Text(it, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
                flow.error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.lab_close)) }
        },
    )
}

private fun writeTextToTree(context: Context, treeUri: Uri, name: String, text: String) {
    val resolver = context.contentResolver
    val parent = DocumentsContract.buildDocumentUriUsingTree(
        treeUri,
        DocumentsContract.getTreeDocumentId(treeUri),
    )
    val document = DocumentsContract.createDocument(
        resolver,
        parent,
        "application/x-x509-ca-cert",
        name,
    ) ?: error("Não foi possível criar $name")
    resolver.openOutputStream(document)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
        ?: error("Não foi possível abrir $name")
}
