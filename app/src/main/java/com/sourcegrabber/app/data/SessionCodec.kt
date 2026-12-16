package com.sourcegrabber.app.data

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.sourcegrabber.app.core.FileEntry
import com.sourcegrabber.app.core.FileKind
import com.sourcegrabber.app.core.SourceRef
import com.sourcegrabber.app.core.SourceSnapshot

data class SavedSession(val ref: SourceRef, val snapshot: SourceSnapshot)

object SessionCodec {
    const val MAX_ENTRIES = 20000

    fun encode(ref: SourceRef, snapshot: SourceSnapshot): String {
        val root = JsonObject()
        root.add("ref", encodeRef(ref))
        root.add("snapshot", encodeSnapshot(snapshot))
        return root.toString()
    }

    fun decode(json: String): SavedSession? = try {
        val root = JsonParser.parseString(json).takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val refObj = root.getAsJsonObject("ref") ?: return null
        val ref = decodeRef(refObj) ?: return null
        val snapObj = root.getAsJsonObject("snapshot") ?: return null
        SavedSession(ref, decodeSnapshot(snapObj))
    } catch (_: Exception) {
        null
    }

    private fun encodeRef(ref: SourceRef): JsonObject {
        val o = JsonObject()
        when (ref) {
            is SourceRef.GitHub -> {
                o.addProperty("type", "github")
                o.addProperty("owner", ref.owner); o.addProperty("repo", ref.repo)
                if (ref.branch != null) o.addProperty("branch", ref.branch)
                o.addProperty("subPath", ref.subPath)
            }
            is SourceRef.GitHubFile -> {
                o.addProperty("type", "github_file")
                o.addProperty("owner", ref.owner); o.addProperty("repo", ref.repo)
                if (ref.branch != null) o.addProperty("branch", ref.branch)
                o.addProperty("path", ref.path)
            }
            is SourceRef.RawFile -> {
                o.addProperty("type", "raw"); o.addProperty("url", ref.url); o.addProperty("fileName", ref.fileName)
            }
            is SourceRef.WebPage -> {
                o.addProperty("type", "web"); o.addProperty("url", ref.url)
            }
            is SourceRef.ZipFileRef -> {
                o.addProperty("type", "zip"); o.addProperty("url", ref.url); o.addProperty("fileName", ref.fileName)
            }
            is SourceRef.GitLab -> {
                o.addProperty("type", "gitlab")
                o.addProperty("host", ref.host); o.addProperty("projectPath", ref.projectPath)
                if (ref.branch != null) o.addProperty("branch", ref.branch)
                o.addProperty("subPath", ref.subPath)
            }
            is SourceRef.GitLabFile -> {
                o.addProperty("type", "gitlab_file")
                o.addProperty("host", ref.host); o.addProperty("projectPath", ref.projectPath)
                if (ref.branch != null) o.addProperty("branch", ref.branch)
                o.addProperty("path", ref.path)
            }
            is SourceRef.Gist -> {
                o.addProperty("type", "gist"); o.addProperty("gistId", ref.gistId)
                if (ref.fileName != null) o.addProperty("fileName", ref.fileName)
            }
            is SourceRef.TarFileRef -> {
                o.addProperty("type", "tar"); o.addProperty("url", ref.url); o.addProperty("fileName", ref.fileName)
            }
        }
        return o
    }

    private fun decodeRef(o: JsonObject): SourceRef? {
        fun str(k: String): String? = if (o.has(k) && !o.get(k).isJsonNull) o.get(k).asString else null
        return when (str("type")) {
            "github" -> SourceRef.GitHub(str("owner") ?: "", str("repo") ?: "", str("branch"), str("subPath") ?: "")
            "github_file" -> SourceRef.GitHubFile(str("owner") ?: "", str("repo") ?: "", str("branch"), str("path") ?: "")
            "raw" -> SourceRef.RawFile(str("url") ?: "", str("fileName") ?: "")
            "web" -> SourceRef.WebPage(str("url") ?: "")
            "zip" -> SourceRef.ZipFileRef(str("url") ?: "", str("fileName") ?: "")
            "gitlab" -> str("host")?.takeIf { it.isNotBlank() }?.let { host ->
                SourceRef.GitLab(
                    host,
                    str("projectPath") ?: "",
                    str("branch"),
                    str("subPath") ?: "",
                )
            }
            "gitlab_file" -> str("host")?.takeIf { it.isNotBlank() }?.let { host ->
                SourceRef.GitLabFile(
                    host,
                    str("projectPath") ?: "",
                    str("branch"),
                    str("path") ?: "",
                )
            }
            "gist" -> str("gistId")?.takeIf { it.isNotBlank() }?.let { id -> SourceRef.Gist(id, str("fileName")) }
            "tar" -> SourceRef.TarFileRef(str("url") ?: "", str("fileName") ?: "")
            else -> null
        }
    }

    private fun encodeSnapshot(s: SourceSnapshot): JsonObject {
        val o = JsonObject()
        o.addProperty("displayName", s.displayName); o.addProperty("sourceUrl", s.sourceUrl)
        if (s.resolvedBranch != null) o.addProperty("resolvedBranch", s.resolvedBranch)
        if (s.resolvedSubPath != null) o.addProperty("resolvedSubPath", s.resolvedSubPath)
        o.addProperty("truncated", s.truncated)
        val arr = JsonArray()
        for (e in s.entries.take(MAX_ENTRIES)) {
            val eo = JsonObject()
            eo.addProperty("path", e.path); eo.addProperty("size", e.size); eo.addProperty("kind", e.kind.name)
            if (e.sourceUrl != null) eo.addProperty("sourceUrl", e.sourceUrl)
            arr.add(eo)
        }
        o.add("entries", arr)
        return o
    }

    private fun decodeSnapshot(o: JsonObject): SourceSnapshot {
        fun str(k: String): String? = if (o.has(k) && !o.get(k).isJsonNull) o.get(k).asString else null
        val entries = mutableListOf<FileEntry>()
        val arr = if (o.has("entries") && o.get("entries").isJsonArray) o.getAsJsonArray("entries") else JsonArray()
        for (el in arr) {
            if (entries.size >= MAX_ENTRIES) break
            if (!el.isJsonObject) continue
            val eo = el.asJsonObject
            fun estr(k: String): String? = if (eo.has(k) && !eo.get(k).isJsonNull) eo.get(k).asString else null
            val kind = try { FileKind.valueOf(estr("kind") ?: "TEXT") } catch (_: Exception) { FileKind.TEXT }
            val size = if (eo.has("size") && !eo.get("size").isJsonNull) try { eo.get("size").asLong } catch (_: Exception) { -1L } else -1L
            entries.add(FileEntry(estr("path") ?: "", size, kind, estr("sourceUrl")))
        }
        return SourceSnapshot(
            displayName = str("displayName") ?: "",
            sourceUrl = str("sourceUrl") ?: "",
            entries = entries,
            resolvedBranch = str("resolvedBranch"),
            resolvedSubPath = str("resolvedSubPath"),
            truncated = if (o.has("truncated") && !o.get("truncated").isJsonNull) try { o.get("truncated").asBoolean } catch (_: Exception) { false } else false,
        )
    }
}
