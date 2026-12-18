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

package com.atrainingtracker.trainingtracker.ui.onboarding.permission

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Behavioral Robolectric Compose UI tests for [PermissionOnboardingContent] verifying that
 * none of the 4 steps duplicate their description paragraph across DE, EN, and all 9 locales,
 * interactive callbacks fire accurately, and verification screenshots render cleanly
 * (REQ-PRI-007 / ATT-10682).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class OnboardingStepDedupTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val supportedLocales = listOf("en", "de", "es", "fr", "it", "ja", "nl", "pl", "pt")

    private fun createLocalizedContext(base: Context, langTag: String): Context {
        val locale = Locale.forLanguageTag(langTag)
        val config = Configuration(base.resources.configuration).apply {
            setLocale(locale)
        }
        return base.createConfigurationContext(config)
    }

    private fun collectRenderedTexts(): List<String> {
        val result = mutableListOf<String>()
        fun visit(node: androidx.compose.ui.semantics.SemanticsNode) {
            node.config.getOrNull(SemanticsProperties.Text)
                ?.joinToString(separator = "") { it.text }
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { result.add(it) }
            node.children.forEach { visit(it) }
        }
        visit(composeTestRule.onRoot(useUnmergedTree = true).fetchSemanticsNode())
        return result
    }

    @Composable
    private fun LocalizedSurface(
        localizedContext: Context,
        darkTheme: Boolean = false,
        content: @Composable () -> Unit
    ) {
        CompositionLocalProvider(
            LocalContext provides localizedContext,
            LocalConfiguration provides localizedContext.resources.configuration
        ) {
            ATrainingTrackerTheme(darkTheme = darkTheme) {
                Surface(modifier = Modifier.fillMaxWidth()) {
                    content()
                }
            }
        }
    }

    @Test
    fun allFourSteps_renderDescriptionExactlyOnce_acrossAll9Locales() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val steps = OnboardingStep.values().toList()
        var activeLocale by mutableStateOf("en")
        var activeStepIndex by mutableIntStateOf(0)

        composeTestRule.setContent {
            val localizedContext = createLocalizedContext(baseContext, activeLocale)
            LocalizedSurface(localizedContext = localizedContext) {
                PermissionOnboardingContent(
                    currentStep = steps[activeStepIndex],
                    totalSteps = steps.size,
                    currentStepIndex = activeStepIndex,
                    isCurrentStepGranted = false,
                    onGrant = {},
                    onContinue = {},
                    onSkipStep = {},
                    onSkipSetup = {}
                )
            }
        }

        for (lang in supportedLocales) {
            val localizedContext = createLocalizedContext(baseContext, lang)
            for ((index, step) in steps.withIndex()) {
                composeTestRule.runOnIdle {
                    activeLocale = lang
                    activeStepIndex = index
                }
                composeTestRule.waitForIdle()

                val expectedTitle = localizedContext.getString(step.titleRes)
                val expectedDesc = localizedContext.getString(step.descRes)

                composeTestRule.onAllNodesWithText(expectedTitle).assertCountEquals(1)
                composeTestRule.onAllNodesWithText(expectedDesc).assertCountEquals(1)

                val renderedTexts = collectRenderedTexts()
                val duplicateTexts = renderedTexts
                    .groupingBy { it }
                    .eachCount()
                    .filterValues { it > 1 }
                assertTrue(
                    "Step $step in locale '$lang' must not duplicate any text paragraph/label, found: $duplicateTexts",
                    duplicateTexts.isEmpty()
                )
            }
        }
    }

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "de-w412dp-h915dp-xhdpi")
    fun germanStep1_rendersLocationDescriptionExactlyOnce() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val expectedTitle = context.getString(R.string.permission_onboarding_location_title)
        val expectedDesc = context.getString(R.string.permission_onboarding_location_desc)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    PermissionOnboardingContent(
                        currentStep = OnboardingStep.LOCATION,
                        totalSteps = 4,
                        currentStepIndex = 0,
                        isCurrentStepGranted = false,
                        onGrant = {},
                        onContinue = {},
                        onSkipStep = {},
                        onSkipSetup = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        assertTrue("Expected German Step 1 title", expectedTitle.contains("Standort"))
        composeTestRule.onNodeWithText(expectedTitle).assertIsDisplayed()
        composeTestRule.onAllNodesWithText(expectedDesc).assertCountEquals(1)
    }

    @Test
    fun interactiveCallbacks_grantContinueFinishSkipStepAndSkipSetup_fireCorrectly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var grantCount = 0
        var continueCount = 0
        var skipStepCount = 0
        var skipSetupCount = 0
        var stepIndex by mutableIntStateOf(0)
        var granted by mutableStateOf(false)
        val steps = OnboardingStep.values().toList()

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    PermissionOnboardingContent(
                        currentStep = steps[stepIndex],
                        totalSteps = steps.size,
                        currentStepIndex = stepIndex,
                        isCurrentStepGranted = granted,
                        onGrant = { grantCount++ },
                        onContinue = { continueCount++ },
                        onSkipStep = { skipStepCount++ },
                        onSkipSetup = { skipSetupCount++ }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.permission_onboarding_grant)).performClick()
        assertEquals(1, grantCount)

        composeTestRule.onNodeWithText(context.getString(R.string.permission_onboarding_skip_step)).performClick()
        assertEquals(1, skipStepCount)

        composeTestRule.onNodeWithText(context.getString(R.string.permission_onboarding_skip_setup)).performClick()
        assertEquals(1, skipSetupCount)

        composeTestRule.runOnIdle { granted = true }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.permission_onboarding_continue)).performClick()
        assertEquals(1, continueCount)

        composeTestRule.runOnIdle {
            stepIndex = steps.lastIndex
            granted = true
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.permission_onboarding_finish)).performClick()
        assertEquals(2, continueCount)
    }

    @Test
    fun captureVerificationScreenshots_deAndEn_lightAndDark() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        var lang by mutableStateOf("de")
        var dark by mutableStateOf(false)
        var step by mutableStateOf(OnboardingStep.LOCATION)
        var stepIndex by mutableIntStateOf(0)

        composeTestRule.setContent {
            val localizedContext = createLocalizedContext(baseContext, lang)
            LocalizedSurface(localizedContext = localizedContext, darkTheme = dark) {
                PermissionOnboardingContent(
                    currentStep = step,
                    totalSteps = 4,
                    currentStepIndex = stepIndex,
                    isCurrentStepGranted = false,
                    onGrant = {},
                    onContinue = {},
                    onSkipStep = {},
                    onSkipSetup = {},
                    modifier = Modifier.testTag("capture_root")
                )
            }
        }

        val variants = listOf(
            Triple("de", false, "att10682_step1_de_light.png"),
            Triple("de", true, "att10682_step1_de_dark.png"),
            Triple("en", false, "att10682_step1_en_light.png"),
            Triple("en", true, "att10682_step1_en_dark.png")
        )
        for ((localeTag, isDark, fileName) in variants) {
            composeTestRule.runOnIdle {
                lang = localeTag
                dark = isDark
                step = OnboardingStep.LOCATION
                stepIndex = 0
            }
            composeTestRule.waitForIdle()
            val bmp = composeTestRule.onNodeWithTag("capture_root").captureToImage().asAndroidBitmap()
            val saved = GoldenScreenshotOutput.saveBitmapPng(
                bitmap = bmp,
                trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10682/screenshots/$fileName",
                updateGolden = false
            )
            assertTrue("Screenshot must exist: ${saved.absolutePath}", saved.exists() && saved.length() > 0L)
        }
    }

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "de-w412dp-h1400dp-xhdpi")
    fun captureVerificationScreenshot_steps2to4_deLight() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val deContext = createLocalizedContext(baseContext, "de")

        composeTestRule.setContent {
            LocalizedSurface(localizedContext = deContext, darkTheme = false) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("steps_2_to_4_gallery"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        OnboardingStep.BLUETOOTH to 1,
                        OnboardingStep.NOTIFICATION to 2,
                        OnboardingStep.BATTERY_OPTIMIZATION to 3
                    ).forEachIndexed { idx, (onboardingStep, stepIdx) ->
                        if (idx > 0) {
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        }
                        PermissionOnboardingContent(
                            currentStep = onboardingStep,
                            totalSteps = 4,
                            currentStepIndex = stepIdx,
                            isCurrentStepGranted = onboardingStep == OnboardingStep.BLUETOOTH,
                            onGrant = {},
                            onContinue = {},
                            onSkipStep = {},
                            onSkipSetup = {}
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val bmp = composeTestRule.onNodeWithTag("steps_2_to_4_gallery").captureToImage().asAndroidBitmap()
        val saved = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10682/screenshots/att10682_steps2to4_de_light.png",
            updateGolden = false
        )
        assertTrue("Gallery screenshot must exist: ${saved.absolutePath}", saved.exists() && saved.length() > 0L)
    }
}
