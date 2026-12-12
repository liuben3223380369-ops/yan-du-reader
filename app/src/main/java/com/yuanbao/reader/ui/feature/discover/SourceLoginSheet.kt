@file:OptIn(ExperimentalMaterial3Api::class)

package com.yuanbao.reader.ui

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.yuanbao.reader.model.BookSource
import com.yuanbao.reader.source.DomainCookieJar
import com.yuanbao.reader.source.SourceLogin

/**
 * 书源登录页（v5.2）：把订阅的 loginUrl / loginUi / loginCheckJs 从「只存着」
 * 变成可操作入口。使用者自己在 WebView 里登录，完成后把站点写回的会话保存下来。
 *
 * 应用不自动填表、不识别验证码、不抓取或生成账号；会话按域隔离，仅延续站点自己的 Cookie。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SourceLoginSheet(
    source: BookSource,
    jar: DomainCookieJar,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit
) {
    val url = remember(source.id) { SourceLogin.entry(source) }
    var status by remember(source.id) {
        mutableStateOf(SourceLogin.describe(source, jar))
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(0.9f)
                .navigationBarsPadding().padding(horizontal = 16.dp)
        ) {
            Text("${source.name} · 会话登录", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text("地址由你导入的源给出。在下面页面自行完成登录，再点「保存会话」。" +
                "应用不代填账号、不识别验证码。",
                fontSize = 11.sp, lineHeight = 16.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Text(status, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(8.dp))

            AndroidView(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        webViewClient = WebViewClient()
                        try {
                            val host = SourceLogin.hostOf(url)
                            val saved = jar.headerFor(host)
                            if (saved.isNotBlank()) {
                                val cm = android.webkit.CookieManager.getInstance()
                                saved.split(";").forEach { cm.setCookie(url, it.trim()) }
                                cm.flush()
                            }
                        } catch (e: Throwable) { }
                        loadUrl(url)
                    }
                }
            )

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val n = SourceLogin.syncCookies(url, jar)
                    status = SourceLogin.describe(source, jar)
                    onMessage(if (n > 0) "已保存 $n 项会话 Cookie" else "该页面没有写回会话 Cookie")
                }, modifier = Modifier.weight(1f)) { Text("保存会话", fontSize = 12.sp) }
                OutlinedButton(onClick = {
                    status = if (SourceLogin.isLoggedIn(source, "", jar))
                        "登录态检查：已登录" else "登录态检查：未登录或未保存会话"
                }, modifier = Modifier.weight(1f)) { Text("检查登录态", fontSize = 12.sp) }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}
