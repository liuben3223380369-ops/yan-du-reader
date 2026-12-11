@file:OptIn(ExperimentalMaterial3Api::class)

package com.yuanbao.reader.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuanbao.reader.ai.LocalModelBridge
import com.yuanbao.reader.core.CredentialVault
import com.yuanbao.reader.format.OcrEngine
import com.yuanbao.reader.source.SourceMarket
import com.yuanbao.reader.sync.SyncE2EE
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * v4.0 全量能力设置面板。全部为中性通用技术组件：
 * 使用者自有凭证、OCR / 本机模型端点、端到端加密、评分订阅、色板导入导出。
 * 每个面板顶部常驻红色合规横幅；完整免责在 DisclaimerSheet。
 */

@Composable
private fun SheetFrame(title: String, onDismiss: () -> Unit, body: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            ComplianceBanner(compact = true)
            Spacer(Modifier.height(10.dp))
            body()
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun LabelField(label: String, value: String, onChange: (String) -> Unit, single: Boolean = true) {
    Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedTextField(
        value = value, onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(), singleLine = single,
        textStyle = MaterialTheme.typography.bodySmall,
        maxLines = if (single) 1 else 4
    )
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun NoteCard(text: String) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        )
    ) {
        Text(text, modifier = Modifier.padding(12.dp), fontSize = 11.sp,
            lineHeight = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Spacer(Modifier.height(10.dp))
}

/** 使用者自有凭证：Keystore 加密、按 host 隔离、可手动增删改。 */
@Composable
fun CredentialsSheet(state: ReaderState, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val vault = remember { state.engine.vault ?: CredentialVault(ctx) }
    var tick by remember { mutableStateOf(0) }
    val entries = remember(tick) { vault.list() }
    var host by remember { mutableStateOf("") }
    var cookie by remember { mutableStateOf("") }
    var header by remember { mutableStateOf("") }
    var browserUrl by remember { mutableStateOf("") }

    SheetFrame("自有凭证 / Cookie", onDismiss) {
        NoteCard("只保存你手动录入、且你有权使用的登录态：自建服务、机构 OPDS、" +
            "已订阅账号等。按域名隔离，Android Keystore AES-GCM 加密落盘。" +
            "应用不生成、不猜测、不自动抓取 Cookie，不自动登录、不识别验证码。")
        val jar = state.engine.cookieJarRef
        val sessionHosts = remember(tick) { jar?.hosts() ?: emptyList() }
        Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
        ) {
            Column(Modifier.padding(10.dp)) {
                Text("站点会话 Cookie", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text("仅保存站点响应写回的 Set-Cookie，按域名隔离，过期即弃；" +
                    "不是账号，也不替代你手动录入的凭证。当前 ${sessionHosts.size} 个域。",
                    fontSize = 10.sp, lineHeight = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (sessionHosts.isNotEmpty()) {
                    Text(sessionHosts.take(6).joinToString(" · "), fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { jar?.clear(); tick++ }) {
                    Text("清除全部会话 Cookie", fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.error)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        LabelField("域名 / 地址", host, { host = it })
        LabelField("Cookie（可选）", cookie, { cookie = it }, single = false)
        LabelField("额外请求头 JSON 或 K: V 行（可选）", header, { header = it }, single = false)
        Button(onClick = {
            if (host.isNotBlank()) {
                vault.put(CredentialVault.Entry(host, cookie, header))
                host = ""; cookie = ""; header = ""; tick++
            }
        }, modifier = Modifier.fillMaxWidth()) { Text("保存 / 覆盖该域名", fontSize = 12.sp) }
        Spacer(Modifier.height(10.dp))

        Text("已保存 ${entries.size} 条", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        entries.forEach { e ->
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                )
            ) {
                Column(Modifier.padding(10.dp)) {
                    Text(e.host, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text("Cookie ${if (e.cookie.isBlank()) "空" else "${e.cookie.length} 字符"} · " +
                        "头 ${if (e.header.isBlank()) "空" else "已设置"}",
                        fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { vault.remove(e.host); tick++ }) {
                        Text("删除", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        Spacer(Modifier.height(8.dp))
        LabelField("在系统浏览器自行登录（应用不自动填表）", browserUrl, { browserUrl = it })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                if (browserUrl.startsWith("http")) {
                    try {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(browserUrl))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (e: Exception) { }
                }
            }) { Text("打开浏览器", fontSize = 11.sp) }
            TextButton(onClick = { vault.clear(); tick++ }) {
                Text("清空全部凭证", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/** 扫描 OCR：使用者自带推理端点 / 本机权重路径，可从图片实测。 */
@Composable
fun OcrSheet(state: ReaderState, scope: CoroutineScope, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var cfg by remember { mutableStateOf(OcrEngine.load(state.store)) }
    var result by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        val bytes = try {
            ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        } catch (e: Exception) { null }
        if (bytes != null) {
            busy = true
            scope.launch { result = OcrEngine.recognize(bytes, cfg); busy = false }
        }
    }

    SheetFrame("扫描 OCR 文本层", onDismiss) {
        NoteCard("应用不内置模型权重与服务地址。填写你自建 / 自托管的 OCR 端点，" +
            "或本机推理服务地址与权重路径。端点为空时扫描增强仍可用" +
            "（裁白边 / 灰度 / 对比度 / 旋转 / 双页并排）。")
        LabelField("OCR 端点（POST JSON {image:base64} → {text:...}）",
            cfg.endpoint, { cfg = cfg.copy(endpoint = it) })
        LabelField("API Key（可选）", cfg.apiKey, { cfg = cfg.copy(apiKey = it) })
        LabelField("本机权重 / 模型路径（可选）", cfg.modelPath, { cfg = cfg.copy(modelPath = it) })
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Switch(checked = cfg.enabled, onCheckedChange = { cfg = cfg.copy(enabled = it) })
            Spacer(Modifier.width(8.dp))
            Text("启用 OCR", fontSize = 12.sp)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { OcrEngine.save(state.store, cfg); state.message = "OCR 配置已保存" }) {
                Text("保存", fontSize = 12.sp)
            }
            Button(onClick = { pick.launch(arrayOf("image/*")) }, enabled = !busy) {
                Text(if (busy) "识别中…" else "选图片实测", fontSize = 11.sp)
            }
        }
        if (result.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Card(Modifier.fillMaxWidth()) {
                Text(result.take(2000), modifier = Modifier.padding(12.dp), fontSize = 11.sp)
            }
        }
    }
}

/** 端到端同步加密：口令经 Keystore 加密保存，同步目标只见密文。 */
@Composable
fun E2eeSheet(state: ReaderState, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val vault = remember { state.engine.vault ?: CredentialVault(ctx) }
    var on by remember { mutableStateOf(SyncE2EE.enabled(state.store)) }
    var pw by remember { mutableStateOf("") }

    SheetFrame("端到端同步加密", onDismiss) {
        NoteCard("PBKDF2-HMAC-SHA256 + AES-256-GCM。开启后整库备份在离开设备前加密，" +
            "WebDAV / 自托管目标只看到密文。口令保存在使用者自有凭证库，不写日志、不上传。")
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Switch(checked = on, onCheckedChange = { on = it })
            Spacer(Modifier.width(8.dp))
            Text("启用端到端加密", fontSize = 12.sp)
        }
        Spacer(Modifier.height(10.dp))
        LabelField("加密口令（留空表示沿用已保存口令）", pw, { pw = it })
        Button(onClick = {
            SyncE2EE.setEnabled(state.store, vault, on,
                pw.takeIf { it.isNotBlank() }?.toCharArray())
            pw = ""
            state.message = if (on) "端到端加密已启用" else "端到端加密已关闭"
        }, modifier = Modifier.fillMaxWidth()) { Text("保存设置", fontSize = 12.sp) }
    }
}

/** 本机 / 自托管模型端点：不内置权重，启用后覆盖所有 AI 调用。 */
@Composable
fun LocalModelSheet(state: ReaderState, onDismiss: () -> Unit) {
    var cfg by remember { mutableStateOf(LocalModelBridge.load(state.store)) }
    SheetFrame("本机 / 自托管模型", onDismiss) {
        NoteCard("不内置任何模型权重或推理运行时。填本机推理服务地址（如 localhost 端口）" +
            "即可把摘要 / 翻译 / 人物图谱 / 问答全部走本地；权重路径仅作为请求参数传给端点。")
        LabelField("推理端点", cfg.endpoint, { cfg = cfg.copy(endpoint = it) })
        LabelField("模型名", cfg.modelName, { cfg = cfg.copy(modelName = it) })
        LabelField("权重路径（可选）", cfg.modelPath, { cfg = cfg.copy(modelPath = it) })
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Switch(checked = cfg.enabled, onCheckedChange = { cfg = cfg.copy(enabled = it) })
            Spacer(Modifier.width(8.dp))
            Text("启用本机端点", fontSize = 12.sp)
        }
        Spacer(Modifier.height(10.dp))
        Button(onClick = {
            LocalModelBridge.save(state.store, cfg); state.message = "模型端点已保存"
        }, modifier = Modifier.fillMaxWidth()) { Text("保存", fontSize = 12.sp) }
    }
}

/** 书源评分与使用者自建订阅：全部本地，不预置任何地址、不联网推荐。 */
@Composable
fun MarketSheet(state: ReaderState, onDismiss: () -> Unit) {
    var tick by remember { mutableStateOf(0) }
    val subs = remember(tick) { SourceMarket.subscriptions(state.store) }
    val ratings = remember(tick) { SourceMarket.ratings(state.store) }
    var url by remember { mutableStateOf("") }

    SheetFrame("书源评分与订阅", onDismiss) {
        NoteCard("评分只用于本机排序；此处评分订阅全部由你手动添加，应用不预置、不推荐、" +
            "不内置任何社区榜单。点击星级循环 0–5 分。")
        LabelField("新增订阅地址（https / legado://）", url, { url = it })
        Button(onClick = {
            if (url.isNotBlank()) { SourceMarket.addSubscription(state.store, url); url = ""; tick++ }
        }, modifier = Modifier.fillMaxWidth()) { Text("添加订阅", fontSize = 12.sp) }
        Spacer(Modifier.height(10.dp))
        Text("已保存订阅 ${subs.size} 条", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        subs.forEach { s ->
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(s.take(60), fontSize = 10.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { SourceMarket.removeSubscription(state.store, s); tick++ }) {
                    Text("删除", fontSize = 10.sp, color = MaterialTheme.colorScheme.error)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("本机评分（${state.sources.size} 个源）", fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold)
        state.sources.take(40).forEach { s ->
            val r = ratings[s.id] ?: 0
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(s.name.take(18), fontSize = 11.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    SourceMarket.rate(state.store, s.id, (r + 1) % 6); tick++
                }) { Text("★".repeat(r) + "☆".repeat(5 - r), fontSize = 11.sp) }
            }
        }
    }
}

/** 自定义主题色板导入 / 导出（本地，不预置在线主题市场）。 */
@Composable
fun ThemeIoSheet(state: ReaderState, onChanged: () -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var msg by remember { mutableStateOf("") }
    val exportOut = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        try {
            ctx.contentResolver.openOutputStream(uri)?.use {
                it.write(state.store.raw("theme_custom.json").toString().toByteArray(Charsets.UTF_8))
            }
            msg = "色板已导出"
        } catch (e: Exception) { msg = "导出失败" }
    }
    val importIn = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        val text = try {
            ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
        } catch (e: Exception) { null }
        if (text != null) {
            try {
                val o = JSONObject(text)
                listOf("primary", "background", "surface", "ink").forEach {
                    if (!o.has(it)) throw IllegalArgumentException("缺少 $it")
                }
                state.store.saveRaw("theme_custom.json", o)
                ThemeStore.invalidate()
                ThemeStore.save(state.store, "custom")
                onChanged()
                msg = "色板已导入并应用"
            } catch (e: Exception) { msg = "色板格式不正确：${e.message}" }
        }
    }
    SheetFrame("主题色板", onDismiss) {
        NoteCard("四套内置主题 + 使用者自定义配色。色板以 JSON 导入导出，" +
            "不预置在线主题市场、不下载任何第三方美术资产。")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { exportOut.launch("yandu-theme.json") }) {
                Text("导出", fontSize = 12.sp)
            }
            Button(onClick = { importIn.launch(arrayOf("application/json", "*/*")) }) {
                Text("导入并应用", fontSize = 12.sp)
            }
        }
        if (msg.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(msg, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** 完整免责 + 撤销确认（撤销后重启需重新确认）。 */
@Composable
fun DisclaimerSheet(state: ReaderState, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text("合规与免责", style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            ComplianceBanner(compact = true)
            Spacer(Modifier.height(10.dp))
            DisclaimerBlock()
            Spacer(Modifier.height(10.dp))
            TextButton(onClick = {
                Compliance.accept(state.store, false)
                state.message = "已撤销确认，下次启动需重新阅读并确认"
                onDismiss()
            }) {
                Text("撤销确认（下次启动重新确认）", fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
