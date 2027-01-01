package io.github.panizzutti.pitstop.data

import com.google.ai.edge.litertlm.*

/** Owned by the private vision service. A fresh conversation prevents data crossing stops. */
internal class GemmaReader(model: String, cache: String) : AutoCloseable {
    private val engine =
        Engine(
            EngineConfig(
                modelPath = model,
                backend = Backend.CPU(threadCount = 3),
                visionBackend = Backend.CPU(threadCount = 3),
                maxNumTokens = 4096,
                maxNumImages = 3,
                cacheDir = cache,
            )
        )

    init {
        try {
            engine.initialize()
        } catch (e: Throwable) {
            try {
                engine.close()
            } catch (_: Throwable) {
                /* Preserve the initialization failure. */
            }
            throw e
        }
    }

    fun read(photos: List<ByteArray>, prompt: String): String {
        require(photos.size in 1..3)
        val parts = photos.map { Content.ImageBytes(it) } + Content.Text(prompt)
        val config =
            ConversationConfig(
                samplerConfig = SamplerConfig(topK = 1, topP = .95, temperature = .1),
                maxOutputToken = 480,
            )
        return engine.createConversation(config).use { conversation ->
            val response =
                conversation.sendMessage(
                    Contents.of(*parts.toTypedArray()),
                    extraContext = mapOf("enable_thinking" to false),
                )
            response.contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }
        }
    }

    override fun close() = engine.close()
}
