package com.yuanbao.reader.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 轻量封面异步加载（v4.5）。不引入 Glide/Coil 这类重型图片库：
 * 只在卡片可见时用 OkHttp 取一次字节，解码成 Bitmap，按 URL 缓存于 Composition 内。
 * 失败 / 空 URL 时退回首字占位，不阻塞列表、不白屏。
 */
private val coverClient = OkHttpClient.Builder()
    .connectTimeout(6, TimeUnit.SECONDS)
    .readTimeout(8, TimeUnit.SECONDS)
    .build()

@Composable
fun CoverImage(url: String, name: String, modifier: Modifier = Modifier) {
    var bmp by remember(url) { mutableStateOf<android.graphics.Bitmap?>(null) }
    val shape = RoundedCornerShape(6.dp)

    LaunchedEffect(url) {
        if (url.isBlank() || !(url.startsWith("http://") || url.startsWith("https://"))) return@LaunchedEffect
        if (bmp != null) return@LaunchedEffect
        val data = withContext(Dispatchers.IO) {
            try {
                coverClient.newCall(Request.Builder().url(url).build()).execute().use { r ->
                    if (!r.isSuccessful) null
                    else r.body?.bytes()?.takeIf { it.size <= 2 * 1024 * 1024 }
                }
            } catch (e: Throwable) { null }
        }
        if (data != null) {
            val decoded = withContext(Dispatchers.IO) {
                try { BitmapFactory.decodeByteArray(data, 0, data.size) }
                catch (e: Throwable) { null }
            }
            if (decoded != null) bmp = decoded
        }
    }

    Box(
        modifier.size(width = 58.dp, height = 80.dp).clip(shape)
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center
    ) {
        val b = bmp
        if (b != null) {
            Image(b.asImageBitmap(), contentDescription = "$name 封面",
                modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        } else {
            Text(name.trim().take(1).ifBlank { "书" },
                fontSize = 26.sp, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}
