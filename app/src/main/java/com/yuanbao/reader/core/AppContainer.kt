package com.yuanbao.reader.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.yuanbao.reader.cache.CacheManager
import com.yuanbao.reader.source.SourceCompat
import com.yuanbao.reader.source.DefaultSources
import com.yuanbao.reader.source.DomainCookieJar
import com.yuanbao.reader.source.HiddenWebView
import com.yuanbao.reader.source.SourceEngine
import com.yuanbao.reader.store.Store

/**
 * 应用级单一依赖容器。
 *
 * v4.0：新增 CredentialVault（使用者自有凭证）与外部浏览器打开器，
 * 统一注入给规则引擎与 JS 沙箱；界面只拿引用，不负责构造。
 */
class AppContainer(ctx: Context) {
    val appContext: Context = ctx.applicationContext
    val store = Store(appContext)
    val vault = CredentialVault(appContext)
    /** v4.5：站点响应写回的会话 Cookie，按域隔离，可一键清除；账号由使用者自行配置。 */
    val cookieJar = DomainCookieJar(store)
    val engine = SourceEngine(store).also {
        it.vault = vault
        it.appContext = appContext   // 隐藏 WebView 渲染通道
        it.attachCookieJar(cookieJar)
    }
    val cache = CacheManager(appContext)
    val dispatchers = AppDispatchers()

    init {
        SourceCompat.vault = vault
        // 会话 Cookie 同步给隐藏 WebView：只延续站点自己写回的会话，不注入账号、不自动登录。
        HiddenWebView.sessionCookieProvider = { host -> cookieJar.headerFor(host) }
        // 完整版本：装完即可搜。首次启动把使用者提供的订阅快照写入本机，幂等、可一键清空。
        DefaultSources.ensure(appContext, store)
    }

    /** 打开系统浏览器由使用者自行登录；应用不自动填表、不抓取会话、不识别验证码。 */
    fun openExternal(url: String): Boolean = try {
        if (!url.startsWith("http://") && !url.startsWith("https://")) false
        else {
            val i = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(i)
            true
        }
    } catch (e: Exception) { false }
}
