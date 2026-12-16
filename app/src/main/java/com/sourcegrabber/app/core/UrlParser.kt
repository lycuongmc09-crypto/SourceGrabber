package com.sourcegrabber.app.core

import java.net.URI
import java.net.URISyntaxException
import java.util.Locale

object SourceUrlParser {

    private val NAME_REGEX = Regex("[A-Za-z0-9_.\\-]+")
    private val GIST_ID_REGEX = Regex("[0-9a-fA-F]{5,}")
    private val SCHEME_REGEX = Regex("^([A-Za-z][A-Za-z0-9+.\\-]*):(.*)$")

    fun parse(raw: String): Result<SourceRef> = try {
        Result.success(parseOrThrow(raw))
    } catch (e: SourceException) {
        Result.failure(e)
    } catch (e: URISyntaxException) {
        Result.failure(SourceException("Invalid URL: $raw", e))
    }

    private fun parseOrThrow(raw: String): SourceRef {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) throw SourceException("URL is blank")
        if (trimmed.any { it.isWhitespace() }) {
            throw SourceException("URL must not contain whitespace: $raw")
        }

        val candidate = withScheme(trimmed)
        val uri = try {
            URI(candidate)
        } catch (e: URISyntaxException) {
            throw SourceException("Invalid URL: $raw", e)
        }

        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        if (scheme != "http" && scheme != "https") {
            throw SourceException("Only http/https URLs are supported: $raw")
        }
        val host = uri.host?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() }
            ?: throw SourceException("URL must contain a host: $raw")
        // Keep port and scheme for self-hosted instances (e.g. http://git.local:8080).
        val authority = uri.rawAuthority?.substringAfterLast('@')?.lowercase(Locale.ROOT) ?: host
        val origin = if (scheme == "http") "http://$authority" else authority

        // URI.getPath() is already percent-decoded, and '+' stays '+' in a path.
        val segments = (uri.path ?: "").split('/').filter { it.isNotEmpty() }
        val normalizedWithQuery = normalized(uri, scheme, host, includeQuery = true)
        val normalizedNoQuery = normalized(uri, scheme, host, includeQuery = false)
        val lastName = segments.lastOrNull()
        val isZip = lastName?.endsWith(".zip", ignoreCase = true) == true
        val isTar = lastName != null && isTarName(lastName)

        fun zipRef(): SourceRef.ZipFileRef = SourceRef.ZipFileRef(
            url = normalizedWithQuery,
            fileName = lastName?.takeIf { it.isNotBlank() } ?: "archive.zip",
        )

        fun tarRef(): SourceRef.TarFileRef = SourceRef.TarFileRef(
            url = normalizedWithQuery,
            fileName = lastName ?: "archive.tar",
        )

        return when (host) {
            "github.com", "www.github.com" ->
                githubRef(segments, normalizedNoQuery, isTar, ::zipRef, ::tarRef, raw)
            "raw.githubusercontent.com" -> rawGitHubRef(segments, raw)
            "gist.github.com" -> gistRef(segments, normalizedWithQuery)
            else -> when {
                isGitLabPath(host, segments) ->
                    gitLabRef(origin, segments, normalizedWithQuery, raw)
                isTar -> tarRef()
                isZip -> zipRef()
                else -> SourceRef.WebPage(normalizedWithQuery)
            }
        }
    }

    private fun isTarName(name: String): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        return lower.endsWith(".tar") || lower.endsWith(".tar.gz") || lower.endsWith(".tgz")
    }

    private fun isGitLabPath(host: String, segments: List<String>): Boolean {
        if (host == "gitlab.com" && segments.size >= 2) return true
        val marker = segments.indexOf("-")
        return marker >= 1 && segments.getOrNull(marker + 1) in setOf("tree", "blob", "raw")
    }

    private fun gitLabRef(
        origin: String,
        segments: List<String>,
        normalizedWithQuery: String,
        raw: String,
    ): SourceRef {
        val marker = segments.indexOf("-")
        if (marker < 0) {
            val parts = segments.toMutableList()
            parts[parts.lastIndex] = stripGitSuffix(parts.last())
            return SourceRef.GitLab(origin, projectPath = parts.joinToString("/"))
        }
        if (segments.getOrNull(marker + 1) !in setOf("tree", "blob", "raw") || marker == 0) {
            return SourceRef.WebPage(normalizedWithQuery)
        }
        val projectParts = segments.subList(0, marker).toMutableList()
        projectParts[projectParts.lastIndex] = stripGitSuffix(projectParts.last())
        val projectPath = projectParts.joinToString("/")
        if (projectPath.isBlank()) throw SourceException("GitLab URL thiếu đường dẫn project: $raw")
        val kind = segments[marker + 1]
        val branch = segments.getOrNull(marker + 2)?.takeIf { it.isNotBlank() }
            ?: throw SourceException("GitLab URL thiếu tên nhánh: $raw")
        val rest = segments.drop(marker + 3).joinToString("/")
        return when (kind) {
            "blob", "raw" -> {
                if (rest.isBlank()) throw SourceException("GitLab URL thiếu đường dẫn tệp: $raw")
                SourceRef.GitLabFile(origin, projectPath, branch, rest)
            }
            else -> SourceRef.GitLab(origin, projectPath, branch, rest)
        }
    }

    private fun gistRef(segments: List<String>, normalizedWithQuery: String): SourceRef {
        // /{id} or /{user}/{id}; deeper paths (revisions, raw) are not gist sources.
        if (segments.size !in 1..2) return SourceRef.WebPage(normalizedWithQuery)
        val id = segments.last().takeIf { it.matches(GIST_ID_REGEX) }
            ?: return SourceRef.WebPage(normalizedWithQuery)
        return SourceRef.Gist(id)
    }

    private fun withScheme(input: String): String {
        if (input.startsWith("//")) return "https:$input"
        if (input.contains("://")) return input

        val match = SCHEME_REGEX.find(input)
        if (match != null) {
            val scheme = match.groupValues[1].lowercase(Locale.ROOT)
            val rest = match.groupValues[2]
            // "host:8080/path" is a host/path with a port, not a scheme.
            val looksLikePort = rest.firstOrNull()?.isDigit() == true &&
                rest.takeWhile { it.isDigit() }.length == rest.substringBefore('/').length
            if (!looksLikePort) {
                return if ((scheme == "http" || scheme == "https") && !rest.startsWith("//")) {
                    "$scheme://${rest.trimStart('/')}"
                } else {
                    input
                }
            }
        }
        return if (looksLikeHostPath(input)) "https://$input" else input
    }

    private fun looksLikeHostPath(input: String): Boolean {
        val first = input.substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
        return first.contains('.') ||
            first.equals("localhost", ignoreCase = true) ||
            first.contains(':')
    }

    private fun githubRef(
        segments: List<String>,
        normalizedNoQuery: String,
        isTar: Boolean,
        zipRef: () -> SourceRef.ZipFileRef,
        tarRef: () -> SourceRef.TarFileRef,
        raw: String,
    ): SourceRef {
        if (segments.isEmpty()) return SourceRef.WebPage(normalizedNoQuery)
        if (segments.size == 1) {
            throw SourceException("GitHub owner URL is not a repository: $raw")
        }

        val owner = segments[0]
        val repo = stripGitSuffix(segments[1])

        return when {
            segments.size == 2 -> {
                validateName(owner, "owner")
                validateName(repo, "repo")
                SourceRef.GitHub(owner = owner, repo = repo)
            }
            segments[2] == "tree" -> {
                if (segments.size < 4) {
                    throw SourceException("GitHub tree URL is missing a branch: $raw")
                }
                validateName(owner, "owner")
                validateName(repo, "repo")
                SourceRef.GitHub(
                    owner = owner,
                    repo = repo,
                    branch = segments[3],
                    subPath = segments.drop(4).joinToString("/"),
                )
            }
            segments[2] == "blob" || segments[2] == "raw" -> {
                if (segments.size < 5) {
                    throw SourceException("GitHub file URL is missing a branch or file path: $raw")
                }
                validateName(owner, "owner")
                validateName(repo, "repo")
                SourceRef.GitHubFile(
                    owner = owner,
                    repo = repo,
                    branch = segments[3],
                    path = segments.drop(4).joinToString("/"),
                )
            }
            segments.lastOrNull()?.endsWith(".zip", ignoreCase = true) == true -> zipRef()
            isTar -> tarRef()
            else -> SourceRef.WebPage(normalizedNoQuery)
        }
    }

    private fun rawGitHubRef(segments: List<String>, raw: String): SourceRef {
        if (segments.size < 4) {
            throw SourceException("Raw GitHub URL is missing owner, repo, branch, or file path: $raw")
        }
        val owner = segments[0]
        val repo = stripGitSuffix(segments[1])
        validateName(owner, "owner")
        validateName(repo, "repo")
        return SourceRef.GitHubFile(
            owner = owner,
            repo = repo,
            branch = segments[2],
            path = segments.drop(3).joinToString("/"),
        )
    }

    private fun stripGitSuffix(repo: String): String =
        if (repo.endsWith(".git", ignoreCase = true)) repo.dropLast(4) else repo

    private fun validateName(name: String, kind: String) {
        if (!NAME_REGEX.matches(name) || name == "." || name == "..") {
            throw SourceException("Invalid GitHub $kind: $name")
        }
    }

    private fun normalized(uri: URI, scheme: String, host: String, includeQuery: Boolean): String =
        buildString {
            append(scheme)
            append("://")
            uri.rawUserInfo?.let {
                append(it)
                append('@')
            }
            if (host.contains(':')) {
                append('[').append(host).append(']')
            } else {
                append(host)
            }
            val port = uri.port
            val isDefaultPort = (scheme == "http" && port == 80) || (scheme == "https" && port == 443)
            if (port != -1 && !isDefaultPort) append(':').append(port)
            append(uri.rawPath ?: "")
            if (includeQuery) {
                uri.rawQuery?.let {
                    append('?')
                    append(it)
                }
            }
        }
}
