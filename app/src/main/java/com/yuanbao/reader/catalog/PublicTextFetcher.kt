package com.yuanbao.reader.catalog

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** 取回结果：字节 + 建议扩展名 + 来源说明。 */
data class FetchedText(val bytes: ByteArray, val ext: String, val via: String)

/**
 * 公版正文取回器（v4.7）：把「内置书目元数据」变成「APP 内可离线阅读的书」。
 *
 * 断点：v4.6 的 48 条 curated 索引只有官方检索页 URL，点卡片只能跳浏览器，
 * 用户质疑「那我做 APK 的意义在哪」——成立。本类负责在**用户点击后**取回正文：
 *   1) 索引自带官方直链（Gutendex 在线扩充条目）→ 直接下载；
 *   2) 世界经典 → Gutendex 按书名精确检索，只取 copyright=false 的官方 formats 直链；
 *   3) 中文古籍 → 中文维基文库 API 的纯文本 extract；
 *   4) 都取不到 → 返回 null，UI 明确提示并保留官方页面 / 本地导入入口。
 *
 * 边界：正文**不进安装包、不预置、不缓存到仓库**，只在你点击后取回并落本机 filesDir；
 * 25MB 上限、超时可控；古籍分卷站点可能只返回目录或首卷，如实告知不粉饰。
 */
object PublicTextFetcher {

    private const val MAX = 25 * 1024 * 1024
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun fetch(book: PublicDomainBook): FetchedText? = withContext(Dispatchers.IO) {
        if (book.isDownloadable) {
            val direct = get(book.downloadUrl)
            if (direct != null)
                return@withContext FetchedText(direct, extOf(book.downloadUrl), book.source)
        }

        val chinese = book.lang == "中文" ||
            book.query.any { it.code in 0x4E00..0x9FFF }
        val order = if (chinese) listOf("wiki", "gutenberg") else listOf("gutenberg", "wiki")

        for (step in order) {
            when (step) {
                "gutenberg" -> {
                    val u = gutendexLink(book.query) ?: continue
                    val b = get(u) ?: continue
                    return@withContext FetchedText(b, extOf(u), "Project Gutenberg 官方公版直链")
                }
                "wiki" -> {
                    val b = wikisourceText(book.query) ?: continue
                    return@withContext FetchedText(b, ".txt", "中文维基文库公开文本")
                }
            }
        }
        null
    }

    /** Gutendex 精确检索 → 第一个 copyright=false 结果的官方 EPUB / 纯文本直链。 */
    private fun gutendexLink(title: String): String? {
        val url = "https://gutendex.com/books?search=" +
            URLEncoder.encode(title, "UTF-8") + "&copyright=false"
        val body = getText(url) ?: return null
        val arr = try { JSONObject(body).optJSONArray("results") }
            catch (e: Throwable) { return null } ?: return null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val f = o.optJSONObject("formats") ?: continue
            for (k in listOf("application/epub+zip", "text/plain; charset=utf-8",
                "text/plain", "text/html")) {
                val v = f.optString(k)
                if (v.startsWith("http")) return v
            }
        }
        return null
    }

    /** 维基文库 API：explaintext=1 直接给纯文本，不解析页面 DOM。 */
    private fun wikisourceText(title: String): ByteArray? {
        val url = "https://zh.wikisource.org/w/api.php?action=query&prop=extracts" +
            "&explaintext=1&format=json&titles=" + URLEncoder.encode(title, "UTF-8")
        val body = getText(url) ?: return null
        val pages = try {
            JSONObject(body).optJSONObject("query")?.optJSONObject("pages")
        } catch (e: Throwable) { null } ?: return null
        val keys = pages.keys()
        while (keys.hasNext()) {
            val e = pages.optJSONObject(keys.next()) ?: continue
            val text = e.optString("extract")
            // 太短说明只拿到重定向/目录壳，别当成正文塞进阅读器
            if (text.length >= 80) return text.toByteArray(Charsets.UTF_8)
        }
        return null
    }

    private fun get(url: String): ByteArray? = try {
        client.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) null
            else r.body?.bytes()?.takeIf { it.isNotEmpty() && it.size <= MAX }
        }
    } catch (e: Throwable) { null }

    private fun getText(url: String): String? =
        get(url)?.let { String(it, Charsets.UTF_8) }

    private fun extOf(u: String): String = when {
        u.contains(".epub", true) -> ".epub"
        u.contains(".mobi", true) -> ".mobi"
        else -> ".txt"
    }
}
