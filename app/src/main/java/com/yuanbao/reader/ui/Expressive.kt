package com.yuanbao.reader.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer

/**
 * Material 3 Expressive 自建 token 层（v4.6）。
 *
 * 2026-05 Google I/O 起 M3 Expressive 成为 Android 主线设计语言：
 * 弹簧物理动效取代固定 duration/easing、扩展形状等级、强调字阶、分组容器、
 * 动态调色板与自适应布局。但 M3E 的 Compose API（MaterialExpressiveTheme /
 * MotionScheme）到 material3 1.5.0 才稳定（2026-11），本工程锁 BOM 2024.02.00
 * （material3 1.2.x），因此按官方公开 token 值自建等价层，不引入未验证 API。
 *
 * 官方 spring 复合 token（damping / stiffness）：
 *   expressive default spatial 0.8 / 380；expressive fast spatial 0.6 / 800；
 *   expressive slow spatial 0.8 / 200；effects 永远 damping 1.0 不弹。
 * 形状：extraSmall 4 / small 8 / medium 12 / large 16 / largeIncreased 20 /
 *       extraLarge 28 / extraLargeIncreased 32 / extraExtraLarge 48 / full。
 * 嵌套规则：内圆角 = 外圆角 − padding。
 * 动效编排：页面 fade-through + 0.96→1 scale；列表前 6 行 30ms 阶梯淡入 + 8dp 上移；
 * 按压 scale 0.98（fast spatial）；不做透明度弹跳、全屏 each-item 弹性、>600ms 常驻动画。
 */
object Expressive {

    val spatialDefault = spring<Float>(dampingRatio = 0.8f, stiffness = 380f)
    val spatialFast = spring<Float>(dampingRatio = 0.6f, stiffness = 800f)
    val spatialSlow = spring<Float>(dampingRatio = 0.8f, stiffness = 200f)
    val effectsDefault = spring<Float>(dampingRatio = 1f, stiffness = 1600f)
    val effectsFast = spring<Float>(dampingRatio = 1f, stiffness = 3800f)
    val noBounce = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)

    object Shape {
        const val extraSmall = 4
        const val small = 8
        const val medium = 12
        const val large = 16
        const val largeIncreased = 20
        const val extraLarge = 28
        const val extraLargeIncreased = 32
        const val extraExtraLarge = 48
        /** 胶囊 / 开关：50% 圆角，按 M3E "full" token 用 50.dp 表达。 */
        const val pill = 50
        /** 内圆角 = 外圆角 − padding，最低 4dp。 */
        fun inner(outer: Int, padding: Int): Int = (outer - padding).coerceAtLeast(4)
    }

    /** 列表阶梯入场：官方规定只给前 6 行，之后统一 0ms，避免整屏弹性噪音。 */
    fun staggerMs(index: Int): Int = if (index < 6) index * 30 else 0

    /** 减少动效：所有 spring 退化为无动画，由系统无障碍设置驱动。 */
    fun reduced(reduce: Boolean, spec: androidx.compose.animation.core.FiniteAnimationSpec<Float>) =
        if (reduce) spring<Float>(dampingRatio = 1f, stiffness = 100_000f) else spec
}

/** 按压形变 0.98：只在「可点」的容器上用，服务信息层级而非装饰。
 *  调用方把同一个 interactionSource 传给 clickable，避免叠加两层点击处理。 */
fun Modifier.pressScale(
    interactionSource: MutableInteractionSource,
    reduceMotion: Boolean = false
): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed && !reduceMotion) 0.98f else 1f,
        animationSpec = Expressive.spatialFast, label = "pressScale"
    )
    Modifier.graphicsLayer { scaleX = scale; scaleY = scale }
}
