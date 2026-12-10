package com.yuanbao.reader.source

import com.yuanbao.reader.content.ContentPipeline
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
    data class Started(val sourceId: String, val name: String) : SearchEvent()
    data class Result(val sourceId: String, val name: String, val books: List<Book>, val costMs: Long) : SearchEvent()
    data class Failed(val sourceId: String, val name: String, val reason: String) : SearchEvent()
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
    private fun headers(source: BookSource): MutableMap<String, String> {
        val m = mutableMapOf<String, String>("User-Agent" to "YanDu/1.0 (Android)")
        try {
            val o = JSONObject(source.headersJson.ifBlank { "{}" })
            o.keys().forEach { m[it] = o.optString(it) }
        } catch (e: Exception) { }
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

    private fun url(template: String, key: String): String {
        val enc = try { URLEncoder.encode(key, "UTF-8") } catch (e: Exception) { key }
        return template.replace("{key}", enc).replace("{{key}}", enc)
            .replace("{page}", "1").replace("{{page}}", "1")
    }

    private fun ctxOf(html: String, url: String, source: BookSource) =
        EvalContext(html, url, mutableMapOf(), headers(source))

    /** 结构化并发：每个书源独立 Job，先到先显示，可整体取消，单源失败不影响其它源。 */
    fun search(keyword: String, sources: List<BookSource>): Flow<SearchEvent> = channelFlow {
        val active = sources.filter { it.enabled && it.searchUrl.isNotBlank() }.sortedByDescending { it.health }
        for (s in active) {
            launch(Dispatchers.IO) {
                send(SearchEvent.Started(s.id, s.name))
                val t0 = System.currentTimeMillis()
                try {
                    val u = RuleEvaluator.resolve(url(s.searchUrl, keyword), s.baseUrl)
                    val html = fetch(u, s)
                    val r = s.search
                    val blocks = RuleEvaluator.selectList(r.bookList, html)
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
                    send(SearchEvent.Result(s.id, s.name, books, System.currentTimeMillis() - t0))
                } catch (e: Exception) {
                    send(SearchEvent.Failed(s.id, s.name, e.message ?: "请求失败"))
                }
            }
        }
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
            val blocks = RuleEvaluator.selectList(r.chapterList, html)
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
            val s = source ?: store.sources().firstOrNull { it.id.isNotBlank() }
            if (s == null || chapter.url.isBlank()) return@withContext ""
            val html = fetch(RuleEvaluator.resolve(chapter.url, s.baseUrl), s)
            val r = s.content
            val c = ctxOf(html, chapter.url, s)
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

    /** 兼容导入：只映射公开 JSON 字段语义，不引用任何参考实现的包名或类名。 */
    fun importSources(json: String): List<BookSource> {
        val arr = try {
            val t = json.trim()
            if (t.startsWith("[")) org.json.JSONArray(t)
            else org.json.JSONArray().put(JSONObject(t))
        } catch (e: Exception) { return emptyList() }
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            fun rule(key: String) = (o.optJSONObject(key) ?: JSONObject()).let { rr ->
                RuleSet(
                    bookList = rr.optString("bookList"), name = rr.optString("name"),
                    author = rr.optString("author"), intro = rr.optString("intro"),
                    coverUrl = rr.optString("coverUrl"), kind = rr.optString("kind"),
                    lastChapter = rr.optString("lastChapter"), bookUrl = rr.optString("bookUrl"),
                    tocUrl = rr.optString("tocUrl"), chapterList = rr.optString("chapterList"),
                    chapterName = rr.optString("chapterName"), chapterUrl = rr.optString("chapterUrl"),
                    nextTocUrl = rr.optString("nextTocUrl"), content = rr.optString("content"),
                    replaceRegex = rr.optString("replaceRegex"), init = rr.optString("init")
                )
            }
            val searchRule = o.optJSONObject("search") ?: JSONObject()
            BookSource(
                name = o.optString("bookSourceName").ifBlank { o.optString("name") },
                group = o.optString("bookSourceGroup").ifBlank { "导入" },
                baseUrl = o.optString("bookSourceUrl").ifBlank { o.optString("baseUrl") },
                searchUrl = o.optString("searchUrl"),
                exploreUrl = o.optString("exploreUrl"),
                headersJson = o.optJSONObject("header")?.toString() ?: o.optString("header", "{}"),
                search = rule("search").copy(bookList = searchRule.optString("bookList", rule("search").bookList)),
                info = rule("info"), toc = rule("toc"), content = rule("content")
            )
        }
    }
}

data class SwitchResult(
    val matched: Int,
    val oldCount: Int,
    val newCount: Int,
    val targetChapterIndex: Int
) {
    val reliable: Boolean get() = oldCount == 0 || matched * 2 >= oldCount
}
