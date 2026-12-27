package io.github.panizzutti.pitstop.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.*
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
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.stops.*
import java.time.*
import kotlin.coroutines.resume
import kotlin.math.*
import kotlinx.coroutines.*

@SuppressLint("MissingPermission")
internal suspend fun position(ctx: Context, maxAgeMs: Long = 90_000): Location? =
    withTimeoutOrNull(20_000) {
        val lm = ctx.getSystemService(LocationManager::class.java)
        val available =
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).filter {
                it in lm.allProviders && lm.isProviderEnabled(it)
            }
        val last =
            available
                .mapNotNull { lm.getLastKnownLocation(it) }
                .filter {
                    System.currentTimeMillis() - it.time in 0..maxAgeMs && it.accuracy in 0.1f..70f
                }
                .minByOrNull { it.accuracy }
        if (last != null || available.isEmpty()) return@withTimeoutOrNull last
        suspendCancellableCoroutine { continuation ->
            val signal = CancellationSignal()
            continuation.invokeOnCancellation { signal.cancel() }
            LocationManagerCompat.getCurrentLocation(
                lm,
                available.first(),
                signal,
                ContextCompat.getMainExecutor(ctx),
            ) {
                if (continuation.isActive) continuation.resume(it)
            }
        }
    }

@Composable fun StationList() = StationSearch(null, LocalDate.now().toString(), null)

@Composable
fun StationSearch(price: Double?, date: String, onPick: ((Station, Price?) -> Unit)?) {
    val u = LocalUi.current
    val t = LocalLang.current
    val directory = u.app.watch.directory
    var index by remember { mutableStateOf<Stations?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var issue by remember { mutableStateOf("") }
    var here by remember { mutableStateOf<Location?>(null) }
    var live by remember { mutableStateOf(mapOf<String, Station>()) }
    var expanded by rememberSaveable { mutableStateOf("") }
    var refresh by remember { mutableStateOf<Station?>(null) }
    val scope = rememberCoroutineScope()
    fun locate() {
        scope.launch {
            busy = true
            issue = ""
            val found = runCatching { position(u.app) }.getOrNull()
            if (found == null)
                issue =
                    t(
                        "No location fix. Check GPS or search by town.",
                        "Posizione non disponibile. Controlla il GPS o cerca il comune.",
                    )
            else {
                here = found
                query = ""
                expanded = ""
            }
            busy = false
        }
    }
    val location =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (it.values.any { ok -> ok }) locate()
            else issue = t("Location denied. Search by town.", "Posizione negata. Cerca il comune.")
        }
    fun reload(force: Boolean) {
        scope.launch {
            busy = true
            issue = ""
            runCatching { directory.index(force) }
                .onSuccess { index = it }
                .onFailure {
                    issue =
                        t(
                            "Could not load the MIMIT directory. Try again online.",
                            "Impossibile scaricare l’elenco MIMIT. Riprova con la rete attiva.",
                        )
                }
            busy = false
        }
    }
    LaunchedEffect(Unit) { reload(false) }
    val results =
        remember(index, query, here, live) {
            val q = query.trim()
            val p = here
            val list =
                when {
                    q.length >= 2 ->
                        index
                            ?.all
                            .orEmpty()
                            .asSequence()
                            .filter {
                                it.name.contains(q, true) ||
                                    it.address.contains(q, true) ||
                                    it.id == q
                            }
                            .take(50)
                            .toList()
                    p != null -> index?.nearby(p.latitude, p.longitude, 12000.0).orEmpty()
                    else -> emptyList()
                }
            list.map { live[it.id] ?: it }
        }
    LazyColumn(
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (price != null)
                    Tag(
                        t("Photo / form", "Foto / modulo") + " · " + t.num(price, 3, true) + " €",
                        Mint,
                        Icons.Rounded.LocalGasStation,
                    )
                Input(
                    query,
                    {
                        query = it
                        expanded = ""
                    },
                    t("Town, address or station ID", "Comune, indirizzo o ID impianto"),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Secondary(
                        t("Near me", "Vicino a me"),
                        Icons.Rounded.MyLocation,
                        Modifier.weight(1.1f),
                        Mint,
                        !busy,
                    ) {
                        if (
                            u.app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
                                PackageManager.PERMISSION_GRANTED
                        )
                            locate()
                        else
                            location.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                )
                            )
                    }
                    Secondary(
                        t("Refresh", "Aggiorna"),
                        Icons.Rounded.Refresh,
                        Modifier.weight(.9f),
                        White,
                        !busy,
                    ) {
                        reload(true)
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (issue.isNotBlank()) Hint(issue, Coral)
                if (index != null) Caption("MIMIT  ·  " + t.date(index!!.day), Mint)
                Hint(
                    t(
                        "Italian stations · daily snapshot, usually from yesterday morning. An exact price is a clue, not proof.",
                        "Impianti italiani · dati giornalieri, di norma della mattina precedente. Verifica le corrispondenze di prezzo.",
                    )
                )
                if (results.isEmpty() && !busy)
                    Hint(
                        t(
                            "Use location or enter at least two characters to find a station.",
                            "Usa la posizione o digita almeno due caratteri per cercare un impianto.",
                        )
                    )
            }
        }
        items(results, key = { it.id }) { station ->
            val same =
                if (price != null)
                    matches(listOf(station), Receipt(price = price), LocalDate.parse(date), false)
                else emptyList()
            val active = station.id == expanded
            Tile(padding = 14, click = { expanded = if (active) "" else station.id }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Txt(station.name, 16, White, FontWeight.ExtraBold)
                        Hint(station.address)
                    }
                    Icon(
                        if (active) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        null,
                        tint = Muted,
                    )
                }
                val d = here?.let { station.distance(it.latitude, it.longitude) }
                Hint(
                    listOfNotNull(
                            "ID " + station.id,
                            d?.let { t.num(it / 1000, 2) + " km" },
                            if (station.live) "Live" else t.date(station.asOf),
                        )
                        .joinToString(" · ")
                )
                if (same.isNotEmpty())
                    Hint(
                        same.joinToString(" / ") { it.price.label } + " · " + t.num(price, 3, true),
                        if (same.size == 1) Mint else Coral,
                    )
                if (active) {
                    if (!station.validOn(LocalDate.parse(date)))
                        Hint(
                            t("Prices are from another day.", "Prezzi di un’altra giornata."),
                            Coral,
                        )
                    station.prices
                        .sortedWith(
                            compareBy<Price>(
                                { if (it.kind in listOf("HVO", "Diesel")) 0 else 1 },
                                { it.mills },
                            )
                        )
                        .forEach { offer ->
                            val match = price != null && abs(offer.amount - price) < .000501
                            HorizontalDivider(color = Line)
                            Row(
                                Modifier.fillMaxWidth()
                                    .clip(SmallRadius)
                                    .clickable(enabled = onPick != null) {
                                        onPick?.invoke(station, offer)
                                    }
                                    .padding(vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Txt(
                                        offer.label,
                                        15,
                                        if (match) Mint else White,
                                        FontWeight.Bold,
                                    )
                                    Hint(if (offer.self) "Self" else t("Attended", "Servito"))
                                }
                                Txt(
                                    t.num(offer.amount, 3, true) + " €/" + offer.unit,
                                    15,
                                    if (match) Mint else White,
                                    FontWeight.Bold,
                                )
                            }
                        }
                    if (station.prices.isEmpty())
                        Hint(t("No listed prices.", "Prezzi non disponibili."))
                    Secondary(
                        t("Check live prices", "Verifica prezzi in tempo reale"),
                        Icons.Rounded.CloudSync,
                        Modifier.fillMaxWidth(),
                        Mint,
                        !busy,
                    ) {
                        refresh = station
                    }
                    if (onPick != null)
                        Secondary(
                            t("Use station name only", "Usa solo il nome"),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            onPick.invoke(station, null)
                        }
                }
            }
        }
    }
    refresh?.let { st ->
        Confirm(
            t("Query Osservaprezzi?", "Consulta Osservaprezzi?"),
            t(
                "Send this station’s public ID to the ministry for its latest reported prices. No photo is shared.",
                "Invia l’ID pubblico di questo impianto al ministero per i prezzi comunicati più di recente. Nessuna foto viene condivisa.",
            ),
            t("Check", "Verifica"),
            { refresh = null },
        ) {
            scope.launch {
                busy = true
                runCatching { directory.live(st) }
                    .onSuccess {
                        live = live + (it.id to it)
                        issue = ""
                    }
                    .onFailure {
                        issue =
                            t("Live prices unavailable.", "Prezzi in tempo reale non disponibili.")
                    }
                busy = false
            }
        }
    }
}
