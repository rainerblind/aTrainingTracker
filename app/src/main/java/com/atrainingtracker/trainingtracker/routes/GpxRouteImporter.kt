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

package com.atrainingtracker.trainingtracker.routes

import android.content.Context
import android.location.Location
import android.net.Uri
import android.os.Build
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.elevation.ElevationResult
import com.atrainingtracker.trainingtracker.elevation.ElevationService
import com.atrainingtracker.trainingtracker.elevation.HgtDemReader
import com.atrainingtracker.trainingtracker.geo.GeoMath
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

import com.atrainingtracker.trainingtracker.routes.parsers.GpxStreamListener
import com.atrainingtracker.trainingtracker.routes.parsers.GpxTrackpointParser
import com.atrainingtracker.trainingtracker.routes.parsers.RawCoursePoint

/**
 * Result data class for route file imports (GPX / TCX).
 */
data class RouteImportResult(
    val summary: RouteSummary,
    val pathPoints: List<PathPoint>,
    val waypoints: List<RouteWaypoint> = emptyList()
)

/**
 * Importer for GPX & TCX route files with automatic offline-first DEM elevation enrichment
 * (local `.hgt` packs via [HgtDemReader] -> online Open-Meteo [ElevationService] fallback for
 * uncovered coordinates) and POI waypoint extraction (`REQ-MAP-025`, `REQ-MAP-026`, `REQ-MAP-080.4`).
 */
class GpxRouteImporter @JvmOverloads constructor(
    private val context: Context,
    private val elevationService: ElevationService = ElevationService.getInstance(),
    private val localHgtBatchLookup: ((List<LatLng>) -> List<Double?>)? = null
) {

    companion object {
        private const val TAG = "GpxRouteImporter"
        const val MAX_BATCH_SIZE = 100
        const val ELEVATION_GAIN_HYSTERESIS_METERS = GeoMath.DEFAULT_ELEVATION_GAIN_HYSTERESIS_METERS
    }

    /**
     * Parses a GPX file from a Uri and returns the RouteSummary, PathPoints, and Waypoints.
     * If the imported track lacks elevation data, it automatically enriches coordinates
     * with DEM elevations from Open-Meteo.
     */
    suspend fun importRouteFromGpx(
        uri: Uri,
        onProgress: ((completed: Int, total: Int) -> Unit)? = null
    ): Result<RouteImportResult> = withContext(Dispatchers.IO) {
        try {
            val isTcx = uri.lastPathSegment?.endsWith(".tcx", ignoreCase = true) == true ||
                    uri.toString().endsWith(".tcx", ignoreCase = true)
            if (isTcx) {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val parsed = TcxCourseParser.parse(stream, uri.lastPathSegment ?: "tcx_course")
                    return@withContext enrichParsedResultIfMissingElevation(parsed, onProgress)
                } ?: return@withContext Result.failure(Exception("Cannot open stream for TCX"))
            }

            context.contentResolver.openInputStream(uri)?.use { inputStream ->
                val pathPoints = mutableListOf<PathPoint>()
                val rawWaypoints = mutableListOf<RouteWaypoint>()
                var hasExistingElevation = false
                var docName: String? = null
                var docDesc: String? = null
                var parsedTrackName: String? = null
                var parsedTrackDesc: String? = null

                val gpxResult = GpxTrackpointParser.parseStreaming(inputStream, object : GpxStreamListener {
                    override fun onTrackpoint(
                        lapNr: Long,
                        lat: Double,
                        lng: Double,
                        altitude: Double?,
                        time: String?,
                        speedMps: Double?,
                        hr: Int?,
                        cadence: Int?,
                        temperature: Double?,
                        power: Int?
                    ) {
                        if (altitude != null && altitude != 0.0) {
                            hasExistingElevation = true
                        }
                        pathPoints.add(
                            PathPoint(
                                latLng = LatLng(lat, lng),
                                altitude = altitude ?: 0.0,
                                distance = 0.0
                            )
                        )
                    }

                    override fun onWaypoint(waypoint: RawCoursePoint) {
                        rawWaypoints.add(
                            RouteWaypoint(
                                latLng = LatLng(waypoint.lat, waypoint.lng),
                                altitude = waypoint.altitude ?: 0.0,
                                name = waypoint.name,
                                description = waypoint.notes ?: "",
                                type = WaypointType.fromGpx(waypoint.sym, waypoint.type, waypoint.name, waypoint.notes)
                            )
                        )
                    }

                    override fun onDocumentMetadata(
                        name: String?,
                        description: String?,
                        trackName: String?,
                        trackDesc: String?,
                        sport: String?
                    ) {
                        docName = name
                        docDesc = description
                        parsedTrackName = trackName
                        parsedTrackDesc = trackDesc
                    }
                })

                if (gpxResult.isFailure || pathPoints.isEmpty()) {
                    // Fallback attempt to TCX course parser
                    val tcxResult = context.contentResolver.openInputStream(uri)?.use { tcxStream ->
                        TcxCourseParser.parse(tcxStream, uri.lastPathSegment ?: "course")
                    }
                    if (tcxResult != null && tcxResult.isSuccess) {
                        return@withContext enrichParsedResultIfMissingElevation(tcxResult, onProgress)
                    }
                    return@withContext Result.failure(Exception("No tracks or routes found"))
                }

                // Calculate cumulative distance
                var totalDist = 0.0
                for (i in 1 until pathPoints.size) {
                    val p1 = pathPoints[i - 1].latLng
                    val p2 = pathPoints[i].latLng
                    val results = FloatArray(1)
                    Location.distanceBetween(p1.latitude, p1.longitude, p2.latitude, p2.longitude, results)
                    totalDist += results[0]
                    pathPoints[i] = pathPoints[i].copy(distance = totalDist)
                }

                // If no elevation data exists, perform chunked DEM elevation enrichment
                if (!hasExistingElevation && pathPoints.isNotEmpty()) {
                    enrichElevations(pathPoints, onProgress)
                }

                val waypoints = WaypointDistanceCalculator.projectWaypoints(rawWaypoints, pathPoints)

                val summary = RouteSummary(
                    id = 0,
                    externalId = uri.lastPathSegment ?: "unknown",
                    name = parsedTrackName ?: docName ?: "Imported Route",
                    // Extract description from track or global metadata
                    description = parsedTrackDesc ?: docDesc ?: "",
                    isSelected = false,
                    distance = totalDist,
                    elevationGain = calculateElevationGain(pathPoints),
                    bSportType = BSportType.UNKNOWN,
                    source = RouteSource.LOCAL_GPX
                )

                Result.success(RouteImportResult(summary, pathPoints, waypoints))
            } ?: Result.failure(Exception("Stream null"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun enrichParsedResultIfMissingElevation(
        parsed: Result<RouteImportResult>,
        onProgress: ((completed: Int, total: Int) -> Unit)?
    ): Result<RouteImportResult> {
        val importResult = parsed.getOrNull()
        val points = importResult?.pathPoints.orEmpty()
        val needsEnrichment = importResult != null && points.isNotEmpty() &&
            points.none { it.altitude != null && it.altitude != 0.0 }
        return if (!needsEnrichment) {
            parsed
        } else {
            val mutablePoints = points.toMutableList()
            enrichElevations(mutablePoints, onProgress)
            val updatedSummary = importResult.summary.copy(elevationGain = calculateElevationGain(mutablePoints))
            Result.success(importResult.copy(summary = updatedSummary, pathPoints = mutablePoints))
        }
    }

    private suspend fun enrichElevations(
        pathPoints: MutableList<PathPoint>,
        onProgress: ((completed: Int, total: Int) -> Unit)?
    ) {
        val totalPoints = pathPoints.size
        val missingIndices = applyLocalHgtElevations(pathPoints)
        if (missingIndices.isEmpty()) {
            onProgress?.invoke(totalPoints, totalPoints)
            return
        }

        val resolvedLocally = totalPoints - missingIndices.size
        for (start in missingIndices.indices step MAX_BATCH_SIZE) {
            val end = minOf(start + MAX_BATCH_SIZE, missingIndices.size)
            val chunkIndices = missingIndices.subList(start, end)
            val batchCoords = chunkIndices.map { pathPoints[it].latLng }
            onProgress?.invoke(resolvedLocally + start, totalPoints)

            try {
                val remoteResult = elevationService.getBatchElevationsAsync(batchCoords)
                if (!applyRemoteBatchResult(pathPoints, chunkIndices, remoteResult)) {
                    break
                }
            } catch (e: Exception) {
                Log.w(TAG, "Exception during elevation batch query: ${e.message}", e)
            }
        }
        onProgress?.invoke(totalPoints, totalPoints)
    }

    private fun applyLocalHgtElevations(pathPoints: MutableList<PathPoint>): List<Int> {
        val coords = pathPoints.map { it.latLng }
        val localElevs = try {
            when {
                localHgtBatchLookup != null -> localHgtBatchLookup.invoke(coords)
                Build.VERSION.SDK_INT != 0 -> HgtDemReader.readElevationsBatch(context, coords)
                else -> emptyList()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Local .hgt batch lookup failed: ${e.message}")
            emptyList()
        }
        val missing = mutableListOf<Int>()
        for (i in pathPoints.indices) {
            val elev = localElevs.getOrNull(i)
            if (elev != null && elev.isFinite()) {
                pathPoints[i] = pathPoints[i].copy(altitude = elev)
            } else {
                missing.add(i)
            }
        }
        return missing
    }

    private fun applyRemoteBatchResult(
        pathPoints: MutableList<PathPoint>,
        chunkIndices: List<Int>,
        result: ElevationResult
    ): Boolean = when (result) {
        is ElevationResult.BatchSuccess -> {
            for (i in result.elevations.indices) {
                val elev = result.elevations[i]
                if (elev != null && i < chunkIndices.size) {
                    val targetIdx = chunkIndices[i]
                    pathPoints[targetIdx] = pathPoints[targetIdx].copy(altitude = elev)
                }
            }
            true
        }
        is ElevationResult.RateLimited -> {
            Log.w(TAG, "DEM API rate limit hit during route enrichment. Backoff: ${result.retryAfterSeconds}s.")
            false
        }
        is ElevationResult.CircuitBreakerOpen -> {
            Log.w(TAG, "DEM API circuit breaker is open. Skipping remaining enrichment.")
            false
        }
        is ElevationResult.ServerError -> {
            Log.w(TAG, "DEM API server error (${result.statusCode}). Continuing next batch.")
            true
        }
        is ElevationResult.NetworkError -> {
            Log.w(TAG, "DEM API network error (${result.message}). Continuing next batch.")
            true
        }
        is ElevationResult.Success -> {
            if (chunkIndices.isNotEmpty()) {
                val targetIdx = chunkIndices[0]
                pathPoints[targetIdx] = pathPoints[targetIdx].copy(altitude = result.elevationMeters)
            }
            true
        }
    }

    private fun calculateElevationGain(points: List<PathPoint>): Double {
        return GeoMath.calculatePathElevationGain(points, ELEVATION_GAIN_HYSTERESIS_METERS)
    }
}