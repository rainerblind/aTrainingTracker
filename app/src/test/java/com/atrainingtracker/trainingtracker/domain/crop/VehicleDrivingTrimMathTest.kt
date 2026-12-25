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

package com.atrainingtracker.trainingtracker.domain.crop

import com.atrainingtracker.trainingtracker.testing.Tst

import com.atrainingtracker.banalservice.odometry.MultisportTelemetryAnchor
import com.atrainingtracker.banalservice.odometry.VehicleDrivingEvent
import com.atrainingtracker.banalservice.odometry.VehicleDrivingTriggerReason
import com.atrainingtracker.trainingtracker.ui.aftermath.crop.CropSamplePoint
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for [VehicleDrivingTrimMath] (`REQ-WKO-041.1`, `TST-WKO-041.1`, `ATT-9837`).
 */
class VehicleDrivingTrimMathTest {

    private fun event(
        exitAnchor: MultisportTelemetryAnchor,
        confirmedAnchor: MultisportTelemetryAnchor
    ): VehicleDrivingEvent = VehicleDrivingEvent(
        preDriveExitAnchor = exitAnchor,
        confirmedAnchor = confirmedAnchor,
        detectedSpeedMps = 18.0,
        triggerReason = VehicleDrivingTriggerReason.BIKE_FLAT_OR_UPHILL_MOTORIZED_CRUISE,
        observedGradePercent = 0.0,
        hadPriorActiveBikeHardware = true
    )

    private fun sample(
        rowId: Long,
        index: Int,
        timeTotalS: Long,
        timeActiveS: Long = timeTotalS,
        distanceM: Double = timeTotalS * 5.0
    ): CropSamplePoint = CropSamplePoint(
        rowId = rowId,
        index = index,
        timeStr = null,
        timeTotalS = timeTotalS,
        timeActiveS = timeActiveS,
        distanceTotalM = distanceM,
        latLng = LatLng(48.0, 11.0),
        altitude = 500.0,
        lapNr = 1L
    )

    @Test
    @Tst("TST-WKO-041.1")
    fun testIsAnchorEligibleForLiveTrim_validAnchorAndTail_returnsTrue_tstWko041_1() {
        val evt = event(
            exitAnchor = MultisportTelemetryAnchor(1_700_000_000_000L, 1750, 1800, 9000.0),
            confirmedAnchor = MultisportTelemetryAnchor(1_700_000_030_000L, 1780, 1830, 9600.0)
        )
        assertTrue(VehicleDrivingTrimMath.isAnchorEligibleForLiveTrim(evt))
    }

    @Test
    @Tst("TST-WKO-041.1")
    fun testIsAnchorEligibleForLiveTrim_rejectsNullShortLowActiveOrNonIncreasingAnchors_tstWko041_1() {
        assertFalse(VehicleDrivingTrimMath.isAnchorEligibleForLiveTrim(null))

        val tooShortTotal = event(
            exitAnchor = MultisportTelemetryAnchor(1_700_000_000_000L, 20, 29, 120.0),
            confirmedAnchor = MultisportTelemetryAnchor(1_700_000_030_000L, 50, 59, 600.0)
        )
        assertFalse(VehicleDrivingTrimMath.isAnchorEligibleForLiveTrim(tooShortTotal))

        val tooShortActive = event(
            exitAnchor = MultisportTelemetryAnchor(1_700_000_000_000L, 10, 60, 120.0),
            confirmedAnchor = MultisportTelemetryAnchor(1_700_000_030_000L, 40, 90, 600.0)
        )
        assertFalse(VehicleDrivingTrimMath.isAnchorEligibleForLiveTrim(tooShortActive))

        val noTail = event(
            exitAnchor = MultisportTelemetryAnchor(1_700_000_030_000L, 600, 600, 3000.0),
            confirmedAnchor = MultisportTelemetryAnchor(1_700_000_030_000L, 600, 600, 3000.0)
        )
        assertFalse(VehicleDrivingTrimMath.isAnchorEligibleForLiveTrim(noTail))

        val negativeDistance = event(
            exitAnchor = MultisportTelemetryAnchor(1_700_000_000_000L, 600, 600, -1.0),
            confirmedAnchor = MultisportTelemetryAnchor(1_700_000_030_000L, 630, 630, 500.0)
        )
        assertFalse(VehicleDrivingTrimMath.isAnchorEligibleForLiveTrim(negativeDistance))
    }

    @Test
    @Tst("TST-WKO-041.1")
    fun testResolveTailTrimEndIndex_exactAndGapBoundaryMatches_tstWko041_1() {
        // Non-contiguous rowIds and a pause gap between 40s and 55s
        val samples = listOf(
            sample(rowId = 10, index = 0, timeTotalS = 0, distanceM = 0.0),
            sample(rowId = 12, index = 1, timeTotalS = 20, distanceM = 100.0),
            sample(rowId = 15, index = 2, timeTotalS = 40, distanceM = 200.0),
            sample(rowId = 20, index = 3, timeTotalS = 55, distanceM = 210.0),
            sample(rowId = 25, index = 4, timeTotalS = 100, distanceM = 1210.0)
        )

        // Exact match at 40s -> index 2
        val exact = VehicleDrivingTrimMath.resolveTailTrimEndIndex(
            samples = samples,
            anchor = MultisportTelemetryAnchor(1_700_000_040_000L, 40, 40, 200.0)
        )
        assertEquals(2, exact)
        assertEquals(40L, VehicleDrivingTrimMath.effectiveDurationSeconds(samples, 0, exact!!))

        // Anchor falls in gap (47s) -> largest sample <= 47s is index 2 (40s)
        val gap = VehicleDrivingTrimMath.resolveTailTrimEndIndex(
            samples = samples,
            anchor = MultisportTelemetryAnchor(1_700_000_047_000L, 47, 47, 205.0)
        )
        assertEquals(2, gap)
    }

    @Test
    @Tst("TST-WKO-041.1")
    fun testResolveTailTrimEndIndex_zeroTimeTotalFallsBackToTimeActiveConsistently_tstWko041_1() {
        val samples = listOf(
            sample(rowId = 1, index = 0, timeTotalS = 0, timeActiveS = 0, distanceM = 0.0),
            sample(rowId = 2, index = 1, timeTotalS = 0, timeActiveS = 35, distanceM = 175.0),
            sample(rowId = 3, index = 2, timeTotalS = 0, timeActiveS = 95, distanceM = 1375.0)
        )
        assertTrue(VehicleDrivingTrimMath.shouldUseActiveTimeFallback(samples))

        val endIndex = VehicleDrivingTrimMath.resolveTailTrimEndIndex(
            samples = samples,
            anchor = MultisportTelemetryAnchor(1_700_000_035_000L, 35, 0, 175.0)
        )
        assertEquals(1, endIndex)
        assertEquals(35L, VehicleDrivingTrimMath.effectiveDurationSeconds(samples, 0, endIndex!!))
    }

    @Test
    @Tst("TST-WKO-041.1")
    fun testResolveTailTrimEndIndex_ineligibleShortRetainedNoTailOrShortStream_tstWko041_1() {
        val samples = listOf(
            sample(rowId = 1, index = 0, timeTotalS = 0, distanceM = 0.0),
            sample(rowId = 2, index = 1, timeTotalS = 25, distanceM = 125.0),
            sample(rowId = 3, index = 2, timeTotalS = 80, distanceM = 900.0)
        )

        assertNull(
            VehicleDrivingTrimMath.resolveTailTrimEndIndex(
                samples = samples,
                anchor = MultisportTelemetryAnchor(1_700_000_025_000L, 25, 25, 125.0)
            )
        )
        assertNull(
            VehicleDrivingTrimMath.resolveTailTrimEndIndex(
                samples = samples,
                anchor = MultisportTelemetryAnchor(1_700_000_090_000L, 90, 90, 900.0)
            )
        )
        assertNull(
            VehicleDrivingTrimMath.resolveTailTrimEndIndex(
                samples = listOf(sample(rowId = 1, index = 0, timeTotalS = 0, distanceM = 0.0)),
                anchor = MultisportTelemetryAnchor(1_700_000_040_000L, 40, 40, 200.0)
            )
        )
        assertNull(VehicleDrivingTrimMath.resolveTailTrimEndIndex(samples, null))
    }
}
