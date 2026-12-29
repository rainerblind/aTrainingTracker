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

package com.atrainingtracker.trainingtracker.ui.aftermath

import com.atrainingtracker.banalservice.sensor.formater.AltitudeFormatter
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.banalservice.sensor.formater.TimeFormatter
import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.milestones.RaceHistoryEvaluator
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodBarMetric
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodType
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.formatMetricValue
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

/**
 * Pure-JVM unit verification suite for canonical unit formatters, 9-language HRV/Swim localization
 * parity, and centralized theme token contrast (`REQ-UI-2809`, `TST-UI-2809.1`, `TST-UI-2809.3`,
 * `ATT-10156`).
 */
// Linked test specs: TST-UI-2809, TST-UI-2809.1, TST-UI-2809.3
class AftermathCanonicalFormattersAndLocalizationTest {

    private var savedLocale: Locale? = null

    @Before
    fun setUp() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.US)
    }

    @After
    fun tearDown() {
        TrainingApplication.setUnitForTesting(null)
        savedLocale?.let { Locale.setDefault(it) }
    }

    @Tst("TST-UI-2809.1")
    @Test
    fun canonicalDistanceFormatter_compactAndOfficialHonorMetricImperialAndDefaultLocale() {
        val formatter = DistanceFormatter()

        // Metric compact (US & DE)
        assertEquals("", formatter.formatCompactWithUnits(0.0, MyUnits.METRIC, Locale.US))
        assertEquals("", formatter.formatCompactWithUnits(Double.NaN, MyUnits.METRIC, Locale.US))
        assertEquals("850m", formatter.formatCompactWithUnits(850.0, MyUnits.METRIC, Locale.US))
        assertEquals("8.5km", formatter.formatCompactWithUnits(8_500.0, MyUnits.METRIC, Locale.US))
        assertEquals("8,5km", formatter.formatCompactWithUnits(8_500.0, MyUnits.METRIC, Locale.GERMANY))
        assertEquals("42km", formatter.formatCompactWithUnits(42_195.0, MyUnits.METRIC, Locale.US))

        // Imperial compact (US & DE)
        assertEquals("<0.1mi", formatter.formatCompactWithUnits(100.0, MyUnits.IMPERIAL, Locale.US))
        assertEquals("<0,1mi", formatter.formatCompactWithUnits(100.0, MyUnits.IMPERIAL, Locale.GERMANY))
        assertEquals("5.3mi", formatter.formatCompactWithUnits(8_530.0, MyUnits.IMPERIAL, Locale.US))
        assertEquals("5,3mi", formatter.formatCompactWithUnits(8_530.0, MyUnits.IMPERIAL, Locale.GERMANY))
        assertEquals("26mi", formatter.formatCompactWithUnits(42_195.0, MyUnits.IMPERIAL, Locale.US))

        // Official distance honoring Locale.getDefault() when omitted
        Locale.setDefault(Locale.GERMANY)
        assertEquals("21,1 km", formatter.formatOfficialWithUnits(21_097.5, MyUnits.METRIC))
        assertEquals("13,1 mi", formatter.formatOfficialWithUnits(21_097.5, MyUnits.IMPERIAL))
        assertEquals("0,25 mi", formatter.formatOfficialWithUnits(402.336, MyUnits.IMPERIAL))
        assertEquals("400 m", formatter.formatOfficialWithUnits(400.0, MyUnits.METRIC))
        assertEquals("--", formatter.formatOfficialWithUnits(-5.0, MyUnits.METRIC))

        // RaceHistoryEvaluator delegates to DistanceFormatter & honors Locale.getDefault()
        assertEquals("21,1 km", RaceHistoryEvaluator.formatOfficialDistance(21_097.5, MyUnits.METRIC))
        assertEquals("13,1 mi", RaceHistoryEvaluator.formatOfficialDistance(21_097.5, MyUnits.IMPERIAL))
        assertEquals("10 km", RaceHistoryEvaluator.formatOfficialDistance(10_000.0, MyUnits.METRIC))
    }

    @Tst("TST-UI-2809.1")
    @Test
    fun canonicalAltitudeAndTimeFormatters_matchPeriodBarGraphWithDefaultLocaleAndUnits() {
        val altitudeFormatter = AltitudeFormatter()
        val timeFormatter = TimeFormatter()

        Locale.setDefault(Locale.GERMANY)
        TrainingApplication.setUnitForTesting(MyUnits.IMPERIAL)

        // AltitudeFormatter compact imperial & metric
        assertEquals("", altitudeFormatter.formatCompactWithUnits(0.0, MyUnits.IMPERIAL))
        assertEquals("820ft", altitudeFormatter.formatCompactWithUnits(250.0, MyUnits.IMPERIAL))
        assertEquals("250m", altitudeFormatter.formatCompactWithUnits(250.0, MyUnits.METRIC))

        // TimeFormatter compact duration honors Locale.getDefault() (German comma)
        assertEquals("", timeFormatter.formatCompactDuration(0.0))
        assertEquals("<1m", timeFormatter.formatCompactDuration(30.0))
        assertEquals("45m", timeFormatter.formatCompactDuration(2_700.0))
        assertEquals("1,5h", timeFormatter.formatCompactDuration(5_400.0))
        assertEquals("2h", timeFormatter.formatCompactDuration(7_200.0))
        assertEquals("12h", timeFormatter.formatCompactDuration(43_200.0))

        // PeriodBarGraph.formatMetricValue routes directly to canonical formatters
        assertEquals(
            timeFormatter.formatCompactDuration(6_120.0),
            formatMetricValue(6_120.0, PeriodBarMetric.DURATION, PeriodType.DAY)
        )
        assertEquals(
            DistanceFormatter().formatCompactWithUnits(8_530.0, MyUnits.IMPERIAL),
            formatMetricValue(8_530.0, PeriodBarMetric.DISTANCE, PeriodType.DAY)
        )
        assertEquals(
            altitudeFormatter.formatCompactWithUnits(250.0, MyUnits.IMPERIAL),
            formatMetricValue(250.0, PeriodBarMetric.ASCENT, PeriodType.DAY)
        )
    }

    @Tst("TST-UI-2809.1")
    @Test
    fun newHrvAndSwimStrings_existAndAreLocalizedAcrossAllNineLocales() {
        val allLocales = listOf(
            "values", "values-de", "values-es", "values-fr",
            "values-it", "values-ja", "values-nl", "values-pl", "values-pt"
        )
        val hrvKeys = listOf(
            "hrv_zone_comparison_adjustment_ramp",
            "hrv_zone_comparison_adjustment_step",
            "hrv_zone_comparison_adjustment_free"
        )
        val swimKeys = listOf(
            "swim_adjust_lengths_decrease_cd",
            "swim_adjust_lengths_increase_cd"
        )

        val enHrv = LocalizationTestCache.getStrings("values", "strings_hrv.xml")
        val enSwim = LocalizationTestCache.getStrings("values", "strings_swimming.xml")

        for (locale in allLocales) {
            val hrvStrings = LocalizationTestCache.getStrings(locale, "strings_hrv.xml")
            for (key in hrvKeys) {
                val value = hrvStrings[key]
                assertNotNull("Missing '$key' in $locale/strings_hrv.xml", value)
                assertTrue("Blank '$key' in $locale/strings_hrv.xml", value!!.isNotBlank())
                if (locale != "values") {
                    assertTrue(
                        "Expected localized translation for '$key' in $locale, got untranslated EN '$value'",
                        value != enHrv[key]
                    )
                }
            }

            val swimStrings = LocalizationTestCache.getStrings(locale, "strings_swimming.xml")
            for (key in swimKeys) {
                val value = swimStrings[key]
                assertNotNull("Missing '$key' in $locale/strings_swimming.xml", value)
                assertTrue("Blank '$key' in $locale/strings_swimming.xml", value!!.isNotBlank())
                if (locale != "values") {
                    assertTrue(
                        "Expected localized translation for '$key' in $locale, got untranslated EN '$value'",
                        value != enSwim[key]
                    )
                }
            }
        }
    }

    @Tst("TST-UI-2809.3")
    @Test
    fun centralizedPhotoAndMapColorTokens_haveHighContrastAndDistinctDarkLightCanvases() {
        assertTrue(
            "LightMapCanvas must be brighter than DarkMapCanvas",
            TTColor.relativeLuminance(TTColor.LightMapCanvas) > TTColor.relativeLuminance(TTColor.DarkMapCanvas)
        )
        val startPinContrast = TTColor.calculateContrastRatio(TTColor.MapPinIconContent, TTColor.StartPoint)
        val endPinContrast = TTColor.calculateContrastRatio(TTColor.MapPinIconContent, TTColor.EndPoint)
        val apexPinContrast = TTColor.calculateContrastRatio(TTColor.MapPinIconContent, TTColor.ApexPoint)
        assertTrue("MapPinIconContent on StartPoint ($startPinContrast) >= 4.5", startPinContrast >= 4.5)
        assertTrue("MapPinIconContent on EndPoint ($endPinContrast) >= 4.5", endPinContrast >= 4.5)
        assertTrue("MapPinIconContent on ApexPoint ($apexPinContrast) >= 4.5", apexPinContrast >= 4.5)
        assertTrue("PhotoOverlayBadgeScrim alpha must be translucent (~0.45f)", TTColor.PhotoOverlayBadgeScrim.alpha in 0.4f..0.5f)
        assertTrue("PhotoOverlayTimeScrim alpha must be translucent (~0.60f)", TTColor.PhotoOverlayTimeScrim.alpha in 0.55f..0.65f)
        assertEquals(1.0f, TTColor.PhotoOverlayContent.alpha, 0.001f)
    }
}
