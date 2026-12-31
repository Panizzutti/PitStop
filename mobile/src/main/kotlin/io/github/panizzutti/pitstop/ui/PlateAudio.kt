package io.github.panizzutti.pitstop.ui

import android.content.Context
import android.media.*
import android.os.Handler
import android.os.Looper
import android.speech.tts.*
import androidx.compose.runtime.*
import io.github.panizzutti.pitstop.i18n.Language
import java.util.Locale
import kotlinx.coroutines.*

/** Android engines may disappear as we release them or lose focus. */
internal inline fun releaseVoiceResource(block: () -> Unit) {
    try {
        block()
    } catch (_: RuntimeException) {
        /* Already gone. */
    }
}

internal data class ReaderVoice(
    val id: String,
    val locale: Locale,
    val quality: Int,
    val latency: Int,
)

internal fun List<ReaderVoice>.ranked(language: Language): List<ReaderVoice> {
    val target = language.locale
    return filter { it.locale.language == target.language }
        .sortedWith(
            compareByDescending<ReaderVoice> { it.quality }
                .thenByDescending { it.locale.country == target.country }
                .thenBy { it.latency }
                .thenBy { it.id }
        )
}

/** A short utterance at a time. Only installed, offline voices are offered. */
@Stable
internal class PlateAudio(context: Context, private val scope: CoroutineScope) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var engine: TextToSpeech? = null
    private val manager = app.getSystemService(AudioManager::class.java)
    private val attributes =
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    private val focus =
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener({ change -> if (change < 0) stop() }, main)
            .build()
    private var focused = false
    private var closed = false
    private var attempt = 0
    private var token: String? = null
    private var timer: Job? = null
    private var voiceData = emptyList<Voice>()
    private var request: Triple<SpokenText, String, Float>? = null
    var choices by mutableStateOf(emptyList<ReaderVoice>())
        private set

    var preparing by mutableStateOf(false)
        private set

    var ready by mutableStateOf(false)
        private set

    var talking by mutableStateOf(false)
        private set

    var problem by mutableStateOf<Failure?>(null)
        private set

    enum class Failure {
        MISSING,
        LANGUAGE,
        AUDIO,
        ENGINE,
    }

    private fun fail(reason: Failure) {
        stop()
        problem = reason
    }

    private val progress =
        object : UtteranceProgressListener() {
            override fun onStart(id: String?) = Unit

            override fun onDone(id: String?) {
                finish(id, false)
            }

            @Deprecated("TTS also calls this callback on older engines")
            override fun onError(id: String?) {
                finish(id, true)
            }

            override fun onError(id: String?, errorCode: Int) {
                finish(id, true)
            }

            override fun onStop(id: String?, interrupted: Boolean) {
                finish(id, false)
            }

            private fun finish(id: String?, error: Boolean) {
                main.post {
                    if (!closed && id != null && id == token) {
                        if (error) fail(Failure.ENGINE)
                        else {
                            token = null
                            talking = false
                            timer?.cancel()
                            releaseFocus()
                        }
                    }
                }
            }
        }

    fun prepare() {
        if (closed || preparing || ready) return
        val current = ++attempt
        preparing = true
        problem = null
        releaseVoiceResource { engine?.shutdown() }
        engine = null
        try {
            engine =
                TextToSpeech(app) { code ->
                    main.post {
                        if (closed || current != attempt) return@post
                        val tts = engine
                        if (code != TextToSpeech.SUCCESS || tts == null) {
                            preparing = false
                            fail(Failure.MISSING)
                            return@post
                        }
                        tts.setOnUtteranceProgressListener(progress)
                        tts.setAudioAttributes(attributes)
                        scope.launch {
                            val options =
                                withContext(Dispatchers.IO) {
                                    runCatching {
                                            tts.voices.orEmpty().filter {
                                                !it.isNetworkConnectionRequired &&
                                                    !it.features
                                                        .orEmpty()
                                                        .contains(
                                                            TextToSpeech.Engine
                                                                .KEY_FEATURE_NOT_INSTALLED
                                                        ) &&
                                                    Language.fromCode(it.locale.language) != null
                                            }
                                        }
                                        .getOrDefault(emptyList())
                                }
                            if (closed || current != attempt) return@launch
                            voiceData = options
                            choices = options.map {
                                ReaderVoice(it.name, it.locale, it.quality, it.latency)
                            }
                            ready = true
                            preparing = false
                            playReady()
                        }
                    }
                }
        } catch (_: RuntimeException) {
            preparing = false
            fail(Failure.MISSING)
        }
        scope.launch {
            delay(10_000)
            if (!closed && current == attempt && preparing) {
                attempt++
                preparing = false
                fail(Failure.MISSING)
            }
        }
    }

    fun reload() {
        stop()
        ++attempt
        ready = false
        preparing = false
        choices = emptyList()
        voiceData = emptyList()
        prepare()
    }

    fun play(text: SpokenText, choice: String, rate: Float) {
        if (closed) return
        stop()
        problem = null
        request = Triple(text, choice, rate)
        talking = true
        if (ready) playReady() else prepare()
    }

    private fun playReady() {
        val (text, choice, speed) = request ?: return
        request = null
        val tts = engine ?: return fail(Failure.MISSING)
        val ranked = choices.ranked(text.language)
        val order = ranked.sortedByDescending { it.id == choice }
        val candidates = order.mapNotNull { item -> voiceData.firstOrNull { it.name == item.id } }
        if (candidates.isEmpty()) return fail(Failure.LANGUAGE)
        try {
            if (!candidates.any { tts.setVoice(it) == TextToSpeech.SUCCESS }) {
                fail(Failure.LANGUAGE)
                return
            }
            tts.setSpeechRate(speed)
            if (manager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                fail(Failure.AUDIO)
                return
            }
            focused = true
            token = text.token
            if (
                tts.speak(text.text, TextToSpeech.QUEUE_FLUSH, null, text.token) ==
                    TextToSpeech.ERROR
            ) {
                fail(Failure.ENGINE)
                return
            }
            timer = scope.launch {
                delay(85_000)
                if (token == text.token) fail(Failure.ENGINE)
            }
        } catch (_: RuntimeException) {
            fail(Failure.ENGINE)
        }
    }

    private fun releaseFocus() {
        if (focused) releaseVoiceResource { manager.abandonAudioFocusRequest(focus) }
        focused = false
    }

    fun stop() {
        timer?.cancel()
        token = null
        request = null
        if (talking) releaseVoiceResource { engine?.stop() }
        talking = false
        releaseFocus()
    }

    fun clearProblem() {
        problem = null
    }

    fun close() {
        closed = true
        ++attempt
        stop()
        releaseVoiceResource { engine?.shutdown() }
        engine = null
    }
}
