package com.yuanbao.reader.tts

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * HttpTTS：用户自建/自托管朗读服务，端点与凭据全部由用户填写，应用不预置任何服务。
 * 约定 POST JSON {"text":..., "rate":..., "voice":...}，响应为音频二进制（mp3/wav/ogg）。
 */
class HttpTtsEngine(
    private val endpoint: String,
    private val apiKey: String = "",
    private val voice: String = "",
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
) {
    private val jsonMt = "application/json; charset=utf-8".toMediaType()

    suspend fun synthesize(text: String, rate: Float = 1.0f): ByteArray? = withContext(Dispatchers.IO) {
        if (endpoint.isBlank()) return@withContext null
        return@withContext try {
            val body = JSONObject().apply {
                put("text", text.take(1200)); put("rate", rate.toDouble()); put("voice", voice)
            }.toString()
            val b = Request.Builder().url(endpoint)
            if (apiKey.isNotBlank()) b.header("Authorization", "Bearer $apiKey")
            val req = b.post(body.toRequestBody(jsonMt)).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.bytes()
            }
        } catch (e: Exception) { null }
    }

    /**
     * 分块流式读取：服务端以 chunked / SSE 音频流返回时，不必等整段合成完成。
     * 界面可边收边写临时文件，收完即可播放；与 synthesize() 共享同一套请求约定。
     */
    fun synthesizeStream(text: String, rate: Float = 1.0f): Flow<ByteArray> = flow {
        if (endpoint.isBlank()) return@flow
        val body = JSONObject().apply {
            put("text", text.take(1200)); put("rate", rate.toDouble()); put("voice", voice)
            put("stream", true)
        }.toString()
        val b = Request.Builder().url(endpoint)
        if (apiKey.isNotBlank()) b.header("Authorization", "Bearer $apiKey")
        b.header("Accept", "audio/mpeg, audio/wav, audio/ogg, application/octet-stream")
        val req = b.post(body.toRequestBody(jsonMt)).build()
        try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val stream = resp.body?.byteStream() ?: return@use
                val buf = ByteArray(8192)
                while (true) {
                    val n = stream.read(buf)
                    if (n <= 0) break
                    emit(buf.copyOf(n))
                }
            }
        } catch (e: Exception) { }
    }.flowOn(Dispatchers.IO)
}
