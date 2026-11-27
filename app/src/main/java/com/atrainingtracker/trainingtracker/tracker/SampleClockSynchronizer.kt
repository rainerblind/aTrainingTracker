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
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService

/**
 * Coordinates single-authority 1-Hz sampling between [com.atrainingtracker.banalservice.devices.ClockDevice]
 * and [TrackerService] (`REQ-TRK-099.2`, `REQ-TRK-099.3`, `ATT-9788`).
 *
 * Owns the active-sampling latch, idempotent fault-isolated [ClockTickListener] attach/detach,
 * non-blocking dispatch onto [TrackerService]'s single-threaded scheduler, and atomic snapshot
 * plus capture-time UTC `Samples.TIME` application.
 */
class SampleClockSynchronizer(
    private val schedulerProvider: () -> ScheduledExecutorService,
    private val isStoppingProvider: () -> Boolean,
    private val onSamplingTick: ClockTickListener
) {
    @Volatile
    var isSamplingActive: Boolean = false
        private set

    private val pendingInitLock = Any()
    private var trackedInitFuture: CompletableFuture<Void>? = null
    private var pendingInitQueue: ArrayDeque<Pair<Runnable, (Throwable) -> Unit>>? = null

    internal val clockTickListener: ClockTickListener = ClockTickListener { snapshot ->
        enqueueTick(snapshot)
    }

    /**
     * Enqueues a DB write strictly FIFO onto [dbExecutor] once [initFuture] completes, avoiding
     * `CompletableFuture.thenAcceptAsync`'s LIFO completion-stack inversion during startup bursts
     * (`REQ-TRK-099.3`, `ATT-9788`).
     */
    fun enqueueAfterInit(
        initFuture: CompletableFuture<Void>,
        dbExecutor: Executor,
        task: Runnable,
        onInitFailure: java.util.function.Consumer<Throwable>
    ) {
        var registerDrain = false
        var deferredFailure: Throwable? = null
        var drainedFailures: List<Pair<(Throwable) -> Unit, Throwable>> = emptyList()
        synchronized(pendingInitLock) {
            if (!initFuture.isDone) {
                if (trackedInitFuture !== initFuture || pendingInitQueue == null) {
                    trackedInitFuture = initFuture
                    pendingInitQueue = ArrayDeque()
                    registerDrain = true
                }
                pendingInitQueue!!.addLast(task to { ex -> onInitFailure.accept(ex) })
            } else {
                val initError = extractCompletionError(initFuture)
                drainedFailures = drainPendingLocked(initFuture, dbExecutor, initError)
                if (initError != null) {
                    deferredFailure = initError
                } else {
                    dbExecutor.execute(task)
                }
            }
        }
        for ((onFailure, err) in drainedFailures) {
            onFailure(err)
        }
        deferredFailure?.let { onInitFailure.accept(it) }
        if (registerDrain) {
            initFuture.whenComplete { _, ex ->
                drainPendingInitQueue(initFuture, dbExecutor, ex)
            }
        }
    }

    private fun drainPendingInitQueue(
        initFuture: CompletableFuture<Void>,
        dbExecutor: Executor,
        initError: Throwable?
    ) {
        val drainedFailures = synchronized(pendingInitLock) {
            drainPendingLocked(initFuture, dbExecutor, initError)
        }
        for ((onFailure, err) in drainedFailures) {
            onFailure(err)
        }
    }

    private fun drainPendingLocked(
        initFuture: CompletableFuture<Void>,
        dbExecutor: Executor,
        initError: Throwable?
    ): List<Pair<(Throwable) -> Unit, Throwable>> {
        if (trackedInitFuture !== initFuture) return emptyList()
        val queue = pendingInitQueue
        pendingInitQueue = null
        trackedInitFuture = null
        if (queue == null || queue.isEmpty()) return emptyList()
        if (initError != null) {
            return queue.map { (_, onFailure) -> onFailure to initError }
        }
        for ((queuedTask, _) in queue) {
            dbExecutor.execute(queuedTask)
        }
        return emptyList()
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
