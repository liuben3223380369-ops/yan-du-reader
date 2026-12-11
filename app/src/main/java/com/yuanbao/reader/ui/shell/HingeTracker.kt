package com.yuanbao.reader.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.flow.collect

/**
 * 真实折叠铰链姿态，替代 v2.0 之前「按横屏大屏留 14dp 中缝」的近似。
 *
 * 数据来源是 Jetpack WindowManager 的 WindowLayoutInfo / FoldingFeature，
 * 能给出铰链的实际 bounds、方向、遮挡类型与 FLAT / HALF_OPENED 状态。
 * 在普通手机上没有 FoldingFeature，返回 present=false，布局与之前完全一致。
 */
data class HingeInfo(
    val present: Boolean = false,
    val vertical: Boolean = true,
    val separating: Boolean = false,
    val halfOpened: Boolean = false,
    val occluding: Boolean = false,
    val leftPx: Int = 0,
    val topPx: Int = 0,
    val widthPx: Int = 0,
    val heightPx: Int = 0
) {
    /** 铰链在布局主轴上占用的 dp 宽度（横向铰链取高度）。 */
    fun thicknessDp(density: Float): Int =
        if (!present) 0 else ((if (vertical) widthPx else heightPx) / density)
            .toInt().coerceIn(0, 64)

    fun leftDp(density: Float): Int = (leftPx / density).toInt().coerceAtLeast(0)
    fun topDp(density: Float): Int = (topPx / density).toInt().coerceAtLeast(0)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun rememberHingeInfo(): State<HingeInfo> {
    val ctx = LocalContext.current
    val density = LocalDensity.current.density
    val activity = ctx.findActivity()

    return produceState(initialValue = HingeInfo(), key1 = activity, key2 = density) {
        if (activity == null) return@produceState
        try {
            WindowInfoTracker.getOrCreate(activity)
                .windowLayoutInfo(activity)
                .collect { info ->
                    val f = info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull()
                    value = if (f == null) HingeInfo() else HingeInfo(
                        present = true,
                        vertical = f.orientation == FoldingFeature.Orientation.VERTICAL,
                        separating = f.isSeparating,
                        halfOpened = f.state == FoldingFeature.State.HALF_OPENED,
                        occluding = f.occlusionType == FoldingFeature.OcclusionType.FULL,
                        leftPx = f.bounds.left, topPx = f.bounds.top,
                        widthPx = f.bounds.width(), heightPx = f.bounds.height()
                    )
                }
        } catch (e: Exception) {
            // 设备不支持或窗口服务异常时退回宽度阈值近似，不让界面崩
            value = HingeInfo()
        }
    }
}
