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
import com.atrainingtracker.banalservice.devices.radar.RiderTurnSnapshot
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.banalservice.devices.radar.VehicleSizeCategory
import com.atrainingtracker.trainingtracker.settings.RadarEdgeSide
import com.atrainingtracker.trainingtracker.settings.RadarTrafficOrientation
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Smart Overlay departure animation mode for disappearing radar targets (`REQ-TRK-105.4`, `ATT-10652`).
 */
enum class RadarExitStyle {
    /** Remove immediately with no departure animation (e.g., distant straight-road departure). */
    NONE,
    /** Authentic close-range overtake: glide smoothly upward past the top screen edge. */
    PASS_OUT_TOP,
    /** Off-axis / sharp-turn exit: swipe horizontally outward while fading out at fixed Y/scale. */
    LATERAL_FADE_OUT
}

/**
 * Pure exit-animation classification and lateral-exit kinematics for Smart Overlay radar markers
 * (`REQ-TRK-105.4`, `ATT-10652`, `ATT-10851`).
 */
object RadarOverlayExitMath {
    const val PASS_OUT_MAX_LATERAL_METERS = 4.2f
    const val PASS_OUT_CLOSE_PROXIMITY_RANGE_METERS = 4.0f
    const val PASS_OUT_MIN_APPROACH_SPEED_MPS = 1.0f
    const val PASS_OUT_MAX_AZIMUTH_DEGREES = 45.0f
    const val SHARP_TURN_TRUE_PROXIMITY_METERS = 5.0f
    val SHARP_TURN_MIN_HEADING_DELTA_RAD: Double = Math.toRadians(30.0)
    const val SHARP_TURN_MIN_YAW_RATE_RADPS = 0.30
    const val LATERAL_EXIT_MIN_LATERAL_METERS = 2.0f
    const val LATERAL_EXIT_SWIPE_WIDTH_FACTOR = 1.6f

    /**
     * Returns true when [turnSnapshot] indicates an active sharp rider turn (`>= 30 deg` heading
     * delta or `>= 0.30 rad/s` sustained yaw rate, `REQ-TRK-105.4`, `ATT-10652`).
     */
    fun isSharpRiderTurn(turnSnapshot: RiderTurnSnapshot): Boolean {
        val deltaTurn = turnSnapshot.absHeadingDeltaRad.isFinite() &&
            turnSnapshot.absHeadingDeltaRad >= SHARP_TURN_MIN_HEADING_DELTA_RAD
        val yawTurn = turnSnapshot.absSustainedYawRateRadPs.isFinite() &&
            turnSnapshot.absSustainedYawRateRadPs >= SHARP_TURN_MIN_YAW_RATE_RADPS
        return deltaTurn || yawTurn
    }

    /**
     * Classifies Smart Overlay exit animation for a disappearing [target] (`REQ-TRK-105.4`,
     * `ATT-10652`, `ATT-10851`).
     *
     * Top-of-screen pass-out (`PASS_OUT_TOP`) requires a corridor-aligned, non-turn departure that
     * is either within immediate close-pass proximity (`<= 4.0 m`, preserving `0 m/s` and 1D BLE
     * V1/ANT+ final frames) or within `(4.0 m, 18.0 m]` with active finite closing speed
     * (`>= 1.0 m/s`). Non-closing pacing targets disappearing in `(4.0 m, 18.0 m]` return `NONE`.
     */
    fun resolveSmartOverlayExitStyle(
        target: RadarTarget,
        isSharpRiderTurn: Boolean = false
    ): RadarExitStyle {
        val rangeM = target.rangeMeters
        if (!rangeM.isFinite()) return RadarExitStyle.NONE
        val latM = target.lateralOffsetMeters?.takeIf { it.isFinite() }
        val absLat = if (latM != null) abs(latM) else 0.0f
        val safeRange = rangeM.coerceAtLeast(0.0f)
        val euclidM = if (latM != null) hypot(safeRange.toDouble(), absLat.toDouble()).toFloat() else safeRange
        val isOffAxis = latM != null && isWideOffAxisDeparture(safeRange, absLat)
        val isTurnNonProximal = isSharpRiderTurn && euclidM > SHARP_TURN_TRUE_PROXIMITY_METERS
        return when {
            isOffAxis -> RadarExitStyle.LATERAL_FADE_OUT
            isTurnNonProximal -> resolveTurnDepartureStyle(latM != null, absLat)
            qualifiesForTopPassOut(safeRange, target.approachSpeedMps) -> RadarExitStyle.PASS_OUT_TOP
            else -> RadarExitStyle.NONE
        }
    }

    private fun qualifiesForTopPassOut(safeRangeMeters: Float, approachSpeedMps: Float): Boolean =
        RadarOverlayMath.shouldTriggerPassOutExit(safeRangeMeters) && (
            safeRangeMeters <= PASS_OUT_CLOSE_PROXIMITY_RANGE_METERS ||
                (approachSpeedMps.isFinite() && approachSpeedMps >= PASS_OUT_MIN_APPROACH_SPEED_MPS)
            )

    private fun isWideOffAxisDeparture(safeRange: Float, absLat: Float): Boolean {
        if (absLat > PASS_OUT_MAX_LATERAL_METERS) return true
        val absAzimuthDeg = Math.toDegrees(atan2(absLat.toDouble(), safeRange.toDouble())).toFloat()
        return safeRange > PASS_OUT_CLOSE_PROXIMITY_RANGE_METERS &&
            absAzimuthDeg >= PASS_OUT_MAX_AZIMUTH_DEGREES
    }

    private fun resolveTurnDepartureStyle(hasLateral: Boolean, absLat: Float): RadarExitStyle =
        if (hasLateral && absLat >= LATERAL_EXIT_MIN_LATERAL_METERS) {
            RadarExitStyle.LATERAL_FADE_OUT
        } else {
            RadarExitStyle.NONE
        }

    /**
     * Computes horizontal swipe pixel offset during a [RadarExitStyle.LATERAL_FADE_OUT] departure
     * (`REQ-TRK-105.4`, `ATT-10652`), sliding smoothly outward while respecting [trafficOrientation].
     */
    fun calculateSmartOverlayLateralExitHorizontalOffsetPx(
        startOffsetPx: Int,
        exitProgress: Float,
        lateralOffsetMeters: Float?,
        trafficOrientation: RadarTrafficOrientation,
        markerWidthPx: Int
    ): Int {
        val clampedProgress = if (exitProgress.isFinite()) exitProgress.coerceIn(0.0f, 1.0f) else 1.0f
        val rawDir = if (lateralOffsetMeters != null && lateralOffsetMeters.isFinite() && lateralOffsetMeters < 0.0f) {
            -1.0f
        } else {
            1.0f
        }
        val screenDir = if (trafficOrientation == RadarTrafficOrientation.LEFT_HAND) -rawDir else rawDir
        val travelPx = markerWidthPx.coerceAtLeast(1) * LATERAL_EXIT_SWIPE_WIDTH_FACTOR
        val rawX = startOffsetPx + clampedProgress * screenDir * travelPx
        return if (rawX.isFinite()) rawX.roundToInt() else startOffsetPx
    }

    /**
     * Computes draw-phase opacity for departing Smart Overlay markers (`REQ-TRK-105.4`, `ATT-10652`).
     */
    fun calculateSmartOverlayExitAlpha(
        exitStyle: RadarExitStyle,
        exitProgress: Float?
    ): Float = if (exitStyle == RadarExitStyle.LATERAL_FADE_OUT && exitProgress != null) {
        val clampedProgress = if (exitProgress.isFinite()) exitProgress.coerceIn(0.0f, 1.0f) else 1.0f
        (1.0f - clampedProgress).coerceIn(0.0f, 1.0f)
    } else {
        1.0f
    }
}

/**
 * Pure helper and kinematics functions for cycling radar edge overlay (`REQ-TRK-062`, `REQ-TRK-089`,
 * `REQ-TRK-098`, `REQ-TRK-108`, `ATT-10550`, `ATT-10607`, `ATT-10649`, `ATT-10631`).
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
    const val SMART_OVERLAY_MIN_SILHOUETTE_SCALE = 0.45f
    const val SMART_OVERLAY_MAX_SILHOUETTE_SCALE = 1.30f
    const val COMPACT_STRIP_MIN_MARKER_SCALE = 0.50f
    const val COMPACT_STRIP_MAX_MARKER_SCALE = 1.20f
    const val COMPACT_STRIP_RAIL_HORIZONTAL_INSET_DP = 2.0f
    const val COMPACT_STRIP_TRACK_WIDTH_1D_DP = 22.0f
    const val COMPACT_STRIP_TRACK_WIDTH_2D_DP = 28.0f
    const val SMART_OVERLAY_1D_EDGE_INSET_DP = 4.0f
    const val SMART_OVERLAY_MAX_PERSPECTIVE_OVERHANG_FRACTION = 0.32f
    const val HORIZONTAL_ANIMATION_DURATION_MS = 380
    const val FAR_RANGE_LATERAL_ATTEN_START_METERS = 50.0f
    const val FAR_RANGE_LATERAL_ATTEN_END_METERS = 120.0f
    const val FAR_RANGE_LATERAL_MIN_GAIN = 0.55f
    const val FALLBACK_VERTICAL_TWEEN_DURATION_MS = 150
    const val COAST_MAX_HORIZON_MS = 450L
    const val COAST_MAX_HORIZON_SEC = 0.45f
    const val COAST_CATCHUP_DURATION_MS = 110L
    const val COAST_RANGE_JUMP_RESET_METERS = 25.0f
    const val COAST_RESIDUAL_EPSILON_METERS = 0.005f

    private const val LATERAL_CLAMP_METERS = 3.0f
    private const val COMPACT_PASSING_LANE_DP = -4.0f
    private const val COMPACT_CHANGING_LANE_DP = -2.0f
    private const val FULL_SCREEN_OFFSET_SPAN = 0.40f
    private const val FULL_SCREEN_RIDER_LANE_FRACTION = 0.70f
    private const val FULL_SCREEN_CHANGING_LANE_FRACTION = 0.50f
    private const val FULL_SCREEN_PASSING_LANE_FRACTION = 0.30f
    private const val HALF_FACTOR = 0.5f
    private const val DOUBLE_FACTOR = 2.0f
    private const val SECONDS_PER_MINUTE = 60
    private const val SECONDS_CEIL_OFFSET = 59
    private const val MS_PER_SECOND_FLOAT = 1000.0f
    private const val MS_PER_SECOND_DOUBLE = 1000.0
    private const val FLOAT_TO_MS_CEIL_EPSILON = 1e-4
    private const val SMOOTHSTEP_QUAD_COEFF = 3.0f
    private const val SMOOTHSTEP_CUBIC_COEFF = 2.0f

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
     * suitable for full-screen 2D lateral vehicle positioning (REQ-TRK-089.1, ATT-8958, ATT-10689).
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
     * Computes top-down vehicle silhouette scale (`0.45x` at `maxRangeMeters` -> `1.30x` at `0 m`)
     * proportional to the log distance curve's local magnification (`ATT-10607`, `ATT-10649`,
     * `REQ-TRK-098.2`).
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
     * Computes Compact Strip rail marker scale (`0.50x` at `maxRangeMeters` -> `1.20x` at `0 m`)
     * reusing the exact logarithmic distance magnification factor [calculateLogMagnificationFactor]
     * shared with Smart Overlay (`ATT-10801`, `REQ-TRK-062.1.1`, `REQ-TRK-062.8`).
     *
     * When [baseWidthDp] is positive and finite, caps the peak scale so the scaled marker width
     * never exceeds the safe inner rail width (`trackWidthDp - 2 * COMPACT_STRIP_RAIL_HORIZONTAL_INSET_DP`),
     * leaving a clean `1.dp` breathing margin inside the `1.dp` rail border while preserving
     * [COMPACT_STRIP_MIN_MARKER_SCALE] as the minimum visible scale at max range.
     */
    fun calculateCompactStripMarkerScale(
        rangeMeters: Float,
        maxRangeMeters: Float = MAX_RADAR_RANGE_METERS,
        baseWidthDp: Float = 0.0f,
        trackWidthDp: Float = COMPACT_STRIP_TRACK_WIDTH_2D_DP
    ): Float = applyCompactStripScaleFit(
        magnification = calculateLogMagnificationFactor(rangeMeters, maxRangeMeters),
        baseWidthDp = baseWidthDp,
        trackWidthDp = trackWidthDp
    )

    /**
     * Clamps a Compact Strip marker's horizontal lateral offset (`dp`) so the scaled marker stays
     * strictly inside the vertical rail's inner borders (`trackWidthDp - 2 * 2.0 dp`, `ATT-10801`,
     * `REQ-TRK-062.9.1`).
     */
    fun clampCompactStripHorizontalOffsetDp(
        requestedOffsetDp: Float,
        scaledMarkerWidthDp: Float,
        trackWidthDp: Float = COMPACT_STRIP_TRACK_WIDTH_2D_DP
    ): Float {
        if (!requestedOffsetDp.isFinite() || !scaledMarkerWidthDp.isFinite() || !trackWidthDp.isFinite()) {
            return 0.0f
        }
        val safeInnerWidthDp = (trackWidthDp - DOUBLE_FACTOR * COMPACT_STRIP_RAIL_HORIZONTAL_INSET_DP)
            .coerceAtLeast(0.0f)
        val maxAbsOffsetDp = ((safeInnerWidthDp - scaledMarkerWidthDp.coerceAtLeast(0.0f)) * HALF_FACTOR)
            .coerceAtLeast(0.0f)
        return requestedOffsetDp.coerceIn(-maxAbsOffsetDp, maxAbsOffsetDp)
    }

    /**
     * Smoothly interpolates [startScale] toward [targetScale] during a close-range (`<= 18 m`)
     * pass-out exit glide (`exitProgress in 0f..1f`, `ATT-10607`, `ATT-10649`).
     */
    fun calculatePassOutScale(
        startScale: Float,
        targetScale: Float,
        exitProgress: Float
    ): Float {
        val safeTarget = if (targetScale.isFinite()) targetScale else 1.0f
        val safeStart = if (startScale.isFinite()) startScale else safeTarget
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
     * Range-only threshold predicate returning true when [lastRangeMeters] is finite and `<= 18 m`
     * (`ATT-10550`). Prefer [shouldTriggerPassOutExit] with [RadarTarget] (or
     * [RadarOverlayExitMath.resolveSmartOverlayExitStyle]) for full off-axis, sharp-turn, and
     * closing-speed pass-out gating (`ATT-10652`, `ATT-10851`).
     */
    fun shouldTriggerPassOutExit(lastRangeMeters: Float): Boolean =
        lastRangeMeters.isFinite() && lastRangeMeters <= SMART_OVERLAY_PASS_OUT_THRESHOLD_METERS

    /**
     * Target-aware overload of [shouldTriggerPassOutExit] guarding top-of-screen pass-out exits
     * against wide-azimuth / large-lateral / sharp-turn departures and non-closing pacing targets
     * disappearing in `(4.0 m, 18.0 m]` (`REQ-TRK-105.4`, `ATT-10652`, `ATT-10851`).
     */
    fun shouldTriggerPassOutExit(
        target: RadarTarget,
        isSharpRiderTurn: Boolean = false
    ): Boolean = RadarOverlayExitMath.resolveSmartOverlayExitStyle(
        target = target,
        isSharpRiderTurn = isSharpRiderTurn
    ) == RadarExitStyle.PASS_OUT_TOP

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
     * Computes far-range horizontal excursion gain (`REQ-TRK-105.4`, `ATT-10715`):
     * returns `1.0f` for `rangeMeters <= 50 m` (or non-finite input), linearly tapering to
     * [FAR_RANGE_LATERAL_MIN_GAIN] (`0.55f`) at `>= 120 m` so distant vehicles stay visually calm
     * near their lane until closing in while preserving true lane side.
     */
    fun calculateFarRangeLateralGain(rangeMeters: Float): Float {
        if (!rangeMeters.isFinite() || rangeMeters <= FAR_RANGE_LATERAL_ATTEN_START_METERS) return 1.0f
        val span = FAR_RANGE_LATERAL_ATTEN_END_METERS - FAR_RANGE_LATERAL_ATTEN_START_METERS
        val t = ((rangeMeters - FAR_RANGE_LATERAL_ATTEN_START_METERS) / span).coerceIn(0.0f, 1.0f)
        return 1.0f - t * (1.0f - FAR_RANGE_LATERAL_MIN_GAIN)
    }

    /**
     * Translates target lateral deviation and lane state into a horizontal fraction [0.0..1.0] across screen width.
     * Respects [RadarTrafficOrientation] (RHT vs LHT), applies [calculateFarRangeLateralGain] strictly beyond `50 m`,
     * and provides safe margins [0.15f, 0.85f] (`REQ-TRK-062.1a`, `REQ-TRK-105.4`).
     */
    fun calculateFullScreenHorizontalFraction(
        target: RadarTarget,
        trafficOrientation: RadarTrafficOrientation = RadarTrafficOrientation.RIGHT_HAND
    ): Float {
        val rawOffset = target.lateralOffsetMeters
        val rhtFraction = if (rawOffset != null && rawOffset.isFinite()) {
            val rangeGain = calculateFarRangeLateralGain(target.rangeMeters)
            val offsetDelta = (rawOffset / LATERAL_CLAMP_METERS) * FULL_SCREEN_OFFSET_SPAN * rangeGain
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

    @Suppress("LongParameterList")
    internal fun resolveSmartOverlayYOffsetPx(
        animatedFraction: Float,
        normalizedY: Float,
        exitProgress: Float?,
        usableHeightPx: Float,
        markerHeightPx: Int,
        exitStyle: RadarExitStyle = RadarExitStyle.PASS_OUT_TOP
    ): Int {
        val baseFraction = if (exitProgress != null) normalizedY else animatedFraction
        val baseY = calculateSmartOverlayVerticalOffsetPx(baseFraction, usableHeightPx, markerHeightPx)
        return if (exitProgress != null && exitStyle == RadarExitStyle.PASS_OUT_TOP) {
            calculateSmartOverlayPassOutExitVerticalOffsetPx(baseY, exitProgress, markerHeightPx)
        } else {
            baseY
        }
    }

    internal fun resolveTopDownSilhouetteScale(
        animatedFraction: Float,
        normalizedY: Float,
        maxRangeMeters: Float,
        exitProgress: Float?,
        exitStyle: RadarExitStyle = RadarExitStyle.PASS_OUT_TOP
    ): Float = resolveCurveScale(
        animatedFraction = animatedFraction,
        normalizedY = normalizedY,
        maxRangeMeters = maxRangeMeters,
        exitProgress = exitProgress,
        exitStyle = exitStyle,
        minScale = SMART_OVERLAY_MIN_SILHOUETTE_SCALE,
        maxScale = SMART_OVERLAY_MAX_SILHOUETTE_SCALE
    )

    @Suppress("LongParameterList")
    private fun resolveCurveScale(
        animatedFraction: Float,
        normalizedY: Float,
        maxRangeMeters: Float,
        exitProgress: Float?,
        exitStyle: RadarExitStyle,
        minScale: Float,
        maxScale: Float
    ): Float {
        val fraction = if (exitProgress != null) normalizedY else animatedFraction
        val baseScale = scaleFromMagnification(
            magnification = calculateLogMagnificationFromNormalizedFraction(fraction, maxRangeMeters),
            minScale = minScale,
            maxScale = maxScale
        )
        return if (exitProgress != null && exitStyle == RadarExitStyle.PASS_OUT_TOP) {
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

    /**
     * Per-target longitudinal coasting trajectory state (`ATT-10631`, `REQ-TRK-108`).
     *
     * Models constant-velocity forward coasting capped at [COAST_MAX_HORIZON_MS] (`450 ms`) and
     * clamped at `>= 0.0 m`, combined with a `C^1` smoothstep catch-up blend over
     * [COAST_CATCHUP_DURATION_MS] (`110 ms`) whenever a fresh measurement differs from the coasted
     * display position.
     */
    data class LongitudinalCoastState(
        val anchorRangeMeters: Float,
        val approachSpeedMps: Float,
        val anchorTimeMs: Long,
        val residualOffsetMeters: Float = 0.0f,
        val blendDurationMs: Long = 0L,
        val usePredictor: Boolean = false
    )

    /** Returns true when [approachSpeedMps] is finite and strictly positive (actively approaching). */
    fun isCoastableApproachSpeed(approachSpeedMps: Float): Boolean =
        approachSpeedMps.isFinite() && approachSpeedMps > 0.0f

    /**
     * Evaluates the predicted longitudinal distance in meters for [state] at monotonic time [nowMs]
     * (`REQ-TRK-108.1`, `REQ-TRK-108.2`):
     * - Coasts forward via `dtSec = ((nowMs - anchorTimeMs) / 1000f).coerceIn(0f, 0.45f)`.
     * - Smoothly decays [LongitudinalCoastState.residualOffsetMeters] over
     *   [LongitudinalCoastState.blendDurationMs] (`~110 ms`) with zero instantaneous jump.
     * - Clamps strictly to `>= 0.0f` and returns `0.0f` fail-safe on non-finite anchors.
     */
    fun evaluateLongitudinalCoastRange(
        state: LongitudinalCoastState,
        nowMs: Long
    ): Float {
        if (!state.anchorRangeMeters.isFinite()) return 0.0f
        val elapsedMs = (nowMs - state.anchorTimeMs).coerceAtLeast(0L)
        val dtSec = (elapsedMs.toFloat() / MS_PER_SECOND_FLOAT).coerceIn(0.0f, COAST_MAX_HORIZON_SEC)
        val safeSpeed = if (isCoastableApproachSpeed(state.approachSpeedMps)) state.approachSpeedMps else 0.0f
        val coasted = (state.anchorRangeMeters - safeSpeed * dtSec).coerceAtLeast(0.0f)
        val combined = coasted + computeDecayedResidualMeters(state, elapsedMs)
        return if (combined.isFinite()) combined.coerceAtLeast(0.0f) else 0.0f
    }

    private fun computeDecayedResidualMeters(
        state: LongitudinalCoastState,
        elapsedMs: Long
    ): Float {
        val hasResidual = state.blendDurationMs > 0L &&
            state.residualOffsetMeters.isFinite() &&
            abs(state.residualOffsetMeters) > COAST_RESIDUAL_EPSILON_METERS
        if (!hasResidual || elapsedMs >= state.blendDurationMs) return 0.0f
        val u = (elapsedMs.toFloat() / state.blendDurationMs.toFloat()).coerceIn(0.0f, 1.0f)
        val smoothStep = u * u * (SMOOTHSTEP_QUAD_COEFF - SMOOTHSTEP_CUBIC_COEFF * u)
        return state.residualOffsetMeters * (1.0f - smoothStep)
    }

    /**
     * Resolves the monotonic deadline (`ms`) until which [state] needs 60 fps frame ticks, or
     * `null` once static / settled (`REQ-TRK-108.3`).
     */
    fun resolveLongitudinalCoastActiveUntilMs(state: LongitudinalCoastState): Long? {
        if (!state.usePredictor || !state.anchorRangeMeters.isFinite()) return null
        val coastDurationMs = if (isCoastableApproachSpeed(state.approachSpeedMps) && state.anchorRangeMeters > 0.0f) {
            val rawMs = state.anchorRangeMeters.toDouble() / state.approachSpeedMps.toDouble() * MS_PER_SECOND_DOUBLE
            val timeToZeroMs = ceil((rawMs - FLOAT_TO_MS_CEIL_EPSILON).coerceAtLeast(0.0)).toLong().coerceAtLeast(1L)
            minOf(COAST_MAX_HORIZON_MS, timeToZeroMs)
        } else {
            0L
        }
        val blendDurationMs = if (hasActiveResidual(state)) state.blendDurationMs else 0L
        val activeSpanMs = maxOf(coastDurationMs, blendDurationMs)
        return if (activeSpanMs <= 0L) null else safeAddClockMs(state.anchorTimeMs, activeSpanMs)
    }

    private fun hasActiveResidual(state: LongitudinalCoastState): Boolean =
        state.blendDurationMs > 0L &&
            state.residualOffsetMeters.isFinite() &&
            abs(state.residualOffsetMeters) > COAST_RESIDUAL_EPSILON_METERS

    /**
     * Advances per-target longitudinal coasting state upon fresh radar packet arrival at [nowMs]
     * (`REQ-TRK-108.1`–`.3`):
     * - First appearance (`previous == null`) or ID-reuse jump (`>= 25.0 m`) resets instantaneously.
     * - Targets with non-positive / non-finite speed that were not previously coasting keep
     *   `usePredictor = false` so Compose falls back to the `150 ms` linear tween with zero idle loop.
     * - Approaching targets (or coasting targets braking to `0 m/s`) blend residual error smoothly
     *   over [COAST_CATCHUP_DURATION_MS] (`110 ms`) without an instantaneous backward snap.
     */
    fun stepLongitudinalCoast(
        previous: LongitudinalCoastState?,
        incomingRangeMeters: Float,
        incomingApproachSpeedMps: Float,
        nowMs: Long
    ): LongitudinalCoastState {
        val safeRange = if (incomingRangeMeters.isFinite()) incomingRangeMeters.coerceAtLeast(0.0f) else 0.0f
        val incomingCoastable = isCoastableApproachSpeed(incomingApproachSpeedMps)
        val safeSpeed = if (incomingCoastable) incomingApproachSpeedMps else 0.0f
        val wasUsingPredictor = previous != null && previous.usePredictor
        val displayedAtArrival = if (previous != null) evaluateLongitudinalCoastRange(previous, nowMs) else safeRange
        val isRangeJumpReset = previous != null && isRangeJumpReset(previous, displayedAtArrival, safeRange)
        val rawResidual = if (previous == null || isRangeJumpReset) 0.0f else displayedAtArrival - safeRange
        val needsBlend = abs(rawResidual) > COAST_RESIDUAL_EPSILON_METERS
        val usePredictor = incomingCoastable || (wasUsingPredictor && needsBlend)
        return LongitudinalCoastState(
            anchorRangeMeters = safeRange,
            approachSpeedMps = safeSpeed,
            anchorTimeMs = nowMs,
            residualOffsetMeters = if (usePredictor && needsBlend) rawResidual else 0.0f,
            blendDurationMs = if (usePredictor && needsBlend) COAST_CATCHUP_DURATION_MS else 0L,
            usePredictor = usePredictor
        )
    }

    private fun isRangeJumpReset(
        previous: LongitudinalCoastState,
        displayedAtArrival: Float,
        safeRange: Float
    ): Boolean = abs(safeRange - displayedAtArrival) >= COAST_RANGE_JUMP_RESET_METERS ||
        abs(safeRange - previous.anchorRangeMeters) >= COAST_RANGE_JUMP_RESET_METERS

    private fun safeAddClockMs(baseMs: Long, deltaMs: Long): Long =
        if (baseMs > Long.MAX_VALUE - deltaMs) Long.MAX_VALUE else baseMs + deltaMs
}

private const val COMPACT_STRIP_BOTH_SIDES_FACTOR = 2.0f

/**
 * Evaluates the Compact Strip logarithmic marker scale directly from an animated vertical
 * fraction `f in [0.0f, 1.0f]` for 60 fps layout-phase reads (`ATT-10801`), reusing
 * [RadarOverlayMath.calculateLogMagnificationFromNormalizedFraction].
 */
internal fun resolveCompactStripMarkerScale(
    normalizedFraction: Float,
    maxRangeMeters: Float = RadarOverlayMath.MAX_RADAR_RANGE_METERS,
    baseWidthDp: Float = 0.0f,
    trackWidthDp: Float = RadarOverlayMath.COMPACT_STRIP_TRACK_WIDTH_2D_DP
): Float = applyCompactStripScaleFit(
    magnification = RadarOverlayMath.calculateLogMagnificationFromNormalizedFraction(
        normalizedFraction,
        maxRangeMeters
    ),
    baseWidthDp = baseWidthDp,
    trackWidthDp = trackWidthDp
)

private fun applyCompactStripScaleFit(
    magnification: Float,
    baseWidthDp: Float,
    trackWidthDp: Float
): Float {
    val clampedU = if (magnification.isFinite()) magnification.coerceIn(0.0f, 1.0f) else 1.0f
    val rawScale = RadarOverlayMath.COMPACT_STRIP_MIN_MARKER_SCALE +
        clampedU * (RadarOverlayMath.COMPACT_STRIP_MAX_MARKER_SCALE - RadarOverlayMath.COMPACT_STRIP_MIN_MARKER_SCALE)
    if (!baseWidthDp.isFinite() || baseWidthDp <= 0.0f || !trackWidthDp.isFinite()) {
        return rawScale
    }
    val safeInnerWidthDp = (
        trackWidthDp - COMPACT_STRIP_BOTH_SIDES_FACTOR * RadarOverlayMath.COMPACT_STRIP_RAIL_HORIZONTAL_INSET_DP
        ).coerceAtLeast(0.0f)
    val maxFitScale = (safeInnerWidthDp / baseWidthDp)
        .coerceAtLeast(RadarOverlayMath.COMPACT_STRIP_MIN_MARKER_SCALE)
    return rawScale.coerceAtMost(maxFitScale)
}
