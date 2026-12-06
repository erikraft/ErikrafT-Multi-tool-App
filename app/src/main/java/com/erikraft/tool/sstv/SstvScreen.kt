package com.erikraft.tool.sstv

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.navigation.NavController
import java.io.ByteArrayInputStream
import java.net.URLConnection

private const val SSTV_ORIGIN = "https://appassets.androidplatform.net"
private const val SSTV_BASE_URL = "$SSTV_ORIGIN/assets/sstv/index.html"

@Composable
fun SstvScreen(navController: NavController) {
    val context = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var fileCallback by remember { mutableStateOf<android.webkit.ValueCallback<Array<android.net.Uri>>?>(null) }
    var pendingPermission by remember { mutableStateOf<PermissionRequest?>(null) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        fileCallback?.onReceiveValue(uri?.let { arrayOf(it) })
        fileCallback = null
    }
    val microphonePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val request = pendingPermission
        pendingPermission = null
        if (granted && request != null) {
            request.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
        } else {
            request?.deny()
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { viewContext ->
            WebView(viewContext).apply {
                webView = this
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    mediaPlaybackRequiresUserGesture = false
                    allowFileAccess = false
                    allowContentAccess = false
                    javaScriptCanOpenWindowsAutomatically = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    safeBrowsingEnabled = true
                }
                isVerticalScrollBarEnabled = true
                webChromeClient = object : WebChromeClient() {
                    override fun onShowFileChooser(
                        webView: WebView?,
                        filePathCallback: android.webkit.ValueCallback<Array<android.net.Uri>>?,
                        fileChooserParams: FileChooserParams?,
                    ): Boolean {
                        fileCallback?.onReceiveValue(null)
                        fileCallback = filePathCallback
                        val accepted = fileChooserParams?.acceptTypes.orEmpty()
                            .flatMap { it.split(",") }
                            .map { it.trim().lowercase() }
                            .filter { it.isNotEmpty() }
                        val mimeTypes = when {
                            accepted.any { it.startsWith("image/") } -> arrayOf("image/*")
                            accepted.any { it.startsWith("audio/") } -> arrayOf("audio/*")
                            else -> arrayOf("*/*")
                        }
                        filePicker.launch(mimeTypes)
                        return true
                    }

                    override fun onPermissionRequest(request: PermissionRequest) {
                        val audioOnly = request.resources.isNotEmpty() &&
                            request.resources.all { it == PermissionRequest.RESOURCE_AUDIO_CAPTURE }
                        if (!audioOnly) {
                            request.deny()
                            return
                        }
                        if (ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO,
                            ) == PackageManager.PERMISSION_GRANTED
                        ) {
                            request.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
                        } else {
                            pendingPermission?.deny()
                            pendingPermission = request
                            microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }

                    override fun onPermissionRequestCanceled(request: PermissionRequest) {
                        if (pendingPermission === request) pendingPermission = null
                    }
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean {
                        val uri = request?.url ?: return true
                        return uri.scheme != "https" ||
                            uri.host != "appassets.androidplatform.net" ||
                            !uri.path.orEmpty().startsWith("/assets/sstv/")
                    }

                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse? {
                        val uri = request?.url ?: return forbiddenResponse()
                        if (uri.scheme != "https" || uri.host != "appassets.androidplatform.net") {
                            return forbiddenResponse()
                        }
                        val prefix = "/assets/sstv/"
                        val path = uri.path.orEmpty()
                        if (!path.startsWith(prefix)) return forbiddenResponse()
                        val relative = path.removePrefix(prefix)
                        if (
                            relative.isBlank() ||
                            relative.split('/').any { it == "." || it == ".." } ||
                            relative.contains('\\') ||
                            relative.contains('\u0000')
                        ) return notFoundResponse()
                        return try {
                            val stream = context.assets.open("sstv/$relative")
                            WebResourceResponse(
                                mimeTypeFor(relative),
                                if (relative.endsWith(".wasm")) null else "UTF-8",
                                stream,
                            )
                        } catch (_: Exception) {
                            notFoundResponse()
                        }
                    }
                }
                loadUrl(SSTV_BASE_URL)
            }
        },
        update = { existing -> if (webView !== existing) webView = existing },
    )

    BackHandler(enabled = true) {
        val current = webView
        if (current?.canGoBack() == true) current.goBack()
        else navController.popBackStack()
    }

    DisposableEffect(Unit) {
        onDispose {
            fileCallback?.onReceiveValue(null)
            fileCallback = null
            pendingPermission?.deny()
            pendingPermission = null
            webView?.apply {
                stopLoading()
                webChromeClient = null
                webViewClient = WebViewClient()
                destroy()
            }
            webView = null
        }
    }
}

private fun mimeTypeFor(path: String): String {
    val extension = path.substringAfterLast('.', "").lowercase()
    return when (extension) {
        "html" -> "text/html"
        "js", "mjs" -> "text/javascript"
        "css" -> "text/css"
        "json" -> "application/json"
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "wav" -> "audio/wav"
        "webm" -> "audio/webm"
        "wasm" -> "application/wasm"
        else -> URLConnection.guessContentTypeFromName(path) ?: "application/octet-stream"
    }
}

private fun forbiddenResponse() = WebResourceResponse(
    "text/plain",
    "UTF-8",
    403,
    "Blocked",
    emptyMap(),
    ByteArrayInputStream("Network access is disabled in the offline SSTV module.".toByteArray()),
)

private fun notFoundResponse() = WebResourceResponse(
    "text/plain",
    "UTF-8",
    404,
    "Not Found",
    emptyMap(),
    ByteArrayInputStream(ByteArray(0)),
)
