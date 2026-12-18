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
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper
import com.atrainingtracker.trainingtracker.physiology.PowerOutlierState
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Real Robolectric SQLite verification for [PowerOutlierBackfillHelper], 100%-above-2500W
 * snapshot metadata preservation (Gate 3 guardrails #1 & #2), user-override retention across
 * backfill reruns, and Tier 2 soft-anomaly snapshot evaluation (`REQ-DAT-053.6`–`.7`, `TST-DAT-053.8`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PowerOutlierBackfillTest {

    private lateinit var context: Context
    private val openedDbs = mutableListOf<Pair<SQLiteDatabase, File>>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkoutPowerOutlierQueries.clearSchemaCacheForTesting()
        WorkoutMmpBenchmarkQueries.clearSchemaCacheForTesting()
    }

    @After
    fun tearDown() {
        WorkoutPowerOutlierQueries.clearSchemaCacheForTesting()
        WorkoutMmpBenchmarkQueries.clearSchemaCacheForTesting()
        openedDbs.forEach { (db, file) ->
            try { if (db.isOpen) db.close() } catch (_: Exception) {}
            file.delete()
        }
        openedDbs.clear()
    }

    private fun openTestDb(name: String): SQLiteDatabase {
        val file = File(context.cacheDir, name)
        if (file.exists()) file.delete()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        openedDbs.add(db to file)
        return db
    }

    private fun insertWorkout(
        summariesDb: SQLiteDatabase,
        name: String,
        fileBaseName: String,
        timeStart: String,
        activeSec: Int,
        excludeFromPrs: Int = 0,
        outlierState: PowerOutlierState = PowerOutlierState.NONE
    ): Long = summariesDb.insertOrThrow(
        WorkoutSummaries.TABLE,
        null,
        ContentValues().apply {
            put(WorkoutSummaries.WORKOUT_NAME, name)
            put(WorkoutSummaries.FILE_BASE_NAME, fileBaseName)
            put(WorkoutSummaries.TIME_START, timeStart)
            put(WorkoutSummaries.TIME_ACTIVE_s, activeSec)
            put(WorkoutSummaries.TIME_TOTAL_s, activeSec)
            put(WorkoutSummaries.FINISHED, 1)
            put(WorkoutSummaries.EXCLUDE_FROM_PRS, excludeFromPrs)
            put(WorkoutSummaries.POWER_OUTLIER_STATE, outlierState.dbCode)
        }
    )

    private fun insertExtrema(
        summariesDb: SQLiteDatabase,
        workoutId: Long,
        sensor: SensorType,
        type: ExtremaType,
        value: Double
    ) {
        summariesDb.insertOrThrow(
            WorkoutSummaries.TABLE_EXTREMA_VALUES,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.WORKOUT_ID, workoutId)
                put(WorkoutSummaries.SENSOR_TYPE, sensor.name)
                put(WorkoutSummaries.EXTREMA_TYPE, type.name)
                put(WorkoutSummaries.VALUE, value)
            }
        )
    }

    private fun createSamplesTable(samplesDb: SQLiteDatabase, tableBase: String, powerWatts: List<Double>) {
        val tableName = WorkoutSamplesDatabaseManager.getTableName(tableBase)
        samplesDb.execSQL(
            "CREATE TABLE $tableName (${WorkoutSamplesDbHelper.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT, \"${SensorType.POWER.name}\" REAL)"
        )
        samplesDb.beginTransaction()
        try {
            for (w in powerWatts) {
                samplesDb.insertOrThrow(
                    tableName,
                    null,
                    ContentValues().apply { put(SensorType.POWER.name, w) }
                )
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }
    }

    @Test
    @Tst("TST-DAT-053.8")
    fun backfillSynchronous_excludesCorruptedAndAllAbove2500Rides_preservesUserIncluded_andLeavesRawSamplesIntact() {
        val summariesDb = openTestDb("backfill_summaries.db")
        val samplesDb = openTestDb("backfill_samples.db")
        WorkoutSummariesDbHelper(context).onCreate(summariesDb)

        // 1. 10x corrupted ride with 5s = 2480 W & 20m = 1667 W
        val corruptedId = insertWorkout(summariesDb, "Corrupted 10x", "w_corrupt", "2016-03-09 18:00:00", 1800)
        insertExtrema(summariesDb, corruptedId, SensorType.POWER_PEAK_5S, ExtremaType.MAX, 2480.0)
        insertExtrema(summariesDb, corruptedId, SensorType.POWER_PEAK_20M, ExtremaType.MAX, 1667.0)
        createSamplesTable(samplesDb, "w_corrupt", List(20) { 2800.0 })

        // 2. 100%-above-2500W ride (0 plausible peaks <= 2500 W -> Gate 3 guardrails #1 & #2)
        val allOver2500Id = insertWorkout(summariesDb, "All Over 2500", "w_over2500", "2016-03-10 18:00:00", 1200)
        createSamplesTable(samplesDb, "w_over2500", List(30) { 3500.0 })

        // 3. Previously user-included override ride -> MUST NOT be re-excluded
        val overriddenId = insertWorkout(
            summariesDb, "User Included", "w_override", "2016-03-11 18:00:00", 1800,
            excludeFromPrs = 0, outlierState = PowerOutlierState.USER_INCLUDED
        )
        insertExtrema(summariesDb, overriddenId, SensorType.POWER_PEAK_5S, ExtremaType.MAX, 2400.0)
        insertExtrema(summariesDb, overriddenId, SensorType.POWER_PEAK_20M, ExtremaType.MAX, 1500.0)

        // 4. Clean ride
        val cleanId = insertWorkout(summariesDb, "Clean Ride", "w_clean", "2026-12-10 10:00:00", 3600)
        insertExtrema(summariesDb, cleanId, SensorType.POWER_PEAK_5S, ExtremaType.MAX, 950.0)
        insertExtrema(summariesDb, cleanId, SensorType.POWER_PEAK_20M, ExtremaType.MAX, 290.0)
        createSamplesTable(samplesDb, "w_clean", List(20) { 220.0 })

        var callbackIds: List<Long> = emptyList()
        val excluded = PowerOutlierBackfillHelper.backfillSynchronous(summariesDb, samplesDb) { callbackIds = it }

        assertEquals(setOf(corruptedId, allOver2500Id), excluded.toSet())
        assertEquals(excluded, callbackIds)
        assertTrue(WorkoutMmpBenchmarkQueries.queryWorkoutExcludedFromPrs(summariesDb, corruptedId))
        assertEquals(PowerOutlierState.AUTO_EXCLUDED_HARD, WorkoutPowerOutlierQueries.queryPowerOutlierState(summariesDb, corruptedId))
        assertTrue(WorkoutMmpBenchmarkQueries.queryWorkoutExcludedFromPrs(summariesDb, allOver2500Id))
        assertEquals(PowerOutlierState.AUTO_EXCLUDED_HARD, WorkoutPowerOutlierQueries.queryPowerOutlierState(summariesDb, allOver2500Id))

        // Explicit USER_INCLUDED ride MUST stay included across backfill
        assertFalse(WorkoutMmpBenchmarkQueries.queryWorkoutExcludedFromPrs(summariesDb, overriddenId))
        assertEquals(PowerOutlierState.USER_INCLUDED, WorkoutPowerOutlierQueries.queryPowerOutlierState(summariesDb, overriddenId))

        // Clean ride stays included
        assertFalse(WorkoutMmpBenchmarkQueries.queryWorkoutExcludedFromPrs(summariesDb, cleanId))

        // Raw WorkoutSamples MUST remain completely unmutated
        val rawFirst = samplesDb.rawQuery("SELECT \"POWER\" FROM \"w_over2500\" LIMIT 1", null).use { c ->
            c.moveToFirst(); c.getDouble(0)
        }
        assertEquals(3500.0, rawFirst, 0.001)

        // Gate 3 guardrail #1: loadWorkoutMmpSnapshot on 100%-above-2500W ride preserves excludeFromPrs & AUTO_EXCLUDED_HARD
        val snapOver2500 = WorkoutMmpBenchmarkQueries.loadWorkoutMmpSnapshot(summariesDb, samplesDb, allOver2500Id)
        assertFalse(snapOver2500.hasSessionPeaks)
        assertTrue(snapOver2500.isExcludedFromPrs)
        assertEquals(PowerOutlierState.AUTO_EXCLUDED_HARD, snapOver2500.powerOutlierState)

        // Second pass is a strict no-op (callback not fired)
        var secondCallbackFired = false
        val secondRun = PowerOutlierBackfillHelper.backfillSynchronous(summariesDb, samplesDb) { secondCallbackFired = true }
        assertTrue(secondRun.isEmpty())
        assertFalse(secondCallbackFired)
    }

    @Test
    @Tst("TST-DAT-053.8")
    fun loadWorkoutMmpSnapshot_flagsTier2SoftAnomaly_andRespectsDismissal() {
        val summariesDb = openTestDb("soft_anomaly_summaries.db")
        WorkoutSummariesDbHelper(context).onCreate(summariesDb)

        // Seed 5 baseline rides with median EF = 1.5 W/bpm (210 W / 140 bpm)
        for (i in 1..5) {
            val id = insertWorkout(summariesDb, "Baseline $i", "b_$i", "2026-11-0$i 10:00:00", 1800)
            insertExtrema(summariesDb, id, SensorType.HR, ExtremaType.AVG, 140.0)
            insertExtrema(summariesDb, id, SensorType.NORMALIZED_POWER, ExtremaType.END, 210.0)
            insertExtrema(summariesDb, id, SensorType.POWER_PEAK_5S, ExtremaType.MAX, 700.0)
        }

        // Seed suspicious 2x ride with EF = 3.6 W/bpm (504 W / 140 bpm = 2.4x median, <= 5.0 hard ceiling)
        val softId = insertWorkout(summariesDb, "Suspicious 2x", "s_1", "2026-12-01 10:00:00", 1800)
        insertExtrema(summariesDb, softId, SensorType.HR, ExtremaType.AVG, 140.0)
        insertExtrema(summariesDb, softId, SensorType.NORMALIZED_POWER, ExtremaType.END, 504.0)
        insertExtrema(summariesDb, softId, SensorType.POWER_PEAK_5S, ExtremaType.MAX, 1100.0)

        val snap = WorkoutMmpBenchmarkQueries.loadWorkoutMmpSnapshot(summariesDb, null, softId)
        assertFalse("Tier 2 MUST NEVER auto-exclude", snap.isExcludedFromPrs)
        assertTrue("Tier 2 MUST flag isSoftPowerAnomaly", snap.isSoftPowerAnomaly)

        // Dismiss -> persisted USER_DISMISSED_SOFT suppresses banner on subsequent loads
        assertEquals(1, WorkoutPowerOutlierQueries.setUserDismissedSoftAnomaly(summariesDb, softId))
        val afterDismiss = WorkoutMmpBenchmarkQueries.loadWorkoutMmpSnapshot(summariesDb, null, softId)
        assertFalse(afterDismiss.isExcludedFromPrs)
        assertEquals(PowerOutlierState.USER_DISMISSED_SOFT, afterDismiss.powerOutlierState)
        assertFalse(afterDismiss.isSoftPowerAnomaly)
    }

    @Test
    @Tst("TST-DAT-053.8")
    fun backfillSynchronous_usesTimestampsAcrossAutoPauseGaps_preventingFalsePositiveStitching() {
        val summariesDb = openTestDb("backfill_autopause_summaries.db")
        val samplesDb = openTestDb("backfill_autopause_samples.db")
        WorkoutSummariesDbHelper(context).onCreate(summariesDb)

        // Two separate legitimate 35 s anaerobic sprints at 1300 W separated by a 120 s auto-pause gap.
        // Without timestampsSec, fixed-rate stitching would synthesize a bogus 70 s window @ 1300 W (> 1200 W 1m ceiling).
        val pausedRideId = insertWorkout(summariesDb, "Split Sprints", "w_autopause", "2026-12-12 10:00:00", 70)
        createTimestampedSamplesTable(
            samplesDb = samplesDb,
            tableBase = "w_autopause",
            rows = buildList {
                for (sec in 0 until 35) add("2026-12-12 10:00:%02d".format(sec) to 1300.0)
                for (sec in 0 until 35) add("2026-12-12 10:02:%02d".format(sec) to 1300.0)
            }
        )

        // Control: contiguous 65 s at 1300 W with 1 s timestamps genuinely exceeds 1m > 1200 W ceiling.
        val contiguousBadId = insertWorkout(summariesDb, "Contiguous 1m Bad", "w_contig_bad", "2026-12-12 11:00:00", 65)
        createTimestampedSamplesTable(
            samplesDb = samplesDb,
            tableBase = "w_contig_bad",
            rows = buildList {
                for (sec in 0 until 60) add("2026-12-12 11:00:%02d".format(sec) to 1300.0)
                for (sec in 0 until 5) add("2026-12-12 11:01:%02d".format(sec) to 1300.0)
            }
        )

        val excluded = PowerOutlierBackfillHelper.backfillSynchronous(summariesDb, samplesDb)
        assertEquals(listOf(contiguousBadId), excluded)
        assertFalse(
            "Auto-pause-separated 35 s sprints MUST NOT be stitched into a false-positive 1m outlier",
            WorkoutMmpBenchmarkQueries.queryWorkoutExcludedFromPrs(summariesDb, pausedRideId)
        )
        assertEquals(PowerOutlierState.NONE, WorkoutPowerOutlierQueries.queryPowerOutlierState(summariesDb, pausedRideId))
        assertTrue(WorkoutMmpBenchmarkQueries.queryWorkoutExcludedFromPrs(summariesDb, contiguousBadId))
        assertEquals(
            PowerOutlierState.AUTO_EXCLUDED_HARD,
            WorkoutPowerOutlierQueries.queryPowerOutlierState(summariesDb, contiguousBadId)
        )
    }

    private fun createTimestampedSamplesTable(
        samplesDb: SQLiteDatabase,
        tableBase: String,
        rows: List<Pair<String, Double>>
    ) {
        val tableName = WorkoutSamplesDatabaseManager.getTableName(tableBase)
        samplesDb.execSQL(
            "CREATE TABLE $tableName (${WorkoutSamplesDbHelper.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "${WorkoutSamplesDbHelper.TIME} TEXT, \"${SensorType.POWER.name}\" REAL)"
        )
        samplesDb.beginTransaction()
        try {
            for ((timeText, watts) in rows) {
                samplesDb.insertOrThrow(
                    tableName,
                    null,
                    ContentValues().apply {
                        put(WorkoutSamplesDbHelper.TIME, timeText)
                        put(SensorType.POWER.name, watts)
                    }
                )
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }
    }
}
