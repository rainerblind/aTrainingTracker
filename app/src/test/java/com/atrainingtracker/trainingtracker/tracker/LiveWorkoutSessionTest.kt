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

package com.atrainingtracker.trainingtracker.tracker

import com.atrainingtracker.banalservice.sensor.SensorType
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [LiveWorkoutSession] running statistics and spatial coordinate binding (REQ-MAP-019, ATT-499).
 */
// Linked test specs: TST-MAP-021
class LiveWorkoutSessionTest {

    @Test
    fun testLateSpatialBindingForMin() {
        val session = LiveWorkoutSession(1L, setOf(SensorType.ALTITUDE))

        // 1. Initial reading arrives before GPS satellite fix (position is null)
        session.addSample(SensorType.ALTITUDE, 1283.0, null)
        val stats1 = session.sensorStats[SensorType.ALTITUDE]
        assertNotNull(stats1)
        assertEquals(1283.0, stats1!!.min, 1e-4)
        assertNull(stats1.minPos)

        // 2. GPS fix acquired at the trailhead at the same baseline elevation
        val trailheadPos = LatLng(46.8833, 11.7542)
        session.addSample(SensorType.ALTITUDE, 1283.0, trailheadPos)
        assertNull("Prior RunningStats snapshot must remain immutable (REQ-STB-034.1)", stats1.minPos)
        val stats2 = session.sensorStats[SensorType.ALTITUDE]!!
        assertEquals(1283.0, stats2.min, 1e-4)
        assertNotNull(stats2.minPos)
        assertEquals(trailheadPos.latitude, stats2.minPos.latitude, 1e-6)
        assertEquals(trailheadPos.longitude, stats2.minPos.longitude, 1e-6)

        // 3. Ascending: higher altitude readings should NOT overwrite min or minPos
        val midClimbPos = LatLng(46.8900, 11.7600)
        session.addSample(SensorType.ALTITUDE, 1380.0, midClimbPos)
        val stats3 = session.sensorStats[SensorType.ALTITUDE]!!
        assertEquals(1283.0, stats3.min, 1e-4)
        assertEquals(trailheadPos.latitude, stats3.minPos.latitude, 1e-6)
        assertEquals(trailheadPos.longitude, stats3.minPos.longitude, 1e-6)
    }

    @Test
    fun testLateSpatialBindingForMax() {
        val session = LiveWorkoutSession(2L, setOf(SensorType.SPEED_mps))

        // Initial speed peak arrives before GPS fix
        session.addSample(SensorType.SPEED_mps, 8.5, null)
        val stats = session.sensorStats[SensorType.SPEED_mps]
        assertNotNull(stats)
        assertEquals(8.5, stats!!.max, 1e-4)
        assertNull(stats.maxPos)

        // Position arrives matching the max value
        val sprintPos = LatLng(46.8850, 11.7550)
        session.addSample(SensorType.SPEED_mps, 8.5, sprintPos)
        assertNull("Prior RunningStats snapshot must remain immutable (REQ-STB-034.1)", stats.maxPos)
        val updatedStats = session.sensorStats[SensorType.SPEED_mps]!!
        assertEquals(8.5, updatedStats.max, 1e-4)
        assertEquals(sprintPos.latitude, updatedStats.maxPos.latitude, 1e-6)
        assertEquals(sprintPos.longitude, updatedStats.maxPos.longitude, 1e-6)
    }

    @Test
    fun testAltitudeCorrectionPreservesAnchoredMinPosition() {
        val session = LiveWorkoutSession(3L, setOf(SensorType.ALTITUDE))
        val startPos = LatLng(46.8800, 11.7500)
        session.addSample(SensorType.ALTITUDE, 1200.0, startPos)

        val stats = session.sensorStats[SensorType.ALTITUDE]
        assertNotNull(stats)
        assertEquals(1200.0, stats!!.min, 1e-4)
        assertEquals(startPos.latitude, stats.minPos.latitude, 1e-6)

        // Mid-workout calibration offset of +83.0m
        session.applyAltitudeCorrection(83.0)
        assertEquals("Prior snapshot must remain detached at 1200.0", 1200.0, stats.min, 1e-4)
        val updatedStats = session.sensorStats[SensorType.ALTITUDE]!!
        assertEquals(1283.0, updatedStats.min, 1e-4)
        assertEquals(startPos.latitude, updatedStats.minPos.latitude, 1e-6)
    }

    /**
     * TST-TRK-023.1 & TST-TRK-023.4: Verifies that rehydrateStreams restores startLatLng, lastLatLng,
     * raw/sampled coordinate streams, altitude/distance streams, and seeds lastLatE5/lastLngE5/lastAltE2/lastDistE2
     * so the next 20s stream increment computes a true delta rather than a jump from 0.
     */
    @Test
    fun testRehydrateStreams_restoresStartAndLastLatLng_andContinuesDeltaEncodingFromLastSample() {
        val session = LiveWorkoutSession(10L, setOf(SensorType.ALTITUDE, SensorType.DISTANCE_m))
        val p1 = LatLng(48.1000, 11.5000)
        val p2 = LatLng(48.1050, 11.5050)
        val p3 = LatLng(48.1100, 11.5100)

        session.rehydrateStreams(
            listOf(p1, p2, p3),
            listOf(500.0, 510.0, 525.0),
            listOf(0.0, 400.0, 1000.0)
        )

        assertNotNull(session.startLatLng)
        assertNotNull(session.lastLatLng)
        assertEquals(p1.latitude, session.startLatLng.latitude, 1e-6)
        assertEquals(p3.latitude, session.lastLatLng.latitude, 1e-6)
        assertEquals(3, session.rawLatLngs.size)
        assertEquals(3, session.sampledLatLngs.size)
        assertEquals(listOf(500.0, 510.0, 525.0), session.sampledAltitudes)
        assertEquals(listOf(0.0, 400.0, 1000.0), session.sampledDistances)

        // Post-resume: advance 20 steps to emit a new StreamIncrement at p4, 532.0m (+7m above 525.0m), 1150.0m (+150m above 1000.0m)
        val p4 = LatLng(48.1150, 11.5150)
        var increment: LiveWorkoutSession.StreamIncrement? = null
        for (i in 1..20) {
            increment = session.recordStreamPoint(p4, 532.0, 1150.0)
        }
        assertNotNull("20th post-resume step must emit a StreamIncrement", increment)
        assertEquals(4, session.sampledLatLngs.size)
        assertEquals(listOf(500.0, 510.0, 525.0, 532.0), session.sampledAltitudes)
        assertEquals(listOf(0.0, 400.0, 1000.0, 1150.0), session.sampledDistances)

        // Verify that concatenating the pre-resume encoded stream + post-resume increment decodes to the exact 4 values (no jump from 0)
        val preEncodedAlt = com.atrainingtracker.trainingtracker.util.NumericalEncodingUtils.encodeDoubles(listOf(500.0, 510.0, 525.0))
        val combinedAlt = com.atrainingtracker.trainingtracker.util.NumericalEncodingUtils.decodeDoubles(preEncodedAlt + increment!!.altitudeIncrement)
        assertEquals(listOf(500.0, 510.0, 525.0, 532.0), combinedAlt)

        val preEncodedDist = com.atrainingtracker.trainingtracker.util.NumericalEncodingUtils.encodeDoubles(listOf(0.0, 400.0, 1000.0))
        val combinedDist = com.atrainingtracker.trainingtracker.util.NumericalEncodingUtils.decodeDoubles(preEncodedDist + increment.distanceIncrement)
        assertEquals(listOf(0.0, 400.0, 1000.0, 1150.0), combinedDist)
    }

    /**
     * TST-TRK-023.1 Boundary Check: Verifies that rehydrateStreams with null or empty lists
     * leaves startLatLng and lastLatLng null and does not insert dummy (0.0, 0.0) points.
     */
    @Test
    fun testRehydrateStreams_emptyOrNullLists_doesNotCrashOrPopulateDummyCoords() {
        val session = LiveWorkoutSession(11L, setOf(SensorType.ALTITUDE))
        session.rehydrateStreams(null, emptyList(), null)

        assertNull(session.startLatLng)
        assertNull(session.lastLatLng)
        assertEquals(0, session.rawLatLngs.size)
        assertEquals(0, session.sampledLatLngs.size)
        assertEquals(0, session.sampledAltitudes.size)
        assertEquals(0, session.sampledDistances.size)
    }

    /**
     * TST-TRK-023.2: Verifies that rehydrateSensorStats preserves pre-resume MIN/MAX values and
     * spatial coordinates, uses the persisted sample count for mid-workout sensors, and keeps newly
     * paired post-resume sensors isolated with count = 0 before their first post-resume sample.
     */
    @Test
    fun testRehydrateSensorStats_preservesMinMaxAndWeightedAvg_includingMidWorkoutCountAndNewlyPairedSensor() {
        val session = LiveWorkoutSession(
            12L,
            setOf(SensorType.HR, SensorType.POWER, SensorType.CADENCE)
        )
        val minHrPos = LatLng(48.1000, 11.5000)
        val maxHrPos = LatLng(48.1200, 11.5200)

        // HR was active for the full 100s pre-resume segment (avg = 140 bpm)
        session.rehydrateSensorStats(SensorType.HR, 110.0, minHrPos, 175.0, maxHrPos, 140.0, 100)

        // POWER was paired mid-workout and only recorded 20 samples before pause (avg = 250 W),
        // even though workout active time was 100s.
        val maxPowerPos = LatLng(48.1150, 11.5150)
        session.rehydrateSensorStats(SensorType.POWER, 100.0, null, 450.0, maxPowerPos, 250.0, 20)

        // Post-resume: add 20 HR samples at 160 bpm -> combined avg over 120 samples = (140*100 + 160*20)/120 = 143.3333
        val postResumePos = LatLng(48.1300, 11.5300)
        for (i in 1..20) {
            session.addSample(SensorType.HR, 160.0, postResumePos)
        }
        val hrStats = session.sensorStats[SensorType.HR]!!
        assertEquals(110.0, hrStats.min, 1e-4)
        assertEquals(minHrPos.latitude, hrStats.minPos.latitude, 1e-6)
        assertEquals(175.0, hrStats.max, 1e-4)
        assertEquals(maxHrPos.latitude, hrStats.maxPos.latitude, 1e-6)
        assertEquals(120, hrStats.count)
        assertEquals(143.3333, hrStats.average, 1e-3)

        // Post-resume: add 20 POWER samples at 300 W -> combined avg over 40 samples = (250*20 + 300*20)/40 = 275.0 W
        for (i in 1..20) {
            session.addSample(SensorType.POWER, 300.0, postResumePos)
        }
        val powerStats = session.sensorStats[SensorType.POWER]!!
        assertEquals(100.0, powerStats.min, 1e-4)
        assertEquals(450.0, powerStats.max, 1e-4)
        assertEquals(maxPowerPos.latitude, powerStats.maxPos.latitude, 1e-6)
        assertEquals(40, powerStats.count)
        assertEquals(275.0, powerStats.average, 1e-4)

        // Newly paired CADENCE sensor after resume (had no pre-resume extrema rows)
        session.addSample(SensorType.CADENCE, 90.0, postResumePos)
        val cadenceStats = session.sensorStats[SensorType.CADENCE]!!
        assertEquals(1, cadenceStats.count)
        assertEquals(90.0, cadenceStats.min, 1e-4)
        assertEquals(90.0, cadenceStats.max, 1e-4)
        assertEquals(90.0, cadenceStats.average, 1e-4)
    }

    /**
     * TST-UI-029 (REQ-UI-009, REQ-UI-110): Verifies session isolation when starting a fresh
     * workout session immediately after stopping a previous tracked session.
     */
    @Test
    fun testNewSession_startsCleanWithZeroLeakedTrackOrExtremaFromPriorSession_TST_UI_029() {
        // TST-UI-029
        val firstSession = LiveWorkoutSession(100L, setOf(SensorType.HR, SensorType.ALTITUDE))
        firstSession.rehydrateStreams(
            listOf(LatLng(48.10, 11.50), LatLng(48.11, 11.51)),
            listOf(500.0, 520.0),
            listOf(0.0, 150.0)
        )
        firstSession.addSample(SensorType.HR, 165.0, LatLng(48.11, 11.51))
        assertEquals(2, firstSession.rawLatLngs.size)
        assertEquals(165.0, firstSession.sensorStats[SensorType.HR]!!.max, 1e-4)

        val secondSession = LiveWorkoutSession(101L, setOf(SensorType.HR, SensorType.ALTITUDE))
        assertNull(secondSession.startLatLng)
        assertNull(secondSession.lastLatLng)
        assertEquals(0, secondSession.rawLatLngs.size)
        assertEquals(0, secondSession.sampledLatLngs.size)
        assertNull(secondSession.sensorStats[SensorType.HR])
        assertTrue(secondSession.sensorStats.isEmpty())
    }

    /**
     * TST-STB-034.1: Verifies addSample() and RunningStats.addValue() reject NaN/+Inf/-Inf,
     * preserving finite min/max/avg/last and spatial anchors.
     */
    @Test
    fun testAddSample_rejectsNaNAndInfinityWithoutPoisoningRunningStats_TST_STB_034_1() {
        val session = LiveWorkoutSession(20L, setOf(SensorType.HR, SensorType.ALTITUDE, SensorType.SPEED_mps))
        val validPos = LatLng(48.10, 11.50)

        assertTrue(session.addSample(SensorType.HR, 150.0, validPos) != 0)
        assertTrue(session.addSample(SensorType.ALTITUDE, 520.0, validPos) != 0)
        assertTrue(session.addSample(SensorType.SPEED_mps, 6.0, validPos) != 0)

        // Non-finite samples must return 0 and leave stats + anchors untouched
        assertEquals(0, session.addSample(SensorType.HR, Double.NaN, LatLng(49.0, 12.0)))
        assertEquals(0, session.addSample(SensorType.HR, Double.POSITIVE_INFINITY, LatLng(49.0, 12.0)))
        assertEquals(0, session.addSample(SensorType.HR, Double.NEGATIVE_INFINITY, LatLng(49.0, 12.0)))
        assertEquals(0, session.addSample(SensorType.ALTITUDE, Double.NaN, LatLng(49.0, 12.0)))
        assertEquals(0, session.addSample(SensorType.SPEED_mps, Double.POSITIVE_INFINITY, LatLng(49.0, 12.0)))

        val hr = session.sensorStats[SensorType.HR]!!
        assertEquals(1, hr.count)
        assertEquals(150.0, hr.min, 1e-4)
        assertEquals(150.0, hr.max, 1e-4)
        assertEquals(150.0, hr.average, 1e-4)
        assertEquals(150.0, hr.last, 1e-4)
        assertEquals(48.10, session.lastLatLng.latitude, 1e-6)

        val alt = session.sensorStats[SensorType.ALTITUDE]!!
        assertEquals(1, alt.count)
        assertEquals(520.0, alt.average, 1e-4)

        // Direct RunningStats.addValue also rejects non-finite values
        val direct = LiveWorkoutSession.RunningStats()
        assertEquals(0, direct.addValue(Double.NaN, validPos, true))
        assertEquals(0, direct.addValue(Double.POSITIVE_INFINITY, validPos, true))
        assertEquals(0, direct.count)
    }

    /**
     * TST-STB-034.1: Verifies recordStreamPoint() rejects out-of-range or non-finite initial altitude
     * when sampledAltitudes is empty, holds last valid once started, and rejects non-finite distance/LatLng.
     */
    @Test
    fun testRecordStreamPoint_rejectsInvalidInitialAltitudeAndNonFiniteStreams_TST_STB_034_1() {
        val session = LiveWorkoutSession(21L, setOf(SensorType.ALTITUDE))
        val nanLatLng = LatLng(Double.NaN, 11.5)
        val validPos = LatLng(48.10, 11.50)

        // 20 steps with out-of-range initial altitude (-2000 m), NaN distance, and NaN LatLng
        var inc1: LiveWorkoutSession.StreamIncrement? = null
        repeat(20) {
            inc1 = session.recordStreamPoint(nanLatLng, -2000.0, Double.NaN)
        }
        assertNotNull(inc1)
        assertTrue("Initial out-of-range altitude must be rejected", session.sampledAltitudes.isEmpty())
        assertEquals("", inc1!!.altitudeIncrement)
        assertTrue("Non-finite distance must be rejected", session.sampledDistances.isEmpty())
        assertTrue("Non-finite LatLng must be rejected from rawLatLngs", session.rawLatLngs.isEmpty())
        assertTrue("Non-finite LatLng must be rejected from sampledLatLngs", session.sampledLatLngs.isEmpty())

        // Another 20 steps with NaN initial altitude -> still rejected
        var inc2: LiveWorkoutSession.StreamIncrement? = null
        repeat(20) {
            inc2 = session.recordStreamPoint(validPos, Double.NaN, Double.POSITIVE_INFINITY)
        }
        assertNotNull(inc2)
        assertTrue("Initial NaN altitude must be rejected", session.sampledAltitudes.isEmpty())
        assertEquals("", inc2!!.altitudeIncrement)
        assertEquals(20, session.rawLatLngs.size)

        // Valid initial altitude 500 m -> accepted and becomes delta anchor
        var inc3: LiveWorkoutSession.StreamIncrement? = null
        repeat(20) {
            inc3 = session.recordStreamPoint(validPos, 500.0, 100.0)
        }
        assertNotNull(inc3)
        assertEquals(listOf(500.0), session.sampledAltitudes)
        assertEquals(listOf(100.0), session.sampledDistances)

        // Subsequent out-of-range altitude (15000 m) -> holds last valid (500 m)
        repeat(20) {
            session.recordStreamPoint(validPos, 15000.0, 200.0)
        }
        assertEquals(listOf(500.0, 500.0), session.sampledAltitudes)
    }

    /**
     * TST-STB-034.1: Verifies getSensorStats() and getSensorStatsSnapshot() return detached immutable
     * snapshots whose addValue()/rehydrate() throw UnsupportedOperationException (even for NaN input).
     */
    @Test
    fun testGetSensorStats_returnsImmutableDetachedSnapshots_TST_STB_034_1() {
        val session = LiveWorkoutSession(22L, setOf(SensorType.POWER))
        session.addSample(SensorType.POWER, 200.0, null)

        val snapFromMap = session.sensorStats[SensorType.POWER]!!
        val snapDirect = session.getSensorStatsSnapshot(SensorType.POWER)!!
        assertTrue(snapFromMap.isImmutable)
        assertTrue(snapDirect.isImmutable)

        // Mutating session later must NOT alter previously captured snapshots
        session.addSample(SensorType.POWER, 400.0, null)
        assertEquals(200.0, snapFromMap.max, 1e-4)
        assertEquals(1, snapFromMap.count)
        assertEquals(400.0, session.getSensorStatsSnapshot(SensorType.POWER)!!.max, 1e-4)

        // Immutable check must fire before !Double.isFinite check
        var threwOnNaN = false
        try {
            snapFromMap.addValue(Double.NaN, null, true)
        } catch (_: UnsupportedOperationException) {
            threwOnNaN = true
        }
        assertTrue("Immutable snapshot addValue(NaN) must throw UnsupportedOperationException", threwOnNaN)

        var threwOnRehydrate = false
        try {
            snapDirect.rehydrate(100.0, 300.0, 200.0, 5)
        } catch (_: UnsupportedOperationException) {
            threwOnRehydrate = true
        }
        assertTrue("Immutable snapshot rehydrate() must throw UnsupportedOperationException", threwOnRehydrate)
    }
}
