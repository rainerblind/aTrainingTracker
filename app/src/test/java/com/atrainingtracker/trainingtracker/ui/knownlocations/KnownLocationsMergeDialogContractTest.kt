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

package com.atrainingtracker.trainingtracker.ui.knownlocations

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI and 9-language localization tests for [KnownLocationMergeSelectionDialog]
 * and [KnownLocationMergeConfirmationDialog] (ATT-5889 / REQ-SET-095 / TST-SET-095.4).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class KnownLocationsMergeDialogContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    private fun containsEmoji(text: String): Boolean {
        return text.codePoints().anyMatch { cp ->
            (cp in 0x1F000..0x1FAFF) || (cp in 0x2600..0x27BF) || cp == 0xFE0F || cp == 0x200D
        }
    }

    private fun createLocation(id: Long, name: String, isHome: Boolean = false, isLocked: Boolean = false): KnownLocationItem {
        return KnownLocationItem(
            id = id,
            name = name,
            altitude = 500.0,
            radius = 200,
            latLng = LatLng(48.0, 11.0),
            hitCount = 5,
            isLocked = isLocked,
            source = if (isLocked) ElevationSource.MANUAL_USER else ElevationSource.AUTO_LEARNED,
            isHome = isHome
        )
    }

    @Tst("TST-SET-095.4", "TST-UI-2815")
    @Test
    fun testTwoStepMergeDialogFlow_selectCandidateOpensConfirmationAndConfirmsCleanly() {
        val source = createLocation(1L, "Doorway", isLocked = true)
        val target = createLocation(2L, "Driveway")
        var locationToMerge by mutableStateOf<KnownLocationItem?>(source)
        var pendingMergePair by mutableStateOf<Pair<KnownLocationItem, KnownLocationItem>?>(null)
        var mergedPair: Pair<Long, Long>? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                locationToMerge?.let { src ->
                    KnownLocationMergeSelectionDialog(
                        source = src,
                        candidates = listOf(target to 35.0),
                        onSelectTarget = { chosen ->
                            pendingMergePair = src to chosen
                            locationToMerge = null
                        },
                        onDismiss = { locationToMerge = null }
                    )
                }
                pendingMergePair?.let { (src, tgt) ->
                    KnownLocationMergeConfirmationDialog(
                        source = src,
                        target = tgt,
                        onConfirm = {
                            mergedPair = src.id to tgt.id
                            pendingMergePair = null
                        },
                        onDismiss = { pendingMergePair = null }
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("location_merge_candidates_list").assertIsDisplayed()
        composeTestRule.onNodeWithTag("location_merge_candidate_2")
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()

        assertNull("Selection sheet must close on candidate tap", locationToMerge)
        assertNotNull("Confirmation dialog must open immediately on first tap", pendingMergePair)
        composeTestRule.onNodeWithTag("location_merge_confirm_button")
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()

        assertEquals(1L to 2L, mergedPair)
        assertNull(pendingMergePair)
    }

    @Test
    fun testMergeConfirmationDialog_cancelDismissesWithoutConfirm() {
        val source = createLocation(1L, "Doorway")
        val target = createLocation(2L, "Driveway")
        var dismissed = false
        var confirmed = false

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                KnownLocationMergeConfirmationDialog(
                    source = source,
                    target = target,
                    onConfirm = { confirmed = true },
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeTestRule.onNodeWithText("Doorway", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("location_merge_cancel_button")
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertTrue(dismissed)
        assertFalse(confirmed)
    }

    @Test
    fun test9LanguageLocalizationParity_knownLocationsMergeStrings() {
        val requiredKeys = listOf(
            "known_locations_menu_merge",
            "known_locations_merge_select_target_title",
            "known_locations_merge_distance_away",
            "known_locations_merge_no_candidates",
            "known_locations_merge_dialog_title",
            "known_locations_merge_dialog_message",
            "known_locations_merge_pinned_notice",
            "known_locations_merge_action"
        )

        for (locale in LocalizationTestCache.LOCALES) {
            val strings = LocalizationTestCache.getStrings(locale)
            for (key in requiredKeys) {
                val value = strings[key]
                assertNotNull("Key '$key' must exist in $locale/strings.xml", value)
                assertFalse("Key '$key' in $locale must NOT contain emojis (ATT-5400)", containsEmoji(value!!))

                if (key == "known_locations_merge_distance_away" || key == "known_locations_merge_pinned_notice") {
                    assertTrue("Key '$key' in $locale must contain %1\$s", value.contains("%1\$s"))
                }
                if (key == "known_locations_merge_dialog_message") {
                    assertTrue("Key '$key' in $locale must contain %1\$s, %2\$s, %3\$s",
                        value.contains("%1\$s") && value.contains("%2\$s") && value.contains("%3\$s"))
                }
            }
        }
    }
}
