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

package com.atrainingtracker.banalservice.devices.radar

import com.atrainingtracker.banalservice.devices.bluetooth_le.BTLERadarDevice

/** Bounded immutable history of monotonically non-increasing BLE V1 range transitions (`REQ-CON-082.1`). */
class V1RangeAnchorHistory(val timestampsMs: LongArray, val rangesMeters: FloatArray) {
    val size: Int get() = minOf(timestampsMs.size, rangesMeters.size)

    companion object {
        @JvmStatic
        fun single(timestampMs: Long, rangeMeters: Float): V1RangeAnchorHistory =
            V1RangeAnchorHistory(longArrayOf(timestampMs), floatArrayOf(rangeMeters))
    }
}

/**
 * Pure-JVM BLE V1 closing-speed estimator & Schmitt-trigger fast-threat classifier (`REQ-CON-082.1`, `ATT-10691`).
 */
object RadarV1SpeedEstimator {
    const val SPEED_WINDOW_TARGET_MS = 900L
    const val FAST_ENTER_MPS = 15.0f
    const val FAST_EXIT_MPS = 12.5f
    const val FAST_MIN_BASELINE_MS = 800L
    const val FAST_SUB_BASELINE_ENTER_MPS = 16.0f
    const val FAST_SUB_BASELINE_MIN_DT_MS = 250L
    const val SPEED_HOLD_MS = 1000L
    const val STALE_TRACK_TIMEOUT_MS = 2000L
    const val MAX_ANCHORS = 16

    private const val INITIAL_EDGE_MIN_DR_METERS = 2.0f
    private const val INITIAL_EDGE_MIN_DT_MS = 250L
    private const val MIN_CHORD_DT_MS = 2L
    private const val QUANTIZATION_MARGIN_METERS = 1.0f
    private const val MS_PER_SECOND = 1000.0f

    /** Advances a single BLE V1 track state for an incoming [rangeMeters] observation at monotonic [nowMs]. */
    @JvmStatic
    fun stepTrack(prev: BTLERadarDevice.TrackState?, rangeMeters: Float, nowMs: Long): BTLERadarDevice.TrackState {
        val safeRange = if (rangeMeters.isFinite() && rangeMeters >= 0.0f) rangeMeters else 0.0f
        if (prev == null || nowMs <= prev.timestampMs || nowMs - prev.timestampMs > STALE_TRACK_TIMEOUT_MS) {
            return freshTrack(safeRange, nowMs, hasRangeTransition = false)
        }
        val dr = prev.rangeMeters - safeRange
        val dtLastChangeMs = nowMs - prev.lastRangeChangeMs
        return when {
            dr > 0.0f -> stepClosingTrack(prev, safeRange, nowMs, dr, dtLastChangeMs)
            dr == 0.0f -> stepHeldTrack(prev, safeRange, nowMs, dtLastChangeMs)
            else -> freshTrack(safeRange, nowMs, hasRangeTransition = true)
        }
    }

    private fun freshTrack(rangeMeters: Float, nowMs: Long, hasRangeTransition: Boolean): BTLERadarDevice.TrackState =
        BTLERadarDevice.TrackState(
            rangeMeters, 0.0f, ThreatLevel.APPROACHING, nowMs, nowMs, hasRangeTransition,
            V1RangeAnchorHistory.single(nowMs, rangeMeters)
        )

    private fun stepClosingTrack(
        prev: BTLERadarDevice.TrackState, rangeMeters: Float, nowMs: Long, dr: Float, dtLastChangeMs: Long
    ): BTLERadarDevice.TrackState {
        val initialEdge = !prev.hasRangeTransition &&
            dr < INITIAL_EDGE_MIN_DR_METERS && dtLastChangeMs < INITIAL_EDGE_MIN_DT_MS
        val anchors = prev.rangeAnchors ?: V1RangeAnchorHistory.single(prev.lastRangeChangeMs, prev.rangeMeters)
        val baseIdx = if (initialEdge) -1 else selectBaselineAnchorIndex(anchors, nowMs)
        return if (baseIdx < 0) {
            freshTrack(rangeMeters, nowMs, hasRangeTransition = true)
        } else {
            val chordDr = anchors.rangesMeters[baseIdx] - rangeMeters
            val chordDtMs = nowMs - anchors.timestampsMs[baseIdx]
            val speed = if (chordDr > 0.0f && chordDtMs >= MIN_CHORD_DT_MS) {
                chordDr / (chordDtMs / MS_PER_SECOND)
            } else 0.0f
            val threat = classifyThreatLevel(prev.threatLevel, speed, chordDr, chordDtMs)
            BTLERadarDevice.TrackState(
                rangeMeters, speed, threat, nowMs, nowMs, true, appendAndPruneAnchors(anchors, nowMs, rangeMeters)
            )
        }
    }

    private fun stepHeldTrack(
        prev: BTLERadarDevice.TrackState, rangeMeters: Float, nowMs: Long, dtLastChangeMs: Long
    ): BTLERadarDevice.TrackState {
        val holdSpeed = dtLastChangeMs in 1L until SPEED_HOLD_MS
        return BTLERadarDevice.TrackState(
            rangeMeters,
            if (holdSpeed) prev.approachSpeedMps else 0.0f,
            if (holdSpeed) prev.threatLevel else ThreatLevel.APPROACHING,
            nowMs, prev.lastRangeChangeMs, prev.hasRangeTransition, prev.rangeAnchors
        )
    }

    private fun selectBaselineAnchorIndex(anchors: V1RangeAnchorHistory, nowMs: Long): Int {
        var newestTargetIdx = -1
        var oldestWarmupIdx = -1
        for (i in 0 until anchors.size) {
            val age = nowMs - anchors.timestampsMs[i]
            if (age in SPEED_WINDOW_TARGET_MS..STALE_TRACK_TIMEOUT_MS) newestTargetIdx = i
            else if (age in MIN_CHORD_DT_MS until SPEED_WINDOW_TARGET_MS && oldestWarmupIdx < 0) oldestWarmupIdx = i
        }
        return if (newestTargetIdx >= 0) newestTargetIdx else oldestWarmupIdx
    }

    private fun appendAndPruneAnchors(
        anchors: V1RangeAnchorHistory, nowMs: Long, rangeMeters: Float
    ): V1RangeAnchorHistory {
        val count = anchors.size
        var newestTargetIdx = -1
        var firstValidIdx = -1
        for (i in 0 until count) {
            val age = nowMs - anchors.timestampsMs[i]
            if (age in 0L..STALE_TRACK_TIMEOUT_MS) {
                if (firstValidIdx < 0) firstValidIdx = i
                if (age >= SPEED_WINDOW_TARGET_MS) newestTargetIdx = i
            }
        }
        val rawStart = when {
            newestTargetIdx >= 0 -> newestTargetIdx
            firstValidIdx >= 0 -> firstValidIdx
            else -> count
        }
        val startIdx = maxOf(rawStart, count - (MAX_ANCHORS - 1))
        val keep = (count - startIdx).coerceAtLeast(0)
        val nextTs = LongArray(keep + 1) { i -> if (i < keep) anchors.timestampsMs[startIdx + i] else nowMs }
        val nextRanges = FloatArray(keep + 1) { i -> if (i < keep) anchors.rangesMeters[startIdx + i] else rangeMeters }
        return V1RangeAnchorHistory(nextTs, nextRanges)
    }

    internal fun classifyThreatLevel(
        prevThreat: ThreatLevel, speedMps: Float, chordDrMeters: Float, chordDtMs: Long
    ): ThreatLevel {
        if (prevThreat == ThreatLevel.FAST_APPROACHING) {
            return if (speedMps >= FAST_EXIT_MPS) ThreatLevel.FAST_APPROACHING else ThreatLevel.APPROACHING
        }
        val meetsBaseline = chordDtMs >= FAST_MIN_BASELINE_MS && speedMps >= FAST_ENTER_MPS
        val effDtSec = maxOf(chordDtMs, FAST_SUB_BASELINE_MIN_DT_MS) / MS_PER_SECOND
        val meetsSubBaseline = chordDtMs in MIN_CHORD_DT_MS until FAST_MIN_BASELINE_MS &&
            chordDrMeters > QUANTIZATION_MARGIN_METERS &&
            ((chordDrMeters - QUANTIZATION_MARGIN_METERS) / effDtSec) >= FAST_SUB_BASELINE_ENTER_MPS
        return if (meetsBaseline || meetsSubBaseline) ThreatLevel.FAST_APPROACHING else ThreatLevel.APPROACHING
    }
}
