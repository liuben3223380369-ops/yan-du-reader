@file:OptIn(ExperimentalMaterial3Api::class)

package com.yuanbao.reader.ui

import android.app.Activity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuanbao.reader.store.Store
import org.json.JSONObject

/**
 * 合规呈现层：只负责把「只能用于你有权限的内容」与免责声明以**醒目红色**展示，
 * 不参与、也不削减任何技术能力。功能全部按中性通用组件实现，适用对象由使用者决定。
 * v4.8.1：事实性描述与实现对齐——内置目录 / 订阅快捷只是地址，点击才联网；
 * 「仅限有权内容」「不得规避技术措施」「责任自担」等限制与免责条款不作任何改动。
 */
object Compliance {

    const val KEY = "compliance.json"

    /** 短警示：所有涉及外部内容的入口顶部常驻。 */
    const val SHORT =
        "本应用一切联网、解析、下载、朗读与同步能力，仅可用于你本人拥有合法访问权的" +
            "内容（自有文件、公共领域作品、已获授权的资源、你自建的服务）。" +
            "请勿用于未授权作品。因使用方式产生的全部责任由使用者自行承担。"

    /** 完整免责：关于页与首启确认里逐条列出。 */
    const val FULL = """
1. 适用对象
砚读是一款本地优先的通用阅读器与格式/协议解析工具。应用不打包任何书籍正文、书源规则内容、账号凭证或版权内容。
为便于使用，应用内置少量公开目录地址（全球公共领域 / 开放获取图书馆目录）以及一处可选的书源订阅快捷地址；它们只是地址，不含任何书籍或规则内容，仅在你主动点击后才会联网下载，你可以随时改成自己的地址或删除。

2. 使用限制（重要）
你只能将本应用的联网搜索、链接导入、规则解析、文本下载、格式转换、朗读、同步、AI 与 OCR 等能力，用于你本人拥有合法访问权的内容，包括但不限于：你自己创作或持有的文件、公共领域作品、开放获取资源、已获权利人明确授权的内容、以及你自己搭建并有权访问的服务。
你不得将其用于获取、解析、传播、复制任何你未获授权的作品，也不得用于规避权利人为保护作品设置的技术措施。

3. 工具定位
应用提供的规则求值器、HTTP 客户端、按域会话 Cookie 容器、自有凭证库、AES/MD5/Base64 等密码学原语、隐藏 WebView 渲染、OCR/AI/TTS 接口均为中性通用技术组件，不针对任何特定站点，不包含任何站点专用破解逻辑、密钥、签名算法或验证码识别能力。会话 Cookie 只来自站点响应写回，按域保存且可一键清除；不预置账号、不自动登录、不填表、不绕过登录。内置的目录与订阅快捷只提供入口，不附带任何站点专用逻辑。是否合规取决于你导入的内容、配置的地址与你的使用方式。

4. 内容来源
书籍正文、书源规则内容、账号凭证、AI/TTS/OCR 端点、模型权重与同步凭据全部由你自行导入或填写。内置的公开目录地址与可选订阅快捷只是入口，不构成任何内容提供或推荐；应用不校验其权利状态，也不对其可用性、合法性、准确性作任何担保。第三方书源可能随站点改版失效，其自带的「已验证」标记不代表砚读或任何权利人认可。

5. 责任与免责
你确认：你已阅读并理解上述限制，将自行判断并确保每次使用均符合你所在司法辖区的法律法规、服务条款与权利人的授权范围。因导入内容、配置地址、账号凭证或使用方式所引起的任何纠纷、损失、索赔、行政或刑事责任，均由你自行承担，与应用的开发者、分发者及贡献者无关。
应用按「现状」提供，不附带任何明示或默示担保；在法律允许的最大范围内，开发者不对任何间接、附带、特殊或后果性损失承担责任。

6. 数据与隐私
所有书架、进度、笔记、凭证、备份均保存在你的设备本地或你自行配置的同步目标上。凭证经 Android Keystore 加密存储。除你主动点击内置目录 / 订阅快捷所发起的连接外，应用不向任何未由你指定的地址上传数据。卸载应用或清除数据即可删除本地记录。

7. 生效
首次启动必须主动勾选确认方可进入。你可在「我的 → 关于与诊断 → 合规与免责」随时重新阅读、撤销确认并重新确认。
"""

    fun accepted(store: Store): Boolean =
        store.raw(KEY).optBoolean("accepted", false)

    fun accept(store: Store, on: Boolean = true) {
        val o = store.raw(KEY)
        o.put("accepted", on)
        o.put("ts", System.currentTimeMillis())
        o.put("version", 5)
        store.saveRaw(KEY, o)
    }
}

/**
 * 红色合规提示。
 *
 * v4.1：首启门用完整大卡片（compact=false，一生只见一次）；
 * 其余所有页面用 **一行精简红字**（compact=true），点一下才展开全文。
 * 用户反馈「警告信息内置过多影响体验」——警示仍在、仍标红、仍可随时查全文，
 * 但不再每个页面糊一整块。
 */
@Composable
fun ComplianceBanner(
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    var showFull by remember { mutableStateOf(false) }
    if (showFull) {
        AlertDialog(
            onDismissRequest = { showFull = false },
            confirmButton = { TextButton(onClick = { showFull = false }) { Text("我知道了") } },
            title = { Text("合规与免责声明", color = MaterialTheme.colorScheme.error) },
            text = {
                Box(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Text(Compliance.FULL.trim(), fontSize = 11.sp, lineHeight = 18.sp)
                }
            }
        )
    }
    Card(
        modifier = modifier.fillMaxWidth()
            .then(if (compact) Modifier.clickable { showFull = true } else Modifier),
        colors = CardDefaults.cardColors(
            containerColor = if (compact) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.errorContainer
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = if (compact) 0.5f else 1f))
    ) {
        if (compact) {
            Row(
                Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("⚠", color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                Spacer(Modifier.width(7.dp))
                Text(
                    "仅限你有权使用的内容",
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    modifier = Modifier.weight(1f)
                )
                Text("查看声明 ›", color = MaterialTheme.colorScheme.error, fontSize = 10.sp)
            }
        } else {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
                Text("⚠", color = MaterialTheme.colorScheme.error, fontSize = 16.sp)
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(
                        "仅限你有权使用的内容",
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    Text(
                        Compliance.SHORT,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        fontSize = 11.sp,
                        lineHeight = 17.sp
                    )
                }
            }
        }
    }
}

/** 关于页里的完整免责全文，红色标题 + 可滚动条款。 */
@Composable
fun DisclaimerBlock(modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
        )
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(
                "⚠ 合规与免责声明（请完整阅读）",
                color = MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
            Spacer(Modifier.height(8.dp))
            Text(
                Compliance.FULL.trim(),
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 11.sp,
                lineHeight = 18.sp,
                modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())
            )
        }
    }
}

/**
 * 首启强制确认门：未确认时整个应用只显示这一屏，不能点掉、不能跳过。
 * 这是「标红说明」的落点，不是功能开关 —— 确认后所有技术能力全部可用。
 */
@Composable
fun ComplianceGate(store: Store, onAccepted: () -> Unit) {
    val ctx = LocalContext.current
    var checked by remember { mutableStateOf(false) }
    var showFull by remember { mutableStateOf(false) }

    if (showFull) {
        AlertDialog(
            onDismissRequest = { showFull = false },
            confirmButton = { TextButton(onClick = { showFull = false }) { Text("返回") } },
            title = { Text("合规与免责声明", color = MaterialTheme.colorScheme.error) },
            text = {
                Box(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Text(Compliance.FULL.trim(), fontSize = 11.sp, lineHeight = 18.sp)
                }
            }
        )
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize()
                .systemBarsPadding()
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Spacer(Modifier.height(12.dp))
            Text(
                "⚠ 使用前的必要确认",
                color = MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp
            )
            ComplianceBanner()
            Text(
                "砚读是通用阅读与格式解析工具，不打包任何书籍正文、书源规则内容或账号凭证；" +
                    "内置的公开目录与订阅快捷只是地址，点一下才会联网。" +
                    "下面这条限制适用于应用内的全部功能：",
                fontSize = 12.sp, lineHeight = 19.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer
                )
            ) {
                Text(
                    "一切联网、解析、下载、朗读与同步能力，仅可用于你本人拥有合法访问权的内容。" +
                        "不得用于未授权作品，不得规避权利人的技术措施。",
                    modifier = Modifier.padding(14.dp),
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp, lineHeight = 21.sp
                )
            }
            TextButton(onClick = { showFull = true }) {
                Text("阅读完整免责声明（7 条）", color = MaterialTheme.colorScheme.error,
                    fontSize = 12.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = checked, onCheckedChange = { checked = it })
                Text(
                    "我已完整阅读并同意上述限制与免责声明，确认只会将本应用用于我有权使用的内容",
                    fontSize = 12.sp, lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Button(
                enabled = checked,
                onClick = { Compliance.accept(store); onAccepted() },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error
                )
            ) { Text("确认并进入砚读") }
            TextButton(onClick = {
                (ctx as? Activity)?.finish()
            }) { Text("不同意并退出", fontSize = 12.sp) }
            Text(
                "随时可在「我的 → 关于与诊断 → 合规与免责」重新阅读或撤销确认。",
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
