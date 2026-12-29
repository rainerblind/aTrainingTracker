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
import android.content.SharedPreferences
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.geo.PolylineProgressTracker
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.cos

/**
 * Targeted regression suite for `ATT-10249` (`G-08`..`G-10`, `REQ-TRK-106`, `TST-TRK-106`):
 * reconciliation metadata/PR refresh, null/non-finite bearing approach gating, injectable monotonic
 * timing & nullable sentinel, `APPROACHING` gate alignment & finish-bearing fallback, collinear
 * gate preservation, input sanitization, and zero-churn `FAR_FAR_AWAY` referential stability.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LiveSegmentsRepositoryHardeningTest {

    private lateinit var mockContext: Context
    private lateinit var mockSegmentsRepo: SegmentsRepository
    private lateinit var mockBanalRepo: BANALServiceRepository

    private val allSegmentsWithPathFlow = MutableStateFlow<List<SegmentWithPath>>(emptyList())
    private val currentLocationFlow = MutableStateFlow<LatLng?>(null)
    private val currentDistanceFlow = MutableStateFlow<Double?>(0.0)
    private val currentBearingFlow = MutableStateFlow<Double?>(null)

    private val testDispatcher = UnconfinedTestDispatcher()
    private val testScope = TestScope(testDispatcher)

    private var fakeClockMs: Long = 10_000L
    private lateinit var repository: LiveSegmentsRepository

    private fun buildNorthSegment(
        id: Long = 12345L,
        name: String = "North Climb",
        prTimeRaw: Int = 229,
        startLat: Double = 47.0
    ): SegmentWithPath = SegmentWithPath(
        summary = SegmentSummary(
            stravaId = id,
            name = name,
            bSportType = BSportType.BIKE,
            climbCategory_raw = 0,
            climbCategory = "NC",
            prTime_raw = prTimeRaw,
            prTime = if (prTimeRaw > 0) "3:49" else "",
            city = "Munich",
            distance = "1.0 km",
            distance_raw = 1000.0,
            averageGrade_raw = 5.0,
            averageGrade = "5%",
            maxGrade = "8%",
            elevationGain_raw = 50.0,
            elevationGain = "50 m",
            elevationMin = "500 m",
            elevationMax = "550 m",
            map_polyline = ""
        ),
        path = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(startLat, 10.0), altitude = 500.0),
            PathPoint(distance = 150.0, latLng = LatLng(startLat + 0.001, 10.0), altitude = 508.0),
            PathPoint(distance = 300.0, latLng = LatLng(startLat + 0.002, 10.0), altitude = 515.0),
            PathPoint(distance = 500.0, latLng = LatLng(startLat + 0.004, 10.0), altitude = 525.0),
            PathPoint(distance = 700.0, latLng = LatLng(startLat + 0.0055, 10.0), altitude = 535.0),
            PathPoint(distance = 850.0, latLng = LatLng(startLat + 0.007, 10.0), altitude = 542.0),
            PathPoint(distance = 1000.0, latLng = LatLng(startLat + 0.008, 10.0), altitude = 550.0)
        )
    )

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.v(any<String>(), any<String>()) } returns 0
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0

        val mockPrefs = mockk<SharedPreferences>(relaxed = true)
        every { mockPrefs.getString(any(), any()) } returns "METRIC"
        setStaticField(TrainingApplication::class.java, "cSharedPreferences", mockPrefs)

        mockContext = mockk(relaxed = true)
        mockSegmentsRepo = mockk(relaxed = true)
        mockBanalRepo = mockk(relaxed = true)

        every { mockSegmentsRepo.allSegmentsWithPath } returns allSegmentsWithPathFlow
        every { mockBanalRepo.currentLocation } returns currentLocationFlow
        every { mockBanalRepo.currentDistance } returns currentDistanceFlow
        every { mockBanalRepo.currentBearing } returns currentBearingFlow

        fakeClockMs = 10_000L
        repository = LiveSegmentsRepository(
            context = mockContext,
            segmentsRepository = mockSegmentsRepo,
            banalRepository = mockBanalRepo,
            scope = testScope,
            monotonicClockMs = { fakeClockMs }
        )
    }

    @After
    fun tearDown() {
        repository.cancelScope()
        unmockkStatic(Log::class)
        setStaticField(TrainingApplication::class.java, "cSharedPreferences", null)
    }

    private fun setStaticField(clazz: Class<*>, fieldName: String, value: Any?) {
        val field = clazz.getDeclaredField(fieldName)
        field.isAccessible = true
        field.set(null, value)
    }

    @Tst("TST-TRK-106.1")
    @Test
    fun testReconcileSegments_refreshesStaticDataAndPrWhilePreservingActiveState_tstTrk106_1() =
        runTest(testDispatcher) {
            val initial = buildNorthSegment(prTimeRaw = 229, name = "Old Name")
            allSegmentsWithPathFlow.value = listOf(initial)
            testScope.testScheduler.advanceUntilIdle()

            val listBeforeNoOp = repository.liveSegments.value
            repository.reconcileSegments(listOf(initial))
            assertSame("No-op reconcile must preserve list identity", listBeforeNoOp, repository.liveSegments.value)

            // 1. FAR_FAR_AWAY path change recomputes gates
            val shiftedPath = initial.path.map {
                it.copy(latLng = LatLng(it.latLng.latitude + 0.01, it.latLng.longitude))
            }
            val shiftedSegment = initial.copy(
                summary = initial.summary.copy(name = "Shifted Name", prTime_raw = 200),
                path = shiftedPath
            )
            repository.reconcileSegments(listOf(shiftedSegment))
            val afterShift = repository.liveSegments.value.first()
            assertEquals("Shifted Name", afterShift.staticData.summary.name)
            assertEquals(200, afterShift.staticData.summary.prTime_raw)
            assertEquals(47.01, afterShift.math.start.latitude, 1e-6)

            // Reset back to base segment and enter ON_SEGMENT
            repository.reconcileSegments(listOf(initial))
            repository.updateLiveSegments(LatLng(46.9995, 10.0), currentBearing = 0.0, currentDistance = 100.0)
            repository.updateLiveSegments(LatLng(47.0001, 10.0), currentBearing = 0.0, currentDistance = 150.0)
            repository.updateLiveSegments(LatLng(47.003, 10.0), currentBearing = 0.0, currentDistance = 400.0)
            val activeOnSegment = repository.liveSegments.value.first()
            assertEquals(LiveSegmentStatus.ON_SEGMENT, activeOnSegment.liveData.segmentStatus)
            assertEquals(2, activeOnSegment.math.lastSegmentIndex)

            // 2. Refresh metadata/PR while ON_SEGMENT -> preserves active tracking & updates PR
            val refreshedPr = initial.copy(
                summary = initial.summary.copy(name = "Updated Name", prTime_raw = 250, distance_raw = 1010.0)
            )
            repository.reconcileSegments(listOf(refreshedPr))
            val activeRefreshed = repository.liveSegments.value.first()
            assertEquals(LiveSegmentStatus.ON_SEGMENT, activeRefreshed.liveData.segmentStatus)
            assertEquals("Updated Name", activeRefreshed.staticData.summary.name)
            assertEquals(250, activeRefreshed.staticData.summary.prTime_raw)
            assertEquals(2, activeRefreshed.math.lastSegmentIndex)
            assertEquals(10_000L, activeRefreshed.math.startTime_ms)

            // 3. Active truncated/invalid path refresh keeps valid active path while updating summary
            val truncatedUpdate = refreshedPr.copy(
                summary = refreshedPr.summary.copy(name = "Truncated Path Summary"),
                path = refreshedPr.path.take(2)
            )
            repository.reconcileSegments(listOf(truncatedUpdate))
            val afterTruncated = repository.liveSegments.value.first()
            assertEquals("Truncated Path Summary", afterTruncated.staticData.summary.name)
            assertEquals(initial.path.size, afterTruncated.staticData.path.size)
            assertEquals(2, afterTruncated.math.lastSegmentIndex)

            // 4. Active valid path change resets lastSegmentIndex safely
            val slightlyModifiedValidPath = refreshedPr.path.mapIndexed { idx, pt ->
                if (idx == 3) pt.copy(altitude = 526.0) else pt
            }
            repository.reconcileSegments(listOf(refreshedPr.copy(path = slightlyModifiedValidPath)))
            assertNull(repository.liveSegments.value.first().math.lastSegmentIndex)

            // 5. Finish effort (219s vs refreshed PR 250s -> -0:31), then update PR during FINISHED hold
            repository.updateLiveSegments(LatLng(47.0075, 10.0), currentBearing = 0.0, currentDistance = 950.0)
            fakeClockMs += 219_000L
            repository.updateLiveSegments(LatLng(47.0082, 10.0), currentBearing = 0.0, currentDistance = 1020.0)
            val finished = repository.liveSegments.value.first()
            assertEquals(LiveSegmentStatus.FINISHED, finished.liveData.segmentStatus)
            assertEquals(-31L, finished.liveData.prDeltaSeconds)
            assertEquals("-0:31", finished.liveData.prDeltaFormatted)

            // Reconcile PR update during FINISHED hold -> recalculates delta live without losing rollout
            repository.reconcileSegments(
                listOf(refreshedPr.copy(summary = refreshedPr.summary.copy(prTime_raw = 219)))
            )
            val finishedTieRefreshed = repository.liveSegments.value.first()
            assertEquals(LiveSegmentStatus.FINISHED, finishedTieRefreshed.liveData.segmentStatus)
            assertEquals(finished.liveData.distancePastFinish_raw, finishedTieRefreshed.liveData.distancePastFinish_raw, 1e-6)
            assertEquals(0L, finishedTieRefreshed.liveData.prDeltaSeconds)
            assertEquals("0:00", finishedTieRefreshed.liveData.prDeltaFormatted)

            // Clearing PR during FINISHED hold clears delta cleanly
            repository.reconcileSegments(
                listOf(refreshedPr.copy(summary = refreshedPr.summary.copy(prTime_raw = 0)))
            )
            val finishedNoPr = repository.liveSegments.value.first()
            assertNull(finishedNoPr.liveData.prDeltaSeconds)
            assertNull(finishedNoPr.liveData.prDeltaFormatted)
        }

    @Tst("TST-TRK-106.2")
    @Test
    fun testStationaryNullAndNonFiniteBearing_rejectsNewApproachWhilePreservingActiveTracking_tstTrk106_2() =
        runTest(testDispatcher) {
            allSegmentsWithPathFlow.value = listOf(buildNorthSegment())
            testScope.testScheduler.advanceUntilIdle()

            // Stationary near due-North segment via BANALServiceRepository collector (null bearing)
            currentBearingFlow.value = null
            currentLocationFlow.value = LatLng(46.9995, 10.0)
            testScope.testScheduler.advanceUntilIdle()
            assertEquals(LiveSegmentStatus.FAR_FAR_AWAY, repository.liveSegments.value.first().liveData.segmentStatus)

            // Direct calls with null / NaN / Infinity bearing must not enter APPROACHING
            repository.updateLiveSegments(LatLng(46.9995, 10.0), currentBearing = null, currentDistance = 100.0)
            repository.updateLiveSegments(LatLng(46.9995, 10.0), currentBearing = Double.NaN, currentDistance = 100.0)
            repository.updateLiveSegments(
                LatLng(46.9995, 10.0),
                currentBearing = Double.POSITIVE_INFINITY,
                currentDistance = 100.0
            )
            assertEquals(LiveSegmentStatus.FAR_FAR_AWAY, repository.liveSegments.value.first().liveData.segmentStatus)

            // Valid bearing enters APPROACHING; stationary pause (null bearing) retains APPROACHING
            repository.updateLiveSegments(LatLng(46.9995, 10.0), currentBearing = 0.0, currentDistance = 100.0)
            assertEquals(LiveSegmentStatus.APPROACHING, repository.liveSegments.value.first().liveData.segmentStatus)
            repository.updateLiveSegments(LatLng(46.9996, 10.0), currentBearing = null, currentDistance = 110.0)
            assertEquals(LiveSegmentStatus.APPROACHING, repository.liveSegments.value.first().liveData.segmentStatus)

            // Cross start gate -> ON_SEGMENT; stationary pause (null/NaN bearing) retains ON_SEGMENT
            repository.updateLiveSegments(LatLng(47.0001, 10.0), currentBearing = null, currentDistance = 150.0)
            assertEquals(LiveSegmentStatus.ON_SEGMENT, repository.liveSegments.value.first().liveData.segmentStatus)
            repository.updateLiveSegments(LatLng(47.0020, 10.0), currentBearing = Double.NaN, currentDistance = 350.0)
            assertEquals(LiveSegmentStatus.ON_SEGMENT, repository.liveSegments.value.first().liveData.segmentStatus)

            // Close to finish + Finish also survive null bearing
            repository.updateLiveSegments(LatLng(47.0075, 10.0), currentBearing = null, currentDistance = 950.0)
            assertEquals(
                LiveSegmentStatus.ON_SEGMENT_CLOSE_TO_FINISH,
                repository.liveSegments.value.first().liveData.segmentStatus
            )
            repository.updateLiveSegments(LatLng(47.0082, 10.0), currentBearing = null, currentDistance = 1020.0)
            assertEquals(LiveSegmentStatus.FINISHED, repository.liveSegments.value.first().liveData.segmentStatus)
        }

    @Tst("TST-TRK-106.3")
    @Test
    fun testMonotonicClock_nullableSentinelZeroAndNegativeTicksAndWallClockJumpImmunity_tstTrk106_3() =
        runTest(testDispatcher) {
            allSegmentsWithPathFlow.value = listOf(buildNorthSegment())
            testScope.testScheduler.advanceUntilIdle()

            // Initial sentinel is null
            assertNull(repository.liveSegments.value.first().math.startTime_ms)

            // 1. Monotonic clock starting at exact 0L
            fakeClockMs = 0L
            repository.updateLiveSegments(LatLng(46.9995, 10.0), currentBearing = 0.0, currentDistance = 100.0)
            assertNull(repository.liveSegments.value.first().math.startTime_ms)
            repository.updateLiveSegments(LatLng(47.0001, 10.0), currentBearing = 0.0, currentDistance = 150.0)
            assertEquals(0L, repository.liveSegments.value.first().math.startTime_ms)

            fakeClockMs = 125_000L
            repository.updateLiveSegments(LatLng(47.003, 10.0), currentBearing = 0.0, currentDistance = 450.0)
            assertEquals(125L, repository.liveSegments.value.first().liveData.timeOnSegment_raw)

            // Exit ON_SEGMENT via off-track deviation -> full math reset (note #4)
            val lngOffset80m = 80.0 / (111139.0 * cos(Math.toRadians(47.0)))
            repository.updateLiveSegments(
                LatLng(47.003, 10.0 + lngOffset80m),
                currentBearing = 0.0,
                currentDistance = 530.0
            )
            val afterOffTrack = repository.liveSegments.value.first()
            assertEquals(LiveSegmentStatus.FAR_FAR_AWAY, afterOffTrack.liveData.segmentStatus)
            assertNull(afterOffTrack.math.startTime_ms)
            assertEquals(0.0, afterOffTrack.math.startDistance, 1e-6)
            assertEquals(0.0, afterOffTrack.math.start_cross_loc, 1e-6)
            assertEquals(0.0, afterOffTrack.math.end_cross_loc, 1e-6)
            assertNull(afterOffTrack.math.lastSegmentIndex)

            // 2. Negative monotonic clock ticks (e.g. JVM System.nanoTime() / 1e6) & backward clamp
            fakeClockMs = -50_000L
            repository.updateLiveSegments(LatLng(46.9995, 10.0), currentBearing = 0.0, currentDistance = 600.0)
            repository.updateLiveSegments(LatLng(47.0001, 10.0), currentBearing = 0.0, currentDistance = 650.0)
            assertEquals(-50_000L, repository.liveSegments.value.first().math.startTime_ms)

            // Backward delta clamps to 0L
            fakeClockMs = -60_000L
            repository.updateLiveSegments(LatLng(47.001, 10.0), currentBearing = 0.0, currentDistance = 750.0)
            assertEquals(0L, repository.liveSegments.value.first().liveData.timeOnSegment_raw)

            // Forward delta across negative range computes exact 30s
            fakeClockMs = -20_000L
            repository.updateLiveSegments(LatLng(47.002, 10.0), currentBearing = 0.0, currentDistance = 850.0)
            assertEquals(30L, repository.liveSegments.value.first().liveData.timeOnSegment_raw)

            // Finish and roll past post-end threshold -> full math reset
            repository.updateLiveSegments(LatLng(47.0075, 10.0), currentBearing = 0.0, currentDistance = 1450.0)
            repository.updateLiveSegments(LatLng(47.0082, 10.0), currentBearing = 0.0, currentDistance = 1520.0)
            assertEquals(LiveSegmentStatus.FINISHED, repository.liveSegments.value.first().liveData.segmentStatus)
            repository.updateLiveSegments(LatLng(47.0110, 10.0), currentBearing = 0.0, currentDistance = 1850.0)
            val afterFinishExit = repository.liveSegments.value.first()
            assertEquals(LiveSegmentStatus.FAR_FAR_AWAY, afterFinishExit.liveData.segmentStatus)
            assertNull(afterFinishExit.math.startTime_ms)
            assertEquals(0.0, afterFinishExit.math.startDistance, 1e-6)
            assertEquals(0.0, afterFinishExit.math.start_cross_loc, 1e-6)
            assertEquals(0.0, afterFinishExit.math.end_cross_loc, 1e-6)
            assertNull(afterFinishExit.math.lastSegmentIndex)
        }

    @Tst("TST-TRK-106.4")
    @Test
    fun testApproachingGateAlignment_missedStartPlaneExitsAndEndGateFallbackBearing_tstTrk106_4() =
        runTest(testDispatcher) {
            val northSegment = buildNorthSegment()
            allSegmentsWithPathFlow.value = listOf(northSegment)
            testScope.testScheduler.advanceUntilIdle()

            // 1. startGate threshold aligned to SEGMENT_DISTANCE_THRESHOLD (50 m)
            val startGate = repository.liveSegments.value.first().math.startGate
            assertNotNull(startGate)
            assertEquals(
                LiveSegmentsRepository.SEGMENT_DISTANCE_THRESHOLD.toDouble(),
                startGate!!.gateThresholdMeters,
                1e-6
            )

            // 2. Parallel road ~80m east of start: enters APPROACHING before start plane,
            // crossing start plane at 50m < distanceToStart <= 250m cleanly exits to FAR_FAR_AWAY
            val lngOffset80m = 80.0 / (111139.0 * cos(Math.toRadians(47.0)))
            repository.updateLiveSegments(
                LatLng(46.9995, 10.0 + lngOffset80m),
                currentBearing = 0.0,
                currentDistance = 100.0
            )
            assertEquals(LiveSegmentStatus.APPROACHING, repository.liveSegments.value.first().liveData.segmentStatus)

            // Cross north of the start plane at ~80m east (distanceToStart ~ 80m, > 50m and <= 250m)
            repository.updateLiveSegments(
                LatLng(47.0005, 10.0 + lngOffset80m),
                currentBearing = 0.0,
                currentDistance = 210.0
            )
            val afterMissedStart = repository.liveSegments.value.first()
            assertEquals(
                "Crossing start plane outside 50m start gate must exit APPROACHING instead of trapping",
                LiveSegmentStatus.FAR_FAR_AWAY,
                afterMissedStart.liveData.segmentStatus
            )
            assertEquals(0.0, afterMissedStart.math.start_cross_loc, 1e-6)
            assertNull(afterMissedStart.math.startTime_ms)

            // 3. Exact-on-gate-line collinear tick (crossProduct == 0.0) preserves prior non-zero sign (note #3)
            repository.updateLiveSegments(LatLng(46.9995, 10.0), currentBearing = 0.0, currentDistance = 300.0)
            val approachingPrevCross = repository.liveSegments.value.first().math.start_cross_loc
            assertNotEquals(0.0, approachingPrevCross, 0.0)
            // Land directly on start point (47.0, 10.0 -> start_cross_loc == 0.0)
            repository.updateLiveSegments(LatLng(47.0, 10.0), currentBearing = 0.0, currentDistance = 355.0)
            val onStartLine = repository.liveSegments.value.first()
            assertEquals(LiveSegmentStatus.APPROACHING, onStartLine.liveData.segmentStatus)
            assertEquals(approachingPrevCross, onStartLine.math.start_cross_loc, 1e-12)
            // Next tick past start line still crosses cleanly into ON_SEGMENT
            repository.updateLiveSegments(LatLng(47.0002, 10.0), currentBearing = 0.0, currentDistance = 377.0)
            assertEquals(LiveSegmentStatus.ON_SEGMENT, repository.liveSegments.value.first().liveData.segmentStatus)

            // Touching exact finish line in ON_SEGMENT_CLOSE_TO_FINISH crosses cleanly to FINISHED
            repository.updateLiveSegments(LatLng(47.0075, 10.0), currentBearing = 0.0, currentDistance = 1180.0)
            val nearFinishPrevCross = repository.liveSegments.value.first().math.end_cross_loc
            assertNotEquals(0.0, nearFinishPrevCross, 0.0)
            repository.updateLiveSegments(LatLng(47.008, 10.0), currentBearing = 0.0, currentDistance = 1235.0)
            val onFinishLine = repository.liveSegments.value.first()
            assertEquals(LiveSegmentStatus.FINISHED, onFinishLine.liveData.segmentStatus)
            assertEquals(nearFinishPrevCross, onFinishLine.math.end_cross_loc, 1e-12)

            // 4. U-shaped segment (6 Northbound points -> 6 Southbound points; starts 0 deg North, finishes 180 deg South)
            val uTurnSegment = northSegment.copy(
                summary = northSegment.summary.copy(stravaId = 88888L, name = "U-Turn Loop"),
                path = listOf(
                    PathPoint(0.0, LatLng(47.000, 10.000), 500.0),
                    PathPoint(100.0, LatLng(47.001, 10.000), 502.0),
                    PathPoint(200.0, LatLng(47.002, 10.000), 504.0),
                    PathPoint(300.0, LatLng(47.003, 10.000), 506.0),
                    PathPoint(400.0, LatLng(47.004, 10.000), 508.0),
                    PathPoint(500.0, LatLng(47.005, 10.000), 510.0),
                    PathPoint(650.0, LatLng(47.005, 10.004), 510.0),
                    PathPoint(750.0, LatLng(47.004, 10.004), 508.0),
                    PathPoint(850.0, LatLng(47.003, 10.004), 506.0),
                    PathPoint(950.0, LatLng(47.002, 10.004), 504.0),
                    PathPoint(1050.0, LatLng(47.001, 10.004), 502.0),
                    PathPoint(1150.0, LatLng(47.000, 10.004), 500.0)
                )
            )
            val initializedU = repository.calculateInitialLiveSegmentState(uTurnSegment)!!
            // Tier 1: segmentEndBearing stored
            val noEndGateStored = initializedU.copy(math = initializedU.math.copy(endGate = null))
            val resolvedTier1 = repository.resolveEndGate(noEndGateStored)
            assertTrue(
                "Fallback endGate must resolve ~180 deg South bearing, got ${resolvedTier1.bearing}",
                PolylineProgressTracker.getBearingDifference(resolvedTier1.bearing, 180.0) <= 1.0
            )
            // Tier 2: createGate from path
            val noEndBearing = initializedU.copy(
                math = initializedU.math.copy(endGate = null, segmentEndBearing = null)
            )
            val resolvedTier2 = repository.resolveEndGate(noEndBearing)
            assertTrue(
                "Path-derived fallback endGate must resolve ~180 deg, got ${resolvedTier2.bearing}",
                PolylineProgressTracker.getBearingDifference(resolvedTier2.bearing, 180.0) <= 1.0
            )
            // Tier 3: trailing duplicate path points
            val dupTailPath = uTurnSegment.path + List(6) { uTurnSegment.path.last() }
            val withDupTail = noEndBearing.copy(staticData = uTurnSegment.copy(path = dupTailPath))
            val resolvedTier3 = repository.resolveEndGate(withDupTail)
            assertTrue(
                "Trailing-duplicate fallback must resolve ~180 deg, got ${resolvedTier3.bearing}",
                PolylineProgressTracker.getBearingDifference(resolvedTier3.bearing, 180.0) <= 1.0
            )
            // Tier 4: empty path -> perpendicular to end_a -> end_b
            val emptyPathFallback = noEndBearing.copy(staticData = uTurnSegment.copy(path = emptyList()))
            val resolvedTier4 = repository.resolveEndGate(emptyPathFallback)
            assertTrue(
                "Gate-endpoint perpendicular fallback must resolve ~180 deg, got ${resolvedTier4.bearing}",
                PolylineProgressTracker.getBearingDifference(resolvedTier4.bearing, 180.0) <= 1.0
            )
        }

    @Tst("TST-TRK-106.5")
    @Test
    fun testInputGuardsAndFarFarAwayReferentialStability_zeroChurnEmissions_tstTrk106_5() =
        runTest(testDispatcher) {
            // 1. Seed 60 distant FAR_FAR_AWAY segments and collect liveSegments emissions
            val distantSegments = (1..60).map { idx ->
                buildNorthSegment(id = 90000L + idx, name = "Distant #$idx", startLat = 51.0 + idx * 0.01)
            }
            allSegmentsWithPathFlow.value = distantSegments
            testScope.testScheduler.advanceUntilIdle()

            val emissions = mutableListOf<List<LiveSegment>>()
            val collectJob = launch(testDispatcher) {
                repository.liveSegments.collect { emissions.add(it) }
            }
            assertEquals("Collector receives initial snapshot", 1, emissions.size)
            val initialListRef = repository.liveSegments.value
            val initialElementRefs = initialListRef.toList()

            // 20 consecutive 1-Hz ticks far away -> ZERO new emissions, exact list & element identity
            repeat(20) { tick ->
                repository.updateLiveSegments(
                    currentLocation = LatLng(47.0 + tick * 0.0001, 10.0),
                    currentBearing = 0.0,
                    currentDistance = tick * 10.0
                )
            }
            assertEquals("Steady-state FAR_FAR_AWAY ticks must produce 0 redundant StateFlow emissions", 1, emissions.size)
            assertSame("Unchanged FAR_FAR_AWAY list must preserve referential identity", initialListRef, repository.liveSegments.value)
            for (i in initialElementRefs.indices) {
                assertSame("Element $i must preserve referential identity", initialElementRefs[i], repository.liveSegments.value[i])
            }
            collectJob.cancel()

            // 2. Null-Island (0.0, 0.0), near-zero, NaN, Infinity, and out-of-range coordinates ignored
            val activeSeg = buildNorthSegment(id = 777L)
            allSegmentsWithPathFlow.value = listOf(activeSeg)
            testScope.testScheduler.advanceUntilIdle()

            // Enter ON_SEGMENT first
            repository.updateLiveSegments(LatLng(46.9995, 10.0), currentBearing = 0.0, currentDistance = 100.0)
            repository.updateLiveSegments(LatLng(47.0001, 10.0), currentBearing = 0.0, currentDistance = 150.0)
            val onSegmentBeforeBadFixes = repository.liveSegments.value.first()
            assertEquals(LiveSegmentStatus.ON_SEGMENT, onSegmentBeforeBadFixes.liveData.segmentStatus)

            val invalidFixes = listOf(
                LatLng(0.0, 0.0),
                LatLng(1e-6, -1e-6),
                LatLng(Double.NaN, 10.0),
                LatLng(47.0, Double.NaN),
                LatLng(47.0, Double.POSITIVE_INFINITY)
            )
            for (badFix in invalidFixes) {
                val direct = repository.processLiveSegmentUpdate(
                    onSegmentBeforeBadFixes,
                    badFix,
                    currentBearing = 0.0,
                    currentDistance = 200.0
                )
                assertSame("Invalid fix $badFix must be a no-op returning same instance", onSegmentBeforeBadFixes, direct)
                repository.updateLiveSegments(badFix, currentBearing = 0.0, currentDistance = 200.0)
                assertSame(onSegmentBeforeBadFixes, repository.liveSegments.value.first())
            }

            // 3. Non-finite currentDistance fallback when projection == null retains prior finite distance (note #6)
            val emptyPathOnSegment = onSegmentBeforeBadFixes.copy(
                staticData = onSegmentBeforeBadFixes.staticData.copy(path = emptyList()),
                liveData = onSegmentBeforeBadFixes.liveData.copy(distanceOnSegment_raw = 42.0)
            )
            val afterNaNDistance = repository.processLiveSegmentUpdate(
                emptyPathOnSegment,
                LatLng(47.001, 10.0),
                currentBearing = 0.0,
                currentDistance = Double.NaN
            )
            assertNotSame(emptyPathOnSegment, afterNaNDistance)
            assertTrue(afterNaNDistance.liveData.distanceOnSegment_raw.isFinite())
            assertEquals(42.0, afterNaNDistance.liveData.distanceOnSegment_raw, 1e-6)
        }
}
