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

package com.atrainingtracker.trainingtracker.ui.settings.healthconnect

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI & intent-helper test suite for [HealthConnectRationaleSheet]
 * (`REQ-SET-100.2`, `TST-SET-100.4`, `ATT-10167`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class HealthConnectRationaleSheetTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Tst("TST-SET-100.4")
    @Test
    fun isHealthConnectRationaleIntent_classifiesActionsAndCategoriesAccurately_tstSet100_4() {
        assertFalse(isHealthConnectRationaleIntent(null))
        assertFalse(isHealthConnectRationaleIntent(Intent(Intent.ACTION_MAIN)))
        assertFalse(isHealthConnectRationaleIntent(Intent(ACTION_VIEW_HEALTH_CONNECT_PERMISSION_USAGE)))

        assertTrue(isHealthConnectRationaleIntent(Intent(ACTION_SHOW_HEALTH_CONNECT_PERMISSIONS_RATIONALE)))

        val usageIntent = Intent(ACTION_VIEW_HEALTH_CONNECT_PERMISSION_USAGE).apply {
            addCategory(CATEGORY_HEALTH_CONNECT_PERMISSIONS)
        }
        assertTrue(isHealthConnectRationaleIntent(usageIntent))
    }

    @Tst("TST-SET-100.4")
    @Test
    fun healthConnectRationaleSheet_english_rendersSectionsAndDispatchesCallbacks_tstSet100_4() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var openPolicyClicks = 0
        var dismissClicks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                HealthConnectRationaleSheet(
                    onOpenPrivacyPolicy = { openPolicyClicks++ },
                    onDismiss = { dismissClicks++ }
                )
            }
        }

        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.health_connect_rationale_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.health_connect_rationale_write_heading))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.health_connect_rationale_read_heading))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.health_connect_rationale_limited_use_heading))
            .performScrollTo()
            .assertIsDisplayed()

        composeTestRule.onNodeWithTag("health_connect_rationale_open_policy_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, openPolicyClicks)

        composeTestRule.onNodeWithTag("health_connect_rationale_close_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, dismissClicks)
    }

    @Tst("TST-SET-100.4")
    @Test
    @Config(application = Application::class, qualifiers = "de-rDE-w360dp-h780dp-xhdpi")
    fun healthConnectRationaleSheet_germanNarrowViewport_rendersLocalizedActions_tstSet100_4() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                HealthConnectRationaleSheet(
                    onOpenPrivacyPolicy = {},
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.health_connect_rationale_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.health_connect_rationale_open_privacy_policy))
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.close)).assertIsDisplayed()
    }

    @Tst("TST-SET-100.4")
    @Test
    fun openPrivacyPolicySafely_launchesMasterUrlAndHandlesMissingBrowser_tstSet100_4() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val launched = openPrivacyPolicySafely(app)
        assertTrue(launched)

        val startedIntent = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, startedIntent.action)
        assertEquals(
            "https://github.com/rainerblind/aTrainingTracker/blob/master/privacy.md",
            startedIntent.dataString
        )

        val throwingContext = object : ContextWrapper(app) {
            override fun startActivity(intent: Intent?) {
                throw ActivityNotFoundException("No browser installed")
            }
        }
        assertFalse(openPrivacyPolicySafely(throwingContext))
    }
}
