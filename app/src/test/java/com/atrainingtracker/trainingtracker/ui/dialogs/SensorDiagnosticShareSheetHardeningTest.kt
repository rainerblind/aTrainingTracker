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

package com.atrainingtracker.trainingtracker.ui.dialogs

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

/**
 * Behavioral unit and Compose UI tests for [SensorDiagnosticShareSheet] error handling,
 * `finally` packaging reset, `CancellationException` propagation, and localized errors
 * (`REQ-STB-056.4`, `TST-STB-056.4`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SensorDiagnosticShareSheetHardeningTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Tst("TST-STB-056.4")
    @Test
    fun executeDiagnosticBundleShare_handlesSuccessShareFailureCreateFailureAndCancellation_tstStb056_4() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dummyZip = File(context.cacheDir, "diag_test.zip")

        // 1. Success -> dismisses sheet and resets packaging
        var packagingFinished = 0
        var dismissed = 0
        val errors = mutableListOf<String>()
        executeDiagnosticBundleShare(
            createBundle = { Result.success(dummyZip) },
            shareBundle = { true },
            formatCreateError = { formatDiagnosticBundleCreateError(context, it) },
            shareFailedMessage = { context.getString(R.string.diagnostic_bundle_share_failed) },
            onPackagingFinished = { packagingFinished++ },
            onDismiss = { dismissed++ },
            onShowError = { errors.add(it) }
        )
        assertEquals(1, packagingFinished)
        assertEquals(1, dismissed)
        assertTrue(errors.isEmpty())

        // 2. Share chooser / FileProvider failure -> localized share error, NO dismiss, packaging reset
        packagingFinished = 0
        dismissed = 0
        errors.clear()
        executeDiagnosticBundleShare(
            createBundle = { Result.success(dummyZip) },
            shareBundle = { false },
            formatCreateError = { formatDiagnosticBundleCreateError(context, it) },
            shareFailedMessage = { context.getString(R.string.diagnostic_bundle_share_failed) },
            onPackagingFinished = { packagingFinished++ },
            onDismiss = { dismissed++ },
            onShowError = { errors.add(it) }
        )
        assertEquals(1, packagingFinished)
        assertEquals(0, dismissed)
        assertEquals(listOf(context.getString(R.string.diagnostic_bundle_share_failed)), errors)

        // 3. Packaging failure with message vs blank message -> localized formatted vs generic string
        packagingFinished = 0
        errors.clear()
        executeDiagnosticBundleShare(
            createBundle = { Result.failure(IOException("storage full")) },
            shareBundle = { true },
            formatCreateError = { formatDiagnosticBundleCreateError(context, it) },
            shareFailedMessage = { context.getString(R.string.diagnostic_bundle_share_failed) },
            onPackagingFinished = { packagingFinished++ },
            onDismiss = { dismissed++ },
            onShowError = { errors.add(it) }
        )
        assertEquals(1, packagingFinished)
        assertEquals(
            listOf(context.getString(R.string.diagnostic_bundle_create_failed, "storage full")),
            errors
        )

        packagingFinished = 0
        errors.clear()
        executeDiagnosticBundleShare(
            createBundle = { throw IllegalStateException("") },
            shareBundle = { true },
            formatCreateError = { formatDiagnosticBundleCreateError(context, it) },
            shareFailedMessage = { context.getString(R.string.diagnostic_bundle_share_failed) },
            onPackagingFinished = { packagingFinished++ },
            onDismiss = { dismissed++ },
            onShowError = { errors.add(it) }
        )
        assertEquals(1, packagingFinished)
        assertEquals(listOf(context.getString(R.string.diagnostic_bundle_create_failed_generic)), errors)

        // 4. CancellationException -> re-thrown AND onPackagingFinished still runs in finally
        packagingFinished = 0
        var cancelled = false
        try {
            executeDiagnosticBundleShare(
                createBundle = { throw CancellationException("sheet closed") },
                shareBundle = { true },
                formatCreateError = { formatDiagnosticBundleCreateError(context, it) },
                shareFailedMessage = { context.getString(R.string.diagnostic_bundle_share_failed) },
                onPackagingFinished = { packagingFinished++ },
                onDismiss = { dismissed++ },
                onShowError = { errors.add(it) }
            )
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue("CancellationException must propagate", cancelled)
        assertEquals("finally must still reset isPackaging on cancellation", 1, packagingFinished)
    }

    @Tst("TST-STB-056.4")
    @Test
    fun shareDiagnosticBundle_catchesFileProviderAndStartActivityExceptions_tstStb056_4() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val unconfiguredFile = File("/nonexistent_unmapped_root/diag.zip")
        assertFalse(
            "Unmapped FileProvider path must return false instead of throwing",
            shareDiagnosticBundle(context, unconfiguredFile, "2026-12-25_100000", "notes")
        )
    }

    @Tst("TST-STB-056.4")
    @Test
    fun sensorDiagnosticShareSheetContent_togglesPackagingAndDispatchesShareClick_tstStb056_4() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var shareClicks = 0
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                SensorDiagnosticShareSheetContent(
                    fileBaseName = "2026-12-25_100000",
                    includeGps = true,
                    onIncludeGpsChange = {},
                    notes = "dropout",
                    onNotesChange = {},
                    isPackaging = false,
                    onShareClick = { shareClicks++ }
                )
            }
        }
        composeTestRule.onNodeWithTag("diagnostic_share_button").assertIsDisplayed().performClick()
        assertEquals(1, shareClicks)
        composeTestRule.onNodeWithText(context.getString(R.string.diagnostic_share_button)).assertIsDisplayed()
    }
}
