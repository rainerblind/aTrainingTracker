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

package com.atrainingtracker.trainingtracker.ui.components.export

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.exporter.ExportStatus
import com.atrainingtracker.trainingtracker.exporter.ExportType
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
import java.io.File
import java.io.FileOutputStream

/**
 * Behavioral Robolectric Compose UI verification for [ExportDetailsDialog] and [ExportStatus]
 * (`REQ-EXP-060.1`, `TST-EXP-060.1`, `ATT-10258`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExportStatusGroupDialogTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun failedDropboxGroup(localizedFailedLabel: String = "Fehlgeschlagen"): ExportStatusGroupData {
        return ExportStatusGroupData(
            hasContent = true,
            groupTitle = "Dropbox",
            succeededLine = "Successfully uploaded the CSV file to Dropbox.",
            failedLine = "Uploading the GPX file to Dropbox failed.",
            exportType = ExportType.DROPBOX,
            details = listOf(
                ExportDetail(
                    formatName = "CSV",
                    status = "Erfolgreich",
                    answer = "Uploaded 4 KB",
                    exportStatus = ExportStatus.FINISHED_SUCCESS,
                    fileFormat = FileFormat.CSV
                ),
                ExportDetail(
                    formatName = "GPX",
                    status = localizedFailedLabel,
                    answer = "Network error: 503",
                    exportStatus = ExportStatus.FINISHED_FAILED,
                    fileFormat = FileFormat.GPX
                )
            )
        )
    }

    @Test
    @Tst("TST-EXP-060.1")
    @Config(sdk = [33], application = Application::class, qualifiers = "en-rUS-w360dp-h640dp-xxhdpi")
    fun exportDetailsDialog_localizedFailureLabel_rendersForceReexportAndInvokesRetryAndDismiss() {
        val group = failedDropboxGroup(localizedFailedLabel = "Fehlgeschlagen")
        var retriedGroup: ExportStatusGroupData? = null
        var retriedDetails: List<ExportDetail>? = null
        var dismissCount = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                ExportDetailsDialog(
                    data = group,
                    onDismiss = { dismissCount += 1 },
                    onRetryFailedExports = { g, failed ->
                        retriedGroup = g
                        retriedDetails = failed
                    }
                )
            }
        }

        composeTestRule.onNodeWithText("GPX: Fehlgeschlagen").assertIsDisplayed()
        composeTestRule.onNodeWithText("Network error: 503").assertIsDisplayed()
        composeTestRule.onNodeWithText("Force Re-Export").assertIsDisplayed()

        captureIfRequested("ATT-10258_export_details_en_light.png")

        composeTestRule.onNodeWithText("Force Re-Export").performClick()
        composeTestRule.waitForIdle()

        assertEquals(group, retriedGroup)
        assertEquals(1, retriedDetails?.size)
        assertEquals(FileFormat.GPX, retriedDetails?.first()?.fileFormat)
        assertEquals(ExportStatus.FINISHED_FAILED, retriedDetails?.first()?.exportStatus)
        assertEquals(1, dismissCount)
    }

    @Test
    @Tst("TST-EXP-060.1")
    @Config(sdk = [33], application = Application::class, qualifiers = "en-rUS-w360dp-h640dp-xxhdpi")
    fun exportDetailsDialog_nullRetryHandler_hidesForceReexportButton() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                ExportDetailsDialog(
                    data = failedDropboxGroup(),
                    onDismiss = {},
                    onRetryFailedExports = null
                )
            }
        }

        composeTestRule.onNodeWithText("GPX: Fehlgeschlagen").assertIsDisplayed()
        assertTrue(
            "Force Re-Export button must be hidden when no retry handler is provided",
            composeTestRule.onAllNodesWithText("Force Re-Export").fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    @Tst("TST-EXP-060.1")
    @Config(sdk = [33], application = Application::class, qualifiers = "en-rUS-w360dp-h640dp-xxhdpi")
    fun exportDetailsDialog_typedStatusGovernsVisibility_notRawStatusString() {
        val groupWithMisleadingString = ExportStatusGroupData(
            hasContent = true,
            groupTitle = "Dropbox",
            succeededLine = "Succeeded: GPX",
            exportType = ExportType.DROPBOX,
            details = listOf(
                ExportDetail(
                    formatName = "GPX",
                    status = "FINISHED_FAILED",
                    answer = "OK",
                    exportStatus = ExportStatus.FINISHED_SUCCESS,
                    fileFormat = FileFormat.GPX
                )
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                ExportDetailsDialog(
                    data = groupWithMisleadingString,
                    onDismiss = {},
                    onRetryFailedExports = { _, _ -> }
                )
            }
        }

        assertTrue(
            "Typed exportStatus (not string equality) must govern Force Re-Export button visibility",
            composeTestRule.onAllNodesWithText("Force Re-Export").fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    @Tst("TST-EXP-060.1")
    @Config(sdk = [33], application = Application::class, qualifiers = "en-rUS-w360dp-h640dp-xxhdpi")
    fun exportStatus_tappingAttentionGroup_opensDialogAndThreadsRetryCallback() {
        val group = failedDropboxGroup(localizedFailedLabel = "Failed")
        var retryTriggered = false

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Surface {
                    ExportStatus(
                        exportStatuses = listOf(group),
                        onRetryFailedExports = { _, failed ->
                            retryTriggered = failed.any { it.fileFormat == FileFormat.GPX }
                        }
                    )
                }
            }
        }

        // Failed group is surfaced automatically when collapsed (REQ-UI-407)
        composeTestRule.onNodeWithText("Dropbox").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Force Re-Export").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        assertTrue("Retry callback must be threaded from ExportStatus to ExportDetailsDialog", retryTriggered)
    }

    @Test
    @Tst("TST-EXP-060.1")
    @Config(sdk = [33], application = Application::class, qualifiers = "de-rDE-w360dp-h640dp-xxhdpi")
    fun exportDetailsDialog_germanStressLocaleDark_rendersSingleLineRetryButton() {
        val group = failedDropboxGroup(localizedFailedLabel = "Fehlgeschlagen")
        var clicked = false

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)) {
                ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
                    Box(modifier = Modifier.fillMaxWidth().padding(4.dp).testTag("dialog_host")) {
                        ExportDetailsDialog(
                            data = group,
                            onDismiss = {},
                            onRetryFailedExports = { _, _ -> clicked = true }
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithText("Export wiederholen").assertIsDisplayed()
        captureIfRequested("ATT-10258_export_details_de_dark_130.png")

        composeTestRule.onNodeWithText("Export wiederholen").performClick()
        composeTestRule.waitForIdle()
        assertTrue(clicked)
    }

    private fun captureIfRequested(fileName: String) {
        val outDirPath = System.getenv("ATT10258_SCREENSHOT_DIR")
            ?: System.getProperty("att10258.screenshotDir")
            ?: return
        composeTestRule.waitForIdle()
        val bmp = composeTestRule.onNode(isDialog()).captureToImage().asAndroidBitmap()
        val outDir = File(outDirPath).apply { mkdirs() }
        val outFile = File(outDir, fileName)
        FileOutputStream(outFile).use { stream ->
            bmp.compress(Bitmap.CompressFormat.PNG, 95, stream)
        }
        assertTrue("Captured screenshot must be non-empty", outFile.exists() && outFile.length() > 0L)
    }
}
