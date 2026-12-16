package com.sourcegrabber.app.core

import com.google.gson.JsonParser

class GistClient(private val transport: HttpTransport, private val token: String? = null) {

    fun load(ref: SourceRef.Gist): SourceSnapshot {
        val json = transport.getText(
            "https://api.github.com/gists/${ref.gistId}",
            GitHubClient.apiHeaders(token),
        )
        val entries = parseFiles(json)
        if (entries.isEmpty()) throw SourceException("Gist trống hoặc không đọc được")
        return SourceSnapshot(
            displayName = "gist-" + ref.gistId.take(8),
            sourceUrl = ref.canonicalUrl(),
            entries = entries,
        )
    }

    fun fetchContent(entry: FileEntry): FileContent {
        val url = entry.sourceUrl ?: throw SourceException("Tệp không có địa chỉ tải")
        val bytes = transport.get(url, GitHubClient.apiHeaders(token))
        return FileContent(entry.copy(kind = TextUtils.detectKind(entry.path, bytes)), bytes)
    }

    private fun parseFiles(json: String): List<FileEntry> {
        val root = try {
            JsonParser.parseString(json)
        } catch (e: Exception) {
            throw SourceException("Không đọc được dữ liệu Gist", e)
        }
        if (!root.isJsonObject) throw SourceException("Gist trống hoặc không đọc được")
        val files = root.asJsonObject.get("files")
        if (files == null || !files.isJsonObject) {
            throw SourceException("Gist trống hoặc không đọc được")
        }
        val entries = mutableListOf<FileEntry>()
        for ((propertyName, value) in files.asJsonObject.entrySet()) {
            if (!value.isJsonObject) continue
            val obj = value.asJsonObject
            val filename = obj.get("filename")?.takeIf { it.isJsonPrimitive }
                ?.asString?.takeIf { it.isNotBlank() } ?: propertyName
            val size = obj.get("size")?.takeIf { it.isJsonPrimitive }?.let {
                try { it.asLong } catch (e: Exception) { -1L }
            } ?: -1L
            val rawUrl = obj.get("raw_url")?.takeIf { it.isJsonPrimitive }?.asString
            entries += FileEntry(
                path = filename,
                size = size,
                kind = TextUtils.kindForPath(filename),
                sourceUrl = rawUrl,
            )
        }
        return entries.sortedBy { it.path }
    }
}
