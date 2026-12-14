package com.sourcegrabber.app

import com.sourcegrabber.app.core.FileKind
import com.sourcegrabber.app.core.TextUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TextUtilsTest {

    @Test
    fun extensionCases() {
        assertEquals("kt", TextUtils.extension("src/Main.KT"))
        assertEquals("gz", TextUtils.extension("archive.tar.gz?download=1"))
        assertEquals("png", TextUtils.extension("a/b.PNG?v=2"))
        assertEquals("", TextUtils.extension("noext"))
        assertEquals("", TextUtils.extension(".gitignore"))
        assertEquals("", TextUtils.extension("file."))
    }

    @Test
    fun binaryExtensionWins() {
        assertEquals(FileKind.BINARY, TextUtils.kindForPath("img/photo.PNG"))
        assertEquals(FileKind.BINARY, TextUtils.kindForPath("archive.zip"))
        assertEquals(FileKind.BINARY, TextUtils.kindForPath("data.sqlite"))
        assertEquals(FileKind.BINARY, TextUtils.kindForPath("lib.jar"))
        assertEquals(FileKind.TEXT, TextUtils.kindForPath("src/Main.kt"))
        assertEquals(FileKind.TEXT, TextUtils.kindForPath("README.md"))
    }

    @Test
    fun detectKindUsesExtensionBeforeSample() {
        assertEquals(
            FileKind.BINARY,
            TextUtils.detectKind("img.png", "plain text".toByteArray()),
        )
    }

    @Test
    fun detectKindNulByteWithinFirst8192() {
        assertEquals(
            FileKind.BINARY,
            TextUtils.detectKind("notes.txt", byteArrayOf(65, 0, 66)),
        )
        assertEquals(
            FileKind.TEXT,
            TextUtils.detectKind("notes.txt", "hello".toByteArray()),
        )
        assertEquals(FileKind.TEXT, TextUtils.detectKind("empty.bin.txt", ByteArray(0)))

        val nulAt8191 = ByteArray(9000) { 65.toByte() }.also { it[8191] = 0 }
        assertEquals(FileKind.BINARY, TextUtils.detectKind("notes.txt", nulAt8191))

        val nulAt8192 = ByteArray(9000) { 65.toByte() }.also { it[8192] = 0 }
        assertEquals(FileKind.TEXT, TextUtils.detectKind("notes.txt", nulAt8192))
    }

    @Test
    fun languageMapping() {
        val cases = mapOf(
            "Main.kt" to "Kotlin",
            "build.gradle.kts" to "Gradle",
            "Main.java" to "Java",
            "script.py" to "Python",
            "app.ts" to "TypeScript",
            "app.js" to "JavaScript",
            "index.html" to "HTML",
            "style.css" to "CSS",
            "data.json" to "JSON",
            "config.xml" to "XML",
            "README.md" to "Markdown",
            "config.yaml" to "YAML",
            "config.yml" to "YAML",
            "config.toml" to "TOML",
            "run.sh" to "Shell",
            "main.c" to "C",
            "main.cpp" to "C++",
            "Program.cs" to "C#",
            "main.go" to "Go",
            "lib.rs" to "Rust",
            "index.php" to "PHP",
            "script.rb" to "Ruby",
            "App.swift" to "Swift",
            "main.dart" to "Dart",
            "query.sql" to "SQL",
            "Comp.vue" to "Vue",
            "App.svelte" to "Svelte",
            "script.lua" to "Lua",
            "analysis.R" to "R",
            "script.pl" to "Perl",
            "Main.scala" to "Scala",
            "build.groovy" to "Groovy",
            "build.gradle" to "Gradle",
            "CMakeLists.txt" to "CMake",
            "file.cmake" to "CMake",
            "Dockerfile" to "Dockerfile",
            "Makefile" to "Makefile",
            "LICENSE" to "Text",
            "unknown.xyz" to "Text",
            "noext" to "Text",
        )
        for ((path, expected) in cases) {
            assertEquals(path, expected, TextUtils.languageFor(path))
        }
    }

    @Test
    fun formatSizeCases() {
        assertEquals("-", TextUtils.formatSize(-1))
        assertEquals("-", TextUtils.formatSize(-1024))
        assertEquals("0 B", TextUtils.formatSize(0))
        assertEquals("512 B", TextUtils.formatSize(512))
        assertEquals("1 KB", TextUtils.formatSize(1024))
        assertEquals("1.5 KB", TextUtils.formatSize(1536))
        assertEquals("2 KB", TextUtils.formatSize(2048))
        assertEquals("1 MB", TextUtils.formatSize(1024L * 1024))
        assertEquals("1.5 MB", TextUtils.formatSize(1024L * 1024 + 512L * 1024))
        assertEquals("1 GB", TextUtils.formatSize(1024L * 1024 * 1024))
    }

    @Test
    fun sanitizeZipPathCases() {
        assertNull(TextUtils.sanitizeZipPath("../evil"))
        assertNull(TextUtils.sanitizeZipPath("a/../../evil"))
        assertNull(TextUtils.sanitizeZipPath("/abs/path"))
        assertNull(TextUtils.sanitizeZipPath("C:\\evil\\file.txt"))
        assertNull(TextUtils.sanitizeZipPath("C:/evil"))
        assertNull(TextUtils.sanitizeZipPath(""))
        assertNull(TextUtils.sanitizeZipPath("   "))
        assertNull(TextUtils.sanitizeZipPath("."))
        assertEquals("a/b/c", TextUtils.sanitizeZipPath("a/./b//c"))
        assertEquals("a/b/c.txt", TextUtils.sanitizeZipPath("a\\b\\c.txt"))
        assertEquals("a/b", TextUtils.sanitizeZipPath("./a/b/"))
        assertEquals("..evil/file.txt", TextUtils.sanitizeZipPath("..evil/file.txt"))
    }
}
