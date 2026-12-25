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
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.atrainingtracker.trainingtracker.routes

import androidx.compose.runtime.Immutable
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.geo.GeoMath
import com.atrainingtracker.trainingtracker.segments.SegmentWithPath
import com.atrainingtracker.trainingtracker.geo.PathPoint
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max

/**
 * Encapsulates a candidate segment that spatially and directionally matches a route polyline.
 *
 * @property segment The matched segment with metadata and geometry.
 * @property startDistanceMeters The accumulated route distance (in meters) where this segment begins.
 * @property endDistanceMeters The accumulated route distance (in meters) where this segment ends.
 * @property startPathIndex The index in route [PathPoint] list closest to the segment's start coordinate.
 * @property endPathIndex The index in route [PathPoint] list closest to the segment's end coordinate.
 */
@Immutable
data class MatchedRouteSegment(
    val segment: SegmentWithPath,
    val startDistanceMeters: Double,
    val endDistanceMeters: Double,
    val startPathIndex: Int,
    val endPathIndex: Int
)

/**
 * Encapsulates a candidate route that spatially and directionally contains a target segment (REQ-UI-305, ATT-2585).
 *
 * @property route The containing route with metadata and polyline.
 * @property startDistanceMeters The accumulated route distance (in meters) where the segment begins.
 * @property endDistanceMeters The accumulated route distance (in meters) where the segment ends.
 */
@Immutable
data class SegmentMatchedRoute(
    val route: RouteWithPath,
    val startDistanceMeters: Double,
    val endDistanceMeters: Double
)

/**
 * Geodesic spatial corridor and directional traversal engine that correlates saved and starred
 * Strava/local segments along planned routes using orthogonal polyline projection
 * (REQ-UI-302, REQ-UI-317, REQ-GEO-004.1, ATT-2862).
 */
object RouteSegmentMatcher {

    /** Maximum allowed geodesic distance in meters from segment terminal point to route polyline. */
    const val CORRIDOR_TOLERANCE_METERS = 35.0

    /** Maximum allowed angular difference in degrees between segment traversal and route heading. */
    const val MAX_BEARING_DELTA_DEGREES = 45.0

    /** Maximum allowed geodesic distance in meters from segment midpoint to route polyline. */
    const val MIDPOINT_TOLERANCE_METERS = 60.0

    private const val MIN_SPAN_TOLERANCE_METERS = 100.0
    private const val SPAN_TOLERANCE_FRACTION = 0.25
    private const val PATH_INDEX_MIDPOINT_T = 0.5
    private const val METERS_PER_DEGREE_LAT = 111_000.0
    private const val MIN_COS_LAT = 0.01
    private const val MIN_BEARING_DISTANCE_METERS = 0.5
    private const val MIN_MIDPOINT_CHECK_SIZE = 3

    private data class BoundingBox(
        val minLat: Double,
        val maxLat: Double,
        val minLng: Double,
        val maxLng: Double
    ) {
        fun contains(point: LatLng): Boolean {
            return point.latitude in minLat..maxLat && point.longitude in minLng..maxLng
        }
    }

    /** Internal representation of a coordinate orthogonally projected onto a route polyline segment. */
    private data class PathProjection(
        val distanceAlongRouteMeters: Double,
        val crossTrackDistanceMeters: Double,
        val segmentIndex: Int,
        val t: Double,
        val segmentBearing: Double
    )

    /** Candidate forward traversal interval matching a segment along the route. */
    private data class CandidateInterval(
        val startProj: PathProjection,
        val endProj: PathProjection,
        val totalDeviation: Double
    )

    /**
     * Matches candidate segments along a route on [Dispatchers.Default] to avoid blocking UI composition.
     */
    suspend fun matchSegments(
        routePath: List<PathPoint>,
        candidateSegments: List<SegmentWithPath>,
        routeSportType: BSportType = BSportType.UNKNOWN,
        dispatcher: CoroutineDispatcher = Dispatchers.Default
    ): List<MatchedRouteSegment> = withContext(dispatcher) {
        matchSegmentsPure(routePath, candidateSegments, routeSportType)
    }

    /**
     * Pure synchronous matching algorithm for unit tests and headless evaluation.
     */
    fun matchSegmentsPure(
        routePath: List<PathPoint>,
        candidateSegments: List<SegmentWithPath>,
        routeSportType: BSportType = BSportType.UNKNOWN
    ): List<MatchedRouteSegment> {
        if (routePath.size < 2 || candidateSegments.isEmpty()) {
            return emptyList()
        }

        val routeBbox = computeExpandedBoundingBox(routePath, CORRIDOR_TOLERANCE_METERS)
        val matched = mutableListOf<MatchedRouteSegment>()

        for (candidate in candidateSegments) {
            matchSingleCandidate(routePath, routeBbox, candidate, routeSportType)?.let { matched.add(it) }
        }

        return matched.sortedBy { it.startDistanceMeters }
    }

    private fun computeExpandedBoundingBox(path: List<PathPoint>, marginMeters: Double): BoundingBox {
        var minLat = Double.POSITIVE_INFINITY
        var maxLat = Double.NEGATIVE_INFINITY
        var minLng = Double.POSITIVE_INFINITY
        var maxLng = Double.NEGATIVE_INFINITY
        for (pt in path) {
            val lat = pt.latLng.latitude
            val lng = pt.latLng.longitude
            if (lat < minLat) minLat = lat
            if (lat > maxLat) maxLat = lat
            if (lng < minLng) minLng = lng
            if (lng > maxLng) maxLng = lng
        }
        val polewardAbsLat = max(abs(minLat), abs(maxLat))
        val deltaLat = marginMeters / METERS_PER_DEGREE_LAT
        val cosLat = cos(Math.toRadians(polewardAbsLat)).coerceAtLeast(MIN_COS_LAT)
        val deltaLng = marginMeters / (METERS_PER_DEGREE_LAT * cosLat)
        return BoundingBox(
            minLat = minLat - deltaLat,
            maxLat = maxLat + deltaLat,
            minLng = minLng - deltaLng,
            maxLng = maxLng + deltaLng
        )
    }

    private data class PreparedCandidate(
        val startCandidates: List<PathProjection>,
        val endCandidates: List<PathProjection>,
        val segStartBearing: Double,
        val segEndBearing: Double
    )

    private fun matchSingleCandidate(
        routePath: List<PathPoint>,
        routeBbox: BoundingBox,
        candidate: SegmentWithPath,
        routeSportType: BSportType
    ): MatchedRouteSegment? {
        val prepared = prepareCandidateForRoute(routePath, routeBbox, candidate, routeSportType)
            ?: return null
        val bestInterval = findBestForwardInterval(
            routePath = routePath,
            candidate = candidate,
            startCandidates = prepared.startCandidates,
            endCandidates = prepared.endCandidates,
            segStartBearing = prepared.segStartBearing,
            segEndBearing = prepared.segEndBearing
        )
        return bestInterval?.let { toMatchedRouteSegment(candidate, it, routePath.size) }
    }

    private fun prepareCandidateForRoute(
        routePath: List<PathPoint>,
        routeBbox: BoundingBox,
        candidate: SegmentWithPath,
        routeSportType: BSportType
    ): PreparedCandidate? {
        val candidatePath = candidate.path
        val isEligible = candidatePath.size >= 2 &&
            isSportCompatible(candidate.summary.bSportType, routeSportType) &&
            routeBbox.contains(candidatePath.first().latLng) &&
            routeBbox.contains(candidatePath.last().latLng)
        if (!isEligible) return null

        val startCandidates = findCandidateProjections(
            candidatePath.first().latLng,
            routePath,
            CORRIDOR_TOLERANCE_METERS
        )
        val endCandidates = if (startCandidates.isNotEmpty()) {
            findCandidateProjections(candidatePath.last().latLng, routePath, CORRIDOR_TOLERANCE_METERS)
        } else {
            emptyList()
        }
        val segStartBearing = if (startCandidates.isNotEmpty() && endCandidates.isNotEmpty()) {
            computeTerminalBearing(candidatePath, fromStart = true)
        } else {
            null
        }
        val segEndBearing = if (segStartBearing != null) {
            computeTerminalBearing(candidatePath, fromStart = false)
        } else {
            null
        }
        return if (segStartBearing != null && segEndBearing != null) {
            PreparedCandidate(startCandidates, endCandidates, segStartBearing, segEndBearing)
        } else {
            null
        }
    }

    private fun isSportCompatible(candidateSport: BSportType, routeSportType: BSportType): Boolean {
        return candidateSport == BSportType.UNKNOWN ||
            routeSportType == BSportType.UNKNOWN ||
            candidateSport == routeSportType
    }

    private fun findBestForwardInterval(
        routePath: List<PathPoint>,
        candidate: SegmentWithPath,
        startCandidates: List<PathProjection>,
        endCandidates: List<PathProjection>,
        segStartBearing: Double,
        segEndBearing: Double
    ): CandidateInterval? {
        val candidatePath = candidate.path
        val intrinsicDistance = if (candidate.summary.distance_raw > 0.0) {
            candidate.summary.distance_raw
        } else {
            candidatePath.last().distance
        }
        val allowedSpanTolerance = if (intrinsicDistance > 0.0) {
            max(MIN_SPAN_TOLERANCE_METERS, intrinsicDistance * SPAN_TOLERANCE_FRACTION)
        } else {
            Double.MAX_VALUE
        }

        var bestInterval: CandidateInterval? = null
        for (sProj in startCandidates) {
            if (normalizeBearingDiff(segStartBearing, sProj.segmentBearing) > MAX_BEARING_DELTA_DEGREES) {
                continue
            }
            for (eProj in endCandidates) {
                val interval = evaluateInterval(
                    routePath = routePath,
                    candidatePath = candidatePath,
                    sProj = sProj,
                    eProj = eProj,
                    segEndBearing = segEndBearing,
                    intrinsicDistance = intrinsicDistance,
                    allowedSpanTolerance = allowedSpanTolerance
                )
                val isBetter = interval != null &&
                    (bestInterval == null || interval.totalDeviation < bestInterval.totalDeviation)
                if (isBetter) {
                    bestInterval = interval
                }
            }
        }
        return bestInterval
    }

    private fun evaluateInterval(
        routePath: List<PathPoint>,
        candidatePath: List<PathPoint>,
        sProj: PathProjection,
        eProj: PathProjection,
        segEndBearing: Double,
        intrinsicDistance: Double,
        allowedSpanTolerance: Double
    ): CandidateInterval? {
        val isForward = eProj.distanceAlongRouteMeters > sProj.distanceAlongRouteMeters
        val endAligned = normalizeBearingDiff(segEndBearing, eProj.segmentBearing) <= MAX_BEARING_DELTA_DEGREES
        val spanDistance = eProj.distanceAlongRouteMeters - sProj.distanceAlongRouteMeters
        val spanConsistent = intrinsicDistance <= 0.0 || abs(spanDistance - intrinsicDistance) <= allowedSpanTolerance
        if (!isForward || !endAligned || !spanConsistent) return null

        val midpointOk = candidatePath.size < MIN_MIDPOINT_CHECK_SIZE ||
            isMidpointWithinCorridor(routePath, candidatePath, sProj, eProj)
        return if (midpointOk) {
            val deviation = sProj.crossTrackDistanceMeters + eProj.crossTrackDistanceMeters
            CandidateInterval(sProj, eProj, deviation)
        } else {
            null
        }
    }

    private fun isMidpointWithinCorridor(
        routePath: List<PathPoint>,
        candidatePath: List<PathPoint>,
        sProj: PathProjection,
        eProj: PathProjection
    ): Boolean {
        val midPt = candidatePath[candidatePath.size / 2].latLng
        var minMidDist = Double.MAX_VALUE
        val searchStartSeg = sProj.segmentIndex
        val searchEndSeg = (eProj.segmentIndex + 1).coerceAtMost(routePath.size - 1)
        for (k in searchStartSeg until searchEndSeg) {
            val dist = GeoMath.projectPointOntoSegment(midPt, routePath[k].latLng, routePath[k + 1].latLng)
                .crossTrackDistanceMeters
            if (dist < minMidDist) {
                minMidDist = dist
            }
        }
        return minMidDist <= MIDPOINT_TOLERANCE_METERS
    }

    private fun toMatchedRouteSegment(
        candidate: SegmentWithPath,
        interval: CandidateInterval,
        routePathSize: Int
    ): MatchedRouteSegment {
        val s = interval.startProj
        val e = interval.endProj
        val maxIdx = routePathSize - 1
        val startPathIdx = if (s.t >= PATH_INDEX_MIDPOINT_T) {
            (s.segmentIndex + 1).coerceAtMost(maxIdx)
        } else {
            s.segmentIndex
        }
        val endPathIdx = if (e.t >= PATH_INDEX_MIDPOINT_T) {
            (e.segmentIndex + 1).coerceAtMost(maxIdx)
        } else {
            e.segmentIndex
        }
        return MatchedRouteSegment(
            segment = candidate,
            startDistanceMeters = s.distanceAlongRouteMeters,
            endDistanceMeters = e.distanceAlongRouteMeters,
            startPathIndex = startPathIdx,
            endPathIndex = endPathIdx
        )
    }

    /**
     * Computes segment terminal bearing while skipping duplicate/coincident consecutive vertices
     * so degenerate zero-length spans never yield a spurious `0°` North bearing (REQ-GEO-004.1).
     */
    internal fun computeTerminalBearing(path: List<PathPoint>, fromStart: Boolean): Double? {
        if (path.size < 2) return null
        val endpoints = if (fromStart) {
            val anchor = path.first().latLng
            (1 until path.size)
                .map { path[it].latLng }
                .firstOrNull { hasNonZeroSpan(anchor, it) }
                ?.let { anchor to it }
        } else {
            val anchor = path.last().latLng
            (path.size - 2 downTo 0)
                .map { path[it].latLng }
                .firstOrNull { hasNonZeroSpan(it, anchor) }
                ?.let { it to anchor }
        }
        return endpoints?.let { (origin, target) ->
            GeoUtils.calculateInitialBearing(
                origin.latitude,
                origin.longitude,
                target.latitude,
                target.longitude
            )
        }
    }

    private fun computeRouteSegmentBearing(routePath: List<PathPoint>, segmentIndex: Int): Double {
        val p1 = routePath[segmentIndex].latLng
        val p2 = routePath[segmentIndex + 1].latLng
        val endpoints = when {
            hasNonZeroSpan(p1, p2) -> p1 to p2
            else -> ((segmentIndex + 2) until routePath.size)
                .map { routePath[it].latLng }
                .firstOrNull { hasNonZeroSpan(p1, it) }
                ?.let { p1 to it }
                ?: ((segmentIndex - 1) downTo 0)
                    .map { routePath[it].latLng }
                    .firstOrNull { hasNonZeroSpan(it, p2) }
                    ?.let { it to p2 }
        }
        return endpoints?.let { (origin, target) ->
            GeoUtils.calculateInitialBearing(origin.latitude, origin.longitude, target.latitude, target.longitude)
        } ?: 0.0
    }

    private fun hasNonZeroSpan(p1: LatLng, p2: LatLng): Boolean {
        return GeoUtils.haversineDistanceMeters(p1.latitude, p1.longitude, p2.latitude, p2.longitude) >=
            MIN_BEARING_DISTANCE_METERS
    }

    /**
     * Projects a coordinate onto the route polyline and returns candidate local-minimum projections
     * within [maxTolerance] meters, deferring bearing computation strictly to surviving winners.
     */
    private fun findCandidateProjections(
        point: LatLng,
        routePath: List<PathPoint>,
        maxTolerance: Double
    ): List<PathProjection> {
        val rawHits = mutableListOf<PathProjection>()
        for (i in 0 until routePath.size - 1) {
            val p1 = routePath[i]
            val p2 = routePath[i + 1]
            val segProj = GeoMath.projectPointOntoSegment(point, p1.latLng, p2.latLng)
            if (segProj.crossTrackDistanceMeters <= maxTolerance) {
                val segDist = (p2.distance - p1.distance).coerceAtLeast(0.0)
                rawHits.add(
                    PathProjection(
                        distanceAlongRouteMeters = p1.distance + segProj.t * segDist,
                        crossTrackDistanceMeters = segProj.crossTrackDistanceMeters,
                        segmentIndex = i,
                        t = segProj.t,
                        segmentBearing = Double.NaN
                    )
                )
            }
        }
        if (rawHits.isEmpty()) return emptyList()

        val clusters = mutableListOf<PathProjection>()
        var currentBest = rawHits.first()

        for (k in 1 until rawHits.size) {
            val proj = rawHits[k]
            if (proj.segmentIndex == rawHits[k - 1].segmentIndex + 1) {
                if (proj.crossTrackDistanceMeters < currentBest.crossTrackDistanceMeters) {
                    currentBest = proj
                }
            } else {
                clusters.add(withResolvedBearing(currentBest, routePath))
                currentBest = proj
            }
        }
        clusters.add(withResolvedBearing(currentBest, routePath))
        return clusters
    }

    private fun withResolvedBearing(projection: PathProjection, routePath: List<PathPoint>): PathProjection {
        val bearing = computeRouteSegmentBearing(routePath, projection.segmentIndex)
        return projection.copy(segmentBearing = bearing)
    }

    internal fun normalizeBearingDiff(b1: Double, b2: Double): Double =
        GeoUtils.angularDifferenceDegrees(b1, b2)

    /**
     * Identifies which routes from [candidateRoutes] contain the target [segment] in the forward
     * traversal direction within spatial and directional tolerances (REQ-UI-305, ATT-2585).
     *
     * Executes asynchronously on the specified [dispatcher] (default: [Dispatchers.Default]).
     */
    suspend fun findRoutesContainingSegment(
        segment: SegmentWithPath,
        candidateRoutes: List<RouteWithPath>,
        dispatcher: CoroutineDispatcher = Dispatchers.Default
    ): List<SegmentMatchedRoute> = withContext(dispatcher) {
        findRoutesContainingSegmentPure(segment, candidateRoutes)
    }

    /**
     * Pure functional evaluation of candidate routes containing the target segment.
     */
    fun findRoutesContainingSegmentPure(
        segment: SegmentWithPath,
        candidateRoutes: List<RouteWithPath>
    ): List<SegmentMatchedRoute> {
        if (segment.path.size < 2 || candidateRoutes.isEmpty()) return emptyList()

        val matchedRoutes = mutableListOf<SegmentMatchedRoute>()

        for (candidateRoute in candidateRoutes) {
            val matches = matchSegmentsPure(
                routePath = candidateRoute.path,
                candidateSegments = listOf(segment),
                routeSportType = candidateRoute.summary.bSportType
            )
            if (matches.isNotEmpty()) {
                val match = matches.first()
                matchedRoutes.add(
                    SegmentMatchedRoute(
                        route = candidateRoute,
                        startDistanceMeters = match.startDistanceMeters,
                        endDistanceMeters = match.endDistanceMeters
                    )
                )
            }
        }

        return matchedRoutes
    }
}
