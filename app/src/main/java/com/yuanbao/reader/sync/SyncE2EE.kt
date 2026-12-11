package com.yuanbao.reader.sync

import com.yuanbao.reader.core.BackupCrypto
import com.yuanbao.reader.core.CredentialVault
import com.yuanbao.reader.store.Store
import org.json.JSONObject

/**
 * 同步端到端加密（中性通用组件）。
 *
 * 开启后整库备份在离开设备前用 PBKDF2-HMAC-SHA256 + AES-256-GCM 加密，
 * 同步目标只看到密文；口令经 Android Keystore 加密保存在使用者自有凭证库，
 * 不写日志、不上传。关闭时保持原明文格式，兼容已有备份。
 */
object SyncE2EE {

    private const val HOST = "sync.local"
    private const val KEY = "e2ee.json"

    fun enabled(store: Store): Boolean = store.raw(KEY).optBoolean("enabled", false)

    fun setEnabled(store: Store, vault: CredentialVault, on: Boolean, password: CharArray?) {
        val o = store.raw(KEY)
        o.put("enabled", on)
        o.put("kdf", "PBKDF2WithHmacSHA256/AES-256-GCM")
        store.saveRaw(KEY, o)
        if (password != null && password.isNotEmpty()) {
            vault.put(CredentialVault.Entry(HOST, "", "", password.concatToString()))
        }
        if (!on) vault.remove(HOST)
    }

    private fun password(vault: CredentialVault): CharArray? =
        vault.list().firstOrNull { it.host == HOST }?.note
            ?.takeIf { it.isNotBlank() }?.toCharArray()

    /** 出站：加密整库备份 JSON。口令缺失时降级为明文并给出提示，不静默丢数据。 */
    fun wrap(plain: String, store: Store, vault: CredentialVault): Pair<String, Boolean> {
        if (!enabled(store)) return plain to false
        val p = password(vault) ?: return plain to false
        return try { BackupCrypto.encrypt(plain, p) to true }
        catch (e: Exception) { plain to false }
    }

    /** 入站：尝试解密；非加密格式原样返回。 */
    fun unwrap(raw: String, store: Store, vault: CredentialVault): String {
        val p = password(vault) ?: return raw
        return try {
            val o = JSONObject(raw)
            if (o.has("ciphertext") && o.has("salt") && o.has("iv"))
                BackupCrypto.decrypt(raw, p)
            else raw
        } catch (e: Exception) { raw }
    }
}
