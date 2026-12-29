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

package com.atrainingtracker.trainingtracker.ui.components.workoutlaps

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.domain.laps.LapSplitAndMoveCalculator
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Behavioral Compose UI & domain tests verifying [DeleteLapConfirmationDialog] Option A boundary
 * selection, live merge preview, and 9-locale string resolution (REQ-UI-454.1, REQ-UI-454.2, TST-UI-454.3).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class DeleteLapConfirmationDialogTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-454.3")
    fun deleteLapStrings_resolveAcrossAll9Locales() {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val locales = listOf(
            Locale.ENGLISH,
            Locale.GERMAN,
            Locale.forLanguageTag("es"),
            Locale.FRENCH,
            Locale.ITALIAN,
            Locale.JAPANESE,
            Locale.forLanguageTag("nl"),
            Locale.forLanguageTag("pl"),
            Locale.forLanguageTag("pt")
        )
        for (locale in locales) {
            val ctx = base.createConfigurationContext(
                Configuration(base.resources.configuration).apply { setLocale(locale) }
            )
            assertTrue(ctx.getString(R.string.delete_lap_action).isNotBlank())
            assertTrue(ctx.getString(R.string.delete_lap_dialog_title).isNotBlank())
            assertTrue(ctx.getString(R.string.delete_lap_confirm).isNotBlank())
            assertTrue(ctx.getString(R.string.delete_lap_merge_with_previous, 1L, 2L).isNotBlank())
            assertTrue(ctx.getString(R.string.delete_lap_merge_with_next, 2L, 3L).isNotBlank())
            assertTrue(ctx.getString(R.string.delete_lap_preview_title).isNotBlank())
            assertTrue(ctx.getString(R.string.delete_lap_warning_description, 1L, 2L).isNotBlank())
            assertTrue(ctx.getString(R.string.delete_lap_direction_label).isNotBlank())
        }
    }

    @Test
    @Tst("TST-UI-454.3")
    fun deleteLapConfirmationDialog_interiorLapTogglesPreviousAndNextBoundary() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val laps = listOf(
            LapData(id = 1L, workoutId = 1L, lapNr = 1L, timeTotalS = 100, distanceTotalM = 500.0, speedAverageMps = 5.0, name = "Warmup"),
            LapData(id = 2L, workoutId = 1L, lapNr = 2L, timeTotalS = 200, distanceTotalM = 1000.0, speedAverageMps = 5.0, name = "Interval"),
            LapData(id = 3L, workoutId = 1L, lapNr = 3L, timeTotalS = 300, distanceTotalM = 1500.0, speedAverageMps = 5.0, name = "Cooldown")
        )
        val confirmedBoundaries = mutableListOf<Long>()

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                DeleteLapConfirmationDialog(
                    currentLap = laps[1],
                    allLaps = laps,
                    isRunningSport = true,
                    onConfirm = { confirmedBoundaries.add(it) },
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.delete_lap_dialog_title)).assertIsDisplayed()
        // Toggle to Merge with Next (Lap 2 + Lap 3 -> boundary 2)
        val mergeNextLabel = context.getString(R.string.delete_lap_merge_with_next, 2L, 3L)
        composeTestRule.onNodeWithText(mergeNextLabel).assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.delete_lap_confirm)).performClick()
        assertEquals(listOf(2L), confirmedBoundaries)
    }

    @Test
    @Tst("TST-UI-454.3")
    fun testLivePreviewMetricsMatchExactSum() {
        val lap2 = LapData(id = 2L, workoutId = 1L, lapNr = 2L, timeTotalS = 180, distanceTotalM = 900.0, speedAverageMps = 5.0, name = "Interval")
        val lap3 = LapData(id = 3L, workoutId = 1L, lapNr = 3L, timeTotalS = 120, distanceTotalM = 600.0, speedAverageMps = 5.0, name = "Recovery")

        val preview = LapSplitAndMoveCalculator.calculateMergePreview(lap2, lap3)

        assertEquals(300, preview.timeTotalS)
        assertEquals(1500.0, preview.distanceTotalM, 1e-4)
        assertEquals(5.0, preview.speedAverageMps, 1e-4)
        assertEquals("Interval / Recovery", preview.name)
    }
}
