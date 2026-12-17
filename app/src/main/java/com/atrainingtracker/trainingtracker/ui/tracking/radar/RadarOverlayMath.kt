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

package com.atrainingtracker.trainingtracker.ui.tracking.radar

import androidx.compose.ui.graphics.Color
import com.atrainingtracker.banalservice.devices.radar.LaneState
import com.atrainingtracker.banalservice.devices.radar.RadarAudioSnoozeMode
import com.atrainingtracker.banalservice.devices.radar.RadarAudioSnoozeState
import com.atrainingtracker.banalservice.devices.radar.RadarConnectionState
import com.atrainingtracker.banalservice.devices.radar.RadarSnoozeController
import com.atrainingtracker.banalservice.devices.radar.RadarSource
import com.atrainingtracker.banalservice.devices.radar.RadarState
import com.atrainingtracker.banalservice.devices.radar.RadarTarget
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.banalservice.devices.radar.VehicleSizeCategory
import com.atrainingtracker.trainingtracker.settings.RadarEdgeSide
import com.atrainingtracker.trainingtracker.settings.RadarTrafficOrientation
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure helper and kinematics functions for cycling radar edge overlay (`REQ-TRK-062`, `REQ-TRK-089`,
 * `REQ-TRK-098`, `ATT-10550`, `ATT-10607`).
 */
object RadarOverlayMath {
    const val MAX_RADAR_RANGE_METERS = 140.0f
    const val MAX_RADAR_RANGE_V2_METERS = 175.0f
    const val RADAR_LOG_RANGE_SCALE_METERS = 25.0f
    const val THREAT_ESCALATE_CONSECUTIVE_FRAMES = 3
    const val THREAT_DEESCALATE_CONSECUTIVE_FRAMES = 4
    const val SMART_OVERLAY_ENTRY_VISIBLE_FRACTION = 0.22f
    const val SMART_OVERLAY_TOP_ANCHOR_OVERHANG_FRACTION = 0.0f
    const val SMART_OVERLAY_PASS_OUT_THRESHOLD_METERS = 18.0f
    const val SMART_OVERLAY_PASS_OUT_EXIT_DURATION_MS = 250
    const val SMART_OVERLAY_MIN_SILHOUETTE_SCALE = 0.30f
    const val SMART_OVERLAY_MAX_SILHOUETTE_SCALE = 1.10f
    const val SMART_OVERLAY_MIN_BADGE_SCALE = 0.72f
    const val SMART_OVERLAY_MAX_BADGE_SCALE = 1.00f
    const val SMART_OVERLAY_MIN_COMPACT_BADGE_SCALE = 0.72f
    const val SMART_OVERLAY_MAX_COMPACT_BADGE_SCALE = 1.05f
    const val SMART_OVERLAY_1D_EDGE_INSET_DP = 4.0f
    const val SMART_OVERLAY_MAX_PERSPECTIVE_OVERHANG_FRACTION = 0.12f
    const val HORIZONTAL_ANIMATION_DURATION_MS = 180

    private const val LATERAL_CLAMP_METERS = 3.0f
    private const val COMPACT_PASSING_LANE_DP = -4.0f
    private const val COMPACT_CHANGING_LANE_DP = -2.0f
    private const val FULL_SCREEN_OFFSET_SPAN = 0.40f
    private const val FULL_SCREEN_RIDER_LANE_FRACTION = 0.70f
    private const val FULL_SCREEN_CHANGING_LANE_FRACTION = 0.50f
    private const val FULL_SCREEN_PASSING_LANE_FRACTION = 0.30f
    private const val HALF_FACTOR = 0.5f
    private const val SECONDS_PER_MINUTE = 60
    private const val SECONDS_CEIL_OFFSET = 59

    /**
     * Per-target display hysteresis state preventing frame-to-frame red/orange oscillation (REQ-TRK-089.2).
     */
    data class ThreatHysteresisState(
        val displayed: ThreatLevel,
        val pending: ThreatLevel? = null,
        val pendingCount: Int = 0
    )

    /**
     * Advances display threat hysteresis for a single target (REQ-TRK-089.2, ATT-8958):
     * - Initial detection adopts [incoming] immediately (zero Frame-1 lag).
     * - Escalating [ThreatLevel.APPROACHING] -> [ThreatLevel.FAST_APPROACHING] requires
     *   [THREAT_ESCALATE_CONSECUTIVE_FRAMES] consecutive frames.
     * - De-escalating [ThreatLevel.FAST_APPROACHING] -> [ThreatLevel.APPROACHING] requires
     *   [THREAT_DEESCALATE_CONSECUTIVE_FRAMES] consecutive frames.
     */
    fun stepThreatHysteresis(
        previous: ThreatHysteresisState?,
        incoming: ThreatLevel
    ): ThreatHysteresisState = when {
        previous == null || incoming == ThreatLevel.NONE -> ThreatHysteresisState(displayed = incoming)
        incoming == previous.displayed -> previous.copy(pending = null, pendingCount = 0)
        else -> {
            val requiredFrames = if (incoming == ThreatLevel.FAST_APPROACHING) {
                THREAT_ESCALATE_CONSECUTIVE_FRAMES
            } else {
                THREAT_DEESCALATE_CONSECUTIVE_FRAMES
            }
            val nextCount = if (previous.pending == incoming) previous.pendingCount + 1 else 1
            if (nextCount >= requiredFrames) {
                ThreatHysteresisState(displayed = incoming)
            } else {
                previous.copy(pending = incoming, pendingCount = nextCount)
            }
        }
    }

    /**
     * Returns true strictly when [radarState] carries genuine 2D lateral offset / lane-separation data
     * suitable for drawing full-screen lane guides (REQ-TRK-089.1, ATT-8958).
     * Returns false for 1D range-only V1 BLE/simulator streams and ANT+ frames without lateral separation.
     */
    fun hasFullScreen2DLateralData(radarState: RadarState): Boolean {
        if (radarState.source == RadarSource.ANT_PLUS) {
            return radarState.targets.any {
                val lat = it.lateralOffsetMeters
                (lat != null && lat.isFinite() && lat != 0.0f) ||
                    it.laneState == LaneState.PASSING_LANE ||
                    it.laneState == LaneState.CHANGING_LANE
            }
        }
        return radarState.targets.any {
            it.lateralOffsetMeters?.isFinite() == true || it.laneState != LaneState.UNKNOWN
        }
    }

    /**
     * Resolves dynamic maximum rail range in meters: 175m for V2 radar or distant targets, 140m otherwise.
     */
    fun resolveRailMaxRange(radarState: RadarState): Float {
        val hasDistantOrV2 = radarState.targets.any {
            (it.rangeMeters.isFinite() && it.rangeMeters > MAX_RADAR_RANGE_METERS) ||
                it.vehicleSizeCategory != VehicleSizeCategory.UNKNOWN_OR_LIGHT ||
                it.lateralOffsetMeters?.isFinite() == true
        }
        return if (hasDistantOrV2) MAX_RADAR_RANGE_V2_METERS else MAX_RADAR_RANGE_METERS
    }

    /**
     * Resolves the monotonically latched maximum rail range in meters across active threat frames
     * (REQ-TRK-073.1, ATT-8726):
     * - Resets to [MAX_RADAR_RANGE_METERS] (`140.0f`) when disconnected (`connectionState != CONNECTED`)
     *   or when all targets clear (`targets.isEmpty()`).
     * - Expands immediately from `140.0f` to [MAX_RADAR_RANGE_V2_METERS] (`175.0f`) when any target
     *   exceeds `140.0f` or carries V2 telemetry.
     * - Holds `175.0f` across subsequent active threat frames so V1/ANT+ targets crossing `<= 140.0m`
     *   never jump backward toward the bottom of the rail.
     */
    fun resolveLatchedRailMaxRange(
        previousMaxRangeMeters: Float,
        radarState: RadarState
    ): Float {
        if (radarState.connectionState != RadarConnectionState.CONNECTED || radarState.targets.isEmpty()) {
            return MAX_RADAR_RANGE_METERS
        }
        val instantMaxRange = resolveRailMaxRange(radarState)
        return if (previousMaxRangeMeters.isFinite() && previousMaxRangeMeters > MAX_RADAR_RANGE_METERS) {
            MAX_RADAR_RANGE_V2_METERS
        } else {
            instantMaxRange
        }
    }

    /**
     * Normalizes a target distance (`0..maxRange`) to a vertical coordinate fraction (`0.0..1.0`)
     * using a strictly distance-monotonic logarithmic curve (`ATT-10550`, `REQ-TRK-062.1.1`):
     * `f(d) = ln(1 + d / d0) / ln(1 + maxRange / d0)` with `d0 = 25 m`.
     *
     * Approaching vehicles enter at `1.0` (bottom of rail, max range) and travel upward toward
     * `0.0` (top of rail, `0 m`), expanding close-range visual resolution (`20 m / 175 m ~= 0.28`)
     * with near-identical V1 (`140 m`) and V2 (`175 m`) close-range fractions (`<= 0.04` delta).
     */
    fun normalizeRadarRange(rangeMeters: Float, maxRangeMeters: Float = MAX_RADAR_RANGE_METERS): Float {
        val result = if (!rangeMeters.isFinite() || !maxRangeMeters.isFinite() || maxRangeMeters <= 0f) {
            0.0f
        } else {
            val clampedRange = rangeMeters.coerceIn(0.0f, maxRangeMeters)
            val scale = RADAR_LOG_RANGE_SCALE_METERS.toDouble()
            val denominator = ln(1.0 + maxRangeMeters.toDouble() / scale)
            if (!denominator.isFinite() || denominator <= 0.0) {
                0.0f
            } else {
                val fraction = ln(1.0 + clampedRange.toDouble() / scale) / denominator
                if (fraction.isFinite()) fraction.toFloat().coerceIn(0.0f, 1.0f) else 0.0f
            }
        }
        return result
    }

    /**
     * Computes the normalized local magnification factor `u(d) in [0.0f, 1.0f]` proportional to
     * the derivative `df/dd ∝ d0 / (d0 + d)` of the logarithmic distance curve (`ATT-10607`,
     * `REQ-TRK-062.1.1`):
     * - `raw(d) = d0 / (d0 + d)` with `d0 = RADAR_LOG_RANGE_SCALE_METERS = 25.0f`
     * - `u(d) = (raw(d) - raw(maxRangeMeters)) / (1.0 - raw(maxRangeMeters))`
     *
     * Yields `0.0f` at `d >= maxRangeMeters`, `1.0f` at `d <= 0 m`, strictly monotonically
     * decreasing with distance, and safe (`1.0f` fail-safe closest) for non-finite or
     * degenerate `maxRangeMeters <= 0` inputs.
     */
    fun calculateLogMagnificationFactor(
        rangeMeters: Float,
        maxRangeMeters: Float = MAX_RADAR_RANGE_METERS
    ): Float = if (!rangeMeters.isFinite() || !maxRangeMeters.isFinite() || maxRangeMeters <= 0f) {
        1.0f
    } else {
        val d0 = RADAR_LOG_RANGE_SCALE_METERS.toDouble()
        val clampedRange = rangeMeters.coerceIn(0.0f, maxRangeMeters).toDouble()
        val raw = d0 / (d0 + clampedRange)
        val rawMax = d0 / (d0 + maxRangeMeters.toDouble())
        val span = 1.0 - rawMax
        if (!span.isFinite() || span <= 0.0) {
            1.0f
        } else {
            val u = (raw - rawMax) / span
            if (u.isFinite()) u.toFloat().coerceIn(0.0f, 1.0f) else 1.0f
        }
    }

    /**
     * Evaluates the exact same derivative-proportional magnification factor `u` directly from an
     * animated logarithmic vertical fraction `f in [0.0f, 1.0f]` (`ATT-10607`):
     * because `f = ln(1 + d / d0) / ln(1 + maxRange / d0)`, `raw(d) = (1 + maxRange / d0)^(-f)`.
     */
    internal fun calculateLogMagnificationFromNormalizedFraction(
        normalizedFraction: Float,
        maxRangeMeters: Float = MAX_RADAR_RANGE_METERS
    ): Float = if (!maxRangeMeters.isFinite() || maxRangeMeters <= 0f) {
        1.0f
    } else {
        val f = if (normalizedFraction.isFinite()) normalizedFraction.coerceIn(0.0f, 1.0f).toDouble() else 0.0
        val base = 1.0 + maxRangeMeters.toDouble() / RADAR_LOG_RANGE_SCALE_METERS.toDouble()
        val raw = base.pow(-f)
        val rawMax = 1.0 / base
        val span = 1.0 - rawMax
        if (!span.isFinite() || span <= 0.0) {
            1.0f
        } else {
            val u = (raw - rawMax) / span
            if (u.isFinite()) u.toFloat().coerceIn(0.0f, 1.0f) else 1.0f
        }
    }

    /**
     * Computes top-down vehicle silhouette scale (`0.30x` at `maxRangeMeters` -> `1.10x` at `0 m`)
     * proportional to the log distance curve's local magnification (`ATT-10607`, `REQ-TRK-098.2`).
     */
    fun calculateTopDownSilhouetteScale(
        rangeMeters: Float,
        maxRangeMeters: Float = MAX_RADAR_RANGE_METERS
    ): Float = scaleFromMagnification(
        magnification = calculateLogMagnificationFactor(rangeMeters, maxRangeMeters),
        minScale = SMART_OVERLAY_MIN_SILHOUETTE_SCALE,
        maxScale = SMART_OVERLAY_MAX_SILHOUETTE_SCALE
    )

    /**
     * Computes decoupled top-down distance badge scale (`0.72x` at `maxRangeMeters` -> `1.00x`
     * at `0 m`) so distance readouts remain legible at all ranges (`ATT-10607`, `REQ-TRK-098.2`).
     */
    fun calculateTopDownBadgeScale(
        rangeMeters: Float,
        maxRangeMeters: Float = MAX_RADAR_RANGE_METERS
    ): Float = scaleFromMagnification(
        magnification = calculateLogMagnificationFactor(rangeMeters, maxRangeMeters),
        minScale = SMART_OVERLAY_MIN_BADGE_SCALE,
        maxScale = SMART_OVERLAY_MAX_BADGE_SCALE
    )

    /**
     * Computes `COMPACT_BADGE` (pill-only) perspective scale (`0.72x` at `maxRangeMeters` ->
     * `1.05x` at `0 m`) proportional to `u(d)` (`ATT-10607`, `REQ-TRK-089.1`).
     */
    fun calculateCompactBadgeScale(
        rangeMeters: Float,
        maxRangeMeters: Float = MAX_RADAR_RANGE_METERS
    ): Float = scaleFromMagnification(
        magnification = calculateLogMagnificationFactor(rangeMeters, maxRangeMeters),
        minScale = SMART_OVERLAY_MIN_COMPACT_BADGE_SCALE,
        maxScale = SMART_OVERLAY_MAX_COMPACT_BADGE_SCALE
    )

    /**
     * Smoothly interpolates [startScale] toward [targetScale] during a close-range (`<= 18 m`)
     * pass-out exit glide (`exitProgress in 0f..1f`, `ATT-10607`).
     */
    fun calculatePassOutScale(
        startScale: Float,
        targetScale: Float,
        exitProgress: Float
    ): Float {
        val safeStart = if (startScale.isFinite()) startScale else targetScale
        val safeTarget = if (targetScale.isFinite()) targetScale else 1.0f
        val clampedProgress = if (exitProgress.isFinite()) exitProgress.coerceIn(0.0f, 1.0f) else 1.0f
        return safeStart + clampedProgress * (safeTarget - safeStart)
    }

    private fun scaleFromMagnification(
        magnification: Float,
        minScale: Float,
        maxScale: Float
    ): Float {
        val clampedU = if (magnification.isFinite()) magnification.coerceIn(0.0f, 1.0f) else 1.0f
        return minScale + clampedU * (maxScale - minScale)
    }

    /**
     * Returns true strictly when a disappearing tracked target closed to `<= 18 m` (passed the rider)
     * and qualifies for a smooth top-edge pass-out exit glide (`ATT-10550`).
     */
    fun shouldTriggerPassOutExit(lastRangeMeters: Float): Boolean =
        lastRangeMeters.isFinite() && lastRangeMeters <= SMART_OVERLAY_PASS_OUT_THRESHOLD_METERS

    /**
     * Translates target lateral deviation into horizontal dp displacement across [-maxOffsetDp, +maxOffsetDp].
     * Respects [RadarTrafficOrientation] (RHT vs LHT).
     */
    fun calculateHorizontalOffsetDp(
        target: RadarTarget,
        trafficOrientation: RadarTrafficOrientation = RadarTrafficOrientation.RIGHT_HAND,
        maxOffsetDp: Float = 6.0f
    ): Float {
        if (!maxOffsetDp.isFinite()) return 0.0f
        val rawOffset = target.lateralOffsetMeters
        val offsetDp = if (rawOffset != null && rawOffset.isFinite()) {
            val clampedM = rawOffset.coerceIn(-LATERAL_CLAMP_METERS, LATERAL_CLAMP_METERS)
            (clampedM / LATERAL_CLAMP_METERS) * maxOffsetDp
        } else {
            when (target.laneState) {
                LaneState.PASSING_LANE -> COMPACT_PASSING_LANE_DP
                LaneState.CHANGING_LANE -> COMPACT_CHANGING_LANE_DP
                LaneState.IN_RIDER_LANE, LaneState.UNKNOWN -> 0.0f
            }
        }

        return if (trafficOrientation == RadarTrafficOrientation.LEFT_HAND) {
            -offsetDp
        } else {
            offsetDp
        }
    }

    /**
     * Translates target lateral deviation and lane state into a horizontal fraction [0.0..1.0] across screen width.
     * Respects [RadarTrafficOrientation] (RHT vs LHT) and provides safe margins [0.15f, 0.85f] (REQ-TRK-062.1a).
     */
    fun calculateFullScreenHorizontalFraction(
        target: RadarTarget,
        trafficOrientation: RadarTrafficOrientation = RadarTrafficOrientation.RIGHT_HAND
    ): Float {
        val rawOffset = target.lateralOffsetMeters
        val rhtFraction = if (rawOffset != null && rawOffset.isFinite()) {
            val offsetDelta = (rawOffset / LATERAL_CLAMP_METERS) * FULL_SCREEN_OFFSET_SPAN
            (FULL_SCREEN_RIDER_LANE_FRACTION + offsetDelta).coerceIn(
                RADAR_HORIZONTAL_MIN_FRACTION,
                RADAR_HORIZONTAL_MAX_FRACTION
            )
        } else {
            when (target.laneState) {
                LaneState.IN_RIDER_LANE, LaneState.UNKNOWN -> FULL_SCREEN_RIDER_LANE_FRACTION
                LaneState.CHANGING_LANE -> FULL_SCREEN_CHANGING_LANE_FRACTION
                LaneState.PASSING_LANE -> FULL_SCREEN_PASSING_LANE_FRACTION
            }
        }

        return if (trafficOrientation == RadarTrafficOrientation.LEFT_HAND) {
            (1.0f - rhtFraction).coerceIn(RADAR_HORIZONTAL_MIN_FRACTION, RADAR_HORIZONTAL_MAX_FRACTION)
        } else {
            rhtFraction
        }
    }

    /**
     * Computes horizontal pixel offset for a Smart Overlay vehicle marker (REQ-TRK-089.1, ATT-9815):
     * - When [has2DLateralData] is true (BLE V2 2D stream), positions laterally across the full overlay
     *   width using [calculateFullScreenHorizontalFraction], clamped inside viewport horizontal bounds.
     * - When [has2DLateralData] is false (1D BLE V1 / ANT+ stream), aligns cleanly along the user's
     *   configured [preferredEdgeSide] (`LEFT` or `RIGHT`) with minimal [edgeInsetPx] so center cockpit
     *   telemetry tiles remain unobstructed.
     */
    fun calculateSmartOverlayHorizontalOffsetPx(
        target: RadarTarget,
        has2DLateralData: Boolean,
        preferredEdgeSide: RadarEdgeSide,
        trafficOrientation: RadarTrafficOrientation,
        usableWidthPx: Float,
        markerWidthPx: Int,
        perspectiveScale: Float = 1.0f,
        edgeInsetPx: Float = 0f
    ): Int {
        val frac = if (has2DLateralData) {
            calculateFullScreenHorizontalFraction(target, trafficOrientation)
        } else {
            RADAR_HORIZONTAL_CENTER_FRACTION
        }
        return calculateSmartOverlayHorizontalOffsetPx(
            frac, has2DLateralData, preferredEdgeSide, usableWidthPx, markerWidthPx, perspectiveScale, edgeInsetPx
        )
    }

    /** Computes Smart Overlay X offset from a pre-animated horizontal fraction (`REQ-TRK-105.4`). */
    fun calculateSmartOverlayHorizontalOffsetPx(
        horizontalFraction: Float,
        has2DLateralData: Boolean,
        preferredEdgeSide: RadarEdgeSide,
        usableWidthPx: Float,
        markerWidthPx: Int,
        perspectiveScale: Float = 1.0f,
        edgeInsetPx: Float = 0f
    ): Int {
        if (!usableWidthPx.isFinite()) return 0
        val safeScale = if (perspectiveScale.isFinite()) perspectiveScale else 1.0f
        val safeEdgeInset = if (edgeInsetPx.isFinite()) edgeInsetPx else 0f
        val scaleOverhangX = (safeScale - 1f).coerceAtLeast(0f) * markerWidthPx * HALF_FACTOR
        val minX = ceil(scaleOverhangX).toInt()
        val maxX = floor(usableWidthPx - markerWidthPx - scaleOverhangX).toInt().coerceAtLeast(minX)
        val rawX = if (has2DLateralData) {
            clampRadarHorizontalFraction(horizontalFraction) * usableWidthPx - markerWidthPx * HALF_FACTOR
        } else if (preferredEdgeSide == RadarEdgeSide.LEFT) {
            minX + safeEdgeInset
        } else {
            maxX - safeEdgeInset
        }
        return if (rawX.isFinite()) rawX.roundToInt().coerceIn(minX, maxX) else minX
    }

    /**
     * Computes vertical pixel offset for a Smart Overlay vehicle marker across the full edge-to-edge
     * height of the overlay (`REQ-TRK-089.1`, `ATT-9815`, `ATT-10550`):
     * - At [normalizedFraction] = `1.0f` (max range), the marker emerges from the very bottom edge with
     *   [SMART_OVERLAY_ENTRY_VISIBLE_FRACTION] (~22% front tip) visible while its rear is clipped
     *   cleanly below the container bottom boundary.
     * - At [normalizedFraction] = `0.0f` (`0 m`), the vehicle's front bumper anchors at the very top
     *   edge (`y = 0`, slight perspective overhang `<= 15%`), ensuring close vehicles (`20 m`) sit
     *   completely inside the viewport with generous top margin.
     */
    fun calculateSmartOverlayVerticalOffsetPx(
        normalizedFraction: Float,
        usableHeightPx: Float,
        markerHeightPx: Int
    ): Int {
        if (!usableHeightPx.isFinite()) return 0
        val clampedFraction = if (normalizedFraction.isFinite()) normalizedFraction.coerceIn(0.0f, 1.0f) else 0.0f
        val topAnchorY = -markerHeightPx * SMART_OVERLAY_TOP_ANCHOR_OVERHANG_FRACTION
        val bottomEntryY = usableHeightPx - markerHeightPx * SMART_OVERLAY_ENTRY_VISIBLE_FRACTION
        val travelSpanPx = (bottomEntryY - topAnchorY).coerceAtLeast(0f)
        val rawY = topAnchorY + clampedFraction * travelSpanPx
        return if (rawY.isFinite()) rawY.roundToInt() else 0
    }

    /**
     * Interpolates vertical pixel offset during a `~250 ms` ghost pass-out exit glide (`ATT-10550`),
     * moving smoothly from [startOffsetPx] (`exitProgress = 0f`) to completely off the top screen
     * edge (`y <= -markerHeightPx`, `exitProgress = 1f`).
     */
    fun calculateSmartOverlayPassOutExitVerticalOffsetPx(
        startOffsetPx: Int,
        exitProgress: Float,
        markerHeightPx: Int
    ): Int {
        val clampedProgress = if (exitProgress.isFinite()) exitProgress.coerceIn(0.0f, 1.0f) else 1.0f
        val maxScaleOverhangY = ceil(markerHeightPx * SMART_OVERLAY_MAX_PERSPECTIVE_OVERHANG_FRACTION)
        val topExitY = -(markerHeightPx + maxScaleOverhangY)
        val rawY = startOffsetPx + clampedProgress * (topExitY - startOffsetPx)
        return if (rawY.isFinite()) rawY.roundToInt() else topExitY.roundToInt()
    }

    internal fun resolveSmartOverlayYOffsetPx(
        animatedFraction: Float,
        normalizedY: Float,
        exitProgress: Float?,
        usableHeightPx: Float,
        markerHeightPx: Int
    ): Int {
        val baseFraction = if (exitProgress != null) normalizedY else animatedFraction
        val baseY = calculateSmartOverlayVerticalOffsetPx(baseFraction, usableHeightPx, markerHeightPx)
        return if (exitProgress != null) {
            calculateSmartOverlayPassOutExitVerticalOffsetPx(baseY, exitProgress, markerHeightPx)
        } else {
            baseY
        }
    }

    internal fun resolveTopDownSilhouetteScale(
        animatedFraction: Float,
        normalizedY: Float,
        maxRangeMeters: Float,
        exitProgress: Float?
    ): Float = resolveCurveScale(
        animatedFraction = animatedFraction,
        normalizedY = normalizedY,
        maxRangeMeters = maxRangeMeters,
        exitProgress = exitProgress,
        minScale = SMART_OVERLAY_MIN_SILHOUETTE_SCALE,
        maxScale = SMART_OVERLAY_MAX_SILHOUETTE_SCALE
    )

    internal fun resolveTopDownBadgeScale(
        animatedFraction: Float,
        normalizedY: Float,
        maxRangeMeters: Float,
        exitProgress: Float?
    ): Float = resolveCurveScale(
        animatedFraction = animatedFraction,
        normalizedY = normalizedY,
        maxRangeMeters = maxRangeMeters,
        exitProgress = exitProgress,
        minScale = SMART_OVERLAY_MIN_BADGE_SCALE,
        maxScale = SMART_OVERLAY_MAX_BADGE_SCALE
    )

    internal fun resolveCompactBadgeScale(
        animatedFraction: Float,
        normalizedY: Float,
        maxRangeMeters: Float,
        exitProgress: Float?
    ): Float = resolveCurveScale(
        animatedFraction = animatedFraction,
        normalizedY = normalizedY,
        maxRangeMeters = maxRangeMeters,
        exitProgress = exitProgress,
        minScale = SMART_OVERLAY_MIN_COMPACT_BADGE_SCALE,
        maxScale = SMART_OVERLAY_MAX_COMPACT_BADGE_SCALE
    )

    private fun resolveCurveScale(
        animatedFraction: Float,
        normalizedY: Float,
        maxRangeMeters: Float,
        exitProgress: Float?,
        minScale: Float,
        maxScale: Float
    ): Float {
        val fraction = if (exitProgress != null) normalizedY else animatedFraction
        val baseScale = scaleFromMagnification(
            magnification = calculateLogMagnificationFromNormalizedFraction(fraction, maxRangeMeters),
            minScale = minScale,
            maxScale = maxScale
        )
        return if (exitProgress != null) {
            calculatePassOutScale(baseScale, maxScale, exitProgress)
        } else {
            baseScale
        }
    }

    /**
     * Resolves the authoritative threat color token for a given [ThreatLevel] (REQ-TRK-062.2).
     */
    fun resolveThreatColor(threatLevel: ThreatLevel): Color {
        return TTColor.getRadarThreatColor(threatLevel)
    }

    /**
     * Formats compact status badge pill text during audio snooze / suppression (REQ-TRK-064.2,
     * REQ-CON-056.3) using monotonic [RadarAudioSnoozeState.snoozeUntilElapsedRealtimeMs].
     */
    @JvmOverloads
    fun formatSnoozeBadgeText(
        snoozeState: RadarAudioSnoozeState,
        nowElapsedRealtimeMs: Long = RadarSnoozeController.DEFAULT_TIME_PROVIDER()
    ): String? {
        if (!snoozeState.isSnoozed) return null
        val secs = snoozeState.remainingSecondsAt(nowElapsedRealtimeMs)
        return when {
            secs != null -> {
                val mins = (secs + SECONDS_CEIL_OFFSET) / SECONDS_PER_MINUTE
                "${mins}m"
            }
            snoozeState.mode == RadarAudioSnoozeMode.FAST_ONLY -> "!"
            snoozeState.isPelotonSyncActive -> "P"
            snoozeState.isUrbanMuteActive -> "U"
            else -> "M"
        }
    }

    /**
     * Resolves composite threat accessibility description string (REQ-TRK-064.2).
     */
    fun buildThreatDescription(
        count: Int,
        isFastApproaching: Boolean,
        snoozeSuffix: String? = null,
        formatBase: String? = null
    ): String {
        val base = if (formatBase != null) {
            String.format(formatBase, count)
        } else if (isFastApproaching) {
            "$count threats (high speed)"
        } else {
            "$count threats"
        }
        return if (snoozeSuffix != null) "$base, $snoozeSuffix" else base
    }
}
