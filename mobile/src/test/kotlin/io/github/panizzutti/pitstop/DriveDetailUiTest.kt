package io.github.panizzutti.pitstop

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.i18n.Language
import io.github.panizzutti.pitstop.obd.Link
import io.github.panizzutti.pitstop.obd.LinkPhase
import io.github.panizzutti.pitstop.stops.GpsStatus
import io.github.panizzutti.pitstop.ui.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "en-rGB-w392dp-h824dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DriveDetailUiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val t = 1_773_993_600_000L
    private val car = Vehicle("grandland", "Grandland", seedL100 = 6.0)
    private val other = Vehicle("other", "Other")

    private fun start(vararg drives: Drive): GarageUi {
        ui.waitUntil(20_000) {
            ui.onAllNodesWithText("Explore demo").fetchSemanticsNodes().isNotEmpty()
        }
        val u = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        ui.runOnIdle { u.language(Language.IT) }
        runBlocking {
            u.app.store.edit { Book(vehicles = listOf(car, other), drives = drives.toList()) }
        }
        ui.runOnIdle { u.select(car.id) }
        ui.waitUntil(8_000) {
            ui.waitForIdle()
            u.car?.id == car.id
        }
        return u
    }

    private fun waitFor(text: String) {
        ui.waitUntil(15_000) {
            ui.waitForIdle()
            ui.onAllNodesWithText(text, ignoreCase = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun gpsReplaySpeedMatchesTheIntervalUnderTheCursor() {
        val gps =
            Drive(
                car = car.id,
                source = "GPS",
                samples =
                    listOf(
                        Reading(t, motion = Motion(0.0)),
                        Reading(t + 15_000, motion = Motion(.25)), // 60 km/h
                        Reading(t + 30_000, motion = Motion(.75)), // 120 km/h
                    ),
            )
        val u = start(gps)
        ui.runOnIdle { u.go(Page.REPLAY, gps.id) }
        waitFor(u.t(R.string.j_gps_speed))
        fun seek(at: Float) {
            ui.onNode(
                    SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress),
                    useUnmergedTree = true,
                )
                .performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(at)) }
            ui.waitForIdle()
        }
        seek(.75f)
        ui.onNodeWithText("00:22 / 00:30").assertExists()
        ui.onNodeWithText("120 km/h").assertExists()
        seek(.25f)
        ui.onNodeWithText("60 km/h").assertExists()
    }

    @Test
    fun savedFilterDetailUsesTheLastActualDpfReadingAfterAConnectionDrop() {
        val captured = FilterReading(sootG = 12.5, pressureMbar = 32.0, sinceKm = 175.0)
        val trip =
            Drive(
                car = car.id,
                source = "WIFI",
                samples =
                    listOf(
                        Reading(t, speed = 80.0, filter = captured),
                        Reading(t + 15_000, speed = 78.0, filter = captured),
                        Reading(
                            t + 90_000,
                            speed = 40.0,
                        ), // the auxiliary sensor stopped before the trip
                    ),
            )
        val u = start(trip)
        ui.runOnIdle { u.go(Page.FILTER, trip.id) }
        waitFor(u.t(R.string.ps_saved))
        ui.onNodeWithText(u.t(R.string.ps_no_filter_values_in_this_reading_check))
            .assertDoesNotExist()
        ui.onNodeWithText(u.t.num(12.5, 2)).assertExists()
        assertTrue(
            ui.onAllNodesWithText(u.t.time(t + 15_000), substring = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        )
    }

    @Test
    fun switchingVehicleDoesNotLeakLiveGpsOrObdMeasurements() {
        val u = start()
        ui.runOnIdle {
            val current =
                Reading(System.currentTimeMillis(), rpm = 2345.0, speed = 90.0, rate = 3.6)
            u.app.link.value = Link(LinkPhase.READING, car.id, null, current, "a")
            u.app.gps.value =
                GpsStatus(car.id, 12.0, fix = true, lastFix = current.at, speed = 83.0)
            u.select(other.id)
        }
        ui.waitUntil(8_000) {
            ui.waitForIdle()
            u.car?.id == other.id && u.link.car == car.id && u.gps.car == car.id
        }
        ui.onNodeWithText(u.t(R.string.ps_recording_another_vehicle)).assertExists()
        ui.onNodeWithText("2345").assertDoesNotExist()
        ui.onNodeWithText("83").assertDoesNotExist()
        ui.onNodeWithContentDescription(u.t(R.string.j_mark)).assertDoesNotExist()
    }

    private fun dualTankGarage(): GarageUi {
        val u = start()
        fun line(tank: Int, date: String, km: Double) =
            Fill(
                car = car.id,
                date = date,
                km = km,
                liters = 30.0,
                tank = tank,
                fuel = if (tank == 1) "Diesel" else "HVO",
            )
        val fills =
            listOf(
                line(2, "2026-03-19", 20000.0),
                line(1, "2026-03-20", 20100.0),
                line(2, "2026-03-21", 20500.0),
                line(1, "2026-03-22", 20600.0),
            )
        runBlocking { u.app.store.edit { it.copy(fills = fills) } }
        u.app.settings.edit().putInt("ratio." + car.id + ".2", 77).commit()
        ui.waitUntil(8_000) {
            ui.waitForIdle()
            u.book.fills.size == 4
        }
        return u
    }

    @Test
    fun hvoLabShouldUseTheTankSelectedInTheBlendCalculator() {
        val u = dualTankGarage()
        ui.runOnIdle { u.go(Page.BLEND, "2") }
        waitFor("HVO  77%")
        ui.onNodeWithText(u.t(R.string.j_lab)).performSemanticsAction(SemanticsActions.OnClick)
        waitFor(u.t(R.string.j_hvo_how))
        ui.onNodeWithText("100%").assertExists()
    }

    @Test
    fun blendCalculatorShouldUseTheTankSelectedInHvoLab() {
        val u = dualTankGarage()
        ui.runOnIdle { u.go(Page.JOURNEYS, "hvo") }
        waitFor(u.t(R.string.j_hvo_how))
        ui.onNodeWithText(u.t(R.string.ps_tank_2) + "2").performClick()
        waitFor("100%")
        val calculator = u.t(R.string.ps_hvo_diesel)
        ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(calculator))
        ui.onNodeWithText(calculator).performSemanticsAction(SemanticsActions.OnClick)
        waitFor(u.t(R.string.j_lab_link))
        ui.onNodeWithText("HVO  77%").assertExists()
    }
}
