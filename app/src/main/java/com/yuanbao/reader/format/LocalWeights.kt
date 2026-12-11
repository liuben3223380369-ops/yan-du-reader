package com.yuanbao.reader.format

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * 本机模型权重发现（完整版本）。
 *
 * 使用者把自己的权重文件放到应用私有目录 filesDir/models/ 下，这里按扩展名
 * 归类并生成可直接喂给 LocalModelBridge / OcrEngine 的端点配置。组件不打包
 * 任何权重，只负责「你放了就能用」这一步；推理仍走使用者自建/本机的端点。
 */
object LocalWeights {

    private val MODEL_EXT = setOf("gguf", "bin", "onnx", "tflite", "safetensors", "pt", "npz")

    data class Weight(val name: String, val path: String, val kind: String, val sizeMb: Double)

    fun dir(ctx: Context): File = File(ctx.filesDir, "models").apply { mkdirs() }

    fun scan(ctx: Context): List<Weight> = try {
        dir(ctx).listFiles().orEmpty().filter { it.isFile && it.extension.lowercase() in MODEL_EXT }
            .map { f ->
                val kind = when (f.extension.lowercase()) {
                    "onnx", "tflite" -> "ocr/vision"
                    else -> "llm"
                }
                Weight(f.nameWithoutExtension, f.absolutePath, kind,
                    f.length() / 1024.0 / 1024.0)
            }.sortedByDescending { it.sizeMb }
    } catch (_: Exception) { emptyList() }

    /** 生成给本机推理服务的配置；地址由使用者自己的服务决定，这里只填权重路径。 */
    fun config(ctx: Context, w: Weight, endpoint: String = "http://127.0.0.1:8080"): JSONObject =
        JSONObject().apply {
            put("enabled", true)
            put("endpoint", endpoint)
            put("modelPath", w.path)
            put("kind", w.kind)
            put("name", w.name)
        }

    fun summary(ctx: Context): String {
        val l = scan(ctx)
        return if (l.isEmpty()) "本机权重目录为空；把权重放进 filesDir/models/ 即可离线推理"
        else "本机权重 ${l.size} 个：" + l.joinToString("、") { "${it.name} (${"%.1f".format(it.sizeMb)}MB)" }
    }
}
