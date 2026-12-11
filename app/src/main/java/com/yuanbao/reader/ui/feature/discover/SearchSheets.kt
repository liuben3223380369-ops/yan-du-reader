@file:OptIn(ExperimentalMaterial3Api::class)

package com.yuanbao.reader.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuanbao.reader.source.DiagRow
import com.yuanbao.reader.source.SearchConfig

private val STATE_COLOR = mapOf(
    "OK" to "命中", "CACHE" to "缓存", "EMPTY" to "筛选后为空", "RULE" to "规则未命中",
    "HTTP" to "请求失败", "TIMEOUT" to "超时", "URL" to "URL 构造失败",
    "SKIPPED" to "降权跳过", "RULE_ERR" to "规则错误（非网络）"
)

private fun stateLabel(s: String) = STATE_COLOR[s] ?: s

/** 逐源诊断：回答「278 个源 0 命中到底是哪一个环节断的」。 */
@Composable
fun SearchDiagSheet(rows: List<DiagRow>, onDismiss: () -> Unit) {
    val grouped = remember(rows) { rows.groupBy { it.state } }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(0.88f)
                .navigationBarsPadding().padding(horizontal = 18.dp)
        ) {
            Text("搜索诊断", style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold)
            Text("本次搜索的逐源记录（含隐藏浏览器渲染、规则求值结果）",
                fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            ComplianceBanner(compact = true)
            Spacer(Modifier.height(6.dp))
            Text("区分：「书源体检」是单独对全部源跑连通 → 搜索 → 目录 → 正文四级探测；" +
                "「搜索诊断」只记录刚才这一次搜索里每个源发生什么。",
                fontSize = 10.sp, lineHeight = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            if (rows.isEmpty()) {
                Text("先搜一次，这里会列出每个源：命中 / 规则未命中 / 请求失败 / 超时 / 被筛选。",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    grouped.keys.sortedBy { it }.forEach { k ->
                        AssistChip(
                            onClick = { },
                            label = { Text("${stateLabel(k)} ${grouped[k]!!.size}", fontSize = 10.sp) },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = if (k == "OK" || k == "CACHE")
                                    MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.errorContainer
                            )
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    items(rows, key = { it.sourceId + it.costMs }) { r ->
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = if (r.state == "OK" || r.state == "CACHE")
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                            )
                        ) {
                            Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(r.name, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    Text(r.detail, fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(stateLabel(r.state), fontSize = 9.sp,
                                    color = if (r.state == "OK" || r.state == "CACHE")
                                        MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.error)
                                Spacer(Modifier.width(6.dp))
                                Text("${r.costMs}ms", fontSize = 9.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("提示：「规则错误」是本地正则/选择器语法异常，不是网络问题；「规则未命中」多为站点改版或规则方言不兼容；" +
                "「请求失败」多为需要登录态 / Cookie 或 JS 渲染页（可开隐藏浏览器）；「超时」可调大单源超时。",
                fontSize = 10.sp, lineHeight = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onDismiss, Modifier.fillMaxWidth()) { Text("关闭", fontSize = 12.sp) }
        }
    }
}

/**
 * 搜索设置：对齐 Legado `AppConfig.threadCount` 与 hehecat `timeout / concurrentCount / searchSize`。
 * 全部即时生效，不重启、不写死。
 */
@Composable
fun SearchSettingsSheet(config: SearchConfig, onChange: (SearchConfig) -> Unit, onDismiss: () -> Unit) {
    var conc by remember { mutableStateOf(config.concurrency.toString()) }
    var secs by remember { mutableStateOf((config.sourceTimeoutMs / 1000).toString()) }
    var win by remember { mutableStateOf(config.windowSize.toString()) }
    var exact by remember { mutableStateOf(config.exact) }
    var webView by remember { mutableStateOf(config.allowWebView) }

    fun commit() {
        val c = conc.toIntOrNull()?.coerceIn(1, 128) ?: config.concurrency
        val t = secs.toIntOrNull()?.coerceIn(3, 120) ?: (config.sourceTimeoutMs / 1000).toInt()
        val w = win.toIntOrNull()?.coerceIn(1, 200) ?: config.windowSize
        onChange(SearchConfig(
            concurrency = c, sourceTimeoutMs = t * 1000L,
            windowSize = w, offset = 0, exact = exact, allowWebView = webView
        ))
    }

    ModalBottomSheet(onDismissRequest = { commit(); onDismiss() }) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 10.dp)
                .heightIn(min = 320.dp)
        ) {
            Text("搜索设置", style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            ComplianceBanner(compact = true)
            Spacer(Modifier.height(12.dp))
            Text("参考公开实现：Legado 默认 32 并发 / 30s；hehecat 默认 24 并发 / 15s + 60s 端到端兜底。",
                fontSize = 11.sp, lineHeight = 16.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = conc, onValueChange = { conc = it },
                label = { Text("并发源数（1–128）", fontSize = 11.sp) },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = secs, onValueChange = { secs = it },
                label = { Text("单源超时秒数（3–120）", fontSize = 11.sp) },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = win, onValueChange = { win = it },
                label = { Text("每批源数（1–200，分批避免一次扫全网）", fontSize = 11.sp) },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("精确搜索", fontSize = 12.sp)
                    Text("只保留书名或作者与关键词归一化等值的结果", fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = exact, onCheckedChange = { exact = it })
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("隐藏浏览器渲染", fontSize = 12.sp)
                    Text("JS 动态页 / 空壳页自动用 WebView 取渲染后 DOM 再解析；" +
                        "不注入账号、不处理验证码、不绕过登录",
                        fontSize = 10.sp, lineHeight = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = webView, onCheckedChange = { webView = it })
            }
            Spacer(Modifier.height(14.dp))
            Button(onClick = { commit(); onDismiss() }, Modifier.fillMaxWidth()) {
                Text("应用", fontSize = 12.sp)
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
