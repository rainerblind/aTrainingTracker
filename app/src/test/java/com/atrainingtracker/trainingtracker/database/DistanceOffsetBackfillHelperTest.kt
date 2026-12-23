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
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager.Laps
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager.LapsDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.util.NumericalEncodingUtils
import com.atrainingtracker.trainingtracker.util.StreamSummaryCalculator
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Real Robolectric SQLite verification for [DistanceOffsetBackfillHelper] (`REQ-MIG-073.3`,
 * `REQ-MIG-073.4`, `TST-MIG-073.3`, `TST-MIG-073.4`):
 * - Repairs single-lap (`Laufen@home #2`), multi-lap (with and without `LAP_NR`), summary-only,
 *   and device-attributed `DISTANCE_m (...)` columns while leaving `DISTANCE_m_LAP` and
 *   `LINE_DISTANCE_m` untouched.
 * - Verifies crash-recovery idempotency on both sample-backed (`LAP_NR`-absent multi-lap where
 *   `true_lap0 > offsetM`) and summary-only paths.
 * - Preserves 2-second 0-distance stubs non-destructively at `0.0 m` / `0.0 m/s`.
 * - Protects healthy live (`0 m` / `12 m` first fix) and stride-5 imported workouts (`distanceStream[0] = 65 m`).
 * - Verifies durable `.done` marker, idempotent re-run no-op, and post-restore re-trigger.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DistanceOffsetBackfillHelperTest {

    private lateinit var context: Context
    private val openedDbs = mutableListOf<Pair<SQLiteDatabase, File>>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, DistanceOffsetBackfillHelper.COMPLETION_MARKER_FILE).delete()
        File(context.filesDir, DistanceOffsetBackfillHelper.AFTER_RESTORE_MARKER_FILE).delete()
    }

    @After
    fun tearDown() {
        File(context.filesDir, DistanceOffsetBackfillHelper.COMPLETION_MARKER_FILE).delete()
        File(context.filesDir, DistanceOffsetBackfillHelper.AFTER_RESTORE_MARKER_FILE).delete()
        openedDbs.forEach { (db, file) ->
            try { if (db.isOpen) db.close() } catch (_: Exception) {}
            file.delete()
        }
        openedDbs.clear()
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        LapsDatabaseManager.resetForTesting(null)
    }

    private fun openTestDb(name: String): SQLiteDatabase {
        val file = File(context.cacheDir, name)
        if (file.exists()) file.delete()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        openedDbs.add(db to file)
        return db
    }

    private fun insertSummary(
        db: SQLiteDatabase,
        name: String,
        fileBaseName: String,
        distanceTotalM: Double,
        activeSec: Int,
        avgSpeedMps: Double,
        distanceStream: String,
        altitudeStream: String = "",
        source: String = "TCX"
    ): Long = db.insertOrThrow(
        WorkoutSummaries.TABLE,
        null,
        ContentValues().apply {
            put(WorkoutSummaries.WORKOUT_NAME, name)
            put(WorkoutSummaries.FILE_BASE_NAME, fileBaseName)
            put(WorkoutSummaries.TIME_START, "2016-09-24 13:38:24")
            put(WorkoutSummaries.TIME_ACTIVE_s, activeSec)
            put(WorkoutSummaries.TIME_TOTAL_s, activeSec)
            put(WorkoutSummaries.DISTANCE_TOTAL_m, distanceTotalM)
            put(WorkoutSummaries.SPEED_AVERAGE_mps, avgSpeedMps)
            put(WorkoutSummaries.DISTANCE_STREAM, distanceStream)
            put(WorkoutSummaries.ALTITUDE_STREAM, altitudeStream)
            put(WorkoutSummaries.SOURCE, source)
            put(WorkoutSummaries.FINISHED, 1)
        }
    )

    private fun insertExtrema(db: SQLiteDatabase, workoutId: Long, sensor: SensorType, value: Double) {
        db.insertOrThrow(
            WorkoutSummaries.TABLE_EXTREMA_VALUES,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.WORKOUT_ID, workoutId)
                put(WorkoutSummaries.SENSOR_TYPE, sensor.name)
                put(WorkoutSummaries.EXTREMA_TYPE, ExtremaType.AVG.name)
                put(WorkoutSummaries.VALUE, value)
            }
        )
    }

    private fun insertLap(db: SQLiteDatabase, workoutId: Long, lapNr: Long, timeS: Int, distM: Double) {
        db.insertOrThrow(
            Laps.TABLE,
            null,
            ContentValues().apply {
                put(Laps.WORKOUT_ID, workoutId)
                put(Laps.LAP_NR, lapNr)
                put(Laps.TIME_TOTAL_s, timeS)
                put(Laps.DISTANCE_TOTAL_m, distM)
                put(Laps.SPEED_AVERAGE_mps, if (timeS > 0) distM / timeS else 0.0)
            }
        )
    }

    private fun querySummaryDouble(db: SQLiteDatabase, workoutId: Long, col: String): Double =
        db.rawQuery("SELECT $col FROM ${WorkoutSummaries.TABLE} WHERE ${WorkoutSummaries.C_ID} = ?", arrayOf(workoutId.toString()))
            .use { c -> assertTrue(c.moveToFirst()); c.getDouble(0) }

    private fun querySummaryString(db: SQLiteDatabase, workoutId: Long, col: String): String =
        db.rawQuery("SELECT $col FROM ${WorkoutSummaries.TABLE} WHERE ${WorkoutSummaries.C_ID} = ?", arrayOf(workoutId.toString()))
            .use { c -> assertTrue(c.moveToFirst()); c.getString(0) ?: "" }

    private fun queryExtremaOrNull(db: SQLiteDatabase, workoutId: Long, sensor: SensorType): Double? =
        db.rawQuery(
            "SELECT ${WorkoutSummaries.VALUE} FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} " +
                "WHERE ${WorkoutSummaries.WORKOUT_ID} = ? AND ${WorkoutSummaries.SENSOR_TYPE} = ? AND ${WorkoutSummaries.EXTREMA_TYPE} = ?",
            arrayOf(workoutId.toString(), sensor.name, ExtremaType.AVG.name)
        ).use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getDouble(0) else null }

    private fun queryLaps(db: SQLiteDatabase, workoutId: Long): List<Pair<Double, Double>> =
        db.rawQuery(
            "SELECT ${Laps.DISTANCE_TOTAL_m}, ${Laps.SPEED_AVERAGE_mps} FROM ${Laps.TABLE} " +
                "WHERE ${Laps.WORKOUT_ID} = ? ORDER BY ${Laps.LAP_NR} ASC",
            arrayOf(workoutId.toString())
        ).use { c ->
            val out = mutableListOf<Pair<Double, Double>>()
            while (c.moveToNext()) out.add(c.getDouble(0) to c.getDouble(1))
            out
        }

    private fun querySampleColumn(db: SQLiteDatabase, tableBase: String, col: String): List<Double> {
        val tbl = WorkoutSamplesDatabaseManager.getTableName(tableBase)
        return db.rawQuery("SELECT \"$col\" FROM $tbl ORDER BY ${WorkoutSamplesDbHelper.C_ID} ASC", null).use { c ->
            val out = mutableListOf<Double>()
            while (c.moveToNext()) out.add(c.getDouble(0))
            out
        }
    }

    @Test
    @Tst("TST-MIG-073.3")
    fun backfillSynchronous_repairsSingleLapMultiLapDeviceColsSummaryOnlyAndCrashRecoveryIdempotently() {
        val summariesDb = openTestDb("dist_summaries.db")
        val samplesDb = openTestDb("dist_samples.db")
        val lapsDb = openTestDb("dist_laps.db")
        WorkoutSummariesDbHelper(context).onCreate(summariesDb)
        LapsDbHelper(context).onCreate(lapsDb)

        // 1. Primary field example: Laufen@home #2 (203,467.2 m -> 210,809.5 m over 2906 s)
        // Plus device-attributed "DISTANCE_m (GPS)" with its own offset, plus DISTANCE_m_LAP & LINE_DISTANCE_m (MUST NOT mutate)
        val runId = insertSummary(
            summariesDb, "Laufen@home #2", "w_run_6630", 210_809.5, 2906, 210_809.5 / 2906.0,
            StreamSummaryCalculator.encodeDoubleStreamOrEmpty(listOf(203_467.2, 207_000.0, 210_809.5)),
            StreamSummaryCalculator.encodeDoubleStreamOrEmpty(listOf(420.0, 430.0, 425.0))
        )
        insertExtrema(summariesDb, runId, SensorType.SPEED_mps, 72.54)
        insertExtrema(summariesDb, runId, SensorType.PACE_spm, 1.0 / 72.54)
        insertLap(lapsDb, runId, 0L, 2906, 210_810.0)
        val runTbl = WorkoutSamplesDatabaseManager.getTableName("w_run_6630")
        samplesDb.execSQL(
            "CREATE TABLE $runTbl (_id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "\"DISTANCE_m\" REAL, \"DISTANCE_m (GPS)\" REAL, \"DISTANCE_m_LAP\" REAL, \"LINE_DISTANCE_m\" REAL, \"ALTITUDE\" REAL, \"LAP_NR\" INTEGER)"
        )
        listOf(
            arrayOf<Any>(203_467.2, 100_000.0, 120.0, 80.0, 420.0, 0L),
            arrayOf<Any>(207_000.0, 103_532.8, 3_652.8, 1_500.0, 430.0, 0L),
            arrayOf<Any>(210_809.5, 107_342.3, 7_462.3, 250.0, 425.0, 0L)
        ).forEach { r ->
            samplesDb.execSQL(
                "INSERT INTO $runTbl (\"DISTANCE_m\", \"DISTANCE_m (GPS)\", \"DISTANCE_m_LAP\", " +
                    "\"LINE_DISTANCE_m\", \"ALTITUDE\", \"LAP_NR\") VALUES (?, ?, ?, ?, ?, ?)",
                r
            )
        }

        // 2. Multi-lap with LAP_NR (21,110 -> 25,000 -> 29,590)
        val multiId = insertSummary(
            summariesDb, "Way Back Home #74", "w_multi_8433", 29_590.0, 1300, 29_590.0 / 1300.0,
            StreamSummaryCalculator.encodeDoubleStreamOrEmpty(listOf(21_110.0, 25_000.0, 29_590.0))
        )
        insertLap(lapsDb, multiId, 0L, 600, 25_000.0)
        insertLap(lapsDb, multiId, 1L, 700, 4_590.0)
        val multiTbl = WorkoutSamplesDatabaseManager.getTableName("w_multi_8433")
        samplesDb.execSQL("CREATE TABLE $multiTbl (_id INTEGER PRIMARY KEY AUTOINCREMENT, \"DISTANCE_m\" REAL, \"LAP_NR\" INTEGER)")
        listOf(21_110.0 to 0L, 25_000.0 to 0L, 25_010.0 to 1L, 29_590.0 to 1L).forEach { (d, l) ->
            samplesDb.insertOrThrow(multiTbl, null, ContentValues().apply {
                put("DISTANCE_m", d); put("LAP_NR", l)
            })
        }

        // 3. Simulated mid-crash recovery on LAP_NR-absent multi-lap where true_lap0 (5000 m) > offsetM (2000 m):
        // Suppose crash happened AFTER Laps.db already subtracted 2000 m (so lap0=5000, lap1=3000, sum=8000 == correctedDist),
        // while WorkoutSamples.db STILL has un-zeroed 2000 -> 10000 m!
        val crashMultiId = insertSummary(
            summariesDb, "Crash Recovery Multi", "w_crash_multi", 8_000.0, 1000, 8.0,
            StreamSummaryCalculator.encodeDoubleStreamOrEmpty(listOf(0.0, 8_000.0))
        )
        insertLap(lapsDb, crashMultiId, 0L, 600, 5_000.0) // Already repaired before crash (true_lap0 > offsetM!)
        insertLap(lapsDb, crashMultiId, 1L, 400, 3_000.0)
        val crashTbl = WorkoutSamplesDatabaseManager.getTableName("w_crash_multi")
        samplesDb.execSQL("CREATE TABLE $crashTbl (_id INTEGER PRIMARY KEY AUTOINCREMENT, \"DISTANCE_m\" REAL)")
        listOf(2_000.0, 7_000.0, 10_000.0).forEach { d ->
            samplesDb.insertOrThrow(crashTbl, null, ContentValues().apply { put("DISTANCE_m", d) })
        }

        // 4. Summary-only legacy workout (no sample table) + simulated post-Laps pre-Summaries crash recovery
        val summaryOnlyId = insertSummary(
            summariesDb, "Summary Only Legacy", "w_no_samples", 12_510.0, 1800, 12_510.0 / 1800.0,
            StreamSummaryCalculator.encodeDoubleStreamOrEmpty(listOf(6_870.0, 9_500.0, 12_510.0))
        )
        // Laps already repaired to 5,640 m prior to crash while WorkoutSummaries still holds un-zeroed 12,510 m
        insertLap(lapsDb, summaryOnlyId, 0L, 1000, 3_640.0)
        insertLap(lapsDb, summaryOnlyId, 1L, 800, 2_000.0)

        val repaired = DistanceOffsetBackfillHelper.backfillSynchronous(summariesDb, samplesDb, lapsDb)
        assertEquals(listOf(runId, multiId, crashMultiId, summaryOnlyId), repaired)

        // Verify Laufen@home #2
        assertEquals(7_342.3, querySummaryDouble(summariesDb, runId, WorkoutSummaries.DISTANCE_TOTAL_m), 0.1)
        val expectedSpeed = 7_342.3 / 2906.0
        assertEquals(expectedSpeed, querySummaryDouble(summariesDb, runId, WorkoutSummaries.SPEED_AVERAGE_mps), 0.001)
        assertEquals(expectedSpeed, queryExtremaOrNull(summariesDb, runId, SensorType.SPEED_mps)!!, 0.001)
        assertEquals(1.0 / expectedSpeed, queryExtremaOrNull(summariesDb, runId, SensorType.PACE_spm)!!, 0.001)
        val decodedRunStream = NumericalEncodingUtils.decodeDoubles(querySummaryString(summariesDb, runId, WorkoutSummaries.DISTANCE_STREAM))
        assertEquals(0.0, decodedRunStream.first(), 0.01)
        assertEquals(7_342.3, decodedRunStream.last(), 0.1)
        assertEquals(listOf(0.0, 3_532.8, 7_342.3), querySampleColumn(samplesDb, "w_run_6630", "DISTANCE_m").map { Math.round(it * 10.0) / 10.0 })
        // Device-attributed column shifted by its OWN offset (100,000 m), while DISTANCE_m_LAP & LINE_DISTANCE_m untouched!
        assertEquals(listOf(0.0, 3_532.8, 7_342.3), querySampleColumn(samplesDb, "w_run_6630", "DISTANCE_m (GPS)").map { Math.round(it * 10.0) / 10.0 })
        assertEquals(listOf(120.0, 3_652.8, 7_462.3), querySampleColumn(samplesDb, "w_run_6630", "DISTANCE_m_LAP"))
        assertEquals(listOf(80.0, 1_500.0, 250.0), querySampleColumn(samplesDb, "w_run_6630", "LINE_DISTANCE_m"))
        assertEquals(7_342.3, queryLaps(lapsDb, runId)[0].first, 0.1)

        // Verify Multi-lap with LAP_NR
        assertEquals(8_480.0, querySummaryDouble(summariesDb, multiId, WorkoutSummaries.DISTANCE_TOTAL_m), 0.1)
        val multiLapsAfter = queryLaps(lapsDb, multiId)
        assertEquals(3_890.0, multiLapsAfter[0].first, 0.1)
        assertEquals(4_590.0, multiLapsAfter[1].first, 0.1)

        // Verify crash-recovery idempotency on LAP_NR-absent multi-lap (lap0 MUST remain 5,000 m, NOT 3,000 m!)
        val crashLapsAfter = queryLaps(lapsDb, crashMultiId)
        assertEquals(5_000.0, crashLapsAfter[0].first, 0.1)
        assertEquals(3_000.0, crashLapsAfter[1].first, 0.1)
        assertEquals(listOf(0.0, 5_000.0, 8_000.0), querySampleColumn(samplesDb, "w_crash_multi", "DISTANCE_m"))

        // Verify summary-only workout repaired & pre-repaired laps NOT double-subtracted
        assertEquals(5_640.0, querySummaryDouble(summariesDb, summaryOnlyId, WorkoutSummaries.DISTANCE_TOTAL_m), 0.1)
        val summaryOnlyStream = NumericalEncodingUtils.decodeDoubles(querySummaryString(summariesDb, summaryOnlyId, WorkoutSummaries.DISTANCE_STREAM))
        assertEquals(0.0, summaryOnlyStream.first(), 0.01)
        assertEquals(5_640.0, summaryOnlyStream.last(), 0.1)
        val summaryOnlyLaps = queryLaps(lapsDb, summaryOnlyId)
        assertEquals(3_640.0, summaryOnlyLaps[0].first, 0.1)
        assertEquals(2_000.0, summaryOnlyLaps[1].first, 0.1)

        // Strict idempotency: re-running is a 0-mutation no-op
        val secondPass = DistanceOffsetBackfillHelper.backfillSynchronous(summariesDb, samplesDb, lapsDb)
        assertTrue("Re-running backfill must be a strict no-op", secondPass.isEmpty())
    }

    @Test
    @Tst("TST-MIG-073.4")
    fun backfillSynchronous_preservesZeroDistanceStubsNonDestructivelyAndLeavesHealthyAndStride5WorkoutsUntouched() {
        val summariesDb = openTestDb("dist_stub_summaries.db")
        val samplesDb = openTestDb("dist_stub_samples.db")
        val lapsDb = openTestDb("dist_stub_laps.db")
        WorkoutSummariesDbHelper(context).onCreate(summariesDb)
        LapsDbHelper(context).onCreate(lapsDb)

        // 1. 2-second 2013 stub (_id=8435 fixture: 15,780 m -> 15,780 m over 2 s)
        val stubId = insertSummary(
            summariesDb, "2013-11-19 Stub", "w_stub_8435", 15_780.0, 2, 7_890.0,
            StreamSummaryCalculator.encodeDoubleStreamOrEmpty(listOf(15_780.0, 15_780.0))
        )
        insertExtrema(summariesDb, stubId, SensorType.SPEED_mps, 7_890.0)
        insertExtrema(summariesDb, stubId, SensorType.PACE_spm, 1.0 / 7_890.0)
        insertLap(lapsDb, stubId, 0L, 2, 15_780.0)
        val stubTbl = WorkoutSamplesDatabaseManager.getTableName("w_stub_8435")
        samplesDb.execSQL("CREATE TABLE $stubTbl (_id INTEGER PRIMARY KEY AUTOINCREMENT, \"DISTANCE_m\" REAL)")
        listOf(15_780.0, 15_780.0).forEach { d ->
            samplesDb.insertOrThrow(stubTbl, null, ContentValues().apply { put("DISTANCE_m", d) })
        }

        // 2. Healthy live workout starting at 12.0 m (genuine initial GPS step < 50 m)
        val liveId = insertSummary(
            summariesDb, "Healthy Live Run", "w_live_ok", 5_000.0, 1500, 5_000.0 / 1500.0,
            StreamSummaryCalculator.encodeDoubleStreamOrEmpty(listOf(12.0, 2_500.0, 5_000.0)),
            source = "TRACKED"
        )
        insertLap(lapsDb, liveId, 0L, 1500, 5_000.0)
        val liveTbl = WorkoutSamplesDatabaseManager.getTableName("w_live_ok")
        samplesDb.execSQL("CREATE TABLE $liveTbl (_id INTEGER PRIMARY KEY AUTOINCREMENT, \"DISTANCE_m\" REAL)")
        listOf(12.0, 2_500.0, 5_000.0).forEach { d ->
            samplesDb.insertOrThrow(liveTbl, null, ContentValues().apply { put("DISTANCE_m", d) })
        }

        // 3. Previously imported healthy workout whose legacy stride-5 distanceStream[0] == 65.0 m while samples[0] == 0.0 m
        val stride5Id = insertSummary(
            summariesDb, "Healthy Stride5 Ride", "w_stride5_ok", 10_000.0, 1200, 10_000.0 / 1200.0,
            StreamSummaryCalculator.encodeDoubleStreamOrEmpty(listOf(65.0, 145.0, 10_000.0))
        )
        insertLap(lapsDb, stride5Id, 0L, 1200, 10_000.0)
        val stride5Tbl = WorkoutSamplesDatabaseManager.getTableName("w_stride5_ok")
        samplesDb.execSQL("CREATE TABLE $stride5Tbl (_id INTEGER PRIMARY KEY AUTOINCREMENT, \"DISTANCE_m\" REAL)")
        listOf(0.0, 16.0, 32.0, 48.0, 65.0, 10_000.0).forEach { d ->
            samplesDb.insertOrThrow(stride5Tbl, null, ContentValues().apply { put("DISTANCE_m", d) })
        }

        // 4. Summary-only healthy stride-5 workout (no sample table, d0=65, d1=145 -> step=80, d0/step=0.81 < 1.5)
        val summaryStride5Id = insertSummary(
            summariesDb, "Summary Only Stride5", "w_sum_stride5", 10_000.0, 1200, 10_000.0 / 1200.0,
            StreamSummaryCalculator.encodeDoubleStreamOrEmpty(listOf(65.0, 145.0, 225.0))
        )

        val repaired = DistanceOffsetBackfillHelper.backfillSynchronous(summariesDb, samplesDb, lapsDb)
        assertEquals(listOf(stubId), repaired)

        // Stub preserved non-destructively at 0.0 m / 0.0 m/s
        assertEquals(0.0, querySummaryDouble(summariesDb, stubId, WorkoutSummaries.DISTANCE_TOTAL_m), 0.001)
        assertEquals(0.0, querySummaryDouble(summariesDb, stubId, WorkoutSummaries.SPEED_AVERAGE_mps), 0.001)
        assertEquals(0.0, queryExtremaOrNull(summariesDb, stubId, SensorType.SPEED_mps)!!, 0.001)
        assertNull("Stale infinite PACE_spm AVG must be cleared for 0-speed stub", queryExtremaOrNull(summariesDb, stubId, SensorType.PACE_spm))
        assertEquals(listOf(0.0 to 0.0), queryLaps(lapsDb, stubId))
        assertEquals(listOf(0.0, 0.0), querySampleColumn(samplesDb, "w_stub_8435", "DISTANCE_m"))

        // Healthy live, stride-5, and summary-only stride-5 workouts 100% untouched
        assertEquals(5_000.0, querySummaryDouble(summariesDb, liveId, WorkoutSummaries.DISTANCE_TOTAL_m), 0.001)
        assertEquals(listOf(12.0, 2_500.0, 5_000.0), querySampleColumn(samplesDb, "w_live_ok", "DISTANCE_m"))
        assertEquals(10_000.0, querySummaryDouble(summariesDb, stride5Id, WorkoutSummaries.DISTANCE_TOTAL_m), 0.001)
        assertEquals(10_000.0, querySummaryDouble(summariesDb, summaryStride5Id, WorkoutSummaries.DISTANCE_TOTAL_m), 0.001)
    }

    @Test
    @Tst("TST-MIG-073.3")
    fun backfillIfPending_writesDoneMarkerSkipsSecondRunAndReRunsAfterRestoreMarker() = runBlocking {
        val summariesDb = WorkoutSummariesDatabaseManager.getInstance(context).database
        val samplesDb = WorkoutSamplesDatabaseManager.getInstance(context).database
        val lapsDb = LapsDatabaseManager.getInstance(context).database

        val id1 = insertSummary(
            summariesDb, "Legacy Pre-Upgrade", "w_marker_1", 10_000.0, 1000, 10.0,
            StreamSummaryCalculator.encodeDoubleStreamOrEmpty(listOf(4_000.0, 10_000.0))
        )
        insertLap(lapsDb, id1, 0L, 1000, 10_000.0)
        val tbl1 = WorkoutSamplesDatabaseManager.getTableName("w_marker_1")
        samplesDb.execSQL("CREATE TABLE $tbl1 (_id INTEGER PRIMARY KEY AUTOINCREMENT, \"DISTANCE_m\" REAL)")
        listOf(4_000.0, 10_000.0).forEach { d ->
            samplesDb.insertOrThrow(tbl1, null, ContentValues().apply { put("DISTANCE_m", d) })
        }

        assertFalse(DistanceOffsetBackfillHelper.isBackfillCompleted(context))
        val firstRun = DistanceOffsetBackfillHelper.backfillIfPending(context)
        assertEquals(listOf(id1), firstRun)
        assertTrue(DistanceOffsetBackfillHelper.isBackfillCompleted(context))
        assertEquals(6_000.0, querySummaryDouble(summariesDb, id1, WorkoutSummaries.DISTANCE_TOTAL_m), 0.1)

        // Add another un-zeroed workout simulating a restored DB without restore marker -> skipped due to .done marker
        val id2 = insertSummary(
            summariesDb, "Restored Legacy", "w_marker_2", 9_510.0, 500, 19.02,
            StreamSummaryCalculator.encodeDoubleStreamOrEmpty(listOf(8_580.0, 9_510.0))
        )
        val tbl2 = WorkoutSamplesDatabaseManager.getTableName("w_marker_2")
        samplesDb.execSQL("CREATE TABLE $tbl2 (_id INTEGER PRIMARY KEY AUTOINCREMENT, \"DISTANCE_m\" REAL)")
        listOf(8_580.0, 9_510.0).forEach { d ->
            samplesDb.insertOrThrow(tbl2, null, ContentValues().apply { put("DISTANCE_m", d) })
        }

        assertTrue(DistanceOffsetBackfillHelper.backfillIfPending(context).isEmpty())

        // Mark post-restore required -> backfill re-triggers and repairs id2 cleanly
        DatabaseBackfillManager.markHistoricalDistanceOffsetBackfillRequiredAfterRestore(context)
        assertFalse(DistanceOffsetBackfillHelper.isBackfillCompleted(context))
        val afterRestore = DatabaseBackfillManager.backfillHistoricalDistanceOffsetsIfPending(context)
        assertEquals(listOf(id2), afterRestore)
        assertTrue(DistanceOffsetBackfillHelper.isBackfillCompleted(context))
        assertEquals(930.0, querySummaryDouble(summariesDb, id2, WorkoutSummaries.DISTANCE_TOTAL_m), 0.1)
    }
}
