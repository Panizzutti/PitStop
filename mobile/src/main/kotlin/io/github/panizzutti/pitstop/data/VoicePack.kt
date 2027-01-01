package io.github.panizzutti.pitstop.data

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal const val VOICE_SOURCE = "https://huggingface.co/Supertone/supertonic-3"
private const val VERSION = "3cadd1ee6394adea1bd021217a0e650ede09a323"
internal const val VOICE_LICENSE = "$VOICE_SOURCE/blob/$VERSION/LICENSE"
internal val voiceIds = listOf("M1", "M4", "F1", "F4")

private data class Part(val path: String, val size: Long, val sha: String)

private val components =
    listOf(
        Part(
            "onnx/duration_predictor.onnx",
            3700147L,
            "c3eb91414d5ff8a7a239b7fe9e34e7e2bf8a8140d8375ffb14718b1c639325db",
        ),
        Part(
            "onnx/text_encoder.onnx",
            36416150L,
            "c7befd5ea8c3119769e8a6c1486c4edc6a3bc8365c67621c881bbb774b9902ff",
        ),
        Part(
            "onnx/unicode_indexer.json",
            277676L,
            "9bf7346e43883a81f8645c81224f786d43c5b57f3641f6e7671a7d6c493cb24f",
        ),
        Part(
            "onnx/vector_estimator.onnx",
            256534781L,
            "883ac868ea0275ef0e991524dc64f16b3c0376efd7c320af6b53f5b780d7c61c",
        ),
        Part(
            "onnx/vocoder.onnx",
            101424195L,
            "085de76dd8e8d5836d6ca66826601f615939218f90e519f70ee8a36ed2a4c4ba",
        ),
        Part(
            "voice_styles/F1.json",
            292046L,
            "bbdec6ee00231c2c742ad05483df5334cab3b52fda3ba38e6a07059c4563dbc2",
        ),
        Part(
            "voice_styles/F4.json",
            291808L,
            "c2fa764c1225a76dfc3e2c73e8aa4f70d9ee48793860eb34c295fff01c2e032b",
        ),
        Part(
            "voice_styles/M1.json",
            291748L,
            "e35604687f5d23694b8e91593a93eec0e4eca6c0b02bb8ed69139ab2ea6b0a5b",
        ),
        Part(
            "voice_styles/M4.json",
            291522L,
            "ca8eefad4fcd989c9379032ff3e50738adc547eeb5e221b82593a6d7b3bac303",
        ),
    )

/** One shared acoustic model, four styles and both languages. Only a tap starts the download. */
internal class VoicePack(private val app: Context, private val scope: CoroutineScope) :
    ModelTransfer {
    internal val root = File(app.noBackupFilesDir, "supertonic-" + VERSION.take(12))

    private fun Part.file() = File(root, path)

    private fun Part.temp() = File(root, path + ".partial")

    private val supported =
        Process.is64Bit() && Build.SUPPORTED_ABIS.any { it == "arm64-v8a" || it == "x86_64" }
    override val total = components.sumOf { it.size }
    private var job: Job? = null

    private fun saved(): ModelState {
        if (!supported) return ModelState(ModelPhase.UNSUPPORTED)
        var complete = true
        val bytes = components.sumOf {
            if (it.file().length() == it.size) it.size
            else {
                complete = false
                it.temp().length().coerceAtMost(it.size)
            }
        }
        return ModelState(
            when {
                complete -> ModelPhase.READY
                bytes > 0L -> ModelPhase.PAUSED
                else -> ModelPhase.ABSENT
            },
            bytes,
        )
    }

    private val progress = MutableStateFlow(saved())
    override val state = progress.asStateFlow()
    val ready
        get() = state.value.phase == ModelPhase.READY

    private val busy
        get() = job?.isCompleted == false

    override fun pause() {
        job?.cancel()
        if (!busy) progress.value = saved()
    }

    override fun failedStart() {
        if (!busy && !ready) progress.value = saved().copy(phase = ModelPhase.FAILED)
    }

    fun download() {
        if (!supported || busy || ready) return
        progress.value = progress.value.copy(phase = ModelPhase.GETTING)
        try {
            app.startForegroundService(Intent(app, VoiceDownloadService::class.java))
        } catch (_: RuntimeException) {
            failedStart()
        }
    }

    fun remove() {
        if (busy) return
        job =
            scope.launch(Dispatchers.IO) {
                root.deleteRecursively()
                progress.value = saved()
            }
    }

    @android.annotation.SuppressLint("UsableSpace")
    override fun transfer(): Job? {
        if (!supported || busy || ready) return job
        job =
            scope.launch(Dispatchers.IO) {
                try {
                    val current = saved()
                    if (
                        app.noBackupFilesDir.usableSpace < total - current.bytes + 64L * 1024 * 1024
                    ) {
                        progress.value = current.copy(phase = ModelPhase.SPACE)
                        return@launch
                    }
                    var bytes =
                        components.filter { it.file().length() == it.size }.sumOf { it.size }
                    for (part in components) {
                        ensureActive()
                        if (part.file().length() == part.size) continue
                        val partial = part.temp()
                        partial.parentFile?.mkdirs()
                        if (partial.length() > part.size) check(partial.delete())
                        progress.value = ModelState(ModelPhase.GETTING, bytes + partial.length())
                        if (partial.length() < part.size) {
                            receiveModel(
                                "$VOICE_SOURCE/resolve/$VERSION/" + part.path,
                                part.size,
                                partial,
                            ) {
                                progress.value = ModelState(ModelPhase.GETTING, bytes + it)
                            }
                        }
                        check(partial.length() == part.size)
                        if (bytes + part.size == total)
                            progress.value = ModelState(ModelPhase.CHECKING, total)
                        if (!GemmaWeights.verified(partial, part.sha)) {
                            partial.delete()
                            error("Invalid voice pack")
                        }
                        ensureActive()
                        check(partial.renameTo(part.file()))
                        bytes += part.size
                    }
                    progress.value = saved()
                } catch (e: CancellationException) {
                    progress.value = saved()
                    throw e
                } catch (_: Exception) {
                    progress.value = saved().copy(phase = ModelPhase.FAILED)
                }
            }
        return job
    }
}
