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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.database

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.odometry.ExtendedRtsOdometrySmoother
import com.atrainingtracker.banalservice.odometry.PostWorkoutWheelCircumferenceEstimator
import com.atrainingtracker.banalservice.odometry.RawOdometrySample
import com.atrainingtracker.banalservice.odometry.SmoothedAltitudeSlopePoint
import com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.tpms.ItpmsCalibrationCarryOverStore
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.ItpmsSessionCoordinator
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Post-workout GNSS-only ERTS wheel circumference calibrator (`REQ-SEN-049.2`, `.3`, `ATT-10762`).
 *
 * Mirrors [FootPodPostWorkoutCalibrator] for cycling wheel sensors: runs one shared in-memory
 * **GNSS-only** [ExtendedRtsOdometrySmoother.smoothSamples] pass (`wheelSpeedMps = null`, zero DB
 * writes, zero circularity), persists `SOURCE_POST_WORKOUT_ERTS` rows into
 * `Equipment.db.WheelCircumferenceHistory` with tail-trim & cross-bike live dedup, and initializes
 * pending `Devices4.baselineCircumference` strictly when `isBaselineEligible` holds — never
 * overwriting nominal `Devices4.calibrationFactor` (`REQ-SEN-033`).
 */
object WheelCircumferencePostWorkoutCalibrator {
    private const val TAG = "WheelCircPostWorkoutCal"
    internal const val MIN_RAW_GNSS_ROWS = 30
    internal const val LIVE_PERSIST_DEDUP_WINDOW_MS = 120_000L
    private const val MILLIS_PER_SECOND = 1_000L
    private const val MILLIMETERS_PER_METER = 1_000.0
    private const val PERCENT_SCALE = 100.0

    private data class WorkoutWindow(
        val workoutId: Long, val verifiedBikeId: Long?, val startMs: Long,
        val endMs: Long, val effectiveEndMs: Long, val liveDedupUpperMs: Long
    )

    /** Fault-isolated entrypoint invoked by [ErtsPostWorkoutRecomputer] post-commit (`REQ-SEN-049.2`). */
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
            safeLog(true, "Post-workout wheel calibration failed workout=%d: %s", workoutId, t.message ?: "")
        }
    }

    private data class CalibratorContext(
        val appContext: Context, val devicesDb: DevicesDatabaseManager, val equipmentRepo: EquipmentRepository,
        val window: WorkoutWindow, val samplesDb: SQLiteDatabase, val tableName: String,
        val rawRows: List<ErtsPostWorkoutRecomputer.RawSampleRow>, val gnssOnlyOdometry: List<SmoothedOdometryPoint>,
        val smoothedAltitude: List<SmoothedAltitudeSlopePoint>?, val pauseMask: BooleanArray
    )

    private data class ResolvedBikeTarget(
        val bikeId: Long, val position: WheelPosition, val history: List<WheelCircumferenceRecord>
    )

    /** Runs post-workout GNSS-only ERTS calibration for qualifying wheel devices in [workoutId]. */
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
        if (!hasValidInputs(workoutId, rawRows, smoothedOdometry)) return 0
        val appContext = context.applicationContext ?: context
        val summariesDb = WorkoutSummariesDatabaseManager.getInstance(appContext)
        if (!isOutdoorGnssWorkout(workoutId, summariesDb, rawRows)) return 0
        val devicesDb = DevicesDatabaseManager.getInstance(appContext)
        val candidateDevices = resolveActiveWheelDeviceIds(appContext, devicesDb, workoutId)
        if (candidateDevices.isEmpty()) return 0

        val gnssOnlyOdometry = ExtendedRtsOdometrySmoother.smoothSamples(buildGnssOnlySamples(rawRows))
        if (gnssOnlyOdometry.size != rawRows.size) {
            safeLog(false, "Skip workout=%d reason=gnss_only_erts_unavailable", workoutId)
            return 0
        }
        val equipmentRepo = EquipmentRepository.getInstance(appContext)
        val ctx = CalibratorContext(
            appContext, devicesDb, equipmentRepo, buildWorkoutWindow(workoutId, rawRows, summariesDb, equipmentRepo),
            samplesDb, tableName, rawRows, gnssOnlyOdometry, smoothedAltitude, pauseMask
        )
        var persistedCount = 0
        for (deviceId in candidateDevices) {
            try {
                if (calibrateSingleDevice(ctx, deviceId)) persistedCount++
            } catch (t: Throwable) {
                t.rethrowIfCancellation()
                safeLog(true, "Wheel calibration failed workout=%d device=%d: %s", workoutId, deviceId, t.message ?: "")
            }
        }
        return persistedCount
    }

    private fun hasValidInputs(
        workoutId: Long, rawRows: List<ErtsPostWorkoutRecomputer.RawSampleRow>, odom: List<SmoothedOdometryPoint>?
    ): Boolean {
        if (workoutId <= 0L || odom == null) return false
        return rawRows.size >= MIN_RAW_GNSS_ROWS && odom.size == rawRows.size
    }

    private fun isOutdoorGnssWorkout(
        workoutId: Long, summariesDb: WorkoutSummariesDatabaseManager,
        rawRows: List<ErtsPostWorkoutRecomputer.RawSampleRow>
    ): Boolean {
        val isTrainer = summariesDb.getInt(workoutId, WorkoutSummaries.TRAINER) == 1
        val validRawGnss = if (isTrainer) 0 else rawRows.count {
            ExtendedRtsOdometrySmoother.hasValidGnssFix(it.latitude, it.longitude)
        }
        val ok = !isTrainer && validRawGnss >= MIN_RAW_GNSS_ROWS
        if (isTrainer) safeLog(false, "Skip workout=%d reason=trainer_indoor", workoutId)
        else if (!ok) safeLog(false, "Skip workout=%d reason=insufficient_raw_gnss count=%d", workoutId, validRawGnss)
        return ok
    }

    private fun resolveActiveWheelDeviceIds(
        appContext: Context, devicesDb: DevicesDatabaseManager, workoutId: Long
    ): List<Long> = ActiveDevicesDbHelper.getInstance(appContext).getDatabaseIdsOfActiveDevices(workoutId).distinct()
        .filter { id -> id > 0L && MySensorManager.isWheelDevice(devicesDb.getDeviceType(id)) }

    private fun buildWorkoutWindow(
        workoutId: Long,
        rawRows: List<ErtsPostWorkoutRecomputer.RawSampleRow>,
        summariesDb: WorkoutSummariesDatabaseManager,
        equipmentRepo: EquipmentRepository
    ): WorkoutWindow {
        val verifiedBikeId = summariesDb.getLong(workoutId, WorkoutSummaries.EQUIPMENT_ID)
            ?.takeIf { it > 0L && equipmentRepo.isBikeEquipment(it) }
        val startMs = rawRows.first().timestampMs
        val endMs = rawRows.last().timestampMs
        val timeTotalSec = summariesDb.getInt(workoutId, WorkoutSummaries.TIME_TOTAL_s)
            ?.toLong()?.takeIf { it > 0L } ?: 0L
        val effectiveEndMs = maxOf(endMs, startMs + timeTotalSec * MILLIS_PER_SECOND)
        return WorkoutWindow(
            workoutId, verifiedBikeId, startMs, endMs, effectiveEndMs, effectiveEndMs + LIVE_PERSIST_DEDUP_WINDOW_MS
        )
    }

    private fun buildGnssOnlySamples(rawRows: List<ErtsPostWorkoutRecomputer.RawSampleRow>): List<RawOdometrySample> =
        rawRows.map { row ->
            RawOdometrySample(
                timestampMs = row.timestampMs, latitude = row.latitude, longitude = row.longitude,
                speedMps = row.speedMps, bearingDeg = row.bearingDeg, accuracyMeters = row.accuracyM,
                worldYawRateRadPerSec = row.yawRateRadPerSec, wheelSpeedMps = null,
                carriageMode = row.effectiveCarriageMode, isPauseGap = row.isPauseGap,
                wheelStoppedConfirmed = false, footPodSpeedMps = null, footPodStoppedConfirmed = false
            )
        }

    @Suppress("ReturnCount")
    private fun calibrateSingleDevice(ctx: CalibratorContext, deviceId: Long): Boolean {
        val nominalCal = ctx.devicesDb.getCalibrationFactor(deviceId)
        val validNominal = nominalCal.isFinite() &&
            nominalCal in PostWorkoutWheelCircumferenceEstimator.MIN_VALID_CIRCUMFERENCE_METERS..
            PostWorkoutWheelCircumferenceEstimator.MAX_VALID_CIRCUMFERENCE_METERS
        if (!validNominal) return false
        val deviceName = ctx.devicesDb.getDeviceName(deviceId)?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val target = resolveNonDuplicateBikeTarget(ctx, deviceId) ?: return false
        val wheelDistances = readDeviceAttributedWheelDistanceSeries(
            ctx.samplesDb, ctx.tableName, deviceName, ctx.rawRows.size
        ) ?: return false
        val samples = buildEstimatorSamples(ctx, wheelDistances)
        val result = PostWorkoutWheelCircumferenceEstimator.estimate(samples, nominalCal)
        val estimatedMeters = result.circumferenceMeters
        if (!result.isConverged || estimatedMeters == null) {
            safeLog(
                false, "Non-converged workout=%d device=%d name=%s blocks=%d distM=%.1f reason=%s",
                ctx.window.workoutId, deviceId, deviceName, result.blockCount,
                result.totalQualifiedDistanceMeters, result.rejectionReason ?: "unknown"
            )
            return false
        }
        return persistAndSyncBaseline(ctx, deviceId, target, result, estimatedMeters)
    }

    @Suppress("ReturnCount")
    private fun resolveNonDuplicateBikeTarget(ctx: CalibratorContext, deviceId: Long): ResolvedBikeTarget? {
        val uniqueLinkedBikeId = ctx.equipmentRepo.resolveUniqueActiveBikeIdForDevice(deviceId)
        val targetBikeId = ctx.window.verifiedBikeId ?: uniqueLinkedBikeId ?: return null
        val assignedPos = ctx.equipmentRepo.getWheelPosition(targetBikeId, deviceId) ?: return null
        val targetHistory = ctx.equipmentRepo.getCircumferenceHistory(targetBikeId)
        if (hasDuplicateRecord(targetHistory, assignedPos, ctx.window)) return null
        if (hasCrossBikeLiveDuplicate(ctx, deviceId, targetBikeId, uniqueLinkedBikeId)) return null
        return ResolvedBikeTarget(targetBikeId, assignedPos, targetHistory)
    }

    private fun hasCrossBikeLiveDuplicate(
        ctx: CalibratorContext, deviceId: Long, targetBikeId: Long, uniqueLinkedBikeId: Long?
    ): Boolean = uniqueLinkedBikeId != null && uniqueLinkedBikeId != targetBikeId &&
        ctx.equipmentRepo.getWheelPosition(uniqueLinkedBikeId, deviceId)?.let { linkedPos ->
            hasLiveRecordInWindow(ctx.equipmentRepo.getCircumferenceHistory(uniqueLinkedBikeId), linkedPos, ctx.window)
        } == true

    private fun buildEstimatorSamples(
        ctx: CalibratorContext,
        wheelDistances: List<Double?>
    ): List<PostWorkoutWheelCircumferenceEstimator.Sample> = List(ctx.rawRows.size) { i ->
        val row = ctx.rawRows[i]; val odom = ctx.gnssOnlyOdometry[i]
        PostWorkoutWheelCircumferenceEstimator.Sample(
            timestampMs = odom.timestampMs, smoothedLat = odom.latitude, smoothedLon = odom.longitude,
            smoothedAltitudeM = ctx.smoothedAltitude?.getOrNull(i)?.altitudeM, smoothedBearingDeg = odom.bearingDeg,
            rawAccuracyM = row.accuracyM,
            hasValidRawGnssFix = ExtendedRtsOdometrySmoother.hasValidGnssFix(row.latitude, row.longitude),
            isPauseBoundary = i > 0 && i < ctx.pauseMask.size && ctx.pauseMask[i],
            cumulativeWheelDistanceM = wheelDistances[i]
        )
    }

    private fun persistAndSyncBaseline(
        ctx: CalibratorContext,
        deviceId: Long,
        target: ResolvedBikeTarget,
        result: PostWorkoutWheelCircumferenceEstimator.CalibrationResult,
        estimatedMeters: Double
    ): Boolean {
        val circMm = (estimatedMeters * MILLIMETERS_PER_METER).roundToInt()
        val rowId = ctx.equipmentRepo.addCircumferenceHistory(
            target.bikeId, maxOf(ctx.window.endMs, 1L), target.position, circMm,
            WheelCircumferenceRecord.SOURCE_POST_WORKOUT_ERTS
        )
        if (rowId <= 0L) return false
        val isStale = target.history.any { rec ->
            rec.wheelPosition == target.position && rec.timestampMs > ctx.window.liveDedupUpperMs
        }
        val baselineInit = !isStale && maybeInitPendingBaseline(ctx, deviceId, result, estimatedMeters)
        if (!isStale) {
            ItpmsCalibrationCarryOverStore.clearIfNotNewerThan(
                ctx.appContext, deviceId, target.bikeId, ctx.window.liveDedupUpperMs
            )
        }
        safeLog(
            false,
            "Persisted POST_WORKOUT_ERTS workout=%d device=%d bike=%d pos=%s circMm=%d blocks=%d distM=%.1f " +
                "r95=%.3f%% baselineInit=%s stale=%s",
            ctx.window.workoutId, deviceId, target.bikeId, target.position.name, circMm, result.blockCount,
            result.totalQualifiedDistanceMeters, result.relativeHalfWidth * PERCENT_SCALE,
            baselineInit.toString(), isStale.toString()
        )
        return true
    }

    private fun maybeInitPendingBaseline(
        ctx: CalibratorContext, deviceId: Long,
        result: PostWorkoutWheelCircumferenceEstimator.CalibrationResult, estimatedMeters: Double
    ): Boolean {
        val rawBaseline = if (result.isBaselineEligible) ctx.devicesDb.getBaselineCircumference(deviceId) else 1.0
        val shouldInit = result.isBaselineEligible && (!rawBaseline.isFinite() || rawBaseline <= 0.0)
        if (shouldInit) {
            ctx.devicesDb.setBaselineCircumference(deviceId, estimatedMeters)
            ItpmsSessionCoordinator.notifyBaselineCircumferenceLearned(deviceId, estimatedMeters)
        }
        return shouldInit
    }

    private fun hasDuplicateRecord(
        history: List<WheelCircumferenceRecord>,
        position: WheelPosition,
        window: WorkoutWindow
    ): Boolean = history.any { rec ->
        rec.wheelPosition == position && (
            (rec.source == WheelCircumferenceRecord.SOURCE_POST_WORKOUT_ERTS &&
                rec.timestampMs in window.startMs..window.effectiveEndMs) ||
                (rec.source == WheelCircumferenceRecord.SOURCE_GNSS_AUTO &&
                    rec.timestampMs in window.startMs..window.liveDedupUpperMs)
            )
    }

    private fun hasLiveRecordInWindow(
        history: List<WheelCircumferenceRecord>,
        position: WheelPosition,
        window: WorkoutWindow
    ): Boolean = history.any { rec ->
        rec.wheelPosition == position &&
            rec.source == WheelCircumferenceRecord.SOURCE_GNSS_AUTO &&
            rec.timestampMs in window.startMs..window.liveDedupUpperMs
    }

    /** Reads strictly device-attributed `DISTANCE_m (<deviceName>)` from [tableName] (`REQ-SEN-049.2`). */
    @Suppress("ReturnCount")
    internal fun readDeviceAttributedWheelDistanceSeries(
        samplesDb: SQLiteDatabase,
        tableName: String,
        deviceName: String,
        expectedRows: Int
    ): List<Double?>? {
        val quotedTable = quoteTableName(tableName)
        val distCol = findMatchingColumnName(samplesDb, quotedTable, "${SensorType.DISTANCE_m.name} ($deviceName)")
            ?: return null
        val distances = ArrayList<Double?>(expectedRows)
        var hasAnyFinite = false
        samplesDb.query(
            quotedTable, arrayOf(WorkoutSamplesDbHelper.C_ID, quoteIdentifier(distCol)),
            null, null, null, null, "${WorkoutSamplesDbHelper.C_ID} ASC"
        ).use { cursor ->
            val distIdx = cursor.getColumnIndex(distCol)
            while (cursor.moveToNext()) {
                val value = readFiniteDouble(cursor, distIdx)
                if (value != null) hasAnyFinite = true
                distances.add(value)
            }
        }
        return if (hasAnyFinite && distances.size == expectedRows) distances else null
    }

    private fun findMatchingColumnName(samplesDb: SQLiteDatabase, quotedTable: String, targetCol: String): String? {
        var matched: String? = null
        samplesDb.rawQuery("PRAGMA table_info($quotedTable)", null).use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            while (nameIdx >= 0 && matched == null && cursor.moveToNext()) {
                val col = cursor.getString(nameIdx)
                if (col != null && col.equals(targetCol, ignoreCase = true)) matched = col
            }
        }
        return matched
    }

    private fun readFiniteDouble(cursor: Cursor, index: Int): Double? =
        if (index >= 0 && !cursor.isNull(index)) cursor.getDouble(index).takeIf { it.isFinite() } else null

    private fun quoteIdentifier(name: String): String = "\"${name.replace("\"", "\"\"")}\""

    private fun quoteTableName(name: String): String =
        if (name.length >= 2 && name.startsWith("\"") && name.endsWith("\"")) name else quoteIdentifier(name)

    private fun safeLog(isWarn: Boolean, fmt: String, vararg args: Any) {
        runCatching {
            val msg = String.format(Locale.US, fmt, *args)
            if (isWarn) Log.w(TAG, msg) else Log.i(TAG, msg)
        }
    }
}
