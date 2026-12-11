package com.yuanbao.reader.store

import android.content.Context
import com.yuanbao.reader.core.safe
import com.yuanbao.reader.model.*
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * offline-first 单一数据源。
 *
 * v2.0 架构重构：
 * · 之前每次 books() / progress() / chapters() 都读磁盘并重新解析 JSON，
 *   书架每个 item 重组都触发一次文件 I/O —— 这是滑动掉帧的主因。
 *   现在以「档案 + 文件名」为键缓存序列化快照，读路径不再碰磁盘。
 * · 写路径仍是 tmp + rename 原子替换；写成功后同步更新快照，保证读写一致。
 * · load() 返回副本而非缓存对象，避免调用方 mutate 污染全局状态。
 * · 每个本地档案拥有独立书架 / 进度 / 笔记 / 配置，切换无需重建对象。
 */
class Store(private val ctx: Context) {
    private val base = File(ctx.filesDir, "state")
    private var profileId = "default"
    private var dir: File = profileDir("default")
    private val lock = Any()

    /** key = "$profileId/$name"，value = 已序列化的 JSON 文本。 */
    private val snapshot = HashMap<String, String>()
    /** v4.5：书源 id 内存索引，换源 / 体检 / 诊断不再每次线性扫 300+ 源。 */
    private val sourceIndex = HashMap<String, BookSource>()

    private fun profileDir(id: String) = File(base, id).apply { mkdirs() }
    private fun key(name: String) = "$profileId/$name"

    private fun migrateLegacy() {
        val dst = profileDir("default")
        if (dst.list()?.isNotEmpty() == true) return
        val legacy = File(base, "books.json")
        if (!legacy.exists()) return
        base.listFiles()?.filter { it.isFile && it.name.endsWith(".json") }?.forEach { f ->
            safe("MigrateLegacy", Unit) { f.copyTo(File(dst, f.name), overwrite = true) }
        }
    }

    init { migrateLegacy() }

    fun currentProfile(): String = synchronized(lock) { profileId }
    fun profiles(): List<String> = synchronized(lock) {
        (base.listFiles()?.filter { it.isDirectory }?.map { it.name } ?: emptyList()).sorted()
    }

    fun createProfile(name: String): String {
        val id = name.trim().lowercase().replace(Regex("[^a-z0-9\\u4e00-\\u9fa5_-]"), "_")
            .ifBlank { UUID.randomUUID().toString().take(8) }
        profileDir(id)
        return id
    }

    /** 切换档案后所有读写立即落到新目录；快照 key 自带档案前缀，天然隔离。 */
    fun switchProfile(id: String) = synchronized(lock) {
        profileId = id
        dir = profileDir(id)
    }

    private fun load(name: String): JSONObject = synchronized(lock) {
        val cached = snapshot[key(name)]
        if (cached != null) return@synchronized safe("LoadCache", JSONObject()) { JSONObject(cached) }
        val f = File(dir, name)
        if (!f.exists()) return@synchronized JSONObject()
        val text = safe("LoadDisk", "") { f.readText() }
        if (text.isBlank()) return@synchronized JSONObject()
        val obj = safe("ParseJson", JSONObject()) { JSONObject(text) }
        snapshot[key(name)] = text
        obj
    }

    private fun save(name: String, o: JSONObject) = synchronized(lock) {
        val text = o.toString()
        val f = File(dir, name)
        val tmp = File(dir, "$name.tmp")
        safe("AtomicWrite", Unit) {
            tmp.writeText(text)
            if (!tmp.renameTo(f)) {
                f.writeText(text)
                tmp.delete()
            }
        }
        snapshot[key(name)] = text
    }

    /** 通用键值 JSON，供 AI / TTS / 主题商店 / 无障碍等模块复用。 */
    fun raw(name: String): JSONObject = load(name)
    fun saveRaw(name: String, o: JSONObject) = save(name, o)

    private fun arr(name: String): List<JSONObject> = Codec.objects(load(name).optJSONArray("items"))
    private fun <T> putAll(name: String, items: List<T>, toJson: (T) -> JSONObject) {
        save(name, JSONObject().put("items", Codec.array(items.map(toJson))))
    }

    fun books(): MutableList<Book> = arr("books.json").map { Book.from(it) }.toMutableList()
    fun saveBooks(v: List<Book>) = putAll("books.json", v) { it.toJson() }

    fun sources(): MutableList<BookSource> = arr("sources.json").map { BookSource.from(it) }.toMutableList()
    fun saveSources(v: List<BookSource>) {
        putAll("sources.json", v) { it.toJson() }
        synchronized(lock) {
            sourceIndex.clear()
            v.forEach { sourceIndex[it.id] = it }
        }
    }
    fun sourceById(id: String): BookSource? = synchronized(lock) {
        sourceIndex[id] ?: arr("sources.json").map { BookSource.from(it) }
            .firstOrNull { it.id == id }?.also { sourceIndex[it.id] = it }
    }
    fun clearSourceIndex() = synchronized(lock) { sourceIndex.clear() }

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

    fun progress(bookId: String): Progress =
        allProgress().firstOrNull { it.bookId == bookId }
            ?: Progress(bookId = bookId, deviceId = deviceId())

    fun saveProgress(p: Progress) {
        val list = allProgress().filter { it.bookId != p.bookId }.toMutableList()
        list.add(p.copy(version = p.version + 1,
            updatedAt = System.currentTimeMillis(), deviceId = deviceId()))
        saveAllProgress(list)
    }

    fun chapters(bookId: String): List<Chapter> =
        arr("chapters_$bookId.json").map { Chapter.from(it) }

    fun saveChapters(bookId: String, v: List<Chapter>) =
        putAll("chapters_$bookId.json", v) { it.toJson() }

    fun readConfig(): ReadConfig = ReadConfig.from(load("readconfig.json"))

    fun saveReadConfig(c: ReadConfig) = save("readconfig.json", c.toJson())

    // —— 单本覆盖全局阅读配置（v3.0）——
    private fun bookConfigName(bookId: String) = "readconfig_$bookId.json"

    fun hasBookConfig(bookId: String): Boolean =
        snapshot.containsKey(key(bookConfigName(bookId))) ||
            File(dir, bookConfigName(bookId)).exists()

    /** 无单本覆盖时回退到全局默认；新书天然继承全局配置。 */
    fun readConfig(bookId: String?): ReadConfig =
        if (bookId == null || !hasBookConfig(bookId)) readConfig()
        else ReadConfig.from(load(bookConfigName(bookId)))

    fun saveBookConfig(bookId: String, c: ReadConfig) =
        save(bookConfigName(bookId), c.toJson())

    /** 清除覆盖，恢复继承全局；删除文件的同时失效快照。 */
    fun clearBookConfig(bookId: String) = synchronized(lock) {
        File(dir, bookConfigName(bookId)).delete()
        snapshot.remove(key(bookConfigName(bookId)))
    }

    fun stats(): ReadStats = ReadStats.from(load("stats.json"))
    fun saveStats(s: ReadStats) = save("stats.json", s.toJson())
    fun addReadMinutes(minutes: Int) {
        val s = stats()
        val k = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
            .format(java.util.Date())
        s.dayMinutes[k] = (s.dayMinutes[k] ?: 0) + minutes
        saveStats(s)
    }

    fun darkMode(): Boolean = raw("ui.json").optBoolean("dark", false)
    fun saveDarkMode(v: Boolean) {
        val o = raw("ui.json"); o.put("dark", v); saveRaw("ui.json", o)
    }

    fun deviceId(): String {
        val f = File(base, "device.json")
        if (f.exists()) {
            val id = safe("DeviceId", "") { JSONObject(f.readText()).optString("id") }
            if (id.isNotBlank()) return id
        }
        val newId = UUID.randomUUID().toString().take(8)
        safe("DeviceIdWrite", Unit) { f.writeText(JSONObject().put("id", newId).toString()) }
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
                safe("BackupRead", Unit) {
                    data.put(f.name, JSONObject(f.readText()))
                }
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

    fun clearAll() = synchronized(lock) {
        dir.listFiles()?.forEach { it.delete() }
        snapshot.keys.removeAll { it.startsWith("$profileId/") }
    }
}
