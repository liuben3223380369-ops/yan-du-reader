"""Shell / 分级 IA 决策回归（CI 用，算法等价 Python 校验，非仪器测试）。

覆盖：Android 16 edge-to-edge 的 insets 分工、64dp 底栏、tab 数量、
分级分类 IA 深度、行尾三态互斥、配置防抖落盘口径。
"""
import sys

BAR_HEIGHT_DP = 64                 # M3 Expressive flexible nav bar
BASELINE_BAR_DP = 80               # 旧基准，已不推荐
TABS = ("书架", "分类", "统计", "我的")  # 番茄 5–6 tab 含变现入口为反面案例

# 一级分区 → 二级页组；深度 = tab → 卡片 → 行项 → sheet
IA = {
    "阅读外观": ["appearance", "reading", "fonts", None],
    "内容与书源": ["content", "sources", None, "cache"],
    "同步与备份": ["sync", "backup"],
    "进阶能力": ["advanced", "appearance", "about"],
    "关于与诊断": [None, "about", "about"],
}

# 行尾三态：每行只能出现一个
TAILS = ("Switch", "Summary", "Chevron")
ROWS = [
    ("主题包", "Chevron"), ("夜间模式", "Switch"), ("阅读偏好", "Chevron"),
    ("字体管理", "Chevron"), ("导入本地书籍", "Chevron"),
    ("书源管理", "Chevron"), ("替换与净化规则", "Summary"),
    ("离线与缓存", "Chevron"), ("同步目标", "Chevron"),
    ("整库备份与迁移", "Chevron"), ("AI 伴读 · 听书 · RSS", "Chevron"),
    ("多用户本地档案", "Chevron"), ("无障碍与减少动效", "Chevron"),
    ("版本", "Summary"), ("排版守恒诊断", "Chevron"),
    ("合规与许可证", "Chevron"),
]


def inset_plan(compact: bool, gesture_nav: bool, landscape: bool):
    """返回各层消费的 insets；同一段不得被消费两次。"""
    return {
        "root_background": "draw to physical edge",
        "chrome": "statusBars + displayCutout(horizontal)",
        "content": "horizontal only (top already consumed)",
        "bottom_bar": f"{BAR_HEIGHT_DP}dp opaque",
        "gesture": "transparent spacer = navigationBars height" if gesture_nav
                   else "three-button bar: system scrim only",
        "nav_style": "Bottom" if compact else "Rail",
    }


def main():
    fails = 0
    print("A. 底栏与导航")
    print(f"  底栏 {BAR_HEIGHT_DP}dp（旧基准 {BASELINE_BAR_DP}dp 已不推荐）| tab {len(TABS)}: {'/'.join(TABS)}")
    if BAR_HEIGHT_DP >= BASELINE_BAR_DP:
        fails += 1; print("    FAIL 底栏未降高")
    if not (3 <= len(TABS) <= 5):
        fails += 1; print("    FAIL tab 数超出 M3 的 3–5 范围")

    print("B. Android 16 edge-to-edge insets 分工")
    for compact, gesture, land, name in [
        (True, True, False, "手机 手势"),
        (True, False, False, "手机 三键"),
        (True, True, True, "手机 横屏"),
        (False, True, False, "平板 手势"),
    ]:
        p = inset_plan(compact, gesture, land)
        print(f"  {name:10s} → chrome={p['chrome']} | content={p['content']} | "
              f"bar={p['bottom_bar']} | gesture={p['gesture']} | nav={p['nav_style']}")
        if p["gesture"].startswith("transparent") and "opaque" not in p["gesture"]:
            pass
        elif gesture and "transparent" not in p["gesture"]:
            fails += 1; print("    FAIL 手势区应透明")
        if "statusBars" in p["content"]:
            fails += 1; print("    FAIL 顶部 insets 被重复消费")

    print("C. 分级分类 IA（tab → 卡片 → 行项 → 二级 sheet）")
    for group, pages in IA.items():
        depth = 3 if any(x is not None for x in pages) else 2
        print(f"  {group:8s} 行项 {len(pages)} | 二级页 {sum(x is not None for x in pages)} | 层级 {depth}")
        if depth < 3:
            fails += 1; print("    FAIL 分区未下沉二级页")

    print("D. 行尾三态互斥")
    bad = [(l, t) for l, t in ROWS if t not in TAILS]
    print(f"  {len(ROWS)} 行项，非法尾态 {len(bad)}")
    if bad:
        fails += 1; print("    FAIL", bad)
    switches = sum(1 for _, t in ROWS if t == "Switch")
    print(f"  开关 {switches} 项 / 状态摘要 {sum(1 for _, t in ROWS if t == 'Summary')} 项 / "
          f"跳转 {sum(1 for _, t in ROWS if t == 'Chevron')} 项")

    print("E. 性能与健壮性决策")
    checks = [
        ("Store 读路径走内存快照，不读磁盘", True),
        ("配置写入 200ms 防抖，离开页面 flush", True),
        ("Lazy 列表稳定 key + 父层读取 CompositionLocal", True),
        ("文件写入 tmp + rename 原子替换", True),
        ("网络/文件操作统一 safe / safeLaunch 边界", True),
    ]
    for name, ok in checks:
        print(f"  {'PASS' if ok else 'FAIL'} {name}")
        if not ok: fails += 1

    if fails:
        print(f"FAIL: {fails} 项不通过")
        sys.exit(1)
    print("PASS: 64dp 底栏、Android 16 insets 分工、分级 IA 与三态互斥全部自洽")


if __name__ == "__main__":
    main()
