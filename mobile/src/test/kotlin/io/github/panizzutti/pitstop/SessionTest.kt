package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.obd.*
import java.net.*
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Assert.*
import org.junit.Test

class SessionTest {
    @Test
    fun serialGattProfilesRequireTheEntireServiceUuid() {
        fun id(s: String) = java.util.UUID.fromString(s)
        val fff = serialProfile(id("0000fff0-0000-1000-8000-00805f9b34fb"))
        assertEquals(id("0000fff1-0000-1000-8000-00805f9b34fb"), fff?.first)
        assertEquals(id("0000fff2-0000-1000-8000-00805f9b34fb"), fff?.second)
        assertNull(serialProfile(id("0000fff0-1234-1000-8000-00805f9b34fb")))
        assertNull(serialProfile(id("0000180f-0000-1000-8000-00805f9b34fb")))
    }

    @Test
    fun realTcpStreamCanFragmentElmFramesAndTimeout() {
        val loopback = InetAddress.getLoopbackAddress()
        ServerSocket(0, 1, loopback).use { server ->
            val responder = FutureTask {
                val commands = mutableListOf<String>()
                server.soTimeout = 5000
                server.accept().use { socket ->
                    socket.soTimeout = 3000
                    socket.tcpNoDelay = true
                    val input = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
                    val output = socket.getOutputStream()
                    while (true) {
                        val cmd = input.readLine() ?: break
                        commands.add(cmd)
                        val reply =
                            when (cmd) {
                                "ATZ" -> "ELM327 v1.5"
                                "0100" -> "SEARCHING...\r41 00 00 18 00 00"
                                "03" -> "43 01 04 20"
                                "010C" -> "41 0C 10 00"
                                "010D" -> "41 0D 23"
                                "0105" -> continue
                                else -> "OK"
                            }
                        for (piece in (reply + "\r>").chunked(3)) {
                            output.write(piece.toByteArray(Charsets.US_ASCII))
                            output.flush()
                        }
                    }
                }
                commands
            }
            thread(isDaemon = true) { responder.run() }
            val wire =
                object : FramedElm() {
                    val socket = Socket()

                    override fun connect() {
                        socket.connect(InetSocketAddress(loopback, server.localPort), 2000)
                        readStream(socket.getInputStream())
                    }

                    override fun send(bytes: ByteArray) {
                        socket.getOutputStream().write(bytes)
                    }

                    override fun release() {
                        socket.close()
                    }
                }
            wire.use {
                val elm = ElmSession(it)
                elm.initialize()
                assertEquals(listOf("P0420"), elm.dtcs)
                val point = elm.read()
                assertEquals(1024.0, point.rpm!!, 0.0)
                assertEquals(35.0, point.speed!!, 0.0)
                assertThrows(SocketTimeoutException::class.java) { it.query("0105", 200) }
            }
            val commands = responder.get(3, TimeUnit.SECONDS)
            assertTrue(commands.containsAll(listOf("ATSP0", "0100", "010C", "010D", "03")))
            assertTrue(
                commands.all {
                    it.startsWith("AT") || it.startsWith("01") || it in setOf("03", "0900")
                }
            )
        }
    }

    @Test
    fun numberWithoutOdometerEvidenceNeedsReview() {
        for (text in listOf("89005", "555555", "Order 887766", "12.05.2024")) {
            assertFalse(text, Odometer.reliable(Odometer.candidates(text)))
        }
        assertTrue(Odometer.possible("89005", Odometer.candidates("89005")))
        assertFalse(Odometer.possible("Order 887766", Odometer.candidates("Order 887766")))
        assertTrue(Odometer.reliable(Odometer.candidates("ODO 89050 km\nTRIP 113.8 km")))
        assertFalse(Odometer.reliable(Odometer.candidates("ODO 89050 km\n54321 km")))
    }

    @Test
    fun csvKeepsMixedFuelAndNonVolumeUnits() {
        val car = Vehicle("v", "Hybrid", units = Units.US)
        val rows =
            listOf("HVO", "Diesel", "CNG", "EV").mapIndexed { i, name ->
                Fill(
                    car = car.id,
                    date = "2026-03-20",
                    km = 80000.0,
                    liters = 20.0,
                    cents = 4000,
                    fuel = name,
                    pricePerLiter = 2.0,
                    measure = listOf("L", "L", "kg", "kWh")[i],
                    stationId = listOf("8901", "local-12", "osm-n234", "fr-33")[i],
                )
            }
        val csv = Fuelio.export(car, Book(vehicles = listOf(car), fills = rows).summary(car.id))
        val parsed = Fuelio.parse(csv)
        assertEquals(0, parsed.duplicates)
        assertEquals(4, parsed.fills.size)
        for (r in rows) {
            val result = parsed.fills.single { it.fuel == r.fuel }
            assertEquals(r.measure, result.measure)
            assertEquals(r.liters, result.liters, 0.00001)
            assertEquals(2.0, result.price!!, 0.00001)
            assertEquals(r.stationId, result.stationId)
        }
    }
}
