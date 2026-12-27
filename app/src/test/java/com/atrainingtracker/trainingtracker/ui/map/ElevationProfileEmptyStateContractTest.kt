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
import android.content.Context
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.LocalizationTestCache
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
 * TST-UI-357, TST-UI-2823.1 / REQ-UI-394, REQ-UI-2823.1 (ATT-3779, ATT-10948):
 * Behavioral Robolectric Compose UI and localization tests verifying [ElevationProfile]
 * empty-state rendering, canonical minimum height sizing (`70.dp`), suppression when
 * `showEmptyState = false`, and 9-locale parity for `elevation_profile_empty_state`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class ElevationProfileEmptyStateContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-357", "TST-UI-2823.1")
    fun testCanonicalMinimumElevationProfileHeight_zeroRangeIs70Dp() {
        val height = calculateElevationProfileHeight(0.0)
        assertEquals(70.dp, height)
    }

    @Test
    @Tst("TST-UI-357", "TST-UI-2823.1")
    fun testElevationProfile_showEmptyStateTrue_rendersLocalizedEmptyStateAtCanonical70DpHeight() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val emptyText = context.getString(R.string.elevation_profile_empty_state)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    ElevationProfile(
                        pathPoints = emptyList(),
                        currentDistance = null,
                        showEmptyState = true,
                        modifier = Modifier.testTag("empty_elevation_profile")
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(emptyText).assertIsDisplayed()
        val bounds = composeTestRule.onNodeWithTag("empty_elevation_profile").getUnclippedBoundsInRoot()
        assertEquals(70f, (bounds.bottom - bounds.top).value, 1.0f)
    }

    @Test
    @Tst("TST-UI-357", "TST-UI-2823.1")
    fun testElevationProfile_showEmptyStateFalse_rendersNothingForSinglePointPath() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val emptyText = context.getString(R.string.elevation_profile_empty_state)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    ElevationProfile(
                        pathPoints = listOf(PathPoint(0.0, LatLng(48.10, 11.50), altitude = 500.0)),
                        currentDistance = null,
                        showEmptyState = false
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(emptyText).assertDoesNotExist()
        composeTestRule.onNodeWithTag("elevation_profile_canvas_container").assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-357", "TST-UI-2823.1")
    fun testElevationProfileEmptyState_definedAcrossAllNineLocales() {
        val locales = listOf(
            "values",
            "values-de",
            "values-es",
            "values-fr",
            "values-it",
            "values-ja",
            "values-nl",
            "values-pl",
            "values-pt"
        )

        for (locale in locales) {
            val strings = LocalizationTestCache.getStrings(locale)
            assertTrue("Missing elevation_profile_empty_state in $locale", strings.containsKey("elevation_profile_empty_state"))
            assertTrue(
                "elevation_profile_empty_state in $locale must not be blank",
                strings["elevation_profile_empty_state"].orEmpty().isNotBlank()
            )
        }
    }
}
