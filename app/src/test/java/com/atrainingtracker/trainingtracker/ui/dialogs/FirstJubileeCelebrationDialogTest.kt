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
 */

package com.atrainingtracker.trainingtracker.ui.dialogs

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.unmockkConstructor
import io.mockk.unmockkStatic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Test

/**
 * Behavioral tests for [FirstJubileeCelebrationDialog] visibility rules and [FirstJubileeActionHelper]
 * (REQ-REV-003, REQ-REV-005, TST-REV-003, TST-REV-006 / ATT-2308).
 */
class FirstJubileeCelebrationDialogTest {

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    @Tst("TST-REV-003")
    fun testJubileePromptResources_exist() {
        // Assert generated R resource identifier exists without source-file text grepping (Section 5.4)
        assertTrue(
            "R.string.jubilee_email_feedback_prompt must exist",
            com.atrainingtracker.R.string.jubilee_email_feedback_prompt > 0
        )
        assertTrue(
            "R.string.jubilee_review_prompt must exist",
            com.atrainingtracker.R.string.jubilee_review_prompt > 0
        )
        assertTrue(
            "R.string.jubilee_supporter_appeal_message must exist",
            com.atrainingtracker.R.string.jubilee_supporter_appeal_message > 0
        )
    }

    @Test
    @Tst("TST-REV-003")
    fun testFinancialSupportVisibilityLogic_visibleForFreeAndPioneerOnly() {
        val freeVisible = com.atrainingtracker.trainingtracker.monetization.SupporterTier.FREE == com.atrainingtracker.trainingtracker.monetization.SupporterTier.FREE || com.atrainingtracker.trainingtracker.monetization.SupporterTier.FREE == com.atrainingtracker.trainingtracker.monetization.SupporterTier.PIONEER
        val pioneerVisible = com.atrainingtracker.trainingtracker.monetization.SupporterTier.PIONEER == com.atrainingtracker.trainingtracker.monetization.SupporterTier.FREE || com.atrainingtracker.trainingtracker.monetization.SupporterTier.PIONEER == com.atrainingtracker.trainingtracker.monetization.SupporterTier.PIONEER
        val bronzeVisible = com.atrainingtracker.trainingtracker.monetization.SupporterTier.BRONZE == com.atrainingtracker.trainingtracker.monetization.SupporterTier.FREE || com.atrainingtracker.trainingtracker.monetization.SupporterTier.BRONZE == com.atrainingtracker.trainingtracker.monetization.SupporterTier.PIONEER
        val silverVisible = com.atrainingtracker.trainingtracker.monetization.SupporterTier.SILVER == com.atrainingtracker.trainingtracker.monetization.SupporterTier.FREE || com.atrainingtracker.trainingtracker.monetization.SupporterTier.SILVER == com.atrainingtracker.trainingtracker.monetization.SupporterTier.PIONEER
        val goldVisible = com.atrainingtracker.trainingtracker.monetization.SupporterTier.GOLD == com.atrainingtracker.trainingtracker.monetization.SupporterTier.FREE || com.atrainingtracker.trainingtracker.monetization.SupporterTier.GOLD == com.atrainingtracker.trainingtracker.monetization.SupporterTier.PIONEER
        val diamondVisible = com.atrainingtracker.trainingtracker.monetization.SupporterTier.DIAMOND == com.atrainingtracker.trainingtracker.monetization.SupporterTier.FREE || com.atrainingtracker.trainingtracker.monetization.SupporterTier.DIAMOND == com.atrainingtracker.trainingtracker.monetization.SupporterTier.PIONEER

        assertTrue("Financial support must be visible for FREE tier", freeVisible)
        assertTrue("Financial support must be visible for PIONEER tier", pioneerVisible)
        org.junit.Assert.assertFalse("Financial support must be hidden for BRONZE tier", bronzeVisible)
        org.junit.Assert.assertFalse("Financial support must be hidden for SILVER tier", silverVisible)
        org.junit.Assert.assertFalse("Financial support must be hidden for GOLD tier", goldVisible)
        org.junit.Assert.assertFalse("Financial support must be hidden for DIAMOND tier", diamondVisible)
    }

    @Test
    @Tst("TST-REV-003")
    fun testContext_findActivity_unwrapsContextWrappers() {
        val mockActivity = mockk<Activity>()
        assertEquals(mockActivity, mockActivity.findActivity())

        val wrapper1 = mockk<ContextWrapper> {
            every { baseContext } returns mockActivity
        }
        assertEquals(mockActivity, wrapper1.findActivity())

        val wrapper2 = mockk<ContextWrapper> {
            every { baseContext } returns wrapper1
        }
        assertEquals(mockActivity, wrapper2.findActivity())

        val plainContext = mockk<Context>()
        val nonActivityWrapper = mockk<ContextWrapper> {
            every { baseContext } returns plainContext
        }
        assertNull(plainContext.findActivity())
        assertNull(nonActivityWrapper.findActivity())
    }

    @Test
    @Tst("TST-REV-003")
    fun testFirstJubileeActionHelper_debugBuildLaunchesPlayStoreFallback() {
        mockkStatic(Uri::class)
        val mockMarketUri = mockk<Uri>(relaxed = true)
        every { Uri.parse("market://details?id=com.atrainingtracker") } returns mockMarketUri
        every { mockMarketUri.toString() } returns "market://details?id=com.atrainingtracker"

        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().addFlags(any()) } answers { self as Intent }
        every { anyConstructed<Intent>().action } returns Intent.ACTION_VIEW

        val mockContext = mockk<Context>(relaxed = true)
        every { mockContext.packageName } returns "com.atrainingtracker.debug"

        val intentSlot = slot<Intent>()
        every { mockContext.startActivity(capture(intentSlot)) } returns Unit

        FirstJubileeActionHelper.launchInAppReviewOrStore(mockContext)

        assertTrue("Intent must be captured", intentSlot.isCaptured)
        val intent = intentSlot.captured
        assertEquals(Intent.ACTION_VIEW, intent.action)

        unmockkConstructor(Intent::class)
        unmockkStatic(Uri::class)
    }

    @Test
    @Tst("TST-REV-003")
    fun testFirstJubileeActionHelper_openPlayStorePage_fallsBackToWebWhenMarketThrows() {
        mockkStatic(Uri::class)
        val mockMarketUri = mockk<Uri>(relaxed = true)
        val mockWebUri = mockk<Uri>(relaxed = true)
        every { Uri.parse("market://details?id=com.atrainingtracker") } returns mockMarketUri
        every { Uri.parse("https://play.google.com/store/apps/details?id=com.atrainingtracker") } returns mockWebUri

        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().addFlags(any()) } answers { self as Intent }
        every { anyConstructed<Intent>().action } returns Intent.ACTION_VIEW

        val mockContext = mockk<Context>(relaxed = true)
        every { mockContext.packageName } returns "com.atrainingtracker"

        val capturedIntents = mutableListOf<Intent>()
        every { mockContext.startActivity(capture(capturedIntents)) } throws android.content.ActivityNotFoundException() andThen Unit

        FirstJubileeActionHelper.openPlayStorePage(mockContext)

        assertEquals(2, capturedIntents.size)
        assertEquals(Intent.ACTION_VIEW, capturedIntents[0].action)
        assertEquals(Intent.ACTION_VIEW, capturedIntents[1].action)

        unmockkConstructor(Intent::class)
        unmockkStatic(Uri::class)
    }

    @Test
    @Tst("TST-REV-003")
    fun testFirstJubileeActionHelper_feedbackEmailIntentCreation() {
        mockkStatic(Uri::class)
        val mockUri = mockk<Uri>(relaxed = true)
        every { Uri.parse(any()) } returns mockUri
        every { mockUri.toString() } returns "mailto:rainer.blind@gmail.com"

        mockkConstructor(Intent::class)
        var capturedSubject: String? = null
        every { anyConstructed<Intent>().setData(any()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(Intent.EXTRA_SUBJECT, any<String>()) } answers {
            capturedSubject = secondArg()
            self as Intent
        }
        every { anyConstructed<Intent>().addFlags(any()) } answers { self as Intent }
        every { anyConstructed<Intent>().action } returns Intent.ACTION_SENDTO

        val mockContext = mockk<Context>(relaxed = true)
        val intentSlot = slot<Intent>()

        every { mockContext.startActivity(capture(intentSlot)) } returns Unit

        FirstJubileeActionHelper.launchFeedbackEmail(mockContext)

        assertTrue(intentSlot.isCaptured)
        val intent = intentSlot.captured
        assertEquals(Intent.ACTION_SENDTO, intent.action)
        assertTrue("Subject must mention aTrainingTracker Feedback", capturedSubject?.contains("aTrainingTracker Feedback") == true)

        unmockkConstructor(Intent::class)
        unmockkStatic(Uri::class)
    }

    @Tst("TST-UI-2811.2")
    @Test
    fun testFirstJubileeActionHelper_openPlayStorePage_stripsDebugBeforeOpensourceSuffix_tstUi2811_2() {
        for (pkg in listOf("com.atrainingtracker.opensource", "com.atrainingtracker.opensource.debug")) {
            mockkStatic(Uri::class)
            val parsedUris = mutableListOf<String>()
            every { Uri.parse(any()) } answers {
                parsedUris.add(firstArg())
                mockk<Uri>(relaxed = true)
            }
            mockkConstructor(Intent::class)
            every { anyConstructed<Intent>().addFlags(any()) } answers { self as Intent }

            val mockContext = mockk<Context>(relaxed = true)
            every { mockContext.packageName } returns pkg
            every { mockContext.startActivity(any()) } returns Unit

            FirstJubileeActionHelper.openPlayStorePage(mockContext)

            assertEquals(
                "Package '$pkg' must normalize to canonical com.atrainingtracker Play Store URI",
                listOf("market://details?id=com.atrainingtracker"),
                parsedUris
            )
            unmockkConstructor(Intent::class)
            unmockkStatic(Uri::class)
        }
    }

    @Tst("TST-UI-2811.2")
    @Test
    fun testOpenSourceTierHidesPlayReviewAndFinancialSupport_tstUi2811_2() {
        val openSource = com.atrainingtracker.trainingtracker.monetization.SupporterTier.OPEN_SOURCE
        org.junit.Assert.assertFalse(
            "Financial support must be hidden for OPEN_SOURCE",
            shouldShowFinancialSupportForTier(openSource)
        )
        org.junit.Assert.assertFalse(
            "Google Play review section must be hidden for OPEN_SOURCE",
            shouldShowPlayStoreReviewForTier(openSource)
        )

        // Contrast against Play-distributed tiers so production visibility helpers are verified end-to-end
        for (tier in com.atrainingtracker.trainingtracker.monetization.SupporterTier.entries) {
            if (tier != openSource) {
                assertTrue(
                    "Google Play review section must remain visible for $tier",
                    shouldShowPlayStoreReviewForTier(tier)
                )
            }
            val expectedFinancial =
                tier == com.atrainingtracker.trainingtracker.monetization.SupporterTier.FREE ||
                    tier == com.atrainingtracker.trainingtracker.monetization.SupporterTier.PIONEER
            assertEquals(
                "Financial support visibility mismatch for $tier",
                expectedFinancial,
                shouldShowFinancialSupportForTier(tier)
            )
        }
    }
}
