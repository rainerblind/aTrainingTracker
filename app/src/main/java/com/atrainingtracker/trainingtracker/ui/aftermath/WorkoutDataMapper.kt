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

package com.atrainingtracker.trainingtracker.ui.aftermath

import android.content.Context
import android.database.Cursor
import android.location.Location
import android.util.Log
import com.atrainingtracker.R
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.PolyUtil
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.sensor.SensorSubCategory
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.MyHelper
import com.atrainingtracker.trainingtracker.database.CardioPowerDynamicsRecord
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutAutoNamingHelper
import com.atrainingtracker.trainingtracker.database.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.database.WorkoutSource
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.physiology.PowerOutlierState
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
import com.atrainingtracker.trainingtracker.ui.components.workoutextrema.ExtremaDataRow
import com.atrainingtracker.trainingtracker.util.NumericalEncodingUtils
import java.text.ParseException
import java.text.SimpleDateFormat
import java.time.LocalDateTime
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * A class to map database Cursors to UI-specific data classes like WorkoutData.
 * This lives in the UI package because WorkoutData is a UI model.
 * It depends on specific data providers to build the complex WorkoutData object.
 */
class WorkoutDataMapper(
    private val context: Context,
    private val workoutSummariesDatabaseManager: WorkoutSummariesDatabaseManager,
    private val sportTypeDatabaseManager: SportTypeDatabaseManager,
    private val equipmentDbHelper: EquipmentDbHelper,
    private val stravaUploadDbHelper: StravaUploadDbHelper,
    private val knownLocationsDatabaseManager: KnownLocationsDatabaseManager? = null,
    private val knownLocationsRepository: KnownLocationsRepository? = null,
    private val batchMetadataLoader: com.atrainingtracker.trainingtracker.repositories.BatchMetadataLoader? = null
) {

    private val effectiveBatchMetadataLoader: com.atrainingtracker.trainingtracker.repositories.BatchMetadataLoader by lazy {
        batchMetadataLoader ?: com.atrainingtracker.trainingtracker.repositories.BatchMetadataLoader(
            context = context,
            summariesManagerProvider = { workoutSummariesDatabaseManager },
            sportTypeDbProvider = { sportTypeDatabaseManager },
            equipmentDbProvider = { equipmentDbHelper },
            stravaUploadDbProvider = { stravaUploadDbHelper },
            knownLocationsDbProvider = { knownLocationsDatabaseManager },
            knownLocationsRepoProvider = { knownLocationsRepository }
        )
    }

    // Define all sensors to check
    val sensorsToCheck = SensorType.CORE_METRICS +
        SensorType.values().filter { it.subCategory == SensorSubCategory.RUNNING_DYNAMICS }

    /**
     * Creates a WorkoutData object from the current position of a cursor.
     * Delegates to [readCursorSnapshot] + [fromSnapshot] with a fully populated single-workout
     * [BatchMetadata] and `reconcile = true` (`REQ-DAT-045.4`, `Rule 20`).
     *
     * @param cursor The cursor, already positioned at the desired row.
     * @return A new WorkoutData object.
     */
    fun fromCursor(cursor: Cursor): WorkoutData {
        val snapshot = readCursorSnapshot(cursor)
        val singleBatch = effectiveBatchMetadataLoader.loadForSingleWorkout(snapshot)
        return fromSnapshot(snapshot, singleBatch, reconcile = true)
    }

    /**
     * Resolves minimum $W'_{\text{bal}}$ (`kJ`), percentage of $W'$, and the $< 10\%$ empty-tank warning (`REQ-UI-399.3`, `REQ-TRK-038.5`).
     * Strictly gated on presence of recorded power telemetry (`hasPowerData`) to hide the row on non-power workouts (Rule 52).
     */
    internal fun resolveWPrimeBalSummary(
        rawMinWPrimeBalKj: Double?,
        effectiveWPrimeKj: Double = com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper.getEffectiveWPrimeKj(context).toDouble(),
        hasPowerData: Boolean = false
    ): Triple<Double?, Double?, Boolean> {
        if (!hasPowerData) return Triple(null, null, false)
        val validMinKj = rawMinWPrimeBalKj?.takeIf { !it.isNaN() && !it.isInfinite() && it >= 0.0 && it < Double.MAX_VALUE }
            ?: return Triple(null, null, false)
        val pct = if (effectiveWPrimeKj > 0.0) {
            com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator.calculateWPrimeBalancePct(
                wPrimeBal = validMinKj,
                wPrimeTotal = effectiveWPrimeKj
            )
        } else null
        val isEmptyTank = pct != null && pct < com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator.EMPTY_TANK_WARNING_THRESHOLD_PCT
        return Triple(validMinKj, pct, isEmptyTank)
    }

    /**
     * Resolved Efficiency Factor ($\text{EF}$) and Aerobic Decoupling ($\text{Pw:Hr }\%$ or $\text{Pa:Hr }\%$) summary (`REQ-UI-400.3`).
     */
    internal data class AerobicEfficiencySummary(
        val efficiencyFactor: Double?,
        val aerobicDecouplingPct: Double?,
        val isPowerBasedEfficiency: Boolean,
        val isAerobicDecouplingHighDrift: Boolean
    )

    /**
     * Resolves Efficiency Factor ($\text{EF}$) and Aerobic Decoupling ($\text{Pw:Hr }\%$ or $\text{Pa:Hr }\%$)
     * from persisted extrema records, with an on-the-fly fallback for Efficiency Factor when average HR
     * and average Power / Speed exist (`REQ-UI-400.3`, Rule 20).
     */
    internal fun resolveAerobicEfficiencySummary(
        powerEf: Double?,
        powerDecouplingPct: Double?,
        speedEf: Double?,
        speedDecouplingPct: Double?,
        avgHrBpm: Double?,
        avgPowerWatts: Double?,
        avgSpeedMps: Double?,
        bSportType: BSportType
    ): AerobicEfficiencySummary {
        fun cleanPositive(v: Double?): Double? = v?.takeIf { it.isFinite() && it > 0.0 && it < Double.MAX_VALUE }
        fun cleanFinite(v: Double?): Double? = v?.takeIf { it.isFinite() && it > -1000.0 && it < 1000.0 }

        val validPowerEf = cleanPositive(powerEf)
        val validPowerDec = cleanFinite(powerDecouplingPct)
        val validSpeedEf = cleanPositive(speedEf)
        val validSpeedDec = cleanFinite(speedDecouplingPct)
        val validHr = cleanPositive(avgHrBpm)
        val validPowerAvg = cleanPositive(avgPowerWatts)
        val validSpeedAvg = cleanPositive(avgSpeedMps)

        val ef: Double?
        val dec: Double?
        val isPower: Boolean

        if (validPowerEf != null || validPowerDec != null) {
            ef = validPowerEf ?: if (validPowerAvg != null && validHr != null) {
                com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator.calculateEfficiencyFactorPower(validPowerAvg, validHr)
            } else null
            dec = validPowerDec
            isPower = true
        } else if (validSpeedEf != null || validSpeedDec != null) {
            ef = validSpeedEf ?: if (validSpeedAvg != null && validHr != null) {
                com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator.calculateEfficiencyFactorSpeed(validSpeedAvg, validHr)
            } else null
            dec = validSpeedDec
            isPower = false
        } else if (validHr != null) {
            if (validPowerAvg != null && (bSportType != BSportType.RUN || validSpeedAvg == null)) {
                ef = com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator.calculateEfficiencyFactorPower(validPowerAvg, validHr)
                dec = null
                isPower = true
            } else if (validSpeedAvg != null) {
                ef = com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator.calculateEfficiencyFactorSpeed(validSpeedAvg, validHr)
                dec = null
                isPower = false
            } else {
                ef = null
                dec = null
                isPower = bSportType != BSportType.RUN
            }
        } else {
            ef = null
            dec = null
            isPower = bSportType != BSportType.RUN
        }

        val isHighDrift = dec != null && dec >= com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator.AEROBIC_DECOUPLING_DRIFT_THRESHOLD_PCT
        return AerobicEfficiencySummary(
            efficiencyFactor = ef,
            aerobicDecouplingPct = dec,
            isPowerBasedEfficiency = isPower,
            isAerobicDecouplingHighDrift = isHighDrift
        )
    }

    /**
     * Resolved session-level power training metrics (`REQ-UI-402.1`, Rule 20).
     */
    internal data class PowerTrainingSummary(
        val normalizedPowerWatts: Double? = null,
        val intensityFactor: Double? = null,
        val tss: Double? = null,
        val workKj: Double? = null,
        val avgPowerToWeight: Double? = null,
        val maxPowerToWeight: Double? = null,
        val variabilityIndex: Double? = null
    )

    /**
     * Resolves session-level power training metrics (`NP`, `IF`, `TSS`, `Work kJ`, `W/kg`, `VI`)
     * prioritizing `ExtremaType.END` over `ExtremaType.AVG`/`MAX` for cumulative session metrics
     * and providing an on-the-fly fallback when `POWER` extrema and athlete thresholds exist (`REQ-UI-402.1`, Rule 20).
     */
    internal fun resolvePowerTrainingSummary(
        npEnd: Double?,
        npAvg: Double?,
        ifEnd: Double?,
        ifAvg: Double?,
        tssEnd: Double?,
        tssAvg: Double?,
        tssMax: Double?,
        workEnd: Double?,
        workAvg: Double?,
        workMax: Double?,
        ptwAvg: Double?,
        ptwMax: Double?,
        avgPowerWatts: Double?,
        maxPowerWatts: Double?,
        activeTimeSec: Long,
        startTimeS: Long,
        effectiveFtpWatts: Double = try {
            com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper.resolveEffectiveFtpAt(
                context,
                startTimeS * 1000L
            )?.toDouble() ?: 0.0
        } catch (_: Throwable) {
            0.0
        },
        effectiveWeightKg: Double = try {
            com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper.resolveEffectiveWeightKgAt(
                context,
                startTimeS * 1000L
            )?.toDouble() ?: 0.0
        } catch (_: Throwable) {
            0.0
        }
    ): PowerTrainingSummary {
        fun cleanPositive(v: Double?): Double? = v?.takeIf { it.isFinite() && it > 0.0 && it < Double.MAX_VALUE }

        val validNp = cleanPositive(npEnd) ?: cleanPositive(npAvg)
        val validAvgPower = cleanPositive(avgPowerWatts)
        val validMaxPower = cleanPositive(maxPowerWatts)
        val validIf = cleanPositive(ifEnd) ?: cleanPositive(ifAvg)
        val validTss = cleanPositive(tssEnd) ?: cleanPositive(tssMax) ?: cleanPositive(tssAvg)
        val validWorkKj = cleanPositive(workEnd) ?: cleanPositive(workMax) ?: cleanPositive(workAvg)
        val validAvgPtw = cleanPositive(ptwAvg)
        val validMaxPtw = cleanPositive(ptwMax)

        // If no power telemetry or power extrema exist at all, return empty nulls.
        if (validNp == null && validAvgPower == null && validMaxPower == null &&
            validIf == null && validTss == null && validWorkKj == null &&
            validAvgPtw == null && validMaxPtw == null
        ) {
            return PowerTrainingSummary()
        }

        val effectiveNp = validNp ?: validAvgPower
        val resolvedVi = if (validNp != null && validAvgPower != null) {
            com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator.calculateVariabilityIndex(
                validNp,
                validAvgPower
            )
        } else {
            null
        }
        val resolvedIf = validIf ?: if (effectiveNp != null && effectiveFtpWatts > 0.0) {
            com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator.calculateIntensityFactor(
                effectiveNp,
                effectiveFtpWatts
            )
        } else {
            null
        }
        val resolvedTss = validTss ?: if (effectiveNp != null && resolvedIf != null && activeTimeSec > 0L && effectiveFtpWatts > 0.0) {
            com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator.calculateTss(
                activeTimeSec.toDouble(),
                effectiveNp,
                resolvedIf,
                effectiveFtpWatts
            )
        } else {
            null
        }
        val resolvedWorkKj = validWorkKj ?: if (validAvgPower != null && activeTimeSec > 0L) {
            (validAvgPower * activeTimeSec.toDouble()) / 1000.0
        } else {
            null
        }
        val resolvedAvgPtw = validAvgPtw ?: if (validAvgPower != null && effectiveWeightKg > 0.0) {
            com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator.calculatePowerToWeight(
                validAvgPower,
                effectiveWeightKg
            )
        } else {
            null
        }
        val resolvedMaxPtw = validMaxPtw ?: if (validMaxPower != null && effectiveWeightKg > 0.0) {
            com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator.calculatePowerToWeight(
                validMaxPower,
                effectiveWeightKg
            )
        } else {
            null
        }

        return PowerTrainingSummary(
            normalizedPowerWatts = validNp ?: validAvgPower,
            intensityFactor = resolvedIf,
            tss = resolvedTss,
            workKj = resolvedWorkKj,
            avgPowerToWeight = resolvedAvgPtw,
            maxPowerToWeight = resolvedMaxPtw,
            variabilityIndex = resolvedVi
        )
    }

    /**
     * Resolves post-workout cycling rearview radar traffic summary analytics (REQ-RAD-005 / ATT-5088).
     */
    internal fun resolveRadarTrafficSummary(
        totalVehiclesVal: Double?,
        maxApproachSpeedVal: Double?,
        maxVehicleSpeedVal: Double?,
        highThreatPassVal: Double?,
        totalDistanceM: Double,
        activeTimeSec: Long,
        riderMaxSpeedMps: Double? = null,
        minPassingDistanceVal: Double? = null,
        closePassCountVal: Int = 0,
        heavyVehicleCountVal: Double? = null
    ): RadarTrafficSummary? {
        val totalVehicles = totalVehiclesVal?.toInt() ?: return null
        if (totalVehicles <= 0) return null

        val distanceKm = totalDistanceM / 1000.0
        val vehiclesPerKm = if (distanceKm > 0.0) totalVehicles / distanceKm else 0.0
        val durationHours = activeTimeSec / 3600.0
        val vehiclesPerHour = if (durationHours > 0.0) totalVehicles / durationHours else 0.0

        val maxApproachSpeed = maxApproachSpeedVal?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        val maxVehicleSpeed = if (maxVehicleSpeedVal != null && maxVehicleSpeedVal > 0.0) {
            maxVehicleSpeedVal
        } else if (riderMaxSpeedMps != null && riderMaxSpeedMps > 0.0 && maxApproachSpeed > 0.0) {
            riderMaxSpeedMps + maxApproachSpeed
        } else {
            maxApproachSpeed
        }
        val highThreatCount = highThreatPassVal?.toInt()?.coerceAtLeast(0) ?: 0
        val minPassingDist = minPassingDistanceVal?.takeIf { it.isFinite() && it >= 0.0 }
        val heavyCount = heavyVehicleCountVal?.toInt()?.coerceAtLeast(0) ?: 0

        return RadarTrafficSummary(
            totalVehicles = totalVehicles,
            vehiclesPerKm = vehiclesPerKm,
            vehiclesPerHour = vehiclesPerHour,
            maxApproachSpeedMps = maxApproachSpeed,
            maxVehicleSpeedMps = maxVehicleSpeed,
            highThreatPassCount = highThreatCount,
            closePassCount = closePassCountVal,
            minPassingDistanceM = minPassingDist,
            heavyVehicleCount = heavyCount
        )
    }

    /**
     * DTO for batch-loaded metadata (ATT-359).
     */
    data class SportTypeInfo(
        val bSportType: BSportType,
        val sportName: String,
        val stravaSportName: String?
    )

    data class AthleteMetricsInfo(
        val effectiveFtpWatts: Double,
        val effectiveWeightKg: Double
    )

    data class BatchMetadata(
        val extrema: Map<Long, List<WorkoutSummariesDatabaseManager.ExtremaRecord>>,
        val stravaData: Map<String, String>,
        val clusterNames: Map<Long, String> = emptyMap(),
        val laps: Map<Long, List<LapData>> = emptyMap(),
        val sportTypes: Map<Long, SportTypeInfo> = emptyMap(),
        val equipmentNames: Map<Long, String> = emptyMap(),
        val locationNames: Map<LatLng, String> = emptyMap(),
        val athleteMetrics: Map<Long, AthleteMetricsInfo> = emptyMap(),
        val cardioPowerDynamics: Map<Long, CardioPowerDynamicsRecord> = emptyMap(),
        val hasEquipmentNames: Boolean = false,
        val hasLocationNames: Boolean = false,
        val hasCardioPowerDynamics: Boolean = false
    )

    /**
     * In-memory snapshot of primitive columns from a SQLite cursor row (ATT-2309 / REQ-STB-013).
     * Decouples raw cursor extraction from batch metadata enrichment, enabling single-pass streaming.
     */
    data class RawCursorSnapshot(
        val workoutId: Long,
        val sportId: Long,
        val equipmentId: Long,
        val formattedDate: String,
        val formattedTime: String,
        val startTimeS: Long,
        val localDateTime: LocalDateTime,
        val fileBaseName: String?,
        val totalDistance: Double,
        val mapPolyline: String,
        val encodedAltitudes: String,
        val encodedDistances: String,
        val workoutName: String,
        val clusterId: Long,
        val finished: Boolean,
        val commute: Boolean,
        val trainer: Boolean,
        val race: Boolean, val epic: Boolean = false, val excludeFromPrs: Boolean = false,
        val powerOutlierState: PowerOutlierState = PowerOutlierState.NONE,
        val source: WorkoutSource = WorkoutSource.TRACKED,
        val uploadToStrava: Int,
        val minLat: Double?,
        val minLng: Double?,
        val maxLat: Double?,
        val maxLng: Double?,
        val activeTimeSec: Long,
        val totalTimeSec: Long,
        val avgSpeedMps: Double,
        val ascentMeters: Long,
        val descentMeters: Long,
        val description: String?,
        val goal: String?,
        val method: String?,
        val calories: Int? = null,
        val recordingErrors: String? = null,
        val rpe: Int? = null,
        val feel: Int? = null,
        val polarSyncPending: Boolean = false,
        val polarDeviceId: String? = null,
        val polarExerciseId: String? = null,
        val polarExpectedStartMs: Long = 0L,
        val polarExpectedEndMs: Long = 0L
    )

    /**
     * Reads primitive column values from the active cursor row into an in-memory snapshot (ATT-2309).
     * Does not execute any auxiliary database queries or seek the cursor.
     */
    fun readCursorSnapshot(cursor: Cursor): RawCursorSnapshot {
        val workoutId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.C_ID))
        val sportId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.SPORT_ID))
        val equipmentId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.EQUIPMENT_ID))
        val dateTimeResult = formatDateTime(cursor)
        val fileBaseName = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.FILE_BASE_NAME))
        val totalDistance = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.DISTANCE_TOTAL_m))
        val mapPolyline = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.MAP_POLYLINE)) ?: ""
        val encodedAltitudes = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.ALTITUDE_STREAM)) ?: ""
        val encodedDistances = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.DISTANCE_STREAM)) ?: ""
        val workoutName = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.WORKOUT_NAME)) ?: ""
        val clusterId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.CLUSTER_ID))
        val finished = cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutSummaries.FINISHED)) == 1
        val commute = cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutSummaries.COMMUTE)) == 1
        val trainer = cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutSummaries.TRAINER)) == 1
        val race = cursor.getColumnIndex(WorkoutSummaries.RACE).takeIf { it >= 0 }?.let { cursor.getInt(it) == 1 } ?: false
        val epic = cursor.getColumnIndex(WorkoutSummaries.EPIC).takeIf { it >= 0 }?.let {
            !cursor.isNull(it) && cursor.getInt(it) == 1
        } ?: false
        val excludeFromPrs = readBooleanColumn(cursor, WorkoutSummaries.EXCLUDE_FROM_PRS)
        val powerOutlierState = readPowerOutlierStateColumn(cursor)
        val source = cursor.getColumnIndex(WorkoutSummaries.SOURCE).takeIf { it >= 0 }?.let {
            WorkoutSource.fromString(cursor.getString(it))
        } ?: WorkoutSource.TRACKED
        val uploadToStrava = cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutSummaries.UPLOAD_TO_STRAVA))
        val minLat = if (cursor.isNull(cursor.getColumnIndexOrThrow(WorkoutSummaries.BOUND_MIN_LAT))) null else cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.BOUND_MIN_LAT))
        val minLng = if (cursor.isNull(cursor.getColumnIndexOrThrow(WorkoutSummaries.BOUND_MIN_LNG))) null else cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.BOUND_MIN_LNG))
        val maxLat = if (cursor.isNull(cursor.getColumnIndexOrThrow(WorkoutSummaries.BOUND_MAX_LAT))) null else cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.BOUND_MAX_LAT))
        val maxLng = if (cursor.isNull(cursor.getColumnIndexOrThrow(WorkoutSummaries.BOUND_MAX_LNG))) null else cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.BOUND_MAX_LNG))
        val activeTimeSec = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.TIME_ACTIVE_s))
        val totalTimeSec = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.TIME_TOTAL_s))
        val avgSpeedMps = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.SPEED_AVERAGE_mps))
        val ascentMeters = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.ASCENDING))
        val descentMeters = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.DESCENDING))
        val description = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.DESCRIPTION))
        val goal = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.GOAL))
        val method = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.METHOD))
        val calories = cursor.getColumnIndex(WorkoutSummaries.CALORIES).takeIf { it >= 0 }?.let {
            if (cursor.isNull(it)) null else cursor.getInt(it)
        }
        val recordingErrors = cursor.getColumnIndex(WorkoutSummaries.RECORDING_ERRORS).takeIf { it >= 0 }?.let {
            if (cursor.isNull(it)) null else cursor.getString(it)
        }
        val rpe = cursor.getColumnIndex(WorkoutSummaries.RPE).takeIf { it >= 0 }?.let {
            if (cursor.isNull(it)) null else cursor.getInt(it)
        }
        val feel = cursor.getColumnIndex(WorkoutSummaries.FEEL).takeIf { it >= 0 }?.let {
            if (cursor.isNull(it)) null else cursor.getInt(it)
        }
        val polarSyncPending = cursor.getColumnIndex(WorkoutSummaries.POLAR_SYNC_PENDING).takeIf { it >= 0 }?.let {
            !cursor.isNull(it) && cursor.getInt(it) == 1
        } ?: false
        val polarDeviceId = cursor.getColumnIndex(WorkoutSummaries.POLAR_DEVICE_ID).takeIf { it >= 0 }?.let {
            if (cursor.isNull(it)) null else cursor.getString(it)
        }
        val polarExerciseId = cursor.getColumnIndex(WorkoutSummaries.POLAR_EXERCISE_ID).takeIf { it >= 0 }?.let {
            if (cursor.isNull(it)) null else cursor.getString(it)
        }
        val polarExpectedStartMs = cursor.getColumnIndex(WorkoutSummaries.POLAR_EXPECTED_START_MS).takeIf { it >= 0 }?.let {
            if (cursor.isNull(it)) 0L else cursor.getLong(it)
        } ?: 0L
        val polarExpectedEndMs = cursor.getColumnIndex(WorkoutSummaries.POLAR_EXPECTED_END_MS).takeIf { it >= 0 }?.let {
            if (cursor.isNull(it)) 0L else cursor.getLong(it)
        } ?: 0L

        return RawCursorSnapshot(
            workoutId = workoutId,
            sportId = sportId,
            equipmentId = equipmentId,
            formattedDate = dateTimeResult.date,
            formattedTime = dateTimeResult.time,
            startTimeS = dateTimeResult.timestampS,
            localDateTime = dateTimeResult.localDateTime,
            fileBaseName = fileBaseName,
            totalDistance = totalDistance,
            mapPolyline = mapPolyline,
            encodedAltitudes = encodedAltitudes,
            encodedDistances = encodedDistances,
            workoutName = workoutName,
            clusterId = clusterId,
            finished = finished,
            commute = commute,
            trainer = trainer,
            race = race, epic = epic, excludeFromPrs = excludeFromPrs, powerOutlierState = powerOutlierState,
            source = source,
            uploadToStrava = uploadToStrava,
            minLat = minLat,
            minLng = minLng,
            maxLat = maxLat,
            maxLng = maxLng,
            activeTimeSec = activeTimeSec,
            totalTimeSec = totalTimeSec,
            avgSpeedMps = avgSpeedMps,
            ascentMeters = ascentMeters,
            descentMeters = descentMeters,
            description = description,
            goal = goal,
            method = method,
            calories = calories,
            recordingErrors = recordingErrors,
            rpe = rpe,
            feel = feel,
            polarSyncPending = polarSyncPending,
            polarDeviceId = polarDeviceId,
            polarExerciseId = polarExerciseId,
            polarExpectedStartMs = polarExpectedStartMs,
            polarExpectedEndMs = polarExpectedEndMs
        )
    }

    /**
     * Enriches an in-memory [RawCursorSnapshot] with pre-fetched batch metadata (ATT-359, ATT-2309).
     * Eliminates N+1 database queries without requiring cursor seeking.
     */
    fun fromSnapshot(
        snapshot: RawCursorSnapshot,
        batch: BatchMetadata,
        reconcile: Boolean = false
    ): WorkoutData {
        val sportInfo = batch.sportTypes[snapshot.sportId]
        val bSportType = sportInfo?.bSportType ?: sportTypeDatabaseManager.getBSportType(snapshot.sportId)
        val sportName = sportInfo?.sportName ?: sportTypeDatabaseManager.getUIName(snapshot.sportId)
        val equipmentName = if (snapshot.equipmentId > 0) {
            if (batch.hasEquipmentNames) {
                batch.equipmentNames[snapshot.equipmentId]
            } else {
                batch.equipmentNames[snapshot.equipmentId] ?: equipmentDbHelper.getEquipmentNameFromId(snapshot.equipmentId)
            }
        } else null

        val stravaActivityData = if (snapshot.fileBaseName != null) batch.stravaData[snapshot.fileBaseName] else null
        val workoutExtrema = batch.extrema[snapshot.workoutId] ?: emptyList()

        fun getBatchVal(sensor: SensorType, type: ExtremaType) = workoutExtrema.find { it.sensorType == sensor && it.extremaType == type }?.value
        fun getBatchPos(sensor: SensorType, type: ExtremaType) = workoutExtrema.find { it.sensorType == sensor && it.extremaType == type }?.position

        val startLatLng = getBatchPos(SensorType.LATITUDE, ExtremaType.START)
        val endLatLng = getBatchPos(SensorType.LATITUDE, ExtremaType.END)
        val rawMaxDispLatLng = getBatchPos(SensorType.LINE_DISTANCE_m, ExtremaType.MAX)
        val rawMaxDisplacement = getBatchVal(SensorType.LINE_DISTANCE_m, ExtremaType.MAX)

        val resolvedApex = if (reconcile) {
            resolveAuthoritativeApex(snapshot.workoutId, startLatLng, snapshot.mapPolyline, rawMaxDisplacement, rawMaxDispLatLng, endLatLng)
        } else {
            Pair(rawMaxDisplacement, rawMaxDispLatLng)
        }
        val maxDisplacement = resolvedApex.first
        val maxDispLatLng = resolvedApex.second

        val rawMinAltitude = getBatchVal(SensorType.ALTITUDE, ExtremaType.MIN)
        val rawMaxAltitude = getBatchVal(SensorType.ALTITUDE, ExtremaType.MAX)
        val resolvedAltitudeExtrema = if (reconcile) {
            reconcileAltitudeExtrema(snapshot.workoutId, snapshot.encodedAltitudes, rawMinAltitude, rawMaxAltitude)
        } else {
            Pair(rawMinAltitude, rawMaxAltitude)
        }
        val minAltitude = resolvedAltitudeExtrema.first
        val maxAltitude = resolvedAltitudeExtrema.second

        val clusterName = batch.clusterNames[snapshot.clusterId]
        val startLocationName = if (startLatLng != null && (batch.hasLocationNames || batch.locationNames.containsKey(startLatLng))) {
            batch.locationNames[startLatLng]
        } else {
            resolveLocationName(startLatLng)
        }
        val endLocationName = if (endLatLng != null && (batch.hasLocationNames || batch.locationNames.containsKey(endLatLng))) {
            batch.locationNames[endLatLng]
        } else {
            resolveLocationName(endLatLng)
        }

        val avgPowerWattsBatch = getBatchVal(SensorType.POWER, ExtremaType.AVG)
        val maxPowerWattsBatch = getBatchVal(SensorType.POWER, ExtremaType.MAX)
        val hasPowerData = (avgPowerWattsBatch != null && avgPowerWattsBatch > 0.0) || (maxPowerWattsBatch != null && maxPowerWattsBatch > 0.0)

        val rawMinWPrimeBal = getBatchVal(SensorType.W_PRIME_BAL, ExtremaType.MIN)
        val (minWPrimeBalKj, minWPrimeBalPct, isEmptyTankWarning) = resolveWPrimeBalSummary(rawMinWPrimeBal, hasPowerData = hasPowerData)
        val aerobicSummary = resolveAerobicEfficiencySummary(
            powerEf = getBatchVal(SensorType.POWER, ExtremaType.EFFICIENCY_FACTOR),
            powerDecouplingPct = getBatchVal(SensorType.POWER, ExtremaType.AEROBIC_DECOUPLING),
            speedEf = getBatchVal(SensorType.SPEED_mps, ExtremaType.EFFICIENCY_FACTOR),
            speedDecouplingPct = getBatchVal(SensorType.SPEED_mps, ExtremaType.AEROBIC_DECOUPLING),
            avgHrBpm = getBatchVal(SensorType.HR, ExtremaType.AVG),
            avgPowerWatts = avgPowerWattsBatch,
            avgSpeedMps = getBatchVal(SensorType.SPEED_mps, ExtremaType.AVG) ?: snapshot.avgSpeedMps,
            bSportType = bSportType
        )
        val athleteMetric = batch.athleteMetrics[snapshot.workoutId]
        val powerSummary = resolvePowerTrainingSummary(
            npEnd = getBatchVal(SensorType.NORMALIZED_POWER, ExtremaType.END),
            npAvg = getBatchVal(SensorType.NORMALIZED_POWER, ExtremaType.AVG),
            ifEnd = getBatchVal(SensorType.INTENSITY_FACTOR, ExtremaType.END),
            ifAvg = getBatchVal(SensorType.INTENSITY_FACTOR, ExtremaType.AVG),
            tssEnd = getBatchVal(SensorType.TSS, ExtremaType.END),
            tssAvg = getBatchVal(SensorType.TSS, ExtremaType.AVG),
            tssMax = getBatchVal(SensorType.TSS, ExtremaType.MAX),
            workEnd = getBatchVal(SensorType.WORK_KJ, ExtremaType.END),
            workAvg = getBatchVal(SensorType.WORK_KJ, ExtremaType.AVG),
            workMax = getBatchVal(SensorType.WORK_KJ, ExtremaType.MAX),
            ptwAvg = getBatchVal(SensorType.POWER_TO_WEIGHT, ExtremaType.AVG),
            ptwMax = getBatchVal(SensorType.POWER_TO_WEIGHT, ExtremaType.MAX),
            avgPowerWatts = avgPowerWattsBatch,
            maxPowerWatts = maxPowerWattsBatch,
            activeTimeSec = snapshot.activeTimeSec,
            startTimeS = snapshot.startTimeS,
            effectiveFtpWatts = athleteMetric?.effectiveFtpWatts ?: try {
                com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper.resolveEffectiveFtpAt(
                    context,
                    snapshot.startTimeS * 1000L
                )?.toDouble() ?: 0.0
            } catch (_: Throwable) { 0.0 },
            effectiveWeightKg = athleteMetric?.effectiveWeightKg ?: try {
                com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper.resolveEffectiveWeightKgAt(
                    context,
                    snapshot.startTimeS * 1000L
                )?.toDouble() ?: 0.0
            } catch (_: Throwable) { 0.0 }
        )

        return WorkoutData(
            id = snapshot.workoutId,
            finished = snapshot.finished,
            fileBaseName = snapshot.fileBaseName,
            workoutName = snapshot.workoutName,
            sportId = snapshot.sportId,
            sportName = sportName,
            formattedDate = snapshot.formattedDate,
            formattedTime = snapshot.formattedTime,
            startTimeS = snapshot.startTimeS,
            localDateTime = snapshot.localDateTime,
            bSportType = bSportType,
            equipmentName = equipmentName,
            equipmentId = snapshot.equipmentId,
            commute = snapshot.commute,
            trainer = snapshot.trainer,
            race = snapshot.race, epic = snapshot.epic, excludeFromPrs = snapshot.excludeFromPrs,
            powerOutlierState = snapshot.powerOutlierState, source = snapshot.source,
            uploadToStrava = snapshot.uploadToStrava,
            mapPolyline = snapshot.mapPolyline,
            encodedAltitudes = snapshot.encodedAltitudes,
            encodedDistances = snapshot.encodedDistances,
            clusterId = snapshot.clusterId,
            clusterName = clusterName,
            startLocationName = startLocationName,
            endLocationName = endLocationName,

            minLat = snapshot.minLat,
            minLng = snapshot.minLng,
            maxLat = snapshot.maxLat,
            maxLng = snapshot.maxLng,

            minWPrimeBalKj = minWPrimeBalKj,
            minWPrimeBalPct = minWPrimeBalPct,
            isEmptyTankWarning = isEmptyTankWarning,
            efficiencyFactor = aerobicSummary.efficiencyFactor,
            aerobicDecouplingPct = aerobicSummary.aerobicDecouplingPct,
            isPowerBasedEfficiency = aerobicSummary.isPowerBasedEfficiency,
            isAerobicDecouplingHighDrift = aerobicSummary.isAerobicDecouplingHighDrift,
            normalizedPowerWatts = powerSummary.normalizedPowerWatts,
            intensityFactor = powerSummary.intensityFactor,
            tss = powerSummary.tss,
            workKj = powerSummary.workKj,
            avgPowerToWeight = powerSummary.avgPowerToWeight,
            maxPowerToWeight = powerSummary.maxPowerToWeight,
            variabilityIndex = powerSummary.variabilityIndex,
            cardioPowerDynamics = if (batch.hasCardioPowerDynamics) {
                batch.cardioPowerDynamics[snapshot.workoutId]
            } else {
                batch.cardioPowerDynamics[snapshot.workoutId]
                    ?: workoutSummariesDatabaseManager.getCardioPowerDynamics(snapshot.workoutId)
            },
            radarTrafficSummary = resolveRadarTrafficSummary(
                totalVehiclesVal = getBatchVal(SensorType.RADAR_VEHICLE_COUNT, ExtremaType.MAX)
                    ?: getBatchVal(SensorType.RADAR_VEHICLE_COUNT, ExtremaType.END),
                maxApproachSpeedVal = getBatchVal(SensorType.RADAR_APPROACH_SPEED_mps, ExtremaType.MAX),
                maxVehicleSpeedVal = null,
                highThreatPassVal = null,
                totalDistanceM = snapshot.totalDistance,
                activeTimeSec = snapshot.activeTimeSec,
                riderMaxSpeedMps = getBatchVal(SensorType.SPEED_mps, ExtremaType.MAX),
                minPassingDistanceVal = getBatchVal(SensorType.RADAR_PASSING_DISTANCE_m, ExtremaType.MIN),
                heavyVehicleCountVal = getBatchVal(SensorType.RADAR_LARGE_VEHICLE_COUNT, ExtremaType.MAX)
            ),
            runningDynamicsSummary = RunningDynamicsSummary.fromExtrema(
                bSportType = bSportType,
                getExtrema = ::getBatchVal
            ),

            dfaA1FreshBaseline = getBatchVal(SensorType.HRV_DFA_A1, ExtremaType.DFA_A1_FRESH_BASELINE),
            dfaA1LateMean = getBatchVal(SensorType.HRV_DFA_A1, ExtremaType.DFA_A1_LATE_MEAN),
            dfaA1DurabilityDriftPct = getBatchVal(SensorType.HRV_DFA_A1, ExtremaType.DFA_A1_DRIFT_PCT),

            totalDistance = snapshot.totalDistance,
            maxDisplacement = maxDisplacement,
            activeTimeSec = snapshot.activeTimeSec,
            totalTimeSec = snapshot.totalTimeSec,
            avgSpeedMps = snapshot.avgSpeedMps,
            ascentMeters = snapshot.ascentMeters,
            descentMeters = snapshot.descentMeters,
            minAltitude = minAltitude,
            maxAltitude = maxAltitude,
            minAltitudeLatLng = getBatchPos(SensorType.ALTITUDE, ExtremaType.MIN),
            maxAltitudeLatLng = getBatchPos(SensorType.ALTITUDE, ExtremaType.MAX),
            maxDisplacementLatLng = maxDispLatLng,
            startLatLng = startLatLng,
            endLatLng = endLatLng,

            description = snapshot.description,
            goal = snapshot.goal,
            method = snapshot.method,
            calories = snapshot.calories,

            stravaSportName = sportInfo?.stravaSportName ?: sportTypeDatabaseManager.getStravaName(snapshot.sportId),
            stravaActivityData = stravaActivityData,
            recordingErrors = snapshot.recordingErrors,
            rpe = snapshot.rpe,
            feel = snapshot.feel,
            polarSyncPending = snapshot.polarSyncPending,
            polarDeviceId = snapshot.polarDeviceId,
            polarExerciseId = snapshot.polarExerciseId,
            polarExpectedStartMs = snapshot.polarExpectedStartMs,
            polarExpectedEndMs = snapshot.polarExpectedEndMs,

            extremaRows = sensorsToCheck.flatMap { sensorType ->
                val rows = mutableListOf<ExtremaDataRow>()
                val rawMinVal = getBatchVal(sensorType, ExtremaType.MIN)
                val rawMinPos = getBatchPos(sensorType, ExtremaType.MIN)
                val avgVal = getBatchVal(sensorType, ExtremaType.AVG)
                val rawMaxVal = getBatchVal(sensorType, ExtremaType.MAX)
                val rawMaxPos = getBatchPos(sensorType, ExtremaType.MAX)

                val standardRow = createExtremaRow(
                    sensorType, rawMinVal, rawMinPos, avgVal, rawMaxVal, rawMaxPos,
                    bSportType == BSportType.RUN && sensorType == SensorType.SPEED_mps
                )
                if (standardRow != null) rows.add(standardRow)
                if (bSportType == BSportType.RUN && sensorType == SensorType.SPEED_mps) {
                    val paceRow = createDerivedPaceRow(rawMinVal, rawMinPos, avgVal, rawMaxVal, rawMaxPos)
                    if (paceRow != null) rows.add(paceRow)
                }
                rows
            },
            exportStatuses = emptyList(),
            laps = batch.laps[snapshot.workoutId] ?: emptyList()
        )
    }

    /**
     * Optimized mapping using pre-fetched batch metadata (ATT-359).
     * Eliminates N+1 database queries. Delegates to [readCursorSnapshot] and [fromSnapshot].
     */
    fun fromCursor(cursor: Cursor, batch: BatchMetadata, reconcile: Boolean = false): WorkoutData {
        return fromSnapshot(readCursorSnapshot(cursor), batch, reconcile)
    }

    private fun createExtremaRow(
        sensorType: SensorType,
        rawMinVal: Double?, minPos: com.google.android.gms.maps.model.LatLng?,
        avgVal: Double?,
        rawMaxVal: Double?, maxPos: com.google.android.gms.maps.model.LatLng?,
        forceSpeedLabel: Boolean = false
    ): ExtremaDataRow? {
        val min = rawMinVal?.let { formatExtremaSensorValue(sensorType, it) }
        val avg = avgVal?.let { formatExtremaSensorValue(sensorType, it) }
        val max = rawMaxVal?.let { formatExtremaSensorValue(sensorType, it) }

        val isRunningDynamics = sensorType.subCategory == SensorSubCategory.RUNNING_DYNAMICS
        val iconResId = when {
            sensorType == SensorType.HR -> R.drawable.ic_heart_rate
            sensorType == SensorType.SPEED_mps || sensorType == SensorType.PACE_spm -> R.drawable.ic_speed
            sensorType == SensorType.CADENCE || isRunningDynamics -> R.drawable.ic_cadence
            sensorType == SensorType.POWER -> R.drawable.ic_power
            sensorType == SensorType.ALTITUDE -> R.drawable.ic_altitude
            sensorType == SensorType.TEMPERATURE -> R.drawable.ic_temp_max
            else -> null
        }

        val isPositiveOnly = sensorType == SensorType.SPEED_mps || sensorType == SensorType.PACE_spm ||
            sensorType == SensorType.CADENCE || sensorType == SensorType.POWER || isRunningDynamics
        val isMinRelevant = !isPositiveOnly || (
            rawMinVal != null && rawMinVal.isFinite() && rawMinVal > 0.0 &&
                min != null && min != "~~" && min != "--"
            )

        val data = ExtremaDataRow(
            sensorLabel = context.getString(sensorType.shortNameId),
            unitLabel = resolveExtremaUnitLabel(context, sensorType),
            minValue = min,
            minLatLng = minPos,
            avgValue = avg,
            maxValue = max,
            maxLatLng = maxPos,
            iconResId = iconResId,
            isMinRelevant = isMinRelevant,
            boldMin = sensorType == SensorType.ALTITUDE || sensorType == SensorType.TEMPERATURE,
            boldAvg = sensorType == SensorType.HR || isPositiveOnly,
            boldMax = sensorType == SensorType.HR || sensorType == SensorType.POWER || sensorType == SensorType.ALTITUDE || sensorType == SensorType.TEMPERATURE,
            sensorType = sensorType
        )

        return if (data.hasAnyData()) data else null
    }

    private fun createDerivedPaceRow(
        speedMin: Double?, minPos: com.google.android.gms.maps.model.LatLng?,
        speedAvg: Double?,
        speedMax: Double?, maxPos: com.google.android.gms.maps.model.LatLng?
    ): ExtremaDataRow? {
        val paceType = SensorType.PACE_spm

        // Strict mathematical ordering:
        // paceAtMaxSpeed is the smallest number (Fastest).
        // paceAtMinSpeed is the largest number (Slowest).

        val paceAtMaxSpeed = if (speedMax != null && speedMax > 0.001) paceType.myFormatter.format(1.0 / speedMax) else null
        val paceAtAvgSpeed = if (speedAvg != null && speedAvg > 0.001) paceType.myFormatter.format(1.0 / speedAvg) else null
        val paceAtMinSpeed = if (speedMin != null && speedMin > 0.001) paceType.myFormatter.format(1.0 / speedMin) else null

        val isMinRelevant = speedMax != null && speedMax.isFinite() && speedMax > 0.001 && paceAtMaxSpeed != null && paceAtMaxSpeed != "~~"

        val data = ExtremaDataRow(
            sensorLabel = context.getString(paceType.shortNameId),
            unitLabel = context.getString(com.atrainingtracker.trainingtracker.MyHelper.getUnitsId(paceType)),
            minValue = paceAtMaxSpeed, // Numerical Min (Fastest)
            minLatLng = maxPos,       // Location of Max Speed = Location of Fastest Pace
            avgValue = paceAtAvgSpeed,
            maxValue = paceAtMinSpeed, // Numerical Max (Slowest)
            maxLatLng = minPos,       // Location of Min Speed = Location of Slowest Pace
            iconResId = R.drawable.ic_speed,
            isMinRelevant = isMinRelevant,
            boldMin = false,
            boldAvg = true,
            boldMax = false,
            sensorType = paceType
        )

        return if (data.hasAnyData()) data else null
    }

    private data class DateTimeResult(
        val date: String,
        val time: String,
        val timestampS: Long,
        val localDateTime: LocalDateTime)

    private fun formatDateTime(cursor: Cursor): DateTimeResult {
        val startTimeString = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.TIME_START))
        val dbFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }

        return try {
            val startTimeDate: Date = dbFormat.parse(startTimeString) ?: throw ParseException("Parsed date is null", 0)
            val localeDateFormat = java.text.DateFormat.getDateInstance(java.text.DateFormat.DEFAULT)
            val localeTimeFormat = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT)
            // Convert java.util.Date to java.time.LocalDateTime using the system default timezone
            val localDateTime = startTimeDate.toInstant()
                .atZone(java.time.ZoneId.systemDefault())
                .toLocalDateTime()

            DateTimeResult(
                date = localeDateFormat.format(startTimeDate),
                time = localeTimeFormat.format(startTimeDate),
                timestampS = startTimeDate.time / 1000, // Convert ms to seconds
                localDateTime = localDateTime
            )
        } catch (e: ParseException) {
            Log.e("WorkoutHeaderProvider", "Failed to parse date string: $startTimeString", e)
            DateTimeResult(context.getString(R.string.invalid_date), "", 0L, java.time.LocalDateTime.ofInstant(java.time.Instant.EPOCH, java.time.ZoneId.systemDefault()))
        }
    }

    /**
     * Resolves the authoritative maximum line distance (Apex) coordinate and value.
     *
     * REQ-MAP-020 (ATT-528), REQ-DAT-039.4 (ATT-6319): If maxDispLatLng is missing, or if the recorded apex is geometrically
     * inconsistent with the recorded polyline track (e.g. displacement is substantially smaller than
     * the furthest track point due to pre-tracking GPS state, or degenerate end-apex on A->B routes), this helper
     * derives the true apex from the decoded track points and heals the database.
     */
    internal fun resolveAuthoritativeApex(
        workoutId: Long,
        startLatLng: LatLng?,
        mapPolyline: String,
        recordedMaxDisp: Double?,
        recordedApex: LatLng?,
        endLatLng: LatLng? = null
    ): Pair<Double?, LatLng?> {
        if (startLatLng == null || mapPolyline.isEmpty()) {
            return Pair(recordedMaxDisp, recordedApex)
        }
        try {
            val points = PolyUtil.decode(mapPolyline)
            if (points.isEmpty()) {
                return Pair(recordedMaxDisp, recordedApex)
            }
            val clusterEngine = com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine.getInstance(context)
            val calculatedApex = clusterEngine.findApexFromPoints(startLatLng, points, endLatLng)
            val calculatedMax = com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine.distanceBetween(startLatLng, calculatedApex).toDouble()

            val recordedDistToApex = if (recordedApex != null) {
                com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine.distanceBetween(startLatLng, recordedApex).toDouble()
            } else -1.0

            val apexMismatch = if (recordedApex != null) {
                com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine.distanceBetween(recordedApex, calculatedApex) > 25f
            } else true

            if (recordedApex == null || recordedMaxDisp == null || apexMismatch || calculatedMax > recordedDistToApex + 25.0) {
                workoutSummariesDatabaseManager.updateExtremaValue(
                    workoutId,
                    SensorType.LINE_DISTANCE_m,
                    ExtremaType.MAX,
                    calculatedMax,
                    calculatedApex
                )
                return Pair(calculatedMax, calculatedApex)
            }
        } catch (e: Exception) {
            Log.w("WorkoutDataMapper", "Failed to derive authoritative apex for workout $workoutId", e)
        }
        return Pair(recordedMaxDisp, recordedApex)
    }

    /**
     * ATT-508 / REQ-DAT-009: Reconciles recorded altitude extrema against the authoritative decoded
     * altitude stream points, self-healing legacy workouts polluted by cold-start GPS spikes prior to ATT-499.
     *
     * Implementation Logic: If [encodedAltitudes] exists and can be decoded, checks whether [recordedMin]
     * or [recordedMax] deviates excessively (> 15.0m) from the actual stream envelope. If corruption is
     * detected, computes the true stream min/max, updates the database via [WorkoutSummariesDatabaseManager.updateExtremaValue],
     * and returns the healed pair. If extrema are legitimate or stream is absent, returns the original pair
     * without database writes.
     *
     * @param workoutId The unique identifier of the workout.
     * @param encodedAltitudes Delta-encoded altitude stream string.
     * @param recordedMin Currently recorded minimum altitude from database extrema table.
     * @param recordedMax Currently recorded maximum altitude from database extrema table.
     * @return A Pair containing the authoritative (reconciled or original) minimum and maximum altitudes.
     */
    fun reconcileAltitudeExtrema(
        workoutId: Long,
        encodedAltitudes: String,
        recordedMin: Double?,
        recordedMax: Double?
    ): Pair<Double?, Double?> {
        if (encodedAltitudes.isEmpty()) {
            return Pair(recordedMin, recordedMax)
        }
        try {
            val streamPoints = NumericalEncodingUtils.decodeDoubles(encodedAltitudes)
            if (streamPoints.isEmpty()) {
                return Pair(recordedMin, recordedMax)
            }
            val streamMin = streamPoints.minOrNull() ?: return Pair(recordedMin, recordedMax)
            val streamMax = streamPoints.maxOrNull() ?: return Pair(recordedMin, recordedMax)

            val nonZeroPoints = streamPoints.filter { it != 0.0 && !it.isNaN() }
            val effectiveStreamMin = if (streamMin == 0.0 && recordedMin != null && recordedMin > 15.0) {
                if (nonZeroPoints.isEmpty()) {
                    recordedMin
                } else {
                    val nonZeroMin = nonZeroPoints.min()
                    if (nonZeroMin > 15.0) {
                        minOf(recordedMin, nonZeroMin)
                    } else {
                        streamMin
                    }
                }
            } else {
                streamMin
            }

            var needUpdate = false

            val authoritativeMin = if (recordedMin == null || recordedMin < effectiveStreamMin - 15.0 || recordedMin > effectiveStreamMin) {
                needUpdate = true
                effectiveStreamMin
            } else {
                recordedMin
            }

            val authoritativeMax = if (recordedMax == null || recordedMax > streamMax + 15.0 || recordedMax < streamMax) {
                needUpdate = true
                streamMax
            } else {
                recordedMax
            }

            if (needUpdate) {
                workoutSummariesDatabaseManager.updateExtremaValue(
                    workoutId,
                    SensorType.ALTITUDE,
                    ExtremaType.MIN,
                    authoritativeMin,
                    null
                )
                workoutSummariesDatabaseManager.updateExtremaValue(
                    workoutId,
                    SensorType.ALTITUDE,
                    ExtremaType.MAX,
                    authoritativeMax,
                    null
                )
                return Pair(authoritativeMin, authoritativeMax)
            }
        } catch (e: Exception) {
            Log.w("WorkoutDataMapper", "Failed to reconcile altitude extrema for workout $workoutId", e)
        }
        return Pair(recordedMin, recordedMax)
    }

    /**
     * Resolves the display name of a recognized favorite location (Lieblingsort)
     * covering the given coordinate geofence (ATT-1400 / REQ-UI-184).
     */
    private fun resolveLocationName(latLng: LatLng?): String? {
        if (latLng == null) return null
        return try {
            val myLoc = knownLocationsDatabaseManager?.getMyLocation(latLng)
                ?: knownLocationsRepository?.getMyLocation(latLng)
                ?: try { KnownLocationsRepository.getInstance(context).getMyLocation(latLng) } catch (_: Throwable) { null }
                ?: return null
            WorkoutAutoNamingHelper.getDisplayName(context, myLoc)
        } catch (_: Throwable) {
            null
        }
    }
}

private fun readBooleanColumn(cursor: Cursor, columnName: String): Boolean {
    val idx = cursor.getColumnIndex(columnName)
    return idx >= 0 && !cursor.isNull(idx) && cursor.getInt(idx) == 1
}

private fun readPowerOutlierStateColumn(cursor: Cursor): PowerOutlierState {
    val idx = cursor.getColumnIndex(WorkoutSummaries.POWER_OUTLIER_STATE)
    return if (idx >= 0 && !cursor.isNull(idx)) {
        PowerOutlierState.fromDbCode(cursor.getInt(idx))
    } else {
        PowerOutlierState.NONE
    }
}