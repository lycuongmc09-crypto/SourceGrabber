package com.sourcegrabber.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sourcegrabber.app.R
import com.sourcegrabber.app.friendlyError
import com.sourcegrabber.app.core.CodeHighlighter
import com.sourcegrabber.app.core.FileContent
import com.sourcegrabber.app.core.FileEntry
import com.sourcegrabber.app.core.FileKind
import com.sourcegrabber.app.core.TextUtils
import com.sourcegrabber.app.core.TokenSpan
import com.sourcegrabber.app.core.TokenType
import com.sourcegrabber.app.util.Exporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_PREVIEW_LINES = 20_000
private const val PREVIEW_BYTES = 2 * 1024 * 1024
private const val MAX_HIGHLIGHT_LINES = 5_000

private fun spanColor(type: TokenType, palette: CodePalette): androidx.compose.ui.graphics.Color =
    when (type) {
        TokenType.COMMENT -> palette.comment
        TokenType.STRING -> palette.string
        TokenType.NUMBER -> palette.number
        TokenType.KEYWORD, TokenType.TYPE, TokenType.TAG -> palette.keyword
        TokenType.ANNOTATION -> palette.keyword
        TokenType.ATTRIBUTE, TokenType.PUNCTUATION -> palette.plain
    }

/** Maps whole-text token spans onto per-line annotated strings (first [MAX_HIGHLIGHT_LINES]). */
private fun buildHighlightedLines(
    lines: List<String>,
    spans: List<TokenSpan>,
    palette: CodePalette,
): List<AnnotatedString> {
    val result = ArrayList<AnnotatedString>(lines.size)
    var spanIndex = 0
    var offset = 0
    for (line in lines) {
        val lineEnd = offset + line.length
        val builder = AnnotatedString.Builder(line)
        while (spanIndex < spans.size && spans[spanIndex].end <= offset) spanIndex++
        var i = spanIndex
        while (i < spans.size && spans[i].start < lineEnd) {
            val span = spans[i]
            val start = (span.start - offset).coerceIn(0, line.length)
            val end = (span.end - offset).coerceIn(0, line.length)
            if (start < end) builder.addStyle(SpanStyle(color = spanColor(span.type, palette)), start, end)
            i++
        }
        result += builder.toAnnotatedString()
        offset = lineEnd + 1
    }
    return result
}

private fun withSearchHighlight(base: AnnotatedString?, line: String, query: String): AnnotatedString {
    if (query.isBlank()) return base ?: AnnotatedString(line)
    val builder = AnnotatedString.Builder()
    builder.append(base ?: AnnotatedString(line))
    var idx = line.indexOf(query, ignoreCase = true)
    while (idx >= 0) {
        builder.addStyle(SpanStyle(background = androidx.compose.ui.graphics.Color(0xFFFDE68A), color = androidx.compose.ui.graphics.Color(0xFF1F2937)), idx, minOf(idx + query.length, line.length))
        idx = line.indexOf(query, idx + maxOf(query.length, 1), ignoreCase = true)
    }
    return builder.toAnnotatedString()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewerScreen(
    entry: FileEntry,
    fetchContent: suspend (FileEntry) -> FileContent,
    onBack: () -> Unit,
    initialLine: Int = 0,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val dark = isSystemInDarkTheme()
    val palette = if (dark) CodePalette.dark else CodePalette.light

    var content by remember(entry.path) { mutableStateOf<FileContent?>(null) }
    var error by remember(entry.path) { mutableStateOf<String?>(null) }
    var retryKey by remember(entry.path) { mutableIntStateOf(0) }
    var wrap by rememberSaveable(entry.path) { mutableStateOf(true) }
    var fontSize by rememberSaveable { mutableFloatStateOf(12f) }
    var showSearch by rememberSaveable(entry.path) { mutableStateOf(false) }
    var query by remember(entry.path) { mutableStateOf("") }
    var currentMatch by remember(entry.path) { mutableIntStateOf(0) }
    var showGoToLine by remember(entry.path) { mutableStateOf(false) }
    var goToLineText by remember(entry.path) { mutableStateOf("") }
    var goToLineError by remember(entry.path) { mutableStateOf<String?>(null) }
    var showInfo by remember(entry.path) { mutableStateOf(false) }

    LaunchedEffect(entry.path, retryKey) {
        content = null
        error = null
        try {
            content = withContext(Dispatchers.IO) { fetchContent(entry) }
        } catch (e: Exception) {
            error = friendlyError(e)
        }
    }

    // Build preview lines off the main thread, from at most PREVIEW_BYTES decoded
    // on IO — never decode+split a whole (up to 64MB) file during composition.
    var lines by remember(entry.path) { mutableStateOf<List<String>>(emptyList()) }
    var highlightedLines by remember(entry.path) { mutableStateOf<List<AnnotatedString>>(emptyList()) }
    var truncated by remember(entry.path) { mutableStateOf(false) }
    LaunchedEffect(content) {
        val c = content ?: return@LaunchedEffect
        if (c.entry.kind == FileKind.TEXT) {
            val result = withContext(Dispatchers.IO) {
                val slice = if (c.bytes.size > PREVIEW_BYTES) c.bytes.copyOf(PREVIEW_BYTES) else c.bytes
                val decodedLines = slice.toString(Charsets.UTF_8).split("\n")
                decodedLines to (c.bytes.size > PREVIEW_BYTES || decodedLines.size > MAX_PREVIEW_LINES)
            }
            lines = result.first.take(MAX_PREVIEW_LINES)
            truncated = result.second
        } else {
            lines = emptyList()
            truncated = false
        }
    }

    LaunchedEffect(lines, dark, entry.path) {
        if (lines.isEmpty()) {
            highlightedLines = emptyList()
            return@LaunchedEffect
        }
        val source = lines
        val language = TextUtils.languageFor(entry.path)
        highlightedLines = withContext(Dispatchers.IO) {
            val capped = if (source.size > MAX_HIGHLIGHT_LINES) source.subList(0, MAX_HIGHLIGHT_LINES) else source
            val spans = CodeHighlighter.highlight(capped.joinToString("\n"), language)
            buildHighlightedLines(capped, spans, palette)
        }
    }

    LaunchedEffect(lines.size, initialLine) {
        if (initialLine in 1..lines.size) {
            listState.scrollToItem((initialLine - 1).coerceIn(0, lines.size - 1))
        }
    }

    val matches = remember(lines, query) {
        val q = query.trim()
        if (q.isEmpty()) emptyList()
        else lines.indices.filter { lines[it].contains(q, ignoreCase = true) }
    }

    fun goMatch(delta: Int) {
        if (matches.isEmpty()) return
        val next = ((currentMatch + delta) % matches.size + matches.size) % matches.size
        currentMatch = next
        scope.launch { listState.animateScrollToItem(matches[next]) }
    }

    fun toast(msg: String) {
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }

    fun downloadCurrent() {
        val c = content ?: return
        scope.launch {
            try {
                val path = withContext(Dispatchers.IO) {
                    Exporter.saveBytesToDownloads(
                        context,
                        entry.path.substringAfterLast('/'),
                        c.bytes,
                        Exporter.mimeFor(c.entry),
                    )
                }
                withContext(Dispatchers.Main) { toast("Đã lưu: $path") }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { toast(friendlyError(e)) }
            }
        }
    }

    fun shareCurrent() {
        val c = content ?: return
        scope.launch(Dispatchers.IO) {
            try {
                val text = c.text
                if (text != null && c.bytes.size <= 2 * 1024 * 1024) {
                    withContext(Dispatchers.Main) {
                        Exporter.shareText(context, text, entry.path.substringAfterLast('/'))
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        Exporter.shareBytes(
                            context,
                            entry.path.substringAfterLast('/'),
                            c.bytes,
                            Exporter.mimeFor(c.entry),
                        )
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { toast(friendlyError(e)) }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            entry.path.substringAfterLast('/'),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            entry.path,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_back), contentDescription = "Quay lại")
                    }
                },
                actions = {
                    IconButton(onClick = { showInfo = true }) {
                        Icon(painterResource(R.drawable.ic_link), contentDescription = "Thông tin tệp")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            val c = content
            when {
                error != null -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Card(modifier = Modifier.padding(20.dp)) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(error ?: "Lỗi", color = MaterialTheme.colorScheme.error)
                                Spacer(Modifier.size(14.dp))
                                Button(onClick = { retryKey++ }) { Text("Thử lại") }
                            }
                        }
                    }
                }
                c == null -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(Modifier.size(12.dp))
                            Text("Đang tải tệp…")
                        }
                    }
                }
                c.entry.kind == FileKind.BINARY || c.text == null -> {
                    Column(Modifier.fillMaxSize()) {
                        BinaryPreview(
                            bytes = c.bytes,
                            path = entry.path,
                            modifier = Modifier.weight(1f),
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(onClick = { downloadCurrent() }, modifier = Modifier.weight(1f)) {
                                Icon(painterResource(R.drawable.ic_download), contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(8.dp))
                                Text("Tải xuống")
                            }
                            OutlinedButton(onClick = { shareCurrent() }, modifier = Modifier.weight(1f)) {
                                Icon(painterResource(R.drawable.ic_share), contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(8.dp))
                                Text("Chia sẻ")
                            }
                        }
                    }
                }
                else -> {
                    // Toolbar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ToolbarIconButton(R.drawable.ic_copy, "Chép toàn bộ") {
                            scope.launch {
                                val fullText = withContext(Dispatchers.IO) { c.text ?: "" }
                                withContext(Dispatchers.Main) {
                                    if (fullText.length > 1_000_000) {
                                        toast("Tệp quá lớn — dùng Tải xuống")
                                    } else {
                                        runCatching { clipboard.setText(AnnotatedString(fullText)) }
                                            .onSuccess { toast("Đã chép toàn bộ tệp") }
                                            .onFailure { toast("Không sao chép được") }
                                    }
                                }
                            }
                        }
                        ToolbarIconButton(R.drawable.ic_share, "Chia sẻ") { shareCurrent() }
                        ToolbarIconButton(R.drawable.ic_download, "Tải xuống") { downloadCurrent() }
                        ToolbarIconButton(R.drawable.ic_search, "Tìm trong tệp") {
                            showSearch = !showSearch
                            if (!showSearch) { query = ""; currentMatch = 0 }
                        }
                        TextButton(
                            onClick = {
                                goToLineText = ""
                                goToLineError = null
                                showGoToLine = true
                            },
                            enabled = lines.isNotEmpty(),
                        ) { Text("Tới dòng") }
                        FilterChip(
                            selected = wrap,
                            onClick = { wrap = !wrap },
                            label = { Text("Xuống dòng") },
                        )
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = { fontSize = (fontSize - 1f).coerceAtLeast(9f) },
                            modifier = Modifier.minimumInteractiveComponentSize(),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp),
                        ) { Text("A−", fontSize = 13.sp) }
                        OutlinedButton(
                            onClick = { fontSize = (fontSize + 1f).coerceAtMost(18f) },
                            modifier = Modifier.minimumInteractiveComponentSize(),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp),
                        ) { Text("A+", fontSize = 13.sp) }
                    }

                    if (showSearch) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = query,
                                onValueChange = { query = it; currentMatch = 0 },
                                modifier = Modifier.weight(1f),
                                placeholder = { Text("Tìm trong tệp này…") },
                                singleLine = true,
                                leadingIcon = {
                                    Icon(painterResource(R.drawable.ic_search), contentDescription = null)
                                },
                                shape = RoundedCornerShape(12.dp),
                            )
                            Text(
                                if (matches.isEmpty()) "0" else "${currentMatch + 1}/${matches.size}",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 13.sp,
                            )
                            val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                            IconButton(onClick = { goMatch(-1) }, enabled = matches.isNotEmpty()) {
                                Icon(
                                    painterResource(R.drawable.ic_chevron),
                                    contentDescription = "Kết quả trước",
                                    modifier = Modifier.graphicsLayer(rotationZ = if (isRtl) 90f else -90f),
                                )
                            }
                            IconButton(onClick = { goMatch(1) }, enabled = matches.isNotEmpty()) {
                                Icon(
                                    painterResource(R.drawable.ic_chevron),
                                    contentDescription = "Kết quả sau",
                                    modifier = Modifier.graphicsLayer(rotationZ = if (isRtl) -90f else 90f),
                                )
                            }
                        }
                    }

                    Text(
                        "${TextUtils.formatSize(c.bytes.size.toLong())} • ${lines.size} dòng" +
                            if (truncated) " • tệp lớn: chỉ xem phần đầu (tải xuống để lấy toàn bộ)" else "",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )

                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(lines, key = { index, _ -> index }) { index, line ->
                            val isCurrent = matches.getOrNull(currentMatch) == index
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                        else MaterialTheme.colorScheme.surface
                                    )
                                    .padding(vertical = 1.dp),
                            ) {
                                Text(
                                    "${index + 1}",
                                    modifier = Modifier.widthIn(min = 46.dp).padding(end = 8.dp),
                                    textAlign = TextAlign.End,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                val baseLine = highlightedLines.getOrNull(index)
                                val annotated = remember(baseLine, line, query) {
                                    withSearchHighlight(baseLine, line, query.trim())
                                }
                                if (wrap) {
                                    Text(
                                        annotated,
                                        modifier = Modifier.weight(1f).padding(end = 12.dp),
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = fontSize.sp,
                                        lineHeight = (fontSize * 1.4f).sp,
                                    )
                                } else {
                                    Box(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                                        Text(
                                            annotated,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = fontSize.sp,
                                            lineHeight = (fontSize * 1.4f).sp,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (showGoToLine) {
        AlertDialog(
            onDismissRequest = { showGoToLine = false },
            title = { Text("Tới dòng") },
            text = {
                Column {
                    OutlinedTextField(
                        value = goToLineText,
                        onValueChange = {
                            goToLineText = it.filter { ch -> ch.isDigit() }
                            goToLineError = null
                        },
                        label = { Text("Số dòng") },
                        singleLine = true,
                        isError = goToLineError != null,
                        supportingText = {
                            val err = goToLineError
                            if (err != null) Text(err)
                            else if (lines.isNotEmpty()) Text("Từ 1 đến ${lines.size}")
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = goToLineText.toIntOrNull()
                    if (target == null || target < 1 || target > lines.size) {
                        goToLineError = if (lines.isEmpty()) "Chưa có dòng nào để tới."
                        else "Nhập số dòng từ 1 đến ${lines.size}."
                    } else {
                        showGoToLine = false
                        val index = target - 1
                        scope.launch { listState.animateScrollToItem(index) }
                    }
                }) { Text("Đi tới") }
            },
            dismissButton = {
                TextButton(onClick = { showGoToLine = false }) { Text("Hủy") }
            },
        )
    }

    if (showInfo) {
        val infoSize = if (entry.size < 0) "Không rõ" else TextUtils.formatSize(entry.size)
        val infoLanguage = TextUtils.languageFor(entry.path).ifBlank { "Khác" }
        AlertDialog(
            onDismissRequest = { showInfo = false },
            title = { Text("Thông tin tệp") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Đường dẫn:\n${entry.path}")
                    Text("Kích thước: $infoSize")
                    Text("Ngôn ngữ: $infoLanguage")
                    val url = entry.sourceUrl
                    if (!url.isNullOrBlank()) {
                        SelectionContainer {
                            Text(
                                url,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val info = buildString {
                        appendLine(entry.path)
                        appendLine(infoSize)
                        appendLine(infoLanguage)
                        entry.sourceUrl?.takeIf { it.isNotBlank() }?.let { append(it) }
                    }.trimEnd()
                    clipboard.setText(AnnotatedString(info))
                    toast("Đã sao chép thông tin tệp")
                }) { Text("Sao chép") }
            },
            dismissButton = {
                Row {
                    val url = entry.sourceUrl
                    if (!url.isNullOrBlank()) {
                        TextButton(onClick = {
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            } catch (e: ActivityNotFoundException) {
                                toast("Không mở được liên kết")
                            }
                        }) { Text("Mở") }
                    }
                    TextButton(onClick = { showInfo = false }) { Text("Đóng") }
                }
            },
        )
    }
}

@Composable
private fun ToolbarIconButton(iconRes: Int, description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(painterResource(iconRes), contentDescription = description)
    }
}
