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

package com.atrainingtracker.trainingtracker.ui.tracking

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorCategory
import com.atrainingtracker.banalservice.sensor.SensorSubCategory
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.sensor.formater.GroundContactBalanceFormatter
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.database.TrackingViewsDatabaseManager
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.RunningDynamicsChartMath
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.AmoledDarkColorScheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.tracking.tracking.TrackingSparklineResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Behavioral unit & Robolectric Compose UI verification suite for Live Running Dynamics Cockpit
 * gauges, picker categorization, 5-tier physiological form bars, Dynamic Zone sparklines,
 * and Rule 8.5 Light/Dark/AMOLED & `en`/`de`/`pl` stress-locale rendering (`ATT-8194`, `REQ-TRK-103`,
 * `TST-TRK-103.1`..`TST-TRK-103.3`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class RunningDynamicsCockpitUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-TRK-103.1")
    fun cockpitPickerGroupingAndBarCapability_strictlyMatchRunningDynamicsContract() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val runSensors = ActivityType.getSensorTypeArray(ActivityType.RUN_SPEED_AND_CADENCE, context).toSet()

        val allFiveRd = listOf(
            SensorType.VERTICAL_OSCILLATION,
            SensorType.GROUND_CONTACT_TIME,
            SensorType.GROUND_CONTACT_BALANCE,
            SensorType.STEP_LENGTH,
            SensorType.VERTICAL_RATIO
        )
        for (sensor in allFiveRd) {
            assertTrue("$sensor must be exposed in RUN_SPEED_AND_CADENCE", sensor in runSensors)
            assertEquals(SensorCategory.SPEED_PACE_AND_DISTANCE, sensor.category)
            assertEquals(SensorSubCategory.RUNNING_DYNAMICS, sensor.subCategory)
            assertTrue("$sensor must support sparkline graph", TrackingViewsDatabaseManager.TrackingViewsDbHelper.isGraphSupported(sensor))
        }

        val barCapable = listOf(
            SensorType.GROUND_CONTACT_BALANCE,
            SensorType.GROUND_CONTACT_TIME,
            SensorType.VERTICAL_OSCILLATION,
            SensorType.VERTICAL_RATIO
        )
        for (sensor in barCapable) {
            assertTrue("$sensor must support bar in RUN", TrackingViewsDatabaseManager.TrackingViewsDbHelper.isBarSupported(sensor, BSportType.RUN))
            assertFalse("$sensor must NOT support bar in BIKE", TrackingViewsDatabaseManager.TrackingViewsDbHelper.isBarSupported(sensor, BSportType.BIKE))
            assertFalse("$sensor must NOT support bar in UNKNOWN", TrackingViewsDatabaseManager.TrackingViewsDbHelper.isBarSupported(sensor, BSportType.UNKNOWN))
        }
        assertFalse(
            "STEP_LENGTH does not define physiological zone bars",
            TrackingViewsDatabaseManager.TrackingViewsDbHelper.isBarSupported(SensorType.STEP_LENGTH, BSportType.RUN)
        )
    }

    @Test
    @Tst("TST-TRK-103.2")
    fun gctBalanceSymmetryMath_mapsCenterZeroThresholdsAndDirectionAccurately() {
        // 50.0% neutral center -> Balanced Green, fraction 0.50f
        val neutral = GroundContactBalanceMath.calculateBalanceState(50.0)
        assertFalse(neutral.isStale)
        assertEquals(DominantSide.BALANCED, neutral.dominantSide)
        assertEquals(GroundContactBalanceTier.BALANCED, neutral.tier)
        assertEquals(0.50f, neutral.indicatorFraction!!, 0.001f)

        // 51.5% L -> right on balanced upper boundary (<= 51.5%)
        val atThreshold = GroundContactBalanceMath.calculateBalanceState(51.5)
        assertEquals(DominantSide.LEFT, atThreshold.dominantSide)
        assertEquals(GroundContactBalanceTier.BALANCED, atThreshold.tier)
        assertEquals(0.35f, atThreshold.indicatorFraction!!, 0.001f)

        // 51.8% L / 48.2% R (> 51.5%) -> Moderate Amber, deflects LEFT (< 0.5f)
        val moderateLeft = GroundContactBalanceMath.calculateBalanceState(51.8)
        assertEquals(DominantSide.LEFT, moderateLeft.dominantSide)
        assertEquals(GroundContactBalanceTier.MODERATE, moderateLeft.tier)
        val moderateLeftFraction = requireNotNull(moderateLeft.indicatorFraction)
        assertTrue("Left-dominant must deflect left (< 0.5f)", moderateLeftFraction < 0.5f)
        assertEquals(0.32f, moderateLeftFraction, 0.001f)

        // 48.2% L / 51.8% R (> 51.5% Right) -> Moderate Amber, deflects RIGHT (> 0.5f)
        val moderateRight = GroundContactBalanceMath.calculateBalanceState(48.2)
        assertEquals(DominantSide.RIGHT, moderateRight.dominantSide)
        assertEquals(GroundContactBalanceTier.MODERATE, moderateRight.tier)
        val moderateRightFraction = requireNotNull(moderateRight.indicatorFraction)
        assertTrue("Right-dominant must deflect right (> 0.5f)", moderateRightFraction > 0.5f)
        assertEquals(0.68f, moderateRightFraction, 0.001f)

        // 52.8% L (> 52.5%) -> Severe Red, deflects further left
        val severeLeft = GroundContactBalanceMath.calculateBalanceState(52.8)
        assertEquals(GroundContactBalanceTier.SEVERE, severeLeft.tier)
        assertEquals(0.22f, severeLeft.indicatorFraction!!, 0.001f)

        // 47.0% L / 53.0% R (> 52.5% Right) -> Severe Red, deflects further right
        val severeRight = GroundContactBalanceMath.calculateBalanceState(47.0)
        assertEquals(DominantSide.RIGHT, severeRight.dominantSide)
        assertEquals(GroundContactBalanceTier.SEVERE, severeRight.tier)
        assertEquals(0.80f, severeRight.indicatorFraction!!, 0.001f)

        // Extreme clamping at ±5.0% full scale and [0, 100] valid boundaries + integer Number input
        assertEquals(0.0f, GroundContactBalanceMath.calculateBalanceState(58.0).indicatorFraction!!, 0.001f)
        assertEquals(1.0f, GroundContactBalanceMath.calculateBalanceState(42.0).indicatorFraction!!, 0.001f)
        val zeroPct = GroundContactBalanceMath.calculateBalanceState(0.0)
        assertFalse(zeroPct.isStale)
        assertEquals(0.0, zeroPct.leftPercent, 0.001)
        assertEquals(100.0, zeroPct.rightPercent, 0.001)
        val hundredPct = GroundContactBalanceMath.calculateBalanceState(100.0)
        assertFalse(hundredPct.isStale)
        assertEquals(100.0, hundredPct.leftPercent, 0.001)
        assertEquals(0.0, hundredPct.rightPercent, 0.001)
        val intNeutral = GroundContactBalanceMath.calculateBalanceState(50)
        assertFalse(intNeutral.isStale)
        assertEquals(DominantSide.BALANCED, intNeutral.dominantSide)

        // Stale / invalid inputs (null & out-of-range)
        for (bad in listOf<Number?>(null, Double.NaN, Double.POSITIVE_INFINITY, -1.0, 101.0)) {
            val stale = GroundContactBalanceMath.calculateBalanceState(bad)
            assertTrue("Expected stale state for $bad", stale.isStale)
            assertNull(stale.indicatorFraction)
            assertEquals("--", GroundContactBalanceMath.formatDirectionalBalance(stale))
        }

        // Theme-adaptive centralized colors differ properly across Light & Dark
        assertEquals(TTColor.RunningFormAverageLight, GroundContactBalanceMath.resolveTierColor(GroundContactBalanceTier.BALANCED, isDarkTheme = false))
        assertEquals(TTColor.RunningFormAverageDark, GroundContactBalanceMath.resolveTierColor(GroundContactBalanceTier.BALANCED, isDarkTheme = true))
        assertEquals(TTColor.RunningFormFairLight, GroundContactBalanceMath.resolveTierColor(GroundContactBalanceTier.MODERATE, isDarkTheme = false))
        assertEquals(TTColor.RunningFormFairDark, GroundContactBalanceMath.resolveTierColor(GroundContactBalanceTier.MODERATE, isDarkTheme = true))
        assertEquals(TTColor.RunningFormHighLight, GroundContactBalanceMath.resolveTierColor(GroundContactBalanceTier.SEVERE, isDarkTheme = false))
        assertEquals(TTColor.RunningFormHighDark, GroundContactBalanceMath.resolveTierColor(GroundContactBalanceTier.SEVERE, isDarkTheme = true))

        // Localized directional formatting
        assertEquals(
            "51,8% L / 48,2% P",
            GroundContactBalanceMath.formatDirectionalBalance(moderateLeft, Locale.forLanguageTag("pl-PL"), "L", "P")
        )
    }

    @Test
    @Tst("TST-TRK-103.3")
    fun fiveTierFormGaugeAndDynamicSparklines_coverAllBandsAndUnits() {
        val labels = listOf("Top", "Good", "Avg.", "Fair", "High")

        // Vertical Oscillation (cm): <6.5 (1), 6.5-8.0 (2), 8.0-9.5 (3), 9.5-11.0 (4), >11.0 (5)
        val voBand1 = RunningDynamicsFormGaugeMath.calculateFormZoneGaugeState(SensorType.VERTICAL_OSCILLATION, 6.0, labels)!!
        assertEquals(1, voBand1.activeZoneIndex)
        assertTrue(voBand1.useRunningFormThemePalette)
        assertTrue(voBand1.needleFraction!! in 0.0f..0.2f)

        val voBand2 = RunningDynamicsFormGaugeMath.calculateFormZoneGaugeState(SensorType.VERTICAL_OSCILLATION, 7.6, labels)!!
        assertEquals(2, voBand2.activeZoneIndex)
        assertEquals(
            RunningDynamicsChartMath.determineVerticalOscillationBand(
                RunningDynamicsChartMath.verticalOscillationToDisplayUnit(7.6, MyUnits.IMPERIAL),
                MyUnits.IMPERIAL
            ),
            voBand2.activeZoneIndex
        )

        val voBand5 = RunningDynamicsFormGaugeMath.calculateFormZoneGaugeState(SensorType.VERTICAL_OSCILLATION, 11.8, labels)!!
        assertEquals(5, voBand5.activeZoneIndex)
        assertTrue(voBand5.needleFraction!! in 0.8f..1.0f)

        // Ground Contact Time (ms): <210 (1), 210-240 (2), 240-270 (3), 270-300 (4), >300 (5)
        assertEquals(1, RunningDynamicsFormGaugeMath.calculateFormZoneGaugeState(SensorType.GROUND_CONTACT_TIME, 200.0, labels)!!.activeZoneIndex)
        assertEquals(3, RunningDynamicsFormGaugeMath.calculateFormZoneGaugeState(SensorType.GROUND_CONTACT_TIME, 255.0, labels)!!.activeZoneIndex)
        assertEquals(5, RunningDynamicsFormGaugeMath.calculateFormZoneGaugeState(SensorType.GROUND_CONTACT_TIME, 315.0, labels)!!.activeZoneIndex)

        // Vertical Ratio (%): <6.1 (1), 6.1-7.4 (2), 7.5-8.6 (3), 8.7-10.1 (4), >10.1 (5)
        assertEquals(1, RunningDynamicsFormGaugeMath.calculateFormZoneGaugeState(SensorType.VERTICAL_RATIO, 5.8, labels)!!.activeZoneIndex)
        assertEquals(4, RunningDynamicsFormGaugeMath.calculateFormZoneGaugeState(SensorType.VERTICAL_RATIO, 9.5, labels)!!.activeZoneIndex)
        assertEquals(5, RunningDynamicsFormGaugeMath.calculateFormZoneGaugeState(SensorType.VERTICAL_RATIO, 10.6, labels)!!.activeZoneIndex)

        // Stale null produces dimmed state with null needle
        val staleGct = RunningDynamicsFormGaugeMath.calculateFormZoneGaugeState(SensorType.GROUND_CONTACT_TIME, null, labels)!!
        assertNull(staleGct.needleFraction)
        assertNull(staleGct.activeZoneIndex)
        assertEquals(5, staleGct.segmentColors.size)

        // Bike sport suppresses running dynamics cockpit gauges cleanly
        assertNull(RunningDynamicsFormGaugeMath.resolveCockpitGctBalanceState(SensorType.GROUND_CONTACT_BALANCE, BSportType.BIKE, true, 51.8))
        assertNull(RunningDynamicsFormGaugeMath.resolveCockpitFormGaugeState(SensorType.GROUND_CONTACT_TIME, BSportType.BIKE, true, 235.0))

        // Dynamic Zone sparkline thresholds
        for (sensor in listOf(SensorType.VERTICAL_OSCILLATION, SensorType.GROUND_CONTACT_TIME, SensorType.VERTICAL_RATIO)) {
            assertTrue("$sensor must support DYNAMIC_ZONE sparkline", TrackingSparklineResolver.isDynamicZoneSupported(sensor))
            val thresholds = TrackingSparklineResolver.resolveSparklineZoneThresholds(
                sensorType = sensor,
                sportType = BSportType.RUN,
                graphColor = "DYNAMIC_ZONE",
                tuningConfig = TuningConfig(),
                signalQuality = null,
                totalWPrimeKj = 20.0,
                zoneTypeResolver = { _, _ -> null },
                zoneCutoffsResolver = { emptyList() }
            )
            assertNotNull(thresholds)
            assertEquals(4, thresholds!!.cutoffs.size)
            assertEquals(5, thresholds.zoneColors.size)
            assertTrue(thresholds.useRunningFormThemePalette)
            assertNotNull(resolvePreviewSparklineZoneThresholds(sensor, "DYNAMIC_ZONE"))
        }
    }

    @Test
    @Tst("TST-TRK-103.2")
    fun cockpitRunningDynamicsTiles_renderSymmetryAndFormBarsAcrossThemesAndStressLocales() {
        val formatter = GroundContactBalanceFormatter()

        @Composable
        fun CockpitTilesHarness(
            locale: Locale,
            fontScale: Float,
            darkTheme: Boolean,
            amoled: Boolean,
            rootTag: String
        ) {
            val baseConfig = LocalConfiguration.current
            val localizedConfig = Configuration(baseConfig).apply {
                setLocales(LocaleList(locale))
            }
            val baseDensity = LocalDensity.current
            val baseContext = ApplicationProvider.getApplicationContext<Context>()
            val localizedContext = baseContext.createConfigurationContext(localizedConfig)
            val labels = RunningDynamicsFormGaugeMath.resolveFormBandLabels(localizedContext)
            val leftShort = localizedContext.getString(com.atrainingtracker.R.string.gct_balance_left_short)
            val rightShort = localizedContext.getString(com.atrainingtracker.R.string.gct_balance_right_short)

            val gctBalBalanced = SensorFieldState(
                configHash = 1,
                sensorFieldId = 1,
                rowNr = 1,
                colNr = 1,
                viewSize = ViewSize.NORMAL,
                label = SensorType.GROUND_CONTACT_BALANCE.getShortName(localizedContext),
                filterDescription = "3s",
                value = formatter.format(50.2, locale, leftShort, rightShort),
                units = "",
                zoneColor = Color.Transparent,
                groundContactBalanceState = GroundContactBalanceMath.calculateBalanceState(50.2),
                sensorType = SensorType.GROUND_CONTACT_BALANCE,
                showValue = true,
                showBar = true
            )
            val gctBalAsymmetric = SensorFieldState(
                configHash = 2,
                sensorFieldId = 2,
                rowNr = 2,
                colNr = 1,
                viewSize = ViewSize.NORMAL,
                label = SensorType.GROUND_CONTACT_BALANCE.getShortName(localizedContext),
                filterDescription = "Inst.",
                value = formatter.format(47.2, locale, leftShort, rightShort),
                units = "",
                zoneColor = Color.Transparent,
                groundContactBalanceState = GroundContactBalanceMath.calculateBalanceState(47.2),
                sensorType = SensorType.GROUND_CONTACT_BALANCE,
                showValue = false,
                showBar = true
            )
            val gctBalNarrowBarOnly = gctBalAsymmetric.copy(
                configHash = 21,
                sensorFieldId = 21,
                rowNr = 3,
                colNr = 1
            )
            val gctBalStaleBarOnly = SensorFieldState(
                configHash = 22,
                sensorFieldId = 22,
                rowNr = 3,
                colNr = 2,
                viewSize = ViewSize.NORMAL,
                label = SensorType.GROUND_CONTACT_BALANCE.getShortName(localizedContext),
                filterDescription = "",
                value = "--",
                units = "",
                zoneColor = Color.Transparent,
                groundContactBalanceState = GroundContactBalanceMath.calculateBalanceState(null),
                sensorType = SensorType.GROUND_CONTACT_BALANCE,
                showValue = false,
                showBar = true
            )
            val voTile = SensorFieldState(
                configHash = 3,
                sensorFieldId = 3,
                rowNr = 4,
                colNr = 1,
                viewSize = ViewSize.NORMAL,
                label = SensorType.VERTICAL_OSCILLATION.getShortName(localizedContext),
                filterDescription = "",
                value = String.format(locale, "%.1f", 7.6),
                units = "cm",
                zoneColor = Color.Transparent,
                zoneGaugeState = RunningDynamicsFormGaugeMath.calculateFormZoneGaugeState(
                    SensorType.VERTICAL_OSCILLATION, 7.6, labels
                ),
                sensorType = SensorType.VERTICAL_OSCILLATION,
                showValue = true,
                showBar = true
            )
            val gctTile = SensorFieldState(
                configHash = 4,
                sensorFieldId = 4,
                rowNr = 4,
                colNr = 2,
                viewSize = ViewSize.NORMAL,
                label = SensorType.GROUND_CONTACT_TIME.getShortName(localizedContext),
                filterDescription = "",
                value = "248",
                units = "ms",
                zoneColor = Color.Transparent,
                zoneGaugeState = RunningDynamicsFormGaugeMath.calculateFormZoneGaugeState(
                    SensorType.GROUND_CONTACT_TIME, 248.0, labels
                ),
                sensorType = SensorType.GROUND_CONTACT_TIME,
                showValue = true,
                showBar = true
            )
            val vrTile = SensorFieldState(
                configHash = 5,
                sensorFieldId = 5,
                rowNr = 5,
                colNr = 1,
                viewSize = ViewSize.NORMAL,
                label = SensorType.VERTICAL_RATIO.getShortName(localizedContext),
                filterDescription = "",
                value = String.format(locale, "%.1f", 9.1),
                units = "%",
                zoneColor = Color.Transparent,
                zoneGaugeState = RunningDynamicsFormGaugeMath.calculateFormZoneGaugeState(
                    SensorType.VERTICAL_RATIO, 9.1, labels
                ),
                sensorType = SensorType.VERTICAL_RATIO,
                showValue = true,
                showBar = true,
                showGraph = true,
                graphColor = "DYNAMIC_ZONE",
                sparklineSamples = listOf(6.8f, 7.2f, 7.9f, 8.4f, 8.9f, 9.1f),
                sparklineSpanSeconds = 300,
                sparklineZoneThresholds = TrackingSparklineResolver.resolveSparklineZoneThresholds(
                    sensorType = SensorType.VERTICAL_RATIO,
                    sportType = BSportType.RUN,
                    graphColor = "DYNAMIC_ZONE",
                    tuningConfig = TuningConfig(),
                    signalQuality = null,
                    totalWPrimeKj = 20.0,
                    zoneTypeResolver = { _, _ -> null },
                    zoneCutoffsResolver = { emptyList() }
                )
            )

            CompositionLocalProvider(
                LocalConfiguration provides localizedConfig,
                LocalDensity provides Density(baseDensity.density, fontScale),
                androidx.compose.ui.platform.LocalContext provides localizedContext
            ) {
                val content: @Composable () -> Unit = {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier
                            .width(360.dp)
                            .testTag(rootTag)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                                SensorFieldView(fieldState = gctBalBalanced, screenMode = ScreenMode.TRACKING, modifier = Modifier.weight(1f))
                            }
                            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                                SensorFieldView(fieldState = gctBalAsymmetric, screenMode = ScreenMode.TRACKING, modifier = Modifier.weight(1f))
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                SensorFieldView(fieldState = gctBalNarrowBarOnly, screenMode = ScreenMode.TRACKING, modifier = Modifier.weight(1f))
                                SensorFieldView(fieldState = gctBalStaleBarOnly, screenMode = ScreenMode.TRACKING, modifier = Modifier.weight(1f))
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                SensorFieldView(fieldState = voTile, screenMode = ScreenMode.TRACKING, modifier = Modifier.weight(1f))
                                SensorFieldView(fieldState = gctTile, screenMode = ScreenMode.TRACKING, modifier = Modifier.weight(1f))
                            }
                            Row(modifier = Modifier.fillMaxWidth().height(196.dp)) {
                                SensorFieldView(fieldState = vrTile, screenMode = ScreenMode.TRACKING, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
                if (amoled) {
                    MaterialTheme(colorScheme = AmoledDarkColorScheme, content = content)
                } else {
                    ATrainingTrackerTheme(darkTheme = darkTheme, content = content)
                }
            }
        }

        var mode by mutableStateOf("en_light")
        composeTestRule.setContent {
            when (mode) {
                "en_light" -> CockpitTilesHarness(Locale.US, 1.0f, darkTheme = false, amoled = false, rootTag = "cockpit_en_light")
                "de_dark" -> CockpitTilesHarness(Locale.GERMANY, 1.3f, darkTheme = true, amoled = false, rootTag = "cockpit_de_dark")
                "pl_amoled" -> CockpitTilesHarness(Locale.forLanguageTag("pl-PL"), 1.3f, darkTheme = true, amoled = true, rootTag = "cockpit_pl_amoled")
            }
        }
        composeTestRule.waitForIdle()

        // EN Light assertions & screenshot
        composeTestRule.onNodeWithText("50.2% L / 49.8% R").assertIsDisplayed()
        assertEquals(2, composeTestRule.onAllNodesWithText("47.2% L").fetchSemanticsNodes().size)
        assertEquals(2, composeTestRule.onAllNodesWithText("52.8% R").fetchSemanticsNodes().size)
        composeTestRule.onNodeWithText("-- L").assertIsDisplayed()
        composeTestRule.onNodeWithText("-- R").assertIsDisplayed()
        composeTestRule.onNodeWithText("Balanced").assertDoesNotExist()
        assertEquals(3, composeTestRule.onAllNodesWithTag("gct_balance_needle", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(3, composeTestRule.onAllNodesWithTag("zone_gauge_needle", useUnmergedTree = true).fetchSemanticsNodes().size)
        val f1 = GoldenScreenshotOutput.saveBitmapPng(
            composeTestRule.onNodeWithTag("cockpit_en_light").captureToImage().asAndroidBitmap(),
            "ATT-8194_01_cockpit_rd_en_light.png"
        )
        assertTrue(f1.exists() && f1.length() > 5_000L)

        // DE Dark 130% stress locale
        composeTestRule.runOnIdle { mode = "de_dark" }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("50,2% L / 49,8% R").assertIsDisplayed()
        composeTestRule.onNodeWithText("Asymmetrisch").assertIsDisplayed()
        assertEquals(2, composeTestRule.onAllNodesWithText("52,8% R").fetchSemanticsNodes().size)
        composeTestRule.onNodeWithText("Ausgeglichen").assertDoesNotExist()
        val f2 = GoldenScreenshotOutput.saveBitmapPng(
            composeTestRule.onNodeWithTag("cockpit_de_dark").captureToImage().asAndroidBitmap(),
            "ATT-8194_02_cockpit_rd_de_dark_130pct.png"
        )
        assertTrue(f2.exists() && f2.length() > 5_000L)

        // PL AMOLED 130% stress locale (localized L / P markers!)
        composeTestRule.runOnIdle { mode = "pl_amoled" }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("50,2% L / 49,8% P").assertIsDisplayed()
        assertEquals(2, composeTestRule.onAllNodesWithText("52,8% P").fetchSemanticsNodes().size)
        composeTestRule.onNodeWithText("-- P").assertIsDisplayed()
        val f3 = GoldenScreenshotOutput.saveBitmapPng(
            composeTestRule.onNodeWithTag("cockpit_pl_amoled").captureToImage().asAndroidBitmap(),
            "ATT-8194_03_cockpit_rd_pl_amoled_130pct.png"
        )
        assertTrue(f3.exists() && f3.length() > 5_000L)
    }

    @Test
    @Tst("TST-TRK-103.2")
    fun gctBalanceBar_suppressesStatusLabelWhenStaleAndProtectsRightTextInNarrowTwoColumnTile() {
        var localeTag by mutableStateOf("de-DE")
        var staleOnly by mutableStateOf(true)

        composeTestRule.setContent {
            val locale = Locale.forLanguageTag(localeTag)
            val baseConfig = LocalConfiguration.current
            val localizedConfig = Configuration(baseConfig).apply {
                setLocales(LocaleList(locale))
            }
            val baseDensity = LocalDensity.current
            val baseContext = ApplicationProvider.getApplicationContext<Context>()
            val localizedContext = baseContext.createConfigurationContext(localizedConfig)
            CompositionLocalProvider(
                LocalConfiguration provides localizedConfig,
                LocalDensity provides Density(baseDensity.density, 1.3f),
                androidx.compose.ui.platform.LocalContext provides localizedContext
            ) {
                ATrainingTrackerTheme(darkTheme = true) {
                    if (staleOnly) {
                        Surface(modifier = Modifier.width(320.dp)) {
                            GroundContactBalanceBar(
                                state = GroundContactBalanceMath.calculateBalanceState(null),
                                showDirectionalPercentages = true
                            )
                        }
                    } else {
                        val narrowTileState = SensorFieldState(
                            configHash = 99,
                            sensorFieldId = 99,
                            rowNr = 1,
                            colNr = 1,
                            viewSize = ViewSize.NORMAL,
                            label = SensorType.GROUND_CONTACT_BALANCE.getShortName(localizedContext),
                            filterDescription = "",
                            value = "",
                            units = "",
                            zoneColor = Color.Transparent,
                            groundContactBalanceState = GroundContactBalanceMath.calculateBalanceState(47.2),
                            sensorType = SensorType.GROUND_CONTACT_BALANCE,
                            showValue = false,
                            showBar = true
                        )
                        Surface(modifier = Modifier.width(360.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(8.dp)
                                    .height(IntrinsicSize.Min),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                SensorFieldView(
                                    fieldState = narrowTileState,
                                    screenMode = ScreenMode.TRACKING,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("narrow_bar_only_tile")
                                )
                                SensorFieldView(
                                    fieldState = narrowTileState.copy(
                                        sensorFieldId = 100,
                                        colNr = 2,
                                        groundContactBalanceState = GroundContactBalanceMath.calculateBalanceState(null)
                                    ),
                                    screenMode = ScreenMode.TRACKING,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. Stale state at full 320.dp width MUST suppress the physiological status label ("Ausgeglichen")
        composeTestRule.onNodeWithText("-- L").assertIsDisplayed()
        composeTestRule.onNodeWithText("-- R").assertIsDisplayed()
        composeTestRule.onNodeWithTag("gct_balance_status_label").assertDoesNotExist()

        // 2. Narrow 2-column Bar-Only Cockpit tile at 360.dp @ 1.3x in DE: right percentage unclipped, center status omitted
        composeTestRule.runOnIdle { staleOnly = false }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("47,2% L", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("52,8% R", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("gct_balance_status_label", useUnmergedTree = true).assertDoesNotExist()
        val deTileBounds = composeTestRule.onNodeWithTag("narrow_bar_only_tile").getUnclippedBoundsInRoot()
        val deLeftBounds = composeTestRule.onNodeWithText("47,2% L", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val deRightBounds = composeTestRule.onNodeWithText("52,8% R", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(
            "DE left (${deLeftBounds.right}) and right (${deRightBounds.left}) percentages must not overlap",
            deLeftBounds.right < deRightBounds.left
        )
        assertTrue(
            "DE right percentage (${deRightBounds.right}) must fit inside narrow tile (${deTileBounds.right})",
            deRightBounds.right <= deTileBounds.right
        )

        // 3. Narrow 2-column Bar-Only Cockpit tile at 360.dp @ 1.3x in PL: localized P unclipped, center status omitted
        composeTestRule.runOnIdle { localeTag = "pl-PL" }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("47,2% L", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("52,8% P", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("gct_balance_status_label", useUnmergedTree = true).assertDoesNotExist()
        val plTileBounds = composeTestRule.onNodeWithTag("narrow_bar_only_tile").getUnclippedBoundsInRoot()
        val plLeftBounds = composeTestRule.onNodeWithText("47,2% L", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val plRightBounds = composeTestRule.onNodeWithText("52,8% P", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(
            "PL left (${plLeftBounds.right}) and right (${plRightBounds.left}) percentages must not overlap",
            plLeftBounds.right < plRightBounds.left
        )
        assertTrue(
            "PL right percentage (${plRightBounds.right}) must fit inside narrow tile (${plTileBounds.right})",
            plRightBounds.right <= plTileBounds.right
        )
    }

    @Test
    @Tst("TST-TRK-103.3")
    fun configurationModePreviewSparkline_usesCalibratedThresholdsForRunningDynamicsFormSensors() {
        val formSensors = listOf(
            SensorType.VERTICAL_OSCILLATION,
            SensorType.GROUND_CONTACT_TIME,
            SensorType.VERTICAL_RATIO
        )
        for (sensor in formSensors) {
            val liveThresholds = TrackingSparklineResolver.resolveSparklineZoneThresholds(
                sensorType = sensor,
                sportType = BSportType.RUN,
                graphColor = "DYNAMIC_ZONE",
                tuningConfig = TuningConfig(),
                signalQuality = null,
                totalWPrimeKj = 20.0,
                zoneTypeResolver = { _, _ -> null },
                zoneCutoffsResolver = { emptyList() }
            )
            val expectedPreview = resolvePreviewSparklineZoneThresholds(sensor, "DYNAMIC_ZONE")
            assertNotNull("Expected preview thresholds for $sensor", expectedPreview)

            // In ScreenMode.CONFIGURATION without live samples (!hasLiveSamples && !isPlaceholder),
            // SensorFieldView MUST resolve calibrated preview cutoffs (138..162) rather than real physiological cutoffs.
            val configPreview = resolveEffectiveSparklineZoneThresholds(
                sensorType = sensor,
                graphColor = "DYNAMIC_ZONE",
                configuredThresholds = liveThresholds,
                hasLiveSamples = false,
                isPlaceholder = resolveSparklineIsPlaceholder(hasLiveSamples = false, screenMode = ScreenMode.CONFIGURATION)
            )
            assertEquals("Configuration preview must use calibrated cutoffs for $sensor", expectedPreview, configPreview)
            assertTrue(configPreview!!.useRunningFormThemePalette)
            assertEquals(listOf(138f, 146f, 154f, 162f), configPreview.cutoffs)

            // With live samples, real physiological thresholds are preserved.
            val liveResolved = resolveEffectiveSparklineZoneThresholds(
                sensorType = sensor,
                graphColor = "DYNAMIC_ZONE",
                configuredThresholds = liveThresholds,
                hasLiveSamples = true,
                isPlaceholder = false
            )
            assertEquals("Live mode must use real physiological thresholds for $sensor", liveThresholds, liveResolved)

            // Non-DYNAMIC_ZONE color returns null thresholds.
            assertNull(
                resolveEffectiveSparklineZoneThresholds(
                    sensorType = sensor,
                    graphColor = "EMERALD",
                    configuredThresholds = liveThresholds,
                    hasLiveSamples = false,
                    isPlaceholder = false
                )
            )
        }

        // Compose smoke verification in ScreenMode.CONFIGURATION for all 3 Running Dynamics form sensors
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Column(modifier = Modifier.width(360.dp)) {
                    formSensors.forEachIndexed { idx, sensor ->
                        SensorFieldView(
                            fieldState = SensorFieldState(
                                configHash = 200 + idx,
                                sensorFieldId = (200 + idx).toLong(),
                                rowNr = idx + 1,
                                colNr = 1,
                                viewSize = ViewSize.NORMAL,
                                label = sensor.name,
                                filterDescription = "",
                                value = "--",
                                units = "",
                                zoneColor = Color.Transparent,
                                sensorType = sensor,
                                showValue = true,
                                showGraph = true,
                                graphColor = "DYNAMIC_ZONE",
                                sparklineSamples = emptyList(),
                                sparklineZoneThresholds = TrackingSparklineResolver.resolveSparklineZoneThresholds(
                                    sensorType = sensor,
                                    sportType = BSportType.RUN,
                                    graphColor = "DYNAMIC_ZONE",
                                    tuningConfig = TuningConfig(),
                                    signalQuality = null,
                                    totalWPrimeKj = 20.0,
                                    zoneTypeResolver = { _, _ -> null },
                                    zoneCutoffsResolver = { emptyList() }
                                )
                            ),
                            screenMode = ScreenMode.CONFIGURATION,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .testTag("config_preview_${sensor.name}")
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        for (sensor in formSensors) {
            composeTestRule.onNodeWithTag("config_preview_${sensor.name}").assertIsDisplayed()
        }
    }
}
