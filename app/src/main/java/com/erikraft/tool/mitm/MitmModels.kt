package com.erikraft.tool.mitm

import kotlinx.coroutines.CompletableDeferred

data class MitmHeader(val name: String, val value: String) {
    fun render(): String = "$name: $value"
}

data class CapturedFlow(
    val id: Long,
    val startedAtMillis: Long,
    val scheme: String,
    val method: String,
    val host: String,
    val port: Int,
    val path: String,
    val requestHeaders: List<MitmHeader>,
    val requestBody: String?,
    val status: Int? = null,
    val responseHeaders: List<MitmHeader> = emptyList(),
    val responseBody: String? = null,
    val error: String? = null,
    val durationMillis: Long? = null,
    val modified: Boolean = false,
    val dropped: Boolean = false,
) {
    val url: String
        get() {
            val defaultPort = (scheme == "https" && port == 443) || (scheme == "http" && port == 80)
            return "$scheme://$host${if (defaultPort) "" else ":$port"}$path"
        }

    val statusLabel: String
        get() = when {
            dropped -> "DROP"
            error != null -> "ERR"
            status != null -> status.toString()
            else -> "···"
        }
}

data class MitmRule(
    val id: Long,
    val name: String,
    val enabled: Boolean = true,
    val intercept: Boolean = false,
    val hostContains: String = "",
    val pathContains: String = "",
    val setHeaderName: String = "",
    val setHeaderValue: String = "",
    val removeHeaderName: String = "",
    val bodySearch: String = "",
    val bodyReplace: String = "",
) {
    fun matches(host: String, path: String): Boolean {
        if (!enabled) return false
        if (hostContains.isNotBlank() && !host.contains(hostContains, ignoreCase = true)) return false
        if (pathContains.isNotBlank() && !path.contains(pathContains, ignoreCase = true)) return false
        return true
    }
}

data class PendingIntercept(
    val flowId: Long,
    val method: String,
    val url: String,
    val headers: List<MitmHeader>,
    val body: String,
    val decision: CompletableDeferred<InterceptDecision?>,
)

data class InterceptDecision(
    val method: String,
    val path: String,
    val headers: List<MitmHeader>,
    val body: String,
    val drop: Boolean = false,
)

data class MitmUiState(
    val starting: Boolean = false,
    val running: Boolean = false,
    val port: Int = 8888,
    val interceptAll: Boolean = false,
    val caFingerprint: String? = null,
    val flows: List<CapturedFlow> = emptyList(),
    val pending: PendingIntercept? = null,
    val rules: List<MitmRule> = emptyList(),
    val logs: List<String> = emptyList(),
    val error: String? = null,
    val bytesIn: Long = 0,
    val bytesOut: Long = 0,
)
