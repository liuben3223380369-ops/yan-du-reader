package com.yuanbao.reader.source

import com.yuanbao.reader.model.BookSource
import okhttp3.Cookie
import okhttp3.HttpUrl
import org.json.JSONObject

/**
 * 书源登录态闭环（v5.2，中性通用组件）。
 *
 * 订阅里 124 条带 `loginUrl`、43 条带 `loginUi`、47 条带 `loginCheckJs`；
 * v5.1 把它们落盘了，但没有驱动任何行为——这正是「同一个源别人能用我们不行」的
 * 最后一处结构性断点：站点要求会话时，我们的请求永远是匿名。
 *
 * 边界：只提供**使用者自己在系统 WebView 里完成登录**后的会话保存与状态检查；
 * 不自动填表、不识别验证码、不抓取或生成账号、不绕过任何访问控制。
 * 会话写回按域隔离的 [DomainCookieJar]，与该源以外的源不共享。
 */
object SourceLogin {

    /** 是否声明了登录入口或登录态检查脚本。 */
    fun needsLogin(s: BookSource): Boolean {
        val u = s.loginUrl.trim()
        val hasUrl = u.isNotBlank() && u != "{}" && u != "null" &&
            !u.contains("\"url\"\\s*:\\s*\"\"".toRegex()) &&
            !u.contains("\"url\"\\s*:\\s*\"null\"".toRegex())
        return hasUrl || s.loginUi.isNotBlank() || s.loginCheckJs.isNotBlank()
    }

    /** 解析 loginUrl：可能是纯地址，也可能是 `{"url": "...","ui":[...]}` 之类的包装。 */
    fun loginUrl(s: BookSource): String {
        val raw = s.loginUrl.trim()
        if (raw.isBlank()) return ""
        val candidate = if (raw.startsWith("{")) {
            try {
                JSONObject(raw).optString("url").trim()
            } catch (e: Exception) { "" }
        } else raw
        if (candidate.isBlank() || candidate == "null") return ""
        return AnalyzeUrl.absolute(candidate, s.baseUrl)
    }

    /** loginUi 里的 URL 字段（若 UI 描述里直接给了地址）。 */
    fun loginUiUrl(s: BookSource): String {
        val raw = s.loginUi.trim()
        if (raw.isBlank()) return ""
        val candidate = if (raw.startsWith("{")) {
            try { JSONObject(raw).optString("url").trim() } catch (e: Exception) { "" }
        } else if (raw.startsWith("http")) raw else ""
        return if (candidate.isBlank()) "" else AnalyzeUrl.absolute(candidate, s.baseUrl)
    }

    /** 该源可用于登录页的地址：优先 loginUrl，其次 loginUi 里的地址，最后源主页。 */
    fun entry(s: BookSource): String =
        loginUrl(s).ifBlank { loginUiUrl(s) }.ifBlank { s.baseUrl }

    /**
     * 执行订阅自带的 loginCheckJs 判断当前是否已登录。
     * 脚本在隔离沙箱里跑，能读到 `cookie` / `source` / `java` 全局对象；
     * 没写检查脚本时退化为「该域是否存在会话 Cookie」。
     */
    fun isLoggedIn(s: BookSource, html: String = "", jar: DomainCookieJar? = null): Boolean {
        val host = hostOf(s.baseUrl)
        if (s.loginCheckJs.isNotBlank()) {
            val out = JsSandbox.eval(
                s.loginCheckJs, html, s.baseUrl,
                mapOf("baseUrl" to s.baseUrl, "result" to html),
                jsLib = s.jsLib, source = s, jar = jar
            ).trim().lowercase()
            if (out.isNotBlank()) {
                return out != "false" && out != "0" && out != "null" &&
                    !out.contains("未登录") && !out.contains("not login")
            }
        }
        return host.isNotBlank() && (jar?.headerFor(host)?.isNotBlank() ?: false)
    }

    /**
     * 把 WebView 完成登录后 CookieManager 里的会话写回按域容器。
     * 只搬运站点自己写回的 Set-Cookie，不构造任何凭证。
     */
    fun syncCookies(url: String, jar: DomainCookieJar): Int {
        val host = hostOf(url)
        if (host.isBlank()) return 0
        val raw = try {
            android.webkit.CookieManager.getInstance().getCookie(url)
        } catch (e: Throwable) { null } ?: return 0
        val httpUrl = try {
            HttpUrl.Builder().scheme(if (url.startsWith("https")) "https" else "http")
                .host(host).build()
        } catch (e: Throwable) { return 0 }
        val cookies = raw.split(";").mapNotNull { part ->
            try { Cookie.parse(httpUrl, part.trim()) } catch (e: Throwable) { null }
        }
        if (cookies.isNotEmpty()) jar.saveFromResponse(httpUrl, cookies)
        return cookies.size
    }

    fun hostOf(url: String): String = try {
        java.net.URI(url).host ?: ""
    } catch (e: Exception) { "" }

    /** 诊断用的一行说明，避免「能不能用」全靠猜。 */
    fun describe(s: BookSource, jar: DomainCookieJar? = null): String {
        if (!needsLogin(s)) return "此源未声明登录入口"
        val host = hostOf(s.baseUrl)
        val has = host.isNotBlank() && (jar?.headerFor(host)?.isNotBlank() ?: false)
        return "登录入口 ${entry(s)}｜会话 ${if (has) "已保存" else "未保存"}" +
            if (s.loginCheckJs.isNotBlank()) "｜含登录态检查脚本" else ""
    }
}
