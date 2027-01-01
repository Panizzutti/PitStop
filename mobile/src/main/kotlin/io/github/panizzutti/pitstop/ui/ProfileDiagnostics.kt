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
import io.github.panizzutti.pitstop.R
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
            ProfilePhase.STANDARD -> t(R.string.ps_standard_obd_ii_does_not_measure_soot)
            ProfilePhase.WAITING -> t(R.string.ps_waiting_for_the_first_filter_request)
            ProfilePhase.PROTOCOL -> t(R.string.ps_the_adapter_did_not_confirm_11_bit)
            ProfilePhase.HEADERS -> t(R.string.ps_adapter_rejected_ath1)
            ProfilePhase.ADDRESS -> t(R.string.ps_adapter_rejected_atsh6a8)
            ProfilePhase.FILTER -> t(R.string.ps_adapter_cannot_select_the_688_response_check)
            ProfilePhase.POLLING ->
                when (soot) {
                    "OK" -> t(R.string.ps_soot_mass_received_from_the_ecu)
                    null -> t(R.string.ps_waiting_for_soot_mass)
                    "NRC 31" -> t(R.string.ps_22_d5_26_nrc_31_soot_is)
                    "NO DATA" -> t(R.string.ps_no_reply_to_the_soot_request_check)
                    else -> t(R.string.ps_no_valid_soot_value) + " · 22 D5 26 · " + soot
                }
        }
    val flow =
        when (r.flowControl) {
            true -> "ATFCSM1 → ATFCSM0"
            false -> t(R.string.md1_flow_auto)
            null -> null
        }
    val session =
        when (r.diagnostic) {
            DiagnosticSession.DIRECT -> t(R.string.ps_direct_reads)
            DiagnosticSession.OPENED -> t(R.string.ps_10_03_ecu_accepted)
            DiagnosticSession.REFUSED ->
                t(R.string.ps_10_03_not_confirmed_direct_reads_only) +
                    r.sessionError?.let { " · " + it }.orEmpty()
            DiagnosticSession.STOPPED_REQUIRED -> t(R.string.ps_10_03_skipped_reconnect_at_0_km)
        }
    var details by rememberSaveable { mutableStateOf(false) }
    Tile(padding = 14, gap = 7) {
        TitleAction(
            if (link.active) t(R.string.ps_ecu_response) else t(R.string.ps_last_ecu_check),
            if (details) t(R.string.ps_hide) else t(R.string.ps_details),
        ) {
            details = !details
        }
        Hint(note, if (soot == "OK") Mint else Coral)
        if (r.phase == ProfilePhase.POLLING) Hint(session)
        if (details) {
            if (r.phase == ProfilePhase.POLLING) {
                val filter = if (r.manualFilter) "ATCF688 + ATCM7FF" else "ATCRA688"
                Hint("6A8 → 688 · " + filter)
                if (flow != null) Hint(flow)
            }
            val sootPair =
                if (r.sootBig != null && r.sootLittle != null) {
                    "D526 · BE " + t.num(r.sootBig, 3) + " g · LE " + t.num(r.sootLittle, 3) + " g"
                } else null
            if (sootPair != null) {
                Caption(t(R.string.soot_variants), Blue)
                Txt(sootPair, 14, White, FontWeight.Bold)
                Hint(t(R.string.soot_order) + " · " + (if (r.reverseSoot) "LE" else "BE"))
                Hint(t(R.string.soot_source))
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
            Secondary(t(R.string.ps_copy_result), Icons.Rounded.ContentCopy) {
                val summary = buildString {
                    appendLine("PitStop · " + r.phase)
                    if (r.phase == ProfilePhase.POLLING) {
                        appendLine("CAN 6A8 → 688 · " + session)
                        appendLine(if (r.manualFilter) "ATCF688 + ATCM7FF" else "ATCRA688")
                        if (flow != null) appendLine(flow)
                    }
                    appendLine(note)
                    if (sootPair != null)
                        appendLine(sootPair + if (r.reverseSoot) " → LE" else " → BE")
                    for ((command, value) in standard + md1) appendLine(
                        command.replace(" ", "") + " " + value
                    )
                }
                u.app
                    .getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("PitStop DPF", summary))
                u.message(t(R.string.ps_copied_without_vehicle_identifiers))
            }
        }
    }
}
