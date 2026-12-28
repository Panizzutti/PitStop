package io.github.panizzutti.pitstop.stops

import android.location.Location
import android.os.SystemClock

/**
 * Camera timestamps and OBD samples use the phone's clock. A location provider may have a different
 * wall clock. Android's elapsed realtime is shared by all providers and the device, including
 * during sleep. Convert the fix back to the phone's time only after checking its age so that an old
 * cached position cannot open a new window.
 */
internal fun Location.phoneTimeIfFresh(
    maxAgeMs: Long,
    nowNanos: Long = SystemClock.elapsedRealtimeNanos(),
    nowMs: Long = System.currentTimeMillis(),
): Long? {
    val stamp = elapsedRealtimeNanos
    if (stamp <= 0L || stamp > nowNanos) return null
    val delay = nowNanos - stamp
    if (delay > maxAgeMs * 1_000_000L) return null
    return (nowMs - delay / 1_000_000L).takeIf { it > 0L }
}
