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

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Snapshot of 1 Hz aggregated radar telemetry suitable for scalar sensor publishing and DB sampling
 * (`REQ-CON-028.5`, `REQ-CON-030.4`).
 */
data class RadarLatchedSnapshot @JvmOverloads constructor(
    val threatCount: Int,
    val closestDistanceMeters: Double?,
    val approachSpeedMps: Double,
    val vehicleCount: Int,
    val passingDistanceMeters: Double? = null,
    val largeVehicleCount: Int = 0
)

/**
 * 1 Hz rolling window aggregator and vehicle overtaking state machine
 * (`REQ-CON-028.5`, `REQ-CON-030.4`, `REQ-CON-032.22`).
 *
 * Aggregates high-rate (4–8 Hz) frames into a 1,000 ms rolling latch window capturing peak threat count,
 * spike-filtered confirmed approach speed, minimum closest distance, bounded one-shot lateral passing clearance
 * (`<= 8.0 m` longitudinal, `<= 4.0 m` lateral; consumed once per `sampleAndResetWindow` or expired after
 * `WINDOW_DURATION_MS`), and dropout-tolerant, turn/roundabout-guarded cumulative vehicle and large-vehicle
 * counts. Adheres to Rule 1.8 constructor parity with [resetSession].
 */
class RadarWindowAggregator(
    private val clock: () -> Long,
    private val turnStateProvider: (Long) -> RiderTurnSnapshot
) {
    @JvmOverloads
    constructor(clock: () -> Long = { System.nanoTime() / NANOS_PER_MS }) : this(
        clock = clock,
        turnStateProvider = { nowMs -> RadarPoseTrailStore.buffer.queryRecentTurnSnapshot(nowMs) }
    )
    private val lock = Any()

    private data class TimedTargetObservation(
        val targetId: Int,
        val rangeMeters: Float,
        val confirmedApproachSpeedMps: Float
    )
    private data class TimedFrame(
        val timestampMs: Long, val approachingCount: Int, val observations: List<TimedTargetObservation>
    )
    private data class RangeSample(val timestampMs: Long, val rangeMeters: Float)
    private data class TrackedTargetInfo(
        var firstRangeMeters: Float,
        var minRangeMeters: Float,
        var lastRangeMeters: Float,
        var lastLateralOffsetMeters: Float?,
        var lastSeenMs: Long,
        var frameCount: Int = 0,
        var absentSinceMs: Long? = null,
        var exitTurnSnapshot: RiderTurnSnapshot = RiderTurnSnapshot(),
        val recentSpeeds: ArrayDeque<Float> = ArrayDeque(SPEED_MEDIAN_WINDOW),
        val rangeHistory: ArrayDeque<RangeSample> = ArrayDeque(MAX_RANGE_HISTORY_SAMPLES),
        var peakConfirmedSpeedMps: Float = 0.0f,
        var lastConfirmedSpeedMps: Float = 0.0f,
        var closestPassingRangeMeters: Float = Float.POSITIVE_INFINITY,
        var passingLateralAtClosestRange: Double? = null,
        var confirmedLargeDimFrames: Int = 0,
        var confirmedNonLargeDimFrames: Int = 0,
        var largeCategoryFrames: Int = 0,
        var nonLargeCategoryFrames: Int = 0,
        var lastCategoryWasLarge: Boolean = false
    )

    private val frameBuffer = ArrayDeque<TimedFrame>()
    private val activeTargetInfo = mutableMapOf<Int, TrackedTargetInfo>()
    private var cumulativeVehicleCount: Int = 0
    private var cumulativeLargeVehicleCount: Int = 0
    private var latchedPassingDistance: Double? = null
    private var latchedPassingDistanceTimestampMs: Long = 0L
    private var latchedPassApproachSpeed: Double = 0.0
    private var latchedPassApproachSpeedTimestampMs: Long = 0L
    private var isTrackingPaused: Boolean = false

    var hasReceivedData: Boolean = false
        private set

    init { resetSession() }

    /** Resets all accumulators, vehicle count, and tracking hysteresis to baseline state. */
    fun resetSession() {
        synchronized(lock) {
            frameBuffer.clear(); activeTargetInfo.clear()
            cumulativeVehicleCount = 0; cumulativeLargeVehicleCount = 0
            latchedPassingDistance = null; latchedPassingDistanceTimestampMs = 0L
            latchedPassApproachSpeed = 0.0; latchedPassApproachSpeedTimestampMs = 0L
            isTrackingPaused = false
            hasReceivedData = false
        }
    }

    /**
     * Gates cumulative pass counts & passing-clearance latching while tracking is paused or auto-paused
     * (`REQ-CON-030.4.6`).
     */
    fun setPaused(paused: Boolean) {
        synchronized(lock) {
            if (isTrackingPaused == paused) return
            val wasPaused = isTrackingPaused
            isTrackingPaused = paused
            latchedPassingDistance = null; latchedPassingDistanceTimestampMs = 0L
            latchedPassApproachSpeed = 0.0; latchedPassApproachSpeedTimestampMs = 0L
            if (wasPaused && !paused) activeTargetInfo.clear()
        }
    }

    fun isPaused(): Boolean = synchronized(lock) { isTrackingPaused }

    /** Consumes an incoming high-rate radar target frame (4–8 Hz). */
    @JvmOverloads
    fun onTargetsUpdated(targets: List<RadarTarget>, nowMs: Long = clock()) {
        synchronized(lock) {
            hasReceivedData = true
            pruneExpiredFramesLocked(nowMs)
            val presentTrackIds = HashSet<Int>(targets.size)
            val observations = ArrayList<TimedTargetObservation>(targets.size)
            var approachingCount = 0
            var cachedTurn: RiderTurnSnapshot? = null
            val turnProvider = { cachedTurn ?: turnStateProvider(nowMs).also { cachedTurn = it } }

            for (target in targets) {
                if (target.threatLevel != ThreatLevel.NONE) {
                    approachingCount++
                    presentTrackIds.add(target.targetId)
                    observations.add(updateApproachingTargetLocked(target, nowMs, turnProvider))
                } else {
                    val existing = activeTargetInfo[target.targetId]
                    if (existing != null) {
                        presentTrackIds.add(target.targetId)
                        updateTrackedNonApproachingTargetLocked(existing, target, nowMs, turnProvider)
                    }
                }
            }
            frameBuffer.addLast(TimedFrame(nowMs, approachingCount, observations))
            markAbsentTargetsLocked(presentTrackIds, nowMs, turnProvider)
            finalizeExpiredAbsentTracksLocked(nowMs)
        }
    }

    /** Samples and latches the current 1,000 ms rolling window metrics, finalizing expired absent tracks. */
    @JvmOverloads
    fun sampleAndResetWindow(nowMs: Long = clock()): RadarLatchedSnapshot {
        synchronized(lock) {
            pruneExpiredFramesLocked(nowMs)
            finalizeExpiredAbsentTracksLocked(nowMs)

            var maxThreats = 0; var minDistance: Double? = null; var maxSpeed = 0.0

            for (frame in frameBuffer) {
                if (frame.approachingCount > maxThreats) maxThreats = frame.approachingCount
                for (obs in frame.observations) {
                    val dist = obs.rangeMeters.toDouble()
                    if (dist.isFinite() && (minDistance == null || dist < minDistance)) minDistance = dist
                    val speed = obs.confirmedApproachSpeedMps.toDouble()
                    if (speed > maxSpeed) maxSpeed = speed
                }
            }

            expireLatchesLocked(nowMs)
            val emittedPassingDistance = latchedPassingDistance
            val emittedPassApproachSpeed = latchedPassApproachSpeed
            latchedPassingDistance = null; latchedPassingDistanceTimestampMs = 0L
            latchedPassApproachSpeed = 0.0; latchedPassApproachSpeedTimestampMs = 0L
            return RadarLatchedSnapshot(
                threatCount = maxThreats,
                closestDistanceMeters = minDistance,
                approachSpeedMps = max(maxSpeed, emittedPassApproachSpeed),
                vehicleCount = cumulativeVehicleCount,
                passingDistanceMeters = emittedPassingDistance,
                largeVehicleCount = cumulativeLargeVehicleCount
            )
        }
    }

    private fun expireLatchesLocked(nowMs: Long) {
        if (latchedPassingDistance != null && nowMs - latchedPassingDistanceTimestampMs > WINDOW_DURATION_MS) {
            latchedPassingDistance = null; latchedPassingDistanceTimestampMs = 0L
        }
        if (latchedPassApproachSpeed > 0.0 && nowMs - latchedPassApproachSpeedTimestampMs > WINDOW_DURATION_MS) {
            latchedPassApproachSpeed = 0.0; latchedPassApproachSpeedTimestampMs = 0L
        }
    }

    fun getVehicleCount(): Int = synchronized(lock) { cumulativeVehicleCount }

    fun getLargeVehicleCount(): Int = synchronized(lock) { cumulativeLargeVehicleCount }

    private fun updateApproachingTargetLocked(
        target: RadarTarget, nowMs: Long, turnProvider: () -> RiderTurnSnapshot
    ): TimedTargetObservation {
        var info = activeTargetInfo[target.targetId]
        if (info != null && (target.rangeMeters - info.lastRangeMeters) > RANGE_JUMP_RESET_METERS) {
            if (info.absentSinceMs == null) info.exitTurnSnapshot = turnProvider()
            evaluateAndCompletePassLocked(info, nowMs)
            activeTargetInfo.remove(target.targetId)
            info = null
        }
        val track = info ?: TrackedTargetInfo(
            firstRangeMeters = target.rangeMeters, minRangeMeters = target.rangeMeters,
            lastRangeMeters = target.rangeMeters, lastLateralOffsetMeters = target.lateralOffsetMeters,
            lastSeenMs = nowMs
        ).also { activeTargetInfo[target.targetId] = it }

        track.absentSinceMs = null; track.exitTurnSnapshot = RiderTurnSnapshot()
        track.frameCount++; track.lastSeenMs = nowMs; track.lastRangeMeters = target.rangeMeters
        if (target.rangeMeters < track.minRangeMeters) track.minRangeMeters = target.rangeMeters
        track.lastLateralOffsetMeters = target.lateralOffsetMeters
        updateVehicleSizeClassification(track, target)
        appendRangeSample(track, nowMs, target.rangeMeters)
        val confirmedSpeed = updateConfirmedSpeed(track, target.approachSpeedMps, target.rangeMeters, nowMs)
        captureBoundedPassingLateral(track, target, confirmedSpeed, turnProvider)
        return TimedTargetObservation(target.targetId, target.rangeMeters, confirmedSpeed)
    }

    private fun updateTrackedNonApproachingTargetLocked(
        track: TrackedTargetInfo, target: RadarTarget, nowMs: Long, turnProvider: () -> RiderTurnSnapshot
    ) {
        track.absentSinceMs = null; track.exitTurnSnapshot = RiderTurnSnapshot()
        track.lastSeenMs = nowMs
        if (target.rangeMeters.isFinite()) {
            track.lastRangeMeters = target.rangeMeters
            if (target.rangeMeters < track.minRangeMeters) track.minRangeMeters = target.rangeMeters
            appendRangeSample(track, nowMs, target.rangeMeters)
        }
        track.lastLateralOffsetMeters = target.lateralOffsetMeters
        val isPostPassTail = target.rangeMeters.isFinite() && target.rangeMeters <= 0.0f
        if (!isPostPassTail) pushSpeedAndRecompute(track, 0.0f)
        if (target.rangeMeters.isFinite() && target.rangeMeters in 0.0f..PASSING_PLANE_NONE_MAX_RANGE_METERS) {
            captureBoundedPassingLateral(track, target, track.lastConfirmedSpeedMps, turnProvider)
        }
    }

    private fun updateVehicleSizeClassification(track: TrackedTargetInfo, target: RadarTarget) {
        val width = target.vehicleWidthMeters?.takeIf { it.isFinite() && it > 0.0f } ?: 0.0f
        val length = target.vehicleLengthMeters?.takeIf { it.isFinite() && it > 0.0f } ?: 0.0f
        if (width > 0.0f || length > 0.0f) {
            val isLargeByDims = length >= LARGE_VEHICLE_MIN_LENGTH_METERS ||
                width >= LARGE_VEHICLE_MIN_WIDTH_METERS
            if (isLargeByDims) track.confirmedLargeDimFrames++ else track.confirmedNonLargeDimFrames++
        }
        if (target.vehicleSizeCategory == VehicleSizeCategory.TRUCK_OR_BUS) {
            track.largeCategoryFrames++
            track.lastCategoryWasLarge = true
        } else {
            track.nonLargeCategoryFrames++
            track.lastCategoryWasLarge = false
        }
    }

    private fun isConfirmedLargeVehicle(info: TrackedTargetInfo): Boolean =
        if (info.confirmedLargeDimFrames + info.confirmedNonLargeDimFrames > 0) {
            info.confirmedLargeDimFrames > info.confirmedNonLargeDimFrames
        } else {
            info.lastCategoryWasLarge && info.largeCategoryFrames >= info.nonLargeCategoryFrames
        }

    private fun updateConfirmedSpeed(
        track: TrackedTargetInfo, rawSpeedMps: Float, currentRangeMeters: Float, nowMs: Long
    ): Float {
        if (!rawSpeedMps.isFinite() || rawSpeedMps < 0.0f || rawSpeedMps > MAX_PLAUSIBLE_APPROACH_SPEED_MPS) {
            return track.lastConfirmedSpeedMps
        }
        val effectiveSpeed = applyKinematicSanityCap(track, rawSpeedMps, currentRangeMeters, nowMs)
        val confirmed = pushSpeedAndRecompute(track, effectiveSpeed)
        if (confirmed > track.peakConfirmedSpeedMps) track.peakConfirmedSpeedMps = confirmed
        return confirmed
    }

    private fun applyKinematicSanityCap(
        track: TrackedTargetInfo, reportedSpeed: Float, currentRangeMeters: Float, nowMs: Long
    ): Float {
        val baseline = track.rangeHistory.firstOrNull {
            (nowMs - it.timestampMs) in MIN_KINEMATIC_BASELINE_MS..MAX_KINEMATIC_BASELINE_MS
        } ?: return reportedSpeed
        val dtSec = (nowMs - baseline.timestampMs) / MS_PER_SECOND
        val kinematicRate = ((baseline.rangeMeters - currentRangeMeters) / dtSec).coerceAtLeast(0.0)
        val ceiling = max(kinematicRate * KINEMATIC_SPEED_FACTOR + KINEMATIC_SPEED_MARGIN_MPS, KINEMATIC_FLOOR_MPS)
        return if (reportedSpeed > ceiling) kinematicRate.toFloat() else reportedSpeed
    }

    private fun pushSpeedAndRecompute(track: TrackedTargetInfo, speedMps: Float): Float {
        if (track.recentSpeeds.size >= SPEED_MEDIAN_WINDOW) track.recentSpeeds.removeFirst()
        track.recentSpeeds.addLast(speedMps)
        val confirmed = when (track.recentSpeeds.size) {
            0, 1 -> 0.0f
            2 -> min(track.recentSpeeds[0], track.recentSpeeds[1])
            else -> medianOfThree(track.recentSpeeds[0], track.recentSpeeds[1], track.recentSpeeds[2])
        }
        track.lastConfirmedSpeedMps = confirmed
        return confirmed
    }

    private fun captureBoundedPassingLateral(
        track: TrackedTargetInfo, target: RadarTarget, confirmedSpeed: Float, turnProvider: () -> RiderTurnSnapshot
    ) {
        val hasHistory = track.frameCount >= MIN_PASSING_CLEARANCE_FRAMES &&
            confirmedSpeed >= MIN_PASS_CLOSING_SPEED_MPS
        val withinRange = target.rangeMeters.isFinite() &&
            target.rangeMeters in 0.0f..CLOSE_PASS_LONGITUDINAL_THRESHOLD_METERS
        if (!hasHistory || !withinRange) return
        if (isSharpTurn(turnProvider())) {
            if (target.rangeMeters < track.closestPassingRangeMeters) {
                track.closestPassingRangeMeters = target.rangeMeters; track.passingLateralAtClosestRange = null
            }
            return
        }
        val lat = target.lateralOffsetMeters?.let { abs(it.toDouble()) }
        if (lat != null && isPlausiblePassingLateral(lat)) {
            recordClosestPassingLateral(track, target.rangeMeters, lat)
        }
    }

    private fun isPlausiblePassingLateral(absLat: Double): Boolean =
        absLat.isFinite() &&
            absLat > MIN_PLAUSIBLE_PASSING_LATERAL_METERS &&
            absLat <= MAX_PLAUSIBLE_PASSING_LATERAL_METERS

    private fun recordClosestPassingLateral(track: TrackedTargetInfo, rangeMeters: Float, absLat: Double) {
        if (rangeMeters < track.closestPassingRangeMeters) {
            track.closestPassingRangeMeters = rangeMeters; track.passingLateralAtClosestRange = absLat
        } else if (rangeMeters == track.closestPassingRangeMeters &&
            (track.passingLateralAtClosestRange == null || absLat < track.passingLateralAtClosestRange!!)
        ) {
            track.passingLateralAtClosestRange = absLat
        }
    }

    private fun markAbsentTargetsLocked(presentTrackIds: Set<Int>, nowMs: Long, turnProvider: () -> RiderTurnSnapshot) {
        for ((id, info) in activeTargetInfo) {
            if (id in presentTrackIds) continue
            val turn = turnProvider()
            val absentAt = info.absentSinceMs
            if (absentAt == null) {
                info.absentSinceMs = nowMs; info.exitTurnSnapshot = turn
            } else {
                if (nowMs < absentAt) info.absentSinceMs = nowMs
                info.exitTurnSnapshot = RiderTurnSnapshot(
                    max(info.exitTurnSnapshot.absHeadingDeltaRad, turn.absHeadingDeltaRad),
                    max(info.exitTurnSnapshot.absSustainedYawRateRadPs, turn.absSustainedYawRateRadPs)
                )
            }
        }
    }

    private fun finalizeExpiredAbsentTracksLocked(nowMs: Long) {
        val it = activeTargetInfo.entries.iterator()
        while (it.hasNext()) {
            val info = it.next().value
            val absentAt = info.absentSinceMs
            if (absentAt != null) {
                if (nowMs < absentAt) {
                    info.absentSinceMs = nowMs
                } else if (nowMs - absentAt >= DISAPPEARANCE_GRACE_MS) {
                    evaluateAndCompletePassLocked(info, nowMs)
                    it.remove()
                }
            }
        }
    }

    private fun qualifiesForPass(info: TrackedTargetInfo): Boolean =
        !isTrackingPaused &&
            info.frameCount >= MIN_PASS_TRACK_FRAMES &&
            (info.firstRangeMeters - info.lastRangeMeters) >= MIN_NET_APPROACH_METERS &&
            info.lastConfirmedSpeedMps >= MIN_PASS_CLOSING_SPEED_MPS &&
            info.lastRangeMeters <= PASSING_THRESHOLD_METERS &&
            !isSuppressedByRiderTurn(info)

    private fun evaluateAndCompletePassLocked(info: TrackedTargetInfo, nowMs: Long) {
        if (!qualifiesForPass(info)) return

        cumulativeVehicleCount++
        if (isConfirmedLargeVehicle(info)) cumulativeLargeVehicleCount++
        if (!isSharpTurn(info.exitTurnSnapshot)) {
            info.passingLateralAtClosestRange?.let { lat ->
                if (latchedPassingDistance == null ||
                    nowMs - latchedPassingDistanceTimestampMs > WINDOW_DURATION_MS ||
                    lat < latchedPassingDistance!!
                ) {
                    latchedPassingDistance = lat; latchedPassingDistanceTimestampMs = nowMs
                }
            }
        }
        val passSpeed = info.peakConfirmedSpeedMps.toDouble()
        if (passSpeed > 0.0 && (nowMs - latchedPassApproachSpeedTimestampMs > WINDOW_DURATION_MS ||
                passSpeed > latchedPassApproachSpeed)
        ) {
            latchedPassApproachSpeed = passSpeed; latchedPassApproachSpeedTimestampMs = nowMs
        }
    }

    private fun isSharpTurn(turn: RiderTurnSnapshot): Boolean =
        turn.absHeadingDeltaRad >= TURN_GUARD_MIN_HEADING_DELTA_RAD ||
            turn.absSustainedYawRateRadPs >= TURN_GUARD_MIN_YAW_RATE_RADPS

    private fun isSuppressedByRiderTurn(info: TrackedTargetInfo): Boolean {
        if (!isSharpTurn(info.exitTurnSnapshot)) return false
        val absLat = info.lastLateralOffsetMeters?.let { abs(it) } ?: 0.0f
        val isWideEdgeExit = info.lastRangeMeters >= TURN_GUARD_LATERAL_EDGE_RANGE_METERS &&
            absLat > TURN_GUARD_LATERAL_EDGE_OFFSET_METERS
        return info.lastRangeMeters > TURN_GUARD_CLOSE_BYPASS_RANGE_METERS || isWideEdgeExit
    }

    private fun appendRangeSample(track: TrackedTargetInfo, nowMs: Long, rangeMeters: Float) {
        if (!rangeMeters.isFinite()) return
        if (track.rangeHistory.size >= MAX_RANGE_HISTORY_SAMPLES) track.rangeHistory.removeFirst()
        track.rangeHistory.addLast(RangeSample(nowMs, rangeMeters))
    }

    private fun pruneExpiredFramesLocked(nowMs: Long) {
        val cutoff = nowMs - WINDOW_DURATION_MS
        while (frameBuffer.isNotEmpty() && frameBuffer.first().timestampMs < cutoff) frameBuffer.removeFirst()
    }

    private fun medianOfThree(a: Float, b: Float, c: Float): Float = max(min(a, b), min(max(a, b), c))

    companion object {
        const val WINDOW_DURATION_MS = 1_000L
        const val DISAPPEARANCE_GRACE_MS = 1_200L
        const val PASSING_THRESHOLD_METERS = 10.0f
        const val MIN_PASS_TRACK_FRAMES = 3
        const val MIN_NET_APPROACH_METERS = 6.0f
        const val MIN_PASS_CLOSING_SPEED_MPS = 1.5f
        const val CLOSE_PASS_LONGITUDINAL_THRESHOLD_METERS = 8.0f
        const val PASSING_PLANE_NONE_MAX_RANGE_METERS = 0.5f
        const val MIN_PLAUSIBLE_PASSING_LATERAL_METERS = 0.0
        const val MAX_PLAUSIBLE_PASSING_LATERAL_METERS = 4.0
        const val LARGE_VEHICLE_MIN_LENGTH_METERS = 6.0f
        const val LARGE_VEHICLE_MIN_WIDTH_METERS = 2.25f
        const val MAX_PLAUSIBLE_APPROACH_SPEED_MPS = 55.0f
        const val RANGE_JUMP_RESET_METERS = 25.0f
        val TURN_GUARD_MIN_HEADING_DELTA_RAD: Double = Math.toRadians(25.0)
        const val TURN_GUARD_MIN_YAW_RATE_RADPS = 0.35
        const val TURN_GUARD_CLOSE_BYPASS_RANGE_METERS = 5.5f
        const val TURN_GUARD_LATERAL_EDGE_RANGE_METERS = 3.5f
        const val TURN_GUARD_LATERAL_EDGE_OFFSET_METERS = 3.5f
        private const val SPEED_MEDIAN_WINDOW = 3
        private const val MIN_PASSING_CLEARANCE_FRAMES = 2
        private const val MAX_RANGE_HISTORY_SAMPLES = 16
        private const val MIN_KINEMATIC_BASELINE_MS = 400L
        private const val MAX_KINEMATIC_BASELINE_MS = 2_000L
        private const val KINEMATIC_SPEED_FACTOR = 2.0
        private const val KINEMATIC_SPEED_MARGIN_MPS = 8.0
        private const val KINEMATIC_FLOOR_MPS = 20.0
        private const val NANOS_PER_MS = 1_000_000L
        private const val MS_PER_SECOND = 1_000.0
    }
}
