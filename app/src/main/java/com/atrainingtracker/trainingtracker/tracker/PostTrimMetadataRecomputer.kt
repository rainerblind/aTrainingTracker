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
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.raw.RawSensorSidecarFiles
import com.atrainingtracker.banalservice.odometry.MovingSpeedHistogram
import com.atrainingtracker.banalservice.odometry.MovingSpeedSummary
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.canRefineWithCluster
import com.atrainingtracker.trainingtracker.database.refineIdentityWithCluster
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.MilestoneAutoNamingManager
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.database.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository
import com.atrainingtracker.trainingtracker.tracker.PostWorkoutFinalizer.PostTrimMetadataHints
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.util.StreamSummaryCalculator
import com.google.android.gms.maps.model.LatLng

/**
 * Recomputes post-trim workout metadata (commute/trainer flags, hardware/speed sport identity,
 * route cluster match without double-incrementing `hitCount`, Lieblingsorte auto-naming, and
 * milestone evaluation) strictly from persisted trimmed workout geometry and metrics
 * (`REQ-WKO-041.6`, `ATT-10073`).
 */
internal object PostTrimMetadataRecomputer {

    private const val TAG = "PostTrimMetaRecomp"

    @Suppress("LongParameterList", "TooGenericExceptionCaught")
    fun recompute(
        context: Context,
        workoutId: Long,
        hints: PostTrimMetadataHints,
        repository: WorkoutRepository,
        knownLocationsRepositoryProvider: () -> KnownLocationsRepository,
        discoveryManagerProvider: () -> EquipmentAndSportTypeDiscoveryManager,
        clusterEngineProvider: () -> WorkoutClusterEngine,
        clusterRepositoryProvider: () -> WorkoutClusterRepository
    ) {
        val startPos = repository.getExtremaPosition(workoutId, SensorType.LATITUDE, ExtremaType.START)
        val endPos = repository.getExtremaPosition(workoutId, SensorType.LATITUDE, ExtremaType.END)
        val fileBaseName = repository.getWorkoutFileBaseName(workoutId) ?: repository.getBaseFileName(workoutId)
        val currentName = repository.getWorkoutName(workoutId)
        val workoutMethod = repository.getWorkoutMethod(workoutId)
        val isGuidedHrvTest = "GUIDED_STEP" == workoutMethod || "GUIDED_RAMP" == workoutMethod
        val userAlreadySavedCustomName = hints.deferredFromEndWorkout &&
            !currentName.isNullOrBlank() &&
            currentName != fileBaseName
        val canUpdateAutoName = !isGuidedHrvTest && !userAlreadySavedCustomName

        recomputeCommuteAndTrainer(repository, workoutId, startPos, endPos)

        val resolvedIdentity = try {
            recomputeIdentityClusterAndName(
                context = context,
                workoutId = workoutId,
                hints = hints,
                repository = repository,
                knownLocationsRepositoryProvider = knownLocationsRepositoryProvider,
                discoveryManagerProvider = discoveryManagerProvider,
                clusterEngineProvider = clusterEngineProvider,
                startPos = startPos,
                endPos = endPos,
                fileBaseName = fileBaseName,
                currentName = currentName,
                canUpdateAutoName = canUpdateAutoName
            )
        } catch (t: Throwable) {
            safeLogError("Error recomputing identity/cluster/name for $workoutId", t)
            null
        }

        if (canUpdateAutoName) {
            recomputeMilestone(context, repository, workoutId, resolvedIdentity, hints)
        }

        if (!fileBaseName.isNullOrBlank()) {
            val postTrimSportId = runCatching { repository.getWorkoutSportId(workoutId) }.getOrDefault(-1L)
            if (postTrimSportId > 0L) {
                val postTrimBSport = resolvedIdentity?.bSportType?.takeIf { it != BSportType.UNKNOWN }
                    ?: hints.banalSportType.takeIf { it != BSportType.UNKNOWN }
                runCatching {
                    RawSensorSidecarFiles.syncFinalizedSidecarsSportMetadata(
                        context, fileBaseName, postTrimSportId, postTrimBSport
                    )
                }
            }
        }

        try {
            clusterRepositoryProvider().refreshClustersAsync()
        } catch (t: Throwable) {
            safeLogError("Error refreshing clusters for $workoutId", t)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun recomputeCommuteAndTrainer(
        repository: WorkoutRepository,
        workoutId: Long,
        startPos: LatLng?,
        endPos: LatLng?
    ) {
        try {
            val trimmedEndLineDist = if (startPos != null && endPos != null) {
                WorkoutClusterEngine.distanceBetween(startPos, endPos).toDouble()
            } else {
                null
            }
            if (trimmedEndLineDist != null && endPos != null) {
                repository.updateExtremaValue(
                    workoutId,
                    SensorType.LINE_DISTANCE_m,
                    ExtremaType.END,
                    trimmedEndLineDist,
                    endPos
                )
            }
            PostWorkoutFinalizer.guessCommuteAndTrainer(
                repository = repository,
                workoutId = workoutId,
                debugLogging = false,
                overrideEndLineDistance = trimmedEndLineDist,
                resetWhenNeither = true
            )
        } catch (t: Throwable) {
            safeLogError("Error updating commute/trainer for $workoutId", t)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun recomputeMilestone(
        context: Context,
        repository: WorkoutRepository,
        workoutId: Long,
        resolvedIdentity: EquipmentAndSportTypeDiscoveryManager.InferredIdentity?,
        hints: PostTrimMetadataHints
    ) {
        try {
            val finalSportId = repository.getWorkoutSportId(workoutId).takeIf { it > 0L }
                ?: resolvedIdentity?.sportId
                ?: -1L
            val finalSportType = resolvedIdentity?.bSportType?.takeIf { it != BSportType.UNKNOWN }
                ?: hints.banalSportType
            if (finalSportId > 0L || finalSportType != BSportType.UNKNOWN) {
                MilestoneAutoNamingManager.evaluateAndApplyMilestone(
                    context,
                    workoutId,
                    finalSportId,
                    finalSportType
                )
            }
        } catch (t: Throwable) {
            safeLogError("Error evaluating milestone for $workoutId", t)
        }
    }

    @Suppress("LongParameterList")
    private fun recomputeIdentityClusterAndName(
        context: Context,
        workoutId: Long,
        hints: PostTrimMetadataHints,
        repository: WorkoutRepository,
        knownLocationsRepositoryProvider: () -> KnownLocationsRepository,
        discoveryManagerProvider: () -> EquipmentAndSportTypeDiscoveryManager,
        clusterEngineProvider: () -> WorkoutClusterEngine,
        startPos: LatLng?,
        endPos: LatLng?,
        fileBaseName: String?,
        currentName: String?,
        canUpdateAutoName: Boolean
    ): EquipmentAndSportTypeDiscoveryManager.InferredIdentity {
        val trimmedDistanceM = repository.getWorkoutDistance(workoutId) ?: 0.0
        val trimmedAvgSpeedMps = repository.getWorkoutAvgSpeed(workoutId) ?: 0.0
        val identitySpeed = EquipmentAndSportTypeDiscoveryManager.resolveEffectiveSpeedForIdentity(
            hints.userSelectedSportType ?: hints.banalSportType,
            trimmedAvgSpeedMps,
            buildTrimmedMovingSpeedSummary(repository, fileBaseName)
        )
        val discoveryManager = discoveryManagerProvider()
        val resolvedIdentity = resolvePostTrimIdentity(discoveryManager, workoutId, hints, identitySpeed)
        val previousClusterId = repository.getWorkoutClusterId(workoutId)
        val userAlreadyAssignedCluster = hints.deferredFromEndWorkout && previousClusterId > 0L
        if (userAlreadyAssignedCluster) {
            return resolvedIdentity
        }
        val engine = clusterEngineProvider()

        return if (startPos == null || endPos == null) {
            if (previousClusterId > 0L) {
                engine.unassignClusterFromWorkout(context, workoutId)
            }
            repository.applyInferredIdentity(workoutId, resolvedIdentity)
            resolvedIdentity
        } else {
            val workoutPolyline = StreamSummaryCalculator.decodePolylineOrNull(
                repository.getWorkoutPolyline(workoutId)
            )
            val effectiveApex = resolveTrimmedApex(repository, engine, workoutId, startPos, endPos, workoutPolyline)
            if (effectiveApex == null) {
                repository.applyInferredIdentity(workoutId, resolvedIdentity)
                resolvedIdentity
            } else {
                val candidateSports = PostWorkoutFinalizer.resolveCandidateSportsForCluster(
                    discoveryManager, hints.userSelectedSportType, resolvedIdentity, hints.banalSportType, identitySpeed
                )
                val suggestion = PostWorkoutFinalizer.queryClusterSuggestion(
                    repository, engine, workoutId, startPos, endPos, effectiveApex,
                    trimmedDistanceM, candidateSports, workoutPolyline
                )
                applyClusterOrAutoName(
                    context = context,
                    repository = repository,
                    discoveryManager = discoveryManager,
                    engine = engine,
                    knownLocationsRepositoryProvider = knownLocationsRepositoryProvider,
                    workoutId = workoutId,
                    hints = hints,
                    resolvedIdentity = resolvedIdentity,
                    previousClusterId = previousClusterId,
                    suggestion = suggestion,
                    currentName = currentName,
                    canUpdateAutoName = canUpdateAutoName,
                    startPos = startPos,
                    endPos = endPos,
                    trimmedDistanceM = trimmedDistanceM
                )
            }
        }
    }

    private fun resolvePostTrimIdentity(
        discoveryManager: EquipmentAndSportTypeDiscoveryManager,
        workoutId: Long,
        hints: PostTrimMetadataHints,
        identitySpeed: Double
    ): EquipmentAndSportTypeDiscoveryManager.InferredIdentity = when {
        hints.userSelectedSportTypeId > 0L ->
            discoveryManager.inferIdentityFromSport(hints.userSelectedSportTypeId).copy(isHighConfidence = true)
        hints.userSelectedSportType != null ->
            discoveryManager.resolveIdentityForLockedBaseSport(
                workoutId, hints.userSelectedSportType, identitySpeed
            )
        else ->
            discoveryManager.resolveIdentity(workoutId, hints.banalSportType, identitySpeed)
    }

    @Suppress("LongParameterList")
    private fun resolveTrimmedApex(
        repository: WorkoutRepository,
        engine: WorkoutClusterEngine,
        workoutId: Long,
        startPos: LatLng,
        endPos: LatLng,
        workoutPolyline: List<LatLng>?
    ): LatLng? = if (!workoutPolyline.isNullOrEmpty()) {
        engine.findApexFromPoints(startPos, workoutPolyline, endPos)
    } else {
        repository.getExtremaPosition(workoutId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX)
    }

    @Suppress("LongParameterList")
    private fun applyClusterOrAutoName(
        context: Context,
        repository: WorkoutRepository,
        discoveryManager: EquipmentAndSportTypeDiscoveryManager,
        engine: WorkoutClusterEngine,
        knownLocationsRepositoryProvider: () -> KnownLocationsRepository,
        workoutId: Long,
        hints: PostTrimMetadataHints,
        resolvedIdentity: EquipmentAndSportTypeDiscoveryManager.InferredIdentity,
        previousClusterId: Long,
        suggestion: WorkoutCluster?,
        currentName: String?,
        canUpdateAutoName: Boolean,
        startPos: LatLng,
        endPos: LatLng,
        trimmedDistanceM: Double
    ): EquipmentAndSportTypeDiscoveryManager.InferredIdentity {
        if (suggestion != null) {
            val displayCount = if (previousClusterId == suggestion.id) {
                suggestion.hitCount.coerceAtLeast(1)
            } else {
                suggestion.hitCount + 1
            }
            val targetName = if (canUpdateAutoName) {
                WorkoutClusterEngine.formatClusterWorkoutName(
                    context, suggestion.name, displayCount, suggestion.hasCounter
                )
            } else {
                currentName
            }
            engine.assignClusterToWorkout(
                context = context,
                workoutId = workoutId,
                clusterId = suggestion.id,
                forceIdentity = false,
                customWorkoutName = targetName
            )
            val finalIdentity = if (resolvedIdentity.canRefineWithCluster(suggestion, hints.userSelectedSportTypeId)) {
                discoveryManager.refineIdentityWithCluster(resolvedIdentity, suggestion, hints.userSelectedSportTypeId)
            } else {
                resolvedIdentity
            }
            val preserveIdentity = finalIdentity.isHighConfidence || hints.userSelectedSportTypeId > 0L
            if (preserveIdentity) {
                repository.applyInferredIdentity(workoutId, finalIdentity)
            }
            return finalIdentity
        } else {
            if (previousClusterId > 0L) {
                engine.unassignClusterFromWorkout(context, workoutId)
            }
            repository.applyInferredIdentity(workoutId, resolvedIdentity)
            if (canUpdateAutoName) {
                val resolvedSport = resolvedIdentity.bSportType.takeIf { it != BSportType.UNKNOWN }
                    ?: hints.banalSportType
                PostWorkoutFinalizer.applyLieblingsorteAutoName(
                    context, repository, engine, knownLocationsRepositoryProvider,
                    workoutId, resolvedSport, startPos, endPos, trimmedDistanceM
                )
            }
            return resolvedIdentity
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun buildTrimmedMovingSpeedSummary(
        repository: WorkoutRepository,
        fileBaseName: String?
    ): MovingSpeedSummary? {
        val samples = loadSpeedSamplesSafe(repository, fileBaseName)
        if (samples.isEmpty()) return null
        val histogram = MovingSpeedHistogram()
        samples.forEach(histogram::recordOneHzSample)
        return histogram.snapshot()
    }

    @Suppress("TooGenericExceptionCaught")
    private fun loadSpeedSamplesSafe(
        repository: WorkoutRepository,
        fileBaseName: String?
    ): List<Double> = if (fileBaseName.isNullOrEmpty()) {
        emptyList()
    } else {
        try {
            repository.getPowerSpeedHrSamples(fileBaseName).speedSamples.filterNotNull()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun safeLogError(msg: String, t: Throwable) {
        try {
            Log.e(TAG, msg, t)
        } catch (_: RuntimeException) {
            // Unmocked android.util.Log in plain JVM tests
        }
    }
}
