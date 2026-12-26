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

package com.atrainingtracker.trainingtracker.ui.map

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.TelemetryGraphColor
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Direct behavioral JVM & Robolectric Compose UI tests for [TelemetryOverlayComponents]
 * (`REQ-UI-2821.3`, `TST-UI-2821.3`, `ATT-10238`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
class TelemetryOverlayComponentsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val origin = LatLng(48.52, 9.05)

    @Test
    @Tst("TST-UI-2821.3")
    fun overlayStrokeColorAndValueResolution_respectUnitsThemesAndNonFiniteGuards() {
        // Default palette cycles through canonical Zone2/Zone4/Zone5/Zone3
        assertEquals(TTColor.Zone2, overlayStrokeColor(0, avoidZoneColors = false))
        assertEquals(TTColor.Zone4, overlayStrokeColor(1, avoidZoneColors = false))
        assertEquals(TTColor.Zone5, overlayStrokeColor(2, avoidZoneColors = false))
        assertEquals(TTColor.Zone3, overlayStrokeColor(3, avoidZoneColors = false))
        assertEquals(TTColor.Zone2, overlayStrokeColor(4, avoidZoneColors = false))

        // Zone-orthogonal palette adapts to Light/Dark surface
        assertEquals(TelemetryGraphColor.CYAN.lightColor, overlayStrokeColor(0, isDarkSurface = false, avoidZoneColors = true))
        assertEquals(TelemetryGraphColor.CYAN.darkColor, overlayStrokeColor(0, isDarkSurface = true, avoidZoneColors = true))
        assertNotEquals(
            overlayStrokeColor(2, isDarkSurface = false, avoidZoneColors = true),
            overlayStrokeColor(2, isDarkSurface = true, avoidZoneColors = true)
        )

        // Chart value resolution
        assertNull(resolveOverlayValueForChart(Double.NaN, TelemetryMetricType.SPEED, MyUnits.METRIC))
        assertNull(resolveOverlayValueForChart(Double.POSITIVE_INFINITY, TelemetryMetricType.POWER, MyUnits.METRIC))
        assertEquals(36.0, resolveOverlayValueForChart(10.0, TelemetryMetricType.SPEED, MyUnits.METRIC)!!, 0.01)
        assertNull(resolveOverlayValueForChart(0.1, TelemetryMetricType.PACE, MyUnits.METRIC)) // standstill
        assertEquals(5.0, resolveOverlayValueForChart(1000.0 / 300.0, TelemetryMetricType.PACE, MyUnits.METRIC)!!, 0.01)
        assertEquals(32.0, resolveOverlayValueForChart(0.0, TelemetryMetricType.TEMPERATURE, MyUnits.IMPERIAL)!!, 0.01)
        assertEquals(152.0, resolveOverlayValueForChart(152.0, TelemetryMetricType.HEART_RATE, MyUnits.METRIC)!!, 1e-6)
    }

    @Test
    @Tst("TST-UI-2821.3")
    fun formatOverlayScalarAndHeader_formatsMetricsLocalesAndPrimaryValues() {
        assertEquals("--", formatOverlayScalarWithUnit(Double.NaN, TelemetryMetricType.HEART_RATE, MyUnits.METRIC))
        assertEquals("152 bpm", formatOverlayScalarWithUnit(151.6, TelemetryMetricType.HEART_RATE, MyUnits.METRIC))
        assertEquals("245 W", formatOverlayScalarWithUnit(245.2, TelemetryMetricType.POWER, MyUnits.METRIC))
        assertEquals("88 rpm", formatOverlayScalarWithUnit(88.4, TelemetryMetricType.CADENCE, MyUnits.METRIC))
        assertEquals("5:00 min/km", formatOverlayScalarWithUnit(1000.0 / 300.0, TelemetryMetricType.PACE, MyUnits.METRIC))
        assertEquals("4,5%", formatOverlayScalarWithUnit(4.5, TelemetryMetricType.SLOPE, MyUnits.METRIC, locale = Locale.GERMANY))
        assertEquals("18.4 kJ", formatOverlayScalarWithUnit(18.4, TelemetryMetricType.W_PRIME_BAL, MyUnits.METRIC, locale = Locale.US))
        assertEquals("0.72", formatOverlayScalarWithUnit(0.723, TelemetryMetricType.HRV_DFA_A1, MyUnits.METRIC, locale = Locale.US))
        assertEquals("42.5 ms", formatOverlayScalarWithUnit(42.5, TelemetryMetricType.HRV_RMSSD, MyUnits.METRIC, locale = Locale.US))
        assertEquals("245 ms", formatOverlayScalarWithUnit(245.0, TelemetryMetricType.GROUND_CONTACT_TIME, MyUnits.METRIC))
        assertEquals("32.0 °F", formatOverlayScalarWithUnit(0.0, TelemetryMetricType.TEMPERATURE, MyUnits.IMPERIAL, locale = Locale.US))

        val hrThresholds = HeartRateZoneThresholds(130, 145, 160, 175)
        val pwrThresholds = PowerZoneThresholds(150, 200, 250, 300, 350, 450)
        val pt = PathPoint(distance = 500.0, latLng = origin, timeSec = 120L, hr = 152, power = 280, cadence = 92, slope = 3.2)

        assertEquals(
            "152 bpm • Z3",
            formatPrimaryActiveValueText(pt, TelemetryMetricType.HEART_RATE, hrThresholds, pwrThresholds)
        )
        assertEquals(
            "280 W • Z4",
            formatPrimaryActiveValueText(pt, TelemetryMetricType.POWER, hrThresholds, pwrThresholds)
        )
        assertEquals("92 rpm", formatPrimaryActiveValueText(pt, TelemetryMetricType.CADENCE, null, null))
        assertNull(formatPrimaryActiveValueText(null, TelemetryMetricType.HEART_RATE, hrThresholds, null))

        val overlay = listOf(
            TelemetrySourceSeries(
                metricType = TelemetryMetricType.HEART_RATE,
                sourceName = "Polar Verity",
                columnName = "hr_verity",
                points = listOf(TelemetrySourcePoint(500.0, 120L, 149.0)),
                meanValue = 149.0
            )
        )
        val header = formatTelemetryHeaderWithOverlays(
            baseHeading = "Heart Rate",
            activePrimaryText = "152 bpm • Z3",
            metricType = TelemetryMetricType.HEART_RATE,
            activeOverlays = overlay,
            overlayScrubTarget = 500.0,
            isTimeDomain = false
        )
        assertEquals("Heart Rate: 152 bpm • Z3 • Polar Verity: 149 bpm", header)
        assertEquals(
            "Heart Rate",
            formatTelemetryHeaderWithOverlays("Heart Rate", null, TelemetryMetricType.HEART_RATE, emptyList(), null, false)
        )
    }

    @Test
    @Tst("TST-UI-2821.3")
    fun singleSourceAndScrubTargetHelpers_resolvePaceFallbackAndTracklessDomains() {
        val singleSeries = listOf(
            TelemetrySourceSeries(TelemetryMetricType.HEART_RATE, "Polar H10", "hr_h10", emptyList(), 150.0)
        )
        val multiSeries = singleSeries + TelemetrySourceSeries(
            TelemetryMetricType.HEART_RATE, "Verity Sense", "hr_verity", emptyList(), 148.0
        )

        assertNull(
            resolveSingleSourceNameForMetric(
                TelemetryMetricType.HEART_RATE,
                mapOf(TelemetryMetricType.HEART_RATE to "Polar H10"),
                multiSeries
            )
        )
        assertEquals(
            "Polar H10",
            resolveSingleSourceNameForMetric(TelemetryMetricType.HEART_RATE, emptyMap(), singleSeries)
        )
        assertEquals(
            "ATT Fused",
            resolveSingleSourceNameForMetric(
                TelemetryMetricType.PACE,
                mapOf(TelemetryMetricType.SPEED to "ATT Fused"),
                emptyList()
            )
        )
        assertNull(
            resolveSingleSourceNameForMetric(
                TelemetryMetricType.HEART_RATE,
                mapOf(TelemetryMetricType.HEART_RATE to "   "),
                emptyList()
            )
        )

        val pts = listOf(
            PathPoint(distance = 0.0, latLng = origin, timeSec = 0L),
            PathPoint(distance = 500.0, latLng = origin, timeSec = 150L),
            PathPoint(distance = 1000.0, latLng = origin, timeSec = 310L)
        )
        assertNull(resolveOverlayScrubTarget(pts, null, isTimeDomain = false, isTrackless = false))
        assertEquals(500.0, resolveOverlayScrubTarget(pts, 500.0, isTimeDomain = false, isTrackless = false)!!, 1e-6)
        assertEquals(150.0, resolveOverlayScrubTarget(pts, 500.0, isTimeDomain = true, isTrackless = false)!!, 1e-6)
        assertEquals(240.0, resolveOverlayScrubTarget(pts, 240.0, isTimeDomain = true, isTrackless = true)!!, 1e-6)
    }

    @Test
    @Tst("TST-UI-2821.3")
    fun overlayControlsAndHeaderRow_renderSingleSourcePillAndToggleDropdownLayers() {
        val overlays = listOf(
            TelemetrySourceSeries(
                metricType = TelemetryMetricType.HEART_RATE,
                sourceName = "Polar H10",
                columnName = "hr_h10",
                points = listOf(TelemetrySourcePoint(0.0, 0L, 154.0)),
                meanValue = 154.0
            ),
            TelemetrySourceSeries(
                metricType = TelemetryMetricType.HEART_RATE,
                sourceName = "Verity Sense",
                columnName = "hr_verity",
                points = listOf(TelemetrySourcePoint(0.0, 0L, 148.0)),
                meanValue = 148.0
            )
        )
        val toggledIds = mutableListOf<String>()

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Column {
                    ChartHeaderRow(
                        title = "Heart Rate",
                        isLandscape = false,
                        hasTrailingActions = true,
                        rowTestTag = "header_row_test",
                        titleTestTag = "header_title_test",
                        singleSourceAttribution = {
                            SingleSourceAttributionPill(
                                metricType = TelemetryMetricType.HEART_RATE,
                                sourceName = "HRM-Pro",
                                dotColor = TTColor.Zone2
                            )
                        }
                    ) {
                        MultiSensorOverlayLayersButton(
                            metricType = TelemetryMetricType.HEART_RATE,
                            overlaySeries = overlays,
                            enabledOverlayIds = setOf("hr_verity"),
                            activeOverlaySeries = listOf(overlays[1]),
                            onToggleOverlay = { toggledIds.add(it) }
                        )
                    }
                    MultiSensorMeanLegendRow(
                        metricType = TelemetryMetricType.HEART_RATE,
                        overlaySeries = overlays,
                        activeOverlaySeries = listOf(overlays[1]),
                        unit = MyUnits.METRIC,
                        paceCeilingMinKm = 3.0f,
                        isDarkSurface = false,
                        avoidZoneColors = true
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("header_title_test").assertIsDisplayed()
        composeTestRule.onNodeWithTag("single_source_attribution_HEART_RATE").assertIsDisplayed()
        composeTestRule.onNodeWithTag("multi_source_mean_legend_HEART_RATE").assertIsDisplayed()
        composeTestRule.onNodeWithText("Verity Sense", substring = true).assertIsDisplayed()

        // Clicking layers button opens dropdown menu; clicking a series item invokes onToggleOverlay
        composeTestRule.onNodeWithTag("multi_source_layers_button_HEART_RATE").performClick()
        composeTestRule.onNodeWithText("Polar H10", substring = true).assertIsDisplayed().performClick()
        assertEquals(listOf("hr_h10"), toggledIds)
        assertTrue(toggledIds.size == 1)
    }
}
