package com.yuanbao.reader.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.ui.unit.IntOffset

/**
 * 统一动效语言：物理弹簧锁手感，位置连续性优先，不做无意义弹跳。
 * 借鉴公开设计系统的「动效令牌」做法，数值独立设定。
 */
object Motion {
    const val Enter = 340
    const val Exit = 200
    const val Page = 260
    const val Splash = 620

    val gentleSpring: FiniteAnimationSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessLow
    )
    val crispSpring: FiniteAnimationSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioMediumBouncy,
        stiffness = Spring.StiffnessMedium
    )
    val offsetSpring: FiniteAnimationSpec<IntOffset> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow
    )
    fun <T> fade(duration: Int = Enter): FiniteAnimationSpec<T> = tween(durationMillis = duration)

    /** 列表逐项错峰入场：首项 0ms，之后每项 +28ms，上限 180ms。 */
    fun stagger(index: Int): Int = (index * 28).coerceAtMost(180)
}
