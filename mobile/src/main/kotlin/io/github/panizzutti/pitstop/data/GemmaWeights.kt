package io.github.panizzutti.pitstop.data

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Process
import java.io.*
import java.security.MessageDigest
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal const val GEMMA_BYTES = 2_588_147_712L
internal const val GEMMA_SHA256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c"
private const val WEIGHTS =
    "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/6e5c4f1e395deb959c494953478fa5cec4b8008f/gemma-4-E2B-it.litertlm"
internal val Context.gemmaFile
    get() = File(noBackupFilesDir, "gemma-4-e2b-" + GEMMA_SHA256.take(12) + ".litertlm")
internal val Context.gemmaCache
    get() = File(cacheDir, "gemma")

internal enum class ModelPhase {
    UNSUPPORTED,
    ABSENT,
    PAUSED,
    GETTING,
    CHECKING,
    READY,
    FAILED,
    SPACE,
}

internal data class ModelState(val phase: ModelPhase, val bytes: Long = 0)

/**
 * Explicit, resumable download. Never executed by a scan. The only installable file is the pinned
 * gallery release, checksum verified before an atomic rename in private storage.
 */
internal class GemmaWeights(private val app: Context, private val scope: CoroutineScope) :
    ModelTransfer {
    override val total = GEMMA_BYTES
    private val target = app.gemmaFile
    private val partial = File(target.path + ".partial")
    private val supported =
        Build.VERSION.SDK_INT >= 28 &&
            Process.is64Bit() &&
            Build.SUPPORTED_ABIS.any { it == "arm64-v8a" || it == "x86_64" }
    val recommended by lazy {
        val info = ActivityManager.MemoryInfo()
        app.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        info.totalMem >= 7_000_000_000L
    }

    private fun saved() =
        when {
            !supported -> ModelState(ModelPhase.UNSUPPORTED)
            target.length() == GEMMA_BYTES -> ModelState(ModelPhase.READY, GEMMA_BYTES)
            partial.length() > 0L -> ModelState(ModelPhase.PAUSED, partial.length())
            else -> ModelState(ModelPhase.ABSENT)
        }

    private val _state = MutableStateFlow(saved())
    override val state = _state.asStateFlow()
    private var job: Job? = null
    val ready
        get() = state.value.phase == ModelPhase.READY

    override fun pause() {
        job?.cancel()
        if (job?.isCompleted != false && !ready) _state.value = saved()
    }

    override fun failedStart() {
        if (!ready && job?.isCompleted != false)
            _state.value = ModelState(ModelPhase.FAILED, partial.length())
    }

    fun remove() {
        if (job?.isCompleted == false) return
        job =
            scope.launch(Dispatchers.IO) {
                target.delete()
                partial.delete()
                app.gemmaCache.deleteRecursively()
                _state.value = saved()
            }
    }

    fun download() {
        if (!supported || ready || job?.isCompleted == false) return
        _state.value = ModelState(ModelPhase.GETTING, partial.length())
        try {
            app.startForegroundService(
                android.content.Intent(app, ModelDownloadService::class.java)
            )
        } catch (_: RuntimeException) {
            _state.value = ModelState(ModelPhase.FAILED, partial.length())
        }
    }

    // Reserve room for the first inference without evicting other apps' cached files.
    @android.annotation.SuppressLint("UsableSpace")
    override fun transfer(): Job? {
        if (!supported || ready || job?.isCompleted == false) return job
        job =
            scope.launch(Dispatchers.IO) {
                try {
                    if (partial.length() > GEMMA_BYTES) check(partial.delete())
                    if (
                        app.noBackupFilesDir.usableSpace <
                            GEMMA_BYTES - partial.length() + 1300L * 1024 * 1024
                    ) {
                        _state.value = ModelState(ModelPhase.SPACE, partial.length())
                        return@launch
                    }
                    _state.value = ModelState(ModelPhase.GETTING, partial.length())
                    if (partial.length() < GEMMA_BYTES)
                        receiveModel(WEIGHTS, GEMMA_BYTES, partial) {
                            _state.value = ModelState(ModelPhase.GETTING, it)
                        }
                    check(partial.length() == GEMMA_BYTES)
                    _state.value = ModelState(ModelPhase.CHECKING, GEMMA_BYTES)
                    if (!verified(partial, GEMMA_SHA256)) {
                        partial.delete()
                        error("Invalid model")
                    }
                    ensureActive()
                    check(partial.renameTo(target))
                    _state.value = saved()
                } catch (e: CancellationException) {
                    _state.value = saved()
                    throw e
                } catch (_: Exception) {
                    _state.value = ModelState(ModelPhase.FAILED, partial.length())
                }
            }
        return job
    }

    companion object {
        internal suspend fun verified(file: File, expected: String): Boolean {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buffer)
                    if (n == -1) break
                    digest.update(buffer, 0, n)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) } == expected
        }
    }
}
