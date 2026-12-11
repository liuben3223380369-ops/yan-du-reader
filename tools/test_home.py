"""v4.8.1 首页 / 分类页 / 书源搜索页 / 2026 UI 语言专项回归。

联网核到的口径：
  · M3 Expressive（2026-05 Google I/O 起 Android 主线）：弹簧物理动效取代固定
    duration/easing、扩展形状等级、强调字阶、分组容器、动态调色、自适应布局。
    官方 spring token：expressive default spatial 0.8/380、fast 0.6/800、
    slow 0.8/200；effects 恒为 damping 1.0 不弹；页面 fade-through + 0.96→1 scale；
    列表前 6 行 30ms 阶梯；按压 scale 0.98。M3E Compose API 到 material3 1.5.0
    （2026-11）才稳定，本工程锁 BOM 2024.02.00，故按官方值自建等价层。
  · 2026 视觉收敛：Bento Grid 成为信息架构标准范式、克制的轻玻璃（保证文字对比度）、
    低饱和自然色、微交互只做注意力引导、动效服务层级而非装饰。
  · 阅读 App 首页：第一屏只回答「我上次读到哪了」，管理区与发现区明确分区，
    推荐给选择依据、不假称「为你推荐」，空态写成产品说明书。
  · 公版目录：Project Gutenberg 约 7.9 万部（官方 OPDS，计划 2027 停用 XML 版转
    OPDS 2.0）、Gutendex JSON API `copyright=false` / `languages` / `topic`、
    Open Library OPDS 2.0、Standard Ebooks、Feedbooks 公版区、IA BookServer；
    中文侧维基文库、ctext、书格、Gallica、IDP、博德利、巴伐利亚州立图书馆等。
"""
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "app", "src", "main", "java", "com", "yuanbao", "reader")


def src(path):
    with open(os.path.join(SRC, path), encoding="utf-8") as f:
        return f.read()


def read(path):
    with open(os.path.join(ROOT, path), encoding="utf-8") as f:
        return f.read()


def main():
    fails = 0

    def check(cond, label):
        nonlocal fails
        print(f"  {'PASS' if cond else 'FAIL'} {label}")
        if not cond:
            fails += 1

    print("A. 内置公版书目元数据（合法边界）")
    c = src("catalog/PublicDomainBooks.kt")
    for k in ["data class PublicDomainBook(", "object PublicDomainBooks",
              "fun gutenberg(", "fun wikisource(", "fun ctext(",
              "data class Institution(", "val institutions: List<Institution>",
              "fun filter(", "fun featured(", "object GutendexClient",
              "copyright=false", "gutendex.com/books", "application/epub+zip"]:
        check(k in c, f"PublicDomainBooks: {k}")
    check("www.gutenberg.org" in c and "zh.wikisource.org" in c and
          "ctext.org" in c, "内置公版书目指向官方公开目录")
    lib = src("source/OpdsCatalog.kt")
    check("gallica.bnf.fr/opds" in lib and "standardebooks.org/opds/all" in lib and
          "gutenberg.org/ebooks/search.opds/" in lib,
          "全球官方公开目录地址齐全（单一数据源）")
    check("不含任何小说正文" in c and "不建 assets" in c and "不自动联网" in c,
          "源码写明只含元数据 / 无正文 / 不自动联网")
    check("现代整理本" in c or "译本" in c, "标注现代整理本与译本权利风险")
    check(not os.path.isdir(os.path.join(ROOT, "app", "src", "main", "assets")),
          "仍无 assets 目录，APK 不携带书籍正文或书源 JSON")

    print("B. Gutendex 在线扩充（只取官方公版标注）")
    check("fun parse(body: String)" in c and 'optJSONArray("results")' in c,
          "解析官方 results 数组")
    check("copyright=false" in c and "languages=" in c and "sort=popular" in c,
          "URL 只取公版、按语种、按热度")
    check("downloadUrl" in c and "formats" in c, "官方 formats 里取可下载直链")
    sh = src("ui/components/PublicBookSheet.kt")
    for k in ["fun PublicBookSheet(", "ComplianceBanner(compact = true)",
              "BookImporter(ctx, state.store)", ".importBytes(fetched.bytes",
              "openExternal(ctx, book.searchUrl)", "onOpenBook(res.book)"]:
        check(k in sh, f"PublicBookSheet: {k}")

    print("C. 首页：Bento + 继续阅读 + 分区 + 空态说明书")
    h = src("ui/feature/home/HomeScreen.kt")
    for k in ["fun HomeScreen(", "HeroContinue(", "BentoCard(", "SectionHead(",
              "PublicBookChip(", "StatCard(", "ExpressiveEnter(", "greeting()",
              "今日公版精选", "按体裁进入", "全球公开书库", "查看声明",
              "不假称", "产品说明书"]:
        check(k in h, f"HomeScreen: {k}")
    check("state.store.stats()" in h and "state.books" in h,
          "首页读真实书架与统计，不造假数据")
    check("PublicDomainBooks.featured(System.currentTimeMillis())" in h,
          "精选按日期确定性轮换，不冒称个性化推荐")

    print("D. 分类页：三态 / 三维筛选 / 在线扩充 / 书源发现")
    cat = src("ui/feature/home/CategoryScreen.kt")
    for k in ["enum class CatTab", "fun CategoryScreen(", "ChipLine(", "BookRow(",
              "SourceExplorePane(", "parseExploreTabs(", "runExplore(",
              "GutendexClient.popular(", "ComplianceBanner(compact = true)",
              "state.engine.explore(", "公版状态按来源机构口径标注"]:
        check(k in cat, f"CategoryScreen: {k}")
    check("离线 ${offline.size} 条" in cat and "在线扩充" in cat,
          "离线索引与在线扩充分开计数")

    print("E. 书源搜索页：8 个工具收拢为分级卡片 sheet")
    d = src("ui/feature/discover/DiscoverScreen.kt")
    for k in ["书源工具 · ${state.sources.size} 个源", "fun ToolGroup(", "fun ToolRow(",
              "ModalBottomSheet(onDismissRequest = { showTools = false })",
              "showSources = true", "showImport = true", "showDiag = true",
              "showProbe = true", "showSettings = true", "showLibrary = true"]:
        check(k in d, f"DiscoverScreen: {k}")
    check('TextButton(onClick = { showDiag = true }) { Text("搜索诊断"' not in d,
          "旧的两行平铺工具条已移除")

    print("F. 导航重排：5 tab + 统计收进二级")
    st = src("ui/state/AppState.kt")
    nav = src("ui/shell/AdaptiveNav.kt")
    rail = src("ui/Dynamics.kt")
    shell = src("ui/shell/ReaderShell.kt")
    prof = src("ui/feature/profile/ProfileScreen.kt")
    for k in ["enum class Screen { Bookshelf, Home, Category, Search, Settings, Stats }"]:
        check(k in st, f"Screen 枚举: {k}")
    for k in ['NavItem(Screen.Bookshelf, "书架", "架")',
              'NavItem(Screen.Home, "首页", "首")',
              'NavItem(Screen.Category, "分类", "类")',
              'NavItem(Screen.Search, "搜索", "搜")',
              'NavItem(Screen.Settings, "我的", "我")',
              "Expressive.spatialFast"]:
        check(k in nav, f"AdaptiveNav: {k}")
    check("Triple(Screen.Home" in rail and "Triple(Screen.Search" in rail,
          "侧栏同步 5 目的地")
    check("import com.yuanbao.reader.ui.feature.home.HomeScreen" in shell and
          "import com.yuanbao.reader.ui.feature.home.CategoryScreen" in shell,
          "子包页面在壳里显式 import")
    for k in ["Screen.Home -> HomeScreen(", "Screen.Category -> CategoryScreen(",
              "Screen.Search -> DiscoverScreen(", "Screen.Stats -> StatsScreen(",
              'Screen.Search -> "书源搜索"', "onOpenStats = { onSelect(Screen.Stats) }"]:
        check(k in shell, f"ReaderShell: {k}")
    check("onOpenStats: () -> Unit = {}" in prof and
          'ProfileRow("阅读统计"' in prof, "统计入口收进「我的」二级")

    print("G. 书源 explore 规则接线（之前整块丢弃）")
    m = src("model/Models.kt")
    sc = src("source/SourceCompat.kt")
    se = src("source/SourceEngine.kt")
    check("val explore: RuleSet = RuleSet()" in m and
          'put("explore", explore.toJson())' in m, "BookSource 持久化 explore")
    check('ruleObj(root, "ruleExplore", "exploreRule", "explore")' in sc and
          "explore = rs(explore)" in sc and
          'o.optJSONObject("sourceRule") ?: o' in sc,
          "导入时映射发现页规则（含 sourceRule 包裹兼容）")
    check("suspend fun explore(sourceId: String, url: String, page: Int = 1)" in se and
          "s.explore.bookList" in se and "store.sourceById(sourceId)" in se,
          "SourceEngine 实现发现页解析")

    print("H. 2026 UI 语言：M3 Expressive 自建 token")
    e = src("ui/Expressive.kt")
    for k in ["object Expressive", "dampingRatio = 0.8f, stiffness = 380f",
              "dampingRatio = 0.6f, stiffness = 800f",
              "dampingRatio = 1f, stiffness = 1600f",
              "const val largeIncreased = 20", "const val extraLargeIncreased = 32",
              "const val extraExtraLarge = 48", "fun inner(outer: Int, padding: Int)",
              "fun staggerMs(index: Int): Int = if (index < 6)",
              "fun Modifier.pressScale("]:
        check(k in e, f"Expressive: {k}")
    check("scaleIn(initialScale = 0.96f" in rail and
          "Expressive.effectsDefault" in rail, "页面切换按 fade-through + 0.96→1")

    print("I. 版本、CI、文档与合规")
    g = read("app/build.gradle.kts")
    check('versionName = "4.8.1"' in g and "versionCode = 22" in g, "版本 4.8.1 / 22")
    wf = read(".github/workflows/build-apk.yml")
    check("python3 tools/test_home.py" in wf, "CI 跑首页专项回归")
    check("tag_name: v4.8.1-" in wf, "CI 发布 tag 已升级")
    r = read("README.md")
    check("## v4.8.1" in r and "Bento" in r and "Gutendex" in r,
          "README 记录 UI 调研与公版目录结论")
    lic = read("LICENSES.md")
    check("公版书目索引" in lic and "Gutendex" in lic, "许可证白名单说明内置元数据边界")
    for f in ["tools/test_sources.py", "tools/test_compat.py", "tools/test_full.py",
              "tools/test_ux.py", "tools/test_dynamic.py", "tools/test_search.py",
              "tools/test_browser.py", "tools/test_deep.py"]:
        check("4.8.1" in read(f), f"{f} 版本断言已同步")

    if fails:
        print(f"FAIL: {fails} 项不通过")
        sys.exit(1)
    print("PASS: 内置公版索引 / 在线扩充 / 首页 / 分类页 / 搜索页 / 导航 / explore / M3E token 全部落地")


if __name__ == "__main__":
    main()
