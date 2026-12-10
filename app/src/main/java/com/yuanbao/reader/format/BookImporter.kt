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
        val head = bytes.copyOfRange(0, minOf(8, bytes.size))
        val format = FormatDetector.of(displayName.ifBlank { uri.lastPathSegment ?: "" }, head)
        val id = UUID.randomUUID().toString()
        val ext = FormatDetector.extension(format)
        val file = File(booksDir, "$id.$ext")
        file.writeBytes(bytes)

        return when (format) {
            Format.EPUB -> importEpub(file, id, displayName)
            Format.PDF -> importPdf(file, id, displayName)
            Format.CBZ -> importCbz(file, id, displayName)
            else -> importText(file, bytes, id, displayName)
        }
    }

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
        val book = Book(
            id = id, name = epub.title.ifBlank { nameOf(dn, file.nameWithoutExtension) },
            author = epub.author.ifBlank { "未知" }, cover = epub.coverPath ?: "",
            origin = "local", chapterCount = chapters.size,
            format = "epub", filePath = file.absolutePath
        )
        val list = store.books().toMutableList()
        list.add(book); store.saveBooks(list)
        store.saveChapters(id, chapters.mapIndexed { i, c ->
            Chapter(id, i, c.title, "epub://$id/$i", Codec.fingerprint(c.title))
        })
        cache.putBatch(id, chapters.mapIndexed { i, c -> i to c.text })
        val imgCount = chapters.sumOf { it.images.size }
        return ImportResult(book, "已导入 EPUB《${book.name}》，${chapters.size} 章 / $imgCount 幅插图")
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

    fun mediaDir(bookId: String) = File(mediaRoot, bookId)
}
