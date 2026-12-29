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

@file:Suppress("PackageNaming")

package com.atrainingtracker.banalservice.devices.bluetooth_le.polar

import android.content.ContentValues
import android.content.Context
import android.util.Pair
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesHrRrBackfillHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesHrRrBackfillHelper.HrRrSample
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * SQLite integration tests verifying gap-only `SensorType.HR` patching, preservation of valid HR,
 * GPS, speed, cadence, and power samples, `calcHeartRateStats()`, and zero `WorkoutRr.db`
 * pollution (`ATT-7924`, `REQ-SET-109.1`, `REQ-SET-109.2`, `TST-SET-111.1`, `TST-SET-111.3`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkoutSamplesHrBackfillTest {

    @Test
    @Suppress("LongMethod")
    fun testPatchMissingHeartRateSamples_preservesValidHrAndOtherSensorsAndComputesStats() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        val samplesDb = WorkoutSamplesDatabaseManager.getInstance(context)
        val baseFileName = "2026-11-15_150000_verity_test"
        val table = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDb.createNewTable(baseFileName, listOf(SensorType.HR, SensorType.LATITUDE, SensorType.POWER))
        val db = samplesDb.database
        assertTrue(samplesDb.existsTable(baseFileName))

        val timeCol = WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME
        val t0Sec = 1_700_000_000L
        // Row 1: live HR = 128 present -> MUST stay 128 even if offline sample is 135
        db.insertOrThrow(
            table,
            null,
            ContentValues().apply {
                put(timeCol, "2023-11-14 22:13:20")
                put(SensorType.HR.name, 128)
                put(SensorType.LATITUDE.name, 48.1000)
                put(SensorType.POWER.name, 220)
            }
        )
        // Row 2: HR NULL -> MUST be patched with offline 144 while preserving LATITUDE and POWER
        db.insertOrThrow(
            table,
            null,
            ContentValues().apply {
                put(timeCol, "2023-11-14 22:13:21")
                putNull(SensorType.HR.name)
                put(SensorType.LATITUDE.name, 48.1001)
                put(SensorType.POWER.name, 240)
            }
        )
        // Row 3: HR = 0 -> MUST be patched with offline 160 while preserving LATITUDE and POWER
        db.insertOrThrow(
            table,
            null,
            ContentValues().apply {
                put(timeCol, "2023-11-14 22:13:22")
                put(SensorType.HR.name, 0)
                put(SensorType.LATITUDE.name, 48.1002)
                put(SensorType.POWER.name, 260)
            }
        )

        assertTrue(samplesDb.hasMissingHeartRateSamples(baseFileName))

        val hrPairs = listOf(
            Pair(t0Sec * 1000L, 135),
            Pair((t0Sec + 1L) * 1000L, 144),
            Pair((t0Sec + 2L) * 1000L, 160)
        )
        val patched = samplesDb.patchMissingHeartRateSamples(baseFileName, t0Sec * 1000L, hrPairs)
        assertEquals(2, patched)
        assertFalse(samplesDb.hasMissingHeartRateSamples(baseFileName))

        val rows = mutableListOf<Triple<Int, Double, Int>>()
        db.rawQuery("SELECT HR, LATITUDE, POWER FROM $table ORDER BY _id ASC", null).use { cursor ->
            while (cursor.moveToNext()) {
                rows.add(Triple(cursor.getInt(0), cursor.getDouble(1), cursor.getInt(2)))
            }
        }
        assertEquals(3, rows.size)
        assertEquals(128, rows[0].first)
        assertEquals(48.1000, rows[0].second, 1e-6)
        assertEquals(220, rows[0].third)
        assertEquals(144, rows[1].first)
        assertEquals(48.1001, rows[1].second, 1e-6)
        assertEquals(240, rows[1].third)
        assertEquals(160, rows[2].first)
        assertEquals(48.1002, rows[2].second, 1e-6)
        assertEquals(260, rows[2].third)

        val stats = samplesDb.calcHeartRateStats(baseFileName)
        assertNotNull(stats)
        assertEquals(128.0, stats!!.min, 1e-6)
        assertEquals(160.0, stats.max, 1e-6)
        assertEquals(144.0, stats.avg, 1e-6)
        assertEquals(3, stats.count)

        val rrRepo = WorkoutRrRepository.getInstance(context)
        assertTrue(rrRepo.getIntervalsForWorkoutBlocking(999L).isEmpty())
    }

    // REQ-SET-130.2 / TST-SET-132.2
    @Test
    fun testPatchMissingHeartRateSamples_rejectsOneHourTimezoneShiftWithoutConstantClamping_TST_SET_132_2() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        val samplesDb = WorkoutSamplesDatabaseManager.getInstance(context)
        val baseFileName = "2026-11-22_104306_cet_shift_repro"
        val table = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDb.createNewTable(baseFileName, listOf(SensorType.HR))
        val db = samplesDb.database
        val timeCol = WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME

        // Reproduces Pixel 10 Workout 2430 (09:43:06Z..09:45:27Z UTC = 10:43:06..10:45:27 CET):
        // initial gap + live HR + mid-workout gap + live HR
        val t0UtcSec = java.time.Instant.parse("2026-11-22T09:43:06Z").epochSecond
        val formatter = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(java.time.ZoneOffset.UTC)
        for (s in 0..140) {
            val timeStr = formatter.format(java.time.Instant.ofEpochSecond(t0UtcSec + s))
            val cv = ContentValues().apply {
                put(timeCol, timeStr)
                when {
                    s in 13..73 -> put(SensorType.HR.name, 87 + (s % 15))
                    s in 134..140 -> put(SensorType.HR.name, 108 - (s - 134) / 2)
                    else -> putNull(SensorType.HR.name)
                }
            }
            db.insertOrThrow(table, null, cv)
        }

        // Offline HR shifted -1 hour earlier (08:43:08Z..08:45:29Z), ending at 106 bpm
        val shiftedAnchorMs = (t0UtcSec - 3_600L + 2L) * 1_000L
        val shiftedPairs = (0..140).map { i ->
            val bpm = if (i == 140) 106 else 88 + (i % 20)
            Pair(shiftedAnchorMs + i * 1_000L, bpm)
        }

        val patched = samplesDb.patchMissingHeartRateSamples(baseFileName, shiftedAnchorMs, shiftedPairs)
        assertEquals("1-hour shifted series must patch 0 rows and never flat-line clamp to 106 bpm", 0, patched)
        assertTrue(samplesDb.hasMissingHeartRateSamples(baseFileName))

        var nonNullGapRows = 0
        db.rawQuery("SELECT HR FROM $table WHERE _id <= 13 OR (_id BETWEEN 75 AND 134)", null).use { c ->
            while (c.moveToNext()) {
                if (!c.isNull(0)) nonNullGapRows++
            }
        }
        assertEquals("Zero missing gap rows may be corrupted by out-of-window samples", 0, nonNullGapRows)
    }

    // REQ-SET-130.2 / TST-SET-132.2
    @Test
    @Suppress("LongMethod")
    fun testPatchMissingHeartRateSamples_enforcesExact5000MsBoundaryAndPatchesAuthenticDynamicGaps_TST_SET_132_2() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        val samplesDb = WorkoutSamplesDatabaseManager.getInstance(context)
        val baseFileName = "2026-11-22_104306_boundary_and_dynamic"
        val table = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDb.createNewTable(baseFileName, listOf(SensorType.HR, SensorType.POWER))
        val db = samplesDb.database
        val timeCol = WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME
        val t0Sec = java.time.Instant.parse("2026-11-22T09:43:06Z").epochSecond
        val formatter = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(java.time.ZoneOffset.UTC)

        // Rows at offsets: 0s (6s before first offline sample -> >5000ms REJECT),
        // 1s (5s before first offline sample -> ==5000ms ACCEPT),
        // 6s..8s (exact dynamic 1-Hz offline samples 91, 95, 99),
        // 9s (live HR 102 -> MUST preserve),
        // 13s (5s after last offline sample 8s -> ==5000ms ACCEPT),
        // 14s (6s after last offline sample 8s -> >5000ms REJECT)
        val rowSpecs = listOf(
            Triple(0L, null, 180),
            Triple(1L, null, 185),
            Triple(6L, null, 190),
            Triple(7L, null, 195),
            Triple(8L, null, 200),
            Triple(9L, 102, 205),
            Triple(13L, null, 210),
            Triple(14L, null, 215)
        )
        for ((offsetSec, liveHr, power) in rowSpecs) {
            db.insertOrThrow(
                table,
                null,
                ContentValues().apply {
                    put(timeCol, formatter.format(java.time.Instant.ofEpochSecond(t0Sec + offsetSec)))
                    if (liveHr != null) put(SensorType.HR.name, liveHr) else putNull(SensorType.HR.name)
                    put(SensorType.POWER.name, power)
                }
            )
        }

        val offlinePairs = listOf(
            Pair((t0Sec + 6L) * 1_000L, 91),
            Pair((t0Sec + 7L) * 1_000L, 95),
            Pair((t0Sec + 8L) * 1_000L, 99)
        )
        assertEquals(5_000L, WorkoutSamplesDatabaseManager.MAX_HR_MATCH_TOLERANCE_MS)
        val patched = samplesDb.patchMissingHeartRateSamples(baseFileName, (t0Sec + 6L) * 1_000L, offlinePairs)
        assertEquals("Only rows within <= 5000 ms (offsets 1, 6, 7, 8, 13) should be patched", 5, patched)

        val actualHrAndPower = mutableListOf<Pair<Int?, Int>>()
        db.rawQuery("SELECT HR, POWER FROM $table ORDER BY _id ASC", null).use { c ->
            while (c.moveToNext()) {
                val hr = if (c.isNull(0)) null else c.getInt(0)
                actualHrAndPower.add(Pair(hr, c.getInt(1)))
            }
        }
        assertEquals(null, actualHrAndPower[0].first)   // 0s: 6000 ms away -> skipped
        assertEquals(91, actualHrAndPower[1].first)     // 1s: 5000 ms away -> boundary accepted
        assertEquals(91, actualHrAndPower[2].first)     // 6s: exact dynamic sample
        assertEquals(95, actualHrAndPower[3].first)     // 7s: exact dynamic sample
        assertEquals(99, actualHrAndPower[4].first)     // 8s: exact dynamic sample
        assertEquals(102, actualHrAndPower[5].first)    // 9s: live HR preserved
        assertEquals(99, actualHrAndPower[6].first)     // 13s: 5000 ms away -> boundary accepted
        assertEquals(null, actualHrAndPower[7].first)   // 14s: 6000 ms away -> skipped
        assertEquals(180, actualHrAndPower[0].second)
        assertEquals(215, actualHrAndPower[7].second)

        // Empty-table swim-only insert path must remain preserved
        val emptyTableBase = "2026-11-22_110000_empty_swim_table"
        samplesDb.createNewTable(emptyTableBase, listOf(SensorType.HR))
        val inserted = samplesDb.patchMissingHeartRateSamples(emptyTableBase, (t0Sec + 6L) * 1_000L, offlinePairs)
        assertEquals("Empty-table insert path must remain preserved", 3, inserted)
    }

    @Tst("TST-SET-141.1")
    @Test
    @Suppress("LongMethod")
    fun testPatchMissingHrAndRrSamples_dualHrmPreservesLiveMainHrAndFillsRrAndPerDeviceIdempotently_TST_SET_141_1() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        val samplesDb = WorkoutSamplesDatabaseManager.getInstance(context)
        val baseFileName = "2026-12-02_190618_dual_hrm"
        val table = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDb.createNewTable(baseFileName, listOf(SensorType.HR, SensorType.RR_INTERVAL, SensorType.POWER))
        val db = samplesDb.database
        val h10HrCol = WorkoutSamplesHrRrBackfillHelper.quoteSqlIdentifier("HR (Polar H10)")
        val h10RrCol = WorkoutSamplesHrRrBackfillHelper.quoteSqlIdentifier("RR_INTERVAL (Polar H10)")
        val verityHrCol = WorkoutSamplesHrRrBackfillHelper.quoteSqlIdentifier("HR (Polar Verity Sense)")
        db.execSQL("ALTER TABLE $table ADD COLUMN $h10HrCol int")
        db.execSQL("ALTER TABLE $table ADD COLUMN $h10RrCol int")
        db.execSQL("ALTER TABLE $table ADD COLUMN $verityHrCol int")

        val timeCol = WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME
        val t0Sec = java.time.Instant.parse("2026-12-02T18:06:18Z").epochSecond
        val fmt = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(java.time.ZoneOffset.UTC)

        // Row 0: both sensors live -> must remain untouched
        db.insertOrThrow(table, null, ContentValues().apply {
            put(timeCol, fmt.format(java.time.Instant.ofEpochSecond(t0Sec)))
            put(SensorType.HR.name, 140)
            put(SensorType.RR_INTERVAL.name, 428)
            put(SensorType.POWER.name, 250)
            put(h10HrCol, 140)
            put(h10RrCol, 428)
            put(verityHrCol, 139)
        })
        // Row 1: H10 dropped, Verity Sense kept main HR=154 non-null -> RR & H10 cols filled, main HR preserved
        db.insertOrThrow(table, null, ContentValues().apply {
            put(timeCol, fmt.format(java.time.Instant.ofEpochSecond(t0Sec + 10)))
            put(SensorType.HR.name, 154)
            putNull(SensorType.RR_INTERVAL.name)
            put(SensorType.POWER.name, 260)
            putNull(h10HrCol)
            putNull(h10RrCol)
            put(verityHrCol, 154)
        })
        // Row 2: Main HR non-null, H10 HR non-null, RR cols NULL, matched beat has rrMs=null -> no-op row skipped, NULL preserved
        db.insertOrThrow(table, null, ContentValues().apply {
            put(timeCol, fmt.format(java.time.Instant.ofEpochSecond(t0Sec + 11)))
            put(SensorType.HR.name, 155)
            putNull(SensorType.RR_INTERVAL.name)
            put(SensorType.POWER.name, 265)
            put(h10HrCol, 155)
            putNull(h10RrCol)
            put(verityHrCol, 155)
        })
        // Row 3: Out-of-window (20s after last offline beat > 5000ms) -> skipped cleanly
        db.insertOrThrow(table, null, ContentValues().apply {
            put(timeCol, fmt.format(java.time.Instant.ofEpochSecond(t0Sec + 35)))
            put(SensorType.HR.name, 158)
            putNull(SensorType.RR_INTERVAL.name)
            put(SensorType.POWER.name, 270)
            putNull(h10HrCol)
            putNull(h10RrCol)
            put(verityHrCol, 158)
        })

        assertFalse("Main HR is 100% populated by Verity Sense", samplesDb.hasMissingHeartRateSamples(baseFileName))
        assertTrue(
            "Dual-HRM missing RR/H10 per-device cells must be detected",
            samplesDb.hasMissingPerDeviceOrRrSamples(baseFileName, "Polar H10")
        )

        val offlineSamples = listOf(
            HrRrSample(t0Sec * 1_000L, 142, 422),
            HrRrSample((t0Sec + 10L) * 1_000L, 148, 405),
            HrRrSample((t0Sec + 11L) * 1_000L, 150, null)
        )
        val firstPass = samplesDb.patchMissingHrAndRrSamples(baseFileName, t0Sec * 1_000L, offlineSamples, "Polar H10")
        assertEquals("Only Row 1 has patchable cells (Row 2 is no-op, Row 3 is >5s)", 1, firstPass.patchedRowCount)
        assertEquals("Only per-device HR (Polar H10) cell patched on Row 1", 1, firstPass.hrCellsPatched)
        assertEquals("Both main RR_INTERVAL and RR_INTERVAL (Polar H10) cells patched on Row 1", 2, firstPass.rrCellsPatched)

        // Second pass must be 100% idempotent
        val secondPass = samplesDb.patchMissingHrAndRrSamples(baseFileName, t0Sec * 1_000L, offlineSamples, "Polar H10")
        assertEquals(0, secondPass.patchedRowCount)
        assertEquals(0, secondPass.hrCellsPatched)
        assertEquals(0, secondPass.rrCellsPatched)

        db.rawQuery(
            "SELECT HR, RR_INTERVAL, $h10HrCol, $h10RrCol, $verityHrCol, POWER FROM $table ORDER BY _id ASC",
            null
        ).use { c ->
            assertTrue(c.moveToNext()) // Row 0 untouched
            assertEquals(140, c.getInt(0))
            assertEquals(428, c.getInt(1))
            assertEquals(140, c.getInt(2))
            assertEquals(428, c.getInt(3))
            assertEquals(139, c.getInt(4))
            assertEquals(250, c.getInt(5))

            assertTrue(c.moveToNext()) // Row 1: main HR stays 154, RR & H10 filled
            assertEquals("Main HR from Verity Sense must NOT be overwritten", 154, c.getInt(0))
            assertEquals(405, c.getInt(1))
            assertEquals(148, c.getInt(2))
            assertEquals(405, c.getInt(3))
            assertEquals(154, c.getInt(4))
            assertEquals(260, c.getInt(5))

            assertTrue(c.moveToNext()) // Row 2: COALESCE(NULL, col) preserves NULL, never writes 0
            assertEquals(155, c.getInt(0))
            assertTrue("NULL RR_INTERVAL must stay NULL when matched sample has rrMs=null", c.isNull(1))
            assertEquals(155, c.getInt(2))
            assertTrue("NULL per-device RR must stay NULL when matched sample has rrMs=null", c.isNull(3))

            assertTrue(c.moveToNext()) // Row 3: out of 5s window stays NULL
            assertEquals(158, c.getInt(0))
            assertTrue(c.isNull(1))
            assertTrue(c.isNull(2))
            assertTrue(c.isNull(3))
        }
    }

    @Tst("TST-SET-141.1")
    @Test
    @Suppress("LongMethod")
    fun testPatchMissingHrAndRrSamples_quotingAbsentColsHrOnlyFallbackAndEmptyTable_TST_SET_141_1() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        val samplesDb = WorkoutSamplesDatabaseManager.getInstance(context)
        val db = samplesDb.database
        val timeCol = WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME
        val t0Sec = 1_700_000_000L
        val fmt = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(java.time.ZoneOffset.UTC)

        // 1. Zero-gap fast-path guard: table with ONLY main HR (no RR or H10 per-device columns) -> false
        val hrOnlyBase = "2026-12-03_080000_hr_only"
        val hrOnlyTable = WorkoutSamplesDatabaseManager.getTableName(hrOnlyBase)
        samplesDb.createNewTable(hrOnlyBase, listOf(SensorType.HR))
        db.insertOrThrow(hrOnlyTable, null, ContentValues().apply {
            put(timeCol, fmt.format(java.time.Instant.ofEpochSecond(t0Sec)))
            put(SensorType.HR.name, 130)
        })
        assertFalse(
            "Absent RR/H10 columns must return false to preserve Zero-Gap Fast Path",
            samplesDb.hasMissingPerDeviceOrRrSamples(hrOnlyBase, "Polar H10")
        )

        // 2. !hasRrData omits RR_INTERVAL creation and does not touch per-device H10 column via HR-only API
        val verityBase = "2026-12-03_080500_verity_hr_only"
        val verityTable = WorkoutSamplesDatabaseManager.getTableName(verityBase)
        samplesDb.createNewTable(verityBase, listOf(SensorType.HR))
        val qH10Hr = WorkoutSamplesHrRrBackfillHelper.quoteSqlIdentifier("HR (Polar H10)")
        db.execSQL("ALTER TABLE $verityTable ADD COLUMN $qH10Hr int")
        db.insertOrThrow(verityTable, null, ContentValues().apply {
            put(timeCol, fmt.format(java.time.Instant.ofEpochSecond(t0Sec)))
            putNull(SensorType.HR.name)
            putNull(qH10Hr)
        })
        val hrOnlyPatched = samplesDb.patchMissingHeartRateSamples(verityBase, t0Sec * 1_000L, listOf(Pair(t0Sec * 1_000L, 145)))
        assertEquals(1, hrOnlyPatched)
        assertFalse("HR-only patch must not create RR_INTERVAL column", SqliteSchemaUtils.hasColumn(db, verityTable, SensorType.RR_INTERVAL.name))
        db.rawQuery("SELECT HR, $qH10Hr FROM $verityTable", null).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(145, c.getInt(0))
            assertTrue("HR-only Verity backfill must not write into Polar H10 per-device column", c.isNull(1))
        }

        // 3. Apostrophe + embedded double-quote SQL identifier safety + never fabricating absent per-device cols
        val specialDev = "Rainer's \"H10\""
        val specialBase = "2026-12-03_081000_special_quote"
        val specialTable = WorkoutSamplesDatabaseManager.getTableName(specialBase)
        samplesDb.createNewTable(specialBase, listOf(SensorType.HR))
        val qSpecHr = WorkoutSamplesHrRrBackfillHelper.quoteSqlIdentifier("HR ($specialDev)")
        db.execSQL("ALTER TABLE $specialTable ADD COLUMN $qSpecHr int")
        db.insertOrThrow(specialTable, null, ContentValues().apply {
            put(timeCol, fmt.format(java.time.Instant.ofEpochSecond(t0Sec)))
            putNull(SensorType.HR.name)
            putNull(qSpecHr)
        })
        val specResult = samplesDb.patchMissingHrAndRrSamples(
            specialBase, t0Sec * 1_000L, listOf(HrRrSample(t0Sec * 1_000L, 150, 400)), specialDev
        )
        assertEquals(1, specResult.patchedRowCount)
        assertEquals(2, specResult.hrCellsPatched)
        assertEquals(1, specResult.rrCellsPatched)
        assertFalse(
            "Absent per-device RR column must never be fabricated",
            SqliteSchemaUtils.hasColumn(db, specialTable, "RR_INTERVAL ($specialDev)")
        )
        db.rawQuery("SELECT HR, RR_INTERVAL, $qSpecHr FROM $specialTable", null).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(150, c.getInt(0))
            assertEquals(400, c.getInt(1))
            assertEquals(150, c.getInt(2))
        }

        // 4. Distinct-name Set<String> unique H10 fallback (when renamed deviceName matches 0 cols) vs ambiguous 2-H10 skip
        val fallbackBase = "2026-12-03_081500_renamed_h10"
        val fallbackTable = WorkoutSamplesDatabaseManager.getTableName(fallbackBase)
        samplesDb.createNewTable(fallbackBase, listOf(SensorType.HR, SensorType.RR_INTERVAL))
        val qRenamedHr = WorkoutSamplesHrRrBackfillHelper.quoteSqlIdentifier("HR (Polar H10 250FA637)")
        val qRenamedRr = WorkoutSamplesHrRrBackfillHelper.quoteSqlIdentifier("RR_INTERVAL (Polar H10 250FA637)")
        db.execSQL("ALTER TABLE $fallbackTable ADD COLUMN $qRenamedHr int")
        db.execSQL("ALTER TABLE $fallbackTable ADD COLUMN $qRenamedRr int")
        db.insertOrThrow(fallbackTable, null, ContentValues().apply {
            put(timeCol, fmt.format(java.time.Instant.ofEpochSecond(t0Sec)))
            put(SensorType.HR.name, 140)
            putNull(SensorType.RR_INTERVAL.name)
            putNull(qRenamedHr)
            putNull(qRenamedRr)
        })
        val fbRes = samplesDb.patchMissingHrAndRrSamples(
            fallbackBase, t0Sec * 1_000L, listOf(HrRrSample(t0Sec * 1_000L, 141, 425)), "Renamed Strap"
        )
        assertEquals(1, fbRes.patchedRowCount)
        assertEquals(1, fbRes.hrCellsPatched)
        assertEquals(2, fbRes.rrCellsPatched)

        // Ambiguous 2 distinct H10 per-device columns with non-matching deviceName -> skips per-device cols, patches main RR only
        val ambigBase = "2026-12-03_081700_ambig_two_h10"
        val ambigTable = WorkoutSamplesDatabaseManager.getTableName(ambigBase)
        samplesDb.createNewTable(ambigBase, listOf(SensorType.HR, SensorType.RR_INTERVAL))
        val qH10AHr = WorkoutSamplesHrRrBackfillHelper.quoteSqlIdentifier("HR (Polar H10 A)")
        val qH10BHr = WorkoutSamplesHrRrBackfillHelper.quoteSqlIdentifier("HR (Polar H10 B)")
        db.execSQL("ALTER TABLE $ambigTable ADD COLUMN $qH10AHr int")
        db.execSQL("ALTER TABLE $ambigTable ADD COLUMN $qH10BHr int")
        db.insertOrThrow(ambigTable, null, ContentValues().apply {
            put(timeCol, fmt.format(java.time.Instant.ofEpochSecond(t0Sec)))
            put(SensorType.HR.name, 140)
            putNull(SensorType.RR_INTERVAL.name)
            putNull(qH10AHr)
            putNull(qH10BHr)
        })
        val ambigRes = samplesDb.patchMissingHrAndRrSamples(
            ambigBase, t0Sec * 1_000L, listOf(HrRrSample(t0Sec * 1_000L, 142, 420)), "Renamed Strap"
        )
        assertEquals(1, ambigRes.patchedRowCount)
        assertEquals("Ambiguous 2-H10 fallback must skip per-device HR columns", 0, ambigRes.hrCellsPatched)
        assertEquals("Main RR_INTERVAL still patched", 1, ambigRes.rrCellsPatched)
        db.rawQuery("SELECT $qH10AHr, $qH10BHr FROM $ambigTable", null).use { c ->
            assertTrue(c.moveToFirst())
            assertTrue(c.isNull(0))
            assertTrue(c.isNull(1))
        }

        // 5. Empty-table swim insert populates HR + RR_INTERVAL with exact counts
        val emptySwimBase = "2026-12-03_082000_empty_h10_swim"
        samplesDb.createNewTable(emptySwimBase, listOf(SensorType.HR))
        val swimRes = samplesDb.patchMissingHrAndRrSamples(
            emptySwimBase,
            t0Sec * 1_000L,
            listOf(HrRrSample(t0Sec * 1_000L, 132, 454), HrRrSample((t0Sec + 1L) * 1_000L, 135, 444)),
            "Polar H10"
        )
        assertEquals(2, swimRes.patchedRowCount)
        assertEquals(2, swimRes.hrCellsPatched)
        assertEquals(2, swimRes.rrCellsPatched)
    }

    @Tst("TST-SET-154.4")
    @Test
    @Suppress("LongMethod")
    fun testHasMissingHeartRateSamples_initialBleStartupGraceVsGenuineDropouts_TST_SET_154_4() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        val samplesDb = WorkoutSamplesDatabaseManager.getInstance(context)
        val db = samplesDb.database
        val timeCol = WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME
        val t0Sec = java.time.Instant.parse("2026-12-22T16:52:33Z").epochSecond
        val fmt = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(java.time.ZoneOffset.UTC)

        fun createRows(baseName: String, specs: List<kotlin.Pair<Long, Int?>>): String {
            samplesDb.createNewTable(baseName, listOf(SensorType.HR))
            val table = WorkoutSamplesDatabaseManager.getTableName(baseName)
            for ((offsetSec, hr) in specs) {
                db.insertOrThrow(
                    table,
                    null,
                    ContentValues().apply {
                        put(timeCol, fmt.format(java.time.Instant.ofEpochSecond(t0Sec + offsetSec)))
                        if (hr != null) put(SensorType.HR.name, hr) else putNull(SensorType.HR.name)
                    }
                )
            }
            return table
        }

        // 1. Pixel 10 2026-12-22_175232 repro: row #1 HR NULL, rows #2..#30 populated -> false (grace)
        val reproBase = "2026-12-22_175232_row1_null"
        val reproTable = createRows(reproBase, listOf(0L to null) + (1L..29L).map { it to (120 + it.toInt()) })
        assertFalse("Single row-1 BLE startup NULL must not trigger backfill", samplesDb.hasMissingHeartRateSamples(reproBase))
        assertTrue(
            "Explicit 0-second grace must still report leading missing row",
            WorkoutSamplesHrRrBackfillHelper.hasMissingHeartRateSamples(db, reproTable, maxStartupGraceSeconds = 0L)
        )

        // 2. Exact 5-row / 5-second boundary (rows #1..#5 NULL/0 at t+0..t+4, first valid HR at t+5) -> false
        val grace5Base = "2026-12-22_175300_grace5"
        createRows(
            grace5Base,
            listOf(0L to null, 1L to 0, 2L to null, 3L to null, 4L to null) + (5L..20L).map { it to 135 }
        )
        assertFalse("5 leading null/zero rows spanning 5s must stay within startup grace", samplesDb.hasMissingHeartRateSamples(grace5Base))

        // 3. 6 leading null rows (exceeds 5-row / 5s grace) -> true
        val overRowsBase = "2026-12-22_175400_over6"
        createRows(overRowsBase, (0L..5L).map { it to null } + (6L..20L).map { it to 135 })
        assertTrue("6 leading null rows must trigger backfill", samplesDb.hasMissingHeartRateSamples(overRowsBase))

        // 4. Sparse table: only 1 leading null row at t+0, first valid HR at t+6 (> 5s elapsed) -> true
        val sparseBase = "2026-12-22_175500_sparse6s"
        createRows(sparseBase, listOf(0L to null, 6L to 140, 7L to 142))
        assertTrue("1 leading null row spanning > 5s elapsed must trigger backfill", samplesDb.hasMissingHeartRateSamples(sparseBase))

        // 5. Mid-workout single NULL dropout after warm-up -> true
        val midDropBase = "2026-12-22_175600_mid_null"
        createRows(midDropBase, listOf(0L to null, 1L to 130, 2L to 132, 3L to null, 4L to 135))
        assertTrue("Single mid-workout NULL HR after first valid HR must trigger backfill", samplesDb.hasMissingHeartRateSamples(midDropBase))

        // 6. Mid-workout single 0-bpm dropout -> true
        val midZeroBase = "2026-12-22_175700_mid_zero"
        createRows(midZeroBase, listOf(0L to 130, 1L to 132, 2L to 0, 3L to 135))
        assertTrue("Single mid-workout HR=0 after first valid HR must trigger backfill", samplesDb.hasMissingHeartRateSamples(midZeroBase))

        // 7. Trailing dropout at workout end -> true
        val trailingBase = "2026-12-22_175800_trailing"
        createRows(trailingBase, listOf(0L to 130, 1L to 132, 2L to null))
        assertTrue("Trailing missing HR at end of workout must trigger backfill", samplesDb.hasMissingHeartRateSamples(trailingBase))

        // 8. Zero valid HR rows (all-null within 5s, empty table, missing column, null/absent table) -> true
        val allNullBase = "2026-12-22_175900_all_null"
        createRows(allNullBase, listOf(0L to null, 1L to null, 2L to 0))
        assertTrue("All-null table must trigger backfill", samplesDb.hasMissingHeartRateSamples(allNullBase))

        val emptyBase = "2026-12-22_180000_empty"
        samplesDb.createNewTable(emptyBase, listOf(SensorType.HR))
        assertTrue("Empty table must trigger backfill", samplesDb.hasMissingHeartRateSamples(emptyBase))

        val noHrColBase = "2026-12-22_180100_no_hr_col"
        samplesDb.createNewTable(noHrColBase, listOf(SensorType.POWER))
        assertTrue("Table without HR column must trigger backfill", samplesDb.hasMissingHeartRateSamples(noHrColBase))
        assertTrue("Null baseFileName must return true", samplesDb.hasMissingHeartRateSamples(null))
        assertTrue("Non-existent table must return true", samplesDb.hasMissingHeartRateSamples("2026-12-22_missing_tbl"))
    }
}
