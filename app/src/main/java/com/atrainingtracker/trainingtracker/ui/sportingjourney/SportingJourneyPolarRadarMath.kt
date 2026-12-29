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

package com.atrainingtracker.trainingtracker.ui.sportingjourney

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.sin

/**
 * Geometric projection parameters for a rendered Polar Radar canvas (`REQ-SPT-007.5`, `ATT-10473`).
 */
data class PolarRadarGeometry(
    val centerX: Float,
    val centerY: Float,
    val outerRadiusPx: Float,
    val maxScaleKm: Double
)

/**
 * Pure-Kotlin logarithmic polar radar mathematics and hit-testing helpers for the Geographic
 * Footprint & Home-Turf Polar Radar (`REQ-SPT-007.5`, `ATT-10473`).
 */
object SportingJourneyPolarRadarMath {

    const val KM_PER_MILE = 1.609344
    const val FOOTPRINT_HOME_TURF_MAX_KM = 10.0
    const val FOOTPRINT_REGION_MAX_KM = 100.0
    const val FOOTPRINT_TRAVEL_MAX_KM = 1_000.0
    const val FOOTPRINT_LOG_D0_KM = 0.5

    private const val PERCENT_MAX = 100
    private const val KM_PER_LAT_DEG = 111.32
    private const val MIN_COS_LAT = 0.05
    private const val HALF = 2.0
    private const val HALF_CIRCLE_DEG = 180.0
    private const val FULL_CIRCLE_DEG = 360.0
    private const val SECTOR_WIDTH_DEG = 45.0
    private const val HALF_SECTOR_DEG = 22.5
    private const val RAD_PER_DEG = PI / 180.0
    private const val MIN_D0_KM = 1e-3
    private const val RADAR_RING_1 = 1.0
    private const val RADAR_RING_10 = 10.0
    private const val RADAR_RING_100 = 100.0
    private const val RADAR_RING_1K = 1_000.0
    private const val RADAR_RING_10K = 10_000.0
    private const val RADAR_OUTER_RING_PAD = 1.08
    private const val RADAR_DATA_HEADROOM = 1.20
    private const val BUBBLE_MIN_RADIUS_DP = 4.5f
    private const val BUBBLE_MAX_RADIUS_DP = 13.0f
    private const val BUBBLE_LOG_SLOPE_DP = 2.8f

    /**
     * Computes flat-map azimuth bearing (`0° = North`, `90° = East`, `180° = South`, `270° = West`)
     * via `atan2(eastKm, northKm)` so intercontinental trips match familiar world-map directions.
     */
    fun calculateFlatMapBearingDeg(
        originLat: Double,
        originLng: Double,
        targetLat: Double,
        targetLng: Double
    ): Double {
        val originValid = originLat.isFinite() && originLng.isFinite()
        val targetValid = targetLat.isFinite() && targetLng.isFinite()
        if (!originValid || !targetValid) return 0.0
        val dLat = targetLat - originLat
        var dLng = targetLng - originLng
        while (dLng > HALF_CIRCLE_DEG) dLng -= FULL_CIRCLE_DEG
        while (dLng <= -HALF_CIRCLE_DEG) dLng += FULL_CIRCLE_DEG
        val midLatRad = Math.toRadians((originLat + targetLat) / HALF)
        val cosLat = cos(midLatRad).coerceAtLeast(MIN_COS_LAT)
        val northKm = dLat * KM_PER_LAT_DEG
        val eastKm = dLng * KM_PER_LAT_DEG * cosLat
        return if (northKm == 0.0 && eastKm == 0.0) {
            0.0
        } else {
            (Math.toDegrees(atan2(eastKm, northKm)) + FULL_CIRCLE_DEG) % FULL_CIRCLE_DEG
        }
    }

    /**
     * Classifies a distance in kilometers from the origin anchor into its [FootprintDistanceZone].
     */
    fun classifyFootprintZone(distanceKm: Double): FootprintDistanceZone {
        val safeKm = if (distanceKm.isFinite()) distanceKm.coerceAtLeast(0.0) else 0.0
        return when {
            safeKm < FOOTPRINT_HOME_TURF_MAX_KM -> FootprintDistanceZone.HOME_TURF
            safeKm < FOOTPRINT_REGION_MAX_KM -> FootprintDistanceZone.REGION
            safeKm < FOOTPRINT_TRAVEL_MAX_KM -> FootprintDistanceZone.TRAVEL
            else -> FootprintDistanceZone.WORLDWIDE
        }
    }

    /**
     * Maps a clockwise azimuth bearing `[0..360)` to its nearest 8-point [CompassSector].
     */
    fun bearingToCompassSector(bearingDeg: Double): CompassSector {
        val normalized = ((bearingDeg % FULL_CIRCLE_DEG) + FULL_CIRCLE_DEG) % FULL_CIRCLE_DEG
        val idx = (((normalized + HALF_SECTOR_DEG) % FULL_CIRCLE_DEG) / SECTOR_WIDTH_DEG).toInt()
        return CompassSector.entries[idx.coerceIn(0, CompassSector.entries.lastIndex)]
    }

    /**
     * Computes normalized logarithmic polar radius in `[0f..1f]` using `log10(1 + d / d0)`.
     */
    fun calculateLogRadarFraction(
        distanceKm: Double,
        maxScaleKm: Double,
        d0Km: Double = FOOTPRINT_LOG_D0_KM
    ): Float {
        val invalidDist = !distanceKm.isFinite() || distanceKm <= 0.0
        val invalidScale = !maxScaleKm.isFinite() || maxScaleKm <= 0.0
        if (invalidDist || invalidScale) {
            return 0f
        }
        val safeD0 = d0Km.coerceAtLeast(MIN_D0_KM)
        val num = log10(1.0 + distanceKm / safeD0)
        val den = log10(1.0 + maxScaleKm / safeD0)
        return if (den <= 0.0) 0f else (num / den).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Computes dynamically adapted concentric ring distances (in km) and outer scale ceiling (in km)
     * matching Metric (`1, 10, 100, 1k, 10k km`) or Imperial (`1, 10, 100, 1k, 10k mi`) decades.
     */
    fun computeRadarRingDistancesKm(
        maxDistanceKm: Double,
        isImperial: Boolean
    ): Pair<List<Double>, Double> {
        val unitFactor = if (isImperial) KM_PER_MILE else 1.0
        val safeMaxKm = if (maxDistanceKm.isFinite()) maxDistanceKm.coerceAtLeast(0.0) else 0.0
        val maxUser = safeMaxKm / unitFactor
        val ringsUser = when {
            maxUser <= RADAR_RING_10 -> listOf(RADAR_RING_1, RADAR_RING_10)
            maxUser <= RADAR_RING_100 -> listOf(RADAR_RING_1, RADAR_RING_10, RADAR_RING_100)
            maxUser <= RADAR_RING_1K -> listOf(RADAR_RING_1, RADAR_RING_10, RADAR_RING_100, RADAR_RING_1K)
            else -> listOf(RADAR_RING_10, RADAR_RING_100, RADAR_RING_1K, RADAR_RING_10K)
        }
        val outerUser = maxOf(ringsUser.last() * RADAR_OUTER_RING_PAD, maxUser * RADAR_DATA_HEADROOM)
        return ringsUser.map { it * unitFactor } to (outerUser * unitFactor)
    }

    /**
     * Converts polar `(distanceKm, bearingDeg)` into canvas `(x, y)` coordinates where `0°` is North (top).
     */
    fun polarToCanvasPosition(
        distanceKm: Double,
        bearingDeg: Double,
        maxScaleKm: Double,
        centerX: Float,
        centerY: Float,
        outerRadiusPx: Float
    ): Pair<Float, Float> {
        val frac = calculateLogRadarFraction(distanceKm, maxScaleKm)
        val r = frac * outerRadiusPx
        val angleRad = bearingDeg * RAD_PER_DEG
        val x = centerX + r * sin(angleRad).toFloat()
        val y = centerY - r * cos(angleRad).toFloat()
        return x to y
    }

    /**
     * Computes density-weighted bubble radius in dp scaling gently with `log10(workoutCount)`.
     */
    fun computeBubbleRadiusDp(workoutCount: Int): Float {
        val safeCount = workoutCount.coerceAtLeast(1)
        val scaled = BUBBLE_MIN_RADIUS_DP + BUBBLE_LOG_SLOPE_DP * log10(safeCount.toFloat())
        return scaled.coerceIn(BUBBLE_MIN_RADIUS_DP, BUBBLE_MAX_RADIUS_DP)
    }

    /**
     * Performs generous nearest-cluster magnetic snap within [hitTolerancePx].
     */
    fun findNearestSnappedCluster(
        tapX: Float,
        tapY: Float,
        candidates: List<SportingFootprintCluster>,
        geometry: PolarRadarGeometry,
        hitTolerancePx: Float
    ): SportingFootprintCluster? {
        var best: SportingFootprintCluster? = null
        var bestDist = hitTolerancePx
        for (cluster in candidates) {
            val (cx, cy) = polarToCanvasPosition(
                distanceKm = cluster.distanceKm,
                bearingDeg = cluster.bearingDeg,
                maxScaleKm = geometry.maxScaleKm,
                centerX = geometry.centerX,
                centerY = geometry.centerY,
                outerRadiusPx = geometry.outerRadiusPx
            )
            val dist = hypot((tapX - cx).toDouble(), (tapY - cy).toDouble()).toFloat()
            if (dist <= bestDist) {
                bestDist = dist
                best = cluster
            }
        }
        return best
    }

    /**
     * Returns visible zones hiding empty outer zones beyond the outermost occupied zone.
     */
    fun resolveVisibleZones(counts: Map<FootprintDistanceZone, Int>): List<FootprintDistanceZone> {
        val zones = FootprintDistanceZone.entries
        val highestIdx = zones.indexOfLast { (counts[it] ?: 0) > 0 }
        return if (highestIdx < 0) emptyList() else zones.subList(0, highestIdx + 1)
    }

    /**
     * Allocates integer percentages summing to `100` across non-empty [FootprintDistanceZone] buckets
     * using exact integer Hamilton (largest-remainder) apportionment.
     */
    fun computeZonePercentages(counts: Map<FootprintDistanceZone, Int>): Map<FootprintDistanceZone, Int> {
        val zones = FootprintDistanceZone.entries
        val safeCounts = IntArray(zones.size) { idx -> (counts[zones[idx]] ?: 0).coerceAtLeast(0) }
        val total = safeCounts.sum()
        if (total <= 0) return zones.associateWith { 0 }

        val totalLong = total.toLong()
        val scaled = LongArray(zones.size) { idx -> safeCounts[idx].toLong() * PERCENT_MAX.toLong() }
        val floors = IntArray(zones.size) { idx -> (scaled[idx] / totalLong).toInt() }
        val remainders = LongArray(zones.size) { idx -> scaled[idx] % totalLong }
        val pointsToDistribute = PERCENT_MAX - floors.sum()

        val eligibleOrder = zones.indices
            .filter { safeCounts[it] > 0 }
            .sortedWith(compareByDescending<Int> { remainders[it] }.thenBy { it })
        for (i in 0 until pointsToDistribute.coerceAtMost(eligibleOrder.size)) {
            floors[eligibleOrder[i]] += 1
        }
        return zones.indices.associate { idx -> zones[idx] to floors[idx] }
    }
}
