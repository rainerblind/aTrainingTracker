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

import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.banalservice.sensor.formater.GradeFormatter
import com.atrainingtracker.trainingtracker.geo.GeoMath
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import java.util.Locale

private const val DEFAULT_OVERLAP_MARGIN_METERS = 100.0
private const val LAT_MEAN_DIVISOR = 4.0
private const val MAX_LATITUDE_DEGREES = 90.0
private const val HALF_CIRCLE_DEGREES = 180.0
private const val FULL_CIRCLE_DEGREES = 360.0

private const val SCORE_HC = 80_000.0
private const val SCORE_CAT_1 = 64_000.0
private const val SCORE_CAT_2 = 32_000.0
private const val SCORE_CAT_3 = 16_000.0
private const val SCORE_CAT_4 = 8_000.0

private const val FIETS_HC_THRESHOLD = 6.5
private const val FIETS_CAT_1_THRESHOLD = 5.0
private const val FIETS_CAT_2_THRESHOLD = 3.5
private const val FIETS_CAT_3_THRESHOLD = 2.0
private const val FIETS_CAT_4_THRESHOLD = 0.5
private const val FIETS_DISTANCE_FACTOR = 10.0
private const val FIETS_ALTITUDE_BONUS_BASE_METERS = 1000.0
private const val FIETS_ALTITUDE_BONUS_DIVISOR = 1000.0

/**
 * Axis-aligned geographic bounding box in WGS-84 coordinates (REQ-CLM-011.1, REQ-GEO-005.1).
 * Supports `±180°` antimeridian wraparound when [minLng] > [maxLng] (`[minLng, 180] ∪ [-180, maxLng]`).
 *
 * @property minLat Minimum latitude boundary in degrees.
 * @property maxLat Maximum latitude boundary in degrees.
 * @property minLng Minimum (western) longitude boundary in degrees.
 * @property maxLng Maximum (eastern) longitude boundary in degrees.
 */
data class GeoBoundingBox(
    val minLat: Double,
    val maxLat: Double,
    val minLng: Double,
    val maxLng: Double
) {
    /**
     * Evaluates whether this bounding box intersects [other] when expanded by [marginMeters].
     * Uses equirectangular coordinate projection and antimeridian-safe longitude interval checks.
     */
    fun overlaps(other: GeoBoundingBox, marginMeters: Double = DEFAULT_OVERLAP_MARGIN_METERS): Boolean {
        val validInputs = isFiniteBox() && other.isFiniteBox() && marginMeters.isFinite()
        var intersects = false
        if (validInputs) {
            val safeMargin = marginMeters.coerceAtLeast(0.0)
            val meanLat = ((minLat + maxLat + other.minLat + other.maxLat) / LAT_MEAN_DIVISOR)
                .coerceIn(-MAX_LATITUDE_DEGREES, MAX_LATITUDE_DEGREES)
            val deltaLat = GeoMath.metersToLatitudeDegrees(safeMargin, meanLat)
            val deltaLng = GeoMath.metersToLongitudeDegrees(safeMargin, meanLat)

            val latOverlaps = maxLat + deltaLat >= other.minLat && other.maxLat + deltaLat >= minLat
            if (latOverlaps) {
                val (aMinLng, aMaxLng) = expandLongitudeSpan(minLng, maxLng, deltaLng)
                val (bMinLng, bMaxLng) = expandLongitudeSpan(other.minLng, other.maxLng, 0.0)
                intersects = longitudeSpansOverlap(aMinLng, aMaxLng, bMinLng, bMaxLng)
            }
        }
        return intersects
    }

    private fun isFiniteBox(): Boolean =
        minLat.isFinite() && maxLat.isFinite() && minLng.isFinite() && maxLng.isFinite()

    companion object {
        internal fun expandLongitudeSpan(minLng: Double, maxLng: Double, deltaLng: Double): Pair<Double, Double> {
            val normMin = GeoMath.normalizeLongitude(minLng)
            val normMax = GeoMath.normalizeLongitude(maxLng)
            val spanWidth = if (normMin <= normMax) {
                normMax - normMin
            } else {
                FULL_CIRCLE_DEGREES - normMin + normMax
            }
            if (!deltaLng.isFinite() || spanWidth + 2.0 * deltaLng >= FULL_CIRCLE_DEGREES) {
                return -HALF_CIRCLE_DEGREES to HALF_CIRCLE_DEGREES
            }
            return GeoMath.normalizeLongitude(normMin - deltaLng) to
                GeoMath.normalizeLongitude(normMax + deltaLng)
        }

        internal fun longitudeSpansOverlap(
            aMin: Double,
            aMax: Double,
            bMin: Double,
            bMax: Double
        ): Boolean {
            val aSplit = splitWrappedSpan(aMin, aMax)
            val bSplit = splitWrappedSpan(bMin, bMax)
            val directOverlap = aSplit.any { (aStart, aEnd) ->
                bSplit.any { (bStart, bEnd) -> aStart <= bEnd && bStart <= aEnd }
            }
            return directOverlap || (touchesAntimeridian(aSplit) && touchesAntimeridian(bSplit))
        }

        private fun touchesAntimeridian(spans: List<Pair<Double, Double>>): Boolean =
            spans.any { (start, end) -> start <= -HALF_CIRCLE_DEGREES || end >= HALF_CIRCLE_DEGREES }

        private fun splitWrappedSpan(minLng: Double, maxLng: Double): List<Pair<Double, Double>> =
            if (minLng <= maxLng) {
                listOf(minLng to maxLng)
            } else {
                listOf(minLng to HALF_CIRCLE_DEGREES, -HALF_CIRCLE_DEGREES to maxLng)
            }

        /**
         * Computes the minimal circular longitude arc `[minLng, maxLng]` (wrapped if `minLng > maxLng`)
         * enclosing all finite longitudes in [longitudes].
         */
        internal fun minimalLongitudeSpan(longitudes: List<Double>): Pair<Double, Double> {
            val sorted = longitudes.asSequence()
                .filter { it.isFinite() }
                .map { GeoMath.normalizeLongitude(it) }
                .sorted()
                .toList()
            return when {
                sorted.isEmpty() -> 0.0 to 0.0
                sorted.size == 1 -> sorted.first() to sorted.first()
                else -> computeMinimalCircularArc(sorted)
            }
        }

        private fun computeMinimalCircularArc(sorted: List<Double>): Pair<Double, Double> {
            val wrapGap = FULL_CIRCLE_DEGREES - (sorted.last() - sorted.first())
            var maxGap = wrapGap
            var maxGapIdx = -1
            for (i in 0 until sorted.lastIndex) {
                val gap = sorted[i + 1] - sorted[i]
                if (gap > maxGap) {
                    maxGap = gap
                    maxGapIdx = i
                }
            }
            return if (maxGapIdx == -1) {
                sorted.first() to sorted.last()
            } else {
                sorted[maxGapIdx + 1] to sorted[maxGapIdx]
            }
        }
    }
}

/**
 * Supported climb difficulty categorization formulas (REQ-CLM-010.1).
 */
enum class ClimbScoringFormula {
    /**
     * Open FIETS Index: (H^2 / (10 * D)) + max(0, (summitAlt - 1000) / 1000).
     * Weights both vertical gain, steepness gradient, and high-altitude difficulty. Default formula.
     */
    FIETS,

    /**
     * Traditional Strava / Garmin formula: distance * avgGrade = 100 * elevationGain.
     * Categorizes purely based on total vertical gain.
     */
    STRAVA_GARMIN
}

/**
 * Standard cycling climb category classifications according to UCI and FIETS formulas (REQ-MAP-027, REQ-CLM-010).
 */
enum class ClimbCategory(val code: String, val minScore: Double) {
    HC("HC", SCORE_HC),
    CAT_1("1", SCORE_CAT_1),
    CAT_2("2", SCORE_CAT_2),
    CAT_3("3", SCORE_CAT_3),
    CAT_4("4", SCORE_CAT_4),
    UNCATEGORIZED("UC", 0.0);

    companion object {
        fun fromScore(score: Double): ClimbCategory = when {
            !score.isFinite() || score <= 0.0 -> UNCATEGORIZED
            score >= HC.minScore -> HC
            score >= CAT_1.minScore -> CAT_1
            score >= CAT_2.minScore -> CAT_2
            score >= CAT_3.minScore -> CAT_3
            score >= CAT_4.minScore -> CAT_4
            else -> UNCATEGORIZED
        }

        private fun hasValidPositiveClimbInputs(distanceMeters: Double, elevationGainMeters: Double): Boolean =
            distanceMeters.isFinite() && distanceMeters > 0.0 &&
                elevationGainMeters.isFinite() && elevationGainMeters > 0.0

        fun calculateFietsIndex(
            distanceMeters: Double,
            elevationGainMeters: Double,
            summitAltitudeMeters: Double? = null
        ): Double {
            if (!hasValidPositiveClimbInputs(distanceMeters, elevationGainMeters)) {
                return 0.0
            }
            val base = (elevationGainMeters * elevationGainMeters) / (FIETS_DISTANCE_FACTOR * distanceMeters)
            val altitudeBonus = if (
                summitAltitudeMeters != null &&
                summitAltitudeMeters.isFinite() &&
                summitAltitudeMeters > FIETS_ALTITUDE_BONUS_BASE_METERS
            ) {
                (summitAltitudeMeters - FIETS_ALTITUDE_BONUS_BASE_METERS) / FIETS_ALTITUDE_BONUS_DIVISOR
            } else {
                0.0
            }
            return base + altitudeBonus
        }

        fun fromFietsIndex(
            distanceMeters: Double,
            elevationGainMeters: Double,
            summitAltitudeMeters: Double? = null
        ): ClimbCategory {
            val score = calculateFietsIndex(distanceMeters, elevationGainMeters, summitAltitudeMeters)
            return when {
                !score.isFinite() || score <= 0.0 -> UNCATEGORIZED
                score >= FIETS_HC_THRESHOLD -> HC
                score >= FIETS_CAT_1_THRESHOLD -> CAT_1
                score >= FIETS_CAT_2_THRESHOLD -> CAT_2
                score >= FIETS_CAT_3_THRESHOLD -> CAT_3
                score >= FIETS_CAT_4_THRESHOLD -> CAT_4
                else -> UNCATEGORIZED
            }
        }

        fun fromFormula(
            formula: ClimbScoringFormula,
            distanceMeters: Double,
            elevationGainMeters: Double,
            avgGradePercent: Double,
            summitAltitudeMeters: Double? = null
        ): ClimbCategory {
            if (!hasValidPositiveClimbInputs(distanceMeters, elevationGainMeters)) {
                return UNCATEGORIZED
            }
            return when (formula) {
                ClimbScoringFormula.FIETS -> fromFietsIndex(distanceMeters, elevationGainMeters, summitAltitudeMeters)
                ClimbScoringFormula.STRAVA_GARMIN ->
                    if (avgGradePercent.isFinite() && avgGradePercent > 0.0) {
                        fromScore(distanceMeters * avgGradePercent)
                    } else {
                        UNCATEGORIZED
                    }
            }
        }

        fun fromCode(code: String): ClimbCategory =
            entries.firstOrNull {
                it.name.equals(code, ignoreCase = true) || it.code.equals(code, ignoreCase = true)
            } ?: UNCATEGORIZED
    }
}

/**
 * Lifecycle states of live climb tracking (REQ-MAP-027).
 */
enum class LiveClimbStatus {
    FAR_FAR_AWAY,
    APPROACHING,
    ON_CLIMB,
    FINISHED
}

/**
 * Represents a recognized geographical ascent/climb (REQ-MAP-027).
 */
data class Climb(
    val id: Long = 0L,
    val name: String,
    val routeId: Long? = null,
    val startLat: Double,
    val startLng: Double,
    val endLat: Double,
    val endLng: Double,
    val distanceMeters: Double,
    val elevationGainMeters: Double,
    val avgGradePercent: Double,
    val maxGradePercent: Double,
    val category: ClimbCategory = ClimbCategory.UNCATEGORIZED,
    val pathPoints: List<PathPoint> = emptyList()
) {
    val startLatLng: LatLng get() = LatLng(startLat, startLng)
    val endLatLng: LatLng get() = LatLng(endLat, endLng)

    /**
     * Cached axis-aligned bounding box encompassing climb start, summit, and all path points
     * with `±180°` antimeridian wraparound support (REQ-CLM-011.1, REQ-GEO-005.1).
     */
    val boundingBox: GeoBoundingBox by lazy {
        var minLa = minOf(startLat, endLat)
        var maxLa = maxOf(startLat, endLat)
        val lngs = ArrayList<Double>(pathPoints.size + 2)
        lngs.add(startLng)
        lngs.add(endLng)
        for (pt in pathPoints) {
            val la = pt.latLng.latitude
            if (la < minLa) minLa = la
            if (la > maxLa) maxLa = la
            lngs.add(pt.latLng.longitude)
        }
        val (minLn, maxLn) = GeoBoundingBox.minimalLongitudeSpan(lngs)
        GeoBoundingBox(minLa, maxLa, minLn, maxLn)
    }

    /**
     * Lazily cached sequence of path points normalized to local climb distance starting at 0.0 meters.
     * Preserves latLng, altitude, time, and telemetry fields intact (REQ-UI-338, REQ-GEO-005.1).
     */
    val normalizedPathPoints: List<PathPoint> by lazy {
        when {
            pathPoints.isEmpty() -> emptyList()
            pathPoints.first().distance == 0.0 -> pathPoints
            else -> {
                val startDist = pathPoints.first().distance
                pathPoints.map { it.copy(distance = (it.distance - startDist).coerceAtLeast(0.0)) }
            }
        }
    }

    /**
     * Dynamically resolves the climb category according to the selected [formula] (REQ-CLM-010.2).
     */
    fun resolveCategory(formula: ClimbScoringFormula): ClimbCategory {
        val summitAlt = pathPoints.lastOrNull()?.altitude
        return ClimbCategory.fromFormula(formula, distanceMeters, elevationGainMeters, avgGradePercent, summitAlt)
    }

    /**
     * Formats auto-generated `" @ "` climb titles dynamically for the active [locale] and unit system,
     * falling back to [climbTitlePrefix] when blank and preserving custom user titles (`REQ-GEO-005.2`).
     */
    fun resolveDisplayTitle(
        climbTitlePrefix: String,
        distanceFormatter: DistanceFormatter,
        gradeFormatter: GradeFormatter,
        locale: Locale = Locale.getDefault()
    ): String {
        val safeDist = if (distanceMeters.isFinite() && distanceMeters > 0.0) distanceMeters else 0.0
        return resolveDisplayTitle(
            name = name,
            climbTitlePrefix = climbTitlePrefix,
            formattedDistance = distanceFormatter.format_with_units(safeDist),
            avgGradePercent = avgGradePercent,
            gradeFormatter = gradeFormatter,
            locale = locale
        )
    }

    companion object {
        /**
         * Shared formatter for auto-generated `" @ "` climb display titles across [Climb] and UI
         * spotlight summaries (`REQ-GEO-005.2`).
         */
        fun resolveDisplayTitle(
            name: String,
            climbTitlePrefix: String,
            formattedDistance: String,
            avgGradePercent: Double,
            gradeFormatter: GradeFormatter,
            locale: Locale = Locale.getDefault()
        ): String = when {
            name.isBlank() -> climbTitlePrefix
            name.contains(" @ ") -> {
                val safeGrade = if (avgGradePercent.isFinite()) avgGradePercent else 0.0
                val gradeFormatted = gradeFormatter.formatWithUnits(safeGrade, locale)
                "$climbTitlePrefix $formattedDistance @ $gradeFormatted"
            }
            else -> name
        }
    }
}

/**
 * Dynamic live tracking telemetry for an active or approaching climb (REQ-MAP-027).
 */
data class LiveClimbData(
    val climb: Climb,
    val status: LiveClimbStatus = LiveClimbStatus.FAR_FAR_AWAY,
    val distanceToStart: Double = 0.0,
    val distanceToSummit: Double = 0.0,
    val remainingElevationGain: Double = 0.0,
    val currentGradePercent: Double = 0.0,
    val currentProgressFraction: Float = 0.0f,
    val routeIndex: Int? = null,
    val totalRouteClimbs: Int? = null,
    val lastSegmentIndex: Int? = null
)
