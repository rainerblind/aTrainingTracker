/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.ui.components.workoutextrema

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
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
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.ui.aftermath.LiveExtremaLabels
import com.atrainingtracker.trainingtracker.ui.aftermath.formatExtremaSensorValue
import com.atrainingtracker.trainingtracker.ui.aftermath.resolveExtremaUnitLabel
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
import kotlin.math.abs
import com.atrainingtracker.trainingtracker.testing.Tst

/**
 * Behavioral Robolectric Compose UI verification for [WorkoutExtrema] (`REQ-UI-011`, `REQ-UI-054`):
 * - `TST-UI-011`: Units formatted inside square brackets (`[bpm]`, `[km/h]`, `[W]`).
 * - `TST-UI-012`: Sensor label & numeric values share 16.sp/bodyLarge visual scale vs micro unit.
 * - `TST-UI-013`: Data row elements (`label`, `[unit]`, `min`, `avg`, `max`) align to bottom edge.
 * - `TST-UI-014`: Units render with micro fontSize (`< 16.sp`) and lighter reduced alpha (`< 1f`).
 * - `TST-UI-015`: Average column header displays `"Ø"` rather than `"average"`.
 * - `TST-UI-019`: Context-aware bolding (HR/Power: Avg+Max; Speed/Cadence: Avg; Alt/Temp: Min+Max).
 * - `TST-UI-020` / `TST-UI-059`: Placeholder `"-"` uses disabled alpha (`< unit alpha < value alpha`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class WorkoutExtremaUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun readTextLayout(interaction: SemanticsNodeInteraction): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val action = interaction.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult]
        assertTrue("GetTextLayoutResult action succeeded", action.action?.invoke(results) == true)
        assertTrue("At least one TextLayoutResult present", results.isNotEmpty())
        return results.first()
    }

    private fun sampleExtremaState(): ExtremaUiState = ExtremaUiState(
        workoutId = 42L,
        rows = listOf(
            ExtremaRowUiState("Power", "-", "215", "640", "W", R.drawable.ic_power, boldAvg = true, boldMax = true),
            ExtremaRowUiState("HR", "65", "142", "185", "bpm", R.drawable.ic_heart_rate, boldAvg = true, boldMax = true),
            ExtremaRowUiState("Speed", "-", "24.5", "52.1", "km/h", R.drawable.ic_speed, boldAvg = true),
            ExtremaRowUiState("Cadence", "-", "85", "112", "rpm", R.drawable.ic_cadence, boldAvg = true),
            ExtremaRowUiState("Alt", "150", "210", "410", "m", R.drawable.ic_altitude, boldMin = true, boldMax = true),
            ExtremaRowUiState("Temp", "18", "22", "25", "°C", R.drawable.ic_temp_max, boldMin = true, boldMax = true)
        )
    )

    @Test
    @Tst("TST-UI-011", "TST-UI-012", "TST-UI-013")
    fun workoutExtrema_verifiesBracketsNotationTypographyHierarchyAlignmentAndAlphas_TST_UI_011_015_019_020_059() {
        // TST-UI-011, TST-UI-012, TST-UI-013, TST-UI-014, TST-UI-015, TST-UI-019, TST-UI-020, TST-UI-059
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    WorkoutExtrema(uiState = sampleExtremaState())
                }
            }
        }
        composeTestRule.waitForIdle()

        // TST-UI-015: Header uses mathematical Ø symbol and not the word "average"
        composeTestRule.onNodeWithText("Ø").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("average", ignoreCase = true).fetchSemanticsNodes().also {
            assertTrue("Header must not spell 'average'", it.isEmpty())
        }

        // TST-UI-011: Units surrounded by square brackets
        composeTestRule.onNodeWithText("[W]").assertIsDisplayed()
        composeTestRule.onNodeWithText("[bpm]").assertIsDisplayed()
        composeTestRule.onNodeWithText("[km/h]").assertIsDisplayed()
        composeTestRule.onNodeWithText("[rpm]").assertIsDisplayed()
        composeTestRule.onNodeWithText("[m]").assertIsDisplayed()
        composeTestRule.onNodeWithText("[°C]").assertIsDisplayed()

        // TST-UI-012 & TST-UI-014: Label and numeric values share bodyLarge (16.sp); unit uses smaller labelSmall + reduced alpha
        val hrLabelStyle = readTextLayout(composeTestRule.onNodeWithText("HR")).layoutInput.style
        val hrUnitStyle = readTextLayout(composeTestRule.onNodeWithText("[bpm]")).layoutInput.style
        val hrAvgStyle = readTextLayout(composeTestRule.onNodeWithText("142")).layoutInput.style
        assertEquals(hrLabelStyle.fontSize.value, hrAvgStyle.fontSize.value, 0.5f)
        assertTrue("Unit fontSize (${hrUnitStyle.fontSize}) must be smaller than label (${hrLabelStyle.fontSize})", hrUnitStyle.fontSize.value < hrLabelStyle.fontSize.value)
        assertTrue("Unit alpha (${hrUnitStyle.color.alpha}) must be lighter than value (${hrAvgStyle.color.alpha})", hrUnitStyle.color.alpha < hrAvgStyle.color.alpha)

        // TST-UI-013: Label, unit, min/avg/max on HR row share aligned bottom edge
        val hrLabelBounds = composeTestRule.onNodeWithText("HR").getBoundsInRoot()
        val hrUnitBounds = composeTestRule.onNodeWithText("[bpm]").getBoundsInRoot()
        val hrAvgBounds = composeTestRule.onNodeWithText("142").getBoundsInRoot()
        val hrMaxBounds = composeTestRule.onNodeWithText("185").getBoundsInRoot()
        assertTrue("Unit bottom aligns with label bottom", abs((hrUnitBounds.bottom - hrLabelBounds.bottom).value) <= 3f)
        assertTrue("Avg bottom aligns with label bottom", abs((hrAvgBounds.bottom - hrLabelBounds.bottom).value) <= 3f)
        assertTrue("Max bottom aligns with label bottom", abs((hrMaxBounds.bottom - hrLabelBounds.bottom).value) <= 3f)

        // TST-UI-019: Context-aware bolding
        assertEquals(FontWeight.Bold, readTextLayout(composeTestRule.onNodeWithText("142")).layoutInput.style.fontWeight) // HR Avg
        assertEquals(FontWeight.Bold, readTextLayout(composeTestRule.onNodeWithText("185")).layoutInput.style.fontWeight) // HR Max
        assertTrue(readTextLayout(composeTestRule.onNodeWithText("65")).layoutInput.style.fontWeight != FontWeight.Bold) // HR Min not bold

        assertEquals(FontWeight.Bold, readTextLayout(composeTestRule.onNodeWithText("24.5")).layoutInput.style.fontWeight) // Speed Avg
        assertTrue(readTextLayout(composeTestRule.onNodeWithText("52.1")).layoutInput.style.fontWeight != FontWeight.Bold) // Speed Max not bold

        assertEquals(FontWeight.Bold, readTextLayout(composeTestRule.onNodeWithText("150")).layoutInput.style.fontWeight) // Alt Min
        assertEquals(FontWeight.Bold, readTextLayout(composeTestRule.onNodeWithText("410")).layoutInput.style.fontWeight) // Alt Max
        assertTrue(readTextLayout(composeTestRule.onNodeWithText("210")).layoutInput.style.fontWeight != FontWeight.Bold) // Alt Avg not bold

        // TST-UI-020 / TST-UI-059: Placeholder "-" has disabled alpha < unit medium alpha < full numeric alpha
        val dashAlpha = readTextLayout(composeTestRule.onAllNodesWithText("-").onFirst()).layoutInput.style.color.alpha
        assertTrue("Placeholder '-' alpha ($dashAlpha) must be lighter than unit alpha (${hrUnitStyle.color.alpha})", dashAlpha < hrUnitStyle.color.alpha)
        assertTrue("Placeholder '-' alpha ($dashAlpha) must be <= 0.45", dashAlpha <= 0.45f)
    }

    @Test
    @Tst("TST-UI-011", "TST-UI-012", "TST-UI-013")
    fun resolveExtremaUnitLabel_andFormatExtremaSensorValue_groundContactBalanceAcrossAll9Locales_ATT_10485() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val expectedByLocale = listOf(
            Triple("en", "% L", Triple("46.8", "50.9", "53.5")),
            Triple("de", "% L", Triple("46,8", "50,9", "53,5")),
            Triple("es", "% I", Triple("46,8", "50,9", "53,5")),
            Triple("fr", "% G", Triple("46,8", "50,9", "53,5")),
            Triple("it", "% S", Triple("46,8", "50,9", "53,5")),
            Triple("ja", "% 左", Triple("46.8", "50.9", "53.5")),
            Triple("nl", "% L", Triple("46,8", "50,9", "53,5")),
            Triple("pl", "% L", Triple("46,8", "50,9", "53,5")),
            Triple("pt", "% E", Triple("46,8", "50,9", "53,5"))
        )

        for ((tag, expectedUnit, expectedValues) in expectedByLocale) {
            val localizedContext = StressLocaleComposeTestHelper.createLocalizedContext(baseContext, tag, 1.0f)
            val locale = Locale.forLanguageTag(tag)
            assertEquals("[$tag] unitLabel", expectedUnit, resolveExtremaUnitLabel(localizedContext, SensorType.GROUND_CONTACT_BALANCE))
            assertEquals("[$tag] LiveExtremaLabels.gctBalanceUnit", expectedUnit, LiveExtremaLabels.from(localizedContext).gctBalanceUnit)
            assertEquals("[$tag] min", expectedValues.first, formatExtremaSensorValue(SensorType.GROUND_CONTACT_BALANCE, 46.8, locale))
            assertEquals("[$tag] avg", expectedValues.second, formatExtremaSensorValue(SensorType.GROUND_CONTACT_BALANCE, 50.9, locale))
            assertEquals("[$tag] max", expectedValues.third, formatExtremaSensorValue(SensorType.GROUND_CONTACT_BALANCE, 53.5, locale))
        }
    }

    @Test
    @Tst("TST-UI-011", "TST-UI-012", "TST-UI-013")
    fun workoutExtrema_groundContactBalance_rendersSingleLineWithoutOverlapAt360dpAnd130PctDe_ATT_10485() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val deContext = StressLocaleComposeTestHelper.createLocalizedContext(baseContext, "de", 1.3f)
        val gctLabel = deContext.getString(R.string.ground_contact_balance_short)
        val gctUnit = resolveExtremaUnitLabel(deContext, SensorType.GROUND_CONTACT_BALANCE)
        val minText = formatExtremaSensorValue(SensorType.GROUND_CONTACT_BALANCE, 46.8, Locale.GERMANY)
        val avgText = formatExtremaSensorValue(SensorType.GROUND_CONTACT_BALANCE, 50.9, Locale.GERMANY)
        val maxText = formatExtremaSensorValue(SensorType.GROUND_CONTACT_BALANCE, 53.5, Locale.GERMANY)

        val state = ExtremaUiState(
            workoutId = 10485L,
            rows = listOf(
                ExtremaRowUiState("HF", "92", "152", "164", "bpm", R.drawable.ic_heart_rate, boldAvg = true, boldMax = true),
                ExtremaRowUiState("Geschw.", "-", "7,5", "11,4", "km/h", R.drawable.ic_speed, boldAvg = true),
                ExtremaRowUiState("Tempo", "5:17", "8:02", "-", "min/km", R.drawable.ic_speed, boldAvg = true),
                ExtremaRowUiState("Freq.", "-", "80", "86", "/min", R.drawable.ic_cadence, boldAvg = true),
                ExtremaRowUiState("Höhe", "407", "461", "520", "m", R.drawable.ic_altitude, boldMin = true, boldMax = true),
                ExtremaRowUiState("Vert. Osz.", "5,0", "8,2", "10,5", "cm", R.drawable.ic_cadence, boldAvg = true),
                ExtremaRowUiState("BKZ", "214", "244", "346", "ms", R.drawable.ic_cadence, boldAvg = true),
                ExtremaRowUiState(gctLabel, minText, avgText, maxText, gctUnit, R.drawable.ic_cadence, boldAvg = true),
                ExtremaRowUiState("Schrittl.", "0,45", "0,78", "1,11", "m", R.drawable.ic_cadence, boldAvg = true),
                ExtremaRowUiState("Vert. Verh.", "7,3", "10,6", "15,5", "%", R.drawable.ic_cadence, boldAvg = true)
            )
        )

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalContext provides deContext,
                LocalConfiguration provides deContext.resources.configuration,
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(
                        modifier = Modifier
                            .width(360.dp)
                            .testTag("extrema_de_360dp_130pct")
                    ) {
                        Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                            WorkoutExtrema(uiState = state)
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val containerBounds = composeTestRule.onNodeWithTag("extrema_de_360dp_130pct").getUnclippedBoundsInRoot()
        StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
            node = composeTestRule.onNodeWithText("BKZ-Bal."),
            label = "de 360dp 130% BKZ-Bal. label",
            expectedText = "BKZ-Bal.",
            containerBounds = containerBounds
        )
        StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
            node = composeTestRule.onNodeWithText("[% L]"),
            label = "de 360dp 130% [% L] unit",
            expectedText = "[% L]",
            containerBounds = containerBounds
        )
        val minNode = composeTestRule.onNodeWithText("46,8")
        val avgNode = composeTestRule.onNodeWithText("50,9")
        val maxNode = composeTestRule.onNodeWithText("53,5")
        StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(minNode, "de 360dp 130% min", "46,8", containerBounds)
        StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(avgNode, "de 360dp 130% avg", "50,9", containerBounds)
        StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(maxNode, "de 360dp 130% max", "53,5", containerBounds)

        // Verify zero horizontal overlap between label/unit and min/avg/max columns
        val unitBounds = composeTestRule.onNodeWithText("[% L]").getBoundsInRoot()
        val minBounds = minNode.getBoundsInRoot()
        val avgBounds = avgNode.getBoundsInRoot()
        val maxBounds = maxNode.getBoundsInRoot()
        assertTrue("Unit (${unitBounds.right}) must not overlap min (${minBounds.left})", unitBounds.right <= minBounds.left + 0.5.dp)
        assertTrue("Min (${minBounds.right}) must not overlap avg (${avgBounds.left})", minBounds.right <= avgBounds.left + 0.5.dp)
        assertTrue("Avg (${avgBounds.right}) must not overlap max (${maxBounds.left})", avgBounds.right <= maxBounds.left + 0.5.dp)

        // Capture PNG screenshot for Rule 8.5 inspection
        val bitmap = composeTestRule.onNodeWithTag("extrema_de_360dp_130pct").captureToImage().asAndroidBitmap()
        GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bitmap,
            trackedRelativePath = "ATT-10485_extrema_de_360dp_130pct.png"
        )
    }

    @Test
    @Tst("TST-UI-011", "TST-UI-012", "TST-UI-013")
    fun workoutExtrema_groundContactBalance_rendersCleanlyInEnglishAt360dp_ATT_10485() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val enContext = StressLocaleComposeTestHelper.createLocalizedContext(baseContext, "en", 1.0f)
        val gctLabel = enContext.getString(R.string.ground_contact_balance_short)
        val gctUnit = resolveExtremaUnitLabel(enContext, SensorType.GROUND_CONTACT_BALANCE)

        val state = ExtremaUiState(
            workoutId = 10486L,
            rows = listOf(
                ExtremaRowUiState("HR", "92", "152", "164", "bpm", R.drawable.ic_heart_rate, boldAvg = true, boldMax = true),
                ExtremaRowUiState("Speed", "-", "7.5", "11.4", "km/h", R.drawable.ic_speed, boldAvg = true),
                ExtremaRowUiState("Pace", "5:17", "8:02", "-", "min/km", R.drawable.ic_speed, boldAvg = true),
                ExtremaRowUiState("Cadence", "-", "80", "86", "/min", R.drawable.ic_cadence, boldAvg = true),
                ExtremaRowUiState("Alt.", "407", "461", "520", "m", R.drawable.ic_altitude, boldMin = true, boldMax = true),
                ExtremaRowUiState("Vert. Osc.", "5.0", "8.2", "10.5", "cm", R.drawable.ic_cadence, boldAvg = true),
                ExtremaRowUiState("GCT", "214", "244", "346", "ms", R.drawable.ic_cadence, boldAvg = true),
                ExtremaRowUiState(gctLabel, "46.8", "50.9", "53.5", gctUnit, R.drawable.ic_cadence, boldAvg = true),
                ExtremaRowUiState("Stride", "0.45", "0.78", "1.11", "m", R.drawable.ic_cadence, boldAvg = true),
                ExtremaRowUiState("Vert. Ratio", "7.3", "10.6", "15.5", "%", R.drawable.ic_cadence, boldAvg = true)
            )
        )

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalContext provides enContext,
                LocalConfiguration provides enContext.resources.configuration,
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.0f)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(
                        modifier = Modifier
                            .width(360.dp)
                            .testTag("extrema_en_360dp_100pct")
                    ) {
                        Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                            WorkoutExtrema(uiState = state)
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val containerBounds = composeTestRule.onNodeWithTag("extrema_en_360dp_100pct").getUnclippedBoundsInRoot()
        StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(composeTestRule.onNodeWithText("GCT Bal."), "en 360dp label", "GCT Bal.", containerBounds)
        StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(composeTestRule.onNodeWithText("[% L]"), "en 360dp unit", "[% L]", containerBounds)
        StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(composeTestRule.onNodeWithText("46.8"), "en 360dp min", "46.8", containerBounds)
        StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(composeTestRule.onNodeWithText("50.9"), "en 360dp avg", "50.9", containerBounds)
        StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(composeTestRule.onNodeWithText("53.5"), "en 360dp max", "53.5", containerBounds)

        val bitmap = composeTestRule.onNodeWithTag("extrema_en_360dp_100pct").captureToImage().asAndroidBitmap()
        GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bitmap,
            trackedRelativePath = "ATT-10485_extrema_en_360dp_100pct.png"
        )
    }
}
