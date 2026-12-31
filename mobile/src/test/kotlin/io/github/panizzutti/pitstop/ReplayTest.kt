package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.journal.*
import io.github.panizzutti.pitstop.ui.elapsed
import org.junit.Assert.*
import org.junit.Test

class ReplayTest {
    @Test
    fun noInterpolationAcrossGapsOrStops() {
        val trace =
            listOf(
                TracePoint(10_000, 41.0, 12.0, true),
                TracePoint(12_000, 41.002, 12.004),
                TracePoint(21_000, 41.002, 12.004, true),
                TracePoint(23_000, 41.004, 12.008),
                TracePoint(90_000, 41.009, 12.012),
            )
        assertEquals(2, trace.segments().size)
        assertNull(trace.position(9999))
        assertEquals(trace.first(), trace.position(10_000))
        assertEquals(41.001, trace.position(11_000)!!.lat, .0000001)
        assertEquals(12.002, trace.position(11_000)!!.lon, .0000001)
        assertNull(trace.position(15_000))
        assertNull(trace.position(47_000))
        assertNull(trace.position(90_001))
    }

    @Test
    fun gpsReadingIsAnIntervalAverageInKmPerHour() {
        val s =
            gpsSpeeds(
                listOf(
                    Reading(10_000, motion = Motion(0.0)),
                    Reading(25_000, motion = Motion(.25)),
                    Reading(89_000, motion = Motion(.50)),
                    Reading(90_000, motion = Motion(9.0)),
                )
            )
        assertNull(s.first().speed)
        assertEquals(60.0, s[1].speed!!, 0.0)
        assertNull(s[2].speed)
        assertNull(s.last().speed)
        assertEquals(s[1], s.atTime(25_000))
        assertNull(s.atTime(9999))
        assertNull(s.atTime(30_000, true))
        assertNull(s.atTime(56_000))
        assertEquals("2:08:05", elapsed(7_685_000))
    }
}
