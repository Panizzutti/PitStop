package io.github.panizzutti.pitstop.obd

enum class ProfilePhase {
    STANDARD,
    WAITING,
    PROTOCOL,
    HEADERS,
    ADDRESS,
    FILTER,
    POLLING,
}

enum class DiagnosticSession {
    DIRECT,
    STOPPED_REQUIRED,
    OPENED,
    REFUSED,
}

/** Session-only diagnostic summary. Never store raw frames, identifiers or adapter addresses. */
data class ProfileReport(
    val phase: ProfilePhase = ProfilePhase.STANDARD,
    val results: Map<String, String> = emptyMap(),
    val diagnostic: DiagnosticSession = DiagnosticSession.DIRECT,
    val manualFilter: Boolean = false,
    val flowControl: Boolean? = null,
    val standardResults: Map<Int, String> = emptyMap(),
    val sessionError: String? = null,
    val sootBig: Double? = null,
    val sootLittle: Double? = null,
    val reverseSoot: Boolean = false,
) {
    private fun status(ok: Boolean, raw: String, nrc: String? = null) =
        when {
            ok -> "OK"
            nrc != null -> "NRC $nrc"
            raw.contains("NO DATA", ignoreCase = true) -> "NO DATA"
            raw.contains("CAN ERROR", ignoreCase = true) -> "CAN ERROR"
            raw.trim().trimEnd('>').trim() == "?" -> "?"
            else -> "—"
        }

    internal fun withSession(raw: String) =
        if (Grandland.opened(raw)) copy(diagnostic = DiagnosticSession.OPENED, sessionError = null)
        else
            copy(
                diagnostic = DiagnosticSession.REFUSED,
                sessionError = status(false, raw, Grandland.sessionError(raw)),
            )

    internal fun withStandard(pid: Int, raw: String): ProfileReport {
        require(pid in Particulates.pids)
        val valid = Particulates.standard(mapOf(pid to raw)).present()
        return copy(standardResults = standardResults + (pid to status(valid, raw)))
    }

    internal fun withReply(
        did: String,
        ok: Boolean,
        raw: String,
        reverse: Boolean = false,
    ): ProfileReport {
        val reason = status(ok, raw, if (ok) null else Grandland.readError(raw))
        val next = copy(phase = ProfilePhase.POLLING, results = results + (did to reason))
        if (did != "D526") return next
        return next.copy(
            sootBig = if (ok) Grandland.decode(did, raw) else null,
            sootLittle = if (ok) Grandland.decode(did, raw, true) else null,
            reverseSoot = reverse,
        )
    }
}
