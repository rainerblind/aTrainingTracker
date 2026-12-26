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

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Direct behavioral tests for [TelemetryChartCacheHelpers] covering min-max viewport downsampling,
 * telemetry curve/dot/gap/drift/overlay caching, and coalesced elevation color runs
 * (`REQ-UI-2821.3`, `TST-UI-2821.2`, `ATT-10238`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TelemetryChartCacheHelpersTest {

    private val origin = LatLng(48.52, 9.05)

    @Test
    @Tst("TST-UI-2821.2")
    fun downsampleSegmentMinMax_preservesBoundaryAnchorsSpikesAndOffViewportSemantics() {
        // Short segment & invalid bucket count pass through unchanged
        val twoPts = listOf(
            TelemetryPlotPoint(Offset(10f, 50f), 100.0),
            TelemetryPlotPoint(Offset(90f, 40f), 110.0)
        )
        assertEquals(twoPts, downsampleSegmentMinMax(twoPts, 0f, 100f, 10))
        assertEquals(twoPts, downsampleSegmentMinMax(twoPts, 0f, 100f, 0))

        // Completely off-viewport returns empty
        val offLeft = (0..5).map { TelemetryPlotPoint(Offset(it * 5f, 50f), 100.0) }
        assertTrue(downsampleSegmentMinMax(offLeft, 100f, 200f, 10).isEmpty())

        // Sparse segment crossing viewport retains exact left & right anchors
        val crossing = listOf(
            TelemetryPlotPoint(Offset(0f, 80f), 100.0),
            TelemetryPlotPoint(Offset(40f, 60f), 120.0),
            TelemetryPlotPoint(Offset(250f, 20f), 180.0),
            TelemetryPlotPoint(Offset(400f, 30f), 170.0)
        )
        val clipped = downsampleSegmentMinMax(crossing, 100f, 200f, 10)
        assertEquals(2, clipped.size)
        assertEquals(40f, clipped.first().offset.x, 1e-4f)
        assertEquals(250f, clipped.last().offset.x, 1e-4f)

        // Dense segment preserves exact min/max spike values and chronological X order
        val dense = (0..500).map { i ->
            val y = when (i) {
                123 -> 2f // extreme top spike
                347 -> 98f // extreme bottom valley
                else -> 50f
            }
            TelemetryPlotPoint(Offset(i.toFloat(), y), y.toDouble())
        }
        val downsampled = downsampleSegmentMinMax(dense, 0f, 500f, maxBuckets = 20)
        assertTrue("Downsampled count must be bounded", downsampled.size <= 42)
        assertEquals(0f, downsampled.first().offset.x, 1e-4f)
        assertEquals(500f, downsampled.last().offset.x, 1e-4f)
        assertTrue("Extreme spike must be preserved", downsampled.any { it.offset.y == 2f })
        assertTrue("Extreme valley must be preserved", downsampled.any { it.offset.y == 98f })
        for (i in 1 until downsampled.size) {
            assertTrue("Points must remain strictly non-decreasing in X", downsampled[i].offset.x >= downsampled[i - 1].offset.x)
        }
    }

    @Test
    @Tst("TST-UI-2821.2")
    fun buildCachedTelemetryCurveGeometry_handlesSingleZoneDotsGapsFreshDriftAndOverlays() {
        val hrThresholds = HeartRateZoneThresholds(130, 145, 160, 175)
        val zoneBands = TelemetryZoneMath.calculateHeartRateZoneBands(hrThresholds, 100.0, 190.0)
        val strokeStops = TelemetryZoneMath.buildZoneBandsVerticalGradientStops(zoneBands, 100.0, 190.0, false)
        val fillStops = TelemetryZoneMath.buildZoneBandsVerticalGradientStops(zoneBands, 100.0, 190.0, false, 0.22f, 0.04f)

        // Single valid point surrounded by nulls -> 1 canonical zone-colored single dot, 0 curves
        val singlePts = listOf(
            PathPoint(distance = 0.0, latLng = origin, timeSec = 0L, hr = null),
            PathPoint(distance = 500.0, latLng = origin, timeSec = 60L, hr = 120), // Z1
            PathPoint(distance = 1000.0, latLng = origin, timeSec = 120L, hr = null)
        )
        val singleGeom = buildCachedTelemetryCurveGeometry(
            pathPoints = singlePts,
            rawValues = listOf(null, 120.0, null),
            metricType = TelemetryMetricType.HEART_RATE,
            startDist = 0.0,
            visibleSpan = 1000.0,
            dataMin = 100.0,
            dataMax = 190.0,
            startPaddingPx = 50f,
            topPaddingPx = 8f,
            chartWidthPx = 300f,
            chartHeightPx = 80f,
            densityPxPerDp = 2f,
            accentColor = Color.Red,
            useZoneColoredCurve = true,
            zoneStrokeStops = strokeStops,
            zoneFillStops = fillStops,
            effectiveHrThresholds = hrThresholds
        )
        assertEquals(1, singleGeom.singleDots.size)
        assertEquals(TTColor.Zone1, singleGeom.singleDots.first().color)
        assertNotNull("Zoned curve must emit vertical gradient strokeBrush", singleGeom.strokeBrush)
        assertEquals(1, singleGeom.plottedPointCount)

        // Fresh HR overlay with cardiac drift (actual > fresh) & calibration window + multi-sensor overlay
        val longPts = (0..10).map { idx ->
            PathPoint(distance = idx * 400.0, latLng = origin, timeSec = idx * 400L, hr = 140 + idx * 4)
        }
        val rawHr = longPts.map { it.hr?.toDouble() }
        val freshHr = longPts.mapIndexed { idx, _ -> if (idx < 4) 142.0 else 145.0 }
        val secondaryOverlay = listOf(
            TelemetrySourceSeries(
                metricType = TelemetryMetricType.HEART_RATE,
                sourceName = "Polar Verity",
                columnName = "hr_verity",
                points = longPts.map { TelemetrySourcePoint(it.distance, it.timeSec, (it.hr ?: 140) - 3.0) },
                meanValue = 157.0
            )
        )
        val driftGeom = buildCachedTelemetryCurveGeometry(
            pathPoints = longPts,
            rawValues = rawHr,
            metricType = TelemetryMetricType.HEART_RATE,
            isTimeDomain = true,
            startDist = 0.0,
            visibleSpan = 4000.0,
            dataMin = 120.0,
            dataMax = 190.0,
            startPaddingPx = 50f,
            topPaddingPx = 8f,
            chartWidthPx = 300f,
            chartHeightPx = 80f,
            densityPxPerDp = 2f,
            accentColor = Color.Red,
            useZoneColoredCurve = true,
            zoneStrokeStops = strokeStops,
            zoneFillStops = fillStops,
            effectiveHrThresholds = hrThresholds,
            canRenderFreshModelOverlay = true,
            effectiveShowFreshModel = true,
            freshHrTrajectory = freshHr,
            activeOverlaySeries = secondaryOverlay,
            allOverlaySeries = secondaryOverlay
        )
        assertEquals(1, driftGeom.strokePaths.size)
        assertNotNull("Calibration window 480..3300s must resolve", driftGeom.calibWindowBounds)
        assertNotNull("Fresh HR dashed curve must be built", driftGeom.freshModelPath)
        assertNotNull("Fresh HR stroke must be built", driftGeom.freshModelStroke)
        assertTrue("Cardiac drift polygon must be generated where actual > fresh", driftGeom.driftPolygons.isNotEmpty())
        assertEquals(1, driftGeom.overlayCurves.size)
        assertEquals(
            overlayStrokeColor(0, isDarkSurface = false, avoidZoneColors = true),
            driftGeom.overlayCurves.first().color
        )
    }

    @Test
    @Tst("TST-UI-2821.2")
    fun buildCachedTelemetryCurveGeometry_recordsHrvArtifactGapsAndNonZonedNullStrokeBrush() {
        val hrvPts = listOf(
            PathPoint(distance = 0.0, latLng = origin, timeSec = 0L, hrvRmssd = 40.0, hrvArtifactRate = 1.0),
            PathPoint(distance = 100.0, latLng = origin, timeSec = 30L, hrvRmssd = 42.0, hrvArtifactRate = 2.0),
            PathPoint(distance = 200.0, latLng = origin, timeSec = 60L, hrvRmssd = 95.0, hrvArtifactRate = 11.0),
            PathPoint(distance = 300.0, latLng = origin, timeSec = 90L, hrvRmssd = 38.0, hrvArtifactRate = 1.5),
            PathPoint(distance = 400.0, latLng = origin, timeSec = 120L, hrvRmssd = 36.0, hrvArtifactRate = 1.0),
            PathPoint(distance = 500.0, latLng = origin, timeSec = 150L, hrvRmssd = 80.0, hrvArtifactRate = 15.0)
        )
        val geom = buildCachedTelemetryCurveGeometry(
            pathPoints = hrvPts,
            rawValues = hrvPts.map { it.hrvRmssd },
            metricType = TelemetryMetricType.HRV_RMSSD,
            startDist = 0.0,
            visibleSpan = 500.0,
            dataMin = 0.0,
            dataMax = 60.0,
            startPaddingPx = 50f,
            topPaddingPx = 8f,
            chartWidthPx = 300f,
            chartHeightPx = 80f,
            densityPxPerDp = 2f,
            accentColor = Color.Blue,
            useZoneColoredCurve = false
        )
        assertEquals(2, geom.strokePaths.size)
        assertEquals(2, geom.gapIntervals.size) // interior gap + trailing artifact gap to plotEndX
        assertEquals(350f, geom.gapIntervals.last().endX, 1e-3f)
        assertNull("Non-zoned metric must leave strokeBrush null", geom.strokeBrush)
    }

    @Test
    @Tst("TST-UI-2821.2")
    fun buildCachedElevationCurveGeometry_coalescesContiguousColorRunsAndBuildsOverlays() {
        val segments = listOf(
            ElevationSegment(dist1 = 0.0, timeSec1 = 0L, altNorm1 = 0.2f, dist2 = 100.0, timeSec2 = 20L, altNorm2 = 0.4f, color = TTColor.Zone2),
            ElevationSegment(dist1 = 100.0, timeSec1 = 20L, altNorm1 = 0.4f, dist2 = 200.0, timeSec2 = 40L, altNorm2 = 0.6f, color = TTColor.Zone2),
            ElevationSegment(dist1 = 200.0, timeSec1 = 40L, altNorm1 = 0.6f, dist2 = 300.0, timeSec2 = 60L, altNorm2 = 0.8f, color = TTColor.Zone4),
            ElevationSegment(dist1 = 300.0, timeSec1 = 60L, altNorm1 = Float.NaN, dist2 = 400.0, timeSec2 = 80L, altNorm2 = 0.9f, color = TTColor.Zone4),
            ElevationSegment(dist1 = 400.0, timeSec1 = 80L, altNorm1 = 0.8f, dist2 = 500.0, timeSec2 = 100L, altNorm2 = 1.0f, color = TTColor.Zone4)
        )
        val overlay = listOf(
            TelemetrySourceSeries(
                metricType = TelemetryMetricType.ALTITUDE,
                sourceName = "GPS",
                columnName = "alt_gps",
                points = listOf(
                    TelemetrySourcePoint(0.0, 0L, 120.0),
                    TelemetrySourcePoint(250.0, 50L, 160.0),
                    TelemetrySourcePoint(500.0, 100L, 200.0)
                ),
                meanValue = 160.0
            )
        )
        val geom = buildCachedElevationCurveGeometry(
            segments = segments,
            isTimeDomain = false,
            currentStartDist = 0.0,
            visibleSpan = 500.0,
            minAlt = 100.0,
            altRange = 100.0,
            width = 300f,
            height = 100f,
            densityPxPerDp = 2f,
            activeOverlaySeries = overlay,
            allOverlaySeries = overlay
        )
        assertEquals(3, geom.runs.size)
        assertEquals(TTColor.Zone2, geom.runs[0].color)
        assertEquals(TTColor.Zone4, geom.runs[1].color)
        assertEquals(TTColor.Zone4, geom.runs[2].color)
        assertEquals(1, geom.overlayCurves.size)

        // Zero altRange suppresses elevation overlays cleanly
        val degenerate = buildCachedElevationCurveGeometry(
            segments = segments,
            currentStartDist = 0.0,
            visibleSpan = 500.0,
            minAlt = 100.0,
            altRange = 0.0,
            width = 300f,
            height = 100f,
            activeOverlaySeries = overlay,
            allOverlaySeries = overlay
        )
        assertTrue(degenerate.overlayCurves.isEmpty())
    }
}
