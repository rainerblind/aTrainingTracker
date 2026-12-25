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
import com.atrainingtracker.trainingtracker.geo.PathPoint
import com.google.android.gms.maps.model.LatLng
import kotlin.math.abs

/**
 * Configuration parameters for geometric turn cue synthesis (REQ-MAP-028 / ATT-3494).
 */
data class TurnCueDetectorConfig(
    val shortWindowMeters: Double = 10.0,
    val longWindowMeters: Double = 40.0,
    val smoothingRadiusMeters: Double = 2.5,
    val minSeparationMeters: Double = 30.0,
    val minChicaneSeparationMeters: Double = 15.0,
    val startDepartureWindowMeters: Double = 10.0,
    val finishWindowMeters: Double = 10.0,
    val minRouteLengthMeters: Double = 20.0,
    val minPointsCount: Int = 3,
    val thresholdSlightDeg: Float = 25.0f,
    val thresholdRegularDeg: Float = 60.0f,
    val thresholdSharpDeg: Float = 120.0f,
    val thresholdUTurnDeg: Float = 155.0f,
    val hysteresisBufferDeg: Float = 5.0f,
    val apexMinSpatialShiftMeters: Double = 1.0,
    val spikeMaxLegMeters: Double = 5.0,
    val spikeDeflectionThresholdDeg: Float = 165.0f
)

/**
 * Intelligent detector and extractor of turn cues along a route (REQ-MAP-028 / ATT-1450, ATT-3494).
 *
 * Supports two sources:
 * 1. Explicit course points and waypoints stored with [WaypointCategory.TURN_CUE].
 * 2. Geometric polyline analysis synthesizing turn cues from curvature angles with
 *    multi-scale forward sliding windows, distance-weighted circular vector smoothing,
 *    and junction-aware apex conflict resolution.
 */
object TurnCueDetector {

    private const val HALF_CIRCLE_DEGREES = 180.0
    private const val FULL_CIRCLE_DEGREES = 360.0
    private const val HALF_CIRCLE_FLOAT = 180f
    private const val FULL_CIRCLE_FLOAT = 360f
    private const val DEDUP_EPSILON_METERS = 1e-4f
    private const val WINDOW_EPSILON_METERS = 1e-4
    private const val SEGMENT_LEN_EPSILON = 1e-6
    private const val SPIKE_CORRIDOR_TOLERANCE_DEG = 15.0f
    private const val SHORT_UTURN_CONFIRM_DEG = 70.0f
    private const val SHORT_CORNER_PRIORITY_DEG = 40.0f
    private const val LONG_CURVE_THRESHOLD_DEG = 50.0f
    private const val LONG_CURVE_SHORT_CONFIRM_DEG = 15.0f
    private const val PEAK_DELTA_TOLERANCE_DEG = 0.5f
    private const val DEPARTURE_PIN_MIN_DELTA_DEG = 60.0f
    private const val JITTER_CHORD_HALF_SPAN_METERS = 20.0
    private const val JITTER_MIN_PERP_DISP_METERS = 3.5f
    private const val DEFAULT_LEGACY_MIN_SEPARATION_METERS = 30.0

    private data class GeometryBuffers(
        val distances: DoubleArray,
        val rawBearings: FloatArray
    )

    private data class ClusterSpan(
        val startIdx: Int,
        val endIdx: Int,
        val maxDelta: Float
    )

    /**
     * Extracts existing turn waypoints from [route] or synthesizes them from [route.path] geometry.
     */
    fun extractOrDetectCues(
        route: RouteWithPath,
        config: TurnCueDetectorConfig = TurnCueDetectorConfig()
    ): List<TurnCue> {
        val turnWaypoints = route.waypoints.filter { it.type.category == WaypointCategory.TURN_CUE }
        if (turnWaypoints.isNotEmpty()) {
            return turnWaypoints.mapNotNull { wpt ->
                val dir = TurnDirection.fromWaypointType(wpt.type) ?: return@mapNotNull null
                TurnCue(
                    id = wpt.id,
                    latLng = wpt.latLng,
                    distanceFromStart = wpt.distanceFromStart,
                    direction = dir,
                    instruction = wpt.description.ifEmpty { wpt.name },
                    wayName = wpt.name
                )
            }.sortedBy { it.distanceFromStart }
        }

        return detectGeometricCues(route.path, config)
    }

    /**
     * Synthesizes turn cues directly from a list of geographic [LatLng] coordinates.
     * Pure, stateless, thread-safe, and re-entrant.
     */
    fun detectGeometricCuesFromLatLng(
        coordinates: List<LatLng>,
        config: TurnCueDetectorConfig = TurnCueDetectorConfig()
    ): List<TurnCue> {
        if (coordinates.size < config.minPointsCount) return emptyList()
        var cumDist = 0.0
        val path = ArrayList<PathPoint>(coordinates.size)
        path.add(PathPoint(distance = 0.0, latLng = coordinates[0], altitude = 0.0))
        for (i in 1 until coordinates.size) {
            val p1 = coordinates[i - 1]
            val p2 = coordinates[i]
            val d = RouteAutoDetector.computeDistanceMeters(
                p1.latitude,
                p1.longitude,
                p2.latitude,
                p2.longitude
            ).toDouble()
            cumDist += d
            path.add(PathPoint(distance = cumDist, latLng = p2, altitude = 0.0))
        }
        return detectGeometricCues(path, config)
    }

    /**
     * Synthesizes turn cues by analyzing trackpoint heading changes across multi-scale forward sliding windows.
     * Pure, stateless, thread-safe, and re-entrant.
     */
    fun detectGeometricCues(
        path: List<PathPoint>,
        config: TurnCueDetectorConfig = TurnCueDetectorConfig()
    ): List<TurnCue> {
        val sanitized = prepareSanitizedPath(path, config) ?: return emptyList()
        val buffers = computeGeometryBuffers(sanitized)
        val totalDistance = buffers.distances.last()
        return if (totalDistance < config.minRouteLengthMeters) {
            emptyList()
        } else {
            val deltaArray = computeMultiScaleDeltas(sanitized, buffers, totalDistance, config)
            resolveClustersToCues(sanitized, buffers.distances, deltaArray, totalDistance, config)
        }
    }

    private fun prepareSanitizedPath(path: List<PathPoint>, config: TurnCueDetectorConfig): List<PathPoint>? {
        val deduplicated = if (path.size >= config.minPointsCount) deduplicatePath(path) else null
        val sanitized = if (deduplicated != null && deduplicated.size >= config.minPointsCount) {
            rejectMultipathSpikes(deduplicated, config)
        } else {
            null
        }
        return sanitized?.takeIf { it.size >= config.minPointsCount }
    }

    private fun deduplicatePath(path: List<PathPoint>): List<PathPoint> {
        val deduplicated = ArrayList<PathPoint>(path.size)
        deduplicated.add(path[0])
        for (i in 1 until path.size) {
            val prev = deduplicated.last()
            val curr = path[i]
            val d = RouteAutoDetector.computeDistanceMeters(
                prev.latLng.latitude,
                prev.latLng.longitude,
                curr.latLng.latitude,
                curr.latLng.longitude
            )
            if (d >= DEDUP_EPSILON_METERS) {
                deduplicated.add(curr)
            }
        }
        return deduplicated
    }

    private fun rejectMultipathSpikes(
        deduplicated: List<PathPoint>,
        config: TurnCueDetectorConfig
    ): List<PathPoint> {
        val sanitized = ArrayList<PathPoint>(deduplicated.size)
        sanitized.add(deduplicated[0])
        for (sIdx in 1 until deduplicated.size - 1) {
            val prev = sanitized.last()
            val curr = deduplicated[sIdx]
            val next = deduplicated[sIdx + 1]
            if (!isMultipathSpike(prev.latLng, curr.latLng, next.latLng, config)) {
                sanitized.add(curr)
            }
        }
        if (deduplicated.size > 1) {
            sanitized.add(deduplicated.last())
        }
        return sanitized
    }

    private fun isMultipathSpike(
        prev: LatLng,
        curr: LatLng,
        next: LatLng,
        config: TurnCueDetectorConfig
    ): Boolean {
        val d1 = RouteAutoDetector.computeDistanceMeters(prev.latitude, prev.longitude, curr.latitude, curr.longitude)
        val d2 = RouteAutoDetector.computeDistanceMeters(curr.latitude, curr.longitude, next.latitude, next.longitude)
        if (d1 >= config.spikeMaxLegMeters || d2 >= config.spikeMaxLegMeters) return false

        val bIn = RouteAutoDetector.computeBearing(prev, curr)
        val bOut = RouteAutoDetector.computeBearing(curr, next)
        val spikeDelta = abs(computeSignedAngleDelta(bIn, bOut))
        val bCorridor = RouteAutoDetector.computeBearing(prev, next)
        return spikeDelta >= config.spikeDeflectionThresholdDeg &&
            abs(computeSignedAngleDelta(bIn, bCorridor)) <= SPIKE_CORRIDOR_TOLERANCE_DEG
    }

    private fun computeGeometryBuffers(sanitized: List<PathPoint>): GeometryBuffers {
        val m = sanitized.size
        val distances = DoubleArray(m)
        val rawBearings = FloatArray(m - 1)
        distances[0] = 0.0
        for (k in 0 until m - 1) {
            val p1 = sanitized[k].latLng
            val p2 = sanitized[k + 1].latLng
            val segLen = RouteAutoDetector.computeDistanceMeters(
                p1.latitude,
                p1.longitude,
                p2.latitude,
                p2.longitude
            ).toDouble()
            distances[k + 1] = distances[k] + segLen
            rawBearings[k] = RouteAutoDetector.computeBearing(p1.latitude, p1.longitude, p2.latitude, p2.longitude)
        }
        return GeometryBuffers(distances, rawBearings)
    }

    private fun computeMultiScaleDeltas(
        sanitized: List<PathPoint>,
        buffers: GeometryBuffers,
        totalDistance: Double,
        config: TurnCueDetectorConfig
    ): FloatArray {
        val m = sanitized.size
        val deltaArray = FloatArray(m)
        val shortPointers = IntArray(2)
        val longPointers = IntArray(2)

        for (i in 1 until m - 1) {
            val dCur = buffers.distances[i]
            val isDepartureZone = dCur <= config.startDepartureWindowMeters
            val deltaShort = computeWindowDelta(
                sanitized = sanitized,
                buffers = buffers,
                index = i,
                windowMeters = config.shortWindowMeters,
                totalDistance = totalDistance,
                isDepartureZone = isDepartureZone,
                pointers = shortPointers
            )
            val deltaLong = computeWindowDelta(
                sanitized = sanitized,
                buffers = buffers,
                index = i,
                windowMeters = config.longWindowMeters,
                totalDistance = totalDistance,
                isDepartureZone = isDepartureZone,
                pointers = longPointers
            )
            deltaArray[i] = selectMultiScaleDelta(deltaShort, deltaLong, isDepartureZone, config)
        }
        return deltaArray
    }

    @Suppress("LongParameterList")
    private fun computeWindowDelta(
        sanitized: List<PathPoint>,
        buffers: GeometryBuffers,
        index: Int,
        windowMeters: Double,
        totalDistance: Double,
        isDepartureZone: Boolean,
        pointers: IntArray
    ): Float {
        val m = sanitized.size
        val distances = buffers.distances
        val rawBearings = buffers.rawBearings
        val dCur = distances[index]
        val curLat = sanitized[index].latLng.latitude
        val curLon = sanitized[index].latLng.longitude

        val dIn = maxOf(0.0, dCur - windowMeters)
        while (pointers[0] < index - 1 && distances[pointers[0] + 1] <= dIn) {
            pointers[0]++
        }
        val prevIdx = pointers[0]
        val bIn = if (isDepartureZone || prevIdx + 1 == index || (dCur - dIn) <= WINDOW_EPSILON_METERS) {
            rawBearings[maxOf(0, index - 1)]
        } else {
            computeIncomingChordBearing(sanitized, distances, prevIdx, dIn, windowMeters, curLat, curLon)
        }

        val dOut = minOf(totalDistance, dCur + windowMeters)
        if (pointers[1] < index + 1) pointers[1] = index + 1
        while (pointers[1] < m - 1 && distances[pointers[1]] < dOut) {
            pointers[1]++
        }
        val nextIdx = pointers[1]
        val bOut = if (nextIdx == index + 1 || (dOut - dCur) <= WINDOW_EPSILON_METERS) {
            rawBearings[minOf(m - 2, index)]
        } else {
            computeOutgoingChordBearing(sanitized, distances, nextIdx, dOut, windowMeters, curLat, curLon)
        }
        return computeSignedAngleDelta(bIn, bOut)
    }

    @Suppress("LongParameterList")
    private fun computeIncomingChordBearing(
        sanitized: List<PathPoint>,
        distances: DoubleArray,
        prevIdx: Int,
        dIn: Double,
        windowMeters: Double,
        curLat: Double,
        curLon: Double
    ): Float {
        val p0 = sanitized[prevIdx].latLng
        val p1 = sanitized[prevIdx + 1].latLng
        val segLen = distances[prevIdx + 1] - distances[prevIdx]
        return if (segLen > windowMeters) {
            val t = if (segLen > SEGMENT_LEN_EPSILON) ((dIn - distances[prevIdx]) / segLen).coerceIn(0.0, 1.0) else 0.0
            val latIn = p0.latitude + t * (p1.latitude - p0.latitude)
            val lonIn = interpolateLongitude(p0.longitude, p1.longitude, t)
            RouteAutoDetector.computeBearing(latIn, lonIn, curLat, curLon)
        } else {
            RouteAutoDetector.computeBearing(p0.latitude, p0.longitude, curLat, curLon)
        }
    }

    @Suppress("LongParameterList")
    private fun computeOutgoingChordBearing(
        sanitized: List<PathPoint>,
        distances: DoubleArray,
        nextIdx: Int,
        dOut: Double,
        windowMeters: Double,
        curLat: Double,
        curLon: Double
    ): Float {
        val p0 = sanitized[nextIdx - 1].latLng
        val p1 = sanitized[nextIdx].latLng
        val segLen = distances[nextIdx] - distances[nextIdx - 1]
        return if (segLen > windowMeters) {
            val t = if (segLen > SEGMENT_LEN_EPSILON) {
                ((dOut - distances[nextIdx - 1]) / segLen).coerceIn(0.0, 1.0)
            } else {
                0.0
            }
            val latOut = p0.latitude + t * (p1.latitude - p0.latitude)
            val lonOut = interpolateLongitude(p0.longitude, p1.longitude, t)
            RouteAutoDetector.computeBearing(curLat, curLon, latOut, lonOut)
        } else {
            RouteAutoDetector.computeBearing(curLat, curLon, p1.latitude, p1.longitude)
        }
    }

    private fun selectMultiScaleDelta(
        deltaShort: Float,
        deltaLong: Float,
        isDepartureZone: Boolean,
        config: TurnCueDetectorConfig
    ): Float = when {
        isDepartureZone -> if (abs(deltaShort) >= config.thresholdRegularDeg) deltaShort else 0.0f
        abs(deltaLong) >= config.thresholdUTurnDeg && abs(deltaShort) >= SHORT_UTURN_CONFIRM_DEG -> deltaLong
        abs(deltaShort) >= SHORT_CORNER_PRIORITY_DEG -> deltaShort
        abs(deltaLong) >= LONG_CURVE_THRESHOLD_DEG && abs(deltaShort) >= LONG_CURVE_SHORT_CONFIRM_DEG -> deltaLong
        abs(deltaShort) >= config.thresholdSlightDeg -> deltaShort
        else -> 0.0f
    }

    private fun resolveClustersToCues(
        sanitized: List<PathPoint>,
        distances: DoubleArray,
        deltaArray: FloatArray,
        totalDistance: Double,
        config: TurnCueDetectorConfig
    ): List<TurnCue> {
        val m = sanitized.size
        val cues = ArrayList<TurnCue>()
        var lastDelta = 0.0f
        val finishLimit = totalDistance - config.finishWindowMeters
        var i = 1

        while (i < m - 1 && distances[i] <= finishLimit) {
            if (abs(deltaArray[i]) < config.thresholdSlightDeg) {
                i++
                continue
            }

            val cluster = scanContiguousCluster(i, m, distances, deltaArray, finishLimit, config)
            val iApex = locateClusterApex(cluster, deltaArray)
            val isDeparture = distances[iApex] <= config.startDepartureWindowMeters &&
                abs(cluster.maxDelta) >= DEPARTURE_PIN_MIN_DELTA_DEG

            if (isDeparture || passesJitterDisplacementGuard(sanitized, distances, iApex)) {
                val candidateDist = if (isDeparture) 0.0 else distances[iApex]
                val candidateLatLng = if (isDeparture) sanitized.first().latLng else sanitized[iApex].latLng
                val candidateCue = TurnCue(
                    id = iApex.toLong(),
                    latLng = candidateLatLng,
                    distanceFromStart = candidateDist,
                    direction = classifyTurn(cluster.maxDelta, config)
                )
                lastDelta = appendOrMergeCue(cues, candidateCue, cluster.maxDelta, lastDelta, config)
            }
            i = cluster.endIdx + 1
        }
        return cues
    }

    @Suppress("LongParameterList")
    private fun scanContiguousCluster(
        startIdx: Int,
        m: Int,
        distances: DoubleArray,
        deltaArray: FloatArray,
        finishLimit: Double,
        config: TurnCueDetectorConfig
    ): ClusterSpan {
        val d0 = deltaArray[startIdx]
        val maneuverSign = if (d0 >= 0f) 1 else -1
        var clusterEnd = startIdx
        var maxDelta = d0
        var scan = startIdx + 1

        while (scan < m - 1 && distances[scan] <= finishLimit) {
            val dScan = deltaArray[scan]
            val sameDirection = abs(dScan) >= config.thresholdSlightDeg &&
                ((dScan >= 0f && maneuverSign > 0) || (dScan < 0f && maneuverSign < 0))
            if (!sameDirection) break
            clusterEnd = scan
            if (abs(dScan) > abs(maxDelta)) maxDelta = dScan
            scan++
        }
        return ClusterSpan(startIdx, clusterEnd, maxDelta)
    }

    private fun locateClusterApex(cluster: ClusterSpan, deltaArray: FloatArray): Int {
        var peakStart = cluster.startIdx
        var peakEnd = cluster.startIdx
        val peakThreshold = abs(cluster.maxDelta) - PEAK_DELTA_TOLERANCE_DEG

        for (cIdx in cluster.startIdx..cluster.endIdx) {
            if (abs(deltaArray[cIdx]) >= peakThreshold) {
                val shouldAdvancePeakStart = peakStart == cluster.startIdx &&
                    cIdx > cluster.startIdx &&
                    abs(deltaArray[cluster.startIdx]) < peakThreshold
                if (shouldAdvancePeakStart) {
                    peakStart = cIdx
                }
                peakEnd = cIdx
            }
        }
        return peakStart + (peakEnd - peakStart) / 2
    }

    private fun passesJitterDisplacementGuard(
        sanitized: List<PathPoint>,
        distances: DoubleArray,
        iApex: Int
    ): Boolean {
        val m = sanitized.size
        var prevIdx = iApex
        while (prevIdx > 0 && distances[iApex] - distances[prevIdx] < JITTER_CHORD_HALF_SPAN_METERS) {
            prevIdx--
        }
        var nextIdx = iApex
        while (nextIdx < m - 1 && distances[nextIdx] - distances[iApex] < JITTER_CHORD_HALF_SPAN_METERS) {
            nextIdx++
        }
        val h = RouteAutoDetector.distanceToSegmentMeters(
            sanitized[iApex].latLng.latitude,
            sanitized[iApex].latLng.longitude,
            sanitized[prevIdx].latLng,
            sanitized[nextIdx].latLng
        )
        return h >= JITTER_MIN_PERP_DISP_METERS
    }

    private fun appendOrMergeCue(
        cues: MutableList<TurnCue>,
        candidateCue: TurnCue,
        maxDelta: Float,
        lastDelta: Float,
        config: TurnCueDetectorConfig
    ): Float {
        if (cues.isEmpty()) {
            cues.add(candidateCue)
            return maxDelta
        }
        val lastCue = cues.last()
        val distDiff = candidateCue.distanceFromStart - lastCue.distanceFromStart
        val isOppositeDirection = (maxDelta * lastDelta < 0.0f)
        return when {
            distDiff >= config.minSeparationMeters - 1.0 -> {
                cues.add(candidateCue)
                maxDelta
            }
            isOppositeDirection && distDiff >= config.minChicaneSeparationMeters -> {
                cues.add(candidateCue)
                maxDelta
            }
            !isOppositeDirection && abs(maxDelta) >= abs(lastDelta) + config.hysteresisBufferDeg -> {
                val shiftEnough = abs(candidateCue.distanceFromStart - lastCue.distanceFromStart) >=
                    config.apexMinSpatialShiftMeters
                val targetDist = if (shiftEnough) candidateCue.distanceFromStart else lastCue.distanceFromStart
                val targetLatLng = if (shiftEnough) candidateCue.latLng else lastCue.latLng
                cues[cues.size - 1] = candidateCue.copy(distanceFromStart = targetDist, latLng = targetLatLng)
                maxDelta
            }
            else -> lastDelta
        }
    }

    /**
     * Backward-compatible overload for legacy callers.
     */
    fun detectGeometricCues(
        path: List<PathPoint>,
        minAngle: Float,
        minSeparationMeters: Double = DEFAULT_LEGACY_MIN_SEPARATION_METERS
    ): List<TurnCue> = detectGeometricCues(
        path,
        TurnCueDetectorConfig(
            thresholdSlightDeg = minAngle,
            minSeparationMeters = minSeparationMeters
        )
    )

    private fun wrapDegrees180(degrees: Double): Double {
        var normalized = degrees
        while (normalized > HALF_CIRCLE_DEGREES) normalized -= FULL_CIRCLE_DEGREES
        while (normalized < -HALF_CIRCLE_DEGREES) normalized += FULL_CIRCLE_DEGREES
        return normalized
    }

    /**
     * Interpolates longitude along the shortest arc across the ±180° antimeridian and normalizes
     * the result to `[-180.0, 180.0]` (REQ-MAP-028.7).
     */
    internal fun interpolateLongitude(lon0: Double, lon1: Double, t: Double): Double {
        if (!lon0.isFinite() || !lon1.isFinite() || !t.isFinite()) {
            return if (lon0.isFinite()) lon0 else 0.0
        }
        val deltaLon = wrapDegrees180(lon1 - lon0)
        return wrapDegrees180(lon0 + t * deltaLon)
    }

    /**
     * Calculates the signed difference in heading between two bearings:
     * - Positive value: Clockwise / Turn Right.
     * - Negative value: Counter-clockwise / Turn Left.
     */
    fun computeSignedAngleDelta(bearingFrom: Float, bearingTo: Float): Float {
        if (!bearingFrom.isFinite() || !bearingTo.isFinite()) return 0f
        var diff = (bearingTo - bearingFrom) % FULL_CIRCLE_FLOAT
        if (diff > HALF_CIRCLE_FLOAT) diff -= FULL_CIRCLE_FLOAT
        if (diff <= -HALF_CIRCLE_FLOAT) diff += FULL_CIRCLE_FLOAT
        return diff
    }

    /**
     * Classifies a signed angular heading change into a [TurnDirection] (REQ-MAP-028.7).
     * Non-finite (`NaN`, `±Infinity`), zero (`0f`), and sub-threshold deltas classify as [TurnDirection.STRAIGHT].
     */
    fun classifyTurn(
        deltaDegrees: Float,
        config: TurnCueDetectorConfig = TurnCueDetectorConfig()
    ): TurnDirection {
        if (!deltaDegrees.isFinite() || deltaDegrees == 0f) return TurnDirection.STRAIGHT
        val absDelta = abs(deltaDegrees)
        return when {
            absDelta < config.thresholdSlightDeg -> TurnDirection.STRAIGHT
            absDelta >= config.thresholdUTurnDeg -> TurnDirection.U_TURN
            deltaDegrees > 0f -> when {
                absDelta < config.thresholdRegularDeg -> TurnDirection.SLIGHT_RIGHT
                absDelta < config.thresholdSharpDeg -> TurnDirection.RIGHT
                else -> TurnDirection.SHARP_RIGHT
            }
            else -> when {
                absDelta < config.thresholdRegularDeg -> TurnDirection.SLIGHT_LEFT
                absDelta < config.thresholdSharpDeg -> TurnDirection.LEFT
                else -> TurnDirection.SHARP_LEFT
            }
        }
    }
}
