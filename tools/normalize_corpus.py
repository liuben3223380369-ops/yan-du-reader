"""民间合集 TXT → 规范精排版（TXT + EPUB）。
针对用户提供的《毛泽东选集_一至七卷.txt》：Markdown 残留标题、小节与正文粘连、
日期与首段粘连、卷/时期/篇层级混平、重复卷未区分、空行过半等问题做结构化重建。
与工程内 CorpusNormalizer.kt 规则保持一致。
"""
import re, os, zipfile, html, json

SRC = "/data/inputs/毛泽东选集_一至七卷.txt"
OUT_DIR = "/data/workspace"
TXT_OUT = os.path.join(OUT_DIR, "毛泽东选集_一至七卷_精排版.txt")
EPUB_OUT = os.path.join(OUT_DIR, "毛泽东选集_一至七卷_精排版.epub")

# 小节标题边界：标题后第一个句首发语词处断开（仅在累计 >=4 字后生效）
BREAK_WORDS = [
    "在已", "在将", "在于", "在处", "在这种", "这种", "因此", "然而", "所以", "由于",
    "为了", "如果", "但是", "但", "同时", "此外", "总之", "例如", "譬如", "现在",
    "这时", "那时", "我之", "敌之", "抗日", "所谓", "一般", "关于", "根据", "按照",
    "至于", "及", "或", "且", "若", "设", "假", "这", "不", "可", "要", "把", "使",
    "从", "即", "如", "凡", "其", "此", "那", "就", "才", "也", "又", "都", "还",
    "已", "将", "被", "让", "给", "向", "对", "与", "和", "以", "而", "则", "故",
    "于", "有", "无", "是", "在", "当", "由", "我", "敌", "据", "按",
]
BREAK_WORDS.sort(key=len, reverse=True)
STOP_PUNCT = set("，。；：！？、,.;:!?“”‘’（）()《》〈〉—…")

CN_NUM = "零〇一二三四五六七八九十百千两0-9"
SEC_RE = re.compile(r"^(第[" + CN_NUM + r"]+[章节])(.+)$")
DATE_RE = re.compile(r"^（([一二三四五六七八九十〇零0-9]{4,12}年[^）]{0,30})）\s*(.*)$")
VOL_RE = re.compile(r"^第[" + CN_NUM + r"]卷.*$")
MD_RE = re.compile(r"^##\s+(.*)$")


def split_glued(prefix: str, rest: str):
    """把 '第二节游击战争的战略进攻在已将…' 拆成 (小节名, 正文)。"""
    cut = None
    for i, ch in enumerate(rest):
        if ch in STOP_PUNCT:
            break
        if i >= 4:
            hit = next((w for w in BREAK_WORDS if rest.startswith(w, i)), None)
            if hit:
                cut = i
                break
        if i >= 16:
            break
    if cut is None or cut < 4:
        cut = min(10, len(rest))
    title = rest[:cut].strip("　 ")
    body = rest[cut:].strip("　 ")
    if not title:
        title = rest[:8]
        body = rest
    return title, body


def looks_like_corpus(lines):
    md = sum(1 for l in lines if l.startswith("## "))
    vol = sum(1 for l in lines if VOL_RE.match(l.strip()))
    glued = sum(1 for l in lines if SEC_RE.match(l.strip()) and len(l.strip()) > 24)
    return md >= 5 or vol >= 2 or glued >= 3, (md, vol, glued)


def normalize(raw: str):
    lines = raw.replace("\r\n", "\n").replace("\r", "\n").split("\n")
    is_corpus, stat = looks_like_corpus(lines)
    out = []
    volume = ""
    period = ""
    seen_vol = {}
    glued_count = 0
    date_count = 0

    for raw_line in lines:
        line = raw_line.strip(" \t　")
        if not line:
            out.append("")
            continue

        # 1) 卷
        m = VOL_RE.match(line)
        if m and len(line) <= 24 and not line.startswith("#"):
            volume = line
            seen_vol[volume] = seen_vol.get(volume, 0) + 1
            suffix = "" if seen_vol[volume] == 1 else f"（第{seen_vol[volume]}次收录）"
            out.append(f"# {volume}{suffix}")
            out.append("")
            period = ""
            continue

        # 2) 编者说明
        if line == "关于该合集的说明":
            out.append("# 编者说明（民间三版合一）")
            out.append("")
            continue

        # 3) Markdown 篇名 / 时期
        m = MD_RE.match(line)
        if m:
            title = m.group(1).strip().rstrip("*").strip()
            if title.endswith("时期") or re.search(r"时期[（(]", title):
                period = title
                out.append(f"## 【时期】{title}")
            else:
                prefix = ""
                if volume and period:
                    prefix = ""
                out.append(f"## {title}")
            out.append("")
            continue

        # 4) 注释区块标题
        if line in ("注释", "注释*", "校订", "题解"):
            out.append(f"### {line}")
            out.append("")
            continue

        # 5) 粘连小节：第X章/节 + 标题 + 正文
        m = SEC_RE.match(line)
        if m and len(line) > 24 and not line.startswith("#"):
            prefix, rest = m.group(1), m.group(2)
            sec_title, body = split_glued(prefix, rest)
            out.append(f"### {prefix} {sec_title}")
            out.append("")
            if body:
                out.append(body)
                out.append("")
            glued_count += 1
            continue

        # 6) 日期与首段粘连
        m = DATE_RE.match(line)
        if m and len(m.group(2)) > 12:
            out.append(f"〔{m.group(1)}〕")
            out.append("")
            out.append(m.group(2).strip())
            out.append("")
            date_count += 1
            continue

        # 7) 普通段落
        out.append(line)
        out.append("")

    # 折叠多余空行
    text = "\n".join(out)
    text = re.sub(r"\n{3,}", "\n\n", text).strip() + "\n"
    return text, is_corpus, stat, (glued_count, date_count)


def build_epub(text: str, out_path: str):
    """按 ## 篇切章生成标准 EPUB2，NCX 目录含卷/时期/篇。"""
    chapters = []
    cur_title, cur_body, cur_vol = None, [], ""
    for line in text.splitlines():
        if line.startswith("# "):
            cur_vol = line[2:].strip()
        elif line.startswith("## "):
            if cur_title is not None:
                chapters.append((cur_title, "\n".join(cur_body).strip(), cur_vol))
            cur_title = line[3:].strip()
            cur_body = []
        else:
            if cur_title is not None:
                cur_body.append(line)
    if cur_title is not None:
        chapters.append((cur_title, "\n".join(cur_body).strip(), cur_vol))
    if not chapters:
        chapters = [("全文", text, "")]

    def esc(s):
        return html.escape(s, quote=True)

    def paras(body):
        res = []
        for p in re.split(r"\n\s*\n", body):
            p = p.strip()
            if not p:
                continue
            if p.startswith("### "):
                res.append(f"<h3>{esc(p[4:])}</h3>")
            elif p.startswith("〔") and p.endswith("〕") and len(p) < 40:
                res.append(f'<p class="date">{esc(p)}</p>')
            else:
                res.append(f"<p>{esc(p)}</p>")
        return "\n".join(res)

    css = """body{font-family:serif;line-height:1.85;margin:0 1.2em;}
h2{font-size:1.35em;margin:1.4em 0 .8em;text-align:center;}
h3{font-size:1.1em;margin:1.6em 0 .7em;}
p{text-indent:2em;margin:.35em 0;text-align:justify;}
p.date{text-indent:0;text-align:center;color:#6b5b4d;font-size:.9em;margin:1em 0;}
"""

    with zipfile.ZipFile(out_path, "w", zipfile.ZIP_DEFLATED, compresslevel=6) as z:
        def put(path, content):
            z.writestr(path, content.encode("utf-8"))

        put("mimetype", "application/epub+zip")
        put("META-INF/container.xml",
            '<?xml version="1.0"?><container version="1.0" '
            'xmlns="urn:oasis:names:tc:opendocument:xmlns:container">'
            '<rootfiles><rootfile full-path="OEBPS/content.opf" '
            'media-type="application/oebps-package+xml"/></rootfiles></container>')
        manifest, spine, navpoints = [], [], []
        for i, (title, body, vol) in enumerate(chapters):
            fname = f"c{i:04d}.xhtml"
            put(f"OEBPS/{fname}",
                '<?xml version="1.0" encoding="utf-8"?>'
                '<html xmlns="http://www.w3.org/1999/xhtml"><head>'
                f'<title>{esc(title)}</title><link rel="stylesheet" type="text/css" href="style.css"/>'
                '</head><body>'
                f'<h2>{esc(title)}</h2>{paras(body)}</body></html>')
            manifest.append(f'<item id="c{i}" href="{fname}" media-type="application/xhtml+xml"/>')
            spine.append(f'<itemref idref="c{i}"/>')
            label = f"{vol} · {title}" if vol else title
            navpoints.append(
                f'<navPoint id="n{i}" playOrder="{i+1}"><navLabel><text>{esc(label)}</text>'
                f'</navLabel><content src="{fname}"/></navPoint>')
        put("OEBPS/style.css", css)
        put("OEBPS/content.opf",
            '<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" '
            'version="2.0" unique-identifier="bookid"><metadata '
            'xmlns:dc="http://purl.org/dc/elements/1.1/">'
            '<dc:title>毛泽东选集 一至七卷（民间三版合一 · 精排版）</dc:title>'
            '<dc:creator>毛泽东</dc:creator><dc:language>zh-CN</dc:language>'
            '<dc:identifier id="bookid">yandu-maoxuan-jingpai</dc:identifier>'
            '</metadata><manifest>'
            + "".join(manifest)
            + '<item id="css" href="style.css" media-type="text/css"/>'
            '<item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>'
            '</manifest><spine toc="ncx">' + "".join(spine) + "</spine></package>")
        put("OEBPS/toc.ncx",
            '<?xml version="1.0"?><ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">'
            '<head><meta name="dtb:uid" content="yandu-maoxuan-jingpai"/></head>'
            '<docTitle><text>毛泽东选集 一至七卷 · 精排版</text></docTitle>'
            '<navMap>' + "".join(navpoints) + '</navMap></ncx>')
    return len(chapters)


def main():
    raw = open(SRC, encoding="utf-8").read()
    text, is_corpus, stat, extra = normalize(raw)
    open(TXT_OUT, "w", encoding="utf-8").write(text)
    n_ch = build_epub(text, EPUB_OUT)
    print("识别为民间合集:", is_corpus, "| (##标题, 卷, 粘连小节) =", stat)
    print("拆开粘连小节:", extra[0], "| 拆开日期粘连:", extra[1])
    print("精排 TXT:", os.path.getsize(TXT_OUT), "bytes")
    print("精排 EPUB:", os.path.getsize(EPUB_OUT), "bytes | 目录章数", n_ch)
    print("\n--- 截图对应段修复后 ---")
    key = "游击战争的战略进攻"
    lines = text.splitlines()
    for i, l in enumerate(lines):
        if key in l and l.startswith("###"):
            for x in lines[i:i+6]:
                print("  ", x[:110])
            break
    print("\n--- 目录前 12 条 ---")
    for l in [x for x in lines if x.startswith("## ")][:12]:
        print("  ", l)
    print("\n--- 卷标题 ---")
    for l in [x for x in lines if x.startswith("# ")]:
        print("  ", l)


if __name__ == "__main__":
    main()
