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

import com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository

import android.app.Application
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessCalculator
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality
import com.atrainingtracker.trainingtracker.database.hrv.ReadinessStatus
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.migration.ImportEngine
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.segments.SegmentsDatabaseManager
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.util.NumericalEncodingUtils
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
import kotlin.reflect.KVisibility
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.lang.reflect.Modifier
import java.time.LocalDate
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Comprehensive regression suite covering `ATT-10136` (`REQ-STB-047.1`–`.4` / `TST-STB-047.1`–`.4`):
 * SQLite numeric epoch comparisons & SQL parameter/allowlist safety, thread-safe EXIF `DateTimeFormatter`
 * & photo file cleanup, `@Volatile`/transactional/`UNIQUE` migrations & marker-race fencing,
 * data integrity/non-finite guards, and Turkish `Locale("tr", "TR")` normalization.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DatabaseIntegrityConcurrencyAndLocaleTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        setStaticField(TrainingApplication::class.java, "cAppContext", context)
        setStaticField(
            TrainingApplication::class.java,
            "cSharedPreferences",
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        )
        resetSingletons()
    }

    @After
    fun tearDown() {
        unmockkAll()
        resetSingletons()
        listOf(
            WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.DB_NAME,
            WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.DB_NAME,
            EquipmentDbHelper.DB_NAME,
            RoutesDatabaseManager.RoutesDbHelper.DB_NAME,
            ClimbsDbHelper.DATABASE_NAME,
            ElevationCacheDbHelper.DB_NAME,
            KnownLocationsDatabaseManager.KnownLocationsDbHelper.DB_NAME,
            DevicesDatabaseManager.DevicesDbHelper.DB_NAME,
            SegmentsDatabaseManager.SegmentsDbHelper.DB_NAME,
            WorkoutClusterDatabaseManager.DB_NAME,
            "pre_v38_source.db",
            "v38_target.db",
            "equip_v6_reconcile.db"
        ).forEach { name ->
            try {
                context.deleteDatabase(name)
            } catch (_: Exception) {
            }
        }
        setStaticField(TrainingApplication::class.java, "cAppContext", null)
        setStaticField(TrainingApplication::class.java, "cSharedPreferences", null)
    }

    private fun resetSingletons() {
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        EquipmentDbHelper.resetForTesting(null)
        RoutesDatabaseManager.resetForTesting(null)
        ClimbsDatabaseManager.resetForTesting(null)
        ElevationCacheDatabaseManager.resetForTesting(null)
        setStaticField(KnownLocationsDatabaseManager::class.java, "cInstance", null)
        KnownLocationsDatabaseManager.resetHealingDispatchedForTesting()
        DevicesDatabaseManager.resetForTesting()
        WorkoutClusterDatabaseManager.resetForTesting(null)
        WorkoutClusterRepository.resetForTesting()
    }

    private fun setStaticField(clazz: Class<*>, fieldName: String, value: Any?) {
        try {
            val field = clazz.getDeclaredField(fieldName)
            field.isAccessible = true
            field.set(null, value)
        } catch (_: Exception) {
        }
    }

    // ============================================================================================
    // TST-STB-047.1: SQLite Numeric Epoch Comparisons & Parameterized/Allowlisted SQL (G-07)
    // ============================================================================================

    @Tst("TST-STB-047.1")
    @Test
    fun workoutSummaries_numericEpochComparisons_handleDigitBoundaryAcrossOneBillion() {
        val manager = WorkoutSummariesDatabaseManager.getInstance(context)
        val db = manager.database

        // 2001-09-09 01:46:39 UTC = 999999999 (9 digits); 2001-09-09 01:46:40 UTC = 1000000000 (10 digits)
        // Lexicographical TEXT comparison wrongly orders "999999999" > "1000000000"!
        fun insertWorkout(name: String, timeStart: String, eqId: Long) {
            val cv = ContentValues().apply {
                put(WorkoutSummaries.WORKOUT_NAME, name)
                put(WorkoutSummaries.FILE_BASE_NAME, name)
                put(WorkoutSummaries.TIME_START, timeStart)
                put(WorkoutSummaries.EQUIPMENT_ID, eqId)
                put(WorkoutSummaries.DISTANCE_TOTAL_m, 10_000.0)
                put(WorkoutSummaries.TIME_ACTIVE_s, 1_800)
                put(WorkoutSummaries.ASCENDING, 100)
                put(WorkoutSummaries.FINISHED, 1)
            }
            db.insertOrThrow(WorkoutSummaries.TABLE, null, cv)
        }

        insertWorkout("nine_digit", "2001-09-09 01:46:39", 42L)
        insertWorkout("ten_digit", "2001-09-09 01:46:40", 42L)

        manager.queryWorkoutsInRange(999_999_990L, 1_000_000_010L) { c ->
            assertEquals("Both 9-digit and 10-digit workouts must match numeric span", 2, c.count)
        }
        manager.queryWorkoutsInRange(1_000_000_000L, 1_000_000_010L) { c ->
            assertEquals("Only 10-digit workout must match >= 1000000000", 1, c.count)
            assertTrue(c.moveToFirst())
            assertEquals("ten_digit", c.getString(c.getColumnIndexOrThrow(WorkoutSummaries.WORKOUT_NAME)))
        }

        val stats = manager.getStatsForPeriod(WorkoutSummaries.EQUIPMENT_ID, 42L, 1_000_000_000L, 1_000_000_010L)
        assertEquals("getStatsForPeriod must compare epoch numerically", 1, stats.count)
        assertEquals(10_000.0, stats.totalDistanceM, 0.01)
    }

    @Tst("TST-STB-047.1")
    @Test
    fun workoutSummaries_getStartTimeAndStatsColumnAllowlist_blockSqlInterpolation() {
        val manager = WorkoutSummariesDatabaseManager.getInstance(context)
        val db = manager.database
        db.insertOrThrow(
            WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.FILE_BASE_NAME, "safe_workout")
                put(WorkoutSummaries.TIME_START, "2026-12-08 10:00:00")
                put(WorkoutSummaries.FINISHED, 1)
            }
        )

        assertNotNull(manager.getStartTime("safe_workout", "localtime"))
        assertNull("Null fileBaseName must return null cleanly", manager.getStartTime(null, "localtime"))
        assertNull("Null timeZone must return null cleanly", manager.getStartTime("safe_workout", null))
        assertNull(
            "SQL injection modifier bound as ? must not execute UNION payload",
            manager.getStartTime("safe_workout", "localtime') UNION SELECT 'hack'--")
        )

        try {
            manager.getStatsForPeriod("1=1 OR equipmentId", 1L, 0L, 2_000_000_000L)
            fail("Expected IllegalArgumentException for disallowed column")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("Disallowed"))
        }
    }

    @Tst("TST-STB-047.1")
    @Test
    fun workoutSamples_applyAltitudeDriftCorrection_validatesTableAndBindsParameters() {
        val devicesMgr = DevicesDatabaseManager.getInstance(context)
        devicesMgr.insertNewBluetoothDeviceIntoDB(
            DeviceType.ATT_FUSED, "00:00:00:00:00:01", "ATT Fused", "ATT", 1, true
        )

        val samplesMgr = WorkoutSamplesDatabaseManager.getInstance(context)
        val db = samplesMgr.database
        val table = WorkoutSamplesDatabaseManager.getTableName("2026-12-08_100000")
        db.execSQL(
            "CREATE TABLE $table (_id INTEGER PRIMARY KEY AUTOINCREMENT, time TEXT, " +
                "\"ALTITUDE\" REAL, \"ALTITUDE (ATT Fused)\" REAL)"
        )
        db.execSQL("INSERT INTO $table (time, \"ALTITUDE\", \"ALTITUDE (ATT Fused)\") VALUES ('2026-12-08 10:00:00', 100.0, 100.0)")
        db.execSQL("INSERT INTO $table (time, \"ALTITUDE\", \"ALTITUDE (ATT Fused)\") VALUES ('2026-12-08 10:01:00', 100.0, 100.0)")

        assertEquals(0, samplesMgr.applyAltitudeDriftCorrection("   ", 10.0, -1L, -1L, -1L))
        assertEquals(0, samplesMgr.applyAltitudeDriftCorrection("a".repeat(65), 10.0, -1L, -1L, -1L))
        assertEquals(0, samplesMgr.applyAltitudeDriftCorrection(table, Double.NaN, -1L, -1L, -1L))
        assertEquals(0, samplesMgr.applyAltitudeDriftCorrection(table, Double.POSITIVE_INFINITY, -1L, -1L, -1L))

        val shifted = samplesMgr.applyAltitudeDriftCorrection(table, 25.0, -1L, -1L, -1L)
        assertEquals(2, shifted)
        db.rawQuery("SELECT \"ALTITUDE\" FROM $table ORDER BY _id ASC", null).use { c ->
            assertTrue(c.moveToNext()); assertEquals(125.0, c.getDouble(0), 0.001)
            assertTrue(c.moveToNext()); assertEquals(125.0, c.getDouble(0), 0.001)
        }
    }

    // ============================================================================================
    // TST-STB-047.2: Thread-Safe EXIF DateTimeFormatter & destFile Rollback Cleanup (G-08)
    // ============================================================================================

    @Tst("TST-STB-047.2")
    @Test
    fun workoutPhotoManager_parseExifDateTime_isThreadSafeAndRespectsDynamicTimeZone() {
        val originalTz = TimeZone.getDefault()
        val executor = Executors.newFixedThreadPool(8)
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            val utcParsed = WorkoutPhotoManager.parseExifDateTime("2026:06:15 12:00:00")
            assertNotNull(utcParsed)

            TimeZone.setDefault(TimeZone.getTimeZone("GMT+02:00"))
            val plusTwoParsed = WorkoutPhotoManager.parseExifDateTime("2026:06:15 12:00:00")
            assertNotNull(plusTwoParsed)
            assertEquals("Changing default timezone must shift parsed epoch by -2h", -7_200_000L, plusTwoParsed!! - utcParsed!!)

            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            val samples = listOf(
                "2026:01:01 00:00:00" to 1767225600000L,
                "2026:06:15 12:30:45" to 1781526645000L,
                "2026:12:08 23:59:59" to 1796774399000L
            )
            val tasks = (0 until 160).map { idx ->
                val (str, expected) = samples[idx % samples.size]
                Callable {
                    val actual = WorkoutPhotoManager.parseExifDateTime(str)
                    assertEquals("Concurrent EXIF parse mismatch for $str", expected, actual)
                }
            }
            executor.invokeAll(tasks).forEach { it.get(5, TimeUnit.SECONDS) }
        } finally {
            executor.shutdownNow()
            TimeZone.setDefault(originalTz)
        }
    }

    @Tst("TST-STB-047.2")
    @Test
    fun workoutPhotoManager_addPhoto_cleansUpDestFileOnCopyOrRegistrationFailure() = runBlocking {
        val workoutId = 9901L
        val photosDir = WorkoutPhotoManager.getWorkoutPhotosDir(context, workoutId)
        photosDir.listFiles()?.forEach { it.delete() }

        // Case 1: Stream throws mid-copy
        val failingContext = mockk<Context>(relaxed = true)
        val failingResolver = mockk<ContentResolver>()
        every { failingContext.filesDir } returns context.filesDir
        every { failingContext.applicationContext } returns failingContext
        every { failingContext.contentResolver } returns failingResolver
        every { failingResolver.openInputStream(any()) } returns object : InputStream() {
            private var emitted = false
            override fun read(): Int {
                if (!emitted) {
                    emitted = true
                    return 0xFF
                }
                throw IOException("Simulated mid-copy I/O failure")
            }
        }

        val copyResult = WorkoutPhotoManager.addPhoto(failingContext, workoutId, Uri.parse("content://test/fail_copy"))
        assertNull(copyResult)
        assertEquals("Mid-copy failure must leave 0 leaked photo files", 0, photosDir.listFiles()?.size ?: 0)

        // Case 2: Copy succeeds, but DB insert fails (closed summaries DB)
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
        summariesMgr.database.close()
        val okResolver = mockk<ContentResolver>()
        every { failingContext.contentResolver } returns okResolver
        every { okResolver.openInputStream(any()) } returns ByteArrayInputStream(byteArrayOf(1, 2, 3, 4))

        // Force registerPhotoFile failure by mocking summariesManager to throw on getBaseFileName
        val throwingSummaries = mockk<WorkoutSummariesDatabaseManager>()
        every { throwingSummaries.getBaseFileName(any()) } throws SQLiteException("Simulated DB failure")
        WorkoutSummariesDatabaseManager.setInstanceForTesting(throwingSummaries)

        val regResult = WorkoutPhotoManager.addPhoto(failingContext, workoutId, Uri.parse("content://test/fail_reg"))
        assertNull(regResult)
        assertEquals("Registration failure must delete destFile on disk", 0, photosDir.listFiles()?.size ?: 0)
    }

    // ============================================================================================
    // TST-STB-047.3: Concurrency, Transactions, v6/v38 Migrations, Reconciliation & Marker Fencing (G-11)
    // ============================================================================================

    @Tst("TST-STB-047.3")
    @Test
    fun routesAndClimbsManagers_volatileDcl_atomicDelete_nonPublicCtor_and_transactionalDedup() = runBlocking {
        // 1. RoutesDatabaseManager.mDatabase must be @Volatile
        val mDatabaseField = RoutesDatabaseManager::class.java.getDeclaredField("mDatabase")
        assertTrue("RoutesDatabaseManager.mDatabase must be @Volatile", Modifier.isVolatile(mDatabaseField.modifiers))

        // 2. RoutesDatabaseManager.deleteRoute atomically deletes waypoints + route
        val routesMgr = RoutesDatabaseManager.getInstance(context)
        val rDb = routesMgr.getDatabase()
        val routeId = rDb.insertOrThrow(
            RoutesDatabaseManager.RouteContract.TABLE_ROUTES,
            null,
            ContentValues().apply {
                put(RoutesDatabaseManager.RouteContract.COLUMN_NAME, "Atomic Route")
                put(RoutesDatabaseManager.RouteContract.COLUMN_SOURCE, "GPX")
            }
        )
        rDb.insertOrThrow(
            RoutesDatabaseManager.RouteContract.TABLE_ROUTE_WAYPOINTS,
            null,
            ContentValues().apply {
                put(RoutesDatabaseManager.RouteContract.COLUMN_WAYPOINT_ROUTE_ID_FK, routeId)
                put(RoutesDatabaseManager.RouteContract.COLUMN_WAYPOINT_LAT, 48.0)
                put(RoutesDatabaseManager.RouteContract.COLUMN_WAYPOINT_LNG, 9.0)
                put(RoutesDatabaseManager.RouteContract.COLUMN_WAYPOINT_NAME, "Summit")
                put(RoutesDatabaseManager.RouteContract.COLUMN_WAYPOINT_TYPE, "SUMMIT")
            }
        )
        assertEquals(1, routesMgr.deleteRoute(routeId))
        rDb.rawQuery(
            "SELECT COUNT(*) FROM ${RoutesDatabaseManager.RouteContract.TABLE_ROUTE_WAYPOINTS} " +
                "WHERE ${RoutesDatabaseManager.RouteContract.COLUMN_WAYPOINT_ROUTE_ID_FK} = ?",
            arrayOf(routeId.toString())
        ).use { c -> assertTrue(c.moveToFirst()); assertEquals(0, c.getInt(0)) }

        // 3. ClimbsDatabaseManager must expose internal (non-public in Kotlin) constructor only
        assertTrue(
            "ClimbsDatabaseManager must expose only internal constructors (use getInstance)",
            ClimbsDatabaseManager::class.constructors.isNotEmpty() &&
                ClimbsDatabaseManager::class.constructors.all { it.visibility == KVisibility.INTERNAL }
        )

        // 4. Transactional climb deduplication & routeId preservation
        val climbsMgr = ClimbsDatabaseManager.getInstance(context)
        val path = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.0000, 9.0000), altitude = 500.0),
            PathPoint(distance = 1500.0, latLng = LatLng(48.0100, 9.0100), altitude = 650.0)
        )
        val climbA = Climb(
            id = 0L, name = "Hill", routeId = null,
            startLat = 48.0000, startLng = 9.0000, endLat = 48.0100, endLng = 9.0100,
            distanceMeters = 1500.0, elevationGainMeters = 150.0,
            avgGradePercent = 10.0, maxGradePercent = 12.0,
            category = ClimbCategory.CAT_3, pathPoints = path
        )
        val firstId = climbsMgr.insertClimbWithDeduplication(climbA)
        val secondId = climbsMgr.insertClimbWithDeduplication(climbA.copy(routeId = 77L))
        assertEquals("Duplicate climb must return existing ID", firstId, secondId)
        assertEquals(77L, climbsMgr.getClimbById(firstId)?.routeId)

        // Raw insert a duplicate row and verify deduplicateExistingClimbs consolidates atomically
        climbsMgr.insertClimb(climbA.copy(routeId = 88L))
        assertEquals(1, climbsMgr.deduplicateExistingClimbs())
        assertEquals(1, climbsMgr.getAllClimbs().size)
    }

    @Tst("TST-STB-047.3")
    @Test
    fun equipmentDbHelperV6_reconciliation_singleRowStravaGear_updatePropagation_and_edgeCases() {
        val helper = EquipmentDbHelper.getInstance(context)
        val db = helper.writableDatabase

        // 1. Out-of-range frameType defaults to UNKNOWN (never NULL)
        val unknownEqId = helper.addEquipment("Mystery Gear", 99, listOf(10L, 10L))
        assertTrue(unknownEqId > 0)
        db.rawQuery("SELECT ${EquipmentDbHelper.SPORT_TYPE} FROM ${EquipmentDbHelper.EQUIPMENT} WHERE _id=?", arrayOf(unknownEqId.toString())).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(BSportType.UNKNOWN.name, c.getString(0))
        }
        // Duplicate deviceIds in addEquipment collapse cleanly to 1 link under CONFLICT_REPLACE
        assertEquals(1, helper.getDeviceIdsForEquipment(unknownEqId).size)

        // 2. addOrUpdateStravaGear with 2 unlinked local rows sharing same Name updates strictly 1 row (no UNIQUE crash!)
        val bike1Id = helper.addEquipment("Gravel", 2, emptyList())
        val bike2Id = helper.addEquipment("Gravel", 2, emptyList())
        val linkedId = helper.addOrUpdateStravaGear("b_gravel_1", "Gravel", 2, BSportType.BIKE.name, false)
        assertEquals("Must link strictly lowest _id unlinked row", bike1Id, linkedId)
        assertEquals("b_gravel_1", helper.getStravaIdFromId(bike1Id))
        assertNull("Second same-name row must remain unlinked (no multi-row UNIQUE collision)", helper.getStravaIdFromId(bike2Id))

        // 3. EquipmentReconciliationHelper.reconcileDuplicates succeeds on v6 DB when duplicate holds StravaId!
        val canonicalNoStrava = helper.addEquipment("Endurance", 3, listOf(201L))
        val dupWithStrava = db.insertOrThrow(
            EquipmentDbHelper.EQUIPMENT,
            null,
            ContentValues().apply {
                put(EquipmentDbHelper.NAME, "endurance ")
                put(EquipmentDbHelper.SPORT_TYPE, BSportType.BIKE.name)
                put(EquipmentDbHelper.FRAME_TYPE, 3)
                put(EquipmentDbHelper.STRAVA_NAME, "endurance")
                put(EquipmentDbHelper.STRAVA_ID, "b_endurance_99")
            }
        )
        helper.addDeviceLink(dupWithStrava, 201L, WheelPosition.REAR)
        helper.addDeviceLink(dupWithStrava, 202L, WheelPosition.FRONT)
        val pruned = EquipmentReconciliationHelper.reconcileDuplicates(context, db, null, null)
        assertTrue("Reconciliation must succeed on v6 without SQLiteConstraintException", pruned >= 1)
        assertEquals("b_endurance_99", helper.getStravaIdFromId(canonicalNoStrava))
        assertTrue(helper.getDeviceIdsForEquipment(canonicalNoStrava).containsAll(listOf(201L, 202L)))

        // 4. addDeviceLink repeated calls produce strictly 1 row & update wheel position
        helper.addDeviceLink(canonicalNoStrava, 300L, WheelPosition.FRONT)
        helper.addDeviceLink(canonicalNoStrava, 300L, WheelPosition.REAR)
        db.rawQuery(
            "SELECT ${EquipmentDbHelper.WHEEL_POSITION} FROM ${EquipmentDbHelper.LINKS} WHERE ${EquipmentDbHelper.EQUIPMENT_ID}=? AND ${EquipmentDbHelper.ANT_DEVICE_ID}=?",
            arrayOf(canonicalNoStrava.toString(), "300")
        ).use { c ->
            assertEquals(1, c.count)
            assertTrue(c.moveToFirst())
            assertEquals(WheelPosition.REAR.name, c.getString(0))
        }

        // 5. setEquipmentLinks skips unknown equipment names (zero EQUIPMENT_ID = -1 rows) and preserves wheel positions
        helper.setEquipmentLinks(300, listOf("Endurance", "NonExistentBikeXYZ"))
        db.rawQuery(
            "SELECT ${EquipmentDbHelper.EQUIPMENT_ID}, ${EquipmentDbHelper.WHEEL_POSITION} FROM ${EquipmentDbHelper.LINKS} WHERE ${EquipmentDbHelper.ANT_DEVICE_ID}=300",
            null
        ).use { c ->
            assertEquals("Unknown name must be skipped (0 -1 rows)", 1, c.count)
            assertTrue(c.moveToFirst())
            assertEquals(canonicalNoStrava, c.getLong(0))
            assertEquals(WheelPosition.REAR.name, c.getString(1))
        }

        // 6. updateEquipment propagates DB failures and does NOT notify listeners on rollback
        mockkObject(EquipmentRepository)
        var notifyCalls = 0
        every { EquipmentRepository.notifyEquipmentLinksChanged(any()) } answers { notifyCalls++ }
        val failingDb = spyk(db)
        every { failingDb.update(EquipmentDbHelper.EQUIPMENT, any(), any(), any()) } throws SQLiteException("Disk full")
        val failingHelper = object : EquipmentDbHelper(context) {
            override fun getWritableDatabase(): SQLiteDatabase = failingDb
        }
        try {
            failingHelper.updateEquipment(canonicalNoStrava, "Updated", 3, listOf(300L), false)
            fail("Expected SQLiteException to propagate from updateEquipment")
        } catch (_: SQLiteException) {
            // expected
        }
        assertEquals("Rollback must not fire notifyEquipmentLinksChanged", 0, notifyCalls)
    }

    @Tst("TST-STB-047.3")
    @Test
    fun workoutSummariesV38_updateExtremaPreservesColumns_and_importEngineMergesLegacyDuplicateExtrema() {
        val manager = WorkoutSummariesDatabaseManager.getInstance(context)
        val db = manager.database

        // Repeated updateExtremaValue creates strictly 1 row and preserves untouched LAT/LNG/COUNT
        manager.updateExtremaValue(db, 10L, SensorType.ALTITUDE, ExtremaType.MAX, 500.0, LatLng(48.1, 9.2), 120)
        manager.updateExtremaValue(db, 10L, SensorType.ALTITUDE, ExtremaType.MAX, 550.0, null, null)
        db.rawQuery(
            "SELECT ${WorkoutSummaries.VALUE}, ${WorkoutSummaries.LATITUDE}, ${WorkoutSummaries.LONGITUDE}, ${WorkoutSummaries.COUNT} " +
                "FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} WHERE workoutID=10 AND sensorType='ALTITUDE' AND extremumType='MAX'",
            null
        ).use { c ->
            assertEquals(1, c.count)
            assertTrue(c.moveToFirst())
            assertEquals(550.0, c.getDouble(0), 0.001)
            assertEquals(48.1, c.getDouble(1), 0.001)
            assertEquals(9.2, c.getDouble(2), 0.001)
            assertEquals(120, c.getInt(3))
        }

        // ImportEngine.copyRelatedRows merging pre-v38 source DB containing duplicate extrema rows into v38 DB
        val srcDb = context.openOrCreateDatabase("pre_v38_source.db", Context.MODE_PRIVATE, null)
        try {
            srcDb.execSQL(
                "CREATE TABLE ${WorkoutSummaries.TABLE_EXTREMA_VALUES} (" +
                    "_id INTEGER PRIMARY KEY AUTOINCREMENT, workoutID int, extremumType text, sensorType text, value real)"
            )
            srcDb.execSQL("INSERT INTO ${WorkoutSummaries.TABLE_EXTREMA_VALUES} (workoutID, extremumType, sensorType, value) VALUES (5, 'MAX', 'HR', 170.0)")
            srcDb.execSQL("INSERT INTO ${WorkoutSummaries.TABLE_EXTREMA_VALUES} (workoutID, extremumType, sensorType, value) VALUES (5, 'MAX', 'HR', 185.0)")

            ImportEngine.copyRelatedRows(srcDb, db, WorkoutSummaries.TABLE_EXTREMA_VALUES, 5L, 99L)

            db.rawQuery(
                "SELECT ${WorkoutSummaries.VALUE} FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} " +
                    "WHERE workoutID=99 AND sensorType='HR' AND extremumType='MAX'",
                null
            ).use { c ->
                assertEquals("Pre-v38 duplicate extrema must merge cleanly under CONFLICT_REPLACE", 1, c.count)
                assertTrue(c.moveToFirst())
                assertEquals(185.0, c.getDouble(0), 0.001)
            }
        } finally {
            srcDb.close()
        }
    }

    @Tst("TST-STB-047.3")
    @Test
    fun databaseBackfillManager_concurrentRestoreMarker_triggersRescanAndNeverDropsNewMarker() {
        val spiedSummaries = spyk(WorkoutSummariesDatabaseManager.getInstance(context))
        WorkoutSummariesDatabaseManager.setInstanceForTesting(spiedSummaries)
        val summariesDb = spiedSummaries.database
        val samplesMgr = WorkoutSamplesDatabaseManager.getInstance(context)
        val samplesDb = samplesMgr.database

        // Ensure marker file starts clean
        val markerFile = DatabaseBackfillManager.getPowerPeakBackfillAfterRestoreMarkerFile(context)!!
        markerFile.delete()

        fun seedPowerWorkout(baseName: String, watts: Double): Long {
            val sampleTable = WorkoutSamplesDatabaseManager.getTableName(baseName)
            samplesDb.execSQL("CREATE TABLE $sampleTable (_id INTEGER PRIMARY KEY AUTOINCREMENT, time TEXT, \"POWER\" REAL)")
            for (sec in 0 until 10) {
                samplesDb.execSQL("INSERT INTO $sampleTable (time, \"POWER\") VALUES ('2026-12-08 10:00:0$sec', $watts)")
            }
            val wId = summariesDb.insertOrThrow(
                WorkoutSummaries.TABLE,
                null,
                ContentValues().apply {
                    put(WorkoutSummaries.FILE_BASE_NAME, baseName)
                    put(WorkoutSummaries.TIME_START, "2026-12-08 10:00:00")
                    put(WorkoutSummaries.TIME_TOTAL_s, 10)
                    put(WorkoutSummaries.FINISHED, 1)
                }
            )
            summariesDb.insertOrThrow(
                WorkoutSummaries.TABLE_EXTREMA_VALUES,
                null,
                ContentValues().apply {
                    put(WorkoutSummaries.WORKOUT_ID, wId)
                    put(WorkoutSummaries.SENSOR_TYPE, SensorType.POWER.name)
                    put(WorkoutSummaries.EXTREMA_TYPE, ExtremaType.MAX.name)
                    put(WorkoutSummaries.VALUE, watts)
                }
            )
            return wId
        }

        val w1Id = seedPowerWorkout("backfill_race_pass1", 250.0)
        var w2Id = -1L
        val midScanMarkerWritten = CountDownLatch(1)
        val workerExec = Executors.newSingleThreadExecutor()
        try {
            // Simulate a concurrent incremental restore arriving MID-SCAN during pass 1:
            // inserts workout 2 and writes a fresh restore marker AFTER scanGen was captured.
            every { spiedSummaries.saveAccumulatedSensorTypes(any(), eq(w1Id), any()) } answers {
                callOriginal()
                if (w2Id == -1L) {
                    w2Id = seedPowerWorkout("backfill_race_pass2", 310.0)
                    workerExec.submit {
                        DatabaseBackfillManager.markHistoricalPowerPeakBackfillRequiredAfterRestore(context)
                        midScanMarkerWritten.countDown()
                    }
                    assertTrue(midScanMarkerWritten.await(2, TimeUnit.SECONDS))
                    assertTrue("Mid-scan restore marker must exist before pass 1 completes", markerFile.exists())
                }
            }

            val updated = DatabaseBackfillManager.backfillHistoricalPowerPeaksAfterIncrementalImport(context)
            assertEquals("Generation change mid-scan must force pass 2 and backfill both workouts", 2, updated)
            assertFalse("Marker must be deleted strictly after final clean scan pass", markerFile.exists())

            summariesDb.rawQuery(
                "SELECT value FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} WHERE workoutID=? AND sensorType='POWER_PEAK_5S'",
                arrayOf(w1Id.toString())
            ).use { c ->
                assertTrue("Pass-1 workout POWER_PEAK_5S must be backfilled", c.moveToFirst())
                assertEquals(250.0, c.getDouble(0), 0.1)
            }
            summariesDb.rawQuery(
                "SELECT value FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} WHERE workoutID=? AND sensorType='POWER_PEAK_5S'",
                arrayOf(w2Id.toString())
            ).use { c ->
                assertTrue("Pass-2 concurrently restored workout POWER_PEAK_5S must be backfilled", c.moveToFirst())
                assertEquals(310.0, c.getDouble(0), 0.1)
            }
        } finally {
            workerExec.shutdownNow()
        }
    }

    // ============================================================================================
    // TST-STB-047.4: Integrity, ElevationCache, Case B Drift, Closed DB, HRV, Discovery & tr_TR Locale (G-12)
    // ============================================================================================

    @Tst("TST-STB-047.4")
    @Test
    fun elevationCache_priorityBatch_toE5Guards_and_boundedSeeding() {
        val cache = ElevationCacheDatabaseManager.getInstance(context)

        // 1. toE5 throws IllegalArgumentException on non-finite / out-of-range
        listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 180.01, -180.01).forEach { bad ->
            try {
                ElevationCacheDatabaseManager.toE5(bad)
                fail("toE5($bad) must throw IllegalArgumentException")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }

        // 2. Callers pre-validate without throwing or writing Null-Island (0, 0)
        assertEquals(-1L, cache.putElevation(Double.NaN, 9.0, 500.0))
        assertEquals(-1L, cache.putElevation(91.0, 9.0, 500.0))
        assertEquals(-1L, cache.putElevation(48.0, Double.POSITIVE_INFINITY, 500.0))
        assertEquals(-1L, cache.putElevation(48.0, 9.0, Double.NaN))
        assertEquals(-1L, cache.putElevationE5(4800000, 900000, Double.POSITIVE_INFINITY))
        assertNull(cache.getElevationItem(Double.NaN, 9.0))
        assertNull(cache.getElevationItem(48.0, 181.0))
        assertEquals(0L, cache.getCacheCount())

        // 3. putBatchElevations enforces DEM_CACHE (30) > ROUTE_SEED (20) > SEGMENT_SEED (10) on SQLite 3.19
        val latE5 = ElevationCacheDatabaseManager.toE5(48.5)
        val lonE5 = ElevationCacheDatabaseManager.toE5(9.5)
        cache.putElevationE5(latE5, lonE5, 600.0, ElevationCacheDatabaseManager.SOURCE_DEM_CACHE)
        cache.putElevationE5(latE5 + 10, lonE5 + 10, 400.0, ElevationCacheDatabaseManager.SOURCE_SEGMENT_SEED)

        val batchResult = cache.putBatchElevations(
            listOf(
                // Lower priority: MUST NOT overwrite DEM_CACHE
                ElevationCacheItem(0L, latE5, lonE5, 111.0, ElevationCacheDatabaseManager.SOURCE_ROUTE_SEED, 1000L),
                ElevationCacheItem(0L, latE5, lonE5, 222.0, ElevationCacheDatabaseManager.SOURCE_SEGMENT_SEED, 1000L),
                // Higher priority: MUST upgrade SEGMENT_SEED -> ROUTE_SEED
                ElevationCacheItem(0L, latE5 + 10, lonE5 + 10, 450.0, ElevationCacheDatabaseManager.SOURCE_ROUTE_SEED, 2000L),
                // Non-finite altitude: MUST be skipped
                ElevationCacheItem(0L, latE5 + 20, lonE5 + 20, Double.NaN, ElevationCacheDatabaseManager.SOURCE_DEM_CACHE, 2000L),
                // Brand new point: MUST insert
                ElevationCacheItem(0L, latE5 + 30, lonE5 + 30, 700.0, ElevationCacheDatabaseManager.SOURCE_DEM_CACHE, 2000L)
            )
        )
        assertEquals("Only valid upgraded/new items should count as processed", 2, batchResult)
        val demItem = cache.getElevationItem(latE5, lonE5, toleranceE5 = 0)!!
        assertEquals(ElevationCacheDatabaseManager.SOURCE_DEM_CACHE, demItem.source)
        assertEquals(600.0, demItem.altitude, 0.001)
        val upgradedItem = cache.getElevationItem(latE5 + 10, lonE5 + 10, toleranceE5 = 0)!!
        assertEquals(ElevationCacheDatabaseManager.SOURCE_ROUTE_SEED, upgradedItem.source)
        assertEquals(450.0, upgradedItem.altitude, 0.001)
        assertNull(cache.getElevationItem(latE5 + 20, lonE5 + 20, toleranceE5 = 0))
        assertEquals(700.0, cache.getElevationItem(latE5 + 30, lonE5 + 30, toleranceE5 = 0)!!.altitude, 0.001)

        // 4. Bounded streaming seedFromRoutes (skips 2D route, streams >500 points) & seedFromSegments
        val routesMgr = RoutesDatabaseManager.getInstance(context)
        val rDb = routesMgr.getDatabase()
        rDb.beginTransaction()
        try {
            rDb.execSQL("INSERT INTO routes (id, name) VALUES (1, '2D Route')")
            rDb.execSQL("INSERT INTO routes (id, name) VALUES (2, '3D Route')")
            // Route 1: 2D route with all 0.0m elevations -> skipped
            for (i in 0 until 5) {
                rDb.execSQL("INSERT INTO route_points (route_id, lat, lng, elevation) VALUES (1, ${47.0 + i * 0.001}, 8.0, 0.0)")
            }
            // Route 2: 520 valid points (> SEED_BATCH_SIZE=500)
            for (i in 0 until 520) {
                rDb.execSQL("INSERT INTO route_points (route_id, lat, lng, elevation) VALUES (2, ${48.0 + i * 0.0001}, 9.0, ${300.0 + i})")
            }
            rDb.setTransactionSuccessful()
        } finally {
            rDb.endTransaction()
        }
        val seededRoutes = cache.seedFromRoutes(routesMgr)
        assertEquals("Must stream all 520 3D route points across chunks while skipping 2D route", 520, seededRoutes)
    }

    @Tst("TST-STB-047.4")
    @Test
    fun workoutSummaries_shiftAltitudeCaseBWindowAndAvg_migrateShortWorkout_and_deleteWorkoutClosedDb() {
        val manager = WorkoutSummariesDatabaseManager.getInstance(context)
        val db = manager.database

        // 1. shiftAltitudeData Case B anchored to TIME_START over [t0Ms, t1Ms] + AVG recomputation
        // TIME_START = 2026-12-08 10:00:00 UTC -> 1796724000000 ms; 5 stream points at 0s, 20s, 40s, 60s, 80s
        val startMs = 1796724000000L
        val workoutId = db.insertOrThrow(
            WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.WORKOUT_NAME, "Case B Drift")
                put(WorkoutSummaries.FILE_BASE_NAME, "case_b_drift")
                put(WorkoutSummaries.TIME_START, "2026-12-08 10:00:00")
                put(WorkoutSummaries.ALTITUDE_STREAM, NumericalEncodingUtils.encodeDoubles(listOf(100.0, 100.0, 100.0, 100.0, 100.0)))
            }
        )
        manager.updateExtremaValue(db, workoutId, SensorType.ALTITUDE, ExtremaType.MIN, 100.0, null)
        manager.updateExtremaValue(db, workoutId, SensorType.ALTITUDE, ExtremaType.MAX, 100.0, null)
        manager.updateExtremaValue(db, workoutId, SensorType.ALTITUDE, ExtremaType.AVG, 100.0, null, 80)

        // Drift window [t0=+20s, t1=+60s], offset = +40m -> expected points: [100, 100, 120, 140, 140], avg = 120.0
        manager.shiftAltitudeData(workoutId, 40.0, startMs + 20_000L, startMs + 60_000L)

        val decoded = NumericalEncodingUtils.decodeDoubles(manager.getString(workoutId, WorkoutSummaries.ALTITUDE_STREAM)!!)
        assertEquals(5, decoded.size)
        assertEquals(100.0, decoded[0], 0.05)
        assertEquals(100.0, decoded[1], 0.05)
        assertEquals(120.0, decoded[2], 0.05)
        assertEquals(140.0, decoded[3], 0.05)
        assertEquals(140.0, decoded[4], 0.05)

        db.rawQuery(
            "SELECT ${WorkoutSummaries.VALUE}, ${WorkoutSummaries.COUNT} FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} " +
                "WHERE workoutID=? AND sensorType='ALTITUDE' AND extremumType='AVG'",
            arrayOf(workoutId.toString())
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Case B must recompute AVG altitude", 120.0, c.getDouble(0), 0.1)
            assertEquals("Existing AVG count must be preserved", 80, c.getInt(1))
        }

        // 2. migrateOneWorkout on < 20s (5-row) workout must sample row 0
        val shortBase = "short_5s_workout"
        val shortId = db.insertOrThrow(
            WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.FILE_BASE_NAME, shortBase)
                put(WorkoutSummaries.MAP_POLYLINE, "")
                put(WorkoutSummaries.ALTITUDE_STREAM, "")
                put(WorkoutSummaries.DISTANCE_STREAM, "")
            }
        )
        val samplesDb = WorkoutSamplesDatabaseManager.getInstance(context).database
        val sampleTable = WorkoutSamplesDatabaseManager.getTableName(shortBase)
        samplesDb.execSQL("CREATE TABLE $sampleTable (_id INTEGER PRIMARY KEY AUTOINCREMENT, LATITUDE REAL, LONGITUDE REAL, ALTITUDE REAL, DISTANCE_m REAL)")
        for (i in 0 until 5) {
            samplesDb.execSQL("INSERT INTO $sampleTable (LATITUDE, LONGITUDE, ALTITUDE, DISTANCE_m) VALUES (${48.0 + i * 0.001}, 9.0, ${200.0 + i}, ${i * 5.0})")
        }
        WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.migrateOneWorkout(context, db, shortId, shortBase)
        val migratedAlt = manager.getString(shortId, WorkoutSummaries.ALTITUDE_STREAM)
        assertFalse("Short < 20s workout must populate ALTITUDE_STREAM from row 0", migratedAlt.isNullOrEmpty())
        assertEquals(200.0, NumericalEncodingUtils.decodeDoubles(migratedAlt!!).first(), 0.05)

        // 3. deleteWorkout returns false and preserves photo files when DB is closed
        val photoDir = WorkoutPhotoManager.getWorkoutPhotosDir(context, shortId)
        val photoFile = File(photoDir, "keep_me.jpg").apply { writeText("keep") }
        val closedDb = context.openOrCreateDatabase("v38_target.db", Context.MODE_PRIVATE, null)
        closedDb.close()
        val closedManager = object : WorkoutSummariesDatabaseManager(context) {
            override val database: SQLiteDatabase
                get() = closedDb
        }
        assertFalse("Closed DB deleteWorkout must return false", closedManager.deleteWorkout(shortId))
        assertTrue("Closed DB deleteWorkout must NOT delete photo files", photoFile.exists())
        photoFile.delete()
    }

    @Tst("TST-STB-047.4")
    @Test
    fun knownLocations_hrvReadiness_and_sportDiscovery_integrityGuards() {
        // 1. KnownLocationsDatabaseManager rejects +/-Infinity altitudes
        val locationsMgr = KnownLocationsDatabaseManager.getInstance(context)
        locationsMgr.learnLocation(LatLng(48.1, 9.1), Double.POSITIVE_INFINITY, ExtremaType.START)
        locationsMgr.learnLocation(LatLng(48.2, 9.2), Double.NEGATIVE_INFINITY, ExtremaType.START)
        assertTrue("Non-finite learnLocation must not persist any row", locationsMgr.allLocations.isEmpty())

        locationsMgr.recordWorkoutStart(LatLng(48.3, 9.3), Double.POSITIVE_INFINITY)
        val created = locationsMgr.getMyLocation(LatLng(48.3, 9.3))
        assertNotNull(created)
        assertEquals("Infinite altitude in recordWorkoutStart must fall back to 0.0 (not Long.MAX_VALUE)", 0.0, created!!.altitude, 0.001)
        assertEquals(ElevationSource.LEGACY_RAW, created.source)

        // 2. HrvReadinessCalculator filters NaN / +/-Infinity lnRmssd (never classifies as OPTIMAL)
        val targetDate = LocalDate.of(2026, 12, 8)
        val poisonedEntries = (0 until 20).map { offset ->
            val d = targetDate.minusDays(offset.toLong())
            HrvReadinessEntry(
                id = offset.toLong() + 1L,
                dateIso = d.toString(),
                timezoneId = "UTC",
                timestampMs = 1796724000000L - offset * 86_400_000L,
                posture = HrvPosture.SUPINE,
                rmssdMs = 50.0,
                lnRmssd = if (offset % 2 == 0) Double.NaN else Double.POSITIVE_INFINITY,
                restingHrBpm = 55,
                sdnnMs = 60.0,
                artifactRatePct = 1.0,
                durationSec = 180,
                isPrimaryForDay = true,
                sensorModality = HrvSensorModality.ECG
            )
        }
        val hrvResult = HrvReadinessCalculator.calculateReadiness(targetDate.toString(), HrvPosture.SUPINE, poisonedEntries)
        assertEquals("All non-finite HRV entries must be excluded -> CALIBRATING", ReadinessStatus.CALIBRATING, hrvResult.status)
        assertEquals(0, hrvResult.n60d)
        assertEquals(0, hrvResult.n7d)

        // 3. EquipmentAndSportTypeDiscoveryManager empty sport list safety + single getLinkedSportTypeIds call
        val sportMgr = mockk<SportTypeDatabaseManager>()
        val equipHelper = mockk<EquipmentDbHelper>(relaxed = true)
        val linkHelper = mockk<SportTypeEquipmentLinkManager>(relaxed = true)
        every { sportMgr.getSportTypesIdList(any<BSportType>()) } returns emptyList()
        every { sportMgr.getSportTypesIdList(any<BSportType>(), any()) } returns emptyList()

        val discovery = spyk(
            EquipmentAndSportTypeDiscoveryManager(
                context = context,
                sportTypeManager = sportMgr,
                activeDevicesHelper = mockk(relaxed = true),
                equipmentDbHelper = equipHelper,
                sportTypeEquipmentLinkHelper = linkHelper,
                workoutSummariesManager = mockk(relaxed = true)
            )
        )
        every { discovery.getLinkedSportTypeIds(any<Set<Long>>()) } returns emptySet()

        assertEquals(
            BANALService.getDefaultSportTypeId(),
            discovery.resolveSportType(emptySet(), BSportType.BIKE, 5.0)
        )

        every { discovery.getLinkedSportTypeIds(setOf(10L)) } returns setOf(7L)
        assertEquals(7L, discovery.resolveSportType(setOf(10L), BSportType.BIKE))
        verify(exactly = 1) { discovery.getLinkedSportTypeIds(setOf(10L)) }

        every { discovery.getLinkedSportTypeIds(setOf(20L)) } returns emptySet()
        assertEquals(
            BANALService.getDefaultSportTypeId(),
            discovery.resolveSportType(setOf(20L), BSportType.BIKE)
        )
    }

    @Tst("TST-STB-047.4")
    @Test
    fun localeRootNormalization_turkishLocale_preventsDottedICorruptionAcrossAllFiveFiles() {
        val originalLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))

            // 1. WorkoutSource.kt
            assertEquals(WorkoutSource.FIT, WorkoutSource.fromString("fit"))
            assertEquals(WorkoutSource.FIT, WorkoutSource.fromString("FIT"))

            // 2. WheelPosition.kt
            assertEquals(WheelPosition.FRONT, WheelPosition.fromString("front"))
            assertEquals(WheelPosition.UNSPECIFIED, WheelPosition.fromString("unspecified"))

            // 3. WorkoutClusterSimilarityMath.kt ("I" in tr_TR lowercases to dotless 'ı' without Locale.ROOT!)
            assertEquals("bike ride", WorkoutClusterSimilarityMath.normalizeComparisonName("BIKE Ride #2"))

            // 4. EquipmentReconciliationHelper.kt ("BIKE" stored in StravaId vs "bike" in Name)
            val eqDb = context.openOrCreateDatabase("equip_v6_reconcile.db", Context.MODE_PRIVATE, null)
            try {
                EquipmentDbHelper(context).onCreate(eqDb)
                eqDb.execSQL("INSERT INTO ${EquipmentDbHelper.EQUIPMENT} (_id, Name, SportType, FrameType, StravaName, StravaId) VALUES (1, 'bike', 'BIKE', 3, 'bike', 'BIKE')")
                eqDb.execSQL("INSERT INTO ${EquipmentDbHelper.EQUIPMENT} (_id, Name, SportType, FrameType, StravaName, StravaId) VALUES (2, 'BIKE', 'BIKE', 3, 'BIKE', 'b9999')")
                val pruned = EquipmentReconciliationHelper.reconcileDuplicates(context, eqDb, null, null)
                assertEquals(1, pruned)
                eqDb.rawQuery("SELECT StravaId FROM ${EquipmentDbHelper.EQUIPMENT} WHERE _id=1", null).use { c ->
                    assertTrue(c.moveToFirst())
                    assertEquals("Bogus 'BIKE' StravaId must be filtered under tr_TR leaving authentic 'b9999'", "b9999", c.getString(0))
                }
            } finally {
                eqDb.close()
            }

            // 5. WorkoutClusterRepository.kt indoor candidate sorting under tr_TR
            val clusterDb = WorkoutClusterDatabaseManager.getInstance(context)
            clusterDb.insertCluster(
                WorkoutCluster(
                    name = "Indoor Spin",
                    probableSportId = 1L,
                    startLat = 0.0,
                    startLng = 0.0,
                    endLat = 0.0,
                    endLng = 0.0,
                    maxDispLat = 0.0,
                    maxDispLng = 0.0,
                    refDistance = 0.0,
                    hitCount = 1,
                    bSportType = BSportType.BIKE
                )
            )
            clusterDb.insertCluster(
                WorkoutCluster(
                    name = "interval",
                    probableSportId = 1L,
                    startLat = 0.0,
                    startLng = 0.0,
                    endLat = 0.0,
                    endLng = 0.0,
                    maxDispLat = 0.0,
                    maxDispLng = 0.0,
                    refDistance = 0.0,
                    hitCount = 1,
                    bSportType = BSportType.BIKE
                )
            )
            val repo = WorkoutClusterRepository.getInstance(context)
            val indoorWorkout = mockk<com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData>(relaxed = true)
            every { indoorWorkout.startLatLng } returns null
            every { indoorWorkout.endLatLng } returns null
            every { indoorWorkout.maxDisplacementLatLng } returns null
            every { indoorWorkout.bSportType } returns BSportType.BIKE

            val candidates = repo.getCandidateClustersForWorkout(indoorWorkout)
            assertEquals(2, candidates.size)
            assertEquals("Indoor Spin", candidates[0].first.name)
            assertEquals("interval", candidates[1].first.name)
        } finally {
            Locale.setDefault(originalLocale)
        }
    }
}
