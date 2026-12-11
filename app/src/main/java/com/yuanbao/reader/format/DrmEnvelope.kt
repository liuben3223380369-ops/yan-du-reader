package com.yuanbao.reader.format

import com.yuanbao.reader.core.CredentialVault
import java.io.File
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 通用加密容器解包（中性密码学原语，完整版本）。
 *
 * 只处理「使用者自己持有密钥」的加密文件：密钥 / 口令由使用者在「自有凭证」里
 * 录入并存入 Android Keystore，算法与参数写在文件头里。组件不内置、不推导、
 * 不提取任何第三方密钥，也不识别或绕过任何权利人的技术措施。
 *
 * 头部格式（纯文本，便于使用者自己生成）：
 *   YDENC1|<算法>|<salt 十六进制>|<iv 十六进制>
 * 之后紧跟密文。口令 → PBKDF2 风格迭代派生 → AES/GCM 解出明文字节，
 * 再交给 BookImporter 按魔数识别真实格式。
 */
object DrmEnvelope {

    private const val MAGIC = "YDENC1|"
    private const val ITER = 12000

    data class Header(val algorithm: String, val salt: ByteArray, val iv: ByteArray)

    fun isEnvelope(bytes: ByteArray): Boolean =
        bytes.size > MAGIC.length && String(bytes.copyOfRange(0, MAGIC.length), Charsets.UTF_8) == MAGIC

    fun parseHeader(bytes: ByteArray): Header? {
        return try {
            val nl = bytes.indexOfFirst { it == '\n'.code.toByte() }
            if (nl < 0) return null
            val line = String(bytes.copyOfRange(0, nl), Charsets.UTF_8).trim()
            if (!line.startsWith(MAGIC)) return null
            val p = line.split('|')
            if (p.size < 4) return null
            Header(p[1], hex(p[2]), hex(p[3]))
        } catch (_: Exception) { null }
    }

    /**
     * 用使用者自有口令解包；口令为空或从凭证库取不到时返回 null，
     * 由调用方明确提示「需要你提供该文件的密钥」，不假装成功。
     */
    fun unwrap(bytes: ByteArray, password: CharArray): ByteArray? {
        return try {
            val h = parseHeader(bytes) ?: return null
            val nl = bytes.indexOfFirst { it == '\n'.code.toByte() }
            val body = bytes.copyOfRange(nl + 1, bytes.size)
            val key = derive(password, h.salt, 32)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, h.iv))
            cipher.doFinal(body)
        } catch (_: Exception) { null }
    }

    /** 使用者把自己的口令按 host 存进凭证库后，按文件名兜底匹配取出。 */
    fun passwordFor(vault: CredentialVault?, fileName: String): CharArray? {
        if (vault == null) return null
        return try {
            val host = File(fileName).nameWithoutExtension
            val entry = vault.forUrl("ydenc://$host")
            val raw = entry.second["X-Envelope-Key"] ?: entry.first
            raw.takeIf { it.isNotBlank() }?.toCharArray()
        } catch (_: Exception) { null }
    }

    private fun derive(pw: CharArray, salt: ByteArray, len: Int): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(salt)
        var cur = md.digest(String(pw).toByteArray(Charsets.UTF_8))
        repeat(ITER) { cur = md.digest(cur + salt) }
        return cur.copyOf(len)
    }

    private fun hex(s: String): ByteArray =
        ByteArray(s.length / 2) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
}
