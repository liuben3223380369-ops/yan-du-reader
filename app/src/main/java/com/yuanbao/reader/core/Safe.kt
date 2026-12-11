package com.yuanbao.reader.core

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 统一错误边界。
 * 之前散落着空的 catch {} 与直接吞异常的代码，坏数据会静默生效；
 * 现在所有可失败路径都必须显式给出兜底值或错误回调，且统一打点。
 */
inline fun <T> safe(tag: String, fallback: T, block: () -> T): T = try {
    block()
} catch (e: Throwable) {
    Log.w("YanDu/$tag", e.message ?: e.javaClass.simpleName)
    fallback
}

inline fun safeRun(tag: String, block: () -> Unit) {
    try {
        block()
    } catch (e: Throwable) {
        Log.w("YanDu/$tag", e.message ?: e.javaClass.simpleName)
    }
}

/** 界面协程统一入口：异常不会冒泡成崩溃，也不会静默无痕。 */
fun CoroutineScope.safeLaunch(
    tag: String,
    onError: (Throwable) -> Unit = {},
    block: suspend () -> Unit
) = launch {
    try {
        block()
    } catch (e: Throwable) {
        Log.w("YanDu/$tag", e.message ?: e.javaClass.simpleName)
        onError(e)
    }
}
