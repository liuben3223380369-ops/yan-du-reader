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
import com.yuanbao.reader.source.SourceEngine
import com.yuanbao.reader.store.Store
import com.yuanbao.reader.sync.SyncFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun DiscoverScreen(state: ReaderState, scope: kotlinx.coroutines.CoroutineScope) {
    var keyword by remember { mutableStateOf("") }
    var showImport by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var showProbe by remember { mutableStateOf(false) }
    var showLibrary by remember { mutableStateOf(false) }

    if (showImport) {
        AlertDialog(
            onDismissRequest = { showImport = false },
            confirmButton = {
                TextButton(onClick = { state.importSources(importText); showImport = false }) { Text("导入") }
            },
            dismissButton = { TextButton(onClick = { showImport = false }) { Text("取消") } },
            title = { Text("导入书源 JSON") },
            text = {
                OutlinedTextField(
                    value = importText, onValueChange = { importText = it },
                    modifier = Modifier.heightIn(min = 140.dp).fillMaxWidth(),
                    placeholder = { Text("粘贴书源数组；仅用于公版书、开放获取与自有资源") },
                    maxLines = 8
                )
            }
        )
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = keyword, onValueChange = { keyword = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("搜索书名 / 作者") },
                singleLine = true
            )
            Spacer(Modifier.width(8.dp))
            Button(
                enabled = keyword.isNotBlank() && !searching,
                onClick = {
                    searching = true
                    state.groups = state.sources.filter { it.enabled }.map { SearchGroup(it.id, it.name) }
                    scope.launch {
                        state.engine.search(keyword, state.sources).collect { ev ->
                            state.groups = when (ev) {
                                is SearchEvent.Started -> state.groups
                                is SearchEvent.Result -> state.groups.map {
                                    if (it.sourceId == ev.sourceId) it.copy(books = ev.books, status = "${ev.books.size} 条 · ${ev.costMs}ms", costMs = ev.costMs) else it
                                }
                                is SearchEvent.Failed -> state.groups.map {
                                    if (it.sourceId == ev.sourceId) it.copy(status = "失败：${ev.reason}") else it
                                }
                            }
                        }
                        searching = false
                    }
                }
            ) { Text(if (searching) "搜索中" else "搜索") }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("书源 ${state.sources.size} 个", fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(10.dp))
            TextButton(onClick = { showImport = true }) { Text("导入书源", fontSize = 12.sp) }
            TextButton(onClick = { showProbe = true }) { Text("体检", fontSize = 12.sp) }
            TextButton(onClick = { showLibrary = true }) { Text("公版书库", fontSize = 12.sp) }
        }
        if (showProbe) {
            SourceProbeSheet(state, scope, onDismiss = { showProbe = false })
        }
        if (showLibrary) {
            PublicLibrarySheet(state, scope, onDismiss = { showLibrary = false })
        }
        if (searching) LinearProgressIndicator(Modifier.fillMaxWidth())
        Spacer(Modifier.height(6.dp))

        val allBooks = state.groups.flatMap { g -> g.books.map { g.name to it } }
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (allBooks.isEmpty() && state.groups.isNotEmpty()) {
                item {
                    Text("逐源搜索中，结果会先到先显示…", fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(allBooks, key = { (s, b) -> s + b.sourceUrl + b.name }) { (sourceName, book) ->
                Card(
                    modifier = Modifier.fillMaxWidth().clickable {
                        state.addBook(book)
                        scope.launch { state.engine.toc(book) }
                    },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(book.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text("${book.author.ifBlank { "佚名" }} · 来自 $sourceName", fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (book.intro.isNotBlank()) {
                            Text(book.intro, fontSize = 11.sp, maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            if (state.groups.isEmpty()) {
                item {
                    Column(Modifier.padding(top = 32.dp).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("配置一个书源，开始多源搜索", fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        Text("支持 OPDS 公版书库、自建测试源与自有资源", fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

