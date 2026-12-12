package com.yuanbao.reader.source

import com.yuanbao.reader.model.BookSource
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.min

/** 规则求值上下文：上一步结果、变量、请求头、当前 URL。按书源隔离，不跨源泄漏。 */
class EvalContext(
    var content: String = "",
    var baseUrl: String = "",
    val vars: MutableMap<String, String> = mutableMapOf(),
    val headers: MutableMap<String, String> = mutableMapOf(),
    /** v5.2：当前源的公共 JS 库与元数据，随上下文传到每一次沙箱求值。 */
    val jsLib: String = "",
    val source: BookSource? = null
) {
    fun fork() = EvalContext(content, baseUrl, vars, headers, jsLib, source)
}

/**
 * 自研规则求值器（净室实现，不含任何第三方源码）。
 *
 * 兼容两套方言：
 * - 砚读原生：`@css:` / `@xpath:` / `@json:` / `@js:` / `@put:` / `@get:`，`|` 串联。
 * - legado 通用书源：`class.x` / `id.x` / `tag.a.0` / `[!0,-1]` 排除索引 /
 *   `[property="x"]@content` 属性选择器 / `@html` / `@text` / `||` 择优 / `&&` 拼接 /
 *   `##正则##替换` 净化 / `{{$.a..b}}` JSONPath 插值 / 裸 JS 片段 / JSON 对象字段直取。
 *
 * `java.*` 由 [LegadoJava] 以纯 JS 函数提供，`@js:` 走 [JsSandbox] 的隔离沙箱。
 */
object RuleEvaluator {

    private val OPEN_TAG = Regex("<([a-zA-Z][\\w-]*)([^>]*)>")
    private val ATTR = Regex("([\\w-]+)\\s*=\\s*[\"']([^\"']*)[\"']")
    private val VOID = setOf(
        "meta", "img", "link", "input", "br", "hr", "source", "area", "base",
        "col", "embed", "param", "track", "wbr"
    )

    /** 裸 JS 片段：legado 的 chapterUrl / content / chapterList 经常直接写脚本而非 `@js:`。 */
    private val JS_HINT = Regex(
        """(?m)(^\s*(var |let |const |function |return |result\s*=|java\.|JSON\.parse|eval\(|\w+\s*=\s*[^;\n]{0,80};))"""
    )

    fun looksLikeBareJs(r: String): Boolean =
        !r.trimStart().startsWith("@") && r.contains("\n") && JS_HINT.containsMatchIn(r)

    fun eval(rule: String?, ctx: EvalContext): String {
        if (rule.isNullOrBlank()) return ""
        val raw = rule.trim()

        // 1) 整段裸 JS（常见于 legado 的 chapterUrl / ruleContent / chapterList）
        if (looksLikeBareJs(raw)) {
            return JsSandbox.eval(raw, ctx.content, ctx.baseUrl, ctx.vars, jsLib = ctx.jsLib, source = ctx.source)
        }

        val text = interpolate(raw, ctx)

        // 2) 按换行分段：legado 的「选择器##净化\n@js:后处理」是串联关系。
        //    @js: 后面的连续行属于同一段脚本，不能逐行切断。
        val lines = text.split("\n")
        var acc = ctx.content
        var i = 0
        while (i < lines.size) {
            val seg = lines[i].trim()
            if (seg.isEmpty()) { i++; continue }
            if (seg.startsWith("@js:") || seg.startsWith("js:")) {
                val sb = StringBuilder(seg.substringAfter(":"))
                i++
                while (i < lines.size) {
                    val nxt = lines[i].trim()
                    if (nxt.startsWith("##") || (nxt.startsWith("@") && !nxt.startsWith("@js:"))) break
                    sb.append("\n").append(lines[i])
                    i++
                }
                acc = JsSandbox.eval(sb.toString(), acc, ctx.baseUrl, ctx.vars, jsLib = ctx.jsLib, source = ctx.source)
                continue
            }
            acc = evalSegment(seg, EvalContext(acc, ctx.baseUrl, ctx.vars, ctx.headers, ctx.jsLib, ctx.source))
            i++
        }
        ctx.content = acc
        return acc
    }

    private fun evalSegment(seg: String, ctx: EvalContext): String {
        // 显式 JS 段（含 @js: 或 js:，后面是脚本正文，可能很长）
        if (seg.startsWith("@js:") || seg.startsWith("js:")) {
            val body = seg.substringAfter(":")
            return JsSandbox.eval(body, ctx.content, ctx.baseUrl, ctx.vars, jsLib = ctx.jsLib, source = ctx.source)
        }
        if (seg.startsWith("@put:") || seg.startsWith("put:")) {
            val body = seg.substringAfter(":")
            val key = body.substringBefore("=").trim()
            val value = eval(body.substringAfter("=", ""), ctx.fork())
            ctx.vars[key] = value
            return ctx.content
        }
        if (seg.startsWith("@get:") || seg.startsWith("get:")) {
            return ctx.vars[seg.substringAfter(":").trim()] ?: ""
        }
        if (seg.startsWith("@xpath:") || seg.startsWith("xpath:")) {
            return xpath(seg.substringAfter(":"), ctx.content)
        }
        if (seg.startsWith("@json:") || seg.startsWith("json:")) {
            return jsonPath(seg.substringAfter(":"), ctx.content)
        }
        if (seg.startsWith("@regex:") || seg.startsWith("regex:")) {
            return regex(seg.substringAfter(":"), ctx.content)
        }
        if (seg.startsWith("@css:") || seg.startsWith("css:")) {
            return css(seg.substringAfter(":"), ctx.content)
        }
        if (seg.startsWith("@text:") || seg.startsWith("text:")) return stripTags(ctx.content)
        if (seg.startsWith("@url:") || seg.startsWith("url:")) return resolve(seg.substringAfter(":"), ctx.baseUrl)

        // 分离 ## 净化后缀；## 之后可能含 |，不参与组合切分
        val hashIdx = seg.indexOf("##")
        val main = if (hashIdx >= 0) seg.substring(0, hashIdx) else seg
        val clean = if (hashIdx >= 0) seg.substring(hashIdx + 2).split("##") else emptyList()

        // || 择优：依次尝试，取第一个非空
        val or = splitTop(main, "||")
        var value: String
        if (or.size > 1) {
            value = ""
            for (p in or) {
                val v = evalPipeline(p, ctx.fork())
                if (v.isNotBlank()) { value = v; break }
            }
        } else {
            // && 拼接：legado 用它把多个字段拼成一段文本
            val and = splitTop(main, "&&")
            value = if (and.size > 1)
                and.map { evalPipeline(it, ctx.fork()) }
                    .filter { it.isNotBlank() }.joinToString("\n")
            else evalPipeline(main, ctx)
        }
        if (clean.isNotEmpty()) value = applyClean(value, clean)
        ctx.content = value
        return value
    }

    /** `|` 串联：前一步输出作为后一步输入；引号里的 | 不切。 */
    private fun evalPipeline(main: String, ctx: EvalContext): String {
        var cur = ctx.content
        for (step in splitSteps(main)) {
            cur = evalStep(step, EvalContext(cur, ctx.baseUrl, ctx.vars, ctx.headers, ctx.jsLib, ctx.source))
        }
        return cur
    }

    private fun splitTop(s: String, op: String): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var quote: Char? = null
        var brace = 0
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '{' && i + 1 < s.length && s[i + 1] == '{' -> {
                    brace++; sb.append(c); i++; sb.append(s[i])
                }
                c == '}' && i + 1 < s.length && s[i + 1] == '}' && brace > 0 -> {
                    brace--; sb.append(c); i++; sb.append(s[i])
                }
                c == '\'' || c == '"' -> {
                    if (quote == null) quote = c else if (quote == c) quote = null
                    sb.append(c)
                }
                brace == 0 && quote == null && s.startsWith(op, i) -> {
                    out.add(sb.toString()); sb.clear(); i += op.length - 1
                }
                else -> sb.append(c)
            }
            i++
        }
        out.add(sb.toString())
        return out.map { it.trim() }.filter { it.isNotEmpty() }
    }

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

    /** `{{}}` 插值：支持变量、baseUrl、result、JSONPath（含 $.. 递归）。 */
    private fun interpolate(s: String, ctx: EvalContext): String {
        var out = s
        Regex("\\{\\{([^}]+)}}").findAll(s).forEach { m ->
            val parts = m.groupValues[1].split("##")
            val key = parts[0].trim()
            val value = when {
                key.startsWith("$") || key.startsWith("@json:") ->
                    jsonPath(key.removePrefix("@json:"), ctx.content).trim()
                key == "baseUrl" -> ctx.baseUrl
                key == "result" || key == "src" -> ctx.content
                ctx.vars.containsKey(key) -> ctx.vars[key] ?: ""
                else -> ""
            }
            out = out.replace(m.value,
                if (parts.size > 1) applyClean(value, parts.drop(1)) else value)
        }
        return out
    }

    /**
     * 动态正则统一兜底（v4.4）。书源里的 `##` 净化、`@regex:` 规则常含 JS/Java 方言
     * （如 `\[\{\(\[\^\]\+\)\]\}`），Kotlin Regex 会直接抛 PatternSyntaxException。
     * 之前这个异常冒到搜索外层被误标成「请求失败」；现在降级为「跳过该步，保留原文」。
     */
    fun safeRegex(pattern: String, vararg opts: RegexOption): Regex? = try {
        Regex(pattern, opts.toSet())
    } catch (e: Throwable) { null }

    /** legado 净化规则：`##正则` 删除匹配；`##正则##替换` 用 $1 引用分组。 */
    fun applyClean(raw: String, parts: List<String>): String {
        if (raw.isBlank() || parts.isEmpty()) return raw
        val pattern = parts[0]
        val replacement = if (parts.size > 1) parts[1] else ""
        val re = safeRegex(pattern, RegexOption.DOT_MATCHES_ALL) ?: return raw
        return try { re.replace(raw.take(400_000), replacement) }
        catch (e: Throwable) { raw }
    }

    private fun evalStep(step: String, ctx: EvalContext): String {
        val c = ctx.content.trim()
        return when {
            step.startsWith("@put:") || step.startsWith("put:") -> {
                val body = step.substringAfter(":")
                val key = body.substringBefore("=").trim()
                ctx.vars[key] = eval(body.substringAfter("=", ""), ctx.fork())
                ctx.content
            }
            step.startsWith("@get:") || step.startsWith("get:") -> ctx.vars[step.substringAfter(":").trim()] ?: ""
            step.startsWith("@js:") || step.startsWith("js:") ->
                JsSandbox.eval(step.substringAfter(":"), ctx.content, ctx.baseUrl, ctx.vars, jsLib = ctx.jsLib, source = ctx.source)
            step.startsWith("@css:") || step.startsWith("css:") -> css(step.substringAfter(":"), ctx.content)
            step.startsWith("@xpath:") || step.startsWith("xpath:") -> xpath(step.substringAfter(":"), ctx.content)
            step.startsWith("@json:") || step.startsWith("json:") -> jsonPath(step.substringAfter(":"), ctx.content)
            step.startsWith("@regex:") || step.startsWith("regex:") -> regex(step.substringAfter(":"), ctx.content)
            step.startsWith("@text:") || step.startsWith("text:") -> stripTags(ctx.content)
            step.startsWith("@url:") || step.startsWith("url:") -> resolve(step.substringAfter(":"), ctx.baseUrl)
            step.startsWith("@") -> css(step, ctx.content)
            // JSON 对象块 + 裸字段名（legado 的 chapterName:"title" / chapterUrl:"link"）
            c.startsWith("{") && step.matches(Regex("[A-Za-z_][A-Za-z0-9_]*")) ->
                try { JSONObject(c).optString(step) } catch (e: Exception) { "" }
            // HTML 块 + 裸属性名（legado 的 chapterName:"text" / chapterUrl:"href"）
            c.startsWith("<") && (step in KNOWN_ATTRS || step == "html" || step == "outerHtml") ->
                if (step == "html" || step == "outerHtml") c else attrOf(c, step)
            // JSONPath / 选择器直接作为一步
            step.startsWith("$") -> jsonPath(step, ctx.content)
            else -> {
                val looksHtml = c.contains("<")
                val selectorLike = step.contains('.') || step.contains('#') ||
                    step.contains('@') || step.contains('[') ||
                    step.startsWith("tag.") || step.startsWith("class.") || step.startsWith("id.")
                if (selectorLike || (looksHtml && step.matches(Regex("[A-Za-z][A-Za-z0-9-]*"))))
                    css(step, ctx.content)
                else step
            }
        }
    }

    private val KNOWN_ATTRS = setOf(
        "href", "src", "text", "text()", "content", "alt", "title", "value",
        "data-original", "data-src", "data-url", "style", "class", "id", "name",
        "html", "outerHtml", "textNodes"
    )

    private fun isAttrName(part: String): Boolean =
        part.startsWith("attr:") || part in KNOWN_ATTRS || part.startsWith("data-")

    /** CSS 简化选择器：tag / .class / #id / class.x / id.x / tag.a.0 / [attr=v] / [!0,-1] / @attr 链。 */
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
        return pool.map { block ->
            when (wantAttr) {
                null -> stripTags(block)
                "html", "outerHtml" -> block
                else -> attrOf(block, wantAttr!!)
            }
        }.filter { it.isNotBlank() }.joinToString("\n")
    }

    /**
     * 书单 / 目录块：若规则本身是 JS 片段（legado 的 chapterList / bookList 常见写法），
     * 先在沙箱里执行，再把产出的 JSON 数组展开成块。
     */
    fun blocksFor(
        rule: String,
        html: String,
        baseUrl: String,
        vars: MutableMap<String, String> = mutableMapOf(),
        jsLib: String = "",
        source: BookSource? = null
    ): List<String> {
        val t = rule.trim()
        val script = when {
            t.startsWith("@js:") || t.startsWith("js:") -> t.substringAfter(":")
            looksLikeBareJs(t) -> t
            else -> null
        }
        if (script != null) {
            val produced = JsSandbox.eval(script, html, baseUrl, vars, jsLib = jsLib, source = source)
            return selectList("", produced)
        }
        // v4.3：legado 规则 `A||B` 表示回退、`A&&B` 表示拼接。
        // 之前直接把整串丢给 selectList 当单个选择器，海马类书源必然 0 条。
        val and = t.split("&&").map { it.trim() }.filter { it.isNotEmpty() }
        val merged = mutableListOf<String>()
        for (part in and) {
            var got: List<String> = emptyList()
            for (alt in part.split("||").map { it.trim() }.filter { it.isNotEmpty() }) {
                got = selectList(alt, html)
                if (got.isNotEmpty() && !(got.size == 1 && got[0] == html)) break
            }
            merged.addAll(got)
        }
        return merged.ifEmpty { listOf(html) }
    }

    /** 返回规则命中的原始块列表，供书源逐块解析 name / author / url 等字段。 */
    fun selectList(selector: String, html: String): List<String> {
        val sel = selector.trim()

        // JS 脚本产出的 JSON 数组：直接展开成块（元素可含 title/link/text 等字段）
        if (html.trimStart().startsWith("[")) {
            val arr = try { JSONArray(html) } catch (e: Exception) { null }
            if (arr != null) return (0 until arr.length()).mapNotNull { i ->
                val v = arr.opt(i) ?: return@mapNotNull null
                if (v is String) v else v.toString()
            }
        }
        if (sel.isBlank()) return listOf(html)
        // JSONPath 书单：$.data.books → 数组展开
        if (sel.startsWith("$") || sel.startsWith("@json:")) {
            val jp = jsonPath(sel.removePrefix("@json:"), html)
            if (jp.trimStart().startsWith("[")) {
                val arr = try { JSONArray(jp) } catch (e: Exception) { null }
                if (arr != null) return (0 until arr.length()).map { i -> arr.opt(i).toString() }
            }
            return jp.split("\n").filter { it.isNotBlank() }
        }

        val chain = sel.split("@").map { it.trim() }.filter { it.isNotEmpty() && !isAttrName(it) }
        var pool = listOf(html)
        for (part in chain) pool = pool.flatMap { selectBlocks(it, part) }
        return pool.ifEmpty { listOf(html) }
    }

    /**
     * v4.5：优先走 jsoup 真 DOM 求值；未命中 / 非 HTML / 解析异常时降级到原正则近似实现。
     * 对照成熟阅读器的 org/jsoup 组件，伪类、属性选择器、后代组合、嵌套结构不再靠正则硬猜。
     */
    private fun selectBlocks(html: String, selRaw: String): List<String> {
        val native = try { JsoupSelector.select(html, selRaw) } catch (e: Throwable) { emptyList() }
        if (native.isNotEmpty()) return native
        return selectBlocksLegacy(html, selRaw)
    }

    private fun selectBlocksLegacy(html: String, selRaw: String): List<String> {
        var sel = selRaw.trim()
        if (sel.isBlank()) return listOf(html)

        // [!0,-1] 排除索引
        val exclRaw = Regex("""\[!([^\]]+)]""").find(sel)?.groupValues?.get(1)
        val excl = exclRaw?.split(",")?.mapNotNull { it.trim().toIntOrNull() } ?: emptyList()
        sel = sel.replace(Regex("""\[!([^\]]+)]"""), "")

        // [property="og:description"] 属性选择器
        val attrMatch = Regex("""\[([\w-]+)\s*=\s*["']?([^"'\]]+)["']?]""").find(sel)
        sel = sel.replace(Regex("""\[([\w-]+)\s*=.*?]"""), "")

        // 尾部 .N 索引（tag.p.0 / class.x.2）
        val idx = Regex("""\.(\d+)$""").find(sel)?.groupValues?.get(1)?.toIntOrNull()
        if (idx != null) sel = sel.substringBeforeLast(".$idx")

        var tag: String? = null
        var cls: String? = null
        var id: String? = null
        when {
            sel.startsWith("class.") -> cls = sel.removePrefix("class.")
            sel.startsWith("id.") -> id = sel.removePrefix("id.")
            sel.startsWith("tag.") -> tag = sel.removePrefix("tag.")
            else -> {
                val head = sel.substringBefore(".").substringBefore("#")
                tag = head.takeIf { it.isNotEmpty() && it[0].isLetter() }
                cls = if (sel.contains(".")) sel.substringAfter(".").substringBefore("#") else null
                id = if (sel.contains("#")) sel.substringAfter("#") else null
            }
        }

        val out = mutableListOf<String>()
        OPEN_TAG.findAll(html).forEach { m ->
            val name = m.groupValues[1]
            val attrs = m.groupValues[2]
            if (tag != null && tag != "*" && !name.equals(tag, true)) return@forEach
            if (cls != null && !ATTR.findAll(attrs).any {
                    it.groupValues[1].equals("class", true) &&
                        it.groupValues[2].split(Regex("\\s+")).contains(cls)
                }) return@forEach
            if (id != null && !ATTR.findAll(attrs).any {
                    it.groupValues[1].equals("id", true) && it.groupValues[2] == id
                }) return@forEach
            if (attrMatch != null && !ATTR.findAll(attrs).any {
                    it.groupValues[1].equals(attrMatch.groupValues[1], true) &&
                        it.groupValues[2] == attrMatch.groupValues[2]
                }) return@forEach
            val start = m.range.first
            val end = if (name.lowercase() in VOID || attrs.trimEnd().endsWith("/")) {
                m.range.last + 1
            } else {
                (safeRegex("</$name\\s*>", RegexOption.IGNORE_CASE)
                    ?.find(html, m.range.last + 1)?.range?.last?.plus(1)
                    ?: (m.range.last + 1))
            }
            if (end > start && end <= html.length) out.add(html.substring(start, end))
        }

        var result: List<String> = out
        if (idx != null) result = listOf(result.getOrNull(idx) ?: "")
        if (excl.isNotEmpty()) {
            val size = result.size
            result = result.filterIndexed { i, _ ->
                !excl.contains(i) && !excl.contains(i - size)
            }
        }
        return result
    }

    /** 取 HTML 块的属性或文本；`html` 返回原始块。 */
    fun attrOf(block: String, attr: String): String {
        if (attr == "html" || attr == "outerHtml") return block
        if (attr == "text" || attr == "text()" || attr == "textNodes") return stripTags(block)
        val open = block.substringBefore(">") + ">"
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

    /** JSONPath：支持 $.a.b[*].c、$..递归、[0]、[*]。 */
    fun jsonPath(path: String, raw: String): String {
        return try {
            val root: Any = if (raw.trimStart().startsWith("[")) JSONArray(raw) else JSONObject(raw)
            val tokens = tokenize(path.trim().removePrefix("@json:"))
            val values = mutableListOf<Any?>()
            walk(root, tokens, 0, values)
            values.mapNotNull { v ->
                when (v) {
                    null -> null
                    is JSONObject -> v.toString()
                    is JSONArray -> v.toString()
                    else -> v.toString()
                }
            }.joinToString("\n")
        } catch (e: Exception) { "" }
    }

    private fun tokenize(p: String): List<String> {
        val s = p.removePrefix("$")
        val out = mutableListOf<String>()
        var i = 0
        while (i < s.length) {
            when {
                s.startsWith("..", i) -> { out.add(".."); i += 2 }
                s[i] == '.' -> i++
                s[i] == '[' && i + 1 < s.length && s[i + 1] == '*' -> {
                    out.add("[]"); i = (i + 3).coerceAtMost(s.length)
                }
                s[i] == '[' -> {
                    val j = s.indexOf(']', i)
                    if (j < 0) break
                    out.add(s.substring(i + 1, j)); i = j + 1
                }
                else -> {
                    val j = s.indexOfAny(charArrayOf('.', '['), i).let { if (it < 0) s.length else it }
                    if (j > i) out.add(s.substring(i, j))
                    i = j
                }
            }
        }
        return out
    }

    private fun walk(node: Any?, tokens: List<String>, i: Int, out: MutableList<Any?>) {
        if (node == null) return
        if (i >= tokens.size) { out.add(node); return }
        val t = tokens[i]
        if (t == "..") {
            // 任意层级：在当前节点及其所有后代上继续匹配后续 token
            val rest = tokens.drop(i + 1)
            deepWalk(node, rest, out)
            return
        }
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

    private fun deepWalk(node: Any?, rest: List<String>, out: MutableList<Any?>) {
        if (node == null || rest.isEmpty()) { if (node != null) out.add(node); return }
        walk(node, rest, 0, out)
        when (node) {
            is JSONArray -> for (k in 0 until node.length()) deepWalk(node.opt(k), rest, out)
            is JSONObject -> for (k in node.keys()) deepWalk(node.opt(k), rest, out)
        }
    }

    fun regex(pattern: String, raw: String): String {
        return try {
            if (pattern.contains("##")) return applyClean(raw, pattern.split("##").drop(1))
            val re = safeRegex(pattern, RegexOption.DOT_MATCHES_ALL) ?: return ""
            val ms = re.findAll(raw.take(400_000)).toList()
            if (ms.isEmpty()) return ""
            ms.joinToString("\n") { m -> if (m.groupValues.size > 1) m.groupValues[1] else m.groupValues[0] }
        } catch (e: Exception) { "" }
    }

    /** 受限字符串函数（JS 不可用时的降级路径，不执行任意脚本）。 */
    fun evalSafeJs(expr: String, input: String): String {
        var v = input
        Regex("(\\w+)\\(([^)]*)\\)").findAll(expr).forEach { c ->
            val args = c.groupValues[2].split(",").map { it.trim().trim('\'', '"') }
            v = when (c.groupValues[1]) {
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

    /**
     * v4.3：之前用 `base.substringBeforeLast("/")` 拼无前导斜杠的相对地址，
     * `https://host` 会被截成 `https:/` → `https://api/search?...`，是 0 命中根因。
     * 统一委托 AnalyzeUrl.absolute（URI.join 语义，兼容 base 带 #fragment）。
     */
    fun resolve(url: String, base: String): String = AnalyzeUrl.absolute(url, base)
}

/** 简繁转换：常用字映射表（可后续扩展为全量表），双向可逆。 */
object ChineseConvert {
    private val pairs = listOf(
        "书" to "書", "读" to "讀", "说" to "說", "话" to "話", "语" to "語", "文" to "文",
        "电" to "電", "脑" to "腦", "开" to "開", "关" to "關", "门" to "門", "问" to "問",
        "间" to "間", "时" to "時", "实" to "實", "现" to "現", "发" to "發",
        "长" to "長", "风" to "風", "云" to "雲", "车" to "車", "马" to "馬", "鸟" to "鳥",
        "龙" to "龍", "凤" to "鳳", "华" to "華", "国" to "國", "图" to "圖",
        "页" to "頁", "内" to "內", "容" to "容", "简" to "簡", "体" to "體", "繁" to "繁",
        "转" to "轉", "换" to "換", "网络" to "網路", "络" to "絡",
        "离" to "離", "线" to "線", "缓存" to "快取", "进" to "進", "度" to "度",
        "同" to "同", "步" to "步", "设" to "設", "置" to "置", "主" to "主", "题" to "題",
        "笔" to "筆", "记" to "記", "统计" to "統計", "计" to "計", "划" to "劃",
        "无" to "無", "广" to "廣", "告" to "告", "净" to "淨", "化" to "化",
        "来" to "來", "源" to "源", "选" to "選", "择" to "擇",
        "预" to "預", "翻" to "翻", "动" to "動", "效" to "效",
        "纸" to "紙", "张" to "張", "边" to "邊", "际" to "際", "对" to "對", "齐" to "齊",
        "护" to "護", "眼" to "眼", "听" to "聽", "声" to "聲",
        "数" to "數", "据" to "據", "库" to "庫", "服" to "服", "务" to "務", "器" to "器",
        "自" to "自", "托" to "託", "管" to "管", "连" to "連", "接" to "接",
        "认" to "認", "证" to "證", "密" to "密", "钥" to "鑰", "帐" to "帳", "号" to "號"
    )
    private val s2t = pairs.toMap()
    private val t2s = pairs.associate { (a, b) -> b to a }

    fun toTraditional(s: String): String = s.map { s2t[it.toString()] ?: it.toString() }.joinToString("")
    fun toSimplified(s: String): String = s.map { t2s[it.toString()] ?: it.toString() }.joinToString("")
}
