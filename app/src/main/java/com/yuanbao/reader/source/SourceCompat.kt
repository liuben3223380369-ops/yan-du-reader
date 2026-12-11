package com.yuanbao.reader.source

import com.yuanbao.reader.model.BookSource
import com.yuanbao.reader.model.RuleSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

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
    val dialect: String = "",
    val source: String = "",
    val notes: List<String> = emptyList(),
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
        append("含 JS 脚本 $withJs 条 · 含 java.* 调用 $withJava 条 · 需登录态 $needsLogin 条")
        if (notes.isNotEmpty()) {
            append("\n\n降级说明：")
            notes.forEach { append("\n· $it") }
        }
        append("\n\n导入后请在「书源体检」里跑一次四级探测；书源会随站点改版失效，")
        append("应用不预置任何书源与内容。")
    }
}

/**
 * 链接导入 + legado 通用书源格式兼容层。
 *
 * 边界：应用**不预置任何订阅地址、不预置任何规则、不自动导入**。
 * 只有用户在界面里主动粘贴 URL / 选择文件才会下载；下载内容不写进 APK。
 * 支持 https 直链与 `legado://import/...?src=<url>` 形式（提取 src 参数）。
 */
object SourceCompat {

    private const val MAX_BYTES = 20L * 1024 * 1024

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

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
        try {
            val req = Request.Builder().url(url)
                .header("User-Agent", "YanDu/3.2 (Android; source import)")
                .header("Accept", "application/json, text/plain, */*")
                .get().build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@withContext null to "HTTP ${r.code}"
                val body = r.body ?: return@withContext null to "响应体为空"
                if (body.contentLength() > MAX_BYTES)
                    return@withContext null to "文件超过 20MB，已拒绝"
                val bytes = body.bytes()
                if (bytes.size > MAX_BYTES)
                    return@withContext null to "文件超过 20MB，已拒绝"
                val text = String(bytes, Charsets.UTF_8).trim().removePrefix("\uFEFF")
                if (text.isBlank()) return@withContext null to "下载内容为空"
                text to null
            }
        } catch (e: Exception) {
            null to (e.message?.take(90) ?: "下载失败")
        }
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

            val search = ruleObj(o, "ruleSearch", "searchRule", "search")
            val info = ruleObj(o, "ruleBookInfo", "bookInfoRule", "info")
            val toc = ruleObj(o, "ruleToc", "tocRule", "toc")
            val content = ruleObj(o, "ruleContent", "contentRule", "content")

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

            out.add(
                BookSource(
                    name = name.ifBlank { "未命名书源 ${i + 1}" },
                    group = o.optString("bookSourceGroup").ifBlank { "导入" },
                    baseUrl = base,
                    searchUrl = o.optString("searchUrl"),
                    exploreUrl = o.optString("exploreUrl"),
                    headersJson = hj,
                    enabled = o.optBoolean("enabled", true),
                    search = s,
                    info = rs(info),
                    toc = t,
                    content = c
                )
            )
        }

        val dialect = when {
            legadoStyle > arr.length() / 2 -> "legado 通用书源格式（ruleSearch / ruleToc / ruleContent）"
            legadoStyle > 0 -> "混合格式（含 legado 别名）"
            else -> "砚读原生格式"
        }
        val notes = mutableListOf<String>()
        if (dynamicHeader > 0) notes += "$dynamicHeader 条使用 JS 动态 header，已降级为静态请求头"
        if (needsLogin > 0) notes += "$needsLogin 条依赖登录态 / Cookie，砚读不注入账号凭证，这些源可能无法取到正文"
        if (withJs > 0) notes += "$withJs 条含 JS 脚本，在隔离沙箱里执行；java.ajax 只做 GET、不读写 Cookie"
        notes += "不实现 DRM 解密、验证码、反爬绕过与浏览器登录"

        return out to ImportReport(
            total = arr.length(), mapped = mapped, withJs = withJs, withJava = withJava,
            needsLogin = needsLogin, skipped = arr.length() - mapped,
            dialect = dialect, source = sourceLabel, notes = notes
        )
    }
}
