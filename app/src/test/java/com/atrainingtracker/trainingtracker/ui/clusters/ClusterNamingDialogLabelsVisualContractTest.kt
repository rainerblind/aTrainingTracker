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
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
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
 * Behavioral Compose UI and 9-language localization tests for [EditWorkoutClusterDialog]
 * favorite-route naming prompts (ATT-5664 / REQ-UI-123 / TST-UI-078).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class ClusterNamingDialogLabelsVisualContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    private fun containsEmoji(text: String): Boolean {
        return text.codePoints().anyMatch { cp ->
            (cp in 0x1F000..0x1FAFF) || (cp in 0x2600..0x27BF) || cp == 0xFE0F || cp == 0x200D
        }
    }

    @Tst("TST-UI-078", "TST-UI-2815")
    @Test
    fun testEditWorkoutClusterDialog_rendersFavoriteRouteCreationLabelsAndCreatesNewCluster() {
        var createdName: String? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                EditWorkoutClusterDialog(
                    currentClusterId = -1L,
                    candidates = emptyList(),
                    initialWorkoutName = "Morning Loop",
                    onSelectCluster = {},
                    onUnassignCluster = {},
                    onCreateNewCluster = { name, _ -> createdName = name },
                    onDismiss = {},
                    sportNameResolver = { "Cycling" },
                    bSportTypeResolver = { BSportType.BIKE }
                )
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.cluster_naming__create_new))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.cluster_naming__new_name_prompt)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.cluster_naming__new_route_name_label)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.OK))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()

        assertEquals("Morning Loop", createdName)
    }

    @Test
    fun testClusterNamingStrings_existWithoutEmojisAcrossAll9Locales() {
        val keys = listOf(
            "cluster_naming__assignment_label",
            "cluster_naming__new_name_prompt",
            "cluster_naming__new_route_name_label",
            "cluster_naming__found_recurring"
        )
        for (locale in LocalizationTestCache.LOCALES) {
            val strings = LocalizationTestCache.getStrings(locale)
            for (key in keys) {
                val rawContent = strings[key]
                assertNotNull("Key '$key' must exist in $locale/strings.xml", rawContent)
                assertFalse("Key '$key' in $locale must not be blank", rawContent!!.isBlank())
                assertFalse("Key '$key' in $locale must not contain emojis (ATT-5400)", containsEmoji(rawContent))
            }
            val recurring = strings["cluster_naming__found_recurring"]!!
            assertTrue("cluster_naming__found_recurring in $locale must contain '%1\$s'", recurring.contains("%1\$s"))
        }
    }

    @Test
    fun testGermanAndEnglishStrings_explicitlyReferenceFavoriteRoute() {
        val de = LocalizationTestCache.getStrings("values-de")
        assertEquals("Bestehende Lieblingsstrecke auswählen:", de["cluster_naming__assignment_label"])
        assertEquals("Oder neue Lieblingsstrecke anlegen:", de["cluster_naming__new_name_prompt"])
        assertEquals("Name der neuen Lieblingsstrecke", de["cluster_naming__new_route_name_label"])
        assertEquals("Nicht automatisch zuweisbare Strecke vom %1\$s.", de["cluster_naming__found_recurring"])

        val en = LocalizationTestCache.getStrings("values")
        assertEquals("Select existing favorite route:", en["cluster_naming__assignment_label"])
        assertEquals("Or create a new favorite route:", en["cluster_naming__new_name_prompt"])
        assertEquals("New Favorite Route Name", en["cluster_naming__new_route_name_label"])
        assertEquals("Unassigned route from %1\$s.", en["cluster_naming__found_recurring"])
    }
}
