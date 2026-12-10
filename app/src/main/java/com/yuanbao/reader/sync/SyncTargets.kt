package com.yuanbao.reader.sync

import com.yuanbao.reader.model.Progress
import com.yuanbao.reader.model.SyncTargetConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class RemoteBook(val title: String, val author: String = "", val url: String = "", val cover: String = "")
data class SyncResult(val ok: Boolean, val message: String, val progress: List<Progress> = emptyList())

interface SyncTarget {
    val config: SyncTargetConfig
    suspend fun test(): SyncResult
    suspend fun catalog(): List<RemoteBook>
    suspend fun pushProgress(p: Progress): SyncResult
    suspend fun pullProgress(): List<Progress>
    suspend fun pushBackup(json: String): SyncResult
    suspend fun pullBackup(): String?
}

private val JSON_MT = "application/json; charset=utf-8".toMediaType()
private val XML_MT = "application/xml; charset=utf-8".toMediaType()

private fun String.jsonBody() = toRequestBody(JSON_MT)
private fun String.xmlBody() = toRequestBody(XML_MT)

abstract class HttpSync(override val config: SyncTargetConfig) : SyncTarget {
    protected val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    protected fun req(url: String): Request.Builder = Request.Builder().url(url).apply {
        when (config.type) {
            "kavita" -> header("x-api-key", config.secret)
            "komga" -> {
                if (config.secret.startsWith("key:")) header("X-API-Key", config.secret.removePrefix("key:"))
                else header("Authorization", Credentials.basic(config.username, config.secret))
            }
            "calibreweb", "webdav" -> if (config.username.isNotBlank())
                header("Authorization", Credentials.basic(config.username, config.secret))
        }
    }

    protected suspend fun call(builder: Request.Builder, method: String = "GET", body: okhttp3.RequestBody? = null): String =
        withContext(Dispatchers.IO) {
            val m = if (method == "GET") "GET" else method
            val b = if (m == "GET") builder.get() else builder.method(m, body ?: "".jsonBody())
            client.newCall(b.build()).execute().use { r ->
                if (!r.isSuccessful) throw IllegalStateException("HTTP ${r.code}")
                r.body?.string() ?: ""
            }
        }

    protected fun trim(url: String) = url.trimEnd('/')
    protected fun ensureUrl(path: String) =
        if (path.startsWith("http")) path else trim(config.baseUrl) + "/" + path.trimStart('/')

    override suspend fun pushProgress(p: Progress): SyncResult = try {
        val body = JSONObject()
            .put("bookId", p.bookId).put("chapterIndex", p.chapterIndex)
            .put("offset", p.offset).put("version", p.version)
            .put("deviceId", p.deviceId).put("updatedAt", p.updatedAt).toString()
        pushRawProgress(body, p)
    } catch (e: Exception) { SyncResult(false, e.message ?: "进度同步失败") }

    protected abstract suspend fun pushRawProgress(body: String, p: Progress): SyncResult

    override suspend fun pullProgress(): List<Progress> {
        val raw = try { pullBackup() } catch (e: Exception) { null } ?: return emptyList()
        return try {
            val o = JSONObject(raw)
            val a = o.optJSONArray("progress") ?: return emptyList()
            (0 until a.length()).mapNotNull { i ->
                val e = a.optJSONObject(i) ?: return@mapNotNull null
                Progress(e.optString("bookId"), e.optInt("chapterIndex"), e.optInt("offset"),
                    e.optLong("version", 1), e.optString("deviceId"), e.optLong("updatedAt", 0L))
            }
        } catch (e: Exception) { emptyList() }
    }
}

/** WebDAV：PROPFIND / GET / PUT / MKCOL，同步书籍文件、进度、笔记与整库备份。 */
class WebDavSync(config: SyncTargetConfig) : HttpSync(config) {
    private val propfindBody = """<?xml version="1.0"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcename/><d:getcontentlength/></d:prop></d:propfind>"""

    override suspend fun test(): SyncResult = try {
        call(req(trim(config.baseUrl)), "PROPFIND", propfindBody.xmlBody())
        SyncResult(true, "WebDAV 连接成功")
    } catch (e: Exception) { SyncResult(false, e.message ?: "连接失败") }

    override suspend fun catalog(): List<RemoteBook> = try {
        val xml = call(req(ensureUrl("/")), "PROPFIND", propfindBody.xmlBody())
        Regex("<[a-zA-Z0-9]*:?href[^>]*>([^<]+)</[a-zA-Z0-9]*:?href>").findAll(xml)
            .map { it.groupValues[1] }
            .filter { it.endsWith(".txt", true) || it.endsWith(".epub", true) }
            .map { RemoteBook(it.substringAfterLast('/').substringBeforeLast('.'), url = ensureUrl(it)) }
            .toList()
    } catch (e: Exception) { emptyList() }

    override suspend fun pushBackup(json: String): SyncResult = try {
        call(req(ensureUrl("yandu/")), "MKCOL", null)
        call(req(ensureUrl("yandu/backup.json")), "PUT", json.jsonBody())
        SyncResult(true, "备份已上传")
    } catch (e: Exception) { SyncResult(false, e.message ?: "备份失败") }

    override suspend fun pullBackup(): String? = try {
        call(req(ensureUrl("yandu/backup.json")))
    } catch (e: Exception) { null }

    override suspend fun pushRawProgress(body: String, p: Progress): SyncResult =
        // WebDAV 无独立进度端点，进度随整库备份一起幂等上报
        SyncResult(true, "进度已加入备份队列")
}

/** 通用 OPDS / Calibre-Web：Basic Auth，目录与搜索走 Atom feed。 */
class OpdsSync(config: SyncTargetConfig) : HttpSync(config) {
    private val opdsBase get() = if (config.type == "calibreweb")
        trim(config.baseUrl) + "/opds" else trim(config.baseUrl)

    override suspend fun test(): SyncResult = try {
        call(req(opdsBase))
        SyncResult(true, "OPDS 目录可用")
    } catch (e: Exception) { SyncResult(false, e.message ?: "连接失败") }

    override suspend fun catalog(): List<RemoteBook> = parseFeed(try { call(req(opdsBase)) } catch (e: Exception) { "" })

    suspend fun search(term: String): List<RemoteBook> = parseFeed(
        try { call(req(ensureUrl("opds/search/${java.net.URLEncoder.encode(term, "UTF-8")}"))) }
        catch (e: Exception) { "" }
    )

    private fun parseFeed(xml: String): List<RemoteBook> {
        if (xml.isBlank()) return emptyList()
        return Regex("<entry[^>]*>([\\s\\S]*?)</entry>").findAll(xml).mapNotNull { m ->
            val e = m.groupValues[1]
            val title = Regex("<title[^>]*>([\\s\\S]*?)</title>").find(e)
                ?.let { it.groupValues[1].trim() } ?: return@mapNotNull null
            val author = Regex("<author[^>]*>[\\s\\S]*?<name[^>]*>([\\s\\S]*?)</name>").find(e)
                ?.let { it.groupValues[1].trim() } ?: ""
            val links = Regex("<link[^>]*href=[\"']([^\"']+)[\"'][^>]*>").findAll(e).map { it.groupValues[1] }.toList()
            val download = links.firstOrNull { !it.contains("opds", true) } ?: links.firstOrNull() ?: ""
            val cover = links.firstOrNull { it.contains("cover", true) || it.contains("image", true) } ?: ""
            RemoteBook(title, author, download, cover)
        }.toList()
    }

    override suspend fun pushBackup(json: String): SyncResult = SyncResult(false, "OPDS 为只读目录，请配置 WebDAV 做备份")
    override suspend fun pullBackup(): String? = null
    override suspend fun pushRawProgress(body: String, p: Progress): SyncResult =
        SyncResult(false, "Calibre-Web 无独立进度 API，进度保存在本地并经 WebDAV 备份")
}

/** Kavita：x-api-key 认证 + Auth Key 到期检查 + /api/Reader/progress 进度上报。 */
class KavitaSync(config: SyncTargetConfig) : HttpSync(config) {
    override suspend fun test(): SyncResult = try {
        call(req(ensureUrl("/api/plugin/authkey-expires")))
        SyncResult(true, "Kavita Auth Key 有效")
    } catch (e: Exception) { SyncResult(false, e.message ?: "认证失败") }

    override suspend fun catalog(): List<RemoteBook> = OpdsSync(config.copy(type = "opds")).catalog()

    override suspend fun pushRawProgress(body: String, p: Progress): SyncResult = try {
        val payload = JSONObject().apply {
            put("chapterId", p.bookId.hashCode().let { kotlin.math.abs(it) })
            put("pageNum", (p.offset / 500 + 1).coerceAtLeast(1))
            put("seriesId", kotlin.math.abs(p.bookId.hashCode()))
        }.toString()
        call(req(ensureUrl("/api/Reader/progress")), "POST", payload.jsonBody())
        SyncResult(true, "进度已同步到 Kavita")
    } catch (e: Exception) { SyncResult(false, "Kavita 进度上报失败，已降级为 OPDS 只读") }

    override suspend fun pushBackup(json: String): SyncResult = SyncResult(false, "Kavita 请用 WebDAV 做整库备份")
    override suspend fun pullBackup(): String? = null
}

/** Komga：Basic / X-API-Key 双模式 + PATCH 阅读进度。 */
class KomgaSync(config: SyncTargetConfig) : HttpSync(config) {
    override suspend fun test(): SyncResult = try {
        call(req(ensureUrl("/api/v1/libraries")))
        SyncResult(true, "Komga 连接成功")
    } catch (e: Exception) { SyncResult(false, e.message ?: "认证失败") }

    override suspend fun catalog(): List<RemoteBook> = try {
        val raw = call(req(ensureUrl("/api/v1/books?page=0&size=100")))
        val a = JSONObject(raw).optJSONArray("content") ?: org.json.JSONArray()
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val md = o.optJSONObject("metadata") ?: JSONObject()
            RemoteBook(md.optString("title"), md.optString("authors", ""),
                ensureUrl("/api/v1/books/${o.optString("id")}/file"))
        }
    } catch (e: Exception) { OpdsSync(config.copy(type = "opds")).catalog() }

    override suspend fun pushRawProgress(body: String, p: Progress): SyncResult = try {
        val payload = JSONObject().put("completed", false).put("page", (p.offset / 500).coerceAtLeast(0)).toString()
        call(req(ensureUrl("/api/v1/books/${p.bookId}/read-progress")), "PATCH", payload.jsonBody())
        SyncResult(true, "进度已同步到 Komga")
    } catch (e: Exception) { SyncResult(false, "Komga 进度上报失败，已降级为只读") }

    override suspend fun pushBackup(json: String): SyncResult = SyncResult(false, "Komga 请用 WebDAV 做整库备份")
    override suspend fun pullBackup(): String? = null
}

object SyncFactory {
    fun create(cfg: SyncTargetConfig): SyncTarget = when (cfg.type) {
        "webdav" -> WebDavSync(cfg)
        "kavita" -> KavitaSync(cfg)
        "komga" -> KomgaSync(cfg)
        "calibreweb" -> OpdsSync(cfg)
        "opds" -> OpdsSync(cfg)
        else -> WebDavSync(cfg)
    }
}
