package com.yuanbao.reader.reader

import android.graphics.Paint
import com.yuanbao.reader.model.ReadConfig
import kotlin.math.ceil
import kotlin.math.max

data class Page(val lines: List<String>) {
    val text: String get() = lines.joinToString("\n")
    /** 本页实际承载的非空白字符数，用于「全文可达」自检。 */
    val chars: Int get() = lines.sumOf { l -> l.count { !it.isWhitespace() } }
}

/**
 * 基于 Android Paint.breakText 的真实测量分页。
 *
 * v1.2.2 修复「文字显示不全」：
 * - density 由调用方传入设备真实密度，不再硬编码 2.5f；
 * - reservePx 扣除章节标题 / padding / 底部页码 / 插图等装饰占用；
 * - 可用宽度额外留 4% 余量，避免 Compose Text 二次折行把页尾挤出去；
 * - maxLines 再减 1 行做安全余量；
 * - 全文字符守恒：所有段落的每个字符都会进入某一页，不丢弃、不截断。
 */
object Paginator {
    fun paginate(
        paragraphs: List<String>,
        cfg: ReadConfig,
        widthPx: Int,
        heightPx: Int,
        density: Float,
        reservePx: Int = 0
    ): List<Page> {
        if (widthPx <= 0 || heightPx <= 0 || paragraphs.isEmpty()) return emptyList()
        val safeDensity = if (density > 0f) density else 2.5f
        val fontSizePx = max(12f, cfg.fontSize) * safeDensity
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = fontSizePx
            // Paint.letterSpacing 的单位是 em，与 Compose 的 sp 字距换算一致
            letterSpacing = cfg.letterSpacing / max(12f, cfg.fontSize)
        }
        val marginPx = cfg.pageMargin * safeDensity
        val lineHeightPx = fontSizePx * cfg.lineSpacing
        val indentPx = if (cfg.firstLineIndent > 0f) fontSizePx * cfg.firstLineIndent else 0f

        // 宽度留 4% 余量：宁可每行少一两个字，也不让 Compose 再折行
        val availW = max(80f, (widthPx - 2 * marginPx) * 0.96f)
        val usableH = max(lineHeightPx * 2, heightPx - 2 * marginPx - reservePx)
        // 再减一行安全余量，保证页尾绝不越界
        val maxLines = max(1, (usableH / lineHeightPx).toInt() - 1)
        val gapLines = ceil(cfg.paragraphSpacing * safeDensity / lineHeightPx).toInt()
            .coerceIn(0, maxOf(0, maxLines - 1))

        val pages = mutableListOf<Page>()
        var current = mutableListOf<String>()
        val measured = FloatArray(1)

        fun flush() {
            if (current.isNotEmpty()) {
                // 去掉尾部纯空行，避免空行占满一页导致「翻过去像空白」
                val trimmed = current.dropLastWhile { it.isEmpty() }
                if (trimmed.isNotEmpty()) pages.add(Page(trimmed))
                current = mutableListOf()
            }
        }

        fun wrap(para: String) {
            var rest = para
            var first = true
            while (rest.isNotEmpty()) {
                val w = availW - if (first) indentPx else 0f
                val n = paint.breakText(rest, true, w, measured)
                    .coerceIn(1, rest.length)
                val part = rest.substring(0, n)
                // 首行缩进已由 ContentPipeline.paragraphs 的「　　」前置完成，
                // 这里不再追加，否则首行实际宽度会超出预留 indentPx 而被二次折行
                current.add(part)
                if (current.size >= maxLines) flush()
                rest = rest.substring(part.length)
                first = false
            }
        }

        for (p in paragraphs) {
            if (current.isNotEmpty() && current.size + gapLines + 1 > maxLines) flush()
            repeat(gapLines) { if (current.size < maxLines) current.add("") }
            wrap(p)
        }
        flush()
        return if (pages.isEmpty()) {
            listOf(Page(listOf(paragraphs.firstOrNull() ?: "")))
        } else pages
    }

    /** 自检：分页后总字符数应等于原文去除换行/空白后的字符数。 */
    fun coverage(paragraphs: List<String>, pages: List<Page>): Pair<Int, Int> {
        val src = paragraphs.sumOf { p -> p.count { !it.isWhitespace() } }
        return src to pages.sumOf { it.chars }
    }
}
