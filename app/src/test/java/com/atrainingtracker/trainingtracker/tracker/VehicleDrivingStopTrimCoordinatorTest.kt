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
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.odometry.MultisportTelemetryAnchor
import com.atrainingtracker.banalservice.odometry.VehicleDrivingEvent
import com.atrainingtracker.banalservice.odometry.VehicleDrivingTriggerReason
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.crop.CropSamplePoint
import com.google.android.gms.maps.model.LatLng
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit tests for [VehicleDrivingStopTrimCoordinator] verifying session-generation binding,
 * cross-workout stale-anchor protection, standard-stop/dismiss clearing, and tail-trim feedback
 * (`REQ-WKO-041.2`, `REQ-WKO-041.3`, `REQ-WKO-041.4`, `TST-WKO-041.2`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VehicleDrivingStopTrimCoordinatorTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        VehicleDrivingStopTrimCoordinator.resetForTesting()
        VehicleDrivingAlertStateRepository.clearAlert()
        VehicleDrivingAlertStateRepository.consumeTrimFeedback()
    }

    @After
    fun tearDown() {
        VehicleDrivingStopTrimCoordinator.resetForTesting()
        VehicleDrivingAlertStateRepository.clearAlert()
        VehicleDrivingAlertStateRepository.consumeTrimFeedback()
        unmockkAll()
    }

    private fun eligibleEvent(exitTimeTotalS: Int = 1800): VehicleDrivingEvent = VehicleDrivingEvent(
        preDriveExitAnchor = MultisportTelemetryAnchor(1_700_000_000_000L, exitTimeTotalS, exitTimeTotalS, 9000.0),
        confirmedAnchor = MultisportTelemetryAnchor(1_700_000_045_000L, exitTimeTotalS + 45, exitTimeTotalS + 45, 9800.0),
        detectedSpeedMps = 20.0,
        triggerReason = VehicleDrivingTriggerReason.BIKE_FLAT_OR_UPHILL_MOTORIZED_CRUISE,
        observedGradePercent = 0.0,
        hadPriorActiveBikeHardware = true
    )

    private fun sample(rowId: Long, index: Int, timeS: Long, distM: Double): CropSamplePoint =
        CropSamplePoint(rowId, index, null, timeS, timeS, distM, LatLng(48.0, 11.0), 500.0, 1L)

    @Test
    fun testSessionBoundPendingAnchor_consumesOnceAndRejectsCrossWorkoutGeneration_tstWko041_2() {
        val evt = eligibleEvent()
        VehicleDrivingStopTrimCoordinator.onSessionStarted(7)
        VehicleDrivingStopTrimCoordinator.armIfEligible(evt)

        assertNotNull(VehicleDrivingStopTrimCoordinator.peekPendingTrimRequest())
        assertEquals(7, VehicleDrivingStopTrimCoordinator.peekPendingTrimRequest()?.sessionGeneration)

        // Mismatched generation (next workout) must NEVER silently trim, must clear stale request,
        // and when workoutId > 0 must publish FallbackUnmodified feedback (Bounce 1 Finding 3)
        assertNull(VehicleDrivingStopTrimCoordinator.consumePendingTrimAnchor(8, workoutId = 99L))
        assertNull(VehicleDrivingStopTrimCoordinator.peekPendingTrimRequest())
        assertEquals(
            VehicleDrivingTrimFeedback.FallbackUnmodified(99L),
            VehicleDrivingAlertStateRepository.consumeTrimFeedback()
        )

        // clearPendingTrimAnchorForGeneration preserves newer session anchors while clearing matching generation
        VehicleDrivingStopTrimCoordinator.onSessionStarted(10)
        VehicleDrivingStopTrimCoordinator.armIfEligible(evt)
        VehicleDrivingStopTrimCoordinator.clearPendingTrimAnchorForGeneration(9)
        assertNotNull("Previous generation finally must not wipe newer session anchor", VehicleDrivingStopTrimCoordinator.peekPendingTrimRequest())
        VehicleDrivingStopTrimCoordinator.clearPendingTrimAnchorForGeneration(10)
        assertNull(VehicleDrivingStopTrimCoordinator.peekPendingTrimRequest())

        // Matching generation consumes strictly once (one-shot)
        VehicleDrivingStopTrimCoordinator.onSessionStarted(7)
        VehicleDrivingStopTrimCoordinator.armIfEligible(evt)
        val consumed = VehicleDrivingStopTrimCoordinator.consumePendingTrimAnchor(7, workoutId = 100L)
        assertEquals(evt.preDriveExitAnchor, consumed)
        assertNull(VehicleDrivingAlertStateRepository.consumeTrimFeedback())
        assertNull(VehicleDrivingStopTrimCoordinator.consumePendingTrimAnchor(7, workoutId = 100L))
    }

    @Test
    fun testNewSessionStandardStopAndDismiss_alwaysClearPendingAnchor_tstWko041_2() {
        val evt = eligibleEvent()
        VehicleDrivingStopTrimCoordinator.onSessionStarted(11)
        VehicleDrivingStopTrimCoordinator.armIfEligible(evt)
        assertNotNull(VehicleDrivingStopTrimCoordinator.peekPendingTrimRequest())

        // Starting a new session (N+1) isolates active session from N's anchor while preserving N for queued finalization;
        // starting N+2 prunes ancient unfinalized N entries.
        VehicleDrivingStopTrimCoordinator.onSessionStarted(12)
        assertNull(VehicleDrivingStopTrimCoordinator.peekPendingTrimRequest())
        assertNotNull(VehicleDrivingStopTrimCoordinator.peekPendingTrimRequest(11))
        VehicleDrivingStopTrimCoordinator.onSessionStarted(13)
        assertNull(VehicleDrivingStopTrimCoordinator.peekPendingTrimRequest(11))

        // Standard "Stop Tracking" clears any armed anchor
        VehicleDrivingStopTrimCoordinator.armIfEligible(evt)
        VehicleDrivingAlertManager.handleStopTrackingAction(context)
        assertNull(VehicleDrivingStopTrimCoordinator.peekPendingTrimRequest())

        // "I'm not driving" clears any armed anchor
        VehicleDrivingStopTrimCoordinator.armIfEligible(evt)
        VehicleDrivingAlertManager.handleDismissNotDrivingAction(context)
        assertNull(VehicleDrivingStopTrimCoordinator.peekPendingTrimRequest())
    }

    @Test
    fun testRealSessionBoundaryRace_onSessionStartedPreservesQueuedTrimAndNewSessionAnchor_tstWko041_2() {
        val evtN = eligibleEvent(exitTimeTotalS = 1800)
        val evtNext = eligibleEvent(exitTimeTotalS = 2400)

        // (A) Real race: arm gen 7 -> session 8 starts BEFORE gen 7 finalizes -> gen 8 also arms -> gen 7 consumes!
        VehicleDrivingStopTrimCoordinator.onSessionStarted(7)
        VehicleDrivingStopTrimCoordinator.armIfEligible(evtN)
        VehicleDrivingStopTrimCoordinator.onSessionStarted(8)
        assertNull("Session 8 must NOT inherit session 7 anchor", VehicleDrivingStopTrimCoordinator.peekPendingTrimRequest())
        VehicleDrivingStopTrimCoordinator.armIfEligible(evtNext)

        val consumedN = VehicleDrivingStopTrimCoordinator.consumePendingTrimAnchor(7, workoutId = 700L)
        assertEquals("Queued session 7 finalization must still apply confirmed trim", evtN.preDriveExitAnchor, consumedN)
        assertNull(VehicleDrivingAlertStateRepository.consumeTrimFeedback())
        VehicleDrivingStopTrimCoordinator.clearPendingTrimAnchorForGeneration(7, workoutId = 700L)
        assertNull(VehicleDrivingAlertStateRepository.consumeTrimFeedback())
        assertEquals(
            "Session 8's armed anchor MUST survive session 7 consume + finally",
            evtNext.preDriveExitAnchor,
            VehicleDrivingStopTrimCoordinator.peekPendingTrimRequest(8)?.anchor
        )

        // (B) Unarmed older gen 20 finalization MUST NOT wipe newer gen 21's armed anchor
        VehicleDrivingStopTrimCoordinator.resetForTesting()
        VehicleDrivingStopTrimCoordinator.onSessionStarted(20)
        VehicleDrivingStopTrimCoordinator.onSessionStarted(21)
        VehicleDrivingStopTrimCoordinator.armIfEligible(evtNext)
        assertNull(VehicleDrivingStopTrimCoordinator.consumePendingTrimAnchor(20, workoutId = 200L))
        assertEquals(evtNext.preDriveExitAnchor, VehicleDrivingStopTrimCoordinator.peekPendingTrimRequest(21)?.anchor)

        // (C) Interrupted/unconsumed gen 30 finalization finally publishes FallbackUnmodified while preserving gen 31
        VehicleDrivingStopTrimCoordinator.resetForTesting()
        VehicleDrivingStopTrimCoordinator.onSessionStarted(30)
        VehicleDrivingStopTrimCoordinator.armIfEligible(evtN)
        VehicleDrivingStopTrimCoordinator.onSessionStarted(31)
        VehicleDrivingStopTrimCoordinator.armIfEligible(evtNext)
        VehicleDrivingStopTrimCoordinator.clearPendingTrimAnchorForGeneration(30, workoutId = 300L)
        assertEquals(
            VehicleDrivingTrimFeedback.FallbackUnmodified(300L),
            VehicleDrivingAlertStateRepository.consumeTrimFeedback()
        )
        assertEquals(evtNext.preDriveExitAnchor, VehicleDrivingStopTrimCoordinator.peekPendingTrimRequest(31)?.anchor)
    }

    @Test
    fun testRequestStopAndTrim_ineligibleAnchorDoesNotArm_tstWko041_2() {
        VehicleDrivingStopTrimCoordinator.onSessionStarted(3)
        val tooShort = eligibleEvent(exitTimeTotalS = 15)
        VehicleDrivingStopTrimCoordinator.requestStopAndTrim(context, tooShort)
        assertNull(VehicleDrivingStopTrimCoordinator.peekPendingTrimRequest())
    }

    @Test
    fun testExecuteTailTrim_validSamplesCropsWithoutExportAndPublishesAppliedFeedback_tstWko041_2() = runTest {
        val mockRepo = mockk<WorkoutRepository>(relaxed = true)
        val mockRrRepo = mockk<WorkoutRrRepository>(relaxed = true)

        val samples = listOf(
            sample(1L, 0, 0L, 0.0),
            sample(2L, 1, 60L, 300.0),
            sample(3L, 2, 180L, 3300.0)
        )
        coEvery { mockRepo.getCropSamplePoints(55L) } returns samples
        coEvery { mockRepo.cropWorkout(55L, 0, 1, triggerExport = false) } returns Result.success(Unit)

        val anchor = MultisportTelemetryAnchor(1_700_000_060_000L, 60, 60, 300.0)
        val ok = VehicleDrivingStopTrimCoordinator.executeTailTrim(
            context = context,
            workoutId = 55L,
            anchor = anchor,
            repository = mockRepo,
            rrRepository = mockRrRepo
        )

        assertTrue(ok)
        coVerify(exactly = 1) { mockRepo.cropWorkout(55L, 0, 1, triggerExport = false) }
        coVerify(exactly = 1) { mockRrRepo.deleteIntervalsAfterTimestamp(55L, 1_700_000_060_000L) }
        val feedback = VehicleDrivingAlertStateRepository.consumeTrimFeedback()
        assertTrue(feedback is VehicleDrivingTrimFeedback.Applied)
        val applied = feedback as VehicleDrivingTrimFeedback.Applied
        assertEquals(55L, applied.workoutId)
        assertEquals(120L, applied.trimmedDurationS)
        assertEquals(3000.0, applied.trimmedDistanceM, 1e-6)
    }

    @Test
    fun testExecuteTailTrim_ineligibleOrCropFailurePublishesFallbackAndNeverThrows_tstWko041_2() = runTest {
        val mockRepo = mockk<WorkoutRepository>(relaxed = true)
        val mockRrRepo = mockk<WorkoutRrRepository>(relaxed = true)

        // Case A: anchor yields < 30s retained -> FallbackUnmodified without invoking cropWorkout
        val shortSamples = listOf(
            sample(1L, 0, 0L, 0.0),
            sample(2L, 1, 20L, 100.0),
            sample(3L, 2, 60L, 1100.0)
        )
        coEvery { mockRepo.getCropSamplePoints(77L) } returns shortSamples
        val anchorShort = MultisportTelemetryAnchor(1_700_000_020_000L, 20, 20, 100.0)

        assertFalse(
            VehicleDrivingStopTrimCoordinator.executeTailTrim(
                context = context,
                workoutId = 77L,
                anchor = anchorShort,
                repository = mockRepo,
                rrRepository = mockRrRepo
            )
        )
        coVerify(exactly = 0) { mockRepo.cropWorkout(any(), any(), any(), any()) }
        assertEquals(
            VehicleDrivingTrimFeedback.FallbackUnmodified(77L),
            VehicleDrivingAlertStateRepository.consumeTrimFeedback()
        )

        // Case B: cropWorkout returns Result.failure -> FallbackUnmodified
        val validSamples = listOf(
            sample(1L, 0, 0L, 0.0),
            sample(2L, 1, 60L, 300.0),
            sample(3L, 2, 180L, 3300.0)
        )
        coEvery { mockRepo.getCropSamplePoints(88L) } returns validSamples
        coEvery { mockRepo.cropWorkout(88L, 0, 1, triggerExport = false) } returns Result.failure(IllegalStateException("Disk full"))

        val anchorValid = MultisportTelemetryAnchor(1_700_000_060_000L, 60, 60, 300.0)
        assertFalse(
            VehicleDrivingStopTrimCoordinator.executeTailTrim(
                context = context,
                workoutId = 88L,
                anchor = anchorValid,
                repository = mockRepo,
                rrRepository = mockRrRepo
            )
        )
        assertEquals(
            VehicleDrivingTrimFeedback.FallbackUnmodified(88L),
            VehicleDrivingAlertStateRepository.consumeTrimFeedback()
        )
    }

    @Test
    @Tst("TST-WKO-044.5")
    fun executeTailTrim_logsWarningWhenRrDeletionThrowsAndStillReturnsApplied_TST_WKO_044_5() = runTest {
        mockkStatic(Log::class)
        every { Log.w(any<String>(), any<String>()) } returns 0

        val mockRepo = mockk<WorkoutRepository>(relaxed = true)
        val mockRrRepo = mockk<WorkoutRrRepository>(relaxed = true)
        val samples = listOf(
            sample(1L, 0, 0L, 0.0),
            sample(2L, 1, 60L, 300.0),
            sample(3L, 2, 180L, 3300.0)
        )
        coEvery { mockRepo.getCropSamplePoints(91L) } returns samples
        coEvery { mockRepo.cropWorkout(91L, 0, 1, triggerExport = false) } returns Result.success(Unit)
        coEvery {
            mockRrRepo.deleteIntervalsAfterTimestamp(91L, 1_700_000_060_000L)
        } throws IllegalStateException("RR DB busy")

        val anchor = MultisportTelemetryAnchor(1_700_000_060_000L, 60, 60, 300.0)
        val ok = VehicleDrivingStopTrimCoordinator.executeTailTrim(
            context = context,
            workoutId = 91L,
            anchor = anchor,
            repository = mockRepo,
            rrRepository = mockRrRepo
        )

        assertTrue("Non-fatal RR deletion failure must preserve Applied crop outcome", ok)
        verify(atLeast = 1) {
            Log.w(any<String>(), match<String> { it.contains("Failed deleting trimmed RR intervals") && it.contains("91") })
        }
        assertTrue(VehicleDrivingAlertStateRepository.consumeTrimFeedback() is VehicleDrivingTrimFeedback.Applied)
    }

    @Test
    @Tst("TST-WKO-044.5")
    fun executeTailTrim_rethrowsCancellationExceptionFromRrDeletion_TST_WKO_044_5() = runTest {
        val mockRepo = mockk<WorkoutRepository>(relaxed = true)
        val mockRrRepo = mockk<WorkoutRrRepository>(relaxed = true)
        val samples = listOf(
            sample(1L, 0, 0L, 0.0),
            sample(2L, 1, 60L, 300.0),
            sample(3L, 2, 180L, 3300.0)
        )
        coEvery { mockRepo.getCropSamplePoints(92L) } returns samples
        coEvery { mockRepo.cropWorkout(92L, 0, 1, triggerExport = false) } returns Result.success(Unit)
        coEvery {
            mockRrRepo.deleteIntervalsAfterTimestamp(92L, 1_700_000_060_000L)
        } throws CancellationException("Coroutine cancelled during RR trim")

        val anchor = MultisportTelemetryAnchor(1_700_000_060_000L, 60, 60, 300.0)
        var cancelled = false
        try {
            VehicleDrivingStopTrimCoordinator.executeTailTrim(
                context = context,
                workoutId = 92L,
                anchor = anchor,
                repository = mockRepo,
                rrRepository = mockRrRepo
            )
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue("CancellationException from RR deletion must propagate", cancelled)
    }

    @Test
    @Tst("TST-STB-037.5")
    fun testConsumeTrimFeedback_isAtomicUnderConcurrentPublishAndConsume() {
        val totalPublishes = 2_000
        val seenIds = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()
        val duplicateCount = java.util.concurrent.atomic.AtomicInteger(0)
        val startGate = java.util.concurrent.CountDownLatch(1)
        val producerDone = java.util.concurrent.atomic.AtomicBoolean(false)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        try {
            val consumers = (1..3).map {
                pool.submit {
                    startGate.await()
                    while (!producerDone.get() || VehicleDrivingAlertStateRepository.trimFeedback.value != null) {
                        val consumed = VehicleDrivingAlertStateRepository.consumeTrimFeedback()
                        if (consumed != null && !seenIds.add(consumed.workoutId)) {
                            duplicateCount.incrementAndGet()
                        }
                    }
                }
            }
            val producer = pool.submit {
                startGate.await()
                for (id in 1L..totalPublishes.toLong()) {
                    VehicleDrivingAlertStateRepository.publishTrimFeedback(
                        VehicleDrivingTrimFeedback.FallbackUnmodified(id)
                    )
                }
                producerDone.set(true)
            }
            startGate.countDown()
            producer.get(10, java.util.concurrent.TimeUnit.SECONDS)
            consumers.forEach { it.get(10, java.util.concurrent.TimeUnit.SECONDS) }

            assertEquals("Each published trim feedback must be consumed at most once", 0, duplicateCount.get())
            assertTrue("Consumers must observe published feedback items", seenIds.isNotEmpty())
            assertNull("State must be cleared after draining", VehicleDrivingAlertStateRepository.consumeTrimFeedback())
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    @Tst("TST-WKO-041.6")
    fun testExecuteTailTrim_recomputesPostTrimMetadataOnSuccessAndFallsBackOnFailureWhenDeferred_TST_WKO_041_6() = runTest {
        val mockRepo = mockk<WorkoutRepository>(relaxed = true)
        val mockRrRepo = mockk<WorkoutRrRepository>(relaxed = true)
        val events = mutableListOf<String>()
        val validSamples = listOf(
            sample(1L, 0, 0L, 0.0),
            sample(2L, 1, 60L, 300.0),
            sample(3L, 2, 180L, 3300.0)
        )
        val hints = PostWorkoutFinalizer.PostTrimMetadataHints(
            banalSportType = com.atrainingtracker.banalservice.BSportType.UNKNOWN,
            userSelectedSportType = com.atrainingtracker.banalservice.BSportType.RUN,
            userSelectedSportTypeId = 3L,
            deferredFromEndWorkout = true
        )

        // (A) Crop success: recompute runs strictly AFTER cropWorkout & RR deletion
        coEvery { mockRepo.getCropSamplePoints(101L) } returns validSamples
        coEvery { mockRepo.cropWorkout(101L, 0, 1, triggerExport = false) } coAnswers {
            events.add("CROP")
            Result.success(Unit)
        }
        coEvery { mockRrRepo.deleteIntervalsAfterTimestamp(101L, 1_700_000_060_000L) } coAnswers {
            events.add("RR_DELETE")
            3
        }
        val ok = VehicleDrivingStopTrimCoordinator.executeTailTrim(
            context = context,
            workoutId = 101L,
            anchor = MultisportTelemetryAnchor(1_700_000_060_000L, 60, 60, 300.0),
            repository = mockRepo,
            rrRepository = mockRrRepo,
            metadataHints = hints,
            metadataRecomputer = { _, id, passedHints, _ ->
                assertEquals(101L, id)
                assertEquals(hints, passedHints)
                events.add("RECOMPUTE_METADATA")
            }
        )
        assertTrue(ok)
        assertEquals(listOf("CROP", "RR_DELETE", "RECOMPUTE_METADATA"), events)
        assertTrue(VehicleDrivingAlertStateRepository.consumeTrimFeedback() is VehicleDrivingTrimFeedback.Applied)

        // (B) Ineligible anchor with deferredFromEndWorkout=true -> fallback metadata recompute still runs
        var fallbackCalls = 0
        val shortSamples = listOf(
            sample(1L, 0, 0L, 0.0),
            sample(2L, 1, 20L, 100.0),
            sample(3L, 2, 60L, 1100.0)
        )
        coEvery { mockRepo.getCropSamplePoints(102L) } returns shortSamples
        val shortOk = VehicleDrivingStopTrimCoordinator.executeTailTrim(
            context = context,
            workoutId = 102L,
            anchor = MultisportTelemetryAnchor(1_700_000_020_000L, 20, 20, 100.0),
            repository = mockRepo,
            rrRepository = mockRrRepo,
            metadataHints = hints,
            metadataRecomputer = { _, id, _, _ ->
                assertEquals(102L, id)
                fallbackCalls++
            }
        )
        assertFalse(shortOk)
        assertEquals("Deferred metadata must still be computed on ineligible-anchor fallback", 1, fallbackCalls)
        assertEquals(
            VehicleDrivingTrimFeedback.FallbackUnmodified(102L),
            VehicleDrivingAlertStateRepository.consumeTrimFeedback()
        )

        // (C) cropWorkout failure with deferredFromEndWorkout=true -> fallback metadata recompute still runs
        coEvery { mockRepo.getCropSamplePoints(103L) } returns validSamples
        coEvery { mockRepo.cropWorkout(103L, 0, 1, triggerExport = false) } returns Result.failure(IllegalStateException("Disk full"))
        val failOk = VehicleDrivingStopTrimCoordinator.executeTailTrim(
            context = context,
            workoutId = 103L,
            anchor = MultisportTelemetryAnchor(1_700_000_060_000L, 60, 60, 300.0),
            repository = mockRepo,
            rrRepository = mockRrRepo,
            metadataHints = hints,
            metadataRecomputer = { _, id, _, _ ->
                assertEquals(103L, id)
                fallbackCalls++
            }
        )
        assertFalse(failOk)
        assertEquals("Deferred metadata must still be computed on crop-failure fallback", 2, fallbackCalls)
        assertEquals(
            VehicleDrivingTrimFeedback.FallbackUnmodified(103L),
            VehicleDrivingAlertStateRepository.consumeTrimFeedback()
        )
    }
}
