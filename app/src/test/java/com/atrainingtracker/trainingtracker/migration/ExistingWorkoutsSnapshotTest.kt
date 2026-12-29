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

package com.atrainingtracker.trainingtracker.migration

import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests verifying ExistingWorkoutsSnapshot creation, case-insensitive base name lookup,
 * Strava Activity ID lookup, and thread-safe registration (REQ-MIG-050.1 / TST-MIG-048.1).
 */
class ExistingWorkoutsSnapshotTest {

    @Test
    fun testSnapshot_caseInsensitiveBaseNameMatching() {
        val snapshot = ExistingWorkoutsSnapshot(
            initialBaseNames = setOf("2026-11-01_100000", "Morning_Ride", "STRAVA_12345"),
            initialStravaIds = setOf("123456789")
        )

        assertEquals(3, snapshot.totalBaseNames)
        assertEquals(1, snapshot.totalStravaIds)

        // Exact match
        assertTrue(snapshot.containsFileBaseName("Morning_Ride"))
        // Case-insensitive match
        assertTrue(snapshot.containsFileBaseName("morning_ride"))
        assertTrue(snapshot.containsFileBaseName("MORNING_RIDE"))
        assertTrue(snapshot.containsFileBaseName("2026-11-01_100000"))
        assertTrue(snapshot.containsFileBaseName("strava_12345"))

        // Non-existent
        assertFalse(snapshot.containsFileBaseName("Evening_Ride"))
        assertFalse(snapshot.containsFileBaseName(null))
        assertFalse(snapshot.containsFileBaseName(""))
        assertFalse(snapshot.containsFileBaseName("   "))
    }

    @Test
    fun testSnapshot_stravaActivityIdMatching() {
        val snapshot = ExistingWorkoutsSnapshot(
            initialBaseNames = emptySet(),
            initialStravaIds = setOf("9876543210", "11223344")
        )

        assertTrue(snapshot.containsStravaActivityId("9876543210"))
        assertTrue(snapshot.containsStravaActivityId("11223344"))
        assertTrue(snapshot.containsStravaActivityId(" 11223344 "))

        assertFalse(snapshot.containsStravaActivityId("9999999999"))
        assertFalse(snapshot.containsStravaActivityId(null))
        assertFalse(snapshot.containsStravaActivityId(""))
    }

    @Test
    fun testSnapshot_isDuplicate() {
        val snapshot = ExistingWorkoutsSnapshot(
            initialBaseNames = setOf("run_2026_01"),
            initialStravaIds = setOf("strava_id_42")
        )

        // Duplicate by base name
        assertTrue(snapshot.isDuplicate("run_2026_01", null))
        assertTrue(snapshot.isDuplicate("RUN_2026_01", "unknown_id"))

        // Duplicate by Strava activity ID
        assertTrue(snapshot.isDuplicate("new_workout", "strava_id_42"))

        // Non-duplicate
        assertFalse(snapshot.isDuplicate("brand_new_workout", "new_strava_id"))
        assertFalse(snapshot.isDuplicate(null, null))
    }

    @Test
    fun testSnapshot_registerUpdatesStateDynamically() {
        val snapshot = ExistingWorkoutsSnapshot()

        assertFalse(snapshot.containsFileBaseName("ride_01"))
        assertFalse(snapshot.containsStravaActivityId("123"))

        snapshot.register("ride_01", "123")

        assertTrue(snapshot.containsFileBaseName("ride_01"))
        assertTrue(snapshot.containsFileBaseName("RIDE_01"))
        assertTrue(snapshot.containsStravaActivityId("123"))
        assertEquals(1, snapshot.totalBaseNames)
        assertEquals(1, snapshot.totalStravaIds)
    }

    @Test
    fun testSnapshot_factoryMethodWithMocks() {
        val mockSummaryDb = mockk<WorkoutSummariesDatabaseManager>()
        val mockStravaDb = mockk<StravaUploadDbHelper>()

        every { mockSummaryDb.allFileBaseNames } returns setOf("file_a", "file_b")
        every { mockStravaDb.allActivityIds } returns setOf("strava_1", "strava_2")

        val snapshot = ExistingWorkoutsSnapshot.create(mockSummaryDb, mockStravaDb)

        assertEquals(2, snapshot.totalBaseNames)
        assertEquals(2, snapshot.totalStravaIds)
        assertTrue(snapshot.containsFileBaseName("FILE_A"))
        assertTrue(snapshot.containsStravaActivityId("strava_1"))
    }

    @Test
    fun testSnapshot_canFastSkip_isFormatAwareAndFastForBulkResumes_TST_MIG_063_1() {
        val snapshot = ExistingWorkoutsSnapshot(
            initialBaseNameSources = mapOf(
                "2026-01-01" to com.atrainingtracker.trainingtracker.database.WorkoutSource.TCX,
                "2026-01-02" to com.atrainingtracker.trainingtracker.database.WorkoutSource.FIT,
                "2026-01-03" to com.atrainingtracker.trainingtracker.database.WorkoutSource.TRACKED
            ),
            initialStravaIdSources = mapOf(
                "strava_10" to com.atrainingtracker.trainingtracker.database.WorkoutSource.FIT,
                "strava_11" to com.atrainingtracker.trainingtracker.database.WorkoutSource.TRACKED
            )
        )

        // Same format -> fast-skip in O(1)
        assertTrue(snapshot.canFastSkip("2026-01-01", com.atrainingtracker.trainingtracker.database.WorkoutSource.TCX))
        assertTrue(snapshot.canFastSkip("2026-01-02", com.atrainingtracker.trainingtracker.database.WorkoutSource.FIT))
        assertTrue(snapshot.canFastSkip("other_name", com.atrainingtracker.trainingtracker.database.WorkoutSource.FIT, "strava_10"))

        // Cross-format -> DO NOT fast-skip so WorkoutSensorMergeEngine evaluates missing streams
        assertFalse(snapshot.canFastSkip("2026-01-01", com.atrainingtracker.trainingtracker.database.WorkoutSource.FIT))
        assertFalse(snapshot.canFastSkip("2026-01-03", com.atrainingtracker.trainingtracker.database.WorkoutSource.FIT))
        assertFalse(snapshot.canFastSkip("other_name", com.atrainingtracker.trainingtracker.database.WorkoutSource.FIT, "strava_11"))

        // Legacy sourceless constructor remains backward-compatible
        val legacySnapshot = ExistingWorkoutsSnapshot(initialBaseNames = setOf("legacy_file"))
        assertTrue(legacySnapshot.canFastSkip("legacy_file", com.atrainingtracker.trainingtracker.database.WorkoutSource.FIT))

        // Performance check: 1,500 same-format lookups complete well under 50 ms
        val largeSources = (1..1500).associate { "workout_$it" to com.atrainingtracker.trainingtracker.database.WorkoutSource.FIT }
        val largeSnapshot = ExistingWorkoutsSnapshot(initialBaseNameSources = largeSources)
        val startNs = System.nanoTime()
        var hits = 0
        for (i in 1..1500) {
            if (largeSnapshot.canFastSkip("workout_$i", com.atrainingtracker.trainingtracker.database.WorkoutSource.FIT)) hits++
        }
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        assertEquals(1500, hits)
        assertTrue("1,500 O(1) lookups took ${elapsedMs}ms (expected < 50ms)", elapsedMs < 50L)
    }
}
