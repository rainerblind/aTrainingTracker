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

import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSource
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.ExistingWorkoutIdentifiers
import com.atrainingtracker.trainingtracker.repositories.ExportStatusPersistencePort
import com.atrainingtracker.trainingtracker.repositories.WorkoutSensorMergeRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests verifying ExistingWorkoutsSnapshot creation, case-insensitive base name lookup,
 * Strava Activity ID lookup, and thread-safe registration (REQ-MIG-050.1 / TST-MIG-048.1).
 */
class ExistingWorkoutsSnapshotTest {

    @After
    fun tearDown() {
        WorkoutSensorMergeRepository.resetForTesting(null)
        ExportStatusPersistencePort.registerHandlers(null, null)
        EquipmentRepository.resetForTesting(null)
        EquipmentDbHelper.resetForTesting(null)
        unmockkAll()
    }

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
    @Tst("TST-ARC-013.2")
    fun testSnapshot_factoryMethodDelegatesToRepositoryIdentifiers() {
        val mockRepo = mockk<WorkoutSensorMergeRepository>()
        every { mockRepo.loadExistingWorkoutIdentifiers() } returns ExistingWorkoutIdentifiers(
            baseNames = setOf("file_a", "file_b"),
            stravaIds = setOf("strava_1", "strava_2"),
            baseNameSources = mapOf("file_a" to WorkoutSource.FIT),
            stravaIdSources = mapOf("strava_1" to WorkoutSource.FIT)
        )
        WorkoutSensorMergeRepository.resetForTesting(mockRepo)

        val snapshot = ExistingWorkoutsSnapshot.create(mockk(relaxed = true))

        assertEquals(2, snapshot.totalBaseNames)
        assertEquals(2, snapshot.totalStravaIds)
        assertTrue(snapshot.containsFileBaseName("FILE_A"))
        assertTrue(snapshot.containsStravaActivityId("strava_1"))
        assertTrue(snapshot.canFastSkip("file_a", WorkoutSource.FIT))
        assertFalse(snapshot.canFastSkip("file_a", WorkoutSource.TCX))
    }

    @Test
    @Tst("TST-ARC-013.1")
    fun testExportStatusPersistencePort_routesStravaDeleteAndRowCountThroughRegisteredHandlers() {
        val deletedFiles = mutableListOf<String>()
        ExportStatusPersistencePort.registerHandlers(
            onDeleteStravaWorkout = { _, fileBaseName ->
                deletedFiles.add(fileBaseName)
                1
            },
            onGetExportRowCount = { _, fileBaseName ->
                if (fileBaseName == "existing_ride") 3 else 0
            }
        )

        val mockCtx = mockk<android.content.Context>(relaxed = true)
        assertEquals(1, ExportStatusPersistencePort.deleteStravaWorkout(mockCtx, "ride_42"))
        assertEquals(listOf("ride_42"), deletedFiles)
        assertEquals(3, ExportStatusPersistencePort.getExportStatusRowCount(mockCtx, "existing_ride"))
        assertEquals(0, ExportStatusPersistencePort.getExportStatusRowCount(mockCtx, "new_ride"))
    }

    @Test
    @Tst("TST-ARC-013.2")
    fun testEquipmentRepository_ensureImportedGearPreservesNullStravaIdAndFrameType() {
        val mockDb = mockk<EquipmentDbHelper>(relaxed = true)
        every { mockDb.getEquipmentId("Existing Bike") } returns 7L
        every { mockDb.getEquipmentId("New Road Bike") } returns -1L
        every { mockDb.getEquipmentId("New Trail Shoe") } returns -1L
        every { mockDb.addOrUpdateStravaGear(null, "New Road Bike", EquipmentDbHelper.ROAD, BSportType.BIKE.name, false) } returns 11L
        every { mockDb.addOrUpdateStravaGear(null, "New Trail Shoe", 0, BSportType.RUN.name, false) } returns 12L

        val repo = EquipmentRepository(mockk(relaxed = true), dbHelper = mockDb)
        assertEquals(7L, repo.findEquipmentIdByName("Existing Bike"))
        assertEquals(7L, repo.ensureImportedGear(" Existing Bike ", BSportType.BIKE))
        assertEquals(11L, repo.ensureImportedGear("New Road Bike", BSportType.BIKE))
        assertEquals(12L, repo.ensureImportedGear("New Trail Shoe", BSportType.RUN))
        assertEquals(-1L, repo.ensureImportedGear("   ", BSportType.RUN))

        verify(exactly = 0) { mockDb.addOrUpdateStravaGear(any(), "Existing Bike", any(), any(), any()) }
        verify(exactly = 1) { mockDb.addOrUpdateStravaGear(null, "New Road Bike", EquipmentDbHelper.ROAD, BSportType.BIKE.name, false) }
        verify(exactly = 1) { mockDb.addOrUpdateStravaGear(null, "New Trail Shoe", 0, BSportType.RUN.name, false) }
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
