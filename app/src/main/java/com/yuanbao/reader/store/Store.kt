package com.yuanbao.reader.store

import android.content.Context
import com.yuanbao.reader.model.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** offline-first 单一数据源：UI 只读本地，网络写入后回写。写操作用临时文件 + rename 保证原子性。 */
class Store(ctx: Context) {
    private val dir = File(ctx.filesDir, "state").apply { mkdirs() }
    private val lock = Any()

    private fun load(name: String): JSONObject = synchronized(lock) {
        val f = File(dir, name)
        if (!f.exists()) return JSONObject()
        try { JSONObject(f.readText()) } catch (e: Exception) { JSONObject() }
    }

    private fun save(name: String, o: JSONObject) = synchronized(lock) {
        val f = File(dir, name)
        val tmp = File(dir, "$name.tmp")
        tmp.writeText(o.toString())
        if (!tmp.renameTo(f)) { f.writeText(o.toString()); tmp.delete() }
    }

    private fun arr(name: String): List<JSONObject> = Codec.objects(load(name).optJSONArray("items"))

    private fun <T> putAll(name: String, items: List<T>, toJson: (T) -> JSONObject) {
        save(name, JSONObject().put("items", Codec.array(items.map(toJson))))
    }

    fun books(): MutableList<Book> = arr("books.json").map { Book.from(it) }.toMutableList()
    fun saveBooks(v: List<Book>) = putAll("books.json", v) { it.toJson() }

    fun sources(): MutableList<BookSource> = arr("sources.json").map { BookSource.from(it) }.toMutableList()
    fun saveSources(v: List<BookSource>) = putAll("sources.json", v) { it.toJson() }

    fun rules(): MutableList<ReplaceRule> = arr("rules.json").map { ReplaceRule.from(it) }.toMutableList()
    fun saveRules(v: List<ReplaceRule>) = putAll("rules.json", v) { it.toJson() }

    fun syncTargets(): MutableList<SyncTargetConfig> = arr("sync.json").map { SyncTargetConfig.from(it) }.toMutableList()
    fun saveSyncTargets(v: List<SyncTargetConfig>) = putAll("sync.json", v) { it.toJson() }

    fun notes(): MutableList<Note> = arr("notes.json").map { Note.from(it) }.toMutableList()
    fun saveNotes(v: List<Note>) = putAll("notes.json", v) { it.toJson() }

    fun bookmarks(): MutableList<Bookmark> = arr("bookmarks.json").map { Bookmark.from(it) }.toMutableList()
    fun saveBookmarks(v: List<Bookmark>) = putAll("bookmarks.json", v) { it.toJson() }

    fun allProgress(): MutableList<Progress> = arr("progress.json").map { Progress.from(it) }.toMutableList()
    fun saveAllProgress(v: List<Progress>) = putAll("progress.json", v) { it.toJson() }
    fun progress(bookId: String): Progress = allProgress().firstOrNull { it.bookId == bookId }
        ?: Progress(bookId = bookId, deviceId = deviceId())
    fun saveProgress(p: Progress) {
        val list = allProgress().filter { it.bookId != p.bookId }.toMutableList()
        list.add(p.copy(version = p.version + 1, updatedAt = System.currentTimeMillis(), deviceId = deviceId()))
        saveAllProgress(list)
    }

    fun chapters(bookId: String): List<Chapter> = arr("chapters_$bookId.json").map { Chapter.from(it) }
    fun saveChapters(bookId: String, v: List<Chapter>) = putAll("chapters_$bookId.json", v) { it.toJson() }

    fun readConfig(): ReadConfig = ReadConfig.from(load("readconfig.json"))
    fun saveReadConfig(c: ReadConfig) = save("readconfig.json", c.toJson())

    fun stats(): ReadStats = ReadStats.from(load("stats.json"))
    fun saveStats(s: ReadStats) = save("stats.json", s.toJson())
    fun addReadMinutes(minutes: Int) {
        val s = stats()
        val key = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
            .format(java.util.Date())
        s.dayMinutes[key] = (s.dayMinutes[key] ?: 0) + minutes
        saveStats(s)
    }

    fun darkMode(): Boolean = load("ui.json").optBoolean("dark", false)
    fun saveDarkMode(v: Boolean) = save("ui.json", JSONObject().put("dark", v))

    fun deviceId(): String {
        val o = load("device.json")
        val id = o.optString("id")
        if (id.isNotBlank()) return id
        val newId = UUID.randomUUID().toString().take(8)
        save("device.json", JSONObject().put("id", newId))
        return newId
    }

    fun clearAll() { dir.listFiles()?.forEach { it.delete() } }
}
