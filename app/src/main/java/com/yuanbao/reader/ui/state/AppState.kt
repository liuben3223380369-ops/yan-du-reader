package com.yuanbao.reader.ui

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yuanbao.reader.core.safe
import com.yuanbao.reader.model.Book
import com.yuanbao.reader.source.SourceEngine
import com.yuanbao.reader.store.Store
import org.json.JSONArray
import org.json.JSONObject

/** v4.6：首页 / 分类 / 书源搜索 三个新入口；统计收进「我的」二级，仍可直达。 */
enum class Screen { Bookshelf, Home, Category, Search, Settings, Stats }

/**
 * 单条搜索命中。v4.2 起不再预铺「每个源一个空占位」，
 * 结果到达才 append 一条，列表天然是流式的。
 */
data class SearchHit(
    val key: String,
    val sourceName: String,
    val book: Book,
    val costMs: Long
)

/**
 * 界面级共享状态。只持有「跨页面需要读」的数据，不承担业务逻辑：
 * 业务逻辑在 SourceEngine / ContentPipeline / SyncEngine，持久化在 Store。
 * 之前它与 4 个页面挤在同一个 872 行文件里，改动一处整文件重组。
 */
class ReaderState(
    val store: Store,
    val engine: SourceEngine,
    val cookieJar: com.yuanbao.reader.source.DomainCookieJar? = null
) {
    var books by mutableStateOf(store.books())
    var sources by mutableStateOf(store.sources())
    var targets by mutableStateOf(store.syncTargets())
    var rules by mutableStateOf(store.rules())
    var config by mutableStateOf(store.readConfig())
    /** 追加式结果：SnapshotStateList，add 一条只重组一条，不再全量 map/flatMap。 */
    val hits = mutableStateListOf<SearchHit>()
    /** 已见 key，避免同一本书被重复追加。 */
    val hitKeys = mutableStateListOf<String>()
    /** 按源动态记录失败/耗时，源没返回就不占任何行。 */
    val sourceStatus = mutableStateMapOf<String, String>()
    /** 搜索实时进度：已完成源数 / 总源数 / 命中书本数。 */
    var searchDone by mutableStateOf(0)
    var searchTotal by mutableStateOf(0)
    var searchHits by mutableStateOf(0)
    var searchNote by mutableStateOf("")
    var message by mutableStateOf<String?>(null)
    /** 最近一次书源导入的完整诊断，界面直接展示，不静默假装成功。 */
    var importReport by mutableStateOf<com.yuanbao.reader.source.ImportReport?>(null)
    /** v5.2：书源登录入口的目标源，由书源管理页设置、搜索页渲染。 */
    var loginSourceId by mutableStateOf<String?>(null)

    fun refresh() {
        books = store.books(); sources = store.sources(); targets = store.syncTargets()
        rules = store.rules(); config = store.readConfig()
    }

    fun addBook(b: Book) {
        val list = store.books()
        if (list.any { it.name == b.name && it.author == b.author }) {
            message = "《${b.name}》已在书架"; return
        }
        list.add(b); store.saveBooks(list); refresh(); message = "已加入《${b.name}》"
    }

    fun removeBook(b: Book) {
        store.saveBooks(store.books().filter { it.id != b.id })
        refresh(); message = "已移出书架"
    }

    fun importLocal(ctx: Context, uri: Uri) {
        message = try {
            val dn = uri.lastPathSegment?.substringAfterLast('/') ?: "本地书籍"
            com.yuanbao.reader.format.BookImporter(ctx, store).import(uri, dn).message
        } catch (e: Exception) {
            "导入失败：${e.message ?: "无法读取该文件"}"
        }
    }

    /** 用户粘贴 URL 或 JSON 文本；URL 会先下载再解析，内容不落盘、不进包。 */
    suspend fun importFrom(input: String, label: String = "粘贴文本") {
        val (text, err) = com.yuanbao.reader.source.SourceCompat.load(input)
        if (text == null) {
            importReport = com.yuanbao.reader.source.ImportReport(
                error = err ?: "下载失败", source = label
            )
            message = "书源导入失败：${err ?: "下载失败"}"
            return
        }
        val (list, report) = safe("ImportSources",
            emptyList<com.yuanbao.reader.model.BookSource>() to
                com.yuanbao.reader.source.ImportReport(error = "解析异常")
        ) { engine.importWithReport(text, if (com.yuanbao.reader.source.SourceCompat.isUrl(input))
            "网络链接" else label) }
        if (list.isEmpty()) {
            importReport = report
            message = "未解析到有效书源（${report.error ?: "格式不支持"}）"; return
        }
        val all = store.sources().toMutableList()
        var added = 0
        var updated = 0
        // v5.1：同一订阅再次导入 = 覆盖更新规则，而不是「已存在就全跳过」。
        // 保留原 id（书架书籍的 sourceId 与统计都指向它）与使用者手动设置的启用状态。
        list.forEach { s ->
            val idx = all.indexOfFirst { it.baseUrl == s.baseUrl && it.name == s.name }
            if (idx >= 0) {
                val old = all[idx]
                val changed = old.search != s.search || old.toc != s.toc ||
                    old.content != s.content || old.explore != s.explore ||
                    old.info != s.info || old.searchUrl != s.searchUrl ||
                    old.exploreUrl != s.exploreUrl || old.headersJson != s.headersJson ||
                    old.weight != s.weight || old.customOrder != s.customOrder ||
                    old.respondTime != s.respondTime
                all[idx] = s.copy(
                    id = old.id,
                    enabled = old.enabled && s.enabled,
                    health = if (old.health in 1..99) old.health else s.health
                )
                if (changed) updated++
            } else { all.add(s); added++ }
        }
        store.saveSources(all); refresh()
        importReport = report.copy(added = added, updated = updated)
        message = "新增 $added 个 · 覆盖更新 $updated 个（共 ${report.total} 条 · 有效规则 ${report.mapped} 条）"
    }

    // ---- 书源显示与管理（v4.1：分类页可直接查看、开关、删除、一键清理失效） ----

    fun setSourceEnabled(id: String, on: Boolean) {
        val all = store.sources().toMutableList()
        var changed = false
        for (i in all.indices) {
            if (all[i].id == id) { all[i] = all[i].copy(enabled = on); changed = true; break }
        }
        if (changed) { store.saveSources(all); refresh() }
    }

    fun setAllSourcesEnabled(on: Boolean) {
        store.saveSources(store.sources().map { it.copy(enabled = on) })
        refresh(); message = if (on) "已启用全部书源" else "已禁用全部书源"
    }

    fun setSourcesEnabled(ids: Set<String>, on: Boolean) {
        val updated = store.sources().map { if (it.id in ids) it.copy(enabled = on) else it }
        store.saveSources(updated)
        refresh(); message = if (on) "已启用 ${ids.size} 个书源" else "已禁用 ${ids.size} 个书源"
    }

    fun deleteSources(ids: Set<String>): Int {
        val all = store.sources()
        val removed = all.count { it.id in ids }
        if (removed == 0) return 0
        store.saveSources(all.filter { it.id !in ids })
        refresh(); message = "已删除 $removed 个书源"
        return removed
    }

    /** 一键删除失效源：健康度为 0（体检四级全败）的源。返回删除条数。 */
    fun deadSourceIds(): Set<String> =
        store.sources().filter { it.health <= 0 }.map { it.id }.toSet()

    fun deleteDeadSources(): Int {
        val ids = deadSourceIds()
        if (ids.isEmpty()) { message = "没有失效书源（可先跑一次体检）"; return 0 }
        return deleteSources(ids)
    }

    fun exportSources(): String = JSONArray().apply {
        store.sources().forEach { put(it.toJson()) }
    }.toString(2)

    fun backupJson(): String = JSONObject().apply {
        put("books", JSONArray().apply { store.books().forEach { put(it.toJson()) } })
        put("sources", JSONArray().apply { store.sources().forEach { put(it.toJson()) } })
        put("notes", JSONArray().apply { store.notes().forEach { put(it.toJson()) } })
        put("bookmarks", JSONArray().apply { store.bookmarks().forEach { put(it.toJson()) } })
        put("progress", JSONArray().apply { store.allProgress().forEach { put(it.toJson()) } })
        put("deviceId", store.deviceId())
        put("version", 1)
        put("updatedAt", System.currentTimeMillis())
    }.toString(2)
}
