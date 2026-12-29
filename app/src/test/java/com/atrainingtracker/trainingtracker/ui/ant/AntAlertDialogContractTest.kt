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

package com.atrainingtracker.trainingtracker.ui.ant

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.testing.Tst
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
 * Behavioral Compose UI tests validating Material 3 ANT alert dialogs and [AntDialogState]
 * (REQ-UI-323 / TST-UI-283 / TST-UI-2828.3).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class AntAlertDialogContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-283")
    fun testAntDialogState_hierarchy() {
        val missingAdapter: AntDialogState = AntDialogState.MissingAdapter
        assertNotNull(missingAdapter)

        val missingDependency: AntDialogState = AntDialogState.MissingDependency(
            dependencyName = "ANT Radio Service",
            packageName = "com.dsi.ant.service.socket"
        )
        assertTrue(missingDependency is AntDialogState.MissingDependency)
        val dep = missingDependency as AntDialogState.MissingDependency
        assertEquals("ANT Radio Service", dep.dependencyName)
        assertEquals("com.dsi.ant.service.socket", dep.packageName)
    }

    @Test
    @Tst("TST-UI-283")
    fun antMissingAdapterDialog_rendersLocalizedStringsAndDispatchesCallbacks() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var viewStatusClicks = 0
        var dismissClicks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                AntMissingAdapterDialog(
                    onViewStatus = { viewStatusClicks++ },
                    onDismiss = { dismissClicks++ }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.ant_missing_adapter_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.ant_missing_adapter_message)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.ant_dialog_view_status)).performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.ant_dialog_dismiss)).performClick()

        assertEquals(1, viewStatusClicks)
        assertEquals(1, dismissClicks)
    }

    @Test
    @Tst("TST-UI-283")
    fun antMissingDependencyDialog_rendersFormattedMessageAndDispatchesCallbacks() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val depName = "ANT Radio Service"
        var goToStoreClicks = 0
        var dismissClicks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                AntMissingDependencyDialog(
                    dependencyName = depName,
                    onGoToStore = { goToStoreClicks++ },
                    onDismiss = { dismissClicks++ }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.ant_missing_dependency_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(
            context.getString(R.string.ant_missing_dependency_message, depName)
        ).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.go_to_store)).performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.cancel)).performClick()

        assertEquals(1, goToStoreClicks)
        assertEquals(1, dismissClicks)
    }
}
