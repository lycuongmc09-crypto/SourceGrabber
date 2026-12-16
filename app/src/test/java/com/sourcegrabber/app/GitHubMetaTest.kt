package com.sourcegrabber.app

import com.sourcegrabber.app.core.GitHubMetaClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class GitHubMetaTest {

    @Test
    fun `parse full fixture with all fields`() {
        val meta = GitHubMetaClient.parse(
            """{"full_name":"octo/hello","description":"A hello repo","stargazers_count":123,
            "forks_count":45,"language":"Kotlin","license":{"spdx_id":"MIT"},
            "default_branch":"main","updated_at":"2026-01-02T03:04:05Z",
            "html_url":"https://github.com/octo/hello","open_issues_count":7}"""
        )
        assertNotNull(meta)
        assertEquals("octo/hello", meta!!.fullName)
        assertEquals("A hello repo", meta.description)
        assertEquals(123, meta.stars)
        assertEquals(45, meta.forks)
        assertEquals("Kotlin", meta.language)
        assertEquals("MIT", meta.license)
        assertEquals("main", meta.defaultBranch)
        assertEquals("2026-01-02T03:04:05Z", meta.updatedAt)
        assertEquals("https://github.com/octo/hello", meta.htmlUrl)
        assertEquals(7, meta.openIssues)
    }

    @Test
    fun `parse minimal fixture with nulls`() {
        val meta = GitHubMetaClient.parse(
            """{"full_name":"octo/min","description":null,"language":null,"license":null}"""
        )
        assertNotNull(meta)
        assertEquals("octo/min", meta!!.fullName)
        assertNull(meta.description)
        assertEquals(0, meta.stars)
        assertEquals(0, meta.forks)
        assertNull(meta.language)
        assertNull(meta.license)
        assertNull(meta.defaultBranch)
        assertNull(meta.updatedAt)
        assertNull(meta.htmlUrl)
        assertEquals(0, meta.openIssues)
    }

    @Test
    fun `parse invalid JSON returns null`() {
        assertNull(GitHubMetaClient.parse("not json {"))
        assertNull(GitHubMetaClient.parse(""))
    }

    @Test
    fun `parse missing full_name returns null`() {
        assertNull(GitHubMetaClient.parse("""{"description":"x","stargazers_count":1}"""))
    }

    @Test
    fun `license null when absent`() {
        val meta = GitHubMetaClient.parse("""{"full_name":"octo/nolicense"}""")
        assertNotNull(meta)
        assertNull(meta!!.license)
    }
}
