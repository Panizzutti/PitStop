package io.github.panizzutti.pitstop.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.genai.common.FeatureStatus
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.i18n.Language
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.stops.*
import java.time.*
import kotlin.math.*
import kotlinx.coroutines.*

@Composable
fun More() {
    val t = LocalLang.current
    val u = LocalUi.current
    val c = LocalCar.current
    val enabled by u.app.watch.running.collectAsStateWithLifecycle()
    var nano by remember { mutableIntStateOf(-1) }
    var download by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { nano = Scanner.status() }
    Screen {
        VehicleHeader(t(R.string.ps_settings))
        Tile(padding = 13, gap = 2) {
            ActionRow(
                t(R.string.ps_app_updates),
                u.updates.release?.let {
                    t(R.string.ps_new_version) + " · " + it.versionName
                } ?: "PitStop " + io.github.panizzutti.pitstop.BuildConfig.VERSION_NAME,
                Icons.Rounded.SystemUpdate,
                if (u.updates.release == null) Blue else Mint,
            ) {
                u.go(Page.UPDATES)
            }
            ActionRow(t(R.string.j_title), t(R.string.j_tagline), Icons.Rounded.Route, Blue) {
                u.go(Page.JOURNEYS)
            }
            ActionRow(
                t(R.string.ps_un_numbers_1),
                t(R.string.ps_sightings_catalogue_and_voice),
                Icons.Rounded.LocalShipping,
                Coral,
            ) {
                u.go(Page.PLATES)
            }
            ActionRow(
                t(R.string.ps_garage),
                t(R.string.ps_manage_vehicles_and_units),
                Icons.Rounded.DirectionsCar,
            ) {
                u.go(Page.GARAGE)
            }
            ActionRow(
                t(R.string.ps_fuel_stop_detection),
                if (enabled)
                    t(R.string.ps_active_1) +
                        " · " +
                        u.inbox.pending.size +
                        " " +
                        t(R.string.ps_pending)
                else if (u.app.watch.adaptive) t(R.string.ps_photos_adaptive_window)
                else t(R.string.ps_photos_20_minutes),
                Icons.Rounded.AddAPhoto,
                Coral,
            ) {
                u.go(Page.WATCH)
            }
            ActionRow(
                t(R.string.ps_station_prices),
                t(R.string.station_fuels),
                Icons.Rounded.LocalGasStation,
                Blue,
            ) {
                u.go(Page.MAP)
            }
            ActionRow(
                t(R.string.d_title),
                t(R.string.d_link),
                Icons.AutoMirrored.Rounded.AltRoute,
                Mint,
            ) {
                u.go(Page.DETOUR)
            }
            ActionRow(
                t(R.string.ps_statistics),
                t(R.string.ps_consumption_and_costs),
                Icons.Rounded.BarChart,
            ) {
                u.go(Page.STATS)
            }
        }
        Caption(t(R.string.ps_your_data))
        Tile(padding = 13, gap = 3) {
            ActionRow(
                t(R.string.ps_import_export),
                t(R.string.ps_fuelio_csv_and_full_backup),
                Icons.Rounded.ImportExport,
            ) {
                u.go(Page.TRANSFER)
            }
            ActionRow(
                t(R.string.ps_personal_server),
                if (u.app.connection.configured) t(R.string.ps_manual_sync_openai)
                else t(R.string.ps_local_only_setup_optional),
                Icons.Rounded.CloudSync,
                Blue,
            ) {
                u.go(Page.SYNC)
            }
        }
        Tile {
            Caption(t(R.string.ps_photo_recognition))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(
                    "OCR + " + t(R.string.ps_display_1),
                    15,
                    White,
                    FontWeight.Bold,
                    Modifier.weight(1f),
                )
                Tag(t(R.string.ps_included), Mint)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt("Gemini Nano", 15, White, FontWeight.Bold, Modifier.weight(1f))
                Tag(
                    when (nano) {
                        -1 -> "…"
                        FeatureStatus.AVAILABLE -> t(R.string.ps_available)
                        FeatureStatus.DOWNLOADABLE -> t(R.string.ps_optional)
                        FeatureStatus.DOWNLOADING -> t(R.string.ps_downloading)
                        else -> t(R.string.ps_unavailable)
                    },
                    if (nano == FeatureStatus.AVAILABLE) Mint else Muted,
                )
            }
            if (nano == FeatureStatus.DOWNLOADABLE) {
                Hint(t(R.string.ps_the_optional_model_can_require_a_large))
                Secondary(
                    t(R.string.ps_download_model),
                    Icons.Rounded.Download,
                    Modifier.fillMaxWidth(),
                    enabled = !download,
                ) {
                    download = true
                    scope.launch {
                        runCatching { Scanner.download() }
                            .onFailure {
                                u.message(t(R.string.ps_model_unavailable))
                            }
                        nano = Scanner.status()
                        download = false
                    }
                }
            }
            if (download) LinearProgressIndicator(Modifier.fillMaxWidth())
            Hint(t(R.string.ps_photo_scans_run_on_this_phone_to))
        }
        Tile {
            Caption(t(R.string.ps_language))
            LanguageChoices(Language.entries.map { it.nativeName }, t.language.ordinal) {
                u.language(Language.entries[it])
            }
        }
        if (!u.demo)
            Secondary(
                t(R.string.ps_explore_demo_garage),
                Icons.Rounded.PlayCircle,
                Modifier.fillMaxWidth(),
            ) {
                u.demo(true)
            }
        Hint(
            "PitStop " +
                io.github.panizzutti.pitstop.BuildConfig.VERSION_NAME +
                "  ·  Android 8+\n" +
                t(R.string.ps_station_data) +
                " © MIMIT · IODL 2.0\nMapLibre · OpenFreeMap · © OpenMapTiles\n© OpenStreetMap contributors\nManrope · SIL OFL 1.1"
        )
    }
}

@Composable
fun Transfer(open: (String) -> Unit, save: (Export) -> Unit) {
    val t = LocalLang.current
    val u = LocalUi.current
    Screen {
        Tile {
            Caption(t(R.string.ps_migrate_from_fuelio), Mint)
            Txt(t(R.string.ps_bring_your_logbook), 19, White, FontWeight.Bold)
            Hint(t(R.string.ps_in_fuelio_choose_settings_backup_export_csv))
            Primary(
                t(R.string.ps_open_fuelio_csv),
                Icons.Rounded.FileUpload,
                enabled = !u.busy,
            ) {
                open("csv")
            }
        }
        Tile(padding = 14, gap = 4) {
            Caption(t(R.string.ps_full_backup))
            if (u.book.vehicles.isNotEmpty())
                ActionRow(
                    t(R.string.ps_save_a_backup),
                    t(R.string.ps_all_vehicles_entries_and_obd_data_json),
                    Icons.Rounded.SaveAlt,
                    enabled = !u.busy,
                ) {
                    save(Export.JSON)
                }
            ActionRow(
                t(R.string.ps_restore_from_json),
                t(R.string.ps_review_before_replacing_local_data),
                Icons.Rounded.Restore,
                Coral,
                enabled = !u.busy,
            ) {
                open("json")
            }
            ActionRow(
                t(R.string.ps_sync_with_server),
                t(R.string.ps_optional_https),
                Icons.Rounded.CloudSync,
                Blue,
            ) {
                u.go(Page.SYNC)
            }
            Hint(t(R.string.ps_files_are_readable_by_anyone_with_access))
        }
        u.car?.let { c ->
            Tile(padding = 14, gap = 4) {
                Caption(c.name)
                ActionRow(
                    t(R.string.ps_fuel_and_costs_csv),
                    t(R.string.ps_one_vehicle_fuelio_layout),
                    Icons.Rounded.TableChart,
                    enabled = !u.busy,
                ) {
                    save(Export.LOG)
                }
                ActionRow(
                    t(R.string.ps_sensor_readings_csv),
                    t(R.string.ps_all_sessions_si_units),
                    Icons.Rounded.MonitorHeart,
                    Blue,
                    enabled = !u.busy,
                ) {
                    save(Export.SENSORS)
                }
            }
        }
    }
}

@Composable
fun ImportPreview() {
    val t = LocalLang.current
    val u = LocalUi.current
    val source = u.csv
    // Keep only small editable values in the activity state. The parsed CSV lives in GarageUi.
    var names by rememberSaveable(source) { mutableStateOf(source?.fuelNames.orEmpty().toMap()) }
    val backup = u.restore
    val vehicles = u.book.vehicles
    var targetId by
        rememberSaveable(source) {
            mutableStateOf(
                vehicles.singleOrNull { it.name.equals(source?.vehicle?.name, true) }?.id
            )
        }
    var currency by rememberSaveable(source) { mutableStateOf(source?.vehicle?.currency ?: "EUR") }
    val target = vehicles.find { it.id == targetId }
    val migration =
        remember(source, names, target) { source?.withFuelNames(names)?.withCapacityOf(target) }
    val which =
        if (targetId == null) 0 else if (target == null) -1 else vehicles.indexOf(target) + 1
    var name by rememberSaveable(source) { mutableStateOf(migration?.vehicle?.name.orEmpty()) }
    var confirm by remember { mutableStateOf(false) }
    val close = {
        u.csv = null
        u.restore = null
    }
    FullDialog(
        if (migration != null) t(R.string.ps_review_import) else t(R.string.ps_restore_backup),
        close,
    ) {
        Screen {
            if (migration != null) {
                val declared = migration.sourceCurrency
                val mismatch = target != null && declared != null && declared != target.currency
                val (fills, costs) =
                    remember(target, migration, u.book.fills, u.book.costs) {
                        migration.countNew(u.book, target)
                    }
                val ignored =
                    migration.fills.size + migration.costs.size - fills - costs +
                        migration.duplicates
                val units = migration.vehicle.units
                Tile {
                    Caption(
                        "Fuelio  ·  " +
                            units.distance +
                            " / " +
                            units.volume +
                            (declared?.let { " · " + it } ?: ""),
                        Mint,
                    )
                    Txt(migration.vehicle.name, 20, White, FontWeight.ExtraBold)
                    Row {
                        Metric(
                            t(R.string.ps_new_purchases),
                            fills.toString(),
                            modifier = Modifier.weight(1f),
                            tint = Mint,
                        )
                        Metric(
                            t(R.string.ps_new_costs),
                            costs.toString(),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (migration.fills.isNotEmpty())
                        Hint(
                            t.date(migration.fills.minOf { it.date }) +
                                " – " +
                                t.date(migration.fills.maxOf { it.date })
                        )
                    if (migration.fills.isNotEmpty()) {
                        val levels = migration.fills.count { it.tankAfterL != null }
                        Hint(
                            t(R.string.ps_visits_in_file) +
                                " · " +
                                migration.visits +
                                if (levels == 0) ""
                                else "    " + t(R.string.ps_tank_readings) + " · " + levels,
                            Mint,
                        )
                        val liters =
                            migration.fills.filter { it.measure == "L" }.sumOf { it.liters }
                        val cents = migration.fills.sumOf { it.cents ?: 0L }
                        if (liters > 0)
                            Hint(
                                t.num(liters / units.liters, 3) +
                                    " " +
                                    units.volume +
                                    (if (migration.fills.all { it.cents != null })
                                        "    ·    " +
                                            t.money(
                                                cents,
                                                declared
                                                    ?: target?.currency
                                                    ?: currency.takeIf { it.length == 3 }
                                                    ?: "EUR",
                                            )
                                    else "")
                            )
                        if (migration.vehicle.capacityL != null)
                            Hint(
                                t(R.string.ps_tank_capacity) +
                                    " · " +
                                    t.num(migration.vehicle.capacityL / units.liters, 2) +
                                    " " +
                                    units.volume
                            )
                        if (
                            target?.capacityL != null &&
                                migration.vehicle.capacityL != null &&
                                abs(target.capacityL - migration.vehicle.capacityL) > .001
                        )
                            Hint(
                                t(R.string.ps_keeping_existing_tank_capacity) +
                                    " · " +
                                    t.num(target.capacityL / units.liters, 2) +
                                    " " +
                                    units.volume,
                                Coral,
                            )
                    }
                    if (migration.ignoredLevels.isNotEmpty())
                        Hint(
                            t(R.string.ps_invalid_tank_reading_purchase_kept_rows) +
                                migration.ignoredLevels.take(20).joinToString(", "),
                            Coral,
                        )
                    if (ignored > 0)
                        Hint(t(R.string.ps_duplicates_ignored) + " · " + ignored, Coral)
                    if (migration.skippedTemplates > 0)
                        Hint(
                            t(R.string.ps_templates_skipped) + " · " + migration.skippedTemplates,
                            Coral,
                        )
                    if (migration.rejected.isNotEmpty())
                        Hint(
                            t(R.string.ps_unreadable_lines) +
                                " (" +
                                migration.rejected.size +
                                "): " +
                                migration.rejected.take(20).joinToString(", "),
                            Danger,
                        )
                }
                if (names.isNotEmpty())
                    Tile {
                        Caption(t(R.string.ps_check_fuel_types), Blue)
                        Hint(t(R.string.ps_fuelio_uses_numeric_codes_edit_the_suggested))
                        val counts =
                            remember(source) {
                                source?.fills?.groupingBy { it.fuelioType }?.eachCount().orEmpty()
                            }
                        names.forEach { (code, fuelName) ->
                            Input(
                                fuelName,
                                { names = names + (code to it.take(80)) },
                                "Fuelio " +
                                    code +
                                    "  ·  " +
                                    t.count(R.plurals.purchases, counts[code] ?: 0),
                            )
                        }
                    }
                Choose(
                    listOf(t(R.string.ps_new_vehicle)) + vehicles.map { it.name },
                    which,
                ) {
                    targetId = vehicles.getOrNull(it - 1)?.id
                }
                if (target == null) {
                    Input(name, { name = it.take(100) }, t(R.string.ps_name))
                    Input(
                        currency,
                        { currency = it.uppercase().filter { ch -> ch in 'A'..'Z' }.take(3) },
                        t(R.string.ps_currency),
                    )
                } else Hint(t(R.string.ps_add_to) + " " + target.name + " · " + target.currency)
                if (mismatch) Hint(t(R.string.ps_import_wrong_currency), Coral)
                else Hint(t(R.string.ps_no_currency_conversion_check_the_currency_matches))
                Primary(
                    t(R.string.ps_import) + " " + (fills + costs),
                    Icons.Rounded.Check,
                    enabled =
                        !u.busy &&
                            fills + costs > 0 &&
                            !mismatch &&
                            which >= 0 &&
                            names.values.none { it.isBlank() } &&
                            (target != null || name.isNotBlank() && currency.length == 3),
                ) {
                    val car =
                        target ?: migration.vehicle.copy(name = name.trim(), currency = currency)
                    u.edit(
                        t(R.string.ps_import_completed),
                        {
                            close()
                            u.select(car.id)
                            u.switch(Page.HOME)
                        },
                    ) {
                        val existing = targetId?.let { id ->
                            it.vehicles.singleOrNull { v -> v.id == id }
                        }
                        check(existing == target) { "stale" }
                        migration.applyTo(it, car)
                    }
                }
            }
            if (backup != null) {
                Tile {
                    Caption(t(R.string.ps_backup_contents))
                    Txt(
                        backup.vehicles.joinToString(" · ") { it.name }.ifBlank { "—" },
                        18,
                        White,
                        FontWeight.ExtraBold,
                    )
                    Hint(
                        listOf(
                                t.count(R.plurals.fills, backup.fills.size),
                                t.count(R.plurals.expenses, backup.costs.size),
                                t.count(R.plurals.sessions, backup.drives.size),
                            )
                            .joinToString(" · ")
                    )
                }
                val allowed = !u.recording && u.inbox.pending.isEmpty()
                LaunchedEffect(allowed) { if (!allowed) confirm = false }
                if (!allowed)
                    Hint(
                        t(R.string.ps_finish_active_recordings_and_review_pending_stops),
                        Coral,
                    )
                Hint(
                    t(R.string.ps_this_replaces_the_entire_phone_log_export),
                    Coral,
                )
                Primary(
                    t(R.string.ps_restore),
                    Icons.Rounded.Restore,
                    enabled = !u.busy && allowed,
                ) {
                    confirm = true
                }
                if (confirm && allowed)
                    Confirm(
                        t(R.string.ps_replace_local_data),
                        t(R.string.ps_the_change_cannot_be_undone_without_another),
                        t(R.string.ps_replace),
                        { confirm = false },
                        true,
                    ) {
                        u.task {
                            u.app.store.restore(backup) {
                                !u.recordingNow() && u.app.watch.inbox.value.pending.isEmpty()
                            }
                            close()
                            u.switch(Page.HOME)
                            u.message(t(R.string.ps_backup_restored))
                        }
                    }
            }
        }
    }
}

@Composable
fun Synchronization() {
    val u = LocalUi.current
    val t = LocalLang.current
    val connection = u.app.connection
    var saved by remember { mutableStateOf(connection.configured) }
    var address by remember { mutableStateOf(connection.address) }
    val tokenField = remember { TextFieldState() }
    val token = tokenField.text.toString()
    var plan by remember { mutableStateOf<Plan?>(null) }
    var phone by remember { mutableStateOf(true) }
    var confirm by remember { mutableStateOf(false) }
    var clear by remember { mutableStateOf(false) }
    val blocked = u.recording
    LaunchedEffect(blocked) {
        if (blocked) {
            confirm = false
            plan = null
        }
    }
    fun preview() {
        if (u.recordingNow()) return
        u.task {
            plan =
                withContext(Dispatchers.IO) { u.app.store.plan(connection.client()) }
                    .takeUnless { u.recordingNow() }
        }
    }
    val grant =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) preview() else u.message(t(R.string.ps_local_access_denied))
        }

    Screen {
        Caption(if (saved) t(R.string.ps_configured) else t(R.string.ps_optional), Mint)
        Hint(t(R.string.ps_a_pitstop_server_can_sync_all_vehicles))
        Input(
            address,
            {
                address = it
                plan = null
            },
            "HTTPS",
            hint = "https://example.org/pitstop/",
            enabled = !u.busy,
        )
        OutlinedSecureTextField(
            tokenField,
            Modifier.fillMaxWidth(),
            enabled = !u.busy,
            label = { Text(t(R.string.ps_server_token)) },
            placeholder =
                if (saved)
                    ({
                        Text(
                            t(R.string.ps_saved_on_this_device),
                            color = Muted,
                        )
                    })
                else null,
            shape = SmallRadius,
            colors =
                OutlinedTextFieldDefaults.colors(
                    unfocusedBorderColor = Line,
                    unfocusedLabelColor = Muted,
                    focusedBorderColor = Mint,
                    focusedTextColor = White,
                    unfocusedTextColor = White,
                ),
        )
        LaunchedEffect(token) { if (token.isNotEmpty()) plan = null }
        Hint(t(R.string.ps_use_the_pitstop_access_token_keep_the))
        if (!saved || token.isNotBlank() || address != connection.address) {
            Primary(
                t(R.string.ps_save_connection),
                Icons.Rounded.Lock,
                enabled =
                    !u.busy &&
                        validToken(token.trim()) &&
                        runCatching { serverAddress(address) }.isSuccess,
            ) {
                u.task {
                    withContext(Dispatchers.IO) { connection.save(address, token) }
                    saved = true
                    tokenField.clearText()
                    address = connection.address
                    plan = null
                    u.message(t(R.string.ps_connection_saved))
                }
            }
        } else {
            if (u.local.lastSync > 0)
                Hint(t(R.string.ps_last_sync) + " · " + t.time(u.local.lastSync))
            if (blocked)
                Hint(
                    t(R.string.ps_end_active_recordings_and_stops_before_syncing),
                    Coral,
                )
            Primary(
                t(R.string.ps_preview_sync),
                Icons.Rounded.Sync,
                enabled = !u.busy && !blocked,
            ) {
                preview()
            }
            if (
                Build.VERSION.SDK_INT >= 37 &&
                    u.app.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) !=
                        PackageManager.PERMISSION_GRANTED
            )
                TextButton(
                    { grant.launch(Manifest.permission.ACCESS_LOCAL_NETWORK) },
                    enabled = !u.busy && !blocked,
                ) {
                    Text(t(R.string.ps_allow_a_lan_server))
                }
        }
        val p = plan
        if (p != null) {
            val result = if (phone) p.phone else p.server
            fun orphans(book: Book, inbox: Inbox) =
                inbox.pending.any { batch ->
                    book.vehicles.none { it.id == batch.car }
                }
            val orphaned = orphans(result.combined, u.inbox)
            LaunchedEffect(orphaned) { if (orphaned) confirm = false }
            Tile {
                Caption(t(R.string.ps_changes), Mint)
                Txt(t(R.string.ps_to_phone) + " · " + result.received)
                Txt(t(R.string.ps_to_server) + " · " + result.sent)
                if (result.deletions > 0)
                    Hint(
                        t(R.string.ps_records_to_delete) + " · " + result.deletions,
                        Coral,
                    )
                if (result.conflicts > 0) {
                    Hint(
                        t(R.string.ps_same_records_changed_on_both_sides_choose) +
                            " · " +
                            result.conflicts,
                        Coral,
                    )
                    Choose(
                        listOf(t(R.string.ps_phone), t(R.string.ps_server)),
                        if (phone) 0 else 1,
                    ) {
                        phone = it == 0
                    }
                }
                Hint(
                    t(R.string.ps_vehicles_after_sync) +
                        " · " +
                        result.combined.vehicles.joinToString(", ") { it.name }
                )
                if (orphaned)
                    Hint(
                        t(R.string.ps_review_pending_stops_first),
                        Coral,
                    )
                Primary(
                    t(R.string.ps_apply_sync),
                    Icons.Rounded.DoneAll,
                    enabled = !blocked && !u.busy && !orphaned,
                ) {
                    confirm = true
                }
            }
            if (confirm && !blocked && !orphaned)
                Confirm(
                    t(R.string.ps_apply_changes),
                    t(R.string.ps_both_devices_will_use_this_combined_log),
                    t(R.string.ps_apply),
                    { confirm = false },
                ) {
                    u.task {
                        withContext(Dispatchers.IO) {
                            u.app.store.confirm(connection.client(), p, phone) { book ->
                                !u.recordingNow() && !orphans(book, u.app.watch.inbox.value)
                            }
                        }
                        plan = null
                        u.switch(Page.HOME)
                        u.message(t(R.string.ps_synchronized))
                    }
                }
        }
        if (saved)
            Secondary(
                t(R.string.ps_forget_server),
                Icons.Rounded.LinkOff,
                Modifier.fillMaxWidth(),
                Danger,
                enabled = !u.busy,
            ) {
                clear = true
            }
    }
    if (clear)
        Confirm(
            t(R.string.ps_forget_server_1),
            t(R.string.ps_remove_the_saved_token_from_this_phone),
            t(R.string.ps_remove),
            { clear = false },
        ) {
            u.task {
                withContext(Dispatchers.IO) { connection.clear() }
                address = ""
                tokenField.clearText()
                plan = null
                saved = false
            }
        }
}
