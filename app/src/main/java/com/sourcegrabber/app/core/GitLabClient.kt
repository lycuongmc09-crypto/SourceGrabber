package com.sourcegrabber.app.core

/** STUB replaced by the GitLab client task. Keeps the facade compiling. */
class GitLabClient(private val transport: HttpTransport) {

    fun load(ref: SourceRef.GitLab): SourceSnapshot =
        throw SourceException("GitLab chưa được hỗ trợ")

    fun loadFile(ref: SourceRef.GitLabFile): SourceSnapshot =
        throw SourceException("GitLab chưa được hỗ trợ")

    fun fetchContent(
        host: String,
        projectPath: String,
        branch: String,
        entry: FileEntry,
    ): FileContent = throw SourceException("GitLab chưa được hỗ trợ")
}
