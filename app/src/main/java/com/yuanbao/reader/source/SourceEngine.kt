package com.yuanbao.reader.source

import com.yuanbao.reader.content.ContentPipeline
import com.yuanbao.reader.core.CredentialVault
import com.yuanbao.reader.model.Book
import com.yuanbao.reader.model.BookSource
import com.yuanbao.reader.model.Chapter
import com.yuanbao.reader.model.Codec
import com.yuanbao.reader.model.ReplaceRule
import com.yuanbao.reader.model.RuleSet
import com.yuanbao.reader.store.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

sealed class SearchEvent {
    /** 一个源出结果就发一次，界面 append 一张卡片；不预铺任何占位。 */
    data class Result(val sourceId: String, val name: String, val books: List<Book>, val costMs: Long) : SearchEvent()
    data class Failed(val sourceId: String, val name: String, val reason: String) : SearchEvent()
    /** 每完成一个源就报一次，界面显示「本批 X / Y · 命中 Z 本」。 */
    data class Progress(val done: Int, val total: Int, val hits: Int, val remaining: Int = 0) : SearchEvent()
    /** 逐源诊断：用户能看到「为什么 0 命中」，不再只有一句空态。 */
    data class Diag(
        val sourceId: String, val name: String, val state: String,
        val detail: String, val count: Int, val costMs: Long
    ) : SearchEvent()
    data class Done(
        val reason: String = "完成", val hasMore: Boolean = false,
        val nextOffset: Int = 0, val remaining: Int = 0
    ) : SearchEvent()
}

/**
 * 搜索运行参数（v4.3 对齐 Legado `AppConfig.threadCount` 与 hehecat/reader SSE 调度）。
 * 之前写死 12 并发 / 8s 单源 / 45s 总看门狗；实测人家量产源要 40~48s，
 * 8s 会把几乎所有源判死，45s 又会把整批砍掉 —— 这是 0 命中的第二层原因。
 */
data class SearchConfig(
    val concurrency: Int = 24,          // Legado 32 / hehecat 24 (clamp 1..128)
    val sourceTimeoutMs: Long = 20_000L, // Legado 30s / hehecat 15s HTTP + 60s deadline
    val windowSize: Int = 24,           // 一次只调度一个窗口，不再全量铺 278 个源
    val offset: Int = 0,
    val exact: Boolean = false,          // 精确搜索：书名/作者归一化等值（Legado 精准搜索）
    val allowWebView: Boolean = true    // 隐藏浏览器渲染通道（webView:true 或 JS 空壳自动回退）
)

data class DiagRow(
    val sourceId: String, val name: String, val state: String,
    val detail: String, val count: Int, val costMs: Long
)

/** 单源运行统计：成功率 / 平均延迟 / 连败，用于窗口排序与失效降权。 */
private data class SourceStat(
    var attempts: Int = 0, var ok: Int = 0, var latencySum: Long = 0,
    var consecutiveFail: Int = 0, var lastFailAt: Long = 0L
)

/** 书源编排层：窗口化流式搜索 → 详情 → 目录 → 正文 → 换源保进度。 */
class SourceEngine(
    private val store: Store,
    private var client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {
    /**
     * v4.6 书源发现页：用使用者自己导入的 `ruleExplore` + `exploreUrl` 解析分类书目。
     * 没有 explore 规则时回退到该源的 search 规则；由使用者导入的源决定，不自动触发。
     */
    suspend fun explore(sourceId: String, url: String, page: Int = 1): List<Book> =
        withContext(Dispatchers.IO) {
            val s = store.sourceById(sourceId) ?: return@withContext emptyList()
            try {
                val req = AnalyzeUrl.build(url.trim(), "", page, s.baseUrl, headers(s), source = s)
                val target = req.url.ifBlank { url.trim() }
                if (!target.startsWith("http")) return@withContext emptyList()
                val html = if (req.url.isBlank()) fetch(target, s)
                    else fetchRequest(req, s).first
                val vars = mutableMapOf(
                    "key" to "", "page" to page.toString(),
                    "baseUrl" to s.baseUrl, "src" to html, "result" to html
                )
                val r = if (s.explore.bookList.isNotBlank()) s.explore else s.search
                if (r.bookList.isBlank()) return@withContext emptyList()
                val blocks = RuleEvaluator.blocksFor(r.bookList, html, target, vars, jsLib = s.jsLib, source = s)
                if (blocks.isEmpty() || (blocks.size == 1 && blocks[0] == html))
                    return@withContext emptyList()
                blocks.mapNotNull { block ->
                    val c = ctxOf(block, target, s, vars)
                    val name = RuleEvaluator.eval(r.name, c).trim()
                    if (name.isBlank()) return@mapNotNull null
                    val raw = RuleEvaluator.eval(r.bookUrl, c).trim()
                    Book(
                        name = name,
                        author = RuleEvaluator.eval(r.author, c).trim(),
                        cover = decodeCover(s, RuleEvaluator.resolve(
                            RuleEvaluator.eval(r.coverUrl, c).trim(), target), target),
                        intro = RuleEvaluator.eval(r.intro, c).trim(),
                        sourceId = s.id,
                        sourceUrl = if (raw.isBlank()) target
                            else RuleEvaluator.resolve(raw, target),
                        origin = "net", group = s.group
                    )
                }
            } catch (e: Exception) { emptyList() }
        }

    /** 使用者自有凭证，由 AppContainer 注入；为空时不注入任何 Cookie。 */
    var vault: CredentialVault? = null

    /** 隐藏 WebView 需要应用 Context；由 AppContainer 注入，未注入时自动降级为纯 HTTP。 */
    var appContext: android.content.Context? = null
        set(value) { field = value; HiddenWebView.appContext = value?.applicationContext }

    private val stats = java.util.concurrent.ConcurrentHashMap<String, SourceStat>()
    /** 同 关键词+源 10 分钟结果缓存（hehecat search_cache 语义）。 */
    private val resultCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<Book>>>()
    private val seenKeys = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    @Volatile private var lastDiag = emptyList<DiagRow>()

    fun diagnostics(): List<DiagRow> = lastDiag

    /** v4.5：按域会话 Cookie 由 AppContainer 注入；不注入时保持 OkHttp 默认 NO_COOKIES。 */
    var cookieJarRef: DomainCookieJar? = null
        private set
    fun attachCookieJar(jar: okhttp3.CookieJar) {
        client = client.newBuilder().cookieJar(jar).build()
        if (jar is DomainCookieJar) cookieJarRef = jar
    }

    private fun headers(source: BookSource): MutableMap<String, String> {
        val m = linkedMapOf<String, String>("User-Agent" to "YanDu/4.5 (Android)")
        try {
            val o = JSONObject(source.headersJson.ifBlank { "{}" })
            o.keys().forEach { k -> m[k] = o.optString(k) }
        } catch (e: Exception) { }
        vault?.forUrl(source.baseUrl.ifBlank { source.searchUrl })?.let { (cookie, extra) ->
            if (cookie.isNotBlank() && !m.containsKey("Cookie")) m["Cookie"] = cookie
            extra.forEach { (k, v) -> if (!m.containsKey(k)) m[k] = v }
        }
        return m
    }

    private suspend fun fetch(url: String, source: BookSource): String =
        fetchRequest(UrlRequest(url = url), source).first

    /** v5.2：同源并发滑窗，按订阅的 concurrentRate 生效；0 表示不限。 */
    private val rateLimiter = RateLimiter()
    fun rateLimitFor(s: BookSource): Int = rateLimiter.limitFor(s)

    /** v5.2：封面解码脚本（coverDecodeJs）——规则自带的封面 URL 后处理。 */
    private fun decodeCover(s: BookSource, cover: String, url: String): String {
        if (cover.isBlank() || s.coverDecodeJs.isBlank()) return cover
        val out = JsSandbox.eval(s.coverDecodeJs, cover, url,
            mapOf("baseUrl" to s.baseUrl, "result" to cover),
            jsLib = s.jsLib, source = s)
        return out.trim().ifBlank { cover }
    }

    /** 支持 ,{...} URL 后缀：method / body / headers / charset / retry / bodyJs。 */
    private suspend fun fetchRequest(req: UrlRequest, source: BookSource): Pair<String, String> =
        rateLimiter.withPermit(source) { fetchRequestInner(req, source) }

    private suspend fun fetchRequestInner(req: UrlRequest, source: BookSource): Pair<String, String> =
        withContext(Dispatchers.IO) {
            var lastErr: Exception? = null
            repeat(req.retry + 1) {
                try {
                    val b = Request.Builder().url(req.url)
                    val h = headers(source).toMutableMap().apply { putAll(req.headers) }
                    h.forEach { (k, v) -> if (k.isNotBlank()) b.header(k, v) }
                    when (req.method) {
                        "POST" -> b.post(
                            (req.body ?: "").toRequestBody(
                                (req.headers["Content-Type"] ?: "application/x-www-form-urlencoded; charset=${req.charset}")
                                    .toMediaTypeOrNull()
                            )
                        )
                        "HEAD" -> b.head()
                        else -> b.get()
                    }
                    client.newCall(b.build()).execute().use { resp ->
                        if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                        val bytes = resp.body?.bytes() ?: ByteArray(0)
                        val cs = try { java.nio.charset.Charset.forName(req.charset) }
                        catch (e: Exception) { Charsets.UTF_8 }
                        var text = String(bytes, cs)
                        req.bodyJs?.let { js ->
                            text = JsSandbox.eval(js, text, req.url,
                                mapOf("baseUrl" to req.url, "result" to text),
                                jsLib = source.jsLib, source = source)
                        }
                        val finalUrl = resp.request.url.toString()
                        return@withContext text to finalUrl
                    }
                } catch (e: Exception) {
                    lastErr = e
                    if (e is kotlinx.coroutines.CancellationException) throw e
                }
            }
            throw lastErr ?: IllegalStateException("请求失败")
        }

    /** 保留旧模板函数（目录/正文仍用），URL 绝对化统一走 AnalyzeUrl。 */
    private fun url(template: String, key: String, page: Int = 1): String {
        val enc = try { URLEncoder.encode(key, "UTF-8") } catch (e: Exception) { key }
        return template.replace("{{key}}", enc).replace("{key}", enc)
            .replace("{{page}}", page.toString()).replace("{page}", page.toString())
    }

    private fun ctxOf(html: String, url: String, source: BookSource, vars: Map<String, String> = emptyMap()) =
        EvalContext(html, url, vars.toMutableMap(), headers(source), source.jsLib, source)

    /** 全角转半角 + 小写 + 去空白，用于本地筛选、精确匹配与去重。 */
    private fun normalize(s: String): String = s.trim().lowercase().map { c ->
        when {
            c == '\u3000' -> ' '
            c.code in 0xFF01..0xFF5E -> (c.code - 0xFEE0).toChar()
            else -> c
        }
    }.joinToString("").filter { !it.isWhitespace() }

    private fun successRate(id: String): Double {
        val st = stats[id] ?: return -1.0
        return if (st.attempts == 0) -1.0 else st.ok.toDouble() / st.attempts
    }
    private fun avgLatency(id: String): Long {
        val st = stats[id] ?: return 3000L
        return if (st.attempts == 0) 3000L else st.latencySum / st.attempts
    }
    /** 未测源先试（否则永远不知道好坏）→ 有成功率优先 → 全失败排后 → 延迟升序。 */
    private fun orderSources(list: List<BookSource>): List<BookSource> =
        list.sortedWith(compareBy<BookSource> {
            // 实测成功率优先；没有统计数据的源交给订阅维护者写下的元数据排序
            val r = successRate(it.id)
            when { r < 0 -> 1; r > 0 -> 0; else -> 2 }
        }.thenByDescending { successRate(it.id) }
         .thenByDescending { it.weight }
         .thenBy { if (it.customOrder > 0) it.customOrder else Int.MAX_VALUE }
         .thenBy { if (it.respondTime in 1..60_000) it.respondTime else Long.MAX_VALUE }
         .thenBy { avgLatency(it.id) }
         .thenByDescending { it.health })

    /**
     * 窗口化流式搜索（v4.3，按 Legado SearchModel + hehecat SSE 调度重写）。
     *
     * · 一次只调度 windowSize 个源，按成功率/延迟排序，Done 带 hasMore 可「继续下一批」；
     * · 并发默认 24（Legado 32 / hehecat 24），单源 20s，无全局 45s 砍批；
     * · AnalyzeUrl 处理相对路径 / ,{...} 后缀 / POST / charset / JS URL；
     * · 逐源 Diag：OK / EMPTY / RULE / HTTP / TIMEOUT / CACHE / SKIPPED，界面可见；
     * · 无 {{key}} 的书源按书名/作者本地筛选；精确模式走归一化等值；
     * · 按 name+author 去重；bookUrl 为空回退响应 URL；coverUrl 绝对化；
     * · 10 分钟结果缓存、连败 3 次 600s 内跳过、统计写回 health。
     */
    fun search(
        keyword: String, sources: List<BookSource>,
        config: SearchConfig = SearchConfig()
    ): Flow<SearchEvent> = channelFlow {
        val all = orderSources(sources.filter {
            it.enabled && it.enabledSearch && it.searchUrl.isNotBlank()
        })
        val totalAll = all.size
        if (totalAll == 0) {
            send(SearchEvent.Done("没有启用且带搜索地址的书源"))
            return@channelFlow
        }
        val from = config.offset.coerceIn(0, totalAll)
        val window = all.drop(from).take(config.windowSize)
        val remaining = (totalAll - from - window.size).coerceAtLeast(0)
        if (window.isEmpty()) {
            send(SearchEvent.Done("没有更多书源了", false, from, 0))
            return@channelFlow
        }
        seenKeys.clear()
        lastDiag = emptyList()
        val diag = java.util.Collections.synchronizedList(mutableListOf<DiagRow>())
        val ch = kotlinx.coroutines.channels.Channel<BookSource>(
            kotlinx.coroutines.channels.Channel.UNLIMITED
        )
        window.forEach { ch.trySend(it) }
        ch.close()
        val done = java.util.concurrent.atomic.AtomicInteger(0)
        val hits = java.util.concurrent.atomic.AtomicInteger(0)
        fun report() = trySend(SearchEvent.Progress(done.get(), window.size, hits.get(), remaining))
        fun addDiag(id: String, name: String, state: String, detail: String,
                    count: Int, cost: Long) {
            val row = DiagRow(id, name, state, detail, count, cost)
            diag.add(row)
            trySend(SearchEvent.Diag(row.sourceId, row.name, row.state, row.detail, row.count, row.costMs))
        }

        val workers = config.concurrency.coerceIn(1, 128).coerceAtMost(window.size)
        kotlinx.coroutines.coroutineScope {
            repeat(workers) {
                launch(Dispatchers.IO) {
                    for (s in ch) {
                        val t0 = System.currentTimeMillis()
                        var state = "OK"
                        var detail = ""
                        var count = 0
                        try {
                            kotlinx.coroutines.withTimeout(
                                if (s.bookSourceTimeout > 0) s.bookSourceTimeout * 1000L
                                else config.sourceTimeoutMs
                            ) {
                                // 连败降权：hehecat 600s 失效快照语义
                                val st0 = stats[s.id]
                                if (st0 != null && st0.consecutiveFail >= 3 &&
                                    System.currentTimeMillis() - st0.lastFailAt < 600_000L) {
                                    state = "SKIPPED"; detail = "连败降权，10 分钟内跳过"
                                    return@withTimeout
                                }
                                val cacheKey = s.id + "|" + keyword
                                val cached = resultCache[cacheKey]
                                if (cached != null && System.currentTimeMillis() - cached.first < 600_000L) {
                                    val books = cached.second
                                    count = books.size
                                    state = "CACHE"; detail = "命中 10 分钟结果缓存"
                                    if (books.isNotEmpty()) {
                                        hits.addAndGet(books.size)
                                        send(SearchEvent.Result(s.id, s.name, books, 0))
                                    }
                                    return@withTimeout
                                }

                                val req = AnalyzeUrl.build(s.searchUrl, keyword, 1, s.baseUrl, headers(s), source = s)
                                if (req.url.isBlank() || !req.url.startsWith("http")) {
                                    state = "URL"
                                    detail = "构造结果 [${req.url.take(80)}]｜模板 ${s.searchUrl.take(70)}｜base ${s.baseUrl.take(60)}"
                                    return@withTimeout
                                }
                                // 真网络错误保持 HTTP 分类，不与规则错误混在一起
                                val fetched = fetchRequest(req, s)
                                var html = fetched.first
                                val finalUrl = fetched.second

                                // ——— 隐藏浏览器渲染通道 ———
                                // 触发：书源声明 ,{"webView":true}，或 HTTP 结果疑似 JS 渲染前空壳。
                                // 取回渲染后的 outerHTML 再交给同一套规则引擎，不针对任何站点。
                                var usedRender = false
                                val needRender = config.allowWebView && HiddenWebView.available() &&
                                    (req.webView || HiddenWebView.looksLikeShell(html))
                                if (needRender) {
                                    val rendered = HiddenWebView.render(req.url, headers(s)["User-Agent"])
                                    if (rendered.length > html.length) {
                                        html = rendered
                                        usedRender = true
                                    }
                                }
                                if (usedRender) detail = "隐藏浏览器渲染后 DOM ${html.length} 字符"

                                val r = s.search
                                val vars = mapOf(
                                    "key" to keyword, "page" to "1",
                                    "baseUrl" to s.baseUrl, "src" to html, "result" to html
                                )
                                // 规则求值单独兜底：正则 / 选择器语法异常是本地 bug，
                                // v4.3 会被外层误标成「请求失败」，这里归到 RULE_ERR。
                                var books = try {
                                    val blocks = RuleEvaluator.blocksFor(
                                        r.bookList, html, finalUrl, vars.toMutableMap(),
                                        jsLib = s.jsLib, source = s
                                    )
                                    if (blocks.isEmpty() || (blocks.size == 1 && blocks[0] == html)) {
                                        if (state == "OK") {
                                            state = "RULE"
                                            detail = "bookList 规则未命中（响应 ${html.length} 字符）"
                                        }
                                    }
                                    blocks.mapNotNull { block ->
                                        val c = ctxOf(block, finalUrl, s, vars)
                                        val name = RuleEvaluator.eval(r.name, c).trim()
                                        if (name.isBlank()) return@mapNotNull null
                                        val rawUrl = RuleEvaluator.eval(r.bookUrl, c).trim()
                                        // legado getSearchItem：bookUrl 为空回退当前响应 URL
                                        val bookUrl = if (rawUrl.isBlank()) finalUrl
                                        else RuleEvaluator.resolve(rawUrl, finalUrl)
                                        Book(
                                            name = name,
                                            author = RuleEvaluator.eval(r.author, c).trim(),
                                            cover = decodeCover(s, RuleEvaluator.resolve(
                                                RuleEvaluator.eval(r.coverUrl, c).trim(), finalUrl), finalUrl),
                                            intro = RuleEvaluator.eval(r.intro, c).trim(),
                                            sourceId = s.id,
                                            sourceUrl = bookUrl,
                                            origin = "net",
                                            group = s.group
                                        )
                                    }
                                } catch (re: Exception) {
                                    if (re is kotlinx.coroutines.CancellationException) throw re
                                    state = "RULE_ERR"
                                    detail = "规则求值异常：${re.message?.take(100)
                                        ?: re.javaClass.simpleName}"
                                    emptyList()
                                }
                                if (state == "RULE_ERR") return@withTimeout

                                // 无 {{key}} 占位符 → legado 语义：在当前页按书名/作者本地筛选
                                if (!req.hasKey) {
                                    val q = normalize(keyword)
                                    books = books.filter { b ->
                                        normalize(b.name).contains(q) || normalize(b.author).contains(q)
                                    }
                                    if (detail.isBlank()) detail = "本地筛选（搜索地址无关键词占位符）"
                                }
                                // 精确搜索：归一化等值
                                if (config.exact) {
                                    val q = normalize(keyword)
                                    books = books.filter { b ->
                                        normalize(b.name) == q ||
                                            (b.author.isNotBlank() && normalize(b.author) == q)
                                    }
                                }
                                // 按 归一化(书名+作者) 去重（hehecat / Legado 均按书目指纹）
                                books = books.filter { b ->
                                    seenKeys.add(normalize(b.name) + "|" + normalize(b.author))
                                }
                                count = books.size
                                if (books.isEmpty()) {
                                    if (state == "OK") {
                                        state = "EMPTY"
                                        detail = if (detail.isBlank()) "解析出书但被筛选/去重，0 条可用" else detail
                                    }
                                } else {
                                    if (detail.isBlank()) detail = "命中 $count 本"
                                    resultCache[cacheKey] = System.currentTimeMillis() to books
                                    hits.addAndGet(books.size)
                                    send(SearchEvent.Result(s.id, s.name, books,
                                        System.currentTimeMillis() - t0))
                                }
                            }
                        } catch (e: Exception) {
                            if (e is kotlinx.coroutines.CancellationException) throw e
                            val ruleLike = e.message?.let { m ->
                                m.contains("regexp", true) || m.contains("Syntax error", true) ||
                                    m.contains("Pattern", true)
                            } == true
                            state = when {
                                e is kotlinx.coroutines.TimeoutCancellationException -> "TIMEOUT"
                                ruleLike -> "RULE_ERR"
                                else -> "HTTP"
                            }
                            detail = when (e) {
                                is kotlinx.coroutines.TimeoutCancellationException ->
                                    "单源超过 ${config.sourceTimeoutMs / 1000}s"
                                else -> e.message?.take(110) ?: "请求失败"
                            }
                        } finally {
                            val cost = System.currentTimeMillis() - t0
                            // 统计与 health 写回
                            val st = stats.getOrPut(s.id) { SourceStat() }
                            synchronized(st) {
                                st.attempts++
                                st.latencySum += cost
                                if (state == "OK" || state == "CACHE") {
                                    st.ok++; st.consecutiveFail = 0
                                } else if (state != "SKIPPED") {
                                    st.consecutiveFail++; st.lastFailAt = System.currentTimeMillis()
                                }
                            }
                            addDiag(s.id, s.name, state, detail, count, cost)
                            done.incrementAndGet()
                            report()
                        }
                    }
                }
            }
        }
        // 统计写回 health：成功率高的源下一轮排前，全失败的降权
        runCatching {
            val list = store.sources().toMutableList()
            var changed = false
            for (i in list.indices) {
                val st = stats[list[i].id] ?: continue
                val h = if (st.attempts == 0) list[i].health
                else (st.ok * 100 / st.attempts).coerceIn(0, 100)
                if (h != list[i].health) { list[i] = list[i].copy(health = h); changed = true }
            }
            if (changed) store.saveSources(list)
        }
        lastDiag = diag.toList()
        val hasMore = remaining > 0
        send(SearchEvent.Done(
            if (hasMore) "本批完成，还有 $remaining 个源" else "全部完成",
            hasMore, from + window.size, remaining
        ))
    }

    suspend fun toc(book: Book, source: BookSource? = null): List<Chapter> = withContext(Dispatchers.IO) {
        val s = source ?: store.sources().firstOrNull { it.id == book.sourceId } ?: return@withContext emptyList()
        val start = book.sourceUrl.ifBlank { book.id }
        val r = s.toc
        val seen = mutableSetOf<String>()
        val out = mutableListOf<Chapter>()
        var next = start
        var page = 0
        while (next.isNotBlank() && page < 20 && seen.add(next)) {
            val html = try { fetch(RuleEvaluator.resolve(next, s.baseUrl), s) } catch (e: Exception) { break }
            val blocks = RuleEvaluator.blocksFor(r.chapterList, html, next, jsLib = s.jsLib, source = s)
            for (b in blocks) {
                val c = ctxOf(b, next, s)
                val title = RuleEvaluator.eval(r.chapterName, c).trim()
                if (title.isBlank()) continue
                val link = RuleEvaluator.resolve(RuleEvaluator.eval(r.chapterUrl, c).trim(), next)
                out.add(Chapter(book.id, out.size, title, link, Codec.fingerprint(title)))
            }
            next = RuleEvaluator.eval(r.nextTocUrl, ctxOf(html, next, s)).trim()
            if (next.isNotBlank()) next = RuleEvaluator.resolve(next, s.baseUrl)
            page++
        }
        store.saveChapters(book.id, out)
        out
    }

    suspend fun content(chapter: Chapter, source: BookSource? = null, rules: List<ReplaceRule> = emptyList()): String =
        withContext(Dispatchers.IO) {
            val s = source ?: store.sources().firstOrNull { it.enabled }
            if (s == null || chapter.url.isBlank()) return@withContext ""
            // toc() 里 chapterUrl 规则已求值，这里 chapter.url 就是可请求的地址
            val resolved = RuleEvaluator.resolve(chapter.url, s.baseUrl)
            val html = fetch(resolved, s)
            val r = s.content
            val c = ctxOf(html, resolved, s)
            if (r.init.isNotBlank()) RuleEvaluator.eval(r.init, c)
            val raw = RuleEvaluator.eval(r.content, c).ifBlank { ContentPipeline.extractBody(html) }
            ContentPipeline.purify(raw, rules, "source", s.id)
        }

    /** 换源：按章节标题指纹匹配，保留阅读进度、笔记与书签，不静默丢失。 */
    fun switchSource(book: Book, newSource: BookSource, candidates: List<Chapter>): SwitchResult {
        val old = store.chapters(book.id)
        val map = candidates.associateBy { it.fingerprint }
        val matches = old.count { map.containsKey(it.fingerprint) }
        val p = store.progress(book.id)
        val targetIndex = if (p.chapterIndex in old.indices) {
            val fp = old[p.chapterIndex].fingerprint
            candidates.indexOfFirst { it.fingerprint == fp }.takeIf { it >= 0 } ?: p.chapterIndex
        } else p.chapterIndex
        store.saveChapters(book.id, candidates)
        val nb = book.copy(
            sourceId = newSource.id,
            sourceUrl = candidates.firstOrNull()?.url ?: book.sourceUrl,
            chapterCount = candidates.size
        )
        val list = store.books()
        val idx = list.indexOfFirst { it.id == book.id }
        if (idx >= 0) list[idx] = nb else list.add(nb)
        store.saveBooks(list)
        store.saveProgress(p.copy(chapterIndex = targetIndex, offset = 0))
        return SwitchResult(matches, old.size, candidates.size, targetIndex)
    }

    /**
     * 兼容导入：同时认砚读原生字段与 legado 通用书源字段（ruleSearch / searchRule /
     * ruleToc / tocRule / ruleContent / contentRule / ruleBookInfo），只映射公开 JSON 语义，
     * 不引用任何参考实现的包名或类名。完整诊断见 [SourceCompat.ImportReport]。
     */
    fun importSources(json: String): List<BookSource> = SourceCompat.parse(json).first

    fun importWithReport(json: String, label: String = "粘贴文本") =
        SourceCompat.parse(json, label)
}

data class SwitchResult(
    val matched: Int,
    val oldCount: Int,
    val newCount: Int,
    val targetChapterIndex: Int
) {
    val reliable: Boolean get() = oldCount == 0 || matched * 2 >= oldCount
}
