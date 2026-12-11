@file:OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)

package com.yuanbao.reader.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yuanbao.reader.core.AppContainer
import com.yuanbao.reader.ui.feature.home.CategoryScreen
import com.yuanbao.reader.ui.feature.home.HomeScreen
import com.yuanbao.reader.model.Book
import kotlinx.coroutines.CoroutineScope

/**
 * 应用外壳：唯一负责 edge-to-edge、导航形态、消息通道、页面切换转场。
 *
 * v2.0 不再用 Scaffold 默认 insets（它会给 bottomBar 叠加一整块系统栏留白，
 * 正是「底栏太高」的根因）。改为 Column 显式分层：
 *   chromeSafe（状态栏+左右挖孔）→ TopAppBar → 内容 weight → 64dp 底栏 → 透明手势占位。
 * 根 Box 的背景一直画到屏幕物理边缘，手势区保持透明。
 */
@Composable
fun ReaderRoot(
    container: AppContainer,
    dark: Boolean,
    volumeTurn: Int = 0,
    onDarkChange: (Boolean) -> Unit,
    onAppearanceChanged: () -> Unit = {}
) {
    val state = remember { ReaderState(container.store, container.engine) }
    var screen by remember { mutableStateOf(Screen.Bookshelf) }
    var reading by remember { mutableStateOf<Book?>(null) }
    var splash by remember { mutableStateOf(true) }
    var accepted by remember { mutableStateOf(Compliance.accepted(container.store)) }
    val reduceMotion = A11y.load(container.store).reduceMotion

    if (splash) {
        SplashScreen(onFinish = { splash = false })
        return
    }
    // 首启强制确认：未确认时整个应用只有这一屏，不能跳过。
    // 确认后所有技术能力全部可用，确认只是合规呈现，不是功能开关。
    if (!accepted) {
        ComplianceGate(container.store) { accepted = true }
        return
    }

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
            MainShell(
                state = state, screen = screen, onSelect = { screen = it },
                dark = dark, onDarkChange = onDarkChange,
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
private fun MainShell(
    state: ReaderState,
    screen: Screen,
    onSelect: (Screen) -> Unit,
    dark: Boolean,
    onDarkChange: (Boolean) -> Unit,
    onAppearanceChanged: () -> Unit,
    reduceMotion: Boolean,
    onOpen: (Book) -> Unit
) {
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val hinge by rememberHingeInfo()
    LaunchedEffect(state.message) {
        val msg = state.message ?: return@LaunchedEffect
        snack.currentSnackbarData?.dismiss()
        snack.showSnackbar(msg, duration = SnackbarDuration.Short)
        state.message = null
    }

    BoxWithConstraints(
        Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val spec = rememberLayoutSpec(maxWidth, maxHeight, reduceMotion, hinge)
        val title = when (screen) {
            Screen.Bookshelf -> "书架"
            Screen.Home -> "首页"
            Screen.Category -> "分类"
            Screen.Search -> "书源搜索"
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
                    val tint by animateColorAsState(
                        targetValue = MaterialTheme.colorScheme.onBackground,
                        label = "dayNightTint"
                    )
                    TextButton(onClick = { onDarkChange(!dark) }) {
                        Text(if (dark) "日间" else "夜间", color = tint)
                    }
                }
            )
        }
        val body: @Composable (Screen) -> Unit = { s ->
            Box(Modifier.fillMaxSize().sideSafe()) {
                when (s) {
                    Screen.Bookshelf -> BookshelfScreen(state, spec, onOpen)
                    Screen.Home -> HomeScreen(state, scope, reduceMotion, onOpen, onSelect)
                    Screen.Category -> CategoryScreen(state, scope, onOpen)
                    Screen.Search -> DiscoverScreen(state, scope, onOpenBook = onOpen)
                    Screen.Stats -> StatsScreen(state)
                    Screen.Settings -> ProfileScreen(
                        state = state,
                        scope = scope,
                        dark = dark,
                        onDarkChange = onDarkChange,
                        onAppearanceChanged = onAppearanceChanged,
                        onOpenStats = { onSelect(Screen.Stats) },
                        onOpenBook = onOpen
                    )
                }
            }
        }

        Column(Modifier.fillMaxSize().chromeSafe()) {
            if (spec.navStyle == NavStyle.Rail) {
                Row(Modifier.weight(1f)) {
                    AdaptiveRail(screen, onSelect)
                    Box(
                        Modifier.width(1.dp).fillMaxHeight()
                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    )
                    Column(
                        Modifier.weight(1f)
                            // 真实竖向铰链：主内容右侧让出铰链厚度，避免文字压在中缝上
                            .padding(end = if (spec.hingePresent && spec.hingeVertical)
                                spec.hingeDp.dp else 0.dp)
                    ) {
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
                topBar()
                Box(Modifier.weight(1f)) {
                    ScreenSwitch(screen, reduceMotion, body)
                    SnackbarHost(
                        snack,
                        modifier = Modifier.align(Alignment.BottomCenter)
                            .padding(bottom = 12.dp)
                    )
                }
                SlimBottomNav(screen, onSelect)
            }
            GestureSpacer()
        }
    }
}
