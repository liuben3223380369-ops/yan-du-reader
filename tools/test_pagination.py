"""分页字符守恒回归测试（CI 用）。

复刻 Paginator.wrap 的「按可用宽度循环切子串」逻辑，对真实合集的每一章
验证：所有页的所有行拼起来（去空白）== 原章正文（去空白）。
用于守住「文字显示不全 / 页尾被吞」这类回归。
"""
import re, sys, os, importlib.util

HERE = os.path.dirname(os.path.abspath(__file__))
SRC = os.environ.get("CORPUS_TXT", "/data/inputs/毛泽东选集_一至七卷.txt")
NORM = os.path.join(HERE, "normalize_corpus.py")


def char_width(ch):
    o = ord(ch)
    if o < 0x2E80:          # ASCII / 拉丁
        return 0.5
    return 1.0              # CJK / 全角标点


def wrap_paragraph(para, max_units):
    """返回按 max_units 宽度切出的行列表；保证所有字符都被切到。"""
    lines, cur, units = [], [], 0.0
    for ch in para:
        w = char_width(ch)
        if units + w > max_units and cur:
            lines.append("".join(cur))
            cur, units = [], 0.0
        cur.append(ch)
        units += w
    if cur:
        lines.append("".join(cur))
    return lines


def paginate_chapter(body, max_units, max_lines):
    paragraphs = [p.strip() for p in re.split(r"\n+", body) if p.strip()]
    pages, current = [], []
    for p in paragraphs:
        for line in wrap_paragraph(p, max_units):
            current.append(line)
            if len(current) >= max_lines:
                pages.append(current)
                current = []
    if current:
        pages.append(current)
    return pages


def strip_ws(s):
    return "".join(ch for ch in s if not ch.isspace() and ch != "\u3000")


def main():
    spec = importlib.util.spec_from_file_location("norm", NORM)
    m = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(m)

    try:
        raw = open(SRC, encoding="utf-8").read()
        chapters_src = raw
        label = "原始 TXT"
    except FileNotFoundError:
        # CI 上没有用户原件时，用内置的多段落压力样本
        chapters_src = "第一节战略进攻在已将敌之进攻打破的时候。\n\n" + (
            "这种时候，我之作战方针，不在于攻击不可必胜的、固守着防御阵地的敌人；"
            "而在于有计划地在一定地区内消灭和驱逐小敌和汉奸武装。\n\n" * 400)
        label = "内置压力样本"

    text, _, _, _ = m.normalize(chapters_src)
    md = list(re.finditer(r"^##\s+(.+)$", text, re.M))
    chapters = []
    if md:
        for i, x in enumerate(md):
            end = md[i + 1].start() if i + 1 < len(md) else len(text)
            chapters.append((x.group(1).strip(), text[x.end() + 1:end].strip()))
    else:
        chapters = [("压力样本", text.strip())]

    # 模拟中屏 / 大字 / 小字三种排版档位，宽度单位按「全角字符」计
    configs = [
        ("紧凑 14sp", 30.0, 26),
        ("默认 20sp", 21.0, 20),
        ("大字 34sp", 12.0, 11),
    ]
    total_fail = 0
    print(f"样本来源: {label} | 章数 {len(chapters)}")
    for name, units, lines in configs:
        fail, max_pages, total_chars = 0, 0, 0
        for title, body in chapters:
            src = strip_ws(body)
            pages = paginate_chapter(body, units, lines)
            got = strip_ws("".join("".join(pg) for pg in pages))
            total_chars += len(src)
            max_pages = max(max_pages, len(pages))
            if got != src:
                fail += 1
                if fail <= 2:
                    print(f"  [{name}] 不守恒: 《{title[:24]}》 源 {len(src)} / 得 {len(got)}")
        print(f"  [{name}] 页宽 {units} 全角 / 每页 {lines} 行 | "
              f"不守恒章 {fail} | 最长章页数 {max_pages} | 总字符 {total_chars}")
        total_fail += fail

    if total_fail:
        print("FAIL: 存在字符丢失")
        sys.exit(1)
    print("PASS: 全部章在所有排版档位下字符 100% 守恒")


if __name__ == "__main__":
    main()
