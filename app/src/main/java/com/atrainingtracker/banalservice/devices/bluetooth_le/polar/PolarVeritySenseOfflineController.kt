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

@file:Suppress("PackageNaming")

package com.atrainingtracker.banalservice.devices.bluetooth_le.polar

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.exporter.ExportManager
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.polar.androidcommunications.api.ble.model.gatt.client.psftp.BlePsFtpUtils
import com.polar.sdk.api.PolarBleApi
import com.polar.sdk.api.model.PolarFirstTimeUseConfig
import com.polar.sdk.api.model.PolarOfflineRecordingData
import com.polar.sdk.api.model.PolarOfflineRecordingEntry
import com.polar.sdk.api.model.trainingsession.PolarExercise
import com.polar.sdk.api.model.trainingsession.PolarTrainingSession
import com.polar.sdk.api.model.trainingsession.PolarTrainingSessionReference
import fi.polar.remote.representation.protobuf.Types
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Controller for Polar Verity Sense (and compatible optical Polar sensors) offline HR recording
 * using `PolarOfflineRecordingApi` (`ATT-7923`, `REQ-SET-108`) and post-workout HR backfill /
 * Aftermath deferred retry (`ATT-7924`, `REQ-SET-109`).
 *
 * Enforces Android 13+ (API 33) isolation, GATT arbitration with [MyBTLEDevice], device clock
 * synchronization, non-blocking `SYSTEM_BUSY` resilience, single-shot session arming,
 * 1-Hz gap-only `SensorType.HR` SQLite patching, strict HRV (`WorkoutRr.db`) exclusion, and
 * post-commit single-entry flash cleanup.
 */
@Suppress("LargeClass", "TooGenericExceptionCaught")
object PolarVeritySenseOfflineController {

    private const val TAG = "PolarVerityOfflineCtrl"
    const val ARMING_TIMEOUT_MS = 15_000L
    const val FETCH_TIMEOUT_MS = 30_000L
    const val BACKFILL_TIMEOUT_MS = 45_000L
    const val POLAR_VERITY_SYNC_NOTIFICATION_ID = 8046
    const val VERITY_EXERCISE_PREFIX = "verity:"
    const val VERITY_SWIM_BUSY_PREFIX = "verity:swim_busy:"
    const val POLAR_SPORT_POOL_SWIMMING = 103L
    private const val ENTRY_MATCH_TOLERANCE_MS = 180_000L
    private const val PENDING_MATCH_TOLERANCE_MS = 600_000L
    private const val MILLIS_PER_SECOND = 1000L
    private const val SYSTEM_BUSY_ERROR_NAME = "SYSTEM_BUSY"

    private val REQUIRED_ARMING_FEATURES = setOf(
        PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_OFFLINE_RECORDING,
        PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_DEVICE_TIME_SETUP
    )

    private val REQUIRED_OFFLINE_FEATURES = setOf(PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_OFFLINE_RECORDING)
    private val SWIM_TRAINING_PFTP_FEATURES = setOf(
        PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_FILE_TRANSFER,
        PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_TRAINING_DATA
    )

    /**
     * Diagnostic outcomes recorded during non-blocking arming attempts.
     */
    enum class ArmingOutcome {
        ARMED,
        SKIPPED_UNSUPPORTED_API,
        SKIPPED_ALREADY_ARMED,
        SKIPPED_NO_DEVICE,
        SKIPPED_NOT_PRESENT,
        ERROR_FEATURE_TIMEOUT,
        ERROR_SYSTEM_BUSY,
        ERROR_FAILED
    }

    /**
     * Result container returned by [stopAndFetchOfflineHr] for downstream post-workout backfill (`ATT-7924`).
     */
    data class VerityOfflineHrFetchResult(
        val entry: PolarOfflineRecordingEntry?,
        val data: PolarOfflineRecordingData.HrOfflineRecording?,
        val stoppedSuccessfully: Boolean,
        val errorMessage: String? = null
    )

    private val isArmed = AtomicBoolean(false)
    private val armedStateLock = Any()
    private val armedTokenGenerator = AtomicLong(0L)
    @Volatile private var currentArmedToken: Long = 0L
    private val isArmingInFlight = AtomicBoolean(false)
    private val stopCleanupHoldToken = AtomicLong(0L)
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    @Volatile private var sessionStartTimeMs: Long = 0L
    @Volatile private var armedDeviceId: String? = null
    @Volatile private var armedMacAddress: String? = null
    @Volatile private var lastArmingOutcome: ArmingOutcome? = null
    @Volatile private var lastArmingError: String? = null

    @VisibleForTesting var dispatcher: CoroutineDispatcher = Dispatchers.IO
    @VisibleForTesting var apiOverride: PolarBleApi? = null
    @VisibleForTesting var sdkIntOverride: Int? = null
    @VisibleForTesting var poolLengthOverrideMeters: Double? = null
    @VisibleForTesting var featureTimeoutMs: Long = PolarOfflineGattCoordinator.FEATURE_READY_TIMEOUT_MS
    @VisibleForTesting var stopConnectionTimeoutMs: Long = PolarOfflineGattCoordinator.STOP_CONNECTION_TIMEOUT_MS

    internal fun getEffectiveSdkInt(): Int = sdkIntOverride ?: Build.VERSION.SDK_INT
    @JvmStatic fun isRecordingArmed(): Boolean = isArmed.get()
    @JvmStatic fun getArmedSessionToken(): Long = currentArmedToken
    @JvmStatic fun setSessionStartTimeMs(timeMs: Long) { sessionStartTimeMs = timeMs }
    @JvmStatic fun getSessionStartTimeMs(): Long = sessionStartTimeMs
    @JvmStatic fun getArmedDeviceId(): String? = armedDeviceId
    @JvmStatic fun getArmedMacAddress(): String? = armedMacAddress
    @JvmStatic fun getLastArmingOutcome(): ArmingOutcome? = lastArmingOutcome
    @JvmStatic fun getLastArmingError(): String? = lastArmingError

    @VisibleForTesting
    fun setArmedForTesting(armed: Boolean, deviceId: String? = armedDeviceId, macAddress: String? = armedMacAddress) =
        synchronized(armedStateLock) {
            isArmed.set(armed)
            currentArmedToken = if (armed) armedTokenGenerator.incrementAndGet() else 0L
            armedDeviceId = deviceId
            armedMacAddress = macAddress
        }

    @VisibleForTesting
    fun resetForTesting() {
        scope.coroutineContext.cancelChildren()
        synchronized(armedStateLock) { isArmed.set(false); currentArmedToken = 0L }
        isArmingInFlight.set(false)
        releasePendingStopHold("reset_for_testing")
        PolarStopCleanupGattHoldCoordinator.resetForTesting()
        PolarOfflineArmingPresenceGate.resetForTesting()
        apiOverride = null
        sdkIntOverride = null
        poolLengthOverrideMeters = null
        dispatcher = Dispatchers.IO
        featureTimeoutMs = PolarOfflineGattCoordinator.FEATURE_READY_TIMEOUT_MS
        stopConnectionTimeoutMs = PolarOfflineGattCoordinator.STOP_CONNECTION_TIMEOUT_MS
        sessionStartTimeMs = 0L
        armedDeviceId = null
        armedMacAddress = null
        lastArmingOutcome = null
        lastArmingError = null
    }

    /**
     * Non-blocking workout-start hook triggered from `TrackerService` (`REQ-SET-108.2`, `REQ-SET-108.3`).
     * Enforces single-shot arming: mid-workout `0x180D` flaps or repeated callbacks never interrupt PFTP.
     */
    @JvmStatic
    fun onWorkoutStarted(context: Context) {
        releasePendingStopHold("new_workout_started")
        val readyToLaunch = when {
            getEffectiveSdkInt() < Build.VERSION_CODES.TIRAMISU -> {
                lastArmingOutcome = ArmingOutcome.SKIPPED_UNSUPPORTED_API
                false
            }
            isArmed.get() -> {
                lastArmingOutcome = ArmingOutcome.SKIPPED_ALREADY_ARMED
                Log.d(TAG, "Polar Verity Sense already armed; preserving mid-workout fringe-flap invariant.")
                false
            }
            !isArmingInFlight.compareAndSet(false, true) -> {
                Log.d(TAG, "Polar Verity Sense arming already in flight; skipping duplicate start trigger.")
                false
            }
            else -> true
        }
        if (readyToLaunch) {
            val appContext = context.applicationContext ?: context
            val sessionGen = PolarOfflineArmingPresenceGate.onWorkoutStarted(appContext, sessionStartTimeMs)
            scope.launch(dispatcher) {
                try { armForActiveWorkoutInternal(appContext, sessionGen) }
                catch (ce: CancellationException) { throw ce }
                catch (t: Throwable) { recordFailure(t) }
                finally {
                    isArmingInFlight.set(false)
                    PolarOfflineArmingPresenceGate.onControllerArmingIdle(appContext, sessionGen, isH10 = false)
                }
            }
        }
    }

    /**
     * Workout-stop lifecycle hook (`REQ-SET-108.2`, `REQ-SET-109.1`).
     * Retains armed session metadata while `isArmed` is true so `TrackerService.endWorkout()` can execute
     * synchronous stop-time backfill before resetting state; shuts down any test API when not armed.
     */
    @Suppress("UnusedParameter")
    @JvmStatic
    fun onWorkoutStopped(context: Context) {
        PolarOfflineArmingPresenceGate.onWorkoutStopped()
        if (getEffectiveSdkInt() < Build.VERSION_CODES.TIRAMISU) {
            resetArmedState()
            return
        }
        if (!isArmed.get()) {
            armedDeviceId = null; armedMacAddress = null
            apiOverride?.let { api ->
                try { api.shutDown() } catch (t: Throwable) { Log.w(TAG, "Test PolarBleApi shutDown: ${formatErr(t)}") }
            }
        } else if (apiOverride == null) {
            val prev = stopCleanupHoldToken.getAndSet(
                PolarStopCleanupGattHoldCoordinator.acquireStopCleanupHold(context, armedDeviceId, armedMacAddress)
            )
            if (prev != 0L) PolarStopCleanupGattHoldCoordinator.releaseStopCleanupHold(prev, "superseded")
        }
    }

    private fun releasePendingStopHold(reason: String) {
        val token = stopCleanupHoldToken.getAndSet(0L)
        if (token != 0L) PolarStopCleanupGattHoldCoordinator.releaseStopCleanupHold(token, reason)
    }

    /**
     * Returns true when a persisted pending-sync record belongs to Polar Verity Sense (`REQ-SET-109.3`).
     */
    @JvmStatic
    fun isVerityPendingSync(polarExerciseId: String?): Boolean {
        return polarExerciseId?.startsWith(VERITY_EXERCISE_PREFIX) == true
    }

    /**
     * Returns true when a pending-sync record indicates the sensor is busy in swimming mode (`REQ-SET-110.4`).
     */
    @JvmStatic
    fun isVeritySwimBusy(polarExerciseId: String?): Boolean {
        return polarExerciseId?.startsWith(VERITY_SWIM_BUSY_PREFIX) == true
    }

    /**
     * Evaluates whether `WorkoutSamples.db` has missing or unpopulated `SensorType.HR` samples (`REQ-SET-109.1`).
     * Strictly ignores `WorkoutRr.db` because Verity Sense optical recording covers 1-Hz HR only.
     */
    @JvmStatic
    fun shouldBackfill(context: Context, baseFileName: String?): Boolean {
        if (getEffectiveSdkInt() < Build.VERSION_CODES.TIRAMISU) {
            return false
        }
        return WorkoutSamplesDatabaseManager.getInstance(context.applicationContext)
            .hasMissingHeartRateSamples(baseFileName)
    }

    /**
     * Legacy synchronous blocking entry point kept strictly for `IF-SWE-04` / `SYS-IF-01` ABI compatibility.
     * Production callers MUST use suspend [stopAndBackfillWorkout] (`ATT-9943`, `ATT-10116`).
     */
    @Deprecated(
        message = "Legacy synchronous wrapper; use suspend stopAndBackfillWorkout() instead",
        level = DeprecationLevel.WARNING
    )
    @JvmStatic
    @JvmOverloads
    fun stopAndBackfillWorkoutBlocking(
        context: Context,
        workoutId: Long,
        baseFileName: String,
        startTimeMs: Long = sessionStartTimeMs
    ): Boolean {
        return runBlocking(dispatcher) {
            stopAndBackfillWorkout(context, workoutId, baseFileName, startTimeMs)
        }
    }

    /**
     * Stops active Verity Sense offline HR recording, evaluates gap continuity, fetches & aligns
     * 1-Hz `HrOfflineRecording` if gaps exist, updates `WorkoutSamples.db` and `WorkoutSummaries.db`
     * without touching `WorkoutRr.db`, and removes ONLY the matched flash entry strictly post-commit (`REQ-SET-109`, `REQ-TRK-091.1`).
     */
    @Suppress("LongMethod", "CyclomaticComplexMethod", "ReturnCount", "ThrowsCount", "NestedBlockDepth")
    suspend fun stopAndBackfillWorkout(
        context: Context,
        workoutId: Long,
        baseFileName: String,
        startTimeMs: Long = sessionStartTimeMs,
        showOwnNotification: Boolean = true,
        expectedArmedToken: Long = 0L
    ): Boolean {
        val holdToken = stopCleanupHoldToken.getAndSet(0L)
        if (holdToken != 0L) PolarStopCleanupGattHoldCoordinator.refreshStopCleanupHoldWatchdog(holdToken)
        val appContext = context.applicationContext
        var showNotif = false
        return try {
            val (targetId, targetMac) = if (getEffectiveSdkInt() >= Build.VERSION_CODES.TIRAMISU) {
                resolveTargetIdsForStop(appContext)
            } else null to null
            if (targetId == null) return false
            val needsBackfill = shouldBackfill(appContext, baseFileName)
            val windowStartMs = if (startTimeMs > 0L) startTimeMs else System.currentTimeMillis()
            val windowEndMs = System.currentTimeMillis()
            Log.i(TAG, "Verity stopAndBackfill: wId=$workoutId id=$targetId needs=$needsBackfill")
            if (apiOverride == null && PolarOfflineGattCoordinator.isTargetConfirmedDisconnected(targetId, targetMac)) {
                Log.i(TAG, "Verity Sense $targetId confirmed disconnected at workout stop; fast-failing.")
                if (needsBackfill && workoutId > 0L) {
                    recordPendingSync(appContext, workoutId, targetId, null, windowStartMs, windowEndMs)
                }
                return false
            }
            if (showOwnNotification && needsBackfill) { showNotif = true; showSyncNotification(appContext) }
            val backfillCtx = StopBackfillContext(
                workoutId, baseFileName, targetId, targetMac, windowStartMs, windowEndMs, needsBackfill
            )
            var matchedPath: String? = null
            var connected = false
            try {
                val sessionOutcome = executeStopBackfillSession(appContext, backfillCtx) { connected = true }
                matchedPath = sessionOutcome.matchedPath
                if (!sessionOutcome.success && needsBackfill && workoutId > 0L) {
                    recordPendingSync(appContext, workoutId, targetId, matchedPath, windowStartMs, windowEndMs)
                    PolarRetrySyncCoordinator.recordStopTimeFailure(workoutId, sessionOutcome.failureReason)
                }
                sessionOutcome.success
            } catch (tce: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                val failure = PolarSyncFailureClassifier.timeoutFailure(connected, tce.message)
                Log.w(TAG, "TimeoutCancellationException during Verity stopAndBackfill: ${tce.message}")
                if (needsBackfill && workoutId > 0L) {
                    recordPendingSync(appContext, workoutId, targetId, matchedPath, windowStartMs, windowEndMs)
                    PolarRetrySyncCoordinator.recordStopTimeFailure(workoutId, failure.failureReason)
                }
                false
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "Exception during Verity stopAndBackfill: ${formatErr(t)}", t)
                if (needsBackfill && workoutId > 0L) {
                    val isBusy = isSystemBusyError(t)
                    val busyPrefix = VERITY_SWIM_BUSY_PREFIX.removePrefix(VERITY_EXERCISE_PREFIX)
                    val pathOrBusy = if (isBusy) "$busyPrefix$targetId" else matchedPath
                    recordPendingSync(appContext, workoutId, targetId, pathOrBusy, windowStartMs, windowEndMs)
                    if (!isBusy) {
                        val reason = PolarSyncFailureClassifier.classifyThrowable(t, connected).failureReason
                        PolarRetrySyncCoordinator.recordStopTimeFailure(workoutId, reason)
                    }
                }
                false
            }
        } finally {
            resetArmedState(expectedArmedToken)
            if (showNotif) dismissSyncNotification(appContext)
            if (holdToken != 0L) PolarStopCleanupGattHoldCoordinator.releaseStopCleanupHold(holdToken)
        }
    }

    /**
     * Deferred manual retry invoked from the Aftermath retry banner (`REQ-SET-109.3`, `REQ-SET-119.4`).
     */
    suspend fun syncPendingWorkout(context: Context, workoutId: Long): Boolean =
        syncPendingWorkoutResult(context, workoutId).success

    /** Structured variant of [syncPendingWorkout] exposing [PolarSyncFailureReason] (`ATT-10382`). */
    suspend fun syncPendingWorkoutResult(context: Context, workoutId: Long): PolarSyncResult {
        if (getEffectiveSdkInt() < Build.VERSION_CODES.TIRAMISU) {
            return PolarSyncResult.failure(PolarSyncFailureReason.UNKNOWN)
        }
        val appContext = context.applicationContext
        val summariesDb = WorkoutSummariesDatabaseManager.getInstance(appContext)
        val pendingData = summariesDb.getPolarPendingSyncData(workoutId)
        val (targetId, targetMac) = resolveTargetIdsForRetry(appContext, pendingData?.deviceId)
        return if (targetId == null) {
            Log.w(TAG, "No target Polar Verity Sense device ID for pending workout $workoutId")
            PolarSyncResult.failure(PolarSyncFailureReason.UNKNOWN)
        } else {
            executePendingSyncSession(appContext, workoutId, summariesDb, pendingData, targetId, targetMac)
        }
    }

    /** Resolves an enabled Polar Verity Sense / optical offline-capable HRM and arms HR offline recording. */
    suspend fun armForActiveWorkout(context: Context): Boolean = armForActiveWorkoutInternal(context, null)

    private suspend fun armForActiveWorkoutInternal(context: Context, expectedGeneration: Long?): Boolean {
        val guard = checkPreArmGuard()
        return if (guard != null) guard else {
            val appContext = context.applicationContext ?: context
            val targetDevice = PolarOfflineGattCoordinator.findEnabledPolarDevice(appContext) { name, mac ->
                PolarOfflineGattCoordinator.isPolarVeritySenseDevice(appContext, name, macAddress = mac)
            }
            when {
                targetDevice == null -> { lastArmingOutcome = ArmingOutcome.SKIPPED_NO_DEVICE; false }
                apiOverride == null && !PolarOfflineArmingPresenceGate.awaitTargetPresence(
                    appContext, targetDevice, expectedGeneration = expectedGeneration
                ) -> {
                    lastArmingOutcome = ArmingOutcome.SKIPPED_NOT_PRESENT
                    Log.d(TAG, "Polar Verity Sense ${targetDevice.polarId} not present; skipping offline arming.")
                    false
                }
                else -> {
                    val mac = targetDevice.macAddress
                    val id = targetDevice.polarId
                    val canProceed = expectedGeneration == null ||
                        PolarOfflineArmingPresenceGate.tryClaimArmingAttempt(mac, id, expectedGeneration)
                    if (expectedGeneration == null) PolarOfflineArmingPresenceGate.markArmingAttempted(mac, id)
                    if (canProceed) executeArming(context, mac, id) else isArmed.get()
                }
            }
        }
    }

    internal suspend fun armConfirmedTargetDuringWorkout(
        context: Context,
        target: PolarOfflineGattCoordinator.PolarTargetDevice,
        expectedGeneration: Long
    ): Boolean {
        val guard = checkPreArmGuard()
        val appCtx = context.applicationContext ?: context
        return when {
            guard != null -> guard
            !PolarOfflineArmingPresenceGate.isSessionGenerationCurrent(expectedGeneration) -> false
            !isArmingInFlight.compareAndSet(false, true) -> {
                PolarOfflineArmingPresenceGate.deferMidWorkoutTargetIfBusy(appCtx, false, expectedGeneration, target) {
                    isArmingInFlight.get()
                }
                false
            }
            else -> try {
                val claimed = !isArmed.get() && PolarOfflineArmingPresenceGate.tryClaimArmingAttempt(
                    target.macAddress, target.polarId, expectedGeneration
                )
                when {
                    isArmed.get() -> true
                    claimed -> executeArming(appCtx, target.macAddress, target.polarId)
                    else -> false
                }
            } finally {
                isArmingInFlight.set(false)
                PolarOfflineArmingPresenceGate.onControllerArmingIdle(appCtx, expectedGeneration, isH10 = false)
            }
        }
    }

    /**
     * Executes PFTP time-sync, stale HR cleanup, and `PolarDeviceDataType.HR` offline recording start
     * under coordinated `MyBTLEDevice` GATT yield (`REQ-SET-108.2`, `REQ-SET-108.3`).
     */
    suspend fun executeArming(context: Context, macAddress: String, polarId: String): Boolean {
        val guardResult = checkPreArmGuard()
        if (guardResult != null) {
            return guardResult
        }

        return try {
            val result = PolarOfflineGattCoordinator.withGattYieldAndPolarApi(
                context = context,
                macAddress = macAddress,
                polarId = polarId,
                features = REQUIRED_ARMING_FEATURES,
                timeoutMs = ARMING_TIMEOUT_MS,
                apiOverride = apiOverride
            ) { api ->
                performArmingSequence(context, api, macAddress, polarId)
            }
            if (result == null) {
                isArmed.set(false)
                lastArmingOutcome = ArmingOutcome.ERROR_FAILED
                lastArmingError = "Arming timed out after $ARMING_TIMEOUT_MS ms"
                Log.w(TAG, "Arming Polar Verity Sense timed out after $ARMING_TIMEOUT_MS ms")
                false
            } else {
                result
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            recordFailure(t)
            false
        }
    }

    private fun checkPreArmGuard(): Boolean? {
        return when {
            getEffectiveSdkInt() < Build.VERSION_CODES.TIRAMISU -> {
                lastArmingOutcome = ArmingOutcome.SKIPPED_UNSUPPORTED_API
                false
            }
            isArmed.get() -> {
                lastArmingOutcome = ArmingOutcome.SKIPPED_ALREADY_ARMED
                true
            }
            else -> null
        }
    }

    /**
     * Stops active HR offline recording, locates the matching [PolarOfflineRecordingEntry] for
     * `[windowStartMs, windowEndMs]`, and fetches [PolarOfflineRecordingData.HrOfflineRecording] (`ATT-7924`).
     */
    suspend fun stopAndFetchOfflineHr(
        context: Context,
        macAddress: String?,
        polarId: String,
        windowStartMs: Long,
        windowEndMs: Long
    ): VerityOfflineHrFetchResult {
        if (getEffectiveSdkInt() < Build.VERSION_CODES.TIRAMISU) {
            return VerityOfflineHrFetchResult(null, null, stoppedSuccessfully = false)
        }

        return try {
            PolarOfflineGattCoordinator.withGattYieldAndPolarApi(
                context = context,
                macAddress = macAddress,
                polarId = polarId,
                features = REQUIRED_OFFLINE_FEATURES,
                timeoutMs = FETCH_TIMEOUT_MS,
                apiOverride = apiOverride
            ) { api ->
                if (!PolarOfflineGattCoordinator.connectWithinTimeout(api, polarId, FETCH_TIMEOUT_MS)) {
                    return@withGattYieldAndPolarApi VerityOfflineHrFetchResult(
                        null, null, stoppedSuccessfully = false,
                        errorMessage = "Timed out connecting to $polarId"
                    )
                }
                val ready = PolarOfflineGattCoordinator.awaitFeaturesReady(
                    api, polarId, REQUIRED_OFFLINE_FEATURES, featureTimeoutMs
                )
                if (!ready) {
                    return@withGattYieldAndPolarApi VerityOfflineHrFetchResult(
                        null, null, stoppedSuccessfully = false,
                        errorMessage = "Timed out waiting for FEATURE_POLAR_OFFLINE_RECORDING"
                    )
                }

                val stopped = stopActiveHrIfRunning(api, polarId)
                val entries = api.listOfflineRecordings(polarId).toList()
                val match = selectMatchingHrEntry(entries, windowStartMs, windowEndMs)
                val hrData = if (match != null) {
                    api.getOfflineRecord(polarId, match, secret = null)
                        as? PolarOfflineRecordingData.HrOfflineRecording
                } else {
                    null
                }
                VerityOfflineHrFetchResult(match, hrData, stoppedSuccessfully = stopped)
            } ?: VerityOfflineHrFetchResult(
                null, null, stoppedSuccessfully = false,
                errorMessage = "Timed out after $FETCH_TIMEOUT_MS ms"
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Failed stopAndFetchOfflineHr for $polarId: ${t.message}", t)
            VerityOfflineHrFetchResult(null, null, stoppedSuccessfully = false, errorMessage = t.message)
        }
    }

    /**
     * Removes a previously fetched offline recording [entry] from the Polar optical sensor (`ATT-7924`).
     */
    suspend fun removeOfflineRecord(
        context: Context,
        macAddress: String?,
        polarId: String,
        entry: PolarOfflineRecordingEntry
    ): Boolean {
        if (getEffectiveSdkInt() < Build.VERSION_CODES.TIRAMISU) {
            return false
        }

        return try {
            PolarOfflineGattCoordinator.withGattYieldAndPolarApi(
                context = context,
                macAddress = macAddress,
                polarId = polarId,
                features = REQUIRED_OFFLINE_FEATURES,
                timeoutMs = FETCH_TIMEOUT_MS,
                apiOverride = apiOverride
            ) { api ->
                if (!PolarOfflineGattCoordinator.connectWithinTimeout(api, polarId, FETCH_TIMEOUT_MS)) {
                    return@withGattYieldAndPolarApi false
                }
                val ready = PolarOfflineGattCoordinator.awaitFeaturesReady(
                    api, polarId, REQUIRED_OFFLINE_FEATURES, featureTimeoutMs
                )
                if (!ready) false else { api.removeOfflineRecord(polarId, entry); true }
            } ?: false
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to remove offline record ${entry.path} on $polarId: ${t.message}", t)
            false
        }
    }

    private suspend fun performArmingSequence(
        context: Context,
        api: PolarBleApi,
        macAddress: String,
        polarId: String
    ): Boolean {
        if (!PolarOfflineGattCoordinator.connectWithinTimeout(api, polarId, ARMING_TIMEOUT_MS)) {
            isArmed.set(false)
            lastArmingOutcome = ArmingOutcome.ERROR_FAILED
            lastArmingError = "Connection timed out after $ARMING_TIMEOUT_MS ms"
            return false
        }

        val featuresReady = PolarOfflineGattCoordinator.awaitFeaturesReady(
            api, polarId, REQUIRED_ARMING_FEATURES, featureTimeoutMs
        )
        if (!featuresReady) {
            isArmed.set(false)
            lastArmingOutcome = ArmingOutcome.ERROR_FEATURE_TIMEOUT
            lastArmingError = "Timed out waiting for Polar offline & time-setup features"
            Log.w(TAG, "Timed out waiting for Polar offline features on $polarId")
            return false
        }

        checkAndPerformFtu(api, polarId)

        PolarOfflineCapabilityStore.recordSdkDeviceType(
            context,
            macAddress,
            PolarOfflineCapabilityStore.PolarDeviceType.VERITY_SENSE,
            polarId.takeIf { it.length == 8 }
        )
        api.setLocalTime(polarId, LocalDateTime.now())
        stopActiveHrIfRunning(api, polarId)
        startOfflineRecordingGuarded(api, polarId, PolarBleApi.PolarDeviceDataType.HR)

        synchronized(armedStateLock) {
            armedDeviceId = polarId
            armedMacAddress = macAddress
            currentArmedToken = armedTokenGenerator.incrementAndGet()
            isArmed.set(true)
        }
        lastArmingOutcome = ArmingOutcome.ARMED
        lastArmingError = null
        Log.i(TAG, "Armed Polar Verity Sense offline HR recording on $polarId")
        return true
    }

    /**
     * Starts an offline recording channel while enforcing Verity Sense per-channel `ACC` mutual
     * exclusion against active [PolarOnlineStreamingBridge] online `ACC` streams (`REQ-SET-112.3`).
     */
    internal suspend fun startOfflineRecordingGuarded(
        api: PolarBleApi,
        polarId: String,
        feature: PolarBleApi.PolarDeviceDataType
    ): Boolean {
        if (feature == PolarBleApi.PolarDeviceDataType.ACC &&
            !PolarOfflineGattCoordinator.tryAcquireAccChannel(polarId, PolarOfflineGattCoordinator.ACC_OWNER_OFFLINE)
        ) {
            Log.w(TAG, "Refusing offline ACC recording on $polarId: ACC channel owned by online IMU stream.")
            return false
        }
        api.startOfflineRecording(
            identifier = polarId,
            feature = feature,
            settings = null,
            secret = null
        )
        return true
    }

    private suspend fun stopActiveHrIfRunning(
        api: PolarBleApi,
        polarId: String,
        macAddress: String? = armedMacAddress
    ): Boolean {
        return try {
            PolarStopCleanupGattHoldCoordinator.runDisconnectAwarePftpCall(api, polarId, macAddress, "stopActiveHr") {
                val activeTypes = api.getOfflineRecordingStatus(polarId)
                if (activeTypes.contains(PolarBleApi.PolarDeviceDataType.HR)) {
                    api.stopOfflineRecording(polarId, PolarBleApi.PolarDeviceDataType.HR)
                }
            }
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            if (isSystemBusyError(t) || PolarStopCleanupGattHoldCoordinator.isDisconnectThrowable(t)) throw t
            Log.w(TAG, "Non-fatal error stopping offline HR on $polarId: ${formatErr(t)}")
            false
        }
    }

    internal suspend fun checkAndPerformFtu(api: PolarBleApi, polarId: String) {
        try {
            if (!api.isFtuDone(polarId)) {
                Log.i(TAG, "Polar Verity Sense $polarId requires FTU; provisioning default config.")
                val ftuConfig = PolarFirstTimeUseConfig(
                    gender = PolarFirstTimeUseConfig.Gender.MALE,
                    birthDate = java.time.LocalDate.of(1990, 1, 1),
                    height = 175.0f,
                    weight = 70.0f,
                    maxHeartRate = 190,
                    vo2Max = 45,
                    restingHeartRate = 60,
                    trainingBackground = 30,
                    deviceTime = LocalDateTime.now().toString(),
                    typicalDay = PolarFirstTimeUseConfig.TypicalDay.MOSTLY_MOVING,
                    sleepGoalMinutes = 480
                )
                api.doFirstTimeUse(polarId, ftuConfig)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            if (isSystemBusyError(t)) throw t
            Log.w(TAG, "Non-fatal error checking or performing FTU on $polarId: ${t.message}")
        }
    }

    data class VeritySwimSession(
        val reference: PolarTrainingSessionReference,
        val startTimeMs: Long,
        val durationMs: Long,
        val hrSamples: List<Int>,
        val turnTimestampsMs: List<Long>
    )

    private data class StopBackfillContext(
        val workoutId: Long,
        val baseFileName: String,
        val polarId: String,
        val macAddress: String?,
        val windowStartMs: Long,
        val windowEndMs: Long,
        val needsBackfill: Boolean
    )

    private data class StopSessionOutcome(
        val success: Boolean,
        val matchedPath: String? = null,
        val failureReason: PolarSyncFailureReason? = null
    )

    private suspend fun executeStopBackfillSession(
        appContext: Context,
        backfillCtx: StopBackfillContext,
        onConnected: () -> Unit = {}
    ): StopSessionOutcome {
        var matchedPath: String? = null
        var connected = false
        var failureReason: PolarSyncFailureReason? = null
        val success = PolarOfflineGattCoordinator.withGattYieldAndPolarApi(
            context = appContext,
            macAddress = backfillCtx.macAddress,
            polarId = backfillCtx.polarId,
            features = REQUIRED_OFFLINE_FEATURES,
            timeoutMs = BACKFILL_TIMEOUT_MS,
            apiOverride = apiOverride
        ) { api ->
            val session = connectAndMatchSession(
                api = api, polarId = backfillCtx.polarId, macAddress = backfillCtx.macAddress,
                windowStartMs = backfillCtx.windowStartMs, windowEndMs = backfillCtx.windowEndMs,
                preferredPath = null, toleranceMs = ENTRY_MATCH_TOLERANCE_MS,
                connectTimeoutMs = stopConnectionTimeoutMs, onConnected = { connected = true; onConnected() }
            )
            matchedPath = session.path
            val ok = handleStopBackfillMatch(api, appContext, backfillCtx, session)
            if (!ok) {
                failureReason = when {
                    !session.ready -> session.failureReason ?: PolarSyncFailureReason.SENSOR_UNREACHABLE
                    session.offlineEntry == null && session.swimSession == null ->
                        session.failureReason ?: PolarSyncFailureReason.NO_RECORDING_FOUND
                    else -> PolarSyncFailureReason.PROTOCOL_ERROR
                }
            }
            ok
        } ?: run {
            failureReason = PolarSyncFailureClassifier.timeoutFailure(connected).failureReason
            false
        }
        return StopSessionOutcome(
            success = success,
            matchedPath = matchedPath,
            failureReason = if (success) null else failureReason
        )
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod")
    private suspend fun executePendingSyncSession(
        appContext: Context,
        workoutId: Long,
        summariesDb: WorkoutSummariesDatabaseManager,
        pendingData: WorkoutSummariesDatabaseManager.PolarPendingSyncData?,
        polarId: String,
        macAddress: String?
    ): PolarSyncResult {
        val preferredPath = stripVerityPrefix(pendingData?.exerciseId)
        val windowStartMs = pendingData?.expectedStartMs ?: 0L
        val windowEndMs = pendingData?.expectedEndMs ?: 0L
        val repo = WorkoutRepository.getInstance(appContext)
        val baseFileName = repo.getBaseFileName(workoutId) ?: summariesDb.getBaseFileName(workoutId)
        var connected = false
        return try {
            PolarOfflineGattCoordinator.withGattYieldAndPolarApi(
                context = appContext,
                macAddress = macAddress,
                polarId = polarId,
                features = REQUIRED_OFFLINE_FEATURES,
                timeoutMs = BACKFILL_TIMEOUT_MS,
                apiOverride = apiOverride
            ) { api ->
                val session = connectAndMatchSession(
                    api = api, polarId = polarId, macAddress = macAddress,
                    windowStartMs = windowStartMs, windowEndMs = windowEndMs,
                    preferredPath = preferredPath, toleranceMs = PENDING_MATCH_TOLERANCE_MS,
                    onConnected = { connected = true }
                )
                var alreadyCompleteFastPath = false
                val outcome = when {
                    !session.ready -> PolarSyncResult.failure(
                        session.failureReason ?: PolarSyncFailureReason.SENSOR_UNREACHABLE
                    )
                    session.offlineEntry != null &&
                        !baseFileName.isNullOrEmpty() &&
                        !shouldBackfill(appContext, baseFileName) -> {
                        alreadyCompleteFastPath = true
                        Log.i(TAG, "Verity pending fast path: workoutId=$workoutId entry=${session.offlineEntry.path}")
                        summariesDb.clearPolarSyncPending(workoutId)
                        repo.refreshWorkout(workoutId)
                        PolarSyncResult.SUCCESS
                    }
                    session.offlineEntry != null -> {
                        val hrData = api.getOfflineRecord(polarId, session.offlineEntry, secret = null)
                            as? PolarOfflineRecordingData.HrOfflineRecording
                        val ok = hrData != null && applyBackfillAndCommit(
                            appContext, workoutId, baseFileName, hrData,
                            windowStartMs, true, session.offlineEntry.path, windowEndMs
                        )
                        PolarSyncFailureClassifier.protocolOrSuccess(ok)
                    }
                    session.swimSession != null -> {
                        val ok = applySwimBackfillAndCommit(
                            appContext, workoutId, baseFileName, session.swimSession, windowStartMs, true
                        )
                        PolarSyncFailureClassifier.protocolOrSuccess(ok)
                    }
                    else -> PolarSyncResult.failure(session.failureReason ?: PolarSyncFailureReason.NO_RECORDING_FOUND)
                }
                if (outcome.success) {
                    PolarRetrySyncCoordinator.clearState(workoutId)
                    if (session.offlineEntry != null) {
                        api.removeOfflineRecord(polarId, session.offlineEntry)
                        Log.i(TAG, "Verity pending removed ${session.offlineEntry.path} (wId=$workoutId)")
                    } else if (session.swimRef != null) {
                        api.deleteTrainingSession(polarId, session.swimRef)
                        Log.i(TAG, "Verity pending deleted swim ${session.swimRef.path} (wId=$workoutId)")
                    }
                    if (!alreadyCompleteFastPath) reexportUpdatedWorkout(appContext, repo, workoutId, baseFileName)
                }
                outcome
            } ?: PolarSyncFailureClassifier.timeoutFailure(connected)
        } catch (tce: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            PolarSyncFailureClassifier.timeoutFailure(connected, tce.message)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.e(TAG, "Exception during Polar Verity Sense syncPendingWorkout: ${t.message}", t)
            if (isSystemBusyError(t)) {
                val busyTag = "${VERITY_SWIM_BUSY_PREFIX.removePrefix(VERITY_EXERCISE_PREFIX)}$polarId"
                recordPendingSync(appContext, workoutId, polarId, busyTag, windowStartMs, windowEndMs)
            }
            PolarSyncFailureClassifier.classifyThrowable(t, connected = connected)
        }
    }

    private data class MatchedSession(
        val ready: Boolean,
        val offlineEntry: PolarOfflineRecordingEntry? = null,
        val swimRef: PolarTrainingSessionReference? = null,
        val swimSession: VeritySwimSession? = null,
        val path: String? = offlineEntry?.path ?: swimRef?.path,
        val failureReason: PolarSyncFailureReason? = null
    )

    @Suppress(
        "LongMethod", "CyclomaticComplexMethod", "NestedBlockDepth", "ReturnCount", "ThrowsCount", "LongParameterList"
    )
    private suspend fun connectAndMatchSession(
        api: PolarBleApi,
        polarId: String,
        macAddress: String? = armedMacAddress,
        windowStartMs: Long,
        windowEndMs: Long,
        preferredPath: String?,
        toleranceMs: Long,
        connectTimeoutMs: Long = BACKFILL_TIMEOUT_MS,
        onConnected: () -> Unit = {}
    ): MatchedSession {
        if (!PolarOfflineGattCoordinator.connectWithinTimeout(api, polarId, connectTimeoutMs)) {
            Log.w(TAG, "Polar Verity Sense connection timed out after $connectTimeoutMs ms for $polarId")
            return MatchedSession(ready = false, failureReason = PolarSyncFailureReason.SENSOR_UNREACHABLE)
        }
        onConnected()
        val ready = PolarOfflineGattCoordinator.awaitFeaturesReady(
            api, polarId, REQUIRED_OFFLINE_FEATURES, featureTimeoutMs
        )
        if (!ready) return MatchedSession(ready = false, failureReason = PolarSyncFailureReason.TRANSFER_TIMEOUT)
        try {
            stopActiveHrIfRunning(api, polarId, macAddress)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            if (isSystemBusyError(t)) throw t
            if (PolarStopCleanupGattHoldCoordinator.isDisconnectThrowable(t)) {
                Log.w(TAG, "Verity $polarId disconnected during stopActiveHr: ${formatErr(t)}")
                return MatchedSession(ready = false, failureReason = PolarSyncFailureReason.SENSOR_UNREACHABLE)
            }
        }
        var listingFailureReason: PolarSyncFailureReason? = null
        val entries = try {
            runPftp(api, polarId, macAddress, "listOfflineRecordings") {
                api.listOfflineRecordings(polarId).toList()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            if (isSystemBusyError(t)) throw t
            if (PolarStopCleanupGattHoldCoordinator.isDisconnectThrowable(t)) {
                Log.w(TAG, "Verity $polarId disconnected during listOfflineRecordings: ${formatErr(t)}")
                return MatchedSession(ready = false, failureReason = PolarSyncFailureReason.SENSOR_UNREACHABLE)
            }
            listingFailureReason = PolarSyncFailureClassifier.classifyThrowable(t, connected = true).failureReason
            Log.w(TAG, "Error listing offline recordings on $polarId: ${formatErr(t)}")
            emptyList()
        }
        val match = selectMatchingHrEntry(entries, windowStartMs, windowEndMs, preferredPath, toleranceMs)
        if (match != null) return MatchedSession(ready = true, offlineEntry = match)
        val trainingRefs = if (!PolarOfflineGattCoordinator.isAnyFeatureReadyAcrossAliases(
                api, polarId, SWIM_TRAINING_PFTP_FEATURES
            )
        ) {
            Log.d(TAG, "Skipping swim training lookup on $polarId: PFTP training feature not ready"); emptyList()
        } else try {
            runPftp(api, polarId, macAddress, "getTrainingSessionReferences") {
                api.getTrainingSessionReferences(polarId).toList()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            if (isSystemBusyError(t)) throw t
            if (PolarStopCleanupGattHoldCoordinator.isDisconnectThrowable(t)) {
                Log.w(TAG, "Verity $polarId disconnected during getTrainingSessionRefs: ${formatErr(t)}")
                return MatchedSession(ready = false, failureReason = PolarSyncFailureReason.SENSOR_UNREACHABLE)
            }
            listingFailureReason = listingFailureReason
                ?: PolarSyncFailureClassifier.classifyThrowable(t, connected = true).failureReason
            Log.w(TAG, "Error listing training session refs on $polarId: ${formatErr(t)}")
            emptyList()
        }
        for (ref in trainingRefs) {
            if (preferredPath != null && ref.path != preferredPath && !ref.path.contains(preferredPath)) continue
            val session = try {
                runPftp(api, polarId, macAddress, "getTrainingSession") { api.getTrainingSession(polarId, ref) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                if (isSystemBusyError(t)) throw t
                if (PolarStopCleanupGattHoldCoordinator.isDisconnectThrowable(t)) {
                    Log.w(TAG, "Verity $polarId disconnected during getTrainingSession: ${formatErr(t)}")
                    return MatchedSession(ready = false, failureReason = PolarSyncFailureReason.SENSOR_UNREACHABLE)
                }
                listingFailureReason = listingFailureReason
                    ?: PolarSyncFailureClassifier.classifyThrowable(t, connected = true).failureReason
                Log.w(TAG, "Error fetching training session ${ref.path} on $polarId: ${formatErr(t)}")
                null
            } ?: continue
            val parsed = parseSwimTrainingSession(session)
            if (parsed != null) {
                val inWindow = if (windowStartMs <= 0L) true else {
                    val effectiveEndMs = if (windowEndMs >= windowStartMs) windowEndMs else windowStartMs
                    parsed.startTimeMs in (windowStartMs - toleranceMs)..(effectiveEndMs + toleranceMs)
                }
                if (inWindow) return MatchedSession(ready = true, swimRef = ref, swimSession = parsed)
            }
        }
        return MatchedSession(ready = true, failureReason = listingFailureReason)
    }

    private suspend fun handleStopBackfillMatch(
        api: PolarBleApi,
        appContext: Context,
        backfillCtx: StopBackfillContext,
        session: MatchedSession
    ): Boolean {
        val pid = backfillCtx.polarId
        val mac = backfillCtx.macAddress
        return when {
            !session.ready -> false
            !backfillCtx.needsBackfill -> {
                if (session.offlineEntry != null) {
                    runPftp(api, pid, mac, "removeOfflineRecord") {
                        api.removeOfflineRecord(pid, session.offlineEntry)
                    }
                    Log.i(TAG, "Verity zero-gap removed ${session.offlineEntry.path} (wId=${backfillCtx.workoutId})")
                } else if (session.swimRef != null) {
                    runPftp(api, pid, mac, "deleteTrainingSession") {
                        api.deleteTrainingSession(pid, session.swimRef)
                    }
                    Log.i(TAG, "Verity zero-gap deleted ${session.swimRef.path} (wId=${backfillCtx.workoutId})")
                }
                true
            }
            session.offlineEntry == null && session.swimSession == null -> {
                Log.w(TAG, "No matching Verity Sense HR or swim entry found for workout ${backfillCtx.workoutId}")
                false
            }
            session.offlineEntry != null -> {
                val hrData = runPftp(api, pid, mac, "getOfflineRecord", BACKFILL_TIMEOUT_MS) {
                    api.getOfflineRecord(pid, session.offlineEntry, secret = null)
                } as? PolarOfflineRecordingData.HrOfflineRecording
                val committed = if (hrData != null) {
                    applyBackfillAndCommit(
                        appContext, backfillCtx.workoutId, backfillCtx.baseFileName, hrData,
                        backfillCtx.windowStartMs, false, session.offlineEntry.path, backfillCtx.windowEndMs
                    )
                } else {
                    Log.w(TAG, "Verity getOfflineRecord null: wId=${backfillCtx.workoutId}")
                    false
                }
                if (committed) {
                    runPftp(api, pid, mac, "removeOfflineRecord") {
                        api.removeOfflineRecord(pid, session.offlineEntry)
                    }
                    Log.i(TAG, "Verity backfill removed ${session.offlineEntry.path} (wId=${backfillCtx.workoutId})")
                }
                committed
            }
            session.swimSession != null && session.swimRef != null -> {
                val committed = applySwimBackfillAndCommit(
                    appContext, backfillCtx.workoutId, backfillCtx.baseFileName,
                    session.swimSession, backfillCtx.windowStartMs, false
                )
                if (committed) {
                    runPftp(api, pid, mac, "deleteTrainingSession") {
                        api.deleteTrainingSession(pid, session.swimRef)
                    }
                }
                committed
            }
            else -> false
        }
    }

    @VisibleForTesting
    internal fun applySwimBackfillAndCommit(
        appContext: Context,
        workoutId: Long,
        baseFileName: String?,
        swimSession: VeritySwimSession,
        fallbackAnchorMs: Long,
        clearPendingFlag: Boolean
    ): Boolean {
        val anchorMs = if (swimSession.startTimeMs > 0L) swimSession.startTimeMs else fallbackAnchorMs
        val hrPairs = buildHrPairsFromIntList(swimSession.hrSamples, anchorMs)
        if (!baseFileName.isNullOrEmpty() && hrPairs.isNotEmpty()) {
            PolarOfflineGattCoordinator.patchMissingHeartRateAndRecordSensorType(
                appContext,
                workoutId,
                baseFileName,
                anchorMs,
                hrPairs
            )
            recomputeHrSummaryMetrics(appContext, workoutId, baseFileName)
        }

        // REQ-SET-111.1: Auto-assign Swim sport type
        val sportTypesRepo = SportTypesRepository.getInstance(appContext)
        val swimSportId = sportTypesRepo.ensureSwimSportTypeExists()

        // REQ-SET-111.2: Pool-length distance & turn extraction
        val poolLengthM = poolLengthOverrideMeters ?: try {
            SettingsDataStoreJavaHelper.getDefaultPoolLengthMeters(appContext).toDouble()
        } catch (_: Throwable) {
            25.0
        }
        val validTurns = swimSession.turnTimestampsMs.filter { it > anchorMs }.sorted()
        val lengthCount = validTurns.size + 1
        val totalDistanceM = lengthCount * poolLengthM
        val durationMs = if (swimSession.durationMs > 0L) {
            swimSession.durationMs
        } else if (swimSession.hrSamples.isNotEmpty()) {
            swimSession.hrSamples.size * MILLIS_PER_SECOND
        } else {
            lengthCount * 30_000L
        }

        if (!baseFileName.isNullOrEmpty()) {
            val samplesManager = WorkoutSamplesDatabaseManager.getInstance(appContext)
            samplesManager.patchSwimKinematics(baseFileName, anchorMs, durationMs, validTurns, poolLengthM)
        }

        // Persist discrete laps in Laps.db honoring ATT-896
        val lapsManager = LapsDatabaseManager.getInstance(appContext)
        lapsManager.deleteWorkout(workoutId)

        var prevTimeMs = anchorMs
        for (i in 0 until lengthCount) {
            val lapNr = (i + 1).toLong()
            val lapEndMs = if (i < validTurns.size) {
                validTurns[i]
            } else {
                anchorMs + durationMs
            }
            val lapDurSec = Math.max(1, ((lapEndMs - prevTimeMs) / 1000L).toInt())
            val lapSpeedMps = if (lapDurSec > 0) poolLengthM / lapDurSec else 0.0
            lapsManager.saveLap(workoutId, lapNr, lapDurSec, poolLengthM, lapSpeedMps)
            prevTimeMs = lapEndMs
        }

        val avgSpeedMps = if (durationMs > 0) totalDistanceM / (durationMs / 1000.0) else 0.0

        // Update WorkoutSummaries.db
        val summariesManager = WorkoutSummariesDatabaseManager.getInstance(appContext)
        summariesManager.updateSwimMetrics(
            workoutId,
            swimSportId,
            BSportType.UNKNOWN.name,
            totalDistanceM,
            lengthCount,
            avgSpeedMps
        )

        // Update WorkoutRepository sport
        val workoutRepo = WorkoutRepository.getInstance(appContext)
        workoutRepo.updateWorkoutSport(workoutId, swimSportId, BSportType.UNKNOWN)

        if (clearPendingFlag) {
            summariesManager.clearPolarSyncPending(workoutId)
        }
        workoutRepo.refreshWorkout(workoutId)
        return true
    }

    @VisibleForTesting
    internal fun buildHrPairsFromIntList(
        hrSamples: List<Int>,
        anchorMs: Long
    ): List<android.util.Pair<Long, Int>> =
        PolarOfflineHrTimestampAligner.alignIntHrSamples(hrSamples, anchorMs)
            .map { (ts, bpm) -> android.util.Pair(ts, bpm) }

    @VisibleForTesting
    internal fun extractTurnTimestamps(
        distanceSamples: List<Float>,
        startMs: Long,
        sampleIntervalMs: Long = MILLIS_PER_SECOND
    ): List<Long> =
        PolarOfflineHrTimestampAligner.extractTurnTimestamps(distanceSamples, startMs, sampleIntervalMs)

    @VisibleForTesting
    internal fun parsePbLocalDateTime(pbDateTime: Types.PbLocalDateTime?): Long? =
        PolarOfflineHrTimestampAligner.parsePbLocalDateTimeMs(pbDateTime)

    @VisibleForTesting
    internal fun parsePbDuration(pbDuration: Types.PbDuration?): Long {
        if (pbDuration == null) return 0L
        return (pbDuration.hours * 3600L + pbDuration.minutes * 60L + pbDuration.seconds) * 1000L + pbDuration.millis
    }

    @VisibleForTesting
    internal fun parseSwimTrainingSession(session: PolarTrainingSession): VeritySwimSession? {
        val summary = session.sessionSummary
        val summarySport = if (summary != null && summary.hasSport()) summary.sport.value else -1L

        val exercise = session.exercises.firstOrNull { ex ->
            val exSummary = ex.exerciseSummary
            val exSport = if (exSummary != null && exSummary.hasSport()) exSummary.sport.value else -1L
            exSport == POLAR_SPORT_POOL_SWIMMING || summarySport == POLAR_SPORT_POOL_SWIMMING
        } ?: session.exercises.firstOrNull().takeIf { summarySport == POLAR_SPORT_POOL_SWIMMING }

        if (exercise == null && summarySport != POLAR_SPORT_POOL_SWIMMING) {
            return null
        }

        val exSummary = exercise?.exerciseSummary
        val startPb = when {
            exSummary != null && exSummary.hasStart() -> exSummary.start
            summary != null && summary.hasStart() -> summary.start
            else -> null
        }
        val startMs = parsePbLocalDateTime(startPb)
            ?: session.reference.date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

        val durationPb = when {
            exSummary != null && exSummary.hasDuration() -> exSummary.duration
            summary != null && summary.hasDuration() -> summary.duration
            else -> null
        }
        val durationMs = parsePbDuration(durationPb)

        val samples = exercise?.samples
        val hrList = samples?.heartRateSamplesList ?: emptyList()
        val distanceList = samples?.distanceSamplesList ?: emptyList()
        val turns = extractTurnTimestamps(distanceList, startMs)

        return VeritySwimSession(
            reference = session.reference,
            startTimeMs = startMs,
            durationMs = durationMs,
            hrSamples = hrList,
            turnTimestampsMs = turns
        )
    }


    @Suppress("LongParameterList")
    private fun applyBackfillAndCommit(
        appContext: Context,
        workoutId: Long,
        baseFileName: String?,
        hrData: PolarOfflineRecordingData.HrOfflineRecording,
        fallbackAnchorMs: Long,
        clearPendingFlag: Boolean,
        entryPath: String? = null,
        windowEndMs: Long = 0L
    ): Boolean {
        val anchorMs = resolveRecordingAnchorMs(hrData, fallbackAnchorMs)
        val aligned = alignHrSamples(hrData, anchorMs)
        val hrPairs = aligned.map { (timestampMs, bpm) -> android.util.Pair(timestampMs, bpm) }
        val hrValues = aligned.map { it.second }
        val firstSampleMs = aligned.firstOrNull()?.first
        val lastSampleMs = aligned.lastOrNull()?.first

        fun logOutcome(patched: Int, committed: Boolean, reason: String? = null) {
            val suffix = reason?.let { " reason=$it" }.orEmpty()
            val msg = PolarOfflineHrTimestampAligner.formatBackfillDiagnostics(
                controller = "Verity", workoutId = workoutId, entryPath = entryPath,
                rawStartTime = hrData.startTime, anchorMs = anchorMs,
                windowStartMs = fallbackAnchorMs, windowEndMs = windowEndMs,
                hrValues = hrValues, firstSampleMs = firstSampleMs, lastSampleMs = lastSampleMs,
                patchedCount = patched, committed = committed, flashRemoved = committed
            ) + suffix
            if (committed) Log.i(TAG, msg) else Log.w(TAG, msg)
        }

        if (baseFileName.isNullOrEmpty() || hrPairs.isEmpty()) {
            logOutcome(0, false, if (baseFileName.isNullOrEmpty()) "missing_base_file_name" else "empty_valid_hr_samples")
            return false
        }

        val patchedCount = PolarOfflineGattCoordinator.patchMissingHeartRateAndRecordSensorType(
            appContext, workoutId, baseFileName, anchorMs, hrPairs
        )
        if (patchedCount > 0) {
            recomputeHrSummaryMetrics(appContext, workoutId, baseFileName)
            if (clearPendingFlag) WorkoutSummariesDatabaseManager.getInstance(appContext).clearPolarSyncPending(workoutId)
            WorkoutRepository.getInstance(appContext).refreshWorkout(workoutId)
            logOutcome(patchedCount, true)
            return true
        }

        if (WorkoutSamplesDatabaseManager.getInstance(appContext).hasMissingHeartRateSamples(baseFileName)) {
            logOutcome(0, false, "zero_patched_with_missing_hr")
            return false
        }

        if (clearPendingFlag) WorkoutSummariesDatabaseManager.getInstance(appContext).clearPolarSyncPending(workoutId)
        WorkoutRepository.getInstance(appContext).refreshWorkout(workoutId)
        logOutcome(0, true, "already_complete_hr")
        return true
    }

    private fun resolveRecordingAnchorMs(
        hrData: PolarOfflineRecordingData.HrOfflineRecording,
        fallbackAnchorMs: Long
    ): Long = PolarOfflineHrTimestampAligner.resolveHrOfflineAnchorMs(hrData.startTime, fallbackAnchorMs)

    @VisibleForTesting
    internal fun alignHrSamples(
        hrData: PolarOfflineRecordingData.HrOfflineRecording,
        anchorMs: Long
    ): List<Pair<Long, Int>> = PolarOfflineHrTimestampAligner.alignHrSamples(hrData.data.samples, anchorMs)

    private fun recomputeHrSummaryMetrics(
        appContext: Context,
        workoutId: Long,
        baseFileName: String
    ) {
        val samplesManager = WorkoutSamplesDatabaseManager.getInstance(appContext)
        val stats = samplesManager.calcHeartRateStats(baseFileName) ?: return
        val summariesDb = WorkoutSummariesDatabaseManager.getInstance(appContext)
        summariesDb.updateExtremaValue(workoutId, SensorType.HR, ExtremaType.MIN, stats.min, null)
        summariesDb.updateExtremaValue(workoutId, SensorType.HR, ExtremaType.MAX, stats.max, null)
        summariesDb.updateExtremaValue(workoutId, SensorType.HR, ExtremaType.AVG, stats.avg, null, stats.count)

        try {
            val repo = WorkoutRepository.getInstance(appContext)
            val telemetry = repo.getPowerSpeedHrSamples(baseFileName)
            val hasHrAndKinematic = telemetry.hrSamples.isNotEmpty() &&
                (telemetry.powerSamples.isNotEmpty() || telemetry.speedSamples.isNotEmpty())
            if (hasHrAndKinematic) {
                val sportName = summariesDb.getString(
                    workoutId,
                    WorkoutSummariesDatabaseManager.WorkoutSummaries.B_SPORT
                )
                val sportType = BSportType.entries.firstOrNull { it.name == sportName } ?: BSportType.UNKNOWN
                val aerobicResult = PowerPhysiologyCalculator.computeAerobicEfficiencyAndDecoupling(
                    telemetry.powerSamples,
                    telemetry.speedSamples,
                    telemetry.hrSamples,
                    sportType
                )
                val targetSensor = if (aerobicResult.isPowerBased) SensorType.POWER else SensorType.SPEED_mps
                aerobicResult.efficiencyFactor?.let { ef ->
                    summariesDb.updateExtremaValue(workoutId, targetSensor, ExtremaType.EFFICIENCY_FACTOR, ef, null)
                }
                aerobicResult.decouplingPct?.let { dec ->
                    summariesDb.updateExtremaValue(workoutId, targetSensor, ExtremaType.AEROBIC_DECOUPLING, dec, null)
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Non-fatal error recomputing HR aerobic efficiency for $workoutId: ${t.message}")
        }
    }

    private fun reexportUpdatedWorkout(
        appContext: Context,
        repo: WorkoutRepository,
        workoutId: Long,
        baseFileName: String?
    ) {
        val updatedWorkout = try {
            repo.allWorkouts.value.find { it.id == workoutId }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to resolve refreshed workout $workoutId for re-export: ${t.message}")
            null
        } ?: return

        try {
            val exportManager = ExportManager(appContext)
            if (!baseFileName.isNullOrEmpty()) {
                exportManager.invalidateWorkoutExport(baseFileName)
            }
            exportManager.exportWorkout(updatedWorkout)
        } catch (t: Throwable) {
            Log.w(TAG, "Non-fatal export exception after Verity Sense deferred sync: ${t.message}")
        }
    }

    private fun resolveTargetIdsForStop(appContext: Context): Pair<String?, String?> {
        var targetId = armedDeviceId
        var targetMac = armedMacAddress
        if (targetId == null) {
            val target = PolarOfflineGattCoordinator.findEnabledPolarDevice(appContext) { name, mac ->
                PolarOfflineGattCoordinator.isPolarVeritySenseDevice(appContext, name, macAddress = mac)
            }
            targetId = target?.polarId
            targetMac = target?.macAddress
        }
        return targetId to targetMac
    }

    private fun resolveTargetIdsForRetry(
        appContext: Context,
        persistedDeviceId: String?
    ): Pair<String?, String?> {
        val resolvedId = persistedDeviceId?.takeIf { it.isNotBlank() }
            ?: armedDeviceId
            ?: PolarOfflineGattCoordinator.findEnabledPolarDevice(appContext) { name, mac ->
                PolarOfflineGattCoordinator.isPolarVeritySenseDevice(appContext, name, macAddress = mac)
            }?.polarId
        val resolvedMac = resolvedId?.let { id ->
            PolarOfflineGattCoordinator.findMacAddressForPolarId(appContext, id) ?: armedMacAddress
        }
        return resolvedId to resolvedMac
    }

    private suspend fun <T> runPftp(
        api: PolarBleApi, pid: String, mac: String?, op: String,
        timeoutMs: Long = PolarStopCleanupGattHoldCoordinator.stopPftpOpTimeoutMs,
        block: suspend () -> T
    ): T = PolarStopCleanupGattHoldCoordinator.runDisconnectAwarePftpCall(api, pid, mac, op, timeoutMs, block)

    private fun formatErr(t: Throwable): String = "${t.javaClass.simpleName}: ${t.message}"

    private fun recordPendingSync(
        context: Context, workoutId: Long, targetId: String?,
        matchedPath: String?, windowStartMs: Long, windowEndMs: Long
    ) {
        val id = targetId ?: armedDeviceId
        val exId = "$VERITY_EXERCISE_PREFIX${matchedPath.orEmpty()}"
        WorkoutSummariesDatabaseManager.getInstance(context)
            .setPolarSyncPending(workoutId, id, exId, windowStartMs, windowEndMs)
    }

    private fun stripVerityPrefix(exerciseId: String?): String? {
        if (exerciseId.isNullOrBlank() || exerciseId.startsWith(VERITY_SWIM_BUSY_PREFIX)) return null
        return exerciseId.removePrefix(VERITY_EXERCISE_PREFIX).takeIf { it.isNotBlank() }
    }

    private fun resetArmedState(expectedToken: Long = 0L) = synchronized(armedStateLock) {
        if (expectedToken == 0L || currentArmedToken == expectedToken) {
            isArmed.set(false); armedDeviceId = null; armedMacAddress = null
        }
    }

    private fun showSyncNotification(context: Context) {
        try {
            val builder = NotificationCompat.Builder(context, TrainingApplication.NOTIFICATION_CHANNEL__TRACKING_2)
                .setSmallIcon(R.drawable.ic_stat_notify_logo)
                .setContentTitle(context.getString(R.string.notification_polar_verity_syncing_title))
                .setContentText(context.getString(R.string.notification_polar_verity_syncing_desc))
                .setPriority(NotificationCompat.PRIORITY_LOW).setOngoing(true).setAutoCancel(false)
            val perm = Manifest.permission.POST_NOTIFICATIONS
            val hasPerm = ActivityCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
            if (hasPerm || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                NotificationManagerCompat.from(context).notify(POLAR_VERITY_SYNC_NOTIFICATION_ID, builder.build())
            }
        } catch (t: Throwable) { Log.w(TAG, "Could not show Verity sync notification: ${t.message}") }
    }

    private fun dismissSyncNotification(context: Context) {
        try { NotificationManagerCompat.from(context).cancel(POLAR_VERITY_SYNC_NOTIFICATION_ID) }
        catch (t: Throwable) { Log.w(TAG, "Could not dismiss Verity sync notification: ${t.message}") }
    }

    private fun selectMatchingHrEntry(
        entries: List<PolarOfflineRecordingEntry>, windowStartMs: Long, windowEndMs: Long,
        preferredPath: String? = null, toleranceMs: Long = ENTRY_MATCH_TOLERANCE_MS
    ): PolarOfflineRecordingEntry? = PolarOfflineHrTimestampAligner.selectMatchingHrEntry(
        entries, windowStartMs, windowEndMs, preferredPath, toleranceMs
    )

    private fun recordFailure(t: Throwable) {
        isArmed.set(false)
        if (isSystemBusyError(t)) {
            lastArmingOutcome = ArmingOutcome.ERROR_SYSTEM_BUSY
            lastArmingError = t.message ?: SYSTEM_BUSY_ERROR_NAME
            Log.w(TAG, "Polar Verity Sense reported SYSTEM_BUSY during offline arming; continuing workout start.")
        } else {
            lastArmingOutcome = ArmingOutcome.ERROR_FAILED
            lastArmingError = t.message ?: t.javaClass.simpleName
            Log.w(TAG, "Non-blocking failure during Polar Verity Sense offline arming: ${t.message}", t)
        }
    }

    internal fun isSystemBusyError(t: Throwable): Boolean {
        var current: Throwable? = t
        var found = false
        var depth = 0
        while (current != null && !found && depth < PolarSyncFailureClassifier.MAX_CAUSE_DEPTH) {
            val isPftpBusy = current is BlePsFtpUtils.PftpResponseError &&
                current.errorName.equals(SYSTEM_BUSY_ERROR_NAME, ignoreCase = true)
            val hasBusyMessage = current.message?.contains(SYSTEM_BUSY_ERROR_NAME, ignoreCase = true) == true
            found = isPftpBusy || hasBusyMessage
            val next = current.cause
            current = if (next === current) null else next
            depth++
        }
        return found
    }
}
