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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0>.
 */

package com.atrainingtracker.trainingtracker.database

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.odometry.AttFusedStepLengthEstimator
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.tracker.LiveWorkoutSession
import com.atrainingtracker.trainingtracker.tracker.MultisportLapCoordinator
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale
import java.util.concurrent.Executor

/**
 * Robolectric integration tests for [ErtsRunningDynamicsRecomputer], [ErtsPostWorkoutRecomputer],
 * [LapsDatabaseManager.syncLapRunningDynamics], [LiveWorkoutSession], and [MultisportLapCoordinator]
 * (`REQ-FIL-075.3`, `TST-FIL-075.3`, `ATT-10011`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ErtsRunningDynamicsRecomputerTest {

    private lateinit var context: Context
    private lateinit var summariesManager: WorkoutSummariesDatabaseManager
    private lateinit var samplesManager: WorkoutSamplesDatabaseManager
    private lateinit var lapsManager: LapsDatabaseManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        SportTypeDatabaseManager.resetForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        LapsDatabaseManager.resetForTesting(null)
        summariesManager = WorkoutSummariesDatabaseManager.getInstance(context)
        samplesManager = WorkoutSamplesDatabaseManager.getInstance(context)
        lapsManager = LapsDatabaseManager.getInstance(context)
    }

    @After
    fun tearDown() {
        SportTypeDatabaseManager.resetForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        LapsDatabaseManager.resetForTesting(null)
    }

    private fun seedMultiLapRunWorkout(
        baseName: String,
        bSport: BSportType = BSportType.RUN,
        includeHardwareStepLength: Boolean = false
    ): Long {
        val db = summariesManager.database
        val cv = ContentValues().apply {
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.FILE_BASE_NAME, baseName)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_NAME, "Run Test")
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.B_SPORT, bSport.name)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_ACTIVE_s, 20)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_TOTAL_s, 20)
        }
        val workoutId = db.insertOrThrow(WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE, null, cv)

        val table = WorkoutSamplesDatabaseManager.getTableName(baseName)
        val hwCol = if (includeHardwareStepLength) ", \"STEP_LENGTH (Garmin Footpod)\" real" else ""
        samplesManager.database.execSQL(
            "CREATE TABLE $table (" +
                "_id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "time TEXT, LATITUDE real, LONGITUDE real, SPEED_mps real, PACE_spm real, " +
                "DISTANCE_m real, DISTANCE_m_LAP real, BEARING real, ACCURACY real, " +
                "CADENCE real, VERTICAL_OSCILLATION real, GROUND_CONTACT_TIME real, " +
                "STEP_LENGTH real, VERTICAL_RATIO real, STEP_LENGTH_att_fused real, " +
                "LAP_NR int, TIME_TOTAL int, TIME_ACTIVE int$hwCol)"
        )

        // 20 s straight northbound run at ~3.0 m/s across 2 laps (10 s each)
        val degPerM = 1.0 / 111_132.0
        for (i in 0 until 20) {
            val lapNr = if (i < 10) 1L else 2L
            val spd = if (lapNr == 1L) 3.0 else 3.3
            val cad = if (lapNr == 1L) 90.0 else 90.0 // 180 spm = 3.0 steps/s -> SL ~ 1.0 m / 1.1 m
            val vo = if (lapNr == 1L) 8.0 else 8.8
            val gct = if (lapNr == 1L) 240.0 else 230.0
            val row = ContentValues().apply {
                put("time", String.format(Locale.US, "2026-12-04 10:00:%02d", i))
                put("LATITUDE", 48.0 + (i * spd) * degPerM)
                put("LONGITUDE", 9.0)
                put("SPEED_mps", spd)
                put("DISTANCE_m", i * spd)
                put("DISTANCE_m_LAP", (i % 10) * spd)
                put("BEARING", 0.0)
                put("ACCURACY", 5.0)
                put("CADENCE", cad)
                put("VERTICAL_OSCILLATION", vo)
                put("GROUND_CONTACT_TIME", gct)
                // Seed slightly stale live SL/VR so post-ERTS refresh difference is observable
                put("STEP_LENGTH", if (includeHardwareStepLength) 1.25 else 0.70)
                put("VERTICAL_RATIO", if (includeHardwareStepLength) 6.4 else 11.4)
                put("STEP_LENGTH_att_fused", 0.70)
                put("LAP_NR", lapNr)
                put("TIME_TOTAL", i)
                put("TIME_ACTIVE", i)
                if (includeHardwareStepLength) {
                    put("\"STEP_LENGTH (Garmin Footpod)\"", 1.25)
                }
            }
            samplesManager.database.insertOrThrow(table, null, row)
        }

        // Seed 2 laps with NULL RD columns initially (reproducing ATT-10011 field gap)
        lapsManager.saveLap(workoutId, 1L, "2026-12-04 10:00:00", 10, 30.0, 3.0, "Lap 1", "Note 1")
        lapsManager.saveLap(workoutId, 2L, "2026-12-04 10:00:10", 10, 33.0, 3.3, "Lap 2", "Note 2")
        return workoutId
    }

    @Test
    @Tst("TST-FIL-075.3")
    fun testErtsRecomputesVirtualStepLengthAndVerticalRatio_andPopulatesLapsDb_tstFil075_3() = runBlocking {
        val workoutId = seedMultiLapRunWorkout("run_erts_virtual", BSportType.RUN, includeHardwareStepLength = false)
        assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId))

        // Verify WorkoutSamples.db updated canonical SL/VR while preserving STEP_LENGTH_att_fused untouched
        val table = WorkoutSamplesDatabaseManager.getTableName("run_erts_virtual")
        var canonicalSlSum = 0.0
        var count = 0
        samplesManager.database.query(
            table, arrayOf("STEP_LENGTH", "VERTICAL_RATIO", "STEP_LENGTH_att_fused"),
            null, null, null, null, "_id ASC"
        ).use { c ->
            while (c.moveToNext()) {
                val sl = if (!c.isNull(0)) c.getDouble(0) else null
                val vr = if (!c.isNull(1)) c.getDouble(1) else null
                val devSl = c.getDouble(2)
                assertEquals("Device-attributed column must stay immutable", 0.70, devSl, 1e-6)
                if (sl != null) {
                    assertNotNull("Derived VR must accompany SL when VO is valid", vr)
                    canonicalSlSum += sl
                    count++
                }
            }
        }
        assertTrue("Post-ERTS SL must populate running rows", count >= 15)
        assertTrue(
            "Post-ERTS mean SL should reflect ~3.0-3.3 m/s (~1.05 m), not stale 0.70 m",
            (canonicalSlSum / count) > 0.90
        )

        // Verify WorkoutSummaries.db extrema updated with AVG + count
        val avgSl = summariesManager.getExtremaValue(workoutId, SensorType.STEP_LENGTH, ExtremaType.AVG)
        val avgVr = summariesManager.getExtremaValue(workoutId, SensorType.VERTICAL_RATIO, ExtremaType.AVG)
        assertNotNull(avgSl)
        assertNotNull(avgVr)
        assertTrue(avgSl!! > 0.90)
        assertTrue(avgVr!! in 6.0..10.5)

        // Verify Laps.db v4 populated all per-lap RD columns while preserving name/description
        val laps = lapsManager.getLaps(workoutId)
        assertEquals(2, laps.size)
        assertEquals("Lap 1", laps[0].name)
        assertEquals("Note 1", laps[0].description)
        assertEquals(8.0, laps[0].avgVerticalOscillationCm!!, 1e-4)
        assertEquals(240.0, laps[0].avgGroundContactTimeMs!!, 1e-4)
        assertNotNull(laps[0].avgStepLengthM)
        assertNotNull(laps[0].avgVerticalRatioPct)
        assertTrue(laps[0].avgStepLengthM!! > 0.85)
        assertEquals(8.8, laps[1].avgVerticalOscillationCm!!, 1e-4)
        assertEquals(230.0, laps[1].avgGroundContactTimeMs!!, 1e-4)
        assertTrue(laps[1].avgStepLengthM!! > laps[0].avgStepLengthM!!)
    }

    @Test
    @Tst("TST-FIL-075.3")
    fun testHardwareStepLengthColumn_blocksCanonicalOverwriteWhileSyncingLaps_tstFil075_3() = runBlocking {
        val workoutId = seedMultiLapRunWorkout("run_erts_hw", BSportType.RUN, includeHardwareStepLength = true)
        assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId))

        val table = WorkoutSamplesDatabaseManager.getTableName("run_erts_hw")
        samplesManager.database.query(
            table, arrayOf("STEP_LENGTH", "\"STEP_LENGTH (Garmin Footpod)\""),
            null, null, null, null, "_id ASC"
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Hardware-backed canonical STEP_LENGTH must not be overwritten", 1.25, c.getDouble(0), 1e-6)
            assertEquals("Hardware device column must remain immutable", 1.25, c.getDouble(1), 1e-6)
        }

        // Laps.db still receives hardware STEP_LENGTH = 1.25 m
        val laps = lapsManager.getLaps(workoutId)
        assertEquals(2, laps.size)
        assertEquals(1.25, laps[0].avgStepLengthM!!, 1e-4)
        assertEquals(1.25, laps[1].avgStepLengthM!!, 1e-4)
    }

    @Test
    @Tst("TST-FIL-075.3")
    fun testSyncLapRunningDynamics_singleLapFallbackStrictAndClearsStaleChannels_tstFil075_3() {
        // Multi-lap workout: singleLapFallback MUST NOT smear onto unmatched Lap 2
        val multiId = 901L
        lapsManager.saveLap(multiId, 1L, "2026-12-04 10:00:00", 60, 180.0, 3.0, "L1", null,
            LapRunningDynamics(8.5, 250.0, 50.2, 1.0, 8.5))
        lapsManager.saveLap(multiId, 2L, "2026-12-04 10:01:00", 60, 180.0, 3.0, "L2", null)

        val updatedLap1 = LapRunningDynamics(8.2, 245.0, null, 1.05, 7.8)
        lapsManager.syncLapRunningDynamics(
            multiId, mapOf(1L to updatedLap1), LapRunningDynamics(9.9, 260.0, 49.0, 0.9, 11.0)
        )

        val multiLaps = lapsManager.getLaps(multiId)
        assertEquals(8.2, multiLaps[0].avgVerticalOscillationCm!!, 1e-4)
        assertNull(
            "Absent channel in matched RD object must clear stale value to NULL",
            multiLaps[0].avgGroundContactBalancePct
        )
        assertNull(
            "Unmatched Lap 2 must NOT receive singleLapFallback on multi-lap workout",
            multiLaps[1].avgVerticalOscillationCm
        )

        // Single-lap workout: singleLapFallback applies when lapNr map has no entry
        val singleId = 902L
        lapsManager.saveLap(singleId, 1L, "2026-12-04 10:00:00", 120, 360.0, 3.0, "Only", null)
        lapsManager.syncLapRunningDynamics(singleId, emptyMap(), LapRunningDynamics(8.0, 240.0, 50.0, 1.0, 8.0))
        val singleLaps = lapsManager.getLaps(singleId)
        assertEquals(1.0, singleLaps[0].avgStepLengthM!!, 1e-4)
        assertEquals(8.0, singleLaps[0].avgVerticalRatioPct!!, 1e-4)
    }

    @Test
    @Tst("TST-FIL-075.3")
    fun testLiveLapCoordinator_syncPostPhantomCaptureSingleConsumeAndNoRace_tstFil075_3() {
        val session = LiveWorkoutSession(42L, setOf(SensorType.VERTICAL_OSCILLATION, SensorType.STEP_LENGTH))
        session.addLapRunningDynamicsSample(SensorType.VERTICAL_OSCILLATION, 8.4)
        session.addLapRunningDynamicsSample(SensorType.STEP_LENGTH, 1.05)

        val repo = mockk<WorkoutRepository>(relaxed = true)
        val coordinator = MultisportLapCoordinator()
        val deferredTasks = mutableListOf<Runnable>()
        val deferredExecutor = Executor { deferredTasks.add(it) }

        // 1. Phantom zero-duration lap MUST NOT consume the active RD accumulator
        val phantomIntent = Intent(BANALService.LAP_SUMMARY).apply {
            putExtra(BANALService.PREV_LAP_NR, 1)
            putExtra(BANALService.PREV_LAP_TIME_S, 0)
            putExtra(BANALService.PREV_LAP_DISTANCE_m, 0.0)
        }
        coordinator.onLapSummaryIntent(
            phantomIntent, 42L, 1_000_000L, 0, 0, 0.0, false, repo,
            { _, _, _, _ -> }, {}, null, deferredExecutor, null, { 42L },
            { session.consumeLapRunningDynamics() }
        )
        assertTrue(deferredTasks.isEmpty())

        // 2. Real Lap 1 summary captures RD synchronously BEFORE deferred executor runs
        val lap1Intent = Intent(BANALService.LAP_SUMMARY).apply {
            putExtra(BANALService.PREV_LAP_NR, 1)
            putExtra(BANALService.PREV_LAP_TIME_S, 60)
            putExtra(BANALService.PREV_LAP_DISTANCE_m, 180.0)
            putExtra(BANALService.PREV_LAP_SPEED_mps, 3.0)
        }
        coordinator.onLapSummaryIntent(
            lap1Intent, 42L, 1_060_000L, 60, 60, 180.0, false, repo,
            { _, _, _, _ -> }, {}, null, deferredExecutor, null, { 42L },
            { session.consumeLapRunningDynamics() }
        )
        // Lap 2 sample arrives BEFORE Lap 1's dbExecutor runnable executes -> must NOT contaminate Lap 1
        session.addLapRunningDynamicsSample(SensorType.VERTICAL_OSCILLATION, 9.6)
        session.addLapRunningDynamicsSample(SensorType.STEP_LENGTH, 1.20)
        deferredTasks.forEach(Runnable::run)

        verify(exactly = 1) {
            repo.saveLapWithRunningDynamics(
                42L, 1L, any(), 60, 180.0, 3.0, null, null,
                match {
                    Math.abs(it.avgVerticalOscillationCm!! - 8.4) < 1e-4 &&
                        Math.abs(it.avgStepLengthM!! - 1.05) < 1e-4
                }
            )
        }

        // 3. Final Lap 2 consumes strictly once (preserving Lap 2's 9.6 cm / 1.20 m)
        var consumeCalls = 0
        coordinator.saveFinalLap(
            repo, 42L, 2L, 60, 190.0, 3.16, { _, _, _, _, _ -> },
            { consumeCalls++; session.consumeLapRunningDynamics() }
        )
        assertEquals("saveFinalLap must invoke provider strictly once", 1, consumeCalls)
        verify(exactly = 1) {
            repo.saveLapWithRunningDynamics(
                42L, 2L, any(), 60, 190.0, 3.16, null, null,
                match {
                    Math.abs(it.avgVerticalOscillationCm!! - 9.6) < 1e-4 &&
                        Math.abs(it.avgStepLengthM!! - 1.20) < 1e-4
                }
            )
        }

        // Verify hardware column detector ignores att_fused
        assertTrue(ErtsRunningDynamicsRecomputer.isHardwareStepLengthColumn("STEP_LENGTH (Garmin Footpod)"))
        assertFalse(ErtsRunningDynamicsRecomputer.isHardwareStepLengthColumn("STEP_LENGTH_att_fused"))
        assertFalse(ErtsRunningDynamicsRecomputer.isHardwareStepLengthColumn("STEP_LENGTH (att_fused)"))
        assertFalse(ErtsRunningDynamicsRecomputer.isHardwareStepLengthColumn("STEP_LENGTH"))
    }

    @Test
    @Tst("TST-FIL-075.3")
    fun testBikeNonOverwrite_missingCanonicalColumns_avgCountAndErtsOffRefresh_tstFil075_3() = runBlocking {
        // 1. BIKE workout must NEVER overwrite canonical STEP_LENGTH
        val bikeId = seedMultiLapRunWorkout("bike_no_overwrite", BSportType.BIKE, includeHardwareStepLength = false)
        assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, bikeId))
        val bikeTable = WorkoutSamplesDatabaseManager.getTableName("bike_no_overwrite")
        samplesManager.database.query(bikeTable, arrayOf("STEP_LENGTH"), null, null, null, null, "_id ASC").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("BIKE canonical STEP_LENGTH must remain untouched", 0.70, c.getDouble(0), 1e-6)
        }

        // 2. RUN workout missing canonical STEP_LENGTH/VERTICAL_RATIO columns creates them via ERTS + writes AVG COUNT
        val baseNoCols = "run_missing_canonical_cols"
        val cv = ContentValues().apply {
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.FILE_BASE_NAME, baseNoCols)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_NAME, "NoCols Run")
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.B_SPORT, BSportType.RUN.name)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_ACTIVE_s, 12)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_TOTAL_s, 12)
        }
        val runId = summariesManager.database.insertOrThrow(WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE, null, cv)
        val tableNoCols = WorkoutSamplesDatabaseManager.getTableName(baseNoCols)
        samplesManager.database.execSQL(
            "CREATE TABLE $tableNoCols (_id INTEGER PRIMARY KEY AUTOINCREMENT, time TEXT, LATITUDE real, " +
                "LONGITUDE real, SPEED_mps real, PACE_spm real, DISTANCE_m real, DISTANCE_m_LAP real, " +
                "BEARING real, ACCURACY real, CADENCE real, VERTICAL_OSCILLATION real, LAP_NR int, " +
                "TIME_TOTAL int, TIME_ACTIVE int)"
        )
        val degPerM = 1.0 / 111_132.0
        for (i in 0 until 12) {
            samplesManager.database.insertOrThrow(tableNoCols, null, ContentValues().apply {
                put("time", String.format(Locale.US, "2026-12-04 11:00:%02d", i))
                put("LATITUDE", 48.0 + (i * 3.0) * degPerM)
                put("LONGITUDE", 9.0)
                put("SPEED_mps", 3.0)
                put("DISTANCE_m", i * 3.0)
                put("DISTANCE_m_LAP", i * 3.0)
                put("BEARING", 0.0)
                put("ACCURACY", 4.0)
                put("CADENCE", 90.0)
                put("VERTICAL_OSCILLATION", 8.1)
                put("LAP_NR", 1L)
                put("TIME_TOTAL", i)
                put("TIME_ACTIVE", i)
            })
        }
        lapsManager.saveLap(runId, 1L, "2026-12-04 11:00:00", 12, 36.0, 3.0, "L1", null)
        assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, runId))

        // Verify exact AVG COUNT persisted in ExtremumValues table
        summariesManager.database.query(
            WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE_EXTREMA_VALUES,
            arrayOf(WorkoutSummariesDatabaseManager.WorkoutSummaries.COUNT),
            "${WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_ID}=? AND " +
                "${WorkoutSummariesDatabaseManager.WorkoutSummaries.SENSOR_TYPE}=? AND " +
                "${WorkoutSummariesDatabaseManager.WorkoutSummaries.EXTREMA_TYPE}=?",
            arrayOf(runId.toString(), SensorType.STEP_LENGTH.name, ExtremaType.AVG.name),
            null, null, null
        ).use { c ->
            assertTrue("STEP_LENGTH AVG extrema row must exist", c.moveToFirst())
            assertTrue("STEP_LENGTH AVG COUNT must be >= 10", c.getInt(0) >= 10)
        }

        // 3. ERTS-off refreshLapRunningDynamicsFromSamples syncs Laps.db directly from WorkoutSamples.db
        val lapOnlyId = 950L
        lapsManager.saveLap(lapOnlyId, 1L, "2026-12-04 11:00:00", 12, 36.0, 3.0, "ERTS-Off", null)
        ErtsRunningDynamicsRecomputer.refreshLapRunningDynamicsFromSamples(context, lapOnlyId, baseNoCols)
        val synced = lapsManager.getLaps(lapOnlyId)
        assertEquals(1, synced.size)
        assertEquals(8.1, synced[0].avgVerticalOscillationCm!!, 1e-4)
        assertNotNull(synced[0].avgStepLengthM)
        assertNotNull(synced[0].avgVerticalRatioPct)
    }

    @Test
    @Tst("TST-FIL-075.3")
    fun testSaveFinalLapFallbackAndMultisportReset_preserveAbiAndPreventBleed_tstFil075_3() {
        val repo = mockk<WorkoutRepository>(relaxed = true)
        val coordinator = MultisportLapCoordinator()

        // Null RD must fall back cleanly to unnamed callback (preserving 8-arg saveLap ABI)
        var unnamedCalled = false
        coordinator.saveFinalLap(
            repo, 77L, 1L, 90, 270.0, 3.0,
            { _, _, _, _, _ -> unnamedCalled = true },
            { null }
        )
        assertTrue(unnamedCalled)
        verify(exactly = 0) {
            repo.saveLapWithRunningDynamics(any(), any(), any(), any(), any(), any(), any(), any(), any())
        }

        // LiveWorkoutSession reset clears pending samples so Leg 1 RD cannot bleed into Leg 2
        val session = LiveWorkoutSession(77L, setOf(SensorType.VERTICAL_OSCILLATION, SensorType.STEP_LENGTH))
        session.addLapRunningDynamicsSample(SensorType.VERTICAL_OSCILLATION, 8.5)
        session.addLapRunningDynamicsSample(SensorType.STEP_LENGTH, 1.0)
        session.resetLapRunningDynamics()
        assertNull("resetLapRunningDynamics must clear all accumulators", session.consumeLapRunningDynamics())
    }

    @Test
    @Tst("TST-FIL-075.3")
    fun testErtsSuppression_clearsStalePreErtsLapsDbOnSingleAndMultiLapRuns_tstFil075_3() = runBlocking {
        val degPerM = 1.0 / 111_132.0

        // 1. Single-lap walk/standstill where live GPS spikes wrote stale SL/VR (no VO/GCT): ERTS suppresses all -> Laps.db cleared
        val singleBase = "run_erts_single_suppress"
        val singleId = summariesManager.database.insertOrThrow(
            WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE, null,
            ContentValues().apply {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.FILE_BASE_NAME, singleBase)
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_NAME, "Single Suppressed")
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.B_SPORT, BSportType.RUN.name)
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_ACTIVE_s, 10)
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_TOTAL_s, 10)
            }
        )
        val singleTable = WorkoutSamplesDatabaseManager.getTableName(singleBase)
        samplesManager.database.execSQL(
            "CREATE TABLE $singleTable (_id INTEGER PRIMARY KEY AUTOINCREMENT, time TEXT, LATITUDE real, " +
                "LONGITUDE real, SPEED_mps real, PACE_spm real, DISTANCE_m real, DISTANCE_m_LAP real, " +
                "BEARING real, ACCURACY real, CADENCE real, STEP_LENGTH real, VERTICAL_RATIO real, " +
                "LAP_NR int, TIME_TOTAL int, TIME_ACTIVE int)"
        )
        for (i in 0 until 10) {
            samplesManager.database.insertOrThrow(singleTable, null, ContentValues().apply {
                put("time", String.format(Locale.US, "2026-12-04 13:00:%02d", i))
                put("LATITUDE", 48.0 + (i * 0.5) * degPerM) // slow 0.5 m/s < 1.0 m/s
                put("LONGITUDE", 9.0)
                put("SPEED_mps", 0.5)
                put("DISTANCE_m", i * 0.5)
                put("DISTANCE_m_LAP", i * 0.5)
                put("BEARING", 0.0)
                put("ACCURACY", 4.0)
                put("CADENCE", 55.0) // walking < 65 rpm
                put("STEP_LENGTH", 0.95) // stale pre-ERTS spike
                put("VERTICAL_RATIO", 9.2)
                put("LAP_NR", 1L)
                put("TIME_TOTAL", i)
                put("TIME_ACTIVE", i)
            })
        }
        lapsManager.saveLap(
            singleId, 1L, "2026-12-04 13:00:00", 10, 5.0, 0.5, "Walk Lap", null,
            LapRunningDynamics(null, null, null, 0.95, 9.2)
        )
        assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, singleId))
        val singleLaps = lapsManager.getLaps(singleId)
        assertEquals(1, singleLaps.size)
        assertNull("Stale single-lap SL must be cleared when ERTS suppresses all SL", singleLaps[0].avgStepLengthM)
        assertNull("Stale single-lap VR must be cleared when ERTS suppresses all VR", singleLaps[0].avgVerticalRatioPct)

        // 2. Multi-lap run: Lap 1 suppressed (walking, no VO/GCT) -> cleared; Lap 2 running -> updated; Lap 3 unmatched -> untouched
        val multiBase = "run_erts_multi_suppress"
        val multiId = summariesManager.database.insertOrThrow(
            WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE, null,
            ContentValues().apply {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.FILE_BASE_NAME, multiBase)
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_NAME, "Multi Suppressed")
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.B_SPORT, BSportType.RUN.name)
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_ACTIVE_s, 20)
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_TOTAL_s, 20)
            }
        )
        val multiTable = WorkoutSamplesDatabaseManager.getTableName(multiBase)
        samplesManager.database.execSQL(
            "CREATE TABLE $multiTable (_id INTEGER PRIMARY KEY AUTOINCREMENT, time TEXT, LATITUDE real, " +
                "LONGITUDE real, SPEED_mps real, PACE_spm real, DISTANCE_m real, DISTANCE_m_LAP real, " +
                "BEARING real, ACCURACY real, CADENCE real, STEP_LENGTH real, VERTICAL_RATIO real, " +
                "LAP_NR int, TIME_TOTAL int, TIME_ACTIVE int)"
        )
        var cumDist = 0.0
        for (i in 0 until 20) {
            val isLap1 = i < 10
            val spd = if (isLap1) 0.5 else 3.0
            if (i > 0) cumDist += spd
            samplesManager.database.insertOrThrow(multiTable, null, ContentValues().apply {
                put("time", String.format(Locale.US, "2026-12-04 14:00:%02d", i))
                put("LATITUDE", 48.0 + cumDist * degPerM)
                put("LONGITUDE", 9.0)
                put("SPEED_mps", spd)
                put("DISTANCE_m", cumDist)
                put("DISTANCE_m_LAP", if (isLap1) i * 0.5 else (i - 10) * 3.0)
                put("BEARING", 0.0)
                put("ACCURACY", 4.0)
                put("CADENCE", if (isLap1) 55.0 else 90.0)
                put("STEP_LENGTH", 0.72)
                put("VERTICAL_RATIO", 10.5)
                put("LAP_NR", if (isLap1) 1L else 2L)
                put("TIME_TOTAL", i)
                put("TIME_ACTIVE", i)
            })
        }
        lapsManager.saveLap(
            multiId, 1L, "2026-12-04 14:00:00", 10, 5.0, 0.5, "Suppressed Lap 1", null,
            LapRunningDynamics(null, null, null, 0.72, 10.5)
        )
        lapsManager.saveLap(
            multiId, 2L, "2026-12-04 14:00:10", 10, 30.0, 3.0, "Running Lap 2", null,
            LapRunningDynamics(null, null, null, 0.72, 10.5)
        )
        lapsManager.saveLap(
            multiId, 3L, "2026-12-04 14:00:20", 10, 30.0, 3.0, "Unmatched Lap 3", null,
            LapRunningDynamics(8.3, 240.0, 50.0, 1.11, 7.5)
        )
        assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, multiId))
        val multiLaps = lapsManager.getLaps(multiId)
        assertEquals(3, multiLaps.size)
        assertNull("Suppressed Lap 1 stale SL must be cleared to NULL", multiLaps[0].avgStepLengthM)
        assertNull("Suppressed Lap 1 stale VR must be cleared to NULL", multiLaps[0].avgVerticalRatioPct)
        assertNotNull("Running Lap 2 must retain ERTS-refreshed SL", multiLaps[1].avgStepLengthM)
        assertTrue("Running Lap 2 SL must reflect ~1.0 m", multiLaps[1].avgStepLengthM!! > 0.85)
        assertEquals("Unmatched Lap 3 must stay untouched", 1.11, multiLaps[2].avgStepLengthM!!, 1e-4)
    }

    @Test
    @Tst("TST-FIL-075.3")
    fun testErtsSteepUphillJoggingParity_emits1_0To1_19MpsAndSuppressesBelow1_0Mps_tstFil075_3() = runBlocking {
        val base = "run_erts_uphill_1_0_mps"
        val workoutId = summariesManager.database.insertOrThrow(
            WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE, null,
            ContentValues().apply {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.FILE_BASE_NAME, base)
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_NAME, "Steep Uphill Jog")
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.B_SPORT, BSportType.RUN.name)
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_ACTIVE_s, 24)
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_TOTAL_s, 24)
            }
        )
        val table = WorkoutSamplesDatabaseManager.getTableName(base)
        samplesManager.database.execSQL(
            "CREATE TABLE $table (_id INTEGER PRIMARY KEY AUTOINCREMENT, time TEXT, LATITUDE real, " +
                "LONGITUDE real, SPEED_mps real, PACE_spm real, DISTANCE_m real, DISTANCE_m_LAP real, " +
                "BEARING real, ACCURACY real, CADENCE real, VERTICAL_OSCILLATION real, " +
                "STEP_LENGTH real, VERTICAL_RATIO real, LAP_NR int, TIME_TOTAL int, TIME_ACTIVE int)"
        )

        // Lap 1 (rows 0..11): steep uphill jogging at 1.08 m/s @ 77.5 strides/min (155 spm) -> SL ~ 0.418 m
        // Lap 2 (rows 12..23): sub-threshold 0.90 m/s @ 66.0 strides/min (raw SL = 0.409 m >= 0.40 m, isolating MIN_SPEED_MPS)
        val degPerM = 1.0 / 111_132.0
        var cumDist = 0.0
        for (i in 0 until 24) {
            val isUphillLap = i < 12
            val spd = if (isUphillLap) 1.08 else 0.90
            if (i > 0) cumDist += spd
            samplesManager.database.insertOrThrow(table, null, ContentValues().apply {
                put("time", String.format(Locale.US, "2026-12-10 08:00:%02d", i))
                put("LATITUDE", 48.0 + cumDist * degPerM)
                put("LONGITUDE", 9.0)
                put("SPEED_mps", spd)
                put("DISTANCE_m", cumDist)
                put("DISTANCE_m_LAP", if (isUphillLap) i * 1.08 else (i - 12) * 0.90)
                put("BEARING", 0.0)
                put("ACCURACY", 4.0)
                put("CADENCE", if (isUphillLap) 77.5 else 66.0)
                put("VERTICAL_OSCILLATION", if (isUphillLap) 7.5 else 7.2)
                put("STEP_LENGTH", 0.80) // stale pre-ERTS seed
                put("VERTICAL_RATIO", 9.5)
                put("LAP_NR", if (isUphillLap) 1L else 2L)
                put("TIME_TOTAL", i)
                put("TIME_ACTIVE", i)
            })
        }
        lapsManager.saveLap(
            workoutId, 1L, "2026-12-10 08:00:00", 12, 12.96, 1.08, "Uphill Lap 1", null,
            LapRunningDynamics(7.5, null, null, null, null)
        )
        lapsManager.saveLap(
            workoutId, 2L, "2026-12-10 08:00:12", 12, 10.80, 0.90, "Slow Lap 2", null,
            LapRunningDynamics(7.2, null, null, 0.80, 9.5)
        )

        assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId))

        // Verify WorkoutSamples.db rows match live AttFusedStepLengthEstimator 1:1 on the ERTS-smoothed speeds
        val liveEstimator = AttFusedStepLengthEstimator()
        var lap1NonNull = 0
        var lap2NonNull = 0
        samplesManager.database.query(
            table, arrayOf("SPEED_mps", "CADENCE", "VERTICAL_OSCILLATION", "STEP_LENGTH", "VERTICAL_RATIO", "LAP_NR"),
            null, null, null, null, "_id ASC"
        ).use { c ->
            while (c.moveToNext()) {
                val smoothedSpeed = c.getDouble(0)
                val cad = c.getDouble(1)
                val vo = c.getDouble(2)
                val dbSl = if (!c.isNull(3)) c.getDouble(3) else null
                val dbVr = if (!c.isNull(4)) c.getDouble(4) else null
                val lapNr = c.getLong(5)
                val live = liveEstimator.evaluate(BSportType.RUN, false, smoothedSpeed, cad, vo)
                if (live.stepLengthM == null) {
                    assertNull("ERTS SL must match live suppression", dbSl)
                    assertNull("ERTS VR must match live suppression", dbVr)
                } else {
                    assertEquals("ERTS SL must match live estimator 1:1", live.stepLengthM, dbSl!!, 1e-6)
                    assertEquals("ERTS VR must match live estimator 1:1", live.verticalRatioPct!!, dbVr!!, 1e-6)
                }
                if (lapNr == 1L && dbSl != null) lap1NonNull++
                if (lapNr == 2L && dbSl != null) lap2NonNull++
            }
        }
        assertTrue("Steep uphill Lap 1 (~1.08 m/s) must populate STEP_LENGTH rows", lap1NonNull >= 8)
        assertEquals("Sub-1.0 m/s Lap 2 (~0.90 m/s) must emit zero STEP_LENGTH rows", 0, lap2NonNull)

        // Verify Laps.db reflects uphill Lap 1 SL/VR and clears stale SL/VR on sub-1.0 m/s Lap 2
        val laps = lapsManager.getLaps(workoutId)
        assertEquals(2, laps.size)
        val lap1Sl = requireNotNull(laps[0].avgStepLengthM)
        assertTrue("Uphill Lap 1 avgStepLengthM ($lap1Sl) must be in 0.40..0.46 m", lap1Sl in 0.40..0.46)
        assertNotNull("Uphill Lap 1 must derive avgVerticalRatioPct", laps[0].avgVerticalRatioPct)
        assertNull("Sub-1.0 m/s Lap 2 stale SL must be cleared to NULL", laps[1].avgStepLengthM)
        assertNull("Sub-1.0 m/s Lap 2 stale VR must be cleared to NULL", laps[1].avgVerticalRatioPct)
    }
}
