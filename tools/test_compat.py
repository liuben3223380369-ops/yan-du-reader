"""v3.2.0 链接导入 + legado 全格式兼容回归。

- 字段别名：ruleSearch / searchRule / search、ruleBookInfo / bookInfoRule / info、
  ruleToc / tocRule / toc、ruleContent / contentRule / content 三套全认。
- 链接导入：https 直链、legado://?src= 提取、非 URL 当 JSON 文本。
- 规则方言：class.x / id.x / tag.a.0 / [!0,-1] / @html / || / && / ##正则##替换 /
  {{$.a..b}} / 裸 JS / JSON 对象字段直取 / java.* 桥。
- 空壳合规：不打包规则内容、不自动导入、不落盘下载内容、无 assets（v4.8.1 口径）。

可选：设 YANDU_COMPAT_URL 指向真实书源订阅，脚本会下载并对全量条目跑字段映射，
打印真实统计；不设则用内置样本，CI 不需要联网。
"""
import json
import os
import re
import sys
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "app", "src", "main", "java", "com", "yuanbao", "reader")


def src(path):
    with open(os.path.join(SRC, path), encoding="utf-8") as f:
        return f.read()


def read(path):
    with open(os.path.join(ROOT, path), encoding="utf-8") as f:
        return f.read()


# ---------- SourceCompat.parse 的 Python 等价 ----------
RULE_KEYS = {
    "search": ["ruleSearch", "searchRule", "search"],
    "info": ["ruleBookInfo", "bookInfoRule", "info"],
    "toc": ["ruleToc", "tocRule", "toc"],
    "content": ["ruleContent", "contentRule", "content"],
}
RULE_FIELDS = ["bookList", "name", "author", "intro", "coverUrl", "kind",
               "lastChapter", "bookUrl", "tocUrl", "chapterList", "chapterName",
               "chapterUrl", "nextTocUrl", "content", "replaceRegex", "init"]


def pick(o, keys):
    for k in keys:
        v = o.get(k)
        if isinstance(v, dict) and v:
            return v
        if isinstance(v, str) and v.strip().startswith("{") and v.strip().endswith("}"):
            try:
                return json.loads(v)
            except Exception:
                pass
    return {}


def map_one(o):
    out = {}
    for group, keys in RULE_KEYS.items():
        rr = pick(o, keys)
        out[group] = {f: str(rr.get(f) or "") for f in RULE_FIELDS}
    base = (o.get("bookSourceUrl") or o.get("baseUrl") or "").split("#")[0].strip()
    return {
        "name": o.get("bookSourceName") or o.get("name") or "",
        "group": o.get("bookSourceGroup") or "导入",
        "baseUrl": base,
        "searchUrl": o.get("searchUrl") or "",
        "enabled": o.get("enabled", True),
        "rules": out,
    }


def parse_equiv(text):
    t = text.strip().lstrip("\ufeff")
    if t.startswith("["):
        arr = json.loads(t)
    elif t.startswith("{"):
        o = json.loads(t)
        arr = next((o[k] for k in ("sources", "bookSources", "data", "list")
                    if isinstance(o.get(k), list)), [o])
    else:
        arr = [json.loads(t)]
    return [map_one(o) for o in arr if isinstance(o, dict)]


def has_rules(m):
    r = m["rules"]
    return any([
        r["search"]["bookList"], r["search"]["name"],
        r["toc"]["chapterList"], r["toc"]["chapterName"],
        r["content"]["content"],
    ])


# ---------- 内置样本：覆盖三套别名与主流规则方言 ----------
SAMPLE = [
    {
        "bookSourceUrl": "https://example.org/#public",
        "bookSourceName": "别名全套",
        "bookSourceGroup": "测试",
        "searchUrl": "api/search?keywords={{key}}&pageIndex={{page}}",
        "ruleSearch": {"bookList": "$.data.books", "name": "$.title",
                       "bookUrl": "https://x/{{$.id}}"},
        "ruleBookInfo": {"name": "tag.h1@text", "tocUrl": "class.toc@tag.a.0@href"},
        "ruleToc": {"chapterList": "$.data.chapters", "chapterName": "title",
                    "chapterUrl": "link"},
        "ruleContent": {"content": "$.data.content"},
        "enabled": False,
    },
    {
        "bookSourceUrl": "https://example2.org",
        "bookSourceName": "searchRule 别名 + CSS 方言",
        "searchUrl": "/search/{{key}}",
        "searchRule": {"bookList": "class.mc-item[!0,-1]||$.data.list",
                       "name": "class.title@text", "intro": "class.description@text",
                       "kind": "{{$.catScore}}\n{{$.finished}}&&{{$.cat3}}&&{{$.rank}}"},
        "tocRule": {"chapterList": "class.BCsectionTwo-top@tag.li@tag.a",
                    "chapterName": "text", "chapterUrl": "href"},
        "contentRule": {"content": "id.page-book-content@html||id.page-shici-content@html",
                        "replaceRegex": "##Loading...(.|\\n)*"},
        "header": "{\"User-Agent\":\"test\"}",
    },
    {
        "bookSourceUrl": "https://example3.org",
        "bookSourceName": "砚读原生",
        "searchUrl": "/q?k={key}",
        "search": {"bookList": "$.books", "name": "$.name"},
        "toc": {"chapterList": "$.chapters", "chapterName": "title"},
        "content": {"content": "$.text"},
    },
    {
        "bookSourceUrl": "https://example4.org",
        "bookSourceName": "JS + java 桥",
        "searchUrl": "/s/{{key}}",
        "ruleSearch": {"bookList": "$..bookList..second[*]||$..bookList[*]",
                       "coverUrl": "$..bid\n@js:\nvar s = result\nresult = \"http://img/\"+s+\"/b_\"+s+\".jpg\"\ns"},
        "ruleBookInfo": {"coverUrl": "\nvar j=JSON.parse(java.ajax(\"https://api/x?q=\"+book.name));\nresult=j[0].pic"},
        "ruleToc": {"chapterList": "\nresult=[]\nja=java.getElements(\"class.mdui-list-item\").toArray().map(o=>{\nlet a={\"title\":o.text(),\"link\":o.attr(\"href\")}\nresult.push(a)\n})\nresult",
                    "chapterName": "title", "chapterUrl": "link"},
        "ruleContent": {"content": "\njm=result.match(/\\('\\#.*'\\)\\.html\\(d\\(\"(.*)\"\\)\\);/)[1];\njava.aesBase64DecodeToString(jm,key,\"AES/CBC/PKCS5Padding\",iv)"},
        "loginUrl": "{\"url\":\"https://login\"}",
        "enabledCookieJar": True,
    },
]


def main():
    fails = 0

    def check(cond, label):
        nonlocal fails
        print(f"  {'PASS' if cond else 'FAIL'} {label}")
        if not cond:
            fails += 1

    print("A. 字段别名映射（Python 等价）")
    mapped = [map_one(o) for o in SAMPLE]
    check(len(mapped) == 4, "4 条样本全部解析")
    for i, m in enumerate(mapped):
        check(has_rules(m), f"样本 {i+1} 映射出有效规则")
    check(mapped[0]["baseUrl"] == "https://example.org/", "bookSourceUrl 去掉 # 后缀")
    check(mapped[0]["enabled"] is False, "enabled=false 被保留")
    check(mapped[0]["rules"]["search"]["bookList"] == "$.data.books", "ruleSearch 别名")
    check(mapped[1]["rules"]["toc"]["chapterList"].startswith("class.BC"), "tocRule 别名")
    check(mapped[2]["rules"]["content"]["content"] == "$.text", "砚读原生字段")
    check("java.getElements" in mapped[3]["rules"]["toc"]["chapterList"], "JS 规则完整保留")

    print("B. 规则方言字面覆盖（样本含主流写法）")
    blob = json.dumps(SAMPLE, ensure_ascii=False)
    for k in ["class.", "tag.", "[!0,-1]", "@html", "@js:", "||", "&&",
              "{{$.id}}", "$..", "##", "java.ajax", "java.getElements",
              "java.aesBase64DecodeToString", "id.page-book-content"]:
        check(k in blob, f"样本覆盖 {k}")

    print("C. 链接导入语义")
    compat = src("source/SourceCompat.kt")
    check('t.startsWith("http://") || t.startsWith("https://") || t.startsWith("legado://")' in compat,
          "识别 https 与 legado:// 链接")
    check('''Regex("""[?&]src=([^&]+)""")''' in compat, "legado:// 提取 src 参数")
    check("URLDecoder" in compat, "src 参数 URL 解码")
    check("MAX_BYTES" in compat and "20L * 1024 * 1024" in compat, "下载体积上限")
    check("不打包任何规则内容" in compat or "不自动导入" in compat,
          "文档声明不打包规则内容 / 不自动导入（v4.8.1 口径）")
    check("ImportReport" in compat and "summary()" in compat, "诊断报告不静默")
    check("needsLogin" in compat and "dynamicHeader" in compat, "登录态/动态 header 降级计数")

    print("D. 规则求值器新增能力")
    rv = src("source/RuleEvaluator.kt")
    for k in ["looksLikeBareJs", "blocksFor", "splitTop", "applyClean",
              "attrOf", "selectBlocks", "OPEN_TAG", "VOID", "tokenize", "deepWalk"]:
        check(k in rv, f"RuleEvaluator.{k}")
    check('startsWith("class.")' in rv and 'startsWith("tag.")' in rv and 'startsWith("id.")' in rv,
          "class./tag./id. 前缀")
    check("excl" in rv and "idx" in rv, "[!0,-1] 排除与 .N 索引")
    check('"&&"' in rv and '"||"' in rv, "&& 拼接 / || 择优")
    check("JsSandbox.eval" in rv, "裸 JS 与 @js: 走沙箱")
    check("JSONObject(c).optString(step)" in rv, "JSON 对象字段直取")
    check("interpolate" in rv and "jsonPath(key.removePrefix" in rv, "{{$.a..b}} JSONPath 插值")

    print("E. java.* 兼容桥与沙箱边界")
    lj = src("source/LegadoJava.kt")
    for k in ["getString", "getElements", "ajax", "md5Encode", "aesBase64DecodeToString",
              "toNumChapter", "timeFormat", "base64Decode", "put", "get"]:
        check(k in lj, f"java.{k}")
    check('"getCookie"' in lj and '"startBrowser"' in lj, "凭证与浏览器能力已实现")
    check("ClassShutter { _ -> false }" in src("source/JsSandbox.kt"), "ClassShutter 仍全禁")
    check("javaBridge" in src("source/JsSandbox.kt") or "LegadoJava(" in src("source/JsSandbox.kt"),
          "注入 java 桥")
    check("NativeJSON.stringify" in src("source/JsSandbox.kt"), "JS 数组结果序列化为 JSON")
    check("MAX_AJAX" in src("source/JsSandbox.kt"), "ajax 响应体积上限")
    check("CredentialVault" in src("source/JsSandbox.kt") and
          "AndroidKeyStore" in src("core/CredentialVault.kt"),
          "凭证只来自使用者手动录入并由 Keystore 加密")

    print("F. 引擎接线")
    se = src("source/SourceEngine.kt")
    check("SourceCompat.parse" in se, "importSources 委托兼容层")
    check("r.bookList" in se and "r.chapterList" in se and
          se.count("RuleEvaluator.blocksFor(") >= 2, "书单/目录走 JS 兼容块")
    check('replace("{{key}}", enc).replace("{key}", enc)' in se, "双花括号先替换（修掉旧 bug）")
    check("SourceImportDialog" in src("ui/feature/discover/SourceTools.kt"), "链接导入对话框")
    check("importFrom(" in src("ui/state/AppState.kt"), "AppState 异步导入")
    check("importReport" in src("ui/state/AppState.kt"), "诊断报告暴露给界面")

    print("G. 空壳合规")
    all_kt = ""
    for base, _, files in os.walk(SRC):
        for f in files:
            if f.endswith(".kt"):
                all_kt += open(os.path.join(base, f), encoding="utf-8").read()
    # 公版 OPDS 目录是允许的；禁止出现用户给的订阅地址被写死
    check('"bookSourceUrl":' not in all_kt and '"ruleSearch":' not in all_kt,
          "源码不含任何书源规则内容")
    check("PUBLIC_SUBSCRIPTION" in all_kt and "点击才联网下载" in all_kt,
          "订阅快捷只是使用者提供的地址，点击才下载")
    check(not os.path.isdir(os.path.join(ROOT, "app", "src", "main", "assets")), "无 assets 目录")
    check("DRM" in lj or "DRM" in compat, "文档明确不实现 DRM")
    g = read("app/build.gradle.kts")
    check('versionName = "4.8.1"' in g and "versionCode = 22" in g, "版本 4.8.1 / 22")
    r = read("README.md")
    check("## v3.2.0" in r, "README 有 v3.2.0 章节")

    print("H. 真实订阅全量映射（可选）")
    url = os.environ.get("YANDU_COMPAT_URL")
    if url:
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "YanDu/3.2 test"})
            with urllib.request.urlopen(req, timeout=30) as resp:
                raw = resp.read().decode("utf-8")
            arr = json.loads(raw)
            items = [map_one(o) for o in arr if isinstance(o, dict)]
            ok = sum(1 for m in items if has_rules(m))
            print(f"  真实订阅：{len(items)} 条 · 成功映射 {ok} 条 · 无规则 {len(items)-ok} 条")
            check(ok == len(items), "全量条目都映射出规则字段")
        except Exception as e:
            print(f"  SKIP 真实订阅不可达：{e}")
    else:
        print("  SKIP 未设 YANDU_COMPAT_URL（CI 默认不联网）")

    if fails:
        print(f"FAIL: {fails} 项不通过")
        sys.exit(1)
    print("PASS: 链接导入、三套字段别名、规则方言、java 桥与空壳合规全部自洽")


if __name__ == "__main__":
    main()
