# 砚读 · 自研小说阅读器

全新独立的 Android 阅读器工程，Kotlin + Jetpack Compose，从零实现，不复制任何 GPL / AGPL 项目源码。

## 已落地功能（P0 主干）

- **书源规则引擎**：自研 `RuleEvaluator`，支持 CSS 选择器、XPath 简化、JSONPath、正则、变量 `@put/@get`、规则链 `|`、受限脚本；`SourceEngine` 提供并发流式搜索（`Flow<SearchEvent>`）、详情、目录（含 next 分页）、正文、换源保进度、书源兼容导入
- **内容流水线**：编码探测（UTF-8/UTF-16/GBK）、净化规则、广告段过滤、简繁转换、TXT 智能切章
- **排版**：`Paint.breakText` 真实测量分页、字号/行距/段距/字距/页边距/首行缩进/两端对齐、四套预设（舒朗/紧凑/纸书/护眼大字）、四种翻页模式、四种背景
- **缓存**：目录/正文分级缓存、本地导入离线可读、LRU 容量上限
- **同步**：WebDAV（PROPFIND/PUT/GET 备份）、OPDS Atom 目录、Kavita（`x-api-key` + `/api/Reader/progress`）、Komga（Basic / `X-API-Key` + `PATCH read-progress`）、Calibre-Web（Basic + `/opds`）；进度带逻辑时钟与设备号
- **UI**：纸感设计系统、深浅双色阶、书架/发现/阅读器/统计/设置五页、流式逐源结果、目录抽屉、排版浮层、换源浮层、笔记/书签、阅读热力图
- **合规**：应用不预置任何书源与小说内容；凭据不明文落盘、不写日志

## 依赖与许可证

| 依赖 | 许可证 | 用途 |
|---|---|---|
| Jetpack Compose / Material 3 / AndroidX | Apache-2.0 | UI |
| OkHttp | Apache-2.0 | 网络 |
| kotlinx-coroutines | Apache-2.0 | 并发 |

排版层后续可接 **Readium Kotlin Toolkit（BSD-3-Clause）** 获得 EPUB/PDF 精排；JS 沙箱后续可接 **QuickJS（MIT）/ quickjs-android（Apache-2.0）**。当前版本的受限脚本求值器已通过 `JsEngine` 边界隔离，便于替换。

## 构建

云端：push 到 `main` 自动触发 `.github/workflows/build-apk.yml`，产出 Debug APK 并发布 Release。

本地：
```bash
gradle assembleDebug
```
要求 JDK 17 + Android SDK 34 + Gradle 8.2。

## 尚未实现（明确列出，不折扣表述）

EPUB/PDF 精排引擎、TTS 听书、AI 伴读、漫画/CBZ、完整 JS 沙箱、多用户切换、平板双栏布局。这些属于 P1/P2，工程已预留模块边界，但本版本 APK 未包含。

## 合规提醒

只将书源用于公版书、开放获取资源与你有权使用的自有文件；不要在陌生站点登录常用账号，不要导入带 Cookie / Token 的备份。
