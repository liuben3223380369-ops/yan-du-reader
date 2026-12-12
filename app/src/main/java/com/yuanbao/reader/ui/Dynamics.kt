@file:OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)

package com.yuanbao.reader.ui

import android.content.res.Configuration
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuanbao.reader.model.Book

/**
 * 动态布局规格：按「当前可用宽高」实时计算，而不是只看一次屏幕宽度。
 * 覆盖手机 / 平板 / 折叠展开 / 横竖屏 / 系统字号 / 安全区。
 */
enum class NavStyle { Bottom, Rail }

data class LayoutSpec(
    val widthDp: Int,
    val heightDp: Int,
    val cls: WindowClass,
    val landscape: Boolean,
    val navStyle: NavStyle,
    val twoPane: Boolean,
    val gridColumns: Int,
    val coverHeightDp: Float,
    val horizontalMarginDp: Int,
    val contentMaxWidthDp: Int,
    val hingeDp: Int,
    val fontScale: Float,
    val density: Float,
    val reduceMotion: Boolean,
    // WindowManager 真实铰链（v3.0）；普通手机为 false，行为与之前一致
    val hingePresent: Boolean = false,
    val hingeVertical: Boolean = true,
    val hingeHalfOpened: Boolean = false,
    val hingeLeftDp: Int = 0,
    val hingeTopDp: Int = 0,
    val hingeOccluding: Boolean = false
)

@Composable
fun rememberLayoutSpec(
    maxWidth: Dp,
    maxHeight: Dp,
    reduceMotion: Boolean,
    hinge: HingeInfo = HingeInfo()
): LayoutSpec {
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current.density
    val w = maxWidth.value.toInt().coerceAtLeast(1)
    val h = maxHeight.value.toInt().coerceAtLeast(1)
    val landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val cls = when {
        w >= 840 -> WindowClass.Expanded
        w >= 600 -> WindowClass.Medium
        else -> WindowClass.Compact
    }
    // v5.1：CarMode 不再是只定义不调用的文件。真实 UI mode（车机）与桌面宽度档
    // 用它的规格；普通手机一律走原有 cls 逻辑，行为不变。
    val modeLayout = CarMode.layout(LocalContext.current, w)
    val (modeCols, _, modeFontScale) = CarMode.spec(modeLayout)
    val columns = when (modeLayout) {
        CarMode.Layout.Car, CarMode.Layout.Desktop -> modeCols
        else -> when (cls) {
            WindowClass.Compact -> if (w >= 400) 3 else 2
            WindowClass.Medium -> 5
            WindowClass.Expanded -> 7
        }
    }
    val nav = if (w >= 600 && (h < 720 || w >= 840)) NavStyle.Rail else NavStyle.Bottom
    val realHinge = hinge.present
    // 真实铰链优先；无 WindowManager 特征时才退回旧的横屏近似
    val hingeDp = if (realHinge) hinge.thicknessDp(density)
    else if (landscape && w >= 840) 14 else 0
    return LayoutSpec(
        widthDp = w, heightDp = h, cls = cls, landscape = landscape,
        navStyle = nav,
        twoPane = w >= 840 || (realHinge && hinge.separating),
        gridColumns = columns,
        coverHeightDp = (w.toFloat() / columns * 1.34f).coerceIn(118f, 214f),
        horizontalMarginDp = when (cls) {
            WindowClass.Compact -> 16
            WindowClass.Medium -> 24
            WindowClass.Expanded -> 32
        },
        contentMaxWidthDp = if (w >= 840) 760 else 600,
        hingeDp = hingeDp,
        fontScale = configuration.fontScale * modeFontScale,
        density = density,
        reduceMotion = reduceMotion,
        hingePresent = realHinge,
        hingeVertical = hinge.vertical,
        hingeHalfOpened = hinge.halfOpened,
        hingeLeftDp = hinge.leftDp(density),
        hingeTopDp = hinge.topDp(density),
        hingeOccluding = hinge.occluding
    )
}

private val EaseOut = FastOutSlowInEasing
private val PressSpring: AnimationSpec<Float> = spring(
    dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium
)

/** 列表逐项错峰入场：位移 + 缩放 + 淡入，减少动效时直接到位。 */
@Composable
fun Modifier.staggeredEnter(index: Int, shown: Boolean, reduce: Boolean): Modifier {
    val v by animateFloatAsState(
        targetValue = if (shown || reduce) 1f else 0f,
        animationSpec = if (reduce) snap()
        else tween(Motion.Enter, delayMillis = Motion.stagger(index), easing = EaseOut),
        label = "stagger"
    )
    return this
        .alpha(v)
        .graphicsLayer {
            translationY = (1f - v) * 30f
            scaleX = 0.96f + 0.04f * v
            scaleY = 0.96f + 0.04f * v
        }
}

/** 按压反馈：卡片按下时轻微收缩并抬起，弹簧回位。 */
@Composable
fun Modifier.pressable(source: MutableInteractionSource, reduce: Boolean): Modifier {
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(
        targetValue = if (pressed && !reduce) 0.962f else 1f,
        animationSpec = PressSpring, label = "press"
    )
    return this.graphicsLayer {
        scaleX = s; scaleY = s
        shadowElevation = if (pressed && !reduce) 10f else 0f
    }
}

/** 统一动效：屏幕切换与翻页转场。 */
object MotionTokens {
    /** 屏幕切换：按 tab 序号方向做轻微视差 + 淡入淡出。 */
    fun screenTransform(
        fromOrdinal: Int, toOrdinal: Int, reduce: Boolean
    ): ContentTransform {
        if (reduce) return fadeIn(tween(0)) togetherWith fadeOut(tween(0))
        val dir = if (toOrdinal >= fromOrdinal) 1 else -1
        // v4.6：按 M3 Expressive「fade-through + 0.96→1 scale」编排，
        // 颜色/透明度用 effects（damping 1.0 不弹），几何用 spatial 弹簧。
        return (fadeIn(Expressive.effectsDefault) +
            scaleIn(initialScale = 0.96f, animationSpec = Expressive.spatialDefault)) togetherWith
            (fadeOut(Expressive.effectsFast) +
                scaleOut(targetScale = 0.98f, animationSpec = Expressive.spatialFast))
    }

    /** 翻页：cover / slide / scroll / none，跟随前进或后退方向。 */
    fun pageTransform(style: String, dir: Int, reduce: Boolean): ContentTransform {
        if (reduce || style == "none") return fadeIn(tween(0)) togetherWith fadeOut(tween(0))
        return when (style) {
            "slide" ->
                (fadeIn(tween(180)) + slideInHorizontally(tween(Motion.Page, easing = EaseOut)) { it * dir }) togetherWith
                    (fadeOut(tween(180)) + slideOutHorizontally(tween(Motion.Page, easing = EaseOut)) { -it * dir })
            "scroll" ->
                (fadeIn(tween(160)) + slideInVertically(tween(240, easing = EaseOut)) { (it / 3) * dir }) togetherWith
                    (fadeOut(tween(140)) + slideOutVertically(tween(220)) { (-it / 3) * dir })
            "curtain" -> // 仿真：新页从略缩小处铺开，旧页轻微放大淡出，模拟纸页掀起
                (fadeIn(tween(200)) +
                    scaleIn(initialScale = 0.93f, animationSpec = tween(Motion.Page, easing = EaseOut))) togetherWith
                    (fadeOut(tween(Motion.Page)) +
                        scaleOut(targetScale = 1.05f, animationSpec = tween(Motion.Page, easing = EaseOut)))
            else -> // cover：新页整幅覆盖，旧页轻微左移并压暗，层次更接近纸书
                (fadeIn(tween(170)) + slideInHorizontally(tween(Motion.Page, easing = EaseOut)) { it * dir }) togetherWith
                    (fadeOut(tween(Motion.Page)) +
                        slideOutHorizontally(tween(Motion.Page, easing = EaseOut)) { (-it / 6) * dir })
        }
    }
}

/** 骨架占位：加载/导入/重排期间不留白、不跳版。 */
@Composable
fun shimmerBrush(): Brush {
    val trans = rememberInfiniteTransition(label = "shimmer")
    val x by trans.animateFloat(
        initialValue = -400f, targetValue = 1200f,
        animationSpec = infiniteRepeatable(
            animation = tween(1250, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ), label = "shimmerX"
    )
    return Brush.linearGradient(
        colors = listOf(
            Color(0x00000000), Color(0x1AFFFFFF), Color(0x33FFFFFF),
            Color(0x1AFFFFFF), Color(0x00000000)
        ),
        start = Offset(x - 260f, 0f), end = Offset(x, 0f)
    )
}

@Composable
fun SkeletonCover(modifier: Modifier = Modifier) {
    val base = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    Box(
        modifier.clip(ShapeTokens.Cover).background(base)
    ) {
        Box(Modifier.fillMaxSize().background(shimmerBrush()))
    }
}

@Composable
fun SkeletonLine(widthFraction: Float = 1f) {
    val base = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    Box(
        Modifier.fillMaxWidth(widthFraction).height(9.dp)
            .clip(RoundedCornerShape(5.dp)).background(base)
    ) { Box(Modifier.fillMaxSize().background(shimmerBrush())) }
}

@Composable
fun SkeletonShelf(spec: LayoutSpec) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(spec.gridColumns),
        contentPadding = PaddingValues(spec.horizontalMarginDp.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
        userScrollEnabled = false
    ) {
        items(spec.gridColumns * 3) {
            Column {
                SkeletonCover(Modifier.fillMaxWidth().height(spec.coverHeightDp.dp))
                Spacer(Modifier.height(8.dp))
                SkeletonLine(0.92f)
                Spacer(Modifier.height(5.dp))
                SkeletonLine(0.55f)
            }
        }
    }
}

/** 大屏常驻侧栏：动态站位的另一半，不是把手机布局放大。 */
@Composable
fun SidePanel(state: ReaderState, spec: LayoutSpec, onOpen: (Book) -> Unit) {
    val books = state.books
    val last = remember(books) { books.maxByOrNull { state.store.progress(it.id).chapterIndex } }
    val minutes = remember(state) {
        val key = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
            .format(java.util.Date())
        state.store.stats().dayMinutes[key] ?: 0
    }
    Card(
        Modifier.width(268.dp).fillMaxHeight()
            .padding(start = spec.hingeDp.dp, top = 8.dp, bottom = 8.dp, end = 8.dp),
        shape = ShapeTokens.Large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        )
    ) {
        Column(Modifier.padding(18.dp)) {
            Text("砚边", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                "${spec.cls.name.lowercase()} · ${spec.widthDp}dp · " +
                    (if (spec.landscape) "横屏" else "竖屏"),
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(18.dp))
            StatRow("藏书", "${books.size} 册")
            StatRow("今日阅读", "$minutes 分钟")
            StatRow("书源", "${state.sources.count { it.enabled }} 个")
            StatRow("排版", "${spec.gridColumns} 列 · ${if (spec.twoPane) "双栏" else "单栏"}")
            Spacer(Modifier.height(18.dp))
            Text("继续阅读", fontSize = 12.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            val recent = last
            if (recent == null) {
                Text("还没有书。\n导入一本，从这里继续。", fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 20.sp)
            } else {
                Card(
                    modifier = Modifier.fillMaxWidth()
                        .clip(ShapeTokens.Medium)
                        .clickable { onOpen(recent) },
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(recent.name, fontSize = 13.sp, maxLines = 2)
                        Spacer(Modifier.height(6.dp))
                        val total = state.store.chapters(recent.id).size.coerceAtLeast(1)
                        val p = (state.store.progress(recent.id).chapterIndex.toFloat() / total)
                            .coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = p, modifier = Modifier.fillMaxWidth().height(3.dp),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(6.dp))
                        Text("已读 ${(p * 100).toInt()}%", fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Text("版式随窗口实时重算", fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
        }
    }
}

@Composable
private fun StatRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        Text(value, fontSize = 12.sp)
    }
}

/** 侧边导航（Medium / Expanded）：替代底部栏，给正文更多纵向空间。 */
@Composable
fun AdaptiveRail(current: Screen, onSelect: (Screen) -> Unit) {
    val entries = listOf(
        Triple(Screen.Bookshelf, "书架", "架"),
        Triple(Screen.Home, "首页", "首"),
        Triple(Screen.Category, "分类", "类"),
        Triple(Screen.Search, "搜索", "搜"),
        Triple(Screen.Settings, "我的", "我")
    )
    NavigationRail(
        containerColor = MaterialTheme.colorScheme.surface,
        header = {
            Box(
                Modifier.size(40.dp).clip(ShapeTokens.Medium)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Text("砚", fontFamily = androidx.compose.ui.text.font.FontFamily.Serif,
                    fontSize = 20.sp, color = MaterialTheme.colorScheme.primary)
            }
        }
    ) {
        entries.forEach { (target, label, glyph) ->
            NavigationRailItem(
                selected = current == target,
                onClick = { onSelect(target) },
                icon = { Text(glyph, fontFamily = androidx.compose.ui.text.font.FontFamily.Serif,
                    fontSize = 18.sp) },
                label = { Text(label, fontSize = 11.sp) }
            )
        }
    }
}
