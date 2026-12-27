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

import android.graphics.Bitmap
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.Tile
import com.google.android.gms.maps.model.TileProvider
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Internal bounding box representation for candidate workout polylines.
 */
internal data class PolylineBoundingBox(
    val path: List<LatLng>,
    val minLat: Double,
    val maxLat: Double,
    val minLng: Double,
    val maxLng: Double
)

private class CoarseGridBuffer(val size: Int) {
    val grid = IntArray(size * size)
    val visited = IntArray(size * size)
}

private data class GeoBounds(
    val minLat: Double,
    val maxLat: Double,
    val minLng: Double,
    val maxLng: Double,
    val validPathCount: Int
) {
    val spanLat: Double get() = maxLat - minLat
    val spanLng: Double get() = maxLng - minLng
}

private data class TileGeoEnvelope(
    val expandedWest: Double,
    val expandedEast: Double,
    val expandedSouth: Double,
    val expandedNorth: Double
)

/**
 * True line-density [TileProvider] that rasterizes continuous GPS workout polylines
 * into Web Mercator map tiles using per-workout coverage masks (blended via max) and
 * unclamped additive accumulation across workouts, mapping final traversal counts to a 256-entry
 * [ThermalColorLut].
 *
 * Eliminates synthetic point densification overhead (ATT-4480) and eliminates vertex bead
 * and standstill blob artifacts by counting each distinct workout once per pixel (ATT-4932 / REQ-MAP-056.5).
 */
class PolylineHeatmapTileProvider(
    allPaths: List<List<LatLng>>,
    val opacity: Double = 1.0,
    val strokeWidthPx: Float = 5.0f,
    intensityPerPass: Float? = null,
    val colorLut: ThermalColorLut = ThermalColorLut(opacity),
    val tileSize: Int = 256,
    val maxCorridorPassCount: Int? = null,
    val isMiniMap: Boolean = false,
    val dynamicStrokeScaling: Boolean = true,
    val useClassicStepIntensity: Boolean = false
) : TileProvider {

    /**
     * Evaluates the effective pixel stroke width for a given tile zoom level (REQ-MAP-057.1).
     *
     * In standard view: scales from 1.8px at zoom <= 10 up to 5.4px at zoom 16 (clamped 1.8..6.0px).
     * In mini-map view: applies a dampening scale factor (0.65x, clamped 1.2..2.2px) to preserve readability.
     */
    fun calculateEffectiveStrokeWidth(zoom: Int): Float {
        if (!dynamicStrokeScaling) {
            return if (strokeWidthPx.isFinite() && strokeWidthPx > 0f) strokeWidthPx else DEFAULT_STROKE_WIDTH_PX
        }
        val zoomExcess = (zoom - DYNAMIC_STROKE_ZOOM_BASE).coerceAtLeast(0)
        val baseWidth = (MIN_DYNAMIC_STROKE_PX + zoomExcess * DYNAMIC_STROKE_ZOOM_SLOPE)
            .coerceIn(MIN_DYNAMIC_STROKE_PX, MAX_DYNAMIC_STROKE_PX)
        return if (isMiniMap) {
            (baseWidth * MINI_MAP_STROKE_SCALE).coerceIn(MIN_MINI_MAP_STROKE_PX, MAX_MINI_MAP_STROKE_PX)
        } else {
            baseWidth
        }
    }

    private val pathBounds: List<PolylineBoundingBox> = allPaths.mapNotNull { rawPath ->
        val validPath = rawPath.filter { GeoUtils.isValidGpsCoordinate(it.latitude, it.longitude) }
        if (validPath.size < 2) {
            null
        } else {
            var minLat = Double.MAX_VALUE
            var maxLat = -Double.MAX_VALUE
            var minLng = Double.MAX_VALUE
            var maxLng = -Double.MAX_VALUE
            for (pt in validPath) {
                if (pt.latitude < minLat) minLat = pt.latitude
                if (pt.latitude > maxLat) maxLat = pt.latitude
                if (pt.longitude < minLng) minLng = pt.longitude
                if (pt.longitude > maxLng) maxLng = pt.longitude
            }
            PolylineBoundingBox(validPath, minLat, maxLat, minLng, maxLng)
        }
    }

    private val stepIntensity: Int = if (useClassicStepIntensity) {
        calculateClassicStepIntensity(allPaths.size, intensityPerPass)
    } else {
        calculateStepIntensity(allPaths.size, intensityPerPass)
    }

    companion object {
        private const val DEFAULT_STROKE_WIDTH_PX = 5.0f
        private const val MIN_DYNAMIC_STROKE_PX = 1.8f
        private const val MAX_DYNAMIC_STROKE_PX = 6.0f
        private const val DYNAMIC_STROKE_ZOOM_BASE = 10
        private const val DYNAMIC_STROKE_ZOOM_SLOPE = 0.6f
        private const val MINI_MAP_STROKE_SCALE = 0.65f
        private const val MIN_MINI_MAP_STROKE_PX = 1.2f
        private const val MAX_MINI_MAP_STROKE_PX = 2.2f

        private const val MAX_COARSE_GRID_SIZE = 512
        private const val MAX_TILE_ZOOM = 22
        private const val BASE_CYAN_INTENSITY = 85
        private const val MAX_LUT_INTENSITY = 255
        private const val AA_EDGE_WIDTH_PX = 0.75f
        private const val PNG_QUALITY_MAX = 100
        private const val DIRTY_BOUNDS_ARRAY_SIZE = 4
        private const val DIRTY_MAX_Y_INDEX = 3
        private const val HALF_DIVISOR_FLOAT = 2.0f
        private const val STROKE_MARGIN_MULTIPLIER = 2.0
        private const val FULL_CIRCLE_DEGREES = 360.0
        private const val HALF_CIRCLE_DEGREES = 180.0
        private const val MAX_MERCATOR_LATITUDE = 85.05112878
        private const val MERCATOR_CENTER_OFFSET = 0.5
        private const val MERCATOR_PI_MULTIPLIER = 4.0

        private const val CLASSIC_TIER_1_PATHS = 5
        private const val CLASSIC_TIER_2_PATHS = 20
        private const val CLASSIC_TIER_3_PATHS = 60
        private const val CLASSIC_TIER_4_PATHS = 150
        private const val CLASSIC_STEP_FRAC_1 = 0.25f
        private const val CLASSIC_STEP_FRAC_2 = 0.15f
        private const val CLASSIC_STEP_FRAC_3 = 0.08f
        private const val CLASSIC_STEP_FRAC_4 = 0.05f
        private const val CLASSIC_STEP_FRAC_5 = 0.035f

        private const val ADAPTIVE_TIER_1_PATHS = 3
        private const val ADAPTIVE_TIER_2_PATHS = 10
        private const val ADAPTIVE_TIER_3_PATHS = 35
        private const val ADAPTIVE_TIER_4_PATHS = 100
        private const val ADAPTIVE_TARGET_PASSES_1 = 2f
        private const val ADAPTIVE_TARGET_PASSES_2 = 3f
        private const val ADAPTIVE_TARGET_PASSES_3 = 5f
        private const val ADAPTIVE_TARGET_PASSES_4 = 8f
        private const val ADAPTIVE_TARGET_PASSES_5 = 12f

        private fun isFiniteBounds(minLat: Double, maxLat: Double, minLng: Double, maxLng: Double): Boolean =
            minLat.isFinite() && maxLat.isFinite() && minLng.isFinite() && maxLng.isFinite()

        private fun projectGridCoord(value: Double, minVal: Double, span: Double, gridSize: Int): Int =
            if (span > 0.0) {
                (((value - minVal) / span).coerceIn(0.0, 1.0) * (gridSize - 1)).toInt()
                    .coerceIn(0, gridSize - 1)
            } else {
                0
            }

        /**
         * Calculates classic linear pass intensity [1..255] based on aggregate workout count
         * (pre-ATT-4833 / REQ-MAP-058.2).
         */
        fun calculateClassicStepIntensity(pathCount: Int, intensityPerPass: Float? = null): Int {
            val fraction = intensityPerPass?.takeIf { it.isFinite() } ?: when {
                pathCount <= CLASSIC_TIER_1_PATHS -> CLASSIC_STEP_FRAC_1
                pathCount <= CLASSIC_TIER_2_PATHS -> CLASSIC_STEP_FRAC_2
                pathCount <= CLASSIC_TIER_3_PATHS -> CLASSIC_STEP_FRAC_3
                pathCount <= CLASSIC_TIER_4_PATHS -> CLASSIC_STEP_FRAC_4
                else -> CLASSIC_STEP_FRAC_5
            }
            return (MAX_LUT_INTENSITY * fraction).roundToInt().coerceIn(1, MAX_LUT_INTENSITY)
        }

        /**
         * Calculates the adaptive pass intensity [1..255] based on aggregate workout count (REQ-PER-024.4).
         */
        fun calculateStepIntensity(pathCount: Int, intensityPerPass: Float? = null): Int {
            val fraction = intensityPerPass?.takeIf { it.isFinite() } ?: run {
                val targetPasses = when {
                    pathCount <= ADAPTIVE_TIER_1_PATHS -> ADAPTIVE_TARGET_PASSES_1
                    pathCount <= ADAPTIVE_TIER_2_PATHS -> ADAPTIVE_TARGET_PASSES_2
                    pathCount <= ADAPTIVE_TIER_3_PATHS -> ADAPTIVE_TARGET_PASSES_3
                    pathCount <= ADAPTIVE_TIER_4_PATHS -> ADAPTIVE_TARGET_PASSES_4
                    else -> ADAPTIVE_TARGET_PASSES_5
                }
                1.0f / targetPasses
            }
            return (MAX_LUT_INTENSITY * fraction).roundToInt().coerceIn(1, MAX_LUT_INTENSITY)
        }

        /**
         * Estimates the maximum corridor overlap (pass count) across a collection of workout paths
         * by rasterizing candidate polylines onto a lightweight 2D coarse grid (ATT-4929 / REQ-MAP-056.6).
         */
        fun estimateMaxCorridorPassCount(
            allPaths: List<List<LatLng>>,
            coarseGridSize: Int = 128
        ): Int {
            val bounds = if (allPaths.isEmpty() || coarseGridSize <= 0) null else computePathsGeoBounds(allPaths)
            if (bounds == null || bounds.validPathCount == 0) return 1

            val spanLat = bounds.maxLat - bounds.minLat
            val spanLng = bounds.maxLng - bounds.minLng
            val hasPositiveSpan = spanLat.isFinite() && spanLng.isFinite() && (spanLat > 0.0 || spanLng > 0.0)
            return if (!hasPositiveSpan) {
                bounds.validPathCount.coerceAtLeast(1)
            } else {
                val safeGridSize = coarseGridSize.coerceIn(1, MAX_COARSE_GRID_SIZE)
                val buffer = CoarseGridBuffer(safeGridSize)
                for (pIndex in allPaths.indices) {
                    rasterizePathOnCoarseGrid(
                        path = allPaths[pIndex],
                        marker = pIndex + 1,
                        bounds = bounds,
                        buffer = buffer
                    )
                }
                buffer.grid.fold(1) { acc, count -> max(acc, count) }
            }
        }

        private fun computePathsGeoBounds(allPaths: List<List<LatLng>>): GeoBounds? {
            var minLat = Double.MAX_VALUE
            var maxLat = -Double.MAX_VALUE
            var minLng = Double.MAX_VALUE
            var maxLng = -Double.MAX_VALUE
            var validPathCount = 0

            for (path in allPaths) {
                var pathValidPoints = 0
                for (pt in path) {
                    if (!GeoUtils.isValidGpsCoordinate(pt.latitude, pt.longitude)) continue
                    pathValidPoints++
                    if (pt.latitude < minLat) minLat = pt.latitude
                    if (pt.latitude > maxLat) maxLat = pt.latitude
                    if (pt.longitude < minLng) minLng = pt.longitude
                    if (pt.longitude > maxLng) maxLng = pt.longitude
                }
                if (pathValidPoints >= 2) validPathCount++
            }
            return if (validPathCount > 0 && isFiniteBounds(minLat, maxLat, minLng, maxLng)) {
                GeoBounds(minLat, maxLat, minLng, maxLng, validPathCount)
            } else {
                null
            }
        }

        private fun rasterizePathOnCoarseGrid(
            path: List<LatLng>,
            marker: Int,
            bounds: GeoBounds,
            buffer: CoarseGridBuffer
        ) {
            if (path.size < 2) return
            for (i in 0 until path.size - 1) {
                val pt1 = path[i]
                val pt2 = path[i + 1]
                val bothValid = GeoUtils.isValidGpsCoordinate(pt1.latitude, pt1.longitude) &&
                    GeoUtils.isValidGpsCoordinate(pt2.latitude, pt2.longitude)
                if (!bothValid) continue

                val gx1 = projectGridCoord(pt1.longitude, bounds.minLng, bounds.spanLng, buffer.size)
                val gy1 = projectGridCoord(pt1.latitude, bounds.minLat, bounds.spanLat, buffer.size)
                val gx2 = projectGridCoord(pt2.longitude, bounds.minLng, bounds.spanLng, buffer.size)
                val gy2 = projectGridCoord(pt2.latitude, bounds.minLat, bounds.spanLat, buffer.size)
                traceBresenhamSegment(gx1, gy1, gx2, gy2, marker, buffer)
            }
        }

        private fun traceBresenhamSegment(
            gx1: Int,
            gy1: Int,
            gx2: Int,
            gy2: Int,
            marker: Int,
            buffer: CoarseGridBuffer
        ) {
            var cx = gx1
            var cy = gy1
            val dx = abs(gx2 - gx1)
            val dy = abs(gy2 - gy1)
            val sx = if (gx1 < gx2) 1 else -1
            val sy = if (gy1 < gy2) 1 else -1
            var err = dx - dy

            while (true) {
                val cellIdx = cy * buffer.size + cx
                if (buffer.visited[cellIdx] != marker) {
                    buffer.visited[cellIdx] = marker
                    buffer.grid[cellIdx]++
                }
                if (cx == gx2 && cy == gy2) break
                val e2 = 2 * err
                if (e2 > -dy) {
                    err -= dy
                    cx += sx
                }
                if (e2 < dx) {
                    err += dx
                    cy += sy
                }
            }
        }
    }

    private fun mapCountToIntensity(count: Float, maxPasses: Int?): Int {
        if (!count.isFinite() || count <= 0f) return 0
        return when {
            maxPasses != null && maxPasses > 1 -> if (count < 1.0f) {
                (count * BASE_CYAN_INTENSITY).roundToInt().coerceIn(0, BASE_CYAN_INTENSITY)
            } else {
                val ratio = (Math.log(count.toDouble()) / Math.log(maxPasses.toDouble())).coerceIn(0.0, 1.0)
                (BASE_CYAN_INTENSITY + (MAX_LUT_INTENSITY - BASE_CYAN_INTENSITY) * ratio).roundToInt()
                    .coerceIn(BASE_CYAN_INTENSITY, MAX_LUT_INTENSITY)
            }
            maxPasses != null -> if (count < 1.0f) {
                (count * BASE_CYAN_INTENSITY).roundToInt().coerceIn(0, BASE_CYAN_INTENSITY)
            } else {
                BASE_CYAN_INTENSITY
            }
            else -> (count * stepIntensity).roundToInt().coerceIn(0, MAX_LUT_INTENSITY)
        }
    }

    override fun getTile(x: Int, y: Int, zoom: Int): Tile? {
        val accumulationBuffer = if (tileSize > 0) computeAccumulationBuffer(x, y, zoom) else null
        val pixels = accumulationBuffer?.let { renderPixelsFromAccumulation(it) }
        return if (pixels == null) TileProvider.NO_TILE else encodeTileBitmap(pixels)
    }

    private fun renderPixelsFromAccumulation(accumulationBuffer: FloatArray): IntArray? {
        val pixels = IntArray(tileSize * tileSize)
        var hasVisiblePixel = false
        val maxPasses = maxCorridorPassCount
        for (i in accumulationBuffer.indices) {
            val intensity = mapCountToIntensity(accumulationBuffer[i], maxPasses)
            if (intensity > 0) {
                pixels[i] = colorLut.getColor(intensity)
                hasVisiblePixel = true
            }
        }
        return if (hasVisiblePixel) pixels else null
    }

    private fun encodeTileBitmap(pixels: IntArray): Tile {
        val bitmap = Bitmap.createBitmap(pixels, tileSize, tileSize, Bitmap.Config.ARGB_8888)
        val bytes = try {
            val stream = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY_MAX, stream)
            stream.toByteArray()
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
        return Tile(tileSize, tileSize, bytes)
    }

    private fun isTileIndexValid(x: Int, y: Int, nTiles: Int): Boolean =
        x in 0 until nTiles && y in 0 until nTiles

    private fun computeTileEnvelope(x: Int, y: Int, nTiles: Int, effectiveStrokeWidth: Float): TileGeoEnvelope {
        val lonWest = x.toDouble() / nTiles * FULL_CIRCLE_DEGREES - HALF_CIRCLE_DEGREES
        val lonEast = (x + 1).toDouble() / nTiles * FULL_CIRCLE_DEGREES - HALF_CIRCLE_DEGREES

        val nNorth = Math.PI - 2.0 * Math.PI * y / nTiles
        val latNorth = Math.toDegrees(Math.atan(Math.sinh(nNorth)))

        val nSouth = Math.PI - 2.0 * Math.PI * (y + 1) / nTiles
        val latSouth = Math.toDegrees(Math.atan(Math.sinh(nSouth)))

        val strokeMarginPx = effectiveStrokeWidth * STROKE_MARGIN_MULTIPLIER
        val marginDeg = (strokeMarginPx / (tileSize * nTiles)) * FULL_CIRCLE_DEGREES
        return TileGeoEnvelope(
            expandedWest = lonWest - marginDeg,
            expandedEast = lonEast + marginDeg,
            expandedSouth = latSouth - marginDeg,
            expandedNorth = latNorth + marginDeg
        )
    }

    /**
     * Projects candidate workout paths intersecting tile (x, y, zoom) and accumulates
     * per-workout coverage masks (blended via max) into an unclamped [FloatArray]
     * where each covered pixel represents the number of distinct workouts passing through it (ATT-4932).
     */
    internal fun computeAccumulationBuffer(x: Int, y: Int, zoom: Int): FloatArray? {
        val nTiles = if (zoom in 0..MAX_TILE_ZOOM) 1 shl zoom else 0
        val validRequest = pathBounds.isNotEmpty() && tileSize > 0 && nTiles > 0 && isTileIndexValid(x, y, nTiles)
        if (!validRequest) return null

        val effectiveStrokeWidth = calculateEffectiveStrokeWidth(zoom)
        val envelope = computeTileEnvelope(x, y, nTiles, effectiveStrokeWidth)
        val candidates = pathBounds.filter { b ->
            b.maxLat >= envelope.expandedSouth && b.minLat <= envelope.expandedNorth &&
                b.maxLng >= envelope.expandedWest && b.minLng <= envelope.expandedEast
        }
        return if (candidates.isEmpty()) {
            null
        } else {
            accumulateCandidatesIntoTile(candidates, x, y, nTiles, effectiveStrokeWidth / HALF_DIVISOR_FLOAT)
        }
    }

    private fun accumulateCandidatesIntoTile(
        candidates: List<PolylineBoundingBox>,
        x: Int,
        y: Int,
        nTiles: Int,
        radius: Float
    ): FloatArray? {
        val accumulationBuffer = FloatArray(tileSize * tileSize)
        val scratchMask = FloatArray(tileSize * tileSize)
        val dirtyBounds = IntArray(DIRTY_BOUNDS_ARRAY_SIZE)
        var anyDrawn = false
        for (candidate in candidates) {
            if (rasterizeCandidateIntoTile(candidate.path, x, y, nTiles, radius, scratchMask, dirtyBounds)) {
                anyDrawn = flushScratchMask(accumulationBuffer, scratchMask, dirtyBounds) || anyDrawn
            }
        }
        return if (anyDrawn) accumulationBuffer else null
    }

    private fun rasterizeCandidateIntoTile(
        path: List<LatLng>,
        tileX: Int,
        tileY: Int,
        nTiles: Int,
        radius: Float,
        scratchMask: FloatArray,
        dirtyBounds: IntArray
    ): Boolean {
        dirtyBounds[0] = tileSize
        dirtyBounds[1] = tileSize
        dirtyBounds[2] = -1
        dirtyBounds[DIRTY_MAX_Y_INDEX] = -1

        for (i in 0 until path.size - 1) {
            val pt1 = path[i]
            val pt2 = path[i + 1]
            if (abs(pt2.longitude - pt1.longitude) > HALF_CIRCLE_DEGREES) continue

            val x1 = projectLonToTileX(pt1.longitude, tileX, nTiles, tileSize)
            val y1 = projectLatToTileY(pt1.latitude, tileY, nTiles, tileSize)
            val x2 = projectLonToTileX(pt2.longitude, tileX, nTiles, tileSize)
            val y2 = projectLatToTileY(pt2.latitude, tileY, nTiles, tileSize)
            rasterizeSegment(x1, y1, x2, y2, radius, scratchMask, dirtyBounds)
        }
        return dirtyBounds[2] >= dirtyBounds[0] && dirtyBounds[DIRTY_MAX_Y_INDEX] >= dirtyBounds[1]
    }

    private fun flushScratchMask(
        accumulationBuffer: FloatArray,
        scratchMask: FloatArray,
        dirtyBounds: IntArray
    ): Boolean {
        var drawn = false
        val minX = dirtyBounds[0]
        val minY = dirtyBounds[1]
        val maxX = dirtyBounds[2]
        val maxY = dirtyBounds[DIRTY_MAX_Y_INDEX]
        for (py in minY..maxY) {
            val rowOffset = py * tileSize
            for (px in minX..maxX) {
                val idx = rowOffset + px
                val maskVal = scratchMask[idx]
                if (maskVal > 0f) {
                    accumulationBuffer[idx] += maskVal
                    scratchMask[idx] = 0f
                    drawn = true
                }
            }
        }
        return drawn
    }

    private fun computeClampedSegmentBounds(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        radius: Float
    ): IntArray? {
        val coordsValid = x1.isFinite() && y1.isFinite() && x2.isFinite() && y2.isFinite()
        if (!coordsValid || !radius.isFinite() || radius <= 0f) return null
        val maxTileCoord = (tileSize - 1).toDouble()
        val rawMinX = min(x1.toDouble(), x2.toDouble()) - radius.toDouble()
        val rawMaxX = max(x1.toDouble(), x2.toDouble()) + radius.toDouble()
        val rawMinY = min(y1.toDouble(), y2.toDouble()) - radius.toDouble()
        val rawMaxY = max(y1.toDouble(), y2.toDouble()) + radius.toDouble()
        val inTileRange = isFiniteBounds(rawMinY, rawMaxY, rawMinX, rawMaxX) &&
            rawMaxX >= 0.0 && rawMinX <= maxTileCoord && rawMaxY >= 0.0 && rawMinY <= maxTileCoord
        val minX = rawMinX.coerceIn(0.0, maxTileCoord).toInt()
        val maxX = rawMaxX.coerceIn(0.0, maxTileCoord).toInt()
        val minY = rawMinY.coerceIn(0.0, maxTileCoord).toInt()
        val maxY = rawMaxY.coerceIn(0.0, maxTileCoord).toInt()
        return if (inTileRange && minX <= maxX && minY <= maxY) intArrayOf(minX, minY, maxX, maxY) else null
    }

    private fun computePixelWeight(
        dx0: Double,
        dy0: Double,
        vx: Double,
        vy: Double,
        l2: Double,
        r2: Double,
        radius: Float
    ): Float {
        val dist2 = if (!l2.isFinite() || l2 == 0.0) {
            dx0 * dx0 + dy0 * dy0
        } else {
            val t = ((dx0 * vx + dy0 * vy) / l2).coerceIn(0.0, 1.0)
            val dx = dx0 - t * vx
            val dy = dy0 - t * vy
            dx * dx + dy * dy
        }
        if (!dist2.isFinite() || dist2 > r2) return 0f
        val dist = sqrt(dist2).toFloat()
        return if (dist <= radius - AA_EDGE_WIDTH_PX) {
            1.0f
        } else {
            ((radius - dist) / AA_EDGE_WIDTH_PX).coerceIn(0f, 1f)
        }
    }

    internal fun rasterizeSegment(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        radius: Float,
        scratchMask: FloatArray,
        dirtyBounds: IntArray
    ): Boolean {
        val bounds = computeClampedSegmentBounds(x1, y1, x2, y2, radius) ?: return false
        val minX = bounds[0]
        val minY = bounds[1]
        val maxX = bounds[2]
        val maxY = bounds[DIRTY_MAX_Y_INDEX]
        val x1d = x1.toDouble()
        val y1d = y1.toDouble()
        val vx = x2.toDouble() - x1d
        val vy = y2.toDouble() - y1d
        val l2 = vx * vx + vy * vy
        val r2 = radius.toDouble() * radius.toDouble()
        var segmentDrawn = false
        for (py in minY..maxY) {
            val rowOffset = py * tileSize
            for (px in minX..maxX) {
                val weight = computePixelWeight(px - x1d, py - y1d, vx, vy, l2, r2, radius)
                val idx = rowOffset + px
                if (weight > 0f && weight > scratchMask[idx]) {
                    scratchMask[idx] = weight
                    segmentDrawn = true
                }
            }
        }
        if (segmentDrawn) {
            dirtyBounds[0] = min(dirtyBounds[0], minX)
            dirtyBounds[1] = min(dirtyBounds[1], minY)
            dirtyBounds[2] = max(dirtyBounds[2], maxX)
            dirtyBounds[DIRTY_MAX_Y_INDEX] = max(dirtyBounds[DIRTY_MAX_Y_INDEX], maxY)
        }
        return segmentDrawn
    }

    private fun projectLonToTileX(lon: Double, x: Int, nTiles: Int, tileSize: Int): Float {
        val worldX = (lon + HALF_CIRCLE_DEGREES) / FULL_CIRCLE_DEGREES * tileSize * nTiles
        return (worldX - x * tileSize).toFloat()
    }

    private fun projectLatToTileY(lat: Double, y: Int, nTiles: Int, tileSize: Int): Float {
        val clampedLat = lat.coerceIn(-MAX_MERCATOR_LATITUDE, MAX_MERCATOR_LATITUDE)
        val sinLat = Math.sin(Math.toRadians(clampedLat))
        val mercatorRatio = Math.log((1.0 + sinLat) / (1.0 - sinLat)) / (MERCATOR_PI_MULTIPLIER * Math.PI)
        val worldY = (MERCATOR_CENTER_OFFSET - mercatorRatio) * tileSize * nTiles
        return (worldY - y * tileSize).toFloat()
    }
}
