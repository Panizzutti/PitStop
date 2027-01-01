package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*
import java.time.LocalDate

@Composable
internal fun DayButton(date: String? = null) {
    val u = LocalUi.current
    if (u.demo || u.car == null) return
    val t = u.t
    val car = u.car ?: return
    val day = date ?: LocalDate.now().toString()
    val scans = u.app.scans
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(
            onClick = {
                u.openDay(day)
                // With access already granted this is a single tap. The calendar next to it opens
                // the date selector without starting a scan of today's photos.
                if (u.app.watch.canReadPhotos() && scans.status.value == null) {
                    scans.start(
                        car,
                        PhotoMode.DAY,
                        request = DayRequest.create(LocalDate.parse(day)),
                    )
                }
            },
            enabled = !u.busy,
            modifier = Modifier.weight(1f),
        ) {
            Icon(Icons.Rounded.Refresh, null, Modifier.size(19.dp), tint = Mint)
            Spacer(Modifier.width(7.dp))
            Txt(t(R.string.day_rescan), 14, Mint, FontWeight.Bold)
        }
        IconButton(onClick = { u.openDay(day) }, enabled = !u.busy) {
            Icon(
                Icons.Rounded.CalendarMonth,
                t(R.string.day_calendar),
                Modifier.size(21.dp),
                tint = Mint,
            )
        }
    }
}

@Composable
internal fun DayReviewDialog() {
    val u = LocalUi.current
    val t = u.t
    val car = u.car ?: return
    val scans = u.app.scans
    val status by scans.status.collectAsStateWithLifecycle()
    val waiting = status != null || u.busy
    val watch = u.app.watch
    val latest = u.inbox.day?.takeIf { it.car == car.id }
    val date = u.photoDay
    val today = LocalDate.now()
    // Hide the previous comparison while re-reading. Rebuilding the old cards at
    // service startup wastes the first frame and briefly shows stale recommendations.
    val scanning = status?.let { it.mode == PhotoMode.DAY && it.car == car.id } == true
    val read = latest?.takeIf { !scanning && it.date == date }
    val choices = u.dayChoices
    val preview =
        remember(read, u.book, choices, u.inbox.active) {
            read?.preview(u.book, choices, u.inbox.active)
        }
    var focus by rememberSaveable { mutableStateOf<String?>(null) }
    val access = rememberPhotoAccess {
        if (u.car?.id != car.id) u.dayProblem = t(R.string.photo_other_car)
        else if (
            !scans.start(
                car,
                PhotoMode.DAY,
                request = DayRequest.create(LocalDate.parse(date), focus),
            )
        )
            u.dayProblem = t(R.string.day_problem)
    }
    fun scan(id: String?) {
        if (waiting) return
        u.dayProblem = ""
        focus = id
        access()
    }
    fun choose(newDay: String) {
        if (!waiting && newDay <= today.toString()) u.openDay(newDay)
    }
    FullDialog(t(R.string.day_review), { if (!u.busy) u.photoDay = "" }) {
        if (status != null) ScanHeader()
        if (u.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Mint)
        val scroll = rememberScrollState()
        LaunchedEffect(date, read?.id) { scroll.scrollTo(0) }
        Column(
            Modifier.weight(1f)
                .fillMaxWidth()
                .verticalScroll(scroll)
                .padding(horizontal = 18.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (waiting) {
                Caption(car.name, Mint)
                Txt(t.date(date), 20, White, FontWeight.Bold)
            } else {
                DayField(date, car.name, pastOnly = true) { choose(it) }
            }
            if (u.dayProblem.isNotBlank()) Hint(u.dayProblem, Coral)
            if (!waiting && watch.canReadPhotos() && !watch.allPhotos())
                Hint(t(R.string.photo_partial), Coral)
            if (!waiting && watch.canReadPhotos() && !u.app.canReadGeotags()) {
                Hint(t(R.string.photo_exif_why))
                Secondary(
                    t(R.string.day_photo_access),
                    Icons.Rounded.Place,
                    Modifier.fillMaxWidth(),
                    tint = Mint,
                ) {
                    scan(null)
                }
            }
            if (scanning) {
                Hint(t(R.string.day_review_only))
            } else if (preview == null || read == null) {
                if (!waiting) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Tag(t(R.string.day_today), if (date == today.toString()) Mint else Muted) {
                            choose(today.toString())
                        }
                        val yesterday = today.minusDays(1).toString()
                        Tag(t(R.string.day_yesterday), if (date == yesterday) Mint else Muted) {
                            choose(yesterday)
                        }
                    }
                    Tile {
                        Icon(Icons.Rounded.ImageSearch, null, Modifier.size(30.dp), tint = Mint)
                        Txt(t(R.string.day_description), 16, White, FontWeight.Bold)
                        Hint(t(R.string.day_review_only))
                    }
                    Primary(t(R.string.day_rescan), Icons.Rounded.Refresh) { scan(null) }
                    Hint(t(R.string.day_originals))
                    if (latest != null)
                        Secondary(
                            t(R.string.day_last, t.date(latest.date)),
                            Icons.Rounded.History,
                            Modifier.fillMaxWidth(),
                            tint = Mint,
                        ) {
                            choose(latest.date)
                        }
                } else Hint(t(R.string.day_review_only))
            } else {
                val count = preview.items.sumOf { it.visit.set.photos.size }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Txt(
                            t.count(R.plurals.photos, count) +
                                " · " +
                                t.count(R.plurals.day_visits, preview.items.size),
                            17,
                            White,
                            FontWeight.ExtraBold,
                        )
                        Hint(t(R.string.day_last, t.time(read.at, false).take(5)))
                    }
                    IconButton(onClick = { scan(null) }, enabled = !waiting) {
                        Icon(Icons.Rounded.Refresh, t(R.string.day_rescan), tint = Mint)
                    }
                }
                if (preview.items.isEmpty()) Hint(t(R.string.day_no_photos), Coral)
                if (
                    preview.items.all { it.change == DayChange.SAME && it.differences.isEmpty() } &&
                        preview.items.isNotEmpty()
                )
                    Hint(t(R.string.day_confirmed), Mint)
                for (item in preview.items) key(item.id) {
                    DayStop(
                        item,
                        car,
                        item in preview.selected,
                        choices[item.id] ?: DayChoice(),
                        waiting,
                        change = { u.dayChoices = u.dayChoices + (item.id to it) },
                        again = { scan(item.id) },
                    )
                }
                if (preview.untouched.isNotEmpty())
                    Tile(gap = 8) {
                        Caption(t(R.string.day_unmatched))
                        for (group in preview.untouched.visits()) {
                            val site = group.first().station
                            if (site.isNotBlank()) Txt(site, 15, White, FontWeight.Bold)
                            Hint(describeDayRows(group, t, car))
                        }
                    }
                Hint(t(R.string.day_review_only))
                Secondary(
                    t(R.string.day_rescan),
                    Icons.Rounded.Refresh,
                    Modifier.fillMaxWidth(),
                    enabled = !waiting,
                ) {
                    scan(null)
                }
            }
        }
        if (preview != null && !waiting) {
            val n = preview.selected.size
            val unresolved =
                preview.items.count {
                    it.unresolved || it.change in setOf(DayChange.UNCLEAR, DayChange.CONFLICT)
                }
            val archive = u.inbox.pending.any(preview::covers)
            if (n > 0 || archive) {
                HorizontalDivider(color = Line)
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    if (n > 0) {
                        val replaced =
                            preview.selected.flatMap { it.before }.mapTo(hashSetOf()) { it.id }
                        val total =
                            u.book.fills.filter {
                                it.car == car.id && it.date == date && it.id !in replaced
                            } + preview.selected.flatMap { it.after }
                        val liters = total.filter { it.measure == "L" }.sumOf { it.liters }
                        val price =
                            if (total.all { it.cents != null }) total.sumOf { it.cents!! } else null
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Hint(t(R.string.day_projected))
                                Txt(t(R.string.day_included, n), 13, Muted)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Txt(t.num(liters, 3) + " L", 17, Mint, FontWeight.Bold)
                                if (price != null)
                                    Txt(t.money(price, car.currency), 15, White, FontWeight.Bold)
                            }
                        }
                    }
                    if (unresolved > 0) Hint(t(R.string.merge_undecided, unresolved), Coral)
                    Primary(
                        t(if (n == 0) R.string.day_dismiss else R.string.day_confirm),
                        Icons.Rounded.Done,
                    ) {
                        u.acceptDay(preview, choices)
                    }
                }
            } else if (unresolved > 0) {
                Hint(t(R.string.merge_undecided, unresolved), Coral, Modifier.padding(12.dp))
            } else if (preview.items.any { it.enabled }) {
                Hint(t(R.string.day_no_selection), Muted, Modifier.padding(12.dp))
            }
        }
    }
}

private fun describeDayRows(rows: List<Fill>, t: Lang, car: Vehicle): String =
    rows.joinToString("\n") { p ->
        val volume = t.num(p.liters / p.volumeFactor(car.units), 3) + " " + p.volumeLabel(car.units)
        val distance = t.num(p.km / car.units.km, 1) + " " + car.units.distance
        listOf(
                t.fuel(p.fuel),
                volume,
                t.money(p.cents, car.currency),
                distance,
                t(if (p.full) R.string.ps_full else R.string.ps_partial),
            )
            .filter { it.isNotBlank() }
            .joinToString(" · ")
    }

@Composable
private fun DayStop(
    item: DayItem,
    car: Vehicle,
    included: Boolean,
    choice: DayChoice,
    waiting: Boolean,
    change: (DayChoice) -> Unit,
    again: () -> Unit,
) {
    val t = LocalLang.current
    val batch = item.visit.batch
    val plan = item.plan
    val site = batch.stations.firstOrNull { it.id == choice.station } ?: batch.photoStation()
    val status =
        when (item.change) {
            DayChange.NEW -> R.string.day_new
            DayChange.SAME -> R.string.day_logged
            DayChange.JOIN -> R.string.day_join
            DayChange.CORRECT -> R.string.day_correct
            DayChange.ACTIVE -> R.string.day_in_progress
            DayChange.CONFLICT -> R.string.day_clash
            DayChange.UNCLEAR -> R.string.day_missing
        }
    val tone =
        when {
            item.change == DayChange.SAME -> Muted
            item.suggested -> Mint
            else -> Coral
        }
    val engines = batch.hits.mapNotNull { it.engine }.distinct().map { it.label(t) }
    val time = t.time(batch.started, false).take(5)
    Tile(padding = 14, gap = 8) {
        Row(
            Modifier.fillMaxWidth()
                .then(
                    if (item.enabled)
                        Modifier.toggleable(
                            value = included,
                            enabled = !waiting,
                            role = Role.Checkbox,
                            onValueChange = { change(choice.copy(include = it)) },
                        )
                    else Modifier
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Caption(time + " · " + t(status), tone)
                Txt(site?.name ?: t(R.string.day_pick_station), 19, White, FontWeight.ExtraBold)
            }
            if (item.enabled)
                Checkbox(
                    included,
                    null,
                    enabled = !waiting,
                    colors = CheckboxDefaults.colors(checkedColor = Mint, checkmarkColor = Ink),
                )
            else if (item.change == DayChange.SAME)
                Icon(Icons.Rounded.CheckCircle, t(status), tint = Mint)
            else Icon(Icons.Rounded.Info, t(status), tint = Coral)
        }
        if (site != null && site.address.isNotBlank()) Hint(site.address)
        DayPhotos(
            item.visit,
            (listOf(
                    t(
                        if (item.visit.set.match == PhotoMatch.GPS) R.string.photo_station_gps
                        else R.string.photo_station_time
                    )
                ) + engines)
                .joinToString(" · "),
            car,
            choice,
            waiting,
            change,
        )
        if (item.checkPhotos && item.visit.errors == 0) Hint(t(R.string.day_check_shots), Coral)
        if (batch.stations.size > 1 && batch.photoStation() == null) {
            for (s in batch.stations) Secondary(
                listOf(s.name, s.address).filter { it.isNotBlank() }.joinToString(" · "),
                if (site == s) Icons.Rounded.Done else Icons.Rounded.Place,
                Modifier.fillMaxWidth(),
                tint = if (site == s) Mint else White,
                enabled = !waiting,
            ) {
                change(choice.copy(station = s.id, include = null, swap = false))
            }
        }
        if (item.differences.isNotEmpty()) MergeChoices(item, car, choice, waiting, change)
        val combining = item.otherPayment != null && choice.combineWith == item.otherPayment
        item.otherPayment?.let { old ->
            val total = t.num(old.liters + requireNotNull(plan).liters, 3) + " L"
            Secondary(
                if (combining) t(R.string.merge_one) else t(R.string.merge_both, total),
                if (combining) Icons.Rounded.Close else Icons.Rounded.Add,
                Modifier.fillMaxWidth(),
                tint = Blue,
                enabled = !waiting,
            ) {
                change(
                    choice.copy(
                        combineWith = if (combining) null else old,
                        picks = emptyMap(),
                        include = null,
                    )
                )
            }
        }
        if (
            item.before.isNotEmpty() && item.change != DayChange.SAME && item.differences.isEmpty()
        ) {
            HorizontalDivider(color = Line)
            Caption(t(R.string.day_before))
            Hint(describeDayRows(item.before, t, car))
        }
        val proposed = item.after.ifEmpty { plan?.payments.orEmpty() }
        if (item.unresolved && item.otherPayment == null) Hint(t(R.string.merge_waiting), Coral)
        if (proposed.isNotEmpty() && !item.unresolved) {
            HorizontalDivider(color = Line)
            if (item.before.isNotEmpty() && item.change != DayChange.SAME)
                Caption(
                    t(
                        if (item.differences.isEmpty() && item.retained.isEmpty())
                            R.string.day_after
                        else R.string.merge_preview
                    ),
                    Blue,
                )
            if (item.differences.any { it.field == MergeField.STATION })
                Txt(proposed.first().station, 15, White, FontWeight.Bold)
            val mileage = t.num(proposed.first().km / car.units.km, 1) + " " + car.units.distance
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(
                    Icons.Rounded.Speed,
                    t(R.string.ps_odometer),
                    Modifier.size(19.dp),
                    tint = Muted,
                )
                Txt(mileage, 15, White, FontWeight.Bold, Modifier.weight(1f))
                if (proposed.all { it.cents != null })
                    Txt(
                        t.money(proposed.sumOf { it.cents!! }, car.currency),
                        17,
                        White,
                        FontWeight.ExtraBold,
                    )
            }
            for (row in proposed.sortedBy { fuelKind(it.fuel) == "HVO" }) {
                val color = if (fuelKind(row.fuel) == "HVO") Mint else Blue
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Icon(Icons.Rounded.LocalGasStation, null, Modifier.size(17.dp), tint = color)
                    Txt(t.fuel(row.fuel), 14, color, FontWeight.Bold, Modifier.weight(1f))
                    Txt(t.num(row.liters, 3) + " L", 15, White, FontWeight.Bold)
                    Txt(t.money(row.cents, car.currency), 14, Muted)
                }
            }
        }
        for (extra in item.retained) Hint(
            t(
                R.string.merge_keep,
                t.num(extra.liters, 3) + " L " + t.fuel(extra.fuel),
            )
        )
        if (item.visit.errors > 0) Hint(t(R.string.photo_partial_read), Coral)
        when (item.change) {
            DayChange.ACTIVE -> Hint(t(R.string.day_still_active), Coral)
            DayChange.CONFLICT -> Hint(t(R.string.day_conflict), Coral)
            DayChange.UNCLEAR -> {
                if (site != null && item.visit.errors == 0) {
                    if (
                        item.visit.set.photos.all { it in choice.edits && choice.edits[it] == null }
                    )
                        Hint(t(R.string.day_excluded_all), Coral)
                    else if (batch.purchases.isEmpty()) Hint(t(R.string.day_no_pump), Coral)
                    else {
                        Hint(
                            t(
                                if (batch.odometers.isNotEmpty()) R.string.day_check_data
                                else R.string.day_no_km
                            ),
                            Coral,
                        )
                        for (p in batch.purchases) Hint(
                            listOfNotNull(
                                    p.quantity?.let { t.num(it, 3) + " L" },
                                    p.total?.toString()?.toCents()?.let {
                                        t.money(it, car.currency)
                                    },
                                )
                                .joinToString(" · ")
                        )
                    }
                }
            }
            DayChange.CORRECT ->
                if (!included && !item.unresolved && item.differences.isEmpty())
                    Hint(t(R.string.day_unverified), Coral)
            else -> Unit
        }
        var typed by
            rememberSaveable(batch.id, item.visit) {
                mutableStateOf(
                    choice.odometerKm
                        ?.let {
                            java.math.BigDecimal.valueOf(it / car.units.km)
                                .stripTrailingZeros()
                                .toPlainString()
                        }
                        .orEmpty()
                )
            }
        if (
            site != null &&
                batch.purchases.isNotEmpty() &&
                item.visit.errors == 0 &&
                (item.change == DayChange.UNCLEAR || choice.odometerKm != null)
        ) {
            Input(
                typed,
                { text ->
                    typed = text
                    change(
                        choice.copy(
                            odometerKm = text.decimal()?.times(car.units.km),
                            include = null,
                        )
                    )
                },
                t(R.string.ps_odometer),
                numeric = true,
                suffix = car.units.distance,
                enabled = !waiting,
            )
        }
        if (item.enabled && plan != null) {
            if (item.inheritedKm) Hint(t(R.string.day_km_saved), Coral)
            else if (plan.unanchored) Hint(t(R.string.photo_approx_odo), Coral)
            if (
                !combining &&
                    item.differences.none {
                        it.field == MergeField.FUELS || it.field == MergeField.BREAKDOWN
                    }
            )
                when (plan.evidence) {
                    FuelEvidence.VOLUME -> if (!choice.swap) Hint(t(R.string.photo_estimate))
                    FuelEvidence.VEHICLE -> Hint(t(R.string.day_single_diesel))
                    FuelEvidence.OTHER_PUMP -> Hint(t(R.string.photo_probable_other))
                    FuelEvidence.IDENTIFIED -> Unit
                }
            val full = proposed.any { it.full }
            if (full && plan.expectedL != null)
                Hint(t(R.string.photo_probable_partial, t.num(plan.expectedL, 1)), Coral)
            Setting(t(R.string.ps_full), checked = full, enabled = !waiting) {
                change(choice.copy(full = it))
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TextButton(onClick = again, enabled = !waiting, modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.Refresh, null, Modifier.size(17.dp), tint = Mint)
                Spacer(Modifier.width(4.dp))
                Txt(t(R.string.day_again), 13, Mint, FontWeight.Bold)
            }
            if (
                item.enabled &&
                    plan?.evidence == FuelEvidence.VOLUME &&
                    item.differences.none {
                        it.field == MergeField.FUELS || it.field == MergeField.BREAKDOWN
                    }
            ) {
                TextButton(
                    onClick = { change(choice.copy(swap = !choice.swap)) },
                    enabled = !waiting,
                    modifier = Modifier.weight(1f),
                ) {
                    Txt(
                        t(if (choice.swap) R.string.photo_swap_back else R.string.photo_mix_swap),
                        13,
                        Mint,
                        FontWeight.Bold,
                    )
                }
            }
        }
    }
}
