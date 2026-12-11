@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.yuanbao.reader.ui.feature.home

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuanbao.reader.catalog.GutendexClient
import com.yuanbao.reader.catalog.PublicDomainBook
import com.yuanbao.reader.catalog.PublicDomainBooks
import com.yuanbao.reader.model.Book
import com.yuanbao.reader.source.OpdsCatalog
import com.yuanbao.reader.source.PublicCatalog
import com.yuanbao.reader.source.PublicCatalogs
import com.yuanbao.reader.ui.OpdsBrowseSheet
import com.yuanbao.reader.ui.components.InAppLibraryBrowserSheet
import com.yuanbao.reader.ui.ComplianceBanner
import com.yuanbao.reader.ui.Expressive
import com.yuanbao.reader.ui.components.PublicBookSheet
import com.yuanbao.reader.ui.pressScale
import com.yuanbao.reader.ui.ReaderState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONArray

/**
 * 分类页（v4.6）：公版目录 / 机构书库 / 书源发现 三态。
 *
 * 「内置全世界公开图书」的合法实现：离线索引是**编译期公版书目元数据**（不含正文、
 * 不含第三方抓取规则），在线扩充走 Gutendex 官方 copyright=false 接口，
 * 只在用户点击后联网；机构书库只列官方入口。书源发现用各书源自带的 explore 规则，
 * 由使用者自己导入的源决定内容，应用不预置任何站点。
 */
private enum class CatTab { Books, Institutions, SourceExplore }

@Composable
fun CategoryScreen(
    state: ReaderState,
    scope: CoroutineScope,
    onOpenBook: (Book) -> Unit
) {
    val ctx = LocalContext.current
    var tab by remember { mutableStateOf(CatTab.Books) }
    var detail by remember { mutableStateOf<PublicDomainBook?>(null) }
    var browseLib by remember { mutableStateOf<PublicCatalog?>(null) }
    var browseWeb by remember { mutableStateOf<PublicCatalog?>(null) }
    var libFilter by remember { mutableStateOf("全部") }
    var customTick by remember { mutableStateOf(0) }
    var newName by remember { mutableStateOf("") }
    var newUrl by remember { mutableStateOf("") }
    val opdsClient = remember { OpdsCatalog() }
    var lang by remember { mutableStateOf<String?>(null) }
    var genre by remember { mutableStateOf<String?>(null) }
    var era by remember { mutableStateOf<String?>(null) }
    var q by remember { mutableStateOf("") }
    var online by remember { mutableStateOf<List<PublicDomainBook>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var onlineNote by remember { mutableStateOf("") }

    val offline = remember(lang, genre, era, q) {
        PublicDomainBooks.filter(lang, genre, era, q)
    }
    val merged = remember(offline, online) {
        (offline + online.filter { b ->
            (lang == null || b.lang == lang) && (genre == null || b.genre == genre) &&
                (q.isBlank() || b.title.contains(q, true) || b.author.contains(q, true))
        }).distinctBy { it.title + it.author }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = tab == CatTab.Books, onClick = { tab = CatTab.Books },
                label = { Text("公版目录", fontSize = 11.sp) },
                shape = RoundedCornerShape(Expressive.Shape.pill.dp))
            FilterChip(selected = tab == CatTab.Institutions, onClick = { tab = CatTab.Institutions },
                label = { Text("机构书库", fontSize = 11.sp) },
                shape = RoundedCornerShape(Expressive.Shape.pill.dp))
            FilterChip(selected = tab == CatTab.SourceExplore, onClick = { tab = CatTab.SourceExplore },
                label = { Text("书源发现", fontSize = 11.sp) },
                shape = RoundedCornerShape(Expressive.Shape.pill.dp))
        }
        Spacer(Modifier.height(8.dp))

        when (tab) {
            CatTab.Books -> {
                OutlinedTextField(
                    value = q, onValueChange = { q = it },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("搜书名 / 作者 / 体裁", fontSize = 12.sp) },
                    shape = RoundedCornerShape(Expressive.Shape.medium.dp)
                )
                Spacer(Modifier.height(8.dp))
                ChipLine("语种", listOf<String?>(null) + PublicDomainBooks.languages, lang) { lang = it }
                ChipLine("体裁", listOf<String?>(null) + PublicDomainBooks.genres, genre) { genre = it }
                ChipLine("时代", listOf<String?>(null) + PublicDomainBooks.eras, era) { era = it }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("离线 ${offline.size} 条 · 在线扩充 ${online.size} 条 · 共 ${merged.size} 条",
                        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f))
                    TextButton(enabled = !loading, onClick = {
                        loading = true
                        scope.launch {
                            val r = GutendexClient.popular(
                                langs = listOf("en", "zh", "fr", "de", "es", "it"),
                                topic = genre?.takeIf { it.equals("Fiction", true) } ?: ""
                            )
                            online = r
                            onlineNote = if (r.isEmpty()) "未取到结果（可能网络不可达），离线索引仍可用"
                                else "已从官方元数据接口取回 ${r.size} 条公版书目"
                            loading = false
                        }
                    }) { Text(if (loading) "扩充中…" else "在线扩充 ›", fontSize = 11.sp) }
                }
                if (onlineNote.isNotBlank())
                    Text(onlineNote, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (merged.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("没有匹配的公版书目", fontSize = 13.sp)
                            Text("清掉筛选条件，或点「在线扩充」从官方目录取回更多。\n" +
                                "本页只含书目元数据，不含正文与第三方书源规则。",
                                fontSize = 11.sp, lineHeight = 16.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    androidx.compose.foundation.lazy.LazyColumn(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(vertical = 8.dp)
                    ) {
                        val groups = merged.groupBy { it.genre }.toSortedMap()
                        groups.forEach { (g, list) ->
                            item(key = "h-$g") {
                                Text("$g · ${list.size}", fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 6.dp))
                            }
                            items(list, key = { it.id }) { b ->
                                BookRow(b) { detail = b }
                            }
                        }
                        item {
                            ComplianceBanner(compact = true)
                            Spacer(Modifier.height(6.dp))
                            Text("公版状态按来源机构口径标注，各法域规则不同；" +
                                "现代整理本、译本、影印本可能另有权利。仅用于你有权使用的内容。",
                                fontSize = 10.sp, lineHeight = 14.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            CatTab.Institutions -> {
                // v4.7：不再只是「打开网页」。OPDS 目录直接在 App 内浏览 → 搜索 →
                // 下载公版 EPUB/TXT/PDF 入库；无公开 OPDS 的机构才退到系统浏览器。
                @Suppress("UNUSED_VARIABLE") val tickNow = customTick
                val shown = PublicCatalogs.byRegion(state.store).map { (r, list) ->
                    r to list.filter { c ->
                        libFilter == "全部" ||
                            (libFilter == "OPDS 目录" && c.kind == "opds") ||
                            (libFilter == "机构网页" && c.kind == "web") ||
                            (libFilter == "我添加的" && c.region == "我添加的目录")
                    }
                }.filter { (_, list) -> list.isNotEmpty() }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("全部", "OPDS 目录", "机构网页", "我添加的").forEach { f ->
                        FilterChip(selected = libFilter == f, onClick = { libFilter = f },
                            label = { Text(f, fontSize = 10.sp) },
                            shape = RoundedCornerShape(Expressive.Shape.pill.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Card(Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f))) {
                    Column(Modifier.padding(10.dp)) {
                        Text("添加全世界任意图书馆", fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold)
                        Text("OPDS 或机构网页都可在 APP 内打开并存入书架。",
                            fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(value = newName, onValueChange = { newName = it },
                                placeholder = { Text("名称", fontSize = 10.sp) },
                                singleLine = true, modifier = Modifier.weight(0.7f))
                            OutlinedTextField(value = newUrl, onValueChange = { newUrl = it },
                                placeholder = { Text("https://…", fontSize = 10.sp) },
                                singleLine = true, modifier = Modifier.weight(1.3f))
                        }
                        Button(onClick = {
                            val u = newUrl.trim()
                            if (u.startsWith("http://") || u.startsWith("https://")) {
                                PublicCatalogs.addCustom(state.store, newName, u,
                                    if (u.contains("opds", true)) "opds" else "web")
                                newName = ""; newUrl = ""; customTick++
                                state.message = "已添加，可在「我添加的」里打开"
                            } else state.message = "请输入完整 http(s) 地址"
                        }, enabled = newUrl.isNotBlank()) { Text("添加并启用", fontSize = 10.sp) }
                    }
                }
                androidx.compose.foundation.lazy.LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 8.dp)) {
                    item {
                        Text("全球公开书库 · ${PublicCatalogs.all(state.store).size} 家 · 全部在 APP 内打开",
                            fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text("OPDS 目录直接浏览下载入库；机构网页用 APP 内浏览器打开，"
                            + "可把公开正文或 EPUB/PDF 直链存成书并直接进阅读器。",
                            fontSize = 10.sp, lineHeight = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    shown.forEach { (region, list) ->
                        item(key = "r-$region") {
                            Text("$region · ${list.size}", fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 6.dp))
                        }
                        items(list, key = { it.id }) { c ->
                            val src = remember(c.id) { MutableInteractionSource() }
                            Card(
                                Modifier.fillMaxWidth().pressScale(src)
                                    .clickable(interactionSource = src, indication = null) {
                                        PublicCatalogs.setEnabled(state.store, c.id, true)
                                        if (c.kind == "opds") browseLib = c else browseWeb = c
                                    },
                                shape = RoundedCornerShape(Expressive.Shape.large.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                            ) {
                                Column(Modifier.padding(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(c.name, fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f))
                                        Surface(
                                            color = if (c.kind == "opds")
                                                MaterialTheme.colorScheme.primaryContainer
                                            else MaterialTheme.colorScheme.tertiaryContainer,
                                            shape = RoundedCornerShape(Expressive.Shape.small.dp)
                                        ) {
                                            Text(if (c.kind == "opds") "OPDS 目录" else "机构网页",
                                                fontSize = 9.sp,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                        }
                                    }
                                    Text("${c.language} · ${c.rights}", fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(c.note, fontSize = 10.sp, lineHeight = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (c.caveat.isNotBlank())
                                        Text("注意：${c.caveat}", fontSize = 9.sp,
                                            lineHeight = 13.sp, color = MaterialTheme.colorScheme.error)
                                    Text(c.url, fontSize = 9.sp, maxLines = 1,
                                        color = MaterialTheme.colorScheme.primary)
                                    if (c.region == "我添加的目录") {
                                        TextButton(onClick = {
                                            PublicCatalogs.removeCustom(state.store, c.id)
                                            customTick++
                                        }) { Text("删除此目录", fontSize = 9.sp,
                                            color = MaterialTheme.colorScheme.error) }
                                    }
                                }
                            }
                        }
                    }
                    item {
                        ComplianceBanner(compact = true)
                        Spacer(Modifier.height(6.dp))
                        Text("只链接公共领域 / 机构声明开放获取的目录；不收录版权状态不清的书源"
                            + "（Flibusta、lib.rus.ec、The Anarchist Library 等）。"
                            + "HathiTrust 全文需机构 OAuth、DOAB 只做发现服务不托管全文、"
                            + "Trove 商业书需借书证——均已在卡片上标注，不宣称免费读全书。",
                            fontSize = 10.sp, lineHeight = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            CatTab.SourceExplore -> SourceExplorePane(state, scope, onOpenBook)
        }
    }

    detail?.let { b -> PublicBookSheet(b, state, scope, onOpenBook = onOpenBook,
            onDismiss = { detail = null }) }
    browseLib?.let { c ->
        OpdsBrowseSheet(
            ctx = ctx, state = state, client = opdsClient,
            title = c.name, url = PublicCatalogs.urlOf(state.store, c),
            userAgent = c.userAgent, onOpenBook = onOpenBook,
            onDismiss = { browseLib = null }
        )
    }
    browseWeb?.let { c ->
        InAppLibraryBrowserSheet(
            catalog = c.copy(url = PublicCatalogs.urlOf(state.store, c)),
            state = state, scope = scope, onOpenBook = onOpenBook,
            onDismiss = { browseWeb = null }
        )
    }
}

@Composable
private fun ChipLine(
    label: String, values: List<String?>, current: String?, onPick: (String?) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(32.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            values.forEach { v ->
                FilterChip(
                    selected = current == v,
                    onClick = { onPick(v) },
                    label = { Text(v ?: "全部", fontSize = 10.sp) },
                    shape = RoundedCornerShape(Expressive.Shape.pill.dp)
                )
            }
        }
    }
}

@Composable
private fun BookRow(b: PublicDomainBook, onClick: () -> Unit) {
    val src = remember(b.id) { MutableInteractionSource() }
    Card(
        Modifier.fillMaxWidth().pressScale(src)
            .clickable(interactionSource = src, indication = null, onClick = onClick),
        shape = RoundedCornerShape(Expressive.Shape.medium.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(b.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                Text("${b.author} · ${b.lang} · ${b.era}", fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(b.source, fontSize = 9.sp, maxLines = 1,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (b.isDownloadable) {
                Surface(color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(Expressive.Shape.small.dp)) {
                    Text("可导入", fontSize = 9.sp,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                        color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
        }
    }
}

/** 书源发现：只列使用者自己导入的源与其 explore 分组，不预置任何站点。 */
@Composable
private fun SourceExplorePane(
    state: ReaderState, scope: CoroutineScope, onOpenBook: (Book) -> Unit
) {
    val sources = state.sources.filter { it.enabled && it.exploreUrl.isNotBlank() }
    var picked by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<Book>>(emptyList()) }
    var note by remember { mutableStateOf("") }
    if (sources.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(vertical = 20.dp)) {
            ComplianceBanner(compact = true)
            Spacer(Modifier.height(10.dp))
            Text("还没有带发现页的书源", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text("应用不预置任何书源。到「搜索 → 书源工具 → 导入」添加你有权使用的书源；" +
                "导入后若该源带 ruleExplore / exploreUrl，这里会列出它的分类入口。",
                fontSize = 11.sp, lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    androidx.compose.foundation.lazy.LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(vertical = 8.dp)) {
        item {
            ComplianceBanner(compact = true)
            Spacer(Modifier.height(6.dp))
            Text("${sources.size} 个书源带发现页 · 内容由你导入的源决定",
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(sources, key = { it.id }) { s ->
            Card(Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(Expressive.Shape.medium.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))) {
                Column(Modifier.padding(12.dp)) {
                    Text(s.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    val tabs = parseExploreTabs(s.exploreUrl)
                    if (tabs.isEmpty()) {
                        TextButton(onClick = {
                            runExplore(state, scope, s.id, s.exploreUrl) { r, m ->
                                results = r; note = m; picked = s.id
                            }
                        }) { Text("浏览全部 ›", fontSize = 11.sp) }
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            tabs.take(20).forEach { (title, url) ->
                                AssistChip(onClick = {
                                    runExplore(state, scope, s.id, url) { r, m ->
                                        results = r; note = m; picked = s.id
                                    }
                                }, label = { Text(title, fontSize = 10.sp) })
                            }
                        }
                    }
                }
            }
        }
        if (note.isNotBlank()) item {
            Text(note, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
        }
        items(results, key = { it.id }) { b ->
            val src = remember(b.id) { MutableInteractionSource() }
            Card(Modifier.fillMaxWidth().pressScale(src)
                .clickable(interactionSource = src, indication = null) {
                    state.addBook(b); onOpenBook(b)
                },
                shape = RoundedCornerShape(Expressive.Shape.medium.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text(b.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text("${b.author.ifBlank { "佚名" }} · 来自书源发现",
                        fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

private fun parseExploreTabs(raw: String): List<Pair<String, String>> {
    val t = raw.trim()
    if (!t.startsWith("[")) return emptyList()
    return try {
        val a = JSONArray(t)
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val title = o.optString("title").ifBlank { o.optString("name") }
            val url = o.optString("url")
            if (title.isBlank() || url.isBlank()) null else title to url
        }
    } catch (e: Throwable) { emptyList() }
}

private fun runExplore(
    state: ReaderState, scope: CoroutineScope, sourceId: String, url: String,
    onDone: (List<Book>, String) -> Unit
) {
    scope.launch {
        val r = state.engine.explore(sourceId, url, 1)
        onDone(r, if (r.isEmpty()) "本页未解析到书目（站点可能改版或规则不匹配）"
            else "本页解析出 ${r.size} 本")
    }
}


