package com.sourcegrabber.app.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.sourcegrabber.app.core.FileEntry
import com.sourcegrabber.app.core.SourceException
import com.sourcegrabber.app.core.SourceLoader
import com.sourcegrabber.app.core.SourceRef
import com.sourcegrabber.app.core.SourceSnapshot
import com.google.gson.JsonObject
import com.sourcegrabber.app.core.TextUtils
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Streaming ZIP export: files are downloaded one at a time and written straight
 * into the archive, so a whole repository never sits in memory at once.
 * Call from Dispatchers.IO.
 */
object Exporter {

    data class ExportResult(val file: File, val written: Int, val failed: Int)

    private const val MAX_EXPORT_ENTRIES = 50_000
    private const val MAX_EXPORT_BYTES = 2L * 1024 * 1024 * 1024

    private fun pruneExports(context: Context) {
        try {
            val dir = File(context.cacheDir, "exports")
            val cutoff = System.currentTimeMillis() - 24L * 60 * 60 * 1000
            dir.listFiles()?.forEach { f ->
                if (f.isFile && f.lastModified() < cutoff) runCatching { f.delete() }
            }
        } catch (e: Exception) {
            // Best effort only.
        }
    }

    fun buildZip(
        context: Context,
        ref: SourceRef,
        snapshot: SourceSnapshot,
        loader: SourceLoader,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
        onFile: (String) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): ExportResult {
        pruneExports(context)
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val unique = "${System.currentTimeMillis() % 100_000_000}${java.util.UUID.randomUUID().toString().take(4)}"
        val outFile = File(dir, safeBaseName(snapshot.displayName) + "-" + unique + ".zip")
        val usedNames = mutableSetOf<String>()
        usedNames += "manifest.json"
        var written = 0
        var failures = 0
        var totalBytes = 0L
        try {
        ZipOutputStream(FileOutputStream(outFile), StandardCharsets.UTF_8).use { zip ->
            val exportedAt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
                .apply { timeZone = TimeZone.getTimeZone("UTC") }
                .format(java.util.Date())
            val manifest = JsonObject().apply {
                addProperty("app", "SourceGrabber")
                addProperty("sourceUrl", snapshot.sourceUrl)
                addProperty("displayName", snapshot.displayName)
                addProperty("exportedAt", exportedAt)
                addProperty("fileCount", snapshot.entries.size)
            }
            zip.putNextEntry(ZipEntry("manifest.json").apply {
                time = System.currentTimeMillis()
            })
            zip.write(manifest.toString().toByteArray(StandardCharsets.UTF_8))
            zip.closeEntry()
            snapshot.entries.forEachIndexed { index, entry ->
                if (isCancelled()) throw kotlinx.coroutines.CancellationException("Đã hủy xuất ZIP")
                if (index >= MAX_EXPORT_ENTRIES) throw SourceException("Quá nhiều tệp để xuất ZIP")
                onProgress(index, snapshot.entries.size)
                onFile(entry.path)
                try {
                    val content = loader.fetchContent(ref, entry)
                    if (totalBytes + content.bytes.size > MAX_EXPORT_BYTES) throw SourceException("ZIP vượt quá 2 GB")
                    val sanitized = TextUtils.sanitizeZipPath(entry.path)
                    if (sanitized == null) {
                        failures++
                        return@forEachIndexed
                    }
                    val name = uniqueName(sanitized, usedNames)
                    zip.putNextEntry(ZipEntry(name).apply {
                        time = System.currentTimeMillis()
                    })
                    zip.write(content.bytes)
                    zip.closeEntry()
                    totalBytes += content.bytes.size
                    written++
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (e is SourceException && (e.message == "Quá nhiều tệp để xuất ZIP" || e.message == "ZIP vượt quá 2 GB")) throw e
                    if (e is SourceException && written == 0 && index == snapshot.entries.lastIndex) throw e
                    failures++
                }
            }
            onProgress(snapshot.entries.size, snapshot.entries.size)
        }
        } catch (e: kotlinx.coroutines.CancellationException) {
            runCatching { outFile.delete() }
            throw e
        } catch (e: Exception) {
            runCatching { outFile.delete() }
            throw e
        }
        if (written == 0) {
            outFile.delete()
            throw SourceException("Không tải được tệp nào trong gói nguồn ($failures lỗi)")
        }
        return ExportResult(outFile, written, failures)
    }

    /** Saves [file] into Downloads/SourceGrabber via MediaStore (no permission needed on API 29+). */
    fun saveToDownloads(context: Context, file: File, mimeType: String): String {
        val name = file.name
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/SourceGrabber")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw SourceException("Không mở được thư mục Downloads")
            try {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    file.inputStream().use { it.copyTo(out) }
                } ?: throw SourceException("Không ghi được file vào Downloads")
                val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                context.contentResolver.update(uri, done, null, null)
                runCatching { file.delete() }
            } catch (e: Exception) {
                context.contentResolver.delete(uri, null, null)
                throw e
            }
            return "Downloads/SourceGrabber/$name"
        }
        val externalDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: throw SourceException("Không truy cập được bộ nhớ trong")
        val dir = File(externalDir, "SourceGrabber")
            .apply { mkdirs() }
        val dest = File(dir, name)
        file.inputStream().use { input -> dest.outputStream().use { input.copyTo(it) } }
        context.sendBroadcast(Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE, Uri.fromFile(dest)))
        return dest.path
    }

    /** Convenience: save raw bytes (single downloaded file) to Downloads. */
    fun saveBytesToDownloads(context: Context, fileName: String, bytes: ByteArray, mimeType: String): String {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val tmp = File(dir, safeFileName(fileName))
        tmp.writeBytes(bytes)
        val result = saveToDownloads(context, tmp, mimeType)
        runCatching { tmp.delete() }
        return result
    }

    fun shareFile(context: Context, file: File, mimeType: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Chia sẻ ${file.name}"))
    }

    fun shareBytes(context: Context, fileName: String, bytes: ByteArray, mimeType: String) {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, safeFileName(fileName))
        file.writeBytes(bytes)
        shareFile(context, file, mimeType)
    }

    fun shareText(context: Context, text: String, subject: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, subject))
    }

    fun mimeFor(entry: FileEntry): String = when (TextUtils.extension(entry.path)) {
        "zip" -> "application/zip"
        "pdf" -> "application/pdf"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "svg" -> "image/svg+xml"
        "json" -> "application/json"
        "md" -> "text/markdown"
        "html", "htm" -> "text/html"
        "css" -> "text/css"
        "js", "mjs" -> "application/javascript"
        else -> if (entry.kind.name == "BINARY") "application/octet-stream" else "text/plain"
    }

    private fun sanitizeDisplayName(name: String): String {
        val sb = StringBuilder()
        var lastUnderscore = false
        for (ch in name) {
            val keep = ch.isLetterOrDigit() || ch == '.' || ch == '_' || ch == '-'
            // Also covers forbidden / \ : * ? " < > | and control chars via else branch.
            if (keep && !ch.isISOControl()) {
                if (ch == '_') {
                    if (!lastUnderscore) sb.append(ch)
                    lastUnderscore = true
                } else {
                    sb.append(ch)
                    lastUnderscore = false
                }
            } else {
                if (!lastUnderscore) sb.append('_')
                lastUnderscore = true
            }
        }
        return sb.toString().trim(' ', '.', '_').trimEnd(' ', '.', '_')
    }

    private fun safeBaseName(name: String): String {
        val result = sanitizeDisplayName(name.substringBeforeLast('.', name))
        // Preserve old behaviour for names without extension handling above,
        // but keep Unicode letters instead of mangling them to '_'.
        return result.ifBlank { "source" }
    }

    private fun safeFileName(name: String): String =
        sanitizeDisplayName(name).ifBlank { "source" }

    private fun uniqueName(name: String, used: MutableSet<String>): String {
        if (used.add(name)) return name
        val dot = name.lastIndexOf('.')
        val stem = if (dot > name.lastIndexOf('/')) name.substring(0, dot) else name
        val suffix = if (dot > name.lastIndexOf('/')) name.substring(dot) else ""
        var i = 1
        var candidate: String
        do {
            candidate = "${stem}_$i$suffix"
            i++
        } while (!used.add(candidate))
        return candidate
    }
}
