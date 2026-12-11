package com.yuanbao.reader.ui

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yuanbao.reader.core.safe
import com.yuanbao.reader.model.Book
import com.yuanbao.reader.source.SourceEngine
import com.yuanbao.reader.store.Store
import org.json.JSONArray
import org.json.JSONObject

enum class Screen { Bookshelf, Discover, Stats, Settings }

data class SearchGroup(
    val sourceId: String,
    val name: String,
    val books: List<Book> = emptyList(),
    val status: String = "搜索中…",
    val costMs: Long = 0
)

/**
 * 界面级共享状态。只持有「跨页面需要读」的数据，不承担业务逻辑：
 * 业务逻辑在 SourceEngine / ContentPipeline / SyncEngine，持久化在 Store。
 * 之前它与 4 个页面挤在同一个 872 行文件里，改动一处整文件重组。
 */
class ReaderState(val store: Store, val engine: SourceEngine) {
    var books by mutableStateOf(store.books())
    var sources by mutableStateOf(store.sources())
    var targets by mutableStateOf(store.syncTargets())
    var rules by mutableStateOf(store.rules())
    var config by mutableStateOf(store.readConfig())
    var groups by mutableStateOf<List<SearchGroup>>(emptyList())
    var message by mutableStateOf<String?>(null)
    /** 最近一次书源导入的完整诊断，界面直接展示，不静默假装成功。 */
    var importReport by mutableStateOf<com.yuanbao.reader.source.ImportReport?>(null)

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
        importReport = report
        if (list.isEmpty()) { message = "未解析到有效书源（${report.error ?: "格式不支持"}）"; return }
        val all = store.sources().toMutableList()
        var added = 0
        list.forEach { s ->
            if (all.none { it.baseUrl == s.baseUrl && it.name == s.name }) { all.add(s); added++ }
        }
        store.saveSources(all); refresh()
        message = "已导入 $added 个书源（共 ${report.total} 条 · 有效规则 ${report.mapped} 条）"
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
