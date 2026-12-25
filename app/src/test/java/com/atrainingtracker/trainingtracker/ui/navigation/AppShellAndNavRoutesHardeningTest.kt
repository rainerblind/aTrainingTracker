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

package com.atrainingtracker.trainingtracker.ui.navigation

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.dialogs.FirstJubileeActionHelper
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/**
 * Unit tests verifying App Shell Jubilee non-cancellable persistence, guarded Play Store fallback,
 * RFC 3986 NavRoutes query encoding, drawer mappings, and dying-Activity review guards
 * (`REQ-STB-056.2`, `REQ-STB-056.3`, `TST-STB-056.2`, `TST-STB-056.3`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppShellAndNavRoutesHardeningTest {

    @Tst("TST-STB-056.2")
    @Test
    fun persistFirstJubileeDismissal_completesInNonCancellableAndSurvivesIoError_tstStb056_2() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val parentJob = Job()
        val parentScope = CoroutineScope(parentJob + dispatcher)
        val writeStarted = CompletableDeferred<Unit>()
        val allowWriteComplete = CompletableDeferred<Unit>()
        var persistedValue: Boolean? = null

        val mockDataStore = mockk<SettingsDataStore>()
        coEvery { mockDataStore.setHasShownFirstJubileePrompt(true) } coAnswers {
            writeStarted.complete(Unit)
            allowWriteComplete.await()
            persistedValue = true
        }

        persistFirstJubileeDismissal(parentScope, mockDataStore)
        testScheduler.runCurrent()
        assertTrue("DataStore write should start", writeStarted.isCompleted)

        // Cancel the parent scope mid-flight; NonCancellable must keep the write alive until completion
        parentScope.cancel()
        allowWriteComplete.complete(Unit)
        advanceUntilIdle()

        assertEquals(true, persistedValue)
        coVerify(exactly = 1) { mockDataStore.setHasShownFirstJubileePrompt(true) }

        // IOException during persistence must be caught safely without crashing the scope
        val failingScope = CoroutineScope(Job() + dispatcher)
        val failingStore = mockk<SettingsDataStore>()
        coEvery { failingStore.setHasShownFirstJubileePrompt(true) } throws IOException("disk full")
        persistFirstJubileeDismissal(failingScope, failingStore)
        advanceUntilIdle()
        coVerify(exactly = 1) { failingStore.setHasShownFirstJubileePrompt(true) }
    }

    @Tst("TST-STB-056.2")
    @Test
    fun launchPlayStorePackageSafely_triesMarketThenWebAndSurvivesDualActivityNotFound_tstStb056_2() {
        val startedUris = mutableListOf<String>()
        val mockContext = mockk<Context>()
        every { mockContext.startActivity(any()) } answers {
            val intent = firstArg<Intent>()
            startedUris.add(intent.dataString.orEmpty())
            throw ActivityNotFoundException("no handler")
        }

        // Must NOT throw even when both market:// and https:// fail
        launchPlayStorePackageSafely(mockContext, "com.dsi.ant.service.socket")

        assertEquals(
            listOf(
                "market://details?id=com.dsi.ant.service.socket",
                "https://play.google.com/store/apps/details?id=com.dsi.ant.service.socket"
            ),
            startedUris
        )
    }

    @Tst("TST-STB-056.3")
    @Test
    fun navRoutes_percentEncodesQueryParamsAndMapsSportingJourneyAndHrvTest_tstStb056_3() {
        assertEquals(
            "supporter?planId=gold%26pushed%3Dfalse%3Fa%3D1%23x%2Fy%20z&pushed=true",
            NavRoutes.supporter("gold&pushed=false?a=1#x/y z", pushed = true)
        )
        assertEquals(
            "training_zones?initialTab=2&promptReason=hr%26tab%3D0%3Ffoo%20bar%2Fbaz%23q&pushed=true",
            NavRoutes.trainingZones(initialTab = 2, promptReason = "hr&tab=0?foo bar/baz#q", pushed = true)
        )
        assertEquals(
            "athlete_profile?tab=hrv%26tab%3D1%20x",
            NavRoutes.athleteProfile("hrv&tab=1 x")
        )
        assertEquals("athlete_profile?tab=hrv", NavRoutes.athleteProfile("hrv"))

        assertEquals(R.id.drawer_periods, NavRoutes.toDrawerItemId(NavRoutes.SPORTING_JOURNEY))
        assertEquals(R.id.drawer_periods, NavRoutes.toDrawerItemId(NavRoutes.sportingJourney(pushed = true)))
        assertEquals(R.id.drawer_training_zones, NavRoutes.toDrawerItemId(NavRoutes.HRV_TEST))
    }

    @Tst("TST-STB-056.3")
    @Test
    fun firstJubileeActionHelper_abortsBeforeStoreFallbackWhenActivityFinishingOrDestroyed_tstStb056_3() {
        val finishingActivity = mockk<Activity>(relaxed = true) {
            every { isFinishing } returns true
            every { isDestroyed } returns false
        }
        val destroyedActivity = mockk<Activity>(relaxed = true) {
            every { isFinishing } returns false
            every { isDestroyed } returns true
        }

        FirstJubileeActionHelper.launchInAppReviewOrStore(finishingActivity)
        FirstJubileeActionHelper.launchInAppReviewOrStore(destroyedActivity)

        verify(exactly = 0) { finishingActivity.startActivity(any()) }
        verify(exactly = 0) { destroyedActivity.startActivity(any()) }
    }
}
