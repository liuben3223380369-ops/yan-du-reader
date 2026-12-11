"""v4.8.0 全球图书馆目录专项回归。

用户问「为什么不链接全世界各大图书馆免费阅读公开书籍」。
核对结论：上轮只列 13 张「打开网页」的机构卡片，没接上工程里已有的
App 内 OPDS 浏览 → 搜索 → 下载入库链路；而且「免费」不等于「公版」：
HathiTrust 全文需机构 OAuth、DOAB 只做发现服务不托管全文、Trove 商业书
需借书证、Gallica 对非浏览器 UA 回 403、青空文庫只支持 HTTP。
本轮把全球目录按「App 内可读 OPDS / 官方网页」两类接实，并逐条标注坑。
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


def main():
    fails = 0

    def check(cond, label):
        nonlocal fails
        print(f"  {'PASS' if cond else 'FAIL'} {label}")
        if not cond:
            fails += 1

    print("A. 全球目录单一数据源（>=30 家，按大洲分组，两类标注）")
    o = src("source/OpdsCatalog.kt")
    ids = re.findall(r'PublicCatalog\(\s*"([^"]+)"', o)
    check(len(ids) >= 30, f"目录数量 {len(ids)} 家（>=30）")
    check(len(set(ids)) == len(ids), "目录 id 不重复")
    for k in ["val region: String", 'val kind: String = "opds"',
              "val caveat: String", "val userAgent: String",
              "fun byRegion(store: Store)", "val opdsCount: Int", "val webCount: Int",
              "fun addCustom(store: Store", "fun removeCustom(store: Store",
              "fun customs(store: Store)", "fun all(store: Store)"]:
        check(k in o, f"PublicCatalog / PublicCatalogs: {k}")
    for region in ["国际 / 聚合", "欧洲", "北美", "亚洲 / 中文", "大洋洲"]:
        check(f'region = "{region}"' in o or f'"{region}"' in o,
              f"覆盖区域 {region}")

    print("B. 真实坑逐条标注，不粉饰成「都能免费读」")
    for k in ["2027 年停用 XML 版 OPDS", "仅对赞助者开放",
              "对普通 HTTP 客户端回 403", "浏览器 UA",
              "只支持 HTTP", "全文 Data API 需机构 OAuth",
              "只做发现服务，本身不托管全文", "商业版权书仍需本地图书馆借书证",
              "元数据 CC0，但媒体权利因贡献机构而异"]:
        check(k in o, f"caveat: {k}")
    check('userAgent = "Mozilla/5.0' in o, "Gallica 按目录下发浏览器 UA")
    check("Flibusta" in o and "lib.rus.ec" in o and "The Anarchist Library" in o,
          "明确排除版权状态不清的书源（注释说明，不收录）")
    check("不编造地址" in o, "核不到可靠免登录 OPDS 的语种不编造")

    print("C. 默认关闭 / 可自检 / 可覆盖地址（合规底线）")
    for k in ["默认全部不启用", "fun enabled(store: Store)",
              "fun setEnabled(store: Store", "fun urlOf(store: Store",
              "fun saveUrl(store: Store", 'private const val KEY = "opds.json"']:
        check(k in o, f"PublicCatalogs: {k}")
    check("装完不自动联网" in o or "默认空" in o, "装完不自动联网")
    a = os.path.join(ROOT, "app", "src", "main", "assets")
    check(os.path.exists(os.path.join(a, "default_sources.json")),
          "内置订阅快照随包提供")

    print("D. OPDS 客户端：UA 下发与 &amp; 实体还原")
    for k in ["suspend fun fetch(", "userAgent: String = """,
              "userAgent.ifBlank", "suspend fun check(url: String, userAgent",
              'href.replace("&amp;", "&")', "0 字节文件",
              "disallow-doctype-decl", "parseJsonFeed"]:
        check(k in o, f"OpdsCatalog: {k}")

    print("E. 公版书库 sheet：分组 / 滚动 / 两类动作")
    st = src("ui/feature/discover/SourceTools.kt")
    for k in ["fun PublicLibrarySheet(", "全球公版书库",
              "PublicCatalogs.byRegion(state.store).forEach", "verticalScroll(rememberScrollState())",
              "client.check(url, c.userAgent)", "c.caveat.isNotBlank()",
              'if (c.kind == "opds")', "APP 内打开", "PUBLIC_SUBSCRIPTION",
              "Triple(c.name, url, c.userAgent)",
              "fun OpdsBrowseSheet(", "userAgent: String = """,
              "client.fetch(navStack.last().second, navStack.last().second, userAgent)",
              "title = target.first, url = target.second, userAgent = target.third"]:
        check(k in st, f"SourceTools: {k}")
    check("import android.content.Intent" in st, "web 类跳转所需 Intent 已导入")

    print("F. 分类页：App 内可读 / 官方网页筛选与直接浏览")
    cat = src("ui/feature/home/CategoryScreen.kt")
    for k in ["全球公开书库 · ${PublicCatalogs.all(state.store).size} 家 · 全部在 APP 内打开",
              "全部在 APP 内打开", "OPDS 目录", "机构网页",
              "PublicCatalogs.byRegion(state.store)", "PublicCatalogs.setEnabled(state.store, c.id, true)",
              "PublicCatalogs.addCustom(state.store", "添加全世界任意图书馆",
              "OpdsBrowseSheet(", "InAppLibraryBrowserSheet(",
              "userAgent = c.userAgent", "onOpenBook = onOpenBook",
              "c.caveat.isNotBlank()"]:
        check(k in cat, f"CategoryScreen: {k}")
    check("openExternal(ctx, ins.url)" not in cat,
          "旧版「只打开网页」的机构卡片已移除")

    print("G. 首页：全球计数与 OPDS 一键直达")
    h = src("ui/feature/home/HomeScreen.kt")
    for k in ["全球公开书库", "PublicCatalogs.all(state.store)",
              "PublicCatalogs.setEnabled(state.store, c.id, true)",
              "OpdsBrowseSheet(", "InAppLibraryBrowserSheet(",
              "onOpenBook = onOpenBook", "userAgent = c.userAgent"]:
        check(k in h, f"HomeScreen: {k}")
    check("PublicDomainBooks.institutions.take(5)" not in h,
          "首页不再只列打开网页的旧卡片")

    print("H. 机构清单派生自同一份数据，消除两份割裂")
    c = src("catalog/PublicDomainBooks.kt")
    check("get() = com.yuanbao.reader.source.PublicCatalogs.defaults.map" in c,
          "institutions 派生自 PublicCatalogs.defaults（单一数据源）")
    check("val institutions = listOf(" not in c, "不再维护第二份机构清单")

    print("I. 版本、CI、文档与许可证")
    g = read("app/build.gradle.kts")
    check('versionName = "5.0.0"' in g and "versionCode = 23" in g, "版本 5.0.0 / 23")
    wf = read(".github/workflows/build-apk.yml")
    check("python3 tools/test_libraries.py" in wf, "CI 跑全球书库专项回归")
    check("tag_name: v5.0.0-" in wf, "CI 发布 tag 已升级")
    r = read("README.md")
    check("## v4.8.0" in r and "为什么不链接全世界" in r,
          "README 直接回答用户问题并记录调研结论")
    for k in ["HathiTrust", "DOAB", "Trove", "Gallica", "青空文庫", "2027"]:
        check(k in r, f"README 记录 {k} 的真实边界")
    lic = read("LICENSES.md")
    check("全球公开目录" in lic and "不缓存" in lic,
          "许可证白名单说明只链接目录地址、不缓存正文")
    for f in ["tools/test_sources.py", "tools/test_home.py", "tools/test_deep.py"]:
        check("5.0.0" in read(f), f"{f} 版本断言已同步")

    if fails:
        print(f"FAIL: {fails} 项不通过")
        sys.exit(1)
    print("PASS: 全球目录接入 App 内 OPDS / 真实边界标注 / 单一数据源 / 默认关闭全部落地")


if __name__ == "__main__":
    main()
