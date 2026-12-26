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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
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
 * Behavioral Robolectric Jetpack Compose UI verification suite for `ATT-9835`
 * (`REQ-SPT-001`, `REQ-SPT-002`, `REQ-SPT-005`, `TST-SPT-005`, `TST-SPT-006`, `Rule 8.5`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class SportingJourneyScreenUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val screenshotDir = "docs/engineering/test_evidence/tickets/ATT-9835/screenshots"

    private fun richCyclingData(
        horizon: SportingHorizon = SportingHorizon.AllTime,
        sportFilter: SportingSportFilter = SportingSportFilter.ALL
    ): SportingJourneyData = SportingJourneyData(
        horizon = horizon,
        sportFilter = sportFilter,
        availableYears = (2026 downTo 2014).toList(),
        heroTotals = SportingHeroTotals(
            totalDistanceKm = 20_529.4,
            equatorPercentage = 51.2,
            totalWorkouts = 1777,
            totalActiveHours = 1322.0,
            nonstopDays = 55.1,
            totalElevationM = 285_450,
            everestMultiplier = 32.3,
            favoriteRoutesCount = 24
        ),
        athleteArchetype = AthleteArchetype(
            id = AthleteArchetypeId.DAWN_CLIMBER,
            evidence = AthleteArchetypeEvidence(
                earlyMorningPct = 34,
                elevationMetersPerKm = 13.9,
                explorerPct = 37,
                winterPct = 31,
                ritualPct = 63,
                longestWorkoutKm = 164.2,
                mechanicalKwh = 67.6,
                powerTrackedWorkoutsCount = 652,
                totalWorkouts = 1777,
                totalDistanceKm = 20_529.4
            )
        ),
        hiddenGems = SportingHiddenGems(
            pedalRevolutions = 1_408_926L,
            cadenceTrackedRidesCount = 679,
            estimatedHeartbeats = 9_980_000L,
            hrTrackedWorkoutsCount = 1200,
            mechanicalKwh = 67.6,
            mechanicalKj = 243_207.0,
            powerTrackedWorkoutsCount = 652,
            ebikeKmEquivalent = 6760.0,
            espressosEquivalent = 2704,
            phoneChargesEquivalent = 4507,
            mostActiveHourStart = 6,
            mostActiveDayOfWeek = 6,
            ritualWorkoutsCount = 1120,
            explorerWorkoutsCount = 657,
            ritualPercentage = 63,
            recurringRoutesCount = 24
        ),
        milestones = listOf(
            SportingMilestone("first_workout", "", "First Recorded Workout", "12 May 2014", "18.4 km", 101L),
            SportingMilestone("longest_workout", "", "Longest Single Workout", "Black Forest Epic", "164.2 km", 202L),
            SportingMilestone("highest_climb", "", "Highest Single Climb", "Alpe d'Huez", "2,410 m", 303L),
            SportingMilestone("busiest_month", "", "Busiest Month", "2025-07 (31 workouts)", "1,420 km", null)
        ),
        achievements = listOf(
            SportingAchievement("century_rider", "", "Century Rider", "100 km+ Club", true, "Century Rider — Unlocked!", "Conquered 164.2 km.", 202L),
            SportingAchievement("everest_club", "", "Everest Club", "8,848 m Ascent", true, "Mount Everest Club — Unlocked!", "Climbed 285,450 m."),
            SportingAchievement("dawn_patrol", "", "Dawn Patrol", "Early Starts", true, "Dawn Patrol — Unlocked!", "604 morning launches."),
            SportingAchievement("million_cranks", "", "Million Cranks", "1M+ Revs", true, "Million Cranks — Unlocked!", "1.4M crank revolutions."),
            SportingAchievement("pioneer_athlete", "", "ANT+ Pioneer", "Veteran", true, "Pioneer — Unlocked!", "4,912 days tracked."),
            SportingAchievement("local_legend", "", "Route Master", "24 Loops", true, "Route Master — Unlocked!", "1,120 signature loops."),
            SportingAchievement("human_power_plant", "", "Power Plant", "60 kWh Club", true, "Power Plant — Unlocked!", "67.6 kWh produced."),
            SportingAchievement("half_way_world", "", "Half World", "20,038 km", true, "Half-Way — Unlocked!", "20,529 km covered.")
        ),
        firstWorkoutDateFormatted = "12 May 2014",
        daysSinceFirstWorkout = 4912L,
        isLoading = false
    )

    private fun runnerWithoutPowerData(): SportingJourneyData = SportingJourneyData(
        horizon = SportingHorizon.Year(2026),
        sportFilter = SportingSportFilter.RUNNING,
        availableYears = (2026 downTo 2018).toList(),
        heroTotals = SportingHeroTotals(
            totalDistanceKm = 842.5,
            equatorPercentage = 2.1,
            totalWorkouts = 92,
            totalActiveHours = 78.0,
            nonstopDays = 3.3,
            totalElevationM = 7_850,
            everestMultiplier = 0.9,
            favoriteRoutesCount = 4
        ),
        athleteArchetype = AthleteArchetype(
            id = AthleteArchetypeId.ALL_WEATHER_EXPLORER,
            evidence = AthleteArchetypeEvidence(
                earlyMorningPct = 18,
                elevationMetersPerKm = 9.3,
                explorerPct = 68,
                winterPct = 36,
                ritualPct = 32,
                longestWorkoutKm = 32.4,
                mechanicalKwh = 0.0,
                powerTrackedWorkoutsCount = 0,
                totalWorkouts = 92,
                totalDistanceKm = 842.5
            )
        ),
        hiddenGems = SportingHiddenGems(
            pedalRevolutions = 0L,
            cadenceTrackedRidesCount = 0,
            estimatedHeartbeats = 710_000L,
            hrTrackedWorkoutsCount = 88,
            mechanicalKwh = 0.0,
            mechanicalKj = 0.0,
            powerTrackedWorkoutsCount = 0,
            mostActiveHourStart = 18,
            mostActiveDayOfWeek = 3,
            ritualWorkoutsCount = 29,
            explorerWorkoutsCount = 63,
            ritualPercentage = 32,
            recurringRoutesCount = 4
        ),
        milestones = listOf(
            SportingMilestone("longest_workout", "", "Longest Single Workout", "City Half Marathon", "32.4 km", 404L)
        ),
        firstWorkoutDateFormatted = "14 Jan 2018",
        daysSinceFirstWorkout = 3240L,
        isLoading = false
    )

    @Tst("TST-SPT-005", "TST-SPT-006")
    @Test
    fun testFullScreenScaffold_topBarActionsZeroCancelAndWorkoutDrillDown() {
        var backClicks = 0
        var shareClicks = 0
        var selectedHorizon: SportingHorizon? = null
        var selectedSport: SportingSportFilter? = null
        var clickedWorkoutId: Long? = null

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                SportingJourneyScreenContent(
                    uiState = richCyclingData(),
                    effectiveTier = SupporterTier.GOLD,
                    onNavigateBack = { backClicks++ },
                    onShareClick = { shareClicks++ },
                    onSelectHorizon = { selectedHorizon = it },
                    onSelectSport = { selectedSport = it },
                    onWorkoutClick = { clickedWorkoutId = it },
                    isImperial = false
                )
            }
        }

        composeRule.onNodeWithTag("sporting_journey_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_back_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("sporting_journey_share_action").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Cancel").assertDoesNotExist()
        assertEquals(1, backClicks)
        assertEquals(1, shareClicks)

        // Single-row year strip (13 years) with >= 48.dp accessible YearPill touch targets (REQ-UI-2819.2)
        val yearStripBounds = composeRule.onNodeWithTag("sporting_journey_year_strip").getUnclippedBoundsInRoot()
        val yearStripHeight = yearStripBounds.bottom - yearStripBounds.top
        assertTrue(
            "Year strip must remain a single accessible row (48.dp..56.dp), was $yearStripHeight",
            yearStripHeight in 48.dp..56.dp
        )
        composeRule.onNodeWithTag("sporting_journey_year_2026").performClick()
        assertEquals(SportingHorizon.Year(2026), selectedHorizon)

        composeRule.onNodeWithTag("sporting_journey_sport_running").performClick()
        assertEquals(SportingSportFilter.RUNNING, selectedSport)

        // Hero card, Equator bar, factual All-Time subtitle, and Dawn Climber archetype card visible above the fold
        composeRule.onNodeWithText("All-Time Training Review · Since 12 May 2014 (4912 days)").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_hero_card").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_equator_progress").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_archetype_card").assertIsDisplayed()
        composeRule.onNodeWithText("Dawn Climber").assertIsDisplayed()

        // Capture top-of-screen Light PNG
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/01_journey_en_light_360dp.png"
        )

        // Scroll below the fold to milestones, achievements, and share passport
        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("milestones")
        composeRule.onNodeWithText("Black Forest Epic").assertIsDisplayed().performClick()
        assertEquals(202L, clickedWorkoutId)

        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("passport")
        composeRule.onNodeWithTag("sporting_journey_passport_card").assertIsDisplayed()

        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/02_journey_en_light_scrolled_360dp.png"
        )
    }

    @Tst("TST-SPT-006")
    @Test
    fun testConditionalTelemetryGating_runnerWithoutPowerOmitsCranksAndPowerCards() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                SportingJourneyScreenContent(
                    uiState = runnerWithoutPowerData(),
                    effectiveTier = SupporterTier.SILVER,
                    onNavigateBack = {},
                    onShareClick = {},
                    onSelectHorizon = {},
                    onSelectSport = {},
                    onWorkoutClick = {},
                    isImperial = false
                )
            }
        }

        composeRule.onNodeWithTag("sporting_journey_archetype_card").assertIsDisplayed()
        composeRule.onNodeWithText("All-Weather Explorer").assertIsDisplayed()

        // Scroll to Hidden Gems section and confirm zero-value cycling/power cards are omitted
        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("gems")
        composeRule.onNodeWithTag("sporting_journey_gem_cranks").assertDoesNotExist()
        composeRule.onNodeWithTag("sporting_journey_gem_power").assertDoesNotExist()
        composeRule.onNodeWithTag("sporting_journey_gem_circadian").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_gem_explorer").assertIsDisplayed()

        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/05_journey_runner_conditional_light_360dp.png"
        )
    }

    @Tst("TST-SPT-006")
    @Test
    fun testDarkAndAmoledThemes_renderCrispEditorialSurfaces() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                SportingJourneyScreenContent(
                    uiState = richCyclingData(),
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
        composeRule.onNodeWithTag("sporting_journey_hero_card").assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/03_journey_en_dark_360dp.png"
        )
    }

    @Tst("TST-SPT-006")
    @Test
    fun testAmoledTheme_rendersCrispEditorialSurfaces() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                SportingJourneyScreenContent(
                    uiState = richCyclingData(),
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
        composeRule.onNodeWithTag("sporting_journey_hero_card").assertIsDisplayed()
        composeRule.onNodeWithText("12,756.4 mi").assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/04_journey_en_amoled_360dp.png"
        )
    }

    @Tst("TST-SPT-006")
    @Test
    fun testStressLocales_singleRowYearAndSportSwitcherNoOverflowAt130Percent() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val originalLocale = Locale.getDefault()
        try {
            StressLocaleComposeTestHelper.runAcrossStressLocales(
                composeRule = composeRule,
                baseContext = baseContext,
                locales = listOf("de", "pl", "es", "fr"),
                content = { localeTag, _ ->
                    Locale.setDefault(Locale.forLanguageTag(localeTag))
                    key(localeTag) {
                        ATrainingTrackerTheme(darkTheme = localeTag == "pl", amoled = false) {
                            SportingJourneyScreenContent(
                                uiState = richCyclingData(),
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
                },
                verify = { localeTag, localizedContext ->
                    val switcherBounds = composeRule.onNodeWithTag("sporting_journey_sport_switcher")
                        .getUnclippedBoundsInRoot()
                    val allNode = StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = composeRule.onNodeWithTag("sporting_journey_sport_all"),
                        label = "$localeTag sport_all",
                        expectedText = localizedContext.getString(R.string.sporting_journey_sport_all),
                        containerBounds = switcherBounds
                    )
                    val bikeNode = StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = composeRule.onNodeWithTag("sporting_journey_sport_cycling"),
                        label = "$localeTag sport_cycling",
                        expectedText = localizedContext.getString(R.string.sporting_journey_sport_cycling),
                        containerBounds = switcherBounds
                    )
                    val runNode = StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = composeRule.onNodeWithTag("sporting_journey_sport_running"),
                        label = "$localeTag sport_running",
                        expectedText = localizedContext.getString(R.string.sporting_journey_sport_running),
                        containerBounds = switcherBounds
                    )
                    StressLocaleComposeTestHelper.assertNodesUniformSingleLineHeight(
                        listOf(allNode, bikeNode, runNode),
                        label = "$localeTag sport switcher"
                    )
                    StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = composeRule.onNodeWithTag("sporting_journey_year_all_time"),
                        label = "$localeTag year_all_time",
                        expectedText = localizedContext.getString(R.string.sporting_journey_horizon_all_time)
                    )
                    StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = composeRule.onNodeWithTag("sporting_journey_top_bar_title"),
                        label = "$localeTag top_bar_title",
                        expectedText = localizedContext.getString(R.string.sporting_journey_title)
                    )
                    composeRule.onNodeWithText(
                        localizedContext.getString(
                            R.string.sporting_journey_subtitle_all_time,
                            "12 May 2014",
                            4912
                        )
                    ).assertIsDisplayed()
                    if (localeTag == "de") {
                        GoldenScreenshotOutput.saveBitmapPng(
                            composeRule.onRoot().captureToImage().asAndroidBitmap(),
                            "$screenshotDir/06_journey_de_stress_light_360dp.png"
                        )
                    } else if (localeTag == "pl") {
                        GoldenScreenshotOutput.saveBitmapPng(
                            composeRule.onRoot().captureToImage().asAndroidBitmap(),
                            "$screenshotDir/07_journey_pl_stress_dark_360dp.png"
                        )
                    }

                    // Scroll below the fold to audit AchievementRoomHeader and AthletePassportShareCard (Rule 8.5)
                    composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("achievements")
                    composeRule.onNodeWithTag("sporting_journey_achievements_header").assertIsDisplayed()
                    composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("passport")
                    composeRule.onNodeWithTag("sporting_journey_passport_card").assertIsDisplayed()
                    val shareBtnBounds = composeRule.onNodeWithTag("sporting_journey_passport_share_button")
                        .getUnclippedBoundsInRoot()
                    StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = composeRule.onNodeWithTag(
                            "sporting_journey_passport_share_label",
                            useUnmergedTree = true
                        ),
                        label = "$localeTag passport_share_button",
                        expectedText = localizedContext.getString(R.string.sporting_journey_share_card),
                        containerBounds = shareBtnBounds
                    )
                    if (localeTag == "de") {
                        GoldenScreenshotOutput.saveBitmapPng(
                            composeRule.onRoot().captureToImage().asAndroidBitmap(),
                            "$screenshotDir/06b_journey_de_stress_scrolled_light_360dp.png"
                        )
                    } else if (localeTag == "pl") {
                        GoldenScreenshotOutput.saveBitmapPng(
                            composeRule.onRoot().captureToImage().asAndroidBitmap(),
                            "$screenshotDir/07b_journey_pl_stress_scrolled_dark_360dp.png"
                        )
                    }
                }
            )
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    @Tst("TST-SPT-015.3")
    @Test
    fun testReactiveUnitsAndCanonicalFormatters_liveToggleUpdatesScreenAndStandaloneCards_tstSpt015_3() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        prefs.edit().putString(TrainingApplication.SP_UNITS, MyUnits.METRIC.name).commit()
        try {
            composeRule.setContent {
                ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                    HeroTotalsCard(
                        totals = SportingHeroTotals(
                            totalDistanceKm = 100.0,
                            equatorPercentage = 0.25,
                            totalWorkouts = 10,
                            totalActiveHours = 5.0,
                            nonstopDays = 0.2,
                            totalElevationM = 1000,
                            everestMultiplier = 0.1,
                            favoriteRoutesCount = 2
                        )
                    )
                }
            }
            composeRule.onNodeWithText("100.0 km", substring = true).assertIsDisplayed()
            composeRule.onNodeWithText("1,000 m", substring = true).assertIsDisplayed()

            // Live SharedPreferences toggle MUST recompose rememberIsImperial() without recreating the screen
            prefs.edit().putString(TrainingApplication.SP_UNITS, MyUnits.IMPERIAL.name).commit()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("62.1 mi", substring = true).assertIsDisplayed()
            composeRule.onNodeWithText("3,281 ft", substring = true).assertIsDisplayed()

            prefs.edit().putString(TrainingApplication.SP_UNITS, MyUnits.METRIC.name).commit()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("100.0 km", substring = true).assertIsDisplayed()
        } finally {
            prefs.edit().clear().commit()
        }
    }

    @Tst("TST-SPT-015.3")
    @Test
    fun testExplorerRitualGemCard_clampsOutOfRangeRitualPercentageTo0To100_tstSpt015_3() {
        var ritualPct by mutableIntStateOf(135)
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                HiddenGemsSection(
                    gems = SportingHiddenGems(
                        ritualWorkoutsCount = 20,
                        explorerWorkoutsCount = 0,
                        ritualPercentage = ritualPct,
                        recurringRoutesCount = 3
                    ),
                    isImperial = false
                )
            }
        }
        composeRule.onNodeWithTag("sporting_journey_gem_explorer").assertIsDisplayed()
        composeRule.onAllNodesWithText("100%", substring = true).onFirst().assertIsDisplayed()
        composeRule.onAllNodesWithText("0%", substring = true).onFirst().assertIsDisplayed()
        composeRule.onNodeWithText("135%", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("-35%", substring = true).assertDoesNotExist()

        ritualPct = -15
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sporting_journey_gem_explorer").assertIsDisplayed()
        composeRule.onAllNodesWithText("0%", substring = true).onFirst().assertIsDisplayed()
        composeRule.onAllNodesWithText("100%", substring = true).onFirst().assertIsDisplayed()
        composeRule.onNodeWithText("-15%", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("115%", substring = true).assertDoesNotExist()
    }
}
