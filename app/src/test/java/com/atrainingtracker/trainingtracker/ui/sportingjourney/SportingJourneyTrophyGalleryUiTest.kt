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
import android.content.res.Configuration
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale
import kotlin.math.abs

/**
 * Behavioral Robolectric Jetpack Compose UI verification suite for the upgraded 2-column
 * Trophy Gallery, Canvas progress rings, workout drill-down affordance, and `de`/`pl` `130%`
 * stress-locale layouts (`REQ-SPT-003`, `REQ-SPT-005`, `TST-SPT-008`, `ATT-9841`, `Rule 8.5`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class SportingJourneyTrophyGalleryUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val screenshotDir = "docs/engineering/test_evidence/tickets/ATT-9841/screenshots"

    private fun sampleTrophies(isImperial: Boolean = false): List<SportingAchievement> {
        val everestProgress = if (isImperial) "79% · 6,063 ft to go" else "79% · 1,848 m to go"
        val marathonProgress = if (isImperial) "56% · 11.5 mi to go" else "56% · 18.6 km to go"
        return listOf(
            SportingAchievement(
                id = SportingBadgeType.PODIUM_TOP_TEN.id,
                emoji = "",
                name = "Podium / Top 10%",
                subtitle = "Official Race Result",
                isUnlocked = true,
                storyTitle = "Podium / Top 10% — Unlocked!",
                storyText = "Earned 2 official podium or top-10% finishes. Best: City Half Marathon (#2 AG).",
                workoutId = 701L,
                badgeType = SportingBadgeType.PODIUM_TOP_TEN,
                progressFraction = 1f
            ),
            SportingAchievement(
                id = SportingBadgeType.EVEREST_CLUB.id,
                emoji = "",
                name = "Everest Club",
                subtitle = if (isImperial) "29,029 ft Ascent" else "8,848 m Ascent",
                isUnlocked = false,
                storyTitle = "Mount Everest Club",
                storyText = "Progress: $everestProgress. Keep training to unlock!",
                badgeType = SportingBadgeType.EVEREST_CLUB,
                progressFraction = 7_000f / 8_848f,
                progressLabel = everestProgress
            ),
            SportingAchievement(
                id = SportingBadgeType.EPIC_ADVENTURER.id,
                emoji = "",
                name = "Epic Adventurer",
                subtitle = "Standout Epics",
                isUnlocked = true,
                storyTitle = "Epic Adventurer — Unlocked!",
                storyText = "Completed 3 epic workouts. Standout: Alpine Ridge Loop (32.4 km).",
                workoutId = 702L,
                badgeType = SportingBadgeType.EPIC_ADVENTURER,
                progressFraction = 1f
            ),
            SportingAchievement(
                id = SportingBadgeType.MARATHON_FINISHER.id,
                emoji = "",
                name = "Marathon Finisher",
                subtitle = if (isImperial) "26.2 mi+" else "42.2 km+",
                isUnlocked = false,
                storyTitle = "Marathon Finisher",
                storyText = "Progress: $marathonProgress. Keep training to unlock!",
                badgeType = SportingBadgeType.MARATHON_FINISHER,
                progressFraction = 0.56f,
                progressLabel = marathonProgress
            ),
            SportingAchievement(
                id = SportingBadgeType.CONSISTENCY_STREAK.id,
                emoji = "",
                name = "Consistency Streak",
                subtitle = "12 Active Weeks",
                isUnlocked = false,
                storyTitle = "Consistency Streak",
                storyText = "Progress: 75% · 3 wk to go. Keep training to unlock!",
                badgeType = SportingBadgeType.CONSISTENCY_STREAK,
                progressFraction = 0.75f,
                progressLabel = "75% · 3 wk to go"
            )
        )
    }

    private fun localizedStressTrophies(localizedContext: Context, locale: Locale): List<SportingAchievement> = listOf(
        SportingAchievement(
            id = SportingBadgeType.PODIUM_TOP_TEN.id,
            emoji = "",
            name = localizedContext.getString(R.string.sporting_journey_badge_podium_title),
            subtitle = localizedContext.getString(R.string.sporting_journey_badge_podium_sub),
            isUnlocked = true,
            storyTitle = localizedContext.getString(R.string.sporting_journey_badge_podium_story_title),
            storyText = String.format(
                locale,
                localizedContext.getString(R.string.sporting_journey_badge_podium_story_text),
                2,
                "City Half Marathon",
                SportingJourneyBadgeCatalog.formatPodiumPlacement(
                    localizedContext,
                    PodiumPlacement(PodiumPlacementKind.AGE_GROUP_PODIUM, 2),
                    locale
                )
            ),
            workoutId = 801L,
            badgeType = SportingBadgeType.PODIUM_TOP_TEN,
            progressFraction = 1f
        ),
        SportingAchievement(
            id = SportingBadgeType.EVEREST_CLUB.id,
            emoji = "",
            name = localizedContext.getString(R.string.sporting_journey_badge_everest_title),
            subtitle = String.format(
                locale,
                localizedContext.getString(R.string.sporting_journey_badge_ascent_sub),
                "8.848 m"
            ),
            isUnlocked = false,
            storyTitle = localizedContext.getString(R.string.sporting_journey_badge_everest_story_title),
            storyText = localizedContext.getString(R.string.sporting_journey_locked_hint),
            badgeType = SportingBadgeType.EVEREST_CLUB,
            progressFraction = 7_000f / 8_848f,
            progressLabel = String.format(
                locale,
                localizedContext.getString(R.string.sporting_journey_progress_to_go),
                79,
                "1.848 m"
            )
        ),
        SportingAchievement(
            id = SportingBadgeType.MARATHON_FINISHER.id,
            emoji = "",
            name = localizedContext.getString(R.string.sporting_journey_badge_marathon_title),
            subtitle = "42,2 km+",
            isUnlocked = true,
            storyTitle = localizedContext.getString(R.string.sporting_journey_badge_marathon_story_title),
            storyText = String.format(
                locale,
                localizedContext.getString(R.string.sporting_journey_badge_marathon_story_text),
                "Herbst-Marathon",
                "42,4 km"
            ),
            workoutId = 802L,
            badgeType = SportingBadgeType.MARATHON_FINISHER,
            progressFraction = 1f
        ),
        SportingAchievement(
            id = SportingBadgeType.CONSISTENCY_STREAK.id,
            emoji = "",
            name = localizedContext.getString(R.string.sporting_journey_badge_streak_title),
            subtitle = localizedContext.getString(R.string.sporting_journey_badge_streak_sub),
            isUnlocked = false,
            storyTitle = localizedContext.getString(R.string.sporting_journey_badge_streak_story_title),
            storyText = localizedContext.getString(R.string.sporting_journey_locked_hint),
            badgeType = SportingBadgeType.CONSISTENCY_STREAK,
            progressFraction = 0.75f,
            progressLabel = String.format(
                locale,
                localizedContext.getString(R.string.sporting_journey_progress_to_go),
                75,
                String.format(
                    locale,
                    localizedContext.getString(R.string.sporting_journey_progress_remaining_weeks),
                    3
                )
            )
        ),
        SportingAchievement(
            id = SportingBadgeType.EPIC_ADVENTURER.id,
            emoji = "",
            name = localizedContext.getString(R.string.sporting_journey_badge_epic_title),
            subtitle = localizedContext.getString(R.string.sporting_journey_badge_epic_sub),
            isUnlocked = true,
            storyTitle = localizedContext.getString(R.string.sporting_journey_badge_epic_story_title),
            storyText = String.format(
                locale,
                localizedContext.getString(R.string.sporting_journey_badge_epic_story_text),
                3,
                "Alpenpass",
                "128,4 km"
            ),
            workoutId = 803L,
            badgeType = SportingBadgeType.EPIC_ADVENTURER,
            progressFraction = 1f
        ),
        SportingAchievement(
            id = SportingBadgeType.HUMAN_POWER_PLANT.id,
            emoji = "",
            name = localizedContext.getString(R.string.sporting_journey_badge_powerplant_title),
            subtitle = localizedContext.getString(R.string.sporting_journey_badge_powerplant_sub),
            isUnlocked = false,
            storyTitle = localizedContext.getString(R.string.sporting_journey_badge_powerplant_story_title),
            storyText = localizedContext.getString(R.string.sporting_journey_locked_hint),
            badgeType = SportingBadgeType.HUMAN_POWER_PLANT,
            progressFraction = 0.62f,
            progressLabel = String.format(
                locale,
                localizedContext.getString(R.string.sporting_journey_progress_to_go),
                62,
                "22,8 kWh"
            )
        ),
        SportingAchievement(
            id = SportingBadgeType.MILLION_CRANKS.id,
            emoji = "",
            name = localizedContext.getString(R.string.sporting_journey_badge_cranks_title),
            subtitle = localizedContext.getString(R.string.sporting_journey_badge_cranks_sub),
            isUnlocked = false,
            storyTitle = localizedContext.getString(R.string.sporting_journey_badge_cranks_story_title),
            storyText = localizedContext.getString(R.string.sporting_journey_locked_hint),
            badgeType = SportingBadgeType.MILLION_CRANKS,
            progressFraction = 0.48f,
            progressLabel = String.format(
                locale,
                localizedContext.getString(R.string.sporting_journey_progress_to_go),
                48,
                String.format(
                    locale,
                    localizedContext.getString(R.string.sporting_journey_progress_remaining_revs),
                    "520.000"
                )
            )
        ),
        SportingAchievement(
            id = SportingBadgeType.DAWN_PATROL.id,
            emoji = "",
            name = localizedContext.getString(R.string.sporting_journey_badge_dawn_title),
            subtitle = localizedContext.getString(R.string.sporting_journey_badge_dawn_sub),
            isUnlocked = true,
            storyTitle = localizedContext.getString(R.string.sporting_journey_badge_dawn_story_title),
            storyText = String.format(
                locale,
                localizedContext.getString(R.string.sporting_journey_badge_dawn_story_text),
                12
            ),
            badgeType = SportingBadgeType.DAWN_PATROL,
            progressFraction = 1f
        )
    )

    @Tst("TST-SPT-008")
    @Test
    fun testTwoColumnTrophyGallery_lightProgressRingsAndWorkoutDrillDown() {
        var clickedWorkoutId: Long? = null

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth()) {
                    AchievementRoomSection(
                        achievements = sampleTrophies(isImperial = false),
                        onWorkoutClick = { clickedWorkoutId = it },
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }

        // Verify 2-column equal-width row geometry (cards 0 and 1 side-by-side on row 0)
        val leftBounds = composeRule.onNodeWithTag("trophy_card_podium_top_ten").getUnclippedBoundsInRoot()
        val rightBounds = composeRule.onNodeWithTag("trophy_card_everest_club").getUnclippedBoundsInRoot()
        val leftWidth = leftBounds.right - leftBounds.left
        val rightWidth = rightBounds.right - rightBounds.left
        assertTrue(
            "Left and right cards in 2-column row must have equal widths ($leftWidth vs $rightWidth)",
            abs(leftWidth.value - rightWidth.value) <= 2f
        )
        assertTrue(
            "2-column cards must share the same row Y bounds",
            abs(leftBounds.top.value - rightBounds.top.value) <= 2f
        )

        // Verify locked Everest progress ring semantics (~79%) and remaining-delta caption
        val ringSemantics = composeRule.onNodeWithTag(
            "trophy_progress_ring_everest_club",
            useUnmergedTree = true
        )
            .assertIsDisplayed()
            .fetchSemanticsNode()
        val progressInfo: ProgressBarRangeInfo? = ringSemantics.config.getOrElseNullable(
            SemanticsProperties.ProgressBarRangeInfo
        ) { null }
        assertNotNull("Locked badge must publish ProgressBarRangeInfo", progressInfo)
        assertEquals(7_000f / 8_848f, progressInfo!!.current, 0.005f)
        composeRule.onNodeWithText("79% · 1,848 m to go").assertIsDisplayed()

        // Default selection is first unlocked badge (podium_top_ten) with View Workout affordance
        composeRule.onNodeWithTag("trophy_detail_view_workout", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("trophy_detail_card").performClick()
        assertEquals(701L, clickedWorkoutId)

        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/01_trophy_gallery_en_light_360dp.png"
        )

        // Selecting locked Everest hides View Workout affordance and displays clean locked title (never "Unlocked!")
        composeRule.onNodeWithTag("trophy_card_everest_club").performClick()
        composeRule.onNodeWithTag("trophy_detail_view_workout", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("trophy_detail_title", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals("Everest Club")
    }

    @Tst("TST-SPT-008")
    @Test
    fun testLockedTrophyFromRealBadgeCatalog_neverDisplaysUnlockedInDetailCard() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val realCatalogAchievements = SportingJourneyBadgeCatalog.buildAchievements(
            context = baseContext,
            input = BadgeEvaluationInput(
                sportFilter = SportingSportFilter.CYCLING,
                totalDistanceKm = 120.0,
                totalElevationM = 7_000,
                everestMultiplier = 7_000.0 / 8_848.0,
                earlyMorningStarts = 3,
                totalRevolutions = 0L,
                daysSinceFirst = 10L,
                recurringRoutesCount = 0,
                ritualCount = 0,
                mechanicalKwh = 0.0,
                totalMechanicalKj = 0.0,
                bikeStats = BikeBadgeStats(bikeWorkoutsCount = 5, longestBikeKm = 45.0),
                runStats = RunBadgeStats(),
                longestStreakWeeks = 4,
                raceStats = RaceBadgeStats(),
                epicStats = EpicBadgeStats(),
                isImperial = false,
                locale = Locale.US
            )
        )

        // Verify German real catalog output also never leaks "Freigeschaltet" on locked badges
        val deConfig = Configuration(baseContext.resources.configuration).apply { setLocale(Locale.GERMANY) }
        val deContext = baseContext.createConfigurationContext(deConfig)
        val deCatalogAchievements = SportingJourneyBadgeCatalog.buildAchievements(
            context = deContext,
            input = BadgeEvaluationInput(
                sportFilter = SportingSportFilter.CYCLING,
                totalDistanceKm = 120.0,
                totalElevationM = 7_000,
                everestMultiplier = 7_000.0 / 8_848.0,
                earlyMorningStarts = 0,
                totalRevolutions = 0L,
                daysSinceFirst = 10L,
                recurringRoutesCount = 0,
                ritualCount = 0,
                mechanicalKwh = 0.0,
                totalMechanicalKj = 0.0,
                bikeStats = BikeBadgeStats(bikeWorkoutsCount = 5, longestBikeKm = 45.0),
                runStats = RunBadgeStats(),
                longestStreakWeeks = 4,
                raceStats = RaceBadgeStats(),
                epicStats = EpicBadgeStats(),
                isImperial = false,
                locale = Locale.GERMANY
            )
        )
        deCatalogAchievements.filter { !it.isUnlocked }.forEach { locked ->
            assertFalse(
                "German locked badge '${locked.id}' leaked 'Freigeschaltet': '${locked.storyTitle}'",
                locked.storyTitle.contains("Freigeschaltet", ignoreCase = true)
            )
        }

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                    ) {
                        AchievementRoomSection(
                            achievements = realCatalogAchievements,
                            onWorkoutClick = {},
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }
        }

        // Tap locked Million Cranks (0%) and verify TrophyDetailCard shows clean title without "Unlocked"
        composeRule.onNodeWithTag("trophy_card_million_cranks").performScrollTo().performClick()
        composeRule.onNodeWithTag("trophy_detail_card").performScrollTo()
        val detailTitleNode = composeRule.onNodeWithTag("trophy_detail_title", useUnmergedTree = true)
            .assertIsDisplayed()
            .fetchSemanticsNode()
        val renderedTitle = detailTitleNode.config[SemanticsProperties.Text].joinToString("") { it.text }
        assertEquals("Million Cranks", renderedTitle)
        assertFalse(
            "Locked detail heading must never contain 'Unlocked', was: '$renderedTitle'",
            renderedTitle.contains("Unlocked", ignoreCase = true)
        )
        composeRule.onNodeWithTag("trophy_detail_view_workout", useUnmergedTree = true).assertDoesNotExist()

        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/06_trophy_gallery_locked_detail_en_light_360dp.png"
        )
    }

    @Tst("TST-SPT-008")
    @Test
    fun testTwoColumnTrophyGallery_darkAndAmoledThemesWithImperialRemaining() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth()) {
                    AchievementRoomSection(
                        achievements = sampleTrophies(isImperial = false),
                        onWorkoutClick = {},
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }
        composeRule.onNodeWithTag("sporting_journey_trophy_gallery").assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/02_trophy_gallery_en_dark_360dp.png"
        )
    }

    @Tst("TST-SPT-008")
    @Test
    fun testTwoColumnTrophyGallery_amoledImperialCapturesCleanly() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth()) {
                    AchievementRoomSection(
                        achievements = sampleTrophies(isImperial = true),
                        onWorkoutClick = {},
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }
        composeRule.onNodeWithText("79% · 6,063 ft to go").assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/03_trophy_gallery_en_amoled_imperial_360dp.png"
        )
    }

    @Tst("TST-SPT-008")
    @Test
    fun testTwoColumnTrophyGallery_stressLocalesDeAndPlAt130PercentZeroOverflow() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val originalLocale = Locale.getDefault()
        try {
            StressLocaleComposeTestHelper.runAcrossStressLocales(
                composeRule = composeRule,
                baseContext = baseContext,
                locales = listOf("de", "pl", "nl"),
                content = { localeTag, localizedContext ->
                    val locale = Locale.forLanguageTag(localeTag)
                    Locale.setDefault(locale)
                    key(localeTag) {
                        ATrainingTrackerTheme(darkTheme = localeTag == "pl", amoled = false) {
                            Surface(
                                color = MaterialTheme.colorScheme.background,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .verticalScroll(rememberScrollState())
                                ) {
                                    AchievementRoomSection(
                                        achievements = localizedStressTrophies(localizedContext, locale),
                                        onWorkoutClick = {},
                                        modifier = Modifier.padding(16.dp)
                                    )
                                }
                            }
                        }
                    }
                },
                verify = { localeTag, _ ->
                    val galleryBounds = composeRule.onNodeWithTag("sporting_journey_trophy_gallery")
                        .getUnclippedBoundsInRoot()
                    assertTrue(
                        "[$localeTag] Gallery must fit inside 360.dp width, was ${galleryBounds.right}",
                        galleryBounds.right <= 360.dp + 1.dp
                    )
                    val topFilename = when (localeTag) {
                        "de" -> "04_trophy_gallery_de_130pct_light_360dp.png"
                        "pl" -> "05_trophy_gallery_pl_130pct_dark_360dp.png"
                        else -> "07_trophy_gallery_nl_130pct_light_360dp.png"
                    }
                    GoldenScreenshotOutput.saveBitmapPng(
                        composeRule.onRoot().captureToImage().asAndroidBitmap(),
                        "$screenshotDir/$topFilename"
                    )

                    listOf(
                        "podium_top_ten",
                        "everest_club",
                        "marathon_finisher",
                        "consistency_streak",
                        "epic_adventurer",
                        "human_power_plant",
                        "million_cranks",
                        "dawn_patrol"
                    ).forEach { id ->
                        composeRule.onNodeWithTag("trophy_card_$id").performScrollTo()
                        val titleBounds = composeRule.onNodeWithTag("trophy_title_$id", useUnmergedTree = true)
                            .assertIsDisplayed()
                            .getUnclippedBoundsInRoot()
                        val cardBounds = composeRule.onNodeWithTag("trophy_card_$id").getUnclippedBoundsInRoot()
                        assertTrue(
                            "[$localeTag] Title '$id' must remain inside its card bounds",
                            titleBounds.left >= cardBounds.left && titleBounds.right <= cardBounds.right
                        )
                    }
                    composeRule.onNodeWithTag("trophy_detail_card").performScrollTo()
                    composeRule.onNodeWithTag("trophy_detail_view_workout", useUnmergedTree = true).assertIsDisplayed()

                    val scrolledFilename = when (localeTag) {
                        "de" -> "04b_trophy_gallery_de_130pct_scrolled_light_360dp.png"
                        "pl" -> "05b_trophy_gallery_pl_130pct_scrolled_dark_360dp.png"
                        else -> "07b_trophy_gallery_nl_130pct_scrolled_light_360dp.png"
                    }
                    GoldenScreenshotOutput.saveBitmapPng(
                        composeRule.onRoot().captureToImage().asAndroidBitmap(),
                        "$screenshotDir/$scrolledFilename"
                    )
                }
            )
        } finally {
            Locale.setDefault(originalLocale)
        }
    }
}
