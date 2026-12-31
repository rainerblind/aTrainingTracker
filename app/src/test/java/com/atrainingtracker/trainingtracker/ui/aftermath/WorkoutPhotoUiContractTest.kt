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
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.photos.WorkoutPhotoPreviewBottomSheet
import com.atrainingtracker.trainingtracker.ui.aftermath.photos.WorkoutPhotoStrip
import com.atrainingtracker.trainingtracker.ui.map.WorkoutPhotoMapTestTags
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
import java.io.File
import java.time.LocalDateTime

/**
 * Behavioral Compose UI and Data contract verification suite for Workout Photos
 * (`REQ-DAT-038`, `REQ-UI-448`, `REQ-UI-2829.3`, `ATT-43`, `ATT-10158`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class WorkoutPhotoUiContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        WorkoutRepository.resetForTesting(null)
        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null
    }

    @After
    fun tearDown() {
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        WorkoutRepository.resetForTesting(null)
        unmockkAll()
    }

    private fun createWorkoutData(id: Long): WorkoutData {
        return WorkoutData(
            id = id,
            finished = true,
            fileBaseName = "test_$id",
            workoutName = "Test Workout",
            sportId = 1L,
            sportName = "Cycling",
            bSportType = BSportType.BIKE,
            startTimeS = 1700000000L,
            formattedDate = "2026-09-29",
            formattedTime = "10:00",
            localDateTime = LocalDateTime.of(2026, 9, 29, 10, 0),
            equipmentName = null,
            equipmentId = 0L,
            commute = false,
            trainer = false,
            mapPolyline = "",
            encodedAltitudes = "",
            encodedDistances = "",
            uploadToStrava = 0,
            totalDistance = 10000.0,
            maxDisplacement = null,
            activeTimeSec = 1800L,
            totalTimeSec = 1800L,
            avgSpeedMps = 5.5,
            ascentMeters = 100L,
            descentMeters = 100L,
            minAltitude = null,
            maxAltitude = null,
            startLatLng = null,
            endLatLng = null,
            startLocationName = "Start",
            endLocationName = "Stop",
            description = null,
            goal = null,
            method = null,
            stravaSportName = null
        )
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testWorkoutPhotoEntryPropertiesAndAccessors() {
        val entry = WorkoutPhotoEntry(
            id = 10L,
            workoutId = 1L,
            filePath = "/data/user/0/com.atrainingtracker/files/workout_photos/1/photo_1.jpg",
            takenAtMs = 1716000000000L,
            latitude = 48.137,
            longitude = 11.576,
            caption = "Summit view"
        )

        assertEquals(10L, entry.id)
        assertEquals(1L, entry.workoutId)
        assertEquals("/data/user/0/com.atrainingtracker/files/workout_photos/1/photo_1.jpg", entry.filePath)
        assertEquals(1716000000000L, entry.takenAtMs)
        assertEquals(48.137, entry.latitude!!, 0.0001)
        assertEquals(11.576, entry.longitude!!, 0.0001)
        assertEquals("Summit view", entry.caption)

        val uri = entry.uri
        assertNotNull(uri)
        assertEquals("file", uri.scheme)

        val file = entry.file
        assertNotNull(file)
        assertEquals("photo_1.jpg", file.name)
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testWorkoutPhotoStrip_rendersHeaderCountAndAddButtonAndOmitsWhenEmptyAndHidden() {
        var stripPhotos by mutableStateOf(
            listOf(
                WorkoutPhotoEntry(1L, 1L, "/tmp/p1.jpg", 1716000000000L, 48.1, 11.5, "Ridge"),
                WorkoutPhotoEntry(2L, 1L, "/tmp/p2.jpg", 1716000010000L, 48.2, 11.6, "Summit")
            )
        )
        var showAddButton by mutableStateOf(true)

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                WorkoutPhotoStrip(
                    photos = stripPhotos,
                    onPhotoClick = {},
                    onAddPhotos = {},
                    showAddButton = showAddButton
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.workout_photos_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText("(2)").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(context.getString(R.string.workout_photos_add)).assertIsDisplayed()

        // Empty list with showAddButton = true preserves header + add button without count
        stripPhotos = emptyList()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.workout_photos_title)).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(context.getString(R.string.workout_photos_add)).assertIsDisplayed()
        composeTestRule.onNodeWithText("(2)").assertDoesNotExist()

        // Empty list with showAddButton = false omits the entire strip header
        showAddButton = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.workout_photos_title)).assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription(context.getString(R.string.workout_photos_add)).assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testWorkoutPhotoPreviewBottomSheet_stepsNextAndCompletesDeleteConfirmation() {
        val photo1 = WorkoutPhotoEntry(1L, 1L, "/tmp/p1.jpg", 1716000000000L, 48.1, 11.5, "Summit view")
        val photo2 = WorkoutPhotoEntry(2L, 1L, "/tmp/p2.jpg", 1716000060000L, 48.2, 11.6, "Valley view")
        var showSheet by mutableStateOf(true)
        var deletedPhoto: WorkoutPhotoEntry? = null
        var dismissed = false

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                if (showSheet) {
                    WorkoutPhotoPreviewBottomSheet(
                        photo = photo1,
                        photos = listOf(photo1, photo2),
                        initialIndex = 0,
                        onDismissRequest = {
                            dismissed = true
                            showSheet = false
                        },
                        onDeletePhoto = { deletedPhoto = it },
                        onShareOverlay = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(WorkoutPhotoMapTestTags.PREVIEW_PAGER).assertIsDisplayed()
        composeTestRule.onNodeWithText("1 / 2").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("Summit view")[0].assertIsDisplayed()

        // Step to second photo via PREVIEW_NEXT_BUTTON
        composeTestRule.onNodeWithTag(WorkoutPhotoMapTestTags.PREVIEW_NEXT_BUTTON).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            runCatching {
                composeTestRule.onNodeWithText("2 / 2").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        composeTestRule.onAllNodesWithText("Valley view")[0].assertIsDisplayed()

        // Delete active (second) photo while sheet is still open and verify dismissal
        composeTestRule.onNodeWithText(context.getString(R.string.workout_photos_delete))
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.workout_photos_delete_confirm)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.delete)).performClick()
        composeTestRule.waitForIdle()
        assertEquals(photo2.id, deletedPhoto?.id)
        assertTrue(dismissed)
        composeTestRule.onNodeWithTag(WorkoutPhotoMapTestTags.PREVIEW_PAGER).assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testWorkoutPhotoPreviewBottomSheet_shareOverlayInvokesCallbackAndDismisses() {
        val photo1 = WorkoutPhotoEntry(1L, 1L, "/tmp/p1.jpg", 1716000000000L, 48.1, 11.5, "Summit view")
        var showSheet by mutableStateOf(true)
        var sharedPhoto: WorkoutPhotoEntry? = null
        var dismissed = false

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                if (showSheet) {
                    WorkoutPhotoPreviewBottomSheet(
                        photo = photo1,
                        photos = listOf(photo1),
                        initialIndex = 0,
                        onDismissRequest = {
                            dismissed = true
                            showSheet = false
                        },
                        onDeletePhoto = {},
                        onShareOverlay = { sharedPhoto = it }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.workout_photos_share_overlay))
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(photo1.id, sharedPhoto?.id)
        assertTrue(dismissed)
        composeTestRule.onNodeWithText(context.getString(R.string.workout_photos_share_overlay)).assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testPhotoLocationMarkersInWorkoutRepository() {
        runBlocking {
            val summariesDb = WorkoutSummariesDatabaseManager.getInstance(context)
            val workoutId = 99999L
            val tempFile = File(context.filesDir, "test_photo_marker.jpg")
            tempFile.writeText("test image data")

            val insertedId = summariesDb.insertPhoto(
                workoutId,
                tempFile.absolutePath,
                System.currentTimeMillis(),
                47.5,
                11.2,
                "Lake Panorama"
            )
            assertTrue(insertedId > 0)

            val repository = WorkoutRepository.getInstance(context as Application)
            val dummyData = createWorkoutData(workoutId)

            val markers = repository.getWorkoutMarkers(dummyData)
            val photoMarker = markers.find { it.title == "Lake Panorama" }

            assertNotNull("Photo location marker must be present in getWorkoutMarkers", photoMarker)
            assertEquals(47.5, photoMarker!!.position.latitude, 0.0001)
            assertEquals(11.2, photoMarker.position.longitude, 0.0001)
            assertEquals(R.drawable.ic_place, photoMarker.iconResId)

            summariesDb.deletePhotosForWorkout(workoutId)
            tempFile.delete()
        }
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testPhotoLocationMarkerExcludedWhenNullIslandCoordinates() {
        runBlocking {
            val summariesDb = WorkoutSummariesDatabaseManager.getInstance(context)
            val workoutId = 88888L
            val tempFile = File(context.filesDir, "test_null_island_photo.jpg")
            tempFile.writeText("test image data")

            val insertedId = summariesDb.insertPhoto(
                workoutId,
                tempFile.absolutePath,
                System.currentTimeMillis(),
                0.0,
                0.0,
                "Null Island Photo"
            )
            assertTrue(insertedId > 0)

            val repository = WorkoutRepository.getInstance(context as Application)
            val dummyData = createWorkoutData(workoutId)

            val markers = repository.getWorkoutMarkers(dummyData)
            val photoMarker = markers.find { it.title == "Null Island Photo" }

            assertNull(
                "Photo marker with (0.0, 0.0) coordinates must be excluded from getWorkoutMarkers",
                photoMarker
            )

            summariesDb.deletePhotosForWorkout(workoutId)
            tempFile.delete()
        }
    }
}
