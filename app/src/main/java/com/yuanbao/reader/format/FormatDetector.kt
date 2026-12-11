package com.yuanbao.reader.format

enum class Format { TXT, EPUB, PDF, CBZ, MOBI, UNKNOWN }

object FormatDetector {
    fun of(name: String, head: ByteArray? = null): Format {
        val n = name.substringAfterLast('/').lowercase()
        return when {
            n.endsWith(".mobi") || n.endsWith(".azw") ||
                n.endsWith(".azw3") || n.endsWith(".prc") || isMobi(head) -> Format.MOBI
            n.endsWith(".epub") -> Format.EPUB
            n.endsWith(".pdf") || isPdf(head) -> Format.PDF
            n.endsWith(".cbz") || n.endsWith(".zip") -> Format.CBZ
            n.endsWith(".txt") || n.endsWith(".text") || n.endsWith(".md") -> Format.TXT
            isZip(head) -> Format.CBZ
            else -> Format.TXT
        }
    }

    private fun isPdf(h: ByteArray?): Boolean =
        h != null && h.size >= 5 && h[0] == 0x25.toByte() && h[1] == 0x50.toByte() &&
            h[2] == 0x44.toByte() && h[3] == 0x46.toByte() && h[4] == 0x2D.toByte()

    private fun isZip(h: ByteArray?): Boolean =
        h != null && h.size >= 4 && h[0] == 0x50.toByte() && h[1] == 0x4B.toByte()

    /** PalmDB header 的 type/creator 在 offset 60/64，识别不依赖扩展名。 */
    private fun isMobi(h: ByteArray?): Boolean = h != null && h.size >= 68 &&
        String(h.copyOfRange(60, 64), Charsets.US_ASCII) == "BOOK" &&
        String(h.copyOfRange(64, 68), Charsets.US_ASCII) == "MOBI"

    fun extension(f: Format): String = when (f) {
        Format.EPUB -> "epub"
        Format.PDF -> "pdf"
        Format.CBZ -> "cbz"
        Format.MOBI -> "mobi"
        Format.TXT -> "txt"
        Format.UNKNOWN -> "bin"
    }
}
