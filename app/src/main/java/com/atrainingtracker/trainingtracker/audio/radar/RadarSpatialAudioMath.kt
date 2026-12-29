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

package com.atrainingtracker.trainingtracker.audio.radar

import com.atrainingtracker.banalservice.devices.radar.LaneState
import com.atrainingtracker.trainingtracker.settings.RadarAudioRoute
import com.atrainingtracker.trainingtracker.settings.RadarTrafficOrientation
import kotlin.math.abs

/**
 * Pure mathematical kinematics utilities for 3D spatial radar audio panning and speed-adaptive pitch modulation (REQ-TRK-065).
 */
object RadarSpatialAudioMath {

    const val MIN_SPEED_MPS: Float = 3.0f
    const val MAX_SPEED_MPS: Float = 30.0f
    const val MIN_PITCH: Float = 0.95f
    const val MAX_PITCH: Float = 1.35f

    const val IN_LANE_THRESHOLD_METERS: Float = 1.0f
    const val PASSING_LANE_THRESHOLD_METERS: Float = 1.5f
    const val ATTENUATED_GAIN: Float = 0.20f

    /**
     * Computes left and right stereo gains [Pair(leftGain, rightGain)] from vehicle lateral offset (REQ-TRK-065.1).
     *
     * Invariants:
     * - If spatial audio is disabled, or [route] is [RadarAudioRoute.FORCE_SPEAKER], or [route] is
     *   [RadarAudioRoute.SYSTEM_DEFAULT] without connected headphones ([hasHeadphones] is false), or
     *   [lateralOffsetMeters] is null, returns centered stereo [Pair(1.0f, 1.0f)] to preserve maximum
     *   phone speaker volume (TST-TRK-065.4).
     * - When in-lane (|x| < 1.0m), returns centered stereo [Pair(1.0f, 1.0f)].
     * - When in passing lane (|x| >= 1.5m):
     *   - In Right-Hand Traffic (RHT), vehicle overtaking on left (x <= -1.5m) pans to left ear: [Pair(1.0f, 0.20f)].
     *   - In Left-Hand Traffic (LHT), vehicle overtaking on right (x >= 1.5m) pans to right ear: [Pair(0.20f, 1.0f)].
     *   - Physical lateral offset directly maps negative values to left channel and positive values to right channel.
     * - Smooth linear attenuation between 1.0m and 1.5m.
     */
    @JvmOverloads
    fun computeStereoGains(
        lateralOffsetMeters: Float?,
        trafficOrientation: RadarTrafficOrientation = RadarTrafficOrientation.RIGHT_HAND,
        isSpatialAudioEnabled: Boolean = true,
        route: RadarAudioRoute = RadarAudioRoute.SYSTEM_DEFAULT,
        hasHeadphones: Boolean = true,
        laneState: LaneState? = null
    ): Pair<Float, Float> {
        val centered = shouldUseCenteredStereo(
            lateralOffsetMeters, isSpatialAudioEnabled, route, hasHeadphones, laneState
        )
        return if (centered || lateralOffsetMeters == null) {
            Pair(1.0f, 1.0f)
        } else {
            val absOffset = abs(lateralOffsetMeters)
            val span = PASSING_LANE_THRESHOLD_METERS - IN_LANE_THRESHOLD_METERS
            val fraction = ((absOffset - IN_LANE_THRESHOLD_METERS) / span).coerceIn(0.0f, 1.0f)
            val oppositeGain = 1.0f - fraction * (1.0f - ATTENUATED_GAIN)
            if (lateralOffsetMeters < 0f) Pair(1.0f, oppositeGain) else Pair(oppositeGain, 1.0f)
        }
    }

    private fun shouldUseCenteredStereo(
        lateralOffsetMeters: Float?,
        isSpatialAudioEnabled: Boolean,
        route: RadarAudioRoute,
        hasHeadphones: Boolean,
        laneState: LaneState?
    ): Boolean {
        val routeBlocked = !isSpatialAudioEnabled ||
            route == RadarAudioRoute.FORCE_SPEAKER ||
            (!hasHeadphones && route == RadarAudioRoute.SYSTEM_DEFAULT)
        val offsetCentered = lateralOffsetMeters == null ||
            !lateralOffsetMeters.isFinite() ||
            laneState == LaneState.IN_RIDER_LANE ||
            abs(lateralOffsetMeters) < IN_LANE_THRESHOLD_METERS
        return routeBlocked || offsetCentered
    }

    /**
     * Linearly scales vehicle closing speed across [3.0 .. 30.0 m/s] to playback pitch multiplier [0.95x .. 1.35x] (REQ-TRK-065.2).
     */
    fun computeSpeedPitch(
        approachSpeedMps: Float?,
        isSpeedPitchEnabled: Boolean = true
    ): Float {
        if (!isSpeedPitchEnabled || approachSpeedMps == null || !approachSpeedMps.isFinite()) {
            return 1.0f
        }

        val clampedSpeed = approachSpeedMps.coerceIn(MIN_SPEED_MPS, MAX_SPEED_MPS)
        val fraction = (clampedSpeed - MIN_SPEED_MPS) / (MAX_SPEED_MPS - MIN_SPEED_MPS)
        return MIN_PITCH + fraction * (MAX_PITCH - MIN_PITCH)
    }

    /**
     * Determines whether a lateral lane position change represents transitioning from in-lane to safe passing lane (REQ-TRK-065.3).
     */
    fun isLaneChangeToSafePassing(
        previousOffsetMeters: Float?,
        currentOffsetMeters: Float?,
        trafficOrientation: RadarTrafficOrientation = RadarTrafficOrientation.RIGHT_HAND
    ): Boolean {
        val prev = previousOffsetMeters?.takeIf { it.isFinite() }
        val curr = currentOffsetMeters?.takeIf { it.isFinite() }
        if (prev == null || curr == null) return false
        val wasInLane = abs(prev) < IN_LANE_THRESHOLD_METERS
        val isNowPassing = when (trafficOrientation) {
            RadarTrafficOrientation.RIGHT_HAND -> curr <= -PASSING_LANE_THRESHOLD_METERS
            RadarTrafficOrientation.LEFT_HAND -> curr >= PASSING_LANE_THRESHOLD_METERS
        }
        return wasInLane && isNowPassing
    }
}
