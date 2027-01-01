package io.github.panizzutti.pitstop.data

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import kotlinx.serialization.*
import kotlinx.serialization.json.Json

val codec = Json {
    encodeDefaults = true
    explicitNulls = false
}
const val MAX_BYTES = 32 * 1024 * 1024

fun uuid(): String = UUID.randomUUID().toString()

interface Row {
    val id: String
}

interface Owned : Row {
    val car: String
}

@Serializable
enum class Units(val distance: String, val volume: String, val km: Double, val liters: Double) {
    METRIC("km", "L", 1.0, 1.0),
    US("mi", "gal US", 1.609344, 3.785411784),
    UK("mi", "gal UK", 1.609344, 4.54609),
    MILES_L("mi", "L", 1.609344, 1.0);

    val efficiency: String
        get() = if (this == METRIC) "L/100 km" else if (this == MILES_L) "mi/L" else "mpg"

    fun efficiency(kmDriven: Double, burned: Double): Double =
        if (this == METRIC) burned * 100 / kmDriven else (kmDriven / km) / (burned / liters)
}

@Serializable
data class Vehicle(
    override val id: String = uuid(),
    val name: String,
    val fuel: String = "Diesel",
    val currency: String = "EUR",
    val units: Units = Units.METRIC,
    val plate: String = "",
    val capacityL: Double? = null,
    val note: String = "",
    val seedL100: Double? = null,
) : Row

@Serializable
data class Fill(
    override val id: String = uuid(),
    override val car: String,
    val date: String,
    val km: Double,
    val liters: Double,
    val cents: Long? = null,
    val full: Boolean = true,
    val missed: Boolean = false,
    val fuel: String = "",
    val station: String = "",
    val note: String = "",
    val tank: Int = 1,
    val pricePerLiter: Double? = null,
    val location: String = "",
    val measure: String = "L",
    val stationId: String = "",
    val stop: String = "",
    val at: Long? = null,
    // Observed total after this purchase, in litres. A missing reading is different from zero.
    val tankAfterL: Double? = null,
    val fuelioType: Int? = null,
) : Owned {
    fun volumeFactor(u: Units) = if (measure == "L") u.liters else 1.0

    fun volumeLabel(u: Units) = if (measure == "L") u.volume else measure

    val price: Double?
        get() = pricePerLiter ?: cents?.let { it / (liters * 100) }
}

// A mixed stop closes once. Put a level recorded for the whole stop after other
// products with the same timestamp, even after the database has reordered rows.
internal val fillOrder =
    compareBy<Fill>({ it.date }, { it.km }, { it.full }, { it.at }, { it.tankAfterL != null })

@Serializable
data class Cost(
    override val id: String = uuid(),
    override val car: String,
    val date: String,
    val title: String,
    val category: String,
    val cents: Long,
    val km: Double? = null,
    val note: String = "",
    val dueOn: String = "",
    val dueKm: Double? = null,
    val done: Boolean = false,
) : Owned

// PID values are always stored in SI units, independently of display preferences.
// Null means the ECU did not supply the value. Zero is a valid observation.
@Serializable
data class Reading(
    val at: Long,
    val rpm: Double? = null,
    val speed: Double? = null,
    val coolant: Double? = null,
    val volts: Double? = null,
    val tank: Double? = null,
    val odometer: Double? = null,
    val load: Double? = null,
    val intake: Double? = null,
    val throttle: Double? = null,
    val oil: Double? = null,
    val rate: Double? = null,
    val mil: Boolean? = null,
    val filter: FilterReading? = null,
    val motion: Motion? = null,
    val measured: FuelMeter? = null,
    val lifetime: Lifetime? = null,
) {
    fun hasValues() =
        listOf(rpm, speed, coolant, volts, tank, odometer, load, intake, throttle, oil, rate).any {
            it != null
        } || mil != null || filter != null || motion != null || lifetime != null
}

@Serializable
data class Drive(
    override val id: String = uuid(),
    override val car: String,
    val source: String,
    val samples: List<Reading>,
    // null = Mode 03 unavailable. Empty = the ECU replied with no stored codes.
    val codes: List<String>? = null,
) : Owned {
    val start: Long
        get() = samples.first().at

    val end: Long
        get() = samples.last().at
}

@Serializable
data class Book(
    val schema: Int = 1,
    val vehicles: List<Vehicle> = emptyList(),
    val fills: List<Fill> = emptyList(),
    val costs: List<Cost> = emptyList(),
    val drives: List<Drive> = emptyList(),
) {
    fun all(): List<Row> = vehicles + fills + costs + drives

    fun summary(car: String) =
        Summary(
            fills.filter { it.car == car }.sortedWith(fillOrder),
            costs.filter { it.car == car }.sortedBy { it.date },
            drives.filter { it.car == car }.sortedByDescending { it.start },
        )

    fun withoutCar(id: String) =
        copy(
            vehicles = vehicles.filterNot { it.id == id },
            fills = fills.filterNot { it.car == id },
            costs = costs.filterNot { it.car == id },
            drives = drives.filterNot { it.car == id },
        )

    fun checked(): Book {
        require(schema == 1)
        val rows = all()
        require(rows.size <= 150_000 && rows.map { it.id }.toSet().size == rows.size)
        val ids = vehicles.map { it.id }.toSet()
        require(vehicles.size <= 1000)
        rows.forEach {
            require(it.id.matches(idPattern))
            if (it is Owned) require(it.car in ids)
        }
        vehicles.forEach {
            require(it.name.isNotBlank() && it.name.length <= 100 && it.plate.length <= 40)
            require(
                it.fuel.length <= 80 &&
                    it.currency.matches(currencyPattern) &&
                    it.note.length <= 4000
            )
            require(it.seedL100 == null || it.seedL100 in 0.01..1000.0)
            require(it.capacityL == null || it.capacityL > 0 && it.capacityL <= 1e6)
        }
        fills.forEach {
            validDate(it.date)
            require(it.at == null || it.at in 1..32_503_680_000_000L)
            require(it.km in 0.0..1e9 && it.liters > 0 && it.liters <= 1e6 && it.tank in 1..99)
            require(it.cents == null || it.cents in 0..1_000_000_000_000L)
            require(it.fuelioType == null || it.fuelioType in 1..999999)
            require(
                it.tankAfterL == null ||
                    (!it.full &&
                        it.measure == "L" &&
                        validTankLevel(it.tankAfterL, it.liters, null))
            )
            require(it.pricePerLiter == null || it.pricePerLiter in 0.0..1e8)
            require(
                it.measure in setOf("L", "kg", "kWh") &&
                    it.stationId.length <= 64 &&
                    it.stop.length <= 80
            )
            require(
                it.fuel.length <= 80 &&
                    it.station.length <= 512 &&
                    it.note.length <= 4000 &&
                    it.location.length <= 256
            )
        }
        costs.forEach {
            validDate(it.date)
            if (it.dueOn.isNotEmpty()) validDate(it.dueOn)
            require(
                it.cents in 0..1_000_000_000_000L && it.title.isNotBlank() && it.title.length <= 256
            )
            require(it.category.length <= 150 && it.note.length <= 4000)
            require(it.km == null || it.km in 0.0..1e9)
            require(it.dueKm == null || it.dueKm in 0.0..1e9)
        }
        drives.forEach { drive ->
            require(
                drive.samples.size in 1..4096 &&
                    drive.source in setOf("BT", "BLE", "WIFI", "GPS", "ODO")
            )
            if (drive.source == "ODO") require(drive.samples.size == 1)
            if (drive.source in setOf("ODO", "GPS")) require(drive.codes == null)
            require(
                drive.codes == null ||
                    drive.codes.size <= 256 && drive.codes.all { it.matches(dtcPattern) }
            )
            var last = 0L
            for (p in drive.samples) {
                require(p.at > last && p.at <= 32_503_680_000_000L && p.hasValues())
                last = p.at
                p.filter?.validate()
                p.lifetime?.let {
                    require(it.km in 0.0..429496729.4 && it.liters in 0.0..42949672.94)
                }
                p.motion?.validate()
                p.measured?.let {
                    require(
                        drive.source == "ODO" &&
                            it.liters in 0.0..1e6 &&
                            it.tank in 1..99 &&
                            it.fullId.matches(idPattern)
                    )
                }
                if (drive.source == "ODO")
                    require(
                        p.odometer != null &&
                            p == Reading(p.at, odometer = p.odometer, measured = p.measured)
                    )
                if (drive.source == "GPS")
                    require(p.motion != null && p == Reading(p.at, motion = Motion(p.motion.km)))
                require(p.rpm == null || p.rpm in 0.0..16384.0)
                require(p.speed == null || p.speed in 0.0..255.0)
                require(p.odometer == null || p.odometer in 0.0..429496729.5)
                require(p.volts == null || p.volts in 0.0..100.0)
                require(p.rate == null || p.rate in 0.0..3276.75)
                require(listOfNotNull(p.tank, p.throttle, p.load).all { it in 0.0..100.0 })
                require(listOfNotNull(p.coolant, p.intake, p.oil).all { it in -40.0..215.0 })
            }
        }
        return this
    }

    companion object {
        private val idPattern = Regex("[a-zA-Z0-9_-]{1,80}")
        private val dtcPattern = Regex("[PCBU][0-3][0-9A-F]{3}")
        private val currencyPattern = Regex("[A-Z]{3}")

        private fun validDate(s: String) {
            require(s.length == 10 && LocalDate.parse(s).year in 1..9999)
        }

        fun from(rows: Collection<Row>) =
            Book(
                    vehicles = rows.filterIsInstance<Vehicle>(),
                    fills = rows.filterIsInstance<Fill>(),
                    costs = rows.filterIsInstance<Cost>(),
                    drives = rows.filterIsInstance<Drive>(),
                )
                .checked()
    }
}

fun <T : Row> List<T>.upsert(row: T): List<T> =
    if (any { it.id == row.id }) map { if (it.id == row.id) row else it } else this + row

fun String.decimal(): Double? = trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

fun String.toCents(): Long? =
    try {
        trim()
            .replace(',', '.')
            .toBigDecimal()
            .movePointRight(2)
            .setScale(0, RoundingMode.HALF_UP)
            .longValueExact()
    } catch (_: Exception) {
        null
    }

fun totalCents(amount: Double, price: Double): Long? =
    (BigDecimal.valueOf(amount) * BigDecimal.valueOf(price)).toPlainString().toCents()

data class Interval(
    val end: Fill,
    val distance: Double,
    val volume: Double,
    val cents: Long?,
    val start: Fill? = null,
) {
    fun efficiency(units: Units) = units.efficiency(distance, volume)
}

// A partial fill contributes to the next full tank. An unlogged stop breaks
// that sequence. Distinct vehicles and tanks must never share a baseline.
fun intervals(fills: List<Fill>): List<Interval> =
    fills
        .filter { it.measure == "L" }
        .groupBy { it.car to it.tank }
        .values
        .flatMap { group ->
            var base: Fill? = null
            var lastKm = -1.0
            var liters = 0.0
            var cents: Long? = 0L
            buildList {
                for (f in group.sortedWith(fillOrder)) {
                    if (f.missed || f.km < lastKm) base = null
                    lastKm = f.km
                    liters += f.liters
                    cents = if (cents != null && f.cents != null) cents!! + f.cents else null
                    if (f.full) {
                        val distance = base?.let { f.km - it.km } ?: 0.0
                        if (distance > 0.00001) add(Interval(f, distance, liters, cents, base))
                        base = f
                        liters = 0.0
                        cents = 0L
                    }
                }
            }
        }
        .sortedWith(compareBy({ it.end.date }, { it.end.km }))

data class Month(val month: YearMonth, val fuel: Long, val other: Long)

class Summary(val fills: List<Fill>, val costs: List<Cost>, drives: List<Drive>) {
    val records = drives
    val drives = records.filter { it.source != "GPS" && it.source != "ODO" }
    val checkpoints = records.filter { it.source == "ODO" || it.source == "GPS" }
    val cycles = intervals(fills)
    val multiTank = fills.map { it.tank }.distinct().size > 1
    val measured = cycles.sumOf { it.distance }
    val burned = cycles.sumOf { it.volume }
    val fuelSpent = fills.sumOf { it.cents ?: 0 }
    val otherSpent = costs.sumOf { it.cents }
    val latestOdo =
        this.drives.firstNotNullOfOrNull {
            it.samples.lastOrNull { p -> p.odometer != null }?.odometer
        }
    val km =
        listOfNotNull(
                fills.maxOfOrNull { it.km },
                costs.mapNotNull { it.km }.maxOrNull(),
                latestOdo,
                checkpoints.firstNotNullOfOrNull { it.samples.last().odometer },
            )
            .maxOrNull()
    val due =
        costs
            .filter { !it.done && (it.dueOn.isNotBlank() || it.dueKm != null) }
            .sortedWith(
                compareBy(
                    { if (it.dueOn.isEmpty()) "9999-12-31" else it.dueOn },
                    { it.dueKm ?: Double.MAX_VALUE },
                )
            )
    val distance =
        if (fills.size > 1) (fills.last().km - fills.first().km).coerceAtLeast(0.0) else 0.0

    fun average(units: Units) =
        if (measured > 0 && !multiTank) units.efficiency(measured, burned) else null

    fun fuelPerKm(): Double? {
        val known = cycles.filter { it.cents != null }
        return if (known.isEmpty() || multiTank) null
        else known.sumOf { it.cents!! } / (100.0 * known.sumOf { it.distance })
    }

    fun months(n: Int = 6, end: YearMonth = YearMonth.now()) =
        (n - 1 downTo 0).map { offset ->
            val month = end.minusMonths(offset.toLong())
            Month(
                month,
                fills.filter { it.date.startsWith(month.toString()) }.sumOf { it.cents ?: 0 },
                costs.filter { it.date.startsWith(month.toString()) }.sumOf { it.cents },
            )
        }
}
