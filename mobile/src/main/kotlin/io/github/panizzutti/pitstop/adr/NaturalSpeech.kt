package io.github.panizzutti.pitstop.adr

import ai.onnxruntime.*
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.text.Normalizer
import java.util.Random
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*

/** Sentence boundaries first. A short first phrase lets the reader start while the rest renders. */
internal fun speechPhrases(text: String): List<String> {
    val result = mutableListOf<String>()
    var rest = text.replace(Regex("\\s+"), " ").trim()
    while (rest.isNotEmpty()) {
        val limit = if (result.isEmpty()) 86 else 158
        if (rest.length <= limit) {
            result += rest
            break
        }
        val head = rest.take(limit + 1)
        val whole = head.lastIndexOfAny(listOf(". ", "! ", "? "))
        val pause = head.lastIndexOfAny(listOf(", ", ": ", "; "))
        val end =
            when {
                whole >= 20 -> whole + 1
                pause >= 30 -> pause + 1
                whole >= 0 -> whole + 1
                else -> head.lastIndexOf(' ').takeIf { it > 0 } ?: limit
            }
        result += rest.substring(0, end).trim()
        rest = rest.substring(end).trimStart()
    }
    return result
}

private class Resources : AutoCloseable {
    private val objects = ArrayList<AutoCloseable>()

    fun <T : AutoCloseable> keep(obj: T): T = obj.also(objects::add)

    override fun close() {
        for (resource in objects.asReversed()) try {
            resource.close()
        } catch (_: Exception) {
            /* Continue releasing the remaining native tensors. */
        }
    }
}

/**
 * Supertonic 3, batch size one. Tensor dimensions belong to the immutable model revision in
 * VoicePack. The four CPU sessions live for one reading and are released even if focus is lost.
 */
internal object NaturalSpeech {
    const val SAMPLE_RATE = 44100
    private const val FRAME = 512 * 6
    private const val WIDTH = 24 * 6
    private const val STEPS = 6
    private val lock = Mutex()

    /** Bound the queue to one phrase beyond the current AudioTrack write. */
    fun render(
        root: File,
        style: String,
        language: String,
        text: String,
        rate: Float,
    ): Flow<FloatArray> = flow {
        require(style in listOf("M1", "M4", "F1", "F4") && language in listOf("it", "en"))
        lock.withLock {
            Resources().use { lifetime ->
                val speaker = Speaker(root, style, lifetime)
                for (phrase in speechPhrases(text)) {
                    currentCoroutineContext().ensureActive()
                    emit(speaker.line(phrase, language, rate))
                }
            }
        }
    }
        .buffer(1)
        .flowOn(Dispatchers.Default)

    private class Speaker(val root: File, style: String, lifetime: Resources) {
        private val env = OrtEnvironment.getEnvironment().apply { setTelemetry(false) }
        private val options =
            lifetime.keep(OrtSession.SessionOptions()).apply {
                setIntraOpNumThreads(3)
                setInterOpNumThreads(1)
                addConfigEntry("session.intra_op.allow_spinning", "0")
                setMemoryPatternOptimization(false)
            }

        private fun model(name: String) =
            env.createSession(File(root, "onnx/" + name + ".onnx").path, options)

        private val timing = lifetime.keep(model("duration_predictor"))
        private val encoder = lifetime.keep(model("text_encoder"))
        private val acoustic = lifetime.keep(model("vector_estimator"))
        private val vocoder = lifetime.keep(model("vocoder"))
        private val index =
            File(root, "onnx/unicode_indexer.json")
                .readText()
                .trim()
                .removeSurrounding("[", "]")
                .split(',')
                .map { it.trim().toInt() }
                .toIntArray()
        private val profile =
            Json.parseToJsonElement(File(root, "voice_styles/" + style + ".json").readText())
                .jsonObject
        private val voice = lifetime.keep(styleTensor("style_ttl", 50, 256))
        private val speed = lifetime.keep(styleTensor("style_dp", 8, 16))
        private val steps = lifetime.keep(floats(floatArrayOf(STEPS.toFloat()), 1))

        private fun styleTensor(key: String, rows: Long, columns: Long): OnnxTensor {
            val table =
                profile.getValue(key).jsonObject.getValue("data").jsonArray.single().jsonArray
            val data = FloatArray((rows * columns).toInt())
            var i = 0
            for (row in table) for (x in row.jsonArray) data[i++] = x.jsonPrimitive.float
            require(i == data.size)
            return floats(data, 1, rows, columns)
        }

        private fun floats(data: FloatArray, vararg dims: Long) =
            OnnxTensor.createTensor(env, FloatBuffer.wrap(data), dims)

        private fun tokens(phrase: String, language: String): LongArray {
            val introduction =
                when {
                    phrase.startsWith("Codice ") -> "Codice, " + phrase.removePrefix("Codice ")
                    phrase.startsWith("Code ") -> "Code, " + phrase.removePrefix("Code ")
                    else -> phrase
                }
            val cleaned =
                Normalizer.normalize(introduction, Normalizer.Form.NFKD)
                    .replace('’', '\'')
                    .replace('‘', '\'')
                    .replace('“', '"')
                    .replace('”', '"')
                    .replace('–', '-')
                    .replace('—', '-')
                    .replace('<', ' ')
                    .replace('>', ' ')
            val line = if (cleaned.last() in ".!?,:;") cleaned else cleaned + "."
            val tagged = "<" + language + ">" + line + "</" + language + ">"
            return LongArray(tagged.length) {
                val id = index[tagged[it].code]
                (if (id >= 0) id else index[' '.code]).toLong()
            }
        }

        suspend fun line(phrase: String, language: String, rate: Float): FloatArray =
            Resources().use { r ->
                val ids = tokens(phrase, language)
                val length = ids.size.toLong()
                val tokens =
                    r.keep(
                        OnnxTensor.createTensor(env, LongBuffer.wrap(ids), longArrayOf(1, length))
                    )
                val mask = r.keep(floats(FloatArray(ids.size) { 1f }, 1, 1, length))
                val input = mapOf("text_ids" to tokens, "text_mask" to mask)
                val seconds =
                    timing.run(input + ("style_dp" to speed)).use { output ->
                        (output[0] as OnnxTensor).floatBuffer.get(0) / rate.coerceIn(.8f, 1.3f)
                    }
                require(seconds in .05f..27f)
                val samples = (seconds * SAMPLE_RATE).toInt()
                val frames = (samples + FRAME - 1) / FRAME
                val embedding = r.keep(encoder.run(input + ("style_ttl" to voice)))[0] as OnnxTensor
                val active = r.keep(floats(FloatArray(frames) { 1f }, 1, 1, frames.toLong()))
                val fixed =
                    mapOf(
                        "text_emb" to embedding,
                        "style_ttl" to voice,
                        "text_mask" to mask,
                        "latent_mask" to active,
                        "total_step" to steps,
                    )
                val random = Random(128)
                var latent =
                    r.keep(
                        floats(
                            FloatArray(WIDTH * frames) { random.nextGaussian().toFloat() },
                            1,
                            WIDTH.toLong(),
                            frames.toLong(),
                        )
                    )
                repeat(STEPS) { i ->
                    currentCoroutineContext().ensureActive()
                    floats(floatArrayOf(i.toFloat()), 1).use { step ->
                        val next =
                            r.keep(
                                acoustic.run(
                                    fixed + mapOf("noisy_latent" to latent, "current_step" to step)
                                )
                            )
                        latent = next[0] as OnnxTensor
                    }
                }
                currentCoroutineContext().ensureActive()
                vocoder.run(mapOf("latent" to latent)).use { result ->
                    val sound = (result[0] as OnnxTensor).floatBuffer
                    val count = minOf(sound.remaining(), samples)
                    require(count > 0)
                    val data = FloatArray(count + SAMPLE_RATE * 14 / 100)
                    sound.get(data, 0, count)
                    for (i in 0 until count) {
                        require(data[i].isFinite())
                        data[i] = data[i].coerceIn(-1f, 1f)
                    }
                    data
                }
            }
    }
}
