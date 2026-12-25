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
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarH10OfflineController
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawTelemetryPruner
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarVeritySenseOfflineController
import com.atrainingtracker.banalservice.devices.raw.RawSidecarFinalizationBatch
import com.atrainingtracker.banalservice.odometry.MultisportTelemetryAnchor
import com.atrainingtracker.trainingtracker.database.ErtsPostWorkoutRecomputer
import com.atrainingtracker.trainingtracker.database.hrv.HrvPostWorkoutRecomputer
import com.atrainingtracker.trainingtracker.exporter.ExportManager
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.tracker.WorkoutPostProcessingNotificationManager.PostProcessingStage
import com.atrainingtracker.trainingtracker.tracker.model.PostProcessingExportDeferralBridge
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Coordinates decoupled asynchronous stop-workout post-processing (Polar H10/Verity Sense offline
 * backfill, HRV/ERTS recomputation, reactive repository refresh, and ordered export finalization)
 * without blocking `TrackerService.endWorkout()` -> `EditWorkoutScreen` navigation (`REQ-TRK-091`).
 */
object WorkoutPostProcessingCoordinator {

    private const val TAG = "WorkoutPostProcCoord"
    private const val TESTING_RESET_DRAIN_TIMEOUT_MS = 2_000L

    /**
     * Immutable per-workout snapshot captured synchronously in `TrackerService.endWorkout()`
     * before `TRACKING_FINISHED_INTENT` is broadcast (`REQ-TRK-091.1`).
     */
    data class PostProcessingRequest @JvmOverloads constructor(
        val workoutId: Long,
        val baseFileName: String?,
        val h10Armed: Boolean,
        val h10StartMs: Long,
        val h10ArmedToken: Long,
        val verityArmed: Boolean,
        val verityStartMs: Long,
        val verityArmedToken: Long,
        val ertsEnabled: Boolean,
        val workoutEndMs: Long = 0L,
        val trimToAnchor: MultisportTelemetryAnchor? = null,
        val physiologyRecomputePending: Boolean = false,
        val banalSportType: BSportType = BSportType.UNKNOWN,
        val userSelectedSportType: BSportType? = null,
        val userSelectedSportTypeId: Long = -1L,
        val metadataDeferredToPostTrim: Boolean = false,
        val rawSidecarBatch: RawSidecarFinalizationBatch? = null
    )

    /**
     * Injectable execution boundary for deterministic pure-JVM unit testing
     * (`TST-TRK-091`, `TST-TRK-093`, `TST-WKO-041`, `TST-TRK-109`).
     */
    interface PostProcessingSteps {
        suspend fun finalizeRawSidecars(context: Context, request: PostProcessingRequest): Boolean =
            request.rawSidecarBatch?.awaitAll() ?: true
        fun pruneExpiredRawSidecars(context: Context) = Unit
        suspend fun runPolarH10Backfill(context: Context, request: PostProcessingRequest): Boolean
        suspend fun runPolarVerityBackfill(context: Context, request: PostProcessingRequest): Boolean
        suspend fun runCarDriveTailTrim(context: Context, request: PostProcessingRequest): Boolean = false
        suspend fun runPhysiologyRecompute(context: Context, request: PostProcessingRequest): Boolean = true
        suspend fun runHrvRecompute(context: Context, workoutId: Long): Boolean
        suspend fun runErtsRecompute(context: Context, workoutId: Long): Boolean
        suspend fun reloadWorkout(context: Context, workoutId: Long)
        suspend fun markExportWorkoutFinished(context: Context, baseFileName: String)
        suspend fun loadFreshWorkoutForExport(context: Context, workoutId: Long): WorkoutData?
        suspend fun triggerDeferredExport(context: Context, workoutData: WorkoutData)
    }

    /**
     * Injectable foreground service and notification controller for deterministic testing.
     */
    interface HostController {
        fun startForegroundHost(context: Context): Boolean
        fun stopForegroundHost(context: Context)
        fun onStageStarted(context: Context, stage: PostProcessingStage, currentStep: Int, totalSteps: Int)
        fun onBatchCompleted(context: Context, hadWarning: Boolean)
    }

    private object DefaultPostProcessingSteps : PostProcessingSteps {
        override suspend fun finalizeRawSidecars(context: Context, request: PostProcessingRequest): Boolean =
            request.rawSidecarBatch?.awaitAll() ?: true

        override fun pruneExpiredRawSidecars(context: Context) {
            PolarRawTelemetryPruner.pruneExpiredSidecarsAsync(context)
        }

        override suspend fun runPolarH10Backfill(context: Context, request: PostProcessingRequest): Boolean {
            val baseName = request.baseFileName ?: return false
            val effectiveEndMs = resolveEffectivePolarEndTimeMs(request)
            return PolarH10OfflineController.stopAndBackfillWorkout(
                context = context,
                workoutId = request.workoutId,
                baseFileName = baseName,
                startTimeMs = request.h10StartMs,
                showOwnNotification = false,
                expectedArmedToken = request.h10ArmedToken,
                endTimeMs = effectiveEndMs,
                runPostBackfillRecompute = false
            )
        }

        override suspend fun runCarDriveTailTrim(context: Context, request: PostProcessingRequest): Boolean {
            val anchor = request.trimToAnchor ?: return false
            return VehicleDrivingStopTrimCoordinator.executeTailTrim(
                context = context,
                workoutId = request.workoutId,
                anchor = anchor,
                metadataHints = PostWorkoutFinalizer.PostTrimMetadataHints(
                    banalSportType = request.banalSportType,
                    userSelectedSportType = request.userSelectedSportType,
                    userSelectedSportTypeId = request.userSelectedSportTypeId,
                    deferredFromEndWorkout = request.metadataDeferredToPostTrim
                )
            )
        }

        override suspend fun runPolarVerityBackfill(context: Context, request: PostProcessingRequest): Boolean {
            val baseName = request.baseFileName ?: return false
            return PolarVeritySenseOfflineController.stopAndBackfillWorkout(
                context = context,
                workoutId = request.workoutId,
                baseFileName = baseName,
                startTimeMs = request.verityStartMs,
                showOwnNotification = false,
                expectedArmedToken = request.verityArmedToken
            )
        }

        override suspend fun runPhysiologyRecompute(context: Context, request: PostProcessingRequest): Boolean =
            PostWorkoutPhysiologyRecomputer.recomputeAfterHrBackfill(context, request.workoutId, request.baseFileName)
        override suspend fun runHrvRecompute(context: Context, workoutId: Long): Boolean =
            HrvPostWorkoutRecomputer.recomputeWorkout(context, workoutId)
        override suspend fun runErtsRecompute(context: Context, workoutId: Long): Boolean =
            ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId)
        override suspend fun reloadWorkout(context: Context, workoutId: Long) {
            WorkoutRepository.getInstance(context).reloadWorkoutData(workoutId)
        }
        override suspend fun markExportWorkoutFinished(context: Context, baseFileName: String) {
            ExportManager(context).workoutFinished(baseFileName)
        }
        override suspend fun loadFreshWorkoutForExport(context: Context, workoutId: Long): WorkoutData? =
            WorkoutRepository.getInstance(context).loadFreshWorkoutForExport(workoutId)
        override suspend fun triggerDeferredExport(context: Context, workoutData: WorkoutData) {
            ExportManager(context).exportWorkout(workoutData)
        }
    }

    private object DefaultHostController : HostController {
        override fun startForegroundHost(context: Context): Boolean {
            return WorkoutPostProcessingService.startForPostProcessing(context)
        }

        override fun stopForegroundHost(context: Context) {
            WorkoutPostProcessingService.stopIfRunning(context)
        }

        override fun onStageStarted(
            context: Context,
            stage: PostProcessingStage,
            currentStep: Int,
            totalSteps: Int
        ) {
            try {
                WorkoutPostProcessingNotificationManager(context).showStageProgress(stage, currentStep, totalSteps)
            } catch (t: Throwable) {
                safeLogWarn("Non-fatal notification update error for stage $stage: ${t.message}")
            }
        }

        override fun onBatchCompleted(context: Context, hadWarning: Boolean) {
            try {
                val manager = WorkoutPostProcessingNotificationManager(context)
                if (hadWarning) {
                    manager.showWarningNotification()
                } else {
                    manager.cancelNotification()
                }
            } catch (t: Throwable) {
                safeLogWarn("Non-fatal notification completion error: ${t.message}")
            }
        }
    }

    /**
     * Immutable active progress snapshot for `WorkoutPostProcessingService.onStartCommand()`
     * so FGS promotion renders real step progress instead of resetting to `0/1` (`REQ-TRK-091.3`).
     */
    data class StageProgress(
        val stage: PostProcessingStage,
        val currentStep: Int,
        val totalSteps: Int
    )

    /**
     * Atomic deferred-export decision consumed under [stateLock] when a workout completes
     * post-processing, preserving transient per-workout `syncToHealthConnect` toggles that are
     * not stored in SQLite (`REQ-TRK-091.2`).
     */
    internal data class DeferredExportDecision(
        val pending: Boolean,
        val syncToHealthConnect: Boolean?
    )

    private data class QueuedJob(
        val appContext: Context,
        val request: PostProcessingRequest
    )

    // Strict lock ordering: hostLock -> stateLock (NEVER stateLock -> hostLock, and NEVER held across I/O stages).
    private val hostLock = Any()
    private val stateLock = Any()
    private val activeWorkouts = mutableSetOf<Long>()
    private val markedInProcess = mutableSetOf<Long>()
    private val deferredExportWorkouts = mutableMapOf<Long, Boolean?>()
    private val pendingQueue = ArrayDeque<QueuedJob>()
    private var isDraining = false
    private val hasAttemptedStartupRecovery = AtomicBoolean(false)

    @Volatile
    private var lastAppContext: Context? = null

    @Volatile
    private var currentStage: PostProcessingStage? = null

    @Volatile
    private var currentProgress: StageProgress? = null

    @VisibleForTesting
    internal var dispatcher: CoroutineDispatcher = Dispatchers.IO

    @VisibleForTesting
    internal var stepsOverride: PostProcessingSteps? = null

    @VisibleForTesting
    internal var hostControllerOverride: HostController? = null

    @VisibleForTesting
    internal var pendingStoreOverride: PostProcessingPendingStoreContract? = null

    @VisibleForTesting
    internal var workoutExistsOverride: ((Context, Long) -> Boolean)? = null

    @VisibleForTesting
    internal var enqueueHookForTesting: ((Context, PostProcessingRequest) -> Boolean)? = null

    @Volatile
    private var supervisorJob: CompletableJob = SupervisorJob()

    init {
        PostProcessingExportDeferralBridge.register(::deferExportIfPostProcessing)
    }

    private fun activeSteps(): PostProcessingSteps = stepsOverride ?: DefaultPostProcessingSteps

    private fun activeHost(): HostController = hostControllerOverride ?: DefaultHostController

    private fun activePendingStore(): PostProcessingPendingStoreContract =
        pendingStoreOverride ?: PostProcessingPendingStore

    private fun workoutExistsInDb(context: Context, workoutId: Long): Boolean {
        workoutExistsOverride?.let { return it(context, workoutId) }
        return try {
            WorkoutRepository.getInstance(context).getBaseFileName(workoutId) != null
        } catch (_: Throwable) {
            true
        }
    }

    @JvmStatic
    fun getCurrentStage(): PostProcessingStage? = currentStage

    @JvmStatic
    fun getCurrentProgress(): StageProgress? = currentProgress

    @JvmStatic
    fun isPostProcessingActive(workoutId: Long): Boolean = synchronized(stateLock) {
        workoutId in activeWorkouts
    }

    @JvmStatic
    fun hasActiveWork(): Boolean = synchronized(stateLock) {
        hasActiveWorkLocked()
    }

    private fun hasActiveWorkLocked(): Boolean {
        return activeWorkouts.isNotEmpty() || pendingQueue.isNotEmpty() || isDraining
    }

    private val pendingStoreLock = Any()

    @JvmStatic
    fun markPending(context: Context?, workoutId: Long, baseFileName: String?) {
        if (context == null || workoutId <= 0L) return
        val appContext = context.applicationContext ?: context
        lastAppContext = appContext
        synchronized(pendingStoreLock) {
            synchronized(stateLock) { markedInProcess.add(workoutId) }
            try {
                activePendingStore().markMinimalPending(appContext, workoutId, baseFileName)
            } catch (t: Throwable) {
                safeLogWarn("Failed persisting minimal pending marker for workout $workoutId: ${t.message}")
            }
        }
    }

    /**
     * Atomically records a deferred export request iff [workoutId] is undergoing post-processing
     * (`REQ-TRK-091.2`, `REQ-WKO-044.2`), serializing under [pendingStoreLock] -> [stateLock].
     */
    @JvmStatic
    @JvmOverloads
    fun deferExportIfPostProcessing(
        workoutId: Long,
        syncToHealthConnect: Boolean? = null
    ): Boolean = synchronized(pendingStoreLock) {
        val deferred = synchronized(stateLock) {
            if (workoutId in activeWorkouts || workoutId in markedInProcess) {
                deferredExportWorkouts[workoutId] = syncToHealthConnect
                true
            } else {
                false
            }
        }
        if (deferred) {
            lastAppContext?.let { activePendingStore().updateDeferredExport(it, workoutId, syncToHealthConnect) }
        }
        deferred
    }

    /**
     * Atomically clears [workoutId] from `activeWorkouts` and consumes any pending deferred-export
     * decision (and transient `syncToHealthConnect` override) under [stateLock] (`REQ-TRK-091.2`).
     */
    @VisibleForTesting
    internal fun completePostProcessing(workoutId: Long): DeferredExportDecision = synchronized(stateLock) {
        activeWorkouts.remove(workoutId)
        markedInProcess.remove(workoutId)
        val pending = deferredExportWorkouts.containsKey(workoutId)
        val syncToHealthConnect = deferredExportWorkouts.remove(workoutId)
        DeferredExportDecision(pending = pending, syncToHealthConnect = syncToHealthConnect)
    }

    /** Captures armed Polar/ERTS snapshot + trim anchor and enqueues from `endWorkout()` (`REQ-PRO-143.4`). */
    @JvmStatic
    @JvmOverloads
    @Suppress("LongParameterList")
    fun enqueueFromEndWorkout(
        appContext: Context,
        workoutId: Long,
        baseFileName: String?,
        h10Armed: Boolean,
        trimToAnchor: MultisportTelemetryAnchor? = null,
        banalSportType: BSportType = BSportType.UNKNOWN,
        userSelectedSportType: BSportType? = null,
        userSelectedSportTypeId: Long = -1L,
        metadataDeferredToPostTrim: Boolean = false,
        rawSidecarBatch: RawSidecarFinalizationBatch? = null
    ) {
        if (workoutId <= 0L && baseFileName.isNullOrBlank() && rawSidecarBatch?.isEmpty != false) return
        val h10StartMs = if (h10Armed) PolarH10OfflineController.getEffectiveAnchorStartTimeMs() else 0L
        val h10Token = if (h10Armed) PolarH10OfflineController.getArmedSessionToken() else 0L
        val verityArmed = PolarVeritySenseOfflineController.isRecordingArmed()
        val verityStartMs = if (verityArmed) PolarVeritySenseOfflineController.getSessionStartTimeMs() else 0L
        val verityToken = if (verityArmed) PolarVeritySenseOfflineController.getArmedSessionToken() else 0L
        val ertsEnabled = SettingsDataStoreJavaHelper.isPostWorkoutErtsSmoothingEnabled(appContext)
        enqueue(
            appContext,
            PostProcessingRequest(
                workoutId = workoutId,
                baseFileName = baseFileName,
                h10Armed = h10Armed,
                h10StartMs = h10StartMs,
                h10ArmedToken = h10Token,
                verityArmed = verityArmed,
                verityStartMs = verityStartMs,
                verityArmedToken = verityToken,
                ertsEnabled = ertsEnabled,
                workoutEndMs = System.currentTimeMillis(),
                trimToAnchor = trimToAnchor,
                banalSportType = banalSportType,
                userSelectedSportType = userSelectedSportType,
                userSelectedSportTypeId = userSelectedSportTypeId,
                metadataDeferredToPostTrim = metadataDeferredToPostTrim,
                rawSidecarBatch = rawSidecarBatch
            )
        )
    }

    /** One-shot startup recovery re-enqueueing surviving `POST_PROCESSING_PENDING` entries (`REQ-WKO-044.2`). */
    @JvmStatic
    fun recoverPendingWorkouts(context: Context) {
        if (!hasAttemptedStartupRecovery.compareAndSet(false, true)) return
        val appContext = context.applicationContext ?: context
        val store = activePendingStore()
        for (record in store.loadAll(appContext)) recoverSingleRecord(appContext, store, record)
    }

    private fun recoverSingleRecord(
        appContext: Context,
        store: PostProcessingPendingStoreContract,
        record: PostProcessingPendingStore.PendingRecord
    ) {
        val workoutId = record.request.workoutId
        val ownedByLiveProcess = synchronized(stateLock) { workoutId in activeWorkouts || workoutId in markedInProcess }
        when {
            ownedByLiveProcess -> Unit
            !workoutExistsInDb(appContext, workoutId) -> store.remove(appContext, workoutId)
            record.recoveryAttempts >= PostProcessingPendingStore.MAX_RECOVERY_ATTEMPTS -> {
                safeLogWarn("Evicting poison-pill POST_PROCESSING_PENDING for workout $workoutId")
                store.remove(appContext, workoutId)
            }
            else -> {
                store.incrementRecoveryAttempts(appContext, workoutId)
                val needsPhys = record.request.physiologyRecomputePending ||
                    record.request.h10Armed || record.request.verityArmed
                enqueueInternal(
                    appContext = appContext,
                    request = record.request.copy(
                        h10Armed = false,
                        verityArmed = false,
                        physiologyRecomputePending = needsPhys
                    ),
                    fromRecovery = true,
                    recoveredDeferred = record.deferredExportPending,
                    recoveredSyncToHealthConnect = record.syncToHealthConnect
                )
            }
        }
    }

    /**
     * Enqueues a workout for asynchronous foreground-protected post-processing and returns
     * immediately without blocking `TrackerService.endWorkout()` (`REQ-TRK-091.1`, `REQ-WKO-044.2`).
     */
    @JvmStatic
    fun enqueue(context: Context, request: PostProcessingRequest) {
        val hasRawBatch = request.rawSidecarBatch?.isEmpty == false
        if (request.workoutId <= 0L && request.baseFileName.isNullOrBlank() && !hasRawBatch) {
            return
        }
        val appContext = context.applicationContext ?: context
        enqueueHookForTesting?.let { hook ->
            if (hook(appContext, request)) return
        }
        enqueueInternal(
            appContext = appContext,
            request = request,
            fromRecovery = false,
            recoveredDeferred = false,
            recoveredSyncToHealthConnect = null
        )
    }

    private fun enqueueInternal(
        appContext: Context,
        request: PostProcessingRequest,
        fromRecovery: Boolean,
        recoveredDeferred: Boolean,
        recoveredSyncToHealthConnect: Boolean?
    ) {
        lastAppContext = appContext
        if (request.workoutId > 0L && !fromRecovery) {
            synchronized(pendingStoreLock) {
                val id = request.workoutId
                val preDeferred = synchronized(stateLock) {
                    Pair(deferredExportWorkouts.containsKey(id), deferredExportWorkouts[id])
                }
                activePendingStore().save(
                    appContext,
                    PostProcessingPendingStore.PendingRecord(request, preDeferred.first, preDeferred.second, 0)
                )
            }
        }

        val shouldStartDrain: Boolean
        synchronized(hostLock) {
            synchronized(stateLock) {
                if (request.workoutId > 0L) {
                    activeWorkouts.add(request.workoutId)
                    markedInProcess.remove(request.workoutId)
                    if (recoveredDeferred) {
                        deferredExportWorkouts[request.workoutId] = recoveredSyncToHealthConnect
                    }
                }
                pendingQueue.addLast(QueuedJob(appContext, request))
                shouldStartDrain = !isDraining
                if (shouldStartDrain) {
                    isDraining = true
                }
                if (currentStage == null) {
                    val initialStage = initialStageFor(request)
                    currentStage = initialStage
                    currentProgress = StageProgress(initialStage, 0, totalStepsFor(request))
                }
            }
            safeStartForegroundHost(appContext)
        }

        if (shouldStartDrain) {
            launchDrainSafe(appContext, initialHadWarning = false)
        }
    }

    private fun safeStartForegroundHost(appContext: Context) {
        try {
            activeHost().startForegroundHost(appContext)
        } catch (t: Throwable) {
            safeLogWarn("Non-fatal startForegroundHost error; continuing in-process: ${t.message}")
        }
    }

    private fun safeStopForegroundHost(appContext: Context) {
        try {
            activeHost().stopForegroundHost(appContext)
        } catch (t: Throwable) {
            safeLogWarn("Non-fatal stopForegroundHost error: ${t.message}")
        }
    }

    private fun launchDrainSafe(appContext: Context, initialHadWarning: Boolean) {
        val cleaned = AtomicBoolean(false)
        val cleanup: () -> Unit = { if (cleaned.compareAndSet(false, true)) resetDrainingAndStopHost(appContext) }
        val handler = CoroutineExceptionHandler { _, t ->
            cleanup()
            safeLogWarn("Post-processing drain dispatch failed: ${t.message}")
        }
        try {
            CoroutineScope(supervisorJob + dispatcher + handler).launch { drainQueue(appContext, initialHadWarning) }
        } catch (ce: CancellationException) {
            cleanup(); throw ce
        } catch (t: Throwable) {
            cleanup(); safeLogWarn("Failed launching post-processing drain coroutine: ${t.message}")
        }
    }

    private fun resetDrainingAndStopHost(appContext: Context) {
        synchronized(hostLock) {
            val shouldStopHost = synchronized(stateLock) {
                val wasDraining = isDraining
                isDraining = false
                currentStage = null
                currentProgress = null
                wasDraining
            }
            if (shouldStopHost) safeStopForegroundHost(appContext)
        }
    }

    private fun initialStageFor(request: PostProcessingRequest): PostProcessingStage = when {
        request.h10Armed -> PostProcessingStage.POLAR_H10
        request.verityArmed -> PostProcessingStage.POLAR_VERITY
        else -> PostProcessingStage.RECOMPUTE
    }

    private fun totalStepsFor(request: PostProcessingRequest): Int =
        (if (request.h10Armed) 1 else 0) + (if (request.verityArmed) 1 else 0) + 2

    private fun updateProgress(stage: PostProcessingStage, currentStep: Int, totalSteps: Int) {
        currentStage = stage
        currentProgress = StageProgress(stage, currentStep, totalSteps)
    }

    private suspend fun drainQueue(initialContext: Context, initialHadWarning: Boolean = false) {
        var lastContext = initialContext
        var batchHadWarning = initialHadWarning
        try {
            while (true) {
                val nextJob = synchronized(stateLock) {
                    if (pendingQueue.isEmpty()) null else pendingQueue.removeFirst()
                } ?: break
                lastContext = nextJob.appContext
                if (processRequest(nextJob.appContext, nextJob.request)) {
                    batchHadWarning = true
                }
            }
        } finally {
            var shouldRestartDrain = false
            synchronized(hostLock) {
                val stillIdle = synchronized(stateLock) {
                    if (pendingQueue.isEmpty()) {
                        isDraining = false
                        currentStage = null
                        currentProgress = null
                        !hasActiveWorkLocked()
                    } else {
                        shouldRestartDrain = true
                        false
                    }
                }
                if (stillIdle) {
                    try {
                        activeHost().onBatchCompleted(lastContext, batchHadWarning)
                    } finally {
                        activeHost().stopForegroundHost(lastContext)
                    }
                }
            }
            if (shouldRestartDrain) {
                launchDrainSafe(lastContext, initialHadWarning = batchHadWarning)
            }
        }
    }

    private data class BooleanStageResult(val succeeded: Boolean, val hadWarning: Boolean)

    private suspend fun processRequest(
        appContext: Context,
        request: PostProcessingRequest
    ): Boolean {
        val steps = activeSteps()
        val host = activeHost()
        val totalSteps = totalStepsFor(request)
        var completedSteps = 0
        var hadWarning = false
        var finalizedUnderLock = false
        var completedNormally = false

        try {
            // Step 0 (ATT-10728 / REQ-TRK-109.2): Finalize detached raw sidecars & prune expired
            // sidecars strictly BEFORE Polar backfill, ERTS sidecar reads, and RAW_SENSOR export.
            if (request.rawSidecarBatch?.isEmpty == false) {
                val rawOutcome = runBooleanStageIsolated(
                    "Raw sidecar finalization", request.workoutId, warnOnFalse = true
                ) {
                    steps.finalizeRawSidecars(appContext, request)
                }
                hadWarning = rawOutcome.hadWarning || hadWarning
            }
            if (!request.baseFileName.isNullOrBlank() || request.rawSidecarBatch?.isEmpty == false) {
                hadWarning = runStageIsolated("Raw sidecar pruner", request.workoutId) {
                    steps.pruneExpiredRawSidecars(appContext)
                } || hadWarning
            }

            if (request.workoutId > 0L) {
                val (backfillSteps, backfillWarning, verityBackfilled) = runBackfillStages(
                    appContext, request, steps, host, completedSteps, totalSteps
                )
                completedSteps = backfillSteps
                hadWarning = hadWarning || backfillWarning

                hadWarning = runRecomputeStages(
                    appContext, request, steps, host, completedSteps, totalSteps, verityBackfilled
                ) || hadWarning
                completedSteps++
            }

            updateProgress(PostProcessingStage.EXPORT, completedSteps, totalSteps)
            host.onStageStarted(appContext, PostProcessingStage.EXPORT, completedSteps, totalSteps)
            val baseFileName = request.baseFileName
            if (!baseFileName.isNullOrBlank()) {
                hadWarning = runStageIsolated("ExportManager.workoutFinished", request.workoutId) {
                    steps.markExportWorkoutFinished(appContext, baseFileName)
                } || hadWarning
            }

            if (request.workoutId > 0L) {
                val decision = completePostProcessing(request.workoutId)
                finalizedUnderLock = true
                if (decision.pending) {
                    hadWarning = runStageIsolated("Deferred ExportManager.exportWorkout", request.workoutId) {
                        val freshWorkout = steps.loadFreshWorkoutForExport(appContext, request.workoutId)
                        if (freshWorkout != null) {
                            val exportPayload = freshWorkout.copy(syncToHealthConnect = decision.syncToHealthConnect)
                            steps.triggerDeferredExport(appContext, exportPayload)
                        }
                    } || hadWarning
                }
            }
            completedNormally = true
        } finally {
            if (!finalizedUnderLock && request.workoutId > 0L) {
                completePostProcessing(request.workoutId)
            }
            if (completedNormally && request.workoutId > 0L) {
                synchronized(pendingStoreLock) {
                    activePendingStore().remove(appContext, request.workoutId)
                }
            }
        }
        return hadWarning
    }

    private suspend fun runBackfillStages(
        appContext: Context,
        request: PostProcessingRequest,
        steps: PostProcessingSteps,
        host: HostController,
        startStep: Int,
        totalSteps: Int
    ): Triple<Int, Boolean, Boolean> {
        var step = startStep
        var hadWarning = false
        var verityBackfilled = false
        if (request.h10Armed) {
            updateProgress(PostProcessingStage.POLAR_H10, step, totalSteps)
            host.onStageStarted(appContext, PostProcessingStage.POLAR_H10, step, totalSteps)
            val outcome = runBooleanStageIsolated("Polar H10 backfill", request.workoutId, warnOnFalse = true) {
                steps.runPolarH10Backfill(appContext, request)
            }
            hadWarning = outcome.hadWarning || hadWarning
            step++
        }
        if (request.verityArmed) {
            updateProgress(PostProcessingStage.POLAR_VERITY, step, totalSteps)
            host.onStageStarted(appContext, PostProcessingStage.POLAR_VERITY, step, totalSteps)
            val outcome = runBooleanStageIsolated(
                "Polar Verity Sense backfill",
                request.workoutId,
                warnOnFalse = true
            ) {
                steps.runPolarVerityBackfill(appContext, request)
            }
            verityBackfilled = outcome.succeeded
            hadWarning = outcome.hadWarning || hadWarning
            step++
        }
        return Triple(step, hadWarning, verityBackfilled)
    }

    @Suppress("LongParameterList")
    private suspend fun runRecomputeStages(
        appContext: Context,
        request: PostProcessingRequest,
        steps: PostProcessingSteps,
        host: HostController,
        completedSteps: Int,
        totalSteps: Int,
        verityBackfilled: Boolean
    ): Boolean {
        var hadWarning = false
        updateProgress(PostProcessingStage.RECOMPUTE, completedSteps, totalSteps)
        host.onStageStarted(appContext, PostProcessingStage.RECOMPUTE, completedSteps, totalSteps)
        if (request.trimToAnchor != null) {
            val outcome = runBooleanStageIsolated("Car-driving tail trim", request.workoutId, warnOnFalse = true) {
                steps.runCarDriveTailTrim(appContext, request)
            }
            if (outcome.succeeded) {
                activePendingStore().clearTrimAnchor(appContext, request.workoutId)
            }
            hadWarning = outcome.hadWarning || hadWarning
        }
        if (request.h10Armed || verityBackfilled || request.physiologyRecomputePending) {
            val outcome = runBooleanStageIsolated(
                "Post-backfill physiology recompute",
                request.workoutId,
                warnOnFalse = true
            ) {
                steps.runPhysiologyRecompute(appContext, request)
            }
            hadWarning = outcome.hadWarning || hadWarning
        }
        hadWarning = runBooleanStageIsolated("HRV recompute", request.workoutId, warnOnFalse = false) {
            steps.runHrvRecompute(appContext, request.workoutId)
        }.hadWarning || hadWarning
        if (request.ertsEnabled) {
            hadWarning = runBooleanStageIsolated("ERTS recompute", request.workoutId, warnOnFalse = false) {
                steps.runErtsRecompute(appContext, request.workoutId)
            }.hadWarning || hadWarning
        }
        hadWarning = runStageIsolated("WorkoutRepository reload", request.workoutId) {
            steps.reloadWorkout(appContext, request.workoutId)
        } || hadWarning
        return hadWarning
    }

    @VisibleForTesting
    internal fun resolveEffectivePolarEndTimeMs(request: PostProcessingRequest): Long {
        val anchorMs = request.trimToAnchor?.timestampMs?.takeIf { it > 0L } ?: return request.workoutEndMs
        return if (request.workoutEndMs > 0L) minOf(request.workoutEndMs, anchorMs) else anchorMs
    }

    private fun safeLogWarn(message: String) {
        try { Log.w(TAG, message) } catch (_: RuntimeException) { /* Plain JVM tests */ }
    }

    private suspend inline fun runBooleanStageIsolated(
        stageName: String,
        workoutId: Long,
        warnOnFalse: Boolean,
        block: () -> Boolean
    ): BooleanStageResult = try {
        val ok = block()
        if (!ok && warnOnFalse) {
            safeLogWarn("$stageName returned false for workout $workoutId; flagging warning")
            BooleanStageResult(succeeded = false, hadWarning = true)
        } else {
            BooleanStageResult(succeeded = ok, hadWarning = false)
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        try {
            Log.e(TAG, "Error during $stageName for workout $workoutId: ${t.message}", t)
        } catch (_: RuntimeException) {
            // Unmocked android.util.Log in plain JVM tests
        }
        BooleanStageResult(succeeded = false, hadWarning = true)
    }

    private suspend inline fun runStageIsolated(stageName: String, workoutId: Long, block: () -> Unit): Boolean =
        runBooleanStageIsolated(stageName, workoutId, warnOnFalse = false) { block(); true }.hadWarning

    @VisibleForTesting
    internal fun resetForTesting() {
        val jobToDrain = synchronized(hostLock) {
            synchronized(stateLock) {
                activeWorkouts.clear()
                markedInProcess.clear()
                deferredExportWorkouts.clear()
                pendingQueue.clear()
                isDraining = false
                currentStage = null
                currentProgress = null
                val oldJob = supervisorJob
                supervisorJob = SupervisorJob()
                oldJob
            }
        }
        jobToDrain.cancel()
        val activeDispatcher = dispatcher
        // Pump any TestDispatcher scheduler before joining so unpumped tasks complete cancellation cleanly.
        try {
            val scheduler = activeDispatcher.javaClass.methods
                .firstOrNull { it.name == "getScheduler" && it.parameterCount == 0 }
                ?.invoke(activeDispatcher)
            scheduler?.javaClass?.methods
                ?.firstOrNull { it.name == "runCurrent" && it.parameterCount == 0 }
                ?.invoke(scheduler)
        } catch (_: Throwable) {
        }
        runBlocking {
            withTimeoutOrNull(TESTING_RESET_DRAIN_TIMEOUT_MS) {
                jobToDrain.join()
            }
        }
        hasAttemptedStartupRecovery.set(false)
        lastAppContext = null
        dispatcher = Dispatchers.IO
        stepsOverride = null
        hostControllerOverride = null
        pendingStoreOverride = null
        workoutExistsOverride = null
        enqueueHookForTesting = null
        WorkoutPostProcessingService.resetLifecycleStateForTesting()
    }
}
