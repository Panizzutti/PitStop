package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.FilterReading
import io.github.panizzutti.pitstop.data.Reading
import io.github.panizzutti.pitstop.obd.*
import org.junit.Assert.*
import org.junit.Test

class GearAdvisorTest {
    private val cruise = Reading(0L, speed = 80.0, rpm = 2400.0, load = 32.0, coolant = 88.0)

    private fun feed(
        row: Reading,
        advisor: GearAdvisor = GearAdvisor(),
        count: Int = 11,
    ): GearHint {
        var hint = GearHint()
        repeat(count) {
            val now = 10_000L + it * 300L
            hint = advisor.update(row.copy(at = now), now, now - 100, now, now)
        }
        return hint
    }

    @Test
    fun projectedRpmAndLoadChangeTheAdvice() {
        val shift = feed(cruise)
        assertEquals(4, shift.current)
        assertEquals(5, shift.target)
        assertNull(feed(cruise.copy(load = 70.0)).target)
        assertNull(feed(cruise.copy(speed = 66.0, rpm = 1980.0, load = 50.0)).target)
        assertNull(feed(cruise.copy(speed = 66.0, rpm = 1980.0, coolant = 40.0)).target)
        val lower = feed(cruise.copy(speed = 64.0, rpm = 1210.0, load = 70.0))
        assertEquals(6, lower.current)
        assertEquals(5, lower.target)
        assertNull(feed(cruise.copy(speed = 64.0, rpm = 1210.0, load = 18.0)).target)
        assertNull(feed(cruise.copy(speed = 130.0, rpm = 2450.0)).target)
    }

    @Test
    fun realPairsOnlyAndNoAdviceDuringClutchOrRegeneration() {
        val a = GearAdvisor()
        repeat(30) { i ->
            val t = 1000L + i * 100
            assertNull(a.update(cruise.copy(at = t), t, 1000, 1000, t).current)
            assertNull(a.update(cruise.copy(at = t), t, t, t - 850, t).current)
        }
        assertNull(feed(cruise, count = 4).target)
        val shift = feed(cruise, a)
        assertEquals(5, shift.target)
        assertNull(shift.fresh(shift.at + 1600).current)
        assertNull(
            a.update(cruise.copy(at = 13100, load = 90.0), 13100, 12900, 13000, 13100).target
        )
        assertNull(
            a.update(cruise.copy(at = 13300, rpm = 1800.0), 13300, 13300, 13200, 13100).target
        )
        for (r in
            listOf(
                cruise.copy(rate = 0.0),
                cruise.copy(load = null),
                cruise.copy(mil = true),
                cruise.copy(filter = FilterReading(running = true)),
                cruise.copy(filter = FilterReading(requested = true)),
            )) {
            assertNull(feed(r).target)
        }
        for (r in
            listOf(
                cruise.copy(speed = 0.0),
                cruise.copy(speed = null),
                cruise.copy(rpm = 850.0),
                cruise.copy(rpm = Double.NaN),
                cruise.copy(speed = 90.0),
            )) assertNull(feed(r).current)
    }

    @Test
    fun onlyStableEngagementUpdatesTheCalibratedGears() {
        val a = GearAdvisor()
        val initial = a.calibration()
        val sample = cruise.copy(speed = 82.0)
        feed(sample, a, 5)
        assertEquals(initial, a.calibration())
        feed(sample, a, 25)
        assertNotEquals(initial, a.calibration())
        val b = GearAdvisor(a.calibration())
        assertEquals(a.calibration(), b.calibration())
        assertEquals(4, feed(sample, b).current)
        assertEquals(initial, GearAdvisor("0,NaN,0,-1,900,0").calibration())
        val decelerating = GearAdvisor()
        for (i in 0..15) {
            val t = 1000L + i * 300
            val v = 94.0 - i
            val r = cruise.copy(at = t, speed = v, rpm = v * 1000 / 33.0)
            assertNull(decelerating.update(r, t, t, t, t).target)
        }
    }

    @Test
    fun allSixRatiosAndSpeedQuantisation() {
        for ((i, ratio) in listOf(7.8, 14.8, 24.2, 34.4, 43.0, 52.2).withIndex()) {
            val advisor = GearAdvisor()
            repeat(24) { n ->
                val t = 1000L + n * 300
                val rpm = 1930.0 + n * 4
                val kph = kotlin.math.round(rpm * ratio / 1000)
                val hint =
                    advisor.update(cruise.copy(at = t, rpm = rpm, speed = kph), t, t - 120, t, t)
                if (n >= 3) assertEquals(i + 1, hint.current)
                hint.target?.let { assertTrue(it in 2..6 && kotlin.math.abs(it - i - 1) == 1) }
            }
        }
    }
}
