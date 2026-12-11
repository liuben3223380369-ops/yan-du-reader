@file:OptIn(ExperimentalMaterial3Api::class)
@file:SuppressLint("SetJavaScriptEnabled")

package com.yuanbao.reader.ui.components

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.yuanbao.reader.format.BookImporter
import com.yuanbao.reader.model.Book
import com.yuanbao.reader.source.PublicCatalog
import com.yuanbao.reader.ui.ReaderState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * APP 内图书馆浏览器（v4.8）：全世界任何图书馆的公开页面都在这里打开，
 * 不跳系统浏览器；页面里的正文与电子书直链可以直接变成书架里的书并进阅读器。
 *
 * · 内嵌 WebView 与隐藏渲染通道共享同一 CookieManager 会话（站点自己写回的 Cookie），
 *   不自动登录、不填表、不绕过任何权限校验。
 * · 「存成书并阅读」取当前页正文（article/main 优先），落本机 filesDir 后直接开阅读器；
 *   「扫描电子书直链」列出页面里 .epub/.pdf/.txt/.mobi 链接，点一下下载入库。
 * · 地址栏可编辑：内置的 40 家之外，全世界任意图书馆 / Calibre 目录都能直接打开。
 */
private val browserClient = OkHttpClient.Builder()
    .connectTimeout(12, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS)
    .followRedirects(true)
    .build()

@Composable
fun InAppLibraryBrowserSheet(
    catalog: PublicCatalog,
    state: ReaderState,
    scope: CoroutineScope,
    onOpenBook: (Book) -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    var address by remember { mutableStateOf(catalog.url) }
    var pageTitle by remember { mutableStateOf(catalog.name) }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var links by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var webRef by remember { mutableStateOf<WebView?>(null) }
    val main = remember { Handler(Looper.getMainLooper()) }

    fun decodeJs(raw: String?): String = if (raw.isNullOrBlank() || raw == "null") "" else try {
        JSONObject("{\"v\":$raw}").optString("v") ?: ""
    } catch (e: Throwable) { "" }

    fun importText(text: String, name: String) {
        if (text.length < 80) {
            note = "当前页正文过短（${text.length} 字），可能是目录/登录壳；请进入正文页再存"
            return
        }
        busy = true
        scope.launch {
            try {
                val res = BookImporter(ctx, state.store)
                    .importBytes(text.toByteArray(Charsets.UTF_8), "$name.txt")
                state.refresh()
                note = "已入库：${res.message}"
                onOpenBook(res.book)
                onDismiss()
            } catch (e: Throwable) {
                note = "入库失败：${e.message ?: "格式不支持"}"
            }
            busy = false
        }
    }

    /** 完整版本：目录页不再只存一页，发现同站章节 → 逐页取正文 → 合并成整本。 */
    fun importWholeBook(html: String, name: String) {
        val chapters = com.yuanbao.reader.source.ChapterMerge
            .discover(html, address, 60)
        if (chapters.size < 2) {
            note = "当前页只发现 ${chapters.size} 个同站章节链接，请进入正文页用「存成书并阅读」"
            return
        }
        busy = true
        note = "发现 ${chapters.size} 个章节，正在逐页取正文…"
        scope.launch {
            val pages = withContext(Dispatchers.IO) {
                chapters.mapNotNull { ch ->
                    try {
                        browserClient.newCall(Request.Builder().url(ch.url).build()).execute().use { r ->
                            if (!r.isSuccessful) return@use null
                            val body = r.body?.string()?.take(400_000) ?: return@use null
                            val mainHtml = Regex(
                                "<(article|main|div)[^>]*class=[\"'][^\"']*(content|chapter|text|article)[^\"']*[\"'][^>]*>([\\s\\S]*?)</\\1>",
                                RegexOption.IGNORE_CASE
                            ).find(body)?.groupValues?.get(3) ?: body
                            val plain = Regex("<[^>]+>").replace(mainHtml, "")
                                .replace("&nbsp;", " ").trim()
                            if (plain.length < 30) null else ch.title to plain
                        }
                    } catch (e: Throwable) { null }
                }
            }
            val merged = com.yuanbao.reader.source.ChapterMerge.merge(pages)
            if (merged.length < 80) {
                note = "章节正文取回不足（${merged.length} 字），可能需要先在页面里登录或有反爬"
                busy = false
            } else {
                importText(merged, name)
                busy = false
            }
        }
    }

    fun importLink(url: String, name: String) {
        busy = true
        scope.launch {
            val bytes = withContext(Dispatchers.IO) {
                try {
                    browserClient.newCall(Request.Builder().url(url).build()).execute().use { r ->
                        if (!r.isSuccessful) null
                        else r.body?.bytes()?.takeIf { it.isNotEmpty() && it.size <= 25 * 1024 * 1024 }
                    }
                } catch (e: Throwable) { null }
            }
            if (bytes == null) note = "下载失败，请在页面里手动打开该链接"
            else try {
                val ext = when {
                    url.contains(".epub", true) -> ".epub"
                    url.contains(".pdf", true) -> ".pdf"
                    url.contains(".mobi", true) -> ".mobi"
                    else -> ".txt"
                }
                val res = BookImporter(ctx, state.store).importBytes(bytes, name + ext)
                state.refresh()
                note = "已入库：${res.message}"
                onOpenBook(res.book)
                onDismiss()
            } catch (e: Throwable) { note = "导入失败：${e.message ?: "格式不支持"}" }
            busy = false
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(0.92f)
                .navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(pageTitle, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1)
                    Text(catalog.region + " · " + catalog.language,
                        fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = onDismiss) { Text("关闭", fontSize = 11.sp) }
            }
            Spacer(Modifier.height(6.dp))

            OutlinedTextField(
                value = address, onValueChange = { address = it },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                textStyle = LocalTextStyle.current.copy(fontSize = 11.sp),
                placeholder = { Text("任意图书馆网址 / OPDS 页面", fontSize = 11.sp) }
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = {
                    val u = address.trim()
                    if (u.startsWith("http://") || u.startsWith("https://")) {
                        links = emptyList(); note = ""
                        webRef?.loadUrl(u)
                    } else note = "请输入完整 http(s) 地址"
                }, modifier = Modifier.weight(1f)) { Text("在 APP 内打开", fontSize = 11.sp) }
                OutlinedButton(onClick = { webRef?.goBack() }) { Text("后退", fontSize = 11.sp) }
                OutlinedButton(onClick = { webRef?.reload() }) { Text("刷新", fontSize = 11.sp) }
            }
            Spacer(Modifier.height(6.dp))

            Box(
                Modifier.fillMaxWidth().weight(1f)
                    .then(Modifier),
                contentAlignment = Alignment.Center
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { c ->
                        WebView(c).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.loadsImagesAutomatically = true
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.setSupportZoom(true)
                            if (catalog.userAgent.isNotBlank())
                                settings.userAgentString = catalog.userAgent
                            webViewClient = object : WebViewClient() {
                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    url?.let { address = it }
                                }
                                override fun onPageFinished(view: WebView?, url: String?) {
                                    view?.evaluateJavascript(
                                        "document.title||''"
                                    ) { raw -> main.post { pageTitle = decodeJs(raw).ifBlank { catalog.name } } }
                                }
                            }
                            webRef = this
                            loadUrl(catalog.url)
                        }
                    },
                    update = { }
                )
            }

            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        busy = true
                        webRef?.evaluateJavascript(
                            "(function(){var n=document.querySelector('article,main,[role=main],#content,.content,.chapter-content')||document.body;return (n.innerText||n.textContent||'').slice(0,2000000)})()"
                        ) { raw -> main.post {
                            busy = false
                            importText(decodeJs(raw), pageTitle.ifBlank { catalog.name })
                        } }
                    }
                ) { Text(if (busy) "处理中…" else "存成书并阅读", fontSize = 11.sp) }
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = {
                        webRef?.evaluateJavascript(
                            "(function(){var out=[];var s=new Set();document.querySelectorAll('a[href]').forEach(function(a){var h=a.href||'';if(/\\.(epub|pdf|mobi|txt|azw3)(\\?|$)/i.test(h)&&!s.has(h)){s.add(h);out.push((a.innerText||a.textContent||h).trim().slice(0,60)+'\\u0001'+h)}});return JSON.stringify(out)})()"
                        ) { raw -> main.post {
                            val arr = decodeJs(raw)
                            links = try {
                                val a = org.json.JSONArray(arr)
                                (0 until a.length()).mapNotNull { i ->
                                    val p = a.optString(i).split('\u0001')
                                    if (p.size == 2) p[0].ifBlank { "电子书" } to p[1] else null
                                }
                            } catch (e: Throwable) { emptyList() }
                            note = if (links.isEmpty()) "当前页未发现电子书直链" else "发现 ${links.size} 个直链"
                        } }
                    }
                ) { Text("扫描电子书直链", fontSize = 11.sp) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        busy = true
                        webRef?.evaluateJavascript(
                            "(function(){return document.documentElement.outerHTML.slice(0,900000)})()"
                        ) { raw -> main.post {
                            busy = false
                            importWholeBook(decodeJs(raw), pageTitle.ifBlank { catalog.name })
                        } }
                    }
                ) { Text("整书化：抓同站章节并合并成一本", fontSize = 11.sp) }
            }
            if (links.isNotEmpty()) {
                Column(Modifier.heightIn(max = 130.dp).verticalScroll(rememberScrollState())) {
                    links.forEach { (label, url) ->
                        TextButton(onClick = { importLink(url, label) },
                            modifier = Modifier.fillMaxWidth()) {
                            Text(label, fontSize = 10.sp, maxLines = 1)
                        }
                    }
                }
            }
            if (note.isNotBlank())
                Text(note, fontSize = 10.sp, color = MaterialTheme.colorScheme.primary)
            Text("页面在 APP 内渲染，可把公开正文或电子书直链存入书架离线阅读。" +
                "分享会话只来自站点自己写回的 Cookie，可一键清除。",
                fontSize = 9.sp, lineHeight = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
        }
    }
}
