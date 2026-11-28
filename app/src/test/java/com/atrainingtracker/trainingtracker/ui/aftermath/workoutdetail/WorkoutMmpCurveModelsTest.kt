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

import com.atrainingtracker.trainingtracker.database.WorkoutMmpBenchmarkQueries
import com.atrainingtracker.trainingtracker.physiology.MmpDensityCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for [WorkoutMmpCurveMath] and [WorkoutMmpDuration] (`TST-REV-023.2`, `REQ-REV-023.2`).
 */
class WorkoutMmpCurveModelsTest {

    @Test
    fun buildUiModel_distinguishesNewPrTiedPrAndBelowPr_withoutSelfComparison() {
        val snapshot = WorkoutMmpBenchmarkQueries.Snapshot(
            workoutId = 42L,
            sessionPeaks = mapOf(
                5 to 892.0,
                60 to 465.0,
                300 to 352.0,
                1200 to 308.0
            ),
            allTimePrExcludingCurrent = mapOf(
                5 to 860.0,
                60 to 485.0,
                300 to 340.0,
                1200 to 308.0
            ),
            rolling42DayPrExcludingCurrent = mapOf(
                5 to 810.0,
                60 to 450.0,
                300 to 325.0,
                1200 to 295.0
            )
        )

        val allTimeModel = WorkoutMmpCurveMath.buildUiModel(
            snapshot = snapshot,
            referenceMode = MmpReferenceMode.ALL_TIME,
            athleteWeightKg = 74.0
        )
        assertNotNull(allTimeModel)
        allTimeModel!!

        assertTrue(allTimeModel.hasWeight)
        assertTrue(allTimeModel.hasAllTimeReference)
        assertTrue(allTimeModel.hasRolling42dReference)
        assertTrue(allTimeModel.hasActiveReference)

        val row5s = allTimeModel.rows[0]
        assertEquals(MmpPrStatus.NEW_PR, row5s.allTimePrStatus)
        assertEquals(32, row5s.allTimeDeltaRoundedWatts)
        assertEquals(104, row5s.pctOfActiveRef)
        assertEquals(892.0 / 74.0, row5s.sessionWPerKg!!, 1e-4)

        val row1m = allTimeModel.rows[1]
        assertEquals(MmpPrStatus.BELOW_PR, row1m.allTimePrStatus)
        assertEquals(-20, row1m.allTimeDeltaRoundedWatts)
        assertEquals(96, row1m.pctOfActiveRef)

        val row5m = allTimeModel.rows[2]
        assertEquals(MmpPrStatus.NEW_PR, row5m.allTimePrStatus)
        assertEquals(12, row5m.allTimeDeltaRoundedWatts)
        assertEquals(104, row5m.pctOfActiveRef)

        val row20m = allTimeModel.rows[3]
        assertEquals(MmpPrStatus.TIED_PR, row20m.allTimePrStatus)
        assertEquals(0, row20m.allTimeDeltaRoundedWatts)
        assertEquals(100, row20m.pctOfActiveRef)

        assertEquals(
            listOf(WorkoutMmpDuration.SPRINT_5S, WorkoutMmpDuration.VO2MAX_5M, WorkoutMmpDuration.FTP_20M),
            allTimeModel.breakthroughs.map { it.duration }
        )

        // Switching to 42-Day reference updates active reference & % while keeping authentic All-Time breakthroughs
        val rollingModel = WorkoutMmpCurveMath.buildUiModel(
            snapshot = snapshot,
            referenceMode = MmpReferenceMode.ROLLING_42_DAYS,
            athleteWeightKg = 74.0
        )!!
        assertEquals(450.0, rollingModel.rows[1].activeRefWatts!!, 1e-6)
        assertEquals(103, rollingModel.rows[1].pctOfActiveRef) // 465 / 450 = 103.3% -> 103%
        assertEquals(3, rollingModel.breakthroughs.size)
    }

    @Test
    fun buildUiModel_firstPowerWorkout_marksFirstBaselineWithZeroFalseBreakthroughs() {
        val snapshot = WorkoutMmpBenchmarkQueries.Snapshot(
            workoutId = 1L,
            sessionPeaks = mapOf(5 to 680.0, 60 to 380.0, 300 to 290.0)
        )

        val model = WorkoutMmpCurveMath.buildUiModel(
            snapshot = snapshot,
            referenceMode = MmpReferenceMode.ALL_TIME,
            athleteWeightKg = null
        )!!

        assertFalse(model.hasWeight)
        assertFalse(model.hasAllTimeReference)
        assertFalse(model.hasActiveReference)
        assertTrue(model.breakthroughs.isEmpty())
        assertEquals(MmpPrStatus.FIRST_BASELINE, model.rows[0].allTimePrStatus)
        assertEquals(MmpPrStatus.FIRST_BASELINE, model.rows[1].allTimePrStatus)
        assertEquals(MmpPrStatus.FIRST_BASELINE, model.rows[2].allTimePrStatus)
        assertNull(model.rows[3].sessionWatts)
        assertNull(model.rows[3].allTimePrStatus)
        assertNull(model.rows[0].pctOfActiveRef)
        assertNull(model.rows[0].sessionWPerKg)
    }

    @Test
    fun buildUiModel_returnsNullForNonPowerOrSpikeOnlySnapshots() {
        assertNull(WorkoutMmpCurveMath.buildUiModel(null))
        assertNull(WorkoutMmpCurveMath.buildUiModel(WorkoutMmpBenchmarkQueries.Snapshot(workoutId = 5L)))
        assertNull(
            WorkoutMmpCurveMath.buildUiModel(
                WorkoutMmpBenchmarkQueries.Snapshot(
                    workoutId = 6L,
                    sessionPeaks = mapOf(5 to 3500.0, 60 to 0.0, 300 to Double.NaN)
                )
            )
        )
    }

    @Test
    fun durationToLogFraction_maps5sTo20mAcrossFullWidthWithoutDeadZone() {
        assertEquals(0.0f, WorkoutMmpDuration.durationToLogFraction(5), 1e-4f)
        assertEquals(0.4534f, WorkoutMmpDuration.durationToLogFraction(60), 1e-3f)
        assertEquals(0.7470f, WorkoutMmpDuration.durationToLogFraction(300), 1e-3f)
        assertEquals(1.0f, WorkoutMmpDuration.durationToLogFraction(1200), 1e-4f)
    }

    @Test
    fun computeNiceYAxisMaxWatts_providesHeadroomAndCleanThreeStepDivisions() {
        val yMaxLow = WorkoutMmpCurveMath.computeNiceYAxisMaxWatts(200.0)
        assertTrue(yMaxLow >= 300.0)
        assertEquals(0.0, yMaxLow % 75.0, 1e-6)

        val yMaxSprint = WorkoutMmpCurveMath.computeNiceYAxisMaxWatts(900.0)
        assertTrue(yMaxSprint >= 900.0 * 1.15)
        assertEquals(0.0, yMaxSprint % 300.0, 1e-6)
    }

    @Test
    fun buildUiModel_withDensityGrid_extendsXAxisAndResolvesScrubReadoutWithMaxAndMedian() {
        val samples = List<Double?>(3600) { i ->
            when {
                i in 10..14 -> 850.0
                i % 600 < 300 -> 320.0
                else -> 160.0
            }
        }
        val densityGrid = MmpDensityCalculator.computeSingleWorkoutDensity(samples)
        val snapshot = WorkoutMmpBenchmarkQueries.Snapshot(
            workoutId = 77L,
            sessionPeaks = mapOf(5 to 850.0, 60 to 320.0, 300 to 320.0, 1200 to 240.0),
            densityGrid = densityGrid
        )

        val uiModel = WorkoutMmpCurveMath.buildUiModel(
            snapshot = snapshot,
            referenceMode = MmpReferenceMode.ALL_TIME,
            athleteWeightKg = 75.0
        )!!
        assertTrue(uiModel.hasDensityGrid)
        assertEquals(5, uiModel.xAxisBounds.minDurationSec)
        assertEquals(3600, uiModel.xAxisBounds.maxDurationSec)
        assertTrue(uiModel.axisTicks.any { it.label == "1h" })

        val readoutWithMedian = WorkoutMmpCurveMath.resolveScrubReadout(
            uiModel = uiModel,
            durationSec = 300.0,
            includeMedian = true
        )!!
        assertEquals("5m", readoutWithMedian.durationLabel)
        assertEquals(320, readoutWithMedian.maxRoundedWatts)
        assertNotNull(readoutWithMedian.medianRoundedWatts)
        assertNotNull(readoutWithMedian.maxWPerKg)
        assertNotNull(readoutWithMedian.medianWPerKg)

        val readoutWithoutMedian = WorkoutMmpCurveMath.resolveScrubReadout(
            uiModel = uiModel,
            durationSec = 300.0,
            includeMedian = false
        )!!
        assertEquals(320, readoutWithoutMedian.maxRoundedWatts)
        assertNull(readoutWithoutMedian.medianWatts)
        assertNull(readoutWithoutMedian.medianWPerKg)
    }
}
