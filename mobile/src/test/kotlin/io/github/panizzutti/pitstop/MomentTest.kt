package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.journal.*
import io.github.panizzutti.pitstop.stops.Fix
import io.github.panizzutti.pitstop.stops.GpsRecorder
import org.junit.Assert.*
import org.junit.Test

class MomentTest {
    private val saved = mutableMapOf<String, Moment>()
    private val buffer = MomentBuffer { m, _ -> saved[m.id] = m }

    private fun feed(from: Int, to: Int) {
        for (i in from..to) buffer.push(
            "car",
            "a",
            "trip",
            Reading(i * 1000L, rpm = 900.0 + i, odometer = 123456.0),
        )
    }

    @Test
    fun exactWindowAndDelayedSpeechAreBoundedByTap() {
        feed(1, 111)
        assertTrue(saved.isEmpty())
        assertEquals(Mark.OK, buffer.mark("car", "a", 100000L, 111000L))
        feed(112, 201)
        val record = saved.values.single()
        assertEquals(121, record.points.size)
        assertEquals(40000, record.points.first().at)
        assertEquals(160000, record.points.last().at)
        assertEquals(1000.0, record.points[60].rpm!!, 0.0)
        val csv = record.copy(note = "=HYPERLINK()").csv()
        assertFalse(csv.contains("123456"))
        assertFalse(csv.contains("HYPERLINK"))
        assertFalse(csv.contains("trip"))
        assertTrue(csv.contains("\n0,1000.0,"))
        assertTrue(csv.trim().lines().map { it.count { ch -> ch == ',' } }.distinct().size == 1)
    }

    @Test
    fun staleOtherCarsSessionsShortTripsAndOverlappingMarkers() {
        feed(101, 114)
        assertEquals(Mark.NO_SIGNAL, buffer.mark("other", "a", 114000))
        assertEquals(Mark.NO_SIGNAL, buffer.mark("car", "b", 114000))
        assertEquals(Mark.NO_SIGNAL, buffer.mark("car", "a", 119000))
        assertEquals(Mark.NO_SIGNAL, buffer.mark("car", "a", 92000, 114000))
        assertEquals(Mark.OK, buffer.mark("car", "a", 114000))
        feed(115, 116)
        assertEquals(Mark.RECENT, buffer.mark("car", "a", 116000))
        feed(117, 123)
        assertEquals(Mark.OK, buffer.mark("car", "a", 123000))
        feed(124, 130)
        buffer.finish("a")
        assertEquals(2, saved.size)
        saved.values.forEach {
            assertEquals(101000, it.points.first().at)
            assertEquals(130000, it.points.last().at)
        }
        buffer.push("car", "b", "tripB", Reading(130050, volts = 14.0))
        buffer.finish("a")
        assertEquals(Mark.OK, buffer.mark("car", "b", 130050))
        assertEquals(1, saved.values.last().points.size)
    }

    @Test
    fun serialBurstsAreBoundedAndDeletedMarkerStops() {
        for (stamp in 1L..72000L) buffer.push("car", "a", null, Reading(stamp, speed = 50.0))
        assertEquals(Mark.OK, buffer.mark("car", "a", 72000L))
        val s = saved.values.single()
        assertTrue(s.points.size <= 601)
        buffer.forget(s.id)
        feed(73, 132)
        buffer.finish("a")
        assertEquals(s, saved.values.single())
    }

    @Test
    fun shortBurstCannotReplaceLastPreMarkerSample() {
        buffer.push("car", "a", null, Reading(10_010, speed = 40.0))
        assertEquals(Mark.OK, buffer.mark("car", "a", 10_020))
        buffer.push("car", "a", null, Reading(10_030, speed = 39.0))
        buffer.push("car", "a", null, Reading(10_060, speed = 38.0))
        buffer.finish("a")
        assertEquals(listOf(10_010L, 10_060L), saved.values.single().points.map { it.at })
    }

    @Test
    fun onlyExplicitCommandsCanMark() {
        listOf(
                "Ehi Pit Stop, segna questo momento!",
                "Salva questo momento",
                "Segna adesso",
                "PitStop mark this moment",
                "Save now",
                "Mark now",
                "Save this moment",
                "Segna ora",
                "Registra questo momento.",
            )
            .forEach { assertTrue(it, momentCommand(it)) }
        listOf(
                "non segnare questo momento",
                "non dire segna questo momento",
                "do not mark now",
                "",
                "sto bene",
                "zero uno due tre",
                "ONU 1203",
                "1203",
                "salva ora 1203",
                "segna il tempo",
            )
            .forEach {
                assertFalse(it, momentCommand(it))
            }
    }

    @Test
    fun onlyOptInMotionIsMappedAndBreaksStaySeparate() {
        fun run(on: Boolean): List<TracePoint> {
            val gps = GpsRecorder().apply { keepRoute = on }
            val trace = mutableListOf<TracePoint>()
            fun next(sec: Long, lon: Double, speed: Float = 12f) {
                val batch = gps.push(Fix(sec * 1000, 45.0, lon, 5f, speed))
                if (batch.isNotEmpty()) trace += gps.drain(batch.last().at)
            }
            next(1, 9.0)
            next(2, 9.0, 0f)
            next(4, 9.0004)
            next(6, 9.0008)
            next(7, 13.0)
            next(12, 9.0008, 0f)
            next(55, 10.0)
            next(57, 10.0004)
            trace += gps.drain(gps.finish().last().at)
            assertTrue(gps.km in .08..0.12)
            return trace
        }
        assertTrue(run(false).isEmpty())
        val trace = run(true)
        assertEquals(listOf(2L, 4L, 6L, 55L, 57L), trace.map { it.at / 1000 })
        assertEquals(listOf(true, false, false, true, false), trace.map { it.start })
    }
}
