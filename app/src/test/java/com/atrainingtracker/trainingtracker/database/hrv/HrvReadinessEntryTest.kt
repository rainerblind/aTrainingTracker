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

import android.database.MatrixCursor
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * TST-PER-038.1: Unit tests verifying [HrvReadinessEntry] DTO mapping symmetry,
 * cursor extraction overloads, and content values conversion (Rule 20).
 */
@RunWith(RobolectricTestRunner::class)
class HrvReadinessEntryTest {

    private val columns = arrayOf(
        HrvReadinessDbHelper.COLUMN_ID,
        HrvReadinessDbHelper.COLUMN_TIMESTAMP_MS,
        HrvReadinessDbHelper.COLUMN_DATE_ISO,
        HrvReadinessDbHelper.COLUMN_TIMEZONE_ID,
        HrvReadinessDbHelper.COLUMN_RESTING_HR_BPM,
        HrvReadinessDbHelper.COLUMN_RMSSD_MS,
        HrvReadinessDbHelper.COLUMN_LN_RMSSD,
        HrvReadinessDbHelper.COLUMN_HRV_SCORE_100,
        HrvReadinessDbHelper.COLUMN_SDNN_MS,
        HrvReadinessDbHelper.COLUMN_ARTIFACT_RATE_PCT,
        HrvReadinessDbHelper.COLUMN_DURATION_SEC,
        HrvReadinessDbHelper.COLUMN_POSTURE,
        HrvReadinessDbHelper.COLUMN_IS_PRIMARY_FOR_DAY,
        HrvReadinessDbHelper.COLUMN_NOTES
    )

    private val fullColumns = arrayOf(
        HrvReadinessDbHelper.COLUMN_ID,
        HrvReadinessDbHelper.COLUMN_TIMESTAMP_MS,
        HrvReadinessDbHelper.COLUMN_DATE_ISO,
        HrvReadinessDbHelper.COLUMN_TIMEZONE_ID,
        HrvReadinessDbHelper.COLUMN_RESTING_HR_BPM,
        HrvReadinessDbHelper.COLUMN_RMSSD_MS,
        HrvReadinessDbHelper.COLUMN_LN_RMSSD,
        HrvReadinessDbHelper.COLUMN_HRV_SCORE_100,
        HrvReadinessDbHelper.COLUMN_SDNN_MS,
        HrvReadinessDbHelper.COLUMN_ARTIFACT_RATE_PCT,
        HrvReadinessDbHelper.COLUMN_DURATION_SEC,
        HrvReadinessDbHelper.COLUMN_POSTURE,
        HrvReadinessDbHelper.COLUMN_IS_PRIMARY_FOR_DAY,
        HrvReadinessDbHelper.COLUMN_NOTES,
        HrvReadinessDbHelper.COLUMN_SLEEP_DURATION_MIN,
        HrvReadinessDbHelper.COLUMN_SLEEP_QUALITY_1_5,
        HrvReadinessDbHelper.COLUMN_MORNING_ENERGY_1_5,
        HrvReadinessDbHelper.COLUMN_MUSCLE_SORENESS_1_5,
        HrvReadinessDbHelper.COLUMN_CONTEXT_TAGS
    )

    @Test
    fun fromCursor_and_fromCursorBatch_yieldIdenticalResults_Rule20() {
        val cursor = MatrixCursor(columns)
        cursor.addRow(
            arrayOf<Any?>(
                1L,
                1731222000000L,
                "2026-11-10",
                "Europe/Berlin",
                52,
                65.4,
                4.1805,
                83.61,
                78.2,
                1.2,
                180,
                "SUPINE",
                1,
                "Morning check"
            )
        )
        cursor.addRow(
            arrayOf<Any?>(
                2L,
                1731225600000L,
                "2026-11-10",
                "Europe/Berlin",
                58,
                45.0,
                3.8066,
                76.13,
                null,
                null,
                120,
                "SEATED",
                0,
                null
            )
        )

        // Single fromCursor mapping on row 1
        cursor.moveToPosition(0)
        val singleEntry1 = HrvReadinessEntry.fromCursor(cursor)

        // Single fromCursor mapping on row 2
        cursor.moveToPosition(1)
        val singleEntry2 = HrvReadinessEntry.fromCursor(cursor)

        // Batch fromCursorBatch mapping across entire cursor
        val batchEntries = HrvReadinessEntry.fromCursorBatch(cursor)

        assertEquals(2, batchEntries.size)
        assertEquals(singleEntry1, batchEntries[0])
        assertEquals(singleEntry2, batchEntries[1])

        // Verify row 1 values
        assertEquals(1L, singleEntry1.id)
        assertEquals(1731222000000L, singleEntry1.timestampMs)
        assertEquals("2026-11-10", singleEntry1.dateIso)
        assertEquals("Europe/Berlin", singleEntry1.timezoneId)
        assertEquals(52, singleEntry1.restingHrBpm)
        assertEquals(65.4, singleEntry1.rmssdMs!!, 1e-4)
        assertEquals(4.1805, singleEntry1.lnRmssd!!, 1e-4)
        assertEquals(83.61, singleEntry1.hrvScore100!!, 1e-4)
        assertEquals(78.2, singleEntry1.sdnnMs!!, 1e-4)
        assertEquals(1.2, singleEntry1.artifactRatePct!!, 1e-4)
        assertEquals(180, singleEntry1.durationSec)
        assertEquals(HrvPosture.SUPINE, singleEntry1.posture)
        assertTrue(singleEntry1.isPrimaryForDay)
        assertEquals("Morning check", singleEntry1.notes)

        // Verify row 2 null handling
        assertEquals(2L, singleEntry2.id)
        assertNull(singleEntry2.sdnnMs)
        assertNull(singleEntry2.artifactRatePct)
        assertNull(singleEntry2.notes)
        assertEquals(HrvPosture.SEATED, singleEntry2.posture)
        assertFalse(singleEntry2.isPrimaryForDay)
    }

    @Test
    fun toContentValues_preservesAllFields() {
        val entry = HrvReadinessEntry(
            id = 5L,
            timestampMs = 1731222000000L,
            dateIso = "2026-11-10",
            timezoneId = "UTC",
            restingHrBpm = 48,
            rmssdMs = 80.0,
            lnRmssd = 4.382,
            hrvScore100 = 87.64,
            sdnnMs = 95.0,
            artifactRatePct = 0.5,
            durationSec = 240,
            posture = HrvPosture.STANDING,
            isPrimaryForDay = true,
            notes = "Test Note"
        )

        val cv = entry.toContentValues()
        assertEquals(5L, cv.getAsLong(HrvReadinessDbHelper.COLUMN_ID))
        assertEquals(1731222000000L, cv.getAsLong(HrvReadinessDbHelper.COLUMN_TIMESTAMP_MS))
        assertEquals("2026-11-10", cv.getAsString(HrvReadinessDbHelper.COLUMN_DATE_ISO))
        assertEquals("UTC", cv.getAsString(HrvReadinessDbHelper.COLUMN_TIMEZONE_ID))
        assertEquals(48, cv.getAsInteger(HrvReadinessDbHelper.COLUMN_RESTING_HR_BPM).toInt())
        assertEquals(80.0, cv.getAsDouble(HrvReadinessDbHelper.COLUMN_RMSSD_MS), 1e-4)
        assertEquals(4.382, cv.getAsDouble(HrvReadinessDbHelper.COLUMN_LN_RMSSD), 1e-4)
        assertEquals(87.64, cv.getAsDouble(HrvReadinessDbHelper.COLUMN_HRV_SCORE_100), 1e-4)
        assertEquals(95.0, cv.getAsDouble(HrvReadinessDbHelper.COLUMN_SDNN_MS), 1e-4)
        assertEquals(0.5, cv.getAsDouble(HrvReadinessDbHelper.COLUMN_ARTIFACT_RATE_PCT), 1e-4)
        assertEquals(240, cv.getAsInteger(HrvReadinessDbHelper.COLUMN_DURATION_SEC).toInt())
        assertEquals("STANDING", cv.getAsString(HrvReadinessDbHelper.COLUMN_POSTURE))
        assertEquals(1, cv.getAsInteger(HrvReadinessDbHelper.COLUMN_IS_PRIMARY_FOR_DAY).toInt())
        assertEquals("Test Note", cv.getAsString(HrvReadinessDbHelper.COLUMN_NOTES))
    }

    @Test
    fun fromCursor_withWellnessFields_mapsSymmetrically_Rule20() {
        val cursor = MatrixCursor(fullColumns)
        cursor.addRow(
            arrayOf<Any?>(
                10L,
                1731308400000L,
                "2026-11-11",
                "Europe/Berlin",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                "SUPINE",
                1,
                "Standalone wellness check",
                465, // 7h 45m
                4,   // sleep quality
                5,   // morning energy
                2,   // muscle soreness
                "REST_DAY,GOOD_SLEEP"
            )
        )

        cursor.moveToPosition(0)
        val entry = HrvReadinessEntry.fromCursor(cursor)
        assertEquals(10L, entry.id)
        assertNull(entry.restingHrBpm)
        assertNull(entry.rmssdMs)
        assertNull(entry.lnRmssd)
        assertNull(entry.hrvScore100)
        assertNull(entry.sdnnMs)
        assertNull(entry.artifactRatePct)
        assertNull(entry.durationSec)
        assertEquals(465, entry.sleepDurationMin)
        assertEquals(4, entry.sleepQuality1To5)
        assertEquals(5, entry.morningEnergy1To5)
        assertEquals(2, entry.muscleSoreness1To5)
        assertEquals("REST_DAY,GOOD_SLEEP", entry.contextTags)
        assertTrue(entry.isPrimaryForDay)
    }

    @Test
    fun toContentValues_withStandaloneWellness_preservesNullHrvFieldsAndPopulatesWellness() {
        val entry = HrvReadinessEntry(
            timestampMs = 1731308400000L,
            dateIso = "2026-11-11",
            timezoneId = "Europe/Berlin",
            restingHrBpm = null,
            rmssdMs = null,
            lnRmssd = null,
            hrvScore100 = null,
            sleepDurationMin = 480,
            sleepQuality1To5 = 4,
            morningEnergy1To5 = 3,
            muscleSoreness1To5 = 1,
            contextTags = "FOAM_ROLLING",
            posture = HrvPosture.SUPINE,
            isPrimaryForDay = true
        )

        val cv = entry.toContentValues()
        assertNull(cv.getAsInteger(HrvReadinessDbHelper.COLUMN_RESTING_HR_BPM))
        assertNull(cv.getAsDouble(HrvReadinessDbHelper.COLUMN_RMSSD_MS))
        assertNull(cv.getAsDouble(HrvReadinessDbHelper.COLUMN_LN_RMSSD))
        assertNull(cv.getAsDouble(HrvReadinessDbHelper.COLUMN_HRV_SCORE_100))
        assertEquals(480, cv.getAsInteger(HrvReadinessDbHelper.COLUMN_SLEEP_DURATION_MIN).toInt())
        assertEquals(4, cv.getAsInteger(HrvReadinessDbHelper.COLUMN_SLEEP_QUALITY_1_5).toInt())
        assertEquals(3, cv.getAsInteger(HrvReadinessDbHelper.COLUMN_MORNING_ENERGY_1_5).toInt())
        assertEquals(1, cv.getAsInteger(HrvReadinessDbHelper.COLUMN_MUSCLE_SORENESS_1_5).toInt())
        assertEquals("FOAM_ROLLING", cv.getAsString(HrvReadinessDbHelper.COLUMN_CONTEXT_TAGS))
        assertEquals(HrvSensorModality.ECG.name, cv.getAsString(HrvReadinessDbHelper.COLUMN_SENSOR_MODALITY))
    }

    @Test
    fun sensorModality_roundTripsSymmetricallyAndDefaultsLegacyCursorToEcg_TST_HRV_049() {
        // REQ-HRV-049.3 / TST-HRV-049.3: Symmetric single & batch cursor mapping for sensor_modality + legacy fallback
        val opticalEntry = HrvReadinessEntry(
            id = 42L,
            timestampMs = 1731398400000L,
            dateIso = "2026-11-12",
            timezoneId = "Europe/Berlin",
            restingHrBpm = 52,
            rmssdMs = 58.0,
            lnRmssd = 4.06,
            hrvScore100 = 81.2,
            sdnnMs = 64.0,
            artifactRatePct = 1.2,
            durationSec = 60,
            posture = HrvPosture.SEATED,
            isPrimaryForDay = true,
            sensorModality = HrvSensorModality.OPTICAL_PPI
        )
        val cv = opticalEntry.toContentValues()
        assertEquals(HrvSensorModality.OPTICAL_PPI.name, cv.getAsString(HrvReadinessDbHelper.COLUMN_SENSOR_MODALITY))

        val v3Cols = arrayOf(
            HrvReadinessDbHelper.COLUMN_ID,
            HrvReadinessDbHelper.COLUMN_TIMESTAMP_MS,
            HrvReadinessDbHelper.COLUMN_DATE_ISO,
            HrvReadinessDbHelper.COLUMN_TIMEZONE_ID,
            HrvReadinessDbHelper.COLUMN_RESTING_HR_BPM,
            HrvReadinessDbHelper.COLUMN_RMSSD_MS,
            HrvReadinessDbHelper.COLUMN_LN_RMSSD,
            HrvReadinessDbHelper.COLUMN_HRV_SCORE_100,
            HrvReadinessDbHelper.COLUMN_SDNN_MS,
            HrvReadinessDbHelper.COLUMN_ARTIFACT_RATE_PCT,
            HrvReadinessDbHelper.COLUMN_DURATION_SEC,
            HrvReadinessDbHelper.COLUMN_POSTURE,
            HrvReadinessDbHelper.COLUMN_IS_PRIMARY_FOR_DAY,
            HrvReadinessDbHelper.COLUMN_NOTES,
            HrvReadinessDbHelper.COLUMN_SENSOR_MODALITY
        )
        val v3Cursor = android.database.MatrixCursor(v3Cols).apply {
            addRow(arrayOf<Any?>(42L, 1731398400000L, "2026-11-12", "Europe/Berlin", 52, 58.0, 4.06, 81.2, 64.0, 1.2, 60, "SEATED", 1, null, "OPTICAL_PPI"))
        }
        v3Cursor.moveToFirst()
        val single = HrvReadinessEntry.fromCursor(v3Cursor)
        val batch = HrvReadinessEntry.fromCursorBatch(v3Cursor)
        assertEquals(HrvSensorModality.OPTICAL_PPI, single.sensorModality)
        assertEquals(listOf(single), batch)

        val legacyCols = v3Cols.dropLast(1).toTypedArray()
        val legacyCursor = android.database.MatrixCursor(legacyCols).apply {
            addRow(arrayOf<Any?>(43L, 1731398400000L, "2026-11-12", "Europe/Berlin", 50, 62.0, 4.13, 82.6, 70.0, 0.8, 60, "SUPINE", 1, null))
        }
        legacyCursor.moveToFirst()
        assertEquals(HrvSensorModality.ECG, HrvReadinessEntry.fromCursor(legacyCursor).sensorModality)
        assertEquals(HrvSensorModality.ECG, HrvReadinessEntry.fromCursorBatch(legacyCursor).first().sensorModality)
    }

    @Test
    fun contextTags_withAlcoholPortionsAndLegacyPlainAlcohol_roundTripSymmetrically_TST_HRV_054_1() {
        val cursor = MatrixCursor(fullColumns).apply {
            addRow(
                arrayOf<Any?>(
                    21L, 1731400000000L, "2026-11-13", "Europe/Berlin",
                    54, 55.0, 4.01, 80.2, 62.0, 0.8, 60, "SUPINE", 1, null,
                    420, 3, 3, 2, "Alcohol:2,Travel"
                )
            )
            addRow(
                arrayOf<Any?>(
                    22L, 1731486400000L, "2026-11-14", "Europe/Berlin",
                    52, 61.0, 4.11, 82.2, 68.0, 0.5, 60, "SUPINE", 1, null,
                    450, 4, 4, 1, "Alcohol,Rest"
                )
            )
        }

        cursor.moveToPosition(0)
        val quantified = HrvReadinessEntry.fromCursor(cursor)
        cursor.moveToPosition(1)
        val legacy = HrvReadinessEntry.fromCursor(cursor)
        val batch = HrvReadinessEntry.fromCursorBatch(cursor)

        assertEquals(listOf(quantified, legacy), batch)
        assertEquals("Alcohol:2,Travel", quantified.contextTags)
        assertEquals(2, quantified.alcoholPortions)
        assertEquals(
            listOf(
                ParsedHrvContextTag("Alcohol", count = 2, isPlus = false),
                ParsedHrvContextTag("Travel", count = null, isPlus = false)
            ),
            quantified.parsedContextTags
        )

        assertEquals("Alcohol,Rest", legacy.contextTags)
        assertNull(legacy.alcoholPortions)
        assertEquals(
            listOf(
                ParsedHrvContextTag("Alcohol", count = null, isPlus = false),
                ParsedHrvContextTag("Rest", count = null, isPlus = false)
            ),
            legacy.parsedContextTags
        )
    }

    @Test
    fun sleepBedtimeAndWake_roundTripSymmetricallyAndDefaultNullOnLegacyCursor_TST_HRV_055_2() {
        val entryWithRange = HrvReadinessEntry(
            id = 51L,
            timestampMs = 1731572800000L,
            dateIso = "2026-12-01",
            timezoneId = "Europe/Berlin",
            restingHrBpm = 50,
            rmssdMs = 64.0,
            lnRmssd = 4.16,
            hrvScore100 = 83.2,
            posture = HrvPosture.SUPINE,
            isPrimaryForDay = true,
            sleepDurationMin = 450,
            sleepBedtimeMin = 23 * 60 + 5,
            sleepWakeMin = 6 * 60 + 35
        )
        val cv = entryWithRange.toContentValues()
        assertEquals(1385, cv.getAsInteger(HrvReadinessDbHelper.COLUMN_SLEEP_BEDTIME_MIN).toInt())
        assertEquals(395, cv.getAsInteger(HrvReadinessDbHelper.COLUMN_SLEEP_WAKE_MIN).toInt())

        val sliderEntry = entryWithRange.copy(id = 52L, sleepBedtimeMin = null, sleepWakeMin = null)
        val sliderCv = sliderEntry.toContentValues()
        assertNull(sliderCv.getAsInteger(HrvReadinessDbHelper.COLUMN_SLEEP_BEDTIME_MIN))
        assertNull(sliderCv.getAsInteger(HrvReadinessDbHelper.COLUMN_SLEEP_WAKE_MIN))

        val v4Cols = fullColumns + arrayOf(
            HrvReadinessDbHelper.COLUMN_SENSOR_MODALITY,
            HrvReadinessDbHelper.COLUMN_SLEEP_BEDTIME_MIN,
            HrvReadinessDbHelper.COLUMN_SLEEP_WAKE_MIN
        )
        val v4Cursor = MatrixCursor(v4Cols).apply {
            addRow(
                arrayOf<Any?>(
                    51L, 1731572800000L, "2026-12-01", "Europe/Berlin",
                    50, 64.0, 4.16, 83.2, null, null, null, "SUPINE", 1, null,
                    450, 4, 4, 1, null, "ECG", 1385, 395
                )
            )
            addRow(
                arrayOf<Any?>(
                    52L, 1731576400000L, "2026-12-01", "Europe/Berlin",
                    50, 64.0, 4.16, 83.2, null, null, null, "SUPINE", 0, null,
                    420, 3, 3, 1, null, "ECG", null, null
                )
            )
        }
        v4Cursor.moveToPosition(0)
        val single0 = HrvReadinessEntry.fromCursor(v4Cursor)
        v4Cursor.moveToPosition(1)
        val single1 = HrvReadinessEntry.fromCursor(v4Cursor)
        val batch = HrvReadinessEntry.fromCursorBatch(v4Cursor)

        assertEquals(listOf(single0, single1), batch)
        assertEquals(1385, single0.sleepBedtimeMin)
        assertEquals(395, single0.sleepWakeMin)
        assertNull(single1.sleepBedtimeMin)
        assertNull(single1.sleepWakeMin)

        // Legacy cursor without v4 columns yields null symmetrically
        val legacyCursor = MatrixCursor(fullColumns).apply {
            addRow(
                arrayOf<Any?>(
                    53L, 1731576400000L, "2026-12-01", "Europe/Berlin",
                    50, 64.0, 4.16, 83.2, null, null, null, "SUPINE", 1, null,
                    450, 4, 4, 1, null
                )
            )
        }
        legacyCursor.moveToFirst()
        val legacySingle = HrvReadinessEntry.fromCursor(legacyCursor)
        val legacyBatch = HrvReadinessEntry.fromCursorBatch(legacyCursor).single()
        assertEquals(legacySingle, legacyBatch)
        assertNull(legacySingle.sleepBedtimeMin)
        assertNull(legacySingle.sleepWakeMin)
        assertEquals(450, legacySingle.sleepDurationMin)
    }

    @Test
    fun muscleFeel1To5_andConversionHelpers_roundTripAndClampBounds_TST_HRV_040() {
        // ATT-10009 Criterion 2 & 3: Zero-migration 6 - x conversion between DB soreness and UI Muscle Feel
        for (soreness in 1..5) {
            val expectedFeel = 6 - soreness
            assertEquals(expectedFeel, HrvReadinessEntry.sorenessToMuscleFeel(soreness))
            assertEquals(soreness, HrvReadinessEntry.muscleFeelToSoreness(expectedFeel))
            val entry = HrvReadinessEntry(
                timestampMs = 1731576400000L,
                dateIso = "2026-12-03",
                timezoneId = "Europe/Berlin",
                posture = HrvPosture.SUPINE,
                muscleSoreness1To5 = soreness
            )
            assertEquals(expectedFeel, entry.muscleFeel1To5)
        }

        val nullEntry = HrvReadinessEntry(
            timestampMs = 1731576400000L,
            dateIso = "2026-12-03",
            timezoneId = "Europe/Berlin",
            posture = HrvPosture.SUPINE,
            muscleSoreness1To5 = null
        )
        assertNull(nullEntry.muscleFeel1To5)

        // Range guards clamp out-of-bounds values safely into 1..5
        assertEquals(5, HrvReadinessEntry.sorenessToMuscleFeel(0))
        assertEquals(5, HrvReadinessEntry.sorenessToMuscleFeel(-4))
        assertEquals(1, HrvReadinessEntry.sorenessToMuscleFeel(6))
        assertEquals(1, HrvReadinessEntry.sorenessToMuscleFeel(99))
        assertEquals(5, HrvReadinessEntry.muscleFeelToSoreness(0))
        assertEquals(5, HrvReadinessEntry.muscleFeelToSoreness(-2))
        assertEquals(1, HrvReadinessEntry.muscleFeelToSoreness(6))
        assertEquals(1, HrvReadinessEntry.muscleFeelToSoreness(42))
        assertEquals(5, HrvReadinessEntry.DEFAULT_MUSCLE_FEEL_1_5)
    }

    @Test
    @Tst("TST-HRV-054.4")
    fun structuredInjuredAndSickTags_roundTripSymmetricallyAcrossSingleAndBatchCursors_TST_HRV_054_4() {
        val injured = StructuredHrvTagDetails(
            severity = HrvContextTagCodec.SEVERITY_MODERATE,
            detailKeys = setOf(HrvContextTagCodec.REGION_KNEE, HrvContextTagCodec.DETAIL_OTHER),
            note = "left outer knee, stairs"
        )
        val sick = StructuredHrvTagDetails(
            severity = HrvContextTagCodec.SEVERITY_MILD,
            detailKeys = setOf(HrvContextTagCodec.SYMPTOM_SORE_THROAT),
            note = "morning scratch"
        )
        val encoded = HrvContextTagCodec.encode(
            selectedTags = setOf(HrvContextTagCodec.TAG_INJURED, HrvContextTagCodec.TAG_SICK, HrvContextTagCodec.TAG_REST),
            injuredDetails = injured,
            sickDetails = sick
        )
        val cols = arrayOf(
            HrvReadinessDbHelper.COLUMN_ID,
            HrvReadinessDbHelper.COLUMN_TIMESTAMP_MS,
            HrvReadinessDbHelper.COLUMN_DATE_ISO,
            HrvReadinessDbHelper.COLUMN_TIMEZONE_ID,
            HrvReadinessDbHelper.COLUMN_RESTING_HR_BPM,
            HrvReadinessDbHelper.COLUMN_RMSSD_MS,
            HrvReadinessDbHelper.COLUMN_LN_RMSSD,
            HrvReadinessDbHelper.COLUMN_HRV_SCORE_100,
            HrvReadinessDbHelper.COLUMN_SDNN_MS,
            HrvReadinessDbHelper.COLUMN_ARTIFACT_RATE_PCT,
            HrvReadinessDbHelper.COLUMN_DURATION_SEC,
            HrvReadinessDbHelper.COLUMN_POSTURE,
            HrvReadinessDbHelper.COLUMN_IS_PRIMARY_FOR_DAY,
            HrvReadinessDbHelper.COLUMN_NOTES,
            HrvReadinessDbHelper.COLUMN_CONTEXT_TAGS
        )
        val cursor = android.database.MatrixCursor(cols).apply {
            addRow(arrayOf<Any?>(77L, 1731576400000L, "2026-12-03", "Europe/Berlin", 49, 68.0, 4.22, 84.4, 72.0, 0.5, 60, "SUPINE", 1, null, encoded))
        }
        cursor.moveToFirst()
        val single = HrvReadinessEntry.fromCursor(cursor)
        val batch = HrvReadinessEntry.fromCursorBatch(cursor).single()
        assertEquals(single, batch)
        assertEquals(injured, single.injuredTagDetails)
        assertEquals(sick, single.sickTagDetails)
        assertEquals(4, HrvReadinessDbHelper.DB_VERSION)
    }
}
