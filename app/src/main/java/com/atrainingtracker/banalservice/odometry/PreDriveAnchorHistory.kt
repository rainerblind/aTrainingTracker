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

package com.atrainingtracker.banalservice.odometry

/** 1-Hz snapshot stored inside [PreDriveAnchorHistory] (`REQ-FIL-059.3`, `ATT-10075`). */
internal data class PreDriveHistorySample(
    val monotonicTimestampMs: Long,
    val anchor: MultisportTelemetryAnchor,
    val speedMps: Double?,
    val carriageMode: PhoneCarriageMode,
    val isPaused: Boolean,
    val isStationaryOrPaused: Boolean,
    val isActiveMovement: Boolean,
    val hasCorroboratedHumanSport: Boolean,
    val isMotorizedSpeed: Boolean
)

private data class RampBridgeResult(val stationaryEndIdx: Int, val bridgedActiveMs: Long)
private data class AnchorResolution(val anchor: MultisportTelemetryAnchor, val stationaryStartIdx: Int)

/**
 * Bounded O(1) `1-Hz` circular ring buffer and backward-inflection exit-anchor resolver for
 * [VehicleDrivingDetector] (`REQ-FIL-059.3`, `ATT-10075`).
 */
internal class PreDriveAnchorHistory(private val capacity: Int) {
    private companion object {
        private const val MAX_TICK_DT_MS = 5_000L
        private const val SAME_SPORT_RESUME_DWELL_MS = 8_000L
        private const val MAX_PRE_CANDIDATE_RAMP_MS = 20_000L
        private const val MIN_BRIDGED_STATIONARY_MS = 3_000L
        private const val MIN_STATIONARY_RUN_FOR_BLIP_BRIDGE = 2
    }

    private val ring = arrayOfNulls<PreDriveHistorySample>(capacity)
    private var writeIndex: Int = 0
    private var count: Int = 0

    fun clear() {
        ring.fill(null)
        writeIndex = 0
        count = 0
    }

    fun record(sample: PreDriveHistorySample) {
        val latestIdx = (writeIndex - 1 + capacity) % capacity
        if (count > 0 && ring[latestIdx]?.monotonicTimestampMs == sample.monotonicTimestampMs) {
            ring[latestIdx] = sample
            return
        }
        ring[writeIndex] = sample
        writeIndex = (writeIndex + 1) % capacity
        if (count < capacity) count++
    }

    fun resolveExitAnchor(
        candStartMs: Long,
        candStartAnchor: MultisportTelemetryAnchor,
        fallbackAnchor: MultisportTelemetryAnchor?,
        fallbackMs: Long
    ): MultisportTelemetryAnchor {
        val candIdx = findCandidateIndex(candStartMs)
        if (candIdx <= 0) return fallbackAnchor ?: candStartAnchor
        val first = resolveFromCandidateIndex(candIdx, fallbackAnchor, fallbackMs)
        val motorizedOriginIdx = if (first.stationaryStartIdx > 0) {
            findEarliestMotorizedIdxBefore(first.stationaryStartIdx)
        } else {
            -1
        }
        val resolved = when {
            motorizedOriginIdx == 0 -> AnchorResolution(fallbackAnchor ?: candStartAnchor, -1)
            motorizedOriginIdx > 0 ->
                resolveFromCandidateIndex(motorizedOriginIdx, fallbackAnchor, fallbackMs)
            else -> first
        }
        return rewindPostBoardingStopIfNeeded(resolved, fallbackAnchor, fallbackMs)
    }

    private fun rewindPostBoardingStopIfNeeded(
        resolved: AnchorResolution,
        fallbackAnchor: MultisportTelemetryAnchor?,
        fallbackMs: Long
    ): MultisportTelemetryAnchor {
        if (resolved.stationaryStartIdx <= 0 || sampleAt(resolved.stationaryStartIdx - 1).isActiveMovement) {
            return resolved.anchor
        }
        val earlierStartIdx = findEarlierBoardingBlockStart(resolved.stationaryStartIdx - 1)
        return if (earlierStartIdx >= 0) {
            resolveFromStationaryStart(earlierStartIdx, fallbackAnchor, fallbackMs)
        } else {
            resolved.anchor
        }
    }

    private fun findEarlierBoardingBlockStart(fromIdx: Int): Int {
        var earlierStart = -1
        var j = fromIdx
        var keepScanning = true
        while (j >= 0 && keepScanning) {
            val sample = sampleAt(j)
            when {
                sample.hasCorroboratedHumanSport || sample.isActiveMovement -> keepScanning = false
                sample.isStationaryOrPaused -> {
                    val blockStart = findStationaryBlockStart(j)
                    val spanMs = sample.monotonicTimestampMs - sampleAt(blockStart).monotonicTimestampMs
                    if (spanMs >= MIN_BRIDGED_STATIONARY_MS) earlierStart = blockStart
                    j = blockStart - 1
                }
                else -> j--
            }
        }
        return earlierStart
    }

    private fun resolveFromCandidateIndex(
        candIdx: Int,
        fallbackAnchor: MultisportTelemetryAnchor?,
        fallbackMs: Long
    ): AnchorResolution {
        val candSample = sampleAt(candIdx)
        val ramp = findStationaryBlockEnd(candIdx, candSample.monotonicTimestampMs)
        val stationaryStartIdx = if (ramp.stationaryEndIdx >= 0) {
            val startIdx = findStationaryBlockStart(ramp.stationaryEndIdx)
            val spanMs = sampleAt(ramp.stationaryEndIdx).monotonicTimestampMs -
                sampleAt(startIdx).monotonicTimestampMs
            if (ramp.bridgedActiveMs > 0L && spanMs < MIN_BRIDGED_STATIONARY_MS) -1 else startIdx
        } else {
            -1
        }
        return if (stationaryStartIdx >= 0) {
            val resolved = resolveFromStationaryStart(stationaryStartIdx, fallbackAnchor, fallbackMs)
            AnchorResolution(resolved, stationaryStartIdx)
        } else {
            val resolved = resolveNoStationaryFallback(
                candIdx, candSample.monotonicTimestampMs, candSample.anchor, fallbackAnchor
            )
            AnchorResolution(resolved, -1)
        }
    }

    private fun sampleAt(idx: Int): PreDriveHistorySample =
        ring[((if (count < capacity) 0 else writeIndex) + idx) % capacity]!!

    private fun findCandidateIndex(candStartMs: Long): Int {
        var found = -1
        var i = count - 1
        while (i >= 0 && found < 0) {
            val ts = sampleAt(i).monotonicTimestampMs
            if (ts == candStartMs) {
                found = i
            } else if (ts < candStartMs) {
                i = -1
            }
            i--
        }
        return found
    }

    private fun findEarliestMotorizedIdxBefore(limitIdx: Int): Int {
        var earliestMotorized = -1
        var continuousActiveMs = 0L
        var nextTs = sampleAt(limitIdx).monotonicTimestampMs
        var j = limitIdx - 1
        var keepScanning = true
        while (j >= 0 && keepScanning) {
            val sample = sampleAt(j)
            when {
                sample.hasCorroboratedHumanSport -> keepScanning = false
                sample.isMotorizedSpeed -> {
                    earliestMotorized = j
                    continuousActiveMs = 0L
                }
                sample.isActiveMovement -> {
                    continuousActiveMs += (nextTs - sample.monotonicTimestampMs).coerceIn(0L, MAX_TICK_DT_MS)
                    if (continuousActiveMs >= SAME_SPORT_RESUME_DWELL_MS) keepScanning = false
                }
                else -> continuousActiveMs = 0L
            }
            nextTs = sample.monotonicTimestampMs
            j--
        }
        return earliestMotorized
    }

    private fun findStationaryBlockEnd(candIdx: Int, candStartMs: Long): RampBridgeResult {
        var stationaryEndIdx = -1
        var bridgedActiveMs = 0L
        var nextTs = candStartMs
        var i = candIdx - 1
        var keepScanning = true
        while (i >= 0 && keepScanning) {
            val sample = sampleAt(i)
            when {
                candStartMs - sample.monotonicTimestampMs > MAX_PRE_CANDIDATE_RAMP_MS -> keepScanning = false
                sample.isStationaryOrPaused -> {
                    stationaryEndIdx = i
                    keepScanning = false
                }
                sample.hasCorroboratedHumanSport -> keepScanning = false
                sample.isActiveMovement -> {
                    bridgedActiveMs += (nextTs - sample.monotonicTimestampMs).coerceIn(0L, MAX_TICK_DT_MS)
                    if (bridgedActiveMs >= SAME_SPORT_RESUME_DWELL_MS) keepScanning = false
                }
            }
            nextTs = sample.monotonicTimestampMs
            i--
        }
        return RampBridgeResult(stationaryEndIdx, bridgedActiveMs)
    }

    private fun findStationaryBlockStart(stationaryEndIdx: Int): Int {
        var startIdx = stationaryEndIdx
        var runSinceBlip = 1
        var k = stationaryEndIdx - 1
        var keepScanning = true
        while (k >= 0 && keepScanning) {
            val sample = sampleAt(k)
            when {
                sample.isStationaryOrPaused -> {
                    startIdx = k
                    runSinceBlip++
                }
                canBridgeIsolatedBlip(sample, k, runSinceBlip) -> runSinceBlip = 0
                else -> keepScanning = false
            }
            k--
        }
        return startIdx
    }

    private fun canBridgeIsolatedBlip(sample: PreDriveHistorySample, index: Int, runSinceBlip: Int): Boolean =
        !sample.hasCorroboratedHumanSport &&
            runSinceBlip >= MIN_STATIONARY_RUN_FOR_BLIP_BRIDGE &&
            index >= MIN_STATIONARY_RUN_FOR_BLIP_BRIDGE &&
            sampleAt(index - 1).isStationaryOrPaused &&
            sampleAt(index - 2).isStationaryOrPaused

    private fun resolveFromStationaryStart(
        startIdx: Int,
        fallbackAnchor: MultisportTelemetryAnchor?,
        fallbackMs: Long
    ): MultisportTelemetryAnchor = when {
        startIdx > 0 -> sampleAt(startIdx - 1).anchor
        fallbackAnchor != null && fallbackMs <= sampleAt(0).monotonicTimestampMs -> fallbackAnchor
        else -> sampleAt(0).anchor
    }

    private fun resolveNoStationaryFallback(
        candIdx: Int,
        candStartMs: Long,
        candStartAnchor: MultisportTelemetryAnchor,
        fallbackAnchor: MultisportTelemetryAnchor?
    ): MultisportTelemetryAnchor {
        var matched: MultisportTelemetryAnchor? = null
        var i = candIdx - 1
        var keepScanning = true
        while (i >= 0 && keepScanning) {
            val sample = sampleAt(i)
            val stop = candStartMs - sample.monotonicTimestampMs > MAX_PRE_CANDIDATE_RAMP_MS ||
                sample.isStationaryOrPaused
            when {
                stop -> keepScanning = false
                sample.isActiveMovement -> {
                    matched = sample.anchor
                    keepScanning = false
                }
            }
            i--
        }
        return matched ?: fallbackAnchor ?: candStartAnchor
    }
}
