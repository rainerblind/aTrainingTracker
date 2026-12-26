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

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneCardDisplayMode
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneTimeEntry
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.AmoledDarkColorScheme
import com.atrainingtracker.trainingtracker.ui.theme.DarkColorScheme
import com.atrainingtracker.trainingtracker.ui.theme.LightColorScheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.TelemetryGraphColor
import com.atrainingtracker.trainingtracker.ui.tracking.ScreenMode
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldState
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldView
import com.atrainingtracker.trainingtracker.ui.tracking.SparklineZoneThresholds
import com.atrainingtracker.trainingtracker.ui.tracking.ViewSize
import com.atrainingtracker.trainingtracker.ui.tracking.WPrimeBatteryMath
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * Pure-JVM contrast, gradient-stop, round-tick fallback, multi-source overlay distinction, and
 * Robolectric Compose UI / Rule 8.5 Light & Dark/AMOLED visual verification for zone-colored
 * Heart Rate & Power curves and zone boundary Y-axis labels (`ATT-9164`, `REQ-UI-2798`, `TST-UI-2798`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w940dp-h1120dp-xhdpi")
class TelemetryMetricGraphZoneColorUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private companion object {
        val ORIGIN = LatLng(48.52, 9.05)
        const val SCREENSHOT_REL_PATH =
            "docs/engineering/test_evidence/tickets/ATT-9164/screenshots/att9164_zone_colored_graphs_light_dark.png"
        const val ATT10235_SCREENSHOT_REL_PATH =
            "docs/engineering/test_evidence/tickets/ATT-10235/screenshots/att10235_marginal_zone_bar_alignment.png"
        const val ATT10831_SCREENSHOT_REL_PATH =
            "docs/engineering/test_evidence/tickets/ATT-10831/screenshots/att10831_z1_z2_palette_parity_light_dark.png"
        const val ATT10831_AMOLED_SCREENSHOT_REL_PATH =
            "docs/engineering/test_evidence/tickets/ATT-10831/screenshots/att10831_z1_z2_palette_parity_amoled.png"
        const val ATT10238_SCREENSHOT_REL_PATH =
            "docs/engineering/test_evidence/tickets/ATT-10238/screenshots/att10238_z1_z2_marginal_parity_light_dark_amoled.png"
    }

    @Test
    @Tst("TST-UI-2798.1")
    fun resolveCanonicalZoneColor_enforcesCanonicalZone1To6ParityAndZone7DarkFallback() {
        // TST-UI-2798.1 / ATT-10831: Z1..Z6 match TelemetryZoneMath.ZONE_COLORS verbatim across
        // Light, Dark, and AMOLED; strictly Zone7 substitutes high-contrast Zone7StrokeDark on Dark/AMOLED.
        for (zone in 1..6) {
            val canonical = TelemetryZoneMath.ZONE_COLORS[zone - 1]
            assertEquals("Z$zone Light must match TelemetryZoneMath.ZONE_COLORS", canonical, TTColor.resolveCanonicalZoneColor(zone, isDarkTheme = false))
            assertEquals("Z$zone Dark/AMOLED must match TelemetryZoneMath.ZONE_COLORS", canonical, TTColor.resolveCanonicalZoneColor(zone, isDarkTheme = true))
        }
        assertEquals(TTColor.Zone7, TTColor.resolveCanonicalZoneColor(7, isDarkTheme = false))
        val z7Dark = TTColor.resolveCanonicalZoneColor(7, isDarkTheme = true)
        assertEquals(TTColor.Zone7StrokeDark, z7Dark)
        assertTrue("Z7 Dark contrast must be >= 3.0:1", TTColor.calculateContrastRatio(z7Dark, DarkColorScheme.surface) >= 3.0)
        assertTrue("Z7 AMOLED contrast must be >= 3.0:1", TTColor.calculateContrastRatio(z7Dark, AmoledDarkColorScheme.surface) >= 3.0)
    }

    @Test
    fun buildZoneBandsVerticalGradientStops_producesMonotonicHardSteppedStopsForHrAndPower() {
        // TST-UI-2798.1: Non-inverted vertical gradient maps dataMax -> 0f (top) and dataMin -> 1f (bottom)
        val hrThresholds = HeartRateZoneThresholds(130, 143, 157, 170)
        val hrBands = TelemetryZoneMath.calculateHeartRateZoneBands(hrThresholds, 100.0, 180.0)
        val hrStopsLight = TelemetryZoneMath.buildZoneBandsVerticalGradientStops(
            zoneBands = hrBands,
            dataMin = 100.0,
            dataMax = 180.0,
            isDarkSurface = false,
            topAlpha = 1f,
            bottomAlpha = 1f
        )

        // 5 bands => 1 top + 4*2 transitions + 1 bottom = 10 stops
        assertEquals(10, hrStopsLight.size)
        assertEquals(0f, hrStopsLight.first().first, 1e-4f)
        assertEquals(TelemetryZoneMath.ZONE_COLORS[4], hrStopsLight.first().second)
        assertEquals(1f, hrStopsLight.last().first, 1e-4f)
        assertEquals(TelemetryZoneMath.ZONE_COLORS[0], hrStopsLight.last().second)
        for (i in 1 until hrStopsLight.size) {
            assertTrue(
                "Gradient stops must be monotonically non-decreasing at index $i",
                hrStopsLight[i].first >= hrStopsLight[i - 1].first
            )
        }

        // First transition at 170 bpm -> (180 - 170) / 80 = 0.125f
        assertEquals(0.124f, hrStopsLight[1].first, 1e-3f)
        assertEquals(TelemetryZoneMath.ZONE_COLORS[4], hrStopsLight[1].second)
        assertEquals(0.126f, hrStopsLight[2].first, 1e-3f)
        assertEquals(TelemetryZoneMath.ZONE_COLORS[3], hrStopsLight[2].second)

        // 7-zone Power stops on Dark/AMOLED map Z7 top to high-contrast silver-white and Z1..Z6 verbatim
        val pwrThresholds = PowerZoneThresholds(151, 206, 248, 289, 324, 405)
        val pwrBands = TelemetryZoneMath.calculatePowerZoneBands(pwrThresholds, 0.0, 500.0)
        val pwrStopsDark = TelemetryZoneMath.buildZoneBandsVerticalGradientStops(
            zoneBands = pwrBands,
            dataMin = 0.0,
            dataMax = 500.0,
            isDarkSurface = true,
            topAlpha = 1f,
            bottomAlpha = 1f
        )
        assertEquals(14, pwrStopsDark.size)
        assertEquals(TTColor.Zone7StrokeDark, pwrStopsDark.first().second)
        assertEquals(TelemetryZoneMath.ZONE_COLORS[0], pwrStopsDark.last().second)

        // Single-zone ride still returns valid 2-stop gradient in canonical TTColor.Zone2
        val singleBand = TelemetryZoneMath.calculateHeartRateZoneBands(hrThresholds, 132.0, 140.0)
        val singleStops = TelemetryZoneMath.buildZoneBandsVerticalGradientStops(singleBand, 132.0, 140.0, false)
        assertEquals(2, singleStops.size)
        assertEquals(TelemetryZoneMath.ZONE_COLORS[1], singleStops[0].second)
        assertEquals(TelemetryZoneMath.ZONE_COLORS[1], singleStops[1].second)

        // Invalid bounds return empty list
        assertTrue(TelemetryZoneMath.buildZoneBandsVerticalGradientStops(emptyList(), 0.0, 100.0, false).isEmpty())
        assertTrue(TelemetryZoneMath.buildZoneBandsVerticalGradientStops(hrBands, 100.0, 100.0, false).isEmpty())
    }

    @Test
    fun resolveMetricZoneStrokeColor_resolvesZoneColorsAndNullFallbackWhenUnzoned() {
        // TST-UI-2798.1: Single-point and scrub marker dot canonical zone color resolution
        val hrThresholds = HeartRateZoneThresholds(130, 143, 157, 170)
        val pwrThresholds = PowerZoneThresholds(151, 206, 248, 289, 324, 405)

        assertEquals(
            TelemetryZoneMath.ZONE_COLORS[0],
            TelemetryZoneMath.resolveMetricZoneStrokeColor(TelemetryMetricType.HEART_RATE, 120.0, hrThresholds, null, 0.75f, 0.50f, false)
        )
        assertEquals(
            TelemetryZoneMath.ZONE_COLORS[4],
            TelemetryZoneMath.resolveMetricZoneStrokeColor(TelemetryMetricType.HEART_RATE, 175.0, hrThresholds, null, 0.75f, 0.50f, true)
        )
        assertEquals(
            TTColor.Zone7,
            TelemetryZoneMath.resolveMetricZoneStrokeColor(TelemetryMetricType.POWER, 460.0, null, pwrThresholds, 0.75f, 0.50f, false)
        )
        assertEquals(
            TTColor.Zone7StrokeDark,
            TelemetryZoneMath.resolveMetricZoneStrokeColor(TelemetryMetricType.POWER, 460.0, null, pwrThresholds, 0.75f, 0.50f, true)
        )
        // Unconfigured / invalid thresholds return null (accent fallback)
        assertNull(
            TelemetryZoneMath.resolveMetricZoneStrokeColor(
                TelemetryMetricType.HEART_RATE, 150.0, HeartRateZoneThresholds(0, 0, 0, 0), null, 0.75f, 0.50f, false
            )
        )
        assertNull(
            TelemetryZoneMath.resolveMetricZoneStrokeColor(
                TelemetryMetricType.POWER, 250.0, null, PowerZoneThresholds(0, 0, 0, 0, 0, 0), 0.75f, 0.50f, false
            )
        )
        assertNull(
            TelemetryZoneMath.resolveMetricZoneStrokeColor(
                TelemetryMetricType.SPEED, 28.0, hrThresholds, pwrThresholds, 0.75f, 0.50f, false
            )
        )
    }

    @Test
    fun calculateNiceIntermediateTicks_selectsDynamicRoundStepsForUnzonedHrAndPower() {
        // TST-UI-2798.3: Dynamic round-number ticks when HR or Power zones are not configured
        assertEquals(
            listOf(100.0, 120.0, 140.0, 160.0),
            TelemetryZoneMath.calculateNiceIntermediateTicks(TelemetryMetricType.HEART_RATE, 95.0, 178.0, maxTickCount = 4)
        )
        assertEquals(
            listOf(130.0, 140.0, 150.0, 160.0),
            TelemetryZoneMath.calculateNiceIntermediateTicks(TelemetryMetricType.HEART_RATE, 125.0, 165.0, maxTickCount = 4)
        )
        assertEquals(
            listOf(100.0, 200.0, 300.0),
            TelemetryZoneMath.calculateNiceIntermediateTicks(TelemetryMetricType.POWER, 0.0, 330.0, maxTickCount = 4)
        )
        assertEquals(
            listOf(50.0, 100.0, 150.0),
            TelemetryZoneMath.calculateNiceIntermediateTicks(TelemetryMetricType.POWER, 0.0, 180.0, maxTickCount = 4)
        )
        assertEquals(
            listOf(200.0, 400.0, 600.0),
            TelemetryZoneMath.calculateNiceIntermediateTicks(TelemetryMetricType.POWER, 0.0, 650.0, maxTickCount = 4)
        )
        assertTrue(TelemetryZoneMath.calculateNiceIntermediateTicks(TelemetryMetricType.SPEED, 0.0, 40.0, 4).isEmpty())
        assertTrue(TelemetryZoneMath.calculateNiceIntermediateTicks(TelemetryMetricType.HEART_RATE, 150.0, 150.0, 4).isEmpty())
    }

    @Test
    fun overlayStrokeColor_avoidsZoneColorsWhenPrimaryCurveIsZoneColored() {
        // TST-UI-2798.2: Secondary multi-source overlay colors are strictly disjoint from canonical Z1..Z7 zone colors
        val lightZoneColors = (1..7).map { TTColor.resolveCanonicalZoneColor(it, isDarkTheme = false) }.toSet()
        val darkZoneColors = (1..7).map { TTColor.resolveCanonicalZoneColor(it, isDarkTheme = true) }.toSet()

        for (idx in 0 until 4) {
            val lightOverlay = overlayStrokeColor(idx, isDarkSurface = false, avoidZoneColors = true)
            val darkOverlay = overlayStrokeColor(idx, isDarkSurface = true, avoidZoneColors = true)
            assertFalse("Light overlay $idx must not match any zone stroke color", lightOverlay in lightZoneColors)
            assertFalse("Dark overlay $idx must not match any zone stroke color", darkOverlay in darkZoneColors)
            assertNotEquals("Light/Dark overlay $idx should adapt to surface", lightOverlay, darkOverlay)
        }
        assertEquals(TelemetryGraphColor.CYAN.lightColor, overlayStrokeColor(0, isDarkSurface = false, avoidZoneColors = true))
        assertEquals(TelemetryGraphColor.CYAN.darkColor, overlayStrokeColor(0, isDarkSurface = true, avoidZoneColors = true))
    }

    @Test
    fun renderZoneColoredGraphsGallery_lightAndDarkAmoled_verifiesPixelsAndSavesPng() {
        // TST-UI-2798.1, TST-UI-2798.2, TST-UI-2798.3 & Rule 8.5 Visual Self-Inspection PNG
        val hrThresholds = HeartRateZoneThresholds(130, 143, 157, 170)
        val pwrThresholds = PowerZoneThresholds(151, 206, 248, 289, 324, 405)

        // Spans Z1 (118) -> Z2 (138) -> Z3 (150) -> Z4 (164) -> Z5 (174), avg ~155 (near zone boundary 157!)
        val hrPoints = listOf(
            PathPoint(distance = 0.0, latLng = ORIGIN, timeSec = 0L, hr = 118),
            PathPoint(distance = 400.0, latLng = ORIGIN, timeSec = 120L, hr = 138),
            PathPoint(distance = 800.0, latLng = ORIGIN, timeSec = 240L, hr = 152),
            PathPoint(distance = 1200.0, latLng = ORIGIN, timeSec = 360L, hr = 166),
            PathPoint(distance = 1600.0, latLng = ORIGIN, timeSec = 480L, hr = 174),
            PathPoint(distance = 2000.0, latLng = ORIGIN, timeSec = 600L, hr = 168),
            PathPoint(distance = 2400.0, latLng = ORIGIN, timeSec = 720L, hr = 166)
        )

        // Spans all 7 Power zones Z1..Z7 (100 -> 180 -> 230 -> 270 -> 310 -> 370 -> 460 W)
        val pwrPoints = listOf(
            PathPoint(distance = 0.0, latLng = ORIGIN, timeSec = 0L, power = 100),
            PathPoint(distance = 400.0, latLng = ORIGIN, timeSec = 60L, power = 180),
            PathPoint(distance = 800.0, latLng = ORIGIN, timeSec = 120L, power = 230),
            PathPoint(distance = 1200.0, latLng = ORIGIN, timeSec = 180L, power = 270),
            PathPoint(distance = 1600.0, latLng = ORIGIN, timeSec = 240L, power = 310),
            PathPoint(distance = 2000.0, latLng = ORIGIN, timeSec = 300L, power = 370),
            PathPoint(distance = 2400.0, latLng = ORIGIN, timeSec = 360L, power = 460)
        )

        val secondaryHrOverlay = listOf(
            TelemetrySourceSeries(
                metricType = TelemetryMetricType.HEART_RATE,
                sourceName = "Polar H10",
                columnName = "hr_h10",
                points = hrPoints.map { TelemetrySourcePoint(it.distance, it.timeSec, (it.hr ?: 140).toDouble()) },
                meanValue = 155.0
            ),
            TelemetrySourceSeries(
                metricType = TelemetryMetricType.HEART_RATE,
                sourceName = "Polar Verity Sense",
                columnName = "hr_verity",
                points = hrPoints.map { TelemetrySourcePoint(it.distance, it.timeSec, ((it.hr ?: 140) - 6).toDouble()) },
                meanValue = 149.0
            )
        )

        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF888888))
                    .padding(8.dp)
                    .testTag("att9164_gallery_root"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                    ZoneColorShowcaseColumn(
                        title = "Light Mode — ATT-9164 Zone Curves & Boundary Labels",
                        tagPrefix = "light",
                        hrPoints = hrPoints,
                        pwrPoints = pwrPoints,
                        hrThresholds = hrThresholds,
                        pwrThresholds = pwrThresholds,
                        secondaryHrOverlay = secondaryHrOverlay,
                        modifier = Modifier.weight(1f)
                    )
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = true, setWindowColors = false) {
                    ZoneColorShowcaseColumn(
                        title = "Dark / AMOLED — ATT-9164 Zone Curves & Boundary Labels",
                        tagPrefix = "dark",
                        hrPoints = hrPoints,
                        pwrPoints = pwrPoints,
                        hrThresholds = hrThresholds,
                        pwrThresholds = pwrThresholds,
                        secondaryHrOverlay = secondaryHrOverlay,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        composeTestRule.waitForIdle()

        // Verify HR multi-zone canonical stroke colors in Light & Dark AMOLED (ATT-10831)
        val hrLightBmp = composeTestRule.onNodeWithTag("light_hr_zoned").captureToImage().asAndroidBitmap()
        val hrDarkBmp = composeTestRule.onNodeWithTag("dark_hr_zoned").captureToImage().asAndroidBitmap()
        assertTrue("Light zoned HR must contain canonical Z1 stroke", bitmapContainsColorNear(hrLightBmp, TelemetryZoneMath.ZONE_COLORS[0], tolerance = 28))
        assertTrue("Light zoned HR must contain canonical Z2 stroke", bitmapContainsColorNear(hrLightBmp, TelemetryZoneMath.ZONE_COLORS[1], tolerance = 28))
        assertTrue("Light zoned HR must contain canonical Z3 stroke", bitmapContainsColorNear(hrLightBmp, TelemetryZoneMath.ZONE_COLORS[2], tolerance = 28))
        assertTrue("Light zoned HR must contain canonical Z4 stroke", bitmapContainsColorNear(hrLightBmp, TelemetryZoneMath.ZONE_COLORS[3], tolerance = 28))
        assertTrue("Light zoned HR must contain canonical Z5 stroke", bitmapContainsColorNear(hrLightBmp, TelemetryZoneMath.ZONE_COLORS[4], tolerance = 28))

        assertTrue("Dark zoned HR must contain canonical Z1 stroke", bitmapContainsColorNear(hrDarkBmp, TelemetryZoneMath.ZONE_COLORS[0], tolerance = 28))
        assertTrue("Dark zoned HR must contain canonical Z2 stroke", bitmapContainsColorNear(hrDarkBmp, TelemetryZoneMath.ZONE_COLORS[1], tolerance = 28))
        assertTrue("Dark zoned HR must contain canonical Z3 stroke", bitmapContainsColorNear(hrDarkBmp, TelemetryZoneMath.ZONE_COLORS[2], tolerance = 28))
        assertTrue("Dark zoned HR must contain canonical Z4 stroke", bitmapContainsColorNear(hrDarkBmp, TelemetryZoneMath.ZONE_COLORS[3], tolerance = 28))
        assertTrue("Dark zoned HR must contain canonical Z5 stroke", bitmapContainsColorNear(hrDarkBmp, TelemetryZoneMath.ZONE_COLORS[4], tolerance = 28))

        // Verify Power 7-zone canonical stroke colors incl. high-contrast Z7 on Dark AMOLED
        val pwrLightBmp = composeTestRule.onNodeWithTag("light_pwr_zoned").captureToImage().asAndroidBitmap()
        val pwrDarkBmp = composeTestRule.onNodeWithTag("dark_pwr_zoned").captureToImage().asAndroidBitmap()
        assertTrue("Light zoned Power must contain canonical Z2 stroke", bitmapContainsColorNear(pwrLightBmp, TelemetryZoneMath.ZONE_COLORS[1], tolerance = 28))
        assertTrue("Light zoned Power must contain canonical Z5 stroke", bitmapContainsColorNear(pwrLightBmp, TelemetryZoneMath.ZONE_COLORS[4], tolerance = 28))
        assertTrue("Dark zoned Power must contain Z7 silver-white stroke on AMOLED", bitmapContainsColorNear(pwrDarkBmp, TTColor.Zone7StrokeDark, tolerance = 28))

        // Verify Multi-Source HR preserves canonical zone-colored primary + zone-orthogonal overlay stroke
        val multiLightBmp = composeTestRule.onNodeWithTag("light_hr_multi").captureToImage().asAndroidBitmap()
        val multiDarkBmp = composeTestRule.onNodeWithTag("dark_hr_multi").captureToImage().asAndroidBitmap()
        assertTrue("Multi-source Light HR must preserve primary canonical Z4 stroke", bitmapContainsColorNear(multiLightBmp, TelemetryZoneMath.ZONE_COLORS[3], tolerance = 28))
        assertTrue("Multi-source Light HR must render contrasting blue overlay", bitmapContainsColorNear(multiLightBmp, TelemetryGraphColor.THEME_DEFAULT.lightColor, tolerance = 32))
        assertTrue("Multi-source Dark HR must render contrasting blue overlay", bitmapContainsColorNear(multiDarkBmp, TelemetryGraphColor.THEME_DEFAULT.darkColor, tolerance = 32))

        // Verify Unzoned HR falls back to standard CRIMSON accent stroke
        val unzonedLightBmp = composeTestRule.onNodeWithTag("light_hr_unzoned").captureToImage().asAndroidBitmap()
        assertTrue("Unzoned Light HR must fall back to CRIMSON accent", bitmapContainsColorNear(unzonedLightBmp, TelemetryGraphColor.CRIMSON.lightColor, tolerance = 20))

        // Save Rule 8.5 PNG via opt-in GoldenScreenshotOutput (ATT-9847: never mutates tracked PNGs by default)
        val compositeBmp = composeTestRule.onNodeWithTag("att9164_gallery_root").captureToImage().asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = compositeBmp,
            trackedRelativePath = SCREENSHOT_REL_PATH
        )
        assertTrue("Rule 8.5 screenshot must exist and be non-empty", outFile.exists() && outFile.length() > 10_000L)
    }

    @Composable
    private fun ZoneColorShowcaseColumn(
        title: String,
        tagPrefix: String,
        hrPoints: List<PathPoint>,
        pwrPoints: List<PathPoint>,
        hrThresholds: HeartRateZoneThresholds,
        pwrThresholds: PowerZoneThresholds,
        secondaryHrOverlay: List<TelemetrySourceSeries>,
        modifier: Modifier = Modifier
    ) {
        Column(
            modifier = modifier
                .background(MaterialTheme.colorScheme.surface)
                .padding(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "Heart Rate — Zone Colors + Boundaries (130/143/157/170) + Ø155",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TelemetryMetricGraph(
                pathPoints = hrPoints,
                metricType = TelemetryMetricType.HEART_RATE,
                currentDistance = 1200.0,
                onDistanceSelected = {},
                bSportType = BSportType.RUN,
                hrZoneThresholds = hrThresholds,
                enableGestures = false,
                modifier = Modifier.testTag("${tagPrefix}_hr_zoned")
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            Text(
                text = "Power — 7-Zone Colors (Z1..Z7) + Zone Boundary Labels + Ø",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TelemetryMetricGraph(
                pathPoints = pwrPoints,
                metricType = TelemetryMetricType.POWER,
                currentDistance = 2400.0,
                onDistanceSelected = {},
                bSportType = BSportType.BIKE,
                powerZoneThresholds = pwrThresholds,
                enableGestures = false,
                modifier = Modifier.testTag("${tagPrefix}_pwr_zoned")
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            Text(
                text = "Multi-Source HR (Zone-Colored H10 + Contrasting Verity Sense)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TelemetryMetricGraph(
                pathPoints = hrPoints,
                metricType = TelemetryMetricType.HEART_RATE,
                currentDistance = 1200.0,
                onDistanceSelected = {},
                bSportType = BSportType.RUN,
                hrZoneThresholds = hrThresholds,
                overlaySeries = secondaryHrOverlay,
                enabledOverlayIds = setOf("hr_verity"),
                onToggleOverlay = {},
                enableGestures = false,
                modifier = Modifier.testTag("${tagPrefix}_hr_multi")
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            Text(
                text = "Heart Rate — No Zones Configured (Accent Fallback + Round Ticks)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TelemetryMetricGraph(
                pathPoints = hrPoints,
                metricType = TelemetryMetricType.HEART_RATE,
                currentDistance = null,
                onDistanceSelected = {},
                bSportType = BSportType.RUN,
                hrZoneThresholds = HeartRateZoneThresholds(0, 0, 0, 0),
                enableGestures = false,
                modifier = Modifier.testTag("${tagPrefix}_hr_unzoned")
            )
        }
    }

    private fun bitmapContainsColorNear(bitmap: Bitmap, target: Color, tolerance: Int = 20): Boolean {
        val targetArgb = target.toArgb()
        val tr = android.graphics.Color.red(targetArgb)
        val tg = android.graphics.Color.green(targetArgb)
        val tb = android.graphics.Color.blue(targetArgb)
        for (y in 0 until bitmap.height) {
            for (x in 0 until bitmap.width) {
                val px = bitmap.getPixel(x, y)
                if (android.graphics.Color.alpha(px) < 180) continue
                if (abs(android.graphics.Color.red(px) - tr) <= tolerance &&
                    abs(android.graphics.Color.green(px) - tg) <= tolerance &&
                    abs(android.graphics.Color.blue(px) - tb) <= tolerance
                ) {
                    return true
                }
            }
        }
        return false
    }

    @Tst("TST-STB-052.1")
    @Test
    fun marginalZoneBars_portraitAndLandscapeAlignByZoneIndexWhenDataMinExceedsZ1Max_tstStb052_1() {
        val hrThresholds = HeartRateZoneThresholds(130, 145, 160, 175)
        // All HR samples are strictly > z1Max (140..185 bpm), so Z1 is filtered out of zoneBands!
        val hrPoints = (0..40).map { i ->
            val hr = 140 + ((i * 45) / 40)
            PathPoint(
                distance = i * 50.0,
                latLng = ORIGIN,
                altitude = 320.0,
                timeSec = i * 10L,
                hr = hr
            )
        }
        val zoneDistribution = ZoneDistributionData(
            totalActiveTimeSec = 1000L,
            entries = listOf(
                ZoneTimeEntry(1, 0, 100L, 10f, TTColor.Zone1),
                ZoneTimeEntry(2, 0, 200L, 20f, TTColor.Zone2),
                ZoneTimeEntry(3, 0, 250L, 25f, TTColor.Zone3),
                ZoneTimeEntry(4, 0, 250L, 25f, TTColor.Zone4),
                ZoneTimeEntry(5, 0, 200L, 20f, TTColor.Zone5)
            )
        )
        val filteredBands = TelemetryZoneMath.calculateHeartRateZoneBands(hrThresholds, 140.0, 185.0)
        assertEquals(listOf(2, 3, 4, 5), filteredBands.map { it.zoneIndex })

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Column(
                    modifier = Modifier
                        .width(340.dp)
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(12.dp)
                        .testTag("att10235_marginal_alignment_card"),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Portrait HR (dataMin=140 > z1Max=130): Z2..Z5 aligned",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    TelemetryMetricGraph(
                        pathPoints = hrPoints,
                        metricType = TelemetryMetricType.HEART_RATE,
                        currentDistance = 1000.0,
                        onDistanceSelected = {},
                        bSportType = BSportType.RUN,
                        hrZoneThresholds = hrThresholds,
                        zoneDistribution = zoneDistribution,
                        zoneDisplayMode = ZoneCardDisplayMode.FIVE_ZONES,
                        enableGestures = false,
                        modifier = Modifier.testTag("att10235_portrait_marginal")
                    )
                    HorizontalDivider()
                    Text(
                        text = "Landscape AlignedMarginalZoneDistribution (Z2..Z5)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    AlignedMarginalZoneDistribution(
                        zoneDistribution = zoneDistribution,
                        zoneDisplayMode = ZoneCardDisplayMode.FIVE_ZONES,
                        zoneBands = filteredBands,
                        dataMin = 140.0,
                        dataMax = 185.0,
                        metricType = TelemetryMetricType.HEART_RATE,
                        modifier = Modifier.testTag("att10235_landscape_marginal")
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val landscapeBmp = composeTestRule.onNodeWithTag("att10235_landscape_marginal")
            .captureToImage()
            .asAndroidBitmap()
        // Z5 (top band) must be rendered and Z1 (Zone1) must NOT appear in the marginal strip
        assertTrue(
            "Landscape marginal bars must render upper Z5 (Zone5 red) when Z1 is filtered out",
            bitmapContainsColorNear(landscapeBmp, TTColor.Zone5, tolerance = 45)
        )
        assertFalse(
            "Filtered-out Z1 (Zone1 color) must NOT shift into Z2's vertical band",
            bitmapContainsColorNear(landscapeBmp, TTColor.Zone1, tolerance = 25)
        )

        val portraitBmp = composeTestRule.onNodeWithTag("att10235_portrait_marginal")
            .captureToImage()
            .asAndroidBitmap()
        assertTrue(
            "Portrait marginal strip must render upper Z5 (Zone5) when Z1 is filtered out",
            bitmapContainsColorNear(portraitBmp, TTColor.Zone5, tolerance = 45)
        )

        // Save Rule 8.5 PNG via opt-in GoldenScreenshotOutput (ATT-9847: never mutates tracked PNGs by default)
        val cardBmp = composeTestRule.onNodeWithTag("att10235_marginal_alignment_card")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = cardBmp,
            trackedRelativePath = ATT10235_SCREENSHOT_REL_PATH
        )
        assertTrue("Rule 8.5 PNG screenshot must exist", outFile.exists() && outFile.length() > 1_000L)
    }

    /**
     * TST-UI-2798.3 / Rule 8.5 (ATT-10831): Realistic Z1+Z2 HR graph WITH adjacent marginal
     * histogram AND live cockpit HR + W'bal sparklines rendered side-by-side in Light and
     * Dark/AMOLED themes to verify 1:1 cross-element canonical `TTColor.Zone1` (`#7FFF00`) vs.
     * `TTColor.Zone2` (`#008000`) parity and zero darkened `#4D9900` olive regression.
     */
    @Tst("TST-UI-2798.3")
    @Test
    fun renderZ1Z2PaletteParityWithMarginalHistogramAndSparklines_lightAndDark_tstUi2798_3() {
        val hrThresholds = HeartRateZoneThresholds(139, 151, 164, 176)
        // Realistic Z1+Z2 easy run (89..151 bpm) matching the Pixel 10 capture scenario
        val hrPoints = listOf(
            PathPoint(distance = 0.0, latLng = ORIGIN, timeSec = 0L, hr = 92),
            PathPoint(distance = 400.0, latLng = ORIGIN, timeSec = 140L, hr = 118),
            PathPoint(distance = 800.0, latLng = ORIGIN, timeSec = 280L, hr = 132),
            PathPoint(distance = 1200.0, latLng = ORIGIN, timeSec = 420L, hr = 138),
            PathPoint(distance = 1600.0, latLng = ORIGIN, timeSec = 560L, hr = 144),
            PathPoint(distance = 2000.0, latLng = ORIGIN, timeSec = 700L, hr = 149),
            PathPoint(distance = 2400.0, latLng = ORIGIN, timeSec = 840L, hr = 142),
            PathPoint(distance = 2800.0, latLng = ORIGIN, timeSec = 980L, hr = 134),
            PathPoint(distance = 3200.0, latLng = ORIGIN, timeSec = 1120L, hr = 128)
        )
        val z1Z2Distribution = ZoneDistributionData(
            totalActiveTimeSec = 1120L,
            entries = listOf(
                ZoneTimeEntry(1, 0, 680L, 60.7f, TelemetryZoneMath.ZONE_COLORS[0]),
                ZoneTimeEntry(2, 0, 440L, 39.3f, TelemetryZoneMath.ZONE_COLORS[1]),
                ZoneTimeEntry(3, 0, 0L, 0f, TelemetryZoneMath.ZONE_COLORS[2]),
                ZoneTimeEntry(4, 0, 0L, 0f, TelemetryZoneMath.ZONE_COLORS[3]),
                ZoneTimeEntry(5, 0, 0L, 0f, TelemetryZoneMath.ZONE_COLORS[4])
            )
        )
        val sparklineHrThresholds = SparklineZoneThresholds(
            cutoffs = listOf(139f, 151f, 164f, 176f),
            zoneColors = listOf(TTColor.Zone1, TTColor.Zone2, TTColor.Zone3, TTColor.Zone4, TTColor.Zone5)
        )
        val sparklineWPrimeThresholds = SparklineZoneThresholds(
            cutoffs = listOf(2.0f, 5.0f, 10.0f, 16.0f),
            zoneColors = listOf(TTColor.Zone5, TTColor.Zone4, TTColor.Zone3, TTColor.Zone2, TTColor.Zone1),
            invertedPolarity = false,
            exclusiveUpperCutoffs = true
        )
        val plainOptions = ZoneDisplayOptions(
            showBackground = false,
            showLeftBar = true,
            showRightBar = false,
            showTextColor = false
        )

        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF888888))
                    .padding(6.dp)
                    .testTag("att10831_z1_z2_parity_root"),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    Triple("Light — Z1+Z2 Canonical Palette Parity", "att10831_light", false),
                    Triple("Dark — Z1+Z2 Canonical Palette Parity", "att10831_dark", true)
                ).forEach { (title, prefix, isDark) ->
                    ATrainingTrackerTheme(darkTheme = isDark, amoled = false, setWindowColors = false) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .background(MaterialTheme.colorScheme.surface)
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Workout Details HR (Z1<=139, Z2<=151) + Marginal Histogram",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TelemetryMetricGraph(
                                pathPoints = hrPoints,
                                metricType = TelemetryMetricType.HEART_RATE,
                                currentDistance = 1200.0,
                                onDistanceSelected = {},
                                bSportType = BSportType.RUN,
                                hrZoneThresholds = hrThresholds,
                                zoneDistribution = z1Z2Distribution,
                                zoneDisplayMode = ZoneCardDisplayMode.FIVE_ZONES,
                                enableGestures = false,
                                modifier = Modifier.testTag("${prefix}_hr_graph")
                            )
                            HorizontalDivider()
                            Text(
                                text = "Live Cockpit Sparklines (HR Z1+Z2 & W'bal 90%->65%)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                SensorFieldView(
                                    fieldState = SensorFieldState(
                                        configHash = 1,
                                        sensorFieldId = 1,
                                        rowNr = 0,
                                        colNr = 0,
                                        viewSize = ViewSize.NORMAL,
                                        label = "HR (Z1+Z2)",
                                        filterDescription = "Inst.",
                                        value = "134",
                                        units = "bpm",
                                        zoneColor = TTColor.Zone1,
                                        zoneDisplayOptions = plainOptions,
                                        sensorType = SensorType.HR,
                                        showGraph = true,
                                        sparklineSamples = listOf(118f, 128f, 138f, 146f, 149f, 141f, 134f),
                                        sparklineSpanSeconds = 300,
                                        graphColor = "DYNAMIC_ZONE",
                                        sparklineZoneThresholds = sparklineHrThresholds
                                    ),
                                    screenMode = ScreenMode.TRACKING,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(140.dp)
                                        .testTag("${prefix}_hr_sparkline")
                                )
                                SensorFieldView(
                                    fieldState = SensorFieldState(
                                        configHash = 2,
                                        sensorFieldId = 2,
                                        rowNr = 0,
                                        colNr = 1,
                                        viewSize = ViewSize.NORMAL,
                                        label = "W'bal",
                                        filterDescription = "Inst.",
                                        value = "18.0",
                                        units = "kJ",
                                        zoneColor = TTColor.Zone1,
                                        zoneDisplayOptions = plainOptions,
                                        wPrimeBatteryState = WPrimeBatteryMath.calculateBatteryState(18.0, 20.0, 1000L, 1000L),
                                        sensorType = SensorType.W_PRIME_BAL,
                                        showBar = true,
                                        showGraph = true,
                                        sparklineSamples = listOf(13.0f, 14.5f, 16.5f, 17.5f, 18.0f),
                                        sparklineSpanSeconds = 300,
                                        graphColor = "DYNAMIC_ZONE",
                                        sparklineZoneThresholds = sparklineWPrimeThresholds,
                                        sparklineYAxisMin = 0f,
                                        sparklineYAxisMax = 20f
                                    ),
                                    screenMode = ScreenMode.TRACKING,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(140.dp)
                                        .testTag("${prefix}_wprime_sparkline")
                                )
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val lightHrGraphBmp = composeTestRule.onNodeWithTag("att10831_light_hr_graph").captureToImage().asAndroidBitmap()
        val darkHrGraphBmp = composeTestRule.onNodeWithTag("att10831_dark_hr_graph").captureToImage().asAndroidBitmap()
        val lightWPrimeBmp = composeTestRule.onNodeWithTag("att10831_light_wprime_sparkline").captureToImage().asAndroidBitmap()

        // Canonical Z1 (#7FFF00) and Z2 (#008000) present in Light & Dark graphs + W'bal sparkline
        assertTrue("Light Z1+Z2 HR graph must render canonical TTColor.Zone1 (#7FFF00)", bitmapContainsColorNear(lightHrGraphBmp, TTColor.Zone1, tolerance = 24))
        assertTrue("Light Z1+Z2 HR graph must render canonical TTColor.Zone2 (#008000)", bitmapContainsColorNear(lightHrGraphBmp, TTColor.Zone2, tolerance = 24))
        assertTrue("Dark Z1+Z2 HR graph must render canonical TTColor.Zone1 (#7FFF00)", bitmapContainsColorNear(darkHrGraphBmp, TTColor.Zone1, tolerance = 24))
        assertTrue("Dark Z1+Z2 HR graph must render canonical TTColor.Zone2 (#008000)", bitmapContainsColorNear(darkHrGraphBmp, TTColor.Zone2, tolerance = 24))
        assertTrue("Light W'bal tile must render canonical TTColor.Zone1 (#7FFF00)", bitmapContainsColorNear(lightWPrimeBmp, TTColor.Zone1, tolerance = 24))

        // Regression guard: darkened #4D9900 olive stroke must NOT appear in Light Z1+Z2 graph or W'bal sparkline
        val forbiddenOlive = Color(0xFF4D9900)
        assertFalse("Light Z1+Z2 HR graph must NOT contain darkened #4D9900 olive pixels", bitmapContainsColorNear(lightHrGraphBmp, forbiddenOlive, tolerance = 8))
        assertFalse("Light W'bal sparkline must NOT contain darkened #4D9900 olive pixels", bitmapContainsColorNear(lightWPrimeBmp, forbiddenOlive, tolerance = 8))

        val compositeBmp = composeTestRule.onNodeWithTag("att10831_z1_z2_parity_root").captureToImage().asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = compositeBmp,
            trackedRelativePath = ATT10831_SCREENSHOT_REL_PATH
        )
        assertTrue("Rule 8.5 Z1+Z2 parity screenshot must exist", outFile.exists() && outFile.length() > 5_000L)
    }

    /**
     * TST-UI-2798.3 / Rule 8.5 (ATT-10831): AMOLED (`amoled = true`, `#000000` surface) visual
     * parity proof covering realistic Z1+Z2 HR + adjacent marginal histogram, Power Z1..Z7
     * (canonical `Zone1..Zone6` + `Zone7StrokeDark` contrast fallback), and live cockpit HR,
     * W'bal, and Power Z7 sparklines (`onSurface` fallback strictly for Z7).
     */
    @Tst("TST-UI-2798.3")
    @Test
    fun renderZ1Z2AndZone7PaletteParity_amoled_tstUi2798_3() {
        val hrThresholds = HeartRateZoneThresholds(139, 151, 164, 176)
        val pwrThresholds = PowerZoneThresholds(151, 206, 248, 289, 324, 405)
        val hrPoints = listOf(
            PathPoint(distance = 0.0, latLng = ORIGIN, timeSec = 0L, hr = 92),
            PathPoint(distance = 400.0, latLng = ORIGIN, timeSec = 140L, hr = 118),
            PathPoint(distance = 800.0, latLng = ORIGIN, timeSec = 280L, hr = 132),
            PathPoint(distance = 1200.0, latLng = ORIGIN, timeSec = 420L, hr = 138),
            PathPoint(distance = 1600.0, latLng = ORIGIN, timeSec = 560L, hr = 144),
            PathPoint(distance = 2000.0, latLng = ORIGIN, timeSec = 700L, hr = 149),
            PathPoint(distance = 2400.0, latLng = ORIGIN, timeSec = 840L, hr = 142),
            PathPoint(distance = 2800.0, latLng = ORIGIN, timeSec = 980L, hr = 134),
            PathPoint(distance = 3200.0, latLng = ORIGIN, timeSec = 1120L, hr = 128)
        )
        val pwrPoints = listOf(
            PathPoint(distance = 0.0, latLng = ORIGIN, timeSec = 0L, power = 120),
            PathPoint(distance = 400.0, latLng = ORIGIN, timeSec = 100L, power = 185),
            PathPoint(distance = 800.0, latLng = ORIGIN, timeSec = 200L, power = 230),
            PathPoint(distance = 1200.0, latLng = ORIGIN, timeSec = 300L, power = 275),
            PathPoint(distance = 1600.0, latLng = ORIGIN, timeSec = 400L, power = 315),
            PathPoint(distance = 2000.0, latLng = ORIGIN, timeSec = 500L, power = 375),
            PathPoint(distance = 2400.0, latLng = ORIGIN, timeSec = 600L, power = 480)
        )
        val z1Z2Distribution = ZoneDistributionData(
            totalActiveTimeSec = 1120L,
            entries = listOf(
                ZoneTimeEntry(1, 0, 680L, 60.7f, TelemetryZoneMath.ZONE_COLORS[0]),
                ZoneTimeEntry(2, 0, 440L, 39.3f, TelemetryZoneMath.ZONE_COLORS[1]),
                ZoneTimeEntry(3, 0, 0L, 0f, TelemetryZoneMath.ZONE_COLORS[2]),
                ZoneTimeEntry(4, 0, 0L, 0f, TelemetryZoneMath.ZONE_COLORS[3]),
                ZoneTimeEntry(5, 0, 0L, 0f, TelemetryZoneMath.ZONE_COLORS[4])
            )
        )
        val sparklineHrThresholds = SparklineZoneThresholds(
            cutoffs = listOf(139f, 151f, 164f, 176f),
            zoneColors = listOf(TTColor.Zone1, TTColor.Zone2, TTColor.Zone3, TTColor.Zone4, TTColor.Zone5)
        )
        val sparklinePwrThresholds = SparklineZoneThresholds(
            cutoffs = listOf(151f, 206f, 248f, 289f, 324f, 405f),
            zoneColors = listOf(
                TTColor.Zone1, TTColor.Zone2, TTColor.Zone3, TTColor.Zone4,
                TTColor.Zone5, TTColor.Zone6, TTColor.Zone7
            )
        )
        val sparklineWPrimeThresholds = SparklineZoneThresholds(
            cutoffs = listOf(2.0f, 5.0f, 10.0f, 16.0f),
            zoneColors = listOf(TTColor.Zone5, TTColor.Zone4, TTColor.Zone3, TTColor.Zone2, TTColor.Zone1),
            invertedPolarity = false,
            exclusiveUpperCutoffs = true
        )
        val plainOptions = ZoneDisplayOptions(
            showBackground = false,
            showLeftBar = true,
            showRightBar = false,
            showTextColor = false
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = true, setWindowColors = false) {
                Column(
                    modifier = Modifier
                        .width(460.dp)
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(10.dp)
                        .testTag("att10831_amoled_parity_root"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "AMOLED — Canonical Z1..Z6 Parity & Z7 Dark Fallback",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Workout Details HR (Z1+Z2) + Adjacent Marginal Histogram",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TelemetryMetricGraph(
                        pathPoints = hrPoints,
                        metricType = TelemetryMetricType.HEART_RATE,
                        currentDistance = 1200.0,
                        onDistanceSelected = {},
                        bSportType = BSportType.RUN,
                        hrZoneThresholds = hrThresholds,
                        zoneDistribution = z1Z2Distribution,
                        zoneDisplayMode = ZoneCardDisplayMode.FIVE_ZONES,
                        enableGestures = false,
                        modifier = Modifier.testTag("att10831_amoled_hr_graph")
                    )
                    HorizontalDivider()
                    Text(
                        text = "Workout Details Power (Z1..Z7 — Zone7StrokeDark Fallback on Black)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TelemetryMetricGraph(
                        pathPoints = pwrPoints,
                        metricType = TelemetryMetricType.POWER,
                        currentDistance = 2400.0,
                        onDistanceSelected = {},
                        bSportType = BSportType.BIKE,
                        powerZoneThresholds = pwrThresholds,
                        enableGestures = false,
                        modifier = Modifier.testTag("att10831_amoled_pwr_graph")
                    )
                    HorizontalDivider()
                    Text(
                        text = "Live Cockpit Sparklines (HR Z1+Z2, W'bal, Power Z1..Z7)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SensorFieldView(
                            fieldState = SensorFieldState(
                                configHash = 11,
                                sensorFieldId = 11,
                                rowNr = 0,
                                colNr = 0,
                                viewSize = ViewSize.NORMAL,
                                label = "HR",
                                filterDescription = "Inst.",
                                value = "134",
                                units = "bpm",
                                zoneColor = TTColor.Zone1,
                                zoneDisplayOptions = plainOptions,
                                sensorType = SensorType.HR,
                                showGraph = true,
                                sparklineSamples = listOf(118f, 128f, 138f, 146f, 149f, 141f, 134f),
                                sparklineSpanSeconds = 300,
                                graphColor = "DYNAMIC_ZONE",
                                sparklineZoneThresholds = sparklineHrThresholds
                            ),
                            screenMode = ScreenMode.TRACKING,
                            modifier = Modifier
                                .weight(1f)
                                .height(136.dp)
                                .testTag("att10831_amoled_hr_sparkline")
                        )
                        SensorFieldView(
                            fieldState = SensorFieldState(
                                configHash = 12,
                                sensorFieldId = 12,
                                rowNr = 0,
                                colNr = 1,
                                viewSize = ViewSize.NORMAL,
                                label = "W'bal",
                                filterDescription = "Inst.",
                                value = "18.0",
                                units = "kJ",
                                zoneColor = TTColor.Zone1,
                                zoneDisplayOptions = plainOptions,
                                wPrimeBatteryState = WPrimeBatteryMath.calculateBatteryState(18.0, 20.0, 1000L, 1000L),
                                sensorType = SensorType.W_PRIME_BAL,
                                showBar = true,
                                showGraph = true,
                                sparklineSamples = listOf(13.0f, 14.5f, 16.5f, 17.5f, 18.0f),
                                sparklineSpanSeconds = 300,
                                graphColor = "DYNAMIC_ZONE",
                                sparklineZoneThresholds = sparklineWPrimeThresholds,
                                sparklineYAxisMin = 0f,
                                sparklineYAxisMax = 20f
                            ),
                            screenMode = ScreenMode.TRACKING,
                            modifier = Modifier
                                .weight(1f)
                                .height(136.dp)
                                .testTag("att10831_amoled_wprime_sparkline")
                        )
                        SensorFieldView(
                            fieldState = SensorFieldState(
                                configHash = 13,
                                sensorFieldId = 13,
                                rowNr = 0,
                                colNr = 2,
                                viewSize = ViewSize.NORMAL,
                                label = "Power",
                                filterDescription = "Inst.",
                                value = "460",
                                units = "W",
                                zoneColor = TTColor.Zone7,
                                zoneDisplayOptions = plainOptions,
                                sensorType = SensorType.POWER,
                                showGraph = true,
                                sparklineSamples = listOf(140f, 190f, 240f, 300f, 380f, 460f),
                                sparklineSpanSeconds = 300,
                                graphColor = "DYNAMIC_ZONE",
                                sparklineZoneThresholds = sparklinePwrThresholds
                            ),
                            screenMode = ScreenMode.TRACKING,
                            modifier = Modifier
                                .weight(1f)
                                .height(136.dp)
                                .testTag("att10831_amoled_pwr_sparkline")
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val amoledHrBmp = composeTestRule.onNodeWithTag("att10831_amoled_hr_graph").captureToImage().asAndroidBitmap()
        val amoledPwrBmp = composeTestRule.onNodeWithTag("att10831_amoled_pwr_graph").captureToImage().asAndroidBitmap()
        val amoledWPrimeBmp = composeTestRule.onNodeWithTag("att10831_amoled_wprime_sparkline").captureToImage().asAndroidBitmap()

        assertTrue("AMOLED Z1+Z2 HR graph must render canonical TTColor.Zone1 (#7FFF00)", bitmapContainsColorNear(amoledHrBmp, TTColor.Zone1, tolerance = 24))
        assertTrue("AMOLED Z1+Z2 HR graph must render canonical TTColor.Zone2 (#008000)", bitmapContainsColorNear(amoledHrBmp, TTColor.Zone2, tolerance = 24))
        assertTrue("AMOLED Power graph must render Zone7StrokeDark contrast fallback", bitmapContainsColorNear(amoledPwrBmp, TTColor.Zone7StrokeDark, tolerance = 28))
        assertTrue("AMOLED W'bal tile must render canonical TTColor.Zone1 (#7FFF00)", bitmapContainsColorNear(amoledWPrimeBmp, TTColor.Zone1, tolerance = 24))

        val compositeBmp = composeTestRule.onNodeWithTag("att10831_amoled_parity_root").captureToImage().asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = compositeBmp,
            trackedRelativePath = ATT10831_AMOLED_SCREENSHOT_REL_PATH
        )
        assertTrue("Rule 8.5 AMOLED parity screenshot must exist", outFile.exists() && outFile.length() > 5_000L)
    }

    /**
     * TST-UI-2821.1 / Rule 8.5 (ATT-10238): Verifies refactored [TelemetryMetricGraph] with
     * polymorphic [MetricChartSpec] and unified [drawMarginalZoneDistribution] across Light, Dark,
     * and AMOLED themes for a realistic Z1+Z2 HR scenario alongside both Portrait inline marginal
     * bars and Landscape [AlignedMarginalZoneDistribution] (canonical `#7FFF00` Z1 vs `#008000` Z2).
     */
    @Tst("TST-UI-2821.1")
    @Test
    fun renderAtt10238Z1Z2MarginalParity_lightDarkAmoled_tstUi2821_1() {
        val hrThresholds = HeartRateZoneThresholds(139, 151, 164, 176)
        val hrPoints = listOf(
            PathPoint(distance = 0.0, latLng = ORIGIN, timeSec = 0L, hr = 96),
            PathPoint(distance = 400.0, latLng = ORIGIN, timeSec = 140L, hr = 122),
            PathPoint(distance = 800.0, latLng = ORIGIN, timeSec = 280L, hr = 135),
            PathPoint(distance = 1200.0, latLng = ORIGIN, timeSec = 420L, hr = 143),
            PathPoint(distance = 1600.0, latLng = ORIGIN, timeSec = 560L, hr = 149),
            PathPoint(distance = 2000.0, latLng = ORIGIN, timeSec = 700L, hr = 144),
            PathPoint(distance = 2400.0, latLng = ORIGIN, timeSec = 840L, hr = 131)
        )
        val z1Z2Distribution = ZoneDistributionData(
            totalActiveTimeSec = 840L,
            entries = listOf(
                ZoneTimeEntry(1, 0, 504L, 60f, TTColor.Zone1),
                ZoneTimeEntry(2, 0, 336L, 40f, TTColor.Zone2),
                ZoneTimeEntry(3, 0, 0L, 0f, TTColor.Zone3),
                ZoneTimeEntry(4, 0, 0L, 0f, TTColor.Zone4),
                ZoneTimeEntry(5, 0, 0L, 0f, TTColor.Zone5)
            )
        )
        val bands = TelemetryZoneMath.calculateHeartRateZoneBands(hrThresholds, 91.0, 154.0)

        composeTestRule.setContent {
            Column(
                modifier = Modifier
                    .width(680.dp)
                    .background(Color(0xFF777777))
                    .padding(6.dp)
                    .testTag("att10238_parity_root"),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    Triple("Light — Z1+Z2 Curve + Unified Marginal Bars", false, false),
                    Triple("Dark — Z1+Z2 Curve + Unified Marginal Bars", true, false),
                    Triple("AMOLED — Z1+Z2 Curve + Unified Marginal Bars", true, true)
                ).forEachIndexed { idx, (label, isDark, isAmoled) ->
                    ATrainingTrackerTheme(darkTheme = isDark, amoled = isAmoled, setWindowColors = false) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surface)
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                TelemetryMetricGraph(
                                    pathPoints = hrPoints,
                                    metricType = TelemetryMetricType.HEART_RATE,
                                    currentDistance = 1200.0,
                                    onDistanceSelected = {},
                                    bSportType = BSportType.RUN,
                                    hrZoneThresholds = hrThresholds,
                                    zoneDistribution = z1Z2Distribution,
                                    zoneDisplayMode = ZoneCardDisplayMode.FIVE_ZONES,
                                    enableGestures = false,
                                    headerTitle = "Heart Rate (Z1+Z2)",
                                    modifier = Modifier
                                        .weight(0.68f)
                                        .testTag("att10238_graph_$idx")
                                )
                                AlignedMarginalZoneDistribution(
                                    zoneDistribution = z1Z2Distribution,
                                    zoneDisplayMode = ZoneCardDisplayMode.FIVE_ZONES,
                                    zoneBands = bands,
                                    dataMin = 91.0,
                                    dataMax = 154.0,
                                    metricType = TelemetryMetricType.HEART_RATE,
                                    thresholdDashes = listOf(139.0, 151.0),
                                    modifier = Modifier
                                        .weight(0.32f)
                                        .testTag("att10238_marginal_$idx")
                                )
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        for (idx in 0..2) {
            val graphBmp = composeTestRule.onNodeWithTag("att10238_graph_$idx").captureToImage().asAndroidBitmap()
            val marginalBmp = composeTestRule.onNodeWithTag("att10238_marginal_$idx").captureToImage().asAndroidBitmap()
            assertTrue("Theme $idx graph must contain canonical Z1 (#7FFF00)", bitmapContainsColorNear(graphBmp, TTColor.Zone1, tolerance = 24))
            assertTrue("Theme $idx graph must contain canonical Z2 (#008000)", bitmapContainsColorNear(graphBmp, TTColor.Zone2, tolerance = 24))
            assertTrue("Theme $idx marginal pane must contain canonical Z1 (#7FFF00)", bitmapContainsColorNear(marginalBmp, TTColor.Zone1, tolerance = 35))
            assertTrue("Theme $idx marginal pane must contain canonical Z2 (#008000)", bitmapContainsColorNear(marginalBmp, TTColor.Zone2, tolerance = 35))
        }

        val compositeBmp = composeTestRule.onNodeWithTag("att10238_parity_root").captureToImage().asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = compositeBmp,
            trackedRelativePath = ATT10238_SCREENSHOT_REL_PATH
        )
        assertTrue("Rule 8.5 ATT-10238 screenshot must exist", outFile.exists() && outFile.length() > 5_000L)
    }
}
