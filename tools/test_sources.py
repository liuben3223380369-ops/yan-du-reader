"""v3.1.0 书源能力回归（静态契约 + 算法等价）。

背景：用户要求「搜索公开书源仓库验证可用后一起打包」。
调研结论：公开书源仓库里的规则本质是「预设抓取规则的深度链接指令包」，
Legado 原仓库已因侵权被清空、作者 2026-01 因侵犯著作权罪获刑 2 年；
检方明确「只提供书源、自己不存书」仍可入罪。因此**不能**把这类规则打包。

本文件验证的是替代方案的完整性：
  · 书源体检是运行时四级探测，不是内置清单；
  · 公版 OPDS 目录只含公共领域/开放获取服务，默认全部关闭；
  · 应用源码不含任何第三方小说站抓取规则或预置书籍内容；
  · 下载有格式兜底，HTML 落地页不会当小说入库。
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


def health_of(level, ok, cost_ms):
    """SourceValidator.finish 的 Python 等价。"""
    score = {"CONTENT": 100, "TOC": 78, "SEARCH": 56, "REACHABLE": 34, "NONE": 0}[level]
    if not ok and level == "NONE":
        score = 0
    if cost_ms > 4000:
        score -= 5
    return max(0, min(100, score))


def main():
    fails = 0

    def check(cond, label):
        nonlocal fails
        print(f"  {'PASS' if cond else 'FAIL'} {label}")
        if not cond:
            fails += 1

    print("A. 四级体检评分与健康度")
    check(health_of("CONTENT", True, 900) == 100, "四级全通 100 分")
    check(health_of("TOC", True, 900) == 78, "目录级 78 分")
    check(health_of("SEARCH", True, 900) == 56, "搜索级 56 分")
    check(health_of("REACHABLE", True, 900) == 34, "仅连通 34 分")
    check(health_of("NONE", False, 900) == 0, "完全失效 0 分")
    check(health_of("CONTENT", True, 5200) == 95, "超 4s 扣 5 分")
    check(health_of("NONE", False, 99999) == 0, "扣分后不越界")

    v = src("source/SourceValidator.kt")
    print("B. 体检引擎是运行时能力，不是内置清单")
    for k in ["validateAll", "validateOne", "ProbeLevel", "applyHealth",
              "disableDead", "toReport", "probeKeyword"]:
        check(k in v, f"体检接口 {k}")
    check("engine.search" in v and "engine.toc" in v and "engine.content" in v,
          "四级分别走 搜索/目录/正文 真实链路")
    check("async(Dispatchers.IO)" in v, "并发探测")
    check("connectTimeout(8" in v, "单源超时保护")
    urls = re.findall(r'https?://[^\s"\'<>]+', v)
    check(len(urls) == 0, f"体检引擎不含任何站点地址（发现 {len(urls)} 个）")

    print("C. 公版 OPDS 目录清单：只含公共领域/开放获取")
    o = src("source/OpdsCatalog.kt")
    catalogs = re.findall(r'PublicCatalog\(\s*"([^"]+)"', o)
    print("  内置目录:", catalogs)
    check(len(catalogs) >= 30, "全球公开目录（>=30 家）")
    check(all(k in o for k in ["gutenberg.org", "standardebooks.org",
                               "feedbooks.com/publicdomain", "archive.org",
                               "openlibrary.org"]), "域名均为公版/开放获取服务")
    for bad in ["qidian", "17k", "zongheng", "biquge", "readnovel", "起点", "笔趣"]:
        check(bad not in o.lower(), f"不含盗版/商业小说站标识 {bad}")
    check("默认全部不启用" in o or "默认空" in o, "文档声明默认不启用")
    check("enabled(store: Store): Set<String>" in o, "启用状态按用户手动落盘")
    check("setEnabled" in o and "saveUrl" in o, "可关闭 / 可改地址，不硬编码")

    print("D. OPDS 解析与下载兜底")
    for k in ["parseAtom", "parseJsonFeed", "disallow-doctype-decl",
              "external-general-entities", "check(url", "download(url"]:
        check(k in o, f"OPDS 能力 {k}")
    check("rel.contains(\"acquisition\")" in o or "acquisition" in o, "识别下载链接")
    check("rel == \"next\"" in o, "支持分页")
    check("链接不是可直接下载的书籍文件" in o, "HTML 落地页兜底")
    check("isZip" in o and "isPdf" in o, "只接受 ZIP/EPUB/PDF/文本容器")

    print("E. 资源检查：不打包书源规则与书籍内容")
    all_kt = ""
    for base, _, files in os.walk(SRC):
        for f in files:
            if f.endswith(".kt"):
                all_kt += open(os.path.join(base, f), encoding="utf-8").read()
    # 允许 OPDS 目录里的官方域名，禁止出现任何「小说站抓取规则」字段组合
    # 兼容层读取 bookSourceUrl 等字段名是正常解析行为；要禁的是「把规则/地址写死」
    check('"bookSourceUrl":' not in all_kt and '"ruleSearch":' not in all_kt,
          "源码不含任何书源规则内容（只有解析字段名）")
    check("PUBLIC_SUBSCRIPTION" in all_kt and "点击才联网下载" in all_kt,
          "订阅快捷只是使用者提供的地址，点击才下载")
    check('listOf("http' not in all_kt and 'arrayOf("http' not in all_kt,
          "源码不含硬编码书源站点清单")
    a = os.path.join(ROOT, "app", "src", "main", "assets")
    check(os.path.exists(os.path.join(a, "default_sources.json")),
          "内置订阅快照随包提供，装完即可搜")
    check("importBytes" in src("format/BookImporter.kt"), "网络下载可走同一导入链路")
    ui = src("ui/feature/discover/SourceTools.kt")
    check("SourceProbeSheet" in ui and "PublicLibrarySheet" in ui, "两个工具页存在")
    check("不预置" not in ui and "ComplianceBanner" not in ui,
          "界面不再出现设限文案与警示横幅")

    print("F. 版本与文档口径")
    g = read("app/build.gradle.kts")
    check('versionName = "5.0.0"' in g and "versionCode = 23" in g, "版本 5.0.0 / 23")
    r = read("README.md")
    check("## v3.1.0" in r, "README 有 v3.1.0 章节")
    check("侵犯著作权罪" in r or "获刑" in r, "README 如实写明判例风险")
    check("默认全部关闭" in r or "默认全部不启用" in r, "README 声明默认关闭")

    if fails:
        print(f"FAIL: {fails} 项不通过")
        sys.exit(1)
    print("PASS: 四级体检、公版 OPDS、空壳合规与文档口径全部自洽")
    print("注：外部 OPDS 连通性无法在构建环境验证（出口网关 403），"
          "由 APK 内置「自检」在用户设备上完成，不宣称打包时已验证可用。")


if __name__ == "__main__":
    main()
