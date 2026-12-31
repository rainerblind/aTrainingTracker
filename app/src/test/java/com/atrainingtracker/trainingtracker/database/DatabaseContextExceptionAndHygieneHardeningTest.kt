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
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.atrainingtracker.trainingtracker.database

import com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager.SportTypeDbHelper
import com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteConnectionConfig
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager.KnownLocationsDbHelper
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager.LapsDbHelper
import com.atrainingtracker.trainingtracker.database.TrackingViewsDatabaseManager.TrackingViewsDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper
import com.atrainingtracker.trainingtracker.database.hrv.HrvPostWorkoutRecomputer
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrRepository
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.StravaActivityPhoto
import com.atrainingtracker.trainingtracker.repositories.WorkoutDataMapper
import com.atrainingtracker.trainingtracker.ui.aftermath.readCursorSnapshot
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okhttp3.Call
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Field
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Verification suite for ATT-10978 (`REQ-STB-061.1`–`.3`, `TST-STB-061.1`–`.3`):
 * - Application-context normalization across `database/` `SQLiteOpenHelper` constructors/managers,
 *   `FootPodPostWorkoutCalibrator`, `ErtsFootPodOdometryHelper`, and fail-fast `WorkoutClusterRepository` scope guard.
 * - `CancellationException` and JVM `Error` propagation across `WorkoutPhotoManager.importStravaPhotos`
 *   and `database/` catch handlers, plus `boolean` status surfacing on `LapsDatabaseManager.saveLap`.
 * - Dead-code removal (`sanitizeCorruptedAltitudeWorkouts`, `vacuumIfFragmented`), transactional
 *   `createNewTable` `DROP`+`CREATE` with rollback-safe column cache, `MAX_TABLE_NAME_LENGTH == 64`,
 *   and explicit column projections on `getCursorForAllWorkouts*`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DatabaseContextExceptionAndHygieneHardeningTest {

    private lateinit var appContext: Application
    private val createdScopes = mutableListOf<CoroutineScope>()

    private class ActivityLikeContextWrapper(base: Context) : ContextWrapper(base) {
        override fun getApplicationContext(): Context = baseContext.applicationContext
    }

    private class NullAppContextWrapper(base: Context) : ContextWrapper(base) {
        override fun getApplicationContext(): Context? = null
    }

    @Before
    fun setUp() {
        appContext = ApplicationProvider.getApplicationContext()
        resetSingletons()
    }

    @After
    fun tearDown() {
        createdScopes.forEach { it.cancel() }
        createdScopes.clear()
        resetSingletons()
    }

    private fun resetSingletons() {
        WorkoutClusterRepository.resetForTesting(null)
        WorkoutClusterDatabaseManager.resetForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        LapsDatabaseManager.resetForTesting(null)
        KnownLocationsDatabaseManager.resetHealingDispatchedForTesting()
        TrackingViewsDatabaseManager.resetForTesting()
        EquipmentDbHelper.resetForTesting(null)
        ActiveDevicesDbHelper.resetForTesting(null)
        DevicesDatabaseManager.resetForTesting()
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(null)
        WorkoutRrRepository.resetForTesting(null)
        RoutesDatabaseManager.resetForTesting(null)
        ElevationCacheDatabaseManager.resetForTesting(null)
        AthleteMetricsDatabaseManager.resetForTesting(null)
        SportTypeDatabaseManager.resetForTesting(null)
        SportTypeEquipmentLinkManager.resetForTesting()
        ClimbsDatabaseManager.resetForTesting(null)
    }

    private fun readField(target: Any, fieldName: String): Any? {
        var clazz: Class<*>? = target.javaClass
        while (clazz != null) {
            try {
                val field: Field = clazz.getDeclaredField(fieldName)
                field.isAccessible = true
                return field.get(target)
            } catch (_: NoSuchFieldException) {
                clazz = clazz.superclass
            }
        }
        fail("Field '$fieldName' not found on ${target.javaClass.name}")
        return null
    }

    // -------------------------------------------------------------------------
    // TST-STB-061.1: Application-Context Normalization & Scope Contract
    // -------------------------------------------------------------------------

    @Test
    @Tst("TST-STB-061.1")
    fun sqliteOpenHelpers_normalizeActivityContextToApplicationContextAndHandleNullFallback() {
        val activityWrapper = ActivityLikeContextWrapper(appContext)
        val nullAppWrapper = NullAppContextWrapper(appContext)

        assertSame(appContext, SqliteConnectionConfig.normalizeApplicationContext(activityWrapper))
        assertSame(nullAppWrapper, SqliteConnectionConfig.normalizeApplicationContext(nullAppWrapper))
        assertNull(SqliteConnectionConfig.normalizeApplicationContext(null))

        val samplesMgr = WorkoutSamplesDatabaseManager.getInstance(activityWrapper)
        val samplesHelper = readField(samplesMgr, "mDbHelper") as WorkoutSamplesDbHelper
        assertSame(appContext, readField(samplesMgr, "mContext"))
        assertSame(appContext, readField(samplesHelper, "mContext"))
        assertNotSame(activityWrapper, readField(samplesHelper, "mContext"))

        val directSamplesHelper = WorkoutSamplesDbHelper(activityWrapper)
        try {
            assertSame(appContext, readField(directSamplesHelper, "mContext"))
        } finally {
            directSamplesHelper.close()
        }

        val equipmentHelper = EquipmentDbHelper(activityWrapper)
        try {
            assertSame(appContext, readField(equipmentHelper, "mContext"))
            assertNotSame(activityWrapper, readField(equipmentHelper, "mContext"))
        } finally {
            equipmentHelper.close()
        }

        val trackingViewsHelper = TrackingViewsDbHelper(activityWrapper)
        try {
            assertSame(appContext, readField(trackingViewsHelper, "mContext"))
            assertNotSame(activityWrapper, readField(trackingViewsHelper, "mContext"))
        } finally {
            trackingViewsHelper.close()
        }

        val summariesHelper = WorkoutSummariesDbHelper(activityWrapper)
        try {
            assertSame(appContext, readField(summariesHelper, "mContext"))
        } finally {
            summariesHelper.close()
        }

        val summariesNullFallbackHelper = WorkoutSummariesDbHelper(nullAppWrapper)
        try {
            assertSame(nullAppWrapper, readField(summariesNullFallbackHelper, "mContext"))
        } finally {
            summariesNullFallbackHelper.close()
        }

        val knownLocHelper = KnownLocationsDbHelper(nullAppWrapper)
        val lapsHelper = LapsDbHelper(nullAppWrapper)
        val activeDevicesHelper = ActiveDevicesDbHelper(nullAppWrapper)
        try {
            assertNotNull(knownLocHelper)
            assertNotNull(lapsHelper)
            assertNotNull(activeDevicesHelper)
        } finally {
            knownLocHelper.close()
            lapsHelper.close()
            activeDevicesHelper.close()
        }
    }

    @Test
    @Tst("TST-STB-061.1")
    fun footPodCalibratorAndOdometryHelper_handleNullApplicationContextWithoutNpe() {
        val nullAppWrapper = NullAppContextWrapper(appContext)
        val samplesMgr = WorkoutSamplesDatabaseManager.getInstance(appContext)

        // calibratePostWorkout returns 0 cleanly (active devices empty) without NPE on null applicationContext
        val rawRows = listOf(
            ErtsPostWorkoutRecomputer.RawSampleRow(1L, 1_000L, null, null, null, null, null, null, null, null, null, null),
            ErtsPostWorkoutRecomputer.RawSampleRow(2L, 2_000L, null, null, null, null, null, null, null, null, null, null)
        )
        val smoothed = listOf(
            SmoothedOdometryPoint(1_000L, 0.0, 0.0, 3.0, 0.0, 0.0, 48.1, 11.5, 0.0, 0.0),
            SmoothedOdometryPoint(2_000L, 0.0, 3.0, 3.0, 0.0, 0.0, 48.10003, 11.5, 0.0, 3.0)
        )
        val calibratedCount = FootPodPostWorkoutCalibrator.calibratePostWorkout(
            context = nullAppWrapper,
            workoutId = 999_999L,
            samplesDb = samplesMgr.database,
            tableName = "\"noop\"",
            rawRows = rawRows,
            smoothedOdometry = smoothed,
            smoothedAltitude = null,
            pauseMask = booleanArrayOf(false, false)
        )
        assertEquals(0, calibratedCount)

        // ErtsFootPodOdometryHelper.buildPass1FootPodAggregation handles null applicationContext safely
        val capture = ErtsFootPodOdometryHelper.FootPodDeviceCapture(
            deviceId = 777L,
            deviceName = "Stryd",
            speedIdx = 1,
            distIdx = -1,
            cadenceIdx = -1,
            speeds = mutableListOf(3.0, 3.1)
        )
        val pass1 = ErtsFootPodOdometryHelper.buildPass1FootPodAggregation(
            context = nullAppWrapper,
            workoutId = 0L,
            captures = listOf(capture),
            timestampsMs = longArrayOf(1_000L, 2_000L),
            gnssSpeeds = doubleArrayOf(3.0, 3.1),
            pauseGapMask = booleanArrayOf(false, false)
        )
        assertNotNull(pass1)
    }

    @Test
    @Tst("TST-STB-061.1")
    fun workoutClusterRepository_getInstanceWithScope_failsFastOnDifferentScopeAndAllowsSameScope() {
        val scopeA = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined).also { createdScopes.add(it) }
        val scopeB = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined).also { createdScopes.add(it) }
        val nullAppWrapper = NullAppContextWrapper(appContext)

        val first = WorkoutClusterRepository.getInstance(nullAppWrapper, scopeA)
        val same = WorkoutClusterRepository.getInstance(appContext, scopeA)
        assertSame(first, same)

        try {
            WorkoutClusterRepository.getInstance(appContext, scopeB)
            fail("Expected IllegalStateException when invoking getInstance(context, scope) with a different scope")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message.orEmpty().contains("CoroutineScope"))
        }
    }

    // -------------------------------------------------------------------------
    // TST-STB-061.2: CancellationException / Error Propagation & saveLap Status
    // -------------------------------------------------------------------------

    @Test
    @Tst("TST-STB-061.2")
    fun workoutPhotoManager_importStravaPhotos_propagatesCancellationException() {
        val mockBuilder = mockk<OkHttpClient.Builder>()
        val mockBuiltClient = mockk<OkHttpClient>()
        val mockHttpClient = mockk<OkHttpClient>()
        val mockCall = mockk<Call>()

        every { mockHttpClient.newBuilder() } returns mockBuilder
        every { mockBuilder.callTimeout(any(), any<TimeUnit>()) } returns mockBuilder
        every { mockBuilder.build() } returns mockBuiltClient
        every { mockBuiltClient.newCall(any()) } returns mockCall
        every { mockCall.execute() } throws CancellationException("strava import cancelled")

        val photo = StravaActivityPhoto(
            uniqueId = "photo123",
            url = "https://example.com/photo123.jpg",
            caption = "Summit",
            createdAtMs = 1_700_000_000_000L,
            latitude = null,
            longitude = null
        )

        try {
            WorkoutPhotoManager.importStravaPhotos(appContext, 42L, listOf(photo), mockHttpClient)
            fail("Expected CancellationException to propagate out of importStravaPhotos")
        } catch (expected: CancellationException) {
            assertEquals("strava import cancelled", expected.message)
        }
    }

    @Test
    @Tst("TST-STB-061.2")
    fun narrowedDatabaseCatchBlocks_propagateCancellationAndJvmErrorsWhileRecoveringExceptions() {
        // 1. EquipmentAndSportTypeDiscoveryManager.resolveSnapshotSportTypeId
        val mockBanal = mockk<BANALService.BANALServiceComm>(relaxed = true)
        every { mockBanal.explicitUserSelectedSportTypeId } returns -1L

        val cancelDiscovery = mockk<EquipmentAndSportTypeDiscoveryManager>()
        every { cancelDiscovery.resolveSportType(any(), any()) } throws CancellationException("cancelled")
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(cancelDiscovery)
        try {
            EquipmentAndSportTypeDiscoveryManager.resolveSnapshotSportTypeId(
                context = appContext,
                banalService = mockBanal,
                deviceIds = emptySet(),
                bSport = BSportType.RUN,
                userSelectedSport = null,
                avgSpeed = 0.0,
                avgSpeedCalculable = false,
                movingSummary = null
            )
            fail("Expected CancellationException to propagate")
        } catch (_: CancellationException) {
            // expected
        }

        val errorDiscovery = mockk<EquipmentAndSportTypeDiscoveryManager>()
        every { errorDiscovery.resolveSportType(any(), any()) } throws AssertionError("fatal jvm error")
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(errorDiscovery)
        try {
            EquipmentAndSportTypeDiscoveryManager.resolveSnapshotSportTypeId(
                context = appContext,
                banalService = mockBanal,
                deviceIds = emptySet(),
                bSport = BSportType.RUN,
                userSelectedSport = null,
                avgSpeed = 0.0,
                avgSpeedCalculable = false,
                movingSummary = null
            )
            fail("Expected AssertionError to propagate")
        } catch (_: AssertionError) {
            // expected
        }

        // 2. WorkoutClusterRepository.syncClusterAfterWorkoutDeletion
        val mockClusterDb = mockk<WorkoutClusterDatabaseManager>()
        WorkoutClusterDatabaseManager.resetForTesting(mockClusterDb)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined).also { createdScopes.add(it) }
        val repo = WorkoutClusterRepository(
            context = appContext,
            repositoryScope = scope,
            ioDispatcher = Dispatchers.Unconfined,
            ownsRepositoryScope = false
        )
        every { mockClusterDb.getClusterById(7L) } throws CancellationException("cluster sync cancelled")
        try {
            repo.syncClusterAfterWorkoutDeletion(7L)
            fail("Expected CancellationException to propagate from syncClusterAfterWorkoutDeletion")
        } catch (_: CancellationException) {
            // expected
        }

        every { mockClusterDb.getClusterById(7L) } throws AssertionError("cluster sync fatal error")
        try {
            repo.syncClusterAfterWorkoutDeletion(7L)
            fail("Expected AssertionError to propagate from syncClusterAfterWorkoutDeletion")
        } catch (_: AssertionError) {
            // expected
        }

        // 3. HrvPostWorkoutRecomputer.resolveTargetVirtualHrvMetricsColumns
        val errorDevicesDb = mockk<DevicesDatabaseManager>()
        every { errorDevicesDb.allDevicesForCache } throws AssertionError("devices db fatal error")
        io.mockk.mockkStatic(DevicesDatabaseManager::class)
        try {
            every { DevicesDatabaseManager.getInstance(any()) } returns errorDevicesDb
            HrvPostWorkoutRecomputer.resolveTargetVirtualHrvMetricsColumns(
                appContext,
                setOf("HRV_RMSSD (HRV metrics)")
            )
            fail("Expected AssertionError to propagate from resolveTargetVirtualHrvMetricsColumns")
        } catch (_: AssertionError) {
            // expected
        } finally {
            io.mockk.unmockkStatic(DevicesDatabaseManager::class)
        }

        // 4. WorkoutRrRepository.getInstance propagates JVM Error
        val errorContext = mockk<Context>()
        every { errorContext.applicationContext } throws AssertionError("oom/error")
        try {
            WorkoutRrRepository.getInstance(errorContext)
            fail("Expected AssertionError to propagate from WorkoutRrRepository.getInstance")
        } catch (_: AssertionError) {
            // expected
        }

        // 5. MilestoneAutoNamingManager propagates JVM Error
        val failingContext = mockk<Context>()
        every { failingContext.applicationContext } throws AssertionError("milestone error")
        try {
            MilestoneAutoNamingManager.evaluateAndApplyMilestone(failingContext, 1L, 1L)
            fail("Expected AssertionError to propagate from MilestoneAutoNamingManager")
        } catch (_: AssertionError) {
            // expected
        }
    }

    @Test
    @Tst("TST-STB-061.2")
    fun lapsDatabaseManager_saveLap_returnsBooleanSurfacingSuccessRejectionAndDbFailure() {
        val lapsMgr = LapsDatabaseManager.getInstance(appContext)

        // Valid insert returns true
        val saved = lapsMgr.saveLap(100L, 1L, "2026-12-28 10:00:00", 300, 1000.0, 3.33, "Lap 1", "Tempo")
        assertTrue("Valid lap insert should return true", saved)
        assertEquals(1, lapsMgr.getLaps(100L).size)

        // Zero-duration & zero-distance lap is rejected and returns false (REQ-TRK-002)
        val rejected = lapsMgr.saveLap(100L, 2L, "2026-12-28 10:05:00", 0, 0.0, 0.0)
        assertFalse("Zero-duration/zero-distance lap rejection should return false", rejected)

        // SQLite write failure returns false instead of silently succeeding
        val failingDb = mockk<SQLiteDatabase>(relaxed = true)
        every { failingDb.isOpen } returns true
        every { failingDb.insertOrThrow(any(), any(), any()) } throws SQLiteException("disk full")
        lapsMgr.setDatabaseForTesting(failingDb)
        try {
            val failed = lapsMgr.saveLap(100L, 3L, 120, 400.0, 3.33)
            assertFalse("SQLite write failure during saveLap should return false", failed)
        } finally {
            lapsMgr.setDatabaseForTesting(null)
        }
    }

    // -------------------------------------------------------------------------
    // TST-STB-061.3: Dead-Code Excision, Transactional createNewTable & Projections
    // -------------------------------------------------------------------------

    @Test
    @Tst("TST-STB-061.3")
    fun deadMethodsRemoved_andMaxTableNameLengthConstantPreserved() {
        val summariesMethods = WorkoutSummariesDatabaseManager::class.java.declaredMethods.map { it.name }
        val samplesMethods = WorkoutSamplesDatabaseManager::class.java.declaredMethods.map { it.name }

        assertFalse(
            "Deprecated sanitizeCorruptedAltitudeWorkouts must be removed",
            "sanitizeCorruptedAltitudeWorkouts" in summariesMethods
        )
        assertFalse(
            "Always-no-op vacuumIfFragmented must be removed",
            "vacuumIfFragmented" in samplesMethods
        )
        assertEquals(64, WorkoutSamplesDatabaseManager.MAX_TABLE_NAME_LENGTH)
    }

    @Test
    @Tst("TST-STB-061.3")
    fun workoutSamples_createNewTable_isTransactionalAndRollsBackDropOnCreateFailure() {
        val samplesMgr = WorkoutSamplesDatabaseManager.getInstance(appContext)
        val baseName = "2026-12-28_tx_test"
        val quotedTable = WorkoutSamplesDatabaseManager.getTableName(baseName)

        samplesMgr.createNewTable(baseName, listOf(SensorType.HR))
        val realDb = samplesMgr.database
        val cv = ContentValues().apply { put(SensorType.HR.name, 145) }
        assertTrue(realDb.insert(quotedTable, null, cv) > 0L)

        // Wrap realDb in a spy that fails specifically on the CREATE TABLE statement inside createNewTable
        val spyDb = io.mockk.spyk(realDb)
        every { spyDb.execSQL(match { it.startsWith("create table ", ignoreCase = true) }) } throws
            SQLiteException("simulated create failure")
        samplesMgr.setDatabaseForTesting(spyDb)

        try {
            samplesMgr.createNewTable(baseName, listOf(SensorType.HR, SensorType.POWER))
            fail("Expected SQLiteException from simulated CREATE TABLE failure")
        } catch (expected: SQLiteException) {
            assertEquals("simulated create failure", expected.message)
        }

        // Restore realDb handle and assert the pre-existing table and its row survived rollback intact
        samplesMgr.setDatabaseForTesting(realDb)
        assertTrue("Pre-existing table must survive rollback when CREATE fails", samplesMgr.existsTable(baseName))
        realDb.rawQuery("SELECT COUNT(*) FROM $quotedTable", null).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
        }
        assertNull(
            "Column cache must be invalidated after failed createNewTable",
            samplesMgr.getCachedTableColumnsForTesting(quotedTable)
        )
    }

    @Suppress("DEPRECATION")
    @Test
    @Tst("TST-STB-061.3")
    fun workoutSummaries_getCursorForAllWorkouts_usesExplicitProjectionsMatchingCallers() {
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(appContext)
        val db = summariesMgr.database

        val values = ContentValues().apply {
            put(WorkoutSummaries.WORKOUT_NAME, "Morning Tempo")
            put(WorkoutSummaries.FILE_BASE_NAME, "2026-12-28_080000")
            put(WorkoutSummaries.DESCRIPTION, "Felt strong")
            put(WorkoutSummaries.GOAL, "10k")
            put(WorkoutSummaries.METHOD, "TRACKED")
            put(WorkoutSummaries.B_SPORT, "RUN")
            put(WorkoutSummaries.SPORT_ID, 2L)
            put(WorkoutSummaries.EQUIPMENT_ID, 5L)
            put(WorkoutSummaries.TIME_START, "2026-12-28 08:00:00")
            put(WorkoutSummaries.TIME_ACTIVE_s, 2400)
            put(WorkoutSummaries.TIME_TOTAL_s, 2460)
            put(WorkoutSummaries.DISTANCE_TOTAL_m, 10_000.0)
            put(WorkoutSummaries.SPEED_AVERAGE_mps, 4.16)
            put(WorkoutSummaries.GC_DATA, "{\"legacy\":true}")
            put(WorkoutSummaries.CALORIES, 650)
            put(WorkoutSummaries.LAPS, 5)
            put(WorkoutSummaries.FINISHED, 1)
            put(WorkoutSummaries.COMMUTE, 0)
            put(WorkoutSummaries.TRAINER, 0)
            put(WorkoutSummaries.UPLOAD_TO_STRAVA, 1)
            put(WorkoutSummaries.ASCENDING, 120)
            put(WorkoutSummaries.DESCENDING, 118)
            put(WorkoutSummaries.MAP_POLYLINE, "_p~iF~ps|U_ulLnnqC")
            put(WorkoutSummaries.DISTANCE_STREAM, "dist_blob")
            put(WorkoutSummaries.ALTITUDE_STREAM, "alt_blob")
            put(WorkoutSummaries.CLUSTER_ID, 3L)
            put(WorkoutSummaries.EXTREMA_VALUES_CALCULATED, 1)
            put(WorkoutSummaries.BOUND_MIN_LAT, 48.10)
            put(WorkoutSummaries.BOUND_MIN_LNG, 11.50)
            put(WorkoutSummaries.BOUND_MAX_LAT, 48.20)
            put(WorkoutSummaries.BOUND_MAX_LNG, 11.60)
        }
        val workoutId = db.insertOrThrow(WorkoutSummaries.TABLE, null, values)
        assertTrue(workoutId > 0L)

        // 1. queryAllWorkoutsDesc() omits unused legacy columns while satisfying WorkoutDataMapper.readCursorSnapshot
        var visitedDesc = false
        summariesMgr.queryAllWorkoutsDesc { cursor ->
            visitedDesc = true
            val cols = cursor.columnNames.toSet()
            assertEquals(WorkoutSummariesDatabaseManager.WORKOUT_LIST_COLUMNS.toSet(), cols)
            assertFalse(WorkoutSummaries.GC_DATA in cols)
            assertFalse(WorkoutSummaries.B_SPORT in cols)
            assertFalse(WorkoutSummaries.LAPS in cols)
            assertFalse(WorkoutSummaries.EXTREMA_VALUES_CALCULATED in cols)

            assertTrue(cursor.moveToFirst())
            val mapper = WorkoutDataMapper(
                context = appContext,
                workoutSummariesDatabaseManager = summariesMgr,
                sportTypeDatabaseManager = SportTypeDatabaseManager.getInstance(appContext),
                equipmentDbHelper = EquipmentDbHelper.getInstance(appContext),
                stravaUploadDbHelper = StravaUploadDbHelper.getInstance(appContext)
            )
            val snapshot = mapper.readCursorSnapshot(cursor)
            assertEquals(workoutId, snapshot.workoutId)
            assertEquals("Morning Tempo", snapshot.workoutName)
            assertEquals("_p~iF~ps|U_ulLnnqC", snapshot.mapPolyline)
            assertEquals("alt_blob", snapshot.encodedAltitudes)
            assertEquals("dist_blob", snapshot.encodedDistances)
        }
        assertTrue(visitedDesc)

        // 2. queryAllWorkoutsAsc() projects strictly the 10 cluster-candidate columns (no streams/GC/text)
        var visitedAsc = false
        summariesMgr.queryAllWorkoutsAsc { cursor ->
            visitedAsc = true
            val cols = cursor.columnNames.toSet()
            assertEquals(10, cols.size)
            assertEquals(WorkoutSummariesDatabaseManager.CLUSTER_CANDIDATE_COLUMNS.toSet(), cols)
            assertFalse(WorkoutSummaries.ALTITUDE_STREAM in cols)
            assertFalse(WorkoutSummaries.DISTANCE_STREAM in cols)
            assertFalse(WorkoutSummaries.GC_DATA in cols)
            assertFalse(WorkoutSummaries.DESCRIPTION in cols)
            assertFalse(WorkoutSummaries.RECORDING_ERRORS in cols)

            assertTrue(cursor.moveToFirst())
            val dto = ClusterWorkoutCandidateDto.fromCursor(cursor)
            assertEquals(workoutId, dto.workoutId)
            assertEquals("Morning Tempo", dto.workoutName)
            assertEquals("2026-12-28_080000", dto.fileBaseName)
            assertEquals(2L, dto.sportId)
            assertEquals(10_000.0, dto.distance, 0.001)
            assertEquals("_p~iF~ps|U_ulLnnqC", dto.mapPolyline)
            assertEquals(48.10, dto.bounds?.minLat ?: Double.NaN, 0.001)
        }
        assertTrue(visitedAsc)
    }

    // -------------------------------------------------------------------------
    // TST-STB-065.1 & TST-STB-065.2: Locale-Preserving App-Anchored Context
    // -------------------------------------------------------------------------

    @Test
    @Tst("TST-STB-065.1")
    fun normalizeLocalizedApplicationContext_preservesLocaleOverrideWithoutRetainingActivityWrapper() {
        val activityWrapper = ActivityLikeContextWrapper(appContext)
        val nullAppWrapper = NullAppContextWrapper(appContext)
        assertNull(SqliteConnectionConfig.normalizeLocalizedApplicationContext(null))
        assertSame(appContext, SqliteConnectionConfig.normalizeLocalizedApplicationContext(appContext))
        assertSame(appContext, SqliteConnectionConfig.normalizeLocalizedApplicationContext(activityWrapper))
        assertSame(nullAppWrapper, SqliteConnectionConfig.normalizeLocalizedApplicationContext(nullAppWrapper))

        val frConfig = Configuration(appContext.resources.configuration).apply { setLocale(Locale.FRENCH) }
        val frActivityWrapper = ActivityLikeContextWrapper(appContext.createConfigurationContext(frConfig))
        assertSame(appContext, SqliteConnectionConfig.normalizeApplicationContext(frActivityWrapper))

        val normalized = SqliteConnectionConfig.normalizeLocalizedApplicationContext(frActivityWrapper)
        assertNotNull(normalized)
        assertNotSame(frActivityWrapper, normalized)
        assertSame(appContext, normalized!!.applicationContext)
        assertEquals("Randonnée", normalized.getString(R.string.sport_type_hike))
    }

    @Test
    @Tst("TST-STB-065.2")
    fun sportTypeDbHelperAndManager_preserveLocaleOverrideWithoutRetainingActivityWrapper() {
        val matchingWrapper = ActivityLikeContextWrapper(appContext)
        val matchingHelper = SportTypeDbHelper(matchingWrapper)
        try {
            assertSame(appContext, readField(matchingHelper, "mContext"))
            assertNotSame(matchingWrapper, readField(matchingHelper, "mContext"))
        } finally {
            matchingHelper.close()
        }

        val frConfig = Configuration(appContext.resources.configuration).apply { setLocale(Locale.FRENCH) }
        val frWrapper = ActivityLikeContextWrapper(appContext.createConfigurationContext(frConfig))
        val frHelper = SportTypeDbHelper(frWrapper)
        try {
            val helperContext = readField(frHelper, "mContext") as Context
            assertNotSame(frWrapper, helperContext)
            assertSame(appContext, helperContext.applicationContext)
            assertEquals("Randonnée", helperContext.getString(R.string.sport_type_hike))
        } finally {
            frHelper.close()
        }

        SportTypeDatabaseManager.resetForTesting(null)
        val frManager = SportTypeDatabaseManager.getInstance(frWrapper)
        val managerContext = readField(frManager, "mContext") as Context
        val managerHelperContext = readField(readField(frManager, "mDbHelper") as SportTypeDbHelper, "mContext") as Context
        assertNotSame(frWrapper, managerContext)
        assertSame(appContext, managerContext.applicationContext)
        assertEquals("Randonnée", managerContext.getString(R.string.sport_type_hike))
        assertNotSame(frWrapper, managerHelperContext)
        assertSame(appContext, managerHelperContext.applicationContext)
        assertEquals("Randonnée", managerHelperContext.getString(R.string.sport_type_hike))
    }
}
