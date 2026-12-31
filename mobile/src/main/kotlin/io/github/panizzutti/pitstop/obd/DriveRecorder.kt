package io.github.panizzutti.pitstop.obd

import io.github.panizzutti.pitstop.data.Drive
import io.github.panizzutti.pitstop.data.Reading

/** Decimate only the saved samples. Live integration runs before this boundary. */
internal class DriveRecorder(
    private val car: String,
    private val source: String,
    private val keepRpm: Boolean,
) {
    var drive: Drive? = null
        private set

    private var latest: Reading? = null

    fun push(point: Reading, codes: List<String>?): Drive? {
        val history = if (keepRpm) point else point.copy(rpm = null)
        if (!history.copy(motion = null).hasValues()) return null
        latest = history
        val prev = drive
        if (prev != null && history.at - prev.end < 15_000L) return null
        return append(history, codes)
    }

    private fun append(point: Reading, codes: List<String>?): Drive {
        val prev = drive
        val next =
            if (prev == null || prev.samples.size >= 1024)
                Drive(
                    car = car,
                    source = source,
                    samples = listOfNotNull(prev?.samples?.lastOrNull(), point),
                    codes = codes,
                )
            else prev.copy(samples = prev.samples + point)
        drive = next
        return next
    }

    fun finish(): Drive? {
        val prev = drive ?: return null
        val last = latest?.takeIf { it.at > prev.end } ?: return null
        return append(last, prev.codes)
    }
}
