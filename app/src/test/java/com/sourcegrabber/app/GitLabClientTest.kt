package com.sourcegrabber.app

import com.sourcegrabber.app.core.FileEntry
import com.sourcegrabber.app.core.FileKind
import com.sourcegrabber.app.core.GitLabClient
import com.sourcegrabber.app.core.HttpTransport
import com.sourcegrabber.app.core.SourceException
import com.sourcegrabber.app.core.SourceRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class GitLabClientTest {

    private class FakeTransport(private val handler: (String) -> ByteArray) : HttpTransport {
        val urls = mutableListOf<String>()
        override fun get(url: String, headers: Map<String, String>, maxBytes: Long): ByteArray {
            urls += url
            return handler(url)
        }
    }

    private fun client(handler: (String) -> ByteArray) = GitLabClient(FakeTransport(handler))

    private val treeJson = """
        [
          {"path": "README.md", "type": "blob", "mode": "100644", "id": "a1"},
          {"path": "src", "type": "tree", "mode": "040000", "id": "b2"},
          {"path": "src/Main.kt", "type": "blob", "mode": "100644", "id": "c3"},
          {"path": "src/logo.png", "type": "blob", "mode": "100644", "id": "d4"}
        ]
    """.trimIndent()

    @Test
    fun `load resolves default branch from project API`() {
        val fake = FakeTransport { url ->
            when {
                url.contains("/api/v4/projects/") && !url.contains("/repository/tree") ->
                    """{"id":1,"default_branch":"develop"}""".toByteArray()
                url.contains("ref=develop") -> treeJson.toByteArray()
                else -> "".toByteArray()
            }
        }
        val snap = GitLabClient(fake).load(SourceRef.GitLab("gitlab.com", "group/proj"))
        assertEquals("develop", snap.resolvedBranch)
        assertEquals("proj", snap.displayName)
        assertEquals("https://gitlab.com/group/proj/-/tree/develop", snap.sourceUrl)
        assertTrue(fake.urls[0].contains("/api/v4/projects/group%2Fproj"))
        assertTrue(fake.urls[1].contains("page=1"))
    }

    @Test
    fun `load maps tree entries with raw urls and kinds`() {
        val snap = client { treeJson.toByteArray() }
            .load(SourceRef.GitLab("gitlab.example.com", "g/p", "main"))
        assertEquals(listOf("README.md", "src/Main.kt", "src/logo.png"), snap.entries.map { it.path })
        assertEquals("https://gitlab.example.com/g/p/-/raw/main/src/Main.kt", snap.entries[1].sourceUrl)
        assertEquals(FileKind.TEXT, snap.entries[1].kind)
        assertEquals(FileKind.BINARY, snap.entries[2].kind)
        assertEquals(-1L, snap.entries[0].size)
    }

    @Test
    fun `load strips subPath prefix but keeps full path in sourceUrl`() {
        val snap = client { treeJson.toByteArray() }
            .load(SourceRef.GitLab("gitlab.com", "g/p", "main", "src"))
        assertEquals(listOf("Main.kt", "logo.png"), snap.entries.map { it.path })
        assertEquals("https://gitlab.com/g/p/-/raw/main/src/Main.kt", snap.entries[0].sourceUrl)
        assertEquals("src", snap.resolvedSubPath)
    }

    @Test
    fun `load paginates until short page`() {
        val page1 = (1..100).joinToString(",") { """{"path":"f%03d.txt","type":"blob","mode":"100644","id":"x"}""".format(it) }
        val page2 = """{"path":"z.txt","type":"blob","mode":"100644","id":"y"}"""
        val fake = FakeTransport { url ->
            if (url.contains("&page=1")) "[$page1]".toByteArray() else "[$page2]".toByteArray()
        }
        val snap = GitLabClient(fake).load(SourceRef.GitLab("gitlab.com", "g/p", "main"))
        assertEquals(101, snap.entries.size)
        assertEquals("z.txt", snap.entries.last().path)
        assertFalse(snap.truncated)
        assertEquals(2, fake.urls.size)
    }

    @Test
    fun `load throws on empty tree`() {
        try {
            client { "[]".toByteArray() }.load(SourceRef.GitLab("gitlab.com", "g/p", "main"))
            fail("expected SourceException")
        } catch (expected: SourceException) { }
    }

    @Test
    fun `load throws on invalid JSON`() {
        try {
            client { "not json".toByteArray() }.load(SourceRef.GitLab("gitlab.com", "g/p", "main"))
            fail("expected SourceException")
        } catch (expected: SourceException) {
            assertEquals("Không đọc được dữ liệu GitLab", expected.message)
        }
    }

    @Test
    fun `loadFile resolves branch and builds entry`() {
        val fake = FakeTransport { url ->
            if (url.contains("/repository/tree")) "[]".toByteArray()
            else """{"default_branch":"main"}""".toByteArray()
        }
        val snap = GitLabClient(fake).loadFile(SourceRef.GitLabFile("gitlab.com", "g/p", null, "src/App.kt"))
        assertEquals("main", snap.resolvedBranch)
        assertEquals("App.kt", snap.displayName)
        assertEquals("https://gitlab.com/g/p/-/blob/main/src/App.kt", snap.sourceUrl)
        assertEquals("https://gitlab.com/g/p/-/raw/main/src/App.kt", snap.entries.single().sourceUrl)
    }

    @Test
    fun `fetchContent uses sourceUrl and detects kind`() {
        val c = client { "hello".toByteArray() }
        val entry = FileEntry(path = "a.kt", sourceUrl = "https://gitlab.com/g/p/-/raw/main/a.kt")
        val content = c.fetchContent("gitlab.com", "g/p", "main", entry)
        assertEquals("hello", content.text)
        assertEquals(FileKind.TEXT, content.entry.kind)
    }

    @Test
    fun `fetchContent builds raw url when sourceUrl missing`() {
        val fake = FakeTransport { "x".toByteArray() }
        GitLabClient(fake).fetchContent("gitlab.com", "g/p", "main", FileEntry(path = "dir/my file.kt"))
        assertEquals("https://gitlab.com/g/p/-/raw/main/dir/my%20file.kt", fake.urls.single())
    }

    @Test
    fun `encodeProject encodes slashes and spaces`() {
        assertEquals("group%2Fmy%20proj", GitLabClient.encodeProject("group/my proj"))
    }

    @Test
    fun `entries sorted by path`() {
        val unsorted = """[{"path":"b.txt","type":"blob"},{"path":"a.txt","type":"blob"}]"""
        val snap = client { unsorted.toByteArray() }.load(SourceRef.GitLab("gitlab.com", "g/p", "main"))
        assertEquals(listOf("a.txt", "b.txt"), snap.entries.map { it.path })
    }
}
