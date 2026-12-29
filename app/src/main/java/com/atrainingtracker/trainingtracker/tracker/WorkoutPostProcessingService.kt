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

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Lightweight short-lived Foreground Service (`android:foregroundServiceType="shortService"`)
 * keeping post-workout Polar backfill, HRV/ERTS recomputation, and export finalization alive
 * when the user pockets the phone or switches apps after tapping Stop (`REQ-TRK-091.3`, `ATT-9154`).
 *
 * Requires zero new Android manifest permissions (strictly preserves `REQ-TRK-022` omission of
 * `FOREGROUND_SERVICE_CONNECTED_DEVICE`).
 */
open class WorkoutPostProcessingService : Service() {

    private var onCreateCalled: Boolean = false
    private var createdAtGeneration: Long = 0L
    private var handledStartCommand: Boolean = false
    private var ownedGeneration: Long = 0L

    @VisibleForTesting
    internal open fun performSuperOnCreate() {
        super.onCreate()
    }

    @VisibleForTesting
    internal open fun performSuperOnDestroy() {
        super.onDestroy()
    }

    @VisibleForTesting
    internal open fun getBuildVersionSdkInt(): Int = Build.VERSION.SDK_INT

    @VisibleForTesting
    internal open fun createNotificationManager(): WorkoutPostProcessingNotificationManager {
        return WorkoutPostProcessingNotificationManager(this)
    }

    @VisibleForTesting
    internal open fun promoteForeground(notificationId: Int, notification: Notification, fgsType: Int) {
        ServiceCompat.startForeground(this, notificationId, notification, fgsType)
    }

    @VisibleForTesting
    internal open fun demoteForeground() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    @VisibleForTesting
    internal open fun performStopSelf() {
        stopSelf()
    }

    @VisibleForTesting
    internal open fun performStopSelf(startId: Int) {
        stopSelf(startId)
    }

    @VisibleForTesting
    internal fun determineForegroundServiceType(): Int {
        return if (getBuildVersionSdkInt() >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE
        } else {
            0
        }
    }

    override fun onCreate() {
        performSuperOnCreate()
        synchronized(lifecycleLock) {
            onCreateCalled = true
            createdAtGeneration = maxOf(pendingFgsGeneration, nextGeneration)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun recordStartCommandEntryLocked(): Long {
        handledStartCommand = true
        clearExpiredPendingFgsLocked()
        if (pendingFgsGeneration > 0L) {
            ownedGeneration = maxOf(ownedGeneration, pendingFgsGeneration)
        }
        return pendingFgsGeneration
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            val pendingGen = synchronized(lifecycleLock) { recordStartCommandEntryLocked() }
            if (pendingGen > 0L && !tryPromoteForeground(startId, pendingGen)) {
                return START_NOT_STICKY
            }
            synchronized(lifecycleLock) {
                if (pendingGen > 0L && pendingFgsGeneration == pendingGen) {
                    clearPendingFgsLocked()
                }
                if (activeInstance === this || activeInstance == null) {
                    promotedFgsGeneration = 0L
                }
                stopRequestedForGeneration = 0L
            }
            demoteForeground()
            performStopSelf(startId)
            return START_NOT_STICKY
        }

        val gen = synchronized(lifecycleLock) { recordStartCommandEntryLocked() }
        if (!tryPromoteForeground(startId, gen)) {
            return START_NOT_STICKY
        }

        val shouldStopNow = synchronized(lifecycleLock) {
            val effectiveGen = if (gen > 0L) gen else ++nextGeneration
            ownedGeneration = maxOf(ownedGeneration, effectiveGen)
            if (gen > 0L && pendingFgsGeneration == gen) {
                clearPendingFgsLocked()
            }
            activeInstance = this
            val stopRequested = (gen > 0L && stopRequestedForGeneration >= gen) ||
                !WorkoutPostProcessingCoordinator.hasActiveWork()
            if (stopRequested) {
                promotedFgsGeneration = 0L
                if (gen > 0L && stopRequestedForGeneration >= gen) {
                    stopRequestedForGeneration = 0L
                }
            } else {
                promotedFgsGeneration = effectiveGen
            }
            stopRequested
        }
        if (shouldStopNow) {
            demoteForeground()
            performStopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun tryPromoteForeground(startId: Int, gen: Long): Boolean {
        return try {
            val notifManager = createNotificationManager()
            val progress = WorkoutPostProcessingCoordinator.getCurrentProgress()
            val initialStage = progress?.stage
                ?: WorkoutPostProcessingCoordinator.getCurrentStage()
                ?: WorkoutPostProcessingNotificationManager.PostProcessingStage.RECOMPUTE
            val initialCurrentStep = progress?.currentStep ?: 0
            val initialTotalSteps = progress?.totalSteps ?: 1
            val initialNotification = notifManager.buildProgressNotification(
                initialStage,
                initialCurrentStep,
                initialTotalSteps
            )
            promoteForeground(
                WorkoutPostProcessingNotificationManager.NOTIFICATION_ID_POST_PROCESSING,
                initialNotification,
                determineForegroundServiceType()
            )
            true
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to promote WorkoutPostProcessingService to foreground: ${t.message}")
            synchronized(lifecycleLock) {
                if (gen > 0L && pendingFgsGeneration == gen) {
                    clearPendingFgsLocked()
                    if (stopRequestedForGeneration == gen) {
                        stopRequestedForGeneration = 0L
                    }
                }
                if (activeInstance === this) {
                    promotedFgsGeneration = 0L
                }
            }
            performStopSelf(startId)
            false
        }
    }

    private fun shouldClearUnpromotedPendingLocked(): Boolean {
        if (handledStartCommand || activeInstance != null || pendingFgsGeneration <= 0L) {
            return false
        }
        return !onCreateCalled || pendingFgsGeneration <= createdAtGeneration
    }

    override fun onDestroy() {
        synchronized(lifecycleLock) {
            clearExpiredPendingFgsLocked()
            if (activeInstance === this) {
                activeInstance = null
                promotedFgsGeneration = 0L
                if (pendingFgsGeneration > 0L && pendingFgsGeneration <= ownedGeneration) {
                    clearPendingFgsLocked()
                    stopRequestedForGeneration = 0L
                }
            } else if (shouldClearUnpromotedPendingLocked()) {
                clearPendingFgsLocked()
                stopRequestedForGeneration = 0L
            }
        }
        performSuperOnDestroy()
    }

    /**
     * Android 14 (API 34) & Android 15/16+ `FOREGROUND_SERVICE_TYPE_SHORT_SERVICE` timeout
     * callback (1-argument overload invoked by the system for `shortService` FGS): cleanly stops
     * the foreground service without cancelling [WorkoutPostProcessingCoordinator]'s
     * `SupervisorJob + Dispatchers.IO` pipeline (`REQ-TRK-091.3`).
     */
    override fun onTimeout(startId: Int) {
        handleTimeout(startId, null)
    }

    /**
     * API 35+ typed foreground service timeout callback (2-argument overload): delegates to the
     * same clean FGS demotion path without cancelling [WorkoutPostProcessingCoordinator] (`REQ-TRK-091.3`).
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        handleTimeout(startId, fgsType)
    }

    private fun handleTimeout(startId: Int, fgsType: Int?) {
        Log.w(TAG, "shortService timeout reached (startId=$startId, fgsType=${fgsType ?: "shortService"}); demoting foreground cleanly")
        synchronized(lifecycleLock) {
            if (activeInstance === this || activeInstance == null) {
                promotedFgsGeneration = 0L
            }
        }
        try {
            demoteForeground()
        } catch (t: Throwable) {
            Log.w(TAG, "Error stopping foreground in onTimeout: ${t.message}")
        }
        performStopSelf()
    }

    companion object {
        private const val TAG = "WorkoutPostProcService"
        private const val NANOS_PER_MILLISECOND = 1_000_000L
        const val ACTION_START = "com.atrainingtracker.trainingtracker.tracker.ACTION_START_POST_PROCESSING"
        const val ACTION_STOP = "com.atrainingtracker.trainingtracker.tracker.ACTION_STOP_POST_PROCESSING"
        internal const val PENDING_FGS_TTL_MS = 15_000L

        @VisibleForTesting
        internal var monotonicClockMsProvider: () -> Long = { System.nanoTime() / NANOS_PER_MILLISECOND }

        // Strict lock DAG: WorkoutPostProcessingCoordinator.hostLock -> lifecycleLock -> stateLock.
        private val lifecycleLock = Any()
        private var nextGeneration: Long = 0L
        private var pendingFgsGeneration: Long = 0L
        private var pendingFgsTimestampMs: Long = 0L
        private var promotedFgsGeneration: Long = 0L
        private var stopRequestedForGeneration: Long = 0L
        private var activeInstance: WorkoutPostProcessingService? = null

        private fun clearPendingFgsLocked() {
            pendingFgsGeneration = 0L
            pendingFgsTimestampMs = 0L
        }

        private fun clearExpiredPendingFgsLocked() {
            val elapsedMs = monotonicClockMsProvider() - pendingFgsTimestampMs
            if (pendingFgsGeneration > 0L && elapsedMs >= PENDING_FGS_TTL_MS) {
                Log.w(TAG, "Clearing expired pending FGS generation $pendingFgsGeneration after ${elapsedMs}ms")
                clearPendingFgsLocked()
                stopRequestedForGeneration = 0L
            }
        }

        /**
         * Attempts to start [WorkoutPostProcessingService] as a foreground service, gracefully
         * returning `false` on `ForegroundServiceStartNotAllowedException` / `IllegalStateException`
         * so [WorkoutPostProcessingCoordinator] falls back to in-process execution (`REQ-TRK-091.3`).
         * Coalesces redundant starts when already promoted or pending (`REQ-TRK-095.2`).
         */
        @JvmStatic
        fun startForPostProcessing(
            context: Context,
            intentFactory: (Context) -> Intent = { ctx ->
                Intent(ctx, WorkoutPostProcessingService::class.java).apply {
                    action = ACTION_START
                }
            },
            starter: (Context, Intent) -> Unit = { ctx, intent ->
                ContextCompat.startForegroundService(ctx, intent)
            }
        ): Boolean {
            val appContext = context.applicationContext ?: context
            synchronized(lifecycleLock) {
                clearExpiredPendingFgsLocked()
                if ((promotedFgsGeneration > 0L && activeInstance != null) || pendingFgsGeneration > 0L) {
                    stopRequestedForGeneration = 0L
                    return true
                }
                return try {
                    val intent = intentFactory(appContext)
                    starter(appContext, intent)
                    pendingFgsGeneration = ++nextGeneration
                    pendingFgsTimestampMs = monotonicClockMsProvider()
                    stopRequestedForGeneration = 0L
                    true
                } catch (e: IllegalStateException) {
                    Log.w(TAG, "Foreground service start disallowed; falling back to in-process post-processing: ${e.message}")
                    false
                } catch (e: SecurityException) {
                    Log.w(TAG, "Foreground service start disallowed; falling back to in-process post-processing: ${e.message}")
                    false
                } catch (e: Throwable) {
                    Log.w(TAG, "Unexpected error starting WorkoutPostProcessingService; falling back in-process: ${e.message}")
                    false
                }
            }
        }

        /**
         * Stops [WorkoutPostProcessingService] once the post-processing queue has drained.
         * Defers shutdown while `startForegroundService()` has not yet executed `startForeground()`
         * and serializes `stopService()` under [lifecycleLock] so concurrent starts cannot race
         * (`REQ-TRK-095.2`, `REQ-STB-036.2`).
         */
        @JvmStatic
        @JvmOverloads
        fun stopIfRunning(
            context: Context,
            intentFactory: (Context) -> Intent = { ctx ->
                Intent(ctx, WorkoutPostProcessingService::class.java)
            },
            stopper: (Context, Intent) -> Unit = { ctx, intent ->
                ctx.stopService(intent)
            }
        ) {
            val appContext = context.applicationContext ?: context
            synchronized(lifecycleLock) {
                clearExpiredPendingFgsLocked()
                if (pendingFgsGeneration > 0L) {
                    stopRequestedForGeneration = pendingFgsGeneration
                } else if (promotedFgsGeneration > 0L) {
                    promotedFgsGeneration = 0L
                    stopRequestedForGeneration = 0L
                    try {
                        stopper(appContext, intentFactory(appContext))
                    } catch (t: Throwable) {
                        Log.w(TAG, "Non-fatal error stopping WorkoutPostProcessingService: ${t.message}")
                    }
                }
            }
        }

        @VisibleForTesting
        internal fun resetLifecycleStateForTesting() {
            synchronized(lifecycleLock) {
                nextGeneration = 0L
                clearPendingFgsLocked()
                promotedFgsGeneration = 0L
                stopRequestedForGeneration = 0L
                activeInstance = null
                monotonicClockMsProvider = { System.nanoTime() / NANOS_PER_MILLISECOND }
            }
        }
    }
}
