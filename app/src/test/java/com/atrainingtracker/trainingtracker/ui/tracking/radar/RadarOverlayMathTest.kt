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

package com.atrainingtracker.trainingtracker.ui.tracking.radar

import com.atrainingtracker.banalservice.devices.radar.LaneState
import com.atrainingtracker.banalservice.devices.radar.RadarConnectionState
import com.atrainingtracker.banalservice.devices.radar.RadarSource
import com.atrainingtracker.banalservice.devices.radar.RadarState
import com.atrainingtracker.banalservice.devices.radar.RadarTarget
import com.atrainingtracker.banalservice.devices.radar.RiderTurnSnapshot
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.banalservice.devices.radar.VehicleSizeCategory
import com.atrainingtracker.trainingtracker.settings.RadarTrafficOrientation
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for [RadarOverlayMath] off-axis & sharp-turn overlay exit guards
 * (`REQ-TRK-105.4`, `TST-TRK-105.4`, `ATT-10652`).
 */
class RadarOverlayMathTest {

    private fun target(
        id: Int,
        rangeM: Float,
        latM: Float? = null,
        speedMps: Float = 8.0f,
        lane: LaneState = LaneState.PASSING_LANE
    ) = RadarTarget(
        targetId = id,
        rangeMeters = rangeM,
        approachSpeedMps = speedMps,
        threatLevel = ThreatLevel.APPROACHING,
        lateralOffsetMeters = latM,
        laneState = lane,
        vehicleSizeCategory = VehicleSizeCategory.CAR
    )

    @Test
    @Tst("TST-TRK-105.4")
    fun resolveSmartOverlayExitStyle_suppressesTopPassOutOnTurnsAndPreservesStraightOvertakes_tstTrk105_4() {
        // 1. Sharp rider turn detector threshold (>= 30 deg heading delta or >= 0.30 rad/s sustained yaw)
        assertFalse(RadarOverlayExitMath.isSharpRiderTurn(RiderTurnSnapshot(0.0, 0.0)))
        assertFalse(RadarOverlayExitMath.isSharpRiderTurn(RiderTurnSnapshot(Math.toRadians(15.0), 0.15)))
        assertTrue(RadarOverlayExitMath.isSharpRiderTurn(RiderTurnSnapshot(Math.toRadians(35.0), 0.10)))
        assertTrue(RadarOverlayExitMath.isSharpRiderTurn(RiderTurnSnapshot(Math.toRadians(10.0), 0.35)))
        assertFalse(RadarOverlayExitMath.isSharpRiderTurn(RiderTurnSnapshot(Double.NaN, Double.NaN)))

        // 2. Authentic 2026-12-17 sharp-turn raw & stabilized final frames (tid=167, 209, 85, 109) NEVER trigger PASS_OUT_TOP
        val raw167 = target(167, rangeM = 4.8f, latM = 27.4f, speedMps = 10.0f)
        val stab167 = target(167, rangeM = 27.8f, latM = 4.5f, speedMps = 0.0f)
        val raw209 = target(209, rangeM = 10.9f, latM = 43.4f, speedMps = 16.5f)
        val stab209 = target(209, rangeM = 44.7f, latM = 4.5f, speedMps = 0.0f)
        val raw85 = target(85, rangeM = 3.6f, latM = 6.3f, speedMps = 2.0f)
        val raw109 = target(109, rangeM = 0.7f, latM = -8.2f, speedMps = 4.0f)
        for (t in listOf(raw167, stab167, raw209, stab209, raw85, raw109)) {
            assertEquals("Off-axis tid=${t.targetId} must route to LATERAL_FADE_OUT", RadarExitStyle.LATERAL_FADE_OUT, RadarOverlayExitMath.resolveSmartOverlayExitStyle(t))
            assertFalse("Off-axis tid=${t.targetId} must suppress PASS_OUT_TOP", RadarOverlayMath.shouldTriggerPassOutExit(t))
        }

        // 3. Sharp rider turn suppresses PASS_OUT_TOP for non-proximal targets (> 5 m Euclidean) on BOTH 2D and 1D radar
        val midTurn2D = target(77, rangeM = 12.0f, latM = 2.5f, speedMps = 6.0f)
        val midTurn1D = target(78, rangeM = 12.0f, latM = null, speedMps = 6.0f, lane = LaneState.UNKNOWN)
        assertEquals(RadarExitStyle.LATERAL_FADE_OUT, RadarOverlayExitMath.resolveSmartOverlayExitStyle(midTurn2D, isSharpRiderTurn = true))
        assertEquals(RadarExitStyle.NONE, RadarOverlayExitMath.resolveSmartOverlayExitStyle(midTurn1D, isSharpRiderTurn = true))
        assertFalse(RadarOverlayMath.shouldTriggerPassOutExit(midTurn2D, isSharpRiderTurn = true))
        assertFalse(RadarOverlayMath.shouldTriggerPassOutExit(midTurn1D, isSharpRiderTurn = true))
        // True close proximity (<= 5 m) inside corridor still passes out cleanly even during a turn
        val closeTurnPass = target(79, rangeM = 2.5f, latM = -2.0f, speedMps = 6.0f)
        assertEquals(RadarExitStyle.PASS_OUT_TOP, RadarOverlayExitMath.resolveSmartOverlayExitStyle(closeTurnPass, isSharpRiderTurn = true))

        // 4. Authentic straight-road overtakes (tid=169, tid=62, 18.0 m / -1.8 m boundary, 1D V1) preserve PASS_OUT_TOP
        val overtake169 = target(169, rangeM = 0.3f, latM = 3.6f, speedMps = 2.0f)
        val overtake62 = target(62, rangeM = 1.8f, latM = 0.0f, speedMps = 37.0f, lane = LaneState.IN_RIDER_LANE)
        val boundary18m = target(1, rangeM = 18.0f, latM = -1.8f, speedMps = 15.0f)
        val v1Overtake = target(2, rangeM = 10.0f, latM = null, speedMps = 12.0f, lane = LaneState.UNKNOWN)
        for (t in listOf(overtake169, overtake62, boundary18m, v1Overtake)) {
            assertEquals("Authentic overtake tid=${t.targetId} must keep PASS_OUT_TOP", RadarExitStyle.PASS_OUT_TOP, RadarOverlayExitMath.resolveSmartOverlayExitStyle(t))
            assertTrue(RadarOverlayMath.shouldTriggerPassOutExit(t))
        }
        // Distant straight-road departure (> 18 m, in-corridor) and non-finite range return NONE
        assertEquals(RadarExitStyle.NONE, RadarOverlayExitMath.resolveSmartOverlayExitStyle(target(3, 60.0f, 0.0f)))
        assertEquals(RadarExitStyle.NONE, RadarOverlayExitMath.resolveSmartOverlayExitStyle(target(4, Float.NaN, 0.0f)))

        // 5. Lateral exit horizontal swipe (RHT vs LHT), fixed Y, fixed scale, and 1 -> 0 alpha fade
        val rhtRightMid = RadarOverlayExitMath.calculateSmartOverlayLateralExitHorizontalOffsetPx(
            startOffsetPx = 300, exitProgress = 0.5f, lateralOffsetMeters = 6.0f,
            trafficOrientation = RadarTrafficOrientation.RIGHT_HAND, markerWidthPx = 100
        )
        val rhtLeftMid = RadarOverlayExitMath.calculateSmartOverlayLateralExitHorizontalOffsetPx(
            startOffsetPx = 100, exitProgress = 0.5f, lateralOffsetMeters = -6.0f,
            trafficOrientation = RadarTrafficOrientation.RIGHT_HAND, markerWidthPx = 100
        )
        val lhtRightMid = RadarOverlayExitMath.calculateSmartOverlayLateralExitHorizontalOffsetPx(
            startOffsetPx = 100, exitProgress = 0.5f, lateralOffsetMeters = 6.0f,
            trafficOrientation = RadarTrafficOrientation.LEFT_HAND, markerWidthPx = 100
        )
        assertTrue("RHT +lat must swipe right (> 300, was $rhtRightMid)", rhtRightMid > 350)
        assertTrue("RHT -lat must swipe left (< 100, was $rhtLeftMid)", rhtLeftMid < 50)
        assertTrue("LHT +lat must mirror swipe left (< 100, was $lhtRightMid)", lhtRightMid < 50)

        val baseY = RadarOverlayMath.calculateSmartOverlayVerticalOffsetPx(0.40f, 1000f, 100)
        val lateralExitY = RadarOverlayMath.resolveSmartOverlayYOffsetPx(0.40f, 0.40f, 0.75f, 1000f, 100, RadarExitStyle.LATERAL_FADE_OUT)
        val topExitY = RadarOverlayMath.resolveSmartOverlayYOffsetPx(0.40f, 0.40f, 0.75f, 1000f, 100, RadarExitStyle.PASS_OUT_TOP)
        assertEquals("LATERAL_FADE_OUT must keep vertical Y fixed (never shoot upward)", baseY, lateralExitY)
        assertTrue("PASS_OUT_TOP must glide upward (< baseY)", topExitY < baseY - 200)

        val scaleStart = RadarOverlayMath.resolveTopDownSilhouetteScale(0.40f, 0.40f, 175f, 0.0f, RadarExitStyle.LATERAL_FADE_OUT)
        val scaleEnd = RadarOverlayMath.resolveTopDownSilhouetteScale(0.40f, 0.40f, 175f, 1.0f, RadarExitStyle.LATERAL_FADE_OUT)
        assertEquals("LATERAL_FADE_OUT must keep silhouette scale fixed", scaleStart, scaleEnd, 1e-4f)
        assertEquals(1.0f, RadarOverlayExitMath.calculateSmartOverlayExitAlpha(RadarExitStyle.PASS_OUT_TOP, 0.75f), 1e-4f)
        assertEquals(0.25f, RadarOverlayExitMath.calculateSmartOverlayExitAlpha(RadarExitStyle.LATERAL_FADE_OUT, 0.75f), 1e-4f)
        assertEquals(0.0f, RadarOverlayExitMath.calculateSmartOverlayExitAlpha(RadarExitStyle.LATERAL_FADE_OUT, 1.0f), 1e-4f)

        // 6. RadarPassOutExitSession integrates exitStyle end-to-end across tid=167, tid=169, and sharp-turn 1D suppression
        val session = RadarPassOutExitSession()
        val active = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(raw167, overtake169),
            source = RadarSource.BLE
        )
        val clear = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.NONE,
            targets = emptyList(),
            source = RadarSource.BLE
        )
        assertTrue(session.update(active, 175f, true, isConnected = true, isSmartOverlay = true).isEmpty())
        val exits = session.update(clear, 140f, false, isConnected = true, isSmartOverlay = true)
        assertEquals(2, exits.size)
        val byId = exits.associateBy { it.target.targetId }
        assertEquals(RadarExitStyle.LATERAL_FADE_OUT, byId[167]!!.exitStyle)
        assertEquals(RadarExitStyle.PASS_OUT_TOP, byId[169]!!.exitStyle)
    }

    @Test
    @Tst("TST-TRK-062.1")
    fun compactStripMarkerScale_followsSharedLogCurveWithRailFitAndSafeBounds_tstTrk062_1() {
        // 1. Exact checkpoints on 175 m (V2) & 140 m (V1) matching shared u(d) derivative curve (0.50x..1.20x)
        assertEquals(0.500f, RadarOverlayMath.calculateCompactStripMarkerScale(175f, 175f), 0.001f)
        assertEquals(0.560f, RadarOverlayMath.calculateCompactStripMarkerScale(100f, 175f), 0.005f)
        assertEquals(0.635f, RadarOverlayMath.calculateCompactStripMarkerScale(60f, 175f), 0.005f)
        assertEquals(0.800f, RadarOverlayMath.calculateCompactStripMarkerScale(25f, 175f), 0.005f)
        assertEquals(0.844f, RadarOverlayMath.calculateCompactStripMarkerScale(20f, 175f), 0.005f)
        assertEquals(0.971f, RadarOverlayMath.calculateCompactStripMarkerScale(10f, 175f), 0.005f)
        assertEquals(1.067f, RadarOverlayMath.calculateCompactStripMarkerScale(5f, 175f), 0.005f)
        assertEquals(1.200f, RadarOverlayMath.calculateCompactStripMarkerScale(0f, 175f), 0.001f)

        assertEquals(0.500f, RadarOverlayMath.calculateCompactStripMarkerScale(140f, 140f), 0.001f)
        assertEquals(1.200f, RadarOverlayMath.calculateCompactStripMarkerScale(0f, 140f), 0.001f)

        // 2. Strict monotonicity across every integer meter [0..140] and [0..175] + range/fraction equivalence
        for (maxRange in listOf(140f, 175f)) {
            var prev = Float.POSITIVE_INFINITY
            for (d in 0..maxRange.toInt()) {
                val byRange = RadarOverlayMath.calculateCompactStripMarkerScale(d.toFloat(), maxRange)
                val fraction = RadarOverlayMath.normalizeRadarRange(d.toFloat(), maxRange)
                val byFraction = resolveCompactStripMarkerScale(fraction, maxRange)
                assertTrue("Scale at ${d}m/$maxRange must be in [0.50, 1.20], got $byRange", byRange in 0.50f..1.20f)
                assertTrue("Scale must decrease strictly with distance at ${d}m/$maxRange ($byRange < $prev)", byRange < prev)
                assertEquals("Fraction-based scale must match range-based scale at ${d}m/$maxRange", byRange, byFraction, 1e-4f)
                prev = byRange
            }
        }

        // 3. Clamping & non-finite safety (<= 0 m, > maxRange, maxRange <= 0, NaN, +/-Infinity)
        assertEquals(1.200f, RadarOverlayMath.calculateCompactStripMarkerScale(-12f, 175f), 0.001f)
        assertEquals(0.500f, RadarOverlayMath.calculateCompactStripMarkerScale(250f, 175f), 0.001f)
        assertEquals(1.200f, RadarOverlayMath.calculateCompactStripMarkerScale(30f, 0f), 0.001f)
        assertEquals(1.200f, RadarOverlayMath.calculateCompactStripMarkerScale(30f, -10f), 0.001f)
        assertEquals(1.200f, RadarOverlayMath.calculateCompactStripMarkerScale(Float.NaN, 175f), 0.001f)
        assertEquals(1.200f, RadarOverlayMath.calculateCompactStripMarkerScale(Float.POSITIVE_INFINITY, 175f), 0.001f)
        assertEquals(1.200f, RadarOverlayMath.calculateCompactStripMarkerScale(Float.NEGATIVE_INFINITY, 175f), 0.001f)
        assertEquals(1.200f, RadarOverlayMath.calculateCompactStripMarkerScale(30f, Float.NaN), 0.001f)

        // 4. V1/V2 category sizing: >= 5.0 dp min visible diameter, rail-fit <= inner width, strict category order
        val track1D = RadarOverlayMath.COMPACT_STRIP_TRACK_WIDTH_1D_DP // 22 dp -> 18 dp inner (1 dp border + 1 dp gap)
        val track2D = RadarOverlayMath.COMPACT_STRIP_TRACK_WIDTH_2D_DP // 28 dp -> 24 dp inner (1 dp border + 1 dp gap)
        val inner1D = track1D - 2f * RadarOverlayMath.COMPACT_STRIP_RAIL_HORIZONTAL_INSET_DP
        val inner2D = track2D - 2f * RadarOverlayMath.COMPACT_STRIP_RAIL_HORIZONTAL_INSET_DP

        for (d in listOf(0f, 5f, 20f, 60f, 100f, 175f)) {
            val lightW = 10f * RadarOverlayMath.calculateCompactStripMarkerScale(d, 175f, 10f, track2D)
            val carW = 14f * RadarOverlayMath.calculateCompactStripMarkerScale(d, 175f, 14f, track2D)
            val truckW = 20f * RadarOverlayMath.calculateCompactStripMarkerScale(d, 175f, 20f, track2D)
            assertTrue("UNKNOWN_OR_LIGHT at ${d}m must stay >= 5.0 dp (got $lightW)", lightW >= 5.0f - 1e-3f)
            assertTrue("Strict V2 category ordering at ${d}m: $lightW < $carW < $truckW", lightW < carW && carW < truckW)
            assertTrue("TRUCK_OR_BUS width at ${d}m must fit inside 2D inner rail ($truckW <= $inner2D)", truckW <= inner2D + 1e-3f)
        }
        val v1CloseW = 10f * RadarOverlayMath.calculateCompactStripMarkerScale(0f, 140f, 10f, track1D)
        assertEquals(12.0f, v1CloseW, 0.01f)
        assertTrue("1D V1 peak width must fit inside 1D inner rail ($v1CloseW <= $inner1D)", v1CloseW <= inner1D)

        // Defensive rail-fit cap: a wide 20 dp marker on a narrower 22 dp rail caps strictly to 18 dp inner width
        val defensiveTruckScale = RadarOverlayMath.calculateCompactStripMarkerScale(0f, 140f, 20f, track1D)
        assertEquals(0.90f, defensiveTruckScale, 0.001f)
        assertTrue(20f * defensiveTruckScale <= inner1D + 1e-3f)

        // 5. Dynamic horizontal lateral offset clamping keeps scaled markers strictly inside rail borders
        assertEquals(-6.0f, RadarOverlayMath.clampCompactStripHorizontalOffsetDp(-6.0f, 9.0f, track2D), 0.001f)
        assertEquals(-3.60f, RadarOverlayMath.clampCompactStripHorizontalOffsetDp(-6.0f, 16.8f, track2D), 0.001f)
        assertEquals(3.60f, RadarOverlayMath.clampCompactStripHorizontalOffsetDp(6.0f, 16.8f, track2D), 0.001f)
        assertEquals(0.0f, RadarOverlayMath.clampCompactStripHorizontalOffsetDp(-6.0f, 24.0f, track2D), 0.001f)
        assertEquals(0.0f, RadarOverlayMath.clampCompactStripHorizontalOffsetDp(Float.NaN, 12.0f, track2D), 0.001f)
        assertEquals(0.0f, RadarOverlayMath.clampCompactStripHorizontalOffsetDp(-4.0f, Float.NaN, track2D), 0.001f)
    }
}
