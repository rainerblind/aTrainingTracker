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

package com.atrainingtracker.trainingtracker.ui.components.workoutdetails

import android.app.Application
import android.content.Context
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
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

/**
 * Behavioral Compose UI & unit verification suite for [WorkoutDetails] single-line Coggan power
 * row, feature-flag gating, and battery omission (`REQ-UI-415`, `REQ-UI-424`, `TST-UI-378`, `TST-UI-388`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class WorkoutDetailsLayoutTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun createBaseData(
        normalizedPowerWatts: Double? = null,
        intensityFactor: Double? = null,
        tss: Double? = null,
        workKj: Double? = null,
        avgPowerToWeight: Double? = null,
        variabilityIndex: Double? = null,
        efficiencyFactor: Double? = null,
        minWPrimeBalKj: Double? = null,
        minWPrimeBalPct: Double? = null
    ): WorkoutDetailsData = WorkoutDetailsData(
        totalDistance = 42_000.0,
        maxDisplacement = 18_000.0,
        activeTimeSec = 5400,
        totalTimeSec = 5700,
        avgSpeedMps = 7.78,
        bSportType = BSportType.BIKE,
        ascentMeters = 500,
        descentMeters = 480,
        normalizedPowerWatts = normalizedPowerWatts,
        intensityFactor = intensityFactor,
        tss = tss,
        workKj = workKj,
        avgPowerToWeight = avgPowerToWeight,
        variabilityIndex = variabilityIndex,
        efficiencyFactor = efficiencyFactor,
        minWPrimeBalKj = minWPrimeBalKj,
        minWPrimeBalPct = minWPrimeBalPct
    )

    @Test
    @Tst("TST-UI-378.1")
    fun resolvePowerMetricSlots_fullCogganAndGatingCases() {
        val full = createBaseData(
            normalizedPowerWatts = 220.0,
            intensityFactor = 0.85,
            tss = 95.0,
            workKj = 1100.0,
            avgPowerToWeight = 3.1,
            variabilityIndex = 1.05
        )
        assertEquals(
            listOf(PowerMetricSlot.NORMALIZED_POWER, PowerMetricSlot.INTENSITY_FACTOR, PowerMetricSlot.TSS),
            resolvePowerMetricSlots(full, enableCogganPowerMetrics = true)
        )
        assertTrue(resolvePowerMetricSlots(full, enableCogganPowerMetrics = false).isEmpty())

        val npOnly = createBaseData(normalizedPowerWatts = 220.0, workKj = 1100.0, avgPowerToWeight = 3.1)
        assertEquals(listOf(PowerMetricSlot.NORMALIZED_POWER), resolvePowerMetricSlots(npOnly, enableCogganPowerMetrics = true))

        val noNp = createBaseData(workKj = 1100.0, avgPowerToWeight = 3.1)
        assertTrue(resolvePowerMetricSlots(noNp, enableCogganPowerMetrics = true).isEmpty())
    }

    @Test
    @Tst("TST-UI-388.2")
    fun workoutDetails_rendersEnabledSectionsAndOmitsDisabledOrNullSections() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val data = createBaseData(
            normalizedPowerWatts = 220.0,
            intensityFactor = 0.85,
            tss = 95.0,
            efficiencyFactor = 1.48,
            minWPrimeBalKj = null,
            minWPrimeBalPct = null
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    WorkoutDetails(
                        data = data,
                        enableCogganPowerMetrics = true,
                        showCogganPowerInWorkoutSummary = true,
                        enableAerobicEfficiencyModel = true,
                        showAerobicEfficiencyInWorkoutSummary = false,
                        enableCriticalPowerModel = true,
                        showCriticalPowerInWorkoutSummary = true
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Coggan Power visible
        composeTestRule.onNodeWithText(context.getString(R.string.normalized_power_short)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.tss_short)).assertIsDisplayed()

        // Aerobic efficiency hidden because showAerobicEfficiencyInWorkoutSummary = false
        composeTestRule.onNodeWithText(context.getString(R.string.workout_ef_short)).assertDoesNotExist()

        // Anaerobic battery hidden because minWPrimeBalKj/Pct are null
        composeTestRule.onNodeWithText(context.getString(R.string.workout_w_prime_min_kj_label)).assertDoesNotExist()
    }

    @Test
    @Tst("TST-TRK-031.7")
    fun workoutDetails_rendersAnaerobicBatteryWhenWPrimePresent() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val data = createBaseData(
            normalizedPowerWatts = 240.0,
            minWPrimeBalKj = 12.4,
            minWPrimeBalPct = 62.0
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    WorkoutDetails(
                        data = data,
                        enableCriticalPowerModel = true,
                        showCriticalPowerInWorkoutSummary = true
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.workout_w_prime_min_kj_label)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.workout_w_prime_min_pct_label)).assertIsDisplayed()
    }
}
