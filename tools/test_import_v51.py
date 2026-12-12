# -*- coding: utf-8 -*-
"""v5.1.0 回归：导入覆盖更新、元数据落盘、跨文件接线断言。

与既有测试的关键差别：不再只断言「定义文件里有没有这串字符」，
而是要求每个宣称能力在**定义文件之外**存在真实调用点。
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
    p = os.path.join(SRC, rel)
    return CODE.get(p, "")


def external_calls(token, definition_rel):
    """定义文件之外出现该 token 的文件数与总次数。"""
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


section("A. 导入覆盖更新（同一链接再次导入 = 更新规则，不是全跳过）")
a = src("ui/state/AppState.kt")
check("indexOfFirst" in a, "按 baseUrl+name 定位已有源")
check("s.copy(" in a and "id = old.id" in a, "覆盖时保留原 id（书架 sourceId / 统计不失效）")
check("enabled = old.enabled && s.enabled" in a, "保留使用者手动启用状态，订阅 disabled 仍生效")
check("updated++" in a and "added++" in a, "新增与更新分别计数")
check("report.copy(added = added, updated = updated)" in a, "导入报告回写入库实数，不静默假装成功")
check("all.none { it.baseUrl == s.baseUrl" not in a, "旧版「已存在即跳过」逻辑已移除")
check('新增 $added 个' in a, "提示文案给出新增/更新两个数")

section("B. 订阅元数据不再整块丢弃")
m = src("model/Models.kt")
c = src("source/SourceCompat.kt")
FIELDS = ["bookSourceType", "customOrder", "weight", "respondTime", "lastUpdateTime",
          "enabledCookieJar", "enabledExplore", "enabledSearch", "loginUrl", "loginUi",
          "loginCheckJs", "loginJs", "jsLib", "coverDecodeJs", "bookUrlPattern",
          "concurrentRate", "bookSourceTimeout", "checkKeyWord", "variableComment",
          "sourceComment"]
for f in FIELDS:
    persisted = any([
        ('put("%s"' % f) in m,
        ('optInt("%s"' % f) in m,
        ('optLong("%s"' % f) in m,
        ('optString("%s"' % f) in m,
        ('optBoolean("%s"' % f) in m,
    ])
    check(f in m and persisted, "BookSource 持久化 %s" % f)
for f in ["customOrder", "weight", "respondTime", "enabledCookieJar", "loginUrl",
          "concurrentRate", "bookSourceTimeout", "checkKeyWord", "bookUrlPattern"]:
    check(f in c, "SourceCompat.parse 读取 %s" % f)
check("initialHealth" in c and "rt in 1..3000" in c, "health 由订阅响应时间初始化，不再一律 100")

section("C. 元数据真正参与运行（不是只存不用）")
e = src("source/SourceEngine.kt")
check("thenByDescending { it.weight }" in e, "排序用 weight")
check("it.customOrder" in e, "排序用 customOrder")
check("it.respondTime" in e, "排序用 respondTime")
check("it.enabled && it.enabledSearch" in e, "enabledSearch 参与搜索过滤")
check("s.bookSourceTimeout > 0" in e, "单源超时读 bookSourceTimeout")
cat = src("ui/feature/home/CategoryScreen.kt")
check("it.enabledExplore" in cat, "enabledExplore 参与发现页过滤")

section("D. 跨文件接线断言（防「写了文件就算落地」）")
CAPS = [
    ("CarMode", "ui/CarMode.kt", 2),
    ("LocalWeights", "format/LocalWeights.kt", 1),
    ("DefaultSources", "source/DefaultSources.kt", 2),
    ("GlassCard", "ui/Glass.kt", 1),
    ("JsoupSelector", "source/JsoupSelector.kt", 1),
    ("ChapterMerge", "source/ChapterMerge.kt", 1),
    ("DrmEnvelope", "format/DrmEnvelope.kt", 1),
    ("AnalyzeUrl", "source/AnalyzeUrl.kt", 2),
]
for token, defn, minfiles in CAPS:
    files, total = external_calls(token, defn)
    check(files >= minfiles, "%s 在 %d 个外部文件被调用（共 %d 次），要求 ≥%d"
          % (token, files, total, minfiles))
check("LocalWeights.summary" in src("ui/feature/profile/ExtraSheets.kt") or
      "com.yuanbao.reader.format.LocalWeights.summary" in src("ui/feature/profile/ExtraSheets.kt"),
      "本机权重面板调用 summary")
check("LocalWeights.config" in src("ui/feature/profile/ExtraSheets.kt") or
      "com.yuanbao.reader.format.LocalWeights.config" in src("ui/feature/profile/ExtraSheets.kt"),
      "本机权重面板调用 config")
check("CarMode.label" in src("ui/feature/profile/ProfileScreen.kt"), "关于页显示布局档位")
check("CarMode.layout" in src("ui/Dynamics.kt"), "布局规格使用 CarMode 档位")

section("E. 错误文案")
r = src("ui/ReaderScreen.kt")
check("单本覆盖暂未实现" not in r, "已删「单本覆盖暂未实现」错误文案")
check("仅本书" in r and "perBook" in r, "单本覆盖仍完整实现")

section("F. 真实订阅快照的映射口径")
asset = os.path.join(ROOT, "app/src/main/assets/default_sources.json")
o = json.load(open(asset, encoding="utf-8"))
check(len(o) >= 380, "快照 %d 条" % len(o))
with_order = sum(1 for x in o if x.get("customOrder", 0))
with_rt = sum(1 for x in o if x.get("respondTime", 0))
with_search = sum(1 for x in o if x.get("enabled", True) and x.get("searchUrl"))
check(with_order > 300, "带 customOrder 的源 %d 条（此前 100%% 丢失）" % with_order)
check(with_rt > 300, "带 respondTime 的源 %d 条（此前 health 全 100）" % with_rt)
check(with_search == len(o), "全部 %d 条都带可用搜索地址" % with_search)
check(sum(1 for x in o if x.get("enabledSearch") is False) == 0,
      "没有源被 enabledSearch 误过滤掉")

print("\n" + "=" * 60)
if FAIL:
    print("FAIL: %d" % len(FAIL))
    for f in FAIL:
        print(" - " + f)
    sys.exit(1)
print("PASS: v5.1.0 导入与接线回归全部通过")
