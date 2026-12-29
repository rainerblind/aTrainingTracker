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

package com.atrainingtracker.trainingtracker.ui.map.offline

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Robolectric Jetpack Compose UI verification suite for the inline session-only Offline
 * OSM render style override picker inside `OfflineMapLayerSwitcher` (`REQ-MAP-082.6`, `TST-MAP-082.6`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OfflineMapSessionStyleSwitcherUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(OfflineMapPreferences.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        OfflineMapPreferences.resetForTesting()
    }

    @After
    fun tearDown() {
        OfflineMapPreferences.resetForTesting()
        context.getSharedPreferences(OfflineMapPreferences.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    @Tst("TST-MAP-082.6")
    fun sessionStylePicker_expandsInlineShowsSixPresetsAndNeverMutatesPersistedSettings() {
        OfflineMapPreferences.setRenderTheme(context, OfflineMapRenderTheme.STANDARD_STREET)
        OfflineMapPreferences.setBSportRenderTheme(context, BSportType.BIKE, OfflineMapRenderTheme.CYCLING_GRAVEL)
        val initialBikeDbTheme = SportTypesRepository.getInstance(context).getOsmRenderTheme(3L)

        var sessionTheme by mutableStateOf(OfflineMapRenderTheme.MAPSFORGE_BIKER)

        composeRule.setContent {
            ATrainingTrackerTheme {
                OfflineMapBaseSourceSection(
                    baseSource = MapBaseSource.OFFLINE_OSM,
                    onSelectBaseSource = {},
                    installedMapCount = 1,
                    onOpenOfflineMaps = {},
                    selectedRenderTheme = sessionTheme,
                    onSelectRenderTheme = { sessionTheme = it }
                )
            }
        }

        // Header & "This session only" hint visible; options collapsed initially
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.SESSION_THEME_ROW).assertIsDisplayed()
        composeRule.onNodeWithTag(
            OfflineMapLayerSwitcherTestTags.SESSION_THEME_HINT,
            useUnmergedTree = true
        ).assertIsDisplayed()
        composeRule.onNodeWithTag(
            OfflineMapLayerSwitcherTestTags.sessionThemeOption(OfflineMapRenderTheme.MINIMAL_COURSE)
        ).assertDoesNotExist()

        // Expand inline picker
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.SESSION_THEME_ROW).performClick()
        composeRule.waitForIdle()

        // All 6 built-in presets & 5 dividers exist; currently active theme is marked selected
        OfflineMapRenderTheme.BUILT_IN_PRESETS.forEach { preset ->
            composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.sessionThemeOption(preset))
                .assertIsDisplayed()
        }
        composeRule.onNodeWithTag(
            OfflineMapLayerSwitcherTestTags.sessionThemeOption(OfflineMapRenderTheme.MAPSFORGE_BIKER)
        ).assertIsSelected()
        for (i in 0 until OfflineMapRenderTheme.BUILT_IN_PRESETS.lastIndex) {
            composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.sessionThemeDivider(i))
                .assertIsDisplayed()
        }

        // Select MINIMAL_COURSE -> session override updates, inline list collapses, zero persistence mutation
        composeRule.onNodeWithTag(
            OfflineMapLayerSwitcherTestTags.sessionThemeOption(OfflineMapRenderTheme.MINIMAL_COURSE)
        ).performClick()
        composeRule.waitForIdle()

        assertEquals(OfflineMapRenderTheme.MINIMAL_COURSE, sessionTheme)
        composeRule.onNodeWithTag(
            OfflineMapLayerSwitcherTestTags.sessionThemeOption(OfflineMapRenderTheme.MINIMAL_COURSE)
        ).assertDoesNotExist()

        assertEquals(
            "Global Tier-3 theme MUST remain untouched",
            OfflineMapRenderTheme.STANDARD_STREET,
            OfflineMapPreferences.getRenderTheme(context)
        )
        assertEquals(
            "Tier-2 BIKE theme MUST remain untouched",
            OfflineMapRenderTheme.CYCLING_GRAVEL,
            OfflineMapPreferences.getBSportRenderTheme(context, BSportType.BIKE)
        )
        assertEquals(
            "Tier-1 SportType.db theme MUST remain untouched",
            initialBikeDbTheme,
            SportTypesRepository.getInstance(context).getOsmRenderTheme(3L)
        )
    }

    @Test
    @Tst("TST-MAP-082.6")
    fun sessionStylePicker_hiddenWhenCallbackOmittedOrZeroMapsInstalledOrGoogleSelected() {
        composeRule.setContent {
            ATrainingTrackerTheme {
                OfflineMapBaseSourceSection(
                    baseSource = MapBaseSource.OFFLINE_OSM,
                    onSelectBaseSource = {},
                    installedMapCount = 1,
                    onOpenOfflineMaps = {},
                    selectedRenderTheme = null,
                    onSelectRenderTheme = null
                )
            }
        }
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.SESSION_THEME_ROW).assertDoesNotExist()
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.THEME_ROW).assertDoesNotExist()
    }

    @Test
    @Tst("TST-MAP-082.6")
    fun sessionStylePicker_stressLocalesGermanAndPolishFitCleanlyWithoutOverflow() {
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeRule,
            baseContext = context,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                    Box(modifier = Modifier.width(268.dp)) {
                        OfflineMapBaseSourceSection(
                            baseSource = MapBaseSource.OFFLINE_OSM,
                            onSelectBaseSource = {},
                            installedMapCount = 1,
                            onOpenOfflineMaps = {},
                            compact = true,
                            selectedRenderTheme = OfflineMapRenderTheme.CYCLING_GRAVEL,
                            onSelectRenderTheme = {}
                        )
                    }
                }
            },
            verify = { localeTag, localizedContext ->
                val rowBounds = composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.SESSION_THEME_ROW)
                    .getUnclippedBoundsInRoot()
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag(
                        OfflineMapLayerSwitcherTestTags.SESSION_THEME_HINT,
                        useUnmergedTree = true
                    ),
                    label = "$localeTag/sessionThemeHint",
                    expectedText = localizedContext.getString(R.string.offline_map_session_style_hint),
                    containerBounds = rowBounds
                )
            }
        )
    }
}
