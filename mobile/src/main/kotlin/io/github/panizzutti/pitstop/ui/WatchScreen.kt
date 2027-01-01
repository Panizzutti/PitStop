package io.github.panizzutti.pitstop.ui

import android.Manifest
import android.content.Intent
import android.location.Location
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.stops.*
import java.time.*
import kotlin.math.*
import kotlinx.coroutines.*

@Composable
fun WatchSettings() {
    val u = LocalUi.current
    val t = LocalLang.current
    val car = LocalCar.current
    val watch = u.app.watch
    val prefs = u.app.settings
    val active = u.inbox.active
    val running by watch.running.collectAsStateWithLifecycle()
    val tracking by watch.enabled.collectAsStateWithLifecycle()
    val status by watch.status.collectAsStateWithLifecycle()
    val photoLimit = rememberSliderState(prefs.getInt("limit", 10).toFloat(), 47, 2f..50f)
    var auto by remember { mutableStateOf(prefs.getBoolean("autoSave", true)) }
    var onOpen by remember { mutableStateOf(prefs.getBoolean("reviewOnOpen", true)) }
    var full by remember { mutableStateOf(prefs.getBoolean("autoFull", true)) }
    var live by remember { mutableStateOf(prefs.getBoolean("livePrices", false)) }
    var confirm by remember { mutableStateOf(false) }
    var adaptive by remember { mutableStateOf(watch.adaptive) }
    var skip by remember(active?.id) { mutableStateOf(false) }
    var denied by rememberSaveable { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(active?.started) {
        while (active != null) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    val stage by
        androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateFlow
            .collectAsState()
    LaunchedEffect(stage) {
        if (stage == androidx.lifecycle.Lifecycle.State.RESUMED && watch.allowed()) denied = false
    }
    fun start() {
        denied = false
        StopService.action(u.app, "START")
    }
    val grant =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (watch.allowed()) start() else denied = true
        }
    Screen {
        Tile {
            Setting(t(R.string.ps_detect_fuel_stops), car.name, running) {
                if (it) confirm = true else StopService.action(u.app, "STOP")
            }
            Hint(
                when (status) {
                    "starting" -> t(R.string.stop_starting)
                    "location" -> t(R.string.ps_waiting_for_a_precise_location_check_that)
                    "loading" -> t(R.string.ps_updating_the_station_list)
                    "offline" -> t(R.string.ps_mimit_unavailable_saved_places_and_manual_stops)
                    "local" -> t(R.string.ps_outside_italy_saved_stations_only)
                    "error" -> t(R.string.ps_monitoring_stopped_check_permissions_and_storage)
                    "window" -> t(R.string.ps_checking_new_camera_photos)
                    "ready" -> t(R.string.ps_active_waiting_for_a_stop)
                    else -> t(R.string.photo_auto_off)
                },
                if (running) Mint else Muted,
            )
            if (!running && (denied || (tracking == true && !watch.allowed()))) {
                Hint(
                    t(R.string.ps_grant_precise_location_notifications_and_full_photo),
                    Coral,
                )
                Secondary(
                    t(R.string.ps_open_android_settings),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    u.app.startActivity(
                        Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                ("package:" + u.app.packageName).toUri(),
                            )
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
        }
        if (active != null) {
            Tile {
                WindowStatus(active, now)
                Txt(
                    active.stations.firstOrNull()?.name ?: t(R.string.ps_manual_stop),
                    16,
                    White,
                    FontWeight.Bold,
                )
                Hint(
                    t(R.string.ps_photos_checked) +
                        " " +
                        active.seen.size +
                        "/" +
                        active.limit +
                        "  ·  " +
                        t(R.string.ps_relevant) +
                        " " +
                        active.windowHits.size
                )
                if (running) {
                    Primary(t(R.string.ps_finish_now), Icons.Rounded.DoneAll) {
                        StopService.action(u.app, "FINISH")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (active.end < active.started + MAX_MANUAL && now < active.end)
                            Secondary(
                                "+ 10 min",
                                Icons.Rounded.MoreTime,
                                Modifier.weight(1f),
                                Blue,
                            ) {
                                StopService.action(u.app, "EXTEND")
                            }
                        Secondary(
                            t(R.string.ps_skip_stop),
                            modifier = Modifier.weight(1f),
                            tint = Muted,
                        ) {
                            skip = true
                        }
                    }
                } else
                    Secondary(
                        t(R.string.ps_move_to_review),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        u.task { watch.finish(true) }
                    }
            }
        } else if (running)
            Secondary(
                t(R.string.ps_manual_stop_20_minutes),
                Icons.Rounded.Timer,
                Modifier.fillMaxWidth(),
            ) {
                StopService.action(u.app, "MANUAL")
            }
        AdaptiveSettings(adaptive, active != null) {
            adaptive = it
            prefs.edit { putBoolean("adaptiveStops", it) }
        }
        if (u.inbox.pending.isNotEmpty()) {
            Caption(t(R.string.ps_to_review), Coral)
            u.inbox.pending.forEach { batch ->
                Tile(padding = 12) {
                    ActionRow(
                        batch.matchingStation()?.name
                            ?: if (batch.stations.size > 1) t(R.string.ps_check_station)
                            else t(R.string.ps_fuel_stop),
                        t.time(batch.started) +
                            " · " +
                            t.count(R.plurals.photos, batch.windowHits.size),
                        Icons.Rounded.PhotoLibrary,
                        Coral,
                    ) {
                        u.reviewStop(batch)
                    }
                }
            }
        }
        Tile {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(
                    t(R.string.ps_latest_camera_photos),
                    16,
                    White,
                    FontWeight.Bold,
                    Modifier.weight(1f),
                )
                Tag("N = " + photoLimit.value.roundToInt(), Mint)
            }
            Slider(
                photoLimit,
                { photoLimit.value = it },
                onValueChangeFinished = {
                    prefs.edit { putInt("limit", photoLimit.value.roundToInt()) }
                },
            )
            RecentPhotoSettings()
            RecentPhotoButton()
            Hint(t(R.string.ps_only_new_camera_shots_from_the_stop))
            HorizontalDivider(color = Line)
            Setting(
                t(R.string.ps_save_verified_stops),
                t(R.string.ps_a_single_odometer_matching_amounts_and_a),
                auto,
            ) {
                auto = it
                prefs.edit { putBoolean("autoSave", it) }
            }
            Setting(
                t(R.string.ps_review_when_opening),
                t(R.string.ps_see_proposals_with_the_station_products_and),
                onOpen,
            ) {
                onOpen = it
                prefs.edit { putBoolean("reviewOnOpen", it) }
            }
            Setting(
                t(R.string.ps_assume_full_tank),
                t(R.string.ps_mark_only_the_last_photo_as_full),
                full,
            ) {
                full = it
                prefs.edit { putBoolean("autoFull", it) }
            }
            Setting(
                t(R.string.ps_check_live_prices),
                t(R.string.ps_send_nearby_station_ids_to_osservaprezzi_when),
                live,
            ) {
                live = it
                prefs.edit { putBoolean("livePrices", it) }
            }
        }
        SavedStations()
        Tile {
            Caption(t(R.string.station_it), Mint)
            Hint(t(R.string.ps_at_the_pump_take_one_photo_per))
            Hint(t(R.string.ps_location_monitoring_uses_battery_keep_the_notification))
            ActionRow(
                t(R.string.ps_explore_station_prices),
                "Osservaprezzi · MIMIT",
                Icons.Rounded.LocalGasStation,
            ) {
                u.go(Page.MAP)
            }
        }
    }
    if (skip && active != null)
        Confirm(
            t(R.string.ps_skip_this_stop),
            t(R.string.ps_pitstop_discards_this_draft_and_keeps_monitoring),
            t(R.string.ps_skip_stop),
            { skip = false },
            true,
        ) {
            StopService.action(u.app, "SKIP")
        }
    if (confirm)
        Confirm(
            t(R.string.ps_enable_detection),
            t(R.string.ps_pitstop_uses_precise_background_location_with_a) +
                if (adaptive) " " + t(R.string.ps_adaptive_mode_remembers_up_to_48_station) else "",
            t(R.string.ps_continue),
            { confirm = false },
        ) {
            watch.enable(true)
            if (watch.allowed()) start() else grant.launch(watch.permissions().toTypedArray())
        }
}

@Composable
private fun SavedStations() {
    val u = LocalUi.current
    val t = LocalLang.current
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("") }
    var locating by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<Location?>(null) }
    var remove by remember { mutableStateOf<Station?>(null) }
    var problem by remember { mutableStateOf("") }
    fun locate() {
        scope.launch {
            locating = true
            problem = ""
            val here = runCatching { position(u.app, 15_000) }.getOrNull()
            if (
                here == null || here.accuracy !in 0.1f..65f || here.phoneTimeIfFresh(20_000) == null
            )
                problem = t(R.string.ps_couldnt_get_a_precise_fix_check_gps)
            else if (u.inbox.places.any { it.distance(here.latitude, here.longitude) < 35 })
                problem = t(R.string.ps_you_already_saved_a_station_here)
            else found = here
            locating = false
        }
    }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (it[Manifest.permission.ACCESS_FINE_LOCATION] == true) locate()
            else problem = t(R.string.ps_allow_precise_location_for_this_action)
        }

    Tile {
        Caption(t(R.string.ps_my_stations), Mint)
        Hint(t(R.string.ps_missing_a_station_or_travelling_abroad_save))
        u.inbox.places.forEach { station ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(station.name, 15, White, FontWeight.Bold, Modifier.weight(1f))
                IconButton({ remove = station }) {
                    Icon(
                        Icons.Rounded.Delete,
                        t(R.string.ps_remove) + " " + station.name,
                        tint = Coral,
                    )
                }
            }
        }
        if (problem.isNotEmpty()) Hint(problem, Coral)
        Secondary(
            if (locating) t(R.string.ps_locating) else t(R.string.ps_add_at_my_location),
            Icons.Rounded.AddLocationAlt,
            Modifier.fillMaxWidth(),
            enabled = !locating && !u.busy,
        ) {
            permission.launch(
                arrayOf(
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                )
            )
        }
    }
    found?.let { here ->
        AlertDialog(
            onDismissRequest = { found = null },
            containerColor = Panel,
            title = { Txt(t(R.string.ps_save_this_station), 21, White, FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Input(name, { name = it.take(80) }, t(R.string.ps_station_name_1))
                    Hint(t(R.string.ps_gps_accuracy) + " ± " + here.accuracy.roundToInt() + " m")
                }
            },
            dismissButton = { TextButton({ found = null }) { Text(t(R.string.ps_cancel)) } },
            confirmButton = {
                TextButton(
                    {
                        val label = name.trim()
                        found = null
                        u.task {
                            u.app.watch.addPlace(label, here.latitude, here.longitude)
                            name = ""
                            u.message(t(R.string.ps_station_saved))
                        }
                    },
                    enabled = name.isNotBlank() && !u.busy,
                ) {
                    Text(t(R.string.ps_save))
                }
            },
        )
    }
    remove?.let { place ->
        Confirm(
            t(R.string.ps_remove_saved_station),
            place.name,
            t(R.string.ps_remove),
            { remove = null },
            true,
        ) {
            u.task { u.app.watch.removePlace(place.id) }
        }
    }
}
