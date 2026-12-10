@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalAnimationApi::class)

package com.yuanbao.reader.ui

import android.graphics.BitmapFactory
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuanbao.reader.cache.CacheManager
import com.yuanbao.reader.content.ContentPipeline
import com.yuanbao.reader.model.Book
import com.yuanbao.reader.model.ReadConfig
import com.yuanbao.reader.reader.LayoutKey
import com.yuanbao.reader.reader.PageCache
import com.yuanbao.reader.reader.Paginator
import com.yuanbao.reader.reader.Prefetcher
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** 翻页动画的目标：章 + 页 + 方向，保证旧页在过渡期间仍显示旧内容。 */
private data class Turn(val chapter: Int, val page: Int, val dir: Int)

@Composable
fun ReaderScreen(book: Book, state: ReaderState, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cache = remember { CacheManager(ctx) }
    var cfg by remember { mutableStateOf(state.store.readConfig()) }
    var chapterIndex by remember { mutableStateOf(state.store.progress(book.id).chapterIndex) }
    var pageIndex by remember { mutableStateOf(0) }
    var contentText by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var showSettings by remember { mutableStateOf(false) }
    var showToc by remember { mutableStateOf(false) }
    var showSwitch by remember { mutableStateOf(false) }
    var showNote by remember { mutableStateOf(false) }
    var showListen by remember { mutableStateOf(false) }
    var showCompanion by remember { mutableStateOf(false) }
    var showParallel by remember { mutableStateOf(false) }
    var noteText by remember { mutableStateOf("") }
    var toolbar by remember { mutableStateOf(false) }
    val chapters = remember(book.id) { state.store.chapters(book.id) }
    val startMs = remember { System.currentTimeMillis() }
    val isMedia = book.format == "pdf" || book.format == "cbz"
    val windowClass = Adaptive.current()
    val mediaBitmap by rememberMediaBitmap(book, chapterIndex)

    DisposableEffect(book.id) {
        onDispose {
            val mins = ((System.currentTimeMillis() - startMs) / 60000L).toInt().coerceAtLeast(1)
            state.store.addReadMinutes(mins)
        }
    }

    LaunchedEffect(book.id, chapterIndex) {
        loading = true
        pageIndex = 0
        val hit = cache.get(book.id, chapterIndex)
        if (hit != null) {
            contentText = hit
        } else {
            val ch = chapters.getOrNull(chapterIndex)
            val text = if (ch == null) ""
            else if (ch.url.startsWith("local://") || ch.url.startsWith("epub://") ||
                ch.url.startsWith("pdf://") || ch.url.startsWith("cbz://")) ""
            else try {
                state.engine.content(ch, state.store.sources().firstOrNull { it.id == book.sourceId }, state.rules)
            } catch (e: Exception) { "" }
            val finalText = if (text.isBlank() && !isMedia)
                "本章暂无内容。\n\n可尝试换源、整书预取，或在书架导入本地文件。" else text
            if (finalText.isNotBlank()) cache.put(book.id, chapterIndex, finalText)
            contentText = finalText
        }
        loading = false
        state.store.saveProgress(state.store.progress(book.id).copy(chapterIndex = chapterIndex, offset = 0))
    }

    val imagePaths = remember(contentText) {
        Regex("\u0000IMG:([^\u0000]+)\u0000").findAll(contentText).map { it.groupValues[1] }.toList()
    }
    val cleanText = remember(contentText) {
        contentText.replace(Regex("\u0000IMG:[^\u0000]*\u0000"), "")
    }
    val paragraphs = remember(cleanText, cfg) { ContentPipeline.paragraphs(cleanText, cfg.traditional) }
    // 测量与渲染共用同一字符串：页只是它的连续切片，不重排、不改写
    val fullText = remember(paragraphs) { paragraphs.joinToString("\n") }
    val sourceChars = remember(fullText) { fullText.count { !it.isWhitespace() } }
    val bg = Paper.background(cfg.background, false)
    val fg = Paper.foreground(cfg.background, false)
    val a11y = remember { A11y.load(state.store) }
    var pageReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { pageReady = true }
    val enterAlpha by animateFloatAsState(
        targetValue = if (pageReady || a11y.reduceMotion) 1f else 0f,
        animationSpec = tween(Motion.Enter, easing = FastOutSlowInEasing),
        label = "readerEnterAlpha"
    )

    // 真实页数由正文区测量后回填；此处仅作 chapterIndex 边界保护
    var realPageCount by remember(book.id, chapterIndex) { mutableStateOf(1) }
    var turnDir by remember { mutableStateOf(1) }

    fun go(delta: Int) {
        turnDir = if (delta > 0) 1 else -1
        if (isMedia) {
            val n = chapterIndex + delta
            if (n in 0 until chapters.size) chapterIndex = n
            return
        }
        val next = pageIndex + delta
        when {
            next < 0 && chapterIndex > 0 -> chapterIndex--
            next < 0 -> return
            next >= realPageCount && chapterIndex < chapters.size - 1 -> chapterIndex++
            next >= realPageCount -> return
            else -> pageIndex = next
        }
    }

    Box(
        Modifier.fillMaxSize().background(bg)
            .pointerInput(Unit) {
                detectTapGestures(onTap = { pos ->
                    val w = size.width
                    when {
                        pos.x < w * 0.32f -> go(-1)
                        pos.x > w * 0.68f -> go(1)
                        else -> toolbar = !toolbar
                    }
                })
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { _, drag ->
                    if (abs(drag) > 45f) { if (drag < 0) go(1) else go(-1) }
                }
            }
    ) {
        if (isMedia) {
            MediaPageView(mediaBitmap, chapters.getOrNull(chapterIndex)?.title ?: book.name,
                chapterIndex, chapters.size)
        } else {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val configuration = LocalConfiguration.current
                val density = LocalDensity.current.density
                val fontScale = configuration.fontScale
                val wPx = with(LocalDensity.current) { maxWidth.toPx() }
                val hPx = with(LocalDensity.current) { maxHeight.toPx() }
                // 装饰占用：上下 padding + 章节标题 + 底部页码 + 插图条
                val reservePx = with(LocalDensity.current) {
                    val extra = if (imagePaths.isNotEmpty()) 150.dp else 0.dp
                    (60.dp + 34.dp + 24.dp + extra).toPx()
                }.toInt()

                // 渲染后反馈闭环：onTextLayout 发现真实高度溢出 → 收缩视口重排
                var heightCorrectionPx by remember(book.id, chapterIndex) { mutableStateOf(0) }
                var revision by remember(book.id, chapterIndex) { mutableStateOf(0) }
                var appliedRevision by remember(book.id, chapterIndex) { mutableStateOf(-1) }
                val availHeightPx = (hPx - reservePx - heightCorrectionPx)
                    .coerceAtLeast(cfg.fontSize * density * cfg.lineSpacing * 2f)
                // Text 实际拿到的宽度：与测量 Constraints 必须完全一致
                val textWidthPx = (wPx - 2f * cfg.pageMargin * density).coerceAtLeast(80f)

                val (fontFamily, fontFamilyId) = remember(cfg.fontPath) {
                    Paginator.buildFontFamily(cfg.fontPath)
                }
                val charsPerLine = (textWidthPx /
                    (cfg.fontSize * density * fontScale).coerceAtLeast(1f)).roundToInt()
                    .coerceAtLeast(1)
                val tier = Paginator.lineBreakTier(charsPerLine)
                // 测量与渲染共用同一个 style 对象，杜绝两套口径
                val sharedStyle = Paginator.buildStyle(
                    LocalTextStyle.current, cfg, fontFamily, tier, fg
                )
                val measurer = rememberTextMeasurer()

                // 环境快照任一项变化都强制重排：密度 / 系统字体缩放 / 字体 / 横竖屏 / 窗口档位
                val layoutKey = LayoutKey(
                    bookId = book.id, chapterIndex = chapterIndex,
                    widthPx = textWidthPx.roundToInt(), heightPx = availHeightPx.roundToInt(),
                    density = density, fontScale = fontScale,
                    fontSize = cfg.fontSize, lineSpacing = cfg.lineSpacing,
                    letterSpacing = cfg.letterSpacing, pageMargin = cfg.pageMargin,
                    justify = cfg.justify, traditional = cfg.traditional,
                    fontPath = cfg.fontPath, fontFamilyId = fontFamilyId,
                    lineBreakTier = tier, orientation = configuration.orientation,
                    windowClass = windowClass.name,
                    heightCorrectionPx = heightCorrectionPx, revision = revision
                )
                val realPages = remember(layoutKey) {
                    PageCache.get(layoutKey) ?: Paginator.paginate(
                        measurer, fullText, sharedStyle,
                        textWidthPx.roundToInt(), availHeightPx
                    ).also { PageCache.put(layoutKey, it) }
                }
                val renderedChars = remember(realPages) { realPages.sumOf { it.chars } }
                LaunchedEffect(book.id, chapterIndex, realPages.size) {
                    realPageCount = realPages.size.coerceAtLeast(1)
                }

                Column(
                    Modifier.fillMaxSize()
                        .padding(horizontal = cfg.pageMargin.dp, vertical = 30.dp)
                        .alpha(enterAlpha)
                ) {
                    Text(
                        chapters.getOrNull(chapterIndex)?.title ?: "正文",
                        fontSize = 12.sp, color = fg.copy(alpha = 0.55f),
                        modifier = Modifier.padding(bottom = 16.dp)
                    )
                    if (loading) {
                        // 骨架占位：加载期间版心结构不跳、不留白
                        Column(
                            Modifier.weight(1f).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(13.dp)
                        ) {
                            repeat(8) { i -> SkeletonLine(if (i % 4 == 3) 0.58f else 1f) }
                        }
                    } else {
                        AnimatedContent(
                            targetState = Turn(chapterIndex, pageIndex, turnDir),
                            transitionSpec = {
                                MotionTokens.pageTransform(
                                    cfg.pageAnim, targetState.dir, a11y.reduceMotion
                                )
                            },
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            label = "pageTurn"
                        ) { turn ->
                            key(turn.chapter, turn.page) {
                                // 每页独立滚动状态：过渡中的旧页不会跟新页抢滚动位置
                                val sc = rememberScrollState()
                                LaunchedEffect(Unit) { sc.scrollTo(0) }
                                val pageText = realPages.getOrNull(
                                    turn.page.coerceIn(0, (realPages.size - 1).coerceAtLeast(0))
                                )?.text ?: "暂无内容"
                                Column(Modifier.fillMaxSize().verticalScroll(sc)) {
                                    Text(
                                        text = pageText,
                                        style = sharedStyle,
                                        modifier = Modifier.fillMaxWidth(),
                                        onTextLayout = { r ->
                                            // 只让「当前页」触发重排闭环，过渡中的旧页不参与
                                            if (turn.chapter == chapterIndex && turn.page == pageIndex) {
                                                val overflow = r.size.height - availHeightPx
                                                if (overflow > 2f && revision < 2 &&
                                                    appliedRevision != revision
                                                ) {
                                                    appliedRevision = revision
                                                    heightCorrectionPx += overflow.roundToInt() + 2
                                                    revision++
                                                }
                                            }
                                        }
                                    )
                                    if (imagePaths.isNotEmpty()) {
                                        Spacer(Modifier.height(14.dp))
                                        Text("本章插图 ${imagePaths.size} 幅", fontSize = 10.sp,
                                            color = fg.copy(alpha = 0.45f))
                                        Spacer(Modifier.height(6.dp))
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            items(imagePaths) { path ->
                                                val bmp = remember(path) {
                                                    try {
                                                        BitmapFactory.decodeFile(path,
                                                            BitmapFactory.Options().apply { inSampleSize = 3 })
                                                    } catch (e: Exception) { null }
                                                }
                                                if (bmp != null) {
                                                    Image(
                                                        bitmap = bmp.asImageBitmap(),
                                                        contentDescription = "章节插图",
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.size(96.dp, 130.dp)
                                                            .clip(ShapeTokens.Small)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth()) {
                        Text(book.name, fontSize = 10.sp, color = fg.copy(alpha = 0.4f))
                        Spacer(Modifier.weight(1f))
                        // 全文可达自检：两个数字一致才说明本章一个字没丢
                        Text(
                            "${pageIndex + 1}/${realPages.size.coerceAtLeast(1)} · " +
                                "$renderedChars/$sourceChars 字 · 同引擎",
                            fontSize = 10.sp,
                            color = if (renderedChars < sourceChars) Color(0xFFB3261E)
                            else fg.copy(alpha = 0.4f)
                        )
                    }
                }
            }
        }

        // 大屏目录常驻：不再跟工具栏绑定，宽度随窗口动态计算
        if (Adaptive.twoPane(windowClass)) {
            AnimatedVisibility(
                visible = true,
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                enter = slideInHorizontally(
                    tween(Motion.Enter, easing = FastOutSlowInEasing)
                ) { it / 2 } + fadeIn(),
                exit = fadeOut()
            ) {
                val sideW = (LocalConfiguration.current.screenWidthDp * 0.27f).dp
                    .coerceIn(210.dp, 320.dp)
                Card(
                    Modifier.width(sideW).fillMaxHeight()
                        .padding(top = 66.dp, bottom = 62.dp, end = 8.dp),
                    shape = ShapeTokens.Medium,
                    colors = CardDefaults.cardColors(containerColor = Color(0xEE1E1A17))
                ) {
                    Column(Modifier.padding(10.dp)) {
                        Text("目录 · ${chapters.size}", fontSize = 12.sp, color = Color.White)
                        Spacer(Modifier.height(6.dp))
                        LazyColumn {
                            items(chapters, key = { it.index }) { ch ->
                                TextButton(onClick = { chapterIndex = ch.index; pageIndex = 0 }) {
                                    Text(ch.title.take(18), fontSize = 11.sp,
                                        color = if (ch.index == chapterIndex) Color(0xFFD9A57E)
                                        else Color(0xFFD8D0C8))
                                }
                            }
                        }
                    }
                }
            }
        }

        // 顶栏 / 底栏：上下滑入滑出，不再硬切
        AnimatedVisibility(
            visible = toolbar,
            modifier = Modifier.fillMaxWidth(),
            enter = slideInVertically(tween(Motion.Enter, easing = FastOutSlowInEasing)) { -it } + fadeIn(),
            exit = slideOutVertically(tween(Motion.Exit)) { -it } + fadeOut()
        ) {
            TopAppBar(
                title = { Text(book.name, fontSize = 15.sp, color = Color.White) },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回", color = Color.White) } },
                actions = {
                    TextButton(onClick = { showToc = true }) { Text("目录", color = Color.White, fontSize = 12.sp) }
                    TextButton(onClick = { showSettings = true }) { Text("排版", color = Color.White, fontSize = 12.sp) }
                    TextButton(onClick = {
                        scope.launch {
                            val n = Prefetcher(state.store, state.engine, cache)
                                .prefetch(book, chapters, ahead = 999)
                            state.message = "已补齐 $n 章离线正文"
                        }
                    }) { Text("预取", color = Color.White, fontSize = 12.sp) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xCC1E1A17))
            )
        }

        AnimatedVisibility(
            visible = toolbar,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            enter = slideInVertically(tween(Motion.Enter, easing = FastOutSlowInEasing)) { it } + fadeIn(),
            exit = slideOutVertically(tween(Motion.Exit)) { it } + fadeOut()
        ) {
            Row(
                Modifier.fillMaxWidth()
                    .background(Color(0xCC1E1A17)).padding(8.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                TextButton(onClick = { if (chapterIndex > 0) chapterIndex-- }) { Text("上一章", color = Color.White, fontSize = 12.sp) }
                TextButton(onClick = { showSwitch = true }) { Text("换源", color = Color.White, fontSize = 12.sp) }
                TextButton(onClick = { showNote = true }) { Text("笔记", color = Color.White, fontSize = 12.sp) }
                TextButton(onClick = { showListen = true }) { Text("听书", color = Color.White, fontSize = 12.sp) }
                TextButton(onClick = { showCompanion = true }) { Text("伴读", color = Color.White, fontSize = 12.sp) }
                TextButton(onClick = { showParallel = true }) { Text("平行", color = Color.White, fontSize = 12.sp) }
                TextButton(onClick = {
                    val b = state.store.bookmarks().toMutableList()
                    b.add(com.yuanbao.reader.model.Bookmark(bookId = book.id, chapterIndex = chapterIndex, offset = pageIndex))
                    state.store.saveBookmarks(b); state.message = "已添加书签"
                }) { Text("书签", color = Color.White, fontSize = 12.sp) }
                TextButton(onClick = { if (chapterIndex < chapters.size - 1) chapterIndex++ }) { Text("下一章", color = Color.White, fontSize = 12.sp) }
            }
        }
    }

    if (showListen) {
        ListenSheet(state.store, book, chapterIndex, paragraphs) { showListen = false }
    }
    if (showCompanion) {
        CompanionSheet(state.store, book, chapterIndex, cleanText.take(9000)) { showCompanion = false }
    }
    if (showParallel) {
        ParallelSheet(book, chapters, cache, chapterIndex,
            onJump = { chapterIndex = it }, onDismiss = { showParallel = false })
    }

    if (showSettings) {
        ModalBottomSheet(onDismissRequest = { showSettings = false }) {
            Column(Modifier.padding(20.dp)) {
                Text("排版", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReadConfig.presets.forEach { (label, preset) ->
                        FilterChip(selected = cfg.fontSize == preset.fontSize,
                            onClick = { cfg = preset; state.store.saveReadConfig(preset) },
                            label = { Text(label, fontSize = 11.sp) })
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text("字号 ${cfg.fontSize.toInt()}sp", fontSize = 12.sp)
                Slider(value = cfg.fontSize, onValueChange = { cfg = cfg.copy(fontSize = it); state.store.saveReadConfig(cfg) },
                    valueRange = 14f..34f)
                Text("行距 ${"%.1f".format(cfg.lineSpacing)}", fontSize = 12.sp)
                Slider(value = cfg.lineSpacing, onValueChange = { cfg = cfg.copy(lineSpacing = it); state.store.saveReadConfig(cfg) },
                    valueRange = 1.2f..2.4f)
                Text("页边距 ${cfg.pageMargin.toInt()}dp", fontSize = 12.sp)
                Slider(value = cfg.pageMargin, onValueChange = { cfg = cfg.copy(pageMargin = it); state.store.saveReadConfig(cfg) },
                    valueRange = 8f..48f)
                Spacer(Modifier.height(8.dp))
                Text("背景", fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("paper" to "纸白", "sepia" to "旧纸", "green" to "护眼", "night" to "夜墨").forEach { (k, label) ->
                        FilterChip(selected = cfg.background == k,
                            onClick = { cfg = cfg.copy(background = k); state.store.saveReadConfig(cfg) },
                            label = { Text(label, fontSize = 11.sp) })
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("翻页", fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("cover" to "覆盖", "slide" to "滑动", "scroll" to "滚动", "none" to "无动画").forEach { (k, label) ->
                        FilterChip(selected = cfg.pageAnim == k,
                            onClick = { cfg = cfg.copy(pageAnim = k); state.store.saveReadConfig(cfg) },
                            label = { Text(label, fontSize = 11.sp) })
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("简体转繁体", modifier = Modifier.weight(1f), fontSize = 12.sp)
                    Switch(checked = cfg.traditional,
                        onCheckedChange = { cfg = cfg.copy(traditional = it); state.store.saveReadConfig(cfg) })
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    if (showToc) {
        ModalBottomSheet(onDismissRequest = { showToc = false }) {
            Column(Modifier.padding(16.dp)) {
                Text("目录 · ${chapters.size} 章", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                LazyColumn {
                    items(chapters, key = { it.index }) { ch ->
                        TextButton(onClick = { chapterIndex = ch.index; pageIndex = 0; showToc = false },
                            modifier = Modifier.fillMaxWidth()) {
                            Text(ch.title, fontSize = 13.sp, modifier = Modifier.fillMaxWidth(),
                                color = if (ch.index == chapterIndex) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
        }
    }

    if (showSwitch) {
        ModalBottomSheet(onDismissRequest = { showSwitch = false }) {
            Column(Modifier.padding(16.dp)) {
                Text("换源 · 保留进度与笔记", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                state.sources.filter { it.enabled }.forEach { s ->
                    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable {
                        scope.launch {
                            val candidate = try { state.engine.toc(book, s) } catch (e: Exception) { emptyList() }
                            if (candidate.isEmpty()) { state.message = "该源未取到目录，请换一个"; return@launch }
                            val r = state.engine.switchSource(book, s, candidate)
                            state.refresh()
                            state.message = if (r.reliable)
                                "换源成功，匹配 ${r.matched}/${r.oldCount} 章，进度已迁移到第 ${r.targetChapterIndex + 1} 章"
                            else "换源完成但章节匹配度低（${r.matched}/${r.oldCount}），请核对进度"
                            showSwitch = false
                        }
                    }) {
                        Column(Modifier.padding(12.dp)) {
                            Text(s.name, fontSize = 14.sp)
                            Text("${s.group} · 健康度 ${s.health}", fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }

    if (showNote) {
        AlertDialog(
            onDismissRequest = { showNote = false },
            confirmButton = {
                TextButton(onClick = {
                    val n = state.store.notes().toMutableList()
                    n.add(com.yuanbao.reader.model.Note(bookId = book.id, chapterIndex = chapterIndex,
                        quote = cleanText.take(60), text = noteText))
                    state.store.saveNotes(n); noteText = ""; showNote = false
                    state.message = "笔记已保存，可在设置里导出书摘卡"
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showNote = false }) { Text("取消") } },
            title = { Text("写笔记") },
            text = {
                OutlinedTextField(value = noteText, onValueChange = { noteText = it },
                    modifier = Modifier.heightIn(min = 100.dp).fillMaxWidth(),
                    placeholder = { Text("记录此刻的想法") })
            }
        )
    }
}
