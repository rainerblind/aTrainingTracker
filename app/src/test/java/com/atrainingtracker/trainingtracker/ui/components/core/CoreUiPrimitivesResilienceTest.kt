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

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.view.ContextThemeWrapper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.onboarding.permission.openAppPermissionSettings
import com.atrainingtracker.trainingtracker.ui.onboarding.permission.shouldShowPermissionRationaleSafe
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.util.CollapsingAppBarNestedScrollConnection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI & unit resilience tests for G-09b primitives: [FastScrollbar],
 * [SplitPaneDivider]/[SplitPaneMath], [CollapsingAppBarNestedScrollConnection], and
 * `BackgroundReliabilityPromptCard` activity unwrapping
 * (REQ-UI-2816.4 / TST-UI-2816.4 / ATT-10260).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class CoreUiPrimitivesResilienceTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-2816.4")
    fun fastScrollbar_normalizedProgressReachesOneAtBottomAndLegacySignaturePreserved() {
        assertEquals(0f, calculateNormalizedScrollProgress(0, 0, 100, 5, 20, true), 1e-4f)
        assertEquals(0.5f, calculateNormalizedScrollProgress(7, 50, 100, 5, 20, true), 1e-4f)
        assertEquals(1f, calculateNormalizedScrollProgress(15, 0, 100, 5, 20, false), 1e-4f)
        assertEquals(0f, calculateNormalizedScrollProgress(0, 0, 100, 20, 20, false), 1e-4f)
        // Legacy 4-arg formula backwards compatibility
        assertEquals(0.5f, calculateScrollProgress(5, 0, 200, 10), 1e-4f)
    }

    @Test
    @Tst("TST-UI-2816.4")
    fun fastScrollbar_recoversAfterTransientTrackHeightShrink() {
        var containerHeightDp by mutableStateOf(400.dp)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Surface {
                    val listState = rememberLazyListState()
                    Box(modifier = Modifier.height(containerHeightDp)) {
                        FastScrollableBox(
                            state = listState,
                            modifier = Modifier.fillMaxSize().testTag("fast_scroll_host")
                        ) {
                            LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                                items(40) { index ->
                                    Text("Item $index", modifier = Modifier.height(48.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fast_scroll_host").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fast_scrollbar_thumb").assertIsDisplayed()

        // Shrink below thumbHeightDp (48.dp) so trackHeightPx < thumbHeightPx -> thumb unmounts
        containerHeightDp = 24.dp
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fast_scrollbar_thumb").assertDoesNotExist()

        // Restore height -> outer Box measurement recovers and inner scrollbar thumb reappears
        containerHeightDp = 400.dp
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fast_scrollbar_thumb").assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-2816.4")
    fun splitPaneMath_guardsZeroNegativeAndNaNInputsAndDividerUsesLatestOnReset() {
        assertEquals(1f, SplitPaneMath.calculateAvailableHeight(Float.NaN, 24f), 1e-4f)
        assertEquals(0.05f, SplitPaneMath.calculateMinFraction(120f, 0f), 1e-4f)
        assertEquals(0.05f, SplitPaneMath.calculateMinFraction(120f, -50f), 1e-4f)
        assertEquals(0.95f, SplitPaneMath.calculateMaxFraction(160f, 0f, 0.2f), 1e-4f)
        assertEquals(0.5f, SplitPaneMath.updateFraction(0.5f, 100f, 0f, 0.2f, 0.8f), 1e-4f)
        assertEquals(0.5f, SplitPaneMath.updateFraction(0.5f, Float.NaN, 1000f, 0.2f, 0.8f), 1e-4f)
        // Inverted min/max bounds must not throw IllegalArgumentException
        val safeInverted = SplitPaneMath.updateFraction(0.5f, 10f, 1000f, minFraction = 0.8f, maxFraction = 0.2f)
        assertTrue(safeInverted.isFinite() && safeInverted in 0.05f..0.95f)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val desc = context.getString(R.string.map_splitter_content_description)
        var resetGeneration by mutableIntStateOf(1)
        var observedResetGen = 0

        composeTestRule.setContent {
            val currentGen = resetGeneration
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Surface {
                    SplitPaneDivider(
                        onDelta = {},
                        onReset = { observedResetGen = currentGen }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Update onReset closure after initial pointerInput(Unit) launch, then double-tap
        resetGeneration = 2
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription(desc).performTouchInput { doubleClick() }
        composeTestRule.waitForIdle()
        assertEquals("Double-tap must invoke updated onReset lambda", 2, observedResetGen)
    }

    @Test
    @Tst("TST-UI-2816.4")
    fun collapsingAppBarNestedScrollConnection_reClampsOffsetWhenMaxHeightShrinksOrNegative() {
        val connection = CollapsingAppBarNestedScrollConnection(initialAppBarMaxHeight = 300)
        connection.onPreScroll(Offset(0f, -300f), NestedScrollSource.UserInput)
        assertEquals(-300, connection.appBarOffset)

        // Shrinking appBarMaxHeight must immediately re-clamp appBarOffset to -120
        connection.appBarMaxHeight = 120
        assertEquals(120, connection.appBarMaxHeight)
        assertEquals(-120, connection.appBarOffset)

        // Negative max height must clamp safely to 0 and reset appBarOffset to 0
        connection.appBarMaxHeight = -50
        assertEquals(0, connection.appBarMaxHeight)
        assertEquals(0, connection.appBarOffset)
    }

    @Test
    @Tst("TST-UI-2816.4")
    fun backgroundReliabilityPromptCard_wrappedActivityContext_unwrapsViaFindActivity() {
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        val wrapped = ContextThemeWrapper(activity, android.R.style.Theme_Material_Light)

        // Wrapped context must not throw and must unwrap activity via findActivity()
        assertFalse(shouldShowPermissionRationaleSafe(wrapped, android.Manifest.permission.ACCESS_FINE_LOCATION))

        // openAppPermissionSettings with wrapped Activity must start directly on Activity WITHOUT NEW_TASK
        openAppPermissionSettings(wrapped)
        val launchedFromActivity = Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull("Wrapped Activity must launch Settings directly on host Activity", launchedFromActivity)
        assertEquals(0, launchedFromActivity.flags and Intent.FLAG_ACTIVITY_NEW_TASK)

        // openAppPermissionSettings with Application context must add FLAG_ACTIVITY_NEW_TASK
        val app = ApplicationProvider.getApplicationContext<Application>()
        openAppPermissionSettings(app)
        val launchedFromApp = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull("Application context must launch Settings intent", launchedFromApp)
        assertTrue(
            "Application context must include FLAG_ACTIVITY_NEW_TASK",
            (launchedFromApp.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0
        )
    }
}
