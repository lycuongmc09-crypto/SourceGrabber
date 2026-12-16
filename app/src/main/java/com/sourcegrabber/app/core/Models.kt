package com.sourcegrabber.app.core

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

enum class FileKind { TEXT, BINARY }

/** One file inside a fetched source snapshot. [sourceUrl] is the direct download URL,
 *  except for ZIP entries where it stays null (the ZIP itself is re-downloaded to extract). */
data class FileEntry(
    val path: String,
    val size: Long = -1L,
    val kind: FileKind = FileKind.TEXT,
    val sourceUrl: String? = null,
)

class FileContent(
    val entry: FileEntry,
    val bytes: ByteArray,
) {
    val text: String? by lazy {
        if (entry.kind == FileKind.BINARY) null else bytes.toString(StandardCharsets.UTF_8)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FileContent) return false
        return entry == other.entry && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int = 31 * entry.hashCode() + bytes.contentHashCode()
}

data class SourceSnapshot(
    val displayName: String,
    val sourceUrl: String,
    val entries: List<FileEntry>,
    val resolvedBranch: String? = null,
    /** Sub-path after branch resolution (branch names may contain '/'), for GitHub refs. */
    val resolvedSubPath: String? = null,
    val truncated: Boolean = false,
) {
    val totalSize: Long get() = entries.filter { it.size > 0 }.sumOf { it.size }
}

sealed interface SourceRef {
    fun canonicalUrl(): String

    data class GitHub(
        val owner: String,
        val repo: String,
        val branch: String? = null,
        val subPath: String = "",
    ) : SourceRef {
        override fun canonicalUrl(): String = buildString {
            append("https://github.com/").append(owner).append('/').append(repo)
            if (!branch.isNullOrBlank()) {
                append("/tree/").append(branch)
                if (subPath.isNotBlank()) append('/').append(subPath)
            }
        }
    }

    data class GitHubFile(
        val owner: String,
        val repo: String,
        val branch: String?,
        val path: String,
    ) : SourceRef {
        override fun canonicalUrl(): String =
            "https://github.com/$owner/$repo/blob/${branch.orEmpty()}/$path"
    }

    data class RawFile(val url: String, val fileName: String) : SourceRef {
        override fun canonicalUrl(): String = url
    }

    data class WebPage(val url: String) : SourceRef {
        override fun canonicalUrl(): String = url
    }

    data class ZipFileRef(val url: String, val fileName: String) : SourceRef {
        override fun canonicalUrl(): String = url
    }

    /** GitLab (gitlab.com or a URL using gitlab-style /-/tree|blob paths). */
    data class GitLab(
        val host: String,
        val projectPath: String,
        val branch: String? = null,
        val subPath: String = "",
    ) : SourceRef {
        override fun canonicalUrl(): String = buildString {
            append(gitLabOrigin(host)).append('/').append(projectPath)
            if (!branch.isNullOrBlank()) {
                append("/-/tree/").append(branch)
                if (subPath.isNotBlank()) append('/').append(subPath)
            }
        }
    }

    data class GitLabFile(
        val host: String,
        val projectPath: String,
        val branch: String?,
        val path: String,
    ) : SourceRef {
        override fun canonicalUrl(): String =
            "${gitLabOrigin(host)}/$projectPath/-/blob/${branch.orEmpty()}/$path"
    }

    data class Gist(val gistId: String, val fileName: String? = null) : SourceRef {
        override fun canonicalUrl(): String = "https://gist.github.com/$gistId"
    }

    /** tar / tar.gz / tgz archive fetched whole and listed in memory. */
    data class TarFileRef(val url: String, val fileName: String) : SourceRef {
        override fun canonicalUrl(): String = url
    }
}

/** Self-hosted GitLab keeps scheme/port in [host]; public instances are bare authorities. */
private fun gitLabOrigin(host: String): String = when {
    host.startsWith("https://") || host.startsWith("http://") -> host.trimEnd('/')
    else -> "https://$host"
}

open class SourceException(message: String, cause: Throwable? = null) : Exception(message, cause)

class HttpStatusException(val status: Int, val url: String) :
    SourceException("HTTP $status: $url")

interface HttpTransport {
    fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Long = DEFAULT_MAX_BYTES,
    ): ByteArray

    fun getText(
        url: String,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Long = DEFAULT_MAX_BYTES,
    ): String = get(url, headers, maxBytes).toString(StandardCharsets.UTF_8)

    companion object {
        const val DEFAULT_MAX_BYTES: Long = 64L * 1024 * 1024
    }
}

object Urls {
    fun encodeSegment(segment: String): String =
        URLEncoder.encode(segment, StandardCharsets.UTF_8.name())
            .replace("+", "%20")
            .replace("%7E", "~")

    fun encodePath(path: String): String =
        path.split('/').joinToString("/") { encodeSegment(it) }
}
