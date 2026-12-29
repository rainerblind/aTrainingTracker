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

package com.atrainingtracker.trainingtracker.ui.common.filters

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Robolectric `createComposeRule()` behavioral UI test suite for [StartLocationFilterSection]
 * (`REQ-UI-509.1`, `TST-UI-509`, `REQ-PRO-132`, `ATT-10326`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class StartLocationFilterSectionTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    private val sampleLocations = listOf(
        KnownLocationItem(1L, "Home", 500.0, 200, LatLng(48.1, 11.5), hitCount = 10, isLocked = false, source = ElevationSource.INTERNET_DEM),
        KnownLocationItem(2L, "Work", 505.0, 200, LatLng(48.2, 11.6), hitCount = 6, isLocked = false, source = ElevationSource.INTERNET_DEM),
        KnownLocationItem(3L, "Cabin", 510.0, 200, LatLng(47.5, 12.0), hitCount = 2, isLocked = false, source = ElevationSource.GPS_FALLBACK)
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        TuningPreferencesDataStore.setInstanceForTesting(null)
    }

    @Tst("TST-UI-509")
    @Test
    fun testConfigurableThreshold_filtersInfrequentAndFormatsToggleChip() {
        var selectedName: String? = null
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                StartLocationFilterSection(
                    knownLocations = sampleLocations,
                    selectedLat = null,
                    selectedLng = null,
                    onLocationSelected = { name, _, _, _ -> selectedName = name },
                    minStartsThreshold = 8
                )
            }
        }

        // At threshold 8, only Home (10) is shown; Work (6) & Cabin (2) are hidden until "Show all"
        composeTestRule.onNodeWithText("Home").assertIsDisplayed()
        composeTestRule.onNodeWithText("Work").assertDoesNotExist()
        composeTestRule.onNodeWithText("Cabin").assertDoesNotExist()

        val showAllText = context.getString(R.string.filter_locations_show_all)
        val showFrequentText = context.getString(R.string.filter_locations_show_frequent, 8)
        composeTestRule.onNodeWithText(showAllText).assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        // Expanded: all 3 locations shown & toggle displays formatted threshold "Only ≥ 8 starts"
        composeTestRule.onNodeWithText("Work").assertIsDisplayed()
        composeTestRule.onNodeWithText("Cabin").assertIsDisplayed().performClick()
        assertEquals("Cabin", selectedName)
        composeTestRule.onNodeWithText(showFrequentText).assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        // Collapsed again: infrequent hidden
        composeTestRule.onNodeWithText("Work").assertDoesNotExist()
        composeTestRule.onNodeWithText(showAllText).assertIsDisplayed()
    }

    @Tst("TST-UI-509")
    @Test
    fun testSelectedInfrequentLocation_remainsVisibleWhenCollapsed() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                StartLocationFilterSection(
                    knownLocations = sampleLocations,
                    selectedLat = 47.5,
                    selectedLng = 12.0,
                    onLocationSelected = { _, _, _, _ -> },
                    minStartsThreshold = 8
                )
            }
        }

        // Home (>= 8) and currently selected Cabin (hitCount = 2) are both shown; Work (6, unselected) is hidden
        composeTestRule.onNodeWithText("Home").assertIsDisplayed()
        composeTestRule.onNodeWithText("Cabin").assertIsDisplayed()
        composeTestRule.onNodeWithText("Work").assertDoesNotExist()
    }

    @Tst("TST-UI-509")
    @Test
    fun testThresholdOne_showsAllLocationsWithoutToggleChip() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                StartLocationFilterSection(
                    knownLocations = sampleLocations,
                    selectedLat = null,
                    selectedLng = null,
                    onLocationSelected = { _, _, _, _ -> },
                    minStartsThreshold = 1
                )
            }
        }

        composeTestRule.onNodeWithText("Home").assertIsDisplayed()
        composeTestRule.onNodeWithText("Work").assertIsDisplayed()
        composeTestRule.onNodeWithText("Cabin").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.filter_locations_show_all)).assertDoesNotExist()
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Tst("TST-UI-509")
    @Test
    fun testDefaultNullOverride_reactsToTuningPreferencesDataStoreUpdates() {
        val backingState = MutableStateFlow(emptyPreferences())
        val fakeStore = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = backingState
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
                val updated = transform(backingState.value)
                backingState.value = updated
                return updated
            }
        }
        val ds = TuningPreferencesDataStore.createForTesting(
            context = context,
            testScope = TestScope(UnconfinedTestDispatcher()),
            dataStoreOverride = fakeStore
        )
        runBlocking { ds.updateKnownLocationsMinStarts(8) }
        TuningPreferencesDataStore.setInstanceForTesting(ds)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                StartLocationFilterSection(
                    knownLocations = sampleLocations,
                    selectedLat = null,
                    selectedLng = null,
                    onLocationSelected = { _, _, _, _ -> }
                )
            }
        }

        // With DataStore threshold = 8, Work (hitCount = 6) is hidden
        composeTestRule.onNodeWithText("Home").assertIsDisplayed()
        composeTestRule.onNodeWithText("Work").assertDoesNotExist()

        // Reset to Defaults restores 5 -> Work (hitCount = 6) immediately becomes visible
        runBlocking { ds.resetToDefaults() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Work").assertIsDisplayed()
        composeTestRule.onNodeWithText("Cabin").assertDoesNotExist()
    }
}
