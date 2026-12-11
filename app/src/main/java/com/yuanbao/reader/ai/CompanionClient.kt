package com.yuanbao.reader.ai

import android.content.Context
import com.yuanbao.reader.store.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class CompanionConfig(
    val endpoint: String = "",
    val apiKey: String = "",
    val model: String = "",
    val enabled: Boolean = false
)

data class AiReply(val ok: Boolean, val text: String, val error: String = "")

/** AI 伴读：OpenAI 兼容 / 自托管端点，用户自带 Key，应用服务与端点由使用者自行配置。 */
class CompanionClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()
) {
    private val mt = "application/json; charset=utf-8".toMediaType()

    suspend fun chat(cfg: CompanionConfig, system: String, user: String, maxTokens: Int = 700): AiReply =
        withContext(Dispatchers.IO) {
            if (cfg.endpoint.isBlank() || cfg.model.isBlank())
                return@withContext AiReply(false, "", "请先在设置里填写 AI 端点与模型名")
            return@withContext try {
                val messages = JSONArray().apply {
                    put(JSONObject().put("role", "system").put("content", system))
                    put(JSONObject().put("role", "user").put("content", user.take(9000)))
                }
                val body = JSONObject().apply {
                    put("model", cfg.model); put("messages", messages)
                    put("max_tokens", maxTokens); put("temperature", 0.4)
                }.toString()
                val b = Request.Builder().url(cfg.endpoint)
                if (cfg.apiKey.isNotBlank()) b.header("Authorization", "Bearer ${cfg.apiKey}")
                val req = b.post(body.toRequestBody(mt)).build()
                client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string() ?: ""
                    if (!resp.isSuccessful) return@use AiReply(false, "", "HTTP ${resp.code}: ${raw.take(160)}")
                    val content = JSONObject(raw)
                        .optJSONArray("choices")?.optJSONObject(0)
                        ?.optJSONObject("message")?.optString("content")
                        ?: JSONObject(raw).optString("text", "")
                    AiReply(content.isNotBlank(), content.trim())
                }
            } catch (e: Exception) { AiReply(false, "", e.message ?: "请求失败") }
        }

    /**
     * SSE 流式输出：逐 delta emit，界面可以边生成边显示，不必等整段返回。
     * 兼容 OpenAI /chat/completions 的 `stream: true`（data: {...} / [DONE]）。
     * 非流式端点若忽略 stream 参数返回整包 JSON，也会作为一次性 delta 兜底。
     */
    fun chatStream(
        cfg: CompanionConfig,
        system: String,
        user: String,
        maxTokens: Int = 700
    ): Flow<String> = flow {
        if (cfg.endpoint.isBlank() || cfg.model.isBlank()) {
            emit("[未配置端点与模型名]"); return@flow
        }
        try {
            val messages = JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", system))
                put(JSONObject().put("role", "user").put("content", user.take(9000)))
            }
            val body = JSONObject().apply {
                put("model", cfg.model); put("messages", messages)
                put("max_tokens", maxTokens); put("temperature", 0.4)
                put("stream", true)
            }.toString()
            val b = Request.Builder().url(cfg.endpoint)
            if (cfg.apiKey.isNotBlank()) b.header("Authorization", "Bearer ${cfg.apiKey}")
            b.header("Accept", "text/event-stream")
            val req = b.post(body.toRequestBody(mt)).build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body
                if (!resp.isSuccessful || raw == null) {
                    emit("[HTTP ${resp.code}: ${raw?.string()?.take(160) ?: "无响应体"}]")
                    return@use
                }
                val contentType = raw.contentType()?.toString().orEmpty()
                if (!contentType.contains("event-stream", true)) {
                    // 端点忽略 stream 参数：按普通 JSON 一次性返回
                    val text = raw.string()
                    val content = JSONObject(text).optJSONArray("choices")
                        ?.optJSONObject(0)?.optJSONObject("message")?.optString("content")
                        ?: JSONObject(text).optString("text", "")
                    if (content.isNotBlank()) emit(content.trim())
                    return@use
                }
                raw.charStream().buffered().use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (!line.startsWith("data:")) continue
                        val data = line.removePrefix("data:").trim()
                        if (data == "[DONE]" || data.isEmpty()) {
                            if (data == "[DONE]") break else continue
                        }
                        val delta = try {
                            val o = JSONObject(data)
                            o.optJSONArray("choices")?.optJSONObject(0)
                                ?.optJSONObject("delta")?.optString("content")
                                ?: o.optString("text", "")
                        } catch (e: Exception) { "" }
                        if (delta.isNotEmpty()) emit(delta)
                    }
                }
            }
        } catch (e: Exception) {
            emit("[流式请求失败：${e.message ?: "未知错误"}]")
        }
    }.flowOn(Dispatchers.IO)

    fun summarizeStream(cfg: CompanionConfig, text: String) = chatStream(cfg,
        "你是严谨的中文阅读助手。只基于用户给出的原文，用简体中文写 3~5 条要点摘要，不臆造情节。",
        "请摘要以下章节：\n\n$text", 600)

    suspend fun summarize(cfg: CompanionConfig, text: String) = chat(cfg,
        "你是严谨的中文阅读助手。只基于用户给出的原文，用简体中文写 3~5 条要点摘要，不臆造情节。",
        "请摘要以下章节：\n\n$text", 600)

    suspend fun translate(cfg: CompanionConfig, text: String, target: String = "英文") = chat(cfg,
        "你是文学翻译助手。忠实翻译，保留段落结构，不添加解释。",
        "把下面这段翻译成$target：\n\n$text", 1200)

    suspend fun characters(cfg: CompanionConfig, text: String) = chat(cfg,
        "你是文本分析助手。只输出 JSON 数组，每个元素含 name、role、relations 三个字段；" +
            "relations 是字符串数组，描述该角色与其他角色的关系。不要输出 JSON 之外的任何文字。",
        "提取以下章节的人物关系：\n\n$text", 900)

    suspend fun ask(cfg: CompanionConfig, quote: String, question: String) = chat(cfg,
        "你是阅读伴侣。结合引文回答问题，若引文不足以回答就明确说不知道，不编造。",
        "引文：\n$quote\n\n问题：$question", 600)

    suspend fun explain(cfg: CompanionConfig, phrase: String, context: String) = chat(cfg,
        "你是汉语词典与文学注释助手。解释词语在文中的含义、出处与用法，简洁。",
        "上下文：$context\n\n请解释：$phrase", 400)
}

object CompanionSettings {
    private const val KEY = "companion.json"

    fun load(store: Store): CompanionConfig {
        val o = store.raw(KEY)
        val base = CompanionConfig(
            o.optString("endpoint"), o.optString("apiKey"), o.optString("model"),
            o.optBoolean("enabled", false)
        )
        // 使用者启用本机/自托管推理端点时自动覆盖，所有 AI 调用点无需改动
        return LocalModelBridge.apply(base, LocalModelBridge.load(store))
    }

    fun save(store: Store, c: CompanionConfig) {
        store.saveRaw(KEY, JSONObject().apply {
            put("endpoint", c.endpoint); put("apiKey", c.apiKey)
            put("model", c.model); put("enabled", c.enabled)
        })
    }
}
