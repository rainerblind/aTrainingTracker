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

package com.atrainingtracker.trainingtracker.database

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Robolectric SQLite verification suite for [WorkoutMmpBenchmarkQueries] (`TST-REV-023.1`, `REQ-REV-023.1`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WorkoutMmpBenchmarkQueriesTest {

    private lateinit var summariesDb: SQLiteDatabase
    private lateinit var samplesDb: SQLiteDatabase

    @Before
    fun setUp() {
        summariesDb = SQLiteDatabase.create(null)
        samplesDb = SQLiteDatabase.create(null)

        summariesDb.execSQL(
            "CREATE TABLE ${WorkoutSummaries.TABLE} (" +
                "${WorkoutSummaries.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "${WorkoutSummaries.TIME_START} TEXT, " +
                "${WorkoutSummaries.FILE_BASE_NAME} TEXT, " +
                "${WorkoutSummaries.FINISHED} INTEGER DEFAULT 1, " +
                "${WorkoutSummaries.EXCLUDE_FROM_PRS} INTEGER DEFAULT 0)"
        )
        summariesDb.execSQL(
            "CREATE TABLE ${WorkoutSummaries.TABLE_EXTREMA_VALUES} (" +
                "${WorkoutSummaries.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "${WorkoutSummaries.WORKOUT_ID} INTEGER, " +
                "${WorkoutSummaries.SENSOR_TYPE} TEXT, " +
                "${WorkoutSummaries.EXTREMA_TYPE} TEXT, " +
                "${WorkoutSummaries.VALUE} REAL)"
        )
    }

    @After
    fun tearDown() {
        summariesDb.close()
        samplesDb.close()
    }

    private fun insertWorkout(id: Long, timeStart: String, fileBaseName: String) {
        summariesDb.insertOrThrow(
            WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.C_ID, id)
                put(WorkoutSummaries.TIME_START, timeStart)
                put(WorkoutSummaries.FILE_BASE_NAME, fileBaseName)
                put(WorkoutSummaries.FINISHED, 1)
            }
        )
    }

    private fun insertExtrema(
        workoutId: Long,
        sensorType: SensorType,
        extremaType: ExtremaType,
        value: Double
    ) {
        summariesDb.insertOrThrow(
            WorkoutSummaries.TABLE_EXTREMA_VALUES,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.WORKOUT_ID, workoutId)
                put(WorkoutSummaries.SENSOR_TYPE, sensorType.name)
                put(WorkoutSummaries.EXTREMA_TYPE, extremaType.name)
                put(WorkoutSummaries.VALUE, value)
            }
        )
    }

    @Test
    fun allTimeAnd42DayQueries_excludeCurrentWorkoutId_andHonor42DayWindow() {
        // Workout 1: 100 days prior (All-Time only, outside 42-day window)
        insertWorkout(1L, "2026-06-01 08:00:00", "w1")
        insertExtrema(1L, SensorType.POWER_PEAK_5S, ExtremaType.MAX, 860.0)
        insertExtrema(1L, SensorType.POWER_PEAK_1M, ExtremaType.MAX, 485.0)
        insertExtrema(1L, SensorType.POWER_PEAK_5M, ExtremaType.MAX, 340.0)
        insertExtrema(1L, SensorType.POWER_PEAK_20M, ExtremaType.MAX, 308.0)

        // Workout 2: 10 days prior (inside 42-day window)
        insertWorkout(2L, "2026-11-16 09:00:00", "w2")
        insertExtrema(2L, SensorType.POWER_PEAK_5S, ExtremaType.MAX, 810.0)
        insertExtrema(2L, SensorType.POWER_PEAK_1M, ExtremaType.MAX, 450.0)
        insertExtrema(2L, SensorType.POWER_PEAK_5M, ExtremaType.MAX, 325.0)
        insertExtrema(2L, SensorType.POWER_PEAK_20M, ExtremaType.MAX, 295.0)

        // Workout 3: Today (surpasses 5s and 5m All-Time PR, ties 20m All-Time PR)
        insertWorkout(3L, "2026-11-26 10:00:00", "w3")
        insertExtrema(3L, SensorType.POWER_PEAK_5S, ExtremaType.MAX, 892.0)
        insertExtrema(3L, SensorType.POWER_PEAK_1M, ExtremaType.MAX, 465.0)
        insertExtrema(3L, SensorType.POWER_PEAK_5M, ExtremaType.MAX, 352.0)
        insertExtrema(3L, SensorType.POWER_PEAK_20M, ExtremaType.MAX, 308.0)

        val snapshot = WorkoutMmpBenchmarkQueries.loadWorkoutMmpSnapshot(summariesDb, samplesDb, 3L)

        assertTrue(snapshot.hasSessionPeaks)
        assertEquals(mapOf(5 to 892.0, 60 to 465.0, 300 to 352.0, 1200 to 308.0), snapshot.sessionPeaks)
        // Strictly excludes workout 3 so 5s (860), 5m (340), 20m (308) reflect prior PRs without self-comparison
        assertEquals(mapOf(5 to 860.0, 60 to 485.0, 300 to 340.0, 1200 to 308.0), snapshot.allTimePrExcludingCurrent)
        // Strictly includes only workout 2 (within 42 days prior to 2026-11-26)
        assertEquals(mapOf(5 to 810.0, 60 to 450.0, 300 to 325.0, 1200 to 295.0), snapshot.rolling42DayPrExcludingCurrent)
    }

    @Test
    fun queries_rejectGlitchSpikesAbove2500W_nonPositiveValues_andNonMaxExtrema() {
        insertWorkout(10L, "2026-11-20 08:00:00", "w10")
        insertExtrema(10L, SensorType.POWER_PEAK_5S, ExtremaType.MAX, 3200.0) // spike > 2500 W
        insertExtrema(10L, SensorType.POWER_PEAK_1M, ExtremaType.MAX, 0.0)    // zero
        insertExtrema(10L, SensorType.POWER_PEAK_5M, ExtremaType.AVG, 330.0)  // not MAX
        insertExtrema(10L, SensorType.POWER_PEAK_20M, ExtremaType.MAX, 280.0) // valid

        insertWorkout(11L, "2026-11-26 08:00:00", "w11")
        insertExtrema(11L, SensorType.POWER_PEAK_20M, ExtremaType.MAX, 290.0)

        val snapshot = WorkoutMmpBenchmarkQueries.loadWorkoutMmpSnapshot(summariesDb, samplesDb, 11L)

        assertEquals(mapOf(1200 to 290.0), snapshot.sessionPeaks)
        assertEquals(mapOf(1200 to 280.0), snapshot.allTimePrExcludingCurrent)
        assertEquals(mapOf(1200 to 280.0), snapshot.rolling42DayPrExcludingCurrent)
    }

    @Test
    fun onTheFlyFallback_computesSessionPeaksFromSamplesDb_whenExtremumValuesMissing() {
        val baseFileName = "2026-11-26_090000"
        insertWorkout(20L, "2026-11-26 09:00:00", baseFileName)
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDb.execSQL(
            "CREATE TABLE $tableName (" +
                "${WorkoutSamplesDbHelper.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "${WorkoutSamplesDbHelper.TIME} TEXT, " +
                "\"${SensorType.POWER.name}\" REAL)"
        )
        // 65 seconds at 1 Hz: 5s burst at 500W, rest at 250W, plus 1 invalid 4000W glitch rejected by spike guard
        for (sec in 0 until 65) {
            val watts = when {
                sec == 0 -> 4000.0
                sec in 10..14 -> 500.0
                else -> 250.0
            }
            val mm = sec / 60
            val ss = sec % 60
            val ts = String.format(java.util.Locale.US, "2026-11-26 09:%02d:%02d", mm, ss)
            samplesDb.insertOrThrow(
                tableName,
                null,
                ContentValues().apply {
                    put(WorkoutSamplesDbHelper.TIME, ts)
                    put(SensorType.POWER.name, watts)
                }
            )
        }

        val snapshot = WorkoutMmpBenchmarkQueries.loadWorkoutMmpSnapshot(summariesDb, samplesDb, 20L)

        assertTrue(snapshot.hasSessionPeaks)
        assertEquals(500.0, snapshot.sessionPeaks[5]!!, 0.5)
        assertTrue((snapshot.sessionPeaks[60] ?: 0.0) in 260.0..280.0)
        assertFalse(snapshot.sessionPeaks.containsKey(300))
        assertTrue(snapshot.allTimePrExcludingCurrent.isEmpty())
        // Single-pass loader also populates the rolling-window density grid cleanly
        assertTrue(snapshot.hasDensityGrid)
        val densityGrid = requireNotNull(snapshot.densityGrid)
        assertTrue(densityGrid.durationsSec.contains(5))
        assertTrue(densityGrid.durationsSec.contains(60))
        assertEquals(250.0, densityGrid.medianWatts[0], 5.0)
    }

    @Test
    fun persistedPeaksWithoutSamplesTable_gracefullyDegradesWithNullDensityGrid() {
        insertWorkout(40L, "2026-11-26 11:00:00", "missing_samples_table")
        insertExtrema(40L, SensorType.POWER_PEAK_5S, ExtremaType.MAX, 750.0)
        insertExtrema(40L, SensorType.POWER_PEAK_1M, ExtremaType.MAX, 410.0)

        val snapshot = WorkoutMmpBenchmarkQueries.loadWorkoutMmpSnapshot(summariesDb, samplesDb, 40L)
        assertTrue(snapshot.hasSessionPeaks)
        assertFalse(snapshot.hasDensityGrid)
        assertEquals(null, snapshot.densityGrid)
    }

    @Test
    fun nonPowerWorkout_returnsEmptySnapshot_andFirstPowerWorkoutHasNoPriorBaseline() {
        // Non-power run with NULL power samples
        val runFile = "2026-11-25_070000"
        insertWorkout(30L, "2026-11-25 07:00:00", runFile)
        val runTable = WorkoutSamplesDatabaseManager.getTableName(runFile)
        samplesDb.execSQL(
            "CREATE TABLE $runTable (" +
                "${WorkoutSamplesDbHelper.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "\"${SensorType.POWER.name}\" REAL)"
        )
        samplesDb.execSQL("INSERT INTO $runTable (\"${SensorType.POWER.name}\") VALUES (NULL)")

        val runSnapshot = WorkoutMmpBenchmarkQueries.loadWorkoutMmpSnapshot(summariesDb, samplesDb, 30L)
        assertFalse(runSnapshot.hasSessionPeaks)
        assertTrue(runSnapshot.sessionPeaks.isEmpty())

        // First & only power workout
        insertWorkout(31L, "2026-11-26 07:00:00", "bike_first")
        insertExtrema(31L, SensorType.POWER_PEAK_5S, ExtremaType.MAX, 700.0)
        insertExtrema(31L, SensorType.POWER_PEAK_1M, ExtremaType.MAX, 400.0)

        val firstBikeSnapshot = WorkoutMmpBenchmarkQueries.loadWorkoutMmpSnapshot(summariesDb, samplesDb, 31L)
        assertTrue(firstBikeSnapshot.hasSessionPeaks)
        assertEquals(mapOf(5 to 700.0, 60 to 400.0), firstBikeSnapshot.sessionPeaks)
        assertTrue(firstBikeSnapshot.allTimePrExcludingCurrent.isEmpty())
        assertTrue(firstBikeSnapshot.rolling42DayPrExcludingCurrent.isEmpty())
    }

    @Test
    fun durationDependentCeilings_excludeFlag_andRollingWindows_protectPrBenchmarks_TST_DAT_053() {
        // 1. Corrupted 10x legacy TCX ride from 2015 slipping under flat 2500 W (ATT-9817)
        insertWorkout(100L, "2015-12-01 10:00:00", "legacy_corrupt")
        insertExtrema(100L, SensorType.POWER_PEAK_5S, ExtremaType.MAX, 2500.1) // rejected (> 2500)
        insertExtrema(100L, SensorType.POWER_PEAK_1M, ExtremaType.MAX, 1450.0) // rejected (> 1200)
        insertExtrema(100L, SensorType.POWER_PEAK_5M, ExtremaType.MAX, 950.0)  // rejected (> 700)
        insertExtrema(100L, SensorType.POWER_PEAK_20M, ExtremaType.MAX, 820.0) // rejected (> 600)

        // 2. Old valid ride (2 years ago) with high PRs
        insertWorkout(101L, "2024-06-01 10:00:00", "old_pr")
        insertExtrema(101L, SensorType.POWER_PEAK_5S, ExtremaType.MAX, 2500.0) // exact boundary accepted
        insertExtrema(101L, SensorType.POWER_PEAK_1M, ExtremaType.MAX, 1200.0) // exact boundary accepted
        insertExtrema(101L, SensorType.POWER_PEAK_5M, ExtremaType.MAX, 700.0)  // exact boundary accepted
        insertExtrema(101L, SensorType.POWER_PEAK_20M, ExtremaType.MAX, 600.0) // exact boundary accepted

        // 3. Ride from 70 days ago (inside 90d & 12m, outside 42d)
        insertWorkout(102L, "2026-09-15 10:00:00", "ride_70d")
        insertExtrema(102L, SensorType.POWER_PEAK_20M, ExtremaType.MAX, 330.0)

        // 4. Ride from 20 days ago (inside 42d, 90d, 12m)
        insertWorkout(103L, "2026-11-05 10:00:00", "ride_20d")
        insertExtrema(103L, SensorType.POWER_PEAK_20M, ExtremaType.MAX, 310.0)

        // 5. Current workout inspected on 2026-11-26
        insertWorkout(104L, "2026-11-26 10:00:00", "current")
        insertExtrema(104L, SensorType.POWER_PEAK_20M, ExtremaType.MAX, 305.0)

        val nowEpoch = java.time.Instant.parse("2026-11-26T10:00:00Z").epochSecond

        // All-Time PR ignores corrupted 100L without shadowing 101L boundaries
        val allTime = WorkoutMmpBenchmarkQueries.queryHistoricalPowerBenchmarks(
            summariesDb,
            MmpPrReferenceWindow.ALL_TIME,
            nowEpoch
        )
        assertEquals(2500.0, allTime[5]!!, 0.01)
        assertEquals(1200.0, allTime[60]!!, 0.01)
        assertEquals(700.0, allTime[300]!!, 0.01)
        assertEquals(600.0, allTime[1200]!!, 0.01)

        // Rolling windows filter accurately: 42d -> 310W, 90d -> 330W, 12m -> 330W
        val win42d = WorkoutMmpBenchmarkQueries.queryHistoricalPowerBenchmarks(
            summariesDb,
            MmpPrReferenceWindow.LAST_42_DAYS,
            nowEpoch
        )
        val win90d = WorkoutMmpBenchmarkQueries.queryHistoricalPowerBenchmarks(
            summariesDb,
            MmpPrReferenceWindow.LAST_90_DAYS,
            nowEpoch
        )
        val win12m = WorkoutMmpBenchmarkQueries.queryHistoricalPowerBenchmarks(
            summariesDb,
            MmpPrReferenceWindow.LAST_12_MONTHS,
            nowEpoch
        )
        assertEquals(310.0, win42d[1200]!!, 0.01)
        assertEquals(330.0, win90d[1200]!!, 0.01)
        assertEquals(330.0, win12m[1200]!!, 0.01)

        // Snapshot populates all rolling reference windows excluding current workout
        val snapBefore = WorkoutMmpBenchmarkQueries.loadWorkoutMmpSnapshot(summariesDb, samplesDb, 104L, nowEpoch)
        assertFalse(snapBefore.isExcludedFromPrs)
        assertEquals(600.0, snapBefore.allTimePrExcludingCurrent[1200]!!, 0.01)
        assertEquals(310.0, snapBefore.rolling42DayPrExcludingCurrent[1200]!!, 0.01)
        assertEquals(330.0, snapBefore.rolling90DayPrExcludingCurrent[1200]!!, 0.01)
        assertEquals(330.0, snapBefore.rolling12MonthPrExcludingCurrent[1200]!!, 0.01)

        // Excluding 101L and 102L immediately removes them from all PR queries
        assertEquals(1, WorkoutMmpBenchmarkQueries.setWorkoutExcludedFromPrs(summariesDb, 101L, true))
        assertEquals(1, WorkoutMmpBenchmarkQueries.setWorkoutExcludedFromPrs(summariesDb, 102L, true))
        assertEquals(1, WorkoutMmpBenchmarkQueries.setWorkoutExcludedFromPrs(summariesDb, 104L, true))

        val snapAfter = WorkoutMmpBenchmarkQueries.loadWorkoutMmpSnapshot(summariesDb, samplesDb, 104L, nowEpoch)
        assertTrue(snapAfter.isExcludedFromPrs)
        assertEquals(310.0, snapAfter.allTimePrExcludingCurrent[1200]!!, 0.01)
        assertEquals(310.0, snapAfter.rolling90DayPrExcludingCurrent[1200]!!, 0.01)
    }
}
