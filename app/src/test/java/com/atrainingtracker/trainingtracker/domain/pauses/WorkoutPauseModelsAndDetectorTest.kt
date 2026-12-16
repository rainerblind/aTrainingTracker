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

import com.atrainingtracker.trainingtracker.testing.Tst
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

    @Test
    @Tst("TST-WKO-045.1")
    fun testSampleGapPauseDetector_smartRecordedGpxContinuousRun7To9s_emitsZeroPauses_TST_WKO_045_1() {
        val baseMs = 1_345_304_400_000L // 2012-08-18 17:40:00
        val intervalsSec = listOf(7L, 8L, 9L, 7L, 8L, 9L, 7L, 8L, 9L, 8L)
        val samplesNullClocks = buildSmartRecordedRunSamples(baseMs, intervalsSec, includeEqualClocks = false)
        val samplesEqualClocks = buildSmartRecordedRunSamples(baseMs, intervalsSec, includeEqualClocks = true)

        assertTrue(
            "Smart-recorded 7-9 s GPX run (null clocks) must produce 0 false pauses",
            SampleGapPauseDetector.detectPauses(workoutId = 101L, samples = samplesNullClocks).isEmpty()
        )
        assertTrue(
            "Smart-recorded 7-9 s stream (equal TIME_TOTAL == TIME_ACTIVE) must produce 0 false pauses",
            SampleGapPauseDetector.detectPauses(workoutId = 102L, samples = samplesEqualClocks).isEmpty()
        )
    }

    @Test
    @Tst("TST-WKO-045.1")
    fun testSampleGapPauseDetector_smartRecordedGpx5sCadence_emitsZeroPauses_TST_WKO_045_1() {
        val baseMs = 1_700_000_000_000L
        val samples = buildSmartRecordedRunSamples(baseMs, List(12) { 5L }, includeEqualClocks = false)

        val detected = SampleGapPauseDetector.detectPauses(workoutId = 103L, samples = samples)

        assertTrue("5 s sparse cadence must not trigger alternating compacted false pauses", detected.isEmpty())
    }

    @Test
    @Tst("TST-WKO-045.1")
    fun testSampleGapPauseDetector_smartRecordedGpxWith120sWaterBreak_emitsSingle120sPause_TST_WKO_045_1() {
        val baseMs = 1_700_000_000_000L
        val preBreak = buildSmartRecordedRunSamples(baseMs, listOf(7L, 8L, 9L, 7L, 8L), includeEqualClocks = false)
        val breakStart = preBreak.last()
        val breakStartMs = breakStart.wallTimestampMs!!
        val breakEndMs = breakStartMs + 120_000L
        val afterBreakFirst = PauseDetectionSample(
            wallTimestampMs = breakEndMs,
            timeTotalSec = null,
            timeActiveSec = null,
            latitude = breakStart.latitude,
            longitude = breakStart.longitude,
            distanceM = breakStart.distanceM!! + 3.0 // < 5 m stationary jitter
        )
        val postBreak = buildSmartRecordedRunSamples(
            baseMs = breakEndMs,
            intervalsSec = listOf(8L, 9L, 7L, 8L),
            includeEqualClocks = false,
            startDistanceM = afterBreakFirst.distanceM!!,
            startLat = afterBreakFirst.latitude!!
        ).drop(1)

        val detected = SampleGapPauseDetector.detectPauses(
            workoutId = 104L,
            samples = preBreak + listOf(afterBreakFirst) + postBreak
        )

        assertEquals(1, detected.size)
        assertEquals(WorkoutPauseType.UNKNOWN, detected[0].pauseType)
        assertEquals(120L, detected[0].durationSec)
        assertEquals(breakStartMs, detected[0].startTimeMs)
        assertEquals(breakEndMs, detected[0].endTimeMs)
    }

    @Test
    @Tst("TST-WKO-045.1")
    fun testSampleGapPauseDetector_smartRecordedHaversineFallbackWhenDistanceNull_TST_WKO_045_1() {
        val baseMs = 1_700_000_000_000L
        val runningNoDist = buildSmartRecordedRunSamples(
            baseMs = baseMs,
            intervalsSec = listOf(8L, 7L, 9L, 8L, 7L),
            includeEqualClocks = false
        ).map { it.copy(distanceM = null) }
        val breakStart = runningNoDist.last()
        val breakEndMs = breakStart.wallTimestampMs!! + 120_000L
        val stationaryAfterBreak = PauseDetectionSample(
            wallTimestampMs = breakEndMs,
            timeTotalSec = null,
            timeActiveSec = null,
            latitude = breakStart.latitude,
            longitude = breakStart.longitude,
            distanceM = null
        )

        val detected = SampleGapPauseDetector.detectPauses(
            workoutId = 105L,
            samples = runningNoDist + stationaryAfterBreak
        )

        assertEquals(1, detected.size)
        assertEquals(120L, detected[0].durationSec)
    }

    @Test
    @Tst("TST-WKO-045.2")
    fun testSampleGapPauseDetector_standard1HzGenuine6To15sPause_detectedCleanly_TST_WKO_045_2() {
        val baseMs = 1_700_000_000_000L
        val samples = listOf(
            PauseDetectionSample(baseMs, 0L, null, 48.7700, 9.1800, 0.0),
            PauseDetectionSample(baseMs + 1_000L, 1L, null, 48.77003, 9.1800, 3.3),
            PauseDetectionSample(baseMs + 2_000L, 2L, null, 48.77006, 9.1800, 6.6),
            // Genuine 6 s pause via TIME_TOTAL jump on 1-Hz stream
            PauseDetectionSample(baseMs + 8_000L, 8L, null, 48.77006, 9.1800, 7.0),
            PauseDetectionSample(baseMs + 9_000L, 9L, null, 48.77009, 9.1800, 10.3),
            PauseDetectionSample(baseMs + 10_000L, 10L, null, 48.77012, 9.1800, 13.6),
            // Genuine 12 s wall-clock stationary pause on 1-Hz stream
            PauseDetectionSample(baseMs + 22_000L, null, null, 48.77012, 9.1800, 14.0),
            PauseDetectionSample(baseMs + 23_000L, null, null, 48.77015, 9.1800, 17.3)
        )

        val detected = SampleGapPauseDetector.detectPauses(workoutId = 106L, samples = samples)

        assertEquals(2, detected.size)
        assertEquals(6L, detected[0].durationSec)
        assertEquals(12L, detected[1].durationSec)
    }

    @Test
    @Tst("TST-WKO-045.2")
    fun testSampleGapPauseDetector_explicitClockSplitAlwaysDetectedOnSparseCadence_TST_WKO_045_2() {
        val baseMs = 1_700_000_000_000L
        val samples = listOf(
            PauseDetectionSample(baseMs, 0L, 0L, 48.7700, 9.1800, 0.0),
            PauseDetectionSample(baseMs + 8_000L, 8L, 8L, 48.7702, 9.1800, 24.0),
            // Explicit clock-split (deltaTotal = 11, deltaActive = 4 -> 7 s pause) despite moving 12 m
            PauseDetectionSample(baseMs + 19_000L, 19L, 12L, 48.7703, 9.1800, 36.0),
            // Normal 8 s active step
            PauseDetectionSample(baseMs + 27_000L, 27L, 20L, 48.7705, 9.1800, 60.0),
            // Short 2 s clock-split on 8 s interval (deltaTotal = 8, deltaActive = 6 -> 2 s pause)
            PauseDetectionSample(baseMs + 35_000L, 35L, 26L, 48.7707, 9.1800, 78.0)
        )

        val detected = SampleGapPauseDetector.detectPauses(workoutId = 107L, samples = samples)

        assertEquals(2, detected.size)
        assertEquals(7L, detected[0].durationSec)
        assertEquals(2L, detected[1].durationSec)
    }

    @Test
    @Tst("TST-WKO-045.3")
    fun testSampleGapPauseDetector_edgeCasesZeroOneSamplesMissingCoordsAndStationaryJitter_TST_WKO_045_3() {
        val baseMs = 1_700_000_000_000L
        // 0 and 1 samples
        assertTrue(SampleGapPauseDetector.detectPauses(1L, emptyList()).isEmpty())
        assertTrue(
            SampleGapPauseDetector.detectPauses(
                1L,
                listOf(PauseDetectionSample(baseMs, null, null, 48.77, 9.18, 0.0))
            ).isEmpty()
        )

        // Missing coordinates & distance on sparse 8 s stream with one 90 s gap -> only 90 s gap emitted
        val sparseMissingCoords = listOf(
            PauseDetectionSample(baseMs, null, null, null, null, null),
            PauseDetectionSample(baseMs + 8_000L, null, null, null, null, null),
            PauseDetectionSample(baseMs + 16_000L, null, null, null, null, null),
            PauseDetectionSample(baseMs + 24_000L, null, null, null, null, null),
            PauseDetectionSample(baseMs + 114_000L, null, null, null, null, null),
            PauseDetectionSample(baseMs + 122_000L, null, null, null, null, null)
        )
        val missingCoordsDetected = SampleGapPauseDetector.detectPauses(2L, sparseMissingCoords)
        assertEquals(1, missingCoordsDetected.size)
        assertEquals(90L, missingCoordsDetected[0].durationSec)
        assertNull(missingCoordsDetected[0].latitude)
        assertNull(missingCoordsDetected[0].longitude)

        // Stationary GPS jitter (< 5 m over 7 s): pause on 1-Hz, suppressed on sparse 7-9 s cadence
        val oneHzWith7sJitter = listOf(
            PauseDetectionSample(baseMs, null, null, 48.7700, 9.1800, 0.0),
            PauseDetectionSample(baseMs + 1_000L, null, null, 48.77003, 9.1800, 3.0),
            PauseDetectionSample(baseMs + 2_000L, null, null, 48.77006, 9.1800, 6.0),
            PauseDetectionSample(baseMs + 9_000L, null, null, 48.77007, 9.1800, 9.5), // +3.5 m over 7 s
            PauseDetectionSample(baseMs + 10_000L, null, null, 48.77010, 9.1800, 12.5)
        )
        val oneHzJitterDetected = SampleGapPauseDetector.detectPauses(3L, oneHzWith7sJitter)
        assertEquals(1, oneHzJitterDetected.size)
        assertEquals(7L, oneHzJitterDetected[0].durationSec)

        val sparseWith7sJitter = listOf(
            PauseDetectionSample(baseMs, null, null, 48.7700, 9.1800, 0.0),
            PauseDetectionSample(baseMs + 8_000L, null, null, 48.7702, 9.1800, 24.0),
            PauseDetectionSample(baseMs + 17_000L, null, null, 48.7704, 9.1800, 51.0),
            PauseDetectionSample(baseMs + 24_000L, null, null, 48.77041, 9.1800, 54.5), // +3.5 m over 7 s
            PauseDetectionSample(baseMs + 32_000L, null, null, 48.7706, 9.1800, 78.5)
        )
        assertTrue(
            "7 s interval with < 5 m jitter inside sparse 7-9 s stream must not emit a false pause",
            SampleGapPauseDetector.detectPauses(4L, sparseWith7sJitter).isEmpty()
        )
    }

    private fun buildSmartRecordedRunSamples(
        baseMs: Long,
        intervalsSec: List<Long>,
        includeEqualClocks: Boolean,
        startDistanceM: Double = 0.0,
        startLat: Double = 48.7700
    ): List<PauseDetectionSample> {
        val result = ArrayList<PauseDetectionSample>(intervalsSec.size + 1)
        var elapsedSec = 0L
        var distM = startDistanceM
        var lat = startLat
        result.add(
            PauseDetectionSample(
                wallTimestampMs = baseMs,
                timeTotalSec = if (includeEqualClocks) 0L else null,
                timeActiveSec = if (includeEqualClocks) 0L else null,
                latitude = lat,
                longitude = 9.1800,
                distanceM = distM
            )
        )
        for (dtSec in intervalsSec) {
            elapsedSec += dtSec
            val stepDistM = dtSec * 3.0 // ~3.0 m/s continuous running
            distM += stepDistM
            lat += stepDistM / 111_111.0
            result.add(
                PauseDetectionSample(
                    wallTimestampMs = baseMs + elapsedSec * 1_000L,
                    timeTotalSec = if (includeEqualClocks) elapsedSec else null,
                    timeActiveSec = if (includeEqualClocks) elapsedSec else null,
                    latitude = lat,
                    longitude = 9.1800,
                    distanceM = distM
                )
            )
        }
        return result
    }
}
