package io.github.panizzutti.pitstop.data

import java.io.*
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.StateFlow

/** Round partial progress, but keep 100% for verification and completion. */
internal fun ModelState.percent(total: Long): Int =
    when {
        phase == ModelPhase.CHECKING || phase == ModelPhase.READY -> 100
        total <= 0 -> 0
        else -> ((bytes.coerceIn(0L, total) * 100 + total / 2) / total).toInt().coerceAtMost(99)
    }

internal interface ModelTransfer {
    val total: Long
    val state: StateFlow<ModelState>

    fun pause()

    fun failedStart()

    fun transfer(): Job?
}

/** Resume only the requested byte range. Callers verify the pinned digest before publishing. */
internal suspend fun receiveModel(
    url: String,
    total: Long,
    partial: File,
    progress: (Long) -> Unit,
) {
    val start = partial.length()
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.connectTimeout = 15000
    conn.readTimeout = 25000
    conn.setRequestProperty("Accept-Encoding", "identity")
    if (start > 0L) conn.setRequestProperty("Range", "bytes=$start-")
    try {
        val resume =
            when (conn.responseCode) {
                200 -> false
                206 -> {
                    check(
                        conn.getHeaderField("Content-Range") ==
                            "bytes $start-" + (total - 1) + "/" + total
                    )
                    true
                }
                else -> error("Model unavailable")
            }
        var written = if (resume) start else 0L
        check(conn.url.protocol == "https")
        conn.inputStream.buffered().use { input ->
            FileOutputStream(partial, resume).use { output ->
                val buffer = ByteArray(128 * 1024)
                var reported = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val size = input.read(buffer)
                    if (size == -1) break
                    written += size
                    check(size > 0 && written <= total)
                    output.write(buffer, 0, size)
                    if (written - reported >= 1024 * 1024) {
                        progress(written)
                        reported = written
                    }
                }
                output.fd.sync()
            }
        }
    } finally {
        conn.disconnect()
    }
}
