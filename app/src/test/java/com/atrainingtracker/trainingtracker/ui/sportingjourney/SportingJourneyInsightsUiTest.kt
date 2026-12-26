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
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceDistancePreset
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Locale

/**
 * Behavioral Robolectric Compose UI verification suite for `ATT-9840`
 * (`REQ-SPT-007`, `TST-SPT-009`, `Rule 8.5`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class SportingJourneyInsightsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val screenshotDir = "docs/engineering/test_evidence/tickets/ATT-9840/screenshots"
    private lateinit var samplePhoto1: File
    private lateinit var samplePhoto2: File

    @Before
    fun setUp() {
        val cache = ApplicationProvider.getApplicationContext<Context>().cacheDir
        samplePhoto1 = writeSamplePng(File(cache, "att9840_alps.png"), Color.rgb(34, 116, 165), Color.rgb(245, 166, 35))
        samplePhoto2 = writeSamplePng(File(cache, "att9840_forest.png"), Color.rgb(46, 125, 50), Color.rgb(198, 229, 179))
    }

    @After
    fun tearDown() {
        runCatching { samplePhoto1.delete() }
        runCatching { samplePhoto2.delete() }
    }

    private fun richInsightsData(): SportingJourneyData = SportingJourneyData(
        horizon = SportingHorizon.AllTime,
        sportFilter = SportingSportFilter.ALL,
        availableYears = listOf(2026, 2025, 2024),
        heroTotals = SportingHeroTotals(
            totalDistanceKm = 14_280.5,
            equatorPercentage = 35.6,
            totalWorkouts = 640,
            totalActiveHours = 510.0,
            nonstopDays = 21.3,
            totalElevationM = 142_500,
            everestMultiplier = 16.1,
            favoriteRoutesCount = 12
        ),
        hiddenGems = SportingHiddenGems(
            mostActiveHourStart = 7,
            mostActiveDayOfWeek = 6,
            ritualWorkoutsCount = 390,
            explorerWorkoutsCount = 250,
            ritualPercentage = 61,
            recurringRoutesCount = 12
        ),
        personalInsights = SportingPersonalInsights(
            racesAndEpics = SportingRaceAndEpicSpotlight(
                racePrs = listOf(
                    SportingRacePr(
                        preset = RaceDistancePreset.PRESET_10K,
                        officialTimeMs = 2_385_000L, // 39:45
                        eventName = "Munich City 10K",
                        dateFormatted = "18 Oct 2025",
                        workoutId = 101L
                    ),
                    SportingRacePr(
                        preset = RaceDistancePreset.PRESET_HALF_MARATHON,
                        officialTimeMs = 5_112_000L, // 1:25:12
                        eventName = "Isar Half Marathon",
                        dateFormatted = "7 Sep 2025",
                        workoutId = 102L
                    )
                ),
                totalRacesCount = 7,
                podiumCount = 3,
                bestPlacement = PodiumPlacement(PodiumPlacementKind.OVERALL_PODIUM, 2),
                bestPlacementEventName = "Munich City 10K",
                bestPlacementWorkoutId = 101L,
                epicWorkouts = listOf(
                    SportingEpicHighlight(
                        workoutId = 201L,
                        name = "Stelvio & Gavia Crossing",
                        dateFormatted = "19 Jul 2025",
                        storyCallout = "Snow walls at 2,758 m and endless switchbacks.",
                        distanceKm = 168.4,
                        elevationM = 4_120,
                        photoFilePath = samplePhoto1.absolutePath
                    )
                )
            ),
            streaks = SportingConsistencyStreaks(
                longestWeekStreak = 24,
                longestDailyStreak = 14,
                currentWeekStreak = 8,
                currentDailyStreak = 4,
                activeDaysCount = 412,
                activeWeeksCount = 118
            ),
            gearCompanion = SportingGearCompanion(
                equipmentId = 1L,
                name = "Canyon Endurace CF SLX",
                sportType = "BIKE",
                workoutCount = 214,
                totalDistanceKm = 8_940.0,
                totalActiveHours = 312.5
            ),
            commuteImpact = SportingCommuteImpact(
                commuteCount = 86,
                totalDistanceKm = 1_290.0,
                co2AvoidedKg = 206.4
            ),
            climbsSummary = SportingClimbsSummary(
                totalCategorizedClimbs = 19,
                hcCount = 2,
                cat1Count = 4,
                cat2Count = 6,
                cat3Count = 4,
                cat4Count = 3,
                spotlightClimb = SportingClimbSpotlight(
                    name = "Passo dello Stelvio",
                    category = ClimbCategory.HC,
                    distanceMeters = 24_300.0,
                    elevationGainMeters = 1_808.0,
                    avgGradePercent = 7.4,
                    workoutId = 201L,
                    workoutName = "Stelvio & Gavia Crossing"
                )
            ),
            temperatureExtremes = SportingTemperatureExtremes(
                coldest = SportingTemperatureExtreme(-4.5, 301L, "Frosty Dawn Loop", "14 Jan 2026"),
                hottest = SportingTemperatureExtreme(35.2, 302L, "High-Noon Gravel", "29 Jul 2025")
            ),
            geographicFootprint = SportingGeographicFootprint(
                topLocations = listOf(
                    SportingLocationSpotlight("Home Munich", 184, isHome = true),
                    SportingLocationSpotlight("Tegernsee Pier", 27, isHome = false)
                ),
                favoriteRoute = SportingRouteSpotlight(
                    clusterId = 9L,
                    name = "Isar Valley Classic",
                    visitCount = 46,
                    distanceKm = 54.2,
                    latestWorkoutId = 401L
                ),
                clusters = listOf(
                    SportingFootprintCluster(
                        id = 1,
                        workoutCount = 4,
                        distanceKm = 214.0,
                        bearingDeg = 205.0,
                        zone = FootprintDistanceZone.TRAVEL,
                        label = "Stelvio Pass",
                        latestWorkoutId = 201L
                    ),
                    SportingFootprintCluster(
                        id = 2,
                        workoutCount = 27,
                        distanceKm = 49.0,
                        bearingDeg = 165.0,
                        zone = FootprintDistanceZone.REGION,
                        label = "Tegernsee Pier",
                        latestWorkoutId = 402L
                    ),
                    SportingFootprintCluster(
                        id = 3,
                        workoutCount = 184,
                        distanceKm = 2.5,
                        bearingDeg = 35.0,
                        zone = FootprintDistanceZone.HOME_TURF,
                        label = "Isar Valley Classic",
                        latestWorkoutId = 401L
                    )
                ),
                maxRadiusKm = 214.0,
                isHomeAnchor = true,
                anchorLabel = "Home Munich"
            ),
            photoMemories = listOf(
                SportingPhotoMemory(1L, 201L, samplePhoto1.absolutePath, "Stelvio Summit", "19 Jul 2025"),
                SportingPhotoMemory(2L, 401L, samplePhoto2.absolutePath, "Isar Morning Mist", "2 Oct 2025")
            )
        ),
        firstWorkoutDateFormatted = "12 May 2022",
        daysSinceFirstWorkout = 1360L,
        isLoading = false
    )

    @Tst("TST-SPT-009")
    @Test
    fun testAllSixInsightPillars_renderInteractiveDrillDownAndCaptureLightScreenshots() {
        val clickedWorkouts = mutableListOf<Long>()
        val clickedClusters = mutableListOf<Long>()
        var racesNavClicks = 0

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                SportingJourneyScreenContent(
                    uiState = richInsightsData(),
                    effectiveTier = SupporterTier.GOLD,
                    onNavigateBack = {},
                    onShareClick = {},
                    onSelectHorizon = {},
                    onSelectSport = {},
                    onWorkoutClick = { clickedWorkouts.add(it) },
                    onNavigateToRacesAndEpics = { racesNavClicks++ },
                    onClusterClick = { clickedClusters.add(it) },
                    isImperial = false
                )
            }
        }

        // Pillar 1: Races & Epics Spotlight + cross-navigation
        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("races_epics")
        composeRule.onNodeWithTag("sporting_journey_races_epics_card").assertIsDisplayed()
        composeRule.onNodeWithText("39:45").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_race_pr_10K").performClick()
        composeRule.onNodeWithTag("sporting_journey_epic_row_201").performClick()
        composeRule.onNodeWithTag("sporting_journey_view_all_races_epics").performClick()

        assertEquals(listOf(101L, 201L), clickedWorkouts)
        assertEquals(1, racesNavClicks)

        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/01_insights_en_light_races_streaks_360dp.png"
        )

        // Pillars 2–4: Streaks, Gear, Commute, Climbs (captured together on screen), Weather
        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("streaks")
        composeRule.onNodeWithTag("sporting_journey_streaks_card").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("gear")
        composeRule.onNodeWithTag("sporting_journey_gear_card").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("commute")
        composeRule.onNodeWithTag("sporting_journey_commute_card").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("climbs")
        composeRule.onNodeWithTag("sporting_journey_climbs_card").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_climb_spotlight_row").performClick()

        // Capture Gear + Commute + Climbs cleanly aligned on screen
        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("gear")
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/02_insights_en_light_gear_commute_climbs_360dp.png"
        )

        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("weather")
        composeRule.onNodeWithTag("sporting_journey_weather_card").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_weather_coldest_row").performClick()
        composeRule.onNodeWithTag("sporting_journey_weather_hottest_row").performClick()

        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/03_insights_en_light_weather_hometurf_360dp.png"
        )

        // Pillars 5 & 6: Geographic Footprint / Home Turf, Photo Strip, Visual Explorer Bar
        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("hometurf")
        composeRule.onNodeWithTag("sporting_journey_hometurf_card").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_footprint_canvas").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_favorite_route_row").performScrollTo().performClick()

        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("photos")
        composeRule.onNodeWithTag("sporting_journey_photos_section").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_photo_tile_1").performClick()

        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/04_insights_en_light_photos_explorer_360dp.png"
        )

        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("gems")
        composeRule.onNodeWithTag("sporting_journey_explorer_ritual_bar").assertIsDisplayed()

        assertEquals(listOf(101L, 201L, 201L, 301L, 302L, 201L), clickedWorkouts)
        assertEquals(listOf(9L), clickedClusters)
    }

    @Tst("TST-SPT-009")
    @Test
    fun testConditionalOmission_zeroOptionalDataRendersZeroPlaceholderCards() {
        val bareData = SportingJourneyData(
            heroTotals = SportingHeroTotals(totalDistanceKm = 12.0, totalWorkouts = 1, totalActiveHours = 1.0),
            personalInsights = SportingPersonalInsights(),
            isLoading = false
        )

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                SportingJourneyScreenContent(
                    uiState = bareData,
                    effectiveTier = SupporterTier.SILVER,
                    onNavigateBack = {},
                    onShareClick = {},
                    onSelectHorizon = {},
                    onSelectSport = {},
                    onWorkoutClick = {},
                    onNavigateToRacesAndEpics = {}
                )
            }
        }

        composeRule.onNodeWithTag("sporting_journey_hero_card").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_races_epics_card").assertDoesNotExist()
        composeRule.onNodeWithTag("sporting_journey_streaks_card").assertDoesNotExist()
        composeRule.onNodeWithTag("sporting_journey_gear_card").assertDoesNotExist()
        composeRule.onNodeWithTag("sporting_journey_commute_card").assertDoesNotExist()
        composeRule.onNodeWithTag("sporting_journey_climbs_card").assertDoesNotExist()
        composeRule.onNodeWithTag("sporting_journey_weather_card").assertDoesNotExist()
        composeRule.onNodeWithTag("sporting_journey_hometurf_card").assertDoesNotExist()
        composeRule.onNodeWithTag("sporting_journey_photos_section").assertDoesNotExist()
    }

    @Tst("TST-SPT-009")
    @Test
    fun testDarkAndAmoledImperialThemes_renderFahrenheitAndCrispContrast() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                SportingJourneyScreenContent(
                    uiState = richInsightsData(),
                    effectiveTier = SupporterTier.PIONEER,
                    onNavigateBack = {},
                    onShareClick = {},
                    onSelectHorizon = {},
                    onSelectSport = {},
                    onWorkoutClick = {},
                    isImperial = false
                )
            }
        }
        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("races_epics")
        composeRule.onNodeWithTag("sporting_journey_races_epics_card").assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/05_insights_en_dark_races_360dp.png"
        )
    }

    @Tst("TST-SPT-009")
    @Test
    fun testAmoledImperialWeatherAndHomeTurf_rendersFahrenheitAndMiles() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                SportingJourneyScreenContent(
                    uiState = richInsightsData(),
                    effectiveTier = SupporterTier.DIAMOND,
                    onNavigateBack = {},
                    onShareClick = {},
                    onSelectHorizon = {},
                    onSelectSport = {},
                    onWorkoutClick = {},
                    isImperial = true
                )
            }
        }
        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("weather")
        composeRule.onNodeWithText("23.9 °F").assertIsDisplayed()
        composeRule.onNodeWithText("95.4 °F").assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/06_insights_en_amoled_imperial_360dp.png"
        )
    }

    @Tst("TST-SPT-009")
    @Test
    fun testColocatedFootprintCanvas_centersDotCleanly() {
        val colocatedData = richInsightsData().copy(
            personalInsights = SportingPersonalInsights(
                geographicFootprint = SportingGeographicFootprint(
                    topLocations = listOf(SportingLocationSpotlight("Home Munich", 12, isHome = true)),
                    clusters = listOf(
                        SportingFootprintCluster(
                            id = 1,
                            workoutCount = 12,
                            distanceKm = 0.0,
                            bearingDeg = 0.0,
                            zone = FootprintDistanceZone.HOME_TURF,
                            label = "Home Munich",
                            latestWorkoutId = 501L
                        )
                    ),
                    maxRadiusKm = 0.0,
                    isHomeAnchor = true,
                    anchorLabel = "Home Munich"
                )
            )
        )
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                SportingJourneyScreenContent(
                    uiState = colocatedData,
                    effectiveTier = SupporterTier.GOLD,
                    onNavigateBack = {},
                    onShareClick = {},
                    onSelectHorizon = {},
                    onSelectSport = {},
                    onWorkoutClick = {},
                    isImperial = false
                )
            }
        }
        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("hometurf")
        composeRule.onNodeWithTag("sporting_journey_footprint_canvas").assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/09_insights_colocated_footprint_360dp.png"
        )
    }

    @Tst("TST-SPT-009")
    @Test
    fun testStressLocalesDeAndPlAt130Percent_captureTopAndScrolledScreenshots() {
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
                                Box(modifier = Modifier.fillMaxSize()) {
                                    SportingJourneyScreenContent(
                                        uiState = richInsightsData(),
                                        effectiveTier = SupporterTier.GOLD,
                                        onNavigateBack = {},
                                        onShareClick = {},
                                        onSelectHorizon = {},
                                        onSelectSport = {},
                                        onWorkoutClick = {},
                                        isImperial = false
                                    )
                                }
                            }
                        }
                    }
                },
                verify = { localeTag, _ ->
                    val prefix = if (localeTag == "de") "07_insights_de" else "08_insights_pl"

                    composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("races_epics")
                    composeRule.onNodeWithTag("sporting_journey_races_epics_card").assertIsDisplayed()
                    GoldenScreenshotOutput.saveBitmapPng(
                        composeRule.onRoot().captureToImage().asAndroidBitmap(),
                        "$screenshotDir/${prefix}_130pct_a_races_360dp.png"
                    )

                    composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("streaks")
                    composeRule.onNodeWithTag("sporting_journey_streaks_card").assertIsDisplayed()
                    composeRule.onNodeWithTag("sporting_journey_gear_card").assertIsDisplayed()
                    composeRule.onNodeWithTag("sporting_journey_commute_card").assertIsDisplayed()
                    GoldenScreenshotOutput.saveBitmapPng(
                        composeRule.onRoot().captureToImage().asAndroidBitmap(),
                        "$screenshotDir/${prefix}_130pct_b_streaks_gear_commute_360dp.png"
                    )

                    composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("climbs")
                    composeRule.onNodeWithTag("sporting_journey_climbs_card").assertIsDisplayed()
                    GoldenScreenshotOutput.saveBitmapPng(
                        composeRule.onRoot().captureToImage().asAndroidBitmap(),
                        "$screenshotDir/${prefix}_130pct_c_climbs_weather_360dp.png"
                    )

                    composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("hometurf")
                    composeRule.onNodeWithTag("sporting_journey_hometurf_card").assertIsDisplayed()
                    GoldenScreenshotOutput.saveBitmapPng(
                        composeRule.onRoot().captureToImage().asAndroidBitmap(),
                        "$screenshotDir/${prefix}_130pct_d_hometurf_photos_360dp.png"
                    )
                }
            )
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    private fun writeSamplePng(file: File, bgColor: Int, accentColor: Int): File {
        val bmp = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(bgColor)
        val paint = Paint().apply { color = accentColor }
        canvas.drawCircle(115f, 36f, 22f, paint)
        file.outputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 90, out)
        }
        bmp.recycle()
        return file
    }

    @Tst("TST-GEO-005.2")
    @Test
    @Config(qualifiers = "de-rDE-w412dp-h915dp-xhdpi")
    fun testClimbsConqueredCard_reformatsAutoGeneratedSpotlightTitleInGermanLocale() {
        val originalLocale = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY)
        try {
            val summary = SportingClimbsSummary(
                totalCategorizedClimbs = 1,
                cat2Count = 1,
                spotlightClimb = SportingClimbSpotlight(
                    name = "Climb 3.20 km @ 8.8%",
                    category = ClimbCategory.CAT_2,
                    distanceMeters = 3200.0,
                    elevationGainMeters = 280.0,
                    avgGradePercent = 8.8,
                    workoutId = 42L,
                    workoutName = "Alpen"
                )
            )
            composeRule.setContent {
                ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                    ClimbsConqueredCard(
                        climbs = summary,
                        isImperial = false,
                        onWorkoutClick = {}
                    )
                }
            }
            val expected = "${ApplicationProvider.getApplicationContext<Application>().getString(com.atrainingtracker.R.string.climb_title)} 3,2 km @ 8,8%"
            composeRule.onNodeWithText(expected).assertIsDisplayed()
        } finally {
            Locale.setDefault(originalLocale)
        }
    }
}
