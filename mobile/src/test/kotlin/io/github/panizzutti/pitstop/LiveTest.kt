package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.stops.*
import io.github.panizzutti.pitstop.ui.dashboardTank
import org.junit.Assert.*
import org.junit.Test

class LiveTest {
    @Test
    fun rangeAndFuelBarUseTheSameTankAndLiveLevel() {
        val car = Vehicle(name = "Test")
        val progress =
            Book(vehicles = listOf(car))
                .summary(car.id)
                .progress(car)
                .copy(
                    remainingL = 30.0,
                    tankCapacityL = 50.0,
                    forecastL100 = 5.0,
                )
        val live = progress.dashboardTank(70.0, 40.0)
        assertEquals(20.0, live.left!!, .0001)
        assertEquals(400.0, live.rangeKm!!, .0001)
        assertEquals(0.0, progress.dashboardTank(70.0, 0.0).rangeKm!!, .0001)
        assertEquals(600.0, progress.dashboardTank(70.0, 108.0).rangeKm!!, .0001)
        assertNull(progress.copy(forecastL100 = null).dashboardTank(null, 40.0).rangeKm)
        val percentageOnly = progress.copy(tankCapacityL = null).dashboardTank(null, 40.0)
        assertEquals(40.0, percentageOnly.measured!!, .0001)
        assertNull(percentageOnly.left)
        assertNull(percentageOnly.rangeKm)
    }

    private class Fake(
        val latency: Long = 38,
        val atLatency: Long = latency,
        val full: Boolean = false,
        val varyingDelay: Boolean = false,
    ) : ElmChannel {
        private val delays = java.util.Random(2018L)
        var clock = 0L
        var miss = emptySet<String>()
        val trace = mutableListOf<Pair<Long, String>>()

        override fun connect() {}

        override fun close() {}

        override fun query(command: String, timeoutMs: Long): String {
            trace += clock to command
            val wait = if (command.startsWith("AT")) atLatency else latency
            clock +=
                if (varyingDelay) wait * 3 / 4 + delays.nextInt((wait / 2 + 1).toInt()) else wait
            if (command in miss) return "NO DATA"
            return when (command) {
                "ATDPN" -> "A6"
                "0100" -> "41 00 98 1A 80 01"
                "0120" -> "41 20 00 02 00 01"
                "0140" -> if (full) "41 40 40 00 00 15" else "41 40 40 00 00 14"
                "0160" -> "41 60 00 00 00 51"
                "0180" -> "41 80 00 20 00 01"
                "01A0" -> "41 A0 00 00 00 00"
                "017A" -> "41 7A 01 01 C2 00 00 00 00"
                "017C" -> "41 7C 03 19 00 17 70 00 00 00 00"
                "018B" -> "41 8B 73 00 99 00 F0 01 90"
                "010C" -> "41 0C 1B AC"
                "010D" -> "41 0D 3C"
                "015E" -> "41 5E 00 48"
                "0101" -> "41 01 00 00 00 00"
                "0104" -> "41 04 40"
                "0105" -> "41 05 80"
                "010F" -> "41 0F 40"
                "0111" -> "41 11 80"
                "015C" -> "41 5C 99"
                "0142" -> "41 42 36 42"
                "012F" -> "41 2F 80"
                "03" -> "43 00"
                "0900" -> if (full) "49 00 00 00 02 00" else "49 00 00 00 00 00"
                "0917" -> "013\r0: 49 17 01 00 00 00\r1: 00 00 0D 07 B4 00 00\r2: 00 00 00 07 D1 F4"
                "22D519" -> "688 05 62 D5 19 0D 08"
                "22D49C" -> "688 07 62 D4 9C 00 01 4D 92"
                "22D521" -> "688 04 62 D5 21 01"
                "22D528" -> "688 04 62 D5 28 01"
                "22D52E" -> "688 05 62 D5 2E 21 34"
                "22D555" -> "688 05 62 D5 55 20 44"
                "22D543" -> "688 05 62 D5 43 18 F0"
                "22D54A" -> "688 05 62 D5 4A 0D 00"
                "22D54B" -> "688 05 62 D5 4B 09 00"
                "22D52F" -> "688 05 62 D5 2F 00 40"
                "22D525" -> "688 05 62 D5 25 19 00"
                "22D526" -> "688 05 62 D5 26 06 40"
                "22D520" -> "688 05 62 D5 20 00 20"
                else -> if (command.startsWith("AT")) "OK" else "NO DATA"
            }
        }

        fun session(md: Boolean = false): ElmSession =
            ElmSession(this, md).also {
                it.initialize()
                trace.clear()
                clock = 0
            }

        fun live(md: Boolean = false) = LivePoller(session(md), { clock }, { 100000L + clock })

        fun run(ms: Long, poll: LivePoller, onReading: (Reading) -> Unit = {}) {
            val end = clock + ms
            while (clock < end) {
                clock += poll.waitMs()
                onReading(poll.step())
            }
        }
    }

    @Test
    fun serialPollerPairsReadingsWithoutExtraQueries() {
        val fake = Fake()
        val live = fake.live()
        val advisor = GearAdvisor()
        var recognised = false
        fake.run(12000, live) { point ->
            val queries = fake.trace.size
            val hint = live.gear(advisor, point)
            assertEquals(queries, fake.trace.size)
            if (hint.current == 4) recognised = true // 60 km/h and 1771 rpm
        }
        assertTrue(recognised)
    }

    @Test
    fun fastPidsKeepMovingAcrossSlowReadsAndTheRecorderHasItsOwnCadence() {
        val fake = Fake()
        val live = fake.live(true)
        val history = DriveRecorder("car", "BT", false)
        val integrator = TripIntegrator()
        val stored = mutableListOf<Drive>()
        var first: Reading? = null
        var last: Reading? = null
        fake.run(32000, live) { point ->
            if (first == null) first = point
            val integrated = integrator.record(point)
            last = integrated
            history.push(integrated, emptyList())?.let(stored::add)
        }
        assertEquals(1771.0, first!!.rpm)
        assertNull(first.speed)
        assertEquals(60.0, last!!.speed)
        assertEquals(12.5, last.filter?.sootG)
        assertEquals(88.0, last.coolant)
        assertTrue(fake.trace.count { it.second == "010C" } > 90)
        assertTrue(fake.trace.count { it.second == "010D" } > 75)
        assertTrue(fake.trace.count { it.second == "015E" } in 20..40)
        assertEquals(3, stored.size)
        val final = history.finish()!!
        assertEquals(4, final.samples.size)
        assertTrue(final.samples.all { it.rpm == null })
        assertEquals(0.53, final.samples.last().motion!!.km, .01)
        assertEquals(.032, final.samples.last().motion!!.liters, .001)
        assertNull(history.finish())
    }

    @Test
    fun slowAdapterStillGetsSpeedAndSlowSensorsAndBacksOffOnMissingValues() {
        val fake = Fake(175)
        val live = fake.live()
        fake.run(8000, live)
        assertTrue(fake.trace.count { it.second == "010C" } >= 10)
        assertTrue(fake.trace.any { it.second == "015C" })
        val flowTimes = fake.trace.filter { it.second == "015E" }.map { it.first }
        assertTrue(flowTimes.size >= 5)
        assertTrue(flowTimes.zipWithNext().all { (a, b) -> b - a <= 1600 })
        fake.miss = setOf("010D", "015E")
        var last: Reading? = null
        fake.run(8000, live) { last = it }
        assertNotNull(last!!.rpm)
        assertNull(last.speed)
        assertNull(last.rate)
        fake.miss = emptySet()
        fake.run(14000, live) { last = it }
        assertEquals(60.0, last.speed)
        assertEquals(3.6, last.rate)
    }

    @Test
    fun fullDashboardOnSlowAdaptersKeepsSootWithoutStarvingOtherSensors() {
        for (fake in listOf(Fake(150, 35, full = true), Fake(175, 175, full = true))) {
            val poller = fake.live(true)
            fake.run(180_000, poller) { reading ->
                if (fake.clock >= 30_000) {
                    assertEquals(12.5, reading.filter?.sootG)
                    assertEquals(32.0, reading.filter?.pressureMbar)
                    assertEquals(208.5, reading.filter?.sinceKm)
                    assertEquals(576.86, reading.filter?.preCatInC ?: 0.0, 0.001)
                    assertEquals(552.86, reading.filter?.preCatOutC ?: 0.0, 0.001)
                    assertEquals(85394.0, reading.odometer)
                    assertEquals(1771.0, reading.rpm)
                    assertEquals(60.0, reading.speed)
                    assertEquals(3.6, reading.rate)
                    if (fake.latency == 150L) {
                        assertNotNull(reading.coolant)
                        assertNotNull(reading.volts)
                        assertNotNull(reading.tank)
                        assertNotNull(reading.load)
                    }
                }
            }

            val sent = fake.trace.map { it.second }
            val groups = sent.count { it == "ATSH6A8" }
            assertEquals(groups, sent.count { it == "22D526" })
            assertEquals(groups, sent.count { it == "22D520" })
            assertTrue(sent.count { it.startsWith("22") } <= groups * 4)
            for (id in Grandland.sensors + Grandland.ODOMETER) assertTrue(
                "starved $id",
                sent.count { it == "22$id" } >= 4,
            )
            for (cmd in listOf("0105", "0142", "012F", "017C", "0917")) assertTrue(
                "starved $cmd",
                sent.count { it == cmd } >= 4,
            )
            fun largestGap(command: String) =
                fake.trace
                    .filter { it.second == command }
                    .map { it.first }
                    .zipWithNext { a, b -> b - a }
                    .max()
            assertTrue(largestGap("012F") < 18_000)
            assertTrue(largestGap("22D526") < 5_000)
            assertTrue(largestGap("015E") < 3_500)
            assertTrue(largestGap("010C") < 2_500)
            assertTrue(largestGap("010D") < 2_500)
        }
    }

    @Test
    fun flowCatchUpCannotSkipTheDpfOnSlowOrUnevenLinks() {
        // Four sensor requests at 225 ms already consume the entire 900 ms flow period.
        // Count startup and the last gap too, including a sensor that was never requested.
        for (latency in listOf(225L, 250L, 300L, 375L)) {
            for (variable in listOf(false, true)) {
                val fake = Fake(latency, 35, full = true, varyingDelay = variable)
                fake.run(180_000, fake.live(true))
                for (command in listOf("010C", "010D", "015E", "22D526", "22D520")) {
                    val times =
                        listOf(0L) +
                            fake.trace.filter { it.second == command }.map { it.first } +
                            fake.clock
                    val gap = times.zipWithNext { a, b -> b - a }.max()
                    val bound = if (latency <= 250) 5_500L else 7_000L
                    assertTrue(
                        "$command stalled for $gap ms at $latency ms (variable=$variable)",
                        gap < bound,
                    )
                }
                for (cmd in listOf("0105", "0142", "012F", "017C", "0917", "22D49C")) {
                    assertTrue(
                        "starved $cmd at $latency",
                        fake.trace.count { it.second == cmd } >= 2,
                    )
                }
            }
        }
    }

    @Test
    fun unavailableSootBacksOffAndRecoversWithoutStoppingOtherLiveReadings() {
        val fake = Fake(250, 35, full = true, varyingDelay = true)
        fake.miss = setOf("22D526")
        val poller = fake.live(true)
        var latest: Reading? = null
        fake.run(50_000, poller) { latest = it }
        assertNull(latest!!.filter?.sootG)
        assertEquals(32.0, latest.filter?.pressureMbar)
        assertEquals(3.6, latest.rate)
        assertEquals(3, fake.trace.count { it.second == "22D526" })
        fake.miss = emptySet()
        fake.run(50_000, poller) { latest = it }
        val soot = fake.trace.filter { it.second == "22D526" }.map { it.first }
        assertTrue(soot.size >= 4)
        assertTrue(soot[3] - soot[2] >= 60_000)
        assertEquals(12.5, latest.filter?.sootG)
        assertEquals(32.0, latest.filter?.pressureMbar)
        assertEquals(1771.0, latest.rpm)
    }

    @Test
    fun doNotKeepCallingUnresponsivePidsOrShowFrozenLiveData() {
        val fake = Fake()
        val live = fake.live()
        fake.run(3000, live)
        fake.miss = fake.trace.map { it.second }.toSet()
        assertThrows(NoVehicle::class.java) { fake.run(30_000, live) }
        val link = Link(LinkPhase.READING, "car", live = Reading(1000, speed = 16.0))
        assertEquals(16.0, link.fresh(1020)?.speed)
        assertNull(link.fresh(5001))
        assertNull(link.copy(phase = LinkPhase.DONE).fresh(1020))
    }

    @Test
    fun optInHistoryAndSessionOwnership() {
        val history = DriveRecorder("car", "BLE", true)
        val point = Reading(3000, rpm = 2000.0, speed = 60.0)
        assertEquals(point, history.push(point, null)!!.samples.single())
        assertNull(history.push(point.copy(at = 17_999), null))
        assertEquals(2, history.push(point.copy(at = 18_000), null)!!.samples.size)
        val link = Link(LinkPhase.CONNECTING, "car", session = "one")
        assertTrue(link.keepsGps("car", "one"))
        assertTrue(link.copy(phase = LinkPhase.READING).keepsGps("car", "one"))
        assertFalse(link.keepsGps("car", "two"))
        assertFalse(link.keepsGps("other", "one"))
        assertFalse(link.keepsGps("car", ""))
        for (phase in listOf(LinkPhase.FAILED, LinkPhase.DONE, LinkPhase.STOPPING)) assertFalse(
            link.copy(phase = phase).keepsGps("car", "one")
        )
        val gps = GpsStatus("car", fix = true, lastFix = 45000L, speed = 60.0)
        assertTrue(gps.fresh(50_000L))
        assertFalse(gps.fresh(58_000L))
        assertFalse(gps.fresh(42_000L))
    }

    @Test
    fun measuredAndEstimatedAreDistinctIncludingIdleAndOverrun() {
        assertNull(liveFuel(null, 0.0, 6.0))
        assertNull(liveFuel(null, null, 6.0))
        assertNull(liveFuel(null, 60.0, null))
        val idle = liveFuel(.65, 0.0, 6.0)!!
        assertFalse(idle.estimated)
        assertEquals(.65, idle.litersPerHour, 0.0)
        assertNull(idle.efficiency(Units.METRIC))
        val coast = liveFuel(0.0, 60.0, 6.0)!!
        assertEquals(0.0, coast.efficiency(Units.METRIC))
        assertNull(coast.efficiency(Units.US))
        val estimate = liveFuel(null, 80.0, 6.0)!!
        assertTrue(estimate.estimated)
        assertEquals(4.8, estimate.litersPerHour, .001)
        assertEquals(6.0, estimate.efficiency(Units.METRIC)!!, .001)
        assertEquals(39.2, estimate.efficiency(Units.US)!!, .02)
        assertEquals(4.0, liveFuel(4.0, 80.0, 6.0)!!.litersPerHour, .001)
        assertEquals(TripFuel(6.2, true), Motion(100.0, 80.0, 5.0).used(6.0))
        assertNull(Motion(100.0, 80.0, 5.0).used(null))
        assertEquals(TripFuel(5.0, false), Motion(80.0, 80.0, 5.0).used(null))
        assertNull(Motion().used(5.0))
    }

    @Test
    fun measuredFuelWithoutSpeedIsVisibleButNeverTrainsOrDisplacesDistance() {
        val trip = TripIntegrator()
        fun sample(t: Long, speed: Double? = null) =
            trip.record(Reading(t, rate = 3.6, speed = speed)).motion!!
        sample(1000)
        val a = sample(11000)
        assertEquals(Motion(), a)
        assertEquals(.01, a.used(null, trip.litersWithoutDistance)!!.liters, .000001)
        sample(55000, 0.0)
        val b = sample(65000, 0.0)
        assertEquals(.01, b.liters, .000001)
        assertEquals(.02, b.used(null, trip.litersWithoutDistance)!!.liters, .000001)
        assertEquals(.01, trip.litersWithoutDistance, .000001)
    }

    @Test
    fun missingGpsSpeedNeedsTwoReliablePointsAndIsNeverStored() {
        val g = GpsRecorder()
        fun fix(time: Long, lat: Double, accuracy: Float = 4f, speed: Float? = null) =
            g.push(Fix(time, 45.0 + lat, 7.0, accuracy, speed))
        fix(1000, 0.0)
        assertNull(g.inferredKph)
        fix(5000, .00036)
        assertEquals(36.0, g.inferredKph!!, .2)
        fix(9000, .00036)
        assertNull(g.inferredKph)
        fix(14000, .0004, 20f)
        assertNull(g.inferredKph)
        val stored = fix(18000, .0008, speed = 11f)
        assertNull(g.inferredKph)
        assertTrue(stored.isNotEmpty())
        assertTrue(stored.all { it.speed == null && it.motion != null })
        fix(34_000, .0013)
        assertNull(g.inferredKph)
        fix(38_000, .1)
        assertNull(g.inferredKph)
    }

    @Test
    fun gpsCanSupplyMissingMotionButNeverPretendToBeAnEcuSpeed() {
        val integrator = TripIntegrator()
        integrator.record(Reading(5000, rate = 3.6), 60.0)
        val p = integrator.record(Reading(15_000, rate = 3.6), 60.0)
        assertNull(p.speed)
        assertEquals(1.0 / 6, p.motion!!.km, .0001)
        assertEquals(.01, p.motion.liters, .0001)
        val q = integrator.record(Reading(50_000, rate = 3.6), 60.0)
        assertEquals(p.motion, q.motion)
    }
}
