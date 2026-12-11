@file:OptIn(ExperimentalMaterial3Api::class)

package com.yuanbao.reader.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuanbao.reader.catalog.PublicDomainBook
import com.yuanbao.reader.format.BookImporter
import com.yuanbao.reader.ui.ComplianceBanner
import com.yuanbao.reader.ui.state.ReaderState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

private val dlClient = OkHttpClient.Builder()
    .connectTimeout(12, TimeUnit.SECONDS)
    .readTimeout(25, TimeUnit.SECONDS).build()

/** 公版书目详情：元数据 + 公版依据 + 官方入口 + 用户主动下载入库。 */
@Composable
fun PublicBookSheet(
    book: PublicDomainBook,
    state: ReaderState,
    scope: CoroutineScope,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp)
                .verticalScroll(rememberScrollState())
        ) {
            ComplianceBanner(compact = true)
            Spacer(Modifier.height(10.dp))
            Text(book.title, style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold)
            Text("${book.author} · ${book.lang} · ${book.era} · ${book.genre}",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            Card(colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f))) {
                Column(Modifier.padding(12.dp)) {
                    Text("来源：${book.source}", fontSize = 12.sp)
                    Text("公版依据：${book.rights}", fontSize = 12.sp)
                    if (book.note.isNotBlank())
                        Text("提示：${book.note}", fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("本应用只提供书目元数据与官方入口，不含正文、不自动下载。" +
                "公版状态按来源机构口径标注，不同法域规则不同，请自行确认你所在地法律与该版本权利状态。",
                fontSize = 11.sp, lineHeight = 16.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    modifier = Modifier.weight(1f),
                    onClick = { openExternal(ctx, book.searchUrl) }
                ) { Text("打开官方页面", fontSize = 12.sp) }
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("检索词", book.query))
                        note = "检索词已复制"
                    }
                ) { Text("复制检索词", fontSize = 12.sp) }
            }
            if (book.isDownloadable) {
                Spacer(Modifier.height(8.dp))
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            val bytes = withContext(Dispatchers.IO) {
                                try {
                                    dlClient.newCall(Request.Builder().url(book.downloadUrl).build())
                                        .execute().use { r ->
                                            if (!r.isSuccessful) null
                                            else r.body?.bytes()?.takeIf { it.size <= 25 * 1024 * 1024 }
                                        }
                                } catch (e: Throwable) { null }
                            }
                            note = if (bytes == null) "下载失败，请检查网络或打开官方页面" else {
                                try {
                                    val ext = when {
                                        book.downloadUrl.contains(".epub") -> ".epub"
                                        book.downloadUrl.contains(".mobi") -> ".mobi"
                                        else -> ".txt"
                                    }
                                    val res = BookImporter(ctx, state.store)
                                        .importBytes(bytes, book.title + ext)
                                    state.books = state.store.books()
                                    "${res.message} · 已加入书架"
                                } catch (e: Throwable) { "导入失败：${e.message ?: "格式不支持"}" }
                            }
                            busy = false
                        }
                    }
                ) { Text(if (busy) "下载并导入中…" else "下载并加入书架（公版）", fontSize = 12.sp) }
            }
            if (note.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(note, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onDismiss, Modifier.fillMaxWidth()) { Text("关闭") }
            Spacer(Modifier.height(12.dp))
        }
    }
}

private fun openExternal(ctx: Context, url: String) {
    try {
        if (url.startsWith("http://") || url.startsWith("https://"))
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Throwable) { }
}
