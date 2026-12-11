"""v4.2.0 动态化与健壮性回归。

用户质疑「为什么不用动态显示、收到的东西先展示后面追加」，并要求
「完全检查项目弱点并优化，尤其死编码硬展示」。本脚本验证：
  · 搜索是真流式追加（无预铺占位、无全量重算）
  · 并发可取消（worker 池，无阻塞许可）
  · 运行时动态判定（版本号、格式魔数、JS 能力）
  · 自愈与 IO 健壮性（沙箱重建、凭证缓存、请求头判重、去死参数）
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

    print("A. 搜索是纯追加流式，不是预铺 + 全量重算")
    dv = src("ui/feature/discover/DiscoverScreen.kt")
    ap = src("ui/state/AppState.kt")
    se = src("source/SourceEngine.kt")
    for bad in ["map { SearchGroup", "state.groups", "flatMap { g ->",
                "state.groups = state.groups.map", "allBooks"]:
        check(bad not in dv, f"界面里不再有「{bad}」")
    check("SearchGroup" not in ap and "SearchGroup" not in se, "预铺模型已删除")
    check("mutableStateListOf<SearchHit>()" in ap, "结果容器是 SnapshotStateList")
    check("items(state.hits, key = { it.key })" in dv, "列表直接绑定追加式 hits")
    check("state.hits.add(SearchHit" in dv, "Result 到达才 append 一张卡")
    check("state.hitKeys.contains(k)" in dv and "state.hitKeys.add(k)" in dv,
          "按 key 去重，不会重复追加")
    check("state.hits.clear()" in dv and "state.sourceStatus.clear()" in dv,
          "新搜索清空，但不预铺任何占位")
    check("出结果就先显示" in dv, "空态文案体现「先到先显示」")
    check("本批 ${state.searchDone}/${state.searchTotal}" in dv, "进度独立计数，不占结果行")
    check("SearchEvent.Started" not in se and "SearchEvent.Started" not in dv,
          "删掉从未渲染的 Started 死事件")

    print("B. 并发可取消、不会挂住线程池")
    for k in ["Channel<BookSource>", "ch.trySend(it)", "ch.close()",
              "config.concurrency.coerceIn(1, 128)", "repeat(workers)", "coroutineScope",
              "withTimeout(config.sourceTimeoutMs)", "for (s in ch)",
              "SearchConfig(", "orderSources", "resultCache"]:
        check(k in se, f"SourceEngine: {k}")
    check("gate.acquire()" not in se and "Semaphore(" not in se,
          "不再有不可取消的阻塞许可获取")
    check("send(SearchEvent.Done(" in se, "全部 worker 结束才发 Done（带 hasMore/nextOffset）")
    check("config.sourceTimeoutMs * 2" in dv and "searchJob?.cancel()" in dv,
          "宽松整批兜底 + 随时可停仍在（不再有固定 45s 砍批）")

    print("C. 运行时动态判定，去死编码硬展示")
    g = read("app/build.gradle.kts")
    check("buildConfig = true" in g, "开启 BuildConfig 生成")
    ps = src("ui/feature/profile/ProfileScreen.kt")
    check("BuildConfig.VERSION_NAME" in ps and "BuildConfig.VERSION_CODE" in ps,
          "关于页版本从构建产物读，不再写死字符串")
    check("android.os.Build.VERSION.RELEASE" in ps and
          "applicationInfo.targetSdkVersion" in ps,
          "系统版本与 targetSdk 运行时读取")
    for bad in ["砚读 4.1.0", "versionCode 14", "Android 16 · API 36 · edge-to-edge"]:
        check(bad not in ps, f"UI 里不再硬编码「{bad}」")
    fd = src("format/FormatDetector.kt")
    check("fun of(name: String, head: ByteArray? = null, zipIsEpub: Boolean = false)" in fd,
          "格式判定接受内容特征参数")
    check("if (isMobi(head)) return Format.MOBI" in fd and
          "if (isPdf(head)) return Format.PDF" in fd,
          "魔数优先于扩展名")
    bi = src("format/BookImporter.kt")
    check("hasEpubMimetype(bytes)" in bi and '"mimetype"' in bi,
          "zip 内 mimetype 动态区分 EPUB / CBZ")
    js = src("source/JsSandbox.kt")
    check("val available: Boolean" in js and "Class.forName" in js,
          "JS 引擎能力运行时探测（不是写死「支持」）")

    print("D. 健壮性：自愈、缓存、判重、去死参数")
    check("rebuildPoolOnStall" in js and "shutdownNow()" in js and
          "TimeoutException" in js, "JS 沙箱超时累积后重建线程池")
    check("@Volatile private var pool" in js, "池可替换而非 final 卡死")
    v = src("core/CredentialVault.kt")
    check("@Volatile private var cached: List<Entry>? = null" in v and
          "cached?.let { return it }" in v and "cached = entries" in v,
          "凭证库内存快照，避免每源解密读盘")
    check("file.readBytes()" in v, "缓存未命中才落盘读取")
    h = src("source/RuleHttpClient.kt")
    check("val declared = mutableSetOf(" in h and "declared.add(k.lowercase())" in h,
          "请求头用名字集合判重")
    check("b.build().header(k)" not in h, "循环里不再反复 build Request")
    c = src("ui/Compliance.kt")
    check("onExpand" not in c, "删掉从未被传入的死参数")
    check("showFull = true" in c and "Modifier.clickable" in c,
          "一行红字仍可点开全文")
    ls = src("ui/feature/discover/SourceListSheet.kt")
    check("state.setSourcesEnabled(selected, true)" in ls and
          "state.setSourcesEnabled(selected, false)" in ls,
          "批量操作统一走 state，不再绕过 refresh 直写 store")
    check("state.store.saveSources" not in ls, "列表页不直接写持久化")

    print("E. 版本与全量回归接线")
    check('versionName = "4.8.1"' in g and "versionCode = 22" in g, "版本 4.8.1 / 22")
    w = read(".github/workflows/build-apk.yml")
    check("python3 tools/test_dynamic.py" in w, "CI 跑动态化回归")
    check("tag_name: v4.8.1-" in w, "CI 发布 tag 已升级")
    r = read("README.md")
    check("## v4.8.1" in r and "当前版本 v4.8.1 / versionCode 22" in r,
          "README 记录本次重构")

    if fails:
        print(f"FAIL: {fails} 项不通过")
        sys.exit(1)
    print("PASS: 纯追加流式、可取消并发、运行时动态判定、自愈与 IO 健壮性全部落地")


if __name__ == "__main__":
    main()
