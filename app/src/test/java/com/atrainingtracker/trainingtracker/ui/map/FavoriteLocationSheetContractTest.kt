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

package com.atrainingtracker.trainingtracker.ui.map

import android.app.Application
import android.content.Context
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.down
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.moveBy
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.up
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.components.core.BottomSheetDesign
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Robolectric Compose UI contract tests verifying that the favorite location
 * (Lieblingsort) bottom sheet on [MapScreenWithTrackContent] locks to `PeekHeightKnownLocation`,
 * rejects full-screen `SheetValue.Expanded` transitions, omits the drag handle, and renders
 * [KnownLocationOnMapSheet] with 16.dp top padding and edit dispatch
 * (REQ-UI-238, TST-UI-197, ATT-2042; REQ-UI-2824.2).
 */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class FavoriteLocationSheetContractTest {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun tearDown() {
        unmockkAll()
    }

    private fun sampleLocation(id: Long = 42L) = KnownLocationItem(
        id = id,
        name = "Favorite Trailhead",
        latLng = LatLng(48.1371, 11.5754),
        altitude = 520.0,
        radius = 50,
        hitCount = 7,
        isLocked = false,
        source = ElevationSource.AUTO_LEARNED
    )

    @Test
    @Tst("TST-UI-2824.2")
    fun testKnownLocationOnMapSheet_omitsDragHandleUsesTopPaddingAndDispatchesEdit() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val editCd = context.getString(R.string.Edit)
        var editClicked = false

        composeRule.setContent {
            ATrainingTrackerTheme {
                KnownLocationOnMapSheet(
                    location = sampleLocation(),
                    isMetric = true,
                    onEdit = { editClicked = true }
                )
            }
        }
        composeRule.waitForIdle()

        val titleNode = composeRule.onNodeWithText("Favorite Trailhead").assertIsDisplayed()
        val titleTop = titleNode.getBoundsInRoot().top
        assertTrue(
            "KnownLocationOnMapSheet title ($titleTop) must start at ~16.dp top padding without drag handle",
            titleTop in 15.dp..19.dp
        )
        composeRule.onNodeWithText("520 m").assertIsDisplayed()

        composeRule.onNodeWithContentDescription(editCd).assertIsDisplayed().performClick()
        assertTrue("Edit button must invoke onEdit", editClicked)
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testMapScreenWithTrack_locksLocationSheetToPeekHeightAndRejectsExpanded() {
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getUnit() } returns MyUnits.METRIC

        val loc = sampleLocation(id = 42L)
        val vm = mockk<MapFragmentWithTrackViewModel>(relaxed = true)
        every { vm.uiState } returns MutableStateFlow(
            MapFragmentUIState(knownLocations = listOf(loc), bSportType = BSportType.BIKE)
        )
        every { vm.currentLocation } returns MutableStateFlow(null)
        every { vm.liveSegments } returns MutableStateFlow(emptyList())
        every { vm.allRoutes } returns MutableStateFlow(emptyList())
        every { vm.allClusters } returns MutableStateFlow(emptyList())
        every { vm.enabledLayers } returns MutableStateFlow(setOf(GeneralMapLayer.KNOWN_LOCATIONS))

        var observedSelection: MapPeekSelection? = null
        var observedSheetValue: SheetValue? = null

        composeRule.setContent {
            ATrainingTrackerTheme {
                MapScreenWithTrackContent(
                    viewModel = vm,
                    targetLocationId = 42L,
                    onStateObserved = { sel, sheetVal, _ ->
                        observedSelection = sel
                        observedSheetValue = sheetVal
                    }
                )
            }
        }
        composeRule.waitForIdle()

        assertEquals(MapPeekSelection.Location(42L), observedSelection)
        assertEquals(SheetValue.PartiallyExpanded, observedSheetValue)
        assertEquals(108.dp, BottomSheetDesign.PeekHeightKnownLocation)
        val sheetTitle = composeRule.onNodeWithText("Favorite Trailhead").assertIsDisplayed()
        val sheetTop = sheetTitle.getBoundsInRoot().top
        // Sheet sits at viewportHeight (915dp) - PeekHeightKnownLocation (108dp) + 16dp padding
        val expectedMinTop = 915.dp - BottomSheetDesign.PeekHeightKnownLocation - 2.dp
        assertTrue(
            "Location sheet ($sheetTop) must be locked near PeekHeightKnownLocation (${BottomSheetDesign.PeekHeightKnownLocation})",
            sheetTop >= expectedMinTop
        )

        // Swiping upward on the production sheet must NOT expand it beyond PartiallyExpanded
        sheetTitle.performTouchInput {
            down(center)
            moveBy(Offset(0f, -400f))
            up()
        }
        composeRule.waitForIdle()
        assertEquals(
            "Production confirmValueChange lock must keep sheet at PartiallyExpanded",
            SheetValue.PartiallyExpanded,
            observedSheetValue
        )
        val postSwipeTop = composeRule.onNodeWithText("Favorite Trailhead").getBoundsInRoot().top
        assertTrue(
            "Post-swipe sheet top ($postSwipeTop) must remain locked near peek height (>= $expectedMinTop)",
            postSwipeTop >= expectedMinTop
        )
    }
}
