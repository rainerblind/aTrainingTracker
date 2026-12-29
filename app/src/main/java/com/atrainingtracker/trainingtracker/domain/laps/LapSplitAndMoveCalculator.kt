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

import com.atrainingtracker.trainingtracker.domain.crop.CropWorkoutMath
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.aftermath.crop.CropSamplePoint

/**
 * Result data class representing validation and preview split lap metrics (REQ-UI-449.2 / ATT-907).
 */
data class LapSplitValidationResult(
    val isValid: Boolean,
    val targetLap: LapData? = null,
    val splitSampleIndex: Int = 0,
    val previewLapBefore: LapData? = null,
    val previewLapAfter: LapData? = null,
    val errorMessage: String? = null
)

/**
 * Result data class representing validation and preview metrics for moving a lap boundary (REQ-UI-450.2 / ATT-908).
 */
data class LapBoundaryMoveValidationResult(
    val isValid: Boolean,
    val boundaryLapNr: Long = 1L,
    val clampedSampleIndex: Int = 0,
    val previewLapK: LapData? = null,
    val previewLapKPlus1: LapData? = null,
    val errorMessage: String? = null
)

/**
 * Pure calculation engine for interactive lap splitting and boundary moving on recorded workout maps.
 * (REQ-UI-449 / ATT-907, with synergistic architecture for ATT-908)
 */
object LapSplitAndMoveCalculator {

    /**
     * Resolves the target lap being split based on the sample's current lapNr.
     */
    fun findTargetLap(
        samples: List<CropSamplePoint>,
        splitSampleIndex: Int,
        existingLaps: List<LapData>
    ): LapData? {
        if (splitSampleIndex !in samples.indices) return null
        val targetLapNr = samples[splitSampleIndex].lapNr
        return existingLaps.firstOrNull { it.lapNr == targetLapNr }
            ?: LapData(workoutId = 0L, lapNr = targetLapNr, timeTotalS = 0, distanceTotalM = 0.0, speedAverageMps = 0.0)
    }

    private data class LapSpanMetrics(
        val durationS: Int,
        val distanceM: Double,
        val avgSpeedMps: Double
    )

    private fun computeSpanMetrics(start: CropSamplePoint, end: CropSamplePoint): LapSpanMetrics {
        val durationS = (end.timeTotalS - start.timeTotalS).coerceAtLeast(0L).toInt()
        val distanceM = (end.distanceTotalM - start.distanceTotalM).coerceAtLeast(0.0)
        return LapSpanMetrics(
            durationS = durationS,
            distanceM = distanceM,
            avgSpeedMps = CropWorkoutMath.calculateAverageSpeed(distanceM, durationS)
        )
    }

    private fun resolveWorkoutId(
        preferredLap: LapData?,
        existingLaps: List<LapData>,
        fallbackWorkoutId: Long
    ): Long =
        preferredLap?.workoutId?.takeIf { it > 0L }
            ?: existingLaps.firstOrNull { it.workoutId > 0L }?.workoutId
            ?: fallbackWorkoutId

    /**
     * Validates whether [splitSampleIndex] can legally split the target lap,
     * ensuring both resulting laps have duration > 0 or distance > 0.0 (REQ-TRK-002, zero phantom laps)
     * while conserving the boundary interval `(splitSampleIndex - 1) -> splitSampleIndex` (REQ-UI-449.3).
     */
    fun validateSplit(
        samples: List<CropSamplePoint>,
        splitSampleIndex: Int,
        existingLaps: List<LapData> = emptyList(),
        workoutId: Long = 0L
    ): LapSplitValidationResult = when {
        samples.isEmpty() -> LapSplitValidationResult(isValid = false, errorMessage = "No samples available")
        splitSampleIndex !in samples.indices ->
            LapSplitValidationResult(isValid = false, errorMessage = "Split index out of bounds")
        else -> evaluateSplitCandidate(samples, splitSampleIndex, existingLaps, workoutId)
    }

    private fun evaluateSplitCandidate(
        samples: List<CropSamplePoint>,
        splitSampleIndex: Int,
        existingLaps: List<LapData>,
        workoutId: Long
    ): LapSplitValidationResult {
        val targetLapNr = samples[splitSampleIndex].lapNr
        val lapIndices = samples.indices.filter { samples[it].lapNr == targetLapNr }
        val startIndex = lapIndices.firstOrNull() ?: 0
        val endIndex = lapIndices.lastOrNull() ?: 0

        return when {
            lapIndices.size < 2 ->
                LapSplitValidationResult(isValid = false, errorMessage = "Lap has insufficient samples to split")
            splitSampleIndex <= startIndex || splitSampleIndex > endIndex -> LapSplitValidationResult(
                isValid = false,
                errorMessage = "Split point must be strictly inside the target lap"
            )
            else -> buildValidatedSplitResult(samples, splitSampleIndex, startIndex, endIndex, existingLaps, workoutId)
        }
    }

    @Suppress("LongParameterList")
    private fun buildValidatedSplitResult(
        samples: List<CropSamplePoint>,
        splitSampleIndex: Int,
        startIndex: Int,
        endIndex: Int,
        existingLaps: List<LapData>,
        workoutId: Long
    ): LapSplitValidationResult {
        val targetLapNr = samples[splitSampleIndex].lapNr
        val targetLap = existingLaps.firstOrNull { it.lapNr == targetLapNr }
        val lapEndAnchorIndex = if (endIndex + 1 < samples.size) endIndex + 1 else endIndex
        val p1Start = samples[startIndex]
        val splitPt = samples[splitSampleIndex]
        val part1 = computeSpanMetrics(p1Start, splitPt)
        val part2 = computeSpanMetrics(splitPt, samples[lapEndAnchorIndex])

        return when {
            part1.durationS <= 0 && part1.distanceM <= 0.0 ->
                LapSplitValidationResult(isValid = false, errorMessage = "First split lap would be empty")
            part2.durationS <= 0 && part2.distanceM <= 0.0 ->
                LapSplitValidationResult(isValid = false, errorMessage = "Second split lap would be empty")
            else -> {
                val resolvedWorkoutId = resolveWorkoutId(targetLap, existingLaps, workoutId)
                val lapBefore = LapData(
                    id = 0L, workoutId = resolvedWorkoutId, lapNr = targetLapNr,
                    timeStart = p1Start.timeStr ?: targetLap?.timeStart,
                    timeTotalS = part1.durationS, distanceTotalM = part1.distanceM,
                    speedAverageMps = part1.avgSpeedMps, name = targetLap?.name, description = targetLap?.description
                )
                val lapAfter = LapData(
                    id = 0L, workoutId = resolvedWorkoutId, lapNr = targetLapNr + 1L,
                    timeStart = splitPt.timeStr, timeTotalS = part2.durationS,
                    distanceTotalM = part2.distanceM, speedAverageMps = part2.avgSpeedMps,
                    name = null, description = null
                )
                LapSplitValidationResult(
                    isValid = true, targetLap = targetLap, splitSampleIndex = splitSampleIndex,
                    previewLapBefore = lapBefore, previewLapAfter = lapAfter
                )
            }
        }
    }

    /**
     * Recalculates the complete sequence of laps after a split (REQ-UI-449.3, REQ-UI-449.4).
     * [updatedSamples] contains points with their updated lap numbers.
     * When [splitLapNr] is provided, laps `<= splitLapNr` keep their original metadata,
     * the newly created second half (`splitLapNr + 1`) starts clean (`name = null`, `description = null`),
     * and shifted laps `> splitLapNr + 1` retain the metadata of their original unshifted lap (`lapNr - 1`).
     */
    fun recalculateLapsAfterSplit(
        workoutId: Long,
        existingLaps: List<LapData>,
        updatedSamples: List<CropSamplePoint>,
        splitLapNr: Long? = null
    ): List<LapData> {
        val groupedByLap = updatedSamples.groupBy { it.lapNr }
        val allLapNrs = groupedByLap.keys.sorted()

        val resultLaps = mutableListOf<LapData>()
        var newSequenceNr = 1L

        for (lapIdx in allLapNrs.indices) {
            val lapNr = allLapNrs[lapIdx]
            val pts = groupedByLap[lapNr] ?: continue
            if (pts.isEmpty()) continue
            val firstPt = pts.first()
            val endAnchorPt = if (lapIdx + 1 < allLapNrs.size) {
                groupedByLap[allLapNrs[lapIdx + 1]]?.firstOrNull() ?: pts.last()
            } else {
                pts.last()
            }

            val durationS = (endAnchorPt.timeTotalS - firstPt.timeTotalS).coerceAtLeast(0L).toInt()
            val distanceM = (endAnchorPt.distanceTotalM - firstPt.distanceTotalM).coerceAtLeast(0.0)

            if (durationS <= 0 && distanceM <= 0.0) continue

            val avgSpeed = CropWorkoutMath.calculateAverageSpeed(distanceM, durationS)
            val matchedExisting = when {
                splitLapNr == null -> existingLaps.firstOrNull { it.lapNr == lapNr }
                lapNr <= splitLapNr -> existingLaps.firstOrNull { it.lapNr == lapNr }
                lapNr == splitLapNr + 1L -> null
                else -> existingLaps.firstOrNull { it.lapNr == lapNr - 1L }
            }

            resultLaps.add(
                LapData(
                    id = 0L,
                    workoutId = workoutId,
                    lapNr = newSequenceNr++,
                    timeStart = firstPt.timeStr ?: matchedExisting?.timeStart,
                    timeTotalS = durationS,
                    distanceTotalM = distanceM,
                    speedAverageMps = avgSpeed,
                    name = matchedExisting?.name,
                    description = matchedExisting?.description
                )
            )
        }

        if (resultLaps.isEmpty()) {
            resultLaps.add(
                LapData(
                    id = 0L,
                    workoutId = workoutId,
                    lapNr = 1L,
                    timeTotalS = 1,
                    distanceTotalM = 0.0,
                    speedAverageMps = 0.0
                )
            )
        }

        return resultLaps
    }

    /**
     * Validates shifting the boundary between [boundaryLapNr] (Lap k) and [boundaryLapNr] + 1 (Lap k+1)
     * to [newBoundaryIndex], enforcing boundary clamping within [startIndex(k) + 1, endIndex(k+1) - 1],
     * boundary-interval conservation, and zero-phantom lap invariants (REQ-UI-450.3 / ATT-908 / ATT-10226).
     */
    fun validateBoundaryMove(
        samples: List<CropSamplePoint>,
        boundaryLapNr: Long,
        newBoundaryIndex: Int,
        existingLaps: List<LapData> = emptyList(),
        workoutId: Long = 0L
    ): LapBoundaryMoveValidationResult {
        if (samples.isEmpty()) {
            return LapBoundaryMoveValidationResult(
                isValid = false,
                boundaryLapNr = boundaryLapNr,
                errorMessage = "No samples available"
            )
        }

        val lapKIndices = samples.indices.filter { samples[it].lapNr == boundaryLapNr }
        val lapKPlus1Indices = samples.indices.filter { samples[it].lapNr == boundaryLapNr + 1L }

        return if (lapKIndices.isEmpty() || lapKPlus1Indices.isEmpty()) {
            LapBoundaryMoveValidationResult(
                isValid = false,
                boundaryLapNr = boundaryLapNr,
                errorMessage = "Adjacent laps $boundaryLapNr and ${boundaryLapNr + 1} not found"
            )
        } else {
            val startK = lapKIndices.first()
            val endKPlus1 = lapKPlus1Indices.last()
            val minBoundaryIndex = (startK + 1).coerceAtMost(endKPlus1 - 1)
            val maxBoundaryIndex = (endKPlus1 - 1).coerceAtLeast(startK + 1)
            val clampedIndex = newBoundaryIndex.coerceIn(minBoundaryIndex, maxBoundaryIndex)
            if (clampedIndex - 1 < startK || clampedIndex > endKPlus1) {
                LapBoundaryMoveValidationResult(
                    isValid = false, boundaryLapNr = boundaryLapNr,
                    clampedSampleIndex = clampedIndex, errorMessage = "Boundary position out of legal lap range"
                )
            } else {
                buildValidatedBoundaryMoveResult(
                    samples = samples,
                    boundaryLapNr = boundaryLapNr,
                    startK = startK,
                    clampedIndex = clampedIndex,
                    endKPlus1 = endKPlus1,
                    existingLaps = existingLaps,
                    workoutId = workoutId
                )
            }
        }
    }

    @Suppress("LongParameterList")
    private fun buildValidatedBoundaryMoveResult(
        samples: List<CropSamplePoint>,
        boundaryLapNr: Long,
        startK: Int,
        clampedIndex: Int,
        endKPlus1: Int,
        existingLaps: List<LapData>,
        workoutId: Long
    ): LapBoundaryMoveValidationResult {
        val lapKPlus1EndAnchorIndex = if (endKPlus1 + 1 < samples.size) endKPlus1 + 1 else endKPlus1
        val pKStart = samples[startK]
        val boundaryPt = samples[clampedIndex]
        val spanK = computeSpanMetrics(pKStart, boundaryPt)
        val spanKPlus1 = computeSpanMetrics(boundaryPt, samples[lapKPlus1EndAnchorIndex])

        return when {
            spanK.durationS <= 0 && spanK.distanceM <= 0.0 -> LapBoundaryMoveValidationResult(
                isValid = false, boundaryLapNr = boundaryLapNr,
                clampedSampleIndex = clampedIndex, errorMessage = "First lap would be empty"
            )
            spanKPlus1.durationS <= 0 && spanKPlus1.distanceM <= 0.0 -> LapBoundaryMoveValidationResult(
                isValid = false, boundaryLapNr = boundaryLapNr,
                clampedSampleIndex = clampedIndex, errorMessage = "Second lap would be empty"
            )
            else -> {
                val existingK = existingLaps.firstOrNull { it.lapNr == boundaryLapNr }
                val existingKPlus1 = existingLaps.firstOrNull { it.lapNr == boundaryLapNr + 1L }
                val resolvedWorkoutId = resolveWorkoutId(existingK ?: existingKPlus1, existingLaps, workoutId)
                val previewLapK = LapData(
                    id = existingK?.id ?: 0L, workoutId = resolvedWorkoutId, lapNr = boundaryLapNr,
                    timeStart = pKStart.timeStr ?: existingK?.timeStart,
                    timeTotalS = spanK.durationS, distanceTotalM = spanK.distanceM,
                    speedAverageMps = spanK.avgSpeedMps, name = existingK?.name, description = existingK?.description
                )
                val previewLapKPlus1 = LapData(
                    id = existingKPlus1?.id ?: 0L, workoutId = resolvedWorkoutId, lapNr = boundaryLapNr + 1L,
                    timeStart = boundaryPt.timeStr ?: existingKPlus1?.timeStart,
                    timeTotalS = spanKPlus1.durationS, distanceTotalM = spanKPlus1.distanceM,
                    speedAverageMps = spanKPlus1.avgSpeedMps,
                    name = existingKPlus1?.name, description = existingKPlus1?.description
                )
                LapBoundaryMoveValidationResult(
                    isValid = true, boundaryLapNr = boundaryLapNr, clampedSampleIndex = clampedIndex,
                    previewLapK = previewLapK, previewLapKPlus1 = previewLapKPlus1
                )
            }
        }
    }

    /**
     * Recalculates the complete sequence of laps after shifting the boundary between
     * [boundaryLapNr] and [boundaryLapNr] + 1. Only these two adjacent laps are updated; all other
     * laps (1..k-1 and k+2..K) retain their exact existing properties and summaries.
     */
    fun recalculateLapsAfterBoundaryMove(
        workoutId: Long,
        existingLaps: List<LapData>,
        samples: List<CropSamplePoint>,
        boundaryLapNr: Long,
        newBoundarySampleIndex: Int
    ): List<LapData> {
        val validation = validateBoundaryMove(samples, boundaryLapNr, newBoundarySampleIndex, existingLaps, workoutId)
        if (!validation.isValid || validation.previewLapK == null || validation.previewLapKPlus1 == null) {
            return existingLaps
        }

        return existingLaps.map { lap ->
            when (lap.lapNr) {
                boundaryLapNr -> validation.previewLapK
                boundaryLapNr + 1L -> validation.previewLapKPlus1
                else -> lap
            }
        }
    }

    /**
     * Calculates the preview [LapData] resulting from merging two adjacent laps [lapA] and [lapB] (REQ-UI-454.2 / ATT-5482).
     *
     * Computes the combined active duration, summed distance, and re-computes average speed
     * via [CropWorkoutMath.calculateAverageSpeed]. Preserves and combines non-empty custom names
     * and descriptions cleanly.
     */
    fun calculateMergePreview(lapA: LapData, lapB: LapData): LapData {
        val mergedDuration = (lapA.timeTotalS + lapB.timeTotalS).coerceAtLeast(0)
        val mergedDistance = (lapA.distanceTotalM + lapB.distanceTotalM).coerceAtLeast(0.0)
        val avgSpeed = CropWorkoutMath.calculateAverageSpeed(mergedDistance, mergedDuration)

        val mergedName = when {
            !lapA.name.isNullOrBlank() && !lapB.name.isNullOrBlank() -> {
                if (lapA.name == lapB.name) lapA.name else "${lapA.name} / ${lapB.name}"
            }
            !lapA.name.isNullOrBlank() -> lapA.name
            !lapB.name.isNullOrBlank() -> lapB.name
            else -> null
        }

        val mergedDescription = when {
            !lapA.description.isNullOrBlank() && !lapB.description.isNullOrBlank() -> {
                if (lapA.description == lapB.description) lapA.description else "${lapA.description}\n${lapB.description}"
            }
            !lapA.description.isNullOrBlank() -> lapA.description
            !lapB.description.isNullOrBlank() -> lapB.description
            else -> null
        }

        return LapData(
            id = lapA.id,
            workoutId = lapA.workoutId,
            lapNr = lapA.lapNr,
            timeStart = lapA.timeStart ?: lapB.timeStart,
            timeTotalS = mergedDuration,
            distanceTotalM = mergedDistance,
            speedAverageMps = avgSpeed,
            name = mergedName,
            description = mergedDescription
        )
    }

    /**
     * Recalculates the complete sequence of laps after removing the boundary between
     * [removedBoundaryLapNr] (Lap k) and [removedBoundaryLapNr] + 1 (Lap k+1) (REQ-UI-454.3 / ATT-5482).
     *
     * Merges Lap k and Lap k+1 into a single Lap k with combined duration, distance, and speed.
     * Decrements lap numbers for all subsequent laps (L > k+1) so the resulting list has size N-1
     * and strictly contiguous 1..N-1 lap numbers.
     *
     * @param workoutId The ID of the workout.
     * @param existingLaps The list of existing LapData objects before boundary deletion.
     * @param removedBoundaryLapNr The 1-based lap number of the first lap in the merged pair (1 <= k < N).
     * @param updatedSamples Optional list of CropSamplePoints with updated lap numbers if available.
     * @return List of updated LapData with contiguous 1..N-1 lap numbers, or [existingLaps] if invalid.
     */
    private fun applyMergedSampleMetrics(
        baseMergedLap: LapData,
        removedBoundaryLapNr: Long,
        updatedSamples: List<CropSamplePoint>?
    ): LapData {
        val mergedIndices = updatedSamples
            ?.indices
            ?.filter { updatedSamples[it].lapNr == removedBoundaryLapNr }
            .orEmpty()
        return if (updatedSamples == null || mergedIndices.isEmpty()) {
            baseMergedLap
        } else {
            val firstPt = updatedSamples[mergedIndices.first()]
            val lastIdx = mergedIndices.last()
            val endAnchorPt = if (lastIdx + 1 < updatedSamples.size) {
                updatedSamples[lastIdx + 1]
            } else {
                updatedSamples[lastIdx]
            }
            val span = computeSpanMetrics(firstPt, endAnchorPt)
            if (span.durationS > 0 || span.distanceM > 0.0) {
                baseMergedLap.copy(
                    timeStart = firstPt.timeStr ?: baseMergedLap.timeStart,
                    timeTotalS = span.durationS,
                    distanceTotalM = span.distanceM,
                    speedAverageMps = span.avgSpeedMps
                )
            } else {
                baseMergedLap
            }
        }
    }

    fun recalculateLapsAfterMerge(
        workoutId: Long,
        existingLaps: List<LapData>,
        removedBoundaryLapNr: Long,
        updatedSamples: List<CropSamplePoint>? = null
    ): List<LapData> {
        val sortedLaps = existingLaps.sortedBy { it.lapNr }
        val isBoundaryEligible = existingLaps.size >= 2 && removedBoundaryLapNr >= 1L
        val lapA = if (isBoundaryEligible) sortedLaps.firstOrNull { it.lapNr == removedBoundaryLapNr } else null
        val lapB = if (lapA != null) sortedLaps.firstOrNull { it.lapNr == removedBoundaryLapNr + 1L } else null
        if (lapA == null || lapB == null) {
            return existingLaps
        }

        val mergedLap = applyMergedSampleMetrics(
            baseMergedLap = calculateMergePreview(lapA, lapB).copy(workoutId = workoutId, lapNr = removedBoundaryLapNr),
            removedBoundaryLapNr = removedBoundaryLapNr,
            updatedSamples = updatedSamples
        )

        var seqNr = 1L
        return sortedLaps.mapNotNull { lap ->
            when (lap.lapNr) {
                removedBoundaryLapNr -> mergedLap.copy(workoutId = workoutId, lapNr = seqNr++)
                removedBoundaryLapNr + 1L -> null
                else -> lap.copy(workoutId = workoutId, lapNr = seqNr++)
            }
        }
    }
}
