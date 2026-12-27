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

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import kotlin.math.abs

private const val MIN_DOWNSAMPLE_BUCKETS = 64
private const val MAX_DOWNSAMPLE_BUCKETS = 400
private const val VIEWPORT_SCAN_MIN_POINTS = 4
private const val HRV_ARTIFACT_THRESHOLD_PCT = 5.0
private const val DEFAULT_FILL_TOP_ALPHA = 0.20f
private const val DEFAULT_FILL_BOTTOM_ALPHA = 0.02f
private const val CURVE_STROKE_WIDTH_DP = 2f
private const val OVERLAY_STROKE_WIDTH_DP = 1.8f
private const val THRESHOLD_DASH_DP = 6f
private const val CURSOR_DASH_PX = 10f
private const val AVERAGE_DOT_ON_DP = 0.5f
private const val AVERAGE_DOT_OFF_DP = 5f
private const val FRESH_MODEL_DASH_ON_DP = 6f
private const val FRESH_MODEL_DASH_OFF_DP = 4f
private const val OVERLAY_EVEN_DASH_DP = 6f
private const val OVERLAY_ODD_DASH_DP = 3f
private const val OVERLAY_GAP_DP = 3f
private const val CALIB_WINDOW_START_SEC = 480L
private const val CALIB_WINDOW_END_SEC = 3300L
private const val ELEVATION_CONTIGUOUS_EPS_PX = 0.01f

internal data class TelemetryPlotPoint(
    val offset: Offset,
    val value: Double
)

internal data class TelemetryGapInterval(
    val startX: Float,
    val endX: Float
)

internal data class CachedTelemetrySingleDot(
    val center: Offset,
    val color: Color
)

internal data class CachedOverlayCurvePath(
    val path: Path,
    val color: Color,
    val stroke: Stroke
)

/**
 * Precomputed, viewport-scoped curve paths, brushes, strokes, and overlays built inside
 * `Modifier.drawWithCache` for [TelemetryMetricGraph] (`REQ-UI-2803.1`).
 *
 * Scrubbing `currentDistance` at 60 Hz replays these cached [Path]/[Brush]/[PathEffect] objects
 * without iterating raw track points or allocating draw objects.
 */
internal data class CachedTelemetryCurveGeometry(
    val strokePaths: List<Path>,
    val fillPaths: List<Path>,
    val singleDots: List<CachedTelemetrySingleDot>,
    val gapIntervals: List<TelemetryGapInterval>,
    val fillBrush: Brush,
    val strokeBrush: Brush?,
    val curveStroke: Stroke,
    val thresholdDashEffect: PathEffect,
    val cursorDashEffect: PathEffect,
    val averageDotEffect: PathEffect,
    val calibWindowBounds: Pair<Float, Float>?,
    val driftPolygons: List<Path>,
    val freshModelPath: Path?,
    val freshModelStroke: Stroke?,
    val overlayCurves: List<CachedOverlayCurvePath>,
    val plottedPointCount: Int
)

internal data class CachedElevationColorRun(
    val color: Color,
    val fillPath: Path,
    val strokePath: Path
)

/**
 * Precomputed coalesced fill and stroke paths per contiguous slope-grade color run built inside
 * `Modifier.drawWithCache` for [ElevationProfile] (`REQ-UI-2803.1`).
 */
internal data class CachedElevationCurveGeometry(
    val runs: List<CachedElevationColorRun>,
    val stroke: Stroke,
    val overlayCurves: List<CachedOverlayCurvePath>
)

private data class TelemetryViewportContext(
    val metricType: TelemetryMetricType,
    val isTimeDomain: Boolean,
    val startDist: Double,
    val visibleSpan: Double,
    val dataMin: Double,
    val dataMax: Double,
    val startPaddingPx: Float,
    val topPaddingPx: Float,
    val chartWidthPx: Float,
    val chartHeightPx: Float,
    val densityPxPerDp: Float,
    val isHrvMetric: Boolean,
    val isInvertedYAxis: Boolean
) {
    val baselineY: Float get() = topPaddingPx + chartHeightPx
    val plotEndX: Float get() = startPaddingPx + chartWidthPx

    fun valueToY(v: Double): Float = TelemetryZoneMath.mapTelemetryValueToY(
        value = v,
        dataMin = dataMin,
        dataMax = dataMax,
        topPaddingPx = topPaddingPx,
        chartHeightPx = chartHeightPx,
        isInverted = isInvertedYAxis
    )

    fun xForSpan(xSpan: Double): Float =
        startPaddingPx + ElevationProfileZoomMath.distanceToCanvasX(xSpan, startDist, visibleSpan, chartWidthPx)
}

private data class TelemetryExtractedSegments(
    val rawSegments: List<List<TelemetryPlotPoint>>,
    val gapIntervals: List<TelemetryGapInterval>,
    val scanRange: IntRange
)

private data class TelemetryFreshModelOverlay(
    val calibWindowBounds: Pair<Float, Float>?,
    val driftPolygons: List<Path>,
    val freshModelPath: Path?,
    val freshModelStroke: Stroke?
)

/**
 * Pure viewport clipping and min-max envelope downsampling for contiguous telemetry curve segments
 * (`REQ-UI-2803.1`).
 *
 * Preserves:
 * 1. Exact 1-point left/right boundary anchors outside `[plotStartX, plotEndX]` so zoomed curves
 *    connect seamlessly to both clip edges.
 * 2. Exact segment start/end points and per-bucket minimum + maximum values (in chronological X
 *    order) whenever a segment contains more points than `maxBuckets * 2`, guaranteeing spikes and
 *    valleys remain visually faithful while capping per-frame path vertices.
 */
internal fun downsampleSegmentMinMax(
    segment: List<TelemetryPlotPoint>,
    plotStartX: Float,
    plotEndX: Float,
    maxBuckets: Int
): List<TelemetryPlotPoint> = if (segment.size <= 2 || maxBuckets <= 0) {
    segment
} else {
    val sliceBounds = resolveVisibleSliceBounds(segment, plotStartX, plotEndX)
    if (sliceBounds == null) {
        emptyList()
    } else {
        val (sliceStart, sliceEnd) = sliceBounds
        val visibleCount = sliceEnd - sliceStart + 1
        when {
            visibleCount <= maxBuckets * 2 + 2 && sliceStart == 0 && sliceEnd == segment.lastIndex -> segment
            visibleCount <= maxBuckets * 2 + 2 -> segment.subList(sliceStart, sliceEnd + 1)
            else -> downsampleInteriorBuckets(segment, sliceStart, sliceEnd, maxBuckets)
        }
    }
}

private fun resolveVisibleSliceBounds(
    segment: List<TelemetryPlotPoint>,
    plotStartX: Float,
    plotEndX: Float
): Pair<Int, Int>? {
    var firstVisible = -1
    var lastVisible = -1
    for (i in segment.indices) {
        if (segment[i].offset.x in plotStartX..plotEndX) {
            if (firstVisible == -1) firstVisible = i
            lastVisible = i
        }
    }
    if (firstVisible != -1) {
        return (firstVisible - 1).coerceAtLeast(0) to (lastVisible + 1).coerceAtMost(segment.lastIndex)
    }
    val crossesViewport = segment.first().offset.x < plotStartX && segment.last().offset.x > plotEndX
    return if (!crossesViewport) {
        null
    } else {
        var leftAnchor = 0
        var rightAnchor = segment.lastIndex
        for (i in segment.indices) {
            val x = segment[i].offset.x
            if (x <= plotStartX) leftAnchor = i
            if (x >= plotEndX) {
                rightAnchor = i
                break
            }
        }
        leftAnchor to rightAnchor
    }
}

private fun downsampleInteriorBuckets(
    segment: List<TelemetryPlotPoint>,
    sliceStart: Int,
    sliceEnd: Int,
    maxBuckets: Int
): List<TelemetryPlotPoint> {
    val result = ArrayList<TelemetryPlotPoint>(maxBuckets * 2 + 2)
    result.add(segment[sliceStart])

    val interiorStart = sliceStart + 1
    val interiorEnd = sliceEnd - 1
    val bucketSize = (interiorEnd - interiorStart + 1).toDouble() / maxBuckets.toDouble()

    for (b in 0 until maxBuckets) {
        val bStart = interiorStart + (b * bucketSize).toInt()
        val bEnd = (interiorStart + ((b + 1) * bucketSize).toInt() - 1).coerceIn(bStart, interiorEnd)
        addMinMaxBucketPoints(segment, bStart, bEnd, result)
    }

    result.add(segment[sliceEnd])
    return result
}

private fun addMinMaxBucketPoints(
    segment: List<TelemetryPlotPoint>,
    bStart: Int,
    bEnd: Int,
    out: MutableList<TelemetryPlotPoint>
) {
    var minIdx = bStart
    var maxIdx = bStart
    var minY = segment[bStart].offset.y
    var maxY = minY
    for (i in (bStart + 1)..bEnd) {
        val y = segment[i].offset.y
        if (y < minY) {
            minY = y
            minIdx = i
        }
        if (y > maxY) {
            maxY = y
            maxIdx = i
        }
    }
    when {
        minIdx == maxIdx -> out.add(segment[minIdx])
        minIdx < maxIdx -> {
            out.add(segment[minIdx])
            out.add(segment[maxIdx])
        }
        else -> {
            out.add(segment[maxIdx])
            out.add(segment[minIdx])
        }
    }
}

/**
 * Builds [CachedTelemetryCurveGeometry] for [TelemetryMetricGraph] inside `Modifier.drawWithCache`.
 */
internal fun buildCachedTelemetryCurveGeometry(
    pathPoints: List<PathPoint>,
    rawValues: List<Double?>,
    metricType: TelemetryMetricType,
    isTimeDomain: Boolean = false,
    startDist: Double = 0.0,
    visibleSpan: Double = 1.0,
    dataMin: Double = 0.0,
    dataMax: Double = 1.0,
    startPaddingPx: Float = 0f,
    topPaddingPx: Float = 0f,
    chartWidthPx: Float = 1f,
    chartHeightPx: Float = 1f,
    densityPxPerDp: Float = 1f,
    accentColor: Color = Color.Unspecified,
    useZoneColoredCurve: Boolean = false,
    zoneStrokeStops: List<Pair<Float, Color>> = emptyList(),
    zoneFillStops: List<Pair<Float, Color>> = emptyList(),
    effectiveHrThresholds: HeartRateZoneThresholds? = null,
    effectivePowerThresholds: PowerZoneThresholds? = null,
    dfaA1ThresholdT1: Float = 0f,
    dfaA1ThresholdT2: Float = 0f,
    isDarkSurface: Boolean = false,
    canRenderFreshModelOverlay: Boolean = false,
    effectiveShowFreshModel: Boolean = false,
    freshHrTrajectory: List<Double?> = emptyList(),
    activeOverlaySeries: List<TelemetrySourceSeries> = emptyList(),
    allOverlaySeries: List<TelemetrySourceSeries> = emptyList(),
    unit: MyUnits = MyUnits.METRIC,
    paceCeilingMinKm: Float = 0f
): CachedTelemetryCurveGeometry {
    val spec = MetricChartSpecRegistry.specFor(metricType)
    val vp = TelemetryViewportContext(
        metricType, isTimeDomain, startDist, visibleSpan, dataMin, dataMax,
        startPaddingPx, topPaddingPx, chartWidthPx, chartHeightPx, densityPxPerDp,
        spec.isHrvMetric, spec.isInvertedYAxis
    )
    val extracted = extractTelemetrySegments(pathPoints, rawValues, vp)
    val fillBaselineY = spec.resolveFillBaselineValue(dataMin, dataMax)?.let(vp::valueToY) ?: vp.baselineY
    val strokePaths = mutableListOf<Path>()
    val fillPaths = mutableListOf<Path>()
    val singleDots = mutableListOf<CachedTelemetrySingleDot>()
    val plottedCount = populateTelemetrySegmentPaths(
        extracted.rawSegments,
        vp,
        fillBaselineY,
        { value ->
            resolveSinglePointColor(
                useZoneColoredCurve, metricType, value, effectiveHrThresholds, effectivePowerThresholds,
                dfaA1ThresholdT1, dfaA1ThresholdT2, isDarkSurface, unit, accentColor
            )
        },
        strokePaths,
        fillPaths,
        singleDots
    )
    val (fillBrush, strokeBrush) = buildTelemetryCurveBrushes(
        useZoneColoredCurve, zoneFillStops, zoneStrokeStops, accentColor, topPaddingPx, vp.baselineY
    )
    val freshOverlay = if (canRenderFreshModelOverlay && effectiveShowFreshModel && freshHrTrajectory.isNotEmpty()) {
        buildFreshHrModelOverlay(pathPoints, rawValues, freshHrTrajectory, extracted.scanRange, vp)
    } else {
        TelemetryFreshModelOverlay(null, emptyList(), null, null)
    }
    val overlayCurves = buildTelemetryOverlayCurves(
        activeOverlaySeries, allOverlaySeries, vp, unit, paceCeilingMinKm, isDarkSurface, useZoneColoredCurve
    )
    val effects = buildTelemetryPathEffects(densityPxPerDp)
    return CachedTelemetryCurveGeometry(
        strokePaths, fillPaths, singleDots, extracted.gapIntervals, fillBrush, strokeBrush,
        effects.curveStroke, effects.thresholdDashEffect, effects.cursorDashEffect, effects.averageDotEffect,
        freshOverlay.calibWindowBounds, freshOverlay.driftPolygons,
        freshOverlay.freshModelPath, freshOverlay.freshModelStroke, overlayCurves, plottedCount
    )
}

private data class TelemetryPathEffects(
    val curveStroke: Stroke,
    val thresholdDashEffect: PathEffect,
    val cursorDashEffect: PathEffect,
    val averageDotEffect: PathEffect
)

private fun buildTelemetryPathEffects(densityPxPerDp: Float): TelemetryPathEffects = TelemetryPathEffects(
    curveStroke = Stroke(width = CURVE_STROKE_WIDTH_DP * densityPxPerDp, cap = StrokeCap.Round),
    thresholdDashEffect = PathEffect.dashPathEffect(
        floatArrayOf(THRESHOLD_DASH_DP * densityPxPerDp, THRESHOLD_DASH_DP * densityPxPerDp),
        0f
    ),
    cursorDashEffect = PathEffect.dashPathEffect(floatArrayOf(CURSOR_DASH_PX, CURSOR_DASH_PX), 0f),
    averageDotEffect = PathEffect.dashPathEffect(
        floatArrayOf(AVERAGE_DOT_ON_DP * densityPxPerDp, AVERAGE_DOT_OFF_DP * densityPxPerDp),
        0f
    )
)

private fun resolveSinglePointColor(
    useZoneColoredCurve: Boolean,
    metricType: TelemetryMetricType,
    value: Double,
    effectiveHrThresholds: HeartRateZoneThresholds? = null,
    effectivePowerThresholds: PowerZoneThresholds? = null,
    dfaA1ThresholdT1: Float = 0f,
    dfaA1ThresholdT2: Float = 0f,
    isDarkSurface: Boolean = false,
    unit: MyUnits = MyUnits.METRIC,
    accentColor: Color = Color.Unspecified
): Color = if (useZoneColoredCurve) {
    TelemetryZoneMath.resolveMetricZoneStrokeColor(
        metricType = metricType,
        value = value,
        hrThresholds = effectiveHrThresholds,
        powerThresholds = effectivePowerThresholds,
        dfaA1ThresholdT1 = dfaA1ThresholdT1,
        dfaA1ThresholdT2 = dfaA1ThresholdT2,
        isDarkSurface = isDarkSurface,
        unit = unit
    ) ?: accentColor
} else {
    accentColor
}

private fun resolveScanRange(
    pathPoints: List<PathPoint>,
    vp: TelemetryViewportContext
): IntRange = when {
    pathPoints.isEmpty() -> IntRange.EMPTY
    vp.isHrvMetric || pathPoints.size <= VIEWPORT_SCAN_MIN_POINTS -> 0..pathPoints.lastIndex
    else -> {
        val leftLower = TelemetryChartSearch.findLowerBoundIndex(pathPoints, vp.startDist, vp.isTimeDomain)
        val rightFloor = TelemetryChartSearch.findFloorIndex(pathPoints, vp.startDist + vp.visibleSpan, vp.isTimeDomain)
        (leftLower - 1).coerceAtLeast(0)..(rightFloor + 2).coerceAtMost(pathPoints.lastIndex)
    }
}

private class TelemetrySegmentExtractor(private val vp: TelemetryViewportContext) {
    val rawSegments = mutableListOf<MutableList<TelemetryPlotPoint>>()
    val gapIntervals = mutableListOf<TelemetryGapInterval>()
    private var currentSegment = mutableListOf<TelemetryPlotPoint>()
    private var inGap = false
    private var gapStartX = vp.startPaddingPx

    fun processSample(pt: PathPoint, rawValue: Double?) {
        val isArtifact = vp.isHrvMetric && pt.hrvArtifactRate != null &&
            pt.hrvArtifactRate > HRV_ARTIFACT_THRESHOLD_PCT
        val isValid = rawValue != null && rawValue.isFinite() && !isArtifact
        val xSpan = if (vp.isTimeDomain) pt.timeSec.toDouble() else pt.distance
        val x = vp.xForSpan(xSpan)
        val y = if (isValid && x.isFinite()) vp.valueToY(rawValue) else Float.NaN

        if (isValid && x.isFinite() && y.isFinite()) {
            appendValidPoint(x, y, rawValue)
        } else {
            recordInvalidPoint(x)
        }
    }

    private fun appendValidPoint(x: Float, y: Float, value: Double) {
        if (inGap) {
            if (gapStartX.isFinite()) gapIntervals.add(TelemetryGapInterval(gapStartX, x))
            inGap = false
        }
        currentSegment.add(TelemetryPlotPoint(Offset(x, y), value))
    }

    private fun recordInvalidPoint(x: Float) {
        if (!inGap) {
            val candidateStartX = currentSegment.lastOrNull()?.offset?.x ?: x
            if (candidateStartX.isFinite()) {
                gapStartX = candidateStartX
                inGap = true
            }
        }
        if (currentSegment.isNotEmpty()) {
            rawSegments.add(currentSegment)
            currentSegment = mutableListOf()
        }
    }

    fun finish(scanRange: IntRange): TelemetryExtractedSegments {
        val hasFiniteGap = gapStartX.isFinite() && vp.plotEndX.isFinite()
        if (currentSegment.isNotEmpty()) {
            rawSegments.add(currentSegment)
        } else if (inGap && vp.isHrvMetric && hasFiniteGap) {
            gapIntervals.add(TelemetryGapInterval(gapStartX, vp.plotEndX))
        }
        return TelemetryExtractedSegments(rawSegments, gapIntervals, scanRange)
    }
}

private fun extractTelemetrySegments(
    pathPoints: List<PathPoint>,
    rawValues: List<Double?>,
    vp: TelemetryViewportContext
): TelemetryExtractedSegments {
    val scanRange = resolveScanRange(pathPoints, vp)
    val extractor = TelemetrySegmentExtractor(vp)
    for (i in scanRange) {
        extractor.processSample(pathPoints[i], rawValues[i])
    }
    return extractor.finish(scanRange)
}

private fun populateTelemetrySegmentPaths(
    rawSegments: List<List<TelemetryPlotPoint>>,
    vp: TelemetryViewportContext,
    fillBaselineY: Float,
    resolveSingleDotColor: (Double) -> Color,
    strokePaths: MutableList<Path>,
    fillPaths: MutableList<Path>,
    singleDots: MutableList<CachedTelemetrySingleDot>
): Int {
    val maxBuckets = (vp.chartWidthPx.toInt() / 2).coerceIn(MIN_DOWNSAMPLE_BUCKETS, MAX_DOWNSAMPLE_BUCKETS)
    var plottedCount = 0
    for (rawSeg in rawSegments) {
        if (rawSeg.size == 1) {
            val pt = rawSeg[0]
            if (pt.offset.x in vp.startPaddingPx..vp.plotEndX) {
                singleDots.add(CachedTelemetrySingleDot(pt.offset, resolveSingleDotColor(pt.value)))
                plottedCount++
            }
        } else if (rawSeg.size > 1) {
            val seg = downsampleSegmentMinMax(rawSeg, vp.startPaddingPx, vp.plotEndX, maxBuckets)
            if (seg.size >= 2) {
                plottedCount += seg.size
                val (strokePath, fillPath) = buildStrokeAndFillPaths(seg, fillBaselineY)
                strokePaths.add(strokePath)
                fillPaths.add(fillPath)
            }
        }
    }
    return plottedCount
}

private fun buildStrokeAndFillPaths(
    seg: List<TelemetryPlotPoint>,
    fillBaselineY: Float
): Pair<Path, Path> {
    val strokePath = Path()
    val fillPath = Path()
    val firstPt = seg.first().offset
    strokePath.moveTo(firstPt.x, firstPt.y)
    fillPath.moveTo(firstPt.x, fillBaselineY)
    fillPath.lineTo(firstPt.x, firstPt.y)
    for (j in 1 until seg.size) {
        val pt = seg[j].offset
        strokePath.lineTo(pt.x, pt.y)
        fillPath.lineTo(pt.x, pt.y)
    }
    val lastPt = seg.last().offset
    fillPath.lineTo(lastPt.x, fillBaselineY)
    fillPath.close()
    return strokePath to fillPath
}

private fun buildTelemetryCurveBrushes(
    useZoneColoredCurve: Boolean,
    zoneFillStops: List<Pair<Float, Color>>,
    zoneStrokeStops: List<Pair<Float, Color>>,
    accentColor: Color,
    topPaddingPx: Float,
    baselineY: Float
): Pair<Brush, Brush?> {
    val fillBrush = if (useZoneColoredCurve) {
        Brush.verticalGradient(
            colorStops = zoneFillStops.toTypedArray(),
            startY = topPaddingPx,
            endY = baselineY
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                accentColor.copy(alpha = DEFAULT_FILL_TOP_ALPHA),
                accentColor.copy(alpha = DEFAULT_FILL_BOTTOM_ALPHA)
            ),
            startY = topPaddingPx,
            endY = baselineY
        )
    }
    val strokeBrush = if (useZoneColoredCurve) {
        Brush.verticalGradient(
            colorStops = zoneStrokeStops.toTypedArray(),
            startY = topPaddingPx,
            endY = baselineY
        )
    } else {
        null
    }
    return fillBrush to strokeBrush
}

private fun resolveCalibrationWindowBounds(
    pathPoints: List<PathPoint>,
    vp: TelemetryViewportContext
): Pair<Float, Float>? {
    val calibStartX = if (vp.isTimeDomain) {
        vp.xForSpan(CALIB_WINDOW_START_SEC.toDouble())
    } else {
        val ptStart = pathPoints.firstOrNull { it.timeSec >= CALIB_WINDOW_START_SEC } ?: pathPoints.firstOrNull()
        ptStart?.let { vp.xForSpan(it.distance) } ?: vp.startPaddingPx
    }
    val calibEndX = if (vp.isTimeDomain) {
        vp.xForSpan(CALIB_WINDOW_END_SEC.toDouble())
    } else {
        val ptEnd = pathPoints.firstOrNull { it.timeSec >= CALIB_WINDOW_END_SEC } ?: pathPoints.lastOrNull()
        ptEnd?.let { vp.xForSpan(it.distance) } ?: vp.plotEndX
    }
    val leftX = maxOf(vp.startPaddingPx, minOf(calibStartX, calibEndX))
    val rightX = minOf(vp.plotEndX, maxOf(calibStartX, calibEndX))
    return if (rightX > leftX) leftX to rightX else null
}

private class DriftPolygonAccumulator(private val vp: TelemetryViewportContext) {
    val polygons = mutableListOf<Path>()
    private val actualPts = mutableListOf<Offset>()
    private val freshPts = mutableListOf<Offset>()

    fun recordSample(act: Double?, fr: Double, x: Float, yFr: Float) {
        val yAct = if (act != null && act.isFinite()) vp.valueToY(act) else Float.NaN
        when {
            !yAct.isFinite() || act == null -> if (actualPts.isNotEmpty()) flush()
            act > fr -> {
                actualPts.add(Offset(x, yAct))
                freshPts.add(Offset(x, yFr))
            }
            actualPts.isNotEmpty() -> {
                actualPts.add(Offset(x, yAct))
                freshPts.add(Offset(x, yFr))
                flush()
            }
        }
    }

    fun flushIfPending() {
        if (actualPts.isNotEmpty()) flush()
    }

    fun flush() {
        if (actualPts.size >= 2) {
            val driftPoly = Path()
            driftPoly.moveTo(actualPts.first().x, actualPts.first().y)
            for (j in 1 until actualPts.size) driftPoly.lineTo(actualPts[j].x, actualPts[j].y)
            for (j in freshPts.indices.reversed()) driftPoly.lineTo(freshPts[j].x, freshPts[j].y)
            driftPoly.close()
            polygons.add(driftPoly)
        }
        actualPts.clear()
        freshPts.clear()
    }
}

private fun buildFreshHrModelOverlay(
    pathPoints: List<PathPoint>,
    rawValues: List<Double?>,
    freshHrTrajectory: List<Double?>,
    scanRange: IntRange,
    vp: TelemetryViewportContext
): TelemetryFreshModelOverlay {
    val calibWindowBounds = resolveCalibrationWindowBounds(pathPoints, vp)
    val drift = DriftPolygonAccumulator(vp)
    val builtFreshPath = Path()
    var freshStarted = false

    for (i in scanRange) {
        val pt = pathPoints[i]
        val fr = freshHrTrajectory.getOrNull(i)
        val xSpan = if (vp.isTimeDomain) pt.timeSec.toDouble() else pt.distance
        val x = vp.xForSpan(xSpan)
        val yFr = if (fr != null && fr.isFinite() && x.isFinite()) vp.valueToY(fr) else Float.NaN
        if (yFr.isFinite() && fr != null) {
            if (!freshStarted) {
                builtFreshPath.moveTo(x, yFr)
                freshStarted = true
            } else {
                builtFreshPath.lineTo(x, yFr)
            }
            drift.recordSample(rawValues[i], fr, x, yFr)
        } else {
            drift.flushIfPending()
        }
    }
    drift.flush()

    val stroke = if (freshStarted) {
        Stroke(
            width = CURVE_STROKE_WIDTH_DP * vp.densityPxPerDp,
            pathEffect = PathEffect.dashPathEffect(
                floatArrayOf(FRESH_MODEL_DASH_ON_DP * vp.densityPxPerDp, FRESH_MODEL_DASH_OFF_DP * vp.densityPxPerDp),
                0f
            ),
            cap = StrokeCap.Round
        )
    } else {
        null
    }
    return TelemetryFreshModelOverlay(
        calibWindowBounds = calibWindowBounds,
        driftPolygons = drift.polygons,
        freshModelPath = if (freshStarted) builtFreshPath else null,
        freshModelStroke = stroke
    )
}

private fun buildOverlayStroke(colorIdx: Int, densityPxPerDp: Float): Stroke {
    val dashLen = (if (colorIdx % 2 == 0) OVERLAY_EVEN_DASH_DP else OVERLAY_ODD_DASH_DP) * densityPxPerDp
    val gapLen = OVERLAY_GAP_DP * densityPxPerDp
    return Stroke(
        width = OVERLAY_STROKE_WIDTH_DP * densityPxPerDp,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(dashLen, gapLen), 0f),
        cap = StrokeCap.Round
    )
}

private fun buildTelemetryOverlayCurves(
    activeOverlaySeries: List<TelemetrySourceSeries>,
    allOverlaySeries: List<TelemetrySourceSeries>,
    vp: TelemetryViewportContext,
    unit: MyUnits,
    paceCeilingMinKm: Float,
    isDarkSurface: Boolean,
    useZoneColoredCurve: Boolean
): List<CachedOverlayCurvePath> {
    if (activeOverlaySeries.isEmpty()) return emptyList()
    return buildList {
        for (series in activeOverlaySeries) {
            val colorIdx = allOverlaySeries.indexOfFirst { it.columnName == series.columnName }.coerceAtLeast(0)
            val color = overlayStrokeColor(
                index = colorIdx,
                isDarkSurface = isDarkSurface,
                avoidZoneColors = useZoneColoredCurve
            )
            val path = buildSingleTelemetryOverlayPath(series, vp, unit, paceCeilingMinKm)
            if (path != null) {
                add(CachedOverlayCurvePath(path, color, buildOverlayStroke(colorIdx, vp.densityPxPerDp)))
            }
        }
    }
}

private fun buildSingleTelemetryOverlayPath(
    series: TelemetrySourceSeries,
    vp: TelemetryViewportContext,
    unit: MyUnits,
    paceCeilingMinKm: Float
): Path? {
    val path = Path()
    var started = false
    var hasAnyPoint = false
    for (pt in series.points) {
        val chartValue = resolveOverlayValueForChart(pt.value, vp.metricType, unit, paceCeilingMinKm)
        val xSpan = if (vp.isTimeDomain) pt.timeSec.toDouble() else pt.distance
        val x = vp.xForSpan(xSpan)
        val y = if (chartValue != null && chartValue.isFinite()) vp.valueToY(chartValue) else Float.NaN
        if (x.isFinite() && y.isFinite()) {
            if (!started) {
                path.moveTo(x, y)
                started = true
            } else {
                path.lineTo(x, y)
            }
            hasAnyPoint = true
        } else if (vp.metricType == TelemetryMetricType.PACE || chartValue != null) {
            started = false
        }
    }
    return if (hasAnyPoint) path else null
}

/**
 * Builds coalesced fill + stroke [Path] runs per contiguous slope-grade color for [ElevationProfile]
 * inside `Modifier.drawWithCache` (`REQ-UI-2803.1`, `REQ-UI-2793.1`).
 */
internal fun buildCachedElevationCurveGeometry(
    segments: List<ElevationSegment>,
    isTimeDomain: Boolean = false,
    currentStartDist: Double = 0.0,
    visibleSpan: Double = 1.0,
    minAlt: Double = 0.0,
    altRange: Double = 1.0,
    width: Float = 1f,
    height: Float = 1f,
    densityPxPerDp: Float = 1f,
    activeOverlaySeries: List<TelemetrySourceSeries> = emptyList(),
    allOverlaySeries: List<TelemetrySourceSeries> = emptyList()
): CachedElevationCurveGeometry {
    val runs = buildCoalescedElevationRuns(
        segments = segments,
        isTimeDomain = isTimeDomain,
        currentStartDist = currentStartDist,
        visibleSpan = visibleSpan,
        width = width,
        height = height
    )
    val overlayCurves = if (activeOverlaySeries.isEmpty() || altRange <= 0.0) {
        emptyList()
    } else {
        buildElevationOverlayCurves(
            activeOverlaySeries = activeOverlaySeries,
            allOverlaySeries = allOverlaySeries,
            vp = ElevationOverlayViewport(
                isTimeDomain, currentStartDist, visibleSpan, minAlt, altRange, width, height, densityPxPerDp
            )
        )
    }
    return CachedElevationCurveGeometry(
        runs = runs,
        stroke = Stroke(width = CURVE_STROKE_WIDTH_DP * densityPxPerDp, cap = StrokeCap.Round),
        overlayCurves = overlayCurves
    )
}

private data class ElevationOverlayViewport(
    val isTimeDomain: Boolean,
    val currentStartDist: Double,
    val visibleSpan: Double,
    val minAlt: Double,
    val altRange: Double,
    val width: Float,
    val height: Float,
    val densityPxPerDp: Float
)

private class ElevationRunAccumulator(private val height: Float) {
    val runs = mutableListOf<CachedElevationColorRun>()
    private var runColor: Color? = null
    private var runFillPath: Path? = null
    private var runStrokePath: Path? = null
    private var runLastX = 0f
    private var runLastY = 0f

    fun flush() {
        val color = runColor
        val fill = runFillPath
        val stroke = runStrokePath
        if (color != null && fill != null && stroke != null) {
            fill.lineTo(runLastX, height)
            fill.close()
            runs.add(CachedElevationColorRun(color = color, fillPath = fill, strokePath = stroke))
        }
        runColor = null
        runFillPath = null
        runStrokePath = null
    }

    fun appendSegment(color: Color, x1: Float, y1: Float, x2: Float, y2: Float) {
        val isContiguous = runColor == color &&
            runFillPath != null &&
            abs(x1 - runLastX) <= ELEVATION_CONTIGUOUS_EPS_PX &&
            abs(y1 - runLastY) <= ELEVATION_CONTIGUOUS_EPS_PX
        if (!isContiguous) {
            flush()
            runColor = color
            runFillPath = Path().apply {
                moveTo(x1, height)
                lineTo(x1, y1)
                lineTo(x2, y2)
            }
            runStrokePath = Path().apply {
                moveTo(x1, y1)
                lineTo(x2, y2)
            }
        } else {
            runFillPath?.lineTo(x2, y2)
            runStrokePath?.lineTo(x2, y2)
        }
        runLastX = x2
        runLastY = y2
    }
}

private fun buildCoalescedElevationRuns(
    segments: List<ElevationSegment>,
    isTimeDomain: Boolean,
    currentStartDist: Double,
    visibleSpan: Double,
    width: Float,
    height: Float
): List<CachedElevationColorRun> {
    val endDist = currentStartDist + visibleSpan
    val acc = ElevationRunAccumulator(height)

    for (seg in segments) {
        val v1 = if (isTimeDomain) seg.timeSec1.toDouble() else seg.dist1
        val v2 = if (isTimeDomain) seg.timeSec2.toDouble() else seg.dist2
        if (v2 >= currentStartDist && v1 <= endDist) {
            val x1 = ElevationProfileZoomMath.distanceToCanvasX(v1, currentStartDist, visibleSpan, width)
            val y1 = height - (seg.altNorm1 * height)
            val x2 = ElevationProfileZoomMath.distanceToCanvasX(v2, currentStartDist, visibleSpan, width)
            val y2 = height - (seg.altNorm2 * height)
            val allFinite = x1.isFinite() && y1.isFinite() && x2.isFinite() && y2.isFinite() && height.isFinite()
            if (allFinite) {
                acc.appendSegment(seg.color, x1, y1, x2, y2)
            } else {
                acc.flush()
            }
        }
    }
    acc.flush()
    return acc.runs
}

private fun buildElevationOverlayCurves(
    activeOverlaySeries: List<TelemetrySourceSeries>,
    allOverlaySeries: List<TelemetrySourceSeries>,
    vp: ElevationOverlayViewport
): List<CachedOverlayCurvePath> = buildList {
    for (series in activeOverlaySeries) {
        val colorIdx = allOverlaySeries.indexOfFirst { it.columnName == series.columnName }.coerceAtLeast(0)
        val path = Path()
        var started = false
        for (pt in series.points) {
            if (pt.value.isFinite()) {
                val xSpan = if (vp.isTimeDomain) pt.timeSec.toDouble() else pt.distance
                val x = ElevationProfileZoomMath.distanceToCanvasX(xSpan, vp.currentStartDist, vp.visibleSpan, vp.width)
                val y = vp.height - (((pt.value - vp.minAlt) / vp.altRange).toFloat() * vp.height)
                if (x.isFinite() && y.isFinite()) {
                    if (!started) {
                        path.moveTo(x, y)
                        started = true
                    } else {
                        path.lineTo(x, y)
                    }
                } else {
                    started = false
                }
            }
        }
        if (started) {
            val stroke = buildOverlayStroke(colorIdx, vp.densityPxPerDp)
            add(CachedOverlayCurvePath(path, overlayStrokeColor(colorIdx), stroke))
        }
    }
}
