package io.github.panizzutti.pitstop.data

import com.google.mlkit.genai.common.FeatureStatus
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal data class NanoState(
    val status: Int? = null,
    val checking: Boolean = true,
    val failed: Boolean = false,
    val received: Long = 0L,
    val size: Long = 0L,
)

/** Only AICore can say whether the required feature is usable. Never infer it from a package. */
internal class NanoAvailability(private val scope: CoroutineScope) {
    private val current = MutableStateFlow(NanoState())
    val state = current.asStateFlow()
    private var download: Job? = null
    private var check: Job? = null

    fun refresh() {
        if (download?.isActive == true || check?.isActive == true) return
        check = scope.launch {
            current.value = NanoState()
            current.value = NanoState(Scanner.status(), checking = false)
        }
    }

    fun install() {
        if (download?.isActive == true || current.value.status != FeatureStatus.DOWNLOADABLE) return
        download = scope.launch {
            current.value = NanoState(FeatureStatus.DOWNLOADING, checking = false)
            val failed =
                try {
                    Scanner.download { n, total ->
                        current.update { it.copy(received = n, size = total) }
                    }
                    false
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    true
                }
            val status = Scanner.status()
            current.value =
                NanoState(
                    status,
                    checking = false,
                    failed = failed && status != FeatureStatus.AVAILABLE,
                )
        }
    }
}
