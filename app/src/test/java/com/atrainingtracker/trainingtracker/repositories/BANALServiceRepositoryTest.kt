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

package com.atrainingtracker.trainingtracker.repositories

import android.content.Context
import android.content.Intent
import android.util.Log
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.TrackingMode
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * Unit and contract tests for BANALServiceRepository verifying breadcrumb clearing,
 * force unbind behavior, and tracking mode state handling (REQ-TRK-049 / TST-TRK-049).
 */
// Linked test specs: TST-MAP-047
class BANALServiceRepositoryTest {

    private fun resolveSourceFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("app/$relativePath"),
            File("../$relativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("File not found: $relativePath")
    }

    @Test
    fun testClearBreadcrumbs_sourceContract() {
        val repoContent = resolveSourceFile("app/src/main/java/com/atrainingtracker/trainingtracker/repositories/BANALServiceRepository.kt").readText()
        val rehydrationContent = resolveSourceFile("app/src/main/java/com/atrainingtracker/trainingtracker/repositories/LiveTrackRehydrationCoordinator.kt").readText()

        // REQ-TRK-049.1 / TST-TRK-049.1: clearBreadcrumbs clears currentTrack and currentPathPoints
        assertTrue("clearBreadcrumbs must exist", repoContent.contains("fun clearBreadcrumbs()"))
        assertTrue("clearBreadcrumbs must empty currentTrackFlow", rehydrationContent.contains("currentTrackFlow.value = emptyList()"))
        assertTrue("clearBreadcrumbs must empty currentPathPointsFlow", rehydrationContent.contains("currentPathPointsFlow.value = emptyList()"))
    }

    @Test
    fun testTrackingModeReceiver_clearsBreadcrumbsOnReady() {
        val file = resolveSourceFile("app/src/main/java/com/atrainingtracker/trainingtracker/repositories/BANALServiceRepository.kt")
        val content = file.readText()

        // REQ-TRK-049.1 / TST-TRK-049.1: trackingModeReceiver calls clearBreadcrumbs on READY
        assertTrue(
            "trackingModeReceiver must invoke clearBreadcrumbs when mode is READY",
            content.contains("if (newTrackingMode == TrackingMode.READY)") &&
            content.contains("clearBreadcrumbs()")
        )
    }

    @Test
    fun testForceUnbindFromBANALService_contract() {
        val file = resolveSourceFile("app/src/main/java/com/atrainingtracker/trainingtracker/repositories/BANALServiceRepository.kt")
        val content = file.readText()

        // REQ-TRK-049.2 / TST-TRK-049.2: forceUnbindFromBANALService resets bindReferenceCount to 0
        assertTrue("forceUnbindFromBANALService must exist", content.contains("fun forceUnbindFromBANALService()"))
        assertTrue("forceUnbindFromBANALService must reset count", content.contains("bindReferenceCount = 0"))
        assertTrue("forceUnbindFromBANALService must null out binder", content.contains("_serviceBinder.value = null"))
        assertTrue("forceUnbindFromBANALService must unbindService", content.contains("appContext.unbindService(banalServiceConnection)"))
    }

    @Test
    fun testTrainingApplication_clearsBreadcrumbsOnStopAndAbort() {
        val file = resolveSourceFile("app/src/main/java/com/atrainingtracker/trainingtracker/TrainingApplication.java")
        val content = file.readText()

        // REQ-TRK-049.1 / TST-TRK-049.1: TrainingApplication must call clearBreadcrumbs on stop and abort
        assertTrue(
            "stopTracking must clear breadcrumbs",
            content.contains("BANALServiceRepository.Companion.getInstance(this).clearBreadcrumbs()")
        )
    }

    @Test
    fun testMainActivity_disconnectForcesUnbind() {
        val file = resolveSourceFile("app/src/main/java/com/atrainingtracker/trainingtracker/activities/MainActivityWithNavigation.kt")
        val content = file.readText()

        // REQ-TRK-049.2 / TST-TRK-049.2: disconnectFromBANALService forces unbind when not tracking
        assertTrue(
            "disconnectFromBANALService must invoke forceUnbindFromBANALService",
            content.contains("forceUnbindFromBANALService()")
        )
    }

    // --- TST-TRK-080: Telemetry Rehydration Tests ---

    @Test
    fun testRehydrationGatingAndStartTypeNeutrality_contract_TST_TRK_080_1() {
        val repoContent = resolveSourceFile("app/src/main/java/com/atrainingtracker/trainingtracker/repositories/BANALServiceRepository.kt").readText()
        val rehydrationContent = resolveSourceFile("app/src/main/java/com/atrainingtracker/trainingtracker/repositories/LiveTrackRehydrationCoordinator.kt").readText()

        // TST-TRK-080.1: checkAndTriggerRehydration checks tracking mode, empty track, and active workout
        assertTrue("checkAndTriggerRehydration must exist", repoContent.contains("fun checkAndTriggerRehydration()"))
        assertTrue(
            "checkAndTriggerRehydration must check TRACKING and PAUSED modes",
            rehydrationContent.contains("mode != TrackingMode.TRACKING && mode != TrackingMode.PAUSED")
        )
        assertTrue(
            "checkAndTriggerRehydration must guard against already populated track",
            rehydrationContent.contains("currentTrackFlow.value.isNotEmpty()")
        )
        assertTrue(
            "checkAndTriggerRehydration must offload to ioDispatcher",
            rehydrationContent.contains("repositoryScope.launch(ioDispatcher)")
        )
        assertTrue(
            "trackingModeReceiver must trigger rehydration on TRACKING or PAUSED",
            repoContent.contains("newTrackingMode == TrackingMode.TRACKING || newTrackingMode == TrackingMode.PAUSED") &&
            repoContent.contains("checkAndTriggerRehydration()")
        )
        assertTrue(
            "clearSparklinesAndCache must reset cached rehydration samples",
            rehydrationContent.contains("cachedRehydrationSamples = null")
        )
    }

    @Test
    fun testRehydrationTelemetry_dataFlowContract_TST_TRK_080_2() {
        val rehydrationContent = resolveSourceFile("app/src/main/java/com/atrainingtracker/trainingtracker/repositories/LiveTrackRehydrationCoordinator.kt").readText()

        // TST-TRK-080.2: rehydrateActiveWorkoutTelemetry fetches samples and updates currentTrack / currentPathPoints
        assertTrue(
            "rehydrateActiveWorkoutTelemetry must exist with ioDispatcher",
            rehydrationContent.contains("suspend fun rehydrateActiveWorkoutTelemetry(baseFileName: String) = withContext(ioDispatcher)")
        )
        assertTrue(
            "rehydrateActiveWorkoutTelemetry must construct LatLng track",
            rehydrationContent.contains("LatLng(s.latitude, s.longitude)")
        )
        assertTrue(
            "rehydrateActiveWorkoutTelemetry must construct geo.PathPoint with distance and nullable altitude",
            rehydrationContent.contains("PathPoint(") &&
            rehydrationContent.contains("distance = s.distanceMeters") &&
            rehydrationContent.contains("altitude = s.altitude")
        )
        assertTrue(
            "rehydrateActiveWorkoutTelemetry must use SnapshotChunkedList.from() with deduplicating mergeRehydratedTrack()",
            rehydrationContent.contains("SnapshotChunkedList.from(mergeRehydratedTrack(historicalTrack, currentTrackFlow.value))")
        )
        assertTrue(
            "rehydrateActiveWorkoutTelemetry must merge path points monotonically via ElevationProfilePathSanitizer (ATT-9816)",
            rehydrationContent.contains("mergeRehydratedPathPoints(historicalPathPoints, currentPathPointsFlow.value)") &&
            rehydrationContent.contains("SnapshotChunkedList.from(mergedPathPoints)")
        )
    }

    @Test
    fun testSparklineRehydrationAndConcurrentMerge_contract_TST_TRK_080_4() {
        val rehydrationContent = resolveSourceFile("app/src/main/java/com/atrainingtracker/trainingtracker/repositories/LiveTrackRehydrationCoordinator.kt").readText()
        val sparklineContent = resolveSourceFile("app/src/main/java/com/atrainingtracker/trainingtracker/repositories/LiveSparklineRegistry.kt").readText()

        // TST-TRK-080.4: backfills sparklineBuffers and synchronizes track updates
        assertTrue(
            "rehydrateActiveWorkoutTelemetry must backfill registered buffers",
            sparklineContent.contains("reg.buffer.backfillHistoricalSamples(metricValues)")
        )
        assertTrue(
            "registerBuffer must backfill from cachedSamplesProvider when newly registered",
            sparklineContent.contains("cachedSamplesProvider()?.let") &&
            sparklineContent.contains("buffer.backfillHistoricalSamples(metricValues)")
        )
        assertTrue(
            "track mutations must synchronize on trackLock",
            rehydrationContent.contains("synchronized(trackLock)")
        )
    }
}
