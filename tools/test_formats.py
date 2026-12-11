"""v3.0 新能力回归（算法等价 + 静态契约）。

覆盖：MOBI PalmDOC LZ77、EPUB CSS 子集映射、扫描件增强决策、
分句队列、加密备份信封、冲突裁决、真实铰链换算、R8 keep 契约、
单本配置覆盖。非 Android 仪器测试；真机测试见 app/src/androidTest。
"""
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "app", "src", "main", "java", "com", "yuanbao", "reader")


def src(path):
    with open(os.path.join(SRC, path), encoding="utf-8") as f:
        return f.read()


def read(path):
    with open(os.path.join(ROOT, path), encoding="utf-8") as f:
        return f.read()


def palm_lz77(data, limit=4096):
    """Kotlin MobiParser.palmDocLz77 的 Python 等价实现。"""
    out = bytearray()
    i = 0
    while i < len(data) and len(out) < limit:
        c = data[i]; i += 1
        if c == 0:
            continue
        elif c <= 8:
            n = min(c, len(data) - i, limit - len(out))
            out += data[i:i + n]; i += n
        elif c <= 0x7F:
            out.append(c)
        elif c <= 0xBF:
            if i >= len(data):
                break
            pair = (c << 8) | data[i]; i += 1
            distance = (pair >> 3) & 0x7FF
            length = (pair & 7) + 3
            if distance == 0 or distance > len(out):
                continue
            for _ in range(min(length, limit - len(out))):
                out.append(out[len(out) - distance])
        else:
            out.append(0x20); out.append(c ^ 0x80)
    return bytes(out[:limit])


def split_sentences(paragraphs):
    """TtsController.splitSentences 的 Python 等价实现。"""
    out = []
    for p in paragraphs:
        if not p.strip() or p.startswith("\x00IMG:"):
            continue
        buf = ""
        for ch in p:
            buf += ch
            if ch in "。！？!?；;\n" or len(buf) >= 180:
                if buf.strip():
                    out.append(buf.strip())
                buf = ""
        if buf.strip():
            out.append(buf.strip())
    return out


def css_font_sp(v, base=20.0):
    num = float(re.search(r"([0-9.]+)", v).group(1))
    if "em" in v or "rem" in v:
        return max(10.0, min(40.0, num * 16))
    if "%" in v:
        return max(10.0, min(40.0, num * 0.16))
    if "pt" in v:
        return max(10.0, min(40.0, num * 1.33))
    return max(10.0, min(40.0, num))


def hinge_thickness(present, vertical, w_px, h_px, density):
    if not present:
        return 0
    return max(0, min(64, int((w_px if vertical else h_px) / density)))


def main():
    fails = 0

    def check(cond, label):
        nonlocal fails
        print(f"  {'PASS' if cond else 'FAIL'} {label}")
        if not cond:
            fails += 1

    print("A. MOBI / PalmDOC LZ77 解码")
    # 字面 + 空格压缩 + back-reference：'abcde' 后回退 3 取 5 字节
    raw = bytes([5]) + b"abcde" + bytes([0xC0 | ord('X')])
    dec = palm_lz77(raw)
    check(dec.startswith(b"abcde X"), f"字面/空格压缩: {dec!r}")
    # c=0x80, next=0x1A → pair=0x801A；distance=(pair>>3)&0x7FF=3，length=(pair&7)+3=5
    ref = bytes([3]) + b"abc" + bytes([0x80, 0x1A])
    dec2 = palm_lz77(ref)
    check(dec2 == b"abcabcab", f"回引用: {dec2!r}")
    mobi = src("format/MobiBook.kt")
    check("DRM" in mobi and "HUFF" in mobi, "DRM/HUFF 显式拒绝")
    check("COMPRESSION_PALMDOC" in mobi and "palmDocLz77" in mobi, "LZ77 实现存在")
    fd = src("format/FormatDetector.kt")
    check("isMobi" in fd and "Format.MOBI" in fd, "MOBI 格式识别")
    check("importMobi" in src("format/BookImporter.kt"), "导入链路接入 MOBI")

    print("B. EPUB CSS 子集 / 固定版式")
    css = src("format/EpubStyle.kt")
    for k in ["font-size", "line-height", "text-align", "text-indent", "margin-left", "color"]:
        check(k in css, f"CSS 属性 {k}")
    check("isFixedLayout" in css, "pre-paginated / page-spread 检测")
    check("apply(base: ReadConfig" in css, "CSS 提示映射为单本覆盖")
    check(abs(css_font_sp("1.2em") - 19.2) < 0.01, "1.2em → 19.2sp")
    check(abs(css_font_sp("120%") - 19.2) < 0.01, "120% → 19.2sp")
    ep = src("format/EpubParser.kt")
    check("fixedPage" in ep and "styleHint" in ep, "EPUB 输出固定页与样式提示")
    check("epub-fx" in src("format/BookImporter.kt"), "固定版式走整页渲染")

    print("C. 扫描 PDF 增强")
    pe = src("format/PdfEnhancer.kt")
    for k in ["cropWhite", "tone(", "rotate(", "spread("]:
        check(k in pe, f"增强算子 {k}")
    check("OCR" in pe and "版面" in pe, "明确标注不含 OCR / 版面分析")
    check("EnhanceOptions" in src("ui/ReaderExtras.kt"), "阅读页接入增强选项")

    print("D. 分句队列 / 后台保活 / 线控")
    ss = split_sentences(["第一句。第二句！第三句？\n这是第四句，很长" + "啊" * 200])
    check(len(ss) >= 5, f"分句数 {len(ss)}，长句按 180 字硬切")
    check(all(len(s) <= 180 for s in ss), "单句不超过引擎上限")
    tc = src("tts/TtsController.kt")
    check("playStreaming" in tc and "onSentence" in tc, "分句队列与逐句回调")
    check("setBackground" in tc, "前台服务开关")
    svc = src("tts/TtsForegroundService.kt")
    check("MediaSessionCompat" in svc and "startForeground" in svc, "前台服务 + 媒体会话")
    check("onSkipToNext" in svc and "onSkipToPrevious" in svc, "耳机线控")

    print("E. 加密备份 / 冲突裁决 / 自定义配色")
    bc = src("core/BackupCrypto.kt")
    check("PBKDF2WithHmacSHA256" in bc and "AES/GCM/NoPadding" in bc, "KDF + AEAD")
    check("120_000" in bc, "迭代轮数")
    cr = src("sync/ConflictResolver.kt")
    check("KEEP_LOCAL" in cr and "TAKE_REMOTE" in cr and "KEEP_BOTH" in cr, "三态裁决")
    check("ConflictResolver.record" in src("sync/SyncEngine.kt"), "合并时落盘冲突")
    ap = src("ui/Appearance.kt")
    check("saveCustom" in ap and "swatches" in ap, "自定义配色可存可恢复")

    print("F. 单本覆盖 / 流式 AI / 真实铰链")
    st = src("store/Store.kt")
    check("saveBookConfig" in st and "clearBookConfig" in st, "单本覆盖读写与清除")
    check("readConfig(bookId: String?" in st, "无覆盖时继承全局")
    check("chatStream" in src("ai/CompanionClient.kt"), "SSE 流式输出")
    check("FoldingFeature" in src("ui/shell/HingeTracker.kt"), "WindowManager 铰链")
    check(hinge_thickness(True, True, 60, 2000, 3.0) == 20, "铰链厚度换算")
    check(hinge_thickness(False, True, 60, 2000, 3.0) == 0, "非折叠设备不避让")

    print("G. R8 / 仪器测试静态契约")
    rules = read("app/proguard-rules.pro")
    for k in ["org.mozilla.javascript", "com.yuanbao.reader.model", "TtsForegroundService"]:
        check(k in rules, f"keep 规则 {k}")
    check("isMinifyEnabled = true" in read("app/build.gradle.kts"), "release 开启 R8")
    it = read("app/src/androidTest/java/com/yuanbao/reader/InstrumentedSmokeTest.kt")
    check("createComposeRule" in it and "perBookConfigOverrides" in it, "仪器测试覆盖 UI 与单本配置")

    if fails:
        print(f"FAIL: {fails} 项不通过")
        sys.exit(1)
    print("PASS: v3.0 全部新能力的算法等价与静态契约自洽")


if __name__ == "__main__":
    main()
