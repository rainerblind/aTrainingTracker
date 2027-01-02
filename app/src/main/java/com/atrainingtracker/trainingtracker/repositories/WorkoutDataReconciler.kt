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
import android.util.Log
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutAutoNamingHelper
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.util.NumericalEncodingUtils
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.PolyUtil

private const val TAG_RECONCILER = "WorkoutDataMapper"
private const val ALTITUDE_RECONCILE_TOLERANCE_M = 15.0

internal data class ApexReconcileRequest(
    val workoutId: Long,
    val startLatLng: LatLng?,
    val mapPolyline: String,
    val recordedMaxDisp: Double?,
    val recordedApex: LatLng?,
    val endLatLng: LatLng? = null
)

/**
 * Reconciles authoritative apex coordinates, altitude extrema, and known-location names for
 * [WorkoutDataMapper] (`REQ-MAP-020`, `REQ-DAT-039.4`, `REQ-DAT-009`).
 */
@Suppress("TooGenericExceptionCaught")
internal fun resolveAuthoritativeWorkoutApex(
    context: Context,
    workoutSummariesDatabaseManager: WorkoutSummariesDatabaseManager,
    request: ApexReconcileRequest
): Pair<Double?, LatLng?> {
    if (request.startLatLng == null || request.mapPolyline.isEmpty()) {
        return request.recordedMaxDisp to request.recordedApex
    }
    return try {
        computeAndHealWorkoutApex(context, workoutSummariesDatabaseManager, request)
    } catch (e: Exception) {
        e.rethrowIfCancellation()
        Log.w(TAG_RECONCILER, "Failed to derive authoritative apex for workout ${request.workoutId}", e)
        request.recordedMaxDisp to request.recordedApex
    }
}

private fun computeAndHealWorkoutApex(
    context: Context,
    workoutSummariesDatabaseManager: WorkoutSummariesDatabaseManager,
    request: ApexReconcileRequest
): Pair<Double?, LatLng?> {
    val startLatLng = request.startLatLng
    val points = if (startLatLng != null) PolyUtil.decode(request.mapPolyline) else emptyList()
    if (startLatLng == null || points.isEmpty()) {
        return request.recordedMaxDisp to request.recordedApex
    }
    val clusterEngine = WorkoutClusterEngine.getInstance(context)
    val calculatedApex = clusterEngine.findApexFromPoints(startLatLng, points, request.endLatLng)
    val calculatedMax = WorkoutClusterEngine.distanceBetween(startLatLng, calculatedApex).toDouble()
    return if (
        shouldHealApex(startLatLng, request.recordedMaxDisp, request.recordedApex, calculatedMax, calculatedApex)
    ) {
        workoutSummariesDatabaseManager.updateExtremaValue(
            request.workoutId,
            SensorType.LINE_DISTANCE_m,
            ExtremaType.MAX,
            calculatedMax,
            calculatedApex
        )
        calculatedMax to calculatedApex
    } else {
        request.recordedMaxDisp to request.recordedApex
    }
}

@Suppress("TooGenericExceptionCaught")
internal fun reconcileWorkoutAltitudeExtrema(
    workoutSummariesDatabaseManager: WorkoutSummariesDatabaseManager,
    workoutId: Long,
    encodedAltitudes: String,
    recordedMin: Double?,
    recordedMax: Double?
): Pair<Double?, Double?> {
    if (encodedAltitudes.isEmpty()) return recordedMin to recordedMax
    return try {
        val streamPoints = NumericalEncodingUtils.decodeDoubles(encodedAltitudes)
        val streamMin = streamPoints.minOrNull()
        val streamMax = streamPoints.maxOrNull()
        if (streamMin == null || streamMax == null) {
            recordedMin to recordedMax
        } else {
            applyWorkoutAltitudeReconciliation(
                workoutSummariesDatabaseManager = workoutSummariesDatabaseManager,
                workoutId = workoutId,
                streamPoints = streamPoints,
                streamMin = streamMin,
                streamMax = streamMax,
                recordedMin = recordedMin,
                recordedMax = recordedMax
            )
        }
    } catch (e: Exception) {
        e.rethrowIfCancellation()
        Log.w(TAG_RECONCILER, "Failed to reconcile altitude extrema for workout $workoutId", e)
        recordedMin to recordedMax
    }
}

private fun applyWorkoutAltitudeReconciliation(
    workoutSummariesDatabaseManager: WorkoutSummariesDatabaseManager,
    workoutId: Long,
    streamPoints: List<Double>,
    streamMin: Double,
    streamMax: Double,
    recordedMin: Double?,
    recordedMax: Double?
): Pair<Double?, Double?> {
    val effectiveStreamMin = resolveEffectiveStreamMin(streamPoints, streamMin, recordedMin)
    val minDeviates = recordedMin == null ||
        recordedMin < effectiveStreamMin - ALTITUDE_RECONCILE_TOLERANCE_M ||
        recordedMin > effectiveStreamMin
    val maxDeviates = recordedMax == null ||
        recordedMax > streamMax + ALTITUDE_RECONCILE_TOLERANCE_M ||
        recordedMax < streamMax
    if (!minDeviates && !maxDeviates) return recordedMin to recordedMax

    val authoritativeMin = if (minDeviates) effectiveStreamMin else recordedMin
    val authoritativeMax = if (maxDeviates) streamMax else recordedMax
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
    return authoritativeMin to authoritativeMax
}

@Suppress("DEPRECATION", "TooGenericExceptionCaught")
internal fun resolveWorkoutLocationName(
    context: Context,
    knownLocationsDatabaseManager: KnownLocationsDatabaseManager?,
    knownLocationsRepository: KnownLocationsRepository?,
    latLng: LatLng?
): String? {
    if (latLng == null) return null
    return try {
        val myLoc = knownLocationsDatabaseManager?.getMyLocation(latLng)
            ?: knownLocationsRepository?.getMyLocation(latLng)
            ?: runCatching { KnownLocationsRepository.getInstance(context).getMyLocation(latLng) }.getOrNull()
        myLoc?.let { WorkoutAutoNamingHelper.getDisplayName(context, it) }
    } catch (_: Throwable) {
        null
    }
}
