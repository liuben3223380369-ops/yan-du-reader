"""v4.1.0 真机截图反馈回归：五个问题的静态契约与算法等价。

用户从两张真机截图指出：
  1) 导入对话框诊断信息被截断，不能上下滑动
  2) 搜索十分钟不出结果
  3) 不支持一键删除失效书源
  4) 不支持书源显示
  5) 警告信息内置过多影响体验
本脚本逐条验证修复落到工程里，且原有能力没有回退。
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

    print("A. 导入对话框：完整信息可上下滚动，不再被按钮截断")
    t = src("ui/feature/discover/SourceTools.kt")
    dlg = t[t.find("fun SourceImportDialog"):]
    check("verticalScroll(rememberScrollState())" in dlg, "内容区加 verticalScroll")
    check("heightIn(max = 420.dp)" in dlg, "内容区限高，长报告可滚完")
    check("r.summary()" in dlg, "诊断报告全文仍完整展示")
    check("ComplianceBanner(compact = true)" in dlg, "导入页警示改为一行")
    check("三种输入：① https 订阅直链" in dlg and "应用不预置任何书源与内容" not in dlg,
          "说明文字精简并分列三种输入，不再重复大段警告")
    compat = src("source/SourceCompat.kt")
    check("自有凭证" in compat and "java.ajax 支持全方法" in compat,
          "导入报告文案同步到 v4.x 实际能力（不再写『不注入账号凭证』）")
    check("砚读不注入账号凭证" not in compat and "java.ajax 只做 GET" not in compat,
          "删除滞后的旧口径文案")

    print("B. 搜索十分钟无结果：并发、超时、看门狗、进度、可停止")
    se = src("source/SourceEngine.kt")
    for k in ["config.sourceTimeoutMs", "Channel<BookSource>", "repeat(workers)",
              "coroutineScope", "AtomicInteger", "SearchEvent.Progress", "trySend",
              "orderSources", "config.concurrency.coerceIn(1, 128)"]:
        check(k in se, f"SourceEngine: {k}")
    check("gate.acquire()" not in se and "Semaphore" not in se,
          "去掉不可取消的阻塞 acquire / Semaphore")
    check("SearchEvent.Diag" in se and "SearchConfig(" in se,
          "新增逐源诊断与可配置并发/超时/窗口")
    check("data class Progress(val done: Int, val total: Int, val hits: Int, val remaining: Int = 0)" in se,
          "进度事件带 已完成/总数/命中数/剩余")
    js = src("source/JsSandbox.kt")
    check("newFixedThreadPool(4)" in js, "JS 沙箱从单线程改为 4 线程")
    check("timeoutMs: Long = 900" in js, "单条 JS 超时从 1500ms 降到 900ms")
    dv = src("ui/feature/discover/DiscoverScreen.kt")
    for k in ["config.sourceTimeoutMs * 2", "searchJob?.cancel()", "DisposableEffect",
              "本批 ${state.searchDone}/${state.searchTotal}", "\"停止\"",
              "state.engine.search(keyword, state.sources, config.copy(offset = offset))",
              "is SearchEvent.Progress", "is SearchEvent.Done", "is SearchEvent.Diag"]:
        check(k in dv, f"DiscoverScreen: {k}")
    check("出结果就先显示" in dv, "结果仍先到先显示")
    check("「搜索诊断」= 本次搜索逐源记录" in dv, "空态区分搜索诊断与书源体检")

    print("C. 一键删除失效书源（真删除，不是只禁用）")
    ap = src("ui/state/AppState.kt")
    for k in ["fun deadSourceIds", "fun deleteDeadSources", "fun deleteSources",
              "fun setSourceEnabled", "fun setAllSourcesEnabled"]:
        check(k in ap, f"AppState.{k}")
    check("health <= 0" in ap, "失效判定用体检写回的 health")
    check("confirmClean" in dv and "state.deleteDeadSources()" in dv,
          "分类页一键清理 + 二次确认")
    ls = src("ui/feature/discover/SourceListSheet.kt")
    check("confirmDead" in ls and "一键删除失效" in ls, "书源列表内也有清理入口")
    check("确认删除" in ls and "不可撤销" in ls, "删除前有条数预览与风险提示")

    print("D. 书源显示：完整列表、过滤、开关、多选批量")
    for k in ["fun SourceListSheet", "LazyColumn", "items(shown, key = { it.id })",
              "共 ${all.size} 个 · 启用", "未体检", "失效",
              "Checkbox", "Switch", "OutlinedTextField", "已选 ${selected.size} 个"]:
        check(k in ls, f"SourceListSheet: {k}")
    check("s.group" in ls and "s.baseUrl" in ls and "s.searchUrl" in ls,
          "每行显示分组 / 域名 / 搜索地址")
    check("state.deleteSources(setOf(s.id))" in ls, "单行删除")
    check("state.deleteSources(selected)" in ls, "多选批量删除")
    check("showSources" in dv and "SourceListSheet(" in dv,
          "分类页「书源 N 个 ›」可点开列表")

    print("E. 警告精简：一行常驻 + 点击展开，首启/关于仍保留全文")
    c = src("ui/Compliance.kt")
    check("查看声明 ›" in c and "showFull" in c and "onExpand" not in c,
          "compact 版是一行红字且可点开全文（已删未使用参数）")
    check("Modifier.clickable" in c, "一行横幅可点击")
    check("if (compact) {" in c and "Compliance.SHORT" in c,
          "完整卡片只在非 compact（首启门）出现")
    check("Compliance.FULL.trim()" in c and "heightIn(max = 420.dp)" in c,
          "展开的免责全文可滚动读完")
    check("ComplianceGate" in src("ui/shell/ReaderShell.kt"), "首启强制确认门保留")
    check("DisclaimerBlock()" in src("ui/feature/profile/ProfileScreen.kt"),
          "关于页免责全文保留")
    check("ComplianceBanner(compact = true)" in src("ui/feature/profile/ProfileScreen.kt"),
          "我的主页横幅改一行")
    check(src("ui/feature/discover/SourceTools.kt").count("ComplianceBanner") >= 4,
          "导入/体检/公版库/OPDS 仍都有标红提示，只是一行")
    red = read("README.md")
    check("<font color=\"red\">" in red, "README 顶部红字警示保留")

    print("F. 版本与口径")
    g = read("app/build.gradle.kts")
    check('versionName = "4.5.0"' in g and "versionCode = 18" in g, "版本 4.5.0 / 17")
    check("## v4.5.0" in red, "README 有 v4.5.0 章节")
    w = read(".github/workflows/build-apk.yml")
    check("python3 tools/test_ux.py" in w, "CI 跑真机 UX 回归")
    check("python3 tools/test_dynamic.py" in w, "CI 跑动态化回归")
    for f in ["tools/test_sources.py", "tools/test_compat.py", "tools/test_full.py"]:
        check("4.5.0" in read(f), f"{f} 版本断言已同步")

    if fails:
        print(f"FAIL: {fails} 项不通过")
        sys.exit(1)
    print("PASS: 滚动、搜索性能、一键删失效、书源列表、警告精简全部落到工程")


if __name__ == "__main__":
    main()
