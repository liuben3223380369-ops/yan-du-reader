"""v4.8.0 隐藏浏览器渲染通道 + 诊断消歧 + 导入区标识 + 规则异常兜底回归。

真机截图证据：
  · 诊断里「全免小说」显示 `Syntax error in regexp pattern near index 12` 被归到
    「请求失败 22」—— 本地正则异常误标成网络错误。
  · 「速读谷子 / 玩文学网」显示「URL 构造失败：」后面空白，没有可定位信息。
  · 用户问「同一个书源别的阅读器能搜到、本项目不行，是否缺内置隐藏浏览器」。
  · 「诊断 / 体检」两个词有歧义；导入区没有来源标识。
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

    print("A. 隐藏 WebView 渲染通道（中性通用组件）")
    wv = src("source/HiddenWebView.kt")
    for k in ["object HiddenWebView", "suspend fun render(", "WebView(ctx)",
              "settings.javaScriptEnabled = true", "onPageFinished",
              "evaluateJavascript", "document.documentElement.outerHTML",
              "looksLikeShell", "invokeOnCancellation", "destroy()",
              "Handler(Looper.getMainLooper())", "decodeJsString"]:
        check(k in wv, f"HiddenWebView: {k}")
    check("不注入账号" in wv and "站点响应写回" in wv and
          "不识别验证码" in wv and "不绕过登录" in wv and
          "Semaphore(2)" in wv and "sessionCookieProvider" in wv,
          "边界与 v4.5 并发/会话能力一致")
    check("appContext: Context? = null" in wv, "Context 由容器注入，未注入则降级")

    print("B. 接入搜索链路：声明式 webView + 空壳自动回退")
    se = src("source/SourceEngine.kt")
    au = src("source/AnalyzeUrl.kt")
    for k in ["val webView: Boolean = false", 'optBoolean("webView", false)',
              "webView = webView"]:
        check(k in au, f"AnalyzeUrl: {k}")
    for k in ["allowWebView: Boolean = true", "appContext: android.content.Context?",
              "HiddenWebView.appContext = value?.applicationContext",
              "req.webView || HiddenWebView.looksLikeShell(html)",
              "val rendered = HiddenWebView.render(", "usedRender"]:
        check(k in se, f"SourceEngine: {k}")
    ac = src("core/AppContainer.kt")
    check("it.appContext = appContext" in ac, "AppContainer 注入 Context")

    print("C. 规则异常不再误标「请求失败」")
    rv = src("source/RuleEvaluator.kt")
    cp = src("content/ContentPipeline.kt")
    check("fun safeRegex(" in rv and "catch (e: Throwable) { null }" in rv,
          "动态正则统一兜底为 null（降级跳过该步）")
    check("safeRegex(pattern, RegexOption.DOT_MATCHES_ALL)" in rv, "regex() 走兜底")
    check("RuleEvaluator.safeRegex(r.pattern" in cp, "净化规则走兜底")
    for k in ['state = "RULE_ERR"', "规则求值异常：", "ruleLike",
              'm.contains("regexp", true)']:
        check(k in se, f"SourceEngine: {k}")
    check("构造结果 [" in se and "模板 ${s.searchUrl.take(70)}" in se,
          "URL 构造失败打印结果 + 模板 + base（截图里是空白）")

    print("D. 诊断 / 体检命名消歧与导入区标识")
    dv = src("ui/feature/discover/DiscoverScreen.kt")
    sh = src("ui/feature/discover/SearchSheets.kt")
    st = src("ui/feature/discover/SourceTools.kt")
    ls = src("ui/feature/discover/SourceListSheet.kt")
    for k in ["搜索诊断", "书源体检", "搜索设置", '规则错误 ${byState["RULE_ERR"]']:
        check(k in dv, f"DiscoverScreen: {k}")
    check("「搜索诊断」= 本次搜索逐源记录" in dv and "「书源体检」是单独" in sh,
          "两个入口各自写明差别")
    check('RULE_ERR" to "规则错误（非网络）"' in sh, "诊断里规则错误标为非网络")
    check("隐藏浏览器渲染" in sh and "allowWebView = webView" in sh,
          "搜索设置里可开关渲染通道")
    for k in ["来源标识", "当前已导入 ${state.sources.size} 个源", "上次：${last.source}",
              "当前书库：${state.sources.size} 个源", "三种输入",
              'label = { Text("书源订阅地址']:
        check(k in st, f"导入区: {k}")
    check("书源体检" in ls, "书源列表里的按钮同步改名")

    print("E. 版本、文档与 CI 接线")
    g = read("app/build.gradle.kts")
    check('versionName = "4.9.0"' in g and "versionCode = 22" in g, "版本 4.9.0 / 22")
    wf = read(".github/workflows/build-apk.yml")
    check("python3 tools/test_browser.py" in wf, "CI 跑浏览器专项回归")
    check("tag_name: v4.9.0-" in wf, "CI 发布 tag 已升级")
    r = read("README.md")
    check("## v4.8.0" in r and "隐藏浏览器" in r, "README 记录本轮结论")
    check("BackstageWebView" in r and "solve_cf_challenge" in r,
          "README 对照公开实现的浏览器通道")
    for f in ["tools/test_sources.py", "tools/test_compat.py", "tools/test_full.py",
              "tools/test_ux.py", "tools/test_dynamic.py", "tools/test_search.py"]:
        check("4.9.0" in read(f), f"{f} 版本断言已同步")

    if fails:
        print(f"FAIL: {fails} 项不通过")
        sys.exit(1)
    print("PASS: 隐藏浏览器渲染、规则异常归类、URL 诊断、命名与导入标识全部落地")


if __name__ == "__main__":
    main()
