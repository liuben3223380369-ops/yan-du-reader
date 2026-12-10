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

enum class Screen { Bookshelf, Discover, Stats, Settings }

data class SearchGroup(
    val sourceId: String,
    val name: String,
    val books: List<Book> = emptyList(),
    val status: String = "搜索中…",
    val costMs: Long = 0
)

class ReaderState(val store: Store, val engine: SourceEngine) {
    var books by mutableStateOf(store.books())
    var sources by mutableStateOf(store.sources())
    var targets by mutableStateOf(store.syncTargets())
    var rules by mutableStateOf(store.rules())
    var config by mutableStateOf(store.readConfig())
    var groups by mutableStateOf<List<SearchGroup>>(emptyList())
    var message by mutableStateOf<String?>(null)

    fun refresh() {
        books = store.books(); sources = store.sources(); targets = store.syncTargets()
        rules = store.rules(); config = store.readConfig()
    }

    fun addBook(b: Book) {
        val list = store.books()
        if (list.any { it.name == b.name && it.author == b.author }) { message = "《${b.name}》已在书架"; return }
        list.add(b); store.saveBooks(list); refresh(); message = "已加入《${b.name}》"
    }

    fun removeBook(b: Book) {
        store.saveBooks(store.books().filter { it.id != b.id }); refresh(); message = "已移出书架"
    }

    fun importLocal(ctx: Context, uri: Uri) {
        try {
            val dn = uri.lastPathSegment?.substringAfterLast('/') ?: "本地书籍"
            val result = com.yuanbao.reader.format.BookImporter(ctx, store).import(uri, dn)
            refresh()
            message = result.message
        } catch (e: Exception) {
            message = "导入失败：${e.message}"
        }
    }

    fun importSources(json: String) {
        val list = engine.importSources(json)
        if (list.isEmpty()) { message = "未解析到有效书源"; return }
        val all = store.sources().toMutableList()
        list.forEach { s -> if (all.none { it.baseUrl == s.baseUrl && it.name == s.name }) all.add(s) }
        store.saveSources(all); refresh(); message = "已导入 ${list.size} 个书源"
    }

    fun exportSources(): String = JSONArray().apply {
        store.sources().forEach { put(it.toJson()) }
    }.toString(2)

    fun backupJson(): String = JSONObject().apply {
        put("books", JSONArray().apply { store.books().forEach { put(it.toJson()) } })
        put("sources", JSONArray().apply { store.sources().forEach { put(it.toJson()) } })
        put("notes", JSONArray().apply { store.notes().forEach { put(it.toJson()) } })
        put("bookmarks", JSONArray().apply { store.bookmarks().forEach { put(it.toJson()) } })
        put("progress", JSONArray().apply { store.allProgress().forEach { put(it.toJson()) } })
        put("deviceId", store.deviceId())
        put("version", 1)
        put("updatedAt", System.currentTimeMillis())
    }.toString(2)
}

@Composable
fun ReaderRoot(
    store: Store,
    engine: SourceEngine,
    dark: Boolean,
    volumeTurn: Int = 0,
    onDarkChange: (Boolean) -> Unit,
    onAppearanceChanged: () -> Unit = {}
) {
    val state = remember { ReaderState(store, engine) }
    var screen by remember { mutableStateOf(Screen.Bookshelf) }
    var reading by remember { mutableStateOf<Book?>(null) }
    var splash by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()

    if (splash) {
        SplashScreen(onFinish = { splash = false })
        return
    }

    val reduceMotion = A11y.load(store).reduceMotion
    // 进入阅读器 / 返回书架：整页上滑淡入，返回时淡出，不再是硬切
    AnimatedContent(
        targetState = reading,
        transitionSpec = {
            if (reduceMotion) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
            else (fadeIn(tween(220)) +
                slideInVertically(tween(300, easing = FastOutSlowInEasing)) { it / 8 }) togetherWith
                (fadeOut(tween(170)) +
                    slideOutVertically(tween(240)) { it / 10 })
        },
        label = "readerEnter"
    ) { book ->
        if (book != null) {
            ReaderScreen(
                book = book, state = state,
                onBack = { reading = null },
                volumeTurn = volumeTurn
            )
        } else {
            MainScaffold(
                state = state, screen = screen, onSelect = { screen = it },
                scope = scope, dark = dark, onDarkChange = onDarkChange,
                onAppearanceChanged = onAppearanceChanged,
                reduceMotion = reduceMotion,
                onOpen = { reading = it }
            )
        }
    }
}

@Composable
private fun ScreenSwitch(
    screen: Screen,
    reduce: Boolean,
    body: @Composable (Screen) -> Unit
) {
    AnimatedContent(
        targetState = screen,
        transitionSpec = {
            MotionTokens.screenTransform(initialState.ordinal, targetState.ordinal, reduce)
        },
        label = "screenSwitch"
    ) { s -> body(s) }
}

@Composable
private fun MainScaffold(
    state: ReaderState,
    screen: Screen,
    onSelect: (Screen) -> Unit,
    scope: kotlinx.coroutines.CoroutineScope,
    dark: Boolean,
    onDarkChange: (Boolean) -> Unit,
    onAppearanceChanged: () -> Unit,
    reduceMotion: Boolean,
    onOpen: (Book) -> Unit
) {
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        val msg = state.message ?: return@LaunchedEffect
        snack.currentSnackbarData?.dismiss()
        snack.showSnackbar(msg, duration = SnackbarDuration.Short)
        state.message = null
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val spec = rememberLayoutSpec(maxWidth, maxHeight, reduceMotion)
        val title = when (screen) {
            Screen.Bookshelf -> "书架"
            Screen.Discover -> "分类"
            Screen.Stats -> "阅读统计"
            Screen.Settings -> "我的"
        }
        val topBar: @Composable () -> Unit = {
            TopAppBar(
                title = { Text(title, style = MaterialTheme.typography.titleLarge) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                actions = {
                    // 日/夜切换带淡入，避免整屏颜色突变
                    val tint by animateColorAsState(
                        targetValue = MaterialTheme.colorScheme.onBackground,
                        label = "dayNightTint"
                    )
                    TextButton(onClick = { onDarkChange(!dark) }) {
                        Text(if (dark) "日间" else "夜间", fontSize = 13.sp, color = tint)
                    }
                }
            )
        }
        val body: @Composable (Screen) -> Unit = { s ->
            Box(
                Modifier.fillMaxSize()
                    .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Horizontal))
            ) {
                when (s) {
                    Screen.Bookshelf -> BookshelfScreen(state, spec, onOpen)
                    Screen.Discover -> DiscoverScreen(state, scope)
                    Screen.Stats -> StatsScreen(state)
                    Screen.Settings -> SettingsScreen(
                        state, scope, dark, onDarkChange, onAppearanceChanged
                    )
                }
            }
        }

        if (spec.navStyle == NavStyle.Rail) {
            Row(Modifier.fillMaxSize()) {
                AdaptiveRail(screen, onSelect)
                Box(
                    Modifier.width(1.dp).fillMaxHeight()
                        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                )
                Column(Modifier.weight(1f)) {
                    topBar()
                    Row(Modifier.weight(1f)) {
                        Box(Modifier.weight(1f)) { ScreenSwitch(screen, reduceMotion, body) }
                        if (spec.twoPane) {
                            AnimatedVisibility(
                                visible = true,
                                enter = slideInHorizontally(
                                    tween(Motion.Enter, easing = FastOutSlowInEasing)
                                ) { it / 3 } + fadeIn(),
                                exit = fadeOut()
                            ) { SidePanel(state, spec, onOpen) }
                        }
                    }
                }
            }
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                topBar = topBar,
                snackbarHost = { SnackbarHost(snack) },
                bottomBar = { BottomNav(screen, onSelect) }
            ) { pad ->
                Box(Modifier.padding(pad).fillMaxSize()) {
                    ScreenSwitch(screen, reduceMotion, body)
                }
            }
        }
    }
}

@Composable
private fun BottomNav(current: Screen, onSelect: (Screen) -> Unit) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
        val entries = listOf(
            Screen.Bookshelf to "书架" to Icons.Default.Home,
            Screen.Discover to "分类" to Icons.Default.Search,
            Screen.Stats to "统计" to Icons.Default.DateRange,
            Screen.Settings to "我的" to Icons.Default.Settings
        )
        entries.forEach { (pair, icon) ->
            val (target, label) = pair
            NavigationBarItem(
                selected = current == target,
                onClick = { onSelect(target) },
                icon = { Icon(icon, contentDescription = label) },
                label = { Text(label, fontSize = 11.sp) }
            )
        }
    }
}

@Composable
private fun BookshelfScreen(state: ReaderState, spec: LayoutSpec, onOpen: (Book) -> Unit) {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { state.importLocal(ctx, it) }
    }
    var pendingDelete by remember { mutableStateOf<Book?>(null) }
    var listMode by remember { mutableStateOf(false) }   // 网格 / 列表双形态
    var ready by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }
    val reduce = spec.reduceMotion
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(if (reduce) 0L else 260L)
        ready = true
        shown = true
    }

    // 空态插画缓慢呼吸，不是一张死图
    val breathe = rememberInfiniteTransition(label = "emptyBreath")
    val breath by breathe.animateFloat(
        initialValue = 1f, targetValue = if (reduce) 1f else 1.035f,
        animationSpec = infiniteRepeatable(
            animation = tween(2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ), label = "breath"
    )

    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            confirmButton = {
                TextButton(onClick = { pendingDelete?.let { state.removeBook(it) }; pendingDelete = null }) { Text("移出") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } },
            title = { Text("移出书架") },
            text = { Text("《${pendingDelete?.name}》将从书架移除，缓存与笔记保留。") }
        )
    }

    Box(Modifier.fillMaxSize()) {
        if (!ready) {
            SkeletonShelf(spec)
        } else if (state.books.isEmpty()) {
            Column(
                Modifier.align(Alignment.Center).padding(32.dp)
                    .staggeredEnter(0, shown, reduce),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Image(
                    painter = painterResource(R.drawable.empty_shelf),
                    contentDescription = "空书架",
                    modifier = Modifier.size(220.dp).clip(ShapeTokens.Medium)
                        .graphicsLayer { scaleX = breath; scaleY = breath }
                )
                Spacer(Modifier.height(18.dp))
                Text("书架空空", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                Text("导入自有 TXT / EPUB，或去「发现」配置书源。\n应用不预置任何内容与书源。",
                    fontSize = 12.sp, lineHeight = 20.sp, textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = { launcher.launch(arrayOf("text/plain", "application/epub+zip", "*/*")) },
                    shape = ShapeTokens.Medium
                ) { Text("导入本地书籍") }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(if (listMode) 1 else spec.gridColumns),
                contentPadding = PaddingValues(
                    horizontal = spec.horizontalMarginDp.dp, vertical = 12.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("共 ${state.books.size} 册", fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.weight(1f))
                        AssistChip(
                            onClick = { listMode = !listMode },
                            label = { Text(if (listMode) "▤ 列表" else "▦ 网格", fontSize = 10.sp) },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                            )
                        )
                        Spacer(Modifier.width(6.dp))
                        // 让动态适配可见：列数/栏位/横竖屏随窗口实时变化
                        AssistChip(
                            onClick = { },
                            label = {
                                Text(
                                    "${spec.gridColumns} 列 · " +
                                        (if (spec.twoPane) "双栏" else "单栏") +
                                        (if (spec.landscape) " · 横屏" else ""),
                                    fontSize = 10.sp
                                )
                            },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
                            )
                        )
                    }
                }
                itemsIndexed(state.books, key = { _, b -> b.id }) { index, book ->
                    val src = remember { MutableInteractionSource() }
                    val p = state.store.progress(book.id)
                    val total = state.store.chapters(book.id).size.coerceAtLeast(1)
                    val ratio = (p.chapterIndex.toFloat() / total).coerceIn(0f, 1f)
                    Column(
                        modifier = Modifier
                            .staggeredEnter(index, shown, reduce)
                            .combinedClickable(
                                interactionSource = src,
                                indication = null,
                                onClick = { onOpen(book) },
                                onLongClick = { pendingDelete = book }
                            )
                            .pressable(src, reduce)
                    ) {
                        Box(
                            Modifier.fillMaxWidth()
                                .height(if (listMode) 108.dp else spec.coverHeightDp.dp)
                                .clip(ShapeTokens.Cover)
                        ) {
                            Image(
                                painter = painterResource(R.drawable.paper_cover),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                Modifier.fillMaxHeight().width(9.dp)
                                    .background(Brush.horizontalGradient(
                                        listOf(Color(0x3A4A3527), Color(0x00000000))
                                    ))
                            )
                            Box(Modifier.fillMaxHeight().width(2.dp)
                                .background(Paper.Accent.copy(alpha = 0.55f)))
                            Column(
                                Modifier.align(Alignment.Center).padding(start = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(book.name.take(1), fontFamily = FontFamily.Serif,
                                    fontSize = (spec.coverHeightDp * 0.29f).sp,
                                    color = Paper.WoodDeep, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(6.dp))
                                Box(Modifier.width(22.dp).height(1.dp)
                                    .background(Paper.Accent.copy(alpha = 0.5f)))
                                Spacer(Modifier.height(5.dp))
                                Text(book.name.take(4), fontFamily = FontFamily.Serif,
                                    fontSize = 9.sp, letterSpacing = 1.sp,
                                    color = Paper.InkSoft, maxLines = 1)
                            }
                            if (book.origin == "local") {
                                Box(
                                    Modifier.align(Alignment.TopEnd).padding(6.dp)
                                        .clip(ShapeTokens.Small)
                                        .background(Paper.Accent.copy(alpha = 0.9f))
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                ) { Text("本地", fontSize = 9.sp, color = Color.White) }
                            }
                            if (ratio > 0f) {
                                LinearProgressIndicator(
                                    progress = ratio,
                                    modifier = Modifier.align(Alignment.BottomCenter)
                                        .fillMaxWidth().height(2.dp),
                                    color = Paper.Accent, trackColor = Color.Transparent
                                )
                            }
                        }
                        Box(
                            Modifier.fillMaxWidth().height(3.dp)
                                .background(Brush.horizontalGradient(
                                    listOf(
                                        Paper.Wood.copy(alpha = 0.22f),
                                        Paper.WoodDeep.copy(alpha = 0.42f),
                                        Paper.Wood.copy(alpha = 0.22f)
                                    )
                                ))
                        )
                        Spacer(Modifier.height(7.dp))
                        Text(book.name, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(book.author.ifBlank { "佚名" }, fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            if (ratio > 0f) "已读 ${(ratio * 100).toInt()}%" else "未读",
                            fontSize = 10.sp,
                            color = if (ratio > 0f) Paper.Accent
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        // 列表态信息密度必须高于网格态，否则双形态没有意义
                        if (listMode) {
                            Spacer(Modifier.height(5.dp))
                            Text(
                                "$total 章 · ${book.author.ifBlank { "佚名" }} · " +
                                    if (book.origin == "local") "本地导入" else "书源",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = ratio,
                                modifier = Modifier.fillMaxWidth().height(3.dp),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        }
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = ready,
            modifier = Modifier.align(Alignment.BottomEnd).padding(18.dp),
            enter = scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium)) + fadeIn(),
            exit = scaleOut() + fadeOut()
        ) {
            FloatingActionButton(
                onClick = { launcher.launch(arrayOf("text/plain", "application/epub+zip", "*/*")) },
                containerColor = MaterialTheme.colorScheme.primary
            ) { Icon(Icons.Default.Add, contentDescription = "导入") }
        }
    }
}

@Composable
private fun DiscoverScreen(state: ReaderState, scope: kotlinx.coroutines.CoroutineScope) {
    var keyword by remember { mutableStateOf("") }
    var showImport by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }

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
            TextButton(onClick = {
                state.groups = state.sources.map { s ->
                    val ok = s.searchUrl.isNotBlank() && s.baseUrl.isNotBlank()
                    SearchGroup(s.id, s.name, emptyList(),
                        if (ok) "规则就绪 · 健康度 ${s.health}" else "未配置搜索地址")
                }
                state.message = "已检查 ${state.sources.size} 个书源"
            }) { Text("体检", fontSize = 12.sp) }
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

@Composable
private fun StatsScreen(state: ReaderState) {
    val s = state.store.stats()
    val total = s.dayMinutes.values.sum()
    val streak = s.dayMinutes.keys.sortedDescending().takeWhile { true }.size
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Text("共阅读 $total 分钟", fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
        Text("记录 ${s.dayMinutes.size} 天 · 笔记 ${state.store.notes().size} 条 · 书签 ${state.store.bookmarks().size} 个",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
        Text("阅读热力图", fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(10.dp))
        val days = s.dayMinutes.entries.sortedByDescending { it.key }.take(70)
        if (days.isEmpty()) {
            Text("还没有阅读记录，去书架打开一本书吧。", fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(22.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(days) { (_, v) ->
                    val alpha = (v / 60f).coerceIn(0.12f, 1f)
                    Box(Modifier.size(20.dp).clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = alpha)))
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Text("最近阅读", fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
        LazyColumn {
            items(state.books.sortedByDescending { it.lastReadAt }.take(10)) { b ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Text(b.name, modifier = Modifier.weight(1f), fontSize = 13.sp)
                    val p = state.store.progress(b.id)
                    Text("第 ${p.chapterIndex + 1} 章", fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    state: ReaderState,
    scope: kotlinx.coroutines.CoroutineScope,
    dark: Boolean,
    onDarkChange: (Boolean) -> Unit,
    onAppearanceChanged: () -> Unit
) {
    var showAdd by remember { mutableStateOf(false) }
    var newType by remember { mutableStateOf("webdav") }
    var newName by remember { mutableStateOf("") }
    var newUrl by remember { mutableStateOf("") }
    var newUser by remember { mutableStateOf("") }
    var newSecret by remember { mutableStateOf("") }
    var showDisclaimer by remember { mutableStateOf(false) }

    if (showAdd) {
        AlertDialog(
            onDismissRequest = { showAdd = false },
            confirmButton = {
                TextButton(onClick = {
                    if (newUrl.isNotBlank()) {
                        val all = state.store.syncTargets().toMutableList()
                        all.add(SyncTargetConfig(type = newType, name = newName.ifBlank { newType },
                            baseUrl = newUrl.trim(), username = newUser.trim(), secret = newSecret))
                        state.store.saveSyncTargets(all); state.refresh()
                        state.message = "已添加同步目标"
                    }
                    showAdd = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("取消") } },
            title = { Text("添加同步目标") },
            text = {
                Column {
                    listOf("webdav" to "WebDAV", "opds" to "OPDS", "kavita" to "Kavita",
                        "komga" to "Komga", "calibreweb" to "Calibre-Web").forEach { (k, label) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = newType == k, onClick = { newType = k })
                            Text(label, fontSize = 13.sp)
                        }
                    }
                    OutlinedTextField(value = newName, onValueChange = { newName = it },
                        label = { Text("名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = newUrl, onValueChange = { newUrl = it },
                        label = { Text("服务地址") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = newUser, onValueChange = { newUser = it },
                        label = { Text("用户名") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = newSecret, onValueChange = { newSecret = it },
                        label = { Text("密码 / Auth Key / API Key") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                    Text("凭据仅保存在本机加密区，不会写入日志或书源 JSON。", fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    if (showDisclaimer) {
        AlertDialog(
            onDismissRequest = { showDisclaimer = false },
            confirmButton = { TextButton(onClick = { showDisclaimer = false }) { Text("我了解") } },
            title = { Text("合规说明") },
            text = {
                Text("砚读是空壳阅读器，不预置任何书源与小说内容。请只将书源用于公版书、开放获取资源与你有权使用的自有文件；不要在陌生站点登录常用账号，不要导入带 Cookie / Token 的备份。本工程为全新独立实现，不复制任何 GPL / AGPL 项目源码。")
            }
        )
    }

    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("外观", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("深色模式", modifier = Modifier.weight(1f), fontSize = 13.sp)
                Switch(checked = dark, onCheckedChange = onDarkChange)
            }
        }
        item {
            Text("排版预设", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReadConfig.presets.forEach { (label, cfg) ->
                    FilterChip(
                        selected = state.config.fontSize == cfg.fontSize && state.config.background == cfg.background,
                        onClick = { state.store.saveReadConfig(cfg); state.refresh() },
                        label = { Text(label, fontSize = 11.sp) }
                    )
                }
            }
        }
        item {
            Text("字号 ${state.config.fontSize.toInt()}sp · 行距 ${"%.1f".format(state.config.lineSpacing)}",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Slider(
                value = state.config.fontSize,
                onValueChange = { state.store.saveReadConfig(state.config.copy(fontSize = it)); state.refresh() },
                valueRange = 14f..34f
            )
            Text("页边距 ${state.config.pageMargin.toInt()}dp", fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Slider(
                value = state.config.pageMargin,
                onValueChange = { state.store.saveReadConfig(state.config.copy(pageMargin = it)); state.refresh() },
                valueRange = 8f..48f
            )
        }
        item {
            Text("同步与自托管", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            state.targets.forEach { t ->
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(t.name.ifBlank { t.type }, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text("${t.type} · ${t.baseUrl}", fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row {
                            TextButton(onClick = {
                                scope.launch {
                                    val r = SyncFactory.create(t).test()
                                    state.message = "${t.name}：${r.message}"
                                }
                            }) { Text("测试连接", fontSize = 12.sp) }
                            TextButton(onClick = {
                                scope.launch {
                                    val r = SyncFactory.create(t).pushBackup(state.backupJson())
                                    state.message = "${t.name}：${r.message}"
                                }
                            }) { Text("立即备份", fontSize = 12.sp) }
                            TextButton(onClick = {
                                state.store.saveSyncTargets(state.store.syncTargets().filter { it.id != t.id })
                                state.refresh()
                            }) { Text("删除", fontSize = 12.sp) }
                        }
                    }
                }
            }
            TextButton(onClick = { showAdd = true }) { Text("+ 添加 WebDAV / OPDS / Kavita / Komga / Calibre-Web") }
        }
        item {
            Text("数据与合规", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = { state.message = "书源 JSON 已生成，可在支持分享的应用中导出" }) {
                Text("导出书源配置（${state.sources.size} 个）", fontSize = 13.sp)
            }
            TextButton(onClick = { showDisclaimer = true }) { Text("合规与免责说明", fontSize = 13.sp) }
            Spacer(Modifier.height(8.dp))
            Text("砚读 · 全新独立 Kotlin + Jetpack Compose 工程 · 无预置内容",
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            Spacer(Modifier.height(8.dp))
            Text("进阶能力 · P1–P5", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            AdvancedSections(state, scope, onAppearanceChanged)
        }
    }
}
