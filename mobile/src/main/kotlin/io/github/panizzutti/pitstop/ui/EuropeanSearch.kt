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
import kotlinx.coroutines.flow.drop

@Composable
internal fun EuropeanSearch(d: DetourState, gps: (Waypoint) -> Unit) {
    val t = d.t
    var chooseCountry by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val focus = LocalFocusManager.current
    val results = d.results
    val sorted =
        remember(results, d.cheapest) {
            if (!d.cheapest) results
            else results?.sortedBy { it.cheapest?.price ?: Double.POSITIVE_INFINITY }
        }
    val sections = if (d.isList) 2 else 3
    LaunchedEffect(results) {
        if (!results.isNullOrEmpty()) list.animateScrollToItem(if (d.isList) sections else 1)
    }
    LazyColumn(
        state = list,
        contentPadding = PaddingValues(top = 4.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        item(key = "search") {
            Tile(padding = 14, gap = 10) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    Row(
                        Modifier.weight(1f)
                            .clip(SmallRadius)
                            .clickable { if (!d.demo) chooseCountry = true }
                            .padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Disc(Icons.Rounded.Public, Blue, 39)
                        Column(Modifier.weight(1f)) {
                            Hint(t(R.string.d_country))
                            Txt(d.region.name(t.locale), 17, White, FontWeight.Bold)
                        }
                        if (!d.demo) Icon(Icons.Rounded.ExpandMore, null, tint = Muted)
                    }
                    Disc(Icons.Rounded.MyLocation, Mint, 46, t(R.string.d_location)) {
                        gps(Waypoint.AREA)
                    }
                }
                ProductChoice(d)
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(
                        Modifier.weight(1f)
                            .clip(SmallRadius)
                            .clickable { d.pinEditor = Waypoint.AREA }
                            .padding(vertical = 5.dp)
                    ) {
                        Hint(t(R.string.d_area))
                        Txt(t.pin(d.center), 13, Blue, FontWeight.Bold)
                    }
                    var radius by remember { mutableStateOf(false) }
                    Box {
                        Tag(d.radius.toString() + " km", Blue, Icons.Rounded.ExpandMore) {
                            radius = true
                        }
                        DropdownMenu(radius, { radius = false }) {
                            for (value in listOf(3, 10, 15, 25)) DropdownMenuItem(
                                text = { Text("$value km") },
                                onClick = {
                                    d.radius = value
                                    radius = false
                                    d.resetResults()
                                },
                            )
                        }
                    }
                }
                AdaptiveSegments(
                    listOf(t(R.string.d_prices), t(R.string.d_all)),
                    if (d.atlasMode) 1 else 0,
                ) {
                    d.atlasMode = it == 1
                    d.resetResults()
                }
                if (d.atlasMode) {
                    AtlasControl(d)
                } else if (d.supported) {
                    if (!d.demo) PriceCredit(d)
                    if (d.country == "DE" && !d.demo) GermanKey(d)
                } else Hint(t(R.string.d_no_feed), Coral)
                if (!d.demo && d.region.guide.isNotBlank())
                    LinkButton(t(R.string.d_official)) { d.open(d.region.guide) }
                if ((d.atlasMode && (d.atlasReady || d.demo)) || (!d.atlasMode && d.supported)) {
                    Primary(
                        t(if (d.atlasMode) R.string.d_search else R.string.d_get_prices),
                        Icons.Rounded.Search,
                        enabled = !d.busy,
                    ) {
                        focus.clearFocus()
                        d.query()
                    }
                }
                if (!d.mapFailed && !d.demo)
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f)) {
                            LinkButton(
                                t(if (d.isList) R.string.d_map else R.string.d_list),
                                if (d.isList) Icons.Rounded.Map
                                else Icons.AutoMirrored.Rounded.ViewList,
                            ) {
                                d.isList = !d.isList
                            }
                        }
                        Box(Modifier.weight(1f)) {
                            LinkButton(t(R.string.d_manual), Icons.Rounded.Edit) {
                                d.cancel()
                                d.find = false
                            }
                        }
                    }
                if (!d.isList) Hint(t(R.string.d_map_privacy))
            }
        }
        if (!d.isList)
            item(key = "map") {
                PumpMap(d, results.orEmpty())
            }
        item(key = "credits") {
            if (d.mapFailed) Hint(t(R.string.d_map_fail), Coral)
            if (d.demo) Hint(t(R.string.d_sample), Blue)
            else if (d.atlasMode && sorted != null)
                LinkButton("© OpenStreetMap · ODbL 1.0") { d.open(ATLAS_SITE) }
            else if (!d.atlasMode && d.supported) ProviderLinks(d)
        }
        if (sorted != null) {
            item(key = "count") {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    if (sorted.isEmpty())
                        Hint(
                            t(
                                if (d.atlasMode && d.term.isBlank()) R.string.d_wrong_area
                                else R.string.d_none
                            ),
                            Coral,
                        )
                    else {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Txt(
                                t(R.string.d_places, sorted.size),
                                18,
                                White,
                                FontWeight.Bold,
                                Modifier.weight(1f),
                            )
                            if (!d.atlasMode)
                                Tag(
                                    t(
                                        if (d.cheapest) R.string.d_by_price
                                        else R.string.d_by_distance
                                    ),
                                    Mint,
                                    Icons.AutoMirrored.Rounded.Sort,
                                ) {
                                    d.cheapest = !d.cheapest
                                }
                        }
                        Hint(t(R.string.d_straight))
                        if (!d.atlasMode) Hint(t(R.string.d_limited))
                    }
                }
            }
            items(sorted) { site -> StationRow(d, site) }
        }
        if (!d.demo)
            item {
                LinkButton(t(R.string.d_credits), Icons.Rounded.Info) { d.open(ATLAS_SITE) }
            }
    }
    if (chooseCountry) {
        FullDialog(t(R.string.d_country), { chooseCountry = false }) {
            val regions = remember(t) { regions.values.sortedBy { it.name(t.locale) } }
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 18.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
                contentPadding = PaddingValues(bottom = 32.dp),
            ) {
                items(regions, key = { it.code }) { region ->
                    val active = region.code == d.country
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(SmallRadius)
                            .background(if (active) Raised else Panel)
                            .clickable {
                                if (region.code != d.country) d.searchCountry(region.code)
                                chooseCountry = false
                            }
                            .padding(horizontal = 14.dp, vertical = 15.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Txt(
                            region.code,
                            13,
                            if (active) Mint else Blue,
                            FontWeight.Bold,
                            Modifier.width(30.dp),
                        )
                        Txt(region.name(t.locale), 16, White, FontWeight.Bold, Modifier.weight(1f))
                        if (region.code == "IT" || region.code in integratedFeeds)
                            Icon(Icons.Rounded.LocalGasStation, t(R.string.d_prices), tint = Mint)
                        Hint(region.currency)
                    }
                }
            }
        }
    }
}

@Composable
private fun AtlasControl(d: DetourState) {
    val t = d.t
    if (d.demo) return
    if (d.atlasReady) {
        Input(
            d.term,
            {
                d.term = it.take(100)
                d.resetResults()
            },
            t(R.string.d_place),
        )
        Hint(t(R.string.d_place_help))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Hint(t(R.string.d_downloaded), Mint, Modifier.weight(1f))
            Disc(Icons.Rounded.DeleteOutline, Muted, 40, t(R.string.d_remove)) {
                if (!d.busy) d.prepareAtlas(true)
            }
        }
    } else {
        Txt(t(R.string.d_atlas), 16, White, FontWeight.Bold)
        Hint(t(R.string.d_atlas_info))
        Secondary(t(R.string.d_download), Icons.Rounded.Download, tint = Mint, enabled = !d.busy) {
            d.prepareAtlas()
        }
    }
    LinkButton("© OpenStreetMap contributors · ODbL 1.0") { d.open(ATLAS_SITE) }
}

@Composable
private fun GermanKey(d: DetourState) {
    val t = d.t
    OutlinedSecureTextField(
        d.keyField,
        Modifier.fillMaxWidth(),
        enabled = !d.busy,
        label = { Text(t(R.string.d_key)) },
        shape = SmallRadius,
    )
    LaunchedEffect(d.keyField) {
        snapshotFlow { d.keyField.text.toString() }
            .drop(1)
            .collect { if (d.country == "DE" && d.results != null) d.resetResults() }
    }
    Hint(t(R.string.d_key_help))
    LinkButton(t(R.string.d_get_key)) { d.open("https://onboarding.tankerkoenig.de/") }
}

@Composable
private fun PriceCredit(d: DetourState) {
    val t = d.t
    Hint(d.activeSource + " · " + t(R.string.d_limited), Blue)
    if (d.feed?.sharesArea != true) Hint(t(R.string.d_national))
}

@Composable
internal fun ProviderLinks(d: DetourState, code: String = d.country) {
    val feed = integratedFeeds[code]
    val name = if (code == "IT") "MIMIT" else feed?.name ?: return
    Column {
        LinkButton(name) { d.open(if (code == "IT") ITALY_PRICES else feed!!.website) }
        if (code == "DE")
            LinkButton("CC BY 4.0") { d.open("https://creativecommons.org/licenses/by/4.0/") }
    }
}

@Composable
internal fun QuoteFooter(d: DetourState, q: PumpQuote, code: String) {
    val t = d.t
    val age = q.age()
    val parts =
        listOfNotNull(
            q.source,
            if (age == null) t(R.string.d_undated) else t.date(q.date),
            q.self?.let { t(if (it) R.string.d_self else R.string.d_served) },
            q.isOpen?.let { t(if (it) R.string.d_open else R.string.d_closed) },
        )
    Hint(parts.joinToString(" · "), if (q.isOpen == false) Coral else Muted)
    if (age != null && age > 7) Hint(t(R.string.d_stale), Coral)
    if (code == "DE" || code == "HR") ProviderLinks(d, code)
}

@Composable
private fun StationRow(d: DetourState, site: PumpSite) {
    val t = d.t
    val st = site.station
    val q = site.cheapest
    val dist = site.distance(d.requested ?: d.center)
    Tile(padding = 14, gap = 6, click = { d.focus = site }) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Txt(t.pumpTitle(site), 16, White, FontWeight.Bold)
                if (st.address.isNotBlank()) Hint(st.address, modifier = Modifier.fillMaxWidth())
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = Muted)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (q != null) Txt(t.priceLabel(q), 18, Mint, FontWeight.ExtraBold, Modifier.weight(1f))
            else Hint(t(R.string.d_no_info), Blue, Modifier.weight(1f))
            Tag(t.num(dist / d.units.km, 1) + " " + d.units.distance, Blue)
        }
        if (q != null) {
            Hint(q.product, White)
            QuoteFooter(d, q, site.country)
        } else AvailableProducts(d, site)
    }
}

@Composable
private fun AvailableProducts(d: DetourState, site: PumpSite) {
    val t = d.t
    Hint(
        if (site.fuels.isEmpty()) t(R.string.d_unknown)
        else t(R.string.d_fuel_hint, site.fuels.joinToString(" · ") { t.fuel(it) }),
        if (d.fuel in site.fuels) Mint else Muted,
    )
}

/** A published single-product price is just an editable suggestion in the vehicle currency. */
internal fun PumpSite.fillPreset(
    quote: PumpQuote?,
    currency: String,
    fallback: String,
): FillPreset {
    val single = quote?.takeIf { it.fuel != BOTH && it.id == station.id && it in quotes }
    val name = station.name.ifBlank { station.address.ifBlank { fallback } }.take(512)
    val st = station.copy(name = name, id = station.id.takeIf { it.length <= 64 }.orEmpty())
    return FillPreset(
        st,
        single?.let { if (country == "IT") it.product.take(80) else it.fuel },
        single?.takeIf { it.currency == currency && (it.age() ?: -1L) in 0L..7L }?.price,
    )
}

@Composable
internal fun OfferDialog(d: DetourState, site: PumpSite) {
    val t = d.t
    val st = site.station
    var quote by remember(site) { mutableStateOf(site.cheapest) }
    FullDialog(t(R.string.d_target), { d.focus = null }) {
        Screen(gap = 12) {
            Head(t.pumpTitle(site))
            if (st.address.isNotBlank()) Hint(st.address, White)
            Hint(site.country + " · " + t.pin(site.pin))
            if (site.quotes.isEmpty()) {
                AvailableProducts(d, site)
                Hint(t(R.string.d_no_info) + " · " + t(R.string.d_manual))
            } else {
                for (q in site.quotes) {
                    Tile(
                        padding = 13,
                        gap = 5,
                        tone = if (q == quote) Raised else Panel,
                        click = { quote = q },
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = q == quote, onClick = { quote = q })
                            Column(Modifier.weight(1f)) {
                                Txt(t.priceLabel(q), 22, Mint, FontWeight.ExtraBold)
                                Txt(q.product, 14)
                            }
                        }
                        QuoteFooter(d, q, site.country)
                    }
                }
            }
            if (d.aimReference) {
                Primary(t(R.string.d_pick_ref), Icons.Rounded.Check) { d.choose(site, quote, true) }
                Secondary(t(R.string.d_pick_alt), Icons.AutoMirrored.Rounded.AltRoute) {
                    d.choose(site, quote, false)
                }
            } else {
                Primary(t(R.string.d_pick_alt), Icons.AutoMirrored.Rounded.AltRoute) {
                    d.choose(site, quote, false)
                }
                Secondary(t(R.string.d_pick_ref), Icons.Rounded.Check) {
                    d.choose(site, quote, true)
                }
            }
            if (!d.demo) {
                val fill = site.fillPreset(quote, d.c.currency, t.pumpTitle(site))
                Secondary(t(R.string.ps_add_a_fill_up), Icons.Rounded.LocalGasStation) {
                    d.focus = null
                    d.u.startFill(fill)
                }
                if (quote != null && fill.amount == null) Hint(t(R.string.d_receipt_only))
                Secondary(t(R.string.ps_directions_google_maps), Icons.Rounded.Directions) {
                    d.open(
                        "https://www.google.com/maps/dir/?api=1&destination=" +
                            st.lat +
                            "%2C" +
                            st.lon +
                            "&travelmode=driving"
                    )
                }
                if (site.osm) LinkButton("© OpenStreetMap · ODbL 1.0") { d.open(ATLAS_SITE) }
                else ProviderLinks(d, site.country)
            }
        }
    }
}
