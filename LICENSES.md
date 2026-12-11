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
- 书源、AI 端点、HttpTTS 端点、同步凭据全部由用户自行填写，仅保存在本机 `filesDir`。
- 请只用于公版书、开放获取资源与你有权使用的自有文件。
