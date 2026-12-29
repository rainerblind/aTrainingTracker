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

package com.atrainingtracker.trainingtracker.ui.components.workoutheader

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.testing.Tst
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
 * Behavioral Compose UI & 9-locale resource verification for [WorkoutHeader] export menu
 * FIT support (REQ-EXP-018, TST-EXP-015.5, TST-EXP-015.6, ATT-2310).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class WorkoutHeaderExportMenuContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-EXP-015.5")
    fun workoutHeader_exportMenuIncludesFitAndDispatchesFileFormatFit() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val exportedFormats = mutableListOf<FileFormat>()
        val data = WorkoutHeaderData(
            workoutName = "Tempo Ride",
            formattedDate = "28.12.2026",
            formattedTime = "09:00",
            sportName = "Cycling",
            bSportType = BSportType.BIKE,
            finished = true,
            commute = false,
            trainer = false,
            startTimeS = 1_760_000_000L,
            equipmentName = null,
            uploadToStrava = 0,
            stravaSportName = null
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    WorkoutHeader(
                        data = data,
                        onExport = { exportedFormats.add(it) },
                        onSaveAsRoute = {},
                        onDeleteRequest = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithContentDescription(context.getString(R.string.ExportFiles))
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.fitWrite)).assertIsDisplayed().performClick()
        assertEquals(listOf(FileFormat.FIT), exportedFormats)
    }

    @Test
    @Tst("TST-EXP-015.6")
    fun fitWrite_resolvesNonBlankAcrossAll9Locales() {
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
            val cfg = Configuration(base.resources.configuration).apply { setLocale(locale) }
            val text = base.createConfigurationContext(cfg).getString(R.string.fitWrite)
            assertTrue("fitWrite must be non-blank for locale ${locale.language}", text.isNotBlank())
        }
    }
}
