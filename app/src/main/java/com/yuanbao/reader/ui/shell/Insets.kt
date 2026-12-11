package com.yuanbao.reader.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Android 15/16 edge-to-edge 下的统一 insets 分工。
 *
 * WindowInsets.safeDrawing / navigationBars 都是 @Composable 取值，
 * 因此这里必须做成 @Composable 扩展，不能在普通 object 的 val 里读取。
 *
 * 官方口径：内容可以画到系统栏后面，但可交互元素必须留在安全区；
 * 手势导航栏区域保持透明，不要自己画不透明遮罩。
 * 之前用 Scaffold 默认 insets + 固定 padding，导致底栏虚高、横屏挖孔被裁。
 */
@Composable
fun Modifier.chromeSafe(): Modifier = this.windowInsetsPadding(
    WindowInsets.safeDrawing.only(
        WindowInsetsSides.Top + WindowInsetsSides.Horizontal
    )
)

/** 仅左右安全区：顶部已由 TopAppBar 消费，避免重复加 padding。 */
@Composable
fun Modifier.sideSafe(): Modifier = this.windowInsetsPadding(
    WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
)

/** 底部系统手势区高度：透明占位，由系统 insets 决定，绝不写死 24dp/48dp。 */
@Composable
fun Modifier.gestureSpacer(): Modifier =
    this.windowInsetsBottomHeight(WindowInsets.navigationBars)
