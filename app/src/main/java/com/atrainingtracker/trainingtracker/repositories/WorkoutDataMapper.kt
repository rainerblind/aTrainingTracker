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

package com.atrainingtracker.trainingtracker.repositories

import android.content.Context
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.sensor.SensorSubCategory
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.CardioPowerDynamicsRecord
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSource
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummaryRowDto
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
import com.atrainingtracker.trainingtracker.physiology.PowerOutlierState
import com.atrainingtracker.trainingtracker.physiology.ResolvedTrainingLoad
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.aftermath.PedalPowerBalanceSummary
import com.atrainingtracker.trainingtracker.ui.aftermath.RadarTrafficExtrema
import com.atrainingtracker.trainingtracker.ui.aftermath.RadarTrafficSummary
import com.atrainingtracker.trainingtracker.ui.aftermath.RadarTrafficSummaryCalculator
import com.atrainingtracker.trainingtracker.ui.aftermath.RunningDynamicsSummary
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.components.workoutextrema.ExtremaDataRow
import com.google.android.gms.maps.model.LatLng
import java.time.LocalDateTime

/**
 * Maps pure database [WorkoutSummaryRowDto] rows and batch-loaded metadata into UI-layer
 * [WorkoutData] models without depending on `android.database.Cursor` (`REQ-DAT-057.1`,
 * `REQ-DAT-057.3`, `coding_standards.md` §2.5).
 */
class WorkoutDataMapper(
    private val context: Context,
    private val workoutSummariesDatabaseManager: WorkoutSummariesDatabaseManager,
    private val sportTypeDatabaseManager: SportTypeDatabaseManager,
    private val equipmentDbHelper: EquipmentDbHelper,
    private val stravaUploadDbHelper: StravaUploadDbHelper,
    private val knownLocationsDatabaseManager: KnownLocationsDatabaseManager? = null,
    private val knownLocationsRepository: KnownLocationsRepository? = null,
    private val batchMetadataLoader: BatchMetadataLoader? = null
) {

    private val effectiveBatchMetadataLoader: BatchMetadataLoader by lazy {
        batchMetadataLoader ?: BatchMetadataLoader(
            context = context,
            summariesManagerProvider = { workoutSummariesDatabaseManager },
            sportTypeDbProvider = { sportTypeDatabaseManager },
            equipmentDbProvider = { equipmentDbHelper },
            stravaUploadDbProvider = { stravaUploadDbHelper },
            knownLocationsDbProvider = { knownLocationsDatabaseManager },
            knownLocationsRepoProvider = { knownLocationsRepository }
        )
    }

    val sensorsToCheck = SensorType.CORE_METRICS +
        SensorType.PEDAL_POWER_BALANCE +
        SensorType.values().filter { it.subCategory == SensorSubCategory.RUNNING_DYNAMICS }

    /**
     * Maps a single pure [WorkoutSummaryRowDto] into [WorkoutData] with single-workout batch
     * enrichment and `reconcile = true` (`REQ-DAT-045.4`, `REQ-DAT-057.3`, `Rule 20`).
     */
    fun fromRow(row: WorkoutSummaryRowDto): WorkoutData {
        val snapshot = readRowSnapshot(row)
        val singleBatch = effectiveBatchMetadataLoader.loadForSingleWorkout(snapshot)
        return fromSnapshot(snapshot, singleBatch, reconcile = true)
    }

    /** Maps a pure [WorkoutSummaryRowDto] using pre-fetched [batch] metadata (`Rule 20`). */
    fun fromRow(
        row: WorkoutSummaryRowDto,
        batch: BatchMetadata,
        reconcile: Boolean = false
    ): WorkoutData = fromSnapshot(readRowSnapshot(row), batch, reconcile)

    /** Converts a pure database [WorkoutSummaryRowDto] into an enriched [RawCursorSnapshot]. */
    fun readRowSnapshot(row: WorkoutSummaryRowDto): RawCursorSnapshot {
        val dateTimeResult = formatWorkoutStartDateTime(context, row.timeStartString)
        return RawCursorSnapshot(
            workoutId = row.workoutId,
            sportId = row.sportId,
            equipmentId = row.equipmentId,
            formattedDate = dateTimeResult.date,
            formattedTime = dateTimeResult.time,
            startTimeS = dateTimeResult.timestampS,
            localDateTime = dateTimeResult.localDateTime,
            fileBaseName = row.fileBaseName,
            totalDistance = row.totalDistance,
            mapPolyline = row.mapPolyline,
            encodedAltitudes = row.encodedAltitudes,
            encodedDistances = row.encodedDistances,
            workoutName = row.workoutName,
            clusterId = row.clusterId,
            finished = row.finished,
            commute = row.commute,
            trainer = row.trainer,
            race = row.race,
            epic = row.epic,
            excludeFromPrs = row.excludeFromPrs,
            powerOutlierState = row.powerOutlierState,
            source = row.source,
            uploadToStrava = row.uploadToStrava,
            minLat = row.minLat,
            minLng = row.minLng,
            maxLat = row.maxLat,
            maxLng = row.maxLng,
            activeTimeSec = row.activeTimeSec,
            totalTimeSec = row.totalTimeSec,
            avgSpeedMps = row.avgSpeedMps,
            ascentMeters = row.ascentMeters,
            descentMeters = row.descentMeters,
            description = row.description,
            goal = row.goal,
            method = row.method,
            calories = row.calories,
            recordingErrors = row.recordingErrors,
            rpe = row.rpe,
            feel = row.feel,
            polarSyncPending = row.polarSyncPending,
            polarDeviceId = row.polarDeviceId,
            polarExerciseId = row.polarExerciseId,
            polarExpectedStartMs = row.polarExpectedStartMs,
            polarExpectedEndMs = row.polarExpectedEndMs
        )
    }

    /**
     * Resolves minimum $W'_{\text{bal}}$ (`kJ`), percentage of $W'$, and the $< 10\%$ empty-tank
     * warning (`REQ-UI-399.3`, `REQ-TRK-038.5`, `Rule 52`).
     */
    internal fun resolveWPrimeBalSummary(
        rawMinWPrimeBalKj: Double?,
        effectiveWPrimeKj: Double = SettingsDataStoreJavaHelper.getEffectiveWPrimeKj(context).toDouble(),
        hasPowerData: Boolean = false
    ): Triple<Double?, Double?, Boolean> = computeWPrimeBalSummary(
        rawMinWPrimeBalKj = rawMinWPrimeBalKj,
        effectiveWPrimeKj = effectiveWPrimeKj,
        hasPowerData = hasPowerData
    )

    /** Resolved Efficiency Factor and Aerobic Decoupling summary (`REQ-UI-400.3`). */
    internal data class AerobicEfficiencySummary(
        val efficiencyFactor: Double?,
        val aerobicDecouplingPct: Double?,
        val isPowerBasedEfficiency: Boolean,
        val isAerobicDecouplingHighDrift: Boolean
    )

    /** Resolves Efficiency Factor and Aerobic Decoupling with on-the-fly fallback (`REQ-UI-400.3`). */
    @Suppress("LongParameterList")
    internal fun resolveAerobicEfficiencySummary(
        powerEf: Double?,
        powerDecouplingPct: Double?,
        speedEf: Double?,
        speedDecouplingPct: Double?,
        avgHrBpm: Double?,
        avgPowerWatts: Double?,
        avgSpeedMps: Double?,
        bSportType: BSportType
    ): AerobicEfficiencySummary = computeAerobicEfficiencySummary(
        AerobicEfficiencyInput(
            powerEf = powerEf,
            powerDecouplingPct = powerDecouplingPct,
            speedEf = speedEf,
            speedDecouplingPct = speedDecouplingPct,
            avgHrBpm = avgHrBpm,
            avgPowerWatts = avgPowerWatts,
            avgSpeedMps = avgSpeedMps,
            bSportType = bSportType
        )
    )

    /** Resolved session-level power training metrics (`REQ-UI-402.1`, Rule 20). */
    internal data class PowerTrainingSummary(
        val normalizedPowerWatts: Double? = null,
        val intensityFactor: Double? = null,
        val tss: Double? = null,
        val workKj: Double? = null,
        val avgPowerToWeight: Double? = null,
        val maxPowerToWeight: Double? = null,
        val variabilityIndex: Double? = null
    )

    /** Resolves session-level power training metrics (`NP`, `IF`, `TSS`, `Work kJ`, `W/kg`, `VI`). */
    @Suppress("LongParameterList")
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
        effectiveFtpWatts: Double = resolveEffectiveFtpSafe(context, startTimeS),
        effectiveWeightKg: Double = resolveEffectiveWeightSafe(context, startTimeS)
    ): PowerTrainingSummary = computePowerTrainingSummary(
        PowerTrainingInput(
            npEnd = npEnd,
            npAvg = npAvg,
            ifEnd = ifEnd,
            ifAvg = ifAvg,
            tssEnd = tssEnd,
            tssAvg = tssAvg,
            tssMax = tssMax,
            workEnd = workEnd,
            workAvg = workAvg,
            workMax = workMax,
            ptwAvg = ptwAvg,
            ptwMax = ptwMax,
            avgPowerWatts = avgPowerWatts,
            maxPowerWatts = maxPowerWatts,
            activeTimeSec = activeTimeSec,
            effectiveFtpWatts = effectiveFtpWatts,
            effectiveWeightKg = effectiveWeightKg
        )
    )

    /** Resolves post-workout cycling rearview radar traffic summary analytics (`REQ-RAD-005`). */
    @Suppress("LongParameterList")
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
    ): RadarTrafficSummary? = RadarTrafficSummaryCalculator.fromExtrema(
        RadarTrafficExtrema(
            totalVehiclesVal = totalVehiclesVal,
            maxApproachSpeedVal = maxApproachSpeedVal,
            maxVehicleSpeedVal = maxVehicleSpeedVal,
            highThreatPassVal = highThreatPassVal,
            totalDistanceM = totalDistanceM,
            activeTimeSec = activeTimeSec,
            riderMaxSpeedMps = riderMaxSpeedMps,
            minPassingDistanceVal = minPassingDistanceVal,
            closePassCountVal = closePassCountVal,
            heavyVehicleCountVal = heavyVehicleCountVal
        )
    )

    /** DTO for batch-loaded sport metadata (`ATT-359`). */
    data class SportTypeInfo(
        val bSportType: BSportType,
        val sportName: String,
        val stravaSportName: String?
    )

    /** DTO for batch-loaded athlete threshold metadata. */
    data class AthleteMetricsInfo(
        val effectiveFtpWatts: Double,
        val effectiveWeightKg: Double,
        val effectiveHrRestBpm: Double? = null,
        val effectiveHrMaxBpm: Double? = null,
        val effectiveLthrBpm: Double? = null
    )

    /** Pre-fetched batch metadata container eliminating N+1 queries during workout loading. */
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

    /** In-memory snapshot of primitive columns from a workout summary row (`ATT-2309`). */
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
        val race: Boolean,
        val epic: Boolean = false,
        val excludeFromPrs: Boolean = false,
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
     * Enriches an in-memory [RawCursorSnapshot] with pre-fetched [batch] metadata (`ATT-359`, `ATT-2309`).
     */
    fun fromSnapshot(
        snapshot: RawCursorSnapshot,
        batch: BatchMetadata,
        reconcile: Boolean = false
    ): WorkoutData {
        val sportInfo = batch.sportTypes[snapshot.sportId]
        val bSportType = sportInfo?.bSportType ?: sportTypeDatabaseManager.getBSportType(snapshot.sportId)
        val sportName = sportInfo?.sportName ?: sportTypeDatabaseManager.getUIName(snapshot.sportId)
        val workoutExtrema = batch.extrema[snapshot.workoutId] ?: emptyList()
        val lookup = ExtremaLookup(workoutExtrema)
        val spatial = resolveSpatialSummary(snapshot, lookup, reconcile)
        val physio = resolvePhysiologySummary(snapshot, batch, bSportType, lookup)

        return buildWorkoutData(
            snapshot = snapshot,
            batch = batch,
            sportInfo = sportInfo,
            bSportType = bSportType,
            sportName = sportName,
            lookup = lookup,
            spatial = spatial,
            physio = physio
        )
    }

    @Suppress("LongParameterList")
    private fun buildWorkoutData(
        snapshot: RawCursorSnapshot,
        batch: BatchMetadata,
        sportInfo: SportTypeInfo?,
        bSportType: BSportType,
        sportName: String,
        lookup: ExtremaLookup,
        spatial: ResolvedSpatialSummary,
        physio: ResolvedPhysiologySummary
    ): WorkoutData {
        val base = buildWorkoutCoreData(snapshot, batch, sportInfo, bSportType, sportName, lookup, spatial)
        return base.copy(
            minWPrimeBalKj = physio.minWPrimeBalKj,
            minWPrimeBalPct = physio.minWPrimeBalPct,
            isEmptyTankWarning = physio.isEmptyTankWarning,
            efficiencyFactor = physio.aerobicSummary.efficiencyFactor,
            aerobicDecouplingPct = physio.aerobicSummary.aerobicDecouplingPct,
            isPowerBasedEfficiency = physio.aerobicSummary.isPowerBasedEfficiency,
            isAerobicDecouplingHighDrift = physio.aerobicSummary.isAerobicDecouplingHighDrift,
            normalizedPowerWatts = physio.powerSummary.normalizedPowerWatts,
            intensityFactor = physio.powerSummary.intensityFactor,
            tss = physio.powerSummary.tss,
            trainingLoad = physio.trainingLoad,
            workKj = physio.powerSummary.workKj,
            avgPowerToWeight = physio.powerSummary.avgPowerToWeight,
            maxPowerToWeight = physio.powerSummary.maxPowerToWeight,
            variabilityIndex = physio.powerSummary.variabilityIndex,
            cardioPowerDynamics = resolveCardioPowerDynamics(snapshot.workoutId, batch),
            radarTrafficSummary = computeSnapshotRadarSummary(snapshot, lookup),
            runningDynamicsSummary = RunningDynamicsSummary.fromExtrema(
                bSportType = bSportType,
                getExtrema = lookup::value
            ),
            pedalPowerBalanceSummary = PedalPowerBalanceSummary.fromExtrema(getExtrema = lookup::value),
            dfaA1FreshBaseline = lookup.value(SensorType.HRV_DFA_A1, ExtremaType.DFA_A1_FRESH_BASELINE),
            dfaA1LateMean = lookup.value(SensorType.HRV_DFA_A1, ExtremaType.DFA_A1_LATE_MEAN),
            dfaA1DurabilityDriftPct = lookup.value(SensorType.HRV_DFA_A1, ExtremaType.DFA_A1_DRIFT_PCT)
        )
    }

    @Suppress("LongParameterList")
    private fun buildWorkoutCoreData(
        snapshot: RawCursorSnapshot,
        batch: BatchMetadata,
        sportInfo: SportTypeInfo?,
        bSportType: BSportType,
        sportName: String,
        lookup: ExtremaLookup,
        spatial: ResolvedSpatialSummary
    ): WorkoutData = WorkoutData(
        id = snapshot.workoutId, finished = snapshot.finished, fileBaseName = snapshot.fileBaseName,
        workoutName = snapshot.workoutName, sportId = snapshot.sportId, sportName = sportName,
        formattedDate = snapshot.formattedDate, formattedTime = snapshot.formattedTime,
        startTimeS = snapshot.startTimeS, localDateTime = snapshot.localDateTime, bSportType = bSportType,
        equipmentName = resolveEquipmentName(snapshot.equipmentId, batch), equipmentId = snapshot.equipmentId,
        commute = snapshot.commute, trainer = snapshot.trainer, race = snapshot.race, epic = snapshot.epic,
        excludeFromPrs = snapshot.excludeFromPrs, powerOutlierState = snapshot.powerOutlierState,
        source = snapshot.source, uploadToStrava = snapshot.uploadToStrava, mapPolyline = snapshot.mapPolyline,
        encodedAltitudes = snapshot.encodedAltitudes, encodedDistances = snapshot.encodedDistances,
        clusterId = snapshot.clusterId, clusterName = batch.clusterNames[snapshot.clusterId],
        startLocationName = resolveBatchLocationName(spatial.startLatLng, batch),
        endLocationName = resolveBatchLocationName(spatial.endLatLng, batch),
        minLat = snapshot.minLat, minLng = snapshot.minLng, maxLat = snapshot.maxLat, maxLng = snapshot.maxLng,
        totalDistance = snapshot.totalDistance, maxDisplacement = spatial.maxDisplacement,
        activeTimeSec = snapshot.activeTimeSec, totalTimeSec = snapshot.totalTimeSec,
        avgSpeedMps = snapshot.avgSpeedMps, ascentMeters = snapshot.ascentMeters,
        descentMeters = snapshot.descentMeters, minAltitude = spatial.minAltitude, maxAltitude = spatial.maxAltitude,
        minAltitudeLatLng = lookup.pos(SensorType.ALTITUDE, ExtremaType.MIN),
        maxAltitudeLatLng = lookup.pos(SensorType.ALTITUDE, ExtremaType.MAX),
        maxDisplacementLatLng = spatial.maxDispLatLng, startLatLng = spatial.startLatLng,
        endLatLng = spatial.endLatLng, description = snapshot.description, goal = snapshot.goal,
        method = snapshot.method, calories = snapshot.calories,
        stravaSportName = sportInfo?.stravaSportName ?: sportTypeDatabaseManager.getStravaName(snapshot.sportId),
        stravaActivityData = snapshot.fileBaseName?.let { batch.stravaData[it] },
        recordingErrors = snapshot.recordingErrors, rpe = snapshot.rpe, feel = snapshot.feel,
        polarSyncPending = snapshot.polarSyncPending, polarDeviceId = snapshot.polarDeviceId,
        polarExerciseId = snapshot.polarExerciseId, polarExpectedStartMs = snapshot.polarExpectedStartMs,
        polarExpectedEndMs = snapshot.polarExpectedEndMs, extremaRows = buildExtremaRows(bSportType, lookup),
        exportStatuses = emptyList(), laps = batch.laps[snapshot.workoutId] ?: emptyList()
    )

    private fun resolveEquipmentName(equipmentId: Long, batch: BatchMetadata): String? {
        if (equipmentId <= 0L) return null
        return if (batch.hasEquipmentNames) {
            batch.equipmentNames[equipmentId]
        } else {
            batch.equipmentNames[equipmentId] ?: equipmentDbHelper.getEquipmentNameFromId(equipmentId)
        }
    }

    private fun resolveBatchLocationName(latLng: LatLng?, batch: BatchMetadata): String? =
        if (latLng != null && (batch.hasLocationNames || batch.locationNames.containsKey(latLng))) {
            batch.locationNames[latLng]
        } else {
            resolveLocationName(latLng)
        }

    private fun resolveCardioPowerDynamics(
        workoutId: Long,
        batch: BatchMetadata
    ): CardioPowerDynamicsRecord? = if (batch.hasCardioPowerDynamics) {
        batch.cardioPowerDynamics[workoutId]
    } else {
        batch.cardioPowerDynamics[workoutId]
            ?: workoutSummariesDatabaseManager.getCardioPowerDynamics(workoutId)
    }

    private fun resolveSpatialSummary(
        snapshot: RawCursorSnapshot,
        lookup: ExtremaLookup,
        reconcile: Boolean
    ): ResolvedSpatialSummary {
        val startLatLng = lookup.pos(SensorType.LATITUDE, ExtremaType.START)
        val endLatLng = lookup.pos(SensorType.LATITUDE, ExtremaType.END)
        val rawMaxDispLatLng = lookup.pos(SensorType.LINE_DISTANCE_m, ExtremaType.MAX)
        val rawMaxDisplacement = lookup.value(SensorType.LINE_DISTANCE_m, ExtremaType.MAX)
        val (maxDisplacement, maxDispLatLng) = if (reconcile) {
            resolveAuthoritativeApex(
                snapshot.workoutId,
                startLatLng,
                snapshot.mapPolyline,
                rawMaxDisplacement,
                rawMaxDispLatLng,
                endLatLng
            )
        } else {
            rawMaxDisplacement to rawMaxDispLatLng
        }
        val rawMinAlt = lookup.value(SensorType.ALTITUDE, ExtremaType.MIN)
        val rawMaxAlt = lookup.value(SensorType.ALTITUDE, ExtremaType.MAX)
        val (minAltitude, maxAltitude) = if (reconcile) {
            reconcileAltitudeExtrema(snapshot.workoutId, snapshot.encodedAltitudes, rawMinAlt, rawMaxAlt)
        } else {
            rawMinAlt to rawMaxAlt
        }
        return ResolvedSpatialSummary(startLatLng, endLatLng, maxDisplacement, maxDispLatLng, minAltitude, maxAltitude)
    }

    private fun resolvePhysiologySummary(
        snapshot: RawCursorSnapshot,
        batch: BatchMetadata,
        bSportType: BSportType,
        lookup: ExtremaLookup
    ): ResolvedPhysiologySummary {
        val avgPower = lookup.value(SensorType.POWER, ExtremaType.AVG)
        val maxPower = lookup.value(SensorType.POWER, ExtremaType.MAX)
        val hasPowerData = (avgPower != null && avgPower > 0.0) || (maxPower != null && maxPower > 0.0)
        val (minWPrimeBalKj, minWPrimeBalPct, isEmptyTankWarning) = resolveWPrimeBalSummary(
            rawMinWPrimeBalKj = lookup.value(SensorType.W_PRIME_BAL, ExtremaType.MIN),
            hasPowerData = hasPowerData
        )
        val aerobicSummary = resolveAerobicEfficiencySummary(
            powerEf = lookup.value(SensorType.POWER, ExtremaType.EFFICIENCY_FACTOR),
            powerDecouplingPct = lookup.value(SensorType.POWER, ExtremaType.AEROBIC_DECOUPLING),
            speedEf = lookup.value(SensorType.SPEED_mps, ExtremaType.EFFICIENCY_FACTOR),
            speedDecouplingPct = lookup.value(SensorType.SPEED_mps, ExtremaType.AEROBIC_DECOUPLING),
            avgHrBpm = lookup.value(SensorType.HR, ExtremaType.AVG),
            avgPowerWatts = avgPower,
            avgSpeedMps = lookup.value(SensorType.SPEED_mps, ExtremaType.AVG) ?: snapshot.avgSpeedMps,
            bSportType = bSportType
        )
        val athleteMetric = batch.athleteMetrics[snapshot.workoutId]
        val (effectiveFtpWatts, effectiveWeightKg) = TrainingLoadThresholdResolver.resolveEffectiveFtpAndWeight(
            context,
            snapshot.startTimeS,
            athleteMetric
        )
        val powerSummary = computePowerSummaryFromLookup(
            snapshot,
            lookup,
            avgPower,
            maxPower,
            effectiveFtpWatts,
            effectiveWeightKg
        )
        val resolvedLoad = TrainingLoadThresholdResolver.resolveForSnapshot(
            context,
            snapshot,
            bSportType,
            lookup.records,
            athleteMetric,
            effectiveFtpWatts
        )
        return ResolvedPhysiologySummary(
            minWPrimeBalKj = minWPrimeBalKj,
            minWPrimeBalPct = minWPrimeBalPct,
            isEmptyTankWarning = isEmptyTankWarning,
            aerobicSummary = aerobicSummary,
            powerSummary = powerSummary,
            trainingLoad = resolvedLoad
        )
    }

    private fun buildExtremaRows(bSportType: BSportType, lookup: ExtremaLookup): List<ExtremaDataRow> =
        buildWorkoutExtremaRows(context, sensorsToCheck, bSportType, lookup)

    /**
     * Resolves the authoritative maximum line distance (Apex) coordinate and value (`REQ-MAP-020`, `REQ-DAT-039.4`).
     */
    internal fun resolveAuthoritativeApex(
        workoutId: Long,
        startLatLng: LatLng?,
        mapPolyline: String,
        recordedMaxDisp: Double?,
        recordedApex: LatLng?,
        endLatLng: LatLng? = null
    ): Pair<Double?, LatLng?> = resolveAuthoritativeWorkoutApex(
        context = context,
        workoutSummariesDatabaseManager = workoutSummariesDatabaseManager,
        request = ApexReconcileRequest(
            workoutId = workoutId,
            startLatLng = startLatLng,
            mapPolyline = mapPolyline,
            recordedMaxDisp = recordedMaxDisp,
            recordedApex = recordedApex,
            endLatLng = endLatLng
        )
    )

    /**
     * Reconciles recorded altitude extrema against the authoritative decoded altitude stream
     * (`ATT-508`, `REQ-DAT-009`).
     */
    fun reconcileAltitudeExtrema(
        workoutId: Long,
        encodedAltitudes: String,
        recordedMin: Double?,
        recordedMax: Double?
    ): Pair<Double?, Double?> = reconcileWorkoutAltitudeExtrema(
        workoutSummariesDatabaseManager = workoutSummariesDatabaseManager,
        workoutId = workoutId,
        encodedAltitudes = encodedAltitudes,
        recordedMin = recordedMin,
        recordedMax = recordedMax
    )

    private fun resolveLocationName(latLng: LatLng?): String? = resolveWorkoutLocationName(
        context = context,
        knownLocationsDatabaseManager = knownLocationsDatabaseManager,
        knownLocationsRepository = knownLocationsRepository,
        latLng = latLng
    )

    private data class ResolvedSpatialSummary(
        val startLatLng: LatLng?,
        val endLatLng: LatLng?,
        val maxDisplacement: Double?,
        val maxDispLatLng: LatLng?,
        val minAltitude: Double?,
        val maxAltitude: Double?
    )

    private data class ResolvedPhysiologySummary(
        val minWPrimeBalKj: Double?,
        val minWPrimeBalPct: Double?,
        val isEmptyTankWarning: Boolean,
        val aerobicSummary: AerobicEfficiencySummary,
        val powerSummary: PowerTrainingSummary,
        val trainingLoad: ResolvedTrainingLoad?
    )
}
