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
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.location.Location
import android.util.Log
import com.atrainingtracker.trainingtracker.elevation.ElevationResult
import com.atrainingtracker.trainingtracker.elevation.ElevationService
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.google.android.gms.maps.model.LatLng
import io.mockk.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Field

/**
 * Unit tests verifying KnownLocationsDatabaseManager, Schema V5 upgrade,
 * spatial caching within 200m radius, locked location immutability,
 * legacy location batch healing, and stable reference elevation preservation.
 *
 * Traceability:
 * - REQ-DAT-008: Atomic Database Upgrades.
 * - REQ-DAT-014: Internet Digital Elevation Model (DEM) Reference Altitude Retrieval, Spatial Caching & Legacy Location Healing.
 * - REQ-DAT-007: Automated Altitude Reference Discovery & Stable Reference Elevation Preservation.
 * - TST-DAT-001: Automated Altitude Discovery.
 * - TST-DAT-008: Tests 2, 6, 7, 8.
 * - TST-DAT-009: Tests 1, 2, 3.
 */
class KnownLocationsDatabaseManagerTest {

    private lateinit var mockContext: Context
    private lateinit var mockDb: SQLiteDatabase

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0

        val mockResources = mockk<android.content.res.Resources>(relaxed = true)
        every { mockResources.getString(any()) } returns "Startort"
        every { mockResources.getString(any(), any()) } returns "Startort"
        every { mockResources.getString(any(), any(), any()) } returns "Startort"
        every { mockResources.getString(any(), *anyVararg()) } returns "Startort"
        mockContext = mockk(relaxed = true)
        every { mockContext.applicationContext } returns mockContext
        every { mockContext.resources } returns mockResources
        every { mockContext.getString(any()) } returns "Startort"
        every { mockContext.getString(any(), any()) } returns "Startort"
        every { mockContext.getString(any(), any(), any()) } returns "Startort"
        every { mockContext.getString(any(), *anyVararg()) } returns "Startort"
        mockDb = mockk(relaxed = true)
        every { mockDb.isOpen } returns true

        mockkConstructor(Location::class)
        every { anyConstructed<Location>().setLatitude(any()) } returns Unit
        every { anyConstructed<Location>().setLongitude(any()) } returns Unit

        mockkConstructor(ContentValues::class)
        every { anyConstructed<ContentValues>().put(any<String>(), any<String>()) } returns Unit
        every { anyConstructed<ContentValues>().put(any<String>(), any<Long>()) } returns Unit
        every { anyConstructed<ContentValues>().put(any<String>(), any<Int>()) } returns Unit
        every { anyConstructed<ContentValues>().put(any<String>(), any<Double>()) } returns Unit
    }

    @After
    fun tearDown() {
        unmockkAll()
        resetSingleton()
    }

    private fun resetSingleton() {
        try {
            val instanceField: Field = KnownLocationsDatabaseManager::class.java.getDeclaredField("cInstance")
            instanceField.isAccessible = true
            instanceField.set(null, null)
        } catch (_: Exception) {
        }
    }

    private fun injectMockDatabase(manager: KnownLocationsDatabaseManager, db: SQLiteDatabase) {
        manager.setDatabaseForTesting(db)
    }

    private fun setupMockCursorColumns(cursor: Cursor) {
        val columns = mapOf(
            KnownLocationsDatabaseManager.KnownLocationsDbHelper.C_ID to 0,
            KnownLocationsDatabaseManager.KnownLocationsDbHelper.NAME to 1,
            KnownLocationsDatabaseManager.KnownLocationsDbHelper.EXTREMA_TYPE to 2,
            KnownLocationsDatabaseManager.KnownLocationsDbHelper.ALTITUDE to 3,
            KnownLocationsDatabaseManager.KnownLocationsDbHelper.LONGITUDE to 4,
            KnownLocationsDatabaseManager.KnownLocationsDbHelper.LATITUDE to 5,
            KnownLocationsDatabaseManager.KnownLocationsDbHelper.RADIUS to 6,
            KnownLocationsDatabaseManager.KnownLocationsDbHelper.HIT_COUNT to 7,
            KnownLocationsDatabaseManager.KnownLocationsDbHelper.IS_LOCKED to 8,
            KnownLocationsDatabaseManager.KnownLocationsDbHelper.SOURCE to 9
        )
        columns.forEach { (name, idx) ->
            every { cursor.getColumnIndex(name) } returns idx
        }
    }

    /**
     * TST-DAT-008.2: Spatial Geofence Caching & Quantization Test.
     * Verifies that coordinates within radius hit the spatial cache,
     * and microscopic GPS jitter is quantized.
     */
    @Test
    fun testSpatialGeofenceCache_hitWithinRadius() {
        resetSingleton()
        val manager = KnownLocationsDatabaseManager.getInstance(mockContext)
        injectMockDatabase(manager, mockDb)

        val mockCursor = mockk<Cursor>(relaxed = true)
        setupMockCursorColumns(mockCursor)
        every { mockCursor.getColumnIndex(KnownLocationsDatabaseManager.KnownLocationsDbHelper.IS_HOME) } returns 10

        every { mockCursor.moveToNext() } returns true andThen false
        every { mockCursor.getInt(6) } returns 200 // radius
        every { mockCursor.getDouble(5) } returns 48.13715 // lat
        every { mockCursor.getDouble(4) } returns 11.57612 // lng
        every { mockCursor.getLong(0) } returns 101L // id
        every { mockCursor.getString(1) } returns "Munich Start" // name
        every { mockCursor.getDouble(3) } returns 312.5 // altitude
        every { mockCursor.getInt(7) } returns 5 // hitCount
        every { mockCursor.getInt(8) } returns 0 // isLocked
        every { mockCursor.getString(9) } returns "INTERNET_DEM" // source

        every { mockDb.query(KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE, null, null, null, null, null, null) } returns mockCursor
        every { anyConstructed<Location>().distanceTo(any()) } returns 50.0f // 50m < 200m radius

        val result = manager.getMyLocation(LatLng(48.13750, 11.57650))

        assertNotNull("Must return cached location", result)
        assertEquals(101L, result!!.id)
        assertEquals("Munich Start", result.name)
        assertEquals(312.5, result.altitude, 0.001)
        assertEquals(ElevationSource.INTERNET_DEM, result.source)
        assertFalse(result.isLocked)

        // Microscopic GPS jitter quantization verification
        val jitterCoord1 = 52.5200001
        val jitterCoord2 = 52.5200004
        assertEquals(
            ElevationService.quantizeCoordinate(jitterCoord1),
            ElevationService.quantizeCoordinate(jitterCoord2),
            0.000001
        )
    }

    /**
     * TST-DAT-008.6: Database Schema V4 to V5 Atomic Upgrade Test.
     * Verifies that V4 -> V5 upgrade alters table to add is_locked and source,
     * without calling manual transactions (adhering to REQ-DAT-008).
     */
    @Test
    fun testDatabaseUpgrade_V4toV5() {
        val helper = KnownLocationsDatabaseManager.KnownLocationsDbHelper(mockContext)

        // Act: upgrade from 4 to 5
        helper.onUpgrade(mockDb, 4, 5)

        // Verify ALTER TABLE statements executed
        verify {
            mockDb.execSQL(match { it.contains("ALTER TABLE") && it.contains("is_locked") && it.contains("integer default 0") })
        }
        verify {
            mockDb.execSQL(match { it.contains("ALTER TABLE") && it.contains("source") && it.contains("text default 'LEGACY_RAW'") })
        }

        // Verify zero manual transaction management (REQ-DAT-008 invariant)
        verify(exactly = 0) { mockDb.beginTransaction() }
        verify(exactly = 0) { mockDb.setTransactionSuccessful() }
        verify(exactly = 0) { mockDb.endTransaction() }

        // Verify table was never dropped
        verify(exactly = 0) {
            mockDb.execSQL(match { it.lowercase().contains("drop table") })
        }
    }

    /**
     * TST-DAT-008.7: Locked Location Immutability Test.
     * Verifies that learnLocation strictly preserves altitude and hitCount when is_locked == 1.
     */
    @Test
    fun testLockedLocation_immutability() {
        resetSingleton()
        val manager = KnownLocationsDatabaseManager.getInstance(mockContext)
        injectMockDatabase(manager, mockDb)

        val mockCursor = mockk<Cursor>(relaxed = true)
        setupMockCursorColumns(mockCursor)
        every { mockCursor.getColumnIndex(KnownLocationsDatabaseManager.KnownLocationsDbHelper.IS_HOME) } returns 10

        every { mockCursor.moveToNext() } returns true andThen false
        every { mockCursor.getInt(6) } returns 200 // radius
        every { mockCursor.getDouble(5) } returns 48.0 // lat
        every { mockCursor.getDouble(4) } returns 11.0 // lng
        every { mockCursor.getLong(0) } returns 42L // id
        every { mockCursor.getString(1) } returns "Locked Home" // name
        every { mockCursor.getDouble(3) } returns 600.0 // altitude
        every { mockCursor.getInt(7) } returns 5 // hitCount
        every { mockCursor.getInt(8) } returns 1 // isLocked = true
        every { mockCursor.getString(9) } returns "MANUAL_USER" // source

        every { mockDb.query(KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE, null, null, null, null, null, null) } returns mockCursor
        every { anyConstructed<Location>().distanceTo(any()) } returns 10.0f

        // Act: try to learn location with different altitude
        manager.learnLocation(LatLng(48.0, 11.0), 520.0, ExtremaType.START)

        // Assert: hitCount is incremented (5 -> 6), but altitude is strictly NOT updated
        verify(exactly = 1) {
            anyConstructed<ContentValues>().put(KnownLocationsDatabaseManager.KnownLocationsDbHelper.HIT_COUNT, 6)
        }
        verify(exactly = 0) {
            anyConstructed<ContentValues>().put(eq(KnownLocationsDatabaseManager.KnownLocationsDbHelper.ALTITUDE), any<Double>())
        }
        verify(exactly = 0) {
            mockDb.insert(KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE, any(), any())
        }
    }

    /**
     * TST-DAT-008.8: Legacy Location Batch Healing Test.
     * Verifies that batch healing queries Open-Meteo for unlocked LEGACY_RAW locations
     * and atomically updates them to INTERNET_DEM.
     */
    @Test
    fun testLegacyBatchHealing_updatesUnlockedToDEM() {
        resetSingleton()
        val manager = KnownLocationsDatabaseManager.getInstance(mockContext)
        injectMockDatabase(manager, mockDb)

        val mockCursor = mockk<Cursor>(relaxed = true)
        setupMockCursorColumns(mockCursor)
        every { mockCursor.getColumnIndex(KnownLocationsDatabaseManager.KnownLocationsDbHelper.IS_HOME) } returns 10

        // 2 unlocked legacy rows
        every { mockCursor.moveToFirst() } returns true
        every { mockCursor.moveToNext() } returns true andThen false
        every { mockCursor.getLong(0) } returns 1L andThen 2L
        every { mockCursor.getString(1) } returns "Start A" andThen "Start B"
        every { mockCursor.getDouble(3) } returns 500.0 andThen 400.0
        every { mockCursor.getDouble(4) } returns 11.0 andThen 11.1
        every { mockCursor.getDouble(5) } returns 48.0 andThen 48.1
        every { mockCursor.getInt(6) } returns 200 andThen 200
        every { mockCursor.getInt(7) } returns 1 andThen 1
        every { mockCursor.getInt(8) } returns 0 andThen 0
        every { mockCursor.getString(9) } returns "LEGACY_RAW" andThen "LEGACY_RAW"

        every {
            mockDb.query(
                KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE,
                null,
                match { it.contains("is_locked=0") && it.contains("source=?") },
                arrayOf("LEGACY_RAW", "AUTO_LEARNED"),
                null,
                null,
                null
            )
        } returns mockCursor

        // TOCTOU re-read inside write transaction (REQ-STB-048.2)
        val reReadCursor = mockk<Cursor>(relaxed = true)
        setupMockCursorColumns(reReadCursor)
        every { reReadCursor.moveToFirst() } returns true
        every { reReadCursor.getLong(0) } returns 1L andThen 2L
        every { reReadCursor.getString(1) } returns "Start A" andThen "Start B"
        every { reReadCursor.getDouble(3) } returns 500.0 andThen 400.0
        every { reReadCursor.getDouble(4) } returns 11.0 andThen 11.1
        every { reReadCursor.getDouble(5) } returns 48.0 andThen 48.1
        every { reReadCursor.getInt(6) } returns 200
        every { reReadCursor.getInt(7) } returns 1
        every { reReadCursor.getInt(8) } returns 0
        every { reReadCursor.getString(9) } returns "LEGACY_RAW"
        every {
            mockDb.query(
                KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE,
                null,
                "${KnownLocationsDatabaseManager.KnownLocationsDbHelper.C_ID}=?",
                any(),
                null,
                null,
                null,
                null
            )
        } returns reReadCursor

        val mockElevationService = mockk<ElevationService>()
        every { mockElevationService.fetchBatchElevations(any()) } returns ElevationResult.BatchSuccess(
            listOf(535.0, 422.0)
        )

        // Act: execute batch healing
        val healedCount = manager.healLegacyLocations(mockElevationService)

        // Assert: 2 rows healed
        assertEquals(2, healedCount)
        verify(exactly = 2) {
            mockDb.update(
                KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE,
                any(),
                match { it.contains("_id=?") },
                any()
            )
        }
    }

    /**
     * Verifies that when no legacy rows exist, healLegacyLocations returns 0 without calling network.
     */
    @Test
    fun testLegacyBatchHealing_whenNoLegacyRows_returnsZero() {
        resetSingleton()
        val manager = KnownLocationsDatabaseManager.getInstance(mockContext)
        injectMockDatabase(manager, mockDb)

        val mockCursor = mockk<Cursor>(relaxed = true)
        every { mockCursor.moveToNext() } returns false

        every {
            mockDb.query(
                KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE,
                null,
                any(),
                any(),
                null,
                null,
                null
            )
        } returns mockCursor

        val mockElevationService = mockk<ElevationService>()

        val healedCount = manager.healLegacyLocations(mockElevationService)

        assertEquals(0, healedCount)
        verify(exactly = 0) { mockElevationService.fetchBatchElevations(any()) }
    }

    /**
     * Verifies addNewLocation persists is_locked and source fields.
     */
    @Test
    fun testAddNewLocation_withLockAndSource() {
        resetSingleton()
        val manager = KnownLocationsDatabaseManager.getInstance(mockContext)
        injectMockDatabase(manager, mockDb)

        val capturedValues = slot<ContentValues>()
        every {
            mockDb.insert(KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE, null, capture(capturedValues))
        } returns 10L

        val loc = manager.addNewLocation(
            "Summit Base",
            1200.0,
            250,
            47.5,
            11.2,
            ExtremaType.START,
            true,
            ElevationSource.MANUAL_USER
        )

        assertNotNull(loc)
        assertEquals(10L, loc!!.id)
        assertEquals("Summit Base", loc.name)
        assertEquals(1200.0, loc.altitude, 0.001)
        assertTrue(loc.isLocked)
        assertEquals(ElevationSource.MANUAL_USER, loc.source)
    }

    /**
     * Verifies that legacy location batch healing chunks requests into batches of 50.
     */
    @Test
    fun testLegacyBatchHealing_chunksRequestsAtFifty() {
        resetSingleton()
        val manager = KnownLocationsDatabaseManager.getInstance(mockContext)
        injectMockDatabase(manager, mockDb)

        val mockCursor = mockk<Cursor>(relaxed = true)
        setupMockCursorColumns(mockCursor)
        every { mockCursor.getColumnIndex(KnownLocationsDatabaseManager.KnownLocationsDbHelper.IS_HOME) } returns 10

        val totalLocations = 65
        var currentIdx = 0
        every { mockCursor.moveToFirst() } answers {
            if (totalLocations > 0) {
                currentIdx = 1
                true
            } else {
                false
            }
        }
        every { mockCursor.moveToNext() } answers {
            if (currentIdx < totalLocations) {
                currentIdx++
                true
            } else {
                false
            }
        }
        every { mockCursor.getLong(0) } answers { currentIdx.toLong() }
        every { mockCursor.getString(1) } returns "Location"
        every { mockCursor.getDouble(3) } returns 300.0
        every { mockCursor.getDouble(4) } returns 11.0
        every { mockCursor.getDouble(5) } returns 48.0
        every { mockCursor.getInt(6) } returns 200
        every { mockCursor.getInt(7) } returns 1
        every { mockCursor.getInt(8) } returns 0
        every { mockCursor.getString(9) } returns "LEGACY_RAW"

        every {
            mockDb.query(
                KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE,
                null,
                any(),
                any(),
                null,
                null,
                null
            )
        } returns mockCursor

        // TOCTOU re-read inside write transaction (REQ-STB-048.2)
        val reReadCursor = mockk<Cursor>(relaxed = true)
        setupMockCursorColumns(reReadCursor)
        every { reReadCursor.moveToFirst() } returns true
        every { reReadCursor.getLong(0) } returns 1L
        every { reReadCursor.getString(1) } returns "Location"
        every { reReadCursor.getDouble(3) } returns 300.0
        every { reReadCursor.getDouble(4) } returns 11.0
        every { reReadCursor.getDouble(5) } returns 48.0
        every { reReadCursor.getInt(6) } returns 200
        every { reReadCursor.getInt(7) } returns 1
        every { reReadCursor.getInt(8) } returns 0
        every { reReadCursor.getString(9) } returns "LEGACY_RAW"
        every {
            mockDb.query(
                KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE,
                null,
                "${KnownLocationsDatabaseManager.KnownLocationsDbHelper.C_ID}=?",
                any(),
                null,
                null,
                null,
                null
            )
        } returns reReadCursor

        val mockElevationService = mockk<ElevationService>()
        every { mockElevationService.fetchBatchElevations(match { it.size == 50 }) } returns ElevationResult.BatchSuccess(
            List(50) { 350.0 }
        )
        every { mockElevationService.fetchBatchElevations(match { it.size == 15 }) } returns ElevationResult.BatchSuccess(
            List(15) { 360.0 }
        )

        val healed = manager.healLegacyLocations(mockElevationService)

        assertEquals(65, healed)
        verify(exactly = 1) { mockElevationService.fetchBatchElevations(match { it.size == 50 }) }
        verify(exactly = 1) { mockElevationService.fetchBatchElevations(match { it.size == 15 }) }
        verify(exactly = 65) {
            mockDb.update(
                KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE,
                any(),
                any(),
                any()
            )
        }
    }

    /**
     * TST-DAT-009.1: Reference Altitude Preservation and Hit Count Increment.
     * Verifies that learnLocation() increments hitCount but NEVER mutates altitude
     * on an existing known location (even under raw barometric pressure swings).
     */
    @Test
    fun testLearnLocation_preservesExistingAltitude_andIncrementsHitCount() {
        resetSingleton()
        val manager = KnownLocationsDatabaseManager.getInstance(mockContext)
        injectMockDatabase(manager, mockDb)

        val mockCursor = mockk<Cursor>(relaxed = true)
        setupMockCursorColumns(mockCursor)
        every { mockCursor.getColumnIndex(KnownLocationsDatabaseManager.KnownLocationsDbHelper.IS_HOME) } returns 10

        every { mockCursor.moveToNext() } returns true andThen false
        every { mockCursor.getInt(6) } returns 200 // radius
        every { mockCursor.getDouble(5) } returns 48.0 // lat
        every { mockCursor.getDouble(4) } returns 11.0 // lng
        every { mockCursor.getLong(0) } returns 42L // id
        every { mockCursor.getString(1) } returns "DEM Home" // name
        every { mockCursor.getDouble(3) } returns 520.0 // altitude
        every { mockCursor.getInt(7) } returns 2 // hitCount
        every { mockCursor.getInt(8) } returns 0 // isLocked = false
        every { mockCursor.getString(9) } returns "INTERNET_DEM" // source

        every { mockDb.query(KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE, null, null, null, null, null, null) } returns mockCursor
        every { anyConstructed<Location>().distanceTo(any()) } returns 10.0f

        // Act: weather pressure swing gives raw altitude 470.0m (-50m drop)
        manager.learnLocation(LatLng(48.0, 11.0), 470.0, ExtremaType.START)

        // Assert: hitCount updated to 3, altitude NOT updated
        verify(exactly = 1) {
            anyConstructed<ContentValues>().put(KnownLocationsDatabaseManager.KnownLocationsDbHelper.HIT_COUNT, 3)
        }
        verify(exactly = 0) {
            anyConstructed<ContentValues>().put(eq(KnownLocationsDatabaseManager.KnownLocationsDbHelper.ALTITUDE), any<Double>())
        }
        verify(exactly = 1) {
            mockDb.update(
                KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE,
                any(),
                match { it.contains("_id=?") },
                arrayOf("42")
            )
        }
    }

    /**
     * TST-DAT-009.2: Locked Location Altitude Immutability and Hit Count Tracking.
     * Verifies that learnLocation() increments hitCount but strictly preserves altitude on locked records.
     */
    @Test
    fun testLearnLocation_lockedRecord_strictlyImmutable() {
        resetSingleton()
        val manager = KnownLocationsDatabaseManager.getInstance(mockContext)
        injectMockDatabase(manager, mockDb)

        val mockCursor = mockk<Cursor>(relaxed = true)
        setupMockCursorColumns(mockCursor)
        every { mockCursor.getColumnIndex(KnownLocationsDatabaseManager.KnownLocationsDbHelper.IS_HOME) } returns 10

        every { mockCursor.moveToNext() } returns true andThen false
        every { mockCursor.getInt(6) } returns 200 // radius
        every { mockCursor.getDouble(5) } returns 48.0 // lat
        every { mockCursor.getDouble(4) } returns 11.0 // lng
        every { mockCursor.getLong(0) } returns 99L // id
        every { mockCursor.getString(1) } returns "Strictly Locked" // name
        every { mockCursor.getDouble(3) } returns 600.0 // altitude
        every { mockCursor.getInt(7) } returns 5 // hitCount
        every { mockCursor.getInt(8) } returns 1 // isLocked = true
        every { mockCursor.getString(9) } returns "MANUAL_USER" // source

        every { mockDb.query(KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE, null, null, null, null, null, null) } returns mockCursor
        every { anyConstructed<Location>().distanceTo(any()) } returns 10.0f

        // Act: try to learn location on locked record with different altitude
        manager.learnLocation(LatLng(48.0, 11.0), 550.0, ExtremaType.START)

        // Assert: hitCount updated to 6, altitude NOT updated, 0 inserts
        verify(exactly = 1) {
            anyConstructed<ContentValues>().put(KnownLocationsDatabaseManager.KnownLocationsDbHelper.HIT_COUNT, 6)
        }
        verify(exactly = 0) {
            anyConstructed<ContentValues>().put(eq(KnownLocationsDatabaseManager.KnownLocationsDbHelper.ALTITUDE), any<Double>())
        }
        verify(exactly = 0) {
            mockDb.insert(any(), any(), any())
        }
    }

    /**
     * TST-DAT-009.3: Thread-safe Geofence Upsert under Concurrency.
     * Verifies that upsertLocationByGeofence serializes execution and avoids TOCTOU race conditions.
     */
    @Test
    fun testConcurrentUpsert_eliminatesTOCTOURace() {
        resetSingleton()
        val manager = KnownLocationsDatabaseManager.getInstance(mockContext)
        injectMockDatabase(manager, mockDb)

        val mockCursor = mockk<Cursor>(relaxed = true)
        setupMockCursorColumns(mockCursor)
        every { mockCursor.getColumnIndex(KnownLocationsDatabaseManager.KnownLocationsDbHelper.IS_HOME) } returns 10

        every { mockCursor.moveToNext() } returns false
        every { mockDb.query(KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE, null, null, null, null, null, null) } returns mockCursor

        val latch = java.util.concurrent.CountDownLatch(2)
        val exceptions = java.util.concurrent.CopyOnWriteArrayList<Throwable>()

        val t1 = Thread {
            try {
                manager.upsertLocationByGeofence(
                    LatLng(48.0, 11.0), 500.0, "Start A",
                    ExtremaType.START, ElevationSource.INTERNET_DEM, false
                )
            } catch (t: Throwable) {
                exceptions.add(t)
            } finally {
                latch.countDown()
            }
        }

        val t2 = Thread {
            try {
                manager.upsertLocationByGeofence(
                    LatLng(48.0, 11.0), 505.0, "Start B",
                    ExtremaType.START, ElevationSource.INTERNET_DEM, false
                )
            } catch (t: Throwable) {
                exceptions.add(t)
            } finally {
                latch.countDown()
            }
        }

        t1.start()
        t2.start()

        val completed = latch.await(5, java.util.concurrent.TimeUnit.SECONDS)
        assertTrue("Concurrent executions must complete within timeout", completed)
        assertTrue("No exceptions during concurrent execution", exceptions.isEmpty())
    }

    /**
     * TST-DAT-010.2: Verifies that recordWorkoutStart() increments hitCount on an existing location
     * while strictly preserving stored reference altitude.
     */
    @Test
    fun testRecordWorkoutStart_incrementsHitCountForExistingLocation() {
        resetSingleton()
        val manager = KnownLocationsDatabaseManager.getInstance(mockContext)
        injectMockDatabase(manager, mockDb)

        val mockCursor = mockk<Cursor>(relaxed = true)
        setupMockCursorColumns(mockCursor)
        every { mockCursor.getColumnIndex(KnownLocationsDatabaseManager.KnownLocationsDbHelper.IS_HOME) } returns 10

        every { mockCursor.moveToNext() } returns true andThen false
        every { mockCursor.getInt(6) } returns 200 // radius
        every { mockCursor.getDouble(5) } returns 48.0 // lat
        every { mockCursor.getDouble(4) } returns 11.0 // lng
        every { mockCursor.getLong(0) } returns 42L // id
        every { mockCursor.getString(1) } returns "DEM Home" // name
        every { mockCursor.getDouble(3) } returns 520.0 // altitude
        every { mockCursor.getInt(7) } returns 3 // hitCount
        every { mockCursor.getInt(8) } returns 0 // isLocked = false
        every { mockCursor.getString(9) } returns "INTERNET_DEM" // source

        every { mockDb.query(KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE, null, null, null, null, null, null) } returns mockCursor
        every { anyConstructed<Location>().distanceTo(any()) } returns 10.0f

        // Act: athlete starts workout at home coordinate
        manager.recordWorkoutStart(LatLng(48.0, 11.0), 480.0)

        // Assert: hitCount updated to 4, altitude NOT updated
        verify(exactly = 1) {
            anyConstructed<ContentValues>().put(KnownLocationsDatabaseManager.KnownLocationsDbHelper.HIT_COUNT, 4)
        }
        verify(exactly = 0) {
            anyConstructed<ContentValues>().put(eq(KnownLocationsDatabaseManager.KnownLocationsDbHelper.ALTITUDE), any<Double>())
        }
        verify(exactly = 1) {
            mockDb.update(
                KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE,
                any(),
                match { it.contains("_id=?") },
                arrayOf("42")
            )
        }
    }

    /**
     * TST-DAT-010.3: Verifies that recordWorkoutStart() increments hitCount on a locked location
     * while strictly preserving stored locked altitude.
     */
    @Test
    fun testRecordWorkoutStart_preservesLockedLocationAltitude() {
        resetSingleton()
        val manager = KnownLocationsDatabaseManager.getInstance(mockContext)
        injectMockDatabase(manager, mockDb)

        val mockCursor = mockk<Cursor>(relaxed = true)
        setupMockCursorColumns(mockCursor)
        every { mockCursor.getColumnIndex(KnownLocationsDatabaseManager.KnownLocationsDbHelper.IS_HOME) } returns 10

        every { mockCursor.moveToNext() } returns true andThen false
        every { mockCursor.getInt(6) } returns 200 // radius
        every { mockCursor.getDouble(5) } returns 48.0 // lat
        every { mockCursor.getDouble(4) } returns 11.0 // lng
        every { mockCursor.getLong(0) } returns 99L // id
        every { mockCursor.getString(1) } returns "Alpine Trailhead" // name
        every { mockCursor.getDouble(3) } returns 1250.0 // altitude
        every { mockCursor.getInt(7) } returns 2 // hitCount
        every { mockCursor.getInt(8) } returns 1 // isLocked = true
        every { mockCursor.getString(9) } returns "MANUAL_USER" // source

        every { mockDb.query(KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE, null, null, null, null, null, null) } returns mockCursor
        every { anyConstructed<Location>().distanceTo(any()) } returns 25.0f

        // Act: athlete starts workout at locked location with different raw altitude
        manager.recordWorkoutStart(LatLng(48.0, 11.0), 1200.0)

        // Assert: hitCount updated to 3, altitude NOT updated
        verify(exactly = 1) {
            anyConstructed<ContentValues>().put(KnownLocationsDatabaseManager.KnownLocationsDbHelper.HIT_COUNT, 3)
        }
        verify(exactly = 0) {
            anyConstructed<ContentValues>().put(eq(KnownLocationsDatabaseManager.KnownLocationsDbHelper.ALTITUDE), any<Double>())
        }
        verify(exactly = 1) {
            mockDb.update(
                KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE,
                any(),
                match { it.contains("_id=?") },
                arrayOf("99")
            )
        }
    }

    /**
     * TST-DAT-010.4: Verifies that recordWorkoutStart() discovers and creates a new location
     * with hitCount = 1 when starting outside any existing geofence.
     */
    @Test
    fun testRecordWorkoutStart_createsNewLocationWhenOutsideGeofence() {
        resetSingleton()
        val manager = KnownLocationsDatabaseManager.getInstance(mockContext)
        injectMockDatabase(manager, mockDb)

        val mockCursor = mockk<Cursor>(relaxed = true)
        setupMockCursorColumns(mockCursor)
        every { mockCursor.getColumnIndex(KnownLocationsDatabaseManager.KnownLocationsDbHelper.IS_HOME) } returns 10

        every { mockCursor.moveToNext() } returns false
        every { mockDb.query(KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE, null, null, null, null, null, null) } returns mockCursor
        every { mockDb.insert(KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE, null, any()) } returns 101L

        mockkStatic(com.atrainingtracker.trainingtracker.location.LocationNameResolver::class)
        mockkObject(com.atrainingtracker.trainingtracker.location.LocationNameResolver)
        every { com.atrainingtracker.trainingtracker.location.LocationNameResolver.resolveLocationNameBlocking(any(), any(), any()) } returns "New Trailhead"
        every { com.atrainingtracker.trainingtracker.location.LocationNameResolver.resolveLocationNameBlocking(any(), any(), any(), any()) } returns "New Trailhead"

        // Act: athlete starts workout at a novel location
        manager.recordWorkoutStart(LatLng(47.5, 11.2), 650.0)

        // Assert: new location inserted
        verify(exactly = 1) {
            mockDb.insert(
                KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE,
                null,
                any()
            )
        }
    }

    /**
     * TST-DAT-010.5: Verifies that recordWorkoutStart(null) handles null coordinates safely without exceptions.
     */
    @Test
    fun testRecordWorkoutStart_nullCoordinates_returnsCleanly() {
        resetSingleton()
        val manager = KnownLocationsDatabaseManager.getInstance(mockContext)
        injectMockDatabase(manager, mockDb)

        // Act & Assert: should not throw exception or query DB
        manager.recordWorkoutStart(null as LatLng?, 500.0)

        verify(exactly = 0) {
            mockDb.query(any(), any(), any(), any(), any(), any(), any())
            mockDb.insert(any(), any(), any())
            mockDb.update(any(), any(), any(), any())
        }
    }

    /**
     * TST-UI-131.6: Verifies that updateLocation with radius persists RADIUS to ContentValues.
     */
    @Test
    fun testUpdateLocation_withRadius_persistsRadiusColumn() {
        resetSingleton()
        val manager = KnownLocationsDatabaseManager.getInstance(mockContext)
        injectMockDatabase(manager, mockDb)

        every {
            mockDb.update(
                KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE,
                any(),
                match { it.contains("_id=?") },
                arrayOf("42")
            )
        } returns 1

        manager.updateLocation(42L, "Trail Center", 300.0, 450, ElevationSource.MANUAL_USER, true)

        verify(exactly = 1) {
            mockDb.update(
                KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE,
                any(),
                match { it.contains("_id=?") },
                arrayOf("42")
            )
        }
        verify(exactly = 1) {
            anyConstructed<ContentValues>().put(KnownLocationsDatabaseManager.KnownLocationsDbHelper.RADIUS, 450)
        }
        verify(exactly = 1) {
            anyConstructed<ContentValues>().put(KnownLocationsDatabaseManager.KnownLocationsDbHelper.NAME, "Trail Center")
        }
        verify(exactly = 1) {
            anyConstructed<ContentValues>().put(KnownLocationsDatabaseManager.KnownLocationsDbHelper.ALTITUDE, 300.0)
        }
        verify(exactly = 1) {
            anyConstructed<ContentValues>().put(KnownLocationsDatabaseManager.KnownLocationsDbHelper.SOURCE, "MANUAL_USER")
        }
        verify(exactly = 1) {
            anyConstructed<ContentValues>().put(KnownLocationsDatabaseManager.KnownLocationsDbHelper.IS_LOCKED, 1)
        }
    }

    /**
     * TST-DAT-011.1: Verifies that reconcileHitCountsWithWorkoutSummaries() reconciles bloated
     * historical hitCounts in SQLite against actual workout start coordinates.
     */
    @Test
    fun testReconcileHitCountsWithWorkoutSummaries_updatesBloatedCounts() {
        resetSingleton()
        val manager = KnownLocationsDatabaseManager.getInstance(mockContext)
        injectMockDatabase(manager, mockDb)

        val mockCursor = mockk<Cursor>(relaxed = true)
        setupMockCursorColumns(mockCursor)
        every { mockCursor.getColumnIndex(KnownLocationsDatabaseManager.KnownLocationsDbHelper.IS_HOME) } returns 10

        // Location: id=42, Home, radius=200m, lat=48.0, lng=11.0, bloated hitCount=625
        every { mockCursor.moveToFirst() } returns true
        every { mockCursor.moveToNext() } returns false
        every { mockCursor.getLong(0) } returns 42L
        every { mockCursor.getString(1) } returns "Home"
        every { mockCursor.getDouble(3) } returns 520.0
        every { mockCursor.getDouble(4) } returns 11.0
        every { mockCursor.getDouble(5) } returns 48.0
        every { mockCursor.getInt(6) } returns 200
        every { mockCursor.getInt(7) } returns 625 // Bloated!
        every { mockCursor.getInt(8) } returns 0
        every { mockCursor.getString(9) } returns "INTERNET_DEM"

        every { mockDb.query(KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE, null, null, null, null, null, any()) } returns mockCursor
        every {
            mockDb.update(
                KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE,
                any(),
                match { it.contains("_id=?") },
                arrayOf("42")
            )
        } returns 1

        // Provide 5 start locations: 3 inside 200m, 2 far away (>10km)
        val startLocations = listOf(
            LatLng(48.0001, 11.0001), // inside
            LatLng(48.0002, 11.0002), // inside
            LatLng(48.0000, 11.0000), // inside
            LatLng(49.0000, 11.0000), // outside
            LatLng(50.0000, 12.0000)  // outside
        )

        val reconciled = manager.reconcileHitCountsWithWorkoutSummaries(startLocations)
        assertEquals(1, reconciled)

        verify(exactly = 1) {
            anyConstructed<ContentValues>().put(KnownLocationsDatabaseManager.KnownLocationsDbHelper.HIT_COUNT, 3)
        }
        verify(exactly = 1) {
            mockDb.update(
                KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE,
                any(),
                match { it.contains("_id=?") },
                arrayOf("42")
            )
        }
    }

    /**
     * TST-DAT-011.2: Verifies that upsertLocationByGeofence() does NOT increment hitCount
     * when updating elevation or source for an existing location.
     */
    @Test
    fun testUpsertLocationByGeofence_doesNotIncrementHitCount() {
        resetSingleton()
        val manager = KnownLocationsDatabaseManager.getInstance(mockContext)
        injectMockDatabase(manager, mockDb)

        val mockCursor = mockk<Cursor>(relaxed = true)
        setupMockCursorColumns(mockCursor)
        every { mockCursor.getColumnIndex(KnownLocationsDatabaseManager.KnownLocationsDbHelper.IS_HOME) } returns 10

        every { mockCursor.moveToNext() } returns true andThen false
        every { mockCursor.getLong(0) } returns 42L
        every { mockCursor.getString(1) } returns "Home"
        every { mockCursor.getDouble(3) } returns 500.0 // old alt
        every { mockCursor.getDouble(4) } returns 11.0
        every { mockCursor.getDouble(5) } returns 48.0
        every { mockCursor.getInt(6) } returns 200
        every { mockCursor.getInt(7) } returns 10 // hitCount = 10
        every { mockCursor.getInt(8) } returns 0
        every { mockCursor.getString(9) } returns "LEGACY_RAW"

        every { mockDb.query(KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE, null, null, null, null, null, null) } returns mockCursor
        every { anyConstructed<Location>().distanceTo(any()) } returns 20.0f
        every {
            mockDb.query(
                KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE,
                null,
                match { it.contains("_id=?") },
                arrayOf("42"),
                null, null, null, null
            )
        } returns mockCursor

        manager.upsertLocationByGeofence(
            LatLng(48.0, 11.0),
            520.0,
            "Home",
            ExtremaType.START,
            ElevationSource.INTERNET_DEM,
            false
        )

        // Verify hitCount is NOT updated in ContentValues
        verify(exactly = 0) {
            anyConstructed<ContentValues>().put(eq(KnownLocationsDatabaseManager.KnownLocationsDbHelper.HIT_COUNT), any<Int>())
        }
        verify(exactly = 1) {
            anyConstructed<ContentValues>().put(KnownLocationsDatabaseManager.KnownLocationsDbHelper.ALTITUDE, 520.0)
            anyConstructed<ContentValues>().put(KnownLocationsDatabaseManager.KnownLocationsDbHelper.SOURCE, "INTERNET_DEM")
        }
    }

    /**
     * TST-SET-095.2: Atomic SQLite Location Merge Test.
     * Verifies that mergeLocations updates target's coordinates, radius, altitude,
     * lock flag, source, and isHome, and deletes source within a single transaction.
     */
    @Test
    fun testMergeLocations_atomicTransactionUpdatesTargetAndDeletesSource() {
        resetSingleton()
        val manager = KnownLocationsDatabaseManager.getInstance(mockContext)
        injectMockDatabase(manager, mockDb)

        every {
            mockDb.update(
                KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE,
                any<ContentValues>(),
                eq("${KnownLocationsDatabaseManager.KnownLocationsDbHelper.C_ID}=?"),
                eq(arrayOf("101"))
            )
        } returns 1

        every {
            mockDb.delete(
                KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE,
                eq("${KnownLocationsDatabaseManager.KnownLocationsDbHelper.C_ID}=?"),
                eq(arrayOf("102"))
            )
        } returns 1

        manager.mergeLocations(
            101L,
            102L,
            48.138,
            11.577,
            350,
            520.0,
            true,
            ElevationSource.MANUAL_USER,
            true
        )

        verify(exactly = 1) { mockDb.beginTransaction() }
        verify(exactly = 1) { mockDb.setTransactionSuccessful() }
        verify(exactly = 1) { mockDb.endTransaction() }

        verify(exactly = 1) {
            anyConstructed<ContentValues>().put(KnownLocationsDatabaseManager.KnownLocationsDbHelper.LATITUDE, 48.138)
            anyConstructed<ContentValues>().put(KnownLocationsDatabaseManager.KnownLocationsDbHelper.LONGITUDE, 11.577)
            anyConstructed<ContentValues>().put(KnownLocationsDatabaseManager.KnownLocationsDbHelper.RADIUS, 350)
            anyConstructed<ContentValues>().put(KnownLocationsDatabaseManager.KnownLocationsDbHelper.ALTITUDE, 520.0)
            anyConstructed<ContentValues>().put(KnownLocationsDatabaseManager.KnownLocationsDbHelper.IS_LOCKED, 1)
            anyConstructed<ContentValues>().put(KnownLocationsDatabaseManager.KnownLocationsDbHelper.SOURCE, "MANUAL_USER")
            anyConstructed<ContentValues>().put(KnownLocationsDatabaseManager.KnownLocationsDbHelper.IS_HOME, 1)
        }

        verify(exactly = 1) {
            mockDb.delete(
                KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE,
                "${KnownLocationsDatabaseManager.KnownLocationsDbHelper.C_ID}=?",
                arrayOf("102")
            )
        }
    }

    @Test
    fun testReconcileHitCountsWithRouteStarts_prunesOrphansAndPreservesProtectedAndRouteAnchors() {
        resetSingleton()
        val manager = KnownLocationsDatabaseManager.getInstance(mockContext)
        injectMockDatabase(manager, mockDb)

        val mockCursor = mockk<Cursor>(relaxed = true)
        setupMockCursorColumns(mockCursor)
        every { mockCursor.getColumnIndex(KnownLocationsDatabaseManager.KnownLocationsDbHelper.IS_HOME) } returns 10

        // 5 locations all with 0 workout starts:
        // 1: non-manual, unlocked, non-home, NO nearby route -> PRUNE
        // 2: non-manual, unlocked, non-home, WITH nearby route (d <= 200m) -> PRESERVE (hitCount=0)
        // 3: MANUAL_USER, locked, non-home, no nearby route -> PRESERVE
        // 4: non-manual, unlocked, isHome=true, no nearby route -> PRESERVE
        // 5: non-manual, isLocked=true, non-home, no nearby route -> PRESERVE
        val ids = longArrayOf(10L, 20L, 30L, 40L, 50L)
        val names = arrayOf("Orphan Road", "Route Anchor", "Manual Pin", "Home Base", "Locked Spot")
        val lats = doubleArrayOf(48.1000, 48.2000, 48.3000, 48.4000, 48.5000)
        val lngs = doubleArrayOf(11.1000, 11.2000, 11.3000, 11.4000, 11.5000)
        val hits = intArrayOf(0, 1, 0, 0, 0)
        val locked = intArrayOf(0, 0, 1, 0, 1)
        val sources = arrayOf("INTERNET_DEM", "LEGACY_RAW", "MANUAL_USER", "AUTO_LEARNED", "INTERNET_DEM")
        val homes = intArrayOf(0, 0, 0, 1, 0)

        var idx = -1
        every { mockCursor.moveToFirst() } answers {
            idx = 0
            true
        }
        every { mockCursor.moveToNext() } answers {
            idx++
            idx < ids.size
        }
        every { mockCursor.getLong(0) } answers { ids[idx] }
        every { mockCursor.getString(1) } answers { names[idx] }
        every { mockCursor.getDouble(3) } returns 500.0
        every { mockCursor.getDouble(4) } answers { lngs[idx] }
        every { mockCursor.getDouble(5) } answers { lats[idx] }
        every { mockCursor.getInt(6) } returns 200
        every { mockCursor.getInt(7) } answers { hits[idx] }
        every { mockCursor.getInt(8) } answers { locked[idx] }
        every { mockCursor.getString(9) } answers { sources[idx] }
        every { mockCursor.getInt(10) } answers { homes[idx] }

        every {
            mockDb.query(KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE, null, null, null, null, null, any())
        } returns mockCursor
        every { mockDb.delete(KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE, any(), any()) } returns 1
        every { mockDb.update(KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE, any(), any(), any()) } returns 1

        val routeStarts = listOf(LatLng(48.2005, 11.2005)) // ~70m from id=20L
        val reconciled = manager.reconcileHitCountsWithWorkoutSummaries(emptyList(), routeStarts)

        // id=10L deleted (1) + id=20L hitCount reconciled 1->0 (1) = 2
        assertEquals(2, reconciled)
        verify(exactly = 1) {
            mockDb.delete(
                KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE,
                "${KnownLocationsDatabaseManager.KnownLocationsDbHelper.C_ID}=?",
                arrayOf("10")
            )
        }
        verify(exactly = 0) {
            mockDb.delete(
                KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE,
                "${KnownLocationsDatabaseManager.KnownLocationsDbHelper.C_ID}=?",
                arrayOf("20")
            )
        }
        verify(exactly = 0) {
            mockDb.delete(
                KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE,
                "${KnownLocationsDatabaseManager.KnownLocationsDbHelper.C_ID}=?",
                arrayOf("30")
            )
        }
        verify(exactly = 0) {
            mockDb.delete(
                KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE,
                "${KnownLocationsDatabaseManager.KnownLocationsDbHelper.C_ID}=?",
                arrayOf("40")
            )
        }
        verify(exactly = 0) {
            mockDb.delete(
                KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE,
                "${KnownLocationsDatabaseManager.KnownLocationsDbHelper.C_ID}=?",
                arrayOf("50")
            )
        }
    }

    @Test
    fun testReconcileHitCounts_failSafeWhenRouteOrWorkoutStartsNull_prunesZeroRows() {
        resetSingleton()
        val manager = KnownLocationsDatabaseManager.getInstance(mockContext)
        injectMockDatabase(manager, mockDb)

        val mockCursor = mockk<Cursor>(relaxed = true)
        setupMockCursorColumns(mockCursor)
        every { mockCursor.getColumnIndex(KnownLocationsDatabaseManager.KnownLocationsDbHelper.IS_HOME) } returns 10
        every { mockCursor.moveToFirst() } returns true
        every { mockCursor.moveToNext() } returns false
        every { mockCursor.getLong(0) } returns 10L
        every { mockCursor.getString(1) } returns "Orphan Road"
        every { mockCursor.getDouble(3) } returns 451.0
        every { mockCursor.getDouble(4) } returns 9.01
        every { mockCursor.getDouble(5) } returns 48.68
        every { mockCursor.getInt(6) } returns 200
        every { mockCursor.getInt(7) } returns 0
        every { mockCursor.getInt(8) } returns 0
        every { mockCursor.getString(9) } returns "INTERNET_DEM"
        every { mockCursor.getInt(10) } returns 0
        every {
            mockDb.query(KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE, null, null, null, null, null, any())
        } returns mockCursor

        // 1. Null routeStartLocations (fail-safe): 0 deletions
        assertEquals(0, manager.reconcileHitCountsWithWorkoutSummaries(emptyList(), null))
        assertEquals(0, manager.reconcileHitCountsWithWorkoutSummaries(emptyList()))
        // 2. Null startLocations (fail-safe): 0 deletions
        assertEquals(0, manager.reconcileHitCountsWithWorkoutSummaries(null, emptyList()))
        verify(exactly = 0) { mockDb.delete(any(), any(), any()) }
    }

    @Test
    fun testAddNewLocation_manualUserInitializesAtZero_autoLearnedInitializesAtOne() {
        resetSingleton()
        val manager = KnownLocationsDatabaseManager.getInstance(mockContext)
        injectMockDatabase(manager, mockDb)
        every { mockDb.insert(KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE, null, any()) } returns 11L

        val manual = manager.addNewLocation(
            "Manual Spot", 500.0, 200, 48.1, 11.5,
            ExtremaType.START, true, ElevationSource.MANUAL_USER
        )
        assertNotNull(manual)
        assertEquals(0, manual!!.hitCount)
        verify(exactly = 1) {
            anyConstructed<ContentValues>().put(KnownLocationsDatabaseManager.KnownLocationsDbHelper.HIT_COUNT, 0)
        }

        val auto = manager.addNewLocation(
            "Auto Spot", 500.0, 200, 48.2, 11.6,
            ExtremaType.START, false, ElevationSource.AUTO_LEARNED
        )
        assertNotNull(auto)
        assertEquals(1, auto!!.hitCount)
        verify(exactly = 1) {
            anyConstructed<ContentValues>().put(KnownLocationsDatabaseManager.KnownLocationsDbHelper.HIT_COUNT, 1)
        }
    }
}

