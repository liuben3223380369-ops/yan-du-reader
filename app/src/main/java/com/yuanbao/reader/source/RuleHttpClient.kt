package com.yuanbao.reader.source

import com.yuanbao.reader.core.CredentialVault
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * 通用规则 HTTP 客户端（中性组件）。
 *
 * 相对 v3.2 的「只 GET、不读写 Cookie」放开为完整的通用 HTTP 能力：
 * GET / POST / PUT / PATCH / DELETE / HEAD、自定义请求体与请求头、
 * 使用者自己录入的 Cookie 与 Token（按 host 隔离，见 [CredentialVault]）。
 *
 * 仍然不包含：验证码识别、签名逆向、设备指纹伪造、自动登录、
 * 任何站点专用的反爬绕过逻辑。凭证必须由使用者手动提供并自行确保有权使用；
 * 使用限制见 [com.yuanbao.reader.ui.Compliance]。
 */
object RuleHttpClient {

    const val MAX_BYTES = 8L * 1024 * 1024

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val jsonMt = "application/json; charset=utf-8".toMediaType()

    data class Response(
        val ok: Boolean,
        val body: String = "",
        val code: Int = 0,
        val contentType: String = "",
        val error: String = ""
    )

    /**
     * @param headers 使用者/书源提供的额外请求头
     * @param vault 使用者自有凭证容器；为空则不注入任何 Cookie
     */
    fun call(
        url: String,
        method: String = "GET",
        body: String? = null,
        headers: Map<String, String> = emptyMap(),
        vault: CredentialVault? = null,
        maxBytes: Long = MAX_BYTES
    ): Response {
        if (!url.startsWith("http://") && !url.startsWith("https://"))
            return Response(false, error = "不支持的地址")
        val m = method.uppercase().ifBlank { "GET" }
        return try {
            val b = Request.Builder().url(url)
                .header("User-Agent", "YanDu/4.0 (Android; generic rule client)")
                .header("Accept", "application/json, text/html, application/xml, text/plain, */*")
            // 用名字集合判重，避免在循环里反复 b.build()（既慢又可能把同名头叠两次）
            val declared = mutableSetOf("user-agent", "accept")
            headers.forEach { (k, v) ->
                if (k.isNotBlank() && declared.add(k.lowercase())) b.header(k, v)
            }
            vault?.forUrl(url)?.let { (cookie, extra) ->
                if (cookie.isNotBlank() && declared.add("cookie")) b.header("Cookie", cookie)
                extra.forEach { (k, v) ->
                    if (k.isNotBlank() && declared.add(k.lowercase())) b.header(k, v)
                }
            }
            val req = when (m) {
                "GET" -> b.get()
                "HEAD" -> b.head()
                "DELETE" -> b.delete()
                else -> {
                    val ct = headers["Content-Type"] ?: "application/json; charset=utf-8"
                    b.method(m, (body ?: "").toRequestBody(ct.toMediaType()))
                }
            }.build()
            client.newCall(req).execute().use { r ->
                val rb = r.body
                val len = rb?.contentLength() ?: 0L
                if (len > maxBytes) return Response(false, code = r.code, error = "响应超过体积上限")
                val text = rb?.string() ?: ""
                if (text.toByteArray().size > maxBytes)
                    return Response(false, code = r.code, error = "响应超过体积上限")
                Response(
                    r.isSuccessful, text, r.code,
                    r.header("Content-Type") ?: "",
                    if (r.isSuccessful) "" else "HTTP ${r.code}"
                )
            }
        } catch (e: Exception) {
            Response(false, error = e.message?.take(120) ?: "请求失败")
        }
    }

    /** 供 java.ajax/ajaxAll 使用的简化签名。 */
    fun text(
        url: String,
        method: String,
        body: String?,
        headers: Map<String, String>,
        vault: CredentialVault?
    ): String {
        val r = call(url, method, body, headers, vault, 1024 * 1024)
        return if (r.ok) r.body else ""
    }
}
