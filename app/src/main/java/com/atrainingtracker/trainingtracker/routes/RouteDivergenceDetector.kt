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

import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.geo.GeoMath
import com.atrainingtracker.trainingtracker.geo.PolylineProjection
import com.atrainingtracker.trainingtracker.geo.PathPoint
import com.google.android.gms.maps.model.LatLng

/**
 * Detects upcoming route divergence coordinates where candidate paths split.
 *
 * Conforms to REQ-MAP-031 clause 2 and REQ-GEO-004.1.
 */
object RouteDivergenceDetector {

    const val DIVERGENCE_SEPARATION_THRESHOLD_METERS = 40.0
    const val DIVERGENCE_INITIATION_THRESHOLD_METERS = 8.0
    const val ALERT_WINDOW_MAX_METERS = 300.0
    const val ALERT_WINDOW_MIN_METERS = 0.0
    const val SAMPLE_STEP_METERS = 10.0
    const val LOOKAHEAD_METERS = 600.0

    private const val DIRECTION_THRESHOLD_DEGREES = 20.0
    private const val APPROACH_LOOKBACK_METERS = 30.0
    private const val MIN_APPROACH_VECTOR_METERS = 5.0
    private const val BRANCH_LOOKAHEAD_METERS = 40.0
    private const val WINDOW_BACKWARD_METERS = 60.0
    private const val WINDOW_FORWARD_METERS = 120.0
    private const val MIN_WINDOW_SEGMENT_MARGIN = 4

    private data class CandidateWithProjection(
        val route: RouteWithPath,
        val initialProjection: PolylineProjection
    )

    private data class DivergenceDistances(
        val firstDivergenceDist: Double,
        val confirmedDivergenceDist: Double
    )

    /**
     * Interpolates the GPS coordinate along a polyline at a specific cumulative distance from start
     * using $O(\log N)$ binary search. Returns `null` when [path] is empty (never Null-Island `(0.0, 0.0)`).
     */
    fun pointAtDistance(path: List<PathPoint>, targetDistance: Double): LatLng? = when {
        path.isEmpty() -> null
        path.size == 1 || targetDistance <= path.first().distance -> path.first().latLng
        targetDistance >= path.last().distance -> path.last().latLng
        else -> {
            val segmentIdx = findSegmentIndexByBinarySearch(path, targetDistance)
            val p1 = path[segmentIdx]
            val p2 = path[segmentIdx + 1]
            val segLen = p2.distance - p1.distance
            val t = if (segLen > 0.0) ((targetDistance - p1.distance) / segLen).coerceIn(0.0, 1.0) else 0.0
            val lat = p1.latLng.latitude + t * (p2.latLng.latitude - p1.latLng.latitude)
            val lng = p1.latLng.longitude + t * (p2.latLng.longitude - p1.latLng.longitude)
            LatLng(lat, lng)
        }
    }

    private fun findSegmentIndexByBinarySearch(path: List<PathPoint>, targetDistance: Double): Int {
        var low = 0
        var high = path.size - 2
        while (low <= high) {
            val mid = (low + high) ushr 1
            val d1 = path[mid].distance
            val d2 = path[mid + 1].distance
            when {
                targetDistance < d1 -> high = mid - 1
                targetDistance > d2 -> low = mid + 1
                else -> return mid
            }
        }
        return low.coerceIn(0, path.size - 2)
    }

    /**
     * Computes the relative bearing classification (Left, Straight, Right) from an angle difference.
     */
    fun classifyRelativeDirection(bearingDeltaDegrees: Double): ForkDirection {
        return when {
            bearingDeltaDegrees < -DIRECTION_THRESHOLD_DEGREES -> ForkDirection.LEFT
            bearingDeltaDegrees > DIRECTION_THRESHOLD_DEGREES -> ForkDirection.RIGHT
            else -> ForkDirection.STRAIGHT
        }
    }

    /**
     * Computes the signed angle difference in degrees in range [-180.0, 180.0].
     */
    fun normalizeAngleDelta(targetBearing: Double, referenceBearing: Double): Double =
        GeoUtils.signedAngleDeltaDegrees(targetBearing, referenceBearing)

    /**
     * Detects an upcoming fork between candidate routes and computes distance and branch directions.
     *
     * @param candidateRoutes Candidate routes currently matching the outbound corridor
     * @param currentPos Current GPS location of the athlete
     * @return [ForkDecisionState] if a fork is within the 300m alert window, or null otherwise
     */
    fun detectDivergence(
        candidateRoutes: List<RouteWithPath>,
        currentPos: LatLng
    ): ForkDecisionState? {
        val validCandidates = filterValidCandidates(candidateRoutes, currentPos)
        if (validCandidates.size < 2) return null

        val refCandidate = validCandidates[0]
        val refPath = refCandidate.route.path
        val refOrigin = refPath.first().distance
        val d0 = refOrigin + refCandidate.initialProjection.alongTrackDistance
        return scanWindowedDivergence(validCandidates, d0)?.let { divergence ->
            buildForkDecisionState(validCandidates, refPath, refOrigin, d0, divergence, currentPos)
        }
    }

    @Suppress("LongParameterList")
    private fun buildForkDecisionState(
        validCandidates: List<CandidateWithProjection>,
        refPath: List<PathPoint>,
        refOrigin: Double,
        d0: Double,
        divergence: DivergenceDistances,
        currentPos: LatLng
    ): ForkDecisionState? {
        val junctionDist = if (divergence.firstDivergenceDist > 0.0) {
            divergence.firstDivergenceDist
        } else {
            (divergence.confirmedDivergenceDist - SAMPLE_STEP_METERS).coerceAtLeast(d0)
        }
        val distanceToFork = (junctionDist - d0).coerceAtLeast(0.0)
        val inAlertWindow = distanceToFork > ALERT_WINDOW_MIN_METERS && distanceToFork <= ALERT_WINDOW_MAX_METERS
        val divergencePoint = if (inAlertWindow) pointAtDistance(refPath, junctionDist) else null
        return divergencePoint?.let { point ->
            val approachBearing = computeApproachBearing(refPath, refOrigin, junctionDist, currentPos, point)
            val branchOptions = buildBranchOptions(validCandidates, point, approachBearing)
            if (branchOptions.map { it.direction }.distinct().size >= 2) {
                ForkDecisionState(
                    divergenceCoordinate = point,
                    distanceToForkMeters = distanceToFork,
                    branches = branchOptions,
                    isApproaching = true
                )
            } else {
                null
            }
        }
    }

    private fun filterValidCandidates(
        candidateRoutes: List<RouteWithPath>,
        currentPos: LatLng
    ): List<CandidateWithProjection> {
        if (candidateRoutes.size < 2) return emptyList()
        return candidateRoutes.mapNotNull { route ->
            if (route.path.size < 2) {
                null
            } else {
                val proj = ForkRouteMatcher.projectOntoPolyline(currentPos, route.path)
                if (proj.crossTrackDistanceMeters <= ForkRouteMatcher.MAX_CORRIDOR_TOLERANCE_METERS) {
                    CandidateWithProjection(route, proj)
                } else {
                    null
                }
            }
        }
    }

    private fun scanWindowedDivergence(
        validCandidates: List<CandidateWithProjection>,
        d0: Double
    ): DivergenceDistances? {
        val refPath = validCandidates[0].route.path
        val maxDist = (d0 + LOOKAHEAD_METERS).coerceAtMost(refPath.last().distance)
        val otherCursors = IntArray(validCandidates.size) { idx ->
            validCandidates[idx].initialProjection.segmentIndex
        }

        var firstDivergenceDist = -1.0
        var confirmedDivergenceDist = -1.0
        var s = d0 + SAMPLE_STEP_METERS

        while (s <= maxDist && confirmedDivergenceDist < 0.0) {
            val samplePt = pointAtDistance(refPath, s) ?: break
            var maxSep = 0.0
            for (i in 1 until validCandidates.size) {
                val otherPath = validCandidates[i].route.path
                val projOther = projectWindowed(samplePt, otherPath, otherCursors[i])
                otherCursors[i] = projOther.segmentIndex
                if (projOther.crossTrackDistanceMeters > maxSep) {
                    maxSep = projOther.crossTrackDistanceMeters
                }
            }

            if (maxSep > DIVERGENCE_INITIATION_THRESHOLD_METERS && firstDivergenceDist < 0.0) {
                firstDivergenceDist = (s - SAMPLE_STEP_METERS).coerceAtLeast(d0)
            }
            if (maxSep > DIVERGENCE_SEPARATION_THRESHOLD_METERS) {
                confirmedDivergenceDist = s
            } else {
                s += SAMPLE_STEP_METERS
            }
        }

        return if (confirmedDivergenceDist < 0.0) {
            null
        } else {
            DivergenceDistances(firstDivergenceDist, confirmedDivergenceDist)
        }
    }

    private fun projectWindowed(
        samplePt: LatLng,
        path: List<PathPoint>,
        cursorSegmentIndex: Int
    ): PolylineProjection {
        val lastSegIdx = (path.size - 2).coerceAtLeast(0)
        val clampedCursor = cursorSegmentIndex.coerceIn(0, lastSegIdx)
        val cursorDist = path[clampedCursor].distance

        var startSeg = clampedCursor
        while (startSeg > 0 && cursorDist - path[startSeg].distance < WINDOW_BACKWARD_METERS) {
            startSeg--
        }
        startSeg = (startSeg - MIN_WINDOW_SEGMENT_MARGIN).coerceAtLeast(0)

        var endSeg = clampedCursor
        while (endSeg < lastSegIdx && path[endSeg + 1].distance - cursorDist < WINDOW_FORWARD_METERS) {
            endSeg++
        }
        endSeg = (endSeg + MIN_WINDOW_SEGMENT_MARGIN).coerceAtMost(lastSegIdx)

        val windowed = GeoMath.projectOntoPolyline(path, samplePt, segmentRange = startSeg..endSeg)
        val touchesBoundary = windowed != null &&
            ((windowed.segmentIndex == startSeg && startSeg > 0) ||
                (windowed.segmentIndex == endSeg && endSeg < lastSegIdx))

        return if (windowed != null && !touchesBoundary) {
            windowed
        } else {
            ForkRouteMatcher.projectOntoPolyline(samplePt, path)
        }
    }

    private fun computeApproachBearing(
        refPath: List<PathPoint>,
        refOrigin: Double,
        junctionDist: Double,
        currentPos: LatLng,
        divergencePoint: LatLng
    ): Double {
        val approachPtBefore = pointAtDistance(
            refPath,
            (junctionDist - APPROACH_LOOKBACK_METERS).coerceAtLeast(refOrigin)
        )
        val useApproachSegment = approachPtBefore != null &&
            GeoUtils.haversineDistanceMeters(
                approachPtBefore.latitude,
                approachPtBefore.longitude,
                divergencePoint.latitude,
                divergencePoint.longitude
            ) > MIN_APPROACH_VECTOR_METERS
        return if (useApproachSegment) {
            GeoUtils.calculateInitialBearing(
                approachPtBefore.latitude,
                approachPtBefore.longitude,
                divergencePoint.latitude,
                divergencePoint.longitude
            )
        } else {
            GeoUtils.calculateInitialBearing(
                currentPos.latitude,
                currentPos.longitude,
                divergencePoint.latitude,
                divergencePoint.longitude
            )
        }
    }

    private fun buildBranchOptions(
        validCandidates: List<CandidateWithProjection>,
        divergencePoint: LatLng,
        approachBearing: Double
    ): List<ForkBranchOption> {
        return validCandidates.map { candidate ->
            val route = candidate.route
            val routeProj = ForkRouteMatcher.projectOntoPolyline(divergencePoint, route.path)
            val routeOrigin = route.path.first().distance
            val branchLookaheadDist = (routeOrigin + routeProj.alongTrackDistance + BRANCH_LOOKAHEAD_METERS)
                .coerceAtMost(route.path.last().distance)
            val branchPtAfter = pointAtDistance(route.path, branchLookaheadDist) ?: divergencePoint

            val branchBearing = GeoUtils.calculateInitialBearing(
                divergencePoint.latitude,
                divergencePoint.longitude,
                branchPtAfter.latitude,
                branchPtAfter.longitude
            )

            val deltaAngle = normalizeAngleDelta(branchBearing, approachBearing)
            val dir = classifyRelativeDirection(deltaAngle)

            ForkBranchOption(
                routeId = route.summary.id,
                routeName = route.summary.name,
                totalDistanceMeters = route.summary.distance,
                totalElevationMeters = route.summary.elevationGain,
                direction = dir,
                bearingDiffDegrees = deltaAngle
            )
        }.sortedBy { it.bearingDiffDegrees }
    }
}
