package com.yuanbao.reader.store

import android.content.Context
import com.yuanbao.reader.model.*
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * offline-first 单一数据源。
 * v1.2 起按「本地档案」隔离：每个 profile 拥有独立书架 / 进度 / 笔记 / 配置。
 * 写操作用临时文件 + rename 保证原子性；旧版根目录数据首次启动自动迁移到 default。
 */
class Store(private val ctx: Context) {
    private val base = File(ctx.filesDir, "state")
    private var profileId = "default"
    private var dir: File = profileDir("default")
    private val lock = Any()

    private fun profileDir(id: String) = File(base, id).apply { mkdirs() }

    private fun migrateLegacy() {
        val dst = profileDir("default")
        if (dst.list()?.isNotEmpty() == true) return
        val legacy = File(base, "books.json")
        if (!legacy.exists()) return
        base.listFiles()?.filter { it.isFile && it.name.endsWith(".json") }?.forEach { f ->
            try { f.copyTo(File(dst, f.name), overwrite = true) } catch (e: Exception) { }
        }
    }

    init { migrateLegacy() }

    fun currentProfile(): String = profileId
    fun profiles(): List<String> = (base.listFiles()?.filter { it.isDirectory }?.map { it.name }
        ?: emptyList()).sorted()

    fun createProfile(name: String): String {
        val id = name.trim().lowercase().replace(Regex("[^a-z0-9\\u4e00-\\u9fa5_-]"), "_")
            .ifBlank { UUID.randomUUID().toString().take(8) }
        profileDir(id)
        return id
    }

    /** 切换档案后所有读写立即落到新目录，无需重建对象。 */
    fun switchProfile(id: String) {
        profileId = id
        dir = profileDir(id)
    }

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

    /** 通用键值 JSON，供 AI / TTS / 主题商店 / 无障碍等新模块复用，避免反复改 Store。 */
    fun raw(name: String): JSONObject = load(name)
    fun saveRaw(name: String, o: JSONObject) = save(name, o)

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

    fun darkMode(): Boolean = raw("ui.json").optBoolean("dark", false)
    fun saveDarkMode(v: Boolean) {
        val o = raw("ui.json"); o.put("dark", v); saveRaw("ui.json", o)
    }

    fun deviceId(): String {
        // 设备号全局唯一，不随档案切换，供同步冲突合并使用
        val f = File(base, "device.json")
        if (f.exists()) try {
            val id = JSONObject(f.readText()).optString("id")
            if (id.isNotBlank()) return id
        } catch (e: Exception) { }
        val newId = UUID.randomUUID().toString().take(8)
        f.writeText(JSONObject().put("id", newId).toString())
        return newId
    }

    /** 整库导出 / 导入：备份迁移与跨设备换机。 */
    fun exportBackup(): JSONObject = synchronized(lock) {
        JSONObject().apply {
            put("schema", 2); put("profile", profileId)
            put("exportedAt", System.currentTimeMillis())
            put("deviceId", deviceId())
            val data = JSONObject()
            dir.listFiles()?.filter { it.isFile && it.name.endsWith(".json") }?.forEach { f ->
                try { data.put(f.name, JSONObject(f.readText())) } catch (e: Exception) { }
            }
            put("data", data)
        }
    }

    fun importBackup(root: JSONObject): Int {
        val data = root.optJSONObject("data") ?: return 0
        var n = 0
        data.keys().forEach { k ->
            val o = data.optJSONObject(k) ?: return@forEach
            save(k, o); n++
        }
        return n
    }

    fun clearAll() { dir.listFiles()?.forEach { it.delete() } }
}
