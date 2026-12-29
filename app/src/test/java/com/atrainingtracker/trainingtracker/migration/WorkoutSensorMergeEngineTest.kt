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

package com.atrainingtracker.trainingtracker.migration

import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrInterval
import com.atrainingtracker.trainingtracker.repositories.ExistingSampleAnchor
import com.atrainingtracker.trainingtracker.repositories.WorkoutSensorMergeRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for [WorkoutSensorMergeEngine] alignment math, boundary tolerance,
 * Null-Island rejection, structural column exclusion, RR overlap windowing, and `GC_DATA` OR-merge
 * (`REQ-MIG-063.2`, `TST-MIG-063.2`).
 */
// Linked test specs: TST-MIG-063.2
class WorkoutSensorMergeEngineTest {

    @Test
    fun alignIncomingSamples_matchesExactAndPlusMinus2000msBoundaryAndRejects2001ms() {
        val t0 = 1_700_000_000_000L
        val existing = listOf(
            ExistingSampleAnchor(rowId = 1L, timeEpochMs = t0),
            ExistingSampleAnchor(rowId = 2L, timeEpochMs = t0 + 10_000L),
            ExistingSampleAnchor(rowId = 3L, timeEpochMs = t0 + 20_000L),
            ExistingSampleAnchor(rowId = 4L, timeEpochMs = t0 + 30_000L)
        )
        val incoming = listOf(
            IncomingSamplePoint(t0, mapOf(SensorType.POWER to 200.0)),                // 0 ms -> match
            IncomingSamplePoint(t0 + 12_000L, mapOf(SensorType.POWER to 250.0)),      // +2000 ms -> match
            IncomingSamplePoint(t0 + 18_000L, mapOf(SensorType.POWER to 275.0)),      // -2000 ms -> match
            IncomingSamplePoint(t0 + 32_001L, mapOf(SensorType.POWER to 300.0))       // +2001 ms -> reject
        )

        val updates = WorkoutSensorMergeEngine.alignIncomingSamples(
            existingTimeline = existing,
            incomingPoints = incoming,
            eligibleSensors = setOf(SensorType.POWER),
            toleranceMs = 2_000L
        )

        assertEquals(3, updates.size)
        assertEquals(1L, updates[0].rowId)
        assertEquals(200.0, updates[0].values[SensorType.POWER])
        assertEquals(2L, updates[1].rowId)
        assertEquals(250.0, updates[1].values[SensorType.POWER])
        assertEquals(3L, updates[2].rowId)
        assertEquals(275.0, updates[2].values[SensorType.POWER])
    }

    @Test
    fun alignIncomingSamples_equidistantTieBreakPrefersEarlierSample() {
        val t0 = 1_700_000_000_000L
        val existing = listOf(ExistingSampleAnchor(rowId = 10L, timeEpochMs = t0 + 1_000L))
        val incoming = listOf(
            IncomingSamplePoint(t0, mapOf(SensorType.POWER to 180.0)),
            IncomingSamplePoint(t0 + 2_000L, mapOf(SensorType.POWER to 220.0))
        )

        val updates = WorkoutSensorMergeEngine.alignIncomingSamples(
            existingTimeline = existing,
            incomingPoints = incoming,
            eligibleSensors = setOf(SensorType.POWER)
        )

        assertEquals(1, updates.size)
        assertEquals(180.0, updates[0].values[SensorType.POWER])
    }

    @Test
    fun alignIncomingSamples_enforcesAtomicGpsPairPerRowAndNullIslandFilter() {
        assertTrue(WorkoutSensorMergeEngine.isNullIsland(0.0, 0.0))
        assertTrue(WorkoutSensorMergeEngine.isNullIsland(1e-6, -1e-6))
        assertTrue(WorkoutSensorMergeEngine.isNullIsland(Double.NaN, 13.4))
        assertFalse(WorkoutSensorMergeEngine.isNullIsland(48.1351, 11.5820))

        val t0 = 1_700_000_000_000L
        val existing = listOf(
            ExistingSampleAnchor(rowId = 1L, timeEpochMs = t0),
            ExistingSampleAnchor(rowId = 2L, timeEpochMs = t0 + 5_000L)
        )
        val incoming = listOf(
            // Missing LONGITUDE -> must drop LATITUDE atomically
            IncomingSamplePoint(t0, mapOf(SensorType.LATITUDE to 48.1351, SensorType.POWER to 210.0)),
            // Both LATITUDE & LONGITUDE present -> kept
            IncomingSamplePoint(t0 + 5_000L, mapOf(SensorType.LATITUDE to 48.1355, SensorType.LONGITUDE to 11.5825))
        )

        val updates = WorkoutSensorMergeEngine.alignIncomingSamples(
            existingTimeline = existing,
            incomingPoints = incoming,
            eligibleSensors = setOf(SensorType.LATITUDE, SensorType.LONGITUDE, SensorType.POWER)
        )

        assertEquals(2, updates.size)
        assertNull(updates[0].values[SensorType.LATITUDE])
        assertNull(updates[0].values[SensorType.LONGITUDE])
        assertEquals(210.0, updates[0].values[SensorType.POWER])
        assertEquals(48.1355, updates[1].values[SensorType.LATITUDE])
        assertEquals(11.5825, updates[1].values[SensorType.LONGITUDE])
    }

    @Test
    fun eligibleMergeSensors_excludesStructuralTimelineAndBitmaskColumns() {
        val excluded = listOf(
            SensorType.TIME_ACTIVE,
            SensorType.TIME_TOTAL,
            SensorType.TIME_LAP,
            SensorType.TIME_OF_DAY,
            SensorType.LAP_NR,
            SensorType.SENSORS,
            SensorType.ACCUMULATED_SENSORS,
            SensorType.PHONE_BATTERY,
            SensorType.BATTERY_REMAINING_TIME,
            SensorType.LINE_DISTANCE_m
        )
        for (sensor in excluded) {
            assertFalse("Structural sensor $sensor must not be merge-eligible", sensor in WorkoutSensorMergeEngine.ELIGIBLE_MERGE_SENSORS)
        }

        val included = listOf(
            SensorType.LATITUDE, SensorType.LONGITUDE, SensorType.ALTITUDE,
            SensorType.HR, SensorType.POWER, SensorType.CADENCE,
            SensorType.PEDAL_POWER_BALANCE, SensorType.PEDAL_SMOOTHNESS_L, SensorType.TORQUE_EFFECTIVENESS_R,
            SensorType.VERTICAL_OSCILLATION, SensorType.GROUND_CONTACT_TIME,
            SensorType.TEMPERATURE, SensorType.RADAR_VEHICLE_COUNT
        )
        for (sensor in included) {
            assertTrue("Sensor $sensor must be merge-eligible", sensor in WorkoutSensorMergeEngine.ELIGIBLE_MERGE_SENSORS)
        }
    }

    @Test
    fun hasOverlappingRrBeats_checksTimelineWindowWithinTolerance() {
        val t0 = 1_700_000_000_000L
        val timeline = listOf(
            ExistingSampleAnchor(1L, t0),
            ExistingSampleAnchor(2L, t0 + 60_000L)
        )
        val overlappingBeat = listOf(
            WorkoutRrInterval(workoutId = 1L, beatIndex = 0, beatTimestampMs = t0 + 62_000L, rrMs = 800f, artifactFlag = 0, gapBeats = 0)
        )
        val nonOverlappingBeat = listOf(
            WorkoutRrInterval(workoutId = 1L, beatIndex = 0, beatTimestampMs = t0 + 62_001L, rrMs = 800f, artifactFlag = 0, gapBeats = 0)
        )

        assertTrue(WorkoutSensorMergeEngine.hasOverlappingRrBeats(overlappingBeat, timeline, 2_000L))
        assertFalse(WorkoutSensorMergeEngine.hasOverlappingRrBeats(nonOverlappingBeat, timeline, 2_000L))
    }

    @Test
    fun mergeGcDataFlags_preservesExistingFlagsAndOrMergesNewStreams() {
        val existing = "T---H---G--"
        val merged = WorkoutSensorMergeRepository.mergeGcDataFlags(
            existing,
            setOf(SensorType.POWER, SensorType.CADENCE, SensorType.ALTITUDE)
        )
        assertEquals("T--PHC-AG--", merged)
    }

    @Test
    fun alignIncomingSamples_sparseMissingSensorNotShadowedByDenserExistingSensor() {
        // Stage 6 Bounce 1/5 Finding 1a: existing HR at t=0s, 2s; incoming has denser HR at 0s, 1s, 2s
        // while missing POWER only appears at t=1s (within ±2 s of both 0s and 2s).
        val t0 = 1_700_000_000_000L
        val existing = listOf(
            ExistingSampleAnchor(rowId = 1L, timeEpochMs = t0),
            ExistingSampleAnchor(rowId = 2L, timeEpochMs = t0 + 2_000L)
        )
        val incoming = listOf(
            IncomingSamplePoint(t0, mapOf(SensorType.HR to 140)),
            IncomingSamplePoint(t0 + 1_000L, mapOf(SensorType.HR to 142, SensorType.POWER to 255.0)),
            IncomingSamplePoint(t0 + 2_000L, mapOf(SensorType.HR to 144))
        )

        val updates = WorkoutSensorMergeEngine.alignIncomingSamples(
            existingTimeline = existing,
            incomingPoints = incoming,
            eligibleSensors = setOf(SensorType.POWER),
            toleranceMs = 2_000L
        )

        assertEquals(2, updates.size)
        assertEquals(1L, updates[0].rowId)
        assertEquals(255.0, updates[0].values[SensorType.POWER])
        assertNull("Non-eligible HR must not be written", updates[0].values[SensorType.HR])
        assertEquals(2L, updates[1].rowId)
        assertEquals(255.0, updates[1].values[SensorType.POWER])
    }

    @Test
    fun alignIncomingSamples_coalescesDuplicateTimestampSplitRecordsPreservingAtomicGpsPair() {
        // Stage 6 Bounce 1/5 Finding 1b: incoming splits sensors across duplicate timestamps at t0
        // and includes a partial-GPS record at t1 that must not pair with a stray coordinate.
        val t0 = 1_700_000_000_000L
        val existing = listOf(
            ExistingSampleAnchor(rowId = 10L, timeEpochMs = t0),
            ExistingSampleAnchor(rowId = 11L, timeEpochMs = t0 + 10_000L)
        )
        val incoming = listOf(
            IncomingSamplePoint(t0, mapOf(SensorType.POWER to 240.0)),
            IncomingSamplePoint(t0, mapOf(SensorType.CADENCE to 90.0, SensorType.LATITUDE to 48.1351, SensorType.LONGITUDE to 11.5820)),
            // Malformed split GPS at t0+10s across two records must NOT synthesize a pair
            IncomingSamplePoint(t0 + 10_000L, mapOf(SensorType.LATITUDE to 48.1400, SensorType.POWER to 260.0)),
            IncomingSamplePoint(t0 + 10_000L, mapOf(SensorType.LONGITUDE to 11.5900, SensorType.CADENCE to 92.0))
        )

        val updates = WorkoutSensorMergeEngine.alignIncomingSamples(
            existingTimeline = existing,
            incomingPoints = incoming,
            eligibleSensors = setOf(SensorType.POWER, SensorType.CADENCE, SensorType.LATITUDE, SensorType.LONGITUDE),
            toleranceMs = 2_000L
        )

        assertEquals(2, updates.size)
        assertEquals(240.0, updates[0].values[SensorType.POWER])
        assertEquals(90.0, updates[0].values[SensorType.CADENCE])
        assertEquals(48.1351, updates[0].values[SensorType.LATITUDE])
        assertEquals(11.5820, updates[0].values[SensorType.LONGITUDE])

        assertEquals(260.0, updates[1].values[SensorType.POWER])
        assertEquals(92.0, updates[1].values[SensorType.CADENCE])
        assertNull("Split LATITUDE without paired LONGITUDE in same record must be dropped", updates[1].values[SensorType.LATITUDE])
        assertNull("Split LONGITUDE without paired LATITUDE in same record must be dropped", updates[1].values[SensorType.LONGITUDE])
    }
}
