package com.yuanbao.reader.core

import android.content.Context
import com.yuanbao.reader.cache.CacheManager
import com.yuanbao.reader.source.SourceEngine
import com.yuanbao.reader.store.Store

/**
 * 应用级单一依赖容器。
 *
 * 之前各 Screen 自己 new CacheManager / 直接持有 Store，导致同一份缓存被重复创建、
 * 生命周期分散。现在全部由 Application 持有，界面只拿引用，不负责构造。
 */
class AppContainer(ctx: Context) {
    val appContext: Context = ctx.applicationContext
    val store = Store(appContext)
    val engine = SourceEngine(store)
    val cache = CacheManager(appContext)
    val dispatchers = AppDispatchers()
}
