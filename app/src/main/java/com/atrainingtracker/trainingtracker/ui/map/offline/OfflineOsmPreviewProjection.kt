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

package com.atrainingtracker.trainingtracker.ui.map.offline

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** Exact canvas destination rect for one Web Mercator tile (`REQ-MAP-078.1`). */
@Immutable
data class OfflineOsmPreviewTilePlacement(
    val x: Int, val y: Int, val zoom: Int,
    val dstLeftPx: Int, val dstTopPx: Int, val dstWidthPx: Int, val dstHeightPx: Int
)

/**
 * Immutable Web Mercator projection snapshot shared by tile stitching, polylines, markers, and
 * `ATT-9852` overlays (`PeriodSummaryCard`, `KnownLocationsScreen`) (`REQ-MAP-078.1`).
 */
@Immutable
data class OfflineOsmPreviewViewport(
    val centerLat: Double, val centerLon: Double, val continuousZoom: Double,
    val tileZoom: Int, val widthPx: Int, val heightPx: Int, val density: Float,
    val tiles: List<OfflineOsmPreviewTilePlacement>, val verticalOffsetPx: Float = 0f
) {
    private val worldSizePx: Double = OfflineOsmPreviewProjection.worldSizePx(continuousZoom, density)
    private val centerWorldX: Double = OfflineOsmPreviewProjection.longitudeToWorldX(centerLon, worldSizePx)
    private val centerWorldY: Double = OfflineOsmPreviewProjection.latitudeToWorldY(centerLat, worldSizePx)

    /** Projects WGS84 [latLng] into canvas pixel coordinates using shortest antimeridian delta. */
    fun project(latLng: LatLng): Offset = project(latLng.latitude, latLng.longitude)

    /** Projects WGS84 ([lat], [lon]) into canvas pixel coordinates. */
    fun project(lat: Double, lon: Double): Offset {
        val wx = OfflineOsmPreviewProjection.longitudeToWorldX(lon, worldSizePx)
        val wy = OfflineOsmPreviewProjection.latitudeToWorldY(lat, worldSizePx)
        var dx = wx - centerWorldX
        val halfWorld = worldSizePx / 2.0
        if (dx > halfWorld) dx -= worldSizePx
        if (dx < -halfWorld) dx += worldSizePx
        return Offset(
            (widthPx / 2.0 + dx).toFloat(),
            (heightPx / 2.0 + verticalOffsetPx + (wy - centerWorldY)).toFloat()
        )
    }

    /** Converts ground [radiusMeters] at [latDeg] to canvas pixels (`ATT-9852` geofence circles). */
    fun metersToCanvasRadiusPx(latDeg: Double, radiusMeters: Double): Float {
        val validInputs = latDeg.isFinite() && radiusMeters.isFinite() && radiusMeters > 0.0
        if (!validInputs) return 0f
        val clampedLat = latDeg.coerceIn(
            -OfflineOsmPreviewProjection.MAX_MERCATOR_LATITUDE, OfflineOsmPreviewProjection.MAX_MERCATOR_LATITUDE
        )
        val cosLat = cos(Math.toRadians(clampedLat))
        val metersPerPx = (OfflineOsmPreviewProjection.EQUATOR_METERS_PER_BASE_PIXEL * cosLat) /
            (density.toDouble() * 2.0.pow(continuousZoom))
        return if (cosLat > 0.0 && metersPerPx.isFinite() && metersPerPx > 0.0) (radiusMeters / metersPerPx).toFloat()
        else 0f
    }
}

/** Pure-Kotlin Web Mercator projection & tile-grid calculator (`REQ-MAP-078.1`). */
object OfflineOsmPreviewProjection {
    const val BASE_TILE_DP: Double = 256.0
    const val MAX_MERCATOR_LATITUDE: Double = 85.05112878
    const val MIN_PREVIEW_ZOOM: Float = 1f
    const val MAX_PREVIEW_ZOOM: Float = 17f
    const val SINGLE_POINT_DEFAULT_ZOOM: Float = 15f
    const val MIN_TILE_ZOOM: Int = 0
    const val MAX_TILE_ZOOM: Int = 19
    const val MAX_PREVIEW_TILES: Int = 16
    const val EQUATOR_METERS_PER_BASE_PIXEL: Double = 156_543.03392804097
    private const val FULL_WORLD_LON_SPAN: Double = 360.0
    private const val MAX_LON: Double = 180.0
    private const val MAX_LAT: Double = 90.0
    private const val ZERO_SPAN_EPSILON: Double = 1e-6
    private const val HALF_MERCATOR_OFFSET: Double = 0.5
    private const val MERCATOR_Y_SCALE: Double = 4.0 * Math.PI
    internal fun safeDensity(density: Float): Float = if (density.isFinite() && density > 0f) density else 1f
    internal fun worldSizePx(zoom: Double, density: Float): Double = BASE_TILE_DP * safeDensity(density) * 2.0.pow(zoom)
    internal fun longitudeToWorldX(lonDeg: Double, worldSizePx: Double): Double =
        ((normalizeLongitude(lonDeg) + MAX_LON) / FULL_WORLD_LON_SPAN) * worldSizePx
    internal fun latitudeToWorldY(latDeg: Double, worldSizePx: Double): Double =
        (HALF_MERCATOR_OFFSET - mercatorYFraction(latDeg)) * worldSizePx
    /** Converts WGS84 ([lat], [lon]) to Web Mercator world pixel coordinates, clamping `±85.05112878°`. */
    fun latLngToWorldPixel(lat: Double, lon: Double, zoom: Double, density: Float = 1f): Pair<Double, Double> {
        val size = worldSizePx(zoom, density)
        return longitudeToWorldX(lon, size) to latitudeToWorldY(lat, size)
    }
    /** Computes a padded Web Mercator viewport fitting [bounds] into `(widthPx, heightPx)`. */
    @Suppress("LongParameterList")
    fun computeViewportForBounds(
        bounds: LatLngBounds, widthPx: Int, heightPx: Int, paddingPx: Int = 20, density: Float = 1f,
        minZoom: Float = MIN_PREVIEW_ZOOM, maxZoom: Float = MAX_PREVIEW_ZOOM, topPaddingPx: Int = paddingPx
    ): OfflineOsmPreviewViewport? {
        val sw = bounds.southwest
        val ne = bounds.northeast
        val invalid = widthPx <= 0 || heightPx <= 0 ||
            !isValidCoord(sw.latitude, sw.longitude) || !isValidCoord(ne.latitude, ne.longitude)
        if (invalid) return null
        val swLat = sw.latitude.coerceIn(-MAX_MERCATOR_LATITUDE, MAX_MERCATOR_LATITUDE)
        val neLat = ne.latitude.coerceIn(-MAX_MERCATOR_LATITUDE, MAX_MERCATOR_LATITUDE)
        val loZoom = minZoom.coerceIn(MIN_TILE_ZOOM.toFloat(), MAX_TILE_ZOOM.toFloat())
        val hiZoom = maxZoom.coerceIn(loZoom, MAX_TILE_ZOOM.toFloat())
        val lngSpan = if (ne.longitude >= sw.longitude) ne.longitude - sw.longitude
        else (FULL_WORLD_LON_SPAN - sw.longitude) + ne.longitude
        val centerLon = normalizeLongitude(sw.longitude + lngSpan / 2.0)
        val swMerc = mercatorYFraction(swLat)
        val neMerc = mercatorYFraction(neLat)
        val latFraction = abs(neMerc - swMerc)
        val centerLat = if (latFraction < ZERO_SPAN_EPSILON) (swLat + neLat) / 2.0
        else inverseMercatorYFraction((swMerc + neMerc) / 2.0)
        val resolvedDensity = safeDensity(density)
        val safePad = paddingPx.coerceAtLeast(0).toDouble()
        val safeTopPad = topPaddingPx.coerceAtLeast(paddingPx.coerceAtLeast(0)).toDouble()
        val effW = (widthPx.toDouble() - safePad * 2.0).coerceAtLeast(1.0)
        val effH = (heightPx.toDouble() - safeTopPad - safePad).coerceAtLeast(1.0)
        val verticalOffsetPx = ((safeTopPad - safePad) / 2.0).toFloat()
        val zoom = fitContinuousZoom(
            abs(neLat - swLat), lngSpan, latFraction, effW, effH, resolvedDensity, loZoom..hiZoom
        )
        return buildViewport(centerLat, centerLon, zoom, widthPx, heightPx, resolvedDensity, verticalOffsetPx)
    }

    /** Computes a viewport centered at [center] and [zoom] (`ATT-9852` `KnownLocationsScreen`). */
    fun computeViewportForCenterZoom(
        center: LatLng, zoom: Float, widthPx: Int, heightPx: Int, density: Float = 1f
    ): OfflineOsmPreviewViewport? {
        val invalidSizeOrZoom = widthPx <= 0 || heightPx <= 0 || !zoom.isFinite()
        if (invalidSizeOrZoom || !isValidCoord(center.latitude, center.longitude)) return null
        val clampedLat = center.latitude.coerceIn(-MAX_MERCATOR_LATITUDE, MAX_MERCATOR_LATITUDE)
        val clampedZoom = zoom.toDouble().coerceIn(MIN_TILE_ZOOM.toDouble(), MAX_TILE_ZOOM.toDouble())
        return buildViewport(
            clampedLat, normalizeLongitude(center.longitude), clampedZoom, widthPx, heightPx, safeDensity(density), 0f
        )
    }

    private fun fitContinuousZoom(
        latSpan: Double, lngSpan: Double, latFraction: Double,
        effW: Double, effH: Double, density: Float, zoomRange: ClosedFloatingPointRange<Float>
    ): Double {
        val lo = zoomRange.start
        val hi = zoomRange.endInclusive
        if (latSpan < ZERO_SPAN_EPSILON && abs(lngSpan) < ZERO_SPAN_EPSILON) {
            return SINGLE_POINT_DEFAULT_ZOOM.coerceIn(lo, hi).toDouble()
        }
        val baseTilePx = BASE_TILE_DP * density.toDouble()
        val lngFraction = lngSpan / FULL_WORLD_LON_SPAN
        val latZ = if (latFraction > ZERO_SPAN_EPSILON) {
            ln(effH / baseTilePx / latFraction) / ln(2.0)
        } else Double.POSITIVE_INFINITY
        val lngZ = if (lngFraction > ZERO_SPAN_EPSILON) {
            ln(effW / baseTilePx / lngFraction) / ln(2.0)
        } else Double.POSITIVE_INFINITY
        val raw = minOf(latZ, lngZ)
        return if (raw.isFinite()) raw.coerceIn(lo.toDouble(), hi.toDouble())
        else SINGLE_POINT_DEFAULT_ZOOM.coerceIn(lo, hi).toDouble()
    }

    private fun buildViewport(
        centerLat: Double, centerLon: Double, continuousZoom: Double,
        widthPx: Int, heightPx: Int, density: Float, verticalOffsetPx: Float
    ): OfflineOsmPreviewViewport {
        val worldSize = worldSizePx(continuousZoom, density)
        val centerWX = longitudeToWorldX(centerLon, worldSize)
        val centerWY = latitudeToWorldY(centerLat, worldSize)
        val anchorY = heightPx / 2.0 + verticalOffsetPx
        var tileZoom = continuousZoom.roundToInt().coerceIn(MIN_TILE_ZOOM, MAX_TILE_ZOOM)
        var tiles = computeTilePlacements(tileZoom, worldSize, centerWX, centerWY, widthPx, heightPx, anchorY)
        while (tiles.size > MAX_PREVIEW_TILES && tileZoom > MIN_TILE_ZOOM) {
            tileZoom--
            tiles = computeTilePlacements(tileZoom, worldSize, centerWX, centerWY, widthPx, heightPx, anchorY)
        }
        return OfflineOsmPreviewViewport(
            centerLat, centerLon, continuousZoom, tileZoom, widthPx, heightPx, density, tiles, verticalOffsetPx
        )
    }

    private fun computeTilePlacements(
        tileZoom: Int, worldSize: Double, centerWX: Double, centerWY: Double,
        widthPx: Int, heightPx: Int, anchorY: Double
    ): List<OfflineOsmPreviewTilePlacement> {
        val tileCount = 1 shl tileZoom
        val tileSpan = worldSize / tileCount.toDouble()
        if (!tileSpan.isFinite() || tileSpan <= 0.0) return emptyList()
        val halfW = widthPx / 2.0
        val cTileX = centerWX / tileSpan
        val cTileY = centerWY / tileSpan

        val minTx = floor(cTileX - halfW / tileSpan).toInt()
        val rawMaxTx = floor(cTileX + (halfW - ZERO_SPAN_EPSILON) / tileSpan).toInt().coerceAtLeast(minTx)
        val maxTx = if (rawMaxTx - minTx + 1 > tileCount) minTx + tileCount - 1 else rawMaxTx
        val minTy = floor(cTileY - anchorY / tileSpan).toInt().coerceIn(0, tileCount - 1)
        val maxTy = floor(cTileY + (heightPx - anchorY - ZERO_SPAN_EPSILON) / tileSpan).toInt()
            .coerceIn(minTy, tileCount - 1)

        val out = ArrayList<OfflineOsmPreviewTilePlacement>((maxTx - minTx + 1) * (maxTy - minTy + 1))
        for (ty in minTy..maxTy) {
            val top = floor(anchorY + (ty - cTileY) * tileSpan).toInt()
            val bottom = floor(anchorY + (ty + 1 - cTileY) * tileSpan).toInt()
            val h = (bottom - top).coerceAtLeast(1)
            for (tx in minTx..maxTx) {
                val left = floor(halfW + (tx - cTileX) * tileSpan).toInt()
                val right = floor(halfW + (tx + 1 - cTileX) * tileSpan).toInt()
                out.add(
                    OfflineOsmPreviewTilePlacement(
                        x = Math.floorMod(tx, tileCount), y = ty, zoom = tileZoom,
                        dstLeftPx = left, dstTopPx = top, dstWidthPx = (right - left).coerceAtLeast(1), dstHeightPx = h
                    )
                )
            }
        }
        return out
    }

    private fun isValidCoord(lat: Double, lon: Double): Boolean =
        lat.isFinite() && lon.isFinite() && lat in -MAX_LAT..MAX_LAT && lon in -MAX_LON..MAX_LON
    private fun normalizeLongitude(lonDeg: Double): Double {
        var lon = ((lonDeg + MAX_LON) % FULL_WORLD_LON_SPAN + FULL_WORLD_LON_SPAN) % FULL_WORLD_LON_SPAN - MAX_LON
        if (lon == -MAX_LON && lonDeg > 0.0) lon = MAX_LON
        return lon
    }
    private fun mercatorYFraction(latDeg: Double): Double {
        val sinLat = sin(Math.toRadians(latDeg.coerceIn(-MAX_MERCATOR_LATITUDE, MAX_MERCATOR_LATITUDE)))
        return ln((1.0 + sinLat) / (1.0 - sinLat)) / MERCATOR_Y_SCALE
    }
    private fun inverseMercatorYFraction(yFrac: Double): Double {
        val e = exp(yFrac * MERCATOR_Y_SCALE)
        return Math.toDegrees(asin(((e - 1.0) / (e + 1.0)).coerceIn(-1.0, 1.0)))
            .coerceIn(-MAX_MERCATOR_LATITUDE, MAX_MERCATOR_LATITUDE)
    }
}
