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

package com.atrainingtracker.trainingtracker.ui.dialogs

import android.app.Activity
import com.atrainingtracker.trainingtracker.testing.Tst
import com.google.android.gms.tasks.OnCompleteListener
import com.google.android.gms.tasks.Task
import com.google.android.play.core.review.ReviewInfo
import com.google.android.play.core.review.ReviewManager
import com.google.android.play.core.review.ReviewManagerFactory
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Behavioral unit tests for Play-flavor [PlayInAppReviewLauncher] (`REQ-BLD-004.3`, `TST-BLD-004.3`).
 */
class PlayInAppReviewLauncherTest {

    @After
    fun tearDown() {
        PlayInAppReviewLauncher.reviewManagerFactory = { activity -> ReviewManagerFactory.create(activity) }
        PlayInAppReviewLauncher.clockMillisProvider = { System.currentTimeMillis() }
    }

    @Tst("TST-BLD-004.3")
    @Test
    fun launch_rapidReviewFlowCompletionInvokesFallback_tstBld004_3() {
        val activity = mockk<Activity> {
            every { isFinishing } returns false
            every { isDestroyed } returns false
        }
        val reviewInfo = mockk<ReviewInfo>()
        val requestListener = slot<OnCompleteListener<ReviewInfo>>()
        val flowListener = slot<OnCompleteListener<Void>>()
        val requestTask = mockk<Task<ReviewInfo>> {
            every { isSuccessful } returns true
            every { result } returns reviewInfo
            every { addOnCompleteListener(capture(requestListener)) } returns this
        }
        val flowTask = mockk<Task<Void>> {
            every { addOnCompleteListener(capture(flowListener)) } returns this
        }
        val manager = mockk<ReviewManager> {
            every { requestReviewFlow() } returns requestTask
            every { launchReviewFlow(activity, reviewInfo) } returns flowTask
        }
        var nowMs = 1_000L
        PlayInAppReviewLauncher.reviewManagerFactory = { manager }
        PlayInAppReviewLauncher.clockMillisProvider = { nowMs }

        var fallbackCount = 0
        val started = PlayInAppReviewLauncher.launch(activity) { fallbackCount++ }
        assertTrue(started)

        requestListener.captured.onComplete(requestTask)
        nowMs += PlayInAppReviewLauncher.IN_APP_REVIEW_FALLBACK_THRESHOLD_MS - 1L
        flowListener.captured.onComplete(flowTask)
        assertEquals(1, fallbackCount)
    }

    @Tst("TST-BLD-004.3")
    @Test
    fun launch_normalReviewFlowDurationSkipsFallback_tstBld004_3() {
        val activity = mockk<Activity> {
            every { isFinishing } returns false
            every { isDestroyed } returns false
        }
        val reviewInfo = mockk<ReviewInfo>()
        val requestListener = slot<OnCompleteListener<ReviewInfo>>()
        val flowListener = slot<OnCompleteListener<Void>>()
        val requestTask = mockk<Task<ReviewInfo>> {
            every { isSuccessful } returns true
            every { result } returns reviewInfo
            every { addOnCompleteListener(capture(requestListener)) } returns this
        }
        val flowTask = mockk<Task<Void>> {
            every { addOnCompleteListener(capture(flowListener)) } returns this
        }
        val manager = mockk<ReviewManager> {
            every { requestReviewFlow() } returns requestTask
            every { launchReviewFlow(activity, reviewInfo) } returns flowTask
        }
        var nowMs = 5_000L
        PlayInAppReviewLauncher.reviewManagerFactory = { manager }
        PlayInAppReviewLauncher.clockMillisProvider = { nowMs }

        var fallbackCount = 0
        assertTrue(PlayInAppReviewLauncher.launch(activity) { fallbackCount++ })
        requestListener.captured.onComplete(requestTask)
        nowMs += PlayInAppReviewLauncher.IN_APP_REVIEW_FALLBACK_THRESHOLD_MS
        flowListener.captured.onComplete(flowTask)
        assertEquals(0, fallbackCount)
    }

    @Tst("TST-BLD-004.3")
    @Test
    fun launch_failedRequestOrExceptionFallsBackSafely_tstBld004_3() {
        val activity = mockk<Activity> {
            every { isFinishing } returns false
            every { isDestroyed } returns false
        }
        val requestListener = slot<OnCompleteListener<ReviewInfo>>()
        val failedTask = mockk<Task<ReviewInfo>> {
            every { isSuccessful } returns false
            every { addOnCompleteListener(capture(requestListener)) } returns this
        }
        val manager = mockk<ReviewManager> {
            every { requestReviewFlow() } returns failedTask
        }
        PlayInAppReviewLauncher.reviewManagerFactory = { manager }
        var fallbackCount = 0
        assertTrue(PlayInAppReviewLauncher.launch(activity) { fallbackCount++ })
        requestListener.captured.onComplete(failedTask)
        assertEquals(1, fallbackCount)

        PlayInAppReviewLauncher.reviewManagerFactory = { throw IllegalStateException("Play Core unavailable") }
        assertFalse(PlayInAppReviewLauncher.launch(activity) { fallbackCount++ })
    }

    @Tst("TST-STB-056.3")
    @Test
    fun launch_abortsWithoutLaunchingReviewOrFallbackWhenActivityFinishingOrDestroyed_tstStb056_3() {
        // 1. Synchronous guard: finishing or destroyed before requestReviewFlow()
        val finishingActivity = mockk<Activity> {
            every { isFinishing } returns true
            every { isDestroyed } returns false
        }
        val destroyedActivity = mockk<Activity> {
            every { isFinishing } returns false
            every { isDestroyed } returns true
        }
        var factoryCalls = 0
        PlayInAppReviewLauncher.reviewManagerFactory = {
            factoryCalls++
            mockk(relaxed = true)
        }
        var fallbackCount = 0
        assertFalse(PlayInAppReviewLauncher.launch(finishingActivity) { fallbackCount++ })
        assertFalse(PlayInAppReviewLauncher.launch(destroyedActivity) { fallbackCount++ })
        assertEquals(0, factoryCalls)
        assertEquals(0, fallbackCount)

        // 2. Async guard: Activity finishes while requestReviewFlow() is in flight
        var isFinishingState = false
        var isDestroyedState = false
        val asyncActivity = mockk<Activity> {
            every { isFinishing } answers { isFinishingState }
            every { isDestroyed } answers { isDestroyedState }
        }
        val reviewInfo = mockk<ReviewInfo>()
        val requestListener = slot<OnCompleteListener<ReviewInfo>>()
        val requestTask = mockk<Task<ReviewInfo>> {
            every { isSuccessful } returns true
            every { result } returns reviewInfo
            every { addOnCompleteListener(capture(requestListener)) } returns this
        }
        val manager = mockk<ReviewManager> {
            every { requestReviewFlow() } returns requestTask
        }
        PlayInAppReviewLauncher.reviewManagerFactory = { manager }

        assertTrue(PlayInAppReviewLauncher.launch(asyncActivity) { fallbackCount++ })
        isFinishingState = true
        requestListener.captured.onComplete(requestTask)
        verify(exactly = 0) { manager.launchReviewFlow(any(), any()) }
        assertEquals(0, fallbackCount)

        // 3. Async guard: Activity destroyed before flow completion listener fires
        isFinishingState = false
        val flowListener = slot<OnCompleteListener<Void>>()
        val flowTask = mockk<Task<Void>> {
            every { addOnCompleteListener(capture(flowListener)) } returns this
        }
        every { manager.launchReviewFlow(asyncActivity, reviewInfo) } returns flowTask
        var nowMs = 1_000L
        PlayInAppReviewLauncher.clockMillisProvider = { nowMs }

        assertTrue(PlayInAppReviewLauncher.launch(asyncActivity) { fallbackCount++ })
        requestListener.captured.onComplete(requestTask)
        isDestroyedState = true
        nowMs += 10L
        flowListener.captured.onComplete(flowTask)
        assertEquals(0, fallbackCount)
    }

    @Tst("TST-STB-056.3")
    @Test
    fun launch_propagatesFatalJvmError_tstStb056_3() {
        val activity = mockk<Activity> {
            every { isFinishing } returns false
            every { isDestroyed } returns false
        }
        PlayInAppReviewLauncher.reviewManagerFactory = { throw AssertionError("fatal error") }
        var errorPropagated = false
        try {
            PlayInAppReviewLauncher.launch(activity) {}
        } catch (_: AssertionError) {
            errorPropagated = true
        }
        assertTrue("Fatal JVM Error must not be swallowed", errorPropagated)
    }
}
