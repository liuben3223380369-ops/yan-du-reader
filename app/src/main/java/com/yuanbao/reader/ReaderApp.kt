package com.yuanbao.reader

import android.app.Application
import com.yuanbao.reader.core.AppContainer
import com.yuanbao.reader.source.JsSandbox

/** 应用入口：创建唯一依赖容器，并把使用者自有凭证与外部浏览器能力注入沙箱。 */
class ReaderApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        JsSandbox.configure(this, container.vault, container::openExternal, container.cookieJar)
    }
}
