package com.sourcegrabber.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sourcegrabber.app.R
import com.sourcegrabber.app.core.MarkdownParser
import com.sourcegrabber.app.core.MdBlock

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarkdownScreen(
    title: String,
    markdown: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val blocks = remember(markdown) { MarkdownParser.parse(markdown) }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_back), contentDescription = "Quay lại")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(blocks, key = { index, _ -> index }) { _, block ->
                MdBlockView(block)
            }
            item {
                Text(
                    "Markdown từ README của nguồn",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun MdBlockView(block: MdBlock) {
    when (block) {
        is MdBlock.Heading -> {
            val size = when (block.level) {
                1 -> 24.sp
                2 -> 20.sp
                else -> 17.sp
            }
            InlineText(block.text, fontSize = size, fontWeight = FontWeight.Bold)
        }
        is MdBlock.Paragraph -> InlineText(block.text, fontSize = 15.sp, lineHeight = 22.sp)
        is MdBlock.Code -> CodeBlock(block)
        is MdBlock.BulletList -> {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                block.items.forEachIndexed { index, item ->
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            if (block.ordered) "${index + 1}." else "•",
                            fontSize = 15.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(28.dp),
                        )
                        Box(Modifier.weight(1f)) { InlineText(item, fontSize = 15.sp, lineHeight = 22.sp) }
                    }
                }
            }
        }
        is MdBlock.Quote -> {
            Box(
                Modifier.fillMaxWidth()
                    .border(width = 0.dp, color = MaterialTheme.colorScheme.surface)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f), RoundedCornerShape(4.dp))
                    .padding(start = 0.dp),
            ) {
                Row {
                    Box(
                        Modifier.size(width = 3.dp, height = 48.dp)
                            .background(MaterialTheme.colorScheme.tertiary, RoundedCornerShape(2.dp)),
                    )
                    Spacer(Modifier.size(10.dp))
                    Box(Modifier.weight(1f).padding(vertical = 6.dp)) {
                        InlineText(block.text, fontSize = 15.sp, lineHeight = 22.sp, fontStyle = FontStyle.Italic)
                    }
                }
            }
        }
        MdBlock.Divider -> HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun CodeBlock(block: MdBlock.Code) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    Column(
        modifier = Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                block.language ?: "code",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(
                onClick = {
                    clipboard.setText(AnnotatedString(block.code))
                    Toast.makeText(context, "Đã chép mã", Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.size(36.dp),
            ) {
                Icon(painterResource(R.drawable.ic_copy), contentDescription = "Chép mã", modifier = Modifier.size(18.dp))
            }
        }
        Text(
            block.code,
            fontFamily = FontFamily.Monospace,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 6.dp),
        )
    }
}

@Composable
private fun InlineText(
    text: String,
    fontSize: androidx.compose.ui.unit.TextUnit,
    lineHeight: androidx.compose.ui.unit.TextUnit = fontSize,
    fontWeight: FontWeight = FontWeight.Normal,
    fontStyle: FontStyle = FontStyle.Normal,
) {
    val context = LocalContext.current
    val primary = MaterialTheme.colorScheme.primary
    val annotated = remember(text, primary) { buildInline(text, primary) }
    @Suppress("DEPRECATION")
    ClickableText(
        text = annotated,
        style = androidx.compose.ui.text.TextStyle(
            fontSize = fontSize,
            lineHeight = lineHeight,
            fontWeight = fontWeight,
            fontStyle = fontStyle,
            color = MaterialTheme.colorScheme.onSurface,
        ),
        onClick = { offset ->
            annotated.getStringAnnotations(tag = "URL", start = offset, end = offset)
                .firstOrNull()?.let { ann ->
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ann.item)))
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(context, "Không mở được liên kết", Toast.LENGTH_SHORT).show()
                    } catch (_: Exception) {
                        Toast.makeText(context, "Không mở được liên kết", Toast.LENGTH_SHORT).show()
                    }
                }
        },
    )
}

private fun buildInline(
    text: String,
    primary: androidx.compose.ui.graphics.Color,
): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        when {
            text.startsWith("**", i) || text.startsWith("__", i) -> {
                val marker = text.substring(i, i + 2)
                val end = text.indexOf(marker, i + 2)
                if (end > i + 2) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(text.substring(i + 2, end)) }
                    i = end + 2
                } else { append(text[i]); i++ }
            }
            text.startsWith("![", i) -> {
                val parsed = parseLink(text, i + 1)
                if (parsed != null) {
                    withStyle(SpanStyle(color = primary, textDecoration = TextDecoration.Underline)) {
                        pushStringAnnotation("URL", parsed.second)
                        append(parsed.first)
                        pop()
                    }
                    i = parsed.third
                } else { append(text[i]); i++ }
            }
            text[i] == '[' -> {
                val parsed = parseLink(text, i)
                if (parsed != null) {
                    withStyle(SpanStyle(color = primary, textDecoration = TextDecoration.Underline)) {
                        pushStringAnnotation("URL", parsed.second)
                        append(parsed.first)
                        pop()
                    }
                    i = parsed.third
                } else { append(text[i]); i++ }
            }
            text[i] == '`' -> {
                val double = text.startsWith("``", i)
                val marker = if (double) "``" else "`"
                val end = text.indexOf(marker, i + marker.length)
                if (end > i + marker.length) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(text.substring(i + marker.length, end)) }
                    i = end + marker.length
                } else { append(text[i]); i++ }
            }
            text[i] == '*' || text[i] == '_' -> {
                val marker = text[i].toString()
                val end = text.indexOf(marker, i + 1)
                if (end > i + 1 && text[end - 1] != ' ') {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(text.substring(i + 1, end)) }
                    i = end + 1
                } else { append(text[i]); i++ }
            }
            else -> { append(text[i]); i++ }
        }
    }
}

private fun parseLink(text: String, start: Int): Triple<String, String, Int>? {
    if (start >= text.length || text[start] != '[') return null
    val labelEnd = text.indexOf(']', start + 1)
    if (labelEnd < 0 || labelEnd + 1 >= text.length || text[labelEnd + 1] != '(') return null
    val urlEnd = text.indexOf(')', labelEnd + 2)
    if (urlEnd < 0) return null
    val url = text.substring(labelEnd + 2, urlEnd).trim()
    if (url.isEmpty()) return null
    return Triple(text.substring(start + 1, labelEnd), url, urlEnd + 1)
}
