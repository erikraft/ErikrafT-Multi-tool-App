package com.erikraft.tool.documents

import android.content.Context
import com.chaquo.python.PyObject
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Thin Kotlin boundary over the Chaquopy module app/src/main/python/pdf_report.py.
 *
 * Every call crosses into CPython once, receives a JSON string back and turns it
 * into a typed result. Failures are values: a missing interpreter or a missing
 * reportlab never throws past this object, so the UI can fall back to the
 * built-in writer on its own terms.
 */
object PayloadReportPython {

    private const val MODULE = "pdf_report"

    data class EngineInfo(
        val available: Boolean,
        val version: String,
        val python: String,
        val error: String?,
    )

    data class Result(
        val ok: Boolean,
        val path: String?,
        val pages: Int,
        val bytes: Long,
        val error: String?,
    )

    data class BatchItem(
        val code: String,
        val title: String,
        val author: String,
        val payloadType: String,
        val language: String,
        val fileName: String,
    )

    data class BatchEntry(
        val ok: Boolean,
        val index: Int,
        val label: String,
        val path: String?,
        val error: String?,
    )

    data class BatchResult(
        val ok: Boolean,
        val created: Int,
        val failed: Int,
        val directory: String,
        val entries: List<BatchEntry>,
        val error: String?,
    )

    fun engineInfo(context: Context): EngineInfo = runCatching {
        val json = JSONObject(module(context).callAttr("engine_status").toString())
        EngineInfo(
            available = json.optBoolean("available"),
            version = json.optString("version"),
            python = json.optString("python"),
            error = json.optString("error").ifBlank { null },
        )
    }.getOrElse {
        EngineInfo(false, "", "", it.message ?: it.javaClass.simpleName)
    }

    fun generate(
        context: Context,
        code: String,
        title: String,
        author: String,
        payloadType: String,
        language: String,
        outputFile: File,
        obfuscate: Boolean,
        key: String,
    ): Result = runCatching {
        val json = JSONObject(
            module(context)
                .callAttr(
                    "generate_pdf",
                    code,
                    title,
                    author,
                    payloadType,
                    language,
                    outputFile.absolutePath,
                    obfuscate,
                    key,
                )
                .toString()
        )
        if (json.optBoolean("ok")) {
            Result(
                ok = true,
                path = json.optString("path").ifBlank { outputFile.absolutePath },
                pages = json.optInt("pages"),
                bytes = json.optLong("bytes"),
                error = null,
            )
        } else {
            Result(false, null, 0, 0L, json.optString("error").ifBlank { "reportlab generation failed." })
        }
    }.getOrElse {
        Result(false, null, 0, 0L, it.message ?: it.javaClass.simpleName)
    }

    fun generateBatch(context: Context, items: List<BatchItem>, outputDir: File): BatchResult = runCatching {
        val payload = JSONArray()
        items.forEach { item ->
            payload.put(
                JSONObject()
                    .put("code", item.code)
                    .put("title", item.title)
                    .put("author", item.author)
                    .put("payload_type", item.payloadType)
                    .put("language", item.language)
                    .put("file_name", item.fileName)
            )
        }
        val json = JSONObject(
            module(context)
                .callAttr("generate_pdf_batch", payload.toString(), outputDir.absolutePath)
                .toString()
        )
        val entries = ArrayList<BatchEntry>()
        val results = json.optJSONArray("results") ?: JSONArray()
        for (index in 0 until results.length()) {
            val entry = results.optJSONObject(index) ?: continue
            entries += BatchEntry(
                ok = entry.optBoolean("ok"),
                index = entry.optInt("index", index),
                label = entry.optString("label"),
                path = entry.optString("path").ifBlank { null },
                error = entry.optString("error").ifBlank { null },
            )
        }
        BatchResult(
            ok = json.optBoolean("ok"),
            created = json.optInt("created"),
            failed = json.optInt("failed"),
            directory = outputDir.absolutePath,
            entries = entries,
            error = json.optString("error").ifBlank { null },
        )
    }.getOrElse {
        BatchResult(false, 0, 0, outputDir.absolutePath, emptyList(), it.message ?: it.javaClass.simpleName)
    }

    @Synchronized
    private fun module(context: Context): PyObject {
        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(context.applicationContext))
        }
        return Python.getInstance().getModule(MODULE)
    }
}
