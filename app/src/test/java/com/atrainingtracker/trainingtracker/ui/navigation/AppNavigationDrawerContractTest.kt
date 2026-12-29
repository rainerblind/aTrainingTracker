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

package com.atrainingtracker.trainingtracker.ui.navigation

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Behavioral Compose UI & runtime resource verification suite for `REQ-UI-487` (`TST-UI-487`)
 * and `REQ-UI-496` (`TST-UI-496`): Navigation Drawer Units Disambiguation, Health Connect item,
 * Imperial parity, distinct Bike Power iconography, and drawer rendering.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class AppNavigationDrawerContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun localizedContext(locale: Locale): Context {
        val base = ApplicationProvider.getApplicationContext<Context>()
        return base.createConfigurationContext(
            Configuration(base.resources.configuration).apply { setLocale(locale) }
        )
    }

    @Test
    @Tst("TST-UI-487.1")
    fun testGermanNavigationDrawerUnitsDisambiguation() {
        val deCtx = localizedContext(Locale.GERMAN)
        val prefsUnits = deCtx.getString(R.string.prefsUnitsTitle)
        val tabWorkouts = deCtx.getString(R.string.tab_workouts)

        assertEquals("prefsUnitsTitle in German must be 'Maßeinheiten'", "Maßeinheiten", prefsUnits)
        assertEquals("tab_workouts in German must be 'Einheiten'", "Einheiten", tabWorkouts)
        assertNotEquals("prefsUnitsTitle must not collide with tab_workouts in German", prefsUnits, tabWorkouts)

        val enCtx = localizedContext(Locale.ENGLISH)
        assertEquals("Units", enCtx.getString(R.string.prefsUnitsTitle))
        assertEquals("Workouts", enCtx.getString(R.string.tab_workouts))
    }

    @Test
    @Tst("TST-SET-103.4")
    fun testHealthConnectNavigationDrawerContract() {
        assertEquals(SettingsBottomSheetType.HEALTH_CONNECT, NavRoutes.toBottomSheetType(R.id.drawer_health_connect))

        val groups = createDrawerGroups(R.string.tab_start)
        val onlineCommunitiesGroup = groups.firstOrNull { it.titleRes == R.string.prefsOnlineCommunities }
        assertNotNull("prefsOnlineCommunities group must exist", onlineCommunitiesGroup)
        val healthConnectItem = onlineCommunitiesGroup!!.items.firstOrNull { it.id == R.id.drawer_health_connect }
        assertNotNull("drawer_health_connect item must exist in online communities group", healthConnectItem)
        assertEquals(R.drawable.ic_health_connect, healthConnectItem!!.iconRes)
        assertEquals(R.string.health_connect_title, healthConnectItem.titleRes)
        assertEquals(false, healthConnectItem.tintIcon)
    }

    @Test
    @Tst("TST-UI-487.2")
    fun testUnitsSettingsDialogImperialLocalizationParity() {
        assertEquals("Imperial (Meilen)", localizedContext(Locale.GERMAN).getString(R.string.units_type_imperial))
        assertEquals("ヤードポンド法 (マイル)", localizedContext(Locale.JAPANESE).getString(R.string.units_type_imperial))
        assertEquals("imperial (mile)", localizedContext(Locale.ENGLISH).getString(R.string.units_type_imperial))
    }

    @Test
    @Tst("TST-UI-487.3")
    fun testActivityTypeBikePowerIconDistinctness() {
        assertEquals(R.drawable.bsport_bike_power, ActivityType.BIKE_POWER.logoId)
        assertEquals(R.drawable.bsport_bike, ActivityType.BIKE_SPEED_AND_CADENCE.logoId)
        assertNotEquals(ActivityType.BIKE_POWER.logoId, ActivityType.BIKE_SPEED_AND_CADENCE.logoId)
    }

    @Test
    @Tst("TST-UI-496.1")
    fun drawerHeaderAndItems_renderAndDispatchSelection() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var selectedId: Int? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
                Surface {
                    AppNavigationDrawer(
                        selectedItemId = R.id.drawer_start_tracking,
                        startTrackingTitleRes = R.string.tab_start,
                        onItemSelected = { selectedId = it }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.TrainingTracker)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.tab_workouts)).assertIsDisplayed().performClick()
        assertEquals(R.id.drawer_workouts, selectedId)
    }
}
