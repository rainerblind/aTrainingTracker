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

/**
 * Result of applying [RadarDisplayDropoutHoldSession.stabilize] to an incoming [RadarState].
 *
 * @property radarState Stabilized overlay state retaining briefly dropped targets within the hold window.
 * @property nextExpiryAtMs Earliest monotonic deadline (`ms`) at which any currently held target expires,
 *   or `null` when zero targets are being held (used by Compose `LaunchedEffect` for timer-safe expiry).
 * @property heldTargetIds Set of `targetId`s currently bridged from prior frames (absent in incoming frame).
 */
data class RadarDisplayDropoutHoldResult(
    val radarState: RadarState,
    val nextExpiryAtMs: Long? = null,
    val heldTargetIds: Set<Int> = emptySet()
)

/**
 * Pure-Kotlin per-target display dropout-hold session (`ATT-10608`, `REQ-TRK-107`) running strictly
 * inside the live UI overlay pipeline upstream of [RadarRangeLatchSession],
 * [RadarThreatHysteresisSession], and [RadarPassOutExitSession].
 *
 * Bridges brief `1–3` frame (`<= 500 ms`) hardware RF reflection nulls (such as RearVue 820 empty
 * `02 xx` idle blips observed in `2026-12-16_060629.radar_raw.csv.gz`) without altering raw
 * [com.atrainingtracker.banalservice.devices.radar.RadarWindowAggregator], audio alerts, or
 * `.radar_raw.csv.gz` logging.
 *
 * Invariants:
 * - Immediate `0 ms` release on real close overtakes (`rangeMeters <= 0.0f` or
 *   `rangeMeters <= 2.0f && approachSpeedMps > 0.0f`) so the `250 ms` pass-out glide starts with zero lag.
 * - Immediate `0 ms` clear on disconnect (`connectionState != CONNECTED`) or inactive overlay.
 * - Fail-safe immediate expiry on backward clock jumps (`nowMs < lastSeenMs`) or non-finite ranges.
 * - Deterministic [RadarDisplayDropoutHoldResult.nextExpiryAtMs] emission so Compose expires held
 *   targets cleanly even if zero further radar frames arrive (zero stuck ghost vehicles).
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

    /** Clears all tracked and held targets immediately. */
    fun reset() {
        trackedById.clear()
    }

    /**
     * Stabilizes [radarState] at monotonic timestamp [nowMs], bridging transient per-target absences
     * up to [holdDurationMs] while immediately releasing close overtakes, disconnects, or inactive overlays.
     */
    fun stabilize(
        radarState: RadarState,
        nowMs: Long,
        isActive: Boolean = true
    ): RadarDisplayDropoutHoldResult {
        if (!isActive || radarState.connectionState != RadarConnectionState.CONNECTED) {
            reset()
            return RadarDisplayDropoutHoldResult(radarState = radarState, nextExpiryAtMs = null)
        }

        val nextTracked = LinkedHashMap<Int, TrackedEntry>(radarState.targets.size + trackedById.size)
        for (target in radarState.targets) {
            nextTracked[target.targetId] = TrackedEntry(target = target, lastSeenMs = nowMs)
        }

        val held = collectHeldEntries(nextTracked, nowMs)
        trackedById = nextTracked

        return if (held.targets.isEmpty()) {
            RadarDisplayDropoutHoldResult(radarState = radarState, nextExpiryAtMs = null)
        } else {
            val mergedTargets = ArrayList<RadarTarget>(radarState.targets.size + held.targets.size).apply {
                addAll(radarState.targets)
                addAll(held.targets)
            }
            RadarDisplayDropoutHoldResult(
                radarState = radarState.copy(
                    overallThreatLevel = resolveOverallThreatLevel(radarState.overallThreatLevel, mergedTargets),
                    targets = mergedTargets
                ),
                nextExpiryAtMs = held.earliestExpiryAtMs,
                heldTargetIds = held.ids
            )
        }
    }

    private fun collectHeldEntries(
        nextTracked: LinkedHashMap<Int, TrackedEntry>,
        nowMs: Long
    ): HeldEntries {
        val heldTargets = ArrayList<RadarTarget>()
        val heldIds = LinkedHashSet<Int>()
        var earliestExpiryAtMs: Long? = null

        for ((targetId, entry) in trackedById) {
            if (shouldHoldEntry(targetId, entry, nextTracked, nowMs)) {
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

        private fun safeAddDeadline(lastSeenMs: Long, holdDurationMs: Long): Long =
            if (lastSeenMs > Long.MAX_VALUE - holdDurationMs) Long.MAX_VALUE else lastSeenMs + holdDurationMs

        private fun resolveOverallThreatLevel(
            incomingOverall: ThreatLevel,
            mergedTargets: List<RadarTarget>
        ): ThreatLevel {
            var resolved = incomingOverall
            for (target in mergedTargets) {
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
