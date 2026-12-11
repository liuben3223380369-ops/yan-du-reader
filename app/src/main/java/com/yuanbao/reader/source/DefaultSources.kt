package com.yuanbao.reader.source

import android.content.Context
import com.yuanbao.reader.store.Store
import org.json.JSONObject

/**
 * 开箱即用的默认书源（完整版本）。
 *
 * 使用者给出的订阅快照随包提供在 assets/default_sources.json，首次启动解析并写入
 * 本机 Store；装完即可在搜索页直接搜书、在分类页浏览发现分组，不需要先手动导入。
 * 这只是把使用者提供的规则快照放到该放的位置，不含任何书籍正文；联网只发生在
 * 使用者主动搜索 / 体检 / 浏览时，且地址全部来自导入的源本身。
 *
 * · 幂等：以 builtin_sources.json 标记 + 固定 id 前缀去重，升级覆盖安装不会重复堆叠。
 * · 可撤销：clear() 一键移除全部内置源；replaceFrom() 可换成使用者自己的订阅。
 * · 与链接导入、自定义订阅、四级体检、一键删失效完全共用同一套模型与引擎。
 */
object DefaultSources {

    const val ASSET = "default_sources.json"
    const val KEY = "builtin_sources.json"
    const val PREFIX = "builtin-"
    private const val VERSION = 1

    /** 当前内置源数量与本地总源数。 */
    fun stats(store: Store): Pair<Int, Int> {
        val all = store.sources()
        return all.count { it.id.startsWith(PREFIX) } to all.size
    }

    /** 首次启动（或快照版本升级）时导入；不联网、不覆盖使用者自己导入的源。 */
    fun ensure(ctx: Context, store: Store) {
        val mark = store.raw(KEY)
        val (builtin, _) = stats(store)
        if (mark.optBoolean("done", false) && mark.optInt("version", 0) >= VERSION &&
            builtin > 0) return
        try {
            val text = ctx.assets.open(ASSET).bufferedReader().use { it.readText() }
            val (list, _) = SourceCompat.parse(text, "内置订阅快照")
            if (list.isEmpty()) return
            apply(store, list)
        } catch (_: Exception) { }
    }

    /** 强制重载内置快照（可随时恢复出厂书源列表）。 */
    fun reload(ctx: Context, store: Store): Int = try {
        val text = ctx.assets.open(ASSET).bufferedReader().use { it.readText() }
        val (list, _) = SourceCompat.parse(text, "内置订阅快照")
        apply(store, list)
        list.size
    } catch (_: Exception) { 0 }

    /** 用使用者自己的订阅文本替换内置列表。 */
    fun replaceFrom(store: Store, text: String): Int {
        val (list, _) = SourceCompat.parse(text, "自定义订阅")
        if (list.isEmpty()) return 0
        return apply(store, list)
    }

    private fun apply(store: Store, list: List<com.yuanbao.reader.model.BookSource>): Int {
        val builtins = list.mapIndexed { i, s ->
            s.copy(id = "$PREFIX$i", group = s.group.ifBlank { "内置" })
        }
        val cur = store.sources().toMutableList()
        cur.removeAll { it.id.startsWith(PREFIX) }
        cur.addAll(0, builtins)
        store.saveSources(cur)
        val mark = JSONObject()
        mark.put("done", true)
        mark.put("version", VERSION)
        mark.put("count", builtins.size)
        mark.put("ts", System.currentTimeMillis())
        store.saveRaw(KEY, mark)
        return builtins.size
    }

    /** 一键清空内置源，保留使用者自行导入的全部源。 */
    fun clear(store: Store): Int {
        val cur = store.sources()
        val keep = cur.filterNot { it.id.startsWith(PREFIX) }
        val removed = cur.size - keep.size
        store.saveSources(keep)
        val mark = JSONObject()
        mark.put("done", true)
        mark.put("version", VERSION)
        mark.put("count", 0)
        mark.put("cleared", true)
        mark.put("ts", System.currentTimeMillis())
        store.saveRaw(KEY, mark)
        return removed
    }
}
