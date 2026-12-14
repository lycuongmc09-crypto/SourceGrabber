package com.sourcegrabber.app.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class UrlConnectionTransport(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 30_000,
) : HttpTransport {

    override fun get(
        url: String,
        headers: Map<String, String>,
        maxBytes: Long,
    ): ByteArray {
        var connection: HttpURLConnection? = null
        try {
            val conn = (URL(url).openConnection() as HttpURLConnection).also {
                it.instanceFollowRedirects = true
                it.connectTimeout = connectTimeoutMs
                it.readTimeout = readTimeoutMs
                // Caller headers override defaults, case-insensitively.
                defaultHeaders
                    .filterKeys { name -> headers.keys.none { it.equals(name, ignoreCase = true) } }
                    .forEach { (name, value) -> it.setRequestProperty(name, value) }
                headers.forEach { (name, value) -> it.setRequestProperty(name, value) }
            }
            connection = conn
            val code = conn.responseCode
            if (code !in 200..299) throw HttpStatusException(code, url)
            val out = ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val buffer = ByteArray(BUFFER_SIZE)
                var total = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    total += read
                    if (total > maxBytes) throw SourceException("Response too large")
                    out.write(buffer, 0, read)
                }
            }
            return out.toByteArray()
        } catch (e: HttpStatusException) {
            throw e
        } catch (e: SourceException) {
            throw e
        } catch (e: IOException) {
            throw SourceException(e.message ?: "Failed to fetch $url", e)
        } finally {
            connection?.disconnect()
        }
    }

    private companion object {
        const val BUFFER_SIZE = 8 * 1024
        val defaultHeaders: Map<String, String> = mapOf(
            "User-Agent" to "SourceGrabber/1.0 (Android)",
            "Accept" to "*/*",
            "Accept-Encoding" to "identity",
        )
    }
}
