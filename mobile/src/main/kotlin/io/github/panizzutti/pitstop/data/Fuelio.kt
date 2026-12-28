package io.github.panizzutti.pitstop.data

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale
import kotlin.math.abs

data class Migration(
    val vehicle: Vehicle,
    val fills: List<Fill>,
    val costs: List<Cost>,
    val rejected: List<Int>,
    val duplicates: Int,
    val skippedTemplates: Int,
) {
    fun applyTo(book: Book, target: Vehicle? = null): Book {
        val c = target ?: vehicle
        val old = book.summary(c.id)
        return book
            .copy(
                vehicles = book.vehicles.upsert(c),
                fills =
                    book.fills +
                        fills
                            .filterNot { f -> old.fills.any { sameFill(f, it) } }
                            .map { it.copy(car = c.id) },
                costs =
                    book.costs +
                        costs
                            .filterNot { cost -> old.costs.any { sameCost(cost, it) } }
                            .map { it.copy(car = c.id) },
            )
            .checked()
    }

    fun countNew(book: Book, target: Vehicle?): Pair<Int, Int> {
        if (target == null) return fills.size to costs.size
        val old = book.summary(target.id)
        return fills.count { f -> old.fills.none { sameFill(f, it) } } to
            costs.count { cost -> old.costs.none { sameCost(cost, it) } }
    }
}

private fun sameFill(a: Fill, b: Fill) =
    a.date == b.date &&
        a.tank == b.tank &&
        a.measure == b.measure &&
        (a.fuel.isBlank() || b.fuel.isBlank() || a.fuel.equals(b.fuel, true)) &&
        abs(a.km - b.km) < 0.001 &&
        abs(a.liters - b.liters) < 0.0001 &&
        a.cents == b.cents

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

    private fun date(s: String, pattern: String): String {
        val fmt =
            DateTimeFormatter.ofPattern(pattern.replace("yyyy", "uuuu"), Locale.ROOT)
                .withResolverStyle(ResolverStyle.STRICT)
        return LocalDate.parse(s, fmt).toString()
    }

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
        val categories = mutableMapOf<String, String>()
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
                vehicle =
                    vehicle.copy(
                        name = get("name").ifBlank { "Fuelio" },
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
                        val f =
                            Fill(
                                car = vehicle.id,
                                date = date(get("data", "date"), pattern),
                                km = requireNotNull(number("odo", "odometer")) * distFactor,
                                liters = volume,
                                full = flag("full", true),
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
                                    },
                                tank = get("tanknumber").ifBlank { "1" }.toInt(),
                                location =
                                    listOf(get("latitude"), get("longitude"))
                                        .takeIf { parts -> parts.all { it.decimal() != null } }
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
                            )
                        if (id in fills) duplicates++ else fills[id] = f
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
        return Migration(
            vehicle,
            fills.values.toList(),
            costs.values.toList(),
            rejected,
            duplicates,
            templates,
        )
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
                100,
                0,
                car.currency,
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
                "FuelName",
                "Measure",
                "MIMITID",
                "LocalStationID",
            )
        )
        data.fills.asReversed().forEach { f ->
            append(
                row(
                    f.date,
                    f.km / u.km,
                    f.liters / f.volumeFactor(u),
                    if (f.full) 1 else 0,
                    f.cents?.let { it / 100.0 },
                    null,
                    f.location.substringBefore(',', ""),
                    f.location.substringAfter(',', ""),
                    f.station,
                    f.note,
                    if (f.missed) 1 else 0,
                    f.tank,
                    0,
                    f.price?.times(f.volumeFactor(u)),
                    null,
                    f.fuel,
                    f.measure,
                    f.stationId.takeUnless { it.startsWith("local-") },
                    f.stationId.takeIf { it.startsWith("local-") },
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
