package com.sourcegrabber.app.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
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
        var currentUrl = url
        var currentHeaders: Map<String, String> = headers
        var redirects = 0
        while (true) {
            var connection: HttpURLConnection? = null
            try {
                val conn = (URL(currentUrl).openConnection() as HttpURLConnection).also {
                    it.instanceFollowRedirects = false
                    it.connectTimeout = connectTimeoutMs
                    it.readTimeout = readTimeoutMs
                    // Caller headers override defaults, case-insensitively.
                    defaultHeaders
                        .filterKeys { name -> currentHeaders.keys.none { h -> h.equals(name, ignoreCase = true) } }
                        .forEach { (name, value) -> it.setRequestProperty(name, value) }
                    currentHeaders.forEach { (name, value) -> it.setRequestProperty(name, value) }
                }
                connection = conn
                val code = conn.responseCode
                if (code in REDIRECT_CODES) {
                    val location = conn.getHeaderField("Location")
                        ?: throw HttpStatusException(code, currentUrl)
                    if (++redirects > MAX_REDIRECTS) throw SourceException("Too many redirects")
                    val next = URI(currentUrl).resolve(location).toURL()
                    val from = URL(currentUrl)
                    if (from.protocol == "https" && next.protocol == "http") {
                        throw SourceException("Redirect downgrades https to http, refused")
                    }
                    if (!next.host.equals(from.host, ignoreCase = true)) {
                        // Never leak credentials to a different host.
                        currentHeaders = currentHeaders.filterKeys {
                            !it.equals("Authorization", ignoreCase = true)
                        }
                    }
                    currentUrl = next.toString()
                    continue
                }
                if (code !in 200..299) throw HttpStatusException(code, currentUrl)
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
                throw SourceException(e.message ?: "Failed to fetch $currentUrl", e)
            } catch (e: IllegalArgumentException) {
                throw SourceException("Bad URL: $currentUrl", e)
            } finally {
                connection?.disconnect()
            }
        }
    }

    private companion object {
        const val BUFFER_SIZE = 8 * 1024
        const val MAX_REDIRECTS = 5
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        val defaultHeaders: Map<String, String> = mapOf(
            "User-Agent" to "SourceGrabber/1.0 (Android)",
            "Accept" to "*/*",
            "Accept-Encoding" to "identity",
        )
    }
}
