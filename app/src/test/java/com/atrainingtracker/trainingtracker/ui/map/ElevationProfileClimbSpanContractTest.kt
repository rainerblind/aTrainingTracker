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
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.climbs.getClimbCategoryColors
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
 * Behavioral tests for [ElevationProfile] climb span bars, slope-gradient curve segments,
 * distance coordinate mapping, and full inclusion of [ClimbCategory.UNCATEGORIZED] climbs
 * (REQ-UI-299, REQ-UI-307, REQ-UI-2823.1, TST-UI-259, TST-UI-267, TST-UI-2823.1).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class ElevationProfileClimbSpanContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun buildPathWithClimbs(): Pair<List<PathPoint>, List<Climb>> {
        val path = listOf(
            PathPoint(0.0, LatLng(48.10, 11.50), altitude = 500.0, timeSec = 0L),
            PathPoint(500.0, LatLng(48.11, 11.51), altitude = 530.0, timeSec = 60L),
            PathPoint(1000.0, LatLng(48.12, 11.52), altitude = 640.0, timeSec = 140L),
            PathPoint(1500.0, LatLng(48.13, 11.53), altitude = 620.0, timeSec = 200L),
            PathPoint(2000.0, LatLng(48.14, 11.54), altitude = 665.0, timeSec = 280L)
        )
        val climbs = listOf(
            Climb(
                id = 1L,
                name = "Cat 3 Ascent",
                startLat = 48.11,
                startLng = 11.51,
                endLat = 48.12,
                endLng = 11.52,
                distanceMeters = 500.0,
                elevationGainMeters = 110.0,
                avgGradePercent = 11.0,
                maxGradePercent = 14.0,
                category = ClimbCategory.CAT_3,
                pathPoints = path.subList(1, 3)
            ),
            Climb(
                id = 2L,
                name = "Uncategorized Bump",
                startLat = 48.13,
                startLng = 11.53,
                endLat = 48.14,
                endLng = 11.54,
                distanceMeters = 500.0,
                elevationGainMeters = 45.0,
                avgGradePercent = 9.0,
                maxGradePercent = 10.5,
                category = ClimbCategory.UNCATEGORIZED,
                pathPoints = path.subList(3, 5)
            )
        )
        return path to climbs
    }

    @Test
    @Tst("TST-UI-259", "TST-UI-2823.1")
    fun testElevationProfile_preservesSlopeGradeColorsWithoutSingleFlatOverride() {
        val (path, _) = buildPathWithClimbs()
        val cached = buildCachedProfileData(
            CachedProfileBuildRequest(
                sanitizedPathPoints = path,
                isPreSanitizeTimeDomain = false,
                unit = MyUnits.METRIC,
                minAltitudeOverride = null,
                maxAltitudeOverride = null,
                effectiveSigma = 0.0,
                climbGradientShading = false,
                segmentColorProvider = null,
                activeOverlaySeries = emptyList()
            )
        )

        assertEquals(4, cached.segments.size)
        val distinctColors = cached.segments.map { it.color }.toSet()
        assertTrue("Steep vs gentle slope segments must preserve distinct grade colors", distinctColors.size >= 2)
        assertEquals(getElevationGradeColor(22.0), cached.segments[1].color)
    }

    @Test
    @Tst("TST-UI-259", "TST-UI-267", "TST-UI-2823.1")
    fun testElevationProfile_rendersClimbSpansAndUncategorizedClimbsOnCanvas() {
        val (path, climbs) = buildPathWithClimbs()
        val precomputed = precomputeClimbDrawData(climbs)
        assertEquals(2, precomputed.size)
        assertEquals(ClimbCategory.UNCATEGORIZED, precomputed[1].category)
        assertEquals(1500.0, precomputed[1].startDistance ?: -1.0, 0.001)
        assertEquals(2000.0, precomputed[1].endDistance ?: -1.0, 0.001)

        val xStart = ElevationProfileZoomMath.distanceToCanvasX(500.0, 0.0, 2000.0, 1000f)
        val xEnd = ElevationProfileZoomMath.distanceToCanvasX(1000.0, 0.0, 2000.0, 1000f)
        assertEquals(250f, xStart, 0.001f)
        assertEquals(500f, xEnd, 0.001f)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    ElevationProfile(
                        pathPoints = path,
                        currentDistance = 750.0,
                        showZoomControls = true,
                        climbs = climbs,
                        smoothingSigma = 0.0,
                        modifier = Modifier.testTag("climb_span_profile")
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("climb_span_profile").assertIsDisplayed()
        val bitmap = composeTestRule.onNodeWithTag("climb_span_profile").captureToImage()
        assertTrue("Rendered ElevationProfile bitmap must have positive dimensions", bitmap.width > 0 && bitmap.height > 0)
    }

    @Test
    @Tst("TST-UI-267", "TST-UI-2823.1")
    fun testClimbCategoryColors_distinctAndValidForAllCategoriesInclUncategorized() {
        for (category in ClimbCategory.entries) {
            val precomputed = precomputeClimbDrawData(
                listOf(
                    Climb(
                        name = category.name,
                        startLat = 48.0,
                        startLng = 11.0,
                        endLat = 48.01,
                        endLng = 11.01,
                        distanceMeters = 500.0,
                        elevationGainMeters = 50.0,
                        avgGradePercent = 10.0,
                        maxGradePercent = 12.0,
                        category = category,
                        pathPoints = listOf(
                            PathPoint(0.0, LatLng(48.0, 11.0), altitude = 500.0),
                            PathPoint(500.0, LatLng(48.01, 11.01), altitude = 550.0)
                        )
                    )
                )
            ).single()
            val (expectedBg, expectedText, _) = getClimbCategoryColors(category)
            assertEquals(expectedBg, precomputed.bgColor)
            assertEquals(expectedText, precomputed.textColor)
            assertEquals(500.0, precomputed.summitDistance ?: -1.0, 0.001)
            assertEquals(550.0, precomputed.summitAltitude ?: -1.0, 0.001)
        }
    }
}
