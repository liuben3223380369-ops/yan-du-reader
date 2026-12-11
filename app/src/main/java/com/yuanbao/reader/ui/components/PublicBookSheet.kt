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
import com.yuanbao.reader.catalog.PublicTextFetcher
import com.yuanbao.reader.format.BookImporter
import com.yuanbao.reader.ui.ComplianceBanner
import com.yuanbao.reader.ui.ReaderState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** 公版书目详情：元数据 + 公版依据 + 官方入口 + 用户主动下载入库。 */
@Composable
fun PublicBookSheet(
    book: PublicDomainBook,
    state: ReaderState,
    scope: CoroutineScope,
    onOpenBook: (com.yuanbao.reader.model.Book) -> Unit = {},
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
            Button(
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy,
                onClick = {
                    busy = true
                    note = "正在从公开目录取回公版正文…"
                    scope.launch {
                        val fetched = PublicTextFetcher.fetch(book)
                        if (fetched == null) {
                            note = "未取到可直接阅读的公版正文（站点可能分卷或网络不可达）。" +
                                "请用下方「官方页面」，或把本地 TXT / EPUB 导入书架。"
                        } else {
                            try {
                                val res = BookImporter(ctx, state.store)
                                    .importBytes(fetched.bytes, book.title + fetched.ext)
                                state.refresh()
                                note = "已取回（${fetched.via}）· 正文落本机，离线可读"
                                onOpenBook(res.book)
                                onDismiss()
                            } catch (e: Throwable) {
                                note = "导入失败：${e.message ?: "格式不支持"}，可改用官方页面"
                            }
                        }
                        busy = false
                    }
                }
            ) { Text(if (busy) "取回正文中…" else "在 APP 内阅读（取回公版正文）", fontSize = 13.sp) }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = { openExternal(ctx, book.searchUrl) }
                ) { Text("官方页面", fontSize = 11.sp) }
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("检索词", book.query))
                        note = "检索词已复制"
                    }
                ) { Text("复制检索词", fontSize = 11.sp) }
            }
            Spacer(Modifier.height(6.dp))
            Text("正文不进安装包，只在你点击后从公开站点取回并落本机；之后离线可读，" +
                "可加书签 / 笔记 / 听书 / 换源 / 同步进度。古籍分卷站点可能只返回目录或首卷，" +
                "内容不完整时请用官方页面或导入本地文件。",
                fontSize = 10.sp, lineHeight = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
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
