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

import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.settings.ProfileXAxisDomain
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.ActivityCarriageSegment
import com.atrainingtracker.trainingtracker.ui.aftermath.ActivityCarriageTimeline
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM regression suite for `ATT-10235` Finding `G-17` (`REQ-STB-052.3.1`–`.3.3`, `TST-STB-052.3`):
 * lookup bounds safety, non-finite telemetry predicates, bounded tick/grid/axis loops, and NaN clamping guards.
 */
class TelemetryChartNumericalResilienceTest {

    private fun pt(
        dist: Double,
        timeSec: Long = 0L,
        alt: Double? = 500.0,
        speed: Double? = null,
        power: Int? = null,
        wPrime: Double? = null,
        dfa: Double? = null,
        rmssd: Double? = null
    ) = PathPoint(
        distance = dist,
        latLng = LatLng(48.1, 11.5),
        altitude = alt,
        timeSec = timeSec,
        speedMps = speed,
        power = power,
        wPrimeBalKj = wPrime,
        hrvDfaA1 = dfa,
        hrvRmssd = rmssd
    )

    @Tst("TST-STB-052.3")
    @Test
    fun telemetryMetricUtils_handlesNaNTargetsNonMonotonicPathsAndNonFinitePredicates() {
        val nonMonotonic = listOf(pt(100.0, 10L), pt(50.0, 5L), pt(200.0, 20L))
        assertNull(TelemetryMetricUtils.findNearestPoint(nonMonotonic, Double.NaN, isTimeDomain = false))
        assertNull(TelemetryMetricUtils.findNearestPoint(nonMonotonic, Double.NaN, isTimeDomain = true))
        assertEquals(nonMonotonic.first(), TelemetryMetricUtils.findNearestPoint(nonMonotonic, Double.NEGATIVE_INFINITY))
        assertEquals(nonMonotonic.last(), TelemetryMetricUtils.findNearestPoint(nonMonotonic, Double.POSITIVE_INFINITY))
        assertNotNull(TelemetryMetricUtils.findNearestPoint(nonMonotonic, 75.0, isTimeDomain = false))
        assertNotNull(TelemetryMetricUtils.findNearestPoint(nonMonotonic, 7.0, isTimeDomain = true))

        val srcPoints = listOf(
            TelemetrySourcePoint(100.0, 10L, 1.0),
            TelemetrySourcePoint(50.0, 5L, 2.0),
            TelemetrySourcePoint(200.0, 20L, 3.0)
        )
        assertNull(TelemetryMetricUtils.findNearestSourceValue(srcPoints, Double.NaN, isTimeDomain = false))
        assertEquals(1.0, TelemetryMetricUtils.findNearestSourceValue(srcPoints, Double.NEGATIVE_INFINITY)!!, 1e-6)
        assertEquals(3.0, TelemetryMetricUtils.findNearestSourceValue(srcPoints, Double.POSITIVE_INFINITY)!!, 1e-6)
        assertNotNull(TelemetryMetricUtils.findNearestSourceValue(srcPoints, 75.0, isTimeDomain = false))

        // Non-finite telemetry predicates must reject NaN / +-Infinity
        val nonFinitePath = listOf(
            pt(0.0, 0L, speed = Double.POSITIVE_INFINITY, power = 200, wPrime = Double.POSITIVE_INFINITY, dfa = Double.NaN, rmssd = Double.POSITIVE_INFINITY),
            pt(10.0, 1L, speed = Double.NaN, power = 200, wPrime = Double.NaN, dfa = Double.NEGATIVE_INFINITY, rmssd = -5.0)
        )
        assertFalse(TelemetryMetricUtils.hasSpeedData(nonFinitePath))
        assertFalse(TelemetryMetricUtils.hasWPrimeBalData(nonFinitePath))
        assertFalse(TelemetryMetricUtils.hasHrvData(nonFinitePath))
        assertFalse(TelemetryMetricUtils.hasHrvDfaA1Data(nonFinitePath))
        assertFalse(TelemetryMetricUtils.hasHrvRmssdData(nonFinitePath))
    }

    @Tst("TST-STB-052.3")
    @Test
    fun tickGridAndRunningDynamicsLoops_terminateBoundedOnExtremeAndPrecisionStallInputs() {
        // TelemetryZoneMath.calculateNiceIntermediateTicks must not OOM or hang on 1e9 / Double.MAX_VALUE
        val hugeHrTicks = TelemetryZoneMath.calculateNiceIntermediateTicks(
            TelemetryMetricType.HEART_RATE, 0.0, 1e9, maxTickCount = 4
        )
        assertTrue("Huge HR range ticks must be <= 4 (was ${hugeHrTicks.size})", hugeHrTicks.size <= 4)
        assertTrue(hugeHrTicks.all { it.isFinite() })

        val maxValPowerTicks = TelemetryZoneMath.calculateNiceIntermediateTicks(
            TelemetryMetricType.POWER, 0.0, Double.MAX_VALUE, maxTickCount = 4
        )
        assertTrue(maxValPowerTicks.size <= 4)
        assertTrue(maxValPowerTicks.all { it.isFinite() })

        // TelemetryChartCanvasHelpers.computeXAxisTickValues must bound iterations and halt on ULP stall
        val hugeX = computeXAxisTickValues(startValue = 0.0, visibleSpan = 1e12, step = 1.0)
        assertTrue("X ticks must be bounded <= 512 (was ${hugeX.size})", hugeX.size <= 512)
        val ulpStallX = computeXAxisTickValues(startValue = 1e17, visibleSpan = 100.0, step = 1.0)
        assertTrue(ulpStallX.size <= 512)

        // computeElevationGridAltitudes must bound ticks and resist Float precision stall
        val hugeGrid = computeElevationGridAltitudes(minAlt = 0.0, maxAlt = 1e7, altStep = 50f)
        assertTrue("Elevation grid ticks must be bounded <= 64 (was ${hugeGrid.size})", hugeGrid.size <= 64)
        assertTrue(hugeGrid.all { it.isFinite() })
        val ulpGrid = computeElevationGridAltitudes(minAlt = 1e16, maxAlt = 1e16 + 500.0, altStep = 10f)
        assertTrue(ulpGrid.size <= 64)
        assertTrue(computeElevationGridAltitudes(Double.NaN, 100.0, 50f).isEmpty())
        assertTrue(computeElevationGridAltitudes(0.0, 100.0, 0f).isEmpty())

        // RunningDynamicsChartMath.snapPaddedBounds must not hang on IEEE-754 precision stall (1e16)
        val (tempMin, tempMax) = RunningDynamicsChartMath.calculateTemperatureYAxisBounds(listOf(1e16), MyUnits.METRIC)
        assertTrue(tempMin.isFinite() && tempMax.isFinite() && tempMax > tempMin)
        val (voMin, voMax) = RunningDynamicsChartMath.calculateVerticalOscillationYAxisBounds(listOf(1e16), MyUnits.METRIC)
        assertTrue(voMin.isFinite() && voMax.isFinite() && voMax > voMin)
    }

    @Tst("TST-STB-052.3")
    @Test
    fun chartMathUtilities_sanitizeNaNAndInfinityBeforeClamping() {
        // 1. TelemetryZoneMath.mapTelemetryValueToY
        assertTrue(TelemetryZoneMath.mapTelemetryValueToY(Double.NaN, 100.0, 200.0, 8f, 100f, false).isFinite())
        assertTrue(TelemetryZoneMath.mapTelemetryValueToY(150.0, Double.NaN, 200.0, 8f, 100f, true).isFinite())
        assertTrue(TelemetryZoneMath.mapTelemetryValueToY(150.0, 100.0, 200.0, Float.NaN, 100f, false).isFinite())

        // 2. ElevationProfileZoomMath
        assertTrue(ElevationProfileZoomMath.calculateVisibleDistance(Double.NaN, Float.NaN).isFinite())
        assertTrue(ElevationProfileZoomMath.calculateVisibleDistance(1000.0, Float.NaN).isFinite())
        assertTrue(ElevationProfileZoomMath.clampStartDistance(1000.0, 500.0, Double.NaN).isFinite())
        assertTrue(ElevationProfileZoomMath.applyPan(Double.NaN, 500.0, Float.NaN, 400f, 1000.0).isFinite())
        assertTrue(ElevationProfileZoomMath.distanceToCanvasX(Double.NaN, 0.0, 500.0, 400f).isFinite())
        assertTrue(ElevationProfileZoomMath.canvasXToDistance(Float.NaN, 0.0, 500.0, 400f).isFinite())
        val (zoom, start) = ElevationProfileZoomMath.applyZoomAtCentroid(1000.0, Float.NaN, Float.NaN, Float.NaN, 400f, Double.NaN)
        assertTrue(zoom.isFinite() && start.isFinite())

        // 3. MapDetailViewportMath
        assertEquals(0.0, MapDetailViewportMath.fractionToDomain(Double.NaN, 1000.0, Float.NaN), 1e-6)
        assertEquals(0.0, MapDetailViewportMath.domainToFraction(Double.NaN, 1000.0, Float.NaN), 1e-6)
        assertTrue(MapDetailViewportMath.fractionToDomain(0.5, 1000.0, Float.NaN).isFinite())
        assertTrue(MapDetailViewportMath.domainToFraction(500.0, 1000.0, Float.NaN).isFinite())

        // 4. FullScreenWorkoutScrubberModels.interpolateScrubAltitude
        val validPath = listOf(pt(0.0, 0L, alt = 100.0), pt(100.0, 10L, alt = 200.0))
        assertNull(interpolateScrubAltitude(validPath, Double.NaN))
        assertNull(interpolateScrubAltitude(validPath, Double.POSITIVE_INFINITY))

        // 5. ProfileDomainMath
        assertTrue(ProfileDomainMath.isTracklessWorkout(Double.NaN, 600L))
        assertEquals(0.0, ProfileDomainMath.calculateTotalSpan(ProfileXAxisDomain.DISTANCE, Double.NaN, 0L), 1e-6)
        assertEquals(600.0, ProfileDomainMath.calculateTotalSpan(ProfileXAxisDomain.DISTANCE, Double.NaN, 600L), 1e-6)

        // 6. ActivityCarriageBarMath
        val timeline = ActivityCarriageTimeline(
            segments = listOf(
                ActivityCarriageSegment(
                    mode = PhoneCarriageMode.UNKNOWN,
                    startSec = 0L,
                    endSec = 60L,
                    durationSeconds = 60L,
                    distanceMeters = Double.NaN,
                    durationPercentage = 100f,
                    distancePercentage = 100f
                )
            ),
            modeSummaries = emptyList(),
            totalDurationSeconds = 60L,
            totalDistanceMeters = Double.NaN,
            startSec = 0L,
            endSec = 60L
        )
        val projectedTime = ActivityCarriageBarMath.projectSegmentsToDomain(timeline, isTimeDomain = true, totalSpan = Double.NaN)
        assertTrue(projectedTime.all { it.startDomain.isFinite() && it.endDomain.isFinite() && it.distanceMeters.isFinite() })
        val projectedDist = ActivityCarriageBarMath.projectSegmentsToDomain(timeline, isTimeDomain = false, totalSpan = Double.NaN)
        assertTrue(projectedDist.all { it.startDomain.isFinite() && it.endDomain.isFinite() && it.distanceMeters.isFinite() })
        assertNull(ActivityCarriageBarMath.resolveCursorDomainPosition(validPath, Double.NaN, isTimeDomain = true, isTrackless = false))
    }
}
