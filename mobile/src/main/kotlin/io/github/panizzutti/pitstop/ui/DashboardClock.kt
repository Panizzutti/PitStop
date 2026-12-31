package io.github.panizzutti.pitstop.ui

import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

// A new reply can arrive after this second's timer tick. Compare to wall time at composition
// as well, so those fresh replies are not incorrectly classified as coming from the future.
internal val State<Long>.now: Long
    get() = maxOf(value, System.currentTimeMillis())

/** Expire stalled feeds even when an adapter or GPS stops delivering callbacks. */
@Composable
internal fun dashboardClock(): State<Long> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return produceState(System.currentTimeMillis(), lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = System.currentTimeMillis()
                delay(1_000)
            }
        }
    }
}
