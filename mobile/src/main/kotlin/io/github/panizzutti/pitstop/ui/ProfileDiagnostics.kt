package io.github.panizzutti.pitstop.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight
import io.github.panizzutti.pitstop.obd.*

@Composable
internal fun ProfileDiagnostics(link: Link) {
    val r = link.profile
    val u = LocalUi.current
    val t = LocalLang.current
    if (
        r.phase == ProfilePhase.STANDARD &&
            link.phase != LinkPhase.READING &&
            r.standardResults.isEmpty()
    )
        return
    val standard =
        r.standardResults.toSortedMap().map { (pid, result) ->
            val cmd = Elm.command(pid)
            ("01 " + cmd.drop(2)) to result
        }
    val soot = r.results["D526"]
    val note =
        when (r.phase) {
            ProfilePhase.STANDARD ->
                t(
                    "Standard OBD-II does not measure soot mass. Check the engine profile below.",
                    "L’OBD-II standard non fornisce la massa di fuliggine. Verifica il profilo motore qui sotto.",
                )
            ProfilePhase.WAITING ->
                t("Waiting for the first filter request.", "In attesa della prima richiesta DPF.")
            ProfilePhase.PROTOCOL ->
                t(
                    "The adapter did not confirm 11-bit CAN at 500 kbit/s. MD1 requests disabled.",
                    "L’adattatore non ha confermato il CAN a 11 bit e 500 kbit/s. Letture MD1 disattivate.",
                )
            ProfilePhase.HEADERS -> t("Adapter rejected ATH1.", "L’adattatore ha rifiutato ATH1.")
            ProfilePhase.ADDRESS ->
                t("Adapter rejected ATSH6A8.", "L’adattatore ha rifiutato ATSH6A8.")
            ProfilePhase.FILTER ->
                t(
                    "Adapter cannot select the 688 response. Check its CAN filter support.",
                    "L’adattatore non seleziona la risposta 688. Verifica il supporto dei filtri CAN.",
                )
            ProfilePhase.POLLING ->
                when (soot) {
                    "OK" ->
                        t(
                            "Soot mass received from the ECU.",
                            "Massa di fuliggine ricevuta dalla centralina.",
                        )
                    null -> t("Waiting for soot mass.", "In attesa della massa di fuliggine.")
                    "NRC 31" ->
                        t(
                            "22 D5 26 · NRC 31. Soot is unavailable in this session. Check the ECU and profile.",
                            "22 D5 26 · NRC 31. Fuliggine non disponibile in questa sessione. Verifica centralina e profilo.",
                        )
                    "NO DATA" ->
                        t(
                            "No reply to the soot request. Check the ECU and session below.",
                            "Nessuna risposta alla richiesta di fuliggine. Verifica centralina e sessione qui sotto.",
                        )
                    else ->
                        t("No valid soot value", "Nessun dato valido sulla fuliggine") +
                            " · 22 D5 26 · " +
                            soot
                }
        }
    val session =
        when (r.diagnostic) {
            DiagnosticSession.DIRECT -> t("Direct reads", "Lettura diretta")
            DiagnosticSession.OPENED -> t("10 03 · ECU accepted", "10 03 · sessione accettata")
            DiagnosticSession.REFUSED ->
                t(
                    "10 03 · not confirmed, direct reads only",
                    "10 03 · sessione non confermata, lettura diretta",
                ) + r.sessionError?.let { " · " + it }.orEmpty()
            DiagnosticSession.STOPPED_REQUIRED ->
                t(
                    "10 03 skipped. Reconnect at 0 km/h with speed available.",
                    "10 03 non inviata. Ricollega da fermo con velocità disponibile.",
                )
        }
    var details by rememberSaveable { mutableStateOf(false) }
    Tile(padding = 14, gap = 7) {
        TitleAction(
            if (link.active) t("ECU response", "Risposta ECU")
            else t("Last ECU check", "Ultimo esito ECU"),
            if (details) t("Hide", "Nascondi") else t("Details", "Dettagli"),
        ) {
            details = !details
        }
        Hint(note, if (soot == "OK") Mint else Coral)
        if (r.phase == ProfilePhase.POLLING) Hint(session)
        if (details) {
            if (r.phase == ProfilePhase.POLLING) {
                val filter = if (r.manualFilter) "ATCF688 + ATCM7FF" else "ATCRA688"
                Hint("6A8 → 688 · " + filter)
            }
            val md1 =
                r.results.toSortedMap().map { (id, result) ->
                    ("22 " + id.take(2) + " " + id.drop(2)) to result
                }
            (standard + md1).forEach { (command, value) ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Txt(command, 14, Muted)
                    Txt(value, 14, if (value == "OK") Mint else Coral, FontWeight.Bold)
                }
            }
            Secondary(t("Copy result", "Copia esito"), Icons.Rounded.ContentCopy) {
                val summary = buildString {
                    appendLine("PitStop · " + r.phase)
                    if (r.phase == ProfilePhase.POLLING) {
                        appendLine("CAN 6A8 → 688 · " + session)
                        appendLine(if (r.manualFilter) "ATCF688 + ATCM7FF" else "ATCRA688")
                    }
                    appendLine(note)
                    for ((command, value) in standard + md1) appendLine(
                        command.replace(" ", "") + " " + value
                    )
                }
                u.app
                    .getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("PitStop DPF", summary))
                u.message(
                    t(
                        "Copied without vehicle identifiers.",
                        "Copiato senza identificativi del veicolo.",
                    )
                )
            }
        }
    }
}
