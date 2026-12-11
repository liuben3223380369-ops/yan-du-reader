@file:OptIn(ExperimentalMaterial3Api::class)

package com.yuanbao.reader.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuanbao.reader.source.DefaultSources

/**
 * 生成式首页布局（完整版本 · 2026 UI 方向）。
 *
 * 不是写死的 Bento 网格：按「此刻的真实状态」决定这一屏出现哪几张卡、什么顺序、
 * 什么标题。冷启动（0 源 / 0 书）给配置入口，有源无书给搜索入口，正在读给
 * 进度与统计，长时间未读给续读引导。状态变了布局跟着变，而不是永远同一套占位。
 */
data class HomeSlot(
    val id: String,
    val title: String,
    val detail: String,
    val target: Screen? = null
)

object AdaptiveHome {
    /** 按 yyyy-MM-dd 从今天逐日回溯的真实连续天数。 */
    fun streakOf(keys: Set<String>): Int {
        if (keys.isEmpty()) return 0
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
        val cal = java.util.Calendar.getInstance()
        fun has(c: java.util.Calendar) = keys.contains(fmt.format(c.time))
        if (!has(cal)) {
            cal.add(java.util.Calendar.DAY_OF_YEAR, -1)
            if (!has(cal)) return 0
        }
        var n = 0
        while (has(cal)) {
            n++
            cal.add(java.util.Calendar.DAY_OF_YEAR, -1)
            if (n > 3660) break
        }
        return n
    }

    fun plan(
        bookCount: Int,
        sourceCount: Int,
        todayMinutes: Int,
        streak: Int,
        hasRecent: Boolean
    ): List<HomeSlot> {
        val out = ArrayList<HomeSlot>()
        when {
            bookCount == 0 && sourceCount == 0 ->
                out += HomeSlot("setup", "开始使用", "内置订阅快照正在就绪，可去搜索页直接搜书", Screen.Search)
            bookCount == 0 ->
                out += HomeSlot("first", "书源已就绪 $sourceCount 个", "去搜一本书，或从分类页浏览全球公开书库", Screen.Search)
            hasRecent && todayMinutes > 0 ->
                out += HomeSlot("momentum", "今天已读 $todayMinutes 分钟", "连续阅读 $streak 天 · 继续从上次位置往下读", Screen.Bookshelf)
            hasRecent ->
                out += HomeSlot("resume", "接着上次读", "书架里 $bookCount 本 · 进度与笔记都在本机", Screen.Bookshelf)
            else ->
                out += HomeSlot("library", "书架 $bookCount 本", "去挑一本开始，统计与热力图会自己长出来", Screen.Bookshelf)
        }
        if (sourceCount > 0)
            out += HomeSlot("sources", "书源 $sourceCount 个", "搜索 / 发现 / 体检已可用，可随时重载或清空内置快照", Screen.Search)
        if (bookCount > 0)
            out += HomeSlot("stats", "阅读统计", "热力图、笔记、书签、连续天数", Screen.Stats)
        out += HomeSlot("catalogs", "全球公开书库", "40 家机构目录 + 任意自定义 OPDS / 网页书库", Screen.Category)
        return out
    }
}

@Composable
fun AdaptiveSection(
    slots: List<HomeSlot>,
    reduceMotion: Boolean,
    onNavigate: (Screen) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        slots.forEach { slot ->
            GlassCard(
                tint = MaterialTheme.colorScheme.primary,
                reduceMotion = reduceMotion,
                modifier = Modifier.clickable { slot.target?.let(onNavigate) }
            ) {
                Text(slot.title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(slot.detail, fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** 内置快照状态摘要，供设置/诊断页展示。 */
fun builtinSummary(store: com.yuanbao.reader.store.Store): String {
    val (builtin, total) = DefaultSources.stats(store)
    return "内置快照 $builtin 个源 / 本地共 $total 个源"
}
