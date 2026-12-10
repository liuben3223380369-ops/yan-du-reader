package com.yuanbao.reader.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.yuanbao.reader.MainActivity
import com.yuanbao.reader.R
import com.yuanbao.reader.store.Store
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 桌面小组件：今日阅读分钟、在读书名、最近笔记数，点击回书架。 */
class ReadingWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val store = Store(context)
        val stats = store.stats()
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        val minutes = stats.dayMinutes[day] ?: 0
        val last = store.books().maxByOrNull { it.lastReadAt }
        val noteCount = store.notes().size

        appWidgetIds.forEach { id ->
            val v = RemoteViews(context.packageName, R.layout.widget_reading)
            v.setTextViewText(R.id.widget_minutes, "$minutes")
            v.setTextViewText(R.id.widget_book, last?.name?.take(12) ?: "书架空空")
            v.setTextViewText(R.id.widget_notes, "$noteCount 条笔记")
            val intent = Intent(context, MainActivity::class.java)
            val pi = PendingIntent.getActivity(
                context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            v.setOnClickPendingIntent(R.id.widget_root, pi)
            appWidgetManager.updateAppWidget(id, v)
        }
    }
}
