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

import com.atrainingtracker.banalservice.devices.radar.RadarConnectionState
import com.atrainingtracker.banalservice.devices.radar.RadarState
import com.atrainingtracker.banalservice.devices.radar.RadarTarget
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import kotlin.math.abs

/**
 * Result of applying [RadarDisplayDropoutHoldSession.stabilize] to an incoming [RadarState].
 *
 * @property radarState Stabilized overlay state retaining briefly dropped moving targets within the
 *   `500 ms` RF hold window and/or indefinitely held dimmed stopped vehicles during rider standstill.
 * @property nextExpiryAtMs Earliest monotonic deadline (`ms`) at which any `500 ms` RF-dropout-held
 *   target expires, or `null` when zero timed dropout targets are held (standstill-held targets hold
 *   indefinitely without timer expiry until the rider resumes riding).
 * @property heldTargetIds Set of `targetId`s currently bridged across `<= 500 ms` RF reflection nulls.
 * @property standstillHeldTargetIds Set of `targetId`s currently retained as dimmed gray stopped
 *   markers (`ThreatLevel.NONE`, `approachSpeedMps = 0f`) while the rider is stopped (`REQ-TRK-110`).
 */
data class RadarDisplayDropoutHoldResult(
    val radarState: RadarState,
    val nextExpiryAtMs: Long? = null,
    val heldTargetIds: Set<Int> = emptySet(),
    val standstillHeldTargetIds: Set<Int> = emptySet()
)

/**
 * Pure-Kotlin per-target display dropout-hold (`ATT-10608`, `REQ-TRK-107`) and traffic-light
 * standstill stopped-vehicle hold (`ATT-10894`, `REQ-TRK-110`) session running strictly inside the
 * live UI overlay pipeline upstream of [RadarRangeLatchSession], [RadarThreatHysteresisSession],
 * [RadarPassOutExitSession], and [RadarLongitudinalCoastSession].
 *
 * Invariants:
 * - Bridges brief `1–3` frame (`<= 500 ms`) hardware RF reflection nulls without altering raw
 *   [com.atrainingtracker.banalservice.devices.radar.RadarWindowAggregator], audio alerts, or
 *   `.radar_raw.csv.gz` logging.
 * - While `isRiderStandstill == true`, retains tracked vehicles in `(2.0 m, 40.0 m]` with last
 *   observed `approachSpeedMps <= 4.0 m/s` indefinitely as non-threatening dimmed stopped targets
 *   (`ThreatLevel.NONE`, `approachSpeedMps = 0f`) when they vanish or drop to `ThreatLevel.NONE`.
 * - Never retains close overtakes (`<= 2.0 m`), fast passing vehicles (`> 4.0 m/s`), distant
 *   targets (`> 40.0 m`), or non-finite ranges/speeds as standstill ghosts.
 * - Clears standstill-held targets immediately on rider resume (`!isRiderStandstill`), disconnect
 *   (`connectionState != CONNECTED`), inactive overlay (`!isActive`), [reset], live reappearance
 *   of the same `targetId`, or spatial overlap by a live threat (`|Δrange| <= 3.5 m`, same lane / 1D).
 */
internal class RadarDisplayDropoutHoldSession(
    private val holdDurationMs: Long = DISPLAY_DROPOUT_HOLD_MS
) {
    private data class TrackedEntry(
        val target: RadarTarget,
        val lastSeenMs: Long
    )

    private data class HeldEntries(
        val targets: List<RadarTarget>,
        val ids: Set<Int>,
        val earliestExpiryAtMs: Long?
    )

    private var trackedById: LinkedHashMap<Int, TrackedEntry> = linkedMapOf()
    private val standstillHeldById: LinkedHashMap<Int, RadarTarget> = linkedMapOf()

    /** Clears all tracked, dropout-held, and standstill-held targets immediately. */
    fun reset() {
        trackedById.clear()
        standstillHeldById.clear()
    }

    /**
     * Stabilizes [radarState] at monotonic timestamp [nowMs], bridging transient per-target absences
     * up to [holdDurationMs] and retaining eligible stopped vehicles indefinitely while
     * [isRiderStandstill] is `true`.
     */
    fun stabilize(
        radarState: RadarState,
        nowMs: Long,
        isActive: Boolean = true,
        isRiderStandstill: Boolean = false
    ): RadarDisplayDropoutHoldResult {
        if (!isActive || radarState.connectionState != RadarConnectionState.CONNECTED) {
            reset()
            return RadarDisplayDropoutHoldResult(radarState = radarState, nextExpiryAtMs = null)
        }
        if (!isRiderStandstill) {
            standstillHeldById.clear()
        }

        val liveTargets = ArrayList<RadarTarget>(radarState.targets.size)
        val nextTracked = LinkedHashMap<Int, TrackedEntry>(radarState.targets.size + trackedById.size)
        ingestIncomingTargets(radarState.targets, nowMs, isRiderStandstill, liveTargets, nextTracked)
        val held = collectHeldAndStandstillEntries(liveTargets, nextTracked, nowMs, isRiderStandstill)
        trackedById = nextTracked

        return buildResult(radarState, liveTargets, held)
    }

    private fun ingestIncomingTargets(
        incomingTargets: List<RadarTarget>,
        nowMs: Long,
        isRiderStandstill: Boolean,
        liveTargets: MutableList<RadarTarget>,
        nextTracked: LinkedHashMap<Int, TrackedEntry>
    ) {
        for (target in incomingTargets) {
            val wasTracked = trackedById.containsKey(target.targetId) ||
                standstillHeldById.containsKey(target.targetId)
            val demoteToStandstill = isRiderStandstill &&
                target.threatLevel == ThreatLevel.NONE &&
                wasTracked &&
                isStandstillHoldEligible(target)
            if (demoteToStandstill) {
                standstillHeldById[target.targetId] = toStoppedMarkerTarget(target)
            } else {
                liveTargets.add(target)
                nextTracked[target.targetId] = TrackedEntry(target = target, lastSeenMs = nowMs)
                evictOverlappedStandstillTargets(target)
            }
        }
    }

    private fun evictOverlappedStandstillTargets(liveTarget: RadarTarget) {
        standstillHeldById.remove(liveTarget.targetId)
        if (standstillHeldById.isEmpty() || liveTarget.threatLevel == ThreatLevel.NONE) return
        val iterator = standstillHeldById.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (isSpatiallyOverlapped(liveTarget, entry.value)) {
                iterator.remove()
            }
        }
    }

    private fun collectHeldAndStandstillEntries(
        liveTargets: List<RadarTarget>,
        nextTracked: LinkedHashMap<Int, TrackedEntry>,
        nowMs: Long,
        isRiderStandstill: Boolean
    ): HeldEntries {
        val heldTargets = ArrayList<RadarTarget>()
        val heldIds = LinkedHashSet<Int>()
        var earliestExpiryAtMs: Long? = null

        for ((targetId, entry) in trackedById) {
            if (nextTracked.containsKey(targetId) || standstillHeldById.containsKey(targetId)) continue
            if (isRiderStandstill && isStandstillHoldEligible(entry.target)) {
                val stopped = toStoppedMarkerTarget(entry.target)
                if (!isOverlappedByAnyLiveThreat(stopped, liveTargets)) {
                    standstillHeldById[targetId] = stopped
                }
            } else if (shouldHoldEntry(targetId, entry, nextTracked, nowMs)) {
                nextTracked[targetId] = entry
                heldTargets.add(entry.target)
                heldIds.add(targetId)
                val expiryAtMs = safeAddDeadline(entry.lastSeenMs, holdDurationMs)
                if (earliestExpiryAtMs == null || expiryAtMs < earliestExpiryAtMs) {
                    earliestExpiryAtMs = expiryAtMs
                }
            }
        }
        return HeldEntries(targets = heldTargets, ids = heldIds, earliestExpiryAtMs = earliestExpiryAtMs)
    }

    private fun buildResult(
        radarState: RadarState,
        liveTargets: List<RadarTarget>,
        held: HeldEntries
    ): RadarDisplayDropoutHoldResult {
        val hasStandstill = standstillHeldById.isNotEmpty()
        if (held.targets.isEmpty() && !hasStandstill) {
            return RadarDisplayDropoutHoldResult(radarState = radarState, nextExpiryAtMs = null)
        }
        val activeTargets = ArrayList<RadarTarget>(liveTargets.size + held.targets.size).apply {
            addAll(liveTargets)
            addAll(held.targets)
        }
        val mergedTargets = ArrayList<RadarTarget>(activeTargets.size + standstillHeldById.size).apply {
            addAll(activeTargets)
            addAll(standstillHeldById.values)
        }
        val baseOverall = if (liveTargets.isNotEmpty()) radarState.overallThreatLevel else ThreatLevel.NONE
        return RadarDisplayDropoutHoldResult(
            radarState = radarState.copy(
                overallThreatLevel = resolveOverallThreatLevel(baseOverall, activeTargets),
                targets = mergedTargets
            ),
            nextExpiryAtMs = held.earliestExpiryAtMs,
            heldTargetIds = held.ids,
            standstillHeldTargetIds = if (hasStandstill) LinkedHashSet(standstillHeldById.keys) else emptySet()
        )
    }

    private fun shouldHoldEntry(
        targetId: Int,
        entry: TrackedEntry,
        nextTracked: Map<Int, TrackedEntry>,
        nowMs: Long
    ): Boolean {
        val elapsedMs = nowMs - entry.lastSeenMs
        return !nextTracked.containsKey(targetId) &&
            !shouldReleaseImmediately(entry.target) &&
            holdDurationMs > 0L &&
            elapsedMs in 0L until holdDurationMs
    }

    companion object {
        /**
         * Display dropout-hold window (`500 ms`): bridges all `1–2` frame RF reflection nulls
         * (`150–453 ms` in `2026-12-16_060629.radar_raw.csv.gz`) while keeping genuine departures
         * capped at `<= 500 ms`.
         */
        const val DISPLAY_DROPOUT_HOLD_MS = 500L

        /**
         * Close-overtake immediate-release range (`2.0 m`): targets disappearing at `<= 0 m` or
         * `<= 2.0 m` while actively closing (`approachSpeedMps > 0`) are released with `0 ms` hold.
         */
        const val IMMEDIATE_PASS_RELEASE_RANGE_METERS = 2.0f

        /** Strict lower bound (`> 2.0 m`) excluding close overtakes from standstill hold (`REQ-TRK-110.2`). */
        const val STANDSTILL_MIN_RANGE_METERS = 2.0f

        /** Inclusive upper bound (`<= 40.0 m`) excluding distant clutter from standstill hold (`REQ-TRK-110.2`). */
        const val STANDSTILL_MAX_RANGE_METERS = 40.0f

        /** Inclusive maximum approach speed (`<= 4.0 m/s`) for slowing/stopping vehicles (`REQ-TRK-110.2`). */
        const val STANDSTILL_MAX_APPROACH_SPEED_MPS = 4.0f

        /** Longitudinal overlap tolerance (`3.5 m`) for evicting a standstill ghost on live ID reassignment. */
        const val STANDSTILL_OVERLAP_RANGE_TOLERANCE_METERS = 3.5f

        /** Lateral overlap tolerance (`1.8 m`) for same-lane ghost eviction when 2D lateral data is present. */
        const val STANDSTILL_OVERLAP_LATERAL_TOLERANCE_METERS = 1.8f

        /**
         * Returns `true` when a disappearing [target] must bypass dropout hold immediately
         * (`0 ms` lag) because it already passed the rider, is closing inside `<= 2.0 m`, or has
         * non-finite distance telemetry.
         */
        fun shouldReleaseImmediately(target: RadarTarget): Boolean =
            !target.rangeMeters.isFinite() ||
                target.rangeMeters <= 0.0f ||
                (target.rangeMeters <= IMMEDIATE_PASS_RELEASE_RANGE_METERS &&
                    target.approachSpeedMps.isFinite() &&
                    target.approachSpeedMps > 0.0f)

        /**
         * Returns `true` strictly when [target] qualifies for dimmed traffic-light standstill hold:
         * finite `rangeMeters` in `(2.0 m, 40.0 m]` and finite `approachSpeedMps <= 4.0 m/s` (`REQ-TRK-110.2`).
         */
        fun isStandstillHoldEligible(target: RadarTarget): Boolean =
            target.rangeMeters.isFinite() &&
                target.rangeMeters > STANDSTILL_MIN_RANGE_METERS &&
                target.rangeMeters <= STANDSTILL_MAX_RANGE_METERS &&
                target.approachSpeedMps.isFinite() &&
                target.approachSpeedMps <= STANDSTILL_MAX_APPROACH_SPEED_MPS

        /**
         * Returns `true` when an incoming live threat [liveTarget] spatially overlaps [heldTarget]
         * (`|Δrange| <= 3.5 m`, and either 1D or `|Δlat| <= 1.8 m`), evicting the dimmed ghost
         * immediately on RearVue 820 ID reassignment (`REQ-TRK-110.3`).
         */
        fun isSpatiallyOverlapped(liveTarget: RadarTarget, heldTarget: RadarTarget): Boolean {
            val withinRange = liveTarget.rangeMeters.isFinite() &&
                heldTarget.rangeMeters.isFinite() &&
                abs(liveTarget.rangeMeters - heldTarget.rangeMeters) <= STANDSTILL_OVERLAP_RANGE_TOLERANCE_METERS
            if (!withinRange) return false
            val liveLat = liveTarget.lateralOffsetMeters?.takeIf { it.isFinite() }
            val heldLat = heldTarget.lateralOffsetMeters?.takeIf { it.isFinite() }
            return liveLat == null || heldLat == null ||
                abs(liveLat - heldLat) <= STANDSTILL_OVERLAP_LATERAL_TOLERANCE_METERS
        }

        private fun isOverlappedByAnyLiveThreat(
            stopped: RadarTarget,
            liveTargets: List<RadarTarget>
        ): Boolean = liveTargets.any { live ->
            live.threatLevel != ThreatLevel.NONE && isSpatiallyOverlapped(live, stopped)
        }

        private fun toStoppedMarkerTarget(target: RadarTarget): RadarTarget =
            target.copy(threatLevel = ThreatLevel.NONE, approachSpeedMps = 0.0f)

        private fun safeAddDeadline(lastSeenMs: Long, holdDurationMs: Long): Long =
            if (lastSeenMs > Long.MAX_VALUE - holdDurationMs) Long.MAX_VALUE else lastSeenMs + holdDurationMs

        private fun resolveOverallThreatLevel(
            incomingOverall: ThreatLevel,
            activeTargets: List<RadarTarget>
        ): ThreatLevel {
            var resolved = incomingOverall
            for (target in activeTargets) {
                resolved = higherThreat(resolved, target.threatLevel)
            }
            return resolved
        }

        private fun higherThreat(a: ThreatLevel, b: ThreatLevel): ThreatLevel = when {
            a == ThreatLevel.FAST_APPROACHING || b == ThreatLevel.FAST_APPROACHING -> ThreatLevel.FAST_APPROACHING
            a == ThreatLevel.APPROACHING || b == ThreatLevel.APPROACHING -> ThreatLevel.APPROACHING
            else -> ThreatLevel.NONE
        }
    }
}
