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

package com.atrainingtracker.trainingtracker.migration

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Deterministic behavioral Compose UI tests verifying vertical height stability of
 * [StateOverlaySection]'s progress and loading cards during rapid bulk import updates (`ATT-10638`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class ImportProgressCardHeightStabilityUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    private fun readTextLayoutResult(tag: String): TextLayoutResult {
        val node = composeRule.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        val action = node.config[SemanticsActions.GetTextLayoutResult].action
        assertTrue("Node '$tag' must expose GetTextLayoutResult", action?.invoke(results) == true)
        assertTrue("Node '$tag' must produce a TextLayoutResult", results.isNotEmpty())
        return results.first()
    }

    @Test
    fun normalizeSingleLineOverlayText_collapsesLineBreaksCleanly() {
        assertEquals("Run", normalizeSingleLineOverlayText("Run"))
        assertEquals("Morning Long Run", normalizeSingleLineOverlayText("Morning\nLong\r\nRun"))
        assertEquals("Alpha Beta Gamma", normalizeSingleLineOverlayText("  Alpha \r\n\n  Beta\t\rGamma  "))
        assertEquals("Line A Line B", normalizeSingleLineOverlayText("Line A\u2028Line B\u2029"))
        assertEquals("", normalizeSingleLineOverlayText("\r\n\n  \t "))
    }

    @Test
    @Tst("TST-MIG-067.4")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun stateProgressCard_maintainsExactHeightAcrossShortLongAndNewlineWorkoutNames() {
        val shortName = "Run"
        val long200Name = "Morning Alpine Endurance Gran Fondo Training Ride ".repeat(4)
        assertEquals(200, long200Name.length)
        val newlineName = "Morning\nLong\r\nRun"
        val longNewlineName = "Morning\nEndurance\r\nRide " + "A".repeat(180)
        val blankNewlinesName = "\r\n\n"

        var uiState by mutableStateOf<BackupRestoreViewModel.UiState>(
            BackupRestoreViewModel.UiState.Progress(current = 1, total = 100, name = shortName)
        )

        composeRule.setContent {
            ATrainingTrackerTheme {
                Column(modifier = Modifier.fillMaxWidth()) {
                    StateOverlaySection(uiState = uiState, onClearState = {})
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag(BELOW_OVERLAY_ANCHOR_TAG)
                    )
                }
            }
        }

        composeRule.waitForIdle()
        val baselineCardHeight = composeRule
            .onNodeWithTag(IMPORT_PROGRESS_CARD_TAG)
            .assertIsDisplayed()
            .fetchSemanticsNode()
            .boundsInRoot
            .height
        val baselineAnchorTop = composeRule
            .onNodeWithTag(BELOW_OVERLAY_ANCHOR_TAG)
            .fetchSemanticsNode()
            .boundsInRoot
            .top
        assertTrue("Progress card height must be positive", baselineCardHeight > 0f)

        val cases = listOf(
            Triple("short", shortName, false),
            Triple("long_200", long200Name, true),
            Triple("newline", newlineName, false),
            Triple("long_newline", longNewlineName, true),
            Triple("blank_newlines", blankNewlinesName, false)
        )

        cases.forEachIndexed { index, (caseLabel, workoutName, expectEllipsis) ->
            composeRule.runOnIdle {
                uiState = BackupRestoreViewModel.UiState.Progress(
                    current = (index + 1) * 15,
                    total = 100,
                    name = workoutName
                )
            }
            composeRule.waitForIdle()

            val cardHeight = composeRule
                .onNodeWithTag(IMPORT_PROGRESS_CARD_TAG)
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
                .height
            val anchorTop = composeRule
                .onNodeWithTag(BELOW_OVERLAY_ANCHOR_TAG)
                .fetchSemanticsNode()
                .boundsInRoot
                .top

            assertEquals(
                "StateProgressCard height must remain strictly constant for case '$caseLabel'",
                baselineCardHeight,
                cardHeight,
                0.01f
            )
            assertEquals(
                "Below-overlay UI top Y must never shift vertically for case '$caseLabel'",
                baselineAnchorTop,
                anchorTop,
                0.01f
            )

            val layout = readTextLayoutResult(IMPORT_PROGRESS_LABEL_TAG)
            val renderedText = layout.layoutInput.text.text
            assertEquals("Label must stay strictly 1 line for case '$caseLabel'", 1, layout.lineCount)
            assertFalse("Rendered label must not contain CR for case '$caseLabel'", renderedText.contains('\r'))
            assertFalse("Rendered label must not contain LF for case '$caseLabel'", renderedText.contains('\n'))
            if (expectEllipsis) {
                assertTrue(
                    "Long workout name must truncate with ellipsis for case '$caseLabel'",
                    layout.isLineEllipsized(0)
                )
            }
            if (caseLabel == "newline") {
                assertTrue(
                    "Embedded line breaks must collapse to spaces: '$renderedText'",
                    renderedText.contains("Morning Long Run")
                )
            }
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun stateLoadingCard_maintainsExactHeightAcrossShortLongAndNewlineMessages() {
        val long200Message = "Scanning archived backup workout metadata entries ".repeat(4)
        assertEquals(200, long200Message.length)
        val newlineMessage = "Scanning archive\nWorkout 1\r\nWorkout 2"

        var uiState by mutableStateOf<BackupRestoreViewModel.UiState>(
            BackupRestoreViewModel.UiState.Loading(null)
        )

        composeRule.setContent {
            ATrainingTrackerTheme {
                Column(modifier = Modifier.fillMaxWidth()) {
                    StateOverlaySection(uiState = uiState, onClearState = {})
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag(BELOW_OVERLAY_ANCHOR_TAG)
                    )
                }
            }
        }

        composeRule.waitForIdle()
        val baselineCardHeight = composeRule
            .onNodeWithTag(IMPORT_LOADING_CARD_TAG)
            .assertIsDisplayed()
            .fetchSemanticsNode()
            .boundsInRoot
            .height
        val baselineAnchorTop = composeRule
            .onNodeWithTag(BELOW_OVERLAY_ANCHOR_TAG)
            .fetchSemanticsNode()
            .boundsInRoot
            .top
        assertTrue("Loading card height must be positive", baselineCardHeight > 0f)

        val cases = listOf(
            Triple("default_null", null, false),
            Triple("short", "Syncing…", false),
            Triple("long_200", long200Message, true),
            Triple("newline", newlineMessage, false)
        )

        for ((caseLabel, message, expectEllipsis) in cases) {
            composeRule.runOnIdle {
                uiState = BackupRestoreViewModel.UiState.Loading(message)
            }
            composeRule.waitForIdle()

            val cardHeight = composeRule
                .onNodeWithTag(IMPORT_LOADING_CARD_TAG)
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
                .height
            val anchorTop = composeRule
                .onNodeWithTag(BELOW_OVERLAY_ANCHOR_TAG)
                .fetchSemanticsNode()
                .boundsInRoot
                .top

            assertEquals(
                "StateLoadingCard height must remain strictly constant for case '$caseLabel'",
                baselineCardHeight,
                cardHeight,
                0.01f
            )
            assertEquals(
                "Below-overlay UI top Y must never shift vertically for Loading case '$caseLabel'",
                baselineAnchorTop,
                anchorTop,
                0.01f
            )

            val layout = readTextLayoutResult(IMPORT_LOADING_LABEL_TAG)
            val renderedText = layout.layoutInput.text.text
            assertEquals("Loading label must stay strictly 1 line for case '$caseLabel'", 1, layout.lineCount)
            assertFalse("Rendered loading text must not contain CR", renderedText.contains('\r'))
            assertFalse("Rendered loading text must not contain LF", renderedText.contains('\n'))
            if (expectEllipsis) {
                assertTrue(
                    "Long loading message must truncate with ellipsis for case '$caseLabel'",
                    layout.isLineEllipsized(0)
                )
            }
            if (caseLabel == "newline") {
                assertEquals("Scanning archive Workout 1 Workout 2", renderedText)
            }
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun stateProgressAndLoadingCards_captureRule85ScreenshotsDeLightAndEnDark() {
        fun createLocalizedContext(language: String): Context {
            val config = Configuration(context.resources.configuration)
            config.setLocale(Locale.forLanguageTag(language))
            return context.createConfigurationContext(config)
        }

        var lang by mutableStateOf("de")
        var dark by mutableStateOf(false)
        var progressName by mutableStateOf(
            "Morgenlauf\nAlpenpass-Intervalltraining am Sonntagmorgen mit 1500 Höhenmetern\r\nTeil 2"
        )
        var loadingMsg by mutableStateOf("")

        composeRule.setContent {
            val localizedContext = createLocalizedContext(lang)
            val effectiveLoading = loadingMsg.ifEmpty {
                localizedContext.getString(R.string.migration_status_initializing_google_drive_recovery)
            }
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedContext.resources.configuration
            ) {
                ATrainingTrackerTheme(darkTheme = dark) {
                    Surface(
                        modifier = Modifier
                            .size(width = 411.dp, height = 720.dp)
                            .testTag(CAPTURE_ROOT_TAG)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            StateOverlaySection(
                                uiState = BackupRestoreViewModel.UiState.Progress(
                                    current = 42,
                                    total = 128,
                                    name = progressName
                                ),
                                onClearState = {}
                            )
                            StateOverlaySection(
                                uiState = BackupRestoreViewModel.UiState.Loading(effectiveLoading),
                                onClearState = {}
                            )
                            ImportTabContent(
                                isBusy = true,
                                isDropboxConnected = true,
                                onLocalImportClick = {},
                                onFolderImportClick = {},
                                onDropboxScanClick = {},
                                onStravaArchiveClick = {}
                            )
                        }
                    }
                }
            }
        }

        val variants = listOf(
            Triple(
                "de",
                false,
                "Morgenlauf\nAlpenpass-Intervalltraining am Sonntagmorgen mit 1500 Höhenmetern\r\nTeil 2"
            ) to "att10638_progress_card_de_light.png",
            Triple(
                "en",
                true,
                "Morning\nLong Endurance Alpine Gran Fondo Training Ride with Steep Climbs\r\nPart 2"
            ) to "att10638_progress_card_en_dark.png"
        )

        for ((spec, fileName) in variants) {
            composeRule.runOnIdle {
                lang = spec.first
                dark = spec.second
                progressName = spec.third
                loadingMsg = ""
            }
            composeRule.waitForIdle()
            val bmp = composeRule.onNodeWithTag(CAPTURE_ROOT_TAG).captureToImage().asAndroidBitmap()
            val saved = GoldenScreenshotOutput.saveBitmapPng(
                bitmap = bmp,
                trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10638/screenshots/$fileName"
            )
            assertTrue(
                "Screenshot must exist and be non-empty: ${saved.absolutePath}",
                saved.exists() && saved.length() > 0L
            )
        }
    }

    companion object {
        private const val BELOW_OVERLAY_ANCHOR_TAG = "below_overlay_anchor"
        private const val CAPTURE_ROOT_TAG = "att10638_capture_root"
    }
}
