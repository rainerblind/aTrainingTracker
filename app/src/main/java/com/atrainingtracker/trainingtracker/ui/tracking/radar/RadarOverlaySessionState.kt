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

import android.os.SystemClock
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import com.atrainingtracker.banalservice.devices.radar.RadarConnectionState
import com.atrainingtracker.banalservice.devices.radar.RadarPoseTrailStore
import com.atrainingtracker.banalservice.devices.radar.RadarState
import com.atrainingtracker.banalservice.devices.radar.RadarTarget
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.trainingtracker.settings.RadarEdgeSide
import com.atrainingtracker.trainingtracker.settings.RadarOverlayMode
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private const val RADAR_BELOW_HEADER_Z_INDEX = 1.2f
private const val NANOS_PER_MILLISECOND = 1_000_000L

/**
 * Transient ghost marker descriptor for a departing Smart Overlay vehicle classified via
 * [RadarOverlayExitMath.resolveSmartOverlayExitStyle] (`PASS_OUT_TOP` for `<= 4.0 m` close passes
 * or `(4.0 m, 18.0 m]` actively closing `>= 1.0 m/s` overtakes, or `LATERAL_FADE_OUT` for off-axis
 * / sharp-turn exits) gliding smoothly over ~250 ms before removal (`ATT-10550`, `ATT-10652`,
 * `ATT-10851`, `REQ-TRK-089.1`, `REQ-TRK-105.4`).
 */
data class RadarPassingExitTarget(
    val target: RadarTarget,
    val maxRangeMeters: Float,
    val has2DLateralData: Boolean,
    val exitId: Long,
    val startRangeMeters: Float = target.rangeMeters,
    val exitStyle: RadarExitStyle = RadarExitStyle.PASS_OUT_TOP
)

/**
 * Stabilized overlay session snapshot shared between below-header Smart Overlay chrome
 * (`RadarStatusBadgePill`) and the root-level vehicle travel layer so monotonic
 * 140m/175m range latching, threat-level hysteresis, longitudinal coasting, pass-out exit
 * animations, traffic-light standstill dimmed-gray holds, and display presence confidence fades
 * stay synchronized (`ATT-10549`, `ATT-10550`, `ATT-10608`, `ATT-10631`, `ATT-10894`, `ATT-10926`).
 */
data class RadarOverlaySessionState(
    val effectiveRadarState: RadarState,
    val maxRangeMeters: Float,
    val isConnected: Boolean,
    val hasActiveThreats: Boolean,
    val isClear: Boolean,
    val has2DLateralData: Boolean,
    val passingExitTargets: List<RadarPassingExitTarget> = emptyList(),
    val onPassingExitFinished: (Long) -> Unit = {},
    val longitudinalCoastSession: RadarLongitudinalCoastSession? = null,
    val coastFrameClockMsState: State<Long>? = null,
    val standstillHeldTargetIds: Set<Int> = emptySet(),
    val hasStandstillHeldTargets: Boolean = standstillHeldTargetIds.isNotEmpty(),
    val fadingOutGhosts: List<RadarFadingGhostTarget> = emptyList(),
    val presenceEnvelopeSession: RadarPresenceEnvelopeSession? = null,
    val presenceFrameClockMsState: State<Long>? = null
)

/**
 * Remembers plain non-Compose display dropout-hold, standstill dimmed-hold, range-latch,
 * threat-hysteresis, pass-out exit, presence confidence fade, and 60 fps longitudinal coasting
 * sessions and computes the current [RadarOverlaySessionState] without writing Compose snapshot
 * state during composition (`ATT-10549`, `ATT-10550`, `ATT-10608`, `ATT-10631`, `ATT-10894`,
 * `ATT-10926`, `REQ-TRK-107`, `REQ-TRK-108`, `REQ-TRK-110`, `REQ-TRK-112`).
 */
@Composable
@Suppress("LongParameterList")
fun rememberRadarOverlaySessionState(
    radarState: RadarState,
    isSmartOverlay: Boolean,
    isActive: Boolean = true,
    nowMsProvider: () -> Long = { SystemClock.elapsedRealtime() },
    onCoastFrameTick: (() -> Unit)? = null,
    isRiderStandstill: Boolean = false,
    onPresenceFrameTick: (() -> Unit)? = null
): RadarOverlaySessionState {
    val isConnected = radarState.connectionState == RadarConnectionState.CONNECTED
    val isConnectedAndActive = isConnected && isActive
    val holdResult = rememberDropoutHeldRadarState(
        radarState, isConnectedAndActive, isActive, isRiderStandstill, nowMsProvider
    )
    val standstillHeldIds = holdResult.standstillHeldTargetIds
    val (maxRangeMeters, effectiveRadarState) = rememberLatchedAndHysteresisState(
        holdResult.radarState, standstillHeldIds, isActive, isConnectedAndActive
    )
    val hasActiveThreats = isConnectedAndActive && (
        effectiveRadarState.overallThreatLevel != ThreatLevel.NONE ||
            effectiveRadarState.targets.any { it.targetId !in standstillHeldIds }
        )
    val has2DLateralData = remember(effectiveRadarState, isSmartOverlay) {
        isSmartOverlay && RadarOverlayMath.hasFullScreen2DLateralData(effectiveRadarState)
    }
    val coastSession = remember { RadarLongitudinalCoastSession() }
    val presenceSession = remember { RadarPresenceEnvelopeSession() }
    val (passingExitTargets, onPassingExitFinished) = rememberPassingExitState(
        effectiveRadarState, standstillHeldIds, maxRangeMeters, has2DLateralData,
        isConnectedAndActive, isSmartOverlay, coastSession, nowMsProvider
    )
    val frameState = rememberPresenceAndFrameLoopState(
        effectiveRadarState, holdResult.heldTargetIds, standstillHeldIds, maxRangeMeters, has2DLateralData,
        isConnectedAndActive, isSmartOverlay, coastSession, presenceSession, nowMsProvider,
        onCoastFrameTick, onPresenceFrameTick
    )
    return RadarOverlaySessionState(
        effectiveRadarState = effectiveRadarState,
        maxRangeMeters = maxRangeMeters,
        isConnected = isConnected,
        hasActiveThreats = hasActiveThreats,
        isClear = isConnectedAndActive && !hasActiveThreats,
        has2DLateralData = has2DLateralData,
        passingExitTargets = passingExitTargets,
        onPassingExitFinished = onPassingExitFinished,
        longitudinalCoastSession = coastSession,
        coastFrameClockMsState = frameState.coastClockMsState,
        standstillHeldTargetIds = standstillHeldIds,
        hasStandstillHeldTargets = isConnectedAndActive && standstillHeldIds.isNotEmpty(),
        fadingOutGhosts = frameState.fadingOutGhosts,
        presenceEnvelopeSession = presenceSession,
        presenceFrameClockMsState = frameState.presenceClockMsState
    )
}

private data class OverlayPresenceFrameState(
    val fadingOutGhosts: List<RadarFadingGhostTarget>,
    val coastClockMsState: State<Long>,
    val presenceClockMsState: State<Long>
)

@Composable
@Suppress("LongParameterList")
private fun rememberPresenceAndFrameLoopState(
    effectiveRadarState: RadarState,
    heldTargetIds: Set<Int>,
    standstillHeldIds: Set<Int>,
    maxRangeMeters: Float,
    has2DLateralData: Boolean,
    isConnectedAndActive: Boolean,
    isSmartOverlay: Boolean,
    coastSession: RadarLongitudinalCoastSession,
    presenceSession: RadarPresenceEnvelopeSession,
    nowMsProvider: () -> Long,
    onCoastFrameTick: (() -> Unit)?,
    onPresenceFrameTick: (() -> Unit)?
): OverlayPresenceFrameState {
    var ghostPruneRevision by remember { mutableLongStateOf(0L) }
    val fadingOutGhosts = rememberPresenceEnvelopeState(
        effectiveRadarState, standstillHeldIds, maxRangeMeters, has2DLateralData,
        isConnectedAndActive, isSmartOverlay, coastSession, presenceSession, nowMsProvider, ghostPruneRevision
    )
    val (coastClock, presenceClock) = rememberOverlayFrameClockLoop(
        effectiveRadarState, heldTargetIds, standstillHeldIds, fadingOutGhosts, isConnectedAndActive,
        coastSession, presenceSession, onCoastFrameTick, onPresenceFrameTick
    ) { ghostPruneRevision++ }
    return OverlayPresenceFrameState(fadingOutGhosts, coastClock, presenceClock)
}

@Composable
private fun rememberPassingExitState(
    effectiveRadarState: RadarState,
    standstillHeldIds: Set<Int>,
    maxRangeMeters: Float,
    has2DLateralData: Boolean,
    isConnectedAndActive: Boolean,
    isSmartOverlay: Boolean,
    coastSession: RadarLongitudinalCoastSession,
    nowMsProvider: () -> Long
): Pair<List<RadarPassingExitTarget>, (Long) -> Unit> {
    val passOutSession = remember { RadarPassOutExitSession() }
    var passOutRevision by remember { mutableLongStateOf(0L) }
    val passingExitTargets = remember(
        effectiveRadarState,
        standstillHeldIds,
        maxRangeMeters,
        has2DLateralData,
        isConnectedAndActive,
        isSmartOverlay,
        passOutRevision
    ) {
        val nowMs = effectiveRadarState.lastUpdateRealtimeMs.takeIf { it > 0L } ?: nowMsProvider()
        val isSharpTurn = RadarOverlayExitMath.isSharpRiderTurn(
            RadarPoseTrailStore.buffer.queryRecentTurnSnapshot(nowMs)
        )
        passOutSession.update(
            effectiveRadarState,
            maxRangeMeters,
            has2DLateralData,
            isConnectedAndActive,
            isSmartOverlay,
            isSharpRiderTurn = isSharpTurn,
            standstillHeldTargetIds = standstillHeldIds
        ) { targetId, fallbackRange -> coastSession.evaluateRangeMeters(targetId, fallbackRange) }
    }
    val onPassingExitFinished = remember(passOutSession) {
        { exitId: Long -> if (passOutSession.completeExit(exitId)) passOutRevision++ }
    }
    return passingExitTargets to onPassingExitFinished
}

@Composable
private fun rememberLatchedAndHysteresisState(
    heldRadarState: RadarState,
    standstillHeldTargetIds: Set<Int>,
    isActive: Boolean,
    isConnectedAndActive: Boolean
): Pair<Float, RadarState> {
    val rangeLatchSession = remember { RadarRangeLatchSession() }
    val maxRangeMeters = remember(heldRadarState, isActive) {
        if (isActive) {
            rangeLatchSession.resolve(heldRadarState)
        } else {
            rangeLatchSession.reset()
            RadarOverlayMath.MAX_RADAR_RANGE_METERS
        }
    }
    val threatHysteresisSession = remember { RadarThreatHysteresisSession() }
    val effectiveRadarState = remember(heldRadarState, standstillHeldTargetIds, isConnectedAndActive) {
        if (isConnectedAndActive) {
            threatHysteresisSession.stabilize(heldRadarState, standstillHeldTargetIds)
        } else {
            threatHysteresisSession.reset()
            heldRadarState
        }
    }
    return maxRangeMeters to effectiveRadarState
}

@Composable
@Suppress("LongParameterList")
private fun rememberPresenceEnvelopeState(
    effectiveRadarState: RadarState,
    standstillHeldIds: Set<Int>,
    maxRangeMeters: Float,
    has2DLateralData: Boolean,
    isConnectedAndActive: Boolean,
    isSmartOverlay: Boolean,
    coastSession: RadarLongitudinalCoastSession,
    presenceSession: RadarPresenceEnvelopeSession,
    nowMsProvider: () -> Long,
    ghostPruneRevision: Long
): List<RadarFadingGhostTarget> {
    val ingestedGhosts = remember(
        effectiveRadarState,
        standstillHeldIds,
        maxRangeMeters,
        has2DLateralData,
        isConnectedAndActive,
        isSmartOverlay
    ) {
        val nowMs = effectiveRadarState.lastUpdateRealtimeMs.takeIf { it > 0L } ?: nowMsProvider()
        val isSharpTurn = RadarOverlayExitMath.isSharpRiderTurn(
            RadarPoseTrailStore.buffer.queryRecentTurnSnapshot(nowMs)
        )
        val syncedClockMs = maxOf(coastSession.currentFrameClockMs, presenceSession.currentFrameClockMs)
        presenceSession.setFrameClockMs(syncedClockMs)
        presenceSession.ingest(
            radarState = effectiveRadarState,
            standstillHeldTargetIds = standstillHeldIds,
            maxRangeMeters = maxRangeMeters,
            has2DLateralData = has2DLateralData,
            isConnectedAndActive = isConnectedAndActive,
            isSmartOverlay = isSmartOverlay,
            isSharpRiderTurn = isSharpTurn,
            nowMs = syncedClockMs
        ) { targetId, fallbackRange -> coastSession.evaluateRangeMeters(targetId, fallbackRange) }
        if (isConnectedAndActive) presenceSession.currentFadingGhosts() else emptyList()
    }
    return remember(ingestedGhosts, isConnectedAndActive, ghostPruneRevision) {
        if (isConnectedAndActive) presenceSession.currentFadingGhosts() else emptyList()
    }
}

private class UnifiedFrameLoopController {
    var wakeToken: Long = 0L
    var isLoopRunning: Boolean = false

    fun resolveToken(hasActiveWork: Boolean): Long? {
        if (!hasActiveWork) return null
        if (!isLoopRunning) {
            wakeToken++
        }
        return wakeToken
    }
}

@Composable
@Suppress("LongParameterList")
private fun rememberOverlayFrameClockLoop(
    effectiveRadarState: RadarState,
    heldTargetIds: Set<Int>,
    standstillHeldIds: Set<Int>,
    fadingOutGhosts: List<RadarFadingGhostTarget>,
    isConnectedAndActive: Boolean,
    coastSession: RadarLongitudinalCoastSession,
    presenceSession: RadarPresenceEnvelopeSession,
    onCoastFrameTick: (() -> Unit)?,
    onPresenceFrameTick: (() -> Unit)?,
    onGhostsPruned: () -> Unit
): Pair<State<Long>, State<Long>> {
    val coastFrameClockMsState = remember { mutableLongStateOf(0L) }
    val presenceFrameClockMsState = remember { mutableLongStateOf(0L) }
    val loopController = remember { UnifiedFrameLoopController() }
    val activeFrameLoopToken = remember(
        effectiveRadarState.targets,
        effectiveRadarState.lastUpdateRealtimeMs,
        heldTargetIds,
        standstillHeldIds,
        fadingOutGhosts,
        isConnectedAndActive
    ) {
        val syncedClockMs = maxOf(coastSession.currentFrameClockMs, presenceSession.currentFrameClockMs)
        coastSession.setFrameClockMs(syncedClockMs)
        presenceSession.setFrameClockMs(syncedClockMs)
        val coastActive = coastSession.ingest(
            targets = effectiveRadarState.targets,
            heldTargetIds = heldTargetIds,
            nowMs = syncedClockMs,
            isConnectedAndActive = isConnectedAndActive
        ) != null
        val presenceActive = isConnectedAndActive && presenceSession.hasActiveAnimationAt(syncedClockMs)
        loopController.resolveToken(coastActive || presenceActive)
    }
    val latestOnCoastFrameTick = rememberUpdatedState(onCoastFrameTick)
    val latestOnPresenceFrameTick = rememberUpdatedState(onPresenceFrameTick)
    val latestOnGhostsPruned = rememberUpdatedState(onGhostsPruned)
    LaunchedEffect(activeFrameLoopToken) {
        if (activeFrameLoopToken == null) return@LaunchedEffect
        loopController.isLoopRunning = true
        coastSession.isLoopRunning = true
        try {
            runUnifiedFrameClockLoop(
                coastSession = coastSession,
                presenceSession = presenceSession,
                onCoastTick = { clockMs ->
                    coastFrameClockMsState.longValue = clockMs
                    latestOnCoastFrameTick.value?.invoke()
                },
                onPresenceTick = { clockMs ->
                    presenceFrameClockMsState.longValue = clockMs
                    latestOnPresenceFrameTick.value?.invoke()
                    if (presenceSession.pruneExpiredGhosts(clockMs)) {
                        latestOnGhostsPruned.value.invoke()
                    }
                }
            )
        } finally {
            loopController.isLoopRunning = false
            coastSession.isLoopRunning = false
        }
    }
    return coastFrameClockMsState to presenceFrameClockMsState
}

private suspend fun runUnifiedFrameClockLoop(
    coastSession: RadarLongitudinalCoastSession,
    presenceSession: RadarPresenceEnvelopeSession,
    onCoastTick: (Long) -> Unit,
    onPresenceTick: (Long) -> Unit
) {
    var loopStartFrameNanos = -1L
    val loopStartClockMs = maxOf(coastSession.currentFrameClockMs, presenceSession.currentFrameClockMs)
    while (kotlinx.coroutines.currentCoroutineContext().isActive) {
        val nextClockMs = withFrameNanos { frameTimeNanos ->
            if (loopStartFrameNanos < 0L) {
                loopStartFrameNanos = frameTimeNanos
                loopStartClockMs
            } else {
                val elapsedMs = ((frameTimeNanos - loopStartFrameNanos) / NANOS_PER_MILLISECOND)
                    .coerceAtLeast(0L)
                loopStartClockMs + elapsedMs
            }
        }
        val coastWasActive = coastSession.hasActiveMotionAt(coastSession.currentFrameClockMs)
        val presenceWasActive = presenceSession.hasActiveAnimationAt(presenceSession.currentFrameClockMs)
        coastSession.setFrameClockMs(nextClockMs)
        presenceSession.setFrameClockMs(nextClockMs)
        if (coastWasActive) onCoastTick(nextClockMs)
        if (presenceWasActive) onPresenceTick(nextClockMs)
        if (!coastSession.hasActiveMotionAt(nextClockMs) && !presenceSession.hasActiveAnimationAt(nextClockMs)) {
            break
        }
    }
}

@Composable
private fun rememberDropoutHeldRadarState(
    radarState: RadarState,
    isConnectedAndActive: Boolean,
    isActive: Boolean,
    isRiderStandstill: Boolean,
    nowMsProvider: () -> Long
): RadarDisplayDropoutHoldResult {
    val dropoutHoldSession = remember { RadarDisplayDropoutHoldSession() }
    val clockState = remember { OverlayMonotonicClock() }
    var holdExpiryRevision by remember { mutableLongStateOf(0L) }

    val holdResult = remember(radarState, isConnectedAndActive, isRiderStandstill, holdExpiryRevision) {
        if (!isConnectedAndActive) clockState.reset()
        val nowMs = clockState.resolveNowMs(radarState = radarState, nowMsProvider = nowMsProvider)
        dropoutHoldSession.stabilize(
            radarState = radarState,
            nowMs = nowMs,
            isActive = isActive,
            isRiderStandstill = isRiderStandstill
        )
    }
    val nextExpiryAtMs = holdResult.nextExpiryAtMs
    LaunchedEffect(nextExpiryAtMs) {
        if (nextExpiryAtMs != null) {
            val delayMs = (nextExpiryAtMs - clockState.lastNowMs).coerceAtLeast(1L)
            delay(delayMs)
            clockState.scheduleExpiryTick(nextExpiryAtMs)
            holdExpiryRevision++
        }
    }
    return holdResult
}

/**
 * Plain non-Compose monotonic timestamp resolver bridging live hardware
 * [RadarState.lastUpdateRealtimeMs] frames, fallback clocks when callers omit frame timestamps,
 * and `LaunchedEffect(nextExpiryAtMs)` timer-expiry ticks (`ATT-10608`, `REQ-TRK-107.3`).
 */
private class OverlayMonotonicClock {
    private var lastRadarState: RadarState? = null
    private var pendingExpiryAtMs: Long? = null
    var lastNowMs: Long = 0L
        private set

    fun reset() {
        lastRadarState = null
        pendingExpiryAtMs = null
    }

    fun scheduleExpiryTick(expiryAtMs: Long) {
        pendingExpiryAtMs = expiryAtMs
    }

    fun resolveNowMs(
        radarState: RadarState,
        nowMsProvider: () -> Long
    ): Long {
        val scheduledExpiry = pendingExpiryAtMs
        pendingExpiryAtMs = null
        val isNewFrame = radarState !== lastRadarState
        lastRadarState = radarState

        val baseNowMs = if (isNewFrame) {
            if (radarState.lastUpdateRealtimeMs > 0L) {
                radarState.lastUpdateRealtimeMs
            } else {
                maxOf(nowMsProvider(), lastNowMs)
            }
        } else {
            lastNowMs
        }
        val resolved = if (scheduledExpiry != null) maxOf(baseNowMs, scheduledExpiry) else baseNowMs
        lastNowMs = resolved
        return resolved
    }
}

/** Resolves whether [tuningConfig] selects Smart Overlay mode (including legacy FULL_SCREEN). */
internal fun isSmartRadarOverlayEnabled(tuningConfig: TuningConfig): Boolean =
    tuningConfig.radarOverlayMode == RadarOverlayMode.SMART_OVERLAY ||
        tuningConfig.radarEdgeSide == RadarEdgeSide.FULL_SCREEN

/** Resolves preferred Left/Right screen edge from [tuningConfig], defaulting legacy FULL_SCREEN to RIGHT. */
internal fun resolvePreferredRadarEdgeSide(tuningConfig: TuningConfig): RadarEdgeSide =
    if (tuningConfig.radarEdgeSide == RadarEdgeSide.LEFT) RadarEdgeSide.LEFT else RadarEdgeSide.RIGHT

/**
 * Below-header radar overlay host mounted inside [TrackingTabsScreen]'s pager `Box`:
 * renders `RadarStatusBadgePill` in Smart Overlay mode
 * (with vehicles hoisted to the screen root) or `RadarVerticalRail` in Compact Strip mode (`ATT-10549`, `ATT-10689`).
 */
@Composable
internal fun BoxScope.RadarBelowHeaderOverlayHost(
    isRadarActive: Boolean,
    radarState: RadarState,
    tuningConfig: TuningConfig,
    sessionState: RadarOverlaySessionState,
    onBadgeClick: () -> Unit
) {
    if (!isRadarActive) return
    val isSmartOverlay = isSmartRadarOverlayEnabled(tuningConfig)
    val preferredEdgeSide = resolvePreferredRadarEdgeSide(tuningConfig)
    val overlayAlignment = when {
        isSmartOverlay -> Alignment.Center
        preferredEdgeSide == RadarEdgeSide.LEFT -> Alignment.CenterStart
        else -> Alignment.CenterEnd
    }
    RadarEdgeOverlay(
        radarState = radarState,
        edgeSide = preferredEdgeSide,
        trafficOrientation = tuningConfig.radarTrafficOrientation,
        overlayMode = if (isSmartOverlay) RadarOverlayMode.SMART_OVERLAY else RadarOverlayMode.COMPACT_STRIP,
        onBadgeClick = onBadgeClick,
        renderSmartOverlayVehicles = false,
        sessionState = sessionState,
        vehicleStyle = tuningConfig.radarSmartOverlayVehicleStyle,
        modifier = Modifier
            .align(overlayAlignment)
            .then(if (isSmartOverlay) Modifier.fillMaxSize() else Modifier.fillMaxHeight())
            .zIndex(RADAR_BELOW_HEADER_Z_INDEX)
    )
}

/**
 * Plain non-Compose session tracker applying [RadarOverlayMath.resolveLatchedRailMaxRange] across
 * incoming [RadarState] frames so the rail scale never shrinks mid-approach (REQ-TRK-073.1, ATT-8726).
 */
internal class RadarRangeLatchSession {
    private var latchedMaxRangeMeters: Float = RadarOverlayMath.MAX_RADAR_RANGE_METERS

    fun reset() {
        latchedMaxRangeMeters = RadarOverlayMath.MAX_RADAR_RANGE_METERS
    }

    fun resolve(radarState: RadarState): Float {
        val next = RadarOverlayMath.resolveLatchedRailMaxRange(
            previousMaxRangeMeters = latchedMaxRangeMeters,
            radarState = radarState
        )
        latchedMaxRangeMeters = next
        return next
    }
}

/**
 * Plain non-Compose session tracker applying [RadarOverlayMath.stepThreatHysteresis] per active
 * targetId across incoming [RadarState] frames while pruning departed targets (REQ-TRK-089.2).
 */
internal class RadarThreatHysteresisSession {
    private var states: Map<Int, RadarOverlayMath.ThreatHysteresisState> = emptyMap()

    fun reset() {
        states = emptyMap()
    }

    fun stabilize(
        radarState: RadarState,
        standstillHeldTargetIds: Set<Int> = emptySet()
    ): RadarState {
        if (radarState.targets.isEmpty()) {
            states = emptyMap()
            return radarState
        }
        val nextStates = HashMap<Int, RadarOverlayMath.ThreatHysteresisState>(radarState.targets.size)
        var anyTargetChanged = false
        val stabilizedTargets = radarState.targets.map { target ->
            if (target.targetId in standstillHeldTargetIds) {
                if (target.threatLevel == ThreatLevel.NONE) {
                    target
                } else {
                    anyTargetChanged = true
                    target.copy(threatLevel = ThreatLevel.NONE)
                }
            } else {
                val stepped = RadarOverlayMath.stepThreatHysteresis(
                    previous = states[target.targetId],
                    incoming = target.threatLevel
                )
                nextStates[target.targetId] = stepped
                if (stepped.displayed == target.threatLevel) {
                    target
                } else {
                    anyTargetChanged = true
                    target.copy(threatLevel = stepped.displayed)
                }
            }
        }
        states = nextStates

        val stabilizedOverall = resolveStabilizedOverallThreat(stabilizedTargets, standstillHeldTargetIds)
        return if (!anyTargetChanged && stabilizedOverall == radarState.overallThreatLevel) {
            radarState
        } else {
            radarState.copy(
                overallThreatLevel = stabilizedOverall,
                targets = stabilizedTargets
            )
        }
    }

    private fun resolveStabilizedOverallThreat(
        targets: List<RadarTarget>,
        standstillHeldTargetIds: Set<Int>
    ): ThreatLevel = when {
        targets.any {
            it.targetId !in standstillHeldTargetIds && it.threatLevel == ThreatLevel.FAST_APPROACHING
        } -> ThreatLevel.FAST_APPROACHING
        targets.any {
            it.targetId !in standstillHeldTargetIds && it.threatLevel == ThreatLevel.APPROACHING
        } -> ThreatLevel.APPROACHING
        else -> ThreatLevel.NONE
    }
}

/**
 * Plain non-Compose session tracker managing short-lived (`~250 ms`) ghost departure exits for
 * tracked Smart Overlay targets via [RadarOverlayExitMath.resolveSmartOverlayExitStyle]
 * (`ATT-10550`, `ATT-10652`, `ATT-10851`):
 * - Distant departures (`> 18 m`) and non-closing pacing targets disappearing in `(4.0 m, 18.0 m]`
 *   (`< 1.0 m/s` or non-finite speed) clear immediately (`RadarExitStyle.NONE`).
 * - Disconnects or switching away from Smart Overlay clear all active ghost exits immediately.
 * - Re-appearance of an active target with the same `targetId` evicts any in-flight ghost for that
 *   ID immediately to prevent duplicate semantics nodes or stale ghost leaks.
 */
internal class RadarPassOutExitSession {
    private var previousActiveTargets: Map<Int, RadarTarget> = emptyMap()
    private var previousMaxRangeMeters: Float = RadarOverlayMath.MAX_RADAR_RANGE_METERS
    private var previousHas2DLateralData: Boolean = false
    private val activeExits: LinkedHashMap<Int, RadarPassingExitTarget> = linkedMapOf()
    private var nextExitId: Long = 0L

    fun reset() {
        previousActiveTargets = emptyMap()
        previousMaxRangeMeters = RadarOverlayMath.MAX_RADAR_RANGE_METERS
        previousHas2DLateralData = false
        activeExits.clear()
    }

    @Suppress("LongParameterList")
    fun update(
        radarState: RadarState,
        maxRangeMeters: Float,
        has2DLateralData: Boolean,
        isConnected: Boolean,
        isSmartOverlay: Boolean,
        isSharpRiderTurn: Boolean = false,
        standstillHeldTargetIds: Set<Int> = emptySet(),
        rangeResolver: (targetId: Int, fallbackRangeMeters: Float) -> Float = { _, fallback -> fallback }
    ): List<RadarPassingExitTarget> {
        if (!isConnected || !isSmartOverlay) {
            reset()
            return emptyList()
        }
        val currentById = LinkedHashMap<Int, RadarTarget>(radarState.targets.size)
        for (target in radarState.targets) {
            activeExits.remove(target.targetId)
            if (target.targetId !in standstillHeldTargetIds) {
                currentById[target.targetId] = target
            }
        }
        for ((prevId, prevTarget) in previousActiveTargets) {
            if (!currentById.containsKey(prevId) && prevId !in standstillHeldTargetIds) {
                val exitStyle = RadarOverlayExitMath.resolveSmartOverlayExitStyle(prevTarget, isSharpRiderTurn)
                if (exitStyle != RadarExitStyle.NONE) {
                    activeExits[prevId] = RadarPassingExitTarget(
                        target = prevTarget,
                        maxRangeMeters = previousMaxRangeMeters,
                        has2DLateralData = previousHas2DLateralData,
                        exitId = ++nextExitId,
                        startRangeMeters = rangeResolver(prevId, prevTarget.rangeMeters),
                        exitStyle = exitStyle
                    )
                }
            }
        }
        previousActiveTargets = currentById
        if (currentById.isNotEmpty()) {
            previousMaxRangeMeters = maxRangeMeters
            previousHas2DLateralData = has2DLateralData
        }
        return if (activeExits.isEmpty()) emptyList() else activeExits.values.toList()
    }

    fun completeExit(exitId: Long): Boolean {
        val iterator = activeExits.entries.iterator()
        while (iterator.hasNext()) {
            if (iterator.next().value.exitId == exitId) {
                iterator.remove()
                return true
            }
        }
        return false
    }
}

/**
 * Plain non-Compose session managing per-target 60 fps longitudinal coasting and catch-up
 * reconciliation across incoming [RadarState] frames (`ATT-10631`, `REQ-TRK-108`).
 *
 * Bridges seamlessly with [RadarDisplayDropoutHoldSession] (`heldTargetIds` preserve their anchor
 * trajectory without re-anchoring to stale range) and exposes [hasActiveMotionAt] so Compose runs
 * `withFrameNanos` strictly while at least one target is actively coasting or blending.
 */
class RadarLongitudinalCoastSession {
    private var statesById: LinkedHashMap<Int, RadarOverlayMath.LongitudinalCoastState> = linkedMapOf()
    private var maxActiveUntilMs: Long? = null
    private var loopWakeToken: Long = 0L

    var currentFrameClockMs: Long = 0L
        private set

    var isLoopRunning: Boolean = false

    /** Clears all tracked longitudinal trajectories and active loop deadlines immediately. */
    fun reset() {
        statesById.clear()
        maxActiveUntilMs = null
    }

    /** Advances the session-local monotonic frame clock from Compose's `withFrameNanos` loop. */
    fun setFrameClockMs(nextClockMs: Long) {
        if (nextClockMs > currentFrameClockMs) {
            currentFrameClockMs = nextClockMs
        }
    }

    /**
     * Ingests stabilized [targets] at [nowMs], preserving active coast trajectories for targets in
     * [heldTargetIds], pruning departed targets, and returning an active loop token strictly when
     * `withFrameNanos` frame updates are needed (or `null` when idle).
     */
    fun ingest(
        targets: List<RadarTarget>,
        heldTargetIds: Set<Int> = emptySet(),
        nowMs: Long = currentFrameClockMs,
        isConnectedAndActive: Boolean = true
    ): Long? {
        if (!isConnectedAndActive || targets.isEmpty()) {
            reset()
            return null
        }
        val nextStates = LinkedHashMap<Int, RadarOverlayMath.LongitudinalCoastState>(targets.size)
        var latestDeadline: Long? = null
        for (target in targets) {
            val previous = statesById[target.targetId]
            val nextState = if (target.targetId in heldTargetIds && previous != null) {
                previous
            } else {
                RadarOverlayMath.stepLongitudinalCoast(
                    previous = previous,
                    incomingRangeMeters = target.rangeMeters,
                    incomingApproachSpeedMps = target.approachSpeedMps,
                    nowMs = nowMs
                )
            }
            nextStates[target.targetId] = nextState
            val deadline = RadarOverlayMath.resolveLongitudinalCoastActiveUntilMs(nextState)
            if (deadline != null && (latestDeadline == null || deadline > latestDeadline)) {
                latestDeadline = deadline
            }
        }
        statesById = nextStates
        maxActiveUntilMs = latestDeadline
        return resolveActiveLoopToken(nowMs)
    }

    /** Returns true strictly while at least one target is actively coasting or blending at [nowMs]. */
    fun hasActiveMotionAt(nowMs: Long): Boolean {
        val deadline = maxActiveUntilMs
        return deadline != null && nowMs < deadline
    }

    /** Returns true when [targetId] should read its vertical position from the 60 fps coast predictor. */
    fun usesCoastPredictor(targetId: Int): Boolean = statesById[targetId]?.usePredictor == true

    /**
     * Evaluates predicted longitudinal distance in meters for [targetId] at [nowMs], falling back
     * safely to clamped [fallbackRangeMeters] when untracked or non-coastable.
     */
    fun evaluateRangeMeters(
        targetId: Int,
        fallbackRangeMeters: Float,
        nowMs: Long = currentFrameClockMs
    ): Float {
        val state = statesById[targetId]
        return if (state != null && state.usePredictor) {
            RadarOverlayMath.evaluateLongitudinalCoastRange(state, nowMs)
        } else if (fallbackRangeMeters.isFinite()) {
            fallbackRangeMeters.coerceAtLeast(0.0f)
        } else {
            0.0f
        }
    }

    private fun resolveActiveLoopToken(nowMs: Long): Long? {
        if (!hasActiveMotionAt(nowMs)) return null
        if (!isLoopRunning) {
            loopWakeToken++
        }
        return loopWakeToken
    }
}
