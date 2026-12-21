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
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Behavioral Robolectric Compose UI verification suite for `ATT-10634`:
 * Polar Radar grouping by *Lieblingsstrecken* (`RouteClusters`, solid bubbles + `Route` readout)
 * vs. separate unlinked workout bubbles (hollow ring bubbles + `Unlinked` readout),
 * 2-column interactive Source Legend/Filter chips compositing with Distance Zone chips,
 * Light/Dark/AMOLED parity, and `de`/`pl` `130%` `360.dp` wrapping safety
 * (`REQ-SPT-007.5`, `TST-SPT-009`, `Rule 8.5`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h1180dp-xxhdpi")
class PolarRadarRouteClusterGroupingUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val screenshotDir = "docs/engineering/test_evidence/tickets/ATT-10634/screenshots"

    private fun mixedRoutesAndUnlinkedFootprint(): SportingGeographicFootprint = SportingGeographicFootprint(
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
            // Unlinked bubbles (hollow rings)
            SportingFootprintCluster(
                id = 1,
                workoutCount = 1,
                distanceKm = 9_420.0,
                bearingDeg = 264.0,
                zone = FootprintDistanceZone.WORLDWIDE,
                label = "Marin Headlands Solo",
                latestWorkoutId = 901L,
                workoutIds = listOf(901L),
                routeClusterId = null
            ),
            SportingFootprintCluster(
                id = 2,
                workoutCount = 3,
                distanceKm = 285.0,
                bearingDeg = 195.0,
                zone = FootprintDistanceZone.TRAVEL,
                label = "Sella Ronda Epic",
                latestWorkoutId = 902L,
                workoutIds = listOf(902L, 912L, 922L),
                routeClusterId = null
            ),
            SportingFootprintCluster(
                id = 5,
                workoutCount = 14,
                distanceKm = 6.2,
                bearingDeg = 305.0,
                zone = FootprintDistanceZone.HOME_TURF,
                label = "Westpark Gravel Explore",
                latestWorkoutId = 905L,
                workoutIds = (905L..918L).toList(),
                routeClusterId = null
            ),
            // Lieblingsstrecken bubbles (solid circles)
            SportingFootprintCluster(
                id = 3,
                workoutCount = 148,
                distanceKm = 48.0,
                bearingDeg = 165.0,
                zone = FootprintDistanceZone.REGION,
                label = "Tegernsee Loop",
                latestWorkoutId = 903L,
                workoutIds = listOf(903L, 913L),
                routeClusterId = 12L
            ),
            SportingFootprintCluster(
                id = 6,
                workoutCount = 24,
                distanceKm = 22.0,
                bearingDeg = 80.0,
                zone = FootprintDistanceZone.REGION,
                label = "Isar Valley Classic",
                latestWorkoutId = 906L,
                workoutIds = listOf(906L, 916L),
                routeClusterId = 15L
            ),
            SportingFootprintCluster(
                id = 4,
                workoutCount = 629,
                distanceKm = 2.4,
                bearingDeg = 42.0,
                zone = FootprintDistanceZone.HOME_TURF,
                label = "#bike2work direkt",
                latestWorkoutId = 904L,
                workoutIds = listOf(904L, 914L),
                routeClusterId = 9L
            )
        ),
        maxRadiusKm = 9_420.0,
        isHomeAnchor = true,
        anchorLabel = "Home Munich"
    )

    @Tst("TST-SPT-009")
    @Test
    fun testPolarRadar_sourceFilterChipsDistinguishRoutesAndUnlinkedAndComposeWithZones() {
        val singleClicks = mutableListOf<Long>()
        val multiClicks = mutableListOf<Pair<List<Long>, String?>>()

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                GeographicFootprintCard(
                    footprint = mixedRoutesAndUnlinkedFootprint(),
                    isImperial = false,
                    onWorkoutClick = { singleClicks.add(it) },
                    onFootprintWorkoutsClick = { ids, label -> multiClicks.add(ids to label) },
                    modifier = Modifier.padding(16.dp)
                )
            }
        }

        // Source legend/filter chips show accurate route vs. unlinked counts
        composeRule.onNodeWithTag("sporting_journey_source_chip_routes")
            .assertIsDisplayed()
            .assertIsEnabled()
            .assertTextContains("Favorite Routes", substring = true)
            .assertTextContains("3 routes", substring = true)
            .assertTextContains("801×", substring = true)
        composeRule.onNodeWithTag("sporting_journey_source_chip_unlinked")
            .assertIsDisplayed()
            .assertIsEnabled()
            .assertTextContains("Unlinked", substring = true)
            .assertTextContains("3 areas", substring = true)
            .assertTextContains("18×", substring = true)

        // Tap Favorite Routes -> focuses farthest Lieblingsstrecke ("Tegernsee Loop") with "Route ·" meta
        composeRule.onNodeWithTag("sporting_journey_source_chip_routes").performClick()
        composeRule.onNodeWithTag("sporting_journey_radar_readout")
            .assertTextContains("Tegernsee Loop", substring = true)
            .assertTextContains("Route ·", substring = true)
        // Worldwide & Travel have 0 routes -> zone chips are disabled under Favorite Routes
        composeRule.onNodeWithTag("sporting_journey_zone_chip_worldwide").assertIsNotEnabled()
        composeRule.onNodeWithTag("sporting_journey_zone_chip_travel").assertIsNotEnabled()
        composeRule.onNodeWithTag("sporting_journey_zone_chip_region").assertIsEnabled()

        // Stepper cycles strictly through the 3 Lieblingsstrecken (Tegernsee -> Isar Valley -> #bike2work -> Tegernsee)
        composeRule.onNodeWithTag("sporting_journey_radar_next").performClick()
        composeRule.onNodeWithTag("sporting_journey_radar_readout")
            .assertTextContains("Isar Valley Classic", substring = true)
        composeRule.onNodeWithTag("sporting_journey_radar_next").performClick()
        composeRule.onNodeWithTag("sporting_journey_radar_readout")
            .assertTextContains("#bike2work direkt", substring = true)
        composeRule.onNodeWithTag("sporting_journey_radar_next").performClick()
        composeRule.onNodeWithTag("sporting_journey_radar_readout")
            .assertTextContains("Tegernsee Loop", substring = true)

        // Tap Unlinked -> selects farthest unlinked bubble (1x Marin Headlands Solo) with "Unlinked ·" meta
        composeRule.onNodeWithTag("sporting_journey_source_chip_unlinked").performClick()
        composeRule.onNodeWithTag("sporting_journey_radar_readout")
            .assertTextContains("Marin Headlands Solo", substring = true)
            .assertTextContains("Unlinked ·", substring = true)
        composeRule.onNodeWithContentDescription("Open workout").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_radar_readout").performClick()
        assertEquals(listOf(901L), singleClicks)

        // Compose Unlinked + Travel zone -> narrows to Sella Ronda Epic (3x), opens filtered list
        composeRule.onNodeWithTag("sporting_journey_zone_chip_travel").performClick()
        composeRule.onNodeWithTag("sporting_journey_radar_readout")
            .assertTextContains("Sella Ronda Epic", substring = true)
            .assertTextContains("Unlinked ·", substring = true)
        composeRule.onNodeWithTag("sporting_journey_radar_readout").performClick()
        assertEquals(listOf(listOf(902L, 912L, 922L) to "Sella Ronda Epic"), multiClicks)

        // Switching to Favorite Routes while Travel (0 routes) is active clears incompatible zone cleanly
        composeRule.onNodeWithTag("sporting_journey_source_chip_routes").performClick()
        composeRule.onNodeWithTag("sporting_journey_radar_readout")
            .assertTextContains("Tegernsee Loop", substring = true)

        // Tapping Favorite Routes again clears filter back to All
        composeRule.onNodeWithTag("sporting_journey_source_chip_routes").performClick()
        composeRule.onNodeWithTag("sporting_journey_radar_readout")
            .assertTextContains("Tap radar or arrows to explore", substring = true)
    }

    @Tst("TST-SPT-009")
    @Test
    fun testPolarRadar_singleSourceDisablesEmptyChipAndUnnamedUnlinkedUsesUnlinkedFallback() {
        val multiClicks = mutableListOf<Pair<List<Long>, String?>>()
        val unlinkedOnly = SportingGeographicFootprint(
            clusters = listOf(
                SportingFootprintCluster(
                    id = 1,
                    workoutCount = 2,
                    distanceKm = 18.0,
                    bearingDeg = 120.0,
                    zone = FootprintDistanceZone.REGION,
                    label = "",
                    latestWorkoutId = 701L,
                    workoutIds = listOf(701L, 702L),
                    routeClusterId = null
                )
            ),
            maxRadiusKm = 18.0,
            isHomeAnchor = true,
            anchorLabel = "Home Munich"
        )

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                GeographicFootprintCard(
                    footprint = unlinkedOnly,
                    isImperial = false,
                    onWorkoutClick = {},
                    onFootprintWorkoutsClick = { ids, label -> multiClicks.add(ids to label) },
                    modifier = Modifier.padding(16.dp)
                )
            }
        }

        composeRule.onNodeWithTag("sporting_journey_source_chip_routes")
            .assertIsNotEnabled()
            .assertTextContains("0 routes", substring = true)
        composeRule.onNodeWithTag("sporting_journey_source_chip_unlinked")
            .assertIsEnabled()
            .assertTextContains("1 area", substring = true)

        // Default readout (before stepping) must also use "Unlinked workouts" rather than "Destination"
        composeRule.onNodeWithTag("sporting_journey_radar_readout")
            .assertTextContains("Farthest: Unlinked workouts", substring = true)

        composeRule.onNodeWithTag("sporting_journey_radar_next").performClick()
        composeRule.onNodeWithTag("sporting_journey_radar_readout")
            .assertTextContains("Unlinked workouts", substring = true)
            .assertTextContains("Unlinked ·", substring = true)
        composeRule.onNodeWithTag("sporting_journey_radar_readout").performClick()
        assertEquals(listOf(listOf(701L, 702L) to null), multiClicks)
    }

    @Tst("TST-SPT-009")
    @Test
    fun testPolarRadar_singularPluralsAndDefaultRouteFallbackInEnDeAndPl() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val originalLocale = Locale.getDefault()
        val singularFootprint = SportingGeographicFootprint(
            clusters = listOf(
                SportingFootprintCluster(
                    id = 1,
                    workoutCount = 5,
                    distanceKm = 32.0,
                    bearingDeg = 90.0,
                    zone = FootprintDistanceZone.REGION,
                    label = "",
                    latestWorkoutId = 801L,
                    workoutIds = listOf(801L, 802L),
                    routeClusterId = 77L
                ),
                SportingFootprintCluster(
                    id = 2,
                    workoutCount = 2,
                    distanceKm = 4.0,
                    bearingDeg = 180.0,
                    zone = FootprintDistanceZone.HOME_TURF,
                    label = "Solo Spin",
                    latestWorkoutId = 803L,
                    workoutIds = listOf(803L, 804L),
                    routeClusterId = null
                )
            ),
            maxRadiusKm = 32.0,
            isHomeAnchor = true,
            anchorLabel = "Home Munich"
        )
        try {
            StressLocaleComposeTestHelper.runAcrossStressLocales(
                composeRule = composeRule,
                baseContext = baseContext,
                locales = listOf("en", "de", "pl"),
                content = { localeTag, _ ->
                    Locale.setDefault(Locale.forLanguageTag(localeTag))
                    val localizedCtx = StressLocaleComposeTestHelper.createLocalizedContext(baseContext, localeTag)
                    key(localeTag) {
                        CompositionLocalProvider(
                            LocalContext provides localizedCtx,
                            LocalConfiguration provides localizedCtx.resources.configuration
                        ) {
                            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                                GeographicFootprintCard(
                                    footprint = singularFootprint,
                                    isImperial = false,
                                    onWorkoutClick = {},
                                    onClusterClick = {}
                                )
                            }
                        }
                    }
                },
                verify = { localeTag, _ ->
                    val (expectedRouteSingular, expectedAreaSingular, expectedDest) = when (localeTag) {
                        "de" -> Triple("1 Strecke", "1 Bereich", "Weitestes: Zielort")
                        "pl" -> Triple("1 trasa", "1 obszar", "Najdalej: Cel")
                        else -> Triple("1 route", "1 area", "Farthest: Destination")
                    }
                    composeRule.onNodeWithTag("sporting_journey_source_chip_routes")
                        .assertTextContains(expectedRouteSingular, substring = true)
                    composeRule.onNodeWithTag("sporting_journey_source_chip_unlinked")
                        .assertTextContains(expectedAreaSingular, substring = true)
                    composeRule.onNodeWithTag("sporting_journey_radar_readout")
                        .assertTextContains(expectedDest, substring = true)
                }
            )
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    @Tst("TST-SPT-009")
    @Test
    fun testPolarRadar_captureLightRoutesVsUnlinked360dp() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                GeographicFootprintCard(
                    footprint = mixedRoutesAndUnlinkedFootprint(),
                    isImperial = false,
                    onWorkoutClick = {},
                    onClusterClick = {},
                    modifier = Modifier.padding(16.dp)
                )
            }
        }
        // Select Region Lieblingsstrecke ("Tegernsee Loop") while both solid & hollow bubbles are active
        composeRule.onNodeWithTag("sporting_journey_radar_next").performClick()
        composeRule.onNodeWithTag("sporting_journey_radar_next").performClick()
        composeRule.onNodeWithTag("sporting_journey_radar_next").performClick()
        composeRule.onNodeWithTag("sporting_journey_radar_readout")
            .assertTextContains("Tegernsee Loop", substring = true)
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/01_polar_radar_routes_vs_unlinked_en_light_360dp.png"
        )
    }

    @Tst("TST-SPT-009")
    @Test
    fun testPolarRadar_captureDarkUnlinkedFiltered360dp() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                GeographicFootprintCard(
                    footprint = mixedRoutesAndUnlinkedFootprint(),
                    isImperial = false,
                    onWorkoutClick = {},
                    onClusterClick = {},
                    modifier = Modifier.padding(16.dp)
                )
            }
        }
        composeRule.onNodeWithTag("sporting_journey_source_chip_unlinked").performClick()
        composeRule.onNodeWithTag("sporting_journey_radar_next").performClick()
        composeRule.onNodeWithTag("sporting_journey_radar_readout")
            .assertTextContains("Sella Ronda Epic", substring = true)
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/02_polar_radar_unlinked_filtered_en_dark_360dp.png"
        )
    }

    @Tst("TST-SPT-009")
    @Test
    fun testPolarRadar_captureAmoledImperialRoutesFiltered360dp() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                GeographicFootprintCard(
                    footprint = mixedRoutesAndUnlinkedFootprint(),
                    isImperial = true,
                    onWorkoutClick = {},
                    onClusterClick = {},
                    modifier = Modifier.padding(16.dp)
                )
            }
        }
        composeRule.onNodeWithTag("sporting_journey_source_chip_routes").performClick()
        composeRule.onNodeWithTag("sporting_journey_radar_readout")
            .assertTextContains("Tegernsee Loop", substring = true)
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/03_polar_radar_routes_filtered_en_amoled_imperial_360dp.png"
        )
    }

    @Tst("TST-SPT-009")
    @Test
    fun testPolarRadar_captureStressLocalesDeAndPlAt130Percent360dp() {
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
                                        footprint = mixedRoutesAndUnlinkedFootprint(),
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
                    val expectedRouteGroups = if (localeTag == "de") "3 Strecken" else "3 trasy"
                    val expectedUnlinkedGroups = if (localeTag == "de") "3 Bereiche" else "3 obszary"
                    composeRule.onNodeWithTag("sporting_journey_source_chip_routes")
                        .assertIsDisplayed()
                        .assertTextContains(expectedRouteGroups, substring = true)
                    composeRule.onNodeWithTag("sporting_journey_source_chip_unlinked")
                        .assertIsDisplayed()
                        .assertTextContains(expectedUnlinkedGroups, substring = true)
                    composeRule.onNodeWithTag("sporting_journey_favorite_route_row").assertIsDisplayed()
                    composeRule.onNodeWithText("9,6 km").assertIsDisplayed()
                    composeRule.onNodeWithTag("sporting_journey_source_chip_routes").performClick()
                    val expectedTag = if (localeTag == "de") "Strecke ·" else "Trasa ·"
                    composeRule.onNodeWithTag("sporting_journey_radar_readout")
                        .assertTextContains(expectedTag, substring = true)
                    val file = if (localeTag == "de") {
                        "$screenshotDir/04_polar_radar_routes_vs_unlinked_de_130pct_360dp.png"
                    } else {
                        "$screenshotDir/05_polar_radar_routes_vs_unlinked_pl_130pct_360dp.png"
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
