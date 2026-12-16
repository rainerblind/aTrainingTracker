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
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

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
            val d = RouteAutoDetector.computeDistanceMeters(p1.latitude, p1.longitude, p2.latitude, p2.longitude).toDouble()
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
        if (path.size < config.minPointsCount) return emptyList()

        // 1. Pre-filtering: Duplicate point elimination (delta s < 10^-4 m)
        val deduplicated = ArrayList<PathPoint>(path.size)
        deduplicated.add(path[0])
        for (i in 1 until path.size) {
            val prev = deduplicated.last()
            val curr = path[i]
            val d = RouteAutoDetector.computeDistanceMeters(
                prev.latLng.latitude, prev.latLng.longitude,
                curr.latLng.latitude, curr.latLng.longitude
            )
            if (d >= 1e-4f) {
                deduplicated.add(curr)
            }
        }
        if (deduplicated.size < config.minPointsCount) return emptyList()

        // 2. Pre-filtering: Single-pass multipath rebound spike rejection
        val sanitized = ArrayList<PathPoint>(deduplicated.size)
        sanitized.add(deduplicated[0])
        var sIdx = 1
        while (sIdx < deduplicated.size - 1) {
            val prev = sanitized.last()
            val curr = deduplicated[sIdx]
            val next = deduplicated[sIdx + 1]

            val d1 = RouteAutoDetector.computeDistanceMeters(
                prev.latLng.latitude, prev.latLng.longitude,
                curr.latLng.latitude, curr.latLng.longitude
            )
            val d2 = RouteAutoDetector.computeDistanceMeters(
                curr.latLng.latitude, curr.latLng.longitude,
                next.latLng.latitude, next.latLng.longitude
            )

            if (d1 < config.spikeMaxLegMeters && d2 < config.spikeMaxLegMeters) {
                val bIn = RouteAutoDetector.computeBearing(prev.latLng, curr.latLng)
                val bOut = RouteAutoDetector.computeBearing(curr.latLng, next.latLng)
                val spikeDelta = abs(computeSignedAngleDelta(bIn, bOut))
                if (spikeDelta >= config.spikeDeflectionThresholdDeg) {
                    val bCorridor = RouteAutoDetector.computeBearing(prev.latLng, next.latLng)
                    val corridorDelta = abs(computeSignedAngleDelta(bIn, bCorridor))
                    if (corridorDelta <= 15.0f) {
                        // Multipath spike detected, omit curr
                        sIdx++
                        continue
                    }
                }
            }
            sanitized.add(curr)
            sIdx++
        }
        if (deduplicated.size > 1) {
            sanitized.add(deduplicated.last())
        }
        if (sanitized.size < config.minPointsCount) return emptyList()

        // 3. Pre-allocated flat primitive buffers & spherical geodesics
        val m = sanitized.size
        val distances = DoubleArray(m)
        val rawBearings = FloatArray(m - 1)

        distances[0] = 0.0
        for (k in 0 until m - 1) {
            val p1 = sanitized[k].latLng
            val p2 = sanitized[k + 1].latLng
            val segLen = RouteAutoDetector.computeDistanceMeters(
                p1.latitude, p1.longitude,
                p2.latitude, p2.longitude
            ).toDouble()
            distances[k + 1] = distances[k] + segLen
            rawBearings[k] = RouteAutoDetector.computeBearing(
                p1.latitude, p1.longitude,
                p2.latitude, p2.longitude
            )
        }

        val totalDistance = distances[m - 1]
        if (totalDistance < config.minRouteLengthMeters) {
            return emptyList()
        }

        // 4. Multi-scale lookaround chords with monotonic pointers & continuous boundary interpolation
        val deltaArray = FloatArray(m)

        var prevShort = 0
        var nextShort = 0
        var prevLong = 0
        var nextLong = 0

        for (i in 1 until m - 1) {
            val dCur = distances[i]
            val curLat = sanitized[i].latLng.latitude
            val curLon = sanitized[i].latLng.longitude
            val isDepartureZone = dCur <= config.startDepartureWindowMeters

            // --- Short Window (W = config.shortWindowMeters) ---
            val dInShort = maxOf(0.0, dCur - config.shortWindowMeters)
            while (prevShort < i - 1 && distances[prevShort + 1] <= dInShort) {
                prevShort++
            }
            val bInShort = if (isDepartureZone || prevShort + 1 == i || (dCur - dInShort) <= 1e-4) {
                rawBearings[maxOf(0, i - 1)]
            } else {
                val p0 = sanitized[prevShort].latLng
                val p1 = sanitized[prevShort + 1].latLng
                val segLen = distances[prevShort + 1] - distances[prevShort]
                if (segLen > config.shortWindowMeters) {
                    val t = if (segLen > 1e-6) ((dInShort - distances[prevShort]) / segLen).coerceIn(0.0, 1.0) else 0.0
                    val latIn = p0.latitude + t * (p1.latitude - p0.latitude)
                    val lonIn = interpolateLongitude(p0.longitude, p1.longitude, t)
                    RouteAutoDetector.computeBearing(latIn, lonIn, curLat, curLon)
                } else {
                    RouteAutoDetector.computeBearing(p0.latitude, p0.longitude, curLat, curLon)
                }
            }

            val dOutShort = minOf(totalDistance, dCur + config.shortWindowMeters)
            if (nextShort < i + 1) nextShort = i + 1
            while (nextShort < m - 1 && distances[nextShort] < dOutShort) {
                nextShort++
            }
            val bOutShort = if (nextShort == i + 1 || (dOutShort - dCur) <= 1e-4) {
                rawBearings[minOf(m - 2, i)]
            } else {
                val p0 = sanitized[nextShort - 1].latLng
                val p1 = sanitized[nextShort].latLng
                val segLen = distances[nextShort] - distances[nextShort - 1]
                if (segLen > config.shortWindowMeters) {
                    val t = if (segLen > 1e-6) ((dOutShort - distances[nextShort - 1]) / segLen).coerceIn(0.0, 1.0) else 0.0
                    val latOut = p0.latitude + t * (p1.latitude - p0.latitude)
                    val lonOut = interpolateLongitude(p0.longitude, p1.longitude, t)
                    RouteAutoDetector.computeBearing(curLat, curLon, latOut, lonOut)
                } else {
                    RouteAutoDetector.computeBearing(curLat, curLon, p1.latitude, p1.longitude)
                }
            }
            val deltaShort = computeSignedAngleDelta(bInShort, bOutShort)

            // --- Long Window (W = config.longWindowMeters) ---
            val dInLong = maxOf(0.0, dCur - config.longWindowMeters)
            while (prevLong < i - 1 && distances[prevLong + 1] <= dInLong) {
                prevLong++
            }
            val bInLong = if (isDepartureZone || prevLong + 1 == i || (dCur - dInLong) <= 1e-4) {
                rawBearings[maxOf(0, i - 1)]
            } else {
                val p0 = sanitized[prevLong].latLng
                val p1 = sanitized[prevLong + 1].latLng
                val segLen = distances[prevLong + 1] - distances[prevLong]
                if (segLen > config.longWindowMeters) {
                    val t = if (segLen > 1e-6) ((dInLong - distances[prevLong]) / segLen).coerceIn(0.0, 1.0) else 0.0
                    val latIn = p0.latitude + t * (p1.latitude - p0.latitude)
                    val lonIn = interpolateLongitude(p0.longitude, p1.longitude, t)
                    RouteAutoDetector.computeBearing(latIn, lonIn, curLat, curLon)
                } else {
                    RouteAutoDetector.computeBearing(p0.latitude, p0.longitude, curLat, curLon)
                }
            }

            val dOutLong = minOf(totalDistance, dCur + config.longWindowMeters)
            if (nextLong < i + 1) nextLong = i + 1
            while (nextLong < m - 1 && distances[nextLong] < dOutLong) {
                nextLong++
            }
            val bOutLong = if (nextLong == i + 1 || (dOutLong - dCur) <= 1e-4) {
                rawBearings[minOf(m - 2, i)]
            } else {
                val p0 = sanitized[nextLong - 1].latLng
                val p1 = sanitized[nextLong].latLng
                val segLen = distances[nextLong] - distances[nextLong - 1]
                if (segLen > config.longWindowMeters) {
                    val t = if (segLen > 1e-6) ((dOutLong - distances[nextLong - 1]) / segLen).coerceIn(0.0, 1.0) else 0.0
                    val latOut = p0.latitude + t * (p1.latitude - p0.latitude)
                    val lonOut = interpolateLongitude(p0.longitude, p1.longitude, t)
                    RouteAutoDetector.computeBearing(curLat, curLon, latOut, lonOut)
                } else {
                    RouteAutoDetector.computeBearing(curLat, curLon, p1.latitude, p1.longitude)
                }
            }
            val deltaLong = computeSignedAngleDelta(bInLong, bOutLong)

            // Multi-scale selection: Local corners take precedence, long window for sweeping curves
            deltaArray[i] = when {
                isDepartureZone -> if (abs(deltaShort) >= config.thresholdRegularDeg) deltaShort else 0.0f
                abs(deltaLong) >= config.thresholdUTurnDeg && abs(deltaShort) >= 70.0f -> deltaLong
                abs(deltaShort) >= 40.0f -> deltaShort
                abs(deltaLong) >= 50.0f && abs(deltaShort) >= 15.0f -> deltaLong
                abs(deltaShort) >= config.thresholdSlightDeg -> deltaShort
                else -> 0.0f
            }
        }

        // 6. Contiguous cluster apex localization & conflict resolution
        val cues = ArrayList<TurnCue>()
        var lastDelta = 0.0f
        val finishLimit = totalDistance - config.finishWindowMeters
        var i = 1

        while (i < m - 1 && distances[i] <= finishLimit) {
            val d0 = deltaArray[i]
            if (abs(d0) >= config.thresholdSlightDeg) {
                val maneuverSign = if (d0 >= 0f) 1 else -1

                var clusterStart = i
                var clusterEnd = i
                var maxDelta = d0

                var scan = i + 1
                while (scan < m - 1 && distances[scan] <= finishLimit) {
                    val dScan = deltaArray[scan]
                    if (abs(dScan) >= config.thresholdSlightDeg) {
                        val sSign = if (dScan >= 0f) 1 else -1
                        if (sSign == maneuverSign) {
                            clusterEnd = scan
                            if (abs(dScan) > abs(maxDelta)) {
                                maxDelta = dScan
                            }
                            scan++
                            continue
                        }
                    }
                    break
                }

                // Locate apex vertex with peak delta & midpoint tie-breaking
                var peakStart = clusterStart
                var peakEnd = clusterStart
                val peakAbs = abs(maxDelta)

                for (cIdx in clusterStart..clusterEnd) {
                    val absD = abs(deltaArray[cIdx])
                    if (absD >= peakAbs - 0.5f) {
                        if (peakStart == clusterStart && cIdx > clusterStart && abs(deltaArray[clusterStart]) < peakAbs - 0.5f) {
                            peakStart = cIdx
                        }
                        peakEnd = cIdx
                    }
                }

                val iApex = peakStart + (peakEnd - peakStart) / 2

                // Departure window clamping: turns within [0, 10m] are pinned to 0.0m
                val isDeparture = distances[iApex] <= config.startDepartureWindowMeters && abs(maxDelta) >= 60.0f

                // Perpendicular displacement jitter guard (filters lateral GPS jitter <= 3.5m)
                if (!isDeparture) {
                    var prevIdx = iApex
                    while (prevIdx > 0 && distances[iApex] - distances[prevIdx] < 20.0) {
                        prevIdx--
                    }
                    var nextIdx = iApex
                    while (nextIdx < m - 1 && distances[nextIdx] - distances[iApex] < 20.0) {
                        nextIdx++
                    }
                    val h = RouteAutoDetector.distanceToSegmentMeters(
                        sanitized[iApex].latLng.latitude, sanitized[iApex].latLng.longitude,
                        sanitized[prevIdx].latLng, sanitized[nextIdx].latLng
                    )
                    if (h < 3.5f) {
                        i = clusterEnd + 1
                        continue
                    }
                }

                val candidateDist = if (isDeparture) 0.0 else distances[iApex]
                val candidateLatLng = if (isDeparture) sanitized.first().latLng else sanitized[iApex].latLng

                val candidateDirection = classifyTurn(maxDelta, config)
                val candidateCue = TurnCue(
                    id = iApex.toLong(),
                    latLng = candidateLatLng,
                    distanceFromStart = candidateDist,
                    direction = candidateDirection
                )

                // Junction-aware conflict resolution
                if (cues.isNotEmpty()) {
                    val lastCue = cues.last()
                    val distDiff = candidateDist - lastCue.distanceFromStart

                    if (distDiff < config.minSeparationMeters - 1.0) {
                        val isOppositeDirection = (maxDelta * lastDelta < 0.0f)
                        if (isOppositeDirection && distDiff >= config.minChicaneSeparationMeters) {
                            cues.add(candidateCue)
                            lastDelta = maxDelta
                        } else if (!isOppositeDirection && abs(maxDelta) >= abs(lastDelta) + config.hysteresisBufferDeg) {
                            val targetDist = if (abs(candidateDist - lastCue.distanceFromStart) >= config.apexMinSpatialShiftMeters) candidateDist else lastCue.distanceFromStart
                            val targetLatLng = if (abs(candidateDist - lastCue.distanceFromStart) >= config.apexMinSpatialShiftMeters) candidateLatLng else lastCue.latLng
                            cues[cues.size - 1] = candidateCue.copy(distanceFromStart = targetDist, latLng = targetLatLng)
                            lastDelta = maxDelta
                        }
                    } else {
                        cues.add(candidateCue)
                        lastDelta = maxDelta
                    }
                } else {
                    cues.add(candidateCue)
                    lastDelta = maxDelta
                }

                i = clusterEnd + 1
            } else {
                i++
            }
        }

        return cues
    }

    /**
     * Backward-compatible overload for legacy callers.
     */
    fun detectGeometricCues(
        path: List<PathPoint>,
        minAngle: Float,
        minSeparationMeters: Double = 30.0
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
        var diff = (bearingTo - bearingFrom) % 360f
        if (diff > 180f) diff -= 360f
        if (diff <= -180f) diff += 360f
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
