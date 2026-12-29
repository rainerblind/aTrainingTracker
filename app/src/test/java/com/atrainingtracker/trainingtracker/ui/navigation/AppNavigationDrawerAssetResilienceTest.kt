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
import androidx.appcompat.content.res.AppCompatResources
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI & asset resilience tests for [AppNavigationDrawer] verifying logo
 * resource resolution and drawer rendering without crashing (ATT-3164 / REQ-UI-312 / TST-UI-272).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class AppNavigationDrawerAssetResilienceTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-272")
    fun testLogo512ResourceResolvesCleanly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue("R.drawable.logo_512 must be a positive non-zero resource ID", R.drawable.logo_512 > 0)
        assertNotNull(
            "R.drawable.logo_512 must resolve cleanly via Android resources",
            AppCompatResources.getDrawable(context, R.drawable.logo_512)
        )
    }

    @Test
    @Tst("TST-UI-272")
    fun appNavigationDrawer_rendersHeaderAndItemsWithoutAssetCrash() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    AppNavigationDrawer(
                        selectedItemId = R.id.drawer_start_tracking,
                        startTrackingTitleRes = R.string.tab_start,
                        onItemSelected = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.TrainingTracker)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.tab_start)).assertIsDisplayed()
    }
}
