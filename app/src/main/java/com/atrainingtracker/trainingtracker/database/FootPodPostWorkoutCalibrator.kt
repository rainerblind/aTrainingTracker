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
 * along with this program.  If not, see https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.database

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.odometry.ExtendedRtsOdometrySmoother
import com.atrainingtracker.banalservice.odometry.FootPodCalibrator
import com.atrainingtracker.banalservice.odometry.SmoothedAltitudeSlopePoint
import com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import java.util.Locale

/**
 * Post-workout ERTS foot pod calibration recomputer (`REQ-SEN-044.2`, `REQ-SEN-044.3`).
 *
 * Reconstructs raw foot pod distance deltas strictly from device-attributed `RUN_SPEED` columns
 * (`DISTANCE_m (<devName>)` / `SPEED_mps (<devName>)` / `CADENCE (<devName>)`) using the
 * timestamped calibration timeline so in-workout online updates are accurately un-scaled before
 * running [FootPodCalibrator] against the ERTS-smoothed 3D trajectory.
 */
object FootPodPostWorkoutCalibrator {
    private const val TAG = "FootPodPostWorkoutCal"
    private const val MIN_ACCURACY_M = 2.0
    private const val MAX_ACCURACY_M = 6.0
    private const val ACCURACY_SCALE = 0.25
    private const val MAX_PLAUSIBLE_DELTA_M = 100.0
    private const val MAX_SAMPLE_DT_SEC = 10.0
    private const val PERCENT_TO_RATIO = 100.0
    private const val MS_PER_SECOND = 1000.0
    internal const val INTER_SESSION_SYS_VARIANCE = 1e-4
    internal const val INTER_SESSION_WEAR_PROCESS_NOISE = 2.5e-5
    internal const val INTER_SESSION_PRIOR_VAR_FLOOR = 2.5e-5
    internal const val INTER_SESSION_REF_DISTANCE_M = 2_000.0
    internal const val INTER_SESSION_MAX_PRIOR_DISTANCE_M = 20_000.0
    internal const val INTER_SESSION_MAX_STEP_DELTA = 0.015
    private const val ONLINE_SESSION_DEDUP_WINDOW_MS = 14_400_000L

    @Volatile
    internal var broadcastDispatcher: (Context, Intent) -> Unit = { ctx, intent -> ctx.sendBroadcast(intent) }

    internal fun resetForTesting() {
        broadcastDispatcher = { ctx, intent -> ctx.sendBroadcast(intent) }
    }

    internal data class DeviceSampleSeries(
        val distancesM: List<Double?>,
        val speedsMps: List<Double?>,
        val cadencesSpm: List<Double?>
    )

    internal data class FactorTimelineEntry(
        val timestampMs: Long,
        val factor: Double
    )

    internal data class InMemoryRefinedFactor(
        val deviceId: Long, val refinedFactor: Double, val qualifiedDistanceMeters: Double, val isStale: Boolean
    )

    internal data class ConvergedPrior(
        val factor: Double,
        val priorQualifiedDistanceMeters: Double
    )

    /**
     * Resolves a converged pre-workout auto-calibration prior for `(deviceId, targetShoeId)` strictly
     * after any `MANUAL_RESET` or `MANUAL_OVERRIDE` (`REQ-SEN-044.2`, `ATT-11025`).
     */
    internal fun resolveConvergedPrior(
        targetHistoryAsc: List<FootPodCalibrationRecord>,
        workoutStartMs: Long,
        currentWorkoutId: Long
    ): ConvergedPrior? {
        val preWorkout = targetHistoryAsc.filter { rec ->
            rec.timestampMs <= workoutStartMs && (rec.workoutId == null || rec.workoutId != currentWorkoutId)
        }
        val lastManualIdx = preWorkout.indexOfLast {
            it.source == FootPodCalibrationSource.MANUAL_RESET || it.source == FootPodCalibrationSource.MANUAL_OVERRIDE
        }
        val afterManual = if (lastManualIdx >= 0) preWorkout.subList(lastManualIdx + 1, preWorkout.size) else preWorkout
        val autoRecords = afterManual.filter(::isConvergedAutoRecord)
        val totalPriorDist = if (autoRecords.isEmpty()) 0.0 else computeDeduplicatedPriorDistance(autoRecords)
        return if (totalPriorDist >= FootPodCalibrator.MIN_CONVERGENCE_DISTANCE_METERS) {
            ConvergedPrior(sanitizeFactor(autoRecords.last().calibrationFactor), totalPriorDist)
        } else {
            null
        }
    }

    private fun isConvergedAutoRecord(rec: FootPodCalibrationRecord): Boolean {
        val isAuto = rec.source == FootPodCalibrationSource.POST_WORKOUT_ERTS ||
            rec.source == FootPodCalibrationSource.ONLINE_GNSS
        val dist = rec.qualifiedDistanceMeters
        return isAuto && dist != null && dist.isFinite() && dist >= FootPodCalibrator.MIN_CONVERGENCE_DISTANCE_METERS
    }

    private fun computeDeduplicatedPriorDistance(autoRecords: List<FootPodCalibrationRecord>): Double {
        val postWorkoutTs = autoRecords
            .filter { it.source == FootPodCalibrationSource.POST_WORKOUT_ERTS }
            .map { it.timestampMs }
        val distByWorkout = HashMap<Long, Double>()
        var unlinkedDist = 0.0
        for (rec in autoRecords) {
            val dist = rec.qualifiedDistanceMeters ?: continue
            val wId = rec.workoutId
            if (wId != null) {
                distByWorkout[wId] = maxOf(distByWorkout[wId] ?: 0.0, dist)
            } else if (rec.source == FootPodCalibrationSource.POST_WORKOUT_ERTS ||
                postWorkoutTs.none { pwTs ->
                    pwTs >= rec.timestampMs && pwTs - rec.timestampMs <= ONLINE_SESSION_DEDUP_WINDOW_MS
                }
            ) {
                unlinkedDist += dist
            }
        }
        return (distByWorkout.values.sum() + unlinkedDist).coerceAtMost(INTER_SESSION_MAX_PRIOR_DISTANCE_M)
    }

    /**
     * Applies two-level Bayesian inter-session Kalman fusion with a bounded single-session step
     * (`±0.015`) when a converged prior exists, preserving uncapped cold-start convergence when
     * [prior] is `null` (`REQ-SEN-044.2`, `ATT-11025`).
     */
    internal fun fuseSessionWithPrior(
        sessionFactor: Double,
        sessionVariance: Double,
        sessionQualifiedDistM: Double,
        prior: ConvergedPrior?
    ): Double {
        val cleanSession = sanitizeFactor(sessionFactor)
        if (prior == null) return cleanSession
        val pPrior = maxOf(
            INTER_SESSION_PRIOR_VAR_FLOOR,
            INTER_SESSION_SYS_VARIANCE / maxOf(1.0, prior.priorQualifiedDistanceMeters / INTER_SESSION_REF_DISTANCE_M)
        ) + INTER_SESSION_WEAR_PROCESS_NOISE
        val withinVar = if (sessionVariance.isFinite() && sessionVariance >= 0.0) sessionVariance else 0.0
        val sessDist = if (sessionQualifiedDistM.isFinite() && sessionQualifiedDistM > 0.0) {
            sessionQualifiedDistM
        } else {
            1.0
        }
        val rSess = withinVar + INTER_SESSION_SYS_VARIANCE * maxOf(1.0, INTER_SESSION_REF_DISTANCE_M / sessDist)
        val kGain = pPrior / (pPrior + rSess)
        val delta = (kGain * (cleanSession - prior.factor))
            .coerceIn(-INTER_SESSION_MAX_STEP_DELTA, INTER_SESSION_MAX_STEP_DELTA)
        return sanitizeFactor(prior.factor + delta)
    }

    /** Pure in-memory post-workout foot-pod factor estimation for ERTS Pass-2 (`REQ-FIL-086.3`). Zero DB writes. */
    @Suppress("LongParameterList", "ReturnCount")
    internal fun estimateRefinedFactorInMemory(
        context: Context, workoutId: Long, deviceId: Long, series: DeviceSampleSeries,
        rawRows: List<ErtsPostWorkoutRecomputer.RawSampleRow>, smoothedOdometry: List<SmoothedOdometryPoint>,
        smoothedAltitude: List<SmoothedAltitudeSlopePoint>?, pauseMask: BooleanArray
    ): InMemoryRefinedFactor? {
        val invalidIds = workoutId <= 0L || deviceId <= 0L
        if (invalidIds || rawRows.size < 2 || smoothedOdometry.size != rawRows.size) return null
        val appContext = context.applicationContext ?: context
        val devicesDb = DevicesDatabaseManager.getInstance(appContext)
        if (!devicesDb.isFootPodAutoCalibrateEnabled(deviceId)) return null
        val equipmentRepo = PostWorkoutCalibrationPorts.resolveEquipmentPort(appContext)
        val summariesDb = WorkoutSummariesDatabaseManager.getInstance(appContext)
        val verifiedShoeId = summariesDb.getLong(workoutId, WorkoutSummaries.EQUIPMENT_ID)
            ?.takeIf { it > 0L && equipmentRepo.isRunShoeEquipment(it) }
        val liveScopeId = equipmentRepo.resolveUniqueActiveRunShoeForDevice(deviceId)?.id
        val targetShoeId = verifiedShoeId ?: liveScopeId
        val startMs = rawRows.first().timestampMs; val endMs = rawRows.last().timestampMs
        val allHist = equipmentRepo.getFootPodCalibrationHistoryForDevice(deviceId)
        val devFallback = sanitizeFactor(devicesDb.getCalibrationFactor(deviceId))
        val preFallback = resolveLivePreWorkoutFallbackFactor(
            equipmentRepo, deviceId, workoutId, liveScopeId, startMs, devFallback
        )
        val timeline = buildFactorTimeline(
            allHist.filter { it.equipmentId == liveScopeId }, startMs, endMs, preFallback
        )
        val initFactor = resolveFactorAt(timeline, startMs, preFallback)
        val rawCum = reconstructRawCumulativeDistance(rawRows, series, pauseMask, timeline, initFactor) ?: return null
        val cal = runCalibratorOnTrajectory(
            initFactor, rawRows, smoothedOdometry, smoothedAltitude, pauseMask, series, rawCum
        )
        val diag = cal.getDiagnosticsSnapshot()
        if (!diag.isConverged) {
            logInfoOrDebug(
                isInfo = false,
                "Pass-2 estimate non-converged workout=%d device=%d updates=%d qualifiedDistM=%.1f factor=%.4f " +
                    "reason=%s rejYaw=%d rejSlope=%d",
                workoutId, deviceId, diag.updateCount, diag.totalQualifiedDistanceMeters,
                diag.calibrationFactor, resolveNonConvergedReason(diag), diag.rejectedYaw, diag.rejectedSlope
            )
            return null
        }
        val targetHist = allHist.filter { it.equipmentId == targetShoeId }
        val prior = resolveConvergedPrior(targetHist, startMs, workoutId)
        val stale = isNewerCalibrationPresent(equipmentRepo, deviceId, targetShoeId, workoutId, endMs, targetHist)
        val refined = fuseSessionWithPrior(
            diag.calibrationFactor, diag.variance, diag.totalQualifiedDistanceMeters, prior
        )
        logInfoOrDebug(
            isInfo = false,
            "Pass-2 estimate converged workout=%d device=%d updates=%d qualifiedDistM=%.1f factor=%.4f stale=%s",
            workoutId, deviceId, diag.updateCount, diag.totalQualifiedDistanceMeters, refined, stale.toString()
        )
        return InMemoryRefinedFactor(deviceId, refined, diag.totalQualifiedDistanceMeters, stale)
    }

    /**
     * Runs [FootPodCalibrator] over the ERTS-smoothed trajectory passing `yawRateRadPerSec = null`
     * so curvature gating strictly uses trajectory course rate (`REQ-SEN-047.3`).
     */
    @Suppress("LongParameterList")
    private fun runCalibratorOnTrajectory(
        initialFactor: Double, rawRows: List<ErtsPostWorkoutRecomputer.RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>, smoothedAltitude: List<SmoothedAltitudeSlopePoint>?,
        pauseMask: BooleanArray, series: DeviceSampleSeries, rawCumulative: DoubleArray
    ): FootPodCalibrator {
        val cal = FootPodCalibrator(initialFactor)
        for (i in rawRows.indices) {
            if (i > 0 && i < pauseMask.size && pauseMask[i]) cal.breakSegment()
            val row = rawRows[i]
            if (!ExtendedRtsOdometrySmoother.hasValidGnssFix(row.latitude, row.longitude)) {
                cal.breakSegment()
                continue
            }
            val odom = smoothedOdometry[i]
            val alt = smoothedAltitude?.getOrNull(i)
            val rawAcc = row.accuracyM?.takeIf { it.isFinite() && it > 0.0 }
            val acc = when {
                rawAcc == null -> MIN_ACCURACY_M
                rawAcc > FootPodCalibrator.MAX_ONLINE_GNSS_ACCURACY_METERS -> rawAcc
                else -> (rawAcc * ACCURACY_SCALE).coerceIn(MIN_ACCURACY_M, MAX_ACCURACY_M)
            }
            cal.processTelemetry(
                odom.latitude, odom.longitude, alt?.altitudeM, rawCumulative[i], acc, odom.speedMps,
                series.cadencesSpm.getOrNull(i), null, odom.bearingDeg,
                alt?.slopePercent?.takeIf { it.isFinite() }?.let { it / PERCENT_TO_RATIO }, odom.timestampMs
            )
        }
        return cal
    }

    /** Fault-isolated entrypoint called by [ErtsPostWorkoutRecomputer]. */
    @Suppress("LongParameterList")
    internal fun calibratePostWorkoutSafely(
        context: Context,
        workoutId: Long,
        samplesDb: SQLiteDatabase,
        tableName: String,
        rawRows: List<ErtsPostWorkoutRecomputer.RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?,
        smoothedAltitude: List<SmoothedAltitudeSlopePoint>?,
        pauseMask: BooleanArray
    ) {
        runCatching {
            calibratePostWorkout(
                context, workoutId, samplesDb, tableName, rawRows, smoothedOdometry, smoothedAltitude, pauseMask
            )
        }.onFailure { t ->
            t.rethrowIfCancellation()
            Log.w(TAG, "Post-workout foot pod calibration failed for workout $workoutId", t)
        }
    }

    /**
     * Runs fault-isolated post-workout ERTS calibration for every `RUN_SPEED` device active in
     * [workoutId] with `footPodAutoCalibrate == true`.
     *
     * @return number of foot pods that produced a newly persisted `POST_WORKOUT_ERTS` calibration.
     */
    @Suppress("LongParameterList", "ReturnCount", "TooGenericExceptionCaught")
    internal fun calibratePostWorkout(
        context: Context,
        workoutId: Long,
        samplesDb: SQLiteDatabase,
        tableName: String,
        rawRows: List<ErtsPostWorkoutRecomputer.RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?,
        smoothedAltitude: List<SmoothedAltitudeSlopePoint>?,
        pauseMask: BooleanArray
    ): Int {
        val validOdometry = smoothedOdometry
            ?.takeIf { workoutId > 0L && rawRows.size >= 2 && it.size == rawRows.size }
            ?: return 0
        val appContext = context.applicationContext ?: context
        val activeDeviceIds = ActiveDevicesDbHelper.getInstance(appContext)
            .getDatabaseIdsOfActiveDevices(workoutId)
        if (activeDeviceIds.isEmpty()) return 0

        val devicesDb = DevicesDatabaseManager.getInstance(appContext)
        val equipmentRepo = PostWorkoutCalibrationPorts.resolveEquipmentPort(appContext)
        val summariesDb = WorkoutSummariesDatabaseManager.getInstance(appContext)

        val candidateDevices = activeDeviceIds.distinct().filter { deviceId ->
            deviceId > 0L &&
                devicesDb.getDeviceType(deviceId) == DeviceType.RUN_SPEED &&
                devicesDb.isFootPodAutoCalibrateEnabled(deviceId)
        }
        if (candidateDevices.isEmpty()) return 0

        val workoutEquipmentId = summariesDb.getLong(workoutId, WorkoutSummaries.EQUIPMENT_ID)
            ?.takeIf { it > 0L && equipmentRepo.isRunShoeEquipment(it) }
        val workoutStartMs = rawRows.first().timestampMs
        val workoutEndMs = rawRows.last().timestampMs

        var updatedCount = 0
        for (deviceId in candidateDevices) {
            try {
                if (calibrateSingleDevice(
                        appContext = appContext,
                        devicesDb = devicesDb,
                        equipmentRepo = equipmentRepo,
                        workoutId = workoutId,
                        deviceId = deviceId,
                        verifiedWorkoutShoeId = workoutEquipmentId,
                        workoutStartMs = workoutStartMs,
                        workoutEndMs = workoutEndMs,
                        samplesDb = samplesDb,
                        tableName = tableName,
                        rawRows = rawRows,
                        smoothedOdometry = validOdometry,
                        smoothedAltitude = smoothedAltitude,
                        pauseMask = pauseMask
                    )
                ) {
                    updatedCount++
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.w(TAG, "Post-workout foot pod calibration failed for device=$deviceId workout=$workoutId", e)
            }
        }
        return updatedCount
    }

    @Suppress("LongParameterList", "LongMethod", "CyclomaticComplexMethod", "ReturnCount")
    private fun calibrateSingleDevice(
        appContext: Context,
        devicesDb: DevicesDatabaseManager,
        equipmentRepo: PostWorkoutEquipmentPort,
        workoutId: Long,
        deviceId: Long,
        verifiedWorkoutShoeId: Long?,
        workoutStartMs: Long,
        workoutEndMs: Long,
        samplesDb: SQLiteDatabase,
        tableName: String,
        rawRows: List<ErtsPostWorkoutRecomputer.RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>,
        smoothedAltitude: List<SmoothedAltitudeSlopePoint>?,
        pauseMask: BooleanArray
    ): Boolean {
        if (equipmentRepo.hasPostWorkoutFootPodCalibration(deviceId, workoutId)) {
            logInfoOrDebug(false, "Post-workout skip workout=%d device=%d reason=already_calibrated",
                workoutId, deviceId)
            return false
        }
        val deviceName = devicesDb.getDeviceName(deviceId)?.trim()?.takeIf { it.isNotEmpty() } ?: run {
            logInfoOrDebug(false, "Post-workout skip workout=%d device=%d reason=missing_device_name",
                workoutId, deviceId)
            return false
        }
        val series = readDeviceAttributedSeries(samplesDb, tableName, deviceName, rawRows.size) ?: run {
            logInfoOrDebug(
                false, "Post-workout skip workout=%d device=%d name=%s reason=missing_attributed_series",
                workoutId, deviceId, deviceName
            )
            return false
        }

        // Live scope that actually scaled recorded DISTANCE_m (matches FootPodCalibrationSessionCoordinator):
        // unique linked non-retired RUN shoe, else sensor fallback (null); ignores WorkoutSummaries.EQUIPMENT_ID.
        val liveScopeEquipmentId = equipmentRepo.resolveUniqueActiveRunShoeForDevice(deviceId)?.id
        // Persistence target scope: (1) verified RUN WorkoutSummaries.EQUIPMENT_ID,
        // (2) unique linked non-retired RUN shoe, (3) null (sensor-level fallback).
        val targetShoeId = verifiedWorkoutShoeId ?: liveScopeEquipmentId

        val allDeviceHistoryAsc = equipmentRepo.getFootPodCalibrationHistoryForDevice(deviceId)
        val liveHistoryAsc = allDeviceHistoryAsc.filter { it.equipmentId == liveScopeEquipmentId }
        val targetHistoryAsc = allDeviceHistoryAsc.filter { it.equipmentId == targetShoeId }

        val deviceFallbackFactor = sanitizeFactor(devicesDb.getCalibrationFactor(deviceId))
        val livePreWorkoutFallback = resolveLivePreWorkoutFallbackFactor(
            equipmentRepo = equipmentRepo,
            deviceId = deviceId,
            workoutId = workoutId,
            liveScopeEquipmentId = liveScopeEquipmentId,
            workoutStartMs = workoutStartMs,
            deviceFallbackFactor = deviceFallbackFactor
        )
        val timeline = buildFactorTimeline(liveHistoryAsc, workoutStartMs, workoutEndMs, livePreWorkoutFallback)
        val initialFactor = resolveFactorAt(timeline, workoutStartMs, livePreWorkoutFallback)
        val rawCumulative = reconstructRawCumulativeDistance(rawRows, series, pauseMask, timeline, initialFactor)
            ?: run {
                logInfoOrDebug(
                    false, "Post-workout skip workout=%d device=%d name=%s reason=no_raw_pod_signal",
                    workoutId, deviceId, deviceName
                )
                return false
            }

        val calibrator = runCalibratorOnTrajectory(
            initialFactor, rawRows, smoothedOdometry, smoothedAltitude, pauseMask, series, rawCumulative
        )
        val diag = calibrator.getDiagnosticsSnapshot()
        if (!diag.isConverged) {
            logInfoOrDebug(
                true,
                "Post-workout non-converged workout=%d device=%d name=%s shoe=%s updates=%d qualifiedDistM=%.1f " +
                    "factor=%.4f var=%.6f reason=%s rejYaw=%d rejSlope=%d rejSpdCad=%d rejAcc=%d rejOutlier=%d",
                workoutId, deviceId, deviceName, targetShoeId?.toString() ?: "fallback", diag.updateCount,
                diag.totalQualifiedDistanceMeters, diag.calibrationFactor, diag.variance,
                resolveNonConvergedReason(diag), diag.rejectedYaw, diag.rejectedSlope,
                diag.rejectedSpeedCadence, diag.rejectedAccuracy, diag.rejectedOutlier
            )
            return false
        }

        val prior = resolveConvergedPrior(targetHistoryAsc, workoutStartMs, workoutId)
        val refinedFactor = fuseSessionWithPrior(
            diag.calibrationFactor, diag.variance, diag.totalQualifiedDistanceMeters, prior
        )
        val qualifiedDist = diag.totalQualifiedDistanceMeters

        // Staleness guard: ignore own-workout ONLINE_GNSS flush rows; block only genuinely newer calibrations.
        val isStale = isNewerCalibrationPresent(
            equipmentRepo = equipmentRepo,
            deviceId = deviceId,
            targetShoeId = targetShoeId,
            workoutId = workoutId,
            workoutEndMs = workoutEndMs,
            targetHistoryAsc = targetHistoryAsc
        )
        val ownWorkoutOnlineMaxTs = targetHistoryAsc
            .filter { it.workoutId == workoutId && it.source == FootPodCalibrationSource.ONLINE_GNSS }
            .maxOfOrNull { it.timestampMs }
        val recordTimestampMs = if (isStale) {
            maxOf(workoutEndMs, 1L)
        } else {
            maxOf(workoutEndMs, ownWorkoutOnlineMaxTs ?: 0L, 1L)
        }
        val mutatedDevicesDb = targetShoeId == null && !isStale
        val previousDeviceFactor = if (mutatedDevicesDb) devicesDb.getCalibrationFactor(deviceId) else null
        if (mutatedDevicesDb) {
            devicesDb.setCalibrationFactor(deviceId, refinedFactor)
        }
        var historyRecorded = false
        try {
            val recordedRowId = equipmentRepo.recordFootPodCalibration(
                deviceId = deviceId, equipmentId = targetShoeId, calibrationFactor = refinedFactor,
                timestampMs = recordTimestampMs, source = FootPodCalibrationSource.POST_WORKOUT_ERTS,
                workoutId = workoutId, qualifiedDistanceMeters = qualifiedDist,
                updateActiveFactor = targetShoeId != null && !isStale
            )
            historyRecorded = recordedRowId > 0L
        } finally {
            if (!historyRecorded && mutatedDevicesDb && previousDeviceFactor != null) {
                runCatching { devicesDb.setCalibrationFactor(deviceId, previousDeviceFactor) }
            }
        }
        if (!historyRecorded) {
            return false
        }

        if (!isStale && targetShoeId == liveScopeEquipmentId) {
            val intent = Intent(BANALService.CALIBRATION_FACTOR_CHANGED).apply {
                putExtra(BANALService.DEVICE_ID, deviceId)
                putExtra(BANALService.CALIBRATION_FACTOR, refinedFactor)
                setPackage(appContext.packageName)
            }
            runCatching { broadcastDispatcher(appContext, intent) }
        }
        logInfoOrDebug(
            true,
            "Post-workout converged workout=%d device=%d name=%s shoe=%s updates=%d qualifiedDistM=%.1f " +
                "factor=%.4f initialFactor=%.4f stale=%s rejYaw=%d rejSlope=%d rejSpdCad=%d rejAcc=%d rejOutlier=%d",
            workoutId, deviceId, deviceName, targetShoeId?.toString() ?: "fallback", diag.updateCount,
            diag.totalQualifiedDistanceMeters, refinedFactor, initialFactor, isStale.toString(), diag.rejectedYaw,
            diag.rejectedSlope, diag.rejectedSpeedCadence, diag.rejectedAccuracy, diag.rejectedOutlier
        )
        return true
    }

    private fun logInfoOrDebug(isInfo: Boolean, fmt: String, vararg args: Any) {
        val msg = String.format(Locale.US, fmt, *args)
        if (isInfo) Log.i(TAG, msg) else Log.d(TAG, msg)
    }

    private fun resolveNonConvergedReason(diag: FootPodCalibrator.DiagnosticsSnapshot): String = when {
        diag.updateCount < FootPodCalibrator.MIN_CONVERGENCE_UPDATES -> "insufficient_updates"
        diag.totalQualifiedDistanceMeters < FootPodCalibrator.MIN_CONVERGENCE_DISTANCE_METERS -> "insufficient_distance"
        diag.variance >= FootPodCalibrator.MAX_CONVERGENCE_VARIANCE -> "high_variance"
        else -> "not_converged"
    }

    @Suppress("LongParameterList", "ReturnCount")
    private fun resolveLivePreWorkoutFallbackFactor(
        equipmentRepo: PostWorkoutEquipmentPort,
        deviceId: Long,
        workoutId: Long,
        liveScopeEquipmentId: Long?,
        workoutStartMs: Long,
        deviceFallbackFactor: Double
    ): Double {
        val sessionInitial = PostWorkoutCalibrationPorts
            .getFootPodWorkoutInitialLiveFactor(workoutId, deviceId)
        if (sessionInitial != null) return sanitizeFactor(sessionInitial)
        if (liveScopeEquipmentId != null) {
            val shoeRow = equipmentRepo.getFootPodShoeCalibrationFactor(deviceId, liveScopeEquipmentId)
            if (shoeRow != null && shoeRow.updatedAtMs <= workoutStartMs) {
                return sanitizeFactor(shoeRow.calibrationFactor)
            }
        }
        return deviceFallbackFactor
    }

    @Suppress("LongParameterList", "ReturnCount")
    private fun isNewerCalibrationPresent(
        equipmentRepo: PostWorkoutEquipmentPort,
        deviceId: Long,
        targetShoeId: Long?,
        workoutId: Long,
        workoutEndMs: Long,
        targetHistoryAsc: List<FootPodCalibrationRecord>
    ): Boolean {
        val ownWorkoutOnlineTs = HashSet<Long>()
        for (record in targetHistoryAsc) {
            if (record.timestampMs > workoutEndMs) {
                val isOwnWorkoutOnline = record.workoutId == workoutId &&
                    record.source == FootPodCalibrationSource.ONLINE_GNSS
                if (isOwnWorkoutOnline) {
                    ownWorkoutOnlineTs.add(record.timestampMs)
                } else {
                    return true
                }
            }
        }
        if (targetShoeId != null) {
            val existingShoe = equipmentRepo.getFootPodShoeCalibrationFactor(deviceId, targetShoeId)
            if (existingShoe != null && existingShoe.updatedAtMs > workoutEndMs) {
                val isOwnFlush = existingShoe.source == FootPodCalibrationSource.ONLINE_GNSS &&
                    existingShoe.updatedAtMs in ownWorkoutOnlineTs
                if (!isOwnFlush) return true
            }
        }
        return false
    }

    /**
     * Reads strictly device-attributed columns (`DISTANCE_m (<devName>)`, `SPEED_mps (<devName>)`,
     * `CADENCE (<devName>)`) from [tableName]. Returns `null` if neither device-attributed distance
     * nor device-attributed speed column exists (never falls back to canonical GPS columns).
     */
    @Suppress("CyclomaticComplexMethod", "NestedBlockDepth", "ReturnCount")
    internal fun readDeviceAttributedSeries(
        samplesDb: SQLiteDatabase,
        tableName: String,
        deviceName: String,
        expectedRows: Int
    ): DeviceSampleSeries? {
        val distColName = "${SensorType.DISTANCE_m.name} ($deviceName)"
        val speedColName = "${SensorType.SPEED_mps.name} ($deviceName)"
        val cadenceColName = "${SensorType.CADENCE.name} ($deviceName)"

        val quotedTable = quoteTableName(tableName)
        val availableCols = LinkedHashSet<String>()
        samplesDb.rawQuery("PRAGMA table_info($quotedTable)", null).use { c ->
            val nameIdx = c.getColumnIndex("name")
            if (nameIdx >= 0) {
                while (c.moveToNext()) {
                    c.getString(nameIdx)?.let { availableCols.add(it) }
                }
            }
        }

        val matchedDistCol = availableCols.firstOrNull { it.equals(distColName, ignoreCase = true) }
        val matchedSpeedCol = availableCols.firstOrNull { it.equals(speedColName, ignoreCase = true) }
        val matchedCadenceCol = availableCols.firstOrNull { it.equals(cadenceColName, ignoreCase = true) }

        if (matchedDistCol == null && matchedSpeedCol == null) {
            return null
        }

        val projection = mutableListOf(WorkoutSamplesDbHelper.C_ID)
        matchedDistCol?.let { projection.add(quoteIdentifier(it)) }
        matchedSpeedCol?.let { projection.add(quoteIdentifier(it)) }
        matchedCadenceCol?.let { projection.add(quoteIdentifier(it)) }

        val distList = ArrayList<Double?>(expectedRows)
        val speedList = ArrayList<Double?>(expectedRows)
        val cadenceList = ArrayList<Double?>(expectedRows)

        samplesDb.query(
            quotedTable,
            projection.toTypedArray(),
            null,
            null,
            null,
            null,
            "${WorkoutSamplesDbHelper.C_ID} ASC"
        ).use { cursor ->
            val distIdx = matchedDistCol?.let { cursor.getColumnIndex(it) } ?: -1
            val speedIdx = matchedSpeedCol?.let { cursor.getColumnIndex(it) } ?: -1
            val cadenceIdx = matchedCadenceCol?.let { cursor.getColumnIndex(it) } ?: -1

            while (cursor.moveToNext()) {
                distList.add(readFiniteDouble(cursor, distIdx))
                speedList.add(readFiniteDouble(cursor, speedIdx))
                cadenceList.add(readFiniteDouble(cursor, cadenceIdx))
            }
        }

        if (distList.size != expectedRows) {
            return null
        }
        return DeviceSampleSeries(distList, speedList, cadenceList)
    }

    internal fun buildFactorTimeline(
        historyAsc: List<FootPodCalibrationRecord>,
        workoutStartMs: Long,
        workoutEndMs: Long,
        fallbackFactor: Double
    ): List<FactorTimelineEntry> {
        val entries = mutableListOf<FactorTimelineEntry>()
        val preWorkout = historyAsc.lastOrNull { it.timestampMs <= workoutStartMs }
        entries.add(
            FactorTimelineEntry(
                timestampMs = Long.MIN_VALUE,
                factor = sanitizeFactor(preWorkout?.calibrationFactor ?: fallbackFactor)
            )
        )
        historyAsc
            .filter {
                it.timestampMs in (workoutStartMs + 1L)..workoutEndMs &&
                    it.source != FootPodCalibrationSource.POST_WORKOUT_ERTS
            }
            .forEach { record ->
                entries.add(
                    FactorTimelineEntry(
                        timestampMs = record.timestampMs,
                        factor = sanitizeFactor(record.calibrationFactor)
                    )
                )
            }
        return entries
    }

    internal fun resolveFactorAt(
        timeline: List<FactorTimelineEntry>,
        timestampMs: Long,
        fallbackFactor: Double
    ): Double {
        var active = fallbackFactor
        for (entry in timeline) {
            if (entry.timestampMs <= timestampMs) {
                active = entry.factor
            } else {
                break
            }
        }
        return sanitizeFactor(active)
    }

    @Suppress("CyclomaticComplexMethod", "NestedBlockDepth")
    internal fun reconstructRawCumulativeDistance(
        rawRows: List<ErtsPostWorkoutRecomputer.RawSampleRow>,
        series: DeviceSampleSeries,
        pauseMask: BooleanArray,
        timeline: List<FactorTimelineEntry>,
        fallbackFactor: Double
    ): DoubleArray? {
        val n = rawRows.size
        val rawCumulative = DoubleArray(n)
        var cumulativeRaw = 0.0
        var lastCalibratedDist: Double? = null
        var anyPodSignal = false

        for (i in 0 until n) {
            val ts = rawRows[i].timestampMs
            val appliedFactor = resolveFactorAt(timeline, ts, fallbackFactor)
            val dist = series.distancesM[i]
            val spd = series.speedsMps[i]
            val isPause = i > 0 && i < pauseMask.size && pauseMask[i]

            if (isPause) {
                lastCalibratedDist = dist
                rawCumulative[i] = cumulativeRaw
                continue
            }

            var deltaRaw = 0.0
            if (dist != null) {
                anyPodSignal = true
                val prev = lastCalibratedDist
                if (prev != null) {
                    val deltaCal = dist - prev
                    if (deltaCal >= 0.0 && deltaCal <= MAX_PLAUSIBLE_DELTA_M) {
                        deltaRaw = deltaCal / appliedFactor
                    }
                }
                lastCalibratedDist = dist
            } else if (spd != null && i > 0) {
                anyPodSignal = true
                val dtSec = (ts - rawRows[i - 1].timestampMs) / MS_PER_SECOND
                if (dtSec > 0.0 && dtSec <= MAX_SAMPLE_DT_SEC && spd >= 0.0) {
                    val deltaCal = spd * dtSec
                    if (deltaCal <= MAX_PLAUSIBLE_DELTA_M) {
                        deltaRaw = deltaCal / appliedFactor
                    }
                }
            }

            cumulativeRaw += deltaRaw
            rawCumulative[i] = cumulativeRaw
        }

        return if (anyPodSignal && cumulativeRaw > 0.0) rawCumulative else null
    }

    private fun readFiniteDouble(cursor: android.database.Cursor, index: Int): Double? {
        if (index < 0 || cursor.isNull(index)) return null
        return cursor.getDouble(index).takeIf { it.isFinite() }
    }

    private fun quoteIdentifier(name: String): String = "\"${name.replace("\"", "\"\"")}\""
    private fun quoteTableName(name: String): String =
        if (name.length >= 2 && name.startsWith("\"") && name.endsWith("\"")) name else quoteIdentifier(name)

    private fun sanitizeFactor(raw: Double): Double =
        if (raw.isFinite() && raw > 0.0) {
            raw.coerceIn(FootPodCalibrator.MIN_CALIBRATION_FACTOR, FootPodCalibrator.MAX_CALIBRATION_FACTOR)
        } else {
            1.0
        }
}
