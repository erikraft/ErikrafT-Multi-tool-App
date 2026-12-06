package com.erikraft.tool.inject

import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Locale
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class InjectionKind {
    SQLI,
    XSS,
}

data class InjectionOptions(
    val method: String = "GET",
    val url: String,
    val parameter: String = "q",
    val cookie: String = "",
    val includeTimeBased: Boolean = false,
)

data class InjectionProbe(
    val payload: String,
    val status: Int?,
    val elapsedMillis: Long,
    val bodyLength: Int,
    val reflectedRaw: Boolean,
    val reflectedEncoded: Boolean,
    val evidence: List<String>,
    val severity: String,
    val bodySnippet: String,
    val error: String? = null,
)

data class InjectionReport(
    val kind: InjectionKind,
    val target: String,
    val parameter: String,
    val baselineStatus: Int?,
    val baselineLength: Int,
    val csp: String?,
    val probes: List<InjectionProbe>,
    val summary: String,
    val findings: Int,
)

object WebInjectionEngine {
    private val SQL_ERRORS = listOf(
        "you have an error in your sql syntax",
        "warning: mysql",
        "unclosed quotation mark",
        "quoted string not properly terminated",
        "sqlstate",
        "ora-",
        "postgresql",
        "pg_query",
        "sqlite error",
        "sqlite3",
        "syntax error at or near",
        "odbc sql server driver",
        "microsoft ole db provider",
        "division by zero",
        "unknown column",
    )

    private val HTML_ENCODED = listOf("&lt;", "&gt;", "&quot;", "&#x3c;", "&#60;", "&amp;lt;")

    private val TRUST_ALL: SSLContext by lazy {
        val manager = object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        }
        SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(manager), SecureRandom())
        }
    }

    suspend fun run(options: InjectionOptions, kind: InjectionKind): InjectionReport =
        withContext(Dispatchers.IO) {
            val baselineValue = if (kind == InjectionKind.SQLI) "erikraft_baseline" else "erikraft_baseline"
            val baseline = execute(options, baselineValue)
            val csp = baseline.headers["content-security-policy"]
            val probes = ArrayList<InjectionProbe>()
            val payloads = when (kind) {
                InjectionKind.SQLI -> buildList {
                    add("'")
                    add("\"")
                    add("' OR 1=1 -- ")
                    add("1' OR '1'='1")
                    add("' UNION SELECT NULL,NULL,NULL -- ")
                    add("1 AND 1=1")
                    add("1 AND 1=2")
                    if (options.includeTimeBased) add("' AND SLEEP(3) -- ")
                }
                InjectionKind.XSS -> listOf(
                    "<script>alert('Hacked')</script>",
                    "<img src=x onerror=alert(1)>",
                    "\"><svg/onload=alert(1)>",
                    "javascript:alert(1)",
                )
            }

            for (payload in payloads) {
                val response = execute(options, payload)
                val probe = analyze(kind, payload, response, baseline, csp, options)
                probes += probe
            }
            val findings = probes.count { it.severity == "HIGH" || it.severity == "MEDIUM" }
            val summary = buildSummary(kind, probes, findings)
            InjectionReport(
                kind = kind,
                target = options.url,
                parameter = options.parameter,
                baselineStatus = baseline.status,
                baselineLength = baseline.body.length,
                csp = csp,
                probes = probes,
                summary = summary,
                findings = findings,
            )
        }

    private fun analyze(
        kind: InjectionKind,
        payload: String,
        response: HttpResult,
        baseline: HttpResult,
        csp: String?,
        options: InjectionOptions,
    ): InjectionProbe {
        val evidence = ArrayList<String>()
        val body = response.body
        val raw = body.contains(payload, ignoreCase = false)
        val encoded = HTML_ENCODED.any { body.contains(it, ignoreCase = true) } && !raw
        var severity = "INFO"
        val lowered = body.lowercase(Locale.US)

        if (response.error != null) {
            evidence += "erro de rede: ${response.error}"
            return InjectionProbe(
                payload = payload,
                status = response.status,
                elapsedMillis = response.elapsedMillis,
                bodyLength = body.length,
                reflectedRaw = raw,
                reflectedEncoded = encoded,
                evidence = evidence,
                severity = "INFO",
                bodySnippet = snippet(body),
                error = response.error,
            )
        }

        when (kind) {
            InjectionKind.SQLI -> {
                val sqlError = SQL_ERRORS.firstOrNull { lowered.contains(it) }
                if (sqlError != null) {
                    evidence += "assinatura de erro SQL: $sqlError"
                    severity = "HIGH"
                }
                if (payload.contains("SLEEP", true) && response.elapsedMillis >= 2_500) {
                    evidence += "atraso de ${response.elapsedMillis} ms compatível com time-based blind"
                    severity = "HIGH"
                }
                if (payload.contains("UNION", true) && (response.status == 200 || response.status == 500)) {
                    if (raw) evidence += "payload UNION refletido na resposta"
                    if (response.body.length > baseline.body.length + 20) {
                        evidence += "resposta cresceu ${response.body.length - baseline.body.length} bytes"
                        if (severity == "INFO") severity = "MEDIUM"
                    }
                }
                if (payload == "' OR 1=1 -- " && (response.status != baseline.status || kotlin.math.abs(response.body.length - baseline.body.length) > 20)) {
                    evidence += "comportamento diferente do baseline (${baseline.status}/${baseline.body.length} → ${response.status}/${response.body.length})"
                    if (severity == "INFO") severity = "MEDIUM"
                }
                if (raw && severity == "INFO") {
                    evidence += "payload refletido sem escape"
                    severity = "LOW"
                }
            }
            InjectionKind.XSS -> {
                if (raw) {
                    val context = contextOf(body, payload)
                    evidence += "payload refletido cru no contexto: $context"
                    if (context == "script" || context == "comment") {
                        evidence += "contexto não executável direto; requer quebra de contexto"
                        severity = "MEDIUM"
                    } else {
                        severity = "HIGH"
                    }
                    if (context == "attribute") {
                        evidence += "contexto de atributo: payload pode precisar de quebra de aspas"
                    }
                } else if (encoded) {
                    evidence += "payload refletido, mas codificado em HTML"
                    severity = "LOW"
                }
                if (payload.startsWith("javascript:", true) && raw) {
                    evidence += "URL javascript: refletida; só executa se virar href"
                    severity = "MEDIUM"
                }
                if (csp != null && raw) {
                    evidence += "CSP presente: ${csp.take(120)}"
                } else if (csp == null && raw) {
                    evidence += "sem Content-Security-Policy"
                }
            }
        }

        if (severity == "INFO" && response.status != baseline.status) {
            evidence += "status mudou de ${baseline.status} para ${response.status}"
        }

        return InjectionProbe(
            payload = payload,
            status = response.status,
            elapsedMillis = response.elapsedMillis,
            bodyLength = body.length,
            reflectedRaw = raw,
            reflectedEncoded = encoded,
            evidence = evidence,
            severity = severity,
            bodySnippet = snippet(body),
        )
    }

    private fun buildSummary(kind: InjectionKind, probes: List<InjectionProbe>, findings: Int): String {
        if (findings == 0) {
            return when (kind) {
                InjectionKind.SQLI -> "Nenhum sinal claro de SQLi. Teste outros parâmetros, métodos e cabeçalhos."
                InjectionKind.XSS -> "Nenhuma reflexão executável encontrada. Verifique DOM XSS manualmente."
            }
        }
        val high = probes.count { it.severity == "HIGH" }
        return when (kind) {
            InjectionKind.SQLI -> "Possível SQL injection: $high payload(s) com sinal alto. Valide manualmente no alvo autorizado."
            InjectionKind.XSS -> "Reflexão executável detectada em $high payload(s). A execução depende do contexto e do navegador."
        }
    }

    private fun contextOf(body: String, payload: String): String {
        val index = body.indexOf(payload)
        if (index < 0) return "desconhecido"
        val before = body.substring(maxOf(0, index - 80), index).lowercase(Locale.US)
        return when {
            before.lastIndexOf("<script") > before.lastIndexOf("</script") -> "script"
            before.lastIndexOf("<!--") > before.lastIndexOf("-->") -> "comment"
            before.lastIndexOf("=\"") > before.lastIndexOf("\"") ||
                before.lastIndexOf("='") > before.lastIndexOf("'") -> "attribute"
            else -> "html"
        }
    }

    private fun snippet(body: String): String {
        val text = body.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()
        return text.take(260)
    }

    private fun execute(options: InjectionOptions, value: String): HttpResult {
        val started = System.currentTimeMillis()
        var connection: HttpURLConnection? = null
        return try {
            val encoded = URLEncoder.encode(value, Charsets.UTF_8.name())
            val method = options.method.uppercase(Locale.US)
            val url = if (method == "POST") options.url else buildUrl(options.url, options.parameter, encoded)
            connection = URL(url).openConnection() as HttpURLConnection
            connection.requestMethod = method
            connection.connectTimeout = 12_000
            connection.readTimeout = 15_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", "ErikrafT-Multi-tool-Lab/1.0")
            connection.setRequestProperty("Accept", "*/*")
            if (options.cookie.isNotBlank()) {
                connection.setRequestProperty("Cookie", options.cookie)
            }
            if (connection is HttpsURLConnection) {
                connection.sslSocketFactory = TRUST_ALL.socketFactory
                connection.hostnameVerifier = HostnameVerifier { _, _ -> true }
            }
            if (method == "POST") {
                val body = "${URLEncoder.encode(options.parameter, Charsets.UTF_8.name())}=$encoded"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val headers = HashMap<String, String>()
            connection.headerFields.forEach { (key, values) ->
                if (key != null && values != null && values.isNotEmpty()) {
                    headers[key.lowercase(Locale.US)] = values.joinToString(", ")
                }
            }
            val stream = if (status >= 400) connection.errorStream else connection.inputStream
            val body = stream?.use { input ->
                val buffer = ByteArray(8192)
                val out = java.io.ByteArrayOutputStream()
                while (out.size() < 1_000_000) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    out.write(buffer, 0, read)
                }
                out.toByteArray().toString(Charsets.UTF_8)
            }.orEmpty()
            HttpResult(
                status = status,
                headers = headers,
                body = body,
                elapsedMillis = System.currentTimeMillis() - started,
            )
        } catch (err: Exception) {
            HttpResult(
                status = null,
                headers = emptyMap(),
                body = "",
                elapsedMillis = System.currentTimeMillis() - started,
                error = err.message ?: err.javaClass.simpleName,
            )
        } finally {
            connection?.disconnect()
        }
    }

    private fun buildUrl(base: String, parameter: String, encodedValue: String): String {
        val uri = runCatching { URI(base.trim()) }.getOrNull()
            ?: return appendQuery(base, parameter, encodedValue)
        val query = uri.rawQuery
        val replacement = "${URLEncoder.encode(parameter, Charsets.UTF_8.name())}=$encodedValue"
        val newQuery = if (query.isNullOrBlank()) {
            replacement
        } else {
            val parts = query.split('&').map { part ->
                if (part.substringBefore('=') == parameter) replacement else part
            }.toMutableList()
            if (parts.none { it.substringBefore('=') == parameter }) parts += replacement
            parts.joinToString("&")
        }
        val scheme = uri.scheme ?: return appendQuery(base, parameter, encodedValue)
        val authority = uri.rawAuthority ?: return appendQuery(base, parameter, encodedValue)
        val path = uri.rawPath?.ifBlank { "/" } ?: "/"
        return "$scheme://$authority$path?$newQuery"
    }

    private fun appendQuery(base: String, parameter: String, encodedValue: String): String {
        val separator = if (base.contains('?')) "&" else "?"
        return "$base$separator${URLEncoder.encode(parameter, Charsets.UTF_8.name())}=$encodedValue"
    }

    private data class HttpResult(
        val status: Int?,
        val headers: Map<String, String>,
        val body: String,
        val elapsedMillis: Long,
        val error: String? = null,
    )
}
