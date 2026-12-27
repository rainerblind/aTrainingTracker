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

package com.atrainingtracker.trainingtracker.ui.knownlocations

import android.app.Application
import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.CANONICAL_MATERIAL_HEART_PATH_DATA
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * Behavioral Compose UI, presentation model, and 9-locale localization test suite for
 * [KnownLocationsScreen] (REQ-UI-165, REQ-UI-166, REQ-UI-466, REQ-UI-470, TST-UI-117, TST-UI-466).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class KnownLocationsScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    private val sampleItems = listOf(
        KnownLocationItem(
            id = 1L,
            name = "Marienplatz",
            altitude = 520.0,
            radius = 200,
            latLng = LatLng(48.13715, 11.57612),
            hitCount = 42,
            isLocked = true,
            source = ElevationSource.MANUAL_USER
        ),
        KnownLocationItem(
            id = 2L,
            name = "Englischer Garten",
            altitude = 505.4,
            radius = 200,
            latLng = LatLng(48.15542, 11.59011),
            hitCount = 15,
            isLocked = false,
            source = ElevationSource.INTERNET_DEM
        )
    )

    @Tst("TST-UI-117.6", "TST-UI-117.11", "TST-UI-118.4", "TST-UI-466.2", "TST-UI-470.2", "TST-UI-2815")
    @Test
    fun testKnownLocationsScreen_rendersCardsAndFabTriggersOpenCreateDialog() {
        val state = KnownLocationsUiState(
            locations = sampleItems,
            filteredLocations = sampleItems,
            isMetric = true,
            filterCriteria = KnownLocationsFilterCriteria(query = "", minStarts = 5)
        )
        val vm = mockk<KnownLocationsViewModel>(relaxed = true).apply {
            every { uiState } returns MutableStateFlow(state)
        }

        composeTestRule.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                ATrainingTrackerTheme {
                    KnownLocationsScreen(viewModel = vm)
                }
            }
        }

        composeTestRule.onNodeWithText("Marienplatz").assertIsDisplayed()
        composeTestRule.onNodeWithTag("known_locations_add_fab").assertIsDisplayed().performClick()
        verify(exactly = 1) { vm.openCreateDialog() }
    }

    @Test
    fun testSportStartsCount_aggregationAndInvariants() {
        val empty = SportStartsCount()
        assertEquals(0, empty.total)

        val count = SportStartsCount(bike = 5, run = 3, other = 2)
        assertEquals(10, count.total)
        assertEquals(11, count.copy(bike = count.bike + 1).total)
    }

    @Test
    fun testCardDataBinding_allFieldsAccuratelyFormatted() {
        val item = sampleItems[0]
        assertEquals("Marienplatz", item.name)
        assertEquals("520 m", KnownLocationsUnitConversions.formatAltitude(item.altitude, isMetric = true))
        assertEquals("1706 ft", KnownLocationsUnitConversions.formatAltitude(item.altitude, isMetric = false))
        assertEquals("48.13715", String.format(Locale.US, "%.5f", item.latLng.latitude))
        assertEquals("11.57612", String.format(Locale.US, "%.5f", item.latLng.longitude))
    }

    @Test
    fun testKnownLocationsUiState_filterCountAndChipDismissalSemantics() {
        val defaultState = KnownLocationsUiState()
        assertTrue(defaultState.isFilterActive)
        assertEquals(1, defaultState.activeFilterCount)

        val clearedState = defaultState.copy(filterCriteria = KnownLocationsFilterCriteria(query = "", minStarts = null))
        assertFalse(clearedState.isFilterActive)
        assertEquals(0, clearedState.activeFilterCount)

        val combinedState = defaultState.copy(filterCriteria = KnownLocationsFilterCriteria(query = "Marienplatz", minStarts = 10))
        assertEquals(2, combinedState.activeFilterCount)
    }

    @Test
    fun testCanonicalMaterialHeartPath_matchesMaterialFavoriteGeometry() {
        assertEquals(
            "M12,21.35l-1.45,-1.32C5.4,15.36 2,12.28 2,8.5 2,5.42 4.42,3 7.5,3c1.74,0 3.41,0.81 4.5,2.09C13.09,3.81 14.76,3 16.5,3 19.58,3 22,5.42 22,8.5c0,3.78 -3.4,6.86 -8.55,11.54L12,21.35z",
            CANONICAL_MATERIAL_HEART_PATH_DATA
        )
    }

    @Test
    fun testAllKnownLocationAndFilterStringKeysExistAcrossAll9Locales() {
        val requiredKeys = listOf(
            "drawer_start_locations",
            "known_locations_title",
            "known_locations_tab_list",
            "known_locations_tab_map",
            "known_locations_search_hint",
            "known_locations_empty_title",
            "known_locations_empty_desc",
            "known_location_unnamed_format",
            "known_locations_starts_count",
            "source_internet_dem",
            "source_manual_user",
            "source_auto_learned",
            "source_gps_fallback",
            "source_legacy_raw",
            "known_location_edit_title",
            "known_location_fetch_dem",
            "delete",
            "really_delete_format",
            "filter_known_locations_title",
            "filter_search_known_locations_hint",
            "filter_section_starts",
            "filter_min_starts_chip_format",
            "filter_no_matching_locations",
            "known_locations_home_base_desc",
            "known_locations_add_location",
            "known_locations_new_location"
        )

        for (locale in LocalizationTestCache.LOCALES) {
            val stringMap = LocalizationTestCache.getStrings(locale)
            for (key in requiredKeys) {
                assertTrue("Key '$key' must exist in $locale/strings.xml", stringMap.containsKey(key))
                assertFalse("Value for '$key' in $locale/strings.xml must not be blank", stringMap[key].isNullOrBlank())
            }
            val deleteFormat = stringMap["really_delete_format"] ?: ""
            assertTrue("really_delete_format in $locale must contain %1\$s or %s",
                deleteFormat.contains("%1\$s") || deleteFormat.contains("%s"))
        }

        val deMap = LocalizationTestCache.getStrings("values-de")
        assertEquals("Lieblingsorte", deMap["drawer_start_locations"])
        assertEquals("Lieblingsorte", deMap["known_locations_title"])

        val enMap = LocalizationTestCache.getStrings("values")
        assertEquals("Favorite Locations", enMap["drawer_start_locations"])
        assertEquals("Favorite Locations", enMap["known_locations_title"])
    }

    @Tst("TST-STB-058.2")
    @Test
    fun testLoadingState_showsSpinnerInsteadOfEmptyFlash_andNewErrorKeysInAll9Locales() {
        val loadingState = KnownLocationsUiState(
            locations = emptyList(),
            filteredLocations = emptyList(),
            isLoading = true
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                KnownLocationsListContent(
                    uiState = loadingState,
                    onEdit = {},
                    onShowOnMap = {},
                    onDelete = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("known_locations_loading_indicator").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(com.atrainingtracker.R.string.known_locations_empty_title))
            .assertDoesNotExist()

        for (locale in LocalizationTestCache.LOCALES) {
            val filterStrings = LocalizationTestCache.getStrings(locale, "strings_filters.xml")
            assertFalse(
                "known_location_invalid_altitude_error must be non-blank in $locale",
                filterStrings["known_location_invalid_altitude_error"].isNullOrBlank()
            )
            assertFalse(
                "known_location_coordinates_required_error must be non-blank in $locale",
                filterStrings["known_location_coordinates_required_error"].isNullOrBlank()
            )
        }
    }
}
