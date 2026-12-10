package com.yuanbao.reader.source

import org.mozilla.javascript.ClassShutter
import org.mozilla.javascript.Context as RhinoContext
import org.mozilla.javascript.ScriptableObject
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 完整 JS 沙箱（Rhino，MPL-2.0）：规则里的 @js: 可执行真正的 JavaScript 字符串/数组/正则运算。
 * 安全边界：ClassShutter 全禁（不能触碰任何 Java 类、网络、文件、反射）、解释模式、
 * 表达式长度上限、单线程执行 + 超时放弃、每源独立作用域变量，不共享全局状态。
 */
object JsSandbox {

    private val pool = Executors.newSingleThreadExecutor { r ->
        Thread(r, "yandu-js").apply { isDaemon = true }
    }

    const val MAX_EXPR = 8000

    val available: Boolean
        get() = try {
            Class.forName("org.mozilla.javascript.Context")
            true
        } catch (e: Throwable) { false }

    fun eval(
        expr: String,
        input: String,
        baseUrl: String = "",
        vars: Map<String, String> = emptyMap(),
        timeoutMs: Long = 900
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
                val scope = cx.initStandardObjects()
                ScriptableObject.putProperty(scope, "result", input)
                ScriptableObject.putProperty(scope, "baseUrl", baseUrl)
                ScriptableObject.putProperty(scope, "java", null)
                vars.forEach { (k, v) ->
                    if (k.matches(Regex("[A-Za-z_$][A-Za-z0-9_$]*")))
                        ScriptableObject.putProperty(scope, k, v)
                }
                val value = cx.evaluateString(scope, expr, "yandu-rule", 1, null)
                RhinoContext.toString(value)
            } catch (e: Throwable) {
                ""
            } finally {
                try { cx?.let { RhinoContext.exit() } } catch (e: Throwable) { }
            }
        })
        return try {
            future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            future.cancel(true)
            ""
        }
    }
}
