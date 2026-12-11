package com.yuanbao.reader.sync

import com.yuanbao.reader.model.Progress
import com.yuanbao.reader.store.Store
import org.json.JSONArray
import org.json.JSONObject

/** 同步冲突的可视化裁决：本地 / 远端 / 双留，用户自己选，不再静默。 */
enum class Resolution { KEEP_LOCAL, TAKE_REMOTE, KEEP_BOTH }

data class SyncConflict(
    val bookId: String,
    val local: Progress,
    val remote: Progress
) {
    fun toJson() = JSONObject().apply {
        put("bookId", bookId)
        put("local", local.toJson())
        put("remote", remote.toJson())
    }

    companion object {
        fun from(o: JSONObject) = SyncConflict(
            o.optString("bookId"),
            progressFrom(o.optJSONObject("local")),
            progressFrom(o.optJSONObject("remote"))
        )

        private fun progressFrom(o: JSONObject?): Progress {
            if (o == null) return Progress()
            return Progress(
                o.optString("bookId"), o.optInt("chapterIndex"), o.optInt("offset"),
                o.optLong("version", 1), o.optString("deviceId"),
                o.optLong("updatedAt", 0L)
            )
        }
    }
}

object ConflictResolver {
    private const val KEY = "conflicts.json"

    /** 合并时把冲突落盘，供「我的 → 同步与备份 → 冲突记录」逐条处理。 */
    fun record(store: Store, conflicts: List<Pair<Progress, Progress>>) {
        if (conflicts.isEmpty()) return
        val arr = JSONArray()
        conflicts.forEach { (l, r) ->
            arr.put(SyncConflict(l.bookId, l, r).toJson())
        }
        // 与已有记录按 bookId 去重（新冲突覆盖旧的）
        val merged = LinkedHashMap<String, JSONObject>()
        list(store).forEach { merged[it.bookId] = it.toJson() }
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            merged[o.optString("bookId")] = o
        }
        val out = JSONArray()
        merged.values.forEach { out.put(it) }
        store.saveRaw(KEY, JSONObject().put("items", out))
    }

    fun list(store: Store): List<SyncConflict> {
        val arr = store.raw(KEY).optJSONArray("items") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { SyncConflict.from(it) }
        }
    }

    fun count(store: Store) = list(store).size

    fun resolve(store: Store, c: SyncConflict, r: Resolution) {
        val all = store.allProgress().toMutableList()
        when (r) {
            Resolution.KEEP_LOCAL -> {
                // 丢掉远端影子，保留本地为主记录
                all.removeAll { it.bookId == "${c.bookId}#shadow" }
            }
            Resolution.TAKE_REMOTE -> {
                all.removeAll { it.bookId == c.bookId || it.bookId == "${c.bookId}#shadow" }
                all.add(c.remote.copy(
                    bookId = c.bookId,
                    version = maxOf(c.local.version, c.remote.version) + 1,
                    updatedAt = System.currentTimeMillis()
                ))
            }
            Resolution.KEEP_BOTH -> {
                // 显式双留：把影子记录升级为可识别的独立条目，不动本地
                if (all.none { it.bookId == "${c.bookId}#shadow" }) {
                    all.add(c.remote.copy(bookId = "${c.bookId}#shadow",
                        version = c.remote.version + 1))
                }
            }
        }
        store.saveAllProgress(all)
        remove(store, c.bookId)
    }

    private fun remove(store: Store, bookId: String) {
        val left = list(store).filter { it.bookId != bookId }
        val arr = JSONArray()
        left.forEach { arr.put(it.toJson()) }
        store.saveRaw(KEY, JSONObject().put("items", arr))
    }
}
