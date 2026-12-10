@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.yuanbao.reader.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuanbao.reader.cache.CacheManager
import com.yuanbao.reader.content.ContentPipeline
import com.yuanbao.reader.model.Book
import com.yuanbao.reader.model.Codec
import com.yuanbao.reader.model.ReadConfig
import com.yuanbao.reader.reader.Paginator
import kotlinx.coroutines.launch
import kotlin.math.abs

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
    var noteText by remember { mutableStateOf("") }
    var toolbar by remember { mutableStateOf(false) }
    val chapters = remember(book.id) { state.store.chapters(book.id) }
    val startMs = remember { System.currentTimeMillis() }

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
            val text = if (ch == null || ch.url.startsWith("local://")) ""
            else try {
                state.engine.content(ch, state.store.sources().firstOrNull { it.id == book.sourceId }, state.rules)
            } catch (e: Exception) { "" }
            val finalText = if (text.isBlank()) "本章暂无内容。\n\n可尝试换源，或在设置中配置书源；本地书籍请通过书架导入 TXT。" else text
            cache.put(book.id, chapterIndex, finalText)
            contentText = finalText
        }
        loading = false
        state.store.saveProgress(state.store.progress(book.id).copy(chapterIndex = chapterIndex, offset = 0))
    }

    val pages = remember(contentText, cfg) {
        Paginator.paginate(ContentPipeline.paragraphs(contentText, cfg.traditional), cfg, 1000, 1600, 2.5f)
    }
    val page = pages.getOrNull(pageIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0)))
    val bg = Paper.background(cfg.background, false)
    val fg = Paper.foreground(cfg.background, false)
    val anim = animateFloatAsState(targetValue = if (cfg.pageAnim == "none") 1f else 0.86f, label = "page")

    fun go(delta: Int) {
        val next = pageIndex + delta
        when {
            next < 0 && chapterIndex > 0 -> chapterIndex--
            next < 0 -> return
            next >= pages.size && chapterIndex < chapters.size - 1 -> chapterIndex++
            next >= pages.size -> return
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
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wPx = with(LocalDensity.current) { maxWidth.toPx() }
            val hPx = with(LocalDensity.current) { maxHeight.toPx() }
            val realPages = remember(contentText, cfg, wPx, hPx) {
                Paginator.paginate(ContentPipeline.paragraphs(contentText, cfg.traditional), cfg, wPx.toInt(), hPx.toInt(), 2.5f)
            }
            val realPage = realPages.getOrNull(pageIndex.coerceIn(0, (realPages.size - 1).coerceAtLeast(0)))
            val pageAnim = animateFloatAsState(targetValue = 1f, label = "fade")

            Column(
                Modifier.fillMaxSize()
                    .padding(horizontal = cfg.pageMargin.dp, vertical = 30.dp)
                    .alpha(pageAnim.value * anim.value)
                    .graphicsLayer {
                        if (cfg.pageAnim == "slide") translationX = (1f - pageAnim.value) * 40f
                    }
            ) {
                Text(
                    chapters.getOrNull(chapterIndex)?.title ?: "正文",
                    fontSize = 12.sp, color = fg.copy(alpha = 0.55f),
                    modifier = Modifier.padding(bottom = 16.dp)
                )
                if (loading) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = fg)
                    }
                } else {
                    Text(
                        realPage?.text ?: page?.text ?: "暂无内容",
                        fontSize = cfg.fontSize.sp,
                        lineHeight = (cfg.fontSize * cfg.lineSpacing).sp,
                        letterSpacing = cfg.letterSpacing.sp,
                        color = fg,
                        textAlign = if (cfg.justify) TextAlign.Justify else TextAlign.Start,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth()) {
                    Text(book.name, fontSize = 10.sp, color = fg.copy(alpha = 0.4f))
                    Spacer(Modifier.weight(1f))
                    Text("${pageIndex + 1}/${realPages.size.coerceAtLeast(1)}",
                        fontSize = 10.sp, color = fg.copy(alpha = 0.4f))
                }
            }
        }

        if (toolbar) {
            TopAppBar(
                title = { Text(book.name, fontSize = 15.sp, color = Color.White) },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回", color = Color.White) } },
                actions = {
                    TextButton(onClick = { showToc = true }) { Text("目录", color = Color.White, fontSize = 12.sp) }
                    TextButton(onClick = { showSettings = true }) { Text("排版", color = Color.White, fontSize = 12.sp) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xCC1E1A17))
            )
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Color(0xCC1E1A17)).padding(8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                TextButton(onClick = { if (chapterIndex > 0) chapterIndex-- }) { Text("上一章", color = Color.White, fontSize = 12.sp) }
                TextButton(onClick = { showSwitch = true }) { Text("换源", color = Color.White, fontSize = 12.sp) }
                TextButton(onClick = { showNote = true }) { Text("笔记", color = Color.White, fontSize = 12.sp) }
                TextButton(onClick = {
                    val b = state.store.bookmarks().toMutableList()
                    b.add(com.yuanbao.reader.model.Bookmark(bookId = book.id, chapterIndex = chapterIndex, offset = pageIndex))
                    state.store.saveBookmarks(b); state.message = "已添加书签"
                }) { Text("书签", color = Color.White, fontSize = 12.sp) }
                TextButton(onClick = { if (chapterIndex < chapters.size - 1) chapterIndex++ }) { Text("下一章", color = Color.White, fontSize = 12.sp) }
            }
        }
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
                            if (candidate.isEmpty()) { state.message = "该源未取到目录，请换一个" ; return@launch }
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
                        quote = (page?.text ?: "").take(60), text = noteText))
                    state.store.saveNotes(n); noteText = ""; showNote = false
                    state.message = "笔记已保存"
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
