/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.ui.map

import android.app.Application
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.formater.PaceFormatter
import com.atrainingtracker.banalservice.sensor.formater.SpeedFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI and unit tests for background training zone bands, right-hand
 * secondary zone axis, scrubbing readout formatting, and padding alignment invariants
 * (TST-UI-184, TST-UI-2823.2, REQ-UI-230, REQ-UI-2823.2, ATT-1839).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class TelemetryMetricGraphZoneTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private var originalPrefs: Any? = null

    @Before
    fun setUp() {
        val mockPrefs = mockk<SharedPreferences>(relaxed = true)
        every { mockPrefs.getString(TrainingApplication.SP_UNITS, any()) } returns "METRIC"
        val field = TrainingApplication::class.java.getDeclaredField("cSharedPreferences")
        field.isAccessible = true
        originalPrefs = field.get(null)
        field.set(null, mockPrefs)
    }

    @After
    fun tearDown() {
        val field = TrainingApplication::class.java.getDeclaredField("cSharedPreferences")
        field.isAccessible = true
        field.set(null, originalPrefs)
    }

    @Test
    @Tst("TST-UI-184", "TST-UI-2823.2")
    fun testScrubbingReadout_includesZoneTag_forHeartRate() {
        val speedFormatter = SpeedFormatter()
        val paceFormatter = PaceFormatter()
        val thresholds = HeartRateZoneThresholds(z1Max = 120, z2Max = 140, z3Max = 160, z4Max = 180)

        assertEquals("165 bpm", TelemetryMetricUtils.formatValue(165.0, TelemetryMetricType.HEART_RATE, MyUnits.METRIC, speedFormatter, paceFormatter))
        assertEquals("110 bpm • Z1", TelemetryMetricUtils.formatValue(110.0, TelemetryMetricType.HEART_RATE, MyUnits.METRIC, speedFormatter, paceFormatter, hrZoneThresholds = thresholds))
        assertEquals("165 bpm • Z4", TelemetryMetricUtils.formatValue(165.0, TelemetryMetricType.HEART_RATE, MyUnits.METRIC, speedFormatter, paceFormatter, hrZoneThresholds = thresholds))
        assertEquals("188 bpm • Z5", TelemetryMetricUtils.formatValue(188.0, TelemetryMetricType.HEART_RATE, MyUnits.METRIC, speedFormatter, paceFormatter, hrZoneThresholds = thresholds))
    }

    @Test
    @Tst("TST-UI-184", "TST-UI-2823.2")
    fun testScrubbingReadout_includesZoneTag_forPower() {
        val speedFormatter = SpeedFormatter()
        val paceFormatter = PaceFormatter()
        val thresholds = PowerZoneThresholds(z1Max = 150, z2Max = 200, z3Max = 250, z4Max = 300, z5Max = 350, z6Max = 450)

        assertEquals("280 W", TelemetryMetricUtils.formatValue(280.0, TelemetryMetricType.POWER, MyUnits.METRIC, speedFormatter, paceFormatter))
        assertEquals("220 W • Z3", TelemetryMetricUtils.formatValue(220.0, TelemetryMetricType.POWER, MyUnits.METRIC, speedFormatter, paceFormatter, powerZoneThresholds = thresholds))
        assertEquals("280 W • Z4", TelemetryMetricUtils.formatValue(280.0, TelemetryMetricType.POWER, MyUnits.METRIC, speedFormatter, paceFormatter, powerZoneThresholds = thresholds))
        assertEquals("330 W • Z5", TelemetryMetricUtils.formatValue(330.0, TelemetryMetricType.POWER, MyUnits.METRIC, speedFormatter, paceFormatter, powerZoneThresholds = thresholds))
        assertEquals("400 W • Z6", TelemetryMetricUtils.formatValue(400.0, TelemetryMetricType.POWER, MyUnits.METRIC, speedFormatter, paceFormatter, powerZoneThresholds = thresholds))
        assertEquals("500 W • Z7", TelemetryMetricUtils.formatValue(500.0, TelemetryMetricType.POWER, MyUnits.METRIC, speedFormatter, paceFormatter, powerZoneThresholds = thresholds))
    }

    @Test
    @Tst("TST-UI-184", "TST-UI-2823.2")
    fun testSpeedAndPaceGraphs_noZoneTags() {
        val speedFormatter = SpeedFormatter()
        val paceFormatter = PaceFormatter()
        val hrThresholds = HeartRateZoneThresholds(120, 140, 160, 180)
        val powerThresholds = PowerZoneThresholds(150, 200, 250, 300, 350, 450)

        val speedResult = TelemetryMetricUtils.formatValue(25.0, TelemetryMetricType.SPEED, MyUnits.METRIC, speedFormatter, paceFormatter, hrZoneThresholds = hrThresholds, powerZoneThresholds = powerThresholds)
        assertFalse("Speed format must not contain zone indicator", speedResult.contains("• Z"))

        val paceResult = TelemetryMetricUtils.formatValue(5.0, TelemetryMetricType.PACE, MyUnits.METRIC, speedFormatter, paceFormatter, hrZoneThresholds = hrThresholds, powerZoneThresholds = powerThresholds)
        assertFalse("Pace format must not contain zone indicator", paceResult.contains("• Z"))
    }

    @Test
    @Tst("TST-UI-184", "TST-UI-2823.2")
    fun testHeartRatePowerSpeedPace_composeZoneBandsAndMatchElevationPadding() {
        val hrThresholds = HeartRateZoneThresholds(120, 140, 160, 180)
        val powerThresholds = PowerZoneThresholds(150, 200, 250, 300, 350, 450)

        assertEquals(5, TelemetryZoneMath.calculateHeartRateZoneBands(hrThresholds, 100.0, 190.0).size)
        assertEquals(7, TelemetryZoneMath.calculatePowerZoneBands(powerThresholds, 100.0, 500.0).size)
        assertEquals(listOf(120.0, 140.0, 160.0, 180.0), TelemetryZoneMath.calculateThresholdDashes(120, 140, 160, 180, 100.0, 190.0))
        assertEquals(0.10f, TelemetryZoneMath.ZONE_BAND_ALPHA, 0.001f)

        val points = (0..8).map { i ->
            PathPoint(
                distance = i * 200.0,
                latLng = LatLng(48.10 + i * 0.001, 11.50),
                altitude = 500.0 + i * 10.0,
                timeSec = i * 30L,
                speedMps = 4.5 + i * 0.2,
                hr = 115 + i * 9,
                power = 160 + i * 40
            )
        }

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface(color = Color.White) {
                    Column {
                        ElevationProfile(
                            pathPoints = points,
                            currentDistance = 800.0,
                            showZoomControls = true,
                            hrZoneThresholds = hrThresholds,
                            powerZoneThresholds = powerThresholds
                        )
                        TelemetryMetricGraph(
                            pathPoints = points,
                            metricType = TelemetryMetricType.HEART_RATE,
                            currentDistance = 800.0,
                            onDistanceSelected = {},
                            hrZoneThresholds = hrThresholds
                        )
                        TelemetryMetricGraph(
                            pathPoints = points,
                            metricType = TelemetryMetricType.POWER,
                            currentDistance = 800.0,
                            onDistanceSelected = {},
                            powerZoneThresholds = powerThresholds
                        )
                        TelemetryMetricGraph(
                            pathPoints = points,
                            metricType = TelemetryMetricType.SPEED,
                            currentDistance = 800.0,
                            onDistanceSelected = {},
                            hrZoneThresholds = hrThresholds,
                            powerZoneThresholds = powerThresholds
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val elevContainer = composeTestRule.onNodeWithTag("elevation_profile_canvas_container")
        val hrCanvas = composeTestRule.onNodeWithTag("telemetry_chart_canvas_HEART_RATE")
        val pwrCanvas = composeTestRule.onNodeWithTag("telemetry_chart_canvas_POWER")
        val spdCanvas = composeTestRule.onNodeWithTag("telemetry_chart_canvas_SPEED")
        elevContainer.assertIsDisplayed()
        hrCanvas.assertIsDisplayed()
        pwrCanvas.assertIsDisplayed()
        spdCanvas.assertIsDisplayed()

        val elevBounds = elevContainer.getUnclippedBoundsInRoot()
        val hrBounds = hrCanvas.getUnclippedBoundsInRoot()
        val pwrBounds = pwrCanvas.getUnclippedBoundsInRoot()
        val spdBounds = spdCanvas.getUnclippedBoundsInRoot()
        assertEquals(elevBounds.left.value, hrBounds.left.value, 1.0f)
        assertEquals(elevBounds.right.value, hrBounds.right.value, 1.0f)
        assertEquals((elevBounds.right - elevBounds.left).value, (hrBounds.right - hrBounds.left).value, 1.0f)
        assertEquals((hrBounds.right - hrBounds.left).value, (pwrBounds.right - pwrBounds.left).value, 1.0f)
        assertEquals((hrBounds.right - hrBounds.left).value, (spdBounds.right - spdBounds.left).value, 1.0f)

        val elevMap = elevContainer.captureToImage().toPixelMap()
        val startPadPx = with(composeTestRule.density) { 50f * density }.toInt()
        var firstElevFillX = -1
        for (x in 0 until elevMap.width) {
            for (y in 0 until elevMap.height) {
                val p = elevMap[x, y]
                if (p.red > p.blue + 0.15f && p.green >= p.blue) {
                    firstElevFillX = x
                    break
                }
            }
            if (firstElevFillX >= 0) break
        }
        assertTrue(
            "ElevationProfile curve fill must align to 50dp start padding ($startPadPx px, got $firstElevFillX px)",
            firstElevFillX in (startPadPx - 4)..(startPadPx + 12)
        )

        val hrImg = hrCanvas.captureToImage()
        assertTrue(hrImg.width > 0 && hrImg.height > 0)
        composeTestRule.onNodeWithText("151 bpm • Z3").assertIsDisplayed()
        composeTestRule.onNodeWithText("320 W • Z5").assertIsDisplayed()
    }
}
