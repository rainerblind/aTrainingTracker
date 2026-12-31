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
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.WorkoutCardSectionPreferences
import com.atrainingtracker.trainingtracker.WorkoutDetailPreferences
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.parsePhotoThumbnailSize
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.FileOutputStream

/**
 * Unit & behavioral Compose UI tests for [PhotoThumbnailSize], responsive dimensions,
 * dynamic decode clamping, and [WorkoutPhotoStrip] rendering across size presets
 * (`REQ-UI-414.6`, `TST-UI-377.7`, `REQ-UI-457`, `REQ-UI-2829.3`, `ATT-10158`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class PhotoThumbnailSizeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @Tst("TST-UI-2829.3")
    fun testPhotoThumbnailSize_presetsAndDimensions() {
        assertEquals(3, PhotoThumbnailSize.values().size)

        assertEquals(56, PhotoThumbnailSize.SMALL.dpSize)
        assertEquals(R.string.settings_workout_photos_size_small, PhotoThumbnailSize.SMALL.labelRes)

        assertEquals(76, PhotoThumbnailSize.MEDIUM.dpSize)
        assertEquals(R.string.settings_workout_photos_size_medium, PhotoThumbnailSize.MEDIUM.labelRes)

        assertEquals(104, PhotoThumbnailSize.LARGE.dpSize)
        assertEquals(R.string.settings_workout_photos_size_large, PhotoThumbnailSize.LARGE.labelRes)

        assertEquals(PhotoThumbnailSize.MEDIUM, PhotoThumbnailSize.DEFAULT)
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testParsePhotoThumbnailSize_validValuesAndFallback() {
        assertEquals(PhotoThumbnailSize.SMALL, parsePhotoThumbnailSize("SMALL"))
        assertEquals(PhotoThumbnailSize.MEDIUM, parsePhotoThumbnailSize("MEDIUM"))
        assertEquals(PhotoThumbnailSize.LARGE, parsePhotoThumbnailSize("LARGE"))

        assertEquals(PhotoThumbnailSize.MEDIUM, parsePhotoThumbnailSize(null))
        assertEquals(PhotoThumbnailSize.LARGE, parsePhotoThumbnailSize(null, PhotoThumbnailSize.LARGE))
        assertEquals(PhotoThumbnailSize.MEDIUM, parsePhotoThumbnailSize("UNKNOWN_SIZE"))
        assertEquals(PhotoThumbnailSize.SMALL, parsePhotoThumbnailSize("INVALID", PhotoThumbnailSize.SMALL))
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testDefaultPreferences_photoFields() {
        val cardPrefs = WorkoutCardSectionPreferences()
        assertTrue(cardPrefs.showPhotos)
        assertTrue(cardPrefs.showPhotoAddButton)
        assertEquals(PhotoThumbnailSize.MEDIUM, cardPrefs.photoThumbnailSize)

        val detailPrefs = WorkoutDetailPreferences()
        assertTrue(detailPrefs.showPhotos)
        assertTrue(detailPrefs.showPhotoAddButton)
        assertEquals(PhotoThumbnailSize.MEDIUM, detailPrefs.photoThumbnailSize)
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testPhotoItemDimensions_responsiveCalculation() {
        val large = calculatePhotoItemDimensions(PhotoThumbnailSize.LARGE, 360.dp)
        assertEquals(360f, large.width.value, 0.05f)
        assertEquals(234f, large.height.value, 0.05f)

        val largeTablet = calculatePhotoItemDimensions(PhotoThumbnailSize.LARGE, 500.dp)
        assertEquals(500f, largeTablet.width.value, 0.05f)
        assertEquals(260f, largeTablet.height.value, 0.05f)

        val medium = calculatePhotoItemDimensions(PhotoThumbnailSize.MEDIUM, 360.dp)
        assertEquals(176f, medium.width.value, 0.05f)
        assertEquals(176f, medium.height.value, 0.05f)

        val small = calculatePhotoItemDimensions(PhotoThumbnailSize.SMALL, 360.dp)
        assertEquals(90f, small.width.value, 0.05f)
        assertEquals(90f, small.height.value, 0.05f)

        val smallNarrow = calculatePhotoItemDimensions(PhotoThumbnailSize.SMALL, 280.dp)
        val expectedSmallNarrow = (280.dp - 24.dp) / 3.5f
        assertEquals(expectedSmallNarrow.value, smallNarrow.width.value, 0.05f)
        assertEquals(smallNarrow.width.value, smallNarrow.height.value, 0.05f)
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testCalculatePhotoDecodeMaxDim_densityScalingAndClamping() {
        val density1x = Density(1.0f)
        val density2x = Density(2.0f)
        val density275x = Density(2.75f)
        val density3x = Density(3.0f)

        val large = calculatePhotoItemDimensions(PhotoThumbnailSize.LARGE, 360.dp)
        assertEquals(360, calculatePhotoDecodeMaxDim(large, density1x))
        assertEquals(720, calculatePhotoDecodeMaxDim(large, density2x))
        assertEquals(990, calculatePhotoDecodeMaxDim(large, density275x))
        assertEquals(1080, calculatePhotoDecodeMaxDim(large, density3x))

        val largeTablet = calculatePhotoItemDimensions(PhotoThumbnailSize.LARGE, 500.dp)
        assertEquals(1200, calculatePhotoDecodeMaxDim(largeTablet, density3x))

        val medium = calculatePhotoItemDimensions(PhotoThumbnailSize.MEDIUM, 360.dp)
        assertEquals(256, calculatePhotoDecodeMaxDim(medium, density1x))
        assertEquals(352, calculatePhotoDecodeMaxDim(medium, density2x))
        assertEquals(484, calculatePhotoDecodeMaxDim(medium, density275x))
        assertEquals(528, calculatePhotoDecodeMaxDim(medium, density3x))

        val small = calculatePhotoItemDimensions(PhotoThumbnailSize.SMALL, 360.dp)
        assertEquals(256, calculatePhotoDecodeMaxDim(small, density1x))
        assertEquals(256, calculatePhotoDecodeMaxDim(small, density2x))
        assertEquals(256, calculatePhotoDecodeMaxDim(small, density275x))
        assertEquals(270, calculatePhotoDecodeMaxDim(small, density3x))
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testWorkoutPhotoStrip_rendersAcrossThumbnailSizePresetsAndDispatchesClick() {
        val tempPhotoFile = tempFolder.newFile("thumb_test.jpg")
        val bmp = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        FileOutputStream(tempPhotoFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        bmp.recycle()

        val photo = WorkoutPhotoEntry(
            id = 1L,
            workoutId = 99L,
            filePath = tempPhotoFile.absolutePath,
            takenAtMs = 1716000000000L,
            latitude = 48.13,
            longitude = 11.57,
            caption = "Trail View"
        )
        var selectedSize by mutableStateOf(PhotoThumbnailSize.SMALL)
        var clickedPhoto: WorkoutPhotoEntry? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                WorkoutPhotoStrip(
                    photos = listOf(photo),
                    onPhotoClick = { clickedPhoto = it },
                    onAddPhotos = {},
                    showAddButton = true,
                    thumbnailSize = selectedSize
                )
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            runCatching {
                composeTestRule.onNodeWithContentDescription("Trail View").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }

        composeTestRule.onNodeWithText(context.getString(R.string.workout_photos_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText("(1)").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(context.getString(R.string.workout_photos_add)).assertIsDisplayed()

        val smallBounds = composeTestRule.onNodeWithContentDescription("Trail View").getUnclippedBoundsInRoot()

        selectedSize = PhotoThumbnailSize.MEDIUM
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            runCatching {
                val bounds = composeTestRule.onNodeWithContentDescription("Trail View").getUnclippedBoundsInRoot()
                bounds.width > smallBounds.width && bounds.height > smallBounds.height
            }.getOrDefault(false)
        }
        val mediumBounds = composeTestRule.onNodeWithContentDescription("Trail View").getUnclippedBoundsInRoot()
        assertTrue("MEDIUM width (${mediumBounds.width}) must exceed SMALL (${smallBounds.width})", mediumBounds.width > smallBounds.width)
        assertTrue("MEDIUM height (${mediumBounds.height}) must exceed SMALL (${smallBounds.height})", mediumBounds.height > smallBounds.height)

        selectedSize = PhotoThumbnailSize.LARGE
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            runCatching {
                val bounds = composeTestRule.onNodeWithContentDescription("Trail View").getUnclippedBoundsInRoot()
                bounds.width > mediumBounds.width && bounds.height > mediumBounds.height
            }.getOrDefault(false)
        }
        val largeBounds = composeTestRule.onNodeWithContentDescription("Trail View").getUnclippedBoundsInRoot()
        assertTrue("LARGE width (${largeBounds.width}) must exceed MEDIUM (${mediumBounds.width})", largeBounds.width > mediumBounds.width)
        assertTrue("LARGE height (${largeBounds.height}) must exceed MEDIUM (${mediumBounds.height})", largeBounds.height > mediumBounds.height)

        // Click rendered PhotoThumbnailCard and verify onPhotoClick callback
        composeTestRule.onNodeWithContentDescription("Trail View").performClick()
        composeTestRule.waitForIdle()
        assertEquals(photo, clickedPhoto)
    }
}
