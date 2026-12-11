package com.yuanbao.reader.core

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.yuanbao.reader.model.ReadConfig
import com.yuanbao.reader.store.Store
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicReference

/**
 * 阅读配置写入器：拖动滑杆时内存态立即生效（界面零延迟），
 * 磁盘写入合并到 200ms 静默期，离开页面时强制 flush。
 *
 * v3.0：`target()` 返回 null 写全局默认，返回 bookId 写「仅本书」覆盖。
 * 目标通过 AtomicReference 读取，切换写入目标时 writer 不需要重建，
 * 避免旧 writer 的 pending 值被 flush 到错误目标。
 */
@Composable
fun rememberConfigWriter(
    store: Store,
    target: () -> String? = { null }
): (ReadConfig) -> Unit {
    val scope = rememberCoroutineScope()
    val pending = remember { AtomicReference<Pair<String?, ReadConfig>?>(null) }
    val jobRef = remember { AtomicReference<Job?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            pending.getAndSet(null)?.let { (t, cfg) ->
                safeRun("ConfigFlush") {
                    if (t == null) store.saveReadConfig(cfg)
                    else store.saveBookConfig(t, cfg)
                }
            }
        }
    }

    val writer: (ReadConfig) -> Unit = { cfg ->
        val t = target()
        pending.set(t to cfg)
        jobRef.get()?.cancel()
        jobRef.set(scope.launch {
            delay(200)
            pending.getAndSet(null)?.let { (targetId, value) ->
                safeRun("ConfigSave") {
                    if (targetId == null) store.saveReadConfig(value)
                    else store.saveBookConfig(targetId, value)
                }
            }
        })
    }
    return remember(store) { writer }
}
