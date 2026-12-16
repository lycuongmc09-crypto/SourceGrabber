package com.sourcegrabber.app.core

/** Facade dispatching a [SourceRef] to the right client. UI talks only to this. */
class SourceLoader(token: String? = null) {
    private val transport: HttpTransport = UrlConnectionTransport()
    private val gitHub = GitHubClient(transport, token)
    private val gitLab = GitLabClient(transport)
    private val gist = GistClient(transport, token)
    private val web = WebClient(transport)
    private val zip = ZipClient(transport)
    private val tar = TarClient(transport)

    fun load(ref: SourceRef): SourceSnapshot = when (ref) {
        is SourceRef.GitHub -> gitHub.load(ref)
        is SourceRef.GitHubFile -> gitHub.loadFile(ref)
        is SourceRef.GitLab -> gitLab.load(ref)
        is SourceRef.GitLabFile -> gitLab.loadFile(ref)
        is SourceRef.Gist -> gist.load(ref)
        is SourceRef.RawFile -> SourceSnapshot(
            displayName = ref.fileName,
            sourceUrl = ref.url,
            entries = listOf(
                FileEntry(
                    path = ref.fileName,
                    size = -1L,
                    kind = TextUtils.kindForPath(ref.fileName),
                    sourceUrl = ref.url,
                )
            ),
        )
        is SourceRef.WebPage -> web.load(ref.url)
        is SourceRef.ZipFileRef -> zip.load(ref.url, ref.fileName)
        is SourceRef.TarFileRef -> tar.load(ref.url, ref.fileName)
    }

    /** Returns the ref updated with the branch resolved during [load], when relevant. */
    fun effectiveRef(ref: SourceRef, snapshot: SourceSnapshot): SourceRef {
        val branch = snapshot.resolvedBranch
        if (branch.isNullOrBlank()) return ref
        return when (ref) {
            is SourceRef.GitHub -> ref.copy(
                branch = branch,
                subPath = snapshot.resolvedSubPath ?: ref.subPath,
            )
            is SourceRef.GitLab -> ref.copy(
                branch = branch,
                subPath = snapshot.resolvedSubPath ?: ref.subPath,
            )
            is SourceRef.GitHubFile -> ref.copy(branch = branch)
            is SourceRef.GitLabFile -> ref.copy(branch = branch)
            else -> ref
        }
    }

    fun fetchContent(ref: SourceRef, entry: FileEntry): FileContent = when (ref) {
        is SourceRef.GitHub -> gitHub.fetchContent(
            ref.owner, ref.repo,
            ref.branch ?: throw SourceException("Thiếu tên nhánh của repository"),
            entry,
        )
        is SourceRef.GitHubFile -> gitHub.fetchContent(
            ref.owner, ref.repo,
            ref.branch ?: throw SourceException("Link file thiếu tên nhánh"),
            entry,
        )
        is SourceRef.GitLab -> gitLab.fetchContent(
            ref.host, ref.projectPath,
            ref.branch ?: throw SourceException("Thiếu tên nhánh của GitLab project"),
            entry,
        )
        is SourceRef.GitLabFile -> gitLab.fetchContent(
            ref.host, ref.projectPath,
            ref.branch ?: throw SourceException("Link tệp GitLab thiếu tên nhánh"),
            entry,
        )
        is SourceRef.Gist -> gist.fetchContent(entry)
        is SourceRef.RawFile -> fetchDirect(entry)
        is SourceRef.WebPage -> web.fetchContent(entry)
        is SourceRef.ZipFileRef -> zip.fetchContent(ref.url, entry)
        is SourceRef.TarFileRef -> tar.fetchContent(ref.url, entry)
    }

    private fun fetchDirect(entry: FileEntry): FileContent {
        val url = entry.sourceUrl ?: throw SourceException("Tệp không có địa chỉ tải")
        val bytes = transport.get(url)
        return FileContent(
            entry.copy(kind = TextUtils.detectKind(entry.path, bytes)),
            bytes,
        )
    }
}
