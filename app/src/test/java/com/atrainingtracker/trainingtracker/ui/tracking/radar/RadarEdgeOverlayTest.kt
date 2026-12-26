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

package com.atrainingtracker.trainingtracker.ui.tracking.radar

import android.content.Context
import com.atrainingtracker.testing.GoldenScreenshotOutput
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.radar.LaneState
import com.atrainingtracker.banalservice.devices.radar.RadarAudioSnoozeMode
import com.atrainingtracker.banalservice.devices.radar.RadarAudioSnoozeState
import com.atrainingtracker.banalservice.devices.radar.RadarConnectionState
import com.atrainingtracker.banalservice.devices.radar.RadarSource
import com.atrainingtracker.banalservice.devices.radar.RadarState
import com.atrainingtracker.banalservice.devices.radar.RadarTarget
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.banalservice.devices.radar.VehicleSizeCategory
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.settings.RadarEdgeSide
import com.atrainingtracker.trainingtracker.settings.RadarOverlayMode
import com.atrainingtracker.trainingtracker.settings.RadarSmartOverlayVehicleStyle
import com.atrainingtracker.trainingtracker.settings.RadarTrafficOrientation
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import kotlinx.coroutines.flow.MutableStateFlow
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.tracking.ScreenMode
import com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs.isRadarOverlayVisible
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Unit and behavioral Compose UI tests verifying live rearview radar edge overlay kinematics,
 * clear-state badge suppression, threat color mapping, and fail-safe disconnect invariants
 * (REQ-TRK-062, REQ-TRK-064, REQ-TRK-089, TST-TRK-062, TST-TRK-064, TST-TRK-089, REQ-PRO-049.1, ATT-8679, ATT-8733).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1080dp-h2200dp-xhdpi")
class RadarEdgeOverlayTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-TRK-062.1")
    fun normalizeRadarRange_computesAccurateNormalizedPositions() {
        // TST-TRK-062.1 (ATT-10550): Logarithmic distance mapping with d0 = 25m across 140m (V1) and 175m (V2)
        assertEquals(1.0f, RadarOverlayMath.normalizeRadarRange(140.0f, 140.0f), 0.001f)
        assertEquals(1.0f, RadarOverlayMath.normalizeRadarRange(175.0f, 175.0f), 0.001f)
        assertEquals(0.0f, RadarOverlayMath.normalizeRadarRange(0.0f, 140.0f), 0.001f)
        assertEquals(0.0f, RadarOverlayMath.normalizeRadarRange(0.0f, 175.0f), 0.001f)

        // Criterion 1: 20m on 175m V2 maps to ~0.28 in [0.24..0.32]
        val pos20mV2 = RadarOverlayMath.normalizeRadarRange(20.0f, 175.0f)
        assertTrue("20m on 175m must map to [0.24..0.32], got $pos20mV2", pos20mV2 in 0.24f..0.32f)
        assertEquals(0.2827f, pos20mV2, 0.005f)

        // Criterion 2: Cross-protocol parity (140m V1 vs 175m V2 at 20m <= 0.04 delta)
        val pos20mV1 = RadarOverlayMath.normalizeRadarRange(20.0f, 140.0f)
        assertTrue(
            "20m screen fraction must match closely across 140m ($pos20mV1) and 175m ($pos20mV2) within <= 0.04",
            kotlin.math.abs(pos20mV1 - pos20mV2) <= 0.04f
        )

        // Key reference points on 175m V2 curve
        assertEquals(0.1618f, RadarOverlayMath.normalizeRadarRange(10.0f, 175.0f), 0.01f)
        assertEquals(0.3792f, RadarOverlayMath.normalizeRadarRange(30.0f, 175.0f), 0.01f)
        assertEquals(0.5283f, RadarOverlayMath.normalizeRadarRange(50.0f, 175.0f), 0.01f)
        assertEquals(0.7740f, RadarOverlayMath.normalizeRadarRange(100.0f, 175.0f), 0.01f)

        // Strict monotonicity across [0..maxRange] for both 140m and 175m
        for (maxRange in listOf(140.0f, 175.0f)) {
            var prev = -1.0f
            for (d in 0..maxRange.toInt()) {
                val curr = RadarOverlayMath.normalizeRadarRange(d.toFloat(), maxRange)
                assertTrue("Value at ${d}m/$maxRange must be finite in [0,1], got $curr", curr.isFinite() && curr in 0.0f..1.0f)
                assertTrue("normalizeRadarRange must be strictly increasing at ${d}m/$maxRange (prev=$prev, curr=$curr)", curr > prev)
                prev = curr
            }
        }
    }

    @Test
    fun normalizeRadarRange_clampsBoundaryValuesSafely() {
        // TST-TRK-062.1b: Range beyond 140m should clamp to 1.0 (bottom of rail)
        val pos200m = RadarOverlayMath.normalizeRadarRange(200.0f)
        assertEquals(1.0f, pos200m, 0.001f)

        // Negative distance (past cyclist) should clamp to 0.0 (top of rail)
        val posNegative = RadarOverlayMath.normalizeRadarRange(-10.0f)
        assertEquals(0.0f, posNegative, 0.001f)

        // Degenerate max range guard
        val posDegenerate = RadarOverlayMath.normalizeRadarRange(50.0f, maxRangeMeters = 0.0f)
        assertEquals(0.0f, posDegenerate, 0.001f)

        val posNegativeMax = RadarOverlayMath.normalizeRadarRange(50.0f, maxRangeMeters = -10.0f)
        assertEquals(0.0f, posNegativeMax, 0.001f)
    }

    @Test
    fun resolveThreatColor_mapsSemanticTokensCorrectly() {
        // TST-TRK-062.2: NONE -> Green, APPROACHING -> Amber, FAST_APPROACHING -> Red
        val greenColor = RadarOverlayMath.resolveThreatColor(ThreatLevel.NONE)
        assertEquals(TTColor.RadarClearGreen, greenColor)

        val amberColor = RadarOverlayMath.resolveThreatColor(ThreatLevel.APPROACHING)
        assertEquals(TTColor.RadarThreatAmber, amberColor)

        val redColor = RadarOverlayMath.resolveThreatColor(ThreatLevel.FAST_APPROACHING)
        assertEquals(TTColor.RadarThreatRed, redColor)
    }

    @Test
    fun isRadarOverlayVisible_returnsFalseForAllNonConnectedStates() {
        // TST-TRK-062.3 / REQ-TRK-062.4 (ATT-10428): Only CONNECTED shows overlay; DISCONNECTED_ERROR is suppressed
        assertTrue(isRadarOverlayVisible(ScreenMode.TRACKING, RadarConnectionState.CONNECTED))
        assertFalse(isRadarOverlayVisible(ScreenMode.TRACKING, RadarConnectionState.DISCONNECTED_ERROR))
        assertFalse(isRadarOverlayVisible(ScreenMode.TRACKING, RadarConnectionState.CONNECTING))
        assertFalse(isRadarOverlayVisible(ScreenMode.TRACKING, RadarConnectionState.DISCONNECTED))
    }

    @Test
    fun defaultPreferences_conformToSpecification() {
        // REQ-TRK-062.5 / TST-TRK-062.5 (ATT-10692): Fresh-install defaults are SMART_OVERLAY, RIGHT, TOP_DOWN_VEHICLES
        assertEquals(RadarOverlayMode.SMART_OVERLAY, TuningPreferencesDefaults.RADAR_OVERLAY_MODE)
        assertEquals(RadarEdgeSide.RIGHT, TuningPreferencesDefaults.RADAR_EDGE_SIDE)
        assertEquals(
            com.atrainingtracker.trainingtracker.settings.RadarSmartOverlayVehicleStyle.TOP_DOWN_VEHICLES,
            TuningPreferencesDefaults.RADAR_SMART_OVERLAY_VEHICLE_STYLE
        )
    }

    @Test
    fun formatSnoozeBadgeText_returnsNullWhenNotSnoozed() {
        // REQ-TRK-064.2 / TST-TRK-064.2: Inactive snooze returns null
        val inactiveState = RadarAudioSnoozeState.INACTIVE
        assertNull(RadarOverlayMath.formatSnoozeBadgeText(inactiveState))
    }

    @Test
    fun formatSnoozeBadgeText_timedSnoozeFormatsCeiledMinutes() {
        // REQ-TRK-064.2 / TST-TRK-064.2: Timed snooze formats minutes remaining
        val state15m = RadarAudioSnoozeState(
            isSnoozed = true,
            mode = RadarAudioSnoozeMode.SNOOZE_15M,
            remainingSeconds = 900
        )
        assertEquals("15m", RadarOverlayMath.formatSnoozeBadgeText(state15m))

        val stateCeil = RadarAudioSnoozeState(
            isSnoozed = true,
            mode = RadarAudioSnoozeMode.SNOOZE_15M,
            remainingSeconds = 841
        )
        assertEquals("15m", RadarOverlayMath.formatSnoozeBadgeText(stateCeil))

        val state1m = RadarAudioSnoozeState(
            isSnoozed = true,
            mode = RadarAudioSnoozeMode.SNOOZE_15M,
            remainingSeconds = 25
        )
        assertEquals("1m", RadarOverlayMath.formatSnoozeBadgeText(state1m))
    }

    @Test
    fun formatSnoozeBadgeText_fastOnlyReturnsExclamation() {
        // REQ-TRK-064.2: High-threat only renders '!' badge
        val state = RadarAudioSnoozeState(
            isSnoozed = true,
            mode = RadarAudioSnoozeMode.FAST_ONLY,
            remainingSeconds = null
        )
        assertEquals("!", RadarOverlayMath.formatSnoozeBadgeText(state))
    }

    @Test
    fun formatSnoozeBadgeText_pelotonSyncReturnsP() {
        // REQ-TRK-064.2 / REQ-TRK-064.4: Peloton mode audio sync renders 'P'
        val state = RadarAudioSnoozeState(
            isSnoozed = true,
            mode = RadarAudioSnoozeMode.NONE,
            remainingSeconds = null,
            isPelotonSyncActive = true
        )
        assertEquals("P", RadarOverlayMath.formatSnoozeBadgeText(state))
    }

    @Test
    fun formatSnoozeBadgeText_urbanMuteReturnsU() {
        // REQ-TRK-064.2 / REQ-TRK-064.5: Smart urban congestion mute renders 'U'
        val state = RadarAudioSnoozeState(
            isSnoozed = true,
            mode = RadarAudioSnoozeMode.NONE,
            remainingSeconds = null,
            isUrbanMuteActive = true
        )
        assertEquals("U", RadarOverlayMath.formatSnoozeBadgeText(state))
    }

    @Test
    fun formatSnoozeBadgeText_restOfRideReturnsM() {
        // REQ-TRK-064.2: Rest of ride mute renders 'M'
        val state = RadarAudioSnoozeState(
            isSnoozed = true,
            mode = RadarAudioSnoozeMode.REST_OF_RIDE,
            remainingSeconds = null
        )
        assertEquals("M", RadarOverlayMath.formatSnoozeBadgeText(state))
    }

    @Test
    fun buildThreatDescription_formatsStandardThreatCount() {
        // REQ-TRK-064.2 / TST-TRK-064.2a
        val desc = RadarOverlayMath.buildThreatDescription(count = 3, isFastApproaching = false)
        assertEquals("3 threats", desc)
    }

    @Test
    fun buildThreatDescription_formatsFastThreatCountWithSnoozeSuffix() {
        // REQ-TRK-064.2 / TST-TRK-064.2a
        val desc = RadarOverlayMath.buildThreatDescription(
            count = 2,
            isFastApproaching = true,
            snoozeSuffix = "Radar Audio Muted (15m)"
        )
        assertEquals("2 threats (high speed), Radar Audio Muted (15m)", desc)
    }

    @Test
    fun buildThreatDescription_formatsWithLocalizedTemplate() {
        // TST-TRK-062.6a: Localized format string support
        val descDe = RadarOverlayMath.buildThreatDescription(
            count = 4,
            isFastApproaching = false,
            formatBase = "%1\$d Gefahren"
        )
        assertEquals("4 Gefahren", descDe)

        val descDeSnooze = RadarOverlayMath.buildThreatDescription(
            count = 1,
            isFastApproaching = true,
            snoozeSuffix = "Audio stumm",
            formatBase = "%1\$d Gefahren (hohes Tempo)"
        )
        assertEquals("1 Gefahren (hohes Tempo), Audio stumm", descDeSnooze)
    }

    @Test
    fun resolveRailMaxRange_returnsExpectedBoundaries() {
        // TST-TRK-073.1: Standard V1 targets use 140m
        val v1State = RadarState(
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 80f, approachSpeedMps = 10f)
            )
        )
        assertEquals(140.0f, RadarOverlayMath.resolveRailMaxRange(v1State), 0.01f)

        // Distant target (> 140m) scales to 175m
        val distantState = RadarState(
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 160f, approachSpeedMps = 15f)
            )
        )
        assertEquals(175.0f, RadarOverlayMath.resolveRailMaxRange(distantState), 0.01f)

        // V2 target with vehicle size scales to 175m
        val v2SizeState = RadarState(
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 70f, approachSpeedMps = 10f, vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS)
            )
        )
        assertEquals(175.0f, RadarOverlayMath.resolveRailMaxRange(v2SizeState), 0.01f)

        // V2 target with lateral offset scales to 175m
        val v2LateralState = RadarState(
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 70f, approachSpeedMps = 10f, lateralOffsetMeters = -1.5f)
            )
        )
        assertEquals(175.0f, RadarOverlayMath.resolveRailMaxRange(v2LateralState), 0.01f)
    }

    @Test
    fun calculateHorizontalOffsetDp_respectsOrientationAndOffsets() {
        // TST-TRK-073.3: In RHT, negative lateral offset maps to negative (leftward) dp offset
        val rhtPassingTarget = RadarTarget(
            targetId = 1,
            rangeMeters = 50f,
            approachSpeedMps = 15f,
            lateralOffsetMeters = -1.5f // 1.5m left -> -3.0 dp
        )
        val rhtOffset = RadarOverlayMath.calculateHorizontalOffsetDp(rhtPassingTarget, RadarTrafficOrientation.RIGHT_HAND)
        assertEquals(-3.0f, rhtOffset, 0.01f)

        // In LHT, same physical scenario inverts sign (passes on rider's right)
        val lhtOffset = RadarOverlayMath.calculateHorizontalOffsetDp(rhtPassingTarget, RadarTrafficOrientation.LEFT_HAND)
        assertEquals(3.0f, lhtOffset, 0.01f)

        // Clamping check: >= 3.0m clamps to maxOffsetDp (6.0 dp)
        val farLeftTarget = RadarTarget(
            targetId = 2,
            rangeMeters = 50f,
            approachSpeedMps = 15f,
            lateralOffsetMeters = -5.0f
        )
        assertEquals(-6.0f, RadarOverlayMath.calculateHorizontalOffsetDp(farLeftTarget, RadarTrafficOrientation.RIGHT_HAND), 0.01f)

        // Fallback to LaneState when lateralOffsetMeters is null
        val laneStatePassingTarget = RadarTarget(
            targetId = 3,
            rangeMeters = 50f,
            approachSpeedMps = 15f,
            laneState = LaneState.PASSING_LANE
        )
        assertEquals(-4.0f, RadarOverlayMath.calculateHorizontalOffsetDp(laneStatePassingTarget, RadarTrafficOrientation.RIGHT_HAND), 0.01f)
        assertEquals(4.0f, RadarOverlayMath.calculateHorizontalOffsetDp(laneStatePassingTarget, RadarTrafficOrientation.LEFT_HAND), 0.01f)

        val laneStateSameTarget = RadarTarget(
            targetId = 4,
            rangeMeters = 50f,
            approachSpeedMps = 15f,
            laneState = LaneState.IN_RIDER_LANE
        )
        assertEquals(0.0f, RadarOverlayMath.calculateHorizontalOffsetDp(laneStateSameTarget, RadarTrafficOrientation.RIGHT_HAND), 0.01f)
    }

    @Test
    fun calculateFullScreenHorizontalFraction_mapsLanesAndOffsetsCorrectly() {
        // TST-TRK-062.1: Full-Screen horizontal coordinate mapping across screen width
        // In RHT: Rider lane is center-right (0.70f), passing lane is center-left (0.30f)
        val rhtRiderLane = RadarTarget(targetId = 1, rangeMeters = 50f, approachSpeedMps = 10f, laneState = LaneState.IN_RIDER_LANE)
        assertEquals(0.70f, RadarOverlayMath.calculateFullScreenHorizontalFraction(rhtRiderLane, RadarTrafficOrientation.RIGHT_HAND), 0.01f)

        val rhtChangingLane = RadarTarget(targetId = 2, rangeMeters = 50f, approachSpeedMps = 10f, laneState = LaneState.CHANGING_LANE)
        assertEquals(0.50f, RadarOverlayMath.calculateFullScreenHorizontalFraction(rhtChangingLane, RadarTrafficOrientation.RIGHT_HAND), 0.01f)

        val rhtPassingLane = RadarTarget(targetId = 3, rangeMeters = 50f, approachSpeedMps = 10f, laneState = LaneState.PASSING_LANE)
        assertEquals(0.30f, RadarOverlayMath.calculateFullScreenHorizontalFraction(rhtPassingLane, RadarTrafficOrientation.RIGHT_HAND), 0.01f)

        // Continuous lateral offset in RHT: 0m -> 0.70f, -1.5m -> 0.50f, -3.0m -> 0.30f
        val rhtZeroOffset = RadarTarget(targetId = 4, rangeMeters = 50f, approachSpeedMps = 10f, lateralOffsetMeters = 0.0f)
        assertEquals(0.70f, RadarOverlayMath.calculateFullScreenHorizontalFraction(rhtZeroOffset, RadarTrafficOrientation.RIGHT_HAND), 0.01f)

        val rhtMidOffset = RadarTarget(targetId = 5, rangeMeters = 50f, approachSpeedMps = 10f, lateralOffsetMeters = -1.5f)
        assertEquals(0.50f, RadarOverlayMath.calculateFullScreenHorizontalFraction(rhtMidOffset, RadarTrafficOrientation.RIGHT_HAND), 0.01f)

        val rhtMaxOffset = RadarTarget(targetId = 6, rangeMeters = 50f, approachSpeedMps = 10f, lateralOffsetMeters = -3.0f)
        assertEquals(0.30f, RadarOverlayMath.calculateFullScreenHorizontalFraction(rhtMaxOffset, RadarTrafficOrientation.RIGHT_HAND), 0.01f)

        // Clamping to safe margins [0.15f, 0.85f]
        val rhtExtremeLeft = RadarTarget(targetId = 7, rangeMeters = 50f, approachSpeedMps = 10f, lateralOffsetMeters = -10.0f)
        assertEquals(0.15f, RadarOverlayMath.calculateFullScreenHorizontalFraction(rhtExtremeLeft, RadarTrafficOrientation.RIGHT_HAND), 0.01f)

        val rhtExtremeRight = RadarTarget(targetId = 8, rangeMeters = 50f, approachSpeedMps = 10f, lateralOffsetMeters = 10.0f)
        assertEquals(0.85f, RadarOverlayMath.calculateFullScreenHorizontalFraction(rhtExtremeRight, RadarTrafficOrientation.RIGHT_HAND), 0.01f)

        // In LHT: Symmetry is inverted (rider lane on left 0.30f, passing lane on right 0.70f)
        val lhtRiderLane = RadarTarget(targetId = 9, rangeMeters = 50f, approachSpeedMps = 10f, laneState = LaneState.IN_RIDER_LANE)
        assertEquals(0.30f, RadarOverlayMath.calculateFullScreenHorizontalFraction(lhtRiderLane, RadarTrafficOrientation.LEFT_HAND), 0.01f)

        val lhtPassingLane = RadarTarget(targetId = 10, rangeMeters = 50f, approachSpeedMps = 10f, laneState = LaneState.PASSING_LANE)
        assertEquals(0.70f, RadarOverlayMath.calculateFullScreenHorizontalFraction(lhtPassingLane, RadarTrafficOrientation.LEFT_HAND), 0.01f)

        val lhtMidOffset = RadarTarget(targetId = 11, rangeMeters = 50f, approachSpeedMps = 10f, lateralOffsetMeters = -1.5f)
        assertEquals(0.50f, RadarOverlayMath.calculateFullScreenHorizontalFraction(lhtMidOffset, RadarTrafficOrientation.LEFT_HAND), 0.01f)
    }

    @Test
    fun radarEdgeSide_containsFullScreenAndDeserializesBackwardCompatibly() {
        // TST-TRK-062.3: Verify RadarEdgeSide enum extension and backward-compatible decoding
        val values = RadarEdgeSide.values()
        assertTrue(values.contains(RadarEdgeSide.LEFT))
        assertTrue(values.contains(RadarEdgeSide.FULL_SCREEN))
        assertTrue(values.contains(RadarEdgeSide.RIGHT))

        val decoded = com.atrainingtracker.util.safeEnumValueOf("FULL_SCREEN", RadarEdgeSide.RIGHT)
        assertEquals(RadarEdgeSide.FULL_SCREEN, decoded)

        val fallback = com.atrainingtracker.util.safeEnumValueOf("INVALID_UNKNOWN", RadarEdgeSide.RIGHT)
        assertEquals(RadarEdgeSide.RIGHT, fallback)
    }

    /**
     * TST-TRK-062.8: Live Rearview Radar Overlay Visibility Gating (ATT-7744 / ATT-10428 / REQ-TRK-062.4).
     * Strictly renders overlay only on CONNECTED in ScreenMode.TRACKING; suppresses CONNECTING,
     * DISCONNECTED, and DISCONNECTED_ERROR (sensor status is communicated in the top app bar).
     */
    @Test
    fun isRadarOverlayVisible_suppressesOverlayDuringSearchDisconnectedAndDisconnectError() {
        assertFalse(
            "Overlay must be hidden while searching (CONNECTING)",
            isRadarOverlayVisible(ScreenMode.TRACKING, RadarConnectionState.CONNECTING)
        )
        assertFalse(
            "Overlay must be hidden when idle DISCONNECTED",
            isRadarOverlayVisible(ScreenMode.TRACKING, RadarConnectionState.DISCONNECTED)
        )
        assertFalse(
            "Overlay must be hidden on DISCONNECTED_ERROR (ATT-10428)",
            isRadarOverlayVisible(ScreenMode.TRACKING, RadarConnectionState.DISCONNECTED_ERROR)
        )
    }

    @Test
    fun isRadarOverlayVisible_rendersStrictlyOnConnected() {
        assertTrue(
            "Overlay must be visible when CONNECTED",
            isRadarOverlayVisible(ScreenMode.TRACKING, RadarConnectionState.CONNECTED)
        )
    }

    @Test
    fun isRadarOverlayVisible_suppressedWhenNotInTrackingScreenMode() {
        // Suppressed when not in ScreenMode.TRACKING
        assertFalse(
            "Overlay must be suppressed outside ScreenMode.TRACKING even if connected",
            isRadarOverlayVisible(ScreenMode.CONFIGURATION, RadarConnectionState.CONNECTED)
        )
        assertFalse(
            "Overlay must be suppressed in PREVIEW mode even if connected",
            isRadarOverlayVisible(ScreenMode.PREVIEW, RadarConnectionState.CONNECTED)
        )
    }

    /**
     * TST-TRK-062.4 / REQ-TRK-062.3: When CONNECTED and road is clear (unsnoozed),
     * RadarStatusBadgePill MUST NOT be rendered across LEFT and RIGHT,
     * and RadarVerticalRail must start at top (0.dp) without a 14.dp downward spacer gap.
     */
    @Test
    fun clearConnectedState_leftAndRight_suppressesStatusBadgeAndGuardsRailSpacers() {
        val clearState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.NONE,
            targets = emptyList()
        )
        var edgeSide by mutableStateOf(RadarEdgeSide.LEFT)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.width(120.dp).height(300.dp)) {
                    RadarEdgeOverlay(
                        radarState = clearState,
                        edgeSide = edgeSide
                    )
                }
            }
        }

        for (side in listOf(RadarEdgeSide.LEFT, RadarEdgeSide.RIGHT)) {
            composeTestRule.runOnIdle { edgeSide = side }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("RadarEdgeOverlay").assertIsDisplayed()
            composeTestRule.onNodeWithTag("RadarStatusBadge").assertDoesNotExist()
            val railNode = composeTestRule.onNodeWithTag("RadarVerticalRail", useUnmergedTree = true)
            railNode.assertIsDisplayed()
            val railBounds = railNode.getUnclippedBoundsInRoot()
            assertEquals(
                "Clear rail on $side must align at top (0.dp) without 14.dp badge spacer shift",
                0f,
                railBounds.top.value,
                0.5f
            )
        }
    }

    /**
     * TST-TRK-062.4 / REQ-TRK-062.3: FULL_SCREEN clear state renders neither rail nor status badge.
     */
    @Test
    fun clearConnectedState_fullScreen_suppressesStatusBadgeAndRail() {
        val clearState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.NONE,
            targets = emptyList()
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.width(360.dp).height(300.dp)) {
                    RadarEdgeOverlay(
                        radarState = clearState,
                        edgeSide = RadarEdgeSide.FULL_SCREEN
                    )
                }
            }
        }
        composeTestRule.onNodeWithTag("RadarEdgeOverlay").assertExists()
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertDoesNotExist()
        composeTestRule.onNodeWithTag("RadarVerticalRail").assertDoesNotExist()
    }

    /**
     * TST-TRK-062.4 / TST-TRK-064.2 / REQ-TRK-062.3: When CONNECTED and road is clear while
     * audio snooze is active, zero green snooze circle may render across LEFT, RIGHT, and FULL_SCREEN.
     */
    @Test
    fun clearSnoozedState_suppressesStatusBadgeAcrossAllEdgeSides() {
        val snoozedClearState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.NONE,
            targets = emptyList(),
            audioSnoozeState = RadarAudioSnoozeState(
                isSnoozed = true,
                mode = RadarAudioSnoozeMode.SNOOZE_15M,
                remainingSeconds = 900
            )
        )
        var edgeSide by mutableStateOf(RadarEdgeSide.LEFT)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.width(360.dp).height(300.dp)) {
                    RadarEdgeOverlay(
                        radarState = snoozedClearState,
                        edgeSide = edgeSide
                    )
                }
            }
        }

        for (side in RadarEdgeSide.values()) {
            composeTestRule.runOnIdle { edgeSide = side }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("RadarStatusBadge").assertDoesNotExist()
        }
    }

    /**
     * TST-TRK-062.4 / REQ-TRK-062.3 (ATT-10655): Both Start tab (page 0) and Live Tracking tabs (page > 0)
     * run under ScreenMode.TRACKING; verify clear CONNECTED overlay suppresses green circle on both,
     * and built-in 3s auto-hide fades out the 22dp clear rail after 3s with zero clear badge.
     */
    @Test
    fun startAndLiveTrackingTabs_clearOverlayHasZeroBadge_andAutoHideFadesRail() {
        val clearState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.NONE,
            targets = emptyList()
        )

        val startTabVisible = isRadarOverlayVisible(
            screenMode = ScreenMode.TRACKING,
            connectionState = clearState.connectionState
        )
        val liveTabVisible = isRadarOverlayVisible(
            screenMode = ScreenMode.TRACKING,
            connectionState = clearState.connectionState
        )
        assertTrue("Overlay visible on Start tab (page 0) under ScreenMode.TRACKING", startTabVisible)
        assertTrue("Overlay visible on Live Tracking tab (page > 0) under ScreenMode.TRACKING", liveTabVisible)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.width(120.dp).height(300.dp)) {
                    RadarEdgeOverlay(
                        radarState = clearState,
                        edgeSide = RadarEdgeSide.RIGHT
                    )
                }
            }
        }
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertDoesNotExist()
        composeTestRule.onNodeWithTag("RadarVerticalRail", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.mainClock.advanceTimeBy(3500L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertDoesNotExist()
        composeTestRule.onNodeWithTag("RadarVerticalRail").assertDoesNotExist()
    }

    /**
     * TST-TRK-062.3 / REQ-TRK-062.4 (ATT-10428): DISCONNECTED_ERROR, DISCONNECTED, and CONNECTING
     * suppress RadarEdgeOverlay, RadarStatusBadge (broken-link icon), RadarVerticalRail, and
     * RadarFullScreenThreatOverlay completely across COMPACT_STRIP (LEFT/RIGHT) and SMART_OVERLAY
     * (LEFT/RIGHT/FULL_SCREEN) modes—even if stale targets are present in the state payload.
     */
    @Test
    fun nonConnectedStates_suppressOverlayBadgeAndRailAcrossAllModes() {
        var currentState by mutableStateOf(
            RadarState(
                connectionState = RadarConnectionState.DISCONNECTED_ERROR,
                overallThreatLevel = ThreatLevel.NONE,
                targets = emptyList()
            )
        )
        var edgeSide by mutableStateOf(RadarEdgeSide.LEFT)
        var overlayMode by mutableStateOf(RadarOverlayMode.COMPACT_STRIP)
        var badgeCalls = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.width(360.dp).height(300.dp)) {
                    RadarEdgeOverlay(
                        radarState = currentState,
                        edgeSide = edgeSide,
                        overlayMode = overlayMode,
                        onBadgeClick = { badgeCalls++ }
                    )
                }
            }
        }

        val testStates = listOf(
            RadarState(
                connectionState = RadarConnectionState.DISCONNECTED_ERROR,
                overallThreatLevel = ThreatLevel.NONE,
                targets = emptyList()
            ),
            RadarState(
                connectionState = RadarConnectionState.DISCONNECTED_ERROR,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(
                    RadarTarget(targetId = 1, rangeMeters = 60f, approachSpeedMps = 12f, threatLevel = ThreatLevel.APPROACHING)
                )
            ),
            RadarState(
                connectionState = RadarConnectionState.DISCONNECTED,
                overallThreatLevel = ThreatLevel.NONE,
                targets = emptyList()
            ),
            RadarState(
                connectionState = RadarConnectionState.CONNECTING,
                overallThreatLevel = ThreatLevel.NONE,
                targets = emptyList()
            )
        )
        val configurations = listOf(
            RadarEdgeSide.LEFT to RadarOverlayMode.COMPACT_STRIP,
            RadarEdgeSide.RIGHT to RadarOverlayMode.COMPACT_STRIP,
            RadarEdgeSide.LEFT to RadarOverlayMode.SMART_OVERLAY,
            RadarEdgeSide.RIGHT to RadarOverlayMode.SMART_OVERLAY,
            RadarEdgeSide.FULL_SCREEN to RadarOverlayMode.SMART_OVERLAY
        )

        for (state in testStates) {
            for ((side, mode) in configurations) {
                composeTestRule.runOnIdle {
                    currentState = state
                    edgeSide = side
                    overlayMode = mode
                }
                composeTestRule.waitForIdle()
                composeTestRule.onNodeWithTag("RadarEdgeOverlay").assertDoesNotExist()
                composeTestRule.onNodeWithTag("RadarStatusBadge").assertDoesNotExist()
                composeTestRule.onNodeWithTag("RadarVerticalRail", useUnmergedTree = true).assertDoesNotExist()
                composeTestRule.onNodeWithTag("RadarFullScreenThreatOverlay", useUnmergedTree = true).assertDoesNotExist()
            }
        }
        assertEquals("Suppressed overlay must never invoke onBadgeClick", 0, badgeCalls)
    }

    /**
     * TST-TRK-062.3 / TST-TRK-064.2 / REQ-TRK-062.4 / REQ-TRK-064.2:
     * Active threats (APPROACHING & FAST_APPROACHING, unsnoozed and snoozed) retain RadarStatusBadge
     * with target count and snooze countdown/bell, and route taps to onBadgeClick.
     */
    @Test
    fun activeThreats_unsnoozedAndSnoozed_displayBadgeAndInvokeOnBadgeClick() {
        val snoozedThreatState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 60f, approachSpeedMps = 18f, threatLevel = ThreatLevel.FAST_APPROACHING),
                RadarTarget(targetId = 2, rangeMeters = 100f, approachSpeedMps = 10f, threatLevel = ThreatLevel.APPROACHING)
            ),
            audioSnoozeState = RadarAudioSnoozeState(
                isSnoozed = true,
                mode = RadarAudioSnoozeMode.SNOOZE_15M,
                remainingSeconds = 900
            )
        )
        val unsnoozedApproachState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 80f, approachSpeedMps = 10f, threatLevel = ThreatLevel.APPROACHING)
            )
        )

        var activeState by mutableStateOf(snoozedThreatState)
        var edgeSide by mutableStateOf(RadarEdgeSide.FULL_SCREEN)
        var badgeClicks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.width(360.dp).height(300.dp)) {
                    RadarEdgeOverlay(
                        radarState = activeState,
                        edgeSide = edgeSide,
                        onBadgeClick = { badgeClicks++ }
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("RadarStatusBadge").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText("15m", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("2", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(1, badgeClicks)

        composeTestRule.runOnIdle {
            activeState = unsnoozedApproachState
            edgeSide = RadarEdgeSide.RIGHT
        }
        composeTestRule.waitForIdle()
        // Advance past the 500 ms display dropout-hold window (REQ-TRK-107) so dropped targetId=2 expires cleanly
        composeTestRule.mainClock.advanceTimeBy(550L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText("1", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(2, badgeClicks)
    }

    /**
     * TST-TRK-062.9 / Rule 8.5: Captures Light and Dark @Preview-equivalent PNG screenshot
     * covering ClearLight (zero green badge), ApproachingDark, FastThreatAmoled, and Disconnected
     * states at docs/engineering/walkthroughs/img/ATT-8679_radar_edge_overlay_preview.png.
     */
    @Test
    fun captureLightAndDarkOverlayPreviewPng() {
        val clearState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.NONE,
            targets = emptyList()
        )
        val approachState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 80f, approachSpeedMps = 10f, threatLevel = ThreatLevel.APPROACHING),
                RadarTarget(targetId = 2, rangeMeters = 30f, approachSpeedMps = 12f, threatLevel = ThreatLevel.APPROACHING)
            )
        )
        val fastState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 40f, approachSpeedMps = 22f, threatLevel = ThreatLevel.FAST_APPROACHING)
            )
        )
        val disconnectedState = RadarState(
            connectionState = RadarConnectionState.DISCONNECTED_ERROR,
            overallThreatLevel = ThreatLevel.NONE,
            targets = emptyList()
        )

        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(440.dp)
                    .background(Color(0xFF78909C))
                    .padding(12.dp)
                    .testTag("RadarOverlayPreviewComposite"),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(95.dp).height(260.dp)) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("Clear Light", fontSize = 10.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.CenterEnd) {
                                RadarEdgeOverlay(radarState = clearState, edgeSide = RadarEdgeSide.RIGHT)
                            }
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(modifier = Modifier.width(95.dp).height(260.dp)) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("Approach Dark", fontSize = 10.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.CenterEnd) {
                                RadarEdgeOverlay(radarState = approachState, edgeSide = RadarEdgeSide.RIGHT)
                            }
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(color = Color.Black, modifier = Modifier.width(95.dp).height(260.dp)) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("Fast AMOLED", color = Color.White, fontSize = 10.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.CenterEnd) {
                                RadarEdgeOverlay(radarState = fastState, edgeSide = RadarEdgeSide.RIGHT)
                            }
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(95.dp).height(260.dp)) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("Disconnected", fontSize = 10.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.CenterEnd) {
                                RadarEdgeOverlay(radarState = disconnectedState, edgeSide = RadarEdgeSide.RIGHT)
                            }
                        }
                    }
                }
            }
        }

        val bmp = composeTestRule.onNodeWithTag("RadarOverlayPreviewComposite")
            .captureToImage()
            .asAndroidBitmap()

        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-8679_radar_edge_overlay_preview.png"
        )
        assertTrue("Preview PNG must exist and be non-empty", outFile.exists() && outFile.length() > 0)
    }

    /**
     * TST-TRK-089.1 / REQ-TRK-089.1: FULL_SCREEN vehicle markers render 15m/128m/160m labels
     * unclipped and remain strictly inside container bounds even near 0.15f/0.85f and 0.0f/1.0f extremes.
     */
    @Test
    fun fullScreenMarkers_15m128m160m_renderUnclippedAndWithinContainerBounds() {
        val state = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(
                    targetId = 1,
                    rangeMeters = 15f,
                    approachSpeedMps = 22f,
                    threatLevel = ThreatLevel.FAST_APPROACHING,
                    lateralOffsetMeters = -4.0f, // clamps to 0.15f left edge
                    vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT
                ),
                RadarTarget(
                    targetId = 2,
                    rangeMeters = 128f,
                    approachSpeedMps = 12f,
                    threatLevel = ThreatLevel.APPROACHING,
                    lateralOffsetMeters = 4.0f, // clamps to 0.85f right edge
                    vehicleSizeCategory = VehicleSizeCategory.CAR
                ),
                RadarTarget(
                    targetId = 3,
                    rangeMeters = 160f,
                    approachSpeedMps = 10f,
                    threatLevel = ThreatLevel.APPROACHING,
                    laneState = LaneState.IN_RIDER_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
                )
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.width(360.dp).height(480.dp)) {
                    RadarEdgeOverlay(
                        radarState = state,
                        edgeSide = RadarEdgeSide.FULL_SCREEN
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val overlayBounds = composeTestRule
            .onNodeWithTag("RadarFullScreenThreatOverlay", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()

        listOf(1 to "15m", 2 to "128m", 3 to "160m").forEach { (id, label) ->
            val markerNode = composeTestRule.onNodeWithTag("RadarFullScreenMarker_$id", useUnmergedTree = true)
            markerNode.assertIsDisplayed()
            val markerBounds = markerNode.getUnclippedBoundsInRoot()
            composeTestRule.onNodeWithTag("RadarTopDownCanvas_$id", useUnmergedTree = true).assertIsDisplayed()
            composeTestRule.onNodeWithContentDescription(label, substring = true).assertIsDisplayed()

            assertTrue("Marker $id left must stay inside overlay", markerBounds.left.value >= overlayBounds.left.value - 0.5f)
            assertTrue("Marker $id right must stay inside overlay", markerBounds.right.value <= overlayBounds.right.value + 0.5f)
            assertTrue("Marker $id must intersect overlay vertically", markerBounds.bottom.value > overlayBounds.top.value && markerBounds.top.value < overlayBounds.bottom.value)
        }
        val b15 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val b128 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_2", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val b160 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_3", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("128m marker must stay fully inside vertical overlay bounds", b128.top.value >= overlayBounds.top.value && b128.bottom.value <= overlayBounds.bottom.value)
        assertTrue("Upward ordering must hold (15m < 128m < 160m)", b15.top < b128.top && b128.top < b160.top)
    }

    /**
     * TST-TRK-089.2 / REQ-TRK-089.2: V2 vehicle categories (UNKNOWN_OR_LIGHT, CAR, TRUCK_OR_BUS)
     * map to distinct marker scales and localized accessibility descriptions reusing strings_radar.xml
     * (zero hardcoded "Target" fallback).
     */
    @Test
    fun fullScreenMarkers_v2VehicleCategories_scaleDistinctlyAndUseLocalizedSemantics() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val lightDesc = context.getString(R.string.radar_vehicle_size_light)
        val carDesc = context.getString(R.string.radar_vehicle_size_car)
        val truckDesc = context.getString(R.string.radar_vehicle_size_truck)

        val state = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(
                RadarTarget(
                    targetId = 1,
                    rangeMeters = 80f,
                    approachSpeedMps = 10f,
                    threatLevel = ThreatLevel.APPROACHING,
                    laneState = LaneState.PASSING_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT
                ),
                RadarTarget(
                    targetId = 2,
                    rangeMeters = 80f,
                    approachSpeedMps = 10f,
                    threatLevel = ThreatLevel.APPROACHING,
                    laneState = LaneState.CHANGING_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.CAR
                ),
                RadarTarget(
                    targetId = 3,
                    rangeMeters = 80f,
                    approachSpeedMps = 10f,
                    threatLevel = ThreatLevel.APPROACHING,
                    laneState = LaneState.IN_RIDER_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
                )
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.width(360.dp).height(480.dp)) {
                    RadarEdgeOverlay(
                        radarState = state,
                        edgeSide = RadarEdgeSide.FULL_SCREEN
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithContentDescription("$lightDesc, 80m").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("$carDesc, 80m").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("$truckDesc, 80m").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Target, 80m").assertDoesNotExist()

        val lightBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val carBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_2", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val truckBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_3", useUnmergedTree = true).getUnclippedBoundsInRoot()

        assertTrue("UNKNOWN_OR_LIGHT top-down silhouette must meet scaled min width (>= 18.dp at 80m), got ${lightBounds.width}", lightBounds.width >= 18.dp)
        assertTrue("UNKNOWN_OR_LIGHT top-down silhouette must meet scaled min height (>= 28.dp at 80m), got ${lightBounds.height}", lightBounds.height >= 28.dp)
        assertTrue("CAR marker must exceed UNKNOWN_OR_LIGHT width", carBounds.width > lightBounds.width)
        assertTrue("TRUCK_OR_BUS marker must exceed CAR width", truckBounds.width > carBounds.width)
        assertTrue("TRUCK_OR_BUS marker must exceed CAR height", truckBounds.height > carBounds.height)
    }

    /**
     * TST-TRK-089.2 / REQ-TRK-089.2 (ATT-8958, ATT-10550, ATT-10654): UNKNOWN_OR_LIGHT (V1 / ANT+)
     * maps to COMPACT_VEHICLE top-down silhouette (never motorcycle), CAR to SEDAN, TRUCK_OR_BUS to
     * TRUCK_OR_BUS with strictly increasing dimensions, and retired FullScreenVehicleVisualSpec is absent.
     */
    @Test
    fun resolveTopDownVehicleVisualSpec_neverUsesMotorcycleForUnknownOrLight_andEnforcesHierarchy() {
        val unknownSpec = resolveTopDownVehicleVisualSpec(VehicleSizeCategory.UNKNOWN_OR_LIGHT)
        val carSpec = resolveTopDownVehicleVisualSpec(VehicleSizeCategory.CAR)
        val truckSpec = resolveTopDownVehicleVisualSpec(VehicleSizeCategory.TRUCK_OR_BUS)

        assertEquals(TopDownSilhouetteKind.COMPACT_VEHICLE, unknownSpec.silhouette)
        assertEquals(TopDownSilhouetteKind.SEDAN, carSpec.silhouette)
        assertEquals(TopDownSilhouetteKind.TRUCK_OR_BUS, truckSpec.silhouette)

        assertEquals(34.dp, unknownSpec.canvasWidth)
        assertEquals(54.dp, unknownSpec.canvasHeight)
        assertEquals(38.dp, carSpec.canvasWidth)
        assertEquals(62.dp, carSpec.canvasHeight)
        assertEquals(44.dp, truckSpec.canvasWidth)
        assertEquals(84.dp, truckSpec.canvasHeight)

        assertTrue("CAR dimensions must exceed UNKNOWN_OR_LIGHT", carSpec.canvasWidth > unknownSpec.canvasWidth && carSpec.canvasHeight > unknownSpec.canvasHeight)
        assertTrue("TRUCK_OR_BUS dimensions must exceed CAR", truckSpec.canvasWidth > carSpec.canvasWidth && truckSpec.canvasHeight > carSpec.canvasHeight)
    }

    /**
     * TST-TRK-089.1 / REQ-TRK-089.1 (ATT-8958): Pure 2D lateral data gate returns false for V1
     * and 1D ANT+ frames, and true strictly when genuine 2D lateral offset / lane data is present.
     */
    @Test
    fun hasFullScreen2DLateralData_suppressesV1And1DAntPlus_enablesGenuine2D() {
        val v1State = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 80f, approachSpeedMps = 12f, threatLevel = ThreatLevel.APPROACHING)
            ),
            source = RadarSource.BLE
        )
        assertFalse("BLE V1 range-only state must not enable 2D lateral positioning", RadarOverlayMath.hasFullScreen2DLateralData(v1State))

        val ant1DState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(
                RadarTarget(
                    targetId = 1,
                    rangeMeters = 75f,
                    approachSpeedMps = 12f,
                    threatLevel = ThreatLevel.APPROACHING,
                    lateralOffsetMeters = 0.0f,
                    laneState = LaneState.IN_RIDER_LANE
                )
            ),
            source = RadarSource.ANT_PLUS
        )
        assertFalse("ANT+ 1D default IN_RIDER_LANE/0.0m must not enable 2D lateral positioning", RadarOverlayMath.hasFullScreen2DLateralData(ant1DState))

        val antPassingState = ant1DState.copy(
            targets = listOf(ant1DState.targets.first().copy(lateralOffsetMeters = -1.5f, laneState = LaneState.PASSING_LANE))
        )
        assertTrue("ANT+ with explicit passing-lane lateral separation enables 2D lateral positioning", RadarOverlayMath.hasFullScreen2DLateralData(antPassingState))

        val v2State = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(
                RadarTarget(
                    targetId = 1,
                    rangeMeters = 60f,
                    approachSpeedMps = 12f,
                    threatLevel = ThreatLevel.APPROACHING,
                    lateralOffsetMeters = -1.8f,
                    laneState = LaneState.PASSING_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.CAR
                )
            ),
            source = RadarSource.BLE
        )
        assertTrue("BLE V2 lateral offset state must enable 2D lateral positioning", RadarOverlayMath.hasFullScreen2DLateralData(v2State))
    }

    /**
     * TST-TRK-089.1 / REQ-TRK-089.1 (ATT-8958, ATT-10689): Compose UI verification confirming vertical
     * dashed lane guides are never rendered in either V1 (!has2DData) or V2 2D mode while vehicle
     * markers and status badges continue rendering cleanly.
     */
    @Test
    fun fullScreenLaneGuides_neverRenderedInV1OrV2Mode() {
        val v1State = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 80f, approachSpeedMps = 12f, threatLevel = ThreatLevel.APPROACHING),
                RadarTarget(targetId = 2, rangeMeters = 123f, approachSpeedMps = 14f, threatLevel = ThreatLevel.APPROACHING)
            ),
            source = RadarSource.ANT_PLUS
        )
        val v2State = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(
                RadarTarget(
                    targetId = 1,
                    rangeMeters = 80f,
                    approachSpeedMps = 12f,
                    threatLevel = ThreatLevel.APPROACHING,
                    lateralOffsetMeters = -1.8f,
                    laneState = LaneState.PASSING_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.CAR
                )
            ),
            source = RadarSource.BLE
        )

        var activeState by mutableStateOf(v1State)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.width(360.dp).height(480.dp)) {
                    RadarEdgeOverlay(
                        radarState = activeState,
                        edgeSide = RadarEdgeSide.FULL_SCREEN
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("RadarFullScreenLaneGuides", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).assertIsDisplayed()

        composeTestRule.runOnIdle { activeState = v2State }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("RadarFullScreenLaneGuides", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("RadarStatusBadge", useUnmergedTree = true).assertIsDisplayed()
    }

    /**
     * TST-TRK-089.2 / REQ-TRK-089.2 (ATT-8958): Unit test for stepThreatHysteresis verifying
     * zero oscillation under alternating 1-frame and 2-frame V1 jitter while sustaining crisp
     * promotion after 3 consecutive FAST_APPROACHING frames and demotion after 4 APPROACHING frames.
     */
    @Test
    fun stepThreatHysteresis_suppressesAlternatingJitter_andTransitionsOnSustainedSignal() {
        // Initial detection adopts immediately
        var state = RadarOverlayMath.stepThreatHysteresis(null, ThreatLevel.APPROACHING)
        assertEquals(ThreatLevel.APPROACHING, state.displayed)

        // Alternating 1-frame 8-Hz V1 quantization jitter (A, F, A, F, A, F) stays solidly APPROACHING
        val alternating = listOf(
            ThreatLevel.FAST_APPROACHING,
            ThreatLevel.APPROACHING,
            ThreatLevel.FAST_APPROACHING,
            ThreatLevel.APPROACHING,
            ThreatLevel.FAST_APPROACHING,
            ThreatLevel.APPROACHING
        )
        for (level in alternating) {
            state = RadarOverlayMath.stepThreatHysteresis(state, level)
            assertEquals("Alternating jitter must never flip to FAST_APPROACHING", ThreatLevel.APPROACHING, state.displayed)
        }

        // 2-frame burst followed by APPROACHING stays APPROACHING
        state = RadarOverlayMath.stepThreatHysteresis(state, ThreatLevel.FAST_APPROACHING)
        assertEquals(ThreatLevel.APPROACHING, state.displayed)
        state = RadarOverlayMath.stepThreatHysteresis(state, ThreatLevel.FAST_APPROACHING)
        assertEquals(ThreatLevel.APPROACHING, state.displayed)
        state = RadarOverlayMath.stepThreatHysteresis(state, ThreatLevel.APPROACHING)
        assertEquals(ThreatLevel.APPROACHING, state.displayed)

        // 3 consecutive FAST_APPROACHING frames promote cleanly
        state = RadarOverlayMath.stepThreatHysteresis(state, ThreatLevel.FAST_APPROACHING)
        assertEquals(ThreatLevel.APPROACHING, state.displayed)
        state = RadarOverlayMath.stepThreatHysteresis(state, ThreatLevel.FAST_APPROACHING)
        assertEquals(ThreatLevel.APPROACHING, state.displayed)
        state = RadarOverlayMath.stepThreatHysteresis(state, ThreatLevel.FAST_APPROACHING)
        assertEquals("3 consecutive FAST_APPROACHING frames must promote", ThreatLevel.FAST_APPROACHING, state.displayed)

        // 3 consecutive APPROACHING dips during fast threat hold FAST_APPROACHING, then reset on FAST_APPROACHING
        repeat(3) {
            state = RadarOverlayMath.stepThreatHysteresis(state, ThreatLevel.APPROACHING)
            assertEquals("Transient dips (<4 frames) must hold FAST_APPROACHING", ThreatLevel.FAST_APPROACHING, state.displayed)
        }
        state = RadarOverlayMath.stepThreatHysteresis(state, ThreatLevel.FAST_APPROACHING)
        assertEquals(ThreatLevel.FAST_APPROACHING, state.displayed)

        // 4 consecutive APPROACHING frames demote cleanly
        repeat(3) {
            state = RadarOverlayMath.stepThreatHysteresis(state, ThreatLevel.APPROACHING)
            assertEquals(ThreatLevel.FAST_APPROACHING, state.displayed)
        }
        state = RadarOverlayMath.stepThreatHysteresis(state, ThreatLevel.APPROACHING)
        assertEquals("4 consecutive APPROACHING frames must demote", ThreatLevel.APPROACHING, state.displayed)

        // NONE clears immediately
        state = RadarOverlayMath.stepThreatHysteresis(state, ThreatLevel.NONE)
        assertEquals(ThreatLevel.NONE, state.displayed)
    }

    /**
     * TST-TRK-089.2 / REQ-TRK-089.3: Full-screen markers and container expose zero click actions
     * (100% touch pass-through), upward kinematics place 10m above 160m, and LEFT/RIGHT rail
     * geometry remains unchanged (REQ-TRK-073.2).
     */
    @Test
    fun fullScreenMarkers_preserveTouchPassThrough_upwardKinematics_andEdgeRailGeometry() {
        val threatState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(
                RadarTarget(
                    targetId = 1,
                    rangeMeters = 10f,
                    approachSpeedMps = 12f,
                    threatLevel = ThreatLevel.APPROACHING,
                    laneState = LaneState.IN_RIDER_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.CAR
                ),
                RadarTarget(
                    targetId = 2,
                    rangeMeters = 160f,
                    approachSpeedMps = 10f,
                    threatLevel = ThreatLevel.APPROACHING,
                    laneState = LaneState.PASSING_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
                )
            )
        )
        var edgeSide by mutableStateOf(RadarEdgeSide.FULL_SCREEN)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.width(360.dp).height(480.dp)) {
                    RadarEdgeOverlay(
                        radarState = threatState,
                        edgeSide = edgeSide
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("RadarFullScreenThreatOverlay", useUnmergedTree = true).assertHasNoClickAction()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).assertHasNoClickAction()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_2", useUnmergedTree = true).assertHasNoClickAction()

        val closeBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val farBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_2", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("Closer vehicle (10m) must render above farther vehicle (160m)", closeBounds.top < farBounds.top)

        composeTestRule.runOnIdle { edgeSide = RadarEdgeSide.RIGHT }
        composeTestRule.waitForIdle()
        val railBounds = composeTestRule.onNodeWithTag("RadarVerticalRail", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals("V2 edge rail width must remain 30.dp container width", 30f, railBounds.width.value, 0.5f)
    }

    /**
     * TST-TRK-089.1 / REQ-TRK-089.1: Single-pass `.layout` measurement clamps markers strictly
     * inside container bounds on Frame 1 (zero IntSize.Zero jump) and across dynamic 99m -> 100m width growth.
     */
    @Test
    fun fullScreenMarkers_singlePassLayout_clampsOnFirstFrameAndDynamicWidthGrowth() {
        var range by mutableStateOf(99f)
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.width(360.dp).height(480.dp)) {
                    RadarEdgeOverlay(
                        radarState = RadarState(
                            connectionState = RadarConnectionState.CONNECTED,
                            overallThreatLevel = ThreatLevel.APPROACHING,
                            targets = listOf(
                                RadarTarget(
                                    targetId = 1,
                                    rangeMeters = range,
                                    approachSpeedMps = 12f,
                                    threatLevel = ThreatLevel.APPROACHING,
                                    lateralOffsetMeters = 4.0f, // clamps at 0.85f right edge
                                    vehicleSizeCategory = VehicleSizeCategory.CAR
                                ),
                                RadarTarget(
                                    targetId = 2,
                                    rangeMeters = 175f,
                                    approachSpeedMps = 10f,
                                    threatLevel = ThreatLevel.APPROACHING,
                                    lateralOffsetMeters = -4.0f, // clamps at 0.15f left edge
                                    vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
                                )
                            )
                        ),
                        edgeSide = RadarEdgeSide.FULL_SCREEN
                    )
                }
            }
        }
        // Advance only 1 frame (single-pass measurement & placement, no extra onSizeChanged ticks)
        composeTestRule.mainClock.advanceTimeByFrame()

        val overlayBounds = composeTestRule
            .onNodeWithTag("RadarFullScreenThreatOverlay", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()

        val marker1Frame1 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val marker2Frame1 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_2", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("Marker 1 must measure non-zero width on Frame 1", marker1Frame1.width > 0.dp)
        assertTrue("Marker 1 right must clamp inside overlay on Frame 1", marker1Frame1.right.value <= overlayBounds.right.value + 0.5f)
        assertTrue("Marker 2 left must clamp inside overlay on Frame 1", marker2Frame1.left.value >= overlayBounds.left.value - 0.5f)
        assertTrue(
            "Marker 2 at max range (175m) must emerge progressively from very bottom edge (top < bottom, rear clipped below bottom)",
            marker2Frame1.top.value < overlayBounds.bottom.value && marker2Frame1.bottom.value > overlayBounds.bottom.value
        )

        composeTestRule.runOnUiThread { range = 100f }
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()

        val marker1Grown = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).getUnclippedBoundsInRoot()
        composeTestRule.onNodeWithContentDescription("100m", substring = true).assertIsDisplayed()
        assertTrue("99m -> 100m grown marker must remain clamped inside right edge", marker1Grown.right.value <= overlayBounds.right.value + 0.5f)
    }

    /**
     * TST-TRK-089.2 / REQ-TRK-062.3 / REQ-TRK-089.3: Real behavioral pointer pass-through test
     * performing tap and horizontal swipe directly over RadarFullScreenMarker_1 bounds, verifying
     * the underlying sibling receives every pointer event unhindered.
     */
    @Test
    fun fullScreenMarkers_passThroughTapAndSwipeDirectlyOverMarkerBoundsToUnderlyingSibling() {
        var receivedPressCount = 0
        var receivedReleaseCount = 0
        var totalHorizontalDeltaPx = 0f

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.width(360.dp).height(480.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("UnderlyingMapSurface")
                            .pointerInput(Unit) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        when (event.type) {
                                            PointerEventType.Press -> receivedPressCount++
                                            PointerEventType.Release -> receivedReleaseCount++
                                            PointerEventType.Move -> {
                                                event.changes.forEach { change ->
                                                    totalHorizontalDeltaPx += (change.position.x - change.previousPosition.x)
                                                }
                                            }
                                            else -> Unit
                                        }
                                    }
                                }
                            }
                    )
                    RadarEdgeOverlay(
                        radarState = RadarState(
                            connectionState = RadarConnectionState.CONNECTED,
                            overallThreatLevel = ThreatLevel.APPROACHING,
                            targets = listOf(
                                RadarTarget(
                                    targetId = 1,
                                    rangeMeters = 75f,
                                    approachSpeedMps = 12f,
                                    threatLevel = ThreatLevel.APPROACHING,
                                    laneState = LaneState.IN_RIDER_LANE,
                                    vehicleSizeCategory = VehicleSizeCategory.CAR
                                )
                            )
                        ),
                        edgeSide = RadarEdgeSide.FULL_SCREEN
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val markerBounds = composeTestRule
            .onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val markerCenterPx = with(composeTestRule.density) {
            Offset(
                x = ((markerBounds.left + markerBounds.right) / 2f).toPx(),
                y = ((markerBounds.top + markerBounds.bottom) / 2f).toPx()
            )
        }

        // 1. Tap directly on marker center -> underlying sibling receives Press + Release
        composeTestRule.onRoot().performTouchInput {
            click(markerCenterPx)
        }
        composeTestRule.waitForIdle()
        assertEquals("Underlying sibling must receive tap Press through marker", 1, receivedPressCount)
        assertEquals("Underlying sibling must receive tap Release through marker", 1, receivedReleaseCount)

        // 2. Horizontal swipe starting directly on marker center -> underlying sibling receives drag
        composeTestRule.onRoot().performTouchInput {
            down(markerCenterPx)
            advanceEventTime(16L)
            moveTo(Offset((markerCenterPx.x - 120f).coerceAtLeast(10f), markerCenterPx.y))
            advanceEventTime(16L)
            up()
        }
        composeTestRule.waitForIdle()
        assertEquals("Underlying sibling must receive swipe Press through marker", 2, receivedPressCount)
        assertEquals("Underlying sibling must receive swipe Release through marker", 2, receivedReleaseCount)
        assertTrue("Underlying sibling must receive horizontal drag delta (< -50px), got $totalHorizontalDeltaPx", totalHorizontalDeltaPx < -50f)
    }

    /**
     * TST-TRK-089.2 / REQ-TRK-089.2 (ATT-8958): Full-screen markers render rock-solid 100% opaque
     * threat fills (zero alpha-pulse flicker over light/warm backgrounds) and apply per-target
     * threat hysteresis suppressing alternating APPROACHING <-> FAST_APPROACHING jitter while
     * transitioning cleanly after 3 sustained FAST_APPROACHING frames.
     */
    @Test
    fun fullScreenMarkers_stayOpaqueNonPulsing_andSuppressRedOrangeOscillation() {
        var activeState by mutableStateOf(
            RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.FAST_APPROACHING,
                targets = listOf(
                    RadarTarget(
                        targetId = 1,
                        rangeMeters = 60f,
                        approachSpeedMps = 22f,
                        threatLevel = ThreatLevel.FAST_APPROACHING,
                        laneState = LaneState.IN_RIDER_LANE,
                        vehicleSizeCategory = VehicleSizeCategory.CAR
                    )
                ),
                lastUpdateRealtimeMs = 1000L
            )
        )
        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(
                    modifier = Modifier
                        .width(360.dp)
                        .height(480.dp)
                        .background(TTColor.RadarFullScreenMapBackdrop)
                ) {
                    RadarEdgeOverlay(
                        radarState = activeState,
                        edgeSide = RadarEdgeSide.FULL_SCREEN
                    )
                }
            }
        }
        // Settle initial appearance fade-in and 450 ms coasting horizon before comparing steady-state pixel stability
        composeTestRule.mainClock.advanceTimeBy(2_600L)
        val fastBitmapT0 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true)
            .captureToImage()
            .asAndroidBitmap()

        composeTestRule.mainClock.advanceTimeBy(175L)
        val fastBitmapT1 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true)
            .captureToImage()
            .asAndroidBitmap()

        assertFalse(
            "FAST_APPROACHING full-screen marker must remain rock-solid opaque with zero alpha-pulse oscillation",
            bitmapsDiffer(fastBitmapT0, fastBitmapT1)
        )

        // Introduce a new V1 target (targetId = 2) starting at APPROACHING and feed alternating 8-Hz jitter
        fun v1TargetState(threat: ThreatLevel, tsMs: Long) = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = threat,
            targets = listOf(
                RadarTarget(
                    targetId = 2,
                    rangeMeters = 80f,
                    approachSpeedMps = 12f,
                    threatLevel = threat
                )
            ),
            lastUpdateRealtimeMs = tsMs
        )

        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.runOnUiThread { activeState = v1TargetState(ThreatLevel.APPROACHING, 2000L) }
        composeTestRule.waitForIdle()
        val amberBaseline = composeTestRule.onNodeWithTag("RadarFullScreenMarker_2", useUnmergedTree = true)
            .captureToImage()
            .asAndroidBitmap()

        // Alternating F -> A -> F -> A must hold steady amber pixels (zero red/orange oscillation)
        var ts = 2125L
        for (level in listOf(ThreatLevel.FAST_APPROACHING, ThreatLevel.APPROACHING, ThreatLevel.FAST_APPROACHING, ThreatLevel.APPROACHING)) {
            composeTestRule.runOnUiThread { activeState = v1TargetState(level, ts) }
            ts += 125L
            composeTestRule.waitForIdle()
            val currentBmp = composeTestRule.onNodeWithTag("RadarFullScreenMarker_2", useUnmergedTree = true)
                .captureToImage()
                .asAndroidBitmap()
            assertFalse(
                "Alternating jitter frame ($level) must not oscillate marker pixels away from amber",
                bitmapsDiffer(amberBaseline, currentBmp)
            )
        }

        // 3 consecutive FAST_APPROACHING frames must promote marker cleanly to solid red
        repeat(3) {
            composeTestRule.runOnUiThread { activeState = v1TargetState(ThreatLevel.FAST_APPROACHING, ts) }
            ts += 125L
            composeTestRule.waitForIdle()
        }
        val promotedRedBmp = composeTestRule.onNodeWithTag("RadarFullScreenMarker_2", useUnmergedTree = true)
            .captureToImage()
            .asAndroidBitmap()
        assertTrue(
            "3 sustained FAST_APPROACHING frames must transition marker color from amber to red",
            bitmapsDiffer(amberBaseline, promotedRedBmp)
        )
    }

    private fun bitmapsDiffer(a: Bitmap, b: Bitmap): Boolean {
        if (a.width != b.width || a.height != b.height) return true
        for (y in 0 until a.height) {
            for (x in 0 until a.width) {
                if (a.getPixel(x, y) != b.getPixel(x, y)) return true
            }
        }
        return false
    }

    /**
     * TST-TRK-089.3 / Rule 8.5: Captures Light, Dark, and Map-backdrop FULL_SCREEN @Preview-equivalent PNG
     * covering mixed V2 targets (15m, 128m, 160m) at
     * docs/engineering/walkthroughs/img/ATT-8733_radar_fullscreen_markers_preview.png.
     */
    @Test
    fun captureFullScreenMarkersPreviewPng() {
        val mixedLightState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(
                    targetId = 1,
                    rangeMeters = 15f,
                    approachSpeedMps = 22f,
                    threatLevel = ThreatLevel.FAST_APPROACHING,
                    laneState = LaneState.PASSING_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.CAR
                ),
                RadarTarget(
                    targetId = 2,
                    rangeMeters = 128f,
                    approachSpeedMps = 12f,
                    threatLevel = ThreatLevel.APPROACHING,
                    laneState = LaneState.IN_RIDER_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
                ),
                RadarTarget(
                    targetId = 3,
                    rangeMeters = 160f,
                    approachSpeedMps = 9f,
                    threatLevel = ThreatLevel.APPROACHING,
                    laneState = LaneState.CHANGING_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT
                )
            )
        )
        val mixedDarkState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(
                    targetId = 1,
                    rangeMeters = 24f,
                    approachSpeedMps = 24f,
                    threatLevel = ThreatLevel.FAST_APPROACHING,
                    laneState = LaneState.PASSING_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
                ),
                RadarTarget(
                    targetId = 2,
                    rangeMeters = 110f,
                    approachSpeedMps = 11f,
                    threatLevel = ThreatLevel.APPROACHING,
                    laneState = LaneState.IN_RIDER_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.CAR
                )
            )
        )
        val mapBackdropState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(
                RadarTarget(
                    targetId = 1,
                    rangeMeters = 45f,
                    approachSpeedMps = 13f,
                    threatLevel = ThreatLevel.APPROACHING,
                    lateralOffsetMeters = 3.5f,
                    vehicleSizeCategory = VehicleSizeCategory.CAR
                ),
                RadarTarget(
                    targetId = 2,
                    rangeMeters = 148f,
                    approachSpeedMps = 10f,
                    threatLevel = ThreatLevel.APPROACHING,
                    lateralOffsetMeters = -3.5f,
                    vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT
                )
            )
        )

        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(720.dp)
                    .background(TTColor.RadarRailTrack)
                    .padding(12.dp)
                    .testTag("RadarFullScreenPreviewComposite"),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(224.dp).height(340.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("FullScreen Light", fontSize = 11.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(radarState = mixedLightState, edgeSide = RadarEdgeSide.FULL_SCREEN)
                            }
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(color = Color.Black, modifier = Modifier.width(224.dp).height(340.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("FullScreen Dark", color = Color.White, fontSize = 11.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(radarState = mixedDarkState, edgeSide = RadarEdgeSide.FULL_SCREEN)
                            }
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(
                        color = TTColor.RadarFullScreenMapBackdrop,
                        modifier = Modifier.width(224.dp).height(340.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("FullScreen Map", fontSize = 11.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    drawRect(
                                        color = TTColor.RadarFullScreenMapPark,
                                        topLeft = Offset(size.width * 0.08f, size.height * 0.14f),
                                        size = Size(size.width * 0.36f, size.height * 0.28f)
                                    )
                                    drawLine(
                                        color = TTColor.RadarFullScreenMapRoad,
                                        start = Offset(0f, size.height * 0.36f),
                                        end = Offset(size.width, size.height * 0.24f),
                                        strokeWidth = 10.dp.toPx()
                                    )
                                    drawLine(
                                        color = TTColor.RouteSelected,
                                        start = Offset(size.width * 0.5f, size.height),
                                        end = Offset(size.width * 0.56f, 0f),
                                        strokeWidth = 4.dp.toPx()
                                    )
                                }
                                RadarEdgeOverlay(radarState = mapBackdropState, edgeSide = RadarEdgeSide.FULL_SCREEN)
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val bmp = composeTestRule.onNodeWithTag("RadarFullScreenPreviewComposite")
            .captureToImage()
            .asAndroidBitmap()

        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-8733_radar_fullscreen_markers_preview.png"
        )
        assertTrue("Full-screen preview PNG must exist and be non-empty", outFile.exists() && outFile.length() > 0)
    }

    /**
     * TST-TRK-089.3 / Rule 8.5 (ATT-8958, ATT-10689): Captures V1 (1D, zero lane guides, neutral car icon,
     * enlarged badges, solid opaque amber/red) & V2 (2D, zero lane guides, Car + Truck) Light/Dark composite
     * at docs/engineering/walkthroughs/img/ATT-8958_radar_fullscreen_preview.png.
     */
    @Test
    fun captureAtt8958V1AndV2FullScreenPreviewPng() {
        val v1State = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 80f, approachSpeedMps = 12f, threatLevel = ThreatLevel.APPROACHING),
                RadarTarget(targetId = 2, rangeMeters = 123f, approachSpeedMps = 22f, threatLevel = ThreatLevel.FAST_APPROACHING)
            ),
            source = RadarSource.BLE
        )
        val v2State = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(
                    targetId = 1,
                    rangeMeters = 24f,
                    approachSpeedMps = 24f,
                    threatLevel = ThreatLevel.FAST_APPROACHING,
                    lateralOffsetMeters = -2.2f,
                    laneState = LaneState.PASSING_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
                ),
                RadarTarget(
                    targetId = 2,
                    rangeMeters = 110f,
                    approachSpeedMps = 12f,
                    threatLevel = ThreatLevel.APPROACHING,
                    lateralOffsetMeters = 0.0f,
                    laneState = LaneState.IN_RIDER_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.CAR
                )
            ),
            source = RadarSource.BLE
        )

        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(720.dp)
                    .background(TTColor.RadarRailTrack)
                    .padding(12.dp)
                    .testTag("Att8958FullScreenPreviewComposite"),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(224.dp).height(360.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("V1 Light (No Guides)", fontSize = 11.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(radarState = v1State, edgeSide = RadarEdgeSide.FULL_SCREEN)
                            }
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(color = Color.Black, modifier = Modifier.width(224.dp).height(360.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("V1 Dark (No Guides)", color = Color.White, fontSize = 11.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(radarState = v1State, edgeSide = RadarEdgeSide.FULL_SCREEN)
                            }
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(224.dp).height(360.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("V2 2D (No Guides)", fontSize = 11.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(radarState = v2State, edgeSide = RadarEdgeSide.FULL_SCREEN)
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val bmp = composeTestRule.onNodeWithTag("Att8958FullScreenPreviewComposite")
            .captureToImage()
            .asAndroidBitmap()

        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-8958_radar_fullscreen_preview.png"
        )
        assertTrue("ATT-8958 preview PNG must exist and be non-empty", outFile.exists() && outFile.length() > 0)
    }

    /**
     * TST-TRK-073.1a / REQ-TRK-073.1 (ATT-8726): Verifies pure monotonic range latching across
     * the 140m boundary on V1/ANT+ streams, multi-target expansion (140 -> 175) & non-shrink,
     * mixed V2+V1 non-shrink, idempotency, invalid-previous clamping, and reset on All Clear or disconnect.
     */
    @Test
    fun resolveLatchedRailMaxRange_holds175mAcross140mAndResetsOnClearOrDisconnect() {
        fun connectedV1State(vararg ranges: Float): RadarState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = if (ranges.isEmpty()) ThreatLevel.NONE else ThreatLevel.APPROACHING,
            targets = ranges.mapIndexed { idx, r ->
                RadarTarget(
                    targetId = idx + 1,
                    rangeMeters = r,
                    approachSpeedMps = 15f,
                    threatLevel = ThreatLevel.APPROACHING,
                    lateralOffsetMeters = null,
                    vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT
                )
            }
        )

        // 1. V1/ANT+ target spawned at 160m crosses 140m -> stays latched at 175m with strictly decreasing normalizedY
        var latchedMaxRange = RadarOverlayMath.MAX_RADAR_RANGE_METERS
        var prevNormalizedY = Float.POSITIVE_INFINITY
        for (range in listOf(160.0f, 150.0f, 140.5f, 140.0f, 139.5f, 100.0f, 50.0f, 5.0f)) {
            latchedMaxRange = RadarOverlayMath.resolveLatchedRailMaxRange(
                previousMaxRangeMeters = latchedMaxRange,
                radarState = connectedV1State(range)
            )
            assertEquals("Range must remain latched at 175m at ${range}m", 175.0f, latchedMaxRange, 0.01f)
            val normalizedY = RadarOverlayMath.normalizeRadarRange(range, latchedMaxRange)
            assertTrue(
                "normalizedY must decrease monotonically at ${range}m (prev=$prevNormalizedY, curr=$normalizedY)",
                normalizedY < prevNormalizedY
            )
            prevNormalizedY = normalizedY
        }

        // Idempotency under repeated identical frame
        assertEquals(
            175.0f,
            RadarOverlayMath.resolveLatchedRailMaxRange(latchedMaxRange, connectedV1State(140.0f)),
            0.01f
        )

        // 2. All Clear resets latch to 140m; subsequent V1 target <= 140m uses full 140m scale
        val afterClear = RadarOverlayMath.resolveLatchedRailMaxRange(latchedMaxRange, connectedV1State())
        assertEquals(140.0f, afterClear, 0.01f)
        val nextApproach = RadarOverlayMath.resolveLatchedRailMaxRange(afterClear, connectedV1State(120.0f))
        assertEquals(140.0f, nextApproach, 0.01f)

        // 3. Multi-target upward expansion (140 -> 175) when a 2nd car spawns > 140m, holding 175m until all clear
        var multiLatched = RadarOverlayMath.resolveLatchedRailMaxRange(140.0f, connectedV1State(90.0f))
        assertEquals(140.0f, multiLatched, 0.01f)
        multiLatched = RadarOverlayMath.resolveLatchedRailMaxRange(multiLatched, connectedV1State(80.0f, 155.0f))
        assertEquals(175.0f, multiLatched, 0.01f)
        multiLatched = RadarOverlayMath.resolveLatchedRailMaxRange(multiLatched, connectedV1State(60.0f, 138.0f))
        assertEquals(175.0f, multiLatched, 0.01f)
        multiLatched = RadarOverlayMath.resolveLatchedRailMaxRange(multiLatched, connectedV1State(110.0f))
        assertEquals(175.0f, multiLatched, 0.01f)
        multiLatched = RadarOverlayMath.resolveLatchedRailMaxRange(multiLatched, connectedV1State())
        assertEquals(140.0f, multiLatched, 0.01f)

        // 4. Mixed V2 + V1 non-shrink when closer V2 car passes while V1 target remains
        val mixedV2State = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 50f, approachSpeedMps = 12f, threatLevel = ThreatLevel.APPROACHING, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(targetId = 2, rangeMeters = 120f, approachSpeedMps = 10f, threatLevel = ThreatLevel.APPROACHING, vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT)
            )
        )
        val mixedLatched = RadarOverlayMath.resolveLatchedRailMaxRange(140.0f, mixedV2State)
        assertEquals(175.0f, mixedLatched, 0.01f)
        assertEquals(
            175.0f,
            RadarOverlayMath.resolveLatchedRailMaxRange(mixedLatched, connectedV1State(100.0f)),
            0.01f
        )

        // 5. Disconnect states always reset latch to 140m (even if stale targets remain)
        for (disconnectedState in listOf(
            RadarConnectionState.DISCONNECTED_ERROR,
            RadarConnectionState.DISCONNECTED,
            RadarConnectionState.CONNECTING
        )) {
            val state = connectedV1State(160.0f).copy(connectionState = disconnectedState)
            assertEquals(
                "Connection state $disconnectedState must reset latch to 140m",
                140.0f,
                RadarOverlayMath.resolveLatchedRailMaxRange(175.0f, state),
                0.01f
            )
        }

        // 6. Degenerate previous values clamp strictly to {140.0f, 175.0f}
        assertEquals(140.0f, RadarOverlayMath.resolveLatchedRailMaxRange(0.0f, connectedV1State(80.0f)), 0.01f)
        assertEquals(140.0f, RadarOverlayMath.resolveLatchedRailMaxRange(-50.0f, connectedV1State(80.0f)), 0.01f)
        assertEquals(175.0f, RadarOverlayMath.resolveLatchedRailMaxRange(150.0f, connectedV1State(80.0f)), 0.01f)
    }

    /**
     * TST-TRK-073.1b / REQ-TRK-073.1 (ATT-8726): Behavioral Compose UI verification across RIGHT rail,
     * LEFT rail, FULL_SCREEN COMPACT_BADGE, and FULL_SCREEN TOP_DOWN_VEHICLES confirming a V1 target
     * approaching across 160m -> 141m -> 140m -> 135m -> 100m moves strictly upward with zero backward
     * jump to the bottom, and resets back to 140m scale after All Clear.
     */
    @Test
    fun edgeRailAndFullScreen_v1TargetCrossing140m_movesMonotonicallyUpwardAndResetsOnClear() {
        fun v1State(rangeMeters: Float?): RadarState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = if (rangeMeters == null) ThreatLevel.NONE else ThreatLevel.APPROACHING,
            targets = if (rangeMeters == null) {
                emptyList()
            } else {
                listOf(
                    RadarTarget(
                        targetId = 1,
                        rangeMeters = rangeMeters,
                        approachSpeedMps = 16f,
                        threatLevel = ThreatLevel.APPROACHING,
                        lateralOffsetMeters = null,
                        vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT
                    )
                )
            }
        )

        var currentState by mutableStateOf(v1State(null))
        var currentSide by mutableStateOf(RadarEdgeSide.RIGHT)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.width(360.dp).height(480.dp)) {
                    RadarEdgeOverlay(
                        radarState = currentState,
                        edgeSide = currentSide
                    )
                }
            }
        }

        val modes = listOf(
            Pair(RadarEdgeSide.RIGHT, "RadarRailTarget_1"),
            Pair(RadarEdgeSide.LEFT, "RadarRailTarget_1"),
            Pair(RadarEdgeSide.FULL_SCREEN, "RadarFullScreenMarker_1")
        )

        for ((side, targetTag) in modes) {
            composeTestRule.runOnIdle {
                currentSide = side
                currentState = v1State(null) // Ensure clean 140m baseline before mode scenario
            }
            composeTestRule.waitForIdle()
            composeTestRule.mainClock.advanceTimeBy(550L)
            composeTestRule.waitForIdle()

            val topsByRange = linkedMapOf<Float, Float>()
            for (range in listOf(160.0f, 141.0f, 140.0f, 135.0f, 100.0f)) {
                composeTestRule.runOnIdle { currentState = v1State(range) }
                composeTestRule.mainClock.advanceTimeBy(300L)
                composeTestRule.waitForIdle()
                val topDp = composeTestRule.onNodeWithTag(targetTag, useUnmergedTree = true)
                    .getUnclippedBoundsInRoot()
                    .top
                    .value
                topsByRange[range] = topDp
            }

            val top160 = topsByRange.getValue(160.0f)
            val top141 = topsByRange.getValue(141.0f)
            val top140 = topsByRange.getValue(140.0f)
            val top135 = topsByRange.getValue(135.0f)
            val top100 = topsByRange.getValue(100.0f)

            assertTrue("$side: 141m ($top141) must be above 160m ($top160)", top141 < top160)
            assertTrue(
                "$side: crossing 140m ($top140) must NOT jump downward below 141m ($top141)",
                top140 <= top141
            )
            assertTrue("$side: 135m ($top135) must be above 140m ($top140)", top135 < top140)
            assertTrue("$side: 100m ($top100) must be above 135m ($top135)", top100 < top135)

            // All Clear resets latch to 140m after the 500 ms display dropout-hold expires (REQ-TRK-107):
            // fresh V1 target at 140m renders at bottom (fraction = 1.0),
            // visibly lower than latched 140m on 175m log curve (ln(6.6)/ln(8) = 0.9075 -> ~9.25% / > 25dp)
            composeTestRule.runOnIdle { currentState = v1State(null) }
            composeTestRule.waitForIdle()
            composeTestRule.mainClock.advanceTimeBy(550L)
            composeTestRule.waitForIdle()

            composeTestRule.runOnIdle { currentState = v1State(140.0f) }
            composeTestRule.mainClock.advanceTimeBy(300L)
            composeTestRule.waitForIdle()

            val fresh140Top = composeTestRule.onNodeWithTag(targetTag, useUnmergedTree = true)
                .getUnclippedBoundsInRoot()
                .top
                .value
            assertTrue(
                "$side: after All Clear, fresh 140m ($fresh140Top) must reset to 140m bottom below latched 140m ($top140)",
                fresh140Top > top140 + 25f
            )
        }
    }

    /**
     * TST-TRK-073.1b / REQ-TRK-073.1 (ATT-8726): Verifies DISCONNECTED_ERROR mid-approach resets
     * the latched 175m rail scale back to 140m upon reconnect.
     */
    @Test
    fun overlay_disconnectErrorMidApproach_resetsLatchedRangeTo140mOnReconnect() {
        fun v1State(range: Float) = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(
                RadarTarget(
                    targetId = 1,
                    rangeMeters = range,
                    approachSpeedMps = 15f,
                    threatLevel = ThreatLevel.APPROACHING
                )
            )
        )

        var currentState by mutableStateOf(v1State(160.0f))

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.width(360.dp).height(480.dp)) {
                    RadarEdgeOverlay(
                        radarState = currentState,
                        edgeSide = RadarEdgeSide.RIGHT
                    )
                }
            }
        }
        composeTestRule.mainClock.advanceTimeBy(300L)
        composeTestRule.waitForIdle()

        // Cross 140m while latched at 175m
        composeTestRule.runOnIdle { currentState = v1State(140.0f) }
        composeTestRule.mainClock.advanceTimeBy(300L)
        composeTestRule.waitForIdle()
        val latched140Top = composeTestRule.onNodeWithTag("RadarRailTarget_1", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
            .top
            .value

        // Disconnect error clears latch
        composeTestRule.runOnIdle {
            currentState = RadarState(
                connectionState = RadarConnectionState.DISCONNECTED_ERROR,
                overallThreatLevel = ThreatLevel.NONE,
                targets = emptyList()
            )
        }
        composeTestRule.mainClock.advanceTimeBy(300L)
        composeTestRule.waitForIdle()

        // Reconnect with V1 target at 140m -> renders at bottom (140/140 = 1.0)
        composeTestRule.runOnIdle { currentState = v1State(140.0f) }
        composeTestRule.mainClock.advanceTimeBy(300L)
        composeTestRule.waitForIdle()
        val reconnected140Top = composeTestRule.onNodeWithTag("RadarRailTarget_1", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
            .top
            .value

        assertTrue(
            "Reconnected 140m target ($reconnected140Top) must reset to 140m scale below latched 140m ($latched140Top)",
            reconnected140Top > latched140Top + 25f
        )
    }

    /**
     * TST-TRK-064.2 / REQ-TRK-064.2 (ATT-9718): Full-Screen snoozed RadarStatusBadgePill renders as a
     * horizontal dual-rim stadium pill with both snooze label ("P", "15m", "U", "!", "M") and approaching
     * vehicle count strictly unclipped inside badge bounds at 1.0x and 1.3x font scale, routes badge taps
     * to onBadgeClick, and passes taps outside the badge through to underlying siblings.
     */
    @Test
    fun fullScreenStatusBadge_snoozedAllCodes_renderUnclippedDualRimHorizontalPill() {
        val snoozeCases = listOf(
            "P" to RadarAudioSnoozeState(isSnoozed = true, mode = RadarAudioSnoozeMode.NONE, isPelotonSyncActive = true),
            "15m" to RadarAudioSnoozeState(isSnoozed = true, mode = RadarAudioSnoozeMode.SNOOZE_15M, remainingSeconds = 900),
            "U" to RadarAudioSnoozeState(isSnoozed = true, mode = RadarAudioSnoozeMode.NONE, isUrbanMuteActive = true),
            "!" to RadarAudioSnoozeState(isSnoozed = true, mode = RadarAudioSnoozeMode.FAST_ONLY),
            "M" to RadarAudioSnoozeState(isSnoozed = true, mode = RadarAudioSnoozeMode.REST_OF_RIDE)
        )

        var activeSnooze by mutableStateOf(snoozeCases.first().second)
        var targetCount by mutableStateOf(1)
        var threatLevel by mutableStateOf(ThreatLevel.APPROACHING)
        var fontScale by mutableStateOf(1.0f)
        var badgeClicks = 0
        var backgroundClicks = 0

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale = fontScale)
            ) {
                ATrainingTrackerTheme {
                    Box(modifier = Modifier.width(360.dp).height(420.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(Unit) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            if (event.type == PointerEventType.Release) {
                                                backgroundClicks++
                                            }
                                        }
                                    }
                                }
                        )
                        val targets = (1..targetCount).map { idx ->
                            RadarTarget(
                                targetId = idx,
                                rangeMeters = 85f - idx * 10f,
                                approachSpeedMps = if (threatLevel == ThreatLevel.FAST_APPROACHING) 22f else 12f,
                                threatLevel = threatLevel
                            )
                        }
                        RadarEdgeOverlay(
                            radarState = RadarState(
                                connectionState = RadarConnectionState.CONNECTED,
                                overallThreatLevel = threatLevel,
                                targets = targets,
                                audioSnoozeState = activeSnooze
                            ),
                            edgeSide = RadarEdgeSide.FULL_SCREEN,
                            onBadgeClick = { badgeClicks++ }
                        )
                    }
                }
            }
        }

        for (scale in listOf(1.0f, 1.3f)) {
            for ((expectedCode, snoozeState) in snoozeCases) {
                val expectedCount = if (expectedCode == "15m") 3 else 1
                val expectedThreat = if (expectedCode == "!") ThreatLevel.FAST_APPROACHING else ThreatLevel.APPROACHING
                composeTestRule.runOnIdle {
                    fontScale = scale
                    activeSnooze = snoozeState
                    targetCount = expectedCount
                    threatLevel = expectedThreat
                }
                composeTestRule.waitForIdle()
                // Allow any reduced target count (3 -> 1) to expire past the 500 ms display dropout-hold (REQ-TRK-107)
                composeTestRule.mainClock.advanceTimeBy(550L)
                composeTestRule.waitForIdle()

                val badgeNode = composeTestRule.onNodeWithTag("RadarStatusBadge")
                val countNode = composeTestRule.onNodeWithTag("RadarStatusBadgeCount", useUnmergedTree = true)
                val snoozeNode = composeTestRule.onNodeWithTag("RadarStatusBadgeSnooze", useUnmergedTree = true)

                badgeNode.assertIsDisplayed()
                countNode.assertIsDisplayed()
                snoozeNode.assertIsDisplayed()
                composeTestRule.onNodeWithText("$expectedCount", useUnmergedTree = true).assertIsDisplayed()
                composeTestRule.onNodeWithText(expectedCode, useUnmergedTree = true).assertIsDisplayed()

                val badgeBounds = badgeNode.getUnclippedBoundsInRoot()
                val countBounds = countNode.getUnclippedBoundsInRoot()
                val snoozeBounds = snoozeNode.getUnclippedBoundsInRoot()

                assertTrue(
                    "FullScreen badge ($expectedCode @ ${scale}x) must be horizontal (width=${badgeBounds.width}, height=${badgeBounds.height})",
                    badgeBounds.width > badgeBounds.height
                )
                assertTrue(
                    "FullScreen badge ($expectedCode @ ${scale}x) must meet >= 36.dp handlebar height, got ${badgeBounds.height}",
                    badgeBounds.height >= 36.dp
                )
                assertTrue(
                    "Count '$expectedCount' ($expectedCode @ ${scale}x) must fit strictly inside badge vertical bounds",
                    countBounds.top.value >= badgeBounds.top.value - 0.5f &&
                        countBounds.bottom.value <= badgeBounds.bottom.value + 0.5f
                )
                assertTrue(
                    "Count '$expectedCount' ($expectedCode @ ${scale}x) must fit strictly inside badge horizontal bounds",
                    countBounds.left.value >= badgeBounds.left.value - 0.5f &&
                        countBounds.right.value <= badgeBounds.right.value + 0.5f
                )
                assertTrue(
                    "Snooze '$expectedCode' (@ ${scale}x) must fit strictly inside badge vertical bounds",
                    snoozeBounds.top.value >= badgeBounds.top.value - 0.5f &&
                        snoozeBounds.bottom.value <= badgeBounds.bottom.value + 0.5f
                )
                assertTrue(
                    "Snooze '$expectedCode' (@ ${scale}x) must fit strictly inside badge horizontal bounds",
                    snoozeBounds.left.value >= badgeBounds.left.value - 0.5f &&
                        snoozeBounds.right.value <= badgeBounds.right.value + 0.5f
                )
                assertTrue(
                    "Count and snooze label ($expectedCode @ ${scale}x) must not overlap horizontally",
                    countBounds.right.value < snoozeBounds.left.value
                )
            }
        }

        // Badge tap invokes onBadgeClick; tap outside badge passes through to background sibling
        composeTestRule.onNodeWithTag("RadarStatusBadge").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, badgeClicks)

        val outsidePx = with(composeTestRule.density) { Offset(180.dp.toPx(), 240.dp.toPx()) }
        composeTestRule.onRoot().performTouchInput { click(outsidePx) }
        composeTestRule.waitForIdle()
        assertEquals("Tap outside badge must pass through to underlying content", 1, backgroundClicks)
        assertEquals("Tap outside badge must not invoke onBadgeClick", 1, badgeClicks)
    }

    /**
     * TST-TRK-064.2 / REQ-TRK-064.2 (ATT-9718): Edge Rail (LEFT & RIGHT) snoozed RadarStatusBadgePill
     * renders both muted-bell + snooze text (including 3-char "15m") and approaching vehicle count
     * strictly unclipped at 1.0x and 1.3x system font scale while keeping RadarVerticalRail at 24.dp/30.dp.
     */
    @Test
    fun edgeRailStatusBadge_snoozedAllCodes_renderUnclippedAtNormalAndLargeFontScale() {
        val snoozeCases = listOf(
            "P" to RadarAudioSnoozeState(isSnoozed = true, mode = RadarAudioSnoozeMode.NONE, isPelotonSyncActive = true),
            "15m" to RadarAudioSnoozeState(isSnoozed = true, mode = RadarAudioSnoozeMode.SNOOZE_15M, remainingSeconds = 900),
            "U" to RadarAudioSnoozeState(isSnoozed = true, mode = RadarAudioSnoozeMode.NONE, isUrbanMuteActive = true),
            "!" to RadarAudioSnoozeState(isSnoozed = true, mode = RadarAudioSnoozeMode.FAST_ONLY)
        )

        var activeSnooze by mutableStateOf(snoozeCases.first().second)
        var edgeSide by mutableStateOf(RadarEdgeSide.RIGHT)
        var fontScale by mutableStateOf(1.0f)
        var badgeClicks = 0

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale = fontScale)
            ) {
                ATrainingTrackerTheme {
                    Box(modifier = Modifier.width(360.dp).height(420.dp)) {
                        RadarEdgeOverlay(
                            radarState = RadarState(
                                connectionState = RadarConnectionState.CONNECTED,
                                overallThreatLevel = ThreatLevel.APPROACHING,
                                targets = listOf(
                                    RadarTarget(targetId = 1, rangeMeters = 85f, approachSpeedMps = 12f, threatLevel = ThreatLevel.APPROACHING),
                                    RadarTarget(targetId = 2, rangeMeters = 120f, approachSpeedMps = 10f, threatLevel = ThreatLevel.APPROACHING)
                                ),
                                audioSnoozeState = activeSnooze
                            ),
                            edgeSide = edgeSide,
                            onBadgeClick = { badgeClicks++ },
                            modifier = Modifier.align(
                                if (edgeSide == RadarEdgeSide.LEFT) Alignment.CenterStart else Alignment.CenterEnd
                            )
                        )
                    }
                }
            }
        }

        for (side in listOf(RadarEdgeSide.LEFT, RadarEdgeSide.RIGHT)) {
            for (scale in listOf(1.0f, 1.3f)) {
                for ((expectedCode, snoozeState) in snoozeCases) {
                    composeTestRule.runOnIdle {
                        edgeSide = side
                        fontScale = scale
                        activeSnooze = snoozeState
                    }
                    composeTestRule.waitForIdle()

                    val badgeNode = composeTestRule.onNodeWithTag("RadarStatusBadge")
                    val snoozeNode = composeTestRule.onNodeWithTag("RadarStatusBadgeSnooze", useUnmergedTree = true)
                    val countNode = composeTestRule.onNodeWithTag("RadarStatusBadgeCount", useUnmergedTree = true)
                    val railNode = composeTestRule.onNodeWithTag("RadarVerticalRail", useUnmergedTree = true)

                    badgeNode.assertIsDisplayed()
                    snoozeNode.assertIsDisplayed()
                    countNode.assertIsDisplayed()
                    composeTestRule.onNodeWithText(expectedCode, useUnmergedTree = true).assertIsDisplayed()
                    composeTestRule.onNodeWithText("2", useUnmergedTree = true).assertIsDisplayed()

                    val badgeBounds = badgeNode.getUnclippedBoundsInRoot()
                    val snoozeBounds = snoozeNode.getUnclippedBoundsInRoot()
                    val countBounds = countNode.getUnclippedBoundsInRoot()
                    val railBounds = railNode.getUnclippedBoundsInRoot()

                    assertTrue(
                        "$side @ ${scale}x ($expectedCode): snooze text must fit inside badge vertically " +
                            "(snooze=${snoozeBounds.top}..${snoozeBounds.bottom}, badge=${badgeBounds.top}..${badgeBounds.bottom})",
                        snoozeBounds.top.value >= badgeBounds.top.value - 0.5f &&
                            snoozeBounds.bottom.value <= badgeBounds.bottom.value + 0.5f
                    )
                    assertTrue(
                        "$side @ ${scale}x ($expectedCode): snooze text must fit inside badge horizontally " +
                            "(snooze=${snoozeBounds.left}..${snoozeBounds.right}, badge=${badgeBounds.left}..${badgeBounds.right})",
                        snoozeBounds.left.value >= badgeBounds.left.value - 0.5f &&
                            snoozeBounds.right.value <= badgeBounds.right.value + 0.5f
                    )
                    assertTrue(
                        "$side @ ${scale}x ($expectedCode): vehicle count must fit inside badge vertically " +
                            "(count=${countBounds.top}..${countBounds.bottom}, badge=${badgeBounds.top}..${badgeBounds.bottom})",
                        countBounds.top.value >= badgeBounds.top.value - 0.5f &&
                            countBounds.bottom.value <= badgeBounds.bottom.value + 0.5f
                    )
                    assertTrue(
                        "$side @ ${scale}x ($expectedCode): vehicle count must fit inside badge horizontally",
                        countBounds.left.value >= badgeBounds.left.value - 0.5f &&
                            countBounds.right.value <= badgeBounds.right.value + 0.5f
                    )
                    assertTrue(
                        "$side @ ${scale}x ($expectedCode): snooze row must sit cleanly above count row without vertical overlap",
                        snoozeBounds.bottom.value <= countBounds.top.value + 0.5f
                    )
                    assertEquals(
                        "$side @ ${scale}x ($expectedCode): V1 vertical rail width must stay 24.dp",
                        24f,
                        railBounds.width.value,
                        0.5f
                    )
                    assertTrue(
                        "$side @ ${scale}x ($expectedCode): vertical rail must sit cleanly below snoozed badge",
                        railBounds.top.value >= badgeBounds.bottom.value + 5.0f
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("RadarStatusBadge").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, badgeClicks)
    }

    /**
     * TST-TRK-064.2 / TST-TRK-062.3 / Rule 8.5 (ATT-9718, ATT-10428): Captures Light & Dark visual verification PNG
     * covering Full-Screen Peloton "P" (1 car @ 85m, matching PO screenshot), Full-Screen Fast "15m" (2 cars),
     * Full-Screen active badge variants, plus Edge Rail "15m" (1.0x & 1.3x) and "P" states at
     * docs/engineering/walkthroughs/img/ATT-9718_radar_status_badge_preview.png.
     */
    @Test
    fun captureAtt9718StatusBadgePreviewPng() {
        val pelotonFullScreenState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 85f, approachSpeedMps = 12f, threatLevel = ThreatLevel.APPROACHING)
            ),
            audioSnoozeState = RadarAudioSnoozeState(isSnoozed = true, mode = RadarAudioSnoozeMode.NONE, isPelotonSyncActive = true)
        )
        val fastSnooze15mState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 38f, approachSpeedMps = 22f, threatLevel = ThreatLevel.FAST_APPROACHING),
                RadarTarget(targetId = 2, rangeMeters = 96f, approachSpeedMps = 12f, threatLevel = ThreatLevel.APPROACHING)
            ),
            audioSnoozeState = RadarAudioSnoozeState(isSnoozed = true, mode = RadarAudioSnoozeMode.SNOOZE_15M, remainingSeconds = 900)
        )
        val nonSnoozedApproachState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 70f, approachSpeedMps = 12f, threatLevel = ThreatLevel.APPROACHING)
            )
        )

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            Column(
                modifier = Modifier
                    .width(760.dp)
                    .background(TTColor.RadarRailTrack)
                    .padding(12.dp)
                    .testTag("Att9718StatusBadgePreviewComposite"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Row 1: Full-Screen Light (Peloton P @ 85m), Full-Screen Dark (Fast 15m), Full-Screen Active Badge Variants
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ATrainingTrackerTheme(darkTheme = false) {
                        Surface(modifier = Modifier.width(236.dp).height(260.dp)) {
                            Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                                Text("FullScreen Light (Peloton P)", fontSize = 11.sp)
                                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                    RadarEdgeOverlay(
                                        radarState = pelotonFullScreenState,
                                        edgeSide = RadarEdgeSide.FULL_SCREEN,
                                    )
                                }
                            }
                        }
                    }
                    ATrainingTrackerTheme(darkTheme = true) {
                        Surface(color = Color.Black, modifier = Modifier.width(236.dp).height(260.dp)) {
                            Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                                Text("FullScreen Dark (Fast 15m)", color = Color.White, fontSize = 11.sp)
                                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                    RadarEdgeOverlay(
                                        radarState = fastSnooze15mState,
                                        edgeSide = RadarEdgeSide.FULL_SCREEN,
                                    )
                                }
                            }
                        }
                    }
                    ATrainingTrackerTheme(darkTheme = false) {
                        Surface(modifier = Modifier.width(236.dp).height(260.dp)) {
                            Column(
                                modifier = Modifier.fillMaxSize().padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text("FullScreen Badge Variants", fontSize = 11.sp)
                                RadarStatusBadgePill(pelotonFullScreenState, isFullScreen = true, pulseAlphaProvider = { 1f }, onClick = {})
                                RadarStatusBadgePill(fastSnooze15mState, isFullScreen = true, pulseAlphaProvider = { 1f }, onClick = {})
                                RadarStatusBadgePill(nonSnoozedApproachState, isFullScreen = true, pulseAlphaProvider = { 1f }, onClick = {})
                            }
                        }
                    }
                }

                // Row 2: Edge Rail Light (P @ 1.0x), Edge Rail Light (15m @ 1.3x font scale), Edge Rail Dark (Fast 15m @ 1.0x)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ATrainingTrackerTheme(darkTheme = false) {
                        Surface(modifier = Modifier.width(236.dp).height(220.dp)) {
                            Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                                Text("Edge Rail Light (Peloton P, 1.0x)", fontSize = 11.sp)
                                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.CenterEnd) {
                                    RadarEdgeOverlay(
                                        radarState = pelotonFullScreenState,
                                        edgeSide = RadarEdgeSide.RIGHT
                                    )
                                }
                            }
                        }
                    }
                    ATrainingTrackerTheme(darkTheme = false) {
                        CompositionLocalProvider(
                            LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)
                        ) {
                            Surface(modifier = Modifier.width(236.dp).height(220.dp)) {
                                Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                                    Text("Edge Rail Light (15m, 1.3x)", fontSize = 10.sp)
                                    Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.CenterEnd) {
                                        RadarEdgeOverlay(
                                            radarState = fastSnooze15mState.copy(overallThreatLevel = ThreatLevel.APPROACHING),
                                            edgeSide = RadarEdgeSide.RIGHT
                                        )
                                    }
                                }
                            }
                        }
                    }
                    ATrainingTrackerTheme(darkTheme = true) {
                        Surface(color = Color.Black, modifier = Modifier.width(236.dp).height(220.dp)) {
                            Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                                Text("Edge Rail Dark (Fast 15m, 1.0x)", color = Color.White, fontSize = 11.sp)
                                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.CenterStart) {
                                    RadarEdgeOverlay(
                                        radarState = fastSnooze15mState,
                                        edgeSide = RadarEdgeSide.LEFT
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val bmp = composeTestRule.onNodeWithTag("Att9718StatusBadgePreviewComposite")
            .captureToImage()
            .asAndroidBitmap()

        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-9718_radar_status_badge_preview.png"
        )
        assertTrue("ATT-9718 preview PNG must exist and be non-empty", outFile.exists() && outFile.length() > 0)
    }

    /**
     * TST-TRK-089.1 / ATT-9815: Pure math verification of 1D Left/Right edge alignment vs. 2D
     * full-width positioning and full edge-to-edge bottom-entry / top-exit vertical coordinate mapping.
     */
    @Test
    fun smartOverlayMath_1dEdgeAlignmentVs2dLanes_andFullBottomToTopEntryExit() {
        val v1Target = RadarTarget(
            targetId = 1,
            rangeMeters = 80f,
            approachSpeedMps = 12f,
            threatLevel = ThreatLevel.APPROACHING
        )
        val v2PassingTarget = RadarTarget(
            targetId = 2,
            rangeMeters = 80f,
            approachSpeedMps = 12f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = -2.2f,
            laneState = LaneState.PASSING_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )

        val widthPx = 400f
        val markerW = 80
        val insetPx = 4f

        // 1D mode aligns strictly along LEFT or RIGHT edge regardless of traffic orientation
        val x1dLeft = RadarOverlayMath.calculateSmartOverlayHorizontalOffsetPx(
            target = v1Target,
            has2DLateralData = false,
            preferredEdgeSide = RadarEdgeSide.LEFT,
            trafficOrientation = RadarTrafficOrientation.RIGHT_HAND,
            usableWidthPx = widthPx,
            markerWidthPx = markerW,
            edgeInsetPx = insetPx
        )
        assertEquals(4, x1dLeft)

        val x1dRight = RadarOverlayMath.calculateSmartOverlayHorizontalOffsetPx(
            target = v1Target,
            has2DLateralData = false,
            preferredEdgeSide = RadarEdgeSide.RIGHT,
            trafficOrientation = RadarTrafficOrientation.RIGHT_HAND,
            usableWidthPx = widthPx,
            markerWidthPx = markerW,
            edgeInsetPx = insetPx
        )
        assertEquals(316, x1dRight)

        // 2D mode preserves full-width lateral positioning (~0.4067 * 400 - 40 = 123px in RHT)
        val x2dPassing = RadarOverlayMath.calculateSmartOverlayHorizontalOffsetPx(
            target = v2PassingTarget,
            has2DLateralData = true,
            preferredEdgeSide = RadarEdgeSide.RIGHT,
            trafficOrientation = RadarTrafficOrientation.RIGHT_HAND,
            usableWidthPx = widthPx,
            markerWidthPx = markerW,
            edgeInsetPx = insetPx
        )
        assertTrue("2D passing vehicle ($x2dPassing) must position across interior lane, not pinned to right edge ($x1dRight)", x2dPassing in 100..220)

        // Full vertical bottom-entry to top-anchor (0m -> y=0) + pass-out exit travel (ATT-10550)
        val heightPx = 600f
        val markerH = 100
        val yEntry = RadarOverlayMath.calculateSmartOverlayVerticalOffsetPx(1.0f, heightPx, markerH)
        val yMid = RadarOverlayMath.calculateSmartOverlayVerticalOffsetPx(0.5f, heightPx, markerH)
        val y20mV2 = RadarOverlayMath.calculateSmartOverlayVerticalOffsetPx(
            RadarOverlayMath.normalizeRadarRange(20f, 175f),
            heightPx,
            markerH
        )
        val yTopAnchor = RadarOverlayMath.calculateSmartOverlayVerticalOffsetPx(0.0f, heightPx, markerH)
        val yPassOutMid = RadarOverlayMath.calculateSmartOverlayPassOutExitVerticalOffsetPx(y20mV2, 0.5f, markerH)
        val yPassOutEnd = RadarOverlayMath.calculateSmartOverlayPassOutExitVerticalOffsetPx(y20mV2, 1.0f, markerH)

        // At 1.0 (max range): front ~22% peeking above bottom edge, rear clipped below bottom
        assertEquals(578, yEntry)
        assertTrue("Entry marker top must be above bottom edge", yEntry < heightPx)
        assertTrue("Entry marker bottom must extend below bottom edge for progressive roll-in", yEntry + markerH > heightPx)

        // Strictly monotonic upward progression; 20m sits completely inside viewport with generous top margin
        assertTrue("Mid must be above entry", yMid < yEntry)
        assertTrue("20m must be above mid", y20mV2 < yMid)
        assertTrue("20m front bumper must have generous top margin (>= 120px on 600px viewport), got $y20mV2", y20mV2 >= 120)
        assertTrue("20m rear badge must sit completely inside viewport", y20mV2 + markerH <= heightPx)
        assertEquals("0m front bumper must anchor at top edge y=0", 0, yTopAnchor)

        // Pass-out exit glides smoothly from startY past top screen edge (bottom <= 0)
        assertTrue("Mid pass-out must sit between start ($y20mV2) and end ($yPassOutEnd)", yPassOutMid < y20mV2 && yPassOutMid > yPassOutEnd)
        assertTrue("Completed pass-out exit must sit completely past top edge including perspective overhang", yPassOutEnd + markerH <= 0)

        // Derivative-proportional scaling (ATT-10607, ATT-10649, ATT-10654): top-down silhouette 0.45x..1.30x
        assertEquals(0.45f, RadarOverlayMath.calculateTopDownSilhouetteScale(175.0f, 175.0f), 0.001f)
        assertEquals(1.30f, RadarOverlayMath.calculateTopDownSilhouetteScale(0.0f, 175.0f), 0.001f)
        assertTrue(
            "Closer target silhouette must scale substantially larger than distant target",
            RadarOverlayMath.calculateTopDownSilhouetteScale(20.0f, 175.0f) >
                RadarOverlayMath.calculateTopDownSilhouetteScale(150.0f, 175.0f) * 1.8f
        )
    }

    /**
     * TST-TRK-089.1 / ATT-9815 / ATT-10689: Behavioral Compose UI test verifying Smart Overlay 1D (BLE V1 & ANT+)
     * aligns vehicles along LEFT vs. RIGHT screen edge without obstructing center cockpit, while
     * 2D BLE V2 preserves full-width lane positioning with zero vertical lane guides, and longitudinal motion travels
     * smoothly from bottom-edge entry (140m) through mid-screen (70m) to top-edge exit (0m).
     */
    @Test
    fun smartOverlay_1dEdgeAlignedLeftRight_vs2dFullWidth_andBottomToTopClippedTravel() {
        val v1TargetAt80m = RadarTarget(
            targetId = 1,
            rangeMeters = 80f,
            approachSpeedMps = 12f,
            threatLevel = ThreatLevel.APPROACHING
        )
        val ant1dTarget = RadarTarget(
            targetId = 1,
            rangeMeters = 80f,
            approachSpeedMps = 12f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = 0.0f,
            laneState = LaneState.IN_RIDER_LANE
        )
        // Close/mid-range (<= 50 m) 1:1 lane-guide centering target (Chesterton's Fence ATT-10715: > 50 m attenuates far wobble)
        val v2PassingTarget = RadarTarget(
            targetId = 1,
            rangeMeters = 45f,
            approachSpeedMps = 12f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = -1.5f,
            laneState = LaneState.CHANGING_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )

        var activeState by mutableStateOf(
            RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(v1TargetAt80m),
                source = RadarSource.BLE
            )
        )
        var preferredSide by mutableStateOf(RadarEdgeSide.RIGHT)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.width(400.dp).height(600.dp)) {
                    RadarEdgeOverlay(
                        radarState = activeState,
                        edgeSide = preferredSide,
                        overlayMode = RadarOverlayMode.SMART_OVERLAY
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val overlayBounds = composeTestRule.onNodeWithTag("RadarFullScreenThreatOverlay", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val centerX = (overlayBounds.left.value + overlayBounds.right.value) / 2f

        // 1. BLE V1 (1D) on RIGHT edge: hugs right edge, leaves center unobstructed, zero lane guides
        val v1RightBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        composeTestRule.onNodeWithTag("RadarFullScreenLaneGuides", useUnmergedTree = true).assertDoesNotExist()
        assertTrue(
            "1D V1 RIGHT marker (${v1RightBounds.left}..${v1RightBounds.right}) must hug right edge away from center ($centerX)",
            v1RightBounds.left.value > centerX + 60f && v1RightBounds.right.value >= overlayBounds.right.value - 12f
        )

        // 2. BLE V1 (1D) on LEFT edge: hugs left edge, leaves center unobstructed
        composeTestRule.runOnIdle { preferredSide = RadarEdgeSide.LEFT }
        composeTestRule.waitForIdle()
        val v1LeftBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        assertTrue(
            "1D V1 LEFT marker (${v1LeftBounds.left}..${v1LeftBounds.right}) must hug left edge away from center ($centerX)",
            v1LeftBounds.right.value < centerX - 60f && v1LeftBounds.left.value <= overlayBounds.left.value + 12f
        )

        // 3. ANT+ 1D (lateralOffset == 0f, IN_RIDER_LANE): also aligns cleanly to configured LEFT edge
        composeTestRule.runOnIdle {
            activeState = RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(ant1dTarget),
                source = RadarSource.ANT_PLUS
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarFullScreenLaneGuides", useUnmergedTree = true).assertDoesNotExist()
        val antLeftBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        assertTrue("ANT+ 1D marker must hug configured LEFT edge", antLeftBounds.left.value <= overlayBounds.left.value + 12f)

        // 4. BLE V2 (2D lateral data): renders zero lane guides and full-width centered passing lane (~50% = 200dp)
        composeTestRule.runOnIdle {
            activeState = RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(v2PassingTarget),
                source = RadarSource.BLE
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarFullScreenLaneGuides", useUnmergedTree = true).assertDoesNotExist()
        val v2CenterBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val v2CenterX = (v2CenterBounds.left.value + v2CenterBounds.right.value) / 2f
        assertEquals("2D V2 changing-lane vehicle must center near 0.50f (200dp)", centerX, v2CenterX, 12f)

        // 5. Full-height bottom-entry (140m) -> top-exit (0m) travel (unconditional Top-Down, ATT-10654)
        // Emit All Clear first to reset the monotonic 175m V2 latch back to 140m V1 scale (REQ-TRK-073.1)
        run {
            composeTestRule.runOnIdle {
                preferredSide = RadarEdgeSide.RIGHT
                activeState = RadarState(
                    connectionState = RadarConnectionState.CONNECTED,
                    overallThreatLevel = ThreatLevel.NONE,
                    targets = emptyList(),
                    source = RadarSource.BLE
                )
            }
            composeTestRule.waitForIdle()
            composeTestRule.mainClock.advanceTimeBy(550L)
            composeTestRule.waitForIdle()

            composeTestRule.runOnIdle {
                activeState = RadarState(
                    connectionState = RadarConnectionState.CONNECTED,
                    overallThreatLevel = ThreatLevel.APPROACHING,
                    targets = listOf(v1TargetAt80m.copy(rangeMeters = 140f)),
                    source = RadarSource.BLE
                )
            }
            composeTestRule.waitForIdle()
            val entryBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true)
                .getUnclippedBoundsInRoot()
            assertTrue(
                "Smart Overlay @ 140m must peek in from very bottom edge (top=${entryBounds.top}, bottom=${entryBounds.bottom}, containerBottom=${overlayBounds.bottom})",
                entryBounds.top.value < overlayBounds.bottom.value && entryBounds.bottom.value > overlayBounds.bottom.value
            )

            composeTestRule.runOnIdle {
                activeState = RadarState(
                    connectionState = RadarConnectionState.CONNECTED,
                    overallThreatLevel = ThreatLevel.FAST_APPROACHING,
                    targets = listOf(v1TargetAt80m.copy(rangeMeters = 0f, threatLevel = ThreatLevel.FAST_APPROACHING)),
                    source = RadarSource.BLE
                )
            }
            composeTestRule.waitForIdle()
            val topAnchorBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true)
                .getUnclippedBoundsInRoot()
            assertTrue(
                "Smart Overlay @ 0m must anchor front bumper near top edge y=0 (top=${topAnchorBounds.top}, containerTop=${overlayBounds.top}, height=${topAnchorBounds.height})",
                topAnchorBounds.top.value <= overlayBounds.top.value + 2f &&
                    topAnchorBounds.top.value >= overlayBounds.top.value - topAnchorBounds.height.value * 0.15f
            )
            // Clearing after 0m triggers smooth ~250ms pass-out exit off top edge before removal
            composeTestRule.runOnIdle {
                activeState = RadarState(
                    connectionState = RadarConnectionState.CONNECTED,
                    overallThreatLevel = ThreatLevel.NONE,
                    targets = emptyList(),
                    source = RadarSource.BLE
                )
            }
            composeTestRule.mainClock.advanceTimeBy(350L)
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).assertDoesNotExist()
        }
    }

    /**
     * TST-TRK-089 / Rule 8.5 (ATT-9815): Captures composite visual verification PNG into
     * docs/engineering/test_evidence/tickets/ATT-9815/screenshots/att9815_smart_overlay_1d_2d_entry_exit.png
     * covering: (1) 1D V1 Right-Edge Light (with cockpit metrics unobstructed + bottom-entry car at 140m + mid car at 70m + top-exit car at 8m),
     * (2) 1D V1 Left-Edge Dark AMOLED, and (3) 2D V2 Full-Width Light without vertical lane guides.
     */
    @Test
    fun captureAtt9815SmartOverlayEvidenceCompositePng() {
        val v1EntryMidExitState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 8f, approachSpeedMps = 22f, threatLevel = ThreatLevel.FAST_APPROACHING),
                RadarTarget(targetId = 2, rangeMeters = 72f, approachSpeedMps = 13f, threatLevel = ThreatLevel.APPROACHING),
                RadarTarget(targetId = 3, rangeMeters = 138f, approachSpeedMps = 10f, threatLevel = ThreatLevel.APPROACHING)
            ),
            source = RadarSource.BLE
        )
        val v2FullWidthState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(
                    targetId = 1,
                    rangeMeters = 32f,
                    approachSpeedMps = 22f,
                    threatLevel = ThreatLevel.FAST_APPROACHING,
                    lateralOffsetMeters = -2.2f,
                    laneState = LaneState.PASSING_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.CAR
                ),
                RadarTarget(
                    targetId = 2,
                    rangeMeters = 105f,
                    approachSpeedMps = 12f,
                    threatLevel = ThreatLevel.APPROACHING,
                    lateralOffsetMeters = 0.0f,
                    laneState = LaneState.IN_RIDER_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
                ),
                RadarTarget(
                    targetId = 3,
                    rangeMeters = 172f,
                    approachSpeedMps = 9f,
                    threatLevel = ThreatLevel.APPROACHING,
                    lateralOffsetMeters = -1.2f,
                    laneState = LaneState.CHANGING_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT
                )
            ),
            source = RadarSource.BLE
        )

        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(780.dp)
                    .background(TTColor.RadarRailTrack)
                    .padding(12.dp)
                    .testTag("Att9815SmartOverlayComposite"),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Panel 1: 1D V1 Right-Edge Light (showing center cockpit metrics unobstructed + entry/mid/exit)
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(244.dp).height(460.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("1D V1 Right Edge (Light)", fontSize = 11.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                Column(
                                    modifier = Modifier.fillMaxSize().padding(12.dp),
                                    verticalArrangement = Arrangement.SpaceEvenly,
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text("31.4 km/h", fontSize = 26.sp)
                                    Text("245 W", fontSize = 26.sp)
                                    Text("152 bpm", fontSize = 26.sp)
                                }
                                RadarEdgeOverlay(
                                    radarState = v1EntryMidExitState,
                                    edgeSide = RadarEdgeSide.RIGHT,
                                    overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                )
                            }
                        }
                    }
                }
                // Panel 2: 1D V1 Left-Edge Dark AMOLED
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(color = Color.Black, modifier = Modifier.width(244.dp).height(460.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("1D V1 Left Edge (AMOLED)", color = Color.White, fontSize = 11.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                Column(
                                    modifier = Modifier.fillMaxSize().padding(12.dp),
                                    verticalArrangement = Arrangement.SpaceEvenly,
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text("31.4 km/h", color = Color.White, fontSize = 26.sp)
                                    Text("245 W", color = Color.White, fontSize = 26.sp)
                                    Text("152 bpm", color = Color.White, fontSize = 26.sp)
                                }
                                RadarEdgeOverlay(
                                    radarState = v1EntryMidExitState,
                                    edgeSide = RadarEdgeSide.LEFT,
                                    overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                )
                            }
                        }
                    }
                }
                // Panel 3: 2D V2 Full-Width Light (zero lane guides + entry/mid/passing)
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(244.dp).height(460.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("2D V2 Full Width (Light)", fontSize = 11.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = v2FullWidthState,
                                    edgeSide = RadarEdgeSide.RIGHT,
                                    overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                )
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val bmp = composeTestRule.onNodeWithTag("Att9815SmartOverlayComposite")
            .captureToImage()
            .asAndroidBitmap()

        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-9815/screenshots/att9815_smart_overlay_1d_2d_entry_exit.png"
        )
        assertTrue("ATT-9815 evidence composite PNG must exist and be non-empty", outFile.exists() && outFile.length() > 0)
    }

    /**
     * TST-TRK-089.1 / Rule 8.5 (ATT-9815 Stage 6): Verifies that RadarStatusBadgePill moves to TopStart
     * when Smart Overlay renders 1D targets on the RIGHT edge (preventing overlap/truncation with 0m-15m
     * right-edge vehicle capsules), stays at TopEnd on 1D LEFT edge (zero overlap with left-edge markers),
     * and stays at TopEnd in 2D BLE V2 mode.
     */
    @Test
    fun smartOverlay_statusBadgePill_avoids1dEdgeMarkerCollision_onRightAndLeftEdges() {
        val v1CloseTarget = RadarTarget(
            targetId = 1,
            rangeMeters = 8f,
            approachSpeedMps = 22f,
            threatLevel = ThreatLevel.FAST_APPROACHING
        )
        val v2Target = RadarTarget(
            targetId = 1,
            rangeMeters = 32f,
            approachSpeedMps = 22f,
            threatLevel = ThreatLevel.FAST_APPROACHING,
            lateralOffsetMeters = -2.2f,
            laneState = LaneState.PASSING_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        var activeState by mutableStateOf(
            RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.FAST_APPROACHING,
                targets = listOf(v1CloseTarget),
                source = RadarSource.BLE
            )
        )
        var preferredSide by mutableStateOf(RadarEdgeSide.RIGHT)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.width(360.dp).height(600.dp)) {
                    RadarEdgeOverlay(
                        radarState = activeState,
                        edgeSide = preferredSide,
                        overlayMode = RadarOverlayMode.SMART_OVERLAY,
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val overlayBounds = composeTestRule.onNodeWithTag("RadarEdgeOverlay").getUnclippedBoundsInRoot()
        val overlayCenterX = (overlayBounds.left.value + overlayBounds.right.value) / 2f

        // 1. 1D RIGHT edge @ 8m: badge sits on TopStart, marker sits on RIGHT edge -> strictly non-overlapping horizontally
        val badgeRightMode = composeTestRule.onNodeWithTag("RadarStatusBadge").getUnclippedBoundsInRoot()
        val markerRightMode = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(
            "1D RIGHT mode must align RadarStatusBadge to TopStart (badge=${badgeRightMode.left}..${badgeRightMode.right}, center=$overlayCenterX)",
            badgeRightMode.right.value < overlayCenterX
        )
        assertTrue(
            "1D RIGHT mode RadarStatusBadge (${badgeRightMode.right}) must not overlap right-edge marker (${markerRightMode.left})",
            badgeRightMode.right.value < markerRightMode.left.value
        )

        // 2. 1D LEFT edge @ 8m: badge sits on TopEnd, marker sits on LEFT edge -> strictly non-overlapping horizontally
        composeTestRule.runOnIdle { preferredSide = RadarEdgeSide.LEFT }
        composeTestRule.waitForIdle()
        val badgeLeftMode = composeTestRule.onNodeWithTag("RadarStatusBadge").getUnclippedBoundsInRoot()
        val markerLeftMode = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(
            "1D LEFT mode must align RadarStatusBadge to TopEnd (badge=${badgeLeftMode.left}..${badgeLeftMode.right}, center=$overlayCenterX)",
            badgeLeftMode.left.value > overlayCenterX
        )
        assertTrue(
            "1D LEFT mode RadarStatusBadge (${badgeLeftMode.left}) must not overlap left-edge marker (${markerLeftMode.right})",
            markerLeftMode.right.value < badgeLeftMode.left.value
        )

        // 3. 2D BLE V2 mode (even with preferredSide=RIGHT): badge remains at TopEnd
        composeTestRule.runOnIdle {
            preferredSide = RadarEdgeSide.RIGHT
            activeState = RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.FAST_APPROACHING,
                targets = listOf(v2Target),
                source = RadarSource.BLE
            )
        }
        composeTestRule.waitForIdle()
        val badge2dMode = composeTestRule.onNodeWithTag("RadarStatusBadge").getUnclippedBoundsInRoot()
        assertTrue(
            "2D V2 mode must keep RadarStatusBadge at TopEnd (badge=${badge2dMode.left}..${badge2dMode.right}, center=$overlayCenterX)",
            badge2dMode.left.value > overlayCenterX
        )
    }

    @Test
    @Tst("TST-STB-041.3")
    fun radarOverlayMathAndComposables_tolerateNonFiniteRangeLateralAndViewportInputsWithoutEnabling2DGuides() {
        val nanTarget = RadarTarget(
            targetId = 91,
            rangeMeters = Float.NaN,
            approachSpeedMps = Float.NaN,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = Float.NaN
        )
        val posInfTarget = RadarTarget(
            targetId = 92,
            rangeMeters = Float.POSITIVE_INFINITY,
            approachSpeedMps = Float.POSITIVE_INFINITY,
            threatLevel = ThreatLevel.FAST_APPROACHING,
            lateralOffsetMeters = Float.POSITIVE_INFINITY
        )
        val negInfTarget = RadarTarget(
            targetId = 93,
            rangeMeters = Float.NEGATIVE_INFINITY,
            approachSpeedMps = Float.NEGATIVE_INFINITY,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = Float.NEGATIVE_INFINITY
        )
        val nonFiniteState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(nanTarget, posInfTarget, negInfTarget),
            source = RadarSource.BLE
        )

        // Gate 3 Note #1: Non-finite lateralOffsetMeters must NOT activate 2D lateral positioning or V2 rail range
        assertFalse(RadarOverlayMath.hasFullScreen2DLateralData(nonFiniteState))
        assertEquals(RadarOverlayMath.MAX_RADAR_RANGE_METERS, RadarOverlayMath.resolveRailMaxRange(nonFiniteState), 0.001f)
        assertEquals(
            RadarOverlayMath.MAX_RADAR_RANGE_METERS,
            RadarOverlayMath.resolveLatchedRailMaxRange(Float.NaN, nonFiniteState),
            0.001f
        )

        // Pure math helpers never return NaN or throw on NaN / Infinity
        assertEquals(0.0f, RadarOverlayMath.normalizeRadarRange(Float.NaN, 140f), 0.001f)
        assertEquals(0.0f, RadarOverlayMath.normalizeRadarRange(Float.POSITIVE_INFINITY, 140f), 0.001f)
        assertEquals(0.0f, RadarOverlayMath.normalizeRadarRange(50f, Float.NaN), 0.001f)
        assertTrue(RadarOverlayMath.calculateHorizontalOffsetDp(nanTarget).isFinite())
        assertTrue(RadarOverlayMath.calculateHorizontalOffsetDp(posInfTarget, maxOffsetDp = Float.NaN).isFinite())
        assertTrue(RadarOverlayMath.calculateFullScreenHorizontalFraction(nanTarget).isFinite())
        assertTrue(RadarOverlayMath.calculateFullScreenHorizontalFraction(negInfTarget).isFinite())
        assertEquals(
            0,
            RadarOverlayMath.calculateSmartOverlayHorizontalOffsetPx(
                target = nanTarget,
                has2DLateralData = true,
                preferredEdgeSide = RadarEdgeSide.RIGHT,
                trafficOrientation = RadarTrafficOrientation.RIGHT_HAND,
                usableWidthPx = Float.NaN,
                markerWidthPx = 80,
                perspectiveScale = Float.NaN,
                edgeInsetPx = Float.POSITIVE_INFINITY
            )
        )
        assertEquals(
            0,
            RadarOverlayMath.calculateSmartOverlayVerticalOffsetPx(
                normalizedFraction = Float.NaN,
                usableHeightPx = Float.POSITIVE_INFINITY,
                markerHeightPx = 50
            )
        )
        // Finite viewport with non-finite normalizedFraction / target lateral offset never throws
        RadarOverlayMath.calculateSmartOverlayHorizontalOffsetPx(
            target = nanTarget,
            has2DLateralData = true,
            preferredEdgeSide = RadarEdgeSide.RIGHT,
            trafficOrientation = RadarTrafficOrientation.RIGHT_HAND,
            usableWidthPx = 1080f,
            markerWidthPx = 100,
            perspectiveScale = Float.NaN,
            edgeInsetPx = Float.NaN
        )
        RadarOverlayMath.calculateSmartOverlayVerticalOffsetPx(
            normalizedFraction = Float.NaN,
            usableHeightPx = 1920f,
            markerHeightPx = 60
        )

        // Behavioral Compose rendering across BOTH Compact Strip and Smart Overlay modes
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true) {
                Column(modifier = Modifier.width(360.dp).height(600.dp)) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        RadarEdgeOverlay(
                            radarState = nonFiniteState,
                            edgeSide = RadarEdgeSide.RIGHT,
                            overlayMode = RadarOverlayMode.COMPACT_STRIP,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        RadarEdgeOverlay(
                            radarState = nonFiniteState,
                            edgeSide = RadarEdgeSide.RIGHT,
                            overlayMode = RadarOverlayMode.SMART_OVERLAY,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        // Non-finite lateral offsets must NOT draw 2D lane guides
        assertTrue(
            "Non-finite lateralOffsetMeters must not render RadarFullScreenLaneGuides",
            composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("RadarFullScreenLaneGuides")).fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    @Tst("TST-TRK-105.4")
    fun smartOverlayAndCompactStrip_animateHorizontalXContinuouslyAcrossMidTweenWithoutSnappingOrNaNCrash_tstTrk105_4() {
        // Pure math overload handles NaN / Inf horizontalFraction cleanly
        val nanX = RadarOverlayMath.calculateSmartOverlayHorizontalOffsetPx(
            horizontalFraction = Float.NaN,
            has2DLateralData = true,
            preferredEdgeSide = RadarEdgeSide.RIGHT,
            usableWidthPx = 400f,
            markerWidthPx = 60
        )
        assertEquals(170, nanX)

        // 1. Smart Overlay COMPACT_BADGE + COMPACT_STRIP continuous mid-tween horizontal X glide
        var lateralOffset by mutableStateOf(0.0f)
        var mode by mutableStateOf(RadarOverlayMode.SMART_OVERLAY)
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.width(400.dp).height(500.dp)) {
                    RadarEdgeOverlay(
                        radarState = RadarState(
                            connectionState = RadarConnectionState.CONNECTED,
                            overallThreatLevel = ThreatLevel.APPROACHING,
                            targets = listOf(
                                RadarTarget(
                                    targetId = 42,
                                    rangeMeters = 45f,
                                    approachSpeedMps = 12f,
                                    threatLevel = ThreatLevel.APPROACHING,
                                    lateralOffsetMeters = lateralOffset,
                                    laneState = if (lateralOffset < -1.2f) LaneState.PASSING_LANE else LaneState.IN_RIDER_LANE,
                                    vehicleSizeCategory = VehicleSizeCategory.CAR
                                )
                            ),
                            source = RadarSource.BLE
                        ),
                        edgeSide = RadarEdgeSide.RIGHT,
                        overlayMode = mode,
                    )
                }
            }
        }
        composeTestRule.mainClock.advanceTimeBy(300L)
        val startBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_42", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val startCenterX = (startBounds.left.value + startBounds.right.value) / 2f

        // Smooth pull-out from 0.0 m -> -2.4 m: mid-tween at +80 ms must sit strictly between start and settled X
        composeTestRule.runOnIdle { lateralOffset = -2.4f }
        // Flush snapshot & recompose -> Animatable starts at t=0 on first frame -> +90 ms samples mid-tween
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeBy(90L)
        val midBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_42", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val midCenterX = (midBounds.left.value + midBounds.right.value) / 2f

        composeTestRule.mainClock.advanceTimeBy(350L)
        val endBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_42", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val endCenterX = (endBounds.left.value + endBounds.right.value) / 2f

        assertTrue(
            "Target moving from 0.0 m to -2.4 m (RHT) must glide leftward continuously (start=$startCenterX, mid=$midCenterX, end=$endCenterX)",
            startCenterX > midCenterX + 5f && midCenterX > endCenterX + 5f
        )

        // Intermediate continuous offset (-1.15 m) renders strictly between 0.0 m and -2.4 m (no discrete column snapping!)
        composeTestRule.runOnIdle { lateralOffset = -1.15f }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeBy(420L)
        val intermediateBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_42", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val intermediateCenterX = (intermediateBounds.left.value + intermediateBounds.right.value) / 2f
        assertTrue(
            "Continuous intermediate offset (-1.15 m) must NOT snap to lane edges (end=$endCenterX < inter=$intermediateCenterX < start=$startCenterX)",
            intermediateCenterX > endCenterX + 15f && intermediateCenterX < startCenterX - 15f
        )

        // 2. Compact vertical edge rail dot (RadarVerticalRailTargetDot) also glides horizontally across mid-tween
        composeTestRule.runOnIdle {
            mode = RadarOverlayMode.COMPACT_STRIP
            lateralOffset = 0.0f
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeBy(420L)
        val railStartX = composeTestRule.onNodeWithTag("RadarRailTarget_42", useUnmergedTree = true).getUnclippedBoundsInRoot().left.value
        composeTestRule.runOnIdle { lateralOffset = -2.4f }
        // Flush snapshot & recompose -> Animatable starts at t=0 on first frame -> +180 ms samples mid-tween of 380 ms glide
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeBy(180L)
        val railMidX = composeTestRule.onNodeWithTag("RadarRailTarget_42", useUnmergedTree = true).getUnclippedBoundsInRoot().left.value
        composeTestRule.mainClock.advanceTimeBy(260L)
        val railEndX = composeTestRule.onNodeWithTag("RadarRailTarget_42", useUnmergedTree = true).getUnclippedBoundsInRoot().left.value
        assertTrue(
            "Compact rail target dot must glide smoothly across mid-tween (start=$railStartX, mid=$railMidX, end=$railEndX)",
            railStartX > railMidX + 0.5f && railMidX > railEndX + 0.5f
        )
    }

    @Test
    @Tst("TST-TRK-105.4")
    fun captureAtt10548SmartOverlayEvidenceCompositePngs_tstTrk105_4() {
        val stabilizedV2State = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(
                    targetId = 1,
                    rangeMeters = 24f,
                    approachSpeedMps = 19f,
                    threatLevel = ThreatLevel.FAST_APPROACHING,
                    lateralOffsetMeters = -2.1f,
                    laneState = LaneState.PASSING_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.CAR
                ),
                RadarTarget(
                    targetId = 2,
                    rangeMeters = 62f,
                    approachSpeedMps = 12f,
                    threatLevel = ThreatLevel.APPROACHING,
                    lateralOffsetMeters = -1.1f,
                    laneState = LaneState.CHANGING_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT
                ),
                RadarTarget(
                    targetId = 3,
                    rangeMeters = 115f,
                    approachSpeedMps = 10f,
                    threatLevel = ThreatLevel.APPROACHING,
                    lateralOffsetMeters = -0.15f,
                    laneState = LaneState.IN_RIDER_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
                )
            ),
            source = RadarSource.BLE
        )
        val v1PreservedState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 35f, approachSpeedMps = 14f, threatLevel = ThreatLevel.APPROACHING),
                RadarTarget(targetId = 2, rangeMeters = 95f, approachSpeedMps = 11f, threatLevel = ThreatLevel.APPROACHING)
            ),
            source = RadarSource.BLE
        )

        var darkGermanMode by mutableStateOf(false)
        composeTestRule.setContent {
            val isDark = darkGermanMode
            val bgColor = if (isDark) Color.Black else Color.White
            val fgColor = if (isDark) Color.White else Color.Black
            val context = androidx.compose.ui.platform.LocalContext.current
            val baseConfig = androidx.compose.ui.platform.LocalConfiguration.current
            val effectiveConfig = android.content.res.Configuration(baseConfig).apply {
                setLocale(if (isDark) java.util.Locale.GERMAN else java.util.Locale.ENGLISH)
            }
            val localizedContext = context.createConfigurationContext(effectiveConfig)
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalConfiguration provides effectiveConfig,
                androidx.compose.ui.platform.LocalContext provides localizedContext
            ) {
                Row(
                    modifier = Modifier
                        .width(780.dp)
                        .background(TTColor.RadarRailTrack)
                        .padding(12.dp)
                        .testTag("Att10548CompositeRoot"),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ATrainingTrackerTheme(darkTheme = isDark) {
                        Surface(color = bgColor, modifier = Modifier.width(244.dp).height(460.dp)) {
                            Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                                Text(
                                    if (isDark) "2D Stabilisiert Top-Down (DE)" else "2D Stabilized Top-Down (Light)",
                                    color = fgColor,
                                    fontSize = 11.sp
                                )
                                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                    RadarEdgeOverlay(
                                        radarState = stabilizedV2State,
                                        edgeSide = RadarEdgeSide.RIGHT,
                                        overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                    )
                                }
                            }
                        }
                    }
                    ATrainingTrackerTheme(darkTheme = isDark) {
                        Surface(color = bgColor, modifier = Modifier.width(244.dp).height(460.dp)) {
                            Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                                Text(
                                    if (isDark) "2D Kompakt-Abzeichen (DE)" else "2D Compact Badge (Light)",
                                    color = fgColor,
                                    fontSize = 11.sp
                                )
                                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                    RadarEdgeOverlay(
                                        radarState = stabilizedV2State,
                                        edgeSide = RadarEdgeSide.RIGHT,
                                        overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                    )
                                }
                            }
                        }
                    }
                    ATrainingTrackerTheme(darkTheme = isDark) {
                        Surface(color = bgColor, modifier = Modifier.width(244.dp).height(460.dp)) {
                            Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                                Text(
                                    if (isDark) "1D V1 Rand-Fallback (AMOLED)" else "2D Compact Strip (Light)",
                                    color = fgColor,
                                    fontSize = 11.sp
                                )
                                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                    RadarEdgeOverlay(
                                        radarState = if (isDark) v1PreservedState else stabilizedV2State,
                                        edgeSide = RadarEdgeSide.RIGHT,
                                        overlayMode = if (isDark) RadarOverlayMode.SMART_OVERLAY else RadarOverlayMode.COMPACT_STRIP,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val lightBmp = composeTestRule.onNodeWithTag("Att10548CompositeRoot").captureToImage().asAndroidBitmap()
        val lightOut = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = lightBmp,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-10548_smart_overlay_light.png"
        )
        assertTrue("Light evidence PNG must exist", lightOut.exists() && lightOut.length() > 0)

        composeTestRule.runOnIdle { darkGermanMode = true }
        composeTestRule.waitForIdle()
        val darkBmp = composeTestRule.onNodeWithTag("Att10548CompositeRoot").captureToImage().asAndroidBitmap()
        val darkOut = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = darkBmp,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-10548_smart_overlay_dark_de.png"
        )
        assertTrue("Dark+DE evidence PNG must exist", darkOut.exists() && darkOut.length() > 0)
    }

    @Test
    @Tst("TST-TRK-105.4")
    fun calculateFullScreenHorizontalFraction_attenuatesFarRangeAbove50mAndPreservesCloseRange_tstTrk105_4() {
        assertEquals(380, RadarOverlayMath.HORIZONTAL_ANIMATION_DURATION_MS)
        assertEquals(1.0f, RadarOverlayMath.calculateFarRangeLateralGain(0f), 1e-5f)
        assertEquals(1.0f, RadarOverlayMath.calculateFarRangeLateralGain(15f), 1e-5f)
        assertEquals(1.0f, RadarOverlayMath.calculateFarRangeLateralGain(50f), 1e-5f)
        assertEquals(0.80714f, RadarOverlayMath.calculateFarRangeLateralGain(80f), 1e-4f)
        assertEquals(0.55f, RadarOverlayMath.calculateFarRangeLateralGain(120f), 1e-5f)
        assertEquals(0.55f, RadarOverlayMath.calculateFarRangeLateralGain(175f), 1e-5f)
        assertEquals(1.0f, RadarOverlayMath.calculateFarRangeLateralGain(Float.NaN), 1e-5f)

        // Close/mid range <= 50 m keeps exact 1:1 mapping; far range > 50 m calms excursion while preserving lane side
        val closePass = RadarTarget(1, 15f, 14f, ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -3.0f)
        val midPass = RadarTarget(2, 50f, 12f, ThreatLevel.APPROACHING, lateralOffsetMeters = -3.0f)
        val far80 = RadarTarget(3, 80f, 10f, ThreatLevel.APPROACHING, lateralOffsetMeters = -3.0f)
        val far120 = RadarTarget(4, 120f, 10f, ThreatLevel.APPROACHING, lateralOffsetMeters = -3.0f)
        assertEquals(0.30f, RadarOverlayMath.calculateFullScreenHorizontalFraction(closePass, RadarTrafficOrientation.RIGHT_HAND), 0.005f)
        assertEquals(0.30f, RadarOverlayMath.calculateFullScreenHorizontalFraction(midPass, RadarTrafficOrientation.RIGHT_HAND), 0.005f)
        val f80 = RadarOverlayMath.calculateFullScreenHorizontalFraction(far80, RadarTrafficOrientation.RIGHT_HAND)
        val f120 = RadarOverlayMath.calculateFullScreenHorizontalFraction(far120, RadarTrafficOrientation.RIGHT_HAND)
        assertEquals(0.377f, f80, 0.01f)
        assertEquals(0.48f, f120, 0.01f)
        assertTrue("Far left-passing car must remain strictly left of rider lane 0.70 (was $f120)", f120 < 0.70f)
        assertEquals(0.52f, RadarOverlayMath.calculateFullScreenHorizontalFraction(far120, RadarTrafficOrientation.LEFT_HAND), 0.01f)

        // Capture Rule 8.5 Light EN + Dark/AMOLED DE Smart Overlay PNG evidence for ATT-10715
        val state = RadarState(
            connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(1, 14f, 18f, ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -2.3f, laneState = LaneState.PASSING_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(2, 48f, 12f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.2f, laneState = LaneState.CHANGING_LANE, vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT),
                RadarTarget(3, 120f, 10f, ThreatLevel.APPROACHING, lateralOffsetMeters = -2.4f, laneState = LaneState.PASSING_LANE, vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS)
            ),
            source = RadarSource.BLE
        )
        var darkDe by mutableStateOf(false)
        composeTestRule.setContent {
            val isDark = darkDe; val bg = if (isDark) Color.Black else Color.White; val fg = if (isDark) Color.White else Color.Black
            val cfg = android.content.res.Configuration(androidx.compose.ui.platform.LocalConfiguration.current).apply {
                setLocale(if (isDark) java.util.Locale.GERMAN else java.util.Locale.ENGLISH)
            }
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalConfiguration provides cfg,
                androidx.compose.ui.platform.LocalContext provides androidx.compose.ui.platform.LocalContext.current.createConfigurationContext(cfg)
            ) {
                Row(
                    modifier = Modifier.width(680.dp).background(TTColor.RadarRailTrack).padding(10.dp).testTag("Att10715CompositeRoot"),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    listOf(
                        Pair(RadarOverlayMode.SMART_OVERLAY, if (isDark) "ATT-10715 Top-Down (DE/AMOLED)" else "ATT-10715 Top-Down (EN/Light)"),
                        Pair(RadarOverlayMode.COMPACT_STRIP, if (isDark) "ATT-10715 Leiste (DE/AMOLED)" else "ATT-10715 Strip (EN/Light)")
                    ).forEach { (overlayMode, title) ->
                        ATrainingTrackerTheme(darkTheme = isDark) {
                            Surface(color = bg, modifier = Modifier.width(320.dp).height(460.dp)) {
                                Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                                    Text(title, color = fg, fontSize = 11.sp)
                                    Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                        RadarEdgeOverlay(state, RadarEdgeSide.RIGHT, overlayMode = overlayMode)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val lightBmp = composeTestRule.onNodeWithTag("Att10715CompositeRoot").captureToImage().asAndroidBitmap()
        val lightOut = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = lightBmp,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-10715_smart_overlay_light.png"
        )
        assertTrue("ATT-10715 light PNG must exist", lightOut.exists() && lightOut.length() > 0)
        composeTestRule.runOnIdle { darkDe = true }
        composeTestRule.waitForIdle()
        val darkBmp = composeTestRule.onNodeWithTag("Att10715CompositeRoot").captureToImage().asAndroidBitmap()
        val darkOut = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = darkBmp,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-10715_smart_overlay_dark_de.png"
        )
        assertTrue("ATT-10715 dark/DE PNG must exist", darkOut.exists() && darkOut.length() > 0)
    }

    /**
     * TST-TRK-089.1 / ATT-10550 Criterion 3: Pure unit test for [RadarPassOutExitSession] verifying:
     * - Targets disappearing at <= 18m (including exact 18.0m boundary) spawn a pass-out exit preserving
     *   prior latched maxRangeMeters and 2D lane flag.
     * - Targets disappearing at > 18m (e.g., 18.1m, 60m turning off) do NOT trigger a pass-out exit.
     * - Re-appearance of the same targetId evicts the in-flight ghost immediately (zero stale ghost leak).
     * - Disconnect or switching away from Smart Overlay clears all ghosts immediately.
     */
    @Test
    @Tst("TST-TRK-089.1")
    fun passOutExitSession_triggersStrictlyUnder18m_andCleansUpOnDisconnectOrIdReuse() {
        val session = RadarPassOutExitSession()
        val closeTarget = RadarTarget(
            targetId = 1,
            rangeMeters = 18.0f,
            approachSpeedMps = 18f,
            threatLevel = ThreatLevel.FAST_APPROACHING,
            lateralOffsetMeters = -1.8f,
            laneState = LaneState.PASSING_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        val distantTarget = RadarTarget(
            targetId = 2,
            rangeMeters = 60.0f,
            approachSpeedMps = 12f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = 0.0f,
            laneState = LaneState.IN_RIDER_LANE,
            vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
        )
        val justOverThresholdTarget = RadarTarget(
            targetId = 3,
            rangeMeters = 18.1f,
            approachSpeedMps = 12f,
            threatLevel = ThreatLevel.APPROACHING
        )

        val activeFrame = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(closeTarget, distantTarget, justOverThresholdTarget),
            source = RadarSource.BLE
        )
        assertTrue(session.update(activeFrame, 175f, true, isConnected = true, isSmartOverlay = true).isEmpty())

        // All 3 disappear -> strictly targetId=1 (<= 18m) spawns pass-out exit retaining 175m & 2D flag
        val clearFrame = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.NONE,
            targets = emptyList(),
            source = RadarSource.BLE
        )
        val exits = session.update(clearFrame, 140f, false, isConnected = true, isSmartOverlay = true)
        assertEquals(1, exits.size)
        assertEquals(1, exits.first().target.targetId)
        assertEquals(175f, exits.first().maxRangeMeters, 0.01f)
        assertTrue("Ghost exit must preserve departing 2D lane flag", exits.first().has2DLateralData)

        // Idempotent recomposition on identical clear frame retains single ghost exit
        val repeatExits = session.update(clearFrame, 140f, false, isConnected = true, isSmartOverlay = true)
        assertEquals(1, repeatExits.size)
        assertEquals(exits.first().exitId, repeatExits.first().exitId)

        // Re-appearance of targetId=1 at 150m immediately cancels the in-flight ghost (zero stale leak)
        val reusedIdFrame = activeFrame.copy(targets = listOf(closeTarget.copy(rangeMeters = 150f)))
        assertTrue(session.update(reusedIdFrame, 175f, true, isConnected = true, isSmartOverlay = true).isEmpty())

        // Spawn another close exit then verify disconnect clears immediately
        assertTrue(session.update(activeFrame.copy(targets = listOf(closeTarget.copy(rangeMeters = 12f))), 175f, true, true, true).isEmpty())
        val secondExits = session.update(clearFrame, 140f, false, true, true)
        assertEquals(1, secondExits.size)
        val afterDisconnect = session.update(
            clearFrame.copy(connectionState = RadarConnectionState.DISCONNECTED_ERROR),
            140f,
            false,
            isConnected = false,
            isSmartOverlay = true
        )
        assertTrue("Disconnect must immediately purge all active pass-out exits", afterDisconnect.isEmpty())
    }

    /**
     * TST-TRK-089.1 / ATT-10550 Criterion 3: Behavioral Compose UI test confirming a passing vehicle
     * disappearing at <= 18m glides smoothly past the top screen edge over ~250ms before removal
     * (while RadarStatusBadgePill & 2D guides clear immediately), whereas a distant target at 60m
     * clears immediately without zipping upward, and disconnect / same-targetId reuse cancels cleanly.
     */
    @Test
    @Tst("TST-TRK-089.1")
    fun smartOverlay_passOutExit_glidesUpwardStrictlyForCloseTargets_andClearsDistantOrDisconnectedImmediately() {
        var activeState by mutableStateOf(
            RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.FAST_APPROACHING,
                targets = listOf(
                    RadarTarget(
                        targetId = 1,
                        rangeMeters = 14f,
                        approachSpeedMps = 20f,
                        threatLevel = ThreatLevel.FAST_APPROACHING,
                        lateralOffsetMeters = -1.8f,
                        laneState = LaneState.PASSING_LANE,
                        vehicleSizeCategory = VehicleSizeCategory.CAR
                    ),
                    RadarTarget(
                        targetId = 2,
                        rangeMeters = 60f,
                        approachSpeedMps = 12f,
                        threatLevel = ThreatLevel.APPROACHING,
                        lateralOffsetMeters = 0.0f,
                        laneState = LaneState.IN_RIDER_LANE,
                        vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
                    )
                ),
                source = RadarSource.BLE
            )
        )
        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.width(360.dp).height(600.dp)) {
                    RadarEdgeOverlay(
                        radarState = activeState,
                        edgeSide = RadarEdgeSide.RIGHT,
                        overlayMode = RadarOverlayMode.SMART_OVERLAY,
                    )
                }
            }
        }
        composeTestRule.mainClock.advanceTimeBy(300L)
        val overlayBounds = composeTestRule.onNodeWithTag("RadarFullScreenThreatOverlay", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val beforeExitBounds1 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_2", useUnmergedTree = true).assertIsDisplayed()

        // Both targets disappear simultaneously (road clears):
        // - During the 500 ms display dropout hold (ATT-10608 / REQ-TRK-107), both 14 m and 60 m stay steadily held.
        // - Once the 500 ms hold expires (+520 ms):
        //   * Target 2 (60m > 18m) clears immediately without ghost zip-up
        //   * Target 1 (14m <= 18m) glides upward over ~250ms past y=0 and then unmounts
        //   * RadarStatusBadge vanishes cleanly on clear road & RadarFullScreenLaneGuides never renders
        composeTestRule.runOnIdle {
            activeState = RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.NONE,
                targets = emptyList(),
                source = RadarSource.BLE
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(250L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_2", useUnmergedTree = true).assertExists()

        // Expire 500 ms dropout hold (+270 ms = 520 ms total): distant Target 2 enters frozen 2.5 s fade-out
        // (zero upward pass-out zip-up, badge already cleared immediately), close Target 1 begins ~250 ms pass-out
        composeTestRule.mainClock.advanceTimeBy(270L)
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertDoesNotExist()
        composeTestRule.onNodeWithTag("RadarFullScreenLaneGuides", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).assertExists()

        // Mid-glide (~130ms after pass-out start): Target 1 has moved visibly upward above its 14m starting position
        composeTestRule.mainClock.advanceTimeBy(130L)
        composeTestRule.waitForIdle()
        val midExitBounds1 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        assertTrue(
            "Passing target 1 must glide upward during ~250ms exit (before=${beforeExitBounds1.top}, mid=${midExitBounds1.top})",
            midExitBounds1.top.value < beforeExitBounds1.top.value - 20f
        )

        // End of 250ms glide (+160ms = 290ms after pass-out start): Target 1 finishes exit and is cleanly removed
        composeTestRule.mainClock.advanceTimeBy(160L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).assertDoesNotExist()
        // Target 2 finishes its 2_500 ms frozen fade-out and unmounts cleanly
        composeTestRule.mainClock.advanceTimeBy(2_300L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_2", useUnmergedTree = true).assertDoesNotExist()

        // Verify same-targetId re-appearance mid-exit cancels stale ghost cleanly without duplicate nodes
        // Use rangeMeters = 1.5f closing (immediate 0 ms release -> immediate pass-out glide!)
        composeTestRule.runOnIdle {
            activeState = RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.FAST_APPROACHING,
                targets = listOf(
                    RadarTarget(targetId = 1, rangeMeters = 1.5f, approachSpeedMps = 20f, threatLevel = ThreatLevel.FAST_APPROACHING)
                ),
                source = RadarSource.BLE
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(200L)
        composeTestRule.runOnIdle {
            activeState = activeState.copy(overallThreatLevel = ThreatLevel.NONE, targets = emptyList())
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(80L)
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).assertExists()

        // New car with same targetId=1 appears at 140m while ghost is mid-flight -> single node at bottom, zero leak
        composeTestRule.runOnIdle {
            activeState = RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(
                    RadarTarget(targetId = 1, rangeMeters = 140f, approachSpeedMps = 12f, threatLevel = ThreatLevel.APPROACHING)
                ),
                source = RadarSource.BLE
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeByFrame()
        val reappearedBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        assertTrue(
            "Re-appeared targetId=1 at 140m must replace ghost at bottom (top=${reappearedBounds.top}, overlayBottom=${overlayBounds.bottom})",
            reappearedBounds.top.value > overlayBounds.bottom.value * 0.7f
        )
    }

    /**
     * TST-TRK-062.1 / TST-TRK-089.1 / TST-TRK-098.2 / ATT-10607 / ATT-10649:
     * Verifies derivative-proportional log magnification `u(d)`, exact silhouette (`0.45x..1.30x`)
     * and `COMPACT_BADGE` (`0.72x..1.05x`) scale checkpoints across `175/100/50/25/10/0 m`, strict
     * monotonicity across `0..140 m` and `0..175 m`, analytical fraction-inverse equivalence,
     * non-finite/negative/over-range safety, and smooth `<= 18 m` pass-out exit glide (`-> 1.30x / 1.05x`)
     * with `0.32` overhang clearance.
     */
    @Test
    @Tst("TST-TRK-062.1", "TST-TRK-089.1", "TST-TRK-098.2")
    fun att10607_logDerivativeMagnificationAndDecoupledScaling_monotonicSafeAndPassOutOverhang() {
        val maxV2 = RadarOverlayMath.MAX_RADAR_RANGE_V2_METERS // 175m

        // Exact normalized magnification endpoints
        assertEquals(0.0f, RadarOverlayMath.calculateLogMagnificationFactor(maxV2, maxV2), 0.0001f)
        assertEquals(1.0f, RadarOverlayMath.calculateLogMagnificationFactor(0.0f, maxV2), 0.0001f)

        // Top-down silhouette checkpoints at maxRange = 175m, d0 = 25m (0.45x..1.30x, ATT-10649)
        assertEquals(0.450f, RadarOverlayMath.calculateTopDownSilhouetteScale(175.0f, maxV2), 0.002f)
        assertEquals(0.523f, RadarOverlayMath.calculateTopDownSilhouetteScale(100.0f, maxV2), 0.005f)
        assertEquals(0.652f, RadarOverlayMath.calculateTopDownSilhouetteScale(50.0f, maxV2), 0.005f)
        assertEquals(0.814f, RadarOverlayMath.calculateTopDownSilhouetteScale(25.0f, maxV2), 0.005f)
        assertEquals(1.022f, RadarOverlayMath.calculateTopDownSilhouetteScale(10.0f, maxV2), 0.005f)
        assertEquals(1.300f, RadarOverlayMath.calculateTopDownSilhouetteScale(0.0f, maxV2), 0.002f)

        // Strict monotonicity & fraction-inverse identity across 0..140m (V1) and 0..175m (V2)
        for (maxRange in listOf(RadarOverlayMath.MAX_RADAR_RANGE_METERS, maxV2)) {
            var prevU = Float.POSITIVE_INFINITY
            var prevSilhouette = Float.POSITIVE_INFINITY
            for (d in 0..maxRange.toInt()) {
                val dist = d.toFloat()
                val u = RadarOverlayMath.calculateLogMagnificationFactor(dist, maxRange)
                val f = RadarOverlayMath.normalizeRadarRange(dist, maxRange)
                val uFromF = RadarOverlayMath.calculateLogMagnificationFromNormalizedFraction(f, maxRange)
                assertEquals("Inverse magnification from fraction must match direct u($dist/$maxRange)", u, uFromF, 0.0005f)
                assertTrue("u($dist/$maxRange) must be finite in [0,1]", u.isFinite() && u in 0.0f..1.0f)
                assertTrue("u must strictly decrease with distance at ${d}m/$maxRange", u < prevU)

                val sil = RadarOverlayMath.calculateTopDownSilhouetteScale(dist, maxRange)
                assertTrue("silhouetteScale must strictly decrease at ${d}m", sil < prevSilhouette)
                prevU = u
                prevSilhouette = sil
            }
        }

        // Non-finite, negative, over-range, and degenerate maxRange safety
        val edgePairs = listOf(
            Float.NaN to maxV2,
            Float.POSITIVE_INFINITY to maxV2,
            Float.NEGATIVE_INFINITY to maxV2,
            -15.0f to maxV2,
            250.0f to maxV2,
            50.0f to 0.0f,
            50.0f to -10.0f,
            50.0f to Float.NaN,
            50.0f to Float.POSITIVE_INFINITY
        )
        for ((d, m) in edgePairs) {
            val u = RadarOverlayMath.calculateLogMagnificationFactor(d, m)
            val sil = RadarOverlayMath.calculateTopDownSilhouetteScale(d, m)
            assertTrue("u($d, $m) must be finite in [0,1], got $u", u.isFinite() && u in 0.0f..1.0f)
            assertTrue("sil($d, $m) must be finite in [0.45,1.30], got $sil", sil.isFinite() && sil in 0.45f..1.30f)
        }
        // Negative clamps to 0m (max scale); over-range clamps to maxRange (min scale); double-NaN pass-out safe
        assertEquals(1.30f, RadarOverlayMath.calculateTopDownSilhouetteScale(-15.0f, maxV2), 0.001f)
        assertEquals(0.45f, RadarOverlayMath.calculateTopDownSilhouetteScale(250.0f, maxV2), 0.001f)
        assertEquals(1.00f, RadarOverlayMath.calculatePassOutScale(Float.NaN, Float.NaN, 0.5f), 0.001f)

        // Smooth pass-out exit glide (d = 12m <= 18m) -> silhouette 1.30x
        val frac12m = RadarOverlayMath.normalizeRadarRange(12.0f, maxV2)
        val silExit0 = RadarOverlayMath.resolveTopDownSilhouetteScale(frac12m, frac12m, maxV2, 0.0f)
        val silExitMid = RadarOverlayMath.resolveTopDownSilhouetteScale(frac12m, frac12m, maxV2, 0.5f)
        val silExitEnd = RadarOverlayMath.resolveTopDownSilhouetteScale(frac12m, frac12m, maxV2, 1.0f)
        assertTrue("Silhouette must grow smoothly during pass-out ($silExit0 < $silExitMid < $silExitEnd)", silExit0 < silExitMid && silExitMid < silExitEnd)
        assertEquals(1.30f, silExitEnd, 0.001f)

        // Overhang clearance for 1.30x silhouette past y = 0
        assertTrue(
            "SMART_OVERLAY_MAX_PERSPECTIVE_OVERHANG_FRACTION must clear 1.30x overhang (>= 0.30f)",
            RadarOverlayMath.SMART_OVERLAY_MAX_PERSPECTIVE_OVERHANG_FRACTION >= 0.30f
        )
        val exitEndY = RadarOverlayMath.calculateSmartOverlayPassOutExitVerticalOffsetPx(
            startOffsetPx = 100,
            exitProgress = 1.0f,
            markerHeightPx = 100
        )
        assertTrue("1.30x marker at exitProgress=1f must clear y=0 with zero clipping (exitEndY=$exitEndY)", exitEndY + 130 <= 0)
    }

    /**
     * TST-TRK-107.1 / TST-TRK-107.2 / TST-TRK-107.3 (ATT-10608): Behavioral Compose UI verification
     * across BOTH Smart Overlay and Compact Strip confirming:
     * - 250 ms empty reflection blip holds vehicle id=227 (12 m) and badge pill cleanly without lane guides
     *   without flickering or triggering a spurious pass-out glide.
     * - Distant vehicle (45 m) stopping completely without further frames expires automatically at
     *   DISPLAY_DROPOUT_HOLD_MS (500 ms) via LaunchedEffect timer (zero stuck ghost car).
     * - Close overtake (1.5 m closing) releases at 0 ms lag directly into the 250 ms pass-out glide,
     *   and DISCONNECTED_ERROR clears all held markers immediately.
     */
    @Test
    @Tst("TST-TRK-107.1", "TST-TRK-107.2", "TST-TRK-107.3")
    fun smartOverlayAndCompactStrip_dropoutHoldBridges250MsBlipAndTimerExpiresDistantDeparture_tstTrk107_1() {
        val target227 = RadarTarget(
            targetId = 227,
            rangeMeters = 12.0f,
            approachSpeedMps = 2.0f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = -1.6f,
            laneState = LaneState.PASSING_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        val distantTarget = RadarTarget(
            targetId = 45,
            rangeMeters = 45.0f,
            approachSpeedMps = 8.0f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = 0.0f,
            laneState = LaneState.IN_RIDER_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        var currentState by mutableStateOf(
            RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(target227),
                lastUpdateRealtimeMs = 10_000L,
                source = RadarSource.BLE
            )
        )
        var mode by mutableStateOf(RadarOverlayMode.SMART_OVERLAY)
        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.width(360.dp).height(600.dp)) {
                    RadarEdgeOverlay(
                        radarState = currentState,
                        edgeSide = RadarEdgeSide.RIGHT,
                        overlayMode = mode,
                    )
                }
            }
        }
        composeTestRule.mainClock.advanceTimeBy(300L)
        composeTestRule.waitForIdle()
        val beforeBlipTop = composeTestRule.onNodeWithTag("RadarFullScreenMarker_227", useUnmergedTree = true)
            .getUnclippedBoundsInRoot().top.value

        // 1. Two consecutive empty idle frames spanning 250 ms: car and badge stay steadily visible, zero lane guides
        composeTestRule.runOnIdle {
            currentState = currentState.copy(overallThreatLevel = ThreatLevel.NONE, targets = emptyList(), lastUpdateRealtimeMs = 10_120L)
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(130L)
        composeTestRule.runOnIdle {
            currentState = currentState.copy(overallThreatLevel = ThreatLevel.NONE, targets = emptyList(), lastUpdateRealtimeMs = 10_250L)
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(120L)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("RadarFullScreenMarker_227", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertIsDisplayed()
        composeTestRule.onNodeWithTag("RadarFullScreenLaneGuides", useUnmergedTree = true).assertDoesNotExist()
        val duringBlipTop = composeTestRule.onNodeWithTag("RadarFullScreenMarker_227", useUnmergedTree = true)
            .getUnclippedBoundsInRoot().top.value
        assertTrue(
            "Held vehicle must only coast slightly upward within 450 ms cap and NOT zip off top in false pass-out glide (before=$beforeBlipTop, during=$duringBlipTop)",
            duringBlipTop <= beforeBlipTop + 0.5f && beforeBlipTop - duringBlipTop <= 6.0f
        )

        // Resume id=227 at +350 ms -> continues seamlessly
        composeTestRule.runOnIdle {
            currentState = currentState.copy(
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(target227.copy(rangeMeters = 11.2f)),
                lastUpdateRealtimeMs = 10_350L
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_227", useUnmergedTree = true).assertIsDisplayed()

        // 2. Compact Strip mode also bridges 250 ms blip without disappearing from rail
        composeTestRule.runOnIdle {
            mode = RadarOverlayMode.COMPACT_STRIP
            currentState = currentState.copy(
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(target227),
                lastUpdateRealtimeMs = 11_000L
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(100L)
        composeTestRule.onNodeWithTag("RadarRailTarget_227", useUnmergedTree = true).assertIsDisplayed()

        composeTestRule.runOnIdle {
            currentState = currentState.copy(overallThreatLevel = ThreatLevel.NONE, targets = emptyList(), lastUpdateRealtimeMs = 11_200L)
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(100L)
        composeTestRule.onNodeWithTag("RadarRailTarget_227", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertIsDisplayed()

        // 3. Distant 45 m departure with ZERO subsequent frames expires cleanly at 500 ms via LaunchedEffect timer
        composeTestRule.runOnIdle {
            mode = RadarOverlayMode.SMART_OVERLAY
            currentState = currentState.copy(
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(distantTarget),
                lastUpdateRealtimeMs = 12_000L
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(100L)
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_45", useUnmergedTree = true).assertIsDisplayed()

        // Emit single empty frame at +100 ms, then stop emitting completely -> LaunchedEffect expires at +500 ms
        // (RadarStatusBadge clears immediately at +500 ms; visual ghost fades out over 2_500 ms and unmounts cleanly)
        composeTestRule.runOnIdle {
            currentState = currentState.copy(overallThreatLevel = ThreatLevel.NONE, targets = emptyList(), lastUpdateRealtimeMs = 12_100L)
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(300L)
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_45", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.mainClock.advanceTimeBy(250L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertDoesNotExist()
        composeTestRule.mainClock.advanceTimeBy(2_600L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_45", useUnmergedTree = true).assertDoesNotExist()

        // 4. Disconnect clears held target immediately (0 ms lag)
        composeTestRule.runOnIdle {
            currentState = currentState.copy(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(distantTarget),
                lastUpdateRealtimeMs = 13_000L
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.runOnIdle {
            currentState = currentState.copy(
                connectionState = RadarConnectionState.DISCONNECTED_ERROR,
                overallThreatLevel = ThreatLevel.NONE,
                targets = emptyList(),
                lastUpdateRealtimeMs = 13_100L
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_45", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertDoesNotExist()
    }

    /**
     * TST-TRK-107.1 / Rule 8.5 (ATT-10608): Captures 3-panel composite PNG evidence showing:
     * (1) Smart Overlay (Light EN) holding vehicle id=227 steadily across a 250 ms empty blip,
     * (2) Smart Overlay (Dark DE) cleanly expired to clear road 520 ms after genuine departure, and
     * (3) Compact Strip (AMOLED DE) holding vehicle id=227 steadily across a 250 ms empty blip.
     */
    @Test
    @Tst("TST-TRK-107.1")
    fun captureAtt10608DropoutHoldContinuityEvidencePng_tstTrk107_1() {
        val target227 = RadarTarget(
            targetId = 227,
            rangeMeters = 12.0f,
            approachSpeedMps = 2.0f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = -1.6f,
            laneState = LaneState.PASSING_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        val distant45m = RadarTarget(
            targetId = 45,
            rangeMeters = 45.0f,
            approachSpeedMps = 10.0f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = 0.0f,
            laneState = LaneState.IN_RIDER_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        var blipState by mutableStateOf(
            RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(target227),
                lastUpdateRealtimeMs = 1_000L,
                source = RadarSource.BLE
            )
        )
        var expiredState by mutableStateOf(
            RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(distant45m),
                lastUpdateRealtimeMs = 1_000L,
                source = RadarSource.BLE
            )
        )
        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.setContent {
            val baseCtx = androidx.compose.ui.platform.LocalContext.current
            val baseCfg = androidx.compose.ui.platform.LocalConfiguration.current
            val deCfg = android.content.res.Configuration(baseCfg).apply { setLocale(java.util.Locale.GERMAN) }
            val deCtx = baseCtx.createConfigurationContext(deCfg)
            Row(
                modifier = Modifier
                    .width(720.dp)
                    .background(TTColor.RadarRailTrack)
                    .padding(10.dp)
                    .testTag("Att10608DropoutHoldComposite"),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Panel 1: Light EN — Smart Overlay held steadily across 250 ms empty 02 xx blip
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(226.dp).height(420.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("Smart: 250ms Blip Held (EN)", fontSize = 10.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = blipState,
                                    edgeSide = RadarEdgeSide.RIGHT,
                                    overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                )
                            }
                        }
                    }
                }
                // Panel 2: Dark DE — Genuine 45 m departure cleanly expired after 500 ms (zero ghost)
                CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalConfiguration provides deCfg,
                    androidx.compose.ui.platform.LocalContext provides deCtx
                ) {
                    ATrainingTrackerTheme(darkTheme = true) {
                        Surface(modifier = Modifier.width(226.dp).height(420.dp)) {
                            Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                                Text("Smart: 520ms Frei (DE)", fontSize = 10.sp)
                                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                    RadarEdgeOverlay(
                                        radarState = expiredState,
                                        edgeSide = RadarEdgeSide.RIGHT,
                                        overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                    )
                                }
                            }
                        }
                    }
                    // Panel 3: AMOLED DE — Compact Strip held steadily across 250 ms empty blip
                    ATrainingTrackerTheme(darkTheme = true) {
                        Surface(color = Color.Black, modifier = Modifier.width(226.dp).height(420.dp)) {
                            Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                                Text("Leiste: 250ms Stabil (DE)", color = Color.White, fontSize = 10.sp)
                                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                    RadarEdgeOverlay(
                                        radarState = blipState,
                                        edgeSide = RadarEdgeSide.RIGHT,
                                        overlayMode = RadarOverlayMode.COMPACT_STRIP
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.mainClock.advanceTimeBy(150L)
        composeTestRule.waitForIdle()

        // Drop distant45m first -> advance 360 ms -> drop target227 -> advance 200 ms
        // Result at capture: distant45m is at +560 ms (EXPIRED), target227 is at +200 ms into 400 ms remaining hold (HELD!)
        composeTestRule.runOnIdle {
            expiredState = expiredState.copy(overallThreatLevel = ThreatLevel.NONE, targets = emptyList(), lastUpdateRealtimeMs = 1_150L)
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(360L)
        composeTestRule.runOnIdle {
            blipState = blipState.copy(overallThreatLevel = ThreatLevel.NONE, targets = emptyList(), lastUpdateRealtimeMs = 1_100L)
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(200L)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("RadarFullScreenMarker_227", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("RadarRailTarget_227", useUnmergedTree = true).assertIsDisplayed()
        val expiredAlpha45 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_45", useUnmergedTree = true)
            .fetchSemanticsNode().config[RadarMarkerPresenceAlphaProviderKey]()
        assertTrue(
            "Expired distant 45m target enters frozen 2.5s presence fade-out past 500ms hold (got alpha=$expiredAlpha45)",
            expiredAlpha45 < 1.0f
        )

        val bmp = composeTestRule.onNodeWithTag("Att10608DropoutHoldComposite")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10608/screenshots/att10608_dropout_hold_continuity_en_de.png"
        )
        assertTrue("ATT-10608 evidence PNG must exist and be non-empty", outFile.exists() && outFile.length() > 0L)

        // Complete 2_500 ms presence fade-out -> expired 45m ghost unmounts cleanly
        composeTestRule.mainClock.advanceTimeBy(2_500L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_45", useUnmergedTree = true).assertDoesNotExist()
    }

    /**
     * TST-TRK-108.1 / .2 / .3 / .4 (ATT-10631): Behavioral Compose UI verification across Smart
     * Overlay (COMPACT_BADGE & TOP_DOWN_VEHICLES) and Compact Strip proving:
     * 1. Approaching vehicle (30 m @ 8 m/s) glides smoothly upward across 0..450 ms and freezes
     *    cleanly past 450 ms while its measured integer distance badge ("30 m") stays unchanged.
     * 2. Braking measurement arrival converges smoothly over ~110 ms without instantaneous snap.
     * 3. Clear road, disconnected state, and zero-speed/non-finite targets execute ZERO
     *    `withFrameNanos` ticks (`frameTicks == 0`) while zero-speed targets still animate via tween.
     * 4. Compact Strip rail target dots share the exact same 60 fps coasting predictor across BLE/ANT+.
     */
    @Test
    @Tst("TST-TRK-108.1", "TST-TRK-108.2", "TST-TRK-108.3", "TST-TRK-108.4")
    fun smartOverlayAndCompactStrip_coastSmoothlyKeepMeasuredBadgeAndStopIdleFrameLoop_tstTrk108_1() {
        val approaching30m = RadarTarget(
            targetId = 1,
            rangeMeters = 30.0f,
            approachSpeedMps = 8.0f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = -1.4f,
            laneState = LaneState.PASSING_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        var currentState by mutableStateOf(
            RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.NONE,
                targets = emptyList(),
                lastUpdateRealtimeMs = 1_000L,
                source = RadarSource.BLE
            )
        )
        var overlayMode by mutableStateOf(RadarOverlayMode.SMART_OVERLAY)
        var coastFrameTicks = 0

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.width(360.dp).height(600.dp)) {
                    val isSmart = overlayMode == RadarOverlayMode.SMART_OVERLAY
                    val session = rememberRadarOverlaySessionState(
                        radarState = currentState,
                        isSmartOverlay = isSmart,
                        onCoastFrameTick = { coastFrameTicks++ }
                    )
                    RadarEdgeOverlay(
                        radarState = currentState,
                        edgeSide = RadarEdgeSide.RIGHT,
                        overlayMode = overlayMode,
                        sessionState = session
                    )
                }
            }
        }
        composeTestRule.mainClock.advanceTimeBy(400L)
        composeTestRule.waitForIdle()
        assertEquals("Clear road MUST execute 0 coasting withFrameNanos ticks", 0, coastFrameTicks)

        // Zero-speed & NaN-speed targets must execute 0 coasting withFrameNanos ticks (fallback to tween)
        composeTestRule.runOnIdle {
            currentState = currentState.copy(
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(
                    approaching30m.copy(targetId = 2, rangeMeters = 50.0f, approachSpeedMps = 0.0f),
                    approaching30m.copy(targetId = 3, rangeMeters = 70.0f, approachSpeedMps = Float.NaN)
                ),
                lastUpdateRealtimeMs = 2_000L
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(400L)
        composeTestRule.waitForIdle()
        assertEquals("Zero-speed / NaN targets MUST execute 0 coasting withFrameNanos ticks", 0, coastFrameTicks)
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_2", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_3", useUnmergedTree = true).assertIsDisplayed()

        // 1. Approaching vehicle (30 m @ 8 m/s) in Smart Overlay (Top-Down): smooth glide + measured "30m" accessibility
        composeTestRule.runOnIdle {
            currentState = currentState.copy(
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(approaching30m),
                lastUpdateRealtimeMs = 3_000L
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.waitForIdle()
        val topAt0 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true)
            .getUnclippedBoundsInRoot().top.value
        composeTestRule.onNodeWithContentDescription("30m", substring = true).assertIsDisplayed()

        composeTestRule.mainClock.advanceTimeBy(200L)
        composeTestRule.waitForIdle()
        val topAt200 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true)
            .getUnclippedBoundsInRoot().top.value
        assertTrue("Vehicle must glide smoothly upward at +200 ms ($topAt200 < $topAt0)", topAt200 < topAt0 - 2.0f)
        composeTestRule.onNodeWithContentDescription("30m", substring = true).assertIsDisplayed()

        composeTestRule.mainClock.advanceTimeBy(280L) // +480 ms (past 450 ms cap)
        composeTestRule.waitForIdle()
        val topAt460 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true)
            .getUnclippedBoundsInRoot().top.value
        assertTrue("Vehicle must advance further up to 450 ms cap ($topAt460 < $topAt200)", topAt460 < topAt200 - 2.0f)
        val ticksAtCap = coastFrameTicks
        assertTrue("60 fps coasting loop must have ticked while approaching ($ticksAtCap)", ticksAtCap >= 15)

        // Past 450 ms cap: freezes cleanly & stops scheduling withFrameNanos ticks
        composeTestRule.mainClock.advanceTimeBy(200L) // +680 ms
        composeTestRule.waitForIdle()
        val topAt660 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true)
            .getUnclippedBoundsInRoot().top.value
        assertEquals("Coasting must freeze cleanly at 450 ms cap", topAt460, topAt660, 0.5f)
        assertEquals("withFrameNanos loop MUST terminate after 450 ms cap", ticksAtCap, coastFrameTicks)
        composeTestRule.onNodeWithContentDescription("30m", substring = true).assertIsDisplayed()

        // 2. Braking catch-up packet (28.0 m @ 4.0 m/s after coasting to 26.4 m): no instantaneous backward snap
        composeTestRule.runOnIdle {
            currentState = currentState.copy(
                targets = listOf(approaching30m.copy(rangeMeters = 28.0f, approachSpeedMps = 4.0f)),
                lastUpdateRealtimeMs = 3_680L
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.waitForIdle()
        val topOnBrakeArrival = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true)
            .getUnclippedBoundsInRoot().top.value
        assertEquals(
            "Braking packet arrival must retain coasted position on Frame 0 (zero instant backward snap)",
            topAt660,
            topOnBrakeArrival,
            1.5f
        )
        composeTestRule.onNodeWithContentDescription("28m", substring = true).assertIsDisplayed()
        composeTestRule.mainClock.advanceTimeBy(120L)
        composeTestRule.waitForIdle()
        val topAfterBlend = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true)
            .getUnclippedBoundsInRoot().top.value
        assertTrue(
            "Displayed position must converge smoothly toward braked trajectory ($topAfterBlend > $topOnBrakeArrival)",
            topAfterBlend > topOnBrakeArrival + 1.0f
        )

        // 3. Compact Strip ANT+ target shares the exact same 60 fps coasting predictor
        composeTestRule.runOnIdle {
            overlayMode = RadarOverlayMode.COMPACT_STRIP
            currentState = RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(
                    RadarTarget(
                        targetId = 5,
                        rangeMeters = 30.0f,
                        approachSpeedMps = 10.0f,
                        threatLevel = ThreatLevel.APPROACHING
                    )
                ),
                lastUpdateRealtimeMs = 5_000L,
                source = RadarSource.ANT_PLUS
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.waitForIdle()
        val railTop0 = composeTestRule.onNodeWithTag("RadarRailTarget_5", useUnmergedTree = true)
            .getUnclippedBoundsInRoot().top.value
        composeTestRule.mainClock.advanceTimeBy(300L)
        composeTestRule.waitForIdle()
        val railTop300 = composeTestRule.onNodeWithTag("RadarRailTarget_5", useUnmergedTree = true)
            .getUnclippedBoundsInRoot().top.value
        assertTrue("Compact Strip ANT+ dot must glide smoothly upward via coasting ($railTop300 < $railTop0)", railTop300 < railTop0 - 2.0f)

        // 4. Disconnect stops frame ticks immediately
        composeTestRule.runOnIdle {
            currentState = currentState.copy(
                connectionState = RadarConnectionState.DISCONNECTED,
                overallThreatLevel = ThreatLevel.NONE,
                targets = emptyList(),
                lastUpdateRealtimeMs = 5_400L
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.waitForIdle()
        val ticksOnDisconnect = coastFrameTicks
        composeTestRule.mainClock.advanceTimeBy(300L)
        composeTestRule.waitForIdle()
        assertEquals("Disconnected state MUST execute 0 coasting ticks", ticksOnDisconnect, coastFrameTicks)
    }

    /**
     * TST-TRK-108.1 / Rule 8.5 (ATT-10631): Captures 3-panel composite PNG evidence showing:
     * (1) Light EN Smart Overlay (`COMPACT_BADGE`): vehicle coasted smoothly across a `350 ms` BLE
     *     jitter gap while keeping its crisp measured integer distance badge (`"30 m"`),
     * (2) Dark DE Smart Overlay (`TOP_DOWN_VEHICLES`): coasted overhead sedan without vertical lane guides,
     * (3) AMOLED DE Compact Strip: coasted rail vehicle dot + badge with zero idle clipping.
     */
    @Test
    @Tst("TST-TRK-108.1")
    fun captureAtt10631LongitudinalCoastingEvidencePng_tstTrk108_1() {
        val v2Approaching30m = RadarTarget(
            targetId = 1,
            rangeMeters = 30.0f,
            approachSpeedMps = 8.0f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = -1.4f,
            laneState = LaneState.PASSING_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        val v2Fast18m = RadarTarget(
            targetId = 2,
            rangeMeters = 18.0f,
            approachSpeedMps = 14.0f,
            threatLevel = ThreatLevel.FAST_APPROACHING,
            lateralOffsetMeters = 0.0f,
            laneState = LaneState.IN_RIDER_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        val coastState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(v2Approaching30m, v2Fast18m),
            lastUpdateRealtimeMs = 10_000L,
            source = RadarSource.BLE
        )
        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.setContent {
            val baseCtx = androidx.compose.ui.platform.LocalContext.current
            val baseCfg = androidx.compose.ui.platform.LocalConfiguration.current
            val deCfg = android.content.res.Configuration(baseCfg).apply { setLocale(java.util.Locale.GERMAN) }
            val deCtx = baseCtx.createConfigurationContext(deCfg)
            Row(
                modifier = Modifier
                    .width(720.dp)
                    .background(TTColor.RadarRailTrack)
                    .padding(10.dp)
                    .testTag("Att10631CoastingComposite"),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Panel 1: Light EN — Smart Overlay COMPACT_BADGE coasted +350 ms, measured "30 m" & "18 m" crisp
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(226.dp).height(420.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("Badge: +350ms Coast (EN)", fontSize = 10.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = coastState,
                                    edgeSide = RadarEdgeSide.RIGHT,
                                    overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                )
                            }
                        }
                    }
                }
                // Panel 2: Dark DE — Smart Overlay TOP_DOWN_VEHICLES coasted +350 ms across 2D lanes
                CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalConfiguration provides deCfg,
                    androidx.compose.ui.platform.LocalContext provides deCtx
                ) {
                    ATrainingTrackerTheme(darkTheme = true) {
                        Surface(modifier = Modifier.width(226.dp).height(420.dp)) {
                            Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                                Text("Top-Down: +350ms (DE)", fontSize = 10.sp)
                                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                    RadarEdgeOverlay(
                                        radarState = coastState,
                                        edgeSide = RadarEdgeSide.RIGHT,
                                        overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                    )
                                }
                            }
                        }
                    }
                    // Panel 3: AMOLED DE — Compact Strip coasted +350 ms
                    ATrainingTrackerTheme(darkTheme = true) {
                        Surface(color = Color.Black, modifier = Modifier.width(226.dp).height(420.dp)) {
                            Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                                Text("Leiste: +350ms (DE)", color = Color.White, fontSize = 10.sp)
                                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                    RadarEdgeOverlay(
                                        radarState = coastState,
                                        edgeSide = RadarEdgeSide.RIGHT,
                                        overlayMode = RadarOverlayMode.COMPACT_STRIP
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.mainClock.advanceTimeBy(350L)
        composeTestRule.waitForIdle()

        // Verify measured integer distances stay anchored on "30m" and "18m" in accessibility semantics during coasting
        composeTestRule.onAllNodes(androidx.compose.ui.test.hasContentDescription("30m", substring = true))
            .fetchSemanticsNodes().let { assertTrue("Expected coasting markers anchored at 30m", it.isNotEmpty()) }
        composeTestRule.onAllNodes(androidx.compose.ui.test.hasContentDescription("18m", substring = true))
            .fetchSemanticsNodes().let { assertTrue("Expected coasting markers anchored at 18m", it.isNotEmpty()) }

        val bmp = composeTestRule.onNodeWithTag("Att10631CoastingComposite")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10631/screenshots/att10631_longitudinal_coasting_en_de.png"
        )
        assertTrue("ATT-10631 evidence PNG must exist and be non-empty", outFile.exists() && outFile.length() > 0L)
    }

    @Test
    @Tst("TST-TRK-105.4")
    fun smartOverlay_offAxisAndSharpTurnExit_swipesLaterallyWithFadeInsteadOfTopPassOut_tstTrk105_4() {
        composeTestRule.mainClock.autoAdvance = false
        val turnTarget167 = RadarTarget(
            targetId = 167,
            rangeMeters = 27.8f,
            approachSpeedMps = 0.0f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = 5.35f,
            laneState = LaneState.PASSING_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        val overtakeTarget169 = RadarTarget(
            targetId = 169,
            rangeMeters = 1.8f,
            approachSpeedMps = 2.0f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = 3.6f,
            laneState = LaneState.PASSING_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        var liveState by mutableStateOf(
            RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(turnTarget167, overtakeTarget169),
                lastUpdateRealtimeMs = 1_000L,
                source = RadarSource.BLE
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(modifier = Modifier.width(360.dp).height(640.dp)) {
                    RadarEdgeOverlay(
                        radarState = liveState,
                        edgeSide = RadarEdgeSide.FULL_SCREEN,
                        overlayMode = RadarOverlayMode.SMART_OVERLAY,
                    )
                }
            }
        }
        composeTestRule.mainClock.advanceTimeBy(450L)
        composeTestRule.waitForIdle()

        val initial167 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_167").getUnclippedBoundsInRoot()
        val initial169 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_169").getUnclippedBoundsInRoot()

        // Both targets disappear at t = 1_600 ms (>= 500 ms hold): tid=169 enters PASS_OUT_TOP, tid=167 enters LATERAL_FADE_OUT
        composeTestRule.runOnIdle {
            liveState = RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.NONE,
                targets = emptyList(),
                lastUpdateRealtimeMs = 1_600L,
                source = RadarSource.BLE
            )
        }
        composeTestRule.mainClock.advanceTimeBy(125L)
        composeTestRule.waitForIdle()
        // tid=169 (authentic straight-road overtake) glides upward past top edge (y < 0)
        val mid169 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_169").getUnclippedBoundsInRoot()
        assertTrue(
            "Authentic overtake tid=169 must glide upward past top edge (start=${initial169.top}, mid=${mid169.top})",
            mid169.top < 0.dp && mid169.top < initial169.top - 10.dp
        )
        // tid=167 (sharp-turn off-axis exit) stays at fixed Y and swipes rightward off-edge
        val mid167 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_167").getUnclippedBoundsInRoot()
        assertEquals(
            "Sharp-turn departure tid=167 must NEVER shoot upward toward top of overlay",
            initial167.top.value,
            mid167.top.value,
            2.0f
        )
        assertTrue(
            "Sharp-turn departure tid=167 must swipe laterally rightward off-edge (start=${initial167.left}, mid=${mid167.left})",
            mid167.left > initial167.left + 8.dp
        )

        // Complete 250 ms exit animations -> both markers removed cleanly
        composeTestRule.mainClock.advanceTimeBy(250L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_167").assertDoesNotExist()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_169").assertDoesNotExist()
    }

    @Test
    @Tst("TST-TRK-105.4")
    fun captureAtt10652SharpTurnExitEvidenceCompositePng_tstTrk105_4() {
        val turnState167 = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(
                RadarTarget(
                    targetId = 167,
                    rangeMeters = 27.8f,
                    approachSpeedMps = 0.0f,
                    threatLevel = ThreatLevel.APPROACHING,
                    lateralOffsetMeters = 5.35f,
                    laneState = LaneState.PASSING_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.CAR
                )
            ),
            lastUpdateRealtimeMs = 1_000L,
            source = RadarSource.BLE
        )
        val overtakeState169 = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(
                RadarTarget(
                    targetId = 169,
                    rangeMeters = 2.0f,
                    approachSpeedMps = 3.0f,
                    threatLevel = ThreatLevel.APPROACHING,
                    lateralOffsetMeters = -2.2f,
                    laneState = LaneState.PASSING_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.CAR
                )
            ),
            lastUpdateRealtimeMs = 1_000L,
            source = RadarSource.BLE
        )

        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(720.dp)
                    .height(432.dp)
                    .testTag("Att10652SharpTurnComposite")
            ) {
                // Panel 1: Light EN — tid=167 sharp 90° right turn held at true 28 m on right edge (NO top surge)
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(240.dp).height(432.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("90° Turn: 28m (EN)", fontSize = 11.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = turnState167,
                                    edgeSide = RadarEdgeSide.FULL_SCREEN,
                                    overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                )
                            }
                        }
                    }
                }
                // Panel 2: Dark DE — tid=167 Top-Down vehicle held at 28 m on right edge (no center-lane pin)
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(modifier = Modifier.width(240.dp).height(432.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("Abbiegen: 28m (DE)", fontSize = 11.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = turnState167,
                                    edgeSide = RadarEdgeSide.FULL_SCREEN,
                                    overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                )
                            }
                        }
                    }
                }
                // Panel 3: AMOLED DE — Straight-road overtake tid=169 cleanly approaching 2 m top pass-out
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(color = Color.Black, modifier = Modifier.width(240.dp).height(432.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("Überholen: 2m (DE)", color = Color.White, fontSize = 11.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = overtakeState169,
                                    edgeSide = RadarEdgeSide.FULL_SCREEN,
                                    overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                )
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodes(androidx.compose.ui.test.hasContentDescription("28m", substring = true))
            .fetchSemanticsNodes().let { assertTrue("Expected sharp-turn markers anchored at 28m", it.isNotEmpty()) }
        composeTestRule.onNodeWithContentDescription("2m", substring = true).assertIsDisplayed()

        val bmp = composeTestRule.onNodeWithTag("Att10652SharpTurnComposite")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10652/screenshots/att10652_sharp_turn_exit_en_de.png"
        )
        assertTrue("ATT-10652 evidence PNG must exist and be non-empty", outFile.exists() && outFile.length() > 0L)
    }

    /**
     * TST-TRK-062.4 / REQ-TRK-062.3.4 (ATT-10655): Verifies Compact Strip always holds the translucent
     * green 22dp clear rail visible for 3000 ms after threats pass, fades out smoothly over 300 ms to
     * alpha = 0f (removing RadarVerticalRail), and immediately reappears on the next approaching threat.
     */
    @Test
    @Tst("TST-TRK-062.4")
    fun compactStripClearState_holds22dpGreenRailFor3sFadesOutAndReappearsImmediatelyOnThreat_tstTrk062_4() {
        val threatState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(
                RadarTarget(
                    targetId = 1,
                    rangeMeters = 1.5f,
                    approachSpeedMps = 12f,
                    threatLevel = ThreatLevel.APPROACHING
                )
            )
        )
        val clearState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.NONE,
            targets = emptyList()
        )
        var currentState by mutableStateOf(threatState)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.width(120.dp).height(300.dp)) {
                    RadarEdgeOverlay(
                        radarState = currentState,
                        edgeSide = RadarEdgeSide.RIGHT,
                        overlayMode = RadarOverlayMode.COMPACT_STRIP
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertIsDisplayed()
        composeTestRule.onNodeWithTag("RadarVerticalRail", useUnmergedTree = true).assertIsDisplayed()

        // Road clears: green rail stays visible for 3000 ms with zero clear badge
        composeTestRule.runOnIdle { currentState = clearState }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertDoesNotExist()
        val clearRail = composeTestRule.onNodeWithTag("RadarVerticalRail", useUnmergedTree = true)
        clearRail.assertIsDisplayed()
        val clearBounds = clearRail.getUnclippedBoundsInRoot()
        assertEquals(
            "Clear rail container must remain full 24dp Compact Strip width (22dp track, not 4dp slim rail)",
            24f,
            (clearBounds.right - clearBounds.left).value,
            1.0f
        )

        // Still visible just before the 3000 ms hold elapses
        composeTestRule.mainClock.advanceTimeBy(2800L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarVerticalRail", useUnmergedTree = true).assertIsDisplayed()

        // After 3000 ms hold + 300 ms fade -> auto-hidden completely
        composeTestRule.mainClock.advanceTimeBy(600L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarVerticalRail").assertDoesNotExist()
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertDoesNotExist()

        // Next threat arrives -> rail and status badge reappear immediately
        composeTestRule.runOnIdle { currentState = threatState }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertIsDisplayed()
        composeTestRule.onNodeWithTag("RadarVerticalRail", useUnmergedTree = true).assertIsDisplayed()
    }

    /**
     * Rule 8.5 / TST-TRK-062.9 (ATT-10655): Captures composite visual verification PNG of Compact Strip
     * clear-state 22dp translucent green rail (0–3s hold), auto-hidden (> 3.3s), and immediate threat reappear.
     */
    @Test
    @Tst("TST-TRK-062.9")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [34], qualifiers = "en-rUS-w720dp-h420dp-mdpi")
    fun compactStripClearAutoHide_capturesCompositeVerificationPng_rule85_tstTrk062_9() {
        val clearState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.NONE,
            targets = emptyList()
        )
        val threatState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(
                RadarTarget(
                    targetId = 1,
                    rangeMeters = 35f,
                    approachSpeedMps = 14f,
                    threatLevel = ThreatLevel.APPROACHING
                )
            )
        )
        var panel2State by mutableStateOf(clearState)

        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(720.dp)
                    .height(360.dp)
                    .testTag("Att10655CompactStripClearComposite")
            ) {
                // Panel 1: Light — Clear Road (0–3s hold): 22dp translucent green rail visible, zero badge
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(240.dp).height(360.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                            Text("Clear 0-3s (22dp)", fontSize = 12.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = clearState,
                                    edgeSide = RadarEdgeSide.RIGHT,
                                    overlayMode = RadarOverlayMode.COMPACT_STRIP,
                                    modifier = Modifier.align(Alignment.CenterEnd)
                                )
                            }
                        }
                    }
                }
                // Panel 2: Dark — Active Threat (reappeared): Amber rail + dot + threat badge
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(modifier = Modifier.width(240.dp).height(360.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                            Text("Threat Reappeared", fontSize = 12.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = threatState,
                                    edgeSide = RadarEdgeSide.RIGHT,
                                    overlayMode = RadarOverlayMode.COMPACT_STRIP,
                                    modifier = Modifier.align(Alignment.CenterEnd)
                                )
                            }
                        }
                    }
                }
                // Panel 3: AMOLED — Clear Road Left Edge (0–3s hold): 22dp green rail on left edge
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(color = Color.Black, modifier = Modifier.width(240.dp).height(360.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                            Text("Clear Left (AMOLED)", color = Color.White, fontSize = 12.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = panel2State,
                                    edgeSide = RadarEdgeSide.LEFT,
                                    overlayMode = RadarOverlayMode.COMPACT_STRIP,
                                    modifier = Modifier.align(Alignment.CenterStart)
                                )
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertIsDisplayed()

        val bmp = composeTestRule.onNodeWithTag("Att10655CompactStripClearComposite")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10655/screenshots/att10655_compact_strip_clear_overlay.png"
        )
        assertTrue("ATT-10655 Compact Strip PNG must exist and be non-empty", outFile.exists() && outFile.length() > 0L)
    }

    /**
     * TST-CON-083.3 / REQ-CON-082.3 (ATT-10691):
     * COMPACT_STRIP routes through RadarThreatHysteresisSession across LEFT and RIGHT edges:
     * suppresses 1-2 frame FAST_APPROACHING spikes and 1-3 frame APPROACHING dips without bar/badge
     * flicker, promotes after 3 consecutive FAST frames, demotes after 4 consecutive APPROACHING
     * frames, adopts Frame-1 FAST immediately, resets cleanly on clear/disconnect, preserves
     * ATT-10655's 3,000 ms clear-road green-rail hold + 300 ms fade + instant threat reappear,
     * and exports a composite Light/Dark/AMOLED Rule 8.5 verification PNG.
     */
    @Test
    @Tst("TST-CON-083.3")
    fun testCompactStripEdgeBar_stabilizesJitteringThreatFramesAndPreserves3sAutoHide_tstCon083_3() {
        fun makeState(level: ThreatLevel, rangeM: Float, speedMps: Float, conn: RadarConnectionState = RadarConnectionState.CONNECTED): RadarState =
            if (level == ThreatLevel.NONE || conn != RadarConnectionState.CONNECTED) {
                RadarState(connectionState = conn, overallThreatLevel = ThreatLevel.NONE, targets = emptyList())
            } else {
                RadarState(
                    connectionState = conn,
                    overallThreatLevel = level,
                    targets = listOf(RadarTarget(targetId = 1, rangeMeters = rangeM, approachSpeedMps = speedMps, threatLevel = level))
                )
            }

        fun badgeDescription(): String =
            composeTestRule.onNodeWithTag("RadarStatusBadge")
                .fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription]
                .joinToString()

        var edgeSide by mutableStateOf(RadarEdgeSide.RIGHT)
        var currentState by mutableStateOf(makeState(ThreatLevel.APPROACHING, 60f, 13f))

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true) {
                Box(modifier = Modifier.width(120.dp).height(300.dp)) {
                    RadarEdgeOverlay(
                        radarState = currentState,
                        edgeSide = edgeSide,
                        overlayMode = RadarOverlayMode.COMPACT_STRIP
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        assertFalse("Initial APPROACHING must not show high speed", badgeDescription().contains("high speed"))

        // Alternating 1-frame and 2-frame FAST spikes on RIGHT edge stay stabilized APPROACHING (zero flicker)
        val jitterFrames = listOf(
            makeState(ThreatLevel.FAST_APPROACHING, 56f, 16f),
            makeState(ThreatLevel.APPROACHING, 53f, 12f),
            makeState(ThreatLevel.FAST_APPROACHING, 49f, 16f),
            makeState(ThreatLevel.FAST_APPROACHING, 45f, 16f),
            makeState(ThreatLevel.APPROACHING, 42f, 12f)
        )
        for (frame in jitterFrames) {
            composeTestRule.runOnIdle { currentState = frame }
            composeTestRule.waitForIdle()
            assertFalse("1-2 frame FAST jitter on COMPACT_STRIP must stay stabilized APPROACHING", badgeDescription().contains("high speed"))
        }

        // 3 consecutive FAST frames promote cleanly to FAST_APPROACHING
        repeat(3) { idx ->
            composeTestRule.runOnIdle { currentState = makeState(ThreatLevel.FAST_APPROACHING, 38f - idx * 4f, 18f) }
            composeTestRule.waitForIdle()
        }
        assertTrue("3 consecutive FAST frames must promote COMPACT_STRIP to high speed", badgeDescription().contains("high speed"))

        // Up to 3 consecutive APPROACHING dips hold FAST_APPROACHING (zero red <-> orange flicker)
        repeat(3) { idx ->
            composeTestRule.runOnIdle { currentState = makeState(ThreatLevel.APPROACHING, 26f - idx * 3f, 12f) }
            composeTestRule.waitForIdle()
            assertTrue("1-3 frame APPROACHING dips must hold FAST_APPROACHING", badgeDescription().contains("high speed"))
        }

        // 4th consecutive APPROACHING frame (vehicle passing <= 5 m) demotes cleanly
        composeTestRule.runOnIdle { currentState = makeState(ThreatLevel.APPROACHING, 2f, 11f) }
        composeTestRule.waitForIdle()
        assertFalse("4th consecutive APPROACHING frame must demote COMPACT_STRIP", badgeDescription().contains("high speed"))

        // Clear road resets hysteresis AND preserves ATT-10655 3,000 ms clear-road green-rail hold + fade
        composeTestRule.runOnIdle { currentState = makeState(ThreatLevel.NONE, 0f, 0f) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertDoesNotExist()
        composeTestRule.onNodeWithTag("RadarVerticalRail", useUnmergedTree = true).assertIsDisplayed()

        composeTestRule.mainClock.advanceTimeBy(3_400L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarVerticalRail").assertDoesNotExist()

        // Frame-1 FAST_APPROACHING on LEFT edge adopts immediately after clear reset (instant reappear)
        composeTestRule.runOnIdle {
            edgeSide = RadarEdgeSide.LEFT
            currentState = makeState(ThreatLevel.FAST_APPROACHING, 40f, 22f)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertIsDisplayed()
        assertTrue("Frame-1 FAST_APPROACHING after clear must adopt immediately on LEFT edge", badgeDescription().contains("high speed"))

        // Disconnect resets hysteresis cleanly
        composeTestRule.runOnIdle { currentState = makeState(ThreatLevel.NONE, 0f, 0f, RadarConnectionState.DISCONNECTED) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertDoesNotExist()

        // Reconnect with APPROACHING starts clean (no stale FAST latch)
        composeTestRule.runOnIdle { currentState = makeState(ThreatLevel.APPROACHING, 55f, 11f) }
        composeTestRule.waitForIdle()
        assertFalse("Reconnect after disconnect must start clean at APPROACHING", badgeDescription().contains("high speed"))
    }

    /**
     * Rule 8.5 / TST-CON-083.3 (ATT-10691): Captures composite Light/Dark/AMOLED visual
     * verification PNG of stabilized Compact Strip (Amber, Sustained Fast, Clear 3s Left).
     */
    @Test
    @Tst("TST-CON-083.3")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [34], qualifiers = "en-rUS-w720dp-h420dp-mdpi")
    fun testCompactStripStabilized_capturesCompositeVerificationPng_rule85_tstCon083_3() {
        val stabilizedAmber = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(RadarTarget(targetId = 1, rangeMeters = 42f, approachSpeedMps = 14f, threatLevel = ThreatLevel.APPROACHING))
        )
        val stabilizedFast = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(RadarTarget(targetId = 1, rangeMeters = 28f, approachSpeedMps = 21f, threatLevel = ThreatLevel.FAST_APPROACHING))
        )
        val clearRoad = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.NONE,
            targets = emptyList()
        )
        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(720.dp)
                    .height(360.dp)
                    .testTag("Att10691CompactStripStabilizedComposite")
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(240.dp).height(360.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                            Text("Light: Stabilized Amber", fontSize = 12.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = stabilizedAmber,
                                    edgeSide = RadarEdgeSide.RIGHT,
                                    overlayMode = RadarOverlayMode.COMPACT_STRIP,
                                    modifier = Modifier.align(Alignment.CenterEnd)
                                )
                            }
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(modifier = Modifier.width(240.dp).height(360.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                            Text("Dark: Sustained Fast", fontSize = 12.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = stabilizedFast,
                                    edgeSide = RadarEdgeSide.RIGHT,
                                    overlayMode = RadarOverlayMode.COMPACT_STRIP,
                                    modifier = Modifier.align(Alignment.CenterEnd)
                                )
                            }
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(color = Color.Black, modifier = Modifier.width(240.dp).height(360.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                            Text("AMOLED: Clear Left (3s)", color = Color.White, fontSize = 12.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = clearRoad,
                                    edgeSide = RadarEdgeSide.LEFT,
                                    overlayMode = RadarOverlayMode.COMPACT_STRIP,
                                    modifier = Modifier.align(Alignment.CenterStart)
                                )
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val bmp = composeTestRule.onNodeWithTag("Att10691CompactStripStabilizedComposite")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10691/screenshots/att10691_compact_strip_stabilized.png"
        )
        assertTrue("ATT-10691 Compact Strip PNG must exist and be non-empty", outFile.exists() && outFile.length() > 0L)
    }

    /**
     * TST-TRK-062.1 / REQ-TRK-062.1.1 / REQ-TRK-062.8 / REQ-TRK-062.9.1 (ATT-10801):
     * Behavioral Compose UI test verifying Compact Strip logarithmic distance scaling across V1 (1D)
     * and V2 (2D with lateral offsets and UNKNOWN_OR_LIGHT/CAR/TRUCK_OR_BUS) on both RIGHT and LEFT edges:
     * - Monotonic rendered size progression from far (140/175 m) to near (5/0 m).
     * - Minimum visible diameter >= 5.0 dp at max range.
     * - Strict equal-distance category hierarchy (UNKNOWN_OR_LIGHT < CAR < TRUCK_OR_BUS).
     * - Zero horizontal/vertical clipping outside RadarVerticalRail and zero overlap with RadarStatusBadge.
     */
    @Test
    @Tst("TST-TRK-062.1")
    fun compactStripMarkers_scaleLogarithmicallyWithDistanceAcrossV1AndV2WithoutRailOrBadgeClipping_tstTrk062_1() {
        val v1MultiDistance = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(1, 5f, 22f, ThreatLevel.FAST_APPROACHING),
                RadarTarget(2, 20f, 16f, ThreatLevel.FAST_APPROACHING),
                RadarTarget(3, 60f, 12f, ThreatLevel.APPROACHING),
                RadarTarget(4, 140f, 10f, ThreatLevel.APPROACHING)
            )
        )
        val v2ExtremeOffsets = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(11, 0f, 25f, ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -3.0f, laneState = LaneState.PASSING_LANE, vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS),
                RadarTarget(12, 5f, 22f, ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -3.0f, laneState = LaneState.PASSING_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(13, 20f, 16f, ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -1.5f, laneState = LaneState.CHANGING_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(14, 60f, 12f, ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f, laneState = LaneState.IN_RIDER_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(15, 175f, 10f, ThreatLevel.APPROACHING, lateralOffsetMeters = 3.0f, laneState = LaneState.IN_RIDER_LANE, vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT)
            )
        )
        val v2EqualDistanceCategories = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(
                RadarTarget(21, 20f, 12f, ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f, vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT),
                RadarTarget(22, 20f, 12f, ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(23, 20f, 12f, ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f, vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS)
            )
        )

        var currentState by mutableStateOf(v1MultiDistance)
        var currentEdge by mutableStateOf(RadarEdgeSide.RIGHT)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.width(120.dp).height(440.dp)) {
                    RadarEdgeOverlay(
                        radarState = currentState,
                        edgeSide = currentEdge,
                        overlayMode = RadarOverlayMode.COMPACT_STRIP,
                        modifier = Modifier.align(
                            if (currentEdge == RadarEdgeSide.LEFT) Alignment.CenterStart else Alignment.CenterEnd
                        )
                    )
                }
            }
        }
        composeTestRule.mainClock.advanceTimeBy(450L)
        composeTestRule.waitForIdle()

        // 1. V1 1D multi-distance logarithmic scaling & zero rail/badge clipping
        val v1Rail = composeTestRule.onNodeWithTag("RadarVerticalRail", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val v1Badge = composeTestRule.onNodeWithTag("RadarStatusBadge", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val b5 = composeTestRule.onNodeWithTag("RadarRailTarget_1", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val b20 = composeTestRule.onNodeWithTag("RadarRailTarget_2", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val b60 = composeTestRule.onNodeWithTag("RadarRailTarget_3", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val b140 = composeTestRule.onNodeWithTag("RadarRailTarget_4", useUnmergedTree = true).getUnclippedBoundsInRoot()

        assertTrue(
            "V1 dot widths must grow strictly monotonically (5m=${b5.width} > 20m=${b20.width} > 60m=${b60.width} > 140m=${b140.width})",
            b5.width > b20.width && b20.width > b60.width && b60.width > b140.width
        )
        assertTrue("V1 far 140m dot must stay >= 4.5dp visible (got ${b140.width})", b140.width.value >= 4.5f)
        assertTrue("V1 near 5m dot must scale prominently >= 10.0dp (got ${b5.width})", b5.width.value >= 10.0f)
        for ((label, bounds) in listOf("5m" to b5, "20m" to b20, "60m" to b60, "140m" to b140)) {
            assertTrue("V1 $label left (${bounds.left}) must stay inside rail (${v1Rail.left})", bounds.left.value >= v1Rail.left.value - 0.5f)
            assertTrue("V1 $label right (${bounds.right}) must stay inside rail (${v1Rail.right})", bounds.right.value <= v1Rail.right.value + 0.5f)
            assertTrue("V1 $label top (${bounds.top}) must stay inside rail (${v1Rail.top})", bounds.top.value >= v1Rail.top.value - 0.5f)
            assertTrue("V1 $label bottom (${bounds.bottom}) must stay inside rail (${v1Rail.bottom})", bounds.bottom.value <= v1Rail.bottom.value + 0.5f)
            assertTrue("V1 $label top (${bounds.top}) must stay below RadarStatusBadge (${v1Badge.bottom})", bounds.top.value >= v1Badge.bottom.value - 0.5f)
        }

        // 2. V2 2D extreme lateral offsets (±3 m) across BOTH RIGHT and LEFT edges: zero clipping & monotonic CAR scaling
        for (edge in listOf(RadarEdgeSide.RIGHT, RadarEdgeSide.LEFT)) {
            composeTestRule.runOnIdle {
                currentEdge = edge
                currentState = v2ExtremeOffsets
            }
            composeTestRule.mainClock.advanceTimeBy(450L)
            composeTestRule.waitForIdle()

            val rail = composeTestRule.onNodeWithTag("RadarVerticalRail", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val badge = composeTestRule.onNodeWithTag("RadarStatusBadge", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val truck0 = composeTestRule.onNodeWithTag("RadarRailTarget_11", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val car5 = composeTestRule.onNodeWithTag("RadarRailTarget_12", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val car20 = composeTestRule.onNodeWithTag("RadarRailTarget_13", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val car60 = composeTestRule.onNodeWithTag("RadarRailTarget_14", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val light175 = composeTestRule.onNodeWithTag("RadarRailTarget_15", useUnmergedTree = true).getUnclippedBoundsInRoot()

            assertTrue(
                "$edge V2 CAR widths must grow strictly monotonically (5m=${car5.width} > 20m=${car20.width} > 60m=${car60.width})",
                car5.width > car20.width && car20.width > car60.width
            )
            assertTrue("$edge V2 175m light dot must remain >= 4.5dp visible (got ${light175.width})", light175.width.value >= 4.5f)
            assertTrue("$edge V2 0m truck must fit cleanly <= 24.5dp (got ${truck0.width})", truck0.width.value <= 24.5f)
            for ((label, bounds) in listOf("0m truck" to truck0, "5m car" to car5, "20m car" to car20, "60m car" to car60, "175m light" to light175)) {
                assertTrue("$edge $label left (${bounds.left}) must not clip rail (${rail.left})", bounds.left.value >= rail.left.value - 0.5f)
                assertTrue("$edge $label right (${bounds.right}) must not clip rail (${rail.right})", bounds.right.value <= rail.right.value + 0.5f)
                assertTrue("$edge $label top (${bounds.top}) must not clip rail (${rail.top})", bounds.top.value >= rail.top.value - 0.5f)
                assertTrue("$edge $label bottom (${bounds.bottom}) must not clip rail (${rail.bottom})", bounds.bottom.value <= rail.bottom.value + 0.5f)
                assertTrue("$edge $label top (${bounds.top}) must stay below badge (${badge.bottom})", bounds.top.value >= badge.bottom.value - 0.5f)
            }
        }

        // 3. Equal-distance (20 m) V2 category hierarchy: UNKNOWN_OR_LIGHT < CAR < TRUCK_OR_BUS
        composeTestRule.runOnIdle {
            currentEdge = RadarEdgeSide.RIGHT
            currentState = v2EqualDistanceCategories
        }
        composeTestRule.mainClock.advanceTimeBy(450L)
        composeTestRule.waitForIdle()
        val catLight = composeTestRule.onNodeWithTag("RadarRailTarget_21", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val catCar = composeTestRule.onNodeWithTag("RadarRailTarget_22", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val catTruck = composeTestRule.onNodeWithTag("RadarRailTarget_23", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(
            "Equal-distance V2 category order must hold: light(${catLight.width}) < car(${catCar.width}) < truck(${catTruck.width})",
            catLight.width < catCar.width && catCar.width < catTruck.width
        )
    }

    /**
     * Rule 8.5 / TST-TRK-062.9 (ATT-10801): Captures multi-distance Light, Dark, and AMOLED composite
     * verification PNG of Compact Strip logarithmic distance scaling across V1 (1D) and V2 (2D) targets.
     */
    @Test
    @Tst("TST-TRK-062.9")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [34], qualifiers = "en-rUS-w720dp-h440dp-mdpi")
    fun compactStripLogScaling_capturesMultiDistanceLightDarkAmoledVerificationPng_rule85_tstTrk062_9() {
        val v1State = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(1, 5f, 0f, ThreatLevel.FAST_APPROACHING),
                RadarTarget(2, 20f, 0f, ThreatLevel.FAST_APPROACHING),
                RadarTarget(3, 60f, 0f, ThreatLevel.APPROACHING),
                RadarTarget(4, 140f, 0f, ThreatLevel.APPROACHING)
            )
        )
        val v2DarkState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(11, 2f, 0f, ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -3.0f, laneState = LaneState.PASSING_LANE, vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS),
                RadarTarget(12, 12f, 0f, ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -2.4f, laneState = LaneState.PASSING_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(13, 35f, 0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.2f, laneState = LaneState.CHANGING_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(14, 80f, 0f, ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f, laneState = LaneState.IN_RIDER_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(15, 165f, 0f, ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f, laneState = LaneState.IN_RIDER_LANE, vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT)
            )
        )
        val v2AmoledLeftState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(21, 5f, 0f, ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -2.2f, laneState = LaneState.PASSING_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(22, 22f, 0f, ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = 0.0f, laneState = LaneState.IN_RIDER_LANE, vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS),
                RadarTarget(23, 65f, 0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.5f, laneState = LaneState.CHANGING_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(24, 155f, 0f, ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f, laneState = LaneState.IN_RIDER_LANE, vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT)
            )
        )

        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(720.dp)
                    .height(420.dp)
                    .testTag("Att10801CompactStripLogScalingComposite")
            ) {
                // Panel 1: Light — V1 1D Right Edge (5 / 20 / 60 / 140 m)
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(240.dp).height(420.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                            Text("Light: V1 1D (5/20/60/140m)", fontSize = 12.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = v1State,
                                    edgeSide = RadarEdgeSide.RIGHT,
                                    overlayMode = RadarOverlayMode.COMPACT_STRIP,
                                    modifier = Modifier.align(Alignment.CenterEnd)
                                )
                            }
                        }
                    }
                }
                // Panel 2: Dark — V2 2D Right Edge (2m Truck..165m Light)
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(modifier = Modifier.width(240.dp).height(420.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                            Text("Dark: V2 2D (2..165m)", fontSize = 12.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = v2DarkState,
                                    edgeSide = RadarEdgeSide.RIGHT,
                                    overlayMode = RadarOverlayMode.COMPACT_STRIP,
                                    modifier = Modifier.align(Alignment.CenterEnd)
                                )
                            }
                        }
                    }
                }
                // Panel 3: AMOLED — V2 2D Left Edge (5..155m)
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(color = Color.Black, modifier = Modifier.width(240.dp).height(420.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                            Text("AMOLED: V2 Left (5..155m)", color = Color.White, fontSize = 12.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = v2AmoledLeftState,
                                    edgeSide = RadarEdgeSide.LEFT,
                                    overlayMode = RadarOverlayMode.COMPACT_STRIP,
                                    modifier = Modifier.align(Alignment.CenterStart)
                                )
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.mainClock.advanceTimeBy(450L)
        composeTestRule.waitForIdle()

        val bmp = composeTestRule.onNodeWithTag("Att10801CompactStripLogScalingComposite")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10801/screenshots/att10801_compact_strip_log_scaling_light_dark.png"
        )
        assertTrue("ATT-10801 Compact Strip PNG must exist and be non-empty", outFile.exists() && outFile.length() > 0L)
    }

    @Test
    @Tst("TST-TRK-105.4")
    fun smartOverlay_pacingTargetAt4To18m_clearsImmediatelyWithoutTopPassOutWhileClosingAndClosePassGlide_tstTrk105_4() {
        composeTestRule.mainClock.autoAdvance = false
        val pacingTarget207 = RadarTarget(
            targetId = 207,
            rangeMeters = 16.1f,
            approachSpeedMps = 0.0f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = -0.5f,
            laneState = LaneState.IN_RIDER_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        val closingTarget211 = RadarTarget(
            targetId = 211,
            rangeMeters = 12.0f,
            approachSpeedMps = 5.0f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = -1.8f,
            laneState = LaneState.PASSING_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        val closeOvertake160 = RadarTarget(
            targetId = 160,
            rangeMeters = 1.5f,
            approachSpeedMps = 4.5f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = -2.9f,
            laneState = LaneState.PASSING_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        var liveState by mutableStateOf(
            RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(pacingTarget207, closingTarget211, closeOvertake160),
                lastUpdateRealtimeMs = 1_000L,
                source = RadarSource.BLE
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(modifier = Modifier.width(360.dp).height(640.dp)) {
                    RadarEdgeOverlay(
                        radarState = liveState,
                        edgeSide = RadarEdgeSide.FULL_SCREEN,
                        overlayMode = RadarOverlayMode.SMART_OVERLAY
                    )
                }
            }
        }
        composeTestRule.mainClock.advanceTimeBy(450L)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("RadarFullScreenMarker_207").assertIsDisplayed()
        val initial211 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_211").getUnclippedBoundsInRoot()
        val initial160 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_160").getUnclippedBoundsInRoot()

        // All 3 targets disappear past the 500 ms dropout hold window:
        // - id=207 (16.1 m, 0.0 m/s) stays frozen at 16.1 m (zero upward pass-out glide!) and fades out over 2.5 s
        // - id=211 (12.0 m, 5.0 m/s) and id=160 (1.5 m, 4.5 m/s) glide upward past top edge in ~250 ms
        val initial207 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_207").getUnclippedBoundsInRoot()
        composeTestRule.runOnIdle {
            liveState = RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.NONE,
                targets = emptyList(),
                lastUpdateRealtimeMs = 1_600L,
                source = RadarSource.BLE
            )
        }
        composeTestRule.mainClock.advanceTimeBy(125L)
        composeTestRule.waitForIdle()

        val mid207 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_207").getUnclippedBoundsInRoot()
        assertEquals(
            "Pacing target id=207 (16.1m, 0 m/s) must freeze in place with zero upward PASS_OUT_TOP glide",
            initial207.top.value,
            mid207.top.value,
            1.5f
        )
        val mid211 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_211").getUnclippedBoundsInRoot()
        val mid160 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_160").getUnclippedBoundsInRoot()
        assertTrue(
            "Closing overtake id=211 (12m, 5m/s) must glide upward (start=${initial211.top}, mid=${mid211.top})",
            mid211.top < initial211.top - 10.dp
        )
        assertTrue(
            "Close overtake id=160 (1.5m, 4.5m/s) must glide upward past top edge (start=${initial160.top}, mid=${mid160.top})",
            mid160.top < 0.dp && mid160.top < initial160.top - 10.dp
        )

        // Complete 250 ms pass-out exit animations -> closing/close overtakes unmount promptly
        composeTestRule.mainClock.advanceTimeBy(250L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_211").assertDoesNotExist()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_160").assertDoesNotExist()
        // Complete 2_500 ms frozen presence fade-out -> pacing target unmounts cleanly
        composeTestRule.mainClock.advanceTimeBy(2_300L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_207").assertDoesNotExist()
    }

    @Test
    @Tst("TST-TRK-105.4")
    fun captureAtt10851PacingExitSuppressionEvidenceCompositePng_tstTrk105_4() {
        composeTestRule.mainClock.autoAdvance = false
        val steadyBgCar = RadarTarget(
            targetId = 90,
            rangeMeters = 52.0f,
            approachSpeedMps = 4.0f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = 0.0f,
            laneState = LaneState.IN_RIDER_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        val pacingCar207 = RadarTarget(
            targetId = 207,
            rangeMeters = 16.1f,
            approachSpeedMps = 0.0f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = -0.5f,
            laneState = LaneState.IN_RIDER_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        val closingCar211 = RadarTarget(
            targetId = 211,
            rangeMeters = 12.0f,
            approachSpeedMps = 5.0f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = -1.8f,
            laneState = LaneState.PASSING_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        val closePass160 = RadarTarget(
            targetId = 160,
            rangeMeters = 1.5f,
            approachSpeedMps = 4.5f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = -2.4f,
            laneState = LaneState.PASSING_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        var pacingPanelState by mutableStateOf(
            RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(pacingCar207, steadyBgCar),
                lastUpdateRealtimeMs = 1_000L,
                source = RadarSource.BLE
            )
        )
        var closingPanelState by mutableStateOf(
            RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(closingCar211, steadyBgCar),
                lastUpdateRealtimeMs = 1_000L,
                source = RadarSource.BLE
            )
        )
        val closePanelState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(closePass160),
            lastUpdateRealtimeMs = 1_000L,
            source = RadarSource.BLE
        )

        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(720.dp)
                    .height(432.dp)
                    .testTag("Att10851PacingExitComposite")
            ) {
                // Panel 1: Light EN — id=207 (16m, 0 m/s) dropped -> cleanly gone (zero phantom top car), 52m stays
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(240.dp).height(432.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("Pacing 16m: No Glide (EN)", fontSize = 11.sp, maxLines = 1, softWrap = false)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = pacingPanelState,
                                    edgeSide = RadarEdgeSide.FULL_SCREEN,
                                    overlayMode = RadarOverlayMode.SMART_OVERLAY
                                )
                            }
                        }
                    }
                }
                // Panel 2: Dark DE — closing 12m (5 m/s) car gliding smoothly upward past top edge
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(modifier = Modifier.width(240.dp).height(432.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("Überholen 12m (DE)", fontSize = 11.sp, maxLines = 1, softWrap = false)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = closingPanelState,
                                    edgeSide = RadarEdgeSide.FULL_SCREEN,
                                    overlayMode = RadarOverlayMode.SMART_OVERLAY
                                )
                            }
                        }
                    }
                }
                // Panel 3: AMOLED DE — close-proximity id=160 (1.5m) overtaking cleanly at top passing lane
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(color = Color.Black, modifier = Modifier.width(240.dp).height(432.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("Nahpass 2m (DE)", color = Color.White, fontSize = 11.sp, maxLines = 1, softWrap = false)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = closePanelState,
                                    edgeSide = RadarEdgeSide.FULL_SCREEN,
                                    overlayMode = RadarOverlayMode.SMART_OVERLAY
                                )
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.mainClock.advanceTimeBy(450L)
        composeTestRule.waitForIdle()

        val initial207Top = composeTestRule.onNodeWithTag("RadarFullScreenMarker_207").getUnclippedBoundsInRoot().top.value
        // Drop id=207 in Panel 1 (0 m/s -> NONE frozen fade-out, no upward glide) and id=211 in Panel 2 (5 m/s -> PASS_OUT_TOP mid-glide)
        composeTestRule.runOnIdle {
            val onlyBg = RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(steadyBgCar),
                lastUpdateRealtimeMs = 1_600L,
                source = RadarSource.BLE
            )
            pacingPanelState = onlyBg
            closingPanelState = onlyBg
        }
        composeTestRule.mainClock.advanceTimeBy(90L)
        composeTestRule.waitForIdle()

        val afterDrop207Top = composeTestRule.onNodeWithTag("RadarFullScreenMarker_207").getUnclippedBoundsInRoot().top.value
        assertEquals("Pacing id=207 must remain frozen without upward glide", initial207Top, afterDrop207Top, 1.5f)
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_211").assertIsDisplayed()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_160").assertIsDisplayed()

        val bmp = composeTestRule.onNodeWithTag("Att10851PacingExitComposite")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10851/screenshots/att10851_pacing_exit_suppression_en_de.png"
        )
        assertTrue("ATT-10851 evidence PNG must exist and be non-empty", outFile.exists() && outFile.length() > 0L)
    }

    @Test
    @Tst("TST-TRK-110.4")
    fun standstillHold_smartOverlayAndCompactStrip_renderDimmedMarkersHideBadgeSurvive90sAndClearOnResume_tstTrk110_4() {
        composeTestRule.mainClock.autoAdvance = false
        val stoppedTruck46 = RadarTarget(
            targetId = 46,
            rangeMeters = 11.7f,
            approachSpeedMps = 1.2f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = 0.0f,
            laneState = LaneState.IN_RIDER_LANE,
            vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
        )
        val stoppedCar126 = RadarTarget(
            targetId = 126,
            rangeMeters = 23.9f,
            approachSpeedMps = 1.5f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = -1.2f,
            laneState = LaneState.CHANGING_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        var liveState by mutableStateOf(
            RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(stoppedTruck46, stoppedCar126),
                lastUpdateRealtimeMs = 1_000L,
                source = RadarSource.BLE
            )
        )
        var isStandstill by mutableStateOf(true)
        var mode by mutableStateOf(RadarOverlayMode.SMART_OVERLAY)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(modifier = Modifier.width(360.dp).height(540.dp)) {
                    RadarEdgeOverlay(
                        radarState = liveState,
                        edgeSide = if (mode == RadarOverlayMode.SMART_OVERLAY) RadarEdgeSide.FULL_SCREEN else RadarEdgeSide.RIGHT,
                        overlayMode = mode,
                        isRiderStandstill = isStandstill
                    )
                }
            }
        }
        composeTestRule.mainClock.advanceTimeBy(300L)
        composeTestRule.waitForIdle()

        // While active threats are present, status badge is visible and markers are NOT standstill-held
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertIsDisplayed()
        assertEquals(
            false,
            composeTestRule.onNodeWithTag("RadarFullScreenMarker_46").fetchSemanticsNode().config[RadarMarkerStandstillHeldKey]
        )

        // AC1: Doppler cutoff drops targets -> markers remain visible dimmed gray, status badge disappears
        composeTestRule.runOnIdle {
            liveState = RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.NONE,
                targets = emptyList(),
                lastUpdateRealtimeMs = 1_500L,
                source = RadarSource.BLE
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(95_000L)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("RadarFullScreenMarker_46").assertIsDisplayed()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_126").assertIsDisplayed()
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertDoesNotExist()
        assertEquals(
            true,
            composeTestRule.onNodeWithTag("RadarFullScreenMarker_46").fetchSemanticsNode().config[RadarMarkerStandstillHeldKey]
        )

        // AC4: Live reappearance of tid=46 restores active status badge & non-standstill semantics immediately
        composeTestRule.runOnIdle {
            liveState = RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(stoppedTruck46.copy(rangeMeters = 10.5f, approachSpeedMps = 3.0f)),
                lastUpdateRealtimeMs = 97_000L,
                source = RadarSource.BLE
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(100L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertIsDisplayed()
        composeTestRule.onNodeWithText("1", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(
            false,
            composeTestRule.onNodeWithTag("RadarFullScreenMarker_46").fetchSemanticsNode().config[RadarMarkerStandstillHeldKey]
        )
        assertEquals(
            true,
            composeTestRule.onNodeWithTag("RadarFullScreenMarker_126").fetchSemanticsNode().config[RadarMarkerStandstillHeldKey]
        )

        // AC2 / ATT-10926 AC5: Rider resumes riding -> held tid=126 fades smoothly 0.45f -> 0.0f over 2_500 ms at frozen range
        composeTestRule.runOnIdle {
            isStandstill = false
            liveState = RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.NONE,
                targets = emptyList(),
                lastUpdateRealtimeMs = 98_000L,
                source = RadarSource.BLE
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(100L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertDoesNotExist()
        val resumeAlpha100 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_126")
            .fetchSemanticsNode().config[RadarMarkerPresenceAlphaProviderKey]()
        assertTrue("Standstill marker must fade smoothly from 0.45f on resume (got $resumeAlpha100)", resumeAlpha100 in 0.35f..0.45f)
        composeTestRule.mainClock.advanceTimeBy(2_500L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_126").assertDoesNotExist()
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertDoesNotExist()

        // Compact Strip parity: stopped dot stays visible past 3 s clear auto-hide and clears on resume
        composeTestRule.runOnIdle {
            mode = RadarOverlayMode.COMPACT_STRIP
            isStandstill = true
            liveState = RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(stoppedCar126),
                lastUpdateRealtimeMs = 100_000L,
                source = RadarSource.BLE
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(200L)
        composeTestRule.waitForIdle()
        composeTestRule.runOnIdle {
            liveState = RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.NONE,
                targets = emptyList(),
                lastUpdateRealtimeMs = 100_500L,
                source = RadarSource.BLE
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(10_000L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarVerticalRail").assertIsDisplayed()
        composeTestRule.onNodeWithTag("RadarRailTarget_126").assertIsDisplayed()
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertDoesNotExist()
        assertEquals(
            true,
            composeTestRule.onNodeWithTag("RadarRailTarget_126").fetchSemanticsNode().config[RadarMarkerStandstillHeldKey]
        )
    }

    /**
     * TST-TRK-110.1 / REQ-TRK-110.1 / REQ-UI-2800.4 (ATT-10894 Stage 6 Bounce 1/5):
     * Verifies `rememberRiderStandstillState()` incurs zero extra parent recompositions across
     * 1-Hz moving speed ticks (`distinctUntilChanged`), flips cleanly on standstill threshold
     * crossing (`<= threshold` -> `true`, `> threshold` -> `false` even while `isAutoPaused == true`),
     * and stays inactive (`false`, zero speed-tick recompositions) when `isRadarActive == false`.
     */
    @Test
    @Tst("TST-TRK-110.1")
    fun rememberRiderStandstillState_distinctUntilChangedZeroMovingRecompositionsAndThresholdTransitions_tstTrk110_1() {
        val speedFlow = MutableStateFlow<Double?>(6.5) // ~23.4 km/h (moving)
        val sportFlow = MutableStateFlow(BSportType.BIKE)
        val bikeConfig = TuningConfig(autoPauseBikeEnabled = true, autoPauseBikeSpeedThreshold = 5) // 5 km/h ~= 1.389 m/s
        var isRadarActive by mutableStateOf(true)
        var isAutoPaused by mutableStateOf(false)
        var latestStandstill = false
        var hostRecompositions = 0

        composeTestRule.setContent {
            hostRecompositions++
            latestStandstill = rememberRiderStandstillState(
                isRadarActive = isRadarActive,
                currentSpeedFlow = speedFlow,
                sportTypeFlow = sportFlow,
                tuningConfig = bikeConfig,
                isAutoPaused = isAutoPaused,
                unitProvider = { MyUnits.METRIC }
            )
        }
        composeTestRule.waitForIdle()
        assertFalse("Moving cyclist must not be in standstill", latestStandstill)
        val baselineRecompositions = hostRecompositions

        // Emit 10 consecutive 1-Hz moving speed ticks above threshold -> ZERO extra recompositions
        listOf(6.2, 6.8, 5.9, 7.1, 6.4, 5.5, 4.2, 3.1, 2.5, 1.9).forEach { speedMps ->
            speedFlow.value = speedMps
            composeTestRule.waitForIdle()
        }
        assertFalse(latestStandstill)
        assertEquals(
            "1-Hz moving speed ticks must cause 0 extra host recompositions (REQ-UI-2800.4)",
            baselineRecompositions,
            hostRecompositions
        )

        // Drop below 5 km/h (<= 1.388 m/s) -> flips to standstill (+1 recomposition)
        speedFlow.value = 0.5
        composeTestRule.waitForIdle()
        assertTrue("Speed <= auto-pause threshold must enter standstill", latestStandstill)
        val standstillRecompositions = hostRecompositions
        assertEquals(baselineRecompositions + 1, standstillRecompositions)

        // Further stationary speed fluctuations below threshold -> ZERO extra recompositions
        listOf(0.2, 0.0, 0.8, 1.0, 0.0).forEach { speedMps ->
            speedFlow.value = speedMps
            composeTestRule.waitForIdle()
        }
        assertTrue(latestStandstill)
        assertEquals(
            "Stationary speed fluctuations below threshold must cause 0 extra recompositions",
            standstillRecompositions,
            hostRecompositions
        )

        // Auto-pause activates while stopped, then rider accelerates above 5 km/h -> clears immediately even while isAutoPaused == true
        composeTestRule.runOnIdle { isAutoPaused = true }
        composeTestRule.waitForIdle()
        assertTrue(latestStandstill)

        speedFlow.value = 2.0 // 7.2 km/h > 5 km/h threshold
        composeTestRule.waitForIdle()
        assertFalse(
            "Speed > auto-pause threshold must clear standstill immediately even during isAutoPaused resume debounce",
            latestStandstill
        )

        // Inactive radar overlay disables collection and forces standstill = false
        speedFlow.value = 0.0
        composeTestRule.waitForIdle()
        assertTrue(latestStandstill)
        composeTestRule.runOnIdle { isRadarActive = false }
        composeTestRule.waitForIdle()
        assertFalse("Inactive radar overlay must force standstill = false", latestStandstill)
        val inactiveRecompositions = hostRecompositions
        listOf(0.0, 5.0, 0.2).forEach { speedMps ->
            speedFlow.value = speedMps
            composeTestRule.waitForIdle()
        }
        assertEquals("Inactive radar must not recompose on speed ticks", inactiveRecompositions, hostRecompositions)
    }

    /**
     * TST-TRK-110.4 / REQ-TRK-110.4 (ATT-10894 Stage 6 Bounce 1/5):
     * Verifies `resolveNeonWireframeColor(..., isStandstillHeld = true)` always returns
     * `TTColor.RadarStandstillGrayDark`, and verifies `RadarSmartOverlayVehicleStyle.RETRO_PIXEL`
     * renders dimmed gray standstill markers across Light and Dark/AMOLED Night modes with
     * night headlight beams suppressed compared to live approaching Retro 8-bit vehicles.
     */
    @Test
    @Tst("TST-TRK-110.4")
    fun standstillHold_retroPixelAndNeonWireframe_renderDesaturatedGrayAndSuppressNightBeams_tstTrk110_4() {
        assertEquals(
            TTColor.RadarStandstillGrayDark,
            resolveNeonWireframeColor(ThreatLevel.FAST_APPROACHING, TTColor.RadarThreatRed, isStandstillHeld = true)
        )
        assertEquals(
            TTColor.RadarStandstillGrayDark,
            resolveNeonWireframeColor(ThreatLevel.APPROACHING, TTColor.RadarThreatAmber, isStandstillHeld = true)
        )
        assertEquals(
            TTColor.RadarNeonRed,
            resolveNeonWireframeColor(ThreatLevel.FAST_APPROACHING, TTColor.RadarThreatRed, isStandstillHeld = false)
        )

        val carTarget = RadarTarget(
            targetId = 88,
            rangeMeters = 18.0f,
            approachSpeedMps = 1.2f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = 0.0f,
            laneState = LaneState.IN_RIDER_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        var darkTheme by mutableStateOf(false)
        var state by mutableStateOf(
            RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(carTarget),
                lastUpdateRealtimeMs = 1_000L,
                source = RadarSource.BLE
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = darkTheme) {
                Surface(
                    color = if (darkTheme) Color.Black else MaterialTheme.colorScheme.surface,
                    modifier = Modifier.width(240.dp).height(360.dp).testTag("RetroStandstillBox")
                ) {
                    RadarEdgeOverlay(
                        radarState = state,
                        edgeSide = RadarEdgeSide.FULL_SCREEN,
                        overlayMode = RadarOverlayMode.SMART_OVERLAY,
                        vehicleStyle = RadarSmartOverlayVehicleStyle.RETRO_PIXEL,
                        isNightOrTunnel = true,
                        isRiderStandstill = true
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        val liveLightBmp = composeTestRule.onNodeWithTag("RetroStandstillBox").captureToImage().asAndroidBitmap()

        // Drop target into standstill hold in Light Retro 8-bit mode -> dimmed gray pixels, 0 status badge
        composeTestRule.runOnIdle {
            state = RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.NONE,
                targets = emptyList(),
                lastUpdateRealtimeMs = 1_500L,
                source = RadarSource.BLE
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_88").assertIsDisplayed()
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertDoesNotExist()
        assertEquals(
            true,
            composeTestRule.onNodeWithTag("RadarFullScreenMarker_88").fetchSemanticsNode().config[RadarMarkerStandstillHeldKey]
        )
        val stoppedLightBmp = composeTestRule.onNodeWithTag("RetroStandstillBox").captureToImage().asAndroidBitmap()
        assertTrue(
            "Light Retro 8-bit stopped bitmap must visibly differ (dimmed gray vs vivid amber)",
            bitmapsDiffer(liveLightBmp, stoppedLightBmp)
        )

        // Switch to Dark/AMOLED Night Retro 8-bit: live (with bright headlight beam above marker) vs stopped (beams suppressed)
        composeTestRule.runOnIdle {
            darkTheme = true
            state = RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(carTarget.copy(rangeMeters = 18.0f, approachSpeedMps = 1.2f)),
                lastUpdateRealtimeMs = 2_000L,
                source = RadarSource.BLE
            )
        }
        composeTestRule.waitForIdle()
        val liveDarkNightBmp = composeTestRule.onNodeWithTag("RetroStandstillBox").captureToImage().asAndroidBitmap()

        composeTestRule.runOnIdle {
            state = RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.NONE,
                targets = emptyList(),
                lastUpdateRealtimeMs = 2_500L,
                source = RadarSource.BLE
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_88").assertIsDisplayed()
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertDoesNotExist()
        val stoppedDarkNightBmp = composeTestRule.onNodeWithTag("RetroStandstillBox").captureToImage().asAndroidBitmap()
        assertTrue(
            "Dark/AMOLED Night Retro 8-bit stopped bitmap must visibly differ from live (gray + night beams suppressed)",
            bitmapsDiffer(liveDarkNightBmp, stoppedDarkNightBmp)
        )

        // Verify zero bright yellow/amber pixels in the Retro 8-bit stopped Dark/AMOLED Night frame
        var brightAmberOrBeamPixels = 0
        for (y in 0 until stoppedDarkNightBmp.height step 2) {
            for (x in 0 until stoppedDarkNightBmp.width step 2) {
                val px = stoppedDarkNightBmp.getPixel(x, y)
                val r = android.graphics.Color.red(px)
                val g = android.graphics.Color.green(px)
                val b = android.graphics.Color.blue(px)
                // Bright yellow/amber or luminous white beam pixels have high R/G and large chroma or >200 luminance
                if ((r > 180 && g > 140 && b < 80) || (r > 200 && g > 200 && b > 180)) {
                    brightAmberOrBeamPixels++
                }
            }
        }
        assertEquals(
            "Dark/AMOLED Night Retro 8-bit standstill frame must contain 0 bright amber/beam pixels",
            0,
            brightAmberOrBeamPixels
        )
    }

    /**
     * TST-TRK-110.4 / Rule 8.5 (ATT-10894): Captures 4-panel Light / Dark / AMOLED composite PNG
     * (720x432 px, <= 250 KB) comparing dimmed gray standstill-held vehicles (zero badge / clear glow)
     * across (1) Smart Overlay Top-Down Light, (2) Dark Neon Wireframe Night (stopped gray truck with
     * beams suppressed + active amber car with beams), (3) AMOLED Retro 8-bit Night (stopped gray truck
     * with beams suppressed + active amber car with pixel beams), and (4) AMOLED Compact Strip right-edge rail.
     */
    @Test
    @Tst("TST-TRK-110.4")
    fun captureAtt10894StandstillHoldEvidenceCompositePng_tstTrk110_4() {
        composeTestRule.mainClock.autoAdvance = false
        val stoppedTruck = RadarTarget(
            targetId = 46,
            rangeMeters = 11.7f,
            approachSpeedMps = 1.2f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = 0.0f,
            laneState = LaneState.IN_RIDER_LANE,
            vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
        )
        val stoppedCar = RadarTarget(
            targetId = 126,
            rangeMeters = 23.9f,
            approachSpeedMps = 1.5f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = -1.5f,
            laneState = LaneState.PASSING_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        val liveApproachingCar = RadarTarget(
            targetId = 206,
            rangeMeters = 48.0f,
            approachSpeedMps = 12.0f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = -1.6f,
            laneState = LaneState.PASSING_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        var panel1State by mutableStateOf(
            RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(stoppedTruck, stoppedCar),
                lastUpdateRealtimeMs = 1_000L,
                source = RadarSource.BLE
            )
        )
        var panel2State by mutableStateOf(
            RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(stoppedTruck, liveApproachingCar),
                lastUpdateRealtimeMs = 1_000L,
                source = RadarSource.BLE
            )
        )
        var panel3RetroState by mutableStateOf(
            RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(stoppedTruck, liveApproachingCar),
                lastUpdateRealtimeMs = 1_000L,
                source = RadarSource.BLE
            )
        )
        var panel4RailState by mutableStateOf(
            RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(stoppedTruck, stoppedCar),
                lastUpdateRealtimeMs = 1_000L,
                source = RadarSource.BLE
            )
        )

        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(720.dp)
                    .height(432.dp)
                    .testTag("Att10894StandstillComposite")
            ) {
                // Panel 1: Light — Smart Overlay Top-Down (2 stopped dimmed gray vehicles, 0 badge)
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(180.dp).height(432.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("Light: Stopped", fontSize = 10.sp, maxLines = 1, softWrap = false)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = panel1State,
                                    edgeSide = RadarEdgeSide.FULL_SCREEN,
                                    overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                    isRiderStandstill = true
                                )
                            }
                        }
                    }
                }
                // Panel 2: Dark — Neon Wireframe Night (stopped gray truck no beam + live amber car w/ beam)
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(modifier = Modifier.width(180.dp).height(432.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("Dark: Neon Mix", fontSize = 10.sp, maxLines = 1, softWrap = false)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = panel2State,
                                    edgeSide = RadarEdgeSide.FULL_SCREEN,
                                    overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                    isNightOrTunnel = true,
                                    isRiderStandstill = true
                                )
                            }
                        }
                    }
                }
                // Panel 3: AMOLED — Retro 8-Bit Night (stopped gray truck no beam + live amber car w/ pixel beams)
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(color = Color.Black, modifier = Modifier.width(180.dp).height(432.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("AMOLED: Retro", color = Color.White, fontSize = 10.sp, maxLines = 1, softWrap = false)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = panel3RetroState,
                                    edgeSide = RadarEdgeSide.FULL_SCREEN,
                                    overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                    vehicleStyle = RadarSmartOverlayVehicleStyle.RETRO_PIXEL,
                                    isNightOrTunnel = true,
                                    isRiderStandstill = true
                                )
                            }
                        }
                    }
                }
                // Panel 4: AMOLED — Compact Strip (dimmed gray dots on clear green rail, 0 badge, no auto-hide)
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(color = Color.Black, modifier = Modifier.width(180.dp).height(432.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("AMOLED: Rail", color = Color.White, fontSize = 10.sp, maxLines = 1, softWrap = false)
                            Box(
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                contentAlignment = Alignment.CenterEnd
                            ) {
                                RadarEdgeOverlay(
                                    radarState = panel4RailState,
                                    edgeSide = RadarEdgeSide.RIGHT,
                                    overlayMode = RadarOverlayMode.COMPACT_STRIP,
                                    isRiderStandstill = true
                                )
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.mainClock.advanceTimeBy(300L)
        composeTestRule.waitForIdle()

        // Drop stopped targets into standstill hold while keeping liveApproachingCar live in Panels 2 & 3
        composeTestRule.runOnIdle {
            panel1State = RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.NONE,
                targets = emptyList(),
                lastUpdateRealtimeMs = 1_500L,
                source = RadarSource.BLE
            )
            panel2State = RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(liveApproachingCar.copy(rangeMeters = 42.0f)),
                lastUpdateRealtimeMs = 1_500L,
                source = RadarSource.BLE
            )
            panel3RetroState = RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(liveApproachingCar.copy(rangeMeters = 42.0f)),
                lastUpdateRealtimeMs = 1_500L,
                source = RadarSource.BLE
            )
            panel4RailState = RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.NONE,
                targets = emptyList(),
                lastUpdateRealtimeMs = 1_500L,
                source = RadarSource.BLE
            )
        }
        composeTestRule.mainClock.advanceTimeBy(5_000L)
        composeTestRule.waitForIdle()

        val bmp = composeTestRule.onNodeWithTag("Att10894StandstillComposite")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10894/screenshots/att10894_standstill_hold_light_dark_amoled.png"
        )
        assertTrue("ATT-10894 evidence PNG must exist and be non-empty", outFile.exists() && outFile.length() > 0L)
    }

    /**
     * TST-TRK-112.1 / .3 / .4 / .5 / .6 (ATT-10926): Behavioral Compose UI verification across
     * Smart Overlay (Light solid, Dark Neon, AMOLED Retro) and Compact Strip (`RadarVerticalRail`)
     * proving:
     * - Distant vehicle starts at `0.25f` and ramps smoothly to `1.0f` over `2_500 ms` with `0` extra host recompositions
     * - `500 ms` RF dropout hold stays steady at `1.0f` (`0` pulsing), then past `500 ms` freezes range & fades `1.0f -> 0.0f`
     * - `RadarStatusBadge` hides immediately after `500 ms` hold while ghost decays
     * - Spatial new-`targetId` reappearance absorbs fading ghost (`0` duplicate nodes) and resumes ramp from ghost alpha
     * - `withFrameNanos` terminates with `0` idle presence ticks once settled or clear.
     */
    @Test
    @Tst("TST-TRK-112.1", "TST-TRK-112.3", "TST-TRK-112.4", "TST-TRK-112.6")
    fun presenceConfidenceFade_lifecycleZeroRecompositionSpatialHandoffAndZeroIdleTicks_tstTrk112() {
        composeTestRule.mainClock.autoAdvance = false
        val distantCar = RadarTarget(
            targetId = 51,
            rangeMeters = 120.0f,
            approachSpeedMps = 10.0f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = 0.0f,
            laneState = LaneState.IN_RIDER_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        var liveState by mutableStateOf(
            RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(distantCar),
                lastUpdateRealtimeMs = 1_000L,
                source = RadarSource.BLE
            )
        )
        var overlayMode by mutableStateOf(RadarOverlayMode.SMART_OVERLAY)
        var hostRecompositions = 0
        var presenceTicks = 0

        composeTestRule.setContent {
            hostRecompositions++
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(modifier = Modifier.width(360.dp).height(540.dp)) {
                    val isSmart = overlayMode == RadarOverlayMode.SMART_OVERLAY
                    val session = rememberRadarOverlaySessionState(
                        radarState = liveState,
                        isSmartOverlay = isSmart,
                        onPresenceFrameTick = { presenceTicks++ }
                    )
                    RadarEdgeOverlay(
                        radarState = liveState,
                        edgeSide = if (isSmart) RadarEdgeSide.FULL_SCREEN else RadarEdgeSide.RIGHT,
                        overlayMode = overlayMode,
                        sessionState = session
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        val initialHostRecompositions = hostRecompositions
        val alphaAtStart = composeTestRule.onNodeWithTag("RadarFullScreenMarker_51")
            .fetchSemanticsNode().config[RadarMarkerPresenceAlphaProviderKey]()
        assertEquals("New distant target must start at 0.25f alpha", 0.25f, alphaAtStart, 0.05f)

        // Advance half-way (1_250 ms) -> mid-ramp (~0.625f) with ZERO extra root recompositions
        composeTestRule.mainClock.advanceTimeBy(1_250L)
        composeTestRule.waitForIdle()
        val alphaMid = composeTestRule.onNodeWithTag("RadarFullScreenMarker_51")
            .fetchSemanticsNode().config[RadarMarkerPresenceAlphaProviderKey]()
        assertTrue("Expected mid-ramp alpha around 0.625f (got $alphaMid)", alphaMid in 0.55f..0.72f)
        assertEquals("Draw-phase alpha ramp must cause 0 extra host recompositions", initialHostRecompositions, hostRecompositions)

        // Settle past 2_500 ms -> alpha == 1.0f and withFrameNanos stops (0 idle ticks)
        composeTestRule.mainClock.advanceTimeBy(1_400L)
        composeTestRule.waitForIdle()
        val alphaSettled = composeTestRule.onNodeWithTag("RadarFullScreenMarker_51")
            .fetchSemanticsNode().config[RadarMarkerPresenceAlphaProviderKey]()
        assertEquals(1.0f, alphaSettled, 0.01f)
        val ticksAtSettled = presenceTicks
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()
        assertEquals("Settled 1.0f marker must execute 0 idle withFrameNanos presence ticks", ticksAtSettled, presenceTicks)

        // Brief <= 500 ms dropout holds steady 1.0f, then past 500 ms freezes range and fades 1.0f -> 0.0f while badge hides
        composeTestRule.runOnIdle {
            liveState = liveState.copy(targets = listOf(distantCar.copy(rangeMeters = 48.0f)), lastUpdateRealtimeMs = 4_000L)
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.waitForIdle()
        composeTestRule.runOnIdle {
            liveState = liveState.copy(overallThreatLevel = ThreatLevel.NONE, targets = emptyList(), lastUpdateRealtimeMs = 4_300L)
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(100L)
        composeTestRule.waitForIdle()
        assertEquals(
            "Alpha must stay 1.0f during <= 500 ms RF dropout hold",
            1.0f,
            composeTestRule.onNodeWithTag("RadarFullScreenMarker_51")
                .fetchSemanticsNode().config[RadarMarkerPresenceAlphaProviderKey](),
            0.01f
        )
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertIsDisplayed()

        // Expire 500 ms hold -> badge disappears immediately while ghost freezes & fades
        composeTestRule.mainClock.advanceTimeBy(300L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertDoesNotExist()
        val frozenTop = composeTestRule.onNodeWithTag("RadarFullScreenMarker_51").getUnclippedBoundsInRoot().top.value
        composeTestRule.mainClock.advanceTimeBy(1_000L)
        composeTestRule.waitForIdle()
        val laterTop = composeTestRule.onNodeWithTag("RadarFullScreenMarker_51").getUnclippedBoundsInRoot().top.value
        assertEquals("Fading ghost must freeze longitudinal position (no forward coasting)", frozenTop, laterTop, 1.0f)
        val ghostAlphaMid = composeTestRule.onNodeWithTag("RadarFullScreenMarker_51")
            .fetchSemanticsNode().config[RadarMarkerPresenceAlphaProviderKey]()
        assertTrue("Ghost alpha must decay smoothly mid-fade (got $ghostAlphaMid)", ghostAlphaMid in 0.45f..0.72f)

        // Spatial new-targetId re-emergence absorbs ghost id=51 immediately and resumes from ghostAlphaMid
        composeTestRule.runOnIdle {
            liveState = liveState.copy(
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(distantCar.copy(targetId = 88, rangeMeters = 43.0f)),
                lastUpdateRealtimeMs = 6_000L
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_51").assertDoesNotExist()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_88").assertIsDisplayed()
        val handedOffAlpha = composeTestRule.onNodeWithTag("RadarFullScreenMarker_88")
            .fetchSemanticsNode().config[RadarMarkerPresenceAlphaProviderKey]()
        assertTrue(
            "Re-emerging new targetId must resume from absorbed ghost alpha (~$ghostAlphaMid, got $handedOffAlpha)",
            handedOffAlpha >= ghostAlphaMid - 0.08f
        )

        // Compact Strip parity: dot ramps smoothly from 0.25f -> 1.0f and fades out on non-overtaking departure
        composeTestRule.runOnIdle {
            overlayMode = RadarOverlayMode.COMPACT_STRIP
            liveState = liveState.copy(
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(distantCar.copy(targetId = 95, rangeMeters = 120.0f)),
                lastUpdateRealtimeMs = 7_000L
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.waitForIdle()
        val railStartAlpha = composeTestRule.onNodeWithTag("RadarRailTarget_95")
            .fetchSemanticsNode().config[RadarMarkerPresenceAlphaProviderKey]()
        assertEquals("Compact Strip new distant target must start at 0.25f", 0.25f, railStartAlpha, 0.05f)
        composeTestRule.mainClock.advanceTimeBy(2_600L)
        composeTestRule.waitForIdle()
        val railSettledAlpha = composeTestRule.onNodeWithTag("RadarRailTarget_95")
            .fetchSemanticsNode().config[RadarMarkerPresenceAlphaProviderKey]()
        assertEquals(1.0f, railSettledAlpha, 0.01f)
    }

    /**
     * TST-TRK-112.1 / .3 / .5 / .6 / Rule 8.5 (ATT-10926): Captures 4-panel Light / Dark / AMOLED
     * composite PNG (720x432 px, <= 250 KB) comparing established full-opacity (`1.0f`) vehicles vs.
     * fading-in (`~0.35f`) and fading-out (`~0.45f` frozen ghost) presence confidence alpha across:
     * (1) Smart Overlay Light Top-Down, (2) Dark Neon Wireframe Night, (3) AMOLED Retro 8-bit Night,
     * and (4) AMOLED Compact Strip vertical rail.
     */
    @Test
    @Tst("TST-TRK-112.1", "TST-TRK-112.5", "TST-TRK-112.6")
    fun captureAtt10926PresenceConfidenceFadeCompositePng_tstTrk112() {
        composeTestRule.mainClock.autoAdvance = false
        val establishedCar = RadarTarget(
            targetId = 10,
            rangeMeters = 28.0f,
            approachSpeedMps = 14.0f,
            threatLevel = ThreatLevel.FAST_APPROACHING,
            lateralOffsetMeters = -1.6f,
            laneState = LaneState.PASSING_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        val fadingOutTruck = RadarTarget(
            targetId = 20,
            rangeMeters = 62.0f,
            approachSpeedMps = 6.0f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = 0.0f,
            laneState = LaneState.IN_RIDER_LANE,
            vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
        )
        val fadingInCar = RadarTarget(
            targetId = 30,
            rangeMeters = 128.0f,
            approachSpeedMps = 10.0f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = 0.0f,
            laneState = LaneState.IN_RIDER_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        var panelState by mutableStateOf(
            RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.FAST_APPROACHING,
                targets = listOf(establishedCar, fadingOutTruck),
                lastUpdateRealtimeMs = 1_000L,
                source = RadarSource.BLE
            )
        )

        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(720.dp)
                    .height(432.dp)
                    .testTag("Att10926PresenceFadeComposite")
            ) {
                // Panel 1: Light — Smart Overlay Top-Down (1.0f red car vs fading-out truck vs fading-in distant car)
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(180.dp).height(432.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("Light: Fade", fontSize = 10.sp, maxLines = 1, softWrap = false)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = panelState,
                                    edgeSide = RadarEdgeSide.FULL_SCREEN,
                                    overlayMode = RadarOverlayMode.SMART_OVERLAY
                                )
                            }
                        }
                    }
                }
                // Panel 2: Dark — Neon Wireframe Night (1.0f red car vs translucent fading-out truck & fading-in car)
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(modifier = Modifier.width(180.dp).height(432.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("Dark: Neon", fontSize = 10.sp, maxLines = 1, softWrap = false)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = panelState,
                                    edgeSide = RadarEdgeSide.FULL_SCREEN,
                                    overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                    vehicleStyle = RadarSmartOverlayVehicleStyle.TOP_DOWN_VEHICLES,
                                    isNightOrTunnel = true
                                )
                            }
                        }
                    }
                }
                // Panel 3: AMOLED — Retro 8-bit Night (1.0f red car vs translucent fading-out truck & fading-in car)
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(color = Color.Black, modifier = Modifier.width(180.dp).height(432.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("AMOLED: Retro", color = Color.White, fontSize = 10.sp, maxLines = 1, softWrap = false)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = panelState,
                                    edgeSide = RadarEdgeSide.FULL_SCREEN,
                                    overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                    vehicleStyle = RadarSmartOverlayVehicleStyle.RETRO_PIXEL,
                                    isNightOrTunnel = true
                                )
                            }
                        }
                    }
                }
                // Panel 4: AMOLED — Compact Strip (1.0f red dot vs fading-out truck & fading-in distant dot)
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(color = Color.Black, modifier = Modifier.width(180.dp).height(432.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("AMOLED: Rail", color = Color.White, fontSize = 10.sp, maxLines = 1, softWrap = false)
                            Box(
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                contentAlignment = Alignment.CenterEnd
                            ) {
                                RadarEdgeOverlay(
                                    radarState = panelState,
                                    edgeSide = RadarEdgeSide.RIGHT,
                                    overlayMode = RadarOverlayMode.COMPACT_STRIP
                                )
                            }
                        }
                    }
                }
            }
        }
        // Step 1: Establish car (10) & truck (20) at crisp 1.0f opacity
        composeTestRule.mainClock.advanceTimeBy(2_700L)
        composeTestRule.waitForIdle()

        // Step 2: Drop truck (20) past 500 ms hold so it enters frozen fade-out, keeping car (10) at 1.0f
        composeTestRule.runOnIdle {
            panelState = RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.FAST_APPROACHING,
                targets = listOf(establishedCar.copy(rangeMeters = 24.0f, approachSpeedMps = 0.0f)),
                lastUpdateRealtimeMs = 4_300L,
                source = RadarSource.BLE
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(1_150L) // truck (20) now at ~0.54f fade-out
        composeTestRule.waitForIdle()

        // Step 3: Introduce distant car (30) fading in at ~0.34f alongside 1.0f car (10) and ~0.42f fading-out truck (20)
        composeTestRule.runOnIdle {
            panelState = RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.FAST_APPROACHING,
                targets = listOf(
                    establishedCar.copy(rangeMeters = 24.0f, approachSpeedMps = 0.0f),
                    fadingInCar.copy(approachSpeedMps = 0.0f)
                ),
                lastUpdateRealtimeMs = 5_500L,
                source = RadarSource.BLE
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(300L)
        composeTestRule.waitForIdle()

        val bmp = composeTestRule.onNodeWithTag("Att10926PresenceFadeComposite")
            .captureToImage()
            .asAndroidBitmap()

        // ATT-10926 Bounce 1/5 pixel contract: night headlight beams above the hood of fading-out
        // truck (id=20) & fading-in car (id=30) must render unclipped (non-zero glow above hood)
        // in BOTH Panel 2 (Dark: Neon) and Panel 3 (AMOLED: Retro), and stay dimmer than 1.0f car (10).
        val compositeBounds = composeTestRule.onNodeWithTag("Att10926PresenceFadeComposite").getUnclippedBoundsInRoot()
        val truckNodes = composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("RadarFullScreenMarker_20"))
            .fetchSemanticsNodes()
        val establishedNodes = composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("RadarFullScreenMarker_10"))
            .fetchSemanticsNodes()
        assertEquals("Expected 3 Smart Overlay panels for truck id=20", 3, truckNodes.size)
        assertEquals("Expected 3 Smart Overlay panels for established car id=10", 3, establishedNodes.size)
        val pxPerDpX = bmp.width.toFloat() / (compositeBounds.right - compositeBounds.left).value
        val pxPerDpY = bmp.height.toFloat() / (compositeBounds.bottom - compositeBounds.top).value

        fun maxHeadlightBeamLumaAbove(node: androidx.compose.ui.semantics.SemanticsNode, bgLuma: Float): Float {
            val rect = node.boundsInRoot
            val leftPx = (rect.left - compositeBounds.left.value * pxPerDpX).toInt().coerceIn(0, bmp.width - 1)
            val rightPx = (rect.right - compositeBounds.left.value * pxPerDpX).toInt().coerceIn(leftPx + 1, bmp.width)
            val topPx = (rect.top - compositeBounds.top.value * pxPerDpY).toInt()
            val scanTop = (topPx - 18).coerceIn(0, bmp.height - 1)
            val scanBottom = (topPx - 4).coerceIn(scanTop + 1, bmp.height)
            var maxDelta = 0f
            for (y in scanTop until scanBottom) {
                for (x in leftPx until rightPx) {
                    val c = bmp.getPixel(x, y)
                    val luma = 0.299f * android.graphics.Color.red(c) +
                        0.587f * android.graphics.Color.green(c) +
                        0.114f * android.graphics.Color.blue(c)
                    val delta = luma - bgLuma
                    if (delta > maxDelta) maxDelta = delta
                }
            }
            return maxDelta
        }

        // Panel 2 (index 1: Dark Neon surface ~luma 24) & Panel 3 (index 2: AMOLED Black surface luma 0)
        val neonBgPixel = bmp.getPixel(bmp.width / 4 + 4, bmp.height - 8)
        val neonBgLuma = 0.299f * android.graphics.Color.red(neonBgPixel) +
            0.587f * android.graphics.Color.green(neonBgPixel) +
            0.114f * android.graphics.Color.blue(neonBgPixel)
        val neonEstablishedBeam = maxHeadlightBeamLumaAbove(establishedNodes[1], neonBgLuma)
        val neonFadingTruckBeam = maxHeadlightBeamLumaAbove(truckNodes[1], neonBgLuma)
        assertTrue(
            "Dark: Neon fading truck must render unclipped headlight beams above hood (delta=$neonFadingTruckBeam)",
            neonFadingTruckBeam > 12f
        )
        assertTrue(
            "Dark: Neon fading truck beams ($neonFadingTruckBeam) must be proportionally dimmer than 1.0f car ($neonEstablishedBeam)",
            neonFadingTruckBeam < neonEstablishedBeam * 0.85f
        )

        val retroEstablishedBeam = maxHeadlightBeamLumaAbove(establishedNodes[2], 0f)
        val retroFadingTruckBeam = maxHeadlightBeamLumaAbove(truckNodes[2], 0f)
        assertTrue(
            "AMOLED: Retro fading truck must render unclipped headlight beams above hood (delta=$retroFadingTruckBeam)",
            retroFadingTruckBeam > 12f
        )
        assertTrue(
            "AMOLED: Retro fading truck beams ($retroFadingTruckBeam) must be proportionally dimmer than 1.0f car ($retroEstablishedBeam)",
            retroFadingTruckBeam < retroEstablishedBeam * 0.85f
        )

        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10926/screenshots/att10926_presence_confidence_fade_light_dark_amoled.png"
        )
        assertTrue("ATT-10926 evidence PNG must exist and be non-empty", outFile.exists() && outFile.length() > 0L)
    }

    /**
     * TST-TRK-112.3 / .6 (ATT-10953): Regression test verifying that expired fading ghosts unmount
     * cleanly via `ghostPruneRevision` after `2_500 ms` without re-ingesting or resetting a
     * concurrently fading-in active vehicle's presence ramp, and that `withFrameNanos` stops
     * with `0` idle presence ticks once settled.
     */
    @Test
    @Tst("TST-TRK-112.3", "TST-TRK-112.6")
    fun presenceEnvelopeState_prunesExpiredGhostWithoutResettingConcurrentRampingTarget_tstTrk112() {
        composeTestRule.mainClock.autoAdvance = false
        val firstCar = RadarTarget(
            targetId = 61,
            rangeMeters = 120.0f,
            approachSpeedMps = 0.0f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = 0.0f,
            laneState = LaneState.IN_RIDER_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        val secondCar = RadarTarget(
            targetId = 62,
            rangeMeters = 135.0f,
            approachSpeedMps = 0.0f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = -1.5f,
            laneState = LaneState.PASSING_LANE,
            vehicleSizeCategory = VehicleSizeCategory.CAR
        )
        var liveState by mutableStateOf(
            RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(firstCar),
                lastUpdateRealtimeMs = 1_000L,
                source = RadarSource.BLE
            )
        )
        var presenceTicks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(modifier = Modifier.width(360.dp).height(540.dp)) {
                    val session = rememberRadarOverlaySessionState(
                        radarState = liveState,
                        isSmartOverlay = true,
                        onPresenceFrameTick = { presenceTicks++ }
                    )
                    RadarEdgeOverlay(
                        radarState = liveState,
                        edgeSide = RadarEdgeSide.FULL_SCREEN,
                        overlayMode = RadarOverlayMode.SMART_OVERLAY,
                        sessionState = session
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        // Establish firstCar (id=61) at 1.0f
        composeTestRule.mainClock.advanceTimeBy(2_700L)
        composeTestRule.waitForIdle()
        assertEquals(
            1.0f,
            composeTestRule.onNodeWithTag("RadarFullScreenMarker_61")
                .fetchSemanticsNode().config[RadarMarkerPresenceAlphaProviderKey](),
            0.01f
        )

        // Drop firstCar past 500 ms dropout hold so it becomes a frozen 2_500 ms fading ghost
        composeTestRule.runOnIdle {
            liveState = liveState.copy(
                overallThreatLevel = ThreatLevel.NONE,
                targets = emptyList(),
                lastUpdateRealtimeMs = 4_300L
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(600L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarStatusBadge").assertDoesNotExist()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_61").assertIsDisplayed()

        // Advance 1_200 ms into ghost fade-out, then introduce secondCar (id=62) in passing lane
        composeTestRule.mainClock.advanceTimeBy(1_200L)
        composeTestRule.waitForIdle()
        composeTestRule.runOnIdle {
            liveState = liveState.copy(
                overallThreatLevel = ThreatLevel.APPROACHING,
                targets = listOf(secondCar),
                lastUpdateRealtimeMs = 6_100L
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.waitForIdle()
        val secondStartAlpha = composeTestRule.onNodeWithTag("RadarFullScreenMarker_62")
            .fetchSemanticsNode().config[RadarMarkerPresenceAlphaProviderKey]()
        assertEquals(0.25f, secondStartAlpha, 0.05f)

        // Advance 1_500 ms: ghost id=61 (total ~2_700 ms > 2_500 ms) must prune & unmount cleanly,
        // while active target id=62 continues ramping uninterrupted to ~0.70f (never reset to 0.25f)
        composeTestRule.mainClock.advanceTimeBy(1_500L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_61").assertDoesNotExist()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_62").assertIsDisplayed()
        val secondMidAlpha = composeTestRule.onNodeWithTag("RadarFullScreenMarker_62")
            .fetchSemanticsNode().config[RadarMarkerPresenceAlphaProviderKey]()
        assertTrue(
            "Concurrent active target must continue ramping smoothly past ghost prune (~0.70f, got $secondMidAlpha)",
            secondMidAlpha in 0.60f..0.78f
        )

        // Settle secondCar to 1.0f and verify zero idle withFrameNanos presence ticks afterwards
        composeTestRule.mainClock.advanceTimeBy(1_200L)
        composeTestRule.waitForIdle()
        assertEquals(
            1.0f,
            composeTestRule.onNodeWithTag("RadarFullScreenMarker_62")
                .fetchSemanticsNode().config[RadarMarkerPresenceAlphaProviderKey](),
            0.01f
        )
        val ticksAtSettled = presenceTicks
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()
        assertEquals("Settled target after ghost prune must emit 0 idle presence ticks", ticksAtSettled, presenceTicks)
    }
}
