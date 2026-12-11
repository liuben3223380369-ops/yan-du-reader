@file:OptIn(ExperimentalMaterial3Api::class)

package com.yuanbao.reader.ui

import android.graphics.Bitmap
import android.media.MediaPlayer
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuanbao.reader.ai.CompanionClient
import com.yuanbao.reader.ai.CompanionSettings
import com.yuanbao.reader.cache.CacheManager
import com.yuanbao.reader.format.CbzBook
import com.yuanbao.reader.format.PdfBook
import com.yuanbao.reader.model.Book
import com.yuanbao.reader.model.Chapter
import com.yuanbao.reader.store.Store
import com.yuanbao.reader.tts.HttpTtsEngine
import com.yuanbao.reader.tts.TtsController
import com.yuanbao.reader.tts.TtsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** PDF / CBZ 图片页：按页渲染，与文本页共用同一套翻页手势。 */
@Composable
fun MediaPageView(bitmap: Bitmap?, title: String, page: Int, total: Int) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = title,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(12.dp)
            )
        } else {
            CircularProgressIndicator()
        }
        Text("$title · ${page + 1}/$total", fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp))
    }
}

/** PDF / CBZ / 固定版式 EPUB 当前页位图，按需加载并复用 PdfRenderer 实例。 */
@Composable
fun rememberMediaBitmap(
    book: Book,
    index: Int,
    chapters: List<Chapter> = emptyList()
): State<Bitmap?> {
    val ctx = LocalContext.current
    val pdf = remember(book.id) {
        if (book.format == "pdf" && book.filePath.isNotBlank())
            PdfBook.open(ctx, File(book.filePath)) else null
    }
    DisposableEffect(book.id) { onDispose { pdf?.close() } }
    val bmp = remember(book.id, index) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(book.id, index) {
        bmp.value = withContext(Dispatchers.IO) {
            val o = (ctx.applicationContext as com.yuanbao.reader.ReaderApp)
                .container.store.raw("pdf.json")
            val opts = com.yuanbao.reader.format.EnhanceOptions(
                autoCrop = o.optBoolean("autoCrop", false),
                grayscale = o.optBoolean("grayscale", false),
                contrast = o.optBoolean("contrast", false),
                rotateDeg = o.optInt("rotateDeg", 0),
                spread = o.optBoolean("spread", false)
            )
            val enhance: (Bitmap?) -> Bitmap? = { src ->
                if (src == null) null
                else com.yuanbao.reader.format.PdfEnhancer.process(src, opts)
            }
            when (book.format) {
                "pdf" -> {
                    if (opts.spread) {
                        val base = index - (index % 2)
                        com.yuanbao.reader.format.PdfEnhancer.spread(
                            enhance(pdf?.render(base, 1400)),
                            enhance(pdf?.render(base + 1, 1400))
                        ) ?: enhance(pdf?.render(index, 1400))
                    } else enhance(pdf?.render(index, 1400))
                }
                "cbz" -> enhance(
                    if (book.filePath.isNotBlank())
                        CbzBook(File(book.filePath)).bitmap(index, 2) else null
                )
                "epub-fx" -> {
                    val path = chapters.getOrNull(index)?.url?.removePrefix("fx://")
                    if (path.isNullOrBlank()) null
                    else enhance(android.graphics.BitmapFactory.decodeFile(path))
                }
                else -> null
            }
        }
    }
    return bmp
}

/** 听书面板：本机 TTS 逐段、语速音调、定时停止；可选自托管 HttpTTS。 */
@Composable
fun ListenSheet(
    store: Store,
    book: Book,
    chapterIndex: Int,
    paragraphs: List<String>,
    onFollowSentence: (String) -> Unit = {},
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val tts = remember { TtsController(ctx) }
    var st by remember { mutableStateOf(TtsState()) }
    var currentSentence by remember { mutableStateOf("") }
    var followPage by remember { mutableStateOf(false) }
    val http = remember { store.raw("tts.json") }
    val endpoint = http.optString("endpoint")
    val apiKey = http.optString("apiKey")
    val voice = http.optString("voice")
    var httpMsg by remember { mutableStateOf("") }
    val player = remember { MediaPlayer() }

    DisposableEffect(Unit) {
        tts.onState { st = it }
        tts.onSentence { s, _, _ ->
            currentSentence = s
            if (followPage) onFollowSentence(s)
        }
        onDispose { tts.release(); try { player.release() } catch (e: Exception) { } }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(20.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("听书 · 第 ${chapterIndex + 1} 章", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(
                if (st.sentenceCount > 0)
                    "分句队列 ${st.sentenceCount} 句 · 第 ${st.sentenceIndex + 1} 句 · 本机 TTS"
                else "${paragraphs.size} 段 · 引擎 ${if (st.engine == "local") "本机 TTS" else "初始化中"}",
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    if (st.playing) tts.pause() else {
                        if (st.segmentCount == 0) tts.playStreaming(paragraphs) else tts.resume()
                    }
                }) { Text(if (st.playing) "暂停" else "播放") }
                Button(onClick = { tts.prev() }) { Text("上句") }
                FilterChip(selected = followPage, onClick = { followPage = !followPage },
                    label = { Text("跟读自动翻页", fontSize = 10.sp) })
                Button(onClick = { tts.next() }) { Text("下句") }
                TextButton(onClick = { tts.stop() }) { Text("停止") }
            }

            // 逐句高亮：当前朗读句子实时可见，可对照正文
            if (currentSentence.isNotBlank()) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                    ),
                    shape = ShapeTokens.Medium
                ) {
                    Text(currentSentence, fontSize = 13.sp, lineHeight = 20.sp,
                        modifier = Modifier.padding(12.dp))
                }
            }

            SettingSwitch("后台播放（锁屏 / 切出继续朗读 + 耳机线控）", st.background) {
                tts.setBackground(it)
            }

            Text("语速 ${"%.1f".format(st.rate)}×", fontSize = 12.sp)
            Slider(value = st.rate, valueRange = 0.5f..2.0f, onValueChange = { tts.setRate(it) })
            Text("音调 ${"%.1f".format(st.pitch)}×", fontSize = 12.sp)
            Slider(value = st.pitch, valueRange = 0.5f..2.0f, onValueChange = { tts.setPitch(it) })

            Text("定时停止", fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0, 5, 15, 30, 60).forEach { m ->
                    FilterChip(selected = false, onClick = { tts.setSleepTimer(m) },
                        label = { Text(if (m == 0) "关闭" else "$m 分", fontSize = 11.sp) })
                }
            }
            if (st.timerLeftSec > 0) Text("剩余 ${st.timerLeftSec / 60}:${
                "%02d".format(st.timerLeftSec % 60)}", fontSize = 12.sp)

            if (endpoint.isNotBlank()) {
                Divider()
                Text("自托管 HttpTTS", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Button(onClick = {
                    scope.launch {
                        httpMsg = "合成中…"
                        val text = paragraphs.firstOrNull()?.take(1200) ?: ""
                        val chunks = mutableListOf<ByteArray>()
                        HttpTtsEngine(endpoint, apiKey, voice)
                            .synthesizeStream(text, st.rate)
                            .collect { chunks.add(it) }
                        if (chunks.isEmpty()) { httpMsg = "合成失败，请检查端点"; return@launch }
                        withContext(Dispatchers.IO) {
                            try {
                                val f = File(ctx.cacheDir, "http_tts.mp3")
                                f.outputStream().use { out -> chunks.forEach { out.write(it) } }
                                player.reset(); player.setDataSource(f.absolutePath); player.prepare(); player.start()
                            } catch (e: Exception) { }
                        }
                        httpMsg = "已流式接收 ${chunks.size} 块并播放"
                    }
                }) { Text("试听首段", fontSize = 12.sp) }
                if (httpMsg.isNotBlank()) Text(httpMsg, fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** AI 伴读：摘要 / 翻译 / 人物图谱 / 词语解释 / 划线问答，端点由用户自带。 */
@Composable
fun CompanionSheet(
    store: Store,
    book: Book,
    chapterIndex: Int,
    text: String,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val cfg = remember { CompanionSettings.load(store) }
    var result by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var question by remember { mutableStateOf("") }
    var phrase by remember { mutableStateOf("") }
    val client = remember { CompanionClient() }

    suspend fun run(label: String, call: suspend () -> com.yuanbao.reader.ai.AiReply) {
        busy = true; result = "正在生成 $label…"
        val r = call()
        result = if (r.ok) "【$label】\n${r.text}" else "失败：${r.error}"
        busy = false
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(20.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("AI 伴读 · 第 ${chapterIndex + 1} 章", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(if (cfg.endpoint.isBlank()) "未配置端点：设置 → AI 伴读里填写自托管或兼容服务"
                else "端点 ${cfg.endpoint.take(48)}", fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(enabled = !busy, onClick = {
                    scope.launch { run("章节摘要") { client.summarize(cfg, text.take(6000)) } }
                }) { Text("摘要", fontSize = 11.sp) }
                Button(enabled = !busy, onClick = {
                    scope.launch { run("英译") { client.translate(cfg, text.take(2500), "英文") } }
                }) { Text("翻译", fontSize = 11.sp) }
                Button(enabled = !busy, onClick = {
                    scope.launch { run("人物图谱") { client.characters(cfg, text.take(5000)) } }
                }) { Text("人物", fontSize = 11.sp) }
                Button(enabled = !busy, onClick = {
                    scope.launch {
                        busy = true; result = "【流式摘要】\n"
                        try {
                            client.summarizeStream(cfg, text.take(6000))
                                .collect { delta -> result += delta }
                        } catch (e: Exception) {
                            result += "\n[中断：${e.message ?: "未知错误"}]"
                        }
                        busy = false
                    }
                }) { Text("流式", fontSize = 11.sp) }
            }

            OutlinedTextField(value = phrase, onValueChange = { phrase = it },
                label = { Text("解释词语") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                trailingIcon = {
                    TextButton(onClick = {
                        scope.launch { run("词语解释") { client.explain(cfg, phrase, text.take(1500)) } }
                    }) { Text("解释") }
                })
            OutlinedTextField(value = question, onValueChange = { question = it },
                label = { Text("就本段提问") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                trailingIcon = {
                    TextButton(onClick = {
                        scope.launch { run("问答") { client.ask(cfg, text.take(1500), question) } }
                    }) { Text("提问") }
                })

            if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(result, fontSize = 12.sp, lineHeight = 19.sp,
                modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()))
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** 平行阅读分屏：当前章与相邻章并排对照，大屏双栏、小屏上下对照。 */
@Composable
fun ParallelSheet(
    book: Book,
    chapters: List<Chapter>,
    cache: CacheManager,
    chapterIndex: Int,
    onJump: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    var side by remember { mutableStateOf(1) }
    val other = (chapterIndex + side).coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
    val left = remember(chapterIndex) { cache.get(book.id, chapterIndex) ?: "（本章未缓存）" }
    val right = remember(other) { cache.get(book.id, other) ?: "（该章未缓存）" }
    val wide = Adaptive.current() != WindowClass.Compact

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(16.dp)) {
            Text("平行阅读 · 对照", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = side == -1, onClick = { side = -1 }, label = { Text("上一章") })
                FilterChip(selected = side == 1, onClick = { side = 1 }, label = { Text("下一章") })
                TextButton(onClick = { onJump(other); onDismiss() }) { Text("跳到对照章") }
            }
            Spacer(Modifier.height(10.dp))
            if (wide) {
                Row(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    ParallelColumn(chapters.getOrNull(chapterIndex)?.title ?: "本章", left, Modifier.weight(1f))
                    Spacer(Modifier.width(10.dp))
                    ParallelColumn(chapters.getOrNull(other)?.title ?: "对照章", right, Modifier.weight(1f))
                }
            } else {
                Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    ParallelColumn(chapters.getOrNull(chapterIndex)?.title ?: "本章", left, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                    ParallelColumn(chapters.getOrNull(other)?.title ?: "对照章", right, Modifier.fillMaxWidth())
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ParallelColumn(title: String, text: String, modifier: Modifier) {
    Card(modifier = modifier, colors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp).verticalScroll(rememberScrollState())) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(text.replace(Regex("\u0000IMG:[^\u0000]*\u0000"), "[插图]").take(2200),
                fontSize = 12.sp, lineHeight = 19.sp)
        }
    }
}
