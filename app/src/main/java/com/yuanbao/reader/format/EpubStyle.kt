package com.yuanbao.reader.format

import com.yuanbao.reader.model.ReadConfig
import org.json.JSONObject

/**
 * EPUB CSS 子集解析（不是 Readium 级排版引擎，也不宣称是）。
 *
 * 覆盖影响「重排文本观感」的声明：字号 / 行高 / 对齐 / 缩进 / 页边距 / 颜色 /
 * 字距 / 段距 / 字族 / 字重，以及完整版本新增的 @font-face 字体清单、column-count
 * 多栏、page-break 分页规则。固定版式仍走整页渲染通道，不在此强转 CSS。
 * 解析结果映射为「单本排版覆盖」，用户仍可在阅读页任意改回。
 */
data class EpubStyleHint(
    val fontSize: Float? = null,
    val lineSpacing: Float? = null,
    val firstLineIndent: Float? = null,
    val pageMargin: Float? = null,
    val justify: Boolean? = null,
    val colorHex: String? = null,
    // v4.0 扩展：字距 / 段距 / 字族 / 字重，覆盖 EPUB 里更完整的排版声明
    val letterSpacing: Float? = null,
    val paragraphSpacing: Float? = null,
    val fontFamily: String? = null,
    val fontWeight: String? = null,
    // 完整版本：@font-face / 多栏 / 分页规则
    val embeddedFonts: List<String> = emptyList(),
    val columns: Int? = null,
    val pageBreakBefore: Boolean? = null
) {
    fun isEmpty() = fontSize == null && lineSpacing == null && firstLineIndent == null &&
        pageMargin == null && justify == null && colorHex == null &&
        letterSpacing == null && paragraphSpacing == null &&
        fontFamily == null && fontWeight == null &&
        embeddedFonts.isEmpty() && columns == null && pageBreakBefore == null

    fun toJson() = JSONObject().apply {
        if (fontSize != null) put("fontSize", fontSize.toDouble())
        if (lineSpacing != null) put("lineSpacing", lineSpacing.toDouble())
        if (firstLineIndent != null) put("firstLineIndent", firstLineIndent.toDouble())
        if (pageMargin != null) put("pageMargin", pageMargin.toDouble())
        if (justify != null) put("justify", justify)
        if (colorHex != null) put("colorHex", colorHex)
        if (letterSpacing != null) put("letterSpacing", letterSpacing.toDouble())
        if (paragraphSpacing != null) put("paragraphSpacing", paragraphSpacing.toDouble())
        if (fontFamily != null) put("fontFamily", fontFamily)
        if (fontWeight != null) put("fontWeight", fontWeight)
        if (embeddedFonts.isNotEmpty()) put("embeddedFonts",
            org.json.JSONArray(embeddedFonts))
        if (columns != null) put("columns", columns)
        if (pageBreakBefore != null) put("pageBreakBefore", pageBreakBefore)
    }

    companion object {
        fun from(o: JSONObject) = EpubStyleHint(
            if (o.has("fontSize")) o.optDouble("fontSize").toFloat() else null,
            if (o.has("lineSpacing")) o.optDouble("lineSpacing").toFloat() else null,
            if (o.has("firstLineIndent")) o.optDouble("firstLineIndent").toFloat() else null,
            if (o.has("pageMargin")) o.optDouble("pageMargin").toFloat() else null,
            if (o.has("justify")) o.optBoolean("justify") else null,
            if (o.has("colorHex")) o.optString("colorHex") else null,
            if (o.has("letterSpacing")) o.optDouble("letterSpacing").toFloat() else null,
            if (o.has("paragraphSpacing")) o.optDouble("paragraphSpacing").toFloat() else null,
            if (o.has("fontFamily")) o.optString("fontFamily") else null,
            if (o.has("fontWeight")) o.optString("fontWeight") else null,
            o.optJSONArray("embeddedFonts")?.let { a ->
                (0 until a.length()).mapNotNull { a.optString(it).takeIf { x -> x.isNotBlank() } }
            } ?: emptyList(),
            if (o.has("columns")) o.optInt("columns") else null,
            if (o.has("pageBreakBefore")) o.optBoolean("pageBreakBefore") else null
        )

        /** 把 CSS 提示叠加到全局默认配置，生成单本覆盖配置。 */
        fun apply(base: ReadConfig, hint: EpubStyleHint?): ReadConfig {
            if (hint == null || hint.isEmpty()) return base
            return base.copy(
                fontSize = hint.fontSize?.coerceIn(12f, 36f) ?: base.fontSize,
                lineSpacing = hint.lineSpacing?.coerceIn(1.1f, 2.6f) ?: base.lineSpacing,
                firstLineIndent = hint.firstLineIndent?.coerceIn(0f, 4f) ?: base.firstLineIndent,
                pageMargin = hint.pageMargin?.coerceIn(8f, 56f) ?: base.pageMargin,
                justify = hint.justify ?: base.justify,
                letterSpacing = hint.letterSpacing?.coerceIn(-1f, 4f) ?: base.letterSpacing,
                paragraphSpacing = hint.paragraphSpacing?.coerceIn(0f, 48f) ?: base.paragraphSpacing
            )
        }
    }
}

object EpubCss {

    private val selectorRe = Regex(
        "(^|[,])\\s*(\\*|body|html|p|div|span|section|article|blockquote|li|h[1-6]|" +
            "\\.calibre|\\.para|\\.bodytext|\\.chapter|\\.content|\\.text|\\.[\\w-]+|#[\\w-]+)\\b",
        RegexOption.IGNORE_CASE
    )

    /** 解析 `<style>` 块与外链 CSS 的合并文本。 */
    fun parse(cssText: String): EpubStyleHint {
        var fontSize: Float? = null
        var lineSpacing: Float? = null
        var indent: Float? = null
        var margin: Float? = null
        var justify: Boolean? = null
        var color: String? = null
        var letterSpacing: Float? = null
        var paragraphSpacing: Float? = null
        var fontFamily: String? = null
        var fontWeight: String? = null
        val embedded = LinkedHashSet<String>()
        var columns: Int? = null
        var pageBreak: Boolean? = null

        // @font-face：记录出版物自带字体名与文件，交给阅读页字体导入链路
        Regex("@font-face\\s*\\{([\\s\\S]*?)\\}", RegexOption.IGNORE_CASE)
            .findAll(cssText).forEach { m ->
                val b = m.groupValues[1]
                val fam = Regex("font-family\\s*:\\s*([^;]+)").find(b)?.groupValues?.get(1)
                    ?.trim()?.trim('"', '\'') ?: return@forEach
                val src = Regex("url\\(\\s*['\"]?([^'\")]+)").find(b)?.groupValues?.get(1)
                embedded.add(if (src != null) "$fam|$src" else fam)
            }

        cssText.replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
            .split('}').forEach { chunk ->
                val open = chunk.indexOf('{')
                if (open < 0) return@forEach
                val selector = chunk.substring(0, open).trim()
                if (!selectorRe.containsMatchIn(selector)) return@forEach
                val decl = chunk.substring(open + 1)
                decl.split(';').forEach { raw ->
                    val i = raw.indexOf(':')
                    if (i < 0) return@forEach
                    val key = raw.substring(0, i).trim().lowercase()
                    val v = raw.substring(i + 1).trim().lowercase()
                    when (key) {
                        "font-size" -> fontSize = sizeSp(v) ?: fontSize
                        "line-height" -> lineSpacing = lineHeight(v, fontSize) ?: lineSpacing
                        "text-indent" -> indent = em(v) ?: indent
                        "margin-left", "margin-right", "padding-left", "padding-right" ->
                            margin = maxOf(margin ?: 0f, px(v) ?: 0f).takeIf { it > 0f } ?: margin
                        "margin" -> margin = px(v) ?: margin
                        "text-align" -> justify = when {
                            v.contains("justify") -> true
                            v.contains("left") || v.contains("start") || v.contains("center") -> false
                            else -> justify
                        }
                        "color" -> color = colorHex(v) ?: color
                        "letter-spacing" -> {
                            val n = Regex("([0-9.]+)").find(v)?.groupValues?.get(1)?.toFloatOrNull()
                            if (n != null) letterSpacing = n.coerceIn(-1f, 4f)
                        }
                        "margin-top", "margin-bottom", "padding-top", "padding-bottom" -> {
                            val n = px(v)
                            if (n != null && n > 0f) paragraphSpacing = n.coerceIn(0f, 48f)
                        }
                        "font-family" -> fontFamily = v.split(',')[0].trim().trim('"', '\'')
                        "font-weight" -> fontWeight = v
                        "column-count", "-webkit-column-count" ->
                            columns = Regex("([0-9]+)").find(v)?.groupValues?.get(1)
                                ?.toIntOrNull()?.coerceIn(1, 4) ?: columns
                        "columns" -> columns = Regex("([0-9]+)").find(v)?.groupValues?.get(1)
                            ?.toIntOrNull()?.coerceIn(1, 4) ?: columns
                        "page-break-before", "break-before", "page-break-after" ->
                            pageBreak = !v.contains("avoid", true)
                    }
                }
            }
        return EpubStyleHint(
            fontSize, lineSpacing, indent, margin, justify, color,
            letterSpacing, paragraphSpacing, fontFamily, fontWeight,
            embedded.toList(), columns, pageBreak
        )
    }

    /** 收集 XHTML 内联 `<style>` 与 `<link rel=stylesheet>` 指向的 CSS 文本。 */
    fun collect(html: String, basePath: String, readCss: (String) -> String?): String {
        val sb = StringBuilder()
        Regex("<style[^>]*>([\\s\\S]*?)</style>", RegexOption.IGNORE_CASE)
            .findAll(html).forEach { sb.append(it.groupValues[1]).append('\n') }
        Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(html).forEach { m ->
            val tag = m.value
            if (!tag.contains("stylesheet", true)) return@forEach
            val href = Regex("href\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
                .find(tag)?.groupValues?.get(1) ?: return@forEach
            val dir = basePath.substringBeforeLast('/', "")
            val path = (if (dir.isBlank()) "" else "$dir/") + href.removePrefix("./")
            readCss(path)?.let { sb.append(it).append('\n') }
        }
        // 行内 style="..." 也纳入（EPUB 里常见于 <p style="text-indent:2em">）
        Regex("style\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
            .findAll(html).forEach { sb.append("p{").append(it.groupValues[1]).append("}\n") }
        return sb.toString()
    }

    /** 判断是否为固定版式（pre-paginated）EPUB。 */
    fun isFixedLayout(opf: String, firstXhtml: String): Boolean {
        if (Regex("rendition\\s*:\\s*layout[\\s\\S]{0,120}?pre-paginated",
                RegexOption.IGNORE_CASE).containsMatchIn(opf)) return true
        if (Regex("<meta[^>]*property=[\"']rendition:layout[\"'][^>]*>\\s*pre-paginated",
                RegexOption.IGNORE_CASE).containsMatchIn(opf)) return true
        if (Regex("page-spread-(left|right|center)", RegexOption.IGNORE_CASE)
                .containsMatchIn(opf)) return true
        val viewport = Regex("<meta[^>]*name=[\"']viewport[\"'][^>]*content=[\"']([^\"']+)[\"']",
            RegexOption.IGNORE_CASE).find(firstXhtml)?.groupValues?.get(1) ?: ""
        return viewport.contains("width=", true) && viewport.contains("height=", true)
    }

    private fun sizeSp(v: String): Float? {
        val num = Regex("([0-9.]+)").find(v)?.groupValues?.get(1)?.toFloatOrNull() ?: return null
        return when {
            v.contains("em") || v.contains("rem") -> (num * 16f).coerceIn(10f, 40f)
            v.contains("%") -> (num * 0.16f).coerceIn(10f, 40f)
            v.contains("pt") -> (num * 1.33f).coerceIn(10f, 40f)
            else -> num.coerceIn(10f, 40f)          // px 近似为 sp
        }
    }

    private fun lineHeight(v: String, font: Float?): Float? {
        if (v == "normal") return 1.6f
        val num = Regex("([0-9.]+)").find(v)?.groupValues?.get(1)?.toFloatOrNull() ?: return null
        return when {
            v.contains("%") -> (num / 100f).coerceIn(1.1f, 2.6f)
            v.contains("em") -> num.coerceIn(1.1f, 2.6f)
            v.contains("pt") || v.contains("px") -> (num * 1.33f /
                (font ?: 16f)).coerceIn(1.1f, 2.6f)
            else -> num.coerceIn(1.1f, 2.6f)       // 无单位倍数
        }
    }

    private fun em(v: String): Float? {
        val num = Regex("([0-9.]+)").find(v)?.groupValues?.get(1)?.toFloatOrNull() ?: return null
        return if (v.contains("em")) num.coerceIn(0f, 4f) else (num / 16f).coerceIn(0f, 4f)
    }

    private fun px(v: String): Float? =
        Regex("([0-9.]+)").find(v)?.groupValues?.get(1)?.toFloatOrNull()
            ?.coerceIn(0f, 56f)

    private fun colorHex(v: String): String? {
        val h = Regex("#([0-9a-f]{3}|[0-9a-f]{6})", RegexOption.IGNORE_CASE)
            .find(v)?.groupValues?.get(1) ?: return null
        return if (h.length == 3) "#FF" + h.map { "$it$it" }.joinToString("") else "#FF$h"
    }
}
