package com.yuanbao.reader.source

import com.yuanbao.reader.model.BookSource
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder

/**
 * legado AnalyzeUrl 语义的轻量实现（v4.3）。
 *
 * 参照 Legado `AnalyzeUrl.initUrl()` 与 hehecat/reader `service/search/engine.rs`：
 *  1) `<js>…</js>` / `@js:` 前缀先求值；
 *  2) 展开全部 `{{…}}`（key/page/baseUrl 字面量 + 其余按 JS/规则求值）；
 *  3) `<a,b,c>` 页码数组；
 *  4) 切出 `,{...}` URL 后缀（method / body / headers / charset / retry / js / bodyJs）；
 *  5) 相对路径按 **URI.join 语义** 绝对化（`/x`、`//host`、`api/x?y=1`、base 带 #fragment）。
 *
 * 之前 resolve() 用「截取最后一个斜杠前」的方式拼无前导斜杠的相对地址，
 * 会把 `https://host` 截成 `https:/`，是「278 个源 0 命中」的首要根因。
 */
data class UrlRequest(
    val url: String,
    val method: String = "GET",
    val body: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val charset: String = "UTF-8",
    val retry: Int = 0,
    val bodyJs: String? = null,
    val hasKey: Boolean = true,
    val finalUrl: String = "",
    val webView: Boolean = false
)

object AnalyzeUrl {

    fun hasKeyPlaceholder(template: String): Boolean =
        template.contains("{{key}}") || template.contains("{key}") ||
            template.contains("{{key") || template.contains("java.get('key')")

    /** 正确的相对 URL 绝对化（base 允许带 #fragment / 末尾斜杠 / 路径）。 */
    fun absolute(url: String, base: String): String {
        val u = url.trim()
        if (u.isEmpty()) return ""
        if (u.startsWith("http://") || u.startsWith("https://") ||
            u.startsWith("data:") || u.startsWith("mailto:")) return u
        val cleanBase = base.trim().substringBefore("#").removeSuffix("/")
        if (u.startsWith("//")) {
            val scheme = runCatching { URI(cleanBase).scheme }.getOrNull() ?: "https"
            return "$scheme:$u"
        }
        return try {
            val b = URI(cleanBase)
            val root = "${b.scheme}://${b.authority}"
            when {
                u.startsWith("/") -> root + u
                u.startsWith("?") -> cleanBase + u
                u.startsWith("#") -> cleanBase + u
                else -> {
                    val path = b.path ?: ""
                    val dir = if (path.contains("/"))
                        root + path.substringBeforeLast("/") + "/"
                    else "$root/"
                    dir + u.removePrefix("./")
                }
            }
        } catch (e: Exception) { u }
    }

    /** 切出 `url,{...}` 后缀：第一个 `,{` 且剩余是合法 JSON。 */
    fun splitSuffix(raw: String): Pair<String, JSONObject?> {
        val pos = raw.indexOf(",{")
        if (pos < 0) return raw to null
        val rest = raw.substring(pos + 1).trim()
        val o = try { JSONObject(rest) } catch (e: Exception) { null }
        return if (o != null) raw.substring(0, pos) to o else raw to null
    }

    private fun encode(s: String, charset: String): String = try {
        URLEncoder.encode(s, charset)
    } catch (e: Exception) { URLEncoder.encode(s, "UTF-8") }

    /** `<2,3,4>` 页码数组：page 从 1 起，越界取最后一项。 */
    private fun expandPageArray(s: String, page: Int): String {
        val m = Regex("<([^<>]+)>").find(s) ?: return s
        val parts = m.groupValues[1].split(",").map { it.trim() }
        if (parts.isEmpty()) return s
        val v = parts[(page - 1).coerceIn(0, parts.size - 1)]
        return s.replace(m.value, v)
    }

    /**
     * 展开 `{{…}}`：key/page/baseUrl 走字面替换，其余交给 JS 沙箱
     * （legado replaceKeyPageJs 的语义；注入 key/page/baseUrl/result）。
     */
    fun expandTemplates(
        s: String, key: String, page: Int, baseUrl: String,
        charset: String, js: Boolean = true,
        jsLib: String = "", source: BookSource? = null
    ): String {
        var out = s
        val re = Regex("""\{\{(.+?)\}\}""", RegexOption.DOT_MATCHES_ALL)
        val sb = StringBuilder()
        var last = 0
        re.findAll(s).forEach { m ->
            sb.append(s.substring(last, m.range.first))
            val inner = m.groupValues[1].trim()
            val v = when (inner) {
                "key" -> encode(key, charset)
                "page" -> page.toString()
                "baseUrl" -> baseUrl
                else -> if (js) {
                    val vars = mapOf(
                        "key" to key, "page" to page.toString(),
                        "baseUrl" to baseUrl, "result" to ""
                    )
                    JsSandbox.eval(inner, "", baseUrl, vars,
                        jsLib = jsLib, source = source).takeIf { it.isNotBlank() }
                        ?: m.value
                } else m.value
            }
            sb.append(v)
            last = m.range.last + 1
        }
        sb.append(s.substring(last))
        out = sb.toString()
        // 单花括号兜底
        out = out.replace("{key}", encode(key, charset))
            .replace("{page}", page.toString())
        return expandPageArray(out, page)
    }

    /** 主入口：把书源 searchUrl 变成可执行的请求描述。 */
    fun build(
        template: String, key: String, page: Int, baseUrl: String,
        sourceHeaders: Map<String, String> = emptyMap(),
        source: BookSource? = null
    ): UrlRequest {
        val jsLib = source?.jsLib ?: ""
        var raw = template.trim()
        val hasKey = hasKeyPlaceholder(raw)

        // 1) 整体 JS URL 规则
        if (raw.startsWith("<js>") && raw.contains("</js>")) {
            val code = raw.substringAfter("<js>").substringBefore("</js>")
            val tail = raw.substringAfter("</js>")
            val vars = mapOf(
                "key" to key, "page" to page.toString(),
                "baseUrl" to baseUrl, "result" to ""
            )
            raw = JsSandbox.eval(code, "", baseUrl, vars, jsLib = jsLib, source = source) + tail
        } else if (raw.startsWith("@js:") || raw.startsWith("js:")) {
            val vars = mapOf("key" to key, "page" to page.toString(), "baseUrl" to baseUrl)
            raw = JsSandbox.eval(raw.substringAfter(":"), "", baseUrl, vars, jsLib = jsLib, source = source)
        }

        // 2/3) 模板与页码数组（先粗取 charset，后缀解析后再按 charset 重编码）
        val (main, suffix) = splitSuffix(raw)
        val charset = suffix?.optString("charset")?.takeIf { it.isNotBlank() } ?: "UTF-8"
        var urlText = expandTemplates(main, key, page, baseUrl, charset, jsLib = jsLib, source = source)

        // 4) URL 后缀选项
        val hdr = sourceHeaders.toMutableMap()
        suffix?.optJSONObject("headers")?.let { o ->
            o.keys().forEach { k -> hdr[k] = o.optString(k) }
        }
        val method = suffix?.optString("method")?.takeIf { it.isNotBlank() }?.uppercase() ?: "GET"
        val body = suffix?.optString("body")?.takeIf { it.isNotBlank() }?.let {
            expandTemplates(it, key, page, baseUrl, charset, js = false)
        }
        val retry = suffix?.optInt("retry", 0) ?: 0
        val bodyJs = suffix?.optString("bodyJs")?.takeIf { it.isNotBlank() }
        // legado UrlOption.webView：声明式要求走隐藏浏览器渲染
        val webView = suffix?.optBoolean("webView", false) == true
        // 后缀里的 js 可对 URL 再加工
        suffix?.optString("js")?.takeIf { it.isNotBlank() }?.let { js ->
            val vars = mapOf(
                "key" to key, "page" to page.toString(),
                "baseUrl" to baseUrl, "result" to ""
            )
            urlText = JsSandbox.eval(js, urlText, baseUrl, vars, jsLib = jsLib, source = source).ifBlank { urlText }
        }

        val url = absolute(urlText, baseUrl)
        return UrlRequest(
            url = url, method = method, body = body, headers = hdr,
            charset = charset, retry = retry.coerceIn(0, 3),
            bodyJs = bodyJs, hasKey = hasKey, finalUrl = url, webView = webView
        )
    }
}
