@file:OptIn(ExperimentalMaterial3Api::class)

package com.yuanbao.reader.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuanbao.reader.ai.CompanionClient
import com.yuanbao.reader.ai.CompanionSettings
import com.yuanbao.reader.cache.CacheManager
import com.yuanbao.reader.core.safe
import com.yuanbao.reader.core.safeLaunch
import com.yuanbao.reader.core.safeRun
import com.yuanbao.reader.reader.Exporter
import com.yuanbao.reader.reader.Prefetcher
import com.yuanbao.reader.rss.RssFeed
import com.yuanbao.reader.store.Store
import com.yuanbao.reader.sync.SyncEngine
import kotlinx.coroutines.CoroutineScope
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 二级页内容提供者。
 *
 * v2.0：不再把 9 个分区平铺成一屏，而是由 ProfileScreen 的卡片行项指定 group，
 * 这里只渲染对应分区。所有分区共用 Cards.kt 的 SectionCard，行尾三态互斥。
 * 网络 / 文件操作统一走 core 的 safe / safeLaunch 边界，不再裸 try {} catch {}。
 */
private fun inGroup(group: String, vararg allowed: String): Boolean =
    group == "all" || allowed.contains(group)

@Composable
fun AdvancedSections(
    state: ReaderState,
    scope: CoroutineScope,
    onAppearanceChanged: () -> Unit,
    group: String = "all"
) {
    val ctx = LocalContext.current
    val store = state.store
    var tick by remember { mutableStateOf(0) }

    val backupOut = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> uri?.let { writeUri(ctx, it, store.exportBackup().toString()) } }
    val backupIn = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            val txt = safe("BackupRead", "") {
                ctx.contentResolver.openInputStream(it)?.use { s ->
                    s.readBytes().toString(Charsets.UTF_8)
                } ?: ""
            }
            val n = safe("BackupImport", 0) { store.importBackup(JSONObject(txt)) }
            state.refresh(); state.message = "已恢复 $n 份数据文件"
        }
    }
    val txtOut = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri -> uri?.let { u ->
        scope.safeLaunch("ExportTxt") { exportBook(ctx, store, state, u, "txt") }
    } }
    val epubOut = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/epub+zip")
    ) { uri -> uri?.let { u ->
        scope.safeLaunch("ExportEpub") { exportBook(ctx, store, state, u, "epub") }
    } }
    val cardOut = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        uri?.let {
            val note = store.notes().lastOrNull()
            val book = store.books().firstOrNull { b -> b.id == note?.bookId }
            val tmp = File(ctx.cacheDir, "excerpt.png")
            val ok = safe("ExcerptCard", false) {
                ExcerptCard.render(store, book?.name ?: "砚读",
                    note?.quote ?: "书页留白处，正好写下一点想法。", note?.text ?: "", tmp)
            }
            if (ok) {
                safeRun("ExcerptWrite") {
                    ctx.contentResolver.openOutputStream(it)?.use { o ->
                        tmp.inputStream().use { i -> i.copyTo(o) }
                    }
                }
                state.message = "书摘卡已导出"
            } else state.message = "书摘卡生成失败"
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (inGroup(group, "appearance", "advanced")) {
            SectionCard("本地档案 · 多用户") {
                val profiles = remember(tick) { store.profiles() }
                val cur = remember(tick) { store.currentProfile() }
                Text("当前：$cur", fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    profiles.forEach { p ->
                        FilterChip(selected = p == cur, onClick = {
                            store.switchProfile(p); state.refresh(); tick++
                            state.message = "已切换到「$p」，书架与进度互相独立"
                        }, label = { Text(p.take(8), fontSize = 11.sp) })
                    }
                }
                var newName by remember { mutableStateOf("") }
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    OutlinedTextField(value = newName, onValueChange = { newName = it },
                        label = { Text("新档案名") }, singleLine = true,
                        modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(6.dp))
                    Button(onClick = {
                        if (newName.isNotBlank()) {
                            val id = store.createProfile(newName); store.switchProfile(id)
                            state.refresh(); tick++; newName = ""
                            state.message = "已创建并切换到新档案"
                        }
                    }) { Text("新建") }
                }
            }
        }

        if (inGroup(group, "appearance")) {
            SectionCard("主题商店 · 本地主题包") {
                val cur = remember(tick) { ThemeStore.load(store) }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ThemeStore.packs.forEach { p ->
                        FilterChip(selected = cur == p.id, onClick = {
                            ThemeStore.save(store, p.id); tick++; onAppearanceChanged()
                            state.message = "已应用「${p.name}」"
                        }, label = { Text(p.name, fontSize = 11.sp) })
                    }
                }
                Text(ThemeStore.of(cur).desc, fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        if (inGroup(group, "advanced")) {
            SectionCard("AI 伴读 · 自带端点") {
                var cfg by remember(tick) { mutableStateOf(CompanionSettings.load(store)) }
                OutlinedTextField(value = cfg.endpoint, onValueChange = { cfg = cfg.copy(endpoint = it) },
                    label = { Text("OpenAI 兼容 /chat/completions 地址") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = cfg.model, onValueChange = { cfg = cfg.copy(model = it) },
                    label = { Text("模型名") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = cfg.apiKey, onValueChange = { cfg = cfg.copy(apiKey = it) },
                    label = { Text("API Key（可选，自托管可留空）") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                Row {
                    Button(onClick = {
                        CompanionSettings.save(store, cfg)
                        state.message = "AI 配置已保存在本机"
                    }) { Text("保存") }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = {
                        scope.safeLaunch("AiProbe") {
                            val r = CompanionClient().chat(cfg, "回复 OK 两个字符即可。", "OK")
                            state.message = if (r.ok) "端点连通：${r.text.take(40)}"
                            else "连接失败：${r.error}"
                        }
                    }) { Text("测试") }
                }
                Text("摘要 / 翻译 / 人物图谱 / 划线问答在阅读页「伴读」里使用；不预置任何服务与模型。",
                    fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            SectionCard("听书 · HttpTTS 与定时停止") {
                val o = remember(tick) { store.raw("tts.json") }
                var endpoint by remember(tick) { mutableStateOf(o.optString("endpoint")) }
                var key by remember(tick) { mutableStateOf(o.optString("apiKey")) }
                var voice by remember(tick) { mutableStateOf(o.optString("voice")) }
                OutlinedTextField(value = endpoint, onValueChange = { endpoint = it },
                    label = { Text("自托管朗读服务地址（留空用本机 TTS）") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = voice, onValueChange = { voice = it },
                    label = { Text("音色") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = key, onValueChange = { key = it },
                    label = { Text("Token（可选）") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                Button(onClick = {
                    store.saveRaw("tts.json", JSONObject().apply {
                        put("endpoint", endpoint); put("apiKey", key); put("voice", voice)
                    }); tick++; state.message = "听书配置已保存"
                }) { Text("保存") }
            }

            SectionCard("番外订阅 · RSS / Atom") {
                val o = remember(tick) { store.raw("feeds.json") }
                val feeds = remember(tick) {
                    val a = o.optJSONArray("feeds") ?: JSONArray()
                    (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("url") }
                        .filter { it.isNotBlank() }
                }
                var newUrl by remember { mutableStateOf("") }
                var preview by remember { mutableStateOf("") }
                feeds.forEach { u ->
                    Text("• $u", fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                OutlinedTextField(value = newUrl, onValueChange = { newUrl = it },
                    label = { Text("订阅地址") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                Row {
                    Button(onClick = {
                        if (newUrl.isNotBlank()) {
                            val arr = JSONArray()
                            (feeds + newUrl.trim()).forEach { arr.put(JSONObject().put("url", it)) }
                            store.saveRaw("feeds.json", JSONObject().put("feeds", arr))
                            newUrl = ""; tick++; state.message = "订阅已添加"
                        }
                    }) { Text("添加") }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = {
                        scope.safeLaunch("RssRefresh") {
                            val sb = StringBuilder()
                            feeds.take(3).forEach { u ->
                                val f = RssFeed.fetch(u)
                                sb.append("【${f.title.ifBlank { u }}】\n")
                                f.items.take(3).forEach { sb.append("· ${it.title}\n") }
                            }
                            preview = sb.toString().ifBlank { "没有拉到条目，请检查地址" }
                        }
                    }) { Text("刷新") }
                }
                if (preview.isNotBlank()) Text(preview, fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        if (inGroup(group, "sync", "backup")) {
            SectionCard("备份 · 迁移 · 全量同步") {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = { backupOut.launch("yandu-backup.json") }) {
                        Text("导出整库", fontSize = 11.sp)
                    }
                    Button(onClick = { backupIn.launch(arrayOf("application/json", "*/*")) }) {
                        Text("导入恢复", fontSize = 11.sp)
                    }
                }
                Spacer(Modifier.height(6.dp))
                TextButton(onClick = {
                    scope.safeLaunch("FullSync") {
                        state.message = SyncEngine.fullSync(store, store.syncTargets())
                    }
                }) { Text("按逻辑时钟合并全部同步目标", fontSize = 12.sp) }
            }
        }

        if (inGroup(group, "cache", "content")) {
            SectionCard("离线 · 预取与导出") {
                val book = state.books.firstOrNull()
                Text("目标：${book?.name ?: "书架为空"}", fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                var busy by remember { mutableStateOf(false) }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(enabled = book != null && !busy, onClick = {
                        scope.safeLaunch("Prefetch", onError = { busy = false }) {
                            busy = true
                            val chapters = store.chapters(book!!.id)
                            val n = Prefetcher(store, state.engine, CacheManager(ctx))
                                .prefetch(book, chapters, ahead = 999)
                            busy = false
                            state.message = "已补齐 $n 章离线正文（可中断后续传）"
                        }
                    }) { Text(if (busy) "预取中" else "整书预取", fontSize = 11.sp) }
                    Button(enabled = book != null,
                        onClick = { txtOut.launch("${book?.name ?: "book"}.txt") }) {
                        Text("导出 TXT", fontSize = 11.sp)
                    }
                    Button(enabled = book != null,
                        onClick = { epubOut.launch("${book?.name ?: "book"}.epub") }) {
                        Text("导出 EPUB", fontSize = 11.sp)
                    }
                }
            }
        }

        if (inGroup(group, "content")) {
            SectionCard("书摘卡与桌面小组件") {
                TextButton(onClick = { cardOut.launch("yandu-excerpt.png") }) {
                    Text("把最近一条笔记导出为 1080×1440 书摘卡", fontSize = 12.sp)
                }
                Text("长按桌面 → 小组件 → 砚读，可看今日阅读分钟、在读书名与笔记数。",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        if (inGroup(group, "about", "appearance")) {
            SectionCard("无障碍与体验") {
                var a by remember(tick) { mutableStateOf(A11y.load(store)) }
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("高对比", modifier = Modifier.weight(1f), fontSize = 12.sp)
                    Switch(checked = a.highContrast, onCheckedChange = {
                        a = a.copy(highContrast = it); A11y.save(store, a); onAppearanceChanged()
                    })
                }
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("减少动效", modifier = Modifier.weight(1f), fontSize = 12.sp)
                    Switch(checked = a.reduceMotion, onCheckedChange = {
                        a = a.copy(reduceMotion = it); A11y.save(store, a)
                    })
                }
                Text("界面字号 ${"%.2f".format(a.fontScale)}×", fontSize = 12.sp)
                Slider(value = a.fontScale, valueRange = 0.85f..1.5f, onValueChange = {
                    a = a.copy(fontScale = it); A11y.save(store, a)
                })
                Text("字号同时受阅读页排版滑块与系统字体设置影响。", fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun writeUri(ctx: Context, uri: Uri, text: String) = safeRun("WriteUri") {
    ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
}

private suspend fun exportBook(
    ctx: Context, store: Store, state: ReaderState, uri: Uri, format: String
) {
    val book = state.books.firstOrNull() ?: return
    val tmp = File(ctx.cacheDir, "export_${System.currentTimeMillis()}.$format")
    val ok = safe("ExportRender", false) {
        Exporter.export(tmp, book, store.chapters(book.id), CacheManager(ctx), format)
    }
    if (ok) {
        val written = safe("ExportWrite", false) {
            ctx.contentResolver.openOutputStream(uri)?.use { o ->
                tmp.inputStream().use { i -> i.copyTo(o) }
            }
            true
        }
        state.message = if (written) "已导出 ${book.name} 为 ${format.uppercase()}"
        else "导出失败：无法写入目标文件"
    } else state.message = "导出失败，缓存正文为空"
}
