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

import com.atrainingtracker.banalservice.devices.radar.LaneState
import com.atrainingtracker.banalservice.devices.radar.RadarConnectionState
import com.atrainingtracker.banalservice.devices.radar.RadarSource
import com.atrainingtracker.banalservice.devices.radar.RadarState
import com.atrainingtracker.banalservice.devices.radar.RadarTarget
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.banalservice.devices.radar.VehicleSizeCategory
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM verification suite for [RadarPresenceEnvelopeSession] covering all 6 acceptance
 * criteria of `ATT-10926` (`REQ-TRK-112.1`–`.6`, `TST-TRK-112.1`–`.6`):
 * - Standard `~2.5 s` fade-in (`0.25f -> 1.0f`) across `BLE V2`, `BLE V1`, and `ANT+`
 * - `TTC` & close-range proximity safety compression down to `200 ms` + mid-ramp re-compression
 * - `500 ms` `ATT-10608` anti-flicker hold at steady `1.0f` + frozen-distance `~2.5 s` fade-out
 * - Same-`targetId` and new-`targetId` spatial ghost absorption without stacked duplicates
 * - Prompt `~250 ms` `PASS_OUT_TOP` / `LATERAL_FADE_OUT` preservation + smooth `0.45f -> 0.0f` standstill release
 * - Strict post-`500 ms` clear-road isolation & zero-idle animation termination.
 */
class RadarPresenceEnvelopeTest {

    private fun state(
        targets: List<RadarTarget>,
        nowMs: Long,
        source: RadarSource = RadarSource.BLE,
        connection: RadarConnectionState = RadarConnectionState.CONNECTED
    ): RadarState = RadarState(
        connectionState = connection,
        overallThreatLevel = when {
            targets.any { it.threatLevel == ThreatLevel.FAST_APPROACHING } -> ThreatLevel.FAST_APPROACHING
            targets.any { it.threatLevel == ThreatLevel.APPROACHING } -> ThreatLevel.APPROACHING
            else -> ThreatLevel.NONE
        },
        targets = targets,
        lastUpdateRealtimeMs = nowMs,
        source = source
    )

    private fun car(
        id: Int,
        rangeM: Float,
        speedMps: Float = 10.0f,
        threat: ThreatLevel = ThreatLevel.APPROACHING,
        lateralM: Float? = -1.2f,
        lane: LaneState = if (lateralM != null) LaneState.PASSING_LANE else LaneState.UNKNOWN
    ): RadarTarget = RadarTarget(
        targetId = id,
        rangeMeters = rangeM,
        approachSpeedMps = speedMps,
        threatLevel = threat,
        lateralOffsetMeters = lateralM,
        vehicleSizeCategory = if (lateralM != null) VehicleSizeCategory.CAR else VehicleSizeCategory.UNKNOWN_OR_LIGHT,
        laneState = lane
    )

    @Test
    @Tst("TST-TRK-112.1")
    fun standardFadeIn_startsAt025fAndRampsMonotonicallyTo1fOver2500MsAcrossTransports_tstTrk112_1() {
        val sources = listOf(
            RadarSource.BLE to car(1, 120.0f, 10.0f, lateralM = -1.4f),
            RadarSource.BLE to car(2, 120.0f, 10.0f, lateralM = null, lane = LaneState.UNKNOWN),
            RadarSource.ANT_PLUS to car(3, 120.0f, 10.0f, lateralM = null, lane = LaneState.UNKNOWN)
        )
        for ((source, target) in sources) {
            val session = RadarPresenceEnvelopeSession()
            session.ingest(
                radarState = state(listOf(target), 1_000L, source = source),
                maxRangeMeters = 175.0f,
                has2DLateralData = target.lateralOffsetMeters != null,
                nowMs = 1_000L
            )
            assertEquals(0.25f, session.evaluateActiveAlpha(target.targetId, nowMs = 1_000L), 0.001f)
            assertTrue("Animation must be active during 2.5 s ramp", session.hasActiveAnimationAt(1_000L))

            var prev = 0.25f
            for (dt in 250L..2_500L step 250L) {
                val alpha = session.evaluateActiveAlpha(target.targetId, nowMs = 1_000L + dt)
                assertTrue("Expected strict monotonic increase at dt=$dt ($alpha > $prev)", alpha > prev)
                prev = alpha
            }
            assertEquals(0.625f, session.evaluateActiveAlpha(target.targetId, nowMs = 2_250L), 0.005f)
            assertEquals(1.0f, session.evaluateActiveAlpha(target.targetId, nowMs = 3_500L), 0.001f)
            assertFalse("Animation must stop cleanly at 2_500 ms", session.hasActiveAnimationAt(3_500L))

            // Established target remains steady 1.0f on subsequent frames with zero animation churn
            session.ingest(
                radarState = state(listOf(target.copy(rangeMeters = 95.0f)), 3_600L, source = source),
                maxRangeMeters = 175.0f,
                has2DLateralData = target.lateralOffsetMeters != null,
                nowMs = 3_600L
            )
            assertEquals(1.0f, session.evaluateActiveAlpha(target.targetId, nowMs = 3_600L), 0.001f)
            assertFalse("Established target must not restart animation", session.hasActiveAnimationAt(3_600L))
        }
    }

    @Test
    @Tst("TST-TRK-112.2")
    fun ttcAndProximityCompression_acceleratesCloseFastArrivalsAndMidRampSurges_tstTrk112_2() {
        // Distant/moderate TTC >= 8.33 s -> standard 2_500 ms
        assertEquals(2_500L, RadarPresenceEnvelopeSession.calculateFadeInDurationMs(120.0f, 10.0f))
        assertEquals(2_500L, RadarPresenceEnvelopeSession.calculateFadeInDurationMs(85.0f, 10.0f))

        // Short TTC safety compression: 0.30 * TTC
        assertEquals(1_500L, RadarPresenceEnvelopeSession.calculateFadeInDurationMs(60.0f, 12.0f)) // TTC=5.0s
        assertEquals(600L, RadarPresenceEnvelopeSession.calculateFadeInDurationMs(30.0f, 15.0f)) // TTC=2.0s
        assertEquals(300L, RadarPresenceEnvelopeSession.calculateFadeInDurationMs(15.0f, 15.0f)) // TTC=1.0s
        assertEquals(200L, RadarPresenceEnvelopeSession.calculateFadeInDurationMs(10.0f, 20.0f)) // TTC=0.5s -> 200ms floor

        // Close-range proximity compression even when speed is 0 / unknown (blind side-street entry)
        assertEquals(200L, RadarPresenceEnvelopeSession.calculateFadeInDurationMs(8.0f, 0.0f))
        assertEquals(200L, RadarPresenceEnvelopeSession.calculateFadeInDurationMs(5.0f, 0.0f))
        assertEquals(200L, RadarPresenceEnvelopeSession.calculateFadeInDurationMs(Float.NaN, 10.0f))
        val midCloseMs = RadarPresenceEnvelopeSession.calculateFadeInDurationMs(15.0f, 0.0f)
        assertTrue("15 m close arrival must compress well below 2.5 s (got $midCloseMs ms)", midCloseMs in 600L..950L)

        // Urgent target (15 m @ 15 m/s -> 300 ms ramp) hits 1.0f long before 1.0 s overtake
        val session = RadarPresenceEnvelopeSession()
        val fastClose = car(10, 15.0f, 15.0f, ThreatLevel.FAST_APPROACHING)
        session.ingest(state(listOf(fastClose), 5_000L), nowMs = 5_000L)
        assertEquals(0.25f, session.evaluateActiveAlpha(10, nowMs = 5_000L), 0.001f)
        assertEquals(1.0f, session.evaluateActiveAlpha(10, nowMs = 5_300L), 0.001f)
        assertFalse(session.hasActiveAnimationAt(5_300L))

        // Mid-ramp sudden acceleration pulls completion deadline earlier continuously (no alpha dip)
        val surgeSession = RadarPresenceEnvelopeSession()
        surgeSession.ingest(state(listOf(car(20, 60.0f, 4.0f)), 10_000L), nowMs = 10_000L) // TTC=15s -> 2_500 ms
        val alphaAt500 = surgeSession.evaluateActiveAlpha(20, nowMs = 10_500L) // 0.40f
        assertEquals(0.40f, alphaAt500, 0.01f)
        surgeSession.ingest(state(listOf(car(20, 20.0f, 20.0f, ThreatLevel.FAST_APPROACHING)), 10_500L), nowMs = 10_500L)
        assertEquals("Mid-ramp re-compression must be C^0 continuous", alphaAt500, surgeSession.evaluateActiveAlpha(20, nowMs = 10_500L), 0.001f)
        assertEquals("Re-compressed urgent threat must reach 1.0f within ~240 ms", 1.0f, surgeSession.evaluateActiveAlpha(20, nowMs = 10_800L), 0.001f)
    }

    @Test
    @Tst("TST-TRK-112.3")
    fun dropoutHoldPreserves1fThenFreezesRangeAndFadesOutOver2500Ms_tstTrk112_3() {
        val holdSession = RadarDisplayDropoutHoldSession()
        val coastSession = RadarLongitudinalCoastSession()
        val presenceSession = RadarPresenceEnvelopeSession()

        // Establish car at 50 m @ 10 m/s for > 2.5 s so presence reaches 1.0f
        val t0 = 1_000L
        val active1 = state(listOf(car(42, 50.0f, 10.0f)), t0)
        val h0 = holdSession.stabilize(active1, t0)
        presenceSession.ingest(h0.radarState, maxRangeMeters = 175.0f, has2DLateralData = true, nowMs = t0)
        coastSession.ingest(h0.radarState.targets, h0.heldTargetIds, nowMs = t0)

        val tEstablished = 4_000L
        val active2 = state(listOf(car(42, 42.0f, 8.0f)), tEstablished)
        val h1 = holdSession.stabilize(active2, tEstablished)
        presenceSession.ingest(h1.radarState, maxRangeMeters = 175.0f, has2DLateralData = true, nowMs = tEstablished)
        coastSession.ingest(h1.radarState.targets, h1.heldTargetIds, nowMs = tEstablished)
        assertEquals(1.0f, presenceSession.evaluateActiveAlpha(42, nowMs = tEstablished), 0.001f)

        // 1-2 frame RF dropout (<= 500 ms): held at 1.0f with zero pulsing & zero ghosts
        val tDrop250 = tEstablished + 250L
        val hDrop = holdSession.stabilize(state(emptyList(), tDrop250), tDrop250)
        assertEquals(setOf(42), hDrop.heldTargetIds)
        presenceSession.ingest(hDrop.radarState, maxRangeMeters = 175.0f, has2DLateralData = true, nowMs = tDrop250)
        coastSession.ingest(hDrop.radarState.targets, hDrop.heldTargetIds, nowMs = tDrop250)
        assertEquals("Alpha must stay rock-solid 1.0f during <= 500 ms dropout hold", 1.0f, presenceSession.evaluateActiveAlpha(42, nowMs = tDrop250), 0.001f)
        assertTrue("No ghost spawned during <= 500 ms hold", presenceSession.currentFadingGhosts().isEmpty())

        // Past 500 ms hold (t = +500 ms): target drops out -> frozen at coasted range (42 - 8*0.45 = 38.4 m), decays 1.0 -> 0.0 over 2_500 ms
        val tExpire = tEstablished + 500L
        coastSession.setFrameClockMs(tExpire)
        val hExpire = holdSession.stabilize(state(emptyList(), tExpire), tExpire)
        assertTrue(hExpire.radarState.targets.isEmpty())
        presenceSession.ingest(
            radarState = hExpire.radarState,
            maxRangeMeters = 140.0f, // range latch already reset to 140 m
            has2DLateralData = false,
            nowMs = tExpire
        ) { id, fallback -> coastSession.evaluateRangeMeters(id, fallback, tExpire) }

        val ghost = presenceSession.currentFadingGhosts().single()
        assertEquals(42, ghost.target.targetId)
        assertEquals("Ghost must freeze at exact coasted range (38.4 m)", 38.4f, ghost.frozenRangeMeters, 0.01f)
        assertEquals("Ghost must capture pre-departure 175 m range latch to prevent vertical jump", 175.0f, ghost.maxRangeMeters, 0.01f)
        assertEquals(0.0f, ghost.target.approachSpeedMps, 0.001f)
        assertEquals(1.0f, presenceSession.evaluateGhostAlpha(ghost, tExpire), 0.001f)
        assertEquals(0.5f, presenceSession.evaluateGhostAlpha(ghost, tExpire + 1_250L), 0.005f)
        assertEquals(0.0f, presenceSession.evaluateGhostAlpha(ghost, tExpire + 2_500L), 0.001f)
        assertTrue(presenceSession.hasActiveAnimationAt(tExpire + 2_499L))
        assertFalse(presenceSession.hasActiveAnimationAt(tExpire + 2_500L))
        assertTrue("Expired ghost must prune cleanly at 2_500 ms", presenceSession.pruneExpiredGhosts(tExpire + 2_500L))
        assertTrue(presenceSession.currentFadingGhosts().isEmpty())
    }

    @Test
    @Tst("TST-TRK-112.4")
    fun cornerReEmergence_absorbsSameIdAndSpatialNewIdGhostWithoutDuplicateStacking_tstTrk112_4() {
        // Case A: Same targetId reappears mid-fade (at alpha = 0.60f) -> ghost evicted, live ramps 0.60f -> 1.0f
        val sessionA = RadarPresenceEnvelopeSession()
        sessionA.ingest(state(listOf(car(7, 45.0f, 10.0f, lateralM = -1.2f)), 0L), nowMs = 0L)
        sessionA.ingest(state(listOf(car(7, 40.0f, 10.0f, lateralM = -1.2f)), 3_000L), nowMs = 3_000L)
        sessionA.ingest(state(emptyList(), 3_500L), nowMs = 3_500L)
        assertEquals(1, sessionA.currentFadingGhosts().size)
        val midFadeTime = 4_500L // 1_000 / 2_500 = 40% elapsed -> alpha = 0.60f
        assertEquals(0.60f, sessionA.evaluateGhostAlpha(sessionA.currentFadingGhosts().single(), midFadeTime), 0.01f)

        sessionA.ingest(state(listOf(car(7, 36.0f, 10.0f, lateralM = -1.1f)), midFadeTime), nowMs = midFadeTime)
        assertTrue("Same-ID reappearance must immediately evict fading ghost", sessionA.currentFadingGhosts().isEmpty())
        assertEquals("Live marker must resume smoothly from ghost's 0.60f alpha", 0.60f, sessionA.evaluateActiveAlpha(7, nowMs = midFadeTime), 0.01f)
        assertTrue(sessionA.evaluateActiveAlpha(7, nowMs = midFadeTime + 500L) > 0.70f)

        // Case B: Newly assigned hardware targetId spatially overlapping ghost (|dRange|=3.5m <= 6m, |dLat|=0.3m <= 1.8m)
        val sessionB = RadarPresenceEnvelopeSession()
        sessionB.ingest(state(listOf(car(10, 50.0f, 10.0f, lateralM = 0.0f, lane = LaneState.IN_RIDER_LANE)), 0L), nowMs = 0L)
        sessionB.ingest(state(listOf(car(10, 48.0f, 10.0f, lateralM = 0.0f, lane = LaneState.IN_RIDER_LANE)), 3_000L), nowMs = 3_000L)
        sessionB.ingest(state(emptyList(), 3_500L), nowMs = 3_500L)
        val tReappear = 4_750L // 1_250 ms -> alpha = 0.50f

        // Adjacent passing-lane car (|dLat| = 2.2 m > 1.8 m) must NOT absorb rider-lane ghost
        sessionB.ingest(
            state(listOf(car(99, 47.0f, 12.0f, lateralM = -2.2f, lane = LaneState.PASSING_LANE)), tReappear),
            nowMs = tReappear
        )
        assertEquals("Adjacent passing-lane car must leave rider-lane ghost intact", 1, sessionB.currentFadingGhosts().size)
        assertEquals("Unrelated passing-lane car starts fresh at 0.25f", 0.25f, sessionB.evaluateActiveAlpha(99, nowMs = tReappear), 0.001f)

        // New ID=201 re-emerging in same lane within 6.0 m absorbs ghost id=10 immediately!
        val tOverlap = 5_000L // 1_500 ms -> alpha = 0.40f
        sessionB.ingest(
            state(
                listOf(
                    car(99, 44.0f, 12.0f, lateralM = -2.2f, lane = LaneState.PASSING_LANE),
                    car(201, 44.5f, 10.0f, lateralM = 0.3f, lane = LaneState.IN_RIDER_LANE)
                ),
                tOverlap
            ),
            nowMs = tOverlap
        )
        assertTrue("Spatially overlapping new targetId must evict fading ghost immediately", sessionB.currentFadingGhosts().isEmpty())
        assertEquals("New targetId must inherit ghost's 0.40f alpha", 0.40f, sessionB.evaluateActiveAlpha(201, nowMs = tOverlap), 0.01f)
    }

    @Test
    @Tst("TST-TRK-112.4")
    fun ghostAbsorptionPriority_establishedTrailingCarNeverStealsGhostFromSameOrNewReemergingTarget_tstTrk112_4() {
        // Case 1: Established trailing car (id=1) listed FIRST in liveIncoming must NOT steal ghost (id=2)
        // from same-ID re-emerging car (id=2) or newly assigned car (id=302).
        val sessionSameId = RadarPresenceEnvelopeSession()
        val trailingEstablished = car(1, 53.0f, 10.0f, lateralM = 0.0f, lane = LaneState.IN_RIDER_LANE)
        val occludedCar = car(2, 48.0f, 10.0f, lateralM = 0.0f, lane = LaneState.IN_RIDER_LANE)
        sessionSameId.ingest(state(listOf(trailingEstablished, occludedCar), 0L), nowMs = 0L)
        sessionSameId.ingest(state(listOf(trailingEstablished.copy(rangeMeters = 52.0f), occludedCar), 3_000L), nowMs = 3_000L)
        // id=2 drops out past 500 ms -> ghost at 48.0 m (starts fading from 1.0f at t=3_500L)
        sessionSameId.ingest(state(listOf(trailingEstablished.copy(rangeMeters = 56.0f)), 3_500L), nowMs = 3_500L)
        assertEquals(1, sessionSameId.currentFadingGhosts().size)

        // At t=4_500L (alpha=0.60f), trailing id=1 moves within 5.0 m (<= 6.0 m) AND id=2 reappears listed SECOND!
        val tReappear = 4_500L
        sessionSameId.ingest(
            state(
                listOf(
                    trailingEstablished.copy(rangeMeters = 52.5f),
                    occludedCar.copy(rangeMeters = 47.0f)
                ),
                tReappear
            ),
            nowMs = tReappear
        )
        assertTrue("Ghost must be absorbed with zero duplicates", sessionSameId.currentFadingGhosts().isEmpty())
        assertEquals(
            "Same-ID target listed after established trailing car must inherit ghost's 0.60f alpha (not 0.25f)",
            0.60f,
            sessionSameId.evaluateActiveAlpha(2, nowMs = tReappear),
            0.01f
        )

        // Case 2: Newly appearing target (id=302) listed AFTER established trailing car (id=1) claims ghost by proximity
        val sessionNewId = RadarPresenceEnvelopeSession()
        sessionNewId.ingest(state(listOf(trailingEstablished, occludedCar), 0L), nowMs = 0L)
        sessionNewId.ingest(state(listOf(trailingEstablished.copy(rangeMeters = 52.0f), occludedCar), 3_000L), nowMs = 3_000L)
        sessionNewId.ingest(state(listOf(trailingEstablished.copy(rangeMeters = 56.0f)), 3_500L), nowMs = 3_500L)
        val tNewId = 4_750L // ghost alpha = 0.50f
        sessionNewId.ingest(
            state(
                listOf(
                    trailingEstablished.copy(rangeMeters = 52.0f),
                    car(302, 47.5f, 10.0f, lateralM = 0.1f, lane = LaneState.IN_RIDER_LANE)
                ),
                tNewId
            ),
            nowMs = tNewId
        )
        assertTrue("Ghost must be absorbed with zero duplicates", sessionNewId.currentFadingGhosts().isEmpty())
        assertEquals(
            "Newly appearing target must inherit ghost's 0.50f alpha ahead of already-established trailing car",
            0.50f,
            sessionNewId.evaluateActiveAlpha(302, nowMs = tNewId),
            0.01f
        )

        // Case 3: Closest spatial match wins when two newly appearing targets overlap the same ghost
        val sessionClosest = RadarPresenceEnvelopeSession()
        sessionClosest.ingest(state(listOf(occludedCar), 0L), nowMs = 0L)
        sessionClosest.ingest(state(listOf(occludedCar), 3_000L), nowMs = 3_000L)
        sessionClosest.ingest(state(emptyList(), 3_500L), nowMs = 3_500L)
        val tClosest = 4_500L // ghost alpha = 0.60f at 48.0 m
        sessionClosest.ingest(
            state(
                listOf(
                    car(401, 53.5f, 10.0f, lateralM = 0.0f, lane = LaneState.IN_RIDER_LANE), // 5.5 m away
                    car(402, 48.2f, 10.0f, lateralM = 0.0f, lane = LaneState.IN_RIDER_LANE) // 0.2 m away
                ),
                tClosest
            ),
            nowMs = tClosest
        )
        assertTrue(sessionClosest.currentFadingGhosts().isEmpty())
        assertEquals(0.60f, sessionClosest.evaluateActiveAlpha(402, nowMs = tClosest), 0.01f)
        assertEquals(0.25f, sessionClosest.evaluateActiveAlpha(401, nowMs = tClosest), 0.01f)
    }

    @Test
    @Tst("TST-TRK-112.5")
    fun passOutTopSkips2500MsGhostWhileStandstillResumeFades045fTo0fOver2500Ms_tstTrk112_5() {
        val session = RadarPresenceEnvelopeSession()
        // Close overtaking car (3.0 m @ 12 m/s -> PASS_OUT_TOP) + standstill-held car (15.0 m @ 0 m/s)
        val overtakingCar = car(1, 3.0f, 12.0f, ThreatLevel.FAST_APPROACHING, lateralM = -1.5f)
        val stoppedCar = car(2, 15.0f, 0.0f, ThreatLevel.NONE, lateralM = 0.0f, lane = LaneState.IN_RIDER_LANE)
        session.ingest(
            radarState = state(listOf(overtakingCar, stoppedCar), 1_000L),
            standstillHeldTargetIds = setOf(2),
            maxRangeMeters = 175.0f,
            has2DLateralData = true,
            isSmartOverlay = true,
            nowMs = 1_000L
        )
        assertEquals(RADAR_STANDSTILL_MARKER_ALPHA, session.evaluateActiveAlpha(2, isStandstillHeld = true, nowMs = 1_000L), 0.001f)

        // Both depart: overtakingCar -> PASS_OUT_TOP (NO 2.5 s ghost!), stoppedCar -> smooth 0.45f -> 0.0f ghost!
        session.ingest(
            radarState = state(emptyList(), 2_000L),
            standstillHeldTargetIds = emptySet(),
            maxRangeMeters = 140.0f,
            has2DLateralData = false,
            isSmartOverlay = true,
            nowMs = 2_000L
        )
        val ghosts = session.currentFadingGhosts()
        assertEquals("Only standstill car spawns 2.5 s ghost; PASS_OUT_TOP must not linger", 1, ghosts.size)
        val standstillGhost = ghosts.single()
        assertEquals(2, standstillGhost.target.targetId)
        assertTrue(standstillGhost.isStandstillGhost)
        assertEquals(15.0f, standstillGhost.frozenRangeMeters, 0.01f)
        assertEquals(0.45f, session.evaluateGhostAlpha(standstillGhost, 2_000L), 0.001f)
        assertEquals(0.225f, session.evaluateGhostAlpha(standstillGhost, 3_250L), 0.005f)
        assertEquals(0.0f, session.evaluateGhostAlpha(standstillGhost, 4_500L), 0.001f)

        // Disconnect / inactive overlay clears fading ghosts immediately (0 ms)
        session.ingest(
            radarState = state(emptyList(), 3_000L, connection = RadarConnectionState.DISCONNECTED_ERROR),
            isConnectedAndActive = false,
            nowMs = 3_000L
        )
        assertTrue("Disconnect/inactive must clear fading ghosts with 0 ms lag", session.currentFadingGhosts().isEmpty())
        assertFalse(session.hasActiveAnimationAt(3_000L))
    }

    @Test
    @Tst("TST-TRK-112.6")
    fun zeroIdleAnimationWhenClearOrStandstillAndCompactStripPassOutExcluded_tstTrk112_6() {
        val session = RadarPresenceEnvelopeSession()
        // Clear road -> 0 active animations
        session.ingest(state(emptyList(), 0L), nowMs = 0L)
        assertFalse(session.hasActiveAnimationAt(0L))

        // Steady standstill hold -> 0 active animations
        val stopped = car(5, 18.0f, 0.0f, ThreatLevel.NONE, lateralM = 0.0f, lane = LaneState.IN_RIDER_LANE)
        session.ingest(state(listOf(stopped), 1_000L), standstillHeldTargetIds = setOf(5), nowMs = 1_000L)
        assertFalse("Standstill-held target at steady 0.45f must not tick withFrameNanos", session.hasActiveAnimationAt(1_000L))

        // Compact Strip close overtake (1.5 m @ 12 m/s -> PASS_OUT_TOP) must NOT linger as 2.5 s ghost
        val compactSession = RadarPresenceEnvelopeSession()
        compactSession.ingest(
            radarState = state(listOf(car(9, 1.5f, 12.0f, lateralM = null, lane = LaneState.UNKNOWN)), 1_000L),
            isSmartOverlay = false,
            nowMs = 1_000L
        )
        compactSession.ingest(
            radarState = state(emptyList(), 1_500L),
            isSmartOverlay = false,
            nowMs = 1_500L
        )
        assertTrue("Compact Strip close overtake must not spawn 2.5 s lingering ghost", compactSession.currentFadingGhosts().isEmpty())
        assertFalse(compactSession.hasActiveAnimationAt(1_500L))
    }
}
