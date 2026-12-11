package com.yuanbao.reader.source

import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/**
 * 真 DOM 选择器底座（v4.5，MIT jsoup）。
 *
 * 对照安装包结构层观察：成熟阅读器是 `org/jsoup` + 全量 Rhino 的 DOM 求值；
 * 砚读之前 `selectBlocks()` 是「OPEN_TAG 正则 + 手写闭合标签查找」的近似实现，
 * 伪类 / 属性选择器 / 索引集合 / 后代组合 / 嵌套结构只能部分命中 —— 这是 0 命中
 * 与 RULE_ERR 的主要来源。这里把 legado 简写方言翻译成标准 CSS 后交给 jsoup，
 * 解析失败再降级回自研实现，不破坏已有书源。
 *
 * 中性通用组件：只解析「使用者导入的规则 + 该规则返回的 HTML」，不含任何站点专用逻辑。
 */
object JsoupSelector {

    /** 只对真 HTML 走 DOM 解析；JSON / 纯文本留给原有路径。 */
    fun looksHtml(s: String): Boolean {
        if (s.isBlank()) return false
        val t = s.trimStart()
        return t.startsWith("<") ||
            (t.contains('<') && Regex("</?[a-zA-Z][^>]*>").containsMatchIn(s))
    }

    private val EXCL = Regex("""\[!([^\]]+)]""")
    private val IDX = Regex("""\.(-?\d+)$""")
    private val ATTR_EQ = Regex("""\[([\w-]+)\s*=\s*["']?([^"'\]]+)["']?]""")

    data class Plan(val css: String, val index: Int?, val exclude: List<Int>)

    /** 把单段 legado 选择器翻译成 jsoup CSS；无法翻译时返回 null 走 legacy。 */
    fun plan(selRaw: String): Plan? {
        var sel = selRaw.trim()
        if (sel.isBlank()) return null

        val exclude = EXCL.find(sel)?.groupValues?.get(1)
            ?.split(",")?.mapNotNull { it.trim().toIntOrNull() } ?: emptyList()
        sel = EXCL.replace(sel, "").trim()

        val index = IDX.find(sel)?.groupValues?.get(1)?.toIntOrNull()
        if (index != null) sel = IDX.replace(sel, "").trim()
        // 只写了 [!0,-1] 这类排除而没有选择器时，取 body 顶层元素，
        // 避免 doc.select("*") 把 jsoup 自动补全的 html/head/body 也当成书块。
        if (sel.isBlank()) return Plan("body > *", index, exclude)

        val css = when {
            sel.startsWith("class.") -> "." + escape(sel.removePrefix("class."))
            sel.startsWith("id.") -> "#" + escape(sel.removePrefix("id."))
            sel.startsWith("tag.") -> sel.removePrefix("tag.").let { if (it == "*") "*" else it }
            sel.startsWith("[") -> {
                val m = ATTR_EQ.find(sel)
                if (m != null) "[${m.groupValues[1]}=\"${m.groupValues[2].trim()}\"]" else sel
            }
            sel.startsWith(".") || sel.startsWith("#") || sel.startsWith("*") ||
                sel.contains(" ") || sel.contains(">") || sel.contains(":") ||
                sel.contains("[") -> sel
            sel.first().isLetter() -> sel
            else -> return null
        }
        return Plan(css, index, exclude)
    }

    private fun escape(s: String): String =
        s.trim().replace(Regex("""[^\w-]""")) { "\\" + it.value }

    /** 返回命中元素的 outerHtml 块；空列表表示未命中（调用方降级到 legacy）。 */
    fun select(html: String, selRaw: String): List<String> {
        if (!looksHtml(html)) return emptyList()
        val p = plan(selRaw) ?: return emptyList()
        return try {
            val doc = Jsoup.parse(html.take(600_000))
            val all = doc.select(p.css)
            var list: List<Element> = when {
                p.index == null -> all.toList()
                else -> {
                    val i = if (p.index < 0) all.size + p.index else p.index
                    listOfNotNull(all.getOrNull(i))
                }
            }
            if (p.exclude.isNotEmpty()) {
                val size = list.size
                list = list.filterIndexed { i, _ ->
                    !p.exclude.contains(i) && !p.exclude.contains(i - size)
                }
            }
            list.map { it.outerHtml() }.filter { it.isNotBlank() }
        } catch (e: Throwable) {
            emptyList()
        }
    }
}
