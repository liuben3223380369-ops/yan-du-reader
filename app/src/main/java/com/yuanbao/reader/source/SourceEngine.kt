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
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

sealed class SearchEvent {
    /** 一个源出结果就发一次，界面 append 一张卡片；不预铺任何占位。 */
    data class Result(val sourceId: String, val name: String, val books: List<Book>, val costMs: Long) : SearchEvent()
    data class Failed(val sourceId: String, val name: String, val reason: String) : SearchEvent()
    /** 每完成一个源就报一次，界面显示「已完成 X / Y · 命中 Z 本」。 */
    data class Progress(val done: Int, val total: Int, val hits: Int) : SearchEvent()
    data class Done(val reason: String = "完成") : SearchEvent()
}

/** 书源编排层：并发流式搜索 → 详情 → 目录 → 正文 → 换源保进度。 */
class SourceEngine(
    private val store: Store,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {
    /** 使用者自有凭证，由 AppContainer 注入；为空时不注入任何 Cookie。 */
    var vault: CredentialVault? = null

    private fun headers(source: BookSource): MutableMap<String, String> {
        val m = linkedMapOf<String, String>("User-Agent" to "YanDu/4.0 (Android)")
        try {
            val o = JSONObject(source.headersJson.ifBlank { "{}" })
            o.keys().forEach { m[it] = o.optString(it) }
        } catch (e: Exception) { }
        // 只追加使用者手动录入、且按 host 隔离的凭证；不覆盖书源显式声明的同名头
        vault?.forUrl(source.baseUrl.ifBlank { source.searchUrl })?.let { (cookie, extra) ->
            if (cookie.isNotBlank() && !m.containsKey("Cookie")) m["Cookie"] = cookie
            extra.forEach { (k, v) -> if (!m.containsKey(k)) m[k] = v }
        }
        return m
    }

    private suspend fun fetch(url: String, source: BookSource): String = withContext(Dispatchers.IO) {
        val b = Request.Builder().url(url)
        headers(source).forEach { (k, v) -> b.header(k, v) }
        client.newCall(b.build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            resp.body?.string() ?: ""
        }
    }

    private fun url(template: String, key: String, page: Int = 1): String {
        val enc = try { URLEncoder.encode(key, "UTF-8") } catch (e: Exception) { key }
        // 必须先替换双花括号：否则 "{key}" 会先把 "{{key}}" 破坏成 "{enc}"
        return template.replace("{{key}}", enc).replace("{key}", enc)
            .replace("{{page}}", page.toString()).replace("{page}", page.toString())
    }

    private fun ctxOf(html: String, url: String, source: BookSource) =
        EvalContext(html, url, mutableMapOf(), headers(source))

    /**
     * 流式并发搜索（v4.2 重构）。
     *
     * · Channel + 固定 12 个 worker 消费书源，不再为 324 个源各起一个协程；
     *   之前用阻塞式许可获取，不可取消，collector 取消后仍可能挂住 IO 线程。
     * · 单源 8s 硬超时；按 health 降序优先搜健康源。
     * · 每个源结束即发 Progress，出结果立刻发 Result，界面 append，先到先显示。
     * · coroutineScope 等全部 worker 结束再发 Done；外层 45s 看门狗在 UI 层。
     */
    fun search(keyword: String, sources: List<BookSource>): Flow<SearchEvent> = channelFlow {
        val active = sources.filter { it.enabled && it.searchUrl.isNotBlank() }
            .sortedByDescending { it.health }
        val total = active.size
        if (total == 0) {
            send(SearchEvent.Done("没有启用且带搜索地址的书源"))
            return@channelFlow
        }
        val ch = kotlinx.coroutines.channels.Channel<BookSource>(
            kotlinx.coroutines.channels.Channel.UNLIMITED
        )
        active.forEach { ch.trySend(it) }
        ch.close()
        val done = java.util.concurrent.atomic.AtomicInteger(0)
        val hits = java.util.concurrent.atomic.AtomicInteger(0)
        fun report() = trySend(SearchEvent.Progress(done.get(), total, hits.get()))

        val workers = minOf(12, total)
        kotlinx.coroutines.coroutineScope {
            repeat(workers) {
                launch(Dispatchers.IO) {
                    for (s in ch) {
                        val t0 = System.currentTimeMillis()
                        try {
                            kotlinx.coroutines.withTimeout(8_000L) {
                                val u = RuleEvaluator.resolve(url(s.searchUrl, keyword), s.baseUrl)
                                val html = fetch(u, s)
                                val r = s.search
                                val blocks = RuleEvaluator.blocksFor(r.bookList, html, u)
                                val books = blocks.mapNotNull { block ->
                                    val c = ctxOf(block, u, s)
                                    val name = RuleEvaluator.eval(r.name, c).trim()
                                    if (name.isBlank()) return@mapNotNull null
                                    Book(
                                        name = name,
                                        author = RuleEvaluator.eval(r.author, c).trim(),
                                        cover = RuleEvaluator.resolve(RuleEvaluator.eval(r.coverUrl, c).trim(), u),
                                        intro = RuleEvaluator.eval(r.intro, c).trim(),
                                        sourceId = s.id,
                                        sourceUrl = RuleEvaluator.resolve(RuleEvaluator.eval(r.bookUrl, c).trim(), u),
                                        origin = "net",
                                        group = s.group
                                    )
                                }
                                if (books.isNotEmpty()) hits.addAndGet(books.size)
                                send(SearchEvent.Result(s.id, s.name, books, System.currentTimeMillis() - t0))
                            }
                        } catch (e: Exception) {
                            val why = when (e) {
                                is kotlinx.coroutines.TimeoutCancellationException -> "超时 8s"
                                else -> e.message?.take(48) ?: "请求失败"
                            }
                            send(SearchEvent.Failed(s.id, s.name, why))
                        } finally {
                            done.incrementAndGet()
                            report()
                        }
                    }
                }
            }
        }
        send(SearchEvent.Done("全部 $total 个源已处理"))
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
            val blocks = RuleEvaluator.blocksFor(r.chapterList, html, next)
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
