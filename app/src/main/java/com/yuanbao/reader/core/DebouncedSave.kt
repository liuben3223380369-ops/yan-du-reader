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
 * 之前每次 onValueChange 都同步写一次 JSON 文件，是字号滑杆掉帧的主因。
 */
@Composable
fun rememberConfigWriter(store: Store): (ReadConfig) -> Unit {
    val scope = rememberCoroutineScope()
    val pending = remember { AtomicReference<ReadConfig?>(null) }
    var jobRef: java.util.concurrent.atomic.AtomicReference<Job?> =
        remember { java.util.concurrent.atomic.AtomicReference(null) }

    DisposableEffect(Unit) {
        onDispose {
            pending.getAndSet(null)?.let { safeRun("ConfigFlush") { store.saveReadConfig(it) } }
        }
    }

    val writer: (ReadConfig) -> Unit = { cfg ->
        pending.set(cfg)
        jobRef.get()?.cancel()
        jobRef.set(scope.launch {
            delay(200)
            pending.getAndSet(null)?.let {
                safeRun("ConfigSave") { store.saveReadConfig(it) }
            }
        })
    }
    return remember(store) { writer }
}
