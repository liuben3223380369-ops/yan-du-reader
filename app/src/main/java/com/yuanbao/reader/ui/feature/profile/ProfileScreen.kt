@file:OptIn(ExperimentalMaterial3Api::class)

package com.yuanbao.reader.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuanbao.reader.core.safe
import com.yuanbao.reader.core.safeRun
import com.yuanbao.reader.model.ReadConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.File

/**
 * 分级分类卡片式「我的」。
 *
 * 之前 SettingsScreen + AdvancedSections 把 20+ 项平铺在同一屏，
 * 用户明确批评「所有功能界面硬挤在一个屏幕里」。现在改为：
 *   一级 tab「我的」→ 分区卡片 → 行项 → 二级 sheet。
 * 每条行尾只出现 开关 / 状态摘要 / 跳转箭头 三者之一（番茄调研结论③）。
 * 面板常留 7 组，其余下沉二级页，比例约 1:2（结论②）。
 */
enum class ProfilePage(val title: String, val group: String) {
    Appearance("外观与主题", "appearance"),
    Reading("阅读偏好", "reading"),
    Fonts("字体管理", "fonts"),
    Content("本地导入", "content"),
    Sources("书源管理", "sources"),
    Cache("离线与缓存", "cache"),
    Scan("扫描件增强", "scan"),
    Sync("同步目标", "sync"),
    Backup("备份与迁移", "backup"),
    Advanced("进阶能力", "advanced"),
    About("关于与诊断", "about")
}

@Composable
fun ProfileScreen(
    state: ReaderState,
    scope: CoroutineScope,
    dark: Boolean,
    onDarkChange: (Boolean) -> Unit,
    onAppearanceChanged: () -> Unit,
    onOpenStats: () -> Unit = {},
    onOpenBook: (com.yuanbao.reader.model.Book) -> Unit = {}
) {
    val ctx = LocalContext.current
    var page by remember { mutableStateOf<ProfilePage?>(null) }
    // 独立工具面板，避免与二级 sheet 嵌套
    var toolSheet by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    val cfg = state.config
    val sourcesCount = state.sources.count { it.enabled }
    val targetCount = state.targets.size
    val bookCount = state.books.size

    val importBook = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? -> uri?.let { state.importLocal(ctx, it) } }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item { ProfileHeaderCard(ctx, state, tick) { tick++ } }
        item { ComplianceBanner(compact = true) }

        item {
            CategoryCard("阅读外观", "改动即时生效，写入全局默认配置") {
                ProfileRow("主题包", "4 套本地主题", RowTail.Chevron) {
                    page = ProfilePage.Appearance
                }
                ProfileRow("夜间模式", null, RowTail.Switch,
                    checked = dark, onCheckedChange = { onDarkChange(it) })
                ProfileRow("阅读偏好", "字号 ${cfg.fontSize.toInt()}sp · 行距 ${"%.1f".format(cfg.lineSpacing)}",
                    RowTail.Chevron) { page = ProfilePage.Reading }
                ProfileRow("字体管理", if (cfg.fontPath.isBlank()) "系统字体" else File(cfg.fontPath).name,
                    RowTail.Chevron) { page = ProfilePage.Fonts }
            }
        }

        item {
            CategoryCard("内容与书源", "应用不预置任何书籍与书源") {
                ProfileRow("导入本地书籍", "TXT / EPUB / PDF / CBZ", RowTail.Chevron) {
                    importBook.launch(arrayOf("text/plain", "application/epub+zip", "*/*"))
                }
                ProfileRow("书源管理", "已启用 $sourcesCount 个", RowTail.Chevron) {
                    page = ProfilePage.Sources
                }
                ProfileRow("从链接导入书源", "https 直链 / legado:// / JSON", RowTail.Chevron) {
                    page = null; toolSheet = "import"
                }
                ProfileRow("书源体检", "在你自己的网络里跑四级探测", RowTail.Chevron) {
                    page = null; toolSheet = "probe"
                }
                ProfileRow("公版书库", "公共领域 OPDS 目录 · 默认关闭", RowTail.Chevron) {
                    page = null; toolSheet = "library"
                }
                ProfileRow("自有凭证 / Cookie", "Keystore 加密 · 按域名隔离", RowTail.Chevron) {
                    page = null; toolSheet = "credentials"
                }
                ProfileRow("书源评分与订阅", "本机评分 · 地址全部由你添加", RowTail.Chevron) {
                    page = null; toolSheet = "market"
                }
                ProfileRow("扫描 OCR 文本层", "自带推理端点 · 可选实测", RowTail.Chevron) {
                    page = null; toolSheet = "ocr"
                }
                ProfileRow("替换与净化规则", "${state.rules.size} 条", RowTail.Summary)
                ProfileRow("阅读统计", "时长 / 热力图 / 连续阅读", RowTail.Chevron) { onOpenStats() }
                ProfileRow("离线与缓存", "$bookCount 册在架", RowTail.Chevron) {
                    page = ProfilePage.Cache
                }
                ProfileRow("扫描件增强", "裁白边 / 对比度 / 旋转 / 双页", RowTail.Chevron) {
                    page = ProfilePage.Scan
                }
            }
        }

        item {
            CategoryCard("同步与备份", "WebDAV / OPDS / Kavita / Komga / Calibre-Web") {
                val conflicts = remember(tick) {
                    com.yuanbao.reader.sync.ConflictResolver.count(state.store)
                }
                ProfileRow("同步目标", "$targetCount 个已配置", RowTail.Chevron) {
                    page = ProfilePage.Sync
                }
                ProfileRow("冲突记录", if (conflicts > 0) "$conflicts 条待裁决" else "无冲突",
                    RowTail.Chevron) { page = ProfilePage.Sync }
                ProfileRow("整库备份与迁移", "书架 / 书源 / 笔记 / 进度", RowTail.Chevron) {
                    page = ProfilePage.Backup
                }
                ProfileRow("端到端同步加密", "PBKDF2 + AES-256-GCM", RowTail.Chevron) {
                    page = null; toolSheet = "e2ee"
                }
            }
        }

        item {
            CategoryCard("进阶能力", "按需启用，不默认占用资源") {
                ProfileRow("AI 伴读 · 听书 · RSS", "需自带端点", RowTail.Chevron) {
                    page = ProfilePage.Advanced
                }
                ProfileRow("本机 / 自托管模型", "自带权重路径与端点", RowTail.Chevron) {
                    page = null; toolSheet = "localmodel"
                }
                ProfileRow("多用户本地档案", state.store.currentProfile(), RowTail.Chevron) {
                    page = ProfilePage.Appearance
                }
                ProfileRow("无障碍与减少动效", "高对比 / 字号缩放", RowTail.Chevron) {
                    page = ProfilePage.About
                }
            }
        }

        item {
            CategoryCard("关于与诊断", "开发态信息统一收口，不再出现在主界面") {
                ProfileRow("版本", "砚读 ${com.yuanbao.reader.BuildConfig.VERSION_NAME}", RowTail.Summary)
                ProfileRow("⚠ 合规与免责（必读）", "仅限你有权使用的内容 · 红色声明",
                    RowTail.Chevron) {
                    page = null; toolSheet = "disclaimer"
                }
                ProfileRow("主题色板", "自定义配色导入 / 导出", RowTail.Chevron) {
                    page = null; toolSheet = "themeio"
                }
                ProfileRow("排版守恒诊断", "TextMeasurer 同引擎 · 严格连续切片", RowTail.Chevron) {
                    page = ProfilePage.About
                }
                ProfileRow("合规与许可证", "空壳 · 不预置内容 · 自由字体", RowTail.Chevron) {
                    page = ProfilePage.About
                }
            }
        }
    }

    when (toolSheet) {
        "probe" -> SourceProbeSheet(state, scope, onDismiss = { toolSheet = null })
        "library" -> PublicLibrarySheet(state, scope, onOpenBook = onOpenBook,
            onDismiss = { toolSheet = null })
        "import" -> SourceImportDialog(state, scope, onDismiss = { toolSheet = null })
        "credentials" -> CredentialsSheet(state, onDismiss = { toolSheet = null })
        "ocr" -> OcrSheet(state, scope, onDismiss = { toolSheet = null })
        "e2ee" -> E2eeSheet(state, onDismiss = { toolSheet = null })
        "localmodel" -> LocalModelSheet(state, onDismiss = { toolSheet = null })
        "market" -> MarketSheet(state, onDismiss = { toolSheet = null })
        "themeio" -> ThemeIoSheet(state, onAppearanceChanged, onDismiss = { toolSheet = null })
        "disclaimer" -> DisclaimerSheet(state, onDismiss = { toolSheet = null })
    }

    val current = page
    if (current != null) {
        ModalBottomSheet(onDismissRequest = { page = null }) {
            Column(
                Modifier.fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(current.title, style = MaterialTheme.typography.titleLarge)
                when (current) {
                    ProfilePage.Reading -> GlobalReadConfig(state)
                    ProfilePage.Fonts -> FontSection(ctx, state)
                    ProfilePage.Sources -> SourceSection(ctx, state)
                    ProfilePage.About -> AboutSection()
                    else -> AdvancedSections(
                        state = state,
                        scope = scope,
                        onAppearanceChanged = onAppearanceChanged,
                        group = current.group
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun ProfileHeaderCard(
    ctx: Context, state: ReaderState, tick: Int, onChanged: () -> Unit
) {
    val profiles = remember(tick) { state.store.profiles() }
    val current = remember(tick) { state.store.currentProfile() }
    var newName by remember { mutableStateOf("") }
    CategoryCard("本地档案", "书架、进度与笔记按档案隔离") {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            profiles.forEach { p ->
                FilterChip(
                    selected = p == current,
                    onClick = {
                        state.store.switchProfile(p); state.refresh(); onChanged()
                        state.message = "已切换到「$p」"
                    },
                    label = { Text(p.take(8), fontSize = 11.sp) }
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            OutlinedTextField(
                value = newName, onValueChange = { newName = it },
                label = { Text("新档案名") }, singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(6.dp))
            Button(onClick = {
                if (newName.isNotBlank()) {
                    val id = state.store.createProfile(newName)
                    state.store.switchProfile(id)
                    state.refresh(); newName = ""; onChanged()
                    state.message = "已创建并切换到新档案"
                }
            }) { Text("新建") }
        }
    }
}

@Composable
private fun GlobalReadConfig(state: ReaderState) {
    var cfg by remember { mutableStateOf(state.store.readConfig()) }
    SectionCard("全局默认排版（新书继承；阅读页可临时覆盖）") {
        SettingSlider("字号", cfg.fontSize, 14f..34f, "${cfg.fontSize.toInt()}sp") { v ->
            cfg = cfg.copy(fontSize = v); state.store.saveReadConfig(cfg); state.config = cfg
        }
        SettingSlider("行距", cfg.lineSpacing, 1.2f..2.4f,
            "%.1f".format(cfg.lineSpacing)) { v ->
            cfg = cfg.copy(lineSpacing = v); state.store.saveReadConfig(cfg); state.config = cfg
        }
        SettingSlider("页边距", cfg.pageMargin, 8f..48f,
            "${cfg.pageMargin.toInt()}dp") { v ->
            cfg = cfg.copy(pageMargin = v); state.store.saveReadConfig(cfg); state.config = cfg
        }
        SettingSwitch("两端对齐", cfg.justify) { v ->
            cfg = cfg.copy(justify = v); state.store.saveReadConfig(cfg); state.config = cfg
        }
        SettingSwitch("简体转繁体", cfg.traditional) { v ->
            cfg = cfg.copy(traditional = v); state.store.saveReadConfig(cfg); state.config = cfg
        }
        Text("字号 / 字体 / 间距变化会触发整章重排；颜色与亮度不会。",
            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun FontSection(ctx: Context, state: ReaderState) {
    var cfg by remember { mutableStateOf(state.store.readConfig()) }
    val pick = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        val ok = safe("FontImport", false) {
            val dir = File(ctx.filesDir, "fonts").apply { mkdirs() }
            val dst = File(dir, "global_${System.currentTimeMillis()}.ttf")
            ctx.contentResolver.openInputStream(uri)?.use { i ->
                dst.outputStream().use { o -> i.copyTo(o) }
            }
            cfg = cfg.copy(fontPath = dst.absolutePath)
            state.store.saveReadConfig(cfg); state.config = cfg
            true
        }
        state.message = if (ok) "字体已设为全局默认" else "字体导入失败"
    }
    SectionCard("字体") {
        SettingRow("系统默认字体", cfg.fontPath.isBlank()) {
            cfg = cfg.copy(fontPath = "")
            state.store.saveReadConfig(cfg); state.config = cfg
        }
        SettingRow("导入 TTF / OTF", false) {
            pick.launch(arrayOf("font/ttf", "font/otf", "application/octet-stream", "*/*"))
        }
        Text("字体许可证由导入者负责，应用不预置任何非自由字体。缺失 CJK 字形时由系统字体回退。",
            fontSize = 11.sp, lineHeight = 18.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SourceSection(ctx: Context, state: ReaderState) {
    val scope = rememberCoroutineScope()
    val importJson = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        val text = safe("SourceImport", "") {
            ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
        }
        if (text.isNotBlank()) scope.launch { state.importFrom(text, "本地文件") }
    }
    val exportJson = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        safeRun("SourceExport") {
            ctx.contentResolver.openOutputStream(uri)?.use {
                it.write(state.exportSources().toByteArray(Charsets.UTF_8))
            }
        }
        state.message = "书源已导出"
    }
    SectionCard("书源") {
        SettingRow("从 JSON 导入书源", false) {
            importJson.launch(arrayOf("application/json", "text/plain", "*/*"))
        }
        SettingRow("导出当前书源", false) {
            exportJson.launch("yandu-sources.json")
        }
        Text("应用为本地空壳阅读器，不预置任何书源、站点规则或小说内容。",
            fontSize = 11.sp, lineHeight = 18.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AboutSection() {
    SectionCard("版本与合规") {
        DisclaimerBlock()
        Spacer(Modifier.height(10.dp))
        val ctx = LocalContext.current
        ProfileRow("版本", "砚读 ${com.yuanbao.reader.BuildConfig.VERSION_NAME} / versionCode ${com.yuanbao.reader.BuildConfig.VERSION_CODE}", RowTail.Summary)
        ProfileRow("目标平台", "Android ${android.os.Build.VERSION.RELEASE} · targetSdk ${ctx.applicationInfo.targetSdkVersion} · edge-to-edge", RowTail.Summary)
        ProfileRow("签名", "CI 支持正式私钥（提供 secrets 时），否则演示签名", RowTail.Summary)
        Text("只借鉴主流阅读器的信息架构与交互范式，不移植 GPL/AGPL 代码、"
            + "不复制美术资产与 Logo、不预置书源与内容、不预置非自由字体。",
            fontSize = 11.sp, lineHeight = 18.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    SectionCard("排版守恒诊断") {
        Text("测量与渲染共用 TextMeasurer + 同一 TextStyle/Density/Constraints；"
            + "分页按 TextLayoutResult.getLineEnd() 取系统真实断行位置切成原文连续切片。"
            + "CI 对 490 章 × 6 种运行时环境断言严格连续切片守恒与进度锚点保持。",
            fontSize = 11.sp, lineHeight = 18.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("简繁转换作为「原始文本 → 测量」之间的输入归一化，"
            + "守恒断言在归一化后的同一文本上执行。",
            fontSize = 11.sp, lineHeight = 18.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("诊断信息此前显示在主界面，v2.0 起统一收口到本页，保持阅读页纯净。",
            fontSize = 11.sp, lineHeight = 18.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
