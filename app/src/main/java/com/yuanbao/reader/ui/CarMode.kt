package com.yuanbao.reader.ui

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration

/** 车机 / 桌面模式检测：媒体会话已可被 Android Auto 识别，此处只提供适配状态。 */
object CarMode {
    fun enabled(ctx: Context): Boolean = try {
        val m = ctx.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        m?.currentModeType == Configuration.UI_MODE_TYPE_CAR
    } catch (e: Exception) { false }

    fun describe(ctx: Context): String = if (enabled(ctx))
        "车机模式 · 听书走媒体会话，界面按钮放大" else "普通模式"

    /** 完整版本：按窗口宽度与 UI mode 给出布局档位，供书架/阅读页/导航切换。 */
    enum class Layout { Compact, Medium, Expanded, Car, Desktop }

    fun layout(ctx: Context, widthDp: Int): Layout = when {
        enabled(ctx) -> Layout.Car
        widthDp >= 1200 -> Layout.Desktop
        widthDp >= 840 -> Layout.Expanded
        widthDp >= 600 -> Layout.Medium
        else -> Layout.Compact
    }

    /** 每档的网格列数、是否常驻侧栏目录、字号补偿。 */
    fun spec(l: Layout): Triple<Int, Boolean, Float> = when (l) {
        Layout.Compact -> Triple(2, false, 1f)
        Layout.Medium -> Triple(3, false, 1f)
        Layout.Expanded -> Triple(4, true, 1.05f)
        Layout.Desktop -> Triple(5, true, 1.1f)
        Layout.Car -> Triple(2, false, 1.25f)
    }

    fun label(ctx: Context, widthDp: Int): String {
        val l = layout(ctx, widthDp)
        val (cols, side, scale) = spec(l)
        return "$l · ${cols}列 · ${if (side) "常驻目录" else "抽屉目录"} · 字号×$scale"
    }
}
