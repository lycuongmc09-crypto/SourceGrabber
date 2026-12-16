package com.sourcegrabber.app

import com.sourcegrabber.app.core.FileKind
import com.sourcegrabber.app.core.GitHubClient
import com.sourcegrabber.app.core.HttpTransport
import com.sourcegrabber.app.core.SourceException
import com.sourcegrabber.app.core.SourceRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubClientTest {

    private val treeJson = """
        {
          "sha": "abc123",
          "truncated": false,
          "tree": [
            {"path": "README.md", "type": "blob", "size": 1234},
            {"path": "src/main", "type": "tree"},
            {"path": "src/main/Main.kt", "type": "blob", "size": 567},
            {"path": "src/main/logo.png", "type": "blob", "size": 8901},
            {"path": "src/main/no-size.txt", "type": "blob"},
            {"path": "vendor/lib", "type": "commit", "size": 42}
          ]
        }
    """.trimIndent()

    @Test
    fun `parseTreeJson keeps blob entries only`() {
        val entries = GitHubClient.parseTreeJson(treeJson, "octo", "hello", "main")
        assertEquals(
            listOf("README.md", "src/main/Main.kt", "src/main/logo.png", "src/main/no-size.txt"),
            entries.map { it.path },
        )
    }

    @Test
    fun `parseTreeJson strips subPath prefix but keeps full path in sourceUrl`() {
        val entries = GitHubClient.parseTreeJson(treeJson, "octo", "hello", "main", "src/main")
        assertEquals(
            listOf("Main.kt", "logo.png", "no-size.txt"),
            entries.map { it.path },
        )
        assertEquals(
            "https://raw.githubusercontent.com/octo/hello/main/src/main/Main.kt",
            entries[0].sourceUrl,
        )
        assertEquals(
            "https://raw.githubusercontent.com/octo/hello/main/src/main/logo.png",
            entries[1].sourceUrl,
        )
    }

    @Test
    fun `parseTreeJson assigns binary kind to png and text kind to kt`() {
        val entries = GitHubClient.parseTreeJson(treeJson, "octo", "hello", "main")
        assertEquals(FileKind.TEXT, entries.first { it.path.endsWith(".kt") }.kind)
        assertEquals(FileKind.BINARY, entries.first { it.path.endsWith(".png") }.kind)
    }

    @Test
    fun `parseTreeJson parses size and defaults missing size to -1`() {
        val entries = GitHubClient.parseTreeJson(treeJson, "octo", "hello", "main")
        assertEquals(1234L, entries.first { it.path == "README.md" }.size)
        assertEquals(567L, entries.first { it.path.endsWith("Main.kt") }.size)
        assertEquals(-1L, entries.first { it.path.endsWith("no-size.txt") }.size)
    }

    @Test
    fun `parseTreeJson returns empty list when tree is missing`() {
        // Empty-but-valid tree is fine; a response with no tree list is an error, not "no files".
        assertTrue(GitHubClient.parseTreeJson("""{"tree": []}""", "octo", "hello", "main").isEmpty())
        try {
            GitHubClient.parseTreeJson("{}", "octo", "hello", "main")
            org.junit.Assert.fail("expected SourceException")
        } catch (expected: SourceException) {
            // expected
        }
    }

    @Test
    fun `splitBranchAndRest resolves slash branch by longest matching prefix`() {
        val branches = setOf("main", "feature/foo")
        val isBranch: (String) -> Boolean = { it in branches }
        assertEquals(
            "feature/foo" to "src/App.kt",
            GitHubClient.splitBranchAndRest("feature/foo/src/App.kt", requireRest = true, isBranch = isBranch),
        )
        assertEquals(
            "main" to "README.md",
            GitHubClient.splitBranchAndRest("main/README.md", requireRest = true, isBranch = isBranch),
        )
        assertEquals(
            "feature/foo" to "",
            GitHubClient.splitBranchAndRest("feature/foo", requireRest = false, isBranch = isBranch),
        )
        assertNull(GitHubClient.splitBranchAndRest("nope/x.kt", requireRest = true, isBranch = isBranch))
        assertNull(GitHubClient.splitBranchAndRest("main", requireRest = true, isBranch = isBranch))
    }

    @Test
    fun `parseDefaultBranch returns default_branch when present`() {
        assertEquals("develop", GitHubClient.parseDefaultBranch("""{"default_branch": "develop"}"""))
    }

    @Test
    fun `parseDefaultBranch returns null when missing or blank`() {
        assertNull(GitHubClient.parseDefaultBranch("""{"name": "hello"}"""))
        assertNull(GitHubClient.parseDefaultBranch("""{"default_branch": ""}"""))
    }

    @Test
    fun `parseTreeTruncated reflects truncated flag`() {
        assertTrue(GitHubClient.parseTreeTruncated("""{"tree": [], "truncated": true}"""))
        assertFalse(GitHubClient.parseTreeTruncated("""{"tree": [], "truncated": false}"""))
        assertFalse(GitHubClient.parseTreeTruncated("""{"tree": []}"""))
    }

    @Test
    fun `rawUrl encodes spaces and hashes but preserves path slashes`() {
        assertEquals(
            "https://raw.githubusercontent.com/octo/hello/main/dir/my%20file%20%231.kt",
            GitHubClient.rawUrl("octo", "hello", "main", "dir/my file #1.kt"),
        )
    }

    private class FakeTransport(
        private val handler: (String) -> String,
    ) : HttpTransport {
        val urls = mutableListOf<String>()
        val headersSeen = mutableListOf<Map<String, String>>()
        override fun get(url: String, headers: Map<String, String>, maxBytes: Long): ByteArray {
            urls += url
            headersSeen += headers
            return handler(url).toByteArray(Charsets.UTF_8)
        }
    }

    private fun truncatedSetup(childFails: Boolean = false): FakeTransport {
        val rootTree = """{"tree":[{"path":"README.md","type":"blob","size":10},{"path":"src","type":"tree","sha":"dirsha"}]}"""
        return FakeTransport { url ->
            when {
                "/branches/" in url -> """{"name":"main"}"""
                "recursive=1" in url ->
                    """{"truncated":true,"tree":[{"path":"README.md","type":"blob","size":10},{"path":"src","type":"tree","sha":"dirsha"}]}"""
                url.endsWith("/git/trees/main") -> rootTree
                url.endsWith("/git/trees/dirsha") ->
                    if (childFails) throw RuntimeException("child failed")
                    else """{"tree":[{"path":"Main.kt","type":"blob","size":567}]}"""
                else -> throw AssertionError("unexpected url $url")
            }
        }
    }

    @Test
    fun `load falls back to BFS when recursive tree is truncated`() {
        val transport = truncatedSetup()
        val snapshot = GitHubClient(transport, token = "tok")
            .load(SourceRef.GitHub("octo", "hello", branch = "main"))
        assertFalse(snapshot.truncated)
        assertEquals(listOf("README.md", "src/Main.kt"), snapshot.entries.map { it.path })
        assertEquals(
            "https://raw.githubusercontent.com/octo/hello/main/README.md",
            snapshot.entries[0].sourceUrl,
        )
        assertEquals(
            "https://raw.githubusercontent.com/octo/hello/main/src/Main.kt",
            snapshot.entries[1].sourceUrl,
        )
        assertEquals(567L, snapshot.entries[1].size)
        assertTrue(transport.urls.any { it.endsWith("/git/trees/main") })
        assertTrue(transport.urls.any { it.endsWith("/git/trees/dirsha") })
        assertTrue(transport.headersSeen.all { it["Authorization"] == "Bearer tok" })
    }

    @Test
    fun `load keeps gathered entries and marks truncated when a child tree fails`() {
        val snapshot = GitHubClient(truncatedSetup(childFails = true))
            .load(SourceRef.GitHub("octo", "hello", branch = "main"))
        assertTrue(snapshot.truncated)
        assertEquals(listOf("README.md"), snapshot.entries.map { it.path })
    }

    @Test
    fun `load uses one recursive request when tree is not truncated`() {
        val transport = FakeTransport { url ->
            when {
                "/branches/" in url -> """{"name":"main"}"""
                "recursive=1" in url ->
                    """{"truncated":false,"tree":[{"path":"README.md","type":"blob","size":10}]}"""
                else -> throw AssertionError("unexpected url $url")
            }
        }
        val snapshot = GitHubClient(transport)
            .load(SourceRef.GitHub("octo", "hello", branch = "main"))
        assertFalse(snapshot.truncated)
        assertEquals(listOf("README.md"), snapshot.entries.map { it.path })
        // branch-exists check + single recursive tree request, no BFS calls
        assertEquals(2, transport.urls.size)
        assertEquals(1, transport.urls.count { "recursive=1" in it })
    }

    @Test
    fun `rawUrl encodes branch as a single segment`() {
        assertEquals(
            "https://raw.githubusercontent.com/octo/hello/feature%2Ffoo/README.md",
            GitHubClient.rawUrl("octo", "hello", "feature/foo", "README.md"),
        )
    }
}
