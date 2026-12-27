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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI tests for [WorkoutClusterSplitSheet] embedded map preview
 * and [ClusterItem] context menu contract (ATT-6318 / REQ-UI-505 / TST-UI-505).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class WorkoutClusterSplitMapPreviewTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    private fun sampleCluster(): WorkoutCluster = WorkoutCluster(
        id = 42L,
        name = "River Loop",
        probableSportId = 1L,
        startLat = 48.10,
        startLng = 11.50,
        endLat = 48.12,
        endLng = 11.52,
        maxDispLat = 48.14,
        maxDispLng = 11.54,
        refDistance = 12000.0,
        hitCount = 6,
        minLat = 48.09,
        minLng = 11.49,
        maxLat = 48.15,
        maxLng = 11.55
    )

    @Tst("TST-UI-505", "TST-UI-2815")
    @Test
    fun testWorkoutClusterSplitSheet_launchesSplitPreviewAndDisplaysThresholdControls() {
        val cluster = sampleCluster()
        val vm = mockk<WorkoutClustersViewModel>(relaxed = true).apply {
            every { splitCorridorThreshold } returns MutableStateFlow(400.0)
            every { detectedVariants } returns MutableStateFlow(emptyList())
            every { splitVariantPaths } returns MutableStateFlow(emptyList())
        }

        composeTestRule.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                ATrainingTrackerTheme {
                    WorkoutClusterSplitSheet(
                        cluster = cluster,
                        viewModel = vm,
                        onDismiss = {}
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        verify(atLeast = 1) { vm.openSplitPreview(cluster) }
        composeTestRule.onNodeWithText(context.getString(R.string.cluster_split_dialog_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.cluster_split_no_variants)).assertIsDisplayed()
    }

    @Test
    fun testClusterItem_contextMenuExposesMergeAndDeleteWithoutSplit() {
        val cluster = sampleCluster()
        val vm = mockk<WorkoutClustersViewModel>(relaxed = true).apply {
            every { sportMetadataById } returns MutableStateFlow(
                mapOf(1L to ClusterSportMetadata("Road Bike", BSportType.BIKE, emptyList()))
            )
            every { clusterLocationNames } returns MutableStateFlow(emptyMap())
            every { getBSportType(any()) } returns BSportType.BIKE
            every { getSportName(any()) } returns "Road Bike"
            every { getLinkedEquipment(any()) } returns emptyList()
            every { clusterStats } returns MutableStateFlow(emptyMap())
        }

        composeTestRule.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                ATrainingTrackerTheme {
                    ClusterItem(
                        cluster = cluster,
                        viewModel = vm,
                        onClick = {},
                        onDeleteRequest = {},
                        onHitCountClick = {},
                        onMergeRequest = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("River Loop").performTouchInput { longClick() }
        composeTestRule.onNodeWithText(context.getString(R.string.cluster_menu_merge)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.delete)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.cluster_split_action)).assertDoesNotExist()
    }
}
