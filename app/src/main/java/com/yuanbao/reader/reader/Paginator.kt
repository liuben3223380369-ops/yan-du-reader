package com.yuanbao.reader.reader

import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import com.yuanbao.reader.model.ReadConfig
import java.io.File

/** 一页 = 原文的一个连续切片（不重排、不改写），字符守恒可逐字核对。 */
data class Page(val text: String) {
    val chars: Int get() = text.count { !it.isWhitespace() }
}

/**
 * 影响排版结果的全量环境快照。任何一个字段变化都必须让分页重算。
 *
 * 这是 v1.3.0 的核心：以前只把 cfg 和宽高当 key，系统字体缩放、
 * 密度、字体异步加载、横竖屏、窗口尺寸等级变化时缓存不失效，
 * 布局保持陈旧值然后溢出裁切 —— 与 RN Dynamic Type 的已知缺陷同源。
 */
data class LayoutKey(
    val bookId: String,
    val chapterIndex: Int,
    val widthPx: Int,
    val heightPx: Int,
    val density: Float,
    val fontScale: Float,
    val fontSize: Float,
    val lineSpacing: Float,
    val letterSpacing: Float,
    val pageMargin: Float,
    val justify: Boolean,
    val traditional: Boolean,
    val fontPath: String,
    val fontFamilyId: Int,
    val lineBreakTier: Int,
    val orientation: Int,
    val windowClass: String,
    val heightCorrectionPx: Int,
    val revision: Int
)

/**
 * 同引擎动态排版。
 *
 * v1.3.0 用 `TextMeasurer` 取代 `Paint.breakText`：测量与 `Text` 渲染共用
 * 同一个 `TextStyle` + 同一 `Density` + 同一 `Constraints`，按
 * `TextLayoutResult.getLineEnd()` 取系统真实断行位置切页，
 * 从根上消除「测一套、渲染另一套」导致的二次折行与页尾裁切。
 */
object Paginator {

    /** 每次只测量一个窗口，不把 15 万字整章一次性丢给排版引擎。 */
    private const val WINDOW_CHARS = 2400

    /** 按每屏可容纳的全角字数选断行策略：窄栏宽松、长行高质量（含 CJK 避头尾）。 */
    fun lineBreakTier(charsPerLine: Int): Int = when {
        charsPerLine < 14 -> 0
        charsPerLine < 32 -> 1
        else -> 2
    }

    fun lineBreakFor(tier: Int): LineBreak = when (tier) {
        0 -> LineBreak.Heading      // 窄栏：宽松规则，避免频繁断行
        1 -> LineBreak.Simple       // 中等行长：快速、最小重排
        else -> LineBreak.Paragraph // 长行：高质量，含中日韩避头尾规则
    }

    fun buildFontFamily(path: String): Pair<FontFamily, Int> {
        if (path.isBlank()) return FontFamily.Default to 0
        return try {
            val f = File(path)
            if (!f.exists()) FontFamily.Default to 0
            else FontFamily(listOf(Font(f))) to (path.hashCode() xor f.lastModified().hashCode())
        } catch (e: Exception) { FontFamily.Default to 0 }
    }

    /** 测量与渲染必须共用这一个对象，禁止一边用参数、一边用 style。 */
    fun buildStyle(
        base: TextStyle,
        cfg: ReadConfig,
        fontFamily: FontFamily,
        tier: Int,
        color: androidx.compose.ui.graphics.Color
    ): TextStyle = base.merge(
        TextStyle(
            fontSize = cfg.fontSize.sp,
            lineHeight = (cfg.fontSize * cfg.lineSpacing).sp,
            letterSpacing = cfg.letterSpacing.sp,
            textAlign = if (cfg.justify) TextAlign.Justify else TextAlign.Start,
            textIndent = TextIndent(
                firstLine = (cfg.firstLineIndent * cfg.fontSize).sp,
                restLine = 0.sp
            ),
            lineBreak = lineBreakFor(tier),
            fontFamily = fontFamily,
            color = color
        )
    )

    /**
     * 增量分页：窗口测量 → `getLineForVerticalPosition` 找视口末行 →
     * `getLineEnd` 取真实字符偏移 → 切页 → 剩余文本继续。
     * 全文每个字符都会落入某一页，绝不丢弃。
     */
    fun paginate(
        measurer: TextMeasurer,
        fullText: String,
        style: TextStyle,
        maxWidthPx: Int,
        maxHeightPx: Float
    ): List<Page> {
        if (fullText.isEmpty() || maxWidthPx <= 0 || maxHeightPx <= 0f)
            return listOf(Page(fullText))
        val width = maxWidthPx.coerceAtLeast(80)
        val height = maxHeightPx.coerceAtLeast(1f)
        val constraints = Constraints(maxWidth = width)
        val pages = mutableListOf<Page>()
        var offset = 0
        var guard = 0

        while (offset < fullText.length && guard++ < 200_000) {
            val end = (offset + WINDOW_CHARS).coerceAtMost(fullText.length)
            val window = fullText.substring(offset, end)
            val lr = measurer.measure(text = window, style = style, constraints = constraints)
            if (lr.lineCount == 0) break

            // 视口底边落在哪一行；再按实际 lineBottom 回退，宁可少一行也不越界
            var line = lr.getLineForVerticalPosition(height - 0.5f)
                .coerceIn(0, lr.lineCount - 1)
            while (line > 0 && lr.getLineBottom(line) > height) line--

            var cut = lr.getLineEnd(line).coerceIn(1, window.length)
            // 若整段窗口都放得下，直接整段成页；否则按真实行末切
            if (lr.getLineBottom(line) <= height && line == lr.lineCount - 1) cut = window.length
            if (cut <= 0) cut = 1

            val slice = window.substring(0, cut)
            pages.add(Page(slice))
            offset += cut
            // 防死循环：切点必须推进
            if (cut == 0) offset++
        }
        if (pages.isEmpty()) pages.add(Page(fullText))
        return pages
    }

    fun coverage(fullText: String, pages: List<Page>): Pair<Int, Int> =
        fullText.count { !it.isWhitespace() } to pages.sumOf { it.chars }
}

/** 最近若干章的分页结果缓存：翻章不重排，环境 key 变化时自动失效。 */
object PageCache {
    private data class Entry(val key: LayoutKey, val pages: List<Page>)
    private val map = LinkedHashMap<String, Entry>()
    private const val MAX = 8

    private fun slot(k: LayoutKey) = "${k.bookId}#${k.chapterIndex}"

    @Synchronized
    fun get(k: LayoutKey): List<Page>? = map[slot(k)]?.takeIf { it.key == k }?.pages

    @Synchronized
    fun put(k: LayoutKey, pages: List<Page>) {
        map[slot(k)] = Entry(k, pages)
        while (map.size > MAX) map.remove(map.keys.firstOrNull() ?: return)
    }

    @Synchronized
    fun invalidate(bookId: String) {
        map.keys.toList().filter { it.startsWith("$bookId#") }.forEach { map.remove(it) }
    }
}
