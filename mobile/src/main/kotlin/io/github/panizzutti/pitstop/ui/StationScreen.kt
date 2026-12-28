package io.github.panizzutti.pitstop.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import io.github.panizzutti.pitstop.stops.phoneTimeIfFresh
import kotlin.coroutines.resume
import kotlinx.coroutines.*

@SuppressLint("MissingPermission")
internal suspend fun position(
    ctx: Context,
    maxAgeMs: Long = 90_000,
    allowApproximate: Boolean = false,
): Location? =
    withTimeoutOrNull(20_000) {
        val lm = ctx.getSystemService(LocationManager::class.java)
        val fine =
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        val accuracy = if (allowApproximate) 5000f else 70f
        val available =
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).filter {
                (fine || it == LocationManager.NETWORK_PROVIDER) &&
                    it in lm.allProviders &&
                    lm.isProviderEnabled(it)
            }
        val last =
            available
                .mapNotNull { lm.getLastKnownLocation(it) }
                .filter {
                    it.phoneTimeIfFresh(maxAgeMs) != null && it.accuracy in 0.1f..accuracy
                }
                .minByOrNull { it.accuracy }
        if (last != null || available.isEmpty()) return@withTimeoutOrNull last
        suspendCancellableCoroutine { continuation ->
            val signal = CancellationSignal()
            continuation.invokeOnCancellation { signal.cancel() }
            LocationManagerCompat.getCurrentLocation(
                lm,
                available.first(),
                signal,
                ContextCompat.getMainExecutor(ctx),
            ) {
                if (continuation.isActive)
                    continuation.resume(
                        it?.takeIf { loc ->
                            loc.accuracy in .1f..accuracy && loc.phoneTimeIfFresh(maxAgeMs) != null
                        }
                    )
            }
        }
    }
