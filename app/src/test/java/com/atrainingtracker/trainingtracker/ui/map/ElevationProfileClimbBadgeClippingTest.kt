/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.ui.map

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI and math tests verifying dynamic font-scale aware top clearance,
 * container stability, minimum chart height guarantees, and boundary ceiling / margin clamping
 * for climb category marker badges in [ElevationProfile]
 * (TST-UI-322, TST-UI-2823.1, REQ-UI-274, REQ-UI-2823.1).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class ElevationProfileClimbBadgeClippingTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun buildClimbPath(): List<PathPoint> = listOf(
        PathPoint(0.0, LatLng(48.10, 11.50), altitude = 500.0, timeSec = 0L),
        PathPoint(500.0, LatLng(48.11, 11.51), altitude = 620.0, timeSec = 60L),
        PathPoint(1000.0, LatLng(48.12, 11.52), altitude = 540.0, timeSec = 120L)
    )

    private fun buildSampleClimbs(path: List<PathPoint>): List<Climb> = listOf(
        Climb(
            id = 1L,
            name = "Summit Peak",
            startLat = path.first().latLng.latitude,
            startLng = path.first().latLng.longitude,
            endLat = path[1].latLng.latitude,
            endLng = path[1].latLng.longitude,
            distanceMeters = 500.0,
            elevationGainMeters = 120.0,
            avgGradePercent = 8.0,
            maxGradePercent = 12.0,
            category = ClimbCategory.CAT_2,
            pathPoints = path.subList(0, 2)
        )
    )

    @Test
    @Tst("TST-UI-322", "TST-UI-2823.1")
    fun testClimbBadge_dynamicTopClearance_expandsCompactCanvasPaddingWhenClimbsPresent() {
        val path = buildClimbPath()
        val climbs = buildSampleClimbs(path)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    Column {
                        ElevationProfile(
                            pathPoints = path,
                            currentDistance = null,
                            showZoomControls = false,
                            climbs = emptyList(),
                            modifier = Modifier.testTag("compact_no_climbs")
                        )
                        ElevationProfile(
                            pathPoints = path,
                            currentDistance = null,
                            showZoomControls = false,
                            climbs = climbs,
                            modifier = Modifier.testTag("compact_with_climbs")
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val noClimbsBounds = composeTestRule.onNodeWithTag("compact_no_climbs").getUnclippedBoundsInRoot()
        val withClimbsBounds = composeTestRule.onNodeWithTag("compact_with_climbs").getUnclippedBoundsInRoot()
        val noClimbsHeight = (noClimbsBounds.bottom - noClimbsBounds.top).value
        val withClimbsHeight = (withClimbsBounds.bottom - withClimbsBounds.top).value

        assertTrue(
            "Compact ElevationProfile with climbs ($withClimbsHeight dp) must add top clearance over no-climbs ($noClimbsHeight dp)",
            withClimbsHeight >= noClimbsHeight + 7.5f
        )
    }

    @Test
    @Tst("TST-UI-322", "TST-UI-2823.1")
    fun testClimbBadge_fixedHeight_preservesContainerHeightWithAndWithoutClimbs() {
        val path = buildClimbPath()
        val climbs = buildSampleClimbs(path)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    Column {
                        ElevationProfile(
                            pathPoints = path,
                            currentDistance = null,
                            showZoomControls = true,
                            fixedHeight = 120.dp,
                            climbs = emptyList(),
                            modifier = Modifier.testTag("fixed_no_climbs")
                        )
                        ElevationProfile(
                            pathPoints = path,
                            currentDistance = null,
                            showZoomControls = true,
                            fixedHeight = 120.dp,
                            climbs = climbs,
                            modifier = Modifier.testTag("fixed_with_climbs")
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val b1 = composeTestRule.onNodeWithTag("fixed_no_climbs").getUnclippedBoundsInRoot()
        val b2 = composeTestRule.onNodeWithTag("fixed_with_climbs").getUnclippedBoundsInRoot()
        assertEquals(
            "Fixed-height ElevationProfile container must remain stable when climbs are present",
            (b1.bottom - b1.top).value,
            (b2.bottom - b2.top).value,
            1.0f
        )
    }

    @Test
    @Tst("TST-UI-322", "TST-UI-2823.1")
    fun testClimbBadge_accessibilityFontScaling_increasesCompactProfileHeight() {
        val path = buildClimbPath()
        val climbs = buildSampleClimbs(path)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    Column {
                        CompositionLocalProvider(LocalDensity provides Density(density = 2f, fontScale = 1.0f)) {
                            ElevationProfile(
                                pathPoints = path,
                                currentDistance = null,
                                showZoomControls = false,
                                climbs = climbs,
                                modifier = Modifier.testTag("climbs_scale_1x")
                            )
                        }
                        CompositionLocalProvider(LocalDensity provides Density(density = 2f, fontScale = 2.0f)) {
                            ElevationProfile(
                                pathPoints = path,
                                currentDistance = null,
                                showZoomControls = false,
                                climbs = climbs,
                                modifier = Modifier.testTag("climbs_scale_2x")
                            )
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("climbs_scale_1x").assertIsDisplayed()
        composeTestRule.onNodeWithTag("climbs_scale_2x").assertIsDisplayed()
        val h1x = composeTestRule.onNodeWithTag("climbs_scale_1x").getUnclippedBoundsInRoot()
            .let { (it.bottom - it.top).value }
        val h2x = composeTestRule.onNodeWithTag("climbs_scale_2x").getUnclippedBoundsInRoot()
            .let { (it.bottom - it.top).value }
        assertTrue("2.0x fontScale ($h2x dp) must reserve extra clearance over 1.0x ($h1x dp)", h2x > h1x)
    }

    @Test
    @Tst("TST-UI-322", "TST-UI-2823.1")
    fun testClimbBadge_directEngine_clearanceAndEffectivePadding() {
        assertEquals(24f, ElevationProfileZoomMath.calculateRequiredClimbTopClearance(10f), 0.001f)
        assertEquals(29f, ElevationProfileZoomMath.calculateRequiredClimbTopClearance(15f), 0.001f)
        assertEquals(34f, ElevationProfileZoomMath.calculateRequiredClimbTopClearance(20f), 0.001f)

        val effectiveCompact = ElevationProfileZoomMath.calculateEffectiveTopPadding(
            fixedHeightDp = null,
            baseTopPaddingDp = 16f,
            bottomPaddingDp = 24f,
            requiredClearanceDp = 24f,
            isTimeDomain = false,
            hasClimbs = true
        )
        assertEquals(24f, effectiveCompact, 0.001f)

        val effectiveDetail = ElevationProfileZoomMath.calculateEffectiveTopPadding(
            fixedHeightDp = null,
            baseTopPaddingDp = 24f,
            bottomPaddingDp = 24f,
            requiredClearanceDp = 24f,
            isTimeDomain = false,
            hasClimbs = true
        )
        assertEquals(24f, effectiveDetail, 0.001f)

        val effectiveEmpty = ElevationProfileZoomMath.calculateEffectiveTopPadding(
            fixedHeightDp = null,
            baseTopPaddingDp = 16f,
            bottomPaddingDp = 24f,
            requiredClearanceDp = 24f,
            isTimeDomain = false,
            hasClimbs = false
        )
        assertEquals(16f, effectiveEmpty, 0.001f)

        val effectiveConstrained = ElevationProfileZoomMath.calculateEffectiveTopPadding(
            fixedHeightDp = 50f,
            baseTopPaddingDp = 16f,
            bottomPaddingDp = 18f,
            requiredClearanceDp = 24f,
            isTimeDomain = false,
            hasClimbs = true,
            minChartHeightDp = 32f
        )
        assertEquals(8f, effectiveConstrained, 0.001f)
    }

    @Test
    @Tst("TST-UI-322", "TST-UI-2823.1")
    fun testClimbBadge_directEngine_clampedPillTopAndLeft_ltrAndRtl() {
        val clampedTop = ElevationProfileZoomMath.calculateClampedPillTop(
            unconstrainedPillTop = -22f,
            effectiveTopPaddingPx = 24f,
            safetyMarginPx = 2f
        )
        assertEquals(-22f, clampedTop, 0.001f)
        assertEquals(2f, 24f + clampedTop, 0.001f)

        val clampedTopConstrained = ElevationProfileZoomMath.calculateClampedPillTop(
            unconstrainedPillTop = -22f,
            effectiveTopPaddingPx = 8f,
            safetyMarginPx = 2f
        )
        assertEquals(-6f, clampedTopConstrained, 0.001f)
        assertEquals(2f, 8f + clampedTopConstrained, 0.001f)

        val leftClamped = ElevationProfileZoomMath.calculateClampedPillLeft(
            summitXPx = 0f,
            pillWidthPx = 40f,
            canvasWidthPx = 300f,
            safetyMarginPx = 2f
        )
        assertEquals(2f, leftClamped, 0.001f)

        val rightClamped = ElevationProfileZoomMath.calculateClampedPillLeft(
            summitXPx = 300f,
            pillWidthPx = 40f,
            canvasWidthPx = 300f,
            safetyMarginPx = 2f
        )
        assertEquals(258f, rightClamped, 0.001f)
        assertEquals(298f, rightClamped + 40f, 0.001f)
    }
}
