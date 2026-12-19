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
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.RrBeatEvent
import com.atrainingtracker.banalservice.devices.bluetooth_le.MyBTLEDevice
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesHrRrBackfillHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.hrv.HrvPostWorkoutRecomputer
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrInterval
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrRepository
import com.atrainingtracker.trainingtracker.tracker.PostWorkoutPhysiologyRecomputer
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.polar.sdk.api.PolarBleApi
import com.polar.sdk.api.PolarH10OfflineExerciseApi
import com.polar.sdk.api.model.PolarExerciseData
import com.polar.sdk.api.model.PolarExerciseEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/**
 * Controller for Polar H10 offline RR interval exercise recording (ATT-7762, REQ-SET-104)
 * and workout stop backfill / export gating (ATT-7918, REQ-SET-105).
 *
 * Implements Android 13+ (API 33) isolation, GATT handoff/arbitration with [MyBTLEDevice],
 * automated device clock synchronization, stale exercise cleanup, single-shot [PolarH10OfflineExerciseApi.SampleType.RR]
 * recording arming, zero-gap fast path bypass, gap-only SQLite patching, post-backfill HRV summary
 * recomputation, and transactional slot cleanup.
 */
@Suppress(
    "LargeClass",
    "LongMethod",
    "CyclomaticComplexMethod",
    "NestedBlockDepth",
    "TooGenericExceptionCaught",
    "ReturnCount",
    "ThrowsCount",
    "MaxLineLength",
    "MagicNumber",
    "PackageNaming",
    "UnusedParameter"
)
object PolarH10OfflineController {

    private const val TAG = "PolarH10OfflineCtrl"
    const val ARMING_TIMEOUT_MS = 15_000L
    const val FETCH_EXERCISE_TIMEOUT_MS = 120_000L
    const val PENDING_CONNECTION_TIMEOUT_MS = 30_000L
    const val PFTP_CLEANUP_TIMEOUT_MS = 30_000L
    const val PFTP_RECONNECT_SETTLE_DELAY_MS = 500L
    const val PMD_STOP_SETTLE_DELAY_MS = 150L
    const val MAX_PFTP_RECOVERY_ATTEMPTS = 1
    const val BACKFILL_TIMEOUT_MS = FETCH_EXERCISE_TIMEOUT_MS
    private const val PFTP_CONTROL_HEADROOM_MS = 15_000L
    const val POLAR_SYNC_NOTIFICATION_ID = 8045

    private data class FetchedH10Exercise(
        val entry: PolarExerciseEntry,
        val hrSamples: List<Int>
    )

    private sealed class Phase1FetchOutcome {
        object ZeroGapDone : Phase1FetchOutcome()
        data class Fetched(
            val entries: List<FetchedH10Exercise>,
            val allSucceeded: Boolean,
            val lastFailure: PolarSyncResult? = null
        ) : Phase1FetchOutcome()
        data class Failed(val result: PolarSyncResult) : Phase1FetchOutcome()
    }

    private sealed class SingleFetchOutcome {
        data class Success(val data: PolarExerciseData) : SingleFetchOutcome()
        data class Failure(val result: PolarSyncResult, val recoverable303: Boolean) : SingleFetchOutcome()
    }

    private val H10_OFFLINE_FEATURES = setOf(
        PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_H10_EXERCISE_RECORDING,
        PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_DEVICE_TIME_SETUP
    )

    private val H10_SYNC_FEATURES = setOf(
        PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_H10_EXERCISE_RECORDING
    )

    private val isArmed = AtomicBoolean(false)
    private val isArmingInFlight = AtomicBoolean(false)
    private val stopCleanupHoldToken = AtomicLong(0L)
    private val armedStateLock = Any()
    private val armedTokenGenerator = AtomicLong(0L)
    @Volatile
    private var currentArmedToken: Long = 0L
    private var scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    @Volatile
    private var sessionStartTimeMs: Long = 0L
    @Volatile
    private var recordingStartTimeMs: Long = 0L
    @Volatile
    private var armedDeviceId: String? = null
    @Volatile
    private var armedMacAddress: String? = null
    private var armedExerciseId: String? = null

    @VisibleForTesting var dispatcher: CoroutineDispatcher = Dispatchers.IO
    @VisibleForTesting var apiOverride: PolarBleApi? = null
    @VisibleForTesting var sdkIntOverride: Int? = null
    @VisibleForTesting var stopConnectionTimeoutMs: Long = PolarOfflineGattCoordinator.STOP_CONNECTION_TIMEOUT_MS
    @VisibleForTesting var pendingConnectionTimeoutMs: Long = PENDING_CONNECTION_TIMEOUT_MS
    @VisibleForTesting var featureTimeoutMs: Long = PolarOfflineGattCoordinator.FEATURE_READY_TIMEOUT_MS
    @VisibleForTesting var fetchExerciseTimeoutMs: Long = FETCH_EXERCISE_TIMEOUT_MS
    @VisibleForTesting var pftpCleanupTimeoutMs: Long = PFTP_CLEANUP_TIMEOUT_MS
    @VisibleForTesting var pftpReconnectSettleDelayMs: Long = PFTP_RECONNECT_SETTLE_DELAY_MS
    @VisibleForTesting var pmdStopSettleDelayMs: Long = PMD_STOP_SETTLE_DELAY_MS
    @VisibleForTesting var backfillTimeoutMs: Long = BACKFILL_TIMEOUT_MS
    @VisibleForTesting var clockMsProvider: () -> Long = { System.currentTimeMillis() }

    internal fun getEffectiveSdkInt(): Int = sdkIntOverride ?: Build.VERSION.SDK_INT

    @JvmStatic
    fun isRecordingArmed(): Boolean = isArmed.get()

    /**
     * Returns the monotonic armed session token used to prevent an earlier async backfill exit
     * from disarming a newly started subsequent workout (`REQ-TRK-091.1`).
     */
    @JvmStatic
    fun getArmedSessionToken(): Long = currentArmedToken

    private fun clearArmedStateIfTokenMatches(expectedToken: Long) {
        synchronized(armedStateLock) {
            if (expectedToken == 0L || currentArmedToken == expectedToken) {
                isArmed.set(false)
                recordingStartTimeMs = 0L
            }
        }
    }

    @JvmStatic
    fun setSessionStartTimeMs(timeMs: Long) {
        synchronized(armedStateLock) {
            sessionStartTimeMs = timeMs
            if (!isArmed.get()) {
                recordingStartTimeMs = 0L
            }
        }
    }

    @JvmStatic
    fun getSessionStartTimeMs(): Long = sessionStartTimeMs

    /**
     * Returns the wall-clock timestamp captured strictly after `api.startRecording(...)`
     * succeeded (`REQ-TRK-093.1`), or `0L` if not armed in the current session.
     */
    @JvmStatic
    fun getRecordingStartTimeMs(): Long = recordingStartTimeMs

    /**
     * Returns the most accurate start anchor for H10 offline RR beat reconstruction:
     * [recordingStartTimeMs] when available (`> 0L`), falling back to [sessionStartTimeMs] (`REQ-TRK-093.1`).
     */
    @JvmStatic
    fun getEffectiveAnchorStartTimeMs(): Long =
        if (recordingStartTimeMs > 0L) recordingStartTimeMs else sessionStartTimeMs

    @VisibleForTesting
    fun setRecordingStartTimeMsForTesting(timeMs: Long) {
        recordingStartTimeMs = timeMs
    }

    @VisibleForTesting
    fun setArmedForTesting(armed: Boolean) {
        synchronized(armedStateLock) {
            isArmed.set(armed)
            currentArmedToken = if (armed) armedTokenGenerator.incrementAndGet() else 0L
            if (!armed) {
                recordingStartTimeMs = 0L
            }
        }
    }

    @JvmStatic
    fun getArmedDeviceId(): String? = armedDeviceId

    @JvmStatic
    fun getArmedExerciseId(): String? = armedExerciseId

    @VisibleForTesting
    fun setArmedMetadataForTesting(deviceId: String?, exerciseId: String?) {
        armedDeviceId = deviceId
        armedExerciseId = exerciseId
    }

    @VisibleForTesting
    fun resetForTesting() {
        scope.coroutineContext.cancelChildren()
        synchronized(armedStateLock) {
            isArmed.set(false)
            currentArmedToken = 0L
            recordingStartTimeMs = 0L
        }
        isArmingInFlight.set(false)
        releasePendingStopHold("reset_for_testing")
        PolarStopCleanupGattHoldCoordinator.resetForTesting()
        PolarOfflineArmingPresenceGate.resetForTesting()
        apiOverride = null
        sdkIntOverride = null
        stopConnectionTimeoutMs = PolarOfflineGattCoordinator.STOP_CONNECTION_TIMEOUT_MS
        pendingConnectionTimeoutMs = PENDING_CONNECTION_TIMEOUT_MS
        featureTimeoutMs = PolarOfflineGattCoordinator.FEATURE_READY_TIMEOUT_MS
        fetchExerciseTimeoutMs = FETCH_EXERCISE_TIMEOUT_MS
        pftpCleanupTimeoutMs = PFTP_CLEANUP_TIMEOUT_MS
        pftpReconnectSettleDelayMs = PFTP_RECONNECT_SETTLE_DELAY_MS
        pmdStopSettleDelayMs = PMD_STOP_SETTLE_DELAY_MS
        backfillTimeoutMs = BACKFILL_TIMEOUT_MS
        clockMsProvider = { System.currentTimeMillis() }
        sessionStartTimeMs = 0L
        armedDeviceId = null
        armedMacAddress = null
        armedExerciseId = null
    }

    /**
     * Entry point triggered upon workout start (e.g. from TrackerService).
     *
     * Non-blocking, preserves fringe-flap invariant (never re-arms during active session).
     */
    @JvmStatic
    fun onWorkoutStarted(context: Context) {
        releasePendingStopHold("new_workout_started")
        if (getEffectiveSdkInt() < Build.VERSION_CODES.TIRAMISU) {
            Log.d(TAG, "API level < 33 (current: ${getEffectiveSdkInt()}); Polar H10 offline recording unavailable.")
            return
        }

        if (isArmed.get()) {
            Log.d(TAG, "Polar H10 offline recording already armed for active session; preserving fringe-flap invariance.")
            return
        }

        val appContext = context.applicationContext ?: context
        val sessionGen = PolarOfflineArmingPresenceGate.onWorkoutStarted(appContext, sessionStartTimeMs)
        if (!isArmingInFlight.compareAndSet(false, true)) {
            Log.d(TAG, "Polar H10 offline arming already in flight; skipping duplicate start trigger.")
            return
        }
        scope.launch(dispatcher) {
            try {
                armForActiveWorkoutInternal(appContext, sessionGen)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "Error arming Polar H10 offline recording: ${t.message}", t)
            } finally {
                isArmingInFlight.set(false)
                PolarOfflineArmingPresenceGate.onControllerArmingIdle(appContext, sessionGen, isH10 = true)
            }
        }
    }

    /**
     * Entry point triggered upon workout stop (from TrackerService).
     */
    @JvmStatic
    fun onWorkoutStopped(context: Context) {
        PolarOfflineArmingPresenceGate.onWorkoutStopped()
        if (getEffectiveSdkInt() < Build.VERSION_CODES.TIRAMISU) {
            isArmed.set(false)
            return
        }
        if (!isArmed.get()) {
            val api = apiOverride
            if (api != null) {
                try {
                    api.shutDown()
                } catch (t: Throwable) {
                    Log.w(TAG, "Error shutting down test PolarBleApi: ${t.message}", t)
                }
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
     * Evaluates live telemetry continuity across WorkoutSamples.db and WorkoutRr.db (`REQ-SET-105.1`, `REQ-SET-141.2`).
     * Returns false if 100% continuous (zero missing main HR, RR_INTERVAL, or H10 per-device seconds
     * and zero ARTIFACT_GAP), true if gaps exist.
     */
    @JvmStatic
    @JvmOverloads
    fun shouldBackfill(
        context: Context,
        baseFileName: String,
        workoutId: Long,
        deviceName: String? = null
    ): Boolean {
        if (getEffectiveSdkInt() < Build.VERSION_CODES.TIRAMISU) {
            return false
        }
        val appContext = context.applicationContext

        // 1. Check WorkoutRr.db for gaps or absence of beats
        val rrRepo = WorkoutRrRepository.getInstance(appContext)
        val intervals = rrRepo.getIntervalsForWorkoutBlocking(workoutId)
        if (intervals.isEmpty()) {
            return true
        }
        if (intervals.any { it.artifactFlag == RrBeatEvent.ARTIFACT_GAP }) {
            return true
        }

        // 2. Check WorkoutSamples.db for missing/unpopulated HR, RR_INTERVAL, or H10 per-device samples
        val samplesDb = WorkoutSamplesDatabaseManager.getInstance(appContext)
        if (samplesDb.hasMissingHeartRateSamples(baseFileName)) {
            return true
        }
        if (samplesDb.hasMissingPerDeviceOrRrSamples(baseFileName, deviceName)) {
            return true
        }

        return false
    }

    /**
     * Resolves the persisted `Devices4.NAME` display name matching [polarId] for deferred Aftermath
     * per-device column backfill (`REQ-SET-141.2`).
     */
    internal fun resolveDeviceNameForPolarId(context: Context, polarId: String): String? {
        if (polarId.isBlank()) return null
        return try {
            val db = DevicesDatabaseManager.getInstance(context)
            db.allDevicesForCache
                ?.asSequence()
                ?.filter { it.type == DeviceType.HRM && it.protocol == Protocol.BLUETOOTH_LE }
                ?.firstOrNull { dev ->
                    val mac = db.getBluetoothMACAddress(dev.id)
                    val name = dev.name ?: ""
                    val storedPolarId = PolarOfflineCapabilityStore.getPolarDeviceId(context, mac)
                    (mac != null && PolarOfflineGattCoordinator.matchesDeviceIdentifier(mac, polarId)) ||
                        PolarOfflineGattCoordinator.matchesDeviceIdentifier(storedPolarId, polarId) ||
                        name.contains(polarId, ignoreCase = true)
                }
                ?.name
                ?.takeIf { it.isNotBlank() }
        } catch (_: Throwable) {
            null
        }
    }

    private fun recordOfflineSidecarSafely(
        appContext: Context,
        baseFileName: String?,
        targetId: String,
        anchorMs: Long,
        hrSamples: List<Int>
    ) {
        if (baseFileName.isNullOrBlank()) return
        try {
            PolarRawTelemetryRecorder.recordOfflineExercise(appContext, baseFileName, targetId, anchorMs, hrSamples)
        } catch (e: Exception) {
            Log.w(TAG, "Error recording raw telemetry sidecar for offline exercise on $targetId: ${e.message}")
        }
    }

    private fun patchSamplesAndRecordSensors(
        appContext: Context,
        workoutId: Long,
        baseFileName: String?,
        anchorMs: Long,
        intervals: List<WorkoutRrInterval>,
        deviceName: String?
    ): Int {
        if (baseFileName.isNullOrEmpty() || intervals.isEmpty()) return 0
        val samples = intervals.mapNotNull { interval ->
            val rrMs = interval.rrMs.roundToInt()
            if (rrMs <= 0) {
                null
            } else {
                val bpm = (60_000.0 / interval.rrMs).roundToInt().coerceIn(30, 250)
                WorkoutSamplesHrRrBackfillHelper.HrRrSample(interval.beatTimestampMs, bpm, rrMs)
            }
        }
        if (samples.isEmpty()) return 0
        val samplesManager = WorkoutSamplesDatabaseManager.getInstance(appContext)
        val result = samplesManager.patchMissingHrAndRrSamples(baseFileName, anchorMs, samples, deviceName)
        when {
            result.hrCellsPatched > 0 && result.rrCellsPatched > 0 ->
                PolarOfflineGattCoordinator.recordBackfilledSensorTypes(
                    appContext, workoutId, SensorType.HR, SensorType.RR_INTERVAL
                )
            result.hrCellsPatched > 0 ->
                PolarOfflineGattCoordinator.recordBackfilledSensorTypes(appContext, workoutId, SensorType.HR)
            result.rrCellsPatched > 0 ->
                PolarOfflineGattCoordinator.recordBackfilledSensorTypes(appContext, workoutId, SensorType.RR_INTERVAL)
        }
        return result.patchedRowCount
    }

    /**
     * Reconstructs anchored RR intervals and timestamped BPM pairs from raw Polar H10 RR durations,
     * skipping non-positive RR values and applying 3-case workout-end upper-bound trimming
     * (`REQ-TRK-093.2`, `ATT-8124`).
     */
    internal fun buildAnchoredSamples(
        workoutId: Long,
        hrSamples: List<Int>,
        anchorMs: Long,
        endTimeMs: Long
    ): Pair<List<WorkoutRrInterval>, List<android.util.Pair<Long, Int>>> {
        val shouldTrimUpperBound = when {
            endTimeMs <= 0L -> false
            endTimeMs < anchorMs -> {
                Log.w(
                    TAG,
                    "Clock inversion or short-workout arming race detected for workout $workoutId " +
                        "(endTimeMs=$endTimeMs < anchorMs=$anchorMs); preserving all RR beats without upper-bound trim."
                )
                false
            }
            else -> true
        }

        val intervals = mutableListOf<WorkoutRrInterval>()
        val hrPairs = mutableListOf<android.util.Pair<Long, Int>>()
        var cumulativeMs = 0L
        var beatIndex = 0

        for (rr in hrSamples) {
            if (rr <= 0) {
                continue
            }
            cumulativeMs += rr
            val beatTs = anchorMs + cumulativeMs
            if (shouldTrimUpperBound && beatTs > endTimeMs) {
                break
            }
            val bpm = (60_000.0 / rr).roundToInt().coerceIn(30, 250)
            hrPairs.add(android.util.Pair(beatTs, bpm))
            intervals.add(
                WorkoutRrInterval(
                    workoutId = workoutId,
                    beatIndex = beatIndex++,
                    beatTimestampMs = beatTs,
                    rrMs = rr.toFloat(),
                    artifactFlag = 0,
                    gapBeats = 0
                )
            )
        }
        return intervals to hrPairs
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
        startTimeMs: Long = 0L
    ): Boolean {
        val effectiveStartMs = if (startTimeMs > 0L) startTimeMs else getEffectiveAnchorStartTimeMs()
        return runBlocking(dispatcher) {
            stopAndBackfillWorkout(context, workoutId, baseFileName, effectiveStartMs)
        }
    }

    /**
     * Executes Polar H10 workout stop, zero-gap evaluation, PFTP backfill, and transactional cleanup (`REQ-SET-105`, `REQ-TRK-091.1`, `REQ-TRK-093`).
     */
    suspend fun stopAndBackfillWorkout(
        context: Context,
        workoutId: Long,
        baseFileName: String,
        startTimeMs: Long = 0L,
        showOwnNotification: Boolean = true,
        expectedArmedToken: Long = 0L,
        endTimeMs: Long = 0L,
        runPostBackfillRecompute: Boolean = true
    ): Boolean = stopAndBackfillWorkoutResult(
        context = context,
        workoutId = workoutId,
        baseFileName = baseFileName,
        startTimeMs = startTimeMs,
        showOwnNotification = showOwnNotification,
        expectedArmedToken = expectedArmedToken,
        endTimeMs = endTimeMs,
        runPostBackfillRecompute = runPostBackfillRecompute
    ).success

    private fun computeOuterBleSessionTimeoutMs(
        connectMs: Long, featureMs: Long, fetchMs: Long, maxRecoveryAttempts: Int
    ): Long = if (backfillTimeoutMs < FETCH_EXERCISE_TIMEOUT_MS) backfillTimeoutMs
    else (connectMs + featureMs + fetchMs) * (1L + maxRecoveryAttempts) + PFTP_CONTROL_HEADROOM_MS

    private suspend fun performCleanPftpReconnect(
        appContext: Context,
        api: PolarBleApi,
        targetMac: String?,
        targetId: String,
        connectTimeoutMs: Long,
        effectiveFeatureTimeoutMs: Long
    ): PolarSyncResult? {
        Log.w(TAG, "Performing bounded clean PFTP disconnect-reconnect recovery for $targetId")
        if (PolarOfflineGattCoordinator.isManagedApi(api)) {
            PolarOfflineGattCoordinator.forceDisconnectDevice(appContext, targetMac, targetId, clearRegistrations = false)
        } else {
            runCatching { api.disconnectFromDevice(targetId) }
        }
        if (pftpReconnectSettleDelayMs > 0L) delay(pftpReconnectSettleDelayMs)
        if (!PolarOfflineGattCoordinator.connectWithinTimeout(api, targetId, connectTimeoutMs)) {
            return PolarSyncResult.failure(
                PolarSyncFailureReason.SENSOR_UNREACHABLE,
                "PFTP recovery reconnect timed out after $connectTimeoutMs ms"
            )
        }
        if (PolarOfflineGattCoordinator.isManagedApi(api) &&
            !PolarOfflineGattCoordinator.awaitFeaturesReady(api, targetId, H10_SYNC_FEATURES, effectiveFeatureTimeoutMs)
        ) {
            return PolarSyncResult.failure(
                PolarSyncFailureReason.TRANSFER_TIMEOUT,
                "PFTP recovery feature wait timed out after $effectiveFeatureTimeoutMs ms"
            )
        }
        return null
    }

    private suspend fun fetchSingleEntryWithTimeout(
        api: PolarBleApi,
        targetId: String,
        entry: PolarExerciseEntry,
        fetchTimeoutMs: Long
    ): SingleFetchOutcome {
        return try {
            val data = withTimeoutOrNull(fetchTimeoutMs) {
                api.fetchExercise(targetId, entry)
            }
            if (data != null) {
                SingleFetchOutcome.Success(data)
            } else {
                SingleFetchOutcome.Failure(
                    PolarSyncResult.failure(
                        PolarSyncFailureReason.TRANSFER_TIMEOUT,
                        "Timed out fetching ${entry.path} after $fetchTimeoutMs ms"
                    ),
                    recoverable303 = false
                )
            }
        } catch (tce: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            SingleFetchOutcome.Failure(
                PolarSyncResult.failure(
                    PolarSyncFailureReason.TRANSFER_TIMEOUT,
                    tce.message ?: "TimeoutCancellationException"
                ),
                recoverable303 = false
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            SingleFetchOutcome.Failure(
                PolarSyncFailureClassifier.classifyThrowable(e, connected = true),
                recoverable303 = PolarSyncFailureClassifier.isRecoverablePftpSequenceError(e)
            )
        }
    }

    private suspend fun cleanupCommittedExercisesOnStrap(
        appContext: Context, targetMac: String?, targetId: String,
        entries: List<PolarExerciseEntry>, connectTimeoutMs: Long = stopConnectionTimeoutMs
    ): Boolean {
        if (entries.isEmpty()) return false
        val cleanupTimeoutMs = minOf(pftpCleanupTimeoutMs, backfillTimeoutMs)
        return try {
            PolarOfflineGattCoordinator.withGattYieldAndPolarApi(
                context = appContext,
                macAddress = targetMac,
                polarId = targetId,
                features = H10_OFFLINE_FEATURES,
                timeoutMs = cleanupTimeoutMs,
                apiOverride = apiOverride
            ) { api ->
                if (PolarOfflineGattCoordinator.getActiveSession(targetId) != null && pmdStopSettleDelayMs > 0L) {
                    delay(pmdStopSettleDelayMs)
                }
                val alreadyConnectedManaged =
                    PolarOfflineGattCoordinator.isManagedApi(api) && PolarOfflineGattCoordinator.isDeviceConnected(targetId)
                if (!alreadyConnectedManaged) {
                    val connTimeout = minOf(connectTimeoutMs, cleanupTimeoutMs)
                    if (!PolarOfflineGattCoordinator.connectWithinTimeout(api, targetId, connTimeout)) {
                        Log.w(TAG, "Post-commit H10 flash cleanup connect timed out for $targetId")
                        return@withGattYieldAndPolarApi false
                    }
                    val featTimeout = minOf(featureTimeoutMs, cleanupTimeoutMs)
                    if (PolarOfflineGattCoordinator.isManagedApi(api) &&
                        !PolarOfflineGattCoordinator.awaitFeaturesReady(api, targetId, H10_SYNC_FEATURES, featTimeout)
                    ) {
                        Log.w(TAG, "Post-commit H10 flash cleanup feature wait timed out for $targetId")
                        return@withGattYieldAndPolarApi false
                    }
                }
                for (entry in entries) api.removeExercise(targetId, entry)
                true
            } ?: false
        } catch (tce: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Post-commit H10 flash cleanup timed out for $targetId: ${tce.message}")
            false
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Best-effort post-commit H10 flash cleanup failed for $targetId: ${t.message}")
            false
        }
    }

    private sealed class PrepareListOutcome {
        data class Ready(val exercises: List<PolarExerciseEntry>) : PrepareListOutcome()
        object ZeroGapDone : PrepareListOutcome()
        object NeedsReconnect : PrepareListOutcome()
        data class Failed(val result: PolarSyncResult) : PrepareListOutcome()
    }

    private suspend fun checkStopAndListExercises(
        api: PolarBleApi,
        targetId: String,
        needsBackfill: Boolean,
        canRecover: Boolean,
        contextLabel: String
    ): PrepareListOutcome {
        try {
            val status = api.requestRecordingStatus(targetId)
            if (status.ongoing) api.stopRecording(targetId)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Error checking/stopping recording for $targetId: ${e.message}")
            if (PolarSyncFailureClassifier.isRecoverablePftpSequenceError(e) && canRecover) {
                return PrepareListOutcome.NeedsReconnect
            }
        }
        if (!needsBackfill) {
            Log.i(TAG, "Zero-gap fast path: bypassing PFTP download, cleaning up exercises.")
            try {
                for (entry in api.listExercises(targetId).toList()) api.removeExercise(targetId, entry)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "Error cleaning up exercises in fast path: ${e.message}")
            }
            return PrepareListOutcome.ZeroGapDone
        }
        val exercises = try {
            api.listExercises(targetId).toList()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Error listing exercises for $contextLabel on $targetId: ${e.message}")
            if (PolarSyncFailureClassifier.isRecoverablePftpSequenceError(e) && canRecover) {
                return PrepareListOutcome.NeedsReconnect
            }
            return PrepareListOutcome.Failed(PolarSyncFailureClassifier.classifyThrowable(e, connected = true))
        }
        if (exercises.isEmpty()) {
            Log.w(TAG, "No exercises found on Polar H10 for $contextLabel.")
            return PrepareListOutcome.Failed(
                PolarSyncResult.failure(PolarSyncFailureReason.NO_RECORDING_FOUND, "No exercises found on Polar H10")
            )
        }
        return PrepareListOutcome.Ready(exercises)
    }

    private suspend fun connectAndPrepareBleSession(
        api: PolarBleApi,
        targetId: String,
        connectTimeoutMs: Long,
        effectiveFeatureTimeoutMs: Long,
        label: String,
        onConnected: () -> Unit
    ): PolarSyncResult? {
        if (!PolarOfflineGattCoordinator.connectWithinTimeout(api, targetId, connectTimeoutMs)) {
            Log.w(TAG, "Polar H10 $label connection timed out after $connectTimeoutMs ms for $targetId")
            return PolarSyncResult.failure(
                PolarSyncFailureReason.SENSOR_UNREACHABLE,
                "$label connection timed out after $connectTimeoutMs ms"
            )
        }
        onConnected()
        if (PolarOfflineGattCoordinator.isManagedApi(api) &&
            !PolarOfflineGattCoordinator.awaitFeaturesReady(api, targetId, H10_SYNC_FEATURES, effectiveFeatureTimeoutMs)
        ) {
            Log.w(TAG, "Polar H10 offline feature timed out during $label for $targetId")
            return PolarSyncResult.failure(
                PolarSyncFailureReason.TRANSFER_TIMEOUT,
                "Offline feature timed out after $effectiveFeatureTimeoutMs ms"
            )
        }
        if (PolarOfflineGattCoordinator.getActiveSession(targetId) != null && pmdStopSettleDelayMs > 0L) {
            delay(pmdStopSettleDelayMs)
        }
        return null
    }

    private data class BackfillDiag(
        val controller: String,
        val workoutId: Long,
        val entryPath: String,
        val anchorMs: Long,
        val windowMs: LongRange,
        val intervals: List<WorkoutRrInterval>,
        val patchedCount: Int,
        val flashRemoved: Boolean
    )

    private fun logBackfillDiagnostics(diag: BackfillDiag) {
        Log.i(
            TAG,
            PolarOfflineHrTimestampAligner.formatBackfillDiagnostics(
                controller = diag.controller,
                workoutId = diag.workoutId,
                entryPath = diag.entryPath,
                rawStartTime = null,
                anchorMs = diag.anchorMs,
                windowStartMs = diag.windowMs.first,
                windowEndMs = diag.windowMs.last,
                hrValues = diag.intervals.map { (60_000.0 / it.rrMs).roundToInt().coerceIn(30, 250) },
                firstSampleMs = diag.intervals.firstOrNull()?.beatTimestampMs,
                lastSampleMs = diag.intervals.lastOrNull()?.beatTimestampMs,
                patchedCount = diag.patchedCount,
                committed = diag.intervals.isNotEmpty(),
                flashRemoved = diag.flashRemoved,
                beatsCount = diag.intervals.size
            )
        )
    }

    /**
     * Structured variant of [stopAndBackfillWorkout] exposing [PolarSyncFailureReason] so stop-time
     * transfer failures are distinguished from sleeping/unreachable straps (`ATT-10382`, `REQ-SET-119.4`, `REQ-SET-148.2`–`.4`).
     */
    suspend fun stopAndBackfillWorkoutResult(
        context: Context,
        workoutId: Long,
        baseFileName: String,
        startTimeMs: Long = 0L,
        showOwnNotification: Boolean = true,
        expectedArmedToken: Long = 0L,
        endTimeMs: Long = 0L,
        runPostBackfillRecompute: Boolean = true
    ): PolarSyncResult {
        val holdToken = stopCleanupHoldToken.getAndSet(0L)
        if (holdToken != 0L) PolarStopCleanupGattHoldCoordinator.refreshStopCleanupHoldWatchdog(holdToken)
        try {
            val effectiveStartTimeMs = if (startTimeMs > 0L) startTimeMs else getEffectiveAnchorStartTimeMs()
            if (getEffectiveSdkInt() < Build.VERSION_CODES.TIRAMISU) {
                clearArmedStateIfTokenMatches(expectedArmedToken)
                return PolarSyncResult.failure(PolarSyncFailureReason.UNKNOWN, "API level < 33")
            }

            val appContext = context.applicationContext
            val targetDevice = PolarOfflineGattCoordinator.findEnabledPolarDevice(appContext) { name, mac ->
                PolarOfflineGattCoordinator.isPolarH10Device(appContext, name, macAddress = mac)
            }
            if (targetDevice == null) {
                Log.d(TAG, "No enabled Polar H10 device found for backfill.")
                clearArmedStateIfTokenMatches(expectedArmedToken)
                return PolarSyncResult.failure(PolarSyncFailureReason.UNKNOWN, "No enabled Polar H10 device")
            }
            val targetMac = targetDevice.macAddress
            val targetId = targetDevice.polarId
            val targetDeviceName = targetDevice.name

            val needsBackfill = shouldBackfill(appContext, baseFileName, workoutId, targetDeviceName)
            Log.i(TAG, "Polar H10 stopAndBackfillWorkout: polarId=$targetId, needsBackfill=$needsBackfill")

            if (apiOverride == null && PolarOfflineGattCoordinator.isTargetConfirmedDisconnected(targetId, targetMac)) {
                Log.i(TAG, "Polar H10 $targetId confirmed disconnected at workout stop; fast-failing backfill.")
                if (needsBackfill && workoutId > 0) {
                    recordPendingSync(appContext, workoutId, targetId, effectiveStartTimeMs, endTimeMs)
                }
                clearArmedStateIfTokenMatches(expectedArmedToken)
                return PolarSyncResult.failure(PolarSyncFailureReason.SENSOR_UNREACHABLE, "Confirmed disconnected at workout stop")
            }

            if (showOwnNotification && needsBackfill) showSyncNotification(appContext)

            val effectiveConnectTimeoutMs = minOf(stopConnectionTimeoutMs, backfillTimeoutMs)
            val effectiveFeatureTimeoutMs = minOf(featureTimeoutMs, backfillTimeoutMs)
            val effectiveFetchTimeoutMs = minOf(fetchExerciseTimeoutMs, backfillTimeoutMs)
            val outerTimeoutMs = computeOuterBleSessionTimeoutMs(
                effectiveConnectTimeoutMs, effectiveFeatureTimeoutMs, effectiveFetchTimeoutMs, MAX_PFTP_RECOVERY_ATTEMPTS
            )

            var connected = false
            return try {
            // Phase 1: BLE/PFTP fetch inside offline GATT yield lease (zero SQLite/recompute/export here)
            val phase1Outcome = PolarOfflineGattCoordinator.withGattYieldAndPolarApi(
                context = appContext,
                macAddress = targetMac,
                polarId = targetId,
                features = H10_OFFLINE_FEATURES,
                timeoutMs = outerTimeoutMs,
                apiOverride = apiOverride
            ) { api ->
                connectAndPrepareBleSession(api, targetId, effectiveConnectTimeoutMs, effectiveFeatureTimeoutMs, "Stop") {
                    connected = true
                }?.let { return@withGattYieldAndPolarApi Phase1FetchOutcome.Failed(it) }

                for (attempt in 0..MAX_PFTP_RECOVERY_ATTEMPTS) {
                    val exercises = when (
                        val prep = checkStopAndListExercises(api, targetId, needsBackfill, attempt < MAX_PFTP_RECOVERY_ATTEMPTS, "backfill")
                    ) {
                        is PrepareListOutcome.ZeroGapDone -> return@withGattYieldAndPolarApi Phase1FetchOutcome.ZeroGapDone
                        is PrepareListOutcome.Failed -> return@withGattYieldAndPolarApi Phase1FetchOutcome.Failed(prep.result)
                        is PrepareListOutcome.NeedsReconnect -> {
                            performCleanPftpReconnect(appContext, api, targetMac, targetId, effectiveConnectTimeoutMs, effectiveFeatureTimeoutMs)
                                ?.let { return@withGattYieldAndPolarApi Phase1FetchOutcome.Failed(it) }
                            continue
                        }
                        is PrepareListOutcome.Ready -> prep.exercises
                    }
                    val fetched = mutableListOf<FetchedH10Exercise>()
                    var allFetched = true
                    var lastEntryFailure: PolarSyncResult? = null
                    var retryFor303 = false
                    for (entry in exercises) {
                        when (val single = fetchSingleEntryWithTimeout(api, targetId, entry, effectiveFetchTimeoutMs)) {
                            is SingleFetchOutcome.Success -> fetched.add(FetchedH10Exercise(entry, single.data.hrSamples))
                            is SingleFetchOutcome.Failure -> {
                                Log.w(TAG, "Failed fetch for entry ${entry.path}: ${single.result.detailMessage}")
                                if (single.recoverable303 && attempt < MAX_PFTP_RECOVERY_ATTEMPTS) {
                                    retryFor303 = true
                                    break
                                }
                                allFetched = false
                                lastEntryFailure = single.result
                            }
                        }
                    }
                    if (retryFor303) {
                        performCleanPftpReconnect(appContext, api, targetMac, targetId, effectiveConnectTimeoutMs, effectiveFeatureTimeoutMs)
                            ?.let { return@withGattYieldAndPolarApi Phase1FetchOutcome.Failed(it) }
                        continue
                    }
                    return@withGattYieldAndPolarApi Phase1FetchOutcome.Fetched(fetched, allFetched, lastEntryFailure)
                }
                Phase1FetchOutcome.Failed(PolarSyncResult.failure(PolarSyncFailureReason.PROTOCOL_ERROR, "PFTP recovery exhausted"))
            }

            val outcome: PolarSyncResult = when (phase1Outcome) {
                null -> PolarSyncResult.failure(
                    reason = if (connected) PolarSyncFailureReason.TRANSFER_TIMEOUT else PolarSyncFailureReason.SENSOR_UNREACHABLE,
                    detailMessage = "Polar H10 backfill timed out after $outerTimeoutMs ms"
                ).also {
                    Log.w(TAG, "Polar H10 backfill timed out after $outerTimeoutMs ms (connected=$connected); falling back cleanly.")
                }
                is Phase1FetchOutcome.ZeroGapDone -> PolarSyncResult.SUCCESS
                is Phase1FetchOutcome.Failed -> phase1Outcome.result
                is Phase1FetchOutcome.Fetched -> {
                    // Phase 2: SQLite commit strictly OUTSIDE BLE timeout & AFTER releasing GATT yield lease
                    var allCommittedSuccessfully = phase1Outcome.allSucceeded
                    var anyPatched = false
                    var lastCommitFailure = phase1Outcome.lastFailure
                    val committedRecords = mutableListOf<Triple<PolarExerciseEntry, Long, Pair<Int, List<WorkoutRrInterval>>>>()

                    for (item in phase1Outcome.entries) {
                        try {
                            val hrSamples = item.hrSamples
                            val anchorMs = if (effectiveStartTimeMs > 0L) {
                                effectiveStartTimeMs
                            } else {
                                item.entry.date.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                            }
                            if (hrSamples.isNotEmpty()) {
                                val (intervals, _) = buildAnchoredSamples(workoutId, hrSamples, anchorMs, endTimeMs)
                                var patchedHrRows = 0
                                if (intervals.isNotEmpty()) {
                                    patchedHrRows = patchSamplesAndRecordSensors(
                                        appContext, workoutId, baseFileName, anchorMs, intervals, targetDeviceName
                                    )
                                    WorkoutRrRepository.getInstance(appContext).insertIntervals(intervals)
                                    recordOfflineSidecarSafely(appContext, baseFileName, targetId, anchorMs, hrSamples)
                                    anyPatched = true
                                }
                                committedRecords.add(Triple(item.entry, anchorMs, patchedHrRows to intervals))
                            } else {
                                committedRecords.add(Triple(item.entry, anchorMs, 0 to emptyList()))
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (e: Exception) {
                            Log.e(TAG, "Failed backfill SQLite commit for entry ${item.entry.path}: ${e.message}", e)
                            allCommittedSuccessfully = false
                            lastCommitFailure = PolarSyncFailureClassifier.classifyThrowable(e, connected = true)
                        }
                    }

                    // Phase 3a: Post-commit flash cleanup strictly AFTER SQLite commit succeeds
                    val flashRemoved = if (committedRecords.isNotEmpty()) {
                        val committedEntries = committedRecords.map { it.first }
                        cleanupCommittedExercisesOnStrap(
                            appContext, targetMac, targetId, committedEntries, stopConnectionTimeoutMs
                        )
                    } else false
                    for ((entry, anchorMs, patchAndIntervals) in committedRecords) {
                        val (patchedHrRows, intervals) = patchAndIntervals
                        if (intervals.isNotEmpty()) {
                            logBackfillDiagnostics(BackfillDiag("H10", workoutId, entry.path, anchorMs, effectiveStartTimeMs..endTimeMs, intervals, patchedHrRows, flashRemoved))
                        }
                    }

                    // Phase 3b: Heavy post-processing strictly OUTSIDE BLE timeout & GATT yield lease
                    if (runPostBackfillRecompute && anyPatched) {
                        PostWorkoutPhysiologyRecomputer.recomputeAfterHrBackfill(appContext, workoutId, baseFileName)
                        HrvPostWorkoutRecomputer.recomputeWorkout(appContext, workoutId)
                        WorkoutRepository.getInstance(appContext).refreshWorkout(workoutId)
                    }

                    if (allCommittedSuccessfully) PolarSyncResult.SUCCESS
                    else lastCommitFailure ?: PolarSyncResult.failure(PolarSyncFailureReason.PROTOCOL_ERROR)
                }
            }
            if (!outcome.success && needsBackfill && workoutId > 0) {
                recordPendingSync(appContext, workoutId, targetId, effectiveStartTimeMs, endTimeMs)
                PolarRetrySyncCoordinator.recordStopTimeFailure(workoutId, outcome.failureReason)
            }
            outcome
        } catch (tce: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            val failure = PolarSyncResult.failure(
                reason = if (connected) PolarSyncFailureReason.TRANSFER_TIMEOUT else PolarSyncFailureReason.SENSOR_UNREACHABLE,
                detailMessage = tce.message ?: "TimeoutCancellationException"
            )
            Log.w(TAG, "TimeoutCancellationException during Polar H10 stopAndBackfillWorkout (connected=$connected): ${tce.message}")
            if (needsBackfill && workoutId > 0) {
                recordPendingSync(appContext, workoutId, targetId, effectiveStartTimeMs, endTimeMs)
                PolarRetrySyncCoordinator.recordStopTimeFailure(workoutId, failure.failureReason)
            }
            failure
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Exception during Polar H10 stopAndBackfillWorkout: ${t.message}", t)
            val failure = PolarSyncFailureClassifier.classifyThrowable(t, connected = connected)
            if (needsBackfill && workoutId > 0) {
                recordPendingSync(appContext, workoutId, targetId, effectiveStartTimeMs, endTimeMs)
                PolarRetrySyncCoordinator.recordStopTimeFailure(workoutId, failure.failureReason)
            }
            failure
        } finally {
            clearArmedStateIfTokenMatches(expectedArmedToken)
            if (showOwnNotification && needsBackfill) dismissSyncNotification(appContext)
        }
        } finally {
            if (holdToken != 0L) PolarStopCleanupGattHoldCoordinator.releaseStopCleanupHold(holdToken)
        }
    }

    private fun recordPendingSync(
        context: Context,
        workoutId: Long,
        targetId: String?,
        startTimeMs: Long,
        endTimeMs: Long = 0L
    ) {
        val devId = targetId ?: armedDeviceId
        val exId = armedExerciseId
        val startMs = if (startTimeMs > 0L) startTimeMs else getEffectiveAnchorStartTimeMs()
        val endMs = if (endTimeMs > 0L) endTimeMs else clockMsProvider()
        if (!devId.isNullOrEmpty()) {
            try {
                Log.i(TAG, "Persisting pending Polar H10 sync for workout $workoutId (dev=$devId, exId=$exId)")
                val summariesDb = WorkoutSummariesDatabaseManager.getInstance(context)
                summariesDb.setPolarSyncPending(workoutId, devId, exId, startMs, endMs)
                WorkoutRepository.getInstance(context).refreshWorkout(workoutId)
            } catch (e: Exception) {
                Log.e(TAG, "Could not persist pending polar sync for workout $workoutId: ${e.message}", e)
            }
        }
    }

    /**
     * Executes deferred Polar H10 offline sync for a workout with pending sync metadata (REQ-SET-106.3, ATT-7919).
     */
    suspend fun syncPendingWorkout(context: Context, workoutId: Long): Boolean =
        syncPendingWorkoutResult(context, workoutId).success

    /**
     * Structured variant of [syncPendingWorkout] exposing [PolarSyncFailureReason] so the Aftermath
     * retry banner distinguishes unreachable straps from connected PFTP transfer timeouts and errors
     * (`ATT-10382`, `REQ-SET-119.4`).
     */
    suspend fun syncPendingWorkoutResult(context: Context, workoutId: Long): PolarSyncResult {
        if (getEffectiveSdkInt() < Build.VERSION_CODES.TIRAMISU) {
            Log.d(TAG, "API level < 33; Polar H10 offline sync unavailable.")
            return PolarSyncResult.failure(PolarSyncFailureReason.UNKNOWN, "API level < 33")
        }

        val appContext = context.applicationContext
        val summariesDb = WorkoutSummariesDatabaseManager.getInstance(appContext)
        val pendingData = summariesDb.getPolarPendingSyncData(workoutId)
        if (pendingData == null || !pendingData.isPending) {
            Log.w(TAG, "No pending Polar sync found for workout $workoutId")
            return PolarSyncResult.failure(PolarSyncFailureReason.UNKNOWN, "No pending Polar sync found")
        }

        val targetId = pendingData.deviceId
        if (targetId.isNullOrEmpty()) {
            Log.w(TAG, "No target device ID for workout $workoutId")
            return PolarSyncResult.failure(PolarSyncFailureReason.UNKNOWN, "Missing target device ID")
        }

        val targetMac = PolarOfflineGattCoordinator.findMacAddressForPolarId(appContext, targetId)
        val targetDeviceName = resolveDeviceNameForPolarId(appContext, targetId)
        val effectiveConnectTimeoutMs = minOf(pendingConnectionTimeoutMs, backfillTimeoutMs)
        val effectiveFeatureTimeoutMs = minOf(featureTimeoutMs, backfillTimeoutMs)
        val effectiveFetchTimeoutMs = minOf(fetchExerciseTimeoutMs, backfillTimeoutMs)
        val outerTimeoutMs = computeOuterBleSessionTimeoutMs(
            effectiveConnectTimeoutMs, effectiveFeatureTimeoutMs, effectiveFetchTimeoutMs, MAX_PFTP_RECOVERY_ATTEMPTS
        )
        var connected = false
        return try {
            // Phase 1: BLE/PFTP fetch inside offline GATT yield lease (with bounded Error 303 & stalled-link reconnect recovery)
            val phase1Outcome = PolarOfflineGattCoordinator.withGattYieldAndPolarApi(
                context = appContext,
                macAddress = targetMac,
                polarId = targetId,
                features = H10_OFFLINE_FEATURES,
                timeoutMs = outerTimeoutMs,
                apiOverride = apiOverride
            ) { api ->
                connectAndPrepareBleSession(api, targetId, effectiveConnectTimeoutMs, effectiveFeatureTimeoutMs, "Pending sync") {
                    connected = true
                }?.let { return@withGattYieldAndPolarApi Phase1FetchOutcome.Failed(it) }

                for (attempt in 0..MAX_PFTP_RECOVERY_ATTEMPTS) {
                    val exercises = when (
                        val prep = checkStopAndListExercises(api, targetId, needsBackfill = true, attempt < MAX_PFTP_RECOVERY_ATTEMPTS, "pending sync")
                    ) {
                        is PrepareListOutcome.ZeroGapDone -> return@withGattYieldAndPolarApi Phase1FetchOutcome.ZeroGapDone
                        is PrepareListOutcome.Failed -> return@withGattYieldAndPolarApi Phase1FetchOutcome.Failed(prep.result)
                        is PrepareListOutcome.NeedsReconnect -> {
                            performCleanPftpReconnect(appContext, api, targetMac, targetId, effectiveConnectTimeoutMs, effectiveFeatureTimeoutMs)
                                ?.let { return@withGattYieldAndPolarApi Phase1FetchOutcome.Failed(it) }
                            continue
                        }
                        is PrepareListOutcome.Ready -> prep.exercises
                    }

                    val matchingEntry = exercises.firstOrNull { entry ->
                        if (!pendingData.exerciseId.isNullOrEmpty() && entry.path.contains(pendingData.exerciseId)) {
                            true
                        } else {
                            val entryEpochMs = entry.date.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                            (pendingData.expectedStartMs > 0 && Math.abs(entryEpochMs - pendingData.expectedStartMs) <= 600_000L) ||
                                (pendingData.expectedEndMs > 0 && entryEpochMs in pendingData.expectedStartMs..pendingData.expectedEndMs)
                        }
                    } ?: exercises.firstOrNull()

                    if (matchingEntry == null) {
                        Log.w(TAG, "No matching exercise found for workout $workoutId")
                        return@withGattYieldAndPolarApi Phase1FetchOutcome.Failed(
                            PolarSyncResult.failure(PolarSyncFailureReason.NO_RECORDING_FOUND, "No matching exercise found")
                        )
                    }

                    when (val single = fetchSingleEntryWithTimeout(api, targetId, matchingEntry, effectiveFetchTimeoutMs)) {
                        is SingleFetchOutcome.Success -> {
                            return@withGattYieldAndPolarApi Phase1FetchOutcome.Fetched(
                                listOf(FetchedH10Exercise(matchingEntry, single.data.hrSamples)),
                                allSucceeded = true
                            )
                        }
                        is SingleFetchOutcome.Failure -> {
                            val canRetry = (single.recoverable303 ||
                                single.result.failureReason == PolarSyncFailureReason.TRANSFER_TIMEOUT) &&
                                attempt < MAX_PFTP_RECOVERY_ATTEMPTS
                            if (canRetry) {
                                Log.w(TAG, "Recoverable pending H10 fetch failure (${single.result.failureReason}): ${single.result.detailMessage}; reconnecting cleanly.")
                                performCleanPftpReconnect(appContext, api, targetMac, targetId, effectiveConnectTimeoutMs, effectiveFeatureTimeoutMs)
                                    ?.let { return@withGattYieldAndPolarApi Phase1FetchOutcome.Failed(it) }
                                continue
                            }
                            return@withGattYieldAndPolarApi Phase1FetchOutcome.Failed(single.result)
                        }
                    }
                }
                Phase1FetchOutcome.Failed(PolarSyncResult.failure(PolarSyncFailureReason.PROTOCOL_ERROR, "Pending PFTP recovery exhausted"))
            }

            when (phase1Outcome) {
                null -> PolarSyncResult.failure(
                    reason = if (connected) PolarSyncFailureReason.TRANSFER_TIMEOUT else PolarSyncFailureReason.SENSOR_UNREACHABLE,
                    detailMessage = "Pending sync timed out after $outerTimeoutMs ms"
                )
                is Phase1FetchOutcome.ZeroGapDone -> PolarSyncResult.SUCCESS
                is Phase1FetchOutcome.Failed -> phase1Outcome.result
                is Phase1FetchOutcome.Fetched -> {
                    val fetched = phase1Outcome.entries.first()
                    val matchingEntry = fetched.entry
                    val hrSamples = fetched.hrSamples
                    val repo = WorkoutRepository.getInstance(appContext)
                    val baseFileName = repo.getBaseFileName(workoutId) ?: summariesDb.getBaseFileName(workoutId)

                    // Phase 2: SQLite commit strictly OUTSIDE BLE timeout & AFTER releasing GATT yield lease
                    val anchorMs = if (pendingData.expectedStartMs > 0L) pendingData.expectedStartMs
                    else matchingEntry.date.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    val intervals = if (hrSamples.isNotEmpty()) {
                        buildAnchoredSamples(workoutId, hrSamples, anchorMs, pendingData.expectedEndMs).first
                    } else emptyList()
                    var patchedHrRows = 0
                    if (intervals.isNotEmpty()) {
                        patchedHrRows = patchSamplesAndRecordSensors(
                            appContext, workoutId, baseFileName, anchorMs, intervals, targetDeviceName
                        )
                        WorkoutRrRepository.getInstance(appContext).insertIntervals(intervals)
                        recordOfflineSidecarSafely(appContext, baseFileName, targetId, anchorMs, hrSamples)
                    }
                    summariesDb.clearPolarSyncPending(workoutId)
                    PolarRetrySyncCoordinator.clearState(workoutId)

                    // Phase 3a: Post-commit flash cleanup strictly AFTER SQLite commit & clearPolarSyncPending
                    val flashRemoved = cleanupCommittedExercisesOnStrap(
                        appContext, targetMac, targetId, listOf(matchingEntry), pendingConnectionTimeoutMs
                    )
                    if (hrSamples.isNotEmpty()) {
                        logBackfillDiagnostics(BackfillDiag("H10-Pending", workoutId, matchingEntry.path, anchorMs, pendingData.expectedStartMs..pendingData.expectedEndMs, intervals, patchedHrRows, flashRemoved))
                    }

                    // Phase 3b: Heavy post-processing & export strictly OUTSIDE BLE timeout & GATT yield lease
                    if (intervals.isNotEmpty()) {
                        PostWorkoutPhysiologyRecomputer.recomputeAfterHrBackfill(appContext, workoutId, baseFileName)
                        HrvPostWorkoutRecomputer.recomputeWorkout(appContext, workoutId)
                    }
                    repo.refreshWorkout(workoutId)
                    if (intervals.isNotEmpty()) {
                        val updatedWorkout = try {
                            repo.allWorkouts.value.find { it.id == workoutId }
                        } catch (t: Throwable) {
                            Log.w(TAG, "Failed to resolve updated workout from repository: ${t.message}")
                            null
                        }
                        if (updatedWorkout != null) {
                            try {
                                val exportManager = com.atrainingtracker.trainingtracker.exporter.ExportManager(appContext)
                                if (baseFileName != null) exportManager.invalidateWorkoutExport(baseFileName)
                                exportManager.exportWorkout(updatedWorkout)
                            } catch (e: Exception) {
                                Log.w(TAG, "Non-fatal export exception after deferred sync: ${e.message}")
                            }
                        }
                    }
                    PolarSyncResult.SUCCESS
                }
            }
        } catch (tce: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "TimeoutCancellationException during Polar H10 syncPendingWorkout (connected=$connected): ${tce.message}")
            PolarSyncResult.failure(
                reason = if (connected) PolarSyncFailureReason.TRANSFER_TIMEOUT else PolarSyncFailureReason.SENSOR_UNREACHABLE,
                detailMessage = tce.message ?: "TimeoutCancellationException"
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            currentCoroutineContext().ensureActive()
            Log.e(TAG, "Exception during Polar H10 syncPendingWorkout: ${t.message}", t)
            PolarSyncFailureClassifier.classifyThrowable(t, connected = connected)
        }
    }

    private fun showSyncNotification(context: Context) {
        try {
            val builder = NotificationCompat.Builder(context, TrainingApplication.NOTIFICATION_CHANNEL__TRACKING_2)
                .setSmallIcon(R.drawable.ic_stat_notify_logo)
                .setContentTitle(context.getString(R.string.notification_polar_h10_syncing_title))
                .setContentText(context.getString(R.string.notification_polar_h10_syncing_desc))
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)
                .setAutoCancel(false)
            val notificationManager = NotificationManagerCompat.from(context)
            if (ActivityCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                notificationManager.notify(POLAR_SYNC_NOTIFICATION_ID, builder.build())
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Could not show sync notification: ${t.message}")
        }
    }

    private fun dismissSyncNotification(context: Context) {
        try {
            val notificationManager = NotificationManagerCompat.from(context)
            notificationManager.cancel(POLAR_SYNC_NOTIFICATION_ID)
        } catch (t: Throwable) {
            Log.w(TAG, "Could not dismiss sync notification: ${t.message}")
        }
    }

    /**
     * Finds active Polar H10 device and executes single-shot time-sync and recording arming.
     */
    suspend fun armForActiveWorkout(context: Context): Boolean = armForActiveWorkoutInternal(context, null)

    private suspend fun armForActiveWorkoutInternal(context: Context, expectedGeneration: Long?): Boolean {
        val preGuard = when {
            getEffectiveSdkInt() < Build.VERSION_CODES.TIRAMISU -> false
            isArmed.get() -> true
            else -> null
        }
        return if (preGuard != null) preGuard else {
            val appContext = context.applicationContext ?: context
            val targetDevice = PolarOfflineGattCoordinator.findEnabledPolarDevice(appContext) { name, mac ->
                PolarOfflineGattCoordinator.isPolarH10Device(appContext, name, macAddress = mac)
            }
            when {
                targetDevice == null -> {
                    Log.d(TAG, "No enabled Polar H10 device found in database.")
                    false
                }
                apiOverride == null && !PolarOfflineArmingPresenceGate.awaitTargetPresence(
                    appContext, targetDevice, expectedGeneration = expectedGeneration
                ) -> {
                    Log.d(TAG, "Polar H10 ${targetDevice.polarId} not connected or advertising; skipping 15s offline arming GATT connect.")
                    false
                }
                else -> {
                    val canProceed = expectedGeneration == null || PolarOfflineArmingPresenceGate.tryClaimArmingAttempt(
                        targetDevice.macAddress, targetDevice.polarId, expectedGeneration
                    )
                    if (expectedGeneration == null) {
                        PolarOfflineArmingPresenceGate.markArmingAttempted(targetDevice.macAddress, targetDevice.polarId)
                    }
                    if (canProceed) executeArming(context, targetDevice.macAddress, targetDevice.polarId) else isArmed.get()
                }
            }
        }
    }

    internal suspend fun armConfirmedTargetDuringWorkout(
        context: Context,
        target: PolarOfflineGattCoordinator.PolarTargetDevice,
        expectedGeneration: Long
    ): Boolean {
        val appCtx = context.applicationContext ?: context
        return when {
            getEffectiveSdkInt() < Build.VERSION_CODES.TIRAMISU || isArmed.get() -> isArmed.get()
            !PolarOfflineArmingPresenceGate.isSessionGenerationCurrent(expectedGeneration) -> false
            !isArmingInFlight.compareAndSet(false, true) -> {
                PolarOfflineArmingPresenceGate.deferMidWorkoutTargetIfBusy(appCtx, true, expectedGeneration, target) {
                    isArmingInFlight.get()
                }
                false
            }
            else -> try {
                val claimed = !isArmed.get() && PolarOfflineArmingPresenceGate.tryClaimArmingAttempt(
                    target.macAddress, target.polarId, expectedGeneration
                )
                if (isArmed.get()) true else if (claimed) executeArming(appCtx, target.macAddress, target.polarId) else false
            } finally {
                isArmingInFlight.set(false)
                PolarOfflineArmingPresenceGate.onControllerArmingIdle(appCtx, expectedGeneration, isH10 = true)
            }
        }
    }

    suspend fun executeArming(context: Context, macAddress: String, polarId: String): Boolean {
        return try {
            PolarOfflineGattCoordinator.withGattYieldAndPolarApi(
                context = context,
                macAddress = macAddress,
                polarId = polarId,
                features = H10_OFFLINE_FEATURES,
                timeoutMs = ARMING_TIMEOUT_MS,
                apiOverride = apiOverride
            ) { api ->
                if (!PolarOfflineGattCoordinator.connectWithinTimeout(api, polarId, ARMING_TIMEOUT_MS)) {
                    Log.w(TAG, "Polar H10 arming connection timed out after $ARMING_TIMEOUT_MS ms for $polarId")
                    return@withGattYieldAndPolarApi false
                }
                if (PolarOfflineGattCoordinator.isManagedApi(api) &&
                    !PolarOfflineGattCoordinator.awaitFeaturesReady(api, polarId, H10_OFFLINE_FEATURES, featureTimeoutMs)
                ) {
                    Log.w(TAG, "Polar H10 offline features timed out during arming for $polarId")
                    return@withGattYieldAndPolarApi false
                }

                // 1. Synchronize device clock
                try {
                    api.setLocalTime(polarId, LocalDateTime.now())
                    Log.d(TAG, "Polar H10 device clock synchronized for $polarId")
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to synchronize device clock for $polarId: ${e.message}")
                }

                // 2. Check and stop ongoing exercise if any
                try {
                    val status = api.requestRecordingStatus(polarId)
                    if (status.ongoing) {
                        Log.d(TAG, "Stopping ongoing recording on $polarId (entryId: ${status.entryId})")
                        api.stopRecording(polarId)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Could not query/stop recording status for $polarId: ${e.message}")
                }

                // 3. Remove stale exercises
                try {
                    val staleExercises = api.listExercises(polarId).toList()
                    for (entry in staleExercises) {
                        Log.d(TAG, "Removing stale exercise ${entry.path} on $polarId")
                        api.removeExercise(polarId, entry)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Could not clear stale exercises on $polarId: ${e.message}")
                }

                // 4. Single-shot arm recording with SampleType.RR
                val exerciseId = "ATT_${clockMsProvider()}"
                api.startRecording(
                    polarId,
                    exerciseId,
                    PolarH10OfflineExerciseApi.RecordingInterval.INTERVAL_1S,
                    PolarH10OfflineExerciseApi.SampleType.RR
                )
                val armedAtMs = clockMsProvider()
                PolarOfflineCapabilityStore.recordSdkDeviceType(
                    context,
                    macAddress,
                    PolarOfflineCapabilityStore.PolarDeviceType.H10,
                    polarId.takeIf { it.length == 8 }
                )
                Log.i(TAG, "Successfully armed Polar H10 offline RR recording on $polarId (id: $exerciseId, armedAtMs: $armedAtMs)")

                synchronized(armedStateLock) {
                    armedDeviceId = polarId
                    armedMacAddress = macAddress
                    armedExerciseId = exerciseId
                    recordingStartTimeMs = armedAtMs
                    currentArmedToken = armedTokenGenerator.incrementAndGet()
                    isArmed.set(true)
                }
                true
            } ?: run {
                Log.w(TAG, "Arming Polar H10 offline recording timed out after $ARMING_TIMEOUT_MS ms")
                false
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Exception during Polar H10 arming: ${t.message}", t)
            false
        }
    }
}
