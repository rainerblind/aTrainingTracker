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

package com.atrainingtracker.trainingtracker.ui.common

import android.app.Application
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Robolectric Compose UI & resilience test suite verifying runtime mitigation
 * against NoClassDefFoundError SelectGesture crashes (TST-UI-302, REQ-UI-342, TST-UI-2828.3).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class ComposeHandwritingResilienceTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-302")
    fun disableComposeStylusHandwriting_updatesFieldAndAllowsTextFieldInput() {
        val result = ComposeHandwritingResilience.disableComposeStylusHandwriting()
        assertTrue("disableComposeStylusHandwriting() should succeed", result)

        val clazz = Class.forName("androidx.compose.foundation.text.handwriting.StylusHandwriting_androidKt")
        val method = clazz.getMethod("isStylusHandwritingSupported")
        val isSupported = method.invoke(null) as Boolean
        assertFalse("isStylusHandwritingSupported() must return false after disable", isSupported)

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    var value by remember { mutableStateOf("") }
                    OutlinedTextField(
                        value = value,
                        onValueChange = { value = it },
                        label = { Text("Workout Note") }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Workout Note").performTextInput("Steady tempo")
        composeTestRule.onNodeWithText("Steady tempo").assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-302")
    fun install_isIdempotentAndDoesNotThrow() {
        ComposeHandwritingResilience.install()
        ComposeHandwritingResilience.install()
        ComposeHandwritingResilience.install()
    }
}
