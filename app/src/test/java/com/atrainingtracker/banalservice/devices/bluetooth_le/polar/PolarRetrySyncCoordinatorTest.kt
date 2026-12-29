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

package com.atrainingtracker.banalservice.devices.bluetooth_le.polar

import android.content.Context
import com.atrainingtracker.trainingtracker.testing.Tst
import com.polar.androidcommunications.api.ble.model.gatt.client.psftp.BlePsFtpUtils
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger

/**
 * Unit verification for [PolarRetrySyncCoordinator] (`TST-SET-121.1`, `TST-SET-121.3`, `REQ-SET-119.1`).
 */
class PolarRetrySyncCoordinatorTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        PolarRetrySyncCoordinator.resetForTesting()
        PolarRetrySyncCoordinator.dispatcher = Dispatchers.Unconfined
        context = mockk(relaxed = true)
        every { context.applicationContext } returns context
    }

    @After
    fun tearDown() {
        PolarRetrySyncCoordinator.resetForTesting()
    }

    @Test
    fun testStartSync_deduplicatesConcurrentRequestsAndEmitsCompletion() = runBlocking {
        val gate = CompletableDeferred<Boolean>()
        val invocations = AtomicInteger(0)
        PolarRetrySyncCoordinator.syncExecutorOverride = { _, _, _ ->
            invocations.incrementAndGet()
            gate.await()
        }

        val completionDeferred = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeout(5_000L) {
                PolarRetrySyncCoordinator.completedWorkoutEvents.first()
            }
        }

        val firstJob = PolarRetrySyncCoordinator.startSync(
            context = context,
            workoutId = 42L,
            polarExerciseId = "verity:/U/0/HR.BPB",
            failedMessage = "Sync failed"
        )
        val duplicateJob = PolarRetrySyncCoordinator.startSync(
            context = context,
            workoutId = 42L,
            polarExerciseId = "verity:/U/0/HR.BPB",
            failedMessage = "Sync failed"
        )

        assertNotNull(firstJob)
        assertNull(duplicateJob)
        assertEquals(1, invocations.get())
        assertTrue(PolarRetrySyncCoordinator.stateFor(42L).isSyncing)
        assertNull(PolarRetrySyncCoordinator.stateFor(42L).errorMessage)

        gate.complete(true)
        withTimeout(5_000L) { firstJob!!.join() }

        assertFalse(PolarRetrySyncCoordinator.stateFor(42L).isSyncing)
        assertNull(PolarRetrySyncCoordinator.stateFor(42L).errorMessage)
        assertEquals(42L, completionDeferred.await())
    }

    @Test
    fun testStartSync_failureSetsErrorAndClearsOnSuccessfulRetry() = runBlocking {
        var shouldSucceed = false
        PolarRetrySyncCoordinator.syncExecutorOverride = { _, _, _ -> shouldSucceed }

        val failedJob = PolarRetrySyncCoordinator.startSync(
            context = context,
            workoutId = 77L,
            polarExerciseId = "verity:",
            failedMessage = "Could not connect"
        )
        withTimeout(5_000L) { failedJob!!.join() }

        val failedState = PolarRetrySyncCoordinator.stateFor(77L)
        assertFalse(failedState.isSyncing)
        assertEquals("Could not connect", failedState.errorMessage)

        shouldSucceed = true
        val retryJob = PolarRetrySyncCoordinator.startSync(
            context = context,
            workoutId = 77L,
            polarExerciseId = "verity:",
            failedMessage = "Could not connect"
        )
        withTimeout(5_000L) { retryJob!!.join() }

        val recoveredState = PolarRetrySyncCoordinator.stateFor(77L)
        assertFalse(recoveredState.isSyncing)
        assertNull(recoveredState.errorMessage)
    }

    @Test
    fun testStartSync_cancellationResetsSyncingWithoutFailureBanner() = runBlocking {
        PolarRetrySyncCoordinator.syncExecutorOverride = { _, _, _ ->
            throw CancellationException("Cancelled externally")
        }

        val job = PolarRetrySyncCoordinator.startSync(
            context = context,
            workoutId = 88L,
            polarExerciseId = "/exercises/1",
            failedMessage = "Failed"
        )
        withTimeout(5_000L) { job!!.join() }

        val state = PolarRetrySyncCoordinator.stateFor(88L)
        assertFalse(state.isSyncing)
        assertNull(state.errorMessage)
        assertNull(state.failureReason)
    }

    @Tst("TST-SET-121.6")
    @Test
    fun testStartSync_propagatesTypedFailureReasonsAndResolvesDistinctMessages_TST_SET_121_6() = runBlocking {
        val reasons = listOf(
            PolarSyncFailureReason.TRANSFER_TIMEOUT,
            PolarSyncFailureReason.PROTOCOL_ERROR,
            PolarSyncFailureReason.NO_RECORDING_FOUND,
            PolarSyncFailureReason.SENSOR_UNREACHABLE,
            PolarSyncFailureReason.UNKNOWN
        )

        for ((index, expectedReason) in reasons.withIndex()) {
            val workoutId = 300L + index
            PolarRetrySyncCoordinator.syncResultExecutorOverride = { _, _, _ ->
                PolarSyncResult.failure(expectedReason, "detail-$expectedReason")
            }

            val job = PolarRetrySyncCoordinator.startSync(
                context = context,
                workoutId = workoutId,
                polarExerciseId = "ATT_8473",
                failedMessage = "fallback-unreachable",
                errorMessageResolver = { reason -> "resolved:$reason" }
            )
            withTimeout(5_000L) { job!!.join() }

            val state = PolarRetrySyncCoordinator.stateFor(workoutId)
            assertFalse(state.isSyncing)
            assertEquals(expectedReason, state.failureReason)
            assertEquals("resolved:$expectedReason", state.errorMessage)
        }
    }

    @Tst("TST-SET-121.6")
    @Test
    fun testRecordStopTimeFailure_recordsTransferFailuresAndIgnoresUnreachable_TST_SET_121_6() {
        PolarRetrySyncCoordinator.recordStopTimeFailure(401L, PolarSyncFailureReason.TRANSFER_TIMEOUT)
        val timeoutState = PolarRetrySyncCoordinator.stateFor(401L)
        assertFalse(timeoutState.isSyncing)
        assertNull(timeoutState.errorMessage)
        assertEquals(PolarSyncFailureReason.TRANSFER_TIMEOUT, timeoutState.failureReason)

        PolarRetrySyncCoordinator.recordStopTimeFailure(402L, PolarSyncFailureReason.PROTOCOL_ERROR)
        assertEquals(PolarSyncFailureReason.PROTOCOL_ERROR, PolarRetrySyncCoordinator.stateFor(402L).failureReason)

        PolarRetrySyncCoordinator.recordStopTimeFailure(403L, PolarSyncFailureReason.SENSOR_UNREACHABLE)
        assertNull(PolarRetrySyncCoordinator.stateFor(403L).failureReason)

        PolarRetrySyncCoordinator.clearState(401L)
        assertNull(PolarRetrySyncCoordinator.stateFor(401L).failureReason)
    }

    @Tst("TST-SET-121.6")
    @Test
    fun testStartSync_thrownPftpOrTimeoutExceptionClassifiesWithoutBlamingUnreachable_TST_SET_121_6() = runBlocking {
        val pftpError = mockk<BlePsFtpUtils.PftpResponseError>(relaxed = true)
        every { pftpError.message } returns "Air packet lost! Error: 303"
        PolarRetrySyncCoordinator.syncResultExecutorOverride = { _, _, _ -> throw pftpError }

        val pftpJob = PolarRetrySyncCoordinator.startSync(
            context = context,
            workoutId = 501L,
            polarExerciseId = "ATT_501",
            failedMessage = "fallback",
            errorMessageResolver = { "msg:$it" }
        )
        withTimeout(5_000L) { pftpJob!!.join() }
        assertEquals(PolarSyncFailureReason.PROTOCOL_ERROR, PolarRetrySyncCoordinator.stateFor(501L).failureReason)
        assertEquals("msg:PROTOCOL_ERROR", PolarRetrySyncCoordinator.stateFor(501L).errorMessage)

        PolarRetrySyncCoordinator.syncResultExecutorOverride = { _, _, _ ->
            throw TimeoutException("PFTP read timed out")
        }
        val timeoutJob = PolarRetrySyncCoordinator.startSync(
            context = context,
            workoutId = 502L,
            polarExerciseId = "ATT_502",
            failedMessage = "fallback",
            errorMessageResolver = { "msg:$it" }
        )
        withTimeout(5_000L) { timeoutJob!!.join() }
        assertEquals(PolarSyncFailureReason.SENSOR_UNREACHABLE, PolarRetrySyncCoordinator.stateFor(502L).failureReason)
    }

    @Tst("TST-SET-121.6")
    @Test
    fun testStateMapBoundedEviction_evictsOldestIdleEntriesWhilePreservingInFlightSyncs_TST_SET_121_6() = runBlocking {
        val gate = CompletableDeferred<PolarSyncResult>()
        PolarRetrySyncCoordinator.syncResultExecutorOverride = { _, _, _ -> gate.await() }

        val inFlightJob = PolarRetrySyncCoordinator.startSync(
            context = context,
            workoutId = 1L,
            polarExerciseId = "ATT_IN_FLIGHT",
            failedMessage = "failed"
        )
        assertNotNull(inFlightJob)
        assertTrue(PolarRetrySyncCoordinator.stateFor(1L).isSyncing)

        val overflowCount = PolarRetrySyncCoordinator.MAX_STATE_ENTRIES + 12
        for (offset in 0 until overflowCount) {
            PolarRetrySyncCoordinator.recordStopTimeFailure(100L + offset, PolarSyncFailureReason.TRANSFER_TIMEOUT)
        }

        val snapshot = PolarRetrySyncCoordinator.states.value
        assertEquals(PolarRetrySyncCoordinator.MAX_STATE_ENTRIES, snapshot.size)
        assertTrue("Active in-flight sync entry must never be evicted", snapshot[1L]?.isSyncing == true)
        assertNull("Oldest idle stop-time failure must be evicted", snapshot[100L])
        assertEquals(
            PolarSyncFailureReason.TRANSFER_TIMEOUT,
            snapshot[100L + overflowCount - 1]?.failureReason
        )

        gate.complete(PolarSyncResult.SUCCESS)
        withTimeout(5_000L) { inFlightJob!!.join() }
        assertFalse(PolarRetrySyncCoordinator.stateFor(1L).isSyncing)
    }

    @Tst("TST-SET-148.3")
    @Test
    fun testPolarSyncFailureClassifier_isRecoverablePftpSequenceErrorDetectsDirectAndWrapped303_TST_SET_148_3() {
        val direct303 = mockk<com.polar.androidcommunications.api.ble.model.gatt.client.psftp.BlePsFtpUtils.PftpResponseError>(relaxed = true) {
            every { error } returns PolarSyncFailureClassifier.PFTP_ERROR_AIR_PACKET_LOST
            every { message } returns "Air packet lost! Error: 303"
        }
        assertTrue(PolarSyncFailureClassifier.isRecoverablePftpSequenceError(direct303))
        assertTrue(PolarSyncFailureClassifier.isRecoverablePftpSequenceError(RuntimeException("BDBleApiImpl wrapper", Exception(direct303))))
        assertTrue(PolarSyncFailureClassifier.isRecoverablePftpSequenceError(Exception("Air packet lost! Error: 303")))

        val non303 = mockk<com.polar.androidcommunications.api.ble.model.gatt.client.psftp.BlePsFtpUtils.PftpResponseError>(relaxed = true) {
            every { error } returns 103
            every { message } returns "NO_SUCH_FILE_OR_DIRECTORY"
        }
        assertFalse(PolarSyncFailureClassifier.isRecoverablePftpSequenceError(non303))
        assertFalse(PolarSyncFailureClassifier.isRecoverablePftpSequenceError(IllegalStateException("unrelated BLE error")))
    }
}
