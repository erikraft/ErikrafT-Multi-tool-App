package com.erikraft.tool.tor

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.R

private data class OnionTarget(
    val label: String,
    val url: String,
    val searchPrefix: String?,
)

/**
 * Clearnet search engines that index .onion services. The old screen loaded a broken
 * `.onion` URL directly in the WebView; that did not work without a Tor proxy, so the
 * entry points are now the three indexed search engines below. Each one opens in the
 * embedded WebView and always offers "open externally".
 */
private val targets = listOf(
    OnionTarget("Onion Search Engine", "https://onionsearchengine.com/", "https://onionsearchengine.com/search.php?query="),
    OnionTarget("Onion.live", "https://onion.live/", "https://onion.live/search?q="),
    OnionTarget("Torry", "https://www.torry.io/", "https://www.torry.io/?s="),
)

private val TorPurple = androidx.compose.ui.graphics.Color(0xFF7D4698)

private fun targetUrl(target: OnionTarget, query: String): String {
    val trimmed = query.trim()
    return if (trimmed.isEmpty() || target.searchPrefix == null) {
        target.url
    } else {
        target.searchPrefix + Uri.encode(trimmed)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TorSearchScreen(navController: NavController) {
    val context = LocalContext.current
    val accent = MaterialTheme.colorScheme.primary
    var selected by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var progress by remember { mutableIntStateOf(0) }
    var failure by remember { mutableStateOf<String?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }

    fun openExternal(url: String) {
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (e: ActivityNotFoundException) {
            failure = "Nenhum navegador disponível. Instale o Tor Browser ou um navegador."
        }
    }

    BackHandler(enabled = webView?.canGoBack() == true) {
        webView?.goBack()
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.stopLoading()
            webView?.destroy()
            webView = null
        }
    }

    BlurHeaderBox(
        title = "Pesquisa .onion (Tor)",
        onBack = { navController.popBackStack() },
        accentColor = accent,
    ) { headerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = headerPadding + 8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                targets.forEachIndexed { index, target ->
                    FilterChip(
                        selected = selected == index,
                        onClick = {
                            selected = index
                            failure = null
                            webView?.loadUrl(targetUrl(target, query))
                        },
                        label = { Text(target.label) },
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("termo para pesquisar em .onion") },
                )
                Spacer(Modifier.padding(start = 8.dp))
                Button(
                    onClick = {
                        failure = null
                        webView?.loadUrl(targetUrl(targets[selected], query))
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TorPurple),
                ) {
                    Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.tor_search_desc))
                }
            }

            if (loading && progress > 0) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier.fillMaxWidth(),
                    color = TorPurple,
                )
            }

            failure?.let { message ->
                Text(
                    message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.tor_open_external_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { openExternal(targetUrl(targets[selected], query)) }) {
                    Icon(Icons.Filled.OpenInNew, contentDescription = stringResource(R.string.open_externally))
                }
            }

            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowContentAccess = true
                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                loading = true
                                failure = null
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                loading = false
                            }

                            override fun onReceivedError(view: WebView?, request: android.webkit.WebResourceRequest?, error: android.webkit.WebResourceError?) {
                                if (request?.isForMainFrame == true) {
                                    loading = false
                                    failure = "Falha ao carregar ${error?.description}. Use o botão de abrir externamente."
                                }
                            }

                            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                                val target = url ?: return false
                                return if (target.startsWith("http://") || target.startsWith("https://")) {
                                    false
                                } else {
                                    runCatching {
                                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
                                    }
                                    true
                                }
                            }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                progress = newProgress
                            }
                        }
                        webView = this
                        loadUrl(targetUrl(targets[selected], query))
                    }
                },
                update = { view -> webView = view },
            )
        }
    }
}
