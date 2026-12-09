package com.erikraft.tool.textlab

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.MaterialCard
import com.erikraft.tool.R
import java.nio.charset.StandardCharsets

private enum class RenderPreset(val labelRes: Int) {
    ZWJ(R.string.textlab_preset_zwj),
    COMBINING(R.string.textlab_preset_combining),
    BIDI(R.string.textlab_preset_bidi),
    NUL(R.string.textlab_preset_nul),
    VARIATION(R.string.textlab_preset_variation),
}

/**
 * Renderer stress lab. Builds pathological Unicode strings locally so a message
 * renderer can be exercised on the device that owns it; nothing is sent from here.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TextLabScreen(navController: NavController) {
    val context = LocalContext.current
    val accent = MaterialTheme.colorScheme.primary
    var preset by remember { mutableStateOf(RenderPreset.ZWJ) }
    var repeats by remember { mutableIntStateOf(200) }
    var output by remember { mutableStateOf("") }
    var seed by remember { mutableStateOf("") }

    fun generate() {
        output = RenderTextFactory.build(preset, repeats, seed)
    }

    BlurHeaderBox(
        title = stringResource(R.string.textlab_title),
        onBack = { navController.popBackStack() },
        accentColor = accent,
    ) { headerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                top = headerPadding + 12.dp,
                bottom = 48.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = accent) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(R.string.textlab_intro),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            stringResource(R.string.textlab_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item {
                MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = accent) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            stringResource(R.string.textlab_preset),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            RenderPreset.entries.forEach { candidate ->
                                FilterChip(
                                    selected = preset == candidate,
                                    onClick = { preset = candidate },
                                    label = { Text(stringResource(candidate.labelRes)) },
                                )
                            }
                        }
                        OutlinedTextField(
                            value = seed,
                            onValueChange = { seed = it.take(64) },
                            label = { Text(stringResource(R.string.textlab_seed)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.textlab_repeats),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                repeats.toString(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = accent,
                            )
                        }
                        Slider(
                            value = repeats.toFloat(),
                            onValueChange = { repeats = it.toInt() },
                            valueRange = 1f..2000f,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { generate() },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(stringResource(R.string.textlab_generate))
                            }
                            OutlinedButton(
                                onClick = {
                                    if (output.isNotEmpty()) {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        clipboard.setPrimaryClip(ClipData.newPlainText("render-lab", output))
                                        Toast.makeText(context, R.string.textlab_copied, Toast.LENGTH_SHORT).show()
                                    }
                                },
                                enabled = output.isNotEmpty(),
                            ) {
                                Text(stringResource(R.string.textlab_copy))
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                if (output.isNotEmpty()) {
                                    val share = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, output)
                                    }
                                    context.startActivity(Intent.createChooser(share, null))
                                }
                            },
                            enabled = output.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.textlab_share))
                        }
                    }
                }
            }

            item {
                MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = accent) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(R.string.textlab_output),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        val stats = remember(output) {
                            val bytes = output.toByteArray(StandardCharsets.UTF_8).size
                            Triple(output.codePointCount(0, output.length), output.length, bytes)
                        }
                        Text(
                            stringResource(R.string.textlab_stats, stats.first, stats.second, stats.third),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = output,
                            onValueChange = {},
                            readOnly = true,
                            minLines = 6,
                            maxLines = 14,
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(2.dp))
                    }
                }
            }
        }
    }
}

private object RenderTextFactory {
    private const val MAX_CODE_UNITS = 200_000

    fun build(preset: RenderPreset, repeats: Int, seed: String): String {
        val count = repeats.coerceIn(1, 2000)
        val base = seed.ifBlank { "text" }
        val builder = StringBuilder()
        repeat(count) {
            if (builder.length > MAX_CODE_UNITS) return@repeat
            when (preset) {
                RenderPreset.ZWJ -> builder.append(
                    "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67\u200D\uD83D\uDC66\u200D",
                )
                RenderPreset.COMBINING -> builder.append("a").append("\u0300\u0301\u0302\u0303\u0304\u0308\u030A\u0327\u0334\u0335\u0336")
                RenderPreset.BIDI -> builder.append("\u202E").append(base).append("\u202C")
                RenderPreset.NUL -> builder.append(base).append('\u0000')
                RenderPreset.VARIATION -> builder.append("\u2764\uFE0F\uFE0F\uFE0F")
            }
        }
        return builder.toString()
    }
}
