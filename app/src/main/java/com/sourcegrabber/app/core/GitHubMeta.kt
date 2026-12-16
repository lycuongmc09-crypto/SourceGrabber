package com.sourcegrabber.app.core

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

data class RepoMeta(
    val fullName: String,
    val description: String?,
    val stars: Int,
    val forks: Int,
    val language: String?,
    val license: String?,
    val defaultBranch: String?,
    val updatedAt: String?,
    val htmlUrl: String?,
    val openIssues: Int,
)

class GitHubMetaClient(
    private val transport: HttpTransport,
    private val token: String? = null,
) {
    fun load(owner: String, repo: String): RepoMeta {
        val url = "https://api.github.com/repos/${Urls.encodeSegment(owner)}/${Urls.encodeSegment(repo)}"
        val headers = buildMap {
            put("Accept", "application/vnd.github+json")
            put("User-Agent", "SourceGrabber/1.0")
            if (!token.isNullOrBlank()) put("Authorization", "Bearer $token")
        }
        val json = transport.getText(url, headers)
        return parse(json) ?: throw SourceException("Invalid GitHub repo metadata for $owner/$repo")
    }

    companion object {
        fun parse(json: String): RepoMeta? = try {
            val root = JsonParser.parseString(json).asJsonObject
            val fullName = root.stringOrNull("full_name")?.takeIf { it.isNotBlank() } ?: return null
            RepoMeta(
                fullName = fullName,
                description = root.stringOrNull("description"),
                stars = root.intOrDefault("stargazers_count"),
                forks = root.intOrDefault("forks_count"),
                language = root.stringOrNull("language"),
                license = (root.get("license") as? JsonObject)?.stringOrNull("spdx_id"),
                defaultBranch = root.stringOrNull("default_branch"),
                updatedAt = root.stringOrNull("updated_at"),
                htmlUrl = root.stringOrNull("html_url"),
                openIssues = root.intOrDefault("open_issues_count"),
            )
        } catch (e: Exception) {
            null
        }

        private fun JsonObject.stringOrNull(name: String): String? {
            val el: JsonElement? = get(name)
            return if (el != null && el.isJsonPrimitive && el.asJsonPrimitive.isString) el.asString else null
        }

        private fun JsonObject.intOrDefault(name: String): Int {
            val el: JsonElement? = get(name)
            return if (el != null && el.isJsonPrimitive && el.asJsonPrimitive.isNumber) el.asInt else 0
        }
    }
}
