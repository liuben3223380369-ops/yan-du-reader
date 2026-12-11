package com.yuanbao.reader.source

import com.yuanbao.reader.model.BookSource
import com.yuanbao.reader.store.Store
import org.json.JSONArray
import org.json.JSONObject

/**
 * 书源评分与使用者自建订阅（本地能力，不预置任何地址、不联网、不评分他人内容）。
 *
 * 评分只用于本机排序；此处评分订阅地址全部由使用者手动添加，应用不校验、不推荐、
 * 不内置任何社区榜单。使用限制见 Compliance 红色声明。
 */
object SourceMarket {

    private const val KEY = "market.json"

    fun ratings(store: Store): Map<String, Int> {
        val o = store.raw(KEY).optJSONObject("ratings") ?: return emptyMap()
        return o.keys().asSequence().associateWith { o.optInt(it, 0) }
    }

    fun rate(store: Store, sourceId: String, stars: Int) {
        val root = store.raw(KEY)
        val r = root.optJSONObject("ratings") ?: JSONObject()
        r.put(sourceId, stars.coerceIn(0, 5))
        root.put("ratings", r)
        store.saveRaw(KEY, root)
    }

    fun subscriptions(store: Store): List<String> {
        val a = store.raw(KEY).optJSONArray("subscriptions") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optString(it) }.filter { it.isNotBlank() }
    }

    fun addSubscription(store: Store, url: String) {
        val t = url.trim()
        if (t.isBlank()) return
        val root = store.raw(KEY)
        val a = root.optJSONArray("subscriptions") ?: JSONArray()
        for (i in 0 until a.length()) if (a.optString(i) == t) return
        a.put(t)
        root.put("subscriptions", a)
        store.saveRaw(KEY, root)
    }

    fun removeSubscription(store: Store, url: String) {
        val root = store.raw(KEY)
        val cur = root.optJSONArray("subscriptions") ?: return
        val a = JSONArray()
        for (i in 0 until cur.length()) if (cur.optString(i) != url) a.put(cur.optString(i))
        root.put("subscriptions", a)
        store.saveRaw(KEY, root)
    }

    /** 按健康度 + 本机评分排序，不改变启用状态、不自动删除任何源。 */
    fun ranked(sources: List<BookSource>, store: Store): List<BookSource> {
        val r = ratings(store)
        return sources.sortedWith(
            compareByDescending<BookSource> { (r[it.id] ?: 0) * 20 + it.health }
                .thenBy { it.name }
        )
    }
}
