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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.aftermath.DeletionProgress
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Behavioral Robolectric Compose UI tests verifying vertical height invariance of
 * [WorkoutDeletionProgressDialog] across 1-line, 2-line, and 3+ line workout names,
 * state transitions (`Deleting` -> `Resyncing` -> `InProgress`), font scaling, and
 * German (`de`) localization (`ATT-9775`, `REQ-UI-128`, `TST-UI-081`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class WorkoutDeletionProgressDialogTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    private fun dialogBoundsInRoot(): Rect {
        return composeTestRule.onNodeWithTag(WORKOUT_DELETION_DIALOG_TAG)
            .fetchSemanticsNode()
            .boundsInRoot
    }

    private fun dialogBoundsInWindow(): Rect {
        return composeTestRule.onNodeWithTag(WORKOUT_DELETION_DIALOG_TAG)
            .fetchSemanticsNode()
            .boundsInWindow
    }

    @Test
    fun testIdleState_doesNotRenderDialog() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                WorkoutDeletionProgressDialog(progress = DeletionProgress.Idle)
            }
        }

        composeTestRule.onNode(isDialog()).assertDoesNotExist()
        composeTestRule.onNodeWithTag(WORKOUT_DELETION_DIALOG_TAG).assertDoesNotExist()
    }

    @Test
    fun testDeletingState_heightAndVerticalPositionInvariantAcrossLineCounts_en() {
        assertHeightAndPositionInvariantAcrossStates()
    }

    @Test
    @Config(qualifiers = "de-w412dp-h915dp-xxhdpi")
    fun testDeletingAndResyncing_heightAndVerticalPositionInvariant_deLocale() {
        assertHeightAndPositionInvariantAcrossStates()
    }

    @Test
    @Config(qualifiers = "de-w412dp-h915dp-xxhdpi")
    fun testFontScale130Percent_heightInvariantAcrossDeletingResyncingAndInProgress() {
        assertHeightAndPositionInvariantAcrossStates(fontScaleMultiplier = 1.3f)
    }

    @Test
    @Config(qualifiers = "de-w412dp-h915dp-xxhdpi")
    fun testCaptureCompositeVisualEvidence_deLocaleLightAndDark_rule85() {
        var progress by mutableStateOf<DeletionProgress>(
            DeletionProgress.Deleting(
                current = 12,
                total = 2839,
                workoutName = "09/06/2012",
                workoutId = 1L
            )
        )
        var darkTheme by mutableStateOf(false)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = darkTheme) {
                WorkoutDeletionProgressDialog(progress = progress)
            }
        }

        composeTestRule.waitForIdle()
        val shortDeLightBmp = composeTestRule.onNode(isDialog()).captureToImage().asAndroidBitmap()

        progress = DeletionProgress.Deleting(
            current = 1842,
            total = 2839,
            workoutName = "30/07/2012 Walmendinger Horn -> Schwarzwasserhütte -> Ifen -> Auenhütte -> Mittelberg lange Bergtour",
            workoutId = 2L
        )
        composeTestRule.waitForIdle()
        val longDeLightBmp = composeTestRule.onNode(isDialog()).captureToImage().asAndroidBitmap()

        progress = DeletionProgress.Resyncing
        composeTestRule.waitForIdle()
        val resyncDeLightBmp = composeTestRule.onNode(isDialog()).captureToImage().asAndroidBitmap()

        darkTheme = true
        progress = DeletionProgress.InProgress(
            workoutName = "09/04/2012 Stuttgart, Baden-Württemberg lange Trainingseinheit im Regen",
            workoutId = 3L
        )
        composeTestRule.waitForIdle()
        val inProgressDeDarkBmp = composeTestRule.onNode(isDialog()).captureToImage().asAndroidBitmap()

        // Pixel-exact invariance across all captured dialog states
        assertEquals(shortDeLightBmp.height, longDeLightBmp.height)
        assertEquals(shortDeLightBmp.height, resyncDeLightBmp.height)
        assertEquals(shortDeLightBmp.height, inProgressDeDarkBmp.height)

        val panels = listOf(shortDeLightBmp, longDeLightBmp, resyncDeLightBmp, inProgressDeDarkBmp)
        val gapPx = 20
        val width = panels.maxOf { it.width }
        val totalHeight = panels.sumOf { it.height } + gapPx * (panels.size - 1)
        val combined = Bitmap.createBitmap(width, totalHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(combined)
        canvas.drawColor(android.graphics.Color.DKGRAY)

        var yOffset = 0f
        for (bmp in panels) {
            val xOffset = (width - bmp.width) / 2f
            canvas.drawBitmap(bmp, xOffset, yOffset, null)
            yOffset += bmp.height + gapPx
        }

        val tmpDir = File(System.getProperty("java.io.tmpdir") ?: "/tmp")
        val outFile = File(tmpDir, "att9775_deletion_dialog.png")
        FileOutputStream(outFile).use { out ->
            combined.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        assertTrue("Composite screenshot must exist and be non-empty", outFile.exists() && outFile.length() > 0L)
    }

    private fun assertHeightAndPositionInvariantAcrossStates(fontScaleMultiplier: Float = 1.0f) {
        var progress by mutableStateOf<DeletionProgress>(
            DeletionProgress.Deleting(
                current = 1,
                total = 2839,
                workoutName = "09/06/2012",
                workoutId = 1L
            )
        )

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density = baseDensity.density,
                    fontScale = baseDensity.fontScale * fontScaleMultiplier
                )
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    WorkoutDeletionProgressDialog(progress = progress)
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNode(isDialog()).assertIsDisplayed()
        composeTestRule.onNodeWithTag(WORKOUT_DELETION_MESSAGE_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(WORKOUT_DELETION_COUNTER_TAG).assertIsDisplayed()

        val baselineRoot = dialogBoundsInRoot()
        val baselineWindow = dialogBoundsInWindow()
        val maxTolerancePx = 1.0f
        assertTrue("Dialog height must be positive", baselineRoot.height > 0f)

        val states = listOf(
            DeletionProgress.Deleting(
                current = 2,
                total = 2839,
                workoutName = "09/04/2012 Stuttgart, Baden-Württemberg Morning Ride",
                workoutId = 2L
            ),
            DeletionProgress.Deleting(
                current = 3,
                total = 2839,
                workoutName = "30/07/2012 Walmendinger Horn -> Schwarzwasserhütte -> Ifen -> Auenhütte Very Long Route With Extra Elevation And Waypoints",
                workoutId = 3L
            ),
            DeletionProgress.Deleting(
                current = 2839,
                total = 2839,
                workoutName = "10/07/2012",
                workoutId = 4L
            ),
            DeletionProgress.Resyncing,
            DeletionProgress.InProgress(
                workoutName = "30/07/2012 Walmendinger Horn -> Schwarzwasserhütte -> Ifen -> Single Workout With Very Long Title That Must Ellipsize At Two Lines",
                workoutId = 5L
            ),
            DeletionProgress.InProgress(
                workoutName = "Run",
                workoutId = 6L
            )
        )

        for (nextState in states) {
            progress = nextState
            composeTestRule.waitForIdle()
            composeTestRule.onNode(isDialog()).assertIsDisplayed()

            if (nextState is DeletionProgress.Resyncing) {
                composeTestRule.onNodeWithTag(WORKOUT_DELETION_RESYNCING_TAG).assertIsDisplayed()
                composeTestRule.onNodeWithText(context.getString(R.string.please_wait)).assertIsDisplayed()
            } else {
                composeTestRule.onNodeWithTag(WORKOUT_DELETION_MESSAGE_TAG).assertIsDisplayed()
                val textLayouts = mutableListOf<TextLayoutResult>()
                composeTestRule.onNodeWithTag(WORKOUT_DELETION_MESSAGE_TAG)
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(textLayouts) }
                assertTrue(
                    "Workout name text must not exceed 2 lines (was ${textLayouts.single().lineCount})",
                    textLayouts.single().lineCount in 1..2
                )
                val name = when (nextState) {
                    is DeletionProgress.Deleting -> nextState.workoutName
                    is DeletionProgress.InProgress -> nextState.workoutName
                    else -> ""
                }
                if (name.length > 90) {
                    assertEquals(
                        "Long workout name must clamp to 2 lines",
                        2,
                        textLayouts.single().lineCount
                    )
                    assertTrue(
                        "Long workout name must ellipsize within 2 lines",
                        textLayouts.single().hasVisualOverflow
                    )
                }
            }

            val currentRoot = dialogBoundsInRoot()
            val currentWindow = dialogBoundsInWindow()
            assertEquals(
                "Dialog height jumped on state $nextState",
                baselineRoot.height,
                currentRoot.height,
                maxTolerancePx
            )
            assertEquals(
                "Dialog top screen position jumped on state $nextState",
                baselineWindow.top,
                currentWindow.top,
                maxTolerancePx
            )
        }
    }
}
