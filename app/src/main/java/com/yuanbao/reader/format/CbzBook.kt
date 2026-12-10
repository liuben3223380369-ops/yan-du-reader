package com.yuanbao.reader.format

import android.graphics.BitmapFactory
import java.io.File
import java.util.Collections
import java.util.zip.ZipFile

/** CBZ / ZIP 漫画：按自然顺序排列图片页，支持常见图片格式。 */
class CbzBook(private val file: File) {
    private val imageExt = setOf("jpg", "jpeg", "png", "webp", "bmp", "gif")

    fun pages(): List<String> = try {
        ZipFile(file).use { z ->
            Collections.list(z.entries())
                .filter { !it.isDirectory && it.name.substringAfterLast('.', "").lowercase() in imageExt }
                .map { it.name }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { naturalKey(it) })
        }
    } catch (e: Exception) { emptyList() }

    fun bitmap(index: Int, sample: Int = 2): android.graphics.Bitmap? {
        val names = pages()
        if (index !in names.indices) return null
        return try {
            ZipFile(file).use { z ->
                val e = z.getEntry(names[index]) ?: return null
                val bytes = z.getInputStream(e).use { it.readBytes() }
                val opts = BitmapFactory.Options().apply { inSampleSize = sample.coerceIn(1, 4) }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            }
        } catch (e: Exception) { null }
    }

    /** 把 "page2" 与 "page10" 正确排序，而不是字典序。 */
    private fun naturalKey(name: String): String =
        Regex("\\d+").replace(name.lowercase()) { m ->
            m.value.padStart(8, '0')
        }
}
