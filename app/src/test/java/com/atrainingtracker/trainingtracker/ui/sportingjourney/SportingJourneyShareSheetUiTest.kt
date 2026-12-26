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

package com.atrainingtracker.trainingtracker.ui.sportingjourney

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.components.core.AppBottomSheetContent
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Behavioral Robolectric Jetpack Compose UI verification suite for [SportingJourneyShareSheet]
 * (`REQ-SPT-006`, `TST-SPT-007`, `Rule 8.5`, `ATT-9842`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class SportingJourneyShareSheetUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val screenshotDir = "docs/engineering/test_evidence/tickets/ATT-9842/screenshots"

    private fun sampleData(): SportingJourneyData = SportingJourneyData(
        horizon = SportingHorizon.AllTime,
        sportFilter = SportingSportFilter.ALL,
        heroTotals = SportingHeroTotals(
            totalDistanceKm = 20_529.4,
            equatorPercentage = 51.2,
            totalWorkouts = 1777,
            totalActiveHours = 1322.0,
            nonstopDays = 55.1,
            totalElevationM = 285_450,
            everestMultiplier = 32.3,
            favoriteRoutesCount = 24
        ),
        athleteArchetype = AthleteArchetype(
            id = AthleteArchetypeId.DAWN_CLIMBER,
            evidence = AthleteArchetypeEvidence(
                earlyMorningPct = 34,
                elevationMetersPerKm = 13.9,
                explorerPct = 37,
                winterPct = 31,
                ritualPct = 63,
                longestWorkoutKm = 164.2,
                mechanicalKwh = 67.6,
                powerTrackedWorkoutsCount = 652,
                totalWorkouts = 1777,
                totalDistanceKm = 20_529.4
            )
        ),
        achievements = listOf(
            SportingAchievement("century_rider", "", "Century Rider", "", true, "", ""),
            SportingAchievement("everest_club", "", "Everest Club", "", true, "", ""),
            SportingAchievement("dawn_patrol", "", "Dawn Patrol", "", false, "", "")
        ),
        monthlyDistanceKm = listOf(
            820.0, 910.0, 1450.0, 1890.0, 2340.0, 2680.0,
            2950.0, 2710.0, 1980.0, 1340.0, 810.0, 649.4
        )
    )

    @Tst("TST-SPT-007")
    @Test
    fun testShareSheetBody_togglesThemeAndTriggersImageAndTextActions() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val data = sampleData()
        val darkBitmap = SportingJourneyCardRenderer.renderBitmapSync(
            context, data, SupporterTier.GOLD, PassportCardTheme.DARK_OBSIDIAN, isImperial = false, locale = Locale.US
        )
        val lightBitmap = SportingJourneyCardRenderer.renderBitmapSync(
            context, data, SupporterTier.GOLD, PassportCardTheme.CLEAN_LIGHT, isImperial = false, locale = Locale.US
        )

        var selectedTheme by mutableStateOf(PassportCardTheme.CLEAN_LIGHT)
        var darkAppTheme by mutableStateOf(false)
        var imageClicks = 0
        var textClicks = 0

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = darkAppTheme, amoled = false) {
                AppBottomSheetContent(
                    title = stringResource(R.string.sporting_journey_share_preview_title),
                    onDismissRequest = {},
                    icon = Icons.Default.Share
                ) {
                    SportingJourneyShareSheetBody(
                        selectedTheme = selectedTheme,
                        previewBitmap = if (selectedTheme == PassportCardTheme.DARK_OBSIDIAN) darkBitmap else lightBitmap,
                        isExporting = false,
                        onSelectTheme = { selectedTheme = it },
                        onShareImage = { imageClicks++ },
                        onShareText = { textClicks++ }
                    )
                }
            }
        }

        composeRule.onNodeWithTag("sporting_journey_share_theme_switcher").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_share_preview_image").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_share_image_cta").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_share_text_cta").assertIsDisplayed()

        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/04_share_sheet_en_light_360dp.png"
        )

        composeRule.onNodeWithTag("sporting_journey_share_theme_dark").performClick()
        composeRule.runOnIdle { darkAppTheme = true }
        composeRule.waitForIdle()
        assertEquals(PassportCardTheme.DARK_OBSIDIAN, selectedTheme)

        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/05_share_sheet_en_dark_360dp.png"
        )

        composeRule.onNodeWithTag("sporting_journey_share_image_cta").performClick()
        composeRule.onNodeWithTag("sporting_journey_share_text_cta").performClick()
        assertEquals(1, imageClicks)
        assertEquals(1, textClicks)
    }

    @Tst("TST-SPT-007")
    @Test
    fun testShareSheetBody_stressLocalesDeAndPlAt130PercentZeroOverflow() {
        val baseContext: Context = ApplicationProvider.getApplicationContext()
        val data = sampleData()

        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeRule,
            baseContext = baseContext,
            locales = listOf("de", "pl"),
            content = { localeTag, localizedContext ->
                val locale = Locale.forLanguageTag(localeTag)
                val theme = if (localeTag == "pl") PassportCardTheme.DARK_OBSIDIAN else PassportCardTheme.CLEAN_LIGHT
                val bitmap = SportingJourneyCardRenderer.renderBitmapSync(
                    context = localizedContext,
                    data = data,
                    tier = SupporterTier.PIONEER,
                    theme = theme,
                    isImperial = false,
                    locale = locale
                )
                ATrainingTrackerTheme(darkTheme = (localeTag == "pl"), amoled = false) {
                    AppBottomSheetContent(
                        title = stringResource(R.string.sporting_journey_share_preview_title),
                        onDismissRequest = {},
                        icon = Icons.Default.Share
                    ) {
                        SportingJourneyShareSheetBody(
                            selectedTheme = theme,
                            previewBitmap = bitmap,
                            isExporting = false,
                            onSelectTheme = {},
                            onShareImage = {},
                            onShareText = {}
                        )
                    }
                }
            },
            verify = { localeTag, _ ->
                val containerBounds = composeRule.onNodeWithTag("sporting_journey_share_sheet_body")
                    .getUnclippedBoundsInRoot()

                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag("sporting_journey_share_theme_dark"),
                    label = "$localeTag/theme_dark",
                    containerBounds = containerBounds
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag("sporting_journey_share_theme_light"),
                    label = "$localeTag/theme_light",
                    containerBounds = containerBounds
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag("sporting_journey_share_image_cta"),
                    label = "$localeTag/share_image_cta",
                    containerBounds = containerBounds
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag("sporting_journey_share_text_cta"),
                    label = "$localeTag/share_text_cta",
                    containerBounds = containerBounds
                )

                val imageBounds = composeRule.onNodeWithTag("sporting_journey_share_image_cta")
                    .getUnclippedBoundsInRoot()
                val textBounds = composeRule.onNodeWithTag("sporting_journey_share_text_cta")
                    .getUnclippedBoundsInRoot()
                assertTrue(
                    "[$localeTag] Secondary Text CTA must stack cleanly below Primary Image CTA",
                    textBounds.top >= imageBounds.bottom
                )

                val filename = if (localeTag == "de") {
                    "06_share_sheet_de_130pct_360dp.png"
                } else {
                    "07_share_sheet_pl_130pct_360dp.png"
                }
                GoldenScreenshotOutput.saveBitmapPng(
                    composeRule.onRoot().captureToImage().asAndroidBitmap(),
                    "$screenshotDir/$filename"
                )
            }
        )
    }

    @Tst("TST-SPT-014.1")
    @Test
    fun testShareSheet_recyclesSupersededAndDismissedBitmapsAndShowsErrorRetry_tstSpt014_1() {
        // 1. Verify PreviewBitmapHandle defers recycle while an export is pinned
        val exportBitmap = Bitmap.createBitmap(32, 40, Bitmap.Config.ARGB_8888)
        val handle = PreviewBitmapHandle(exportBitmap)
        assertTrue(handle.tryPinForExport() === exportBitmap)
        handle.dispose()
        assertFalse("Bitmap must NOT be recycled while pinned by active PNG export", exportBitmap.isRecycled)
        assertNull("Disposed handle must reject subsequent export pins", handle.tryPinForExport())
        handle.releaseExportPin()
        assertTrue("Bitmap must recycle immediately once export releases its pin", exportBitmap.isRecycled)

        // 1b. Verify launchPinnedPassportExport never strands inUseByExport when scope is already cancelled
        val preCancelledBmp = Bitmap.createBitmap(32, 40, Bitmap.Config.ARGB_8888)
        val preCancelledHandle = PreviewBitmapHandle(preCancelledBmp)
        val cancelledScope = CoroutineScope(Dispatchers.Unconfined + Job().apply { cancel() })
        var preCancelledActionRan = false
        var preCancelledExportState = false
        launchPinnedPassportExport(
            scope = cancelledScope,
            handle = preCancelledHandle,
            onExportStateChanged = { preCancelledExportState = it },
            onFinished = {}
        ) { preCancelledActionRan = true }
        assertFalse("Pre-cancelled scope must not execute export action", preCancelledActionRan)
        assertFalse("Pre-cancelled scope must not flip exporting state", preCancelledExportState)
        preCancelledHandle.dispose()
        assertTrue(
            "Pre-cancelled scope must never strand inUseByExport=true; dispose() must recycle immediately",
            preCancelledBmp.isRecycled
        )

        // 1c. Verify launchPinnedPassportExport releases pin via finally when scope cancels mid-export
        val midCancelBmp = Bitmap.createBitmap(32, 40, Bitmap.Config.ARGB_8888)
        val midCancelHandle = PreviewBitmapHandle(midCancelBmp)
        val activeScope = CoroutineScope(Dispatchers.Unconfined + Job())
        val exportGate = CompletableDeferred<Unit>()
        var midExportFlag = false
        launchPinnedPassportExport(
            scope = activeScope,
            handle = midCancelHandle,
            onExportStateChanged = { midExportFlag = it },
            onFinished = {}
        ) { exportGate.await() }
        assertTrue("Export must pin synchronously before suspension", midExportFlag)
        midCancelHandle.dispose()
        assertFalse("Bitmap must stay live while suspended export holds pin", midCancelBmp.isRecycled)
        activeScope.cancel()
        assertFalse("Mid-export cancellation must reset exporting flag in finally", midExportFlag)
        assertTrue("Mid-export cancellation must release pin in finally and recycle disposed bitmap", midCancelBmp.isRecycled)

        // 2. Verify live SportingJourneyShareSheet recycles superseded/dismissed bitmaps and recovers via Retry
        val renderedBitmaps = mutableListOf<Bitmap>()
        var failNextRender = false
        var showSheet by mutableStateOf(true)
        val data = sampleData()

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                if (showSheet) {
                    SportingJourneyShareSheet(
                        data = data,
                        tier = SupporterTier.GOLD,
                        onDismissRequest = { showSheet = false },
                        isImperial = false,
                        cardRenderer = { _, _, _, _, _, _ ->
                            if (failNextRender) {
                                throw IllegalStateException("Simulated Canvas OOM/failure")
                            }
                            Bitmap.createBitmap(64, 80, Bitmap.Config.ARGB_8888).also { renderedBitmaps.add(it) }
                        }
                    )
                }
            }
        }

        composeRule.waitForIdle()
        assertEquals(1, renderedBitmaps.size)
        val firstBitmap = renderedBitmaps[0]
        assertFalse("Initial active preview bitmap must stay live", firstBitmap.isRecycled)
        composeRule.onNodeWithTag("sporting_journey_share_preview_image").assertIsDisplayed()

        // Toggle theme -> supersedes and recycles firstBitmap
        composeRule.onNodeWithTag("sporting_journey_share_theme_dark").performClick()
        composeRule.waitForIdle()
        assertEquals(2, renderedBitmaps.size)
        val secondBitmap = renderedBitmaps[1]
        assertTrue("Superseded preview bitmap must be recycled on theme switch", firstBitmap.isRecycled)
        assertFalse("Newly rendered bitmap must remain live", secondBitmap.isRecycled)

        // Trigger render error on next theme toggle -> recycles secondBitmap, shows error + Retry, keeps Text CTA enabled
        failNextRender = true
        composeRule.onNodeWithTag("sporting_journey_share_theme_light").performClick()
        composeRule.waitForIdle()
        assertTrue("Previous bitmap must recycle when entering error state", secondBitmap.isRecycled)
        composeRule.onNodeWithTag("sporting_journey_share_preview_error").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_share_preview_retry").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_share_image_cta").assertIsNotEnabled()
        composeRule.onNodeWithTag("sporting_journey_share_text_cta").assertIsEnabled()

        // Retry recovers preview cleanly
        failNextRender = false
        composeRule.onNodeWithTag("sporting_journey_share_preview_retry").performClick()
        composeRule.waitForIdle()
        assertEquals(3, renderedBitmaps.size)
        val thirdBitmap = renderedBitmaps[2]
        assertFalse("Recovered bitmap must stay live", thirdBitmap.isRecycled)
        composeRule.onNodeWithTag("sporting_journey_share_preview_image").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_share_image_cta").assertIsEnabled()

        // Dismiss sheet -> disposes and recycles active bitmap
        composeRule.runOnIdle { showSheet = false }
        composeRule.waitForIdle()
        assertTrue("Active preview bitmap must recycle when sheet is dismissed", thirdBitmap.isRecycled)
    }

    @Tst("TST-SPT-014.1")
    @Test
    fun testShareSheetErrorState_visualAuditLightDarkAmoledAndStressLocales_tstSpt014_1() {
        val evidenceDir = "docs/engineering/test_evidence/tickets/ATT-10269/screenshots"
        val baseContext: Context = ApplicationProvider.getApplicationContext()
        val data = sampleData()
        val lightCard = SportingJourneyCardRenderer.renderBitmapSync(
            baseContext, data, SupporterTier.GOLD, PassportCardTheme.CLEAN_LIGHT, isImperial = false, locale = Locale.US
        )
        val darkCard = SportingJourneyCardRenderer.renderBitmapSync(
            baseContext, data, SupporterTier.GOLD, PassportCardTheme.DARK_OBSIDIAN, isImperial = false, locale = Locale.US
        )

        var darkApp by mutableStateOf(false)
        var amoledApp by mutableStateOf(false)
        var previewErr by mutableStateOf(false)
        var cardBmp by mutableStateOf<Bitmap?>(lightCard)
        var cardTheme by mutableStateOf(PassportCardTheme.CLEAN_LIGHT)

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = darkApp, amoled = amoledApp) {
                AppBottomSheetContent(
                    title = stringResource(R.string.sporting_journey_share_preview_title),
                    onDismissRequest = {},
                    icon = Icons.Default.Share
                ) {
                    SportingJourneyShareSheetBody(
                        selectedTheme = cardTheme,
                        previewBitmap = cardBmp,
                        isExporting = false,
                        previewError = previewErr,
                        onSelectTheme = {},
                        onShareImage = {},
                        onShareText = {}
                    )
                }
            }
        }

        // Light ready
        composeRule.waitForIdle()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$evidenceDir/01_share_sheet_light_ready.png"
        )

        // Dark ready
        composeRule.runOnIdle {
            darkApp = true
            amoledApp = false
            cardTheme = PassportCardTheme.DARK_OBSIDIAN
            cardBmp = darkCard
            previewErr = false
        }
        composeRule.waitForIdle()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$evidenceDir/02_share_sheet_dark_ready.png"
        )

        // AMOLED error + Retry state
        composeRule.runOnIdle {
            darkApp = true
            amoledApp = true
            cardBmp = null
            previewErr = true
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sporting_journey_share_preview_error").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_share_preview_retry").assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$evidenceDir/03_share_sheet_amoled_error.png"
        )

        lightCard.recycle()
        darkCard.recycle()
    }

    @Tst("TST-SPT-014.1")
    @Test
    fun testShareSheetErrorState_stressLocalesDeAndPlAt130PercentZeroOverflow_tstSpt014_1() {
        val evidenceDir = "docs/engineering/test_evidence/tickets/ATT-10269/screenshots"
        val baseContext: Context = ApplicationProvider.getApplicationContext()

        // Stress locales de & pl @ 130% font scale on 360dp error+Retry state
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeRule,
            baseContext = baseContext,
            locales = listOf("de", "pl"),
            content = { localeTag, _ ->
                ATrainingTrackerTheme(darkTheme = (localeTag == "pl"), amoled = false) {
                    AppBottomSheetContent(
                        title = stringResource(R.string.sporting_journey_share_preview_title),
                        onDismissRequest = {},
                        icon = Icons.Default.Share
                    ) {
                        SportingJourneyShareSheetBody(
                            selectedTheme = if (localeTag == "pl") PassportCardTheme.DARK_OBSIDIAN else PassportCardTheme.CLEAN_LIGHT,
                            previewBitmap = null,
                            isExporting = false,
                            previewError = true,
                            onSelectTheme = {},
                            onShareImage = {},
                            onShareText = {}
                        )
                    }
                }
            },
            verify = { localeTag, _ ->
                val containerBounds = composeRule.onNodeWithTag("sporting_journey_share_sheet_body")
                    .getUnclippedBoundsInRoot()
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag("sporting_journey_share_preview_retry"),
                    label = "$localeTag/preview_retry",
                    containerBounds = containerBounds
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag("sporting_journey_share_image_cta"),
                    label = "$localeTag/share_image_cta",
                    containerBounds = containerBounds
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag("sporting_journey_share_text_cta"),
                    label = "$localeTag/share_text_cta",
                    containerBounds = containerBounds
                )
                val filename = if (localeTag == "de") {
                    "04_share_sheet_de_130pct_error.png"
                } else {
                    "05_share_sheet_pl_130pct_error.png"
                }
                GoldenScreenshotOutput.saveBitmapPng(
                    composeRule.onRoot().captureToImage().asAndroidBitmap(),
                    "$evidenceDir/$filename"
                )
            }
        )
    }
}
