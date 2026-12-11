@file:OptIn(ExperimentalMaterial3Api::class)

package com.yuanbao.reader.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuanbao.reader.core.safe
import com.yuanbao.reader.core.safeRun
import com.yuanbao.reader.format.BookImporter
import com.yuanbao.reader.source.OpdsCatalog
import com.yuanbao.reader.source.OpdsFeed
import com.yuanbao.reader.source.ProbeLevel
import com.yuanbao.reader.source.ProbeResult
import com.yuanbao.reader.source.PublicCatalog
import com.yuanbao.reader.source.PublicCatalogs
import com.yuanbao.reader.ui.components.InAppLibraryBrowserSheet
import com.yuanbao.reader.model.Book
import com.yuanbao.reader.source.SourceValidator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 书源体检：在用户设备与网络里真实验证，四级探测（连通→搜索→目录→正文）。
 * 这里只检测使用者自己导入的源。
 */
@Composable
fun SourceProbeSheet(state: ReaderState, scope: CoroutineScope, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var results by remember { mutableStateOf<List<ProbeResult>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    val validator = remember { SourceValidator(state.engine) }

    val reportOut = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        safeRun("ProbeExport") {
            ctx.contentResolver.openOutputStream(uri)?.use {
                it.write(validator.toReport(results).toByteArray(Charsets.UTF_8))
            }
        }
        state.message = "体检报告已导出"
    }

    ModalBottomSheet(onDismissRequest = { if (!busy) onDismiss() }) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp)
        ) {
            Text("书源体检", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(6.dp))
            Spacer(Modifier.height(4.dp))
            Text("在你自己的网络里逐源实测：连通 / 搜索 / 目录 / 正文。以下只列你导入的源。",
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = !busy && state.sources.isNotEmpty(),
                    onClick = {
                        busy = true; done = false; results = emptyList()
                        scope.launch {
                            val r = validator.validateAll(state.sources)
                            results = r
                            val updated = validator.applyHealth(state.sources, r)
                            state.store.saveSources(updated)
                            state.refresh()
                            busy = false; done = true
                            state.message = "体检完成：${r.count { it.level == ProbeLevel.CONTENT }} 个源四级全通"
                        }
                    }
                ) { Text(if (busy) "检测中…" else "开始体检") }

                Button(
                    enabled = !busy && results.isNotEmpty(),
                    onClick = {
                        val dead = validator.disableDead(state.sources, results)
                        state.store.saveSources(dead)
                        state.refresh()
                        val n = results.count { it.level == ProbeLevel.NONE }
                        state.message = "已禁用 $n 个完全失效的源"
                    }
                ) { Text("禁用失效源") }

                TextButton(
                    enabled = !busy && results.isNotEmpty(),
                    onClick = { reportOut.launch("yandu-source-probe.txt") }
                ) { Text("导出报告", fontSize = 11.sp) }
            }

            if (state.sources.isEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text("还没有书源。先在「分类 → 导入书源」粘贴你有权使用的规则，"
                    + "或使用下方「公版书库」浏览合法开放目录。",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            if (busy) {
                Spacer(Modifier.height(14.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("并发探测中，单个源最多等待约 8 秒…", fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            if (done && results.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                val full = results.count { it.level == ProbeLevel.CONTENT }
                val dead = results.count { it.level == ProbeLevel.NONE }
                Text("四级全通 $full · 完全失效 $dead · 平均 "
                    + "${results.map { it.costMs }.average().toLong()}ms",
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }

            Spacer(Modifier.height(8.dp))
            LazyColumn(
                Modifier.fillMaxWidth().heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(results.sortedByDescending { it.health }, key = { it.sourceId }) { r ->
                    ProbeCard(r)
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ProbeCard(r: ProbeResult) {
    val color = when {
        r.level == ProbeLevel.CONTENT -> MaterialTheme.colorScheme.primary
        r.level == ProbeLevel.NONE -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.tertiary
    }
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        )
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(r.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f))
                Text("${r.health} 分", fontSize = 12.sp, color = color)
            }
            Spacer(Modifier.height(4.dp))
            Text("${if (r.ok) "✓" else "✗"} ${r.level.label} · ${r.costMs}ms",
                fontSize = 11.sp, color = color)
            Text(r.detail, fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * 公版书库：只列官方运营、明确公共领域 / 开放获取的 OPDS 目录。
 * 默认全部不启用；每个条目可在用户自己的网络下自检。
 * 书籍与规则由使用者自行导入。
 */
@Composable
fun PublicLibrarySheet(
    state: ReaderState, scope: CoroutineScope,
    onOpenBook: (Book) -> Unit = {},
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val client = remember { OpdsCatalog() }
    var tick by remember { mutableStateOf(0) }
    val enabled = remember(tick) { PublicCatalogs.enabled(state.store) }
    var openFeed by remember { mutableStateOf<Triple<String, String, String>?>(null) }
    var browseWeb by remember { mutableStateOf<PublicCatalog?>(null) }
    var checks by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text("全球公版书库", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(6.dp))
            Spacer(Modifier.height(4.dp))
            Text("全球 ${PublicCatalogs.defaults.size} 个目录（App 内可读 ${PublicCatalogs.opdsCount} · 官方网页 ${PublicCatalogs.webCount}）。"
                + "默认全部关闭、不自动联网。地址可能漂移，请在自己的网络下自检。",
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))

            var addName by remember { mutableStateOf("") }
            var addUrl by remember { mutableStateOf("") }
            var addKind by remember { mutableStateOf("opds") }
            Card(Modifier.fillMaxWidth().padding(bottom = 10.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f))) {
                Column(Modifier.padding(10.dp)) {
                    Text("添加全世界任意图书馆目录", fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold)
                    Text("OPDS / 机构网页都可在 APP 内打开，与内置目录同等待遇。",
                        fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(value = addName, onValueChange = { addName = it },
                        label = { Text("名称", fontSize = 10.sp) }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = addUrl, onValueChange = { addUrl = it },
                        label = { Text("https://… 目录或图书馆地址", fontSize = 10.sp) },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = addKind == "opds",
                                onClick = { addKind = "opds" },
                                modifier = Modifier.size(20.dp))
                            Text("OPDS 目录", fontSize = 10.sp)
                            Spacer(Modifier.width(6.dp))
                            RadioButton(selected = addKind == "web",
                                onClick = { addKind = "web" },
                                modifier = Modifier.size(20.dp))
                            Text("机构网页", fontSize = 10.sp)
                        }
                        Button(onClick = {
                            val u = addUrl.trim()
                            if (!u.startsWith("http://") && !u.startsWith("https://")) {
                                state.message = "请输入完整 http(s) 地址"
                            } else {
                                PublicCatalogs.addCustom(state.store, addName, u, addKind)
                                PublicCatalogs.setEnabled(state.store,
                                    PublicCatalogs.customs(state.store).last().id, true)
                                addName = ""; addUrl = ""; tick++
                                state.message = "已添加目录，可在「我添加的目录」里浏览"
                            }
                        }, enabled = addUrl.isNotBlank()) { Text("添加", fontSize = 10.sp) }
                    }
                }
            }

            PublicCatalogs.byRegion(state.store).forEach { (region, list) ->
                Text(region, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                list.forEach { c ->
                val on = enabled.contains(c.id)
                val url = remember(tick) { PublicCatalogs.urlOf(state.store, c) }
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    )
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(c.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text("${c.language} · ${c.rights}", fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = on, onCheckedChange = {
                                PublicCatalogs.setEnabled(state.store, c.id, it)
                                tick++
                            })
                        }
                        Spacer(Modifier.height(4.dp))
                        Text("${c.language} · ${if (c.kind == "opds") "App 内可读" else "官方网页"}",
                            fontSize = 10.sp, color = MaterialTheme.colorScheme.primary)
                        Text(c.note, fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (c.caveat.isNotBlank())
                            Text("注意：${c.caveat}", fontSize = 10.sp, lineHeight = 14.sp,
                                color = MaterialTheme.colorScheme.error)
                        Text(url, fontSize = 9.sp, maxLines = 1,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
                        checks[c.id]?.let {
                            Spacer(Modifier.height(4.dp))
                            Text("自检：$it", fontSize = 10.sp,
                                color = if (it.startsWith("HTTP 2"))
                                    MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.error)
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton(onClick = {
                                scope.launch {
                                    val (ok, msg) = client.check(url, c.userAgent)
                                    checks = checks + (c.id to msg)
                                    state.message = "${c.name}：$msg"
                                }
                            }) { Text("自检", fontSize = 11.sp) }
                            TextButton(enabled = on, onClick = {
                                if (c.kind == "opds") openFeed = Triple(c.name, url, c.userAgent)
                                else browseWeb = c
                            }) { Text(if (c.kind == "opds") "APP 内浏览目录" else "APP 内打开", fontSize = 11.sp) }
                            if (c.region == "我添加的目录") {
                                TextButton(onClick = {
                                    PublicCatalogs.removeCustom(state.store, c.id); tick++
                                }) { Text("删除", fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.error) }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                }
            }

            Text("说明：上述目录指向公共领域与开放获取文献。应用不打包任何"
                + "第三方小说站的抓取规则，也不缓存任何书籍正文到本地包内。",
                fontSize = 10.sp, lineHeight = 16.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
        }
    }

    val target = openFeed
    if (target != null) {
        OpdsBrowseSheet(
            ctx = ctx, state = state, client = client,
            title = target.first, url = target.second, userAgent = target.third,
            onOpenBook = onOpenBook,
            onDismiss = { openFeed = null }
        )
    }
    browseWeb?.let { c ->
        InAppLibraryBrowserSheet(
            catalog = c.copy(url = PublicCatalogs.urlOf(state.store, c)),
            state = state, scope = scope,
            onOpenBook = onOpenBook,
            onDismiss = { browseWeb = null }
        )
    }
}

@Composable
fun OpdsBrowseSheet(
    ctx: Context,
    state: ReaderState,
    client: OpdsCatalog,
    title: String,
    url: String,
    userAgent: String = "",
    onOpenBook: (Book) -> Unit = {},
    onDismiss: () -> Unit
) {
    var feed by remember { mutableStateOf<OpdsFeed?>(null) }
    var loading by remember { mutableStateOf(true) }
    var busyBook by remember { mutableStateOf("") }
    var navStack by remember { mutableStateOf(listOf(title to url)) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(navStack.last().second) {
        loading = true
        feed = client.fetch(navStack.last().second, navStack.last().second, userAgent)
        loading = false
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (navStack.size > 1) {
                    TextButton(onClick = { navStack = navStack.dropLast(1) }) {
                        Text("‹ 返回", fontSize = 12.sp)
                    }
                }
                Text(navStack.last().first, style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("关闭", fontSize = 12.sp) }
            }
            Spacer(Modifier.height(8.dp))
            if (loading) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("正在读取 OPDS 目录…", fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val f = feed
            if (!loading && f != null && f.detail.isNotBlank()) {
                Text(f.detail, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                Text("该目录在你的网络下不可读。可回到上一层修改地址，或使用其它目录。",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!loading && f != null && f.entries.isEmpty() && f.detail.isBlank()) {
                Text("当前层没有条目（可能只有子目录）。", fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            LazyColumn(
                Modifier.fillMaxWidth().heightIn(max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                f?.entries?.let { list ->
                    items(list, key = { it.title + it.acquisitionUrl + it.navUrl }) { e ->
                        Card(
                            Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            )
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text(e.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                    maxLines = 2)
                                Text(e.author, fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (e.summary.isNotBlank()) {
                                    Text(e.summary, fontSize = 10.sp, maxLines = 2,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    when {
                                        e.acquisitionUrl.isNotBlank() -> {
                                            Button(
                                                enabled = busyBook != e.title,
                                                onClick = {
                                                    busyBook = e.title
                                                    scope.launch {
                                                        val (bytes, msg) = withContext(
                                                            kotlinx.coroutines.Dispatchers.IO
                                                        ) { client.download(e.acquisitionUrl) }
                                                        if (bytes != null) {
                                                            val name = e.title.trim().take(60)
                                                                .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                                                            val r = withContext(
                                                                kotlinx.coroutines.Dispatchers.IO
                                                            ) {
                                                                safe<com.yuanbao.reader.format.ImportResult?>(
                                                                    "OpdsImport", null
                                                                ) {
                                                                    BookImporter(ctx, state.store)
                                                                        .importBytes(bytes, "$name.epub")
                                                                }
                                                            }
                                                            if (r != null) {
                                                                state.message = "《${r.book.name}》已加入书架（$msg）"
                                                                onOpenBook(r.book)
                                                                onDismiss()
                                                            } else state.message = "入库失败：$msg"
                                                        } else state.message = "下载失败：$msg"
                                                        state.refresh()
                                                        busyBook = ""
                                                    }
                                                }
                                            ) { Text(if (busyBook == e.title) "下载中" else "下载入库",
                                                fontSize = 11.sp) }
                                        }
                                        e.navUrl.isNotBlank() -> {
                                            TextButton(onClick = {
                                                navStack = navStack + (e.title to e.navUrl)
                                            }) { Text("进入子目录", fontSize = 11.sp) }
                                        }
                                        else -> Text("无可用链接", fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
                f?.nextUrl?.takeIf { it.isNotBlank() }?.let { next ->
                    item {
                        TextButton(onClick = { navStack = navStack.dropLast(1) +
                                (navStack.last().first + " · 下一页" to next) }) {
                            Text("下一页 ›", fontSize = 12.sp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/**
 * 链接 / 文本 / 文件三合一导入。
 * 用户主动粘贴 URL 或点「一键导入公开订阅」才下载；应用不打包任何书源内容、
 * 不自动导入、不缓存下载内容。
 * 导入结果诊断直接展示在同一对话框里，不静默假装成功。
 */
/** 使用者提供的公开书源订阅地址：只是地址，点击才联网下载，不打包任何规则内容。 */
private const val PUBLIC_SUBSCRIPTION =
    "https://cdn.jsdelivr.net/gh/tickmao/Novel@master/sources/legado/full.json"

@Composable
fun SourceImportDialog(
    state: ReaderState,
    scope: CoroutineScope,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    val filePick = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        val t = safe("SourceFilePick", "") {
            ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
        }
        if (t.isNotBlank()) text = t
    }

    AlertDialog(
        onDismissRequest = { if (!busy) { state.importReport = null; onDismiss() } },
        title = {
            Column {
                Text("导入书源", style = MaterialTheme.typography.titleLarge)
                // v4.4：导入区必须有来源标识，不再是一块无说明的输入框
                Text("当前共 ${state.sources.size} 个源 · 来源：内置订阅快照 / 用户粘贴 / 本地文件 / 网络链接",
                    fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        text = {
            // v4.1：内容区可上下滚动，诊断报告再长也不会被按钮截断
            Column(
                Modifier.fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Spacer(Modifier.height(8.dp))
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                ) {
                    Column(Modifier.padding(10.dp)) {
                        Text("来源标识", fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(3.dp))
                        val last = state.importReport
                        Text(
                            if (last != null)
                                "上次：${last.source}｜格式 ${last.dialect}｜共 ${last.total} 条 / 映射 ${last.mapped} 条"
                            else "尚无手动导入记录 · 内置订阅快照已随包提供，装完即可搜索",
                            fontSize = 10.sp, lineHeight = 15.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("当前书库：${state.sources.size} 个源（启用 ${
                            state.sources.count { it.enabled }
                        } 个）",
                            fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("三种输入：① https 订阅直链 ② legado:// 导入链接 ③ 直接粘贴 JSON / 从文件读取。",
                    fontSize = 11.sp, lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 110.dp, max = 200.dp),
                    label = { Text("书源订阅地址 / legado 链接 / JSON 文本", fontSize = 10.sp) },
                    placeholder = { Text("https://…/full.json 或 legado://import/…?src=… 或 [ {…} ]",
                        fontSize = 11.sp) },
                    maxLines = 8, textStyle = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(8.dp))
                Card(Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f))) {
                    Column(Modifier.padding(10.dp)) {
                        Text("一键导入公开书源订阅", fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold)
                        Text("点击后下载并解析 full.json（含 ruleExplore / searchRule / sourceRule 等全部字段），"
                            + "导入后书源发现页即可分类浏览。地址可编辑，也可换成你自己的订阅。",
                            fontSize = 9.sp, lineHeight = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(onClick = {
                                text = PUBLIC_SUBSCRIPTION
                                busy = true
                                scope.launch {
                                    state.importFrom(PUBLIC_SUBSCRIPTION, "公开订阅 full.json")
                                    busy = false
                                }
                            }, enabled = !busy) { Text("一键导入", fontSize = 10.sp) }
                            OutlinedButton(onClick = { text = PUBLIC_SUBSCRIPTION }) {
                                Text("只填入地址", fontSize = 10.sp)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Card(Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.4f))) {
                    Column(Modifier.padding(10.dp)) {
                        val builtin = state.sources.count { it.id.startsWith("builtin-") }
                        Text("内置订阅快照 · 已就绪 $builtin 个源 / 共 ${state.sources.size} 个",
                            fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Text("随包提供、装完即可搜索；可重载恢复，或一键清空只留你自己导入的源。",
                            fontSize = 9.sp, lineHeight = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = {
                                val n = com.yuanbao.reader.source.DefaultSources.reload(ctx, state.store)
                                state.refresh(); state.message = "已重载内置快照：$n 个源"
                            }) { Text("重载内置", fontSize = 10.sp) }
                            OutlinedButton(onClick = {
                                val n = com.yuanbao.reader.source.DefaultSources.clear(state.store)
                                state.refresh(); state.message = "已清空内置源：$n 个"
                            }) { Text("清空内置", fontSize = 10.sp) }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = {
                        filePick.launch(arrayOf("application/json", "text/plain", "*/*"))
                    }) { Text("从文件读取", fontSize = 11.sp) }
                    TextButton(onClick = { text = ""; state.importReport = null }) {
                        Text("清空", fontSize = 11.sp)
                    }
                }
                if (busy) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("下载 / 解析中，大文件可能需要几秒…", fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val r = state.importReport
                if (r != null) {
                    Spacer(Modifier.height(10.dp))
                    Card(
                        Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = if (r.ok) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.errorContainer
                        )
                    ) {
                        Text(r.summary(), modifier = Modifier.padding(12.dp),
                            fontSize = 11.sp, lineHeight = 17.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = text.isNotBlank() && !busy,
                onClick = {
                    busy = true
                    scope.launch {
                        state.importFrom(text.trim())
                        busy = false
                    }
                }
            ) { Text(if (busy) "处理中…" else "下载并导入", fontSize = 12.sp) }
        },
        dismissButton = {
            TextButton(onClick = { state.importReport = null; onDismiss() }) {
                Text("关闭", fontSize = 12.sp)
            }
        }
    )
}
