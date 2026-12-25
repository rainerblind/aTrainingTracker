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

package com.atrainingtracker.trainingtracker.ui.routes

import android.app.Application
import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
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
 * Behavioral Compose UI and 9-locale localization tests for [BatchImportSportTypeDialog]
 * (REQ-MAP-053.6, TST-MAP-056.4).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class BatchImportSportTypeDialogTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Tst("TST-MAP-056.4", "TST-UI-2815")
    @Test
    fun testBatchSportModeEnum_containsExpectedVariants() {
        val values = BatchSportMode.entries.map { it.name }
        assertEquals(listOf("ALL", "INDIVIDUAL"), values)
    }

    @Test
    fun testBatchImportSportTypeDialog_togglesModesAndDispatchesCallbacks() {
        var confirmedMode: BatchSportMode? = null
        var confirmedSport: BSportType? = null
        var dismissed = false

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                BatchImportSportTypeDialog(
                    routeCount = 4,
                    onConfirm = { mode, sport ->
                        confirmedMode = mode
                        confirmedSport = sport
                    },
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.batch_import_dialog_title_format, 4)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.batch_import_mode_individual))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.batch_import_action_continue))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()

        assertEquals(BatchSportMode.INDIVIDUAL, confirmedMode)
        assertEquals(BSportType.UNKNOWN, confirmedSport)

        composeTestRule.onNodeWithText(context.getString(R.string.cancel))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertTrue(dismissed)
    }

    @Test
    fun testAllRequiredBatchImportStrings_existInValues() {
        val expectedKeys = listOf(
            "batch_import_dialog_title_format",
            "batch_import_mode_all",
            "batch_import_mode_individual",
            "batch_import_individual_hint",
            "batch_import_action_import",
            "batch_import_action_continue",
            "batch_import_individual_progress_format",
            "batch_import_skip_route"
        )

        for (locale in LocalizationTestCache.LOCALES) {
            val strings = LocalizationTestCache.getStrings(locale)
            for (key in expectedKeys) {
                val value = strings[key]
                assertNotNull("Key '$key' must exist in locale $locale", value)
                assertTrue("Key '$key' must not be blank in locale $locale", value!!.isNotBlank())
            }
        }
    }
}
