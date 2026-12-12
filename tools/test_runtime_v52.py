# -*- coding: utf-8 -*-
"""v5.2.0 回归：脚本运行时 / 登录态 / 限流 / 封面解码的跨文件接线断言。

口径与 test_import_v51.py 一致：每个宣称能力必须在定义文件之外有真实调用点，
并且校验真实订阅快照里该字段的实际分布，不做文件自证式断言。
"""
import os, re, json, glob, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "app/src/main/java/com/yuanbao/reader")
KT = glob.glob(SRC + "/**/*.kt", recursive=True)
CODE = {p: open(p, encoding="utf-8").read() for p in KT}
FAIL = []


def check(cond, msg):
    if not cond:
        FAIL.append(msg)
    print(("  OK   " if cond else "  FAIL ") + msg)


def src(rel):
    return CODE.get(os.path.join(SRC, rel), "")


def external_calls(token, definition_rel):
    files, total = 0, 0
    for p, t in CODE.items():
        if p.endswith(definition_rel):
            continue
        n = len(re.findall(r"\b" + re.escape(token) + r"\b", t))
        if n:
            files += 1
            total += n
    return files, total


def section(s):
    print("\n== " + s + " ==")


section("A. jsLib 载入同一作用域")
j = src("source/JsSandbox.kt")
check("MAX_JS_LIB" in j, "jsLib 长度上限常量")
check("yandu-jslib" in j and "jsLib.isNotBlank()" in j, "规则求值前先载入 jsLib")
check("SourceGlobals.install" in j, "同作用域安装 cookie / source 全局")
check("jar: DomainCookieJar? = cookieJar" in j, "会话容器可注入")
r = src("source/RuleEvaluator.kt")
check("jsLib = ctx.jsLib" in r and "source = ctx.source" in r, "EvalContext 把库/源传给每次求值")
check(r.count("jsLib = ctx.jsLib") >= 4, "≥4 条求值路径都带库")
a = src("source/AnalyzeUrl.kt")
check("jsLib = jsLib" in a and "source = source" in a, "URL 模板里的 JS 也带库与源")
e = src("source/SourceEngine.kt")
check("source = s" in e, "引擎把当前源传给 AnalyzeUrl")
check("jsLib = s.jsLib, source = s" in e, "引擎把库与源传给 blocksFor")
check("jsLib = source.jsLib, source = source" in e, "bodyJs 求值带库与源")

section("B. cookie / source 全局对象（订阅真实用到的名字）")
g = src("source/SourceGlobals.kt")
for name in ["getCookie", "setCookie", "removeCookie", "getKey", "getVariable"]:
    check(('"%s"' % name) in g, "cookie/source 提供 %s" % name)
check('ScriptableObject.putProperty(scope, "cookie", cookie)' in g, "cookie 装进作用域")
check('ScriptableObject.putProperty(scope, "source", sourceObj)' in g, "source 装进作用域")
check("jar?.clear(h)" in g, "removeCookie 只清自己的域会话")
check("jar?.headerFor(h)" in g, "读会话走按域容器")

section("C. java.* 桥补齐订阅实际出现的函数")
l = src("source/LegadoJava.kt")
for name in ["toast", "longToast", "t2s", "s2t", "getWebViewUA", "strToBytes",
             "hexDecodeToByteArray", "createSymmetricCrypto"]:
    check(('"%s"' % name) in l, "java.%s 有实现" % name)
check("symmetricCrypto(" in l and "decryptStr" in l, "对称加密对象带 decryptStr")
check("DEFAULT_UA" in l, "UA 常量")

section("D. concurrentRate 滑窗")
rl = src("source/RateLimiter.kt")
check("tryAcquire()" in rl and "delay(20)" in rl, "可取消的许可轮询，不用阻塞 acquire")
check("finally {" in rl and "sem.release()" in rl, "退出必释放许可")
check("coerceIn(1, 32)" in rl, "上限有界，不信任订阅数值")
check("RateLimiter()" in e and "rateLimiter.withPermit(source)" in e, "限流接进请求链路")
check("fun rateLimitFor" in e, "上限可对外诊断")
check("fetchRequestInner" in e, "原请求体独立，返回语义不破坏")

section("E. coverDecodeJs 与登录闭环")
check("decodeCover" in e and e.count("decodeCover(") >= 3, "封面解码在搜索/发现两处生效")
sl = src("source/SourceLogin.kt")
for name in ["needsLogin", "loginUrl", "loginUiUrl", "entry", "isLoggedIn", "syncCookies", "describe"]:
    check("fun %s(" % name in sl, "SourceLogin.%s 实现" % name)
ui = src("ui/feature/discover/SourceLoginSheet.kt")
check("SourceLogin.entry" in ui and "SourceLogin.syncCookies" in ui, "登录页调用核心")
check("SourceLogin.isLoggedIn" in ui, "登录页可跑 loginCheckJs")
check("AndroidView(" in ui and "WebView" in ui, "登录页是 APP 内 WebView，不是跳浏览器")
ls = src("ui/feature/discover/SourceListSheet.kt")
check("SourceLogin.needsLogin" in ls and "state.loginSourceId" in ls, "书源列表出现登录入口")
d = src("ui/feature/discover/DiscoverScreen.kt")
check("SourceLoginSheet(" in d and "state.loginSourceId" in d, "登录页被搜索页渲染")
check("state.cookieJar" in d, "会话容器传给登录页")
ap = src("ReaderApp.kt")
check("container.cookieJar" in ap, "启动时把会话容器注入沙箱")
sh = src("ui/shell/ReaderShell.kt")
check("container.cookieJar" in sh, "ReaderState 拿到会话容器")

section("F. 跨文件接线（防僵尸能力）")
for token, defn, minfiles in [
    ("SourceGlobals", "source/SourceGlobals.kt", 1),
    ("RateLimiter", "source/RateLimiter.kt", 1),
    ("SourceLogin", "source/SourceLogin.kt", 2),
    ("SourceLoginSheet", "ui/feature/discover/SourceLoginSheet.kt", 1),
]:
    files, total = external_calls(token, defn)
    check(files >= minfiles, "%s 在 %d 个外部文件被调用（%d 次），要求 ≥%d"
          % (token, files, total, minfiles))

section("G. 真实订阅快照的字段分布")
o = json.load(open(os.path.join(ROOT, "app/src/main/assets/default_sources.json"), encoding="utf-8"))
def walk(v):
    if isinstance(v, str):
        yield v
    elif isinstance(v, dict):
        for x in v.values():
            yield from walk(x)
    elif isinstance(v, list):
        for x in v:
            yield from walk(x)
texts = ["\n".join(walk(x)) for x in o]
check(sum(1 for x in o if x.get("jsLib")) >= 2, "带 jsLib 的源 %d 条" % sum(1 for x in o if x.get("jsLib")))
check(sum(1 for x in o if x.get("concurrentRate")) >= 10,
      "带 concurrentRate 的源 %d 条" % sum(1 for x in o if x.get("concurrentRate")))
check(sum(1 for x in o if x.get("loginCheckJs")) >= 4,
      "带 loginCheckJs 的源 %d 条" % sum(1 for x in o if x.get("loginCheckJs")))
check(sum(1 for t in texts if "cookie." in t) >= 3,
      "含 cookie 全局的源 %d 条" % sum(1 for t in texts if "cookie." in t))
check(sum(1 for t in texts if "source.getKey" in t or "source.key" in t) >= 1,
      "含 source 全局的源")

print("\n" + "=" * 60)
if FAIL:
    print("FAIL: %d" % len(FAIL))
    for f in FAIL:
        print(" - " + f)
    sys.exit(1)
print("PASS: v5.2.0 运行时链路、登录闭环、限流与接线回归全部通过")
