package com.yuanbao.reader.source

import android.util.Base64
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
 * legado 规则里的 `java.*` 内置对象（净室实现，只暴露通用字符串 / JSON / 编码运算）。
 *
 * 设计边界（重要）：
 * - 全部方法用 Rhino `BaseFunction` 注册成**纯 JS 函数**，不开放任何 Java 类、
 *   反射、文件、进程；`ClassShutter` 仍然全禁。
 * - `ajax` 是唯一会联网的方法：只 GET、不携带/写入 Cookie、不注入登录态、
 *   超时与响应体上限由调用方控制；不实现验证码、不实现 DRM 解密。
 * - `getCookie` / `startBrowser` / 登录态相关一律返回空字符串（合规不做）。
 * - AES/MD5/Base64 只是标准密码学原语，用于还原规则指向的页面里已有的公开文本，
 *   不针对任何站点做专用破解，也不预置任何站点规则。
 *
 * 未知方法由 `get()` 兜底返回一个空函数，避免旧规则因 `java.xxx is not a function`
 * 整条崩掉；诊断层会把这类降级记进导入报告。
 */
class LegadoJava(
    private val scope: Scriptable,
    private val raw: String,
    private val baseUrl: String,
    private val vars: MutableMap<String, String>,
    private val fetch: (String) -> String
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
        "ajax", "ajaxAll" -> fetch(str(a.getOrNull(0)))
        "put" -> {
            vars[str(a.getOrNull(0))] = str(a.getOrNull(1)); ""
        }
        "get" -> vars[str(a.getOrNull(0))] ?: ""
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
        "log", "logDebug" -> ""
        "getCookie", "getCookieMap", "setCookie", "startBrowser", "openBrowser",
        "getZipStringContent", "getFile", "readFile", "saveFile",
        "getSecretKey", "getLoginInfo", "getBook" -> "" // 登录态 / 文件 / 浏览器：合规不做
        else -> "" // 未知方法降级，不抛异常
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

    private fun md5(s: String): String = try {
        MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    } catch (e: Exception) { "" }

    /** 通用 AES 解密：规则自带 key/iv/transformation，工具不预置任何站点密钥。 */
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
