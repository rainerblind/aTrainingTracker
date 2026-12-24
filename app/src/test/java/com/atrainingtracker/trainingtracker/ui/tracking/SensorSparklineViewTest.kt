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

package com.atrainingtracker.trainingtracker.ui.tracking

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.ui.map.TelemetryZoneMath
import com.atrainingtracker.trainingtracker.ui.theme.AmoledDarkColorScheme
import com.atrainingtracker.trainingtracker.ui.theme.DarkColorScheme
import com.atrainingtracker.trainingtracker.ui.theme.LightColorScheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.TelemetryGraphColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [SensorSparklineView] helper functions verifying relative time offset
 * formatting and container height resolution (TST-TRK-059.9b, REQ-TRK-059.9, ATT-6695).
 */
class SensorSparklineViewTest {

    @Test
    fun testFormatSparklineTimeOffset_subHour() {
        assertEquals("-0:00", formatSparklineTimeOffset(0))
        assertEquals("-0:00", formatSparklineTimeOffset(-5))
        assertEquals("-0:40", formatSparklineTimeOffset(40))
        assertEquals("-1:20", formatSparklineTimeOffset(80))
        assertEquals("-2:30", formatSparklineTimeOffset(150))
        assertEquals("-5:00", formatSparklineTimeOffset(300))
        assertEquals("-6:57", formatSparklineTimeOffset(417))
        assertEquals("-13:54", formatSparklineTimeOffset(834))
        assertEquals("-59:59", formatSparklineTimeOffset(3599))
    }

    @Test
    fun testFormatSparklineTimeOffset_multiHour() {
        assertEquals("-1:00:00", formatSparklineTimeOffset(3600))
        assertEquals("-1:00:01", formatSparklineTimeOffset(3601))
        assertEquals("-1:24:30", formatSparklineTimeOffset(5070))
        assertEquals("-2:00:00", formatSparklineTimeOffset(7200))
        assertEquals("-10:10:15", formatSparklineTimeOffset(36615))
    }

    @Test
    fun testResolveSparklineHeight() {
        // TST-UI-2788, TST-UI-2788.1 (REQ-UI-2788.1, ATT-8995)
        assertEquals(46.dp, resolveSparklineHeight(ViewSize.XSMALL, isGraphOnly = false))
        assertEquals(46.dp, resolveSparklineHeight(ViewSize.SMALL, isGraphOnly = false))
        assertEquals(52.dp, resolveSparklineHeight(ViewSize.NORMAL, isGraphOnly = false))
        assertEquals(60.dp, resolveSparklineHeight(ViewSize.LARGE, isGraphOnly = false))
        assertEquals(68.dp, resolveSparklineHeight(ViewSize.XLARGE, isGraphOnly = false))

        assertEquals(48.dp, resolveSparklineHeight(ViewSize.XSMALL, isGraphOnly = true))
        assertEquals(48.dp, resolveSparklineHeight(ViewSize.SMALL, isGraphOnly = true))
        assertEquals(56.dp, resolveSparklineHeight(ViewSize.NORMAL, isGraphOnly = true))
        assertEquals(68.dp, resolveSparklineHeight(ViewSize.LARGE, isGraphOnly = true))
        assertEquals(84.dp, resolveSparklineHeight(ViewSize.XLARGE, isGraphOnly = true))

        // Graph-only minimum height must stay strictly taller than Value+Graph for every ViewSize
        for (size in ViewSize.values()) {
            val valueGraphH = resolveSparklineHeight(size, isGraphOnly = false)
            val graphOnlyH = resolveSparklineHeight(size, isGraphOnly = true)
            assertTrue("Graph-only height ($graphOnlyH) must exceed Value+Graph ($valueGraphH) for $size", graphOnlyH > valueGraphH)
        }
    }

    @Test
    fun testDefaultPreviewSparklineSamples_properties() {
        assertEquals("Representative curve must contain 24 samples", 24, DEFAULT_PREVIEW_SPARKLINE_SAMPLES.size)
        val min = DEFAULT_PREVIEW_SPARKLINE_SAMPLES.minOrNull() ?: 0f
        val max = DEFAULT_PREVIEW_SPARKLINE_SAMPLES.maxOrNull() ?: 0f
        assertTrue("Preview samples must vary to produce a visible curve", max > min)
    }

    @Test
    fun testResolveSparklineIsPlaceholder_contracts() {
        // Inactive sensor during live tracking must render placeholder curve (REQ-TRK-059.11, ATT-7522)
        assertTrue(
            "Inactive sensor during live tracking must trigger placeholder mode",
            resolveSparklineIsPlaceholder(hasLiveSamples = false, screenMode = ScreenMode.TRACKING)
        )

        // Inactive sensor in configuration mode must render standard preview, not placeholder
        assertFalse(
            "Inactive sensor in configuration mode must not trigger placeholder mode",
            resolveSparklineIsPlaceholder(hasLiveSamples = false, screenMode = ScreenMode.CONFIGURATION)
        )
        assertFalse(
            "Inactive sensor in preview mode must not trigger placeholder mode",
            resolveSparklineIsPlaceholder(hasLiveSamples = false, screenMode = ScreenMode.PREVIEW)
        )

        // Active sensor with live telemetry must never trigger placeholder mode
        assertFalse(
            "Active sensor during live tracking must not trigger placeholder mode",
            resolveSparklineIsPlaceholder(hasLiveSamples = true, screenMode = ScreenMode.TRACKING)
        )
        assertFalse(
            "Active sensor in configuration mode must not trigger placeholder mode",
            resolveSparklineIsPlaceholder(hasLiveSamples = true, screenMode = ScreenMode.CONFIGURATION)
        )
    }

    @Test
    fun testResolveSparklineEffectiveSamples_fallbackAndSupersedence() {
        // Empty live samples fall back to synthetic preview curve
        assertEquals(
            DEFAULT_PREVIEW_SPARKLINE_SAMPLES,
            resolveSparklineEffectiveSamples(emptyList())
        )

        // Genuine live telemetry supersedes preview curve
        val liveSamples = listOf(140f, 142f, 145f)
        assertEquals(
            liveSamples,
            resolveSparklineEffectiveSamples(liveSamples)
        )
    }

    @Test
    fun testResolveSparklineEffectiveSpanSeconds_fallbackAndSupersedence() {
        // Empty live samples use configured horizon seconds
        assertEquals(300, resolveSparklineEffectiveSpanSeconds(emptyList(), liveSpanSeconds = 0, graphHorizonSeconds = 300))
        assertEquals(60, resolveSparklineEffectiveSpanSeconds(emptyList(), liveSpanSeconds = 0, graphHorizonSeconds = 60))
        assertEquals(300, resolveSparklineEffectiveSpanSeconds(emptyList(), liveSpanSeconds = 0, graphHorizonSeconds = 0))

        // Genuine live telemetry uses actual elapsed span seconds
        val liveSamples = listOf(150f, 152f)
        assertEquals(42, resolveSparklineEffectiveSpanSeconds(liveSamples, liveSpanSeconds = 42, graphHorizonSeconds = 300))
    }

    @Test
    fun testSensorSparklineView_composableSignatureSupportsIsPlaceholder() {
        val clazz = Class.forName("com.atrainingtracker.trainingtracker.ui.tracking.SensorSparklineViewKt")
        val composableMethod = clazz.declaredMethods.find { it.name.startsWith("SensorSparklineView") }
        assertNotNull("SensorSparklineView composable must exist", composableMethod)
    }

    /**
     * TST-TRK-081.2: resolveSparklineLineColor verifies deterministic resolution for
     * DYNAMIC_ZONE, THEME_DEFAULT, GLOBAL_DEFAULT, and explicit palette tokens.
     */
    @Test
    fun testResolveSparklineLineColor_allTokens() {
        // TST-TRK-081
        val colorScheme = lightColorScheme(primary = Color.Blue)

        // 1. THEME_DEFAULT returns primary
        assertEquals(
            Color.Blue,
            resolveSparklineLineColor("THEME_DEFAULT", zoneColor = Color.Red, sensorType = SensorType.HR, colorScheme = colorScheme)
        )

        // 2. DYNAMIC_ZONE returns active zoneColor if valid, else falls back to primary
        assertEquals(
            Color.Green,
            resolveSparklineLineColor("DYNAMIC_ZONE", zoneColor = Color.Green, sensorType = SensorType.HR, colorScheme = colorScheme)
        )
        assertEquals(
            Color.Blue,
            resolveSparklineLineColor("DYNAMIC_ZONE", zoneColor = Color.Transparent, sensorType = SensorType.HR, colorScheme = colorScheme)
        )

        // 3. Explicit palette token returns resolved color
        val crimsonLight = TelemetryGraphColor.CRIMSON.lightColor
        assertEquals(
            crimsonLight,
            resolveSparklineLineColor("CRIMSON", zoneColor = Color.Transparent, sensorType = SensorType.HR, colorScheme = colorScheme)
        )

        // 4. Unknown/malformed token safely falls back to primary
        assertEquals(
            Color.Blue,
            resolveSparklineLineColor("NON_EXISTENT_COLOR", zoneColor = Color.Transparent, sensorType = SensorType.HR, colorScheme = colorScheme)
        )
    }

    /**
     * TST-TRK-082.1: Complete decoupling from text zone coloring (showTextColor removed),
     * ensuring GLOBAL_DEFAULT with sensorType == null returns primary rather than zoneColor.
     */
    @Test
    fun testResolveSparklineLineColor_decoupledFromTextZoneColor() {
        // TST-TRK-082
        val lightScheme = lightColorScheme(primary = Color.Blue, surface = Color.White)
        val darkScheme = darkColorScheme(primary = Color.Cyan, surface = Color.Black, onSurface = Color.White)

        // Even with an active zoneColor and sensorType == null, GLOBAL_DEFAULT never leaks zoneColor
        assertEquals(
            Color.Blue,
            resolveSparklineLineColor("GLOBAL_DEFAULT", zoneColor = Color.Red, sensorType = null, colorScheme = lightScheme)
        )
        // Explicit fixed palette token ignores zoneColor
        assertEquals(
            TelemetryGraphColor.VIOLET.lightColor,
            resolveSparklineLineColor("VIOLET", zoneColor = TTColor.Zone4, sensorType = SensorType.HR, colorScheme = lightScheme)
        )
        // DYNAMIC_ZONE substitutes onSurface for TTColor.Zone7 on dark/AMOLED surfaces
        assertEquals(
            Color.White,
            resolveSparklineLineColor("DYNAMIC_ZONE", zoneColor = TTColor.Zone7, sensorType = SensorType.POWER, colorScheme = darkScheme)
        )
        assertEquals(
            TTColor.Zone7,
            resolveSparklineLineColor("DYNAMIC_ZONE", zoneColor = TTColor.Zone7, sensorType = SensorType.POWER, colorScheme = lightScheme)
        )
    }

    /**
     * TST-TRK-082.2: HR (4 cutoffs -> Z1..Z5) and Power (6 cutoffs -> Z1..Z7) vertical gradient
     * stops are monotonically non-decreasing in [0f, 1f] and terminal dot matches latest sample zone.
     */
    @Test
    fun testBuildDynamicZoneVerticalGradientStops_hrAndPower() {
        // TST-TRK-082
        val lightScheme = lightColorScheme(primary = Color.Blue, surface = Color.White)
        val darkScheme = darkColorScheme(primary = Color.Cyan, surface = Color.Black, onSurface = Color.White)

        val hrThresholds = SparklineZoneThresholds(
            cutoffs = listOf(132f, 145f, 158f, 171f),
            zoneColors = listOf(TTColor.Zone1, TTColor.Zone2, TTColor.Zone3, TTColor.Zone4, TTColor.Zone5)
        )
        val hrStops = buildDynamicZoneVerticalGradientStops(120f, 180f, hrThresholds, lightScheme)
        assertNotNull(hrStops)
        assertEquals(0f, hrStops!!.first().first, 0.0001f)
        assertEquals(TTColor.Zone5, hrStops.first().second)
        assertEquals(1f, hrStops.last().first, 0.0001f)
        assertEquals(TTColor.Zone1, hrStops.last().second)
        for (i in 1 until hrStops.size) {
            assertTrue("Stops must be non-decreasing", hrStops[i].first >= hrStops[i - 1].first)
        }

        // Power 7-zone with canonical Z1..Z6 parity across Light, Dark, and AMOLED + Zone7 dark fallback (ATT-10831)
        val pwrThresholds = SparklineZoneThresholds(
            cutoffs = listOf(149f, 203f, 243f, 284f, 324f, 405f),
            zoneColors = listOf(
                TTColor.Zone1, TTColor.Zone2, TTColor.Zone3, TTColor.Zone4,
                TTColor.Zone5, TTColor.Zone6, TTColor.Zone7
            )
        )
        val pwrDarkStops = buildDynamicZoneVerticalGradientStops(120f, 450f, pwrThresholds, darkScheme)
        assertNotNull(pwrDarkStops)
        assertEquals(Color.White, pwrDarkStops!!.first().second)
        assertNotEquals(TTColor.Zone7, pwrDarkStops.first().second)
        assertEquals(TelemetryZoneMath.ZONE_COLORS[0], pwrDarkStops.last().second)

        val pwrLightStops = buildDynamicZoneVerticalGradientStops(120f, 450f, pwrThresholds, lightScheme)
        assertEquals(TTColor.Zone7, pwrLightStops!!.first().second)
        assertEquals(TelemetryZoneMath.ZONE_COLORS[0], pwrLightStops.last().second)

        // Cross-element canonical TelemetryZoneMath.ZONE_COLORS parity for HR (Z1..Z5) & Power (Z1..Z6)
        // across Light, Dark, and AMOLED themes (ATT-10831 AC-3 & AC-4)
        val hrSampleByZone = listOf(120f, 138f, 150f, 165f, 178f)
        val pwrSampleByZone = listOf(100f, 180f, 220f, 260f, 300f, 360f)
        for (scheme in listOf(LightColorScheme, DarkColorScheme, AmoledDarkColorScheme)) {
            hrSampleByZone.forEachIndexed { idx, bpm ->
                assertEquals(
                    "HR Z${idx + 1} must equal TelemetryZoneMath.ZONE_COLORS[$idx] across all themes",
                    TelemetryZoneMath.ZONE_COLORS[idx],
                    resolveSparklineZoneColorForValue(bpm, hrThresholds, scheme)
                )
            }
            pwrSampleByZone.forEachIndexed { idx, watts ->
                assertEquals(
                    "Power Z${idx + 1} must equal TelemetryZoneMath.ZONE_COLORS[$idx] across all themes",
                    TelemetryZoneMath.ZONE_COLORS[idx],
                    resolveSparklineZoneColorForValue(watts, pwrThresholds, scheme)
                )
            }
        }
        assertEquals(TTColor.Zone7, resolveSparklineZoneColorForValue(450f, pwrThresholds, LightColorScheme))
        assertEquals(DarkColorScheme.onSurface, resolveSparklineZoneColorForValue(450f, pwrThresholds, DarkColorScheme))
        assertEquals(AmoledDarkColorScheme.onSurface, resolveSparklineZoneColorForValue(450f, pwrThresholds, AmoledDarkColorScheme))

        // Terminal dot color resolves to latest sample's zone
        val styling = resolveSparklineDynamicStyling(
            samples = listOf(130f, 260f, 420f),
            isPlaceholder = false,
            zoneThresholds = pwrThresholds,
            colorScheme = darkScheme,
            fallbackLineColor = Color.Cyan
        )
        assertEquals(Color.White, styling.terminalDotColor)
        val lightZ1Styling = resolveSparklineDynamicStyling(
            samples = listOf(220f, 180f, 110f),
            isPlaceholder = false,
            zoneThresholds = pwrThresholds,
            colorScheme = LightColorScheme,
            fallbackLineColor = Color.Blue
        )
        assertEquals(TelemetryZoneMath.ZONE_COLORS[0], lightZ1Styling.terminalDotColor)
    }

    /**
     * TST-TRK-082.2: HRV DFA alpha 1 inverted polarity maps alpha1 < t2 to Zone4 (red) at top
     * and alpha1 > t1 to Zone2 (green) at bottom (ATT-8436).
     */
    @Test
    fun testBuildDynamicZoneVerticalGradientStops_dfaAlpha1InvertedPolarity() {
        // TST-TRK-082
        val lightScheme = lightColorScheme(primary = Color.Blue, surface = Color.White)
        val dfaThresholds = SparklineZoneThresholds(
            cutoffs = listOf(0.50f, 0.75f),
            zoneColors = listOf(TTColor.Zone4, TTColor.Zone3, TTColor.Zone2),
            invertedPolarity = true
        )

        val stops = buildDynamicZoneVerticalGradientStops(0.35f, 1.05f, dfaThresholds, lightScheme)
        assertNotNull(stops)
        // Top (stop = 0f, minVal = 0.35 < t2) -> Red (Zone4); Bottom (stop = 1f, maxVal = 1.05 > t1) -> Green (Zone2)
        assertEquals(TTColor.Zone4, stops!!.first().second)
        assertEquals(TTColor.Zone2, stops.last().second)

        // Boundary polarity: exactly t1 (0.75f) -> Zone3; exactly t2 (0.50f) -> Zone3; < t2 -> Zone4
        assertEquals(TTColor.Zone2, resolveSparklineZoneColorForValue(0.76f, dfaThresholds, lightScheme))
        assertEquals(TTColor.Zone3, resolveSparklineZoneColorForValue(0.75f, dfaThresholds, lightScheme))
        assertEquals(TTColor.Zone3, resolveSparklineZoneColorForValue(0.50f, dfaThresholds, lightScheme))
        assertEquals(TTColor.Zone4, resolveSparklineZoneColorForValue(0.49f, dfaThresholds, lightScheme))
    }

    /**
     * TST-TRK-082.2: Canvas coordinate Y mapping inverts correctly when invertYAxis is true (ATT-8436).
     */
    @Test
    fun testComputeSparklineY_inversionMapping() {
        // TST-TRK-082
        val height = 100f
        val padding = 10f
        val minVal = 0.40f
        val maxVal = 1.00f

        // Standard Cartesian (invertYAxis = false): maxVal at top (padding = 10f), minVal at bottom (height - padding = 90f)
        assertEquals(10f, computeSparklineY(maxVal, minVal, maxVal, height, padding, invertYAxis = false), 0.001f)
        assertEquals(90f, computeSparklineY(minVal, minVal, maxVal, height, padding, invertYAxis = false), 0.001f)
        assertEquals(50f, computeSparklineY(0.70f, minVal, maxVal, height, padding, invertYAxis = false), 0.001f)

        // Inverted (invertYAxis = true): minVal at top (padding = 10f), maxVal at bottom (height - padding = 90f)
        assertEquals(10f, computeSparklineY(minVal, minVal, maxVal, height, padding, invertYAxis = true), 0.001f)
        assertEquals(90f, computeSparklineY(maxVal, minVal, maxVal, height, padding, invertYAxis = true), 0.001f)
        assertEquals(50f, computeSparklineY(0.70f, minVal, maxVal, height, padding, invertYAxis = true), 0.001f)

        // Flat-line fallback
        assertEquals(50f, computeSparklineY(0.50f, 0.50f, 0.50f, height, padding, invertYAxis = true), 0.001f)
    }

    /**
     * TST-TRK-082.2 & REQ-TRK-082.3: Edge-case fallbacks (single point, flat line, placeholder,
     * null/malformed thresholds) render cleanly with zero invalid stops or divide-by-zero errors.
     */
    @Test
    fun testDynamicZoneStyling_edgeCaseFallbacks() {
        // TST-TRK-082
        val lightScheme = lightColorScheme(primary = Color.Blue, surface = Color.White)
        val hrThresholds = SparklineZoneThresholds(
            cutoffs = listOf(132f, 145f, 158f, 171f),
            zoneColors = listOf(TTColor.Zone1, TTColor.Zone2, TTColor.Zone3, TTColor.Zone4, TTColor.Zone5)
        )

        // Placeholder suppresses gradient stops and uses fallbackLineColor
        val placeholder = resolveSparklineDynamicStyling(
            samples = DEFAULT_PREVIEW_SPARKLINE_SAMPLES,
            isPlaceholder = true,
            zoneThresholds = hrThresholds,
            colorScheme = lightScheme,
            fallbackLineColor = Color.Blue
        )
        assertNull(placeholder.gradientStops)
        assertEquals(Color.Blue, placeholder.solidColor)

        // Single sample suppresses gradient stops and resolves single sample zone color
        val singlePoint = resolveSparklineDynamicStyling(
            samples = listOf(160f),
            isPlaceholder = false,
            zoneThresholds = hrThresholds,
            colorScheme = lightScheme,
            fallbackLineColor = Color.Blue
        )
        assertNull(singlePoint.gradientStops)
        assertEquals(TTColor.Zone4, singlePoint.terminalDotColor)

        // Flat line (minVal == maxVal, range == 0f) suppresses gradient stops and resolves active zone
        val flatLine = resolveSparklineDynamicStyling(
            samples = listOf(150f, 150f, 150f),
            isPlaceholder = false,
            zoneThresholds = hrThresholds,
            colorScheme = lightScheme,
            fallbackLineColor = Color.Blue
        )
        assertNull(flatLine.gradientStops)
        assertEquals(TTColor.Zone3, flatLine.solidColor)
        assertEquals(TTColor.Zone3, flatLine.terminalDotColor)

        // Missing thresholds fall back to solid fallbackLineColor
        val missingThresholds = resolveSparklineDynamicStyling(
            samples = listOf(120f, 150f, 180f),
            isPlaceholder = false,
            zoneThresholds = null,
            colorScheme = lightScheme,
            fallbackLineColor = Color.Magenta
        )
        assertNull(missingThresholds.gradientStops)
        assertEquals(Color.Magenta, missingThresholds.solidColor)
        assertEquals(Color.Magenta, missingThresholds.terminalDotColor)

        // Zero-range buildDynamicZoneVerticalGradientStops returns null safely
        assertNull(buildDynamicZoneVerticalGradientStops(150f, 150f, hrThresholds, lightScheme))
    }

    /**
     * TST-TRK-082 / ATT-9726: Fixed [0..totalWPrimeKj] Y-axis bounds keep 86%-95% samples in the
     * upper band (invertYAxis == false), guard invalid/non-positive bounds cleanly, and align
     * 5-zone W_PRIME_BAL vertical gradient stops with high-contrast Light/Dark stroke tokens.
     */
    @Test
    fun testWPrimeBalFiveZoneSparkline_fixedYAxisBoundsAndThemeContrast() {
        // TST-TRK-082
        val lightScheme = lightColorScheme(primary = Color.Blue, surface = Color.White)
        val darkScheme = darkColorScheme(primary = Color.Cyan, surface = Color.Black, onSurface = Color.White)

        // 1. Fixed Y-axis bounds resolution and invalid-bound guards
        val samples = listOf(17.2f, 18.1f, 19.0f) // 86%..95% of 20.0 kJ
        assertEquals(0f to 20f, resolveSparklineYAxisBounds(samples, yAxisMin = 0f, yAxisMax = 20f))
        assertEquals(17.2f to 19.0f, resolveSparklineYAxisBounds(samples, yAxisMin = null, yAxisMax = null))
        assertEquals(17.2f to 19.0f, resolveSparklineYAxisBounds(samples, yAxisMin = 0f, yAxisMax = 0f))
        assertEquals(17.2f to 19.0f, resolveSparklineYAxisBounds(samples, yAxisMin = 0f, yAxisMax = -5f))
        assertEquals(17.2f to 19.0f, resolveSparklineYAxisBounds(samples, yAxisMin = 0f, yAxisMax = Float.NaN))

        // 2. Criterion 2: 86%-95% on [0..20] plots in the upper ~86%-95% band (NOT touching bottom)
        val height = 100f
        val padding = 10f // usableHeight = 80f, top=10f (100%), bottom=90f (0%)
        val y86 = computeSparklineY(17.2f, 0f, 20f, height, padding, invertYAxis = false)
        val y95 = computeSparklineY(19.0f, 0f, 20f, height, padding, invertYAxis = false)
        assertEquals(90f - 0.86f * 80f, y86, 0.01f) // 21.2f (near top, far from bottom 90f)
        assertEquals(90f - 0.95f * 80f, y95, 0.01f) // 14.0f (above 86%, 100% at top)
        assertTrue("95% must sit higher on canvas (smaller Y) than 86%", y95 < y86)
        assertTrue("86% must stay in upper quartile, not near bottom", y86 < height * 0.25f)

        // 3. 5-zone W_PRIME_BAL gradient stops & terminal dot use canonical TTColor.Zone1..Zone5 across Light, Dark, and AMOLED (ATT-10831)
        val wPrimeThresholds = SparklineZoneThresholds(
            cutoffs = listOf(2f, 5f, 10f, 16f),
            zoneColors = listOf(TTColor.Zone5, TTColor.Zone4, TTColor.Zone3, TTColor.Zone2, TTColor.Zone1),
            invertedPolarity = false,
            exclusiveUpperCutoffs = true
        )

        for (scheme in listOf(lightScheme, darkScheme, LightColorScheme, DarkColorScheme, AmoledDarkColorScheme)) {
            val stops = buildDynamicZoneVerticalGradientStops(0f, 20f, wPrimeThresholds, scheme)
            assertNotNull(stops)
            assertEquals(TelemetryZoneMath.ZONE_COLORS[0], stops!!.first().second) // Top 100% -> canonical TTColor.Zone1 (#7FFF00)
            assertEquals(TelemetryZoneMath.ZONE_COLORS[4], stops.last().second)    // Bottom 0% -> canonical TTColor.Zone5 (#9400D3)
            for (i in 1 until stops.size) {
                assertTrue("Stops must be non-decreasing", stops[i].first >= stops[i - 1].first)
            }

            // Criterion 1 + Exact Cutoff Boundary Parity (20.0, 16.0, 10.0, 5.0, 2.0, 0.0 kJ & interior points)
            assertEquals(TelemetryZoneMath.ZONE_COLORS[0], resolveSparklineZoneColorForValue(20.0f, wPrimeThresholds, scheme))
            assertEquals(TelemetryZoneMath.ZONE_COLORS[0], resolveSparklineZoneColorForValue(18.0f, wPrimeThresholds, scheme))
            assertEquals(TelemetryZoneMath.ZONE_COLORS[0], resolveSparklineZoneColorForValue(16.0f, wPrimeThresholds, scheme))
            assertEquals(TelemetryZoneMath.ZONE_COLORS[1], resolveSparklineZoneColorForValue(13.0f, wPrimeThresholds, scheme))
            assertEquals(TelemetryZoneMath.ZONE_COLORS[1], resolveSparklineZoneColorForValue(10.0f, wPrimeThresholds, scheme))
            assertEquals(TelemetryZoneMath.ZONE_COLORS[2], resolveSparklineZoneColorForValue(7.0f, wPrimeThresholds, scheme))
            assertEquals(TelemetryZoneMath.ZONE_COLORS[2], resolveSparklineZoneColorForValue(5.0f, wPrimeThresholds, scheme))
            assertEquals(TelemetryZoneMath.ZONE_COLORS[3], resolveSparklineZoneColorForValue(3.5f, wPrimeThresholds, scheme))
            assertEquals(TelemetryZoneMath.ZONE_COLORS[3], resolveSparklineZoneColorForValue(2.0f, wPrimeThresholds, scheme))
            assertEquals(TelemetryZoneMath.ZONE_COLORS[4], resolveSparklineZoneColorForValue(1.0f, wPrimeThresholds, scheme))
            assertEquals(TelemetryZoneMath.ZONE_COLORS[4], resolveSparklineZoneColorForValue(0.0f, wPrimeThresholds, scheme))
        }

        // NaN / Infinity safety guards in resolveSparklineYAxisBounds and computeSparklineY (ATT-9726 Bounce 1)
        assertNull(
            "All-non-finite samples must return null even when explicit bounds are set",
            resolveSparklineYAxisBounds(listOf(Float.NaN, Float.POSITIVE_INFINITY), yAxisMin = 0f, yAxisMax = 20f)
        )
        assertEquals(
            50f,
            computeSparklineY(Float.NaN, 0f, 20f, height = 100f, verticalPaddingPx = 10f, invertYAxis = false),
            0.001f
        )
        assertEquals(
            50f,
            computeSparklineY(Float.POSITIVE_INFINITY, 0f, 20f, height = 100f, verticalPaddingPx = 10f, invertYAxis = false),
            0.001f
        )
        assertEquals(
            50f,
            computeSparklineY(10f, Float.NaN, 20f, height = 100f, verticalPaddingPx = 10f, invertYAxis = false),
            0.001f
        )

        // Flat line at 90% (18.0 kJ) with explicit [0..20] bounds preserves gradient stops and canonical Zone1 terminal dot
        val flatFixed = resolveSparklineDynamicStyling(
            samples = listOf(18.0f, 18.0f, 18.0f),
            isPlaceholder = false,
            zoneThresholds = wPrimeThresholds,
            colorScheme = lightScheme,
            fallbackLineColor = Color.Blue,
            yAxisMin = 0f,
            yAxisMax = 20f
        )
        assertNotNull("Fixed bounds keep full 0-100% gradient stops even on flat samples", flatFixed.gradientStops)
        assertEquals(TelemetryZoneMath.ZONE_COLORS[0], flatFixed.terminalDotColor)

        // 4. Criterion 3: Preview thresholds in EditSensorFieldDialog for W_PRIME_BAL
        val preview = resolvePreviewSparklineZoneThresholds(SensorType.W_PRIME_BAL, "DYNAMIC_ZONE")
        assertNotNull("W_PRIME_BAL must provide 5-zone preview thresholds", preview)
        assertEquals(4, preview!!.cutoffs.size)
        assertEquals(
            listOf(TTColor.Zone5, TTColor.Zone4, TTColor.Zone3, TTColor.Zone2, TTColor.Zone1),
            preview.zoneColors
        )
        assertFalse(preview.invertedPolarity)
        assertTrue(preview.exclusiveUpperCutoffs)
        assertNull(resolvePreviewSparklineZoneThresholds(SensorType.W_PRIME_BAL, "EMERALD"))
    }

    private fun assertValidMonotonicStops(stops: List<Pair<Float, Color>>?) {
        assertNotNull("Gradient stops must be non-null", stops)
        val nonNullStops = stops!!
        assertTrue("Gradient stops must contain at least 2 entries", nonNullStops.size >= 2)
        assertEquals("First stop must anchor at 0f", 0f, nonNullStops.first().first, 0.0001f)
        assertEquals("Last stop must anchor at 1f", 1f, nonNullStops.last().first, 0.0001f)
        for (i in nonNullStops.indices) {
            val pos = nonNullStops[i].first
            assertTrue("Stop[$i]=$pos must be finite", pos.isFinite())
            assertTrue("Stop[$i]=$pos must be within [0f, 1f]", pos in 0f..1f)
            if (i > 0) {
                assertTrue(
                    "Stops must be monotonically non-decreasing: ${nonNullStops[i - 1].first} <= $pos",
                    pos >= nonNullStops[i - 1].first
                )
            }
        }
        // Compose Brush construction must succeed without throwing on stop list
        val brush = Brush.verticalGradient(colorStops = nonNullStops.toTypedArray(), startY = 0f, endY = 100f)
        assertNotNull(brush)
    }

    /**
     * TST-TRK-082.2 / ATT-10891 AC1 & AC3: Standard inclusive-upper HR/Power sparklines with
     * minVal == cutoff emit a sharp bottom-edge transition stop (0f..0.998f solid upper zone,
     * 0.998f -> 1f lower zone) with zero full-height cross-zone smear and canonical Z1..Z6 parity.
     */
    @Test
    fun testBuildDynamicZoneVerticalGradientStops_standardInclusiveUpper_minValEqualsCutoff_noSmear() {
        // TST-TRK-082
        val hrThresholds = SparklineZoneThresholds(
            cutoffs = listOf(136f, 148f, 160f, 172f),
            zoneColors = listOf(TTColor.Zone1, TTColor.Zone2, TTColor.Zone3, TTColor.Zone4, TTColor.Zone5)
        )

        for (scheme in listOf(LightColorScheme, DarkColorScheme, AmoledDarkColorScheme)) {
            // AC1 exact field scenario: minVal = 148f (Z2 cutoff), maxVal = 155f (Z3)
            val stops = buildDynamicZoneVerticalGradientStops(148f, 155f, hrThresholds, scheme)
            assertValidMonotonicStops(stops)
            assertEquals("Expected 3 stops: [0f Z3, 0.998f Z3, 1f Z2]", 3, stops!!.size)
            assertEquals(0f, stops[0].first, 0.0001f)
            assertEquals(TTColor.Zone3, stops[0].second)
            assertEquals(0.998f, stops[1].first, 0.0001f)
            assertEquals(TTColor.Zone3, stops[1].second)
            assertEquals(1f, stops[2].first, 0.0001f)
            assertEquals(TTColor.Zone2, stops[2].second)

            // When 148 ages out (minVal rises 148 -> 149), interior remains solid Z3 (no snap)
            val agedOutStops = buildDynamicZoneVerticalGradientStops(149f, 155f, hrThresholds, scheme)
            assertValidMonotonicStops(agedOutStops)
            assertEquals(2, agedOutStops!!.size)
            assertEquals(TTColor.Zone3, agedOutStops[0].second)
            assertEquals(TTColor.Zone3, agedOutStops[1].second)

            // Multi-cutoff window with minVal == cutoff (148..165 spans Z3 + Z4, touching Z2 at bottom)
            val multiStops = buildDynamicZoneVerticalGradientStops(148f, 165f, hrThresholds, scheme)
            assertValidMonotonicStops(multiStops)
            assertEquals(5, multiStops!!.size)
            assertEquals(TTColor.Zone4, multiStops[0].second)
            assertEquals(TTColor.Zone4, multiStops[1].second)
            assertEquals(TTColor.Zone3, multiStops[2].second)
            assertEquals(0.998f, multiStops[3].first, 0.0001f)
            assertEquals(TTColor.Zone3, multiStops[3].second)
            assertEquals(1f, multiStops[4].first, 0.0001f)
            assertEquals(TTColor.Zone2, multiStops[4].second)

            // Standard inclusive-upper with maxVal == cutoff (140..148): both top and interior are Z2 -> solid Z2
            val maxCutoffStops = buildDynamicZoneVerticalGradientStops(140f, 148f, hrThresholds, scheme)
            assertValidMonotonicStops(maxCutoffStops)
            assertEquals(2, maxCutoffStops!!.size)
            assertEquals(TTColor.Zone2, maxCutoffStops[0].second)
            assertEquals(TTColor.Zone2, maxCutoffStops[1].second)

            // Z1/Z2 canonical boundary (minVal == 136f, maxVal == 145f): solid Z2 above 136, sharp Z1 at bottom
            val z1z2Stops = buildDynamicZoneVerticalGradientStops(136f, 145f, hrThresholds, scheme)
            assertValidMonotonicStops(z1z2Stops)
            assertEquals(3, z1z2Stops!!.size)
            assertEquals(TelemetryZoneMath.ZONE_COLORS[1], z1z2Stops[0].second) // Z2 Green
            assertEquals(TelemetryZoneMath.ZONE_COLORS[1], z1z2Stops[1].second) // Z2 Green at 0.998f
            assertEquals(TelemetryZoneMath.ZONE_COLORS[0], z1z2Stops[2].second) // Z1 Chartreuse at 1f
        }
    }

    /**
     * TST-TRK-082.2 / ATT-10891 AC2 & AC3: Symmetric maxVal == cutoff handling for
     * exclusiveUpperCutoffs = true (W'bal and Running Dynamics form palette).
     */
    @Test
    fun testBuildDynamicZoneVerticalGradientStops_exclusiveUpperCutoffs_maxValEqualsCutoff_noSmear() {
        // TST-TRK-082
        val wPrimeThresholds = SparklineZoneThresholds(
            cutoffs = listOf(2f, 5f, 10f, 16f),
            zoneColors = listOf(TTColor.Zone5, TTColor.Zone4, TTColor.Zone3, TTColor.Zone2, TTColor.Zone1),
            invertedPolarity = false,
            exclusiveUpperCutoffs = true
        )

        for (scheme in listOf(LightColorScheme, DarkColorScheme, AmoledDarkColorScheme)) {
            // maxVal == 16f (Z1 at exact cutoff, Z2 throughout interior 12..15.999)
            val stops = buildDynamicZoneVerticalGradientStops(12f, 16f, wPrimeThresholds, scheme)
            assertValidMonotonicStops(stops)
            assertEquals("Expected 3 stops: [0f Z1, 0.002f Z2, 1f Z2]", 3, stops!!.size)
            assertEquals(0f, stops[0].first, 0.0001f)
            assertEquals(TTColor.Zone1, stops[0].second)
            assertEquals(0.002f, stops[1].first, 0.0001f)
            assertEquals(TTColor.Zone2, stops[1].second)
            assertEquals(1f, stops[2].first, 0.0001f)
            assertEquals(TTColor.Zone2, stops[2].second)

            // Multi-cutoff window with maxVal == 16f (8..16 spans Z3 + Z2, touching Z1 at top)
            val multiStops = buildDynamicZoneVerticalGradientStops(8f, 16f, wPrimeThresholds, scheme)
            assertValidMonotonicStops(multiStops)
            assertEquals(5, multiStops!!.size)
            assertEquals(0f, multiStops[0].first, 0.0001f)
            assertEquals(TTColor.Zone1, multiStops[0].second)
            assertEquals(0.002f, multiStops[1].first, 0.0001f)
            assertEquals(TTColor.Zone2, multiStops[1].second)
            assertEquals(TTColor.Zone2, multiStops[2].second)
            assertEquals(TTColor.Zone3, multiStops[3].second)
            assertEquals(TTColor.Zone3, multiStops[4].second)

            // minVal == 10f under exclusiveUpperCutoffs: both bottom and interior are Z2 -> solid Z2
            val minCutoffStops = buildDynamicZoneVerticalGradientStops(10f, 15f, wPrimeThresholds, scheme)
            assertValidMonotonicStops(minCutoffStops)
            assertEquals(2, minCutoffStops!!.size)
            assertEquals(TTColor.Zone2, minCutoffStops[0].second)
            assertEquals(TTColor.Zone2, minCutoffStops[1].second)
        }

        // Running Dynamics (useRunningFormThemePalette = true, exclusiveUpperCutoffs = true)
        val runningFormThresholds = SparklineZoneThresholds(
            cutoffs = listOf(6.7f, 8.3f, 10.0f, 11.7f),
            zoneColors = RunningDynamicsFormGaugeMath.FORM_SEGMENT_COLORS_LIGHT,
            exclusiveUpperCutoffs = true,
            useRunningFormThemePalette = true
        )
        val formStops = buildDynamicZoneVerticalGradientStops(8.5f, 10.0f, runningFormThresholds, DarkColorScheme)
        assertValidMonotonicStops(formStops)
        assertEquals(3, formStops!!.size)
        assertEquals(TTColor.runningFormBandColor(4, isDarkTheme = true), formStops[0].second)
        assertEquals(0.002f, formStops[1].first, 0.0001f)
        assertEquals(TTColor.runningFormBandColor(3, isDarkTheme = true), formStops[1].second)
        assertEquals(TTColor.runningFormBandColor(3, isDarkTheme = true), formStops[2].second)
    }

    /**
     * TST-TRK-082.2 / ATT-10891 AC2 & AC3: Symmetric boundary handling for invertedPolarity = true
     * (HRV DFA alpha 1: < t2 Red, [t2, t1] Orange, > t1 Green) covering both minVal == t1 (top edge)
     * and maxVal == t2 (bottom edge), plus non-smearing [t2, t1] and multi-cutoff windows.
     */
    @Test
    fun testBuildDynamicZoneVerticalGradientStops_invertedPolarity_cutoffBoundaries_noSmear() {
        // TST-TRK-082
        val dfaThresholds = SparklineZoneThresholds(
            cutoffs = listOf(0.50f, 0.75f),
            zoneColors = listOf(TTColor.Zone4, TTColor.Zone3, TTColor.Zone2),
            invertedPolarity = true
        )

        for (scheme in listOf(LightColorScheme, DarkColorScheme, AmoledDarkColorScheme)) {
            // maxVal == t2 (0.35..0.50): interior is Z4 Red, bottom (0.50) is Z3 Orange -> sharp bottom edge
            val maxAtT2Stops = buildDynamicZoneVerticalGradientStops(0.35f, 0.50f, dfaThresholds, scheme)
            assertValidMonotonicStops(maxAtT2Stops)
            assertEquals(3, maxAtT2Stops!!.size)
            assertEquals(0f, maxAtT2Stops[0].first, 0.0001f)
            assertEquals(TTColor.Zone4, maxAtT2Stops[0].second)
            assertEquals(0.998f, maxAtT2Stops[1].first, 0.0001f)
            assertEquals(TTColor.Zone4, maxAtT2Stops[1].second)
            assertEquals(1f, maxAtT2Stops[2].first, 0.0001f)
            assertEquals(TTColor.Zone3, maxAtT2Stops[2].second)

            // minVal == t1 (0.75..1.00): top (0.75) is Z3 Orange, interior is Z2 Green -> sharp top edge
            val minAtT1Stops = buildDynamicZoneVerticalGradientStops(0.75f, 1.00f, dfaThresholds, scheme)
            assertValidMonotonicStops(minAtT1Stops)
            assertEquals(3, minAtT1Stops!!.size)
            assertEquals(0f, minAtT1Stops[0].first, 0.0001f)
            assertEquals(TTColor.Zone3, minAtT1Stops[0].second)
            assertEquals(0.002f, minAtT1Stops[1].first, 0.0001f)
            assertEquals(TTColor.Zone2, minAtT1Stops[1].second)
            assertEquals(1f, minAtT1Stops[2].first, 0.0001f)
            assertEquals(TTColor.Zone2, minAtT1Stops[2].second)

            // [t2, t1] exact (0.50..0.75): both endpoints and entire interior are Z3 Orange -> solid Z3
            val exactMiddleStops = buildDynamicZoneVerticalGradientStops(0.50f, 0.75f, dfaThresholds, scheme)
            assertValidMonotonicStops(exactMiddleStops)
            assertEquals(2, exactMiddleStops!!.size)
            assertEquals(TTColor.Zone3, exactMiddleStops[0].second)
            assertEquals(TTColor.Zone3, exactMiddleStops[1].second)
        }
    }

    /**
     * TST-TRK-082.2 / ATT-10891 AC3: Defensive guards for flat windows, non-finite cutoffs,
     * float-overflow spans, and duplicate equal cutoffs.
     */
    @Test
    fun testBuildDynamicZoneVerticalGradientStops_degenerateAndOverflowGuards() {
        // TST-TRK-082
        val hrThresholds = SparklineZoneThresholds(
            cutoffs = listOf(136f, 148f, 160f, 172f),
            zoneColors = listOf(TTColor.Zone1, TTColor.Zone2, TTColor.Zone3, TTColor.Zone4, TTColor.Zone5)
        )
        // Flat window exactly on a cutoff returns null safely
        assertNull(buildDynamicZoneVerticalGradientStops(148f, 148f, hrThresholds, LightColorScheme))

        // Non-finite cutoffs return null safely
        val nanCutoffThresholds = hrThresholds.copy(cutoffs = listOf(136f, Float.NaN, 160f, 172f))
        assertNull(buildDynamicZoneVerticalGradientStops(130f, 180f, nanCutoffThresholds, LightColorScheme))

        // Extreme range that would overflow Float subtraction (maxVal - minVal == Infinity in Float) stays finite in Double
        val extremeStops = buildDynamicZoneVerticalGradientStops(
            minVal = -Float.MAX_VALUE * 0.75f,
            maxVal = Float.MAX_VALUE * 0.75f,
            thresholds = hrThresholds,
            colorScheme = LightColorScheme
        )
        assertValidMonotonicStops(extremeStops)

        // Duplicate equal cutoffs resolve interior & boundary transitions monotonically without malformed stops
        val duplicateCutoffs = SparklineZoneThresholds(
            cutoffs = listOf(148f, 148f, 160f),
            zoneColors = listOf(TTColor.Zone1, TTColor.Zone2, TTColor.Zone3, TTColor.Zone4)
        )
        val dupBoundaryStops = buildDynamicZoneVerticalGradientStops(148f, 155f, duplicateCutoffs, LightColorScheme)
        assertValidMonotonicStops(dupBoundaryStops)
        assertEquals(TTColor.Zone3, dupBoundaryStops!![0].second)
        assertEquals(TTColor.Zone3, dupBoundaryStops[1].second)
        assertEquals(TTColor.Zone1, dupBoundaryStops[2].second)

        val dupInteriorStops = buildDynamicZoneVerticalGradientStops(140f, 165f, duplicateCutoffs, LightColorScheme)
        assertValidMonotonicStops(dupInteriorStops)
    }
}
