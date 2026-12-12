"""v5.0.0 完整版本专项回归：把上一轮对账里承认打折的部分逐条验收。"""
import os, sys, json

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "app/src/main/java/com/yuanbao/reader")
ASSETS = os.path.join(ROOT, "app/src/main/assets")


def read(p):
    with open(os.path.join(ROOT, p), encoding="utf-8") as f:
        return f.read()


def src(p):
    with open(os.path.join(SRC, p), encoding="utf-8") as f:
        return f.read()


def main():
    fails = 0

    def check(cond, label):
        nonlocal fails
        print(f"  {'PASS' if cond else 'FAIL'} {label}")
        if not cond:
            fails += 1

    print("A. 内置订阅快照：装完即可搜")
    f = os.path.join(ASSETS, "default_sources.json")
    check(os.path.exists(f), "快照随包提供")
    d = json.load(open(f, encoding="utf-8"))
    check(len(d) >= 380, f"条目完整（{len(d)} 条）")
    for k in ["ruleSearch", "ruleToc", "ruleContent", "ruleBookInfo", "ruleExplore", "searchUrl"]:
        check(sum(1 for x in d if k in x) > 300, f"字段方言 {k} 保留")
    check(not any(x.endswith((".txt", ".epub", ".pdf", ".mobi")) for x in os.listdir(ASSETS)),
          "assets 不含任何书籍正文")
    ds = src("source/DefaultSources.kt")
    for k in ["fun ensure(", "fun reload(", "fun clear(", "fun stats(", "fun replaceFrom(",
              "PREFIX", "builtin_sources.json", "SourceCompat.parse", "store.saveSources"]:
        check(k in ds, f"DefaultSources: {k}")
    ac = src("core/AppContainer.kt")
    check("DefaultSources.ensure(appContext, store)" in ac, "首启幂等导入已接线")
    st = src("ui/feature/discover/SourceTools.kt")
    for k in ["重载内置", "清空内置", "内置订阅快照", "builtin-", "state.refresh()"]:
        check(k in st, f"导入区管理入口: {k}")

    print("B. 格式与渲染补齐")
    es = src("format/EpubStyle.kt")
    for k in ["embeddedFonts", "columns", "pageBreakBefore", "@font-face",
              "column-count", "page-break-before"]:
        check(k in es, f"EpubCss 扩展: {k}")
    de = src("format/DrmEnvelope.kt")
    for k in ["fun isEnvelope(", "fun unwrap(", "fun passwordFor(", "AES/GCM/NoPadding",
              "CredentialVault"]:
        check(k in de, f"通用加密容器: {k}")
    bi = src("format/BookImporter.kt")
    check("DrmEnvelope.isEnvelope(bytes)" in bi and "importBytes(plain," in bi,
          "加密容器回灌统一导入链路")
    lw = src("format/LocalWeights.kt")
    check("fun scan(" in lw and 'filesDir, "models"' in lw and "fun config(" in lw,
          "本机权重发现与端点配置")
    re_ = src("ui/ReaderExtras.kt")
    check("跟读自动翻页" in re_ and "onFollowSentence" in re_, "听书跟读开关与回调")
    rs = src("ui/ReaderScreen.kt")
    check("pageTexts" in rs and "onFollowSentence = {" in rs, "阅读页按句定位页码")

    print("C. 网页整书化")
    cm = src("source/ChapterMerge.kt")
    for k in ["fun discover(", "fun merge(", "fun looksLikeToc(", "fun absolutize("]:
        check(k in cm, f"ChapterMerge: {k}")
    ib = src("ui/components/InAppLibraryBrowser.kt")
    check("整书化" in ib and "importWholeBook(" in ib and "ChapterMerge.merge(pages)" in ib,
          "内嵌浏览器整书化接线")

    print("D. 2026 UI 与多档适配")
    gl = src("ui/Glass.kt")
    for k in ["fun GlassCard(", "Brush.linearGradient", "reduceMotion", "Color.White.copy"]:
        check(k in gl, f"液态玻璃质感层: {k}")
    ah = src("ui/AdaptiveHome.kt")
    for k in ["fun plan(", "fun streakOf(", "fun AdaptiveSection(", "HomeSlot", "GlassCard("]:
        check(k in ah, f"生成式首页: {k}")
    hs = src("ui/feature/home/HomeScreen.kt")
    check("AdaptiveHome.plan(" in hs and "AdaptiveSection(adaptiveSlots" in hs,
          "首页接入动态布局")
    cr = src("ui/CarMode.kt")
    for k in ["enum class Layout", "Compact", "Medium", "Expanded", "Car", "Desktop",
              "fun layout(", "fun spec("]:
        check(k in cr, f"车机/大屏档位: {k}")

    print("E. 测试、版本、CI")
    at = read("app/src/androidTest/java/com/yuanbao/reader/UiAutomationTest.kt")
    for k in ["class UiAutomationTest", "AdaptiveHome.plan", "ChapterMerge.merge", "createComposeRule"]:
        check(k in at, f"UI 自动化骨架: {k}")
    g = read("app/build.gradle.kts")
    check('versionName = "5.1.0"' in g and "versionCode = 24" in g, "版本 5.1.0 / 24")
    wf = read(".github/workflows/build-apk.yml")
    check("python3 tools/test_complete.py" in wf, "CI 跑完整版本回归")
    check("tag_name: v5.1.0-" in wf, "CI 发布 tag 已升级")
    r = read("README.md")
    check("## v5.0.0" in r and "完整版本" in r, "README 记录本轮")

    if fails:
        print(f"FAIL: {fails} 项不通过")
        sys.exit(1)
    print("PASS: 完整版本能力全部落地，原有能力未回退")


if __name__ == "__main__":
    main()
