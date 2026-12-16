package com.sourcegrabber.app.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sourcegrabber.app.R
import com.sourcegrabber.app.core.FileEntry
import com.sourcegrabber.app.core.FileKind
import com.sourcegrabber.app.core.RepoMeta
import com.sourcegrabber.app.core.SourceSnapshot
import com.sourcegrabber.app.core.TextUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    snapshot: SourceSnapshot,
    onBack: () -> Unit,
    onOpenFile: (FileEntry) -> Unit,
    onDownloadZip: () -> Unit,
    onShareZip: () -> Unit,
    zipBusy: Boolean,
    onSearchAll: (() -> Unit)? = null,
    repoMeta: RepoMeta? = null,
    onOpenReadme: ((FileEntry) -> Unit)? = null,
    onExportSelected: ((Set<String>) -> Unit)? = null,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var query by remember(snapshot.sourceUrl) { mutableStateOf("") }
    var sortKey by remember(snapshot.sourceUrl) { mutableStateOf("path") }
    var ascending by remember(snapshot.sourceUrl) { mutableStateOf(true) }
    var sortExpanded by remember { mutableStateOf(false) }
    var selectedLanguage by remember(snapshot.sourceUrl) { mutableStateOf<String?>(null) }
    var textOnly by remember(snapshot.sourceUrl) { mutableStateOf(false) }
    var selectionMode by remember(snapshot.sourceUrl) { mutableStateOf(false) }
    var selectedPaths by remember(snapshot.sourceUrl) { mutableStateOf<Set<String>>(emptySet()) }
    fun exitSelection() { selectionMode = false; selectedPaths = emptySet() }
    fun togglePath(path: String) {
        selectedPaths = if (path in selectedPaths) selectedPaths - path else selectedPaths + path
    }
    BackHandler(enabled = selectionMode) { exitSelection() }

    fun langOf(path: String): String =
        TextUtils.languageFor(path).ifBlank { "Khác" }

    val topLanguages = remember(snapshot) {
        snapshot.entries
            .filter { langOf(it.path).let { lang -> lang != "Text" && lang != "Khác" } }
            .groupingBy { langOf(it.path) }
            .eachCount()
            .entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key.lowercase() })
            .take(6)
            .map { it.key }
    }
    val readmeEntry = remember(snapshot) {
        snapshot.entries.firstOrNull {
            !it.path.contains('/') && it.path.equals("README.md", ignoreCase = true)
        }
    }

    val languages = remember(snapshot) {
        snapshot.entries
            .filter { it.kind == FileKind.TEXT }
            .map { TextUtils.languageFor(it.path) }
            .filter { it != "Text" && it != "Khác" }
            .distinct()
            .size
    }
    val binaryCount = remember(snapshot) { snapshot.entries.count { it.kind == FileKind.BINARY } }

    val filtered by remember(snapshot, query, selectedLanguage, textOnly, sortKey, ascending) {
        derivedStateOf {
            val q = query.trim()
            var all = snapshot.entries
            if (selectedLanguage != null) {
                all = all.filter { langOf(it.path) == selectedLanguage }
            }
            if (textOnly) {
                all = all.filter { it.kind == FileKind.TEXT }
            }
            if (q.isNotBlank()) {
                all = all.filter {
                    it.path.contains(q, ignoreCase = true) ||
                        TextUtils.languageFor(it.path).contains(q, ignoreCase = true)
                }
            }
            when (sortKey) {
                "size" -> if (ascending) all.sortedBy { it.size } else all.sortedByDescending { it.size }
                "name" -> if (ascending) {
                    all.sortedWith(compareBy({ it.path.substringAfterLast('/').lowercase() }, { it.path.lowercase() }))
                } else {
                    all.sortedWith(compareByDescending<FileEntry> { it.path.substringAfterLast('/').lowercase() }
                        .thenByDescending { it.path.lowercase() })
                }
                else -> if (ascending) all.sortedBy { it.path.lowercase() } else all.sortedByDescending { it.path.lowercase() }
            }
        }
    }
    val grouped: List<Pair<String, List<FileEntry>>> = remember(filtered) {
        filtered.groupBy { entry ->
            val parent = entry.path.substringBeforeLast('/', "")
            parent.ifBlank { "" }
        }.entries
            .sortedBy { it.key.lowercase() }
            .map { it.key to it.value }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (selectionMode) {
                        Text(
                            "${selectedPaths.size} tệp đã chọn",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold,
                        )
                    } else Column {
                        Text(
                            snapshot.displayName,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            snapshot.sourceUrl,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    if (selectionMode) {
                        IconButton(onClick = { exitSelection() }) {
                            Icon(painterResource(R.drawable.ic_close), contentDescription = "Thoát chọn")
                        }
                    } else {
                        IconButton(onClick = onBack) {
                            Icon(painterResource(R.drawable.ic_back), contentDescription = "Quay lại")
                        }
                    }
                },
                actions = {
                    if (selectionMode) {
                        val filteredPaths = filtered.map { it.path }.toSet()
                        val allFilteredSelected = filteredPaths.isNotEmpty() && filteredPaths.all { it in selectedPaths }
                        TextButton(onClick = {
                            selectedPaths = if (allFilteredSelected) selectedPaths - filteredPaths else selectedPaths + filteredPaths
                        }) { Text(if (allFilteredSelected) "Bỏ chọn" else "Tất cả") }
                    } else {
                    if (snapshot.resolvedBranch != null) {
                        Text(
                            snapshot.resolvedBranch,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = 4.dp),
                        )
                    }
                    if (onSearchAll != null) {
                        IconButton(onClick = onSearchAll) {
                            Icon(painterResource(R.drawable.ic_code), contentDescription = "Tìm trong toàn bộ mã nguồn")
                        }
                    }
                    IconButton(onClick = {
                        try {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(snapshot.sourceUrl))
                            )
                        } catch (_: Exception) {
                            Toast.makeText(context, "Không mở được trình duyệt", Toast.LENGTH_SHORT).show()
                        }
                    }) {
                        Icon(painterResource(R.drawable.ic_external), contentDescription = "Mở link gốc")
                    }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        bottomBar = {
            if (selectionMode) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 6.dp,
                ) {
                    Button(
                        onClick = {
                            val paths = selectedPaths
                            onExportSelected?.invoke(paths)
                            exitSelection()
                        },
                        enabled = selectedPaths.isNotEmpty() && onExportSelected != null,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) { Text("Xuất mục đã chọn (${selectedPaths.size})") }
                }
            } else Surface(
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 6.dp,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onDownloadZip,
                        enabled = !zipBusy && snapshot.entries.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_download),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.size(8.dp))
                        Text("Tải ZIP toàn bộ")
                    }
                    IconButton(
                        onClick = onShareZip,
                        enabled = !zipBusy && snapshot.entries.isNotEmpty(),
                    ) {
                        Icon(painterResource(R.drawable.ic_share), contentDescription = "Chia sẻ ZIP")
                    }
                    IconButton(
                        onClick = {
                            val tree = snapshot.entries.joinToString("\n") { entry ->
                                val size = if (entry.size >= 0) TextUtils.formatSize(entry.size) else "?"
                                "${entry.path}  ($size)"
                            }
                            clipboard.setText(AnnotatedString(tree))
                            Toast.makeText(context, "Đã chép cây thư mục", Toast.LENGTH_SHORT).show()
                        },
                        enabled = snapshot.entries.isNotEmpty(),
                    ) {
                        Icon(painterResource(R.drawable.ic_copy), contentDescription = "Chép cây thư mục")
                    }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // Stats
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatChip("${snapshot.entries.size} tệp", Modifier.weight(1f))
                StatChip(
                    if (snapshot.totalSize > 0) TextUtils.formatSize(snapshot.totalSize) else "—",
                    Modifier.weight(1f),
                )
                StatChip("$languages ngôn ngữ", Modifier.weight(1f))
                if (binaryCount > 0) StatChip("$binaryCount nhị phân", Modifier.weight(1f))
            }

            val meta = repoMeta
            if (meta != null && (!meta.description.isNullOrBlank() || meta.stars > 0)) {
                val details = buildList {
                    if (meta.stars > 0) add("${formatStars(meta.stars)} sao")
                    if (!meta.language.isNullOrBlank()) add(meta.language.orEmpty())
                    if (!meta.license.isNullOrBlank()) add(meta.license.orEmpty())
                }
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        if (!meta.description.isNullOrBlank()) {
                            Text(
                                meta.description.orEmpty(),
                                fontSize = 13.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (details.isNotEmpty()) {
                            Text(
                                details.joinToString(" · "),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = if (meta.description.isNullOrBlank()) 0.dp else 4.dp),
                            )
                        }
                    }
                }
            }

            if (snapshot.truncated) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFEF3C7)),
                ) {
                    Text(
                        "Kho rất lớn: GitHub cắt ngắn danh sách tệp. Một số tệp ở cuối có thể chưa hiện.",
                        color = Color(0xFF92400E),
                        fontSize = 13.sp,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                placeholder = { Text("Tìm theo tên tệp, thư mục, ngôn ngữ…") },
                leadingIcon = {
                    Icon(painterResource(R.drawable.ic_search), contentDescription = "Tìm kiếm")
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(painterResource(R.drawable.ic_close), contentDescription = "Xoá tìm kiếm")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
            )

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box {
                    IconButton(onClick = { sortExpanded = true }) {
                        Icon(
                            painterResource(R.drawable.ic_chevron),
                            contentDescription = "Sắp xếp",
                            modifier = Modifier.graphicsLayer { rotationZ = 90f },
                        )
                    }
                    DropdownMenu(expanded = sortExpanded, onDismissRequest = { sortExpanded = false }) {
                        listOf("name" to "Tên", "size" to "Kích thước", "path" to "Đường dẫn").forEach { (key, label) ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (sortKey == key) "$label  ${if (ascending) "A→Z" else "Z→A"}" else label,
                                        fontWeight = if (sortKey == key) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                },
                                onClick = {
                                    if (sortKey == key) {
                                        ascending = !ascending
                                    } else {
                                        sortKey = key
                                        ascending = key != "size"
                                    }
                                    sortExpanded = false
                                },
                            )
                        }
                    }
                }
                Text(
                    when (sortKey) {
                        "name" -> "Tên"
                        "size" -> "Kích thước"
                        else -> "Đường dẫn"
                    } + "  ${if (ascending) "A→Z" else "Z→A"}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = selectedLanguage == null,
                    onClick = { selectedLanguage = null },
                    label = { Text("Tất cả") },
                )
                topLanguages.forEach { lang ->
                    FilterChip(
                        selected = selectedLanguage == lang,
                        onClick = { selectedLanguage = if (selectedLanguage == lang) null else lang },
                        label = { Text(lang) },
                    )
                }
                FilterChip(
                    selected = textOnly,
                    onClick = { textOnly = !textOnly },
                    label = { Text("Chỉ văn bản") },
                )
            }

            if (readmeEntry != null) {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("README", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "Tài liệu của dự án",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (onOpenReadme != null) {
                            TextButton(onClick = { onOpenReadme(readmeEntry) }) { Text("Xem Markdown") }
                        }
                        TextButton(onClick = { onOpenFile(readmeEntry) }) { Text("Mở") }
                    }
                }
            }

            if (snapshot.entries.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            painterResource(R.drawable.ic_file),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(48.dp),
                        )
                        Spacer(Modifier.size(10.dp))
                        Text("Không tìm thấy tệp mã nguồn nào trong link này.")
                        Spacer(Modifier.size(6.dp))
                        Text(
                            "Kiểm tra lại link repo/trang web rồi thử lại.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp,
                        )
                        Spacer(Modifier.size(8.dp))
                        TextButton(onClick = onBack) { Text("Quay lại") }
                    }
                }
            } else if (filtered.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val activeFilters = buildList {
                            if (query.isNotBlank()) add("tìm kiếm “${query.trim()}”")
                            if (selectedLanguage != null) add("ngôn ngữ $selectedLanguage")
                            if (textOnly) add("chỉ văn bản")
                        }
                        Text(
                            if (activeFilters.isNotEmpty()) {
                                "Không có tệp nào khớp bộ lọc: ${activeFilters.joinToString(", ")}."
                            } else {
                                "Không có tệp nào khớp."
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.size(8.dp))
                        TextButton(onClick = {
                            query = ""
                            selectedLanguage = null
                            textOnly = false
                        }) { Text("Xoá bộ lọc") }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    grouped.forEach { (folder, files) ->
                        item(key = "h:$folder") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(top = 6.dp),
                            ) {
                                Icon(
                                    painterResource(R.drawable.ic_folder),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.size(6.dp))
                                Text(
                                    folder.ifBlank { "Thư mục gốc" },
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.size(8.dp))
                                Text(
                                    "${files.size}",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                        items(files, key = { it.path }) { entry ->
                            FileRow(
                                entry = entry,
                                selectionMode = selectionMode,
                                checked = entry.path in selectedPaths,
                                onClick = {
                                    if (selectionMode) togglePath(entry.path) else onOpenFile(entry)
                                },
                                onLongClick = {
                                    if (!selectionMode) {
                                        selectionMode = true
                                        selectedPaths = selectedPaths + entry.path
                                    } else togglePath(entry.path)
                                },
                                onCheckedChange = { togglePath(entry.path) },
                            )
                        }
                    }
                    item { Spacer(Modifier.size(12.dp)) }
                }
            }
        }
    }
}

private fun formatStars(stars: Int): String =
    if (stars >= 1000) String.format(java.util.Locale.US, "%.1fk", stars / 1000f) else stars.toString()

@Composable
private fun StatChip(text: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = RoundedCornerShape(10.dp),
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(
    entry: FileEntry,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    selectionMode: Boolean = false,
    checked: Boolean = false,
    onCheckedChange: (Boolean) -> Unit = {},
) {
    val language = TextUtils.languageFor(entry.path)
    val fileName = entry.path.substringAfterLast('/')
    val parent = entry.path.substringBeforeLast('/', "")
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selectionMode) {
                Checkbox(checked = checked, onCheckedChange = onCheckedChange)
            } else Box(
                modifier = Modifier
                    .size(10.dp)
                    .background(languageDotColor(language), CircleShape),
            )
            Spacer(Modifier.size(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    fileName,
                    fontWeight = FontWeight.Medium,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sizeText = if (entry.size >= 0) TextUtils.formatSize(entry.size) else "chưa rõ dung lượng"
                Text(
                    (if (parent.isNotBlank()) "$parent • " else "") + "$language • $sizeText",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (entry.kind == FileKind.BINARY) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(6.dp),
                ) {
                    Text(
                        "BIN",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Spacer(Modifier.size(6.dp))
            }
            Icon(
                painterResource(R.drawable.ic_chevron),
                contentDescription = "Mở tệp",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
