/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.routes

import android.media.AudioManager
import android.media.ToneGenerator
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class NavigationAudioAlertManagerTest {

    @Test
    @Tst("TST-MAP-030.4")
    fun testAlertChimes_invokeToneGeneratorWithExpectedParameters() {
        val mockToneGen = mockk<ToneGenerator>(relaxed = true)
        val manager = NavigationAudioAlertManager { mockToneGen }

        manager.playApproachAlert()
        verify(exactly = 1) { mockToneGen.startTone(ToneGenerator.TONE_PROP_BEEP, 150) }

        manager.playTurnNowAlert()
        verify(exactly = 1) { mockToneGen.startTone(ToneGenerator.TONE_PROP_BEEP2, 250) }

        manager.playOffRouteAlert()
        verify(exactly = 1) { mockToneGen.startTone(ToneGenerator.TONE_PROP_NACK, 300) }

        manager.playBackOnRouteAlert()
        verify(exactly = 1) { mockToneGen.startTone(ToneGenerator.TONE_PROP_ACK, 200) }

        manager.release()
        verify(exactly = 1) { mockToneGen.release() }
    }

    @Test
    @Tst("TST-MAP-030.4")
    fun testDefaultAudioStream_usesStreamMusicNotNotificationPerSection34() {
        val mockToneGen = mockk<ToneGenerator>(relaxed = true)
        var capturedStream = -1
        var capturedVolume = -1
        val manager = NavigationAudioAlertManager { streamType, volume ->
            capturedStream = streamType
            capturedVolume = volume
            mockToneGen
        }

        manager.playApproachAlert()

        assertEquals(AudioManager.STREAM_MUSIC, capturedStream)
        assertNotEquals(AudioManager.STREAM_NOTIFICATION, capturedStream)
        assertEquals(80, capturedVolume)
        manager.release()
    }

    @Test
    @Tst("TST-MAP-030.4")
    fun testNullOrFailingToneGenerator_attemptsInitOnceAndDoesNotThrow() {
        val nullAttempts = AtomicInteger(0)
        val nullManager = NavigationAudioAlertManager {
            nullAttempts.incrementAndGet()
            null
        }
        nullManager.playApproachAlert()
        nullManager.playTurnNowAlert()
        nullManager.playOffRouteAlert()
        nullManager.playBackOnRouteAlert()
        nullManager.release()
        assertEquals("Null factory must be attempted only once", 1, nullAttempts.get())

        val failingAttempts = AtomicInteger(0)
        val failingManager = NavigationAudioAlertManager { _, _ ->
            failingAttempts.incrementAndGet()
            throw IllegalStateException("AudioFlinger unavailable")
        }
        failingManager.playApproachAlert()
        failingManager.playTurnNowAlert()
        failingManager.release()
        assertEquals("Failing factory must be attempted only once", 1, failingAttempts.get())
    }

    @Test
    @Tst("TST-MAP-030.4")
    fun testPostRelease_suppressesPlaybackAndReleaseIsIdempotent() {
        val mockToneGen = mockk<ToneGenerator>(relaxed = true)
        val manager = NavigationAudioAlertManager { mockToneGen }

        manager.playApproachAlert()
        manager.release()
        manager.release()
        manager.playApproachAlert()
        manager.playTurnNowAlert()

        verify(exactly = 1) { mockToneGen.startTone(ToneGenerator.TONE_PROP_BEEP, 150) }
        verify(exactly = 0) { mockToneGen.startTone(ToneGenerator.TONE_PROP_BEEP2, 250) }
        verify(exactly = 1) { mockToneGen.release() }
    }

    @Test
    @Tst("TST-MAP-030.4")
    fun testConcurrentPlaybackAndRelease_threadSafeWithoutUseAfterRelease() {
        repeat(20) {
            val released = AtomicBoolean(false)
            val useAfterRelease = AtomicBoolean(false)
            val failure = AtomicReference<Throwable?>(null)
            val mockToneGen = mockk<ToneGenerator>(relaxed = true)
            every { mockToneGen.startTone(any(), any()) } answers {
                if (released.get()) useAfterRelease.set(true)
                true
            }
            every { mockToneGen.release() } answers {
                released.set(true)
            }

            val manager = NavigationAudioAlertManager { mockToneGen }
            val startGate = CountDownLatch(1)
            val done = CountDownLatch(4)

            val workers = (0 until 3).map {
                Thread {
                    try {
                        startGate.await(5, TimeUnit.SECONDS)
                        repeat(50) {
                            manager.playApproachAlert()
                            manager.playTurnNowAlert()
                        }
                    } catch (t: Throwable) {
                        failure.compareAndSet(null, t)
                    } finally {
                        done.countDown()
                    }
                }
            } + Thread {
                try {
                    startGate.await(5, TimeUnit.SECONDS)
                    manager.release()
                } catch (t: Throwable) {
                    failure.compareAndSet(null, t)
                } finally {
                    done.countDown()
                }
            }

            workers.forEach { it.start() }
            startGate.countDown()
            assertTrue(done.await(10, TimeUnit.SECONDS))
            assertTrue("Unexpected thread exception: ${failure.get()}", failure.get() == null)
            assertTrue("startTone must never run after release()", !useAfterRelease.get())
        }
    }
}
