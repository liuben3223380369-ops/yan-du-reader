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
import com.yuanbao.reader.source.SourceLogin

/**
 * 书源显示与管理（v4.1 新增）。
 *
 * 用户反馈「不支持书源显示 / 不支持一键删除失效书源」：之前分类页只有一个数字，
 * 清理要绕到体检页且只能「禁用」不能删。这里补齐：
 * · 完整列表：名称 / 分组 / 域名 / 启用状态 / 健康度 / 搜索地址
 * · 单行开关、单行删除、多选批量删除 / 启用 / 禁用
 * · 一键删除失效源（health<=0，体检写回的结果），带二次确认与条数预览
 * · 名称 / 分组 / 域名即时过滤，324 个源也不卡（LazyColumn）
 */
@Composable
fun SourceListSheet(
    state: ReaderState,
    onProbe: () -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirmDead by remember { mutableStateOf(false) }
    var confirmBatch by remember { mutableStateOf(false) }

    val all = state.sources
    val deadIds = remember(all) { all.filter { it.health <= 0 }.map { it.id }.toSet() }
    val enabledCount = all.count { it.enabled }
    val shown = remember(all, query) {
        val q = query.trim().lowercase()
        if (q.isBlank()) all
        else all.filter {
            it.name.lowercase().contains(q) || it.group.lowercase().contains(q) ||
                it.baseUrl.lowercase().contains(q) || it.searchUrl.lowercase().contains(q)
        }
    }

    if (confirmDead) {
        AlertDialog(
            onDismissRequest = { confirmDead = false },
            title = { Text("删除失效书源") },
            text = {
                Text("将永久删除 ${deadIds.size} 个健康度为 0 的书源（体检判定四级全败）。\n" +
                    "此操作不可撤销，但不会动书架里的书与阅读进度。")
            },
            confirmButton = {
                TextButton(onClick = {
                    state.deleteSources(deadIds)
                    selected = emptySet()
                    confirmDead = false
                }) { Text("确认删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDead = false }) { Text("取消") } }
        )
    }
    if (confirmBatch) {
        AlertDialog(
            onDismissRequest = { confirmBatch = false },
            title = { Text("删除选中书源") },
            text = { Text("将永久删除选中的 ${selected.size} 个书源，不可撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    state.deleteSources(selected)
                    selected = emptySet()
                    confirmBatch = false
                }) { Text("确认删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmBatch = false }) { Text("取消") } }
        )
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(0.88f)
                .navigationBarsPadding().padding(horizontal = 18.dp)
        ) {
            Text("书源管理", style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Spacer(Modifier.height(8.dp))

            Text(
                "共 ${all.size} 个 · 启用 $enabledCount · 失效 ${deadIds.size} · " +
                    "需会话 ${all.count { SourceLogin.needsLogin(it) }} · 当前显示 ${shown.size}",
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))

            OutlinedTextField(
                value = query, onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("按名称 / 分组 / 域名过滤", fontSize = 11.sp) },
                textStyle = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(
                    onClick = { if (deadIds.isNotEmpty()) confirmDead = true },
                    enabled = deadIds.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    )
                ) { Text("一键删除失效", fontSize = 11.sp) }
                TextButton(onClick = { onProbe(); }) { Text("书源体检", fontSize = 11.sp) }
                TextButton(onClick = {
                    state.setAllSourcesEnabled(enabledCount < all.size)
                }) { Text(if (enabledCount < all.size) "全部启用" else "全部禁用", fontSize = 11.sp) }
            }
            Spacer(Modifier.height(6.dp))

            if (selected.isNotEmpty()) {
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    )
                ) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("已选 ${selected.size} 个", fontSize = 11.sp,
                            modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            state.setSourcesEnabled(selected, true)
                            selected = emptySet()
                        }) { Text("启用", fontSize = 11.sp) }
                        TextButton(onClick = {
                            state.setSourcesEnabled(selected, false)
                            selected = emptySet()
                        }) { Text("禁用", fontSize = 11.sp) }
                        TextButton(onClick = { confirmBatch = true }) {
                            Text("删除", fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
            }

            if (shown.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        if (all.isEmpty()) "还没有书源，点「导入书源」添加"
                        else "没有匹配「$query」的书源",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(shown, key = { it.id }) { s ->
                        val checked = s.id in selected
                        Card(
                            Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(
                                containerColor = if (checked)
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            )
                        ) {
                            Row(
                                Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { on ->
                                        selected = if (on) selected + s.id else selected - s.id
                                    },
                                    modifier = Modifier.size(28.dp)
                                )
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(s.name, fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f, fill = false))
                                        Spacer(Modifier.width(6.dp))
                                        val badge = when {
                                            s.health <= 0 -> "失效" to MaterialTheme.colorScheme.error
                                            s.health < 60 -> "欠佳 ${s.health}" to MaterialTheme.colorScheme.tertiary
                                            s.health >= 100 -> "未体检" to MaterialTheme.colorScheme.onSurfaceVariant
                                            else -> "${s.health} 分" to MaterialTheme.colorScheme.primary
                                        }
                                        Text(badge.first, fontSize = 9.sp, color = badge.second)
                                    }
                                    Text(
                                        "${s.group.ifBlank { "默认" }} · " +
                                            s.baseUrl.removePrefix("https://").removePrefix("http://")
                                                .substringBefore("/").take(38).ifBlank { "无根地址" },
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (s.searchUrl.isBlank()) {
                                        Text("无搜索地址（仅发现页可用）", fontSize = 9.sp,
                                            color = MaterialTheme.colorScheme.error)
                                    }
                                }
                                Switch(
                                    checked = s.enabled,
                                    onCheckedChange = { state.setSourceEnabled(s.id, it) },
                                    modifier = Modifier.size(40.dp)
                                )
                                if (SourceLogin.needsLogin(s)) {
                                    TextButton(onClick = {
                                        state.loginSourceId = s.id
                                        onDismiss()
                                    }) { Text("登录", fontSize = 10.sp) }
                                }
                                TextButton(onClick = {
                                    state.deleteSources(setOf(s.id))
                                    selected = selected - s.id
                                }) {
                                    Text("删", fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            TextButton(onClick = onDismiss, Modifier.fillMaxWidth()) {
                Text("关闭", fontSize = 12.sp)
            }
        }
    }
}
