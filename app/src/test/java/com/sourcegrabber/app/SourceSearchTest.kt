package com.sourcegrabber.app

import com.sourcegrabber.app.core.FileContent
import com.sourcegrabber.app.core.FileEntry
import com.sourcegrabber.app.core.FileKind
import com.sourcegrabber.app.core.SearchOptions
import com.sourcegrabber.app.core.SourceException
import com.sourcegrabber.app.core.SourceSearcher
import com.sourcegrabber.app.core.SourceSnapshot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.charset.StandardCharsets

class SourceSearchTest {
    private fun entry(path: String, size: Long = -1, kind: FileKind = FileKind.TEXT) =
        FileEntry(path, size, kind)

    private fun snapshot(vararg entries: FileEntry) =
        SourceSnapshot("test", "https://example.com", entries.toList())

    private fun searcher(files: Map<String, String>, failing: Set<String> = emptySet()) =
        SourceSearcher(fetch = { e ->
            if (e.path in failing) throw SourceException("boom ${e.path}")
            FileContent(e, (files[e.path].orEmpty()).toByteArray(StandardCharsets.UTF_8))
        })

    @Test fun basicMatchWithLineNumbers() = runBlocking {
        val hits = searcher(mapOf("a.kt" to "one\nneedle here\nthree needle\n", "b.kt" to "none"))
            .search(snapshot(entry("a.kt"), entry("b.kt")), "needle")
        assertEquals(listOf(2, 3), hits.map { it.lineNumber })
        assertEquals(listOf("a.kt", "a.kt"), hits.map { it.path })
        assertEquals("needle here", hits[0].lineText)
    }

    @Test fun caseInsensitive() = runBlocking {
        val hits = searcher(mapOf("a.kt" to "  Hello WORLD  "))
            .search(snapshot(entry("a.kt")), "hello")
        assertEquals(1, hits.size)
        assertEquals("Hello WORLD", hits[0].lineText)
    }

    @Test fun binarySkipped() = runBlocking {
        val hits = searcher(mapOf("a.bin" to "needle", "b.kt" to "needle"))
            .search(snapshot(entry("a.bin", kind = FileKind.BINARY), entry("b.kt")), "needle")
        assertEquals(listOf("b.kt"), hits.map { it.path })
    }

    @Test fun oversizedEntrySkipped() = runBlocking {
        val searcher = searcher(mapOf("big.kt" to "needle", "small.kt" to "needle"))
        val hits = searcher.search(
            snapshot(entry("big.kt", size = 3_000_000), entry("small.kt", size = 10)),
            "needle",
        )
        assertEquals(listOf("small.kt"), hits.map { it.path })
    }

    @Test fun maxHitsCap() = runBlocking {
        val text = (1..10).joinToString("\n") { "needle $it" }
        val hits = searcher(mapOf("a.kt" to text, "b.kt" to text))
            .search(snapshot(entry("a.kt"), entry("b.kt")), "needle", maxHits = 3)
        assertEquals(3, hits.size)
        assertEquals(listOf(1, 2, 3), hits.map { it.lineNumber })
    }

    @Test fun blankQueryEmpty() = runBlocking {
        val hits = searcher(mapOf("a.kt" to "needle"))
            .search(snapshot(entry("a.kt")), "  ")
        assertTrue(hits.isEmpty())
    }

    @Test fun failedFetchSkippedAndProgressReported() = runBlocking {
        val progress = mutableListOf<Pair<Int, Int>>()
        val hits = searcher(mapOf("a.kt" to "needle", "b.kt" to "needle"), failing = setOf("a.kt"))
            .search(snapshot(entry("a.kt"), entry("b.kt")), "needle") { p ->
                synchronized(progress) { progress += p.scanned to p.total }
            }
        assertEquals(listOf("b.kt"), hits.map { it.path })
        assertEquals(listOf(1 to 2, 2 to 2), progress.sortedWith(compareBy({ it.first }, { it.second })))
    }

    @Test fun caseSensitiveHitAndMiss() = runBlocking {
        val s = searcher(mapOf("a.kt" to "Hello\nHELLO\nhello"))
        assertEquals(listOf(1), s.search(snapshot(entry("a.kt")), "Hello", options = SearchOptions(caseSensitive = true)).map { it.lineNumber })
        assertEquals(listOf(3), s.search(snapshot(entry("a.kt")), "hello", options = SearchOptions(caseSensitive = true)).map { it.lineNumber })
        assertTrue(s.search(snapshot(entry("a.kt")), "hELLo", options = SearchOptions(caseSensitive = true)).isEmpty())
    }

    @Test fun defaultCaseInsensitiveWithOptions() = runBlocking {
        val hits = searcher(mapOf("a.kt" to "NEEDLE x")).search(snapshot(entry("a.kt")), "needle", options = SearchOptions())
        assertEquals(1, hits.size)
        assertEquals(1, hits[0].lineNumber)
    }

    @Test fun regexPattern() = runBlocking {
        val hits = searcher(mapOf("a.kt" to "abc123\nabc\nxyz123")).search(snapshot(entry("a.kt")), "[a-z]+[0-9]+", options = SearchOptions(regex = true))
        assertEquals(listOf(1, 3), hits.map { it.lineNumber })
    }

    @Test fun invalidRegexThrowsSourceException() = runBlocking {
        try {
            searcher(mapOf("a.kt" to "x")).search(snapshot(entry("a.kt")), "([", options = SearchOptions(regex = true))
            fail("expected SourceException")
        } catch (e: SourceException) {
            assertEquals("Biểu thức chính quy không hợp lệ", e.message)
        }
    }

    @Test fun wholeWordExcludesSubstring() = runBlocking {
        val hits = searcher(mapOf("a.kt" to "cat\nconcatenate\ncat, dog\n_cat\ncat1")).search(snapshot(entry("a.kt")), "cat", options = SearchOptions(wholeWord = true))
        assertEquals(listOf(1, 3), hits.map { it.lineNumber })
    }

    @Test fun regexPlusWholeWord() = runBlocking {
        val hits = searcher(mapOf("a.kt" to "ab12\nxab12\nab12x\nab")).search(snapshot(entry("a.kt")), "ab[0-9]+", options = SearchOptions(regex = true, wholeWord = true))
        assertEquals(listOf(1), hits.map { it.lineNumber })
    }

    @Test fun blankQueryWithOptionsEmpty() = runBlocking {
        assertTrue(searcher(mapOf("a.kt" to "needle")).search(snapshot(entry("a.kt")), "  ", options = SearchOptions(regex = true, wholeWord = true, caseSensitive = true)).isEmpty())
        assertTrue(searcher(mapOf("a.kt" to "needle")).search(snapshot(entry("a.kt")), "", options = SearchOptions(regex = true)).isEmpty())
    }

    @Test fun literalEscapesRegexChars() = runBlocking {
        val hits = searcher(mapOf("a.kt" to "a.b\naxb")).search(snapshot(entry("a.kt")), "a.b")
        assertEquals(listOf(1), hits.map { it.lineNumber })
    }
}
