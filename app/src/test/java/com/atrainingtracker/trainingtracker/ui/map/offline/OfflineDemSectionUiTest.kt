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

package com.atrainingtracker.trainingtracker.ui.map.offline

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Direct behavioral Robolectric Jetpack Compose verification suite for [OfflineDemHillshadingControls]
 * in `OfflineDemSection.kt` (`REQ-MAP-089.3`, `TST-MAP-089.3`, `ATT-10949`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class OfflineDemSectionUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    @Tst("TST-MAP-089.3")
    fun hillshadingToggle_subtitlesReflectDemAvailabilityAndSwitchDispatchesCallback() {
        var enabled by mutableStateOf(false)
        var hasDem by mutableStateOf(false)
        val toggledValues = mutableListOf<Boolean>()

        composeRule.setContent {
            ATrainingTrackerTheme {
                OfflineDemHillshadingControls(
                    hillshadingEnabled = enabled,
                    hasDemTiles = hasDem,
                    hasInstalledMaps = true,
                    missingDemTileCount = 0,
                    demDownloadState = OfflineDemDownloadState(),
                    onToggleHillshading = { next ->
                        toggledValues.add(next)
                        enabled = next
                    },
                    onRetryDemDownload = {},
                    onCancelDemDownload = {}
                )
            }
        }

        // 1. No DEM tiles installed -> no_dem subtitle, no progress/retry rows
        composeRule.onNodeWithTag("offline_dem_hillshading_row").assertIsDisplayed()
        composeRule.onNodeWithTag("offline_dem_hillshading_switch").assertIsOff()
        composeRule.onNodeWithTag("offline_dem_hillshading_subtitle")
            .assertTextEquals(context.getString(R.string.offline_map_hillshading_summary_no_dem))
        composeRule.onNodeWithTag("offline_dem_download_progress_container").assertDoesNotExist()
        composeRule.onNodeWithTag("offline_dem_retry_container").assertDoesNotExist()

        // 2. Toggle switch ON -> callback receives true
        composeRule.onNodeWithTag("offline_dem_hillshading_switch").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(true), toggledValues)
        composeRule.onNodeWithTag("offline_dem_hillshading_switch").assertIsOn()

        // 3. DEM tiles present + enabled -> active subtitle
        hasDem = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("offline_dem_hillshading_subtitle")
            .assertTextEquals(context.getString(R.string.offline_map_hillshading_summary_active))

        // 4. Toggle switch OFF with DEM tiles present -> disabled subtitle
        composeRule.onNodeWithTag("offline_dem_hillshading_switch").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(true, false), toggledValues)
        composeRule.onNodeWithTag("offline_dem_hillshading_switch").assertIsOff()
        composeRule.onNodeWithTag("offline_dem_hillshading_subtitle")
            .assertTextEquals(context.getString(R.string.offline_map_hillshading_summary_disabled))
    }

    @Test
    @Tst("TST-MAP-089.3")
    fun activeDemDownload_rendersQueuedAndDeterminateRunningProgressAndDispatchesCancel() {
        var downloadState by mutableStateOf(
            OfflineDemDownloadState(
                status = OfflineDemDownloadStatus.ENQUEUED,
                completedTiles = 0,
                totalTiles = 0
            )
        )
        var cancelClicks = 0

        composeRule.setContent {
            ATrainingTrackerTheme {
                OfflineDemHillshadingControls(
                    hillshadingEnabled = true,
                    hasDemTiles = false,
                    hasInstalledMaps = true,
                    missingDemTileCount = 8,
                    demDownloadState = downloadState,
                    onToggleHillshading = {},
                    onRetryDemDownload = {},
                    onCancelDemDownload = { cancelClicks++ }
                )
            }
        }

        // ENQUEUED -> downloading subtitle, queued label, progress bar, cancel button
        composeRule.onNodeWithTag("offline_dem_hillshading_subtitle")
            .assertTextEquals(context.getString(R.string.offline_dem_notification_downloading_title))
        composeRule.onNodeWithTag("offline_dem_download_progress_container").assertIsDisplayed()
        composeRule.onNodeWithTag("offline_dem_download_status")
            .assertTextEquals(context.getString(R.string.offline_maps_status_queued))
        composeRule.onNodeWithTag("offline_dem_download_progress_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("offline_dem_retry_container").assertDoesNotExist()

        // RUNNING with determinate count -> clamps completedTiles to totalTiles and formats status
        downloadState = OfflineDemDownloadState(
            status = OfflineDemDownloadStatus.RUNNING,
            completedTiles = 5,
            totalTiles = 12
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("offline_dem_download_status")
            .assertTextEquals(context.getString(R.string.offline_dem_downloading_progress_format, 5, 12))

        composeRule.onNodeWithTag("offline_dem_cancel_download_button").performClick()
        assertEquals(1, cancelClicks)
    }

    @Test
    @Tst("TST-MAP-089.3")
    fun failedAndCancelledDemDownloads_renderAppropriateRetryRowAndRespectGuards() {
        var hasMaps by mutableStateOf(true)
        var missingCount by mutableIntStateOf(4)
        var downloadState by mutableStateOf(
            OfflineDemDownloadState(
                status = OfflineDemDownloadStatus.FAILED,
                errorCode = OfflineDemDownloadWorker.ERR_IO_ERROR
            )
        )
        var retryClicks = 0

        composeRule.setContent {
            ATrainingTrackerTheme {
                OfflineDemHillshadingControls(
                    hillshadingEnabled = true,
                    hasDemTiles = false,
                    hasInstalledMaps = hasMaps,
                    missingDemTileCount = missingCount,
                    demDownloadState = downloadState,
                    onToggleHillshading = {},
                    onRetryDemDownload = { retryClicks++ },
                    onCancelDemDownload = {}
                )
            }
        }

        // Generic FAILED -> offline_dem_status_failed + retry CTA
        composeRule.onNodeWithTag("offline_dem_retry_container").assertIsDisplayed()
        composeRule.onNodeWithTag("offline_dem_download_error")
            .assertTextEquals(context.getString(R.string.offline_dem_status_failed))
        composeRule.onNodeWithTag("offline_dem_retry_button").performClick()
        assertEquals(1, retryClicks)

        // Insufficient space FAILED -> space-specific error string
        downloadState = OfflineDemDownloadState(
            status = OfflineDemDownloadStatus.FAILED,
            errorCode = OfflineDemDownloadWorker.ERR_INSUFFICIENT_SPACE
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("offline_dem_download_error")
            .assertTextEquals(context.getString(R.string.offline_maps_status_failed_space))

        // CANCELLED -> neutral cancelled tag + retry CTA
        downloadState = OfflineDemDownloadState(status = OfflineDemDownloadStatus.CANCELLED)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("offline_dem_download_cancelled")
            .assertTextEquals(context.getString(R.string.offline_map_hillshading_no_dem_short))
        composeRule.onNodeWithTag("offline_dem_retry_button").performClick()
        assertEquals(2, retryClicks)

        // Guard: missingDemTileCount == 0 hides retry row
        missingCount = 0
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("offline_dem_retry_container").assertDoesNotExist()

        // Guard: hasInstalledMaps == false hides retry row even when missingCount > 0
        missingCount = 3
        hasMaps = false
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("offline_dem_retry_container").assertDoesNotExist()
    }

    @Test
    @Tst("TST-MAP-089.3")
    fun stressLocales_deAndPlAt360dpAnd130PercentFontScale_buttonsNeverWrap() {
        var downloadState by mutableStateOf(
            OfflineDemDownloadState(
                status = OfflineDemDownloadStatus.RUNNING,
                completedTiles = 3,
                totalTiles = 10
            )
        )

        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeRule,
            baseContext = context,
            locales = listOf("de", "pl"),
            widthDp = StressLocaleComposeTestHelper.COMPACT_WIDTH_DP,
            fontScale = StressLocaleComposeTestHelper.STRESS_FONT_SCALE,
            content = { _, _ ->
                ATrainingTrackerTheme {
                    OfflineDemHillshadingControls(
                        hillshadingEnabled = true,
                        hasDemTiles = false,
                        hasInstalledMaps = true,
                        missingDemTileCount = 7,
                        demDownloadState = downloadState,
                        onToggleHillshading = {},
                        onRetryDemDownload = {},
                        onCancelDemDownload = {}
                    )
                }
            },
            verify = { localeTag, _ ->
                composeRule.runOnIdle {
                    downloadState = OfflineDemDownloadState(
                        status = OfflineDemDownloadStatus.RUNNING,
                        completedTiles = 3,
                        totalTiles = 10
                    )
                }
                composeRule.waitForIdle()
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag("offline_dem_cancel_download_button"),
                    label = "$localeTag DEM cancel button"
                )

                composeRule.runOnIdle {
                    downloadState = OfflineDemDownloadState(
                        status = OfflineDemDownloadStatus.FAILED,
                        errorCode = OfflineDemDownloadWorker.ERR_IO_ERROR
                    )
                }
                composeRule.waitForIdle()
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag("offline_dem_retry_button"),
                    label = "$localeTag DEM retry button"
                )
            }
        )
    }
}
