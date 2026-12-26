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
import android.graphics.Color
import android.graphics.Rect
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.testing.Tst
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Robolectric Canvas rendering verification suite for [SportingJourneyCardRenderer]
 * (`REQ-SPT-006`, `TST-SPT-007`, `ATT-9842`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class SportingJourneyCardRendererTest {

    private val screenshotDir = "docs/engineering/test_evidence/tickets/ATT-9842/screenshots"

    private fun richJourneyData(
        horizon: SportingHorizon = SportingHorizon.AllTime,
        sportFilter: SportingSportFilter = SportingSportFilter.ALL,
        monthlyKm: List<Double> = listOf(
            820.0, 910.0, 1450.0, 1890.0, 2340.0, 2680.0,
            2950.0, 2710.0, 1980.0, 1340.0, 810.0, 649.4
        )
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
            mostActiveHourStart = 6,
            mostActiveDayOfWeek = 6,
            ritualWorkoutsCount = 1120,
            explorerWorkoutsCount = 657,
            ritualPercentage = 63,
            recurringRoutesCount = 24
        ),
        achievements = listOf(
            SportingAchievement("century_rider", "", "Century Rider", "", true, "", ""),
            SportingAchievement("everest_club", "", "Everest Club", "", true, "", ""),
            SportingAchievement("dawn_patrol", "", "Dawn Patrol", "", true, "", ""),
            SportingAchievement("million_cranks", "", "Million Cranks", "", true, "", ""),
            SportingAchievement("pioneer_athlete", "", "Pioneer", "", true, "", ""),
            SportingAchievement("local_legend", "", "Route Master", "", true, "", ""),
            SportingAchievement("human_power_plant", "", "Power Plant", "", true, "", ""),
            SportingAchievement("half_way_world", "", "Half World", "", false, "", "")
        ),
        monthlyDistanceKm = monthlyKm
    )

    private fun averageLuminance(pixel: Int): Double {
        val r = Color.red(pixel) / 255.0
        val g = Color.green(pixel) / 255.0
        val b = Color.blue(pixel) / 255.0
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    @Tst("TST-SPT-007")
    @Test
    fun testRenderBitmap_darkObsidianAndCleanLightProduceDistinct1080x1350Cards() {
        runBlocking {
            val context: Context = ApplicationProvider.getApplicationContext()
            val data = richJourneyData()

            val darkBitmap = SportingJourneyCardRenderer.renderBitmap(
                context = context,
                data = data,
                tier = SupporterTier.GOLD,
                theme = PassportCardTheme.DARK_OBSIDIAN,
                isImperial = false,
                locale = Locale.US
            )
            val lightBitmap = SportingJourneyCardRenderer.renderBitmap(
                context = context,
                data = data,
                tier = SupporterTier.PIONEER,
                theme = PassportCardTheme.CLEAN_LIGHT,
                isImperial = false,
                locale = Locale.US
            )

            assertEquals(1080, darkBitmap.width)
            assertEquals(1350, darkBitmap.height)
            assertEquals(1080, lightBitmap.width)
            assertEquals(1350, lightBitmap.height)

            val darkCornerLuma = averageLuminance(darkBitmap.getPixel(10, 10))
            val lightCornerLuma = averageLuminance(lightBitmap.getPixel(10, 10))
            assertTrue("Dark Obsidian background must be dark (luma < 0.2), was $darkCornerLuma", darkCornerLuma < 0.2)
            assertTrue("Clean Light background must be light (luma > 0.85), was $lightCornerLuma", lightCornerLuma > 0.85)
            assertFalse("Dark and Light cards must not be identical", darkBitmap.sameAs(lightBitmap))

            GoldenScreenshotOutput.saveBitmapPng(darkBitmap, "$screenshotDir/01_card_dark_obsidian_1080x1350.png")
            GoldenScreenshotOutput.saveBitmapPng(lightBitmap, "$screenshotDir/02_card_clean_light_1080x1350.png")
        }
    }

    @Tst("TST-SPT-007")
    @Test
    fun testRenderBitmap_yearInSportGermanLocaleAndImperialUnits() {
        val baseContext: Context = ApplicationProvider.getApplicationContext()
        val deContext = StressLocaleComposeTestHelper.createLocalizedContext(baseContext, "de", fontScale = 1.0f)
        val data = richJourneyData(
            horizon = SportingHorizon.Year(2026),
            sportFilter = SportingSportFilter.CYCLING
        )

        val bitmap = SportingJourneyCardRenderer.renderBitmapSync(
            context = deContext,
            data = data,
            tier = SupporterTier.DIAMOND,
            theme = PassportCardTheme.DARK_OBSIDIAN,
            isImperial = true,
            locale = Locale.GERMANY
        )

        assertEquals(1080, bitmap.width)
        assertEquals(1350, bitmap.height)
        GoldenScreenshotOutput.saveBitmapPng(bitmap, "$screenshotDir/03_card_year2026_de_imperial_1080x1350.png")
    }

    @Tst("TST-SPT-007")
    @Test
    fun testRenderBitmap_emptyOptionalMetricsAndCircadianFallbackNeverCrash() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val minimalData = SportingJourneyData(
            horizon = SportingHorizon.AllTime,
            sportFilter = SportingSportFilter.RUNNING,
            heroTotals = SportingHeroTotals(
                totalDistanceKm = 120.5,
                equatorPercentage = 0.3,
                totalWorkouts = 12,
                totalActiveHours = 11.4,
                nonstopDays = 0.5,
                totalElevationM = 1_240,
                everestMultiplier = 0.14,
                favoriteRoutesCount = 0
            ),
            athleteArchetype = null,
            hiddenGems = SportingHiddenGems(),
            achievements = emptyList(),
            monthlyDistanceKm = emptyList()
        )
        val circadianOnlyData = minimalData.copy(
            hiddenGems = SportingHiddenGems(
                mostActiveHourStart = 6,
                ritualWorkoutsCount = 8,
                explorerWorkoutsCount = 4,
                ritualPercentage = 67
            )
        )

        val minimalBitmap = SportingJourneyCardRenderer.renderBitmapSync(
            context = context,
            data = minimalData,
            tier = SupporterTier.FREE,
            theme = PassportCardTheme.CLEAN_LIGHT,
            isImperial = false,
            locale = Locale.US
        )
        val circadianBitmap = SportingJourneyCardRenderer.renderBitmapSync(
            context = context,
            data = circadianOnlyData,
            tier = SupporterTier.BRONZE,
            theme = PassportCardTheme.CLEAN_LIGHT,
            isImperial = false,
            locale = Locale.US
        )

        assertEquals(1080, minimalBitmap.width)
        assertEquals(1350, minimalBitmap.height)
        assertEquals(1080, circadianBitmap.width)
        assertEquals(1350, circadianBitmap.height)
        assertFalse(
            "Circadian fallback visual accent should differ from empty-optional card",
            minimalBitmap.sameAs(circadianBitmap)
        )
    }

    @Tst("TST-UI-2811.2")
    @Test
    fun testRenderBitmap_openSourceSmaragdTierRendersDistinctCard_tstUi2811_2() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val data = richJourneyData()
        val osBitmap = SportingJourneyCardRenderer.renderBitmapSync(
            context = context,
            data = data,
            tier = SupporterTier.OPEN_SOURCE,
            theme = PassportCardTheme.DARK_OBSIDIAN,
            isImperial = false,
            locale = Locale.US
        )
        val freeBitmap = SportingJourneyCardRenderer.renderBitmapSync(
            context = context,
            data = data,
            tier = SupporterTier.FREE,
            theme = PassportCardTheme.DARK_OBSIDIAN,
            isImperial = false,
            locale = Locale.US
        )
        assertEquals(1080, osBitmap.width)
        assertEquals(1350, osBitmap.height)
        assertFalse("OPEN_SOURCE Smaragd passport card must visually differ from FREE card", osBitmap.sameAs(freeBitmap))
    }

    @Tst("TST-SPT-014.1")
    @Test
    fun testDrawTierEmblem_mutatesDrawableWithoutMutatingSharedState_tstSpt014_1() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val resId = requireNotNull(resolveSupporterEmblemRes(SupporterTier.GOLD))
        val sharedDrawable = requireNotNull(ContextCompat.getDrawable(context, resId))
        val sentinelBounds = Rect(1, 2, 33, 44)
        sharedDrawable.bounds = sentinelBounds

        val rendered = SportingJourneyCardRenderer.renderBitmapSync(
            context = context,
            data = richJourneyData(),
            tier = SupporterTier.GOLD,
            theme = PassportCardTheme.DARK_OBSIDIAN,
            isImperial = false,
            locale = Locale.US
        )
        assertNotNull(rendered)
        assertEquals(
            "Rendering the tier emblem must mutate its drawable copy instead of mutating shared bounds",
            sentinelBounds,
            sharedDrawable.bounds
        )
        rendered.recycle()

        // Pre-cancelled coroutine must abort via CancellationException without leaking a bitmap
        runBlocking {
            val cancelled = Job().apply { cancel() }
            try {
                withContext(cancelled) {
                    SportingJourneyCardRenderer.renderBitmap(
                        context = context,
                        data = richJourneyData(),
                        tier = SupporterTier.GOLD,
                        theme = PassportCardTheme.CLEAN_LIGHT,
                        isImperial = false,
                        locale = Locale.US
                    )
                }
                fail("Pre-cancelled renderBitmap must throw CancellationException")
            } catch (_: CancellationException) {
                // Expected
            }
        }
    }
}
