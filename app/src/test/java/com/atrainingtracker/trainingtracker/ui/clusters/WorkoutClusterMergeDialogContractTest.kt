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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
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
 * Behavioral Compose UI and 9-language localization tests for the two-step merge dialog
 * transition with [WorkoutClusterSelectionDialog] (ATT-5824 / REQ-SET-089.3 / TST-SET-089.3).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class WorkoutClusterMergeDialogContractTest {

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

    private fun createCluster(id: Long, name: String, hitCount: Int = 1): WorkoutCluster {
        return WorkoutCluster(
            id = id,
            name = name,
            probableSportId = 1L,
            startLat = 48.0,
            startLng = 11.0,
            endLat = 48.01,
            endLng = 11.01,
            maxDispLat = 48.02,
            maxDispLng = 11.02,
            refDistance = 5000.0,
            hitCount = hitCount
        )
    }

    @Tst("TST-SET-089.3", "TST-UI-2815")
    @Test
    fun testWorkoutClusterSelectionDialog_firstTapDecouplesPendingMergePairImmediately() {
        val source = createCluster(1L, "Morning Ride", 3)
        val target = createCluster(2L, "Commute Ride", 5)

        var clusterToMerge by mutableStateOf<WorkoutCluster?>(source)
        var pendingMergePair by mutableStateOf<Pair<WorkoutCluster, WorkoutCluster>?>(null)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                clusterToMerge?.let { src ->
                    WorkoutClusterSelectionDialog(
                        title = context.getString(R.string.cluster_merge_dialog_title),
                        candidates = listOf(target to 12.0),
                        onSelect = { chosen -> pendingMergePair = src to chosen },
                        onDismiss = { clusterToMerge = null },
                        sportNameResolver = { "Cycling" },
                        bSportTypeResolver = { BSportType.BIKE }
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("Commute Ride")
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()

        assertNull("Selection sheet must close after first tap", clusterToMerge)
        assertEquals(
            "Decoupled pendingMergePair must retain source -> target immediately on first tap",
            source to target,
            pendingMergePair
        )
    }

    @Test
    fun testMergeStrings_existAcrossAll9LocalesWithZeroEmojisAndValidSpecifiers() {
        val keys = listOf(
            "cluster_menu_merge",
            "cluster_merge_dialog_title",
            "cluster_merge_dialog_message",
            "cluster_merge_action",
            "cancel"
        )
        for (locale in LocalizationTestCache.LOCALES) {
            val strings = LocalizationTestCache.getStrings(locale)
            for (key in keys) {
                val rawContent = strings[key]
                assertNotNull("String '$key' must exist in $locale/strings.xml", rawContent)
                assertFalse("String '$key' in $locale must not be blank", rawContent!!.isBlank())
                assertFalse("String '$key' in $locale must not contain emojis (ATT-5400)", containsEmoji(rawContent))
            }
            val messageContent = strings["cluster_merge_dialog_message"]!!
            assertTrue("Locale '$locale': message must include %1\$s", messageContent.contains("%1\$s"))
            assertTrue("Locale '$locale': message must include %2\$d", messageContent.contains("%2\$d"))
            assertTrue("Locale '$locale': message must include %3\$s", messageContent.contains("%3\$s"))
        }
    }
}
