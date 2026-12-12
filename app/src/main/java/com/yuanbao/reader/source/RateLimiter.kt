package com.yuanbao.reader.source

import com.yuanbao.reader.model.BookSource
import kotlinx.coroutines.delay
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore

/**
 * 同源并发限流（v5.2）：把订阅里的 `concurrentRate` 真正用起来。
 *
 * 快照里 14 个源带这个字段（值为 "3" / "5"），此前解析成字符串存下却从不参与运行。
 * 语义取「该源允许的最大在途请求数」：搜索、目录、正文、预取共用同一套许可。
 *
 * 关键约束：**不能阻塞式获取许可**。之前 324 个协程用阻塞 `acquire()` 导致取消失效、
 * 搜索无法停止；这里用 `tryAcquire()` + 可取消的 `delay(20)` 轮询，协程取消立即退出。
 * 退出（含异常 / 取消）一律 `release()`，许可不会泄漏。
 */
class RateLimiter {

    private val permits = ConcurrentHashMap<String, Semaphore>()

    private fun limitOf(s: BookSource): Int =
        s.concurrentRate.trim().toIntOrNull()?.coerceIn(1, 32) ?: 0

    /** 返回该源当前生效的并发上限，0 表示不限（供诊断展示）。 */
    fun limitFor(s: BookSource): Int = limitOf(s)

    suspend fun <T> withPermit(s: BookSource, block: suspend () -> T): T {
        val n = limitOf(s)
        if (n <= 0) return block()
        val sem = permits.getOrPut(s.id) { Semaphore(n) }
        while (!sem.tryAcquire()) delay(20)
        try {
            return block()
        } finally {
            sem.release()
        }
    }
}
