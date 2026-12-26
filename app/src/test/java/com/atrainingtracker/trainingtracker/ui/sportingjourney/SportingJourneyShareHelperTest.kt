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
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.mockk
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * Unit and Robolectric verification suite for [SportingJourneyShareHelper]
 * (REQ-SPT-004, REQ-SPT-005.5, REQ-SPT-010.2, TST-SPT-006.3, TST-SPT-014.2).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SportingJourneyShareHelperTest {

    private fun sampleData(): SportingJourneyData {
        val totals = SportingHeroTotals(
            totalDistanceKm = 20529.0,
            equatorPercentage = 51.2,
            totalWorkouts = 1777,
            totalActiveHours = 1322.0,
            nonstopDays = 55.1,
            totalElevationM = 88450,
            everestMultiplier = 10.0,
            favoriteRoutesCount = 78
        )

        val gems = SportingHiddenGems(
            pedalRevolutions = 1408926L,
            cadenceTrackedRidesCount = 679,
            estimatedHeartbeats = 9980000L,
            hrTrackedWorkoutsCount = 1200,
            mechanicalKwh = 67.6,
            mechanicalKj = 243207.0,
            powerTrackedWorkoutsCount = 652,
            ebikeKmEquivalent = 6760.0
        )

        val achievements = listOf(
            SportingAchievement("c", "🌲", "Century", "", true, "", ""),
            SportingAchievement("e", "🏔️", "Everest", "", true, "", ""),
            SportingAchievement("w", "🔒", "World", "", false, "", "")
        )

        return SportingJourneyData(
            horizon = SportingHorizon.AllTime,
            sportFilter = SportingSportFilter.ALL,
            heroTotals = totals,
            hiddenGems = gems,
            achievements = achievements,
            athleteName = "Rainer"
        )
    }

    @Tst("TST-SPT-006", "TST-SPT-007")
    @Test
    fun testBuildShareText_containsPassportData() {
        val mockContext: Context = mockk(relaxed = true)
        val data = sampleData()

        val shareText = SportingJourneyShareHelper.buildShareText(
            context = mockContext,
            data = data,
            tier = SupporterTier.GOLD,
            isMetric = true,
            locale = Locale.US
        )

        assertTrue(shareText.contains("Official Athlete Passport"))
        assertTrue(shareText.contains("GOLD SPONSOR"))
        assertTrue(shareText.contains("20,529.0 km"))
        assertTrue(shareText.contains("51.2% of Equator"))
        assertTrue(shareText.contains("88,450 m"))
        assertTrue(shareText.contains("10.00× Mt. Everest"))
        assertTrue(shareText.contains("1,408,926"))
        assertTrue(shareText.contains("67.6 kWh"))
        assertTrue(shareText.contains("2 / 3 Unlocked"))
        assertTrue(shareText.contains("Recorded 100% offline with aTrainingTracker"))
    }

    @Tst("TST-SPT-006", "TST-SPT-007")
    @Test
    fun testBuildShareText_imperialUnits() {
        val mockContext: Context = mockk(relaxed = true)
        val data = sampleData()

        val shareText = SportingJourneyShareHelper.buildShareText(
            context = mockContext,
            data = data,
            tier = SupporterTier.DIAMOND,
            isMetric = false,
            locale = Locale.US
        )

        // 20529 km -> 12,756.1 mi
        assertTrue("Expected imperial miles: $shareText", shareText.contains("12,756.1 mi"))
        // 88450 m -> 290,190 ft
        assertTrue("Expected imperial feet: $shareText", shareText.contains("290,190 ft"))
        // 6760 km ebike -> 4,200 mi
        assertTrue("Expected imperial e-bike range: $shareText", shareText.contains("4,200 mi"))
        assertTrue(shareText.contains("DIAMOND SPONSOR"))
    }

    @Tst("TST-SPT-006", "TST-SPT-007")
    @Test
    fun testBuildShareText_germanLocale() {
        val mockContext: Context = mockk(relaxed = true)
        val data = sampleData()

        val shareText = SportingJourneyShareHelper.buildShareText(
            context = mockContext,
            data = data,
            tier = SupporterTier.PIONEER,
            isMetric = true,
            locale = Locale.GERMANY
        )

        // German format: 20.529,0 km or 51,2%
        assertTrue("Expected German decimal format: $shareText", shareText.contains("51,2%"))
        assertTrue("Expected German number format: $shareText", shareText.contains("20.529,0 km"))
        assertTrue(shareText.contains("PIONEER"))
    }

    @Tst("TST-UI-2811.2")
    @Test
    fun testBuildShareText_openSourceTierLabel_tstUi2811_2() {
        val mockContext: Context = mockk(relaxed = true)
        val shareText = SportingJourneyShareHelper.buildShareText(
            context = mockContext,
            data = sampleData(),
            tier = SupporterTier.OPEN_SOURCE,
            isMetric = true,
            locale = Locale.US
        )
        assertTrue("Expected OPEN SOURCE label in share text: $shareText", shareText.contains("OPEN SOURCE"))
    }

    @Tst("TST-SPT-014.2")
    @Test
    fun testBuildShareText_usesLocalizedTierHorizonAndCanonicalUnitsAcrossLocales_tstSpt014_2() {
        val baseContext: Context = ApplicationProvider.getApplicationContext()
        val data = sampleData()

        // 1. German real resources: localized tier (GOLD-SPONSOR / PIONIER), localized All-Time ("Gesamt"), " h" unit
        val deContext = StressLocaleComposeTestHelper.createLocalizedContext(baseContext, "de", fontScale = 1.0f)
        val deGold = SportingJourneyShareHelper.buildShareText(
            context = deContext,
            data = data,
            tier = SupporterTier.GOLD,
            isMetric = true,
            locale = Locale.GERMANY
        )
        assertTrue("Expected localized German Gold tier: $deGold", deGold.contains("GOLD-SPONSOR"))
        assertTrue("Expected localized German All-Time horizon ('Gesamt'): $deGold", deGold.contains("Gesamt"))
        assertTrue("Expected active time with ' h' suffix: $deGold", deGold.contains("1.322,0 h"))
        assertTrue("Expected canonical German km distance: $deGold", deGold.contains("20.529,0 km"))
        assertTrue("Expected canonical German meter elevation: $deGold", deGold.contains("88.450 m"))
        assertFalse("Must not leak hardcoded English 'All-Time': $deGold", deGold.contains("All-Time"))
        assertFalse("Must never duplicate 'h h': $deGold", deGold.contains("h h"))

        val dePioneer = SportingJourneyShareHelper.buildShareText(
            context = deContext,
            data = data,
            tier = SupporterTier.PIONEER,
            isMetric = false,
            locale = Locale.GERMANY
        )
        assertTrue("Expected localized German Pioneer tier: $dePioneer", dePioneer.contains("PIONIER"))
        assertTrue("Expected canonical Imperial miles in German formatting: $dePioneer", dePioneer.contains("12.756,1 mi"))
        assertTrue("Expected canonical Imperial feet in German formatting: $dePioneer", dePioneer.contains("290.190 ft"))

        // 2. Polish & Japanese real resources: zero hardcoded English tier or horizon literals
        val plContext = StressLocaleComposeTestHelper.createLocalizedContext(baseContext, "pl", fontScale = 1.0f)
        val plText = SportingJourneyShareHelper.buildShareText(
            context = plContext,
            data = data,
            tier = SupporterTier.FREE,
            isMetric = true,
            locale = Locale.forLanguageTag("pl")
        )
        assertFalse("Polish share text must not leak English 'All-Time': $plText", plText.contains("All-Time"))
        assertFalse("Polish share text must not leak English 'ATHLETE': $plText", plText.contains("ATHLETE"))
        assertTrue("Polish active time must include ' h' unit: $plText", plText.contains(" h"))

        val jaContext = StressLocaleComposeTestHelper.createLocalizedContext(baseContext, "ja", fontScale = 1.0f)
        val jaText = SportingJourneyShareHelper.buildShareText(
            context = jaContext,
            data = data,
            tier = SupporterTier.GOLD,
            isMetric = true,
            locale = Locale.JAPAN
        )
        assertFalse("Japanese share text must not leak English 'All-Time': $jaText", jaText.contains("All-Time"))
        assertFalse("Japanese share text must not leak English 'GOLD SPONSOR': $jaText", jaText.contains("GOLD SPONSOR"))
        assertTrue("Japanese active time must include ' h' unit: $jaText", jaText.contains("1,322.0 h"))

        // 3. Relaxed mock fallback must never produce "h h"
        val mockFallback = SportingJourneyShareHelper.buildShareText(
            context = mockk(relaxed = true),
            data = data,
            tier = SupporterTier.GOLD,
            isMetric = true,
            locale = Locale.US
        )
        assertTrue("Fallback active time must contain '1,322.0 h': $mockFallback", mockFallback.contains("1,322.0 h"))
        assertFalse("Fallback active time must NEVER duplicate 'h h': $mockFallback", mockFallback.contains("h h"))
    }
}
