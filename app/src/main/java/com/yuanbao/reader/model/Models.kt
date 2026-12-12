package com.yuanbao.reader.model

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** 五类规则共用的字段集合：搜索 / 发现 / 详情 / 目录 / 正文。字段语义独立定义，不复制任何参考实现。 */
data class RuleSet(
    val bookList: String = "",
    val name: String = "",
    val author: String = "",
    val intro: String = "",
    val coverUrl: String = "",
    val kind: String = "",
    val lastChapter: String = "",
    val bookUrl: String = "",
    val tocUrl: String = "",
    val chapterList: String = "",
    val chapterName: String = "",
    val chapterUrl: String = "",
    val nextTocUrl: String = "",
    val content: String = "",
    val replaceRegex: String = "",
    val imageDecode: String = "",
    val init: String = ""
) {
    fun toJson() = JSONObject().apply {
        put("bookList", bookList); put("name", name); put("author", author)
        put("intro", intro); put("coverUrl", coverUrl); put("kind", kind)
        put("lastChapter", lastChapter); put("bookUrl", bookUrl); put("tocUrl", tocUrl)
        put("chapterList", chapterList); put("chapterName", chapterName)
        put("chapterUrl", chapterUrl); put("nextTocUrl", nextTocUrl)
        put("content", content); put("replaceRegex", replaceRegex)
        put("imageDecode", imageDecode); put("init", init)
    }
    companion object {
        fun from(o: JSONObject) = RuleSet(
            o.optString("bookList"), o.optString("name"), o.optString("author"),
            o.optString("intro"), o.optString("coverUrl"), o.optString("kind"),
            o.optString("lastChapter"), o.optString("bookUrl"), o.optString("tocUrl"),
            o.optString("chapterList"), o.optString("chapterName"), o.optString("chapterUrl"),
            o.optString("nextTocUrl"), o.optString("content"), o.optString("replaceRegex"),
            o.optString("imageDecode"), o.optString("init")
        )
    }
}

data class BookSource(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val group: String = "默认",
    val baseUrl: String = "",
    val searchUrl: String = "",
    val exploreUrl: String = "",
    val headersJson: String = "{}",
    val enabled: Boolean = true,
    val health: Int = 100,
    val schemaVersion: Int = 1,
    val search: RuleSet = RuleSet(),
    val info: RuleSet = RuleSet(),
    val toc: RuleSet = RuleSet(),
    val content: RuleSet = RuleSet(),
    val explore: RuleSet = RuleSet(),   // v4.6：ruleExplore / exploreRule，分类页「书源发现」
    // v5.1：订阅里维护过的元数据不再整块丢弃。排序 / 会话 / 登录 / 限流 / 自检都靠它们。
    val bookSourceType: Int = 0,
    val customOrder: Int = 0,
    val weight: Int = 0,
    val respondTime: Long = 0L,
    val lastUpdateTime: Long = 0L,
    val enabledCookieJar: Boolean = false,
    val enabledExplore: Boolean = true,
    val enabledSearch: Boolean = true,
    val loginUrl: String = "",
    val loginUi: String = "",
    val loginCheckJs: String = "",
    val loginJs: String = "",
    val jsLib: String = "",
    val coverDecodeJs: String = "",
    val bookUrlPattern: String = "",
    val concurrentRate: String = "",
    val bookSourceTimeout: Int = 0,
    val checkKeyWord: String = "",
    val variableComment: String = "",
    val sourceComment: String = ""
) {
    fun toJson() = JSONObject().apply {
        put("id", id); put("name", name); put("group", group); put("baseUrl", baseUrl)
        put("searchUrl", searchUrl); put("exploreUrl", exploreUrl)
        put("headersJson", headersJson); put("enabled", enabled); put("health", health)
        put("schemaVersion", schemaVersion)
        put("search", search.toJson()); put("info", info.toJson())
        put("toc", toc.toJson()); put("content", content.toJson())
        put("explore", explore.toJson())
        put("bookSourceType", bookSourceType); put("customOrder", customOrder)
        put("weight", weight); put("respondTime", respondTime)
        put("lastUpdateTime", lastUpdateTime)
        put("enabledCookieJar", enabledCookieJar); put("enabledExplore", enabledExplore)
        put("enabledSearch", enabledSearch)
        put("loginUrl", loginUrl); put("loginUi", loginUi)
        put("loginCheckJs", loginCheckJs); put("loginJs", loginJs); put("jsLib", jsLib)
        put("coverDecodeJs", coverDecodeJs); put("bookUrlPattern", bookUrlPattern)
        put("concurrentRate", concurrentRate); put("bookSourceTimeout", bookSourceTimeout)
        put("checkKeyWord", checkKeyWord); put("variableComment", variableComment)
        put("sourceComment", sourceComment)
    }
    companion object {
        fun from(o: JSONObject) = BookSource(
            o.optString("id", UUID.randomUUID().toString()), o.optString("name"),
            o.optString("group", "默认"), o.optString("baseUrl"), o.optString("searchUrl"),
            o.optString("exploreUrl"), o.optString("headersJson", "{}"),
            o.optBoolean("enabled", true), o.optInt("health", 100), o.optInt("schemaVersion", 1),
            RuleSet.from(o.optJSONObject("search") ?: JSONObject()),
            RuleSet.from(o.optJSONObject("info") ?: JSONObject()),
            RuleSet.from(o.optJSONObject("toc") ?: JSONObject()),
            RuleSet.from(o.optJSONObject("content") ?: JSONObject()),
            RuleSet.from(o.optJSONObject("explore") ?: JSONObject()),
            o.optInt("bookSourceType", 0), o.optInt("customOrder", 0),
            o.optInt("weight", 0), o.optLong("respondTime", 0L),
            o.optLong("lastUpdateTime", 0L),
            o.optBoolean("enabledCookieJar", false), o.optBoolean("enabledExplore", true),
            o.optBoolean("enabledSearch", true),
            o.optString("loginUrl"), o.optString("loginUi"), o.optString("loginCheckJs"),
            o.optString("loginJs"), o.optString("jsLib"), o.optString("coverDecodeJs"),
            o.optString("bookUrlPattern"), o.optString("concurrentRate"),
            o.optInt("bookSourceTimeout", 0), o.optString("checkKeyWord"),
            o.optString("variableComment"), o.optString("sourceComment")
        )
    }
}

data class Book(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val author: String = "",
    val cover: String = "",
    val intro: String = "",
    val sourceId: String = "",
    val sourceUrl: String = "",
    val origin: String = "local",
    val group: String = "",
    val addedAt: Long = System.currentTimeMillis(),
    val lastReadAt: Long = 0L,
    val chapterCount: Int = 0,
    val format: String = "txt",
    val filePath: String = ""
) {
    fun toJson() = JSONObject().apply {
        put("id", id); put("name", name); put("author", author); put("cover", cover)
        put("intro", intro); put("sourceId", sourceId); put("sourceUrl", sourceUrl)
        put("origin", origin); put("group", group); put("addedAt", addedAt)
        put("lastReadAt", lastReadAt); put("chapterCount", chapterCount)
        put("format", format); put("filePath", filePath)
    }
    companion object {
        fun from(o: JSONObject) = Book(
            o.optString("id", UUID.randomUUID().toString()), o.optString("name"),
            o.optString("author"), o.optString("cover"), o.optString("intro"),
            o.optString("sourceId"), o.optString("sourceUrl"), o.optString("origin", "local"),
            o.optString("group"), o.optLong("addedAt", 0L), o.optLong("lastReadAt", 0L),
            o.optInt("chapterCount", 0), o.optString("format", "txt"), o.optString("filePath")
        )
    }
}

data class Chapter(
    val bookId: String = "",
    val index: Int = 0,
    val title: String = "",
    val url: String = "",
    val fingerprint: String = ""
) {
    fun toJson() = JSONObject().apply {
        put("bookId", bookId); put("index", index); put("title", title)
        put("url", url); put("fingerprint", fingerprint)
    }
    companion object {
        fun from(o: JSONObject) = Chapter(
            o.optString("bookId"), o.optInt("index"), o.optString("title"),
            o.optString("url"), o.optString("fingerprint")
        )
    }
}

/** 进度含逻辑时钟与设备号，供冲突合并与幂等重放使用。 */
data class Progress(
    val bookId: String = "",
    val chapterIndex: Int = 0,
    val offset: Int = 0,
    val version: Long = 1,
    val deviceId: String = "",
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun toJson() = JSONObject().apply {
        put("bookId", bookId); put("chapterIndex", chapterIndex); put("offset", offset)
        put("version", version); put("deviceId", deviceId); put("updatedAt", updatedAt)
    }
    companion object {
        fun from(o: JSONObject) = Progress(
            o.optString("bookId"), o.optInt("chapterIndex"), o.optInt("offset"),
            o.optLong("version", 1), o.optString("deviceId"), o.optLong("updatedAt", 0L)
        )
    }
}

data class ReplaceRule(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val pattern: String = "",
    val replacement: String = "",
    val scope: String = "global",
    val targetId: String = "",
    val enabled: Boolean = true,
    val order: Int = 0
) {
    fun toJson() = JSONObject().apply {
        put("id", id); put("name", name); put("pattern", pattern)
        put("replacement", replacement); put("scope", scope); put("targetId", targetId)
        put("enabled", enabled); put("order", order)
    }
    companion object {
        fun from(o: JSONObject) = ReplaceRule(
            o.optString("id", UUID.randomUUID().toString()), o.optString("name"),
            o.optString("pattern"), o.optString("replacement"), o.optString("scope", "global"),
            o.optString("targetId"), o.optBoolean("enabled", true), o.optInt("order")
        )
    }
}

data class Note(
    val id: String = UUID.randomUUID().toString(),
    val bookId: String = "",
    val chapterIndex: Int = 0,
    val quote: String = "",
    val text: String = "",
    val color: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
) {
    fun toJson() = JSONObject().apply {
        put("id", id); put("bookId", bookId); put("chapterIndex", chapterIndex)
        put("quote", quote); put("text", text); put("color", color); put("createdAt", createdAt)
    }
    companion object {
        fun from(o: JSONObject) = Note(
            o.optString("id", UUID.randomUUID().toString()), o.optString("bookId"),
            o.optInt("chapterIndex"), o.optString("quote"), o.optString("text"),
            o.optInt("color"), o.optLong("createdAt", 0L)
        )
    }
}

data class Bookmark(
    val id: String = UUID.randomUUID().toString(),
    val bookId: String = "",
    val chapterIndex: Int = 0,
    val offset: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
) {
    fun toJson() = JSONObject().apply {
        put("id", id); put("bookId", bookId); put("chapterIndex", chapterIndex)
        put("offset", offset); put("createdAt", createdAt)
    }
    companion object {
        fun from(o: JSONObject) = Bookmark(
            o.optString("id", UUID.randomUUID().toString()), o.optString("bookId"),
            o.optInt("chapterIndex"), o.optInt("offset"), o.optLong("createdAt", 0L)
        )
    }
}

data class SyncTargetConfig(
    val id: String = UUID.randomUUID().toString(),
    val type: String = "webdav",
    val name: String = "",
    val baseUrl: String = "",
    val username: String = "",
    val secret: String = "",
    val enabled: Boolean = true,
    val lastSyncAt: Long = 0L
) {
    fun toJson() = JSONObject().apply {
        put("id", id); put("type", type); put("name", name); put("baseUrl", baseUrl)
        put("username", username); put("secret", secret)
        put("enabled", enabled); put("lastSyncAt", lastSyncAt)
    }
    companion object {
        fun from(o: JSONObject) = SyncTargetConfig(
            o.optString("id", UUID.randomUUID().toString()), o.optString("type", "webdav"),
            o.optString("name"), o.optString("baseUrl"), o.optString("username"),
            o.optString("secret"), o.optBoolean("enabled", true), o.optLong("lastSyncAt", 0L)
        )
    }
}

/** 排版配置：四套预设 + 全自定义，阅读器实时生效。 */
data class ReadConfig(
    val fontSize: Float = 20f,
    val lineSpacing: Float = 1.7f,
    val paragraphSpacing: Float = 12f,
    val letterSpacing: Float = 0.4f,
    val pageMargin: Float = 24f,
    val firstLineIndent: Float = 2f,
    val justify: Boolean = true,
    val traditional: Boolean = false,
    val background: String = "paper",
    val pageAnim: String = "cover",
    val fontPath: String = ""
) {
    fun toJson() = JSONObject().apply {
        put("fontSize", fontSize.toDouble()); put("lineSpacing", lineSpacing.toDouble())
        put("paragraphSpacing", paragraphSpacing.toDouble()); put("letterSpacing", letterSpacing.toDouble())
        put("pageMargin", pageMargin.toDouble()); put("firstLineIndent", firstLineIndent.toDouble())
        put("justify", justify); put("traditional", traditional)
        put("background", background); put("pageAnim", pageAnim); put("fontPath", fontPath)
    }
    companion object {
        fun from(o: JSONObject) = ReadConfig(
            o.optDouble("fontSize", 20.0).toFloat(), o.optDouble("lineSpacing", 1.7).toFloat(),
            o.optDouble("paragraphSpacing", 12.0).toFloat(), o.optDouble("letterSpacing", 0.4).toFloat(),
            o.optDouble("pageMargin", 24.0).toFloat(), o.optDouble("firstLineIndent", 2.0).toFloat(),
            o.optBoolean("justify", true), o.optBoolean("traditional", false),
            o.optString("background", "paper"), o.optString("pageAnim", "cover"), o.optString("fontPath")
        )
        val presets = listOf(
            "舒朗" to ReadConfig(21f, 1.9f, 18f, 0.6f, 32f, 2f),
            "紧凑" to ReadConfig(17f, 1.45f, 6f, 0.1f, 16f, 0f),
            "纸书" to ReadConfig(20f, 1.75f, 14f, 0.3f, 28f, 2f, background = "sepia"),
            "护眼大字" to ReadConfig(26f, 2.0f, 20f, 0.8f, 32f, 2f, background = "green")
        )
    }
}

data class ReadStats(val dayMinutes: MutableMap<String, Int> = mutableMapOf()) {
    fun toJson() = JSONObject().apply {
        val a = JSONArray()
        dayMinutes.forEach { (k, v) -> a.put(JSONObject().put("day", k).put("minutes", v)) }
        put("days", a)
    }
    companion object {
        fun from(o: JSONObject): ReadStats {
            val m = LinkedHashMap<String, Int>()
            val a = o.optJSONArray("days") ?: JSONArray()
            for (i in 0 until a.length()) {
                val e = a.optJSONObject(i) ?: continue
                m[e.optString("day")] = e.optInt("minutes")
            }
            return ReadStats(m)
        }
    }
}

object Codec {
    fun array(list: List<org.json.JSONObject>): JSONArray = JSONArray().apply { list.forEach { put(it) } }
    fun objects(a: JSONArray?): List<JSONObject> {
        if (a == null) return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    }
    fun fingerprint(title: String): String {
        val s = title.trim()
            .replace(Regex("[\\s\\u3000]+"), "")
            .replace(Regex("[第卷回章节篇部集话][零〇一二三四五六七八九十百千万0-9]+"), "")
        return s.lowercase()
    }
}
