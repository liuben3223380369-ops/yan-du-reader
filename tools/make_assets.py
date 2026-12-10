"""把生成图处理成 Android 全套图标资源与界面素材。"""
from PIL import Image, ImageFilter
import numpy as np
import os

ART = "/data/workspace/reader-apk/art"
RES = "/data/workspace/reader-apk/app/src/main/res"
OUT = "/data/workspace"

def dew(img, mode="copy"):
    """去掉右下角水印。纸纹底图用左右镜像同 y 区域，保持径向明暗一致。"""
    a = np.array(img).copy()
    h, w, _ = a.shape
    x0, x1 = int(w * 0.80), w
    y0, y1 = int(h * 0.855), h
    width = x1 - x0
    if mode == "mirror":
        patch = a[y0:y1, 0:width][:, ::-1].copy()
        fade = 30
        wgt = np.linspace(0, 1, fade)[None, :, None]
        a[y0:y1, x0:x0 + fade] = (
            a[y0:y1, x0:x0 + fade] * (1 - wgt) + patch[:, :fade] * wgt
        ).astype(np.uint8)
        a[y0:y1, x0 + fade:x1] = patch[:, fade:]
    else:
        hh = y1 - y0
        sy0 = int(h * 0.58)
        patch = a[sy0:sy0 + hh, x0:x1].copy()
        fade = 24
        for k in range(fade):
            t = k / fade
            a[y0 + k, x0:x1] = (a[y0 + k, x0:x1] * (1 - t) + patch[k] * t).astype(np.uint8)
        a[y0 + fade:y1, x0:x1] = patch[fade:]
    return Image.fromarray(a)

def cutout(img):
    """按与宣纸底色的距离生成透明前景（主体保留，纸纹淡线剔除）。"""
    a = np.array(img).astype(np.float32)
    corners = np.concatenate([
        a[:100, :100].reshape(-1, 3), a[:100, -100:].reshape(-1, 3),
        a[-100:, :100].reshape(-1, 3), a[-100:, -100:].reshape(-1, 3)
    ])
    bg = np.median(corners, axis=0)
    dist = np.sqrt(((a - bg) ** 2).sum(axis=2))
    alpha = np.clip((dist - 58) / 115, 0, 1)
    alpha = np.clip(alpha, 0, 1) ** 1.15
    alpha_img = Image.fromarray((alpha * 255).astype(np.uint8), "L").filter(ImageFilter.GaussianBlur(0.6))
    rgba = img.convert("RGBA")
    rgba.putalpha(alpha_img)
    return rgba

def save_densities(img, name, dp, folder="mipmap", round_mask=False):
    for dpi, scale in [("mdpi", 1), ("hdpi", 1.5), ("xhdpi", 2),
                       ("xxhdpi", 3), ("xxxhdpi", 4)]:
        d = os.path.join(RES, f"{folder}-{dpi}")
        os.makedirs(d, exist_ok=True)
        px = int(round(dp * scale))
        im = img.resize((px, px), Image.LANCZOS)
        if round_mask:
            mask = Image.new("L", (px, px), 0)
            # 圆形遮罩
            yy, xx = np.mgrid[0:px, 0:px]
            m = ((xx - px / 2) ** 2 + (yy - px / 2) ** 2) <= (px / 2) ** 2
            mask = Image.fromarray((m * 255).astype(np.uint8), "L")
            im = im.convert("RGBA")
            im.putalpha(Image.fromarray(
                (np.array(mask).astype(np.float32) *
                 np.array(im.getchannel("A")).astype(np.float32) / 255).astype(np.uint8), "L"))
        im.save(os.path.join(d, name + ".png"), optimize=True)

def main():
    icon = dew(Image.open(os.path.join(ART, "icon_raw.png")).convert("RGB"))
    empty = dew(Image.open(os.path.join(ART, "empty_raw.png")).convert("RGB"))
    paper = dew(Image.open(os.path.join(ART, "paper_raw.png")).convert("RGB"), mode="mirror")

    # 1) 完整启动图标（含宣纸底）
    save_densities(icon, "ic_launcher", 48)
    save_densities(icon, "ic_launcher_round", 48, round_mask=True)

    # 2) 自适应图标前景：主体透明，铺在 108dp 画布中心
    fg = cutout(icon)
    save_densities(fg, "ic_launcher_foreground", 108)

    # 3) 单色主题图标（Android 13+ themed icons）：白色剪影 + 原 alpha
    a = np.array(fg.getchannel("A"))
    mono = Image.new("RGBA", fg.size, (255, 255, 255, 0))
    mono.putalpha(Image.fromarray(a, "L"))
    save_densities(mono, "ic_launcher_monochrome", 108)

    # 4) 界面素材
    nodpi = os.path.join(RES, "drawable-nodpi")
    os.makedirs(nodpi, exist_ok=True)
    empty.resize((1024, 1024), Image.LANCZOS).save(os.path.join(nodpi, "empty_shelf.png"), optimize=True)
    paper.resize((768, 768), Image.LANCZOS).save(os.path.join(nodpi, "paper_cover.png"), optimize=True)

    # 5) 自适应图标 XML
    anydpi = os.path.join(RES, "mipmap-anydpi-v26")
    os.makedirs(anydpi, exist_ok=True)
    xml = '''<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/ic_launcher_background" />
    <foreground android:drawable="@mipmap/ic_launcher_foreground" />
    <monochrome android:drawable="@mipmap/ic_launcher_monochrome" />
</adaptive-icon>
'''
    for n in ["ic_launcher.xml", "ic_launcher_round.xml"]:
        open(os.path.join(anydpi, n), "w", encoding="utf-8").write(xml)

    # 6) 背景色
    open(os.path.join(RES, "values", "ic_launcher_background.xml"), "w", encoding="utf-8").write(
        '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'
        '    <color name="ic_launcher_background">#FAF6F2</color>\n</resources>\n')

    # 7) 预览图（给用户直接看）
    canvas = Image.new("RGB", (1200, 420), (250, 246, 242))
    for i, im in enumerate([icon, empty, paper]):
        t = im.resize((380, 380), Image.LANCZOS)
        canvas.paste(t, (10 + i * 400, 20))
    canvas.save(os.path.join(OUT, "砚读-美术资产预览.png"), optimize=True)

    # 统计
    total = 0
    for root, _, files in os.walk(RES):
        for f in files:
            if f.endswith(".png"):
                total += os.path.getsize(os.path.join(root, f))
    print("资源 PNG 合计", round(total / 1024), "KB")
    print("完成")

if __name__ == "__main__":
    main()
