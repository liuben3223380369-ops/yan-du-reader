package com.yuanbao.reader.format

import android.util.Base64
import com.yuanbao.reader.store.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 扫描件 OCR 文本层（可插拔、用户自带推理端点）。
 *
 * 应用不内置模型权重（体积与授权原因），也不内置任何第三方 OCR 服务地址。
 * 使用者可填：自建/自托管 OCR HTTP 端点，或本机推理服务的 localhost 地址 + 权重路径。
 * 端点协议：POST JSON {"image": base64, "model": "..."} → {"text": "..."}。
 * 端点为空时返回空字符串，扫描增强仍可用（裁白边 / 灰度 / 对比度 / 旋转 / 双页）。
 */
object OcrEngine {

    data class Config(
        val endpoint: String = "",
        val apiKey: String = "",
        val modelPath: String = "",
        val enabled: Boolean = false
    ) {
        fun toJson() = JSONObject().apply {
            put("endpoint", endpoint); put("apiKey", apiKey)
            put("modelPath", modelPath); put("enabled", enabled)
        }
        companion object {
            fun from(o: JSONObject) = Config(
                o.optString("endpoint"), o.optString("apiKey"),
                o.optString("modelPath"), o.optBoolean("enabled", false)
            )
        }
        val usable: Boolean get() = enabled && endpoint.isNotBlank()
    }

    fun load(store: Store): Config = Config.from(store.raw("ocr.json"))
    fun save(store: Store, c: Config) = store.saveRaw("ocr.json", c.toJson())

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
    private val mt = "application/json; charset=utf-8".toMediaType()

    suspend fun recognize(image: ByteArray, cfg: Config): String = withContext(Dispatchers.IO) {
        if (!cfg.usable || image.isEmpty()) return@withContext ""
        return@withContext try {
            val body = JSONObject().apply {
                put("image", Base64.encodeToString(image, Base64.NO_WRAP))
                if (cfg.modelPath.isNotBlank()) put("model", cfg.modelPath)
            }.toString()
            val b = Request.Builder().url(cfg.endpoint)
            if (cfg.apiKey.isNotBlank()) b.header("Authorization", "Bearer ${cfg.apiKey}")
            val req = b.post(body.toRequestBody(mt)).build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@use ""
                val raw = r.body?.string() ?: return@use ""
                JSONObject(raw).optString("text", "")
                    .ifBlank { JSONObject(raw).optString("result", "") }
            }
        } catch (e: Exception) { "" }
    }
}
