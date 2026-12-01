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

package com.atrainingtracker.trainingtracker.ui.aftermath

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.AnnotatedString
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Regression unit and behavioral Compose UI tests for tab renaming in [WorkoutDetailTabsConfigSheet]
 * under asynchronous, delayed, and out-of-order DataStore round-trips (`REQ-UI-408.5`, `TST-UI-371`, `ATT-9981`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class WorkoutDetailTabsConfigRenameUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun draftState_ignoresDelayedAndOutOfOrderEchoesWhilePreservingActiveTypingAndSpaces() {
        val persisted = mutableListOf<List<WorkoutDetailTabConfig>>()
        val state = WorkoutDetailTabsDraftState(
            initialTabs = WorkoutDetailTabConfig.DEFAULT_TABS,
            initialSelectedTabId = "tab_overview",
            onPersistTabs = { persisted.add(it) },
            onResetDefaults = {}
        )

        // Rapid typing with trailing space before pause
        state.onRenameInput("M")
        state.onRenameInput("My")
        state.onRenameInput("My ")
        assertEquals("My ", state.renameDraft)
        assertTrue(state.hasPendingRename)

        // Debounce persist trims persisted value without clobbering active trailing space in draft
        state.commitAndPersistRename(trimDraftUi = false)
        assertEquals(1, persisted.size)
        assertEquals("My", persisted[0][0].customTitle)
        assertEquals("My ", state.renameDraft)
        assertFalse(state.hasPendingRename)

        // User continues typing while DataStore echo for "My" has not yet arrived
        state.onRenameInput("My T")
        state.onRenameInput("My Tour")
        state.commitAndPersistRename(trimDraftUi = false)
        assertEquals(2, persisted.size)
        assertEquals("My Tour", persisted[1][0].customTitle)

        // Out-of-order: latest echo ("My Tour") arrives first, then stale echo ("My") arrives late!
        state.onExternalTabsChanged(persisted[1])
        state.onExternalTabsChanged(persisted[0])

        assertEquals("My Tour", state.renameDraft)
        assertEquals("My Tour", state.currentTab.customTitle)
    }

    @Test
    fun draftState_preservesPendingRenameAcrossStructuralMutationsAndDeduplicatesDismissFlush() {
        val persisted = mutableListOf<List<WorkoutDetailTabConfig>>()
        val state = WorkoutDetailTabsDraftState(
            initialTabs = WorkoutDetailTabConfig.DEFAULT_TABS,
            initialSelectedTabId = "tab_overview",
            onPersistTabs = { persisted.add(it) },
            onResetDefaults = {}
        )

        // Type rename with newline + surrounding spaces, then immediately toggle a section without waiting for debounce
        state.onRenameInput("  Berg\nTour  ")
        state.onToggleSection(WorkoutDetailSectionType.ZONES)

        assertEquals(1, persisted.size)
        assertEquals("Berg Tour", persisted[0][0].customTitle)
        assertTrue(WorkoutDetailSectionType.ZONES in persisted[0][0].sections)
        assertEquals("Berg Tour", state.renameDraft)

        // Calling dismiss flush repeatedly after no further changes must be a no-op
        state.commitAndPersistRename(trimDraftUi = true)
        state.commitAndPersistRename(trimDraftUi = true)
        assertEquals(1, persisted.size)
    }

    @Test
    fun draftState_resetDefaultsClearsSameTabIdDraftAndIgnoresStalePreResetEcho() {
        val persisted = mutableListOf<List<WorkoutDetailTabConfig>>()
        var resetCount = 0
        val state = WorkoutDetailTabsDraftState(
            initialTabs = WorkoutDetailTabConfig.DEFAULT_TABS,
            initialSelectedTabId = "tab_overview",
            onPersistTabs = { persisted.add(it) },
            onResetDefaults = { resetCount += 1 }
        )

        state.onRenameInput("Custom Overview")
        state.commitAndPersistRename(trimDraftUi = false)
        val preResetSnapshot = persisted.last()
        val epochBeforeReset = state.resetEpoch

        // Click Reset to defaults while still on tab_overview (same tab.id!)
        state.onResetDefaultsClick()
        assertEquals(1, resetCount)
        assertEquals("", state.renameDraft)
        assertEquals("", state.currentTab.customTitle)
        assertEquals(0, state.safeSelectedIndex)
        assertTrue(state.resetEpoch > epochBeforeReset)

        // Stale pre-reset DataStore write completes after Reset -> must be ignored!
        state.onExternalTabsChanged(preResetSnapshot)
        assertEquals("", state.renameDraft)
        assertEquals("", state.currentTab.customTitle)
    }

    @Test
    fun draftState_syncsIdleExternalHydrationWhilePreservingSelectedTabId() {
        val state = WorkoutDetailTabsDraftState(
            initialTabs = WorkoutDetailTabConfig.DEFAULT_TABS,
            initialSelectedTabId = "tab_zones",
            onPersistTabs = {},
            onResetDefaults = {}
        )
        assertEquals("tab_zones", state.currentTab.id)
        assertEquals("", state.renameDraft)

        val hydrated = WorkoutDetailTabConfig.renameTab(
            WorkoutDetailTabConfig.moveTab(WorkoutDetailTabConfig.DEFAULT_TABS, 2, 1),
            1,
            "Leistungszonen"
        )
        state.onExternalTabsChanged(hydrated)

        assertEquals("tab_zones", state.currentTab.id)
        assertEquals(1, state.safeSelectedIndex)
        assertEquals("Leistungszonen", state.renameDraft)
    }

    @Test
    fun composeSheet_rapidTypingBackspaceAndGermanUnicodeSurviveDelayedOutOfOrderDataStoreEchoes() {
        var externalTabs by mutableStateOf(WorkoutDetailTabConfig.DEFAULT_TABS)
        val pendingWrites = mutableListOf<List<WorkoutDetailTabConfig>>()
        var showSheet by mutableStateOf(true)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                if (showSheet) {
                    WorkoutDetailTabsConfigSheet(
                        tabs = externalTabs,
                        initialSelectedTabId = "tab_overview",
                        onTabsChange = { updated ->
                            // Intentionally withhold updating externalTabs to simulate async DataStore latency
                            pendingWrites.add(updated)
                        },
                        onResetDefaults = { externalTabs = WorkoutDetailTabConfig.DEFAULT_TABS },
                        onDismiss = { showSheet = false }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val renameField = composeTestRule.onNodeWithTag(WorkoutDetailTabsConfigTestTags.RENAME_FIELD)
        renameField.performClick()
        renameField.performTextInput("Hö")
        composeTestRule.waitForIdle()

        // Advance past debounce so write #1 ("Hö") is queued in pendingWrites, still NOT echoed to externalTabs
        composeTestRule.mainClock.advanceTimeBy(350L)
        composeTestRule.waitForIdle()
        assertEquals(1, pendingWrites.size)
        assertEquals("Hö", pendingWrites[0][0].customTitle)

        // Continue typing rapidly before write #1 echoes back
        renameField.performTextInput("hen & ")
        composeTestRule.waitForIdle()

        // Delayed stale echo of write #1 ("Hö") arrives mid-typing!
        composeTestRule.runOnIdle { externalTabs = pendingWrites[0] }
        composeTestRule.waitForIdle()

        // Must NOT overwrite "Höhen & " back to "Hö"
        renameField.assertTextContains("Höhen & ")
        composeTestRule.onNodeWithText("1. Höhen & ").assertIsDisplayed()

        // Finish typing German umlauts and perform replacement/backspace edit
        renameField.performTextInput("PässeX")
        composeTestRule.waitForIdle()
        renameField.performTextReplacement("Höhen & Pässe")
        composeTestRule.waitForIdle()

        // Deliver an even older pre-edit snapshot out of order
        composeTestRule.runOnIdle { externalTabs = WorkoutDetailTabConfig.DEFAULT_TABS }
        composeTestRule.waitForIdle()

        renameField.assertTextContains("Höhen & Pässe")
        composeTestRule.onNodeWithText("1. Höhen & Pässe").assertIsDisplayed()

        // Tap OK (Confirm) to dismiss -> must synchronously flush final title
        val okLabel = ApplicationProvider.getApplicationContext<Application>().getString(R.string.OK)
        composeTestRule.onNodeWithText(okLabel).performClick()
        composeTestRule.waitForIdle()

        assertFalse(showSheet)
        assertEquals("Höhen & Pässe", pendingWrites.last()[0].customTitle)
    }

    @Test
    fun composeSheet_tabSwitchSectionToggleImeDoneAndWhitespaceClearPersistCleanly() {
        var externalTabs by mutableStateOf(WorkoutDetailTabConfig.DEFAULT_TABS)
        val persistedWrites = mutableListOf<List<WorkoutDetailTabConfig>>()
        var showSheet by mutableStateOf(true)
        val context = ApplicationProvider.getApplicationContext<Application>()
        val zonesSectionLabel = context.getString(R.string.settings_workout_card_zones)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                if (showSheet) {
                    WorkoutDetailTabsConfigSheet(
                        tabs = externalTabs,
                        initialSelectedTabId = "tab_overview",
                        onTabsChange = { updated ->
                            persistedWrites.add(updated)
                            externalTabs = updated
                        },
                        onResetDefaults = { externalTabs = WorkoutDetailTabConfig.DEFAULT_TABS },
                        onDismiss = { showSheet = false }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. Type on tab_overview with trailing space and switch tab immediately (before debounce)
        val renameField = composeTestRule.onNodeWithTag(WorkoutDetailTabsConfigTestTags.RENAME_FIELD)
        renameField.performClick()
        renameField.performTextInput("Intervall ")
        composeTestRule.onNodeWithTag(WorkoutDetailTabsConfigTestTags.tabPill("tab_map_graphs"))
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals("Intervall", externalTabs.first { it.id == "tab_overview" }.customTitle)
        composeTestRule.onNodeWithTag(WorkoutDetailTabsConfigTestTags.tabPill("tab_map_graphs"))
            .assertIsSelected()

        // 2. Rename tab_map_graphs and immediately toggle ZONES section on (before debounce)
        renameField.performClick()
        renameField.performTextInput("Kartenansicht")
        composeTestRule.onNodeWithText(zonesSectionLabel).performScrollTo().performClick()
        composeTestRule.waitForIdle()

        val updatedMapTab = externalTabs.first { it.id == "tab_map_graphs" }
        assertEquals("Kartenansicht", updatedMapTab.customTitle)
        assertTrue(WorkoutDetailSectionType.ZONES in updatedMapTab.sections)

        // 3. IME Done trims surrounding spaces and persists immediately
        renameField.performTextReplacement("  Rennrad  ")
        renameField.performImeAction()
        composeTestRule.waitForIdle()
        assertEquals("Rennrad", externalTabs.first { it.id == "tab_map_graphs" }.customTitle)

        // 4. Whitespace-only input + immediate dismiss reverts cleanly to empty customTitle
        renameField.performTextClearance()
        renameField.performTextInput("   ")
        composeTestRule.runOnIdle { showSheet = false }
        composeTestRule.waitForIdle()

        assertEquals("", externalTabs.first { it.id == "tab_map_graphs" }.customTitle)
        assertEquals("Intervall", externalTabs.first { it.id == "tab_overview" }.customTitle)
    }

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "de-w412dp-h915dp-xxhdpi")
    fun composeSheet_resetToDefaultsClearsRenamedOverviewTabInGermanStressLocale() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val defaultOverviewDe = context.getString(R.string.workout_detail_tab_overview)
        var externalTabs by mutableStateOf(
            WorkoutDetailTabConfig.renameTab(WorkoutDetailTabConfig.DEFAULT_TABS, 0, "Höhenprofil & Pässe")
        )
        var resetInvoked = false

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                WorkoutDetailTabsConfigSheet(
                    tabs = externalTabs,
                    initialSelectedTabId = "tab_overview",
                    onTabsChange = { externalTabs = it },
                    onResetDefaults = {
                        resetInvoked = true
                        // Simulate delayed async reset in DataStore (do not mutate externalTabs synchronously)
                    },
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("1. Höhenprofil & Pässe").assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutDetailTabsConfigTestTags.RENAME_FIELD)
            .assertTextContains("Höhenprofil & Pässe")

        composeTestRule.onNodeWithTag(WorkoutDetailTabsConfigTestTags.RESET_DEFAULTS_BUTTON)
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        assertTrue(resetInvoked)
        composeTestRule.onNodeWithTag(WorkoutDetailTabsConfigTestTags.tabPill("tab_overview"))
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("1. $defaultOverviewDe")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutDetailTabsConfigTestTags.RENAME_FIELD)
            .performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
    }
}
