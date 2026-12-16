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

package com.atrainingtracker.trainingtracker.domain.laps

import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.aftermath.crop.CropSamplePoint
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.*
import org.junit.Test

/**
 * Unit tests verifying LapSplitAndMoveCalculator logic (TST-UI-449.1 / REQ-UI-449).
 */
class LapSplitAndMoveCalculatorTest {

    private fun createPoint(
        rowId: Long,
        index: Int,
        timeS: Long,
        distM: Double,
        lapNr: Long
    ) = CropSamplePoint(
        rowId = rowId,
        index = index,
        timeStr = "2026-11-05 10:00:$index",
        timeTotalS = timeS,
        timeActiveS = timeS,
        distanceTotalM = distM,
        latLng = LatLng(48.0 + index * 0.001, 11.0 + index * 0.001),
        altitude = 500.0,
        lapNr = lapNr
    )

    @Test
    @Tst("TST-UI-449.1")
    fun `validateSplit successfully splits single lap workout`() {
        val samples = listOf(
            createPoint(1, 0, 0, 0.0, 1),
            createPoint(2, 1, 100, 500.0, 1),
            createPoint(3, 2, 200, 1000.0, 1),
            createPoint(4, 3, 300, 1500.0, 1)
        )
        val existingLaps = listOf(
            LapData(id = 1L, workoutId = 10L, lapNr = 1L, timeTotalS = 300, distanceTotalM = 1500.0, speedAverageMps = 5.0, name = "Base")
        )

        // Split at index 2 (time: 200s, dist: 1000m)
        // Part 1: [0 -> 2] -> duration: 200s, dist: 1000m (conserves boundary interval 1->2)
        // Part 2: [2 -> 3] -> duration: 100s, dist: 500m
        val result = LapSplitAndMoveCalculator.validateSplit(samples, splitSampleIndex = 2, existingLaps = existingLaps)

        assertTrue(result.isValid)
        assertNotNull(result.previewLapBefore)
        assertNotNull(result.previewLapAfter)

        val before = result.previewLapBefore!!
        val after = result.previewLapAfter!!

        assertEquals(1L, before.lapNr)
        assertEquals(200, before.timeTotalS)
        assertEquals(1000.0, before.distanceTotalM, 1e-4)
        assertEquals(5.0, before.speedAverageMps, 1e-4)
        assertEquals("Base", before.name)

        assertEquals(2L, after.lapNr)
        assertEquals(100, after.timeTotalS)
        assertEquals(500.0, after.distanceTotalM, 1e-4)
        assertEquals(5.0, after.speedAverageMps, 1e-4)

        // Conservation invariant: duration1 + duration2 == original, distance1 + distance2 == original
        assertEquals(300, before.timeTotalS + after.timeTotalS)
        assertEquals(1500.0, before.distanceTotalM + after.distanceTotalM, 1e-4)
    }

    @Test
    @Tst("TST-UI-449.1")
    fun `validateSplit allows split at startIndex plus 1 and conserves total duration and distance`() {
        val samples = listOf(
            createPoint(1, 0, 0, 0.0, 1),
            createPoint(2, 1, 100, 500.0, 1),
            createPoint(3, 2, 200, 1000.0, 1),
            createPoint(4, 3, 300, 1500.0, 1)
        )
        val existingLaps = listOf(
            LapData(id = 1L, workoutId = 10L, lapNr = 1L, timeTotalS = 300, distanceTotalM = 1500.0, speedAverageMps = 5.0)
        )

        val result = LapSplitAndMoveCalculator.validateSplit(samples, splitSampleIndex = 1, existingLaps = existingLaps)

        assertTrue(result.isValid)
        assertEquals(100, result.previewLapBefore!!.timeTotalS)
        assertEquals(500.0, result.previewLapBefore!!.distanceTotalM, 1e-4)
        assertEquals(200, result.previewLapAfter!!.timeTotalS)
        assertEquals(1000.0, result.previewLapAfter!!.distanceTotalM, 1e-4)
        assertEquals(300, result.previewLapBefore!!.timeTotalS + result.previewLapAfter!!.timeTotalS)
        assertEquals(1500.0, result.previewLapBefore!!.distanceTotalM + result.previewLapAfter!!.distanceTotalM, 1e-4)
    }

    @Test
    @Tst("TST-UI-449.1")
    fun `validateSplit on non-final lap at endIndex conserves interval to next lap start and matches recalculateLapsAfterSplit`() {
        val samples = listOf(
            createPoint(1, 0, 0, 0.0, 1),
            createPoint(2, 1, 100, 500.0, 1),
            createPoint(3, 2, 200, 1000.0, 1), // endIndex of Lap 1; next lap starts at index 3 (300s, 1500m)
            createPoint(4, 3, 300, 1500.0, 2),
            createPoint(5, 4, 500, 2500.0, 2)
        )
        val existingLaps = listOf(
            LapData(id = 1L, workoutId = 10L, lapNr = 1L, timeTotalS = 300, distanceTotalM = 1500.0, speedAverageMps = 5.0, name = "Lap 1"),
            LapData(id = 2L, workoutId = 10L, lapNr = 2L, timeTotalS = 200, distanceTotalM = 1000.0, speedAverageMps = 5.0, name = "Lap 2")
        )

        val preview = LapSplitAndMoveCalculator.validateSplit(samples, splitSampleIndex = 2, existingLaps = existingLaps)
        assertTrue(preview.isValid)
        assertEquals(200, preview.previewLapBefore!!.timeTotalS)
        assertEquals(1000.0, preview.previewLapBefore!!.distanceTotalM, 1e-4)
        assertEquals(100, preview.previewLapAfter!!.timeTotalS)
        assertEquals(500.0, preview.previewLapAfter!!.distanceTotalM, 1e-4)
        assertEquals(300, preview.previewLapBefore!!.timeTotalS + preview.previewLapAfter!!.timeTotalS)

        val updatedSamples = samples.map { pt -> if (pt.index >= 2) pt.copy(lapNr = pt.lapNr + 1L) else pt }
        val recalculated = LapSplitAndMoveCalculator.recalculateLapsAfterSplit(
            workoutId = 10L,
            existingLaps = existingLaps,
            updatedSamples = updatedSamples,
            splitLapNr = 1L
        )
        assertEquals(3, recalculated.size)
        assertEquals(preview.previewLapBefore!!.timeTotalS, recalculated[0].timeTotalS)
        assertEquals(preview.previewLapAfter!!.timeTotalS, recalculated[1].timeTotalS)
        assertEquals(200, recalculated[2].timeTotalS)
        assertEquals(500, recalculated.sumOf { it.timeTotalS })
        assertEquals(2500.0, recalculated.sumOf { it.distanceTotalM }, 1e-4)
    }

    @Test
    @Tst("TST-UI-449.1")
    fun `validateSplit and validateBoundaryMove never fall back to sample rowId as workoutId`() {
        val samplesSingle = listOf(
            createPoint(rowId = 999L, index = 0, timeS = 0, distM = 0.0, lapNr = 1),
            createPoint(rowId = 1000L, index = 1, timeS = 100, distM = 500.0, lapNr = 1),
            createPoint(rowId = 1001L, index = 2, timeS = 200, distM = 1000.0, lapNr = 1)
        )
        val splitDefault = LapSplitAndMoveCalculator.validateSplit(samplesSingle, splitSampleIndex = 1, existingLaps = emptyList())
        assertTrue(splitDefault.isValid)
        assertEquals(0L, splitDefault.previewLapBefore!!.workoutId)
        assertEquals(0L, splitDefault.previewLapAfter!!.workoutId)

        val splitExplicit = LapSplitAndMoveCalculator.validateSplit(samplesSingle, splitSampleIndex = 1, existingLaps = emptyList(), workoutId = 77L)
        assertEquals(77L, splitExplicit.previewLapBefore!!.workoutId)
        assertEquals(77L, splitExplicit.previewLapAfter!!.workoutId)

        val samplesTwoLaps = listOf(
            createPoint(rowId = 888L, index = 0, timeS = 0, distM = 0.0, lapNr = 1),
            createPoint(rowId = 889L, index = 1, timeS = 100, distM = 500.0, lapNr = 1),
            createPoint(rowId = 890L, index = 2, timeS = 200, distM = 1000.0, lapNr = 2),
            createPoint(rowId = 891L, index = 3, timeS = 300, distM = 1500.0, lapNr = 2)
        )
        val moveDefault = LapSplitAndMoveCalculator.validateBoundaryMove(samplesTwoLaps, boundaryLapNr = 1L, newBoundaryIndex = 1, existingLaps = emptyList())
        assertTrue(moveDefault.isValid)
        assertEquals(0L, moveDefault.previewLapK!!.workoutId)
        assertEquals(0L, moveDefault.previewLapKPlus1!!.workoutId)

        val moveExplicit = LapSplitAndMoveCalculator.validateBoundaryMove(samplesTwoLaps, boundaryLapNr = 1L, newBoundaryIndex = 1, existingLaps = emptyList(), workoutId = 55L)
        assertEquals(55L, moveExplicit.previewLapK!!.workoutId)
        assertEquals(55L, moveExplicit.previewLapKPlus1!!.workoutId)
    }

    @Test
    fun `validateSplit rejects split at start of lap`() {
        val samples = listOf(
            createPoint(1, 0, 0, 0.0, 1),
            createPoint(2, 1, 100, 500.0, 1),
            createPoint(3, 2, 200, 1000.0, 1)
        )

        // Index 0 is the start of the lap -> cannot split at start
        val result = LapSplitAndMoveCalculator.validateSplit(samples, splitSampleIndex = 0)
        assertFalse(result.isValid)
        assertNotNull(result.errorMessage)
    }

    @Test
    fun `validateSplit rejects split when index out of bounds`() {
        val samples = listOf(
            createPoint(1, 0, 0, 0.0, 1),
            createPoint(2, 1, 100, 500.0, 1)
        )

        assertFalse(LapSplitAndMoveCalculator.validateSplit(samples, splitSampleIndex = -1).isValid)
        assertFalse(LapSplitAndMoveCalculator.validateSplit(samples, splitSampleIndex = 5).isValid)
        assertFalse(LapSplitAndMoveCalculator.validateSplit(emptyList(), splitSampleIndex = 0).isValid)
    }

    @Test
    fun `validateSplit rejects split when resulting lap would have zero duration and zero distance`() {
        val samples = listOf(
            createPoint(1, 0, 0, 0.0, 1),
            createPoint(2, 1, 0, 0.0, 1), // duplicate time & distance
            createPoint(3, 2, 100, 500.0, 1)
        )

        // Split at index 1 -> Part 1: [0..0] duration: 0, distance: 0 -> phantom lap!
        val result = LapSplitAndMoveCalculator.validateSplit(samples, splitSampleIndex = 1)
        assertFalse(result.isValid)
        assertTrue(result.errorMessage?.contains("empty", ignoreCase = true) == true)
    }

    @Test
    @Tst("TST-UI-449.1")
    fun `recalculateLapsAfterSplit preserves contiguous 1 to K numbering and metadata`() {
        val workoutId = 42L
        val existingLaps = listOf(
            LapData(id = 1L, workoutId = workoutId, lapNr = 1L, timeTotalS = 150, distanceTotalM = 800.0, speedAverageMps = 5.33, name = "Warmup", description = "Easy spin"),
            LapData(id = 2L, workoutId = workoutId, lapNr = 2L, timeTotalS = 150, distanceTotalM = 700.0, speedAverageMps = 4.67, name = "Main", description = "Threshold"),
            LapData(id = 3L, workoutId = workoutId, lapNr = 3L, timeTotalS = 100, distanceTotalM = 500.0, speedAverageMps = 5.0, name = "Cooldown", description = "Recovery")
        )

        // Simulate splitting Lap 1 at sample 2:
        // Samples 0..1: lapNr 1 (first half of Lap 1)
        // Samples 2..3: lapNr 2 (new second half of Lap 1 -> clean null name/description)
        // Samples 4..5: lapNr 3 (shifted from old Lap 2 -> retains "Main" / "Threshold")
        // Samples 6..7: lapNr 4 (shifted from old Lap 3 -> retains "Cooldown" / "Recovery")
        val updatedSamples = listOf(
            createPoint(1, 0, 0, 0.0, 1),
            createPoint(2, 1, 50, 250.0, 1),
            createPoint(3, 2, 60, 300.0, 2),
            createPoint(4, 3, 100, 500.0, 2),
            createPoint(5, 4, 150, 800.0, 3),
            createPoint(6, 5, 300, 1500.0, 3),
            createPoint(7, 6, 350, 1750.0, 4),
            createPoint(8, 7, 400, 2000.0, 4)
        )

        val newLaps = LapSplitAndMoveCalculator.recalculateLapsAfterSplit(
            workoutId = workoutId,
            existingLaps = existingLaps,
            updatedSamples = updatedSamples,
            splitLapNr = 1L
        )

        assertEquals(4, newLaps.size)
        assertEquals(1L, newLaps[0].lapNr)
        assertEquals(2L, newLaps[1].lapNr)
        assertEquals(3L, newLaps[2].lapNr)
        assertEquals(4L, newLaps[3].lapNr)

        // Lap 1: 0..60s (60s), 0..300m (300m) -> retains Warmup metadata
        assertEquals(60, newLaps[0].timeTotalS)
        assertEquals(300.0, newLaps[0].distanceTotalM, 1e-4)
        assertEquals("Warmup", newLaps[0].name)
        assertEquals("Easy spin", newLaps[0].description)

        // Lap 2 (new second half of Lap 1): 60..150s (90s), 300..800m (500m) -> clean metadata
        assertEquals(90, newLaps[1].timeTotalS)
        assertEquals(500.0, newLaps[1].distanceTotalM, 1e-4)
        assertNull(newLaps[1].name)
        assertNull(newLaps[1].description)

        // Lap 3 (shifted old Lap 2): 150..350s (200s), 800..1750m (950m) -> retains Main metadata
        assertEquals(200, newLaps[2].timeTotalS)
        assertEquals(950.0, newLaps[2].distanceTotalM, 1e-4)
        assertEquals("Main", newLaps[2].name)
        assertEquals("Threshold", newLaps[2].description)

        // Lap 4 (shifted old Lap 3): 350..400s (50s), 1750..2000m (250m) -> retains Cooldown metadata
        assertEquals(50, newLaps[3].timeTotalS)
        assertEquals(250.0, newLaps[3].distanceTotalM, 1e-4)
        assertEquals("Cooldown", newLaps[3].name)
        assertEquals("Recovery", newLaps[3].description)

        // Exact telescoping conservation across entire workout
        assertEquals(400, newLaps.sumOf { it.timeTotalS })
        assertEquals(2000.0, newLaps.sumOf { it.distanceTotalM }, 1e-4)
    }

    @Test
    @Tst("TST-UI-450.1")
    fun `validateBoundaryMove clamps to legal range and computes forward shift metrics`() {
        // Samples 0..2 are Lap 1, 3..5 are Lap 2
        val samples = listOf(
            createPoint(1, 0, 0, 0.0, 1),
            createPoint(2, 1, 100, 500.0, 1),
            createPoint(3, 2, 200, 1000.0, 1),
            createPoint(4, 3, 300, 1500.0, 2),
            createPoint(5, 4, 400, 2000.0, 2),
            createPoint(6, 5, 500, 2500.0, 2)
        )
        val existingLaps = listOf(
            LapData(id = 1L, workoutId = 10L, lapNr = 1L, timeTotalS = 300, distanceTotalM = 1500.0, speedAverageMps = 5.0, name = "Lap 1"),
            LapData(id = 2L, workoutId = 10L, lapNr = 2L, timeTotalS = 200, distanceTotalM = 1000.0, speedAverageMps = 5.0, name = "Lap 2")
        )

        // Forward shift: move boundary to index 4 (Lap 1 spans [0 -> 4], Lap 2 spans [4 -> 5])
        val result = LapSplitAndMoveCalculator.validateBoundaryMove(
            samples = samples,
            boundaryLapNr = 1L,
            newBoundaryIndex = 4,
            existingLaps = existingLaps
        )

        assertTrue(result.isValid)
        assertEquals(4, result.clampedSampleIndex)
        assertNotNull(result.previewLapK)
        assertNotNull(result.previewLapKPlus1)

        val lap1 = result.previewLapK!!
        val lap2 = result.previewLapKPlus1!!

        // Lap 1: 0..400s -> 400s, 0..2000m -> 2000m
        assertEquals(1L, lap1.lapNr)
        assertEquals(400, lap1.timeTotalS)
        assertEquals(2000.0, lap1.distanceTotalM, 1e-4)
        assertEquals(5.0, lap1.speedAverageMps, 1e-4)
        assertEquals("Lap 1", lap1.name)

        // Lap 2: 400..500s -> 100s, 2000..2500m -> 500m
        assertEquals(2L, lap2.lapNr)
        assertEquals(100, lap2.timeTotalS)
        assertEquals(500.0, lap2.distanceTotalM, 1e-4)
        assertEquals(5.0, lap2.speedAverageMps, 1e-4)
        assertEquals("Lap 2", lap2.name)

        // Exact conservation
        assertEquals(500, lap1.timeTotalS + lap2.timeTotalS)
        assertEquals(2500.0, lap1.distanceTotalM + lap2.distanceTotalM, 1e-4)
    }

    @Test
    @Tst("TST-UI-450.1")
    fun `validateBoundaryMove clamps to legal range and computes backward shift metrics`() {
        // Samples 0..2 are Lap 1, 3..5 are Lap 2
        val samples = listOf(
            createPoint(1, 0, 0, 0.0, 1),
            createPoint(2, 1, 100, 500.0, 1),
            createPoint(3, 2, 200, 1000.0, 1),
            createPoint(4, 3, 300, 1500.0, 2),
            createPoint(5, 4, 400, 2000.0, 2),
            createPoint(6, 5, 500, 2500.0, 2)
        )
        val existingLaps = listOf(
            LapData(id = 1L, workoutId = 10L, lapNr = 1L, timeTotalS = 300, distanceTotalM = 1500.0, speedAverageMps = 5.0),
            LapData(id = 2L, workoutId = 10L, lapNr = 2L, timeTotalS = 200, distanceTotalM = 1000.0, speedAverageMps = 5.0)
        )

        // Backward shift: move boundary to index 2 (Lap 1 spans [0 -> 2], Lap 2 spans [2 -> 5])
        val result = LapSplitAndMoveCalculator.validateBoundaryMove(
            samples = samples,
            boundaryLapNr = 1L,
            newBoundaryIndex = 2,
            existingLaps = existingLaps
        )

        assertTrue(result.isValid)
        assertEquals(2, result.clampedSampleIndex)

        val lap1 = result.previewLapK!!
        val lap2 = result.previewLapKPlus1!!

        // Lap 1: 0..200s -> 200s, 0..1000m -> 1000m
        assertEquals(200, lap1.timeTotalS)
        assertEquals(1000.0, lap1.distanceTotalM, 1e-4)

        // Lap 2: 200..500s -> 300s, 1000..2500m -> 1500m
        assertEquals(300, lap2.timeTotalS)
        assertEquals(1500.0, lap2.distanceTotalM, 1e-4)

        // Exact conservation
        assertEquals(500, lap1.timeTotalS + lap2.timeTotalS)
        assertEquals(2500.0, lap1.distanceTotalM + lap2.distanceTotalM, 1e-4)
    }

    @Test
    @Tst("TST-UI-450.1")
    fun `validateBoundaryMove clamps values exceeding min and max boundary range`() {
        val samples = listOf(
            createPoint(1, 0, 0, 0.0, 1),
            createPoint(2, 1, 100, 500.0, 1),
            createPoint(3, 2, 200, 1000.0, 1),
            createPoint(4, 3, 300, 1500.0, 2),
            createPoint(5, 4, 400, 2000.0, 2),
            createPoint(6, 5, 500, 2500.0, 2)
        )
        // startK = 0, endKPlus1 = 5
        // minBoundaryIndex = 0 + 1 = 1
        // maxBoundaryIndex = 5 - 1 = 4

        // Attempt to move below min (e.g. -5) -> clamps to 1 and remains valid with conserved totals
        val resBelow = LapSplitAndMoveCalculator.validateBoundaryMove(samples, 1L, newBoundaryIndex = -5)
        assertTrue(resBelow.isValid)
        assertEquals(1, resBelow.clampedSampleIndex)
        assertEquals(100, resBelow.previewLapK!!.timeTotalS)
        assertEquals(400, resBelow.previewLapKPlus1!!.timeTotalS)

        // Attempt to move above max (e.g. 10) -> clamps to 4 and remains valid with conserved totals
        val resAbove = LapSplitAndMoveCalculator.validateBoundaryMove(samples, 1L, newBoundaryIndex = 10)
        assertTrue(resAbove.isValid)
        assertEquals(4, resAbove.clampedSampleIndex)
        assertEquals(400, resAbove.previewLapK!!.timeTotalS)
        assertEquals(100, resAbove.previewLapKPlus1!!.timeTotalS)
    }

    @Test
    @Tst("TST-UI-450.1")
    fun `recalculateLapsAfterBoundaryMove updates only affected adjacent laps and preserves other laps`() {
        val workoutId = 99L
        val existingLaps = listOf(
            LapData(id = 1L, workoutId = workoutId, lapNr = 1L, timeTotalS = 110, distanceTotalM = 550.0, speedAverageMps = 5.0, name = "Warmup"),
            LapData(id = 2L, workoutId = workoutId, lapNr = 2L, timeTotalS = 210, distanceTotalM = 1050.0, speedAverageMps = 5.0, name = "Tempo"),
            LapData(id = 3L, workoutId = workoutId, lapNr = 3L, timeTotalS = 210, distanceTotalM = 1050.0, speedAverageMps = 5.0, name = "Interval"),
            LapData(id = 4L, workoutId = workoutId, lapNr = 4L, timeTotalS = 100, distanceTotalM = 500.0, speedAverageMps = 5.0, name = "Cooldown")
        )

        // Lap 1: 0..1, Lap 2: 2..4, Lap 3: 5..7, Lap 4: 8..9
        val samples = listOf(
            createPoint(1, 0, 0, 0.0, 1),
            createPoint(2, 1, 100, 500.0, 1),
            createPoint(3, 2, 110, 550.0, 2),
            createPoint(4, 3, 200, 1000.0, 2),
            createPoint(5, 4, 310, 1550.0, 2),
            createPoint(6, 5, 320, 1600.0, 3),
            createPoint(7, 6, 400, 2000.0, 3),
            createPoint(8, 7, 520, 2600.0, 3),
            createPoint(9, 8, 530, 2650.0, 4),
            createPoint(10, 9, 630, 3150.0, 4)
        )

        // Move boundary between Lap 2 and Lap 3 to index 6
        // Lap 2 spans [2 -> 6] (110..400s = 290s, 550..2000m = 1450m)
        // Lap 3 spans [6 -> 8] (400..530s = 130s, 2000..2650m = 650m; end anchor is Lap 4 start index 8)
        val updatedLaps = LapSplitAndMoveCalculator.recalculateLapsAfterBoundaryMove(
            workoutId = workoutId,
            existingLaps = existingLaps,
            samples = samples,
            boundaryLapNr = 2L,
            newBoundarySampleIndex = 6
        )

        assertEquals(4, updatedLaps.size)

        // Lap 1: untouched
        assertEquals(existingLaps[0], updatedLaps[0])

        // Lap 2: updated (110..400s = 290s, 550..2000m = 1450m)
        assertEquals(2L, updatedLaps[1].lapNr)
        assertEquals(290, updatedLaps[1].timeTotalS)
        assertEquals(1450.0, updatedLaps[1].distanceTotalM, 1e-4)
        assertEquals("Tempo", updatedLaps[1].name)

        // Lap 3: updated (400..530s = 130s, 2000..2650m = 650m)
        assertEquals(3L, updatedLaps[2].lapNr)
        assertEquals(130, updatedLaps[2].timeTotalS)
        assertEquals(650.0, updatedLaps[2].distanceTotalM, 1e-4)
        assertEquals("Interval", updatedLaps[2].name)

        // Lap 4: untouched
        assertEquals(existingLaps[3], updatedLaps[3])

        // Exact conservation across all 4 laps
        assertEquals(630, updatedLaps.sumOf { it.timeTotalS })
        assertEquals(3150.0, updatedLaps.sumOf { it.distanceTotalM }, 1e-4)
    }

    @Test
    fun `calculateMergePreview combines metrics and metadata correctly`() {
        val lapA = LapData(
            id = 1L,
            workoutId = 10L,
            lapNr = 1L,
            timeStart = "2026-11-06 08:00:00",
            timeTotalS = 120,
            distanceTotalM = 600.0,
            speedAverageMps = 5.0,
            name = "Warmup",
            description = "Gentle spin"
        )
        val lapB = LapData(
            id = 2L,
            workoutId = 10L,
            lapNr = 2L,
            timeStart = "2026-11-06 08:02:00",
            timeTotalS = 180,
            distanceTotalM = 900.0,
            speedAverageMps = 5.0,
            name = "Tempo",
            description = "High cadence"
        )

        val merged = LapSplitAndMoveCalculator.calculateMergePreview(lapA, lapB)

        assertEquals(1L, merged.lapNr)
        assertEquals(300, merged.timeTotalS)
        assertEquals(1500.0, merged.distanceTotalM, 1e-4)
        assertEquals(5.0, merged.speedAverageMps, 1e-4)
        assertEquals("2026-11-06 08:00:00", merged.timeStart)
        assertEquals("Warmup / Tempo", merged.name)
        assertEquals("Gentle spin\nHigh cadence", merged.description)
    }

    @Test
    fun `recalculateLapsAfterMerge correctly merges interior laps and renumbers subsequent laps`() {
        val laps = listOf(
            LapData(id = 1L, workoutId = 10L, lapNr = 1L, timeTotalS = 100, distanceTotalM = 500.0, speedAverageMps = 5.0, name = "Lap 1"),
            LapData(id = 2L, workoutId = 10L, lapNr = 2L, timeTotalS = 200, distanceTotalM = 1000.0, speedAverageMps = 5.0, name = "Lap 2"),
            LapData(id = 3L, workoutId = 10L, lapNr = 3L, timeTotalS = 300, distanceTotalM = 1500.0, speedAverageMps = 5.0, name = "Lap 3"),
            LapData(id = 4L, workoutId = 10L, lapNr = 4L, timeTotalS = 400, distanceTotalM = 2000.0, speedAverageMps = 5.0, name = "Lap 4")
        )

        // Merge boundary 2 (Lap 2 + Lap 3)
        val result = LapSplitAndMoveCalculator.recalculateLapsAfterMerge(
            workoutId = 10L,
            existingLaps = laps,
            removedBoundaryLapNr = 2L
        )

        assertEquals(3, result.size)

        // Lap 1: untouched
        assertEquals(1L, result[0].lapNr)
        assertEquals(100, result[0].timeTotalS)
        assertEquals("Lap 1", result[0].name)

        // Merged Lap 2 (Lap 2 + Lap 3)
        assertEquals(2L, result[1].lapNr)
        assertEquals(500, result[1].timeTotalS)
        assertEquals(2500.0, result[1].distanceTotalM, 1e-4)
        assertEquals("Lap 2 / Lap 3", result[1].name)

        // Former Lap 4 becomes Lap 3
        assertEquals(3L, result[2].lapNr)
        assertEquals(400, result[2].timeTotalS)
        assertEquals(2000.0, result[2].distanceTotalM, 1e-4)
        assertEquals("Lap 4", result[2].name)
    }

    @Test
    fun `recalculateLapsAfterMerge handles first and last boundary merges`() {
        val laps = listOf(
            LapData(id = 1L, workoutId = 10L, lapNr = 1L, timeTotalS = 100, distanceTotalM = 500.0, speedAverageMps = 5.0),
            LapData(id = 2L, workoutId = 10L, lapNr = 2L, timeTotalS = 200, distanceTotalM = 1000.0, speedAverageMps = 5.0),
            LapData(id = 3L, workoutId = 10L, lapNr = 3L, timeTotalS = 300, distanceTotalM = 1500.0, speedAverageMps = 5.0)
        )

        // Merge boundary 1 (Lap 1 + Lap 2)
        val firstMerge = LapSplitAndMoveCalculator.recalculateLapsAfterMerge(10L, laps, 1L)
        assertEquals(2, firstMerge.size)
        assertEquals(1L, firstMerge[0].lapNr)
        assertEquals(300, firstMerge[0].timeTotalS)
        assertEquals(2L, firstMerge[1].lapNr)
        assertEquals(300, firstMerge[1].timeTotalS)

        // Merge boundary 2 (Lap 2 + Lap 3)
        val lastMerge = LapSplitAndMoveCalculator.recalculateLapsAfterMerge(10L, laps, 2L)
        assertEquals(2, lastMerge.size)
        assertEquals(1L, lastMerge[0].lapNr)
        assertEquals(100, lastMerge[0].timeTotalS)
        assertEquals(2L, lastMerge[1].lapNr)
        assertEquals(500, lastMerge[1].timeTotalS)
    }

    @Test
    @Tst("TST-UI-454.1")
    fun `recalculateLapsAfterMerge rejects invalid boundary numbers and single lap lists`() {
        val laps = listOf(
            LapData(id = 1L, workoutId = 10L, lapNr = 1L, timeTotalS = 100, distanceTotalM = 500.0, speedAverageMps = 5.0)
        )
        // Single lap list
        assertEquals(laps, LapSplitAndMoveCalculator.recalculateLapsAfterMerge(10L, laps, 1L))

        val twoLaps = listOf(
            LapData(id = 1L, workoutId = 10L, lapNr = 1L, timeTotalS = 100, distanceTotalM = 500.0, speedAverageMps = 5.0),
            LapData(id = 2L, workoutId = 10L, lapNr = 2L, timeTotalS = 200, distanceTotalM = 1000.0, speedAverageMps = 5.0)
        )
        // Invalid boundary 0
        assertEquals(twoLaps, LapSplitAndMoveCalculator.recalculateLapsAfterMerge(10L, twoLaps, 0L))
        // Invalid boundary 2 (there is no Lap 3)
        assertEquals(twoLaps, LapSplitAndMoveCalculator.recalculateLapsAfterMerge(10L, twoLaps, 2L))
    }

    @Test
    @Tst("TST-UI-454.1")
    fun `recalculateLapsAfterMerge supports non-contiguous lap numbers and renumbers contiguously`() {
        val nonContiguous = listOf(
            LapData(id = 2L, workoutId = 10L, lapNr = 2L, timeTotalS = 120, distanceTotalM = 600.0, speedAverageMps = 5.0, name = "Climb"),
            LapData(id = 3L, workoutId = 10L, lapNr = 3L, timeTotalS = 180, distanceTotalM = 900.0, speedAverageMps = 5.0, name = "Descent")
        )
        val merged = LapSplitAndMoveCalculator.recalculateLapsAfterMerge(
            workoutId = 10L,
            existingLaps = nonContiguous,
            removedBoundaryLapNr = 2L
        )
        assertEquals(1, merged.size)
        assertEquals(1L, merged[0].lapNr)
        assertEquals(300, merged[0].timeTotalS)
        assertEquals(1500.0, merged[0].distanceTotalM, 1e-4)
        assertEquals("Climb / Descent", merged[0].name)

        // With gap before adjacent pair: [1, 3, 4], merge 3+4 -> [1, 2]
        val gapped = listOf(
            LapData(id = 1L, workoutId = 10L, lapNr = 1L, timeTotalS = 100, distanceTotalM = 500.0, speedAverageMps = 5.0, name = "Start"),
            LapData(id = 3L, workoutId = 10L, lapNr = 3L, timeTotalS = 200, distanceTotalM = 1000.0, speedAverageMps = 5.0, name = "Mid"),
            LapData(id = 4L, workoutId = 10L, lapNr = 4L, timeTotalS = 300, distanceTotalM = 1500.0, speedAverageMps = 5.0, name = "Finish")
        )
        val mergedGapped = LapSplitAndMoveCalculator.recalculateLapsAfterMerge(10L, gapped, 3L)
        assertEquals(2, mergedGapped.size)
        assertEquals(1L, mergedGapped[0].lapNr)
        assertEquals("Start", mergedGapped[0].name)
        assertEquals(2L, mergedGapped[1].lapNr)
        assertEquals(500, mergedGapped[1].timeTotalS)
        assertEquals("Mid / Finish", mergedGapped[1].name)
    }

    @Test
    @Tst("TST-UI-454.1")
    fun `recalculateLapsAfterMerge recomputes merged metrics from updatedSamples when provided`() {
        val laps = listOf(
            LapData(id = 1L, workoutId = 10L, lapNr = 1L, timeTotalS = 100, distanceTotalM = 500.0, speedAverageMps = 5.0, name = "A"),
            LapData(id = 2L, workoutId = 10L, lapNr = 2L, timeTotalS = 100, distanceTotalM = 500.0, speedAverageMps = 5.0, name = "B"),
            LapData(id = 3L, workoutId = 10L, lapNr = 3L, timeTotalS = 100, distanceTotalM = 500.0, speedAverageMps = 5.0, name = "C")
        )
        // Updated samples after decrementLapNumbersAbove(1L): merged Lap 1 spans 0..250s (next lap starts at idx 3 = 250s, 1250m)
        val updatedSamples = listOf(
            createPoint(1, 0, 0, 0.0, 1),
            createPoint(2, 1, 100, 500.0, 1),
            createPoint(3, 2, 200, 1000.0, 1),
            createPoint(4, 3, 250, 1250.0, 2),
            createPoint(5, 4, 350, 1750.0, 2)
        )
        val result = LapSplitAndMoveCalculator.recalculateLapsAfterMerge(
            workoutId = 10L,
            existingLaps = laps,
            removedBoundaryLapNr = 1L,
            updatedSamples = updatedSamples
        )
        assertEquals(2, result.size)
        assertEquals(250, result[0].timeTotalS)
        assertEquals(1250.0, result[0].distanceTotalM, 1e-4)
        assertEquals(5.0, result[0].speedAverageMps, 1e-4)
        assertEquals("A / B", result[0].name)
    }
}
