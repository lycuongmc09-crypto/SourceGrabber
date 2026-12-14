package com.sourcegrabber.app

import com.sourcegrabber.app.core.FileKind
import com.sourcegrabber.app.core.GitHubClient
import com.sourcegrabber.app.core.SourceException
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

    @Test
    fun `rawUrl encodes branch as a single segment`() {
        assertEquals(
            "https://raw.githubusercontent.com/octo/hello/feature%2Ffoo/README.md",
            GitHubClient.rawUrl("octo", "hello", "feature/foo", "README.md"),
        )
    }
}
