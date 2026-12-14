package com.sourcegrabber.app.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class ZipClient(private val transport: HttpTransport) {

    // One-archive cache: without it, every entry view/export re-downloads the whole ZIP.
    @Volatile private var cachedUrl: String? = null
    @Volatile private var cachedBytes: ByteArray? = null

    private fun fetchBytes(url: String): ByteArray {
        if (cachedUrl == url) cachedBytes?.let { return it }
        val bytes = transport.get(url, maxBytes = MAX_ZIP_BYTES)
        cachedUrl = url
        cachedBytes = bytes
        return bytes
    }

    fun load(url: String, fileName: String): SourceSnapshot {
        val bytes = fetchBytes(url)
        return SourceSnapshot(
            displayName = if (fileName.endsWith(".zip", ignoreCase = true)) {
                fileName.dropLast(4).ifBlank { fileName }
            } else {
                fileName
            },
            sourceUrl = url,
            entries = readEntries(bytes),
        )
    }

    fun fetchContent(zipUrl: String, entry: FileEntry): FileContent {
        val bytes = fetchBytes(zipUrl)
        val data = extract(bytes, entry.path)
            ?: throw SourceException("Entry not found: ${entry.path}")
        return FileContent(entry.copy(kind = TextUtils.detectKind(entry.path, data)), data)
    }

    companion object {
        private const val MAX_ZIP_BYTES: Long = 100L * 1024 * 1024
        private const val MAX_ENTRY_BYTES: Long = 64L * 1024 * 1024
        private const val MAX_ENTRIES = 100_000

        fun readEntries(bytes: ByteArray): List<FileEntry> {
            val entries = mutableListOf<FileEntry>()
            val used = mutableSetOf<String>()
            ZipInputStream(ByteArrayInputStream(bytes), StandardCharsets.UTF_8).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (entries.size >= MAX_ENTRIES) {
                        throw SourceException("ZIP has too many entries (>$MAX_ENTRIES)")
                    }
                    if (!entry.isDirectory) {
                        val sanitized = TextUtils.sanitizeZipPath(entry.name)
                        if (sanitized != null) {
                            // Dedupe collisions (e.g. "./a.txt" vs "a.txt") so paths stay unique keys.
                            val path = uniquePath(sanitized, used)
                            entries += FileEntry(path, entry.size, TextUtils.kindForPath(path), null)
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
            return entries
        }

        fun extract(bytes: ByteArray, path: String): ByteArray? {
            val target = TextUtils.sanitizeZipPath(path) ?: path
            val used = mutableSetOf<String>()
            ZipInputStream(ByteArrayInputStream(bytes), StandardCharsets.UTF_8).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val sanitized = TextUtils.sanitizeZipPath(entry.name)
                        // Recompute the deduped assignment so suffixed duplicates extract correctly.
                        val assigned = sanitized?.let { uniquePath(it, used) }
                        if (sanitized != null && (assigned == path || sanitized == target)) {
                            val out = ByteArrayOutputStream()
                            val buffer = ByteArray(8192)
                            var total = 0L
                            var read = zip.read(buffer)
                            while (read != -1) {
                                total += read
                                if (total > MAX_ENTRY_BYTES) {
                                    throw SourceException("ZIP entry too large: ${entry.name}")
                                }
                                out.write(buffer, 0, read)
                                read = zip.read(buffer)
                            }
                            return out.toByteArray()
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
            return null
        }

        fun createZip(files: List<Pair<String, ByteArray>>, out: OutputStream) {
            val zip = ZipOutputStream(out, StandardCharsets.UTF_8)
            val used = mutableSetOf<String>()
            for ((name, bytes) in files) {
                val sanitized = TextUtils.sanitizeZipPath(name) ?: continue
                val unique = uniquePath(sanitized, used)
                zip.putNextEntry(ZipEntry(unique))
                zip.write(bytes)
                zip.closeEntry()
            }
            zip.finish()
        }

        private fun uniquePath(path: String, used: MutableSet<String>): String {
            if (used.add(path)) return path
            val slash = path.lastIndexOf('/')
            val dir = if (slash >= 0) path.substring(0, slash + 1) else ""
            val name = if (slash >= 0) path.substring(slash + 1) else path
            var n = 1
            while (true) {
                val candidate = dir + withSuffix(name, n)
                if (used.add(candidate)) return candidate
                n++
            }
        }

        private fun withSuffix(name: String, n: Int): String {
            val dot = name.lastIndexOf('.')
            return if (dot > 0) {
                name.substring(0, dot) + "_" + n + name.substring(dot)
            } else {
                name + "_" + n
            }
        }
    }
}
