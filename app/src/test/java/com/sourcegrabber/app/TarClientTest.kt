package com.sourcegrabber.app

import com.sourcegrabber.app.core.FileKind
import com.sourcegrabber.app.core.HttpTransport
import com.sourcegrabber.app.core.SourceException
import com.sourcegrabber.app.core.TarClient
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TarClientTest {

    private class CountingTransport(private val bytes: ByteArray) : HttpTransport {
        var calls = 0
        override fun get(url: String, headers: Map<String, String>, maxBytes: Long): ByteArray {
            calls++
            return bytes
        }
    }

    private fun header(name: String, size: Int, type: Char = '0', prefix: String = ""): ByteArray {
        val h = ByteArray(512)
        val nameBytes = name.toByteArray(Charsets.UTF_8)
        System.arraycopy(nameBytes, 0, h, 0, minOf(nameBytes.size, 100))
        val sizeStr = size.toString(8).padStart(11, '0') + "\u0000"
        val sizeBytes = sizeStr.toByteArray(Charsets.US_ASCII)
        System.arraycopy(sizeBytes, 0, h, 124, minOf(sizeBytes.size, 12))
        h[156] = type.code.toByte()
        val magic = "ustar\u0000".toByteArray(Charsets.US_ASCII)
        System.arraycopy(magic, 0, h, 257, magic.size)
        if (prefix.isNotEmpty()) {
            val p = prefix.toByteArray(Charsets.UTF_8)
            System.arraycopy(p, 0, h, 345, minOf(p.size, 155))
        }
        return h
    }

    private fun entry(name: String, content: ByteArray, type: Char = '0', prefix: String = ""): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(header(name, content.size, type, prefix))
        out.write(content)
        val pad = (512 - content.size % 512) % 512
        out.write(ByteArray(pad))
        return out.toByteArray()
    }

    private fun tar(vararg entries: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        for (e in entries) out.write(e)
        out.write(ByteArray(1024))
        return out.toByteArray()
    }

    private fun gzip(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(data) }
        return out.toByteArray()
    }

    private fun text(s: String) = s.toByteArray(Charsets.UTF_8)

    @Test
    fun loadListingSizesAndKinds() {
        val bytes = tar(
            entry("dir/", ByteArray(0), '5'),
            entry("src/Main.kt", text("fun main() {}")),
            entry("img/logo.png", byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)),
            entry("empty.txt", ByteArray(0)),
        )
        val entries = TarClient.readEntries(bytes)
        assertEquals(listOf("src/Main.kt", "img/logo.png", "empty.txt"), entries.map { it.path })
        assertEquals(listOf(13L, 4L, 0L), entries.map { it.size })
        assertEquals(FileKind.TEXT, entries[0].kind)
        assertEquals(FileKind.BINARY, entries[1].kind)
        assertTrue(entries.all { it.sourceUrl == null })
        assertArrayEquals(text("fun main() {}"), TarClient.extract(bytes, "src/Main.kt"))
        assertNull(TarClient.extract(bytes, "dir/"))
    }

    @Test
    fun tarGzRoundtripAndDisplayName() {
        val plain = tar(entry("hello.txt", text("hello")))
        val gz = gzip(plain)
        val transport = CountingTransport(gz)
        val client = TarClient(transport)
        val snapshot = client.load("https://example.com/a.TAR.GZ", "a.TAR.GZ")
        assertEquals("a", snapshot.displayName)
        assertEquals(listOf("hello.txt"), snapshot.entries.map { it.path })
        val content = client.fetchContent("https://example.com/a.TAR.GZ", snapshot.entries[0])
        assertArrayEquals(text("hello"), content.bytes)

        val tgzSnapshot = TarClient(CountingTransport(gz)).load("https://x/b.tgz", "b.tgz")
        assertEquals("b", tgzSnapshot.displayName)
        val tarSnapshot = TarClient(CountingTransport(plain)).load("https://x/c.tar", "c.tar")
        assertEquals("c", tarSnapshot.displayName)
    }

    @Test
    fun gzipDetectedByMagicWithoutExtension() {
        val gz = gzip(tar(entry("x.txt", text("x"))))
        val entries = TarClient.readEntries(gz, "https://x/download")
        assertEquals(listOf("x.txt"), entries.map { it.path })
    }

    @Test
    fun sanitizationSkipsTraversal() {
        val bytes = tar(
            entry("../evil.txt", text("evil")),
            entry("/abs.txt", text("abs")),
            entry("ok.txt", text("ok")),
        )
        assertEquals(listOf("ok.txt"), TarClient.readEntries(bytes).map { it.path })
    }

    @Test
    fun duplicatesDedupeAndExtract() {
        val bytes = tar(
            entry("a.txt", text("one")),
            entry("a.txt", text("two")),
            entry("a.txt", text("three")),
        )
        assertEquals(listOf("a.txt", "a_1.txt", "a_2.txt"), TarClient.readEntries(bytes).map { it.path })
        assertArrayEquals(text("one"), TarClient.extract(bytes, "a.txt"))
        assertArrayEquals(text("two"), TarClient.extract(bytes, "a_1.txt"))
        assertArrayEquals(text("three"), TarClient.extract(bytes, "a_2.txt"))
    }

    @Test
    fun gnuLongNameAndPaxPathApplyToNextEntry() {
        val longName = "very/long/path/that/exceeds/one/hundred/characters/in/total/for/testing/purposes/file.txt"
        val longEntry = entry("././@LongLink", text(longName), 'L')
        val paxBodyText = "path=pax/real/name.txt"
        var recordLen = paxBodyText.length + 2 // digits+space, plus trailing \n, fixed-point below
        while (true) {
            val candidate = "$recordLen $paxBodyText\n".toByteArray(Charsets.UTF_8).size
            if (candidate == recordLen) break
            recordLen = candidate
        }
        val paxEntry = entry("paxhdr", text("$recordLen $paxBodyText\n"), 'x')
        val bytes = tar(
            longEntry,
            entry("truncated", text("long-content")),
            paxEntry,
            entry("whatever.txt", text("pax-content")),
        )
        val entries = TarClient.readEntries(bytes)
        assertEquals(listOf(longName, "pax/real/name.txt"), entries.map { it.path })
        assertArrayEquals(text("long-content"), TarClient.extract(bytes, longName))
        assertArrayEquals(text("pax-content"), TarClient.extract(bytes, "pax/real/name.txt"))
    }

    @Test
    fun ustarPrefixIsJoined() {
        val bytes = tar(entry("file.txt", text("hi"), prefix = "some/prefix"))
        assertEquals(listOf("some/prefix/file.txt"), TarClient.readEntries(bytes).map { it.path })
    }

    @Test
    fun invalidOctalHeaderThrows() {
        val bad = header("bad.txt", 4)
        // Corrupt size field with non-octal, non-terminator bytes.
        for (i in 124..135) bad[i] = '9'.code.toByte()
        val bytes = tar(bad, entry("x.txt", text("x")))
        try {
            TarClient.readEntries(bytes)
            fail("expected SourceException")
        } catch (e: SourceException) {
            assertEquals("Tệp tar không hợp lệ", e.message)
        }
    }

    @Test
    fun truncatedArchiveThrowsInsteadOfLooping() {
        val full = tar(entry("a.txt", text("hello world")))
        val truncated = full.copyOf(512 + 5) // header + partial data, no padding/end blocks
        try {
            TarClient.readEntries(truncated)
            fail("expected SourceException")
        } catch (e: SourceException) {
            assertEquals("Tệp tar không hợp lệ", e.message)
        }
    }

    @Test
    fun fetchContentUsesCache() {
        val bytes = tar(entry("hello.txt", text("hello")))
        val url = "https://example.com/a.tar"
        val transport = CountingTransport(bytes)
        val client = TarClient(transport)
        val snapshot = client.load(url, "a.tar")
        assertEquals(1, transport.calls)
        val content = client.fetchContent(url, snapshot.entries[0])
        assertArrayEquals(text("hello"), content.bytes)
        assertEquals(1, transport.calls)
    }

    @Test
    fun utf8VietnameseFilename() {
        val name = "tài liệu/hồ sơ.txt"
        val bytes = tar(entry(name, text("nội dung")))
        val entries = TarClient.readEntries(bytes)
        assertEquals(listOf(name), entries.map { it.path })
        assertArrayEquals(text("nội dung"), TarClient.extract(bytes, name))
    }
}
