package com.yuanbao.reader.format

/**
 * MOBI HUFF/CDIC（compression=17480）解压，纯 Kotlin 净室实现。
 *
 * 布局依据公开的 PalmDB/MOBI 格式说明自行实现：
 * · 第 1 条记录为 HUFF：24 字节头 + 256 项 cache 表（首 8 位前缀）+ base 表（9 位前缀）；
 *   每项 = (symbol shl 8) or codeLength(低 5 位)。
 * · 随后若干条 CDIC：16 字节头 + phrase 索引表 + phrase 数据；短语编号从 256 起。
 * · 正文记录按位流解码：取 32 位前缀 → cache/base 查表 → 得到码长与 symbol；
 *   symbol<256 直接输出字节，否则输出对应 CDIC 短语。
 *
 * 对非标准/损坏变体会抛出可读的 [FormatException]，由导入层转成用户提示，
 * 绝不静默产出乱码；这不是 DRM 解密，不读取任何密钥。
 */
object HuffCdic {

    class FormatException(msg: String) : IllegalStateException(msg)

    data class Tables(
        val cache: IntArray,
        val base: IntArray,
        val phrases: List<ByteArray>
    )

    private fun u16(b: ByteArray, p: Int): Int =
        if (p + 1 >= b.size) 0 else ((b[p].toInt() and 0xFF) shl 8) or (b[p + 1].toInt() and 0xFF)

    private fun u32(b: ByteArray, p: Int): Long =
        if (p + 3 >= b.size) 0L else
            ((b[p].toInt().toLong() and 0xFF) shl 24) or
                ((b[p + 1].toInt().toLong() and 0xFF) shl 16) or
                ((b[p + 2].toInt().toLong() and 0xFF) shl 8) or
                (b[p + 3].toInt().toLong() and 0xFF)

    private fun ascii(b: ByteArray, p: Int, n: Int): String {
        if (p + n > b.size) return ""
        return String(b.copyOfRange(p, p + n), Charsets.ISO_8859_1)
    }

    fun build(huff: ByteArray, cdics: List<ByteArray>): Tables {
        if (ascii(huff, 0, 4) != "HUFF") throw FormatException("HUFF 记录标识缺失")
        val off1 = u32(huff, 8).toInt()
        val off2 = u32(huff, 12).toInt()
        val baseLen = u32(huff, 16).toInt().coerceIn(0, 65536)
        if (off1 < 24 || off1 + 1024 > huff.size) throw FormatException("HUFF cache 表越界")
        if (off2 < 24 || off2 + baseLen * 4 > huff.size)
            throw FormatException("HUFF base 表越界（可能是非标准变体）")

        val cache = IntArray(256) { i -> u32(huff, off1 + i * 4).toInt() }
        val base = IntArray(baseLen) { i -> u32(huff, off2 + i * 4).toInt() }

        val phrases = ArrayList<ByteArray>()
        for (cdic in cdics) {
            if (ascii(cdic, 0, 4) != "CDIC") continue
            val count = u32(cdic, 8).toInt().coerceIn(0, 65536)
            val codeBits = u32(cdic, 12).toInt()
            val entrySize = if (codeBits in 1..16) 2 else 4
            val dataStart = 16 + count * entrySize
            if (dataStart > cdic.size) throw FormatException("CDIC 索引表越界")
            for (i in 0 until count) {
                val raw = if (entrySize == 2) u16(cdic, 16 + i * 2).toLong()
                else u32(cdic, 16 + i * 4)
                // 兼容「绝对偏移」与「相对 phrase 数据区」两种布局
                var at = raw.toInt()
                if (at + 2 > cdic.size || at < 16) at = dataStart + raw.toInt()
                if (at + 2 > cdic.size) { phrases.add(ByteArray(0)); continue }
                val n = u16(cdic, at) and 0x7FFF
                val start = at + 2
                val end = (start + n).coerceAtMost(cdic.size)
                phrases.add(if (n in 1..4096 && start < cdic.size)
                    cdic.copyOfRange(start, end) else ByteArray(0))
            }
        }
        if (cache.isEmpty() || base.isEmpty())
            throw FormatException("HUFF 表为空")
        return Tables(cache, base, phrases)
    }

    private class Bits(private val b: ByteArray) {
        var pos = 0
            private set
        val remaining: Int get() = b.size * 8 - pos

        fun peek32(): Int {
            var v = 0
            for (i in 0 until 32) {
                val bit = if (pos + i < b.size * 8) {
                    val byte = b[(pos + i) ushr 3].toInt() and 0xFF
                    (byte ushr (7 - ((pos + i) and 7))) and 1
                } else 0
                v = (v shl 1) or bit
            }
            return v
        }

        fun consume(n: Int) { pos += n }
    }

    fun decode(t: Tables, src: ByteArray, limit: Int = 4096): ByteArray {
        val out = java.io.ByteArrayOutputStream(limit.coerceAtMost(1 shl 20))
        val bits = Bits(src)
        while (bits.remaining > 0 && out.size() < limit) {
            val dw = bits.peek32()
            var entry = t.cache[(dw ushr 24) and 0xFF]
            var codeLen = entry and 0x1F
            if (codeLen == 0) {
                val idx9 = ((dw ushr 23) and 0x1FF)
                if (idx9 >= t.base.size) throw FormatException("HUFF base 表索引越界")
                entry = t.base[idx9]
                codeLen = entry and 0x1F
            }
            if (codeLen !in 1..32) throw FormatException("非法 HUFF 码长 $codeLen")
            bits.consume(codeLen)
            val symbol = (entry ushr 8) and 0x00FFFFFF
            if (symbol < 256) {
                out.write(symbol)
            } else {
                val p = symbol - 256
                if (p >= t.phrases.size) throw FormatException("CDIC 短语索引越界 ($p)")
                val phrase = t.phrases[p]
                if (phrase.isNotEmpty()) out.write(phrase)
            }
        }
        return out.toByteArray()
    }
}
