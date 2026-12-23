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

package com.atrainingtracker.trainingtracker.migration.parsers

import android.content.ContentValues
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.migration.ParsedLap
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pure-JVM unit tests for [WorkoutDistanceNormalizer] (`REQ-MIG-073.1`, `REQ-MIG-073.2`, `TST-MIG-073.1`).
 */
class WorkoutDistanceNormalizerTest {

    @After
    fun tearDown() {
        unmockkAll()
    }

    private fun mockCvRecorder(): Pair<ContentValues, MutableMap<String, Double>> {
        val store = mutableMapOf<String, Double>()
        val cv = mockk<ContentValues>(relaxed = true)
        every { cv.put(any<String>(), any<Double>()) } answers {
            store[firstArg()] = secondArg()
        }
        return cv to store
    }

    @Test
    @Tst("TST-MIG-073.1")
    fun applyToParsedWorkout_zeroBasesLaufenAtHomeOffsetAndClampsBackwardDip() {
        val (cv0, s0) = mockCvRecorder()
        val (cv1, s1) = mockCvRecorder()
        val (cv2, s2) = mockCvRecorder()
        val samples = listOf(
            DistanceSample(lapNr = 0L, sampleIndex = 0, distanceMeters = 203_467.2),
            DistanceSample(lapNr = 0L, sampleIndex = 1, distanceMeters = 203_460.0), // slight backward dip -> clamp 0.0
            DistanceSample(lapNr = 0L, sampleIndex = 2, distanceMeters = 210_809.5)
        )
        val distances = mutableListOf(203_467.2, 203_460.0, 210_809.5)
        val laps = listOf(ParsedLap(lapNr = 0L, totalTimeSeconds = 2906.0, distanceMeters = 210_810.0))

        val result = WorkoutDistanceNormalizer.applyToParsedWorkout(
            distanceSamples = samples,
            distances = distances,
            bufferedSamples = listOf(cv0, cv1, cv2),
            parsedLaps = laps
        )

        assertEquals(203_467.2, result.appliedOffsetMeters, 0.001)
        assertEquals(7_342.3, result.normalizedTotalDistanceMeters!!, 0.001)
        assertEquals(listOf(0.0, 0.0, 7_342.3), distances.map { Math.round(it * 10.0) / 10.0 })
        assertEquals(0.0, s0[SensorType.DISTANCE_m.name]!!, 0.001)
        assertEquals(0.0, s1[SensorType.DISTANCE_m.name]!!, 0.001)
        assertEquals(7_342.3, s2[SensorType.DISTANCE_m.name]!!, 0.001)
        assertEquals(7_342.3, laps[0].distanceMeters, 0.001)
    }

    @Test
    @Tst("TST-MIG-073.1")
    fun applyToParsedWorkout_zeroOriginAndEmptyDistancesAreStrictNoOps() {
        val (cv0, s0) = mockCvRecorder()
        val (cv1, s1) = mockCvRecorder()
        val zeroSamples = listOf(
            DistanceSample(0L, 0, 0.0),
            DistanceSample(0L, 1, 500.0)
        )
        val distances = mutableListOf(0.0, 500.0)
        val laps = listOf(ParsedLap(lapNr = 0L, totalTimeSeconds = 120.0, distanceMeters = 505.0))

        val zeroRes = WorkoutDistanceNormalizer.applyToParsedWorkout(
            distanceSamples = zeroSamples,
            distances = distances,
            bufferedSamples = listOf(cv0, cv1),
            parsedLaps = laps
        )
        assertEquals(0.0, zeroRes.appliedOffsetMeters, 0.0001)
        assertEquals(listOf(0.0, 500.0), distances)
        assertEquals(505.0, laps[0].distanceMeters, 0.0001)
        assertEquals(0, s0.size)
        assertEquals(0, s1.size)

        // Lap-only workout without sample distances
        val lapOnly = listOf(ParsedLap(lapNr = 0L, totalTimeSeconds = 1800.0, distanceMeters = 25_000.0))
        val emptyRes = WorkoutDistanceNormalizer.applyToParsedWorkout(
            distanceSamples = emptyList(),
            distances = mutableListOf(),
            bufferedSamples = emptyList(),
            parsedLaps = lapOnly
        )
        assertEquals(0.0, emptyRes.appliedOffsetMeters, 0.0001)
        assertEquals(25_000.0, lapOnly[0].distanceMeters, 0.0001)
    }

    @Test
    @Tst("TST-MIG-073.1")
    fun detectOffset_preservesGenuineSmallPostNullGpsStepButZeroBasesLargePostNullOffset() {
        val smallPostNull = listOf(
            DistanceSample(0L, 0, null),
            DistanceSample(0L, 1, 3.2),
            DistanceSample(0L, 2, 10.5)
        )
        assertEquals(0.0, WorkoutDistanceNormalizer.detectOffset(smallPostNull, hadDroppedPrefix = false), 0.0001)

        val largePostNull = listOf(
            DistanceSample(0L, 0, null),
            DistanceSample(0L, 1, 203_467.2),
            DistanceSample(0L, 2, 204_000.0)
        )
        assertEquals(203_467.2, WorkoutDistanceNormalizer.detectOffset(largePostNull, hadDroppedPrefix = false), 0.0001)
    }

    @Test
    @Tst("TST-MIG-073.1")
    fun applyToParsedWorkout_twoSecondStubAndMultiLapPartitionAreConsistent() {
        // 2-second stub: 15,780 m -> 15,780 m becomes 0.0 m
        val (sCv0, sMap0) = mockCvRecorder()
        val (sCv1, sMap1) = mockCvRecorder()
        val stubDistances = mutableListOf(15_780.0, 15_780.0)
        val stubLaps = listOf(ParsedLap(lapNr = 0L, totalTimeSeconds = 2.0, distanceMeters = 15_780.0))
        WorkoutDistanceNormalizer.applyToParsedWorkout(
            distanceSamples = listOf(DistanceSample(0L, 0, 15_780.0), DistanceSample(0L, 1, 15_780.0)),
            distances = stubDistances,
            bufferedSamples = listOf(sCv0, sCv1),
            parsedLaps = stubLaps
        )
        assertEquals(listOf(0.0, 0.0), stubDistances)
        assertEquals(0.0, stubLaps[0].distanceMeters, 0.001)
        assertEquals(0.0, sMap0[SensorType.DISTANCE_m.name]!!, 0.001)
        assertEquals(0.0, sMap1[SensorType.DISTANCE_m.name]!!, 0.001)

        // Multi-lap AC-4: lap 0 (21,110 -> 25,000), lap 1 (25,010 -> 29,590) => 3,890 + 4,590 = 8,480 m
        val cvs = List(4) { mockCvRecorder() }
        val multiDistances = mutableListOf(21_110.0, 25_000.0, 25_010.0, 29_590.0)
        val multiLaps = listOf(
            ParsedLap(lapNr = 0L, totalTimeSeconds = 600.0, distanceMeters = 25_000.0),
            ParsedLap(lapNr = 1L, totalTimeSeconds = 700.0, distanceMeters = 4_590.0)
        )
        WorkoutDistanceNormalizer.applyToParsedWorkout(
            distanceSamples = listOf(
                DistanceSample(0L, 0, 21_110.0),
                DistanceSample(0L, 1, 25_000.0),
                DistanceSample(1L, 2, 25_010.0),
                DistanceSample(1L, 3, 29_590.0)
            ),
            distances = multiDistances,
            bufferedSamples = cvs.map { it.first },
            parsedLaps = multiLaps
        )
        assertEquals(listOf(0.0, 3_890.0, 3_900.0, 8_480.0), multiDistances)
        assertEquals(3_890.0, multiLaps[0].distanceMeters, 0.001)
        assertEquals(4_590.0, multiLaps[1].distanceMeters, 0.001)
        assertEquals(8_480.0, multiLaps.sumOf { it.distanceMeters }, 0.001)
    }

    @Test
    @Tst("TST-MIG-073.1")
    fun trimDroppedPrefix_filtersRemapsSampleIndexAndRebuildsDistances() {
        val distanceSamples = mutableListOf(
            DistanceSample(0L, 0, 0.0),
            DistanceSample(0L, 1, 7_150.0),
            DistanceSample(0L, 2, 10_000.0)
        )
        val distances = mutableListOf(0.0, 7_150.0, 10_000.0)

        WorkoutDistanceNormalizer.trimDroppedPrefix(distanceSamples, distances, droppedSampleCount = 1)

        assertEquals(2, distanceSamples.size)
        assertEquals(0, distanceSamples[0].sampleIndex)
        assertEquals(7_150.0, distanceSamples[0].distanceMeters!!, 0.001)
        assertEquals(1, distanceSamples[1].sampleIndex)
        assertEquals(listOf(7_150.0, 10_000.0), distances)
    }
}
