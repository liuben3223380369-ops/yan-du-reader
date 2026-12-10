package com.yuanbao.reader.source

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.min

/** 规则求值上下文：上一步结果、变量、请求头、当前 URL。按书源隔离，不跨源泄漏。 */
class EvalContext(
    var content: String = "",
    var baseUrl: String = "",
    val vars: MutableMap<String, String> = mutableMapOf(),
    val headers: MutableMap<String, String> = mutableMapOf()
)

/**
 * 自研规则求值器。支持 CSS 选择器 / XPath 简化 / JSONPath / 正则 / 变量 / 受限脚本五种求值方式。
 * 规则可用 `|` 串联，前一步输出作为后一步输入；`##` 表示拼接全部匹配。
 * 不含任何第三方实现代码。
 */
object RuleEvaluator {

    private val TAG = Regex("<([a-zA-Z][\\w-]*)([^>]*)>(.*?)</\\1>", RegexOption.DOT_MATCHES_ALL)
    private val ATTR = Regex("([\\w-]+)\\s*=\\s*[\"']([^\"']*)[\"']")

    fun eval(rule: String?, ctx: EvalContext): String {
        if (rule.isNullOrBlank()) return ""
        var r = interpolate(rule.trim(), ctx)
        for (step in splitSteps(r)) {
            r = evalStep(step, ctx)
            ctx.content = r
        }
        return r
    }

    /** 按 | 切步骤，但保留引号内部的 |（JS 正则与字符串里很常见）。 */
    private fun splitSteps(rule: String): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var quote: Char? = null
        for (c in rule) {
            when {
                c == '\'' || c == '"' -> {
                    if (quote == null) quote = c else if (quote == c) quote = null
                    sb.append(c)
                }
                c == '|' && quote == null -> {
                    if (sb.isNotBlank()) out.add(sb.toString().trim())
                    sb.clear()
                }
                else -> sb.append(c)
            }
        }
        if (sb.isNotBlank()) out.add(sb.toString().trim())
        return out.filter { it.isNotEmpty() }
    }

    private fun interpolate(s: String, ctx: EvalContext): String {
        var out = s
        val re = Regex("\\{\\{([^}]+)}}")
        re.findAll(s).forEach { m ->
            val key = m.groupValues[1].trim()
            val value = ctx.vars[key] ?: when (key) {
                "baseUrl" -> ctx.baseUrl
                "result" -> ctx.content
                else -> ""
            }
            out = out.replace(m.value, value)
        }
        return out
    }

    private fun evalStep(step: String, ctx: EvalContext): String {
        return when {
            step.startsWith("@put:") || step.startsWith("put:") -> {
                val body = step.substringAfter(":")
                val key = body.substringBefore("=")
                val value = eval(body.substringAfter("=", ""), EvalContext(ctx.content, ctx.baseUrl, ctx.vars, ctx.headers))
                ctx.vars[key] = value
                ctx.content
            }
            step.startsWith("@get:") || step.startsWith("get:") -> {
                ctx.vars[step.substringAfter(":")] ?: ""
            }
            step.startsWith("@js:") || step.startsWith("js:") -> {
                val body = step.substringAfter(":")
                JsSandbox.eval(body, ctx.content, ctx.baseUrl, ctx.vars)
                    .ifBlank { evalSafeJs(body, ctx.content) }
            }
            step.startsWith("@css:") || step.startsWith("css:") -> css(step.substringAfter(":"), ctx.content)
            step.startsWith("@xpath:") || step.startsWith("xpath:") -> xpath(step.substringAfter(":"), ctx.content)
            step.startsWith("@json:") || step.startsWith("json:") -> jsonPath(step.substringAfter(":"), ctx.content)
            step.startsWith("@regex:") || step.startsWith("regex:") -> regex(step.substringAfter(":"), ctx.content)
            step.startsWith("@text:") || step.startsWith("text:") -> stripTags(ctx.content)
            step.startsWith("@url:") || step.startsWith("url:") -> resolve(step.substringAfter(":"), ctx.baseUrl)
            step.startsWith("@") -> css(step, ctx.content)
            else -> step
        }
    }

    /** CSS 简化选择器：支持 tag、.class、#id、tag.class、@attr 与 class.xxx@tag.a@href 链式写法。 */
    fun css(selector: String, html: String): String {
        if (selector.isBlank()) return stripTags(html)
        val chain = selector.split("@").map { it.trim() }.filter { it.isNotEmpty() }
        var pool = listOf(html)
        var wantAttr: String? = null
        for (part in chain) {
            if (isAttrName(part)) {
                wantAttr = part.removePrefix("attr:")
            } else {
                pool = pool.flatMap { selectBlocks(it, part) }
            }
        }
        val results = pool.map { block ->
            if (wantAttr != null) attrOf(block, wantAttr!!) else stripTags(block)
        }.filter { it.isNotBlank() }
        return results.joinToString("\n")
    }

    private val KNOWN_ATTRS = setOf(
        "href", "src", "text", "text()", "content", "alt", "title", "value",
        "data-original", "data-src", "data-url", "style", "class", "id", "name"
    )

    private fun isAttrName(part: String): Boolean =
        part.startsWith("attr:") || part in KNOWN_ATTRS || part.startsWith("data-")

    /** 返回规则命中的原始 HTML 块列表，供书源逐块解析 name / author / url 等字段。 */
    fun selectList(selector: String, html: String): List<String> {
        if (selector.isBlank()) return listOf(html)
        val chain = selector.split("@").map { it.trim() }.filter { it.isNotEmpty() && !isAttrName(it) }
        var pool = listOf(html)
        for (part in chain) pool = pool.flatMap { selectBlocks(it, part) }
        return pool.ifEmpty { listOf(html) }
    }

    private fun selectBlocks(html: String, sel: String): List<String> {
        val tag = sel.substringBefore(".").substringBefore("#").takeIf { it.isNotEmpty() && it[0].isLetter() }
        val cls = sel.substringAfter(".", "").substringBefore("#").takeIf { sel.contains(".") }
        val id = sel.substringAfter("#", "").takeIf { sel.contains("#") }
        val out = mutableListOf<String>()
        TAG.findAll(html).forEach { m ->
            val name = m.groupValues[1]
            val attrs = m.groupValues[2]
            if (tag != null && !name.equals(tag, true) && tag != "*") return@forEach
            if (cls != null && !ATTR.findAll(attrs).any { it.groupValues[1] == "class" && it.groupValues[2].split(Regex("\\s+")).contains(cls) }) return@forEach
            if (id != null && !ATTR.findAll(attrs).any { it.groupValues[1] == "id" && it.groupValues[2] == id }) return@forEach
            out.add(m.value)
        }
        return out
    }

    private fun attrOf(block: String, attr: String): String {
        val open = block.substringBefore(">") + ">"
        if (attr == "text" || attr == "text()") return stripTags(block)
        return ATTR.findAll(open).firstOrNull { it.groupValues[1].equals(attr, true) }
            ?.let { it.groupValues[2] } ?: ""
    }

    /** XPath 简化：把 //tag[@class="x"]/a/text() 转成等价的 CSS 链。 */
    fun xpath(expr: String, html: String): String {
        val segs = expr.trim().trimStart('/').split('/').filter { it.isNotEmpty() }
        if (segs.isEmpty()) return stripTags(html)
        val last = segs.last()
        val wantText = last == "text()" || last.startsWith("text")
        val wantAttr = if (last.startsWith("@")) last.removePrefix("@") else null
        val parts = segs.dropLast(if (wantText || wantAttr != null) 1 else 0).map { s ->
            val tag = s.substringBefore("[")
            val cls = Regex("class\\s*=\\s*[\"']([^\"']+)[\"']").find(s)?.let { it.groupValues[1] }
            buildString {
                if (tag.isNotBlank() && tag != "*") append(tag)
                if (cls != null) append(".").append(cls)
            }.ifEmpty { "*" }
        }
        val sel = parts.joinToString("@") + if (wantAttr != null) "@$wantAttr" else ""
        return css(sel.ifBlank { "@text" }, html)
    }

    /** JSONPath：支持 $.a.b[*].c、[0]、[*]，返回多行文本。 */
    fun jsonPath(path: String, raw: String): String {
        return try {
            val root = if (raw.trimStart().startsWith("[")) JSONArray(raw) else JSONObject(raw)
            val tokens = path.trim().removePrefix("$").trimStart('.')
                .replace(Regex("\\[(\\d+)]"), ".$1")
                .replace(Regex("\\[\\*]"), "[]")
                .split('.').filter { it.isNotEmpty() }
            val values = mutableListOf<Any?>()
            walk(root, tokens, 0, values)
            values.mapNotNull { v ->
                when (v) {
                    is JSONObject -> v.toString()
                    is JSONArray -> v.toString()
                    null -> null
                    else -> v.toString()
                }
            }.joinToString("\n")
        } catch (e: Exception) {
            ""
        }
    }

    private fun walk(node: Any?, tokens: List<String>, i: Int, out: MutableList<Any?>) {
        if (node == null) return
        if (i >= tokens.size) { out.add(node); return }
        val t = tokens[i]
        if (t == "[]") {
            when (node) {
                is JSONArray -> for (k in 0 until node.length()) walk(node.opt(k), tokens, i + 1, out)
                is JSONObject -> for (k in node.keys()) walk(node.opt(k), tokens, i + 1, out)
            }
            return
        }
        when (node) {
            is JSONObject -> walk(node.opt(t), tokens, i + 1, out)
            is JSONArray -> {
                val idx = t.toIntOrNull()
                if (idx != null) walk(node.opt(idx), tokens, i + 1, out)
                else for (k in 0 until node.length()) walk(node.optJSONObject(k)?.opt(t), tokens, i + 1, out)
            }
        }
    }

    fun regex(pattern: String, raw: String): String {
        return try {
            val multi = pattern.contains("##")
            val p = pattern.replace("##", "")
            val re = Regex(p, setOf(RegexOption.DOT_MATCHES_ALL))
            val ms = re.findAll(raw.take(400_000)).toList()
            if (ms.isEmpty()) return ""
            if (multi) ms.joinToString("\n") { m -> if (m.groupValues.size > 1) m.groupValues[1] else m.groupValues[0] }
            else {
                val m = ms.first()
                if (m.groupValues.size > 1) m.groupValues[1] else m.groupValues[0]
            }
        } catch (e: Exception) {
            ""
        }
    }

    /**
     * 受限脚本求值：只提供白名单字符串函数，不执行任意 JS、不开放网络与文件。
     * 完整 JS 沙箱（QuickJS / Rhino）为后续可插拔扩展点，接口已隔离在此。
     */
    fun evalSafeJs(expr: String, input: String): String {
        var v = input
        val calls = Regex("(\\w+)\\(([^)]*)\\)").findAll(expr)
        for (c in calls) {
            val fn = c.groupValues[1]
            val args = c.groupValues[2].split(",").map { it.trim().trim('\'', '"') }
            v = when (fn) {
                "trim" -> v.trim()
                "upper" -> v.uppercase()
                "lower" -> v.lowercase()
                "replace" -> if (args.size >= 2) v.replace(args[0], args[1]) else v
                "regexReplace" -> if (args.size >= 2) try { v.replace(Regex(args[0]), args[1]) } catch (e: Exception) { v } else v
                "substring" -> {
                    val a = args.getOrNull(0)?.toIntOrNull() ?: 0
                    val b = args.getOrNull(1)?.toIntOrNull() ?: v.length
                    if (a in 0..v.length) v.substring(a, min(b, v.length)) else v
                }
                "stripTags" -> stripTags(v)
                "traditional" -> ChineseConvert.toTraditional(v)
                "simplified" -> ChineseConvert.toSimplified(v)
                "result" -> input
                else -> v
            }
        }
        return v
    }

    fun stripTags(s: String): String = s
        .replace(Regex("<script[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), "")
        .replace(Regex("<style[\\s\\S]*?</style>", RegexOption.IGNORE_CASE), "")
        .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("</p>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("<[^>]+>"), "")
        .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
        .replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
        .replace(Regex("[ \\t]+"), " ")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()

    fun resolve(url: String, base: String): String {
        if (url.startsWith("http://") || url.startsWith("https://")) return url
        if (url.startsWith("//")) return "https:$url"
        if (url.startsWith("/")) {
            val u = java.net.URI(base)
            return "${u.scheme}://${u.authority}$url"
        }
        return base.substringBeforeLast("/", base) + "/" + url.removePrefix("./")
    }
}

/** 简繁转换：常用字映射表（可后续扩展为全量表），双向可逆。 */
object ChineseConvert {
    private val pairs = listOf(
        "书" to "書", "读" to "讀", "说" to "說", "话" to "話", "语" to "語", "文" to "文",
        "电" to "電", "脑" to "腦", "开" to "開", "关" to "關", "门" to "門", "问" to "問",
        "间" to "間", "时" to "時", "实" to "實", "现" to "現", "发" to "發", "现" to "現",
        "长" to "長", "风" to "風", "云" to "雲", "车" to "車", "马" to "馬", "鸟" to "鳥",
        "龙" to "龍", "凤" to "鳳", "华" to "華", "国" to "國", "图" to "圖", "书" to "書",
        "页" to "頁", "内" to "內", "容" to "容", "简" to "簡", "体" to "體", "繁" to "繁",
        "转" to "轉", "换" to "換", "换" to "換", "网络" to "網路", "络" to "絡",
        "离" to "離", "线" to "線", "缓存" to "快取", "进" to "進", "度" to "度",
        "同" to "同", "步" to "步", "设" to "設", "置" to "置", "主" to "主", "题" to "題",
        "笔" to "筆", "记" to "記", "统计" to "統計", "计" to "計", "划" to "劃",
        "无" to "無", "广" to "廣", "告" to "告", "净" to "淨", "化" to "化",
        "来" to "來", "源" to "源", "换" to "換", "选" to "選", "择" to "擇",
        "预" to "預", "设" to "設", "翻" to "翻", "页" to "頁", "动" to "動", "效" to "效",
        "纸" to "紙", "张" to "張", "边" to "邊", "际" to "際", "对" to "對", "齐" to "齊",
        "护" to "護", "眼" to "眼", "听" to "聽", "书" to "書", "声" to "聲",
        "数" to "數", "据" to "據", "库" to "庫", "服" to "服", "务" to "務", "器" to "器",
        "自" to "自", "托" to "託", "管" to "管", "连" to "連", "接" to "接",
        "认" to "認", "证" to "證", "密" to "密", "钥" to "鑰", "帐" to "帳", "号" to "號"
    )
    private val s2t = pairs.toMap()
    private val t2s = pairs.associate { (a, b) -> b to a }

    fun toTraditional(s: String): String = s.map { s2t[it.toString()] ?: it.toString() }.joinToString("")
    fun toSimplified(s: String): String = s.map { t2s[it.toString()] ?: it.toString() }.joinToString("")
}
