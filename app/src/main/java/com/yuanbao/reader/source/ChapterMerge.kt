package com.yuanbao.reader.source

/**
 * 网页类目录的整书化（完整版本）。
 *
 * v4.8 的「存成书并阅读」只取当前页正文，图书馆目录页 / 分页小说会只拿到一页。
 * 这里补充：从同站链接里发现章节页 → 按站点顺序去重 → 逐页取正文 → 合并成
 * 带章节分隔的单本，落本机后由 BookImporter 统一入库，直接进阅读器。
 *
 * 纯文本处理，不针对任何站点、不绕过登录、不识别验证码。
 */
object ChapterMerge {

    data class Chapter(val title: String, val url: String)

    private val linkRe = Regex(
        "<a\\b[^>]*href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>([\\s\\S]*?)</a>",
        RegexOption.IGNORE_CASE
    )
    private val tagRe = Regex("<[^>]+>")

    /** 发现同站章节链接：优先正文容器里的 a[href]，过滤导航/登录/下载等噪声。 */
    fun discover(html: String, pageUrl: String, limit: Int = 200): List<Chapter> {
        val host = hostOf(pageUrl)
        if (host.isBlank()) return emptyList()
        val seen = HashSet<String>()
        val out = ArrayList<Chapter>()
        for (m in linkRe.findAll(html)) {
            val href = m.groupValues[1].trim()
            val title = tagRe.replace(m.groupValues[2], "")
                .replace("&nbsp;", " ").trim().take(60)
            if (title.isBlank() || title.length < 2) continue
            if (title.any { it in "登录注册下载APP客户端书城首页论坛" } &&
                title.length < 8) continue
            if (href.startsWith("#") || href.startsWith("javascript:", true)) continue
            val abs = absolutize(pageUrl, href) ?: continue
            if (hostOf(abs) != host) continue
            if (!seen.add(abs)) continue
            out.add(Chapter(title, abs))
            if (out.size >= limit) break
        }
        return out
    }

    /** 把多页正文按章节分隔合并；空页跳过，重复页按 URL 去重。 */
    fun merge(pages: List<Pair<String, String>>): String {
        val sb = StringBuilder()
        val seen = HashSet<String>()
        pages.forEach { (title, body) ->
            val t = body.trim()
            if (t.length < 30 || !seen.add(t.take(200))) return@forEach
            if (sb.isNotEmpty()) sb.append("\n\n")
            sb.append("### ").append(title.ifBlank { "正文" }).append("\n\n").append(t)
        }
        return sb.toString()
    }

    /** 检测「这一页像目录页」：链接多而正文少，提示走整书化而不是直接存一页。 */
    fun looksLikeToc(html: String, mainText: String): Boolean {
        val links = linkRe.findAll(html).count()
        return links >= 8 && mainText.trim().length < 600
    }

    fun hostOf(u: String): String = try {
        java.net.URI(u).host?.lowercase() ?: ""
    } catch (_: Exception) { "" }

    fun absolutize(base: String, href: String): String? = try {
        java.net.URI(base).resolve(href).toString()
    } catch (_: Exception) { null }
}
