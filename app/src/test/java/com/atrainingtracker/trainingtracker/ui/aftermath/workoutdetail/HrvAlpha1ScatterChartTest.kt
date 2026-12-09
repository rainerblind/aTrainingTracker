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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail

import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests verifying HrvAlpha1ScatterChart point filtering and ordinary least-squares linear regression
 * conforming to REQ-PER-035.4, REQ-PER-035.5, and TST-PER-043.4.
 */
class HrvAlpha1ScatterChartTest {

    @Test
    fun testHrvAlpha1Scatter_linearRegressionAndPointFiltering() {
        val testPoints = listOf(
            // Valid point 1
            PathPoint(distance = 100.0, latLng = LatLng(0.0, 0.0), hr = 120, power = 150, hrvDfaA1 = 1.00, hrvArtifactRate = 0.0),
            // Valid point 2
            PathPoint(distance = 200.0, latLng = LatLng(0.0, 0.0), hr = 140, power = 190, hrvDfaA1 = 0.85, hrvArtifactRate = 1.2),
            // Valid point 3 (at HRVT1 0.75)
            PathPoint(distance = 300.0, latLng = LatLng(0.0, 0.0), hr = 150, power = 220, hrvDfaA1 = 0.75, hrvArtifactRate = 0.5),
            // Valid point 4 (below HRVT2 span bound <= 0.45)
            PathPoint(distance = 400.0, latLng = LatLng(0.0, 0.0), hr = 174, power = 280, hrvDfaA1 = 0.44, hrvArtifactRate = 2.0),
            // Invalid point: artifact rate > 5.0%
            PathPoint(distance = 500.0, latLng = LatLng(0.0, 0.0), hr = 180, power = 300, hrvDfaA1 = 0.45, hrvArtifactRate = 8.5),
            // Invalid point: alpha1 < 0.35 (below lower bound)
            PathPoint(distance = 600.0, latLng = LatLng(0.0, 0.0), hr = 190, power = 340, hrvDfaA1 = 0.25, hrvArtifactRate = 0.0),
            // Invalid point: alpha1 > 1.15 (above upper bound)
            PathPoint(distance = 700.0, latLng = LatLng(0.0, 0.0), hr = 100, power = 100, hrvDfaA1 = 1.30, hrvArtifactRate = 0.0),
            // Invalid point: null alpha1
            PathPoint(distance = 800.0, latLng = LatLng(0.0, 0.0), hr = 150, power = 210, hrvDfaA1 = null, hrvArtifactRate = 0.0)
        )

        // 1. Point Filtering for Heart Rate
        val filteredHr = HrvScatterMath.filterScatterPoints(testPoints, HrvScatterIntensityMode.HEART_RATE)
        assertEquals(4, filteredHr.size)
        assertEquals(120.0, filteredHr[0].intensity, 1e-4)
        assertEquals(1.00, filteredHr[0].alpha1, 1e-4)
        assertEquals(174.0, filteredHr[3].intensity, 1e-4)
        assertEquals(0.44, filteredHr[3].alpha1, 1e-4)

        // 2. Point Filtering for Power
        val filteredPower = HrvScatterMath.filterScatterPoints(testPoints, HrvScatterIntensityMode.POWER)
        assertEquals(4, filteredPower.size)
        assertEquals(150.0, filteredPower[0].intensity, 1e-4)
        assertEquals(280.0, filteredPower[3].intensity, 1e-4)

        // 3. Linear Regression Fit
        val regressionHr = HrvScatterMath.calculateLinearRegression(filteredHr, mode = HrvScatterIntensityMode.HEART_RATE)
        assertNotNull(regressionHr)
        assertTrue("Slope must be negative as HR increases", regressionHr!!.slope < 0.0)
        assertTrue("R-squared must be strong (> 0.90)", regressionHr.rSquared > 0.90)

        // Threshold crossing estimates
        assertNotNull(regressionHr.intensityAt075)
        assertNotNull(regressionHr.intensityAt050)
        assertTrue("HR at 0.75 must be between 140 and 160 bpm", regressionHr.intensityAt075!! in 140.0..160.0)
        assertTrue("HR at 0.50 must be between 165 and 180 bpm", regressionHr.intensityAt050!! in 165.0..180.0)
        assertTrue("HR at 0.50 must be greater than HR at 0.75", regressionHr.intensityAt050!! > regressionHr.intensityAt075!!)

        // 4. Empty / Insufficient points fallback
        val emptyResult = HrvScatterMath.calculateLinearRegression(emptyList())
        assertNull(emptyResult)

        val singlePointResult = HrvScatterMath.calculateLinearRegression(listOf(filteredHr[0]))
        assertNull(singlePointResult)
    }

    @Test
    fun testHrvAlpha1Scatter_fiveSecondDecimation() {
        val points1Hz = (0L..20L).map { sec ->
            PathPoint(
                distance = sec * 3.0,
                latLng = LatLng(0.0, 0.0),
                timeSec = sec,
                hr = 130 + sec.toInt(),
                speedMps = 3.0,
                hrvDfaA1 = 0.85 - sec * 0.01,
                hrvArtifactRate = 0.0
            )
        }

        val decimatedHr = HrvScatterMath.filterScatterPoints(points1Hz, HrvScatterIntensityMode.HEART_RATE)
        // With timestamps 0..20, keeping 0, 5, 10, 15, 20 -> 5 points
        assertEquals(5, decimatedHr.size)
        assertEquals(0L, decimatedHr[0].timeSec)
        assertEquals(5L, decimatedHr[1].timeSec)
        assertEquals(10L, decimatedHr[2].timeSec)
        assertEquals(15L, decimatedHr[3].timeSec)
        assertEquals(20L, decimatedHr[4].timeSec)
    }

    @Test
    @Tst("TST-PER-043.8")
    fun testHrvAlpha1Scatter_paceIntensityModeUsesSpeedMpsSlowToFastAndConfiguredThresholds() {
        // Speed in m/s: 2.5 m/s (~6:40 min/km, slower) -> 4.0 m/s (~4:10 min/km, faster)
        val runningPoints = listOf(
            PathPoint(distance = 100.0, latLng = LatLng(0.0, 0.0), timeSec = 0L, speedMps = 2.5, hrvDfaA1 = 0.95, hrvArtifactRate = 0.0),
            PathPoint(distance = 200.0, latLng = LatLng(0.0, 0.0), timeSec = 10L, speedMps = 3.0, hrvDfaA1 = 0.82, hrvArtifactRate = 0.5),
            PathPoint(distance = 300.0, latLng = LatLng(0.0, 0.0), timeSec = 20L, speedMps = 3.5, hrvDfaA1 = 0.70, hrvArtifactRate = 1.0),
            PathPoint(distance = 400.0, latLng = LatLng(0.0, 0.0), timeSec = 30L, speedMps = 4.0, hrvDfaA1 = 0.54, hrvArtifactRate = 0.2),
            // Below minimum running threshold speed (< 0.55 m/s)
            PathPoint(distance = 500.0, latLng = LatLng(0.0, 0.0), timeSec = 40L, speedMps = 0.4, hrvDfaA1 = 0.75, hrvArtifactRate = 0.0)
        )

        val filteredPace = HrvScatterMath.filterScatterPoints(runningPoints, HrvScatterIntensityMode.PACE)
        assertEquals(4, filteredPace.size)
        // Slow-to-fast left-to-right uses increasing speedMps (m/s)
        assertEquals(2.5, filteredPace[0].intensity, 1e-4)
        assertEquals(4.0, filteredPace[3].intensity, 1e-4)

        // Test custom configured thresholds T1 = 0.80, T2 = 0.60
        val customRegression = HrvScatterMath.calculateLinearRegression(
            points = filteredPace,
            t1 = 0.80,
            t2 = 0.60,
            mode = HrvScatterIntensityMode.PACE
        )
        assertNotNull(customRegression)
        // With X = speedMps: higher speed is higher workload -> lower alpha1 -> NEGATIVE slope
        assertTrue("Slope must be negative when intensity is increasing speedMps", customRegression!!.slope < 0.0)
        assertNotNull(customRegression.intensityAtT1)
        assertNotNull(customRegression.intensityAtT2)
        assertEquals(customRegression.intensityAtT1, customRegression.intensityAt075)
        assertEquals(customRegression.intensityAtT2, customRegression.intensityAt050)
        assertTrue(
            "T1 speed (${customRegression.intensityAtT1}) must be slower (lower m/s) than T2 speed (${customRegression.intensityAtT2})",
            customRegression.intensityAtT1!! < customRegression.intensityAtT2!!
        )
    }

    @Test
    @Tst("TST-PER-043.8")
    fun testAxisDomain_paceAutoScalesTightlyWithRunningFloorAndModalityPadding() {
        // Typical run ~9:30 min/km (1.75 m/s) to ~6:40 min/km (2.50 m/s)
        val runPoints = listOf(
            HrvScatterPoint(intensity = 1.75, alpha1 = 0.92, timeSec = 0L),
            HrvScatterPoint(intensity = 2.50, alpha1 = 0.68, timeSec = 60L)
        )
        val runDomain = HrvScatterMath.calculateAxisDomain(runPoints, HrvScatterIntensityMode.PACE)
        assertEquals(1.50, runDomain.minIntensity, 1e-4)
        assertEquals(2.75, runDomain.maxIntensity, 1e-4)
        assertTrue("Left tick must be slower (larger s/m) than right tick", (1.0 / runDomain.minIntensity) > (1.0 / runDomain.maxIntensity))

        // Steady narrow pace range enforces 0.80 m/s minimum span around midpoint
        val steadyRun = listOf(
            HrvScatterPoint(intensity = 2.00, alpha1 = 0.85, timeSec = 0L),
            HrvScatterPoint(intensity = 2.10, alpha1 = 0.80, timeSec = 60L)
        )
        val steadyDomain = HrvScatterMath.calculateAxisDomain(steadyRun, HrvScatterIntensityMode.PACE)
        assertEquals(0.80, steadyDomain.maxIntensity - steadyDomain.minIntensity, 1e-4)
        assertEquals(1.65, steadyDomain.minIntensity, 1e-4)
        assertEquals(2.45, steadyDomain.maxIntensity, 1e-4)

        // Slow jog clamps floor at 1.0 m/s (16:40 min/km) — never divides by zero or produces 166:39 min/km
        val slowRun = listOf(
            HrvScatterPoint(intensity = 1.08, alpha1 = 0.90, timeSec = 0L),
            HrvScatterPoint(intensity = 1.20, alpha1 = 0.82, timeSec = 60L)
        )
        val slowDomain = HrvScatterMath.calculateAxisDomain(slowRun, HrvScatterIntensityMode.PACE)
        assertEquals(1.0, slowDomain.minIntensity, 1e-4)
        assertEquals(1.8, slowDomain.maxIntensity, 1e-4)

        // HR domain: ±5 bpm padding, min span 15 bpm
        val narrowHr = listOf(
            HrvScatterPoint(intensity = 148.0, alpha1 = 0.80, timeSec = 0L),
            HrvScatterPoint(intensity = 150.0, alpha1 = 0.76, timeSec = 60L)
        )
        val hrDomain = HrvScatterMath.calculateAxisDomain(narrowHr, HrvScatterIntensityMode.HEART_RATE)
        assertEquals(15.0, hrDomain.maxIntensity - hrDomain.minIntensity, 1e-4)

        // Power domain: ±10 W padding, min span 25 W
        val narrowPower = listOf(
            HrvScatterPoint(intensity = 210.0, alpha1 = 0.80, timeSec = 0L),
            HrvScatterPoint(intensity = 212.0, alpha1 = 0.76, timeSec = 60L)
        )
        val powerDomain = HrvScatterMath.calculateAxisDomain(narrowPower, HrvScatterIntensityMode.POWER)
        assertEquals(25.0, powerDomain.maxIntensity - powerDomain.minIntensity, 1e-4)
    }

    @Test
    @Tst("TST-PER-043.8")
    fun testRegressionPhysiologicalGating_suppressesPositiveSlopeLowR2AndOutOfSpanCrossings() {
        // 1. Positive slope in HR mode (inverted physiology) -> suppressed
        val invertedHr = listOf(
            HrvScatterPoint(intensity = 120.0, alpha1 = 0.42, timeSec = 0L),
            HrvScatterPoint(intensity = 145.0, alpha1 = 0.72, timeSec = 60L),
            HrvScatterPoint(intensity = 170.0, alpha1 = 0.98, timeSec = 120L)
        )
        val invertedReg = HrvScatterMath.calculateLinearRegression(invertedHr, mode = HrvScatterIntensityMode.HEART_RATE)
        assertNotNull(invertedReg)
        assertTrue(invertedReg!!.slope > 0.0)
        assertNull("Positive HR slope must suppress T1", invertedReg.intensityAtT1)
        assertNull("Positive HR slope must suppress T2", invertedReg.intensityAtT2)

        // 2. Noisy flat scatter (R² < 0.10) with tiny negative slope -> suppressed in Pace mode
        val noisyPace = listOf(
            HrvScatterPoint(intensity = 1.80, alpha1 = 0.95, timeSec = 0L),
            HrvScatterPoint(intensity = 1.85, alpha1 = 0.42, timeSec = 10L),
            HrvScatterPoint(intensity = 2.00, alpha1 = 0.92, timeSec = 20L),
            HrvScatterPoint(intensity = 2.05, alpha1 = 0.44, timeSec = 30L),
            HrvScatterPoint(intensity = 2.25, alpha1 = 0.94, timeSec = 40L),
            HrvScatterPoint(intensity = 2.30, alpha1 = 0.43, timeSec = 50L),
            HrvScatterPoint(intensity = 2.45, alpha1 = 0.91, timeSec = 60L),
            HrvScatterPoint(intensity = 2.50, alpha1 = 0.41, timeSec = 70L)
        )
        val noisyReg = HrvScatterMath.calculateLinearRegression(noisyPace, mode = HrvScatterIntensityMode.PACE)
        assertNotNull(noisyReg)
        assertTrue("Noisy scatter should have R² < 0.10, got ${noisyReg!!.rSquared}", noisyReg.rSquared < 0.10)
        assertNull("Low-R² noisy pace must suppress T1 (never emit 32:39 min/km)", noisyReg.intensityAtT1)
        assertNull("Low-R² noisy pace must suppress T2", noisyReg.intensityAtT2)

        // 3. Observed span crosses T1 (0.62..0.95) but does not reach T2 <= 0.45 -> T1 emitted, T2 null
        val t1Only = listOf(
            HrvScatterPoint(intensity = 130.0, alpha1 = 0.95, timeSec = 0L),
            HrvScatterPoint(intensity = 145.0, alpha1 = 0.78, timeSec = 60L),
            HrvScatterPoint(intensity = 160.0, alpha1 = 0.62, timeSec = 120L)
        )
        val t1OnlyReg = HrvScatterMath.calculateLinearRegression(t1Only, mode = HrvScatterIntensityMode.HEART_RATE)
        assertNotNull(t1OnlyReg)
        assertNotNull("Observed span crossing T1 must emit T1", t1OnlyReg!!.intensityAtT1)
        assertNull("Unreached T2 span must suppress T2", t1OnlyReg.intensityAtT2)
    }

    @Test
    @Tst("TST-PER-043.8")
    fun testUnifiedDefaultModeAndDynamicSubtitles() {
        assertEquals(HrvScatterIntensityMode.HEART_RATE, HrvScatterMath.defaultIntensityMode(hasHr = true, hasPower = true, hasPace = true))
        assertEquals(HrvScatterIntensityMode.HEART_RATE, HrvScatterMath.defaultIntensityMode(hasHr = true, hasPower = false, hasPace = true))
        assertEquals(HrvScatterIntensityMode.POWER, HrvScatterMath.defaultIntensityMode(hasHr = false, hasPower = true, hasPace = true))
        assertEquals(HrvScatterIntensityMode.PACE, HrvScatterMath.defaultIntensityMode(hasHr = false, hasPower = false, hasPace = true))

        assertEquals(R.string.hrv_scatter_card_subtitle_hr_pace, resolveHrvScatterSubtitleRes(hasHr = true, hasPower = false, hasPace = true))
        assertEquals(R.string.hrv_scatter_card_subtitle, resolveHrvScatterSubtitleRes(hasHr = true, hasPower = true, hasPace = false))
        assertEquals(R.string.hrv_scatter_card_subtitle_hr_power_pace, resolveHrvScatterSubtitleRes(hasHr = true, hasPower = true, hasPace = true))
        assertEquals(R.string.hrv_scatter_card_subtitle_hr_only, resolveHrvScatterSubtitleRes(hasHr = true, hasPower = false, hasPace = false))
        assertEquals(R.string.hrv_scatter_card_subtitle_power_pace, resolveHrvScatterSubtitleRes(hasHr = false, hasPower = true, hasPace = true))
        assertEquals(R.string.hrv_scatter_card_subtitle_power_only, resolveHrvScatterSubtitleRes(hasHr = false, hasPower = true, hasPace = false))
        assertEquals(R.string.hrv_scatter_card_subtitle_pace_only, resolveHrvScatterSubtitleRes(hasHr = false, hasPower = false, hasPace = true))

        assertEquals(R.string.hrv_zone_comparison_subtitle, resolveZoneComparisonSubtitleRes(showPowerComparison = true, showHrComparison = true))
        assertEquals(R.string.hrv_zone_comparison_subtitle_hr_only, resolveZoneComparisonSubtitleRes(showPowerComparison = false, showHrComparison = true))
        assertEquals(R.string.hrv_zone_comparison_subtitle_power_only, resolveZoneComparisonSubtitleRes(showPowerComparison = true, showHrComparison = false))
    }
}
