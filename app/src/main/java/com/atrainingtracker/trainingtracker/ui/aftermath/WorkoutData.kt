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

import androidx.compose.runtime.Immutable
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.CardioPowerDynamicsRecord
import com.atrainingtracker.trainingtracker.database.ClusterWorkoutSnapshot
import com.atrainingtracker.trainingtracker.database.CorridorWorkoutInput
import com.atrainingtracker.trainingtracker.database.WorkoutSource
import com.atrainingtracker.trainingtracker.database.WorkoutSummaryUpdate
import com.atrainingtracker.trainingtracker.helpers.PhotoOverlayWorkoutInfo
import com.atrainingtracker.trainingtracker.settings.FilterableWorkout
import com.atrainingtracker.trainingtracker.physiology.PowerOutlierState
import com.atrainingtracker.trainingtracker.physiology.ResolvedTrainingLoad
import com.atrainingtracker.trainingtracker.repositories.DeletableWorkoutSnapshot
import com.atrainingtracker.trainingtracker.repositories.ExportableWorkoutSnapshot
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvProtocolType
import com.atrainingtracker.trainingtracker.ui.components.export.ExportStatusGroupData
import com.atrainingtracker.trainingtracker.ui.components.workoutdescription.DescriptionData
import com.atrainingtracker.trainingtracker.ui.components.workoutdetails.WorkoutDetailsData
import com.atrainingtracker.trainingtracker.ui.components.workoutextrema.ExtremaData
import com.atrainingtracker.trainingtracker.ui.components.workoutextrema.ExtremaDataRow
import com.atrainingtracker.trainingtracker.ui.components.workoutheader.WorkoutHeaderData
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import java.time.LocalDateTime

/**
 * A composite data class that represents all data needed for a single row in the workout list.
 * It holds the raw data AND the structured data for each component.
 */
data class WorkoutDataClassic(
    // --- Raw Data (Primary Key) ---
    val id: Long,
    val fileBaseName: String?,
    val activeTime: Long,

    // --- Composed Component Data ---
    val sportData: SportData,
    val equipmentData: EquipmentData,
    val headerData: WorkoutHeaderData,
    val detailsData: WorkoutDetailsData,
    val descriptionData: DescriptionData,
    val extremaData: ExtremaData,
    val trackPoints: List<PathPoint>,
    val exportStatuses: List<ExportStatusGroupData>
)

data class WorkoutDataWithTrack(
    val workoutData: WorkoutData?,
    val trackPoints: List<PathPoint>,
    val markers: List<com.atrainingtracker.trainingtracker.ui.map.LocationMarker> = emptyList()
)

// TODO: move the methods to update redundant data to here???

@Immutable
data class WorkoutData(
    // --- 1. Raw Data (The "Source of Truth") ---
    override val id: Long,
    override val finished: Boolean,
    override val fileBaseName: String?,
    override val workoutName: String,
    override val sportId: Long,
    override val sportName: String,
    override val bSportType: BSportType,
    override val startTimeS: Long,
    override val formattedDate: String,
    val formattedTime: String,
    override val localDateTime: LocalDateTime,
    override val equipmentName: String?,
    override val equipmentId: Long,
    override val commute: Boolean,
    override val trainer: Boolean,
    override val race: Boolean = false,
    override val epic: Boolean = false,
    override val excludeFromPrs: Boolean = false,
    override val powerOutlierState: PowerOutlierState = PowerOutlierState.NONE,
    override val source: WorkoutSource = WorkoutSource.TRACKED,
    override val mapPolyline: String,
    val encodedAltitudes: String,
    val encodedDistances: String,

    override val uploadToStrava: Int, // -1: check prefs, 0: no, 1: yes

    override val totalDistance: Double,
    val maxDisplacement: Double?,
    override val activeTimeSec: Long,
    override val totalTimeSec: Long,
    override val avgSpeedMps: Double,
    override val ascentMeters: Long,
    val descentMeters: Long,
    val minAltitude: Double?,
    val maxAltitude: Double?,
    val minAltitudeLatLng: LatLng? = null,
    val maxAltitudeLatLng: LatLng? = null,
    val maxDisplacementLatLng: LatLng? = null,
    override val startLatLng: LatLng? = null,
    val endLatLng: LatLng? = null,

    override val description: String?,
    override val goal: String?,
    override val method: String?,
    override val calories: Int? = null,

    val stravaSportName: String?,

    val stravaActivityData: String? = null,
    val recordingErrors: String? = null,
    override val rpe: Int? = null,
    override val feel: Int? = null,
    val polarSyncPending: Boolean = false,
    val polarDeviceId: String? = null,
    val polarExerciseId: String? = null,
    val polarExpectedStartMs: Long = 0L,
    val polarExpectedEndMs: Long = 0L,
    override val clusterId: Long = -1,
    val clusterName: String? = null,
    val startLocationName: String? = null,
    val endLocationName: String? = null,

    // --- 2. Persisted Spatial Bounds (ATT-352) ---
    override val minLat: Double? = null,
    override val minLng: Double? = null,
    override val maxLat: Double? = null,
    override val maxLng: Double? = null,

    // --- 2b. Anaerobic Battery (W'bal), Aerobic Efficiency & Power Training Summary (REQ-UI-399.3, REQ-UI-400.3, REQ-UI-402.1) ---
    val minWPrimeBalKj: Double? = null,
    val minWPrimeBalPct: Double? = null,
    val isEmptyTankWarning: Boolean = false,
    val efficiencyFactor: Double? = null,
    val aerobicDecouplingPct: Double? = null,
    val isPowerBasedEfficiency: Boolean = true,
    val isAerobicDecouplingHighDrift: Boolean = false,
    override val normalizedPowerWatts: Double? = null,
    val intensityFactor: Double? = null,
    val tss: Double? = null,
    val trainingLoad: ResolvedTrainingLoad? = null,
    val workKj: Double? = null,
    val avgPowerToWeight: Double? = null,
    val maxPowerToWeight: Double? = null,
    val variabilityIndex: Double? = null,
    val cardioPowerDynamics: CardioPowerDynamicsRecord? = null,
    val radarTrafficSummary: RadarTrafficSummary? = null,
    val runningDynamicsSummary: RunningDynamicsSummary? = null,
    val pedalPowerBalanceSummary: PedalPowerBalanceSummary? = null,
    val dfaA1FreshBaseline: Double? = null,
    val dfaA1LateMean: Double? = null,
    val dfaA1DurabilityDriftPct: Double? = null,
    val protocolType: HrvProtocolType = resolveProtocolType(method, goal, description, workoutName),

    // --- 3. Heavy/Live Data ---
    val exportStatuses: List<ExportStatusGroupData> = emptyList(),
    val extremaRows: List<ExtremaDataRow> = emptyList(),
    val laps: List<LapData> = emptyList(),

    // Per-workout transient Health Connect sync flag (REQ-REV-014.1 / ATT-7669)
    override val syncToHealthConnect: Boolean? = null
) : WorkoutSummaryUpdate,
    CorridorWorkoutInput,
    DeletableWorkoutSnapshot,
    ExportableWorkoutSnapshot,
    PhotoOverlayWorkoutInfo,
    FilterableWorkout {

    override fun toClusterWorkoutSnapshot(): ClusterWorkoutSnapshot = ClusterWorkoutSnapshot(
        id = id,
        finished = finished,
        clusterId = clusterId,
        sportId = sportId,
        workoutName = workoutName,
        totalDistance = totalDistance,
        startTimeS = startTimeS,
        mapPolyline = mapPolyline,
        startLatLng = startLatLng,
        endLatLng = endLatLng,
        maxDisplacementLatLng = maxDisplacementLatLng,
        minLat = minLat,
        minLng = minLng,
        maxLat = maxLat,
        maxLng = maxLng,
        minAltitudeLatLng = minAltitudeLatLng,
        maxAltitudeLatLng = maxAltitudeLatLng
    )

    // --- 3. Computed Component Properties ---
    // These replace the previous nested constructor objects.
    // They are computed on-demand, keeping the data class "flat".

    val headerData: WorkoutHeaderData
        get() = WorkoutHeaderData(
            workoutName = workoutName,
            sportName = sportName,
            bSportType = bSportType,
            startTimeS = startTimeS,
            finished = finished,
            formattedDate = formattedDate,
            formattedTime = formattedTime,
            equipmentName = equipmentName,
            commute = commute,
            trainer = trainer,
            race = race,
            epic = epic,
            source = source,
            uploadToStrava = uploadToStrava,
            stravaSportName = stravaSportName,
            clusterId = clusterId,
            clusterName = clusterName,
            startLocationName = startLocationName,
            endLocationName = endLocationName,
            recordingErrors = recordingErrors,
            fileBaseName = fileBaseName
        )


    val detailsData: WorkoutDetailsData
        get() = WorkoutDetailsData(
            totalDistance = totalDistance,
            activeTimeSec = activeTimeSec,
            totalTimeSec = totalTimeSec,
            avgSpeedMps = avgSpeedMps,
            bSportType = bSportType,
            ascentMeters = ascentMeters,
            descentMeters = descentMeters,
            maxDisplacement = maxDisplacement,
            minWPrimeBalKj = minWPrimeBalKj,
            minWPrimeBalPct = minWPrimeBalPct,
            isEmptyTankWarning = isEmptyTankWarning,
            efficiencyFactor = efficiencyFactor,
            aerobicDecouplingPct = aerobicDecouplingPct,
            isPowerBasedEfficiency = isPowerBasedEfficiency,
            isAerobicDecouplingHighDrift = isAerobicDecouplingHighDrift,
            normalizedPowerWatts = normalizedPowerWatts,
            intensityFactor = intensityFactor,
            tss = tss,
            trainingLoad = trainingLoad,
            workKj = workKj,
            avgPowerToWeight = avgPowerToWeight,
            maxPowerToWeight = maxPowerToWeight,
            variabilityIndex = variabilityIndex,
            cardioPowerDynamics = cardioPowerDynamics,
            pedalPowerBalanceSummary = pedalPowerBalanceSummary
        )

    val descriptionData: DescriptionData
        get() = DescriptionData(
            description = description,
            goal = goal,
            method = method
        )

    val extremaData: ExtremaData
        get() = ExtremaData(
            dataRows = extremaRows,
            workoutId = id
        )

    /**
     * Determines whether this workout represents a point-to-point (A->B) route rather than a closed loop (REQ-SET-097.5, ATT-7315).
     */
    val isPointToPoint: Boolean
        get() = if (startLatLng != null && endLatLng != null) {
            com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine.distanceBetween(startLatLng, endLatLng) >= 150f
        } else false

    companion object {
        fun resolveProtocolType(
            method: String?,
            goal: String?,
            description: String?,
            workoutName: String?
        ): HrvProtocolType {
            val combined = "${workoutName.orEmpty()} ${method.orEmpty()} ${goal.orEmpty()} ${description.orEmpty()}"
            return when {
                combined.contains("GUIDED_STEP", ignoreCase = true) ||
                combined.contains("Step Test", ignoreCase = true) -> HrvProtocolType.GUIDED_STEP

                combined.contains("GUIDED_RAMP", ignoreCase = true) ||
                combined.contains("Ramp Test", ignoreCase = true) -> HrvProtocolType.GUIDED_RAMP

                else -> HrvProtocolType.FREE_WORKOUT
            }
        }
    }
}