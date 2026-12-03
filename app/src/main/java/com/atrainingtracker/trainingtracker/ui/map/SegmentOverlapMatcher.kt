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

import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.geo.GeoMath
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.google.android.gms.maps.model.LatLng
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-JVM spatial-overlap matcher that determines which [MapSegment] polylines coincide with
 * displayed underlying path layers (Planned Routes, Climbs, Tracked Workouts, or Live Tracks)
 * so segments render dashed strictly when overlapping another visible path (`REQ-UI-319`, `ATT-10019`).
 *
 * Uses O(1) padded bounding-box pre-filtering, per-edge AABB rejection, and contiguous corridor-span
 * verification to reject perpendicular crossings while detecting forward, reverse, and partial overlaps
 * off the Main thread.
 */
object SegmentOverlapMatcher {

    /** Maximum cross-track distance in meters for a segment to visually coincide with a path. */
    const val DEFAULT_CORRIDOR_TOLERANCE_METERS = 30.0

    /**
     * Minimum contiguous overlapped span in meters required to classify two paths as coinciding
     * rather than merely crossing perpendicularly (strictly exceeds `2 * 30m = 60m` crossing chord).
     */
    const val DEFAULT_MIN_OVERLAP_SPAN_METERS = 75.0

    private const val METERS_PER_DEGREE_LAT = 111_000.0
    private const val MIN_COS_LAT = 0.01
    private const val MIDPOINT_DIVISOR = 2.0
    private const val PROBE_STEP_METERS = 20.0
    private const val MAX_PROBES_PER_SEGMENT = 128
    private const val SHORT_SEGMENT_OVERLAP_RATIO = 0.75
    private const val MIN_POLYLINE_POINTS = 2

    internal data class SegmentProbe(
        val point: LatLng,
        val cumulativeDistMeters: Double
    )

    internal data class IndexedPolyline(
        val points: List<LatLng>,
        val paddedBounds: MapViewportBounds,
        val latPadDeg: Double,
        val lngPadDeg: Double
    )

    /**
     * Extracts the display polyline vertices of a [Climb], matching `MapContentScopeImpl.climbs`.
     */
    internal fun climbOverlayLatLngs(climb: Climb): List<LatLng> =
        if (climb.pathPoints.isNotEmpty()) {
            climb.pathPoints.map { it.latLng }
        } else {
            listOf(climb.startLatLng, climb.endLatLng)
        }

    /**
     * Returns the set of [MapSegment.stravaId]s from [segments] that spatially overlap at least one
     * polyline in [underlyingPolylines] within [toleranceMeters] over a contiguous span of at least
     * `min(minOverlapSpanMeters, segmentLength * 0.75)`.
     */
    fun findOverlappingSegmentIds(
        segments: List<MapSegment>,
        underlyingPolylines: List<List<LatLng>>,
        toleranceMeters: Double = DEFAULT_CORRIDOR_TOLERANCE_METERS,
        minOverlapSpanMeters: Double = DEFAULT_MIN_OVERLAP_SPAN_METERS
    ): Set<Long> {
        val targets = if (segments.isEmpty() || underlyingPolylines.isEmpty()) {
            emptyList()
        } else {
            underlyingPolylines.mapNotNull { buildIndexedPolyline(it, toleranceMeters) }
        }
        if (targets.isEmpty()) return emptySet()

        val overlapping = HashSet<Long>()
        for (segment in segments) {
            val segBounds = segment.resolveViewportBounds() ?: continue
            val candidateTargets = targets.filter { segBounds.intersects(it.paddedBounds) }
            if (candidateTargets.isNotEmpty() &&
                doesSegmentOverlapTargets(segment.latLngs, candidateTargets, toleranceMeters, minOverlapSpanMeters)
            ) {
                overlapping.add(segment.stravaId)
            }
        }
        return overlapping
    }

    /**
     * Returns [segments] with each segment's [MapSegment.isDashed] synchronized to membership in
     * [overlappingIds], preserving the exact input list reference when no flag changes.
     */
    fun applySegmentOverlapDashing(
        segments: List<MapSegment>,
        overlappingIds: Set<Long>
    ): List<MapSegment> {
        val unchanged = segments.isEmpty() || segments.none { it.isDashed != (it.stravaId in overlappingIds) }
        return if (unchanged) {
            segments
        } else {
            segments.map { segment ->
                val shouldDash = segment.stravaId in overlappingIds
                if (segment.isDashed == shouldDash) segment else segment.copy(isDashed = shouldDash)
            }
        }
    }

    internal fun buildIndexedPolyline(
        points: List<LatLng>,
        toleranceMeters: Double
    ): IndexedPolyline? {
        val validPoints = filterValidLatLngs(points)
        val rawBounds = if (validPoints.size >= MIN_POLYLINE_POINTS) {
            computeViewportBoundsFromPoints(validPoints)
        } else {
            null
        }
        return rawBounds?.let { bounds ->
            val (latPad, lngPad) = computeDegreePadding(bounds, toleranceMeters)
            IndexedPolyline(
                points = validPoints,
                paddedBounds = MapViewportBounds(
                    south = bounds.south - latPad,
                    west = bounds.west - lngPad,
                    north = bounds.north + latPad,
                    east = bounds.east + lngPad
                ),
                latPadDeg = latPad,
                lngPadDeg = lngPad
            )
        }
    }

    internal fun doesSegmentOverlapTargets(
        segmentPoints: List<LatLng>,
        targets: List<IndexedPolyline>,
        toleranceMeters: Double = DEFAULT_CORRIDOR_TOLERANCE_METERS,
        minOverlapSpanMeters: Double = DEFAULT_MIN_OVERLAP_SPAN_METERS
    ): Boolean {
        val probes = sampleSegmentProbes(segmentPoints)
        val totalLength = probes.lastOrNull()?.cumulativeDistMeters ?: 0.0
        if (probes.size < MIN_POLYLINE_POINTS || totalLength <= 0.0) return false

        val requiredSpan = requiredSpanForLength(totalLength, minOverlapSpanMeters)
        var contiguousStartDist: Double? = null
        var overlapped = false

        for (probe in probes) {
            if (isPointWithinAnyTarget(probe.point, targets, toleranceMeters)) {
                val startDist = contiguousStartDist ?: probe.cumulativeDistMeters.also { contiguousStartDist = it }
                if (probe.cumulativeDistMeters - startDist >= requiredSpan) {
                    overlapped = true
                    break
                }
            } else {
                contiguousStartDist = null
            }
        }
        return overlapped
    }

    internal fun sampleSegmentProbes(points: List<LatLng>): List<SegmentProbe> {
        val validPoints = filterValidLatLngs(points)
        val totalLen = if (validPoints.size >= MIN_POLYLINE_POINTS) computePolylineLengthMeters(validPoints) else 0.0
        if (totalLen <= 0.0) return emptyList()

        val stepMeters = max(PROBE_STEP_METERS, totalLen / MAX_PROBES_PER_SEGMENT.toDouble())
        val probes = ArrayList<SegmentProbe>(min(validPoints.size + 1, MAX_PROBES_PER_SEGMENT + MIN_POLYLINE_POINTS))
        probes.add(SegmentProbe(validPoints.first(), 0.0))

        var cumDist = 0.0
        var lastEmittedDist = 0.0
        for (i in 0 until validPoints.size - 1) {
            val a = validPoints[i]
            val b = validPoints[i + 1]
            val edgeLen = GeoUtils.haversineDistanceMeters(a.latitude, a.longitude, b.latitude, b.longitude)
            if (edgeLen <= 0.0) continue

            if (edgeLen > stepMeters) {
                lastEmittedDist = appendSubdividedProbes(probes, a, b, cumDist, edgeLen, stepMeters, lastEmittedDist)
            }
            cumDist += edgeLen
            if (cumDist - lastEmittedDist >= stepMeters || i == validPoints.size - MIN_POLYLINE_POINTS) {
                probes.add(SegmentProbe(b, cumDist))
                lastEmittedDist = cumDist
            }
        }
        return probes
    }

    private fun appendSubdividedProbes(
        probes: MutableList<SegmentProbe>,
        a: LatLng,
        b: LatLng,
        cumDist: Double,
        edgeLen: Double,
        stepMeters: Double,
        initialLastEmittedDist: Double
    ): Double {
        var lastEmitted = initialLastEmittedDist
        val subdivisions = ceil(edgeLen / stepMeters).toInt().coerceAtLeast(MIN_POLYLINE_POINTS)
        val minSubStep = stepMeters * SHORT_SEGMENT_OVERLAP_RATIO
        for (k in 1 until subdivisions) {
            val frac = k.toDouble() / subdivisions.toDouble()
            val subDist = cumDist + frac * edgeLen
            if (subDist - lastEmitted >= minSubStep) {
                val interp = LatLng(
                    a.latitude + frac * (b.latitude - a.latitude),
                    a.longitude + frac * (b.longitude - a.longitude)
                )
                probes.add(SegmentProbe(interp, subDist))
                lastEmitted = subDist
            }
        }
        return lastEmitted
    }

    internal fun isPointWithinPolyline(
        point: LatLng,
        target: IndexedPolyline,
        toleranceMeters: Double
    ): Boolean {
        if (!target.paddedBounds.contains(point)) return false
        val pts = target.points
        val latPad = target.latPadDeg
        val lngPad = target.lngPadDeg
        var matched = false
        for (i in 0 until pts.size - 1) {
            val p1 = pts[i]
            val p2 = pts[i + 1]
            if (isPointInPaddedEdgeBox(point, p1, p2, latPad, lngPad) &&
                GeoMath.distanceToSegmentMeters(point, p1, p2) <= toleranceMeters
            ) {
                matched = true
                break
            }
        }
        return matched
    }

    internal fun computePolylineLengthMeters(points: List<LatLng>): Double {
        var total = 0.0
        for (i in 0 until points.size - 1) {
            val a = points[i]
            val b = points[i + 1]
            val segLen = GeoUtils.haversineDistanceMeters(a.latitude, a.longitude, b.latitude, b.longitude)
            if (segLen.isFinite() && segLen > 0.0) total += segLen
        }
        return total
    }

    internal fun requiredSpanForLength(
        segmentLengthMeters: Double,
        minOverlapSpanMeters: Double = DEFAULT_MIN_OVERLAP_SPAN_METERS
    ): Double = min(minOverlapSpanMeters, segmentLengthMeters * SHORT_SEGMENT_OVERLAP_RATIO)

    internal fun filterValidLatLngs(points: List<LatLng>): List<LatLng> {
        val allValid = points.all { isValidCoordinate(it) }
        return if (allValid) points else points.filter { isValidCoordinate(it) }
    }

    internal fun isValidCoordinate(pt: LatLng): Boolean =
        pt.latitude.isFinite() && pt.longitude.isFinite() && !isNullIslandCoordinate(pt.latitude, pt.longitude)

    private fun isPointWithinAnyTarget(
        point: LatLng,
        targets: List<IndexedPolyline>,
        toleranceMeters: Double
    ): Boolean = targets.any { isPointWithinPolyline(point, it, toleranceMeters) }

    private fun isPointInPaddedEdgeBox(
        point: LatLng,
        p1: LatLng,
        p2: LatLng,
        latPad: Double,
        lngPad: Double
    ): Boolean {
        val minLat = min(p1.latitude, p2.latitude) - latPad
        val maxLat = max(p1.latitude, p2.latitude) + latPad
        val minLng = min(p1.longitude, p2.longitude) - lngPad
        val maxLng = max(p1.longitude, p2.longitude) + lngPad
        return point.latitude in minLat..maxLat && point.longitude in minLng..maxLng
    }

    private fun computeDegreePadding(
        bounds: MapViewportBounds,
        toleranceMeters: Double
    ): Pair<Double, Double> {
        val latPad = toleranceMeters / METERS_PER_DEGREE_LAT
        val midLatRad = Math.toRadians((bounds.south + bounds.north) / MIDPOINT_DIVISOR)
        val cosLat = cos(midLatRad).coerceAtLeast(MIN_COS_LAT)
        val lngPad = toleranceMeters / (METERS_PER_DEGREE_LAT * cosLat)
        return latPad to lngPad
    }
}

/**
 * Memoizes resolved [MapSegment] lists by `(inputListIdentity, dashedIds)` so 1-Hz live tracking
 * emissions produce zero list allocations and zero Compose recomposition churn when the overlapped
 * segment set has not changed (`REQ-UI-319`, `ATT-10019`).
 */
internal class SegmentDashingCache {
    private var lastInput: List<MapSegment>? = null
    private var lastDashedIds: Set<Long> = emptySet()
    private var lastOutput: List<MapSegment> = emptyList()

    fun resolve(segments: List<MapSegment>, dashedIds: Set<Long>): List<MapSegment> {
        val cached = if (segments === lastInput && dashedIds == lastDashedIds) lastOutput else null
        return cached ?: SegmentOverlapMatcher.applySegmentOverlapDashing(segments, dashedIds).also { resolved ->
            lastInput = segments
            lastDashedIds = if (dashedIds.isEmpty()) emptySet() else dashedIds.toSet()
            lastOutput = resolved
        }
    }
}

/**
 * Stateful incremental live-track overlap tracker designed for 1-Hz GPS updates on
 * `MapFragmentWithTrackViewModel` and `TrackingMapStateFlowBuilder` (`REQ-UI-319`, `ATT-10019`).
 *
 * Inspects only newly appended tail points against remaining un-overlapped segments' O(1) padded
 * bounding boxes, resets automatically when the segment list changes or a new live track begins,
 * and returns a stable [Set] reference whenever no new overlap is discovered.
 */
internal class IncrementalLiveTrackSegmentOverlapTracker(
    private val toleranceMeters: Double = SegmentOverlapMatcher.DEFAULT_CORRIDOR_TOLERANCE_METERS,
    private val minOverlapSpanMeters: Double = SegmentOverlapMatcher.DEFAULT_MIN_OVERLAP_SPAN_METERS
) {
    private data class IndexedSegment(
        val stravaId: Long,
        val polyline: SegmentOverlapMatcher.IndexedPolyline,
        val requiredSpanMeters: Double
    )

    private var trackedSegmentsRef: List<MapSegment>? = null
    private var indexedSegments: List<IndexedSegment> = emptyList()
    private val overlappedIds = HashSet<Long>()
    private val contiguousEntryAnchors = HashMap<Long, LatLng>()
    private var processedTrackSize: Int = 0
    private var firstTrackPoint: LatLng? = null
    private var cachedResult: Set<Long> = emptySet()

    fun reset() {
        overlappedIds.clear()
        contiguousEntryAnchors.clear()
        processedTrackSize = 0
        firstTrackPoint = null
        cachedResult = emptySet()
    }

    fun updateAndGetOverlappingIds(
        segments: List<MapSegment>,
        currentTrack: List<LatLng>
    ): Set<Long> {
        if (segments.isEmpty() || currentTrack.size < MIN_TRACK_POINTS) {
            if (processedTrackSize > 0 || cachedResult.isNotEmpty()) reset()
            return emptySet()
        }

        ensureSegmentsIndexed(segments)
        if (hasTrackRestarted(currentTrack)) {
            reset()
        }

        if (processedTrackSize < currentTrack.size) {
            if (processNewTrackPoints(currentTrack)) {
                cachedResult = overlappedIds.toSet()
            }
            processedTrackSize = currentTrack.size
            firstTrackPoint = currentTrack.first()
        }
        return cachedResult
    }

    private fun hasTrackRestarted(currentTrack: List<LatLng>): Boolean =
        currentTrack.size < processedTrackSize ||
            (processedTrackSize > 0 && currentTrack.first() != firstTrackPoint)

    private fun processNewTrackPoints(currentTrack: List<LatLng>): Boolean {
        var changed = false
        for (i in processedTrackSize until currentTrack.size) {
            val pt = currentTrack[i]
            if (!SegmentOverlapMatcher.isValidCoordinate(pt)) continue
            val prev = if (i > 0) {
                currentTrack[i - 1].takeIf { SegmentOverlapMatcher.isValidCoordinate(it) }
            } else {
                null
            }
            if (processTrackPoint(prev, pt)) {
                changed = true
            }
        }
        return changed
    }

    private fun ensureSegmentsIndexed(segments: List<MapSegment>) {
        if (segments === trackedSegmentsRef) return
        trackedSegmentsRef = segments
        indexedSegments = segments.mapNotNull { seg ->
            val indexed = SegmentOverlapMatcher.buildIndexedPolyline(seg.latLngs, toleranceMeters)
            val totalLen = indexed?.let { SegmentOverlapMatcher.computePolylineLengthMeters(it.points) } ?: 0.0
            if (indexed == null || totalLen <= 0.0) {
                null
            } else {
                IndexedSegment(
                    stravaId = seg.stravaId,
                    polyline = indexed,
                    requiredSpanMeters = SegmentOverlapMatcher.requiredSpanForLength(totalLen, minOverlapSpanMeters)
                )
            }
        }
        reset()
    }

    private fun processTrackPoint(prev: LatLng?, pt: LatLng): Boolean {
        var newlyOverlapped = false
        val sparseEdgeTarget = prev?.let { previous ->
            val stepDist = GeoUtils.haversineDistanceMeters(
                previous.latitude,
                previous.longitude,
                pt.latitude,
                pt.longitude
            )
            if (stepDist > SPARSE_LIVE_TRACK_EDGE_METERS) {
                SegmentOverlapMatcher.buildIndexedPolyline(listOf(previous, pt), toleranceMeters)
            } else {
                null
            }
        }

        for (seg in indexedSegments) {
            if (seg.stravaId in overlappedIds) continue
            if (evaluateSegmentForPoint(seg, pt, sparseEdgeTarget)) {
                overlappedIds.add(seg.stravaId)
                contiguousEntryAnchors.remove(seg.stravaId)
                newlyOverlapped = true
            }
        }
        return newlyOverlapped
    }

    private fun evaluateSegmentForPoint(
        seg: IndexedSegment,
        pt: LatLng,
        sparseEdgeTarget: SegmentOverlapMatcher.IndexedPolyline?
    ): Boolean {
        val sparseMatch = sparseEdgeTarget != null &&
            seg.polyline.paddedBounds.intersects(sparseEdgeTarget.paddedBounds) &&
            SegmentOverlapMatcher.doesSegmentOverlapTargets(
                segmentPoints = seg.polyline.points,
                targets = listOf(sparseEdgeTarget),
                toleranceMeters = toleranceMeters,
                minOverlapSpanMeters = minOverlapSpanMeters
            )

        return when {
            sparseMatch -> true
            !seg.polyline.paddedBounds.contains(pt) -> {
                if (contiguousEntryAnchors.isNotEmpty()) {
                    contiguousEntryAnchors.remove(seg.stravaId)
                }
                false
            }
            SegmentOverlapMatcher.isPointWithinPolyline(pt, seg.polyline, toleranceMeters) -> {
                val anchor = contiguousEntryAnchors[seg.stravaId]
                if (anchor == null) {
                    contiguousEntryAnchors[seg.stravaId] = pt
                    false
                } else {
                    val span = GeoUtils.haversineDistanceMeters(
                        anchor.latitude,
                        anchor.longitude,
                        pt.latitude,
                        pt.longitude
                    )
                    span >= seg.requiredSpanMeters
                }
            }
            else -> {
                contiguousEntryAnchors.remove(seg.stravaId)
                false
            }
        }
    }

    companion object {
        private const val MIN_TRACK_POINTS = 2
        private const val SPARSE_LIVE_TRACK_EDGE_METERS = 60.0
    }
}
