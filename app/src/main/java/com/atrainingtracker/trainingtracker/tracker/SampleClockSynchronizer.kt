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

import android.content.ContentValues
import android.util.Log
import com.atrainingtracker.banalservice.BANALService.BANALServiceComm
import com.atrainingtracker.banalservice.devices.ClockTickListener
import com.atrainingtracker.banalservice.devices.ClockTickSnapshot
import com.atrainingtracker.banalservice.devices.SampleUtcTimestampFormatter
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import java.util.IdentityHashMap
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService

/**
 * Coordinates single-authority 1-Hz sampling between [com.atrainingtracker.banalservice.devices.ClockDevice]
 * and [TrackerService] (`REQ-TRK-099.2`, `REQ-TRK-099.3`, `REQ-STB-034.4`, `ATT-9788`, `ATT-9942`).
 *
 * Owns the active-sampling latch, idempotent fault-isolated [ClockTickListener] attach/detach,
 * non-blocking dispatch onto [TrackerService]'s single-threaded scheduler, per-future lock-free
 * FIFO DB initialization barriers, and atomic snapshot plus capture-time UTC `Samples.TIME` application.
 */
class SampleClockSynchronizer(
    private val schedulerProvider: () -> ScheduledExecutorService,
    private val isStoppingProvider: () -> Boolean,
    private val onSamplingTick: ClockTickListener
) {
    private data class PendingInitEntry(
        val task: Runnable,
        val dbExecutor: Executor,
        val onInitFailure: (Throwable) -> Unit
    )

    private class PendingInitBucket {
        val queue: ArrayDeque<PendingInitEntry> = ArrayDeque()
        var draining: Boolean = false
        var completionError: Throwable? = null
    }

    @Volatile
    var isSamplingActive: Boolean = false
        private set

    private val pendingInitLock = Any()
    private val pendingInitBuckets = IdentityHashMap<CompletableFuture<Void>, PendingInitBucket>()

    internal val clockTickListener: ClockTickListener = ClockTickListener { snapshot ->
        enqueueTick(snapshot)
    }

    /**
     * Enqueues a DB write strictly FIFO onto [dbExecutor] once [initFuture] completes, keyed per
     * [CompletableFuture] reference so overlapping futures never orphan queued tasks, and
     * executing [dbExecutor] / [onInitFailure] strictly outside [pendingInitLock] with
     * [RejectedExecutionException] protection (`REQ-TRK-099.3`, `REQ-STB-034.4`, `ATT-9788`, `ATT-9942`).
     */
    fun enqueueAfterInit(
        initFuture: CompletableFuture<Void>,
        dbExecutor: Executor,
        task: Runnable,
        onInitFailure: java.util.function.Consumer<Throwable>
    ) {
        val failureFn: (Throwable) -> Unit = { ex -> onInitFailure.accept(ex) }
        var registerDrain = false
        var bucketToDrain: PendingInitBucket? = null
        var directError: Throwable? = null
        var directExecution = false

        synchronized(pendingInitLock) {
            if (!initFuture.isDone) {
                val existing = pendingInitBuckets[initFuture]
                val bucket = if (existing != null) {
                    existing
                } else {
                    registerDrain = true
                    PendingInitBucket().also { pendingInitBuckets[initFuture] = it }
                }
                bucket.queue.addLast(PendingInitEntry(task, dbExecutor, failureFn))
            } else {
                val existing = pendingInitBuckets[initFuture]
                if (existing != null) {
                    existing.queue.addLast(PendingInitEntry(task, dbExecutor, failureFn))
                    if (!existing.draining) {
                        existing.draining = true
                        existing.completionError = extractCompletionError(initFuture)
                        bucketToDrain = existing
                    }
                } else {
                    directError = extractCompletionError(initFuture)
                    directExecution = (directError == null)
                }
            }
        }

        if (registerDrain) {
            initFuture.whenComplete { _, ex ->
                drainPendingInitQueue(initFuture, ex)
            }
        } else if (bucketToDrain != null) {
            drainBucketLoop(initFuture, bucketToDrain)
        } else if (directError != null) {
            invokeFailureSafely(failureFn, directError)
        } else if (directExecution) {
            executeSafely(dbExecutor, task, failureFn)
        }
    }

    private fun drainPendingInitQueue(
        initFuture: CompletableFuture<Void>,
        initError: Throwable?
    ) {
        val bucketToDrain = synchronized(pendingInitLock) {
            val bucket = pendingInitBuckets[initFuture]
            if (bucket == null || bucket.draining) {
                null
            } else {
                bucket.draining = true
                bucket.completionError = initError ?: extractCompletionError(initFuture)
                bucket
            }
        }
        if (bucketToDrain != null) {
            drainBucketLoop(initFuture, bucketToDrain)
        }
    }

    private fun drainBucketLoop(
        initFuture: CompletableFuture<Void>,
        bucket: PendingInitBucket
    ) {
        var finishedCleanly = false
        try {
            while (true) {
                val nextEntry: PendingInitEntry?
                val initError: Throwable?
                synchronized(pendingInitLock) {
                    nextEntry = bucket.queue.removeFirstOrNull()
                    initError = bucket.completionError
                    if (nextEntry == null) {
                        bucket.draining = false
                        pendingInitBuckets.remove(initFuture)
                        finishedCleanly = true
                    }
                }
                if (nextEntry == null) {
                    break
                }
                dispatchEntryOutsideLock(nextEntry, initError)
            }
        } finally {
            if (!finishedCleanly) {
                synchronized(pendingInitLock) {
                    bucket.draining = false
                    if (bucket.queue.isEmpty()) {
                        pendingInitBuckets.remove(initFuture)
                    }
                }
            }
        }
    }

    private fun dispatchEntryOutsideLock(
        entry: PendingInitEntry,
        initError: Throwable?
    ) {
        if (initError != null) {
            invokeFailureSafely(entry.onInitFailure, initError)
        } else {
            executeSafely(entry.dbExecutor, entry.task, entry.onInitFailure)
        }
    }

    private fun extractCompletionError(initFuture: CompletableFuture<Void>): Throwable? {
        if (!initFuture.isCompletedExceptionally) return null
        return try {
            initFuture.getNow(null)
            null
        } catch (ex: CompletionException) {
            ex.cause ?: ex
        } catch (ex: CancellationException) {
            ex
        }
    }

    /** Marks sampling active and attaches the clock tick listener if [banalService] is bound. */
    fun startSampling(banalService: BANALServiceComm?) {
        isSamplingActive = true
        attach(banalService)
    }

    /** Marks sampling inactive and detaches the clock tick listener from [banalService]. */
    fun stopSampling(banalService: BANALServiceComm?) {
        isSamplingActive = false
        detach(banalService)
    }

    /**
     * Attaches the clock tick listener at the end of `onServiceConnected()` strictly when
     * sampling is active and the service is not stopping (`REQ-TRK-099.2`).
     */
    fun onServiceConnected(banalService: BANALServiceComm?, isStopping: Boolean) {
        if (isSamplingActive && !isStopping) {
            attach(banalService)
        }
    }

    /** Detaches the clock tick listener when `BANALService` disconnects. */
    fun onServiceDisconnected(banalService: BANALServiceComm?) {
        detach(banalService)
    }

    /** Fault-isolated idempotent listener attachment. */
    fun attach(banalService: BANALServiceComm?) {
        if (banalService == null) return
        try {
            banalService.addClockTickListener(clockTickListener)
        } catch (t: Throwable) {
            Log.w(TAG, "Error attaching ClockTickListener to BANALService", t)
        }
    }

    /** Fault-isolated idempotent listener detachment. */
    fun detach(banalService: BANALServiceComm?) {
        if (banalService == null) return
        try {
            banalService.removeClockTickListener(clockTickListener)
        } catch (t: Throwable) {
            Log.w(TAG, "Error detaching ClockTickListener from BANALService", t)
        }
    }

    private fun enqueueTick(snapshot: ClockTickSnapshot) {
        if (!isSamplingActive || isStoppingProvider()) return
        val scheduler = schedulerProvider()
        if (scheduler.isShutdown) return
        try {
            scheduler.execute {
                if (!isStoppingProvider()) {
                    onSamplingTick.onClockTick(snapshot)
                }
            }
        } catch (e: RejectedExecutionException) {
            Log.w(TAG, "Sampling scheduler shut down concurrently; dropping clock tick #${snapshot.tickSequence}", e)
        }
    }

    companion object {
        private const val TAG = "SampleClockSynchronizer"

        /**
         * Dispatches [task] onto [executor] catching [RejectedExecutionException] cleanly and
         * routing rejections to [onRejected] (`REQ-STB-034.4`, `ATT-9942`).
         */
        @JvmStatic
        fun executeSafely(
            executor: Executor?,
            task: Runnable,
            onRejected: java.util.function.Consumer<Throwable>
        ) {
            executeSafely(executor, task) { ex -> onRejected.accept(ex) }
        }

        internal fun executeSafely(
            executor: Executor?,
            task: Runnable,
            onRejected: (Throwable) -> Unit
        ) {
            if (executor == null) {
                invokeFailureSafely(onRejected, RejectedExecutionException("Executor is null"))
                return
            }
            try {
                executor.execute(task)
            } catch (ex: RejectedExecutionException) {
                Log.w(TAG, "Executor shut down; skipping queued task", ex)
                invokeFailureSafely(onRejected, ex)
            }
        }

        @JvmStatic
        fun submitSafely(
            executor: ExecutorService?,
            task: Runnable,
            onRejected: java.util.function.Consumer<Throwable>
        ) {
            if (executor == null) {
                invokeFailureSafely({ ex -> onRejected.accept(ex) }, RejectedExecutionException("Executor is null"))
                return
            }
            try {
                executor.submit(task)
            } catch (ex: RejectedExecutionException) {
                Log.w(TAG, "Executor shut down; skipping submitted task", ex)
                invokeFailureSafely({ err -> onRejected.accept(err) }, ex)
            }
        }

        /**
         * Dispatches [task] onto [executor], falling back to inline execution if [executor] is null
         * or shut down concurrently (`REQ-STB-034.4`, `ATT-9942`).
         */
        @JvmStatic
        fun executeOrRunInline(executor: Executor?, task: Runnable) {
            if (executor == null) {
                task.run()
                return
            }
            try {
                executor.execute(task)
            } catch (ex: RejectedExecutionException) {
                Log.w(TAG, "Executor shut down; executing task inline", ex)
                task.run()
            }
        }

        @Suppress("TooGenericExceptionCaught")
        private fun invokeFailureSafely(onFailure: (Throwable) -> Unit, error: Throwable) {
            try {
                onFailure(error)
            } catch (callbackError: Throwable) {
                Log.w(TAG, "Error inside enqueueAfterInit failure callback", callbackError)
            }
        }

        /**
         * Stamps explicit capture-time UTC `Samples.TIME` (`yyyy-MM-dd HH:mm:ss`) onto
         * [samplingValues] and, when [clockSnapshot] is non-null, atomically applies the 4
         * clock columns (`TIME_TOTAL`, `TIME_ACTIVE`, `TIME_LAP`, `TIME_OF_DAY`) and summary
         * totals while preserving `LAP_NR` untouched for `REQ-TRK-096`.
         */
        @JvmStatic
        fun applyToSample(
            clockSnapshot: ClockTickSnapshot?,
            samplingValues: ContentValues,
            summaryValues: ContentValues,
            fallbackCaptureWallTimeMs: Long
        ) {
            val utcTimestamp = clockSnapshot?.sampleUtcTimestamp
                ?: SampleUtcTimestampFormatter.formatUtcTimestamp(fallbackCaptureWallTimeMs)
            samplingValues.put(WorkoutSamplesDbHelper.TIME, utcTimestamp)
            if (clockSnapshot != null) {
                samplingValues.put(SensorType.TIME_TOTAL.name, clockSnapshot.timeTotalSeconds)
                samplingValues.put(SensorType.TIME_ACTIVE.name, clockSnapshot.timeActiveSeconds)
                samplingValues.put(SensorType.TIME_LAP.name, clockSnapshot.timeLapSeconds)
                samplingValues.put(SensorType.TIME_OF_DAY.name, clockSnapshot.timeOfDayFormatted)
                summaryValues.put(WorkoutSummaries.TIME_TOTAL_s, clockSnapshot.timeTotalSeconds)
                summaryValues.put(WorkoutSummaries.TIME_ACTIVE_s, clockSnapshot.timeActiveSeconds)
            }
        }
    }
}
