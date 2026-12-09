package com.erikraft.tool.plugin.ui

import android.content.Context
import android.webkit.WebView
import android.webkit.WebViewClient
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
    initialTranslationEnabled: Boolean,
) : WebViewClient() {
    private val appContext = context.applicationContext
    private var translationJob: Job? = null
    private var activeView: WebView? = null
    private var translationEnabled = initialTranslationEnabled
    private val targetLanguage = Locale.getDefault().language
        .takeIf { it in SUPPORTED_LANGUAGES }
        ?: "en"

    init {
        PluginTranslator.initialize(appContext)
    }

    override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
        activeView = view
        translationJob?.cancel()
        translationJob = null
        super.onPageStarted(view, url, favicon)
    }

    override fun onPageFinished(view: WebView, url: String?) {
        super.onPageFinished(view, url)
        activeView = view
        startTranslation(view)
    }

    fun setTranslationEnabled(enabled: Boolean) {
        if (translationEnabled == enabled) return
        translationEnabled = enabled
        if (!enabled) {
            translationJob?.cancel()
            translationJob = null
        } else {
            activeView?.let(::startTranslation)
        }
    }

    private fun startTranslation(view: WebView) {
        if (!translationEnabled || targetLanguage == "en" || !view.isAttachedToWindow) return
        translationJob?.cancel()
        translationJob = scope.launch {
            while (translationEnabled && activeView === view && view.isAttachedToWindow) {
                val pending = evaluateForTextNodes(view).orEmpty()
                if (pending.isEmpty()) {
                    delay(PASS_DELAY_MS)
                    continue
                }
                val results = pending.map { item ->
                    async {
                        item.first to runCatching {
                            PluginTranslator.translate(item.second, targetLanguage)
                        }.getOrNull()
                    }
                }.awaitAll()
                val translated = results.mapNotNull { (id, value) ->
                    value?.takeIf { it.isNotBlank() }?.let { id to it }
                }
                val failedIds = results.filter { it.second.isNullOrBlank() }.map { it.first }
                if (failedIds.isNotEmpty()) releaseFailedTranslations(view, failedIds)
                if (translationEnabled && translated.isNotEmpty()) applyTranslations(view, translated)
                delay(AFTER_BATCH_DELAY_MS)
            }
        }
    }

    fun close() {
        translationJob?.cancel()
        translationJob = null
        activeView = null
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

    private suspend fun releaseFailedTranslations(view: WebView, ids: List<Int>) {
        if (ids.isEmpty()) return
        val payload = JSONArray()
        ids.forEach { id -> payload.put(id) }
        evaluateJavascript(view, RELEASE_FAILED_TRANSLATIONS_PREFIX + payload.toString() + RELEASE_FAILED_TRANSLATIONS_SUFFIX)
    }

    private suspend fun applyTranslations(view: WebView, translations: List<Pair<Int, String>>) {
        val pairs = JSONArray()
        translations.forEach { (id, value) -> pairs.put(JSONArray().put(id).put(value)) }
        val script = APPLY_TRANSLATIONS_PREFIX + pairs.toString() + APPLY_TRANSLATIONS_SUFFIX
        evaluateJavascript(view, script)
    }

    private suspend fun evaluateJavascript(view: WebView, script: String): String? {
        return kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
            if (!view.isAttachedToWindow) {
                continuation.resumeWith(Result.success(null))
                return@suspendCancellableCoroutine
            }
            val posted = view.post {
                try {
                    view.evaluateJavascript(script) { value ->
                        if (continuation.isActive) continuation.resumeWith(Result.success(value))
                    }
                } catch (_: Throwable) {
                    if (continuation.isActive) continuation.resumeWith(Result.success(null))
                }
            }
            if (!posted && continuation.isActive) {
                continuation.resumeWith(Result.success(null))
            }
        }
    }

    companion object {
        private val SUPPORTED_LANGUAGES = setOf("en", "pt", "ru")
        private const val MAX_TEXT_LENGTH = 800
        private const val MAX_BATCH_SIZE = 16
        private const val PASS_DELAY_MS = 1_200L
        private const val AFTER_BATCH_DELAY_MS = 250L
        // PluginTranslator suppresses retry attempts for 60 seconds after provider failures.
        private const val RETRY_BACKOFF_MS = 65_000L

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
                // Skip unrendered text before recording it, so it can be translated if shown later.
                let rendered = true;
                for (let element = parent; element; element = element.parentElement) {
                  if (element.hidden) {
                    rendered = false;
                    break;
                  }
                  const style = window.getComputedStyle(element);
                  if (style.display === 'none' || style.visibility === 'hidden' ||
                      style.visibility === 'collapse') {
                    rendered = false;
                    break;
                  }
                }
                // aria-hidden is not excluded by itself: visible content may still be rendered.
                if (!rendered) continue;
                const raw = node.nodeValue || '';
                const trimmed = raw.trim();
                if (trimmed.length < 2 || trimmed.length > $MAX_TEXT_LENGTH) continue;
                if (!/[A-Za-zÀ-žА-Яа-яЁё]/.test(trimmed)) continue;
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

        private const val RELEASE_FAILED_TRANSLATIONS_PREFIX = """
            (function(ids) {
              const state = window.__erikraftTranslationState;
              if (!state) return;
              for (const id of ids) {
                const node = state.byId.get(id);
                state.byId.delete(id);
                if (!node) continue;
                const previous = state.nodes.get(node);
                if (!previous || previous.id !== id) continue;
                const source = previous.source;
                window.setTimeout(function() {
                  const current = state.nodes.get(node);
                  if (current && current.id === id && current.source === source &&
                      node.nodeValue === source) {
                    state.nodes.delete(node);
                  }
                }, $RETRY_BACKOFF_MS);
              }
            })
            ("""
        private const val RELEASE_FAILED_TRANSLATIONS_SUFFIX = ");"

        private const val APPLY_TRANSLATIONS_PREFIX = """
            (function(pairs) {
              const state = window.__erikraftTranslationState;
              if (!state) return;
              for (const pair of pairs) {
                const id = pair[0];
                const node = state.byId.get(id);
                if (!node) {
                  state.byId.delete(id);
                  continue;
                }
                const previous = state.nodes.get(node);
                if (!node.isConnected) {
                  state.byId.delete(id);
                  if (previous && previous.id === id) state.nodes.delete(node);
                  continue;
                }
                if (!previous || previous.id !== id || node.nodeValue !== previous.source) {
                  state.byId.delete(id);
                  if (previous && previous.id === id) state.nodes.delete(node);
                  continue;
                }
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
