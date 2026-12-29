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

package com.atrainingtracker.trainingtracker.ui.help

import android.app.Application
import android.content.Context
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.VectorDrawable
import androidx.appcompat.content.res.AppCompatResources
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI & vector drawable verification for [TipsGuideScreen] and [TipsGuideData]
 * (ATT-2276 / REQ-UI-432 / TST-UI-397.3).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class TipsGuideScreenContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-397.3")
    fun testTipsCountAndIntegrity() {
        val tips = TipsGuideData.TIPS
        assertEquals("Tips guide must contain exactly 8 curated power tips", 8, tips.size)
        assertEquals("All 8 tips must have distinct identifiers", 8, tips.map { it.id }.toSet().size)

        tips.forEach { tip ->
            assertNotNull("Tip id cannot be null", tip.id)
            assertTrue("Tip title resource must be valid", tip.titleRes != 0)
            assertTrue("Tip subtitle resource must be valid", tip.subtitleRes != 0)
            assertTrue("Tip description resource must be valid", tip.descriptionRes != 0)
            assertTrue("Tip action resource must be valid", tip.actionRes != 0)
            assertTrue("Tip icon resource must be valid", tip.iconRes != 0)
            assertTrue("Tip targetRoute cannot be empty", tip.targetRoute.isNotBlank())
        }
    }

    @Test
    @Tst("TST-UI-397.3")
    fun testCuratedTipsContentAndRouteMapping() {
        val tipsMap = TipsGuideData.TIPS.associateBy { it.id }

        assertEquals(NavRoutes.LOCATIONS, tipsMap["routes_clustering"]?.targetRoute)
        assertEquals(NavRoutes.SENSORS, tipsMap["sensors_failover"]?.targetRoute)
        assertEquals(NavRoutes.TRACKING_LAYOUTS, tipsMap["cockpit_customization"]?.targetRoute)
        assertEquals(NavRoutes.SEGMENTS, tipsMap["live_segments"]?.targetRoute)
        assertEquals(NavRoutes.EQUIPMENT, tipsMap["gear_tracking"]?.targetRoute)
        assertEquals(NavRoutes.trainingZones(), tipsMap["training_zones"]?.targetRoute)
        assertEquals(NavRoutes.BACKUP_RESTORE, tipsMap["data_backup"]?.targetRoute)
        assertEquals(NavRoutes.SPORT_TYPES, tipsMap["sport_types"]?.targetRoute)
    }

    @Test
    @Tst("TST-UI-397.3")
    fun testAllTipDrawablesResolveAsVectorOrLayerDrawables() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val iconIds = TipsGuideData.TIPS.map { it.iconRes } + R.drawable.ic_tips_and_updates
        iconIds.forEach { resId ->
            val drawable = AppCompatResources.getDrawable(context, resId)
            assertNotNull("Tip drawable $resId must resolve", drawable)
            assertTrue(
                "Tip drawable $resId must be vector or layer-list (actual=${drawable?.javaClass?.simpleName})",
                drawable is VectorDrawable || drawable is LayerDrawable ||
                    drawable?.javaClass?.simpleName?.contains("Vector") == true
            )
        }
    }

    @Test
    @Tst("TST-UI-397.3")
    fun tipsGuideScreen_rendersFirstCuratedTip() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                TipsGuideScreen(
                    onNavigateToRoute = {},
                    onNavigateBack = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        val firstTipTitle = context.getString(TipsGuideData.TIPS.first().titleRes)
        composeTestRule.onNodeWithText(firstTipTitle).assertIsDisplayed()
    }
}
