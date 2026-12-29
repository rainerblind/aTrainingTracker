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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocalFireDepartment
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
import androidx.compose.ui.test.getUnclippedBoundsInRoot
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import kotlin.math.abs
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
 * Behavioral Robolectric Compose UI & Rule 8.5 visual verification for multi-sport Training Load,
 * distinct [Icons.Outlined.LocalFireDepartment] icon, and balanced right-hand `Load / h` column
 * in [WorkoutDetails] (shared by `WorkoutSummary` & `WorkoutDetailTabbedContent`) and
 * [WorkoutSummaryCompact] (`REQ-WKO-047.3`–`REQ-WKO-047.5`, `TST-WKO-047.3`–`TST-WKO-047.5`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h1400dp-xhdpi")
class TrainingLoadWorkoutDetailsUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun readTextLayout(interaction: SemanticsNodeInteraction): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val action = interaction.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult]
        assertTrue("GetTextLayoutResult must be supported", action.action?.invoke(results) == true)
        return results.first()
    }

    /**
     * Verifies a multi-line or single-line text layout has zero visual overflow and zero
     * mid-word breaks (every line break occurs cleanly on whitespace, never splitting letters).
     */
    private fun assertNoOverflowOrMidWordWrap(layout: TextLayoutResult, label: String, maxLinesAllowed: Int = 2) {
        val raw = layout.layoutInput.text.text
        assertFalse(
            "$label must not visually overflow (text='$raw', size=${layout.size}, overflowW=${layout.didOverflowWidth}, overflowH=${layout.didOverflowHeight}, lines=${layout.lineCount})",
            layout.hasVisualOverflow
        )
        assertTrue("$label lineCount=${layout.lineCount} exceeds max=$maxLinesAllowed (text='$raw')", layout.lineCount <= maxLinesAllowed)
        for (line in 0 until layout.lineCount) {
            assertFalse("$label line $line must not be ellipsized (text='$raw')", layout.isLineEllipsized(line))
        }
        for (line in 0 until layout.lineCount - 1) {
            val endOffset = layout.getLineEnd(line, visibleEnd = true)
            val nextStart = layout.getLineStart(line + 1)
            val beforeChar = raw.getOrNull(endOffset - 1)
            val afterChar = raw.getOrNull(nextStart)
            val brokeInsideWord = beforeChar != null && afterChar != null &&
                beforeChar.isLetterOrDigit() && afterChar.isLetterOrDigit()
            assertFalse(
                "$label must not break mid-word between '$beforeChar' and '$afterChar' in '$raw'",
                brokeInsideWord
            )
        }
    }

    private fun baseDetails(
        sport: BSportType = BSportType.BIKE,
        activeTimeSec: Long = 7080L,
        totalTimeSec: Long = 7200L,
        normalizedPowerWatts: Double? = null,
        intensityFactor: Double? = null,
        tss: Double? = null,
        trainingLoad: ResolvedTrainingLoad? = null,
        efficiencyFactor: Double? = 2.72,
        aerobicDecouplingPct: Double? = 15.5,
        isPowerBasedEfficiency: Boolean = false,
        isAerobicDecouplingHighDrift: Boolean = true
    ) = WorkoutDetailsData(
        totalDistance = 45_440.0,
        activeTimeSec = activeTimeSec,
        totalTimeSec = totalTimeSec,
        avgSpeedMps = 6.40,
        ascentMeters = 384L,
        descentMeters = 386L,
        bSportType = sport,
        maxDisplacement = 15_740.0,
        efficiencyFactor = efficiencyFactor,
        aerobicDecouplingPct = aerobicDecouplingPct,
        isPowerBasedEfficiency = isPowerBasedEfficiency,
        isAerobicDecouplingHighDrift = isAerobicDecouplingHighDrift,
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
        val customDir = System.getProperty("att.screenshotDir")
        return if (!customDir.isNullOrBlank()) {
            File(customDir, fileName)
        } else {
            File(repoRoot, "app/build/outputs/test-screenshots/ATT-10906/$fileName")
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
    @Tst("TST-WKO-047.4")
    fun computeTrainingLoadPerHour_coversPowerHrRpeAndDurationGuards_TST_WKO_047_4() {
        // Distinct outlined flame icon contract (ATT-10906)
        assertEquals(Icons.Outlined.LocalFireDepartment, TRAINING_LOAD_ICON)

        // Realistic Power, HR, and RPE workouts
        assertEquals(48, computeTrainingLoadPerHour(primaryLoad = 95.0, activeTimeSec = 7102L))
        assertEquals(57, computeTrainingLoadPerHour(primaryLoad = 112.4, activeTimeSec = 7080L))
        assertEquals(100, computeTrainingLoadPerHour(primaryLoad = 100.0, activeTimeSec = 3600L))
        assertEquals(60, computeTrainingLoadPerHour(primaryLoad = 60.0, activeTimeSec = 3600L))

        // Exact 60-second minimum boundary is allowed
        assertEquals(90, computeTrainingLoadPerHour(primaryLoad = 1.5, activeTimeSec = 60L))

        // Tiny, zero, negative durations are gracefully omitted
        assertNull(computeTrainingLoadPerHour(primaryLoad = 15.0, activeTimeSec = 59L))
        assertNull(computeTrainingLoadPerHour(primaryLoad = 15.0, activeTimeSec = 1L))
        assertNull(computeTrainingLoadPerHour(primaryLoad = 95.0, activeTimeSec = 0L))
        assertNull(computeTrainingLoadPerHour(primaryLoad = 95.0, activeTimeSec = -120L))

        // Non-finite, non-positive, or sub-0.5/h loads are gracefully omitted
        assertNull(computeTrainingLoadPerHour(primaryLoad = Double.NaN, activeTimeSec = 3600L))
        assertNull(computeTrainingLoadPerHour(primaryLoad = Double.POSITIVE_INFINITY, activeTimeSec = 3600L))
        assertNull(computeTrainingLoadPerHour(primaryLoad = 0.0, activeTimeSec = 3600L))
        assertNull(computeTrainingLoadPerHour(primaryLoad = 0.4, activeTimeSec = 3600L))
        assertNull(computeTrainingLoadPerHour(primaryLoad = 1.0, activeTimeSec = 36_000L))
    }

    @Test
    @Tst("TST-WKO-047.3")
    fun workoutDetailsAndCompactCard_renderDualPowerHrSingleHrRpeAndOmitZeroLoad_TST_WKO_047_3() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val loadLabel = context.getString(R.string.tss)

        // 1. Dual Power + HR ride in WorkoutDetails (alongside Efficiency row for icon-contrast proof) + WorkoutSummaryCompact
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
                                activeTimeSec = 7080L,
                                normalizedPowerWatts = 225.0,
                                intensityFactor = 0.86,
                                tss = 112.4,
                                trainingLoad = dualLoad,
                                efficiencyFactor = 1.54,
                                aerobicDecouplingPct = 3.2,
                                isPowerBasedEfficiency = true,
                                isAerobicDecouplingHighDrift = false
                            ),
                            enableCogganPowerMetrics = true,
                            showCogganPowerInWorkoutSummary = true,
                            enableAerobicEfficiencyModel = true,
                            showAerobicEfficiencyInWorkoutSummary = true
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
                            trainingLoad = ResolvedTrainingLoad(95.0, TrainingLoadSource.HR)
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
        // Training Load row, flame icon, primary+secondary value & Load/h right column displayed
        composeTestRule.onNodeWithTag("workout_details_training_load_row").assertIsDisplayed()
        composeTestRule.onNodeWithTag("workout_details_training_load_icon", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("workout_details_training_load_rate_column", useUnmergedTree = true).assertIsDisplayed()
        val rateLabelNode = composeTestRule.onNodeWithTag("workout_details_training_load_rate_label", useUnmergedTree = true)
        val rateValueNode = composeTestRule.onNodeWithTag("workout_details_training_load_rate_value", useUnmergedTree = true)
        rateLabelNode.assertIsDisplayed()
        rateValueNode.assertIsDisplayed()
        val rateLabelText = readTextLayout(rateLabelNode).layoutInput.text.text
        val rateValueLayout = readTextLayout(rateValueNode)
        val rateValueText = rateValueLayout.layoutInput.text.text
        assertEquals("Load / h", rateLabelText)
        assertTrue("Expected 57 /h in '$rateValueText'", rateValueText.contains("57") && rateValueText.contains("/h"))
        assertNoOverflowOrMidWordWrap(rateValueLayout, "EN Load / h value", maxLinesAllowed = 1)

        // Balanced 2-column horizontal alignment (same top baseline, non-overlapping columns)
        val leftLabelBounds = composeTestRule.onNodeWithTag("workout_details_training_load_label", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val rightLabelBounds = rateLabelNode.getUnclippedBoundsInRoot()
        assertTrue(
            "Left & right column labels must share top baseline (${leftLabelBounds.top} vs ${rightLabelBounds.top})",
            abs((leftLabelBounds.top - rightLabelBounds.top).value) <= 2f
        )
        assertTrue(
            "Right Load / h column must sit to the right of left Training Load column",
            leftLabelBounds.right < rightLabelBounds.left
        )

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

        // Compact cards show Dual Power+HR, HR-only, and RPE-only with flame icon
        assertEquals(3, composeTestRule.onAllNodesWithTag("workout_compact_training_load_row", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(3, composeTestRule.onAllNodesWithTag("workout_compact_training_load_icon", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertTrue(composeTestRule.onAllNodesWithText(loadLabel, useUnmergedTree = true).fetchSemanticsNodes().size >= 4)

        saveCapturedScreenshot("01_en_light_workout_details_and_compact.png")
    }

    @Test
    @Tst("TST-WKO-047.4")
    fun shortOrZeroDuration_gracefullyOmitsLoadPerHourColumn_TST_WKO_047_4() {
        composeTestRule.setContent {
            WithLocaleAndScale(languageTag = "en", fontScale = 1.0f) {
                Column(modifier = Modifier.width(360.dp)) {
                    WorkoutDetails(
                        data = baseDetails(
                            activeTimeSec = 0L,
                            trainingLoad = ResolvedTrainingLoad(20.0, TrainingLoadSource.RPE)
                        )
                    )
                    WorkoutDetails(
                        data = baseDetails(
                            activeTimeSec = 59L,
                            trainingLoad = ResolvedTrainingLoad(15.0, TrainingLoadSource.HR)
                        )
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        assertEquals(2, composeTestRule.onAllNodesWithTag("workout_details_training_load_row", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertTrue(
            "Load / h right column must be omitted for zero or < 60 s active duration",
            composeTestRule.onAllNodesWithTag("workout_details_training_load_rate_column", useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        )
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
    @Tst("TST-WKO-047.5")
    fun stressLocaleDeDarkAndLightAt130FontScale_zeroOverflowZeroMidWordWrap_TST_WKO_047_5() {
        val dualLoad = ResolvedTrainingLoad(112.4, TrainingLoadSource.POWER, secondaryHrLoad = 98.2)
        val hrLoad = ResolvedTrainingLoad(95.0, TrainingLoadSource.HR)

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
                                activeTimeSec = 7080L,
                                normalizedPowerWatts = 225.0,
                                intensityFactor = 0.86,
                                tss = 112.4,
                                trainingLoad = dualLoad,
                                efficiencyFactor = 1.54,
                                aerobicDecouplingPct = 3.2,
                                isPowerBasedEfficiency = true,
                                isAerobicDecouplingHighDrift = false
                            ),
                            enableCogganPowerMetrics = true,
                            showCogganPowerInWorkoutSummary = true,
                            enableAerobicEfficiencyModel = true,
                            showAerobicEfficiencyInWorkoutSummary = true
                        )
                    }
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        WorkoutDetails(
                            data = baseDetails(
                                activeTimeSec = 7102L,
                                totalTimeSec = 7246L,
                                trainingLoad = hrLoad,
                                efficiencyFactor = 2.72,
                                aerobicDecouplingPct = 15.5,
                                isPowerBasedEfficiency = false,
                                isAerobicDecouplingHighDrift = true
                            ),
                            enableAerobicEfficiencyModel = true,
                            showAerobicEfficiencyInWorkoutSummary = true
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

        val labelNodes = composeTestRule.onAllNodesWithTag("workout_details_training_load_label", useUnmergedTree = true)
        val valueNodes = composeTestRule.onAllNodesWithTag("workout_details_training_load_value")
        val rateLabelNodes = composeTestRule.onAllNodesWithTag("workout_details_training_load_rate_label", useUnmergedTree = true)
        val rateValueNodes = composeTestRule.onAllNodesWithTag("workout_details_training_load_rate_value", useUnmergedTree = true)
        assertEquals(2, labelNodes.fetchSemanticsNodes().size)
        assertEquals(2, valueNodes.fetchSemanticsNodes().size)
        assertEquals(2, rateLabelNodes.fetchSemanticsNodes().size)
        assertEquals(2, rateValueNodes.fetchSemanticsNodes().size)

        for (i in 0 until 2) {
            assertNoOverflowOrMidWordWrap(readTextLayout(labelNodes[i]), "DE 130% TrainingLoadRow[$i] label", maxLinesAllowed = 1)
            assertNoOverflowOrMidWordWrap(readTextLayout(valueNodes[i]), "DE 130% TrainingLoadRow[$i] value", maxLinesAllowed = 2)
            val rateLabelLayout = readTextLayout(rateLabelNodes[i])
            assertNoOverflowOrMidWordWrap(rateLabelLayout, "DE 130% Load/h label[$i]", maxLinesAllowed = 1)
            assertEquals("Belastung / h", rateLabelLayout.layoutInput.text.text)
            assertNoOverflowOrMidWordWrap(readTextLayout(rateValueNodes[i]), "DE 130% Load/h value[$i]", maxLinesAllowed = 1)
        }
        assertTrue(readTextLayout(rateValueNodes[0]).layoutInput.text.text.contains("57"))
        assertTrue(readTextLayout(rateValueNodes[1]).layoutInput.text.text.contains("48"))

        val compactLayout = readTextLayout(composeTestRule.onNodeWithTag("workout_compact_training_load_value", useUnmergedTree = true))
        assertNoOverflowOrMidWordWrap(compactLayout, "DE 130% compact TrainingLoad", maxLinesAllowed = 1)
        assertTrue(compactLayout.layoutInput.text.text.contains("Leistung"))
        assertTrue(compactLayout.layoutInput.text.text.contains("HF"))

        saveCapturedScreenshot("02_de_dark_130pct_360dp_dual_and_hr.png")
    }

    @Test
    @Tst("TST-WKO-047.5")
    fun stressLocalePlLightAt130FontScale_zeroOverflowZeroMidWordWrap_TST_WKO_047_5() {
        val dualLoad = ResolvedTrainingLoad(112.4, TrainingLoadSource.POWER, secondaryHrLoad = 98.2)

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
                                activeTimeSec = 7080L,
                                normalizedPowerWatts = 225.0,
                                intensityFactor = 0.86,
                                tss = 112.4,
                                trainingLoad = dualLoad,
                                efficiencyFactor = 1.54,
                                aerobicDecouplingPct = 3.2,
                                isPowerBasedEfficiency = true,
                                isAerobicDecouplingHighDrift = false
                            ),
                            enableCogganPowerMetrics = true,
                            showCogganPowerInWorkoutSummary = true,
                            enableAerobicEfficiencyModel = true,
                            showAerobicEfficiencyInWorkoutSummary = true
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

        val detailsLabelLayout = readTextLayout(composeTestRule.onNodeWithTag("workout_details_training_load_label", useUnmergedTree = true))
        assertNoOverflowOrMidWordWrap(detailsLabelLayout, "PL 130% TrainingLoadRow label", maxLinesAllowed = 1)
        val detailsLayout = readTextLayout(composeTestRule.onNodeWithTag("workout_details_training_load_value"))
        assertNoOverflowOrMidWordWrap(detailsLayout, "PL 130% TrainingLoadRow value", maxLinesAllowed = 2)
        assertTrue(detailsLayout.layoutInput.text.text.contains("Moc"))
        assertTrue(detailsLayout.layoutInput.text.text.contains("Tętno"))

        val rateLabelLayout = readTextLayout(composeTestRule.onNodeWithTag("workout_details_training_load_rate_label", useUnmergedTree = true))
        val rateValueLayout = readTextLayout(composeTestRule.onNodeWithTag("workout_details_training_load_rate_value", useUnmergedTree = true))
        assertNoOverflowOrMidWordWrap(rateLabelLayout, "PL 130% Load/h label", maxLinesAllowed = 1)
        assertNoOverflowOrMidWordWrap(rateValueLayout, "PL 130% Load/h value", maxLinesAllowed = 1)
        assertEquals("Obciążenie / h", rateLabelLayout.layoutInput.text.text)
        assertTrue(rateValueLayout.layoutInput.text.text.contains("57"))

        val compactLayout = readTextLayout(composeTestRule.onNodeWithTag("workout_compact_training_load_value", useUnmergedTree = true))
        assertNoOverflowOrMidWordWrap(compactLayout, "PL 130% compact TrainingLoad", maxLinesAllowed = 1)

        saveCapturedScreenshot("03_pl_light_130pct_360dp_dual_power_hr.png")
    }

    @Test
    @Tst("TST-WKO-047.5")
    fun allNineLocales_dualLoadAndLoadPerHourRenderWithoutClippingOrMidWordWrap_TST_WKO_047_5() {
        val locales = listOf("en", "de", "es", "fr", "it", "ja", "nl", "pl", "pt")
        val dualLoad = ResolvedTrainingLoad(112.4, TrainingLoadSource.POWER, secondaryHrLoad = 98.2)

        composeTestRule.setContent {
            Column(modifier = Modifier.width(360.dp)) {
                locales.forEach { tag ->
                    WithLocaleAndScale(languageTag = tag, fontScale = 1.3f, darkTheme = false) {
                        Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                            TrainingLoadRow(
                                trainingLoad = dualLoad,
                                activeTimeSec = 7080L,
                                modifier = Modifier.testTag("row_$tag")
                            )
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val valueNodes = composeTestRule.onAllNodesWithTag("workout_details_training_load_value", useUnmergedTree = true)
        val rateLabelNodes = composeTestRule.onAllNodesWithTag("workout_details_training_load_rate_label", useUnmergedTree = true)
        val rateValueNodes = composeTestRule.onAllNodesWithTag("workout_details_training_load_rate_value", useUnmergedTree = true)
        assertEquals(locales.size, valueNodes.fetchSemanticsNodes().size)
        assertEquals(locales.size, rateLabelNodes.fetchSemanticsNodes().size)
        assertEquals(locales.size, rateValueNodes.fetchSemanticsNodes().size)

        locales.forEachIndexed { idx, lang ->
            assertNoOverflowOrMidWordWrap(readTextLayout(valueNodes[idx]), "[$lang] 130% TrainingLoad value", maxLinesAllowed = 2)
            assertNoOverflowOrMidWordWrap(readTextLayout(rateLabelNodes[idx]), "[$lang] 130% Load/h label", maxLinesAllowed = 1)
            assertNoOverflowOrMidWordWrap(readTextLayout(rateValueNodes[idx]), "[$lang] 130% Load/h value", maxLinesAllowed = 1)
        }
    }
}
