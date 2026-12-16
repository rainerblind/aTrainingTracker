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
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper
import com.atrainingtracker.trainingtracker.domain.pauses.PauseDetectionSample
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseSource
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseType
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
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

/**
 * Tests for [WorkoutPauseRepository] verifying explicit-over-retroactive precedence,
 * historical/imported sample-gap fallback, and strict repository encapsulation (`TST-WKO-042.3`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WorkoutPauseRepositoryTest {

    private lateinit var context: Context
    private lateinit var store: WorkoutPauseStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        context.deleteDatabase(WorkoutSamplesDbHelper.DB_NAME)
        context.deleteDatabase(WorkoutSummariesDbHelper.DB_NAME)
        store = WorkoutPauseStore { WorkoutSummariesDatabaseManager.getInstance(context) }
    }

    @After
    fun tearDown() {
        WorkoutPauseRepository.setInstanceForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        context.deleteDatabase(WorkoutSamplesDbHelper.DB_NAME)
        context.deleteDatabase(WorkoutSummariesDbHelper.DB_NAME)
    }

    @Test
    fun testGetPausesForWorkout_prefersExplicitPersistedPausesOverSamples_TST_WKO_042_3() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val pauseId = store.insertOpenPause(5L, WorkoutPauseType.AUTO, 10_000L, 48.77, 9.18, 420.0)
        store.closePause(pauseId, 10_000L, 55_000L)

        var sampleLoaderCalled = false
        val repo = WorkoutPauseRepository(
            store = store,
            sampleLoader = {
                sampleLoaderCalled = true
                emptyList()
            },
            ioDispatcher = dispatcher
        )

        val result = repo.getPausesForWorkout(5L)

        assertFalse("Sample loader must be skipped when explicit pauses exist", sampleLoaderCalled)
        assertEquals(WorkoutPauseSource.EXPLICIT, result.source)
        assertEquals(1, result.pauses.size)
        assertEquals(WorkoutPauseType.AUTO, result.pauses[0].pauseType)
        assertEquals(45L, result.pauses[0].durationSec)
    }

    @Test
    fun testGetPausesForWorkout_fallsBackToRetroactiveSamplesWhenNoExplicitRows_TST_WKO_042_3() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val baseMs = 1_700_000_000_000L
        val repo = WorkoutPauseRepository(
            store = store,
            sampleLoader = {
                listOf(
                    PauseDetectionSample(baseMs, 0L, 0L, 48.77, 9.18, 100.0),
                    PauseDetectionSample(baseMs + 31_000L, 31L, 1L, 48.771, 9.181, 105.0)
                )
            },
            ioDispatcher = dispatcher
        )

        val result = repo.getPausesForWorkout(99L)

        assertEquals(WorkoutPauseSource.RETROACTIVE_SAMPLES, result.source)
        assertEquals(1, result.pauses.size)
        assertEquals(WorkoutPauseType.UNKNOWN, result.pauses[0].pauseType)
        assertEquals(30L, result.pauses[0].durationSec)
        assertEquals(1, result.mappablePauses.size)
    }

    @Test
    @Tst("TST-WKO-045.1")
    fun testGetPausesForWorkout_sparseGpxFallbackSuppresses7To9sIntervalsAndKeepsWaterBreak_TST_WKO_045_1() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val baseMs = 1_345_304_400_000L
        val samples = mutableListOf<PauseDetectionSample>()
        var elapsedSec = 0L
        var distM = 0.0
        samples.add(PauseDetectionSample(baseMs, null, null, 50.5200, 6.2300, 0.0))
        for (dt in listOf(7L, 8L, 9L, 7L, 8L)) {
            elapsedSec += dt
            distM += dt * 3.0
            samples.add(
                PauseDetectionSample(
                    wallTimestampMs = baseMs + elapsedSec * 1_000L,
                    timeTotalSec = null,
                    timeActiveSec = null,
                    latitude = 50.5200 + distM / 111_111.0,
                    longitude = 6.2300,
                    distanceM = distM
                )
            )
        }
        // Genuine 120 s stationary water break
        elapsedSec += 120L
        samples.add(
            PauseDetectionSample(
                wallTimestampMs = baseMs + elapsedSec * 1_000L,
                timeTotalSec = null,
                timeActiveSec = null,
                latitude = 50.5200 + distM / 111_111.0,
                longitude = 6.2300,
                distanceM = distM + 2.0
            )
        )
        for (dt in listOf(8L, 9L, 7L)) {
            elapsedSec += dt
            distM += dt * 3.0
            samples.add(
                PauseDetectionSample(
                    wallTimestampMs = baseMs + elapsedSec * 1_000L,
                    timeTotalSec = null,
                    timeActiveSec = null,
                    latitude = 50.5200 + distM / 111_111.0,
                    longitude = 6.2300,
                    distanceM = distM + 2.0
                )
            )
        }

        val repo = WorkoutPauseRepository(
            store = store,
            sampleLoader = { samples },
            ioDispatcher = dispatcher
        )
        val result = repo.getPausesForWorkout(404L)

        assertEquals(WorkoutPauseSource.RETROACTIVE_SAMPLES, result.source)
        assertEquals(1, result.pauses.size)
        assertEquals(120L, result.pauses[0].durationSec)
    }

    @Test
    fun testRepositoryEncapsulation_noPublicDatabaseManagerOrCursorGetters_TST_WKO_042_3() {
        val publicMethods = WorkoutPauseRepository::class.java.methods
        for (method in publicMethods) {
            assertFalse(
                "Repository must not expose SQLiteDatabase: ${method.name}",
                SQLiteDatabase::class.java.isAssignableFrom(method.returnType)
            )
            assertFalse(
                "Repository must not expose Cursor: ${method.name}",
                Cursor::class.java.isAssignableFrom(method.returnType)
            )
            assertFalse(
                "Repository must not expose *DatabaseManager: ${method.name}",
                method.returnType.simpleName.endsWith("DatabaseManager")
            )
        }
        assertTrue(publicMethods.any { it.name == "getPausesForWorkout" })
    }

    @Test
    @Tst("TST-STB-042.3")
    fun testLoadSamplesForWorkout_projectsStrictlySixColumnsAndFiltersNonFiniteValues_TST_STB_042_3() = runTest {
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
        val baseFileName = "2026_12_07_retro_proj"
        val workoutId = summariesMgr.database.insert(
            WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.FILE_BASE_NAME, baseFileName)
                put(WorkoutSummaries.FINISHED, 1)
            }
        )
        assertTrue(workoutId > 0L)

        // Create a wide samples table (12+ columns) and verify projection + Inf filtering end-to-end
        val samplesMgr = WorkoutSamplesDatabaseManager.getInstance(context)
        samplesMgr.createNewTable(
            baseFileName,
            listOf(
                SensorType.TIME_TOTAL,
                SensorType.TIME_ACTIVE,
                SensorType.LATITUDE,
                SensorType.LONGITUDE,
                SensorType.DISTANCE_m,
                SensorType.ALTITUDE,
                SensorType.SPEED_mps,
                SensorType.HR,
                SensorType.POWER,
                SensorType.CADENCE,
                SensorType.CALORIES,
                SensorType.LAP_NR
            )
        )
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesMgr.database.execSQL(
            "INSERT INTO $tableName (${WorkoutSamplesDbHelper.TIME}, ${SensorType.TIME_TOTAL.name}, " +
                "${SensorType.TIME_ACTIVE.name}, ${SensorType.LATITUDE.name}, ${SensorType.LONGITUDE.name}, " +
                "${SensorType.DISTANCE_m.name}, ${SensorType.POWER.name}) VALUES " +
                "('2026-12-07 10:00:00', 0, 0, 48.10, 11.50, 9e999, 220.0), " +
                "('2026-12-07 10:00:31', 31, 1, 9e999, -9e999, -9e999, 230.0)"
        )

        val prodResult = WorkoutPauseRepository.getInstance(context).getPausesForWorkout(workoutId)
        assertEquals(WorkoutPauseSource.RETROACTIVE_SAMPLES, prodResult.source)
        assertEquals(1, prodResult.pauses.size)
        assertEquals(30L, prodResult.pauses[0].durationSec)
        assertNull("Non-finite Infinity distanceM must be sanitized to null", prodResult.pauses[0].distanceM)

        // Verify indoor table lacking LATITUDE/LONGITUDE/DISTANCE_m projects strictly existing subset without SQLiteException
        val indoorBase = "2026_12_07_indoor_proj"
        val indoorId = summariesMgr.database.insert(
            WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.FILE_BASE_NAME, indoorBase)
                put(WorkoutSummaries.FINISHED, 1)
            }
        )
        samplesMgr.createNewTable(indoorBase, listOf(SensorType.TIME_TOTAL, SensorType.TIME_ACTIVE, SensorType.POWER))
        val indoorTable = WorkoutSamplesDatabaseManager.getTableName(indoorBase)
        samplesMgr.database.execSQL(
            "INSERT INTO $indoorTable (${WorkoutSamplesDbHelper.TIME}, ${SensorType.TIME_TOTAL.name}, " +
                "${SensorType.TIME_ACTIVE.name}, ${SensorType.POWER.name}) VALUES " +
                "('2026-12-07 11:00:00', 0, 0, 200.0), ('2026-12-07 11:00:40', 40, 1, 210.0)"
        )
        val indoorResult = WorkoutPauseRepository.getInstance(context).getPausesForWorkout(indoorId)
        assertEquals(WorkoutPauseSource.RETROACTIVE_SAMPLES, indoorResult.source)
        assertEquals(1, indoorResult.pauses.size)
        assertEquals(39L, indoorResult.pauses[0].durationSec)
        assertNull(indoorResult.pauses[0].latitude)
        assertNull(indoorResult.pauses[0].distanceM)

        // Verify exact 6-column projection (not SELECT *) and NaN sanitization via mocked SQLiteDatabase
        val mockSummaries = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)
        val mockSamplesMgr = mockk<WorkoutSamplesDatabaseManager>(relaxed = true)
        val mockDb = mockk<SQLiteDatabase>(relaxed = true)
        every { mockSummaries.getBaseFileName(77L) } returns baseFileName
        every { mockSamplesMgr.existsTable(baseFileName) } returns true
        every { mockSamplesMgr.database } returns mockDb
        every { mockDb.isOpen } returns true

        val pragmaCursor = MatrixCursor(arrayOf("cid", "name", "type", "notnull", "dflt_value", "pk")).apply {
            addRow(arrayOf<Any?>(0, WorkoutSamplesDbHelper.TIME, "DATETIME", 0, null, 0))
            addRow(arrayOf<Any?>(1, SensorType.TIME_TOTAL.name, "int", 0, null, 0))
            addRow(arrayOf<Any?>(2, SensorType.TIME_ACTIVE.name, "int", 0, null, 0))
            addRow(arrayOf<Any?>(3, SensorType.LATITUDE.name, "real", 0, null, 0))
            addRow(arrayOf<Any?>(4, SensorType.LONGITUDE.name, "real", 0, null, 0))
            addRow(arrayOf<Any?>(5, SensorType.DISTANCE_m.name, "real", 0, null, 0))
            addRow(arrayOf<Any?>(6, SensorType.POWER.name, "real", 0, null, 0))
            addRow(arrayOf<Any?>(7, SensorType.HR.name, "real", 0, null, 0))
        }
        every { mockDb.rawQuery("PRAGMA table_info($tableName)", null) } returns pragmaCursor

        val projectionSlot = slot<Array<String>>()
        val sampleCursor = MatrixCursor(
            arrayOf(
                WorkoutSamplesDbHelper.TIME,
                SensorType.TIME_TOTAL.name,
                SensorType.TIME_ACTIVE.name,
                SensorType.LATITUDE.name,
                SensorType.LONGITUDE.name,
                SensorType.DISTANCE_m.name
            )
        ).apply {
            addRow(arrayOf<Any?>("2026-12-07 10:00:00", 0L, 0L, 48.10, 11.50, 100.0))
            addRow(arrayOf<Any?>("2026-12-07 10:00:31", 31L, 1L, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY))
        }
        every {
            mockDb.query(eq(tableName), capture(projectionSlot), isNull(), isNull(), isNull(), isNull(), any())
        } returns sampleCursor

        val loadMethod = WorkoutPauseRepository.Companion::class.java.getDeclaredMethod(
            "loadSamplesForWorkout",
            Context::class.java,
            Long::class.javaPrimitiveType
        )
        loadMethod.isAccessible = true

        WorkoutSummariesDatabaseManager.setInstanceForTesting(mockSummaries)
        WorkoutSamplesDatabaseManager.resetForTesting(mockSamplesMgr)
        @Suppress("UNCHECKED_CAST")
        val loadedSamples = loadMethod.invoke(WorkoutPauseRepository.Companion, context, 77L) as List<PauseDetectionSample>
        assertEquals(
            listOf(
                WorkoutSamplesDbHelper.TIME,
                SensorType.TIME_TOTAL.name,
                SensorType.TIME_ACTIVE.name,
                SensorType.LATITUDE.name,
                SensorType.LONGITUDE.name,
                SensorType.DISTANCE_m.name
            ),
            projectionSlot.captured.toList()
        )
        assertEquals(2, loadedSamples.size)
        assertNull("NaN latitude must map to null", loadedSamples[1].latitude)
        assertNull("Infinity longitude must map to null", loadedSamples[1].longitude)
        assertNull("-Infinity distanceM must map to null", loadedSamples[1].distanceM)
    }

    @Test
    @Tst("TST-STB-042.4")
    fun testClosePause_computesDurationFromPersistedStartTimeMsAndGuardsNonNegative_TST_STB_042_4() {
        val id1 = store.insertOpenPause(11L, WorkoutPauseType.AUTO, 10_000L, 48.77, 9.18, 420.0)
        assertTrue(id1 > 0L)

        // Caller supplies completely wrong startTimeMs (999_999L); duration MUST still use persisted 10_000L -> 45s
        assertTrue(store.closePause(id1, 999_999L, 55_000L))
        // Closing an already-closed pause or invalid ID must return false
        assertFalse(store.closePause(id1, 10_000L, 60_000L))
        assertFalse(store.closePause(-1L, 0L, 10_000L))

        val id2 = store.insertOpenPause(12L, WorkoutPauseType.MANUAL, 5_000L, 48.77, 9.18, 100.0)
        // Caller supplies negative startTimeMs (-5_000L); duration MUST use persisted 5_000L -> 15s
        assertTrue(store.closePause(id2, -5_000L, 20_000L))

        // Corrupt negative persisted START_TIME_MS (-5_000L) is guarded >= 0 -> duration = (10_000 - 0)/1000 = 10s
        val id3 = store.insertOpenPause(13L, WorkoutPauseType.AUTO, -5_000L, 48.77, 9.18, 100.0)
        assertTrue(store.closePause(id3, 10_000L))

        val rows11 = store.getClosedPausesForWorkout(11L)
        assertEquals(1, rows11.size)
        assertEquals(45L, rows11[0].durationSec)
        assertEquals(55_000L, rows11[0].endTimeMs)

        val rows12 = store.getClosedPausesForWorkout(12L)
        assertEquals(1, rows12.size)
        assertEquals(15L, rows12[0].durationSec)

        val rows13 = store.getClosedPausesForWorkout(13L)
        assertEquals(1, rows13.size)
        assertEquals(10L, rows13[0].durationSec)
    }
}
