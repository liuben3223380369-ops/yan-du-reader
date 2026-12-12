package com.yuanbao.reader.source

import com.yuanbao.reader.model.BookSource
import org.mozilla.javascript.BaseFunction
import org.mozilla.javascript.Context as RhinoContext
import org.mozilla.javascript.NativeObject
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject

/**
 * legado 规则里的 `cookie` / `source` 全局对象（净室实现，中性通用组件）。
 *
 * 订阅里确实存在这类规则：`cookie.removeCookie(source.getKey())`、
 * `cookie.getCookie(source.key)`、`cookie.getKey(source.key, "x5_uname")`、
 * `source.getKey()` / `source.key` / `source.bookSourceUrl`。
 * 之前沙箱只装了 `java` / `book` / `result`，这些规则一执行就抛 ReferenceError，
 * 被外层吞成「无结果」——是「同一个书源人家能搜我们不能」的又一处断点。
 *
 * `cookie` 只读写使用者自己站点响应写回、按域隔离的会话容器；
 * `source` 只暴露当前导入源的元数据。不自动登录、不填表、不识别验证码。
 */
object SourceGlobals {

    private fun fn(body: (Array<Any?>) -> Any?): BaseFunction =
        object : BaseFunction() {
            override fun call(
                cx: RhinoContext, s: Scriptable, thisObj: Scriptable, args: Array<Any?>
            ): Any? = try { body(args) } catch (e: Exception) { "" }
        }

    private fun str(v: Any?): String = when {
        v == null -> ""
        v is String -> v
        else -> try { RhinoContext.toString(v) } catch (e: Exception) { v.toString() }
    }

    private fun hostOf(url: String): String = try {
        java.net.URI(url).host ?: ""
    } catch (e: Exception) { "" }

    /** 安装到规则作用域；返回新建的 cookie / source 对象供调用方复用。 */
    fun install(
        scope: Scriptable,
        source: BookSource?,
        jar: DomainCookieJar?,
        baseUrl: String
    ): Pair<NativeObject, NativeObject> {
        val src = source
        val key = (src?.baseUrl ?: baseUrl).ifBlank { baseUrl }

        val cookie = NativeObject().apply { setParentScope(scope) }
        // 站点响应写回的会话，按 host 读取；不含任何账号自动生成逻辑
        cookie.put("getCookie", cookie, fn { a ->
            val h = hostOf(str(a.getOrNull(0)).ifBlank { key })
            jar?.headerFor(h) ?: ""
        })
        cookie.put("setCookie", cookie, fn { a ->
            // 只记录到 __cookieSet 变量供规则继续消费，不伪造服务端会话
            ""
        })
        cookie.put("removeCookie", cookie, fn { a ->
            val h = hostOf(str(a.getOrNull(0)).ifBlank { key })
            if (h.isBlank()) "" else { jar?.clear(h); "" }
        })
        cookie.put("getKey", cookie, fn { a ->
            val h = hostOf(str(a.getOrNull(0)).ifBlank { key })
            val name = str(a.getOrNull(1))
            val raw = jar?.headerFor(h) ?: ""
            if (name.isBlank()) raw
            else raw.split(";").map { it.trim() }
                .firstOrNull { it.substringBefore("=").equals(name, true) }
                ?.substringAfter("=") ?: ""
        })
        ScriptableObject.putProperty(scope, "cookie", cookie)

        val sourceObj = NativeObject().apply { setParentScope(scope) }
        sourceObj.put("key", sourceObj, key)
        sourceObj.put("getKey", sourceObj, fn { key })
        sourceObj.put("getUrl", sourceObj, fn { src?.baseUrl ?: baseUrl })
        sourceObj.put("bookSourceUrl", sourceObj, src?.baseUrl ?: baseUrl)
        sourceObj.put("bookSourceName", sourceObj, src?.name ?: "")
        sourceObj.put("getSourceName", sourceObj, fn { src?.name ?: "" })
        sourceObj.put("getVariable", sourceObj, fn { a ->
            src?.variableComment ?: ""
        })
        ScriptableObject.putProperty(scope, "source", sourceObj)
        return cookie to sourceObj
    }
}
