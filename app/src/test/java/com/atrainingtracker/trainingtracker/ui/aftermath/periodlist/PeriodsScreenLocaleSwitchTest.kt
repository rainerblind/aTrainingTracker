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

package com.atrainingtracker.trainingtracker.ui.aftermath.periodlist

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.MyPreferenceManager
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.map.TrackOnMapAftermathViewModel
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.util.MigrationStatus
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Behavioral Robolectric Compose UI tests verifying that [PeriodsScreen] tab labels
 * dynamically update across runtime Per-App Language switches (`de -> pl -> ja`) even when
 * [PeriodsViewModel] is retained across configuration changes, and render cleanly on a single
 * line in verbose/stress locales (`ATT-10496`, `REQ-LOC-003.3`, `TST-LOC-003.3`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "de-w412dp-h915dp-xxhdpi")
class PeriodsScreenLocaleSwitchTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var previousLocale: Locale
    private lateinit var periodsViewModel: PeriodsViewModel
    private lateinit var mockTrackOnMapVm: TrackOnMapAftermathViewModel

    @Before
    fun setUp() {
        previousLocale = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY)
        app = ApplicationProvider.getApplicationContext()

        val mockWorkoutRepo = mockk<WorkoutRepository>(relaxed = true) {
            every { allWorkouts } returns MutableStateFlow(emptyList())
        }
        val mockPeriodsRepo = mockk<PeriodsRepository>(relaxed = true) {
            every { groupedPeriods } returns MutableStateFlow(
                listOf(emptyList(), emptyList(), emptyList(), emptyList())
            )
            every { migrationStatus } returns MutableStateFlow<MigrationStatus?>(null)
        }
        val mockPrefManager = mockk<MyPreferenceManager>(relaxed = true) {
            every { enabledPeriodMarkerTypesFlow } returns MutableStateFlow(emptySet())
        }

        WorkoutRepository.resetForTesting(mockWorkoutRepo)
        PeriodsRepository.setInstanceForTesting(mockPeriodsRepo)
        MyPreferenceManager.setInstanceForTesting(mockPrefManager)

        periodsViewModel = PeriodsViewModel(app)
        mockTrackOnMapVm = mockk(relaxed = true)
    }

    @After
    fun tearDown() {
        Locale.setDefault(previousLocale)
        PeriodsRepository.resetInstanceForTesting()
        WorkoutRepository.resetForTesting(null)
        MyPreferenceManager.setInstanceForTesting(null)
        unmockkAll()
    }

    private fun createLocalizedContext(languageTag: String): Context {
        val locale = Locale.forLanguageTag(languageTag)
        val config = Configuration(app.resources.configuration).apply {
            setLocale(locale)
        }
        return app.createConfigurationContext(config)
    }

    @Test
    fun periodsViewModel_exposesExpectedResourceIdsInCanonicalOrder_tstLoc003_3() {
        assertEquals(
            listOf(
                R.string.workout_periods__days,
                R.string.workout_periods__weeks,
                R.string.workout_periods__months,
                R.string.workout_periods__years
            ),
            periodsViewModel.groupTitleResIds
        )
    }

    @Test
    fun periodsScreen_retainedViewModel_updatesTabsAcrossRuntimeLocaleSwitch_deToPlAndJa_tstLoc003_3() {
        var activeLanguageTag by mutableStateOf("de")

        composeTestRule.setContent {
            val localizedContext = createLocalizedContext(activeLanguageTag)
            val localizedConfig = localizedContext.resources.configuration
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedConfig
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface {
                        PeriodsScreen(
                            viewModel = periodsViewModel,
                            trackOnMapViewModel = mockTrackOnMapVm,
                            onMenuClick = {}
                        )
                    }
                }
            }
        }

        // 1. German baseline
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Zeiträume").assertIsDisplayed()
        listOf("Tage", "Wochen", "Monate", "Jahre").forEach { label ->
            composeTestRule.onNodeWithText(label).assertIsDisplayed()
        }

        // 2. Runtime switch to Polish with the exact same retained PeriodsViewModel instance
        composeTestRule.runOnIdle { activeLanguageTag = "pl" }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Okresy").assertIsDisplayed()
        listOf("Dni", "Tygodnie", "Miesiące", "Lata").forEach { label ->
            composeTestRule.onNodeWithText(label).assertIsDisplayed()
        }
        listOf("Tage", "Wochen", "Monate", "Jahre").forEach { staleLabel ->
            composeTestRule.onNodeWithText(staleLabel).assertDoesNotExist()
        }

        // 3. Runtime switch to Japanese with the exact same retained PeriodsViewModel instance
        composeTestRule.runOnIdle { activeLanguageTag = "ja" }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("期間").assertIsDisplayed()
        listOf("日", "週", "月", "年").forEach { label ->
            composeTestRule.onNodeWithText(label).assertIsDisplayed()
        }
        listOf("Dni", "Tygodnie", "Miesiące", "Lata").forEach { staleLabel ->
            composeTestRule.onNodeWithText(staleLabel).assertDoesNotExist()
        }
    }

    @Test
    fun periodsScreen_stressLocales_renderAllTabsSingleLineWithoutWrappingOrClipping_tstLoc003_3() {
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = app,
            locales = listOf("de", "pl", "ja"),
            widthDp = 360.dp,
            fontScale = 1.3f,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface {
                        PeriodsScreen(
                            viewModel = periodsViewModel,
                            trackOnMapViewModel = mockTrackOnMapVm,
                            onMenuClick = {}
                        )
                    }
                }
            },
            verify = { localeTag, localizedContext ->
                val expectedTabs = periodsViewModel.groupTitleResIds.map { localizedContext.getString(it) }
                expectedTabs.forEach { tabLabel ->
                    StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = composeTestRule.onNodeWithText(tabLabel),
                        label = "PeriodsScreen[$localeTag] tab '$tabLabel'",
                        expectedText = tabLabel
                    )
                }
            }
        )
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun periodsScreen_capturePolishStressLocaleScreenshot_tstLoc003_3() {
        composeTestRule.setContent {
            val polishContext = createLocalizedContext("pl")
            val polishConfig = polishContext.resources.configuration
            CompositionLocalProvider(
                LocalContext provides polishContext,
                LocalConfiguration provides polishConfig
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("periods_screen_pl_root")
                    ) {
                        PeriodsScreen(
                            viewModel = periodsViewModel,
                            trackOnMapViewModel = mockTrackOnMapVm,
                            onMenuClick = {}
                        )
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Okresy").assertIsDisplayed()
        composeTestRule.onNodeWithText("Tygodnie").assertIsDisplayed()

        val bitmap = composeTestRule.onNodeWithTag("periods_screen_pl_root")
            .captureToImage()
            .asAndroidBitmap()
        GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bitmap,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10496/screenshots/periods_screen_pl.png"
        )
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun periodsScreen_captureGerman360dpFontScale1_3Screenshot_tstLoc003_3() {
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = app,
            locales = listOf("de"),
            widthDp = 360.dp,
            fontScale = 1.3f,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("periods_screen_de_stress_root")
                    ) {
                        PeriodsScreen(
                            viewModel = periodsViewModel,
                            trackOnMapViewModel = mockTrackOnMapVm,
                            onMenuClick = {}
                        )
                    }
                }
            },
            verify = { _, _ ->
                val bitmap = composeTestRule.onNodeWithTag("periods_screen_de_stress_root")
                    .captureToImage()
                    .asAndroidBitmap()
                GoldenScreenshotOutput.saveBitmapPng(
                    bitmap = bitmap,
                    trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10496/screenshots/periods_screen_de_360dp_1_3x.png"
                )
            }
        )
    }
}
