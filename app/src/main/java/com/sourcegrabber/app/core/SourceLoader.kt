package com.sourcegrabber.app.core

/** Facade dispatching a [SourceRef] to the right client. UI talks only to this. */
class SourceLoader(token: String? = null) {
    private val transport: HttpTransport = UrlConnectionTransport()
    private val gitHub = GitHubClient(transport, token)
    private val web = WebClient(transport)
    private val zip = ZipClient(transport)

    fun load(ref: SourceRef): SourceSnapshot = when (ref) {
        is SourceRef.GitHub -> gitHub.load(ref)
        is SourceRef.GitHubFile -> gitHub.loadFile(ref)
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
    }

    /** Returns the ref updated with the branch resolved during [load], when relevant. */
    fun effectiveRef(ref: SourceRef, snapshot: SourceSnapshot): SourceRef =
        if (ref is SourceRef.GitHub && !snapshot.resolvedBranch.isNullOrBlank()) {
            ref.copy(
                branch = snapshot.resolvedBranch,
                subPath = snapshot.resolvedSubPath ?: ref.subPath,
            )
        } else {
            ref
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
        is SourceRef.RawFile -> fetchDirect(entry)
        is SourceRef.WebPage -> web.fetchContent(entry)
        is SourceRef.ZipFileRef -> zip.fetchContent(ref.url, entry)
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
