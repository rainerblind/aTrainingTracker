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
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI and 9-language localization tests for the Split Cluster action
 * eligibility in [WorkoutClusterSummaryHeader] (ATT-5900 / REQ-SET-096 / TST-SET-096.3).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class WorkoutClusterSplitDialogContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    private val requiredStringKeys = listOf(
        "cluster_split_action",
        "cluster_split_dialog_title",
        "cluster_split_corridor_threshold",
        "cluster_split_no_variants",
        "cluster_split_primary_label",
        "cluster_split_variant_label",
        "cluster_split_rename_workouts",
        "cluster_split_action_confirm"
    )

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

    private fun createCluster(id: Long, name: String, hitCount: Int): WorkoutCluster {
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

    private fun mockVm(): WorkoutClustersViewModel = mockk(relaxed = true) {
        every { getBSportType(any()) } returns BSportType.BIKE
        every { getSportName(any()) } returns "Road Bike"
        every { getLinkedEquipment(any()) } returns emptyList()
        every { clusterStats } returns MutableStateFlow(emptyMap())
    }

    @Tst("TST-SET-096.3", "TST-UI-2815")
    @Test
    fun testSummaryHeader_showsSplitActionOnlyWhenHitCountAtLeastTwo() {
        var splitClicked = false
        val multiCluster = createCluster(2L, "Frequent Commute", hitCount = 5)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                WorkoutClusterSummaryHeader(
                    cluster = multiCluster,
                    viewModel = mockVm(),
                    isEditing = false,
                    onBack = {},
                    onRename = {},
                    onEditFingerprint = {},
                    onSaveFingerprint = {},
                    onSplit = { splitClicked = true },
                    onDeleteRequest = {},
                    hasChanges = false
                )
            }
        }

        composeTestRule.onNodeWithContentDescription(context.getString(R.string.cluster_split_action))
            .assertIsDisplayed()
            .performClick()
        assertTrue("Split button must invoke onSplitRequest for hitCount >= 2", splitClicked)
    }

    @Test
    fun testSummaryHeader_hidesSplitActionWhenHitCountLessThanTwo() {
        val soloCluster = createCluster(1L, "Solo Run", hitCount = 1)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                WorkoutClusterSummaryHeader(
                    cluster = soloCluster,
                    viewModel = mockVm(),
                    isEditing = false,
                    onBack = {},
                    onRename = {},
                    onEditFingerprint = {},
                    onSaveFingerprint = {},
                    onSplit = {},
                    onDeleteRequest = {},
                    hasChanges = false
                )
            }
        }

        composeTestRule.onNodeWithContentDescription(context.getString(R.string.cluster_split_action))
            .assertDoesNotExist()
    }

    @Test
    fun testLocalizationParityAndSpecifiers_allEightKeysAcrossAllNineLocales() {
        for (locale in LocalizationTestCache.LOCALES) {
            val strings = LocalizationTestCache.getStrings(locale)
            for (key in requiredStringKeys) {
                val value = strings[key]
                assertNotNull("Key '$key' must exist in $locale", value)
                assertTrue("Key '$key' in $locale must not be blank", value!!.isNotBlank())
                assertFalse("Key '$key' in $locale must not contain inline emojis", containsEmoji(value))
            }

            assertTrue(strings["cluster_split_corridor_threshold"]!!.contains("%1\$s"))
            val primary = strings["cluster_split_primary_label"]!!
            assertTrue(primary.contains("%1\$d") && primary.contains("%2\$s"))
            val variant = strings["cluster_split_variant_label"]!!
            assertTrue(variant.contains("%1\$d") && variant.contains("%2\$d") && variant.contains("%3\$s"))
        }
    }
}
