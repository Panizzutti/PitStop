package io.github.panizzutti.pitstop.ui

import android.content.Intent
import android.os.SystemClock
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*
import androidx.core.net.toUri
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.europe.*
import io.github.panizzutti.pitstop.stops.*
import java.util.Locale
import kotlin.math.*
import kotlinx.coroutines.*

internal fun String.amount(): Double? =
    trim()
        .replace(',', '.')
        .takeIf {
            it.length in 1..16 && it.matches(Regex("""-?(?:\d+(?:\.\d*)?|\.\d+)"""))
        }
        ?.toDoubleOrNull()
        ?.takeIf { it.isFinite() }

internal enum class Waypoint(val label: Int) {
    START(R.string.d_start),
    STOP(R.string.d_target),
    END(R.string.d_destination),
    AREA(R.string.d_area),
}

internal fun Lang.fuelTitle(fuel: String, ratio: Int) =
    if (fuel == BOTH) "$ratio% HVO + " + this(R.string.ps_diesel) else fuel(fuel)

internal fun Lang.pin(p: Pin) = plain(p.lat, 5) + " · " + plain(p.lon, 5)

internal fun Lang.pumpTitle(site: PumpSite) = site.station.name.ifBlank { this(R.string.d_target) }

internal fun Lang.priceLabel(q: PumpQuote): String {
    val digits = if (q.price >= 100) 1 else 3
    val rounded = q.price.toBigDecimal().setScale(digits, java.math.RoundingMode.HALF_UP)
    return num(rounded.toDouble(), digits, true) + " " + currency(q.currency) + "/L"
}

@Stable
internal class DetourState(
    val u: GarageUi,
    val c: Vehicle,
    summary: Summary,
    private val scope: CoroutineScope,
) {
    val t = u.t
    val demo = u.demo
    val files = NationalFiles()
    val atlas = Atlas(u.app)
    val ratio =
        u.detourOffer?.takeIf { it.diesel != null }?.ratio
            ?: if (demo) 30
            else
                u.app.settings
                    .getInt("ratio." + c.id + "." + summary.preferredTank(), 30)
                    .coerceIn(0, 100)
    private val fills =
        summary.fills.filter { it.tank == summary.preferredTank() && it.measure == "L" }
    private val initSite = u.detourOffer?.forComparison()
    val fuels = pumpFuels + BOTH
    private val original = initSite?.quotes?.firstOrNull { it.fuel in fuels }
    val currencies =
        (regions.values.map { it.currency } + listOf(c.currency, "USD")).distinct().sorted()
    val units = c.units
    private val progress = summary.progress(c, summary.preferredTank())
    val initialUse = t.plain(progress.forecastL100 ?: c.seedL100 ?: if (demo) 6.0 else null, 2)
    var find by mutableStateOf(u.current.id == "find")
    var country by
        mutableStateOf(
            if (demo || original != null) "IT"
            else Locale.getDefault().country.takeIf { it in regions } ?: "IT"
        )
    val region
        get() = regions.getValue(country)

    var fuel by
        mutableStateOf((original?.fuel ?: fuelKind(c.fuel)).takeIf { it in fuels } ?: "Diesel")
        private set

    var radius by mutableIntStateOf(10)
    var center by
        mutableStateOf(
            u.detourHere ?: initSite?.pin ?: if (demo) Pin(45.073, 7.684) else region.capital
        )
    var pinEditor by mutableStateOf<Waypoint?>(null)
    var start by mutableStateOf(u.detourHere)
    var stop by mutableStateOf(initSite?.pin)
    var end by mutableStateOf<Pin?>(null)
    var candidate by mutableStateOf(initSite)
    var candidatePrice by mutableStateOf(original)
    var reference by mutableStateOf<PumpSite?>(null)
    var referencePrice by mutableStateOf<PumpQuote?>(null)
    var base by mutableStateOf(c.currency)
    var foreign by mutableStateOf(original?.currency ?: c.currency)
    var fx by mutableStateOf("")
    var fxDate by mutableStateOf("")
    var history by mutableStateOf("")
    var ref by mutableStateOf("")
    var other by mutableStateOf(t.plain(original?.price, 5))
    var volume by
        mutableStateOf(
            t.plain(
                (progress.tankCapacityL?.let { capacity ->
                        progress.remainingL?.let { (capacity - it).takeIf { it > .1 } }
                    } ?: fills.lastOrNull()?.liters)
                    ?.div(units.liters),
                2,
            )
        )
    var use by mutableStateOf(initialUse)
    var distance by mutableStateOf("")
    var road by mutableStateOf<RoadEstimate?>(null)
    var adjustRoad by mutableStateOf(false)
    var atlasReady by mutableStateOf(atlas.available())
    var results by mutableStateOf<List<PumpSite>?>(null)
    var cheapest by mutableStateOf(false)
    var isList by mutableStateOf(true)
    var mapFailed by mutableStateOf(false)
    var atlasMode by mutableStateOf(false)
    var term by mutableStateOf("")
    val keyField = androidx.compose.foundation.text.input.TextFieldState()
    val key
        get() = keyField.text.toString().trim()

    var busy by mutableStateOf(false)
    var error by mutableStateOf("")
    var focus by mutableStateOf<PumpSite?>(null)
    var aimReference by mutableStateOf(false)
    var requested by mutableStateOf<Pin?>(null)
    var target by mutableStateOf(MapTarget(center, 11.8, 0))
    val feed
        get() = integratedFeeds[country]

    val supported
        get() =
            if (country == "IT") fuel in setOf("HVO", "Diesel", "Benzina", "GPL", BOTH)
            else fuel in feed?.fuels.orEmpty()

    val activeSource
        get() = if (country == "IT") "MIMIT" else feed?.name.orEmpty()

    private var work: Job? = null
    private var token = 0

    init {
        lastPrice()
        if (demo && u.detourOffer == null) {
            ref = t.plain(1.829)
            history = ""
            volume = t.plain(45.0)
            use = t.plain(6.1)
            distance = t.plain(8.4)
            val site = sampleStations().all[1]
            val p = Offer(site, site.prices.first()).forComparison()
            candidate = p
            candidatePrice = p.cheapest
            other = t.plain(p.cheapest?.price)
            stop = p.pin
            start = center
        }
        if (!supported || (country == "DE" && key.isEmpty())) atlasMode = true
    }

    private fun lastPrice() {
        val recent = fills.lastOrNull {
            fuel != BOTH &&
                fuelKind(it.fuel) == fuel &&
                (it.price ?: 0.0) > 0 &&
                (fuel != "HVO" ||
                    it.fuel.lowercase().trim() in listOf("hvo", "hvo100", "hvo 100", "hvo 100%"))
        }
        ref = t.plain(recent?.price, 3)
        base = c.currency
        history = recent?.date.orEmpty()
    }

    fun resetFx() {
        fx = ""
        fxDate = ""
    }

    fun cancel() {
        token++
        work?.cancel()
        busy = false
        error = ""
    }

    private fun run(failure: Int = R.string.d_network, block: suspend () -> Unit) {
        cancel()
        val jobId = token
        busy = true
        work = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (token == jobId) error = t(failure)
            } finally {
                if (token == jobId) busy = false
            }
        }
    }

    fun product(next: String) {
        if (fuel == next) return
        fuel = next
        lastPrice()
        candidate = null
        reference = null
        referencePrice = null
        candidatePrice = null
        stop = null
        other = ""
        foreign = base
        clearRoad()
        resetFx()
        resetResults()
        if (!supported) atlasMode = true
    }

    fun searchCountry(code: String) {
        country = code
        term = ""
        updateCenter(region.capital)
        atlasMode = !supported || (code == "DE" && key.isEmpty())
    }

    fun updateCenter(pin: Pin) {
        center = pin
        target = MapTarget(pin, 11.8, target.request + 1)
        resetResults()
    }

    fun resetResults() {
        cancel()
        results = null
        focus = null
        requested = null
        cheapest = false
    }

    fun clearRoad() {
        road = null
        distance = ""
    }

    fun pin(point: Waypoint): Pin? =
        when (point) {
            Waypoint.START -> start
            Waypoint.STOP -> stop
            Waypoint.END -> end
            Waypoint.AREA -> center
        }

    fun waypoint(point: Waypoint, p: Pin?) {
        val old = pin(point)
        if (p == old || p != null && old != null && meters(p.lat, p.lon, old.lat, old.lon) < 1.0)
            return
        cancel()
        when (point) {
            Waypoint.START -> start = p
            Waypoint.STOP -> {
                stop = p
                if (candidate != null) {
                    candidate = null
                    candidatePrice = null
                    other = ""
                }
            }
            Waypoint.END -> end = p
            Waypoint.AREA -> {
                p?.let(::updateCenter)
                return
            }
        }
        clearRoad()
    }

    fun choose(site: PumpSite, q: PumpQuote?, asReference: Boolean) {
        cancel()
        if (asReference) {
            reference = site
            referencePrice = q
            history = ""
            ref = t.plain(q?.price, 5)
            base = site.currency
        } else {
            candidate = site
            candidatePrice = q
            stop = site.pin
            other = t.plain(q?.price, 5)
            foreign = site.currency
            clearRoad()
            adjustRoad = true
        }
        resetFx()
        aimReference = false
        focus = null
        find = false
    }

    fun savings(): Savings? {
        return comparePumps(
            ref.amount() ?: return null,
            other.amount() ?: return null,
            (volume.amount() ?: return null) * units.liters,
            use.amount() ?: return null,
            (distance.amount() ?: return null) * units.km,
            if (base == foreign) 1.0 else fx.amount() ?: return null,
        )
    }

    fun getRates() {
        val a = base
        val b = foreign
        run(R.string.d_fx_error) {
            val result =
                withContext(Dispatchers.IO) { exchange(PumpNetwork.get(FX_URL, 64 * 1024)) }
            val amount = result.cross(a, b) ?: error("FX")
            if (a == base && b == foreign) {
                fx = t.plain(amount, 8)
                fxDate = result.date.toString()
            }
        }
    }

    fun route() {
        val a = start
        val b = stop
        val dest = end
        if (a == null || b == null) {
            error = t(R.string.d_missing)
            return
        }
        if (!Routing.accept(SystemClock.elapsedRealtime())) {
            error = t(R.string.d_route_busy)
            return
        }
        run(R.string.d_route_error) {
            val value = withContext(Dispatchers.IO) { Routing.lookup(a, b, dest, PumpNetwork) }
            if (a == start && b == stop && dest == end) {
                road = value
                distance = t.plain(value.extraKm / units.km, 3)
            }
        }
    }

    fun prepareAtlas(erase: Boolean = false) {
        resetResults()
        run {
            withContext(Dispatchers.IO) {
                if (erase) atlas.erase() else atlas.download(PumpNetwork)
            }
            atlasReady = atlas.available()
        }
    }

    fun query() {
        val code = country
        val q = PumpQuery(center.lat, center.lon, fuel, radius.toDouble())
        val offline = atlasMode
        val selected = if (code == "DE") germanFeed(key) else feed
        val text = if (offline) term.trim() else ""
        resetResults()
        if (!offline && code == "DE" && key.isBlank()) {
            error = t(R.string.d_key_needed)
            return
        }
        run {
            val rows =
                withContext(Dispatchers.IO) {
                    when {
                        demo -> {
                            val demoData = sampleStations()
                            if (offline) demoData.all.map { PumpSite("IT", it) }
                            else matchingSites("IT", italianQuotes(demoData, q, ratio), q)
                        }
                        offline -> atlas.search(q, code, text)
                        code == "IT" ->
                            matchingSites(
                                code,
                                italianQuotes(u.app.watch.directory.index(), q, ratio),
                                q,
                            )
                        selected != null && fuel in selected.fuels -> {
                            val prices =
                                selected.lookup(q, if (selected.sharesArea) PumpNetwork else files)
                            matchingSites(code, prices, q)
                        }
                        else -> emptyList()
                    }
                }
            requested = center
            results = rows
            val near = rows.firstOrNull()
            if (near != null) {
                val p = if (text.isNotEmpty()) near.pin else center
                val zoom =
                    when {
                        text.isNotEmpty() -> 13.0
                        radius <= 3 -> 12.0
                        radius <= 10 -> 10.5
                        else -> 9.0
                    }
                target = MapTarget(p, zoom, target.request + 1)
            }
        }
    }

    fun locate(point: Waypoint) =
        run(R.string.ps_gps_unavailable_enter_a_town) {
            val l = if (demo) null else position(u.app, allowApproximate = true) ?: error("GPS")
            val p = if (demo) Pin(45.073, 7.684) else Pin(l!!.latitude, l.longitude)
            if (point == Waypoint.AREA) {
                val closest =
                    if (atlasReady && !demo)
                        withContext(Dispatchers.IO) {
                            atlas.search(PumpQuery(p.lat, p.lon, fuel, 25.0)).firstOrNull()?.country
                        }
                    else null
                if (closest != null && closest != country) searchCountry(closest)
                term = ""
                updateCenter(p)
                if (start == null && distance.isBlank() && road == null) start = p
            } else waypoint(point, p)
            if (l != null && l.accuracy > 125f)
                error = t(R.string.ps_approximate_location_check_the_station)
        }

    fun open(url: String) {
        runCatching {
            u.app.startActivity(
                Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
            .onFailure { error = t(R.string.ps_no_application_can_open_this_link) }
    }
}
