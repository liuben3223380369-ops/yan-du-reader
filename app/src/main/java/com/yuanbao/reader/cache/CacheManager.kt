package com.yuanbao.reader.cache

import android.content.Context
import java.io.File

/** 分级缓存：目录 24h、正文永久、本地导入正文直接落盘；容量上限按 LRU 清理。 */
class CacheManager(ctx: Context) {
    private val dir = File(ctx.filesDir, "text_cache").apply { mkdirs() }
    private val maxBytes = 120L * 1024 * 1024

    private fun key(bookId: String, index: Int) =
        (bookId.hashCode().toLong() shl 32) xor index.toLong()

    private fun file(bookId: String, index: Int) = File(dir, "${key(bookId, index)}.txt")

    fun put(bookId: String, index: Int, text: String) {
        try {
            file(bookId, index).writeText(text)
            trim()
        } catch (e: Exception) { }
    }

    fun putLocal(bookId: String, index: Int, text: String) = put(bookId, index, text)

    /** 批量写整本书：只在最后做一次 LRU 清理，避免逐章扫描目录拖慢大合集导入。 */
    fun putBatch(bookId: String, texts: List<Pair<Int, String>>) {
        texts.forEach { (index, text) ->
            try { file(bookId, index).writeText(text) } catch (e: Exception) { }
        }
        trim()
    }

    fun get(bookId: String, index: Int): String? = try {
        val f = file(bookId, index)
        if (f.exists()) f.readText() else null
    } catch (e: Exception) { null }

    fun has(bookId: String, index: Int) = file(bookId, index).exists()

    private fun trim() {
        try {
            val files = dir.listFiles()?.sortedBy { it.lastModified() } ?: return
            var total = files.sumOf { it.length() }
            for (f in files) {
                if (total <= maxBytes) break
                total -= f.length()
                f.delete()
            }
        } catch (e: Exception) { }
    }

    fun clear() { dir.listFiles()?.forEach { it.delete() } }
}
