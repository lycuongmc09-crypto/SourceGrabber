package com.sourcegrabber.app

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sourcegrabber.app.core.FileEntry
import com.sourcegrabber.app.core.GitHubMetaClient
import com.sourcegrabber.app.core.HttpStatusException
import com.sourcegrabber.app.core.RepoMeta
import com.sourcegrabber.app.core.SourceException
import com.sourcegrabber.app.core.SourceLoader
import com.sourcegrabber.app.core.SourceRef
import com.sourcegrabber.app.core.SourceSnapshot
import com.sourcegrabber.app.core.SourceUrlParser
import com.sourcegrabber.app.core.UrlConnectionTransport
import com.sourcegrabber.app.data.PrefsStore
import com.sourcegrabber.app.data.SessionStore
import com.sourcegrabber.app.ui.BrowserScreen
import com.sourcegrabber.app.ui.HomeScreen
import com.sourcegrabber.app.ui.MarkdownScreen
import com.sourcegrabber.app.ui.SearchScreen
import com.sourcegrabber.app.ui.SourceGrabberTheme
import com.sourcegrabber.app.ui.ViewerScreen
import com.sourcegrabber.app.util.Exporter
import java.net.URI
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class IncomingUrl(val nonce: Long, val url: String, val trusted: Boolean)

class MainActivity : ComponentActivity() {
    private var pendingIntentUrl by mutableStateOf<IncomingUrl?>(null)
    private var intentCounter = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A recreated Activity re-delivers the launch intent; session restore wins instead.
        if (savedInstanceState == null) acceptIntent(intent)
        setContent {
            SourceGrabberTheme {
                AppRoot(
                    externalUrl = pendingIntentUrl,
                    restoreSession = savedInstanceState != null,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        acceptIntent(intent)
    }

    private fun acceptIntent(intent: Intent?) {
        val url = extractUrlFromIntent(intent) ?: return
        val trusted = intent?.let { it.`package` == packageName } == true
        pendingIntentUrl = IncomingUrl(++intentCounter, url, trusted)
    }
}

private val SharedUrlRegex = Regex("""https?://\S+""")
private const val TRAILING_URL_PUNCTUATION = ",.;)]}'\""

/** URL from a launcher shortcut extra, or first http(s) URL in shared text (ACTION_SEND). */
fun extractUrlFromIntent(intent: Intent?): String? {
    if (intent == null) return null
    intent.getStringExtra("initial_url")?.takeIf { it.isNotBlank() }?.let { return it.trim() }
    if (intent.data?.scheme.equals("sourcegrabber", ignoreCase = true)) {
        intent.data?.getQueryParameter("url")?.takeIf { it.isNotBlank() }?.let { return it.trim() }
    }
    if (intent.action != Intent.ACTION_SEND) return null
    val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return null
    return SharedUrlRegex.find(text)?.value?.trimEnd { it in TRAILING_URL_PUNCTUATION }
}

private const val SCREEN_HOME = "home"
private const val SCREEN_BROWSER = "browser"
private const val SCREEN_VIEWER = "viewer"
private const val SCREEN_SEARCH = "search"
private const val SCREEN_README = "readme"

@Composable
private fun AppRoot(
    externalUrl: IncomingUrl? = null,
    restoreSession: Boolean = false,
) {
    val context = LocalContext.current
    val prefs = remember { PrefsStore(context) }
    val sessionStore = remember { SessionStore(context) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var history by remember { mutableStateOf(prefs.loadHistory()) }
    var token by remember { mutableStateOf(prefs.loadToken()) }
    val loader = remember(token) { SourceLoader(token.ifBlank { null }) }

    var input by rememberSaveable { mutableStateOf("") }
    var screen by rememberSaveable { mutableStateOf(SCREEN_HOME) }
    var ref by remember { mutableStateOf<SourceRef?>(null) }
    var snapshot by remember { mutableStateOf<SourceSnapshot?>(null) }
    var selectedEntry by remember { mutableStateOf<FileEntry?>(null) }
    var repoMeta by remember { mutableStateOf<RepoMeta?>(null) }
    var viewerInitialLine by remember { mutableIntStateOf(0) }
    var viewerReturnScreen by remember { mutableStateOf(SCREEN_BROWSER) }
    var readmeTitle by remember { mutableStateOf("README") }
    var readmeText by remember { mutableStateOf("") }
    var readmeLoading by remember { mutableStateOf(false) }

    var loadingFetch by remember { mutableStateOf(false) }
    var loadingText by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    var zipProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var zipFile by remember { mutableStateOf("") }
    var zipJob by remember { mutableStateOf<Job?>(null) }

    var pendingUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var consumedNonce by rememberSaveable { mutableStateOf(-1L) }
    var restoring by remember { mutableStateOf(restoreSession) }
    var pendingShareFile by remember { mutableStateOf<java.io.File?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycle = lifecycleOwner.lifecycle

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val file = pendingShareFile
                if (file != null) {
                    pendingShareFile = null
                    Exporter.shareFile(context, file, "application/zip")
                    Toast.makeText(context, "ZIP đã sẵn sàng để chia sẻ", Toast.LENGTH_LONG).show()
                }
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    suspend fun loadRepoMeta(source: SourceRef) {
        val ids = when (source) {
            is SourceRef.GitHub -> source.owner to source.repo
            is SourceRef.GitHubFile -> source.owner to source.repo
            else -> return
        }
        val meta = withContext(Dispatchers.IO) {
            runCatching { GitHubMetaClient(UrlConnectionTransport(), token).load(ids.first, ids.second) }.getOrNull()
        }
        if (meta != null) repoMeta = meta
    }

    // Rotation/process recreation: bring back the repo the user was browsing.
    LaunchedEffect(Unit) {
        if (!restoreSession || screen == SCREEN_HOME) {
            restoring = false
            return@LaunchedEffect
        }
        try {
            val saved = withContext(Dispatchers.IO) { sessionStore.load() }
            if (saved != null) {
                ref = saved.ref
                snapshot = saved.snapshot
                selectedEntry = null
                screen = SCREEN_BROWSER
                loadRepoMeta(saved.ref)
            }
        } finally {
            restoring = false
        }
    }

    LaunchedEffect(errorText) {
        val msg = errorText
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            errorText = null
        }
    }

    fun startFetch(raw: String) {
        if (loadingFetch) return
        val parsed = SourceUrlParser.parse(raw)
        val failure = parsed.exceptionOrNull()
        if (failure != null) {
            errorText = friendlyError(failure)
            return
        }
        val sourceRef = parsed.getOrThrow()
        repoMeta = null
        loadingFetch = true
        loadingText = "Đang lấy danh sách tệp…"
        scope.launch {
            try {
                val snap = withContext(Dispatchers.IO) { loader.load(sourceRef) }
                val effective = loader.effectiveRef(sourceRef, snap)
                ref = effective
                snapshot = snap
                selectedEntry = null
                screen = SCREEN_BROWSER
                launch(Dispatchers.IO) { sessionStore.save(effective, snap) }
                launch { loadRepoMeta(effective) }
                prefs.addHistory(historySafeUrl(sourceRef.canonicalUrl()))
                history = prefs.loadHistory()
                if (snap.entries.isEmpty()) {
                    errorText = "Link hợp lệ nhưng không tìm thấy tệp mã nguồn nào."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorText = friendlyError(e)
            } finally {
                loadingFetch = false
            }
        }
    }

    LaunchedEffect(externalUrl?.nonce) {
        val incoming = externalUrl ?: return@LaunchedEffect
        if (incoming.nonce == consumedNonce) return@LaunchedEffect
        consumedNonce = incoming.nonce
        if (incoming.trusted) {
            pendingUrl = incoming.url
        } else {
            input = incoming.url
            screen = SCREEN_HOME
            Toast.makeText(context, "Đã nhận link — nhấn Lấy mã nguồn để tải", Toast.LENGTH_LONG).show()
        }
    }

    LaunchedEffect(pendingUrl to loadingFetch) {
        val url = pendingUrl ?: return@LaunchedEffect
        if (loadingFetch) return@LaunchedEffect
        pendingUrl = null
        input = url
        screen = SCREEN_HOME
        startFetch(url)
    }

    fun exportZip(shareAfter: Boolean, overrideSnapshot: SourceSnapshot? = null) {
        val currentRef = ref ?: return
        val snap = overrideSnapshot ?: snapshot ?: return
        if (zipJob != null) return
        zipFile = ""
        zipProgress = 0 to snap.entries.size
        zipJob = scope.launch {
            try {
                val built = withContext(Dispatchers.IO) {
                    Exporter.buildZip(
                        context = context,
                        ref = currentRef,
                        snapshot = snap,
                        loader = loader,
                        onProgress = { done, total -> zipProgress = done to total },
                        onFile = { path -> zipFile = path },
                        isCancelled = { zipJob?.isCancelled == true },
                    )
                }
                val savedPath: String? = if (shareAfter) null else withContext(Dispatchers.IO) {
                    Exporter.saveToDownloads(context, built.file, "application/zip")
                }
                withContext(Dispatchers.Main) {
                    val warnings = buildList {
                        if (built.failed > 0) add("Thiếu ${built.failed} tệp do lỗi tải")
                        if (snap.truncated) add("danh sách gốc bị cắt ngắn — ZIP có thể thiếu tệp")
                    }
                    if (shareAfter) {
                        pendingShareFile = built.file
                        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                            pendingShareFile = null
                            Exporter.shareFile(context, built.file, "application/zip")
                        }
                    }
                    val baseMsg = if (shareAfter) {
                        "ZIP đã sẵn sàng để chia sẻ"
                    } else {
                        "Đã lưu ZIP: $savedPath"
                    }
                    val msg = if (warnings.isEmpty()) baseMsg else "$baseMsg. Lưu ý: ${warnings.joinToString("; ")}"
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorText = friendlyError(e)
            } finally {
                zipProgress = null
                zipJob = null
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when (screen) {
                SCREEN_BROWSER -> {
                    val snap = snapshot
                    if (snap == null) {
                        if (restoring) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        } else {
                            LaunchedEffect(Unit) { screen = SCREEN_HOME }
                        }
                    } else {
                        BackHandler { screen = SCREEN_HOME }
                        BrowserScreen(
                            snapshot = snap,
                            onBack = { screen = SCREEN_HOME },
                            onOpenFile = { entry ->
                                selectedEntry = entry
                                viewerReturnScreen = SCREEN_BROWSER
                                viewerInitialLine = 0
                                screen = SCREEN_VIEWER
                            },
                            onDownloadZip = { exportZip(shareAfter = false) },
                            onShareZip = { exportZip(shareAfter = true) },
                            zipBusy = zipProgress != null,
                            onSearchAll = { screen = SCREEN_SEARCH },
                            repoMeta = repoMeta,
                            onExportSelected = { paths ->
                                if (paths.isNotEmpty()) {
                                    val subset = snap.copy(entries = snap.entries.filter { it.path in paths })
                                    exportZip(shareAfter = false, overrideSnapshot = subset)
                                }
                            },
                            onOpenReadme = { readmeEntry ->
                                val currentRef = ref
                                if (currentRef != null) {
                                    readmeTitle = readmeEntry.path.substringAfterLast('/')
                                    readmeText = ""
                                    readmeLoading = true
                                    screen = SCREEN_README
                                    scope.launch {
                                        try {
                                            val content = withContext(Dispatchers.IO) {
                                                loader.fetchContent(currentRef, readmeEntry)
                                            }
                                            readmeText = content.text ?: "README không phải tệp văn bản."
                                        } catch (e: Exception) {
                                            readmeText = "Không tải được README: ${friendlyError(e)}"
                                        } finally {
                                            readmeLoading = false
                                        }
                                    }
                                }
                            },
                        )
                    }
                }
                SCREEN_README -> {
                    BackHandler { screen = SCREEN_BROWSER }
                    if (readmeLoading) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator()
                                Spacer(Modifier.size(12.dp))
                                Text("Đang tải README…")
                            }
                        }
                    } else {
                        MarkdownScreen(
                            title = readmeTitle,
                            markdown = readmeText,
                            onBack = { screen = SCREEN_BROWSER },
                        )
                    }
                }
                SCREEN_SEARCH -> {
                    val snap = snapshot
                    val currentRef = ref
                    if (snap == null || currentRef == null) {
                        if (restoring) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        } else {
                            LaunchedEffect(Unit) { screen = SCREEN_HOME }
                        }
                    } else {
                        SearchScreen(
                            snapshot = snap,
                            ref = currentRef,
                            loader = loader,
                            onBack = { screen = SCREEN_BROWSER },
                            onOpenHit = { hit ->
                                val entry = snap.entries.firstOrNull { it.path == hit.path }
                                if (entry == null) {
                                    errorText = "Không tìm thấy tệp trong danh sách."
                                } else {
                                    selectedEntry = entry
                                    viewerInitialLine = hit.lineNumber
                                    viewerReturnScreen = SCREEN_SEARCH
                                    screen = SCREEN_VIEWER
                                }
                            },
                        )
                    }
                }
                SCREEN_VIEWER -> {
                    val entry = selectedEntry
                    val currentRef = ref
                    if (entry == null || currentRef == null) {
                        if (restoring) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        } else if (snapshot == null || currentRef == null) {
                            LaunchedEffect(Unit) { screen = SCREEN_HOME }
                        } else {
                            LaunchedEffect(Unit) { screen = SCREEN_BROWSER }
                        }
                    } else {
                        BackHandler {
                            screen = viewerReturnScreen
                            viewerInitialLine = 0
                        }
                        ViewerScreen(
                            entry = entry,
                            fetchContent = { e -> loader.fetchContent(currentRef, e) },
                            onBack = {
                                screen = viewerReturnScreen
                                viewerInitialLine = 0
                            },
                            initialLine = viewerInitialLine,
                        )
                    }
                }
                else -> {
                    HomeScreen(
                        input = input,
                        onInputChange = { input = it },
                        onFetch = { startFetch(input) },
                        loading = loadingFetch,
                        history = history,
                        onHistoryClick = { url ->
                            input = url
                            startFetch(url)
                        },
                        onRemoveHistory = { url ->
                            prefs.removeHistory(url)
                            history = prefs.loadHistory()
                        },
                        onClearHistory = {
                            prefs.clearHistory()
                            history = prefs.loadHistory()
                        },
                        token = token,
                        onSaveToken = { newToken ->
                            prefs.saveToken(newToken)
                            token = prefs.loadToken()
                            Toast.makeText(context, "Đã lưu token", Toast.LENGTH_SHORT).show()
                        },
                        onClearToken = {
                            prefs.saveToken("")
                            token = ""
                        },
                    )
                }
            }

            if (loadingFetch) {
                Card(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.size(12.dp))
                        Text(loadingText, fontSize = 14.sp)
                    }
                }
            }
        }
    }

    val progress = zipProgress
    if (progress != null) {
        val (done, total) = progress
        AlertDialog(
            onDismissRequest = { },
            title = { Text("Đang tạo ZIP toàn bộ") },
            text = {
                Column {
                    if (total > 0) {
                        LinearProgressIndicator(
                            progress = { done.toFloat() / total.toFloat() },
                            modifier = Modifier.padding(bottom = 10.dp),
                        )
                        Text("Đang tải tệp $done/$total…")
                        if (zipFile.isNotBlank()) {
                            Text(
                                text = zipFile,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        CircularProgressIndicator()
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { zipJob?.cancel() }) { Text("Huỷ") }
            },
        )
    }
}

private val SensitiveQueryKeys = listOf(
    "token", "password", "passwd", "secret", "auth", "signature", "sig", "access_key", "api_key", "apikey", "key",
)

/** URL as stored in history: no user-info, no fragment, credential-ish query params dropped. */
fun historySafeUrl(raw: String): String = try {
    val uri = URI(raw)
    val query = uri.rawQuery
        ?.split('&')
        ?.filter { param ->
            val key = param.substringBefore('=').lowercase()
            SensitiveQueryKeys.none { key.contains(it) }
        }
        ?.joinToString("&")
        ?.takeIf { it.isNotBlank() }
    val port = if (uri.port > 0) ":${uri.port}" else ""
    buildString {
        append(uri.scheme).append("://").append(uri.host).append(port)
        append(uri.rawPath ?: "")
        if (!query.isNullOrEmpty()) append('?').append(query)
    }
} catch (_: Exception) {
    raw.substringBefore('#')
}

fun friendlyError(e: Throwable): String {
    // Transport wraps network cause in SourceException; walk chain first.
    if (generateSequence(e as Throwable?) { it.cause }.any {
            it is java.net.UnknownHostException || it is java.net.ConnectException ||
                it is java.net.SocketTimeoutException
        }
    ) {
        return "Không kết nối được. Kiểm tra mạng."
    }
    return when (e) {
        is HttpStatusException -> when (e.status) {
            401 -> "Token không hợp lệ hoặc thiếu quyền."
            403 -> if (e.url.contains("api.github.com") ||
                (e.message?.contains("rate limit", ignoreCase = true) == true)
            ) {
                "Bị từ chối (403) — GitHub có thể đã hết lượt dùng không token. Thêm token ở trang chủ rồi thử lại."
            } else {
                "Không có quyền truy cập (403)."
            }
            404 -> "Không tìm thấy tài nguyên (404). Kiểm tra lại link."
            429 -> "Quá nhiều yêu cầu (429). Đợi một lát rồi thử lại."
            else -> "Lỗi máy chủ (${e.status}). Thử lại sau."
        }
        is UnknownHostException, is ConnectException, is SocketTimeoutException ->
            "Không kết nối được. Kiểm tra mạng."
        is SourceException -> e.message ?: "Không tải được nguồn. Thử lại."
        else -> e.message?.takeIf { it.isNotBlank() } ?: "Đã xảy ra lỗi. Thử lại."
    }
}
