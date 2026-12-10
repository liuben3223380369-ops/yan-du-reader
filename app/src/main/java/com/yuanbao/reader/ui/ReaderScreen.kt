@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalAnimationApi::class)

package com.yuanbao.reader.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.CircleShape
import java.io.File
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
import androidx.compose.ui.graphics.Brush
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
import androidx.compose.ui.text.style.TextAlign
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

/** 阅读页底栏入口：线性极简符号 + 文字，避免位移干扰正文（只做淡入淡出）。 */
@Composable
private fun ChromeEntry(
    glyph: String,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier.clickable(onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(glyph, fontSize = 20.sp, color = Color(0xFFEDE6DF), lineHeight = 22.sp)
        Spacer(Modifier.height(2.dp))
        Text(label, fontSize = 10.sp, color = Color(0xFFB9AEA3))
    }
}

/** 背景纹理只作用于绘制层，不参与 TextMeasurer 测量（报告 P2-2 口径）。 */
private fun textureBrush(id: Int): Brush = when (id) {
    1 -> Brush.verticalGradient(
        listOf(Color.Transparent, Color(0x0A6B5A45), Color.Transparent, Color(0x086B5A45))
    )
    2 -> Brush.linearGradient(
        listOf(Color.Transparent, Color(0x0C7C9A6B), Color.Transparent, Color(0x087C9A6B))
    )
    else -> Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
}

@Composable
private fun SettingSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    onChange: (Float) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 12.sp, modifier = Modifier.width(76.dp))
        Text(valueText, fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Slider(value = value, onValueChange = onChange, valueRange = range,
        modifier = Modifier.height(28.dp))
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SettingRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(ShapeTokens.Small)
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text("›", fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun StylePill(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(ShapeTokens.Medium)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, fontSize = 16.sp) }
}

@Composable
fun ReaderScreen(
    book: Book,
    state: ReaderState,
    onBack: () -> Unit,
    volumeTurn: Int = 0
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cache = remember { CacheManager(ctx) }
    var cfg by remember { mutableStateOf(state.store.readConfig()) }
    var chapterIndex by remember { mutableStateOf(state.store.progress(book.id).chapterIndex) }
    var pageIndex by remember { mutableStateOf(0) }
    var contentText by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var showSettings by remember { mutableStateOf(false) }
    var textureId by remember { mutableStateOf(0) }
    var showToc by remember { mutableStateOf(false) }
    var tocReverse by remember { mutableStateOf(false) }   // 仅本次会话有效，不落盘
    var showSwitch by remember { mutableStateOf(false) }
    var showNote by remember { mutableStateOf(false) }
    var showListen by remember { mutableStateOf(false) }
    var showCompanion by remember { mutableStateOf(false) }
    var showParallel by remember { mutableStateOf(false) }
    var noteText by remember { mutableStateOf("") }
    var toolbar by remember { mutableStateOf(false) }
    // 对照主流阅读器的基线设置项
    var brightness by remember { mutableStateOf(-1f) }      // -1 = 跟随系统
    var eyeCare by remember { mutableStateOf(false) }
    var autoRead by remember { mutableStateOf(false) }
    var autoReadSpeedMs by remember { mutableStateOf(12_000L) }
    var screenOn by remember { mutableStateOf(false) }
    var stylePage by remember { mutableStateOf("main") }   // main | more | font | spacing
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
    // 测量与渲染共用同一字符串：页只是它的连续切片，不重排、不改写。
    // 段距只增删空行（空白字符），守恒口径按非空白字符，故不影响全文可达断言。
    val fullText = remember(paragraphs, cfg.paragraphSpacing) {
        val sep = when {
            cfg.paragraphSpacing > 20f -> "\n\n\n"
            cfg.paragraphSpacing > 8f -> "\n\n"
            else -> "\n"
        }
        paragraphs.joinToString(sep)
    }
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
    var renderedChars by remember(book.id, chapterIndex) { mutableStateOf(0) }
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

    // —— 主流阅读器基线设置：亮度 / 护眼 / 屏幕常亮 / 自动阅读 / 音量键 / 状态指示 ——
    val activity = ctx as? android.app.Activity
    LaunchedEffect(brightness) {
        activity?.window?.let { w ->
            val p = w.attributes
            p.screenBrightness = if (brightness < 0f)
                android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            else brightness.coerceIn(0.02f, 1f)
            w.attributes = p
        }
    }
    DisposableEffect(screenOn) {
        val flag = android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        if (screenOn) activity?.window?.addFlags(flag) else activity?.window?.clearFlags(flag)
        onDispose { activity?.window?.clearFlags(flag) }
    }
    LaunchedEffect(autoRead, autoReadSpeedMs, chapterIndex, pageIndex) {
        if (!autoRead) return@LaunchedEffect
        kotlinx.coroutines.delay(autoReadSpeedMs)
        go(1)
    }
    var lastVolume by remember { mutableStateOf(volumeTurn) }
    LaunchedEffect(volumeTurn) {
        if (volumeTurn != lastVolume) {
            val dir = volumeTurn - lastVolume
            lastVolume = volumeTurn
            autoRead = false                    // 手势优先，自动阅读让位
            go(if (dir > 0) 1 else -1)
        }
    }
    var clockMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(30_000L)
            clockMs = System.currentTimeMillis()
        }
    }
    val clockText = remember(clockMs) {
        java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
            .format(java.util.Date(clockMs))
    }
    val batteryPct = remember {
        try {
            val i = ctx.registerReceiver(null,
                android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
            val level = i?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = i?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100) ?: 100
            if (level >= 0 && scale > 0) "${level * 100 / scale}%" else ""
        } catch (e: Exception) { "" }
    }

    Box(
        Modifier.fillMaxSize().background(bg)
            .background(if (eyeCare) Color(0x14C79A78) else Color.Transparent)
            .background(textureBrush(textureId))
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
                LaunchedEffect(realPages) {
                    realPageCount = realPages.size.coerceAtLeast(1)
                    renderedChars = realPages.sumOf { it.chars }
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
                    // 进度真值用「章内字符偏移 / 章总字符数」，页码只是派生显示
                    val charOffset = remember(realPages, pageIndex) {
                        realPages.take(pageIndex).sumOf { it.text.length }
                    }
                    val chapterPct = if (fullText.isEmpty()) 0
                    else (charOffset * 100 / fullText.length).coerceIn(0, 100)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            chapters.getOrNull(chapterIndex)?.title?.take(14) ?: book.name,
                            fontSize = 10.sp, color = fg.copy(alpha = 0.45f),
                            maxLines = 1, modifier = Modifier.weight(1f)
                        )
                        Text("${chapterPct}% · ${pageIndex + 1}/${realPages.size.coerceAtLeast(1)}",
                            fontSize = 10.sp, color = fg.copy(alpha = 0.45f))
                        Spacer(Modifier.width(8.dp))
                        if (batteryPct.isNotEmpty()) {
                            Text("$batteryPct · $clockText", fontSize = 10.sp,
                                color = fg.copy(alpha = 0.4f))
                        } else Text(clockText, fontSize = 10.sp, color = fg.copy(alpha = 0.4f))
                    }
                    // 全文可达自检：两个数字一致才说明本章一个字没丢
                    if (renderedChars != sourceChars) {
                        Text("守恒告警 $renderedChars/$sourceChars 字", fontSize = 9.sp,
                            color = Color(0xFFB3261E))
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

        // 悬浮听书：中文网文 App 的常驻入口，出版向 App 收进设置；砚读取前者
        if (!isMedia && !toolbar) {
            Box(Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 46.dp)) {
                FloatingActionButton(
                    onClick = { showListen = true },
                    containerColor = fg.copy(alpha = 0.82f),
                    contentColor = bg,
                    modifier = Modifier.size(58.dp)
                ) { Text("听", fontSize = 22.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Serif) }
            }
        }

        // 顶栏：返回 / 书名 / 预取 / 换源 / 更多（与底部分工，不重复堆入口）
        AnimatedVisibility(
            visible = toolbar,
            modifier = Modifier.fillMaxWidth(),
            enter = fadeIn(tween(Motion.Enter)),
            exit = fadeOut(tween(Motion.Exit))
        ) {
            TopAppBar(
                title = { Text(book.name, fontSize = 15.sp, color = Color.White, maxLines = 1) },
                navigationIcon = { TextButton(onClick = onBack) { Text("‹", color = Color.White, fontSize = 24.sp) } },
                actions = {
                    TextButton(onClick = {
                        scope.launch {
                            val n = Prefetcher(state.store, state.engine, cache)
                                .prefetch(book, chapters, ahead = 999)
                            state.message = "已补齐 $n 章离线正文"
                        }
                    }) { Text("预取", color = Color.White, fontSize = 12.sp) }
                    TextButton(onClick = { showSwitch = true }) { Text("换源", color = Color.White, fontSize = 12.sp) }
                    TextButton(onClick = { stylePage = "more"; showSettings = true }) {
                        Text("⋯", color = Color.White, fontSize = 18.sp)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xCC1E1A17))
            )
        }

        // 底栏：章节进度条 + 三入口（目录 / 夜间 / 设置），对标中文阅读器收敛范式
        AnimatedVisibility(
            visible = toolbar,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            enter = slideInVertically(tween(Motion.Enter, easing = FastOutSlowInEasing)) { it } + fadeIn(),
            exit = slideOutVertically(tween(Motion.Exit)) { it } + fadeOut()
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .background(Color(0xCC1E1A17))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                val maxPage = (realPageCount - 1).coerceAtLeast(1)
                var seek by remember(realPageCount) { mutableStateOf(pageIndex.toFloat()) }
                LaunchedEffect(pageIndex) { seek = pageIndex.toFloat() }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("上一章", fontSize = 11.sp, color = Color(0xFFD8D0C8),
                        modifier = Modifier.clickable { go(-1) })
                    Slider(
                        value = seek.coerceIn(0f, maxPage.toFloat()),
                        onValueChange = { seek = it },
                        onValueChangeFinished = {
                            pageIndex = seek.roundToInt().coerceIn(0, maxPage)
                        },
                        valueRange = 0f..maxPage.toFloat(),
                        modifier = Modifier.weight(1f).height(28.dp)
                    )
                    Text("下一章", fontSize = 11.sp, color = Color(0xFFD8D0C8),
                        modifier = Modifier.clickable { go(1) })
                }
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth()) {
                    ChromeEntry("☰", "目录", Modifier.weight(1f)) { showToc = true }
                    ChromeEntry(
                        if (cfg.background == "night") "☀" else "☾",
                        if (cfg.background == "night") "日间" else "夜间",
                        Modifier.weight(1f)
                    ) {
                        cfg = cfg.copy(background = if (cfg.background == "night") "paper" else "night")
                        state.store.saveReadConfig(cfg)
                    }
                    ChromeEntry("◎", "设置", Modifier.weight(1f)) {
                        stylePage = "main"; showSettings = true
                    }
                }
                Spacer(Modifier.height(2.dp))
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

    // 字体导入：复制到私有目录，不预置任何非自由字体
    val fontLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        try {
            val dir = File(ctx.filesDir, "fonts").apply { mkdirs() }
            val dst = File(dir, "custom_${System.currentTimeMillis()}.ttf")
            ctx.contentResolver.openInputStream(uri)?.use { i ->
                dst.outputStream().use { o -> i.copyTo(o) }
            }
            cfg = cfg.copy(fontPath = dst.absolutePath)
            state.store.saveReadConfig(cfg)
            state.message = "字体已导入，正文正在按新字体重排"
        } catch (e: Exception) {
            state.message = "字体导入失败：${e.message}"
        }
    }

    if (showSettings) {
        ModalBottomSheet(onDismissRequest = { showSettings = false }) {
            Column(
                Modifier.fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (stylePage != "main") {
                        TextButton(onClick = { stylePage = "main" }) { Text("‹ 返回", fontSize = 12.sp) }
                    }
                    Text(
                        when (stylePage) {
                            "spacing" -> "间距设置"
                            "font" -> "字体"
                            "more" -> "更多设置"
                            else -> "阅读设置"
                        },
                        fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { showSettings = false }) { Text("完成", fontSize = 12.sp) }
                }
                Spacer(Modifier.height(10.dp))

                when (stylePage) {
                    "spacing" -> {
                        SettingSlider("行距", cfg.lineSpacing, 1.2f..2.4f,
                            "%.1f".format(cfg.lineSpacing)) { v ->
                            cfg = cfg.copy(lineSpacing = v); state.store.saveReadConfig(cfg)
                        }
                        SettingSlider("段距", cfg.paragraphSpacing, 0f..32f,
                            "${cfg.paragraphSpacing.toInt()}dp") { v ->
                            cfg = cfg.copy(paragraphSpacing = v); state.store.saveReadConfig(cfg)
                        }
                        SettingSlider("字距", cfg.letterSpacing, 0f..3f,
                            "%.1f".format(cfg.letterSpacing)) { v ->
                            cfg = cfg.copy(letterSpacing = v); state.store.saveReadConfig(cfg)
                        }
                        SettingSlider("页边距", cfg.pageMargin, 8f..48f,
                            "${cfg.pageMargin.toInt()}dp") { v ->
                            cfg = cfg.copy(pageMargin = v); state.store.saveReadConfig(cfg)
                        }
                        SettingSlider("首行缩进", cfg.firstLineIndent, 0f..4f,
                            "${cfg.firstLineIndent.toInt()} 格") { v ->
                            cfg = cfg.copy(firstLineIndent = v); state.store.saveReadConfig(cfg)
                        }
                        SettingSwitch("两端对齐", cfg.justify) { v ->
                            cfg = cfg.copy(justify = v); state.store.saveReadConfig(cfg)
                        }
                        SettingSwitch("简体转繁体", cfg.traditional) { v ->
                            cfg = cfg.copy(traditional = v); state.store.saveReadConfig(cfg)
                        }
                        Text("以上五项会触发整章重排；颜色与亮度不会。",
                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    "font" -> {
                        SettingRow("系统默认字体", cfg.fontPath.isBlank()) {
                            cfg = cfg.copy(fontPath = ""); state.store.saveReadConfig(cfg)
                            state.message = "已切回系统字体"
                        }
                        SettingRow("导入 TTF / OTF 字体", false) {
                            fontLauncher.launch(arrayOf("font/ttf", "font/otf", "application/octet-stream", "*/*"))
                        }
                        if (cfg.fontPath.isNotBlank()) {
                            Text("当前：${File(cfg.fontPath).name}", fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("字体替换会改变字符宽度并触发全量重排。缺失 CJK 字形时由系统字体回退，"
                            + "不同机型断行可能不同；字体许可证由导入者自行负责，应用不预置字体。",
                            fontSize = 11.sp, lineHeight = 18.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    "more" -> {
                        Text("阅读辅助", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        SettingSwitch("屏幕常亮", screenOn) { screenOn = it }
                        Text("音量键翻页已全局开启（上键上一页 / 下键下一页）", fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("自动阅读速度", fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(18_000L to "慢", 12_000L to "中", 8_000L to "快").forEach { (ms, label) ->
                                FilterChip(selected = autoReadSpeedMs == ms,
                                    onClick = { autoReadSpeedMs = ms },
                                    label = { Text(label, fontSize = 11.sp) })
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text("本书工具", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        SettingRow("写笔记 / 书摘", false) { showNote = true; showSettings = false }
                        SettingRow("AI 伴读（需自带端点）", false) { showCompanion = true; showSettings = false }
                        SettingRow("平行阅读分屏", false) { showParallel = true; showSettings = false }
                        SettingRow("换源（保留进度）", false) { showSwitch = true; showSettings = false }
                        SettingRow("添加书签", false) {
                            val b = state.store.bookmarks().toMutableList()
                            b.add(com.yuanbao.reader.model.Bookmark(
                                bookId = book.id, chapterIndex = chapterIndex, offset = pageIndex))
                            state.store.saveBookmarks(b)
                            state.message = "已添加书签"
                        }
                        SettingRow("整书离线预取", false) {
                            scope.launch {
                                val n = Prefetcher(state.store, state.engine, cache)
                                    .prefetch(book, chapters, ahead = 999)
                                state.message = "已补齐 $n 章离线正文"
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text("排版自检", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text("本章 $renderedChars / $sourceChars 字 · " +
                            if (renderedChars == sourceChars) "守恒通过" else "守恒告警",
                            fontSize = 11.sp,
                            color = if (renderedChars == sourceChars)
                                MaterialTheme.colorScheme.onSurfaceVariant else Color(0xFFB3261E))
                        Text("当前为全局阅读配置（新书继承）。单本覆盖暂未实现。",
                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    else -> {
                        // —— 首屏 6 项：主流阅读器跨阵营基线 ——
                        Text("亮度", fontSize = 12.sp)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("☾", fontSize = 16.sp)
                            Slider(
                                value = if (brightness < 0f) 0.6f else brightness,
                                onValueChange = { brightness = it },
                                valueRange = 0.02f..1f,
                                modifier = Modifier.weight(1f).height(30.dp)
                            )
                            TextButton(onClick = { brightness = -1f }) { Text("跟随", fontSize = 11.sp) }
                        }
                        SettingSwitch("护眼模式（降低对比）", eyeCare) { eyeCare = it }
                        Spacer(Modifier.height(6.dp))

                        Text("阅读风格预设", fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ReadConfig.presets.forEach { (label, preset) ->
                                FilterChip(
                                    selected = cfg.fontSize == preset.fontSize &&
                                        cfg.lineSpacing == preset.lineSpacing,
                                    onClick = {
                                        cfg = preset; state.store.saveReadConfig(preset)
                                    },
                                    label = { Text(label, fontSize = 11.sp) }
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))

                        Text("字号", fontSize = 12.sp)
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StylePill("A⁻", Modifier.weight(1f)) {
                                cfg = cfg.copy(fontSize = (cfg.fontSize - 1f).coerceIn(14f, 34f))
                                state.store.saveReadConfig(cfg)
                            }
                            Text("${cfg.fontSize.toInt()}", fontSize = 16.sp,
                                modifier = Modifier.widthIn(min = 40.dp),
                                textAlign = TextAlign.Center)
                            StylePill("A⁺", Modifier.weight(1f)) {
                                cfg = cfg.copy(fontSize = (cfg.fontSize + 1f).coerceIn(14f, 34f))
                                state.store.saveReadConfig(cfg)
                            }
                        }
                        Spacer(Modifier.height(10.dp))

                        SettingRow("字体 · " + if (cfg.fontPath.isBlank()) "系统字体" else File(cfg.fontPath).name,
                            false) { stylePage = "font" }

                        Text("颜色", fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            listOf(
                                "paper" to Color(0xFFFAF6F2),
                                "sepia" to Color(0xFFF3E7CE),
                                "green" to Color(0xFFE3EFE0),
                                "mist" to Color(0xFFE8EEF6),
                                "night" to Color(0xFF111418),
                                "ink" to Color(0xFF0B0B0C)
                            ).forEach { (k, c) ->
                                Box(
                                    Modifier.size(34.dp).clip(CircleShape)
                                        .background(c)
                                        .border(
                                            width = if (cfg.background == k) 2.dp else 1.dp,
                                            color = if (cfg.background == k)
                                                MaterialTheme.colorScheme.primary
                                            else Color(0x33000000),
                                            shape = CircleShape
                                        )
                                        .clickable {
                                            cfg = cfg.copy(background = k)
                                            state.store.saveReadConfig(cfg)
                                        }
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))

                        Text("背景纹理", fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(0 to "素纸", 1 to "纸纹", 2 to "竹影").forEach { (id, label) ->
                                val sel = textureId == id
                                Box(
                                    Modifier.weight(1f).height(40.dp)
                                        .clip(ShapeTokens.Small)
                                        .background(textureBrush(id))
                                        .border(
                                            if (sel) 2.dp else 1.dp,
                                            if (sel) MaterialTheme.colorScheme.primary
                                            else Color(0x22000000),
                                            ShapeTokens.Small
                                        )
                                        .clickable { textureId = id },
                                    contentAlignment = Alignment.Center
                                ) { Text(label, fontSize = 10.sp) }
                            }
                        }
                        Spacer(Modifier.height(10.dp))

                        Text("翻页", fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                "cover" to "覆盖", "slide" to "平移",
                                "scroll" to "上下", "curtain" to "仿真", "none" to "无动画"
                            ).forEach { (k, label) ->
                                FilterChip(selected = cfg.pageAnim == k,
                                    onClick = {
                                        cfg = cfg.copy(pageAnim = k)
                                        state.store.saveReadConfig(cfg)
                                    },
                                    label = { Text(label, fontSize = 11.sp) })
                            }
                        }
                        Spacer(Modifier.height(12.dp))

                        SettingRow("间距设置 ›", false) { stylePage = "spacing" }
                        SettingRow("更多设置 ›", false) { stylePage = "more" }
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = { autoRead = !autoRead; showSettings = false },
                            modifier = Modifier.fillMaxWidth(),
                            shape = ShapeTokens.Medium
                        ) {
                            Text(if (autoRead) "▮▮ 停止自动阅读" else "▷ 开启自动阅读")
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("设置即时生效；字号/字体/间距变化会触发整章重排，颜色与亮度不会。",
                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showToc) {
        ModalBottomSheet(onDismissRequest = { showToc = false; tocReverse = false }) {
            val listState = androidx.compose.foundation.lazy.rememberLazyListState()
            // 正序打开时定位到当前章；切换顺序时不主动滚动，保持进度百分比而非章节位置
            LaunchedEffect(Unit) {
                if (!tocReverse) listState.scrollToItem(chapterIndex.coerceAtLeast(0))
            }
            Column(
                Modifier.fillMaxHeight(0.86f).padding(16.dp).navigationBarsPadding()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("目录 · ${chapters.size} 章", fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    FilterChip(selected = tocReverse,
                        onClick = { tocReverse = !tocReverse },
                        label = { Text(if (tocReverse) "倒序" else "正序", fontSize = 11.sp) })
                    Spacer(Modifier.width(6.dp))
                    TextButton(onClick = {
                        scope.launch { listState.animateScrollToItem(chapterIndex.coerceAtLeast(0)) }
                    }) { Text("回到当前章", fontSize = 11.sp) }
                }
                Text("倒序仅本次打开有效，不会保存", fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                val ordered = if (tocReverse) chapters.asReversed() else chapters
                LazyColumn(state = listState, modifier = Modifier.weight(1f)) {
                    items(ordered, key = { it.index }) { ch ->
                        val current = ch.index == chapterIndex
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(ShapeTokens.Small)
                                .background(
                                    if (current) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                                    else Color.Transparent
                                )
                                .clickable {
                                    chapterIndex = ch.index; pageIndex = 0
                                    showToc = false; tocReverse = false
                                }
                                .padding(horizontal = 10.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${ch.index + 1}.", fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(38.dp))
                            Text(ch.title, fontSize = 13.sp, maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                                color = if (current) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface)
                            if (current) {
                                val pct = if (realPageCount <= 1) 0
                                else (pageIndex * 100 / realPageCount).coerceIn(0, 100)
                                Text("读到 $pct%", fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.primary)
                            }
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
