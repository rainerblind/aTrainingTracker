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

package com.atrainingtracker.trainingtracker.ui.athleteprofile

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessResult
import com.atrainingtracker.trainingtracker.database.hrv.ReadinessStatus
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.hrv.MorningHrvCheckContent
import com.atrainingtracker.trainingtracker.ui.hrv.MorningHrvCheckScreen
import com.atrainingtracker.trainingtracker.ui.hrv.MorningHrvCheckViewModel
import com.atrainingtracker.trainingtracker.ui.hrv.MorningHrvPhase
import com.atrainingtracker.trainingtracker.ui.hrv.MorningHrvUiState
import com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes
import com.atrainingtracker.trainingtracker.ui.navigation.navigateFromMorningHrvDoneToAthleteProfileHrv
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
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

/**
 * Behavioral Compose UI, pure helper, and Jetpack Navigation integration tests for
 * `REQ-HRV-058` / `TST-HRV-058` (`ATT-10430`): semantic `"hrv"` tab routing on
 * [AthleteProfileScreen] and post-flush **Done** navigation from [MorningHrvCheckScreen].
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w900dp-h1000dp-xhdpi")
class AthleteProfileSemanticTabNavigationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @Tst("TST-HRV-058.2")
    fun resolveFitnessHubTabIndex_selectsHrvSemanticallyAcrossAllEightConditionalTabPermutations() {
        assertEquals(R.string.fitness_tab_hrv, resolveFitnessHubTabResId("hrv"))
        assertEquals(R.string.fitness_tab_hrv, resolveFitnessHubTabResId(" HRV "))
        assertNull(resolveFitnessHubTabResId(null))
        assertNull(resolveFitnessHubTabResId("unknown"))

        for (hasMmp in listOf(false, true)) {
            for (enablePmc in listOf(false, true)) {
                for (enableCardio in listOf(false, true)) {
                    val tabs = resolveFitnessHubTabs(
                        enablePmcModel = enablePmc,
                        enableCardioPowerDynamics = enableCardio,
                        hasMmpBenchmarks = hasMmp
                    )
                    val expectedHrvIndex = tabs.indexOf(R.string.fitness_tab_hrv)
                    assertEquals(
                        "Expected semantic 'hrv' to resolve to fitness_tab_hrv for " +
                            "mmp=$hasMmp, pmc=$enablePmc, cardio=$enableCardio",
                        expectedHrvIndex,
                        resolveFitnessHubTabIndex(tabs, NavRoutes.ATHLETE_PROFILE_TAB_HRV)
                    )
                    assertEquals(
                        "Null tab key must preserve fallbackIndex=0",
                        0,
                        resolveFitnessHubTabIndex(tabs, null, fallbackIndex = 0)
                    )
                    assertEquals(
                        "Unknown tab key must preserve coerced fallbackIndex",
                        tabs.lastIndex,
                        resolveFitnessHubTabIndex(tabs, "nonexistent", fallbackIndex = 99)
                    )
                }
            }
        }

        // Order-independence guard (safe under sibling ATT-10431 tab reordering)
        val reorderedTabs = listOf(
            R.string.fitness_tab_hrv,
            R.string.fitness_tab_wellness,
            R.string.fitness_tab_body
        )
        assertEquals(0, resolveFitnessHubTabIndex(reorderedTabs, NavRoutes.ATHLETE_PROFILE_TAB_HRV))
    }

    @Test
    @Tst("TST-HRV-058.2")
    fun athleteProfileContent_semanticHrvTab_survivesAsyncConditionalTabArrivalWithoutOverridingManualSwitch() {
        var uiState by mutableStateOf(
            AthleteProfileUiState(
                enablePmcModel = false,
                enableCardioPowerDynamics = false,
                hasMmpBenchmarks = false,
                hasHrvReadings = false,
                hasLoadedTuningConfig = true
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                CompositionLocalProvider(
                    LocalAthleteProfileTabRequest provides AthleteProfileTabRequest(
                        tabKey = NavRoutes.ATHLETE_PROFILE_TAB_HRV,
                        requestId = 1L
                    )
                ) {
                    TestAthleteProfileContent(uiState = uiState)
                }
            }
        }
        composeTestRule.waitForIdle()

        // Initial Frame 0: HRV & Readiness is selected even with no conditional tabs
        composeTestRule.onNodeWithTag("fitness_hub_tab_hrv").assertIsSelected()
        composeTestRule.onNodeWithText(context.getString(R.string.hrv_measure_morning_cta)).assertIsDisplayed()

        // Conditional tabs MMP + PMC arrive asynchronously ahead of HRV -> HRV remains selected
        uiState = uiState.copy(hasMmpBenchmarks = true, enablePmcModel = true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_mmp").assertExists()
        composeTestRule.onNodeWithTag("fitness_hub_tab_pmc").assertExists()
        composeTestRule.onNodeWithTag("fitness_hub_tab_hrv").assertIsSelected()

        // User manually switches to Body & Thresholds -> subsequent async tab updates must NOT snap back to HRV
        composeTestRule.onNodeWithTag("fitness_hub_tab_body").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_body").assertIsSelected()
        composeTestRule.onNodeWithTag("fitness_hub_tab_hrv").assertIsNotSelected()

        uiState = uiState.copy(enableCardioPowerDynamics = true, hasMmpBenchmarks = false)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_body").assertIsSelected()
        composeTestRule.onNodeWithTag("fitness_hub_tab_hrv").assertIsNotSelected()
    }

    @Test
    @Tst("TST-HRV-058.2")
    fun athleteProfileContent_semanticHrvTab_survivesAsyncTuningHydrationPrependingPmc_whileNullTabLandsOnPmc() {
        // Case 1: Morning HRV Done (tabKey = "hrv") with async DataStore hydration prepending PMC at index 0
        var hrvUiState by mutableStateOf(
            AthleteProfileUiState(
                enablePmcModel = false,
                enableCardioPowerDynamics = false,
                hasMmpBenchmarks = false,
                hasLoadedTuningConfig = false
            )
        )
        var tabRequest by mutableStateOf(
            AthleteProfileTabRequest(tabKey = NavRoutes.ATHLETE_PROFILE_TAB_HRV, requestId = 1L)
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                CompositionLocalProvider(LocalAthleteProfileTabRequest provides tabRequest) {
                    TestAthleteProfileContent(uiState = hrvUiState)
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_hrv").assertIsSelected()

        // DataStore hydration finishes with enablePmcModel = true (PMC prepended at index 0, HRV moves to index 1)
        hrvUiState = hrvUiState.copy(enablePmcModel = true, hasLoadedTuningConfig = true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_pmc").assertExists()
        composeTestRule.onNodeWithTag("fitness_hub_tab_hrv").assertIsSelected()
        composeTestRule.onNodeWithTag("fitness_hub_tab_pmc").assertIsNotSelected()
    }

    @Test
    @Tst("TST-HRV-058.2")
    fun athleteProfileContent_nullSemanticTab_preservesAtt10431PmcLandingOnAsyncTuningHydration() {
        // Case 2: Normal drawer entry (tabKey = null) still lands on PMC (index 0) after hasLoadedTuningConfig flips
        var drawerUiState by mutableStateOf(
            AthleteProfileUiState(
                enablePmcModel = false,
                enableCardioPowerDynamics = false,
                hasMmpBenchmarks = false,
                hasLoadedTuningConfig = false
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                CompositionLocalProvider(
                    LocalAthleteProfileTabRequest provides AthleteProfileTabRequest(tabKey = null, requestId = 0L)
                ) {
                    TestAthleteProfileContent(uiState = drawerUiState)
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_hrv").assertIsSelected()

        drawerUiState = drawerUiState.copy(enablePmcModel = true, hasLoadedTuningConfig = true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_pmc").assertIsSelected()
        composeTestRule.onNodeWithTag("fitness_hub_tab_hrv").assertIsNotSelected()
    }

    @Test
    @Tst("TST-HRV-058.2")
    fun athleteProfileContent_singleTopRepeatedHrvNavigationRequest_switchesBackFromManualTab() {
        var tabRequest by mutableStateOf(
            AthleteProfileTabRequest(tabKey = NavRoutes.ATHLETE_PROFILE_TAB_HRV, requestId = 1L)
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                CompositionLocalProvider(LocalAthleteProfileTabRequest provides tabRequest) {
                    TestAthleteProfileContent(
                        uiState = AthleteProfileUiState(
                            enablePmcModel = true,
                            enableCardioPowerDynamics = true,
                            hasMmpBenchmarks = true
                        )
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_hrv").assertIsSelected()

        // Athlete manually switches to Wellness tab
        composeTestRule.onNodeWithTag("fitness_hub_tab_wellness").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_wellness").assertIsSelected()

        // Second Morning HRV Done triggers singleTop navigation with incremented requestId
        tabRequest = AthleteProfileTabRequest(tabKey = NavRoutes.ATHLETE_PROFILE_TAB_HRV, requestId = 2L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_hrv").assertIsSelected()
        composeTestRule.onNodeWithTag("fitness_hub_tab_wellness").assertIsNotSelected()
    }

    @Test
    @Tst("TST-HRV-058.2")
    fun athleteProfileContent_stateRestorationAfterManualTabSwitch_preservesManualTabWithoutSnappingToHrv() {
        val restorationTester = StateRestorationTester(composeTestRule)
        val profileState = AthleteProfileUiState(
            enablePmcModel = true,
            enableCardioPowerDynamics = true,
            hasMmpBenchmarks = true,
            hasLoadedTuningConfig = true
        )

        restorationTester.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                var athleteProfileTabRequestId by rememberSaveable { mutableLongStateOf(1L) }
                Column {
                    androidx.compose.material3.TextButton(
                        onClick = { athleteProfileTabRequestId++ },
                        modifier = Modifier.testTag("trigger_done_again")
                    ) {
                        Text("TriggerDone")
                    }
                    CompositionLocalProvider(
                        LocalAthleteProfileTabRequest provides AthleteProfileTabRequest(
                            tabKey = NavRoutes.ATHLETE_PROFILE_TAB_HRV,
                            requestId = athleteProfileTabRequestId
                        )
                    ) {
                        TestAthleteProfileContent(uiState = profileState)
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_hrv").assertIsSelected()

        // User manually switches away from HRV to Body & Thresholds
        composeTestRule.onNodeWithTag("fitness_hub_tab_body").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_body").assertIsSelected()
        composeTestRule.onNodeWithTag("fitness_hub_tab_hrv").assertIsNotSelected()

        // Emulate Activity recreation / rotation: requestId stays 1L via rememberSaveable -> manual tab preserved!
        restorationTester.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_body").assertIsSelected()
        composeTestRule.onNodeWithTag("fitness_hub_tab_hrv").assertIsNotSelected()

        // Subsequent explicit Done navigation increments requestId -> 2L and lands on HRV & Readiness
        composeTestRule.onNodeWithTag("trigger_done_again").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_hrv").assertIsSelected()
        composeTestRule.onNodeWithTag("fitness_hub_tab_body").assertIsNotSelected()
    }

    @Test
    @Tst("TST-HRV-058.3")
    fun navHost_morningHrvDone_fromStartAndFromAthleteProfile_popsMorningHrvAndAvoidsDuplicates() {
        lateinit var navController: NavHostController
        var tabRequestId by mutableLongStateOf(0L)
        val profileState = AthleteProfileUiState(
            enablePmcModel = true,
            hasMmpBenchmarks = true,
            enableCardioPowerDynamics = true,
            hasLoadedTuningConfig = true
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                navController = rememberNavController()
                NavHost(
                    navController = navController,
                    startDestination = NavRoutes.START_TRACKING
                ) {
                    composable(NavRoutes.START_TRACKING) {
                        Text("StartTrackingHost", modifier = Modifier.testTag("host_start_tracking"))
                    }
                    composable(
                        route = NavRoutes.ATHLETE_PROFILE_PATTERN,
                        arguments = listOf(
                            navArgument(NavRoutes.ARG_TAB) {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            }
                        )
                    ) { backStackEntry ->
                        val initialTabKey = backStackEntry.arguments?.getString(NavRoutes.ARG_TAB)
                        CompositionLocalProvider(
                            LocalAthleteProfileTabRequest provides AthleteProfileTabRequest(
                                tabKey = initialTabKey,
                                requestId = tabRequestId
                            )
                        ) {
                            TestAthleteProfileContent(uiState = profileState)
                        }
                    }
                    composable(
                        route = NavRoutes.MORNING_HRV_PATTERN,
                        arguments = listOf(
                            navArgument(NavRoutes.ARG_FORCE_FULL_HRV) {
                                type = NavType.BoolType
                                defaultValue = false
                            }
                        )
                    ) {
                        Text("MorningHrvHost", modifier = Modifier.testTag("host_morning_hrv"))
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Scenario A: Launched from Start Tracking -> Done navigates to Athlete Profile HRV & pops Morning HRV
        composeTestRule.runOnIdle {
            navController.navigate(NavRoutes.morningHrv(forceFullHrv = false))
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("host_morning_hrv").assertIsDisplayed()

        composeTestRule.runOnIdle {
            tabRequestId++
            navigateFromMorningHrvDoneToAthleteProfileHrv(navController)
        }
        composeTestRule.waitForIdle()

        assertEquals(NavRoutes.ATHLETE_PROFILE_PATTERN, navController.currentBackStackEntry?.destination?.route)
        assertEquals(
            NavRoutes.ATHLETE_PROFILE_TAB_HRV,
            navController.currentBackStackEntry?.arguments?.getString(NavRoutes.ARG_TAB)
        )
        composeTestRule.onNodeWithTag("fitness_hub_tab_hrv").assertIsSelected()

        // System Back from HRV & Readiness must NOT return to MorningHrvCheckScreen
        composeTestRule.runOnIdle { navController.popBackStack() }
        composeTestRule.waitForIdle()
        assertEquals(NavRoutes.START_TRACKING, navController.currentBackStackEntry?.destination?.route)
        composeTestRule.onNodeWithTag("host_start_tracking").assertIsDisplayed()

        // Scenario B: Already on Athlete Profile (Wellness tab) -> Morning HRV -> Done -> singleTop HRV (no duplicates)
        composeTestRule.runOnIdle {
            navController.navigate(NavRoutes.athleteProfile())
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_pmc").assertIsSelected()
        composeTestRule.onNodeWithTag("fitness_hub_tab_wellness").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_wellness").assertIsSelected()

        composeTestRule.runOnIdle {
            navController.navigate(NavRoutes.morningHrv(forceFullHrv = true))
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("host_morning_hrv").assertIsDisplayed()

        composeTestRule.runOnIdle {
            tabRequestId++
            navigateFromMorningHrvDoneToAthleteProfileHrv(navController)
        }
        composeTestRule.waitForIdle()

        assertEquals(NavRoutes.ATHLETE_PROFILE_PATTERN, navController.currentBackStackEntry?.destination?.route)
        assertEquals(
            NavRoutes.ATHLETE_PROFILE_TAB_HRV,
            navController.currentBackStackEntry?.arguments?.getString(NavRoutes.ARG_TAB)
        )
        composeTestRule.onNodeWithTag("fitness_hub_tab_hrv").assertIsSelected()

        // System Back must pop directly to START_TRACKING (neither MORNING_HRV nor a duplicate AthleteProfile)
        composeTestRule.runOnIdle { navController.popBackStack() }
        composeTestRule.waitForIdle()
        assertEquals(NavRoutes.START_TRACKING, navController.currentBackStackEntry?.destination?.route)
    }

    @Test
    @Tst("TST-HRV-058.3")
    fun morningHrvCheckScreen_wiresDoneToHrvEvaluationViaViewModelFlush_andSeparatesTopBarBackAndDiscard() {
        val stateFlow = MutableStateFlow(sampleCompletedSavedState(enableWellness = true, isAutoSaved = true))
        val eventsFlow = MutableSharedFlow<Int>()
        val mockVm = mockk<MorningHrvCheckViewModel>(relaxed = true)
        every { mockVm.uiState } returns stateFlow
        every { mockVm.toastMessageResEvents } returns eventsFlow
        var flushedBeforeNav = false
        every { mockVm.onDoneClicked(any()) } answers {
            flushedBeforeNav = true
            firstArg<() -> Unit>().invoke()
        }

        var backCalls = 0
        var doneNavCalls = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckScreen(
                    viewModel = mockVm,
                    onNavigateBack = { backCalls++ },
                    onDoneNavigateToHrvEvaluation = {
                        assertTrue("ViewModel flush must execute before navigating to HRV evaluation", flushedBeforeNav)
                        doneNavCalls++
                    }
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. Auto-saved pinned Done invokes ViewModel.onDoneClicked -> onDoneNavigateToHrvEvaluation (NOT onNavigateBack)
        composeTestRule.onNodeWithTag("morning_hrv_pinned_done_button").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, doneNavCalls)
        assertEquals(0, backCalls)
        verify(exactly = 1) { mockVm.onDoneClicked(any()) }

        // 2. High-artifact manual save -> Save transitions to isSaved=true -> Done navigates to HRV evaluation
        stateFlow.value = sampleCompletedUnsavedHighArtifactState(enableWellness = true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_save_button").assertIsDisplayed().performClick()
        verify(exactly = 1) { mockVm.onSaveClicked() }
        assertEquals("Save itself must stay on screen until user taps Done", 1, doneNavCalls)

        stateFlow.value = sampleCompletedSavedState(enableWellness = true, isAutoSaved = false)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_pinned_done_button").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertEquals(2, doneNavCalls)
        assertEquals(0, backCalls)

        // 3. HRV-only mode (enableMorningSleepAndWellness = false) -> Done button also navigates to HRV evaluation
        stateFlow.value = sampleCompletedSavedState(enableWellness = false, isAutoSaved = true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_done_button").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertEquals(3, doneNavCalls)
        assertEquals(0, backCalls)

        // 4. Discard triggers ViewModel.onDiscardClicked without navigating to Athlete Profile or Back
        composeTestRule.onNodeWithTag("morning_hrv_discard_button").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        verify(exactly = 1) { mockVm.onDiscardClicked() }
        assertEquals(3, doneNavCalls)
        assertEquals(0, backCalls)

        // 5. Top-bar Back invokes onNavigateBack strictly (never onDoneNavigateToHrvEvaluation)
        composeTestRule.onNodeWithContentDescription(context.getString(R.string.back)).performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, backCalls)
        assertEquals(3, doneNavCalls)
    }

    @Test
    @Tst("TST-HRV-058.4")
    fun morningHrvCheckScreen_pureWellnessModeSaveWellness_staysOnScreenWithoutNavigating() {
        val stateFlow = MutableStateFlow(
            MorningHrvUiState(
                phase = MorningHrvPhase.READY,
                showMorningCheckOnStartScreen = false,
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                enableMorningEnergy = true
            )
        )
        val eventsFlow = MutableSharedFlow<Int>()
        val mockVm = mockk<MorningHrvCheckViewModel>(relaxed = true)
        every { mockVm.uiState } returns stateFlow
        every { mockVm.toastMessageResEvents } returns eventsFlow

        var backCalls = 0
        var doneNavCalls = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckScreen(
                    viewModel = mockVm,
                    onNavigateBack = { backCalls++ },
                    onDoneNavigateToHrvEvaluation = { doneNavCalls++ }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("morning_hrv_save_wellness_primary_button")
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        verify(exactly = 1) { mockVm.onSaveStandaloneWellnessClicked() }
        assertEquals("Pure Wellness Save must not navigate back", 0, backCalls)
        assertEquals("Pure Wellness Save must not jump to HRV evaluation", 0, doneNavCalls)
        assertFalse(stateFlow.value.isSaved)
    }

    @Test
    @Tst("TST-HRV-058.4")
    fun hrvOnlyCompletedDiscardAndDoneButtons_stressLocales360dpFontScale1_3_singleLineNoOverflow() {
        val uiState = sampleCompletedSavedState(enableWellness = false, isAutoSaved = true)
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = context,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false) {
                    MorningHrvCheckContent(uiState = uiState, onNavigateBack = {})
                }
            },
            verify = { localeTag, localizedContext ->
                val discardText = localizedContext.getString(R.string.morning_hrv_btn_discard)
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(discardText).assertIsDisplayed(),
                    label = "$localeTag/hrvOnlyDiscard",
                    expectedText = discardText
                )
                val doneText = localizedContext.getString(R.string.morning_hrv_pinned_btn_done)
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(doneText).assertIsDisplayed(),
                    label = "$localeTag/hrvOnlyDone",
                    expectedText = doneText
                )
            }
        )
    }

    @Test
    @Tst("TST-HRV-058.2")
    @Config(sdk = [34], qualifiers = "de-rDE-w900dp-h1000dp-xhdpi")
    fun captureRule85_hrvDoneAndAthleteProfileHrvTabLightDarkScreenshot_ATT_10430() {
        val completedHrvOnlyState = sampleCompletedSavedState(enableWellness = false, isAutoSaved = true)
        val profileState = AthleteProfileUiState(
            enablePmcModel = true,
            enableCardioPowerDynamics = true,
            hasMmpBenchmarks = true,
            hasHrvReadings = false
        )

        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .padding(12.dp)
                    .testTag("att10430_done_to_hrv_tab_light_dark"),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .width(412.dp)
                        .height(820.dp)
                ) {
                    ATrainingTrackerTheme(darkTheme = false) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            MorningHrvCheckContent(
                                uiState = completedHrvOnlyState,
                                onNavigateBack = {}
                            )
                        }
                    }
                }
                Column(
                    modifier = Modifier
                        .width(412.dp)
                        .height(820.dp)
                ) {
                    ATrainingTrackerTheme(darkTheme = true) {
                        CompositionLocalProvider(
                            LocalAthleteProfileTabRequest provides AthleteProfileTabRequest(
                                tabKey = NavRoutes.ATHLETE_PROFILE_TAB_HRV,
                                requestId = 1L
                            )
                        ) {
                            TestAthleteProfileContent(uiState = profileState)
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_hrv").assertIsSelected()

        val bmp = composeTestRule.onNodeWithTag("att10430_done_to_hrv_tab_light_dark")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10430/screenshots/01_robolectric_de_done_and_hrv_tab_light_dark.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0L)
    }

    @androidx.compose.runtime.Composable
    private fun TestAthleteProfileContent(uiState: AthleteProfileUiState) {
        AthleteProfileContent(
            uiState = uiState,
            onSelectPlotMetric = {},
            onSelectTimeRange = {},
            onSelectHistoryFilter = {},
            onAddEntry = { _, _, _ -> },
            onUpdateEntry = { _, _, _, _ -> },
            onDeleteEntry = { _, _ -> }
        )
    }

    private fun sampleEntry() = HrvReadinessEntry(
        id = 42L,
        timestampMs = 1_765_400_000_000L,
        dateIso = "2026-12-11",
        timezoneId = "Europe/Berlin",
        restingHrBpm = 48,
        rmssdMs = 64.2,
        lnRmssd = 4.16,
        hrvScore100 = 83.2,
        sdnnMs = 76.0,
        artifactRatePct = 1.1,
        durationSec = 60,
        posture = HrvPosture.SUPINE
    )

    private fun sampleReadiness(entry: HrvReadinessEntry) = HrvReadinessResult(
        targetDateIso = entry.dateIso,
        posture = entry.posture,
        status = ReadinessStatus.OPTIMAL,
        mu7d = 4.12,
        n7d = 7,
        mu60d = 4.08,
        sigma60d = 0.15,
        n60d = 42,
        swcLower = 4.005,
        swcUpper = 4.155,
        calibrationDaysCount = 42,
        calibrationProgressMessage = "Calibration complete",
        todayEntry = entry
    )

    private fun sampleCompletedSavedState(
        enableWellness: Boolean,
        isAutoSaved: Boolean
    ): MorningHrvUiState {
        val entry = sampleEntry()
        return MorningHrvUiState(
            phase = MorningHrvPhase.COMPLETED,
            currentHeartRateBpm = 48,
            artifactRatePct = 1.1,
            signalQualityStatus = HrvSignalQualityStatus.VALID,
            computedEntry = entry,
            readinessResult = sampleReadiness(entry),
            savedEntryId = entry.id,
            isSaved = true,
            isAutoSaved = isAutoSaved,
            showMorningCheckOnStartScreen = true,
            enableMorningSleepAndWellness = enableWellness,
            enableSleepDurationAndQuality = enableWellness,
            enableMorningEnergy = enableWellness
        )
    }

    private fun sampleCompletedUnsavedHighArtifactState(enableWellness: Boolean): MorningHrvUiState {
        val entry = sampleEntry().copy(id = 0L, artifactRatePct = 8.4)
        return MorningHrvUiState(
            phase = MorningHrvPhase.COMPLETED,
            currentHeartRateBpm = 56,
            artifactRatePct = 8.4,
            highArtifactWarning = true,
            signalQualityStatus = HrvSignalQualityStatus.HIGH_ARTIFACTS,
            computedEntry = entry,
            readinessResult = sampleReadiness(entry),
            savedEntryId = null,
            isSaved = false,
            isAutoSaved = false,
            showMorningCheckOnStartScreen = true,
            enableMorningSleepAndWellness = enableWellness,
            enableSleepDurationAndQuality = enableWellness,
            enableMorningEnergy = enableWellness
        )
    }
}
