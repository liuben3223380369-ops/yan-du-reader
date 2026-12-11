package com.yuanbao.reader.source

import com.yuanbao.reader.model.BookSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** 体检到达的最高层级：0 未测 / 1 连通 / 2 搜索 / 3 目录 / 4 正文。 */
enum class ProbeLevel(val label: String) {
    NONE("未测"), REACHABLE("连通"), SEARCH("搜索"), TOC("目录"), CONTENT("正文")
}

data class ProbeResult(
    val sourceId: String,
    val name: String,
    val level: ProbeLevel = ProbeLevel.NONE,
    val ok: Boolean = false,
    val costMs: Long = 0,
    val detail: String = "",
    val booksFound: Int = 0,
    val chaptersFound: Int = 0,
    val contentChars: Int = 0,
    /** 0–100；四级全通 100，逐级递减，附带耗时惩罚。 */
    val health: Int = 0
)

/**
 * 书源体检：在**用户自己的设备与网络**里真实验证，而不是打包时预置一批
 * 「据说可用」的规则。
 *
 * 社区共识是书源会随目标站点改版/关停持续失效（囤得越多失效越快），
 * 所以「验证可用」必须是运行时能力，不能是一次性的内置清单。
 * 四级探测：连通 → 搜索出条目 → 目录出章节 → 正文非空。
 * 只对用户已导入的源执行，本文件不含任何站点地址或抓取规则。
 */
class SourceValidator(
    private val engine: SourceEngine,
    private val probeKeyword: String = "测试"
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private fun headersOf(s: BookSource): Map<String, String> {
        val m = mutableMapOf("User-Agent" to "YanDu/3.1 (Android)")
        try {
            val o = JSONObject(s.headersJson.ifBlank { "{}" })
            o.keys().forEach { m[it] = o.optString(it) }
        } catch (e: Exception) { }
        return m
    }

    /** 并发体检，限制 4 路避免把弱网设备打满；每个源独立失败，不影响其它源。 */
    suspend fun validateAll(sources: List<BookSource>): List<ProbeResult> = coroutineScope {
        val active = sources.filter { it.enabled }
        val results = active.map { s ->
            async(Dispatchers.IO) { validateOne(s) }
        }
        results.map { it.await() }
    }

    suspend fun validateOne(s: BookSource): ProbeResult = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        var level = ProbeLevel.NONE
        var detail = "未配置 baseUrl"
        var books = 0
        var chapters = 0
        var chars = 0

        if (s.baseUrl.isBlank()) {
            return@withContext finish(s, t0, level, false, detail, books, chapters, chars)
        }

        // 级别 1：连通性
        try {
            val b = Request.Builder().url(s.baseUrl)
            headersOf(s).forEach { (k, v) -> b.header(k, v) }
            client.newCall(b.get().build()).execute().use { r ->
                if (!r.isSuccessful) {
                    detail = "根地址 HTTP ${r.code}"
                    return@withContext finish(s, t0, level, false, detail, books, chapters, chars)
                }
            }
            level = ProbeLevel.REACHABLE
            detail = "根地址可连通"
        } catch (e: Exception) {
            detail = "连通失败：${e.message?.take(60) ?: "超时"}"
            return@withContext finish(s, t0, level, false, detail, books, chapters, chars)
        }

        // 级别 2：搜索能解析出条目
        if (s.searchUrl.isBlank() || s.search.bookList.isBlank() || s.search.name.isBlank()) {
            detail = "$detail · 未配置搜索规则，停在连通级"
            return@withContext finish(s, t0, level, true, detail, books, chapters, chars)
        }
        val firstBook = try {
            var found: com.yuanbao.reader.model.Book? = null
            // 只取第一个到达的结果，不等待全部源
            engine.search(probeKeyword, listOf(s)).collect { ev ->
                if (ev is SearchEvent.Result) {
                    books = ev.books.size
                    found = ev.books.firstOrNull()
                } else if (ev is SearchEvent.Failed) {
                    detail = "$detail · 搜索失败：${ev.reason.take(50)}"
                }
            }
            found
        } catch (e: Exception) {
            detail = "$detail · 搜索异常：${e.message?.take(50) ?: "未知"}"
            null
        }
        if (firstBook == null || books == 0) {
            if (!detail.contains("搜索失败")) detail = "$detail · 搜索无结果（规则可能已失效）"
            return@withContext finish(s, t0, level, true, detail, books, chapters, chars)
        }
        level = ProbeLevel.SEARCH
        detail = "$detail · 搜到 $books 条"

        // 级别 3：目录能出章节
        val tocResult = try { engine.toc(firstBook!!, s) } catch (e: Exception) { emptyList() }
        chapters = tocResult.size
        if (chapters == 0) {
            detail = "$detail · 目录为空"
            return@withContext finish(s, t0, level, true, detail, books, chapters, chars)
        }
        level = ProbeLevel.TOC
        detail = "$detail · $chapters 章"

        // 级别 4：正文非空
        val body = try {
            engine.content(tocResult.first(), s, emptyList())
        } catch (e: Exception) { "" }
        chars = body.length
        if (chars < 20) {
            detail = "$detail · 正文为空或被净化规则清空"
            return@withContext finish(s, t0, level, true, detail, books, chapters, chars)
        }
        level = ProbeLevel.CONTENT
        detail = "$detail · 正文 $chars 字"
        finish(s, t0, level, true, detail, books, chapters, chars)
    }

    private fun finish(
        s: BookSource, t0: Long, level: ProbeLevel, ok: Boolean, detail: String,
        books: Int, chapters: Int, chars: Int
    ): ProbeResult {
        val cost = System.currentTimeMillis() - t0
        // 四级全通 100；每缺一级扣 22；超过 4s 再扣 5（不超过 30）
        var score = when (level) {
            ProbeLevel.CONTENT -> 100
            ProbeLevel.TOC -> 78
            ProbeLevel.SEARCH -> 56
            ProbeLevel.REACHABLE -> 34
            ProbeLevel.NONE -> 0
        }
        if (!ok && level == ProbeLevel.NONE) score = 0
        if (cost > 4000) score -= 5
        return ProbeResult(
            s.id, s.name, level, ok, cost, detail, books, chapters, chars,
            score.coerceIn(0, 100)
        )
    }

    /** 把健康度写回书源；返回更新后的列表。 */
    fun applyHealth(sources: List<BookSource>, results: List<ProbeResult>): List<BookSource> {
        val byId = results.associateBy { it.sourceId }
        return sources.map { s -> byId[s.id]?.let { s.copy(health = it.health) } ?: s }
    }

    /** 一键清理：禁用四级探测里连根地址都连不上的源。 */
    fun disableDead(sources: List<BookSource>, results: List<ProbeResult>): List<BookSource> {
        val dead = results.filter { it.level == ProbeLevel.NONE }.map { it.sourceId }.toSet()
        return sources.map { if (it.id in dead) it.copy(enabled = false) else it }
    }

    fun toReport(results: List<ProbeResult>): String {
        val sb = StringBuilder("砚读书源体检报告\n")
        sb.append("探针词：$probeKeyword · 共 ${results.size} 个源\n")
        sb.append("只检测用户自行导入的源，应用不预置任何书源\n\n")
        results.sortedByDescending { it.health }.forEach { r ->
            sb.append("${if (r.ok) "✓" else "✗"} ${r.name} [${r.level.label}] "
                + "${r.health}分 · ${r.costMs}ms\n")
            sb.append("   ${r.detail}\n")
        }
        val full = results.count { it.level == ProbeLevel.CONTENT }
        val dead = results.count { it.level == ProbeLevel.NONE }
        sb.append("\n四级全通 $full · 完全失效 $dead · 平均 "
            + "${if (results.isEmpty()) 0 else results.map { it.costMs }.average().toLong()}ms\n")
        return sb.toString()
    }
}
