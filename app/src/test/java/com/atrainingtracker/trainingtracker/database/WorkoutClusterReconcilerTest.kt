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

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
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
 * Behavioral tests for [WorkoutClusterReconciler] covering multi-member centroid/bounds/extrema
 * convergence, non-batched fallback, zero-row retention/reset semantics, target assignment
 * reconciliation, live finish snapshots, and missing-data error paths (`REQ-SET-139`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WorkoutClusterReconcilerTest {

    private lateinit var context: Context
    private lateinit var mockSportDb: SportTypeDatabaseManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TrainingApplication.setAppContextForTesting(context)
        TrainingApplication.setSharedPreferencesForTesting(
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        )
        mockSportDb = mockk(relaxed = true)
        every { mockSportDb.getBSportType(1L) } returns BSportType.BIKE
        every { mockSportDb.getBSportType(2L) } returns BSportType.RUN
        every { mockSportDb.getBSportType(3L) } returns BSportType.BIKE
        SportTypeDatabaseManager.resetForTesting(mockSportDb)
    }

    @After
    fun tearDown() {
        SportTypeDatabaseManager.resetForTesting(null)
        unmockkAll()
        TrainingApplication.setAppContextForTesting(null)
        TrainingApplication.setSharedPreferencesForTesting(null)
    }

    private fun baseCluster(
        id: Long = 10L,
        hitCount: Int = 3,
        previewPaths: List<String> = listOf("poly_existing")
    ) = WorkoutCluster(
        id = id,
        name = "River Loop",
        probableSportId = 1L,
        startLat = 48.0,
        startLng = 11.0,
        endLat = 48.1,
        endLng = 11.1,
        maxDispLat = 48.05,
        maxDispLng = 11.05,
        refDistance = 10_000.0,
        hitCount = hitCount,
        bSportType = BSportType.BIKE,
        previewPaths = previewPaths
    )

    @Test
    @Tst("TST-SET-139")
    fun recomputeClusterFromMembers_batchedPath_convergesCentroidsBoundsExtremaAndMajoritySport() {
        val candidatesDesc = listOf(
            ClusterWorkoutCandidateDto(
                workoutId = 3L, workoutName = "W3", fileBaseName = "w3", sportId = 2L, distance = 12_000.0,
                mapPolyline = "poly_3",
                bounds = WorkoutBoundsDto(48.00, 11.00, 48.20, 11.20),
                hasInlineMetadata = true
            ),
            ClusterWorkoutCandidateDto(
                workoutId = 2L, workoutName = "W2", fileBaseName = "w2", sportId = 2L, distance = 10_000.0,
                mapPolyline = "poly_2",
                bounds = WorkoutBoundsDto(47.95, 10.95, 48.15, 11.15),
                hasInlineMetadata = true
            ),
            ClusterWorkoutCandidateDto(
                workoutId = 1L, workoutName = "W1", fileBaseName = "w1", sportId = 1L, distance = 8_000.0,
                mapPolyline = "poly_1",
                bounds = WorkoutBoundsDto(48.02, 11.02, 48.10, 11.10),
                hasInlineMetadata = true
            )
        )
        val extremaMap = mapOf(
            3L to WorkoutClusterExtremaPositions(
                start = LatLng(48.03, 11.03), end = LatLng(48.13, 11.13), apex = LatLng(48.09, 11.09),
                minAlt = LatLng(48.01, 11.01), maxAlt = LatLng(48.12, 11.12)
            ),
            2L to WorkoutClusterExtremaPositions(
                start = LatLng(48.01, 11.01), end = LatLng(48.11, 11.11), apex = LatLng(48.07, 11.07),
                minAlt = LatLng(48.00, 11.00), maxAlt = null
            ),
            1L to WorkoutClusterExtremaPositions(
                start = LatLng(47.99, 10.99), end = LatLng(48.09, 11.09), apex = null, // falls back to end
                minAlt = null, maxAlt = LatLng(48.08, 11.08)
            )
        )
        val port = mockk<BatchedClusterWorkoutDataPort>(relaxed = true)
        every { port.forEachRemainingWorkoutForClusterDesc(10L, any()) } answers {
            val cb = secondArg<(ClusterWorkoutCandidateDto) -> Unit>()
            candidatesDesc.forEach(cb)
        }
        every { port.getClusterExtremaPositionsForWorkouts(listOf(3L, 2L, 1L)) } returns extremaMap

        val result = WorkoutClusterReconciler.recomputeClusterFromMembers(
            context = context,
            workoutRepo = port,
            cluster = baseCluster(hitCount = 2),
            preserveLifetimeHitCount = false,
            removedCount = 0
        )

        assertTrue(result.hasSurvivingRows)
        assertEquals(3, result.memberCount)
        val updated = result.cluster
        assertEquals(3, updated.hitCount)
        assertEquals((48.03 + 48.01 + 47.99) / 3.0, updated.startLat, 1e-6)
        assertEquals((11.03 + 11.01 + 10.99) / 3.0, updated.startLng, 1e-6)
        assertEquals((48.13 + 48.11 + 48.09) / 3.0, updated.endLat, 1e-6)
        assertEquals((48.09 + 48.07 + 48.09) / 3.0, updated.maxDispLat, 1e-6)
        assertEquals(47.95, updated.minLat!!, 1e-6)
        assertEquals(10.95, updated.minLng!!, 1e-6)
        assertEquals(48.20, updated.maxLat!!, 1e-6)
        assertEquals(11.20, updated.maxLng!!, 1e-6)
        assertEquals((48.01 + 48.00) / 2.0, updated.minAltLat!!, 1e-6)
        assertEquals((48.12 + 48.08) / 2.0, updated.maxAltLat!!, 1e-6)
        assertEquals(2L, updated.probableSportId)
        assertEquals(BSportType.RUN, updated.bSportType)
        assertEquals(listOf("poly_3", "poly_2", "poly_1"), updated.previewPaths)

        val expectedRef = WorkoutClusterSimilarityMath.computeUpdatedRefDistance(
            WorkoutClusterSimilarityMath.computeUpdatedRefDistance(8_000.0, 1, 10_000.0),
            2,
            12_000.0
        )
        assertEquals(expectedRef, updated.refDistance, 1e-6)
    }

    @Test
    @Tst("TST-SET-139")
    fun recomputeClusterFromMembers_nonBatchedFallback_handlesMissingSpatialExtremaAndPreviewCap() {
        val candidatesDesc = (7L downTo 1L).map { id ->
            ClusterWorkoutCandidateDto(
                workoutId = id, workoutName = "W$id", fileBaseName = "w$id",
                sportId = -1L, distance = Double.NaN, hasInlineMetadata = false
            )
        }
        val port = mockk<ClusterWorkoutDataPort>(relaxed = true)
        every { port.forEachRemainingWorkoutForClusterDesc(10L, any()) } answers {
            val cb = secondArg<(ClusterWorkoutCandidateDto) -> Unit>()
            candidatesDesc.forEach(cb)
        }
        every { port.getWorkoutPolyline(any()) } answers {
            val id = firstArg<Long>()
            if (id == 6L) "dup_poly" else if (id == 5L) "dup_poly" else "poly_$id"
        }
        // Only workout 7 has spatial coordinates; others return null (must not divide by zero or poison average)
        every { port.getExtremaPosition(any(), any(), any()) } returns null
        every { port.getExtremaPosition(7L, SensorType.LATITUDE, ExtremaType.START) } returns LatLng(48.5, 9.5)
        every { port.getExtremaPosition(7L, SensorType.LATITUDE, ExtremaType.END) } returns LatLng(48.6, 9.6)
        every { port.getWorkoutRouteBounds(any()) } returns WorkoutBoundsDto(null, null, null, null)
        every { port.getWorkoutRouteBounds(7L) } returns WorkoutBoundsDto(48.4, 9.4, 48.7, 9.7)
        every { port.getMostFrequentSportIdForCluster(10L) } returns 3L

        val result = WorkoutClusterReconciler.recomputeClusterFromMembers(
            context = context,
            workoutRepo = port,
            cluster = baseCluster(hitCount = 10),
            preserveLifetimeHitCount = false,
            removedCount = 1
        )

        assertTrue(result.hasSurvivingRows)
        assertEquals(7, result.memberCount)
        // maxOf(acc.memberCount=7, cluster.hitCount=10 - removedCount=1 = 9) == 9
        assertEquals(9, result.cluster.hitCount)
        assertEquals(3L, result.cluster.probableSportId)
        assertEquals(5, result.cluster.previewPaths.size)
        assertEquals(listOf("poly_7", "dup_poly", "poly_4", "poly_3", "poly_2"), result.cluster.previewPaths)
        assertEquals(48.5, result.cluster.startLat, 1e-6)
        assertEquals(48.6, result.cluster.maxDispLat, 1e-6) // fell back to end
        assertNull(result.cluster.minAltLat)
        assertEquals(10_000.0, result.cluster.refDistance, 1e-6) // NaN distances skipped -> preserves cluster refDistance
    }

    @Test
    @Tst("TST-SET-139")
    fun recomputeClusterFromMembers_zeroSurvivingRows_handlesZeroPositiveAndErrorCounts() {
        val port = mockk<ClusterWorkoutDataPort>(relaxed = true)
        every { port.forEachRemainingWorkoutForClusterDesc(10L, any()) } returns Unit

        // Case 1: DB reports 0 rows -> clears hitCount and previewPaths
        every { port.getWorkoutCountForCluster(10L) } returns 0
        val emptyRes = WorkoutClusterReconciler.recomputeClusterFromMembers(context, port, baseCluster(hitCount = 5))
        assertFalse(emptyRes.hasSurvivingRows)
        assertEquals(0, emptyRes.memberCount)
        assertEquals(0, emptyRes.cluster.hitCount)
        assertTrue(emptyRes.cluster.previewPaths.isEmpty())

        // Case 2: DB reports > 0 rows with preserveLifetimeHitCount=true
        every { port.getWorkoutCountForCluster(10L) } returns 2
        val preservedRes = WorkoutClusterReconciler.recomputeClusterFromMembers(
            context, port, baseCluster(hitCount = 5), preserveLifetimeHitCount = true
        )
        assertEquals(5, preservedRes.cluster.hitCount)
        assertEquals(listOf("poly_existing"), preservedRes.cluster.previewPaths)

        // Case 3: DB count unavailable (-1) -> decrements hitCount clamped at 0
        every { port.getWorkoutCountForCluster(10L) } returns -1
        val decRes = WorkoutClusterReconciler.recomputeClusterFromMembers(
            context, port, baseCluster(hitCount = 2), preserveLifetimeHitCount = false, removedCount = 2
        )
        assertEquals(0, decRes.cluster.hitCount)
        assertTrue(decRes.cluster.previewPaths.isEmpty())
    }

    @Test
    @Tst("TST-SET-139")
    fun recomputeTargetCluster_skipAndFullRecomputeBranches_handleSameClusterNewClusterAndMissingData() {
        val port = mockk<ClusterWorkoutDataPort>(relaxed = true)
        every { port.getWorkoutPolyline(50L) } returns "poly_50"
        every { port.getWorkoutCountForCluster(10L) } returns 4

        // Branch 1: skipTargetRecompute = true prepends polyline and updates hitCount
        val skipped = WorkoutClusterReconciler.recomputeTargetCluster(
            context, port, baseCluster(hitCount = 3), workoutId = 50L, isSameCluster = false, skipTargetRecompute = true
        )
        assertEquals(4, skipped.hitCount)
        assertEquals(listOf("poly_50", "poly_existing"), skipped.previewPaths)

        // Branch 2: skipTargetRecompute = false, isSameCluster = false, memberCount <= hitCount, missing distance -> preserves geometry cleanly
        every { port.forEachRemainingWorkoutForClusterDesc(10L, any()) } returns Unit
        every { port.getWorkoutCountForCluster(10L) } returns -1
        every { port.getExtremaPosition(50L, SensorType.LATITUDE, ExtremaType.START) } returns LatLng(48.0, 11.0)
        every { port.getExtremaPosition(50L, SensorType.LATITUDE, ExtremaType.END) } returns LatLng(48.1, 11.1)
        every { port.getWorkoutDistance(50L) } returns null // missing distance error path
        every { port.getMostFrequentSportIdForCluster(10L) } returns 2L

        val mergedMissingDist = WorkoutClusterReconciler.recomputeTargetCluster(
            context, port, baseCluster(hitCount = 3), workoutId = 50L, isSameCluster = false, skipTargetRecompute = false
        )
        assertEquals(4, mergedMissingDist.hitCount)
        assertEquals(2L, mergedMissingDist.probableSportId)
        assertEquals(BSportType.RUN, mergedMissingDist.bSportType)
        assertEquals(listOf("poly_50", "poly_existing"), mergedMissingDist.previewPaths)
        assertEquals(10_000.0, mergedMissingDist.refDistance, 1e-6)
    }

    @Test
    @Tst("TST-SET-139")
    fun reconcileLiveFinish_handlesNewMemberHigherCountNullCoordsAndFallbackExtrema() {
        val port = mockk<ClusterWorkoutDataPort>(relaxed = true)
        every { port.forEachRemainingWorkoutForClusterDesc(10L, any()) } returns Unit
        every { port.getWorkoutCountForCluster(10L) } returns 0

        // Null start/end returns currentMatch unchanged when memberCount <= hitCount
        val match = baseCluster(hitCount = 2)
        val noCoords = WorkoutClusterReconciler.reconcileLiveFinish(
            context, port, match, ClusterWorkoutSnapshot(id = 77L, startLatLng = null, endLatLng = null)
        )
        assertEquals(match, noCoords)

        // Valid coordinates with memberCount == 0 triggers withAddedWorkout
        every { port.getExtremaPosition(77L, SensorType.ALTITUDE, ExtremaType.MIN) } returns LatLng(48.01, 11.01)
        every { port.getExtremaPosition(77L, SensorType.ALTITUDE, ExtremaType.MAX) } returns LatLng(48.08, 11.08)
        val addedZeroMembers = WorkoutClusterReconciler.reconcileLiveFinish(
            context,
            port,
            match,
            ClusterWorkoutSnapshot(
                id = 77L,
                startLatLng = LatLng(48.04, 11.04),
                endLatLng = LatLng(48.14, 11.14),
                maxDisplacementLatLng = LatLng(48.09, 11.09),
                totalDistance = 12_000.0,
                mapPolyline = "live_poly"
            )
        )
        assertEquals(2, addedZeroMembers.hitCount)
        assertTrue(addedZeroMembers.refDistance > 10_000.0)

        // With existing memberCount > 0 (and <= match.hitCount), live finish increments hitCount and prepends polyline
        every {
            port.forEachRemainingWorkoutForClusterDesc(10L, any())
        } answers {
            secondArg<(ClusterWorkoutCandidateDto) -> Unit>().invoke(
                ClusterWorkoutCandidateDto(1L, "W1", "w1", 1L, 10_000.0)
            )
        }
        every { port.getExtremaPosition(1L, SensorType.LATITUDE, ExtremaType.START) } returns LatLng(48.0, 11.0)
        every { port.getExtremaPosition(1L, SensorType.LATITUDE, ExtremaType.END) } returns LatLng(48.1, 11.1)
        every { port.getWorkoutRouteBounds(1L) } returns WorkoutBoundsDto(48.0, 11.0, 48.1, 11.1)
        val addedWithMember = WorkoutClusterReconciler.reconcileLiveFinish(
            context,
            port,
            match,
            ClusterWorkoutSnapshot(
                id = 78L,
                startLatLng = LatLng(48.04, 11.04),
                endLatLng = LatLng(48.14, 11.14),
                maxDisplacementLatLng = LatLng(48.09, 11.09),
                totalDistance = 12_000.0,
                mapPolyline = "live_poly_2"
            )
        )
        assertEquals(3, addedWithMember.hitCount)
        assertEquals(listOf("live_poly_2", "poly_existing"), addedWithMember.previewPaths)

        assertNull(WorkoutClusterReconciler.replayRefDistance(emptyList()))
        assertEquals(listOf("a", "b"), WorkoutClusterReconciler.prependPreviewPath(listOf("a", "b"), null))
    }
}
