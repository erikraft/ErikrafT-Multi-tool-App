package com.erikraft.tool.plugin.ui

import android.content.Context
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.Collections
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

    private data class TextNodeBatch(
        val documentId: String,
        val nodes: List<Pair<Int, String>>,
    )

    private fun startTranslation(view: WebView) {
        if (!translationEnabled || targetLanguage == "en" || !view.isAttachedToWindow) return
        translationJob?.cancel()
        translationJob = scope.launch {
            while (translationEnabled && activeView === view && view.isAttachedToWindow) {
                val batch = evaluateForTextNodes(view)
                if (batch == null || batch.nodes.isEmpty()) {
                    delay(PASS_DELAY_MS)
                    continue
                }
                val completed = Collections.synchronizedMap(mutableMapOf<Int, String?>())
                val results = try {
                    batch.nodes.map { item ->
                        async {
                            val value = try {
                                PluginTranslator.translate(item.second, targetLanguage)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Throwable) {
                                null
                            }
                            completed[item.first] = value
                            item.first to value
                        }
                    }.awaitAll()
                } catch (cancelled: CancellationException) {
                    withContext(NonCancellable) {
                        if (activeView === view && view.isAttachedToWindow) {
                            val settled = synchronized(completed) { completed.toMap() }
                            val translated = settled.mapNotNull { (id, value) ->
                                value?.takeIf { it.isNotBlank() }?.let { id to it }
                            }
                            val unfinishedIds = batch.nodes.map { it.first }.filter {
                                settled[it].isNullOrBlank()
                            }
                            if (translated.isNotEmpty()) {
                                applyTranslations(view, batch.documentId, translated)
                            }
                            if (unfinishedIds.isNotEmpty()) {
                                releaseFailedTranslations(view, batch.documentId, unfinishedIds, immediate = true)
                            }
                        }
                    }
                    throw cancelled
                }
                val translated = results.mapNotNull { (id, value) ->
                    value?.takeIf { it.isNotBlank() }?.let { id to it }
                }
                val failedIds = results.filter { it.second.isNullOrBlank() }.map { it.first }
                if (failedIds.isNotEmpty()) {
                    releaseFailedTranslations(view, batch.documentId, failedIds)
                }
                if (translationEnabled && translated.isNotEmpty()) {
                    applyTranslations(view, batch.documentId, translated)
                }
                delay(AFTER_BATCH_DELAY_MS)
            }
        }
    }

    fun close() {
        translationJob?.cancel()
        translationJob = null
        activeView = null
    }

    private suspend fun evaluateForTextNodes(view: WebView): TextNodeBatch? {
        val raw = evaluateJavascript(view, COLLECT_TEXT_SCRIPT) ?: return null
        val serialized = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull() ?: return null
        val root = runCatching { JSONObject(serialized) }.getOrNull() ?: return null
        val documentId = root.optString("documentId").takeIf { it.isNotBlank() } ?: return null
        val array = root.optJSONArray("nodes") ?: return null
        val nodes = buildList {
            for (index in 0 until array.length()) {
                val pair = array.optJSONArray(index) ?: continue
                val id = pair.optInt(0, -1)
                val value = pair.optString(1).trim()
                if (id > 0 && value.length in 2..MAX_TEXT_LENGTH) add(id to value)
            }
        }
        return TextNodeBatch(documentId, nodes)
    }

    private suspend fun releaseFailedTranslations(
        view: WebView,
        documentId: String,
        ids: List<Int>,
        immediate: Boolean = false,
    ) {
        if (ids.isEmpty()) return
        val payload = JSONObject()
            .put("documentId", documentId)
            .put("immediate", immediate)
            .put("ids", JSONArray().apply { ids.forEach(::put) })
        evaluateJavascript(view, RELEASE_FAILED_TRANSLATIONS_PREFIX + payload.toString() + RELEASE_FAILED_TRANSLATIONS_SUFFIX)
    }

    private suspend fun applyTranslations(
        view: WebView,
        documentId: String,
        translations: List<Pair<Int, String>>,
    ) {
        val pairs = JSONArray()
        translations.forEach { (id, value) -> pairs.put(JSONArray().put(id).put(value)) }
        val payload = JSONObject().put("documentId", documentId).put("pairs", pairs)
        val script = APPLY_TRANSLATIONS_PREFIX + payload.toString() + APPLY_TRANSLATIONS_SUFFIX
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
              if (!state.documentId) {
                state.documentId = Math.random().toString(36).slice(2) + Date.now().toString(36);
              }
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
                  if (element.hidden || window.getComputedStyle(element).display === 'none') {
                    rendered = false;
                    break;
                  }
                }
                if (!rendered) continue;
                const visibility = window.getComputedStyle(parent).visibility;
                if (visibility === 'hidden' || visibility === 'collapse') continue;
                // aria-hidden is not excluded by itself: visible content may still be rendered.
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
              return JSON.stringify({ documentId: state.documentId, nodes: found });
            })();
        """.trimIndent()

        private const val RELEASE_FAILED_TRANSLATIONS_PREFIX = """
            (function(payload) {
              const state = window.__erikraftTranslationState;
              if (!state || state.documentId !== payload.documentId) return;
              for (const id of payload.ids) {
                const node = state.byId.get(id);
                state.byId.delete(id);
                if (!node) continue;
                const previous = state.nodes.get(node);
                if (!previous || previous.id !== id) continue;
                if (payload.immediate) {
                  state.nodes.delete(node);
                  continue;
                }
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
            (function(payload) {
              const state = window.__erikraftTranslationState;
              if (!state || state.documentId !== payload.documentId) return;
              for (const pair of payload.pairs) {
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
