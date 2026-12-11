package com.yuanbao.reader.format

import java.io.File
import kotlin.math.min

/**
 * MOBI / AZW / PRC（PalmDB + PalmDOC）解析，纯 Kotlin、无 native 依赖。
 *
 * 支持：compression=1（不压缩）、compression=2（PalmDOC LZ77）、
 *       MOBI header 的 EXTH 元数据（书名 / 作者）、UTF-8 与 windows-1252 文本编码、
 *       KF8/AZW3 双格式文件的第一个 MOBI 分区。
 * v4.0 起支持 compression=17480（HUFF/CDIC，KF8/AZW3 常见），由 [HuffCdic] 解压；
 * 非标准 HUFF 变体与任何 DRM 加密仍会抛出可读异常，绝不静默产出乱码。
 */
data class MobiBook(
    val title: String,
    val author: String,
    val chapters: List<Pair<String, String>>,
    val encoding: String,
    val warning: String? = null
)

object MobiParser {

    private const val COMPRESSION_NONE = 1
    private const val COMPRESSION_PALMDOC = 2
    private const val COMPRESSION_HUFF = 17480 // 'DH'

    fun parse(file: File): MobiBook {
        val b = file.readBytes()
        if (b.size < 78) throw IllegalStateException("MOBI 文件过小或已损坏")
        val type = ascii(b, 60, 4)
        val creator = ascii(b, 64, 4)
        if (type != "BOOK" || creator != "MOBI") {
            throw IllegalStateException("不是 MOBI/PalmDB 文件（type=$type creator=$creator）")
        }
        val recordCount = u16(b, 76)
        if (recordCount < 2) throw IllegalStateException("MOBI 记录表为空")

        // 记录信息表：每条 8 字节（offset 4 + attrs 1 + uniqueID 3），后跟 2 字节 gap
        val offsets = IntArray(recordCount)
        var p = 78
        for (i in 0 until recordCount) {
            if (p + 8 > b.size) throw IllegalStateException("MOBI 记录表越界")
            offsets[i] = u32(b, p).toInt()
            p += 8
        }

        val rec0 = slice(b, offsets[0], offsets.getOrElse(1) { b.size })
        if (rec0.size < 16) throw IllegalStateException("MOBI 第 0 记录损坏")

        val compression = u16(rec0, 0)
        val textLength = u32(rec0, 4).toInt().coerceAtLeast(0)
        val textRecordCount = u16(rec0, 8)
        val recordSize = u16(rec0, 10).let { if (it > 0) it else 4096 }
        val encryption = u16(rec0, 12)
        if (encryption != 0) {
            throw IllegalStateException("该文件含 DRM 加密（type=$encryption），砚读不提供解密；请使用无 DRM 的自有文件")
        }
        if (compression != COMPRESSION_NONE && compression != COMPRESSION_PALMDOC &&
            compression != COMPRESSION_HUFF) {
            throw IllegalStateException("未知 MOBI 压缩方式 $compression")
        }

        val mobiHeader = if (rec0.size >= 24 && ascii(rec0, 16, 4) == "MOBI") {
            // 损坏文件里 header 长度可能小于 24 或大于记录，先夹上界再夹下界
            val upper = maxOf(24, rec0.size - 16)
            val len = u32(rec0, 20).toInt().coerceIn(24, upper).coerceAtMost(rec0.size - 16)
            if (len < 24) null else rec0.copyOfRange(16, 16 + len)
        } else null

        val encoding = when (mobiHeader?.let { if (it.size >= 16) u32(it, 12).toInt() else 0 }) {
            65001 -> "UTF-8"
            1252 -> "windows-1252"
            else -> "UTF-8"
        }
        val charset = try { java.nio.charset.Charset.forName(encoding) }
        catch (e: Exception) { Charsets.UTF_8 }

        val meta = parseExth(rec0, mobiHeader, charset)
        var title = meta["title"] ?: ""
        val author = meta["author"] ?: ""

        // HUFF/CDIC：记录 1 起为 HUFF + 若干 CDIC，正文记录紧随其后
        var huffTables: HuffCdic.Tables? = null
        var textStart = 1
        if (compression == COMPRESSION_HUFF) {
            var huff: ByteArray? = null
            val cdics = mutableListOf<ByteArray>()
            var p = 1
            while (p < recordCount) {
                val rec = slice(b, offsets[p], offsets.getOrElse(p + 1) { b.size })
                when (ascii(rec, 0, 4)) {
                    "HUFF" -> { if (huff == null) huff = rec; p++; continue }
                    "CDIC" -> { cdics.add(rec); p++; continue }
                    else -> break
                }
            }
            if (huff == null) throw IllegalStateException("HUFF/CDIC 文件缺少 HUFF 记录")
            huffTables = try {
                HuffCdic.build(huff, cdics)
            } catch (e: HuffCdic.FormatException) {
                throw IllegalStateException("HUFF/CDIC 非标准变体：${e.message}；建议先转成 EPUB")
            }
            textStart = p
        }

        // 正文：逐条解压后拼接
        val out = java.io.ByteArrayOutputStream(textLength.coerceAtMost(16 * 1024 * 1024))
        val n = min(textRecordCount, recordCount - textStart)
        for (i in 0 until n) {
            val ri = textStart + i
            val start = offsets[ri]
            val end = offsets.getOrElse(ri + 1) { b.size }
            val raw = slice(b, start, end)
            val decoded = when (compression) {
                COMPRESSION_PALMDOC -> palmDocLz77(raw, recordSize)
                COMPRESSION_HUFF -> try {
                    HuffCdic.decode(huffTables!!, raw, recordSize)
                } catch (e: HuffCdic.FormatException) {
                    throw IllegalStateException("HUFF/CDIC 解码失败：${e.message}；建议先转成 EPUB")
                }
                else -> raw
            }
            out.write(decoded)
            if (out.size() >= textLength) break
        }
        val textBytes = out.toByteArray().copyOf(min(textLength, out.size()))
        var html = String(textBytes, charset)
        // 去掉 MOBI 尾部附加索引 / 字形数据留下的乱码
        html = html.replace(Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]+"), "")
        if (title.isBlank()) title = file.nameWithoutExtension

        val chapters = splitChapters(html)
        return MobiBook(title, author.ifBlank { "未知" }, chapters, encoding,
            when (compression) {
                COMPRESSION_NONE -> "未压缩 MOBI"
                COMPRESSION_PALMDOC -> "PalmDOC LZ77"
                else -> "HUFF/CDIC（KF8/AZW3）"
            })
    }

    /** PalmDOC LZ77：c<0x80 为字面，0x80–0xBF 为 back-reference，0xC0+ 为「空格+字符」。 */
    private fun palmDocLz77(src: ByteArray, limit: Int): ByteArray {
        val out = ByteArray(limit)
        var w = 0
        var i = 0
        fun put(v: Int) { if (w < limit) out[w++] = v.toByte() }
        while (i < src.size && w < limit) {
            val c = src[i].toInt() and 0xFF
            i++
            when {
                c == 0 -> { /* 空字节跳过 */ }
                c <= 8 -> {
                    val n = min(min(c, src.size - i), limit - w)
                    for (k in 0 until n) out[w++] = src[i + k]
                    i += n
                }
                c <= 0x7F -> put(c)
                c <= 0xBF -> {
                    if (i >= src.size) break
                    val pair = (c shl 8) or (src[i].toInt() and 0xFF)
                    i++
                    val distance = (pair shr 3) and 0x7FF
                    val length = (pair and 7) + 3
                    if (distance == 0 || distance > w) continue
                    repeat(min(length, limit - w)) { put(out[w - distance].toInt() and 0xFF) }
                }
                else -> { put(0x20); put(c xor 0x80) }
            }
        }
        return out.copyOf(w)
    }

    /** EXTH：紧跟 MOBI header，含 100=作者、503=书名等变长记录。 */
    private fun parseExth(
        rec0: ByteArray, mobi: ByteArray?, charset: java.nio.charset.Charset
    ): Map<String, String> {
        val result = HashMap<String, String>()
        if (mobi == null || mobi.size < 0x80 + 8) return result
        val flags = u32(mobi, 0x80).toInt()
        if (flags and 0x40 == 0) return result
        val start = 16 + mobi.size
        if (start + 12 > rec0.size || ascii(rec0, start, 4) != "EXTH") return result
        val count = u32(rec0, start + 8).toInt().coerceAtMost(4096)
        var p = start + 12
        var seen = 0
        while (p + 8 <= rec0.size && seen < count) {
            val kind = u32(rec0, p).toInt()
            val len = u32(rec0, p + 4).toInt()
            if (len < 8 || p + len > rec0.size) break
            val body = String(rec0.copyOfRange(p + 8, p + len), charset).trim()
            when (kind) {
                100 -> if (result["author"].isNullOrBlank()) result["author"] = body
                503 -> if (result["title"].isNullOrBlank()) result["title"] = body
            }
            p += len; seen++
        }
        return result
    }

    /** 按 pagebreak / 标题切章；无显式分页时按长度兜底，避免单章 300 万字。 */
    private fun splitChapters(html: String): List<Pair<String, String>> {
        val cleaned = html
            .replace(Regex("<script[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<style[\\s\\S]*?</style>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<mbp:pagebreak\\s*/?>", RegexOption.IGNORE_CASE), "\u0000PB\u0000")
            .replace(Regex("<(h[1-3])[^>]*>([\\s\\S]*?)</\\1>", RegexOption.IGNORE_CASE),
                "\u0000PB\u0000$2\n")
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("</(p|div|blockquote|li)>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), "")
            .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
            .replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex("\n{3,}"), "\n\n")

        val parts = cleaned.split("\u0000PB\u0000").map { it.trim() }.filter { it.isNotBlank() }
        if (parts.isNotEmpty() && parts.size <= 2000) {
            return parts.mapIndexed { i, body ->
                val head = body.lineSequence().firstOrNull()?.trim().orEmpty()
                val title = if (head.length in 2..40 && !head.endsWith("。")) head
                else "第 ${i + 1} 节"
                title to body
            }
        }
        // 无分页标记：按 8000 字切成可管理的章，保证 TXT 分页链路不会卡死
        return cleaned.chunked(8000).mapIndexed { i, s -> "第 ${i + 1} 节" to s }
    }

    private fun ascii(b: ByteArray, off: Int, len: Int): String {
        if (off + len > b.size) return ""
        return String(b.copyOfRange(off, off + len), Charsets.US_ASCII)
    }
    private fun u16(b: ByteArray, o: Int): Int =
        if (o + 2 > b.size) 0 else ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)
    private fun u32(b: ByteArray, o: Int): Long =
        if (o + 4 > b.size) 0L else
            ((b[o].toLong() and 0xFF) shl 24) or ((b[o + 1].toLong() and 0xFF) shl 16) or
                ((b[o + 2].toLong() and 0xFF) shl 8) or (b[o + 3].toLong() and 0xFF)
    private fun slice(b: ByteArray, s: Int, e: Int): ByteArray {
        val a = s.coerceIn(0, b.size)
        val z = e.coerceIn(a, b.size)
        return if (z <= a) ByteArray(0) else b.copyOfRange(a, z)
    }
}
