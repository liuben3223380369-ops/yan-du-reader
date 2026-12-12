package com.yuanbao.reader.source

import com.yuanbao.reader.model.BookSource
import com.yuanbao.reader.model.RuleSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder

/**
 * 导入结果诊断。**不静默**：用户能看见多少条真正映射出规则、多少条依赖脚本、
 * 多少条因为登录态/Cookie 被降级。
 */
data class ImportReport(
    val total: Int = 0,
    val mapped: Int = 0,
    val withJs: Int = 0,
    val withJava: Int = 0,
    val needsLogin: Int = 0,
    val skipped: Int = 0,
    val added: Int = 0,
    val updated: Int = 0,
    val dialect: String = "",
    val source: String = "",
    val notes: List<String> = emptyList(),
    val compat: CompatStats? = null,
    val error: String? = null
) {
    val ok: Boolean get() = error == null && mapped > 0

    fun summary(): String = buildString {
        if (error != null) {
            append("导入失败：$error")
            return@buildString
        }
        append("来源：$source\n")
        append("格式：$dialect\n")
        append("共 $total 条 · 成功映射 $mapped 条 · 无有效规则 $skipped 条\n")
        append("入库：新增 $added 条 · 覆盖更新 $updated 条\n")
        append("含 JS 脚本 $withJs 条 · 含 java.* 调用 $withJava 条 · 需登录态 $needsLogin 条")
        compat?.let { append("\n").append(it.summary()) }
        if (notes.isNotEmpty()) {
            append("\n\n降级说明：")
            notes.forEach { append("\n· $it") }
        }
        append("\n\n导入后请在「书源体检」里跑一次四级探测；书源会随站点改版失效，")
        append("应用书源与内容由使用者自行导入。")
    }
}

/**
 * 链接导入 + legado 通用书源格式兼容层。
 *
 * 说明：规则内容由使用者自行导入，应用不自动导入。
 * 只有用户在界面里主动粘贴 URL / 选择文件才会下载；下载内容不写进 APK。
 * 支持 https 直链与 `legado://import/...?src=<url>` 形式（提取 src 参数）。
 */
object SourceCompat {

    private const val MAX_BYTES = 20L * 1024 * 1024

    /** 使用者自有凭证，由 AppContainer 注入；链接需要认证时按 host 匹配注入。 */
    @Volatile var vault: com.yuanbao.reader.core.CredentialVault? = null

    fun isUrl(s: String): Boolean {
        val t = s.trim()
        return t.startsWith("http://") || t.startsWith("https://") || t.startsWith("legado://")
    }

    /** `legado://import/{path}?src=<url>` → 提取并解码 src 参数。 */
    fun normalize(input: String): String {
        val t = input.trim()
        if (!t.startsWith("legado://")) return t
        val src = Regex("""[?&]src=([^&]+)""").find(t)?.groupValues?.get(1)
            ?: return t
        return try { URLDecoder.decode(src, "UTF-8") } catch (e: Exception) { src }
    }

    /** 返回 (json 文本, 错误)。不写文件、不缓存、不落盘。 */
    suspend fun load(input: String): Pair<String?, String?> = withContext(Dispatchers.IO) {
        val t = input.trim()
        if (!isUrl(t)) return@withContext t to null
        val url = normalize(t)
        if (!url.startsWith("http://") && !url.startsWith("https://"))
            return@withContext null to "链接里没有可下载的 src 地址"
        val resp = RuleHttpClient.call(
            url, "GET", null,
            mapOf("Accept" to "application/json, text/plain, */*"),
            vault, MAX_BYTES
        )
        if (!resp.ok) return@withContext null to (resp.error.ifBlank { "HTTP ${resp.code}" })
        val text = resp.body.trim().removePrefix("\uFEFF")
        if (text.isBlank()) return@withContext null to "下载内容为空"
        text to null
    }

    /** 字段别名：legado 的 rule* / *Rule / 砚读原生，三套全认。 */
    private fun ruleObj(o: JSONObject, vararg keys: String): JSONObject {
        for (k in keys) {
            when (val v = o.opt(k)) {
                is JSONObject -> if (v.length() > 0) return v
                is String -> if (v.trimStart().startsWith("{")) try {
                    return JSONObject(v)
                } catch (e: Exception) { }
            }
        }
        return JSONObject()
    }

    private fun rs(rr: JSONObject): RuleSet = RuleSet(
        bookList = rr.optString("bookList"),
        name = rr.optString("name"),
        author = rr.optString("author"),
        intro = rr.optString("intro"),
        coverUrl = rr.optString("coverUrl"),
        kind = rr.optString("kind"),
        lastChapter = rr.optString("lastChapter"),
        bookUrl = rr.optString("bookUrl"),
        tocUrl = rr.optString("tocUrl"),
        chapterList = rr.optString("chapterList"),
        chapterName = rr.optString("chapterName"),
        chapterUrl = rr.optString("chapterUrl"),
        nextTocUrl = rr.optString("nextTocUrl").ifBlank { rr.optString("nextChapterUrl") },
        content = rr.optString("content"),
        replaceRegex = rr.optString("replaceRegex"),
        imageDecode = rr.optString("imageDecode"),
        init = rr.optString("init")
    )

    private fun headerJson(o: JSONObject): Pair<String, Boolean> {
        when (val h = o.opt("header")) {
            is JSONObject -> return h.toString() to false
            is String -> {
                val t = h.trim()
                if (t.startsWith("{") && !t.contains("java.") && !t.contains("\n"))
                    return t to false
                if (t.isBlank() || t == "{}") return "{}" to false
                return "{}" to true // JS 动态 header：降级
            }
        }
        return "{}" to false
    }

    fun parse(text: String, sourceLabel: String = "粘贴文本"): Pair<List<BookSource>, ImportReport> {
        val arr: JSONArray = try {
            val t = text.trim().removePrefix("\uFEFF")
            when {
                t.startsWith("[") -> JSONArray(t)
                t.startsWith("{") -> {
                    val o = JSONObject(t)
                    // 订阅服务常见的外层包装
                    listOf("sources", "bookSources", "data", "list").firstNotNullOfOrNull { k ->
                        o.optJSONArray(k)
                    } ?: JSONArray().put(o)
                }
                else -> JSONArray().put(JSONObject(t))
            }
        } catch (e: Exception) {
            return emptyList<BookSource>() to ImportReport(
                error = "JSON 解析失败：${e.message?.take(80) ?: "格式不支持"}",
                source = sourceLabel
            )
        }

        val out = ArrayList<BookSource>(arr.length())
        var mapped = 0
        var withJs = 0
        var withJava = 0
        var needsLogin = 0
        var legadoStyle = 0
        var dynamicHeader = 0

        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.has("ruleSearch") || o.has("ruleToc") || o.has("ruleContent") ||
                o.has("searchRule") || o.has("tocRule") || o.has("contentRule")) legadoStyle++

            // 部分订阅把整套规则包在 sourceRule 对象里；缺失时回退到根对象
            val root = o.optJSONObject("sourceRule") ?: o
            val search = ruleObj(root, "ruleSearch", "searchRule", "search")
            val info = ruleObj(root, "ruleBookInfo", "bookInfoRule", "info")
            val toc = ruleObj(root, "ruleToc", "tocRule", "toc")
            val content = ruleObj(root, "ruleContent", "contentRule", "content")
            // v4.6：发现页规则（legado ruleExplore / exploreRule）之前被整块丢弃
            val explore = ruleObj(root, "ruleExplore", "exploreRule", "explore")

            val s = rs(search)
            val t = rs(toc)
            val c = rs(content)
            val anyRule = s.bookList.isNotBlank() || s.name.isNotBlank() ||
                t.chapterList.isNotBlank() || t.chapterName.isNotBlank() ||
                c.content.isNotBlank()
            if (anyRule) mapped++

            val allRules = listOf(search, info, toc, content)
                .joinToString("\n") { rr -> rr.toString() }
            val js = allRules.contains("@js:") || listOf(s, t, c).any { rr ->
                listOf(rr.bookList, rr.chapterList, rr.chapterUrl, rr.content)
                    .any { RuleEvaluator.looksLikeBareJs(it) }
            }
            if (js) withJs++
            if (allRules.contains("java.")) withJava++

            val login = o.optString("loginUrl").trim().let { it.isNotBlank() && it != "{}" } ||
                o.optBoolean("enabledCookieJar", false) ||
                allRules.contains("java.getCookie") || allRules.contains("java.startBrowser")
            if (login) needsLogin++

            val (hj, degraded) = headerJson(o)
            if (degraded) dynamicHeader++

            val base = o.optString("bookSourceUrl").ifBlank { o.optString("baseUrl") }
                .substringBefore("#").trim()
            val name = o.optString("bookSourceName").ifBlank { o.optString("name") }
            if (name.isBlank() && !anyRule) continue

            // v5.1：订阅维护者写下的响应时间 / 权重 / 排序 / 会话与登录元数据全部落盘，
            // 否则 health 一律 100、orderSources 排序键全同，第一批只按文件顺序跑前 24 条。
            val rt = o.optLong("respondTime", 0L)
            val wt = o.optInt("weight", 0)
            val initialHealth = when {
                rt in 1..3000 -> 100
                rt in 3001..8000 -> 88
                rt > 8000 -> 74
                wt < 0 -> 60
                else -> 100
            }
            val loginUrl = o.optString("loginUrl").trim()
            val loginUi = when (val v = o.opt("loginUi")) {
                is JSONObject -> v.toString()
                is String -> v
                else -> ""
            }
            val concurrentRate = when (val v = o.opt("concurrentRate")) {
                is String -> v
                is Number -> v.toString()
                is JSONObject -> v.toString()
                else -> ""
            }
            val searchRuleObj = runCatching {
                (root.optJSONObject("ruleSearch") ?: root.optJSONObject("searchRule")
                    ?: JSONObject()).optString("checkKeyWord")
            }.getOrDefault("")

            out.add(
                BookSource(
                    name = name.ifBlank { "未命名书源 ${i + 1}" },
                    group = o.optString("bookSourceGroup").ifBlank { "导入" },
                    baseUrl = base,
                    searchUrl = o.optString("searchUrl"),
                    exploreUrl = o.optString("exploreUrl"),
                    headersJson = hj,
                    enabled = o.optBoolean("enabled", true),
                    health = initialHealth,
                    search = s,
                    info = rs(info),
                    toc = t,
                    content = c,
                    explore = rs(explore),
                    bookSourceType = o.optInt("bookSourceType", 0),
                    customOrder = o.optInt("customOrder", 0),
                    weight = wt,
                    respondTime = rt,
                    lastUpdateTime = o.optLong("lastUpdateTime", 0L),
                    enabledCookieJar = o.optBoolean("enabledCookieJar", false),
                    enabledExplore = o.optBoolean("enabledExplore", true),
                    enabledSearch = o.optBoolean("enabledSearch", true),
                    loginUrl = loginUrl,
                    loginUi = loginUi,
                    loginCheckJs = o.optString("loginCheckJs"),
                    loginJs = o.optString("loginJs"),
                    jsLib = o.optString("jsLib"),
                    coverDecodeJs = o.optString("coverDecodeJs"),
                    bookUrlPattern = o.optString("bookUrlPattern"),
                    concurrentRate = concurrentRate,
                    bookSourceTimeout = o.optInt("bookSourceTimeout", 0),
                    checkKeyWord = searchRuleObj,
                    variableComment = o.optString("variableComment"),
                    sourceComment = o.optString("bookSourceComment")
                )
            )
        }

        val dialect = when {
            legadoStyle > arr.length() / 2 -> "legado 通用书源格式（ruleSearch / ruleToc / ruleContent）"
            legadoStyle > 0 -> "混合格式（含 legado 别名）"
            else -> "砚读原生格式"
        }
        val notes = mutableListOf<String>()
        if (dynamicHeader > 0) notes += "$dynamicHeader 条使用 JS 动态 header，已降级为静态请求头（可在「自有凭证」里手动补请求头）"
        if (needsLogin > 0) notes += "$needsLogin 条依赖登录态 / Cookie：请在「我的 → 自有凭证」手动录入你有权使用的凭证，未录入时这些源可能取不到正文"
        if (withJs > 0) notes += "$withJs 条含 JS 脚本，在隔离沙箱里执行；java.ajax 支持全方法，凭证只按域名从你的凭证库读取"
        notes += "不内置站点密钥、验证码识别与自动登录；不做密钥提取与权利保护规避"

        return out to ImportReport(
            total = arr.length(), mapped = mapped, withJs = withJs, withJava = withJava,
            needsLogin = needsLogin, skipped = arr.length() - mapped,
            dialect = dialect, source = sourceLabel, notes = notes,
            compat = RuleCompatAudit.audit(out)
        )
    }
}
