package io.github.panizzutti.pitstop.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.i18n.Language
import kotlinx.coroutines.delay

internal fun recognitionIntent(language: Language): Intent =
    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.locale.toLanguageTag())
        .putExtra(
            RecognizerIntent.EXTRA_PROMPT,
            language("UN number · one digit at a time", "Numero ONU · una cifra alla volta"),
        )
        .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)

internal enum class MicPhase {
    IDLE,
    STARTING,
    LISTENING,
    DECODING,
}

@Stable
internal class DigitMic(val s: Spotter, private val context: Context) {
    var phase by mutableStateOf(MicPhase.IDLE)
        private set

    var external by mutableStateOf(false)
    private var service: SpeechRecognizer? = null
    private var serial = 0

    fun cancel() {
        serial++
        val old = service
        service = null
        phase = MicPhase.IDLE
        releaseVoiceResource { old?.cancel() }
        releaseVoiceResource { old?.destroy() }
    }

    fun unavailable() {
        cancel()
        s.issue =
            s.interfaceLanguage(
                "Android speech input is unavailable. Try again or enter the number.",
                "Dettatura Android non disponibile. Riprova o digita il numero.",
            )
    }

    // Some devices provide a default RecognitionService but no dictation activity.
    fun startService() {
        cancel()
        val attempt = serial
        val epoch = s.voiceEpoch
        fun current() = attempt == serial && epoch == s.voiceEpoch
        phase = MicPhase.STARTING
        try {
            val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
            service = recognizer
            recognizer.setRecognitionListener(
                object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        if (current()) phase = MicPhase.LISTENING
                    }

                    override fun onBeginningOfSpeech() {
                        if (current()) phase = MicPhase.LISTENING
                    }

                    override fun onEndOfSpeech() {
                        if (current()) phase = MicPhase.DECODING
                    }

                    override fun onRmsChanged(value: Float) = Unit

                    override fun onBufferReceived(buf: ByteArray?) = Unit

                    override fun onEvent(eventType: Int, params: Bundle?) = Unit

                    override fun onPartialResults(partial: Bundle?) = Unit

                    override fun onError(error: Int) {
                        if (!current()) return
                        cancel()
                        if (
                            error == SpeechRecognizer.ERROR_NO_MATCH ||
                                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                        )
                            s.interpret(emptyList())
                        else unavailable()
                    }

                    override fun onResults(results: Bundle?) {
                        if (!current()) return
                        val answers =
                            results
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                .orEmpty()
                        cancel()
                        s.interpret(answers)
                    }
                }
            )
            recognizer.startListening(s.spokenIntent())
        } catch (_: RuntimeException) {
            unavailable()
        }
    }
}

internal class PlateVoice(
    val mic: DigitMic,
    val reader: PlateAudio,
    val dictate: () -> Unit,
    val install: () -> Unit,
)

@Composable
internal fun rememberPlateVoice(s: Spotter): PlateVoice {
    val context = LocalContext.current
    val app = context.applicationContext
    val t = LocalLang.current
    val scope = rememberCoroutineScope()
    val audio = remember(s) { PlateAudio(app, scope) }
    val mic = remember(s) { DigitMic(s, app) }
    var pendingEpoch by rememberSaveable { mutableLongStateOf(-1L) }
    val owner = LocalLifecycleOwner.current
    val stage by owner.lifecycle.currentStateFlow.collectAsState()

    fun unavailable() {
        mic.external = false
        s.issue = t(R.string.ps_speech_input_is_unavailable_enter_the_number)
    }

    val dialog =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result
            ->
            mic.external = false
            if (pendingEpoch != s.voiceEpoch) return@rememberLauncherForActivityResult
            pendingEpoch = -1L
            if (result.resultCode == Activity.RESULT_OK) {
                val alternatives =
                    result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS).orEmpty()
                s.interpret(alternatives)
            } else if (result.resultCode == Activity.RESULT_CANCELED) {
                if (s.quick) s.closeQuick()
            } else unavailable()
        }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (pendingEpoch != s.voiceEpoch) return@rememberLauncherForActivityResult
            pendingEpoch = -1L
            mic.external = false
            if (granted) mic.startService() else mic.unavailable()
        }
    val install =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            audio.reload()
        }
    fun dictate() {
        if (mic.phase != MicPhase.IDLE) {
            mic.cancel()
            return
        }
        if (s.writing || !s.canDictate || mic.external || pendingEpoch != -1L) return
        s.startCommand()
        audio.stop()
        audio.clearProblem()
        // Bind the Android engine during dictation, before a result needs speech.
        if (s.readAloud && (s.style.isEmpty() || !s.voicePack.ready)) audio.prepare()
        s.toRead = null
        s.issue = ""
        pendingEpoch = s.voiceEpoch
        try {
            // Let the user's normal Android provider choose its best recognition mode.
            mic.external = true
            dialog.launch(s.spokenIntent())
        } catch (_: RuntimeException) {
            mic.external = false
            if (!runCatching { SpeechRecognizer.isRecognitionAvailable(app) }.getOrDefault(false)) {
                pendingEpoch = -1L
                unavailable()
            } else if (
                context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
            ) {
                pendingEpoch = -1L
                mic.startService()
            } else
                try {
                    permission.launch(Manifest.permission.RECORD_AUDIO)
                } catch (_: RuntimeException) {
                    pendingEpoch = -1L
                    unavailable()
                }
        }
    }

    LaunchedEffect(s.voiceEpoch) {
        if (pendingEpoch != s.voiceEpoch) {
            pendingEpoch = -1L
            mic.external = false
        } else if (pendingEpoch != -1L) mic.external = true
    }
    DisposableEffect(s.voiceEpoch, mic) {
        onDispose {
            mic.cancel()
        }
    }
    DisposableEffect(owner, mic, audio) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                audio.stop()
                mic.cancel()
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            mic.cancel()
            audio.close()
        }
    }
    LaunchedEffect(mic.phase) {
        if (mic.phase != MicPhase.IDLE) {
            delay(17_000)
            mic.unavailable()
        }
    }
    LaunchedEffect(s.listen, s.canDictate, stage) {
        if (s.listen && s.canDictate && stage == Lifecycle.State.RESUMED) {
            s.listen = false
            dictate()
        }
    }
    LaunchedEffect(s.toRead, stage) {
        if (stage == Lifecycle.State.RESUMED) {
            s.toRead?.let { text ->
                s.toRead = null
                mic.cancel()
                audio.play(
                    text,
                    s.preferredVoice,
                    s.speed,
                    s.voicePack.root.takeIf { s.style.isNotEmpty() && s.voicePack.ready },
                    s.style,
                )
            }
        }
    }
    return PlateVoice(mic, audio, ::dictate) {
        try {
            install.launch(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA))
        } catch (_: RuntimeException) {
            s.issue = t(R.string.ps_choose_a_local_voice_in_android_text)
        }
    }
}
