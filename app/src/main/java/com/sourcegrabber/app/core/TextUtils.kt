package com.sourcegrabber.app.core

import java.util.Locale
import kotlin.math.min

object TextUtils {

    private val BINARY_EXTENSIONS = setOf(
        "png", "jpg", "jpeg", "gif", "webp", "ico", "bmp", "tif", "tiff", "pdf",
        "zip", "gz", "tgz", "tar", "bz2", "xz", "7z", "rar", "jar", "war", "class",
        "exe", "dll", "so", "dylib", "dmg", "iso", "img", "bin", "dat", "db", "sqlite",
        "mp3", "wav", "ogg", "flac", "mp4", "mov", "avi", "mkv", "webm",
        "woff", "woff2", "ttf", "otf", "eot", "psd", "ai", "fig", "sketch",
    )

    fun extension(path: String): String {
        val clean = path.substringBefore('?').substringBefore('#')
        val fileName = clean.substringAfterLast('/').substringAfterLast('\\')
        val dot = fileName.lastIndexOf('.')
        // No dot, a dotfile like ".gitignore", or a trailing dot have no extension.
        if (dot <= 0 || dot == fileName.lastIndex) return ""
        return fileName.substring(dot + 1).lowercase(Locale.ROOT)
    }

    fun kindForPath(path: String): FileKind =
        if (extension(path) in BINARY_EXTENSIONS) FileKind.BINARY else FileKind.TEXT

    fun detectKind(path: String, sample: ByteArray): FileKind {
        if (kindForPath(path) == FileKind.BINARY) return FileKind.BINARY
        val limit = min(sample.size, 8192)
        for (i in 0 until limit) {
            if (sample[i] == 0.toByte()) return FileKind.BINARY
        }
        return FileKind.TEXT
    }

    fun languageFor(path: String): String {
        val clean = path.substringBefore('?').substringBefore('#')
        val fileName = clean.substringAfterLast('/').substringAfterLast('\\')
        val lowerName = fileName.lowercase(Locale.ROOT)

        when {
            lowerName == "dockerfile" || lowerName.startsWith("dockerfile.") ->
                return "Dockerfile"
            lowerName == "makefile" || lowerName == "gnumakefile" ||
                lowerName.startsWith("makefile.") -> return "Makefile"
            lowerName == "cmakelists.txt" -> return "CMake"
            lowerName == "license" || lowerName.startsWith("license.") ||
                lowerName.startsWith("license-") ||
                lowerName == "licence" || lowerName.startsWith("licence.") ||
                lowerName.startsWith("licence-") -> return "Text"
            lowerName == "rakefile" || lowerName == "gemfile" -> return "Ruby"
            lowerName == "jenkinsfile" -> return "Groovy"
            lowerName.endsWith(".gradle.kts") || lowerName.endsWith(".gradle") -> return "Gradle"
        }

        return when (extension(fileName)) {
            "kt", "kts", "ktm" -> "Kotlin"
            "java" -> "Java"
            "py", "pyw", "pyi" -> "Python"
            "ts", "mts", "cts", "tsx" -> "TypeScript"
            "js", "mjs", "cjs", "jsx" -> "JavaScript"
            "html", "htm", "shtml", "xhtml" -> "HTML"
            "css", "scss", "less", "sass" -> "CSS"
            "json", "jsonc", "json5" -> "JSON"
            "xml", "xsl", "xslt", "xsd", "svg" -> "XML"
            "md", "markdown", "mdx" -> "Markdown"
            "yaml", "yml" -> "YAML"
            "toml" -> "TOML"
            "sh", "bash", "zsh", "ksh" -> "Shell"
            "c", "h" -> "C"
            "cpp", "cc", "cxx", "c++", "hpp", "hh", "hxx", "h++" -> "C++"
            "cs", "csx" -> "C#"
            "go" -> "Go"
            "rs" -> "Rust"
            "php", "php3", "php4", "php5", "phps", "phtml" -> "PHP"
            "rb", "rake", "ru", "erb" -> "Ruby"
            "swift" -> "Swift"
            "dart" -> "Dart"
            "sql" -> "SQL"
            "vue" -> "Vue"
            "svelte" -> "Svelte"
            "lua" -> "Lua"
            "r" -> "R"
            "pl", "pm" -> "Perl"
            "scala", "sc" -> "Scala"
            "groovy", "gvy", "gy", "gsh" -> "Groovy"
            "gradle" -> "Gradle"
            "cmake" -> "CMake"
            else -> "Text"
        }
    }

    fun formatSize(bytes: Long): String {
        if (bytes < 0) return "-"
        if (bytes < 1024) return "$bytes B"

        val units = arrayOf("B", "KB", "MB", "GB", "TB", "PB", "EB")
        var value = bytes.toDouble()
        var unitIndex = 0
        while (value >= 1024.0 && unitIndex < units.lastIndex) {
            value /= 1024.0
            unitIndex++
        }

        var formatted = String.format(Locale.US, "%.1f", value)
        if (formatted == "1024.0" && unitIndex < units.lastIndex) {
            unitIndex++
            formatted = "1.0"
        }
        return "${formatted.removeSuffix(".0")} ${units[unitIndex]}"
    }

    fun sanitizeZipPath(path: String): String? {
        if (path.isBlank()) return null

        val normalized = path.replace('\\', '/')
        if (normalized.startsWith("/")) return null
        if (normalized.length >= 2 && normalized[1] == ':' &&
            (normalized[0] in 'A'..'Z' || normalized[0] in 'a'..'z')
        ) {
            return null
        }

        val kept = mutableListOf<String>()
        for (segment in normalized.split('/')) {
            when (segment) {
                "", "." -> Unit
                ".." -> return null
                else -> kept.add(segment)
            }
        }
        if (kept.isEmpty()) return null
        return kept.joinToString("/").takeIf { it.isNotBlank() }
    }
}
