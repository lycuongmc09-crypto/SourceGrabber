package com.sourcegrabber.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp")
private const val MAX_HEX_BYTES = 8192
private const val MAX_IMAGE_DIMENSION = 2048

fun hexDump(bytes: ByteArray, maxBytes: Int = 8192): List<String> {
    if (bytes.isEmpty() || maxBytes <= 0) return emptyList()
    val limit = minOf(bytes.size.toLong(), maxBytes.toLong()).toInt()
    val rows = ArrayList<String>((limit + 15) / 16)
    var offset = 0
    while (offset < limit) {
        val count = minOf(16, limit - offset)
        val hex = StringBuilder(47)
        val ascii = StringBuilder(16)
        for (i in 0 until 16) {
            if (i > 0) hex.append(' ')
            if (i < count) {
                val value = bytes[offset + i].toInt() and 0xFF
                hex.append(value.toString(16).padStart(2, '0'))
                ascii.append(if (value in 0x20..0x7E) value.toChar() else '.')
            } else {
                hex.append("  ")
                ascii.append(' ')
            }
        }
        rows += String.format(Locale.ROOT, "%08x  %s  |%s|", offset, hex, ascii)
        offset += count
    }
    return rows
}

@Composable
fun BinaryPreview(bytes: ByteArray, path: String, modifier: Modifier = Modifier) {
    val extension = path.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val shownBytes = minOf(bytes.size, MAX_HEX_BYTES)
    val isImage = extension in IMAGE_EXTENSIONS
    val bitmap: Bitmap? = remember(bytes, path) {
        if (!isImage || bytes.isEmpty()) {
            null
        } else {
            try {
                decodeSampledBitmap(bytes)
            } catch (_: OutOfMemoryError) {
                null
            } catch (_: Exception) {
                null
            }
        }
    }

    if (bitmap != null) {
        Column(
            modifier = modifier
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(12.dp),
        ) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = path.substringAfterLast('/'),
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer),
            )
        }
        return
    }

    val header = if (isImage) {
        "Ảnh không giải mã được • hiển thị $shownBytes byte đầu"
    } else {
        "Không xem trước được • hiển thị $shownBytes byte đầu"
    }
    val rows = remember(bytes) { hexDump(bytes, MAX_HEX_BYTES) }
    Column(modifier = modifier.horizontalScroll(rememberScrollState())) {
        Text(
            text = header,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        LazyColumn(
            modifier = Modifier
                .width(720.dp)
                .fillMaxHeight(),
        ) {
            items(rows, key = { it.substring(0, 8) }) { row ->
                Text(
                    text = row,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 1.dp),
                )
            }
        }
    }
}

private fun decodeSampledBitmap(bytes: ByteArray): Bitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    if (options.outWidth <= 0 || options.outHeight <= 0) return null
    var sampleSize = 1
    while (maxOf(options.outWidth, options.outHeight) / sampleSize > MAX_IMAGE_DIMENSION) {
        sampleSize *= 2
    }
    val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
}
