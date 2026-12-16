package com.sourcegrabber.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sourcegrabber.app.R
import com.sourcegrabber.app.core.SearchHit
import com.sourcegrabber.app.core.SearchOptions
import com.sourcegrabber.app.core.SourceException
import com.sourcegrabber.app.core.SearchProgress
import com.sourcegrabber.app.core.SourceLoader
import com.sourcegrabber.app.core.SourceRef
import com.sourcegrabber.app.core.SourceSearcher
import com.sourcegrabber.app.core.SourceSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    snapshot: SourceSnapshot,
    ref: SourceRef,
    loader: SourceLoader,
    onBack: () -> Unit,
    onOpenHit: (SearchHit) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val dark = isSystemInDarkTheme()
    val palette = if (dark) CodePalette.dark else CodePalette.light
    var query by remember { mutableStateOf("") }
    var searchedQuery by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var hasSearched by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf<SearchProgress?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var regexOpt by rememberSaveable { mutableStateOf(false) }
    var wholeWordOpt by rememberSaveable { mutableStateOf(false) }
    var caseSensitiveOpt by rememberSaveable { mutableStateOf(false) }

    fun runSearch() {
        val q = query.trim()
        if (q.isBlank() || searching) return
        job?.cancel()
        searching = true
        hasSearched = true
        errorText = null
        hits = emptyList()
        searchedQuery = q
        progress = SearchProgress(0, snapshot.entries.size, "")
        job = scope.launch(Dispatchers.IO) {
            try {
                val result = SourceSearcher(fetch = { loader.fetchContent(ref, it) }).search(
                    snapshot = snapshot,
                    query = q,
                    maxHits = 300,
                    options = SearchOptions(caseSensitive = caseSensitiveOpt, regex = regexOpt, wholeWord = wholeWordOpt),
                    onProgress = { p -> scope.launch(Dispatchers.Main) { progress = p } },
                )
                withContext(Dispatchers.Main) {
                    hits = result
                    searching = false
                }
            } catch (e: CancellationException) {
                withContext(Dispatchers.Main) { searching = false }
                throw e
            } catch (e: SourceException) {
                withContext(Dispatchers.Main) {
                    errorText = e.message?.takeIf { it.isNotBlank() } ?: "Đã xảy ra lỗi. Thử lại."
                    searching = false
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    errorText = e.message?.takeIf { it.isNotBlank() } ?: "Đã xảy ra lỗi. Thử lại."
                    searching = false
                }
            }
        }
    }

    BackHandler {
        job?.cancel()
        searching = false
        onBack()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Tìm trong mã nguồn", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = {
                        job?.cancel()
                        searching = false
                        onBack()
                    }) {
                        Icon(painterResource(R.drawable.ic_back), contentDescription = "Quay lại")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Nhập từ khoá…") },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    enabled = !searching,
                )
                Button(onClick = { runSearch() }, enabled = !searching && query.isNotBlank()) {
                    Text("Tìm")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(selected = regexOpt, onClick = { regexOpt = !regexOpt }, label = { Text("Regex") }, enabled = !searching)
                FilterChip(selected = wholeWordOpt, onClick = { wholeWordOpt = !wholeWordOpt }, label = { Text("Toàn từ") }, enabled = !searching)
                FilterChip(selected = caseSensitiveOpt, onClick = { caseSensitiveOpt = !caseSensitiveOpt }, label = { Text("Hoa/thường") }, enabled = !searching)
            }

            if (searching) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    val p = progress
                    if (p != null && p.total > 0) {
                        LinearProgressIndicator(
                            progress = { p.scanned.toFloat() / p.total.toFloat() },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            "${p.scanned}/${p.total}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    if (p?.currentPath?.isNotBlank() == true) {
                        Text(
                            p.currentPath,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            job?.cancel()
                            searching = false
                        },
                        modifier = Modifier.padding(top = 8.dp),
                    ) { Text("Huỷ") }
                }
            }

            when {
                errorText != null -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(errorText ?: "", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(20.dp))
                    }
                }
                !hasSearched && !searching -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "Nhập từ khoá để tìm trong toàn bộ tệp văn bản.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(20.dp),
                        )
                    }
                }
                !searching && hasSearched && hits.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Không tìm thấy kết quả.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                hits.isNotEmpty() -> {
                    val grouped = hits.groupBy { it.path }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        grouped.forEach { (path, pathHits) ->
                            item(key = "h:$path") {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(top = 6.dp),
                                ) {
                                    Text(
                                        path,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Spacer(Modifier.size(8.dp))
                                    Text(
                                        "${pathHits.size}",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 12.sp,
                                    )
                                }
                            }
                            items(pathHits, key = { "${it.path}:${it.lineNumber}:${it.lineText}" }) { hit ->
                                Card(
                                    modifier = Modifier.fillMaxWidth().clickable { onOpenHit(hit) },
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                        Text("dòng ${hit.lineNumber}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Spacer(Modifier.size(4.dp))
                                        Text(
                                            highlightLine(hit.lineText, searchedQuery, palette),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 13.sp,
                                            lineHeight = 18.sp,
                                        )
                                    }
                                }
                            }
                        }
                        item { Spacer(Modifier.size(12.dp)) }
                    }
                }
                else -> Spacer(Modifier.size(1.dp))
            }
        }
    }
}
