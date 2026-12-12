@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalAnimationApi::class)

package com.yuanbao.reader.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuanbao.reader.R
import com.yuanbao.reader.content.ContentPipeline
import com.yuanbao.reader.model.*
import com.yuanbao.reader.source.SearchEvent
import com.yuanbao.reader.source.SearchConfig
import com.yuanbao.reader.source.DiagRow
import com.yuanbao.reader.source.SourceEngine
import com.yuanbao.reader.store.Store
import com.yuanbao.reader.sync.SyncFactory
import com.yuanbao.reader.ui.components.CoverImage
import com.yuanbao.reader.ui.components.SearchSkeletonCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun DiscoverScreen(
    state: ReaderState,
    scope: kotlinx.coroutines.CoroutineScope,
    onOpenBook: (com.yuanbao.reader.model.Book) -> Unit = {}
) {
    var keyword by remember { mutableStateOf("") }
    var showImport by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var showProbe by remember { mutableStateOf(false) }
    var showLibrary by remember { mutableStateOf(false) }
    var showSources by remember { mutableStateOf(false) }
    var showDiag by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var confirmClean by remember { mutableStateOf(false) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var config by remember { mutableStateOf(SearchConfig()) }
    var nextOffset by remember { mutableStateOf(0) }
    var hasMore by remember { mutableStateOf(false) }
    var remaining by remember { mutableStateOf(0) }
    val diagRows = remember { mutableStateListOf<DiagRow>() }
    val deadCount = state.deadSourceIds().size

    /** 一批搜索。append=true 时保留已有卡片，用于「继续下一批」。 */
    fun runSearch(offset: Int, append: Boolean) {
        if (searching) return
        searching = true
        if (!append) {
            state.hits.clear(); state.hitKeys.clear(); state.sourceStatus.clear()
            diagRows.clear(); nextOffset = 0; hasMore = false; remaining = 0
            state.searchDone = 0; state.searchHits = 0; state.searchNote = ""
        }
        state.searchTotal = config.windowSize
        searchJob = scope.launch {
            // 宽松整批兜底：单源已有 withTimeout，这里只防极端挂死；不再有固定 45s 砍批
            val cap = config.sourceTimeoutMs * 2 + 30_000L
            val finished = withTimeoutOrNull(cap) {
                state.engine.search(keyword, state.sources, config.copy(offset = offset))
                    .collect { ev ->
                        when (ev) {
                            is SearchEvent.Result -> {
                                ev.books.forEach { b ->
                                    val k = ev.sourceId + "|" + b.sourceUrl + "|" + b.name
                                    if (!state.hitKeys.contains(k)) {
                                        state.hitKeys.add(k)
                                        state.hits.add(SearchHit(k, ev.name, b, ev.costMs))
                                    }
                                }
                                state.sourceStatus[ev.sourceId] = "${ev.books.size} 条 · ${ev.costMs}ms"
                            }
                            is SearchEvent.Failed ->
                                state.sourceStatus[ev.sourceId] = "失败：${ev.reason}"
                            is SearchEvent.Progress -> {
                                state.searchDone = ev.done
                                state.searchTotal = ev.total
                                state.searchHits = ev.hits
                                remaining = ev.remaining
                            }
                            is SearchEvent.Diag -> diagRows.add(
                                DiagRow(ev.sourceId, ev.name, ev.state, ev.detail, ev.count, ev.costMs)
                            )
                            is SearchEvent.Done -> {
                                state.searchNote = ev.reason
                                hasMore = ev.hasMore
                                nextOffset = ev.nextOffset
                                remaining = ev.remaining
                            }
                        }
                    }
                true
            }
            if (finished == null) state.searchNote = "本批超时，已停止；可调大单源超时或减小每批源数"
            searching = false
        }
    }

    if (showImport) {
        SourceImportDialog(state, scope, onDismiss = { showImport = false })
    }
    if (showDiag) {
        SearchDiagSheet(diagRows, onDismiss = { showDiag = false })
    }
    if (showSettings) {
        SearchSettingsSheet(config, onChange = { config = it }, onDismiss = { showSettings = false })
    }
    var showTools by remember { mutableStateOf(false) }
    if (confirmClean) {
        AlertDialog(
            onDismissRequest = { confirmClean = false },
            title = { Text("一键删除失效书源") },
            text = {
                Text("将永久删除 $deadCount 个健康度为 0 的书源。" +
                    "若还没跑过体检，请先用「书源体检」写回健康度。\n" +
                    "书架里的书与阅读进度不受影响。")
            },
            confirmButton = {
                TextButton(onClick = { state.deleteDeadSources(); confirmClean = false }) {
                    Text("确认删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmClean = false }) { Text("取消") } }
        )
    }
    DisposableEffect(Unit) {
        onDispose { searchJob?.cancel() }
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = keyword, onValueChange = { keyword = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("搜索书名 / 作者") },
                singleLine = true
            )
            Spacer(Modifier.width(8.dp))
            Button(
                enabled = keyword.isNotBlank() || searching,
                onClick = {
                    if (searching) {
                        searchJob?.cancel()
                        searching = false
                        state.searchNote = "已停止"
                    } else runSearch(0, false)
                }
            ) { Text(if (searching) "停止" else "搜索") }
        }
        Spacer(Modifier.height(8.dp))
        // v4.6：8 个工具不再硬挤两行，统一收进「书源工具」分级卡片 sheet。
        // 书源搜索页主体只剩搜索框 + 进度 + 结果流。
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { showTools = true }) {
                Text("书源工具 · ${state.sources.size} 个源 ›", fontSize = 12.sp)
            }
            if (hasMore && !searching) {
                TextButton(onClick = { runSearch(nextOffset, true) }) {
                    Text("继续下一批 ($remaining)", fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        if (showTools) {
            ModalBottomSheet(onDismissRequest = { showTools = false }) {
                Column(
                    Modifier.fillMaxWidth().navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Spacer(Modifier.height(10.dp))
                    Text("书源工具", style = MaterialTheme.typography.titleLarge)
                    Text("以下操作只作用于你导入的源。",
                        fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    ToolGroup("书源管理") {
                        ToolRow("书源列表 / 开关 / 删除", "${state.sources.size} 个") {
                            showTools = false; showSources = true
                        }
                        ToolRow("一键删除失效源", "$deadCount 个健康度为 0") {
                            showTools = false
                            if (deadCount > 0) confirmClean = true
                            else state.message = "没有失效源，可先跑一次「书源体检」"
                        }
                    }
                    ToolGroup("导入与诊断") {
                        ToolRow("从链接 / JSON / 文件导入", "https · legado:// · 本地") {
                            showTools = false; showImport = true
                        }
                        ToolRow("搜索诊断", "本次搜索逐源记录") {
                            showTools = false; showDiag = true
                        }
                        ToolRow("书源体检", "连通 → 目录 → 正文四级探测") {
                            showTools = false; showProbe = true
                        }
                        ToolRow("搜索设置", "并发 / 超时 / 渲染 / 精确") {
                            showTools = false; showSettings = true
                        }
                    }
                    ToolGroup("公开资源") {
                        ToolRow("公版书库", "官方 OPDS 目录 · 默认关闭") {
                            showTools = false; showLibrary = true
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = { showTools = false }, Modifier.fillMaxWidth()) {
                        Text("关闭")
                    }
                }
            }
        }
        if (showProbe) {
            SourceProbeSheet(state, scope, onDismiss = { showProbe = false })
        }
        if (showLibrary) {
            PublicLibrarySheet(state, scope, onOpenBook = onOpenBook,
                onDismiss = { showLibrary = false })
        }
        if (showSources) {
            SourceListSheet(
                state = state,
                onProbe = { showSources = false; showProbe = true },
                onDismiss = { showSources = false }
            )
        }
        // v5.2：订阅 loginUrl / loginUi / loginCheckJs 驱动的书源会话入口
        state.loginSourceId?.let { id ->
            val s = state.sources.firstOrNull { it.id == id }
            val jar = state.cookieJar
            if (s != null && jar != null) {
                SourceLoginSheet(
                    source = s, jar = jar,
                    onDismiss = { state.loginSourceId = null },
                    onMessage = { state.message = it }
                )
            }
        }
        if (searching || state.searchNote.isNotBlank()) {
            val p = if (state.searchTotal > 0)
                state.searchDone.toFloat() / state.searchTotal else 0f
            LinearProgressIndicator(progress = p, modifier = Modifier.fillMaxWidth())
            Text(
                if (searching)
                    "本批 ${state.searchDone}/${state.searchTotal} · 命中 ${state.searchHits} 本 · 还剩 $remaining 个源 · 结果先到先显示"
                else state.searchNote + " · 本批 ${state.searchDone}/${state.searchTotal} · 命中 ${state.searchHits} 本",
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (diagRows.isNotEmpty() && state.hits.isEmpty() && !searching) {
                val byState = diagRows.groupBy { it.state }.mapValues { it.value.size }
                Text(
                    "逐源：规则未命中 ${byState["RULE"] ?: 0} · 规则错误 ${byState["RULE_ERR"] ?: 0} · " +
                        "请求失败 ${byState["HTTP"] ?: 0} · 超时 ${byState["TIMEOUT"] ?: 0} · " +
                        "URL 失败 ${byState["URL"] ?: 0} · 筛选后为空 ${byState["EMPTY"] ?: 0}，" +
                        "点「搜索诊断」看每一条",
                    fontSize = 10.sp, lineHeight = 15.sp,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Spacer(Modifier.height(6.dp))
        }

        // v4.2：列表直接绑定追加式 hits，不再每次事件全量 map + flatMap（之前是 O(源数²)）
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.hits.isEmpty()) {
                item {
                    Column(Modifier.padding(vertical = 12.dp)) {
                        Text(
                            if (searching)
                                "正在搜索 ${state.searchDone}/${state.searchTotal} 个源，出结果就先显示…"
                            else if (state.sources.isEmpty())
                                "还没有书源，点「导入」添加，或去「公版书库」开一个目录"
                            else "本轮没有命中结果",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        if (state.sources.isNotEmpty()) {
                            Text(
                                "「搜索诊断」= 本次搜索逐源记录；「书源体检」= 单独跑连通/目录/正文四级检测。" +
                                    "点「书源 N 个 ›」可禁用不用的源或删除失效源；" +
                                    "需要账号的源在「我的 → 自有凭证」里手动录入。",
                                fontSize = 11.sp, lineHeight = 17.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            if (searching && state.hits.isEmpty()) {
                items(3, key = { "skeleton-$it" }) { SearchSkeletonCard() }
            }
            items(state.hits, key = { it.key }) { hit ->
                Card(
                    modifier = Modifier.fillMaxWidth().clickable {
                        state.addBook(hit.book)
                        scope.launch { state.engine.toc(hit.book) }
                    },
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                ) {
                    Row(Modifier.padding(10.dp)) {
                        CoverImage(hit.book.cover, hit.book.name)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(hit.book.name, fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f))
                                Spacer(Modifier.width(6.dp))
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(4.dp)
                                ) {
                                    Text(hit.sourceName.take(6), fontSize = 9.sp,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                        color = MaterialTheme.colorScheme.onPrimaryContainer)
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text("${hit.book.author.ifBlank { "佚名" }} · ${hit.costMs}ms" +
                                if (hit.book.group.isNotBlank()) " · ${hit.book.group}" else "",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (hit.book.intro.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(hit.book.intro.trim(), fontSize = 11.sp,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    lineHeight = 15.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}



@Composable
private fun ToolGroup(title: String, body: @Composable ColumnScope.() -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(bottom = 10.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
    ) {
        Column(Modifier.padding(10.dp)) {
            Text(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(4.dp))
            body()
        }
    }
}

@Composable
private fun ToolRow(title: String, sub: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 12.sp)
            Text(sub, fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("›", fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
