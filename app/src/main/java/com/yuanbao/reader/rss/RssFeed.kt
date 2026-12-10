package com.yuanbao.reader.rss

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class FeedItem(val title: String, val link: String, val date: String, val summary: String)
data class Feed(val title: String, val items: List<FeedItem>)

/** 番外 / 更新订阅：RSS 2.0 与 Atom 双格式，URL 由用户自行填写。 */
object RssFeed {
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun fetch(url: String): Feed = withContext(Dispatchers.IO) {
        if (url.isBlank()) return@withContext Feed("", emptyList())
        val xml = try {
            val req = Request.Builder().url(url)
                .header("User-Agent", "YanDu/1.2 (RSS reader)").build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) "" else r.body?.string() ?: ""
            }
        } catch (e: Exception) { "" }
        if (xml.isBlank()) return@withContext Feed("", emptyList())
        parse(xml)
    }

    fun parse(xml: String): Feed {
        val title = Regex("<title[^>]*>([\\s\\S]*?)</title>").find(xml)
            ?.let { clean(it.groupValues[1]) } ?: ""
        val blocks = mutableListOf<String>()
        Regex("<item\\b[^>]*>([\\s\\S]*?)</item>", RegexOption.IGNORE_CASE).findAll(xml)
            .forEach { blocks.add(it.groupValues[1]) }
        if (blocks.isEmpty()) {
            Regex("<entry\\b[^>]*>([\\s\\S]*?)</entry>", RegexOption.IGNORE_CASE).findAll(xml)
                .forEach { blocks.add(it.groupValues[1]) }
        }
        val items = blocks.mapNotNull { b ->
            val t = Regex("<title[^>]*>([\\s\\S]*?)</title>", RegexOption.IGNORE_CASE)
                .find(b)?.let { clean(it.groupValues[1]) } ?: return@mapNotNull null
            val link = Regex("<link[^>]*href=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
                .find(b)?.let { it.groupValues[1] }
                ?: Regex("<link[^>]*>([\\s\\S]*?)</link>", RegexOption.IGNORE_CASE)
                    .find(b)?.let { clean(it.groupValues[1]) } ?: ""
            val date = Regex("<(pubDate|updated|published|dc:date)[^>]*>([\\s\\S]*?)</", RegexOption.IGNORE_CASE)
                .find(b)?.let { clean(it.groupValues[2]) } ?: ""
            val summary = Regex("<(description|summary|content)[^>]*>([\\s\\S]*?)</", RegexOption.IGNORE_CASE)
                .find(b)?.let { clean(it.groupValues[2]).take(180) } ?: ""
            FeedItem(t, link, date, summary)
        }
        return Feed(title, items)
    }

    private fun clean(s: String): String = s
        .replace(Regex("<!\\[CDATA\\[|]]>"), "")
        .replace(Regex("<[^>]+>"), "")
        .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
        .replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
        .replace(Regex("\\s+"), " ").trim()
}
