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

package com.atrainingtracker.trainingtracker.domain.crop

import com.atrainingtracker.banalservice.odometry.MultisportTelemetryAnchor
import com.atrainingtracker.banalservice.odometry.VehicleDrivingEvent
import com.atrainingtracker.trainingtracker.ui.aftermath.crop.CropSamplePoint

/**
 * Pure-JVM eligibility and tail-truncation index resolution for one-tap `"Stop & Trim"`
 * car-driving tail removal (`REQ-WKO-041.1`, `ATT-9837`).
 *
 * Keeps zero Android/SQLite/UI coupling so all boundary cases execute deterministically on the JVM.
 */
object VehicleDrivingTrimMath {

    /** Minimum retained workout total duration (seconds) required before allowing tail trim. */
    const val MIN_RETAINED_DURATION_S: Long = 30L

    /** Minimum retained workout active duration (seconds) required before allowing tail trim. */
    const val MIN_RETAINED_ACTIVE_DURATION_S: Long = 15L

    /** Minimum sample count required so trimming retains >= 2 samples and removes >= 1 tail row. */
    const val MIN_TOTAL_SAMPLES_FOR_TRIM: Int = 3

    /**
     * Evaluates whether a live [VehicleDrivingEvent] carries a valid pre-drive exit anchor that
     * leaves a meaningful workout prior to the driving tail (`REQ-WKO-041.1`).
     */
    @JvmStatic
    fun isAnchorEligibleForLiveTrim(event: VehicleDrivingEvent?): Boolean {
        if (event == null) return false
        val exit = event.preDriveExitAnchor
        val confirmed = event.confirmedAnchor
        val hasValidDuration = exit.totalTimeS >= MIN_RETAINED_DURATION_S &&
            exit.activeTimeS >= MIN_RETAINED_ACTIVE_DURATION_S
        val hasDrivingTail = confirmed.totalTimeS > exit.totalTimeS
        val hasValidDistance = exit.totalDistanceM.isFinite() && exit.totalDistanceM >= 0.0
        return hasValidDuration && hasDrivingTail && hasValidDistance
    }

    /**
     * Returns `true` when all sample rows carry zero `TIME_TOTAL` and duration/matching should
     * fall back consistently to `TIME_ACTIVE` across both [VehicleDrivingTrimMath] and
     * `WorkoutRepository.cropWorkout()` (`REQ-WKO-041.1`).
     */
    @JvmStatic
    fun shouldUseActiveTimeFallback(samples: List<CropSamplePoint>): Boolean =
        samples.isNotEmpty() && samples.all { it.timeTotalS == 0L }

    /**
     * Computes effective cropped duration in seconds between [startIndex] and [endIndex],
     * using the identical `TIME_ACTIVE` fallback rule when all `timeTotalS == 0L`.
     */
    @JvmStatic
    fun effectiveDurationSeconds(
        samples: List<CropSamplePoint>,
        startIndex: Int,
        endIndex: Int
    ): Long {
        if (startIndex !in samples.indices || endIndex !in samples.indices || startIndex > endIndex) {
            return 0L
        }
        val useActive = shouldUseActiveTimeFallback(samples)
        return if (useActive) {
            (samples[endIndex].timeActiveS - samples[startIndex].timeActiveS).coerceAtLeast(0L)
        } else {
            (samples[endIndex].timeTotalS - samples[startIndex].timeTotalS).coerceAtLeast(0L)
        }
    }

    /**
     * Resolves the inclusive 0-based `endIndex` matching [anchor] in persisted [samples], or
     * returns `null` when trimming would leave an invalid/too-short workout or zero tail rows.
     */
    @JvmStatic
    fun resolveTailTrimEndIndex(
        samples: List<CropSamplePoint>,
        anchor: MultisportTelemetryAnchor?
    ): Int? {
        if (anchor == null || samples.size < MIN_TOTAL_SAMPLES_FOR_TRIM) return null
        val useActive = shouldUseActiveTimeFallback(samples)
        val matchedIndex = findLastMatchingIndex(samples, anchor, useActive)
            ?.takeIf { it in 1 until samples.lastIndex }
        val isEligible = matchedIndex != null && isRetainedRangeValid(samples, matchedIndex, useActive)
        return if (isEligible) matchedIndex else null
    }

    private fun isRetainedRangeValid(
        samples: List<CropSamplePoint>,
        endIndex: Int,
        useActive: Boolean
    ): Boolean {
        val retainedDurationS = effectiveDurationSeconds(samples, 0, endIndex)
        val minRequiredS = if (useActive) MIN_RETAINED_ACTIVE_DURATION_S else MIN_RETAINED_DURATION_S
        return retainedDurationS >= minRequiredS && CropWorkoutMath.isCropValid(
            startIndex = 0,
            endIndex = endIndex,
            totalPoints = samples.size,
            durationSec = retainedDurationS.toDouble()
        )
    }

    private fun findLastMatchingIndex(
        samples: List<CropSamplePoint>,
        anchor: MultisportTelemetryAnchor,
        useActive: Boolean
    ): Int? {
        val targetSec = if (useActive) anchor.activeTimeS.toLong() else anchor.totalTimeS.toLong()
        var lastMatch: Int? = null
        for (i in samples.indices) {
            val sampleSec = if (useActive) samples[i].timeActiveS else samples[i].timeTotalS
            if (sampleSec <= targetSec) {
                lastMatch = i
            } else {
                break
            }
        }
        return lastMatch
    }
}
