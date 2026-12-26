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

package com.atrainingtracker.trainingtracker.climbs

import android.content.Context
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.banalservice.sensor.formater.GradeFormatter
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import kotlin.math.abs
import kotlin.math.max

/**
 * Pure mathematical engine for detecting and categorizing sustained ascents from path elevation profiles
 * (REQ-MAP-027, TST-MAP-029, REQ-GEO-005.1).
 */
object ClimbDetector {

    private const val DEFAULT_MIN_LENGTH_METERS = 500.0
    private const val DEFAULT_MIN_GRADE_PERCENT = 3.0
    private const val DEFAULT_MIN_GAIN_METERS = 20.0
    private const val DEFAULT_MAX_DIP_DESCENT_METERS = 15.0
    private const val DEFAULT_MAX_DIP_DISTANCE_METERS = 150.0

    // Physical plausibility and spike guard thresholds (REQ-CLM-009.1)
    private const val MAX_STEP_ALT_DELTA_METERS = 25.0
    private const val MAX_STEP_GRADE_PERCENT = 45.0
    private const val MAX_PLAUSIBLE_AVG_GRADE_PERCENT = 25.0
    private const val MAX_PLAUSIBLE_MAX_GRADE_PERCENT = 45.0
    private const val CALIBRATION_SNAP_DROP_METERS = 35.0
    private const val CALIBRATION_SNAP_DISTANCE_METERS = 50.0
    private const val MIN_STEP_GRADE_DIST_METERS = 10.0
    private const val MIN_LOCAL_GRADE_SPAN_METERS = 20.0
    private const val MIN_MAX_GRADE_WINDOW_METERS = 5.0
    private const val PERCENT_SCALE = 100.0

    private data class CandidateOutcome(val climb: Climb?, val nextIndex: Int)

    /**
     * Detects qualifying climbs from a list of sequential route [points].
     */
    fun detectClimbs(
        points: List<PathPoint>,
        minLengthMeters: Double = DEFAULT_MIN_LENGTH_METERS,
        minGradePercent: Double = DEFAULT_MIN_GRADE_PERCENT,
        minGainMeters: Double = DEFAULT_MIN_GAIN_METERS,
        routeId: Long? = null,
        context: Context? = null
    ): List<Climb> {
        val validPoints = points.filter {
            val alt = it.altitude
            alt != null && alt.isFinite() && it.distance.isFinite() &&
                it.latLng.latitude.isFinite() && it.latLng.longitude.isFinite()
        }
        if (validPoints.size < 2) return emptyList()

        val climbs = mutableListOf<Climb>()
        var i = 0
        while (i < validPoints.size - 1) {
            val startAlt = validPoints[i].altitude!!
            val nextAlt = validPoints[i + 1].altitude!!
            if (nextAlt <= startAlt) {
                i++
                continue
            }

            val peakIdx = scanAscentPeak(validPoints, i)
            val outcome = resolveCandidateClimb(
                validPoints, i, peakIdx, minLengthMeters, minGradePercent, minGainMeters, routeId, context
            )
            if (outcome.climb != null) {
                climbs.add(outcome.climb)
            }
            i = outcome.nextIndex
        }
        return climbs
    }

    private fun scanAscentPeak(points: List<PathPoint>, startIdx: Int): Int {
        var peakIdx = startIdx + 1
        var maxAlt = points[startIdx].altitude!!
        var dipDescent = 0.0
        var dipDistance = 0.0
        var j = startIdx + 1
        var scanning = true

        while (j < points.size && scanning) {
            val currentAlt = points[j].altitude!!
            val prevAlt = points[j - 1].altitude!!
            val deltaAlt = currentAlt - prevAlt
            val deltaDist = points[j].distance - points[j - 1].distance

            if (isDiscontinuousStep(deltaDist, deltaAlt)) {
                scanning = false
            } else if (currentAlt > maxAlt) {
                maxAlt = currentAlt
                peakIdx = j
                dipDescent = 0.0
                dipDistance = 0.0
                j++
            } else {
                if (deltaAlt < 0.0) {
                    dipDescent += -deltaAlt
                }
                dipDistance += deltaDist
                scanning = dipDescent <= DEFAULT_MAX_DIP_DESCENT_METERS &&
                    dipDistance <= DEFAULT_MAX_DIP_DISTANCE_METERS
                if (scanning) j++
            }
        }
        return peakIdx
    }

    private fun isDiscontinuousStep(deltaDist: Double, deltaAlt: Double): Boolean {
        if (!deltaDist.isFinite() || deltaDist < 0.0) return true
        // Non-physical vertical step jump: |deltaAlt| > 25m within <= 50m or > 45% over >= 10m
        val shortJump = deltaDist <= CALIBRATION_SNAP_DISTANCE_METERS && abs(deltaAlt) > MAX_STEP_ALT_DELTA_METERS
        val steepStep = deltaDist >= MIN_STEP_GRADE_DIST_METERS &&
            (deltaAlt / deltaDist) * PERCENT_SCALE > MAX_STEP_GRADE_PERCENT
        return shortJump || steepStep
    }

    @Suppress("LongParameterList")
    private fun resolveCandidateClimb(
        points: List<PathPoint>,
        startIdx: Int,
        peakIdx: Int,
        minLengthMeters: Double,
        minGradePercent: Double,
        minGainMeters: Double,
        routeId: Long?,
        context: Context?
    ): CandidateOutcome {
        val dist = points[peakIdx].distance - points[startIdx].distance
        val gain = points[peakIdx].altitude!! - points[startIdx].altitude!!
        val avgGrade = if (dist > 0.0) (gain / dist) * PERCENT_SCALE else 0.0
        val hasCalibrationSnap = hasPostSummitCalibrationSnap(points, peakIdx)

        val directQualifies = dist >= minLengthMeters && gain >= minGainMeters &&
            avgGrade in minGradePercent..MAX_PLAUSIBLE_AVG_GRADE_PERCENT && !hasCalibrationSnap
        val directCandidate = if (directQualifies) {
            createClimb(points, startIdx, peakIdx, routeId, context)
                .takeIf { it.maxGradePercent <= MAX_PLAUSIBLE_MAX_GRADE_PERCENT }
        } else {
            null
        }

        val canEmbed = directCandidate == null && dist >= minLengthMeters && gain >= minGainMeters &&
            avgGrade <= MAX_PLAUSIBLE_AVG_GRADE_PERCENT && !hasCalibrationSnap
        val embedded = if (canEmbed) {
            tryEmbeddedSubClimb(
                points, startIdx, peakIdx, minLengthMeters, minGradePercent, minGainMeters, routeId, context
            )
        } else {
            null
        }

        return when {
            directCandidate != null -> CandidateOutcome(directCandidate, peakIdx)
            embedded != null -> CandidateOutcome(embedded.first, embedded.second)
            else -> {
                val trimmed = tryTrimTrailingSpike(
                    points, startIdx, peakIdx, minLengthMeters, minGradePercent, minGainMeters, routeId, context
                )
                CandidateOutcome(trimmed, maxOf(startIdx + 1, peakIdx))
            }
        }
    }

    @Suppress("LongParameterList")
    private fun tryEmbeddedSubClimb(
        points: List<PathPoint>,
        startIdx: Int,
        peakIdx: Int,
        minLengthMeters: Double,
        minGradePercent: Double,
        minGainMeters: Double,
        routeId: Long?,
        context: Context?
    ): Pair<Climb, Int>? {
        var s = startIdx
        var e = peakIdx
        while (s < e && localGradeForward(points, s, e) < minGradePercent) s++
        while (e > s && localGradeBackward(points, e, s) < minGradePercent) e--

        val subDist = points[e].distance - points[s].distance
        val subGain = points[e].altitude!! - points[s].altitude!!
        val subGrade = if (subDist > 0.0) (subGain / subDist) * PERCENT_SCALE else 0.0
        val qualifies = subDist >= minLengthMeters && subGain >= minGainMeters &&
            subGrade in minGradePercent..MAX_PLAUSIBLE_AVG_GRADE_PERCENT &&
            !hasPostSummitCalibrationSnap(points, e)
        if (!qualifies) return null
        val candidate = createClimb(points, s, e, routeId, context)
        return if (candidate.maxGradePercent <= MAX_PLAUSIBLE_MAX_GRADE_PERCENT) candidate to e else null
    }

    /**
     * Recovers a valid prior sub-climb when trailing summit point(s) introduced an implausible
     * steep spike (`> MAX_PLAUSIBLE_AVG_GRADE_PERCENT` / `> MAX_PLAUSIBLE_MAX_GRADE_PERCENT`),
     * while preserving rejection of uniform-ramp post-summit calibration snaps (`REQ-GEO-005.1`).
     */
    @Suppress("LongParameterList")
    private fun tryTrimTrailingSpike(
        points: List<PathPoint>,
        startIdx: Int,
        peakIdx: Int,
        minLengthMeters: Double,
        minGradePercent: Double,
        minGainMeters: Double,
        routeId: Long?,
        context: Context?
    ): Climb? {
        var e = peakIdx
        while (e > startIdx + 1 && isSteepSpikeStep(points[e - 1], points[e])) {
            e--
        }
        var recovered: Climb? = null
        if (e < peakIdx && !hasPostSummitCalibrationSnap(points, e)) {
            val trimmedDist = points[e].distance - points[startIdx].distance
            val trimmedGain = points[e].altitude!! - points[startIdx].altitude!!
            val trimmedGrade = if (trimmedDist > 0.0) (trimmedGain / trimmedDist) * PERCENT_SCALE else 0.0
            if (trimmedDist >= minLengthMeters && trimmedGain >= minGainMeters &&
                trimmedGrade in minGradePercent..MAX_PLAUSIBLE_AVG_GRADE_PERCENT
            ) {
                recovered = createClimb(points, startIdx, e, routeId, context)
                    .takeIf { it.maxGradePercent <= MAX_PLAUSIBLE_MAX_GRADE_PERCENT }
            } else if (trimmedDist >= minLengthMeters && trimmedGain >= minGainMeters &&
                trimmedGrade <= MAX_PLAUSIBLE_AVG_GRADE_PERCENT
            ) {
                recovered = tryEmbeddedSubClimb(
                    points, startIdx, e, minLengthMeters, minGradePercent, minGainMeters, routeId, context
                )?.first
            }
        }
        return recovered
    }

    private fun isSteepSpikeStep(prev: PathPoint, curr: PathPoint): Boolean {
        val dDist = curr.distance - prev.distance
        val dAlt = curr.altitude!! - prev.altitude!!
        if (dDist <= 0.0) return dAlt > 0.0
        val stepGrade = (dAlt / dDist) * PERCENT_SCALE
        return stepGrade > MAX_PLAUSIBLE_AVG_GRADE_PERCENT
    }

    private fun createClimb(
        points: List<PathPoint>,
        startIdx: Int,
        peakIdx: Int,
        routeId: Long?,
        context: Context?
    ): Climb {
        val dist = points[peakIdx].distance - points[startIdx].distance
        val gain = points[peakIdx].altitude!! - points[startIdx].altitude!!
        val avgGrade = if (dist > 0.0) (gain / dist) * PERCENT_SCALE else 0.0
        val climbPoints = points.subList(startIdx, peakIdx + 1).toList()
        val maxGrade = calculateMaxGrade(climbPoints)
        val summitAlt = points[peakIdx].altitude
        val category = ClimbCategory.fromFietsIndex(dist, gain, summitAlt)
        val name = formatClimbName(dist, avgGrade, context)

        return Climb(
            name = name,
            routeId = routeId,
            startLat = points[startIdx].latLng.latitude,
            startLng = points[startIdx].latLng.longitude,
            endLat = points[peakIdx].latLng.latitude,
            endLng = points[peakIdx].latLng.longitude,
            distanceMeters = dist,
            elevationGainMeters = gain,
            avgGradePercent = avgGrade,
            maxGradePercent = maxGrade,
            category = category,
            pathPoints = climbPoints
        )
    }

    /**
     * Formats the localized climb title from distance and average gradient (`REQ-CLM-012.1`, `REQ-GEO-005.2`).
     */
    internal fun formatClimbName(
        distanceMeters: Double,
        avgGradePercent: Double,
        context: Context? = null
    ): String {
        val appContext = context ?: TrainingApplication.getAppContext()
        val climbTitle = appContext?.getString(R.string.climb_title)?.takeIf { it.isNotBlank() } ?: "Climb"
        val safeDistance = if (distanceMeters.isFinite() && distanceMeters > 0.0) distanceMeters else 0.0
        val safeGrade = if (avgGradePercent.isFinite()) avgGradePercent else 0.0
        val formattedDistance = DistanceFormatter().format_with_units(safeDistance)
        val formattedGrade = GradeFormatter().format_with_units(safeGrade)
        return "$climbTitle $formattedDistance @ $formattedGrade"
    }

    private fun localGradeForward(points: List<PathPoint>, fromIdx: Int, maxIdx: Int): Double {
        if (fromIdx >= maxIdx || fromIdx >= points.size - 1) return 0.0
        var j = minOf(fromIdx + 1, points.size - 1)
        val limit = minOf(maxIdx, points.size - 1)
        while (j < limit && points[j].distance - points[fromIdx].distance < MIN_LOCAL_GRADE_SPAN_METERS) {
            j++
        }
        val d = points[j].distance - points[fromIdx].distance
        val g = points[j].altitude!! - points[fromIdx].altitude!!
        return if (d > 0.0) (g / d) * PERCENT_SCALE else 0.0
    }

    private fun localGradeBackward(points: List<PathPoint>, toIdx: Int, minIdx: Int): Double {
        if (toIdx <= minIdx || toIdx <= 0) return 0.0
        var j = maxOf(toIdx - 1, 0)
        val limit = maxOf(minIdx, 0)
        while (j > limit && points[toIdx].distance - points[j].distance < MIN_LOCAL_GRADE_SPAN_METERS) {
            j--
        }
        val d = points[toIdx].distance - points[j].distance
        val g = points[toIdx].altitude!! - points[j].altitude!!
        return if (d > 0.0) (g / d) * PERCENT_SCALE else 0.0
    }

    private fun calculateMaxGrade(points: List<PathPoint>): Double {
        if (points.size < 2) return 0.0
        var maxGrade = 0.0
        for (k in 0 until points.size - 1) {
            val grade = segmentGradePercent(points[k], points[k + 1])
            if (grade > maxGrade) {
                maxGrade = grade
            }
        }
        return max(maxGrade, 0.0)
    }

    private fun segmentGradePercent(curr: PathPoint, next: PathPoint): Double {
        val altCurr = curr.altitude
        val altNext = next.altitude
        val dDist = next.distance - curr.distance
        val dAlt = if (altCurr != null && altNext != null) altNext - altCurr else 0.0
        return if (dDist > MIN_MAX_GRADE_WINDOW_METERS && dAlt > 0.0) (dAlt / dDist) * PERCENT_SCALE else 0.0
    }

    private fun hasPostSummitCalibrationSnap(points: List<PathPoint>, peakIdx: Int): Boolean {
        val peakAlt = if (peakIdx < points.size - 1) points[peakIdx].altitude else null
        var snapped = false
        if (peakAlt != null) {
            val peakDist = points[peakIdx].distance
            var k = peakIdx + 1
            while (k < points.size && !snapped) {
                val distAfter = points[k].distance - peakDist
                val altAfter = points[k].altitude
                val monotonicForward = distAfter >= 0.0 && points[k].distance >= points[k - 1].distance
                if (!monotonicForward || distAfter > CALIBRATION_SNAP_DISTANCE_METERS || altAfter == null) {
                    k = points.size
                } else {
                    snapped = peakAlt - altAfter > CALIBRATION_SNAP_DROP_METERS
                    k++
                }
            }
        }
        return snapped
    }
}
