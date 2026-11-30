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

package com.atrainingtracker.trainingtracker.domain.pauses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM tests for [WorkoutPauseModels], [WorkoutPauseDurationFormatter],
 * [WorkoutPauseGeoSanitizer], and [SampleGapPauseDetector] (`TST-WKO-042.3`, `ATT-9895`).
 */
class WorkoutPauseModelsAndDetectorTest {

    @Test
    fun testFormatPillDuration_formatsSecondsMinutesAndHours_TST_WKO_042_3() {
        assertEquals("0s", WorkoutPauseDurationFormatter.formatPillDuration(-5L))
        assertEquals("45s", WorkoutPauseDurationFormatter.formatPillDuration(45L))
        assertEquals("1:00", WorkoutPauseDurationFormatter.formatPillDuration(60L))
        assertEquals("3:12", WorkoutPauseDurationFormatter.formatPillDuration(192L))
        assertEquals("1:05:12", WorkoutPauseDurationFormatter.formatPillDuration(3912L))
    }

    @Test
    fun testGeoSanitizer_rejectsNullIslandNaNAndOutOfBounds_TST_WKO_042_3() {
        assertFalse(WorkoutPauseGeoSanitizer.isValidCoordinate(0.0, 0.0))
        assertFalse(WorkoutPauseGeoSanitizer.isValidCoordinate(1e-6, -1e-6))
        assertFalse(WorkoutPauseGeoSanitizer.isValidCoordinate(Double.NaN, 9.0))
        assertFalse(WorkoutPauseGeoSanitizer.isValidCoordinate(91.0, 9.0))
        assertFalse(WorkoutPauseGeoSanitizer.isValidCoordinate(48.7, 181.0))
        assertFalse(WorkoutPauseGeoSanitizer.isValidCoordinate(null, 9.0))
        assertTrue(WorkoutPauseGeoSanitizer.isValidCoordinate(48.7758, 9.1829))
    }

    @Test
    fun testSampleGapPauseDetector_detectsTimeTotalActiveDivergenceAndWallGaps_TST_WKO_042_3() {
        val baseMs = 1_700_000_000_000L
        val samples = listOf(
            PauseDetectionSample(baseMs, 0L, 0L, 48.7700, 9.1800, 0.0),
            PauseDetectionSample(baseMs + 1_000L, 1L, 1L, 48.7705, 9.1805, 10.0),
            // 20-second pause between row 1 and row 2 (TIME_TOTAL jumps +21, TIME_ACTIVE +1)
            PauseDetectionSample(baseMs + 22_000L, 22L, 2L, 48.7706, 9.1806, 12.0),
            PauseDetectionSample(baseMs + 23_000L, 23L, 3L, 48.7710, 9.1810, 22.0),
            // 90-second wall-clock gap with null TIME_TOTAL/TIME_ACTIVE (e.g. imported GPX)
            PauseDetectionSample(baseMs + 113_000L, null, null, 0.0, 0.0, 25.0)
        )

        val detected = SampleGapPauseDetector.detectPauses(workoutId = 42L, samples = samples)

        assertEquals(2, detected.size)
        val first = detected[0]
        assertEquals(WorkoutPauseType.UNKNOWN, first.pauseType)
        assertEquals(WorkoutPauseSource.RETROACTIVE_SAMPLES, first.source)
        assertEquals(20L, first.durationSec)
        assertEquals(48.7705, first.latitude!!, 1e-6)
        assertEquals(9.1805, first.longitude!!, 1e-6)
        assertEquals(10.0, first.distanceM!!, 1e-6)
        assertTrue(first.hasValidLocation)

        val second = detected[1]
        assertEquals(WorkoutPauseType.UNKNOWN, second.pauseType)
        assertEquals(90L, second.durationSec)
        // Row 3 has valid coords while Row 4 is Null-Island (0.0, 0.0) -> uses row 3
        assertEquals(48.7710, second.latitude!!, 1e-6)
        assertEquals(9.1810, second.longitude!!, 1e-6)
    }

    @Test
    fun testSampleGapPauseDetector_returnsNullCoordsWhenNoValidGpsAtGap_TST_WKO_042_3() {
        val baseMs = 1_700_000_000_000L
        val samples = listOf(
            PauseDetectionSample(baseMs, 0L, 0L, 0.0, 0.0, 0.0),
            PauseDetectionSample(baseMs + 30_000L, 30L, 1L, null, null, 5.0)
        )

        val detected = SampleGapPauseDetector.detectPauses(workoutId = 7L, samples = samples)

        assertEquals(1, detected.size)
        assertNull(detected[0].latitude)
        assertNull(detected[0].longitude)
        assertFalse(detected[0].hasValidLocation)
    }

    @Test
    fun testSampleGapPauseDetector_returnsEmptyForContinuousActiveStream_TST_WKO_042_3() {
        val baseMs = 1_700_000_000_000L
        val samples = (0L..10L).map { sec ->
            PauseDetectionSample(baseMs + sec * 1_000L, sec, sec, 48.77 + sec * 0.0001, 9.18, sec * 5.0)
        }

        val detected = SampleGapPauseDetector.detectPauses(workoutId = 99L, samples = samples)

        assertTrue(detected.isEmpty())
    }
}
