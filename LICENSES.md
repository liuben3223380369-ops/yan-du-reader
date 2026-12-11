# 依赖与许可证白名单

砚读为全新独立实现，不复制任何 GPL / AGPL 项目源码。以下为工程实际依赖及其许可证。

| 依赖 | 版本 | 许可证 | 用途 |
|---|---|---|---|
| AndroidX Core / Activity / Lifecycle | 1.12.0 / 1.8.2 / 2.7.0 | Apache-2.0 | 基础运行时 |
| Jetpack Compose BOM | 2024.02.00 | Apache-2.0 | UI 框架 |
| Material 3 / material-icons-core | 随 BOM | Apache-2.0 | 组件与图标 |
| kotlinx-coroutines-android | 1.7.3 | Apache-2.0 | 并发 |
| OkHttp | 4.12.0 | Apache-2.0 | 网络 |
| Mozilla Rhino | 1.7.14 | MPL-2.0 | JS 沙箱 |
| jsoup | 1.17.2 | MIT | HTML DOM 与标准 CSS 选择器 |

## 说明

- **Rhino (MPL-2.0)**：仅作为二进制依赖调用，未修改其任何源文件；MPL-2.0 为文件级弱 copyleft，不要求本工程开源。
- **系统能力**：`android.graphics.pdf.PdfRenderer`、`android.speech.tts.TextToSpeech`、`java.util.zip`、`org.w3c.dom` 均为 Android 平台 API，无额外授权。
- **设计参考（未引入代码）**：Vetra UI（MIT）、Lyra UI、ComposeCookBook、Jetpack-Awesome-UI、awesome-web-app-design、design-resources-for-developers、Lucide / Tabler / Iconoir / Lawnicons、CortenaUI；「阅读·纸墨」与 legado-with-MD3 为 GPL-3.0，仅参考视觉方向，未移植任何代码。
- **jsoup (MIT)**：仅作为二进制依赖调用，未修改其任何源文件；用于把书源规则的简写选择器翻译成标准 CSS 后做 DOM 求值。
- **未引入**：Readium Kotlin Toolkit、QuickJS、Coil、Room、Retrofit、Glance、任何 GPL/AGPL 库。
- **美术资产**：APP 图标、空书架插画、宣纸封面底纹为本任务原创生成并处理，随工程分发。

## 空壳合规

- 工程 `app/src/main/` 下无 `assets/` 目录，不携带任何小说正文、书源 JSON、账号或预置 Cookie；站点响应写回的会话 Cookie 按域保存在本机 `filesDir`，可一键清除。
- **内置公版书目索引（v4.6）与正文取回（v4.7）**：索引以 Kotlin 编译期常量形式提供，只含书名 / 作者 / 语种 / 时代 / 体裁 / 来源机构 / 公版依据 / 官方检索链接等**元数据**，不含任何书籍正文、第三方抓取规则或订阅地址。来源机构：Project Gutenberg（Gutendex `copyright=false` 元数据 API）、Standard Ebooks、Open Library、Internet Archive、Feedbooks 公版区、中文维基文库、中国哲学书电子化计划 ctext、书格、法国国家图书馆 Gallica、国际敦煌项目 IDP 等。公版状态按来源机构口径标注，各法域规则不同；现代整理本、译本、点校本、影印本可能另有权利，使用者需自行确认所在地法律与该具体版本权利状态。v4.7 起，**书籍正文不进安装包、不预置、不缓存到仓库**，只在用户主动点击后从上述公开站点取回并落本机 `filesDir`，之后离线可读；取回失败有明确降级路径。
- **全球公开目录（v4.7）**：以 Kotlin 编译期常量形式提供 40 个公共领域 / 开放获取**目录地址**，按「App 内可读 OPDS」与「官方网页」两类标注；只链接官方运营的目录服务，**不缓存、不打包任何书籍正文**，全部默认关闭、点击才发起连接。含 HathiTrust（全文需机构 OAuth）、DOAB（发现服务不托管全文）、Trove（商业书需借书证）等权利边界说明；不收录版权状态不清的书源。「免费」不等于「公版」，单件权利状态由来源机构与使用者自行确认。
- **书源订阅快捷（v4.8）**：源码只保存一个使用者提供的公开订阅**地址**，点击「一键导入」后才联网下载并解析；APK 不打包任何书源规则内容、正文或账号。自定义图书馆目录同理，只存使用者自己填的地址。
- 书源、AI 端点、HttpTTS 端点、同步凭据全部由用户自行填写，仅保存在本机 `filesDir`。
- **合规声明口径（v4.8.1）**：APP 内 7 条免责的**事实性描述**已与实现对齐——不打包书籍正文、书源规则内容、账号凭证；内置全球公开图书馆目录与一处可选订阅快捷**只是地址**，点击才联网、可改可删。「仅限你有权使用的内容」「不得规避权利人的技术措施」「责任由使用者承担」等限制与免责条款未作任何改动。
- 请只用于公版书、开放获取资源与你有权使用的自有文件。
