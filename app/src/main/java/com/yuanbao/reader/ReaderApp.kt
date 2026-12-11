package com.yuanbao.reader

import android.app.Application
import com.yuanbao.reader.core.AppContainer

/** 应用入口：只负责创建唯一依赖容器，界面不自行 new 任何 repository / cache。 */
class ReaderApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
