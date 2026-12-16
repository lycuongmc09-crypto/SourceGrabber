package com.sourcegrabber.app

import com.sourcegrabber.app.core.SourceRef
import com.sourcegrabber.app.core.SourceUrlParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlParserProvidersTest {

    private fun parse(url: String): SourceRef =
        SourceUrlParser.parse(url).getOrThrow()

    @Test
    fun `gitlab project root`() {
        val ref = parse("https://gitlab.com/group/repo")
        assertEquals(SourceRef.GitLab("gitlab.com", "group/repo"), ref)
    }

    @Test
    fun `gitlab tree with sub path`() {
        val ref = parse("https://gitlab.com/group/sub/repo/-/tree/main/src/lib")
        assertEquals(
            SourceRef.GitLab("gitlab.com", "group/sub/repo", "main", "src/lib"),
            ref,
        )
    }

    @Test
    fun `gitlab blob becomes file ref`() {
        val ref = parse("https://gitlab.com/group/repo/-/blob/dev/app/Main.kt")
        assertEquals(
            SourceRef.GitLabFile("gitlab.com", "group/repo", "dev", "app/Main.kt"),
            ref,
        )
    }

    @Test
    fun `self hosted gitlab marker path`() {
        val ref = parse("https://git.example.com/team/proj/-/tree/release")
        assertEquals(SourceRef.GitLab("git.example.com", "team/proj", "release"), ref)
    }

    @Test
    fun `self hosted gitlab keeps port and scheme`() {
        val ref = parse("http://git.example.com:8080/team/proj/-/tree/main")
        assertEquals(SourceRef.GitLab("http://git.example.com:8080", "team/proj", "main"), ref)
        assertEquals("http://git.example.com:8080/team/proj/-/tree/main", ref.canonicalUrl())
    }

    @Test
    fun `gitlab clone suffix stripped`() {
        assertEquals(SourceRef.GitLab("gitlab.com", "group/repo"), parse("https://gitlab.com/group/repo.git"))
    }

    @Test
    fun `gist with and without user segment`() {
        assertEquals(SourceRef.Gist("abc123def456"), parse("https://gist.github.com/abc123def456"))
        assertEquals(SourceRef.Gist("abc123def456"), parse("https://gist.github.com/octocat/abc123def456"))
    }

    @Test
    fun `gist profile page stays web page`() {
        assertTrue(parse("https://gist.github.com/octocat") is SourceRef.WebPage)
    }

    @Test
    fun `gist revision path stays web page`() {
        assertTrue(parse("https://gist.github.com/octocat/abc123def456/deadbeef") is SourceRef.WebPage)
    }

    @Test
    fun `tar and tgz links become archive refs`() {
        val tar = parse("https://example.com/releases/source.tar.gz")
        assertEquals("source.tar.gz", (tar as SourceRef.TarFileRef).fileName)
        assertTrue(parse("https://example.com/source.tgz") is SourceRef.TarFileRef)
    }

    @Test
    fun `github release tar asset becomes archive ref`() {
        val ref = parse("https://github.com/owner/repo/releases/download/v1/source.tar.gz")
        assertTrue(ref is SourceRef.TarFileRef)
    }

    @Test
    fun `github blob with tar name stays a file`() {
        val ref = parse("https://github.com/owner/repo/blob/main/data.tar.gz")
        assertTrue(ref is SourceRef.GitHubFile)
    }
}
