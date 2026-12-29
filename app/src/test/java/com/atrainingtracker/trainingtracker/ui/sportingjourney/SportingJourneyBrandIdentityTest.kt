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
import android.graphics.Color as AndroidColor
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.key
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToKey
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.components.core.AppBottomSheetContent
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.AmoledDarkColorScheme
import com.atrainingtracker.trainingtracker.ui.theme.DarkBackground
import com.atrainingtracker.trainingtracker.ui.theme.DarkColorScheme
import com.atrainingtracker.trainingtracker.ui.theme.DarkSurface
import com.atrainingtracker.trainingtracker.ui.theme.LightBackground
import com.atrainingtracker.trainingtracker.ui.theme.LightColorScheme
import com.atrainingtracker.trainingtracker.ui.theme.LightPrimary
import com.atrainingtracker.trainingtracker.ui.theme.LightSurface
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Brand identity, WCAG contrast, non-orange hue guard, and multi-theme / stress-locale UI &
 * Share Card PNG verification suite for `ATT-10076` (`REQ-SPT-005`, `REQ-SPT-006`, `TST-SPT-012`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class SportingJourneyBrandIdentityTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val screenshotDir = "docs/engineering/test_evidence/tickets/ATT-10076/screenshots"

    private fun sample2026Data(): SportingJourneyData = SportingJourneyData(
        horizon = SportingHorizon.Year(2026),
        sportFilter = SportingSportFilter.ALL,
        availableYears = (2026 downTo 2018).toList(),
        heroTotals = SportingHeroTotals(
            totalDistanceKm = 8_420.6,
            equatorPercentage = 21.0,
            totalWorkouts = 218,
            totalActiveHours = 346.0,
            nonstopDays = 14.4,
            totalElevationM = 94_200,
            everestMultiplier = 10.6,
            favoriteRoutesCount = 9
        ),
        athleteArchetype = AthleteArchetype(
            id = AthleteArchetypeId.WATT_ENGINE,
            evidence = AthleteArchetypeEvidence(
                earlyMorningPct = 24,
                elevationMetersPerKm = 11.2,
                explorerPct = 41,
                winterPct = 28,
                ritualPct = 59,
                longestWorkoutKm = 152.4,
                mechanicalKwh = 48.2,
                powerTrackedWorkoutsCount = 142,
                totalWorkouts = 218,
                totalDistanceKm = 8_420.6
            )
        ),
        hiddenGems = SportingHiddenGems(
            pedalRevolutions = 1_125_400L,
            cadenceTrackedRidesCount = 156,
            estimatedHeartbeats = 2_890_000L,
            hrTrackedWorkoutsCount = 204,
            mechanicalKwh = 48.2,
            mechanicalKj = 173_520.0,
            powerTrackedWorkoutsCount = 142,
            ebikeKmEquivalent = 4_820.0,
            espressosEquivalent = 1_928,
            phoneChargesEquivalent = 3_213,
            mostActiveHourStart = 6,
            mostActiveDayOfWeek = 6,
            ritualWorkoutsCount = 129,
            explorerWorkoutsCount = 89,
            ritualPercentage = 59,
            recurringRoutesCount = 9
        ),
        milestones = listOf(
            SportingMilestone("first_workout", "", "First Recorded Workout", "02 Jan 2026", "32.5 km", 101L),
            SportingMilestone("longest_workout", "", "Longest Single Workout", "Alps Gran Fondo", "152.4 km", 202L),
            SportingMilestone("highest_climb", "", "Highest Single Climb", "Passo Stelvio", "2,180 m", 303L)
        ),
        achievements = listOf(
            SportingAchievement(
                id = "century_rider",
                emoji = "",
                name = "Century Rider",
                subtitle = "100 km+",
                isUnlocked = true,
                storyTitle = "Century Rider — Unlocked!",
                storyText = "Conquered a 152.4 km ride.",
                workoutId = 202L,
                badgeType = SportingBadgeType.CENTURY_RIDER,
                progressFraction = 1f
            ),
            SportingAchievement(
                id = "everest_club",
                emoji = "",
                name = "Everest Club",
                subtitle = "10× Mt. Everest",
                isUnlocked = true,
                storyTitle = "Mount Everest Club — Unlocked!",
                storyText = "Accumulated 94,200 m of climbing.",
                badgeType = SportingBadgeType.EVEREST_CLUB,
                progressFraction = 1f,
                tierLevel = 3,
                maxTierLevel = 6,
                tierBadgeLabel = "Tier 3/6",
                nextTierTitle = "25× Mt. Everest",
                nextTierProgressFraction = 0.04f,
                nextTierProgressLabel = "4% · 127,000 m to go"
            ),
            SportingAchievement(
                id = "human_power_plant",
                emoji = "",
                name = "Human Power Plant",
                subtitle = "60 kWh Club",
                isUnlocked = false,
                storyTitle = "Human Power Plant",
                storyText = "Progress: 80% · 11.8 kWh to go.",
                badgeType = SportingBadgeType.HUMAN_POWER_PLANT,
                progressFraction = 0.80f,
                progressLabel = "80% · 11.8 kWh to go"
            ),
            SportingAchievement(
                id = "local_legend",
                emoji = "",
                name = "Route Master",
                subtitle = "10+ Loops",
                isUnlocked = true,
                storyTitle = "Route Master — Unlocked!",
                storyText = "Conquered your signature route loops over 10 times.",
                badgeType = SportingBadgeType.LOCAL_LEGEND,
                progressFraction = 1f,
                tierLevel = 1,
                maxTierLevel = 5,
                tierBadgeLabel = "Tier 1/5",
                nextTierTitle = "25+ Loops",
                nextTierProgressFraction = 0.4f,
                nextTierProgressLabel = "40% · 9 loops to go"
            )
        ),
        monthlyDistanceKm = listOf(
            320.0, 410.0, 640.0, 790.0, 950.0, 1_080.0,
            1_290.6, 1_110.0, 780.0, 520.0, 310.0, 220.0
        ),
        visualCharts = SportingVisualChartsData(
            rhythm = SportingRhythmSeries(
                isMonthly = true,
                buckets = listOf(
                    320.0, 410.0, 640.0, 790.0, 950.0, 1_080.0,
                    1_290.6, 1_110.0, 780.0, 520.0, 310.0, 220.0
                ).mapIndexed { i, km ->
                    SportingRhythmBucket(
                        key = i + 1,
                        isMonthly = true,
                        distanceKm = km,
                        activeHours = km / 25.0,
                        workoutCount = (km / 40.0).toInt().coerceAtLeast(4)
                    )
                }
            )
        ),
        firstWorkoutDateFormatted = "02 Jan 2026",
        daysSinceFirstWorkout = 338L,
        isLoading = false
    )

    private fun assertBlueDominant(label: String, color: Color) {
        assertTrue(
            "$label must be blue-dominant (blue=${color.blue} > red=${color.red}), not orange/amber",
            color.blue > color.red
        )
        assertTrue(
            "$label must not be warm orange/amber (blue=${color.blue} >= green=${color.green} * 0.9)",
            color.blue >= color.green * 0.9f
        )
    }

    private fun assertNonOrangePowerAccent(label: String, color: Color) {
        assertTrue(
            "$label must be non-orange (blue=${color.blue} > green=${color.green})",
            color.blue > color.green
        )
        assertTrue(
            "$label must be violet/indigo-dominant (blue=${color.blue} >= red=${color.red})",
            color.blue >= color.red
        )
    }

    @Tst("TST-SPT-012")
    @Test
    fun testSportingJourneyPalette_blueBrandIdentityNonOrangeAndWcagContrastAcrossAllThemes() {
        val cases = listOf(
            "Light" to TTColor.resolveSportingJourneyPalette(LightColorScheme),
            "Dark" to TTColor.resolveSportingJourneyPalette(DarkColorScheme),
            "AMOLED" to TTColor.resolveSportingJourneyPalette(AmoledDarkColorScheme)
        )

        assertEquals("Light accent must align with LightPrimary (#1464F4)", LightPrimary, cases[0].second.accent)

        for ((themeName, p) in cases) {
            assertBlueDominant("$themeName.accent", p.accent)
            assertBlueDominant("$themeName.accentContainer", p.accentContainer)
            assertNonOrangePowerAccent("$themeName.powerAccent", p.powerAccent)

            val distinctSemanticHues = setOf(
                p.accent,
                p.biologicalAccent,
                p.powerAccent,
                p.circadianAccent,
                p.explorerAccent
            )
            assertEquals("$themeName must keep all 5 brand & semantic data-viz hues distinct", 5, distinctSemanticHues.size)

            val crAccentHero = TTColor.calculateContrastRatio(p.accent, p.heroSurface)
            val crAccentCard = TTColor.calculateContrastRatio(p.accent, p.cardSurface)
            val crOnContainer = TTColor.calculateContrastRatio(p.onAccentContainer, p.accentContainer)
            assertTrue("$themeName accent on heroSurface ($crAccentHero) must be >= 4.5:1", crAccentHero >= 4.5)
            assertTrue("$themeName accent on cardSurface ($crAccentCard) must be >= 4.5:1", crAccentCard >= 4.5)
            assertTrue("$themeName onAccentContainer on accentContainer ($crOnContainer) must be >= 7.0:1", crOnContainer >= 7.0)

            for ((role, color) in listOf(
                "biologicalAccent" to p.biologicalAccent,
                "powerAccent" to p.powerAccent,
                "circadianAccent" to p.circadianAccent,
                "explorerAccent" to p.explorerAccent
            )) {
                val cr = TTColor.calculateContrastRatio(color, p.cardSurface)
                assertTrue("$themeName.$role on cardSurface ($cr) must be >= 4.5:1 WCAG AA", cr >= 4.5)
            }
        }

        // Verify AthletePassportShareCard centralized blue tokens
        assertBlueDominant("JourneyPassportAccent", TTColor.JourneyPassportAccent)
        assertBlueDominant("JourneyPassportBorder", TTColor.JourneyPassportBorder)
        assertBlueDominant("JourneyPassportButtonContainer", TTColor.JourneyPassportButtonContainer)
        val crPassportAccent = TTColor.calculateContrastRatio(TTColor.JourneyPassportAccent, TTColor.VaultPassportBgStart)
        val crPassportButton = TTColor.calculateContrastRatio(
            TTColor.JourneyPassportButtonContent,
            TTColor.JourneyPassportButtonContainer
        )
        assertTrue("JourneyPassportAccent on VaultPassportBgStart ($crPassportAccent) must be >= 7.0:1", crPassportAccent >= 7.0)
        assertTrue("JourneyPassportButtonContent on ButtonContainer ($crPassportButton) must be >= 4.5:1", crPassportButton >= 4.5)
    }

    @Tst("TST-SPT-012")
    @Test
    fun testShareCardRenderer_rendersBlueIdentityAndTrainingReviewTitleFor2026() {
        val baseContext: Context = ApplicationProvider.getApplicationContext()
        val deContext = StressLocaleComposeTestHelper.createLocalizedContext(baseContext, "de", fontScale = 1.0f)

        val enYearTitle = baseContext.getString(R.string.sporting_journey_card_year_title, 2026)
        val deYearTitle = deContext.getString(R.string.sporting_journey_card_year_title, 2026)
        assertEquals("2026 Training Review", enYearTitle)
        assertEquals("Trainingsrückblick 2026", deYearTitle)
        assertFalse(enYearTitle.contains("Year in Sport", ignoreCase = true))
        assertFalse(deYearTitle.contains("Sportjahr", ignoreCase = true))

        val data = sample2026Data()
        val darkBitmap = SportingJourneyCardRenderer.renderBitmapSync(
            context = baseContext,
            data = data,
            tier = SupporterTier.GOLD,
            theme = PassportCardTheme.DARK_OBSIDIAN,
            isImperial = false,
            locale = Locale.US
        )
        val lightDeBitmap = SportingJourneyCardRenderer.renderBitmapSync(
            context = deContext,
            data = data,
            tier = SupporterTier.PIONEER,
            theme = PassportCardTheme.CLEAN_LIGHT,
            isImperial = false,
            locale = Locale.GERMANY
        )

        val darkPalette = TTColor.resolveSportingJourneyPalette(
            darkColorScheme(surface = DarkSurface, background = DarkBackground)
        )
        val lightPalette = TTColor.resolveSportingJourneyPalette(
            lightColorScheme(surface = LightSurface, background = LightBackground)
        )

        // Equator bar center sits at y = 527; x = 130 is inside the 21% filled segment
        val darkFillPixel = darkBitmap.getPixel(130, 527)
        val lightFillPixel = lightDeBitmap.getPixel(130, 527)
        assertEquals("Dark Share Card Equator fill must match blue dark accent", darkPalette.accent.toArgb(), darkFillPixel)
        assertEquals("Light Share Card Equator fill must match blue light accent", lightPalette.accent.toArgb(), lightFillPixel)
        assertTrue(
            "Dark Share Card Equator fill pixel must be blue-dominant (B > R)",
            AndroidColor.blue(darkFillPixel) > AndroidColor.red(darkFillPixel)
        )
        assertTrue(
            "Light Share Card Equator fill pixel must be blue-dominant (B > R)",
            AndroidColor.blue(lightFillPixel) > AndroidColor.red(lightFillPixel)
        )

        GoldenScreenshotOutput.saveBitmapPng(
            darkBitmap,
            "$screenshotDir/06_share_card_2026_en_dark_1080x1350.png"
        )
        GoldenScreenshotOutput.saveBitmapPng(
            lightDeBitmap,
            "$screenshotDir/07_share_card_2026_de_light_1080x1350.png"
        )
    }

    @Tst("TST-SPT-012")
    @Test
    fun testSportingJourneyScreen_lightThemeRendersBlueIdentityAndPassport() {
        val data = sample2026Data()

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
                    isImperial = false
                )
            }
        }
        composeRule.onNodeWithText("Your 2026 Training Review").assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/01_journey_en_light_360dp.png"
        )
        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("passport")
        composeRule.onNodeWithTag("sporting_journey_passport_card").assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/01b_journey_en_light_passport_360dp.png"
        )
    }

    @Tst("TST-SPT-012")
    @Test
    fun testSportingJourneyShareSheet_conciseDarkLightLabelsAndBlueAccent() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val data = sample2026Data()
        val previewBitmap = SportingJourneyCardRenderer.renderBitmapSync(
            context, data, SupporterTier.GOLD, PassportCardTheme.CLEAN_LIGHT, isImperial = false, locale = Locale.US
        )
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                AppBottomSheetContent(
                    title = stringResource(R.string.sporting_journey_share_preview_title),
                    onDismissRequest = {},
                    icon = Icons.Default.Share
                ) {
                    SportingJourneyShareSheetBody(
                        selectedTheme = PassportCardTheme.CLEAN_LIGHT,
                        previewBitmap = previewBitmap,
                        isExporting = false,
                        onSelectTheme = {},
                        onShareImage = {},
                        onShareText = {}
                    )
                }
            }
        }
        composeRule.onNodeWithText("Dark").assertIsDisplayed()
        composeRule.onNodeWithText("Light").assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/08_share_sheet_en_light_360dp.png"
        )
    }

    @Tst("TST-SPT-012")
    @Test
    fun testSportingJourneyScreen_darkThemeRendersCleanBlueIdentity() {
        val data = sample2026Data()

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                SportingJourneyScreenContent(
                    uiState = data,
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
        composeRule.onNodeWithText("Your 2026 Training Review").assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/02_journey_en_dark_360dp.png"
        )
        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("passport")
        composeRule.onNodeWithTag("sporting_journey_passport_card").assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/02b_journey_en_dark_passport_360dp.png"
        )
    }

    @Tst("TST-SPT-012")
    @Test
    fun testSportingJourneyScreen_amoledThemeRendersCleanBlueIdentity() {
        val data = sample2026Data()

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                SportingJourneyScreenContent(
                    uiState = data,
                    effectiveTier = SupporterTier.DIAMOND,
                    onNavigateBack = {},
                    onShareClick = {},
                    onSelectHorizon = {},
                    onSelectSport = {},
                    onWorkoutClick = {},
                    isImperial = false
                )
            }
        }
        composeRule.onNodeWithText("Your 2026 Training Review").assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/03_journey_en_amoled_360dp.png"
        )
    }

    @Tst("TST-SPT-012")
    @Test
    fun testStressLocalesDeAndPlAt130Percent_annualTrainingReviewZeroOverflow() {
        val baseContext: Context = ApplicationProvider.getApplicationContext()
        val data = sample2026Data()
        val originalLocale = Locale.getDefault()
        try {
            StressLocaleComposeTestHelper.runAcrossStressLocales(
                composeRule = composeRule,
                baseContext = baseContext,
                locales = listOf("de", "pl"),
                content = { localeTag, _ ->
                    Locale.setDefault(Locale.forLanguageTag(localeTag))
                    key(localeTag) {
                        ATrainingTrackerTheme(darkTheme = localeTag == "pl", amoled = false) {
                            SportingJourneyScreenContent(
                                uiState = data,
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
                    val expectedSubtitle = localizedContext.getString(R.string.sporting_journey_subtitle_year, 2026)
                    composeRule.onNodeWithText(expectedSubtitle).assertIsDisplayed()

                    val switcherBounds = composeRule.onNodeWithTag("sporting_journey_sport_switcher")
                        .getUnclippedBoundsInRoot()
                    StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = composeRule.onNodeWithTag("sporting_journey_sport_all"),
                        label = "$localeTag sport_all",
                        containerBounds = switcherBounds
                    )
                    StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = composeRule.onNodeWithTag("sporting_journey_sport_cycling"),
                        label = "$localeTag sport_cycling",
                        containerBounds = switcherBounds
                    )
                    StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = composeRule.onNodeWithTag("sporting_journey_sport_running"),
                        label = "$localeTag sport_running",
                        containerBounds = switcherBounds
                    )

                    val topPng = if (localeTag == "de") {
                        "04_journey_de_130pct_light_360dp.png"
                    } else {
                        "05_journey_pl_130pct_dark_360dp.png"
                    }
                    GoldenScreenshotOutput.saveBitmapPng(
                        composeRule.onRoot().captureToImage().asAndroidBitmap(),
                        "$screenshotDir/$topPng"
                    )

                    if (localeTag == "de") {
                        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("passport")
                        composeRule.onNodeWithTag("sporting_journey_passport_card").assertIsDisplayed()
                        GoldenScreenshotOutput.saveBitmapPng(
                            composeRule.onRoot().captureToImage().asAndroidBitmap(),
                            "$screenshotDir/04b_journey_de_130pct_passport_360dp.png"
                        )
                    }
                }
            )
        } finally {
            Locale.setDefault(originalLocale)
        }
    }
}
