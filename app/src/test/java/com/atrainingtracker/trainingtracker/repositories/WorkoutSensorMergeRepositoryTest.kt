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

package com.atrainingtracker.trainingtracker.repositories

import android.app.Application
import android.content.ContentValues
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.migration.DatabaseConnectionManager
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.database.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSource
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.exporter.db.ExportStatusDatabaseManager
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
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

/**
 * Robolectric SQLite verification for [WorkoutSensorMergeRepository] single-pass aggregation,
 * deadlock-free transactional summary recomputation, missing-table/empty-projection guards,
 * unparseable timestamp rejection (`0L` bug), non-finite value filtering, and `clusterLock`
 * serialization (`REQ-STB-043.1`, `TST-STB-043.1`, `ATT-10143`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WorkoutSensorMergeRepositoryTest {

    private lateinit var app: Application
    private lateinit var summariesManager: WorkoutSummariesDatabaseManager
    private lateinit var samplesManager: WorkoutSamplesDatabaseManager

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        resetAll()
        summariesManager = WorkoutSummariesDatabaseManager.getInstance(app)
        samplesManager = WorkoutSamplesDatabaseManager.getInstance(app)
    }

    @After
    fun tearDown() {
        unmockkAll()
        resetAll()
    }

    private fun resetAll() {
        DatabaseConnectionManager.quiesceAllDatabases(app, closeConnections = true)
        listOf(
            "WorkoutSummaries.db",
            "WorkoutSamples.db",
            "WorkoutClusters.db",
            "ExportStatus.db",
            "StravaUpload.db"
        ).forEach { app.deleteDatabase(it) }
        WorkoutSensorMergeRepository.resetForTesting(null)
        WorkoutClusterEngine.resetForTesting(null)
        WorkoutClusterRepository.resetForTesting(null)
        WorkoutClusterDatabaseManager.resetForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        ExportStatusDatabaseManager.resetForTesting(null)
        StravaUploadDbHelper.resetForTesting(null)
    }

    private fun seedSummary(
        baseFileName: String,
        timeStart: String?,
        bSport: BSportType = BSportType.BIKE,
        totalDistanceM: Double = 1000.0,
        activeTimeS: Int = 200,
        finished: Int = 1,
        clusterId: Long = -1L
    ): Long {
        val cv = ContentValues().apply {
            put(WorkoutSummaries.FILE_BASE_NAME, baseFileName)
            put(WorkoutSummaries.WORKOUT_NAME, "Workout $baseFileName")
            if (timeStart != null) put(WorkoutSummaries.TIME_START, timeStart) else putNull(WorkoutSummaries.TIME_START)
            put(WorkoutSummaries.B_SPORT, bSport.name)
            put(WorkoutSummaries.SPORT_ID, 2L)
            put(WorkoutSummaries.DISTANCE_TOTAL_m, totalDistanceM)
            put(WorkoutSummaries.TIME_ACTIVE_s, activeTimeS)
            put(WorkoutSummaries.TIME_TOTAL_s, activeTimeS)
            put(WorkoutSummaries.FINISHED, finished)
            put(WorkoutSummaries.CLUSTER_ID, clusterId)
            put(WorkoutSummaries.GC_DATA, "T---------")
        }
        return summariesManager.database.insertOrThrow(WorkoutSummaries.TABLE, null, cv)
    }

    private fun seedSamplesTable(
        baseFileName: String,
        columns: List<SensorType>,
        rows: List<Map<SensorType, Double?>>
    ) {
        val db = samplesManager.database
        val table = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        val colDefs = columns.joinToString(", ") { "\"${it.name}\" real" }
        val suffix = if (colDefs.isNotEmpty()) ", $colDefs" else ""
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS $table (${WorkoutSamplesDbHelper.C_ID} integer primary key autoincrement, " +
                "${WorkoutSamplesDbHelper.TIME} text$suffix)"
        )
        rows.forEachIndexed { idx, row ->
            val cv = ContentValues().apply {
                put(WorkoutSamplesDbHelper.TIME, "2026-12-07 10:00:0$idx")
                row.forEach { (sensor, value) ->
                    if (value == null) putNull(sensor.name) else put(sensor.name, value)
                }
            }
            db.insertOrThrow(table, null, cv)
        }
    }

    @Test
    @Tst("TST-STB-043.1")
    fun recomputeMergedSummaries_singlePassExtremaDirectTxAccumulatedAndNonFiniteGuards() {
        val base = "merge_single_pass"
        val workoutId = seedSummary(base, "2026-12-07 10:00:00", totalDistanceM = 1000.0, activeTimeS = 200)
        seedSamplesTable(
            base,
            listOf(SensorType.HR, SensorType.POWER, SensorType.SPEED_mps, SensorType.ALTITUDE),
            listOf(
                mapOf(SensorType.HR to 120.0, SensorType.POWER to 200.0, SensorType.SPEED_mps to 4.0, SensorType.ALTITUDE to 300.0),
                mapOf(SensorType.HR to 160.0, SensorType.POWER to 300.0, SensorType.SPEED_mps to 8.0, SensorType.ALTITUDE to 350.0)
            )
        )

        val summariesSpy = spyk(summariesManager)
        val samplesSpy = spyk(samplesManager)
        val repo = WorkoutSensorMergeRepository.createForTesting(
            appContext = app,
            summariesManagerProvider = { summariesSpy },
            samplesManagerProvider = { samplesSpy }
        )

        val target = MatchedWorkoutTarget(
            workoutId = workoutId,
            fileBaseName = base,
            workoutName = "Ride",
            timeStart = "2026-12-07 10:00:00",
            sportId = 2L,
            bSportType = BSportType.BIKE,
            gcData = "T---------",
            clusterId = -1L,
            totalDistanceM = 1000.0,
            activeTimeS = 200,
            source = WorkoutSource.TRACKED,
            finished = true,
            hasExistingMapPolyline = false
        )
        val merged = setOf(SensorType.HR, SensorType.POWER, SensorType.SPEED_mps, SensorType.ALTITUDE)
        val streams = PersistedMergedStreams(
            points = listOf(LatLng(48.77, 9.18), LatLng(48.78, 9.19)),
            altitudes = listOf(300.0, 350.0),
            distances = emptyList(),
            startAltitude = 300.0,
            minAltPos = LatLng(48.77, 9.18),
            maxAltPos = LatLng(48.78, 9.19)
        )

        repo.recomputeMergedSummaries(
            target = target,
            mergedSensors = merged,
            persistedStreams = streams,
            gpsAdded = true,
            altitudeAdded = true,
            distanceAdded = false,
            apex = LatLng(48.78, 9.19),
            maxDisp = Double.NaN
        )

        // Zero legacy 72-scan calcExtremaValue calls AND zero synchronized saveAccumulatedSensorTypes calls
        verify(exactly = 0) { samplesSpy.calcExtremaValue(any(), any(), any(), any()) }
        verify(exactly = 0) { summariesSpy.saveAccumulatedSensorTypes(any(), any()) }
        verify(exactly = 0) { summariesSpy.saveAccumulatedSensorTypes(any(), any(), any()) }

        assertEquals(120.0, summariesManager.getExtremaValue(workoutId, SensorType.HR, ExtremaType.MIN)!!, 1e-6)
        assertEquals(160.0, summariesManager.getExtremaValue(workoutId, SensorType.HR, ExtremaType.MAX)!!, 1e-6)
        assertEquals(140.0, summariesManager.getExtremaValue(workoutId, SensorType.HR, ExtremaType.AVG)!!, 1e-6)
        assertEquals(250.0, summariesManager.getExtremaValue(workoutId, SensorType.POWER, ExtremaType.AVG)!!, 1e-6)
        // SPEED_mps AVG uses distance / activeTimeS = 1000 / 200 = 5.0 (NOT sample avg 6.0)
        assertEquals(4.0, summariesManager.getExtremaValue(workoutId, SensorType.SPEED_mps, ExtremaType.MIN)!!, 1e-6)
        assertEquals(8.0, summariesManager.getExtremaValue(workoutId, SensorType.SPEED_mps, ExtremaType.MAX)!!, 1e-6)
        assertEquals(5.0, summariesManager.getExtremaValue(workoutId, SensorType.SPEED_mps, ExtremaType.AVG)!!, 1e-6)
        // PACE_spm derived directly from SPEED_mps = 1.0 / speed
        assertEquals(0.25, summariesManager.getExtremaValue(workoutId, SensorType.PACE_spm, ExtremaType.MIN)!!, 1e-6)
        assertEquals(0.125, summariesManager.getExtremaValue(workoutId, SensorType.PACE_spm, ExtremaType.MAX)!!, 1e-6)
        assertEquals(0.2, summariesManager.getExtremaValue(workoutId, SensorType.PACE_spm, ExtremaType.AVG)!!, 1e-6)
        // Non-finite maxDisp skipped
        assertNull(summariesManager.getExtremaValue(workoutId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX))

        // AccumulatedSensors written directly on txDb
        val savedSensors = summariesManager.getAccumulatedSensorTypes(workoutId)
        assertTrue(savedSensors.containsAll(merged))
    }

    @Test
    @Tst("TST-STB-043.1")
    fun recomputeMergedSummaries_missingTableAndEmptyProjectionGuardStillComputesSpeedAndPaceAvg() {
        val missingBase = "no_samples_table"
        val workoutId1 = seedSummary(missingBase, "2026-12-07 11:00:00", totalDistanceM = 1200.0, activeTimeS = 300)
        val emptyProjBase = "empty_projection_table"
        val workoutId2 = seedSummary(emptyProjBase, "2026-12-07 12:00:00", totalDistanceM = 800.0, activeTimeS = 200)
        seedSamplesTable(emptyProjBase, emptyList(), listOf(emptyMap()))

        val repo = WorkoutSensorMergeRepository.getInstance(app)
        val emptyStreams = PersistedMergedStreams(emptyList(), emptyList(), emptyList(), null, null, null)

        repo.recomputeMergedSummaries(
            target = MatchedWorkoutTarget(
                workoutId1, missingBase, "W1", "2026-12-07 11:00:00", 2L, BSportType.BIKE,
                "T---------", -1L, 1200.0, 300, WorkoutSource.TRACKED, true, false
            ),
            mergedSensors = setOf(SensorType.SPEED_mps, SensorType.HR),
            persistedStreams = emptyStreams,
            gpsAdded = false,
            altitudeAdded = false,
            distanceAdded = false,
            apex = null,
            maxDisp = null
        )
        assertEquals(4.0, summariesManager.getExtremaValue(workoutId1, SensorType.SPEED_mps, ExtremaType.AVG)!!, 1e-6)
        assertEquals(0.25, summariesManager.getExtremaValue(workoutId1, SensorType.PACE_spm, ExtremaType.AVG)!!, 1e-6)

        repo.recomputeMergedSummaries(
            target = MatchedWorkoutTarget(
                workoutId2, emptyProjBase, "W2", "2026-12-07 12:00:00", 2L, BSportType.BIKE,
                "T---------", -1L, 800.0, 200, WorkoutSource.TRACKED, true, false
            ),
            mergedSensors = setOf(SensorType.SPEED_mps, SensorType.POWER),
            persistedStreams = emptyStreams,
            gpsAdded = false,
            altitudeAdded = false,
            distanceAdded = false,
            apex = null,
            maxDisp = null
        )
        assertEquals(4.0, summariesManager.getExtremaValue(workoutId2, SensorType.SPEED_mps, ExtremaType.AVG)!!, 1e-6)
        assertEquals(0.25, summariesManager.getExtremaValue(workoutId2, SensorType.PACE_spm, ExtremaType.AVG)!!, 1e-6)
    }

    @Test
    @Tst("TST-STB-043.1")
    fun recomputeMergedSummaries_rollsBackSummaryUpdatesAtomicallyOnFailure() {
        val base = "rollback_atomic_test"
        val workoutId = seedSummary(base, "2026-12-07 13:00:00", totalDistanceM = 1000.0, activeTimeS = 200)
        seedSamplesTable(base, listOf(SensorType.HR), listOf(mapOf(SensorType.HR to 150.0)))

        // Trigger forces SQLite ABORT on AccumulatedSensors insert inside the single transaction
        summariesManager.database.execSQL(
            "CREATE TRIGGER fail_acc_insert BEFORE INSERT ON ${WorkoutSummaries.TABLE_ACCUMULATED_SENSORS} " +
                "BEGIN SELECT RAISE(ABORT, 'simulated failure'); END;"
        )

        val repo = WorkoutSensorMergeRepository.getInstance(app)
        var threw = false
        try {
            repo.recomputeMergedSummaries(
                target = MatchedWorkoutTarget(
                    workoutId, base, "Rollback", "2026-12-07 13:00:00", 2L, BSportType.BIKE,
                    "T---------", -1L, 1000.0, 200, WorkoutSource.TRACKED, true, false
                ),
                mergedSensors = setOf(SensorType.HR),
                persistedStreams = PersistedMergedStreams(emptyList(), emptyList(), emptyList(), null, null, null),
                gpsAdded = false,
                altitudeAdded = false,
                distanceAdded = false,
                apex = null,
                maxDisp = null
            )
        } catch (_: Exception) {
            threw = true
        }
        assertTrue("Transaction failure should propagate", threw)

        // Both GC_DATA and EXTREMA_VALUES must have rolled back cleanly
        val gcData = summariesManager.database.query(
            WorkoutSummaries.TABLE,
            arrayOf(WorkoutSummaries.GC_DATA),
            "${WorkoutSummaries.C_ID}=?",
            arrayOf(workoutId.toString()),
            null, null, null
        ).use { c -> if (c.moveToFirst()) c.getString(0) else null }
        assertEquals("T---------", gcData)
        assertNull(summariesManager.getExtremaValue(workoutId, SensorType.HR, ExtremaType.MAX))
    }

    @Test
    @Tst("TST-STB-043.1")
    fun findMatchingWorkout_unparseableTimestampsNeverScoreZeroOrBeatValidMatch() {
        // Corrupt timestamp row inserted first (smaller _id) alongside valid +45s candidate
        seedSummary("corrupt_row", "not-a-timestamp", bSport = BSportType.BIKE)
        val validId = seedSummary("valid_row", "2026-12-07 10:00:45", bSport = BSportType.BIKE)

        val repo = WorkoutSensorMergeRepository.getInstance(app)
        val matched = repo.findMatchingWorkout("incoming_new", "2026-12-07 10:00:00", BSportType.BIKE)
        assertNotNull(matched)
        assertEquals(validId, matched!!.workoutId)

        // Unparseable target timestamp must return null in window search (never 0L false match)
        val unparseableTarget = repo.findMatchingWorkout("incoming_other", "completely-invalid-date", BSportType.BIKE)
        assertNull(unparseableTarget)
    }

    @Test
    @Tst("TST-STB-043.1")
    fun applyMergedSamplesAtomically_bindsNullForNonFiniteDoubles() {
        val base = "non_finite_bind"
        seedSamplesTable(base, listOf(SensorType.POWER), listOf(mapOf(SensorType.POWER to null), mapOf(SensorType.POWER to null)))

        val repo = WorkoutSensorMergeRepository.getInstance(app)
        val updated = repo.applyMergedSamplesAtomically(
            baseFileName = base,
            sensorsToWrite = listOf(SensorType.POWER),
            columnsToAdd = emptyList(),
            rowUpdates = listOf(
                MergedRowUpdate(1L, mapOf(SensorType.POWER to Double.NaN)),
                MergedRowUpdate(2L, mapOf(SensorType.POWER to Double.POSITIVE_INFINITY))
            )
        )
        assertEquals(2, updated)

        val table = WorkoutSamplesDatabaseManager.getTableName(base)
        samplesManager.database.rawQuery("SELECT \"${SensorType.POWER.name}\" FROM $table ORDER BY _id ASC", null).use { c ->
            assertTrue(c.moveToNext())
            assertTrue("NaN must be stored as SQL NULL", c.isNull(0))
            assertTrue(c.moveToNext())
            assertTrue("Infinity must be stored as SQL NULL", c.isNull(0))
        }
    }

    @Test
    @Tst("TST-STB-043.1")
    fun assignClusterPreservingMetadata_serializesOnClusterLockAndSkipsMissingCluster() {
        val workoutId = seedSummary("cluster_sync", "2026-12-07 14:00:00")
        val clusterDb = WorkoutClusterDatabaseManager.getInstance(app)
        val clusterId = clusterDb.insertCluster(
            WorkoutCluster(
                name = "Test Loop",
                probableSportId = 2L,
                startLat = 48.77, startLng = 9.18,
                endLat = 48.77, endLng = 9.18,
                maxDispLat = 48.80, maxDispLng = 9.20,
                refDistance = 10000.0,
                hitCount = 1
            )
        )

        val customLock = Any()
        var lockHeldDuringSummaryAccess = false
        val summariesSpy = spyk(summariesManager) {
            every { database } answers {
                if (Thread.holdsLock(customLock)) lockHeldDuringSummaryAccess = true
                callOriginal()
            }
        }
        val repo = WorkoutSensorMergeRepository.createForTesting(
            appContext = app,
            summariesManagerProvider = { summariesSpy },
            samplesManagerProvider = { samplesManager },
            clusterLockProvider = { customLock }
        )

        // Missing cluster must NOT mutate WorkoutSummaries.CLUSTER_ID
        repo.assignClusterPreservingMetadata(workoutId, 999_999L, "encoded_poly")
        val afterMissing = summariesManager.database.query(
            WorkoutSummaries.TABLE, arrayOf(WorkoutSummaries.CLUSTER_ID),
            "${WorkoutSummaries.C_ID}=?", arrayOf(workoutId.toString()), null, null, null
        ).use { c -> if (c.moveToFirst()) c.getLong(0) else -1L }
        assertEquals(-1L, afterMissing)
        assertFalse(lockHeldDuringSummaryAccess)

        // Valid cluster mutates under clusterLock and updates hitCount & previewPaths
        repo.assignClusterPreservingMetadata(workoutId, clusterId, "encoded_poly")
        assertTrue("clusterLock must be held during summary/cluster mutation", lockHeldDuringSummaryAccess)
        val updatedCluster = WorkoutClusterRepository.getInstance(app).getClusterByIdSync(clusterId)
        assertNotNull(updatedCluster)
        assertEquals(1, updatedCluster!!.hitCount)
        assertTrue(updatedCluster.previewPaths.contains("encoded_poly"))
    }
}
