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

package com.atrainingtracker.trainingtracker.ui.components.workoutdetails

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.physiology.ResolvedTrainingLoad
import com.atrainingtracker.trainingtracker.physiology.TrainingLoadSource
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutCardUiState
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutSummaryCompact
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * Behavioral Robolectric Compose UI & Rule 8.5 visual verification for multi-sport Training Load
 * in [WorkoutDetails] (shared by `WorkoutSummary` & `WorkoutDetailTabbedContent`) and
 * [WorkoutSummaryCompact] (`REQ-WKO-047.3`, `REQ-WKO-047.4`, `TST-WKO-047.3`, `TST-WKO-047.4`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h1200dp-xhdpi")
class TrainingLoadWorkoutDetailsUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun readTextLayout(interaction: SemanticsNodeInteraction): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val action = interaction.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult]
        assertTrue("GetTextLayoutResult must be supported", action.action?.invoke(results) == true)
        return results.first()
    }

    private fun baseDetails(
        sport: BSportType = BSportType.BIKE,
        normalizedPowerWatts: Double? = null,
        intensityFactor: Double? = null,
        tss: Double? = null,
        trainingLoad: ResolvedTrainingLoad? = null
    ) = WorkoutDetailsData(
        totalDistance = 52_000.0,
        activeTimeSec = 7080L,
        totalTimeSec = 7200L,
        avgSpeedMps = 7.34,
        ascentMeters = 450L,
        descentMeters = 450L,
        bSportType = sport,
        maxDisplacement = 21_000.0,
        normalizedPowerWatts = normalizedPowerWatts,
        intensityFactor = intensityFactor,
        tss = tss,
        trainingLoad = trainingLoad
    )

    private fun baseCompactState(
        name: String,
        sport: BSportType,
        sportName: String,
        trainingLoad: ResolvedTrainingLoad?,
        equipmentName: String? = "Gravel Bike"
    ) = WorkoutCardUiState(
        workoutId = 1L,
        workoutName = name,
        sportIconResId = sport.iconResId,
        sportName = sportName,
        equipmentName = equipmentName,
        formattedDateTime = "23.12.2026  14:43",
        activeTimeFormatted = "1:58:00",
        distanceFormatted = "52.0 km",
        speedPaceFormatted = "26.4 km/h",
        ascentFormatted = "450 m",
        isFinished = true,
        isActivelyTracked = false,
        trainingLoad = trainingLoad
    )

    private fun localizedContext(base: Context, languageTag: String): Pair<Context, Configuration> {
        val locale = Locale.forLanguageTag(languageTag)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        return base.createConfigurationContext(config) to config
    }

    @Composable
    private fun WithLocaleAndScale(
        languageTag: String,
        fontScale: Float,
        darkTheme: Boolean = false,
        content: @Composable () -> Unit
    ) {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val (locCtx, locConfig) = localizedContext(baseContext, languageTag)
        val baseDensity = LocalDensity.current
        CompositionLocalProvider(
            LocalContext provides locCtx,
            LocalConfiguration provides locConfig,
            LocalDensity provides Density(density = baseDensity.density, fontScale = fontScale)
        ) {
            ATrainingTrackerTheme(darkTheme = darkTheme) {
                Surface {
                    content()
                }
            }
        }
    }

    private fun resolveScreenshotOutputFile(fileName: String): File {
        val repoRoot = if (File("..", "docs/engineering").exists()) File("..") else File(".")
        return if (java.lang.Boolean.getBoolean("att.exportScreenshots")) {
            File(repoRoot, "docs/engineering/test_evidence/tickets/ATT-10896/screenshots/$fileName")
        } else {
            File(repoRoot, "app/build/outputs/test-screenshots/$fileName")
        }
    }

    private fun saveCapturedScreenshot(fileName: String, tag: String = "screenshot_root") {
        val bitmap = composeTestRule.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        val outFile = resolveScreenshotOutputFile(fileName)
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
        }
        assertTrue("Screenshot $outFile must exist and be non-empty", outFile.exists() && outFile.length() > 0L)
    }

    @Test
    @Tst("TST-WKO-047.3")
    fun workoutDetailsAndCompactCard_renderDualPowerHrSingleHrRpeAndOmitZeroLoad_TST_WKO_047_3() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val loadLabel = context.getString(R.string.tss)

        // 1. Dual Power + HR ride in WorkoutDetails + WorkoutSummaryCompact
        val dualLoad = ResolvedTrainingLoad(
            primaryLoad = 112.4,
            primarySource = TrainingLoadSource.POWER,
            secondaryHrLoad = 98.2
        )
        composeTestRule.setContent {
            WithLocaleAndScale(languageTag = "en", fontScale = 1.0f, darkTheme = false) {
                Column(
                    modifier = Modifier
                        .width(360.dp)
                        .testTag("screenshot_root")
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        WorkoutDetails(
                            data = baseDetails(
                                normalizedPowerWatts = 225.0,
                                intensityFactor = 0.86,
                                tss = 112.4,
                                trainingLoad = dualLoad
                            ),
                            enableCogganPowerMetrics = true,
                            showCogganPowerInWorkoutSummary = true
                        )
                    }
                    WorkoutSummaryCompact(
                        uiState = baseCompactState(
                            name = "Threshold Ride (Power + HR)",
                            sport = BSportType.BIKE,
                            sportName = "Cycling",
                            trainingLoad = dualLoad
                        ),
                        onMapClick = {},
                        onDeleteRequest = {}
                    )
                    WorkoutSummaryCompact(
                        uiState = baseCompactState(
                            name = "Afternoon Non-Power Ride",
                            sport = BSportType.BIKE,
                            sportName = "Cycling",
                            trainingLoad = ResolvedTrainingLoad(93.1, TrainingLoadSource.HR)
                        ),
                        onMapClick = {},
                        onDeleteRequest = {}
                    )
                    WorkoutSummaryCompact(
                        uiState = baseCompactState(
                            name = "Core Mobility (RPE)",
                            sport = BSportType.UNKNOWN,
                            sportName = "Other",
                            trainingLoad = ResolvedTrainingLoad(60.0, TrainingLoadSource.RPE),
                            equipmentName = null
                        ),
                        onMapClick = {},
                        onDeleteRequest = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Never displays trademarked "TSS"
        assertTrue(
            "UI must never display trademarked TSS label",
            composeTestRule.onAllNodesWithText("TSS", substring = true, ignoreCase = false).fetchSemanticsNodes().isEmpty()
        )
        // Training Load label & Power+HR dual format displayed
        composeTestRule.onNodeWithTag("workout_details_training_load_row").assertIsDisplayed()
        val detailsValueNode = composeTestRule.onNodeWithTag("workout_details_training_load_value")
        detailsValueNode.assertIsDisplayed()
        val detailsLayout = readTextLayout(detailsValueNode)
        val detailsText = detailsLayout.layoutInput.text.text
        assertTrue("Expected primary 112 (Power) in '$detailsText'", detailsText.contains("112") && detailsText.contains("(Power)"))
        assertTrue("Expected secondary (98 HR) in '$detailsText'", detailsText.contains("(98") && detailsText.contains("HR)"))

        // Secondary span is dimmed (alpha < 1f) and normal weight vs bold primary
        val spanStyles = detailsLayout.layoutInput.text.spanStyles
        assertEquals("Expected primary + secondary span styles", 2, spanStyles.size)
        assertEquals(FontWeight.Bold, spanStyles[0].item.fontWeight)
        assertEquals(FontWeight.Normal, spanStyles[1].item.fontWeight)
        assertTrue("Secondary HR load span must be dimmed (alpha < 1f)", spanStyles[1].item.color.alpha < 1.0f)

        // Power row deduplicated: Normalized Power & Intensity Factor shown, duplicate "Load" slot omitted
        composeTestRule.onNodeWithText(context.getString(R.string.normalized_power_short)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.intensity_factor_short)).assertIsDisplayed()
        assertTrue(
            "Duplicate PowerMetricSlot.TSS 'Load' label must be omitted when unified TrainingLoadRow is active",
            composeTestRule.onAllNodesWithText(context.getString(R.string.tss_short), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        )

        // Compact cards show Dual Power+HR, HR-only, and RPE-only
        assertEquals(3, composeTestRule.onAllNodesWithTag("workout_compact_training_load_row", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertTrue(composeTestRule.onAllNodesWithText(loadLabel, useUnmergedTree = true).fetchSemanticsNodes().size >= 4)

        saveCapturedScreenshot("01_en_light_workout_details_and_compact.png")
    }

    @Test
    @Tst("TST-WKO-047.3")
    fun zeroLoadWorkout_cleanlyOmitsTrainingLoadRow_TST_WKO_047_3() {
        composeTestRule.setContent {
            WithLocaleAndScale(languageTag = "en", fontScale = 1.0f) {
                Column(modifier = Modifier.width(360.dp)) {
                    WorkoutDetails(data = baseDetails(trainingLoad = null))
                    WorkoutSummaryCompact(
                        uiState = baseCompactState(
                            name = "Walk Without Sensors",
                            sport = BSportType.UNKNOWN,
                            sportName = "Walk",
                            trainingLoad = null
                        ),
                        onMapClick = {},
                        onDeleteRequest = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        assertTrue(composeTestRule.onAllNodesWithTag("workout_details_training_load_row", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodesWithTag("workout_compact_training_load_row", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    @Tst("TST-WKO-047.4")
    fun stressLocaleDeDarkAndLightAt130FontScale_zeroOverflowZeroMidWordWrap_TST_WKO_047_4() {
        val dualLoad = ResolvedTrainingLoad(112.0, TrainingLoadSource.POWER, secondaryHrLoad = 98.0)
        val hrLoad = ResolvedTrainingLoad(93.0, TrainingLoadSource.HR)

        composeTestRule.setContent {
            WithLocaleAndScale(languageTag = "de", fontScale = 1.3f, darkTheme = true) {
                Column(
                    modifier = Modifier
                        .width(360.dp)
                        .testTag("screenshot_root")
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        WorkoutDetails(
                            data = baseDetails(
                                normalizedPowerWatts = 225.0,
                                intensityFactor = 0.86,
                                tss = 112.0,
                                trainingLoad = dualLoad
                            )
                        )
                    }
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        WorkoutDetails(
                            data = baseDetails(trainingLoad = hrLoad)
                        )
                    }
                    WorkoutSummaryCompact(
                        uiState = baseCompactState(
                            name = "Nachmittagsfahrt ohne Powermeter",
                            sport = BSportType.BIKE,
                            sportName = "Radfahren",
                            trainingLoad = dualLoad
                        ),
                        onMapClick = {},
                        onDeleteRequest = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val valueNodes = composeTestRule.onAllNodesWithTag("workout_details_training_load_value")
        assertEquals(2, valueNodes.fetchSemanticsNodes().size)
        for (i in 0 until 2) {
            val layout = readTextLayout(valueNodes[i])
            assertFalse("German 130% TrainingLoadRow[$i] must not visually overflow", layout.hasVisualOverflow)
            assertEquals("German 130% TrainingLoadRow[$i] must fit cleanly on 1 line at 360dp", 1, layout.lineCount)
        }
        val compactLayout = readTextLayout(composeTestRule.onNodeWithTag("workout_compact_training_load_value", useUnmergedTree = true))
        assertFalse("German 130% compact TrainingLoad must not visually overflow", compactLayout.hasVisualOverflow)
        assertEquals("German 130% compact TrainingLoad must fit on 1 line at 360dp", 1, compactLayout.lineCount)
        assertTrue(compactLayout.layoutInput.text.text.contains("Leistung"))
        assertTrue(compactLayout.layoutInput.text.text.contains("HF"))

        saveCapturedScreenshot("02_de_dark_130pct_360dp_dual_and_hr.png")
    }

    @Test
    @Tst("TST-WKO-047.4")
    fun stressLocalePlLightAt130FontScale_zeroOverflowZeroMidWordWrap_TST_WKO_047_4() {
        val dualLoad = ResolvedTrainingLoad(112.0, TrainingLoadSource.POWER, secondaryHrLoad = 98.0)

        composeTestRule.setContent {
            WithLocaleAndScale(languageTag = "pl", fontScale = 1.3f, darkTheme = false) {
                Column(
                    modifier = Modifier
                        .width(360.dp)
                        .testTag("screenshot_root")
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        WorkoutDetails(
                            data = baseDetails(
                                normalizedPowerWatts = 225.0,
                                intensityFactor = 0.86,
                                tss = 112.0,
                                trainingLoad = dualLoad
                            )
                        )
                    }
                    WorkoutSummaryCompact(
                        uiState = baseCompactState(
                            name = "Trening kolarski (Moc + Tętno)",
                            sport = BSportType.BIKE,
                            sportName = "Rower",
                            trainingLoad = dualLoad
                        ),
                        onMapClick = {},
                        onDeleteRequest = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val detailsLayout = readTextLayout(composeTestRule.onNodeWithTag("workout_details_training_load_value"))
        assertFalse("Polish 130% TrainingLoadRow must not overflow", detailsLayout.hasVisualOverflow)
        assertEquals("Polish 130% TrainingLoadRow must fit on 1 line at 360dp", 1, detailsLayout.lineCount)
        assertTrue(detailsLayout.layoutInput.text.text.contains("Moc"))
        assertTrue(detailsLayout.layoutInput.text.text.contains("Tętno"))

        val compactLayout = readTextLayout(composeTestRule.onNodeWithTag("workout_compact_training_load_value", useUnmergedTree = true))
        assertFalse("Polish 130% compact TrainingLoad must not overflow", compactLayout.hasVisualOverflow)
        assertEquals("Polish 130% compact TrainingLoad must fit on 1 line at 360dp", 1, compactLayout.lineCount)

        saveCapturedScreenshot("03_pl_light_130pct_360dp_dual_power_hr.png")
    }
}
