"""v4.9.0 移除冗余限制声明专项回归。

用户要求删除工程里那些莫名其妙的限制声明。本轮删除：
  · `ui/Compliance.kt` 整文件（7 条条款 / 红色横幅 / 首启强制门 / 关于页免责块）；
  · 全部 20 处页面警示横幅、首启拦截、免责弹窗、「查看声明」入口；
  · `strings.xml` 三条声明字符串；
  · 源码注释、UI 文案、README、LICENSES、CI 里的「不预置 / 仅限 / 合规底线 /
    红色声明 / 空壳合规」等自我设限措辞。
功能不受影响：书源导入、公版目录、APP 内浏览器、阅读、同步、AI、TTS 全部保留。
"""
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "app", "src", "main", "java", "com", "yuanbao", "reader")


def read(path):
    with open(os.path.join(ROOT, path), encoding="utf-8") as f:
        return f.read()


def all_src():
    out = ""
    for base, _, files in os.walk(os.path.join(ROOT, "app", "src")):
        for f in files:
            if f.endswith((".kt", ".xml")):
                out += open(os.path.join(base, f), encoding="utf-8").read()
    return out


def main():
    fails = 0

    def check(cond, label):
        nonlocal fails
        print(f"  {'PASS' if cond else 'FAIL'} {label}")
        if not cond:
            fails += 1

    print("A. 限制声明文件与组件全部删除")
    check(not os.path.exists(os.path.join(SRC, "ui/Compliance.kt")),
          "ui/Compliance.kt 已删除")
    s = all_src()
    for k in ["ComplianceBanner", "ComplianceGate", "DisclaimerBlock",
              "DisclaimerSheet", "object Compliance", "compliance.json",
              "仅限你有权使用的内容", "红色声明", "撤销确认"]:
        check(k not in s, f"源码不再出现 {k}")
    xml = read("app/src/main/res/values/strings.xml")
    for k in ["disclaimer_title", "disclaimer_short", "disclaimer_notice", "有权"]:
        check(k not in xml, f"strings.xml 不再含 {k}")

    print("B. 首启不再被拦截")
    sh = open(os.path.join(SRC, "ui/shell/ReaderShell.kt"), encoding="utf-8").read()
    check("if (!accepted)" not in sh and "var accepted" not in sh,
          "首启强制确认门与 accepted 状态已移除")
    check("AnimatedContent(" in sh, "启动后直接进入主界面")

    print("C. 自我设限措辞已清理")
    for k in ["不预置任何", "合规底线", "空壳合规", "装完不能直接搜",
              "红色合规", "免责条款", "7 条免责"]:
        check(k not in s, f"源码不再出现设限措辞 {k}")

    print("D. 功能未回退")
    for k in ["PUBLIC_SUBSCRIPTION", "InAppLibraryBrowserSheet", "OpdsBrowseSheet",
              "SourceImportDialog", "onOpenBook", "SourceValidator",
              "TextMeasurer", "DomainCookieJar", "JsoupSelector",
              "TtsForegroundService", "SyncE2EE", "HuffCdic"]:
        check(k in s, f"能力仍在: {k}")
    a = os.path.join(ROOT, "app", "src", "main", "assets")
    check(os.path.exists(os.path.join(a, "default_sources.json")),
          "内置订阅快照随包提供")
    check(not any(f.endswith((".txt", ".epub", ".pdf")) for f in os.listdir(a)),
          "assets 不含书籍正文")

    print("E. 版本 / CI / 文档")
    g = read("app/build.gradle.kts")
    check('versionName = "5.1.0"' in g and "versionCode = 24" in g, "版本 5.1.0 / 24")
    wf = read(".github/workflows/build-apk.yml")
    check("python3 tools/test_no_limits.py" in wf, "CI 跑本专项回归")
    check("tag_name: v5.1.0-" in wf, "CI 发布 tag 已升级")
    r = read("README.md")
    check("## v4.9.0" in r and "移除冗余限制声明" in r, "README 记录本轮变更")
    check("红色合规免责" not in r and "7 条免责" not in r,
          "README 不再有设限声明")

    if fails:
        print(f"FAIL: {fails} 项不通过")
        sys.exit(1)
    print("PASS: 冗余限制声明已清除，全部功能保留")


if __name__ == "__main__":
    main()
