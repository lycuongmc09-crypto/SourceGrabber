package com.sourcegrabber.app.core

import com.google.gson.JsonParser
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

class GitLabClient(private val transport: HttpTransport) {

    fun load(ref: SourceRef.GitLab): SourceSnapshot {
        val branch = ref.branch?.takeIf { it.isNotBlank() } ?: resolveDefaultBranch(ref.host, ref.projectPath)
        val prefix = ref.subPath.trim('/').let { if (it.isBlank()) "" else "$it/" }
        val all = mutableListOf<FileEntry>()
        var truncated = false
        var page = 1
        while (true) {
            val url = "${origin(ref.host)}/api/v4/projects/${encodeProject(ref.projectPath)}" +
                "/repository/tree?recursive=true&ref=${Urls.encodeSegment(branch)}&per_page=100&page=$page"
            val json = transport.getText(url)
            val pageEntries = parseTreePage(json, ref.host, ref.projectPath, branch, prefix)
            val rawCount = try { JsonParser.parseString(json).asJsonArray.size() } catch (e: Exception) { pageEntries.size }
            all += pageEntries
            if (rawCount < PAGE_SIZE) break
            if (page >= MAX_PAGES || all.size >= MAX_ENTRIES) {
                truncated = true
                break
            }
            page++
        }
        if (all.isEmpty()) throw SourceException("Không đọc được dữ liệu GitLab: cây thư mục trống")
        all.sortBy { it.path }
        return SourceSnapshot(
            displayName = ref.projectPath.substringAfterLast('/'),
            sourceUrl = ref.copy(branch = branch).canonicalUrl(),
            entries = all,
            resolvedBranch = branch,
            resolvedSubPath = ref.subPath,
            truncated = truncated,
        )
    }

    fun loadFile(ref: SourceRef.GitLabFile): SourceSnapshot {
        val branch = ref.branch?.takeIf { it.isNotBlank() } ?: resolveDefaultBranch(ref.host, ref.projectPath)
        val entry = FileEntry(
            path = ref.path,
            size = -1L,
            kind = TextUtils.kindForPath(ref.path),
            sourceUrl = rawUrl(ref.host, ref.projectPath, branch, ref.path),
        )
        return SourceSnapshot(
            displayName = ref.path.substringAfterLast('/'),
            sourceUrl = SourceRef.GitLabFile(ref.host, ref.projectPath, branch, ref.path).canonicalUrl(),
            entries = listOf(entry),
            resolvedBranch = branch,
            truncated = false,
        )
    }

    fun fetchContent(
        host: String,
        projectPath: String,
        branch: String,
        entry: FileEntry,
    ): FileContent {
        val url = entry.sourceUrl ?: rawUrl(host, projectPath, branch, entry.path)
        val bytes = transport.get(url)
        return FileContent(
            entry = entry.copy(kind = TextUtils.detectKind(entry.path, bytes)),
            bytes = bytes,
        )
    }

    private fun resolveDefaultBranch(host: String, projectPath: String): String {
        val url = "${origin(host)}/api/v4/projects/${encodeProject(projectPath)}"
        val json = transport.getText(url)
        return parseDefaultBranch(json)
            ?: throw SourceException("Không đọc được dữ liệu GitLab: thiếu default_branch")
    }

    companion object {
        const val PAGE_SIZE = 100
        const val MAX_PAGES = 200
        const val MAX_ENTRIES = 100_000

        fun encodeProject(projectPath: String): String =
            URLEncoder.encode(projectPath, StandardCharsets.UTF_8.name()).replace("+", "%20")

        fun origin(host: String): String = when {
            host.startsWith("https://") || host.startsWith("http://") -> host.trimEnd('/')
            else -> "https://$host"
        }

        fun rawUrl(host: String, projectPath: String, branch: String, path: String): String =
            "${origin(host)}/$projectPath/-/raw/${Urls.encodeSegment(branch)}/${Urls.encodePath(path)}"

        fun parseDefaultBranch(json: String): String? {
            val root = try {
                JsonParser.parseString(json).asJsonObject
            } catch (e: Exception) {
                throw SourceException("Không đọc được dữ liệu GitLab", e)
            }
            val element = root.get("default_branch")
            return if (element != null && element.isJsonPrimitive && element.asJsonPrimitive.isString) {
                element.asString.takeIf { it.isNotBlank() }
            } else {
                null
            }
        }

        fun parseTreePage(
            json: String,
            host: String,
            projectPath: String,
            branch: String,
            prefix: String,
        ): List<FileEntry> {
            val root = try {
                JsonParser.parseString(json)
            } catch (e: Exception) {
                throw SourceException("Không đọc được dữ liệu GitLab", e)
            }
            if (!root.isJsonArray) throw SourceException("Không đọc được dữ liệu GitLab")
            val entries = mutableListOf<FileEntry>()
            for (element in root.asJsonArray) {
                if (!element.isJsonObject) continue
                val obj = element.asJsonObject
                val type = obj.get("type")?.let { if (it.isJsonPrimitive) it.asString else null }
                if (type != "blob") continue
                val fullPath = obj.get("path")
                    ?.let { if (it.isJsonPrimitive && it.asJsonPrimitive.isString) it.asString else null }
                    ?.takeIf { it.isNotBlank() }
                    ?: continue
                val path = if (prefix.isEmpty()) {
                    fullPath
                } else if (fullPath.startsWith(prefix)) {
                    fullPath.removePrefix(prefix)
                } else {
                    continue
                }
                if (path.isBlank()) continue
                entries += FileEntry(
                    path = path,
                    size = -1L,
                    kind = TextUtils.kindForPath(path),
                    sourceUrl = rawUrl(host, projectPath, branch, fullPath),
                )
            }
            return entries
        }
    }
}
