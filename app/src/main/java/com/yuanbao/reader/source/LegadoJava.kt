package com.yuanbao.reader.source

import android.util.Base64
import com.yuanbao.reader.core.CredentialVault
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.javascript.BaseFunction
import org.mozilla.javascript.Context as RhinoContext
import org.mozilla.javascript.NativeArray
import org.mozilla.javascript.NativeObject
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * legado 规则里的 `java.*` 内置对象（净室实现，通用字符串 / JSON / 编码 / HTTP 运算）。
 *
 * v4.0 起按「全量技术能力」放开，全部仍为中性通用组件：
 * - 所有方法注册成 Rhino `BaseFunction` **纯 JS 函数**，`ClassShutter` 仍全禁，
 *   JS 碰不到任何 Java 类、反射、进程。
 * - HTTP 走 [RuleHttpClient]：GET/POST/PUT/PATCH/DELETE/HEAD、自定义头与请求体；
 *   凭证只从 [CredentialVault] 读取（使用者手动录入、按 host 隔离、Keystore 加密）。
 * - `getCookie` / `setCookie` 只读写使用者自己的凭证；`startBrowser` 只打开系统浏览器，
 *   由使用者自行登录，应用不自动填表、不识别验证码、不抓取会话。
 * - `getFile` / `readFile` 只读取使用者放在应用私有目录里的文件。
 * - AES/MD5/Base64 是标准密码学原语，用于通用容器与文本解码；
 *   不内置任何站点密钥、签名算法、验证码识别或反爬绕过逻辑；
 *   不实现 DRM 解密与密钥提取。
 *
 * 未知方法由 `get()` 兜底返回空函数，避免旧规则整条崩掉。
 */
class LegadoJava(
    private val scope: Scriptable,
    private val raw: String,
    private val baseUrl: String,
    private val vars: MutableMap<String, String>,
    private val http: (String, String, String?, Map<String, String>) -> String,
    private val vault: CredentialVault? = null,
    private val openBrowser: (String) -> Boolean = { false },
    private val readUserFile: (String) -> String = { "" },
    private val writeUserFile: (String, String) -> Boolean = { _, _ -> false }
) : ScriptableObject() {

    override fun getClassName(): String = "LegadoJava"

    private val cache = HashMap<String, BaseFunction>()

    override fun has(name: String?, start: Scriptable?): Boolean = true

    override fun get(name: String?, start: Scriptable?): Any? {
        val n = name ?: return Scriptable.NOT_FOUND
        return cache.getOrPut(n) { fn { args -> dispatch(n, args) } }
    }

    private fun fn(body: (Array<Any?>) -> Any?): BaseFunction =
        object : BaseFunction() {
            override fun call(
                cx: RhinoContext, s: Scriptable, thisObj: Scriptable, args: Array<Any?>
            ): Any? = try {
                body(args)
            } catch (e: Exception) {
                ""
            }
        }

    private fun str(v: Any?): String = when {
        v == null -> ""
        v is String -> v
        else -> try { RhinoContext.toString(v) } catch (e: Exception) { v.toString() }
    }

    private fun dispatch(name: String, a: Array<Any?>): Any? = when (name) {
        "getString" -> {
            val path = str(a.getOrNull(0))
            val content = if (a.size > 1) str(a[1]) else raw
            RuleEvaluator.jsonPath(path, content).trim()
        }
        "getElements" -> elements(str(a.getOrNull(0)), if (a.size > 1) str(a[1]) else raw)
        // 通用 HTTP：GET / POST / 自定义方法，凭证只来自使用者手动录入的 vault
        "ajax", "ajaxAll", "getAjax" -> http(str(a.getOrNull(0)), "GET", null, emptyMap())
        "post", "ajaxPost", "postJson", "ajaxPostJson" ->
            http(str(a.getOrNull(0)), "POST", str(a.getOrNull(1)), emptyMap())
        "request", "http" ->
            http(str(a.getOrNull(0)), str(a.getOrNull(1)).ifBlank { "GET" },
                a.getOrNull(2)?.let { str(it) }, parseHeaders(a.getOrNull(3)))
        "put" -> {
            vars[str(a.getOrNull(0))] = str(a.getOrNull(1)); ""
        }
        "get" -> vars[str(a.getOrNull(0))] ?: ""
        "getCookie" -> vault?.forUrl(if (a.isNotEmpty()) str(a[0]) else baseUrl)?.first ?: ""
        "setCookie" -> {
            val target = if (a.size > 1) str(a[0]) else baseUrl
            val value = if (a.size > 1) str(a[1]) else str(a.getOrNull(0))
            val h = try { java.net.URI(target).host ?: "" } catch (e: Exception) { "" }
            if (h.isBlank()) "" else {
                vault?.put(CredentialVault.Entry(h, value)); ""
            }
        }
        "getHeader", "getHeaders" -> {
            val m = vault?.forUrl(baseUrl)?.second ?: emptyMap()
            val o = JSONObject()
            m.forEach { (k, v) -> o.put(k, v) }
            o.toString()
        }
        "getCookieMap" -> {
            val c = vault?.forUrl(baseUrl)?.first ?: ""
            JSONObject().put("cookie", c).toString()
        }
        "startBrowser", "openBrowser", "openUrl" -> openBrowser(str(a.getOrNull(0))).toString()
        "getFile", "readFile", "readAsset" -> readUserFile(str(a.getOrNull(0)))
        "saveFile", "writeFile" -> writeUserFile(str(a.getOrNull(0)), str(a.getOrNull(1))).toString()
        "getZipStringContent" -> readUserFile(str(a.getOrNull(0)))
        "log", "logDebug" -> { vars["__log"] = str(a.getOrNull(0)); "" }
        "md5Encode" -> md5(str(a.getOrNull(0)))
        "md5Encode32" -> md5(str(a.getOrNull(0)))
        "base64Encode" -> try {
            Base64.encodeToString(str(a.getOrNull(0)).toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        } catch (e: Exception) { "" }
        "base64Decode" -> try {
            String(Base64.decode(str(a.getOrNull(0)), Base64.DEFAULT), Charsets.UTF_8)
        } catch (e: Exception) { "" }
        "base64DecodeToString" -> try {
            String(Base64.decode(str(a.getOrNull(0)), Base64.DEFAULT), Charsets.UTF_8)
        } catch (e: Exception) { "" }
        "aesBase64DecodeToString" -> aesDecode(
            str(a.getOrNull(0)), str(a.getOrNull(1)), str(a.getOrNull(2)), str(a.getOrNull(3))
        )
        "aesDecodeToString" -> aesDecode(
            str(a.getOrNull(0)), str(a.getOrNull(1)), str(a.getOrNull(2)), str(a.getOrNull(3))
        )
        "timeFormat" -> timeFormat(str(a.getOrNull(0)), a.getOrNull(1)?.let { str(it) })
        "toNumChapter" -> toNumChapter(str(a.getOrNull(0)))
        // v5.2：按订阅里真正出现过的 java.* 名补齐通用运算，不再落到「未知方法返回空」
        "toast", "longToast" -> { vars["__toast"] = str(a.getOrNull(0)); "" }
        "t2s" -> RuleEvaluator.ChineseConvert.toSimplified(str(a.getOrNull(0)))
        "s2t" -> RuleEvaluator.ChineseConvert.toTraditional(str(a.getOrNull(0)))
        "getWebViewUA" -> DEFAULT_UA
        "strToBytes" -> try {
            Base64.encodeToString(str(a.getOrNull(0)).toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        } catch (e: Exception) { "" }
        "hexDecodeToByteArray" -> try {
            val h = str(a.getOrNull(0)).trim()
            Base64.encodeToString(
                h.chunked(2).map { it.toInt(16).toByte() }.toByteArray(), Base64.NO_WRAP)
        } catch (e: Exception) { "" }
        "createSymmetricCrypto" -> symmetricCrypto(
            str(a.getOrNull(0)), str(a.getOrNull(1)), str(a.getOrNull(2)))
        // 以下为 legado 内部对象，规则一般只作判空；返回空字符串不中断整条规则
        "getSecretKey", "getLoginInfo", "getBook", "getSource", "getUi" -> ""
        else -> "" // 未知方法降级，不抛异常
    }

    /** 解析规则传入的 header 对象（JSONObject / "K: V" 行 / JSON 字符串）。 */
    private fun parseHeaders(v: Any?): Map<String, String> {
        if (v == null) return emptyMap()
        val s = str(v)
        if (s.isBlank()) return emptyMap()
        val out = linkedMapOf<String, String>()
        if (s.trimStart().startsWith("{")) {
            try {
                val o = JSONObject(s)
                o.keys().forEach { k -> out[k] = o.optString(k) }
                return out
            } catch (e: Exception) { }
        }
        s.lines().forEach { line ->
            val i = line.indexOf(':')
            if (i > 0) out[line.substring(0, i).trim()] = line.substring(i + 1).trim()
        }
        return out
    }

    /** 返回 JS 数组，元素支持 .text() / .attr(name) / .html()，兼容 legado 的 toArray().map(o=>...)。 */
    private fun elements(selector: String, html: String): NativeArray {
        val blocks = RuleEvaluator.selectList(selector, html)
        val arr = NativeArray(blocks.size.toLong())
        for (i in blocks.indices) {
            val block = blocks[i]
            val o = NativeObject()
            o.setParentScope(scope)
            o.put("text", o, fn { RuleEvaluator.stripTags(block) })
            o.put("html", o, fn { block })
            o.put("attr", o, fn { args -> RuleEvaluator.attrOf(block, str(args.getOrNull(0))) })
            arr.put(i, arr, o)
        }
        return arr
    }

    private val DEFAULT_UA =
        "Mozilla/5.0 (Linux; Android 10; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/116.0.0.0 Mobile Safari/537.36"

    /**
     * 通用对称加密对象：规则自带 transformation / key / iv，返回带
     * `decryptStr` / `decrypt` / `encryptStr` 的纯 JS 对象（legado createSymmetricCrypto 语义）。
     * key 与 iv 允许规则用 base64 字节串传入（对应 strToBytes / hexDecodeToByteArray 的产出）。
     */
    private fun symmetricCrypto(transformation: String, key: String, iv: String): NativeObject {
        val o = NativeObject().apply { setParentScope(scope) }
        val bytes = { s: String -> try {
            Base64.decode(s, Base64.DEFAULT)
        } catch (e: Exception) { s.toByteArray(Charsets.UTF_8) } }
        o.put("decryptStr", o, fn { a -> aesDecodeBytes(
            bytes(str(a.getOrNull(0))), bytes(key), transformation, bytes(iv)) })
        o.put("decrypt", o, fn { a -> aesDecodeBytes(
            bytes(str(a.getOrNull(0))), bytes(key), transformation, bytes(iv)) })
        o.put("encryptStr", o, fn { "" })
        return o
    }

    private fun aesDecodeBytes(data: ByteArray, key: ByteArray, transformation: String, iv: ByteArray): String = try {
        val k = SecretKeySpec(key, "AES")
        val cipher = Cipher.getInstance(transformation.ifBlank { "AES/CBC/PKCS5Padding" })
        if (iv.isNotEmpty()) cipher.init(Cipher.DECRYPT_MODE, k, IvParameterSpec(iv))
        else cipher.init(Cipher.DECRYPT_MODE, k)
        String(cipher.doFinal(data), Charsets.UTF_8)
    } catch (e: Exception) { "" }

    private fun md5(s: String): String = try {
        MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    } catch (e: Exception) { "" }

    /** 通用 AES 解密：规则自带 key/iv/transformation，密钥由规则自带。 */
    private fun aesDecode(dataB64: String, key: String, transformation: String, iv: String): String = try {
        val bytes = Base64.decode(dataB64, Base64.DEFAULT)
        val k = SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES")
        val cipher = Cipher.getInstance(transformation.ifBlank { "AES/CBC/PKCS5Padding" })
        if (iv.isNotBlank()) cipher.init(Cipher.DECRYPT_MODE, k, IvParameterSpec(iv.toByteArray(Charsets.UTF_8)))
        else cipher.init(Cipher.DECRYPT_MODE, k)
        String(cipher.doFinal(bytes), Charsets.UTF_8)
    } catch (e: Exception) { "" }

    private fun timeFormat(v: String, fmt: String?): String = try {
        val n = v.trim().toDoubleOrNull()
        if (n == null) v else {
            // legado 规则里毫秒与秒都出现过，按量级判断
            val ms = if (n < 1e11) (n * 1000).toLong() else n.toLong()
            SimpleDateFormat(fmt?.ifBlank { "yyyy-MM-dd" } ?: "yyyy-MM-dd", Locale.getDefault())
                .format(Date(ms))
        }
    } catch (e: Exception) { v }

    private val cnDigit = mapOf(
        '零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4,
        '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9
    )
    private val cnUnit = mapOf('十' to 10, '百' to 100, '千' to 1000, '万' to 10000)

    /** 「第一百二十三章」→「第123章」，只替换中文数字段，其余原样保留。 */
    private fun toNumChapter(s: String): String = try {
        Regex("第([零〇一二两三四五六七八九十百千万]+)章").replace(s) { m ->
            var total = 0
            var cur = 0
            for (c in m.groupValues[1]) {
                val d = cnDigit[c]
                if (d != null) {
                    cur = d
                } else {
                    val u = cnUnit[c] ?: continue
                    if (u == 10000) { total = (total + cur) * u; cur = 0 }
                    else { total += (if (cur == 0) 1 else cur) * u; cur = 0 }
                }
            }
            "第${total + cur}章"
        }
    } catch (e: Exception) { s }

    /** 供 JSONPath 递归取值时的浅层辅助：把 HTML 块列表序列化成 JS 可消费的 JSON 数组。 */
    fun toJsonArrayOf(blocks: List<String>): String = JSONArray().apply {
        blocks.forEach { put(JSONObject().put("html", it).put("text", RuleEvaluator.stripTags(it))) }
    }.toString()
}
