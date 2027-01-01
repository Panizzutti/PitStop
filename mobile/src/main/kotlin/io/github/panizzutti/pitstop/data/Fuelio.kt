package io.github.panizzutti.pitstop.data

import io.github.panizzutti.pitstop.stops.fuelKind
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.time.temporal.ChronoField
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

data class FuelioClock(val local: LocalDateTime, val product: String)

data class Migration(
    val vehicle: Vehicle,
    val fills: List<Fill>,
    val costs: List<Cost>,
    val rejected: List<Int>,
    val duplicates: Int,
    val skippedTemplates: Int,
    val fuelNames: Map<Int, String> = emptyMap(),
    val ignoredLevels: List<Int> = emptyList(),
    val sourceCurrency: String? = null,
    private val sourceTimes: Map<String, FuelioClock> = emptyMap(),
    private val levelLines: Map<String, Int> = emptyMap(),
) {
    // Fuelio clock values have no zone. Identify a row by the wall time in the file
    // and scope it to the destination car. The instant is still stored for the trip log.
    private fun Fill.importId(carId: String): String {
        val stamp = sourceTimes[id] ?: return id
        val name =
            listOf(
                "fuelio",
                carId,
                stamp.local,
                stamp.product,
                km,
                liters,
                cents,
                tank,
                measure,
                fuelioType ?: fuel.lowercase(),
            )
        return UUID.nameUUIDFromBytes(name.joinToString("|").encodeToByteArray()).toString()
    }

    fun withCapacityOf(target: Vehicle?): Migration {
        val cap = target?.capacityL ?: return this
        val invalid =
            fills
                .filter {
                    it.tank == 1 &&
                        it.tankAfterL != null &&
                        !validTankLevel(it.tankAfterL, it.liters, cap)
                }
                .mapTo(mutableSetOf()) { it.id }
        if (invalid.isEmpty()) return this
        return copy(
            fills = fills.map { if (it.id in invalid) it.copy(tankAfterL = null) else it },
            ignoredLevels =
                (ignoredLevels + invalid.mapNotNull { levelLines[it] }).distinct().sorted(),
        )
    }

    val visits: Int
        get() = fills.distinctBy { it.stop.ifBlank { it.id } }.size

    /** Fuelio also allows custom fuel labels. Keep codes and make every guess editable. */
    fun withFuelNames(names: Map<Int, String>): Migration {
        val mapping = fuelNames.mapValues { (code, default) ->
            names[code]?.trim()?.takeIf { it.isNotBlank() } ?: default
        }
        if (mapping == fuelNames) return this
        val updated = fills.map { f ->
            val code = f.fuelioType
            if (code != null && f.fuel == fuelNames[code]) f.copy(fuel = mapping.getValue(code))
            else f
        }
        val vehicleCode = fills.firstOrNull { it.fuel == vehicle.fuel }?.fuelioType
        return copy(
            vehicle = vehicle.copy(fuel = mapping[vehicleCode] ?: vehicle.fuel),
            fills = updated,
            fuelNames = mapping,
        )
    }

    fun applyTo(book: Book, target: Vehicle? = null): Book {
        if (target != null && book.vehicles.any { it.id == target.id })
            require(sourceCurrency == null || target.currency == sourceCurrency)
        val c =
            target?.copy(
                capacityL = target.capacityL ?: vehicle.capacityL,
                fuel = target.fuel.ifBlank { vehicle.fuel },
            ) ?: vehicle
        val matched = matchedFills(book, c.id)
        val newCosts = newCosts(book, c.id)
        val additions = withCapacityOf(c).fills.filterNot { it.id in matched }
        val updates = mutableMapOf<String, Fill>()
        val linked = mutableMapOf<String, String>()
        // A later export may complete a previously imported mixed visit. Reuse its
        // existing IDs and any user notes. Don't rewrite an already complete import.
        val existingGroups =
            book.fills.filter { it.car == c.id && it.stop.isNotEmpty() }.groupBy { it.stop }
        for ((stop, group) in fills.filter { it.stop.isNotEmpty() }.groupBy { it.stop }) {
            val known = group.mapNotNull { matched[it.id] }
            if (known.isEmpty() || known.size == group.size) continue
            val visitIds = known.map { it.stop }.filter { it.isNotBlank() }.distinct()
            if (visitIds.size > 1) continue
            val visit = visitIds.singleOrNull() ?: stop
            if (existingGroups[visit].orEmpty().any { it !in known }) continue
            linked[stop] = visit
            val totals = mutableMapOf<Pair<Int, String>, Double>()
            for (incoming in group.sortedWith(fillOrder)) {
                val tank = incoming.tank to incoming.measure
                val delivered = totals.getOrDefault(tank, 0.0) + incoming.liters
                totals[tank] = delivered
                val old = matched[incoming.id] ?: continue
                val level =
                    if (incoming.full) null
                    else
                        (old.tankAfterL ?: incoming.tankAfterL)?.takeIf {
                            validTankLevel(it, delivered, c.capacityFor(incoming.tank))
                        }
                updates[old.id] = old.copy(stop = visit, full = incoming.full, tankAfterL = level)
            }
        }
        return book
            .copy(
                vehicles = book.vehicles.upsert(c),
                fills =
                    book.fills.map { updates[it.id] ?: it } +
                        additions.map {
                            it.copy(
                                id = it.importId(c.id),
                                car = c.id,
                                stop = linked[it.stop] ?: it.stop,
                            )
                        },
                costs = book.costs + newCosts.map { it.copy(car = c.id) },
            )
            .checked()
    }

    fun countNew(book: Book, target: Vehicle?): Pair<Int, Int> {
        if (target == null) return fills.size to costs.size
        return fills.size - matchedFills(book, target.id).size to newCosts(book, target.id).size
    }

    private fun matchedFills(book: Book, car: String): Map<String, Fill> = buildMap {
        val rows = book.fills.filter { it.car == car }
        val existing = rows.groupBy { it.date to it.cents }
        val used = mutableSetOf<String>()
        if (sourceTimes.isNotEmpty()) {
            val ids = rows.associateBy { it.id }
            for (f in fills) {
                val found = ids[f.importId(car)] ?: continue
                if (used.add(found.id)) put(f.id, found)
            }
        }
        if (size == fills.size) return@buildMap
        val legacy = legacyTimes(existing, keys)
        // Each existing purchase can cover just one CSV line. Match precise records before
        // allowing a date-only row to cover any time of day.
        fun match(acceptTime: (Fill, Fill) -> Boolean) {
            for (f in fills) {
                if (containsKey(f.id)) continue
                val found =
                    existing[f.date to f.cents]?.firstOrNull {
                        it.id !in used && acceptTime(f, it) && sameFill(f, it)
                    } ?: continue
                used += found.id
                put(f.id, found)
            }
        }
        match { f, old -> f.at != null && f.at == old.at }
        if (legacy.isNotEmpty()) match { f, old -> old.at != null && legacy[f.id] == old.at }
        match { f, old -> f.at == null || old.at == null }
    }

    // Before stable import IDs, PitStop stored the instant in the phone's then-current zone.
    // Infer it only from unambiguous purchases on different days. The two zones need not
    // change their clocks on the same day, or even both observe daylight saving time.
    private fun legacyTimes(
        existing: Map<Pair<String, Long?>, List<Fill>>,
        matched: Set<String>,
    ): Map<String, Long> {
        if (sourceTimes.isEmpty()) return emptyMap()
        val anchors = mutableMapOf<LocalDateTime, Long>()
        val candidates = mutableMapOf<String, LocalDateTime>()
        var shifted = false
        for (f in fills) {
            if (f.id in matched || f.at == null || f.fuelioType == null) continue
            val clock = sourceTimes[f.id]?.local ?: continue
            val rows =
                existing[f.date to f.cents]?.filter {
                    it.at != null && it.fuelioType == f.fuelioType && sameFill(f, it)
                } ?: continue
            if (rows.isEmpty()) continue
            candidates[f.id] = clock
            val at = rows.singleOrNull()?.at ?: continue
            if (anchors.put(clock, at)?.let { it != at } == true) return emptyMap()
            if (at != f.at) shifted = true
        }
        if (!shifted || anchors.keys.distinctBy { it.toLocalDate() }.size < 2) return emptyMap()

        fun LocalDateTime.instantIn(zone: ZoneId) = atZone(zone).toInstant().toEpochMilli()
        fun fits(zone: ZoneId) = anchors.all { (local, at) -> local.instantIn(zone) == at }
        val (local, at) = anchors.entries.first()
        val offset = local.instantIn(ZoneOffset.UTC) - at
        if (abs(offset) > 14 * 3_600_000L || offset % 900_000L != 0L) return emptyMap()
        val fixed = ZoneOffset.ofTotalSeconds((offset / 1000).toInt())
        if (fits(fixed)) return candidates.mapValues { it.value.instantIn(fixed) }

        // Real transition dates must explain every anchor. When multiple zones fit, only
        // infer other timestamps on which those zones agree.
        val uncertain = candidates.values.filterNot { it in anchors }.toSet()
        var resolved: MutableMap<LocalDateTime, Long>? = null
        for (id in ZoneId.getAvailableZoneIds()) {
            val zone = ZoneId.of(id)
            if (!fits(zone)) continue
            if (resolved == null)
                resolved = uncertain.associateWith { it.instantIn(zone) }.toMutableMap()
            else resolved.entries.removeAll { (clock, time) -> clock.instantIn(zone) != time }
            if (resolved.isEmpty()) break
        }
        if (resolved == null) return emptyMap()
        anchors.putAll(resolved)
        return candidates.filterValues { it in anchors }.mapValues { anchors.getValue(it.value) }
    }

    private fun newCosts(book: Book, car: String): List<Cost> {
        val expenses = book.costs.filter { it.car == car }.groupBy { it.date }
        val used = mutableSetOf<String>()
        return costs.filter { c ->
            expenses[c.date].orEmpty().none { sameCost(c, it) && used.add(it.id) }
        }
    }
}

private fun sameFill(a: Fill, b: Fill) =
    a.date == b.date &&
        a.tank == b.tank &&
        a.measure == b.measure &&
        abs(a.km - b.km) < 0.001 &&
        abs(a.liters - b.liters) < 0.0001 &&
        a.cents == b.cents &&
        (if (a.fuelioType != null && b.fuelioType != null) a.fuelioType == b.fuelioType
        else
            a.fuel.isBlank() || b.fuel.isBlank() || fuelKind(a.fuel).equals(fuelKind(b.fuel), true))

private fun sameCost(a: Cost, b: Cost) =
    a.date == b.date &&
        a.title == b.title &&
        a.cents == b.cents &&
        (a.km == b.km || a.km != null && b.km != null && abs(a.km - b.km) < .001) &&
        a.category == b.category &&
        a.note == b.note

object Fuelio {
    private data class Line(val number: Int, val fields: List<String>)

    // Read one logical row at a time. Quoted notes can contain both newlines and delimiters.
    private fun rows(raw: String): Sequence<Line> = sequence {
        val text = raw.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        val header =
            text.lineSequence().firstOrNull { !it.contains("##") && it.isNotBlank() }.orEmpty()
        val sep = listOf(',', ';', '\t').maxBy { delimiter -> header.count { it == delimiter } }
        var quote = false
        var line = 1
        var start = 1
        var i = 0
        val field = StringBuilder()
        val cells = mutableListOf<String>()
        while (i <= text.length) {
            val ch = if (i == text.length) '\n' else text[i]
            when {
                ch == '"' && quote && text.getOrNull(i + 1) == '"' -> {
                    field.append('"')
                    i++
                }
                ch == '"' && (quote || field.isEmpty()) -> quote = !quote
                !quote && (ch == sep || ch == '\n') -> {
                    cells.add(field.toString().trim())
                    field.clear()
                    require(cells.size <= 256)
                    if (ch == '\n') {
                        if (cells.any { it.isNotBlank() }) yield(Line(start, cells.toList()))
                        cells.clear()
                        start = line + 1
                    }
                }
                else -> field.append(ch)
            }
            if (ch == '\n') line++
            require(field.length <= 64000)
            i++
        }
        require(!quote)
    }

    private fun key(text: String) =
        text.lowercase(Locale.ROOT).substringBefore('(').filter { it.isLetterOrDigit() }

    // Android Fuelio exports a time even with ImportCSVDateFormat=yyyy-MM-dd.
    // Keep an absent time absent. Midnight would incorrectly include an entire day of driving.
    private fun stamp(s: String, pattern: String): Pair<String, LocalDateTime?> {
        val datePattern = pattern.replace("yyyy", "uuuu")
        val fmt =
            DateTimeFormatter.ofPattern(
                    if ('H' in datePattern || 'h' in datePattern) datePattern
                    else datePattern + "[ HH:mm[:ss]]['T'HH:mm[:ss]]",
                    Locale.ROOT,
                )
                .withResolverStyle(ResolverStyle.STRICT)
        val parsed = fmt.parse(s)
        val day = LocalDate.from(parsed)
        val at =
            if (parsed.isSupported(ChronoField.HOUR_OF_DAY)) {
                day.atTime(LocalTime.from(parsed))
            } else null
        return day.toString() to at
    }

    private fun date(s: String, pattern: String) = stamp(s, pattern).first

    fun parse(text: String): Migration {
        var section = ""
        var headers = emptyList<String>()
        var rawHeaders = emptyList<String>()
        var vehicle = Vehicle(name = "Fuelio", fuel = "")
        var hasVehicle = false
        var pattern = "yyyy-MM-dd"
        var distFactor = 1.0
        var volFactor = 1.0
        var defaultMeasure = "L"
        var dieselTank = false
        var nativeStops = false
        var sourceCurrency: String? = null
        val zone = ZoneId.systemDefault()
        val sourceTimes = mutableMapOf<String, FuelioClock>()
        val categories = mutableMapOf<String, String>()
        val ignoredLevels = mutableListOf<Int>()
        val levelLines = mutableMapOf<String, Int>()
        val stationKeys = mutableMapOf<String, String>()
        val fills = linkedMapOf<List<Any?>, Fill>()
        val costs = linkedMapOf<List<Any?>, Cost>()
        val rejected = mutableListOf<Int>()
        var duplicates = 0
        var templates = 0
        for ((line, row) in rows(text)) {
            if (row.first().startsWith("##")) {
                section = key(row.first())
                headers = emptyList()
                continue
            }
            if (section.isEmpty() && row.any { key(it) in listOf("odo", "odometer") })
                section = "log"
            if (section.isEmpty()) continue
            if (headers.isEmpty()) {
                rawHeaders = row.map { it.lowercase(Locale.ROOT) }
                headers = row.map { key(it) }
                if (section in listOf("log", "mileage", "fuel", "fuellog")) {
                    val odo =
                        rawHeaders
                            .getOrNull(headers.indexOfFirst { it in listOf("odo", "odometer") })
                            .orEmpty()
                    val fuel =
                        rawHeaders
                            .getOrNull(headers.indexOfFirst { it in listOf("fuel", "volume") })
                            .orEmpty()
                    nativeStops = "pitstopvisit" in headers
                    if ("mi" in odo) distFactor = Units.US.km else if ("km" in odo) distFactor = 1.0
                    volFactor =
                        when {
                            "uk" in fuel || "imp" in fuel -> Units.UK.liters
                            "gal" in fuel -> Units.US.liters
                            "lit" in fuel || "(l)" in fuel -> 1.0
                            else -> volFactor
                        }
                    require("m³" !in fuel && "m3" !in fuel)
                    defaultMeasure =
                        when {
                            "kwh" in fuel -> "kWh"
                            "kg" in fuel -> "kg"
                            else -> "L"
                        }
                    vehicle =
                        vehicle.copy(
                            units =
                                Units.entries.find { it.km == distFactor && it.liters == volFactor }
                                    ?: Units.METRIC
                        )
                }
                continue
            }
            fun get(vararg names: String): String {
                val field = row.getOrNull(headers.indexOfFirst { it in names }).orEmpty()
                // Only undo our spreadsheet-safe quoting on files carrying our own headers.
                return if (nativeStops && field.startsWith("'") && needsPrefix(field.drop(1)))
                    field.drop(1)
                else field
            }
            fun flag(name: String, default: Boolean = false) =
                when (get(name).lowercase()) {
                    "1",
                    "true",
                    "yes",
                    "si",
                    "sì" -> true
                    "0",
                    "false",
                    "no" -> false
                    "" -> default
                    else -> error("flag")
                }
            fun number(vararg names: String): Double? =
                get(*names).let {
                    if (it.isBlank()) null else requireNotNull(it.decimal())
                }
            if (section == "vehicle") {
                require(!hasVehicle)
                hasVehicle = true
                pattern =
                    get("importcsvdateformat")
                        .ifBlank { "yyyy-MM-dd" }
                        .also { require(it.length <= 50) }
                distFactor = if (get("distunit") == "1") Units.US.km else 1.0
                volFactor =
                    when (get("fuelunit")) {
                        "1" -> Units.US.liters
                        "2" -> Units.UK.liters
                        else -> 1.0
                    }
                val units =
                    Units.entries.find { it.km == distFactor && it.liters == volFactor }
                        ?: Units.METRIC
                dieselTank = get("tank1type") == "200"
                sourceCurrency =
                    get("currency").uppercase(Locale.ROOT).takeIf { it.matches(Regex("[A-Z]{3}")) }
                vehicle =
                    vehicle.copy(
                        name = get("name").ifBlank { "Fuelio" },
                        fuel = get("defaultfuel"),
                        capacityL =
                            get("tank1capacity").decimal()?.times(volFactor)?.takeIf {
                                it > 0 && it <= 1e6
                            },
                        plate = get("plate"),
                        currency = sourceCurrency ?: "EUR",
                        units = units,
                        note = get("description"),
                    )
                Book(vehicles = listOf(vehicle)).checked()
                continue
            }
            try {
                when (section) {
                    "log",
                    "mileage",
                    "fuel",
                    "fuellog" -> {
                        val measure = get("measure").ifBlank { defaultMeasure }
                        val factor = if (measure == "L") volFactor else 1.0
                        val volume = requireNotNull(number("fuel", "volume")) * factor
                        val unit =
                            number("volumeprice", "unitprice")?.div(factor)?.takeIf { it > 0 }
                        val total =
                            get("price", "total", "cost").let {
                                if (it.isBlank())
                                    unit
                                        ?.takeUnless { nativeStops }
                                        ?.let { price -> totalCents(volume, price) }
                                else requireNotNull(it.toCents())
                            }
                        val (day, wallTime) = stamp(get("data", "date"), pattern)
                        val clock =
                            wallTime?.atZone(zone)?.toInstant()?.toEpochMilli()?.takeIf { it > 0 }
                        val tank = get("tanknumber").ifBlank { "1" }.toInt()
                        val hasLevel = get("full") == "2"
                        val full = !hasLevel && flag("full", true)
                        val level =
                            if (hasLevel && measure == "L")
                                get("tankcalc").decimal()?.times(factor)?.takeIf {
                                    validTankLevel(it, volume, vehicle.capacityFor(tank))
                                }
                            else null
                        val f =
                            Fill(
                                car = vehicle.id,
                                date = day,
                                at = get("pitstopat").toLongOrNull() ?: clock,
                                stop = get("pitstopvisit"),
                                fuelioType =
                                    get("fueltype").toIntOrNull()?.takeIf { it in 1..999999 },
                                tankAfterL = level,
                                km = requireNotNull(number("odo", "odometer")) * distFactor,
                                liters = volume,
                                full = full,
                                missed = flag("missed"),
                                cents = total,
                                pricePerLiter = unit,
                                station = get("station", "stationname").ifBlank { get("city") },
                                note = get("notes", "note"),
                                fuel =
                                    get("fuelname").ifBlank {
                                        get("fueltype")
                                            .takeUnless { it.toIntOrNull() != null }
                                            .orEmpty()
                                    },
                                measure = measure,
                                stationId =
                                    get("mimitid").ifBlank {
                                        get("localstationid")
                                            .takeIf { it.startsWith("local-") }
                                            .orEmpty()
                                            .ifBlank { get("otherstationid") }
                                    },
                                tank = tank,
                                location = coordinates(get("latitude"), get("longitude")),
                            )
                        Book(vehicles = listOf(vehicle), fills = listOf(f)).checked()
                        val id =
                            listOf(
                                f.date,
                                f.at,
                                f.km,
                                f.liters,
                                f.cents,
                                f.tank,
                                f.measure,
                                f.fuel.lowercase(),
                                f.fuelioType,
                                line.takeIf { nativeStops },
                            )
                        if (id in fills) duplicates++
                        else {
                            fills[id] = f
                            if (clock != null && !nativeStops)
                                sourceTimes[f.id] =
                                    FuelioClock(requireNotNull(wallTime), f.fuel.lowercase())
                            if (hasLevel && level == null) ignoredLevels += line
                            if (level != null) levelLines[f.id] = line
                            // A Fuelio StationID is useful as a grouping constraint, never as a
                            // MIMIT id.
                            stationKeys[f.id] = get("stationid").takeUnless { it == "0" }.orEmpty()
                        }
                    }
                    "costcategories" -> categories[get("costtypeid")] = get("name")
                    "costs" -> {
                        if (flag("istemplate")) {
                            templates++
                            continue
                        }
                        val category =
                            categories[get("costtypeid")] ?: get("category").ifBlank { "Fuelio" }
                        val whenPaid = date(get("date", "data"), pattern)
                        val due =
                            get("reminddate")
                                .takeIf { it.isNotBlank() && it != "2011-01-01" }
                                ?.let { date(it, pattern) }
                                .orEmpty()
                        val c =
                            Cost(
                                car = vehicle.id,
                                date = whenPaid,
                                title = get("costtitle", "title").ifBlank { category },
                                category = category,
                                km = number("odo")?.times(distFactor)?.takeIf { it > 0 },
                                cents = requireNotNull(get("cost", "price").toCents()),
                                note = get("notes", "note"),
                                dueOn = due,
                                dueKm = number("remindodo")?.times(distFactor)?.takeIf { it > 0 },
                                done = flag("completed"),
                            )
                        Book(vehicles = listOf(vehicle), costs = listOf(c)).checked()
                        val id =
                            listOf(
                                c.date,
                                c.title,
                                c.cents,
                                c.km,
                                c.category,
                                c.note,
                                line.takeIf { nativeStops },
                            )
                        if (id in costs) duplicates++ else costs[id] = c
                    }
                }
            } catch (_: Exception) {
                rejected += line
            }
        }
        require(fills.isNotEmpty() || costs.isNotEmpty())
        val labelled = labelFuels(fills.values.toList(), dieselTank)
        val named = labelled.first
        if (vehicle.fuel.isBlank()) {
            val mostUsed =
                named
                    .filter { it.tank == 1 && it.fuel.isNotBlank() }
                    .groupingBy { it.fuel }
                    .eachCount()
                    .maxByOrNull { it.value }
                    ?.key
            vehicle = vehicle.copy(fuel = mostUsed.orEmpty())
        }
        val visits = if (nativeStops) named else combineVisits(named, stationKeys)
        val invalid = mutableSetOf<String>()
        if (levelLines.isNotEmpty()) {
            val groups =
                visits
                    .filter { it.stop.isNotBlank() && it.measure == "L" }
                    .groupBy { it.stop to it.tank }
            for (group in groups.values) {
                var delivered = 0.0
                for (line in group.sortedWith(fillOrder)) {
                    delivered += line.liters
                    val level = line.tankAfterL ?: continue
                    if (!validTankLevel(level, delivered, vehicle.capacityFor(line.tank))) {
                        invalid += line.id
                        ignoredLevels += levelLines.getValue(line.id)
                    }
                }
            }
        }
        return Migration(
            vehicle,
            visits.map { if (it.id in invalid) it.copy(tankAfterL = null) else it },
            costs.values.toList(),
            rejected,
            duplicates,
            templates,
            labelled.second,
            ignoredLevels.sorted(),
            sourceCurrency,
            sourceTimes,
            levelLines,
        )
    }

    // Only propose HVO when the file itself labels a purchase for this code.
    // Custom codes survive both import and a later export.
    private fun labelFuels(
        rows: List<Fill>,
        dieselTank: Boolean,
    ): Pair<List<Fill>, Map<Int, String>> {
        val names =
            rows
                .filter { it.fuel.isBlank() && it.fuelioType != null }
                .groupBy { it.fuelioType!! }
                .toSortedMap()
                .mapValues { (code, group) ->
                    val labels = group.map { it.note.trim().uppercase(Locale.ROOT) }
                    when {
                        labels.any { it == "HVO" || it == "HVO100" } -> "HVO"
                        labels.any { it == "GASOLIO" || it == "DIESEL" } ||
                            dieselTank && code == 201 -> "Diesel"
                        else -> "Fuelio $code"
                    }
                }
        return rows.map { f -> f.copy(fuel = f.fuel.ifBlank { names[f.fuelioType].orEmpty() }) } to
            names
    }

    private fun combineVisits(rows: List<Fill>, stationKeys: Map<String, String>): List<Fill> {
        val result = rows.toMutableList()
        val candidates =
            rows.indices
                .filter {
                    rows[it].let { f ->
                        f.at != null && f.measure == "L" && !f.missed && f.fuel.isNotBlank()
                    }
                }
                .groupBy { i ->
                    val f = rows[i]
                    listOf(
                        f.date,
                        f.km,
                        f.tank,
                        f.stationId,
                        f.station.lowercase(),
                        f.location,
                        stationKeys[f.id],
                    )
                }
        for (indexes in candidates.values) {
            if (indexes.size < 2) continue
            val order = indexes.sortedWith(compareBy({ rows[it].at }, { rows[it].full }))
            var pos = 0
            while (pos < order.lastIndex) {
                val start = pos
                val first = rows[order[start]]
                val fuels = mutableSetOf(first.fuelioType?.toString() ?: first.fuel.lowercase())
                while (pos < order.lastIndex) {
                    val next = rows[order[pos + 1]]
                    if (
                        next.at!! - first.at!! > 20 * 60_000L ||
                            !fuels.add(next.fuelioType?.toString() ?: next.fuel.lowercase())
                    )
                        break
                    pos++
                }
                if (pos > start) {
                    val visit = uuid()
                    val group = order.subList(start, pos + 1)
                    val closes =
                        group.any { rows[it].full } && rows[group.last()].tankAfterL == null
                    for (i in group) {
                        result[i] = rows[i].copy(stop = visit, full = closes && i == group.last())
                    }
                }
                pos++
            }
        }
        return result
    }

    private fun coordinates(latitude: String, longitude: String): String {
        val lat = latitude.decimal()?.takeIf { it in -90.0..90.0 } ?: return ""
        val lon = longitude.decimal()?.takeIf { it in -180.0..180.0 } ?: return ""
        return if (lat == 0.0 && lon == 0.0) "" else "$lat,$lon"
    }

    private fun needsPrefix(s: String) = s.trimStart().firstOrNull() in listOf('=', '+', '-', '@')

    private fun row(vararg fields: Any?): String =
        fields.joinToString(",") { value ->
            val s = value?.toString().orEmpty()
            val safe = if (value is String && needsPrefix(s)) "'$s" else s
            "\"" + safe.replace("\"", "\"\"") + "\""
        } + "\r\n"

    fun export(car: Vehicle, data: Summary): String = buildString {
        val u = car.units
        val du = if (u == Units.METRIC) 0 else 1
        val vu =
            when (u) {
                Units.US -> 1
                Units.UK -> 2
                else -> 0
            }
        append(row("## Vehicle"))
        append(
            row(
                "Name",
                "Description",
                "DistUnit",
                "FuelUnit",
                "ConsumptionUnit",
                "ImportCSVDateFormat",
                "VIN",
                "Insurance",
                "Plate",
                "Make",
                "Model",
                "Year",
                "TankCount",
                "Tank1Type",
                "Tank2Type",
                "Currency",
                "Tank1Capacity",
                "DefaultFuel",
            )
        )
        append(
            row(
                car.name,
                car.note,
                du,
                vu,
                du,
                "yyyy-MM-dd",
                "",
                "",
                car.plate,
                "",
                "",
                "",
                data.fills.maxOfOrNull { it.tank } ?: 1,
                if (car.fuel.equals("Diesel", true) || car.fuel.equals("HVO", true)) 200 else 100,
                0,
                car.currency,
                car.capacityL?.div(u.liters),
                car.fuel,
            )
        )
        append(row("## Log"))
        val vol =
            if (data.fills.any { it.measure != "L" }) "see Measure"
            else
                when (u) {
                    Units.US -> "us gallons"
                    Units.UK -> "uk gallons"
                    else -> "litres"
                }
        append(
            row(
                "Data",
                "Odo (" + u.distance + ")",
                "Fuel ($vol)",
                "Full",
                "Price (optional)",
                "Consumption (optional)",
                "latitude (optional)",
                "longitude (optional)",
                "City (optional)",
                "Notes (optional)",
                "Missed",
                "TankNumber",
                "FuelType",
                "VolumePrice",
                "StationID (optional)",
                "TankCalc",
                "PitStopAt",
                "PitStopVisit",
                "FuelName",
                "Measure",
                "MIMITID",
                "LocalStationID",
                "OtherStationID",
            )
        )
        val dateTime = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm", Locale.ROOT)
        data.fills.asReversed().forEach { f ->
            val withTime =
                f.at
                    ?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()) }
                    ?.takeIf { it.toLocalDate().toString() == f.date }
                    ?.format(dateTime)
            append(
                row(
                    withTime ?: f.date,
                    f.km / u.km,
                    f.liters / f.volumeFactor(u),
                    if (f.full) 1 else if (f.tankAfterL != null) 2 else 0,
                    f.cents?.let { it / 100.0 },
                    null,
                    f.location.substringBefore(',', "").decimal(),
                    f.location.substringAfter(',', "").decimal(),
                    f.station,
                    f.note,
                    if (f.missed) 1 else 0,
                    f.tank,
                    f.fuelioType ?: 0,
                    f.price?.times(f.volumeFactor(u)),
                    null,
                    f.tankAfterL?.div(u.liters),
                    f.at,
                    f.stop,
                    f.fuel,
                    f.measure,
                    f.stationId.takeIf { id -> id.all { it.isDigit() } },
                    f.stationId.takeIf { it.startsWith("local-") },
                    f.stationId.takeUnless { id ->
                        id.startsWith("local-") || id.all { it.isDigit() }
                    },
                )
            )
        }
        val cats = data.costs.map { it.category }.distinct()
        append(row("## CostCategories"))
        append(row("CostTypeID", "Name", "priority", "color"))
        cats.forEachIndexed { index, c -> append(row(index + 1, c, 0, "#00796B")) }
        append(row("## Costs"))
        append(
            row(
                "CostTitle",
                "Date",
                "Odo",
                "CostTypeID",
                "Notes",
                "Cost",
                "flag",
                "idR",
                "read",
                "RemindOdo",
                "RemindDate",
                "isTemplate",
                "RepeatOdo",
                "RepeatMonths",
                "Completed",
            )
        )
        data.costs.asReversed().forEach { c ->
            append(
                row(
                    c.title,
                    c.date,
                    c.km?.div(u.km),
                    cats.indexOf(c.category) + 1,
                    c.note,
                    c.cents / 100.0,
                    0,
                    0,
                    1,
                    c.dueKm?.div(u.km),
                    c.dueOn,
                    0,
                    0,
                    0,
                    if (c.done) 1 else 0,
                )
            )
        }
    }

    fun readingsCsv(data: Summary) = buildString {
        append(
            row(
                "session",
                "UTC",
                "source",
                "rpm",
                "km/h",
                "coolant_C",
                "ECU_V",
                "fuel_percent",
                "km",
                "load_percent",
                "intake_C",
                "throttle_percent",
                "oil_C",
                "L/h",
                "MIL",
                "stored_DTC_at_start",
                "OBFCM_total_km",
                "OBFCM_total_L",
                "trip_km",
                "flow_km",
                "integrated_L",
                "DPF_soot_g",
                "DPF_open_g/L",
                "DPF_closed_g/L",
                "DPF_delta_mbar",
                "DPF_since_km",
                "DPF_mean10_km",
                "D52F_index_pct",
                "DPF_request",
                "DPF_permitted",
                "DPF_regenerating",
                "DPF_active_type",
                "DPF_trigger_percent",
                "DPF_mean_km",
                "DPF_mean_minutes",
                "DPF_in_C",
                "DPF_out_C",
                "precat_in_C",
                "precat_out_C",
                "deNOx_C",
                "EGT_bank1_1_C",
                "EGT_bank1_2_C",
                "EGT_bank1_3_C",
                "EGT_bank1_4_C",
                "D526_little_endian",
            )
        )
        data.drives.asReversed().forEach { drive ->
            drive.samples.forEachIndexed { i, p ->
                append(
                    row(
                        drive.id,
                        java.time.Instant.ofEpochMilli(p.at),
                        drive.source,
                        p.rpm,
                        p.speed,
                        p.coolant,
                        p.volts,
                        p.tank,
                        p.odometer,
                        p.load,
                        p.intake,
                        p.throttle,
                        p.oil,
                        p.rate,
                        p.mil,
                        if (i == 0) drive.codes?.joinToString(" ").orEmpty() else "",
                        p.lifetime?.km,
                        p.lifetime?.liters,
                        p.motion?.km,
                        p.motion?.meteredKm,
                        p.motion?.liters,
                        p.filter?.sootG,
                        p.filter?.openGL,
                        p.filter?.closedGL,
                        p.filter?.pressureMbar,
                        p.filter?.sinceKm,
                        p.filter?.mean10Km,
                        p.filter?.ashPercent,
                        p.filter?.requested,
                        p.filter?.allowed,
                        p.filter?.running,
                        p.filter?.active,
                        p.filter?.threshold,
                        p.filter?.averageKm,
                        p.filter?.averageMinutes,
                        p.filter?.inletC,
                        p.filter?.outletC,
                        p.filter?.preCatInC,
                        p.filter?.preCatOutC,
                        p.filter?.deNoxC,
                        p.filter?.egt1C,
                        p.filter?.egt2C,
                        p.filter?.egt3C,
                        p.filter?.egt4C,
                        p.filter?.sootLittleEndian,
                    )
                )
            }
        }
    }
}
