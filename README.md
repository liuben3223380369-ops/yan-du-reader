# 砚读 · 自研小说阅读器

全新独立的 Android 阅读器工程，Kotlin + Jetpack Compose，从零实现，不复制任何 GPL / AGPL 项目源码。

**当前版本 v1.3.0 / versionCode 6**：P0 主干 + P1–P5 全量能力 + 合集精排 + 全文不丢字 + **同引擎动态排版**，CI 同时产出 debug 与独立签名的 release 双包。

## v1.3.0 · 同引擎动态排版（可靠性重构）

调研结论：`Paint.breakText` 与 Compose `Text` 是两套排版口径。官方明确「约束边界变 1 像素就可能把词挤到下一行，引发连锁反应」，因此 v1.2.2 那套「预估宽度 + 余量 + 可滚动兜底」只是补丁，不是可靠方案。本版换用与渲染同源的测量链路：

| 环节 | v1.2.2 | v1.3.0 |
|---|---|---|
| 测量 | `Paint.breakText` 自行切子串 | `TextMeasurer.measure()`，与 `Text` 共用同一 `TextStyle` / `Density` / `Constraints` |
| 断行 | 自己按宽度猜 | `TextLayoutResult.getLineEnd()` 取系统真实断行偏移 |
| 页结构 | 重新拼装的行列表 | 原文连续切片 `body[start:end]`，不改写不重排 |
| 环境变化 | 缓存不失效，陈旧布局溢出裁切 | `LayoutKey` 含 fontScale / density / 字体 / 横竖屏 / 窗口档位 / 字号，任一变化强制重排 |
| 溢出 | 只能靠滚动兜底 | `onTextLayout` 检测真实高度 → 收缩视口重排（最多 2 轮）+ 滚动兜底 |
| 长章 | 逐行遍历全章 | 2400 字窗口增量测量，最近 8 章分页结果 LRU 缓存 |
| 中文断行 | 无 | `LineBreak` 按每屏字数分档：窄栏 `Heading` / 中等 `Simple` / 长行 `Paragraph`（含 CJK 避头尾） |

自定义字体 `cfg.fontPath` 也在这版真正接入渲染，并与测量共用同一 `FontFamily`。

`tools/test_pagination.py` 是算法等价的 Python 回归（不是 Android 仪器测试）：490 章 × 6 种运行时环境（fontScale 1.00/1.15/1.30、高密度、平板横屏、大字窄栏）重排，断言严格连续切片守恒（页拼接 == 原文，含换行符）、同一字符偏移锚点仍落在唯一页内、断行分档随环境切换。本机与 CI 均 `PASS`。

**边界**：`TextMeasurer` 仍受异步字体加载影响，靠 `onTextLayout` 闭环兜住；CLREQ 级标点挤压/悬挂是 `LineBreak.Paragraph` 提供的系统级规则，不是自建排版引擎；扫描版 PDF 的版面分析（PP-DocLayoutV2 一类）与本问题不对症，未引入。

## v1.2.2 · 文字显示不全（渲染层真 bug）

用户反馈导入大部头后「根本显示不全所有文字」。定位到三处叠加，与源文件结构无关：

| 根因 | 后果 | 修复 |
|---|---|---|
| 分页用硬编码 `density = 2.5f` 测量，渲染用设备真实密度 | 非 2.5 密度手机上断出的行比屏幕更宽，Compose `Text` 二次折行 | 密度由 `LocalDensity.current.density` 传入 |
| `Paginator` 把整屏高度当正文高度 | 没扣章节标题 / 上下 30dp padding / 底部页码 / 插图条，每页多排 2~3 行，页尾被裁 | 新增 `reservePx` 扣除装饰，宽度留 4% 余量，`maxLines` 再减 1 行安全余量 |
| 正文是单个 `Text` 放在不滚动的 `Column` | 溢出部分**永久裁掉**，翻下一页也看不到 | 正文区 `weight(1f) + verticalScroll`，任何测量偏差都能滚到底，一个字不丢 |

配套改动：
- 去掉 `Paginator` 与 `paragraphs()` 重复的「　」首行缩进（原来首行 3 个全角空格，宽度超预留导致折行）
- 底部页码行显示 `已渲染字符数 / 源字符数`，不相等时标红，可肉眼核对本章全文可达
- `CacheManager.putBatch` 一次 LRU 清理，替代 490 章逐次全目录扫描，大合集导入不再像卡死
- `tools/test_pagination.py` 接入 CI：对真实合集 490 章 × 紧凑/默认/大字三档排版做字符守恒断言，本机结果 `PASS: 100% 守恒`（最长章大字档 1198 页）

注：截图中的逐字拼音来自手机主题字体效果，砚读不提供注音模式，也不改系统字体。

## v1.2.1 · 真实书籍排版修复

用户导入《毛泽东选集 一至七卷》（民间三版合一，9.3MB / 315 万字 / 40906 行）后目录与正文错乱，定位到的根因：

| 问题 | 原始数据 | 修复 |
|---|---|---|
| Markdown 残留标题 | 490 个 `## ` 篇名、900 个 `*` 后缀 | 转为 `# 卷 / ## 篇 / ### 节` 三级 |
| 小节标题与正文粘连 | `第二节游击战争的战略进攻在已将敌之进攻打破……` 共 51 处 | 拆为独立 `### 第二节 游击战争的战略进攻` + 正文 |
| 写作日期与首段粘连 | 260 处 `（一九二五年十二月一日）谁是我们的敌人？…` | 日期独立成行，正文另起 |
| 卷/时期/篇混平 | 10 个卷标记、时期行与篇名同级 | 卷单独一级，时期标为 `【时期】` |
| 重复收录未区分 | 第六卷 3 版、第七卷 2 版同名并列 | 自动加「第 N 次收录」后缀 |
| 空行占一半 | 20453 空行 / 40906 行 | 段间统一单空行 |

`CorpusNormalizer.kt` 只在检测到「像合集」时改写，普通小说原样返回，不误伤。配套 `tools/normalize_corpus.py` 可离线生成精排 TXT 与标准 EPUB2（490 章 NCX 目录）。导入原始 TXT、精排 TXT、精排 EPUB 三条路径都得到同一套篇级目录。

注：用户截图中逐字拼音并非源文件自带（全书仅 2 个带声调字母），也不是砚读的功能；砚读不提供注音模式。

## P1–P5 阶段映射

规划文档只显式定义了 P0 / P1 / P2 的验收清单，P3–P5 对应实施计划的「同步深化 / 打磨 / 发布」三段。本版按以下映射执行：

| 阶段 | 交付 |
|---|---|
| **P1** | EPUB 2/3 精排与插图、PDF、TXT 编码探测与智能切章、本机 TTS / HttpTTS 听书与定时停止、笔记划线书摘卡、阅读热力图、整库备份迁移、桌面小组件 |
| **P2** | AI 摘要 / 翻译 / 人物图谱 / 问答（可插拔、自带 Key）、平行阅读分屏、多用户档案、漫画 CBZ、番外 RSS/Atom 订阅、平板折叠双栏、主题商店 |
| **P3** | 完整 JS 沙箱（Rhino，禁网禁文件）、逻辑时钟冲突合并与冲突双留、整书预取断点续传、TXT/EPUB 离线导出 |
| **P4** | 高对比 / 减少动效 / 字号缩放、章节预渲染与稳定 key、大屏常驻目录侧栏、无障碍语义 |
| **P5** | 固定演示签名的 release 包、依赖许可证白名单、空壳合规扫描、CI 双产物发布 |

## P0 主干（已落地）

- **书源规则引擎**：自研 `RuleEvaluator`，CSS / XPath 简化 / JSONPath / 正则 / 变量 `@put/@get` / 规则链 `|`（保护引号内竖线）/ **完整 JS 沙箱**；`SourceEngine` 并发流式搜索、详情、目录分页、正文、换源保进度、书源兼容导入
- **内容流水线**：UTF-8 / UTF-16 / GBK 探测、净化规则、广告段过滤、简繁转换、TXT 智能切章
- **排版**：`Paint.breakText` 真实测量分页、字号/行距/段距/字距/页边距/首行缩进/两端对齐、四套预设、四种翻页、四种背景
- **缓存**：目录/正文分级缓存、LRU 上限、离线可读
- **同步**：WebDAV、OPDS、Kavita、Komga、Calibre-Web；进度带逻辑时钟与设备号
- **UI**：纸感设计系统、深浅双色阶、五页、流式逐源结果、目录/排版/换源浮层、笔记书签、热力图
- **合规**：不预置任何书源与内容，凭据仅本机保存

## P1 格式与听书

- `EpubParser`：container.xml → OPF manifest/spine → NCX/NAV 目录 → XHTML 正文与插图落盘；XXE 防护、相对路径规范化、EPUB 2/3 双兼容、无 spine 时兜底
- `PdfBook`：系统 `PdfRenderer` 按页渲染成 Bitmap，无需第三方渲染库
- `CbzBook`：ZIP 图片页 + 自然数排序（`page2` 在 `page10` 之前）
- `BookImporter`：四种格式统一入口，书籍复制到私有目录，正文与插图落缓存
- `TtsController`：逐段朗读、上下段、语速/音调、5/15/30/60 分定时停止；`HttpTtsEngine` 支持自托管朗读端点
- `ExcerptCard`：Canvas 自绘 1080×1440 书摘卡，可导出 PNG
- `ReadingWidget`：桌面小组件显示今日分钟 / 在读书名 / 笔记数

## P2 AI 与跨端

- `CompanionClient`：OpenAI 兼容端点，摘要 / 翻译 / 人物图谱 JSON / 词语解释 / 划线问答；端点、Key、模型全部用户填写
- `ParallelSheet`：当前章与相邻章并排对照，大屏双列、小屏上下
- `Store` 按本地档案隔离（书架 / 进度 / 笔记 / 配置），可新建与切换，旧数据自动迁移到 default
- `RssFeed`：RSS 2.0 / Atom 双格式解析
- `ThemeStore`：宣纸 / 竹青 / 墨夜 / 朱砂 四套本地主题包
- `Adaptive`：Compact / Medium / Expanded 三档，≥600dp 走双栏，阅读页大屏常驻目录侧栏

## P3 沙箱与同步深化

- `JsSandbox`：Rhino 解释模式 + `ClassShutter` 全禁（无 Java 类 / 网络 / 文件 / 反射）+ 表达式长度上限 + 单线程超时放弃 + 每源独立作用域
- `SyncEngine.merge`：逻辑时钟 → 时间戳 → 设备号确定性裁决；同版本同时间但内容不同时**冲突双留**（远端另存影子记录，不静默丢弃）
- `Prefetcher`：只补缺失章节，中断后继续；`Exporter`：标准 EPUB 2 与 TXT 离线导出

## P4 打磨

高对比色板、减少动效、界面字号缩放、章节分页按 `remember(contentText, cfg, wPx, hPx)` 预渲染、LazyColumn 稳定 key、平板目录侧栏与网格列数自适应。

## P5 发布与合规

- `app/release.jks` 为**固定演示签名**（与 AOSP 公开 debug.keystore 同性质），release 包可覆盖升级；正式上架务必替换为你自己的私钥
- CI 同时 `assembleDebug assembleRelease`，上传双产物、发布 Release、回写双 APK 到仓库
- `LICENSES.md` 依赖白名单；CI 扫描依赖声明、检查无 `assets/` 预置内容、校验签名
- 发布包未开启整包混淆，以保证 Rhino / Compose 反射路径稳定

## 依赖与许可证

见 [LICENSES.md](LICENSES.md)。核心新增依赖：**Mozilla Rhino 1.7.14（MPL-2.0）**，纯 Java、无 native、仅依赖调用未修改源码。其余为 Apache-2.0 的 AndroidX / Compose / OkHttp / coroutines。

未引入 Readium、QuickJS、Coil、Room、Retrofit、Glance 或任何 GPL/AGPL 库。EPUB/PDF 用系统 API 自研实现，因此**不具备 Readium 级 CSS 布局与固定版式还原能力**。

## 构建

云端：push 到 `main` 触发 `.github/workflows/build-apk.yml`。

本地：
```bash
gradle assembleDebug assembleRelease
```
要求 JDK 17 + Android SDK 34 + Gradle 8.2。

## 诚实列明仍未做到

- EPUB 是「解析成可重排文本 + 插图」，**不是 Readium 级原版 CSS 精排**；固定版式 EPUB、MOBI 转换、DRM 不支持
- 车机（Android Automotive）未单独适配；折叠屏铰链角度感知未做
- HttpTTS 只实现「端点合成 + 播放」，未做完整流式边合成边播与后台播放保活
- AI 伴读需要用户自带端点，工程不预置任何模型或服务
- release 包为演示私钥签名且未混淆，不能直接用于应用商店上架
- 主题商店是本地四套预设，不是在线主题市场

## 合规提醒

只将书源用于公版书、开放获取资源与你有权使用的自有文件；不要在陌生站点登录常用账号，不要导入带 Cookie / Token 的备份。
