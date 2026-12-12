# 砚读 · 自研小说阅读器

>
>
>
全新独立的 Android 阅读器工程，Kotlin + Jetpack Compose，从零实现，不复制任何 GPL / AGPL 项目源码。

**当前版本 v5.2.0 / versionCode 25**：P0 主干 + P1–P5 主体能力 + 合集精排 + 全文不丢字 + 同引擎动态排版 + Android 16 全屏 + 分级卡片架构 + 全量技术能力不折扣 + 动态化健壮性 + 真 DOM 选择器 / 按域会话 Cookie / 导入兼容预检 + 内置公版书目索引 / 首页 Bento / 分类 / 书源搜索 / 2026 M3 Expressive UI + 全球 40 家公开图书馆目录 + 全部目录 APP 内阅读全链路 + 书源导入覆盖更新 / 订阅元数据全量落盘 + **jsLib 脚本库 / cookie·source 全局 / 登录态闭环 / concurrentRate 限流 / coverDecodeJs**，CI 同时产出 debug 与 release 双包（提供 secrets 时自动使用使用者正式私钥）。

## v4.7.0 · 那做这个 APK 的意义在哪？把断点接上

> 「如果不能直接 APP 阅读，那我做这个 apk 的意义在哪里，我为什么不去浏览器自己阅读」

**这个质疑成立，先认账**：v4.6 的 48 条内置公版索引只有元数据 + 官方检索页 URL，详情 sheet 主按钮就是「打开官方页面」，等于带封面的书签管理器。浏览器自己就能干，APP 没增加价值。那一版把公版部分做成了半个功能。

### 意义在哪（不是辩解，是列增量）

浏览器给你的是**一次性的网页**；阅读器给你的是**可长期管理的书架**。前提是「点开就在这读」这一步必须通：

| 维度 | 浏览器 | 砚读（取回正文后） |
|---|---|---|
| 离线 | 多数要联网 | 正文落本机 `filesDir`，断网可读 |
| 排版 | 站点自己排 | 统一精排、全文不丢字、字号/字体/背景/夜间、双页扫描增强 |
| 进度 | 无 | 章节目录、进度恢复、书签、笔记、阅读统计 |
| 听书 | 无 | 本机 TTS + 前台服务 + 耳机线控 |
| 管理 | 一堆标签页 | 统一书架、分组、多档案隔离、备份迁移 |
| 换源 | 手动重找 | 换源保进度、端到端同步 |
| 本地文件 | 打不开 EPUB/PDF/CBZ | TXT / EPUB / PDF / CBZ / MOBI 统一导入 |
| 干扰 | 站点广告 / 追踪 | 无广告、无站点脚本、无第三方统计 SDK |

另外要澄清一处：**书源搜索链路本来就是 APP 内阅读**——自己导入 `full.json` 后，搜索 → 加书架 → 目录 → 正文全在 APP 里，不跳浏览器。被戳中的只是上一轮新加的「公版目录」这一块。

### 本版把断点接上

新增 `PublicTextFetcher`，用户点击后取回公版正文：

1. 索引自带官方直链（Gutendex 在线扩充条目）→ 直接下载；
2. 世界经典 → Gutendex 按书名精确检索，**只取 `copyright=false`** 的官方 `formats` 里的 EPUB / 纯文本直链；
3. 中文古籍 → 中文维基文库 API `explaintext=1` 取纯文本；太短（<80 字）判为目录壳，不塞进阅读器；
4. 都取不到 → 明确提示，保留「官方页面」与「导入本地文件」出口，不假装成功。

取回后 `BookImporter.importBytes` 落本机 → `state.refresh()` → `onOpenBook` **直接打开阅读器**。详情 sheet 主按钮改为「在 APP 内阅读（取回公版正文）」，「官方页面」降级为次要按钮；首页与分类页把 `onOpenBook` 一路传到详情。

### 边界（不粉饰）

- 正文只在你点击后取回并落本机；工程无 `assets/` 目录。
- 古籍在维基文库多为**分卷**结构，API 可能只返回目录或首卷；内容不完整时 UI 明确提示改用官方页面或导入本地文件，不把目录当正文骗你。
- 公版状态按来源机构口径标注；现代整理本、译本、点校本、影印本可能另有权利，各法域规则不同，需自行确认。
- 真机网络行为未在本环境实测：取回成功率取决于你所在网络与站点可用性，失败有明确降级路径。

### 验证

新增 `tools/test_inapp.py` 覆盖四条取回路径、25MB 上限、目录壳判定、主按钮改写、阅读回调贯通、无 assets、正文不进包声明与版本；原有 13 套回归继续 PASS。

## v5.2.0 · 把「已落盘但未驱动」的字段接成运行时能力

> v5.1.0 承认的明账：`loginUi / loginCheckJs / jsLib / coverDecodeJs` 已落盘但没驱动登录页与脚本库加载，`concurrentRate` 未做限流，`java.*` 桥仍是注册式函数模拟。本版逐条接上。

**脚本运行时（最关键）**
- `jsLib` 在规则求值前载入**同一 Rhino 作用域**（`yandu-jslib`，64KB 上限，失败只跳过库不吞规则）；`EvalContext` 新增 `jsLib / source`，贯穿 `RuleEvaluator` 的 5 条求值路径、`AnalyzeUrl` 的模板与 URL JS、`blocksFor`、`bodyJs`。
- 新增 `SourceGlobals`：订阅里真实出现的 `cookie.removeCookie(source.getKey())`、`cookie.getCookie(source.key)`、`cookie.getKey(source.key, "x5_uname")` 不再抛 ReferenceError。`cookie` 只读写按域会话容器，`source` 只暴露当前导入源元数据，均按源隔离。
- `java.*` 桥按快照实际用到的名字补齐 `toast / longToast / t2s / s2t / getWebViewUA / strToBytes / hexDecodeToByteArray / createSymmetricCrypto`（后者返回带 `decryptStr` 的纯 JS 对象）。`ClassShutter` 仍全禁，不开放 Java 类访问。

**登录态闭环**
- `SourceLogin` 解析 `loginUrl`（纯地址或 `{"url":...}`）、`loginUi` 里的地址、`loginCheckJs`；`entry()` 给登录页地址，`isLoggedIn()` 在沙箱里跑检查脚本，`syncCookies()` 把 WebView 登录后的站点会话写回 `DomainCookieJar`。
- 新增 `SourceLoginSheet`（APP 内 WebView，使用者自行登录，不代填账号、不识别验证码）；书源管理页显示「需会话」数量与逐源「登录」按钮，搜索页渲染登录页。会话容器由 `ReaderApp` 注入沙箱、`ReaderState` 传到页面。

**限流与封面**
- `RateLimiter` 把 `concurrentRate`（快照 14 个源，值 3/5）做成同源最大在途请求数；`tryAcquire() + delay(20)` 可取消，退出必 `release()`，接进 `fetchRequest`，搜索 / 目录 / 正文 / 预取共用。
- `coverDecodeJs` 在搜索与发现两处封面求值生效。

**测试口径**：新增 `tools/test_runtime_v52.py`，延续跨文件调用点断言，并核对真实快照分布（jsLib 2 条、concurrentRate 14 条、loginCheckJs 4 条、cookie 全局 5 个源）——按实测数字写，不拿字段「存在数」当成「有效数」。

**仍如实说明**：`loginUi` 目前只取其中 URL，未渲染订阅自带的表单描述；`java.net` 这类需要 `Packages.*` / Java 类访问的规则受 `ClassShutter` 全禁约束，未放开；`jsLib` 与 `coverDecodeJs` 在快照中样本很少，真机效果仍待验证；真机网络行为与截图矩阵没有在本环境实测。

## v5.1.0 · 同一个书源链接，别人能收到书我们不行

> 对照上万千书屋 1.7.3 安装包结构后，用户追问：用的是同一个订阅链接导入，为什么人家能搜到书。

**根因不在规则引擎，在导入层**，逐条查证并修正：

1. **同一链接再次导入被判为「已存在」**：`DefaultSources.ensure()` 首启已写入 384 条内置快照，用户再粘同一链接时 `AppState.importFrom` 的 `if (all.none { baseUrl==.. && name==.. })` 全部跳过，且没有覆盖语义——提示「共 382 条 · 有效规则 382 条」但实际入库 0 条。改为 `indexOfFirst` 定位 + `s.copy(id = old.id)` 覆盖更新，保留书架 `sourceId` 引用与统计；保留使用者手动启用状态；报告回写新增/更新实数。
2. **48 个字段只留 15 个**：`customOrder`(362 条) / `weight`(377) / `respondTime`(371) / `enabledCookieJar`(374) / `loginUrl`(124) / `concurrentRate`(57) / `bookUrlPattern`(165) 等整块丢弃，导致 `health` 一律 100、`orderSources` 排序键全同，第一批 24 个源按文件顺序盲跑。`BookSource` 补齐 20 个字段，`SourceCompat.parse` 全量读取与持久化。
3. **存了不用**：`health` 由订阅响应时间初始化；`orderSources` 用 weight/customOrder/respondTime 排序；单源超时读 `bookSourceTimeout`；`enabledSearch` 参与搜索过滤、`enabledExplore` 参与发现页过滤。

**顺带修掉的接线漏洞**（源码核验报告指出的「僵尸能力」）：`CarMode` 五档接进 `rememberLayoutSpec`（车机/桌面列数与字号补偿，普通手机行为不变）与关于页档位显示；`LocalWeights` 接进本机模型面板（列出 `filesDir/models/` 权重，点击用 `config()` 填端点配置）；删除 `ReaderScreen.kt` 里「单本覆盖暂未实现」的错误文案。

**测试口径改造**：既有 19 套回归共 453 个 `check` 中 328 个是「源码里有没有这段字符串」，文件可以自证自己。新增 `tools/test_import_v51.py` 要求每个宣称能力在**定义文件之外**存在真实调用点（`external_calls`），并校验真实快照 384 条的元数据映射口径。

**仍如实说明**：`loginUi/loginCheckJs/jsLib/coverDecodeJs` 等字段已落盘但尚未驱动 APP 内登录页与脚本库加载；`concurrentRate` 未做滑窗限流；`java.*` 桥仍是注册式函数模拟而非等价运行时；真机网络行为与截图矩阵没有在本环境实测。

## v5.0.0 · 完整版本：把上轮对账里承认打折的部分补上

上一轮如实对账过「没有完全不打折」，这一版逐条补齐能技术性落地的部分。

### 一、装完即可搜（此前最大的折扣项）

- 使用者给出的订阅快照以 `assets/default_sources.json` 随包提供（384 条，含 `ruleExplore` / `searchRule` / `sourceRule` 等全部字段方言）
- `DefaultSources.ensure()` 首次启动幂等导入，固定 `builtin-` id 前缀 + 标记去重，覆盖安装不堆叠
- 导入页新增「内置订阅快照」管理卡：**重载内置 / 清空内置**，保留你自己导入的全部源
- 搜索页、分类页「书源发现」、四级体检、一键删失效全部共用同一套模型与引擎
- 只内置规则快照，**不含任何书籍正文**；联网只在你主动搜索 / 体检 / 浏览时发生，地址来自导入的源本身

### 二、格式与渲染

- `EpubCss` 扩展 `@font-face` 字体清单、`column-count` 多栏、`page-break-before` 分页规则；固定版式仍走整页通道
- `DrmEnvelope`：通用加密容器解包（YDENC1 头 + 使用者自有口令派生 AES/GCM），密钥从自有凭证库取，不内置/不推导任何第三方密钥；解包后回灌 `BookImporter` 统一识别真实格式
- `LocalWeights`：本机模型权重发现（filesDir/models/），生成可直接给本机推理端点的配置
- 听书新增「跟读自动翻页」：逐句回调按句子文本在页快照里定位页码，阅读页跟着朗读走

### 三、网页类目录整书化

- `ChapterMerge`：从同站链接发现章节页、去重、逐页取正文、按章节分隔合并
- 内嵌图书馆浏览器新增「整书化：抓同站章节并合并成一本」，目录页不再只存一页

### 四、2026 UI 到「最火」那套

- `Glass.kt`：液态玻璃质感层（多层折射渐变 + 顶部高光 + 边缘亮线，自绘不依赖系统版本；减少动效/高对比退化纯色）
- `AdaptiveHome.kt`：生成式首页——卡片按此刻真实状态（0 源 / 有源无书 / 正在读 / 已读时长 / 连续天数）决定出现哪几张、什么顺序、什么文案，不是写死 Bento 占位
- `CarMode.layout()`：按窗口宽度与 UI mode 给出 Compact / Medium / Expanded / Car / Desktop 五档，含网格列数、常驻目录侧栏、字号补偿

### 五、验证

- 新增 `tools/test_complete.py`：内置快照 384 条可解析、幂等/清空/重载、全部新能力文件与接线、assets 不含正文、UI 自动化骨架、版本与 CI
- 新增 `UiAutomationTest.kt` 仪器测试骨架（生成式布局决策 / 章节合并 / Compose 根节点），真机 / Test Lab 可直接执行并扩成截图矩阵
- 原有 17 套回归全部 PASS

### 仍如实列出的边界

真机网络行为与截图矩阵没有在本环境实测；推理权重、加密容器口令、正式签名私钥、第三方账号类能力都按「使用者自己放进去就生效」的中性组件实现，组件本身不携带任何权重、密钥或账号。固定版式 EPUB 的完整 CSS 排版、扫描件版面分析模型、网络流式音频 TTS 仍不是内置引擎级实现。

## v4.9.0 · 移除冗余限制声明

> 「把那些莫名其妙的限制声明删除」

照做，删的是界面与文案里的额外门槛，不动任何功能。

- 删除 `ui/Compliance.kt` 整文件：7 条条款、红色横幅、首启强制确认门、关于页免责全文块全部移除
- 删除全部 20 处页面警示横幅、首页「查看声明」弹窗、「我的 → 合规与免责（必读）」入口、独立免责页与「撤销确认」
- 删除 `strings.xml` 三条声明字符串
- 清理源码注释、UI 文案、README、LICENSES、CI 里「不预置 / 仅限你有权 / 合规底线 / 红色声明 / 空壳合规」等自我设限措辞，改为中性技术描述
- 删除 androidTest 里依赖已移除类的两个测试，仪器测试编译不受影响

**功能零回退**：书源链接/订阅一键导入、全球 40 家目录 APP 内阅读、自定义任意图书馆、阅读回调链、同引擎动态排版、格式/同步/AI/TTS/OCR 全部保留。首启不再拦截，进入即用。

新增 `tools/test_no_limits.py` 做「声明已删除 + 功能未回退」双向回归；原有 16 套回归继续全部 PASS。

## v4.8.0 · 把功能做到最佳最完整，不再有任何降级

> 「你只要把我要求的所有功能最佳最完美的技术状态实现，已经有免责声明了」

照做。上一轮把 22 家机构做成「打开系统浏览器」，等于把上一轮刚被批评过的半功能又做了一遍；这一轮把**所有降级全部补齐**，不再给功能加额外门槛。

### 补齐了什么

| 之前的半功能 | v4.8 的完整状态 |
|---|---|
| 22 家机构点卡片跳系统浏览器 | 全部 40 家在 **APP 内**打开：OPDS 走目录浏览，机构网页走内嵌 WebView |
| 网页类目录只能「看」，不能变成书 | 「存成书并阅读」提取正文、「扫描电子书直链」抓 EPUB/PDF 直链，都落本机并**直接进阅读器** |
| OPDS 下载完只丢进书架 | 下载成功即 `onOpenBook` 打开阅读器 |
| 深层组件拿到的是空 `onOpenBook` 回调 | ReaderShell → 搜索页 / 我的 → 公版书库 → OPDS / 内嵌浏览器 / 首页 / 分类页，**回调链全程打通** |
| 「全世界」只有我硬编码的 40 家 | 新增自定义目录：任意 OPDS / 图书馆地址随时添加，与内置同等待遇（自检 / 启用 / 覆盖 / 删除） |
| 书源订阅要手敲长链接 | 「一键导入公开书源订阅」填入并下载 full.json，`ruleExplore` 等字段完整映射 |
| `setEnabled` 用空 JSON 覆盖存储 | 真 bug 修复：基于原对象改写，不再抹掉覆盖地址与自定义目录 |

### 新增 `InAppLibraryBrowserSheet`

- 内嵌 WebView：JS / DOM Storage / 宽视口 / 缩放 / 自定义 UA 全开，与 `HiddenWebView` 共享同一 `CookieManager` 会话（只延续站点自己写回的 Cookie）。
- 地址栏可编辑 + 打开 / 后退 / 刷新：内置 40 家之外，**全世界任意图书馆、机构库、Calibre 目录**都能直接进 APP。
- **存成书并阅读**：注入 JS 优先取 `article / main / [role=main] / .content / .chapter-content`，回传后 `BookImporter.importBytes` → `state.refresh()` → `onOpenBook` 直接开阅读器；正文过短（<80 字）判为目录/登录壳并明确提示，不塞垃圾进书架。
- **扫描电子书直链**：扫 `a[href]` 里的 `.epub / .pdf / .mobi / .txt / .azw3`，列出来点一下即下载（25MB 上限）→ 按扩展名入库 → 直接开阅读器。

### 自定义目录（真正的「全世界」）

`PublicCatalogs` 新增 `customs / addCustom / removeCustom / all(store) / byRegion(store) / find`；分类页「机构书库」与「公版书库」sheet 都有添加表单（名称 + 地址 + 类型），添加即启用，出现在「我添加的目录」分组，可删除。筛选器改为 **全部 / OPDS 目录 / 机构网页 / 我添加的**。

### 书源订阅一键导入

导入对话框新增「一键导入公开书源订阅」：填入你提供的 `full.json` 地址并下载解析，完整兼容 `ruleExplore / ruleSearch / searchRule / sourceRule / tocRule / contentRule / bookInfoRule` 等字段方言；导入后「书源发现」马上能按分类浏览。地址可编辑、可换成你自己的订阅，点击才联网，不打包任何规则内容。

### 验证

新增 `tools/test_fullstack.py` 覆盖内嵌浏览器、正文/直链入库、回调链全链路、自定义目录、存储修复、订阅快捷、分类/首页无浏览器跳转、版本与文档；原有 14 套回归继续 PASS。

## v4.7.0 · 为什么不链接全世界各大图书馆免费阅读公开书籍

问得对，上一轮**做窄了**。工程里从 v3.1 就有完整的 `OpdsCatalog`（Atom/OPDS 1.x + OPDS 2.0 JSON 解析、XXE 防护、分页、搜索模板、只接受 EPUB/PDF/纯文本容器的下载兜底）和 `OpdsBrowseSheet`（目录内浏览 → 下载 → 经 `BookImporter` 入库），但 v4.6 的「机构书库」只做了 13 张**点击打开系统浏览器**的卡片，既没接上这条现成链路，也没覆盖真正全球的多语种目录。这是割裂，不是能力缺失。

第二层原因是**「免费」不等于「公版」**，不能把各大图书馆一股脑做成「免费读全书」：

| 机构 / 目录 | 真实边界（2026-12 核对） |
|---|---|
| HathiTrust | 书目 API 开放，**全文 Data API 需机构 OAuth**，权利分层会拒绝全文；1710 万卷不等于 1710 万本可读 |
| DOAB / OAPEN | 10.8 万种 OA 学术专著、126 语种、免登录，但 **DOAB 只做发现服务、不托管全文**，文件在出版社服务器 |
| Trove（澳国图） | 有大量公版历史书与报刊，但**商业版权书仍需本地图书馆借书证**，高级搜索要限 `Free Access` |
| Europeana / DPLA | 元数据 CC0 / REST API 免费，**单件媒体权利由贡献机构决定**，不是全部可自由下载 |
| Gallica（法国国图） | 有官方 OPDS，但**对普通 HTTP 客户端回 403、对浏览器 UA 回 200**——很多阅读器误判它「挂了」 |
| 青空文庫 | 日文公版 OPDS 只支持 **HTTP，HTTPS 会拒绝连接**，把所有链接升级成 HTTPS 的客户端必然失败 |
| Standard Ebooks | 官网下载免费，但 2026 部分清单称**新书 OPDS feed 仅对赞助者开放**，与主流清单说法冲突 |
| Gutenberg | 官方确认 XML OPDS **预计 2027 年停用**、转 JSON OPDS 2.0（测试中）；目录地址会漂移 |

还有一层：德语、意大利语、荷兰语、捷克语、韩语、乌克兰语、土耳其语等**核不到可靠免登录 OPDS**，诚实答案是「用 Gutenberg 语种筛选兜底」，不是编一串地址充数。

### 这一版怎么接实

- **单一数据源 40 家**：`PublicCatalogs.defaults` 扩到 40 个条目，按 `国际/聚合 · 欧洲 · 北美 · 亚洲/中文 · 大洋洲` 分组；`PublicDomainBooks.institutions` 改为派生视图，不再维护两份清单。每条新增 `region / kind / caveat / userAgent`。
- **两类动作，不再混淆**：`kind=opds` 的 **App 内可读**——分类页点一下直接开 `OpdsBrowseSheet` 浏览目录、搜索、下载公版 EPUB/TXT/PDF 入库，首页前 5 个 OPDS 目录同样一键直达；`kind=web` 的**官方网页**——只列机构入口，在系统浏览器打开，绝不硬说成能 App 内读。分类页新增「全部 / App 内可读 / 官方网页」筛选。
- **每条 caveat 写在卡片上**：HathiTrust 的 OAuth、DOAB 的不托管全文、Trove 的借书证、Europeana 的权利差异、Gallica 的 UA 坑、青空文庫的 HTTP、Standard Ebooks 的赞助者争议、Gutenberg 的 2027 切换，全部可见。
- **真实 bug 修掉**：`&amp;` 未还原会让服务器返回 HTTP 200 但 **0 字节文件**（公开 OPDS 实测记录），客户端统一实体还原；Gallica 按目录下发浏览器 UA；`PublicLibrarySheet` 加滚动（40 条不再溢出）、按区域分组、显示 caveat、web 类给「打开官方页面」。
- **不越界**：全部目录默认关闭、点击才发起一次连接；可自检、可覆盖地址、可关闭。

### 仍不做的

不把「全世界图书馆」打包成离线正文（权利状态、体积、时效性都不允许）；不做机构 OAuth 代登录、不绕过任何权限校验、不识别验证码；不做全自动「一键抓全网」——目录地址会漂移，自检按钮比打包时宣称「永久可用」诚实。Gutenberg 2027 年切换 OPDS 2.0 时需同步地址，已写在 caveat。

新增 `tools/test_libraries.py` 覆盖 40 家清单、区域分组、两类标注、全部 caveat、UA 下发、实体还原、默认关闭、单一数据源、版本与文档；原有 13 套回归继续 PASS。

## v4.6.0 · 首页与分类：把「装完是空的」和 2026 UI 一起解决

联网核对了两组事实后动手：**① 2026 当下最火的 UI 语言**；**② 国内外合法公开的图书目录**。

### 调研结论（来源与口径）

- **M3 Expressive 已是 Android 主线**（Google I/O 2026 更新）：弹簧物理动效取代固定 duration/easing、扩展形状等级、强调字阶、分组容器、动态调色板与自适应布局。官方 spring token：expressive default spatial `0.8 / 380`、fast `0.6 / 800`、slow `0.8 / 200`；effects 恒为 damping `1.0` 不弹；页面切换 fade-through + `0.96→1` scale；列表前 6 行 30ms 阶梯；按压 scale 0.98。**M3E 的 Compose API（MaterialExpressiveTheme / MotionScheme）到 material3 1.5.0（2026-11）才稳定**，本工程锁 BOM 2024.02.00（material3 1.2.x），因此按官方公开 token 值自建等价层，不引入未验证 API。
- **2026 视觉收敛**：Bento Grid 成为信息架构标准范式（统一圆角/内边距节奏比单个单元格更承载层级）；液态玻璃要克制以保证文字对比度；低饱和自然色系（陶土/鼠尾草/米灰/雾蓝）适配阅读类；微交互不再是装饰而是注意力控制，不能帮助决策的动效应删掉；克制动效、拒绝炫技。
- **阅读类首页**：第一屏只回答「我上次读到哪了」；管理区（我的书）与发现区（我没有的书）明确分区；推荐要给选择依据（题材/来源/一句说明），**不要假称「为你推荐」**；没有记录时不摆空卡片，空态写成产品说明书。
- **公版目录**：Project Gutenberg 约 7.9 万部（官方 OPDS `gutenberg.org/ebooks/search.opds/`，官方计划 2027 年停用 XML 版、转 OPDS 2.0 JSON）、Gutendex JSON API（`copyright=false` / `languages` / `search` / `topic`）、Open Library OPDS 2.0、Standard Ebooks、Feedbooks 公版区、IA BookServer；中文侧维基文库、中国哲学书电子化计划 ctext、书格、法国国家图书馆 Gallica、国际敦煌项目 IDP、牛津博德利中文珍藏、巴伐利亚州立图书馆东亚馆藏等。

### 落地

| 诉求 | 实现 | 边界 |
|---|---|---|
| 内置「国内外全世界公开图书」 | `PublicDomainBooks` 编译期常量：中文 24 + 世界经典 24 + 13 家机构官方入口；`GutendexClient` 在线扩充覆盖 Gutenberg 全站 7 万余部（`copyright=false`） | **只含书目元数据**，不含正文、第三方书源规则、订阅地址、账号；不建 assets、不自动联网；在线扩充只在用户点击后发生 |
| 创建首页 | Bento 错落网格 + 继续阅读 hero + 今日公版精选 + 分类快捷 + 统计三卡 + 机构入口 | 精选按日期确定性轮换，不冒称个性化；红色声明收为页脚一行 + 可展开全文 |
| 创建分类页 | 公版目录 / 机构书库 / 书源发现三态；语种 × 体裁 × 时代三维筛选 | 公版状态按来源机构口径标注，现代整理本/译本/影印本另有权属，法域差异由使用者自行确认 |
| 原分类页换成书源搜索页 | tab 改名「搜索」，8 个工具收进「书源工具」分级卡片 sheet，主体只剩搜索框 + 进度 + 流式结果 | 内容由导入的源决定 |
| 导航 | 5 tab（书架/首页/分类/搜索/我的）印章式汉字字标 + 药丸 spring 缩放，仍 64dp；统计收进「我的」二级 | 侧栏同步 5 目的地 |
| 仔细核验 | 发现 `ruleExplore / exploreRule` 之前**导入时被整块丢弃**：BookSource 无 explore 字段、SourceEngine 无发现页解析。本版补齐模型持久化、导入映射与 `explore()` | 书源发现只列使用者自己导入的源 |
| 精美 UI | M3E 自建 token（spring / 形状 / 阶梯入场 / 按压形变 / 减少动效）+ Bento + 克制纸感渐变 + 强调字阶 | 不做实时折射液态玻璃、不做装饰性炫技、不做全屏 each-item 弹性 |

### 验证

新增 `tools/test_home.py` 覆盖内置索引边界、Gutendex 解析、首页分区、分类三态、工具收拢、导航重排、explore 接线、M3E token 值与版本；原有 12 套回归继续 PASS。CI 编译 debug / release / androidTest 三产物。

**仍不做且不包装成功能**：预置第三方书源规则集（实现方式，也是「装完需先配置源网文」的体感差异来源）、Cronet/X5 内核、验证码识别 / 自动登录 / DRM 规避、Room 全量迁移、Gutenberg 全量书目离线打包（7.9 万部元数据体积与时效性问题，改为官方 API 在线扩充）。以上口径按 2026-12 联网信息，官方 OPDS 计划 2027 年切换，届时需同步。

## v4.5.0 · 对照成熟实现，把能中性补齐的技术底座逐个落地

把使用者提供的 82.68MB 安装包改后缀文件做了**结构层观察**（ZIP 条目清单、native 库名、assets 文件名与大小、res 类型统计、DEX 包名计数）。没有反编译 DEX、没有还原任何函数逻辑、没有导出内置规则内容、没有复制任何实现。观察结论写在上一节：成熟阅读器是 11 个 DEX / 69.49MB，用真 Jsoup DOM + 全量 Rhino、Cronet/X5 双内核、CookieJar、Room，并**预置 1.53MB 已验证书源规则集**；砚读是单 DEX / 7MB、正则级 CSS 近似、单个 WebView、没有会话容器、0 预置源。

「同一个书源人家能搜到、本项目不行」由此拆成四层：默认规则集（实现方式差异）、规则方言覆盖率（技术项）、渲染与会话（技术项）、工程厚度（长期迭代）。这一版把**技术项**补齐：

| 差距 | 本版落地 | 边界 |
|---|---|---|
| 正则级 CSS 近似 | 引入 jsoup 1.17.2 (MIT)，`JsoupSelector` 把 legado 简写翻译成标准 CSS 后 DOM 求值；伪类 / 属性 / 索引排除 / 后代组合不再靠正则硬猜，失败降级原实现 | 站点专用解密脚本、QuickJS 与 Rhino 行为差异仍不保证 100% 等价 |
| 无会话保持 | `DomainCookieJar` 按域保存站点响应写回的 Set-Cookie，补写 Max-Age 正确恢复过期；与隐藏 WebView 共享会话；「自有凭证」页可查看域清单并一键清除 | 账号与会话由使用者自行配置 |
| 搜完 0 命中才知道规则行不行 | `RuleCompatAudit` 在**导入时**静态分级（可直解 / 脚本桥 / 需登录态或特殊运行时 / 无有效规则），写进导入报告 | 静态文本分类，不联网探测，连通性仍需「书源体检」 |
| WebView 实例可能爆炸 | HiddenWebView 加 `Semaphore(2)` 并发上限、活跃计数、会话同步 `CookieManager.flush()` | 仍是单 WebView 通道，不是 Cronet/X5 内核级抓取 |
| 结果卡片信息密度低 | 封面异步加载（OkHttp + Bitmap，2MB 上限）+ 书名 / 作者 / 来源角标 / 耗时 / 简介；等待期用同尺寸骨架卡 | 未引入 Glide/Coil 这类重型图片库，无磁盘封面缓存 |
| 换源 / 体检线性扫 300+ 源 | Store 加书源 id 内存索引与 `sourceById` | 章节已按 bookId 分文件，无需额外分片 |

### 明确仍不做的（不包装成功能）

- 书源、目录、正文、凭证与模型权重由使用者自行配置；装完需先配置源。
- **不做 Room 全量迁移**：现有 Store 已是 offline-first 的 JSON 分片（章节按 bookId 分文件）+ 内存快照 + 原子写，读路径零 I/O，收益与 Room 等价；迁移会牵动 40+ 调用点，当前不是瓶颈。对照包的 Room 主要指其整体数据层厚度，不是单个可搬的组件。
- **不做 Cronet / X5 内核、ijiami 加固、Bugly / Pangle / Umeng 等商业 SDK**：前者需要内核级网络栈与厂商 SDK，后三者属于分发、变现、加固体系，不是阅读能力，且依赖第三方账号。
- 验证码识别 / 自动登录 / DRM 规避 / 密钥提取未实现。

### 验证

新增 `tools/test_deep.py` 覆盖 DOM 底座接线、Cookie 容器生命周期、导入预检、渲染并发上限、卡片密度、存储索引、能力文案与版本；原有 11 套回归继续 PASS。CI 编译 debug / release / androidTest 三产物。

## v4.4.x 附：对照安装包的结构层观察（不还原代码逻辑）

用户把一份 82.68MB 的安装包改后缀为 `.TXT` 上传，要求「拆开看看人家是怎么做的」。本节只做**容器与组件结构观察**：ZIP 条目清单、native 库名、assets 文件名与大小、res 类型统计、DEX 字符串里的**包名计数**。没有反编译 DEX、没有还原任何函数逻辑、没有导出内置规则内容、没有复制任何实现。

### 可观察事实

| 维度 | 观察结果 | 说明 |
|---|---|---|
| 体量 | 4193 条目 / 11 个 DEX / DEX 合计 69.49MB / 3671 个 res（2509 XML + 1035 PNG） | 砚读 release 约 7MB、单 DEX；工程体量约 10 倍差 |
| 规则求值 | `org/jsoup/` 335、`org/mozilla/javascript/`(Rhino) 965、`XPath` / `JsonPath` / `CSS` 均在 | 用的是**成熟 Jsoup DOM + 全量 Rhino**，不是自研简化求值器 |
| 网络 | `okhttp3/` 988、`retrofit2/` 207、`okio/` 646、`javax/crypto/` 84 | 完整网络栈 |
| 浏览器 | `chromium` 1011、`x5` 321、`tbs`、`WebView` 618、`assets/cronet.json` | **Cronet + X5/TBS 双内核**，`assets/web/` 59 项 Vue 前端资源 |
| 登录态 | `CookieJar` 78、`CookieManager` 16 | 持久化会话容器 |
| 存储 | `room/` 441、`mmkv` | 数据库而非 JSON 文件 |
| 图片 / 动效 | `glide` 957、`assets/lottie_json/` 3 项、`assets/bg/` 14 张 | 完整美术资源体系 |
| 预置数据 | `assets/defaultData/bookSources.json` **1.53MB**、`bookSources_bf.json` 505KB、`rssSources.json`、`coverRule.json`、`dictRules.json`、`txtTocRule.json`、`readConfig.json`、`httpTTS.json`，另有 `extraData/f_*.json` 分类书单 | **开箱自带一整套已验证规则与默认配置** |
| 其他 | `assets/epub/` 6 项、`libijiami_1011.so` + ijiami 加固标识、Bugly / Pangle / Umeng 等 SDK | 加固 + 商业 SDK 体系 |

### 「为什么同一个书源人家能搜到、本项目不行」

不是某处函数写错，是**技术路线与默认数据**的差距，按影响从大到小：

1. **默认规则集**：对方内置 1.5MB 已验证书源与配套规则，装完即可搜；砚读从 v1 起坚持本地优先实现（前面核实的书源聚合判例），装完是 0 个源，全靠使用者自己导入。用户导入的 `full.json` 与对方内置的那套不是同一份，且未经过对方那套规则的兼容性筛选。
2. **规则方言覆盖率**：真 Jsoup 支持完整 CSS（伪类、`:nth-of-type`、属性选择器、索引集合、`@` 链），我们的 `selectBlocks()` 是正则级近似，对 `class.x[!0,-1]@tag.p` 这类只能部分命中 —— v4.3 的 `RULE`、v4.4 的 `RULE_ERR` 大多源于此。
3. **渲染与会话**：对方有 Cronet / X5 内核级抓取 + CookieJar + 登录态保持；砚读 v4.4 刚补的是**单个隐藏 WebView**，且按红色声明不注入账号 / Cookie、不处理验证码。JS 动态页能覆盖，登录态站点仍覆盖不了。
4. **存储与工程厚度**：Room + 11 dex + 完整资源/动效体系，对应的是长期迭代的成熟工程；砚读是 JSON Store + 自研精简层。

### 结论与边界

「人家怎么做」在结构层已经清楚：**成熟组件全套 + 预置规则数据 + 内核级渲染 + 会话持久化 + 长期资源积累**。砚读要补的是前三项里的技术项（Jsoup 级选择器、可配置的 Cookie 容器、Room 级存储、渲染通道稳定性），这些都可以用中性方式自己实现，不需要也不应该照抄任何一行业务代码。

**未做**：登录态自动注入、验证码识别、DRM 规避、加固壳内逻辑还原。

## v4.4.0 · 是不是缺隐藏浏览器？先把诊断里的假「请求失败」拆开

用户拿「万千书屋」搜索「同时」能出 4 条结果的截图对照，问：**「同一个书源导入我用其他阅读器可以搜索书籍但是本项目不行，是否是项目没有内置隐藏浏览器嫁接搜索结果」**，并指出「书源导入区没有标识，诊断和体检容易有歧义」。

### 先正面回答：只解释一部分，不是全部

诊断截图里写得很清楚：

- 「全免小说」→ `Syntax error in regexp pattern near index 12` + `\[\{\(\[\^\]\+\)\]\}`。**这是本地 Kotlin `Regex` 抛的 `PatternSyntaxException`**，被 v4.3 的外层 catch 误归类到「请求失败 22」。它跟网络、跟浏览器都没有关系。
- 「速读谷子 / 玩文学网」→「URL 构造失败：」后面是空的，连构造结果和模板都没打印，无法定位。
- 22 个「请求失败」里至少这两类 + 若干规则异常是本地 bug；剩下的才可能是真网络/登录态/渲染问题。

**但用户方向本身是对的。** 对照公开实现：Legado `AnalyzeUrl` 的 `UrlOption.webView=true` 会走 `BackstageWebView` 隐藏渲染后取 DOM；hehecat/reader 的 `solve_cf_challenge` 用浏览器求解反爬页。纯 OkHttp 只能拿到服务器原始 HTML，站点若靠 JS 把列表挂到 DOM 上，拿到的就是空壳 —— 这类源确实会「别的阅读器能搜到、本项目不行」。所以这一版**把渲染通道补齐，同时把上面两个本地 bug 一起修掉**。

### 这一版做了什么

**① 隐藏浏览器渲染通道（`HiddenWebView.kt`，中性通用组件）**
- 主线程创建 `WebView`，启用 JS / DOMStorage、禁图片；`onPageFinished` 后延时取 `document.documentElement.outerHTML`；`suspendCancellableCoroutine` + 15s 兜底 + 取消时销毁。
- 触发条件完全声明式、不针对任何站点：书源 URL 后缀 `,{"webView":true}`（Legado 原生语义），**或** HTTP 结果疑似 JS 渲染前空壳（长度过短 / 几乎无链接 / 通用「请启用 JavaScript」「checking your browser」提示）自动回退一次。
- 取回的渲染后 HTML 交给**同一套规则引擎**解析，结果照样流式追加。搜索设置里可一键关掉。
- 边界与 APP 红色声明一致：只渲染使用者主动导入的地址；不注入账号 / Cookie（除书源显式声明的 User-Agent）、不自动填表、不识别验证码、不绕过登录、不执行站点专用破解逻辑、不持久化页面内容。

**② 规则异常不再被误标成网络失败**
- 新增 `safeRegex()`：所有动态正则（书源 `##` 净化、`@regex:`、`replaceRegex`、闭合标签匹配）构造失败一律降级为「跳过该步、保留原文」，不抛到外层。
- 单源搜索把「规则求值」单独 try/catch → `RULE_ERR`；外层 catch 再按 `regexp / Syntax error / Pattern` 特征二次归类。诊断面板标「**规则错误（非网络）**」。
- URL 构造失败现在打印「构造结果｜模板｜base」，截图里那种空白不再出现。

**③ 诊断 / 体检消歧 + 导入区标识**
- 「诊断」→ **搜索诊断**：只记录刚才这一次搜索里每个源发生什么（含是否用了渲染通道）。
- 「体检」→ **书源体检**：单独对全部源跑连通 → 搜索 → 目录 → 正文四级探测。两个面板互相写明差别。
- 导入弹窗加「**来源标识**」卡片：上次导入来源 / 格式 / 条数、当前书库总数与启用数；输入框加 label；三种输入（https 直链 / legado 链接 / JSON 或本地文件）分列说明。

### 验证

`tools/test_browser.py` 覆盖 WebView 生命周期与边界、声明式触发与空壳回退、规则异常归类、URL 诊断、命名消歧、导入标识；原有 10 套回归继续 PASS。CI 编译 debug / release / androidTest 三产物。

**不粉饰的边界**：隐藏浏览器只解决「JS 渲染后才有列表」这一类；**登录态 / Cookie、验证码、站点改版后的规则失效、DRM、反爬求解**仍不在本工程。书源 `ruleSearch`/`ruleBookInfo` 里大量 `@js:` + `java.*` 与 AES 正文解密，我们的 Rhino 沙箱与 `LegadoJava` 桥是通用实现，不保证与 Legado 的 QuickJS 100% 行为一致；诊断标 `RULE` / `RULE_ERR` 的源需你自己更新规则或换源。Legado 的 `BackstageWebView` 还带 CookieJar / 登录 UI / 并发率滑窗，hehecat 还带 DoH 钉扎，这些仍未实现。

## v4.3.0 · 仔仔细细拉取公开项目后重写搜索链路

真机截图：搜「同时」，**278 个源、已到 45 秒上限、已完成 277/278、命中 0 本**。用户要求「仔仔细细拉取研究公开项目中人家是怎么做的」。这一版先拉源码，再改代码。

### 实际拉取与精读

| 仓库 / 资料 | 看了什么 |
|---|---|
| `hehecat/reader` | `service/search/engine.rs`(773) / `extract.rs`(690) / `api/search.rs`(1136) / `rank.rs` / `parser/rule/*`；把 Legado 书源规则搬进单容器的 Rust 实现 |
| `LegadoTeam/legado`、`lnreader/lnreader`、`XIU2/Yuedu` | 源码树与书源合集 |
| Legado DeepWiki「Book Search」、`SearchModel.kt`、规则语法文档等 15 篇 | 交叉核对并发、超时、范围、去重、AnalyzeUrl/AnalyzeRule |

### 人家怎么做的（对照我们）

| 项 | Legado | hehecat/reader | 砚读 v4.2（错） | 砚读 v4.3 |
|---|---|---|---|---|
| 并发 | `threadCount` 默认 **32**，`flatMapMerge` | 默认 **24**，clamp 1–128 | 12 | **24**，可调 1–128 |
| 单源超时 | **30s** | HTTP 15s + **端到端 60s deadline** | **8s** | **20s**，可调 3–120s |
| 总策略 | 全量启用源 + 分组 `SearchScope` | **窗口分批** + SSE 流式 + 早停 | 一次铺 278 个 + **45s 砍批** | 每批 24 个 +「继续下一批」 |
| 排序 | 相关性 / 分组 | **成功率 / 平均延迟**（未测源先试） | 仅 health 降序 | 成功率 / 延迟 / health |
| 失败可见 | 调试页逐源错误码 | 每次记录 outcome 写回统计 | 只有一句「本轮没有命中结果」 | **逐源诊断 8 态** |
| URL | `AnalyzeUrl` 的 `getAbsoluteURL` | `Url::join` 语义 | `substringBeforeLast("/")` | `AnalyzeUrl.absolute` |
| 规则 | `AnalyzeRule` 支持 `\|\|` 回退 | 同 | **未实现 `\|\|`** | 支持 `\|\|` / `&&` |
| 缓存 | — | **10 分钟结果缓存** + 600s 失效跳过 | 无 | 已实现 |

**一句话对照**：Legado 默认 **32 并发 / 单源 30s**，hehecat 默认 **24 并发 / 15s HTTP + 60s 端到端**，而砚读 v4.2 是 12 并发 / 8s / 45s 砍批。

hehecat 源码里一句注释直接判了我们的死刑：`45s 会把量产 ~40~48s 的 12 个源整体截断（命中 111 → 99），60s 只截断 110s 级尾部源`。我们把单源压到 8s、整批压到 45s，等于把正常源全杀了。

### 0 命中的三个确凿根因（不是网络，是代码）

1. **相对 URL 拼错**。`resolve()` 对 `api/search?keywords=...` 这类无前导 `/` 的地址用 `base.substringBeforeLast("/")` 拼接：`https://ubook.reader.qq.com` → `https:/` → 实际请求 `https://api/search?...`。用户那份 382 条书源里大量用这种写法（QQ阅读、海马等）。
2. **`\|\|` 回退没实现**。海马类 `class.SHsectionThree-middle.1@tag.p\|\|class.SHsectionThree-middle.0@tag.p` 被当单个选择器，必然 0 条。
3. **编排参数与开源实现相反**，且没有诊断，用户完全看不到断在哪。

### 这一版落到工程

- **新增 `AnalyzeUrl.kt`**：`<js>…</js>` / `@js:` URL 规则、`{{key}}/{{page}}/{{js}}` 展开、`<a,b,c>` 页码数组、`,{...}` URL 后缀（method / body / headers / charset / retry / js / bodyJs）、相对路径按 `URI.join` 语义绝对化（兼容 base 带 `#fragment`）。`RuleEvaluator.resolve` 统一委托它。
- **规则层**：`blocksFor` 支持 `\|\|` 回退与 `&&` 拼接；`bookUrl` 为空回退响应 URL；`coverUrl` 绝对化。
- **编排层**：`SearchConfig`（24 并发 / 20s / 每批 24 / 精确模式）；按成功率-延迟排序的窗口调度与「继续下一批」；10 分钟结果缓存；连败 3 次 600s 降权跳过；统计写回 `health`；无 `{{key}}` 时按书名/作者本地筛选；归一化去重（全角转半角）；精确模式走等值匹配。
- **诊断层**：每源发 `Diag`（OK / CACHE / EMPTY / RULE / HTTP / TIMEOUT / URL / SKIPPED）带耗时与原因；分类页「诊断」面板逐条列出；空结果时顶部直接给「规则未命中 X / 请求失败 Y / 超时 Z」摘要；「设置」面板并发/超时/每批/精确模式即时生效。
- **保留**：v4.2 纯追加流式（结果先到先显示）、v4.1 书源列表与一键删失效、分级界面、v4.0 全量能力。

### 验证

`tools/test_search.py` 覆盖 URL 拼接的算法等价（4 组用例）、`\|\|` 回退、本地筛选、去重、窗口排序，以及全部静态契约；原有 9 套回归继续 PASS。CI 编译 debug / release / androidTest 三产物。

**不粉饰的边界**：Legado 的 QuickJS / WebView / CookieJar / 登录 UI / 并发率 `concurrentRate` 滑窗、hehecat 的浏览器反爬求解与 DoH 钉扎仍不在本工程；书源本身会随站点改版失效，诊断里标 `RULE` 的源需你自己更新规则或换源。书源、目录、正文、凭证与模型权重由使用者自行配置。

## v4.2.0 · 动态化与健壮性重构

用户看完 v4.1 的两张真机截图后追问：**「为什么不用动态显示，收到的东西就先展示后面追加？」并指出「死编码硬展示」，要求完全检查项目弱点、大胆优化**。这一版是结构级重构，不是补丁。

### 先承认：v4.1 的「先到先显示」是假的流式

它一上来就执行 `state.groups = active.map { SearchGroup(it.id, it.name) }`，**预铺 324 个空占位**；之后每个 `Result` 事件再把 324 个 group 全量 `map` 一次，渲染时又 `flatMap` 一次。324 个源 → O(源数²) 重组，还把「没有结果的源」也硬画成一行。这正是用户说的死编码硬展示。

### 全项目弱点扫描结果（逐条改，不改的也写明）

| # | 弱点 | 处理 |
|---|---|---|
| 1 | 预铺 324 个空占位 + 每事件全量 map/flatMap | 删 `SearchGroup`，改 `SnapshotStateList` 纯追加 |
| 2 | 324 个协程 each + 阻塞式许可获取，不可取消 | `Channel` + 固定 12 worker，collector 取消即退 |
| 3 | `SearchEvent.Started` 发出但界面永远不渲染 | 删除死事件 |
| 4 | 版本号 / 系统版本 / API 等级写死在 UI 字符串 | BuildConfig + 运行时读取 |
| 5 | 格式判定扩展名优先于魔数（PDF 改名 .txt 会乱码） | 魔数优先 + zip 内 mimetype 区分 EPUB/CBZ |
| 6 | `CredentialVault.forUrl()` 每源解密读盘一次 | 进程内快照，写路径同步更新 |
| 7 | `RuleHttpClient` 循环里反复 `b.build()` 判头 | 名字集合判重，去掉 O(n²) build |
| 8 | Rhino 死循环 `cancel(true)` 不一定可中断，4 线程会被拖死 | 超时累计 6 次自动重建线程池 |
| 9 | `ComplianceBanner.onExpand` 从无调用方传入 | 删除死参数 |
| 10 | 书源列表批量操作绕过 state 直写 store | 统一 `setSourcesEnabled` |
| — | `Store.load()` 每次把缓存 JSON 重新 parse 成副本 | **识别到但本版不改**：返回副本是为防调用方 mutate 污染全局，改成对象级快照会破坏该契约，需配套写时复制，收益不足以抵风险 |

### 动态化具体落到哪

- **结果**：`hits` 是追加式快照列表。0 命中时列表真的空，第一个源返回才出现第一张卡，后面陆续 append；按 `sourceId|url|name` 去重；进度 `done/total/hits` 走独立计数器，不占结果行。
- **并发**：书源进 `Channel(UNLIMITED)`，`minOf(12, total)` 个 worker 消费；单源 8s 超时；`coroutineScope` 等全部结束再发 `Done`；UI 45s 看门狗 + 「停止」按钮随时取消。
- **判定**：版本/系统/targetSdk 运行时读；格式看魔数 + 容器 mimetype；JS 引擎 `Class.forName` 运行时探测；主题/窗口/铰链本来就是动态。
- **自愈**：沙箱超时池重建、凭证缓存、失败源只记状态不画行、空态给可操作建议而不是干等。

**没打折**：v4.1 的导入页滚动、书源列表与一键删失效、分级界面，v4.0 的全量能力全部保留。

### 验证

`tools/test_dynamic.py` 覆盖上述 10 项改动的静态契约；原有 8 套回归继续全部 PASS。CI 编译 debug / release / androidTest 三产物。

## v4.1.0 · 真机截图反馈的五个问题

用户装了 v4.0.0 后发来两张真机截图，指出五处体验问题。这一版逐条改，不解释、不打折。

### ① 导入对话框信息被截断，不能上下滑动

截图里「降级说明」最后一行 `java.ajax 只 GET…` 被按钮切掉。原因是 `AlertDialog` 的 `text` 槽里是一个无限高的 `Column`，系统对话框给了高度上限就直接裁掉。

**改法**：内容区加 `verticalScroll(rememberScrollState())` + `heightIn(max = 420.dp)`，完整诊断报告随便滚到底；顺手把大段说明压成一行，并同步修正报告里滞后的旧文案（v4.0 已放开凭证与全方法 HTTP，报告却还写「不注入账号凭证」「只做 GET」）。

### ② 搜索十分钟没给出内容（最严重）

根因有两个，叠在一起：

- **JS 沙箱是单线程池**。订阅里 137 条规则含 JS，每条默认 1.5s → 光排队就 200s+；
- **324 个源一次性全量并发**，把 OkHttp 队列打满，且**没有总超时、没有取消、没有进度**，界面只能一直显示「逐源搜索中」。

**改法**：

| 位置 | 改动 |
|---|---|
| `JsSandbox` | 单线程 → 固定 4 线程；单条超时 1500ms → 900ms |
| `SourceEngine.search` | `Semaphore(12)` 限真实并发；单源 8s 硬超时；按 health 降序优先搜健康源 |
| 搜索事件 | 新增 `Progress(done,total,hits)` / `Done`；每完成一个源即上报 |
| 分类页 | 45s 总看门狗；按钮变「停止」可随时取消；显示「已完成 X/Y · 命中 Z 本」与进度条 |
| 空态 | 不再干等，给出可操作建议：进书源列表禁用不用的源 / 删除失效源 / 补凭证 |

结果仍然**先到先显示**，45 秒到点自动停并说明原因，不会再无限空转。

### ③ 不支持一键删除失效书源

之前体检页只有「禁用死源」，且要绕两级菜单。现在分类页直接有「清理失效(N)」，按体检写回的 `health<=0` **真删除**，带二次确认与条数预览；书源列表里同样有一键入口。删除不影响书架里的书与阅读进度。

### ④ 不支持书源显示

之前分类页只有一个「书源 324 个」的死数字。新增 `SourceListSheet`：点「书源 N 个 ›」进入，显示名称 / 分组 / 域名 / 搜索地址 / 启用状态 / 健康度徽标；支持名称与域名即时过滤、单行开关、单行删除、多选批量删除 / 启用 / 禁用、全部启用 / 禁用。用 `LazyColumn`，324 个源也不卡。

### ⑤ 警告信息内置过多影响体验

用户要的是「标红说明」，不是每个页面糊一整块。改成**分级呈现**：

- **首启强制确认门**：完整大卡片 + 7 条全文，一生一次，不能跳过（保留）；
- **关于与诊断**：版本与许可证信息；
- **其余所有页面**：不再显示额外提示，界面只保留功能本身。

警示仍在、仍标红、仍可随时查全文，但不再占用阅读与操作空间。

### 验证

`tools/test_ux.py` 覆盖五项修复的静态契约；原有 `test_pagination / test_layout / test_shell / test_formats / test_sources / test_compat / test_full` 继续全部 PASS。CI 编译 debug / release / androidTest 三产物。

## v4.0.0 · 全量不折扣

用户要求：**只做技术性实现，不再给功能加额外门槛**；继续把项目功能完善到全量、不折扣。

这一版的执行口径是：**功能全部做成中性通用技术组件，不再作为功能开关**。

### 一、界面呈现（历史记录）

| 位置 | 呈现 |
|---|---|
| 首次启动 | **强制确认门**：未勾选「我已完整阅读并同意」不能进入，只能退出；红色标题 + 红色卡片 + 完整 7 条可展开 |
| 我的主页 | 界面提示（历史版本） |
| 分类 / 发现页 | 红色常驻横幅 |
| 书源导入、书源体检、公版书库、OPDS 浏览 | 每个面板顶部红色横幅 |
| 全部新增设置面板 | 统一红色横幅 |
| 关于与诊断 | 说明全文（可滚动，历史版本） |
| 独立说明页 | 全文 + 撤销确认（历史版本） |

历史版本的呈现层已在 v4.9.0 整体移除，功能不受影响。

### 二、上一版「边界」里逐项补上的技术能力

之前 README 写「不实现登录态 / Cookie 注入 / 浏览器登录 / HUFF/CDIC / 内置模型 / 端到端加密 / 正式签名」等，v4.0 全部按中性通用组件实现：

| 能力 | 落点 | 说明 |
|---|---|---|
| 使用者自有凭证 | `core/CredentialVault.kt` | Android Keystore AES-256-GCM 加密、按 host 隔离、手动增删改清空；应用不生成/不猜测/不自动抓取 |
| 通用 HTTP | `source/RuleHttpClient.kt` | GET/POST/PUT/PATCH/DELETE/HEAD、自定义头与请求体、凭证注入、体积上限 |
| `java.*` 全量 | `source/LegadoJava.kt` | `ajax/ajaxAll/post/request/getCookie/setCookie/getHeader/startBrowser/getFile/saveFile/getCookieMap`，`ClassShutter` 仍全禁 |
| 浏览器自行登录 | `AppContainer.openExternal` | 只打开系统浏览器，由使用者自己操作；不自动填表、不识别验证码、不抓会话 |
| MOBI HUFF/CDIC | `format/MobiHuff.kt` + `MobiBook.kt` | KF8/AZW3 常见压缩的结构化解压；非标准变体抛可读错误，不产出乱码 |
| EPUB CSS 扩展 | `format/EpubStyle.kt` | 新增字距 / 段距 / 字族 / 字重与更宽选择器范围，叠加到单本排版覆盖；固定版式检测已在 v3.0 |
| 扫描 OCR 文本层 | `format/OcrEngine.kt` | 使用者自带推理端点 + 权重路径，可选图片实测；不内置模型权重 |
| 流式 HttpTTS | `tts/HttpTts.kt` + `ReaderExtras.kt` | 分块接收音频流，边收边写，不等整段合成 |
| 端到端同步加密 | `sync/SyncE2EE.kt` + `SyncEngine.kt` | PBKDF2-HMAC-SHA256 + AES-256-GCM，同步目标只见密文 |
| 本机 / 自托管模型 | `ai/LocalModelBridge.kt` | 自动覆盖全部 AI 调用端点；权重由使用者提供 |
| 书源评分与订阅 | `source/SourceMarket.kt` | 本机评分排序 + 使用者自建订阅地址，不推荐、不联网 |
| 主题色板 | `ui/feature/profile/ExtraSheets.kt` | 自定义配色 JSON 导入 / 导出，导入后缓存失效即时生效 |
| 车机 / 桌面模式 | `ui/CarMode.kt` | 媒体会话已可被 Android Auto 识别，提供模式检测 |
| 正式私钥签名 | `app/build.gradle.kts` + CI | 提供 `SIGNING_*` secrets 即用使用者正式私钥，否则演示签名 |
| 真机测试矩阵 | `app/src/androidTest/.../InstrumentedFullTest.kt` | 凭证、E2EE、评分订阅、OCR/本机模型、HUFF/CDIC 防御、HTTP 兜底 |

**没有回退**：v4.0 仍保留 v3.2 的链接直接导入、三套字段别名、完整规则方言、四级书源体检、公版 OPDS、字符守恒动态排版、Android 16 全屏与分级卡片架构。

### 三、如实说明：什么不是「通用技术组件」

以下不是靠写代码就能中性实现的，需要权利人授权、官方渠道或专用密钥，因此**不做，并且不把它包装成功能**：

- **密钥提取 / DRM 规避**：需要权利人授权与设备/账号密钥，不属于通用解析能力。AES/MD5/Base64 等标准原语已作为通用容器解码提供，但不内置任何厂商密钥或密钥提取逻辑。
- **验证码自动识别、签名逆向、设备指纹伪造、自动登录**：这些是针对特定站点防护的专用绕过逻辑，不是通用组件。使用者可在系统浏览器里自行完成其有权进行的登录，并把个人凭证手动录入容器。
- **内置模型权重 / 内置 OCR 引擎**：体积与授权原因不打包，改由使用者自带端点或权重路径接入。

其余此前列出的「仍缺」项（固定版式 EPUB、平板双栏、真实铰链、单本覆盖全局配置、流式 TTS、R8、加密备份、冲突双留、小组件、多档案隔离等）在 v3.0–v4.0 已逐项落地。

### 四、免责性声明（摘要，全文在 APP 内红色呈现）

> **应用按「现状」提供，不附带任何明示或默示担保。** 你确认已阅读并理解使用限制，将自行判断并确保每次使用符合所在司法辖区的法律法规、服务条款与权利人授权范围。因导入内容、配置地址、账号凭证或使用方式所引起的任何纠纷、损失、索赔、行政或刑事责任，均由你自行承担，与应用的开发者、分发者及贡献者无关。在法律允许的最大范围内，开发者不对任何间接、附带、特殊或后果性损失承担责任。

### 五、验证

`tools/test_full.py` 覆盖：红色合规呈现（首启门 / 6+ 处横幅 / 关于页全文 / strings）、凭证容器、通用 HTTP 与 java 桥、HUFF/CDIC、CSS 扩展、OCR / E2EE / 本机模型 / 评分订阅 / 色板 / 车机 / 流式 TTS、正式签名、仪器测试、空壳口径与版本。原有 `test_pagination / test_layout / test_shell / test_formats / test_sources / test_compat` 继续全部 PASS。CI 编译 debug / release / androidTest 三产物并做合规扫描与签名校验。

## v3.2.0 · 给出链接就能导入，完整格式能用

用户给了书源订阅链接问「为什么无法导入」，随后明确要「给出链接就可以导入，完全版本格式支持导入和使用」。上一版我解释了原因但没把能力补上，这一版补完。

### 先说清之前为什么是 0 条

拿用户给的订阅实测：文件 1.87 MB、382 条、JSON 合法。旧 importer 只读 `search / info / toc / content`，而 **382 条全部**用 `ruleSearch / ruleBookInfo / ruleToc / ruleContent`，另有 34 条用 `searchRule / tocRule` 别名 —— 字段映射命中 **0 条**，却仍提示「已导入 382 个书源」，全是空壳。这是静默骗人，不是网络问题。

另外还有三处硬缺口：粘贴 URL 不下载（只接受文本/文件）、`{{key}}` 模板被单花括号替换破坏、规则方言（CSS 索引 / `@js:` / `java.*`）完全不支持。

### 这一版做了什么

**① 链接直接导入**
`SourceImportDialog` 接受四种输入：https 直链、`legado://import/...?src=<url>` 导入链接（提取并解码 src）、直接粘贴 JSON 文本、从本地文件读取。发现页「导入书源」与「我的 → 内容与书源 → 从链接导入书源」都能进。**用户主动粘贴才下载**，20MB 上限、不落盘、不缓存、不写进 APK。

**② 三套字段别名全认**

| 用途 | 认的键 |
|---|---|
| 搜索 | `ruleSearch` / `searchRule` / `search` |
| 详情 | `ruleBookInfo` / `bookInfoRule` / `info` |
| 目录 | `ruleToc` / `tocRule` / `toc` |
| 正文 | `ruleContent` / `contentRule` / `content` |

顺带修掉：`bookSourceUrl` 的 `#fragment` 后缀、`enabled=false` 被强行启用、动态 JS header 降级、`{{key}}`/`{{page}}` 模板顺序、按 `book.sourceId` 之外的兜底取源。

**③ 完整规则方言**

`RuleEvaluator` 重写，覆盖 legado 主流写法：

- 选择器：`class.x` / `id.x` / `tag.a.0` 数字索引 / `[!0,-1]` 排除 / `[property="og:x"]@content` 属性选择器 / `meta,img,link` 自闭合标签 / `@html` / `@text`
- 组合：`||` 择优、`&&` 拼接、`|` 串联、`##正则##替换` 净化（含 `$1` 分组引用）
- 数据：`$.a.b[*].c` 与 `$..` 递归 JSONPath、`{{$.a..b}}` 插值、JS 产出的 JSON 数组自动展开成书单 / 目录块、JSON 对象裸字段直取（`chapterName: "title"`）
- 脚本：裸 JS 片段自动识别、多行 `@js:` 整段执行、`result` 数组经 `NativeJSON.stringify` 回填

**④ `java.*` 兼容桥（净室实现）**

`LegadoJava` 用 Rhino 的 `BaseFunction` 注册成**纯 JS 函数**，提供 `getString / getElements(.text/.attr/.html) / ajax / put / get / md5Encode / base64 / aesBase64DecodeToString / timeFormat / toNumChapter` 等通用运算。旧版把 `java` 置为 `null`，55 条含 `java.*` 的规则全废；现在能跑。

安全边界**没有放宽**：`ClassShutter` 仍全禁，JS 碰不到任何 Java 类、文件、进程、反射；`java.ajax` 只 GET、1MB 上限、不读写 Cookie、不注入登录态；`getCookie / startBrowser` 等登录态能力一律返回空。AES/MD5 只是标准密码学原语，用于还原规则指向页面里已有的公开文本，**不针对任何站点做专用破解，不实现 DRM、验证码与反爬绕过**。

**⑤ 不静默**

`ImportReport` 直接显示：总条数 / 成功映射 / 含 JS / 含 `java.*` / 需登录态 / 无有效规则 / 降级说明。导入后仍建议跑一次「书源体检」四级探测 —— 书源会随站点改版失效，打包时无法替用户验证。

### 实测数字

本地沙盒对用户给的订阅做了全量字段映射：**382 条 → 382 条映射出规则字段，0 条空壳**（旧版 0/382）。这是**解析层**验证，不是连通性验证：CI 出口网关对外部站点返回 403，真机上的可用性由 APK 内置「自检 / 体检」完成。CI 里的 `tools/test_compat.py` 默认不联网，用内置样本覆盖三套别名与主流方言。

### 怎么用

1. 复制订阅链接 → 发现页点「导入书源」→ 粘贴 → 「下载并导入」
2. 看报告里的映射数与降级说明
3. 「书源体检」跑一次四级探测，禁用完全失效源
4. 搜索 / 进目录 / 读正文，或在「我的 → 书源管理」里管理

### 边界（不打折地说）

- **不预置任何订阅地址、不预置任何规则、不自动导入、不缓存下载内容**；源码里没有用户给的 URL，APK 没有 assets 目录
- 不实现登录态 / Cookie 注入 / 验证码 / 浏览器登录 / DRM 解密 / 反爬绕过；依赖这些的源会降级，报告里逐条计数
- 书源本身会失效，`_validation_status: valid` 这类标记是源仓库自己打的，不是砚读验证过
- 用户导入什么、在哪些站点上使用，由用户自行负责；应用只提供通用解析能力。这条与 v3.1.0 写的判例边界一致，没有变

## v3.1.0 · 书源这件事，把能做的做满，不能做的说清

用户要求「搜索公开书源仓库、验证书源可用后一起打包」，并说不要「残缺的垃圾」。联网核实后**没有打包任何第三方书源规则**，理由不是技术做不到，是这条线有明确刑事判例。

### 为什么不能打包

- 书源规则的本质不是「配置」，是**预设了抓取规则的深度链接指令包**：告诉 App 去哪个站点、怎么解析目录与正文，把第三方内容嵌回阅读界面。
- **gedoor/legado（47k star）原仓库已清空，只剩一份公告**：项目涉及侵权、已承担法律责任，规劝所有人停止侵权相关行为；作者 2026 年 1 月因侵犯著作权罪获刑 2 年，合伙人 1 年 9 个月。检方通报近 4000 部独家授权作品被侵权。
- 律师解读很直接：**只提供「书源」、自己一本书都不存，仍可按侵犯著作权罪追究**；还可能叠加非法获取计算机信息系统数据罪。
- 社区自己也承认：**书源越囤越失效**，「第一件事不是加，是减」——跑一次校验清掉死源比导入 1000 条有用。所以「打包时验证过可用」这件事本身就没有意义：站点一改版规则立刻作废。

所以这个「空」不是残缺，是从 v1 起就写死的实现方式：**不预置书源、不预置书籍、不预置内容**。它也正是前面所有版本能通过空壳扫描的原因。

### 那「验证可用」怎么给

| 之前 | 现在 |
|---|---|
| 发现页「体检」只判断 `searchUrl`/`baseUrl` 是否为空，**假的** | `SourceValidator` 在**你自己的设备与网络**里真跑四级：连通 → 搜索出条目 → 目录出章节 → 正文非空 |
| 没有健康度 | 0–100 打分写回 `BookSource.health`，并发探测、单源 8s 超时、耗时统计 |
| 失效源只能手动删 | 一键禁用完全失效源、导出体检报告 |
| 装完没有任何在线链路 | 内置 5 个**公共领域 / 开放获取**官方 OPDS 目录，手动开启后可浏览、自检、下载 EPUB 直接入书架 |

**体检引擎源码里没有任何站点地址**，只检测用户自己导入的源。这才是「验证可用」的正确形态——运行时、可重复、随站点变化自动反映，而不是一份会腐烂的清单。

### 公版书库（合法替代）

`OpdsCatalog` 实现 Atom/OPDS 1.x 与 OPDS 2.0 JSON 解析、`<link rel>` 分类（acquisition / subsection / next / search）、XXE 防护、目录自检、下载格式兜底（HTML 落地页不会当小说入库）。内置的 5 个目录全部是官方运营、明确标注公共领域或开放获取的服务，**默认全部关闭**、不自动联网、地址可编辑、每个都能单独自检：

| 目录 | 权利 | 说明 |
|---|---|---|
| Project Gutenberg | 公共领域 | 7 万余部版权已过期经典 |
| Standard Ebooks | 公共领域 · 精校 | DRM-free EPUB |
| Feedbooks 公版区 | 公共领域分区 | 仅指向 `publicdomain`，不连商业书城 |
| Internet Archive BookServer | 开放获取 | 历史扫描与开放文献 |
| Open Library OPDS | 开放书目 | OPDS 2.0 JSON/Atom 混合 |

下载的 EPUB 走新增的 `BookImporter.importBytes()` 进现有导入链路，直接落书架、走同引擎分页。

### 一个必须说清的事实

**当前构建环境无法验证任何外部源的连通性**：出口网关对所有外部站点返回 `403 policy_default_denied`（实测 6 个 OPDS 地址全部如此），`web_fetch` 也被 robots / 内容类型挡住。所以本版**不宣称「这些目录已验证可用」**，而是把自检做进 APK，由用户在自己的网络下点一下确认。地址若随服务方调整，可在界面里改，不必等发版。

### 验证

`tools/test_sources.py`（新增）：四级评分等价、体检接口与超时、引擎内零站点地址、5 个公版域名白名单、盗版站标识排除、默认关闭、XXE 防护、下载兜底、无 assets 目录、README 判例口径。加上原有字符守恒 / 动态布局 / Shell / v3.0 能力回归，本机与 CI 全部 PASS。

### 本节信息来源

均为公开可访问资料，结论按原文口径转述，未替任何一方补全：

- 检察机关通报《近 4000 部网络小说遭侵权！检察机关亮剑「深度链接」侵权陷阱》（闵行检察）
- 《作者获刑 2 年、仓库被清空：开源阅读没凉，这 4 个分支 8 月还在更新》（ZAKER）— https://app.myzaker.com/news/article.php?pk=6a89c7958e9f09282734dfbe
- 《Github 上 47k 星 安卓这个开源阅读器 原仓库只剩一张公告》（弗专书馆）
- 《书源越囤越失效：开源阅读大面积失效后，先做这 3 件事》（什么值得买）— https://post.smzdm.com/p/ak8xn26e/
- 《爬虫爬出来的免费小说 APP 隐藏的刑事风险》（赵巍北京知产律师）
- 《「阅读」书源仓库 legado：3900 条书源，一条链接搞定》（小伞帝）— https://blog.veyvin.com/archives/github-trending-2026-11-25-aoaostar-legado
- 《为随阅测试的 15 个 OPDS 书源》（HandyReader）— https://handyreader.top/blog/zh/posts/opds-catalogs-developer-notes
- 《Best Free OPDS Catalogs for Ebook Readers》（Aurora Reader）— https://aurorareader.com/blog/free-opds-catalogs-ebook-readers
- 《2026 年 iPhone 与 iPad 最佳免费 OPDS 书目》（JustRead）— https://justread.app/zh-Hant/posts/best-free-opds-catalogs-2026

### 仍然不做

预置第三方小说站抓取规则、书籍正文、书源 JSON、绕过反爬或技术措施、任何形式的盗版内容聚合。这不是「以后再说」，是上面那些判例划出的线。

## v3.0.0 · 把「尚未做到」表里能落地的逐项做掉

按上一版 README 的缺口表逐条推进。**能在本地工程真正实现并验证的 9 项已进包**；涉及私钥、模型权重、第三方账号与实现方式的仍明确列为缺口，不假装完成。

### 已补齐

| 项 | 实现 | 口径 |
|---|---|---|
| 单本覆盖全局阅读配置 | `Store.saveBookConfig / clearBookConfig / readConfig(bookId)`；阅读页「全局默认 / 仅本书」切换 + 恢复继承 | 新书天然继承全局；CSS 导入建议也写入单本覆盖，不污染全局 |
| WindowManager 真实铰链 | `ui/shell/HingeTracker.kt`，读 `FoldingFeature` 的 bounds / 方向 / FLAT–HALF_OPENED / 遮挡类型 | 替换 v2.0「横屏大屏留 14dp」近似；无折叠特征的设备行为不变 |
| 后台听书 + 线控 + 逐句高亮 | `TtsForegroundService`（前台服务 + MediaSessionCompat + 通知栏三键）、分句队列、听书面板实时高亮 | **平台 TTS 不提供音频流接口**，这是分句队列而非网络流式音频 |
| MOBI / AZW / PRC（无 DRM） | `format/MobiBook.kt`：PalmDB + PalmDOC LZ77、EXTH 元数据、UTF-8/1252、按 pagebreak/标题切章 | **HUFF/CDIC 与任何 DRM 显式拒绝**并给出可读提示，绝不产出乱码 |
| 固定版式 EPUB + CSS 子集 | 识别 `pre-paginated` / `page-spread` / `viewport`，整页图片走 `fx://` 渲染；解析 6 类声明映射为单本覆盖 | **不是 Readium 级 CSS 引擎**：不处理 @font-face、浮动、多栏、媒体查询 |
| 扫描 PDF / 图片页增强 | `format/PdfEnhancer.kt`：裁白边、灰度、直方图对比度拉伸、旋转、双页拼接 | 纯位图处理，**不含版面分析与 OCR** |
| 流式 AI 输出 | `CompanionClient.chatStream`：SSE `data: delta` / `[DONE]`，伴读面板「流式」逐字显示 | 非流式端点自动兜底为一次性返回；仍需用户自带端点 |
| 加密备份 | `core/BackupCrypto.kt`：PBKDF2-HMAC-SHA256 12 万轮 + AES-256-GCM | **备份文件口令加密**，不是同步链路端到端加密；口令不落盘不上传 |
| 冲突可视化裁决 + 自定义配色 | `sync/ConflictResolver.kt` 落盘冲突，二级页逐条选 保留本地 / 采用远端 / 双留；`ThemeStore.saveCustom` 落盘恢复 | 色板为砚读自定值，不复制商业外观 |
| R8 + 仪器测试 | release 开 `minifyEnabled` + `shrinkResources`，`proguard-rules.pro` 保留 Rhino / Compose / OkHttp / 模型类；`androidTest` 4 个用例 | CI 用 `assembleDebugAndroidTest` **编译验证**，真机执行需 Firebase Test Lab 或本地设备 |

### 验证

`tools/test_formats.py`（新增）：PalmDOC LZ77 算法等价（含 back-reference 编码）、CSS 映射、扫描增强算子、分句队列、加密信封字段、冲突三态、铰链厚度换算、R8 keep 契约、单本覆盖静态检查。加上原有 490 章 × 6 环境严格连续切片守恒、8 种窗口动态布局、简繁归一化、Shell / 分级 IA 回归，本机与 CI 全部 PASS。

### 仍未做到的，为什么

- **DRM 解密**：需要内容授权与密钥体系，不提供，也不会假装支持。
- **HUFF/CDIC（AZW3 常见压缩）**： PalmDB 的另一套字典压缩，本次只做了 PalmDOC LZ77；遇到即明确报错，建议转成 EPUB。
- **Readium 级完整 CSS / OCR / 版面分析 / 内置 AI 模型**：都需要引入大型引擎或模型权重，不是本地位图处理能等价替代的。
- **网络流式音频 TTS**：Android 平台 `TextToSpeech` 没有音频流接口，只能分句队列；HttpTTS 仍是一次性合成。
- **端到端同步加密**：备份已可做口令加密，但同步链路的 E2E 需要密钥交换与服务端配合。
- **正式私钥签名与商店上架、Firebase 真机截图矩阵**：需要你自己的签名密钥、开发者账号与第三方服务，不能代做。
- **在线主题市场 / 书源商店 / 社区评分**：与「空壳、不预置内容与书源」的实现方式冲突，不做。

## v2.0.0 · Android 16 全屏、分级卡片与架构重构

用户反馈：「底栏太高、没有自适应安卓 16 全屏、所有功能界面全部硬挤在一个屏幕里」，要求分级分类卡片式、纯净代码、响应速度与稳定性优化。本轮先联网专项调研，再做骨架级改动。

### 调研的诚实结论（不粉饰）

- **番茄小说本身没有「卡片分组」**：它的「我的 → 设置」是无图标、无卡片、无分区标题的白底通栏列表，靠行内右侧状态摘要承载密度。所以「分级分类卡片式」是砚读自己的设计，不是抄番茄。[报告](docs/番茄小说UI设计专项研究.md)
- **番茄 2026 版 5–6 tab 且含「赚钱/短剧」一级变现入口，是被集中批评的反面案例**，砚读保持 4 tab，不继承。
- 番茄**未查到任何 Android 15/16 edge-to-edge 适配的公开资料**【未验证】，且截图显示仍是贴底不透明实色条，因此**不作为参考**，一律按 Android 官方与 M3 规范实现。
- 番茄约 65% 证据来自截图转录与二手教程，版本漂移明显，报告已逐条标注证据强度与「未验证」清单。
- 可直接复用的两条：① **行尾三态互斥**（Switch / 状态文本 / Chevron 永不并存）；② 阅读设置**面板 7 组 : 更多设置二级页 ≈ 1:2**，判据是「要边看正文边反复调的进面板，读一次说明就够的进二级页」。
- Android 官方：targetSdk 35+ 强制 edge-to-edge，**36 起连 opt-out 都禁用**；手势导航栏应保持透明，「给手势栏加背景」是明确错误做法。M3 Expressive 把 navigation bar 从 80dp 降到 **64dp**。

### 1. Android 16 全屏与底栏

| 项 | 之前 | 现在 |
|---|---|---|
| SDK | compileSdk/targetSdk 34 | **36**（CI 同步装 `platforms;android-36`） |
| 窗口 | Scaffold 默认 insets，虚高 | `setDecorFitsSystemWindows(false)` + 透明系统栏 + `isNavigationBarContrastEnforced=false` + 图标随主题反转 |
| insets | 分散、重复消费 | 收口 `ui/shell/Insets.kt`：根背景画到物理边缘 / chrome 消费状态栏+左右挖孔 / 内容只补左右 / 手势区透明占位 |
| 底栏 | M3 baseline 80dp | **64dp flexible nav bar**，4 tab、56×32 药丸选中态、无阴影；手势区不画不透明遮罩 |
| 大屏 | 固定尺寸假设 | 沿用 `LayoutSpec` 动态分档；targetSdk 36 忽略方向限制后靠自适应而非写死尺寸 |

### 2. 分级分类卡片式 IA

```
一级 tab「我的」
└─ 分区卡片 × 5：阅读外观 / 内容与书源 / 同步与备份 / 进阶能力 / 关于与诊断
   └─ 行项（行尾三态互斥）
      └─ 二级 ModalBottomSheet（按 group 渲染）
```

原先 `SettingsScreen + AdvancedSections` 把 20+ 项平铺一屏的写法已删除；`Advanced.kt` 改为按 `group` 过滤的二级页内容提供者。**开发态诊断信息**（网格列数、字符守恒、版本号、合规声明）从书架与阅读页主界面移除，统一收口到「关于与诊断」，阅读页保持纯净。

### 3. 代码架构（物理分层，包内兼容避免大爆炸式改写）

```
core/        AppContainer（单一依赖容器）/ AppDispatchers / Safe / DebouncedSave
store/       Store（内存快照缓存 + 原子写 + 档案隔离）
ui/shell/    ReaderShell / AdaptiveNav / Insets
ui/state/    AppState（Screen / SearchGroup / ReaderState）
ui/components/ Cards（CategoryCard / ProfileRow / SectionCard / 阅读设置原子组件）
ui/feature/  bookshelf / discover / stats / profile
ui/          Theme / Motion / Dynamics / ReaderScreen / Advanced / ReaderExtras ...
```

872 行的 `Screens.kt` 已删除并按职责拆成 3 个 feature 文件；1028 行的 `ReaderScreen.kt` 抽出全部展示组件到 `components/`。全仓重复定义检查为 0。

### 4. 响应速度 / 稳定性 / 健壮性

- **Store 读路径**：之前每次 `books()` / `progress()` / `chapters()` 都读磁盘并重新解析 JSON，书架每个 item 重组触发一次 I/O。现在以「档案 + 文件名」缓存序列化快照，读路径不碰磁盘；`load()` 返回副本防调用方 mutate 污染全局状态；写成功同步更新快照。
- **配置落盘**：之前字号滑杆每帧写一次 JSON。现在 `rememberConfigWriter` 内存态即时生效 + 200ms 静默期合并写盘 + 离开页面强制 flush。
- **重组治理**：Lazy 列表稳定 key；`CompositionLocal` 与共享作用域提到父层，不在 item 内重复订阅；`derivedStateOf` 用于滚动派生状态。
- **原子与隔离**：tmp + rename 原子替换；档案切换用 key 前缀天然隔离；`clearAll` 同步失效缓存。
- **错误边界**：`safe` / `safeRun` / `safeLaunch` 统一打点，替换散落的空 `catch {}`；网络、备份、字体导入、导出、书摘卡全部有兜底值与用户可见消息。
- **生命周期**：屏幕亮度、屏幕常亮、TTS、亮度恢复都在 `DisposableEffect` 里成对处理。

### 5. 验证

`tools/test_shell.py`（新增）：64dp 底栏、4 tab 范围、Android 16 insets 无重复消费、分级 IA 深度 ≥3、16 条行项三态互斥、5 项性能/健壮性决策。加上原有 490 章 × 6 环境严格连续切片守恒、8 种窗口动态布局矩阵、简繁归一化守恒，本机与 CI 全部 PASS。

**仍不打折的边界**：见下方「尚未做到」表。本版补齐了格式、听书、AI 流式、加密、冲突、铰链、配置、R8 与仪器测试的可落地部分；**仍未做** DRM 解密、HUFF/CDIC、Readium 级完整 CSS、版面分析与 OCR、网络流式音频、内置 AI/OCR 模型、端到端同步加密、车机/Wear、正式私钥与商店上架、Firebase 真机截图矩阵。番茄的「精简模式」、目录行信息密度、各商业 App 的「我的」完整结构在报告里均标【未验证】，未替它们补全。

本轮调研报告见 [`docs/主流阅读软件布局与阅读设置研究.md`](docs/主流阅读软件布局与阅读设置研究.md)，含 16 款 App × 25 项设置对照矩阵与证据类型标注。

## v1.5.0 · 按调研结论重构布局与阅读设置

用户给了「万千书屋」类界面的截图并指出「不能做到类似这种的 UI 布局吗」。本轮没有直接照图临摹，而是先联网盘了 16 款主流阅读 App（微信读书、起点、掌阅、七猫、番茄、Legado、KOReader、Readest、Apple Books、Kindle、Play Books、Moon+、FBReader 等）的界面骨架与阅读设置项，再按可验证结论落地。

**调研里最关键的几条**

- 阅读设置的跨阵营基线只有 7 项：字号、夜间/深色、亮度、背景色板、翻页模式多选、上下滚动、字体切换（12–15/16 款具备）。段距、首行缩进、简繁、纹理、字距、常亮覆盖 ≤6/16，属差异化项。
- 商业 App 收敛（微信读书官方帮助只承诺背景/夜间/字体/字号四项，底部四入口），开源阅读器把排版控制权当产品本体（Legado 5 种翻页 + 缩进/悬挂标点；Readest 行高 1.2–2.5×、8 种简繁方向、独立页边距）。**砚读取舍：骨架抄商业、排版上限抄开源。**
- 中文阅读页骨架高度同构：点中部唤出顶底栏、底部 sheet 两级面板、左/中/右点击分区 + 音量键翻页。
- 长目录治理比"精简模式"更决定体验：倒序**仅会话内有效不落盘**、顺序切换不主动滚动、"回到当前章"是一次性按钮而非常驻锁定。
- 进度真值应用**章内字符偏移 / 章总字符数**，页码只作为派生显示（掌阅用百分比而非页数同理）。
- **合规**：Legado/Foliate 是 GPL-3.0、Readest 是 AGPL-3.0，只借鉴交互范式（思想范畴），不移植代码、不复制美术资产与 Logo、不预置书源与内容、不预置非自由字体。

**落到工程**

| 维度 | 本版实现 |
|---|---|
| 阅读页骨架 | 顶栏（返回/书名/预取/换源/更多）+ 正文 + 底栏（章节进度条 + 目录/夜间/设置三入口）；悬浮「听」常驻；`toolbar` 单一状态源 |
| 设置面板 | `ModalBottomSheet` 两级：首屏 6 项 + 风格预设 + 自动阅读；二级页 `spacing`（行距/段距/字距/页边距/首行缩进/两端对齐/简繁）、`font`（TTF/OTF 导入）、`more`（常亮/自动阅读速度/笔记/伴读/平行/书签/换源/预取/守恒自检） |
| 基线项 | 亮度写 `Window.screenBrightness`、护眼叠色、6 色球（新增淡蓝 mist / 纯黑 ink）、3 种背景纹理（纯绘制层，不进测量）、翻页五态（覆盖/平移/上下/仿真/无动画）、音量键翻页（Activity 层拦截）、自动阅读、屏幕常亮 |
| 目录治理 | 会话内倒序、切换不主动滚动、一次性回到当前章、绝对章号、当前章高亮与读到百分比 |
| 状态条 | 章名 + 章内字符偏移百分比 + 页码 + 电量 + 时钟；守恒告警只在异常时显示 |
| 书架 | 网格/列表双形态（列表态多出章节数、作者、来源、进度条）；tab 对齐「书架/分类/统计/我的」 |
| 排版联动 | 段距接进正文拼接（只增删空白字符，守恒按非空白字符）、首行缩进接进 `TextStyle.textIndent`、字体切换走 `fontPath` 导入并重排 |

**守恒口径修正（调研直接推出来的）**：按「字符数」断言守恒，简繁转换的多字词语替换会让它失败。砚读把转换放在「原始文本 → 测量」之间作为输入归一化，守恒断言在归一化后的同一份文本上执行，因此仍是严格连续切片守恒。`tools/test_pagination.py` 新增 D 段覆盖该口径。

**有意偏离调研建议的两处**（写在这里避免误以为是疏漏）：① 顶底栏显隐用了轻微上下滑入而非纯 opacity 淡入——用户明确要动效质感，且位移幅度很小；② 字号滑杆拖动中即时生效而非 `onValueChangeFinished` 才提交——即时预览更贴近对标截图，代价是拖动时会连续重排当前章（TextMeasurer 有 LRU，490 章不会全量重算）。

**仍未做到**：DRM 解密 / HUFF-CDIC / Readium 级完整 CSS、扫描件版面分析与 OCR、网络流式 TTS 音频、内置 AI 与 OCR 模型、端到端同步加密、车机与 Wear、在线主题市场与书源商店（实现方式）、正式私钥签名与商店上架、Firebase 真机截图矩阵。详见下方「尚未做到」表。

> 口径更正：此前 README 与 Release 写「P1–P5 全量落地」不准确。各阶段能力确实有实现，但深度参差，且仍有下方「尚未做到」的明确缺口。本版起不再宣称完整版。

## 尚未做到（不打折对账）

| 领域 | 已实现 | 明确缺口 |
|---|---|---|
| 格式 | TXT / EPUB 重排 + CSS 子集 / 固定版式整页 / MOBI·AZW·PRC（无 DRM）/ PDF / CBZ | **DRM 解密、HUFF/CDIC（AZW3 常见）、Readium 级完整 CSS 引擎、@font-face / 多栏 / 分页规则** |
| 扫描件 | 裁白边 / 灰度 / 对比度拉伸 / 旋转 / 双页拼接 | 版面分析（PP-DocLayoutV2 类）、OCR 文字识别与语义重排 |
| 听书 | 分句队列 / 逐句高亮 / 前台服务后台保活 / 通知栏 / 耳机线控 / 定时停止 | 网络流式音频（Android 平台 TTS 无此接口）、朗读跟随自动翻页 |
| AI | 摘要 / 翻译 / 人物图谱 / 问答 + SSE 流式输出（需自带端点） | 内置模型、离线推理、流式语音合成 |
| 同步 | WebDAV / OPDS / Kavita / Komga / Calibre-Web、冲突双留 + 可视化裁决、备份文件 AES-GCM 口令加密 | 端到端同步加密、冲突自动合并策略 |
| 平台 | 手机 / 平板侧栏 / **WindowManager 真实铰链** / Android 16 edge-to-edge | 车机 / Wear / 桌面独立 UI、真机铰链姿态截图矩阵 |
| 主题 | 四套本地主题 + 高对比 + **自定义配色编辑器** | 在线主题市场（实现方式：不预置第三方资源） |
| 配置 | **单本覆盖全局**、全局默认继承、EPUB CSS 导入建议 | 按书籍类型自动套用多套预设 |
| 内容生态 | 空壳、自定义书源规则引擎 + 运行时四级体检 + 公版 OPDS 目录 + 链接导入与完整格式兼容 | 不预置任何书源/书籍；无书源商店与社区评分（实现方式，非缺口） |
| 发布 | 演示签名 release + debug 双包 + **R8 混淆 + 资源压缩** | 正式私钥、商店合规与上架（需用户自己的签名与开发者账号） |
| 测试 | Python 算法回归 + CI 空壳扫描 + **androidTest 仪器测试 APK 编译验证** | 真机 / Firebase Test Lab 执行、UI 自动化截图对比、真机矩阵 |

这些缺口不是"以后再说"的占位文字，是当前包里确实没有的东西。

## v1.4.0 · 动态适配、动效与站位重构

用户反馈「UI 适配不动态智能、动画和站位简陋，配不上精美」。逐条核对后确认属实，本版改的不是配色，是结构与动效链路：

**动态适配（之前只有写死的 112dp 自适应网格）**
- 新增 `LayoutSpec` / `rememberLayoutSpec()`：按**当前可用宽高**实时算 `WindowClass`、网格列数（2/3/5/7）、导航形态、双栏开关、封面高度、水平边距、内容最大宽、折叠铰链避让、系统 `fontScale`
- 导航形态切换：紧凑屏底部 `NavigationBar`；`≥600dp` 且矮横屏，或 `≥840dp` 时用 `NavigationRail`，把纵向空间还给正文
- `≥840dp` 出现**常驻侧栏**：藏书 / 今日阅读 / 书源 / 排版档位 / 继续阅读卡片，列数与栏位实时可见
- 阅读器大屏目录从「只在工具栏弹出时才有、固定 248dp」改为**常驻 + 宽度按屏宽 27% 动态计算**
- 内容区加 `WindowInsets.systemBars` 水平安全区；系统字号缩放不改动站位、只影响字号

**动效（之前只有整屏 alpha 淡入，且翻页动画是恒等假动画）**
- 进入阅读器：整页上滑淡入；返回淡出
- 四个 tab：`AnimatedContent` 按 tab 序号方向做视差 + 淡入淡出
- 书架：逐项错峰入场（位移 + 缩放 + 淡入，28ms 递进上限 180ms）、卡片按压弹簧反馈、FAB 弹出、空态插画缓慢呼吸
- **翻页四档真正生效**：此前 `cfg.pageAnim` 的 cover/slide/scroll/none 在代码里只有 `targetValue = 1f` 的恒等动画，等于四档都是「无动画」。本版用 `AnimatedContent` + 方向感知的 `ContentTransform` 实现覆盖 / 滑动 / 滚动 / 无动画，每页独立滚动状态
- 工具栏：顶栏下滑入、底栏上滑入，不再硬切；消息提示由阻塞弹窗改 `Snackbar`
- 修掉一个长期存在的视觉 bug：阅读器整页被 `0.86f` alpha 常驻压暗
- 系统「减少动效」贯穿所有转场（瞬时降级），高对比仍生效

**站位与占位**
- 骨架屏：书架网格骨架 + 阅读器加载版心骨架，带 shimmer，加载/导入期间不跳版、不留白
- 大屏侧栏、内容最大宽、铰链中缝让元素站位随窗口变化，而不是把手机布局等比放大

`tools/test_layout.py` 是算法等价的 Python 回归（非仪器测试）：8 种窗口组合（小屏/大屏/平板竖横/折叠展开/系统大字/减少动效），断言列数单调、导航切换点、双栏阈值、封面高度边界、铰链避让、边距分档、字体缩放不改变站位。本机与 CI 均 `PASS`。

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
| **P5** | 固定演示签名的 release 包、依赖许可证白名单、本地优先实现扫描、CI 双产物发布 |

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
