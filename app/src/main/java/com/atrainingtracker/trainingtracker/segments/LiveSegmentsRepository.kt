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

package com.atrainingtracker.trainingtracker.segments

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.banalservice.sensor.formater.TimeFormatter
import com.atrainingtracker.trainingtracker.geo.PolylineGate
import com.atrainingtracker.trainingtracker.geo.PolylineProgressTracker
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.sign

enum class LiveSegmentStatus(val resId: Int) {
    FAR_FAR_AWAY(R.string.segment_status_far_far_away),
    APPROACHING(R.string.segment_status_approaching),
    ON_SEGMENT(R.string.segment_status_on_segment),
    ON_SEGMENT_CLOSE_TO_FINISH(R.string.segment_status_near_finish),
    FINISHED(R.string.segment_status_finished)
}

@Suppress("ConstructorParameterNaming")
data class LiveSegmentData(
    val segmentStatus: LiveSegmentStatus,
    val timeOnSegment: String = "--:--",
    val timeOnSegment_raw: Long = 0L,
    val distanceToStart: String = "--",
    val distanceToStart_raw: Double = Double.MAX_VALUE,
    val distanceOnSegment: String = "--",
    val distanceOnSegment_raw: Double = 0.0,
    val remainingDistance: String = "--",
    val remainingDistance_raw: Double = Double.MAX_VALUE,
    val segmentOffset: String = "--",
    val segmentOffset_raw: Double = 0.0,
    val distancePastFinish: String = "--",
    val distancePastFinish_raw: Double = 0.0,
    val prDeltaSeconds: Long? = null,
    val prDeltaFormatted: String? = null
)

@Suppress("ConstructorParameterNaming")
data class LiveSegmentMath(
    val start: LatLng,
    val start_a: LatLng,
    val start_b: LatLng,
    val segmentStartBearing: Double,
    val start_cross_n: Double,
    val start_cross_loc: Double = 0.0,
    val end: LatLng,
    val end_a: LatLng,
    val end_b: LatLng,
    val end_cross_p: Double,
    val end_cross_loc: Double = 0.0,
    @Suppress("ConstructorParameterNaming")
    val startTime_ms: Long? = null,
    val startDistance: Double = 0.0,
    val startGate: PolylineGate? = null,
    val endGate: PolylineGate? = null,
    val lastSegmentIndex: Int? = null,
    val segmentEndBearing: Double? = null
)

data class LiveSegment(val staticData: SegmentWithPath, val liveData: LiveSegmentData, val math: LiveSegmentMath)

private data class GateSample(
    val startGate: PolylineGate, val endGate: PolylineGate, val startCrossLoc: Double,
    val distanceToStart: Double, val endCrossLoc: Double, val distanceToEnd: Double
)

private data class TransitionOutcome(
    val status: LiveSegmentStatus, val startTimeMs: Long?, val startDistance: Double, val lastSegmentIndex: Int?
)

class LiveSegmentsRepository internal constructor(
    context: Context,
    val segmentsRepository: SegmentsRepository = SegmentsRepository.getInstance(context),
    val banalRepository: BANALServiceRepository = BANALServiceRepository.getInstance(context),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val monotonicClockMs: () -> Long = DEFAULT_MONOTONIC_CLOCK_MS
) {
    private val tf = TimeFormatter()
    private val df = DistanceFormatter()

    private val _liveSegments = MutableStateFlow<List<LiveSegment>>(emptyList())
    val liveSegments = _liveSegments.asStateFlow()

    init {
        scope.launch {
            segmentsRepository.allSegmentsWithPath.collect { reconcileSegments(it) }
        }
        scope.launch {
            banalRepository.currentLocation.collect { location ->
                if (location != null) {
                    val currentDistance = banalRepository.currentDistance.value ?: 0.0
                    val currentBearing = banalRepository.currentBearing.value
                    updateLiveSegments(location, currentBearing, currentDistance)
                }
            }
        }
    }

    @VisibleForTesting
    internal fun updateLiveSegmentsForTesting(transform: (List<LiveSegment>) -> List<LiveSegment>) {
        _liveSegments.update(transform)
    }

    /** Reconciles updated static segments without resetting active tracking state (`REQ-TRK-106.1`). */
    internal fun reconcileSegments(newStaticData: List<SegmentWithPath>) {
        _liveSegments.update { currentLiveList ->
            val currentLive = currentLiveList.associateBy { it.staticData.summary.stravaId }
            val reconciled = newStaticData.mapNotNull { seg ->
                reconcileSegment(currentLive[seg.summary.stravaId], seg)
            }
            if (isReferentiallyIdentical(currentLiveList, reconciled)) currentLiveList else reconciled
        }
    }

    private fun reconcileSegment(existing: LiveSegment?, segmentWithPath: SegmentWithPath): LiveSegment? = when {
        existing == null -> calculateInitialLiveSegmentState(segmentWithPath)
        existing.staticData == segmentWithPath -> existing
        existing.liveData.segmentStatus == LiveSegmentStatus.FAR_FAR_AWAY ->
            if (existing.staticData.path != segmentWithPath.path) {
                calculateInitialLiveSegmentState(segmentWithPath)
            } else {
                existing.copy(staticData = segmentWithPath)
            }
        else -> reconcileActiveSegment(existing, segmentWithPath)
    }

    private fun reconcileActiveSegment(existing: LiveSegment, segmentWithPath: SegmentWithPath): LiveSegment {
        val pathChanged = existing.staticData.path != segmentWithPath.path
        val (refreshedStatic, refreshedMath) = when {
            !pathChanged -> segmentWithPath to existing.math
            isValidSegmentPath(segmentWithPath.path) -> segmentWithPath to existing.math.copy(lastSegmentIndex = null)
            else -> existing.staticData.copy(summary = segmentWithPath.summary) to existing.math
        }
        val refreshedLiveData = if (
            existing.liveData.segmentStatus == LiveSegmentStatus.FINISHED &&
            segmentWithPath.summary.prTime_raw != existing.staticData.summary.prTime_raw
        ) {
            val (prDeltaSec, prDeltaFmt) =
                computePrDelta(existing.liveData.timeOnSegment_raw, segmentWithPath.summary.prTime_raw)
            existing.liveData.copy(prDeltaSeconds = prDeltaSec, prDeltaFormatted = prDeltaFmt)
        } else {
            existing.liveData
        }
        return existing.copy(staticData = refreshedStatic, liveData = refreshedLiveData, math = refreshedMath)
    }

    /** Calculates directional start/finish virtual gates and initial `FAR_FAR_AWAY` state (`REQ-GEO-001`). */
    internal fun calculateInitialLiveSegmentState(segmentWithPath: SegmentWithPath): LiveSegment? {
        val path = segmentWithPath.path
        if (!isValidSegmentPath(path)) return null

        val startGate = PolylineProgressTracker.createGate(
            path, isStartGate = true, SEGMENT_DISTANCE_THRESHOLD.toDouble(), GATE_SAMPLE_OFFSET
        )
        val endGate = PolylineProgressTracker.createGate(
            path, isStartGate = false, SEGMENT_END_DISTANCE_THRESHOLD.toDouble(), GATE_SAMPLE_OFFSET
        )
        val valid = startGate != null && endGate != null &&
            startGate.bearing.isFinite() && endGate.bearing.isFinite() &&
            startGate.referenceCrossProduct != 0.0 && endGate.referenceCrossProduct != 0.0
        return if (!valid) {
            null
        } else {
            LiveSegment(
                staticData = segmentWithPath,
                liveData = LiveSegmentData(segmentStatus = LiveSegmentStatus.FAR_FAR_AWAY),
                math = LiveSegmentMath(
                    start = path.first().latLng, start_a = startGate.gateStart, start_b = startGate.gateEnd,
                    segmentStartBearing = startGate.bearing, start_cross_n = startGate.referenceCrossProduct,
                    end = path.last().latLng, end_a = endGate.gateStart, end_b = endGate.gateEnd,
                    end_cross_p = endGate.referenceCrossProduct, startGate = startGate, endGate = endGate,
                    segmentEndBearing = endGate.bearing
                )
            )
        }
    }

    /** Updates live segments on valid GPS fixes with zero allocations when all remain unchanged (`REQ-TRK-106.5`). */
    internal fun updateLiveSegments(currentLocation: LatLng, currentBearing: Double?, currentDistance: Double) {
        if (!GeoUtils.isValidGpsCoordinate(currentLocation.latitude, currentLocation.longitude)) return
        _liveSegments.update { currentList ->
            if (currentList.isEmpty()) return@update currentList
            var updatedList: ArrayList<LiveSegment>? = null
            for (i in currentList.indices) {
                val liveSegment = currentList[i]
                val updated = processLiveSegmentUpdate(liveSegment, currentLocation, currentBearing, currentDistance)
                if (updated !== liveSegment) {
                    if (updatedList == null) {
                        updatedList = ArrayList(currentList.size)
                        for (j in 0 until i) updatedList.add(currentList[j])
                    }
                    updatedList.add(updated)
                } else {
                    updatedList?.add(liveSegment)
                }
            }
            updatedList ?: currentList
        }
    }

    /** Pure functional state transition for one [LiveSegment]; returns `liveSegment` (`===`) on no-op. */
    internal fun processLiveSegmentUpdate(
        liveSegment: LiveSegment, currentLocation: LatLng, currentBearing: Double?, currentDistance: Double
    ): LiveSegment {
        if (!GeoUtils.isValidGpsCoordinate(currentLocation.latitude, currentLocation.longitude)) return liveSegment
        return if (liveSegment.liveData.segmentStatus == LiveSegmentStatus.FAR_FAR_AWAY) {
            processFarFarAwayUpdate(liveSegment, currentLocation, currentBearing)
        } else {
            processActiveSegmentUpdate(liveSegment, currentLocation, currentDistance.takeIf { it.isFinite() })
        }
    }

    private fun processFarFarAwayUpdate(
        liveSegment: LiveSegment, currentLocation: LatLng, currentBearing: Double?
    ): LiveSegment {
        val startGate = resolveStartGate(liveSegment)
        val distanceToStart = PolylineProgressTracker.distanceToGate(currentLocation, startGate)
        val headingAligned = distanceToStart.isFinite() &&
            distanceToStart <= SEGMENT_START_DISTANCE_THRESHOLD &&
            currentBearing != null && currentBearing.isFinite() &&
            PolylineProgressTracker.isHeadingAligned(currentBearing, startGate.bearing, HEADING_TOLERANCE_DEGREES)

        if (headingAligned) {
            val startCrossLoc =
                PolylineProgressTracker.crossProduct(startGate.gateStart, startGate.gateEnd, currentLocation)
            if (startCrossLoc != 0.0 && startCrossLoc.sign != startGate.referenceCrossProduct.sign) {
                if (DEBUG) Log.i(TAG, "  Segment is close to start: ${liveSegment.staticData.summary.name}")
                return buildApproachingResult(
                    liveSegment, resetMathForFarFarAway(liveSegment.math).copy(start_cross_loc = startCrossLoc),
                    distanceToStart
                )
            }
        }
        return if (liveSegment.math.lastSegmentIndex == null && liveSegment.math.startTime_ms == null) {
            liveSegment
        } else {
            liveSegment.copy(math = resetMathForFarFarAway(liveSegment.math))
        }
    }

    private fun processActiveSegmentUpdate(
        liveSegment: LiveSegment, currentLocation: LatLng, safeDistance: Double?
    ): LiveSegment {
        val startGate = resolveStartGate(liveSegment)
        val endGate = resolveEndGate(liveSegment)
        val sample = GateSample(
            startGate = startGate,
            endGate = endGate,
            startCrossLoc =
                PolylineProgressTracker.crossProduct(startGate.gateStart, startGate.gateEnd, currentLocation),
            distanceToStart = PolylineProgressTracker.distanceToGate(currentLocation, startGate),
            endCrossLoc = PolylineProgressTracker.crossProduct(endGate.gateStart, endGate.gateEnd, currentLocation),
            distanceToEnd = PolylineProgressTracker.distanceToGate(currentLocation, endGate)
        )
        val outcome = evaluateActiveTransition(liveSegment, sample, safeDistance)
        val prevMath = liveSegment.math
        val updatedMath = prevMath.copy(
            start_cross_loc = if (sample.startCrossLoc != 0.0) sample.startCrossLoc else prevMath.start_cross_loc,
            end_cross_loc = if (sample.endCrossLoc != 0.0) sample.endCrossLoc else prevMath.end_cross_loc,
            startTime_ms = outcome.startTimeMs,
            startDistance = outcome.startDistance,
            lastSegmentIndex = outcome.lastSegmentIndex
        )
        return when (outcome.status) {
            LiveSegmentStatus.APPROACHING -> buildApproachingResult(liveSegment, updatedMath, sample.distanceToStart)
            LiveSegmentStatus.ON_SEGMENT, LiveSegmentStatus.ON_SEGMENT_CLOSE_TO_FINISH -> buildOnSegmentResult(
                liveSegment, outcome.status, updatedMath, currentLocation, safeDistance, sample.distanceToEnd
            )
            LiveSegmentStatus.FINISHED ->
                buildFinishedResult(liveSegment, updatedMath, currentLocation, safeDistance, sample.distanceToEnd)
            LiveSegmentStatus.FAR_FAR_AWAY -> liveSegment.copy(
                math = resetMathForFarFarAway(updatedMath),
                liveData = LiveSegmentData(segmentStatus = LiveSegmentStatus.FAR_FAR_AWAY)
            )
        }
    }

    private fun evaluateActiveTransition(
        liveSegment: LiveSegment, sample: GateSample, safeDistance: Double?
    ): TransitionOutcome {
        val currentStatus = liveSegment.liveData.segmentStatus
        val math = liveSegment.math
        val name = liveSegment.staticData.summary.name
        val unchanged = TransitionOutcome(currentStatus, math.startTime_ms, math.startDistance, math.lastSegmentIndex)
        return when (currentStatus) {
            LiveSegmentStatus.APPROACHING -> evaluateApproachingTransition(name, math, sample, safeDistance, unchanged)
            LiveSegmentStatus.ON_SEGMENT -> {
                val closeToFinish = sample.distanceToEnd <= SEGMENT_END_DISTANCE_THRESHOLD &&
                    sample.endCrossLoc != 0.0 &&
                    sample.endCrossLoc.sign == sample.endGate.referenceCrossProduct.sign
                if (closeToFinish) {
                    if (DEBUG) Log.i(TAG, "  We are close to the finish line: $name")
                    unchanged.copy(status = LiveSegmentStatus.ON_SEGMENT_CLOSE_TO_FINISH)
                } else {
                    unchanged
                }
            }
            LiveSegmentStatus.ON_SEGMENT_CLOSE_TO_FINISH -> {
                val crossedEnd = PolylineProgressTracker.checkGateCrossing(
                    sample.endGate, math.end_cross_loc, sample.endCrossLoc, sample.distanceToEnd, isStartGate = false
                )
                if (crossedEnd) {
                    if (DEBUG) Log.i(TAG, "  We crossed the finish line: $name")
                    unchanged.copy(status = LiveSegmentStatus.FINISHED)
                } else {
                    unchanged
                }
            }
            LiveSegmentStatus.FINISHED -> if (sample.distanceToEnd > SEGMENT_POST_END_DISTANCE_THRESHOLD) {
                if (DEBUG) Log.i(TAG, "  We are far enough away from the finish line: $name")
                unchanged.copy(status = LiveSegmentStatus.FAR_FAR_AWAY)
            } else {
                unchanged
            }
            LiveSegmentStatus.FAR_FAR_AWAY -> unchanged
        }
    }

    private fun evaluateApproachingTransition(
        name: String, math: LiveSegmentMath, sample: GateSample, safeDistance: Double?, unchanged: TransitionOutcome
    ): TransitionOutcome {
        val crossedStart = PolylineProgressTracker.checkGateCrossing(
            sample.startGate, math.start_cross_loc, sample.startCrossLoc, sample.distanceToStart, isStartGate = true
        )
        val crossedStartPlanePastGate = math.start_cross_loc != 0.0 &&
            sample.startCrossLoc != 0.0 &&
            sample.startCrossLoc.sign == sample.startGate.referenceCrossProduct.sign
        return if (crossedStart && sample.distanceToStart <= SEGMENT_DISTANCE_THRESHOLD) {
            if (DEBUG) Log.i(TAG, "  We crossed the start line of : $name")
            TransitionOutcome(LiveSegmentStatus.ON_SEGMENT, monotonicClockMs(), safeDistance ?: 0.0, 0)
        } else if (sample.distanceToStart > SEGMENT_START_DISTANCE_THRESHOLD || crossedStartPlanePastGate) {
            if (DEBUG) Log.i(TAG, "  Moved away from start line: $name")
            TransitionOutcome(LiveSegmentStatus.FAR_FAR_AWAY, null, 0.0, null)
        } else {
            unchanged
        }
    }

    private fun buildApproachingResult(
        liveSegment: LiveSegment, updatedMath: LiveSegmentMath, distanceToStart: Double
    ): LiveSegment {
        val remainingDistance = liveSegment.staticData.summary.distance_raw + distanceToStart
        return liveSegment.copy(
            math = updatedMath,
            liveData = LiveSegmentData(
                segmentStatus = LiveSegmentStatus.APPROACHING,
                distanceToStart = df.format_with_units(distanceToStart), distanceToStart_raw = distanceToStart,
                remainingDistance = df.format_with_units(remainingDistance), remainingDistance_raw = remainingDistance
            )
        )
    }

    private fun buildOnSegmentResult(
        liveSegment: LiveSegment, newSegmentStatus: LiveSegmentStatus, updatedMath: LiveSegmentMath,
        currentLocation: LatLng, safeDistance: Double?, distanceToEnd: Double
    ): LiveSegment {
        val timeOnSegment = elapsedSeconds(updatedMath.startTime_ms)
        val projection = PolylineProgressTracker.projectLocation(
            liveSegment.staticData.path, currentLocation, lastSegmentIndex = updatedMath.lastSegmentIndex
        )
        val distanceOnSegment = projection?.alongTrackDistance ?: fallbackDistanceOnSegment(
            safeDistance, updatedMath.startDistance, liveSegment.liveData.distanceOnSegment_raw
        )
        val distanceToSegment = projection?.crossTrackDistanceMeters ?: 0.0
        val remainingDistance = PolylineProgressTracker.calculateBlendedRemainingDistance(
            liveSegment.staticData.summary.distance_raw, distanceOnSegment,
            distanceToEnd, SEGMENT_END_DISTANCE_THRESHOLD.toDouble()
        )
        return if (distanceToSegment > SEGMENT_DISTANCE_THRESHOLD) {
            val name = liveSegment.staticData.summary.name
            if (DEBUG) Log.i(TAG, "  Off-segment deviation (${distanceToSegment}m): $name")
            liveSegment.copy(
                math = resetMathForFarFarAway(updatedMath),
                liveData = LiveSegmentData(segmentStatus = LiveSegmentStatus.FAR_FAR_AWAY)
            )
        } else {
            liveSegment.copy(
                math = updatedMath.copy(lastSegmentIndex = projection?.segmentIndex ?: updatedMath.lastSegmentIndex),
                liveData = LiveSegmentData(
                    segmentStatus = newSegmentStatus,
                    timeOnSegment = tf.format_with_units(timeOnSegment), timeOnSegment_raw = timeOnSegment,
                    distanceOnSegment = df.format_with_units(distanceOnSegment),
                    distanceOnSegment_raw = distanceOnSegment,
                    remainingDistance = df.format_with_units(remainingDistance),
                    remainingDistance_raw = remainingDistance,
                    distanceToStart_raw = 0.0,
                    segmentOffset = df.format_with_units(distanceToSegment), segmentOffset_raw = distanceToSegment
                )
            )
        }
    }

    private fun buildFinishedResult(
        liveSegment: LiveSegment, updatedMath: LiveSegmentMath,
        currentLocation: LatLng, safeDistance: Double?, distanceToEnd: Double
    ): LiveSegment {
        if (liveSegment.liveData.segmentStatus == LiveSegmentStatus.FINISHED) {
            return liveSegment.copy(
                math = updatedMath,
                liveData = liveSegment.liveData.copy(
                    distancePastFinish = df.format_with_units(distanceToEnd), distancePastFinish_raw = distanceToEnd
                )
            )
        }
        val timeOnSegment = elapsedSeconds(updatedMath.startTime_ms)
        val projection = PolylineProgressTracker.projectLocation(
            liveSegment.staticData.path, currentLocation, lastSegmentIndex = updatedMath.lastSegmentIndex
        )
        val distanceOnSegment = projection?.alongTrackDistance ?: fallbackDistanceOnSegment(
            safeDistance, updatedMath.startDistance, liveSegment.liveData.distanceOnSegment_raw
        )
        val (prDeltaSec, prDeltaFmt) = computePrDelta(timeOnSegment, liveSegment.staticData.summary.prTime_raw)
        return liveSegment.copy(
            math = updatedMath.copy(lastSegmentIndex = null),
            liveData = LiveSegmentData(
                segmentStatus = LiveSegmentStatus.FINISHED,
                timeOnSegment = tf.format_with_units(timeOnSegment), timeOnSegment_raw = timeOnSegment,
                distanceOnSegment = df.format_with_units(distanceOnSegment), distanceOnSegment_raw = distanceOnSegment,
                remainingDistance = df.format_with_units(0), remainingDistance_raw = 0.0, distanceToStart_raw = 0.0,
                segmentOffset = "--", segmentOffset_raw = 0.0,
                distancePastFinish = df.format_with_units(distanceToEnd), distancePastFinish_raw = distanceToEnd,
                prDeltaSeconds = prDeltaSec, prDeltaFormatted = prDeltaFmt
            )
        )
    }

    private fun resolveStartGate(liveSegment: LiveSegment): PolylineGate =
        liveSegment.math.startGate ?: PolylineGate(
            liveSegment.math.start_a, liveSegment.math.start_b, liveSegment.math.start,
            liveSegment.math.start_cross_n, SEGMENT_DISTANCE_THRESHOLD.toDouble(), liveSegment.math.segmentStartBearing
        )

    @VisibleForTesting
    internal fun resolveEndGate(liveSegment: LiveSegment): PolylineGate =
        liveSegment.math.endGate ?: PolylineGate(
            liveSegment.math.end_a, liveSegment.math.end_b, liveSegment.math.end,
            liveSegment.math.end_cross_p, SEGMENT_END_DISTANCE_THRESHOLD.toDouble(),
            resolveFallbackFinishBearing(liveSegment)
        )

    private fun resolveFallbackFinishBearing(liveSegment: LiveSegment): Double {
        val path = liveSegment.staticData.path
        return liveSegment.math.segmentEndBearing?.takeIf { it.isFinite() }
            ?: PolylineProgressTracker.createGate(
                path, isStartGate = false, SEGMENT_END_DISTANCE_THRESHOLD.toDouble(), GATE_SAMPLE_OFFSET
            )?.takeIf { it.referenceCrossProduct != 0.0 && it.bearing.isFinite() }?.bearing
            ?: computeTrailingDistinctPathBearing(path)
            ?: computePerpendicularGateBearing(liveSegment.math.end_a, liveSegment.math.end_b)
            ?: 0.0
    }

    private fun computePerpendicularGateBearing(endA: LatLng, endB: LatLng): Double? {
        val usable = endA != endB &&
            endA.latitude.isFinite() && endA.longitude.isFinite() &&
            endB.latitude.isFinite() && endB.longitude.isFinite()
        return if (usable) {
            (GeoUtils.calculateInitialBearing(endA.latitude, endA.longitude, endB.latitude, endB.longitude) +
                RIGHT_ANGLE_DEGREES) % FULL_CIRCLE_DEGREES
        } else {
            null
        }
    }

    private fun computeTrailingDistinctPathBearing(path: List<PathPoint>): Double? {
        var lastValid: LatLng? = null
        var bearing: Double? = null
        for (i in path.lastIndex downTo 0) {
            val point = path[i].latLng
            if (GeoUtils.isValidGpsCoordinate(point.latitude, point.longitude)) {
                if (lastValid == null) {
                    lastValid = point
                } else if (point != lastValid) {
                    bearing = GeoUtils.calculateInitialBearing(
                        point.latitude, point.longitude, lastValid.latitude, lastValid.longitude
                    ).takeIf { it.isFinite() }
                    break
                }
            }
        }
        return bearing
    }

    private fun computePrDelta(timeOnSegmentSec: Long, prTimeRaw: Int): Pair<Long?, String?> =
        if (prTimeRaw > 0) {
            val delta = timeOnSegmentSec - prTimeRaw.toLong()
            Pair(delta, tf.formatSignedDelta(delta))
        } else {
            Pair(null, null)
        }

    private fun elapsedSeconds(startTimeMs: Long?): Long =
        startTimeMs?.let { (monotonicClockMs() - it).coerceAtLeast(0L) / MILLIS_PER_SECOND } ?: 0L

    private fun fallbackDistanceOnSegment(
        safeDistance: Double?, startDistance: Double, previousDistanceOnSegment: Double
    ): Double = if (safeDistance != null && startDistance.isFinite()) {
        (safeDistance - startDistance).coerceAtLeast(0.0)
    } else {
        previousDistanceOnSegment
    }

    private fun resetMathForFarFarAway(math: LiveSegmentMath): LiveSegmentMath = math.copy(
        start_cross_loc = 0.0, end_cross_loc = 0.0, startTime_ms = null, startDistance = 0.0, lastSegmentIndex = null
    )

    private fun isValidSegmentPath(path: List<PathPoint>): Boolean {
        if (path.size < MIN_PATH_POINTS) return false
        val start = path.first().latLng
        val end = path.last().latLng
        return GeoUtils.isValidGpsCoordinate(start.latitude, start.longitude) &&
            GeoUtils.isValidGpsCoordinate(end.latitude, end.longitude)
    }

    private fun isReferentiallyIdentical(first: List<LiveSegment>, second: List<LiveSegment>): Boolean =
        first.size == second.size && first.indices.all { first[it] === second[it] }

    fun cancelScope() {
        scope.cancel()
    }

    companion object {
        val DEBUG = com.atrainingtracker.BuildConfig.DEBUG
        const val TAG = "LiveSegmentsRepository"

        const val SEGMENT_DISTANCE_THRESHOLD = 50 // m
        const val SEGMENT_START_DISTANCE_THRESHOLD = 250 // m
        const val SEGMENT_END_DISTANCE_THRESHOLD = 500 // m
        const val SEGMENT_POST_END_DISTANCE_THRESHOLD = 250 // m

        private const val MIN_PATH_POINTS = 6
        private const val GATE_SAMPLE_OFFSET = 5
        private const val HEADING_TOLERANCE_DEGREES = 45.0
        private const val RIGHT_ANGLE_DEGREES = 90.0
        private const val FULL_CIRCLE_DEGREES = 360.0
        private const val MILLIS_PER_SECOND = 1000L
        private const val NANOS_PER_MILLI = 1_000_000L

        /** Canonical monotonic clock using [SystemClock.elapsedRealtime] with plain-JVM fallback. */
        internal val DEFAULT_MONOTONIC_CLOCK_MS: () -> Long = {
            try {
                SystemClock.elapsedRealtime()
            } catch (_: RuntimeException) {
                System.nanoTime() / NANOS_PER_MILLI
            }
        }

        @Volatile
        private var instance: LiveSegmentsRepository? = null

        fun getInstance(context: Context): LiveSegmentsRepository =
            instance ?: synchronized(this) {
                instance ?: LiveSegmentsRepository(context.applicationContext).also { instance = it }
            }

        fun resetForTesting(newInstance: LiveSegmentsRepository? = null) {
            instance?.cancelScope()
            instance = newInstance
        }
    }
}

