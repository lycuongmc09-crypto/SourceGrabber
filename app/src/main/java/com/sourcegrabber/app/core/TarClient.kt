package com.sourcegrabber.app.core

/** STUB replaced by the tar/tar.gz client task. Keeps the facade compiling. */
class TarClient(private val transport: HttpTransport) {

    fun load(url: String, fileName: String): SourceSnapshot =
        throw SourceException("Tệp tar chưa được hỗ trợ")

    fun fetchContent(url: String, entry: FileEntry): FileContent =
        throw SourceException("Tệp tar chưa được hỗ trợ")
}
