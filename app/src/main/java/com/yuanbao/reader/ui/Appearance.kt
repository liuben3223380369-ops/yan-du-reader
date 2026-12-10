package com.yuanbao.reader.ui

import androidx.compose.ui.graphics.Color
import com.yuanbao.reader.store.Store
import org.json.JSONObject

/** 主题商店：本地主题包，不联网、不预置任何第三方资源。 */
data class ThemePack(
    val id: String,
    val name: String,
    val primary: Color,
    val background: Color,
    val surface: Color,
    val ink: Color,
    val dark: Boolean,
    val desc: String
)

object ThemeStore {
    val packs = listOf(
        ThemePack("paper", "宣纸", Color(0xFF8C5B3F), Paper.Paper, Paper.PaperElevated,
            Paper.Ink, false, "暖白纸底 · 赭石印章"),
        ThemePack("bamboo", "竹青", Color(0xFF4E6B58), Color(0xFFF2F6F0), Color(0xFFE6EFE5),
            Color(0xFF243029), false, "青竹冷调 · 久看不累"),
        ThemePack("night", "墨夜", Color(0xFFD9A57E), Paper.PaperDark, Paper.PaperDarkElevated,
            Paper.InkDark, true, "纯墨底色 · 夜间沉浸"),
        ThemePack("vermilion", "朱砂", Color(0xFF9C3D33), Color(0xFFFBF3EF), Color(0xFFF3E4DC),
            Color(0xFF36231F), false, "朱印绯色 · 古典浓烈")
    )

    fun of(id: String): ThemePack = packs.firstOrNull { it.id == id } ?: packs[0]

    fun load(store: Store): String = store.raw("theme.json").optString("id", "paper")

    fun save(store: Store, id: String) {
        store.saveRaw("theme.json", JSONObject().put("id", id))
    }
}

/** 无障碍：高对比、界面字体缩放、减少动效、朗读提示。 */
data class A11yState(
    val highContrast: Boolean = false,
    val fontScale: Float = 1.0f,
    val reduceMotion: Boolean = false,
    val speakHints: Boolean = false
)

object A11y {
    fun load(store: Store): A11yState {
        val o = store.raw("a11y.json")
        return A11yState(
            o.optBoolean("highContrast", false),
            o.optDouble("fontScale", 1.0).toFloat().coerceIn(0.85f, 1.5f),
            o.optBoolean("reduceMotion", false),
            o.optBoolean("speakHints", false)
        )
    }

    fun save(store: Store, s: A11yState) {
        store.saveRaw("a11y.json", JSONObject().apply {
            put("highContrast", s.highContrast)
            put("fontScale", s.fontScale.toDouble())
            put("reduceMotion", s.reduceMotion)
            put("speakHints", s.speakHints)
        })
    }
}
