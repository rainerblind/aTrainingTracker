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

package com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs

import android.app.Application
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.tracking.ScreenMode
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Robolectric Compose UI tests verifying Back navigation inside [TrackingTabsScreen]:
 * - AC1: Non-control tracking tabs (`currentPage != 0`) navigate back to Control tab (`page 0`).
 * - AC2: Control tab (`currentPage == 0`) falls through to root `moveTaskToBack(true)` (`REQ-TRK-059.8`).
 * - AC3: Child overlays, Navigation Drawer, `CONFIGURATION`, and `PREVIEW` intercept Back first.
 *
 * Ref: `REQ-TRK-059.13`, `TST-TRK-059.13` (`ATT-9929`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TrackingTabsBackNavigationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class HarnessState(
        initialPage: Int = 0,
        initialMode: ScreenMode = ScreenMode.TRACKING,
        initialDrawerOpen: Boolean = false,
        initialChildOverlayOpen: Boolean = false
    ) {
        var currentPage by mutableIntStateOf(initialPage)
        var screenMode by mutableStateOf(initialMode)
        var isDrawerOpen by mutableStateOf(initialDrawerOpen)
        var isChildOverlayOpen by mutableStateOf(initialChildOverlayOpen)
        var moveTaskToBackCount by mutableIntStateOf(0)
        var backToPreviewCount by mutableIntStateOf(0)
        var exitConfigurationCount by mutableIntStateOf(0)
    }

    private fun setUpBackNavigationHost(state: HarnessState): OnBackPressedDispatcher {
        val dispatcher = OnBackPressedDispatcher()
        composeRule.setContent {
            val lifecycle = LocalLifecycleOwner.current.lifecycle
            val backOwner = object : OnBackPressedDispatcherOwner {
                override val onBackPressedDispatcher: OnBackPressedDispatcher = dispatcher
                override val lifecycle: Lifecycle = lifecycle
            }
            ATrainingTrackerTheme {
                CompositionLocalProvider(
                    LocalOnBackPressedDispatcherOwner provides backOwner
                ) {
                    TrackingBackHarness(state = state)
                }
            }
        }
        composeRule.waitForIdle()
        return dispatcher
    }

    @Composable
    private fun TrackingBackHarness(state: HarnessState) {
        // Mirrors ATrainingTrackerApp Layer 3 (composed first -> evaluated last)
        BackHandler(enabled = !state.isDrawerOpen) {
            state.moveTaskToBackCount++
        }

        // Mirrors ATrainingTrackerApp Layer 1 dynamic Drawer BackHandler
        if (state.isDrawerOpen) {
            BackHandler {
                state.isDrawerOpen = false
            }
        }

        val pagerState = rememberPagerState(
            initialPage = state.currentPage,
            pageCount = { 3 }
        )
        val scope = rememberCoroutineScope()
        LaunchedEffect(pagerState.currentPage) {
            state.currentPage = pagerState.currentPage
        }

        TrackingTabsBackHandlers(
            screenMode = state.screenMode,
            currentPage = pagerState.currentPage,
            onBackToPreview = {
                state.backToPreviewCount++
                state.screenMode = ScreenMode.PREVIEW
            },
            onExitConfiguration = {
                state.exitConfigurationCount++
                state.screenMode = ScreenMode.TRACKING
            },
            onNavigateToControlTab = {
                scope.launch {
                    pagerState.animateScrollToPage(0)
                }
            }
        )

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            Box(modifier = Modifier.fillMaxSize()) {
                Text(text = if (page == 0) "Control Tab" else "Data Tab $page")
                // Mirrors child overlay (e.g. MapScreenWithTrack peekSelection) deeper in composition
                if (page == 2 && state.isChildOverlayOpen) {
                    BackHandler {
                        state.isChildOverlayOpen = false
                    }
                    Text(text = "Child Peek Overlay")
                }
            }
        }
    }

    private fun pressBack(dispatcher: OnBackPressedDispatcher) {
        composeRule.runOnUiThread {
            dispatcher.onBackPressed()
        }
        composeRule.waitForIdle()
    }

    @Test
    @Tst("TST-TRK-059.13")
    fun testBackFromNonControlTab_returnsToControlTabAndStaysForeground() {
        val state = HarnessState(initialPage = 2, initialMode = ScreenMode.TRACKING)
        val dispatcher = setUpBackNavigationHost(state)

        composeRule.onNodeWithText("Data Tab 2").assertIsDisplayed()
        assertEquals(2, state.currentPage)

        pressBack(dispatcher)

        composeRule.onNodeWithText("Control Tab").assertIsDisplayed()
        assertEquals(0, state.currentPage)
        assertEquals(0, state.moveTaskToBackCount)
    }

    @Test
    @Tst("TST-TRK-059.13")
    fun testBackFromControlTabPage0_fallsThroughToMoveTaskToBack() {
        val state = HarnessState(initialPage = 1, initialMode = ScreenMode.TRACKING)
        val dispatcher = setUpBackNavigationHost(state)

        // First Back returns from Tab 1 to Control Tab (page 0)
        pressBack(dispatcher)
        assertEquals(0, state.currentPage)
        assertEquals(0, state.moveTaskToBackCount)

        // Second Back on page 0 falls through to Layer 3 moveTaskToBack(true)
        pressBack(dispatcher)
        assertEquals(0, state.currentPage)
        assertEquals(1, state.moveTaskToBackCount)
    }

    @Test
    @Tst("TST-TRK-059.13")
    fun testBackPrecedence_configurationAndPreviewModesInterceptFirst() {
        val state = HarnessState(initialPage = 1, initialMode = ScreenMode.CONFIGURATION)
        val dispatcher = setUpBackNavigationHost(state)

        pressBack(dispatcher)
        assertEquals(ScreenMode.PREVIEW, state.screenMode)
        assertEquals(1, state.backToPreviewCount)
        assertEquals(1, state.currentPage)
        assertEquals(0, state.moveTaskToBackCount)

        pressBack(dispatcher)
        assertEquals(ScreenMode.TRACKING, state.screenMode)
        assertEquals(1, state.exitConfigurationCount)
        assertEquals(1, state.currentPage)
        assertEquals(0, state.moveTaskToBackCount)

        // Once back in TRACKING on page 1, Back navigates to page 0
        pressBack(dispatcher)
        assertEquals(0, state.currentPage)
        assertEquals(0, state.moveTaskToBackCount)
    }

    @Test
    @Tst("TST-TRK-059.13")
    fun testBackPrecedence_drawerAndChildOverlayInterceptBeforeTabReturn() {
        val state = HarnessState(initialPage = 2, initialMode = ScreenMode.TRACKING)
        val dispatcher = setUpBackNavigationHost(state)

        // Open child overlay inside page 2 (simulates MapScreenWithTrack peekSelection)
        composeRule.runOnUiThread {
            state.isChildOverlayOpen = true
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Child Peek Overlay").assertIsDisplayed()

        // First Back closes child overlay without jumping to tab 0
        pressBack(dispatcher)
        assertFalse(state.isChildOverlayOpen)
        assertEquals(2, state.currentPage)
        assertEquals(0, state.moveTaskToBackCount)

        // Open Navigation Drawer dynamically
        composeRule.runOnUiThread {
            state.isDrawerOpen = true
        }
        composeRule.waitForIdle()

        // Back closes Drawer without jumping to tab 0 or backgrounding
        pressBack(dispatcher)
        assertFalse(state.isDrawerOpen)
        assertEquals(2, state.currentPage)
        assertEquals(0, state.moveTaskToBackCount)

        // Next Back returns from tab 2 to Control tab (page 0)
        pressBack(dispatcher)
        assertEquals(0, state.currentPage)
        assertEquals(0, state.moveTaskToBackCount)
    }
}
