package com.yuanbao.reader.format

import android.content.Context
import android.net.Uri
import com.yuanbao.reader.cache.CacheManager
import com.yuanbao.reader.content.ContentPipeline
import com.yuanbao.reader.model.Book
import com.yuanbao.reader.model.Chapter
import com.yuanbao.reader.model.Codec
import com.yuanbao.reader.store.Store
import java.io.File
import java.util.UUID

data class ImportResult(val book: Book, val message: String)

/**
 * 统一导入编排：TXT / EPUB / PDF / CBZ 一条入口。
 * 书籍文件复制到私有目录，正文与插图落缓存，离线可读；不修改用户原文件。
 */
class BookImporter(private val ctx: Context, private val store: Store) {

    private val booksDir = File(ctx.filesDir, "books").apply { mkdirs() }
    private val mediaRoot = File(ctx.filesDir, "media").apply { mkdirs() }
    private val cache = CacheManager(ctx)

    fun import(uri: Uri, displayName: String): ImportResult {
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("无法读取文件")
        return importBytes(bytes, displayName.ifBlank { uri.lastPathSegment ?: "" })
    }

    /** 网络下载（OPDS 公版目录）直接入库，不绕 ContentProvider。 */
    fun importBytes(bytes: ByteArray, displayName: String): ImportResult {
        if (bytes.isEmpty()) throw IllegalStateException("下载内容为空")
        // 完整版本：使用者自己持有的加密容器，口令由自有凭证库提供，解包后走同一格式识别。
        if (DrmEnvelope.isEnvelope(bytes)) {
            val vault = try { com.yuanbao.reader.core.CredentialVault(ctx) } catch (e: Exception) { null }
            val pw = DrmEnvelope.passwordFor(vault, displayName)
                ?: throw IllegalStateException("这是加密容器，请先在「我的 → 自有凭证」录入该文件的口令")
            val plain = DrmEnvelope.unwrap(bytes, pw)
                ?: throw IllegalStateException("口令不匹配或容器头部损坏")
            return importBytes(plain, displayName.removeSuffix(".ydenc"))
        }
        // 取 80 字节：PalmDB 的 type/creator 位于 offset 60/64
        val head = bytes.copyOfRange(0, minOf(80, bytes.size))
        val epubHint = if (isZip(head)) hasEpubMimetype(bytes) else false
        val format = FormatDetector.of(displayName, head, epubHint)
        val id = UUID.randomUUID().toString()
        val ext = FormatDetector.extension(format)
        val file = File(booksDir, "$id.$ext")
        file.writeBytes(bytes)

        return when (format) {
            Format.EPUB -> importEpub(file, id, displayName)
            Format.PDF -> importPdf(file, id, displayName)
            Format.CBZ -> importCbz(file, id, displayName)
            Format.MOBI -> importMobi(file, id, displayName)
            else -> importText(file, bytes, id, displayName)
        }
    }

    private fun isZip(h: ByteArray): Boolean = h.size >= 4 &&
        h[0] == 0x50.toByte() && h[1] == 0x4B.toByte()

    /** 读 zip 第一个条目：EPUB 规范要求首条目为无压缩的 mimetype。 */
    private fun hasEpubMimetype(b: ByteArray): Boolean = try {
        java.util.zip.ZipInputStream(b.inputStream()).use { z ->
            val e = z.nextEntry
            e != null && e.name == "mimetype" &&
                String(z.readBytes(), Charsets.US_ASCII).trim() == "application/epub+zip"
        }
    } catch (ex: Exception) { false }

    private fun nameOf(displayName: String, fallback: String): String {
        val n = displayName.substringAfterLast('/').substringBeforeLast('.').trim()
        return n.ifBlank { fallback }
    }

    private fun importText(file: File, bytes: ByteArray, id: String, dn: String): ImportResult {
        val text = ContentPipeline.decode(bytes)
        val chapters = ContentPipeline.smartChapters(text)
        val book = Book(
            id = id, name = nameOf(dn, file.nameWithoutExtension),
            author = "本地导入", origin = "local", chapterCount = chapters.size,
            format = "txt", filePath = file.absolutePath
        )
        val list = store.books().toMutableList()
        list.add(book); store.saveBooks(list)
        store.saveChapters(id, chapters.mapIndexed { i, (title, _) ->
            Chapter(id, i, title, "local://$id/$i", Codec.fingerprint(title))
        })
        cache.putBatch(id, chapters.mapIndexed { i, (_, body) -> i to body })
        return ImportResult(book, "已导入《${book.name}》，共 ${chapters.size} 章")
    }

    private fun importEpub(file: File, id: String, dn: String): ImportResult {
        val media = File(mediaRoot, id)
        val epub = EpubParser.parse(file, media)
        val chapters = epub.chapters
        val format = if (epub.fixedLayout) "epub-fx" else "epub"
        val book = Book(
            id = id, name = epub.title.ifBlank { nameOf(dn, file.nameWithoutExtension) },
            author = epub.author.ifBlank { "未知" }, cover = epub.coverPath ?: "",
            origin = "local", chapterCount = chapters.size,
            format = format, filePath = file.absolutePath
        )
        // CSS 子集映射为「单本排版覆盖」，不污染全局默认；用户可在阅读页改回
        if (epub.styleHint != null && !epub.styleHint.isEmpty()) {
            store.saveBookConfig(id, EpubStyleHint.apply(store.readConfig(), epub.styleHint))
        }
        val list = store.books().toMutableList()
        list.add(book); store.saveBooks(list)
        store.saveChapters(id, chapters.mapIndexed { i, c ->
            val url = if (c.fixedPage != null) "fx://${c.fixedPage}" else "epub://$id/$i"
            Chapter(id, i, c.title, url, Codec.fingerprint(c.title))
        })
        cache.putBatch(id, chapters.mapIndexed { i, c -> i to c.text })
        val imgCount = chapters.sumOf { it.images.size }
        val suffix = when {
            epub.fixedLayout -> " · 固定版式整页渲染"
            epub.styleHint != null -> " · 已套用 CSS 排版建议"
            else -> ""
        }
        return ImportResult(book,
            "已导入 EPUB《${book.name}》，${chapters.size} 章 / $imgCount 幅插图$suffix")
    }

    private fun importPdf(file: File, id: String, dn: String): ImportResult {
        val pdf = PdfBook.open(ctx, file)
        val count = pdf?.pageCount ?: 0
        pdf?.close()
        if (count == 0) throw IllegalStateException("PDF 无法打开或没有页面")
        val book = Book(
            id = id, name = nameOf(dn, file.nameWithoutExtension), author = "PDF 文档",
            origin = "local", chapterCount = count, format = "pdf", filePath = file.absolutePath
        )
        val list = store.books().toMutableList()
        list.add(book); store.saveBooks(list)
        store.saveChapters(id, (0 until count).map { i ->
            Chapter(id, i, "第 ${i + 1} 页", "pdf://$id/$i", "pdf-$i")
        })
        return ImportResult(book, "已导入 PDF《${book.name}》，共 $count 页")
    }

    private fun importCbz(file: File, id: String, dn: String): ImportResult {
        val cbz = CbzBook(file)
        val count = cbz.pages().size
        if (count == 0) throw IllegalStateException("CBZ 中没有找到图片页")
        val book = Book(
            id = id, name = nameOf(dn, file.nameWithoutExtension), author = "漫画",
            origin = "local", chapterCount = count, format = "cbz", filePath = file.absolutePath
        )
        val list = store.books().toMutableList()
        list.add(book); store.saveBooks(list)
        store.saveChapters(id, (0 until count).map { i ->
            Chapter(id, i, "第 ${i + 1} 页", "cbz://$id/$i", "cbz-$i")
        })
        return ImportResult(book, "已导入漫画《${book.name}》，共 $count 页")
    }

    private fun importMobi(file: File, id: String, dn: String): ImportResult {
        val mobi = MobiParser.parse(file)   // DRM / HUFF 会抛可读异常，由上层转成用户消息
        val book = Book(
            id = id, name = mobi.title.ifBlank { nameOf(dn, file.nameWithoutExtension) },
            author = mobi.author, origin = "local", chapterCount = mobi.chapters.size,
            format = "mobi", filePath = file.absolutePath
        )
        val list = store.books().toMutableList()
        list.add(book); store.saveBooks(list)
        store.saveChapters(id, mobi.chapters.mapIndexed { i, (title, _) ->
            Chapter(id, i, title, "mobi://$id/$i", Codec.fingerprint(title))
        })
        cache.putBatch(id, mobi.chapters.mapIndexed { i, (_, body) -> i to body })
        return ImportResult(book,
            "已导入 MOBI《${book.name}》，${mobi.chapters.size} 章 · ${mobi.encoding}${mobi.warning?.let { " · $it" } ?: ""}")
    }

    fun mediaDir(bookId: String) = File(mediaRoot, bookId)
}
