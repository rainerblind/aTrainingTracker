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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.DarkBackground
import com.atrainingtracker.trainingtracker.ui.theme.DarkSurface
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import androidx.compose.material3.darkColorScheme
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

/**
 * Comprehensive unit, catalog, PNG share-card, and Compose UI verification suite for `ATT-10017`:
 * Around the World / To the Moon progressive tiers, multi-lap Equator progress bar parity,
 * maxed-out top-tier state, Metric/Imperial units, and Light/Dark/AMOLED/`de`/`pl` `360dp @ 1.3x`
 * ergonomics (`REQ-SPT-003`, `REQ-SPT-005`, `REQ-SPT-006`, `TST-SPT-011`, `Rule 8.5`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class SportingJourneyProgressiveTierTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val screenshotDir = "docs/engineering/test_evidence/tickets/ATT-10017/screenshots"

    private fun baseContext(): Context = ApplicationProvider.getApplicationContext()

    private fun localizedContext(locale: Locale): Context {
        val base = baseContext()
        val cfg = Configuration(base.resources.configuration).apply { setLocale(locale) }
        return base.createConfigurationContext(cfg)
    }

    private fun veteranInput(
        locale: Locale = Locale.US,
        isImperial: Boolean = false,
        totalDistanceKm: Double = 45_685.5, // 114.0% Equator -> Tier 2 "Around the World"
        totalElevationM: Int = 285_450, // 32.3x Everest -> Tier 4 "25x Mt. Everest"
        totalRevolutions: Long = 14_500_000L, // Tier 3 "10M+"
        mechanicalKwh: Double = 360.0, // Tier 3 "300 kWh"
        daysSinceFirst: Long = 5_600L, // Tier 5 "15+ yr" (MAXED)
        earlyMorningStarts: Int = 140, // Tier 4 "100+ Starts"
        longestStreakWeeks: Int = 60, // Tier 3 "52+ wk"
        ritualCount: Int = 115, // Tier 4 "100+ Loops"
        recurringRoutesCount: Int = 12,
        raceCount: Int = 12, // Tier 3 "10+ Races"
        podiumCount: Int = 6, // Tier 2 "5+ Podiums"
        epicCount: Int = 50 // Tier 5 "50+ Epics" (MAXED)
    ): BadgeEvaluationInput = BadgeEvaluationInput(
        sportFilter = SportingSportFilter.ALL,
        totalDistanceKm = totalDistanceKm,
        totalElevationM = totalElevationM,
        everestMultiplier = SportingJourneyCalculator.calculateEverestMultiplier(totalElevationM.toDouble()),
        earlyMorningStarts = earlyMorningStarts,
        totalRevolutions = totalRevolutions,
        daysSinceFirst = daysSinceFirst,
        recurringRoutesCount = recurringRoutesCount,
        ritualCount = ritualCount,
        mechanicalKwh = mechanicalKwh,
        totalMechanicalKj = mechanicalKwh * 3600.0,
        bikeStats = BikeBadgeStats(
            bikeWorkoutsCount = 1_200,
            longestBikeKm = 212.4,
            longestBikeName = "Black Forest Gran Fondo",
            longestBikeWorkoutId = 101L
        ),
        runStats = RunBadgeStats(
            runWorkoutsCount = 350,
            longestRunKm = 42.4,
            longestRunName = "Autumn Marathon",
            longestRunWorkoutId = 102L
        ),
        longestStreakWeeks = longestStreakWeeks,
        raceStats = RaceBadgeStats(
            raceCount = raceCount,
            latestRaceName = "City Half Marathon",
            latestRaceWorkoutId = 201L,
            podiumOrTopTenCount = podiumCount,
            bestPodiumName = "City Half Marathon",
            bestPodiumWorkoutId = 201L,
            bestPodiumPlacement = PodiumPlacement(PodiumPlacementKind.AGE_GROUP_PODIUM, 2)
        ),
        epicStats = EpicBadgeStats(
            epicCount = epicCount,
            standoutEpicName = "Transalp Day 5",
            standoutEpicDistanceKm = 185.0,
            standoutEpicWorkoutId = 301L
        ),
        isImperial = isImperial,
        locale = locale
    )

    @Tst("TST-SPT-011")
    @Test
    fun testEquatorLapProgress_boundariesAndVeteranMultiLap() {
        val zero = SportingJourneyTierCatalog.calculateEquatorLapProgress(0.0)
        assertFalse(zero.isMultiLap)
        assertEquals(0, zero.completedLaps)
        assertEquals(1, zero.nextLapTarget)
        assertEquals(0f, zero.currentLapFraction, 0.0001f)

        val negative = SportingJourneyTierCatalog.calculateEquatorLapProgress(-25.0)
        assertEquals(0.0, negative.totalPercentage, 0.0001)
        assertEquals(0, negative.completedLaps)
        assertEquals(0f, negative.currentLapFraction, 0.0001f)
        assertEquals(0, negative.currentLapPercent)

        val nan = SportingJourneyTierCatalog.calculateEquatorLapProgress(Double.NaN)
        assertEquals(0.0, nan.totalPercentage, 0.0001)
        assertEquals(0, nan.completedLaps)
        assertEquals(0f, nan.currentLapFraction, 0.0001f)
        assertEquals(0, nan.currentLapPercent)

        val subLap = SportingJourneyTierCatalog.calculateEquatorLapProgress(51.2)
        assertFalse(subLap.isMultiLap)
        assertEquals(0, subLap.completedLaps)
        assertEquals(0.512f, subLap.currentLapFraction, 0.001f)
        assertEquals(51, subLap.currentLapPercent)

        // Boundary just shy of 1x and 2x must clamp currentLapPercent to 99 (never false 100%)
        val almostOneLap = SportingJourneyTierCatalog.calculateEquatorLapProgress(99.9)
        assertFalse(almostOneLap.isMultiLap)
        assertEquals(0, almostOneLap.completedLaps)
        assertEquals(1, almostOneLap.nextLapTarget)
        assertEquals(0.999f, almostOneLap.currentLapFraction, 0.0005f)
        assertEquals(99, almostOneLap.currentLapPercent)

        val exactOneLap = SportingJourneyTierCatalog.calculateEquatorLapProgress(100.0)
        assertTrue(exactOneLap.isMultiLap)
        assertEquals(1, exactOneLap.completedLaps)
        assertEquals(2, exactOneLap.nextLapTarget)
        assertEquals(0f, exactOneLap.currentLapFraction, 0.0001f)
        assertEquals(0, exactOneLap.currentLapPercent)

        val veteran114 = SportingJourneyTierCatalog.calculateEquatorLapProgress(114.0)
        assertTrue(veteran114.isMultiLap)
        assertEquals(1, veteran114.completedLaps)
        assertEquals(2, veteran114.nextLapTarget)
        assertEquals(0.14f, veteran114.currentLapFraction, 0.001f)
        assertEquals(14, veteran114.currentLapPercent)

        val almostTwoLaps = SportingJourneyTierCatalog.calculateEquatorLapProgress(199.9)
        assertTrue(almostTwoLaps.isMultiLap)
        assertEquals(1, almostTwoLaps.completedLaps)
        assertEquals(2, almostTwoLaps.nextLapTarget)
        assertEquals(0.999f, almostTwoLaps.currentLapFraction, 0.0005f)
        assertEquals(99, almostTwoLaps.currentLapPercent)

        val exactTwoLaps = SportingJourneyTierCatalog.calculateEquatorLapProgress(200.0)
        assertTrue(exactTwoLaps.isMultiLap)
        assertEquals(2, exactTwoLaps.completedLaps)
        assertEquals(3, exactTwoLaps.nextLapTarget)
        assertEquals(0f, exactTwoLaps.currentLapFraction, 0.0001f)
        assertEquals(0, exactTwoLaps.currentLapPercent)

        val ultra275 = SportingJourneyTierCatalog.calculateEquatorLapProgress(275.5)
        assertEquals(2, ultra275.completedLaps)
        assertEquals(3, ultra275.nextLapTarget)
        assertEquals(0.755f, ultra275.currentLapFraction, 0.001f)
        assertEquals(76, ultra275.currentLapPercent)
    }

    @Tst("TST-SPT-011")
    @Test
    fun testRemainingSingularPlural_podiumsLoopsStartsRacesAndEpics() {
        val usCtx = localizedContext(Locale.US)
        val deCtx = localizedContext(Locale.GERMANY)

        // Singular (remaining == 1) across Podiums, Route Master loops, Dawn Patrol, Races, Epics
        val singularEn = SportingJourneyBadgeCatalog.buildAchievements(
            usCtx,
            veteranInput(podiumCount = 4, ritualCount = 24, earlyMorningStarts = 4, raceCount = 4, epicCount = 4)
        ).associateBy { it.badgeType }
        assertEquals("75% · 1 podium to go", singularEn.getValue(SportingBadgeType.PODIUM_TOP_TEN).nextTierProgressLabel)
        assertEquals("93% · 1 loop to go", singularEn.getValue(SportingBadgeType.LOCAL_LEGEND).nextTierProgressLabel)
        assertEquals("75% · 1 start to go", singularEn.getValue(SportingBadgeType.DAWN_PATROL).nextTierProgressLabel)
        assertEquals("75% · 1 race to go", singularEn.getValue(SportingBadgeType.RACE_COMPETITOR).nextTierProgressLabel)
        assertEquals("75% · 1 epic to go", singularEn.getValue(SportingBadgeType.EPIC_ADVENTURER).nextTierProgressLabel)

        val singularDe = SportingJourneyBadgeCatalog.buildAchievements(
            deCtx,
            veteranInput(
                locale = Locale.GERMANY,
                podiumCount = 4,
                ritualCount = 24,
                earlyMorningStarts = 4,
                raceCount = 4,
                epicCount = 4
            )
        ).associateBy { it.badgeType }
        assertTrue(singularDe.getValue(SportingBadgeType.PODIUM_TOP_TEN).nextTierProgressLabel.contains("1 Podium"))
        assertTrue(singularDe.getValue(SportingBadgeType.LOCAL_LEGEND).nextTierProgressLabel.contains("1 Runde"))

        // Plural (remaining > 1)
        val pluralEn = SportingJourneyBadgeCatalog.buildAchievements(
            usCtx,
            veteranInput(podiumCount = 3, ritualCount = 23, earlyMorningStarts = 3, raceCount = 3, epicCount = 3)
        ).associateBy { it.badgeType }
        assertEquals("50% · 2 podiums to go", pluralEn.getValue(SportingBadgeType.PODIUM_TOP_TEN).nextTierProgressLabel)
        assertEquals("87% · 2 loops to go", pluralEn.getValue(SportingBadgeType.LOCAL_LEGEND).nextTierProgressLabel)
        assertEquals("50% · 2 starts to go", pluralEn.getValue(SportingBadgeType.DAWN_PATROL).nextTierProgressLabel)
        assertEquals("50% · 2 races to go", pluralEn.getValue(SportingBadgeType.RACE_COMPETITOR).nextTierProgressLabel)
        assertEquals("50% · 2 epics to go", pluralEn.getValue(SportingBadgeType.EPIC_ADVENTURER).nextTierProgressLabel)

        val pluralDe = SportingJourneyBadgeCatalog.buildAchievements(
            deCtx,
            veteranInput(locale = Locale.GERMANY, podiumCount = 3, ritualCount = 23)
        ).associateBy { it.badgeType }
        assertTrue(pluralDe.getValue(SportingBadgeType.PODIUM_TOP_TEN).nextTierProgressLabel.contains("2 Podien"))
        assertTrue(pluralDe.getValue(SportingBadgeType.LOCAL_LEGEND).nextTierProgressLabel.contains("2 Runden"))
    }

    @Tst("TST-SPT-011")
    @Test
    fun testEquatorBadgePill_sanitizesNaNAndNegativeInHeroAndShareCard() {
        val usCtx = localizedContext(Locale.US)
        val zeroData = SportingJourneyData(
            heroTotals = SportingHeroTotals(totalDistanceKm = 0.0, equatorPercentage = 0.0)
        )
        val nanData = zeroData.copy(
            heroTotals = SportingHeroTotals(totalDistanceKm = 0.0, equatorPercentage = Double.NaN)
        )
        val negativeData = zeroData.copy(
            heroTotals = SportingHeroTotals(totalDistanceKm = 0.0, equatorPercentage = -42.5)
        )

        val zeroCard = SportingJourneyCardRenderer.renderBitmapSync(
            usCtx, zeroData, SupporterTier.GOLD, PassportCardTheme.DARK_OBSIDIAN, false, Locale.US
        )
        val nanCard = SportingJourneyCardRenderer.renderBitmapSync(
            usCtx, nanData, SupporterTier.GOLD, PassportCardTheme.DARK_OBSIDIAN, false, Locale.US
        )
        val negativeCard = SportingJourneyCardRenderer.renderBitmapSync(
            usCtx, negativeData, SupporterTier.GOLD, PassportCardTheme.DARK_OBSIDIAN, false, Locale.US
        )
        assertTrue("NaN equatorPercentage share card must sanitize identically to 0.0%", zeroCard.sameAs(nanCard))
        assertTrue("Negative equatorPercentage share card must sanitize identically to 0.0%", zeroCard.sameAs(negativeCard))

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        HeroTotalsCard(
                            totals = SportingHeroTotals(totalDistanceKm = 0.0, equatorPercentage = Double.NaN),
                            isImperial = false,
                            modifier = Modifier.testTag("hero_nan")
                        )
                        HeroTotalsCard(
                            totals = SportingHeroTotals(totalDistanceKm = 0.0, equatorPercentage = -42.5),
                            isImperial = false,
                            modifier = Modifier.testTag("hero_neg")
                        )
                    }
                }
            }
        }
        val badges = composeRule.onAllNodesWithTag("sporting_journey_equator_badge", useUnmergedTree = true)
        badges[0].assertIsDisplayed().assertTextEquals("0.0% of Equator")
        badges[1].assertIsDisplayed().assertTextEquals("0.0% of Equator")
        composeRule.onNodeWithTag("sporting_journey_equator_next_lap", useUnmergedTree = true).assertDoesNotExist()
    }

    @Tst("TST-SPT-011")
    @Test
    fun testWorldDistanceBadge_progressesFromHalfWorldThroughAroundWorldToMoonAndMaxOut() {
        val usCtx = localizedContext(Locale.US)
        val deCtx = localizedContext(Locale.GERMANY)

        // Tier 0 (locked): 10,018.75 km -> 50% toward Half-Way Around World
        val locked = SportingJourneyBadgeCatalog.buildAchievements(
            usCtx,
            veteranInput(totalDistanceKm = 10_018.75)
        ).first { it.badgeType == SportingBadgeType.HALF_WAY_WORLD }
        assertFalse(locked.isUnlocked)
        assertEquals(0, locked.tierLevel)
        assertEquals(6, locked.maxTierLevel)
        assertEquals("Half-Way Around World", locked.name)
        assertEquals(0.50f, locked.progressFraction, 0.005f)

        // Tier 1: 25,000 km -> Half-Way Around World unlocked, progressing toward Around the World
        val tier1 = SportingJourneyBadgeCatalog.buildAchievements(
            usCtx,
            veteranInput(totalDistanceKm = 25_000.0)
        ).first { it.badgeType == SportingBadgeType.HALF_WAY_WORLD }
        assertTrue(tier1.isUnlocked)
        assertFalse(tier1.isMaxTier)
        assertEquals(1, tier1.tierLevel)
        assertEquals("Half-Way Around World", tier1.name)
        assertEquals("Tier 1", tier1.tierBadgeLabel)
        assertEquals("Around the World", tier1.nextTierTitle)

        // Tier 2: 45,685.5 km (114.0% Equator) -> Around the World (DE: Einmal um die Welt), 14% toward 2x
        val tier2En = SportingJourneyBadgeCatalog.buildAchievements(
            usCtx,
            veteranInput(totalDistanceKm = 45_685.5)
        ).first { it.badgeType == SportingBadgeType.HALF_WAY_WORLD }
        assertTrue(tier2En.isUnlocked)
        assertEquals(2, tier2En.tierLevel)
        assertEquals("Around the World", tier2En.name)
        assertEquals("1× Equator", tier2En.subtitle)
        assertEquals("Tier 2", tier2En.tierBadgeLabel)
        assertEquals("2× Around the World", tier2En.nextTierTitle)
        assertEquals(0.14f, tier2En.nextTierProgressFraction, 0.005f)
        assertTrue(tier2En.nextTierProgressLabel.contains("14%"))

        val tier2De = SportingJourneyBadgeCatalog.buildAchievements(
            deCtx,
            veteranInput(locale = Locale.GERMANY, totalDistanceKm = 45_685.5)
        ).first { it.badgeType == SportingBadgeType.HALF_WAY_WORLD }
        assertEquals("Einmal um die Welt", tier2De.name)
        assertEquals("Stufe 2", tier2De.tierBadgeLabel)
        assertEquals("2× um die Welt", tier2De.nextTierTitle)

        // Tier 3..5: 2x, 3x, 5x Equator
        val tier3 = SportingJourneyBadgeCatalog.buildAchievements(
            usCtx,
            veteranInput(totalDistanceKm = 80_150.0)
        ).first { it.badgeType == SportingBadgeType.HALF_WAY_WORLD }
        assertEquals(3, tier3.tierLevel)
        assertEquals("2× Around the World", tier3.name)
        assertEquals("3× Around the World", tier3.nextTierTitle)
        assertEquals(0f, tier3.nextTierProgressFraction, 0.001f)

        val tier5 = SportingJourneyBadgeCatalog.buildAchievements(
            usCtx,
            veteranInput(totalDistanceKm = 200_375.0)
        ).first { it.badgeType == SportingBadgeType.HALF_WAY_WORLD }
        assertEquals(5, tier5.tierLevel)
        assertEquals("5× Around the World", tier5.name)
        assertEquals("To the Moon", tier5.nextTierTitle)

        // Tier 6 (MAX): 384,400 km -> To the Moon (Imperial: 238,855 mi)
        val moonMetric = SportingJourneyBadgeCatalog.buildAchievements(
            usCtx,
            veteranInput(totalDistanceKm = 384_400.0)
        ).first { it.badgeType == SportingBadgeType.HALF_WAY_WORLD }
        assertTrue(moonMetric.isUnlocked)
        assertTrue(moonMetric.isMaxTier)
        assertEquals(6, moonMetric.tierLevel)
        assertEquals("To the Moon", moonMetric.name)
        assertEquals("Max · Tier 6", moonMetric.tierBadgeLabel)
        assertEquals("", moonMetric.nextTierTitle)
        assertEquals("", moonMetric.nextTierProgressLabel)
        assertEquals("384,400 km", moonMetric.subtitle)

        val moonImperial = SportingJourneyBadgeCatalog.buildAchievements(
            usCtx,
            veteranInput(isImperial = true, totalDistanceKm = 384_400.0)
        ).first { it.badgeType == SportingBadgeType.HALF_WAY_WORLD }
        assertTrue("Imperial Moon subtitle must use miles, was: ${moonImperial.subtitle}", moonImperial.subtitle.endsWith(" mi"))
    }

    @Tst("TST-SPT-011")
    @Test
    fun testAllElevenCumulativeBadges_multiTierProgressionZeroCardSprawlAndTier1Preservation() {
        val usCtx = localizedContext(Locale.US)
        val badges = SportingJourneyBadgeCatalog.buildAchievements(usCtx, veteranInput())

        // Zero card sprawl: strictly 1 card per badge category (14 unique types for mixed cyclist+runner)
        assertEquals(14, badges.size)
        assertEquals(14, badges.map { it.badgeType }.toSet().size)

        val byType = badges.associateBy { it.badgeType }

        // Single-session badges remain single-tier (maxTierLevel == 1)
        assertEquals(1, byType.getValue(SportingBadgeType.CENTURY_RIDER).maxTierLevel)
        assertEquals(1, byType.getValue(SportingBadgeType.HALF_MARATHON_FINISHER).maxTierLevel)
        assertEquals(1, byType.getValue(SportingBadgeType.MARATHON_FINISHER).maxTierLevel)

        // Verify all 11 cumulative categories report exact tiers and next targets
        val everest = byType.getValue(SportingBadgeType.EVEREST_CLUB)
        assertEquals(4, everest.tierLevel) // 285,450 m -> 25x Everest (Tier 4/6)
        assertEquals(6, everest.maxTierLevel)
        assertEquals("25× Mt. Everest", everest.subtitle)
        assertEquals("50× Mt. Everest", everest.nextTierTitle)
        assertFalse(everest.isMaxTier)

        val cranks = byType.getValue(SportingBadgeType.MILLION_CRANKS)
        assertEquals(3, cranks.tierLevel) // 14.5M -> 10M+ (Tier 3/5)
        assertEquals("10M+ Revolutions", cranks.subtitle)
        assertEquals("25M+ Revolutions", cranks.nextTierTitle)

        val power = byType.getValue(SportingBadgeType.HUMAN_POWER_PLANT)
        assertEquals(3, power.tierLevel) // 360 kWh -> 300 kWh (Tier 3/5)
        assertEquals("300 kWh", power.subtitle)
        assertEquals("600 kWh", power.nextTierTitle)

        val pioneer = byType.getValue(SportingBadgeType.PIONEER_ATHLETE)
        assertEquals(5, pioneer.tierLevel) // 5,600 d -> 15+ yr (Max · Tier 5)
        assertTrue(pioneer.isMaxTier)
        assertEquals("Max · Tier 5", pioneer.tierBadgeLabel)

        val dawn = byType.getValue(SportingBadgeType.DAWN_PATROL)
        assertEquals(4, dawn.tierLevel) // 140 -> 100+ Starts (Tier 4/6)
        assertEquals(6, dawn.maxTierLevel)
        assertEquals("250+ Starts", dawn.nextTierTitle)

        val streak = byType.getValue(SportingBadgeType.CONSISTENCY_STREAK)
        assertEquals(3, streak.tierLevel) // 60 wk -> 52+ wk (Tier 3/4)
        assertEquals(4, streak.maxTierLevel)
        assertEquals("104+ wk", streak.nextTierTitle)

        val routeMaster = byType.getValue(SportingBadgeType.LOCAL_LEGEND)
        assertEquals(4, routeMaster.tierLevel) // 115 loops -> 100+ Loops (Tier 4/5)
        assertEquals("250+ Loops", routeMaster.nextTierTitle)

        val races = byType.getValue(SportingBadgeType.RACE_COMPETITOR)
        assertEquals(3, races.tierLevel) // 12 -> 10+ Races (Tier 3/5)
        assertEquals("25+ Races", races.nextTierTitle)

        val podiums = byType.getValue(SportingBadgeType.PODIUM_TOP_TEN)
        assertEquals(2, podiums.tierLevel) // 6 -> 5+ Podiums (Tier 2/5)
        assertEquals("10+ Podiums", podiums.nextTierTitle)

        val epics = byType.getValue(SportingBadgeType.EPIC_ADVENTURER)
        assertEquals(5, epics.tierLevel) // 50 -> 50+ Epics (Max · Tier 5)
        assertTrue(epics.isMaxTier)
        assertEquals("Max · Tier 5", epics.tierBadgeLabel)

        // Preserve Tier-1 Dawn Patrol >= 1 start and Route Master >= 5 clusters compatibility
        val tier1Compat = SportingJourneyBadgeCatalog.buildAchievements(
            usCtx,
            veteranInput(earlyMorningStarts = 1, recurringRoutesCount = 5, ritualCount = 8)
        ).associateBy { it.badgeType }
        assertTrue(tier1Compat.getValue(SportingBadgeType.DAWN_PATROL).isUnlocked)
        assertEquals(1, tier1Compat.getValue(SportingBadgeType.DAWN_PATROL).tierLevel)
        assertTrue(tier1Compat.getValue(SportingBadgeType.LOCAL_LEGEND).isUnlocked)
        assertEquals(1, tier1Compat.getValue(SportingBadgeType.LOCAL_LEGEND).tierLevel)
    }

    @Tst("TST-SPT-011")
    @Test
    fun testShareCardRenderer_veteran114PercentEquatorRendersFractionalLap2BarNotClampedAt100() {
        val usCtx = localizedContext(Locale.US)
        val deCtx = localizedContext(Locale.GERMANY)
        val veteranBadges = SportingJourneyBadgeCatalog.buildAchievements(usCtx, veteranInput())

        val veteranData = SportingJourneyData(
            horizon = SportingHorizon.AllTime,
            sportFilter = SportingSportFilter.ALL,
            availableYears = (2026 downTo 2012).toList(),
            heroTotals = SportingHeroTotals(
                totalDistanceKm = 45_685.5,
                equatorPercentage = 114.0,
                totalWorkouts = 2_410,
                totalActiveHours = 2_180.0,
                nonstopDays = 90.8,
                totalElevationM = 285_450,
                everestMultiplier = 32.3,
                favoriteRoutesCount = 12
            ),
            athleteArchetype = AthleteArchetype(
                id = AthleteArchetypeId.DAWN_CLIMBER,
                evidence = AthleteArchetypeEvidence(
                    earlyMorningPct = 34,
                    elevationMetersPerKm = 13.9,
                    explorerPct = 37,
                    winterPct = 31,
                    ritualPct = 63,
                    longestWorkoutKm = 212.4,
                    mechanicalKwh = 360.0,
                    powerTrackedWorkoutsCount = 820,
                    totalWorkouts = 2_410,
                    totalDistanceKm = 45_685.5
                )
            ),
            hiddenGems = SportingHiddenGems(
                mostActiveHourStart = 6,
                ritualWorkoutsCount = 1_518,
                explorerWorkoutsCount = 892,
                ritualPercentage = 63,
                recurringRoutesCount = 12
            ),
            achievements = veteranBadges,
            monthlyDistanceKm = listOf(
                2_100.0, 2_400.0, 3_600.0, 4_200.0, 5_100.0, 5_600.0,
                5_900.0, 5_200.0, 4_400.0, 3_200.0, 2_200.0, 1_785.5
            )
        )

        val darkBitmap = SportingJourneyCardRenderer.renderBitmapSync(
            context = usCtx,
            data = veteranData,
            tier = SupporterTier.PIONEER,
            theme = PassportCardTheme.DARK_OBSIDIAN,
            isImperial = false,
            locale = Locale.US
        )
        assertEquals(SportingJourneyCardRenderer.CARD_WIDTH, darkBitmap.width)
        assertEquals(SportingJourneyCardRenderer.CARD_HEIGHT, darkBitmap.height)

        // Hero progress bar sits at y = HERO_TOP_Y (282) + HERO_HEIGHT (286) - HERO_INNER_PAD (32) - PROGRESS_HEIGHT/2 (9) = 527
        // Inner bar spans x = CONTENT_MARGIN (72) + HERO_INNER_PAD (32) = 104 .. 104 + 872 = 976
        // At 14% fill, x = 130 (~3%) must be accent gold, while x = 540 (50%) must be unfilled progressTrack!
        val darkPalette = TTColor.resolveSportingJourneyPalette(
            darkColorScheme(surface = DarkSurface, background = DarkBackground)
        )
        val barCenterY = 527
        assertEquals(
            "Filled start of Lap 2 bar (~3%) must render in accent color",
            darkPalette.accent.toArgb(),
            darkBitmap.getPixel(130, barCenterY)
        )
        assertEquals(
            "Midpoint of Lap 2 bar (50% > 14%) must render progressTrack, NOT clamped solid accent",
            darkPalette.progressTrack.toArgb(),
            darkBitmap.getPixel(540, barCenterY)
        )

        val lightDeBitmap = SportingJourneyCardRenderer.renderBitmapSync(
            context = deCtx,
            data = veteranData,
            tier = SupporterTier.GOLD,
            theme = PassportCardTheme.CLEAN_LIGHT,
            isImperial = false,
            locale = Locale.GERMANY
        )
        assertEquals(SportingJourneyCardRenderer.CARD_WIDTH, lightDeBitmap.width)

        GoldenScreenshotOutput.saveBitmapPng(
            darkBitmap,
            "$screenshotDir/06_share_card_veteran_114pct_dark_1080x1350.png"
        )
        GoldenScreenshotOutput.saveBitmapPng(
            lightDeBitmap,
            "$screenshotDir/07_share_card_veteran_114pct_de_light_1080x1350.png"
        )
    }

    @Tst("TST-SPT-011")
    @Test
    fun testVeteranHeroAndMultiTierGallery_lightThemeFractionalBarAndDetailTransitions() {
        val usCtx = localizedContext(Locale.US)
        val badges = SportingJourneyBadgeCatalog.buildAchievements(usCtx, veteranInput())
        val heroTotals = SportingHeroTotals(
            totalDistanceKm = 45_685.5,
            equatorPercentage = 114.0,
            totalWorkouts = 2_410,
            totalActiveHours = 2_180.0,
            nonstopDays = 90.8,
            totalElevationM = 285_450,
            everestMultiplier = 32.3,
            favoriteRoutesCount = 12
        )

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        HeroTotalsCard(totals = heroTotals, isImperial = false)
                        AchievementRoomSection(achievements = badges, onWorkoutClick = {})
                    }
                }
            }
        }

        // Verify Multi-Lap Equator Progress Bar semantics (14% along Lap 2, NOT 100%)
        composeRule.onNodeWithTag("sporting_journey_equator_label", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals("1× Equator")
        composeRule.onNodeWithTag("sporting_journey_equator_badge", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals("114.0% of Equator")
        composeRule.onNodeWithTag("sporting_journey_equator_next_lap", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals("14% toward 2× Equator")
        val barSemantics = composeRule.onNodeWithTag("sporting_journey_equator_bar", useUnmergedTree = true)
            .fetchSemanticsNode()
        val barProgress: ProgressBarRangeInfo? = barSemantics.config.getOrElseNullable(
            SemanticsProperties.ProgressBarRangeInfo
        ) { null }
        assertNotNull("Equator bar must publish ProgressBarRangeInfo", barProgress)
        assertEquals(0.14f, barProgress!!.current, 0.005f)

        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/01_veteran_hero_and_gallery_en_light_360dp.png"
        )

        // Tap unlocked Around the World (Tier 2) -> shows next-tier ring (14%) and detail progress without '/Y'
        composeRule.onNodeWithTag("trophy_card_half_way_world").performScrollTo().performClick()
        composeRule.onNodeWithTag("trophy_tier_pill_half_way_world", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals("Tier 2")
        val worldRing = composeRule.onNodeWithTag("trophy_next_tier_ring_half_way_world", useUnmergedTree = true)
            .fetchSemanticsNode()
        val worldProgress = worldRing.config.getOrElseNullable(SemanticsProperties.ProgressBarRangeInfo) { null }
        assertNotNull(worldProgress)
        assertEquals(0.14f, worldProgress!!.current, 0.005f)

        composeRule.onNodeWithTag("trophy_detail_next_tier", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("trophy_detail_next_tier_title", useUnmergedTree = true).assertIsDisplayed()

        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/01b_veteran_around_world_detail_en_light_360dp.png"
        )

        // Tap maxed-out Pioneer (Max · Tier 5) -> shows Highest tier mastered and hides next-tier block
        composeRule.onNodeWithTag("trophy_card_pioneer_athlete").performScrollTo().performClick()
        composeRule.onNodeWithTag("trophy_tier_pill_pioneer_athlete", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals("Max · Tier 5")
        composeRule.onNodeWithTag("trophy_detail_max_tier", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Highest tier mastered", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("trophy_detail_next_tier", useUnmergedTree = true).assertDoesNotExist()
    }

    @Tst("TST-SPT-011")
    @Test
    fun testVeteranHeroAndMultiTierGallery_darkAndAmoledImperialThemes() {
        val usCtx = localizedContext(Locale.US)
        val badges = SportingJourneyBadgeCatalog.buildAchievements(
            usCtx,
            veteranInput(isImperial = false, totalDistanceKm = 384_400.0) // Moon max tier!
        )
        val heroTotals = SportingHeroTotals(
            totalDistanceKm = 94_176.25, // 235.0% Equator -> 2x Equator, 35% toward 3x
            equatorPercentage = 235.0,
            totalWorkouts = 3_120,
            totalActiveHours = 3_420.0,
            nonstopDays = 142.5,
            totalElevationM = 450_000,
            everestMultiplier = 50.9,
            favoriteRoutesCount = 24
        )

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        HeroTotalsCard(totals = heroTotals, isImperial = false)
                        AchievementRoomSection(achievements = badges, onWorkoutClick = {})
                    }
                }
            }
        }
        composeRule.onNodeWithText("2× Equator", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("35% toward 3× Equator", useUnmergedTree = true).assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/02_veteran_hero_and_gallery_en_dark_360dp.png"
        )
    }

    @Tst("TST-SPT-011")
    @Test
    fun testVeteranHeroAndMultiTierGallery_amoledImperialCapturesCleanly() {
        val usCtx = localizedContext(Locale.US)
        val badges = SportingJourneyBadgeCatalog.buildAchievements(
            usCtx,
            veteranInput(isImperial = true, totalDistanceKm = 45_685.5)
        )
        val heroTotals = SportingHeroTotals(
            totalDistanceKm = 45_685.5,
            equatorPercentage = 114.0,
            totalWorkouts = 2_410,
            totalActiveHours = 2_180.0,
            nonstopDays = 90.8,
            totalElevationM = 285_450,
            everestMultiplier = 32.3,
            favoriteRoutesCount = 12
        )

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        HeroTotalsCard(totals = heroTotals, isImperial = true)
                        AchievementRoomSection(achievements = badges, onWorkoutClick = {})
                    }
                }
            }
        }
        composeRule.onNodeWithTag("trophy_card_half_way_world").performScrollTo().performClick()
        composeRule.onNodeWithTag("trophy_detail_next_tier", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/03_veteran_gallery_en_amoled_imperial_360dp.png"
        )
    }

    @Tst("TST-SPT-011")
    @Test
    fun testStressLocalesDeAndPlAt130Percent_multiLapHeroAndMultiTierGalleryZeroOverflow() {
        val base = baseContext()
        val originalLocale = Locale.getDefault()
        val heroTotals = SportingHeroTotals(
            totalDistanceKm = 45_685.5,
            equatorPercentage = 114.0,
            totalWorkouts = 2_410,
            totalActiveHours = 2_180.0,
            nonstopDays = 90.8,
            totalElevationM = 285_450,
            everestMultiplier = 32.3,
            favoriteRoutesCount = 12
        )
        try {
            StressLocaleComposeTestHelper.runAcrossStressLocales(
                composeRule = composeRule,
                baseContext = base,
                locales = listOf("de", "pl"),
                content = { localeTag, locCtx ->
                    val locale = Locale.forLanguageTag(localeTag)
                    Locale.setDefault(locale)
                    val badges = SportingJourneyBadgeCatalog.buildAchievements(
                        locCtx,
                        veteranInput(locale = locale, totalDistanceKm = 45_685.5)
                    )
                    key(localeTag) {
                        ATrainingTrackerTheme(darkTheme = localeTag == "pl", amoled = false) {
                            Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .verticalScroll(rememberScrollState())
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    HeroTotalsCard(totals = heroTotals, isImperial = false)
                                    AchievementRoomSection(achievements = badges, onWorkoutClick = {})
                                }
                            }
                        }
                    }
                },
                verify = { localeTag, _ ->
                    val heroBounds = composeRule.onNodeWithTag("sporting_journey_hero_card").getUnclippedBoundsInRoot()
                    assertTrue(
                        "[$localeTag] Hero card must fit within 360.dp width, was ${heroBounds.right}",
                        heroBounds.right <= 360.dp + 1.dp
                    )
                    composeRule.onNodeWithTag("sporting_journey_equator_next_lap", useUnmergedTree = true)
                        .assertIsDisplayed()

                    val topFile = if (localeTag == "de") {
                        "04_veteran_de_130pct_light_360dp.png"
                    } else {
                        "05_veteran_pl_130pct_dark_360dp.png"
                    }
                    GoldenScreenshotOutput.saveBitmapPng(
                        composeRule.onRoot().captureToImage().asAndroidBitmap(),
                        "$screenshotDir/$topFile"
                    )

                    composeRule.onNodeWithTag("trophy_card_half_way_world").performScrollTo().performClick()
                    val cardBounds = composeRule.onNodeWithTag("trophy_card_half_way_world").getUnclippedBoundsInRoot()
                    val titleBounds = composeRule.onNodeWithTag("trophy_title_half_way_world", useUnmergedTree = true)
                        .assertIsDisplayed()
                        .getUnclippedBoundsInRoot()
                    assertTrue(
                        "[$localeTag] World title must stay within card bounds",
                        titleBounds.left >= cardBounds.left && titleBounds.right <= cardBounds.right
                    )
                    val expectedTierPill = if (localeTag == "de") "Stufe 2" else "Poz. 2"
                    val pillBounds = composeRule.onNodeWithTag("trophy_tier_pill_half_way_world", useUnmergedTree = true)
                        .assertIsDisplayed()
                        .assertTextEquals(expectedTierPill)
                        .getUnclippedBoundsInRoot()
                    assertTrue(
                        "[$localeTag] World tier pill must stay within card bounds",
                        pillBounds.left >= cardBounds.left && pillBounds.right <= cardBounds.right
                    )
                    val pioneerCardBounds = composeRule.onNodeWithTag("trophy_card_pioneer_athlete")
                        .performScrollTo()
                        .getUnclippedBoundsInRoot()
                    val expectedMaxPill = if (localeTag == "de") "Max · Stufe 5" else "Maks. · Poz. 5"
                    val pioneerPillBounds = composeRule.onNodeWithTag("trophy_tier_pill_pioneer_athlete", useUnmergedTree = true)
                        .assertIsDisplayed()
                        .assertTextEquals(expectedMaxPill)
                        .getUnclippedBoundsInRoot()
                    assertTrue(
                        "[$localeTag] Pioneer max pill must stay within card bounds",
                        pioneerPillBounds.left >= pioneerCardBounds.left && pioneerPillBounds.right <= pioneerCardBounds.right
                    )
                    composeRule.onNodeWithTag("trophy_card_half_way_world").performScrollTo().performClick()
                    composeRule.onNodeWithTag("trophy_detail_next_tier", useUnmergedTree = true)
                        .performScrollTo()
                        .assertIsDisplayed()

                    val scrolledFile = if (localeTag == "de") {
                        "04b_veteran_de_130pct_scrolled_light_360dp.png"
                    } else {
                        "05b_veteran_pl_130pct_scrolled_dark_360dp.png"
                    }
                    GoldenScreenshotOutput.saveBitmapPng(
                        composeRule.onRoot().captureToImage().asAndroidBitmap(),
                        "$screenshotDir/$scrolledFile"
                    )
                }
            )
        } finally {
            Locale.setDefault(originalLocale)
        }
    }
}
