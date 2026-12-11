package com.yuanbao.reader.format

enum class Format { TXT, EPUB, PDF, CBZ, MOBI, UNKNOWN }

object FormatDetector {
    /**
     * v4.2：内容优先于文件名。之前扩展名写在 when 最前面，
     * 一个改名成 .txt 的 PDF 会被当纯文本导入 → 乱码。现在 magic bytes 优先，
     * zip 类再靠容器内 mimetype 区分 EPUB / CBZ（两者都是 PK）。
     * @param zipIsEpub 调用方读到的 zip 首条目 mimetype 是否为 application/epub+zip
     */
    fun of(name: String, head: ByteArray? = null, zipIsEpub: Boolean = false): Format {
        val n = name.substringAfterLast('/').lowercase()
        // 1) 魔数优先，不受文件名误导
        if (isMobi(head)) return Format.MOBI
        if (isPdf(head)) return Format.PDF
        if (isZip(head)) {
            if (zipIsEpub) return Format.EPUB
            return when {
                n.endsWith(".cbz") -> Format.CBZ
                n.endsWith(".epub") -> Format.EPUB
                n.endsWith(".zip") -> Format.CBZ
                else -> Format.EPUB   // 未标扩展名的 zip，按可重排书处理更安全
            }
        }
        // 2) 无魔数时再用扩展名兜底（纯文本没有魔数）
        return when {
            n.endsWith(".mobi") || n.endsWith(".azw") ||
                n.endsWith(".azw3") || n.endsWith(".prc") -> Format.MOBI
            n.endsWith(".epub") -> Format.EPUB
            n.endsWith(".pdf") -> Format.PDF
            n.endsWith(".cbz") -> Format.CBZ
            n.endsWith(".txt") || n.endsWith(".text") || n.endsWith(".md") -> Format.TXT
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
