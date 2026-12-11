"""v4.8.0 深度完善专项回归。

背景：把使用者提供的 82.68MB 安装包改后缀文件做结构层观察后，
逐项补齐可中性实现的技术差距（真 DOM 选择器 / 会话 Cookie / 导入预检 /
渲染稳定性 / 结果卡片密度 / 存储索引），不复制任何业务代码。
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

    print("A. 真 DOM 选择器底座（替换正则级 CSS 近似）")
    g = read("app/build.gradle.kts")
    js = src("source/JsoupSelector.kt")
    rv = src("source/RuleEvaluator.kt")
    check('implementation("org.jsoup:jsoup:1.17.2")' in g, "引入 jsoup 1.17.2 (MIT)")
    for k in ["object JsoupSelector", "fun looksHtml(", "fun plan(", "fun select(",
              "Jsoup.parse(", "doc.select(p.css)", "body > *", "outerHtml()",
              'startsWith("class.")', 'startsWith("id.")', 'startsWith("tag.")',
              "ATTR_EQ", "EXCL", "IDX"]:
        check(k in js, f"JsoupSelector: {k}")
    check("JsoupSelector.select(html, selRaw)" in rv and
          "selectBlocksLegacy(html, selRaw)" in rv,
          "RuleEvaluator 优先 DOM、失败降级 legacy")
    check("-keep class org.jsoup.**" in read("app/proguard-rules.pro"),
          "R8 保留 jsoup")
    check("| jsoup | 1.17.2 | MIT |" in read("LICENSES.md"), "许可证白名单已登记")

    print("B. 按域会话 Cookie 容器")
    cj = src("source/DomainCookieJar.kt")
    for k in ["class DomainCookieJar(private val store: Store) : CookieJar",
              "override fun saveFromResponse", "override fun loadForRequest",
              "Cookie.parse(url, raw)", "it.matches(url)", "Max-Age=",
              "fun hosts()", "fun clear(", "fun headerFor("]:
        check(k in cj, f"DomainCookieJar: {k}")
    se = src("source/SourceEngine.kt")
    ac = src("core/AppContainer.kt")
    for k in ["private var client: OkHttpClient", "fun attachCookieJar(",
              "cookieJarRef", "YanDu/4.5"]:
        check(k in se, f"SourceEngine: {k}")
    check("val cookieJar = DomainCookieJar(store)" in ac and
          "it.attachCookieJar(cookieJar)" in ac and
          "HiddenWebView.sessionCookieProvider" in ac,
          "AppContainer 注入 CookieJar 并与 WebView 共享会话")

    print("C. 导入时规则兼容预检（不再等搜完才知道）")
    au = src("source/RuleCompatAudit.kt")
    sc = src("source/SourceCompat.kt")
    for k in ["enum class CompatLevel", "data class CompatStats", "fun auditOne(",
              "fun audit(", "java.getCookie", "aesBase64DecodeToString",
              "无任何有效规则字段", "fun summary()"]:
        check(k in au, f"RuleCompatAudit: {k}")
    for k in ["val compat: CompatStats? = null", "compat?.let", "RuleCompatAudit.audit(out)"]:
        check(k in sc, f"SourceCompat: {k}")

    print("D. 隐藏浏览器渲染稳定性")
    wv = src("source/HiddenWebView.kt")
    for k in ["Semaphore(2)", "withPermit", "renderInner(", "activeCount",
              "sessionCookieProvider", "CookieManager.getInstance()", "cm.flush()"]:
        check(k in wv, f"HiddenWebView: {k}")

    print("E. 结果卡片密度与骨架占位")
    cv = src("ui/components/CoverImage.kt")
    sk = src("ui/components/SearchSkeleton.kt")
    dv = src("ui/feature/discover/DiscoverScreen.kt")
    for k in ["fun CoverImage(", "BitmapFactory.decodeByteArray",
              "asImageBitmap", "connectTimeout(6", "take(1)"]:
        check(k in cv, f"CoverImage: {k}")
    check("fun SearchSkeletonCard()" in sk and "rememberInfiniteTransition" in sk,
          "骨架屏独立组件")
    for k in ["import com.yuanbao.reader.ui.components.CoverImage",
              "import com.yuanbao.reader.ui.components.SearchSkeletonCard",
              "CoverImage(hit.book.cover", "SearchSkeletonCard()",
              "items(3, key =", "hit.sourceName.take(6)", "hit.costMs}ms"]:
        check(k in dv, f"DiscoverScreen: {k}")

    print("F. 凭证面板与会话 Cookie 能力")
    ex = src("ui/feature/profile/ExtraSheets.kt")
    for k in ["站点会话 Cookie", "state.engine.cookieJarRef", "jar?.clear()",
              "清除全部会话 Cookie"]:
        check(k in ex, f"CredentialsSheet: {k}")
    jar = src("source/DomainCookieJar.kt")
    check("class DomainCookieJar" in jar and "fun clear(" in jar,
          "按域会话 Cookie 与一键清除能力仍在")

    print("G. 存储索引")
    st = src("store/Store.kt")
    for k in ["sourceIndex", "fun sourceById(", "fun clearSourceIndex()"]:
        check(k in st, f"Store: {k}")

    print("H. 版本、CI 与文档")
    check('versionName = "5.0.0"' in g and "versionCode = 23" in g, "版本 5.0.0 / 23")
    wf = read(".github/workflows/build-apk.yml")
    check("python3 tools/test_deep.py" in wf, "CI 跑深度完善回归")
    check("tag_name: v5.0.0-" in wf, "CI 发布 tag 已升级")
    r = read("README.md")
    check("## v4.8.0" in r and "结构层观察" in r, "README 记录本轮对照结论")
    check("未引入" in r and "Room" in r, "README 如实列出未做项")

    if fails:
        print(f"FAIL: {fails} 项不通过")
        sys.exit(1)
    print("PASS: DOM 底座 / 会话 Cookie / 导入预检 / 渲染稳定性 / 卡片密度 / 存储索引全部落地")


if __name__ == "__main__":
    main()
