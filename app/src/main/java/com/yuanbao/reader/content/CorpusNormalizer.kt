package com.yuanbao.reader.content

/**
 * 民间合集 TXT 归一化。
 *
 * 针对用户在真实书里遇到的问题：Markdown 残留的 `## ` 标题、标题后缀 `*`、
 * 「第二节游击战争的战略进攻在已将敌之进攻打破……」这类小节标题与正文粘连、
 * 写作日期与首段粘连、卷/时期/篇层级混平、同一卷被多个民间版本重复收录。
 * 归一化后统一为 `# 卷` / `## 篇` / `### 节` 三级，段间单空行。
 *
 * 只有检测到「像合集」时才改写；普通小说原样返回，不误伤。
 * 规则与 tools/normalize_corpus.py 保持一致。
 */
object CorpusNormalizer {

    data class Result(
        val text: String,
        val changed: Boolean,
        val gluedSections: Int = 0,
        val splitDates: Int = 0
    )

    private val cnNum = "零〇一二三四五六七八九十百千两0-9"
    private val volRe = Regex("^第[$cnNum]卷.*$")
    private val mdRe = Regex("^##\\s+(.*)$")
    private val secRe = Regex("^(第[$cnNum]+[章节])(.+)$")
    private val dateRe = Regex("^（([一二三四五六七八九十〇零0-9]{4,12}年[^）]{0,30})）\\s*(.*)$")

    // 句首发语词：小节标题到此断开。长词优先匹配。
    private val breakWords = listOf(
        "在已", "在将", "在于", "在处", "在这种", "这种", "因此", "然而", "所以", "由于",
        "为了", "如果", "但是", "同时", "此外", "总之", "例如", "譬如", "现在",
        "这时", "那时", "我之", "敌之", "抗日", "所谓", "一般", "关于", "根据", "按照",
        "至于", "但", "这", "不", "可", "要", "把", "使", "从", "即", "如", "凡",
        "其", "此", "那", "就", "才", "也", "又", "都", "还", "已", "将", "被",
        "让", "给", "向", "对", "与", "和", "以", "而", "则", "故", "于", "有",
        "无", "是", "在", "当", "由", "我", "敌", "据", "按", "及", "或", "且", "若"
    )

    private val stopPunct = setOf(
        '，', '。', '；', '：', '！', '？', '、', ',', '.', ';', ':', '!', '?',
        '“', '”', '‘', '’', '（', '）', '(', ')', '《', '》', '〈', '〉', '—', '…'
    )

    fun looksLikeCorpus(lines: List<String>): Boolean {
        val md = lines.count { it.startsWith("## ") }
        val vol = lines.count { volRe.matches(it.trim()) }
        val glued = lines.count {
            secRe.matches(it.trim()) && it.trim().length > 24 && !it.trim().startsWith("#")
        }
        return md >= 5 || vol >= 2 || glued >= 3
    }

    /** 把 `第二节游击战争的战略进攻在已将……` 拆成 (小节名, 正文)。 */
    fun splitGlued(prefix: String, rest: String): Pair<String, String> {
        var cut: Int? = null
        for (i in rest.indices) {
            val ch = rest[i]
            if (stopPunct.contains(ch)) break
            if (i >= 4) {
                val hit = breakWords.firstOrNull { w ->
                    i + w.length <= rest.length && rest.regionMatches(i, w, 0, w.length)
                }
                if (hit != null) { cut = i; break }
            }
            if (i >= 16) break
        }
        val c = cut?.takeIf { it >= 4 } ?: minOf(10, rest.length)
        val title = rest.substring(0, c).trim('　', ' ')
        val body = rest.substring(c).trim('　', ' ')
        return if (title.isEmpty()) rest.take(8) to rest else title to body
    }

    fun normalize(raw: String): Result {
        val lines = raw.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        if (!looksLikeCorpus(lines)) return Result(raw, false)
        val out = ArrayList<String>(lines.size + 512)
        val seenVol = HashMap<String, Int>()
        var glued = 0
        var dates = 0

        for (rawLine in lines) {
            val line = rawLine.trim(' ', '\t', '　')
            if (line.isEmpty()) { out.add(""); continue }

            // 1) 卷：重复收录的卷加序号，避免目录里同名卷并列分不清
            if (volRe.matches(line) && line.length <= 24 && !line.startsWith("#")) {
                val n = (seenVol[line] ?: 0) + 1
                seenVol[line] = n
                val suffix = if (n == 1) "" else "（第${n}次收录）"
                out.add("# $line$suffix"); out.add("")
                continue
            }

            // 2) 编者说明
            if (line == "关于该合集的说明") {
                out.add("# 编者说明（民间三版合一）"); out.add("")
                continue
            }

            // 3) Markdown 篇名 / 时期
            val md = mdRe.matchEntire(line)
            if (md != null) {
                val title = md.groupValues[1].trim().trimEnd('*').trim()
                if (title.endsWith("时期") || Regex("时期[（(]").containsMatchIn(title))
                    out.add("## 【时期】$title")
                else
                    out.add("## $title")
                out.add("")
                continue
            }

            // 4) 注释 / 题解区块标题
            if (line == "注释" || line == "注释*" || line == "校订" || line == "题解") {
                out.add("### $line"); out.add("")
                continue
            }

            // 5) 粘连小节
            val sec = secRe.matchEntire(line)
            if (sec != null && line.length > 24 && !line.startsWith("#")) {
                val (t, b) = splitGlued(sec.groupValues[1], sec.groupValues[2])
                out.add("### ${sec.groupValues[1]} $t"); out.add("")
                if (b.isNotEmpty()) { out.add(b); out.add("") }
                glued++
                continue
            }

            // 6) 写作日期与首段粘连
            val d = dateRe.matchEntire(line)
            if (d != null && d.groupValues[2].length > 12) {
                out.add("〔${d.groupValues[1]}〕"); out.add("")
                out.add(d.groupValues[2].trim()); out.add("")
                dates++
                continue
            }

            out.add(line); out.add("")
        }

        val text = Regex("\\n{3,}").replace(out.joinToString("\n"), "\n\n").trim() + "\n"
        return Result(text, true, glued, dates)
    }
}
