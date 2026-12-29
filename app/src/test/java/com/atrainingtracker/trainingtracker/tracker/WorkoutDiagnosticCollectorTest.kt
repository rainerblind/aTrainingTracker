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

package com.atrainingtracker.trainingtracker.tracker

import android.content.Context
import android.content.res.Configuration
import android.database.sqlite.SQLiteException
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.testing.Tst
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Locale

/**
 * Unit tests for WorkoutRecordingErrorCollector (TST-TRK-053.2, REQ-TRK-053.2).
 */
@RunWith(RobolectricTestRunner::class)
class WorkoutDiagnosticCollectorTest {

    @Test
    fun testCleanCollectorReturnsNullJsonAndEmptyList() {
        val collector = WorkoutRecordingErrorCollector()
        assertTrue(collector.isEmpty())
        assertEquals(0, collector.getEntries().size)
        assertNull(collector.toJson())
    }

    @Test
    fun testRepeatedSampleInsertErrorsDeduplicatedWithCountAndTimestamps() {
        val collector = WorkoutRecordingErrorCollector()
        val exception = SQLiteException("table WorkoutSamples has no column named cadence")

        for (i in 1..100) {
            val shouldSync = collector.record(
                DiagnosticStage.SAMPLE_WRITE,
                exception,
                "Error inserting sample"
            )
            // Expect sync triggers at 1, 10, 50, 100
            if (i == 1 || i == 10 || i == 50 || i == 100) {
                assertTrue("Expected sync at count $i", shouldSync)
            } else {
                assertFalse("Unexpected sync trigger at count $i", shouldSync)
            }
        }

        assertFalse(collector.isEmpty())
        val entries = collector.getEntries()
        assertEquals(1, entries.size)

        val entry = entries[0]
        assertEquals(DiagnosticStage.SAMPLE_WRITE, entry.stage)
        assertEquals("android.database.sqlite.SQLiteException", entry.exceptionClass)
        assertEquals("Error inserting sample", entry.message)
        assertEquals(100, entry.count)
        assertTrue(entry.firstTimestampMs > 0)
        assertTrue(entry.lastTimestampMs >= entry.firstTimestampMs)

        val json = collector.toJson()
        assertNotNull(json)
        val deserialized = WorkoutRecordingErrorCollector.fromJson(json)
        assertEquals(1, deserialized.size)
        assertEquals(100, deserialized[0].count)
    }

    @Test
    fun testLifecycleStagesSeparation() {
        val collector = WorkoutRecordingErrorCollector()

        collector.record(DiagnosticStage.INIT, IllegalStateException("Table init failed"))
        for (i in 1..10) {
            collector.record(DiagnosticStage.SAMPLE_WRITE, SQLiteException("disk I/O error"))
        }
        collector.record(DiagnosticStage.FINALIZE, RuntimeException("Cluster auto-naming failed"))

        val entries = collector.getEntries()
        assertEquals(3, entries.size)

        val stages = entries.map { it.stage }
        assertTrue(stages.contains(DiagnosticStage.INIT))
        assertTrue(stages.contains(DiagnosticStage.SAMPLE_WRITE))
        assertTrue(stages.contains(DiagnosticStage.FINALIZE))

        val sampleEntry = entries.first { it.stage == DiagnosticStage.SAMPLE_WRITE }
        assertEquals(10, sampleEntry.count)
    }

    @Test
    @Tst("TST-STB-035.1")
    fun testPayloadSizeCapUnder8KB() {
        val collector = WorkoutRecordingErrorCollector()

        // Insert 200 distinct errors with deep stack traces
        for (i in 1..200) {
            val ex = Exception(
                "Distinct error number $i with a rather verbose descriptive message intended to test memory boundedness"
            )
            collector.record(DiagnosticStage.SAMPLE_WRITE, ex)
        }

        val json = collector.toJson()
        assertNotNull(json)
        val nonNullJson = json!!
        val byteLength = nonNullJson.toByteArray(Charsets.UTF_8).size
        assertTrue(
            "Payload size ($byteLength bytes) must not exceed MAX_PAYLOAD_BYTES " +
                "(${WorkoutRecordingErrorCollector.MAX_PAYLOAD_BYTES})",
            byteLength <= WorkoutRecordingErrorCollector.MAX_PAYLOAD_BYTES
        )

        val jsonArray = JSONArray(nonNullJson)
        assertTrue("Expected at least 2 JSON entries including truncation summary", jsonArray.length() >= 2)
        val summaryObj = jsonArray.getJSONObject(jsonArray.length() - 1)
        assertTrue(summaryObj.getBoolean("truncated"))
        assertTrue(summaryObj.getInt("omittedCount") > 0)

        val roundTripped = WorkoutRecordingErrorCollector.fromJson(nonNullJson)
        assertTrue(
            "fromJson(toJson()) must never produce UnparseablePayloadException",
            roundTripped.none { it.exceptionClass == "UnparseablePayloadException" }
        )
        assertEquals(
            WorkoutRecordingErrorCollector.TRUNCATED_EXCEPTION_CLASS,
            roundTripped.last().exceptionClass
        )
        assertEquals(200, roundTripped.sumOf { it.count })
    }

    @Test
    @Tst("TST-STB-035.1")
    fun testMultibyteUtf8PayloadSizeCapAndRoundTrip() {
        val collector = WorkoutRecordingErrorCollector()
        val multibytePad = "🚀🔥日本語エラーäöüß".repeat(16) // 208 chars, ~576 UTF-8 bytes each

        for (i in 1..WorkoutRecordingErrorCollector.MAX_DISTINCT_KEYS) {
            collector.record(
                DiagnosticStage.SAMPLE_WRITE,
                IllegalStateException("Error #$i $multibytePad"),
                "Msg #$i $multibytePad"
            )
        }

        val json = collector.toJson()
        assertNotNull(json)
        val nonNullJson = json!!
        val utf8Bytes = nonNullJson.toByteArray(Charsets.UTF_8).size
        assertTrue(
            "Multibyte UTF-8 payload ($utf8Bytes bytes) must not exceed ${WorkoutRecordingErrorCollector.MAX_PAYLOAD_BYTES}",
            utf8Bytes <= WorkoutRecordingErrorCollector.MAX_PAYLOAD_BYTES
        )

        val parsedArray = JSONArray(nonNullJson)
        assertTrue(parsedArray.length() >= 2)
        assertTrue(parsedArray.getJSONObject(parsedArray.length() - 1).getBoolean("truncated"))

        val roundTripped = WorkoutRecordingErrorCollector.fromJson(nonNullJson)
        assertTrue(roundTripped.none { it.exceptionClass == "UnparseablePayloadException" })
        assertEquals(WorkoutRecordingErrorCollector.TRUNCATED_EXCEPTION_CLASS, roundTripped.last().exceptionClass)
        assertTrue(roundTripped.first().message.contains("🚀🔥日本語エラーäöüß"))
        assertEquals(WorkoutRecordingErrorCollector.MAX_DISTINCT_KEYS, roundTripped.sumOf { it.count })
    }

    @Test
    @Tst("TST-STB-035.1")
    fun testFinalizeOnlyTruncatedPayloadPreservesFinalizeCategory() {
        val collector = WorkoutRecordingErrorCollector()
        val longBody = "X".repeat(200)
        for (i in 1..WorkoutRecordingErrorCollector.MAX_DISTINCT_KEYS) {
            collector.record(DiagnosticStage.FINALIZE, RuntimeException("Finalize error #$i $longBody"))
        }

        val json = collector.toJson()
        assertNotNull(json)
        assertTrue(json!!.toByteArray(Charsets.UTF_8).size <= WorkoutRecordingErrorCollector.MAX_PAYLOAD_BYTES)

        val entries = WorkoutRecordingErrorCollector.fromJson(json)
        assertTrue(entries.none { it.exceptionClass == "UnparseablePayloadException" })
        assertEquals(
            DiagnosticCategory.FINALIZE,
            WorkoutRecordingErrorCollector.resolvePrimaryCauseCategory(entries)
        )
    }

    @Test
    @Tst("TST-STB-035.2")
    fun testDistinctKeyCap64AndOverflowAggregation() {
        val collector = WorkoutRecordingErrorCollector()

        // Fill up to exact MAX_DISTINCT_KEYS (64)
        for (i in 1..WorkoutRecordingErrorCollector.MAX_DISTINCT_KEYS) {
            val shouldSync = collector.record(
                DiagnosticStage.SAMPLE_WRITE,
                SQLiteException("Distinct key $i")
            )
            assertTrue("New distinct key $i should trigger sync", shouldSync)
        }
        assertEquals(WorkoutRecordingErrorCollector.MAX_DISTINCT_KEYS, collector.getEntries().size)
        assertTrue(
            collector.getEntries().none {
                it.exceptionClass == WorkoutRecordingErrorCollector.OVERFLOW_EXCEPTION_CLASS
            }
        )

        // Repeating an existing key among the 64 must not trigger overflow
        collector.record(DiagnosticStage.SAMPLE_WRITE, SQLiteException("Distinct key 1"))
        assertEquals(WorkoutRecordingErrorCollector.MAX_DISTINCT_KEYS, collector.getEntries().size)
        assertEquals(2, collector.getEntries().first { it.message == "Distinct key 1" }.count)

        // Excess distinct keys (#65..#100 => 36 errors) aggregate into 1 overflow summary entry
        for (i in (WorkoutRecordingErrorCollector.MAX_DISTINCT_KEYS + 1)..100) {
            val shouldSync = collector.record(
                DiagnosticStage.SAMPLE_WRITE,
                RuntimeException("Distinct overflow error $i")
            )
            val overflowCount = i - WorkoutRecordingErrorCollector.MAX_DISTINCT_KEYS
            val expectSync = overflowCount == 1 || overflowCount == 10
            assertEquals("Sync mismatch at overflow count $overflowCount", expectSync, shouldSync)
        }

        val entries = collector.getEntries()
        assertEquals(WorkoutRecordingErrorCollector.MAX_DISTINCT_KEYS + 1, entries.size)
        val overflow = entries.last()
        assertEquals(WorkoutRecordingErrorCollector.OVERFLOW_EXCEPTION_CLASS, overflow.exceptionClass)
        assertEquals(36, overflow.count)
        assertTrue(overflow.firstTimestampMs <= overflow.lastTimestampMs)
        assertTrue(overflow.message.contains("Distinct overflow error 100"))

        collector.clear()
        assertTrue(collector.isEmpty())
        assertTrue(collector.getEntries().isEmpty())
        assertNull(collector.toJson())
    }

    @Test
    fun testCategoryResolution() {
        // Storage full
        val storageEntries = listOf(
            DiagnosticErrorEntry(
                stage = DiagnosticStage.SAMPLE_WRITE,
                exceptionClass = "android.database.sqlite.SQLiteFullException",
                message = "database or disk is full",
                firstTimestampMs = 1L,
                lastTimestampMs = 2L,
                count = 1,
                stackTrace = ""
            )
        )
        assertEquals(
            DiagnosticCategory.STORAGE_FULL,
            WorkoutRecordingErrorCollector.resolvePrimaryCauseCategory(storageEntries)
        )

        // Sample write
        val sampleEntries = listOf(
            DiagnosticErrorEntry(
                stage = DiagnosticStage.SAMPLE_WRITE,
                exceptionClass = "android.database.sqlite.SQLiteException",
                message = "missing column",
                firstTimestampMs = 1L,
                lastTimestampMs = 2L,
                count = 5,
                stackTrace = ""
            )
        )
        assertEquals(
            DiagnosticCategory.SAMPLE_WRITE,
            WorkoutRecordingErrorCollector.resolvePrimaryCauseCategory(sampleEntries)
        )

        // Finalize only
        val finalizeEntries = listOf(
            DiagnosticErrorEntry(
                stage = DiagnosticStage.FINALIZE,
                exceptionClass = "java.lang.NullPointerException",
                message = "error computing extrema",
                firstTimestampMs = 1L,
                lastTimestampMs = 2L,
                count = 1,
                stackTrace = ""
            )
        )
        assertEquals(
            DiagnosticCategory.FINALIZE,
            WorkoutRecordingErrorCollector.resolvePrimaryCauseCategory(finalizeEntries)
        )
    }

    @Test
    @Tst("TST-STB-035.3")
    fun testEmailBodyFormatting() {
        val collector = WorkoutRecordingErrorCollector()
        collector.record(DiagnosticStage.SAMPLE_WRITE, SQLiteException("Corrupt table"), "Corrupt table")
        val json = collector.toJson()
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val englishContext = createLocaleContext(baseContext, Locale.ENGLISH)

        val emailBody = WorkoutRecordingErrorCollector.formatEmailBody(
            context = englishContext,
            workoutName = "Evening Bike Ride",
            sportName = "Cycling",
            recordingErrorsJson = json
        )

        assertTrue(emailBody.contains("=== aTrainingTracker Bug Report ==="))
        assertTrue(emailBody.contains("Device:"))
        assertTrue(emailBody.contains("Workout: Evening Bike Ride (Cycling)"))
        assertTrue(emailBody.contains("Exception: android.database.sqlite.SQLiteException"))
        assertTrue(emailBody.contains("Message: Corrupt table"))
        assertTrue(emailBody.contains("Occurrences: 1x"))
        assertFalse(emailBody.contains("Fehlerbericht"))
        assertFalse(emailBody.contains("Gerät:"))
        assertFalse(emailBody.contains("Häufigkeit:"))
    }

    @Test
    @Tst("TST-STB-035.3")
    fun testEmailBodyLocalizationGermanAndEmptyFallback() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val englishContext = createLocaleContext(baseContext, Locale.ENGLISH)
        val germanContext = createLocaleContext(baseContext, Locale.GERMAN)

        val collector = WorkoutRecordingErrorCollector()
        collector.record(DiagnosticStage.INIT, IllegalStateException("Init failed"), "Init failed")
        val json = collector.toJson()

        val germanBody = WorkoutRecordingErrorCollector.formatEmailBody(
            context = germanContext,
            workoutName = "Abendrunde",
            sportName = "Radfahren",
            recordingErrorsJson = json
        )
        assertTrue(germanBody.contains("=== aTrainingTracker Fehlerbericht ==="))
        assertTrue(germanBody.contains("Gerät:"))
        assertTrue(germanBody.contains("Training: Abendrunde (Radfahren)"))
        assertTrue(germanBody.contains("Ausnahme: java.lang.IllegalStateException"))
        assertTrue(germanBody.contains("Nachricht: Init failed"))
        assertTrue(germanBody.contains("Häufigkeit: 1x"))

        val emptyEnglish = WorkoutRecordingErrorCollector.formatEmailBody(
            context = englishContext,
            workoutName = "Run",
            sportName = "Running",
            recordingErrorsJson = null
        )
        assertTrue(emptyEnglish.contains("No error details available."))

        val emptyGerman = WorkoutRecordingErrorCollector.formatEmailBody(
            context = germanContext,
            workoutName = "Lauf",
            sportName = "Laufen",
            recordingErrorsJson = null
        )
        assertTrue(emptyGerman.contains("Keine Fehlerdetails vorhanden."))

        // Backward-compatible 3-arg overload must use canonical English (no hardcoded German)
        val fallbackBody = WorkoutRecordingErrorCollector.formatEmailBody(
            workoutName = "Morning Run",
            sportName = "Running",
            recordingErrorsJson = json
        )
        assertTrue(fallbackBody.contains("=== aTrainingTracker Bug Report ==="))
        assertFalse(fallbackBody.contains("Fehlerbericht"))
    }

    @Test
    @Tst("TST-STB-037.3")
    fun testRehydrateStageRecordsRoundTripsAndResolvesSummaryStageUnderTruncation() {
        val collector = WorkoutRecordingErrorCollector()
        collector.record(
            DiagnosticStage.REHYDRATE,
            IllegalStateException("Corrupt polyline stream"),
            "Failed to decode mapPolyline during resume"
        )
        val json = collector.toJson()
        assertNotNull(json)
        val parsed = WorkoutRecordingErrorCollector.fromJson(json)
        assertEquals(1, parsed.size)
        assertEquals(DiagnosticStage.REHYDRATE, parsed[0].stage)
        assertEquals("Failed to decode mapPolyline during resume", parsed[0].message)

        // Under truncation when all entries are REHYDRATE, summary object must preserve REHYDRATE stage
        val heavyCollector = WorkoutRecordingErrorCollector()
        val longMsg = "R".repeat(240)
        for (i in 0 until 60) {
            heavyCollector.record(DiagnosticStage.REHYDRATE, RuntimeException("Rehydrate err $i"), "Err $i $longMsg")
        }
        val truncatedJson = heavyCollector.toJson()
        assertNotNull(truncatedJson)
        assertTrue(truncatedJson!!.toByteArray(Charsets.UTF_8).size <= WorkoutRecordingErrorCollector.MAX_PAYLOAD_BYTES)
        val truncatedEntries = WorkoutRecordingErrorCollector.fromJson(truncatedJson)
        assertTrue(truncatedEntries.all { it.stage == DiagnosticStage.REHYDRATE })
    }

    private fun createLocaleContext(base: Context, locale: Locale): Context {
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        return base.createConfigurationContext(config)
    }
}
