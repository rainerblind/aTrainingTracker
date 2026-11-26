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

package com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs

import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.segments.LiveSegment
import com.atrainingtracker.trainingtracker.segments.LiveSegmentData
import com.atrainingtracker.trainingtracker.segments.LiveSegmentMath
import com.atrainingtracker.trainingtracker.segments.LiveSegmentStatus
import com.atrainingtracker.trainingtracker.segments.SegmentSummary
import com.atrainingtracker.trainingtracker.segments.SegmentWithPath
import com.atrainingtracker.trainingtracker.batterysaver.BatterySaverController
import com.google.android.gms.maps.model.LatLng
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Robolectric Compose UI test verifying that [ObserveLiveSegmentWakeup] isolates
 * 1-Hz `liveSegments` emissions from recomposing the parent [TrackingTabsScreen] while firing
 * [BatterySaverController.onWakeupEvent] on transitions into `APPROACHING`, `ON_SEGMENT`, and
 * `FINISHED` (`REQ-STB-027.4`, `TST-STB-027.4`, `ATT-9734`).
 */
// Linked test specs: TST-STB-027, TST-STB-027.4
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TrackingTabsScreenWakeupIsolationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun buildLiveSegment(
        stravaId: Long,
        status: LiveSegmentStatus,
        distanceToStartRaw: Double
    ): LiveSegment {
        val origin = LatLng(48.1351, 11.5820)
        return LiveSegment(
            staticData = SegmentWithPath(
                summary = SegmentSummary(
                    stravaId = stravaId,
                    name = "Test Climb",
                    bSportType = BSportType.BIKE,
                    climbCategory_raw = 0,
                    climbCategory = "",
                    prTime_raw = 120,
                    prTime = "2:00",
                    city = "Munich",
                    distance = "1.0 km",
                    distance_raw = 1000.0,
                    averageGrade_raw = 5.0,
                    averageGrade = "5.0%",
                    maxGrade = "8.0%",
                    elevationGain_raw = 50.0,
                    elevationGain = "50 m",
                    elevationMin = "500 m",
                    elevationMax = "550 m",
                    map_polyline = ""
                ),
                path = emptyList()
            ),
            liveData = LiveSegmentData(
                segmentStatus = status,
                distanceToStart_raw = distanceToStartRaw
            ),
            math = LiveSegmentMath(
                start = origin,
                start_a = origin,
                start_b = origin,
                segmentStartBearing = 0.0,
                start_cross_n = 1.0,
                end = origin,
                end_a = origin,
                end_b = origin,
                end_cross_p = 1.0
            )
        )
    }

    // Linked test specs: TST-STB-027.4
    @Test
    fun observeLiveSegmentWakeup_triggersWakeupOnQualifyingTransitionsWithZeroExtraParentRecompositions() {
        val liveSegmentsFlow = MutableStateFlow(
            listOf(buildLiveSegment(42L, LiveSegmentStatus.FAR_FAR_AWAY, 5000.0))
        )
        val batterySaverController = mockk<BatterySaverController>(relaxed = true)
        var parentRecompositions = 0

        composeRule.setContent {
            parentRecompositions++
            ObserveLiveSegmentWakeup(
                liveSegmentsFlow = liveSegmentsFlow,
                batterySaverController = batterySaverController
            )
        }

        composeRule.waitForIdle()
        assertEquals(1, parentRecompositions)
        verify(exactly = 0) { batterySaverController.onWakeupEvent() }

        // 20 consecutive 1-Hz updates while still FAR_FAR_AWAY -> 0 wakeups, 0 parent recompositions.
        for (i in 1..20) {
            liveSegmentsFlow.value = listOf(buildLiveSegment(42L, LiveSegmentStatus.FAR_FAR_AWAY, 5000.0 - i * 10.0))
            composeRule.waitForIdle()
        }
        verify(exactly = 0) { batterySaverController.onWakeupEvent() }

        // Transition 1: FAR_FAR_AWAY -> APPROACHING (triggers wakeup #1) + 15 steady APPROACHING ticks.
        for (i in 0..15) {
            liveSegmentsFlow.value = listOf(buildLiveSegment(42L, LiveSegmentStatus.APPROACHING, 200.0 - i * 5.0))
            composeRule.waitForIdle()
        }
        verify(exactly = 1) { batterySaverController.onWakeupEvent() }

        // Transition 2: APPROACHING -> ON_SEGMENT (triggers wakeup #2) + 15 steady ON_SEGMENT ticks.
        for (i in 0..15) {
            liveSegmentsFlow.value = listOf(buildLiveSegment(42L, LiveSegmentStatus.ON_SEGMENT, 0.0 + i))
            composeRule.waitForIdle()
        }
        verify(exactly = 2) { batterySaverController.onWakeupEvent() }

        // Transition 3: ON_SEGMENT -> FINISHED (triggers wakeup #3) + 10 steady FINISHED / FAR_FAR_AWAY ticks.
        for (i in 0..4) {
            liveSegmentsFlow.value = listOf(buildLiveSegment(42L, LiveSegmentStatus.FINISHED, i.toDouble()))
            composeRule.waitForIdle()
        }
        for (i in 0..4) {
            liveSegmentsFlow.value = listOf(buildLiveSegment(42L, LiveSegmentStatus.FAR_FAR_AWAY, 1000.0 + i))
            composeRule.waitForIdle()
        }

        verify(exactly = 3) { batterySaverController.onWakeupEvent() }
        assertEquals(
            "60+ 1-Hz liveSegments emissions must cause zero extra parent recompositions",
            1,
            parentRecompositions
        )
    }
}
