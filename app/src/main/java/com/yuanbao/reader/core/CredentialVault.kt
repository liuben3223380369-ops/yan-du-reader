package com.yuanbao.reader.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 用户自有凭证容器（中性通用组件）。
 *
 * 只保存**使用者手动录入**的 Cookie / 请求头 / Token，按 host 隔离，
 * 用 Android Keystore 里的 AES-256-GCM 密钥整体加密后落盘；应用不生成、
 * 不猜测、不预置任何账号凭证，也不自动从浏览器抓取 Cookie。
 *
 * 合法用途示例：自建 Calibre-Web / Kavita / 机构 OPDS / 已订阅服务的个人登录态。
 * 应用不校验权利状态，使用限制由 [com.yuanbao.reader.ui.Compliance] 呈现。
 */
class CredentialVault(private val ctx: Context) {

    data class Entry(
        val host: String,
        val cookie: String = "",
        val header: String = "",
        val note: String = ""
    ) {
        fun toJson() = JSONObject().apply {
            put("host", host); put("cookie", cookie)
            put("header", header); put("note", note)
        }
        companion object {
            fun from(o: JSONObject) = Entry(
                o.optString("host"), o.optString("cookie"),
                o.optString("header"), o.optString("note")
            )
        }
    }

    private val file = File(ctx.filesDir, "vault.bin")
    private val alias = "yandu_cred_v1"

    /**
     * v4.2：之前 forUrl() 每次调用都解密整个文件读盘，324 个源搜索就是 324 次
     * Keystore 解密 + 磁盘 IO。改为进程内快照，写路径同步更新。
     * 容器由 AppContainer 单例持有，不存在多实例不一致。
     */
    @Volatile private var cached: List<Entry>? = null

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!ks.containsAlias(alias)) {
            val spec = KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
            val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            kg.init(spec)
            kg.generateKey()
        }
        return ks.getKey(alias, null) as SecretKey
    }

    private fun encrypt(plain: String): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val iv = c.iv
        val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        return iv + ct
    }

    private fun decrypt(bytes: ByteArray): String {
        if (bytes.size <= 12) return "[]"
        val iv = bytes.copyOfRange(0, 12)
        val ct = bytes.copyOfRange(12, bytes.size)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return String(c.doFinal(ct), Charsets.UTF_8)
    }

    fun list(): List<Entry> {
        cached?.let { return it }
        val loaded = safe("VaultLoad", emptyList()) {
            if (!file.exists()) {
                emptyList()
            } else {
                val arr = JSONArray(decrypt(file.readBytes()))
                (0 until arr.length()).mapNotNull { i ->
                    arr.optJSONObject(i)?.let { Entry.from(it) }
                }
            }
        }
        cached = loaded
        return loaded
    }

    private fun save(entries: List<Entry>) {
        val arr = JSONArray()
        entries.forEach { arr.put(it.toJson()) }
        file.writeBytes(encrypt(arr.toString()))
        cached = entries
    }

    fun put(entry: Entry) {
        val h = hostOf(entry.host)
        if (h.isBlank()) return
        save(list().filter { hostOf(it.host) != h } + entry.copy(host = h))
    }

    fun remove(host: String) = save(list().filter { it.host != hostOf(host) })

    fun clear() = save(emptyList())

    /** 按 URL/域名匹配，返回 (Cookie, 追加请求头)。找不到返回空，绝不跨 host 泄漏。 */
    fun forUrl(url: String): Pair<String, Map<String, String>> {
        val h = hostOf(url)
        if (h.isBlank()) return "" to emptyMap()
        val e = list().lastOrNull { hostOf(it.host) == h } ?: return "" to emptyMap()
        val headers = linkedMapOf<String, String>()
        if (e.header.isNotBlank()) {
            try {
                val o = JSONObject(e.header)
                o.keys().forEach { k -> headers[k] = o.optString(k) }
            } catch (ex: Exception) {
                // 兼容 "K: V" 逐行写法
                e.header.lines().forEach { line ->
                    val i = line.indexOf(':')
                    if (i > 0) headers[line.substring(0, i).trim()] = line.substring(i + 1).trim()
                }
            }
        }
        return e.cookie to headers
    }

    fun hasAny(): Boolean = list().isNotEmpty()

    private fun hostOf(s: String): String = try {
        val t = s.trim().lowercase()
        when {
            t.startsWith("http://") || t.startsWith("https://") ->
                java.net.URI(t).host ?: ""
            t.contains("/") -> t.substringBefore("/")
            else -> t
        }.removePrefix("www.").trim()
    } catch (e: Exception) { "" }
}
