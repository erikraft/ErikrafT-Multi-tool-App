package com.erikraft.tool.badusb

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.MaterialCard
import com.erikraft.tool.R

/** Read-only browser for the DuckyScript payloads bundled under assets/bad_usb_scripts. */
@Composable
fun DuckyScriptScreen(navController: NavController) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var scripts by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var selected by remember { mutableStateOf<Pair<String, String>?>(null) }

    LaunchedEffect(Unit) {
        val names = runCatching {
            context.assets.list("bad_usb_scripts")?.toList().orEmpty()
        }.getOrDefault(emptyList())
            .filter { it.endsWith(".txt", ignoreCase = true) }
            .sorted()

        scripts = names.map { name ->
            val text = runCatching {
                context.assets.open("bad_usb_scripts/$name").bufferedReader().use { it.readText() }
            }.getOrDefault("")
            name to text
        }
    }

    BlurHeaderBox(
        title = stringResource(R.string.ducky_title),
        onBack = { navController.popBackStack() },
        accentColor = MaterialTheme.colorScheme.primary,
    ) { headerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .padding(top = headerPadding + 12.dp, bottom = 112.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = MaterialTheme.colorScheme.primary) {
                Text(stringResource(R.string.ducky_desc), style = MaterialTheme.typography.bodyMedium)
            }
            scripts.forEach { entry ->
                val (name, text) = entry
                MaterialCard(
                    modifier = Modifier.fillMaxWidth(),
                    containerType = "low",
                    onClick = { selected = entry },
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(name.removeSuffix(".txt"), fontWeight = FontWeight.SemiBold)
                        Text(
                            text.lineSequence().firstOrNull { it.isNotBlank() }?.take(120) ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    selected?.let { entry ->
        val (name, text) = entry
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(name) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(text, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(text))
                    selected = null
                }) { Text(stringResource(R.string.vault_copy)) }
            },
            dismissButton = {
                TextButton(onClick = { selected = null }) { Text(stringResource(R.string.common_close)) }
            },
        )
    }
}