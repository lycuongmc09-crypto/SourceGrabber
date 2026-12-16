package com.sourcegrabber.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sourcegrabber.app.R

private val Samples = listOf(
    "Repo GitHub nhỏ" to "https://github.com/octocat/Hello-World",
    "Repo GitLab" to "https://gitlab.com/pages/plain-html",
    "Một file raw" to "https://raw.githubusercontent.com/octocat/Hello-World/master/README",
    "Trang web" to "https://example.com",
    "File ZIP" to "https://github.com/octocat/Hello-World/archive/refs/heads/master.zip",
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    input: String,
    onInputChange: (String) -> Unit,
    onFetch: () -> Unit,
    loading: Boolean,
    history: List<String>,
    onHistoryClick: (String) -> Unit,
    onRemoveHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
    token: String,
    onSaveToken: (String) -> Unit,
    onClearToken: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var showToken by rememberSaveable { mutableStateOf(token.isNotBlank()) }
    var tokenField by remember(token) { mutableStateOf(token) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        // Header
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(BrandNavy, BrandTealDark))),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 24.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .background(BrandTeal, RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_code),
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                    Spacer(Modifier.size(14.dp))
                    Column {
                        Text(
                            "SourceGrabber",
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (token.isNotBlank()) "Token đã lưu · giới hạn GitHub cao hơn"
                            else "Chưa có token · GitHub 60 yêu cầu/giờ",
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Spacer(Modifier.height(2.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Dán link vào đây",
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
            )
            OutlinedTextField(
                value = input,
                onValueChange = onInputChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("https://github.com/nguoidung/ten-repo") },
                leadingIcon = {
                    Icon(painterResource(R.drawable.ic_link), contentDescription = "Link")
                },
                trailingIcon = {
                    if (input.isNotEmpty()) {
                        IconButton(onClick = { onInputChange("") }, modifier = Modifier.minimumInteractiveComponentSize()) {
                            Icon(painterResource(R.drawable.ic_close), contentDescription = "Xoá link")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
            )
            Text(
                "Dán link GitHub, raw file, trang web hoặc .zip",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
            )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = {
                        clipboard.getText()?.text?.trim()?.takeIf { it.isNotBlank() }?.let(onInputChange)
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_paste),
                        contentDescription = "Dán từ bộ nhớ",
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.size(8.dp))
                    Text("Dán từ bộ nhớ")
                }
                Button(
                    onClick = onFetch,
                    enabled = input.isNotBlank() && !loading,
                    modifier = Modifier.weight(1.4f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandTealDark),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_download),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(if (loading) "Đang lấy…" else "Lấy mã nguồn")
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Samples.forEach { (label, url) ->
                    AssistChip(
                        onClick = { onInputChange(url) },
                        label = { Text(label) },
                        leadingIcon = {
                            Icon(
                                painterResource(R.drawable.ic_link),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                        ),
                    )
                }
            }

            // GitHub token (optional)
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { showToken = !showToken },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "GitHub token (tuỳ chọn)",
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            painterResource(R.drawable.ic_chevron),
                            contentDescription = if (showToken) "Thu gọn" else "Mở rộng",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    if (showToken) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "Không token GitHub chỉ cho 60 yêu cầu/giờ cho mỗi IP. Token chỉ lưu trong app này trên máy bạn.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp,
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = tokenField,
                            onValueChange = { tokenField = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("ghp_…") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { onSaveToken(tokenField) },
                                shape = RoundedCornerShape(12.dp),
                            ) { Text("Lưu token") }
                            if (token.isNotBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        onClearToken()
                                        tokenField = ""
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                ) { Text("Xoá token đã lưu") }
                            }
                        }
                        if (token.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Đã lưu: ${token.take(4)}••••••",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 13.sp,
                            )
                        }
                    }
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Khả năng", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    listOf(
                        "GitHub: toàn bộ tệp của repo, nhánh và thư mục con",
                        "Trang web: HTML và tài nguyên cùng origin",
                        "Tệp .zip: giải nén và duyệt nội dung",
                    ).forEach { line ->
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(
                                painterResource(R.drawable.ic_check),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.size(8.dp))
                            Text(line, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            // History
            if (history.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_history),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        "Lịch sử",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onClearHistory, modifier = Modifier.minimumInteractiveComponentSize()) { Text("Xoá hết") }
                }
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                ) {
                    Column {
                        history.forEachIndexed { index, url ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onHistoryClick(url) }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    painterResource(R.drawable.ic_link),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.size(10.dp))
                                Text(
                                    url,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontSize = 14.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(onClick = { onRemoveHistory(url) }, modifier = Modifier.minimumInteractiveComponentSize()) {
                                    Icon(
                                        painterResource(R.drawable.ic_delete),
                                        contentDescription = "Xoá khỏi lịch sử",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                            if (index < history.lastIndex) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(start = 42.dp)
                                        .height(1.dp)
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                )
                            }
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Lịch sử",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "Chưa có lịch sử. Link bạn tải sẽ xuất hiện ở đây.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                    )
                }
            }

            Text(
                "SourceGrabber 1.0.0",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Spacer(Modifier.height(20.dp))
        }
    }
}

