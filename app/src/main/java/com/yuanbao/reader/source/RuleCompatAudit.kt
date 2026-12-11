package com.yuanbao.reader.source

import com.yuanbao.reader.model.BookSource
import com.yuanbao.reader.model.RuleSet

/**
 * 导入时的规则兼容预检（v4.5）。
 *
 * 用户反复遇到「导入了 382 个源但搜不到」——旧版只在搜索失败后给逐源诊断，
 * 且把「本地规则不支持」混在「请求失败」里。这里在**导入那一刻**就按规则文本
 * 静态分级，把能直解 / 要走脚本桥 / 需要登录态 / 不支持的量级直接写进导入报告。
 * 纯静态文本分类，纯静态文本分类，不联网、不执行脚本。
 */
enum class CompatLevel { NATIVE, BRIDGE, PARTIAL, UNSUPPORTED }

data class CompatStats(
    val native: Int = 0,
    val bridge: Int = 0,
    val partial: Int = 0,
    val unsupported: Int = 0,
    val hints: List<String> = emptyList()
) {
    fun summary(): String =
        "规则兼容预检：可直解 $native 条 · 走脚本桥 $bridge 条 · " +
            "需登录态/特殊运行时 $partial 条 · 无有效规则 $unsupported 条"
}

object RuleCompatAudit {

    private fun rulesOf(s: BookSource): String = buildString {
        fun add(r: RuleSet) {
            listOf(r.bookList, r.name, r.author, r.intro, r.coverUrl, r.kind,
                r.lastChapter, r.bookUrl, r.tocUrl, r.chapterList, r.chapterName,
                r.chapterUrl, r.nextTocUrl, r.content, r.replaceRegex,
                r.imageDecode, r.init).forEach { append(it).append('\n') }
        }
        add(s.search); add(s.info); add(s.toc); add(s.content)
        append(s.searchUrl).append('\n').append(s.headersJson)
    }

    fun auditOne(s: BookSource): Pair<CompatLevel, List<String>> {
        val t = rulesOf(s)
        val hints = mutableListOf<String>()
        val hasRule = listOf(s.search.bookList, s.search.name, s.toc.chapterList,
            s.content.content).any { it.isNotBlank() }
        if (!hasRule) return CompatLevel.UNSUPPORTED to listOf("无任何有效规则字段")

        val needsLogin = s.searchUrl.contains("login", true) ||
            t.contains("java.getCookie") || t.contains("java.startBrowser") ||
            t.contains("验证码") || t.contains("captcha", true)
        val specialRuntime = t.contains("aesBase64DecodeToString") ||
            t.contains("aesDecode") || t.contains("java.aes") ||
            t.contains("eval(") || t.contains("HUFF") || t.contains("DRM")
        val bridge = t.contains("@js:") || t.contains("java.") ||
            t.contains("{{") || t.contains("##")
        val dom = t.contains("class.") || t.contains("tag.") ||
            t.contains("id.") || t.contains("[") || t.contains("$.") ||
            t.contains("xpath:")

        if (needsLogin) hints += "依赖登录态 / Cookie，请在「自有凭证」手动录入"
        if (specialRuntime) hints += "含站点专用解密 / eval，通用桥不保证等价"
        if (bridge) hints += "含 JS 脚本，走隔离 Rhino 沙箱与 java.* 通用桥"
        if (!dom && !bridge) hints += "规则为纯字段直取，可直接解析"

        return when {
            needsLogin || specialRuntime -> CompatLevel.PARTIAL to hints
            bridge -> CompatLevel.BRIDGE to hints
            dom || hasRule -> CompatLevel.NATIVE to hints
            else -> CompatLevel.UNSUPPORTED to hints
        }
    }

    fun audit(sources: List<BookSource>): CompatStats {
        var n = 0; var b = 0; var p = 0; var u = 0
        val counts = LinkedHashMap<String, Int>()
        for (s in sources) {
            val (lv, hs) = auditOne(s)
            when (lv) {
                CompatLevel.NATIVE -> n++
                CompatLevel.BRIDGE -> b++
                CompatLevel.PARTIAL -> p++
                CompatLevel.UNSUPPORTED -> u++
            }
            hs.forEach { counts[it] = (counts[it] ?: 0) + 1 }
        }
        val hints = counts.entries.sortedByDescending { it.value }
            .take(5).map { "${it.key}（${it.value} 条）" }
        return CompatStats(n, b, p, u, hints)
    }
}
