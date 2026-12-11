package com.yuanbao.reader.source

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import kotlin.coroutines.resume

/**
 * 隐藏 WebView 渲染通道（v4.4 新增，中性通用组件）。
 *
 * 对照公开实现：Legado `AnalyzeUrl` 的 `UrlOption.webView=true` → `BackstageWebView`
 * 渲染页面后取 DOM；hehecat/reader 的 `solve_cf_challenge` 浏览器反爬求解。
 * 纯 OkHttp 只能拿到服务器原始 HTML，站点若靠 JS 渲染列表/需要执行页面脚本，
 * 拿到的就是空壳 —— 这是「同一个书源在别的阅读器能搜到、本项目不行」的一类真实原因。
 *
 * 边界（与 APP 内红色声明一致）：
 * · 只渲染**使用者主动导入的书源**给出的地址，不预置任何站点；
 * · 不注入账号 / Cookie（除书源显式声明的 User-Agent）、不自动填表、
 *   不识别验证码、不绕过登录、不执行任何站点专用破解逻辑；
 * · 不持久化页面内容，取完 outerHTML 立即销毁；
 * · 一切只能用于你有权访问的内容。
 */
object HiddenWebView {

    @Volatile var appContext: Context? = null

    /** v4.5：并发上限，避免 300+ 源同时判成空壳时创建大量 WebView 实例。 */
    private val permits = Semaphore(2)
    @Volatile var activeCount = 0
        private set

    /**
     * 站点响应写回的会话 Cookie（按域）。由 AppContainer 注入；为空时不写任何 Cookie。
     * 只延续会话，不注入账号、不自动填表、不识别验证码、不绕过登录。
     */
    @Volatile var sessionCookieProvider: ((String) -> String)? = null

    /** 是否可用（无 Context 或 WebView 不可创建时降级为纯 HTTP）。 */
    fun available(): Boolean = appContext != null

    /**
     * 加载 URL 并返回 **JS 渲染后** 的 `document.documentElement.outerHTML`。
     * WebView 必须在主线程创建/销毁；用 Handler 切主线程 + suspendCancellableCoroutine 等待。
     * 外层请自带 withTimeout。
     */
    @SuppressLint("SetJavaScriptEnabled")
    suspend fun render(
        url: String,
        userAgent: String? = null,
        settleMs: Long = 900L
    ): String = permits.withPermit { renderInner(url, userAgent, settleMs) }

    private suspend fun renderInner(
        url: String,
        userAgent: String? = null,
        settleMs: Long = 900L
    ): String = suspendCancellableCoroutine { cont ->
        val ctx = appContext
        if (ctx == null || url.isBlank() ||
            !(url.startsWith("http://") || url.startsWith("https://"))) {
            if (cont.isActive) cont.resume("")
            return@suspendCancellableCoroutine
        }
        val main = Handler(Looper.getMainLooper())
        main.post {
            var view: WebView? = null
            var finished = false
            fun finish(value: String) {
                if (finished) return
                finished = true
                try { view?.stopLoading(); view?.destroy() } catch (e: Throwable) { }
                if (activeCount > 0) activeCount--
                if (cont.isActive) cont.resume(value)
            }
            try {
                val v = WebView(ctx)
                view = v
                v.settings.javaScriptEnabled = true
                v.settings.domStorageEnabled = true
                v.settings.loadsImagesAutomatically = false
                v.settings.blockNetworkImage = true
                if (!userAgent.isNullOrBlank()) v.settings.userAgentString = userAgent
                v.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        // 等一小段让异步 JS / 前端框架把列表挂到 DOM 上
                        main.postDelayed({
                            try {
                                v.evaluateJavascript(
                                    "document.documentElement.outerHTML"
                                ) { raw ->
                                    val html = decodeJsString(raw)
                                    finish(html)
                                }
                            } catch (e: Throwable) { finish("") }
                        }, settleMs)
                    }
                    override fun onReceivedError(
                        view: WebView?, request: android.webkit.WebResourceRequest?,
                        error: android.webkit.WebResourceError?
                    ) {
                        // 子资源失败不视为整页失败；主文档失败时 onPageFinished 仍会回来
                    }
                }
                try {
                    val host = android.net.Uri.parse(url).host ?: ""
                    val cookies = sessionCookieProvider?.invoke(host) ?: ""
                    if (host.isNotBlank() && cookies.isNotBlank()) {
                        val cm = android.webkit.CookieManager.getInstance()
                        cm.setCookie(url, cookies)
                        cm.flush()
                    }
                } catch (e: Throwable) { }
                activeCount++
                v.loadUrl(url)
                // 兜底：即使 onPageFinished 不回来也不能永久挂住
                main.postDelayed({ finish("") }, 15_000L)
                cont.invokeOnCancellation { finish("") }
            } catch (e: Throwable) {
                finish("")
            }
        }
    }

    /** evaluateJavascript 返回的是 JSON 字符串字面量，需还原成原始 HTML。 */
    private fun decodeJsString(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        return try {
            JSONObject("{\"v\":$raw}").optString("v") ?: ""
        } catch (e: Exception) {
            val t = raw.trim()
            val quote = '"'
            if (t.length >= 2 && t.first() == quote && t.last() == quote)
                t.substring(1, t.length - 1) else ""
        }
    }

    /** 判断 HTTP 拿到的 HTML 是否像「JS 渲染前的空壳」。通用特征，不针对任何站点。 */
    fun looksLikeShell(html: String): Boolean {
        if (html.isBlank()) return true
        if (html.length < 600) return true
        val lower = html.lowercase()
        val shellHints = listOf(
            "enable javascript", "请启用javascript", "请开启javascript",
            "just a moment", "cf-challenge", "checking your browser",
            "loading...", "<noscript"
        )
        if (shellHints.any { lower.contains(it) }) return true
        // 几乎没有任何链接/列表容器 → 大概率是骨架页
        val anchors = Regex("<a\\b", RegexOption.IGNORE_CASE).findAll(html).count()
        return anchors < 2
    }
}
