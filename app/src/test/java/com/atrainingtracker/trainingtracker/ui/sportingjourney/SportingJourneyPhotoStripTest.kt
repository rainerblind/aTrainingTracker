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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Verification suite for [SportingJourneyPhotoThumbnailCache] and [SampledPhotoThumbnail]
 * bitmap reference counting, LRU eviction, disposal safety, and cancellation propagation
 * (`REQ-SPT-010.1`, `TST-SPT-014.1`, `ATT-10269`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class SportingJourneyPhotoStripTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setUp() {
        SportingJourneyPhotoThumbnailCache.resetForTesting()
    }

    @After
    fun tearDown() {
        SportingJourneyPhotoThumbnailCache.resetForTesting()
    }

    @Tst("TST-SPT-014.1")
    @Test
    fun testPhotoThumbnailCache_refCountsEvictsAndPropagatesCancellation_tstSpt014_1() {
        // 1. Bounded LRU eviction: pinned bitmap stays alive across eviction and recycles strictly on release()
        val bmp1 = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888) // 1024 bytes
        val bmp2 = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888) // 1024 bytes
        val bmp3 = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888) // 1024 bytes
        val bmpSize = bmp1.allocationByteCount.coerceAtLeast(1)
        SportingJourneyPhotoThumbnailCache.resetForTesting(limitBytes = bmpSize * 2)

        val entry1 = SportingJourneyPhotoThumbnailCache.putAndAcquire("photo1@160", bmp1)
        val entry2 = SportingJourneyPhotoThumbnailCache.putAndAcquire("photo2@160", bmp2)
        // Release entry2 so it is eligible for immediate recycle when evicted; keep entry1 pinned
        SportingJourneyPhotoThumbnailCache.release(entry2)

        // Adding bmp3 evicts LRU entry1 (pinned!) — must NOT recycle bmp1 while pinned
        val entry3 = SportingJourneyPhotoThumbnailCache.putAndAcquire("photo3@160", bmp3)
        assertFalse("Pinned evicted bitmap must NOT recycle while Compose holds a pin", bmp1.isRecycled)

        // Clearing cache evicts unpinned entry2 immediately and defers entry3 until released
        SportingJourneyPhotoThumbnailCache.clear()
        assertTrue("Unpinned evicted bitmap must recycle on clear()", bmp2.isRecycled)
        assertFalse("Pinned entry3 must stay live until released", bmp3.isRecycled)

        SportingJourneyPhotoThumbnailCache.release(entry1)
        SportingJourneyPhotoThumbnailCache.release(entry3)
        assertTrue("Evicted entry1 must recycle immediately on release()", bmp1.isRecycled)
        assertTrue("Evicted entry3 must recycle immediately on release()", bmp3.isRecycled)

        // 2. Compose lifecycle: scroll-out & scroll-in hits cache (decoder invoked once), screen clear recycles after dispose
        SportingJourneyPhotoThumbnailCache.resetForTesting()
        val decodeCalls = AtomicInteger(0)
        val decodedBitmap = AtomicReference<Bitmap?>(null)
        var showThumbnail by mutableStateOf(true)

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                if (showThumbnail) {
                    SampledPhotoThumbnail(
                        filePath = "/virtual/workout_photo.jpg",
                        contentDescription = "Ride Photo",
                        targetDp = 156.dp,
                        ioDispatcher = Dispatchers.Unconfined,
                        bitmapDecoder = { _, _, _ ->
                            decodeCalls.incrementAndGet()
                            Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).also { decodedBitmap.set(it) }
                        }
                    )
                }
            }
        }

        composeRule.waitForIdle()
        assertEquals("Initial decode must invoke decoder exactly once", 1, decodeCalls.get())
        val cachedBmp = requireNotNull(decodedBitmap.get())
        assertFalse("Displayed thumbnail bitmap must remain live", cachedBmp.isRecycled)

        // Scroll out (dispose) -> unpins but remains cached
        composeRule.runOnIdle { showThumbnail = false }
        composeRule.waitForIdle()
        assertFalse("Cached bitmap remains live for quick scroll-back", cachedBmp.isRecycled)

        // Scroll back in -> hits LruCache without re-decoding
        composeRule.runOnIdle { showThumbnail = true }
        composeRule.waitForIdle()
        assertEquals("Re-mounting scrolled thumbnail must hit LruCache without re-decoding", 1, decodeCalls.get())
        assertFalse(cachedBmp.isRecycled)

        // Dispose + screen exit clear() -> recycles native bitmap cleanly
        composeRule.runOnIdle { showThumbnail = false }
        composeRule.waitForIdle()
        SportingJourneyPhotoThumbnailCache.clear()
        assertTrue("Clearing cache after screen exit must recycle unpinned thumbnail bitmap", cachedBmp.isRecycled)

        // 3. Cancellation propagation & orphan bitmap recycle in decodeThumbnailCancellably
        val context: Context = ApplicationProvider.getApplicationContext()
        runBlocking {
            val preCancelledJob = Job().apply { cancel() }
            try {
                kotlinx.coroutines.withContext(preCancelledJob) {
                    decodeThumbnailCancellably(
                        context, "/virtual/cancelled.jpg", 160, ioDispatcher = Dispatchers.Unconfined
                    ) { _, _, _ ->
                        Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
                    }
                }
                fail("Pre-cancelled decodeThumbnailCancellably must throw CancellationException")
            } catch (_: CancellationException) {
                // Expected
            }

            val orphanBitmap = AtomicReference<Bitmap?>(null)
            val midCancelJob = Job()
            try {
                kotlinx.coroutines.withContext(midCancelJob) {
                    decodeThumbnailCancellably(
                        context, "/virtual/cancel_mid_decode.jpg", 160, ioDispatcher = Dispatchers.Unconfined
                    ) { _, _, _ ->
                        val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
                        orphanBitmap.set(bmp)
                        midCancelJob.cancel()
                        bmp
                    }
                }
                fail("Mid-decode cancellation must throw CancellationException")
            } catch (_: CancellationException) {
                // Expected
            }
            assertTrue(
                "Orphan bitmap produced right before cancellation must be recycled",
                orphanBitmap.get()?.isRecycled == true
            )
        }
    }
}
