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
 */

package com.atrainingtracker.trainingtracker.ui.clusters

import android.app.Application
import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI and 9-language localization tests for [ClusterInfoDialog]
 * (ATT-2195 / ATT-3492 / REQ-UI-269 / REQ-SET-076 / TST-UI-228 / TST-SET-076).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class ClusterInfoDialogContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Tst("TST-UI-228", "TST-SET-076", "TST-UI-2815")
    @Test
    fun testClusterInfoDialog_rendersFingerprintInfoAndInvokesDismissBeforeNavigate() {
        val events = mutableListOf<String>()

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                ClusterInfoDialog(
                    onDismissRequest = { events.add("dismiss") },
                    onNavigateToAdvancedSettings = { events.add("navigate") }
                )
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.cluster_info_fingerprint_title))
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.cluster_info_open_advanced_tuning))
            .performScrollTo()
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()

        assertEquals(
            "onDismissRequest must execute strictly before onNavigateToAdvancedSettings (REQ-SET-076)",
            listOf("dismiss", "navigate"),
            events
        )
    }

    @Test
    fun testClusterInfoFingerprintDesc_existsWithoutXmlEntitiesAndWithNewlinesAcrossAll9Locales() {
        for (locale in LocalizationTestCache.LOCALES) {
            val rawContent = LocalizationTestCache.getStrings(locale)["cluster_info_fingerprint_desc"]
            assertNotNull("cluster_info_fingerprint_desc must exist in $locale", rawContent)
            assertFalse("cluster_info_fingerprint_desc in $locale must not be blank", rawContent!!.isBlank())
            assertFalse("Locale '$locale' must NOT use '&#10;' (ATT-2195)", rawContent.contains("&#10;"))
            assertTrue("Locale '$locale' must contain literal '\\n' escapes", rawContent.contains("\\n"))

            val newlineCount = rawContent.split("\\n").size - 1
            assertTrue("Locale '$locale': expected >= 4 '\\n' separators, found $newlineCount", newlineCount >= 4)
        }
    }
}
