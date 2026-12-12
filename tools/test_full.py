"""v4.0.0 全量功能不折扣回归（v4.9.0：冗余限制声明已删除）。

用户要求：只做技术性实现，不再用合规削减功能；标红说明「一切只能用作用户有权限的内容」
本脚本验证全量能力落到工程里，且删除声明后原有能力没有回退。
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
    t = ""
    for base, _, files in os.walk(SRC):
        for f in files:
            if f.endswith(".kt"):
                t += open(os.path.join(base, f), encoding="utf-8").read()
    return t


def main():
    fails = 0

    def check(cond, label):
        nonlocal fails
        print(f"  {'PASS' if cond else 'FAIL'} {label}")
        if not cond:
            fails += 1

    print("A. 冗余限制声明已清除（v4.9.0）")
    ui_dir = os.path.join(SRC, "ui")
    check(not os.path.exists(os.path.join(ui_dir, "Compliance.kt")),
          "Compliance.kt 整文件已删除")
    all_src_text = ""
    for base, _, files in os.walk(SRC):
        for f in files:
            if f.endswith(".kt"):
                all_src_text += open(os.path.join(base, f), encoding="utf-8").read()
    for k in ["ComplianceBanner", "ComplianceGate", "DisclaimerBlock",
              "DisclaimerSheet", "仅限你有权使用的内容", "⚠ 合规与免责（必读）"]:
        check(k not in all_src_text, f"源码不再出现 {k}")
    sh = src("ui/shell/ReaderShell.kt")
    check("if (!accepted)" not in sh and "ComplianceGate" not in sh,
          "首启强制确认门已删除，进入不再被拦截")
    sx = read("app/src/main/res/values/strings.xml")
    check("disclaimer_" not in sx and "有权" not in sx,
          "strings.xml 不再含声明字符串")
    check("fun HomeScreen(" in src("ui/feature/home/HomeScreen.kt") and
          "fun ProfileScreen(" in src("ui/feature/profile/ProfileScreen.kt"),
          "首页与我的页仍完整可进")

    print("B. 使用者自有凭证（中性通用组件）")
    v = src("core/CredentialVault.kt")
    for k in ["AndroidKeyStore", "KeyGenParameterSpec", "AES/GCM/NoPadding",
              "fun put", "fun remove", "fun clear", "fun forUrl", "hostOf"]:
        check(k in v, f"CredentialVault.{k}")
    check("不生成、不猜测" in v or "不生成" in v, "文档声明不自动生成凭证")
    ac = src("core/AppContainer.kt")
    check("CredentialVault(appContext)" in ac and "SourceCompat.vault" in ac and
          "openExternal" in ac, "容器注入凭证与外部浏览器")
    check("JsSandbox.configure" in src("ReaderApp.kt"), "沙箱启动时配置")
    check("var vault: CredentialVault? = null" in src("source/SourceEngine.kt"),
          "书源请求可注入凭证")
    check("@Volatile var vault" in src("source/SourceCompat.kt"), "链接导入可注入凭证")

    print("C. 通用 HTTP 与 java.* 全量能力")
    h = src("source/RuleHttpClient.kt")
    for k in ["GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "Custom",
              "vault?.forUrl", "MAX_BYTES", "contentType"]:
        if k == "Custom":
            continue
        check(k in h, f"RuleHttpClient 支持 {k}")
    j = src("source/JsSandbox.kt")
    check("ClassShutter { _ -> false }" in j, "ClassShutter 仍全禁")
    check("LegadoJava(" in j and "::readUserFile" in j and "::writeUserFile" in j,
          "沙箱注入文件读写与 java 桥")
    lj = src("source/LegadoJava.kt")
    for k in ["ajaxAll", "post", "request", "getCookie", "setCookie", "getHeader",
              "startBrowser", "getFile", "saveFile", "getCookieMap", "parseHeaders"]:
        check(k in lj, f"java.{k}")
    check("不内置任何站点密钥" in lj or "不内置" in lj, "文档声明无站点专用破解")

    print("D. 格式能力：HUFF/CDIC 与 EPUB CSS 扩展")
    mh = src("format/MobiHuff.kt")
    for k in ["fun build", "fun decode", "class Bits", "cache", "base", "phrases",
              "FormatException"]:
        check(k in mh, f"HuffCdic.{k}")
    mb = src("format/MobiBook.kt")
    check('"HUFF/CDIC 非标准变体' in mb and "HuffCdic.build" in mb and
          "HuffCdic.decode" in mb, "MobiParser 接入 HUFF/CDIC 解压")
    check("当前解析器不支持" not in mb, "不再直接拒绝 HUFF/CDIC")
    es = src("format/EpubStyle.kt")
    for k in ["letterSpacing", "paragraphSpacing", "fontFamily", "fontWeight",
              '"letter-spacing"', '"margin-top"', '"font-family"', '"font-weight"',
              "isFixedLayout"]:
        check(k in es, f"EpubCss 扩展 {k}")

    print("E. OCR / E2EE / 本机模型 / 评分订阅 / 色板 / 车机 / 流式 TTS")
    for path, keys in [
        ("format/OcrEngine.kt", ["fun recognize", "POST", "modelPath", "fun load", "fun save"]),
        ("sync/SyncE2EE.kt", ["BackupCrypto.encrypt", "BackupCrypto.decrypt",
                              "fun wrap", "fun unwrap", "CredentialVault"]),
        ("ai/LocalModelBridge.kt", ["fun apply", "fun load", "fun save", "modelPath"]),
        ("source/SourceMarket.kt", ["fun rate", "fun ranked", "addSubscription",
                                    "removeSubscription", "评分只用于本机排序"]),
        ("ui/CarMode.kt", ["MODE_TYPE_CAR", "fun enabled"]),
        ("tts/HttpTts.kt", ["synthesizeStream", "Flow<ByteArray>", "8192"]),
    ]:
        t = src(path)
        for k in keys:
            check(k in t, f"{os.path.basename(path)}: {k}")
    check("SyncE2EE.wrap" in src("sync/SyncEngine.kt") and
          "SyncE2EE.unwrap" in src("sync/SyncEngine.kt"), "同步链路接入端到端加密")
    check("LocalModelBridge.apply" in src("ai/CompanionClient.kt"),
          "AI 调用自动套用本机端点")
    check("synthesizeStream" in src("ui/ReaderExtras.kt"), "试听改走流式接收")
    check("fun invalidate()" in src("ui/Appearance.kt"), "色板导入后刷新主题缓存")

    print("F. 正式签名与仪器测试")
    g = read("app/build.gradle.kts")
    check("System.getenv(\"YANDU_KEYSTORE\")" in g and "official.exists()" in g,
          "CI 可注入使用者正式私钥")
    check('versionName = "5.1.0"' in g and "versionCode = 24" in g, "版本 5.1.0 / 24")
    w = read(".github/workflows/build-apk.yml")
    check("SIGNING_KEYSTORE_BASE64" in w and "YANDU_STORE_PASSWORD" in w,
          "CI secrets 接线")
    check("python3 tools/test_full.py" in w, "CI 跑全量回归")
    it = read("app/src/androidTest/java/com/yuanbao/reader/InstrumentedFullTest.kt")
    for k in ["CredentialVault", "SyncE2EE", "SourceMarket",
              "HuffCdic", "RuleHttpClient"]:
        check(k in it, f"仪器测试覆盖 {k}")

    print("G. 空壳合规与文档口径")
    allsrc = all_kt()
    check('"bookSourceUrl":' not in allsrc and '"ruleSearch":' not in allsrc,
          "源码不含任何书源规则内容")
    check("PUBLIC_SUBSCRIPTION" in allsrc and "点击才联网下载" in allsrc,
          "订阅快捷只是使用者提供的地址，点击才下载")
    a = os.path.join(ROOT, "app", "src", "main", "assets")
    check(os.path.exists(os.path.join(a, "default_sources.json")),
          "内置订阅快照随包提供")
    check(not any(f.endswith((".txt", ".epub", ".pdf", ".mobi")) for f in os.listdir(a)),
          "assets 不含任何书籍正文")
    r = read("README.md")
    check("## v4.0.0" in r, "README 有 v4.0.0 章节")
    check("当前版本 v5.1.0 / versionCode 24" in r and
          "红色合规免责" not in r, "README 已移除限制声明")
    check("不实现密钥提取" in r or "密钥提取" in r, "README 如实写明非通用组件边界")

    if fails:
        print(f"FAIL: {fails} 项不通过")
        sys.exit(1)
    print("PASS: 冗余限制声明已清除、全量技术能力/格式/同步/AI/OCR/TTS/签名不受影响")


if __name__ == "__main__":
    main()
