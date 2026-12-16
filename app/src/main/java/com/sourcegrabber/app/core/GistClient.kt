package com.sourcegrabber.app.core

/** STUB replaced by the Gist client task. Keeps the facade compiling. */
class GistClient(private val transport: HttpTransport, private val token: String? = null) {

    fun load(ref: SourceRef.Gist): SourceSnapshot =
        throw SourceException("GitHub Gist chưa được hỗ trợ")

    fun fetchContent(entry: FileEntry): FileContent =
        throw SourceException("GitHub Gist chưa được hỗ trợ")
}
