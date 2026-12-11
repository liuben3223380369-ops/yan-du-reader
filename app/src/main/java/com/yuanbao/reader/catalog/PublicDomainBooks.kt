package com.yuanbao.reader.catalog

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * 内置公版书目索引（v4.6）。
 *
 * 边界（与 APP 红色声明一致）：
 * · 只含**书目元数据**：书名 / 作者 / 语种 / 时代 / 体裁 / 来源机构 / 公版依据 / 官方检索链接；
 *   不含任何小说正文、书源抓取规则、订阅地址、账号或 Cookie。
 * · 全部指向公共领域或机构声明开放获取的资源；「公版依据」按来源机构口径标注，
 *   不同法域规则不同，使用者需自行确认其所在地法律与具体版本权利状态。
 * · 编译期常量，不建 assets 目录、不自动联网；在线扩充只在用户点击后发生。
 *
 * 数据来源（2026-12 联网核对）：Project Gutenberg 官方 OPDS / Gutendex JSON API、
 * Standard Ebooks OPDS、Open Library OPDS 2.0、Internet Archive BookServer、
 * Feedbooks 公版区、中文维基文库、中国哲学书电子化计划、书格、法国国家图书馆 Gallica、
 * 国际敦煌项目 IDP、牛津博德利图书馆中文珍藏、巴伐利亚州立图书馆等公开目录清单。
 */
data class PublicDomainBook(
    val id: String,
    val title: String,
    val author: String,
    val lang: String,
    val era: String,
    val genre: String,
    val source: String,
    val rights: String,
    val query: String,
    val searchUrl: String,
    val downloadUrl: String = "",
    val note: String = ""
) {
    val isDownloadable: Boolean get() = downloadUrl.startsWith("http")
}

object PublicDomainBooks {

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun gutenberg(q: String) = "https://www.gutenberg.org/ebooks/search/?query=" + enc(q)
    private fun wikisource(q: String) = "https://zh.wikisource.org/w/index.php?search=" + enc(q)
    private fun ctext(q: String) = "https://ctext.org/searchbooks.pl?searchu=" + enc(q)

    /** 中文古籍与近代公版（维基文库 / ctext / Gutenberg 中文目录均可检索）。 */
    private val chinese = listOf(
        PublicDomainBook("zh-01", "史记", "司马迁", "中文", "先秦两汉", "史书", "中文维基文库 / 中国哲学书电子化计划", "古籍无现代版权", "史记", wikisource("史记"), note = "纪传体通史，中华书局点校本另有权属，请读公版白文"),
        PublicDomainBook("zh-02", "汉书", "班固", "中文", "先秦两汉", "史书", "中文维基文库", "古籍无现代版权", "汉书", wikisource("汉书")),
        PublicDomainBook("zh-03", "论语", "孔丘及弟子", "中文", "先秦", "哲学", "中国哲学书电子化计划 / 维基文库", "古籍无现代版权", "论语", ctext("论语")),
        PublicDomainBook("zh-04", "孟子", "孟轲", "中文", "先秦", "哲学", "中国哲学书电子化计划", "古籍无现代版权", "孟子", ctext("孟子")),
        PublicDomainBook("zh-05", "道德经", "老子", "中文", "先秦", "哲学", "中国哲学书电子化计划", "古籍无现代版权", "道德经", ctext("道德经")),
        PublicDomainBook("zh-06", "庄子", "庄周", "中文", "先秦", "哲学", "中国哲学书电子化计划", "古籍无现代版权", "庄子", ctext("庄子")),
        PublicDomainBook("zh-07", "孙子兵法", "孙武", "中文", "先秦", "学术", "Project Gutenberg 中文目录 / ctext", "古籍无现代版权", "孙子兵法", gutenberg("孙子兵法")),
        PublicDomainBook("zh-08", "诗经", "佚名", "中文", "先秦", "诗歌", "中文维基文库", "古籍无现代版权", "诗经", wikisource("诗经")),
        PublicDomainBook("zh-09", "楚辞", "屈原等", "中文", "先秦两汉", "诗歌", "中文维基文库", "古籍无现代版权", "楚辞", wikisource("楚辞")),
        PublicDomainBook("zh-10", "唐诗三百首", "蘅塘退士编", "中文", "唐", "诗歌", "中文维基文库", "古籍无现代版权", "唐诗三百首", wikisource("唐诗三百首")),
        PublicDomainBook("zh-11", "红楼梦", "曹雪芹", "中文", "明清", "小说", "中文维基文库 / Gutenberg 中文目录", "古籍无现代版权", "红楼梦", wikisource("红楼梦"), note = "现代整理本、脂评本影印另有权属"),
        PublicDomainBook("zh-12", "三国演义", "罗贯中", "中文", "明清", "小说", "中文维基文库", "古籍无现代版权", "三国演义", wikisource("三国演义")),
        PublicDomainBook("zh-13", "水浒传", "施耐庵", "中文", "明清", "小说", "中文维基文库", "古籍无现代版权", "水浒传", wikisource("水浒传")),
        PublicDomainBook("zh-14", "西游记", "吴承恩", "中文", "明清", "小说", "中文维基文库", "古籍无现代版权", "西游记", wikisource("西游记")),
        PublicDomainBook("zh-15", "聊斋志异", "蒲松龄", "中文", "明清", "小说", "中文维基文库", "古籍无现代版权", "聊斋志异", wikisource("聊斋志异")),
        PublicDomainBook("zh-16", "儒林外史", "吴敬梓", "中文", "明清", "小说", "中文维基文库", "古籍无现代版权", "儒林外史", wikisource("儒林外史")),
        PublicDomainBook("zh-17", "资治通鉴", "司马光", "中文", "宋", "史书", "中文维基文库", "古籍无现代版权", "资治通鉴", wikisource("资治通鉴")),
        PublicDomainBook("zh-18", "宋词三百首", "朱祖谋编", "中文", "宋", "诗歌", "中文维基文库", "古籍无现代版权", "宋词三百首", wikisource("宋词三百首")),
        PublicDomainBook("zh-19", "呐喊", "鲁迅", "中文", "近代", "小说", "中文维基文库 / Gutenberg 中文目录", "作者 1936 年逝世，多数法域已入公版", "呐喊 鲁迅", wikisource("呐喊")),
        PublicDomainBook("zh-20", "彷徨", "鲁迅", "中文", "近代", "小说", "中文维基文库", "作者 1936 年逝世，多数法域已入公版", "彷徨 鲁迅", wikisource("彷徨")),
        PublicDomainBook("zh-21", "阿Q正传", "鲁迅", "中文", "近代", "小说", "中文维基文库", "作者 1936 年逝世，多数法域已入公版", "阿Q正传", wikisource("阿Q正传")),
        PublicDomainBook("zh-22", "老残游记", "刘鹗", "中文", "近代", "小说", "中文维基文库", "作者 1909 年逝世", "老残游记", wikisource("老残游记")),
        PublicDomainBook("zh-23", "古文观止", "吴楚材、吴调侯编", "中文", "清", "散文", "中文维基文库", "古籍无现代版权", "古文观止", wikisource("古文观止")),
        PublicDomainBook("zh-24", "文心雕龙", "刘勰", "中文", "南北朝", "学术", "中文维基文库", "古籍无现代版权", "文心雕龙", wikisource("文心雕龙"))
    )

    /** 世界公版经典（Gutenberg / Standard Ebooks 官方检索，不编造 ebook ID 与直链）。 */
    private val world = listOf(
        PublicDomainBook("en-01", "Pride and Prejudice", "Jane Austen", "英语", "19世纪", "小说", "Project Gutenberg / Standard Ebooks", "1813 年出版，美国公版", "Pride and Prejudice", gutenberg("Pride and Prejudice")),
        PublicDomainBook("en-02", "Frankenstein", "Mary Wollstonecraft Shelley", "英语", "19世纪", "科幻", "Project Gutenberg / Standard Ebooks", "1818 年出版，美国公版", "Frankenstein", gutenberg("Frankenstein")),
        PublicDomainBook("en-03", "Moby-Dick", "Herman Melville", "英语", "19世纪", "小说", "Project Gutenberg / Standard Ebooks", "1851 年出版，美国公版", "Moby Dick", gutenberg("Moby Dick")),
        PublicDomainBook("en-04", "Jane Eyre", "Charlotte Brontë", "英语", "19世纪", "小说", "Project Gutenberg", "1847 年出版，美国公版", "Jane Eyre", gutenberg("Jane Eyre")),
        PublicDomainBook("en-05", "Wuthering Heights", "Emily Brontë", "英语", "19世纪", "小说", "Project Gutenberg", "1847 年出版，美国公版", "Wuthering Heights", gutenberg("Wuthering Heights")),
        PublicDomainBook("en-06", "Great Expectations", "Charles Dickens", "英语", "19世纪", "小说", "Project Gutenberg", "1861 年出版，美国公版", "Great Expectations", gutenberg("Great Expectations")),
        PublicDomainBook("en-07", "A Tale of Two Cities", "Charles Dickens", "英语", "19世纪", "小说", "Project Gutenberg", "1859 年出版，美国公版", "A Tale of Two Cities", gutenberg("A Tale of Two Cities")),
        PublicDomainBook("en-08", "Alice's Adventures in Wonderland", "Lewis Carroll", "英语", "19世纪", "童话", "Project Gutenberg", "1865 年出版，美国公版", "Alice in Wonderland", gutenberg("Alice in Wonderland")),
        PublicDomainBook("en-09", "Adventures of Sherlock Holmes", "Arthur Conan Doyle", "英语", "19世纪", "小说", "Project Gutenberg", "1892 年出版，美国公版", "Sherlock Holmes", gutenberg("Sherlock Holmes")),
        PublicDomainBook("en-10", "Dracula", "Bram Stoker", "英语", "19世纪", "小说", "Project Gutenberg / Standard Ebooks", "1897 年出版，美国公版", "Dracula", gutenberg("Dracula")),
        PublicDomainBook("en-11", "The Picture of Dorian Gray", "Oscar Wilde", "英语", "19世纪", "小说", "Project Gutenberg", "1890 年出版，美国公版", "Dorian Gray", gutenberg("Dorian Gray")),
        PublicDomainBook("en-12", "The Time Machine", "H. G. Wells", "英语", "19世纪", "科幻", "Project Gutenberg", "1895 年出版，美国公版", "The Time Machine", gutenberg("The Time Machine")),
        PublicDomainBook("en-13", "The War of the Worlds", "H. G. Wells", "英语", "19世纪", "科幻", "Project Gutenberg", "1898 年出版，美国公版", "War of the Worlds", gutenberg("War of the Worlds")),
        PublicDomainBook("en-14", "Treasure Island", "Robert Louis Stevenson", "英语", "19世纪", "小说", "Project Gutenberg", "1883 年出版，美国公版", "Treasure Island", gutenberg("Treasure Island")),
        PublicDomainBook("en-15", "The Adventures of Tom Sawyer", "Mark Twain", "英语", "19世纪", "小说", "Project Gutenberg", "1876 年出版，美国公版", "Tom Sawyer", gutenberg("Tom Sawyer")),
        PublicDomainBook("en-16", "Walden", "Henry David Thoreau", "英语", "19世纪", "散文", "Project Gutenberg", "1854 年出版，美国公版", "Walden", gutenberg("Walden")),
        PublicDomainBook("en-17", "The Scarlet Letter", "Nathaniel Hawthorne", "英语", "19世纪", "小说", "Project Gutenberg", "1850 年出版，美国公版", "The Scarlet Letter", gutenberg("The Scarlet Letter")),
        PublicDomainBook("en-18", "Hamlet", "William Shakespeare", "英语", "古典", "戏剧", "Project Gutenberg / Standard Ebooks", "1600 年前后，公版", "Hamlet", gutenberg("Hamlet")),
        PublicDomainBook("en-19", "The Odyssey", "Homer", "古希腊", "古典", "诗歌", "Project Gutenberg / Standard Ebooks", "古代文本，公版译本需核对译者", "The Odyssey", gutenberg("The Odyssey"), note = "请选公版译本；现代译本仍受版权保护"),
        PublicDomainBook("en-20", "War and Peace", "Leo Tolstoy", "俄语", "19世纪", "小说", "Project Gutenberg / Standard Ebooks", "1869 年出版，公版译本需核对译者", "War and Peace", gutenberg("War and Peace")),
        PublicDomainBook("en-21", "Crime and Punishment", "Fyodor Dostoevsky", "俄语", "19世纪", "小说", "Project Gutenberg", "1866 年出版，公版译本需核对译者", "Crime and Punishment", gutenberg("Crime and Punishment")),
        PublicDomainBook("en-22", "Les Misérables", "Victor Hugo", "法语", "19世纪", "小说", "Project Gutenberg / Gallica", "1862 年出版，美国公版", "Les Miserables", gutenberg("Les Miserables")),
        PublicDomainBook("en-23", "The Yellow Wallpaper", "Charlotte Perkins Gilman", "英语", "19世纪", "小说", "Project Gutenberg", "1892 年出版，美国公版", "The Yellow Wallpaper", gutenberg("The Yellow Wallpaper")),
        PublicDomainBook("en-24", "Metamorphosis", "Franz Kafka", "德语", "20世纪初", "小说", "Project Gutenberg / Standard Ebooks", "1915 年出版，译本权属需核对", "Metamorphosis", gutenberg("Metamorphosis"))
    )

    /** 国内外公开机构目录（分类页「按机构浏览」，只给官方入口，不抓取内容）。 */
    data class Institution(val id: String, val name: String, val region: String, val url: String, val scope: String)
    val institutions = listOf(
        Institution("gutenberg", "Project Gutenberg", "国际", "https://www.gutenberg.org/ebooks/search.opds/", "7 万余部公版经典 · 官方 OPDS；官方计划 2027 年停用 XML 版、转 OPDS 2.0 JSON"),
        Institution("gutendex", "Gutendex", "国际", "https://gutendex.com/books", "Gutenberg 元数据 JSON API，支持 copyright=false / languages / search / topic"),
        Institution("standard", "Standard Ebooks", "国际", "https://standardebooks.org/opds/all", "志愿者精校公版经典，DRM-free EPUB"),
        Institution("openlibrary", "Open Library OPDS", "国际", "https://openlibrary.org/opds/", "Internet Archive 书目，OPDS 2.0 JSON"),
        Institution("archive", "Internet Archive BookServer", "国际", "https://bookserver.archive.org/", "开放获取与历史文献"),
        Institution("feedbooks", "Feedbooks 公版区", "国际", "https://catalog.feedbooks.com/publicdomain/browse.atom", "仅 publicdomain 分区，不连接商业书城"),
        Institution("wikisource", "中文维基文库", "中国", "https://zh.wikisource.org/", "中文公版古籍与近代文本"),
        Institution("ctext", "中国哲学书电子化计划", "中国", "https://ctext.org/zhs", "先秦两汉典籍全文与影印"),
        Institution("shuge", "书格", "中国", "https://www.shuge.org/", "公版高清古籍善本与书画，无水印不加密"),
        Institution("gallica", "法国国家图书馆 Gallica", "法国", "https://gallica.bnf.fr/", "逾四百万份免费电子文献，含敦煌遗书"),
        Institution("idp", "国际敦煌项目 IDP", "国际", "https://idp.bl.uk/", "大英图书馆发起的丝路文献联合数字化"),
        Institution("bodleian", "牛津博德利图书馆中文珍藏", "英国", "https://digital.bodleian.ox.ac.uk/collections/chinese", "中文古籍、地图与稿本高清大图"),
        Institution("bsb", "巴伐利亚州立图书馆东亚数字馆藏", "德国", "https://ostasien.digitale-sammlungen.de/", "中/日/韩原版书与宋元珍本")
    )

    val all: List<PublicDomainBook> = chinese + world

    val languages: List<String> = all.map { it.lang }.distinct().sorted()
    val genres: List<String> = all.map { it.genre }.distinct().sorted()
    val eras: List<String> = all.map { it.era }.distinct()

    fun filter(lang: String? = null, genre: String? = null, era: String? = null, q: String = ""): List<PublicDomainBook> =
        all.filter { b ->
            (lang == null || b.lang == lang) && (genre == null || b.genre == genre) &&
                (era == null || b.era == era) &&
                (q.isBlank() || b.title.contains(q, true) || b.author.contains(q, true) ||
                    b.genre.contains(q, true))
        }

    /** 今日精选：按日期确定性轮转，不假称「为你推荐」。 */
    fun featured(day: Long, count: Int = 6): List<PublicDomainBook> {
        val start = ((day / 86400000L) % all.size).toInt()
        return (0 until count).map { i -> all[(start + i * 7) % all.size] }.distinct()
    }
}

/**
 * Gutendex 在线扩充（用户主动点击才联网）。
 *
 * 只取 copyright=false（Gutenberg 标注的美国公版），按 languages 过滤，
 * 从官方 formats 里挑 EPUB / 纯文本直链；不缓存正文、不自动下载。
 * 覆盖 Gutenberg 全站 7 万余部，弥补离线索引只有 curated 若干条的不足。
 */
object GutendexClient {
    private val client = okhttp3.OkHttpClient.Builder()
        .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS).build()

    suspend fun popular(
        langs: List<String> = listOf("en", "zh"),
        topic: String = "",
        page: Int = 1
    ): List<PublicDomainBook> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val url = buildString {
            append("https://gutendex.com/books?copyright=false&sort=popular&page=").append(page)
            if (langs.isNotEmpty()) append("&languages=").append(langs.joinToString(","))
            if (topic.isNotBlank()) append("&topic=").append(URLEncoder.encode(topic, "UTF-8"))
        }
        val body = try {
            client.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { r ->
                if (r.isSuccessful) (r.body?.string() ?: "") else ""
            }
        } catch (e: Throwable) { "" }
        if (body.isBlank()) emptyList() else parse(body)
    }

    fun parse(body: String): List<PublicDomainBook> {
        val arr = try { JSONObject(body).optJSONArray("results") ?: JSONArray() }
            catch (e: Throwable) { return emptyList() }
        val out = ArrayList<PublicDomainBook>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optInt("id", 0)
            val title = o.optString("title").trim()
            if (id <= 0 || title.isBlank()) continue
            val authors = o.optJSONArray("authors")
            val author = buildString {
                if (authors != null) for (k in 0 until authors.length()) {
                    val n = authors.optJSONObject(k)?.optString("name")?.trim() ?: ""
                    if (n.isNotBlank()) { if (isNotEmpty()) append("、"); append(n) }
                }
            }.ifBlank { "佚名" }
            val subjects = o.optJSONArray("subjects")
            val genre = if (subjects != null && subjects.length() > 0)
                subjects.optString(0).substringBefore("--").trim().take(20) else "经典"
            val langs = o.optJSONArray("languages")
            val lang = if (langs != null && langs.length() > 0)
                langs.optString(0) else "en"
            val formats = o.optJSONObject("formats")
            var dl = ""
            if (formats != null) {
                for (k in listOf("application/epub+zip", "application/x-mobipocket-ebook",
                    "text/plain; charset=utf-8", "text/plain", "text/html")) {
                    val v = formats.optString(k)
                    if (v.startsWith("http")) { dl = v; break }
                }
            }
            val count = o.optInt("download_count", 0)
            out.add(PublicDomainBook(
                id = "gx-$id", title = title, author = author,
                lang = when (lang) { "zh" -> "中文"; "fr" -> "法语"; "de" -> "德语";
                    "ru" -> "俄语"; "es" -> "西班牙语"; "it" -> "意大利语";
                    "ja" -> "日语"; "la" -> "拉丁语"; "el" -> "古希腊"; else -> "英语" },
                era = "公版", genre = genre,
                source = "Project Gutenberg（Gutendex 元数据）",
                rights = "Gutendex copyright=false · 美国公版标注",
                query = title,
                searchUrl = "https://www.gutenberg.org/ebooks/$id",
                downloadUrl = dl,
                note = if (count > 0) "Gutenberg 下载量 $count" else ""
            ))
        }
        return out
    }
}
