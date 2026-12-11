package com.yuanbao.reader.content

import com.yuanbao.reader.model.ReplaceRule
import com.yuanbao.reader.source.ChineseConvert
import com.yuanbao.reader.source.RuleEvaluator

/** 正文流水线：抓取 → 编码探测解码 → 净化 → 简繁 → 分段 → 缓存。 */
object ContentPipeline {

    fun decode(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0].toInt() == 0xEF && bytes[1].toInt() == 0xBB && bytes[2].toInt() == 0xBF)
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        if (bytes.size >= 2 && bytes[0].toInt() == 0xFF && bytes[1].toInt() == 0xFE)
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        if (bytes.size >= 2 && bytes[0].toInt() == 0xFE && bytes[1].toInt() == 0xFF)
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        val utf8 = String(bytes, Charsets.UTF_8)
        // 出现大量替换字符说明不是 UTF-8，回退 GBK
        val bad = utf8.count { it == '\uFFFD' }
        return if (bad > 2) try { String(bytes, charset("GBK")) } catch (e: Exception) { utf8 } else utf8
    }

    fun purify(raw: String, rules: List<ReplaceRule>, scope: String = "global", targetId: String = ""): String {
        var text = raw
        for (r in rules.filter { it.enabled }.sortedBy { it.order }) {
            val applies = when (r.scope) {
                "global" -> true
                "source" -> scope == "source" && r.targetId == targetId
                "book" -> scope == "book" && r.targetId == targetId
                else -> true
            }
            if (!applies || r.pattern.isBlank()) continue
            text = try {
                RuleEvaluator.safeRegex(r.pattern, RegexOption.DOT_MATCHES_ALL)
                    ?.let { text.replace(it, r.replacement) } ?: text
            } catch (e: Exception) { text }
        }
        // 常见广告段与空白噪声
        text = text
            .replace(Regex("[\u00A0\u3000]+"), " ")
            .replace(Regex("\\r\\n?"), "\n")
            .replace(Regex("[ \\t]+\n"), "\n")
            .replace(Regex("\n{3,}"), "\n\n")
            .replace(Regex("(本章未完|请收藏|最新网址|记住本站|手机阅读|免费阅读|加入书签|上一页|下一页)[^\\n]{0,40}"), "")
            .trim()
        return text
    }

    fun paragraphs(text: String, traditional: Boolean): List<String> {
        val t = if (traditional) ChineseConvert.toTraditional(text) else text
        return t.split(Regex("\n+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { line ->
                when {
                    // 标题 / 日期行不缩进，正文段保留中文首行缩进
                    line.startsWith("### ") -> line.removePrefix("### ").trim()
                    line.startsWith("## ") -> line.removePrefix("## ").trim()
                    line.startsWith("# ") -> line.removePrefix("# ").trim()
                    line.startsWith("〔") && line.endsWith("〕") && line.length < 40 -> line
                    line.length > 2 -> "　　$line"
                    else -> line
                }
            }
    }

    /**
     * TXT 智能切章。
     * 先走民间合集归一化（## 篇名 / 卷 / 粘连小节 / 日期），按 `## ` 切出篇级目录；
     * 不是合集时回退到「第X章/卷/回/节/篇/部/集/话」与 Chapter 的独占行匹配。
     */
    fun smartChapters(text: String): List<Pair<String, String>> {
        val norm = CorpusNormalizer.normalize(text)
        val src = norm.text

        val mdHead = Regex("^##\\s+(.+)$", RegexOption.MULTILINE)
        val md = mdHead.findAll(src).toList()
        if (md.size >= 3) {
            val out = mutableListOf<Pair<String, String>>()
            val pre = src.substring(0, md.first().range.first).trim()
            if (pre.isNotEmpty()) out.add("卷首" to pre)
            md.forEachIndexed { i, m ->
                val end = if (i + 1 < md.size) md[i + 1].range.first else src.length
                val title = m.groupValues[1].trim()
                val body = src.substring(m.range.last + 1, end).trim()
                out.add(title to body)
            }
            return out
        }

        val head = Regex(
            "^\\s*(第[零〇一二三四五六七八九十百千万0-9]+[章卷回节篇部集话]\\s*[^\\n]{0,60}|" +
                "Chapter\\s+\\d+[^\\n]{0,60}|" +
                "[0-9]{1,4}[、.．][^\\n]{1,40}|" +
                "序章|楔子|尾声|番外[^\\n]{0,40})\\s*$",
            RegexOption.MULTILINE
        )
        val ms = head.findAll(src).toList()
        if (ms.isEmpty()) return listOf("全文" to src)
        val out = mutableListOf<Pair<String, String>>()
        if (ms.first().range.first > 0) {
            val pre = src.substring(0, ms.first().range.first).trim()
            if (pre.isNotEmpty()) out.add("开篇" to pre)
        }
        ms.forEachIndexed { i, m ->
            val start = m.range.first
            val end = if (i + 1 < ms.size) ms[i + 1].range.first else src.length
            out.add(m.value.trim() to src.substring(start + m.value.length, end).trim())
        }
        return out
    }

    /** 从 HTML 片段中抽正文：优先常见容器，其次全文去标签。 */
    fun extractBody(html: String): String {
        val candidates = listOf(
            Regex("<div[^>]*id=[\"']content[\"'][^>]*>([\\s\\S]*?)</div>", RegexOption.IGNORE_CASE),
            Regex("<div[^>]*class=[\"'][^\"']*content[^\"']*[\"'][^>]*>([\\s\\S]*?)</div>", RegexOption.IGNORE_CASE),
            Regex("<article[^>]*>([\\s\\S]*?)</article>", RegexOption.IGNORE_CASE)
        )
        for (c in candidates) {
            val m = c.find(html)
            if (m != null) return RuleEvaluator.stripTags(m.groupValues[1])
        }
        return RuleEvaluator.stripTags(html)
    }
}
