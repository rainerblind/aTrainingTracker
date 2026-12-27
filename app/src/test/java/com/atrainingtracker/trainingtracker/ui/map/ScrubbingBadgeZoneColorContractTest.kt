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
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.settings.ProfileXAxisDomain
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI tests for [ScrubbingTelemetryBadge] verifying that the base metric
 * text uses neutral `onSurface` styling while the `• Z<N>` suffix renders in the active
 * canonical physiological zone color across all HR zones (`Z1..Z5`) and Coggan Power zones (`Z1..Z7`)
 * (TST-UI-201.1, TST-UI-2823.2, REQ-UI-242, REQ-UI-2823.2).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class ScrubbingBadgeZoneColorContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val hrThresholds = HeartRateZoneThresholds(z1Max = 120, z2Max = 140, z3Max = 160, z4Max = 180)
    private val powerThresholds = PowerZoneThresholds(
        z1Max = 150,
        z2Max = 200,
        z3Max = 250,
        z4Max = 300,
        z5Max = 350,
        z6Max = 450
    )

    private fun assertMetricAndZoneSuffixColors(
        fullText: String,
        expectedMetricPrefix: String,
        expectedZoneSuffix: String,
        expectedNeutralColor: Color,
        expectedZoneColor: Color
    ) {
        val node = composeTestRule.onNodeWithText(fullText)
        node.assertIsDisplayed()
        val annotated = node.fetchSemanticsNode().config[SemanticsProperties.Text].first()
        val spans = annotated.spanStyles
        assertTrue("Expected at least 2 SpanStyles on '$fullText' (got ${spans.size})", spans.size >= 2)

        val baseSpan = spans.first { it.start == 0 && it.end == expectedMetricPrefix.length }
        val suffixStart = expectedMetricPrefix.length
        val suffixSpan = spans.first { it.start == suffixStart && it.end == suffixStart + expectedZoneSuffix.length }

        assertEquals("Base metric text must use neutral onSurface color", expectedNeutralColor, baseSpan.item.color)
        assertNotEquals("Base metric text must not inherit zone color", expectedZoneColor, baseSpan.item.color)
        assertEquals("Zone suffix '$expectedZoneSuffix' must use canonical zone color", expectedZoneColor, suffixSpan.item.color)
    }

    @Test
    @Tst("TST-UI-201.1", "TST-UI-2823.2")
    fun testScrubbingTelemetryBadge_rendersHeartRateAndPowerWithAnnotatedZoneColors() {
        var onSurfaceColor = Color.Unspecified
        val point = PathPoint(
            distance = 1200.0,
            latLng = LatLng(48.10, 11.50),
            altitude = 540.0,
            timeSec = 180L,
            slope = 4.2,
            hr = 165,
            power = 280,
            speedMps = 8.5
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                onSurfaceColor = MaterialTheme.colorScheme.onSurface
                Surface {
                    ScrubbingTelemetryBadge(
                        point = point,
                        bSportType = BSportType.BIKE,
                        altitude = 540.0,
                        unit = MyUnits.METRIC,
                        xAxisDomain = ProfileXAxisDomain.DISTANCE,
                        hrZoneThresholds = hrThresholds,
                        powerZoneThresholds = powerThresholds
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        assertMetricAndZoneSuffixColors(
            fullText = "165 bpm • Z4",
            expectedMetricPrefix = "165 bpm",
            expectedZoneSuffix = " • Z4",
            expectedNeutralColor = onSurfaceColor,
            expectedZoneColor = TelemetryZoneMath.ZONE_COLORS[3]
        )
        assertMetricAndZoneSuffixColors(
            fullText = "280 W • Z4",
            expectedMetricPrefix = "280 W",
            expectedZoneSuffix = " • Z4",
            expectedNeutralColor = onSurfaceColor,
            expectedZoneColor = TelemetryZoneMath.ZONE_COLORS[3]
        )
    }

    @Test
    @Tst("TST-UI-201.1", "TST-UI-2823.2")
    fun testScrubbingTelemetryBadge_supportsAll7CogganPowerZones() {
        assertEquals("TelemetryZoneMath must define 7 Coggan zone colors", 7, TelemetryZoneMath.ZONE_COLORS.size)

        var onSurfaceColor = Color.Unspecified
        val zoneSamples = listOf(110 to 1, 175 to 2, 225 to 3, 275 to 4, 325 to 5, 400 to 6, 520 to 7)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                onSurfaceColor = MaterialTheme.colorScheme.onSurface
                Surface {
                    Column {
                        for ((watts, _) in zoneSamples) {
                            ScrubbingTelemetryBadge(
                                point = PathPoint(
                                    distance = 100.0,
                                    latLng = LatLng(48.10, 11.50),
                                    altitude = 500.0,
                                    power = watts
                                ),
                                bSportType = BSportType.BIKE,
                                altitude = 500.0,
                                unit = MyUnits.METRIC,
                                xAxisDomain = ProfileXAxisDomain.DISTANCE,
                                powerZoneThresholds = powerThresholds
                            )
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        for ((watts, expectedZone) in zoneSamples) {
            assertMetricAndZoneSuffixColors(
                fullText = "$watts W • Z$expectedZone",
                expectedMetricPrefix = "$watts W",
                expectedZoneSuffix = " • Z$expectedZone",
                expectedNeutralColor = onSurfaceColor,
                expectedZoneColor = TelemetryZoneMath.ZONE_COLORS[expectedZone - 1]
            )
        }
    }
}
