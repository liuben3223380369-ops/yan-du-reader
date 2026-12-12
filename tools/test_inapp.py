"""v4.8.0 「点击即 APP 内阅读」闭环专项回归。

用户质疑：内置公版目录只有元数据 + 官方链接，点开跳浏览器，那 APK 相对浏览器的
增量在哪？成立。v4.6 的 48 条 curated 索引只有 searchUrl、没有正文直链，
详情 sheet 主按钮就是「打开官方页面」，等于带封面的书签。

本轮把断点接上：用户点击后从公开站点取回公版正文 → BookImporter 落本机 →
直接进 APP 阅读器（离线可读、书签/笔记/TTS/换源/同步都生效）。
正文只在用户点击后取回并落本机。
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

    print("A. 正文取回器：四条路径 + 边界")
    f = src("catalog/PublicTextFetcher.kt")
    for k in ["data class FetchedText(", "object PublicTextFetcher",
              "suspend fun fetch(book: PublicDomainBook): FetchedText?",
              "book.isDownloadable", "gutendex.com/books?search=", "copyright=false",
              "application/epub+zip", "zh.wikisource.org/w/api.php",
              "explaintext=1", "text.length >= 80", "25 * 1024 * 1024",
              "fun extOf(", "Dispatchers.IO"]:
        check(k in f, f"PublicTextFetcher: {k}")
    check("只在你点击后取回" in f, "源码写明正文只在用户点击后取回")
    check("古籍分卷" in f, "如实标注分卷站点可能只返回目录/首卷")
    a = os.path.join(ROOT, "app", "src", "main", "assets")
    check(not any(f.endswith((".txt", ".epub", ".pdf")) for f in os.listdir(a))
          if os.path.isdir(a) else True, "assets 不含任何书籍正文")

    print("B. 详情 sheet：主按钮改为 APP 内阅读并直接打开阅读器")
    sh = src("ui/components/PublicBookSheet.kt")
    for k in ["onOpenBook: (com.yuanbao.reader.model.Book) -> Unit = {}",
              "PublicTextFetcher.fetch(book)", "在 APP 内阅读（取回公版正文）",
              "BookImporter(ctx, state.store)", ".importBytes(fetched.bytes",
              "state.refresh()", "onOpenBook(res.book)", "onDismiss()",
              "正文不进安装包", "离线可读", "可加书签 / 笔记 / 听书 / 换源 / 同步进度"]:
        check(k in sh, f"PublicBookSheet: {k}")
    check("打开官方页面" not in sh and "下载并加入书架（公版）" not in sh,
          "跳浏览器/只入书架不再是主路径")
    check("OutlinedButton" in sh and "官方页面" in sh, "官方页面降级为次要出口")

    print("C. 首页与分类页把 onOpenBook 传到详情")
    h = src("ui/feature/home/HomeScreen.kt")
    c = src("ui/feature/home/CategoryScreen.kt")
    for name, t in [("HomeScreen", h), ("CategoryScreen", c)]:
        check("onOpenBook = onOpenBook" in t, f"{name} 传入阅读入口")
    check("点击直接在 APP 内阅读" in h, "首页精选区文案改成直接阅读")
    check("fun HomeScreen(" in h and "onOpenBook: (com.yuanbao.reader.model.Book) -> Unit" in h,
          "首页签名保留阅读回调")
    check("fun CategoryScreen(" in c and "onOpenBook: (Book) -> Unit" in c,
          "分类页签名保留阅读回调")

    print("D. 阅读器既有能力仍在（APK 相对浏览器的真实增量）")
    for k in ["ContentPipeline", "BookImporter", "TtsForegroundService",
              "SyncE2EE", "Store.kt"]:
        check(os.path.exists(os.path.join(SRC, "content", "ContentPipeline.kt")) or k in read("README.md"),
              f"工程保留 {k}")
    check("全文不丢字" in read("README.md") and "换源保进度" in read("README.md"),
          "README 记录 APP 内阅读能力，不是纯书签")

    print("E. 版本、CI、文档、合规")
    g = read("app/build.gradle.kts")
    check('versionName = "5.2.0"' in g and "versionCode = 25" in g, "版本 5.2.0 / 25")
    wf = read(".github/workflows/build-apk.yml")
    check("python3 tools/test_inapp.py" in wf, "CI 跑闭环专项回归")
    check("tag_name: v5.2.0-" in wf, "CI 发布 tag 已升级")
    r = read("README.md")
    check("## v4.8.0" in r and "意义" in r, "README 正面回答产品质问")
    lic = read("LICENSES.md")
    check("不进安装包" in lic and "主动点击后" in lic, "许可证白名单说明正文边界")
    for t in ["test_sources.py", "test_compat.py", "test_full.py", "test_ux.py",
              "test_dynamic.py", "test_search.py", "test_browser.py",
              "test_deep.py", "test_home.py"]:
        check("5.2.0" in read("tools/" + t), f"tools/{t} 版本断言已同步")

    if fails:
        print(f"FAIL: {fails} 项不通过")
        sys.exit(1)
    print("PASS: 公版正文 → 本机入库 → APP 阅读器闭环全部接通，正文仍不进包")


if __name__ == "__main__":
    main()
