package com.yuanbao.reader.core

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope

/** 明确区分 IO / CPU / 主线程，避免界面里随手 Dispatchers.Main 做重活。 */
data class AppDispatchers(
    val io: CoroutineDispatcher = Dispatchers.IO,
    val cpu: CoroutineDispatcher = Dispatchers.Default,
    val main: CoroutineDispatcher = Dispatchers.Main.immediate
) {
    /** 应用级长生命周期作用域：子任务失败不取消兄弟任务。 */
    val appScope = CoroutineScope(SupervisorJob() + io)
}
