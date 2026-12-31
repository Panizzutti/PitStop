package io.github.panizzutti.pitstop.data

import io.github.panizzutti.pitstop.stops.fuelKind
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.time.temporal.ChronoField
import java.util.Locale
import kotlin.math.abs

data class Migration(
    val vehicle: Vehicle,
    val fills: List<Fill>,
    val costs: List<Cost>,
    val rejected: List<Int>,
    val duplicates: Int,
    val skippedTemplates: Int,
    val fuelNames: Map<Int, String> = emptyMap(),
    val ignoredLevels: List<Int> = emptyList(),
) {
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
        val c =
            target?.copy(
                capacityL = target.capacityL ?: vehicle.capacityL,
                fuel = target.fuel.ifBlank { vehicle.fuel },
            ) ?: vehicle
        val (newFills, newCosts) = newRows(book, c.id)
        return book
            .copy(
                vehicles = book.vehicles.upsert(c),
                fills = book.fills + newFills.map { it.copy(car = c.id) },
                costs = book.costs + newCosts.map { it.copy(car = c.id) },
            )
            .checked()
    }

    fun countNew(book: Book, target: Vehicle?): Pair<Int, Int> {
        if (target == null) return fills.size to costs.size
        val (newFills, newCosts) = newRows(book, target.id)
        return newFills.size to newCosts.size
    }

    private fun newRows(book: Book, car: String): Pair<List<Fill>, List<Cost>> {
        val existing = book.fills.filter { it.car == car }.groupBy { it.date }
        val expenses = book.costs.filter { it.car == car }.groupBy { it.date }
        return fills.filter { f -> existing[f.date].orEmpty().none { sameFill(f, it) } } to
            costs.filter { c -> expenses[c.date].orEmpty().none { sameCost(c, it) } }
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
        a.km == b.km &&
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
    private fun stamp(s: String, pattern: String): Pair<String, Long?> {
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
                    .atZone(ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()
                    .takeIf { it > 0 }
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
        val categories = mutableMapOf<String, String>()
        val ignoredLevels = mutableListOf<Int>()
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
            fun get(vararg names: String): String =
                row.getOrNull(headers.indexOfFirst { it in names }).orEmpty()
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
                vehicle =
                    vehicle.copy(
                        name = get("name").ifBlank { "Fuelio" },
                        fuel = get("defaultfuel"),
                        capacityL =
                            get("tank1capacity").decimal()?.times(volFactor)?.takeIf {
                                it > 0 && it <= 1e6
                            },
                        plate = get("plate"),
                        currency =
                            get("currency").takeIf { it.matches(Regex("[A-Z]{3}")) } ?: "EUR",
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
                                if (it.isBlank()) unit?.let { price -> totalCents(volume, price) }
                                else requireNotNull(it.toCents())
                            }
                        val (day, clock) = stamp(get("data", "date"), pattern)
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
                                location =
                                    listOf(get("latitude"), get("longitude"))
                                        .takeIf { parts ->
                                            parts.all { it.decimal() != null } &&
                                                parts.any { it.decimal() != 0.0 }
                                        }
                                        ?.joinToString(",")
                                        .orEmpty(),
                            )
                        Book(vehicles = listOf(vehicle), fills = listOf(f)).checked()
                        val id =
                            listOf(
                                f.date,
                                f.km,
                                f.liters,
                                f.cents,
                                f.tank,
                                f.measure,
                                f.fuel.lowercase(),
                                f.fuelioType,
                            )
                        if (id in fills) duplicates++
                        else {
                            fills[id] = f
                            if (hasLevel && level == null) ignoredLevels += line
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
                        val id = listOf(c.date, c.title, c.cents, c.km, c.category, c.note)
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
        return Migration(
            vehicle,
            if (nativeStops) named else combineVisits(named, stationKeys),
            costs.values.toList(),
            rejected,
            duplicates,
            templates,
            labelled.second,
            ignoredLevels,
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

    private fun row(vararg fields: Any?): String =
        fields.joinToString(",") { value ->
            val s = value?.toString().orEmpty()
            val safe =
                if (value is String && s.trimStart().firstOrNull() in listOf('=', '+', '-', '@'))
                    "'$s"
                else s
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
                    f.location.substringBefore(',', ""),
                    f.location.substringAfter(',', ""),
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
                "DPF_ash_percent",
                "DPF_request",
                "DPF_permitted",
                "DPF_regenerating",
                "DPF_active_type",
                "DPF_trigger_percent",
                "DPF_mean_km",
                "DPF_mean_minutes",
                "DPF_in_C",
                "DPF_out_C",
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
                    )
                )
            }
        }
    }
}
