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

package com.atrainingtracker.trainingtracker.ui.components.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.components.DeleteConfirmationDialog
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
import com.atrainingtracker.trainingtracker.testing.Tst

/**
 * Behavioral Compose UI, pixel-chromaticity, borderless-fill, and Rule 8.5 Light/Dark/AMOLED
 * screenshot tests for canonical red destructive confirmation [TextButton]s
 * (`REQ-UI-2807`, `TST-UI-2807`, `ATT-9799`, `ATT-9809`).
 */
// Linked test specs: TST-UI-2807
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w420dp-h840dp-xhdpi")
class DestructiveDialogActionUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun isRedDestructivePixel(pixel: Int): Boolean {
        val alpha = AndroidColor.alpha(pixel)
        val r = AndroidColor.red(pixel)
        val g = AndroidColor.green(pixel)
        val b = AndroidColor.blue(pixel)
        return alpha >= 200 && r >= 140 && (r - g) >= 40 && (r - b) >= 40
    }

    private fun countRedDestructivePixels(bitmap: Bitmap): Int {
        var count = 0
        for (y in 0 until bitmap.height) {
            for (x in 0 until bitmap.width) {
                if (isRedDestructivePixel(bitmap.getPixel(x, y))) {
                    count++
                }
            }
        }
        return count
    }

    private fun countRedBorderPixels(bitmap: Bitmap): Int {
        var count = 0
        val w = bitmap.width
        val h = bitmap.height
        if (w == 0 || h == 0) return 0
        for (x in 0 until w) {
            if (isRedDestructivePixel(bitmap.getPixel(x, 0))) count++
            if (isRedDestructivePixel(bitmap.getPixel(x, h - 1))) count++
        }
        for (y in 1 until h - 1) {
            if (isRedDestructivePixel(bitmap.getPixel(0, y))) count++
            if (isRedDestructivePixel(bitmap.getPixel(w - 1, y))) count++
        }
        return count
    }

    private fun assertBorderlessRedTextButton(bitmap: Bitmap, label: String) {
        val totalPixels = (bitmap.width * bitmap.height).coerceAtLeast(1)
        val redPixels = countRedDestructivePixels(bitmap)
        val redRatio = redPixels.toDouble() / totalPixels.toDouble()
        val borderRedPixels = countRedBorderPixels(bitmap)
        assertTrue(
            "$label must render crisp red destructive text pixels, found $redPixels (total=$totalPixels)",
            redPixels >= 80
        )
        assertTrue(
            "$label must be a borderless red TextButton without a solid red fill, found redRatio=$redRatio ($redPixels/$totalPixels)",
            redRatio < 0.25
        )
        assertEquals(
            "$label perimeter must have zero red fill/border pixels, found $borderRedPixels",
            0,
            borderRedPixels
        )
    }

    private fun saveScreenshot(bitmap: Bitmap, fileName: String): File {
        val repoRoot = if (File("..", "app/build.gradle").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "app/build/outputs/att9809_screenshots/$fileName")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        assertTrue("Screenshot must exist: ${outFile.absolutePath}", outFile.exists())
        assertTrue("Screenshot must be non-empty: ${outFile.absolutePath}", outFile.length() > 1024L)
        return outFile
    }

    @Test
    @Tst("TST-UI-2807")
    fun destructiveConfirmButton_rendersRedErrorPixelsInLightDarkAndAmoled_TST_UI_2807_1() {
        var clickedCount = 0
        composeTestRule.setContent {
            Column(
                modifier = Modifier
                    .width(360.dp)
                    .background(Color(0xFF777777))
                    .padding(8.dp)
                    .testTag("destructive_themes_grid"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ThemeActionPreview(
                    label = "Light Theme",
                    darkTheme = false,
                    amoled = false,
                    buttonTag = "btn_light",
                    onConfirm = { clickedCount++ }
                )
                ThemeActionPreview(
                    label = "Dark Theme",
                    darkTheme = true,
                    amoled = false,
                    buttonTag = "btn_dark",
                    onConfirm = { clickedCount++ }
                )
                ThemeActionPreview(
                    label = "AMOLED Theme",
                    darkTheme = true,
                    amoled = true,
                    buttonTag = "btn_amoled",
                    onConfirm = { clickedCount++ }
                )
            }
        }

        listOf("btn_light", "btn_dark", "btn_amoled").forEach { tag ->
            val btnBmp = composeTestRule.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
            assertBorderlessRedTextButton(btnBmp, "DestructiveConfirmButton ($tag)")
            composeTestRule.onNodeWithTag(tag).performClick()
        }
        assertEquals(3, clickedCount)

        val gridBmp = composeTestRule.onNodeWithTag("destructive_themes_grid").captureToImage().asAndroidBitmap()
        saveScreenshot(gridBmp, "ATT-9809_destructive_actions_light_dark_amoled_en.png")
    }

    @Test
    @Tst("TST-UI-2807")
    @Config(sdk = [34], qualifiers = "de-w420dp-h840dp-xhdpi")
    fun destructiveConfirmButton_rendersGermanStressLocaleSingleLineWithoutWrap_TST_UI_2807_1() {
        composeTestRule.setContent {
            Column(
                modifier = Modifier
                    .width(360.dp)
                    .background(Color(0xFF777777))
                    .padding(8.dp)
                    .testTag("destructive_themes_grid_de"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ThemeActionPreview(
                    label = "Hell (DE)",
                    darkTheme = false,
                    amoled = false,
                    buttonTag = "btn_light_de",
                    onConfirm = {}
                )
                ThemeActionPreview(
                    label = "Dunkel (DE)",
                    darkTheme = true,
                    amoled = false,
                    buttonTag = "btn_dark_de",
                    onConfirm = {}
                )
                ThemeActionPreview(
                    label = "AMOLED (DE)",
                    darkTheme = true,
                    amoled = true,
                    buttonTag = "btn_amoled_de",
                    onConfirm = {}
                )
            }
        }

        listOf("btn_light_de", "btn_dark_de", "btn_amoled_de").forEach { tag ->
            val btnBmp = composeTestRule.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
            assertBorderlessRedTextButton(btnBmp, "German DestructiveConfirmButton ($tag)")
        }

        val gridBmp = composeTestRule.onNodeWithTag("destructive_themes_grid_de").captureToImage().asAndroidBitmap()
        saveScreenshot(gridBmp, "ATT-9809_destructive_actions_light_dark_amoled_de.png")
    }

    @Test
    @Tst("TST-UI-2807")
    fun deleteConfirmationDialog_deleteOldWorkoutsStep2_rendersRedButtonAndCallbacks_TST_UI_2807_2() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val deleteLabel = context.getString(R.string.delete)
        val cancelLabel = context.getString(R.string.Cancel)

        var confirmed = false
        var dismissed = false

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                DeleteConfirmationDialog(
                    title = stringResource(R.string.deleteOldWorkouts),
                    message = stringResource(R.string.really_delete_old_workouts_format, 365),
                    onConfirm = { confirmed = true },
                    onDismiss = { dismissed = true },
                    confirmButtonModifier = Modifier.testTag("delete_old_workouts_confirm_btn")
                )
            }
        }

        composeTestRule.onNodeWithText(deleteLabel).assertIsDisplayed().assertIsEnabled()
        composeTestRule.onNodeWithText(cancelLabel).assertIsDisplayed()

        val confirmBmp = composeTestRule.onNodeWithTag("delete_old_workouts_confirm_btn")
            .captureToImage()
            .asAndroidBitmap()
        assertBorderlessRedTextButton(confirmBmp, "Light DeleteConfirmationDialog confirm button")

        val dialogBmp = composeTestRule.onNode(isDialog()).captureToImage().asAndroidBitmap()
        saveScreenshot(dialogBmp, "ATT-9809_delete_old_workouts_step2_light_en.png")

        composeTestRule.onNodeWithTag("delete_old_workouts_confirm_btn").performClick()
        assertTrue("Confirm callback must fire", confirmed)
        assertTrue("Dismiss callback must fire after confirm", dismissed)
    }

    @Test
    @Tst("TST-UI-2807")
    @Config(sdk = [34], qualifiers = "de-w420dp-h840dp-xhdpi")
    fun deleteConfirmationDialog_deleteOldWorkoutsStep2_darkAmoledGerman_TST_UI_2807_2() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cancelLabel = context.getString(R.string.Cancel)

        var confirmed = false
        var dismissed = false

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                DeleteConfirmationDialog(
                    title = stringResource(R.string.deleteOldWorkouts),
                    message = stringResource(R.string.really_delete_old_workouts_format, 365),
                    onConfirm = { confirmed = true },
                    onDismiss = { dismissed = true },
                    confirmButtonModifier = Modifier.testTag("delete_old_workouts_confirm_btn_de")
                )
            }
        }

        val confirmBmp = composeTestRule.onNodeWithTag("delete_old_workouts_confirm_btn_de")
            .captureToImage()
            .asAndroidBitmap()
        assertBorderlessRedTextButton(confirmBmp, "AMOLED DE DeleteConfirmationDialog confirm button")

        val dialogBmp = composeTestRule.onNode(isDialog()).captureToImage().asAndroidBitmap()
        saveScreenshot(dialogBmp, "ATT-9809_delete_old_workouts_step2_amoled_de.png")

        composeTestRule.onNodeWithText(cancelLabel).performClick()
        assertFalse("Cancel must not trigger onConfirm", confirmed)
        assertTrue("Cancel must trigger onDismiss", dismissed)
    }

    @Test
    @Tst("TST-UI-2807")
    fun deleteConfirmationDialog_darkThemeAndDisabledDestructiveButtonState_TST_UI_2807_2() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val deleteLabel = context.getString(R.string.delete)

        var disabledClicked = false
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true) {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    AppDialogActions.DestructiveConfirmButton(
                        onClick = { disabledClicked = true },
                        modifier = Modifier.testTag("disabled_destructive_btn"),
                        text = deleteLabel,
                        enabled = false
                    )
                }
                DeleteConfirmationDialog(
                    title = stringResource(R.string.delete_workout),
                    message = stringResource(R.string.really_delete_format, "Morning Ride"),
                    onConfirm = {},
                    onDismiss = {},
                    confirmButtonModifier = Modifier.testTag("workout_delete_confirm_btn_dark")
                )
            }
        }

        composeTestRule.onNodeWithTag("disabled_destructive_btn").assertIsNotEnabled()
        assertFalse("Disabled destructive button must not fire callback", disabledClicked)

        val disabledBmp = composeTestRule.onNodeWithTag("disabled_destructive_btn")
            .captureToImage()
            .asAndroidBitmap()
        assertEquals(
            "Disabled DestructiveConfirmButton must render muted disabled text without active error red pixels",
            0,
            countRedDestructivePixels(disabledBmp)
        )

        val confirmBmp = composeTestRule.onNodeWithTag("workout_delete_confirm_btn_dark")
            .captureToImage()
            .asAndroidBitmap()
        assertBorderlessRedTextButton(confirmBmp, "Dark DeleteConfirmationDialog confirm button")

        val dialogBmp = composeTestRule.onNode(isDialog()).captureToImage().asAndroidBitmap()
        saveScreenshot(dialogBmp, "ATT-9809_workout_delete_dialog_dark_en.png")
    }

    @Composable
    private fun ThemeActionPreview(
        label: String,
        darkTheme: Boolean,
        amoled: Boolean,
        buttonTag: String,
        onConfirm: () -> Unit
    ) {
        ATrainingTrackerTheme(darkTheme = darkTheme, amoled = amoled) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        TextButton(onClick = {}) {
                            Text(text = stringResource(R.string.Cancel))
                        }
                        AppDialogActions.DestructiveConfirmButton(
                            onClick = onConfirm,
                            modifier = Modifier.testTag(buttonTag),
                            text = stringResource(R.string.delete)
                        )
                    }
                }
            }
        }
    }
}
