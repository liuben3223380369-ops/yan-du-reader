package com.yuanbao.reader.format

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File

/** PDF：使用系统 PdfRenderer，按页渲染为 Bitmap，不引入任何第三方渲染库。 */
class PdfBook private constructor(
    private val fd: ParcelFileDescriptor,
    private val renderer: PdfRenderer
) {
    val pageCount: Int get() = renderer.pageCount

    fun render(index: Int, targetWidth: Int): Bitmap? {
        if (index !in 0 until pageCount) return null
        return try {
            val page = renderer.openPage(index)
            try {
                val w = targetWidth.coerceIn(320, 2400)
                val h = (w.toFloat() * page.height / page.width.coerceAtLeast(1)).toInt()
                    .coerceIn(320, 3600)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(0xFFFFFFFF.toInt())
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bmp
            } finally { page.close() }
        } catch (e: Exception) { null }
    }

    fun close() {
        try { renderer.close() } catch (e: Exception) { }
        try { fd.close() } catch (e: Exception) { }
    }

    companion object {
        fun open(ctx: Context, file: File): PdfBook? = try {
            val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            PdfBook(fd, PdfRenderer(fd))
        } catch (e: Exception) { null }

        fun open(ctx: Context, uri: Uri): PdfBook? {
            return try {
                val pfd = ctx.contentResolver.openFileDescriptor(uri, "r") ?: return null
                PdfBook(pfd, PdfRenderer(pfd))
            } catch (e: Exception) { null }
        }
    }
}
