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
            "22D52E" to "688 05 62 D5 2E 21 34",
            "22D555" to "688 05 62 D5 55 20 44",
            "22D543" to "688 05 62 D5 43 18 F0",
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
        val replies: Map<String, String> = emptyMap(),
    ) : ElmChannel {
        val commands = mutableListOf<String>()

        override fun connect() {}

        override fun close() {}

        override fun query(command: String, timeoutMs: Long): String {
            commands += command
            if (command == fail) return "?"
            replies[command]?.let {
                return it
            }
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
    fun asymmetricMd1FramesMatchTheEcuOrder() {
        fun check(did: String, data: String, expected: Double) {
            assertEquals(did, expected, Grandland.decode(did, "6880562" + did + data)!!, 1e-8)
        }
        check("D526", "0901", 18.0078125)
        check("D526", "0640", 12.5)
        check("D54A", "1400", 5.0)
        check("D54A", "0C04", 3.00390625)
        check("D54B", "0A80", 2.625)
        check("D54B", "0805", 2.0048828125)
        check("D52F", "0201", 50.09765625)
        check("D52F", "0200", 50.0)
        assertNull(Grandland.decode("D52F", "6880562D52F4000"))
        check("D519", "080D", 128.8125)
        check("D525", "0019", 1.5625)
        check("D520", "FFFC", -4.0)
        check("D520", "3000", 12288.0)
        check("D519", "0D08", 208.5)
        check("D525", "1900", 400.0)
        check("D525", "1067", 262.4375)
        check("D525", "0FCE", 252.875)
        check("D54B", "0900", 2.25)
        check("D52E", "2134", 576.86)
        check("D555", "2044", 552.86)
        check("D543", "18F0", 399.0)
        check("D543", "FF70", -9.0)
        for (did in listOf("D52E", "D555", "D543")) {
            for (bad in listOf("FFFF", "8000", "7FFF")) assertNull(
                Grandland.decode(did, "6880562" + did + bad)
            )
        }
        assertEquals(85394.0, Grandland.decode("D49C", "6880762D49C00014D92")!!, 0.0)
        assertEquals(1.0, Grandland.decode("D521", "6880462D52101")!!, 0.0)
        assertEquals(0.0, Grandland.decode("D528", "6880462D52800")!!, 0.0)
    }

    @Test
    fun alternativeSootOrderingOnlyAffectsD526AndReportsBothReadings() {
        val elm =
            ElmSession(
                Channel(replies = mapOf("22D526" to "688 05 62 D5 26 40 06")),
                true,
                reverseSoot = true,
            )
        elm.initialize()
        val actual = elm.read().filter!!
        assertEquals(12.5, actual.sootG)
        assertEquals(true, actual.sootLittleEndian)
        assertEquals(208.5, actual.sinceKm)
        assertEquals(3.25, actual.openGL)
        assertEquals(128.046875, elm.profile.sootBig)
        assertEquals(12.5, elm.profile.sootLittle)
        assertNull(elm.profile.withReply("D526", false, "NO DATA").sootLittle)
    }

    @Test
    fun bankOneExhaustAndDpfSensorsHaveSeparateLocationsAndMasks() {
        val standard =
            Particulates.standard(
                standard + (0x78 to "00B\r0: 41 78 0B 13 88 12\r1: C0 11 F8 10 04")
            )
        assertEquals(460.0, standard.egt1C)
        assertEquals(440.0, standard.egt2C)
        assertNull(standard.egt3C)
        assertEquals(370.0, standard.egt4C)
        assertEquals(600.0, standard.inletC)
        assertEquals(560.0, standard.outletC)
        assertNull(standard.preCatInC)
        val missing = Particulates.standard(mapOf(0x78 to "41 78 01 FF FF 00 00 00 00 00 00"))
        assertFalse(missing.present())
        val isolated = Grandland.combine(FilterReading(), mapOf("D555" to 345.0))
        assertEquals(345.0, isolated.preCatOutC)
        assertNull(isolated.inletC)
        assertNull(isolated.outletC)
    }

    @Test
    fun supportsTheMd1FlowSetupAndRestoresStandardAddressing() {
        val ch = Channel()
        val elm = ElmSession(ch, true)
        elm.initialize()
        repeat(2) { elm.md1(listOf("D526"), it * 2000L) }
        val idx = ch.commands.indexOf("ATSH6A8")
        assertTrue("ATST64" in ch.commands && "ATAT1" in ch.commands)
        assertEquals(
            listOf("ATFCSH6A8", "ATFCSD300000"),
            ch.commands.take(idx).filter { it.startsWith("ATFC") },
        )
        assertEquals(
            listOf(
                "ATSH6A8",
                "ATFCSM1",
                "ATCRA688",
                "22D526",
                "ATFCSM0",
                "ATAR",
                "ATSH7DF",
                "ATH0",
                "ATH1",
                "ATSH6A8",
                "ATFCSM1",
                "ATCRA688",
                "22D526",
                "ATFCSM0",
                "ATAR",
                "ATSH7DF",
                "ATH0",
            ),
            ch.commands.drop(idx),
        )
        assertEquals(true, elm.profile.flowControl)
        assertFalse("1003" in ch.commands)
        for (command in listOf("ATFCSH6A8", "ATFCSD300000", "ATFCSM1")) {
            val old = Channel(fail = command)
            val session = ElmSession(old, true)
            session.initialize()
            repeat(2) { assertEquals(12.5, session.read().filter?.sootG) }
            assertEquals(false, session.profile.flowControl)
            assertEquals(1, old.commands.count { it == command })
            assertFalse("ATFCSM0" in old.commands)
        }
        val restore = Channel(fail = "ATFCSM0")
        val bad = ElmSession(restore, true)
        bad.initialize()
        assertThrows(UnsupportedAdapter::class.java) { bad.read() }
        assertEquals(listOf("ATFCSM0", "ATAR", "ATSH7DF", "ATH0"), restore.commands.takeLast(4))
        for (off in listOf(Channel() to false, Channel("A7") to true)) {
            val session = ElmSession(off.first, off.second)
            session.initialize()
            session.read()
            assertFalse(off.first.commands.any { it.startsWith("ATFC") || it == "ATST64" })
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
        assertEquals(false, p.sootLittleEndian)
        assertEquals(576.86, p.preCatInC!!, .001)
        assertEquals(552.86, p.preCatOutC!!, .001)
        assertEquals(399.0, p.deNoxC)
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
            listOf(
                Channel() to false,
                Channel("A7") to true,
                Channel(fail = "ATCRA688", replies = mapOf("ATCM7FF" to "?")) to true,
            )) {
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
    fun extendedModeNeedsOptInStationaryResponseAndExpectedEcu() {
        for (speed in listOf("41 0D 23", "NO DATA", "41 0D 00\r41 0D 20", "41 0D 00")) {
            for (enabled in listOf(false, true)) {
                val ch =
                    Channel(replies = mapOf("010D" to speed, "1003" to "688 06 50 03 00 32 01 F4"))
                val elm = ElmSession(ch, true, enabled)
                elm.initialize()
                repeat(2) { assertEquals(12.5, elm.read().filter?.sootG) }
                val open = enabled && speed == "41 0D 00"
                assertEquals(if (open) 1 else 0, ch.commands.count { it == "1003" })
                assertEquals(
                    when {
                        !enabled -> DiagnosticSession.DIRECT
                        open -> DiagnosticSession.OPENED
                        else -> DiagnosticSession.STOPPED_REQUIRED
                    },
                    elm.profile.diagnostic,
                )
                if (open) {
                    val start = ch.commands.indexOf("1003")
                    assertEquals("ATCRA688", ch.commands[start - 1])
                    assertTrue(ch.commands[start + 1].startsWith("22"))
                }
            }
        }
        val invalid =
            Channel(replies = mapOf("010D" to "41 0D 00", "1003" to "7E8 06 50 03 00 32 01 F4"))
        val refused = ElmSession(invalid, true, true)
        refused.initialize()
        refused.read()
        assertEquals(DiagnosticSession.REFUSED, refused.profile.diagnostic)
        assertFalse(Grandland.opened("688 03 7F 10 22"))
        assertFalse(Grandland.opened("688 06 50 03 01"))
        assertTrue(Grandland.opened("688 02 50 03"))
    }

    @Test
    fun adapterFilterFallbackAndTruthfulDlc() {
        val ch = Channel(fail = "ATCRA688")
        val elm = ElmSession(ch, true)
        elm.initialize()
        assertEquals(12.5, elm.read().filter?.sootG)
        assertTrue(elm.profile.manualFilter)
        assertTrue(ch.commands.containsAll(listOf("ATCF688", "ATCM7FF", "ATAR", "ATSH7DF", "ATH0")))
        assertEquals(12.5, Grandland.decode("D526", "688 8 05 62 D5 26 06 40 AA AA"))
        assertNull(Grandland.decode("D526", "688 8 05 62 D5 26 06 40"))
        val broken = Channel(fail = "ATAR", replies = mapOf("ATCRA" to "?"))
        val unsafe = ElmSession(broken, true)
        unsafe.initialize()
        assertThrows(UnsupportedAdapter::class.java) { unsafe.read() }
    }

    @Test
    fun refusedSessionStillReportsStandardSensorsSeparatelyFromAddressedReads() {
        val ch =
            Channel(
                replies =
                    mapOf(
                        "010D" to "41 0D 00",
                        "1003" to "688 03 7F 10 22",
                        "22D520" to "NO DATA",
                        "22D526" to "688 03 7F 22 31",
                        "017C" to "NO DATA",
                        "018B" to "41 8B",
                    )
            )
        val elm = ElmSession(ch, true, true)
        elm.initialize()
        repeat(2) {
            val result = elm.read()
            assertEquals(123.4, result.filter?.pressureMbar)
            assertNotEquals(true, result.filter?.psaPressure)
            assertNull(result.filter?.sootG)
            assertEquals(DiagnosticSession.REFUSED, elm.profile.diagnostic)
            assertEquals("NRC 22", elm.profile.sessionError)
            assertEquals("NRC 31", elm.profile.results["D526"])
            assertEquals("NO DATA", elm.profile.results["D520"])
            assertEquals(
                mapOf(0x7A to "OK", 0x7C to "NO DATA", 0x8B to "—"),
                elm.profile.standardResults,
            )
        }
        assertEquals(1, ch.commands.count { it == "1003" })
        assertEquals("—", ProfileReport().withSession("688 03 7F 22 33").sessionError)
    }

    @Test
    fun negativeSootReplyIsVisibleAndDoesNotDisablePressureOrTrip() {
        val ch = Channel(replies = mapOf("22D526" to "688 03 7F 22 31"))
        val elm = ElmSession(ch, true)
        elm.initialize()
        val point = elm.read()
        assertNull(point.filter?.sootG)
        assertEquals("NRC 31", elm.profile.results["D526"])
        assertEquals("OK", elm.profile.results["D520"])
        assertEquals(45.0, point.filter?.pressureMbar)
        assertEquals(35.0, point.speed)
    }

    @Test
    fun diagnosticReportParsesDlcAndOnlyReportsTheSelectedEcu() {
        val r = ProfileReport()
        fun result(raw: String) = r.withReply("D526", false, raw).results["D526"]
        assertEquals("NRC 31", result("22D526\r688 8 03 7F 22 31 00 00 00 00\r>"))
        assertEquals("NRC 22", result("688 03 7F 22 78\r688 03 7F 22 22"))
        assertEquals("—", result("7E8 03 7F 22 31"))
        assertEquals("—", result("688 8 03 7F 22 31"))
        assertEquals("—", result("688 03 7F 10 31"))
    }

    @Test
    fun liveOdometerPrefersA6ButFallsBackWhenItsDataIsUnavailable() {
        for (reply in listOf("NO DATA", "41 A6 FF FF FF FF", "41 A6 00 0F 42 40")) {
            val channel =
                Channel(
                    replies =
                        mapOf(
                            "0180" to "41 80 00 20 00 01",
                            "01A0" to "41 A0 04 00 00 00",
                            "01A6" to reply,
                        )
                )
            val elm = ElmSession(channel, true)
            elm.initialize()
            var time = 0L
            val poller = LivePoller(elm, { time }, { time })
            var point: Reading? = null
            while (time < 15000L) {
                time += poller.waitMs()
                point = poller.step()
            }
            val valid = reply.endsWith("42 40")
            assertTrue("01A6" in channel.commands)
            assertEquals(!valid, "22D49C" in channel.commands)
            assertEquals(if (valid) 100000.0 else 228256.0, point?.odometer)
        }
    }

    @Test
    fun passiveReadFailureIsRetriedAfterOneMinuteWithBoundedAllowlist() {
        val ch = Channel(miss = true)
        val elm = ElmSession(ch, true)
        elm.initialize()
        repeat(5) { elm.md1(listOf("D526", "1234", "D520", "D52F"), 1_000L + it) }
        assertEquals(3, ch.commands.count { it == "22D526" })
        assertEquals("NO DATA", elm.profile.results["D526"])
        elm.md1(listOf("D526"), 61_003L)
        assertEquals(4, ch.commands.count { it == "22D526" })
        assertFalse(ch.commands.any { it == "221234" })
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
