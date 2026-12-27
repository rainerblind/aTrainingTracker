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

package com.atrainingtracker.trainingtracker.ui.map

import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.trainingtracker.settings.ProfileXAxisDomain
import com.atrainingtracker.trainingtracker.ui.aftermath.ActivityCarriageTimeline
import kotlin.math.abs

/**
 * Pure-JVM projection and active-mode lookup helpers for [ActivityCarriageSyncBar]
 * (`REQ-UI-2796` / `ATT-9172`).
 */
object ActivityCarriageBarMath {

    private const val DIRECT_TIMESTAMP_TOLERANCE_SEC = 5.0
    private const val MIDPOINT_FACTOR = 0.5

    /**
     * A single coalesced carriage segment projected into the active chart X-axis domain
     * (meters for [ProfileXAxisDomain.DISTANCE], seconds for [ProfileXAxisDomain.TIME]).
     */
    data class ProjectedCarriageSegment(
        val mode: PhoneCarriageMode,
        val startDomain: Double,
        val endDomain: Double,
        val durationSeconds: Long,
        val distanceMeters: Double
    )

    private fun sanitizeNonNegative(value: Double): Double =
        if (value.isFinite()) value.coerceAtLeast(0.0) else 0.0

    /**
     * Projects [timeline] segments into the active horizontal domain `[0.0 .. totalSpan]` so
     * transitions align pixel-for-pixel with [ElevationProfile] and [TelemetryMetricGraph].
     */
    fun projectSegmentsToDomain(
        timeline: ActivityCarriageTimeline,
        isTimeDomain: Boolean,
        totalSpan: Double
    ): List<ProjectedCarriageSegment> = if (timeline.segments.isEmpty()) {
        emptyList()
    } else {
        val safeTotalSpan = sanitizeNonNegative(totalSpan)
        if (isTimeDomain) {
            projectSegmentsToTimeDomain(timeline, safeTotalSpan)
        } else {
            projectSegmentsToDistanceDomain(timeline, safeTotalSpan)
        }
    }

    private fun projectSegmentsToTimeDomain(
        timeline: ActivityCarriageTimeline,
        safeTotalSpan: Double
    ): List<ProjectedCarriageSegment> {
        val timelineDuration = timeline.totalDurationSeconds.toDouble().coerceAtLeast(1.0)
        val useDirectTimestamps = safeTotalSpan <= 0.0 || (
            timeline.startSec == 0L &&
                abs(timeline.endSec.toDouble() - safeTotalSpan) <= DIRECT_TIMESTAMP_TOLERANCE_SEC
            )
        val scale = if (useDirectTimestamps) 1.0 else safeTotalSpan / timelineDuration
        val origin = if (useDirectTimestamps) 0.0 else timeline.startSec.toDouble()
        return timeline.segments.map { seg ->
            val start = sanitizeNonNegative((seg.startSec.toDouble() - origin) * scale)
            val rawEnd = (seg.endSec.toDouble() - origin) * scale
            val end = if (rawEnd.isFinite()) rawEnd.coerceAtLeast(start) else start
            ProjectedCarriageSegment(
                mode = seg.mode,
                startDomain = start,
                endDomain = end,
                durationSeconds = seg.durationSeconds,
                distanceMeters = sanitizeNonNegative(seg.distanceMeters)
            )
        }
    }

    private fun projectSegmentsToDistanceDomain(
        timeline: ActivityCarriageTimeline,
        safeTotalSpan: Double
    ): List<ProjectedCarriageSegment> {
        val timelineDist = sanitizeNonNegative(timeline.totalDistanceMeters)
        if (timelineDist <= 0.0) {
            return projectStationaryTimelineByDuration(timeline, safeTotalSpan)
        }
        val scale = if (safeTotalSpan > 0.0) safeTotalSpan / timelineDist else 1.0
        var cursorDist = 0.0
        return timeline.segments.map { seg ->
            val segDist = sanitizeNonNegative(seg.distanceMeters)
            val start = sanitizeNonNegative(cursorDist * scale)
            cursorDist += segDist
            val rawEnd = cursorDist * scale
            val end = if (rawEnd.isFinite()) rawEnd.coerceAtLeast(start) else start
            ProjectedCarriageSegment(
                mode = seg.mode,
                startDomain = start,
                endDomain = end,
                durationSeconds = seg.durationSeconds,
                distanceMeters = segDist
            )
        }
    }

    private fun projectStationaryTimelineByDuration(
        timeline: ActivityCarriageTimeline,
        safeTotalSpan: Double
    ): List<ProjectedCarriageSegment> {
        val effectiveSpan = safeTotalSpan.coerceAtLeast(1.0)
        val totalDur = timeline.totalDurationSeconds.toDouble().coerceAtLeast(1.0)
        var cursor = 0.0
        return timeline.segments.map { seg ->
            val durRatio = seg.durationSeconds.toDouble().coerceAtLeast(0.0) / totalDur
            val width = sanitizeNonNegative(durRatio * effectiveSpan)
            val start = cursor
            val end = cursor + width
            cursor = end
            ProjectedCarriageSegment(
                mode = seg.mode,
                startDomain = start,
                endDomain = end,
                durationSeconds = seg.durationSeconds,
                distanceMeters = sanitizeNonNegative(seg.distanceMeters)
            )
        }
    }

    /**
     * Resolves the active horizontal domain coordinate of the scrubbing cursor, mirroring
     * [TelemetryMetricGraph] across GPS and trackless workouts.
     */
    fun resolveCursorDomainPosition(
        pathPoints: List<PathPoint>,
        currentDistance: Double?,
        isTimeDomain: Boolean,
        isTrackless: Boolean
    ): Double? {
        if (currentDistance == null || !currentDistance.isFinite() || pathPoints.isEmpty()) return null
        return if (isTimeDomain && !isTrackless) {
            TelemetryMetricUtils.findNearestPoint(
                points = pathPoints,
                targetValue = currentDistance,
                isTimeDomain = false
            )?.timeSec?.toDouble()
        } else {
            currentDistance
        }
    }

    /**
     * Resolves the [PhoneCarriageMode] at [domainPosition] along [projected].
     */
    fun resolveModeAtDomainPosition(
        projected: List<ProjectedCarriageSegment>,
        domainPosition: Double?
    ): PhoneCarriageMode? {
        val pos = domainPosition?.takeIf { it.isFinite() }
        return if (projected.isEmpty() || pos == null) {
            null
        } else {
            when {
                pos <= projected.first().startDomain -> projected.first().mode
                pos >= projected.last().endDomain -> projected.last().mode
                else -> projected.firstOrNull { seg ->
                    seg.endDomain > seg.startDomain && pos >= seg.startDomain && pos <= seg.endDomain
                }?.mode ?: projected.minByOrNull { seg ->
                    abs((seg.startDomain + seg.endDomain) * MIDPOINT_FACTOR - pos)
                }?.mode
            }
        }
    }
}
