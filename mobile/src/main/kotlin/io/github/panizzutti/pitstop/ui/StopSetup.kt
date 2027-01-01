package io.github.panizzutti.pitstop.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.stops.StopService

/** Resume only an explicit opt-in, with a real vehicle and a visible activity. */
@Composable
internal fun ResumeStopDetection() {
    val u = LocalUi.current
    val watch = u.app.watch
    val enabled by watch.enabled.collectAsStateWithLifecycle()
    val stage by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val car = u.car?.id.takeIf { u.local.ready && !u.local.failed && !u.demo }
    LaunchedEffect(stage, enabled, car) {
        if (
            stage == Lifecycle.State.RESUMED &&
                enabled == true &&
                car != null &&
                !watch.running.value &&
                watch.status.value != "starting" &&
                watch.allowed()
        )
            StopService.action(u.app, "START")
    }
}

@Composable
internal fun StopSetup() {
    val u = LocalUi.current
    val t = LocalLang.current
    val watch = u.app.watch
    val enabled by watch.enabled.collectAsStateWithLifecycle()
    val running by watch.running.collectAsStateWithLifecycle()
    val status by watch.status.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    var requesting by rememberSaveable { mutableStateOf(false) }
    var denied by rememberSaveable { mutableStateOf(false) }
    val grant =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            requesting = false
            denied = !watch.allowed()
            if (
                !denied &&
                    watch.enabled.value == true &&
                    !watch.running.value &&
                    watch.status.value != "starting" &&
                    !u.demo &&
                    u.car != null
            )
                StopService.action(u.app, "START")
        }
    if (
        u.demo ||
            enabled == false ||
            running ||
            u.car == null ||
            u.link.active ||
            u.gps.car.isNotEmpty() ||
            u.inbox.active != null ||
            u.proposedStop.isNotEmpty() ||
            u.spotter.quick ||
            status == "starting"
    )
        return
    val missing = enabled == true && !watch.allowed() && !requesting
    if (enabled == true && !missing && status != "error" && !requesting) return
    Tile(padding = 14, gap = 7) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.AddLocationAlt, null, tint = Mint)
            Txt(
                t(if (missing) R.string.stop_resume else R.string.stop_start),
                16,
                White,
                FontWeight.Bold,
            )
        }
        Hint(
            t(
                when {
                    missing -> R.string.ps_grant_precise_location_notifications_and_full_photo
                    status == "error" ->
                        R.string.ps_monitoring_stopped_check_permissions_and_storage
                    else -> R.string.stop_body
                }
            )
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Primary(
                t(
                    if (denied && missing) R.string.ps_open_android_settings
                    else R.string.stop_grant
                ),
                modifier = Modifier.weight(1f),
                enabled = !requesting,
            ) {
                if (denied && missing) {
                    runCatching {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                ("package:" + context.packageName).toUri(),
                            )
                        )
                    }
                        .onFailure { u.go(Page.WATCH) }
                } else {
                    watch.photosOnOpen(true)
                    watch.enable(true)
                    if (watch.allowed()) StopService.action(u.app, "START")
                    else {
                        requesting = true
                        try {
                            grant.launch(watch.permissions().toTypedArray())
                        } catch (_: RuntimeException) {
                            requesting = false
                            denied = true
                        }
                    }
                }
            }
            TextButton(
                onClick = {
                    watch.photosOnOpen(false)
                    watch.enable(false)
                },
                enabled = !requesting,
            ) {
                Txt(t(R.string.stop_off), 14, Muted, FontWeight.Bold)
            }
        }
        if (!missing) {
            val photos = rememberPhotoAccess {
                watch.photosOnOpen(true)
                watch.enable(false)
                u.photoVisit++
            }
            TextButton(onClick = photos, enabled = !requesting) {
                Txt(t(R.string.photo_only), 14, Mint, FontWeight.Bold)
            }
        }
    }
}
