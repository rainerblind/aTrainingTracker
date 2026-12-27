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
import java.util.Locale

/**
 * Pure mathematical engine encapsulating visible window calculations, coordinate transformations,
 * centroid-anchored zoom scaling, clamping invariants, and adaptive tick sizing for [ElevationProfile].
 * (REQ-UI-192)
 */
object ElevationProfileZoomMath {
    const val MIN_ZOOM = 1.0f
    const val MAX_ZOOM = 10.0f
    const val MIN_TRACK_DIST_FOR_ZOOM = 10.0 // meters

    private const val DEFAULT_CENTROID_RATIO = 0.5
    private const val HALF_DIVISOR = 2f
    private const val FIXED_HEIGHT_MIN_TOP_PADDING_DP = 8f

    private const val METRIC_DIST_TIER_1 = 50_000.0
    private const val METRIC_DIST_TIER_2 = 20_000.0
    private const val METRIC_DIST_TIER_3 = 10_000.0
    private const val METRIC_DIST_TIER_4 = 5_000.0
    private const val METRIC_DIST_TIER_5 = 2_000.0
    private const val METRIC_DIST_TIER_6 = 800.0
    private const val METRIC_DIST_TIER_7 = 300.0
    private const val METRIC_DIST_TIER_8 = 150.0

    private const val METRIC_STEP_10KM = 10_000f
    private const val METRIC_STEP_5KM = 5_000f
    private const val METRIC_STEP_2KM = 2_000f
    private const val METRIC_STEP_1KM = 1_000f
    private const val METRIC_STEP_500M = 500f
    private const val METRIC_STEP_250M = 250f
    private const val METRIC_STEP_100M = 100f
    private const val METRIC_STEP_50M = 50f
    private const val METRIC_STEP_25M = 25f

    private const val IMPERIAL_MILES_TIER_1 = 30.0
    private const val IMPERIAL_MILES_TIER_2 = 10.0
    private const val IMPERIAL_MILES_TIER_3 = 3.0
    private const val IMPERIAL_MILES_TIER_4 = 1.0
    private const val IMPERIAL_MILES_TIER_5 = 0.5
    private const val IMPERIAL_MILES_TIER_6 = 0.2

    private const val IMPERIAL_STEP_5MI = 5f
    private const val IMPERIAL_STEP_2MI = 2f
    private const val IMPERIAL_STEP_1MI = 1f
    private const val IMPERIAL_STEP_HALF_MI = 0.5f
    private const val IMPERIAL_STEP_QUARTER_MI = 0.25f
    private const val IMPERIAL_STEP_TENTH_MI = 0.1f
    private const val IMPERIAL_STEP_TWENTIETH_MI = 0.05f

    private val METRIC_STEP_LADDER_METERS = doubleArrayOf(
        25.0, 50.0, 100.0, 250.0, 500.0, 1_000.0, 2_000.0, 5_000.0, 10_000.0, 20_000.0, 50_000.0
    )
    private val IMPERIAL_STEP_LADDER_MILES = doubleArrayOf(
        0.05, 0.1, 0.25, 0.5, 1.0, 2.0, 5.0, 10.0, 25.0
    )

    private const val TIME_TIER_4H_SEC = 14_400.0
    private const val TIME_TIER_2H_SEC = 7_200.0
    private const val TIME_TIER_1H_SEC = 3_600.0
    private const val TIME_TIER_30M_SEC = 1_800.0
    private const val TIME_TIER_10M_SEC = 600.0
    private const val TIME_TIER_4M_SEC = 240.0

    private const val TIME_STEP_1H_SEC = 3_600L
    private const val TIME_STEP_30M_SEC = 1_800L
    private const val TIME_STEP_15M_SEC = 900L
    private const val TIME_STEP_5M_SEC = 300L
    private const val TIME_STEP_2M_SEC = 120L
    private const val TIME_STEP_1M_SEC = 60L
    private const val TIME_STEP_30S_SEC = 30L
    private const val SECONDS_PER_HOUR = 3_600L
    private const val SECONDS_PER_MINUTE = 60L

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
    fun canvasXToDistance(
        canvasX: Float,
        startDist: Double,
        visibleDist: Double,
        canvasWidth: Float,
        totalDist: Double = startDist + visibleDist
    ): Double {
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
            DEFAULT_CENTROID_RATIO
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
                visibleDist > METRIC_DIST_TIER_1 -> METRIC_STEP_10KM
                visibleDist > METRIC_DIST_TIER_2 -> METRIC_STEP_5KM
                visibleDist > METRIC_DIST_TIER_3 -> METRIC_STEP_2KM
                visibleDist > METRIC_DIST_TIER_4 -> METRIC_STEP_1KM
                visibleDist > METRIC_DIST_TIER_5 -> METRIC_STEP_500M
                visibleDist > METRIC_DIST_TIER_6 -> METRIC_STEP_250M
                visibleDist > METRIC_DIST_TIER_7 -> METRIC_STEP_100M
                visibleDist > METRIC_DIST_TIER_8 -> METRIC_STEP_50M
                else -> METRIC_STEP_25M
            }
        } else {
            val visibleMiles = visibleDist / BANALService.METER_PER_MILE
            val mileStep = when {
                visibleMiles > IMPERIAL_MILES_TIER_1 -> IMPERIAL_STEP_5MI
                visibleMiles > IMPERIAL_MILES_TIER_2 -> IMPERIAL_STEP_2MI
                visibleMiles > IMPERIAL_MILES_TIER_3 -> IMPERIAL_STEP_1MI
                visibleMiles > IMPERIAL_MILES_TIER_4 -> IMPERIAL_STEP_HALF_MI
                visibleMiles > IMPERIAL_MILES_TIER_5 -> IMPERIAL_STEP_QUARTER_MI
                visibleMiles > IMPERIAL_MILES_TIER_6 -> IMPERIAL_STEP_TENTH_MI
                else -> IMPERIAL_STEP_TWENTIETH_MI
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
        val hasValidPlot = visibleDist > 0.0 && plotWidthPx > 0f && minTickPitchPx > 0f
        if (!hasValidPlot || (baseStep / visibleDist) * plotWidthPx >= minTickPitchPx) {
            return baseStep
        }

        val ladderMeters = if (unit == MyUnits.METRIC) {
            METRIC_STEP_LADDER_METERS
        } else {
            DoubleArray(IMPERIAL_STEP_LADDER_MILES.size) { idx ->
                IMPERIAL_STEP_LADDER_MILES[idx] * BANALService.METER_PER_MILE
            }
        }
        val matched = ladderMeters.firstOrNull { candidate ->
            candidate >= baseStep && (candidate / visibleDist) * plotWidthPx >= minTickPitchPx
        }
        return matched ?: ladderMeters.last().coerceAtLeast(baseStep)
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
            visibleTimeSec > TIME_TIER_4H_SEC -> TIME_STEP_1H_SEC
            visibleTimeSec > TIME_TIER_2H_SEC -> TIME_STEP_30M_SEC
            visibleTimeSec > TIME_TIER_1H_SEC -> TIME_STEP_15M_SEC
            visibleTimeSec > TIME_TIER_30M_SEC -> TIME_STEP_5M_SEC
            visibleTimeSec > TIME_TIER_10M_SEC -> TIME_STEP_2M_SEC
            visibleTimeSec > TIME_TIER_4M_SEC -> TIME_STEP_1M_SEC
            else -> TIME_STEP_30S_SEC
        }
    }

    /**
     * Formats elapsed seconds into an adaptive readable time label (m:ss or h:mm:ss).
     * (REQ-UI-201 / ATT-1391)
     */
    fun formatTimeTick(seconds: Long): String {
        val s = seconds.coerceAtLeast(0L)
        val hours = s / SECONDS_PER_HOUR
        val minutes = (s % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
        val secs = s % SECONDS_PER_MINUTE
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, secs)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, secs)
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
                val maxAllowedTop = (fixedHeightDp - bottomPaddingDp - minChartHeightDp)
                    .coerceAtLeast(FIXED_HEIGHT_MIN_TOP_PADDING_DP)
                requiredClearanceDp.coerceIn(FIXED_HEIGHT_MIN_TOP_PADDING_DP, maxAllowedTop)
            } else {
                FIXED_HEIGHT_MIN_TOP_PADDING_DP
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
     */
    fun calculateClampedPillLeft(
        summitXPx: Float,
        pillWidthPx: Float,
        canvasWidthPx: Float,
        safetyMarginPx: Float = 2f
    ): Float {
        val maxLeft = (canvasWidthPx - pillWidthPx - safetyMarginPx).coerceAtLeast(safetyMarginPx)
        return (summitXPx - pillWidthPx / HALF_DIVISOR).coerceIn(safetyMarginPx, maxLeft)
    }
}
