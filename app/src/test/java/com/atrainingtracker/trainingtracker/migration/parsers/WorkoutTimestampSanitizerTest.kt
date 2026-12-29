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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Pure-JVM unit tests for [WorkoutTimestampSanitizer] (`REQ-MIG-064`, `TST-MIG-064`).
 */
// Linked test specs: TST-MIG-064, TST-MIG-064.1
class WorkoutTimestampSanitizerTest {

    private fun sample(iso: String, lapNr: Long = 0L): TimestampSample {
        val db = WorkoutTimestampParser.formatIsoToUtcDbString(iso)
        val ep = WorkoutTimestampParser.parseIsoToEpochMillis(iso)
        return TimestampSample(lapNr = lapNr, epochMs = ep, dbTime = db)
    }

    @Test
    fun sanitizeAndCompute_stripsExact760DayColdStartPrefix_2011To2013() {
        val samples = mutableListOf(sample("2011-02-04T13:45:21Z"))
        // 4 hours of 60s trackpoints on 2013-03-05 (09:00:00 .. 13:00:00)
        for (min in 0..240) {
            val h = 9 + (min / 60)
            val m = min % 60
            samples.add(sample("2013-03-05T%02d:%02d:00Z".format(h, m)))
        }

        val res = WorkoutTimestampSanitizer.sanitizeAndCompute(samples)
        assertEquals(1, res.droppedSampleCount)
        assertEquals("2013-03-05 09:00:00", res.firstTime)
        assertEquals("2013-03-05 13:00:00", res.lastTime)
        assertEquals(14_400, res.activeTimeSeconds)
        assertEquals(14_400, res.totalTimeSeconds)
        assertEquals("2013-03-05 09:00:00", res.perLapStats[0L]?.startTime)
        assertEquals(14_400.0, res.perLapStats[0L]?.activeTimeSeconds ?: -1.0, 0.001)
    }

    @Test
    fun sanitizeAndCompute_stripsMultiPointAndBackwardColdStartPrefixes() {
        val multiPointColdStart = listOf(
            sample("1970-01-01T00:00:00Z"),
            sample("2011-02-04T13:45:21Z"),
            sample("2011-02-04T13:45:31Z"),
            sample("2013-03-05T09:00:00Z"),
            sample("2013-03-05T09:01:00Z"),
            sample("2013-03-05T09:02:00Z"),
            sample("2013-03-05T09:03:00Z")
        )
        val resMulti = WorkoutTimestampSanitizer.sanitizeAndCompute(multiPointColdStart)
        assertEquals(3, resMulti.droppedSampleCount)
        assertEquals("2013-03-05 09:00:00", resMulti.firstTime)
        assertEquals(180, resMulti.activeTimeSeconds)
        assertEquals(180, resMulti.totalTimeSeconds)

        val backwardColdStart = listOf(
            sample("2026-05-01T18:00:00Z"),
            sample("2026-05-01T10:00:00Z"),
            sample("2026-05-01T10:01:00Z"),
            sample("2026-05-01T10:02:00Z")
        )
        val resBackward = WorkoutTimestampSanitizer.sanitizeAndCompute(backwardColdStart)
        assertEquals(1, resBackward.droppedSampleCount)
        assertEquals("2026-05-01 10:00:00", resBackward.firstTime)
        assertEquals("2026-05-01 10:02:00", resBackward.lastTime)
        assertEquals(120, resBackward.activeTimeSeconds)
        assertEquals(120, resBackward.totalTimeSeconds)
    }

    @Test
    fun sanitizeAndCompute_excludesLargeMidRideAndOvernightGapsWhilePreservingRealDay1() {
        val samples = mutableListOf<TimestampSample>()
        // Day 1 riding: 08:00 .. 09:00 (61 samples, 60s spacing = 3600s)
        for (min in 0..60) {
            val h = 8 + (min / 60)
            val m = min % 60
            samples.add(sample("2026-07-01T%02d:%02d:00Z".format(h, m)))
        }
        // Overnight / 15-hour break -> Day 2 riding: 2026-07-02 00:00 .. 01:00 (3600s)
        for (min in 0..60) {
            val h = min / 60
            val m = min % 60
            samples.add(sample("2026-07-02T%02d:%02d:00Z".format(h, m)))
        }

        val res = WorkoutTimestampSanitizer.sanitizeAndCompute(samples)
        // Day 1 is NOT dropped as a cold-start prefix (61 points, 1 hour span)
        assertEquals(0, res.droppedSampleCount)
        assertEquals("2026-07-01 08:00:00", res.firstTime)
        assertEquals("2026-07-02 01:00:00", res.lastTime)
        assertEquals(7_200, res.activeTimeSeconds)
        assertEquals(17 * 3_600, res.totalTimeSeconds)
    }

    @Test
    fun sanitizeAndCompute_preservesContinuousMultiHourUltraRideAndNormalPauses() {
        val samples = mutableListOf<TimestampSample>()
        // 14 hours continuous riding at 60s intervals (50,400s), including one 4-min traffic/ferry wait (240s <= 300s)
        val startEpochSec = 1_750_000_000L
        var t = 0L
        while (t <= 50_400L) {
            val iso = java.time.Instant.ofEpochSecond(startEpochSec + t).toString()
            samples.add(sample(iso))
            t += if (t == 18_000L) 240L else 60L
        }

        val res = WorkoutTimestampSanitizer.sanitizeAndCompute(samples)
        assertEquals(0, res.droppedSampleCount)
        assertEquals(50_400, res.activeTimeSeconds)
        assertEquals(50_400, res.totalTimeSeconds)
    }

    @Test
    fun sanitizeAndCompute_ignoresNegativeMidRideAndTrailingBackwardTimestamps() {
        val samples = listOf(
            sample("2026-05-01T10:00:00Z"),
            sample("2026-05-01T10:00:20Z"),
            sample("2026-05-01T10:00:15Z"), // 5s backward jitter -> ignored
            sample("2026-05-01T10:00:30Z"), // +10s from monotonic anchor 10:00:20
            sample("2011-02-04T13:45:21Z")  // trailing backward glitch -> ignored
        )
        val res = WorkoutTimestampSanitizer.sanitizeAndCompute(samples)
        assertEquals(0, res.droppedSampleCount)
        assertEquals("2026-05-01 10:00:00", res.firstTime)
        assertEquals("2026-05-01 10:00:30", res.lastTime)
        assertEquals(30, res.activeTimeSeconds)
        assertEquals(30, res.totalTimeSeconds)
    }

    @Test
    fun sanitizeAndCompute_handlesSinglePointEmptyAndMalformedInputs() {
        val empty = WorkoutTimestampSanitizer.sanitizeAndCompute(emptyList())
        assertEquals(0, empty.activeTimeSeconds)
        assertEquals(0, empty.totalTimeSeconds)
        assertNull(empty.firstTime)

        val single = WorkoutTimestampSanitizer.sanitizeAndCompute(listOf(sample("2026-05-01T10:00:00Z")))
        assertEquals(0, single.droppedSampleCount)
        assertEquals("2026-05-01 10:00:00", single.firstTime)
        assertEquals("2026-05-01 10:00:00", single.lastTime)
        assertEquals(0, single.activeTimeSeconds)
        assertEquals(0, single.totalTimeSeconds)

        val malformed = WorkoutTimestampSanitizer.sanitizeAndCompute(listOf(sample("not-a-timestamp")))
        assertEquals(0, malformed.droppedSampleCount)
        assertEquals("not-a-timestamp", malformed.firstTime)
        assertEquals(0, malformed.activeTimeSeconds)
    }
}
