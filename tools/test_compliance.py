"""v4.8.1 合规声明事实口径一致性专项回归。

用户指出「合规声明错误」：v4.8 把一处公开书源订阅地址硬编码进 APK 做一键导入，
并把「源码不含任何书源订阅地址」的断言反转，但 APP 红色声明 / 首启门 /
strings.xml / README / LICENSES 仍写着「不预置任何订阅地址」——事实陈述与
实现互相矛盾。

本轮只修事实描述，**使用限制与责任免责一字不动**：
  · 不打包书籍正文、书源规则内容、账号凭证；
  · 内置公开图书馆目录与一处可选订阅快捷「只是地址」，点击才联网、可改可删；
  · 「仅限你有权使用的内容」「不得规避技术措施」「责任由使用者承担」完整保留；
  · 7 条结构、红色横幅、首启强制确认、可撤销全部保留。
顺带修掉同批两处「说一套做一套」：连续天数假算法、首页继续阅读无进度。
"""
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "app", "src", "main", "java", "com", "yuanbao", "reader")
RES = os.path.join(ROOT, "app", "src", "main", "res", "values", "strings.xml")


def src(path):
    with open(os.path.join(SRC, path), encoding="utf-8") as f:
        return f.read()


def read(path):
    with open(os.path.join(ROOT, path), encoding="utf-8") as f:
        return f.read()


def all_text():
    """当前声明载体：APP 内源码/字符串 + README 顶部红色警示 + 许可证白名单。
    不含 README 版本史与 CI release body —— 那里引用旧错句是如实记录，不是声明。"""
    out = ""
    for base, _, files in os.walk(os.path.join(ROOT, "app", "src", "main")):
        for f in files:
            if f.endswith((".kt", ".xml")):
                out += open(os.path.join(base, f), encoding="utf-8").read()
    readme_head = "\n".join(read("README.md").splitlines()[:14])
    return out + readme_head + "\n" + read("LICENSES.md")


def main():
    fails = 0

    def check(cond, label):
        nonlocal fails
        print(f"  {'PASS' if cond else 'FAIL'} {label}")
        if not cond:
            fails += 1

    print("A. 事实性描述已改准，不再与实现矛盾")
    c = src("ui/Compliance.kt")
    for k in ["应用不打包任何书籍正文、书源规则内容、账号凭证或版权内容",
              "它们只是地址，不含任何书籍或规则内容，仅在你主动点击后才会联网下载",
              "你可以随时改成自己的地址或删除",
              "内置的公开目录地址与可选订阅快捷只是入口，不构成任何内容提供或推荐",
              "除你主动点击内置目录 / 订阅快捷所发起的连接外",
              "内置的公开目录与订阅快捷只是地址，点一下才会联网"]:
        check(k in c, f"Compliance 事实口径: {k[:28]}")
    xml = read("app/src/main/res/values/strings.xml")
    check("不打包任何书籍正文、书源规则内容与账号凭证" in xml and
          "只是地址，点击才联网" in xml, "disclaimer_notice 同步修正")
    r = read("README.md")
    check("**不打包任何书籍正文、书源规则内容、账号凭证或版权内容**" in r and
          "**只是地址**" in r, "README 顶部红色声明同步修正")
    lic = read("LICENSES.md")
    check("事实性描述" in lic and "只是地址" in lic, "LICENSES 白名单同步修正")

    print("B. 当前声明载体不再出现「不预置订阅地址」绝对化表述")
    t = all_text()
    for bad in ["不预置任何订阅地址", "不提供、不预置、不打包任何书籍正文、书源规则、订阅地址",
                "不预置任何书籍、书源或订阅地址", "不预置书源 / 订阅地址 / 书籍正文"]:
        check(bad not in t, f"当前声明无矛盾表述: {bad[:24]}")

    print("C. 使用限制与责任免责一字未动（这是用户要的标红 + 免责）")
    for k in ["仅限你有权使用的内容", "仅可用于你本人拥有合法访问权的",
              "不得将其用于获取、解析、传播、复制任何你未获授权的作品",
              "不得用于规避权利人为保护作品设置的技术措施",
              "不得规避权利人的技术措施",
              "均由你自行承担", "与应用的开发者、分发者及贡献者无关",
              "应用按「现状」提供", "不附带任何明示或默示担保"]:
        check(k in c, f"限制/免责保留: {k[:22]}")
    for n in ["1. 适用对象", "2. 使用限制（重要）", "3. 工具定位", "4. 内容来源",
              "5. 责任与免责", "6. 数据与隐私", "7. 生效"]:
        check(n in c, f"7 条结构保留: {n}")
    check('o.put("version", 5)' in c, "条款版本 4 → 5")
    for k in ["ComplianceGate(", "ComplianceBanner(", "DisclaimerBlock(",
              "首次启动必须主动勾选确认方可进入", "随时重新阅读、撤销确认"]:
        check(k in c, f"红色呈现 / 首启门 / 可撤销保留: {k[:20]}")

    print("D. 功能没有被声明问题反向削减")
    st = src("ui/feature/discover/SourceTools.kt")
    check("PUBLIC_SUBSCRIPTION" in st and "一键导入公开书源订阅" in st,
          "公开订阅快捷与一键导入仍在")
    check("InAppLibraryBrowserSheet(" in st or
          "InAppLibraryBrowserSheet" in read("tools/test_fullstack.py"),
          "APP 内图书馆浏览器仍在")
    check(not os.path.isdir(os.path.join(ROOT, "app", "src", "main", "assets")),
          "仍无 assets 目录，APK 不携带书籍正文")

    print("E. 连续阅读：真算法取代恒真 takeWhile")
    ss = src("ui/feature/stats/StatsScreen.kt")
    check("takeWhile { true }" not in ss, "旧恒真算法已删除")
    for k in ["consecutiveDays(s.dayMinutes.keys)", "连续阅读 $streak 天",
              "private fun consecutiveDays(keys: Set<String>): Int",
              "DAY_OF_YEAR, -1", "yyyy-MM-dd", "if (!has(cal))"]:
        check(k in ss, f"StatsScreen: {k}")
    check("n > 3660" in ss, "异常数据防御")

    print("F. 首页继续阅读：真正回答「读到哪」")
    h = src("ui/feature/home/HomeScreen.kt")
    for k in ["progress = recent?.let { state.store.progress(it.id) }",
              "progress: com.yuanbao.reader.model.Progress?",
              "已读到第 $ch / $total 章 · 章内偏移 ${progress.offset} 字",
              "LinearProgressIndicator(", "ch.toFloat() / total.toFloat()"]:
        check(k in h, f"HomeScreen: {k}")

    print("G. 版本 / CI / 文档")
    g = read("app/build.gradle.kts")
    check('versionName = "4.8.1"' in g and "versionCode = 22" in g, "版本 4.8.1 / 22")
    wf = read(".github/workflows/build-apk.yml")
    check("python3 tools/test_compliance.py" in wf, "CI 跑声明一致性专项回归")
    check("tag_name: v4.8.1-" in wf, "CI 发布 tag 已升级")
    check("## v4.8.1" in r and "合规声明写错了" in r,
          "README 记录本轮修正")
    for f in ["test_sources.py", "test_compat.py", "test_full.py", "test_ux.py",
              "test_browser.py", "test_deep.py", "test_dynamic.py", "test_home.py",
              "test_inapp.py", "test_libraries.py", "test_search.py",
              "test_pagination.py", "test_layout.py", "test_shell.py",
              "test_formats.py", "test_fullstack.py"]:
        body = read("tools/" + f)
        # 纯算法回归不含版本断言；含版本断言的必须已同步到 4.8.1 / 22
        if "versionName" in body or "4.8." in body:
            check("4.8.1" in body and "4.8.0" not in body,
                  f"tools/{f} 版本断言已同步")
        else:
            check(True, f"tools/{f} 纯算法回归（无版本断言）")

    if fails:
        print(f"FAIL: {fails} 项不通过")
        sys.exit(1)
    print("PASS: 声明事实口径与实现一致，限制与免责完整保留，功能未削减")


if __name__ == "__main__":
    main()
