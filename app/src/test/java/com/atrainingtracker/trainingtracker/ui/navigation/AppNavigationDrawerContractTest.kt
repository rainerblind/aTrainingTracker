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
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.AmoledDarkColorScheme
import com.atrainingtracker.trainingtracker.ui.theme.AmoledSurface
import com.atrainingtracker.trainingtracker.ui.theme.DarkColorScheme
import com.atrainingtracker.trainingtracker.ui.theme.DarkOnSurface
import com.atrainingtracker.trainingtracker.ui.theme.DarkSurface
import com.atrainingtracker.trainingtracker.ui.theme.LightColorScheme
import com.atrainingtracker.trainingtracker.ui.theme.LightSurface
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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

    @Test
    @Tst("TST-UI-2820.1")
    fun drawerUnselectedItemColor_restoresNavyInLightAndPreservesHighContrastInDarkAndAmoled() {
        val lightUnselected = resolveDrawerUnselectedColor(LightColorScheme)
        val darkUnselected = resolveDrawerUnselectedColor(DarkColorScheme)
        val amoledUnselected = resolveDrawerUnselectedColor(AmoledDarkColorScheme)

        assertEquals(
            "Light mode drawer unselected color must restore canonical navy #000080 (ATT-11042)",
            Color(0xFF000080),
            lightUnselected
        )
        assertEquals(TTColor.NavigationDrawerUnselectedLight, lightUnselected)
        assertEquals(
            "Dark mode drawer unselected color must preserve DarkOnSurface (#E3E2E6)",
            DarkOnSurface,
            darkUnselected
        )
        assertEquals(
            "AMOLED mode drawer unselected color must preserve pure white (#FFFFFF)",
            Color.White,
            amoledUnselected
        )
        assertTrue(
            "Light navy unselected color must meet WCAG AAA (>= 7.0:1) on LightSurface",
            TTColor.calculateContrastRatio(lightUnselected, LightSurface) >= 7.0
        )
        assertTrue(
            "Dark unselected color must meet WCAG AAA (>= 7.0:1) on DarkSurface",
            TTColor.calculateContrastRatio(darkUnselected, DarkSurface) >= 7.0
        )
        assertTrue(
            "AMOLED unselected color must meet WCAG AAA (>= 7.0:1) on AmoledSurface",
            TTColor.calculateContrastRatio(amoledUnselected, AmoledSurface) >= 7.0
        )

        val item = DrawerItemConfig(
            id = R.id.drawer_workouts,
            iconRes = R.drawable.ic_save_to_disc,
            titleRes = R.string.tab_workouts,
            tintIcon = true
        )

        composeTestRule.setContent {
            Column {
                ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                    Surface(modifier = Modifier.testTag("drawer_item_light_unselected")) {
                        DrawerItemView(item = item, isSelected = false, onClick = {})
                    }
                    Surface(modifier = Modifier.testTag("drawer_item_light_selected")) {
                        DrawerItemView(item = item, isSelected = true, onClick = {})
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = false, setWindowColors = false) {
                    Surface(modifier = Modifier.testTag("drawer_item_dark_unselected")) {
                        DrawerItemView(item = item, isSelected = false, onClick = {})
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = true, setWindowColors = false) {
                    Surface(modifier = Modifier.testTag("drawer_item_amoled_unselected")) {
                        DrawerItemView(item = item, isSelected = false, onClick = {})
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        fun countPixels(tag: String, predicate: (Int, Int, Int) -> Boolean): Int {
            val bmp = composeTestRule.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
            var hits = 0
            for (y in 0 until bmp.height) {
                for (x in 0 until bmp.width) {
                    val px = bmp.getPixel(x, y)
                    val r = (px shr 16) and 0xFF
                    val g = (px shr 8) and 0xFF
                    val b = px and 0xFF
                    if (predicate(r, g, b)) hits++
                }
            }
            return hits
        }

        val lightNavyPixels = countPixels("drawer_item_light_unselected") { r, g, b ->
            b in 90..155 && r < 40 && g < 40 && (b - r) >= 60
        }
        val lightNeutralBlackPixels = countPixels("drawer_item_light_unselected") { r, g, b ->
            r < 50 && g < 50 && b < 50
        }
        val lightSelectedPrimaryPixels = countPixels("drawer_item_light_selected") { r, g, b ->
            b > 190 && g in 65..145 && r < 60
        }
        val darkLightTextPixels = countPixels("drawer_item_dark_unselected") { r, g, b ->
            r > 180 && g > 180 && b > 180
        }
        val amoledWhiteTextPixels = countPixels("drawer_item_amoled_unselected") { r, g, b ->
            r > 210 && g > 210 && b > 210
        }

        assertTrue(
            "Light unselected DrawerItemView must render navy dark blue (#000080) pixels (hits=$lightNavyPixels)",
            lightNavyPixels > 100
        )
        assertEquals(
            "Light unselected DrawerItemView must not render neutral near-black (#1B1B1F) pixels",
            0,
            lightNeutralBlackPixels
        )
        assertTrue(
            "Light selected DrawerItemView must keep vibrant primary blue (#1464F4) pixels (hits=$lightSelectedPrimaryPixels)",
            lightSelectedPrimaryPixels > 100
        )
        assertTrue(
            "Dark unselected DrawerItemView must render crisp light text/icon pixels (hits=$darkLightTextPixels)",
            darkLightTextPixels > 100
        )
        assertTrue(
            "AMOLED unselected DrawerItemView must render crisp white text/icon pixels (hits=$amoledWhiteTextPixels)",
            amoledWhiteTextPixels > 100
        )
    }
}
