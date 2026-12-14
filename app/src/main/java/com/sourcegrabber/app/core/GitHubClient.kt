package com.sourcegrabber.app.core

import com.google.gson.JsonParser

class GitHubClient(
    private val transport: HttpTransport,
    private val token: String? = null,
) {

    fun load(ref: SourceRef.GitHub): SourceSnapshot {
        var subPath = ref.subPath
        var branch = ref.branch?.takeIf { it.isNotBlank() }
        if (branch != null) {
            // Branch names may contain '/': the URL split is ambiguous, so resolve the
            // longest prefix that is a real branch via the branches API.
            val full = (listOf(branch) + subPath.split('/').filter { it.isNotEmpty() })
                .joinToString("/")
            val resolved = splitBranchAndRest(full, requireRest = false) { candidate ->
                branchExists(ref.owner, ref.repo, candidate)
            } ?: throw SourceException("Branch not found for ${ref.owner}/${ref.repo}: $branch")
            branch = resolved.first
            subPath = resolved.second
        } else {
            val json = transport.getText(
                "https://api.github.com/repos/${ref.owner}/${ref.repo}",
                apiHeaders(token),
            )
            branch = parseDefaultBranch(json) ?: "main"
        }
        val json = transport.getText(
            "https://api.github.com/repos/${ref.owner}/${ref.repo}/git/trees/" +
                "${Urls.encodeSegment(branch)}?recursive=1",
            apiHeaders(token),
        )
        return SourceSnapshot(
            displayName = ref.repo,
            sourceUrl = ref.copy(branch = branch, subPath = subPath).canonicalUrl(),
            entries = parseTreeJson(json, ref.owner, ref.repo, branch, subPath),
            resolvedBranch = branch,
            resolvedSubPath = subPath,
            truncated = parseTreeTruncated(json),
        )
    }

    fun loadFile(ref: SourceRef.GitHubFile): SourceSnapshot {
        val givenBranch = ref.branch?.takeIf { it.isNotBlank() }
            ?: throw SourceException("Branch is required for a GitHub file reference")
        val full = (listOf(givenBranch) + ref.path.split('/').filter { it.isNotEmpty() })
            .joinToString("/")
        val resolved = splitBranchAndRest(full, requireRest = true) { candidate ->
            branchExists(ref.owner, ref.repo, candidate)
        } ?: throw SourceException("Branch not found for ${ref.owner}/${ref.repo}: $givenBranch")
        val branch = resolved.first
        val path = resolved.second
        val entry = FileEntry(
            path = path,
            size = -1L,
            kind = TextUtils.kindForPath(path),
            sourceUrl = rawUrl(ref.owner, ref.repo, branch, path),
        )
        return SourceSnapshot(
            displayName = path.substringAfterLast('/'),
            sourceUrl = SourceRef.GitHubFile(ref.owner, ref.repo, branch, path).canonicalUrl(),
            entries = listOf(entry),
            resolvedBranch = branch,
            truncated = false,
        )
    }

    private fun branchExists(owner: String, repo: String, branch: String): Boolean =
        try {
            transport.getText(
                "https://api.github.com/repos/$owner/$repo/branches/${Urls.encodeSegment(branch)}",
                apiHeaders(token),
            )
            true
        } catch (e: HttpStatusException) {
            if (e.status == 404) false else throw e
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
                throw SourceException("Invalid GitHub tree response", e)
            }
            val tree = root.get("tree")?.takeIf { it.isJsonArray }?.asJsonArray
                ?: throw SourceException("GitHub tree response has no file list")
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

        /**
         * Splits "branch/rest" by trying the longest prefixes first: the first prefix
         * accepted by [isBranch] is the branch, the remainder is the rest ("" if none).
         * With [requireRest], a candidate must leave a non-empty rest (file paths).
         */
        fun splitBranchAndRest(
            full: String,
            requireRest: Boolean,
            isBranch: (String) -> Boolean,
        ): Pair<String, String>? {
            val parts = full.split('/').filter { it.isNotEmpty() }
            if (parts.isEmpty()) return null
            // Branch may be a single segment; requireRest only means "something must remain".
            val maxEnd = if (requireRest) parts.size - 1 else parts.size
            if (maxEnd < 1) return null
            for (end in maxEnd downTo 1) {
                val candidate = parts.take(end).joinToString("/")
                if (isBranch(candidate)) {
                    return candidate to parts.drop(end).joinToString("/")
                }
            }
            return null
        }

        fun rawUrl(owner: String, repo: String, branch: String, path: String): String =
            "https://raw.githubusercontent.com/$owner/$repo/" +
                "${Urls.encodeSegment(branch)}/${Urls.encodePath(path)}"
    }
}
