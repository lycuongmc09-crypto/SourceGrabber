package com.sourcegrabber.app

import com.sourcegrabber.app.core.FileEntry
import com.sourcegrabber.app.core.FileKind
import com.sourcegrabber.app.core.GistClient
import com.sourcegrabber.app.core.HttpTransport
import com.sourcegrabber.app.core.SourceException
import com.sourcegrabber.app.core.SourceRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.charset.StandardCharsets

class GistClientTest {

    private class FakeTransport(var response: ByteArray) : HttpTransport {
        var lastUrl: String? = null
        var lastHeaders: Map<String, String> = emptyMap()

        override fun get(url: String, headers: Map<String, String>, maxBytes: Long): ByteArray {
            lastUrl = url
            lastHeaders = headers
            return response
        }
    }

    private fun gistJson(): String = """
        {
          "id": "0123456789abcdef",
          "files": {
            "main.kt": {
              "filename": "main.kt", "type": "text/plain", "language": "Kotlin",
              "raw_url": "https://gist.githubusercontent.com/u/0123/raw/main.kt",
              "size": 42, "truncated": false, "content": "x"
            }
          }
        }
    """.trimIndent()

    @Test
    fun `load single file requests gist api and builds snapshot`() {
        val transport = FakeTransport(gistJson().toByteArray(StandardCharsets.UTF_8))
        val snapshot = GistClient(transport).load(SourceRef.Gist("0123456789abcdef"))
        assertEquals("https://api.github.com/gists/0123456789abcdef", transport.lastUrl)
        assertEquals("application/vnd.github+json", transport.lastHeaders["Accept"])
        assertEquals("gist-01234567", snapshot.displayName)
        assertEquals("https://gist.github.com/0123456789abcdef", snapshot.sourceUrl)
        assertEquals(1, snapshot.entries.size)
        val entry = snapshot.entries[0]
        assertEquals("main.kt", entry.path)
        assertEquals(42L, entry.size)
        assertEquals(FileKind.TEXT, entry.kind)
        assertEquals("https://gist.githubusercontent.com/u/0123/raw/main.kt", entry.sourceUrl)
    }

    @Test
    fun `load multiple files sorted by path`() {
        val json = """
            {"files": {
              "b.txt": {"filename":"b.txt","size":2,"raw_url":"https://example.com/b.txt","truncated":false,"language":"Text"},
              "a.kt": {"filename":"a.kt","size":1,"raw_url":"https://example.com/a.kt","truncated":false,"language":"Kotlin"},
              "c.png": {"filename":"c.png","size":3,"raw_url":"https://example.com/c.png","truncated":false,"language":null}
            }}
        """.trimIndent()
        val transport = FakeTransport(json.toByteArray(StandardCharsets.UTF_8))
        val snapshot = GistClient(transport).load(SourceRef.Gist("abc12345xyz"))
        assertEquals(listOf("a.kt", "b.txt", "c.png"), snapshot.entries.map { it.path })
        assertEquals(FileKind.BINARY, snapshot.entries[2].kind)
    }

    @Test
    fun `auth header present when token non-blank`() {
        val transport = FakeTransport(gistJson().toByteArray(StandardCharsets.UTF_8))
        GistClient(transport, "secret-token").load(SourceRef.Gist("0123456789abcdef"))
        assertEquals("Bearer secret-token", transport.lastHeaders["Authorization"])
    }

    @Test
    fun `auth header absent when token null or blank`() {
        val t1 = FakeTransport(gistJson().toByteArray(StandardCharsets.UTF_8))
        GistClient(t1).load(SourceRef.Gist("0123456789abcdef"))
        assertFalse(t1.lastHeaders.containsKey("Authorization"))
        val t2 = FakeTransport(gistJson().toByteArray(StandardCharsets.UTF_8))
        GistClient(t2, "  ").load(SourceRef.Gist("0123456789abcdef"))
        assertFalse(t2.lastHeaders.containsKey("Authorization"))
    }

    @Test
    fun `empty or missing files throws`() {
        for (json in listOf("""{"files":{}}""", """{}""", """{"files":[]}""")) {
            val transport = FakeTransport(json.toByteArray(StandardCharsets.UTF_8))
            try {
                GistClient(transport).load(SourceRef.Gist("0123456789abcdef"))
                fail("expected SourceException for $json")
            } catch (e: SourceException) {
                assertEquals("Gist trống hoặc không đọc được", e.message)
            }
        }
    }

    @Test
    fun `invalid JSON throws`() {
        val transport = FakeTransport("not json {".toByteArray(StandardCharsets.UTF_8))
        try {
            GistClient(transport).load(SourceRef.Gist("0123456789abcdef"))
            fail("expected SourceException")
        } catch (e: SourceException) {
            assertEquals("Không đọc được dữ liệu Gist", e.message)
        }
    }

    @Test
    fun `fetchContent uses sourceUrl and headers and returns bytes`() {
        val content = "hello gist".toByteArray(StandardCharsets.UTF_8)
        val transport = FakeTransport(content)
        val entry = FileEntry("main.kt", 42, FileKind.TEXT, "https://gist.githubusercontent.com/u/0123/raw/main.kt")
        val result = GistClient(transport, "tok").fetchContent(entry)
        assertEquals(entry.sourceUrl, transport.lastUrl)
        assertEquals("Bearer tok", transport.lastHeaders["Authorization"])
        assertTrue(content.contentEquals(result.bytes))
        assertEquals(FileKind.TEXT, result.entry.kind)
    }

    @Test
    fun `fetchContent without sourceUrl throws`() {
        val transport = FakeTransport(ByteArray(0))
        try {
            GistClient(transport).fetchContent(FileEntry("main.kt"))
            fail("expected SourceException")
        } catch (e: SourceException) {
            // expected
        }
        assertEquals(null, transport.lastUrl)
    }
}
