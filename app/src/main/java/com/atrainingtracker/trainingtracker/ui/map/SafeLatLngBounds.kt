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

package com.atrainingtracker.trainingtracker.ui.map

import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds

private const val MAX_LATITUDE_DEG = 90.0
private const val HALF_CIRCLE_DEG = 180.0
private const val FULL_CIRCLE_DEG = 360.0

/**
 * Validates raw bounding-box corners and constructs a [LatLngBounds] safely (`REQ-STB-058.3`, `§5.9`).
 *
 * Rejects nulls, non-finite values, out-of-range coordinates, Null-Island corners
 * (`abs(lat) < 1e-5 && abs(lng) < 1e-5`), and inverted latitudes (`minLat > maxLat`).
 * Antimeridian longitude wraps (`minLng > maxLng`) are preserved natively by [LatLngBounds].
 */
fun buildValidatedLatLngBounds(
    minLat: Double?,
    minLng: Double?,
    maxLat: Double?,
    maxLng: Double?
): LatLngBounds? {
    val cornersValid = GeoUtils.isValidGpsCoordinate(minLat, minLng) &&
        GeoUtils.isValidGpsCoordinate(maxLat, maxLng)
    if (!cornersValid || minLat!! > maxLat!!) return null
    return LatLngBounds(LatLng(minLat, minLng!!), LatLng(maxLat, maxLng!!))
}

/**
 * Builds a validated [LatLngBounds] enclosing all valid non-Null-Island points in [points]
 * (`REQ-STB-058.3`, `§5.9`).
 *
 * Returns `null` when no valid points exist. When [zeroAreaPadDeg] is finite and positive and all
 * valid points collapse to a single coordinate, expands the box symmetrically while clamping
 * latitude to `[-90.0, 90.0]` and wrapping longitude into `[-180.0, 180.0)`.
 */
fun buildValidatedLatLngBounds(
    points: Iterable<LatLng?>,
    zeroAreaPadDeg: Double = 0.0
): LatLngBounds? {
    val builder = LatLngBounds.Builder()
    var validCount = 0
    for (point in points) {
        if (point != null && GeoUtils.isValidGpsCoordinate(point.latitude, point.longitude)) {
            builder.include(point)
            validCount++
        }
    }
    if (validCount == 0) return null
    return expandZeroAreaBoundsIfNeeded(builder.build(), zeroAreaPadDeg)
}

private fun expandZeroAreaBoundsIfNeeded(
    bounds: LatLngBounds,
    zeroAreaPadDeg: Double
): LatLngBounds {
    val isZeroArea = bounds.northeast.latitude == bounds.southwest.latitude &&
        bounds.northeast.longitude == bounds.southwest.longitude
    val canPad = zeroAreaPadDeg.isFinite() && zeroAreaPadDeg > 0.0
    if (!isZeroArea || !canPad) {
        return bounds
    }
    val swLat = (bounds.southwest.latitude - zeroAreaPadDeg).coerceIn(-MAX_LATITUDE_DEG, MAX_LATITUDE_DEG)
    val neLat = (bounds.northeast.latitude + zeroAreaPadDeg).coerceIn(swLat, MAX_LATITUDE_DEG)
    val swLng = wrapLongitudeDegrees(bounds.southwest.longitude - zeroAreaPadDeg)
    val neLng = wrapLongitudeDegrees(bounds.northeast.longitude + zeroAreaPadDeg)
    return LatLngBounds(LatLng(swLat, swLng), LatLng(neLat, neLng))
}

private fun wrapLongitudeDegrees(longitude: Double): Double {
    val normalized = ((longitude + HALF_CIRCLE_DEG) % FULL_CIRCLE_DEG + FULL_CIRCLE_DEG) % FULL_CIRCLE_DEG
    return normalized - HALF_CIRCLE_DEG
}
