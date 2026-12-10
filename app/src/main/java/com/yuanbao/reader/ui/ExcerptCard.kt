package com.yuanbao.reader.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.yuanbao.reader.store.Store
import java.io.File

/** 书摘卡：把划线与笔记渲染成 1080×1440 的可分享图片，纯 Canvas 自绘，零依赖。 */
object ExcerptCard {

    fun render(store: Store, bookName: String, quote: String, note: String, out: File): Boolean = try {
        val w = 1080
        val h = 1440
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.parseColor("#FAF6F2"))

        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2B2622") }
        val accent = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#8C5B3F") }
        val subtle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#9C8F84") }

        // 细边框
        c.drawRect(56f, 56f, (w - 56).toFloat(), (h - 56).toFloat(),
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#E7DED6"); style = Paint.Style.STROKE; strokeWidth = 3f
            })

        val title = Paint(ink).apply { textSize = 44f; isFakeBoldText = true }
        c.drawText("砚 读 · 书 摘", 100f, 150f, title)
        c.drawLine(100f, 178f, 420f, 178f, accent.apply { strokeWidth = 3f })

        val quotePaint = Paint(ink).apply { textSize = 52f }
        val maxW = (w - 200).toFloat()
        var y = 280f
        for (line in wrap(quote.trim().take(320), quotePaint, maxW)) {
            c.drawText(line, 100f, y, quotePaint)
            y += 82f
            if (y > 980f) break
        }

        if (note.isNotBlank()) {
            y += 30f
            c.drawLine(100f, y, 300f, y, accent)
            y += 66f
            val notePaint = Paint(subtle).apply { textSize = 38f }
            for (line in wrap(note.trim().take(200), notePaint, maxW)) {
                c.drawText(line, 100f, y, notePaint)
                y += 58f
                if (y > h - 260f) break
            }
        }

        // 底部印章与书名
        val seal = Paint(accent).apply { style = Paint.Style.FILL }
        c.drawRect(100f, (h - 220).toFloat(), 164f, (h - 156).toFloat(), seal)
        c.drawText("砚", 110f, (h - 172).toFloat(), Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = 40f
        })
        c.drawText(bookName.take(18), 190f, (h - 178).toFloat(),
            Paint(ink).apply { textSize = 34f })
        c.drawText("读于 ${java.text.SimpleDateFormat("yyyy.MM.dd", java.util.Locale.getDefault())
            .format(java.util.Date())}", 100f, (h - 105).toFloat(),
            Paint(subtle).apply { textSize = 28f })

        out.parentFile?.mkdirs()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out.outputStream())
        bmp.recycle()
        true
    } catch (e: Exception) { false }

    private fun wrap(text: String, paint: Paint, maxW: Float): List<String> {
        val out = mutableListOf<String>()
        val measured = FloatArray(1)
        var rest = text.replace("\n", " ")
        while (rest.isNotEmpty()) {
            val n = paint.breakText(rest, true, maxW, measured).coerceAtLeast(1)
            val cut = n.coerceAtMost(rest.length)
            out.add(rest.substring(0, cut))
            rest = rest.substring(cut)
            if (out.size > 14) break
        }
        return out
    }
}
