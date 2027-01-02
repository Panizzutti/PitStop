package io.github.panizzutti.pitstop.obd

import io.github.panizzutti.pitstop.data.Lifetime
import io.github.panizzutti.pitstop.data.Reading
import kotlinx.coroutines.delay

/**
 * The ELM is serial. Give an overdue fast sensor priority but reserve a slot for the slow queue
 * even when the adapter cannot keep up. Never issue concurrent queries.
 */
internal class LivePoller(
    private val session: ElmSession,
    private val elapsed: () -> Long = { System.nanoTime() / 1_000_000L },
    private val wall: () -> Long = System::currentTimeMillis,
) {
    private class Slot(
        val period: Long,
        val fast: Boolean,
        val ttl: Long = period,
        val query: () -> Boolean,
    ) {
        var due = Long.MIN_VALUE
        var misses = 0
        var expires = Long.MIN_VALUE

        fun refresh(now: Long): Boolean {
            val ok = query()
            misses = if (ok) 0 else (misses + 1).coerceAtMost(5)
            val interval =
                if (misses < 3) period else (period * (1 shl (misses - 1))).coerceIn(2_000, 30_000)
            due = now + interval
            expires = due + (ttl - period)
            return ok
        }
    }

    private class Cache<K, V>(val elapsed: () -> Long) {
        private val entries = mutableMapOf<K, Pair<Long, V>>()

        fun put(key: K, value: V?, ttl: Long): Boolean {
            if (value == null) entries.remove(key) else entries[key] = (elapsed() + ttl) to value
            return value != null
        }

        fun snapshot(): Map<K, V> {
            val now = elapsed()
            entries.values.removeAll { it.first < now }
            return entries.mapValues { it.value.second }
        }
    }

    private val obd = Cache<Int, Double>(elapsed)
    private val filters = Cache<Int, String>(elapsed)
    private val grandland = Cache<String, Double>(elapsed)
    private val totals = Cache<Int, Lifetime>(elapsed)
    private var rpmAt = -1L
    private var speedAt = -1L
    private var loadAt = -1L

    fun gear(advisor: GearAdvisor, observation: Reading, grade: Double? = null) =
        advisor.update(observation, elapsed(), rpmAt, speedAt, loadAt, grade)

    private var burst = 0
    private var rate: Slot? = null
    private var dpf: Slot? = null
    private var yieldAfterFlow = false
    private var justReadFlow = false
    private var lastOtherWasDpf = false
    private var triedA6 = false
    private var good = elapsed()
    private var lastAttempt = good
    private var bad = 0
    private val slots = buildList {
        fun pid(pid: Int, period: Long, ttl: Long, fast: Boolean = false) {
            if (pid !in session.enabled) return
            val slot =
                // Keep the last tank sample through a slow serial cycle. Its larger
                // display TTL must not push level behind faster expiring sensors.
                Slot(period, fast, if (pid == 0x2F) period else ttl) {
                    if (pid == 0xA6) triedA6 = true
                    val value = session.pid(pid)
                    when (pid) {
                        0x0C -> rpmAt = elapsed()
                        0x0D -> speedAt = elapsed()
                        0x04 -> loadAt = elapsed()
                    }
                    obd.put(pid, value, ttl)
                }
            if (pid == 0x5E) rate = slot
            add(slot)
        }

        fun filter(pid: Int, period: Long) {
            if (pid !in session.filterPids) return
            add(
                Slot(period, false, period * 3) {
                    val result = session.filter(pid)
                    val valid = session.profile.standardResults[pid] == "OK"
                    filters.put(pid, result.takeIf { valid }, period * 3)
                }
            )
        }

        pid(0x0C, 220, 2_500, true)
        pid(0x0D, 250, 2_500, true)
        pid(0x5E, 900, 3_500)
        if (session.extended) add(Slot(3_000, false, query = ::refreshDpf).also { dpf = it })
        if (session.obfcm)
            add(
                Slot(15_000, false, 32_000) {
                    totals.put(0, session.lifetime(), 32_000)
                }
            )
        pid(0x05, 4_000, 15_000)
        pid(0x42, 4_000, 15_000)
        pid(0x2F, 12_000, 40_000)
        pid(0x04, 1_600, 7_000)
        pid(0x5C, 8_000, 30_000)
        filter(0x8B, 6_000)
        filter(0x7A, 4_000)
        filter(0x7C, 6_000)
        filter(0x78, 6_000)
        pid(0xA6, 6_000, 15_000)
        pid(0x01, 14_000, 45_000)
        pid(0x11, 2_000, 8_000)
        pid(0x0F, 7_000, 25_000)
    }

    private class Sensor(val id: String, val period: Long, var due: Long = Long.MIN_VALUE)

    private val extras =
        listOf(
            Sensor("D52E", 6_000),
            Sensor("D555", 6_000),
            Sensor("D519", 9_000),
            Sensor(Grandland.ODOMETER, 9_000),
            Sensor("D521", 9_000),
            Sensor("D528", 9_000),
            Sensor("D54A", 12_000),
            Sensor("D54B", 12_000),
            Sensor("D52F", 18_000),
            Sensor("D525", 18_000),
            Sensor("D543", 18_000),
        )

    private fun refreshDpf(): Boolean {
        // Share one CAN header change between soot, pressure and up to two slower values.
        // This bounds the pause in speed/RPM updates and avoids redundant filter resets.
        val now = elapsed()
        val odometer = Grandland.ODOMETER
        val fallback = 0xA6 !in session.enabled || (triedA6 && obd.snapshot()[0xA6] == null)
        if (!fallback) grandland.put(odometer, null, 0)
        val due =
            extras
                .filter { it.due <= now && (it.id != odometer || fallback) }
                .sortedBy { it.due }
                .take(2)
        val ids = listOf("D526", "D520") + due.map { it.id }
        val result = session.md1(ids, now)
        grandland.put("D526", result["D526"], 9_000)
        grandland.put("D520", result["D520"], 9_000)
        for (sensor in due) {
            // The serial adapter shares two slots per round across all these readings.
            grandland.put(sensor.id, result[sensor.id], maxOf(27_000L, sensor.period * 3))
            sensor.due = now + sensor.period
        }
        return result.isNotEmpty()
    }

    /** Returns the next eligible delay and permits deterministic adapter tests without sleeping. */
    fun waitMs(): Long {
        val now = elapsed()
        val due = slots.minOfOrNull { it.due } ?: throw NoVehicle()
        // A vehicle with only slow PIDs still gets a periodic liveness check.
        return if (due <= now) 0L else (minOf(due, lastAttempt + 2_000L) - now).coerceIn(0L, 2_000L)
    }

    fun step(): Reading {
        val now = elapsed()
        val quick = slots.filter { it.fast && it.due <= now }.minByOrNull { it.due }
        // Reserve up to half the auxiliary slots for flow, so slow adapters do not spend
        // a full discovery pass between the first two fuel readings.
        val flow = rate?.takeIf { it.due <= now }
        // Avoid losing the DPF behind a full slow queue. Always leave a turn for a regular
        // PID between DPF batches when both are overdue, even on a very slow serial link.
        val md1 = dpf?.takeIf { it.due <= now }
        val regular =
            slots
                .filter { !it.fast && it !== rate && it !== dpf && it.due <= now }
                .minByOrNull { it.expires }
        val other = if (md1 != null && (!lastOtherWasDpf || regular == null)) md1 else regular
        val auxiliary = if (flow != null && (!yieldAfterFlow || other == null)) flow else other
        // Pick the earliest expiry among eligible sensors. Once after a flow query we can
        // fit one extra PID if it might expire during the next DPF cycle and fast reads.
        val catchUp = justReadFlow && regular != null && regular.expires < now + 4_000
        val slot =
            if (catchUp) regular
            else if (quick != null && (burst < 2 || auxiliary == null)) quick
            else auxiliary ?: slots.minByOrNull { it.due } ?: throw NoVehicle()
        burst = if (slot.fast) burst + 1 else 0
        // The extra read belongs to the preceding flow turn. It may happen once and must
        // not clear the obligation to yield. Otherwise, when four queries take >=900 ms,
        // flow -> extra -> RPM -> speed can repeat indefinitely without a DPF read.
        justReadFlow = slot === rate
        if (!slot.fast) {
            if (!catchUp) yieldAfterFlow = justReadFlow
            if (slot !== rate) lastOtherWasDpf = slot === dpf
        }
        lastAttempt = now
        val answered = slot.refresh(now)
        // Header changes can take longer than all four MD1 replies combined. Leave
        // time for regular OBD, RPM and flow after each batch, even on serial clones.
        if (slot === dpf) slot.due = maxOf(slot.due, elapsed() + 1_250)
        if (answered) {
            good = elapsed()
            bad = 0
        } else if (++bad >= 3 && elapsed() - good > 12_000L) {
            throw NoVehicle()
        }
        // Separate ages prevent a voltage reply from making a stale speed appear current.
        return session.snapshot(
            wall(),
            obd.snapshot(),
            filters.snapshot(),
            totals.snapshot()[0],
            grandland.snapshot(),
        )
    }

    suspend fun next(): Reading {
        delay(waitMs())
        return step()
    }
}
