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

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.sensor.SensorType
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
import java.time.Instant
import java.time.ZoneOffset

/**
 * Real-SQLite Robolectric verification for [AthleteMmpBenchmarkQueries] (`REQ-SET-138.1`, `TST-SET-138.1`, `ATT-9721`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AthleteMmpBenchmarkQueriesTest {

    private lateinit var context: Context
    private lateinit var dbManager: WorkoutSummariesDatabaseManager
    private lateinit var db: SQLiteDatabase

    private val fixedNowMs: Long = Instant.parse("2026-08-15T12:00:00Z").toEpochMilli()
    private val utcZone = ZoneOffset.UTC

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        context.deleteDatabase("WorkoutSummaries.db")
        dbManager = WorkoutSummariesDatabaseManager.getInstance(context)
        db = dbManager.database
    }

    @After
    fun tearDown() {
        try {
            if (db.isOpen) db.close()
        } catch (_: Exception) {
        }
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        context.deleteDatabase("WorkoutSummaries.db")
    }

    private fun insertWorkout(id: Long, name: String, timeStartUtc: String) {
        val values = ContentValues().apply {
            put(WorkoutSummaries.C_ID, id)
            put(WorkoutSummaries.WORKOUT_NAME, name)
            put(WorkoutSummaries.FILE_BASE_NAME, "workout_$id")
            put(WorkoutSummaries.TIME_START, timeStartUtc)
            put(WorkoutSummaries.FINISHED, 1)
        }
        db.insertOrThrow(WorkoutSummaries.TABLE, null, values)
    }

    private fun insertPeak(
        workoutId: Long,
        sensorType: SensorType,
        watts: Double,
        extremaType: ExtremaType = ExtremaType.MAX
    ) {
        val values = ContentValues().apply {
            put(WorkoutSummaries.WORKOUT_ID, workoutId)
            put(WorkoutSummaries.SENSOR_TYPE, sensorType.name)
            put(WorkoutSummaries.EXTREMA_TYPE, extremaType.name)
            put(WorkoutSummaries.VALUE, watts)
        }
        db.insertOrThrow(WorkoutSummaries.TABLE_EXTREMA_VALUES, null, values)
    }

    @Test
    fun queryBenchmarks_filtersWindows42dYtd12mAllTime_andEnforcesSpikeGuard_TST_SET_138_1() {
        // 1. Inside 42d, YTD, 12m, ALL_TIME (14 days before 2026-08-15)
        insertWorkout(10L, "Summer Tempo", "2026-08-01 10:00:00")
        insertPeak(10L, SensorType.POWER_PEAK_5S, 690.0)
        insertPeak(10L, SensorType.POWER_PEAK_1M, 410.0)
        insertPeak(10L, SensorType.POWER_PEAK_5M, 320.0)
        insertPeak(10L, SensorType.POWER_PEAK_20M, 275.0)

        // 2. Inside YTD, 12m, ALL_TIME (outside 42d)
        insertWorkout(20L, "Spring Climb", "2026-03-10 08:30:00")
        insertPeak(20L, SensorType.POWER_PEAK_5S, 740.0)
        insertPeak(20L, SensorType.POWER_PEAK_1M, 435.0)
        insertPeak(20L, SensorType.POWER_PEAK_5M, 330.0)
        insertPeak(20L, SensorType.POWER_PEAK_20M, 285.0)

        // 3. Inside 12m, ALL_TIME (outside YTD and 42d)
        insertWorkout(30L, "Autumn TT", "2025-10-20 09:00:00")
        insertPeak(30L, SensorType.POWER_PEAK_5S, 760.0)
        insertPeak(30L, SensorType.POWER_PEAK_1M, 450.0)
        insertPeak(30L, SensorType.POWER_PEAK_5M, 340.0)
        insertPeak(30L, SensorType.POWER_PEAK_20M, 292.0)

        // 4. ALL_TIME only (> 12m ago)
        insertWorkout(40L, "Alpine Peak", "2024-06-05 07:00:00")
        insertPeak(40L, SensorType.POWER_PEAK_5S, 810.0)
        insertPeak(40L, SensorType.POWER_PEAK_1M, 470.0)
        insertPeak(40L, SensorType.POWER_PEAK_5M, 355.0)
        insertPeak(40L, SensorType.POWER_PEAK_20M, 305.0)

        // 5. Invalid/corrupt spike rows within 42d that MUST be rejected
        insertWorkout(50L, "Corrupt Sensor Ride", "2026-08-10 11:00:00")
        insertPeak(50L, SensorType.POWER_PEAK_5S, 2501.0) // > 2500 W spike guard
        insertPeak(50L, SensorType.POWER_PEAK_1M, 999.0, extremaType = ExtremaType.AVG) // non-MAX
        insertPeak(50L, SensorType.POWER_PEAK_5M, 0.0) // <= 0
        insertPeak(50L, SensorType.POWER_PEAK_20M, -50.0) // negative

        val last42 = AthleteMmpBenchmarkQueries.queryBenchmarks(db, MmpTimeWindow.LAST_42_DAYS, fixedNowMs, utcZone)
        assertEquals(listOf(5, 60, 300, 1200), last42.map { it.durationSeconds })
        assertEquals(listOf(690.0, 410.0, 320.0, 275.0), last42.map { it.peakWatts })
        assertTrue(last42.all { it.workoutId == 10L && it.workoutName == "Summer Tempo" })
        assertEquals(Instant.parse("2026-08-01T10:00:00Z").toEpochMilli(), last42.first().timestampMs)

        val ytd = AthleteMmpBenchmarkQueries.queryBenchmarks(db, MmpTimeWindow.YEAR_TO_DATE, fixedNowMs, utcZone)
        assertEquals(listOf(740.0, 435.0, 330.0, 285.0), ytd.map { it.peakWatts })
        assertTrue(ytd.all { it.workoutId == 20L && it.workoutName == "Spring Climb" })

        val last12m = AthleteMmpBenchmarkQueries.queryBenchmarks(db, MmpTimeWindow.LAST_12_MONTHS, fixedNowMs, utcZone)
        assertEquals(listOf(760.0, 450.0, 340.0, 292.0), last12m.map { it.peakWatts })
        assertTrue(last12m.all { it.workoutId == 30L && it.workoutName == "Autumn TT" })

        val allTime = AthleteMmpBenchmarkQueries.queryBenchmarks(db, MmpTimeWindow.ALL_TIME, fixedNowMs, utcZone)
        assertEquals(listOf(810.0, 470.0, 355.0, 305.0), allTime.map { it.peakWatts })
        assertTrue(allTime.all { it.workoutId == 40L && it.workoutName == "Alpine Peak" })
    }

    @Test
    fun queryBenchmarks_breaksExactWattTiesDeterministicallyByLatestWorkoutThenId_TST_SET_138_1() {
        insertWorkout(100L, "Older Equal PR", "2026-07-10 08:00:00")
        insertPeak(100L, SensorType.POWER_PEAK_5M, 330.0)

        insertWorkout(101L, "Newer Equal PR A", "2026-08-05 08:00:00")
        insertPeak(101L, SensorType.POWER_PEAK_5M, 330.0)

        insertWorkout(105L, "Newer Equal PR B", "2026-08-05 08:00:00")
        insertPeak(105L, SensorType.POWER_PEAK_5M, 330.0)

        val results = AthleteMmpBenchmarkQueries.queryBenchmarks(db, MmpTimeWindow.ALL_TIME, fixedNowMs, utcZone)
        assertEquals(1, results.size)
        assertEquals(300, results[0].durationSeconds)
        assertEquals(330.0, results[0].peakWatts, 0.001)
        assertEquals(105L, results[0].workoutId)
        assertEquals("Newer Equal PR B", results[0].workoutName)
    }

    @Test
    fun queryBenchmarks_emptyDbAndClosedDbReturnEmptyCleanly_TST_SET_138_1() {
        assertTrue(AthleteMmpBenchmarkQueries.queryBenchmarks(db, MmpTimeWindow.ALL_TIME, fixedNowMs, utcZone).isEmpty())
        db.close()
        assertTrue(AthleteMmpBenchmarkQueries.queryBenchmarks(db, MmpTimeWindow.LAST_42_DAYS, fixedNowMs, utcZone).isEmpty())
    }

    @Test
    fun queryDensityGrid_enforcesMinimum3DistinctWorkoutsAndDeduplicatesSameWorkoutRows_TST_SET_140_1() {
        // Simulate legacy pre-v38 DB without UNIQUE extrema index so query-level deduplication is exercised (ATT-10136)
        db.execSQL("DROP INDEX IF EXISTS idx_extrema_workout_sensor_extrema")
        // 2 valid workouts in 42d (one containing duplicate rows for the same duration) -> must NOT pass >= 3 threshold!
        insertWorkout(201L, "Ride 1", "2026-08-01 08:00:00")
        insertPeak(201L, SensorType.POWER_PEAK_5M, 240.0)
        insertPeak(201L, SensorType.POWER_PEAK_5M, 245.0) // duplicate row for same workout
        insertPeak(201L, SensorType.POWER_PEAK_5M, 238.0) // third row for same workout

        insertWorkout(202L, "Ride 2", "2026-08-05 08:00:00")
        insertPeak(202L, SensorType.POWER_PEAK_5M, 250.0)

        // Invalid rows (spike > 2500 W, non-MAX, <= 0) must not count toward threshold
        insertWorkout(203L, "Corrupt Ride", "2026-08-08 08:00:00")
        insertPeak(203L, SensorType.POWER_PEAK_5M, 2600.0)
        insertPeak(203L, SensorType.POWER_PEAK_5M, 260.0, extremaType = ExtremaType.AVG)
        insertPeak(203L, SensorType.POWER_PEAK_5M, 0.0)

        val distBefore3 = AthleteMmpBenchmarkQueries.queryPeakDistributions(db, MmpTimeWindow.LAST_42_DAYS, fixedNowMs, utcZone)
        assertEquals(2, distBefore3[300]?.size)

        val gridBefore3 = AthleteMmpBenchmarkQueries.queryDensityGrid(db, MmpTimeWindow.LAST_42_DAYS, fixedNowMs, utcZone)
        assertFalse("Fewer than 3 distinct power workouts must disable density grid", gridBefore3.isAvailable)

        // Adding a 3rd valid distinct workout enables longitudinal density cleanly
        insertWorkout(204L, "Ride 3", "2026-08-10 08:00:00")
        insertPeak(204L, SensorType.POWER_PEAK_5M, 260.0)

        val gridAt3 = AthleteMmpBenchmarkQueries.queryDensityGrid(db, MmpTimeWindow.LAST_42_DAYS, fixedNowMs, utcZone)
        assertTrue("3 distinct valid power workouts must enable density grid", gridAt3.isAvailable)
        assertEquals(listOf(300), gridAt3.durationsSec)
        assertEquals(listOf(3), gridAt3.sampleCounts)
        assertEquals(260.0, gridAt3.maxWatts.first(), 0.01)
        assertEquals(250.0, gridAt3.medianWatts.first(), 0.01)
    }

    @Test
    fun queryDensityGrid_concentratesPeakDensityAround240WClusterBelow340WOutlier_andRespectsAll4Windows_TST_SET_140_1() {
        // 10 recent rides clustering tightly around 240 W at 5m + 1 race peak at 340 W inside 42d
        val cluster5m = listOf(234.0, 236.0, 238.0, 239.0, 240.0, 240.0, 241.0, 242.0, 244.0, 246.0)
        cluster5m.forEachIndexed { idx, w5m ->
            val id = 300L + idx
            val day = 1 + idx
            insertWorkout(id, "Endurance $idx", "2026-08-${day.toString().padStart(2, '0')} 08:00:00")
            insertPeak(id, SensorType.POWER_PEAK_5S, 540.0 + idx * 4.0)
            insertPeak(id, SensorType.POWER_PEAK_1M, 330.0 + idx * 2.0)
            insertPeak(id, SensorType.POWER_PEAK_5M, w5m)
            insertPeak(id, SensorType.POWER_PEAK_20M, 210.0 + idx * 1.5)
        }
        // Single standout race peak inside 42d
        insertWorkout(399L, "Race Peak", "2026-08-14 09:00:00")
        insertPeak(399L, SensorType.POWER_PEAK_5S, 720.0)
        insertPeak(399L, SensorType.POWER_PEAK_1M, 430.0)
        insertPeak(399L, SensorType.POWER_PEAK_5M, 340.0)
        insertPeak(399L, SensorType.POWER_PEAK_20M, 285.0)

        // Older workouts across YTD, 12m, and All-Time windows
        insertWorkout(401L, "Spring Race", "2026-03-15 08:00:00")
        insertPeak(401L, SensorType.POWER_PEAK_5M, 300.0)

        insertWorkout(402L, "Autumn Classic", "2025-11-10 08:00:00")
        insertPeak(402L, SensorType.POWER_PEAK_5M, 310.0)

        insertWorkout(403L, "Prior Year Peak", "2024-06-20 08:00:00")
        insertPeak(403L, SensorType.POWER_PEAK_5M, 355.0)

        val grid42d = AthleteMmpBenchmarkQueries.queryDensityGrid(db, MmpTimeWindow.LAST_42_DAYS, fixedNowMs, utcZone)
        assertTrue(grid42d.isAvailable)
        assertEquals(listOf(5, 60, 300, 1200), grid42d.durationsSec)
        val idx5m = grid42d.durationsSec.indexOf(300)
        assertEquals(11, grid42d.sampleCounts[idx5m])
        assertEquals(340.0, grid42d.maxWatts[idx5m], 0.01)
        // Exact median of [234,236,238,239,240, 240, 241,242,244,246,340] is 240.0 W
        assertEquals(240.0, grid42d.medianWatts[idx5m], 0.01)

        // Peak vertical KDE density at 5m must concentrate near ~240 W and exceed outlier intensity at 340 W
        val intensityAt240 = grid42d.sampleIntensity(300.0, 240.0)
        val intensityAt340 = grid42d.sampleIntensity(300.0, 340.0)
        assertTrue("Expected intense cluster around 240 W ($intensityAt240)", intensityAt240 > 0.85f)
        assertTrue("Outlier peak 340 W ($intensityAt340) must have much lower density than 240 W cluster ($intensityAt240)", intensityAt340 < 0.35f)

        // Verify window sample counts strictly increase across 42d -> YTD -> 12m -> All-Time
        val gridYtd = AthleteMmpBenchmarkQueries.queryDensityGrid(db, MmpTimeWindow.YEAR_TO_DATE, fixedNowMs, utcZone)
        val grid12m = AthleteMmpBenchmarkQueries.queryDensityGrid(db, MmpTimeWindow.LAST_12_MONTHS, fixedNowMs, utcZone)
        val gridAll = AthleteMmpBenchmarkQueries.queryDensityGrid(db, MmpTimeWindow.ALL_TIME, fixedNowMs, utcZone)
        assertEquals(12, gridYtd.sampleCounts[gridYtd.durationsSec.indexOf(300)])
        assertEquals(13, grid12m.sampleCounts[grid12m.durationsSec.indexOf(300)])
        assertEquals(14, gridAll.sampleCounts[gridAll.durationsSec.indexOf(300)])
        assertEquals(355.0, gridAll.maxWatts[gridAll.durationsSec.indexOf(300)], 0.01)

        // Closed DB returns EMPTY safely
        db.close()
        assertFalse(AthleteMmpBenchmarkQueries.queryDensityGrid(db, MmpTimeWindow.ALL_TIME, fixedNowMs, utcZone).isAvailable)
    }

    @Test
    fun queryBenchmarksAndPeakDistributions_enforceDurationCeilingsAndExcludeFromPrs_TST_DAT_053() {
        // 3 valid rides (required for density grid >= 3) + 1 glitched ride + 1 manually excluded ride
        val validIds = listOf(1L to 280.0, 2L to 300.0, 3L to 320.0)
        for ((id, w20m) in validIds) {
            insertWorkout(id, "Valid $id", "2026-11-1$id 10:00:00")
            insertPeak(id, SensorType.POWER_PEAK_5S, 900.0)
            insertPeak(id, SensorType.POWER_PEAK_1M, 480.0)
            insertPeak(id, SensorType.POWER_PEAK_5M, 360.0)
            insertPeak(id, SensorType.POWER_PEAK_20M, w20m)
        }

        // Glitched 10x ride exceeding duration ceilings (1m > 1200, 5m > 700, 20m > 600)
        insertWorkout(4L, "Glitched TCX", "2026-11-18 10:00:00")
        insertPeak(4L, SensorType.POWER_PEAK_1M, 1500.0)
        insertPeak(4L, SensorType.POWER_PEAK_5M, 950.0)
        insertPeak(4L, SensorType.POWER_PEAK_20M, 800.0)

        // Valid-range ride flagged excludeFromPrs = 1
        insertWorkout(5L, "Excluded Ride", "2026-11-19 10:00:00")
        insertPeak(5L, SensorType.POWER_PEAK_20M, 450.0)
        assertEquals(1, WorkoutMmpBenchmarkQueries.setWorkoutExcludedFromPrs(db, 5L, true))

        val benchmarks = AthleteMmpBenchmarkQueries.queryBenchmarks(db, MmpTimeWindow.ALL_TIME, fixedNowMs, utcZone)
            .associateBy { it.durationSeconds }
        assertEquals(480.0, benchmarks[60]!!.peakWatts, 0.01)
        assertEquals(360.0, benchmarks[300]!!.peakWatts, 0.01)
        assertEquals(320.0, benchmarks[1200]!!.peakWatts, 0.01)

        val distributions = AthleteMmpBenchmarkQueries.queryPeakDistributions(
            db,
            MmpTimeWindow.ALL_TIME,
            fixedNowMs,
            utcZone
        )
        assertEquals(3, distributions[1200]!!.size)
        assertFalse(distributions[1200]!!.any { it > 320.0 })
        assertEquals(3, distributions[60]!!.size)
        assertEquals(3, distributions[300]!!.size)
    }

    @Test
    fun queryBenchmarks_numericCastAndTrimmedIsoTimestampsAchieve20mParity_ATT9911() {
        // Baseline 429 W ride
        insertWorkout(501L, "Baseline 429", "2026-08-01 10:00:00")
        insertPeak(501L, SensorType.POWER_PEAK_20M, 429.0)

        // Higher eligible 20m ride stored with TEXT affinity ("462.0" vs "99.0" lexicographical trap)
        // and whitespace-padded ISO 'Z' timeStart
        insertWorkout(502L, "Strong 462", " 2026-08-10T10:00:00Z ")
        db.execSQL(
            "INSERT INTO ${WorkoutSummaries.TABLE_EXTREMA_VALUES} " +
                "(${WorkoutSummaries.WORKOUT_ID}, ${WorkoutSummaries.SENSOR_TYPE}, ${WorkoutSummaries.EXTREMA_TYPE}, ${WorkoutSummaries.VALUE}) " +
                "VALUES (502, '${SensorType.POWER_PEAK_20M.name}', '${ExtremaType.MAX.name}', '462.0')"
        )
        insertWorkout(503L, "Short Text 99", "2026-08-11 10:00:00")
        db.execSQL(
            "INSERT INTO ${WorkoutSummaries.TABLE_EXTREMA_VALUES} " +
                "(${WorkoutSummaries.WORKOUT_ID}, ${WorkoutSummaries.SENSOR_TYPE}, ${WorkoutSummaries.EXTREMA_TYPE}, ${WorkoutSummaries.VALUE}) " +
                "VALUES (503, '${SensorType.POWER_PEAK_20M.name}', '${ExtremaType.MAX.name}', '99.0')"
        )

        // Excluded ride (490 W) and >600 W glitch ride (650 W) must not override 462 W
        insertWorkout(504L, "Excluded 490", "2026-08-12 10:00:00")
        insertPeak(504L, SensorType.POWER_PEAK_20M, 490.0)
        assertEquals(1, WorkoutMmpBenchmarkQueries.setWorkoutExcludedFromPrs(db, 504L, true))
        insertWorkout(505L, "Glitch 650", "2026-08-13 10:00:00")
        insertPeak(505L, SensorType.POWER_PEAK_20M, 650.0)

        val expectedSession20m = WorkoutMmpBenchmarkQueries.loadWorkoutMmpSnapshot(
            db,
            null,
            502L,
            fixedNowMs / 1000L
        ).sessionPeaks[1200]!!

        for (window in MmpTimeWindow.entries) {
            val benchmarks = AthleteMmpBenchmarkQueries.queryBenchmarks(db, window, fixedNowMs, utcZone)
                .associateBy { it.durationSeconds }
            val best20m = benchmarks[1200]!!
            assertEquals("Window $window must match workout 502 20m peak", expectedSession20m, best20m.peakWatts, 0.01)
            assertEquals(502L, best20m.workoutId)
        }
    }
}
