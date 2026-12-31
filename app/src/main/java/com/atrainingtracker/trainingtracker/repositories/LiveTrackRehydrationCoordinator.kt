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
import android.location.Location
import android.util.Log
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.devices.SpeedAndLocationDevice
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesRepository
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutTelemetrySample
import com.atrainingtracker.trainingtracker.geo.ElevationProfilePathSanitizer
import com.atrainingtracker.trainingtracker.geo.PathPoint
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.atrainingtracker.trainingtracker.util.SnapshotChunkedList
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.google.android.gms.maps.model.LatLng
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Focused collaborator owning live GPS track breadcrumbs, monotonic elevation [PathPoint] updates,
 * retroactive barometric altitude drift correction, and crash-resume telemetry rehydration
 * extracted from [BANALServiceRepository] (`REQ-TRK-047.2`, `REQ-TRK-080`, `REQ-ARC-011.3`).
 */
@Suppress("LongParameterList")
internal class LiveTrackRehydrationCoordinator(
    private val appContext: Context,
    private val repositoryScope: CoroutineScope,
    private val trackBackgroundIoJob: (Job) -> Unit,
    private val workoutSamplesRepoProvider: () -> WorkoutSamplesRepository,
    private val wallClockMsProvider: () -> Long,
    private val currentTrackFlow: MutableStateFlow<List<LatLng>>,
    private val currentPathPointsFlow: MutableStateFlow<List<PathPoint>>,
    private val sparklineRegistry: LiveSparklineRegistry,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val trackLock = Any()
    private val trackSessionGeneration = AtomicLong(0L)
    private val pathPointTimestampByDistance = HashMap<Double, Long>()
    private val isRehydrating = AtomicBoolean(false)

    @Volatile
    private var cachedRehydrationSamples: List<WorkoutTelemetrySample>? = null

    fun bumpSessionGeneration() {
        synchronized(trackLock) { trackSessionGeneration.incrementAndGet() }
    }

    fun getCachedRehydrationSamples(): List<WorkoutTelemetrySample>? =
        synchronized(trackLock) { cachedRehydrationSamples }

    fun clearBreadcrumbs() {
        synchronized(trackLock) {
            trackSessionGeneration.incrementAndGet()
            currentTrackFlow.value = emptyList()
            currentPathPointsFlow.value = emptyList()
            pathPointTimestampByDistance.clear()
            cachedRehydrationSamples = null
        }
    }

    fun clearSparklinesAndCache() {
        synchronized(trackLock) {
            sparklineRegistry.clearAll()
            cachedRehydrationSamples = null
        }
    }

    fun recordPathPointTimestamp(distance: Double, timestampMs: Long) {
        synchronized(trackLock) { pathPointTimestampByDistance[distance] = timestampMs }
    }

    /** Appends live track breadcrumb and monotonic elevation [PathPoint] while actively tracking. */
    fun appendLiveTrackAndPathPoint(
        location: LatLng?,
        currentSpeed: Double?,
        currentAltitude: Double?,
        currentDistance: Double?,
        locationChanged: Boolean,
        distanceChanged: Boolean
    ) {
        if (location == null || TrainingApplication.getTrackingMode() != TrackingMode.TRACKING) return
        val isStationary = (currentSpeed ?: 0.0) <= SpeedAndLocationDevice.SPEED_ZERO_THRESHOLD
        if (locationChanged && !isWithinSpiderDeadband(isStationary, currentTrackFlow.value.lastOrNull(), location)) {
            synchronized(trackLock) { currentTrackFlow.value = appendToTrack(currentTrackFlow.value, location) }
        }
        if (locationChanged || distanceChanged) {
            appendLivePathPoint(location, isStationary, currentAltitude, currentDistance, distanceChanged)
        }
    }

    private fun appendLivePathPoint(
        location: LatLng,
        isStationary: Boolean,
        currentAltitude: Double?,
        currentDistance: Double?,
        distanceChanged: Boolean
    ) {
        val lastPathPoint = currentPathPointsFlow.value.lastOrNull()?.latLng
        if (!distanceChanged && isWithinSpiderDeadband(isStationary, lastPathPoint, location)) return
        val resolvedDistance = currentDistance ?: if (currentPathPointsFlow.value.isEmpty()) 0.0 else null
        if (resolvedDistance == null || !resolvedDistance.isFinite() || resolvedDistance < 0.0) return
        val newPathPoint = PathPoint(
            distance = resolvedDistance,
            latLng = location,
            altitude = currentAltitude?.takeIf { it.isFinite() }
        )
        val nowMs = wallClockMsProvider()
        synchronized(trackLock) {
            val prev = currentPathPointsFlow.value
            val updated = ElevationProfilePathSanitizer
                .appendMonotonicLivePathPoint(prev, newPathPoint, ::appendToTrack)
            if (updated !== prev) pathPointTimestampByDistance[resolvedDistance] = nowMs
            currentPathPointsFlow.value = updated
        }
    }

    /**
     * Retroactively adjusts recorded path points for the live cockpit elevation profile (`REQ-TRK-047.2`).
     * Case A (`t0Ms <= 0`): uniform shift; Case B (`t0Ms > 0`): piecewise-linear drift across `[t0Ms, t1Ms]`.
     */
    fun applyRetroactiveAltitudeCorrection(deltaOffset: Double, t0Ms: Long = -1L, t1Ms: Long = -1L) {
        synchronized(trackLock) {
            val currentPoints = currentPathPointsFlow.value
            if (currentPoints.isEmpty()) return
            val updatedPoints = applyRetroactiveAltitudeDrift(
                currentPoints,
                pathPointTimestampByDistance,
                deltaOffset,
                t0Ms,
                t1Ms
            )
            if (updatedPoints !== currentPoints) {
                currentPathPointsFlow.value = SnapshotChunkedList.from(updatedPoints)
            }
        }
    }

    /** Checks if active session requires telemetry rehydration on process restart / reconnect (`REQ-TRK-080.1`). */
    @Suppress("TooGenericExceptionCaught")
    fun checkAndTriggerRehydration() {
        val mode = TrainingApplication.getTrackingMode()
        val skip = (mode != TrackingMode.TRACKING && mode != TrackingMode.PAUSED) || currentTrackFlow.value.isNotEmpty()
        if (skip || !isRehydrating.compareAndSet(false, true)) return

        val expectedGeneration = trackSessionGeneration.get()
        trackBackgroundIoJob(repositoryScope.launch(ioDispatcher) {
            try {
                if (trackSessionGeneration.get() != expectedGeneration || !isActiveTrackingMode()) return@launch
                val activeWorkoutId = TrainingApplication.getActiveWorkoutID()
                val summariesDb = WorkoutSummariesDatabaseManager.getInstance(appContext)
                val baseFileName = if (activeWorkoutId > 0) {
                    summariesDb.getBaseFileName(activeWorkoutId)
                } else {
                    summariesDb.getLatestUnfinishedWorkoutBaseFileName()
                }
                if (!baseFileName.isNullOrBlank()) {
                    rehydrateActiveWorkoutTelemetryInternal(baseFileName, expectedGeneration)
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                runCatching { if (DEBUG) Log.w(TAG, "Telemetry rehydration skipped", e) }
            } finally {
                isRehydrating.set(false)
            }
        })
    }

    /** Asynchronously rehydrates GPS track, elevation path points, and sparklines from SQLite (`REQ-TRK-080`). */
    suspend fun rehydrateActiveWorkoutTelemetry(baseFileName: String) = withContext(ioDispatcher) {
        rehydrateActiveWorkoutTelemetryInternal(baseFileName, trackSessionGeneration.get())
    }

    private suspend fun rehydrateActiveWorkoutTelemetryInternal(baseFileName: String, expectedGeneration: Long) {
        if (baseFileName.isBlank()) return
        val samples = workoutSamplesRepoProvider().getSamples(baseFileName)
        if (samples.isEmpty()) return

        val historicalTrack = samples.mapNotNull { s ->
            if (s.latitude != null && s.longitude != null && GeoUtils.isValidGpsCoordinate(s.latitude, s.longitude)) {
                LatLng(s.latitude, s.longitude)
            } else {
                null
            }
        }
        val historicalTimestamps = HashMap<Double, Long>()
        val historicalPathPoints = samples.mapNotNull { toValidHistoricalPathPoint(it, historicalTimestamps) }

        synchronized(trackLock) {
            if (trackSessionGeneration.get() != expectedGeneration || !isActiveTrackingMode()) return@synchronized
            cachedRehydrationSamples = samples
            val mergedTrack =
                SnapshotChunkedList.from(mergeRehydratedTrack(historicalTrack, currentTrackFlow.value))
            currentTrackFlow.value = mergedTrack
            val mergedPathPoints = ElevationProfilePathSanitizer
                .mergeRehydratedPathPoints(historicalPathPoints, currentPathPointsFlow.value)
            currentPathPointsFlow.value = SnapshotChunkedList.from(mergedPathPoints)
            for ((dist, tsMs) in historicalTimestamps) pathPointTimestampByDistance.putIfAbsent(dist, tsMs)
            sparklineRegistry.backfillFromSamples(samples)
        }
    }

    private fun toValidHistoricalPathPoint(
        s: WorkoutTelemetrySample,
        historicalTimestamps: MutableMap<Double, Long>
    ): PathPoint? =
        if (s.latitude == null || s.longitude == null || !GeoUtils.isValidGpsCoordinate(s.latitude, s.longitude)) {
            null
        } else if (s.distanceMeters == null || !s.distanceMeters.isFinite()) {
            null
        } else {
            val tsMs = parseWorkoutSampleTimeMs(s.timeString)
            if (tsMs > 0L) historicalTimestamps.putIfAbsent(s.distanceMeters, tsMs)
            PathPoint(
                distance = s.distanceMeters,
                latLng = LatLng(s.latitude, s.longitude),
                altitude = s.altitude?.takeIf { it.isFinite() }
            )
        }

    private fun <T> appendToTrack(current: List<T>, element: T): SnapshotChunkedList<T> =
        if (current is SnapshotChunkedList<T>) {
            current.append(element)
        } else {
            SnapshotChunkedList.from(current).append(element)
        }

    private fun isActiveTrackingMode(): Boolean {
        val mode = TrainingApplication.getTrackingMode()
        return mode == TrackingMode.TRACKING || mode == TrackingMode.PAUSED
    }

    private fun isWithinSpiderDeadband(isStationary: Boolean, previous: LatLng?, current: LatLng): Boolean {
        if (!isStationary || previous == null) return false
        val results = FloatArray(1)
        Location.distanceBetween(previous.latitude, previous.longitude, current.latitude, current.longitude, results)
        return results[0] <= SPIDER_JITTER_DEADBAND_METERS
    }

    companion object {
        private const val TAG = "LiveTrackRehydration"
        private const val SPIDER_JITTER_DEADBAND_METERS = 3.0f
        private val DEBUG = BANALService.getDebug(true)
    }
}
