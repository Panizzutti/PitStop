package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.stops.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class FilterTest {
    private val responses =
        mapOf(
            "22D54A" to "688 05 62 D5 4A 0D 00",
            "22D54B" to "688 05 62 D5 4B 09 00",
            "22D526" to "688 05 62 D5 26 06 40",
            "22D519" to "688 05 62 D5 19 0D 08",
            "22D520" to "688 05 62 D5 20 00 2D",
            "22D521" to "688 04 62 D5 21 01",
            "22D528" to "688 04 62 D5 28 00",
            "22D525" to "688 05 62 D5 25 19 00",
            "22D52F" to "688 05 62 D5 2F 00 40",
            "22D49C" to "688 07 62 D4 9C 00 03 7B A0",
        )
    private val standard =
        mapOf(
            0x7A to "009\r0: 41 7A 01 04 D2 00\r1: 00 00 00",
            0x7C to "00B\r0: 41 7C 03 19 00 17\r1: 70 00 00 00 00",
            0x8B to "7E8 10 09 41 8B 73 03 99 00\r7E8 21 F0 01 90 00 00 00 00",
        )
    private val lifetime =
        "013\r0: 49 17 01 00 00 00\r1: 00 00 0C D1 40 00 00\r2: 00 00 00 07 D1 F4"

    @Test
    fun exactLengthAndAddressRequired() {
        assertEquals(12.5, Grandland.decode("D526", "22D526\r6880562D52606400000\r>"))
        for (bad in
            listOf(
                "NO DATA",
                "688 03 7F 22 31",
                "6880562D52606",
                "6890562D5260640",
                "6880562D5250640",
                "688 04 62 D5 26 06 40",
                "62D5260640",
                "6880562D526FFFF",
                "688 10 0B 62 D5 26 01 02 03\r688 21 04 05 06 07 08 00 00",
                "6880562D5260640\r6880562D5260540",
            )) assertNull(bad, Grandland.decode("D526", bad))
        assertNull(Grandland.decode("D52F", "6880562D52F0401"))
        assertNull(Grandland.decode("D521", "6880462D52102"))
        assertNull(Grandland.decode("D49C", "6880762D49CFF000000"))
        assertEquals(-1.0, Grandland.decode("D520", "6880562D520FFFF"))
        assertEquals(-256.0, Grandland.decode("D520", "6880562D520FF00"))
    }

    @Test
    fun standardDoesNotMistakeThresholdForSoot() {
        val p = Particulates.standard(standard)
        assertEquals(123.4, p.pressureMbar)
        assertEquals(600.0, p.inletC)
        assertEquals(560.0, p.outletC)
        assertEquals(true, p.running)
        assertEquals(true, p.active)
        assertEquals(60.0, p.threshold)
        assertEquals(240.0, p.averageMinutes)
        assertEquals(400.0, p.averageKm)
        assertNull(p.sootG)
        assertNull(p.sinceKm)
        assertNull(p.ashPercent)
        assertNull(p.requested)
        assertNull(p.mean10Km)
        p.validate()
    }

    @Test
    fun badSequencesTruncationOrOtherEcuAreNotJoined() {
        val a = standard.getValue(0x7A)
        val r = standard.getValue(0x8B)
        for (bad in
            listOf(
                a.dropLast(2),
                a.replace("1:", "2:"),
                a.replace("009", "00A"),
                a.replace("01", "00"),
            )) assertFalse(Particulates.standard(mapOf(0x7A to bad)).present())
        for (bad in
            listOf(
                r.replace("7E8 21", "7E9 21"),
                r.replace(" 21", " 22"),
                r.substringBefore("\r"),
            )) assertFalse(Particulates.standard(mapOf(0x8B to bad)).present())
        val p =
            Particulates.standard(mapOf(0x7A to "417A01FFFF00000000", 0x8B to "418B1302FF00000000"))
        assertEquals(-.1, p.pressureMbar)
        assertEquals(false, p.running)
        assertNull(p.active)
        assertEquals(100.0, p.threshold)
        assertFalse(Particulates.standard(mapOf(0x7A to "417AFFFFFFFFFFFFFF")).present())
    }

    @Test
    fun obfcmStrictAdvertisedLifetimePairsOnly() {
        assertTrue(Obfcm.supported("0900\r49 00 00 00 02 00\r>"))
        assertFalse(Obfcm.supported("49 00 00 00 01 00"))
        val totals = Lifetime(84000.0, 5125.0)
        assertEquals(totals, Obfcm.decode(lifetime))
        assertEquals(
            totals,
            Obfcm.decode("7E81013491701000000\r7E82100000CD1400000\r7E82200000007D1F400"),
        )
        assertNull(Obfcm.decode(lifetime.replace("2:", "3:")))
        assertNull(Obfcm.decode(lifetime.replace("49 17 01", "49 17 02")))
        assertNull(Obfcm.decode(lifetime.replace("00 07 D1 F4", "FF FF FF FF")))
    }

    private inner class Channel(
        val protocol: String = "A6",
        val fail: String = "",
        val miss: Boolean = false,
    ) : ElmChannel {
        val commands = mutableListOf<String>()

        override fun connect() {}

        override fun close() {}

        override fun query(command: String, timeoutMs: Long): String {
            commands += command
            if (command == fail) return "?"
            return when (command) {
                "ATDPN" -> protocol
                "0100" -> "41 00 00 18 00 01"
                "0120" -> "41 20 00 00 00 01"
                "0140" -> "41 40 00 00 00 01"
                "0160" -> "41 60 00 00 00 51"
                "0180" -> "41 80 00 20 00 00"
                "010C" -> "41 0C 10 00"
                "010D" -> "41 0D 23"
                "017A",
                "017C",
                "018B" -> standard.getValue(command.drop(2).toInt(16))
                "0900" -> "49 00 00 00 02 00"
                "0917" -> lifetime
                "03" -> "43 00"
                in responses -> if (miss) "NO DATA" else responses.getValue(command)
                else -> if (command.startsWith("AT")) "OK" else throw AssertionError(command)
            }
        }
    }

    @Test
    fun profileAndPersistenceRoundTrip() {
        val channel = Channel()
        val elm = ElmSession(channel, true)
        elm.initialize()
        val point = elm.read()
        val p = point.filter!!
        assertEquals(228256.0, point.odometer)
        assertEquals(12.5, p.sootG)
        assertEquals(3.25, p.openGL)
        assertEquals(2.25, p.closedGL)
        assertEquals(45.0, p.pressureMbar)
        assertEquals(208.5, p.sinceKm)
        assertEquals(400.0, p.mean10Km)
        assertEquals(6.25, p.ashPercent)
        assertEquals(true, p.requested)
        assertEquals(false, p.allowed)
        assertEquals(true, p.running)
        assertEquals(true, p.psaPressure)
        assertEquals(Lifetime(84000.0, 5125.0), point.lifetime)
        assertTrue(channel.commands.containsAll(responses.keys))
        assertTrue(
            channel.commands.all {
                it.startsWith("AT") ||
                    it.startsWith("01") ||
                    it in responses.keys ||
                    it in setOf("03", "0900", "0917")
            }
        )
        assertEquals(listOf("ATAR", "ATSH7DF", "ATH0"), channel.commands.takeLast(3))
        val drive = Drive(car = "a", source = "WIFI", samples = listOf(point))
        val book = Book(vehicles = listOf(Vehicle("a", "Car")), drives = listOf(drive)).checked()
        assertEquals(book, codec.decodeFromString<Book>(codec.encodeToString(book)).checked())
        val lines = Fuelio.readingsCsv(book.summary("a")).trim().lines()
        assertTrue(lines[0].contains("DPF_soot_g"))
        assertTrue(lines[1].contains("12.5"))
        assertThrows(IllegalArgumentException::class.java) { p.copy(sootG = -.5).validate() }
    }

    @Test
    fun optInAndCanRequiredWithSafeFallback() {
        for ((ch, enable) in
            listOf(Channel() to false, Channel("A7") to true, Channel(fail = "ATCRA688") to true)) {
            val elm = ElmSession(ch, enable)
            elm.initialize()
            assertEquals(123.4, elm.read().filter?.pressureMbar)
            assertFalse(ch.commands.any { it.startsWith("22") })
        }
        val refused = Channel(miss = true)
        val elm = ElmSession(refused, true)
        elm.initialize()
        repeat(5) { assertNull(elm.read().filter?.sootG) }
        assertEquals(3, refused.commands.count { it == "22D526" })
        val failedRestore = ElmSession(Channel(fail = "ATSH7DF"), true)
        failedRestore.initialize()
        assertThrows(UnsupportedAdapter::class.java) { failedRestore.read() }
    }

    @Test
    fun gpsRejectsDriftAndDoesNotBridgeMissingMinutes() {
        val g = GpsTrip()
        fun fix(time: Long, x: Double, speed: Float = 12f, accuracy: Float = 4f) =
            g.push(Fix(time, 45.0, 7 + x, accuracy, speed))
        assertEquals(0.0, fix(1000, 0.0), 0.0)
        assertEquals(0.0, fix(4000, .0001, 0f), 0.0)
        assertEquals(0.0, fix(7000, .0002, 16f, 51f), 0.0)
        assertEquals(0.0, fix(9000, .1), 0.0)
        val moved = fix(10_000, .0008)
        assertTrue(moved in 0.04..0.065)
        assertEquals(moved, fix(80_000, .1), 0.0)
        assertTrue(fix(85_000, .101) > moved)
    }
}
