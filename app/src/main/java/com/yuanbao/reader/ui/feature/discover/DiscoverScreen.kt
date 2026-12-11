@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalAnimationApi::class)

package com.yuanbao.reader.ui

import com.yuanbao.reader.ui.state.SearchHit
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
import com.yuanbao.reader.source.SourceEngine
import com.yuanbao.reader.store.Store
import com.yuanbao.reader.sync.SyncFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun DiscoverScreen(state: ReaderState, scope: kotlinx.coroutines.CoroutineScope) {
    var keyword by remember { mutableStateOf("") }
    var showImport by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var showProbe by remember { mutableStateOf(false) }
    var showLibrary by remember { mutableStateOf(false) }
    var showSources by remember { mutableStateOf(false) }
    var confirmClean by remember { mutableStateOf(false) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    val deadCount = state.deadSourceIds().size

    if (showImport) {
        SourceImportDialog(state, scope, onDismiss = { showImport = false })
    }
    if (confirmClean) {
        AlertDialog(
            onDismissRequest = { confirmClean = false },
            title = { Text("一键删除失效书源") },
            text = {
                Text("将永久删除 $deadCount 个健康度为 0 的书源。" +
                    "若还没跑过体检，请先用「体检」写回健康度。\n" +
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
        ComplianceBanner(compact = true)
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
                        return@Button
                    }
                    val active = state.sources.filter { it.enabled && it.searchUrl.isNotBlank() }
                    searching = true
                    // 纯追加：不预铺任何占位，第一张卡片在第一个源返回时才出现
                    state.hits.clear()
                    state.hitKeys.clear()
                    state.sourceStatus.clear()
                    state.searchDone = 0
                    state.searchTotal = active.size
                    state.searchHits = 0
                    state.searchNote = ""
                    searchJob = scope.launch {
                        // 45s 总看门狗：不管挂住多少个源，都不会让界面无限空转
                        val finished = withTimeoutOrNull(45_000L) {
                            state.engine.search(keyword, state.sources).collect { ev ->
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
                                    }
                                    is SearchEvent.Done -> state.searchNote = ev.reason
                                }
                            }
                            true
                        }
                        if (finished == null) state.searchNote = "已到 45 秒上限，自动停止"
                        searching = false
                    }
                }
            ) { Text(if (searching) "停止" else "搜索") }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { showSources = true }) {
                Text("书源 ${state.sources.size} 个 ›", fontSize = 12.sp)
            }
            TextButton(onClick = { showImport = true }) { Text("导入", fontSize = 12.sp) }
            TextButton(onClick = { showProbe = true }) { Text("体检", fontSize = 12.sp) }
            TextButton(onClick = { if (deadCount > 0) confirmClean = true
                else state.message = "没有失效源，可先跑一次体检" }) {
                Text("清理失效${
                    if (deadCount > 0) "($deadCount)" else ""
                }", fontSize = 12.sp,
                    color = if (deadCount > 0) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { showLibrary = true }) { Text("公版书库", fontSize = 12.sp) }
        }
        if (showProbe) {
            SourceProbeSheet(state, scope, onDismiss = { showProbe = false })
        }
        if (showLibrary) {
            PublicLibrarySheet(state, scope, onDismiss = { showLibrary = false })
        }
        if (showSources) {
            SourceListSheet(
                state = state,
                onProbe = { showSources = false; showProbe = true },
                onDismiss = { showSources = false }
            )
        }
        if (searching || state.searchNote.isNotBlank()) {
            val p = if (state.searchTotal > 0)
                state.searchDone.toFloat() / state.searchTotal else 0f
            LinearProgressIndicator(
                progress = p,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                if (searching)
                    "已完成 ${state.searchDone}/${state.searchTotal} 个源 · 命中 ${state.searchHits} 本 · 结果先到先显示"
                else state.searchNote + " · 已完成 ${state.searchDone}/${state.searchTotal} · 命中 ${state.searchHits} 本",
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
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
                                "很多源需要登录态或已改版。点「书源 N 个 ›」进列表，" +
                                    "禁用不用的源或删除失效源，再搜会快很多；" +
                                    "需要账号的源可在「我的 → 自有凭证」里手动录入。",
                                fontSize = 11.sp, lineHeight = 17.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            items(state.hits, key = { it.key }) { hit ->
                Card(
                    modifier = Modifier.fillMaxWidth().clickable {
                        state.addBook(hit.book)
                        scope.launch { state.engine.toc(hit.book) }
                    },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(hit.book.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text("${hit.book.author.ifBlank { "佚名" }} · 来自 ${hit.sourceName} · ${hit.costMs}ms",
                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (hit.book.intro.isNotBlank()) {
                            Text(hit.book.intro, fontSize = 11.sp, maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

