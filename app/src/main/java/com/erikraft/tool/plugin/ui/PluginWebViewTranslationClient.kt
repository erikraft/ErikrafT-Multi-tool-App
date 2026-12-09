package com.erikraft.tool.plugin.ui

import android.content.Context
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONTokener
import java.util.Locale
import com.erikraft.tool.plugin.store.PluginTranslator

/**
 * Automatically translates visible page text in plugin WebViews to the app language.
 * No JavaScript bridge is exposed to page content.
 */
internal class PluginWebViewTranslationClient(
    context: Context,
    private val scope: CoroutineScope,
) : WebViewClient() {
    private val appContext = context.applicationContext
    private var translationJob: Job? = null
    private val targetLanguage = Locale.getDefault().language
        .takeIf { it in SUPPORTED_LANGUAGES }
        ?: "en"

    init {
        PluginTranslator.initialize(appContext)
    }

    override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
        translationJob?.cancel()
        super.onPageStarted(view, url, favicon)
    }

    override fun onPageFinished(view: WebView, url: String?) {
        super.onPageFinished(view, url)
        if (targetLanguage == "en") return
        translationJob?.cancel()
        translationJob = scope.launch {
            var emptyPasses = 0
            repeat(MAX_PASSES) {
                if (!view.isAttachedToWindow) return@launch
                val pending = evaluateForTextNodes(view) ?: emptyList()
                if (pending.isEmpty()) {
                    emptyPasses += 1
                    if (emptyPasses >= EMPTY_PASSES_TO_STOP) return@launch
                    delay(PASS_DELAY_MS)
                    return@repeat
                }
                emptyPasses = 0
                val translated = pending.map { item ->
                    async {
                        item.first to runCatching {
                            PluginTranslator.translate(item.second, targetLanguage)
                        }.getOrNull()
                    }
                }.awaitAll().filter { !it.second.isNullOrBlank() }
                if (translated.isNotEmpty()) {
                    applyTranslations(view, translated)
                }
                delay(AFTER_BATCH_DELAY_MS)
            }
        }
    }

    fun close() {
        translationJob?.cancel()
        translationJob = null
    }

    private suspend fun evaluateForTextNodes(view: WebView): List<Pair<Int, String>>? {
        val raw = evaluateJavascript(view, COLLECT_TEXT_SCRIPT) ?: return null
        val serialized = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull() ?: return null
        val array = runCatching { JSONArray(serialized) }.getOrNull() ?: return null
        return buildList {
            for (index in 0 until array.length()) {
                val pair = array.optJSONArray(index) ?: continue
                val id = pair.optInt(0, -1)
                val value = pair.optString(1).trim()
                if (id > 0 && value.length in 2..MAX_TEXT_LENGTH) add(id to value)
            }
        }
    }

    private suspend fun applyTranslations(view: WebView, translations: List<Pair<Int, String>>) {
        val pairs = JSONArray()
        translations.forEach { (id, value) ->
            pairs.put(JSONArray().put(id).put(value))
        }
        val script = APPLY_TRANSLATIONS_PREFIX + pairs.toString() + APPLY_TRANSLATIONS_SUFFIX
        evaluateJavascript(view, script)
    }

    private suspend fun evaluateJavascript(view: WebView, script: String): String? {
        return kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
            if (!view.isAttachedToWindow) {
                continuation.resume(null, onCancellation = null)
                return@suspendCancellableCoroutine
            }
            view.post {
                try {
                    view.evaluateJavascript(script) { value ->
                        if (continuation.isActive) continuation.resume(value, onCancellation = null)
                    }
                } catch (_: Throwable) {
                    if (continuation.isActive) continuation.resume(null, onCancellation = null)
                }
            }
        }
    }

    companion object {
        private val SUPPORTED_LANGUAGES = setOf("en", "pt", "ru")
        private const val MAX_TEXT_LENGTH = 800
        private const val MAX_BATCH_SIZE = 16
        private const val MAX_PASSES = 60
        private const val EMPTY_PASSES_TO_STOP = 3
        private const val PASS_DELAY_MS = 1_200L
        private const val AFTER_BATCH_DELAY_MS = 250L

        private val COLLECT_TEXT_SCRIPT = """
            (function() {
              const body = document.body;
              if (!body) return "[]";
              const state = window.__erikraftTranslationState ||
                (window.__erikraftTranslationState = { next: 1, nodes: new WeakMap(), byId: new Map() });
              const found = [];
              const walker = document.createTreeWalker(body, NodeFilter.SHOW_TEXT);
              let node;
              while ((node = walker.nextNode()) && found.length < $MAX_BATCH_SIZE) {
                const parent = node.parentElement;
                if (!parent || parent.closest(
                  'script,style,noscript,svg,canvas,code,pre,textarea,input,select,option,'
                  + '[contenteditable="true"],[data-erikraft-no-translate]'
                )) continue;
                const raw = node.nodeValue || '';
                const trimmed = raw.trim();
                if (trimmed.length < 2 || trimmed.length > $MAX_TEXT_LENGTH) continue;
                if (!/[A-Za-zÀ-ž\u0400-\u04FF]/.test(trimmed)) continue;
                const previous = state.nodes.get(node);
                if (previous && previous.source === raw) continue;
                const id = state.next++;
                state.nodes.set(node, { id: id, source: raw });
                state.byId.set(id, node);
                found.push([id, trimmed]);
              }
              return JSON.stringify(found);
            })();
        """.trimIndent()

        private const val APPLY_TRANSLATIONS_PREFIX = """
            (function(pairs) {
              const state = window.__erikraftTranslationState;
              if (!state) return;
              for (const pair of pairs) {
                const node = state.byId.get(pair[0]);
                if (!node || !node.isConnected) continue;
                const previous = state.nodes.get(node);
                if (!previous || node.nodeValue !== previous.source) continue;
                const raw = previous.source || '';
                const leading = raw.match(/^\s*/)?.[0] || '';
                const trailing = raw.match(/\s*$/)?.[0] || '';
                node.nodeValue = leading + pair[1] + trailing;
                state.nodes.set(node, { id: pair[0], source: node.nodeValue, translated: true });
                state.byId.delete(pair[0]);
              }
            })
            ("""
        private const val APPLY_TRANSLATIONS_SUFFIX = ");"
    }
}
