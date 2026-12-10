package com.yuanbao.reader.format

enum class Format { TXT, EPUB, PDF, CBZ, UNKNOWN }

object FormatDetector {
    fun of(name: String, head: ByteArray? = null): Format {
        val n = name.substringAfterLast('/').lowercase()
        return when {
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

    fun extension(f: Format): String = when (f) {
        Format.EPUB -> "epub"
        Format.PDF -> "pdf"
        Format.CBZ -> "cbz"
        Format.TXT -> "txt"
        Format.UNKNOWN -> "bin"
    }
}
