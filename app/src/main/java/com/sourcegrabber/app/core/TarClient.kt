package com.sourcegrabber.app.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.zip.GZIPInputStream

class TarClient(private val transport: HttpTransport) {

    // One-archive cache: without it, every entry view/export re-downloads the whole TAR.
    @Volatile private var cachedUrl: String? = null
    @Volatile private var cachedBytes: ByteArray? = null

    private fun fetchBytes(url: String): ByteArray {
        if (cachedUrl == url) cachedBytes?.let { return it }
        val bytes = transport.get(url, maxBytes = MAX_ARCHIVE_BYTES)
        cachedUrl = url
        cachedBytes = bytes
        return bytes
    }

    fun load(url: String, fileName: String): SourceSnapshot {
        val parsed = parse(fetchBytes(url), url)
        return SourceSnapshot(
            displayName = displayName(fileName),
            sourceUrl = url,
            entries = parsed.map { it.first },
        )
    }

    fun fetchContent(url: String, entry: FileEntry): FileContent {
        val parsed = parse(fetchBytes(url), url)
        val target = TextUtils.sanitizeZipPath(entry.path) ?: entry.path
        val match = parsed.firstOrNull { it.first.path == entry.path || it.first.path == target }
            ?: throw SourceException("Entry not found: ${entry.path}")
        return FileContent(entry, match.second)
    }

    private fun displayName(fileName: String): String = when {
        fileName.endsWith(".tar.gz", ignoreCase = true) -> fileName.dropLast(7).ifBlank { fileName }
        fileName.endsWith(".tgz", ignoreCase = true) -> fileName.dropLast(4).ifBlank { fileName }
        fileName.endsWith(".tar", ignoreCase = true) -> fileName.dropLast(4).ifBlank { fileName }
        else -> fileName
    }

    companion object {
        private const val MAX_ARCHIVE_BYTES: Long = 100L * 1024 * 1024
        private const val MAX_ENTRY_BYTES: Long = 64L * 1024 * 1024
        private const val MAX_ENTRIES = 100_000
        private const val BLOCK = 512
        private const val INVALID = "Tệp tar không hợp lệ"

        private fun invalid(cause: Throwable? = null): SourceException =
            if (cause == null) SourceException(INVALID) else SourceException(INVALID, cause)

        /** Listing (entries only), mirroring ZipClient.readEntries. */
        fun readEntries(bytes: ByteArray, url: String = ""): List<FileEntry> =
            parse(bytes, url).map { it.first }

        fun extract(bytes: ByteArray, path: String, url: String = ""): ByteArray? {
            val target = TextUtils.sanitizeZipPath(path) ?: path
            return parse(bytes, url)
                .firstOrNull { it.first.path == path || it.first.path == target }
                ?.second
        }

        private fun parse(bytes: ByteArray, url: String): List<Pair<FileEntry, ByteArray>> {
            val data = decompressIfNeeded(bytes, url)
            if (data.size.toLong() > MAX_ARCHIVE_BYTES) {
                throw SourceException("Tệp tar quá lớn (>100 MB)")
            }
            return parseTar(data)
        }

        private fun decompressIfNeeded(bytes: ByteArray, url: String): ByteArray {
            val lower = url.lowercase()
            val gzByMagic = bytes.size >= 2 &&
                (bytes[0].toInt() and 0xFF) == 0x1F && (bytes[1].toInt() and 0xFF) == 0x8B
            val gzByName = lower.endsWith(".gz") || lower.endsWith(".tgz")
            if (!gzByMagic && !gzByName) return bytes
            try {
                val out = ByteArrayOutputStream()
                GZIPInputStream(ByteArrayInputStream(bytes)).use { gz ->
                    val buffer = ByteArray(8192)
                    var total = 0L
                    var read = gz.read(buffer)
                    while (read != -1) {
                        total += read
                        if (total > MAX_ARCHIVE_BYTES) {
                            throw SourceException("Tệp tar sau giải nén quá lớn (>100 MB)")
                        }
                        out.write(buffer, 0, read)
                        read = gz.read(buffer)
                    }
                }
                return out.toByteArray()
            } catch (e: SourceException) {
                throw e
            } catch (e: IOException) {
                throw invalid(e)
            }
        }

        private fun parseTar(data: ByteArray): List<Pair<FileEntry, ByteArray>> {
            val result = mutableListOf<Pair<FileEntry, ByteArray>>()
            val used = mutableSetOf<String>()
            var pos = 0
            var pendingLongName: String? = null
            var pendingPaxPath: String? = null
            var totalFileBytes = 0L

            while (pos < data.size) {
                val remaining = data.size - pos
                if (remaining < BLOCK) {
                    if (data.asSequence().drop(pos).all { it.toInt() == 0 }) break
                    throw invalid()
                }
                val headerStart = pos
                if ((0 until BLOCK).all { data[headerStart + it].toInt() == 0 }) break

                val rawName = stringField(data, headerStart, 0, 100)
                val size = parseOctal(data, headerStart + 124, 12)
                val type = data[headerStart + 156].toInt().toChar()
                val prefix = if (hasUstarMagic(data, headerStart)) {
                    stringField(data, headerStart, 345, 155)
                } else {
                    ""
                }
                val ustarName = if (prefix.isNotEmpty()) "$prefix/$rawName" else rawName

                val dataStart = headerStart + BLOCK
                if (size < 0 || size > Int.MAX_VALUE.toLong()) throw invalid()
                val padded = ((size + BLOCK - 1) / BLOCK) * BLOCK
                if (padded < 0 || dataStart.toLong() + padded > data.size.toLong()) throw invalid()
                val sizeInt = size.toInt()

                when (type) {
                    'L' -> {
                        pendingLongName = stringField(data, dataStart, 0, sizeInt).ifBlank { null }
                    }
                    'x' -> {
                        pendingPaxPath = parsePaxPath(data, dataStart, sizeInt) ?: pendingPaxPath
                    }
                    'g' -> Unit // global pax header: skip, applies to no single entry
                    '0', '\u0000' -> {
                        val effective = pendingPaxPath ?: pendingLongName ?: ustarName
                        pendingPaxPath = null
                        pendingLongName = null
                        if (size > MAX_ENTRY_BYTES) {
                            throw SourceException("Tệp trong tar quá lớn: $effective")
                        }
                        if (result.size >= MAX_ENTRIES) {
                            throw SourceException("TAR có quá nhiều mục (>$MAX_ENTRIES)")
                        }
                        totalFileBytes += size
                        if (totalFileBytes > MAX_ARCHIVE_BYTES) {
                            throw SourceException("Tệp tar quá lớn (>100 MB)")
                        }
                        val sanitized = TextUtils.sanitizeZipPath(effective)
                        if (sanitized != null) {
                            val content = data.copyOfRange(dataStart, dataStart + sizeInt)
                            val path = uniquePath(sanitized, used)
                            result += FileEntry(
                                path,
                                content.size.toLong(),
                                TextUtils.kindForPath(path),
                                null,
                            ) to content
                        }
                    }
                    else -> {
                        // Directories ('5'), symlinks/hardlinks ('1','2') and all others: skip.
                        pendingPaxPath = null
                        pendingLongName = null
                    }
                }
                pos = dataStart + padded.toInt()
            }
            return result
        }

        private fun hasUstarMagic(data: ByteArray, start: Int): Boolean {
            // "ustar\0" (POSIX) at 257, or "ustar " (old GNU) at 257.
            if (start + 262 > data.size) return false
            val magic = byteArrayOf(0x75, 0x73, 0x74, 0x61, 0x72) // "ustar"
            for (i in magic.indices) {
                if (data[start + 257 + i] != magic[i]) return false
            }
            val terminator = data[start + 262].toInt() and 0xFF
            return terminator == 0 || terminator == 0x20
        }

        private fun stringField(data: ByteArray, start: Int, offset: Int, length: Int): String {
            val from = start + offset
            val endExclusive = minOf(from + length, data.size)
            if (from >= data.size) return ""
            var end = from
            while (end < endExclusive && data[end].toInt() != 0) end++
            return String(data, from, end - from, StandardCharsets.UTF_8)
        }

        private fun parseOctal(data: ByteArray, start: Int, length: Int): Long {
            // Base-256 (binary) size encoding: high bit of first byte set (GNU tar for huge files).
            if (start < data.size && (data[start].toInt() and 0x80) != 0) {
                var value = 0L
                for (i in 0 until length) {
                    val idx = start + i
                    if (idx >= data.size) break
                    var b = data[idx].toLong() and 0xFFL
                    if (i == 0) b = b and 0x7FL
                    value = (value shl 8) or b
                    if (value < 0) throw invalid()
                }
                return value
            }
            var value = 0L
            var seenDigit = false
            for (i in 0 until length) {
                val idx = start + i
                if (idx >= data.size) break
                val b = data[idx].toInt() and 0xFF // unsigned: no signed-byte bugs
                if (b == 0 || b == 0x20) {
                    if (seenDigit) break else continue
                }
                if (b !in 0x30..0x37) throw invalid() // not an octal digit
                seenDigit = true
                value = value * 8 + (b - 0x30)
                if (value < 0) throw invalid()
            }
            return value
        }

        private fun parsePaxPath(data: ByteArray, start: Int, length: Int): String? {
            var offset = start
            val end = start + length
            while (offset < end) {
                var space = offset
                while (space < end && data[space].toInt() != 0x20) space++
                if (space >= end) break
                val recordLen = String(data, offset, space - offset, StandardCharsets.UTF_8)
                    .toIntOrNull() ?: break
                if (recordLen <= 0 || offset + recordLen > end) break
                val recordEnd = offset + recordLen
                val bodyStart = space + 1
                val bodyEnd = if (data[recordEnd - 1].toInt() == 0x0A) recordEnd - 1 else recordEnd
                val body = String(data, bodyStart, bodyEnd - bodyStart, StandardCharsets.UTF_8)
                val eq = body.indexOf('=')
                if (eq > 0 && body.substring(0, eq) == "path") {
                    return body.substring(eq + 1).ifBlank { null }
                }
                offset = recordEnd
            }
            return null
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
