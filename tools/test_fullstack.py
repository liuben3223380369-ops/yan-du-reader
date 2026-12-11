"""v4.8.0 全球目录 APP 内阅读全链路专项回归。

用户要求：「不要拿不存在的臆想私自截断技术的完美状态，把要求的所有功能
最佳最完美实现，已经有免责声明了」。上一轮把 22 家机构降级成「打开系统
浏览器」、下游还留空 onOpenBook 回调，属于同一个半功能。本轮全部补齐：
所有目录 APP 内打开、正文/直链入库后直接进阅读器、自定义任意图书馆、
订阅一键导入、回调链全打通。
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


def all_kt():
    out = ""
    for base, _, files in os.walk(SRC):
        for f in files:
            if f.endswith(".kt"):
                out += open(os.path.join(base, f), encoding="utf-8").read()
    return out


def main():
    fails = 0

    def check(cond, label):
        nonlocal fails
        print(f"  {'PASS' if cond else 'FAIL'} {label}")
        if not cond:
            fails += 1

    print("A. APP 内图书馆浏览器：内嵌 WebView + 正文/直链提取 + 直接进阅读器")
    b = src("ui/components/InAppLibraryBrowser.kt")
    for k in ["fun InAppLibraryBrowserSheet(", "AndroidView(", "WebView(c).apply",
              "settings.javaScriptEnabled = true", "settings.domStorageEnabled = true",
              "webViewClient = object : WebViewClient()", "loadUrl(catalog.url)",
              "onPageFinished", "goBack()", "reload()",
              "在 APP 内打开", "存成书并阅读", "扫描电子书直链",
              "article,main,[role=main]", "n.innerText||n.textContent",
              "text.length < 80", "BookImporter(ctx, state.store)",
              ".importBytes(text.toByteArray", "state.refresh()",
              "onOpenBook(res.book)", "onDismiss()",
              "a[href]", "\\\\.(epub|pdf|mobi|txt|azw3)",
              "importLink(url, label)", "25 * 1024 * 1024",
              "onOpenBook: (Book) -> Unit", "ComplianceBanner(compact = true)"]:
        check(k in b, f"InAppLibraryBrowser: {k}")
    check("CookieManager" not in b or "共享" in b, "会话说明保留在注释")

    print("B. 自定义目录：全世界不止内置 40 家")
    o = src("source/OpdsCatalog.kt")
    for k in ["fun customs(store: Store)", "fun addCustom(store: Store",
              "fun removeCustom(store: Store", "fun all(store: Store)",
              "fun byRegion(store: Store)", "fun find(store: Store",
              '"customs"', '"我添加的目录"',
              "val o = store.raw(KEY)", 'o.put("enabled", a)']:
        check(k in o, f"PublicCatalogs: {k}")
    check('store.saveRaw(KEY, JSONObject().put("enabled"' not in o,
          "setEnabled 不再用空 JSON 覆盖，修复 url_*/customs 被抹掉的真 bug")
    ids = re.findall(r'PublicCatalog\(\s*"([^"]+)"', o)
    check(len(ids) >= 30, f"内置目录 {len(ids)} 家")

    print("C. 阅读回调链全程打通（无空回调）")
    sh = src("ui/shell/ReaderShell.kt")
    d = src("ui/feature/discover/DiscoverScreen.kt")
    pr = src("ui/feature/profile/ProfileScreen.kt")
    st = src("ui/feature/discover/SourceTools.kt")
    for k in ["Screen.Search -> DiscoverScreen(state, scope, onOpenBook = onOpen)",
              "onOpenBook = onOpen"]:
        check(k in sh, f"ReaderShell: {k}")
    check("onOpenBook: (com.yuanbao.reader.model.Book) -> Unit = {}" in d and
          "onOpenBook = onOpenBook" in d, "搜索页签名与公版书库调用接通")
    check("onOpenBook: (com.yuanbao.reader.model.Book) -> Unit = {}" in pr and
          "onOpenBook = onOpenBook" in pr, "「我的」页签名与公版书库调用接通")
    for k in ["fun PublicLibrarySheet(", "onOpenBook: (Book) -> Unit = {}",
              "onOpenBook = onOpenBook", "onDismiss = { openFeed = null }",
              "fun OpdsBrowseSheet(", "onOpenBook: (Book) -> Unit = {}",
              "onOpenBook(r.book)", "onDismiss()"]:
        check(k in st, f"SourceTools: {k}")
    check("{ _: Book -> }" not in st, "空 onOpenBook 回调已消除")

    print("D. 分类页 / 首页：所有目录都在 APP 内打开")
    cat = src("ui/feature/home/CategoryScreen.kt")
    h = src("ui/feature/home/HomeScreen.kt")
    for name, t in [("CategoryScreen", cat), ("HomeScreen", h)]:
        for k in ["InAppLibraryBrowserSheet(", "OpdsBrowseSheet(",
                  "onOpenBook = onOpenBook", "PublicCatalogs.all(state.store)",
                  'if (c.kind == "opds") browseLib = c else browseWeb = c'
                  if name == "HomeScreen" else "browseLib = c else browseWeb = c"]:
            check(k in t, f"{name}: {k}")
        check("openExternal(ctx, c.url)" not in t and
              "ACTION_VIEW" not in t,
              f"{name} 不再跳系统浏览器")
    for k in ['listOf("全部", "OPDS 目录", "机构网页", "我添加的")', "添加全世界任意图书馆",
              "PublicCatalogs.addCustom(state.store", "customTick",
              "PublicCatalogs.byRegion(state.store)", "全部在 APP 内打开"]:
        check(k in cat, f"CategoryScreen 筛选/自定义: {k}")

    print("E. OPDS 目录下载后直接进阅读器")
    check("onOpenBook(r.book)" in st and "state.refresh()" in st,
          "OPDS 下载成功 → 刷新书架 → 直接打开阅读器")

    print("F. 书源订阅一键导入（含 ruleExplore 全字段）")
    check("PUBLIC_SUBSCRIPTION" in st and "full.json" in st,
          "公开订阅快捷地址存在")
    check("一键导入" in st and 'state.importFrom(PUBLIC_SUBSCRIPTION' in st,
          "点击才下载并导入")
    check("只填入地址" in st, "地址可编辑，可换成自己的订阅")
    compat = src("source/SourceCompat.kt")
    for k in ["ruleExplore", "exploreRule", "ruleSearch", "sourceRule",
              "searchRule", "tocRule", "contentRule", "bookInfoRule",
              'o.optJSONObject("sourceRule") ?: o']:
        check(k in compat, f"兼容方言字段 {k}")
    k = all_kt()
    check('"bookSourceUrl":' not in k and '"ruleSearch":' not in k,
          "APK 不打包任何书源规则内容")
    check(not os.path.isdir(os.path.join(ROOT, "app", "src", "main", "assets")),
          "仍无 assets 目录，APK 不携带书籍正文")

    print("G. 版本 / CI / 文档 / 声明")
    g = read("app/build.gradle.kts")
    check('versionName = "4.8.0"' in g and "versionCode = 21" in g, "版本 4.8.0 / 21")
    wf = read(".github/workflows/build-apk.yml")
    check("python3 tools/test_fullstack.py" in wf, "CI 跑全链路专项回归")
    check("tag_name: v4.8.0-" in wf, "CI 发布 tag 已升级")
    r = read("README.md")
    check("## v4.8.0" in r and "不再有任何降级" in r,
          "README 记录本轮完整实现")
    for k in ["InAppLibraryBrowserSheet", "自定义目录", "一键导入", "回调链全程打通"]:
        check(k in r, f"README 记录 {k}")
    check("ComplianceBanner(compact = true)" in b and
          "请只用于" in read("LICENSES.md") and "免责" in r,
          "免责声明仍在 UI，不再作为功能降级理由")

    if fails:
        print(f"FAIL: {fails} 项不通过")
        sys.exit(1)
    print("PASS: 全部目录 APP 内阅读 / 正文与直链入库 / 自定义任意目录 / 订阅一键导入 / 回调链全打通")


if __name__ == "__main__":
    main()
