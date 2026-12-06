package com.erikraft.tool.inject

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import kotlinx.coroutines.launch

@Composable
fun WebInjectorScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("http://10.0.2.2:9099/search?q=1") }
    var parameter by remember { mutableStateOf("q") }
    var method by remember { mutableStateOf("GET") }
    var cookie by remember { mutableStateOf("") }
    var includeTime by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<InjectionReport?>(null) }

    fun run(kind: InjectionKind) {
        if (busy) return
        if (url.isBlank() || parameter.isBlank()) {
            DolphyToast.show("Informe URL e parâmetro.")
            return
        }
        busy = true
        scope.launch {
            val result = WebInjectionEngine.run(
                InjectionOptions(
                    method = method,
                    url = url.trim(),
                    parameter = parameter.trim(),
                    cookie = cookie.trim(),
                    includeTimeBased = includeTime,
                ),
                kind,
            )
            report = result
            busy = false
        }
    }

    BlurHeaderBox(
        title = stringResource(R.string.lab_inject_title),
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
                            stringResource(R.string.lab_inject_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = method == "GET",
                                onClick = { method = "GET" },
                                label = { Text("GET") },
                            )
                            FilterChip(
                                selected = method == "POST",
                                onClick = { method = "POST" },
                                label = { Text("POST") },
                            )
                        }
                        OutlinedTextField(
                            value = url,
                            onValueChange = { url = it.take(500) },
                            label = { Text(stringResource(R.string.lab_url)) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = parameter,
                                onValueChange = { parameter = it.filter { ch -> ch.isLetterOrDigit() || ch == '_' || ch == '-' }.take(40) },
                                label = { Text(stringResource(R.string.lab_parameter)) },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                            )
                            OutlinedTextField(
                                value = cookie,
                                onValueChange = { cookie = it.take(300) },
                                label = { Text(stringResource(R.string.lab_cookie)) },
                                modifier = Modifier.weight(2f),
                                singleLine = true,
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.Checkbox(
                                checked = includeTime,
                                onCheckedChange = { includeTime = it },
                            )
                            Text(stringResource(R.string.lab_time_based), style = MaterialTheme.typography.bodySmall)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { run(InjectionKind.SQLI) },
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                            ) {
                                androidx.compose.material3.Icon(Icons.Outlined.Code, null)
                                Text("  " + stringResource(R.string.lab_test_sqli))
                            }
                            Button(
                                onClick = { run(InjectionKind.XSS) },
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                            ) {
                                androidx.compose.material3.Icon(Icons.Outlined.BugReport, null)
                                Text("  " + stringResource(R.string.lab_test_xss))
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                if (busy) return@OutlinedButton
                                busy = true
                                scope.launch {
                                    val sqli = WebInjectionEngine.run(
                                        InjectionOptions(method, url.trim(), parameter.trim(), cookie.trim(), includeTime),
                                        InjectionKind.SQLI,
                                    )
                                    val xss = WebInjectionEngine.run(
                                        InjectionOptions(method, url.trim(), parameter.trim(), cookie.trim(), includeTime),
                                        InjectionKind.XSS,
                                    )
                                    report = if (sqli.findings >= xss.findings) sqli else xss
                                    busy = false
                                }
                            },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.lab_run_both)) }
                        if (busy) {
                            Text(
                                stringResource(R.string.lab_running_test),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text(
                            stringResource(R.string.lab_inject_limit),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            report?.let { result ->
                item {
                    MaterialCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                androidx.compose.material3.Icon(
                                    Icons.Outlined.Security,
                                    contentDescription = null,
                                    tint = if (result.findings > 0) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    "  ${if (result.kind == InjectionKind.SQLI) "SQLi" else "XSS"} · ${result.findings} ${stringResource(R.string.lab_findings)}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f),
                                )
                                AssistChip(
                                    onClick = {},
                                    label = {
                                        Text(
                                            if (result.findings > 0) stringResource(R.string.lab_high)
                                            else stringResource(R.string.lab_no_findings)
                                        )
                                    },
                                )
                            }
                            Text(
                                result.summary,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (result.findings > 0) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                stringResource(
                                    R.string.lab_baseline_label,
                                    result.baselineLength,
                                    result.baselineStatus?.toString() ?: "ERR",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            result.csp?.let {
                                Text(
                                    "CSP: ${it.take(160)}",
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { report = null }) {
                                    Text(stringResource(R.string.lab_clear_results))
                                }
                            }
                        }
                    }
                }

                item {
                    Text(
                        stringResource(R.string.lab_payloads),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        result.probes.forEach { probe ->
                            ProbeCard(probe)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProbeCard(probe: InjectionProbe) {
    val tone = when (probe.severity) {
        "HIGH" -> MaterialTheme.colorScheme.error
        "MEDIUM" -> MaterialTheme.colorScheme.tertiary
        "LOW" -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val rawLabel = stringResource(R.string.lab_reflected_raw)
    val encodedLabel = stringResource(R.string.lab_reflected_encoded)
    MaterialCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    probe.severity,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = tone,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "HTTP ${probe.status ?: "ERR"} · ${probe.elapsedMillis} ms · ${probe.bodyLength} B",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                probe.payload,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
            )
            if (probe.reflectedRaw || probe.reflectedEncoded) {
                Text(
                    buildString {
                        if (probe.reflectedRaw) append(rawLabel)
                        if (probe.reflectedEncoded) {
                            if (isNotEmpty()) append(" · ")
                            append(encodedLabel)
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (probe.evidence.isNotEmpty()) {
                Text(
                    probe.evidence.joinToString("\n"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            probe.error?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            if (probe.bodySnippet.isNotBlank()) {
                HorizontalDivider()
                Text(
                    probe.bodySnippet,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.heightIn(max = 120.dp).verticalScroll(rememberScrollState()),
                )
            }
        }
    }
}
