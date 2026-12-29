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

import com.atrainingtracker.trainingtracker.util.SnapshotChunkedList
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [ElevationProfilePathSanitizer] (`REQ-TRK-080.2`, `REQ-UI-355`, `ATT-9816`).
 *
 * Verifies single monotonic curve integrity across:
 * 1. Clean monotonic streams (zero-allocation fast path).
 * 2. Concatenated double runs (`[0..9.65 km, 0..9.65 km]`) reproducing `pixel10_live_elevation.png`.
 * 3. Overlapping DB rehydration + live tail merges (`mergeRehydratedPathPoints`).
 * 4. Live O(1) monotonic appends rejecting backward regressions, duplicates, and NaN/negative inputs.
 * 5. Transient `0.0 m` mid-ride dropouts, trailing stray `0.0 m` glitches, and minor GPS jitter.
 */
class ElevationProfilePathSanitizerTest {

    private fun pt(dist: Double, alt: Double? = 500.0, timeSec: Long = 0L): PathPoint =
        PathPoint(distance = dist, latLng = LatLng(48.68, 9.00), altitude = alt, timeSec = timeSec)

    @Test
    fun sanitizeMonotonicPathPoints_cleanStreamReturnsSameReference() {
        val clean = listOf(pt(0.0, 500.0), pt(1000.0, 515.0), pt(2500.0, 540.0))
        val result = ElevationProfilePathSanitizer.sanitizeMonotonicPathPoints(clean)
        assertSame("Clean strictly increasing path must take zero-allocation fast path", clean, result)
    }

    @Test
    fun sanitizeMonotonicPathPoints_doubleOverlappingRunsKeepsOnlyLatestMonotonicCurve() {
        val stalePass = (0..10).map { i -> pt(i * 965.0, 456.0 + i * 4.2) }
        val activePass = (0..10).map { i -> pt(i * 965.0, 530.0 + if (i <= 7) i * 4.7 else (10 - i) * 10.0) }

        val sanitized = ElevationProfilePathSanitizer.sanitizeMonotonicPathPoints(stalePass + activePass)

        assertEquals(activePass.size, sanitized.size)
        assertEquals(530.0, sanitized.first().altitude!!, 0.001)
        assertEquals(9650.0, sanitized.last().distance, 0.001)
        for (i in 1 until sanitized.size) {
            assertTrue("Distance must be strictly increasing at index $i", sanitized[i].distance > sanitized[i - 1].distance)
        }
    }

    @Test
    fun sanitizeMonotonicPathPoints_transientZeroDropoutMidRidePreservesFullHistory() {
        val withGlitch = listOf(
            pt(0.0, 510.0),
            pt(2000.0, 525.0),
            pt(5000.0, 550.0),
            pt(0.0, 456.0), // transient 1-tick null->0 dropout
            pt(5050.0, 551.0),
            pt(9650.0, 498.0)
        )

        val sanitized = ElevationProfilePathSanitizer.sanitizeMonotonicPathPoints(withGlitch)

        assertEquals(listOf(0.0, 2000.0, 5000.0, 5050.0, 9650.0), sanitized.map { it.distance })
        assertEquals(510.0, sanitized.first().altitude!!, 0.001)
    }

    @Test
    fun sanitizeMonotonicPathPoints_dropoutFollowedByMinorBackwardJitterPreservesRideHistory() {
        val dropoutWithJitter = listOf(
            pt(0.0, 510.0),
            pt(2000.0, 525.0),
            pt(5000.0, 550.0),
            pt(0.0, 456.0),     // 1-tick dropout
            pt(4995.0, 549.0),  // minor 5m backward GPS jitter right after dropout
            pt(5050.0, 552.0)
        )

        val sanitized = ElevationProfilePathSanitizer.sanitizeMonotonicPathPoints(dropoutWithJitter)

        assertEquals(listOf(0.0, 2000.0, 5000.0, 5050.0), sanitized.map { it.distance })
        assertEquals(510.0, sanitized.first().altitude!!, 0.001)
        assertEquals(552.0, sanitized.last().altitude!!, 0.001)
    }

    @Test
    fun sanitizeMonotonicTimePathPoints_preservesTracklessIndoorAndOutdoorStationaryPauses() {
        // Trackless indoor workout: distance == 0.0 across all samples while timeSec advances 0..600s
        val trackless = (0..10).map { i -> pt(0.0, 420.0 + i * 2.0, timeSec = i * 60L) }
        val cleanTrackless = ElevationProfilePathSanitizer.sanitizeMonotonicTimePathPoints(trackless)
        assertSame("Clean trackless time-domain stream must take zero-allocation fast path", trackless, cleanTrackless)
        assertEquals(11, cleanTrackless.size)

        // Outdoor TIME-domain workout with stationary pause (equal distance, advancing timeSec)
        val outdoorWithPause = listOf(
            pt(0.0, 500.0, timeSec = 0L),
            pt(2000.0, 520.0, timeSec = 300L),
            pt(2000.0, 521.0, timeSec = 330L),
            pt(2000.0, 520.5, timeSec = 360L),
            pt(4000.0, 545.0, timeSec = 600L)
        )
        val cleanPause = ElevationProfilePathSanitizer.sanitizeMonotonicTimePathPoints(outdoorWithPause)
        assertSame("Clean outdoor TIME-domain stream with stationary pauses must preserve every sample", outdoorWithPause, cleanPause)
        assertEquals(5, cleanPause.size)

        // Backward timeSec anomaly is dropped while preserving surrounding stationary samples
        val withBackwardTime = listOf(
            pt(0.0, 500.0, timeSec = 0L),
            pt(2000.0, 520.0, timeSec = 300L),
            pt(2000.0, 521.0, timeSec = 250L), // backward time glitch
            pt(2000.0, 522.0, timeSec = 360L),
            pt(4000.0, 545.0, timeSec = 600L)
        )
        val sanitizedTime = ElevationProfilePathSanitizer.sanitizeMonotonicTimePathPoints(withBackwardTime)
        assertEquals(listOf(0L, 300L, 360L, 600L), sanitizedTime.map { it.timeSec })
    }

    @Test
    fun sanitizeMonotonicPathPoints_trailingStrayZeroGlitchPreservesPriorRun() {
        val withTrailingZero = listOf(
            pt(0.0, 510.0),
            pt(4500.0, 540.0),
            pt(9650.0, 498.0),
            pt(0.0, 456.0)
        )

        val sanitized = ElevationProfilePathSanitizer.sanitizeMonotonicPathPoints(withTrailingZero)

        assertEquals(listOf(0.0, 4500.0, 9650.0), sanitized.map { it.distance })
    }

    @Test
    fun sanitizeMonotonicPathPoints_minorJitterAndDuplicateDistancesAreCleaned() {
        val messy = listOf(
            pt(0.0, 500.0),
            pt(1000.0, null),
            pt(1000.0, 512.0),
            pt(995.0, 511.0), // minor 5m backward jitter
            pt(2000.0, 525.0)
        )

        val sanitized = ElevationProfilePathSanitizer.sanitizeMonotonicPathPoints(messy)

        assertEquals(listOf(0.0, 1000.0, 2000.0), sanitized.map { it.distance })
        assertEquals(512.0, sanitized[1].altitude!!, 0.001)
    }

    @Test
    fun mergeRehydratedPathPoints_eliminatesOverlapAndAppendsOnlyForwardLiveTail() {
        val historical = listOf(pt(0.0, 530.0), pt(3000.0, 545.0), pt(7000.0, 563.0))
        val overlappingLive = listOf(pt(0.0, 456.0), pt(5000.0, 480.0), pt(7000.0, 563.0), pt(8500.0, 520.0), pt(9650.0, 498.0))

        val merged = ElevationProfilePathSanitizer.mergeRehydratedPathPoints(historical, overlappingLive)

        assertEquals(listOf(0.0, 3000.0, 7000.0, 8500.0, 9650.0), merged.map { it.distance })
        assertEquals(530.0, merged.first().altitude!!, 0.001)
        assertEquals(498.0, merged.last().altitude!!, 0.001)
    }

    @Test
    fun mergeRehydratedPathPoints_fullDuplicateLivePassProducesSingleCurve() {
        val historical = listOf(pt(0.0, 530.0), pt(5000.0, 555.0), pt(9650.0, 498.0))
        val duplicateLive = listOf(pt(0.0, 456.0), pt(5000.0, 477.0), pt(9650.0, 498.0))

        val merged = ElevationProfilePathSanitizer.mergeRehydratedPathPoints(historical, duplicateLive)

        assertEquals(historical, merged)
    }

    @Test
    fun appendMonotonicLivePathPoint_rejectsBackwardDuplicateAndNonFinitePoints() {
        val appendFn: (List<PathPoint>, PathPoint) -> SnapshotChunkedList<PathPoint> = { cur, el ->
            if (cur is SnapshotChunkedList<PathPoint>) cur.append(el) else SnapshotChunkedList.from(cur).append(el)
        }
        var stream: List<PathPoint> = SnapshotChunkedList.empty()
        stream = ElevationProfilePathSanitizer.appendMonotonicLivePathPoint(stream, pt(Double.NaN, 500.0), appendFn)
        assertTrue(stream.isEmpty())

        stream = ElevationProfilePathSanitizer.appendMonotonicLivePathPoint(stream, pt(100.0, 505.0), appendFn)
        stream = ElevationProfilePathSanitizer.appendMonotonicLivePathPoint(stream, pt(100.0, 506.0), appendFn) // duplicate
        stream = ElevationProfilePathSanitizer.appendMonotonicLivePathPoint(stream, pt(0.0, 456.0), appendFn)   // backward drop
        stream = ElevationProfilePathSanitizer.appendMonotonicLivePathPoint(stream, pt(250.0, 512.0), appendFn)

        assertEquals(listOf(100.0, 250.0), stream.map { it.distance })
    }

    @Test
    fun resolveReadableDistanceStep_preservesFullWidthStepAndScalesNarrowPlotsEvenly() {
        // Full Pixel 10 portrait width (~883px plot at 2.625x density, pitch ~91.5px >= 63+24px)
        val fullWidthStep = ElevationProfileZoomMath.resolveReadableDistanceStep(
            visibleDist = 9650.0,
            unit = com.atrainingtracker.trainingtracker.MyUnits.METRIC,
            plotWidthPx = 883f,
            minTickPitchPx = 87f
        )
        assertEquals(1_000.0, fullWidthStep, 0.001)

        // Narrow split-pane / card width (~360px plot): 1 km pitch = 37px < 87px -> cleanly steps up to 5 km (186px)
        val narrowStep = ElevationProfileZoomMath.resolveReadableDistanceStep(
            visibleDist = 9650.0,
            unit = com.atrainingtracker.trainingtracker.MyUnits.METRIC,
            plotWidthPx = 360f,
            minTickPitchPx = 87f
        )
        assertEquals(5_000.0, narrowStep, 0.001)
    }
}
