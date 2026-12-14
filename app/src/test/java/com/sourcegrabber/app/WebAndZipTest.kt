package com.sourcegrabber.app

import com.sourcegrabber.app.core.FileKind
import com.sourcegrabber.app.core.HttpTransport
import com.sourcegrabber.app.core.SourceException
import com.sourcegrabber.app.core.WebClient
import com.sourcegrabber.app.core.ZipClient
import java.io.ByteArrayOutputStream
import java.io.FilterOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class WebAndZipTest {

    private class FakeTransport(
        private val pages: Map<String, ByteArray>,
    ) : HttpTransport {
        override fun get(url: String, headers: Map<String, String>, maxBytes: Long): ByteArray =
            pages[url] ?: throw SourceException("HTTP 404: $url")
    }

    // ---- pageEntryPath ----

    @Test
    fun pageEntryPathCases() {
        assertEquals("index.html", WebClient.pageEntryPath("https://example.com/"))
        assertEquals("index.html", WebClient.pageEntryPath("https://example.com"))
        assertEquals("a/b/index.html", WebClient.pageEntryPath("https://example.com/a/b"))
        assertEquals("a/b/index.html", WebClient.pageEntryPath("https://example.com/a/b/"))
        assertEquals("x.html", WebClient.pageEntryPath("https://example.com/x.html"))
        assertEquals("a b/c.html", WebClient.pageEntryPath("https://example.com/a%20b/c.html"))
    }

    @Test
    fun pageEntryPathWithoutExtensionGetsIndex() {
        assertEquals("a/b/index.html", WebClient.pageEntryPath("https://example.com/a/b?x=1"))
        assertEquals("x.html", WebClient.pageEntryPath("https://example.com/x.html#frag"))
    }

    // ---- parseAssets ----

    @Test
    fun parseAssetsResolvesRelativeSameOrigin() {
        val html = """
            <link rel="stylesheet" href="/css/site.css">
            <script src="app.js"></script>
            <img src="../img/logo.png">
        """.trimIndent()
        val assets = WebClient.parseAssets(html, "https://example.com/a/b/page.html")
        assertEquals(
            listOf(
                "https://example.com/css/site.css",
                "https://example.com/a/b/app.js",
                "https://example.com/a/img/logo.png",
            ),
            assets.map { it.sourceUrl },
        )
        assertEquals(
            listOf("assets/site.css", "assets/app.js", "assets/logo.png"),
            assets.map { it.path },
        )
        assertTrue(assets.all { it.size == -1L })
    }

    @Test
    fun parseAssetsSkipsExternalDataAndBadSchemes() {
        val html = """
            <link href="https://other.example/x.css">
            <script src="//other.example/y.js"></script>
            <img src="data:image/png;base64,iVBORw0KGgo=">
            <a href="javascript:void(0)">x</a>
            <a href="mailto:a@example.com">x</a>
            <img src="ok.png">
        """.trimIndent()
        val assets = WebClient.parseAssets(html, "https://example.com/")
        assertEquals(listOf("assets/ok.png"), assets.map { it.path })
    }

    @Test
    fun parseAssetsDecodesAmpEntityAndDedupes() {
        val html = """
            <link href="style.css?a=1&amp;b=2">
            <link href="style.css?a=1&amp;b=2">
            <link href='style.css?a=1&b=2'>
        """.trimIndent()
        val assets = WebClient.parseAssets(html, "https://example.com/dir/")
        assertEquals(1, assets.size)
        assertEquals("https://example.com/dir/style.css?a=1&b=2", assets[0].sourceUrl)
    }

    @Test
    fun parseAssetsBasenameCollisionsGetSuffix() {
        val html = """
            <link href="/a/style.css">
            <link href="/b/style.css">
            <link href="/c/style.css">
        """.trimIndent()
        val assets = WebClient.parseAssets(html, "https://example.com/")
        assertEquals(
            listOf("assets/style.css", "assets/style_1.css", "assets/style_2.css"),
            assets.map { it.path },
        )
    }

    @Test
    fun parseAssetsAnchorOnlyAssetExtensions() {
        val html = """
            <a href="doc.pdf">pdf</a>
            <a href="page.html">html</a>
            <a href="notes.txt">txt</a>
            <a href="/download.zip?x=1">zip</a>
        """.trimIndent()
        val assets = WebClient.parseAssets(html, "https://example.com/docs/")
        assertEquals(
            listOf("assets/doc.pdf", "assets/notes.txt", "assets/download.zip"),
            assets.map { it.path },
        )
    }

    @Test
    fun resolveSameOriginChecksSchemeHostAndEffectivePort() {
        assertEquals(
            "https://example.com/x.css",
            WebClient.resolveSameOrigin("https://example.com/a/", "/x.css"),
        )
        assertEquals(
            "https://example.com:443/a/y",
            WebClient.resolveSameOrigin("https://example.com:443/a/", "y"),
        )
        assertNull(WebClient.resolveSameOrigin("https://example.com/", "https://other.example/x.css"))
        assertNull(WebClient.resolveSameOrigin("https://example.com/", "https://example.com:8443/x.css"))
        assertNull(WebClient.resolveSameOrigin("http://example.com/", "https://example.com/x.css"))
        assertNull(WebClient.resolveSameOrigin("https://example.com/", "data:text/plain,hi"))
        assertNull(WebClient.resolveSameOrigin("https://example.com/", "#frag"))
    }

    @Test
    fun webClientLoadAndFetchContent() {
        val pageUrl = "https://example.com/docs/page.html"
        val html = """<link href="s.css"><img src="p.png">"""
        val transport = FakeTransport(
            mapOf(
                pageUrl to html.toByteArray(Charsets.UTF_8),
                "https://example.com/docs/s.css" to "css-bytes".toByteArray(Charsets.UTF_8),
                "https://example.com/docs/p.png" to byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0),
            ),
        )
        val snapshot = WebClient(transport).load(pageUrl)
        assertEquals("example.com", snapshot.displayName)
        assertEquals(pageUrl, snapshot.sourceUrl)
        assertEquals("docs/page.html", snapshot.entries[0].path)
        assertEquals(html.toByteArray(Charsets.UTF_8).size.toLong(), snapshot.entries[0].size)
        assertEquals(
            listOf("docs/page.html", "assets/s.css", "assets/p.png"),
            snapshot.entries.map { it.path },
        )
        val css = WebClient(transport).fetchContent(snapshot.entries[1])
        assertArrayEquals("css-bytes".toByteArray(Charsets.UTF_8), css.bytes)
        val png = WebClient(transport).fetchContent(snapshot.entries[2])
        assertEquals(FileKind.BINARY, png.entry.kind)
        assertArrayEquals(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0), png.bytes)
    }

    // ---- ZipClient ----

    @Test
    fun zipRoundtripCreateReadExtract() {
        val files = listOf(
            "src/main.kt" to "fun main() {}".toByteArray(Charsets.UTF_8),
            "data.bin" to byteArrayOf(0, 1, 2, 3, 127),
            "empty.txt" to ByteArray(0),
        )
        val out = ByteArrayOutputStream()
        ZipClient.createZip(files, out)
        val bytes = out.toByteArray()

        val entries = ZipClient.readEntries(bytes)
        assertEquals(listOf("src/main.kt", "data.bin", "empty.txt"), entries.map { it.path })
        assertTrue(entries.all { it.sourceUrl == null })
        for ((path, expected) in files) {
            assertArrayEquals(expected, ZipClient.extract(bytes, path))
        }
        assertNull(ZipClient.extract(bytes, "missing.txt"))
    }

    @Test
    fun readEntriesSkipsTraversalEntry() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("../evil.txt"))
            zip.write("evil".toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("ok.txt"))
            zip.write("ok".toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        val entries = ZipClient.readEntries(out.toByteArray())
        assertEquals(listOf("ok.txt"), entries.map { it.path })
    }

    @Test
    fun createZipDedupesAndSkipsUnsanitizable() {
        val out = ByteArrayOutputStream()
        ZipClient.createZip(
            listOf(
                "../evil.txt" to "evil".toByteArray(Charsets.UTF_8),
                "a.txt" to "one".toByteArray(Charsets.UTF_8),
                "a.txt" to "two".toByteArray(Charsets.UTF_8),
                "a.txt" to "three".toByteArray(Charsets.UTF_8),
            ),
            out,
        )
        val bytes = out.toByteArray()
        val entries = ZipClient.readEntries(bytes)
        assertEquals(listOf("a.txt", "a_1.txt", "a_2.txt"), entries.map { it.path })
        assertArrayEquals("one".toByteArray(Charsets.UTF_8), ZipClient.extract(bytes, "a.txt"))
        assertArrayEquals("two".toByteArray(Charsets.UTF_8), ZipClient.extract(bytes, "a_1.txt"))
        assertArrayEquals("three".toByteArray(Charsets.UTF_8), ZipClient.extract(bytes, "a_2.txt"))
    }

    @Test
    fun createZipDoesNotCloseCallerStream() {
        var closes = 0
        val sink = ByteArrayOutputStream()
        val tracking = object : FilterOutputStream(sink) {
            override fun close() {
                closes++
                super.close()
            }
        }
        ZipClient.createZip(listOf("x.txt" to "x".toByteArray(Charsets.UTF_8)), tracking)
        assertEquals(0, closes)
        val bytes = sink.toByteArray()
        assertArrayEquals("x".toByteArray(Charsets.UTF_8), ZipClient.extract(bytes, "x.txt"))
    }

    @Test
    fun zipLoadAndFetchContent() {
        val zipOut = ByteArrayOutputStream()
        ZipClient.createZip(listOf("hello.txt" to "hello".toByteArray(Charsets.UTF_8)), zipOut)
        val zipBytes = zipOut.toByteArray()
        val zipUrl = "https://example.com/archive.ZIP"
        val transport = FakeTransport(mapOf(zipUrl to zipBytes))
        val client = ZipClient(transport)

        val snapshot = client.load(zipUrl, "archive.ZIP")
        assertEquals("archive", snapshot.displayName)
        assertEquals(zipUrl, snapshot.sourceUrl)
        assertEquals(listOf("hello.txt"), snapshot.entries.map { it.path })

        val content = client.fetchContent(zipUrl, snapshot.entries[0])
        assertArrayEquals("hello".toByteArray(Charsets.UTF_8), content.bytes)

        try {
            client.fetchContent(
                zipUrl,
                com.sourcegrabber.app.core.FileEntry("nope.txt", -1, FileKind.TEXT, null),
            )
            fail("expected SourceException")
        } catch (expected: SourceException) {
            assertEquals("Entry not found: nope.txt", expected.message)
        }
    }
}
