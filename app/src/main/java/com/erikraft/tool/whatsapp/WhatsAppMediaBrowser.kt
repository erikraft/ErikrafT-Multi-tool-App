package com.erikraft.tool.whatsapp

import android.content.Context
import android.os.Build
import android.os.Environment
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Real filesystem browser for the folders WhatsApp writes to.
 *
 * It understands both storage layouts:
 *  - scoped storage / Android 11+: `/storage/emulated/0/Android/media/<pkg>/<WhatsApp>/Media`;
 *  - legacy: `/storage/emulated/0/<WhatsApp>/Media`.
 *
 * All personal (`com.whatsapp`) and Business (`com.whatsapp.w4b`) roots are merged. Deleting an
 * item removes the actual file from the WhatsApp tree, so the space is freed immediately.
 */
enum class WaMediaCategory(val id: String, val folderName: String, val labelPt: String, val labelEn: String) {
    IMAGES("images", "WhatsApp Images", "Imagens", "Images"),
    STICKERS("stickers", "WhatsApp Stickers", "Figurinhas", "Stickers"),
    VIDEO("video", "WhatsApp Video", "Vídeos", "Video"),
    AUDIO("audio", "WhatsApp Audio", "Áudio", "Audio"),
    VOICE("voice", "WhatsApp Voice Notes", "Notas de voz", "Voice notes"),
    DOCUMENTS("documents", "WhatsApp Documents", "Documentos", "Documents"),
    GIFS("gifs", "WhatsApp Animated Gifs", "GIFs animados", "Animated GIFs"),
    ;

    fun label(language: String): String =
        if (language.startsWith("pt")) labelPt else labelEn
}

object WhatsAppMediaBrowser {

    data class Item(
        val name: String,
        val path: String,
        val sizeBytes: Long,
        val modifiedMillis: Long,
        val category: WaMediaCategory,
        val root: String,
    )

    data class DeleteResult(val deleted: Int, val freedBytes: Long, val failed: Int)

    private const val MAX_ITEMS_PER_CATEGORY = 4000L

    private fun whatsAppPackages(): List<String> = listOf("com.whatsapp", "com.whatsapp.w4b")

    private fun mediaFolder(pkg: String): String =
        if (pkg == "com.whatsapp.w4b") "WhatsApp Business" else "WhatsApp"

    fun roots(): List<File> {
        val storage = Environment.getExternalStorageDirectory()
        val candidates = mutableListOf<File>()
        whatsAppPackages().forEach { pkg ->
            val folder = mediaFolder(pkg)
            candidates += File(storage, "Android/media/$pkg/$folder/Media")
            candidates += File(storage, "$folder/Media")
        }
        return candidates.distinct().filter { it.isDirectory }
    }

    fun availableRootPaths(): List<String> = roots().map { it.absolutePath }

    fun scan(category: WaMediaCategory): List<Item> {
        val items = mutableListOf<Item>()
        roots().forEach { root ->
            val categoryDir = File(root, category.folderName)
            if (!categoryDir.isDirectory) return@forEach
            runCatching {
                categoryDir.walkTopDown()
                    .onEnter { dir -> !dir.name.startsWith(".") }
                    .filter { it.isFile && !it.name.startsWith(".") && it.length() > 0 }
                    .take(MAX_ITEMS_PER_CATEGORY.toInt())
                    .forEach { file ->
                        items += Item(
                            name = file.name,
                            path = file.absolutePath,
                            sizeBytes = file.length(),
                            modifiedMillis = file.lastModified(),
                            category = category,
                            root = root.absolutePath,
                        )
                    }
            }
        }
        return items.sortedByDescending { it.modifiedMillis }
    }

    fun scanAll(): Map<WaMediaCategory, List<Item>> =
        WaMediaCategory.entries.associateWith { scan(it) }

    fun delete(items: List<Item>): DeleteResult {
        var deleted = 0
        var freed = 0L
        var failed = 0
        items.forEach { item ->
            val file = File(item.path)
            val length = runCatching { file.length() }.getOrDefault(0L)
            val ok = runCatching { file.delete() }.getOrDefault(false)
            if (ok) {
                deleted++
                freed += length
            } else {
                failed++
            }
        }
        return DeleteResult(deleted, freed, failed)
    }

    fun deleteCategory(category: WaMediaCategory): DeleteResult = delete(scan(category))

    fun formatSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble() / 1024.0
        var index = 0
        while (value >= 1024.0 && index < units.lastIndex) {
            value /= 1024.0
            index++
        }
        return String.format(Locale.US, "%.1f %s", value, units[index])
    }

    fun formatDate(millis: Long): String =
        SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(millis))

    fun hasAccess(context: Context): Boolean = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> Environment.isExternalStorageManager()
        else -> android.content.pm.PackageManager.PERMISSION_GRANTED ==
            androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.READ_EXTERNAL_STORAGE,
            )
    }
}
