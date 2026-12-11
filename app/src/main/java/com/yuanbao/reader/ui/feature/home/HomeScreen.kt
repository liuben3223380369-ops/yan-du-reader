@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)

package com.yuanbao.reader.ui.feature.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuanbao.reader.catalog.PublicDomainBook
import com.yuanbao.reader.catalog.PublicDomainBooks
import com.yuanbao.reader.source.OpdsCatalog
import com.yuanbao.reader.source.PublicCatalog
import com.yuanbao.reader.source.PublicCatalogs
import com.yuanbao.reader.ui.OpdsBrowseSheet
import com.yuanbao.reader.ui.components.InAppLibraryBrowserSheet
import com.yuanbao.reader.ui.ComplianceBanner
import com.yuanbao.reader.ui.Expressive
import com.yuanbao.reader.ui.components.CoverImage
import com.yuanbao.reader.ui.components.PublicBookSheet
import com.yuanbao.reader.ui.pressScale
import com.yuanbao.reader.ui.ReaderState
import com.yuanbao.reader.ui.Screen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.*

/**
 * 首页（v4.6）：Bento 网格 + 继续阅读 hero + 公版精选 + 分类快捷 + 机构入口。
 *
 * 依据 2026 阅读类 App 首页结论：第一屏只回答「我上次读到哪了」，
 * 管理区（我的书）与发现区（我没有的书）明确分区；推荐给选择依据（体裁/来源/一句说明），
 * 不假称「为你推荐」；没有记录时不摆空卡片，空态写成产品说明书。
 * 视觉按 M3 Expressive 自建 token：错落容器、扩展圆角、弹簧入场、按压形变、克制动效。
 */
@Composable
fun HomeScreen(
    state: ReaderState,
    scope: CoroutineScope,
    reduceMotion: Boolean,
    onOpenBook: (com.yuanbao.reader.model.Book) -> Unit,
    onNavigate: (Screen) -> Unit
) {
    val ctx = LocalContext.current
    var detail by remember { mutableStateOf<PublicDomainBook?>(null) }
    var showDisclaimer by remember { mutableStateOf(false) }
    var browseLib by remember { mutableStateOf<PublicCatalog?>(null) }
    var browseWeb by remember { mutableStateOf<PublicCatalog?>(null) }
    val opdsClient = remember { OpdsCatalog() }
    val books = state.books
    val recent = books.maxByOrNull { it.lastReadAt }
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
    val stats = remember(state.books.size) { state.store.stats() }
    val todayMinutes = stats.dayMinutes.entries.lastOrNull()?.value ?: 0
    val featured = remember { PublicDomainBooks.featured(System.currentTimeMillis()) }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(vertical = 12.dp)
    ) {
        item {
            Column {
                Text(greeting(), style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold)
                Text(SimpleDateFormat("M 月 d 日 · EEEE", Locale.getDefault()).format(Date()),
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // —— Hero：管理区，继续阅读 ——
        item {
            ExpressiveEnter(0, reduceMotion) {
                HeroContinue(
                    recent = recent,
                    progress = recent?.let { state.store.progress(it.id) },
                    onOpenBook = onOpenBook,
                    onNavigate = onNavigate
                )
            }
        }

        // —— Bento：发现区，错落容器 ——
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ExpressiveEnter(1, reduceMotion) {
                    Column(Modifier.weight(1.25f)) {
                        BentoCard(
                            title = "今日公版精选",
                            sub = "按日期轮换 · 全部标注来源与公版依据",
                            container = MaterialTheme.colorScheme.primaryContainer,
                            height = 168.dp,
                            onClick = { onNavigate(Screen.Category) }
                        ) {
                            Spacer(Modifier.height(10.dp))
                            featured.take(3).forEach { b ->
                                Text("· ${b.title}｜${b.author}", fontSize = 11.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                        }
                    }
                }
                ExpressiveEnter(2, reduceMotion) {
                    Column(Modifier.weight(0.8f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        BentoCard("分类浏览", "${PublicDomainBooks.genres.size} 个体裁",
                            MaterialTheme.colorScheme.secondaryContainer, 78.dp,
                            onClick = { onNavigate(Screen.Category) })
                        BentoCard("书源搜索", "${state.sources.size} 个源",
                            MaterialTheme.colorScheme.tertiaryContainer, 78.dp,
                            onClick = { onNavigate(Screen.Search) })
                    }
                }
            }
        }

        // —— 公版精选横向列表 ——
        item {
            ExpressiveEnter(3, reduceMotion) {
                Column {
                    SectionHead("公版书架", "来自官方公开目录，点击直接在 APP 内阅读") {
                        onNavigate(Screen.Category)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        featured.forEach { b ->
                            PublicBookChip(b) { detail = b }
                        }
                    }
                }
            }
        }

        // —— 分类快捷 ——
        item {
            ExpressiveEnter(4, reduceMotion) {
                Column {
                    SectionHead("按体裁进入", "不猜测偏好，只给明确入口") { onNavigate(Screen.Category) }
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PublicDomainBooks.genres.forEach { g ->
                            AssistChip(onClick = { onNavigate(Screen.Category) },
                                label = { Text(g, fontSize = 11.sp) },
                                shape = RoundedCornerShape(Expressive.Shape.pill.dp))
                        }
                    }
                }
            }
        }

        // —— 统计三小卡（Bento 节奏一致）——
        item {
            ExpressiveEnter(5, reduceMotion) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard("在架", "${books.size} 册", Modifier.weight(1f))
                    StatCard("今日", "$todayMinutes 分", Modifier.weight(1f))
                    StatCard("全球书库", "${PublicCatalogs.all(state.store).size} 家", Modifier.weight(1f))
                }
            }
        }

        // —— 机构入口 ——
        item {
            ExpressiveEnter(6, reduceMotion) {
                Column {
                    SectionHead("全球公开书库", "全部在 APP 内打开 · 目录浏览 / 网页阅读 / 存成书") {
                        onNavigate(Screen.Category)
                    }
                    Spacer(Modifier.height(8.dp))
                    PublicCatalogs.all(state.store).take(5).forEach { c ->
                        val src = remember(c.id) { androidx.compose.foundation.interaction.MutableInteractionSource() }
                        Card(
                            Modifier.fillMaxWidth().padding(bottom = 8.dp)
                                .pressScale(src, reduceMotion)
                                .clickable(interactionSource = src, indication = null) {
                                    PublicCatalogs.setEnabled(state.store, c.id, true)
                                    if (c.kind == "opds") browseLib = c else browseWeb = c
                                },
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                            shape = RoundedCornerShape(Expressive.Shape.large.dp)
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text(c.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text("${c.region} · ${c.note}", fontSize = 10.sp,
                                    maxLines = 2, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("本页只含公版书目元数据，不含正文与第三方书源规则 · ",
                    fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f))
                TextButton(onClick = { showDisclaimer = true }) { Text("查看声明", fontSize = 10.sp) }
            }
        }
    }

    detail?.let { b ->
        PublicBookSheet(b, state, scope, onOpenBook = onOpenBook,
            onDismiss = { detail = null })
    }
    browseLib?.let { c ->
        OpdsBrowseSheet(
            ctx = ctx, state = state, client = opdsClient,
            title = c.name, url = PublicCatalogs.urlOf(state.store, c),
            userAgent = c.userAgent, onOpenBook = onOpenBook,
            onDismiss = { browseLib = null }
        )
    }
    browseWeb?.let { c ->
        InAppLibraryBrowserSheet(
            catalog = c.copy(url = PublicCatalogs.urlOf(state.store, c)),
            state = state, scope = scope, onOpenBook = onOpenBook,
            onDismiss = { browseWeb = null }
        )
    }
    if (showDisclaimer) {
        AlertDialog(
            onDismissRequest = { showDisclaimer = false },
            title = { Text("仅限你有权使用的内容") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                ComplianceBanner(compact = true)
                Spacer(Modifier.height(8.dp))
                Text("内置索引只含公共领域 / 机构声明开放获取的**书目元数据**：书名、作者、来源、公版依据与官方检索链接。" +
                    "不含任何小说正文、第三方书源抓取规则内容或账号；内置公开目录与订阅快捷只是地址，点击才联网。\n\n" +
                    "「公版」按来源机构口径标注，各法域规则不同；现代整理本、译本、点校本、影印本可能另有权利。" +
                    "下载与阅读前请自行确认你所在地法律及该具体版本的权利状态。\n\n" +
                    "在线扩充只在你主动点击后联网，只取官方标注 copyright=false 的条目。",
                    fontSize = 12.sp, lineHeight = 18.sp)
            } },
            confirmButton = { TextButton(onClick = { showDisclaimer = false }) { Text("我了解") } }
        )
    }
}

private fun greeting(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..10 -> "晨安，翻开一页"
    in 11..13 -> "午间，读一段"
    in 14..17 -> "午后，慢读"
    in 18..22 -> "晚上好，续上昨页"
    else -> "夜深了，读一页"
}

@Composable
private fun ExpressiveEnter(index: Int, reduce: Boolean, body: @Composable () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!reduce) delay(Expressive.staggerMs(index).toLong())
        shown = true
    }
    val a by animateFloatAsState(
        targetValue = if (shown || reduce) 1f else 0f,
        animationSpec = if (reduce) Expressive.noBounce else Expressive.spatialDefault,
        label = "enterAlpha"
    )
    Box(Modifier.graphicsLayer {
        alpha = a
        translationY = if (reduce) 0f else (1f - a) * 24f
    }) { body() }
}

@Composable
private fun BentoCard(
    title: String, sub: String, container: Color, height: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit, extra: @Composable ColumnScope.() -> Unit = {}
) {
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Card(
        Modifier.fillMaxWidth().height(height)
            .pressScale(src)
            .clickable(interactionSource = src, indication = null, onClick = onClick),
        shape = RoundedCornerShape(Expressive.Shape.extraLarge.dp),
        colors = CardDefaults.cardColors(containerColor = container)
    ) {
        Column(Modifier.padding(14.dp).fillMaxSize(), verticalArrangement = Arrangement.Top) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(sub, fontSize = 10.sp, lineHeight = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            extra()
        }
    }
}

@Composable
private fun HeroContinue(
    recent: com.yuanbao.reader.model.Book?,
    progress: com.yuanbao.reader.model.Progress?,
    onOpenBook: (com.yuanbao.reader.model.Book) -> Unit,
    onNavigate: (Screen) -> Unit
) {
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Card(
        Modifier.fillMaxWidth().height(150.dp)
            .pressScale(src)
            .clickable(interactionSource = src, indication = null) {
                if (recent != null) onOpenBook(recent) else onNavigate(Screen.Bookshelf)
            },
        shape = RoundedCornerShape(Expressive.Shape.extraLargeIncreased.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Box(
            Modifier.fillMaxSize().background(
                Brush.linearGradient(listOf(
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                ))
            ).padding(16.dp)
        ) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text(if (recent == null) "还没有在读的书" else "继续阅读",
                        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(recent?.name ?: "从一本公版经典开始",
                        fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Text(recent?.author?.ifBlank { "佚名" }
                        ?: "首页只放元数据，导入后正文离线可读",
                        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (recent != null && progress != null) {
                        Spacer(Modifier.height(4.dp))
                        val ch = progress.chapterIndex + 1
                        val total = recent.chapterCount.coerceAtLeast(1)
                        Text("已读到第 $ch / $total 章 · 章内偏移 ${progress.offset} 字",
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(5.dp))
                        LinearProgressIndicator(
                            progress = { (ch.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(4.dp),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(Expressive.Shape.pill.dp)) {
                        Text(if (recent == null) "去书架 / 导入" else "回到上次位置",
                            fontSize = 11.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                            color = MaterialTheme.colorScheme.onPrimary)
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHead(title: String, sub: String, onMore: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(sub, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = onMore) { Text("全部 ›", fontSize = 11.sp) }
    }
}

@Composable
private fun PublicBookChip(b: PublicDomainBook, onClick: () -> Unit) {
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Card(
        Modifier.width(132.dp).pressScale(src)
            .clickable(interactionSource = src, indication = null, onClick = onClick),
        shape = RoundedCornerShape(Expressive.Shape.large.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
    ) {
        Column(Modifier.padding(10.dp)) {
            CoverImage("", b.title)
            Spacer(Modifier.height(8.dp))
            Text(b.title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${b.author} · ${b.source.take(8)}", fontSize = 9.sp,
                maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier.height(74.dp),
        shape = RoundedCornerShape(Expressive.Shape.largeIncreased.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f))) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.Center) {
            Text(label, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
