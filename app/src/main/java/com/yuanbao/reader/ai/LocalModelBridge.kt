package com.yuanbao.reader.ai

import com.yuanbao.reader.store.Store
import org.json.JSONObject

/**
 * 本机/自托管模型接入（中性通用组件）。
 *
 * 应用不内置任何模型权重或推理运行时；使用者可填写本机推理服务地址
 * （如 localhost 端口）与权重所在路径，CompanionClient 会直接走该端点。
 * 未配置时 AI 伴读按用户填写的远程 OpenAI 兼容端点工作。
 */
object LocalModelBridge {

    data class Config(
        val endpoint: String = "",
        val modelPath: String = "",
        val modelName: String = "",
        val enabled: Boolean = false
    ) {
        fun toJson() = JSONObject().apply {
            put("endpoint", endpoint); put("modelPath", modelPath)
            put("modelName", modelName); put("enabled", enabled)
        }
        companion object {
            fun from(o: JSONObject) = Config(
                o.optString("endpoint"), o.optString("modelPath"),
                o.optString("modelName"), o.optBoolean("enabled", false)
            )
        }
    }

    fun load(store: Store): Config = Config.from(store.raw("localmodel.json"))
    fun save(store: Store, c: Config) = store.saveRaw("localmodel.json", c.toJson())

    /** 启用本机端点时覆盖 AI 请求地址与模型名。 */
    fun apply(base: CompanionConfig, cfg: Config): CompanionConfig =
        if (cfg.enabled && cfg.endpoint.isNotBlank())
            base.copy(endpoint = cfg.endpoint,
                model = cfg.modelName.ifBlank { base.model })
        else base
}
