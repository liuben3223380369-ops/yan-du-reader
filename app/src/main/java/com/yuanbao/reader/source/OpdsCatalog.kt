package com.yuanbao.reader.source

import com.yuanbao.reader.core.safe
import com.yuanbao.reader.store.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 公共领域 OPDS 目录客户端。
 *
 * 与「抓取第三方小说站的规则」是两回事：OPDS 是开放目录协议，这里只列
 * 官方运营、明确标注公版/开放获取的目录服务，且**默认全部不启用**。
 * 应用依然不预置任何书籍正文、不预置任何抓取规则。
 *
 * 目录地址可能随服务方调整而漂移，因此每个条目都带「自检」按钮，
 * 在用户自己的网络下验证，而不是在打包时宣称永久可用。
 */
data class PublicCatalog(
    val id: String,
    val name: String,
    val url: String,
    val language: String,
    val rights: String,
    val note: String
)

object PublicCatalogs {
    /**
     * 地址来自多个公开 OPDS 目录清单的交叉印证。
     * 全部为公共领域 / 开放获取文献，不含任何商业小说站。
     */
    val defaults = listOf(
        PublicCatalog(
            "gutenberg", "Project Gutenberg",
            "https://www.gutenberg.org/ebooks/search.opds/",
            "多语种", "公共领域（美国版权已过期）",
            "7 万余部公版经典，官方 OPDS 检索目录"
        ),
        PublicCatalog(
            "standardebooks", "Standard Ebooks",
            "https://standardebooks.org/opds/all",
            "英语", "公共领域 · 精校排版",
            "志愿者精校的公版经典，DRM-free EPUB"
        ),
        PublicCatalog(
            "feedbooks", "Feedbooks 公版区",
            "https://catalog.feedbooks.com/publicdomain/browse.atom",
            "多语种", "公共领域分区",
            "仅指向 publicdomain 分区，不连接其商业书城"
        ),
        PublicCatalog(
            "archive", "Internet Archive BookServer",
            "https://bookserver.archive.org/",
            "多语种", "开放获取 / 历史文献",
            "历史扫描与开放获取文献目录"
        ),
        PublicCatalog(
            "openlibrary", "Open Library OPDS",
            "https://openlibrary.org/opds/",
            "多语种", "开放书目",
            "Internet Archive 的书目目录，OPDS 2.0 JSON/Atom 混合"
        )
    )

    private const val KEY = "opds.json"

    /** 用户手动启用过的目录 id。默认空 —— 装完不自动联网、不自动拉内容。 */
    fun enabled(store: Store): Set<String> {
        val a = store.raw(KEY).optJSONArray("enabled") ?: return emptySet()
        return (0 until a.length()).mapNotNull { a.optString(it) }.toSet()
    }

    fun setEnabled(store: Store, id: String, on: Boolean) {
        val cur = enabled(store).toMutableSet()
        if (on) cur.add(id) else cur.remove(id)
        val a = JSONArray()
        cur.sorted().forEach { a.put(it) }
        store.saveRaw(KEY, JSONObject().put("enabled", a))
    }

    /** 用户可覆盖的地址（服务换域名时不必等发版）。 */
    fun urlOf(store: Store, c: PublicCatalog): String =
        store.raw(KEY).optString("url_${c.id}").ifBlank { c.url }

    fun saveUrl(store: Store, id: String, url: String) {
        val o = store.raw(KEY)
        o.put("url_$id", url.trim())
        store.saveRaw(KEY, o)
    }
}

data class OpdsEntry(
    val title: String,
    val author: String = "",
    val summary: String = "",
    val coverUrl: String = "",
    /** 可直接下载的 EPUB / 文本链接（rel=acquisition 或 open-access）。 */
    val acquisitionUrl: String = "",
    /** 子目录 / 导航链接（rel=subsection 或 navigation）。 */
    val navUrl: String = ""
)

data class OpdsFeed(
    val title: String = "",
    val entries: List<OpdsEntry> = emptyList(),
    val nextUrl: String = "",
    val searchTemplate: String = "",
    /** 失败/空结果原因，界面直接展示，不静默留白。 */
    val detail: String = ""
)

/** Atom/OPDS 1.x 解析；带 XXE 防护，不执行任何外部实体。 */
class OpdsCatalog(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {
    suspend fun fetch(url: String, base: String = url): OpdsFeed = withContext(Dispatchers.IO) {
        val body = try {
            val b = Request.Builder().url(url)
                .header("User-Agent", "YanDu/3.1 (Android; OPDS)")
                .header("Accept", "application/atom+xml, application/xml, text/xml, */*")
            client.newCall(b.get().build()).execute().use { r ->
                if (!r.isSuccessful) return@withContext OpdsFeed(detail = "HTTP ${r.code}")
                r.body?.string() ?: ""
            }
        } catch (e: Exception) {
            return@withContext OpdsFeed(detail = e.message?.take(80) ?: "连接失败")
        }
        if (body.isBlank()) return@withContext OpdsFeed(detail = "空响应")
        if (!body.trimStart().startsWith("<")) {
            // OPDS 2.0 JSON feed：只做最小兼容，取 publications / links
            return@withContext parseJsonFeed(body, base)
        }
        parseAtom(body, base)
    }

    /** 只验证可达性与内容类型，不下载任何书。 */
    suspend fun check(url: String): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        try {
            val b = Request.Builder().url(url)
                .header("User-Agent", "YanDu/3.1 (Android; OPDS probe)")
            client.newCall(b.get().build()).execute().use { r ->
                val type = r.header("Content-Type") ?: "未知类型"
                if (r.isSuccessful) true to "HTTP ${r.code} · $type"
                else false to "HTTP ${r.code}"
            }
        } catch (e: Exception) {
            false to (e.message?.take(70) ?: "连接失败")
        }
    }

    suspend fun search(template: String, term: String): String = try {
        template.replace("{searchTerms}",
            URLEncoder.encode(term, "UTF-8"))
    } catch (e: Exception) { template }

    /**
     * 下载单本公版书。只接受可识别的书籍容器（ZIP/EPUB、PDF、纯文本），
     * 避免把 HTML 落地页当成小说存进书架产生乱码。
     */
    suspend fun download(url: String): Pair<ByteArray?, String> = withContext(Dispatchers.IO) {
        try {
            val b = Request.Builder().url(url)
                .header("User-Agent", "YanDu/3.1 (Android; OPDS)")
            client.newCall(b.get().build()).execute().use { r ->
                if (!r.isSuccessful) return@withContext null to "HTTP ${r.code}"
                val bytes = r.body?.bytes() ?: return@withContext null to "响应体为空"
                if (bytes.size < 128) return@withContext null to "文件过小（${bytes.size} 字节）"
                val head = String(bytes.copyOfRange(0, minOf(8, bytes.size)),
                    Charsets.ISO_8859_1)
                val isZip = bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()
                val isPdf = head.startsWith("%PDF")
                val isText = head.none { it.code in 1..8 || it.code in 14..31 }
                    && !head.contains("<html", true)
                if (!isZip && !isPdf && !isText)
                    return@withContext null to "链接不是可直接下载的书籍文件（可能是落地页）"
                bytes to "已下载 ${bytes.size / 1024} KB"
            }
        } catch (e: Exception) {
            null to (e.message?.take(70) ?: "下载失败")
        }
    }

    private fun resolve(href: String, base: String): String {
        if (href.startsWith("http://") || href.startsWith("https://")) return href
        return try {
            java.net.URI(base).resolve(href).toString()
        } catch (e: Exception) { href }
    }

    private fun parseAtom(xml: String, base: String): OpdsFeed {
        val doc = safe("OpdsXml", null) {
            val f = DocumentBuilderFactory.newInstance()
            f.isNamespaceAware = false
            try { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) } catch (e: Exception) { }
            try { f.setFeature("http://xml.org/sax/features/external-general-entities", false) } catch (e: Exception) { }
            try { f.setFeature("http://xml.org/sax/features/external-parameter-entities", false) } catch (e: Exception) { }
            f.isExpandEntityReferences = false
            f.newDocumentBuilder().parse(InputSource(StringReader(xml)))
        } ?: return OpdsFeed(detail = "XML 解析失败（可能是 HTML 错误页）")

        val title = textOf(doc.getElementsByTagName("title").item(0))
        val entries = ArrayList<OpdsEntry>()
        val es = doc.getElementsByTagName("entry")
        for (i in 0 until minOf(es.length, 200)) {
            val e = es.item(i) as? Element ?: continue
            val links = e.getElementsByTagName("link")
            var acq = ""; var nav = ""; var cover = ""
            for (j in 0 until links.length) {
                val l = links.item(j) as? Element ?: continue
                val href = l.getAttribute("href").ifBlank { l.getAttribute("url") }
                if (href.isBlank()) continue
                val rel = l.getAttribute("rel").lowercase()
                val type = l.getAttribute("type").lowercase()
                val u = resolve(href, base)
                when {
                    rel.contains("acquisition") || rel.contains("open-access") ||
                        type.contains("epub") || type.contains("application/pdf") -> {
                        if (acq.isBlank()) acq = u
                    }
                    rel.contains("image") || rel.contains("cover") ||
                        type.startsWith("image/") -> {
                        if (cover.isBlank()) cover = u
                    }
                    rel.contains("subsection") || rel.contains("navigation") ||
                        rel == "self" && nav.isBlank() -> {
                        if (nav.isBlank()) nav = u
                    }
                }
            }
            val authors = e.getElementsByTagName("author")
            var author = ""
            if (authors.length > 0) {
                val a = authors.item(0) as? Element
                author = textOf(a?.getElementsByTagName("name")?.item(0))
            }
            entries.add(
                OpdsEntry(
                    title = textOf(e.getElementsByTagName("title").item(0)),
                    author = author.ifBlank { "佚名" },
                    summary = textOf(e.getElementsByTagName("summary").item(0))
                        .ifBlank { textOf(e.getElementsByTagName("content").item(0)) },
                    coverUrl = cover, acquisitionUrl = acq, navUrl = nav
                )
            )
        }
        var next = ""; var search = ""
        val ls = doc.getElementsByTagName("link")
        for (j in 0 until ls.length) {
            val l = ls.item(j) as? Element ?: continue
            val rel = l.getAttribute("rel").lowercase()
            val href = l.getAttribute("href").ifBlank { l.getAttribute("url") }
            if (href.isBlank()) continue
            when {
                rel == "next" -> next = resolve(href, base)
                rel.contains("search") -> search = resolve(href, base)
            }
        }
        return OpdsFeed(title, entries, next, search)
    }

    private fun parseJsonFeed(body: String, base: String): OpdsFeed = try {
        val o = JSONObject(body)
        val arr = o.optJSONArray("publications") ?: o.optJSONArray("entries")
        ?: JSONArray()
        val entries = (0 until minOf(arr.length(), 200)).mapNotNull { i ->
            val p = arr.optJSONObject(i) ?: return@mapNotNull null
            val links = p.optJSONArray("links") ?: JSONArray()
            var acq = ""; var nav = ""; var cover = ""
            for (j in 0 until links.length()) {
                val l = links.optJSONObject(j) ?: continue
                val href = l.optString("href").ifBlank { l.optString("url") }
                val rel = l.optString("rel").lowercase()
                val type = l.optString("type").lowercase()
                if (rel.contains("acquisition") || type.contains("epub")) {
                    if (acq.isBlank()) acq = resolve(href, base)
                } else if (rel.contains("cover") || type.startsWith("image/")) {
                    if (cover.isBlank()) cover = resolve(href, base)
                } else if (rel.contains("navigation") || rel.contains("subsection")) {
                    if (nav.isBlank()) nav = resolve(href, base)
                }
            }
            val md = p.optJSONObject("metadata")
            OpdsEntry(
                title = (md ?: p).optString("title"),
                author = (md ?: p).optString("author").ifBlank { "佚名" },
                summary = (md ?: p).optString("description"),
                coverUrl = cover, acquisitionUrl = acq, navUrl = nav
            )
        }
        OpdsFeed(o.optString("title"), entries)
    } catch (e: Exception) {
        OpdsFeed(detail = "OPDS 2.0 解析失败：${e.message?.take(60) ?: "格式不支持"}")
    }

    private fun textOf(n: org.w3c.dom.Node?): String = try {
        n?.textContent?.trim()?.replace(Regex("\\s+"), " ") ?: ""
    } catch (e: Exception) { "" }
}

