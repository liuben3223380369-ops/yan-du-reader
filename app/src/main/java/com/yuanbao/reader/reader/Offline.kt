package com.yuanbao.reader.reader

import com.yuanbao.reader.cache.CacheManager
import com.yuanbao.reader.model.Book
import com.yuanbao.reader.model.Chapter
import com.yuanbao.reader.source.SourceEngine
import com.yuanbao.reader.store.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 整书预取与断点续传：只补缺失章节，逐章落缓存，可随时中断后继续。 */
class Prefetcher(
    private val store: Store,
    private val engine: SourceEngine,
    private val cache: CacheManager
) {
    suspend fun prefetch(
        book: Book,
        chapters: List<Chapter>,
        ahead: Int = 3,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Int = withContext(Dispatchers.IO) {
        val source = store.sources().firstOrNull { it.id == book.sourceId }
        val rules = store.rules()
        val missing = chapters.filter { !cache.has(book.id, it.index) }
        var done = 0
        for (ch in missing) {
            val text = try {
                engine.content(ch, source, rules)
            } catch (e: Exception) { "" }
            if (text.isNotBlank()) { cache.put(book.id, ch.index, text); done++ }
            onProgress(done, missing.size)
        }
        done
    }
}

/** 离线导出：把已缓存正文导出为 TXT 或标准 EPUB（不含 DRM，仅导出用户自有内容）。 */
object Exporter {
    suspend fun export(
        out: File,
        book: Book,
        chapters: List<Chapter>,
        cache: CacheManager,
        format: String = "txt"
    ): Boolean = withContext(Dispatchers.IO) {
        val texts = chapters.map { cache.get(book.id, it.index) ?: "" }
        if (format == "epub") writeEpub(out, book, chapters, texts) else {
            try {
                out.writeText(buildString {
                    append(book.name).append("\n").append(book.author).append("\n\n")
                    chapters.forEachIndexed { i, c ->
                        append(c.title).append("\n\n")
                        append(texts[i].replace("\u0000IMG:[^\u0000]*\u0000".toRegex(), "[插图]"))
                        append("\n\n")
                    }
                })
                true
            } catch (e: Exception) { false }
        }
    }

    private fun esc(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun writeEpub(
        out: File, book: Book, chapters: List<Chapter>, texts: List<String>
    ): Boolean = try {
        ZipOutputStream(out.outputStream()).use { z ->
            fun put(path: String, content: String) {
                z.putNextEntry(ZipEntry(path))
                z.write(content.toByteArray(Charsets.UTF_8))
                z.closeEntry()
            }
            put("mimetype", "application/epub+zip")
            put("META-INF/container.xml",
                "<?xml version=\"1.0\"?><container version=\"1.0\" " +
                    "xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\">" +
                    "<rootfiles><rootfile full-path=\"OEBPS/content.opf\" " +
                    "media-type=\"application/oebps-package+xml\"/></rootfiles></container>")
            val manifest = chapters.indices.joinToString("") { i ->
                "<item id=\"c$i\" href=\"c$i.xhtml\" media-type=\"application/xhtml+xml\"/>"
            }
            val spine = chapters.indices.joinToString("") { i -> "<itemref idref=\"c$i\"/>" }
            put("OEBPS/content.opf",
                "<?xml version=\"1.0\"?><package xmlns=\"http://www.idpf.org/2007/opf\" " +
                    "version=\"2.0\" unique-identifier=\"id\"><metadata " +
                    "xmlns:dc=\"http://purl.org/dc/elements/1.1/\">" +
                    "<dc:title>${esc(book.name)}</dc:title><dc:creator>${esc(book.author)}</dc:creator>" +
                    "<dc:language>zh-CN</dc:language><dc:identifier id=\"id\">${esc(book.id)}</dc:identifier>" +
                    "</metadata><manifest>$manifest<item id=\"ncx\" href=\"toc.ncx\" " +
                    "media-type=\"application/x-dtbncx+xml\"/></manifest><spine toc=\"ncx\">$spine</spine></package>")
            val navPoints = chapters.indices.joinToString("") { i ->
                "<navPoint id=\"n$i\" playOrder=\"${i + 1}\"><navLabel><text>${esc(chapters[i].title)}</text>" +
                    "</navLabel><content src=\"c$i.xhtml\"/></navPoint>"
            }
            put("OEBPS/toc.ncx",
                "<?xml version=\"1.0\"?><ncx xmlns=\"http://www.daisy.org/z3986/2005/ncx/\" version=\"2005-1\">" +
                    "<head><meta name=\"dtb:uid\" content=\"${esc(book.id)}\"/></head>" +
                    "<docTitle><text>${esc(book.name)}</text></docTitle><navMap>$navPoints</navMap></ncx>")
            chapters.forEachIndexed { i, c ->
                val paras = texts[i].split(Regex("\n+")).filter { it.isNotBlank() }
                    .joinToString("") { "<p>${esc(it.trim())}</p>" }
                put("OEBPS/c$i.xhtml",
                    "<?xml version=\"1.0\" encoding=\"utf-8\"?><html xmlns=\"http://www.w3.org/1999/xhtml\">" +
                        "<head><title>${esc(c.title)}</title></head><body><h2>${esc(c.title)}</h2>$paras</body></html>")
            }
        }
        true
    } catch (e: Exception) { false }
}
