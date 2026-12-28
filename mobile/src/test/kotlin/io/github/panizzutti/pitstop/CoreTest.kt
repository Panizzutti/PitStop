package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.stops.*
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class CoreTest {
    val car = Vehicle("car", "Example")

    @Test
    fun printedReceiptAndOdometerFromDeviceTextReader() {
        val receipt =
            ReceiptParser.parse(
                "STAZIONE TEST\nGASOLIO\nLITRI 20,00 L\nPREZZ0 2,099 EUR/L\nTOTALE 41,98 EUR"
            )
        assertEquals("Gasolio", receipt.fuel)
        assertEquals("STAZIONE TEST", receipt.station)
        assertEquals(20.0, receipt.quantity!!, 0.0001)
        assertEquals(2.099, receipt.price!!, 0.0001)
        assertEquals(41.98, receipt.total!!, 0.0001)
        assertEquals(2.099, ReceiptParser.parse("PREZZ0 2,099").price!!, 0.0001)
        assertEquals(1.43, ReceiptParser.parse("METANO 1,430 €/kg").price!!, 0.0001)
        val raw = "ODO 85394 km"
        val odometer = Odometer.candidates(raw)
        assertTrue(Odometer.reliable(odometer))
        assertEquals(85394.0, odometer.single().value, 0.0)
        val parsed = ReceiptParser.parse(raw)
        assertNull(parsed.quantity)
        assertNull(parsed.total)
        assertNull(parsed.price)
    }

    fun f(km: Int, l: Int, full: Boolean = true, gap: Boolean = false, day: Int = 1) =
        Fill(
            car = car.id,
            date = "2026-03-0$day",
            km = km.toDouble(),
            liters = l.toDouble(),
            cents = l * 180L,
            full = full,
            missed = gap,
        )

    @Test
    fun weightedConsumptionIncludesPartialAmountsAndExcludesFirstTank() {
        val fills = listOf(f(100, 50), f(180, 7, false), f(300, 9), f(800, 25))
        val s = Book(vehicles = listOf(car), fills = fills.shuffled()).summary(car.id)
        assertEquals(2, s.cycles.size)
        assertEquals(41.0 * 100 / 700, s.average(Units.METRIC)!!, .0001)
        assertEquals(.10542857, s.fuelPerKm()!!, .00001)
        assertEquals(91 * 180L, s.fuelSpent)
        assertEquals(700.0 / Units.US.km / (41 / Units.US.liters), s.average(Units.US)!!, .00001)
    }

    @Test
    fun gapsAndRollbacksResetBaseline() {
        assertTrue(intervals(listOf(f(0, 30), f(90, 6, false, true), f(150, 7))).isEmpty())
        assertTrue(intervals(listOf(f(0, 30), f(110, 8, true, true))).isEmpty())
        assertTrue(intervals(listOf(f(100, 30), f(140, 12, false), f(120, 11, day = 2))).isEmpty())
        assertTrue(intervals(listOf(f(100, 30), f(150, 20).copy(tank = 2))).isEmpty())
        assertTrue(intervals(listOf(f(100, 30), f(150, 20).copy(car = "different"))).isEmpty())
    }

    @Test
    fun centsAreDecimalAndUnknownAmountsStayUnknown() {
        assertEquals(5973L, totalCents(32.48, 1.839))
        assertEquals(101L, "1,005".toCents())
        assertNull("NaN".decimal())
        assertNull("9999999999999999999".toCents())
        val s = intervals(listOf(f(0, 25), f(100, 20, false).copy(cents = null), f(400, 10)))
        assertNull(s.single().cents)
    }

    @Test
    fun rejectsBadReferencesAndInvalidData() {
        assertThrows(IllegalArgumentException::class.java) {
            Book(fills = listOf(f(0, 10))).checked()
        }
        assertThrows(IllegalArgumentException::class.java) {
            Book(vehicles = listOf(car, car)).checked()
        }
        assertThrows(IllegalArgumentException::class.java) {
            Book(vehicles = listOf(car), fills = listOf(f(1, 0))).checked()
        }
        assertThrows(IllegalArgumentException::class.java) { Book(schema = 4).checked() }
        assertThrows(IllegalArgumentException::class.java) {
            Book(
                    vehicles = listOf(car),
                    drives = listOf(Drive(car = car.id, source = "BT", samples = emptyList())),
                )
                .checked()
        }
    }

    @Test
    fun readBothFuelioSeparatorsAndRoundTripCsv() {
        val raw =
            """
            |## Vehicle
            |Name;DistUnit;FuelUnit;ImportCSVDateFormat;Plate
            |Test;0;0;dd/MM/yyyy;ABC
            |## Log
            |Data;Odo (km);Fuel (litres);Full;Price (optional);Notes (optional);Missed;TankNumber;VolumePrice
            |12/03/2026;1000;25,3;1;45,00;"first; note
            |on two lines";0;1;1,779
            |12/03/2026;1000;25,3;1;45,00;copy;0;1;1,779
            |31/02/2026;0;XX;1;1;;0;1;0
            |14/03/2026;1300;21;0;;x;1;1;1,500
            |## CostCategories
            |CostTypeID;Name
            |1;Service
            |## Costs
            |CostTitle;Date;Odo;CostTypeID;Notes;Cost;isTemplate
            |Oil;14/03/2026;1300;1;ok;37,50;0
            |Template;14/03/2026;1300;1;ok;60;1
            """
                .trimMargin()
        val m = Fuelio.parse("\uFEFF" + raw.replace("\n", "\r\n"))
        assertEquals(2, m.fills.size)
        assertEquals(1, m.duplicates)
        assertEquals(1, m.rejected.size)
        assertEquals(1, m.skippedTemplates)
        assertEquals("first; note\non two lines", m.fills.first().note)
        assertEquals(3150L, m.fills.last().cents)
        assertTrue(m.fills.last().missed)
        assertEquals(3750L, m.costs.single().cents)
        val b = m.applyTo(Book())
        assertEquals(b, m.applyTo(b, b.vehicles.single()))
        val exported = Fuelio.export(m.vehicle, b.summary(m.vehicle.id))
        val again = Fuelio.parse(exported)
        assertEquals(2, again.fills.size)
        assertEquals(1, again.costs.size)
        assertEquals("Service", again.costs.single().category)
        assertEquals("2026-03-12", again.fills.minOf { it.date })
    }

    @Test
    fun convertsUsUnits() {
        val import =
            Fuelio.parse(
                "## Log\nData,Odo (mi),Fuel (us gallons),Full,Price (optional)\n2026-01-01,100,10,1,39.00"
            )
        assertEquals(Units.US, import.vehicle.units)
        assertEquals(160.9344, import.fills.first().km, .0001)
        assertEquals(37.85411784, import.fills.first().liters, .0001)
    }

    @Test
    fun receiptHandlesDecimalCommaAndNoGuessing() {
        val r =
            ReceiptParser.parse(
                "Enilive\n21/10/2026\nGasolio\nLitri 32,48 L\nPrezzo 1,839 €/L\nTOTALE € 59,73"
            )
        assertEquals("2026-10-21", r.date)
        assertEquals("EUR", r.currency)
        assertEquals(32.48, r.quantity!!, .0001)
        assertEquals(1.839, r.price!!, .0001)
        assertEquals(59.73, r.total!!, .0001)
        assertEquals("Diesel", fuelKind(r.fuel!!))
        assertFalse(r.mismatch())
        assertTrue(r.copy(total = 65.0).mismatch())
        assertNull(ReceiptParser.parse("No amounts").total)
    }

    @Test
    fun odoIgnoresTripSpeedDateTimeAndRange() {
        val results =
            Odometer.candidates(
                "15:24\n120 km/h\nTRIP 342.8 km\nODO 135 642 km\nRange 110 km\n2025"
            )
        assertEquals(1, results.size)
        assertEquals(135642.0, results.single().value, 0.0)
        assertEquals("km", results.single().unit)
        assertEquals(65432.0, Odometer.candidates("065432 mi").first().value, 0.0)
        assertTrue(Odometer.candidates("TRIP A 732.1 km\n96 km/h\n12:32").isEmpty())
    }

    @Test
    fun elmResponsesAreParsedWithAndWithoutHeaders() {
        assertEquals(1726.0, Elm.value("010C\rSEARCHING...\r41 0C 1A F8\r>", 12)!!, .01)
        assertEquals(1726.0, Elm.value("7E8 04 41 0C 1A F8", 12)!!, .01)
        assertEquals(83.0, Elm.value("41057B", 5)!!, .01)
        assertEquals(50.2, Elm.value("41 2F 80", 0x2F)!!, .01)
        assertEquals(14.2, Elm.value("41 42 37 78", 0x42)!!, .01)
        assertEquals(12345.6, Elm.value("41 A6 00 01 E2 40", 0xA6)!!, .01)
        assertNull(Elm.value("NO DATA", 0x0C))
        assertNull(Elm.value("41a6ffffffff", 0xA6))
        assertEquals(setOf(1, 12, 32), Elm.supported("41 00 80 10 00 01", 0))
    }

    @Test
    fun dtcsNoDataIsDifferentFromEmpty() {
        assertNull(Elm.trouble("NO DATA"))
        assertEquals(emptyList<String>(), Elm.trouble("43 00"))
        assertEquals(listOf("P0301", "U0100"), Elm.trouble("43 02 03 01 C1 00"))
        assertEquals(
            listOf("P0301", "P0302", "P0303", "P0304"),
            Elm.trouble("0: 43 04 03 01 03 02\r1: 03 03 03 04"),
        )
        assertEquals(listOf("P0301"), Elm.trouble("43 03 01 00 00 00 00"))
    }

    @Test
    fun noWritesDuringAnElmSession() {
        val sent = mutableListOf<String>()
        val fake =
            object : ElmChannel {
                override fun connect() {}

                override fun query(command: String, timeoutMs: Long): String {
                    sent += command
                    return when (command) {
                        "0100" -> "41 00 00 18 00 00"
                        "010C" -> "41 0C 10 00"
                        "010D" -> "41 0D 23"
                        "03" -> "43 01 04 20"
                        else -> "OK"
                    }
                }

                override fun close() {}
            }
        val elm = ElmSession(fake)
        elm.initialize()
        assertEquals(listOf("P0420"), elm.dtcs)
        val p = elm.read()
        assertEquals(1024.0, p.rpm!!, 0.0)
        assertEquals(35.0, p.speed!!, 0.0)
        assertNull(p.odometer)
        assertTrue(
            sent.all { it.startsWith("AT") || it.startsWith("01") || it in setOf("03", "0900") }
        )
    }

    @Test
    fun localAdapterAddressesOnly() {
        assertEquals("192.168.0.10", privateAddress("192.168.0.10").hostAddress)
        for (addr in
            listOf("localhost", "8.8.8.8", "127.0.0.1", "10.0.0.256", "10.1")) assertThrows(
            IllegalArgumentException::class.java
        ) {
            privateAddress(addr)
        }
        assertEquals("https://example.org/pitstop/", serverAddress("https://example.org/pitstop"))
        for (url in
            listOf(
                "http://x.test",
                "https://u@x.test",
                "https://example.org?x=3",
                "https://x.test/#x",
            )) assertThrows(IllegalArgumentException::class.java) { serverAddress(url) }
    }

    @Test
    fun mergeTracksBothDirectionsAndDeletions() {
        val original = Book(vehicles = listOf(car), fills = listOf(f(100, 20)))
        val base = original.hashes()
        val phone = original.copy(fills = listOf(f(300, 20)))
        val remote =
            original.copy(
                costs =
                    listOf(
                        Cost(
                            car = car.id,
                            title = "Fuel cap",
                            category = "Service",
                            date = "2026-03-01",
                            cents = 600,
                        )
                    )
            )
        val out = merge(phone, remote, base, true)
        assertEquals(0, out.conflicts)
        assertEquals(1, out.deletions)
        assertEquals(phone.fills, out.combined.fills)
        assertEquals(remote.costs, out.combined.costs)
        assertEquals(out.combined, codec.decodeFromString<Book>(codec.encodeToString(out.combined)))
        val a = original.copy(vehicles = listOf(car.copy(name = "One")))
        val b = original.copy(vehicles = listOf(car.copy(name = "Two")))
        assertEquals(1, merge(a, b, base, true).conflicts)
        assertEquals(a, merge(a, b, base, true).combined)
        assertEquals(b, merge(a, b, base, false).combined)
        assertEquals(1, merge(Book(), remote, base, false).conflicts)
    }
}
