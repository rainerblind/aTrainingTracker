/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.ui.map

import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.trainingtracker.MyUnits

/**
 * Pure mathematical engine encapsulating visible window calculations, coordinate transformations,
 * centroid-anchored zoom scaling, clamping invariants, and adaptive tick sizing for [ElevationProfile].
 * (REQ-UI-192)
 */
object ElevationProfileZoomMath {
    const val MIN_ZOOM = 1.0f
    const val MAX_ZOOM = 10.0f
    const val MIN_TRACK_DIST_FOR_ZOOM = 10.0 // meters

    /**
     * Calculates the horizontal distance span displayed within the viewport.
     */
    fun calculateVisibleDistance(totalDist: Double, zoomScale: Float): Double = when {
        !totalDist.isFinite() || totalDist <= 0.0 -> 0.0
        totalDist <= MIN_TRACK_DIST_FOR_ZOOM -> totalDist
        else -> {
            val clampedScale = if (zoomScale.isFinite()) zoomScale.coerceIn(MIN_ZOOM, MAX_ZOOM) else MIN_ZOOM
            val visible = totalDist / clampedScale
            if (visible.isFinite()) visible.coerceAtLeast(1.0) else totalDist
        }
    }

    /**
     * Clamps the visible window start distance strictly within [0.0 .. (totalDist - visibleDist)].
     */
    fun clampStartDistance(totalDist: Double, visibleDist: Double, rawStartDist: Double): Double {
        if (!totalDist.isFinite() || !visibleDist.isFinite() || !rawStartDist.isFinite()) return 0.0
        val maxStart = (totalDist - visibleDist).coerceAtLeast(0.0)
        return rawStartDist.coerceIn(0.0, maxStart)
    }

    /**
     * Panning navigation: shifts [currentStartDist] horizontally by [panDeltaX] pixels across [canvasWidth].
     */
    fun applyPan(
        currentStartDist: Double,
        visibleDist: Double,
        panDeltaX: Float,
        canvasWidth: Float,
        totalDist: Double
    ): Double {
        val safeStart = if (currentStartDist.isFinite()) currentStartDist else 0.0
        val invalidCanvas = !canvasWidth.isFinite() || canvasWidth <= 0f
        val invalidTrack = !totalDist.isFinite() || totalDist <= MIN_TRACK_DIST_FOR_ZOOM
        return when {
            invalidCanvas || invalidTrack -> safeStart
            !visibleDist.isFinite() || !panDeltaX.isFinite() -> clampStartDistance(totalDist, visibleDist, safeStart)
            else -> {
                val distDelta = (panDeltaX / canvasWidth).toDouble() * visibleDist
                clampStartDistance(totalDist, visibleDist, safeStart - distDelta)
            }
        }
    }

    /**
     * Maps an absolute route distance to pixel X position on canvas of width [canvasWidth].
     */
    fun distanceToCanvasX(dist: Double, startDist: Double, visibleDist: Double, canvasWidth: Float): Float {
        val domainValid = dist.isFinite() && startDist.isFinite() && visibleDist.isFinite()
        val canvasValid = canvasWidth.isFinite() && visibleDist > 0.0 && canvasWidth > 0f
        if (!domainValid || !canvasValid) return 0f
        val x = (((dist - startDist) / visibleDist) * canvasWidth).toFloat()
        return if (x.isFinite()) x else 0f
    }

    /**
     * Maps a pixel X coordinate on canvas back to absolute route distance in meters.
     */
    fun canvasXToDistance(canvasX: Float, startDist: Double, visibleDist: Double, canvasWidth: Float, totalDist: Double = startDist + visibleDist): Double {
        val safeStart = if (startDist.isFinite()) startDist.coerceAtLeast(0.0) else 0.0
        val safeVisible = if (visibleDist.isFinite()) visibleDist.coerceAtLeast(0.0) else 0.0
        val endDist = safeStart + safeVisible
        val maxDist = if (totalDist.isFinite() && totalDist >= endDist) totalDist else endDist
        if (!canvasWidth.isFinite() || canvasWidth <= 0f || !canvasX.isFinite()) return safeStart.coerceIn(0.0, maxDist)
        val ratio = (canvasX / canvasWidth).toDouble().let { if (it.isFinite()) it.coerceIn(0.0, 1.0) else 0.0 }
        return (safeStart + ratio * safeVisible).coerceIn(safeStart, maxDist)
    }

    /**
     * Applies a zoom scale adjustment anchored around gesture centroid [centroidX].
     * Guarantees that the distance at [centroidX] remains stationary under the touch point.
     */
    fun applyZoomAtCentroid(
        totalDist: Double,
        currentZoom: Float,
        targetZoom: Float,
        centroidX: Float,
        canvasWidth: Float,
        currentStartDist: Double
    ): Pair<Float, Double> {
        if (!totalDist.isFinite() || totalDist <= MIN_TRACK_DIST_FOR_ZOOM) return Pair(1.0f, 0.0)
        val safeCurrentZoom = if (currentZoom.isFinite()) currentZoom.coerceIn(MIN_ZOOM, MAX_ZOOM) else MIN_ZOOM
        val newZoom = if (targetZoom.isFinite()) targetZoom.coerceIn(MIN_ZOOM, MAX_ZOOM) else safeCurrentZoom
        val safeStart = if (currentStartDist.isFinite()) currentStartDist else 0.0
        val currentVisible = calculateVisibleDistance(totalDist, safeCurrentZoom)
        val centroidRatio = if (canvasWidth.isFinite() && canvasWidth > 0f && centroidX.isFinite()) {
            (centroidX / canvasWidth).toDouble().coerceIn(0.0, 1.0)
        } else {
            0.5
        }
        val centroidDist = safeStart + centroidRatio * currentVisible
        val newVisible = calculateVisibleDistance(totalDist, newZoom)
        val newStartDist = clampStartDistance(totalDist, newVisible, centroidDist - centroidRatio * newVisible)
        return Pair(newZoom, newStartDist)
    }

    /**
     * Determines an adaptive distance tick interval based on the visible distance span.
     * (REQ-UI-192 / REQ-UI-272)
     */
    fun calculateAdaptiveDistanceStep(visibleDist: Double, unit: MyUnits): Float {
        return if (unit == MyUnits.METRIC) {
            when {
                visibleDist > 50_000 -> 10_000f
                visibleDist > 20_000 -> 5_000f
                visibleDist > 10_000 -> 2_000f
                visibleDist > 5_000 -> 1_000f
                visibleDist > 2_000 -> 500f
                visibleDist > 800 -> 250f
                visibleDist > 300 -> 100f
                visibleDist > 150 -> 50f
                else -> 25f
            }
        } else {
            val visibleMiles = visibleDist / BANALService.METER_PER_MILE
            val mileStep = when {
                visibleMiles > 30 -> 5f
                visibleMiles > 10 -> 2f
                visibleMiles > 3 -> 1f
                visibleMiles > 1 -> 0.5f
                visibleMiles > 0.5 -> 0.25f
                visibleMiles > 0.2 -> 0.1f
                else -> 0.05f
            }
            (mileStep * BANALService.METER_PER_MILE).toFloat()
        }
    }

    /**
     * Scales up [calculateAdaptiveDistanceStep] along canonical round metric/imperial intervals
     * when [plotWidthPx] is too narrow for the base step to fit [minTickPitchPx], preventing
     * greedy collision suppression from producing uneven tick jumps (e.g. `2, 5`) on narrow charts
     * while preserving full-width intervals (`REQ-UI-272`, `ATT-9816`).
     */
    fun resolveReadableDistanceStep(
        visibleDist: Double,
        unit: MyUnits,
        plotWidthPx: Float,
        minTickPitchPx: Float
    ): Double {
        val baseStep = calculateAdaptiveDistanceStep(visibleDist, unit).toDouble()
        if (visibleDist <= 0.0 || plotWidthPx <= 0f || minTickPitchPx <= 0f) return baseStep
        if ((baseStep / visibleDist) * plotWidthPx >= minTickPitchPx) return baseStep

        val ladderMeters = if (unit == MyUnits.METRIC) {
            doubleArrayOf(25.0, 50.0, 100.0, 250.0, 500.0, 1_000.0, 2_000.0, 5_000.0, 10_000.0, 20_000.0, 50_000.0)
        } else {
            val mi = BANALService.METER_PER_MILE
            doubleArrayOf(0.05 * mi, 0.1 * mi, 0.25 * mi, 0.5 * mi, 1.0 * mi, 2.0 * mi, 5.0 * mi, 10.0 * mi, 25.0 * mi)
        }
        for (candidate in ladderMeters) {
            if (candidate >= baseStep && (candidate / visibleDist) * plotWidthPx >= minTickPitchPx) {
                return candidate
            }
        }
        return ladderMeters.last().coerceAtLeast(baseStep)
    }

    /**
     * Determines whether an intermediate X-axis tick label satisfies boundary clearance
     * and minimum spacing from the previously rendered label to prevent overlapping text.
     * (REQ-UI-272 / ATT-2385)
     */
    fun shouldRenderTickLabel(
        labelLeft: Float,
        labelRight: Float,
        lastDrawnRightX: Float,
        startClearanceThreshold: Float,
        endClearanceThreshold: Float,
        minSpacing: Float = 24f
    ): Boolean {
        val startClearance = labelLeft >= startClearanceThreshold
        val endClearance = labelRight <= endClearanceThreshold
        val spacingClearance = lastDrawnRightX < 0f || (labelLeft >= lastDrawnRightX + minSpacing)
        return startClearance && endClearance && spacingClearance
    }

    /**
     * Determines whether an intermediate Y-axis altitude grid label satisfies vertical boundary clearance
     * (against bottom minimum altitude label at [canvasHeight] and top maximum altitude label at [maxLabelBaselineY])
     * and minimum spacing from the previously rendered intermediate tick ([lastY]).
     * (REQ-UI-494.1 / ATT-5845)
     *
     * @param y Raw tick line Y-coordinate
     * @param canvasHeight Total plot canvas height
     * @param maxLabelBaselineY Baseline Y-coordinate of the top maximum altitude label
     * @param lastY Y-coordinate of the previously rendered intermediate tick line (or negative initial value)
     * @param textSize Text size of intermediate label paint
     * @param clearanceMultiplier Multiplier applied to [textSize] (default 1.35f)
     * @param baselineOffset Downward offset applied from [y] to draw baseline (default 10f)
     */
    fun shouldRenderYTickLabel(
        y: Float,
        canvasHeight: Float,
        maxLabelBaselineY: Float,
        lastY: Float,
        textSize: Float,
        clearanceMultiplier: Float = 1.35f,
        baselineOffset: Float = 10f
    ): Boolean {
        val labelBaselineY = y + baselineOffset
        val minClearance = textSize * clearanceMultiplier
        val bottomClearance = (canvasHeight - labelBaselineY) >= minClearance
        val topClearance = (labelBaselineY - maxLabelBaselineY) >= minClearance
        val spacingClearance = lastY < 0f || Math.abs(y - lastY) >= minClearance
        return bottomClearance && topClearance && spacingClearance
    }


    /**
     * Determines an adaptive time tick interval in seconds based on visible time span in seconds.
     * (REQ-UI-201 / ATT-1391)
     */
    fun calculateAdaptiveTimeStep(visibleTimeSec: Double): Long {
        return when {
            visibleTimeSec > 14400 -> 3600L // > 4h: 1h ticks
            visibleTimeSec > 7200 -> 1800L  // > 2h: 30m ticks
            visibleTimeSec > 3600 -> 900L   // > 1h: 15m ticks
            visibleTimeSec > 1800 -> 300L   // > 30m: 5m ticks
            visibleTimeSec > 600 -> 120L    // > 10m: 2m ticks
            visibleTimeSec > 240 -> 60L     // > 4m: 1m ticks
            else -> 30L                     // <= 4m: 30s ticks
        }
    }

    /**
     * Formats elapsed seconds into an adaptive readable time label (m:ss or h:mm:ss).
     * (REQ-UI-201 / ATT-1391)
     */
    fun formatTimeTick(seconds: Long): String {
        val s = seconds.coerceAtLeast(0L)
        val hours = s / 3600
        val minutes = (s % 3600) / 60
        val secs = s % 60
        return if (hours > 0) {
            String.format(java.util.Locale.US, "%d:%02d:%02d", hours, minutes, secs)
        } else {
            String.format(java.util.Locale.US, "%d:%02d", minutes, secs)
        }
    }

    /**
     * Checks whether an absolute distance point is within the visible window.
     */
    fun isDistanceVisible(dist: Double, startDist: Double, visibleDist: Double): Boolean {
        val endDist = startDist + visibleDist
        return dist in startDist..endDist
    }

    /**
     * Calculates the dynamic vertical clearance required above summit peaks to render
     * climb category marker badges without clipping (REQ-UI-274, TST-UI-322).
     *
     * @param badgeTextSizeDp Rendered badge font size in Dp (dynamically scaled via LocalDensity)
     * @param pillPaddingVDp Total vertical padding inside the pill (default 4dp: 2dp top + 2dp bottom)
     * @param stemLengthDp Vertical length of the pin stem connecting summit to pill (8dp)
     * @param safetyMarginDp Protective boundary clearance between badge top and container ceiling (2dp)
     * @return Minimum vertical top clearance in Dp
     */
    fun calculateRequiredClimbTopClearance(
        badgeTextSizeDp: Float,
        pillPaddingVDp: Float = 4f,
        stemLengthDp: Float = 8f,
        safetyMarginDp: Float = 2f
    ): Float = badgeTextSizeDp + pillPaddingVDp + stemLengthDp + safetyMarginDp

    /**
     * Calculates the effective top padding for [ElevationProfile], preserving container height stability
     * and guaranteeing a minimum viable chart plotting height under constrained containers (REQ-UI-274).
     *
     * Under ASPICE invariant preservation:
     * - Detail views (showZoomControls = true): baseTopPadding (44dp) exceeds required clearance, so 0dp overhead.
     * - Compact views without climbs: baseTopPadding (16dp) is preserved with 0dp overhead.
     * - Compact views with climbs: expands to at least [requiredClearanceDp] (24dp at 1.0x font scale).
     * - Fixed-height views: container clamped to fixedHeight; reserves at least [minChartHeightDp] (32dp)
     *   for elevation plotting while allocating available headroom up to [requiredClearanceDp].
     */
    fun calculateEffectiveTopPadding(
        fixedHeightDp: Float?,
        baseTopPaddingDp: Float,
        bottomPaddingDp: Float,
        requiredClearanceDp: Float,
        isTimeDomain: Boolean,
        hasClimbs: Boolean,
        minChartHeightDp: Float = 32f
    ): Float {
        return if (fixedHeightDp != null) {
            if (!isTimeDomain && hasClimbs) {
                val maxAllowedTop = (fixedHeightDp - bottomPaddingDp - minChartHeightDp).coerceAtLeast(8f)
                requiredClearanceDp.coerceIn(8f, maxAllowedTop)
            } else {
                8f
            }
        } else {
            val overhead = if (!isTimeDomain && hasClimbs) {
                (requiredClearanceDp - baseTopPaddingDp).coerceAtLeast(0f)
            } else {
                0f
            }
            baseTopPaddingDp + overhead
        }
    }

    /**
     * Calculates boundary ceiling clamping for climb category badge pill tops (REQ-UI-274).
     *
     * Ensures that even when a climb summit reaches the maximum route elevation (Canvas Y = 0f),
     * the badge top in Composable Box coordinates satisfies y_box >= safetyMarginPx (2dp),
     * preventing surface boundary clipping.
     */
    fun calculateClampedPillTop(
        unconstrainedPillTop: Float,
        effectiveTopPaddingPx: Float,
        safetyMarginPx: Float = 2f
    ): Float {
        val minAllowedPillTop = -effectiveTopPaddingPx + safetyMarginPx
        return unconstrainedPillTop.coerceAtLeast(minAllowedPillTop)
    }

    /**
     * Enforces symmetric horizontal safety margins on climb badge pills (REQ-UI-274).
     *
     * Symmetrically clamps pill X coordinate within [safetyMarginPx, canvasWidthPx - pillWidthPx - safetyMarginPx].
     * Because the margin is applied symmetrically to both left (X=0) and right (X=width) boundaries,
     * this guarantees zero horizontal clipping in both LTR and RTL rendering environments.
     */
    fun calculateClampedPillLeft(
        summitXPx: Float,
        pillWidthPx: Float,
        canvasWidthPx: Float,
        safetyMarginPx: Float = 2f
    ): Float {
        val maxLeft = (canvasWidthPx - pillWidthPx - safetyMarginPx).coerceAtLeast(safetyMarginPx)
        return (summitXPx - pillWidthPx / 2f).coerceIn(safetyMarginPx, maxLeft)
    }
}

