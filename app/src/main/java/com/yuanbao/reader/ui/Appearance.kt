package com.yuanbao.reader.ui

import androidx.compose.ui.graphics.Color
import com.yuanbao.reader.store.Store
import org.json.JSONObject

/** 主题商店：本地主题包，本地主题包，第三方资源由使用者自行导入。 */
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

    /** 自定义配色包：进程内缓存，启动时由 hydrate(store) 从磁盘恢复。 */
    @Volatile private var customPack: ThemePack? = null

    fun of(id: String): ThemePack =
        if (id == "custom") customPack ?: packs[0]
        else packs.firstOrNull { it.id == id } ?: packs[0]

    fun load(store: Store): String {
        hydrate(store)
        return store.raw("theme.json").optString("id", "paper")
    }

    /** 导入外部色板后清掉进程内缓存，下一次 of() 重新读盘。 */
    fun invalidate() { customPack = null }

    fun hydrate(store: Store) {
        if (customPack != null) return
        val o = store.raw("theme_custom.json")
        if (!o.has("primary")) return
        customPack = ThemePack(
            "custom", o.optString("name", "自定义"),
            color(o.optString("primary")), color(o.optString("background")),
            color(o.optString("surface")), color(o.optString("ink")),
            o.optBoolean("dark", false), "用户自定义配色"
        )
    }

    fun save(store: Store, id: String) {
        store.saveRaw("theme.json", JSONObject().put("id", id))
    }

    fun custom(store: Store): ThemePack? { hydrate(store); return customPack }

    fun saveCustom(
        store: Store, name: String,
        primary: Color, background: Color, surface: Color, ink: Color, dark: Boolean
    ) {
        val p = ThemePack("custom", name.ifBlank { "自定义" },
            primary, background, surface, ink, dark, "用户自定义配色")
        customPack = p
        store.saveRaw("theme_custom.json", JSONObject().apply {
            put("name", p.name); put("primary", hex(primary))
            put("background", hex(background)); put("surface", hex(surface))
            put("ink", hex(ink)); put("dark", dark)
        })
        save(store, "custom")
    }

    /** 供自定义配色编辑器使用的候选色板（全部为自定值，不来自任何商业 App）。 */
    val swatches = listOf(
        "赭石" to Color(0xFF8C5B3F), "竹青" to Color(0xFF4E6B58),
        "朱砂" to Color(0xFF9C3D33), "黛蓝" to Color(0xFF3F5C7A),
        "宣纸" to Color(0xFFFAF6F2), "旧纸" to Color(0xFFF3E7CE),
        "护眼" to Color(0xFFE3EFE0), "墨夜" to Color(0xFF161412),
        "淡雾" to Color(0xFFE8EEF6), "纯黑" to Color(0xFF0B0B0C),
        "松烟" to Color(0xFF2B2622), "月白" to Color(0xFFEDE6DF)
    )

    private fun hex(c: Color): String {
        fun h(v: Float) = (v.coerceIn(0f, 1f) * 255).toInt().toString(16).padStart(2, '0')
        return "#${h(c.alpha)}${h(c.red)}${h(c.green)}${h(c.blue)}"
    }

    private fun color(s: String): Color = try {
        Color(android.graphics.Color.parseColor(s))
    } catch (e: Exception) { Color(0xFF8C5B3F) }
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
