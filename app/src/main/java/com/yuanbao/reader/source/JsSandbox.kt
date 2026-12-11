package com.yuanbao.reader.source

import okhttp3.OkHttpClient
import okhttp3.Request
import org.mozilla.javascript.ClassShutter
import org.mozilla.javascript.Context as RhinoContext
import org.mozilla.javascript.NativeJSON
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import org.mozilla.javascript.Undefined
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 完整 JS 沙箱（Rhino，MPL-2.0）：规则里的 `@js:` / 裸 JS 可执行真正的 JavaScript。
 *
 * 安全边界（没有放宽）：
 * - `ClassShutter` 全禁，JS 仍然碰不到任何 Java 类、文件、进程、反射；
 * - `java` 不是 Java 对象，是 [LegadoJava] 用纯 JS 函数注册出来的兼容桥，
 *   只暴露通用字符串/JSON/编码运算；
 * - 唯一联网能力 `java.ajax` 只做 GET、不读写 Cookie、不注入登录态、有超时与体积上限；
 * - 解释模式 + 表达式长度上限 + 单线程 + 900ms 超时放弃；每源独立作用域，不共享全局状态。
 */
object JsSandbox {

    private val pool = Executors.newSingleThreadExecutor { r ->
        Thread(r, "yandu-js").apply { isDaemon = true }
    }

    private val net = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    const val MAX_EXPR = 16000
    private const val MAX_AJAX = 1024 * 1024

    val available: Boolean
        get() = try {
            Class.forName("org.mozilla.javascript.Context")
            true
        } catch (e: Throwable) { false }

    /** 受限 GET：不携带也不持久化任何 Cookie / 账号态。 */
    private fun ajax(url: String): String {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return ""
        return try {
            val req = Request.Builder().url(url)
                .header("User-Agent", "YanDu/3.2 (Android; rule)")
                .get().build()
            net.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return ""
                val body = r.body ?: return ""
                if (body.contentLength() > MAX_AJAX) return ""
                val bytes = body.bytes()
                if (bytes.size > MAX_AJAX) return ""
                String(bytes, Charsets.UTF_8)
            }
        } catch (e: Exception) { "" }
    }

    fun eval(
        expr: String,
        input: String,
        baseUrl: String = "",
        vars: Map<String, String> = emptyMap(),
        book: Map<String, String> = emptyMap(),
        timeoutMs: Long = 1500
    ): String {
        if (expr.isBlank()) return input
        if (expr.length > MAX_EXPR) return ""
        val future = pool.submit(Callable {
            var cx: RhinoContext? = null
            try {
                cx = RhinoContext.enter()
                cx.optimizationLevel = -1
                cx.languageVersion = RhinoContext.VERSION_ES6
                cx.setClassShutter(ClassShutter { _ -> false })
                val scope: Scriptable = cx.initStandardObjects()

                ScriptableObject.putProperty(scope, "result", input)
                ScriptableObject.putProperty(scope, "src", input)
                ScriptableObject.putProperty(scope, "baseUrl", baseUrl)
                ScriptableObject.putProperty(scope, "result", input)

                val mutableVars = vars.toMutableMap()
                val javaBridge = LegadoJava(scope, input, baseUrl, mutableVars, ::ajax)
                javaBridge.setParentScope(scope)
                ScriptableObject.putProperty(scope, "java", javaBridge)

                // book 对象是 legado 规则里常用的书名 / 作者上下文
                val bookObj: Scriptable = cx.newObject(scope)
                book.forEach { (k, v) ->
                    if (k.matches(Regex("[A-Za-z_$][A-Za-z0-9_$]*")))
                        ScriptableObject.putProperty(bookObj, k, v)
                }
                ScriptableObject.putProperty(scope, "book", bookObj)

                mutableVars.forEach { (k, v) ->
                    if (k.matches(Regex("[A-Za-z_$][A-Za-z0-9_$]*")))
                        ScriptableObject.putProperty(scope, k, v)
                }

                val evaluated = cx.evaluateString(scope, expr, "yandu-rule", 1, null)
                // legado 规则常以 `result` 变量承载数组 / 对象；最后一条语句也可能是
                // `result.push(...)` 这类返回数字，此时要回退到 result 本身。
                val fromResult = try { scope.get("result", scope) } catch (e: Exception) { null }
                fun complex(v: Any?) = v is org.mozilla.javascript.NativeArray ||
                    v is org.mozilla.javascript.NativeObject
                val value = when {
                    complex(evaluated) -> evaluated
                    evaluated is String -> evaluated
                    complex(fromResult) -> fromResult
                    else -> evaluated
                }
                if (value == null || value === Undefined.instance) return@Callable ""
                if (value is String) return@Callable value
                // JS 数组 / 对象 → JSON 文本，交给 selectList / jsonPath 继续消费
                return@Callable try {
                    NativeJSON.stringify(cx, scope, value, null, null)?.toString() ?: ""
                } catch (e: Exception) {
                    RhinoContext.toString(value)
                }
            } catch (e: Throwable) {
                return@Callable ""
            } finally {
                try { cx?.let { RhinoContext.exit() } } catch (e: Throwable) { }
            }
        })
        return try {
            future.get(timeoutMs, TimeUnit.MILLISECONDS) ?: ""
        } catch (e: Exception) {
            future.cancel(true)
            ""
        }
    }
}
