package com.sourcegrabber.app

import com.sourcegrabber.app.core.SourceException
import com.sourcegrabber.app.core.SourceRef
import com.sourcegrabber.app.core.SourceUrlParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlParserTest {

    private fun parseOk(raw: String): SourceRef = SourceUrlParser.parse(raw).getOrThrow()

    private fun assertInvalid(raw: String) {
        val result = SourceUrlParser.parse(raw)
        assertTrue("expected failure for: $raw", result.isFailure)
        assertTrue(result.exceptionOrNull() is SourceException)
    }

    @Test
    fun githubRepo() {
        assertEquals(
            SourceRef.GitHub(owner = "Kotlin", repo = "kotlin"),
            parseOk("https://github.com/Kotlin/kotlin"),
        )
        assertEquals(
            SourceRef.GitHub(owner = "owner", repo = "repo"),
            parseOk("https://www.github.com/owner/repo/"),
        )
    }

    @Test
    fun githubDotGitSuffixStripped() {
        assertEquals(
            SourceRef.GitHub(owner = "owner", repo = "repo"),
            parseOk("https://github.com/owner/repo.git"),
        )
    }

    @Test
    fun githubTreeWithSubPath() {
        assertEquals(
            SourceRef.GitHub(owner = "owner", repo = "repo", branch = "main", subPath = "src/main"),
            parseOk("https://github.com/owner/repo/tree/main/src/main"),
        )
        assertEquals(
            SourceRef.GitHub(owner = "owner", repo = "repo", branch = "dev", subPath = ""),
            parseOk("https://github.com/owner/repo/tree/dev"),
        )
    }

    @Test
    fun githubBlobFile() {
        assertEquals(
            SourceRef.GitHubFile(owner = "owner", repo = "repo", branch = "main", path = "README.md"),
            parseOk("https://github.com/owner/repo/blob/main/README.md"),
        )
    }

    @Test
    fun githubRawSegmentFile() {
        assertEquals(
            SourceRef.GitHubFile(owner = "owner", repo = "repo", branch = "main", path = "src/A.kt"),
            parseOk("https://github.com/owner/repo/raw/main/src/A.kt"),
        )
    }

    @Test
    fun rawGitHubContentFile() {
        assertEquals(
            SourceRef.GitHubFile(owner = "owner", repo = "repo", branch = "v1.0", path = "path/File.kt"),
            parseOk("https://raw.githubusercontent.com/owner/repo/v1.0/path/File.kt"),
        )
    }

    @Test
    fun percentDecodedSegmentsAndPlusStaysPlus() {
        assertEquals(
            SourceRef.GitHubFile(owner = "owner", repo = "repo", branch = "main", path = "My File.kt"),
            parseOk("https://github.com/owner/repo/blob/main/My%20File.kt"),
        )
        assertEquals(
            SourceRef.GitHubFile(owner = "owner", repo = "repo", branch = "main", path = "a+b.kt"),
            parseOk("https://github.com/owner/repo/blob/main/a+b.kt"),
        )
    }

    @Test
    fun noSchemePrependsHttps() {
        assertEquals(
            SourceRef.GitHub(owner = "owner", repo = "repo"),
            parseOk("github.com/owner/repo"),
        )
        assertEquals(
            SourceRef.WebPage("https://example.com/page"),
            parseOk("example.com/page"),
        )
    }

    @Test
    fun zipUrlKeepsQueryAndDecodesFileName() {
        assertEquals(
            SourceRef.ZipFileRef(
                url = "https://example.com/files/My%20Archive.zip?token=abc",
                fileName = "My Archive.zip",
            ),
            parseOk("https://example.com/files/My%20Archive.zip?token=abc#frag"),
        )
        assertEquals(
            SourceRef.ZipFileRef(url = "https://example.com/A.ZIP", fileName = "A.ZIP"),
            parseOk("https://example.com/A.ZIP"),
        )
    }

    @Test
    fun githubZipPathIsZipRef() {
        assertEquals(
            SourceRef.ZipFileRef(
                url = "https://github.com/owner/repo/releases/download/v1/a.zip?x=1",
                fileName = "a.zip",
            ),
            parseOk("https://github.com/owner/repo/releases/download/v1/a.zip?x=1"),
        )
    }

    @Test
    fun genericWebUsesNormalizedUrl() {
        assertEquals(
            SourceRef.WebPage("https://example.com/some/page?x=1"),
            parseOk("https://example.com/some/page?x=1#frag"),
        )
    }

    @Test
    fun githubOtherPathIsWebPageWithoutQuery() {
        assertEquals(
            SourceRef.WebPage("https://github.com/owner/repo/issues"),
            parseOk("https://github.com/owner/repo/issues?q=bug#top"),
        )
    }

    @Test
    fun invalidInputsFail() {
        assertInvalid("")
        assertInvalid("   ")
        assertInvalid("ftp://example.com/file.zip")
        assertInvalid("https://github.com/owner")
        assertInvalid("https://github.com/owner/")
        assertInvalid("https://github.com/owner/my repo")
        assertInvalid("https://github.com/owner/repo/blob/main")
        assertInvalid("https://github.com/owner/..")
        assertInvalid("mailto:someone@example.com")
    }
}
