package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.europe.*
import io.github.panizzutti.pitstop.stops.*
import kotlin.math.*
import kotlinx.coroutines.*

private const val BLANK_FEATURES = """{"type":"FeatureCollection","features":[]}"""

internal fun PumpSite.marker(): Offer {
    val p = cheapest
    val code = p?.let { Price(it.product, (it.price * 1000).roundToInt(), it.self == true) }
    return Offer(station, code)
}

@Composable
internal fun PumpMap(d: DetourState, rows: List<PumpSite>) {
    val t = d.t
    val offers = remember(rows) { rows.map { it.marker() } }
    val json = remember(offers) { offerGeoJson(offers) }
    val lookup = remember(offers) { offers.associateBy { it.station.id } }
    var last by remember { mutableStateOf<Pin?>(null) }
    Box(Modifier.fillMaxWidth().height(315.dp).clip(Radius).background(Panel)) {
        StationTiles(
            json,
            lookup,
            d.target,
            null,
            d.start,
            onStation = { id -> d.focus = rows.find { it.station.id == id } },
            onMove = { last = it.center },
            onFailure = {
                d.mapFailed = true
                d.isList = true
            },
            currency = t.currency(d.region.currency),
        )
        Icon(Icons.Rounded.Add, null, Modifier.size(24.dp).align(Alignment.Center), tint = White)
        Box(
            Modifier.align(Alignment.BottomEnd)
                .padding(10.dp)
                .clip(Capsule)
                .background(Ink.copy(.93f))
        ) {
            TextButton(
                onClick = {
                    d.term = ""
                    d.updateCenter(last ?: d.center)
                    if ((d.atlasMode && d.atlasReady) || (!d.atlasMode && d.supported)) d.query()
                },
                enabled = !d.busy,
            ) {
                Txt(t(R.string.d_move), 14, Mint, FontWeight.Bold)
            }
        }
        Box(
            Modifier.align(Alignment.TopEnd).padding(10.dp).clip(Capsule).background(Ink.copy(.92f))
        ) {
            Disc(Icons.Rounded.Close, White, 43, t(R.string.ps_close)) { d.isList = true }
        }
    }
}

@Composable
internal fun PointDialog(d: DetourState, point: Waypoint) {
    val t = d.t
    val current = d.pin(point)
    val base = current ?: d.stop ?: d.start ?: d.center
    var y by remember { mutableStateOf(t.plain(current?.lat, 5)) }
    var x by remember { mutableStateOf(t.plain(current?.lon, 5)) }
    val lat = y.amount()?.takeIf { it in -85.0..85.0 }
    val lon = x.amount()?.takeIf { it in -180.0..180.0 }
    val selected = if (lat != null && lon != null) Pin(lat, lon) else null
    var online by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var center by remember { mutableStateOf(base) }
    fun use(p: Pin) {
        y = t.plain(p.lat, 5)
        x = t.plain(p.lon, 5)
    }
    FullDialog(t(point.label), { d.pinEditor = null }) {
        Screen(gap = 11) {
            Hint(t(R.string.d_point), White)
            if (point == Waypoint.AREA) Hint(t(R.string.d_area_info))
            if (online) {
                Box(Modifier.fillMaxWidth().height(300.dp).clip(Radius).background(Panel)) {
                    StationTiles(
                        BLANK_FEATURES,
                        emptyMap(),
                        MapTarget(base, 12.0, 0),
                        selected,
                        d.start,
                        onStation = {},
                        onMove = { center = it.center },
                        onFailure = {
                            failed = true
                            online = false
                        },
                        onPin = { use(it) },
                    )
                    Icon(
                        Icons.Rounded.Add,
                        null,
                        Modifier.size(22.dp).align(Alignment.Center),
                        tint = White,
                    )
                }
                Secondary(t(R.string.d_centre), Icons.Rounded.CenterFocusStrong) { use(center) }
                LinkButton("© OpenStreetMap · OpenFreeMap") { d.open(OSM_SITE) }
            } else if (!failed) {
                Hint(t(R.string.d_map_privacy))
                Secondary(t(R.string.d_map_select), Icons.Rounded.Map) { online = true }
            } else Hint(t(R.string.d_map_fail), Coral)
            // Signed coordinates and decimal commas work even with a keyboard without a minus key.
            Input(y, { y = it }, t(R.string.d_lat), hint = "45.0703")
            Input(x, { x = it }, t(R.string.d_lon), hint = "7.6869")
            Primary(t(R.string.d_set_here), Icons.Rounded.Check, enabled = selected != null) {
                if (selected != null) {
                    if (point == Waypoint.AREA) d.term = ""
                    d.waypoint(point, selected)
                    d.pinEditor = null
                }
            }
        }
    }
}
