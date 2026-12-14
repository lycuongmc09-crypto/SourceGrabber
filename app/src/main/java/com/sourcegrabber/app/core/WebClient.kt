package com.sourcegrabber.app.core

import java.io.ByteArrayOutputStream
import java.net.URI
import java.nio.charset.StandardCharsets

class WebClient(private val transport: HttpTransport) {

    fun load(url: String): SourceSnapshot {
        val html = transport.getText(url, maxBytes = MAX_PAGE_BYTES)
        val pagePath = pageEntryPath(url)
        val pageEntry = FileEntry(
            path = pagePath,
            size = html.toByteArray(StandardCharsets.UTF_8).size.toLong(),
            kind = TextUtils.kindForPath(pagePath),
            sourceUrl = url,
        )
        val assets = parseAssets(html, url).filter { asset ->
            asset.path != pagePath && asset.sourceUrl != url
        }
        val displayName = try {
            URI(url).host ?: pagePath.substringAfterLast('/')
        } catch (e: Exception) {
            pagePath.substringAfterLast('/')
        }
        return SourceSnapshot(
            displayName = displayName.ifBlank { pagePath.substringAfterLast('/') },
            sourceUrl = url,
            entries = listOf(pageEntry) + assets,
        )
    }

    fun fetchContent(entry: FileEntry): FileContent {
        val url = requireNotNull(entry.sourceUrl) { "Entry has no sourceUrl: ${entry.path}" }
        val bytes = transport.get(url)
        return FileContent(entry.copy(kind = TextUtils.detectKind(entry.path, bytes)), bytes)
    }

    companion object {
        private const val MAX_PAGE_BYTES: Long = 10L * 1024 * 1024

        private val ASSET_EXTENSIONS = setOf(
            "css", "js", "txt", "md", "json", "pdf", "zip", "png", "jpg", "jpeg",
            "gif", "svg", "webp", "ico", "woff", "woff2", "ttf",
        )

        private val LINK_REGEX = Regex(
            """<link\b[^>]*?\bhref\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""",
            RegexOption.IGNORE_CASE,
        )
        private val SCRIPT_REGEX = Regex(
            """<script\b[^>]*?\bsrc\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""",
            RegexOption.IGNORE_CASE,
        )
        private val IMG_REGEX = Regex(
            """<img\b[^>]*?\bsrc\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""",
            RegexOption.IGNORE_CASE,
        )
        private val A_REGEX = Regex(
            """<a\b[^>]*?\bhref\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""",
            RegexOption.IGNORE_CASE,
        )
        private val BASE_REGEX = Regex(
            """<base\b[^>]*?\bhref\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""",
            RegexOption.IGNORE_CASE,
        )

        fun pageEntryPath(url: String): String {
            val rawPath = rawPathOf(url)
            if (rawPath.isBlank() || rawPath == "/") return "index.html"
            val decoded = rawPath.split('/').joinToString("/") { percentDecodeSegment(it) }
            val withoutLeading = decoded.removePrefix("/")
            if (withoutLeading.isBlank()) return "index.html"
            if (decoded.endsWith("/")) {
                return withoutLeading.trimEnd('/') + "/index.html"
            }
            val last = withoutLeading.substringAfterLast('/')
            return if (hasExtension(last)) withoutLeading else withoutLeading + "/index.html"
        }

        fun parseAssets(html: String, baseUrl: String): List<FileEntry> {
            data class RawRef(val index: Int, val tag: String, val value: String)

            val raw = mutableListOf<RawRef>()
            fun collect(regex: Regex, tag: String) {
                for (match in regex.findAll(html)) {
                    val value = match.groups[1]?.value ?: match.groups[2]?.value
                        ?: match.groups[3]?.value ?: continue
                    raw += RawRef(match.range.first, tag, value)
                }
            }
            collect(LINK_REGEX, "link")
            collect(SCRIPT_REGEX, "script")
            collect(IMG_REGEX, "img")
            collect(A_REGEX, "a")
            raw.sortBy { it.index }

            // Honor <base href="…">: relative references resolve against it, not the page URL.
            val effectiveBase = BASE_REGEX.find(html)?.let { match ->
                val href = match.groups[1]?.value ?: match.groups[2]?.value ?: match.groups[3]?.value
                val cleaned = href?.let { decodeHtmlEntities(it).trim() }
                if (cleaned.isNullOrEmpty()) null
                else try {
                    URI(baseUrl).resolve(URI(cleaned)).toString()
                } catch (e: Exception) {
                    null
                }
            } ?: baseUrl

            val seenUrls = mutableSetOf<String>()
            val usedPaths = mutableSetOf<String>()
            val result = mutableListOf<FileEntry>()
            for (ref in raw) {
                val cleaned = decodeHtmlEntities(ref.value).trim()
                if (cleaned.isEmpty()) continue
                if (ref.tag == "a" && !hasAssetExtension(cleaned)) continue
                val resolved = resolveSameOrigin(effectiveBase, cleaned) ?: continue
                if (resolved in seenUrls) continue
                val rawPath = try {
                    URI(resolved).rawPath ?: ""
                } catch (e: Exception) {
                    continue
                }
                val basename = percentDecodeSegment(rawPath.substringAfterLast('/'))
                if (basename.isBlank() || basename == "." || basename == "..") continue
                seenUrls += resolved
                val path = uniqueAssetPath(basename, usedPaths)
                result += FileEntry(path, -1, TextUtils.kindForPath(path), resolved)
            }
            return result
        }

        fun resolveSameOrigin(base: String, ref: String): String? {
            val cleaned = decodeHtmlEntities(ref).trim()
            if (cleaned.isEmpty() || cleaned.startsWith("#")) return null
            val lower = cleaned.lowercase()
            if (lower.startsWith("data:") || lower.startsWith("blob:") ||
                lower.startsWith("javascript:") || lower.startsWith("mailto:") ||
                lower.startsWith("tel:")
            ) {
                return null
            }
            return try {
                val baseUri = URI(base)
                val resolved = baseUri.resolve(URI(cleaned))
                if (sameOrigin(baseUri, resolved)) resolved.toString() else null
            } catch (e: Exception) {
                null
            }
        }

        private fun rawPathOf(url: String): String = try {
            URI(url).rawPath ?: ""
        } catch (e: Exception) {
            val noFragment = url.substringBefore('#').substringBefore('?')
            val schemeEnd = noFragment.indexOf("://")
            if (schemeEnd >= 0) {
                val afterScheme = noFragment.substring(schemeEnd + 3)
                val slash = afterScheme.indexOf('/')
                if (slash >= 0) afterScheme.substring(slash) else ""
            } else {
                noFragment
            }
        }

        private fun sameOrigin(a: URI, b: URI): Boolean {
            val aScheme = a.scheme ?: return false
            val bScheme = b.scheme ?: return false
            if (!aScheme.equals(bScheme, ignoreCase = true)) return false
            val aHost = a.host ?: return false
            val bHost = b.host ?: return false
            if (!aHost.equals(bHost, ignoreCase = true)) return false
            return effectivePort(a) == effectivePort(b)
        }

        private fun effectivePort(uri: URI): Int {
            if (uri.port != -1) return uri.port
            return when (uri.scheme?.lowercase()) {
                "http", "ws" -> 80
                "https", "wss" -> 443
                else -> -1
            }
        }

        private fun hasExtension(segment: String): Boolean {
            val dot = segment.lastIndexOf('.')
            return dot > 0 && dot < segment.length - 1
        }

        private fun hasAssetExtension(ref: String): Boolean {
            val target = ref.substringBefore('#').substringBefore('?')
            val last = target.substringAfterLast('/')
            val dot = last.lastIndexOf('.')
            if (dot <= 0 || dot >= last.length - 1) return false
            return last.substring(dot + 1).lowercase() in ASSET_EXTENSIONS
        }

        private fun uniqueAssetPath(basename: String, used: MutableSet<String>): String {
            val candidate = "assets/$basename"
            if (used.add(candidate)) return candidate
            var n = 1
            while (true) {
                val next = "assets/${withSuffix(basename, n)}"
                if (used.add(next)) return next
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

        private fun decodeHtmlEntities(value: String): String = value
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")

        private fun percentDecodeSegment(segment: String): String {
            if ('%' !in segment) return segment
            val out = ByteArrayOutputStream(segment.length)
            var i = 0
            while (i < segment.length) {
                val c = segment[i]
                if (c == '%' && i + 2 < segment.length) {
                    val hex = segment.substring(i + 1, i + 3)
                    val byte = hex.toIntOrNull(16)
                    if (byte != null) {
                        out.write(byte)
                        i += 3
                        continue
                    }
                }
                out.write(c.toString().toByteArray(StandardCharsets.UTF_8))
                i++
            }
            return out.toString(StandardCharsets.UTF_8.name())
        }
    }
}
