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

package com.atrainingtracker.banalservice.devices.raw

import android.util.Log
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawTelemetryRecorder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Non-blocking handle for an active raw telemetry sidecar session detached in `endWorkout()`
 * and finalized in `WorkoutPostProcessingCoordinator` Step 0 (`REQ-TRK-109.1`).
 */
class DetachedRawSidecarHandle(
    val family: String,
    val fileBaseName: String,
    private val completion: CompletableDeferred<Unit>,
    private val forceCancelOnTimeout: () -> Unit
) {
    /** Suspends until `writeJob` completes; timeout cancels only `scope`, never draining barriers. */
    suspend fun awaitFinalization(timeoutMs: Long = ASYNC_FINALIZE_TIMEOUT_MS): Boolean {
        val done = withTimeoutOrNull(timeoutMs) { completion.await(); true }
        if (done == null) {
            runCatching { Log.w(TAG, "Timed out (${timeoutMs}ms) finalizing $family sidecar for $fileBaseName") }
            runCatching { forceCancelOnTimeout() }
            return false
        }
        return true
    }

    val isCompleted: Boolean get() = completion.isCompleted

    companion object {
        private const val TAG = "RawSidecarFinalHandle"
        const val ASYNC_FINALIZE_TIMEOUT_MS: Long = 60_000L

        /** Wires a detached IO [writeJob] so completion owns cleanup exactly once (`REQ-TRK-109.1`). */
        @Suppress("TooGenericExceptionCaught")
        internal fun fromWriteJob(
            family: String,
            fileBaseName: String,
            writeJob: Job?,
            onComplete: () -> Unit,
            forceCancelOnTimeout: () -> Unit
        ): DetachedRawSidecarHandle {
            val completion = CompletableDeferred<Unit>()
            val cleaned = AtomicBoolean(false)
            val finish: () -> Unit = {
                if (cleaned.compareAndSet(false, true)) {
                    try { onComplete() } catch (t: Throwable) {
                        runCatching { Log.w(TAG, "Cleanup error for $family ($fileBaseName): ${t.message}") }
                    } finally { completion.complete(Unit) }
                }
            }
            if (writeJob != null) writeJob.invokeOnCompletion { finish() } else finish()
            return DetachedRawSidecarHandle(family, fileBaseName, completion, forceCancelOnTimeout)
        }
    }
}

/**
 * Immutable batch of detached raw telemetry sidecar handles awaited in parallel during
 * `WorkoutPostProcessingCoordinator` Step 0 before Polar backfill, ERTS, and export (`REQ-TRK-109`).
 */
class RawSidecarFinalizationBatch(val handles: List<DetachedRawSidecarHandle>) {
    val isEmpty: Boolean get() = handles.isEmpty()

    suspend fun awaitAll(timeoutMs: Long = DetachedRawSidecarHandle.ASYNC_FINALIZE_TIMEOUT_MS): Boolean {
        if (handles.isEmpty()) return true
        return coroutineScope {
            handles.map { async { it.awaitFinalization(timeoutMs) } }.awaitAll().all { it }
        }
    }

    companion object {
        private const val TAG = "RawSidecarFinalBatch"
        private const val INITIAL_FAMILY_CAPACITY = 3

        @JvmStatic
        fun detachAllActiveSessions(): RawSidecarFinalizationBatch {
            val detached = ArrayList<DetachedRawSidecarHandle>(INITIAL_FAMILY_CAPACITY)
            detachSafely("Polar") { PolarRawTelemetryRecorder.detachActiveSessionForAsyncFinalization() }
                ?.let { detached.add(it) }
            detachSafely("Smartphone") { SmartphoneRawTelemetryRecorder.detachActiveSessionForAsyncFinalization() }
                ?.let { detached.add(it) }
            detachSafely("Radar") { RadarRawTelemetryRecorder.detachActiveSessionForAsyncFinalization() }
                ?.let { detached.add(it) }
            return RawSidecarFinalizationBatch(detached)
        }

        @Suppress("TooGenericExceptionCaught")
        private inline fun detachSafely(family: String, action: () -> DetachedRawSidecarHandle?) = try {
            action()
        } catch (t: Throwable) {
            runCatching { Log.w(TAG, "Error detaching $family raw telemetry session: ${t.message}") }
            null
        }
    }
}
