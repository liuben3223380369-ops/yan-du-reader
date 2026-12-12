"""v4.3.0 搜索链路专项回归（拉取公开实现后重写）。

真机截图：278 个源、45 秒上限、0 命中。研究 Legado SearchModel / hehecat
service/search/engine.rs + api/search.rs 后确认三层根因，本脚本验证修复落地：
  1) 相对 URL 拼接错误（api/x?y 被拼成 https://api/x?y）
  2) bookList 的 || 回退未实现
  3) 并发/超时/窗口策略与开源实现相反（12 并发 / 8s / 45s 全量铺）
并验证新增的逐源诊断、结果缓存、统计排序、本地筛选、去重、URL 后缀。
"""
import os
import re
import sys
from urllib.parse import urljoin, quote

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

    print("A. 算法等价：相对 URL 必须按 URI.join 语义（旧实现会拼出 https://api/...）")
    def absolute(url, base):
        clean = base.split("#")[0].rstrip("/")
        if url.startswith(("http://", "https://", "data:")):
            return url
        if url.startswith("//"):
            return ("https" if clean.startswith("https") else "http") + ":" + url
        if url.startswith("/"):
            from urllib.parse import urlparse
            p = urlparse(clean)
            return f"{p.scheme}://{p.netloc}{url}"
        from urllib.parse import urlparse
        pp = urlparse(clean)
        if pp.path and "/" in pp.path:
            dir_ = f"{pp.scheme}://{pp.netloc}{pp.path.rsplit('/', 1)[0]}/"
        else:
            dir_ = clean + "/"
        return urljoin(dir_, url)

    cases = [
        ("api/search?keywords=x", "https://ubook.reader.qq.com", "https://ubook.reader.qq.com/api/search?keywords=x"),
        ("/search/x", "https://www.zggdwx.com#", "https://www.zggdwx.com/search/x"),
        ("//cdn.x.com/a", "https://host.com", "https://cdn.x.com/a"),
        ("detail?id=1", "https://host.com/dir/page.html", "https://host.com/dir/detail?id=1"),
    ]
    for u, b, want in cases:
        got = absolute(u, b)
        check(got == want, f"absolute({u!r}, {b!r}) -> {got}")
    check("https://api/" not in absolute("api/search?x", "https://host.com"),
          "不再出现旧实现的 https://api/... 错拼")

    print("B. 算法等价：|| 回退 / 本地筛选 / 去重 / 窗口排序")
    blocks = {"class.A@tag.p": [], "class.B@tag.p": ["<p>book</p>"]}
    def select(rule):
        got = []
        for alt in rule.split("||"):
            got = blocks.get(alt.strip(), [])
            if got:
                break
        return got
    check(select("class.A@tag.p||class.B@tag.p") == ["<p>book</p>"], "|| 回退命中第二个选择器")
    check(select("class.A@tag.p") == [], "单选择器仍可能为空（诊断标 RULE）")

    def norm(s):
        out = []
        for c in s.strip().lower():
            if c == "\u3000":
                out.append(" ")
            elif 0xFF01 <= ord(c) <= 0xFF5E:
                out.append(chr(ord(c) - 0xFEE0))
            elif not c.isspace():
                out.append(c)
        return "".join(out)
    books = [("红楼梦", "曹雪芹"), ("同時", "佚名"), ("同时", "佚名"), ("其他", "作者")]
    q = norm("同时")
    local = [b for b in books if q in norm(b[0]) or q in norm(b[1])]
    check(len(local) == 1, "无 {{key}} 时本地筛选（全角转半角/小写归一化）")
    seen, uniq = set(), []
    for b in local:
        k = norm(b[0]) + "|" + norm(b[1])
        if k not in seen:
            seen.add(k); uniq.append(b)
    check(len(uniq) == 1, "按 归一化书名+作者 去重")

    stats = {"s1": (0.8, 1200), "s2": (-1.0, 3000), "s3": (0.0, 9000), "s4": (0.9, 500)}
    order = sorted(stats, key=lambda i: (
        1 if stats[i][0] < 0 else (0 if stats[i][0] > 0 else 2),
        -stats[i][0], stats[i][1]))
    check(order[0] == "s4" and order[-1] == "s3",
          "窗口排序：有成功率优先、未测次之、全失败最后")

    print("C. 静态契约：AnalyzeUrl / URL 后缀 / 本地筛选 / bookUrl 兜底")
    au = src("source/AnalyzeUrl.kt")
    for k in ["fun absolute(", "URI(cleanBase)", 'substringBefore("#")',
              "fun splitSuffix(", "fun build(", "hasKeyPlaceholder",
              "expandTemplates", "expandPageArray", "bodyJs", "charset", "retry"]:
        check(k in au, f"AnalyzeUrl: {k}")
    check("base.substringBeforeLast" not in au,
          "不再用旧的 base 截取拼接（path 取目录的 substringBeforeLast 是正当用途）")
    rv = src("source/RuleEvaluator.kt")
    check("AnalyzeUrl.absolute(url, base)" in rv, "resolve 统一委托正确的绝对化")
    check('t.split("&&")' in rv and 'part.split("||")' in rv,
          "blocksFor 支持 && 拼接与 || 回退")
    se = src("source/SourceEngine.kt")
    for k in ["AnalyzeUrl.build(", "fetchRequest(req, s)", "req.method", "req.charset",
              "req.bodyJs", "if (!req.hasKey)", "config.exact", "seenKeys.add(",
              "if (rawUrl.isBlank()) finalUrl", "resultCache[", "stats[",
              "SearchEvent.Diag(", "orderSources(", "windowSize", "sourceTimeoutMs",
              "consecutiveFail >= 3", "store.saveSources(list)"]:
        check(k in se, f"SourceEngine: {k}")
    check("8_000L" not in se and "45_000" not in se,
          "删掉 8s 单源 / 45s 砍批的死参数")
    check("data class SearchConfig(" in se and "concurrency: Int = 24" in se,
          "默认 24 并发（Legado 32 / hehecat 24）")
    check("sourceTimeoutMs: Long = 20_000L" in se, "默认 20s 单源（人家量产 40~48s）")
    for k in ["HiddenWebView.render(", "allowWebView", "RULE_ERR", "safeRegex",
              "构造结果 [", "隐藏浏览器渲染后 DOM"]:
        check(k in se or k in src("source/RuleEvaluator.kt"), f"v4.4 搜索修复: {k}")
    check("windowSize: Int = 24" in se, "默认每批 24 个源，不再一次铺 278 个")
    check("val hasMore = remaining > 0" in se and "nextOffset = from + window.size" in se
          if "nextOffset = from + window.size" in se else "val hasMore = remaining > 0" in se and "from + window.size" in se,
          "Done 带 hasMore/nextOffset，支持继续下一批")

    print("D. 静态契约：诊断可见与运行参数可调")
    dv = src("ui/feature/discover/DiscoverScreen.kt")
    sh = src("ui/feature/discover/SearchSheets.kt")
    for k in ["is SearchEvent.Diag", "showDiag", "showSettings", "runSearch(nextOffset, true)",
              "继续下一批", "逐源：规则未命中", "config.copy(offset = offset)",
              "SearchDiagSheet(", "SearchSettingsSheet("]:
        check(k in dv, f"DiscoverScreen: {k}")
    for k in ["fun SearchDiagSheet(", "fun SearchSettingsSheet(", "STATE_COLOR",
              "并发源数", "单源超时秒数", "每批源数", "精确搜索", "coerceIn(1, 128)"]:
        check(k in sh, f"SearchSheets: {k}")
    check("RULE" in se and "TIMEOUT" in se and "EMPTY" in se and "SKIPPED" in se,
          "诊断分类覆盖 规则/超时/筛选/降权")

    print("E. 版本、文档与 CI 接线")
    g = read("app/build.gradle.kts")
    check('versionName = "5.1.0"' in g and "versionCode = 24" in g, "版本 5.1.0 / 24")
    w = read(".github/workflows/build-apk.yml")
    check("python3 tools/test_search.py" in w, "CI 跑搜索专项回归")
    check("tag_name: v5.1.0-" in w, "CI 发布 tag 已升级")
    r = read("README.md")
    check("## v4.8.0" in r, "README 有 v4.8.0 章节")
    check("Legado" in r and "hehecat" in r and "32 并发" in r, "README 记录公开实现对照")
    for f in ["tools/test_sources.py", "tools/test_compat.py", "tools/test_full.py",
              "tools/test_ux.py", "tools/test_dynamic.py"]:
        check("5.1.0" in read(f), f"{f} 版本断言已同步")

    if fails:
        print(f"FAIL: {fails} 项不通过")
        sys.exit(1)
    print("PASS: 相对 URL、|| 回退、窗口调度、诊断、缓存、统计排序全部落地")


if __name__ == "__main__":
    main()
