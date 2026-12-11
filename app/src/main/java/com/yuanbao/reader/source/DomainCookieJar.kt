package com.yuanbao.reader.source

import com.yuanbao.reader.store.Store
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import org.json.JSONObject

/**
 * 按域持久化的会话 Cookie 容器（v4.5，中性通用组件）。
 *
 * 对照安装包结构层观察：成熟阅读器有 `CookieJar` + `CookieManager`，能保持站点会话。
 * 砚读之前只有「使用者手动录入的自有凭证」，站点写回的 Set-Cookie 全部丢弃。
 *
 * 边界与 APP 红色声明一致：
 * · 只保存**站点响应写回**的 Set-Cookie，按 host 隔离，过期即弃；
 * · 不自动登录、不填表、不识别验证码、不预置任何账号；
 * · 使用者可在设置里一键清除全部会话；凭证仍只来自「自有凭证」手动录入。
 */
class DomainCookieJar(private val store: Store) : CookieJar {

    private val lock = Any()
    private val cache = LinkedHashMap<String, MutableMap<String, Cookie>>()

    private fun key(c: Cookie) = "${c.name}@${c.domain}@${c.path}"

    private fun hostMap(host: String): MutableMap<String, Cookie> = synchronized(lock) {
        cache.getOrPut(host) {
            val out = LinkedHashMap<String, Cookie>()
            val o = try { store.raw("cookies.json").optJSONObject(host) ?: JSONObject() }
                catch (e: Throwable) { JSONObject() }
            o.keys().forEach { k ->
                val raw = o.optString(k)
                if (raw.isBlank()) return@forEach
                try {
                    val url = HttpUrl.Builder().scheme("https").host(host).build()
                    Cookie.parse(url, raw)?.let { out[k] = it }
                } catch (e: Throwable) { }
            }
            out
        }
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = synchronized(lock) {
        if (cookies.isEmpty()) return@synchronized
        val host = url.host
        val m = hostMap(host)
        cookies.forEach { c ->
            if (c.expiresAt > System.currentTimeMillis()) m[key(c)] = c
            else m.remove(key(c))
        }
        persist(host, m)
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(lock) {
        val now = System.currentTimeMillis()
        val m = hostMap(url.host)
        m.values.filter { it.expiresAt > now && it.matches(url) }
    }

    private fun persist(host: String, m: Map<String, Cookie>) {
        val root = try { JSONObject(store.raw("cookies.json").toString()) }
            catch (e: Throwable) { JSONObject() }
        val o = JSONObject()
        val now = System.currentTimeMillis()
        m.forEach { (k, c) ->
            // Cookie.toString() 不带 Expires/Max-Age，补写 Max-Age 才能正确恢复过期时间
            val age = ((c.expiresAt - now) / 1000L).coerceAtLeast(0L)
            o.put(k, c.toString() + "; Max-Age=" + age)
        }
        root.put(host, o)
        try { store.saveRaw("cookies.json", root) } catch (e: Throwable) { }
    }

    /** 供「自有凭证」页展示：当前保存了哪些域的会话（不含值）。 */
    fun hosts(): List<String> = synchronized(lock) {
        (cache.keys + try {
            store.raw("cookies.json").keys().asSequence().toList()
        } catch (e: Throwable) { emptyList() }).distinct().sorted()
    }

    fun clear(host: String? = null) = synchronized(lock) {
        if (host == null) {
            cache.clear()
            try { store.saveRaw("cookies.json", JSONObject()) } catch (e: Throwable) { }
        } else {
            cache.remove(host)
            val root = try { JSONObject(store.raw("cookies.json").toString()) }
                catch (e: Throwable) { JSONObject() }
            root.remove(host)
            try { store.saveRaw("cookies.json", root) } catch (e: Throwable) { }
        }
    }

    /** 生成可写进 WebView CookieManager 的 Cookie 头，仅用于同一域的会话延续。 */
    fun headerFor(host: String): String = synchronized(lock) {
        val now = System.currentTimeMillis()
        hostMap(host).values
            .filter { it.expiresAt > now }
            .joinToString("; ") { "${it.name}=${it.value}" }
    }
}
