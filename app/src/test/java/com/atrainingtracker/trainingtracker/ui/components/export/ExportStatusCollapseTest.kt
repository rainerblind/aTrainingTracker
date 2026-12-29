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

package com.atrainingtracker.trainingtracker.ui.components.export

import android.app.Application
import android.content.Context
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI & unit verification suite for `ATT-3938` (`REQ-UI-407`, `TST-UI-370`):
 * Smart auto-collapse (`isExpanded = false`) and inline expansion of [ExportStatus].
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class ExportStatusCollapseTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-370")
    fun classificationProperties_identifyFullySucceededAndAttentionGroups() {
        val succeededGroup = ExportStatusGroupData(
            hasContent = true,
            groupTitle = "Dropbox",
            succeededLine = "✅ Successfully uploaded the TCX and FIT files to Dropbox."
        )
        assertTrue(succeededGroup.isFullySucceeded)
        assertFalse(succeededGroup.needsAttentionOrInProgress)

        val mixedFailedGroup = ExportStatusGroupData(
            hasContent = true,
            groupTitle = "Communities",
            succeededLine = "✅ Successfully uploaded to Runkeeper.",
            failedLine = "❌ Uploading to Strava failed."
        )
        assertFalse(mixedFailedGroup.isFullySucceeded)
        assertTrue(mixedFailedGroup.needsAttentionOrInProgress)

        val waitingGroup = ExportStatusGroupData(
            hasContent = true,
            groupTitle = "Google Drive",
            waitingLine = "⏳ Waiting to upload the FIT file to Google Drive."
        )
        assertFalse(waitingGroup.isFullySucceeded)
        assertTrue(waitingGroup.needsAttentionOrInProgress)

        val runningGroup = ExportStatusGroupData(
            hasContent = true,
            groupTitle = "File",
            runningLine = "💾 Writing the GPX file."
        )
        assertFalse(runningGroup.isFullySucceeded)
        assertTrue(runningGroup.needsAttentionOrInProgress)

        val emptyGroup = ExportStatusGroupData(hasContent = false)
        assertFalse(emptyGroup.isFullySucceeded)
        assertFalse(emptyGroup.needsAttentionOrInProgress)
    }

    @Test
    @Tst("TST-UI-370")
    fun formatCollapsedSucceededSummary_and_filterAttentionGroups_handleAllCases() {
        val fileOk = ExportStatusGroupData(hasContent = true, groupTitle = "File", succeededLine = "OK")
        val dropboxOk = ExportStatusGroupData(hasContent = true, groupTitle = "Dropbox", succeededLine = "OK")
        val communitiesOk = ExportStatusGroupData(hasContent = true, groupTitle = "Communities", succeededLine = "OK")

        val allSucceeded = listOf(fileOk, dropboxOk, communitiesOk)
        assertEquals("File, Dropbox, Communities", formatCollapsedSucceededSummary(allSucceeded))
        assertTrue(filterAttentionGroups(allSucceeded).isEmpty())

        val communitiesFailed = ExportStatusGroupData(
            hasContent = true,
            groupTitle = "Communities",
            failedLine = "Failed"
        )
        val mixedList = listOf(fileOk, dropboxOk, communitiesFailed)
        assertEquals("File, Dropbox", formatCollapsedSucceededSummary(mixedList))
        val attention = filterAttentionGroups(mixedList)
        assertEquals(1, attention.size)
        assertEquals("Communities", attention.first().groupTitle)
        assertNull(formatCollapsedSucceededSummary(listOf(communitiesFailed)))
    }

    @Test
    @Tst("TST-UI-370")
    fun exportStatus_startsCollapsedShowingSummaryAndAttention_thenExpandsOnHeaderClick() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fileOk = ExportStatusGroupData(
            hasContent = true,
            groupTitle = "File",
            succeededLine = "Wrote FIT file"
        )
        val stravaFailed = ExportStatusGroupData(
            hasContent = true,
            groupTitle = "Communities",
            failedLine = "Strava upload failed"
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    ExportStatus(exportStatuses = listOf(fileOk, stravaFailed))
                }
            }
        }
        composeTestRule.waitForIdle()

        // Collapsed by default: succeeded summary + attention group visible, succeeded detail line hidden
        composeTestRule.onNodeWithText("File").assertIsDisplayed()
        composeTestRule.onNodeWithText("Strava upload failed").assertIsDisplayed()
        composeTestRule.onNodeWithText("Wrote FIT file").assertDoesNotExist()

        // Tap header -> expands inline to reveal succeeded group details
        composeTestRule.onNodeWithText(context.getString(R.string.export_status)).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Wrote FIT file").assertIsDisplayed()
    }
}
