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
    const val BACKFILL_TIMEOUT_MS = 30_000L
    const val POLAR_SYNC_NOTIFICATION_ID = 8045

    private val H10_OFFLINE_FEATURES = setOf(
        PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_H10_EXERCISE_RECORDING,
        PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_DEVICE_TIME_SETUP
    )

    private val H10_SYNC_FEATURES = setOf(
        PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_H10_EXERCISE_RECORDING
    )

    private val isArmed = AtomicBoolean(false)
    private val armedStateLock = Any()
    private val armedTokenGenerator = AtomicLong(0L)
    @Volatile
    private var currentArmedToken: Long = 0L
    private var scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    @Volatile
    private var sessionStartTimeMs: Long = 0L
    @Volatile
    private var recordingStartTimeMs: Long = 0L
    private var armedDeviceId: String? = null
    private var armedExerciseId: String? = null

    @VisibleForTesting
    var dispatcher: CoroutineDispatcher = Dispatchers.IO

    @VisibleForTesting
    var apiOverride: PolarBleApi? = null

    @VisibleForTesting
    var sdkIntOverride: Int? = null

    @VisibleForTesting
    var stopConnectionTimeoutMs: Long = PolarOfflineGattCoordinator.STOP_CONNECTION_TIMEOUT_MS

    @VisibleForTesting
    var featureTimeoutMs: Long = PolarOfflineGattCoordinator.FEATURE_READY_TIMEOUT_MS

    @VisibleForTesting
    var backfillTimeoutMs: Long = BACKFILL_TIMEOUT_MS

    @VisibleForTesting
    var clockMsProvider: () -> Long = { System.currentTimeMillis() }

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
        apiOverride = null
        sdkIntOverride = null
        stopConnectionTimeoutMs = PolarOfflineGattCoordinator.STOP_CONNECTION_TIMEOUT_MS
        featureTimeoutMs = PolarOfflineGattCoordinator.FEATURE_READY_TIMEOUT_MS
        backfillTimeoutMs = BACKFILL_TIMEOUT_MS
        clockMsProvider = { System.currentTimeMillis() }
        sessionStartTimeMs = 0L
        armedDeviceId = null
        armedExerciseId = null
    }

    /**
     * Entry point triggered upon workout start (e.g. from TrackerService).
     *
     * Non-blocking, preserves fringe-flap invariant (never re-arms during active session).
     */
    @JvmStatic
    fun onWorkoutStarted(context: Context) {
        if (getEffectiveSdkInt() < Build.VERSION_CODES.TIRAMISU) {
            Log.d(TAG, "API level < 33 (current: ${getEffectiveSdkInt()}); Polar H10 offline recording unavailable.")
            return
        }

        if (isArmed.get()) {
            Log.d(TAG, "Polar H10 offline recording already armed for active session; preserving fringe-flap invariance.")
            return
        }

        val appContext = context.applicationContext
        scope.launch(dispatcher) {
            try {
                armForActiveWorkout(appContext)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "Error arming Polar H10 offline recording: ${t.message}", t)
            }
        }
    }

    /**
     * Entry point triggered upon workout stop (from TrackerService).
     */
    @JvmStatic
    fun onWorkoutStopped(context: Context) {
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
        }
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
     * Synchronous blocking convenience entry point for TrackerService.endWorkout() (REQ-SET-105.5).
     */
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

    /**
     * Structured variant of [stopAndBackfillWorkout] exposing [PolarSyncFailureReason] so stop-time
     * transfer failures are distinguished from sleeping/unreachable straps (`ATT-10382`, `REQ-SET-119.4`).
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

        if (showOwnNotification && needsBackfill) {
            showSyncNotification(appContext)
        }

        var connected = false
        return try {
            val timeoutResult = PolarOfflineGattCoordinator.withGattYieldAndPolarApi(
                context = appContext,
                macAddress = targetMac,
                polarId = targetId,
                features = H10_OFFLINE_FEATURES,
                timeoutMs = backfillTimeoutMs,
                apiOverride = apiOverride
            ) { api ->
                if (!PolarOfflineGattCoordinator.connectWithinTimeout(api, targetId, stopConnectionTimeoutMs)) {
                    Log.w(TAG, "Polar H10 stop connection timed out after $stopConnectionTimeoutMs ms for $targetId")
                    return@withGattYieldAndPolarApi PolarSyncResult.failure(
                        PolarSyncFailureReason.SENSOR_UNREACHABLE,
                        "Stop connection timed out after $stopConnectionTimeoutMs ms"
                    )
                }
                connected = true
                if (PolarOfflineGattCoordinator.isManagedApi(api) &&
                    !PolarOfflineGattCoordinator.awaitFeaturesReady(api, targetId, H10_SYNC_FEATURES, featureTimeoutMs)
                ) {
                    Log.w(TAG, "Polar H10 offline feature timed out during stop backfill for $targetId")
                    return@withGattYieldAndPolarApi PolarSyncResult.failure(
                        PolarSyncFailureReason.TRANSFER_TIMEOUT,
                        "Offline feature timed out after $featureTimeoutMs ms"
                    )
                }

                // 1. Stop ongoing recording on strap
                try {
                    val status = api.requestRecordingStatus(targetId)
                    if (status.ongoing) {
                        api.stopRecording(targetId)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    Log.w(TAG, "Error checking/stopping recording for $targetId: ${e.message}")
                }

                // 2. Zero-gap fast path: bypass PFTP download and clean up exercises immediately
                if (!needsBackfill) {
                    Log.i(TAG, "Zero-gap fast path: bypassing PFTP download, cleaning up exercises.")
                    try {
                        val exercises = api.listExercises(targetId).toList()
                        for (entry in exercises) {
                            api.removeExercise(targetId, entry)
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        Log.w(TAG, "Error cleaning up exercises in fast path: ${e.message}")
                    }
                    return@withGattYieldAndPolarApi PolarSyncResult.SUCCESS
                }

                // 3. Needs backfill: List exercises and fetch recorded RR samples
                val exercises = try {
                    api.listExercises(targetId).toList()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    Log.w(TAG, "Error listing exercises for backfill on $targetId: ${e.message}")
                    return@withGattYieldAndPolarApi PolarSyncFailureClassifier.classifyThrowable(e, connected = true)
                }

                if (exercises.isEmpty()) {
                    Log.w(TAG, "No exercises found on Polar H10 for backfill.")
                    return@withGattYieldAndPolarApi PolarSyncResult.failure(
                        PolarSyncFailureReason.NO_RECORDING_FOUND,
                        "No exercises found on Polar H10"
                    )
                }

                var allPatchedSuccessfully = true
                var anyPatched = false
                var lastEntryFailure: PolarSyncResult? = null
                for (entry in exercises) {
                    try {
                        val data = api.fetchExercise(targetId, entry)
                        val hrSamples = data.hrSamples
                        if (hrSamples.isNotEmpty()) {
                            val anchorMs = if (effectiveStartTimeMs > 0L) {
                                effectiveStartTimeMs
                            } else {
                                entry.date.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                            }

                            val (intervals, _) = buildAnchoredSamples(workoutId, hrSamples, anchorMs, endTimeMs)
                            var patchedHrRows = 0
                            if (intervals.isNotEmpty()) {
                                // Patch WorkoutSamples.db (main HR/RR + existing H10 per-device columns) and record AccumulatedSensors
                                patchedHrRows = patchSamplesAndRecordSensors(
                                    appContext = appContext,
                                    workoutId = workoutId,
                                    baseFileName = baseFileName,
                                    anchorMs = anchorMs,
                                    intervals = intervals,
                                    deviceName = targetDeviceName
                                )

                                // Patch WorkoutRr.db
                                val rrRepo = WorkoutRrRepository.getInstance(appContext)
                                rrRepo.insertIntervals(intervals)

                                // Persist raw telemetry sidecar strictly when no non-empty live sidecar exists (REQ-SET-117.1, ATT-10008)
                                recordOfflineSidecarSafely(appContext, baseFileName, targetId, anchorMs, hrSamples)

                                anyPatched = true
                            }

                            // Transactional slot cleanup: removeExercise strictly AFTER SQLite commit (or empty trim)
                            api.removeExercise(targetId, entry)
                            Log.i(
                                TAG,
                                PolarOfflineHrTimestampAligner.formatBackfillDiagnostics(
                                    controller = "H10",
                                    workoutId = workoutId,
                                    entryPath = entry.path,
                                    rawStartTime = null,
                                    anchorMs = anchorMs,
                                    windowStartMs = effectiveStartTimeMs,
                                    windowEndMs = endTimeMs,
                                    hrValues = intervals.map { (60_000.0 / it.rrMs).roundToInt().coerceIn(30, 250) },
                                    firstSampleMs = intervals.firstOrNull()?.beatTimestampMs,
                                    lastSampleMs = intervals.lastOrNull()?.beatTimestampMs,
                                    patchedCount = patchedHrRows,
                                    committed = intervals.isNotEmpty(),
                                    flashRemoved = true,
                                    beatsCount = intervals.size
                                )
                            )
                        } else {
                            api.removeExercise(targetId, entry)
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed backfill processing for entry ${entry.path}: ${e.message}", e)
                        allPatchedSuccessfully = false
                        lastEntryFailure = PolarSyncFailureClassifier.classifyThrowable(e, connected = true)
                    }
                }

                if (runPostBackfillRecompute && anyPatched) {
                    PostWorkoutPhysiologyRecomputer.recomputeAfterHrBackfill(appContext, workoutId, baseFileName)
                    HrvPostWorkoutRecomputer.recomputeWorkout(appContext, workoutId)
                    WorkoutRepository.getInstance(appContext).refreshWorkout(workoutId)
                }

                if (allPatchedSuccessfully) {
                    PolarSyncResult.SUCCESS
                } else {
                    lastEntryFailure ?: PolarSyncResult.failure(PolarSyncFailureReason.PROTOCOL_ERROR)
                }
            }
            val outcome = timeoutResult ?: PolarSyncResult.failure(
                reason = if (connected) PolarSyncFailureReason.TRANSFER_TIMEOUT else PolarSyncFailureReason.SENSOR_UNREACHABLE,
                detailMessage = "Polar H10 backfill timed out after $backfillTimeoutMs ms"
            ).also {
                Log.w(TAG, "Polar H10 backfill timed out after $backfillTimeoutMs ms (connected=$connected); falling back cleanly.")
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
            Log.w(TAG, "Exception during Polar H10 stopAndBackfillWorkout: ${t.message}", t)
            val failure = PolarSyncFailureClassifier.classifyThrowable(t, connected = connected)
            if (needsBackfill && workoutId > 0) {
                recordPendingSync(appContext, workoutId, targetId, effectiveStartTimeMs, endTimeMs)
                PolarRetrySyncCoordinator.recordStopTimeFailure(workoutId, failure.failureReason)
            }
            failure
        } finally {
            clearArmedStateIfTokenMatches(expectedArmedToken)
            if (showOwnNotification && needsBackfill) {
                dismissSyncNotification(appContext)
            }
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
     * Synchronous blocking convenience entry point for deferred Polar H10 sync (REQ-SET-106.3, ATT-7919).
     */
    @JvmStatic
    fun syncPendingWorkoutBlocking(context: Context, workoutId: Long): Boolean {
        return runBlocking(dispatcher) {
            syncPendingWorkout(context, workoutId)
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
        var connected = false
        return try {
            PolarOfflineGattCoordinator.withGattYieldAndPolarApi(
                context = appContext,
                macAddress = targetMac,
                polarId = targetId,
                features = H10_OFFLINE_FEATURES,
                timeoutMs = backfillTimeoutMs,
                apiOverride = apiOverride
            ) { api ->
                if (!PolarOfflineGattCoordinator.connectWithinTimeout(api, targetId, backfillTimeoutMs)) {
                    Log.w(TAG, "Polar H10 pending sync connection timed out after $backfillTimeoutMs ms for $targetId")
                    return@withGattYieldAndPolarApi PolarSyncResult.failure(
                        PolarSyncFailureReason.SENSOR_UNREACHABLE,
                        "Pending sync connection timed out after $backfillTimeoutMs ms"
                    )
                }
                connected = true
                if (PolarOfflineGattCoordinator.isManagedApi(api) &&
                    !PolarOfflineGattCoordinator.awaitFeaturesReady(api, targetId, H10_SYNC_FEATURES, featureTimeoutMs)
                ) {
                    Log.w(TAG, "Polar H10 offline feature timed out during pending sync for $targetId")
                    return@withGattYieldAndPolarApi PolarSyncResult.failure(
                        PolarSyncFailureReason.TRANSFER_TIMEOUT,
                        "Offline feature timed out after $featureTimeoutMs ms"
                    )
                }

                try {
                    val status = api.requestRecordingStatus(targetId)
                    if (status.ongoing) {
                        api.stopRecording(targetId)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    Log.w(TAG, "Error checking/stopping recording for $targetId: ${e.message}")
                }

                val exercises = try {
                    api.listExercises(targetId).toList()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    Log.w(TAG, "Error listing exercises for pending sync on $targetId: ${e.message}")
                    return@withGattYieldAndPolarApi PolarSyncFailureClassifier.classifyThrowable(e, connected = true)
                }

                if (exercises.isEmpty()) {
                    Log.w(TAG, "No exercises found on Polar H10 for pending sync.")
                    return@withGattYieldAndPolarApi PolarSyncResult.failure(
                        PolarSyncFailureReason.NO_RECORDING_FOUND,
                        "No exercises found on Polar H10"
                    )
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
                    return@withGattYieldAndPolarApi PolarSyncResult.failure(
                        PolarSyncFailureReason.NO_RECORDING_FOUND,
                        "No matching exercise found"
                    )
                }

                val data = api.fetchExercise(targetId, matchingEntry)
                val hrSamples = data.hrSamples
                if (hrSamples.isNotEmpty()) {
                    val anchorMs = if (pendingData.expectedStartMs > 0L) {
                        pendingData.expectedStartMs
                    } else {
                        matchingEntry.date.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    }

                    val (intervals, _) = buildAnchoredSamples(
                        workoutId = workoutId,
                        hrSamples = hrSamples,
                        anchorMs = anchorMs,
                        endTimeMs = pendingData.expectedEndMs
                    )

                    val repo = WorkoutRepository.getInstance(appContext)
                    val baseFileName = repo.getBaseFileName(workoutId) ?: summariesDb.getBaseFileName(workoutId)

                    var patchedHrRows = 0
                    if (intervals.isNotEmpty()) {
                        patchedHrRows = patchSamplesAndRecordSensors(
                            appContext = appContext,
                            workoutId = workoutId,
                            baseFileName = baseFileName,
                            anchorMs = anchorMs,
                            intervals = intervals,
                            deviceName = targetDeviceName
                        )

                        val rrRepo = WorkoutRrRepository.getInstance(appContext)
                        rrRepo.insertIntervals(intervals)

                        // Persist raw telemetry sidecar strictly when no non-empty live sidecar exists (REQ-SET-117.1, ATT-10008)
                        recordOfflineSidecarSafely(appContext, baseFileName, targetId, anchorMs, hrSamples)

                        PostWorkoutPhysiologyRecomputer.recomputeAfterHrBackfill(appContext, workoutId, baseFileName)
                        HrvPostWorkoutRecomputer.recomputeWorkout(appContext, workoutId)
                    }

                    summariesDb.clearPolarSyncPending(workoutId)
                    PolarRetrySyncCoordinator.clearState(workoutId)

                    api.removeExercise(targetId, matchingEntry)
                    Log.i(
                        TAG,
                        PolarOfflineHrTimestampAligner.formatBackfillDiagnostics(
                            controller = "H10-Pending",
                            workoutId = workoutId,
                            entryPath = matchingEntry.path,
                            rawStartTime = null,
                            anchorMs = anchorMs,
                            windowStartMs = pendingData.expectedStartMs,
                            windowEndMs = pendingData.expectedEndMs,
                            hrValues = intervals.map { (60_000.0 / it.rrMs).roundToInt().coerceIn(30, 250) },
                            firstSampleMs = intervals.firstOrNull()?.beatTimestampMs,
                            lastSampleMs = intervals.lastOrNull()?.beatTimestampMs,
                            patchedCount = patchedHrRows,
                            committed = intervals.isNotEmpty(),
                            flashRemoved = true,
                            beatsCount = intervals.size
                        )
                    )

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
                                if (baseFileName != null) {
                                    exportManager.invalidateWorkoutExport(baseFileName)
                                }
                                exportManager.exportWorkout(updatedWorkout)
                            } catch (e: Exception) {
                                Log.w(TAG, "Non-fatal export exception after deferred sync: ${e.message}")
                            }
                        }
                    }
                    PolarSyncResult.SUCCESS
                } else {
                    api.removeExercise(targetId, matchingEntry)
                    summariesDb.clearPolarSyncPending(workoutId)
                    PolarRetrySyncCoordinator.clearState(workoutId)
                    WorkoutRepository.getInstance(appContext).refreshWorkout(workoutId)
                    PolarSyncResult.SUCCESS
                }
            } ?: PolarSyncResult.failure(
                reason = if (connected) PolarSyncFailureReason.TRANSFER_TIMEOUT else PolarSyncFailureReason.SENSOR_UNREACHABLE,
                detailMessage = "Pending sync timed out after $backfillTimeoutMs ms"
            )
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
    suspend fun armForActiveWorkout(context: Context): Boolean {
        if (getEffectiveSdkInt() < Build.VERSION_CODES.TIRAMISU) {
            return false
        }
        if (isArmed.get()) {
            return true
        }

        val appContext = context.applicationContext
        val targetDevice = PolarOfflineGattCoordinator.findEnabledPolarDevice(appContext) { name, mac ->
            PolarOfflineGattCoordinator.isPolarH10Device(appContext, name, macAddress = mac)
        }
        if (targetDevice == null) {
            Log.d(TAG, "No enabled Polar H10 device found in database.")
            return false
        }

        return executeArming(context, targetDevice.macAddress, targetDevice.polarId)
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
