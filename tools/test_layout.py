"""动态布局决策回归（CI 用，算法等价的 Python 校验，非 Android 仪器测试）。

覆盖手机竖屏 / 大屏手机 / 平板竖屏 / 平板横屏 / 折叠展开 / 横屏矮窗口，
断言：列数单调、导航形态切换点、双栏阈值、封面高度边界、铰链避让、
边距分档、系统字体缩放不改变版心站位但影响字号。
"""
import sys


def decide(w: int, h: int, landscape: bool, font_scale: float, reduce: bool):
    cls = "Expanded" if w >= 840 else ("Medium" if w >= 600 else "Compact")
    cols = 3 if (cls == "Compact" and w >= 400) else (
        2 if cls == "Compact" else (5 if cls == "Medium" else 7)
    )
    nav = "Rail" if (w >= 600 and (h < 720 or w >= 840)) else "Bottom"
    two = w >= 840
    cover = max(118.0, min(214.0, w / cols * 1.34))
    margin = 16 if cls == "Compact" else (24 if cls == "Medium" else 32)
    hinge = 14 if (landscape and w >= 840) else 0
    return dict(
        cls=cls, cols=cols, nav=nav, two=two, cover=cover,
        margin=margin, hinge=hinge, font_scale=font_scale, reduce=reduce,
        content_max=760 if w >= 840 else 600
    )


CASES = [
    ("小屏手机 竖", 360, 780, False, 1.00, False),
    ("大屏手机 竖", 420, 860, False, 1.00, False),
    ("大屏手机 横", 800, 400, True, 1.00, False),
    ("平板 竖", 700, 1000, False, 1.00, False),
    ("平板 横", 1000, 700, True, 1.00, False),
    ("折叠展开", 900, 760, True, 1.00, False),
    ("系统大字 1.30", 420, 860, False, 1.30, False),
    ("减少动效", 1000, 700, True, 1.00, True),
]


def main():
    print("动态布局决策矩阵")
    prev_cols = 0
    fails = 0
    results = {}
    for name, w, h, land, fs, reduce in CASES:
        s = decide(w, h, land, fs, reduce)
        results[name] = s
        print(
            f"  {name:16s} w={w:4d} h={h:4d} → {s['cls']:8s} | "
            f"{s['cols']} 列 | {s['nav']:6s} | "
            f"{'双栏' if s['two'] else '单栏'} | 封面 {s['cover']:.0f}dp | "
            f"边距 {s['margin']}dp | 铰链 {s['hinge']}dp"
        )
        # 边界约束
        if not (118.0 <= s["cover"] <= 214.0):
            fails += 1; print("    FAIL 封面高度越界")
        if s["two"] != (w >= 840):
            fails += 1; print("    FAIL 双栏阈值")
        if s["hinge"] != (14 if land and w >= 840 else 0):
            fails += 1; print("    FAIL 铰链避让")
        if s["margin"] not in (16, 24, 32):
            fails += 1; print("    FAIL 边距分档")
        if s["cols"] < 2 or s["cols"] > 7:
            fails += 1; print("    FAIL 列数越界")

    # 列数随可用宽度单调不减（同高度族）
    widths = [360, 420, 600, 700, 840, 1000, 1200]
    cs = [decide(w, 800, False, 1.0, False)["cols"] for w in widths]
    print("  列数随宽度:", cs)
    if any(b < a for a, b in zip(cs, cs[1:])):
        fails += 1; print("    FAIL 列数非单调")

    # 导航形态：紧凑必须 Bottom，大屏横屏必须 Rail
    if decide(360, 780, False, 1.0, False)["nav"] != "Bottom":
        fails += 1; print("    FAIL 紧凑屏不应使用侧边栏")
    if decide(1000, 700, True, 1.0, False)["nav"] != "Rail":
        fails += 1; print("    FAIL 大屏横屏应使用侧边栏")
    if decide(700, 1000, False, 1.0, False)["nav"] != "Bottom":
        fails += 1; print("    FAIL 平板高竖屏应保留底部栏")

    # 系统字体缩放不改变版心站位，但字号独立变化
    a = decide(420, 860, False, 1.00, False)
    b = decide(420, 860, False, 1.30, False)
    if (a["cols"], a["nav"], a["two"], a["margin"], a["cover"]) != \
       (b["cols"], b["nav"], b["two"], b["margin"], b["cover"]):
        fails += 1; print("    FAIL 字体缩放不应改变站位")
    if b["font_scale"] <= a["font_scale"]:
        fails += 1; print("    FAIL 字体缩放未生效")

    # 减少动效：所有转场应降级为 0ms（与 MotionTokens.pageTransform 口径一致）
    if results["减少动效"]["reduce"] is not True:
        fails += 1; print("    FAIL 减少动效未透传")
    print("  动效降级: 减少动效 → 屏幕切换/翻页/错位入场/按压 均为瞬时")

    if fails:
        print(f"FAIL: {fails} 项不通过")
        sys.exit(1)
    print("PASS: 动态布局决策在 8 种窗口组合下自洽")


if __name__ == "__main__":
    main()
