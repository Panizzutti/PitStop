package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.stops.*

internal fun Lang.stationLabel(id: String): String =
    when {
        id.startsWith("local-") -> this(R.string.ps_my_station)
        id.startsWith("osm-") -> "OpenStreetMap · " + id.removePrefix("osm-")
        id.all { it.isDigit() } -> "MIMIT · " + id
        else -> this(R.string.ps_saved_station) + " · " + id
    }

/** Station IDs identify an installation, even when two locations use the same brand. */
@Composable
internal fun LinkedStation(id: String, onSelect: (Station) -> Unit) {
    val t = LocalLang.current
    val u = LocalUi.current
    var picker by remember { mutableStateOf(false) }
    var places by remember { mutableStateOf(false) }
    val local = u.inbox.places
    if (u.demo) return
    if (id.isNotBlank()) {
        val listed = id.all { it.isDigit() }
        val s by
            produceState<Station?>(null, id, local) {
                value =
                    if (listed) u.app.watch.directory.snapshot()?.all?.firstOrNull { it.id == id }
                    else local.firstOrNull { it.id == id }
            }
        Tile(
            tone = Raised,
            padding = 13,
            gap = 5,
            click = if (listed) ({ picker = true }) else null,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.Link, null, modifier = Modifier.size(20.dp), tint = Mint)
                Txt(
                    t.stationLabel(id),
                    14,
                    Mint,
                    FontWeight.Bold,
                    Modifier.weight(1f),
                )
                if (listed) Icon(Icons.Rounded.Map, t(R.string.ps_view_station), tint = Blue)
            }
            s?.address?.takeIf { it.isNotBlank() }?.let { Hint(it) }
        }
    }
    if (local.isNotEmpty()) {
        TextButton({ places = !places }) {
            Txt(t(R.string.ps_my_stations), 14, Blue, FontWeight.Bold)
        }
        if (places)
            local.forEach { place ->
                Secondary(
                    place.name,
                    Icons.Rounded.LocationOn,
                    Modifier.fillMaxWidth(),
                    if (id == place.id) Mint else White,
                ) {
                    onSelect(place)
                    places = false
                }
            }
    }
    if (picker)
        FullDialog(t(R.string.ps_linked_station), { picker = false }) {
            StationMap(
                initial = id,
                onPick = { station, _ ->
                    onSelect(station)
                    picker = false
                },
            )
        }
}

/** A single tariff can apply to self-service, attended service or both. */
internal fun Station.serviceFor(prices: List<Price>, t: Lang): String =
    this.prices
        .filter { p ->
            prices.any { it.mills == p.mills && it.label.equals(p.label, true) }
        }
        .map { if (it.self) t(R.string.service_self) else t(R.string.ps_attended) }
        .distinct()
        .joinToString(" / ")

@Composable
internal fun StationChoice(
    station: Station,
    chosen: Boolean,
    batch: StopBatch,
    onSelect: () -> Unit,
) {
    val t = LocalLang.current
    val offers = batch.purchases.map { batch.offer(station, it) }
    val count = offers.count { it.isNotEmpty() }
    Tile(
        tone = if (chosen) Mint.copy(alpha = .09f) else Panel,
        padding = 14,
        gap = 6,
        click = onSelect,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Txt(station.name, 16, White, FontWeight.Bold)
                Caption(station.reference(t), Blue)
            }
            Icon(
                if (chosen) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                if (chosen) t(R.string.ps_selected_1) else t(R.string.ps_choose_station),
                tint = if (chosen) Mint else Muted,
                modifier = Modifier.size(23.dp),
            )
        }
        if (station.address.isNotBlank()) Hint(station.address)
        if (!station.personal && offers.isNotEmpty()) {
            Hint(
                t(R.string.ps_matching_prices) +
                    " · " +
                    count +
                    "/" +
                    offers.size +
                    (offers
                        .flatten()
                        .map { it.reported ?: station.asOf }
                        .minOrNull()
                        ?.takeIf { it.isNotBlank() }
                        ?.let { " · " + t.date(it) } ?: ""),
                if (count == offers.size) Mint else Coral,
            )
            for (prices in offers.filter { it.isNotEmpty() }.take(3)) {
                Hint(
                    prices.joinToString(" / ") { t.fuel(it.label) } +
                        " · " +
                        t.num(prices.first().amount, 3, true) +
                        " €/" +
                        prices.first().unit +
                        " · " +
                        station.serviceFor(prices, t)
                )
            }
        }
    }
}
