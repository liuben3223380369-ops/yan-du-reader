package com.yuanbao.reader.format

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint

/**
 * 扫描 PDF / 图片页的显示增强（纯 Bitmap 处理，不需要 OCR 模型）。
 *
 * 覆盖：自动裁白边、灰度化、对比度拉伸、锐化近似（对比度增强）、页面旋转、双页拼接。
 * 明确不做：版面分析（哪块是标题/正文/表格）与 OCR 文字识别——那需要文档布局模型与
 * 识别模型，不是本地位图处理能等价替代的，README 里单独列为缺口。
 */
data class EnhanceOptions(
    val autoCrop: Boolean = false,
    val grayscale: Boolean = false,
    val contrast: Boolean = false,
    val rotateDeg: Int = 0,
    val spread: Boolean = false
) {
    fun isIdentity() = !autoCrop && !grayscale && !contrast && rotateDeg == 0 && !spread
}

object PdfEnhancer {

    fun process(src: Bitmap, o: EnhanceOptions): Bitmap {
        if (o.isIdentity()) return src
        var b = src
        if (o.autoCrop) b = cropWhite(b)
        if (o.rotateDeg % 360 != 0) b = rotate(b, o.rotateDeg)
        if (o.contrast || o.grayscale) b = tone(b, o.grayscale, o.contrast)
        return b
    }

    /** 按行/列统计暗像素比例，裁掉扫描件四周的白边；留 6px 呼吸。 */
    private fun cropWhite(src: Bitmap): Bitmap {
        val w = src.width; val h = src.height
        if (w < 64 || h < 64) return src
        val step = maxOf(1, minOf(w, h) / 360)
        val row = IntArray(w)
        val darkCols = IntArray(w)
        var top = 0; var bottom = h - 1
        var first = true
        var y = 0
        var darkRows = 0
        val rowDark = BooleanArray((h + step - 1) / step + 1)
        var ri = 0
        while (y < h) {
            src.getPixels(row, 0, w, 0, y, w, 1)
            var dark = 0
            var x = 0
            while (x < w) {
                val c = row[x]
                val lum = ((c shr 16 and 0xFF) * 299 +
                    (c shr 8 and 0xFF) * 587 + (c and 0xFF) * 114) / 1000
                if (lum < 232) {
                    dark++
                    if (x % step == 0) darkCols[x]++
                }
                x += step
            }
            val ratio = dark.toFloat() / (w / step + 1)
            val has = ratio > 0.004f
            rowDark[ri++] = has
            if (has) {
                if (first) { top = y; first = false }
                bottom = y
                darkRows++
            }
            y += step
        }
        if (darkRows == 0) return src
        var left = 0; var right = w - 1
        val colThreshold = (darkRows * 0.02f).coerceAtLeast(1f)
        var x0 = 0
        while (x0 < w && darkCols[x0] < colThreshold) x0 += step
        var x1 = w - 1
        while (x1 > 0 && darkCols.getOrElse(x1) { 0 } < colThreshold) x1 -= step
        if (x0 < x1) { left = x0; right = x1 }
        val l = (left - 6).coerceAtLeast(0)
        val t = (top - 6).coerceAtLeast(0)
        val rw = (right - left + 13).coerceIn(32, w - l)
        val rh = (bottom - top + 13).coerceIn(32, h - t)
        return try { Bitmap.createBitmap(src, l, t, rw, rh) } catch (e: Exception) { src }
    }

    /** 灰度 + 直方图拉伸：用采样估计 2%/98% 分位，避免个别噪点把动态范围拉爆。 */
    private fun tone(src: Bitmap, gray: Boolean, stretch: Boolean): Bitmap {
        val w = src.width; val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        var lo = 0; var hi = 255
        if (stretch) {
            val samples = ArrayList<Int>(4096)
            var i = 0
            val step = maxOf(1, (w * h) / 4096)
            while (i < pixels.size) {
                val c = pixels[i]
                samples.add(((c shr 16 and 0xFF) * 299 +
                    (c shr 8 and 0xFF) * 587 + (c and 0xFF) * 114) / 1000)
                i += step
            }
            samples.sort()
            if (samples.size > 20) {
                lo = samples[(samples.size * 0.02).toInt()].coerceIn(0, 120)
                hi = samples[(samples.size * 0.98).toInt()].coerceIn(lo + 40, 255)
            }
        }
        val s = if (stretch) (255f / (hi - lo).coerceAtLeast(1)).coerceIn(1f, 2.2f) else 1f
        val off = -lo * s
        val m = if (gray) floatArrayOf(
            s * 0.299f, s * 0.587f, s * 0.114f, 0f, off,
            s * 0.299f, s * 0.587f, s * 0.114f, 0f, off,
            s * 0.299f, s * 0.587f, s * 0.114f, 0f, off,
            0f, 0f, 0f, 1f, 0f
        ) else floatArrayOf(
            s, 0f, 0f, 0f, off,
            0f, s, 0f, 0f, off,
            0f, 0f, s, 0f, off,
            0f, 0f, 0f, 1f, 0f
        )
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix(m))
        }
        Canvas(out).drawBitmap(src, 0f, 0f, p)
        return out
    }

    private fun rotate(src: Bitmap, deg: Int): Bitmap = try {
        val m = Matrix().apply { postRotate(deg.toFloat()) }
        Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    } catch (e: Exception) { src }

    /** 双页拼接：把左右两页缩到同高后横向并排，适合扫描版图书的跨页阅读。 */
    fun spread(a: Bitmap?, b: Bitmap?): Bitmap? {
        if (a == null && b == null) return null
        if (a == null) return b
        if (b == null) return a
        val h = minOf(a.height, b.height).coerceAtLeast(1)
        val wa = (a.width.toFloat() * h / a.height).toInt().coerceAtLeast(1)
        val wb = (b.width.toFloat() * h / b.height).toInt().coerceAtLeast(1)
        val out = Bitmap.createBitmap(wa + wb + 12, h, Bitmap.Config.ARGB_8888)
        out.eraseColor(0xFFF2EFE9.toInt())
        val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        c.drawBitmap(Bitmap.createScaledBitmap(a, wa, h, true), 0f, 0f, p)
        c.drawBitmap(Bitmap.createScaledBitmap(b, wb, h, true), (wa + 12).toFloat(), 0f, p)
        return out
    }
}
