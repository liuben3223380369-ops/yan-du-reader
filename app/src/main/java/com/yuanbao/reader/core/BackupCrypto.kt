package com.yuanbao.reader.core

import android.util.Base64
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * 本地加密备份：PBKDF2-HMAC-SHA256 派生密钥 + AES-256-GCM 认证加密。
 *
 * 这是「备份文件的口令加密」，不是端到端同步加密——同步链路仍由各目标自身
 * 的 TLS / 凭据负责，README 里单独标注。口令不落盘、不上传、不写日志。
 */
object BackupCrypto {
    private const val ITERATIONS = 120_000
    private const val KEY_BITS = 256
    private const val TAG_BITS = 128
    private const val SALT_LEN = 16
    private const val IV_LEN = 12

    data class Envelope(
        val version: Int = 1,
        val kdf: String = "PBKDF2WithHmacSHA256",
        val iterations: Int = ITERATIONS,
        val salt: String,
        val iv: String,
        val ciphertext: String
    ) {
        fun json(): String = JSONObject().apply {
            put("version", version); put("kdf", kdf); put("iterations", iterations)
            put("salt", salt); put("iv", iv); put("ciphertext", ciphertext)
        }.toString()
    }

    fun encrypt(plain: String, password: CharArray): String {
        require(password.isNotEmpty()) { "备份口令不能为空" }
        val rnd = SecureRandom()
        val salt = ByteArray(SALT_LEN).also { rnd.nextBytes(it) }
        val iv = ByteArray(IV_LEN).also { rnd.nextBytes(it) }
        val key = derive(password, salt)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Envelope(
            salt = b64(salt), iv = b64(iv), ciphertext = b64(ct)
        ).json()
    }

    fun decrypt(json: String, password: CharArray): String {
        val o = JSONObject(json)
        if (o.optInt("version", 1) != 1) throw IllegalArgumentException("不支持的备份版本")
        val salt = unb64(o.getString("salt"))
        val iv = unb64(o.getString("iv"))
        val ct = unb64(o.getString("ciphertext"))
        val key = derive(password, salt)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        return String(c.doFinal(ct), Charsets.UTF_8)
    }

    /** 只解析头信息，用于导入前展示版本与 KDF，不解密正文。 */
    fun describe(json: String): String = try {
        val o = JSONObject(json)
        "v${o.optInt("version", 1)} · ${o.optString("kdf", "?")} · " +
            "${o.optInt("iterations", 0)} 轮"
    } catch (e: Exception) { "不是有效的加密备份文件" }

    private fun derive(password: CharArray, salt: ByteArray): SecretKeySpec {
        val f = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(password, salt, ITERATIONS, KEY_BITS)
        val tmp = f.generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(tmp, "AES")
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)
}
