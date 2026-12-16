package com.sourcegrabber.app

import com.sourcegrabber.app.core.FileEntry
import com.sourcegrabber.app.core.FileKind
import com.sourcegrabber.app.core.SourceRef
import com.sourcegrabber.app.core.SourceSnapshot
import com.sourcegrabber.app.data.SessionCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionCodecTest {
    private val snapshot = SourceSnapshot(
        displayName = "repo", sourceUrl = "https://github.com/o/r",
        entries = listOf(
            FileEntry("a.kt", 10, FileKind.TEXT, "https://raw/a.kt"),
            FileEntry("b.bin", -1, FileKind.BINARY, null),
        ),
        resolvedBranch = "feature/x", resolvedSubPath = "src/main", truncated = true,
    )

    private fun roundtrip(ref: SourceRef, snap: SourceSnapshot = snapshot) {
        assertEquals(
            com.sourcegrabber.app.data.SavedSession(ref, snap),
            SessionCodec.decode(SessionCodec.encode(ref, snap)),
        )
    }

    @Test fun roundtripGitHub() = roundtrip(SourceRef.GitHub("o", "r", "main", "src"))
    @Test fun roundtripGitHubFile() = roundtrip(SourceRef.GitHubFile("o", "r", "main", "src/a.kt"))
    @Test fun roundtripRawFile() = roundtrip(SourceRef.RawFile("https://x/a.kt", "a.kt"))
    @Test fun roundtripWebPage() = roundtrip(SourceRef.WebPage("https://example.com/page"))
    @Test fun roundtripZipFile() = roundtrip(SourceRef.ZipFileRef("https://x/a.zip", "a.zip"))
    @Test fun roundtripGitLab() = roundtrip(SourceRef.GitLab("gitlab.com", "group/proj", "main", "src"))
    @Test fun roundtripGitLabSelfHosted() =
        roundtrip(SourceRef.GitLab("http://git.local:8080", "group/proj", null, ""))
    @Test fun roundtripGitLabFile() =
        roundtrip(SourceRef.GitLabFile("gitlab.example.com", "group/proj", "dev", "src/a.kt"))
    @Test fun roundtripGist() {
        roundtrip(SourceRef.Gist("abc123"))
        roundtrip(SourceRef.Gist("abc123", "Main.kt"))
    }
    @Test fun roundtripTarFileRef() = roundtrip(SourceRef.TarFileRef("https://x/a.tar.gz", "a.tar.gz"))

    @Test fun roundtripNullBranchAndNullResolved() {
        val snap = snapshot.copy(resolvedBranch = null, resolvedSubPath = null, truncated = false)
        roundtrip(SourceRef.GitHub("o", "r", null), snap)
        roundtrip(SourceRef.GitHubFile("o", "r", null, "a.kt"), snap)
    }

    @Test fun capsEntriesAt20000() {
        val big = snapshot.copy(entries = List(20005) { FileEntry("f$it.kt", it.toLong()) })
        val decoded = SessionCodec.decode(SessionCodec.encode(SourceRef.WebPage("https://x"), big))
        assertEquals(20000, decoded?.snapshot?.entries?.size)
        assertEquals("f19999.kt", decoded?.snapshot?.entries?.lastOrNull()?.path)
    }

    @Test fun malformedJsonReturnsNull() {
        assertNull(SessionCodec.decode("{not json"))
        assertNull(SessionCodec.decode(""))
        assertNull(SessionCodec.decode("[]"))
    }

    @Test fun unknownTypeReturnsNull() {
        val json = """{"ref":{"type":"mystery","url":"https://x"},"snapshot":{"displayName":"d","sourceUrl":"u","entries":[]}}"""
        assertNull(SessionCodec.decode(json))
    }

    @Test fun missingOptionalFieldsUseDefaults() {
        val json = """{"ref":{"type":"github","owner":"o","repo":"r"},"snapshot":{"entries":[{"path":"a.kt"}]}}"""
        val decoded = SessionCodec.decode(json)
        assertEquals(SourceRef.GitHub("o", "r", null, ""), decoded?.ref)
        assertEquals("", decoded?.snapshot?.displayName)
        assertEquals("", decoded?.snapshot?.sourceUrl)
        assertNull(decoded?.snapshot?.resolvedBranch)
        assertNull(decoded?.snapshot?.resolvedSubPath)
        assertTrue(decoded?.snapshot?.truncated == false)
        assertEquals(FileEntry("a.kt", -1, FileKind.TEXT, null), decoded?.snapshot?.entries?.singleOrNull())
    }
}
