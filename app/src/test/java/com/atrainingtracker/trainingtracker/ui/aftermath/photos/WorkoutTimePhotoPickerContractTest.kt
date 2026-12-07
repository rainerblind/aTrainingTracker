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

package com.atrainingtracker.trainingtracker.ui.aftermath.photos

import android.content.Context
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoManager
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Behavioral Compose UI & excision contract tests verifying that [WorkoutPhotoStrip] launches
 * Android's zero-permission System Photo Picker directly (`PickMultipleVisualMedia`) without
 * requesting storage/media permissions and that dead MediaStore picker artifacts are removed
 * (`REQ-UI-455`, `TST-UI-455.1`, `TST-UI-455.2`, `ATT-10168`).
 */
@RunWith(RobolectricTestRunner::class)
class WorkoutTimePhotoPickerContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Tst("TST-UI-455.1")
    @Test
    fun testWorkoutPhotoStrip_addPhotosTap_launchesSystemPhotoPickerDirectlyWithZeroPermissions() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val launchedContracts = mutableListOf<ActivityResultContract<*, *>>()
        val launchedInputs = mutableListOf<Any?>()
        val returnedUri = Uri.parse("content://media/picker/0/com.android.providers.media.photopicker/media/42")
        val deliveredUris = mutableListOf<List<Uri>>()

        val registryOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry: ActivityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) {
                    launchedContracts.add(contract)
                    launchedInputs.add(input)
                    dispatchResult(requestCode, listOf(returnedUri))
                }
            }
        }

        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner) {
                ATrainingTrackerTheme {
                    WorkoutPhotoStrip(
                        photos = emptyList(),
                        onPhotoClick = {},
                        onAddPhotos = { deliveredUris.add(it) },
                        showAddButton = true
                    )
                }
            }
        }

        composeTestRule
            .onNodeWithContentDescription(context.getString(R.string.workout_photos_add))
            .performClick()

        assertEquals("Exactly 1 ActivityResultContract must launch on Add Photos tap", 1, launchedContracts.size)
        assertTrue(
            "Add Photos must launch PickMultipleVisualMedia directly (no permission dialog)",
            launchedContracts.first() is ActivityResultContracts.PickMultipleVisualMedia
        )
        assertFalse(
            "Add Photos must NEVER launch RequestMultiplePermissions",
            launchedContracts.any { it is ActivityResultContracts.RequestMultiplePermissions }
        )
        val req = launchedInputs.first() as PickVisualMediaRequest
        assertEquals(ActivityResultContracts.PickVisualMedia.ImageOnly, req.mediaType)
        assertEquals(listOf(listOf(returnedUri)), deliveredUris)
    }

    @Tst("TST-UI-455.2")
    @Test
    fun testDeadMediaStoreTimeWindowPickerAndQueryApisExcised() {
        val sheetExists = try {
            Class.forName("com.atrainingtracker.trainingtracker.ui.aftermath.photos.WorkoutTimePhotoPickerSheetKt")
            true
        } catch (_: ClassNotFoundException) {
            false
        }
        assertFalse("Retired WorkoutTimePhotoPickerSheetKt must be deleted (Rule 81 / REQ-UI-455.2)", sheetExists)

        val managerMethods = WorkoutPhotoManager::class.java.declaredMethods.map { it.name }.toSet()
        assertFalse("queryWorkoutTimePhotos must be removed", "queryWorkoutTimePhotos" in managerMethods)
        assertFalse("calculateWorkoutTimeWindow must be removed", "calculateWorkoutTimeWindow" in managerMethods)
    }
}
