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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.cloud.googledrive.GoogleDriveAuthManager
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Field

/**
 * Behavioral Compose WindowInsets tests verifying that all 5 tabs of [ImportBackupTabsScreen]
 * (Export, Import, Auto-Import, Backup, Restore) apply bottom Android navigation bar insets
 * cleanly without obscuring bottom content or double-applying insets (`ATT-9745`, Rule 41).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h480dp-xxhdpi")
class ImportBackupTabsNavBarInsetsComposeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var context: Context

    private fun setTrainingAppStaticField(fieldName: String, value: Any?) {
        val field: Field = TrainingApplication::class.java.getDeclaredField(fieldName)
        field.isAccessible = true
        field.set(null, value)
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
        setTrainingAppStaticField("cAppContext", context)
        setTrainingAppStaticField("cSharedPreferences", PreferenceManager.getDefaultSharedPreferences(context))
    }

    @After
    fun tearDown() {
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
        setTrainingAppStaticField("cSharedPreferences", null)
        setTrainingAppStaticField("cAppContext", null)
    }

    @Test
    fun testExportTab_clearsNavigationBarWithoutDoubleInsets() {
        verifyTabNavBarInsetClearance(
            initialTab = ImportBackupTabIndex.EXPORT,
            bottomAnchorText = context.getString(R.string.file_format_raw_sensor)
        )
    }

    @Test
    fun testImportTab_clearsNavigationBarWithoutDoubleInsets() {
        verifyTabNavBarInsetClearance(
            initialTab = ImportBackupTabIndex.IMPORT,
            bottomAnchorText = context.getString(R.string.import_gpx_dropbox_button)
        )
    }

    @Test
    fun testAutoImportTab_clearsNavigationBarWithoutDoubleInsets() {
        verifyTabNavBarInsetClearance(
            initialTab = ImportBackupTabIndex.AUTO_IMPORT,
            bottomAnchorText = context.getString(R.string.auto_import_sync_now)
        )
    }

    @Test
    fun testBackupTab_clearsNavigationBarWithoutDoubleInsets() {
        val vm = BackupRestoreViewModel(app)
        vm.updateAutomatedBackupsEnabled(true)
        verifyTabNavBarInsetClearance(
            initialTab = ImportBackupTabIndex.BACKUP,
            bottomAnchorText = context.getString(R.string.backup_interval),
            viewModel = vm
        )
    }

    @Test
    fun testRestoreTab_clearsNavigationBarWithoutDoubleInsets() {
        verifyTabNavBarInsetClearance(
            initialTab = ImportBackupTabIndex.RESTORE,
            bottomAnchorText = context.getString(
                if (GoogleDriveAuthManager.isSupported) R.string.restore_from_google_drive else R.string.restore_from_dropbox
            )
        )
    }

    private fun verifyTabNavBarInsetClearance(
        initialTab: Int,
        bottomAnchorText: String,
        viewModel: BackupRestoreViewModel = BackupRestoreViewModel(app)
    ) {
        lateinit var rootView: android.view.View
        composeTestRule.setContent {
            rootView = LocalView.current
            ATrainingTrackerTheme(darkTheme = false) {
                ImportBackupTabsScreen(
                    viewModel = viewModel,
                    initialTab = initialTab
                )
            }
        }
        composeTestRule.waitForIdle()

        val verticalScrollMatcher = hasScrollAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        val baselineScrollNode = composeTestRule.onAllNodes(verticalScrollMatcher).onLast().fetchSemanticsNode()
        val baselineRange = baselineScrollNode.config[SemanticsProperties.VerticalScrollAxisRange]
        val baselineMaxScrollPx = baselineRange.maxValue()

        // Dispatch synthetic 3-button Android navigation bar inset: 144px = 48.dp at xxhdpi (density 3.0)
        val navBarPx = 144
        val navBarDp = 48.dp
        composeTestRule.runOnUiThread {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, navBarPx))
                .build()
            ViewCompat.dispatchApplyWindowInsets(rootView, insets)
        }
        composeTestRule.waitForIdle()

        val insetScrollNode = composeTestRule.onAllNodes(verticalScrollMatcher).onLast().fetchSemanticsNode()
        val insetRange = insetScrollNode.config[SemanticsProperties.VerticalScrollAxisRange]
        val insetMaxScrollPx = insetRange.maxValue()
        val maxScrollDeltaPx = insetMaxScrollPx - baselineMaxScrollPx

        // Verify strictly 1x navigation bar height added to scrollable range (144px, never 0px or 288px)
        assertEquals(
            "Tab $initialTab must increase vertical scroll range by exactly 1x navBarPx ($navBarPx px)",
            navBarPx.toFloat(),
            maxScrollDeltaPx,
            4f
        )

        // Scroll all the way to the bottom of the tab
        composeTestRule.runOnUiThread {
            insetScrollNode.config[SemanticsActions.ScrollBy].action?.invoke(0f, insetMaxScrollPx)
        }
        composeTestRule.waitForIdle()

        val rootHeightDp = 480.dp
        val navBarTopDp = rootHeightDp - navBarDp
        val anchorBottomDp = composeTestRule.onNodeWithText(bottomAnchorText)
            .getUnclippedBoundsInRoot().bottom

        assertTrue(
            "Tab $initialTab bottom anchor '$bottomAnchorText' ($anchorBottomDp) must clear nav bar top ($navBarTopDp) with >=16dp breathing room",
            anchorBottomDp <= navBarTopDp - 16.dp
        )
    }
}
