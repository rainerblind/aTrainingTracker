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
import com.atrainingtracker.banalservice.BANALService.BANALServiceComm
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.canRefineWithCluster
import com.atrainingtracker.trainingtracker.database.refineIdentityWithCluster
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.MilestoneAutoNamingManager
import com.atrainingtracker.trainingtracker.database.WorkoutAutoNamingHelper
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.physiology.PowerOutlierClassifier
import com.atrainingtracker.trainingtracker.physiology.PowerOutlierInput
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.FootPodCalibrationSessionCoordinator
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.util.StreamSummaryCalculator
import com.google.android.gms.maps.model.LatLng
import java.util.EnumSet

/**
 * Stateless post-workout finalizer encapsulating the 7 independently fault-isolated live-session
 * finalization stages and commute/trainer classification previously hosted inline in
 * [TrackerService] (REQ-TRK-094.2, REQ-TRK-030.4, ATT-6034).
 *
 * Threading: Invoked off the Android Main Looper on `TrackerService.mDbExecutor`.
 * Persistence: Routes strictly through domain repositories (`WorkoutRepository`,
 * `KnownLocationsRepository`, `BANALServiceRepository`) with zero direct `*DatabaseManager` or
 * `Cursor` handles (`coding_standards.md` §2.5).
 */
object PostWorkoutFinalizer {
    private const val TAG = "PostWorkoutFinalizer"

    /**
     * Immutable input bundle for [finalizeLiveSession].
     *
     * Providers [knownLocationsRepositoryProvider], [activeSessionDeviceIdsProvider], and
     * [fallbackSportTypeIdProvider] are evaluated strictly lazily inside their respective
     * Stage 5 / Stage 6 `try/catch` blocks so eager setup never triggers SQLite, concurrency,
     * or binder errors outside fault isolation.
     */
    data class FinalizationInput @JvmOverloads constructor(
        val context: Context,
        val repository: WorkoutRepository,
        val knownLocationsRepositoryProvider: () -> KnownLocationsRepository,
        val banalService: BANALServiceComm?,
        val diagnosticCollector: WorkoutRecordingErrorCollector,
        val snapshot: TrackerService.BanalFinalizationSnapshot?,
        val workoutId: Long,
        val baseFileName: String?,
        val liveSession: LiveWorkoutSession,
        val effectiveAvgSpeed: Double,
        val effectiveAvgSpeedCalculable: Boolean,
        val effectiveDistanceTotalM: Double,
        val effectiveTimeActiveS: Int,
        val deferHrPhysiologyToPostProcessing: Boolean,
        val activeSessionDeviceIdsProvider: () -> Set<Long>,
        val fallbackSportTypeIdProvider: () -> Long,
        val importantSensorTypes: Set<SensorType>,
        val guessCommuteAndTrainerCallback: (Long) -> Unit,
        val debugLogging: Boolean = false,
        val deferMetadataToPostTrim: Boolean = false
    )

    /**
     * Untainted hardware/user sport hints captured in `TrackerService.endWorkout()` so post-trim
     * identity and cluster recomputation never inherits car-speed-inflated summary sport values
     * (`REQ-WKO-041.6`, `ATT-10073`).
     */
    data class PostTrimMetadataHints @JvmOverloads constructor(
        val banalSportType: BSportType = BSportType.UNKNOWN,
        val userSelectedSportType: BSportType? = null,
        val userSelectedSportTypeId: Long = -1L,
        val deferredFromEndWorkout: Boolean = false
    )

    @JvmStatic
    fun finalizeLiveSession(
        input: FinalizationInput
    ): MilestoneAutoNamingManager.MilestoneCelebrationData? {
        val context = input.context
        val repository = input.repository
        val banalService = input.banalService
        val diagnosticCollector = input.diagnosticCollector
        val snapshot = input.snapshot
        val workoutId = input.workoutId
        val baseFileName = input.baseFileName
        val liveSession = input.liveSession

        if (input.debugLogging) Log.i(TAG, "finalizeLiveSession for workout $workoutId")

        // 1. Finalize Map and Streams first so route geometry and profile streams are never lost
        // if downstream steps fail (REQ-TRK-030.4, REQ-STB-037.3)
        try {
            persistMapAndStreamsSafely(repository, workoutId, liveSession)
        } catch (t: Throwable) {
            Log.e(TAG, "finalizeLiveSession: Error persisting map polyline and elevation/distance streams", t)
            diagnosticCollector.record(
                DiagnosticStage.FINALIZE,
                t,
                "Error persisting map polyline and elevation/distance streams"
            )
        }

        val finalizedPowerAndLineSensors = EnumSet.noneOf(SensorType::class.java)

        // 2. Save START and END locations, Sensor Extrema, and Max Line Distance (REQ-TRK-030.4, REQ-STB-037.3)
        try {
            persistLocationsAndExtremaSafely(input, finalizedPowerAndLineSensors)
        } catch (t: Throwable) {
            Log.e(TAG, "finalizeLiveSession: Error persisting start/end locations and sensor extrema", t)
            diagnosticCollector.record(
                DiagnosticStage.FINALIZE,
                t,
                "Error persisting start/end locations and sensor extrema"
            )
        }

        // 3. Calculate and persist Efficiency Factor (EF), Aerobic Decoupling, and Power Training Metrics from recorded samples (REQ-UI-400.2, REQ-MIG-039.4)
        try {
            if (!baseFileName.isNullOrEmpty()) {
                val samples = repository.getPowerSpeedHrSamples(baseFileName)
                val powerSamples = samples.powerSamples
                val speedSamples = samples.speedSamples
                val hrSamples = samples.hrSamples
                if (powerSamples.isNotEmpty() || speedSamples.isNotEmpty() || hrSamples.isNotEmpty()) {
                    if (!input.deferHrPhysiologyToPostProcessing) {
                        val liveSport = if (snapshot != null && snapshot.bSportType != BSportType.UNKNOWN) {
                            snapshot.bSportType
                        } else {
                            banalService?.bSportType ?: BSportType.UNKNOWN
                        }
                        PostWorkoutPhysiologyRecomputer.computeAndPersistAerobicAndDynamics(
                            repository = repository,
                            workoutId = workoutId,
                            powerSamples = powerSamples,
                            speedSamples = speedSamples,
                            hrSamples = hrSamples,
                            bSportType = liveSport
                        )
                    }

                    // REQ-MIG-039.4 (ATT-3860 / ATT-3858): Calculate and persist session power training metrics (NP, IF, TSS, Work kJ, W/kg)
                    val sessionTimeMs = System.currentTimeMillis()
                    val effectiveFtp = SettingsDataStoreJavaHelper.resolveEffectiveFtpAt(context, sessionTimeMs)
                    val effectiveWeightKg = SettingsDataStoreJavaHelper.resolveEffectiveWeightKgAt(context, sessionTimeMs)
                    val ftpWattsObj = if (effectiveFtp != null && effectiveFtp > 0) effectiveFtp.toDouble() else null
                    val weightKgObj = if (effectiveWeightKg > 0.0f) effectiveWeightKg.toDouble() else null
                    val powerMetrics = PowerPhysiologyCalculator.computePowerTrainingMetrics(
                        powerSamples,
                        input.effectiveTimeActiveS,
                        ftpWattsObj,
                        weightKgObj
                    )
                    powerMetrics.normalizedPowerWatts?.let { np ->
                        repository.updateExtremaValue(workoutId, SensorType.NORMALIZED_POWER, ExtremaType.AVG, np, null)
                        repository.updateExtremaValue(workoutId, SensorType.NORMALIZED_POWER, ExtremaType.END, np, null)
                        finalizedPowerAndLineSensors.add(SensorType.NORMALIZED_POWER)
                    }
                    powerMetrics.intensityFactor?.let { ifVal ->
                        repository.updateExtremaValue(workoutId, SensorType.INTENSITY_FACTOR, ExtremaType.AVG, ifVal, null)
                        repository.updateExtremaValue(workoutId, SensorType.INTENSITY_FACTOR, ExtremaType.END, ifVal, null)
                        finalizedPowerAndLineSensors.add(SensorType.INTENSITY_FACTOR)
                    }
                    powerMetrics.tss?.let { tss ->
                        repository.updateExtremaValue(workoutId, SensorType.TSS, ExtremaType.AVG, tss, null)
                        repository.updateExtremaValue(workoutId, SensorType.TSS, ExtremaType.MAX, tss, null)
                        repository.updateExtremaValue(workoutId, SensorType.TSS, ExtremaType.END, tss, null)
                        finalizedPowerAndLineSensors.add(SensorType.TSS)
                    }
                    powerMetrics.workKj?.let { workKj ->
                        repository.updateExtremaValue(workoutId, SensorType.WORK_KJ, ExtremaType.AVG, workKj, null)
                        repository.updateExtremaValue(workoutId, SensorType.WORK_KJ, ExtremaType.MAX, workKj, null)
                        repository.updateExtremaValue(workoutId, SensorType.WORK_KJ, ExtremaType.END, workKj, null)
                        finalizedPowerAndLineSensors.add(SensorType.WORK_KJ)
                    }
                    powerMetrics.avgPowerToWeight?.let { avgWPerKg ->
                        repository.updateExtremaValue(workoutId, SensorType.POWER_TO_WEIGHT, ExtremaType.AVG, avgWPerKg, null)
                        finalizedPowerAndLineSensors.add(SensorType.POWER_TO_WEIGHT)
                    }
                    powerMetrics.maxPowerToWeight?.let { maxWPerKg ->
                        repository.updateExtremaValue(workoutId, SensorType.POWER_TO_WEIGHT, ExtremaType.MAX, maxWPerKg, null)
                        finalizedPowerAndLineSensors.add(SensorType.POWER_TO_WEIGHT)
                    }

                    // REQ-DAT-052.2 (ATT-9720): Persist full-window spike-filtered MMP peak benchmarks (5s, 1m, 5m, 20m)
                    val mmpPeaks = PowerPhysiologyCalculator.computeMmpPeakPowers(
                        powerSamplesWatts = powerSamples,
                        timestampsSec = samples.timestampsSec
                    )
                    for ((peakSensor, peakWatts) in mmpPeaks) {
                        repository.updateExtremaValue(workoutId, peakSensor, ExtremaType.MAX, peakWatts, null)
                        finalizedPowerAndLineSensors.add(peakSensor)
                    }

                    // REQ-DAT-053.7 (ATT-10641): Non-destructive workout-level Tier 1 hard outlier auto-exclusion
                    val avgHrBpm = hrSamples.mapNotNull { it?.takeIf { hr -> hr.isFinite() && hr > 0.0 } }
                        .takeIf { it.isNotEmpty() }?.average()
                    val hardOutlier = PowerOutlierClassifier.classifyHardOutlier(
                        PowerOutlierInput(
                            powerSamplesWatts = powerSamples,
                            peak1mWatts = mmpPeaks[SensorType.POWER_PEAK_1M],
                            peak5mWatts = mmpPeaks[SensorType.POWER_PEAK_5M],
                            peak20mWatts = mmpPeaks[SensorType.POWER_PEAK_20M],
                            activeDurationSec = input.effectiveTimeActiveS,
                            avgPowerWatts = powerMetrics.avgPowerWatts,
                            normalizedPowerWatts = powerMetrics.normalizedPowerWatts,
                            avgHrBpm = avgHrBpm
                        )
                    )
                    if (hardOutlier.isHardOutlier) {
                        repository.applyHardPowerOutlierIfNotOverridden(workoutId)
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "finalizeLiveSession: Could not compute Aerobic Efficiency / Decoupling or Power Training extrema", t)
            diagnosticCollector.record(
                DiagnosticStage.FINALIZE,
                t,
                "Could not compute Aerobic Efficiency / Decoupling or Power Training extrema"
            )
        }

        if (finalizedPowerAndLineSensors.isNotEmpty()) {
            try {
                repository.addAccumulatedSensorTypes(workoutId, finalizedPowerAndLineSensors)
            } catch (t: Throwable) {
                Log.w(TAG, "finalizeLiveSession: Could not upsert finalized sensor types", t)
            }
        }

        // 3b. Reconcile Laps.db v4 Running Dynamics averages from WorkoutSamples.db (REQ-FIL-075.3, ATT-10011)
        try {
            if (!baseFileName.isNullOrEmpty()) {
                repository.syncLapRunningDynamicsFromSamples(workoutId, baseFileName)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "finalizeLiveSession: Could not sync Laps.db Running Dynamics from samples", t)
        }

        var identity: EquipmentAndSportTypeDiscoveryManager.InferredIdentity? = null
        var celebrationData: MilestoneAutoNamingManager.MilestoneCelebrationData? = null

        if (!input.deferMetadataToPostTrim) {
            // Snapshot pre-Stage-5 custom-name state so Stage 5 auto-naming ("Hausrunde #4",
            // Lieblingsorte) does not cause Stage 6 Milestone evaluation to misclassify the
            // newly auto-named workout as user-customized (ATT-10914 Bounce 1/5).
            val preStage5CustomName = runCatching {
                val effectiveBaseName = baseFileName?.takeIf { it.isNotBlank() }
                    ?: repository.getWorkoutFileBaseName(workoutId)
                val currentName = repository.getWorkoutName(workoutId)
                currentName to isCustomWorkoutName(currentName, effectiveBaseName)
            }.getOrElse { null to false }
            val hasCustomWorkoutName = preStage5CustomName.second

            // 4. Guess Commute and Trainer (REQ-TRK-030.4)
            try {
                input.guessCommuteAndTrainerCallback(workoutId)
            } catch (t: Throwable) {
                Log.e(TAG, "finalizeLiveSession: Error in guessCommuteAndTrainer", t)
                diagnosticCollector.record(DiagnosticStage.FINALIZE, t, "Error in guessCommuteAndTrainer")
            }

            // 5. Identity Determination, Route Clustering & Auto-Naming (SCRUM-200, ATT-1398, REQ-TRK-030.4)
            try {
                identity = runLiveIdentityClusteringAndAutoNaming(
                    input = input,
                    hasCustomName = hasCustomWorkoutName,
                    preStage5Name = preStage5CustomName.first
                )
            } catch (t: Throwable) {
                Log.e(TAG, "finalizeLiveSession: Error in identity determination, clustering, or auto-naming", t)
                diagnosticCollector.record(
                    DiagnosticStage.FINALIZE,
                    t,
                    "Error in identity determination, clustering, or auto-naming"
                )
            }

            // 6. Milestone Workout Auto-Naming & First Jubilee Evaluation — fault-isolated from Stage 5 (REQ-WKO-044.3)
            try {
                if (!hasCustomWorkoutName) {
                    val resolvedIdentity = identity
                    val finalSportId = if (resolvedIdentity != null && resolvedIdentity.sportId > 0) {
                        resolvedIdentity.sportId
                    } else {
                        snapshot?.sportTypeId ?: input.fallbackSportTypeIdProvider()
                    }
                    val finalSportType =
                        if (resolvedIdentity != null && resolvedIdentity.bSportType != BSportType.UNKNOWN) {
                        resolvedIdentity.bSportType
                    } else if (snapshot != null && snapshot.bSportType != BSportType.UNKNOWN) {
                        snapshot.bSportType
                    } else {
                        banalService?.bSportType ?: BSportType.UNKNOWN
                    }
                    celebrationData = MilestoneAutoNamingManager.evaluateAndApplyMilestone(
                        context,
                        workoutId,
                        finalSportId,
                        finalSportType
                    )
                }
            } catch (t: Throwable) {
                Log.e(TAG, "finalizeLiveSession: Error evaluating milestone auto-naming", t)
                diagnosticCollector.record(DiagnosticStage.FINALIZE, t, "Error evaluating milestone auto-naming")
            }
        }

        // 7a. Persist Converged Wheel Circumferences & Foot Pod Factors (REQ-SEN-030.3, -040.4, -044.1)
        val targetEquipmentId = try {
            identity?.equipmentId?.takeIf { it > 0L }
                ?: runCatching { repository.getWorkoutDataDirect(workoutId)?.equipmentId }
                    .getOrNull()?.takeIf { it > 0L }
        } catch (_: Throwable) {
            null
        }
        try {
            BANALServiceRepository.getInstance(context).persistConvergedCircumferences(
                targetEquipmentId,
                System.currentTimeMillis()
            )
        } catch (t: Throwable) {
            Log.e(TAG, "finalizeLiveSession: Error persisting converged wheel circumferences", t)
            diagnosticCollector.record(
                DiagnosticStage.FINALIZE,
                t,
                "Error persisting converged wheel circumferences"
            )
        }
        try {
            FootPodCalibrationSessionCoordinator.getInstance(context).flushConvergedOnWorkoutEnd(
                workoutId = workoutId,
                workoutEquipmentId = targetEquipmentId,
                timestampMs = System.currentTimeMillis()
            )
        } catch (t: Throwable) {
            Log.e(TAG, "finalizeLiveSession: Error persisting converged foot pod calibration", t)
            diagnosticCollector.record(
                DiagnosticStage.FINALIZE,
                t,
                "Error persisting converged foot pod calibration"
            )
        }

        // 7b. Persist final diagnostic recording errors summary (REQ-TRK-053.2)
        try {
            val finalErrorJson = diagnosticCollector.toJson()
            if (finalErrorJson != null && workoutId > 0) {
                repository.updateRecordingErrors(workoutId, finalErrorJson)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "finalizeLiveSession: Error persisting diagnostic errors payload", t)
        }

        return celebrationData
    }

    @JvmStatic
    @JvmOverloads
    fun guessCommuteAndTrainer(
        repository: WorkoutRepository,
        workoutId: Long,
        debugLogging: Boolean = false,
        overrideEndLineDistance: Double? = null,
        resetWhenNeither: Boolean = false
    ) {
        if (debugLogging) Log.i(TAG, "guessCommuteAndTrainer")

        val distance = repository.getWorkoutDistance(workoutId)
        val maxLineDistance = repository.getExtremaValue(workoutId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX)
        val endLineDistance = overrideEndLineDistance
            ?: repository.getExtremaValue(workoutId, SensorType.LINE_DISTANCE_m, ExtremaType.END)

        var commute = false
        var trainer = false
        if (maxLineDistance != null) {
            if (distance != null && maxLineDistance < TrainingApplication.DISTANCE_TO_MAX_THRESHOLD_FOR_TRAINER) {
                trainer = true
            }
            if (endLineDistance != null && maxLineDistance < endLineDistance * TrainingApplication.DISTANCE_TO_MAX_RATIO_FOR_COMMUTE) {
                commute = true
            }
        } else {
            trainer = true
        }

        if (commute xor trainer) {
            repository.setCommuteAndTrainer(workoutId, commute, trainer)
        } else if (resetWhenNeither) {
            repository.setCommuteAndTrainer(workoutId, false, false)
        }
    }

    /**
     * Recomputes commute/trainer flags, identity arbitration, route cluster match, Lieblingsorte
     * auto-naming, and milestone evaluation strictly from persisted (trimmed) workout geometry and
     * metrics (`REQ-WKO-041.6`, `ATT-10073`).
     *
     * Guarded against clobbering a custom name or cluster already saved by the user in
     * `EditWorkoutScreen` before async post-processing finished, and idempotent against cluster
     * `hitCount` double-incrementing.
     */
    @JvmStatic
    @JvmOverloads
    @Suppress("LongParameterList")
    fun recomputeMetadataAfterTailTrim(
        context: Context,
        workoutId: Long,
        hints: PostTrimMetadataHints = PostTrimMetadataHints(),
        repository: WorkoutRepository = WorkoutRepository.getInstance(context),
        knownLocationsRepositoryProvider: () -> KnownLocationsRepository =
            { KnownLocationsRepository.getInstance(context) },
        discoveryManagerProvider: () -> EquipmentAndSportTypeDiscoveryManager =
            { EquipmentAndSportTypeDiscoveryManager.getInstance(context) },
        clusterEngineProvider: () -> WorkoutClusterEngine =
            { WorkoutClusterEngine.getInstance(context) },
        clusterRepositoryProvider: () -> WorkoutClusterRepository =
            { WorkoutClusterRepository.getInstance(context) }
    ) {
        PostTrimMetadataRecomputer.recompute(
            context = context,
            workoutId = workoutId,
            hints = hints,
            repository = repository,
            knownLocationsRepositoryProvider = knownLocationsRepositoryProvider,
            discoveryManagerProvider = discoveryManagerProvider,
            clusterEngineProvider = clusterEngineProvider,
            clusterRepositoryProvider = clusterRepositoryProvider
        )
    }

    private fun runLiveIdentityClusteringAndAutoNaming(
        input: FinalizationInput,
        hasCustomName: Boolean,
        preStage5Name: String?
    ): EquipmentAndSportTypeDiscoveryManager.InferredIdentity {
        val context = input.context
        val repository = input.repository
        val banalService = input.banalService
        val snapshot = input.snapshot
        val workoutId = input.workoutId
        val liveSession = input.liveSession

        val discoveryManager = EquipmentAndSportTypeDiscoveryManager.getInstance(context)
        val activeRemoteDeviceIds = resolveLiveActiveDeviceIds(input)
        val userSelectedSport = snapshot?.userSelectedSportType ?: banalService?.userSelectedBSportType
        val explicitUserSportId = resolveExplicitUserSportId(snapshot, banalService)
        val banalSportType = resolveLiveBanalSportType(snapshot, banalService)
        val effectiveMovingSummary = snapshot?.movingSpeedSummary ?: liveSession.movingSpeedSummary
        val identitySpeed = EquipmentAndSportTypeDiscoveryManager.resolveEffectiveSpeedForIdentity(
            userSelectedSport ?: banalSportType,
            input.effectiveAvgSpeed,
            effectiveMovingSummary
        )
        val resolvedIdentity = resolveLiveWorkoutIdentity(
            discoveryManager = discoveryManager,
            activeRemoteDeviceIds = activeRemoteDeviceIds,
            banalSportType = banalSportType,
            userSelectedSport = userSelectedSport,
            explicitUserSportId = explicitUserSportId,
            identitySpeed = identitySpeed
        )
        val startPosRaw = liveSession.startLatLng
        val endPosRaw = liveSession.lastLatLng
        val maxDispPos = repository.getExtremaPosition(workoutId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX)

        return if (startPosRaw != null && endPosRaw != null && maxDispPos != null) {
            val engine = WorkoutClusterEngine.getInstance(context)
            val candidateSports = resolveCandidateSportsForCluster(
                discoveryManager, userSelectedSport, resolvedIdentity, banalSportType, identitySpeed
            )
            val suggestion = queryClusterSuggestion(
                repository, engine, workoutId, startPosRaw, endPosRaw, maxDispPos,
                input.effectiveDistanceTotalM, candidateSports,
                resolveWorkoutPolyline(liveSession, repository, workoutId)
            )
            applyLiveClusterOrAutoName(
                input, discoveryManager, engine, resolvedIdentity, explicitUserSportId,
                banalSportType, suggestion, startPosRaw, endPosRaw, hasCustomName, preStage5Name
            )
        } else {
            repository.applyInferredIdentity(workoutId, resolvedIdentity)
            resolvedIdentity
        }
    }

    private fun resolveExplicitUserSportId(
        snapshot: TrackerService.BanalFinalizationSnapshot?,
        banalService: BANALServiceComm?
    ): Long = snapshot?.explicitUserSelectedSportTypeId?.takeIf { it > 0L }
        ?: runCatching { banalService?.explicitUserSelectedSportTypeId ?: -1L }.getOrDefault(-1L)

    @Suppress("LongParameterList")
    private fun resolveLiveWorkoutIdentity(
        discoveryManager: EquipmentAndSportTypeDiscoveryManager,
        activeRemoteDeviceIds: Set<Long>,
        banalSportType: BSportType,
        userSelectedSport: BSportType?,
        explicitUserSportId: Long,
        identitySpeed: Double
    ): EquipmentAndSportTypeDiscoveryManager.InferredIdentity = when {
        explicitUserSportId > 0L ->
            discoveryManager.inferIdentityFromSport(explicitUserSportId).copy(isHighConfidence = true)
        userSelectedSport != null ->
            discoveryManager.resolveIdentityForLockedBaseSport(
                activeRemoteDeviceIds, userSelectedSport, identitySpeed
            )
        else ->
            discoveryManager.resolveIdentity(activeRemoteDeviceIds, banalSportType, identitySpeed)
    }

    private fun resolveLiveActiveDeviceIds(input: FinalizationInput): Set<Long> {
        val snapshot = input.snapshot
        val banalService = input.banalService
        return when {
            snapshot != null && snapshot.activeRemoteDeviceIds.isNotEmpty() -> snapshot.activeRemoteDeviceIds
            banalService != null -> HashSet(banalService.databaseIdsOfActiveRemoteDevices)
            else -> HashSet(input.activeSessionDeviceIdsProvider())
        }
    }

    private fun resolveLiveBanalSportType(
        snapshot: TrackerService.BanalFinalizationSnapshot?,
        banalService: BANALServiceComm?
    ): BSportType = if (snapshot != null && snapshot.bSportType != BSportType.UNKNOWN) {
        snapshot.bSportType
    } else {
        banalService?.bSportType ?: BSportType.UNKNOWN
    }

    /**
     * Returns true when [currentName] represents an explicit user-customized workout title
     * rather than a null/blank value or the unedited auto-generated [fileBaseName].
     */
    internal fun isCustomWorkoutName(currentName: String?, fileBaseName: String?): Boolean {
        val trimmedCurrent = currentName?.trim()
        if (trimmedCurrent.isNullOrEmpty()) return false
        return trimmedCurrent != fileBaseName?.trim()
    }

    @Suppress("LongParameterList")
    private fun applyLiveClusterOrAutoName(
        input: FinalizationInput,
        discoveryManager: EquipmentAndSportTypeDiscoveryManager,
        engine: WorkoutClusterEngine,
        resolvedIdentity: EquipmentAndSportTypeDiscoveryManager.InferredIdentity,
        explicitUserSportId: Long,
        banalSportType: BSportType,
        suggestion: com.atrainingtracker.trainingtracker.database.WorkoutCluster?,
        startPosRaw: LatLng,
        endPosRaw: LatLng,
        hasCustomName: Boolean,
        preStage5Name: String?
    ): EquipmentAndSportTypeDiscoveryManager.InferredIdentity {
        val context = input.context
        val repository = input.repository
        val workoutId = input.workoutId
        val workoutMethod = repository.getWorkoutMethod(workoutId)
        val isGuidedHrvTest = "GUIDED_STEP" == workoutMethod || "GUIDED_RAMP" == workoutMethod
        val currentName = preStage5Name ?: repository.getWorkoutName(workoutId)
        val fileBaseName = input.baseFileName?.takeIf { it.isNotBlank() }
            ?: repository.getWorkoutFileBaseName(workoutId)
        val existingClusterId = repository.getWorkoutClusterId(workoutId)
        if (suggestion != null) {
            return applyLiveClusterMatch(
                context = context,
                repository = repository,
                discoveryManager = discoveryManager,
                engine = engine,
                workoutId = workoutId,
                resolvedIdentity = resolvedIdentity,
                explicitUserSportId = explicitUserSportId,
                suggestion = suggestion,
                isGuidedHrvTest = isGuidedHrvTest,
                currentName = currentName,
                hasCustomName = hasCustomName,
                existingClusterId = existingClusterId
            )
        } else {
            if (existingClusterId <= 0L) {
                repository.applyInferredIdentity(workoutId, resolvedIdentity)
            }
            if (!isGuidedHrvTest && !hasCustomName && existingClusterId <= 0L) {
                val resolvedSport = resolvedIdentity.bSportType.takeIf { it != BSportType.UNKNOWN } ?: banalSportType
                applyLieblingsorteAutoName(
                    context, repository, engine, input.knownLocationsRepositoryProvider,
                    workoutId, resolvedSport, startPosRaw, endPosRaw, input.effectiveDistanceTotalM,
                    fileBaseName
                )
            }
            return resolvedIdentity
        }
    }

    @Suppress("LongParameterList")
    private fun applyLiveClusterMatch(
        context: Context,
        repository: WorkoutRepository,
        discoveryManager: EquipmentAndSportTypeDiscoveryManager,
        engine: WorkoutClusterEngine,
        workoutId: Long,
        resolvedIdentity: EquipmentAndSportTypeDiscoveryManager.InferredIdentity,
        explicitUserSportId: Long,
        suggestion: com.atrainingtracker.trainingtracker.database.WorkoutCluster,
        isGuidedHrvTest: Boolean,
        currentName: String?,
        hasCustomName: Boolean,
        existingClusterId: Long
    ): EquipmentAndSportTypeDiscoveryManager.InferredIdentity {
        return if (existingClusterId > 0L) {
            resolvedIdentity
        } else if (resolvedIdentity.isHighConfidence) {
            val effectiveIdentity = if (resolvedIdentity.canRefineWithCluster(suggestion, explicitUserSportId)) {
                discoveryManager.refineIdentityWithCluster(resolvedIdentity, suggestion, explicitUserSportId)
            } else {
                resolvedIdentity
            }
            if (!isGuidedHrvTest && !hasCustomName) {
                val autoName = WorkoutClusterEngine.formatClusterWorkoutName(
                    context, suggestion.name, suggestion.hitCount + 1, suggestion.hasCounter
                )
                repository.updateWorkoutName(workoutId, autoName)
            }
            repository.updateWorkoutClusterId(workoutId, suggestion.id)
            repository.applyInferredIdentity(workoutId, effectiveIdentity)
            effectiveIdentity
        } else {
            if (hasCustomName) {
                engine.assignClusterToWorkout(context, workoutId, suggestion.id, false, currentName)
            } else {
                engine.assignClusterToWorkout(context, workoutId, suggestion.id)
            }
            resolvedIdentity
        }
    }

    internal fun resolveCandidateSportsForCluster(
        discoveryManager: EquipmentAndSportTypeDiscoveryManager,
        userSelectedSport: BSportType?,
        resolvedIdentity: EquipmentAndSportTypeDiscoveryManager.InferredIdentity,
        banalSportType: BSportType,
        identitySpeed: Double
    ): Set<BSportType> = if (userSelectedSport != null) {
        // Tier 1: User Pre-Selection Sovereignty (Option A — including explicit OTHER/UNKNOWN)
        setOf(userSelectedSport)
    } else if (resolvedIdentity.isHighConfidence) {
        // Tier 2: Dedicated Hardware Sensor Sovereignty (REQ-SET-030)
        setOf(resolvedIdentity.bSportType)
    } else {
        // Tier 3: Speed-Based Multi-Sport Candidate Set
        discoveryManager.getCandidateBSportTypes(banalSportType, identitySpeed)
    }

    @Suppress("LongParameterList")
    internal fun queryClusterSuggestion(
        repository: WorkoutRepository,
        engine: WorkoutClusterEngine,
        workoutId: Long,
        startPos: LatLng,
        endPos: LatLng,
        apexPos: LatLng,
        distanceM: Double,
        candidateSports: Set<BSportType>,
        workoutPolyline: List<LatLng>?
    ): com.atrainingtracker.trainingtracker.database.WorkoutCluster? {
        val minAltPos = repository.getExtremaPosition(workoutId, SensorType.ALTITUDE, ExtremaType.MIN)
        val maxAltPos = repository.getExtremaPosition(workoutId, SensorType.ALTITUDE, ExtremaType.MAX)
        val hasAltPair = minAltPos != null && maxAltPos != null
        val minAltValue = if (hasAltPair) {
            repository.getExtremaValue(workoutId, SensorType.ALTITUDE, ExtremaType.MIN)
        } else {
            null
        }
        val maxAltValue = if (hasAltPair) {
            repository.getExtremaValue(workoutId, SensorType.ALTITUDE, ExtremaType.MAX)
        } else {
            null
        }
        return engine.suggestCluster(
            startPos,
            endPos,
            apexPos,
            distanceM,
            null,
            candidateSports,
            minAltPos,
            maxAltPos,
            null,
            TrainingApplication.getClusterScoreThreshold().toDouble(),
            workoutPolyline,
            minAltValue,
            maxAltValue
        )
    }

    @Suppress("LongParameterList")
    internal fun applyLieblingsorteAutoName(
        context: Context,
        repository: WorkoutRepository,
        engine: WorkoutClusterEngine,
        knownLocationsRepositoryProvider: () -> KnownLocationsRepository,
        workoutId: Long,
        resolvedSport: BSportType,
        startPos: LatLng,
        endPos: LatLng,
        distanceTotalM: Double,
        fileBaseName: String? = null
    ) {
        val currentName = repository.getWorkoutName(workoutId)
        val effectiveBaseName = fileBaseName ?: repository.getWorkoutFileBaseName(workoutId)
        if (isCustomWorkoutName(currentName, effectiveBaseName)) {
            return
        }
        val knownLocationsRepo = knownLocationsRepositoryProvider()
        val startLoc = knownLocationsRepo.getMyLocation(startPos)
        val endLoc = knownLocationsRepo.getMyLocation(endPos)
        val endpointDist = engine.distanceBetween(startPos, endPos)
        val autoName = WorkoutAutoNamingHelper.generateWorkoutName(
            context,
            resolvedSport,
            startLoc,
            endLoc,
            endpointDist,
            distanceTotalM
        )
        if (!autoName.isNullOrBlank()) {
            repository.updateWorkoutName(workoutId, autoName)
        }
    }

    private fun persistMapAndStreamsSafely(repo: WorkoutRepository, id: Long, session: LiveWorkoutSession) {
        val raw = session.rawLatLngs
        val pts = if (raw == null || raw.isEmpty()) session.sampledLatLngs else raw
        val poly = StreamSummaryCalculator.encodePolyline(
            pts, StreamSummaryCalculator.DEFAULT_POLYLINE_SIMPLIFY_TOLERANCE_M
        ) ?: ""
        val alt = StreamSummaryCalculator.encodeDoubleStreamOrEmpty(session.sampledAltitudes)
        val dist = StreamSummaryCalculator.encodeDoubleStreamOrEmpty(session.sampledDistances)
        if (!session.isAnyStreamRehydrateDegraded()) {
            repo.updateMapAndStreams(id, poly, alt, dist)
        } else {
            // REQ-STB-037.3: Fail-closed when streams failed rehydration — never overwrite non-empty persisted data
            repo.getEncodedStreams(id)?.let { existing ->
                val ep = existing.mapPolyline ?: ""
                val ea = existing.altitudeStream ?: ""
                val ed = existing.distanceStream ?: ""
                val fp = resolveDegradedStream(session.isPolylineRehydrateDegraded(), ep, poly)
                val fa = resolveDegradedStream(session.isAltitudeRehydrateDegraded(), ea, alt)
                val fd = resolveDegradedStream(session.isDistanceRehydrateDegraded(), ed, dist)
                if (fp != ep || fa != ea || fd != ed) repo.updateMapAndStreams(id, fp, fa, fd)
            }
        }
    }

    private fun resolveDegradedStream(degraded: Boolean, persisted: String, computed: String): String =
        if (degraded && persisted.isNotEmpty()) persisted else computed

    private fun persistLocationsAndExtremaSafely(input: FinalizationInput, finalized: EnumSet<SensorType>) {
        val repo = input.repository
        val id = input.workoutId
        val session = input.liveSession
        val extDeg = session.isExtremaRehydrateDegraded()
        val polyDeg = session.isPolylineRehydrateDegraded()
        val existing = if (extDeg || polyDeg) loadPersistedExtremaValues(repo, id) else emptyMap()

        val startPos = session.startLatLng
        val endPos = session.lastLatLng
        persistStartEndLocations(repo, id, startPos, endPos, extDeg, existing)

        val blockLineDist = (extDeg || polyDeg) && existing.containsKey(SensorType.LINE_DISTANCE_m to ExtremaType.MAX)
        for ((sensor, stats) in session.sensorStats) {
            if (stats != null) persistSensorStats(input, sensor, stats, endPos, extDeg, blockLineDist, existing)
        }

        // REQ-MAP-020 (ATT-528), REQ-SET-097 (ATT-5899): Non-degenerate elliptical apex calculation
        val sampled = session.sampledLatLngs
        if (!blockLineDist && startPos != null && !sampled.isNullOrEmpty()) {
            val apex = WorkoutClusterEngine.getInstance(input.context).findApexFromPoints(startPos, sampled, endPos)
            val maxDisp = WorkoutClusterEngine.distanceBetween(startPos, apex).toDouble()
            repo.updateExtremaValue(id, SensorType.LINE_DISTANCE_m, ExtremaType.MAX, maxDisp, apex)
            finalized.add(SensorType.LINE_DISTANCE_m)
        }
    }

    @Suppress("LongParameterList")
    private fun persistStartEndLocations(
        repo: WorkoutRepository,
        id: Long,
        startPos: LatLng?,
        endPos: LatLng?,
        extDeg: Boolean,
        existing: Map<Pair<SensorType, ExtremaType>, Double>
    ) {
        val hasStart = extDeg && (existing.containsKey(SensorType.LATITUDE to ExtremaType.START) ||
            existing.containsKey(SensorType.LONGITUDE to ExtremaType.START))
        if (startPos != null && !hasStart) {
            repo.updateExtremaValue(id, SensorType.LATITUDE, ExtremaType.START, startPos.latitude, startPos)
            repo.updateExtremaValue(id, SensorType.LONGITUDE, ExtremaType.START, startPos.longitude, startPos)
        }
        if (endPos != null) {
            repo.updateExtremaValue(id, SensorType.LATITUDE, ExtremaType.END, endPos.latitude, endPos)
            repo.updateExtremaValue(id, SensorType.LONGITUDE, ExtremaType.END, endPos.longitude, endPos)
        }
    }

    @Suppress("LongParameterList", "CyclomaticComplexMethod")
    private fun persistSensorStats(
        input: FinalizationInput,
        sensor: SensorType,
        stats: LiveWorkoutSession.RunningStats,
        endPos: LatLng?,
        extDeg: Boolean,
        blockLineDist: Boolean,
        existing: Map<Pair<SensorType, ExtremaType>, Double>
    ) {
        val repo = input.repository
        val id = input.workoutId
        if (stats.min.isFinite() && stats.min != Double.MAX_VALUE) {
            val prevMin = existing[sensor to ExtremaType.MIN]
            if (!extDeg || prevMin == null || stats.min < prevMin) {
                repo.updateExtremaValue(id, sensor, ExtremaType.MIN, stats.min, stats.minPos)
            }
        }
        if (stats.max.isFinite() && stats.max != -Double.MAX_VALUE) {
            val blocked = sensor == SensorType.LINE_DISTANCE_m && blockLineDist
            val prevMax = existing[sensor to ExtremaType.MAX]
            val improves = !extDeg || prevMax == null || stats.max > prevMax
            if (!blocked && improves) repo.updateExtremaValue(id, sensor, ExtremaType.MAX, stats.max, stats.maxPos)
        }
        val keepAvg = extDeg && existing.containsKey(sensor to ExtremaType.AVG)
        if (input.importantSensorTypes.contains(sensor) && !keepAvg) {
            val avg = if (sensor == SensorType.SPEED_mps && input.effectiveAvgSpeedCalculable) {
                input.effectiveAvgSpeed
            } else {
                stats.average
            }
            if (avg.isFinite()) {
                val count = stats.count.takeIf { it > 0 }
                repo.updateExtremaValue(id, sensor, ExtremaType.AVG, avg, null, count)
            }
        }
        val keepEnd = extDeg && existing.containsKey(sensor to ExtremaType.END)
        val finiteWPrime = sensor == SensorType.W_PRIME_BAL && stats.count > 0 && stats.last.isFinite()
        if (finiteWPrime && !keepEnd) repo.updateExtremaValue(id, sensor, ExtremaType.END, stats.last, endPos)
    }

    private fun loadPersistedExtremaValues(
        repo: WorkoutRepository,
        id: Long
    ): Map<Pair<SensorType, ExtremaType>, Double> = repo.getExtremaForWorkouts(listOf(id))
        .mapNotNull { rec ->
            val s = rec.sensorType
            val t = rec.extremaType
            if (s != null && t != null && rec.value.isFinite()) (s to t) to rec.value else null
        }.toMap()

    private fun resolveWorkoutPolyline(
        liveSession: LiveWorkoutSession,
        repository: WorkoutRepository,
        workoutId: Long
    ): List<LatLng>? {
        val sampled = liveSession.sampledLatLngs
        if (!sampled.isNullOrEmpty()) return sampled
        return StreamSummaryCalculator.decodePolylineOrNull(repository.getWorkoutPolyline(workoutId))
            ?: liveSession.rawLatLngs?.takeIf { it.isNotEmpty() }
    }
}
