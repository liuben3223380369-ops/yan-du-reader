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
/**
 * 全球公共领域 / 开放获取目录条目（v4.7 单一数据源）。
 *
 * kind = "opds"：App 内可直接浏览目录 → 搜索 → 下载公版 EPUB/TXT/PDF 入库。
 * kind = "web" ：机构只提供网页 / REST API，没有公开 OPDS，只能在系统浏览器打开；
 *                绝不硬说成「可 App 内阅读」。
 *
 * 全部默认关闭、装完不自动联网；每条带自检与 caveat（服务方已知的坑），
 * 地址可能漂移，使用者可在自己的网络下验证或覆盖。
 */
data class PublicCatalog(
    val id: String,
    val name: String,
    val url: String,
    val language: String,
    val rights: String,
    val note: String,
    val region: String = "国际 / 聚合",
    val kind: String = "opds",
    val caveat: String = "",
    /** 少数目录对非浏览器 UA 回 403（Gallica），按需下发浏览器 UA。 */
    val userAgent: String = ""
)

object PublicCatalogs {
    /**
     * 地址来自多个公开 OPDS 目录清单的交叉印证。
     * 全部为公共领域 / 开放获取文献，不含任何商业小说站。
     */
    /**
     * 2026-12 联网核对（Gutenberg 官方 Offline Catalogs 页、JustRead 2026 免费 OPDS
     * 清单、HandyReader 15 源实测、Aurora Reader 清单、DOAB 官方 metadata 页、
     * HathiTrust / Europeana / DPLA / Trove 官方说明、上海大学图书馆 48 馆清单）。
     *
     * 明确不收录：Flibusta、lib.rus.ec、The Anarchist Library（版权状态不清）；
     * 不连接任何商业书城分区。核不到可靠免登录 OPDS 的语种（德/意/荷/捷/韩/
     * 乌克兰/土耳其等）不编造地址，用 Gutenberg 语种筛选作为诚实兜底。
     */
    val defaults = listOf(
        // —— 国际 / 聚合：多语种 ——
        PublicCatalog("gutenberg", "Project Gutenberg",
            "https://www.gutenberg.org/ebooks/search.opds/", "多语种",
            "公共领域（美国版权已过期）", "7 万余部公版经典 · 官方 OPDS 检索目录",
            caveat = "官方已说明：JSON OPDS 2.0 测试中，预计 2027 年停用 XML 版 OPDS"),
        PublicCatalog("gutenberg-m", "Gutenberg 移动目录",
            "https://m.gutenberg.org/ebooks.opds", "多语种", "公共领域",
            "官方移动版 OPDS，桌面地址不可达时可换用"),
        PublicCatalog("standardebooks", "Standard Ebooks",
            "https://standardebooks.org/opds/all", "英语", "公共领域 · 精校排版",
            "志愿者精校的公版经典，DRM-free EPUB",
            caveat = "2026 部分清单称其新书 feed 仅对赞助者开放，请先自检"),
        PublicCatalog("feedbooks", "Feedbooks 公版区",
            "https://catalog.feedbooks.com/publicdomain/browse.atom", "多语种",
            "公共领域分区", "只指向 publicdomain 分区，不连接其商业书城"),
        PublicCatalog("archive", "Internet Archive BookServer",
            "https://bookserver.archive.org/", "多语种", "开放获取 / 历史文献",
            "历史扫描与开放获取文献目录"),
        PublicCatalog("openlibrary", "Open Library OPDS",
            "https://openlibrary.org/opds/", "多语种", "开放书目",
            "Internet Archive 书目，OPDS 2.0 JSON/Atom 混合"),
        PublicCatalog("unglueit", "Unglue.it",
            "https://www.unglue.it/api/opds/", "英语", "公共领域 / 开放授权",
            "公版与开放授权图书目录"),
        PublicCatalog("manybooks", "ManyBooks",
            "https://manybooks.net/opds", "英语", "公共领域为主",
            "聚合型公版目录，条目权利状态请逐本确认"),

        // —— 国际 / 聚合：发现服务与国家级数字馆藏（无公开 OPDS，只给官方入口）——
        PublicCatalog("doab", "DOAB 开放获取图书目录",
            "https://www.doabooks.org/", "126 种语言", "开放获取 · 同行评审",
            "10.8 万余种 OA 学术专著 · 870 家出版机构 · 免登录",
            kind = "web",
            caveat = "只做发现服务，本身不托管全文；元数据 CC0，另有 REST API / OAI-PMH"),
        PublicCatalog("oapen", "OAPEN 开放学术图书馆",
            "https://www.oapen.org/", "多语种", "开放获取",
            "人文社科 OA 学术专著，全文可自由阅读打印", kind = "web"),
        PublicCatalog("europeana", "Europeana 欧洲数字图书馆",
            "https://www.europeana.eu/", "多语种", "开放获取 / 混合",
            "聚合欧洲 2000+ 机构、5000 万文化对象", kind = "web",
            caveat = "元数据 CC0，但媒体权利因贡献机构而异，需逐项确认"),
        PublicCatalog("dpla", "DPLA 美国数字公共图书馆",
            "https://dp.la/", "英语", "开放获取 / 混合",
            "聚合 4000+ 机构、4500 万项；REST API 免费", kind = "web",
            caveat = "聚合目录，单件权利状态由贡献机构决定，不是全部可自由下载"),
        PublicCatalog("hathitrust", "HathiTrust 数字图书馆",
            "https://www.hathitrust.org/", "多语种", "公共领域 + 权利分层",
            "200+ 研究图书馆联盟，1710 万+ 数字化卷册", kind = "web",
            caveat = "书目 API 开放，但全文 Data API 需机构 OAuth；权利分层会拒绝全文，不能宣称免费读全书"),
        PublicCatalog("wdl", "世界数字图书馆（美国国会图书馆）",
            "https://www.loc.gov/collections/world-digital-library/", "7 种语言",
            "公共领域 / 开放文化素材", "UNESCO 与 32 机构合作，图书 / 地图 / 手抄本", kind = "web"),
        PublicCatalog("loc", "美国国会图书馆",
            "https://www.loc.gov/", "英语", "公共领域 / 混合",
            "国家级数字馆藏与公版影像", region = "北美", kind = "web"),
        PublicCatalog("nypl", "纽约公共图书馆数字馆藏",
            "https://digitalcollections.nypl.org/", "英语", "公共领域 / 混合",
            "公版图像、地图与手稿", region = "北美", kind = "web"),
        PublicCatalog("wikisource", "多语种维基文库",
            "https://wikisource.org/", "多语种", "公共领域 / 自由许可",
            "各语种公版文本，逐篇标注许可", kind = "web"),

        // —— 欧洲：国家图书馆与语种公版 OPDS ——
        PublicCatalog("gallica", "法国国家图书馆 Gallica",
            "https://gallica.bnf.fr/opds", "法语", "公共领域 / 开放获取",
            "逾四百万份免费电子文献，含敦煌遗书与明清刻本", region = "欧洲",
            caveat = "已知坑：对普通 HTTP 客户端回 403、对浏览器 UA 回 200；本应用按目录下发浏览器 UA",
            userAgent = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36"),
        PublicCatalog("ebooksgratuits", "Ebooks libres et gratuits",
            "https://www.ebooksgratuits.com/opds/", "法语", "公共领域",
            "法语公版电子书目录", region = "欧洲"),
        PublicCatalog("openedition", "OpenEdition",
            "https://opds.openedition.org/", "法语 / 多语", "开放获取",
            "人文社科 OA 图书与期刊", region = "欧洲"),
        PublicCatalog("wolnelektury", "Wolne Lektury",
            "https://wolnelektury.pl/opds/", "波兰语", "公共领域",
            "波兰公版文学目录", region = "欧洲"),
        PublicCatalog("textosinfo", "textos.info",
            "https://textos.info/opds", "西班牙语", "公共领域",
            "西语公版经典", region = "欧洲"),
        PublicCatalog("imwerden", "ImWerden",
            "https://imwerden.de/opds/", "俄语", "公共领域",
            "俄语公版文学", region = "欧洲"),
        PublicCatalog("chitanka", "Читанка",
            "https://chitanka.info/catalog.opds", "保加利亚语", "公共领域",
            "保加利亚公版文库", region = "欧洲"),
        PublicCatalog("knihi", "Knihi.com",
            "https://knihi.com/opds.xml", "白俄罗斯语", "公共领域",
            "白俄罗斯语公版文库", region = "欧洲"),
        PublicCatalog("bokselskap", "bokselskap.no",
            "https://www.bokselskap.no/wp-content/themes/bokselskap/tekster/opds/root.xml",
            "挪威语", "公共领域", "挪威公版文学", region = "欧洲"),
        PublicCatalog("bl", "大英图书馆",
            "https://www.bl.uk/", "英语", "公共领域 / 混合",
            "国家级数字馆藏，部分公版珍本可在线浏览", region = "欧洲", kind = "web"),
        PublicCatalog("bodleian", "牛津博德利图书馆中文珍藏",
            "https://digital.bodleian.ox.ac.uk/collections/chinese", "中文", "公版古籍",
            "中文古籍、地图与稿本高清大图", region = "欧洲", kind = "web"),
        PublicCatalog("bsb", "巴伐利亚州立图书馆东亚馆藏",
            "https://ostasien.digitale-sammlungen.de/", "中 / 日 / 韩", "公版古籍",
            "宋元珍本与原版书数字化", region = "欧洲", kind = "web"),
        PublicCatalog("rsl", "俄罗斯国家图书馆",
            "https://search.rsl.ru/", "俄语", "公共领域 / 混合",
            "中文典籍与俄文数字化馆藏", region = "欧洲", kind = "web"),
        PublicCatalog("idp", "国际敦煌项目 IDP",
            "https://idp.bl.uk/", "多语种", "开放获取",
            "大英图书馆发起的丝路文献联合数字化", region = "欧洲", kind = "web"),

        // —— 亚洲 / 中文 ——
        PublicCatalog("wenyuange", "文渊阁",
            "https://wenyuange.org/opds/", "中文", "公版古籍",
            "中文古籍 OPDS 目录（第三方实测标注「按需选用」）", region = "亚洲 / 中文",
            caveat = "非官方机构运营，稳定性与条目权利状态请自行核对"),
        PublicCatalog("aozora", "青空文庫（Aozora Bunko Revised）",
            "http://aozora.textlive.net/catalog.opds", "日语", "公共领域",
            "日本公版文学 OPDS 目录", region = "亚洲 / 中文",
            caveat = "已知坑：只支持 HTTP，HTTPS 会拒绝连接；本应用为兼容用户自导入 http 书源保留明文开关"),
        PublicCatalog("zhwikisource", "中文维基文库",
            "https://zh.wikisource.org/", "中文", "公共领域 / 自由许可",
            "中文公版古籍与近代文本", region = "亚洲 / 中文", kind = "web"),
        PublicCatalog("ctext", "中国哲学书电子化计划",
            "https://ctext.org/zhs", "中文", "公版古籍",
            "先秦两汉典籍全文与影印", region = "亚洲 / 中文", kind = "web"),
        PublicCatalog("shuge", "书格",
            "https://www.shuge.org/", "中文", "公版古籍",
            "公版高清古籍善本与书画，无水印不加密", region = "亚洲 / 中文", kind = "web"),
        PublicCatalog("nlc", "中国国家图书馆（国家数字图书馆）",
            "https://www.nlc.cn/", "中文", "公共领域 / 混合",
            "国家级数字馆藏与古籍资源", region = "亚洲 / 中文", kind = "web",
            caveat = "馆藏含受版权保护文献，在线阅览与下载以站点授权为准"),
        PublicCatalog("ndl", "日本国立国会图书馆",
            "https://ndlsearch.ndl.go.jp/", "日语", "公共领域 / 混合",
            "国家级数字馆藏检索", region = "亚洲 / 中文", kind = "web"),
        PublicCatalog("ubc", "不列颠哥伦比亚大学中文善本",
            "https://open.library.ubc.ca/collections/chineserare", "中文", "公版古籍",
            "数百套中文善本整本 PDF 免注册下载", region = "北美", kind = "web"),

        // —— 大洋洲 ——
        PublicCatalog("trove", "澳大利亚国家图书馆 Trove",
            "https://trove.nla.gov.au/", "英语", "公共领域 / 开放获取",
            "数字化的澳洲历史图书、报刊与期刊", region = "大洋洲", kind = "web",
            caveat = "高级搜索需把 Access 限为 Free Access；商业版权书仍需本地图书馆借书证")
    )

    private const val KEY = "opds.json"

    /** 用户手动启用过的目录 id。默认空 —— 装完不自动联网、不自动拉内容。 */
    fun enabled(store: Store): Set<String> {
        val a = store.raw(KEY).optJSONArray("enabled") ?: return emptySet()
        return (0 until a.length()).mapNotNull { a.optString(it) }.toSet()
    }

    fun setEnabled(store: Store, id: String, on: Boolean) {
        // v4.8：必须基于原 JSON 改写，否则会把 url_* / customs 一起抹掉
        val o = store.raw(KEY)
        val cur = enabled(store).toMutableSet()
        if (on) cur.add(id) else cur.remove(id)
        val a = JSONArray()
        cur.sorted().forEach { a.put(it) }
        o.put("enabled", a)
        store.saveRaw(KEY, o)
    }

    /** 用户可覆盖的地址（服务换域名时不必等发版）。 */
    fun urlOf(store: Store, c: PublicCatalog): String =
        store.raw(KEY).optString("url_${c.id}").ifBlank { c.url }

    fun saveUrl(store: Store, id: String, url: String) {
        val o = store.raw(KEY)
        o.put("url_$id", url.trim())
        store.saveRaw(KEY, o)
    }

    // ---- 自定义目录：全世界的图书馆不止内置这 40 家 ----

    /** 使用者自己添加的任意 OPDS / 图书馆目录，与内置目录同等待遇。 */
    fun customs(store: Store): List<PublicCatalog> {
        val a = store.raw(KEY).optJSONArray("customs") ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id"); val url = o.optString("url")
            if (id.isBlank() || url.isBlank()) return@mapNotNull null
            PublicCatalog(
                id = id, name = o.optString("name").ifBlank { id }, url = url,
                language = o.optString("language").ifBlank { "自定义" },
                rights = o.optString("rights").ifBlank { "以来源机构标注为准" },
                note = o.optString("note").ifBlank { "使用者自行添加的目录" },
                region = "我添加的目录",
                kind = o.optString("kind").ifBlank { "opds" },
                caveat = o.optString("caveat"),
                userAgent = o.optString("userAgent")
            )
        }
    }

    fun addCustom(store: Store, name: String, url: String, kind: String = "opds") {
        val o = store.raw(KEY)
        val a = o.optJSONArray("customs") ?: JSONArray()
        val id = "custom-" + System.currentTimeMillis().toString(36)
        a.put(JSONObject()
            .put("id", id).put("name", name.trim().ifBlank { "我的图书馆" })
            .put("url", url.trim()).put("kind", kind)
            .put("language", "自定义").put("rights", "以来源机构标注为准")
            .put("note", "使用者自行添加的目录"))
        o.put("customs", a)
        store.saveRaw(KEY, o)
    }

    fun removeCustom(store: Store, id: String) {
        val o = store.raw(KEY)
        val a = o.optJSONArray("customs") ?: return
        val out = JSONArray()
        for (i in 0 until a.length()) {
            val e = a.optJSONObject(i) ?: continue
            if (e.optString("id") != id) out.put(e)
        }
        o.put("customs", out)
        val enabledIds = enabled(store).toMutableSet().apply { remove(id) }
        val ea = JSONArray(); enabledIds.sorted().forEach { ea.put(it) }
        o.put("enabled", ea)
        store.saveRaw(KEY, o)
    }

    /** 内置 + 自定义，统一出口。 */
    fun all(store: Store): List<PublicCatalog> = defaults + customs(store)

    /** 按大洲 / 区域分组（含自定义），供分类页与书库 sheet 渲染。 */
    fun byRegion(store: Store): List<Pair<String, List<PublicCatalog>>> =
        all(store).groupBy { it.region }.toSortedMap().map { it.key to it.value }

    fun find(store: Store, id: String): PublicCatalog? = all(store).firstOrNull { it.id == id }

    val opdsCount: Int get() = defaults.count { it.kind == "opds" }
    val webCount: Int get() = defaults.count { it.kind == "web" }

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
    suspend fun fetch(
        url: String, base: String = url, userAgent: String = ""
    ): OpdsFeed = withContext(Dispatchers.IO) {
        val body = try {
            val b = Request.Builder().url(url)
                .header("User-Agent", userAgent.ifBlank { "YanDu/4.7 (Android; OPDS)" })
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
    suspend fun check(url: String, userAgent: String = ""): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        try {
            val b = Request.Builder().url(url)
                .header("User-Agent", userAgent.ifBlank { "YanDu/4.7 (Android; OPDS probe)" })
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
                .header("User-Agent", "YanDu/4.7 (Android; OPDS)")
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
        // 已知坑：部分 OPDS feed（如佛经目录）把 & 写成 &amp;，客户端若不还原，
        // 服务器会返回 HTTP 200 但 0 字节文件。XML DOM 路径已自动还原，
        // OPDS 2.0 JSON 路径与手写 href 仍可能带实体，这里统一兜底。
        val clean = href.replace("&amp;", "&")
            .replace("&#38;", "&").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&apos;", "'")
        if (clean.startsWith("http://") || clean.startsWith("https://")) return clean
        return try {
            java.net.URI(base).resolve(clean).toString()
        } catch (e: Exception) { clean }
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

