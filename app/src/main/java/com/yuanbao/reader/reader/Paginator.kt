package com.yuanbao.reader.reader

import android.graphics.Paint
import com.yuanbao.reader.model.ReadConfig
import kotlin.math.ceil
import kotlin.math.max

data class Page(val lines: List<String>) {
    val text: String get() = lines.joinToString("\n")
}

/** 基于 Android Paint.breakText 的真实测量分页，不是按字数估算。 */
object Paginator {
    fun paginate(
        paragraphs: List<String>,
        cfg: ReadConfig,
        widthPx: Int,
        heightPx: Int,
        density: Float = 2.5f
    ): List<Page> {
        if (widthPx <= 0 || heightPx <= 0 || paragraphs.isEmpty()) return emptyList()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = max(12f, cfg.fontSize) * density
            letterSpacing = cfg.letterSpacing / max(12f, cfg.fontSize)
        }
        val margin = cfg.pageMargin * density
        val lineHeight = paint.textSize * cfg.lineSpacing
        val indent = if (cfg.firstLineIndent > 0f) paint.textSize * cfg.firstLineIndent else 0f
        val availW = max(80f, widthPx - 2 * margin)
        val availH = max(lineHeight * 2, heightPx - 2 * margin)
        val maxLines = max(1, (availH / lineHeight).toInt())
        val gapLines = ceil(cfg.paragraphSpacing * density / lineHeight).toInt().coerceAtLeast(0)

        val pages = mutableListOf<Page>()
        var current = mutableListOf<String>()
        val measured = FloatArray(1)

        fun flush() {
            if (current.isNotEmpty()) { pages.add(Page(current.toList())); current = mutableListOf() }
        }

        fun wrap(para: String, firstIndent: Float) {
            var rest = para
            var first = true
            while (rest.isNotEmpty()) {
                val w = availW - if (first) firstIndent else 0f
                val n = paint.breakText(rest, true, w, measured).coerceAtLeast(1)
                val part = rest.substring(0, n.coerceAtMost(rest.length))
                current.add(if (first && firstIndent > 0f) "　$part" else part)
                if (current.size >= maxLines) flush()
                rest = rest.substring(part.length)
                first = false
            }
        }

        for (p in paragraphs) {
            if (current.size + gapLines + 1 >= maxLines && current.isNotEmpty()) flush()
            repeat(gapLines) { if (current.size < maxLines) current.add("") }
            wrap(p, indent)
        }
        flush()
        return if (pages.isEmpty()) listOf(Page(listOf(paragraphs.firstOrNull() ?: ""))) else pages
    }
}
