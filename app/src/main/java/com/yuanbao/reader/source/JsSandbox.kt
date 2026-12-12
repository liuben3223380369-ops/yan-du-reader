package com.yuanbao.reader.source

import android.content.Context
import com.yuanbao.reader.core.CredentialVault
import com.yuanbao.reader.model.BookSource
import org.mozilla.javascript.ClassShutter
import org.mozilla.javascript.Context as RhinoContext
import org.mozilla.javascript.NativeArray
import org.mozilla.javascript.NativeJSON
import org.mozilla.javascript.NativeObject
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import org.mozilla.javascript.Undefined
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 完整 JS 沙箱（Rhino，MPL-2.0）：规则里的 `@js:` / 裸 JS 可执行真正的 JavaScript。
 *
 * v4.0 全量能力：`java` 由 [LegadoJava] 以纯 JS 函数提供，覆盖通用 HTTP（全方法 +
 * 自定义头）、使用者自有凭证、系统浏览器跳转、用户私有文件读写、标准编码原语。
 *
 * 安全边界（没有放宽）：
 * - `ClassShutter` 全禁，JS 仍然碰不到任何 Java 类、进程、反射；
 * - 凭证只从使用者手动录入并由 Android Keystore 加密的 [CredentialVault] 读取，
 *   按 host 隔离，应用不生成、不猜测、不自动抓取；
 * - 文件读写限应用私有 `user_files/` 目录，禁止路径穿越；
 * - 解释模式 + 表达式长度上限 + 单线程 + 超时放弃；每源独立作用域，不共享全局状态。
 *
 */
object JsSandbox {

    /**
     * v4.1：之前是单线程池，137 条含 JS 的书源规则串行排队（每条 1.5s ≈ 200s+），
     * 这是「搜索十分钟不出结果」的主因之一。改为固定 4 线程，并缩短单条超时。
     * Rhino Context 为线程局部，多线程安全；每条规则仍独立作用域、不共享状态。
     */
    private val seq = AtomicInteger(0)
    private val timeouts = AtomicInteger(0)

    private fun newPool(): java.util.concurrent.ExecutorService =
        Executors.newFixedThreadPool(4) { r ->
            Thread(r, "yandu-js-${seq.incrementAndGet() % 4}").apply { isDaemon = true }
        }

    /**
     * Rhino 解释执行里 `future.cancel(true)` 对 JS 死循环不总是可中断，
     * 线程可能永久占住槽位。累计 6 次超时就换一套线程池，让后续规则自愈，
     * 而不是让整个 4 线程被拖死 —— 这是动态恢复，不是静态兜底。
     */
    @Volatile private var pool: java.util.concurrent.ExecutorService = newPool()

    @Synchronized private fun rebuildPoolOnStall() {
        if (timeouts.get() < 6) return
        val old = pool
        pool = newPool()
        timeouts.set(0)
        old.shutdownNow()
    }

    const val MAX_EXPR = 16000
    const val MAX_AJAX = 1024 * 1024
    const val MAX_JS_LIB = 64000

    @Volatile private var appContext: Context? = null
    @Volatile var vault: CredentialVault? = null
    @Volatile var browserOpener: ((String) -> Boolean)? = null
    /** v5.2：站点会话容器，供规则里的 `cookie` / `source` 全局对象读取。 */
    @Volatile var cookieJar: DomainCookieJar? = null

    /** 由 Application 在启动时注入：凭证容器、外部浏览器打开器、按域会话容器。 */
    fun configure(
        ctx: Context,
        credentialVault: CredentialVault,
        opener: (String) -> Boolean,
        jar: DomainCookieJar? = null
    ) {
        appContext = ctx.applicationContext
        vault = credentialVault
        browserOpener = opener
        cookieJar = jar
    }

    val available: Boolean
        get() = try {
            Class.forName("org.mozilla.javascript.Context")
            true
        } catch (e: Throwable) { false }

    private fun safeName(name: String): String? {
        val n = name.substringAfterLast('/').substringAfterLast('\\').trim()
        if (n.isBlank() || n.contains("..") || n.contains(File.separator)) return null
        return n
    }

    private fun readUserFile(name: String): String {
        val c = appContext ?: return ""
        val n = safeName(name) ?: return ""
        val dir = File(c.filesDir, "user_files")
        val f = File(dir, n)
        return try { if (f.exists()) f.readText() else "" } catch (e: Exception) { "" }
    }

    private fun writeUserFile(name: String, content: String): Boolean {
        val c = appContext ?: return false
        val n = safeName(name) ?: return false
        return try {
            val dir = File(c.filesDir, "user_files").apply { mkdirs() }
            File(dir, n).writeText(content)
            true
        } catch (e: Exception) { false }
    }

    fun eval(
        expr: String,
        input: String,
        baseUrl: String = "",
        vars: Map<String, String> = emptyMap(),
        book: Map<String, String> = emptyMap(),
        timeoutMs: Long = 900,
        // v5.2：订阅的 jsLib 先于规则求值载入同一作用域；source/cookie 全局对象按源隔离
        jsLib: String = "",
        source: BookSource? = null,
        jar: DomainCookieJar? = cookieJar
    ): String {
        if (expr.isBlank()) return input
        if (expr.length > MAX_EXPR) return ""
        val executor = pool
        val future = executor.submit(Callable {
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

                val mutableVars = vars.toMutableMap()
                val javaBridge = LegadoJava(
                    scope, input, baseUrl, mutableVars,
                    { u, m, b, h -> RuleHttpClient.text(u, m, b, h, vault) },
                    vault,
                    { u -> browserOpener?.invoke(u) ?: false },
                    ::readUserFile,
                    ::writeUserFile
                )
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

                // 订阅里的 `cookie` / `source` 全局对象（按源隔离，含当前源元数据）
                SourceGlobals.install(scope, source, jar, baseUrl)
                // jsLib 是订阅维护者写的公共函数库，必须先于规则执行载入同一作用域
                if (jsLib.isNotBlank() && jsLib.length <= MAX_JS_LIB) {
                    try {
                        cx.evaluateString(scope, jsLib, "yandu-jslib", 1, null)
                    } catch (e: Throwable) {
                        // 库加载失败不吞掉规则本身，仍继续求值
                    }
                }

                val evaluated = cx.evaluateString(scope, expr, "yandu-rule", 1, null)
                // legado 规则常以 `result` 变量承载数组 / 对象；最后一条语句也可能是
                // `result.push(...)` 这类返回数字，此时要回退到 result 本身。
                val fromResult = try { scope.get("result", scope) } catch (e: Exception) { null }
                fun complex(v: Any?) = v is NativeArray || v is NativeObject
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
            // 超时（而非普通异常）才计入自愈计数
            if (e is java.util.concurrent.TimeoutException) {
                timeouts.incrementAndGet()
                rebuildPoolOnStall()
            }
            ""
        }
    }
}
