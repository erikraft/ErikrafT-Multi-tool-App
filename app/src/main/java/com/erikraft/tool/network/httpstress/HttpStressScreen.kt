package com.erikraft.tool.network.httpstress

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.MaterialCard
import com.erikraft.tool.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun HttpStressScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val main = remember { Handler(Looper.getMainLooper()) }

    var profile by remember { mutableStateOf(HttpStressProfile.HTTP_FLOOD) }
    var url by remember { mutableStateOf("https://") }
    var workers by remember { mutableStateOf("8") }
    var rate by remember { mutableStateOf("0") }
    var duration by remember { mutableStateOf("30") }
    var bodyBytes by remember { mutableStateOf("65536") }
    var domain by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var stats by remember { mutableStateOf(HttpStressStats()) }
    var engine by remember { mutableStateOf<HttpStressEngine?>(null) }
    var running by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { engine?.stop() }
    }

    fun start() {
        if (busy || running) return
        val config = HttpStressConfig(
            url = url.trim(),
            profile = profile,
            workers = workers.toIntOrNull() ?: 0,
            durationSeconds = duration.toIntOrNull() ?: 0,
            requestsPerSecond = rate.toIntOrNull() ?: 0,
            bodyBytes = bodyBytes.toIntOrNull() ?: 0,
            domain = domain.trim(),
        )
        val errors = config.validationErrors()
        if (errors.isNotEmpty()) {
            error = errors.joinToString("\n")
            status = null
            return
        }
        busy = true
        error = null
        status = null
        val created = HttpStressEngine(config) { snapshot ->
            main.post {
                stats = snapshot
                running = !snapshot.finished
            }
        }
        engine = created
        running = true
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { created.start() } }
                .onSuccess { status = context.getString(R.string.http_stress_running) }
                .onFailure { error = it.localizedMessage ?: it.javaClass.simpleName }
            busy = false
        }
    }

    fun stop() {
        val current = engine ?: return
        busy = true
        scope.launch {
            withContext(Dispatchers.IO) { current.stop() }
            engine = null
            running = false
            status = context.getString(R.string.http_stress_stopped)
            busy = false
        }
    }

    BlurHeaderBox(
        title = stringResource(R.string.http_stress_title),
        onBack = { navController.popBackStack() },
    ) { headerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = headerPadding + 12.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MaterialCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.http_stress_profile), fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        HttpStressProfile.entries.forEach { candidate ->
                            FilterChip(
                                selected = profile == candidate,
                                onClick = { profile = candidate },
                                label = { Text(stringResource(candidate.labelRes())) },
                            )
                        }
                    }
                    Text(stringResource(profile.descriptionRes()), style = MaterialTheme.typography.bodySmall)
                }
            }

            MaterialCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it.take(2_048) },
                        label = { Text(stringResource(R.string.http_stress_target)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (profile == HttpStressProfile.AMPLIFICATION) {
                        OutlinedTextField(
                            value = domain,
                            onValueChange = { domain = it.take(253) },
                            label = { Text(stringResource(R.string.http_stress_domain)) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = workers,
                            onValueChange = { workers = it.take(2).filter(Char::isDigit) },
                            label = { Text(stringResource(R.string.http_stress_workers)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = duration,
                            onValueChange = { duration = it.take(4).filter(Char::isDigit) },
                            label = { Text(stringResource(R.string.http_stress_duration)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = rate,
                            onValueChange = { rate = it.take(6).filter(Char::isDigit) },
                            label = { Text(stringResource(R.string.http_stress_rate)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = bodyBytes,
                            onValueChange = { bodyBytes = it.take(7).filter(Char::isDigit) },
                            label = { Text(stringResource(R.string.http_stress_body)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = ::start,
                    enabled = !busy && !running,
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.http_stress_start)) }
                OutlinedButton(
                    onClick = ::stop,
                    enabled = !busy && running,
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.http_stress_stop)) }
            }

            MaterialCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.http_stress_stats), fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.http_stress_stat_requests, stats.requests))
                    Text(stringResource(R.string.http_stress_stat_rate, stats.requestsPerSecond))
                    Text(stringResource(R.string.http_stress_stat_sent, stats.bytesSent))
                    Text(stringResource(R.string.http_stress_stat_received, stats.bytesReceived))
                    Text(stringResource(R.string.http_stress_stat_errors, stats.errors))
                    Text(stringResource(R.string.http_stress_stat_held, stats.heldConnections))
                    Text(stringResource(R.string.http_stress_stat_elapsed, stats.elapsedMs / 1_000))
                    stats.lastError?.let { Text(stringResource(R.string.http_stress_stat_error, it)) }
                }
            }

            status?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            Text(stringResource(R.string.http_stress_note), style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun HttpStressProfile.labelRes(): Int = when (this) {
    HttpStressProfile.HTTP_FLOOD -> R.string.http_stress_mode_flood
    HttpStressProfile.SLOWLORIS -> R.string.http_stress_mode_slowloris
    HttpStressProfile.SLOW_POST -> R.string.http_stress_mode_slow_post
    HttpStressProfile.VOLUMETRIC -> R.string.http_stress_mode_volumetric
    HttpStressProfile.AMPLIFICATION -> R.string.http_stress_mode_amplification
    HttpStressProfile.CDN_TSUNAMI -> R.string.http_stress_mode_cdn
}

private fun HttpStressProfile.descriptionRes(): Int = when (this) {
    HttpStressProfile.HTTP_FLOOD -> R.string.http_stress_mode_flood_body
    HttpStressProfile.SLOWLORIS -> R.string.http_stress_mode_slowloris_body
    HttpStressProfile.SLOW_POST -> R.string.http_stress_mode_slow_post_body
    HttpStressProfile.VOLUMETRIC -> R.string.http_stress_mode_volumetric_body
    HttpStressProfile.AMPLIFICATION -> R.string.http_stress_mode_amplification_body
    HttpStressProfile.CDN_TSUNAMI -> R.string.http_stress_mode_cdn_body
}
