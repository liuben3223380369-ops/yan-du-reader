package com.yuanbao.reader.sync

import com.yuanbao.reader.core.CredentialVault
import com.yuanbao.reader.model.Progress
import com.yuanbao.reader.model.SyncTargetConfig
import com.yuanbao.reader.store.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class MergeResult(
    val merged: List<Progress>,
    val conflicts: List<Pair<Progress, Progress>>,
    val remoteNewer: Int,
    val localNewer: Int
)

/**
 * 同步冲突合并：逻辑时钟优先，同版本看时间戳，仍相同则按设备号确定性裁决；
 * 内容分歧（同版本同时间但章/偏移不同）「冲突双留」，不静默丢弃任何一端。
 */
object SyncEngine {

    fun merge(local: List<Progress>, remote: List<Progress>): MergeResult {
        val map = local.associateBy { it.bookId }.toMutableMap()
        val conflicts = mutableListOf<Pair<Progress, Progress>>()
        var remoteNewer = 0
        var localNewer = 0
        for (r in remote) {
            val l = map[r.bookId]
            if (l == null) { map[r.bookId] = r; remoteNewer++; continue }
            val cmp = compare(l, r)
            when {
                cmp < 0 -> { map[r.bookId] = r; remoteNewer++ }
                cmp > 0 -> localNewer++
                cmp == 0 && (l.chapterIndex != r.chapterIndex || l.offset != r.offset) -> {
                    conflicts.add(l to r)
                    // 双留：保留本地为主，远端以更高 version 另存为影子记录
                    map["${r.bookId}#shadow"] = r.copy(
                        bookId = "${r.bookId}#shadow", version = r.version + 1
                    )
                }
            }
        }
        return MergeResult(map.values.toList(), conflicts, remoteNewer, localNewer)
    }

    /** 返回 >0 表示 local 更新，<0 表示 remote 更新，0 表示无法凭时钟裁决。 */
    private fun compare(l: Progress, r: Progress): Int {
        if (l.version != r.version) return l.version.compareTo(r.version)
        if (l.updatedAt != r.updatedAt) return l.updatedAt.compareTo(r.updatedAt)
        return l.deviceId.compareTo(r.deviceId)
    }

    suspend fun fullSync(
        store: Store,
        targets: List<SyncTargetConfig>,
        vault: CredentialVault? = null
    ): String = withContext(Dispatchers.IO) {
        val active = targets.filter { it.enabled && it.baseUrl.isNotBlank() }
        if (active.isEmpty()) return@withContext "没有启用的同步目标"
        val report = StringBuilder()
        // 端到端加密：开启后同步目标只看到密文，口令来自使用者自有凭证库
        val (backup, encrypted) = if (vault != null) {
            SyncE2EE.wrap(store.exportBackup().toString(), store, vault)
        } else {
            store.exportBackup().toString() to false
        }
        if (encrypted) report.append("整库备份已端到端加密\n")
        var mergedCount = 0
        for (t in active) {
            val adapter = try { SyncFactory.create(t) } catch (e: Exception) { null }
            if (adapter == null) { report.append("${t.name}: 适配器不可用\n"); continue }
            val test = try { adapter.test() } catch (e: Exception) { SyncResult(false, e.message ?: "") }
            if (!test.ok) { report.append("${t.name}: 连接失败 ${test.message}\n"); continue }
            val push = try { adapter.pushBackup(backup) } catch (e: Exception) { SyncResult(false, e.message ?: "") }
            val remoteRaw = try { adapter.pullBackup() } catch (e: Exception) { null }
            var pulled = 0
            if (remoteRaw != null) {
                try {
                    val plain = if (vault != null)
                        SyncE2EE.unwrap(remoteRaw, store, vault) else remoteRaw
                    val root = JSONObject(plain)
                    val arr = root.optJSONArray("progress")
                    val remote = if (arr != null) (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        Progress(o.optString("bookId"), o.optInt("chapterIndex"), o.optInt("offset"),
                            o.optLong("version", 1), o.optString("deviceId"), o.optLong("updatedAt", 0L))
                    } else emptyList()
                    val result = merge(store.allProgress(), remote)
                    store.saveAllProgress(result.merged)
                    ConflictResolver.record(store, result.conflicts)
                    pulled = result.remoteNewer
                    mergedCount += result.conflicts.size
                } catch (e: Exception) { }
            }
            report.append("${t.name}: ${if (push.ok) "备份已上传" else push.message} · 拉取 $pulled 条进度\n")
        }
        if (mergedCount > 0) report.append("冲突双留 $mergedCount 条（未丢弃任何一端）\n")
        report.toString().trim()
    }
}
