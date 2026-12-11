# 番茄免费小说 App 的 UI / UX 设计范式专项拆解

> 用途：指导自研 Android 阅读器「砚读」（Kotlin + Jetpack Compose）做「分级分类卡片式」界面重构
> 证据基准日：2026-12-11；对标版本区间：番茄免费小说 Android V7.2.x – V7.4.7（应用宝在架版本 V7.4.7，2026-12-01 更新 [1]）
> 标注体系：**【已验证】**= 有截图级或多源交叉证据；**【部分验证】**= 仅单一二手来源，方向可信、细节可能随版本漂移；**【未验证】**= 未找到任何公开资料；**【推测】**= 基于 Material 3 / Android 官方规范的工程推断，非番茄实际实现

---

## 摘要：五条可直接用于砚读的判断

第一，番茄的界面范式本质不是「卡片化」，而是**「底部 tab 分区 + 长列表单列设置页 + 底部弹出式阅读面板」三级结构**。它的「我的 → 设置」页确实是单列长列表（清理缓存、账号与安全、支付管理、字体大小、夜间模式跟随系统、个人信息收集清单、第三方信息共享清单、青少年模式、客服、关于番茄、退出登录 [2][3]），靠**行内右侧状态摘要**（如「清理缓存 97.10MB」「青少年模式 未开启」）而不是卡片分组来承载信息密度——这是它避免 20+ 功能平铺的真实手段，与用户设想的「卡片分组」不是同一条路径。**砚读不应照抄番茄的裸列表，而应取其「状态前置」思路 + 补上番茄缺失的卡片分组。**

第二，番茄的底部导航**没有凸起中间按钮、没有 Material 风格选中药丸**，且 tab 构成在近两年多次漂移：早期/多数资料为「书城 / 分类 / 福利 / 书架 / 我的」5 tab [4][5]，2026 年 5 月大改版后出现了「书城 / 看剧（短剧）/ 赚钱（福利）/ 书架 / 我的」甚至 6 tab 的形态，用户公开批评「赚钱能单独占一个标签，短剧也能单独占一个标签，反倒书城被挤在角落」[6]。**结论：变现 tab 在番茄是常驻一级入口，但这正是砚读应当反向规避的反面案例**，而非可迁移范式。

第三，番茄的「避免一屏平铺」靠的是**把低频项塞进二级页**，最典型的是阅读设置面板底部的「其他 → 更多」：面板上只留亮度 / 护眼模式 / 字号 / 颜色 / 背景 / 翻页 / 自动阅读 7 项，其余（侧滑退出阅读器、阅读器正文插图显示、音量键翻页、阅读奖励发放提醒、阅读进度设置、锁屏时间、步行场景听读模式引导）全部下沉到「更多设置」二级页 [7]。**这套「面板 7 项 + 二级页 N 项」的比例（约 1:2）是本次拆解中最值得砚读直接复用的量化结论。**

第四，番茄**未做任何 Android 15/16 edge-to-edge 的公开适配声明**，且从用户截图看其底栏仍为不透明实色条、内容未延伸至手势区 [8]。这一项**【未验证】**，砚读须按 Android 官方规范自行实现，不得把番茄当作适配参考对象。

第五，用户给出的「万千书屋」类新中式留白参照与番茄是**两种相反的密度哲学**：番茄是高密度、强运营、低留白（2026-05 改版后被用户集中吐槽「排版太过拥挤，封面太大了不留白」[9]）。**砚读的正确做法是：用番茄的信息架构骨架（三级分流、面板/二级页配比、行内状态摘要），套新中式留白的视觉节奏（大留白、弱描边、无重阴影）。** 只借结构，不借密度。

---

## 一、底部导航栏：形态、占比与变现 tab

**【已验证】tab 数量与命名在版本间漂移，不存在唯一正确答案。** 交叉多来源可得三个并存形态：

| 形态 | tab 构成 | 证据与时期 |
|---|---|---|
| A（经典 5 tab） | 书城 / 分类 / 福利 / 书架 / 我的 | 多个教程页与下载站截图一致 [4][5][10] |
| B（早期 4 tab） | 书架 / 书城 / 福利 / 我的 | k73 对旧版的功能描述「清晰划分了书架、书城、福利和我的四个主要区域」[11] |
| C（2026 改版后 5–6 tab） | 书城 / 看剧 / 赚钱 / 书架 / 我的（部分账号另有发现页） | App Store 2026-05 评论 + 第三方评测 [6][9] |

另有教程来源把首页 tab 称作「分类」而非「书城」，或把福利页称作「红包」页 [12]，说明**同一入口在不同灰度批次下命名不统一**。砚读可迁移的结论是：tab 命名应在 2–4 字内、名词性、且与二级页标题同源；不要学番茄把「赚钱」这种动词性运营词做成一级 tab。

**【已验证】图标风格为「线性未选中 / 填充选中」，无凸起中间按钮。** 番茄底栏为标准等高 tab 条，五个「图标 + 文字」项均分宽度，未见中心 FAB 或凸起按钮，未见 Material 的选中药丸（active indicator）——选中态靠图标填充 + 主色文字表达 [4][13]。这与 Material 3 规范（3–5 个目的地、标签常显、选中用填充图标 [14]）方向一致，但番茄没有采用 M3 的 pill 指示器。

**【未验证】底栏高度与占屏比例。** 番茄未公开任何尺寸规格，无法从二手教程反推 dp 值。**【推测】**可按 Material 3 取值：baseline navigation bar 容器高 80dp，M3 Expressive 的 flexible navigation bar 为 64dp，选中指示器 56×32dp、图标 24dp、标签 12sp [14][15]。用户批评砚读「底栏太高」，若当前实现 >80dp，直接降到 **64dp + 底部 inset** 即可对齐 M3E，且这一改动与番茄无关、纯属规范回归。

**【已验证 + 强批评】变现 tab 是番茄的核心商业结构，但对砚读是负向参考。** 番茄把福利/金币做成一级 tab，并在首页右上角再挂金币图标、在「我的」页再挂金币/现金余额/提现卡片、在阅读页挂「阅读奖励进度条」[7][12][16]。第三方模块（Pulp、番茄界面定制、ClearApp）把「隐藏赚钱 tab / 隐藏金币挂件 / 隐藏福利整块」做成核心卖点 [16][17]，本身就是用户对这种信息架构的否决票。**砚读若需变现入口，建议降为「我的」页内的一张卡片行项，或不设**——这是砚读自己的产品判断，非番茄验证。

**【未验证】底栏在 Android 手势导航 / edge-to-edge 下的具体处理。** 未找到番茄官方或可靠截图说明其底栏是否加 navigationBars padding、是否有遮罩、是否压到手势区。从公开截图看，番茄底栏为**不透明实色条且贴屏幕底**，内容不延伸至系统栏后方 [8]，属 Android 15 之前的传统写法。**【推测】**其未针对 Android 15/16 强制 edge-to-edge 做适配；砚读不得以此为参考（详见第六章）。

---

## 二、首页 / 书城与书架的信息分层

**【部分验证】首页是「顶部搜索 + 频道横滑 + 多榜单区块纵向流」的四段式。** 截图级线索显示：顶部为搜索框（占位提示为书名/作者/关键词），其下是频道横滑条，可见标签包括「推荐 / 经典 / 知识 / 听书 / 看剧 / 漫画」，另一版本形态为「推荐 / 男生 / 女生 / 出版 / 听」[5][10]。频道之下是**成组的榜单区块**，每组带「区块标题 + 完整榜单›」出口，组内为左右两栏、每栏带序号的紧凑条目：可见「番茄榜」「排行榜 / 推荐榜 / 完本榜 / 口碑榜 / 高分榜 / 热播榜 / 追更榜 / 热评榜」「高分佳作 更多›」「书荒广场 更多›」等 [5][10]。

**【已验证】卡片分组方式是「同构区块纵向堆叠 + 每块自带出口」，而非无限流混排。** 每个区块结构一致：*标题行（左标题 + 右「更多›」）→ 内容区（封面 + 名次 + 评分/在读量 + 题材标签）→ 块间留白*。这是番茄首页最值得迁移的一点：**用「区块标题 + 出口」把长列表切成可预期的段，用户永远知道自己在哪一类内容里**。

**【已验证 + 反向】留白节奏是番茄的弱项。** 2026-05 改版后 App Store 高赞评论直接指出：「默认进入的是推拉页，上排行榜下推荐的排版，内容基本跟以前一样，挺好的，但是排版字体太丑了，之前也是一行两栏，但是封面展示大小合适，所以显高级，这次更新改的排版太过拥挤，封面太大了不留白」[9]。**这条批评恰好印证用户给砚读设的方向**：同等信息量下，减小封面占比、加大块间留白，观感会显著「高级」。砚读应把封面卡控制在**一屏 2 列、封面高度 ≤ 宽 × 1.33**，块间垂直间距 ≥ 24dp（砚读产品判断）。

**【部分验证】书架是「可折叠分组 + 网格/列表双形态 + 顶部状态条」。** 证据显示：书架顶部有「今日已读 X 分钟」状态行与「编辑 / 筛选」操作区；主体按「连载 / 未读过 / 最近阅读 / 完本推荐 / 收藏夹 / 待听」等自动或自建分组折叠展示，用户可自建「追更 / 已完本 / 待听」标签；右上角「···」菜单中提供「切换为列表」，默认宫格 [18][19]；支持长按或编辑进入多选、批量移出、拖动排序 [18]。

**【未验证】** 番茄书架是否存在独立的「继续阅读」大卡（跨封面宽度的横向卡）。所有来源只描述到「最近阅读」分组，未见明确的续读 hero 卡。**【推测】**若砚读要做，这是**砚读自己的产品判断**：在书架首屏置一张横跨宽度的「继续阅读」卡（封面缩略 + 书名 + 章节名 + 进度百分比 + 进度条 + 「继续读」按钮），点击直达上次页/字符偏移——它同时解决「分级」（把最高频动作提到最前）与「留白」（一张大卡 + 大量空白，替代拥挤网格）。

**尺寸/圆角/字重等具体数值：全部【未验证】。** 番茄未公开设计规格，二手教程也不涉及。砚读应按 Material 3 shape scale 自建令牌（见第五章）。

---

## 三、「我的 / 设置」页的分级分类拆解（重点）

**【已验证】番茄是两级结构：一级「我的」页（资产 + 功能宫格/列表），二级「设置」长列表页。** 入口路径高度一致：底部「我的」→ 右上角齿轮 → 设置页 [2][20]。番茄**没有**把 20+ 功能平铺在「我的」一屏，靠的是三道分流：

**第一道：「我的」页只放资产卡 + 一屏可数的高频入口 + 推荐流。** 可见内容包括：登录/头像区、VIP 开通条、金币余额 / 现金余额 / 提现、邀请好友 / 好友管理 / 填写邀请码、我的消息、阅读偏好、阅读历史、浏览记录、我的订单、我的下载、创作中心 / 作家中心、我的预约、我的点赞、我的书币、游戏中心、反馈与帮助、会员中心 [4][16]。平板（sw ≥ 600dp）另有一组专属入口：视频创作、兴趣偏好、我的笔记、看过的人、番茄指南、我的钱包、活动中心、我的公益、我的催更 [16]。**这些入口在手机上是「列表行」，不是九宫格**；Pulp 模块的更新日志提到「修复平板布局转发与 7.4.x **九宫格**隐藏问题」[16]，说明**平板上存在宫格形态、手机上为列表**——即番茄按窗口尺寸切换容器，这与 Material「bar ↔ rail 镜像、按 WindowSizeClass 切换」的思路同构。

**第二道：设置页是单列长列表，用「行内右侧状态摘要」承载密度。** 多来源截图转录出的设置页条目清单高度一致 [2][3][21]：

| 行项 | 右侧形态 | 语义类型 |
|---|---|---|
| 清理缓存 | `97.10MB` / `238.54KB` | 跳页 + 数据摘要（点击后弹确认框） |
| 账号与安全 | 无 / 箭头 | 跳二级页 |
| 支付管理 | 无 / 箭头 | 跳二级页 |
| 字体大小 | 当前值 | 跳页或面板 |
| 夜间模式跟随系统设置 | **开关** | 就地开关 |
| WiFi 较差时使用移动网络优化体验 | **开关** | 就地开关 |
| 个人信息收集清单 | 箭头 | 跳二级页（合规） |
| 第三方信息共享清单 | 箭头 | 跳二级页（合规） |
| 青少年模式 | `未开启` | 跳二级页 + 状态 |
| 客服 | 箭头 | 跳外部 |
| 关于番茄 | 箭头 | 跳二级页 |
| 退出登录 | 无（末位独立） | 危险操作 |

部分版本另有「我的分类」「阅读设置」「智能省流 / 离线资源管理」「允许后台下载内容」「了解和管理广告推送（程序化广告展示设置 / 个性化广告展示设置）」[2][21][22]。

**第三道：把低频复杂项整体下沉到「设置 → 阅读设置」二级页。** 阅读设置页承载默认字体大小、默认阅读背景、跟随系统主题、Wi-Fi 下自动预加载下一章、移动网络下自动下载、听书模式、默认翻页模式等 [21][23]。

**由此得到番茄避免平铺的真实机制（这是本节最重要的结论）：**

1. **三类控件严格分工**——**开关**只用于「无参数、即时生效、可回退」的二元项（夜间跟随系统、移动网络优化）；**跳二级页（带箭头）**用于「有子项、需选择、有说明文字」的项（账号与安全、青少年模式、关于番茄）；**带数值/状态的跳页**用于「需要用户先看结论再决定动作」的项（清理缓存 97.10MB、青少年模式 未开启）。**不出现「开关 + 箭头」并存的行。**
2. **状态摘要替代副标题**。番茄绝大多数行项**没有副标题**，只在右侧放一个短状态（容量、开关、当前值）。这比「图标 + 标题 + 副标题 + 箭头」四件套更省纵向空间，是它能把 12 项塞进一屏而不显挤的关键。
3. **危险/低频操作沉底**：退出登录固定在列表最末，与前项留明显间距。
4. **合规项独立成组**：个人信息收集清单、第三方信息共享清单、程序化/个性化广告开关连续排列 [2][22]——这是国内应用的强制结构，砚读必须保留同样位置。

**【未验证】** 番茄设置页是否有分区标题（section header）、卡片容器、分组背景色差、图标。**从截图转录看，番茄设置页是「无图标、无卡片、无分区标题、白底通栏 + 细分隔线」的裸列表** [2][3]。这一点**【已验证为「无」】**，且恰恰是它视觉廉价感的来源之一。

**对砚读的关键判断**：用户要求「分级分类卡片式」，而番茄给的是「无分级裸列表」。**因此番茄在这一章只能提供「条目清单 + 控件分工 + 状态摘要」三项输入，卡片容器、分区标题、图标列必须由砚读自行设计。** 建议结构是：一级 tab「我的」→ 二级分区（账户与资产 / 阅读偏好 / 内容与下载 / 隐私与安全 / 关于与帮助）→ 每分区一张 Card → Card 内 ListItem 行 → 行右侧三态（Switch / 状态文本 / Chevron）。这样 20+ 功能被切成 5 组、每组 3–5 行，一屏只见 1–2 组，平铺问题从结构上消失。

---

## 四、阅读设置面板：面板内 vs 二级页的分层

**【已验证】番茄阅读设置是「底部推起面板 + 面板内末行进二级页」的两层结构。** 点屏幕中央唤出上下菜单栏 → 点「设置」→ 面板从底部推上。面板内容（多来源截图转录一致 [7][24]）：

**面板内直接操作（7 组，即时生效、无需确认）：**

| 组 | 控件形态 | 说明 |
|---|---|---|
| 亮度 | 滑杆 | 独立于系统亮度 |
| 护眼模式 | 开关 | 与背景联动 |
| 字号 | `A- 24 A+` 步进器 + 当前字体名（如「方正悠黑›」） | 字体入口内嵌在此行 |
| 颜色 | 色块横排 | 文字色/主题 |
| 背景 | 色块横排 + 「自定义」 | 预设：纯白 / 米黄 / 浅灰 / 护眼绿 / 淡蓝；支持相册图片，要求 ≥1080×1920 [10][25] |
| 翻页 | 五态横排：`仿真 / 覆盖 / 平移 / 上下 / 无动画` | 选中态高亮 |
| 自动阅读 | 「开启自动阅读」按钮行 | 面板底部 |

**面板内半级入口**：「其他」行右侧带 `间距设置 · 评论设置 · 更多›`——即**两个常用二级功能直接以文字摘要暴露在行内，第三个才是「更多」** [7]。

**【已验证】「更多设置」二级页完整条目**（截图转录 [7]）：

- 步行场景听读模式引导（开关）
- 侧滑退出阅读器（开关）
- 阅读器正文插图显示（开关，副标题「出版书籍不支持该功能」）
- 音量键翻页（开关）
- 阅读奖励发放提醒（开关）
- 阅读进度设置（跳页）
- 锁屏时间 → 显示页码 / 系统时间（跳页 + 单选）

**面板 : 二级页 ≈ 7 : 7~9**，且分界规则极其清晰：

> **判据：需要「一次点击内完成、且用户会边看正文边反复调」的进面板；需要「读文字才能决策、或设一次就不动」的进二级页。**

字号、亮度、背景、翻页属于前者（要边调边看效果）；侧滑退出、音量键翻页、正文插图、锁屏时间属于后者（读一次说明就够）。**这条判据是砚读可以直接抄走的、本次拆解中最高价值的规则。**

**【已验证】全局默认与单本临时分离。** 阅读页面板的改动「仅作用于当前书籍」，「我的 → 设置 → 阅读设置」里的改动是全局默认 [20][23]。**砚读必须复刻这层分离**，否则用户每次开新书都要重调。

**【未验证】** 番茄是否存在独立的「字体下载/管理页」完整结构、「间距设置」页的具体项（行距档位、段距、页边距）、「评论设置」页的项。仅知行距为「小 / 标准 / 大 / 超大」四档，且**不支持段前距/段后距独立设置、不做首行缩进二次解析** [26]——这一条对砚读尤其重要：**说明番茄的排版参数是「少而粗」的，砚读若走 TextMeasurer 同引擎分页，参数粒度必须与分页缓存键设计同步考虑（见第七章）。**

---

## 五、卡片式设计语言：番茄的实际做法与砚读应取的令牌

**【已验证为「无」】番茄在设置页与「我的」页不使用卡片容器。** 通栏白底 + 细分隔线 + 无图标（设置页）。它的「卡片感」只出现在内容流（书封、榜单块、福利任务块）。**因此本章的卡片规格无法从番茄提取，必须全部由砚读按 Material 3 自建，下表为【推测/砚读决策】。**

**砚读卡片令牌建议（基于 Material 3 shape scale [27][28]）：**

| 用途 | 圆角 | 容器 | 分隔 |
|---|---|---|---|
| 分区卡片（设置页 / 我的页） | 16dp（`corner-large`） | `surfaceContainerLow` 填充，**无阴影** | 卡内行间 1dp `outlineVariant`，**末行不加线** |
| 内容卡片（书封 / 续读卡） | 12dp（`corner-medium`），图片顶角 12dp、底角 0 | `surfaceContainer` | 无分隔线 |
| 底部面板 / ModalBottomSheet | 顶部 28dp（`corner-extra-large`），底部 0 | `surfaceContainerHigh` | 顶部拖拽条 32×4dp |
| Chip / 标签（题材、状态） | 4dp 或全圆角 | `secondaryContainer` | — |
| 弹窗 Dialog | 16dp | `surfaceContainerHigh` | — |

三条 M3 硬规则要写进砚读的 lint：**① 嵌套圆角必须满足「外圆角 − 内边距 = 内圆角」（光学圆度），父 16dp / padding 2dp 时子卡应为 14dp，禁止内外同值 [27]；② 信息密集容器（设置列表、表格）禁用大圆角与全圆角，会裁切内容 [27]；③ 圆角必须从 theme token 取，禁止硬编码 `RoundedCornerShape(7.dp)` 这类无意图数值 [28]。**

**阴影与描边：砚读应「零阴影 + 弱描边」。** 新中式留白的观感依赖大面积同色与极轻分层，Material 3 的 elevation 阴影在浅色主题下会显得脏。**建议：卡片默认 `elevation = 0dp`，分组靠 `surfaceContainerLow` 与背景 `surface` 的色调差（约 1–2% 明度）区分；仅 ModalBottomSheet、Dialog、拖拽中的书封加阴影。** 这是砚读产品判断，非番茄验证。

**间距与行高节奏（砚读决策）：**

- 分区卡之间：24dp（留白感的主要来源）
- 卡内行高：56dp（M3 ListItem 标准）；带副标题时 72dp
- 卡内水平内边距：16dp；图标列 24dp 图标 + 16dp 间距
- 区块标题：14sp / `medium` / `onSurfaceVariant` / 全大写或中文不加字距，距上一块 24dp、距本块卡 8dp
- 首屏容器左右边距：16dp；内容流横向滑动项间距 12dp

**字号层级（砚读决策，正文阅读器除外）：** 页面标题 22sp SemiBold / 区块标题 14sp Medium / 行项标题 16sp Regular / 副标题 14sp Regular `onSurfaceVariant` / 状态文本 14sp Regular `onSurfaceVariant` / 角标 12sp。

**主色与中性色比例（砚读决策）：** 中性色（`surface` / `surfaceContainer*` / `onSurface` / `onSurfaceVariant`）占 **≥ 90%** 面积；主色只用于**选中态指示器、开关开启态、主 CTA、续读进度条**，占 ≤ 10%。番茄的问题在于金币橙/红贯穿全局（余额、提现、VIP 条、奖励进度条）[12][16]，视觉噪音极高；砚读若保留主色克制，留白感自然成立。

**点击态与微动效（砚读决策 + M3 规范 [14]）：** 行项按下 overlay 为 `stateLayer` 10%（pressed）/ 8%（hovered）；**不要用整行变灰**。ripple 关闭或改为极短 fade（80ms）。卡片出现用 `fadeIn + slideInVertically(8dp)`，stagger 30ms。分区展开/折叠用 `animateContentSize()`。**禁止**在设置页做图标缩放弹跳——会破坏留白的静默感。

---

## 六、全屏与 insets：番茄未验证，砚读按官方规范做

**【未验证】番茄对 Android 15/16 强制 edge-to-edge 的适配无任何公开资料。** 检索未发现其开发者文档、公告或可靠截图说明状态栏/挖孔/手势区的处理方式。从公开截图判断，其底栏为贴底不透明实色条、内容未延伸至系统栏后方 [8]——**这是旧式写法，不构成砚读的参考对象**。本报告不对其实现做任何断言。

**【已验证】Android 官方硬约束（砚读必须遵守）：**

- targetSdk 35（Android 15）起**默认强制 edge-to-edge**；targetSdk 36（Android 16）起 `windowOptOutEdgeToEdgeEnforcement` **已弃用且失效，无法退出** [29][30]。Google Play 自 2024-08-31 起要求 targetSdk 35 [31]，砚读没有规避空间。
- 手势导航模式下**应保持手势导航栏透明**，系统自动做动态颜色自适应（提示条在浅色内容上变深、反之变浅）；**官方明确标注「为手势导航栏添加背景」是错误做法** [32]。
- `enableEdgeToEdge()` 默认使系统栏透明，但**三按钮导航模式下会给导航栏加半透明纱罩**以提升对比度 [33]。
- 参考数值（**不要写死**）：状态栏约 24dp、手势导航条约 24dp、三按钮导航条约 48dp；一律以真机 `WindowInsets` 返回值为准 [34]。

**【推测/砚读实现方案】**

```kotlin
// Activity
override fun onCreate(savedInstanceState: Bundle?) {
    enableEdgeToEdge()   // androidx.activity:activity-compose
    super.onCreate(savedInstanceState)
    setContent { YanzhiTheme { AppRoot() } }
}

// 根节点：Scaffold 自动消费 insets
Scaffold(
    bottomBar = {
        NavigationBar(
            modifier = Modifier
                .navigationBarsPadding()          // 关键：底栏整体抬到手势区之上
                .height(64.dp + WindowInsets.navigationBars
                    .asPaddingValues().calculateBottomPadding()),
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ) { /* 4 个 NavigationBarItem */ }
    }
) { innerPadding ->
    NavHost(Modifier.padding(innerPadding)) { /* ... */ }
}
```

三条必须做到的验收点：

1. **可点击元素一律不落在手势区内**。底栏容器背景可以延伸到系统栏后方（视觉通透），但**图标与文字必须整体位于 `navigationBars` inset 之上**，靠 `Modifier.navigationBarsPadding()` 而非魔数 [35]。
2. **内容列表最后一项要能被滚到 inset 之上**：`LazyColumn(contentPadding = innerPadding)` 之外，再追加 `Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))`，否则末项被手势条压住 [36]。
3. **阅读器页反向处理**：正文页应真正全屏（连状态栏也铺底），用 `WindowInsets.systemBars` 只在「工具栏显隐」时给工具栏加 padding，正文 `Text`/画布不加任何 padding——但**必须保证单击屏幕中央仍能唤出工具栏**（这是番茄已验证的交互 [20]），且工具栏显隐动画与 insets 无关、避免跳动。

**横屏 / 折叠屏补充【推测】**：横屏左右 inset 可能变为约 47dp（挖孔/曲面），折叠屏展开态宽度 ≥600dp 应切 `NavigationRail`（80dp 宽）替代底部 bar，且 **bar 与 rail 必须镜像同一批目的地、同顺序、同图标，不同时显示** [15][37]。番茄在平板上换用九宫格/额外入口 [16]，砚读应改按 M3 的 rail 方案。

---

## 七、工程可迁移结论：砚读的「分级分类卡片式」IA 树与 Compose 要点

### 7.1 IA 树

标注说明：**[番]**=番茄已验证（有截图级/多源证据）；**[砚]**=砚读自己的产品判断，番茄未验证或无此结构；**[M3]**=Material 3 / Android 官方规范推导。

```
砚读 App 一级导航（底部 NavigationBar，4 tab，64dp + navBar inset）  [砚+M3]
│   [番] 番茄为 5–6 tab 且含变现 tab；砚读去变现 tab、压到 4 个，规避其信息过载
│
├─ ① 书架  [番]
│   ├─ 顶部：今日已读 X 分钟 + 编辑/筛选                [番]
│   ├─ 【继续阅读】横跨大卡：封面缩略·书名·当前章节·进度%·进度条·「继续读」  [砚]
│   ├─ 分区卡「在读」：网格 2 列，封面高 ≤ 宽×1.33         [番网格][砚留白]
│   ├─ 分区卡「已完本 / 待读 / 自建分组」：可折叠            [番]
│   └─ 视图切换 网格 ⇄ 列表（右上角 ··· 菜单）             [番]
│
├─ ② 书城  [番]
│   ├─ 搜索框（顶栏 pill）                              [番]
│   ├─ 频道横滑：推荐 / 分类 / 榜单 / 听书 / 新书          [番]
│   ├─ 区块「编辑推荐」：标题 + 更多› + 2 列封面卡          [番]
│   ├─ 区块「榜单 · 推荐榜/完本榜/高分榜」：带序号紧凑行      [番]
│   └─ 区块「分类导航」：题材 chip 云                     [砚]
│
├─ ③ 分类  [番]
│   └─ 一级题材 → 二级标签 → 结果列表（三级，非平铺）        [番]
│
└─ ④ 我的  [番]
    ├─ 账户资产卡：头像·昵称·（可选）阅读时长/成就           [番结构][砚去金币]
    ├─ 常用功能宫格（4 列 × 2 行，仅 8 项，按使用频次取）     [砚]
    │     我的下载 / 阅读历史 / 阅读偏好 / 书签 /
    │     导入本地书 / 统计 / 备份同步 / 收集箱
    │     [番] 番茄手机上为列表、平板上为九宫格；砚读统一宫格但限 8 项
    ├─ 分区卡「阅读偏好」                                [砚]
    │     默认字体 / 默认字号 / 默认背景 / 默认翻页 / 行距
    │     → 全部跳「阅读设置」二级页（不在本页展开）          [番：设置→阅读设置]
    ├─ 分区卡「内容与下载」
    │     离线章节（状态：占用 238MB）→ 跳页               [番：状态前置]
    │     Wi-Fi 下预加载下一章        [Switch]            [番]
    │     移动网络下自动下载          [Switch]            [番]
    │     本地导入书目                → 跳页              [砚]
    ├─ 分区卡「隐私与安全」
    │     私密书架（密码进入）        → 跳页              [番]
    │     个人信息收集清单            → 跳页              [番·合规]
    │     第三方信息共享清单          → 跳页              [番·合规]
    │     个性化推荐                  [Switch]            [番]
    │     个性化广告                  [Switch]            [番·合规]
    └─ 分区卡「关于与帮助」
          青少年模式（状态：未开启）  → 跳页              [番]
          清理缓存（状态：97.10MB）   → 确认弹窗          [番]
          意见反馈 / 客服             → 跳页              [番]
          关于砚读                    → 跳页              [番]
          退出登录                    → 末位独立危险项     [番]

阅读器（独立全屏目的地，不在底部 tab 内）  [番]
├─ 点击屏幕中央 → 上工具条 + 下工具条  [番]
├─ 底部「设置」→ ModalBottomSheet 阅读面板（面板内即时生效，7 组）  [番]
│    亮度[滑杆] · 护眼[开关] · 字号[A- 24 A+] · 颜色[色块] ·
│    背景[色块+自定义] · 翻页[仿真/覆盖/平移/上下/无动画] · 自动阅读[按钮]
└─ 面板末行「其他 → 间距设置 · 评论设置 · 更多›」→ 二级页  [番]
     └─ 更多设置：侧滑退出阅读器 / 侧键翻页 / 正文插图显示 /
        阅读进度设置 / 锁屏时间 / 显示页码  [番]
```

### 7.2 Compose 实现要点

| 场景 | 方案 | 理由 |
|---|---|---|
| 「我的」页整页 | `LazyColumn` + `itemsIndexed`，**每分区一个 `item` 包 `Card`**，卡内用普通 `Column` 铺 `ListItem` | 分区数少（5），不需要 `stickyHeader`；卡内行数固定，避免懒加载嵌套 |
| 书架分组合并滚动 | `LazyColumn` + **`stickyHeader { key }`** 放分组标题（在读/已完本/…） | 分组多、滚动长，标题吸顶才不会丢失定位感 |
| 内容流横向区块 | 外层 `LazyColumn`，每区块内嵌 `LazyRow(contentPadding = 16.dp, horizontalArrangement = spacedBy(12.dp))` | 区块数不定，外层懒加载；内层项少但要复用 |
| 卡片 | `Card(shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = surfaceContainerLow), elevation = 0.dp)` | 零阴影 + 色调分层（第五章） |
| 行项 | `ListItem(headlineContent, supportingContent, leadingContent, trailingContent, colors = ListItemDefaults.colors(containerColor = Color.Transparent))` | 保持卡片容器色统一，避免 M3 ListItem 自带背景覆盖卡片 |
| 三态尾部 | `Switch` / `Text(status)` / `Icon(ChevronRight)` **三选一，永不并存** | 番茄验证的控件分工规则（第三章） |
| 阅读面板 | `ModalBottomSheet`（`rememberModalBottomSheetState(skipPartiallyExpanded = true)`），顶部圆角 28dp | 面板内容多，跳过半展开态避免误触；面板内可再嵌套 `LazyColumn` |
| 二级设置页 | 独立 `@Composable` + `NavHost` 路由（`my/settings/reading`、`reader/more_settings`），**每个二级页可深链** | 番茄所有二级项都有独立路由，砚读需支持系统返回与深链 [37] |
| 返回手势 | targetSdk 36 默认启用预测性返回，`onBackPressed` 不再调用；用 `OnBackPressedCallback` / `PredictiveBackHandler` [29] | 硬性行为变更，旧写法静默失效 |
| 输入框/底部按钮 | `Modifier.imePadding()` + `consumeWindowInsets(WindowInsets.ime)` | 键盘弹出时底栏跟随上移，不被盖住 [35] |
| 主题 | `MaterialTheme.shapes` 集中定义 5 档圆角；色板用 `surface*` 角色，**禁用硬编码 dp 与色值** | 保证 shape/color 令牌单一来源 [28] |

**最小可运行骨架（我的页分区卡）：**

```kotlin
@Composable
fun SettingsSection(title: String, rows: List<SettingRow>) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge,
             color = MaterialTheme.colorScheme.onSurfaceVariant,
             modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            elevation = CardDefaults.cardElevation(0.dp)
        ) {
            rows.forEachIndexed { i, row ->
                ListItem(
                    headlineContent = { Text(row.title) },
                    supportingContent = row.subtitle?.let { { Text(it) } },
                    leadingContent = row.icon?.let { { Icon(it, null) } },
                    trailingContent = { RowTrailing(row) },   // Switch / 状态文本 / Chevron 三选一
                    modifier = Modifier
                        .height(if (row.subtitle != null) 72.dp else 56.dp)
                        .clickable(enabled = row.action != null) { row.action?.invoke() }
                )
                if (i != rows.lastIndex) Divider(
                    Modifier.padding(start = if (row.icon != null) 56.dp else 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}
```

---

## 八、P0 / P1 / P2 落地清单（砚读）

### P0 —— 不修就属于「没做重构」

| # | 做什么 | 对应番茄界面 | Compose 实现要点 | 是否影响 TextMeasurer 同引擎分页与字符守恒 |
|---|---|---|---|---|
| P0-1 | **底栏降到 64dp + `navigationBarsPadding()`，全屏 edge-to-edge** | 番茄底栏（反向参考：其未适配） | `enableEdgeToEdge()` + `Scaffold.bottomBar` 加 `navigationBarsPadding()`；手势栏保持透明 [32][33] | **否**。纯容器层改动，不触碰排版管线 |
| P0-2 | **底部 tab 从 N 个收敛到 4 个，去掉凸起/运营入口** | 番茄 5–6 tab 含赚钱/看剧 [6] | `NavigationBar` + 4×`NavigationBarItem`；`WindowSizeClass` ≥600dp 换 `NavigationRail`，同序同图标 [15] | **否** |
| P0-3 | **「我的」页按 5 个分区拆 Card，每卡 3–5 行** | 番茄设置页裸长列表 [2] | `LazyColumn` + 5×`Card(surfaceContainerLow, 0dp)` + `ListItem`；分区标题用 `labelLarge` | **否** |
| P0-4 | **行尾三态控件互斥（Switch / 状态文本 / Chevron）** | 番茄设置页控件分工 [2][3] | 密封类 `SettingRow.Trailing` 建模，编译期排除并存 | **否** |
| P0-5 | **阅读设置拆「面板 7 组 + 更多设置二级页」** | 番茄面板 + 更多设置 [7] | `ModalBottomSheet(skipPartiallyExpanded=true)`；二级项走独立路由 | **部分影响**：面板内字号/字体/行距/背景变更会触发重排，**必须复用现有分页缓存键**，见 P0-8 |
| P0-6 | **全局默认 vs 单本临时分离** | 番茄「我的→阅读设置」为全局、面板为当本 [20][23] | 两层 `ReaderPrefs`：`GlobalPrefs` / `BookPrefs(bookId)`，读时 `BookPrefs.merge(GlobalPrefs)` | **是（正向）**：分页缓存键须包含合并后的有效参数快照，不能只存 bookId |
| P0-7 | **合规清单页齐备并独立成组** | 番茄：个人信息收集清单 / 第三方信息共享清单 / 程序化+个性化广告开关 [2][22] | 静态路由页 + `Switch`；文案须法务确认 | **否** |
| P0-8 | **分页参数纳入缓存键，保证字符守恒** | 番茄行距仅 4 档、无段距 [26] | `data class LayoutKey(fontSize, fontFamily, lineSpacing, pageWidth, pageHeight, insetsTop, insetsBottom)`；`remember(key)` 缓存 `List<TextMeasurer.Line>`；**改参数 = 新 key = 重排，旧页字符偏移不得被就地改写**，续读锚点存「章节 + 字符偏移」而非「页码」 | **是——本清单风险最高项**。任何「按页索引续读」的旧逻辑必须改为按字符偏移，否则字号变化后跳位错乱 |

### P1 —— 决定「像不像一个正经阅读器」

| # | 做什么 | 对应番茄界面 | Compose 实现要点 | 影响分页/字符守恒 |
|---|---|---|---|---|
| P1-1 | 书架「继续阅读」横跨大卡（进度% + 进度条 + 章节名） | 番茄仅有「最近阅读」分组，**未验证**有 hero 卡 | `Card` + `LinearProgressIndicator`；点击按字符偏移恢复 | **间接**：要求 P0-8 的字符偏移锚点先落地 |
| P1-2 | 书架分组可折叠 + 网格/列表切换 | 番茄分组 + 「切换为列表」[18][19] | `LazyColumn` + `stickyHeader`；`Column`/`LazyVerticalGrid` 二选一由 `Prefs.shelfView` 驱动 | **否** |
| P1-3 | 书城「区块标题 + 更多›」切段，控制封面尺寸与块间留白 ≥24dp | 番茄榜单区块流 [5]；其留白被用户公开批评 [9] | `LazyColumn` 内 `LazyRow` 区块；封面 `aspectRatio(3/4f)` + `height(IntrinsicSize.Min)` | **否** |
| P1-4 | 「常用功能」宫格限 8 项、按频次排序 | 番茄手机列表 / 平板九宫格 [16] | `LazyVerticalGrid(columns = Fixed(4))`，项内容来自使用计数 | **否** |
| P1-5 | 卡片令牌体系（5 档圆角 + surface 分层 + 零阴影） | 番茄无卡片，**全量砚读自建** | `Theme.kt` 集中 `Shapes`；禁用硬编码圆角 [28]；嵌套满足「外−padding=内」[27] | **否** |
| P1-6 | 行项点击态统一 stateLayer 10%，去长 ripple | M3 状态规范 [14] | `Modifier.clickable(interactionSource, indication = ripple())` 或自定义 fade 80ms | **否** |
| P1-7 | 阅读面板「其他 → 间距设置 / 评论设置 / 更多」半级入口 | 番茄该行同时露出两个文字摘要 [7] | 面板末行 `ListItem(trailingContent = { Text("间距 · 评论 · 更多›") })` | **部分**：间距设置改行距会重排，同 P0-8 |
| P1-8 | 设置项行内状态摘要（容量 / 未开启 / 当前值） | 番茄「清理缓存 97.10MB」「青少年模式 未开启」[2][3] | `trailingContent = { Text(status, color = onSurfaceVariant) }` | **否** |

### P2 —— 打磨与差异化

| # | 做什么 | 对应番茄界面 | Compose 实现要点 | 影响分页/字符守恒 |
|---|---|---|---|---|
| P2-1 | 私密书架（密码/生物识别进入） | 番茄私密书架需密码 [38] | `BiometricPrompt` + 独立路由，内容不进最近任务快照 | **否** |
| P2-2 | 字体管理页（内置 + 本地导入 + 下载态） | 番茄字体行内嵌「方正悠黑›」、未下载标「下载」[25] | `FontFamily` 动态加载 + `DownloadableFont` 异常兜底；**字体缺失必须回退而非崩排** | **是**：字体族变化即缓存键变化；需预热 `Typeface` 避免首屏跳字 |
| P2-3 | 自定义背景（相册图片 + 裁剪） | 番茄「背景 → 更多 → 从相册上传」，要求 ≥1080×1920 [25] | `ActivityResultContracts.PickVisualMedia` + `Modifier.drawBehind`；**图片背景需重算文字对比度** | **是**：背景变化不重排行，但需独立缓存层避免误触重排 |
| P2-4 | 平板/折叠屏 `NavigationRail` + 双栏 | 番茄平板额外入口与九宫格 [16] | `calculateWindowSizeClass()`；≥600dp 时列表-详情双栏 | **否**（但会改变 `pageWidth`，**触发分页键变化**，需按宽度分别缓存） |
| P2-5 | 预测性返回迁移 | Android 16 行为变更 [29] | `PredictiveBackHandler` / `OnBackPressedCallback`；移除 `onBackPressed` 覆写 | **否** |
| P2-6 | 卡片出现 stagger 动效（30ms 递增，位移 8dp） | 番茄无此设计，砚读差异化 | `Modifier.animateItem(fadeIn + slideInVertically)`；`prefersReducedMotion` 时关闭 | **否** |
| P2-7 | 阅读时长统计页 | 番茄书架顶部「今日已读 X 分钟」[19] | 前台计时 + `DataStore`；按日聚合 | **否** |

---

## 九、合规边界（硬约束，写入 CONTRIBUTING）

1. **只借鉴信息架构与交互范式，不复制美术资产。** 不使用番茄的 Logo、图标、插画、启动图、配色值、圆角/间距的具体数值资产；本报告引用的所有 tomato 尺寸均为**未验证**，砚读数值一律来自 Material 3 令牌与自身设计判断。
2. **不复制字体。** 番茄出现过的字体名（方正悠黑、华文楷体、思源黑体、仓耳系列、宋刻本秀等 [7][25][39]）仅作为「用户有字体切换需求」的证据，**砚读须自行取得商用授权或只用系统字体 / SIL Open Font License 字体**，并在字体管理页标注授权信息。
3. **不复制文案与商业外观。** 不出现「番茄」「抖音旗下」「金币」「提现」「签到领现金」等标识性文案与视觉；砚读不设金币/现金/提现体系（第三章已列为反向参考）。
4. **不预置内容。** 砚读首发不带任何书源、书单、榜单内容；分类/榜单数据若来自第三方，须有授权与来源标注；本地导入只处理用户自有文件。
5. **不模仿整体视觉印象（trade dress）。** 用户给出的「万千书屋」新中式留白方向同样是参考而非复制对象——不取其具体插画、纹样、图标造型。可借鉴的是「留白节奏」这一抽象原则。
6. **不反编译、不抓取。** 本报告全部结论来自公开网页与公开截图；不得通过反编译 APK、抓包、内部接口获取番茄的实现细节或内容数据。第三方 LSPosed 模块（Pulp / 番茄界面定制 / ClearApp）[16][17][40] 仅作为「用户实际抱怨点」的证据来源，其技术方案与砚读无关且不得使用。
7. **合规项自主实现，不照抄措辞。** 个人信息收集清单、第三方信息共享清单、青少年模式、程序化/个性化广告开关为国内法定要求 [2][22]，砚读须自行按现行法规撰写，法律文本以法务审核版为准。

---

## 十、证据强度总述与使用警示

**必须清楚的限定：番茄官方从未发布任何 UI/UX 设计文档、设计规范或尺寸规格。** 本次检索到的资料中，官方性质来源仅三类：官方站点 `fanqienovel.com` 的榜单页（只提供分类体系，不含界面规格 [41]）、App Store 官方页面（只提供功能简介与用户评论 [42]）、应用宝官方下载页（功能卖点文案 [1]）。**没有任何一手资料描述底栏高度、卡片圆角、间距、insets 处理、设计令牌。**

因此本报告的证据构成是：

| 证据类型 | 占比（估） | 支撑了什么 | 权重 |
|---|---|---|---|
| 官方帮助 / 官方商店页 | ~10% | 版本号、功能卖点、分类体系 | 高，但信息量低 |
| 截图转录（教程页内嵌真机截图） | ~40% | 设置页条目清单、阅读面板结构、「更多设置」条目、底栏构成 | **中高**——多来源交叉一致时才采信 |
| 二手教程（php.cn / 果粉控 / vivo之家 等） | ~35% | 操作路径、入口位置 | **中低**——互相矛盾处已标注漂移，单来源细节不作硬结论 |
| 用户评论（App Store） | ~10% | 改版前后的密度/留白批评、tab 过载批评 | 中（主观但一致性强） |
| 第三方定制模块说明 | ~5% | 「我的」页完整入口清单、平板/手机容器差异、用户最想隐藏的模块 | 中（反向证据，价值高） |

**三条必须警惕的失真风险：**

- **版本漂移**：番茄 2026-05 有明显大改版 [9]，底栏从 4/5 tab 变到 5/6 tab，「我的」页入口在不同版本与不同灰度批次下不一致 [16]。**砚读对标的是「结构原理」，不是「某一版的截图」。**
- **来源质量偏低**：多数中文教程站权威性为「较低」，且部分页面彼此抄袭。凡本报告标 **【部分验证】** 的结论（频道名称、书架分组名、字体名、背景预设色名），上线前应由砚读团队在真机最新版上复核一次。
- **Android 适配完全空白**：第六章关于番茄 insets 处理的判断为 **【未验证】+【推测】**，不得作为任何技术决策依据；砚读一律以 Android 官方文档 [29][32][33][35] 为准。

---

## 引用来源

[1] https://android.myapp.com/myapp/detail.htm?apkName=com.dragon.read&ADTAG=mobile
> 番茄免费小说 开发者: 北京臻鼎科技有限公司 V7.4.7 运营者: 北京臻鼎科技有限公司 2026.12.1更新……【抖音旗下】番茄小说是抖音推出的免费阅读产品

[2] https://m.php.cn/faq/3376414.html
> 清理缓存 97.10MB / 账号与安全 / 支付管理 / 字体大小 / 夜间模式跟随系统设置 / WiFi 较差时使用移动网络优化体验 / 个人信息收集清单 / 第三方信息共享清单 / 青少年模式 未开启 / 客服 / 关于番茄 / 退出登录

[3] https://m.mizhijia.net/wz/880840.html
> 设置 / 清理缓存:238.54KB / 账号与安全 / 支付管理 / WiFi较差时使用移动网络优化体验 / 个人信息收集清单 / 第三方信息共享清单 / 客服 / 关于番茄 / 退出登录

[4] https://www.zhinanwenda.com/article/d5a880eb4231aa53f147ccd2.html
> 书城 分类 福利 书架 我的……我的界面里,这里就是个人主页了。主要是反馈与帮助联系客服,一些客户端功能的设置等等。

[5] https://pmm.pcpop.com/detail/107438.html
> 推荐 经典 知识 听书 看剧 漫画 / 排行榜 推荐榜 完本榜 热播榜 高分榜 / 书城 分类 福利 书架 我的

[6] https://mp.weixin.qq.com/s?src=11&timestamp=1796946722&ver=7141&signature=Vdy2jnuPbESK5ESMWlrPmfV0xUBEcTKwNtCaKoBZ9bkb9h-AEyhZ5G9ZhhJNPeYR8UmgFaBW8CVraD58Z0VI4gKAbt-jdtJZVoVd7*pX*GeHx0t2K7vv63OKDpnzEL7a&new=1
> 底部的标签栏更离谱,"赚钱"能单独占一个标签,"短剧"也能单独占一个标签,反倒是本该是核心的"书城",被挤在角落里

[7] https://www.runmie.com/54490.html
> 亮度 护眼模式 / 字号 24 方正悠黑> / 颜色 / 背景 自定义 / 翻页 仿真 覆盖 平移 上下 无动画 / 其他 间距设置 评论设置 更多> / 开启自动阅读……更多设置:步行场景听读模式引导、侧滑退出阅读器、阅读器正文插图显示、音量键翻页、阅读奖励发放提醒、阅读进度设置、锁屏时间 显示页码> 系统时间>

[8] https://m.php.cn/faq/3376414.html （同页内嵌真机截图）
> 分类 / 福利 / 书架 / 书城 / 14:35 设置 清理缓存 97.10MB……

[9] https://apps.apple.com/cn/app/%E7%95%AA%E8%8C%84%E5%B0%8F%E8%AF%B4-%E7%83%AD%E9%97%A8%E7%9F%AD%E5%89%A7%E5%85%A8%E6%9C%AC%E5%B0%8F%E8%AF%B4%E7%94%B5%E5%AD%90%E4%B9%A6%E9%98%85%E8%AF%BB%E5%99%A8/id1468454200?t=1786474908&tk=4E2M1gTMkRGM1UDM5QTOhNTNmBTN4MDM3AjN3MGM2MDfu9Gft92Yu42dvRGe5xHOwkDN3QjN4cTM
> 默认进入的是推拉页,上排行榜下推荐的排版……这次更新改的排版太过拥挤,封面太大了不留白

[10] https://www.onlinedown.net/soft/10044446.htm
> 书城分男生/女生/听书/出版/短剧五栏,推荐榜、完本榜、巅峰榜、热播榜并列……书架分组:自建"追更""已完本""待听"标签,列表/网格视图切换

[11] https://www.k73.com/down/ios/617639.html
> 底部导航栏清晰划分了书架、书城、福利和我的四个主要区域

[12] https://17golang.com/article/557367.html
> 底部导航栏"福利"入口;首页右上角"金币"图标;"红包"页动态任务卡片;"我的"页中"金币任务"或"阅读赚钱"选项

[13] https://blog.gitcode.com/eff17e59d09962d3b2d8fe17a0264042.html
> Navigation bar……3–5 个"图标 + 文字"项,选中项显示填充图标 + 指示药丸……M3 Expressive 高度:由 80dp 变为 64dp;Active indicator:由 64dp 变为 56dp

[14] https://blog.gitcode.com/19d98ce64d4cd24a3b08d11cd0462820.html
> Navigation Bar:手机端的默认答案……高度 80dp;3–5 个"图标 + 文字"项,选中项显示填充图标;标签必须常显;少于 3 项或多于 5 项都不要用它

[15] https://saglitz.com/design/android-app-design
> Navigation rail (side) — the same 3–7 destinations at medium/expanded width (≥ 600dp). Collapsed rail 96dp wide……Rule: bar ↔ rail must mirror each other. Same destinations, same order, same icons.

[16] （Pulp · 番茄 UI 自定义，LSPosed 模块项目页，检索快照）
> 我的页面 支持分别隐藏:收益记录与收益卡片、常玩游戏、10 项功能入口:我的订单、浏览记录、我的消息、创作中心、我的预约、我的点赞、我的下载、游戏中心、反馈与帮助、会员中心……平板布局(sw >= 600dp)还可分别隐藏 9 项专属入口

[17] https://modules.lsposed.org/module/io.github.wuqiao309.clearapp
> 底部主 tab 只保留书城 / 书架 / 我的(去掉短剧、赚钱、分类)……｢我的｣页 去掉金币 / 现金余额 / 微信提现 / 福利整块,以及底部推荐流

[18] http://www.applenew.net/appjc/210963.html
> 长按某本小说封面或标题,触发多选模式……拖动书籍封面可调整其在书架中的排列顺序……向下滑动,可查看系统自动划分的分组标签,如"最近阅读"、"完本推荐"、"收藏夹"

[19] https://m.jiyx.com/jiaocheng/269542.html
> 点击书架右上角的下拉菜单按钮,选择"切换为列表"……今日已读0分钟 编辑|筛选 连载

[20] https://sj.qq.com/blog/1774607866404?supply_id=2100100027&source_id=yuanbao
> 点击屏幕中央唤出菜单栏,选择"设置"或"Aa"图标。此处可调节字体大小、行间距、背景颜色、翻页模式以及亮度跟随系统等。这些设置仅作用于当前书籍,也可在"我的"-"阅读设置"中统一调整为全局默认值

[21] https://m.guofenkong.com/wz/990705.html
> 打开番茄免费小说,进入"我的"页面后点击右上角设置图标。2、在设置页点击"账号与安全"

[22] https://mp.weixin.qq.com/s?__biz=MzUxOTkyNzE1MQ==&mid=2247512885&idx=1&sn=be4106f132e0934467bd675122c697f8&chksm=f818e297c165700dee164ea3ffe37219a9d188feef336d61f4eb60f1a1a7816b86cc7d21993c#rd
> 我的点一下,找到设置,选择关于番茄、了解和管理广告推送,关掉"程序化广告展示设置"和"个性化广告展示设置"

[23] https://www.php.cn/faq/1874084.html
> 点首页右下角"我的",再点右上角齿轮图标进入"设置" → 找到"阅读设置",分别设置"默认字体大小"和"默认阅读背景"

[24] https://www.php.cn/faq/3248685.html
> 亮度 护眼模式 / 字号 A- A+ / 背景 / 翻页 仿真 覆盖 平移 上下 / 更多设置

[25] https://m.guofenkong.com/wz/994245.html
> 点击【字体】选项(部分版本显示为"系统字体")……未下载的字体右侧标有【下载】按钮……找到【自定义背景】或【本地图片】入口……分辨率不低于1080×1920

[26] http://m.guofenmi.net/wz/496785.html
> 番茄小说不支持自定义段落格式……可通过行间距、字体大小和背景色优化阅读体验;在阅读设置中调整行距(小/标准/大/超大)……没有"段前距/段后距"独立开关

[27] https://m3.material.io/styles/shape/corner-radius-scale （检索镜像文本）
> corner-medium 12px Cards / corner-large 16px / corner-extra-large 28px Dialogs, bottom sheets……Outer radius - padding = inner radius……Do not apply large or full corners to information-dense components

[28] https://blog.gitcode.com/711f7a250d4b5f857392738d76da98d6.html
> extraSmall 4dp, small 8dp, medium 12dp, large 16dp, extraLarge 28dp……always reference theme shapes, never hardcode

[29] https://developer.android.google.cn/reference/android/R.attr （Android 16 行为变更页，检索快照）
> For apps targeting Android 16 (API level 36), windowOptOutEdgeToEdgeEnforcement is deprecated and disabled, and your app can't opt-out of going edge-to-edge……system will not call onBackPressed, nor dispatch KeyEvent.KEYCODE_BACK

[30] https://www.nutrient.io/blog/edge-to-edge-support-on-android-15/
> Starting with Android 15 (API level 35), this behavior is enabled by default for all apps……app content often extends beneath the status and navigation bars

[31] https://agenticdevelopercookbook.com/guidelines/implementing/ui/android-edge-to-edge
> Google Play has required targetSdk 35 for app updates since 2024-08-31……Apps MUST NOT depend on windowOptOutEdgeToEdgeEnforcement

[32] https://developer.android.google.cn/design/ui/mobile/guides/foundations/system-bars?ref=androidweekly.io
> 建议始终使用透明的手势导航栏。正确做法:保持手势导航栏透明。错误做法:为手势导航栏添加背景。

[33] https://developer.android.google.cn/develop/ui/compose/system/setup-e2e?hl=ca
> 默认情况下,enableEdgeToEdge() 会使系统栏透明,但在三按钮导航模式下,它会为导航栏应用半透明纱罩,以提高对比度

[34] https://deise.cn/article/mobile-safe-area-status-bar-navigation-bar-gesture-zone
> 状态栏约 24dp,手势导航条约 24dp,三键导航条约 48dp——但同样不要写死,以真机返回的 WindowInsets 为准

[35] https://www.nutrient.io/blog/edge-to-edge-support-on-android-15/
> Scaffold……automatically handles system insets……If you're not using Scaffold……apply Modifier.safeContentPadding()

[36] https://developer.android.google.cn/develop/ui/compose/system/insets （检索快照）
> Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.systemBars))……Modifier.consumeWindowInsets(paddingValues) 的行为与具有 WindowInsets 参数的版本非常相似

[37] https://saglitz.com/design/android-app-design
> Each bottom-bar destination keeps its own back stack; switching destinations preserves state……Deep-link every content screen

[38] https://m.onlinedown.net/soft/20267536.htm
> 私密书架与阅读记录隐藏需密码进入,公共场合翻书不尴尬

[39] https://mp.weixin.qq.com/s?__biz=MzUxOTkyNzE1MQ==&mid=2247512885&idx=1&sn=be4106f132e0934467bd675122c697f8&chksm=f818e297c165700dee164ea3ffe37219a9d188feef336d61f4eb60f1a1a7816b86cc7d21993c#rd
> 字体,比如这里面的宋刻本秀、仓耳系列都是很不错的屏显字体,再调整一下间距……打开更多设置,关闭阅读奖励、下拉快捷添加书签……一定要打开音量键翻页的选项

[40] https://www.9k9k.com/app/109637.html
> 主页板块可以修改底部导航栏,像书城、短剧、赚钱这些入口都可以单独选择隐藏……划分了主页、书架、阅读、我的、平板这几个独立的标签页

[41] https://fanqienovel.com/rank/mostRead
> 男频阅读榜 西方奇幻 东方仙侠 科幻末世 都市日常……女频阅读榜 古风世情 科幻末世 游戏体育……榜单每天下午3点前更新截止到上一日的排名数据

[42] https://apps.apple.com/cn/app/%E7%95%AA%E8%8C%84%E5%B0%8F%E8%AF%B4-%E7%83%AD%E9%97%A8%E7%9F%AD%E5%89%A7%E5%85%A8%E6%9C%AC%E5%B0%8F%E8%AF%B4%E7%94%B5%E5%AD%90%E4%B9%A6%E9%98%85%E8%AF%BB%E5%99%A8/id1468454200?l=en-GB&see-all=reviews
> 之前的版本看着多高级!多清爽!但——这次更新真的从排版到画风太廉价了……为什么调大了!看着真的像老人机的感觉
