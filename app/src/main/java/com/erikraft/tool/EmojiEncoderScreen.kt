package com.erikraft.tool

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController

private enum class EmojiEncoderMode { ENCODE, DECODE }

private const val MAX_SAVED_INPUT_LENGTH = 16_384

private val emojiInputSaver = Saver<String, String>(
    save = { it.take(MAX_SAVED_INPUT_LENGTH) },
    restore = { it.take(MAX_SAVED_INPUT_LENGTH) },
)

private val ENCODER_EMOJIS = listOf(
    "😀", "😂", "🥰", "😎", "🤔", "👍", "👎", "👏", "😅", "🤝", "🎉",
    "🎂", "🍕", "🌈", "🌞", "🌙", "🔥", "💯", "🚀", "👀", "💀", "🥹",
)
private val ENCODER_LETTERS = ('a'..'z').map(Char::toString)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EmojiEncoderScreen(navController: NavController) {
    val context = LocalContext.current
    val accent = MaterialTheme.colorScheme.primary
    var mode by rememberSaveable { mutableStateOf(EmojiEncoderMode.ENCODE) }
    var input by rememberSaveable(stateSaver = emojiInputSaver) { mutableStateOf("") }
    var selectedPrefix by rememberSaveable { mutableStateOf(ENCODER_EMOJIS.first()) }

    val output = remember(mode, input, selectedPrefix) {
        if (input.isEmpty()) {
            ""
        } else {
            runCatching {
                when (mode) {
                    EmojiEncoderMode.ENCODE -> EmojiCodec.encode(selectedPrefix, input)
                    EmojiEncoderMode.DECODE -> EmojiCodec.decode(input)
                }
            }.getOrDefault("")
        }
    }

    BlurHeaderBox(
        title = stringResource(R.string.emoji_encoder_title),
        onBack = { navController.popBackStack() },
        accentColor = accent,
    ) { headerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = headerPadding + 12.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = accent) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            stringResource(R.string.emoji_encoder_intro),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = mode == EmojiEncoderMode.ENCODE,
                                onClick = { mode = EmojiEncoderMode.ENCODE },
                                label = { Text(stringResource(R.string.emoji_encoder_mode_encode)) },
                            )
                            FilterChip(
                                selected = mode == EmojiEncoderMode.DECODE,
                                onClick = { mode = EmojiEncoderMode.DECODE },
                                label = { Text(stringResource(R.string.emoji_encoder_mode_decode)) },
                            )
                        }
                        OutlinedTextField(
                            value = input,
                            onValueChange = { value ->
                                if (value.length <= MAX_SAVED_INPUT_LENGTH) input = value
                            },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 3,
                            label = {
                                Text(
                                    stringResource(
                                        if (mode == EmojiEncoderMode.ENCODE) {
                                            R.string.emoji_encoder_input_encode_hint
                                        } else {
                                            R.string.emoji_encoder_input_decode_hint
                                        },
                                    ),
                                )
                            },
                        )
                    }
                }
            }

            item {
                MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = accent) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(R.string.emoji_encoder_pick_emoji),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ENCODER_EMOJIS.forEach { candidate ->
                                FilterChip(
                                    selected = selectedPrefix == candidate,
                                    onClick = { selectedPrefix = candidate },
                                    enabled = mode == EmojiEncoderMode.ENCODE,
                                    label = { Text(candidate) },
                                )
                            }
                        }
                        Text(
                            stringResource(R.string.emoji_encoder_pick_letter),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ENCODER_LETTERS.forEach { candidate ->
                                FilterChip(
                                    selected = selectedPrefix == candidate,
                                    onClick = { selectedPrefix = candidate },
                                    enabled = mode == EmojiEncoderMode.ENCODE,
                                    label = { Text(candidate) },
                                )
                            }
                        }
                    }
                }
            }

            item {
                MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = accent) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(R.string.emoji_encoder_output),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        OutlinedTextField(
                            value = output,
                            onValueChange = {},
                            modifier = Modifier.fillMaxWidth(),
                            readOnly = true,
                            minLines = 3,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    if (output.isNotEmpty()) {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        clipboard.setPrimaryClip(ClipData.newPlainText("emoji-encoder", output))
                                        Toast.makeText(context, R.string.emoji_encoder_copied, Toast.LENGTH_SHORT).show()
                                    }
                                },
                                enabled = output.isNotEmpty(),
                            ) {
                                Text(stringResource(R.string.emoji_encoder_copy))
                            }
                            OutlinedButton(
                                onClick = { input = "" },
                                enabled = input.isNotEmpty(),
                            ) {
                                Text(stringResource(R.string.emoji_encoder_clear))
                            }
                        }
                    }
                }
            }
        }
    }
}
