package io.github.panizzutti.pitstop.ui

import android.content.Context
import android.media.*
import android.os.Handler
import android.os.Looper
import android.speech.tts.*
import androidx.compose.runtime.*
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.adr.NaturalSpeech
import io.github.panizzutti.pitstop.adr.Rarity
import io.github.panizzutti.pitstop.i18n.Language
import java.io.File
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
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener({ change -> if (change < 0) stop() }, main)
            .build()
    private var focused = false
    private var closed = false
    private var attempt = 0
    private var token: String? = null
    private var timer: Job? = null
    private var rendering: Job? = null
    private var player: MediaPlayer? = null
    var sample by mutableStateOf<String?>(null)
        private set

    var fallback by mutableStateOf(false)
        private set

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

    private fun requestFocus(): Boolean {
        if (focused) return true
        focused = manager.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return focused
    }

    private fun cancelPreparation() {
        if (!preparing) return
        ++attempt
        preparing = false
        releaseVoiceResource { engine?.shutdown() }
        engine = null
    }

    /** Preview bundled samples even if Android has no installed speech engine. */
    fun preview(id: String, resource: Int) {
        if (closed) return
        stop()
        cancelPreparation()
        clearProblem()
        clip(resource, id)
    }

    // One player and one focus request for the entire cue + reading. A missing cue
    // must not suppress speech, and stop() invalidates even a late media callback.
    private fun clip(resource: Int, id: String? = null, then: (() -> Unit)? = null) {
        if (!runCatching { requestFocus() }.getOrDefault(false)) return fail(Failure.AUDIO)
        val demo =
            try {
                MediaPlayer().also { player = it }
            } catch (_: RuntimeException) {
                if (then == null) fail(Failure.AUDIO) else then()
                return
            }
        fun complete(error: Boolean = false) {
            if (closed || player !== demo) return
            player = null
            timer?.cancel()
            releaseVoiceResource { demo.release() }
            if (then != null) then() else if (error) fail(Failure.AUDIO) else stop()
        }
        try {
            demo.setAudioAttributes(attributes)
            app.resources.openRawResourceFd(resource).use { fd ->
                demo.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
            }
            sample = id
            talking = true
            demo.setOnCompletionListener { complete() }
            demo.setOnErrorListener { _, _, _ ->
                complete(error = true)
                true
            }
            // Completion starts the narration. Recover separately from a stalled
            // prepare or a missing completion callback, regardless of jingle length.
            fun watchdog(timeoutMs: Long) {
                if (then == null) return
                timer?.cancel()
                timer = scope.launch {
                    delay(timeoutMs)
                    complete(error = true)
                }
            }
            demo.setOnPreparedListener {
                if (player === it)
                    try {
                        watchdog(it.duration.toLong().takeIf { ms -> ms > 0 }?.plus(700L) ?: 3500L)
                        it.start()
                    } catch (_: RuntimeException) {
                        complete(error = true)
                    }
            }
            watchdog(1200L)
            demo.prepareAsync()
        } catch (_: Exception) {
            complete(error = true)
        }
    }

    fun play(
        text: SpokenText,
        choice: String,
        rate: Float,
        pack: File? = null,
        style: String = "",
    ) {
        if (closed) return
        stop()
        clearProblem()
        talking = true
        if (pack == null) return playAndroid(text, choice, rate)
        cancelPreparation()
        token = text.token
        val cue = cueFor(text)
        val cueDone = CompletableDeferred<Unit>()
        if (cue == null) cueDone.complete(Unit) else clip(cue) { cueDone.complete(Unit) }
        if (token != text.token) return
        renderNatural(text, choice, rate, pack, style, cueDone)
    }

    private fun cueFor(text: SpokenText): Int? =
        when (text.rarity) {
            Rarity.COMMON -> R.raw.cue_common
            Rarity.UNCOMMON -> R.raw.cue_uncommon
            Rarity.RARE -> R.raw.cue_rare
            Rarity.EPIC -> R.raw.cue_epic
            Rarity.LEGENDARY -> R.raw.cue_legendary
            null -> null
        }

    // Render in parallel with the melody. Only the first PCM write waits for it.
    private fun renderNatural(
        text: SpokenText,
        choice: String,
        rate: Float,
        pack: File,
        style: String,
        cueDone: Deferred<Unit>,
    ) {
        rendering = scope.launch {
            var started = false
            try {
                withTimeout(85_000) {
                    streamSpeech(pack, style, text, rate * 1.05f, attributes) {
                        cueDone.await()
                        if (closed || token != text.token) throw CancellationException()
                        if (!requestFocus()) throw IllegalStateException("Audio focus denied")
                        started = true
                    }
                }
                if (token == text.token) {
                    token = null
                    talking = false
                    releaseFocus()
                }
                return@launch
            } catch (_: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
            } catch (e: CancellationException) {
                throw e
            } catch (_: LinkageError) {
                // A missing native runtime must not block Android speech.
            } catch (_: Exception) {
                // A damaged pack can be removed and reinstalled.
            }
            if (closed || token != text.token) return@launch
            if (started) fail(Failure.AUDIO)
            else {
                token = null
                fallback = true
                prepare()
                cueDone.await()
                playAndroid(text.copy(rarity = null), choice, rate)
            }
        }
    }

    private fun playAndroid(text: SpokenText, choice: String, rate: Float) {
        request = Triple(text, choice, rate)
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
            if (!requestFocus()) {
                fail(Failure.AUDIO)
                return
            }
            token = text.token
            // Queue the earcon and text together. Android can synthesize while
            // the music plays. Only the final utterance ID releases audio focus.
            val queued =
                cueFor(text)?.let { res ->
                    val key = "pitstop-$res"
                    runCatching {
                            tts.addEarcon(key, app.packageName, res) == TextToSpeech.SUCCESS &&
                                tts.playEarcon(
                                    key,
                                    TextToSpeech.QUEUE_FLUSH,
                                    null,
                                    text.token + "-cue",
                                ) == TextToSpeech.SUCCESS
                        }
                        .getOrDefault(false)
                } == true
            val mode = if (queued) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH
            if (tts.speak(text.text, mode, null, text.token) == TextToSpeech.ERROR) {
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
        rendering?.cancel()
        rendering = null
        val old = player
        player = null
        sample = null
        releaseVoiceResource { old?.release() }
        timer?.cancel()
        token = null
        request = null
        if (talking) releaseVoiceResource { engine?.stop() }
        talking = false
        releaseFocus()
    }

    fun clearProblem() {
        fallback = false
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

/** Cancel a reading on mic use or focus loss without waiting for the audio device to drain. */
private suspend fun streamSpeech(
    pack: File,
    style: String,
    text: SpokenText,
    rate: Float,
    attrs: AudioAttributes,
    begin: suspend () -> Unit,
) =
    withContext(Dispatchers.IO) {
        val sampleRate = NaturalSpeech.SAMPLE_RATE
        val mono = AudioFormat.CHANNEL_OUT_MONO
        val pcm = AudioFormat.ENCODING_PCM_FLOAT
        val minBytes = AudioTrack.getMinBufferSize(sampleRate, mono, pcm)
        require(minBytes > 0)
        val track =
            AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setChannelMask(mono)
                        .setEncoding(pcm)
                        .build()
                )
                .setBufferSizeInBytes(maxOf(minBytes, sampleRate))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        var written = 0
        try {
            NaturalSpeech.render(pack, style, text.language.code, text.text, rate).collect { samples
                ->
                if (written == 0) {
                    withContext(Dispatchers.Main.immediate) { begin() }
                    track.play()
                }
                var offset = 0
                while (offset < samples.size) {
                    currentCoroutineContext().ensureActive()
                    val n =
                        track.write(
                            samples,
                            offset,
                            minOf(8192, samples.size - offset),
                            AudioTrack.WRITE_NON_BLOCKING,
                        )
                    check(n >= 0)
                    if (n == 0) delay(14)
                    offset += n
                    written += n
                }
            }
            check(written > 0)
            while (track.playbackHeadPosition < written) delay(25)
        } finally {
            releaseVoiceResource { track.pause() }
            releaseVoiceResource { track.flush() }
            releaseVoiceResource { track.release() }
        }
    }
