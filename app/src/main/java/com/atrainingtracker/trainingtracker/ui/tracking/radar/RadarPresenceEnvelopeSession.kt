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

import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import com.atrainingtracker.banalservice.devices.radar.LaneState
import com.atrainingtracker.banalservice.devices.radar.RadarState
import com.atrainingtracker.banalservice.devices.radar.RadarTarget
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Draw-phase alpha probe semantics key allowing deterministic Compose UI verification of live
 * presence opacity without causing per-frame semantics invalidations during production rendering
 * (`ATT-10926`, `REQ-TRK-112.1`).
 */
internal val RadarMarkerPresenceAlphaProviderKey =
    SemanticsPropertyKey<() -> Float>("RadarMarkerPresenceAlphaProvider")
internal var SemanticsPropertyReceiver.radarMarkerPresenceAlphaProvider by RadarMarkerPresenceAlphaProviderKey

/**
 * Frozen-position visual memory ghost for a radar vehicle fading out over `~2.5 s` after either
 * a non-overtaking departure past the `500 ms` dropout hold (`1.0f -> 0.0f`) or rider resume from
 * a traffic-light standstill (`0.45f -> 0.0f`) (`ATT-10926`, `REQ-TRK-112.3`, `REQ-TRK-112.5`).
 *
 * Strictly visual UI memory: never feeds `hasActiveThreats`, `overallThreatLevel`,
 * `RadarStatusBadgePill`, `RadarAlertManager`, `SmartRadarLightEngine`, or `RadarWindowAggregator`.
 */
data class RadarFadingGhostTarget(
    val target: RadarTarget,
    val frozenRangeMeters: Float,
    val maxRangeMeters: Float,
    val has2DLateralData: Boolean,
    val ghostId: Long,
    val startAlpha: Float,
    val startMs: Long,
    val durationMs: Long,
    val isStandstillGhost: Boolean = false
) {
    val endMs: Long
        get() = if (startMs > Long.MAX_VALUE - durationMs) Long.MAX_VALUE else startMs + durationMs
}

/**
 * Pure-Kotlin per-target display presence / confidence envelope session running strictly inside
 * the live UI radar overlay pipeline (`ATT-10926`, `REQ-TRK-112`).
 */
class RadarPresenceEnvelopeSession {

    private data class ActiveAlphaEnvelope(
        val startAlpha: Float,
        val targetAlpha: Float,
        val startMs: Long,
        val endMs: Long,
        val isStandstill: Boolean
    ) {
        fun evaluateAt(nowMs: Long): Float = when {
            endMs <= startMs || nowMs >= endMs -> targetAlpha
            nowMs <= startMs -> startAlpha
            else -> {
                val progress = ((nowMs - startMs).toFloat() / (endMs - startMs).toFloat()).coerceIn(0.0f, 1.0f)
                (startAlpha + progress * (targetAlpha - startAlpha)).coerceIn(0.0f, 1.0f)
            }
        }

        fun isAnimatingAt(nowMs: Long): Boolean = endMs > startMs && nowMs < endMs
    }

    private data class PreviousTrackedEntry(
        val target: RadarTarget,
        val wasStandstill: Boolean,
        val maxRangeMeters: Float,
        val has2DLateralData: Boolean
    )

    private var activeEnvelopes: LinkedHashMap<Int, ActiveAlphaEnvelope> = linkedMapOf()
    private var previousTracked: LinkedHashMap<Int, PreviousTrackedEntry> = linkedMapOf()
    private val fadingGhosts: LinkedHashMap<Long, RadarFadingGhostTarget> = linkedMapOf()
    private var nextGhostId: Long = 0L

    var currentFrameClockMs: Long = 0L
        private set

    /** Clears all active envelopes, prior target memory, and fading ghosts immediately (`0 ms`). */
    fun reset() {
        activeEnvelopes.clear()
        previousTracked.clear()
        fadingGhosts.clear()
    }

    /** Advances the session-local monotonic frame clock synchronized with `withFrameNanos`. */
    fun setFrameClockMs(nextClockMs: Long) {
        if (nextClockMs > currentFrameClockMs) {
            currentFrameClockMs = nextClockMs
        }
    }

    /**
     * Ingests stabilized [radarState] targets at monotonic [nowMs], updating active fade-in
     * envelopes, absorbing spatially overlapping ghosts on corner re-emergence, and spawning
     * frozen-position fade-out ghosts for non-overtaking departures and standstill releases.
     */
    @Suppress("LongParameterList")
    fun ingest(
        radarState: RadarState,
        standstillHeldTargetIds: Set<Int> = emptySet(),
        maxRangeMeters: Float = RadarOverlayMath.MAX_RADAR_RANGE_METERS,
        has2DLateralData: Boolean = false,
        isConnectedAndActive: Boolean = true,
        isSmartOverlay: Boolean = true,
        isSharpRiderTurn: Boolean = false,
        nowMs: Long = currentFrameClockMs,
        rangeResolver: (targetId: Int, fallbackRangeMeters: Float) -> Float = { _, fallback -> fallback }
    ) {
        if (!isConnectedAndActive) {
            reset()
            return
        }
        pruneExpiredGhosts(nowMs)

        val incomingTargets = radarState.targets
        val incomingById = incomingTargets.associateByTo(LinkedHashMap(incomingTargets.size)) { it.targetId }
        val liveIncoming = incomingTargets.filter { it.targetId !in standstillHeldTargetIds }
        val absorbedAlphaByLiveId = absorbOverlappingGhosts(liveIncoming, nowMs)
        val absorbedPrevIds = absorbDisappearingByLiveOverlap(
            liveIncoming = liveIncoming,
            incomingById = incomingById,
            nowMs = nowMs,
            rangeResolver = rangeResolver,
            absorbedAlphaByLiveId = absorbedAlphaByLiveId
        )

        spawnFadeOutGhostsForDeparted(
            incomingById = incomingById,
            absorbedPrevIds = absorbedPrevIds,
            isSmartOverlay = isSmartOverlay,
            isSharpRiderTurn = isSharpRiderTurn,
            nowMs = nowMs,
            rangeResolver = rangeResolver
        )
        rebuildActiveEnvelopesAndPrevious(
            incomingTargets = incomingTargets,
            standstillHeldTargetIds = standstillHeldTargetIds,
            absorbedAlphaByLiveId = absorbedAlphaByLiveId,
            maxRangeMeters = maxRangeMeters,
            has2DLateralData = has2DLateralData,
            nowMs = nowMs
        )
    }

    /** Returns current un-expired fading-out visual ghosts in insertion order. */
    fun currentFadingGhosts(): List<RadarFadingGhostTarget> =
        if (fadingGhosts.isEmpty()) emptyList() else fadingGhosts.values.toList()

    /**
     * Removes any fading-out ghosts whose fade deadline has elapsed at [nowMs].
     * Returns `true` strictly when one or more ghosts were removed (triggering one-shot UI unmount).
     */
    fun pruneExpiredGhosts(nowMs: Long): Boolean {
        if (fadingGhosts.isEmpty()) return false
        var removed = false
        val iterator = fadingGhosts.entries.iterator()
        while (iterator.hasNext()) {
            if (nowMs >= iterator.next().value.endMs) {
                iterator.remove()
                removed = true
            }
        }
        return removed
    }

    /** Returns `true` strictly while any active target is ramping or any fading ghost remains live. */
    fun hasActiveAnimationAt(nowMs: Long): Boolean =
        activeEnvelopes.values.any { it.isAnimatingAt(nowMs) } ||
            fadingGhosts.values.any { nowMs < it.endMs }

    /** Evaluates current draw-phase opacity for an active [targetId] at [nowMs]. */
    fun evaluateActiveAlpha(
        targetId: Int,
        isStandstillHeld: Boolean = false,
        nowMs: Long = currentFrameClockMs
    ): Float = activeEnvelopes[targetId]?.evaluateAt(nowMs)
        ?: if (isStandstillHeld) RADAR_STANDSTILL_MARKER_ALPHA else FULL_PRESENCE_ALPHA

    /** Evaluates current draw-phase opacity for a fading-out [ghost] at [nowMs]. */
    fun evaluateGhostAlpha(
        ghost: RadarFadingGhostTarget,
        nowMs: Long = currentFrameClockMs
    ): Float = when {
        ghost.durationMs <= 0L || nowMs >= ghost.endMs -> 0.0f
        nowMs <= ghost.startMs -> ghost.startAlpha.coerceIn(0.0f, 1.0f)
        else -> {
            val progress = ((nowMs - ghost.startMs).toFloat() / ghost.durationMs.toFloat()).coerceIn(0.0f, 1.0f)
            (ghost.startAlpha * (1.0f - progress)).coerceIn(0.0f, 1.0f)
        }
    }

    private fun absorbOverlappingGhosts(
        liveIncoming: List<RadarTarget>,
        nowMs: Long
    ): HashMap<Int, Float> {
        val absorbed = HashMap<Int, Float>()
        if (fadingGhosts.isEmpty() || liveIncoming.isEmpty()) return absorbed
        // Pass 1: Exact targetId matches take highest priority before any spatial handoff.
        for (live in liveIncoming) {
            absorbGhostsMatching(live.targetId, nowMs, absorbed) { it.target.targetId == live.targetId }
        }
        // Pass 2: Newly appearing targets claim remaining ghosts by closest spatial match.
        val newLiveTargets = liveIncoming.filter { !previousTracked.containsKey(it.targetId) }
        absorbGhostsForNewTargetsByProximity(newLiveTargets, nowMs, absorbed)
        // Pass 3: Already-tracked targets evict any remaining overlapping ghosts (preventing stacking).
        for (live in liveIncoming) {
            if (previousTracked.containsKey(live.targetId)) {
                absorbGhostsMatching(live.targetId, nowMs, absorbed) { overlapsGhost(live, it) }
            }
        }
        return absorbed
    }

    private fun absorbGhostsMatching(
        liveTargetId: Int,
        nowMs: Long,
        absorbed: MutableMap<Int, Float>,
        predicate: (RadarFadingGhostTarget) -> Boolean
    ) {
        val iterator = fadingGhosts.entries.iterator()
        while (iterator.hasNext()) {
            val ghost = iterator.next().value
            if (predicate(ghost)) {
                val alpha = evaluateGhostAlpha(ghost, nowMs)
                val existing = absorbed[liveTargetId]
                if (existing == null || alpha > existing) absorbed[liveTargetId] = alpha
                iterator.remove()
            }
        }
    }

    private fun absorbGhostsForNewTargetsByProximity(
        newLiveTargets: List<RadarTarget>,
        nowMs: Long,
        absorbed: MutableMap<Int, Float>
    ) {
        if (fadingGhosts.isEmpty() || newLiveTargets.isEmpty()) return
        val iterator = fadingGhosts.entries.iterator()
        while (iterator.hasNext()) {
            val ghost = iterator.next().value
            val closestLive = newLiveTargets
                .filter { overlapsGhost(it, ghost) }
                .minByOrNull { spatialDistanceMetric(it, ghost.frozenRangeMeters, ghost.target.lateralOffsetMeters) }
            if (closestLive != null) {
                val alpha = evaluateGhostAlpha(ghost, nowMs)
                val existing = absorbed[closestLive.targetId]
                if (existing == null || alpha > existing) absorbed[closestLive.targetId] = alpha
                iterator.remove()
            }
        }
    }

    private fun overlapsGhost(live: RadarTarget, ghost: RadarFadingGhostTarget): Boolean =
        isSpatiallyOverlappingGhost(
            liveTarget = live,
            ghostRangeMeters = ghost.frozenRangeMeters,
            ghostLateralOffsetMeters = ghost.target.lateralOffsetMeters,
            ghostLaneState = ghost.target.laneState
        )

    private fun spatialDistanceMetric(
        live: RadarTarget,
        ghostRangeMeters: Float,
        ghostLateralOffsetMeters: Float?
    ): Float {
        val dRange = abs(live.rangeMeters - ghostRangeMeters)
        val liveLat = live.lateralOffsetMeters?.takeIf { it.isFinite() }
        val ghostLat = ghostLateralOffsetMeters?.takeIf { it.isFinite() }
        val dLat = if (liveLat != null && ghostLat != null) abs(liveLat - ghostLat) else 0.0f
        return dRange + dLat
    }

    private fun absorbDisappearingByLiveOverlap(
        liveIncoming: List<RadarTarget>,
        incomingById: Map<Int, RadarTarget>,
        nowMs: Long,
        rangeResolver: (Int, Float) -> Float,
        absorbedAlphaByLiveId: MutableMap<Int, Float>
    ): HashSet<Int> {
        val absorbedPrevIds = HashSet<Int>()
        val newLiveTargets = liveIncoming.filter { !previousTracked.containsKey(it.targetId) }
        if (previousTracked.isEmpty() || newLiveTargets.isEmpty()) return absorbedPrevIds
        for ((prevId, prev) in previousTracked) {
            if (incomingById.containsKey(prevId)) continue
            val prevRange = resolveFrozenRange(prevId, prev, rangeResolver)
            val matchedLive = findOverlappingNewLiveTarget(newLiveTargets, prev, prevRange)
            if (matchedLive != null) {
                recordAbsorbedAlpha(prevId, prev, matchedLive.targetId, nowMs, absorbedAlphaByLiveId)
                absorbedPrevIds.add(prevId)
            }
        }
        return absorbedPrevIds
    }

    private fun findOverlappingNewLiveTarget(
        newLiveTargets: List<RadarTarget>,
        prev: PreviousTrackedEntry,
        prevRange: Float
    ): RadarTarget? = newLiveTargets
        .filter { live ->
            isSpatiallyOverlappingGhost(
                liveTarget = live,
                ghostRangeMeters = prevRange,
                ghostLateralOffsetMeters = prev.target.lateralOffsetMeters,
                ghostLaneState = prev.target.laneState
            )
        }
        .minByOrNull { spatialDistanceMetric(it, prevRange, prev.target.lateralOffsetMeters) }

    private fun recordAbsorbedAlpha(
        prevId: Int,
        prev: PreviousTrackedEntry,
        liveTargetId: Int,
        nowMs: Long,
        absorbedAlphaByLiveId: MutableMap<Int, Float>
    ) {
        val prevAlpha = activeEnvelopes[prevId]?.evaluateAt(nowMs)
            ?: if (prev.wasStandstill) RADAR_STANDSTILL_MARKER_ALPHA else FULL_PRESENCE_ALPHA
        val existing = absorbedAlphaByLiveId[liveTargetId]
        if (existing == null || prevAlpha > existing) {
            absorbedAlphaByLiveId[liveTargetId] = prevAlpha
        }
    }

    @Suppress("LongParameterList")
    private fun spawnFadeOutGhostsForDeparted(
        incomingById: Map<Int, RadarTarget>,
        absorbedPrevIds: Set<Int>,
        isSmartOverlay: Boolean,
        isSharpRiderTurn: Boolean,
        nowMs: Long,
        rangeResolver: (Int, Float) -> Float
    ) {
        for ((prevId, prev) in previousTracked) {
            if (!incomingById.containsKey(prevId) && prevId !in absorbedPrevIds) {
                spawnGhostForDepartedEntry(prevId, prev, isSmartOverlay, isSharpRiderTurn, nowMs, rangeResolver)
            }
        }
    }

    @Suppress("LongParameterList")
    private fun spawnGhostForDepartedEntry(
        prevId: Int,
        prev: PreviousTrackedEntry,
        isSmartOverlay: Boolean,
        isSharpRiderTurn: Boolean,
        nowMs: Long,
        rangeResolver: (Int, Float) -> Float
    ) {
        if (prev.wasStandstill) {
            val frozenRange = prev.target.rangeMeters.takeIf { it.isFinite() }?.coerceAtLeast(0.0f) ?: 0.0f
            addGhost(
                prev.target.copy(approachSpeedMps = 0.0f),
                frozenRange,
                prev,
                RADAR_STANDSTILL_MARKER_ALPHA,
                nowMs,
                isStandstillGhost = true
            )
            return
        }
        val exitStyle = RadarOverlayExitMath.resolveSmartOverlayExitStyle(prev.target, isSharpRiderTurn)
        val shouldFadeOut = if (isSmartOverlay) {
            exitStyle == RadarExitStyle.NONE
        } else {
            exitStyle != RadarExitStyle.PASS_OUT_TOP
        }
        val startAlpha = (activeEnvelopes[prevId]?.evaluateAt(nowMs) ?: FULL_PRESENCE_ALPHA).coerceIn(0.0f, 1.0f)
        if (shouldFadeOut && startAlpha > MIN_VISIBLE_GHOST_ALPHA) {
            val frozenRange = resolveFrozenRange(prevId, prev, rangeResolver)
            val frozenTarget = prev.target.copy(rangeMeters = frozenRange, approachSpeedMps = 0.0f)
            addGhost(frozenTarget, frozenRange, prev, startAlpha, nowMs, false)
        }
    }

    @Suppress("LongParameterList")
    private fun addGhost(
        target: RadarTarget,
        frozenRange: Float,
        prev: PreviousTrackedEntry,
        startAlpha: Float,
        nowMs: Long,
        isStandstillGhost: Boolean
    ) {
        val ghostId = ++nextGhostId
        fadingGhosts[ghostId] = RadarFadingGhostTarget(
            target = target,
            frozenRangeMeters = frozenRange,
            maxRangeMeters = prev.maxRangeMeters,
            has2DLateralData = prev.has2DLateralData,
            ghostId = ghostId,
            startAlpha = startAlpha,
            startMs = nowMs,
            durationMs = FADE_OUT_DURATION_MS,
            isStandstillGhost = isStandstillGhost
        )
    }

    @Suppress("LongParameterList")
    private fun rebuildActiveEnvelopesAndPrevious(
        incomingTargets: List<RadarTarget>,
        standstillHeldTargetIds: Set<Int>,
        absorbedAlphaByLiveId: Map<Int, Float>,
        maxRangeMeters: Float,
        has2DLateralData: Boolean,
        nowMs: Long
    ) {
        val nextEnvelopes = LinkedHashMap<Int, ActiveAlphaEnvelope>(incomingTargets.size)
        val nextPrevious = LinkedHashMap<Int, PreviousTrackedEntry>(incomingTargets.size)
        for (target in incomingTargets) {
            val isStandstill = target.targetId in standstillHeldTargetIds
            nextEnvelopes[target.targetId] = stepActiveEnvelope(
                target = target,
                isStandstill = isStandstill,
                existing = activeEnvelopes[target.targetId],
                absorbedAlpha = absorbedAlphaByLiveId[target.targetId],
                nowMs = nowMs
            )
            nextPrevious[target.targetId] = PreviousTrackedEntry(
                target = target,
                wasStandstill = isStandstill,
                maxRangeMeters = maxRangeMeters,
                has2DLateralData = has2DLateralData
            )
        }
        activeEnvelopes = nextEnvelopes
        previousTracked = nextPrevious
    }

    private fun stepActiveEnvelope(
        target: RadarTarget,
        isStandstill: Boolean,
        existing: ActiveAlphaEnvelope?,
        absorbedAlpha: Float?,
        nowMs: Long
    ): ActiveAlphaEnvelope = when {
        isStandstill -> ActiveAlphaEnvelope(
            startAlpha = RADAR_STANDSTILL_MARKER_ALPHA,
            targetAlpha = RADAR_STANDSTILL_MARKER_ALPHA,
            startMs = nowMs,
            endMs = nowMs,
            isStandstill = true
        )
        existing == null || existing.isStandstill -> {
            val fullFadeInMs = calculateFadeInDurationMs(target.rangeMeters, target.approachSpeedMps)
            val baseStart = when {
                existing?.isStandstill == true -> RADAR_STANDSTILL_MARKER_ALPHA
                absorbedAlpha != null -> maxOf(INITIAL_APPEARANCE_ALPHA, absorbedAlpha.coerceIn(0.0f, 1.0f))
                else -> INITIAL_APPEARANCE_ALPHA
            }
            createRampEnvelope(baseStart, fullFadeInMs, nowMs)
        }
        else -> advanceLiveEnvelope(target, existing, nowMs)
    }

    private fun advanceLiveEnvelope(
        target: RadarTarget,
        existing: ActiveAlphaEnvelope,
        nowMs: Long
    ): ActiveAlphaEnvelope {
        val currentAlpha = existing.evaluateAt(nowMs)
        return if (currentAlpha >= FULL_PRESENCE_ALPHA - ALPHA_SETTLE_EPSILON) {
            ActiveAlphaEnvelope(FULL_PRESENCE_ALPHA, FULL_PRESENCE_ALPHA, nowMs, nowMs, isStandstill = false)
        } else {
            val fullFadeInMs = calculateFadeInDurationMs(target.rangeMeters, target.approachSpeedMps)
            val candidate = createRampEnvelope(currentAlpha, fullFadeInMs, nowMs)
            if (candidate.endMs < existing.endMs) candidate else existing
        }
    }

    private fun createRampEnvelope(
        startAlpha: Float,
        fullFadeInMs: Long,
        nowMs: Long
    ): ActiveAlphaEnvelope {
        val clampedStart = startAlpha.coerceIn(0.0f, FULL_PRESENCE_ALPHA)
        return if (clampedStart >= FULL_PRESENCE_ALPHA - ALPHA_SETTLE_EPSILON) {
            ActiveAlphaEnvelope(FULL_PRESENCE_ALPHA, FULL_PRESENCE_ALPHA, nowMs, nowMs, isStandstill = false)
        } else {
            val remainingFraction =
                (FULL_PRESENCE_ALPHA - clampedStart) / (FULL_PRESENCE_ALPHA - INITIAL_APPEARANCE_ALPHA)
            val scaledDurationMs = (fullFadeInMs.toDouble() * remainingFraction.coerceIn(0.0f, 1.0f))
                .roundToLong()
                .coerceAtLeast(1L)
            ActiveAlphaEnvelope(
                startAlpha = clampedStart,
                targetAlpha = FULL_PRESENCE_ALPHA,
                startMs = nowMs,
                endMs = safeAddMs(nowMs, scaledDurationMs),
                isStandstill = false
            )
        }
    }

    private fun resolveFrozenRange(
        targetId: Int,
        entry: PreviousTrackedEntry,
        rangeResolver: (Int, Float) -> Float
    ): Float {
        val resolved = if (entry.wasStandstill) {
            entry.target.rangeMeters
        } else {
            rangeResolver(targetId, entry.target.rangeMeters)
        }
        return if (resolved.isFinite()) resolved.coerceAtLeast(0.0f) else 0.0f
    }

    companion object {
        /** Daylight-legible initial opacity floor when a new radar track appears (`REQ-TRK-112.1`). */
        const val INITIAL_APPEARANCE_ALPHA = 0.25f

        /** Crisp steady-state opacity for established active radar threats (`REQ-TRK-112.1`). */
        const val FULL_PRESENCE_ALPHA = 1.0f

        /** Standard human-glance fade-in duration (`2.5 s`, `REQ-TRK-112.1`). */
        const val STANDARD_FADE_IN_DURATION_MS = 2_500L

        /** Minimum safety-compressed fade-in duration (`200 ms`) for urgent close/fast arrivals (`REQ-TRK-112.2`). */
        const val MIN_SAFETY_FADE_IN_DURATION_MS = 200L

        /** Standard human-glance frozen-distance fade-out duration (`2.5 s`, `REQ-TRK-112.3`, `REQ-TRK-112.5`). */
        const val FADE_OUT_DURATION_MS = 2_500L

        /** Fraction of Time-To-Pass (`30%`) budgeted for fade-in (`REQ-TRK-112.2`). */
        const val TTC_SAFETY_RAMP_FRACTION = 0.30f

        /** Immediate close-range floor (`<= 8.0 m`) enforcing minimum `200 ms` safety ramp (`REQ-TRK-112.2`). */
        const val URGENT_CLOSE_RANGE_METERS = 8.0f

        /** Proximity compression upper bound (`35.0 m`); beyond `35 m`, TTC governs ramp speed (`REQ-TRK-112.2`). */
        const val PROXIMITY_COMPRESSION_MAX_RANGE_METERS = 35.0f

        /** Longitudinal spatial handoff tolerance (`6.0 m`) for absorbing fading ghosts on corner re-emergence. */
        const val GHOST_HANDOFF_RANGE_TOLERANCE_METERS = 6.0f

        /** Lateral spatial handoff tolerance (`1.8 m`) matching same-lane overlap geometry. */
        const val GHOST_HANDOFF_LATERAL_TOLERANCE_METERS = 1.8f

        private const val MS_PER_SECOND_DOUBLE = 1_000.0
        private const val ALPHA_SETTLE_EPSILON = 0.001f
        private const val MIN_VISIBLE_GHOST_ALPHA = 0.01f

        /**
         * Computes the effective fade-in duration (`200 ms .. 2_500 ms`) from [rangeMeters] and
         * [approachSpeedMps] (`REQ-TRK-112.1`, `REQ-TRK-112.2`).
         */
        fun calculateFadeInDurationMs(
            rangeMeters: Float,
            approachSpeedMps: Float
        ): Long {
            if (!rangeMeters.isFinite() || rangeMeters <= URGENT_CLOSE_RANGE_METERS) {
                return MIN_SAFETY_FADE_IN_DURATION_MS
            }
            val proximityDurationMs = if (rangeMeters >= PROXIMITY_COMPRESSION_MAX_RANGE_METERS) {
                STANDARD_FADE_IN_DURATION_MS
            } else {
                val span = PROXIMITY_COMPRESSION_MAX_RANGE_METERS - URGENT_CLOSE_RANGE_METERS
                val frac = ((rangeMeters - URGENT_CLOSE_RANGE_METERS) / span).coerceIn(0.0f, 1.0f)
                val delta = STANDARD_FADE_IN_DURATION_MS - MIN_SAFETY_FADE_IN_DURATION_MS
                MIN_SAFETY_FADE_IN_DURATION_MS + (frac * delta).roundToLong()
            }
            val ttcDurationMs = if (approachSpeedMps.isFinite() && approachSpeedMps > 0.0f) {
                val ttcSec = rangeMeters.toDouble() / approachSpeedMps.toDouble()
                (ttcSec * TTC_SAFETY_RAMP_FRACTION.toDouble() * MS_PER_SECOND_DOUBLE)
                    .roundToLong()
                    .coerceIn(MIN_SAFETY_FADE_IN_DURATION_MS, STANDARD_FADE_IN_DURATION_MS)
            } else {
                STANDARD_FADE_IN_DURATION_MS
            }
            return minOf(proximityDurationMs, ttcDurationMs)
                .coerceIn(MIN_SAFETY_FADE_IN_DURATION_MS, STANDARD_FADE_IN_DURATION_MS)
        }

        /**
         * Returns `true` when an incoming live [liveTarget] spatially overlaps a fading ghost at
         * [ghostRangeMeters] / [ghostLateralOffsetMeters] / [ghostLaneState] (`REQ-TRK-112.4`).
         */
        fun isSpatiallyOverlappingGhost(
            liveTarget: RadarTarget,
            ghostRangeMeters: Float,
            ghostLateralOffsetMeters: Float?,
            ghostLaneState: LaneState
        ): Boolean {
            val withinRange = liveTarget.rangeMeters.isFinite() &&
                ghostRangeMeters.isFinite() &&
                abs(liveTarget.rangeMeters - ghostRangeMeters) <= GHOST_HANDOFF_RANGE_TOLERANCE_METERS
            val liveLat = liveTarget.lateralOffsetMeters?.takeIf { it.isFinite() }
            val ghostLat = ghostLateralOffsetMeters?.takeIf { it.isFinite() }
            return withinRange && when {
                liveLat != null && ghostLat != null ->
                    abs(liveLat - ghostLat) <= GHOST_HANDOFF_LATERAL_TOLERANCE_METERS
                else -> !isOppositeExplicitLane(liveTarget.laneState, ghostLaneState)
            }
        }

        private fun isOppositeExplicitLane(a: LaneState, b: LaneState): Boolean =
            (a == LaneState.IN_RIDER_LANE && b == LaneState.PASSING_LANE) ||
                (a == LaneState.PASSING_LANE && b == LaneState.IN_RIDER_LANE)

        private fun safeAddMs(baseMs: Long, deltaMs: Long): Long =
            if (baseMs > Long.MAX_VALUE - deltaMs) Long.MAX_VALUE else baseMs + deltaMs
    }
}
