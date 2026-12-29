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

package com.atrainingtracker.trainingtracker.ui.sportingjourney

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Behavioral Robolectric Compose UI verification suite for `ATT-10473`:
 * Logarithmic Home-Turf Polar Radar, Heimrevier-Spektrum zone filtering, thumb-friendly stepper,
 * magnetic-snap tap + LazyColumn vertical scroll safety, and Lieblingsstrecke cluster navigation
 * (`REQ-SPT-007.5`, `TST-SPT-009`, `Rule 8.5`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h1120dp-xxhdpi")
class SportingJourneyPolarRadarUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val screenshotDir = "docs/engineering/test_evidence/tickets/ATT-10473/screenshots"

    private fun richPolarFootprint(isHomeAnchor: Boolean = true): SportingGeographicFootprint =
        SportingGeographicFootprint(
            topLocations = listOf(
                SportingLocationSpotlight("Home Munich", 2_480, isHome = true),
                SportingLocationSpotlight("Tegernsee Pier", 148, isHome = false)
            ),
            favoriteRoute = SportingRouteSpotlight(
                clusterId = 9L,
                name = "#bike2work direkt",
                visitCount = 629,
                distanceKm = 9.6,
                latestWorkoutId = 401L
            ),
            clusters = listOf(
                SportingFootprintCluster(
                    id = 1,
                    workoutCount = 3,
                    distanceKm = 9_420.0,
                    bearingDeg = 264.0,
                    zone = FootprintDistanceZone.WORLDWIDE,
                    label = "Marin Headlands Loop",
                    latestWorkoutId = 901L
                ),
                SportingFootprintCluster(
                    id = 2,
                    workoutCount = 24,
                    distanceKm = 285.0,
                    bearingDeg = 195.0,
                    zone = FootprintDistanceZone.TRAVEL,
                    label = "Sella Ronda Epic",
                    latestWorkoutId = 902L
                ),
                SportingFootprintCluster(
                    id = 3,
                    workoutCount = 148,
                    distanceKm = 48.0,
                    bearingDeg = 165.0,
                    zone = FootprintDistanceZone.REGION,
                    label = "Tegernsee Loop",
                    latestWorkoutId = 903L
                ),
                SportingFootprintCluster(
                    id = 4,
                    workoutCount = 2_480,
                    distanceKm = 2.4,
                    bearingDeg = 42.0,
                    zone = FootprintDistanceZone.HOME_TURF,
                    label = "#bike2work direkt",
                    latestWorkoutId = 904L
                )
            ),
            maxRadiusKm = 9_420.0,
            isHomeAnchor = isHomeAnchor,
            anchorLabel = if (isHomeAnchor) "Home Munich" else null
        )

    @Tst("TST-SPT-009")
    @Test
    fun testPolarRadar_stepperZoneChipMagneticTapAndReadoutWorkoutClick() {
        val clickedWorkouts = mutableListOf<Long>()
        val clickedClusters = mutableListOf<Long>()

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                GeographicFootprintCard(
                    footprint = richPolarFootprint(),
                    isImperial = false,
                    onWorkoutClick = { clickedWorkouts.add(it) },
                    onClusterClick = { clickedClusters.add(it) },
                    modifier = Modifier.padding(16.dp)
                )
            }
        }

        // Default zero-touch readout displays farthest destination + explore hint
        composeRule.onNodeWithTag("sporting_journey_footprint_canvas").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_radar_readout")
            .assertTextContains("Marin Headlands Loop", substring = true)

        // Stepper Next selects farthest cluster; tapping readout opens its latestWorkoutId (901L)
        composeRule.onNodeWithTag("sporting_journey_radar_next").performClick()
        composeRule.onNodeWithTag("sporting_journey_radar_readout")
            .assertTextContains("Marin Headlands Loop", substring = true)
        composeRule.onNodeWithTag("sporting_journey_radar_readout").performClick()
        assertEquals(listOf(901L), clickedWorkouts)

        // Stepper Next moves to Travel cluster (902L), Prev moves back to 901L
        composeRule.onNodeWithTag("sporting_journey_radar_next").performClick()
        composeRule.onNodeWithTag("sporting_journey_radar_readout")
            .assertTextContains("Sella Ronda Epic", substring = true)
        composeRule.onNodeWithTag("sporting_journey_radar_prev").performClick()
        composeRule.onNodeWithTag("sporting_journey_radar_readout")
            .assertTextContains("Marin Headlands Loop", substring = true)

        // Zone chip filters & focuses that zone; tapping readout opens latestWorkoutId (902L)
        composeRule.onNodeWithTag("sporting_journey_zone_chip_travel").performClick()
        composeRule.onNodeWithTag("sporting_journey_radar_readout")
            .assertTextContains("Sella Ronda Epic", substring = true)
        composeRule.onNodeWithTag("sporting_journey_radar_readout").performClick()
        assertEquals(listOf(901L, 902L), clickedWorkouts)

        // Tapping same zone chip again clears filter cleanly
        composeRule.onNodeWithTag("sporting_journey_zone_chip_travel").performClick()
        composeRule.onNodeWithTag("sporting_journey_radar_readout")
            .assertTextContains("Tap radar or arrows to explore", substring = true)

        // Magnetic-snap tap near center snaps to local Home Turf cluster (904L)
        composeRule.onNodeWithTag("sporting_journey_footprint_canvas").performTouchInput {
            click(Offset(center.x + 8f, center.y - 8f))
        }
        composeRule.onNodeWithTag("sporting_journey_radar_readout")
            .assertTextContains("#bike2work direkt", substring = true)
        composeRule.onNodeWithTag("sporting_journey_radar_readout").performClick()
        assertEquals(listOf(901L, 902L, 904L), clickedWorkouts)
        assertTrue(clickedClusters.isEmpty())
    }

    @Tst("TST-SPT-009")
    @Test
    fun testFavoriteRouteRow_dispatchesClusterNavigationInsteadOfWorkoutAndHidesEmptyOuterZones() {
        val clickedWorkouts = mutableListOf<Long>()
        val clickedClusters = mutableListOf<Long>()

        val localAndRegionOnly = richPolarFootprint().copy(
            clusters = richPolarFootprint().clusters.filter {
                it.zone == FootprintDistanceZone.HOME_TURF || it.zone == FootprintDistanceZone.REGION
            },
            maxRadiusKm = 48.0
        )

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                GeographicFootprintCard(
                    footprint = localAndRegionOnly,
                    isImperial = false,
                    onWorkoutClick = { clickedWorkouts.add(it) },
                    onClusterClick = { clickedClusters.add(it) },
                    modifier = Modifier.padding(16.dp)
                )
            }
        }

        // Empty outer zones (TRAVEL, WORLDWIDE) are hidden
        composeRule.onNodeWithTag("sporting_journey_zone_chip_home_turf").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_zone_chip_region").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_zone_chip_travel").assertDoesNotExist()
        composeRule.onNodeWithTag("sporting_journey_zone_chip_worldwide").assertDoesNotExist()

        // Tapping Lieblingsstrecke navigates to clusterId (9L), never latestWorkoutId (401L)
        composeRule.onNodeWithTag("sporting_journey_favorite_route_row").performClick()
        assertEquals(listOf(9L), clickedClusters)
        assertTrue("FavoriteRouteRow must not trigger single-workout navigation", clickedWorkouts.isEmpty())
    }

    @Tst("TST-SPT-009")
    @Test
    fun testPolarRadar_verticalSwipeScrollsLazyColumnWithoutTrapping() {
        val data = SportingJourneyData(
            heroTotals = SportingHeroTotals(totalDistanceKm = 1_200.0, totalWorkouts = 40, totalActiveHours = 50.0),
            hiddenGems = SportingHiddenGems(ritualPercentage = 60, ritualWorkoutsCount = 24, explorerWorkoutsCount = 16),
            personalInsights = SportingPersonalInsights(geographicFootprint = richPolarFootprint()),
            isLoading = false
        )

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                SportingJourneyScreenContent(
                    uiState = data,
                    effectiveTier = SupporterTier.GOLD,
                    onNavigateBack = {},
                    onShareClick = {},
                    onSelectHorizon = {},
                    onSelectSport = {},
                    onWorkoutClick = {},
                    onClusterClick = {},
                    isImperial = false
                )
            }
        }

        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("hometurf")
        composeRule.onNodeWithTag("sporting_journey_footprint_canvas").assertIsDisplayed()

        // Vertical swipe starting directly on the radar canvas must scroll the parent LazyColumn
        repeat(3) {
            composeRule.onNodeWithTag("sporting_journey_footprint_canvas").performTouchInput {
                swipeUp(startY = bottom * 0.85f, endY = top * 0.15f)
            }
        }
        composeRule.onNodeWithTag("sporting_journey_favorite_route_row").assertIsDisplayed()
    }

    @Tst("TST-SPT-009")
    @Test
    fun testPolarRadar_zeroValidGpsOmitsCanvasAndEmptyFootprintOmitsCard() {
        val locationsOnly = SportingGeographicFootprint(
            topLocations = listOf(SportingLocationSpotlight("Home Munich", 10, isHome = true)),
            clusters = emptyList()
        )
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                GeographicFootprintCard(
                    footprint = locationsOnly,
                    isImperial = false,
                    onWorkoutClick = {},
                    onClusterClick = {}
                )
            }
        }
        composeRule.onNodeWithTag("sporting_journey_hometurf_card").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_footprint_canvas").assertDoesNotExist()
        composeRule.onNodeWithTag("sporting_journey_radar_spectrum_bar").assertDoesNotExist()
    }

    @Tst("TST-SPT-009")
    @Test
    fun testPolarRadar_captureLightDarkAmoledNoHomeAndStressLocalesDePl130Pct() {
        // 1. Light EN with selected Worldwide cluster + radial tether
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                GeographicFootprintCard(
                    footprint = richPolarFootprint(isHomeAnchor = true),
                    isImperial = false,
                    onWorkoutClick = {},
                    onClusterClick = {},
                    modifier = Modifier.padding(16.dp)
                )
            }
        }
        composeRule.onNodeWithTag("sporting_journey_radar_next").performClick()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/01_polar_radar_en_light_360dp.png"
        )
    }

    @Tst("TST-SPT-009")
    @Test
    fun testPolarRadar_captureDarkThemeZoneHighlighted() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                GeographicFootprintCard(
                    footprint = richPolarFootprint(isHomeAnchor = true),
                    isImperial = false,
                    onWorkoutClick = {},
                    onClusterClick = {},
                    modifier = Modifier.padding(16.dp)
                )
            }
        }
        composeRule.onNodeWithTag("sporting_journey_zone_chip_travel").performClick()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/02_polar_radar_en_dark_360dp.png"
        )
    }

    @Tst("TST-SPT-009")
    @Test
    fun testPolarRadar_captureAmoledImperialNoHomeFallback() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                GeographicFootprintCard(
                    footprint = richPolarFootprint(isHomeAnchor = false),
                    isImperial = true,
                    onWorkoutClick = {},
                    onClusterClick = {},
                    modifier = Modifier.padding(16.dp)
                )
            }
        }
        composeRule.onNodeWithText("Center").assertIsDisplayed()
        composeRule.onNodeWithText("<6 mi").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_radar_readout")
            .assertTextContains("5,853 mi W", substring = true)
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/03_polar_radar_en_amoled_imperial_nohome_360dp.png"
        )
    }

    @Tst("TST-SPT-009")
    @Test
    fun testPolarRadar_stressLocalesDeAndPlAt130PercentZeroClipping() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val originalLocale = Locale.getDefault()
        try {
            StressLocaleComposeTestHelper.runAcrossStressLocales(
                composeRule = composeRule,
                baseContext = baseContext,
                locales = listOf("de", "pl"),
                content = { localeTag, _ ->
                    Locale.setDefault(Locale.forLanguageTag(localeTag))
                    val localizedCtx = StressLocaleComposeTestHelper.createLocalizedContext(baseContext, localeTag)
                    val baseDensity = LocalDensity.current
                    key(localeTag) {
                        CompositionLocalProvider(
                            LocalContext provides localizedCtx,
                            LocalConfiguration provides localizedCtx.resources.configuration,
                            LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)
                        ) {
                            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                                Box(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                                    GeographicFootprintCard(
                                        footprint = richPolarFootprint(isHomeAnchor = true),
                                        isImperial = false,
                                        onWorkoutClick = {},
                                        onClusterClick = {}
                                    )
                                }
                            }
                        }
                    }
                },
                verify = { localeTag, _ ->
                    composeRule.onNodeWithTag("sporting_journey_footprint_canvas").assertIsDisplayed()
                    composeRule.onNodeWithTag("sporting_journey_favorite_route_row").assertIsDisplayed()
                    composeRule.onNodeWithText("9,6 km").assertIsDisplayed()
                    composeRule.onNodeWithTag("sporting_journey_radar_next").performClick()
                    val file = if (localeTag == "de") {
                        "$screenshotDir/04_polar_radar_de_130pct_360dp.png"
                    } else {
                        "$screenshotDir/05_polar_radar_pl_130pct_360dp.png"
                    }
                    GoldenScreenshotOutput.saveBitmapPng(
                        composeRule.onRoot().captureToImage().asAndroidBitmap(),
                        file
                    )
                }
            )
        } finally {
            Locale.setDefault(originalLocale)
        }
    }
}
