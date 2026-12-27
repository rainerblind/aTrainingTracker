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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.knownlocations.EditKnownLocationDialog
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Robolectric Compose UI & unit tests for [MapScreenWithTrackContent],
 * [MapScreenNavigationButton], [MapScreenLayersMenuButton], [MapInitialLocationResolver],
 * cross-surface centered heart markers ([createCenteredHeartGlyphBitmap]), and
 * [MapPeekSelection.Climb] bottom-sheet hydration
 * (REQ-MAP-059.2–.4, REQ-MAP-065, REQ-MAP-066.4; REQ-UI-2824.2).
 */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class MapScreenWithTrackTest {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun tearDown() {
        unmockkAll()
    }

    private fun mockViewModel(
        uiState: MapFragmentUIState = MapFragmentUIState(),
        enabledLayers: Set<GeneralMapLayer> = GeneralMapLayer.DEFAULT_ENABLED
    ): MapFragmentWithTrackViewModel {
        val vm = mockk<MapFragmentWithTrackViewModel>(relaxed = true)
        every { vm.uiState } returns MutableStateFlow(uiState)
        every { vm.currentLocation } returns MutableStateFlow(null)
        every { vm.liveSegments } returns MutableStateFlow(emptyList())
        every { vm.allRoutes } returns MutableStateFlow(emptyList())
        every { vm.allClusters } returns MutableStateFlow(emptyList())
        every { vm.enabledLayers } returns MutableStateFlow(enabledLayers)
        return vm
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testMapScreenWithTrack_wiresMenuBackAndLayersActions() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vm = mockViewModel()
        var menuClicks = 0
        var backClicks = 0
        var offlineClicks = 0
        var showMenuMode by mutableStateOf(true)

        composeRule.setContent {
            ATrainingTrackerTheme {
                MapScreenWithTrackContent(
                    viewModel = vm,
                    onMenuClick = if (showMenuMode) { { menuClicks++ } } else null,
                    onNavigateBack = { backClicks++ },
                    onOpenOfflineMaps = { offlineClicks++ }
                )
            }
        }
        composeRule.waitForIdle()

        // Menu mode takes precedence when onMenuClick is provided
        composeRule.onNodeWithTag("map_navigation_button").assertIsDisplayed().performClick()
        assertEquals(1, menuClicks)
        assertEquals(0, backClicks)

        // Open layers menu -> toggle CLUSTERS -> trigger Offline Maps shortcut
        composeRule.onNodeWithContentDescription(context.getString(R.string.map_layers))
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(context.getString(R.string.map_layer_clusters)).performClick()
        verify { vm.toggleLayer(GeneralMapLayer.CLUSTERS) }

        composeRule.onNodeWithTag("map_layers_offline_maps_shortcut").performClick()
        assertEquals(1, offlineClicks)

        // Back mode when onMenuClick is null
        composeRule.runOnUiThread { showMenuMode = false }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(context.getString(R.string.back)).performClick()
        assertEquals(1, backClicks)
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testInitialLocationResolverAndCenteredHeartGlyphBitmapParity() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(14f, MapInitialLocationResolver.DEFAULT_INITIAL_ZOOM, 1e-4f)

        val validBounds = resolveKnownLocationInitialBounds(LatLng(48.1371, 11.5754))
        assertNotNull(validBounds)
        assertTrue(requireNotNull(validBounds).contains(LatLng(48.1371, 11.5754)))
        assertNull("Null-Island (0.0, 0.0) must be rejected", resolveKnownLocationInitialBounds(LatLng(0.0, 0.0)))

        val heartColor = Color(0xFFD32F2F)
        val bmp = createCenteredHeartGlyphBitmap(
            context = context,
            heartColor = heartColor,
            outlineColor = Color.White,
            alpha = 0.8f,
            sizeDp = 16
        )
        assertEquals(bmp.width, bmp.height)
        assertTrue(bmp.width > 0)
        // Center pixel of symmetric heart glyph must contain non-zero alpha red-dominant pixels
        val centerPx = bmp.getPixel(bmp.width / 2, bmp.height / 2)
        val centerAlpha = android.graphics.Color.alpha(centerPx)
        assertTrue("Center of heart glyph bitmap must be painted (alpha=$centerAlpha)", centerAlpha > 0)
        assertTrue(
            "Heart fill must preserve red tint from heartColor ($centerPx)",
            android.graphics.Color.red(centerPx) > android.graphics.Color.blue(centerPx)
        )
        // Opaque white halo outline pixels must surround the heart glyph
        var hasWhiteOutline = false
        for (x in 0 until bmp.width) {
            for (y in 0 until bmp.height) {
                if (bmp.getPixel(x, y) == Color.White.toArgb()) {
                    hasWhiteOutline = true
                    break
                }
            }
            if (hasWhiteOutline) break
        }
        assertTrue("Centered heart glyph must include opaque white outline halo pixels", hasWhiteOutline)
        bmp.recycle()

        // EditKnownLocationDialog composes cleanly in Robolectric with showMap = false
        val loc = KnownLocationItem(
            id = 5L,
            name = "Summit Base",
            latLng = LatLng(48.1371, 11.5754),
            altitude = 530.0,
            radius = 75,
            hitCount = 3,
            isLocked = false,
            source = ElevationSource.MANUAL_USER
        )
        composeRule.setContent {
            ATrainingTrackerTheme {
                EditKnownLocationDialog(
                    location = loc,
                    isMetric = true,
                    showMap = false,
                    onConfirm = { _, _, _, _, _ -> },
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Summit Base").assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-2824.2", "TST-MAP-066")
    fun testMapScreenWithTrack_climbsLayerAndClimbDetailSheetIntegration() {
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getUnit() } returns MyUnits.METRIC

        val overviewPoints = listOf(
            PathPoint(0.0, LatLng(47.620, 11.340), 620.0),
            PathPoint(2400.0, LatLng(47.630, 11.350), 940.0)
        )
        val climb = Climb(
            id = 707L,
            name = "Wallberg Climb",
            startLat = 47.620,
            startLng = 11.340,
            endLat = 47.630,
            endLng = 11.350,
            distanceMeters = 2400.0,
            elevationGainMeters = 320.0,
            avgGradePercent = 13.3,
            maxGradePercent = 18.0,
            category = ClimbCategory.CAT_1,
            pathPoints = overviewPoints
        )
        val vm = mockViewModel(
            uiState = MapFragmentUIState(climbs = listOf(climb), bSportType = BSportType.BIKE),
            enabledLayers = setOf(GeneralMapLayer.CLIMBS)
        )
        coEvery { vm.loadFullClimb(707L) } returns climb

        composeRule.setContent {
            ATrainingTrackerTheme {
                MapScreenWithTrackContent(
                    viewModel = vm,
                    initialPeekSelection = MapPeekSelection.Climb(707L)
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Wallberg Climb").assertIsDisplayed()
    }
}
