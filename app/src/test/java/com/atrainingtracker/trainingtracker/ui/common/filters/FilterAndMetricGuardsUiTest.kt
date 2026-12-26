/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see https://www.gnu.org/licenses/gpl-3.0
 */

package com.atrainingtracker.trainingtracker.ui.common.filters

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.CardioPowerDynamicsRecord
import com.atrainingtracker.trainingtracker.segments.SegmentsRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.components.WPrimeBatteryGaugeBar
import com.atrainingtracker.trainingtracker.ui.components.computeWPrimeCapsuleGeometry
import com.atrainingtracker.trainingtracker.ui.components.strava.StravaActivitySection
import com.atrainingtracker.trainingtracker.ui.components.workoutdetails.CardioPowerDynamicsRow
import com.atrainingtracker.trainingtracker.ui.components.workoutdetails.WorkoutDetailsData
import com.atrainingtracker.trainingtracker.ui.components.workoutdetails.safeRoundToIntOrNull
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.tracking.WPrimeBatteryState
import com.atrainingtracker.trainingtracker.ui.tracking.WPrimeWarningLevel
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import kotlinx.coroutines.CancellationException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI & unit tests for G-09a fixes across [NumericIntervalFilterSection],
 * [FilterFormattingUtils], [CardioPowerDynamicsRow], [WPrimeBatteryGaugeBar], and
 * [StravaActivitySection] (REQ-UI-2816.3 / TST-UI-2816.3 / ATT-10260).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class FilterAndMetricGuardsUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setUp() {
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getUnit() } returns MyUnits.METRIC
        every { TrainingApplication.getAppContext() } returns null
    }

    @After
    fun tearDown() {
        unmockkStatic(TrainingApplication::class)
        unmockkObject(SegmentsRepository)
    }

    @Test
    @Tst("TST-UI-2816.3")
    fun parseNonNegativeLocalizedDecimal_acceptsCommaAndDotAndRejectsNegativeOrNonFinite() {
        assertEquals(12.5, parseNonNegativeLocalizedDecimal("12,5")!!, 1e-6)
        assertEquals(12.5, parseNonNegativeLocalizedDecimal("12.5")!!, 1e-6)
        assertEquals(0.75, parseNonNegativeLocalizedDecimal(" 0,75 ")!!, 1e-6)
        assertEquals(1.0, parseNonNegativeLocalizedDecimal("1,")!!, 1e-6)
        assertEquals(0.0, parseNonNegativeLocalizedDecimal("0")!!, 1e-6)
        assertNull(parseNonNegativeLocalizedDecimal("-5"))
        assertNull(parseNonNegativeLocalizedDecimal("-0,1"))
        assertNull(parseNonNegativeLocalizedDecimal("NaN"))
        assertNull(parseNonNegativeLocalizedDecimal("Infinity"))
        assertNull(parseNonNegativeLocalizedDecimal(""))
    }

    @Test
    @Tst("TST-UI-2816.3")
    fun numericIntervalFilterSection_commaDecimalInput_parsesAndPreservesRawTextBuffer() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var minMeters by mutableStateOf<Double?>(null)
        var maxMeters by mutableStateOf<Double?>(null)
        var minText by mutableStateOf("")
        var maxText by mutableStateOf("")

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Surface {
                    NumericIntervalFilterSection(
                        title = "Distance",
                        unit = "km",
                        presets = emptyList(),
                        minMeters = minMeters,
                        maxMeters = maxMeters,
                        minText = minText,
                        maxText = maxText,
                        multiplier = 1000.0,
                        onBoundsChange = { newMin, newMax, newMinT, newMaxT ->
                            minMeters = newMin
                            maxMeters = newMax
                            minText = newMinT
                            maxText = newMaxT
                        },
                        formatInputValue = FilterFormattingUtils::formatDistanceInputValue
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val minLabel = "${context.getString(R.string.filter_min_label)} (km)"
        composeTestRule.onNodeWithText(minLabel).performTextInput("12,5")
        composeTestRule.waitForIdle()

        assertEquals("12,5", minText)
        assertEquals(12500.0, minMeters!!, 1e-4)
    }

    @Test
    @Tst("TST-UI-2816.3")
    fun filterFormattingUtils_nonFiniteAndNonPositiveMultiplierGuardAndReactiveUnitRead() {
        assertEquals("", FilterFormattingUtils.formatDistanceValue(Double.NaN, 1000.0))
        assertEquals("", FilterFormattingUtils.formatDistanceValue(Double.POSITIVE_INFINITY, 1000.0))
        assertEquals("", FilterFormattingUtils.formatDistanceValue(1000.0, 0.0))
        assertEquals("", FilterFormattingUtils.formatDistanceValue(1000.0, -5.0))
        assertEquals("", FilterFormattingUtils.formatElevationValue(Double.NaN, 1.0))
        assertEquals("", FilterFormattingUtils.formatElevationValue(Double.NEGATIVE_INFINITY, 1.0))
        assertEquals("", FilterFormattingUtils.formatElevationValue(500.0, 0.0))
        assertEquals("", FilterFormattingUtils.formatDistanceFilterString(Double.NaN, Double.POSITIVE_INFINITY, false))
        assertEquals("", FilterFormattingUtils.formatElevationFilterString(Double.NaN, null, true))

        // Reactive unit switch without unkeyed remember {} staleness
        var unitState = MyUnits.METRIC
        every { TrainingApplication.getUnit() } answers { unitState }
        var recomposeTick by mutableIntStateOf(0)
        var observedImperial = false

        composeTestRule.setContent {
            @Suppress("UNUSED_VARIABLE")
            val tick = recomposeTick
            observedImperial = FilterFormattingUtils.rememberIsImperialUnits()
        }
        composeTestRule.waitForIdle()
        assertFalse(observedImperial)

        unitState = MyUnits.IMPERIAL
        recomposeTick++
        composeTestRule.waitForIdle()
        assertTrue("rememberIsImperialUnits must reflect runtime unit switch", observedImperial)
    }

    @Test
    @Tst("TST-UI-2816.3")
    fun cardioPowerDynamicsRow_nonFiniteValues_renderPlaceholdersWithoutCrash() {
        assertNull(Double.NaN.safeRoundToIntOrNull())
        assertNull(Double.POSITIVE_INFINITY.safeRoundToIntOrNull())
        assertEquals(165, 165.4.safeRoundToIntOrNull())

        val brokenRecord = CardioPowerDynamicsRecord(
            workoutId = 1L,
            tauStart = Double.NaN,
            hr0Start = 90.0,
            kStart = 0.0,
            hr200Start = Double.POSITIVE_INFINITY,
            r2Start = Double.NaN,
            rmseStart = 2.0,
            tauEnd = Double.NaN,
            hr200End = Double.NaN,
            deltaHr200 = Double.NaN,
            deltaTau = Double.NEGATIVE_INFINITY
        )
        val details = WorkoutDetailsData(
            totalDistance = 10000.0,
            maxDisplacement = 5000.0,
            activeTimeSec = 1800,
            totalTimeSec = 1800,
            avgSpeedMps = 5.5,
            bSportType = BSportType.BIKE,
            ascentMeters = 200,
            descentMeters = 200,
            cardioPowerDynamics = brokenRecord
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Surface {
                    CardioPowerDynamicsRow(data = details)
                }
            }
        }
        composeTestRule.waitForIdle()

        assertTrue(composeTestRule.onAllNodesWithText("--").fetchSemanticsNodes().size >= 2)
    }

    @Test
    @Tst("TST-UI-2816.3")
    fun wPrimeBatteryGaugeBar_narrowAndZeroWidths_clampGeometryAndRenderCleanly() {
        val zeroGeom = computeWPrimeCapsuleGeometry(0f, 14f, 4f, 6f, 2f, 2f, 3f, 0.7f)
        assertFalse(zeroGeom.canDrawCapsule)
        assertFalse(zeroGeom.canDrawNipple)
        assertTrue(zeroGeom.capsuleWidth >= 0f && zeroGeom.capsuleHeight >= 0f)

        val tinyGeom = computeWPrimeCapsuleGeometry(2f, 14f, 4f, 6f, 2f, 2f, 3f, Float.NaN)
        assertFalse(tinyGeom.canDrawCapsule)
        assertFalse(tinyGeom.canDrawNipple)
        assertEquals(0f, tinyGeom.fillWidth, 1e-6f)

        val activeState = WPrimeBatteryState(
            remainingKj = 16.0,
            totalKj = 20.0,
            percentage = 80,
            batteryFraction = 0.8f,
            warningLevel = WPrimeWarningLevel.NORMAL,
            batteryColor = TTColor.Zone1,
            isWarning = false,
            isStale = false,
            timestampMs = 1_000L
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = true, setWindowColors = false) {
                Surface {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Box(modifier = Modifier.width(0.dp)) {
                            WPrimeBatteryGaugeBar(state = activeState, showBadge = false)
                        }
                        Box(modifier = Modifier.width(2.dp)) {
                            WPrimeBatteryGaugeBar(state = activeState, showBadge = false)
                        }
                        Box(modifier = Modifier.width(220.dp)) {
                            WPrimeBatteryGaugeBar(state = activeState, showBadge = true)
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("80%").assertIsDisplayed()

        GoldenScreenshotOutput.saveBitmapPng(
            bitmap = composeTestRule.onRoot().captureToImage().asAndroidBitmap(),
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-10260_wprime_gauge_amoled.png"
        )
    }

    @Test
    @Tst("TST-UI-2816.3")
    fun stravaActivitySection_propagatesCancellationAndReactsToUnitSwitch() {
        val mockRepo = mockk<SegmentsRepository>()
        mockkObject(SegmentsRepository)
        every { SegmentsRepository.getInstance(any()) } returns mockRepo
        coEvery { mockRepo.getAllSegmentSummaries() } throws CancellationException("cancelled")

        var unitState = MyUnits.METRIC
        every { TrainingApplication.getUnit() } answers { unitState }
        var recomposeTick by mutableIntStateOf(0)

        // Activity with 1 mile effort (PR #1) + 5k effort (not PR): metric hides mile in collapsed view, imperial includes it
        val json = """
            {
              "id": 999,
              "segment_efforts": [],
              "best_efforts": [
                { "name": "1 mile", "distance": 1609, "elapsed_time": 360, "pr_rank": 1 },
                { "name": "5k", "distance": 5000, "elapsed_time": 1200 },
                { "name": "10k", "distance": 10000, "elapsed_time": 2500 }
              ]
            }
        """.trimIndent()

        composeTestRule.setContent {
            val padDp = recomposeTick.dp
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Surface {
                    StravaActivitySection(
                        rawActivityJson = json,
                        modifier = Modifier.padding(padDp)
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        // In metric mode, "1 mile" is excluded from collapsed highlights
        assertEquals(0, composeTestRule.onAllNodesWithText("1 mile").fetchSemanticsNodes().size)

        // Switching to imperial must reactively display the "1 mile" PR without stale remember {} cache
        unitState = MyUnits.IMPERIAL
        recomposeTick++
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("1 mile").assertIsDisplayed()
    }
}
