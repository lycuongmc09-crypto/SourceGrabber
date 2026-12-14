package com.sourcegrabber.app.core

import com.google.gson.JsonParser

class GitHubClient(
    private val transport: HttpTransport,
    private val token: String? = null,
) {

    fun load(ref: SourceRef.GitHub): SourceSnapshot {
        val branch = ref.branch?.takeIf { it.isNotBlank() } ?: run {
            val json = transport.getText(
                "https://api.github.com/repos/${ref.owner}/${ref.repo}",
                apiHeaders(token),
            )
            parseDefaultBranch(json) ?: "main"
        }
        val json = transport.getText(
            "https://api.github.com/repos/${ref.owner}/${ref.repo}/git/trees/" +
                "${Urls.encodeSegment(branch)}?recursive=1",
            apiHeaders(token),
        )
        return SourceSnapshot(
            displayName = ref.repo,
            sourceUrl = ref.canonicalUrl(),
            entries = parseTreeJson(json, ref.owner, ref.repo, branch, ref.subPath),
            resolvedBranch = branch,
            truncated = parseTreeTruncated(json),
        )
    }

    fun loadFile(ref: SourceRef.GitHubFile): SourceSnapshot {
        val branch = ref.branch?.takeIf { it.isNotBlank() }
            ?: throw SourceException("Branch is required for a GitHub file reference")
        val entry = FileEntry(
            path = ref.path,
            size = -1L,
            kind = TextUtils.kindForPath(ref.path),
            sourceUrl = rawUrl(ref.owner, ref.repo, branch, ref.path),
        )
        return SourceSnapshot(
            displayName = ref.path.substringAfterLast('/'),
            sourceUrl = ref.canonicalUrl(),
            entries = listOf(entry),
            resolvedBranch = branch,
            truncated = false,
        )
    }

    fun fetchContent(
        owner: String,
        repo: String,
        branch: String,
        entry: FileEntry,
    ): FileContent {
        val url = entry.sourceUrl ?: rawUrl(owner, repo, branch, entry.path)
        val headers = if (token.isNullOrBlank()) {
            emptyMap()
        } else {
            mapOf("Authorization" to "Bearer $token")
        }
        val bytes = transport.get(url, headers)
        return FileContent(
            entry = entry.copy(kind = TextUtils.detectKind(entry.path, bytes)),
            bytes = bytes,
        )
    }

    companion object {

        fun apiHeaders(token: String?): Map<String, String> =
            if (token.isNullOrBlank()) {
                mapOf("Accept" to "application/vnd.github+json")
            } else {
                mapOf(
                    "Accept" to "application/vnd.github+json",
                    "Authorization" to "Bearer $token",
                )
            }

        fun parseDefaultBranch(json: String): String? = try {
            val root = JsonParser.parseString(json).asJsonObject
            val element = root.get("default_branch")
            if (element != null && element.isJsonPrimitive && element.asJsonPrimitive.isString) {
                element.asString.takeIf { it.isNotBlank() }
            } else {
                null
            }
        } catch (e: Exception) {
            null
        }

        fun parseTreeTruncated(json: String): Boolean = try {
            val root = JsonParser.parseString(json).asJsonObject
            val element = root.get("truncated")
            element != null && element.isJsonPrimitive && element.asJsonPrimitive.isBoolean &&
                element.asBoolean
        } catch (e: Exception) {
            false
        }

        fun parseTreeJson(
            json: String,
            owner: String,
            repo: String,
            branch: String,
            subPath: String = "",
        ): List<FileEntry> {
            val root = try {
                JsonParser.parseString(json).asJsonObject
            } catch (e: Exception) {
                return emptyList()
            }
            val tree = root.get("tree")?.takeIf { it.isJsonArray }?.asJsonArray
                ?: return emptyList()
            val prefix = subPath.trim('/').let { if (it.isBlank()) "" else "$it/" }
            val entries = mutableListOf<FileEntry>()
            for (element in tree) {
                if (!element.isJsonObject) continue
                val obj = element.asJsonObject
                if (obj.get("type")?.let { if (it.isJsonPrimitive) it.asString else null } != "blob") {
                    continue
                }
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
                val sizeElement = obj.get("size")
                val size = if (sizeElement != null && sizeElement.isJsonPrimitive &&
                    sizeElement.asJsonPrimitive.isNumber
                ) {
                    sizeElement.asLong
                } else {
                    -1L
                }
                entries += FileEntry(
                    path = path,
                    size = size,
                    kind = TextUtils.kindForPath(path),
                    sourceUrl = rawUrl(owner, repo, branch, fullPath),
                )
            }
            return entries
        }

        fun rawUrl(owner: String, repo: String, branch: String, path: String): String =
            "https://raw.githubusercontent.com/$owner/$repo/" +
                "${Urls.encodeSegment(branch)}/${Urls.encodePath(path)}"
    }
}
