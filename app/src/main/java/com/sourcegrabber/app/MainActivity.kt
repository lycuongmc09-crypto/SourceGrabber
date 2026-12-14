package com.sourcegrabber.app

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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sourcegrabber.app.core.FileEntry
import com.sourcegrabber.app.core.HttpStatusException
import com.sourcegrabber.app.core.SourceException
import com.sourcegrabber.app.core.SourceLoader
import com.sourcegrabber.app.core.SourceRef
import com.sourcegrabber.app.core.SourceSnapshot
import com.sourcegrabber.app.core.SourceUrlParser
import com.sourcegrabber.app.data.PrefsStore
import com.sourcegrabber.app.ui.BrowserScreen
import com.sourcegrabber.app.ui.HomeScreen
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

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SourceGrabberTheme {
                AppRoot()
            }
        }
    }
}

private const val SCREEN_HOME = "home"
private const val SCREEN_BROWSER = "browser"
private const val SCREEN_VIEWER = "viewer"

@Composable
private fun AppRoot() {
    val context = LocalContext.current
    val prefs = remember { PrefsStore(context) }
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

    var loadingFetch by remember { mutableStateOf(false) }
    var loadingText by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    var zipProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var zipJob by remember { mutableStateOf<Job?>(null) }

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
        loadingFetch = true
        loadingText = "Đang lấy danh sách tệp…"
        scope.launch {
            try {
                val snap = withContext(Dispatchers.IO) { loader.load(sourceRef) }
                ref = loader.effectiveRef(sourceRef, snap)
                snapshot = snap
                selectedEntry = null
                screen = SCREEN_BROWSER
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

    fun exportZip(shareAfter: Boolean) {
        val currentRef = ref ?: return
        val snap = snapshot ?: return
        if (zipJob != null) return
        zipProgress = 0 to snap.entries.size
        zipJob = scope.launch {
            try {
                val built = withContext(Dispatchers.IO) {
                    Exporter.buildZip(context, currentRef, snap, loader) { done, total ->
                        scope.launch { zipProgress = done to total }
                    }
                }
                val savedPath: String? = if (shareAfter) null else withContext(Dispatchers.IO) {
                    Exporter.saveToDownloads(context, built.file, "application/zip")
                }
                withContext(Dispatchers.Main) {
                    val warnings = buildList {
                        if (built.failed > 0) add("Thiếu ${built.failed} tệp do lỗi tải")
                        if (snap.truncated) add("danh sách gốc bị GitHub cắt ngắn — ZIP có thể thiếu tệp")
                    }
                    if (shareAfter) {
                        Exporter.shareFile(context, built.file, "application/zip")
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
                        screen = SCREEN_HOME
                    } else {
                        BackHandler { screen = SCREEN_HOME }
                        BrowserScreen(
                            snapshot = snap,
                            onBack = { screen = SCREEN_HOME },
                            onOpenFile = { entry ->
                                selectedEntry = entry
                                screen = SCREEN_VIEWER
                            },
                            onDownloadZip = { exportZip(shareAfter = false) },
                            onShareZip = { exportZip(shareAfter = true) },
                            zipBusy = zipProgress != null,
                        )
                    }
                }
                SCREEN_VIEWER -> {
                    val entry = selectedEntry
                    val currentRef = ref
                    if (entry == null || currentRef == null) {
                        screen = SCREEN_BROWSER
                    } else {
                        BackHandler { screen = SCREEN_BROWSER }
                        ViewerScreen(
                            entry = entry,
                            fetchContent = { e -> loader.fetchContent(currentRef, e) },
                            onBack = { screen = SCREEN_BROWSER },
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

fun friendlyError(e: Throwable): String = when (e) {
    is HttpStatusException -> when (e.status) {
        404 -> "Không tìm thấy tài nguyên (404). Kiểm tra lại link."
        403 -> "Bị từ chối (403) — GitHub có thể đã hết lượt dùng không token. Thêm token ở trang chủ rồi thử lại."
        429 -> "Quá nhiều yêu cầu (429). Đợi một lát rồi thử lại."
        else -> "Lỗi máy chủ (${e.status}). Thử lại sau."
    }
    is UnknownHostException, is ConnectException, is SocketTimeoutException ->
        "Không kết nối được mạng. Kiểm tra Wi-Fi/4G rồi thử lại."
    is SourceException -> e.message ?: "Không tải được nguồn. Thử lại."
    else -> e.message?.takeIf { it.isNotBlank() } ?: "Đã xảy ra lỗi. Thử lại."
}
