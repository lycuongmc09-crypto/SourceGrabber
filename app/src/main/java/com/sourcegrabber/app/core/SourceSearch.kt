package com.sourcegrabber.app.core

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

data class SearchHit(val path: String, val lineNumber: Int, val lineText: String)

data class SearchProgress(val scanned: Int, val total: Int, val currentPath: String)

data class SearchOptions(val caseSensitive: Boolean = false, val regex: Boolean = false, val wholeWord: Boolean = false)

class SourceSearcher(
    private val fetch: suspend (FileEntry) -> FileContent,
    private val concurrency: Int = 4,
) {
    suspend fun search(
        snapshot: SourceSnapshot,
        query: String,
        maxHits: Int = 500,
        maxFileBytes: Long = 2L * 1024 * 1024,
        options: SearchOptions = SearchOptions(),
        onProgress: (SearchProgress) -> Unit = {},
    ): List<SearchHit> {
        if (query.isBlank() || maxHits <= 0) return emptyList()
        val pattern = if (options.regex) query else Regex.escape(query)
        val regexOptions = if (options.caseSensitive) emptySet<RegexOption>() else setOf(RegexOption.IGNORE_CASE)
        val regex = try {
            Regex(
                if (options.wholeWord) "(?<![\\p{L}\\p{N}_])(?:$pattern)(?![\\p{L}\\p{N}_])" else pattern,
                regexOptions,
            )
        } catch (e: Exception) {
            throw SourceException("Biểu thức chính quy không hợp lệ", e)
        }
        val candidates = snapshot.entries.filter { entry ->
            entry.kind == FileKind.TEXT && !(entry.size >= 0 && entry.size > maxFileBytes)
        }
        if (candidates.isEmpty()) return emptyList()

        val semaphore = Semaphore(concurrency.coerceAtLeast(1))
        val scanned = AtomicInteger(0)
        // Indexed results keep hit order deterministic regardless of completion order.
        val results = Collections.synchronizedMap(HashMap<Int, List<SearchHit>>())

        // Chunked dispatch keeps the number of live coroutines bounded on huge repos.
        candidates.indices.chunked(concurrency.coerceAtLeast(1) * 8).forEach { chunk ->
            coroutineScope {
                chunk.map { index ->
                    val entry = candidates[index]
                    async {
                        semaphore.withPermit {
                            currentCoroutineContext().ensureActive()
                            val hits = try {
                                val content = fetch(entry)
                                currentCoroutineContext().ensureActive()
                                val limit = minOf(content.bytes.size.toLong(), maxFileBytes)
                                    .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
                                val text = String(content.bytes.copyOf(limit), StandardCharsets.UTF_8)
                                val fileHits = mutableListOf<SearchHit>()
                                var lineIndex = 0
                                for (line in text.lineSequence()) {
                                    currentCoroutineContext().ensureActive()
                                    if (regex.containsMatchIn(line)) {
                                        fileHits += SearchHit(
                                            path = entry.path,
                                            lineNumber = lineIndex + 1,
                                            lineText = line.trim().take(300),
                                        )
                                        if (fileHits.size >= maxHits) break
                                    }
                                    lineIndex++
                                }
                                fileHits
                            } catch (e: SourceException) {
                                emptyList()
                            } catch (e: IOException) {
                                emptyList()
                            }
                            results[index] = hits
                            val done = scanned.incrementAndGet()
                            onProgress(SearchProgress(done, candidates.size, entry.path))
                            hits
                        }
                    }
                }.awaitAll()
            }
        }

        val ordered = candidates.indices.flatMap { results[it].orEmpty() }
        return ordered.take(maxHits)
    }
}
