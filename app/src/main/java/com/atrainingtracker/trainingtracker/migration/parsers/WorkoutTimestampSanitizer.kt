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
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Lightweight timestamped trackpoint anchor captured during streaming parsing so
 * [WorkoutTimestampSanitizer] can strip opening cold-start outliers and accumulate
 * gap-bounded active moving time without reading back [ContentValues].
 */
internal data class TimestampSample(
    val lapNr: Long,
    val epochMs: Long?,
    val dbTime: String
)

/**
 * Per-lap sanitized timing metrics produced by [WorkoutTimestampSanitizer].
 */
internal data class SanitizedLapStats(
    val startTime: String?,
    val totalTimeSeconds: Double,
    val activeTimeSeconds: Double,
    val retainedSampleCount: Int
)

/**
 * Workout-level sanitized timing summary produced by [WorkoutTimestampSanitizer].
 */
internal data class SanitizedTimelineResult(
    val droppedSampleCount: Int,
    val firstTime: String?,
    val lastTime: String?,
    val activeTimeSeconds: Int,
    val totalTimeSeconds: Int,
    val perLapStats: Map<Long, SanitizedLapStats>
)

/**
 * Result returned by [WorkoutTimestampSanitizer.applyToParsedWorkout] after mutating
 * buffered samples and lap records in place.
 */
internal data class AppliedTimelineResult(
    val firstTime: String?,
    val lastTime: String?,
    val activeTimeSeconds: Int?,
    val droppedSampleCount: Int = 0
)

private data class TimelineBounds(
    val firstTime: String?,
    val lastTime: String?,
    val firstEpochMs: Long?,
    val maxMonotonicEpochMs: Long?
)

/**
 * Pure-JVM timestamp outlier sanitizer and gap-bounded active-time calculator shared by
 * [GpxWorkoutParser], [TcxWorkoutParser], [FitWorkoutParser], and
 * [com.atrainingtracker.trainingtracker.migration.LegacyImportEngine] (`REQ-MIG-064`).
 */
internal object WorkoutTimestampSanitizer {
    /**
     * Maximum consecutive trackpoint delta (5 minutes) counted toward active moving time.
     * Preserves 1 s–120 s Smart Recording / UltraTrac / tunnel intervals while excluding
     * multi-minute pauses, lunch breaks, overnight bikepacking stops, and multi-day gaps.
     */
    const val DEFAULT_MAX_ACTIVE_GAP_MS: Long = 300_000L

    /** Minimum jump (4 hours) for dropping an isolated opening cold-start prefix before a larger main track. */
    const val COLD_START_GAP_THRESHOLD_MS: Long = 4L * 3_600_000L

    /** Extreme multi-day jump (24 hours) for dropping a stale opening prefix even on minimal 2-point tracks. */
    const val EXTREME_COLD_START_GAP_MS: Long = 24L * 3_600_000L

    /** Maximum number of opening outlier samples that can form a cold-start prefix. */
    const val MAX_COLD_START_PREFIX_POINTS: Int = 5

    /** Maximum internal time span (2 minutes) of an opening cold-start prefix. */
    const val MAX_COLD_START_PREFIX_SPAN_MS: Long = 120_000L

    private const val MS_PER_SECOND: Double = 1000.0
    private const val MIN_SAMPLES_FOR_DELTA: Int = 2

    /**
     * Detects and strips opening cold-start outlier timestamp prefixes, guards against
     * non-monotonic/backward timestamps, and computes gap-bounded [SanitizedTimelineResult].
     */
    fun sanitizeAndCompute(
        samples: List<TimestampSample>,
        maxActiveGapMs: Long = DEFAULT_MAX_ACTIVE_GAP_MS
    ): SanitizedTimelineResult {
        if (samples.isEmpty()) {
            return SanitizedTimelineResult(0, null, null, 0, 0, emptyMap())
        }

        val validIndices = collectValidIndices(samples)
        val startValidPos = findAuthenticStartValidPosition(samples, validIndices)
        val droppedSampleCount = if (startValidPos == 0) 0 else validIndices[startValidPos]
        val retained = samples.subList(droppedSampleCount, samples.size)

        val bounds = extractTimelineBounds(retained)
        val (perLapStats, totalLapActiveMs) = computePerLapStats(retained, maxActiveGapMs)
        val effectiveActiveMs = resolveEffectiveActiveMs(perLapStats, retained, totalLapActiveMs, maxActiveGapMs)

        val activeTimeSeconds = (effectiveActiveMs / MS_PER_SECOND).roundToInt().coerceAtLeast(0)
        val rawTotalSec = resolveDurationSeconds(
            firstTime = bounds.firstTime,
            lastTime = bounds.lastTime,
            firstEpochMs = bounds.firstEpochMs,
            maxMonotonicEpochMs = bounds.maxMonotonicEpochMs
        )
        val totalTimeSeconds = rawTotalSec.roundToInt().coerceAtLeast(activeTimeSeconds)

        return SanitizedTimelineResult(
            droppedSampleCount = droppedSampleCount,
            firstTime = bounds.firstTime,
            lastTime = bounds.lastTime,
            activeTimeSeconds = activeTimeSeconds,
            totalTimeSeconds = totalTimeSeconds,
            perLapStats = perLapStats
        )
    }

    /**
     * Applies cold-start outlier stripping, all-outlier opening lap pruning (folding any
     * distance onto the first retained lap), and per-lap / workout timing updates uniformly
     * across GPX, timer-less TCX, and timer-less FIT parsers (`REQ-MIG-064`).
     */
    fun applyToParsedWorkout(
        timestampSamples: List<TimestampSample>,
        bufferedSamples: MutableList<ContentValues>,
        parsedLaps: MutableList<ParsedLap>,
        initialFirstTime: String?,
        initialLastTime: String?,
        updateLapDurations: Boolean = true
    ): AppliedTimelineResult {
        if (timestampSamples.none { it.epochMs != null }) {
            return AppliedTimelineResult(initialFirstTime, initialLastTime, activeTimeSeconds = null)
        }

        val timeline = sanitizeAndCompute(timestampSamples)
        val dropped = timeline.droppedSampleCount
        if (dropped > 0 && dropped < bufferedSamples.size) {
            bufferedSamples.subList(0, dropped).clear()
            pruneAllOutlierOpeningLaps(parsedLaps, timeline.perLapStats)
        }

        val hasDropped = dropped > 0
        val resolvedFirstTime = resolveTimelineFirstTime(hasDropped, timeline.firstTime, initialFirstTime)
        val resolvedLastTime = timeline.lastTime ?: initialLastTime
        updateLapMetadataAndTiming(parsedLaps, timeline.perLapStats, hasDropped, updateLapDurations)

        return AppliedTimelineResult(
            firstTime = resolvedFirstTime,
            lastTime = resolvedLastTime,
            activeTimeSeconds = if (updateLapDurations) timeline.activeTimeSeconds else null,
            droppedSampleCount = if (dropped > 0 && dropped < timestampSamples.size) dropped else 0
        )
    }

    /**
     * Fallback helper computing gap-bounded active seconds directly from persisted/buffered
     * [ContentValues] samples when a parser or test fixture did not supply [ParsedWorkoutData.activeTimeSeconds].
     * Returns `null` when fewer than 2 valid timestamps exist.
     */
    fun computeActiveTimeSecondsFromContentValues(
        bufferedSamples: List<ContentValues>,
        maxActiveGapMs: Long = DEFAULT_MAX_ACTIVE_GAP_MS
    ): Int? {
        if (bufferedSamples.size < MIN_SAMPLES_FOR_DELTA) return null
        val samples = bufferedSamples.mapNotNull(::toTimestampSampleOrNull)
        return if (samples.size >= MIN_SAMPLES_FOR_DELTA) {
            sanitizeAndCompute(samples, maxActiveGapMs).activeTimeSeconds
        } else {
            null
        }
    }

    private fun resolveTimelineFirstTime(
        hasDropped: Boolean,
        sanitizedFirstTime: String?,
        initialFirstTime: String?
    ): String? {
        return if (hasDropped || initialFirstTime == null) {
            sanitizedFirstTime ?: initialFirstTime
        } else {
            initialFirstTime
        }
    }

    private fun updateLapMetadataAndTiming(
        parsedLaps: List<ParsedLap>,
        perLapStats: Map<Long, SanitizedLapStats>,
        hasDropped: Boolean,
        updateLapDurations: Boolean
    ) {
        for (lap in parsedLaps) {
            val stats = perLapStats[lap.lapNr] ?: continue
            if (hasDropped || lap.startTime.isNullOrBlank()) {
                lap.startTime = stats.startTime
            }
            if (updateLapDurations) {
                lap.totalTimeSeconds = stats.totalTimeSeconds
                lap.activeTimeSeconds = stats.activeTimeSeconds
            }
        }
    }

    private fun toTimestampSampleOrNull(cv: ContentValues): TimestampSample? {
        val rawTime = cv.getAsString("time")?.takeIf { it.isNotBlank() }
        val epochMs = rawTime?.let { WorkoutTimestampParser.parseIsoToEpochMillis(it) }
        return if (rawTime != null && epochMs != null) {
            val lapNr = cv.getAsLong(SensorType.LAP_NR.name) ?: 0L
            TimestampSample(lapNr = lapNr, epochMs = epochMs, dbTime = rawTime)
        } else {
            null
        }
    }

    private fun pruneAllOutlierOpeningLaps(
        parsedLaps: MutableList<ParsedLap>,
        perLapStats: Map<Long, SanitizedLapStats>
    ) {
        var droppedDistance = 0.0
        val lapIter = parsedLaps.iterator()
        while (lapIter.hasNext() && parsedLaps.size > 1) {
            val lap = lapIter.next()
            if (lap.lapNr in perLapStats) break
            droppedDistance += lap.distanceMeters
            lapIter.remove()
        }
        if (droppedDistance > 0.0 && parsedLaps.isNotEmpty()) {
            parsedLaps[0].distanceMeters += droppedDistance
        }
    }

    private fun collectValidIndices(samples: List<TimestampSample>): List<Int> {
        val validIndices = ArrayList<Int>(samples.size)
        for (i in samples.indices) {
            if (samples[i].epochMs != null) {
                validIndices.add(i)
            }
        }
        return validIndices
    }

    private fun extractTimelineBounds(retained: List<TimestampSample>): TimelineBounds {
        var firstTime: String? = null
        var firstEpochMs: Long? = null
        var maxMonotonicEpochMs: Long? = null
        var lastMonotonicDbTime: String? = null

        for (sample in retained) {
            if (firstTime == null) firstTime = sample.dbTime
            val ep = sample.epochMs ?: continue
            if (firstEpochMs == null) {
                firstEpochMs = ep
                firstTime = sample.dbTime
            }
            if (maxMonotonicEpochMs == null || ep >= maxMonotonicEpochMs) {
                maxMonotonicEpochMs = ep
                lastMonotonicDbTime = sample.dbTime
            }
        }

        return TimelineBounds(
            firstTime = firstTime,
            lastTime = lastMonotonicDbTime ?: retained.lastOrNull()?.dbTime,
            firstEpochMs = firstEpochMs,
            maxMonotonicEpochMs = maxMonotonicEpochMs
        )
    }

    private fun computePerLapStats(
        retained: List<TimestampSample>,
        maxActiveGapMs: Long
    ): Pair<Map<Long, SanitizedLapStats>, Long> {
        val groupedByLap = LinkedHashMap<Long, MutableList<TimestampSample>>()
        for (sample in retained) {
            groupedByLap.getOrPut(sample.lapNr) { mutableListOf() }.add(sample)
        }
        val perLapStats = LinkedHashMap<Long, SanitizedLapStats>(groupedByLap.size)
        var totalLapActiveMs = 0L
        for ((lapNr, lapSamples) in groupedByLap) {
            val (stats, activeMs) = computeLapStats(lapSamples, maxActiveGapMs)
            perLapStats[lapNr] = stats
            totalLapActiveMs += activeMs
        }
        return perLapStats to totalLapActiveMs
    }

    private fun resolveEffectiveActiveMs(
        perLapStats: Map<Long, SanitizedLapStats>,
        retained: List<TimestampSample>,
        totalLapActiveMs: Long,
        maxActiveGapMs: Long
    ): Long {
        val singlePointLapsOnly = perLapStats.size > 1 &&
            perLapStats.values.all { it.retainedSampleCount <= 1 } &&
            retained.size >= MIN_SAMPLES_FOR_DELTA
        return if (singlePointLapsOnly) {
            accumulateMonotonicActiveMs(retained, maxActiveGapMs)
        } else {
            totalLapActiveMs
        }
    }

    private fun resolveDurationSeconds(
        firstTime: String?,
        lastTime: String?,
        firstEpochMs: Long?,
        maxMonotonicEpochMs: Long?
    ): Double {
        val parsed = if (firstTime != null && lastTime != null) {
            WorkoutTimestampParser.computeDurationSeconds(firstTime, lastTime)
        } else {
            null
        }
        return when {
            parsed != null -> parsed
            firstEpochMs != null && maxMonotonicEpochMs != null ->
                (maxMonotonicEpochMs - firstEpochMs).coerceAtLeast(0L) / MS_PER_SECOND
            else -> 0.0
        }
    }

    private fun findAuthenticStartValidPosition(
        samples: List<TimestampSample>,
        validIndices: List<Int>
    ): Int {
        if (validIndices.size < MIN_SAMPLES_FOR_DELTA) return 0
        var startValidPos = 0
        while (startValidPos < validIndices.size - 1 && startValidPos < MAX_COLD_START_PREFIX_POINTS) {
            val matchedLen = matchColdStartPrefixLength(samples, validIndices, startValidPos)
            if (matchedLen == 0) break
            startValidPos += matchedLen
        }
        return startValidPos
    }

    private fun matchColdStartPrefixLength(
        samples: List<TimestampSample>,
        validIndices: List<Int>,
        startValidPos: Int
    ): Int {
        val maxPrefixLen = minOf(
            MAX_COLD_START_PREFIX_POINTS - startValidPos,
            validIndices.size - 1 - startValidPos
        )
        return (maxPrefixLen downTo 1).firstOrNull { k ->
            matchesColdStartPrefixAt(samples, validIndices, startValidPos, k)
        } ?: 0
    }

    private fun matchesColdStartPrefixAt(
        samples: List<TimestampSample>,
        validIndices: List<Int>,
        startValidPos: Int,
        prefixLen: Int
    ): Boolean {
        val firstEpoch = samples[validIndices[startValidPos]].epochMs
        val lastPrefixEpoch = samples[validIndices[startValidPos + prefixLen - 1]].epochMs
        val nextEpoch = samples[validIndices[startValidPos + prefixLen]].epochMs
        val validEpochsAndSpan = firstEpoch != null &&
            lastPrefixEpoch != null &&
            nextEpoch != null &&
            abs(lastPrefixEpoch - firstEpoch) <= MAX_COLD_START_PREFIX_SPAN_MS
        return if (!validEpochsAndSpan) {
            false
        } else {
            val gapMs = abs(nextEpoch - lastPrefixEpoch)
            val remainingCount = validIndices.size - (startValidPos + prefixLen)
            val isHoursColdStart = gapMs >= COLD_START_GAP_THRESHOLD_MS &&
                remainingCount >= MIN_SAMPLES_FOR_DELTA &&
                remainingCount > prefixLen
            val isMultiDayColdStart = gapMs >= EXTREME_COLD_START_GAP_MS && remainingCount >= prefixLen
            isHoursColdStart || isMultiDayColdStart
        }
    }

    private fun computeLapStats(
        lapSamples: List<TimestampSample>,
        maxActiveGapMs: Long
    ): Pair<SanitizedLapStats, Long> {
        val bounds = extractTimelineBounds(lapSamples)
        val activeMs = accumulateMonotonicActiveMs(lapSamples, maxActiveGapMs)
        val totalSec = resolveDurationSeconds(
            firstTime = bounds.firstTime,
            lastTime = bounds.lastTime,
            firstEpochMs = bounds.firstEpochMs,
            maxMonotonicEpochMs = bounds.maxMonotonicEpochMs
        )
        return SanitizedLapStats(
            startTime = bounds.firstTime,
            totalTimeSeconds = totalSec,
            activeTimeSeconds = activeMs / MS_PER_SECOND,
            retainedSampleCount = lapSamples.size
        ) to activeMs
    }

    private fun accumulateMonotonicActiveMs(
        samples: List<TimestampSample>,
        maxActiveGapMs: Long
    ): Long {
        var prevEpochMs: Long? = null
        var activeMs = 0L
        for (sample in samples) {
            val ep = sample.epochMs ?: continue
            val prev = prevEpochMs
            if (prev == null) {
                prevEpochMs = ep
            } else if (ep >= prev) {
                val dtMs = ep - prev
                if (dtMs in 1L..maxActiveGapMs) {
                    activeMs += dtMs
                }
                prevEpochMs = ep
            }
        }
        return activeMs
    }
}
