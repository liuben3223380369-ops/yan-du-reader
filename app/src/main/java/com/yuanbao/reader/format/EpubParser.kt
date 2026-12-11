package com.yuanbao.reader.format

import com.yuanbao.reader.content.ContentPipeline
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.File
import java.io.StringReader
import java.util.Collections
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

data class EpubChapter(
    val title: String,
    val text: String,
    val images: List<String>,
    /** 固定版式页：整页图片的本地路径；null 表示可重排文本。 */
    val fixedPage: String? = null
)
data class EpubBook(
    val title: String,
    val author: String,
    val coverPath: String?,
    val chapters: List<EpubChapter>,
    val fixedLayout: Boolean = false,
    /** 从 CSS 子集解析出的单本排版建议，导入时写为单本覆盖。 */
    val styleHint: EpubStyleHint? = null
)

/** EPUB 2/3 解析：container.xml → OPF manifest/spine → NCX/NAV 目录 → XHTML 正文与插图。 */
object EpubParser {

    const val IMG_MARK = "\u0000IMG:"

    fun parse(zipFile: File, mediaDir: File): EpubBook {
        mediaDir.mkdirs()
        return ZipFile(zipFile).use { z ->
            val container = read(z, "META-INF/container.xml") ?: ""
            val opfPath = Regex("full-path\\s*=\\s*[\"']([^\"']+)[\"']").find(container)
                ?.let { it.groupValues[1] }
                ?: findEntry(z, Regex(".*\\.opf$")) ?: ""
            val opf = if (opfPath.isNotEmpty()) read(z, opfPath) ?: "" else ""
            val opfDir = opfPath.substringBeforeLast('/', "")

            val title = Regex("<[^>]*title[^>]*>([\\s\\S]*?)</[^>]*title>", RegexOption.IGNORE_CASE)
                .find(opf)?.let { strip(it.groupValues[1]) }
                ?.ifBlank { zipFile.nameWithoutExtension } ?: zipFile.nameWithoutExtension
            val author = Regex("<[^>]*creator[^>]*>([\\s\\S]*?)</[^>]*creator>", RegexOption.IGNORE_CASE)
                .find(opf)?.let { strip(it.groupValues[1]) } ?: ""

            // manifest: id -> (href, mediaType)
            val manifest = LinkedHashMap<String, Pair<String, String>>()
            val doc = xml(opf)
            if (doc != null) {
                val items = doc.getElementsByTagName("item")
                for (i in 0 until items.length) {
                    val e = items.item(i) as? Element ?: continue
                    val id = e.getAttribute("id")
                    if (id.isNotBlank()) manifest[id] = e.getAttribute("href") to e.getAttribute("media-type")
                }
            }
            if (manifest.isEmpty()) {
                Regex("<item\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(opf).forEach { m ->
                    val tag = m.value
                    val id = attr(tag, "id")
                    if (id.isNotBlank()) manifest[id] = attr(tag, "href") to attr(tag, "media-type")
                }
            }

            // spine 顺序
            val spine = mutableListOf<String>()
            if (doc != null) {
                val refs = doc.getElementsByTagName("itemref")
                for (i in 0 until refs.length) {
                    val e = refs.item(i) as? Element ?: continue
                    val id = e.getAttribute("idref")
                    if (id.isNotBlank()) spine.add(id)
                }
            }
            if (spine.isEmpty()) {
                Regex("idref\\s*=\\s*[\"']([^\"']+)[\"']").findAll(opf)
                    .forEach { spine.add(it.groupValues[1]) }
            }

            // 目录：优先 navPoint，其次 nav.xhtml 的 <a>，最后回退到 spine 顺序
            val ncxPath = manifest.values.firstOrNull { it.first.endsWith(".ncx", true) }?.first
                ?: findEntry(z, Regex(".*\\.ncx$"))
            val tocTitles = LinkedHashMap<String, String>()
            if (ncxPath != null) {
                val ncx = read(z, resolve(opfDir, ncxPath)) ?: ""
                Regex("<navPoint[\\s\\S]*?<text[^>]*>([\\s\\S]*?)</text>[\\s\\S]*?<content[^>]*src=[\"']([^\"']+)[\"']",
                    RegexOption.IGNORE_CASE).findAll(ncx).forEach { m ->
                    tocTitles[normalizeHref(m.groupValues[2])] = strip(m.groupValues[1])
                }
            }
            if (tocTitles.isEmpty()) {
                val navPath = manifest.values.firstOrNull { it.first.contains("nav", true) && it.first.endsWith("xhtml", true) }?.first
                if (navPath != null) {
                    val nav = read(z, resolve(opfDir, navPath)) ?: ""
                    Regex("<a[^>]*href=[\"']([^\"']+)[\"'][^>]*>([\\s\\S]*?)</a>", RegexOption.IGNORE_CASE)
                        .findAll(nav).forEach { m ->
                            tocTitles[normalizeHref(m.groupValues[1])] = strip(m.groupValues[2])
                        }
                }
            }

            val coverPath = extractCover(z, opf, opfDir, manifest, mediaDir)

            val firstXhtml = spine.firstOrNull()?.let { manifest[it]?.first }
                ?.let { read(z, resolve(opfDir, it)) } ?: ""
            val fixedLayout = EpubCss.isFixedLayout(opf, firstXhtml)

            val chapters = mutableListOf<EpubChapter>()
            val usedHref = HashSet<String>()
            var bookHint: EpubStyleHint? = null
            spine.forEachIndexed { idx, id ->
                val href = manifest[id]?.first ?: return@forEachIndexed
                val clean = normalizeHref(href)
                if (clean.isBlank() || !usedHref.add(clean)) return@forEachIndexed
                val full = resolve(opfDir, clean)
                val raw = read(z, full) ?: return@forEachIndexed
                val tocTitle = tocTitles[clean] ?: tocTitles[href]
                    ?: headingOf(raw) ?: "第 ${idx + 1} 节"
                // CSS 子集：内联 <style> + 外链 stylesheet + 行内 style
                val css = EpubCss.collect(raw, full) { path -> read(z, path) }
                val hint = EpubCss.parse(css)
                if (bookHint == null && !hint.isEmpty()) bookHint = hint
                val (text, images) = xhtmlToText(raw, full, z, mediaDir)
                val page = if (fixedLayout) images.firstOrNull() else null
                chapters.add(EpubChapter(tocTitle, text, images, page))
            }
            if (chapters.isEmpty()) {
                // 没有 spine 时兜底：按文件名排序遍历所有 xhtml/html
                Collections.list(z.entries())
                    .filter { it.name.endsWith(".xhtml", true) || it.name.endsWith(".html", true) }
                    .sortedBy { it.name }
                    .forEachIndexed { idx, e ->
                        val raw = read(z, e.name) ?: return@forEachIndexed
                        val (text, images) = xhtmlToText(raw, e.name, z, mediaDir)
                        chapters.add(EpubChapter(headingOf(raw) ?: "第 ${idx + 1} 节", text, images))
                    }
            }
            EpubBook(title, author, coverPath, chapters, fixedLayout, bookHint)
        }
    }

    private fun read(z: ZipFile, path: String): String? {
        val e = z.getEntry(path) ?: return null
        if (e.size > 8 * 1024 * 1024) return null
        return try { ContentPipeline.decode(z.getInputStream(e).use { it.readBytes() }) } catch (ex: Exception) { null }
    }

    private fun findEntry(z: ZipFile, re: Regex): String? =
        Collections.list(z.entries()).firstOrNull { re.matches(it.name) }?.name

    private fun xml(text: String): Document? = try {
        val f = DocumentBuilderFactory.newInstance()
        f.isNamespaceAware = false
        try { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) } catch (e: Exception) { }
        try { f.setFeature("http://xml.org/sax/features/external-general-entities", false) } catch (e: Exception) { }
        try { f.setFeature("http://xml.org/sax/features/external-parameter-entities", false) } catch (e: Exception) { }
        f.isExpandEntityReferences = false
        f.newDocumentBuilder().parse(InputSource(StringReader(text)))
    } catch (e: Exception) { null }

    private fun attr(tag: String, key: String): String =
        Regex("$key\\s*=\\s*[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE).find(tag)
            ?.let { it.groupValues[1] } ?: ""

    private fun normalizeHref(h: String): String =
        h.trim().substringBefore('#').substringBefore('?').removePrefix("./")

    private fun resolve(base: String, href: String): String {
        val clean = normalizeHref(href)
        if (clean.startsWith("http://") || clean.startsWith("https://")) return clean
        val dir = base.substringBeforeLast('/', "")
        val combined = (if (dir.isBlank()) "" else "$dir/") + clean
        val stack = mutableListOf<String>()
        combined.split('/').forEach { p ->
            when (p) {
                "", "." -> { }
                ".." -> if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
                else -> stack.add(p)
            }
        }
        return stack.joinToString("/")
    }

    private fun headingOf(html: String): String? =
        Regex("<h[1-4][^>]*>([\\s\\S]*?)</h[1-4]>", RegexOption.IGNORE_CASE).find(html)
            ?.let { strip(it.groupValues[1]) }?.takeIf { it.isNotBlank() }

    private fun strip(s: String): String = s
        .replace(Regex("<[^>]+>"), "")
        .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
        .replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
        .replace(Regex("\\s+"), " ").trim()

    private fun extractCover(
        z: ZipFile, opf: String, opfDir: String,
        manifest: Map<String, Pair<String, String>>, mediaDir: File
    ): String? {
        val coverId = Regex("<meta[^>]*name=[\"']cover[\"'][^>]*content=[\"']([^\"']+)[\"']",
            RegexOption.IGNORE_CASE).find(opf)?.let { it.groupValues[1] }
        val candidate = manifest[coverId]?.first
            ?: manifest.values.firstOrNull { (h, t) ->
                t.startsWith("image/") && h.contains("cover", true)
            }?.first
            ?: return null
        val full = resolve(opfDir, candidate)
        val e = z.getEntry(full) ?: return null
        val ext = full.substringAfterLast('.', "jpg").take(4)
        val out = File(mediaDir, "cover.$ext")
        return try {
            z.getInputStream(e).use { input -> out.outputStream().use { input.copyTo(it) } }
            out.absolutePath
        } catch (ex: Exception) { null }
    }

    private fun xhtmlToText(
        html: String, base: String, z: ZipFile, mediaDir: File
    ): Pair<String, List<String>> {
        val images = mutableListOf<String>()
        var body = Regex("<body[^>]*>([\\s\\S]*?)</body>", RegexOption.IGNORE_CASE)
            .find(html)?.let { it.groupValues[1] } ?: html
        body = body
            .replace(Regex("<script[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<style[\\s\\S]*?</style>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<!--[\\s\\S]*?-->"), "")

        var idx = 0
        body = Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE).replace(body) { m ->
            val src = attr(m.value, "src").ifBlank { attr(m.value, "data-src") }
            if (src.isBlank()) return@replace ""
            val full = resolve(base, src)
            val entry = z.getEntry(full) ?: return@replace ""
            val ext = full.substringAfterLast('.', "jpg").take(4)
            val out = File(mediaDir, "img_${idx++}.$ext")
            val ok = try {
                z.getInputStream(entry).use { input -> out.outputStream().use { input.copyTo(it) } }
                true
            } catch (e: Exception) { false }
            if (!ok) return@replace ""
            images.add(out.absolutePath)
            "\n${IMG_MARK}${out.absolutePath}\u0000\n"
        }

        val text = strip(
            body
                .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
                .replace(Regex("</(p|div|h[1-6]|li|blockquote|section|article)>", RegexOption.IGNORE_CASE), "\n")
                .replace(Regex("<[^>]+>"), "")
        )
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
        return text to images
    }
}
