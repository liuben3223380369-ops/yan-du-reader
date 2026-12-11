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
}
