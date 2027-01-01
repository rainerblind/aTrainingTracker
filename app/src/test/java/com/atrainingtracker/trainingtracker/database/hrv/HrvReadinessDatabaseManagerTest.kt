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

package com.atrainingtracker.trainingtracker.database.hrv

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.ln

/**
 * TST-PER-038.1 / TST-PER-038.2: Real SQLite integration tests for [HrvReadinessDatabaseManager]
 * verifying schema creation, CRUD operations, and transactional daily primary deduplication.
 */
@RunWith(RobolectricTestRunner::class)
class HrvReadinessDatabaseManagerTest {

    private lateinit var context: Context
    private lateinit var manager: HrvReadinessDatabaseManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(HrvReadinessDbHelper.DB_NAME)
        HrvReadinessDatabaseManager.resetForTesting(null)
        manager = HrvReadinessDatabaseManager.getInstance(context)
    }

    @After
    fun tearDown() {
        manager.clearDatabase()
        manager.close()
        context.deleteDatabase(HrvReadinessDbHelper.DB_NAME)
        HrvReadinessDatabaseManager.resetForTesting(null)
    }

    @Test
    fun databaseSchema_createsTableAndIndexesSuccessfully() {
        val db = manager.database
        assertTrue("Database must be open", db.isOpen)

        // Verify table exists
        db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='table' AND name='${HrvReadinessDbHelper.TABLE_HRV_READINESS}';",
            null
        ).use { cursor ->
            assertTrue("Table must exist in sqlite_master", cursor.moveToFirst())
        }

        // Verify indexes exist
        val indexNames = mutableListOf<String>()
        db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='index' AND tbl_name='${HrvReadinessDbHelper.TABLE_HRV_READINESS}';",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                indexNames.add(cursor.getString(0))
            }
        }
        assertTrue("Date/posture index must exist", indexNames.contains("idx_hrv_readiness_date_posture"))
        assertTrue("Timestamp index must exist", indexNames.contains("idx_hrv_readiness_ts"))
    }

    @Test
    fun insertAndQuery_persistsAllAttributes_correctly() {
        val entry = HrvReadinessEntry(
            timestampMs = 1731222000000L,
            dateIso = "2026-11-10",
            timezoneId = "Europe/Berlin",
            restingHrBpm = 50,
            rmssdMs = 72.5,
            lnRmssd = 4.2835,
            hrvScore100 = 85.67,
            sdnnMs = 88.0,
            artifactRatePct = 1.0,
            durationSec = 180,
            posture = HrvPosture.SUPINE,
            notes = "Resting baseline"
        )

        val id = manager.insertEntry(entry)
        assertTrue("Inserted row id must be positive", id > 0)

        val retrieved = manager.getEntryById(id)
        assertNotNull(retrieved)
        assertEquals(id, retrieved!!.id)
        assertEquals(1731222000000L, retrieved.timestampMs)
        assertEquals("2026-11-10", retrieved.dateIso)
        assertEquals("Europe/Berlin", retrieved.timezoneId)
        assertEquals(50, retrieved.restingHrBpm)
        assertEquals(72.5, retrieved.rmssdMs!!, 1e-4)
        assertEquals(4.2835, retrieved.lnRmssd!!, 1e-4)
        assertEquals(85.67, retrieved.hrvScore100!!, 1e-4)
        assertEquals(88.0, retrieved.sdnnMs!!, 1e-4)
        assertEquals(1.0, retrieved.artifactRatePct!!, 1e-4)
        assertEquals(180, retrieved.durationSec)
        assertEquals(HrvPosture.SUPINE, retrieved.posture)
        assertTrue("First valid reading on day must become primary", retrieved.isPrimaryForDay)
        assertEquals("Resting baseline", retrieved.notes)
    }

    @Test
    fun multipleReadingsOnSameDay_earliestBecomesPrimary_subsequentBecomesSecondary() {
        val morningEntry = HrvReadinessEntry(
            timestampMs = 1731222000000L, // 07:00
            dateIso = "2026-11-10",
            timezoneId = "Europe/Berlin",
            restingHrBpm = 49,
            rmssdMs = 75.0,
            lnRmssd = 4.317,
            hrvScore100 = 86.34,
            durationSec = 180,
            posture = HrvPosture.SUPINE
        )
        val eveningEntry = HrvReadinessEntry(
            timestampMs = 1731265200000L, // 19:00
            dateIso = "2026-11-10",
            timezoneId = "Europe/Berlin",
            restingHrBpm = 55,
            rmssdMs = 60.0,
            lnRmssd = 4.094,
            hrvScore100 = 81.88,
            durationSec = 180,
            posture = HrvPosture.SUPINE
        )

        val morningId = manager.insertEntry(morningEntry)
        val eveningId = manager.insertEntry(eveningEntry)

        val morningRetrieved = manager.getEntryById(morningId)!!
        val eveningRetrieved = manager.getEntryById(eveningId)!!

        assertTrue("Morning reading must be primary", morningRetrieved.isPrimaryForDay)
        assertFalse("Evening reading must be secondary", eveningRetrieved.isPrimaryForDay)

        val primaryForDay = manager.getPrimaryEntryForDate("2026-11-10", HrvPosture.SUPINE)
        assertNotNull(primaryForDay)
        assertEquals(morningId, primaryForDay!!.id)
    }

    @Test
    fun manualPinPromotion_swapsPrimaryFlagsTransactionally() {
        val id1 = manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1731222000000L,
                dateIso = "2026-11-10",
                timezoneId = "UTC",
                restingHrBpm = 52,
                rmssdMs = 65.0,
                lnRmssd = 4.174,
                hrvScore100 = 83.48,
                durationSec = 180,
                posture = HrvPosture.SUPINE
            )
        )
        val id2 = manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1731230000000L,
                dateIso = "2026-11-10",
                timezoneId = "UTC",
                restingHrBpm = 50,
                rmssdMs = 70.0,
                lnRmssd = 4.248,
                hrvScore100 = 84.96,
                durationSec = 180,
                posture = HrvPosture.SUPINE
            )
        )

        // Initially id1 is primary
        assertTrue(manager.getEntryById(id1)!!.isPrimaryForDay)
        assertFalse(manager.getEntryById(id2)!!.isPrimaryForDay)

        // Pin id2
        val pinSuccess = manager.setPrimaryReading(id2, true)
        assertTrue(pinSuccess)

        assertFalse("id1 must now be secondary", manager.getEntryById(id1)!!.isPrimaryForDay)
        assertTrue("id2 must now be primary", manager.getEntryById(id2)!!.isPrimaryForDay)

        assertEquals(id2, manager.getPrimaryEntryForDate("2026-11-10", HrvPosture.SUPINE)!!.id)

        // Unpin id2: recomputes earliest valid reading (id1) as primary
        manager.setPrimaryReading(id2, false)
        assertTrue("id1 must be promoted back to primary", manager.getEntryById(id1)!!.isPrimaryForDay)
        assertFalse("id2 must now be secondary", manager.getEntryById(id2)!!.isPrimaryForDay)
    }

    @Test
    fun deletePrimaryEntry_automaticallyPromotesNextEarliestValidReading() {
        val id1 = manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1731222000000L,
                dateIso = "2026-11-10",
                timezoneId = "UTC",
                restingHrBpm = 52,
                rmssdMs = 65.0,
                lnRmssd = 4.174,
                hrvScore100 = 83.48,
                durationSec = 180,
                posture = HrvPosture.SUPINE
            )
        )
        val id2 = manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1731230000000L,
                dateIso = "2026-11-10",
                timezoneId = "UTC",
                restingHrBpm = 50,
                rmssdMs = 70.0,
                lnRmssd = 4.248,
                hrvScore100 = 84.96,
                durationSec = 180,
                posture = HrvPosture.SUPINE
            )
        )

        assertTrue(manager.getEntryById(id1)!!.isPrimaryForDay)

        // Delete id1
        val deleteSuccess = manager.deleteEntry(id1)
        assertTrue(deleteSuccess)
        assertNull(manager.getEntryById(id1))

        // id2 should now be primary
        val remaining = manager.getEntryById(id2)!!
        assertTrue("Next earliest valid reading must be promoted to primary", remaining.isPrimaryForDay)
        assertEquals(id2, manager.getPrimaryEntryForDate("2026-11-10", HrvPosture.SUPINE)!!.id)
    }

    @Test
    fun invalidReading_failsArtifactGate_notPromotedOverValidReading() {
        // High artifact rate (> 5.0%)
        val invalidEarly = manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1731220000000L, // 06:30
                dateIso = "2026-11-10",
                timezoneId = "UTC",
                restingHrBpm = 55,
                rmssdMs = 40.0,
                lnRmssd = 3.68,
                hrvScore100 = 73.6,
                artifactRatePct = 7.5, // INVALID
                durationSec = 180,
                posture = HrvPosture.SUPINE
            )
        )

        // Valid later reading
        val validLater = manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1731225000000L, // 07:50
                dateIso = "2026-11-10",
                timezoneId = "UTC",
                restingHrBpm = 50,
                rmssdMs = 70.0,
                lnRmssd = 4.248,
                hrvScore100 = 84.96,
                artifactRatePct = 1.0, // VALID
                durationSec = 180,
                posture = HrvPosture.SUPINE
            )
        )

        val primary = manager.getPrimaryEntryForDate("2026-11-10", HrvPosture.SUPINE)
        assertNotNull(primary)
        assertEquals("Valid later reading must be selected as primary over invalid earlier reading", validLater, primary!!.id)
    }

    @Test
    fun postureIsolation_preservesIndependentPrimaryFlags() {
        val supineId = manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1731222000000L,
                dateIso = "2026-11-10",
                timezoneId = "UTC",
                restingHrBpm = 48,
                rmssdMs = 80.0,
                lnRmssd = 4.382,
                hrvScore100 = 87.64,
                durationSec = 180,
                posture = HrvPosture.SUPINE
            )
        )
        val seatedId = manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1731223000000L,
                dateIso = "2026-11-10",
                timezoneId = "UTC",
                restingHrBpm = 56,
                rmssdMs = 50.0,
                lnRmssd = 3.912,
                hrvScore100 = 78.24,
                durationSec = 180,
                posture = HrvPosture.SEATED
            )
        )

        val supinePrimary = manager.getPrimaryEntryForDate("2026-11-10", HrvPosture.SUPINE)
        val seatedPrimary = manager.getPrimaryEntryForDate("2026-11-10", HrvPosture.SEATED)

        assertNotNull(supinePrimary)
        assertNotNull(seatedPrimary)
        assertEquals(supineId, supinePrimary!!.id)
        assertEquals(seatedId, seatedPrimary!!.id)
        assertTrue(supinePrimary.isPrimaryForDay)
        assertTrue(seatedPrimary.isPrimaryForDay)
    }

    @Test
    fun pinningHighArtifactEntry_isRejected_andPreservesValidPrimary() {
        // 1. Insert an earlier valid reading (1.0% artifacts)
        val validId = manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1731222000000L,
                dateIso = "2026-11-10",
                timezoneId = "UTC",
                restingHrBpm = 50,
                rmssdMs = 60.0,
                lnRmssd = 4.094,
                hrvScore100 = 81.88,
                artifactRatePct = 1.0,
                durationSec = 60,
                posture = HrvPosture.SUPINE
            )
        )
        assertTrue(manager.getEntryById(validId)!!.isPrimaryForDay)

        // 2. Insert a later noisy reading (8.5% artifacts)
        val noisyId = manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1731230000000L,
                dateIso = "2026-11-10",
                timezoneId = "UTC",
                restingHrBpm = 52,
                rmssdMs = 65.0,
                lnRmssd = 4.174,
                hrvScore100 = 83.48,
                artifactRatePct = 8.5,
                durationSec = 60,
                posture = HrvPosture.SUPINE
            )
        )
        assertFalse(manager.getEntryById(noisyId)!!.isPrimaryForDay)

        // 3. Attempt to pin the noisy reading
        val pinResult = manager.setPrimaryReading(noisyId, true)
        assertFalse("Pinning entry with artifact rate > 5.0% must be rejected", pinResult)

        // 4. Verify valid reading remains primary and noisy reading remains secondary
        assertTrue("Valid reading must remain primary", manager.getEntryById(validId)!!.isPrimaryForDay)
        assertFalse("Noisy reading must not become primary", manager.getEntryById(noisyId)!!.isPrimaryForDay)
        assertEquals(validId, manager.getPrimaryEntryForDate("2026-11-10", HrvPosture.SUPINE)!!.id)
    }

    @Test
    fun insertingHighArtifactEntryWithPrimaryFlag_doesNotDisplaceValidPrimary() {
        val validId = manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1731222000000L,
                dateIso = "2026-11-10",
                timezoneId = "UTC",
                restingHrBpm = 50,
                rmssdMs = 60.0,
                lnRmssd = 4.094,
                hrvScore100 = 81.88,
                artifactRatePct = 2.0,
                durationSec = 60,
                posture = HrvPosture.SUPINE
            )
        )
        assertTrue(manager.getEntryById(validId)!!.isPrimaryForDay)

        // Insert high artifact entry created with isPrimaryForDay = true
        val noisyId = manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1731230000000L,
                dateIso = "2026-11-10",
                timezoneId = "UTC",
                restingHrBpm = 55,
                rmssdMs = 70.0,
                lnRmssd = 4.248,
                hrvScore100 = 84.96,
                artifactRatePct = 9.0,
                durationSec = 60,
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true
            )
        )

        assertTrue("Valid reading must retain primary status", manager.getEntryById(validId)!!.isPrimaryForDay)
        assertFalse("Noisy reading must not displace valid reading as primary", manager.getEntryById(noisyId)!!.isPrimaryForDay)
    }

    @Test
    fun updateEntry_updatesValuesAndMaintainsPrimary() {
        val id = manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1731210000000L,
                dateIso = "2026-11-10",
                timezoneId = "UTC",
                restingHrBpm = 0,
                rmssdMs = 45.0,
                lnRmssd = 3.806,
                hrvScore100 = 76.12,
                durationSec = 180,
                posture = HrvPosture.OVERNIGHT_WEARABLE,
                isPrimaryForDay = true,
                notes = "HealthConnect:com.ouraring.oura:1"
            )
        )
        val initial = manager.getEntryById(id)
        assertNotNull(initial)
        assertEquals(0, initial!!.restingHrBpm)

        val updated = initial.copy(
            timestampMs = 1731220000000L,
            restingHrBpm = 52,
            rmssdMs = 50.0,
            lnRmssd = 3.912,
            hrvScore100 = 78.24,
            durationSec = 28800,
            notes = "HealthConnect:com.ouraring.oura:2"
        )
        val success = manager.updateEntry(updated)
        assertTrue(success)

        val retrieved = manager.getEntryById(id)
        assertNotNull(retrieved)
        assertEquals(1731220000000L, retrieved!!.timestampMs)
        assertEquals(52, retrieved.restingHrBpm)
        assertEquals(50.0, retrieved.rmssdMs!!, 1e-4)
        assertEquals(3.912, retrieved.lnRmssd!!, 1e-4)
        assertEquals(78.24, retrieved.hrvScore100!!, 1e-4)
        assertEquals(28800, retrieved.durationSec)
        assertTrue(retrieved.isPrimaryForDay)
        assertEquals("HealthConnect:com.ouraring.oura:2", retrieved.notes)
    }

    @Test
    fun databaseUpgrade_fromV1ToV2_preservesExistingDataAndAllowsNullHrv() {
        // Close current manager and delete database to simulate upgrade from scratch
        manager.close()
        context.deleteDatabase(HrvReadinessDbHelper.DB_NAME)
        val helperV1 = object : android.database.sqlite.SQLiteOpenHelper(context, HrvReadinessDbHelper.DB_NAME, null, 1) {
            override fun onCreate(sqliteDb: android.database.sqlite.SQLiteDatabase) {
                sqliteDb.execSQL(
                    """
                    CREATE TABLE ${HrvReadinessDbHelper.TABLE_HRV_READINESS} (
                        ${HrvReadinessDbHelper.COLUMN_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                        ${HrvReadinessDbHelper.COLUMN_TIMESTAMP_MS} INTEGER NOT NULL,
                        ${HrvReadinessDbHelper.COLUMN_DATE_ISO} TEXT NOT NULL,
                        ${HrvReadinessDbHelper.COLUMN_TIMEZONE_ID} TEXT NOT NULL,
                        ${HrvReadinessDbHelper.COLUMN_RESTING_HR_BPM} INTEGER NOT NULL,
                        ${HrvReadinessDbHelper.COLUMN_RMSSD_MS} REAL NOT NULL,
                        ${HrvReadinessDbHelper.COLUMN_LN_RMSSD} REAL NOT NULL,
                        ${HrvReadinessDbHelper.COLUMN_HRV_SCORE_100} REAL NOT NULL,
                        ${HrvReadinessDbHelper.COLUMN_SDNN_MS} REAL,
                        ${HrvReadinessDbHelper.COLUMN_ARTIFACT_RATE_PCT} REAL,
                        ${HrvReadinessDbHelper.COLUMN_DURATION_SEC} INTEGER NOT NULL,
                        ${HrvReadinessDbHelper.COLUMN_POSTURE} TEXT NOT NULL,
                        ${HrvReadinessDbHelper.COLUMN_IS_PRIMARY_FOR_DAY} INTEGER NOT NULL DEFAULT 1,
                        ${HrvReadinessDbHelper.COLUMN_NOTES} TEXT
                    );
                    """.trimIndent()
                )
            }
            override fun onUpgrade(sqliteDb: android.database.sqlite.SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
        }

        val v1Db = helperV1.writableDatabase
        v1Db.execSQL(
            """
            INSERT INTO ${HrvReadinessDbHelper.TABLE_HRV_READINESS} (
                ${HrvReadinessDbHelper.COLUMN_TIMESTAMP_MS},
                ${HrvReadinessDbHelper.COLUMN_DATE_ISO},
                ${HrvReadinessDbHelper.COLUMN_TIMEZONE_ID},
                ${HrvReadinessDbHelper.COLUMN_RESTING_HR_BPM},
                ${HrvReadinessDbHelper.COLUMN_RMSSD_MS},
                ${HrvReadinessDbHelper.COLUMN_LN_RMSSD},
                ${HrvReadinessDbHelper.COLUMN_HRV_SCORE_100},
                ${HrvReadinessDbHelper.COLUMN_DURATION_SEC},
                ${HrvReadinessDbHelper.COLUMN_POSTURE},
                ${HrvReadinessDbHelper.COLUMN_IS_PRIMARY_FOR_DAY}
            ) VALUES (1731222000000, '2026-11-10', 'UTC', 50, 60.0, 4.094, 81.88, 180, 'SUPINE', 1);
            """.trimIndent()
        )
        helperV1.close()

        // Open with HrvReadinessDbHelper at DB_VERSION = 2
        val helperV2 = HrvReadinessDbHelper(context)
        val v2Db = helperV2.writableDatabase

        // Verify V1 row was copied over cleanly
        v2Db.rawQuery("SELECT * FROM ${HrvReadinessDbHelper.TABLE_HRV_READINESS}", null).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.count)
            val entry = HrvReadinessEntry.fromCursor(cursor)
            assertEquals("2026-11-10", entry.dateIso)
            assertEquals(60.0, entry.rmssdMs!!, 1e-4)
            assertNull(entry.sleepDurationMin)
            assertNull(entry.sleepQuality1To5)
        }

        // Verify nullable HRV and wellness insert works on migrated schema
        v2Db.execSQL(
            """
            INSERT INTO ${HrvReadinessDbHelper.TABLE_HRV_READINESS} (
                ${HrvReadinessDbHelper.COLUMN_TIMESTAMP_MS},
                ${HrvReadinessDbHelper.COLUMN_DATE_ISO},
                ${HrvReadinessDbHelper.COLUMN_TIMEZONE_ID},
                ${HrvReadinessDbHelper.COLUMN_POSTURE},
                ${HrvReadinessDbHelper.COLUMN_IS_PRIMARY_FOR_DAY},
                ${HrvReadinessDbHelper.COLUMN_SLEEP_DURATION_MIN},
                ${HrvReadinessDbHelper.COLUMN_SLEEP_QUALITY_1_5}
            ) VALUES (1731308400000, '2026-11-11', 'UTC', 'SUPINE', 1, 450, 4);
            """.trimIndent()
        )

        v2Db.rawQuery("SELECT * FROM ${HrvReadinessDbHelper.TABLE_HRV_READINESS} WHERE ${HrvReadinessDbHelper.COLUMN_DATE_ISO} = '2026-11-11'", null).use { cursor ->
            assertTrue(cursor.moveToFirst())
            val standalone = HrvReadinessEntry.fromCursor(cursor)
            assertNull(standalone.rmssdMs)
            assertNull(standalone.restingHrBpm)
            assertEquals(450, standalone.sleepDurationMin)
            assertEquals(4, standalone.sleepQuality1To5)
        }

        helperV2.close()
        // Reopen manager for subsequent tests
        HrvReadinessDatabaseManager.resetForTesting(null)
        manager = HrvReadinessDatabaseManager.getInstance(context)
    }

    @Test
    fun getPrimaryEntriesInWindow_excludesStandaloneWellnessEntriesWithoutHrv_REQ_HRV_038() {
        val day1Ts = 1731222000000L
        val day2Ts = 1731308400000L

        // Day 1: valid HRV reading
        manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = day1Ts,
                dateIso = "2026-11-10",
                timezoneId = "UTC",
                restingHrBpm = 50,
                rmssdMs = 65.0,
                lnRmssd = 4.174,
                hrvScore100 = 83.48,
                durationSec = 180,
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true
            )
        )

        // Day 2: standalone wellness check without HR strap
        manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = day2Ts,
                dateIso = "2026-11-11",
                timezoneId = "UTC",
                restingHrBpm = null,
                rmssdMs = null,
                lnRmssd = null,
                hrvScore100 = null,
                durationSec = null,
                sleepDurationMin = 480,
                sleepQuality1To5 = 4,
                morningEnergy1To5 = 4,
                muscleSoreness1To5 = 2,
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true
            )
        )

        val windowEntries = manager.getPrimaryEntriesInWindow(HrvPosture.SUPINE, "2026-11-10", "2026-11-11")
        assertEquals("Standalone entry without HRV must be excluded from baseline window", 1, windowEntries.size)
        assertEquals("2026-11-10", windowEntries[0].dateIso)
        assertEquals(65.0, windowEntries[0].rmssdMs!!, 1e-4)
    }

    @Test
    fun hasCompletedMorningCheck_returnsFalseWhenNoEntry_andTrueWhenEntryInserted() {
        val testDate = "2026-11-12"
        assertFalse("Initially no check recorded for date", manager.hasCompletedMorningCheck(testDate))

        manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1731398400000L,
                dateIso = testDate,
                timezoneId = "UTC",
                restingHrBpm = 54,
                rmssdMs = 62.0,
                lnRmssd = 4.12,
                hrvScore100 = 78.0,
                durationSec = 120,
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true
            )
        )

        assertTrue("Should return true once entry is inserted for date", manager.hasCompletedMorningCheck(testDate))
        assertFalse("Different date should still return false", manager.hasCompletedMorningCheck("2026-11-13"))
    }

    @Test
    fun schemaUpgrade_v1ToV3_and_v2ToV3_matchOnCreateV3ExactParity_TST_HRV_049() {
        // REQ-HRV-049.3 / TST-HRV-049.3: Rule 64 exact PRAGMA table_info & index parity across onCreate(v3), v1->v3, v2->v3
        fun readTableInfo(db: android.database.sqlite.SQLiteDatabase): List<String> {
            val cols = mutableListOf<String>()
            db.rawQuery("PRAGMA table_info(${HrvReadinessDbHelper.TABLE_HRV_READINESS})", null).use { c ->
                while (c.moveToNext()) {
                    cols.add("${c.getInt(0)}:${c.getString(1)}:${c.getString(2)}:${c.getInt(3)}:${c.getString(4)}")
                }
            }
            return cols
        }

        fun readIndexes(db: android.database.sqlite.SQLiteDatabase): Set<String> {
            val idxs = mutableSetOf<String>()
            db.rawQuery("PRAGMA index_list(${HrvReadinessDbHelper.TABLE_HRV_READINESS})", null).use { c ->
                while (c.moveToNext()) {
                    idxs.add(c.getString(1))
                }
            }
            return idxs
        }

        val freshHelper = HrvReadinessDbHelper(context)
        val freshDb = freshHelper.writableDatabase
        val expectedCols = readTableInfo(freshDb)
        val expectedIndexes = readIndexes(freshDb)
        assertEquals(22, expectedCols.size)
        assertEquals("19:sensor_modality:TEXT:1:'ECG'", expectedCols[19])
        assertEquals("20:sleep_bedtime_min:INTEGER:0:null", expectedCols[20])
        assertEquals("21:sleep_wake_min:INTEGER:0:null", expectedCols[21])

        // Simulate v1 -> latest (v4)
        val v1Db = android.database.sqlite.SQLiteDatabase.create(null)
        v1Db.execSQL(
            """
            CREATE TABLE ${HrvReadinessDbHelper.TABLE_HRV_READINESS} (
                _id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp_ms INTEGER NOT NULL,
                date_iso TEXT NOT NULL,
                timezone_id TEXT NOT NULL,
                resting_hr_bpm INTEGER NOT NULL,
                rmssd_ms REAL NOT NULL,
                ln_rmssd REAL NOT NULL,
                hrv_score_100 REAL NOT NULL,
                sdnn_ms REAL,
                artifact_rate_pct REAL,
                duration_sec INTEGER NOT NULL,
                posture TEXT NOT NULL,
                is_primary_for_day INTEGER NOT NULL DEFAULT 0,
                notes TEXT
            );
            """.trimIndent()
        )
        v1Db.execSQL(
            """
            INSERT INTO ${HrvReadinessDbHelper.TABLE_HRV_READINESS}
            (timestamp_ms, date_iso, timezone_id, resting_hr_bpm, rmssd_ms, ln_rmssd, hrv_score_100, duration_sec, posture, is_primary_for_day)
            VALUES (1731398400000, '2026-11-12', 'UTC', 52, 65.0, 4.17, 83.4, 60, 'SUPINE', 1);
            """.trimIndent()
        )
        freshHelper.onUpgrade(v1Db, 1, HrvReadinessDbHelper.DB_VERSION)
        assertEquals("v1->latest table_info must match onCreate", expectedCols, readTableInfo(v1Db))
        assertEquals("v1->latest indexes must match onCreate", expectedIndexes, readIndexes(v1Db))
        v1Db.rawQuery("SELECT sensor_modality FROM ${HrvReadinessDbHelper.TABLE_HRV_READINESS}", null).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("ECG", c.getString(0))
        }
        v1Db.close()

        // Simulate v2 -> latest (v4)
        val v2Db = android.database.sqlite.SQLiteDatabase.create(null)
        v2Db.execSQL(
            """
            CREATE TABLE ${HrvReadinessDbHelper.TABLE_HRV_READINESS} (
                _id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp_ms INTEGER NOT NULL,
                date_iso TEXT NOT NULL,
                timezone_id TEXT NOT NULL,
                resting_hr_bpm INTEGER,
                rmssd_ms REAL,
                ln_rmssd REAL,
                hrv_score_100 REAL,
                sdnn_ms REAL,
                artifact_rate_pct REAL,
                duration_sec INTEGER,
                posture TEXT NOT NULL,
                is_primary_for_day INTEGER NOT NULL DEFAULT 0,
                notes TEXT,
                sleep_duration_min INTEGER,
                sleep_quality_1_5 INTEGER,
                morning_energy_1_5 INTEGER,
                muscle_soreness_1_5 INTEGER,
                context_tags TEXT
            );
            """.trimIndent()
        )
        v2Db.execSQL(HrvReadinessDbHelper.CREATE_INDEX_DATE_POSTURE)
        v2Db.execSQL(HrvReadinessDbHelper.CREATE_INDEX_TIMESTAMP)
        v2Db.execSQL(
            """
            INSERT INTO ${HrvReadinessDbHelper.TABLE_HRV_READINESS}
            (timestamp_ms, date_iso, timezone_id, resting_hr_bpm, rmssd_ms, ln_rmssd, hrv_score_100, duration_sec, posture, is_primary_for_day)
            VALUES (1731398400000, '2026-11-12', 'UTC', 52, 65.0, 4.17, 83.4, 60, 'SUPINE', 1);
            """.trimIndent()
        )
        freshHelper.onUpgrade(v2Db, 2, HrvReadinessDbHelper.DB_VERSION)
        assertEquals("v2->latest table_info must match onCreate", expectedCols, readTableInfo(v2Db))
        assertEquals("v2->latest indexes must match onCreate", expectedIndexes, readIndexes(v2Db))
        v2Db.rawQuery("SELECT sensor_modality FROM ${HrvReadinessDbHelper.TABLE_HRV_READINESS}", null).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("ECG", c.getString(0))
        }
        v2Db.close()
    }

    @Test
    fun sameDayEcgAndOpticalEntries_maintainIndependentPrimariesAndFilteredWindowQueries_TST_HRV_049() {
        // REQ-HRV-049.3 / TST-HRV-049.3: Same-day ECG + Optical primary isolation, SQL filtering, and updateEntry old-cohort recompute
        val date = "2026-11-15"
        val ecgId1 = manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1731650000000L,
                dateIso = date,
                timezoneId = "UTC",
                restingHrBpm = 50,
                rmssdMs = 70.0,
                lnRmssd = 4.248,
                hrvScore100 = 84.9,
                durationSec = 60,
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true,
                sensorModality = HrvSensorModality.ECG
            )
        )
        val ecgId2 = manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1731650500000L,
                dateIso = date,
                timezoneId = "UTC",
                restingHrBpm = 51,
                rmssdMs = 68.0,
                lnRmssd = 4.220,
                hrvScore100 = 84.4,
                durationSec = 60,
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = false,
                sensorModality = HrvSensorModality.ECG
            )
        )
        val opticalId = manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1731651000000L,
                dateIso = date,
                timezoneId = "UTC",
                restingHrBpm = 53,
                rmssdMs = 58.0,
                lnRmssd = 4.060,
                hrvScore100 = 81.2,
                durationSec = 60,
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true,
                sensorModality = HrvSensorModality.OPTICAL_PPI
            )
        )

        assertTrue("ECG primary must remain primary after optical insert", manager.getEntryById(ecgId1)!!.isPrimaryForDay)
        assertTrue("Optical entry must be primary for its own modality cohort", manager.getEntryById(opticalId)!!.isPrimaryForDay)
        assertFalse("Second ECG entry must remain non-primary", manager.getEntryById(ecgId2)!!.isPrimaryForDay)

        val ecgWindow = manager.getPrimaryEntriesInWindow(HrvPosture.SUPINE, "2026-11-01", "2026-11-20", HrvSensorModality.ECG)
        val optWindow = manager.getPrimaryEntriesInWindow(HrvPosture.SUPINE, "2026-11-01", "2026-11-20", HrvSensorModality.OPTICAL_PPI)
        val allWindow = manager.getPrimaryEntriesInWindow(HrvPosture.SUPINE, "2026-11-01", "2026-11-20")
        assertEquals(1, ecgWindow.size)
        assertEquals(ecgId1, ecgWindow[0].id)
        assertEquals(1, optWindow.size)
        assertEquals(opticalId, optWindow[0].id)
        assertEquals("Unfiltered window must keep both modalities on same date", 2, allWindow.size)

        // Move ecgId1 to OPTICAL_PPI via updateEntry -> old ECG cohort must promote ecgId2 to primary
        val moved = manager.getEntryById(ecgId1)!!.copy(sensorModality = HrvSensorModality.OPTICAL_PPI, isPrimaryForDay = true)
        assertTrue(manager.updateEntry(moved))
        assertTrue("Old ECG cohort must recompute and promote ecgId2", manager.getEntryById(ecgId2)!!.isPrimaryForDay)
        assertTrue("Moved entry must be primary in OPTICAL_PPI cohort", manager.getEntryById(ecgId1)!!.isPrimaryForDay)
        assertFalse("Previous OPTICAL_PPI primary must be demoted", manager.getEntryById(opticalId)!!.isPrimaryForDay)
    }

    @Test
    fun migrationV3ToV4_preservesHistoricalRowsAndMatchesFreshOnCreateSchema_TST_HRV_055_2() {
        // 1. Capture fresh v4 onCreate schema columns
        fun readTableColumns(db: android.database.sqlite.SQLiteDatabase): List<Pair<String, String>> {
            val cols = mutableListOf<Pair<String, String>>()
            db.rawQuery("PRAGMA table_info(${HrvReadinessDbHelper.TABLE_HRV_READINESS});", null).use { c ->
                val nameIdx = c.getColumnIndexOrThrow("name")
                val typeIdx = c.getColumnIndexOrThrow("type")
                while (c.moveToNext()) {
                    cols.add(c.getString(nameIdx) to c.getString(typeIdx))
                }
            }
            return cols
        }

        val freshColumns = readTableColumns(manager.database)
        assertTrue(freshColumns.any { it.first == HrvReadinessDbHelper.COLUMN_SLEEP_BEDTIME_MIN && it.second == "INTEGER" })
        assertTrue(freshColumns.any { it.first == HrvReadinessDbHelper.COLUMN_SLEEP_WAKE_MIN && it.second == "INTEGER" })

        // 2. Build an authentic v3 database with a historical entry lacking bedtime/wake columns
        manager.close()
        context.deleteDatabase(HrvReadinessDbHelper.DB_NAME)
        HrvReadinessDatabaseManager.resetForTesting(null)

        val dbPath = context.getDatabasePath(HrvReadinessDbHelper.DB_NAME)
        dbPath.parentFile?.mkdirs()
        val legacyDb = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(dbPath, null)
        legacyDb.execSQL(
            """
            CREATE TABLE ${HrvReadinessDbHelper.TABLE_HRV_READINESS} (
                ${HrvReadinessDbHelper.COLUMN_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                ${HrvReadinessDbHelper.COLUMN_TIMESTAMP_MS} INTEGER NOT NULL,
                ${HrvReadinessDbHelper.COLUMN_DATE_ISO} TEXT NOT NULL,
                ${HrvReadinessDbHelper.COLUMN_TIMEZONE_ID} TEXT NOT NULL,
                ${HrvReadinessDbHelper.COLUMN_RESTING_HR_BPM} INTEGER,
                ${HrvReadinessDbHelper.COLUMN_RMSSD_MS} REAL,
                ${HrvReadinessDbHelper.COLUMN_LN_RMSSD} REAL,
                ${HrvReadinessDbHelper.COLUMN_HRV_SCORE_100} REAL,
                ${HrvReadinessDbHelper.COLUMN_SDNN_MS} REAL,
                ${HrvReadinessDbHelper.COLUMN_ARTIFACT_RATE_PCT} REAL,
                ${HrvReadinessDbHelper.COLUMN_DURATION_SEC} INTEGER,
                ${HrvReadinessDbHelper.COLUMN_POSTURE} TEXT NOT NULL,
                ${HrvReadinessDbHelper.COLUMN_IS_PRIMARY_FOR_DAY} INTEGER NOT NULL DEFAULT 0,
                ${HrvReadinessDbHelper.COLUMN_NOTES} TEXT,
                ${HrvReadinessDbHelper.COLUMN_SLEEP_DURATION_MIN} INTEGER,
                ${HrvReadinessDbHelper.COLUMN_SLEEP_QUALITY_1_5} INTEGER,
                ${HrvReadinessDbHelper.COLUMN_MORNING_ENERGY_1_5} INTEGER,
                ${HrvReadinessDbHelper.COLUMN_MUSCLE_SORENESS_1_5} INTEGER,
                ${HrvReadinessDbHelper.COLUMN_CONTEXT_TAGS} TEXT,
                ${HrvReadinessDbHelper.COLUMN_SENSOR_MODALITY} TEXT NOT NULL DEFAULT 'ECG'
            );
            """.trimIndent()
        )
        legacyDb.execSQL(
            """
            INSERT INTO ${HrvReadinessDbHelper.TABLE_HRV_READINESS} (
                ${HrvReadinessDbHelper.COLUMN_TIMESTAMP_MS}, ${HrvReadinessDbHelper.COLUMN_DATE_ISO},
                ${HrvReadinessDbHelper.COLUMN_TIMEZONE_ID}, ${HrvReadinessDbHelper.COLUMN_RESTING_HR_BPM},
                ${HrvReadinessDbHelper.COLUMN_RMSSD_MS}, ${HrvReadinessDbHelper.COLUMN_LN_RMSSD},
                ${HrvReadinessDbHelper.COLUMN_HRV_SCORE_100}, ${HrvReadinessDbHelper.COLUMN_POSTURE},
                ${HrvReadinessDbHelper.COLUMN_IS_PRIMARY_FOR_DAY}, ${HrvReadinessDbHelper.COLUMN_SLEEP_DURATION_MIN}
            ) VALUES (1731222000000, '2026-11-10', 'Europe/Berlin', 51, 64.0, 4.16, 83.2, 'SUPINE', 1, 465);
            """.trimIndent()
        )
        legacyDb.version = 3
        legacyDb.close()

        // 3. Reopen through HrvReadinessDatabaseManager -> triggers onUpgrade(3 -> 4)
        manager = HrvReadinessDatabaseManager.getInstance(context)
        val upgradedColumns = readTableColumns(manager.database)
        assertEquals("Upgraded v3->v4 schema must match fresh v4 onCreate 1:1", freshColumns, upgradedColumns)
        assertEquals(4, manager.database.version)

        val historical = manager.getAllEntries().single()
        assertEquals(465, historical.sleepDurationMin)
        assertNull("Historical entry sleepBedtimeMin must migrate as null", historical.sleepBedtimeMin)
        assertNull("Historical entry sleepWakeMin must migrate as null", historical.sleepWakeMin)

        // 4. Insert a new v4 entry with bedtime & wake-up and verify round-trip
        val newId = manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1731308400000L,
                dateIso = "2026-12-01",
                timezoneId = "Europe/Berlin",
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true,
                sleepDurationMin = 445,
                sleepBedtimeMin = 23 * 60 + 15,
                sleepWakeMin = 6 * 60 + 40
            )
        )
        val inserted = manager.getEntryById(newId)
        assertNotNull(inserted)
        assertEquals(445, inserted!!.sleepDurationMin)
        assertEquals(23 * 60 + 15, inserted.sleepBedtimeMin)
        assertEquals(6 * 60 + 40, inserted.sleepWakeMin)
        assertEquals(listOf(inserted), manager.getEntriesForDateIso("2026-12-01"))
    }

    @Test
    fun hasEcgMorningHrvHistory_filtersOpticalWellnessAndOvernightRows_TST_HRV_049() {
        // REQ-HRV-049.2 / TST-HRV-049.2 (ATT-10472): O(1) ECG morning HRV existence check
        assertFalse("Empty DB has no ECG baseline history", manager.hasEcgMorningHrvHistory())

        // 1. Optical PPI morning HRV entry must not count as ECG history
        manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1732000000000L,
                dateIso = "2026-12-01",
                timezoneId = "UTC",
                restingHrBpm = 54,
                rmssdMs = 52.0,
                lnRmssd = ln(52.0),
                hrvScore100 = 79.0,
                durationSec = 60,
                posture = HrvPosture.SEATED,
                isPrimaryForDay = true,
                sensorModality = HrvSensorModality.OPTICAL_PPI
            )
        )
        assertFalse("Optical-only history must return false", manager.hasEcgMorningHrvHistory())

        // 2. Standalone wellness-only row (rmssdMs == null, defaults to ECG modality) must not count
        manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1732086400000L,
                dateIso = "2026-12-02",
                timezoneId = "UTC",
                restingHrBpm = null,
                rmssdMs = null,
                lnRmssd = null,
                hrvScore100 = null,
                durationSec = null,
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true,
                sleepDurationMin = 450,
                sleepQuality1To5 = 4
            )
        )
        assertFalse("Standalone wellness-only row must return false", manager.hasEcgMorningHrvHistory())

        // 3. Health Connect OVERNIGHT_WEARABLE import (defaults to ECG modality) must not count
        manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1732172800000L,
                dateIso = "2026-12-03",
                timezoneId = "UTC",
                restingHrBpm = 49,
                rmssdMs = 68.0,
                lnRmssd = ln(68.0),
                hrvScore100 = 84.4,
                durationSec = 3600,
                posture = HrvPosture.OVERNIGHT_WEARABLE,
                isPrimaryForDay = true,
                sensorModality = HrvSensorModality.ECG
            )
        )
        assertFalse("Overnight wearable import must return false", manager.hasEcgMorningHrvHistory())

        // 4. Zero-rMSSD invalid ECG row must not count
        manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1732259200000L,
                dateIso = "2026-12-04",
                timezoneId = "UTC",
                restingHrBpm = 52,
                rmssdMs = 0.0,
                lnRmssd = 0.0,
                hrvScore100 = 0.0,
                durationSec = 60,
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = false,
                sensorModality = HrvSensorModality.ECG
            )
        )
        assertFalse("Zero-rMSSD ECG row must return false", manager.hasEcgMorningHrvHistory())

        // 5. Genuine ECG morning HRV row must return true
        val ecgId = manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1732345600000L,
                dateIso = "2026-12-05",
                timezoneId = "UTC",
                restingHrBpm = 50,
                rmssdMs = 64.5,
                lnRmssd = ln(64.5),
                hrvScore100 = 83.3,
                durationSec = 60,
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true,
                sensorModality = HrvSensorModality.ECG
            )
        )
        assertTrue("Valid ECG morning HRV entry must return true", manager.hasEcgMorningHrvHistory())

        // 6. Deleting the ECG morning HRV row returns false again
        assertTrue(manager.deleteEntry(ecgId))
        assertFalse("After deleting the only ECG morning row, must return false", manager.hasEcgMorningHrvHistory())
    }

    @Tst("TST-PER-039.3")
    @Test
    fun hasCompletedMorningCheck_excludesOvernightWearableImports_tstPer039_3() {
        val dateIso = "2026-12-22"
        manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1_766_386_800_000L,
                dateIso = dateIso,
                timezoneId = "UTC",
                restingHrBpm = 50,
                rmssdMs = null,
                lnRmssd = null,
                posture = HrvPosture.OVERNIGHT_WEARABLE,
                isPrimaryForDay = true,
                notes = "HealthConnect:fi.polar.polarflow",
                sleepDurationMin = 450
            )
        )
        assertFalse(
            "Passive OVERNIGHT_WEARABLE Health Connect import must not mark waking Morning Check complete",
            manager.hasCompletedMorningCheck(dateIso)
        )

        manager.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1_766_390_400_000L,
                dateIso = dateIso,
                timezoneId = "UTC",
                restingHrBpm = 52,
                rmssdMs = 64.0,
                lnRmssd = ln(64.0),
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true
            )
        )
        assertTrue(
            "Waking Morning Check entry must mark morning check complete",
            manager.hasCompletedMorningCheck(dateIso)
        )
    }
}
