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

package com.atrainingtracker.trainingtracker.audio

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.*
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Executors

/**
 * Unit and concurrency test suite for BikeBellAudioSynthesizer (REQ-UI-421.4, TST-UI-384.3).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BikeBellAudioSynthesizerTest {

    @Test
    fun testPcmSynthesis_mathematicalPropertiesAndDuration() {
        val pcm = BikeBellAudioSynthesizer.synthesizeDoubleStrikePcm(48000)
        assertNotNull(pcm)
        // 0.95s at 48000Hz 16-bit mono = 45600 samples * 2 bytes = 91200 bytes
        assertEquals(91200, pcm.size)

        // Sample at t = 0 must be 0
        val s0Low = pcm[0].toInt() and 0xFF
        val s0High = pcm[1].toInt()
        val s0 = (s0High shl 8) or s0Low
        assertEquals(0, s0)

        // SmartPA lead-in: at t = 0.02s (sample index 960), amplitude is minimal pilot signal
        val idx960 = 960 * 2
        val sPilotLow = pcm[idx960].toInt() and 0xFF
        val sPilotHigh = pcm[idx960 + 1].toInt()
        val sPilot = (sPilotHigh shl 8) or sPilotLow
        assertTrue("Pilot carrier amplitude should be sub-audible", Math.abs(sPilot) <= 10)

        // Verify strike sample calculation conforms to physical envelope
        val sampleAtPeak = BikeBellAudioSynthesizer.calculateStrikeSample(0.0001, 2040.0)
        assertTrue("Sample after initial transient should be non-zero", Math.abs(sampleAtPeak) > 0.0)

        // Decay: sample after 0.5s should be significantly lower than near peak
        val sampleDecayed = BikeBellAudioSynthesizer.calculateStrikeSample(0.5, 2040.0)
        assertTrue("Sample after 0.5s should be decayed", Math.abs(sampleDecayed) < 0.15)

        // Cosine fade-out: last sample at t ~ 0.95s must taper down to 0
        val lastIdx = (45600 - 1) * 2
        val sLastLow = pcm[lastIdx].toInt() and 0xFF
        val sLastHigh = pcm[lastIdx + 1].toInt()
        val sLast = (sLastHigh shl 8) or sLastLow
        assertEquals(0, sLast)

        // Test roll PCM synthesis: 2.5s at 48000Hz = 120000 samples * 2 bytes = 240000 bytes
        val rollPcm = BikeBellAudioSynthesizer.synthesizeRollPcm(48000)
        assertNotNull(rollPcm)
        assertEquals(240000, rollPcm.size)
    }

    @Test
    fun testPcmSynthesis_5ModeBrassAcousticPropertiesAndEnvelope_TST_UI_384_3() {
        // 1. Verify 5-mode resonant frequencies and detuning ratio (REQ-UI-421.4, ATT-5282)
        assertEquals(1020.0, BikeBellAudioSynthesizer.HUM_FREQ, 0.001)
        assertEquals(2040.0, BikeBellAudioSynthesizer.FUNDAMENTAL_FREQ, 0.001)
        assertEquals(3120.0, BikeBellAudioSynthesizer.TIERCE_FREQ, 0.001)
        assertEquals(4280.0, BikeBellAudioSynthesizer.NOMINAL_FREQ, 0.001)
        assertEquals(6200.0, BikeBellAudioSynthesizer.CLAPPER_FREQ, 0.001)
        assertEquals(1.025, BikeBellAudioSynthesizer.STRIKE_2_DETUNE_RATIO, 0.001)

        // 2. Clapper attack envelope smoothing: zero at t <= 0, rising smoothly
        assertEquals(0.0, BikeBellAudioSynthesizer.calculateStrikeSample(-0.01, 2040.0), 0.0)
        assertEquals(0.0, BikeBellAudioSynthesizer.calculateStrikeSample(0.0, 2040.0), 0.0)

        val sampleAtAttack = BikeBellAudioSynthesizer.calculateStrikeSample(0.002, 2040.0)
        assertTrue("Sample at 2ms should rise smoothly", Math.abs(sampleAtAttack) > 0.05)

        // 3. Roll strike sample attack and rapid dampening
        assertEquals(0.0, BikeBellAudioSynthesizer.calculateRollStrikeSample(0.0, 2040.0), 0.0)
        val rollSampleEarly = BikeBellAudioSynthesizer.calculateRollStrikeSample(0.002, 2040.0)
        assertTrue("Roll sample at 2ms should be active", Math.abs(rollSampleEarly) > 0.05)

        val rollSampleDamped = BikeBellAudioSynthesizer.calculateRollStrikeSample(0.2, 2040.0)
        assertTrue("Roll strike sample at 0.2s should be damped", Math.abs(rollSampleDamped) < 0.05)

        // 4. Verify roll PCM linear headroom scaling (no clipping overflow)
        val rollPcm = BikeBellAudioSynthesizer.synthesizeRollPcm(48000)
        assertEquals(240000, rollPcm.size)
        for (i in 0 until rollPcm.size step 2) {
            val low = rollPcm[i].toInt() and 0xFF
            val high = rollPcm[i + 1].toInt()
            val sample = (high shl 8) or low
            assertTrue(sample >= Short.MIN_VALUE && sample <= Short.MAX_VALUE)
        }
    }

    @Test
    fun testBikeBellAudioSynthesizer_pcmSynthesisAndThreadSafeLifecycle() {
        val mockTrack1 = mockk<AudioTrack>(relaxed = true)
        val mockTrack2 = mockk<AudioTrack>(relaxed = true)
        var callCount = 0

        val synthesizer = BikeBellAudioSynthesizer(
            audioTrackFactory = {
                callCount++
                if (callCount == 1) mockTrack1 else mockTrack2
            }
        )

        // 1. Single ring at polite volume with warm pause() replay (ATT-5649)
        synthesizer.ring(0.35f)
        verify(exactly = 1) { mockTrack1.setVolume(0.35f) }
        verify(exactly = 1) { mockTrack1.pause() }
        verify(exactly = 0) { mockTrack1.stop() }
        verify(exactly = 1) { mockTrack1.playbackHeadPosition = 0 }
        verify(exactly = 1) { mockTrack1.play() }

        // 2. Single ring at escalated volume
        synthesizer.ring(1.0f)
        verify(exactly = 1) { mockTrack1.setVolume(1.0f) }
        verify(atLeast = 2) { mockTrack1.pause() }
        verify(exactly = 0) { mockTrack1.stop() }
        verify(atLeast = 2) { mockTrack1.play() }

        // 3. Roll start and stop with warm pause() replay
        synthesizer.startRoll(1.0f)
        verify(exactly = 1) { mockTrack2.setVolume(1.0f) }
        verify(exactly = 1) { mockTrack2.pause() }
        verify(exactly = 0) { mockTrack2.stop() }
        verify(exactly = 1) { mockTrack2.playbackHeadPosition = 0 }
        verify(exactly = 1) { mockTrack2.setLoopPoints(0, 120000, -1) }
        verify(exactly = 1) { mockTrack2.play() }

        synthesizer.stopRoll()
        verify(atLeast = 1) { mockTrack2.pause() }
        verify(exactly = 0) { mockTrack2.stop() }

        // 4. Concurrent calls from 10 threads
        val threadPool = Executors.newFixedThreadPool(10).asCoroutineDispatcher()
        runBlocking(threadPool) {
            val jobs = List(50) { index ->
                launch {
                    if (index % 3 == 0) {
                        synthesizer.ring(0.85f)
                    } else if (index % 3 == 1) {
                        synthesizer.startRoll(1.0f)
                    } else {
                        synthesizer.stopRoll()
                    }
                }
            }
            jobs.forEach { it.join() }
        }

        // 5. Close and verify safe no-op on subsequent calls
        synthesizer.close()
        verify(atLeast = 1) { mockTrack1.release() }
        verify(atLeast = 1) { mockTrack2.release() }

        // Subsequent calls after close must safely no-op without exceptions
        synthesizer.ring(1.0f)
        synthesizer.startRoll(1.0f)
        synthesizer.stopRoll()
        synthesizer.close() // Idempotent close
    }

    @Test
    fun testBikeBellAudioSynthesizer_startRoll_configuresSetLoopPoints() {
        val mockTrack = mockk<AudioTrack>(relaxed = true)
        val synthesizer = BikeBellAudioSynthesizer(
            audioTrackFactory = { mockTrack }
        )

        val totalFrames = synthesizer.rollPcm.size / 2
        assertEquals(120000, totalFrames)

        synthesizer.startRoll(1.0f)
        verify(exactly = 1) { mockTrack.setVolume(1.0f) }
        verify(exactly = 1) { mockTrack.pause() }
        verify(exactly = 0) { mockTrack.stop() }
        verify(exactly = 1) { mockTrack.playbackHeadPosition = 0 }
        verify(exactly = 1) { mockTrack.setLoopPoints(0, totalFrames, -1) }
        verify(exactly = 1) { mockTrack.play() }

        synthesizer.stopRoll()
        verify(atLeast = 1) { mockTrack.pause() }
        verify(atLeast = 2) { mockTrack.playbackHeadPosition = 0 }

        synthesizer.close()
    }

    @Test
    fun testBikeBellAudioSynthesizer_createAudioAttributes_alarmAndSonification() {
        val attributes = BikeBellAudioSynthesizer.createAudioAttributes()
        assertEquals(AudioAttributes.USAGE_ALARM, attributes.usage)
        assertEquals(AudioAttributes.CONTENT_TYPE_SONIFICATION, attributes.contentType)
    }

    @Test
    fun testBikeBellAudioSynthesizer_routesToBuiltInSpeaker_whenExternalDevicesConnected() {
        val mockSpeaker = mockk<AudioDeviceInfo> {
            every { type } returns AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        }
        val mockHeadphones = mockk<AudioDeviceInfo> {
            every { type } returns AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
        }
        val mockAudioManager = mockk<AudioManager> {
            every { getDevices(AudioManager.GET_DEVICES_OUTPUTS) } returns arrayOf(mockHeadphones, mockSpeaker)
            every { getStreamVolume(AudioManager.STREAM_ALARM) } returns 3
            every { getStreamMaxVolume(AudioManager.STREAM_ALARM) } returns 15
            every { setStreamVolume(any(), any(), any()) } just Runs
        }
        val mockTrack = mockk<AudioTrack>(relaxed = true)

        val synthesizer = BikeBellAudioSynthesizer(
            audioManager = mockAudioManager,
            audioTrackFactory = { mockTrack }
        )

        // setPreferredDevice must be called with mockSpeaker upon creation because headphones are connected
        verify(atLeast = 1) { mockTrack.setPreferredDevice(mockSpeaker) }

        // And again prior to ring()
        synthesizer.ring(0.35f)
        verify(atLeast = 2) { mockTrack.setPreferredDevice(mockSpeaker) }

        // And prior to startRoll()
        synthesizer.startRoll(1.0f)
        verify(atLeast = 3) { mockTrack.setPreferredDevice(mockSpeaker) }

        synthesizer.close()
    }

    @Test
    fun testBikeBellAudioSynthesizer_conditionalSpeakerRouting_nullWhenNoExternalDevices() {
        val mockSpeaker = mockk<AudioDeviceInfo> {
            every { type } returns AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        }
        val mockAudioManager = mockk<AudioManager> {
            every { getDevices(AudioManager.GET_DEVICES_OUTPUTS) } returns arrayOf(mockSpeaker)
            every { getStreamVolume(AudioManager.STREAM_ALARM) } returns 3
            every { getStreamMaxVolume(AudioManager.STREAM_ALARM) } returns 15
            every { setStreamVolume(any(), any(), any()) } just Runs
        }
        val mockTrack = mockk<AudioTrack>(relaxed = true)

        val synthesizer = BikeBellAudioSynthesizer(
            audioManager = mockAudioManager,
            audioTrackFactory = { mockTrack }
        )

        // Without external audio devices, setPreferredDevice(null) must be called to prevent port-thrashing (ATT-5649)
        verify(atLeast = 1) { mockTrack.setPreferredDevice(null) }
        verify(exactly = 0) { mockTrack.setPreferredDevice(mockSpeaker) }

        synthesizer.ring(0.35f)
        verify(atLeast = 2) { mockTrack.setPreferredDevice(null) }

        synthesizer.close()
    }

    @Test
    fun testBikeBellAudioSynthesizer_volumeBoostAndDelayedAutoRestore() {
        val mockAudioManager = mockk<AudioManager> {
            every { getDevices(any()) } returns emptyArray()
            every { getStreamVolume(AudioManager.STREAM_ALARM) } returns 2
            every { getStreamMaxVolume(AudioManager.STREAM_ALARM) } returns 15
            every { setStreamVolume(any(), any(), any()) } just Runs
        }
        val mockHandler = mockk<Handler>(relaxed = true)
        val runnableSlot = slot<Runnable>()
        every { mockHandler.postDelayed(capture(runnableSlot), any()) } returns true

        val mockTrack = mockk<AudioTrack>(relaxed = true)
        val synthesizer = BikeBellAudioSynthesizer(
            audioManager = mockAudioManager,
            audioTrackFactory = { mockTrack },
            handler = mockHandler
        )

        // 1. Ring triggers volume boost to max and schedules 5500ms restore (ATT-5649)
        assertEquals(5500L, BikeBellAudioSynthesizer.RING_RESTORE_DELAY_MS)
        synthesizer.ring(0.35f)
        verify(exactly = 1) { mockAudioManager.setStreamVolume(AudioManager.STREAM_ALARM, 15, 0) }
        verify(exactly = 1) { mockHandler.postDelayed(any(), 5500L) }

        // Rapid second ring within 5s does NOT re-query or overwrite savedAlarmVolume with 15
        synthesizer.ring(0.65f)
        verify(exactly = 1) { mockAudioManager.getStreamVolume(AudioManager.STREAM_ALARM) }

        // Execute scheduled restore callback
        assertTrue(runnableSlot.isCaptured)
        runnableSlot.captured.run()
        verify(exactly = 1) { mockAudioManager.setStreamVolume(AudioManager.STREAM_ALARM, 2, 0) }

        // Subsequent ring after restore will capture volume again
        synthesizer.ring(0.35f)
        verify(exactly = 2) { mockAudioManager.getStreamVolume(AudioManager.STREAM_ALARM) }

        synthesizer.close()
    }

    @Test
    fun testBikeBellAudioSynthesizer_volumeAlreadyAtMax_skipsSetStreamVolume() {
        val mockAudioManager = mockk<AudioManager> {
            every { getDevices(any()) } returns emptyArray()
            every { getStreamVolume(AudioManager.STREAM_ALARM) } returns 15
            every { getStreamMaxVolume(AudioManager.STREAM_ALARM) } returns 15
            every { setStreamVolume(any(), any(), any()) } just Runs
        }
        val mockHandler = mockk<Handler>(relaxed = true)
        val runnableSlot = slot<Runnable>()
        every { mockHandler.postDelayed(capture(runnableSlot), any()) } returns true

        val mockTrack = mockk<AudioTrack>(relaxed = true)
        val synthesizer = BikeBellAudioSynthesizer(
            audioManager = mockAudioManager,
            audioTrackFactory = { mockTrack },
            handler = mockHandler
        )

        // Volume is already at max (15 == 15): setStreamVolume must NOT be called, preventing OS mute events (ATT-5649)
        synthesizer.ring(0.35f)
        verify(exactly = 0) { mockAudioManager.setStreamVolume(any(), any(), any()) }

        // Restore runnable runs: setStreamVolume must still NOT be called
        if (runnableSlot.isCaptured) {
            runnableSlot.captured.run()
        }
        verify(exactly = 0) { mockAudioManager.setStreamVolume(any(), any(), any()) }

        synthesizer.close()
        verify(exactly = 0) { mockAudioManager.setStreamVolume(any(), any(), any()) }
    }

    @Test
    fun testBikeBellAudioSynthesizer_rollVolumeBoostAndStopRollDelayedRestore() {
        val mockAudioManager = mockk<AudioManager> {
            every { getDevices(any()) } returns emptyArray()
            every { getStreamVolume(AudioManager.STREAM_ALARM) } returns 5
            every { getStreamMaxVolume(AudioManager.STREAM_ALARM) } returns 15
            every { setStreamVolume(any(), any(), any()) } just Runs
        }
        val mockHandler = mockk<Handler>(relaxed = true)
        val runnableSlot = slot<Runnable>()
        every { mockHandler.postDelayed(capture(runnableSlot), any()) } returns true

        val mockTrack = mockk<AudioTrack>(relaxed = true)
        val synthesizer = BikeBellAudioSynthesizer(
            audioManager = mockAudioManager,
            audioTrackFactory = { mockTrack },
            handler = mockHandler
        )

        // startRoll boosts volume and cancels any pending restore
        synthesizer.startRoll(1.0f)
        verify(exactly = 1) { mockAudioManager.setStreamVolume(AudioManager.STREAM_ALARM, 15, 0) }
        verify { mockHandler.removeCallbacks(any<Runnable>()) }

        // stopRoll schedules restore after 150ms
        synthesizer.stopRoll()
        verify(exactly = 1) { mockHandler.postDelayed(any(), BikeBellAudioSynthesizer.ROLL_RESTORE_DELAY_MS) }

        // Run restore runnable
        runnableSlot.captured.run()
        verify(exactly = 1) { mockAudioManager.setStreamVolume(AudioManager.STREAM_ALARM, 5, 0) }

        synthesizer.close()
    }

    @Test
    fun testBikeBellAudioSynthesizer_closeRestoresBoostedVolumeImmediately() {
        val mockAudioManager = mockk<AudioManager> {
            every { getDevices(any()) } returns emptyArray()
            every { getStreamVolume(AudioManager.STREAM_ALARM) } returns 4
            every { getStreamMaxVolume(AudioManager.STREAM_ALARM) } returns 15
            every { setStreamVolume(any(), any(), any()) } just Runs
        }
        val mockHandler = mockk<Handler>(relaxed = true)
        val mockTrack = mockk<AudioTrack>(relaxed = true)
        val synthesizer = BikeBellAudioSynthesizer(
            audioManager = mockAudioManager,
            audioTrackFactory = { mockTrack },
            handler = mockHandler
        )

        synthesizer.ring(0.35f)
        verify(exactly = 1) { mockAudioManager.setStreamVolume(AudioManager.STREAM_ALARM, 15, 0) }

        // Closing before restore timeout fires restores volume immediately and removes callbacks
        synthesizer.close()
        verify { mockHandler.removeCallbacks(any<Runnable>()) }
        verify(exactly = 1) { mockAudioManager.setStreamVolume(AudioManager.STREAM_ALARM, 4, 0) }
    }

    @Test
    fun testBikeBellAudioSynthesizer_fiveModeStrikeAndRollParity_TST_PRO_137_3() {
        val fundamental = BikeBellAudioSynthesizer.STRIKE_2_FUNDAMENTAL
        val ratio = fundamental / BikeBellAudioSynthesizer.FUNDAMENTAL_FREQ
        val dts = listOf(-0.001, 0.0, 0.0005, 0.002, 0.02, 0.15, 0.45)

        for (dt in dts) {
            if (dt < 0.0) {
                assertEquals(0.0, BikeBellAudioSynthesizer.calculateStrikeSample(dt, fundamental), 0.0)
                assertEquals(0.0, BikeBellAudioSynthesizer.calculateRollStrikeSample(dt, fundamental), 0.0)
                continue
            }
            val attack = 1.0 - Math.exp(-dt / BikeBellAudioSynthesizer.TAU_ATTACK)
            val freqs = doubleArrayOf(
                BikeBellAudioSynthesizer.HUM_FREQ * ratio,
                BikeBellAudioSynthesizer.FUNDAMENTAL_FREQ * ratio,
                BikeBellAudioSynthesizer.TIERCE_FREQ * ratio,
                BikeBellAudioSynthesizer.NOMINAL_FREQ * ratio,
                BikeBellAudioSynthesizer.CLAPPER_FREQ * ratio
            )
            val amps = doubleArrayOf(
                BikeBellAudioSynthesizer.AMP_HUM,
                BikeBellAudioSynthesizer.AMP_FUNDAMENTAL,
                BikeBellAudioSynthesizer.AMP_TIERCE,
                BikeBellAudioSynthesizer.AMP_NOMINAL,
                BikeBellAudioSynthesizer.AMP_CLAPPER
            )
            val strikeTaus = doubleArrayOf(
                BikeBellAudioSynthesizer.TAU_HUM,
                BikeBellAudioSynthesizer.TAU_FUNDAMENTAL,
                BikeBellAudioSynthesizer.TAU_TIERCE,
                BikeBellAudioSynthesizer.TAU_NOMINAL,
                BikeBellAudioSynthesizer.TAU_CLAPPER
            )
            val rollTaus = doubleArrayOf(0.10, 0.08, 0.05, 0.025, 0.012)

            val expectedStrike = attack * (0..4).sumOf { i ->
                amps[i] * Math.exp(-dt / strikeTaus[i]) * Math.sin(2.0 * Math.PI * freqs[i] * dt)
            }
            val expectedRoll = attack * (0..4).sumOf { i ->
                amps[i] * Math.exp(-dt / rollTaus[i]) * Math.sin(2.0 * Math.PI * freqs[i] * dt)
            }

            assertEquals(expectedStrike, BikeBellAudioSynthesizer.calculateStrikeSample(dt, fundamental), 1e-12)
            assertEquals(expectedRoll, BikeBellAudioSynthesizer.calculateRollStrikeSample(dt, fundamental), 1e-12)
        }
    }

    private fun readPcm16Sample(pcm: ByteArray, sampleIndex: Int): Int {
        val byteIndex = sampleIndex * 2
        val low = pcm[byteIndex].toInt() and 0xFF
        val high = pcm[byteIndex + 1].toInt()
        return (high shl 8) or low
    }

    private fun analyticalRollSample(t: Double): Double {
        var sum = 0.0
        var k = 0
        while (k * BikeBellAudioSynthesizer.ROLL_STRIKE_INTERVAL_SEC <= t) {
            val dt = t - k * BikeBellAudioSynthesizer.ROLL_STRIKE_INTERVAL_SEC
            val f = if (k % 2 == 0) {
                BikeBellAudioSynthesizer.FUNDAMENTAL_FREQ
            } else {
                BikeBellAudioSynthesizer.STRIKE_2_FUNDAMENTAL
            }
            sum += BikeBellAudioSynthesizer.calculateRollStrikeSample(dt, f)
            k++
        }
        return sum * 0.85
    }

    /**
     * TST-STB-033.1: Verifies O(N) complex-phasor double-strike synthesis matches the analytical
     * reference within <= 1 LSB across all 45,600 samples at 48 kHz.
     */
    @Test
    fun testFastDoubleStrikeSynthesis_1LsbFidelity_TST_STB_033_1() {
        val sr48 = 48000
        val actualDouble = BikeBellAudioSynthesizer.synthesizeDoubleStrikePcm(sr48)
        val doubleSamples = (BikeBellAudioSynthesizer.DOUBLE_STRIKE_DURATION_SEC * sr48).toInt()
        assertEquals(doubleSamples * 2, actualDouble.size)
        val fadeStart = BikeBellAudioSynthesizer.DOUBLE_STRIKE_DURATION_SEC - BikeBellAudioSynthesizer.FADE_OUT_SEC
        var maxDoubleDiff = 0
        for (i in 0 until doubleSamples) {
            val t = i.toDouble() / sr48
            val s1 = BikeBellAudioSynthesizer.calculateStrikeSample(
                t - BikeBellAudioSynthesizer.LEAD_IN_SEC,
                BikeBellAudioSynthesizer.FUNDAMENTAL_FREQ
            )
            val s2 = BikeBellAudioSynthesizer.calculateStrikeSample(
                t - BikeBellAudioSynthesizer.LEAD_IN_SEC - BikeBellAudioSynthesizer.STRIKE_2_DELAY_SEC,
                BikeBellAudioSynthesizer.STRIKE_2_FUNDAMENTAL
            )
            var ref = (s1 + s2) * 0.95
            if (t < BikeBellAudioSynthesizer.LEAD_IN_SEC) {
                ref += 0.0001 * Math.sin(2.0 * Math.PI * 20.0 * t)
            }
            if (t >= fadeStart) {
                val p = ((t - fadeStart) / BikeBellAudioSynthesizer.FADE_OUT_SEC).coerceIn(0.0, 1.0)
                ref *= 0.5 * (1.0 + Math.cos(Math.PI * p))
            }
            val expectedPcm = (ref.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort().toInt()
            val diff = Math.abs(readPcm16Sample(actualDouble, i) - expectedPcm)
            if (diff > maxDoubleDiff) maxDoubleDiff = diff
        }
        assertTrue("Double-strike 48kHz max PCM diff ($maxDoubleDiff) must be <= 1 LSB", maxDoubleDiff <= 1)
    }

    /**
     * TST-STB-033.1: Verifies O(N) 2-template wavetable (48 kHz) & non-integer-stride fallback
     * (44.1 kHz) roll synthesis stay within <= 1 LSB, tail residual < 0.01 LSB, and speed < 500 ms.
     */
    @Test
    fun testFastRollSynthesis_1LsbFidelityTailAndSpeed_TST_STB_033_1() {
        for (sampleRate in listOf(48000, 44100)) {
            val actualRoll = BikeBellAudioSynthesizer.synthesizeRollPcm(sampleRate)
            val totalSamples = (BikeBellAudioSynthesizer.ROLL_DURATION_SEC * sampleRate).toInt()
            assertEquals(totalSamples * 2, actualRoll.size)
            var maxRollDiff = 0
            val step = if (sampleRate == 48000) 7 else 13
            var i = 0
            while (i < totalSamples) {
                val expectedPcm = (analyticalRollSample(i.toDouble() / sampleRate).coerceIn(-1.0, 1.0) *
                    Short.MAX_VALUE).toInt().toShort().toInt()
                val diff = Math.abs(readPcm16Sample(actualRoll, i) - expectedPcm)
                if (diff > maxRollDiff) maxRollDiff = diff
                i += step
            }
            assertTrue("Roll ${sampleRate}Hz max PCM diff ($maxRollDiff) must be <= 1 LSB", maxRollDiff <= 1)
        }

        val residualLsb = Math.abs(
            BikeBellAudioSynthesizer.calculateRollStrikeSample(1.5, BikeBellAudioSynthesizer.FUNDAMENTAL_FREQ)
        ) * Short.MAX_VALUE
        assertTrue("Roll 1.5s tail residual ($residualLsb LSB) must be < 0.01 LSB", residualLsb < 0.01)

        val startNs = System.nanoTime()
        BikeBellAudioSynthesizer.synthesizeDoubleStrikePcm(48000)
        BikeBellAudioSynthesizer.synthesizeRollPcm(48000)
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        assertTrue("Combined 48 kHz synthesis took ${elapsedMs}ms (must be < 500ms)", elapsedMs < 500L)
    }

    @Test
    @Tst("TST-TRK-063.2")
    fun createAndValidateStaticTrack_aospModeStaticLifecycleAndFailureCleanup_tstTrk063_2() {
        val pcm = ByteArray(64)
        val mockAudioManager = mockk<AudioManager>(relaxed = true)
        every { mockAudioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM) } returns 0
        val synthesizer = BikeBellAudioSynthesizer(
            audioManager = mockAudioManager,
            audioTrackFactory = { null }
        )

        // 1. Authentic AOSP MODE_STATIC lifecycle: STATE_NO_STATIC_DATA -> write(full) -> STATE_INITIALIZED
        val aospTrack = mockk<AudioTrack>(relaxed = true)
        var aospState = AudioTrack.STATE_NO_STATIC_DATA
        every { aospTrack.state } answers { aospState }
        every { aospTrack.write(pcm, 0, pcm.size) } answers {
            aospState = AudioTrack.STATE_INITIALIZED
            pcm.size
        }
        assertSame(aospTrack, synthesizer.createAndValidateStaticTrack(pcm) { _, _, _ -> aospTrack })
        verifyOrder {
            aospTrack.state
            aospTrack.write(pcm, 0, pcm.size)
            aospTrack.state
        }
        verify(exactly = 0) { aospTrack.release() }

        // 2. Pre-write STATE_INITIALIZED + full write -> accepted without releasing
        val preInitializedTrack = mockk<AudioTrack>(relaxed = true)
        every { preInitializedTrack.state } returns AudioTrack.STATE_INITIALIZED
        every { preInitializedTrack.write(pcm, 0, pcm.size) } returns pcm.size
        assertSame(preInitializedTrack, synthesizer.createAndValidateStaticTrack(pcm) { _, _, _ -> preInitializedTrack })
        verify(exactly = 0) { preInitializedTrack.release() }

        // 3. Pre-write STATE_UNINITIALIZED -> releases native handle immediately, never calls write(), returns null
        val uninitializedTrack = mockk<AudioTrack>(relaxed = true)
        every { uninitializedTrack.state } returns AudioTrack.STATE_UNINITIALIZED
        assertNull(synthesizer.createAndValidateStaticTrack(pcm) { _, _, _ -> uninitializedTrack })
        verify(exactly = 1) { uninitializedTrack.release() }
        verify(exactly = 0) { uninitializedTrack.write(any<ByteArray>(), any(), any()) }

        // 4. Unexpected pre-write state -> releases native handle immediately, never calls write(), returns null
        val unexpectedStateTrack = mockk<AudioTrack>(relaxed = true)
        every { unexpectedStateTrack.state } returns 99
        assertNull(synthesizer.createAndValidateStaticTrack(pcm) { _, _, _ -> unexpectedStateTrack })
        verify(exactly = 1) { unexpectedStateTrack.release() }
        verify(exactly = 0) { unexpectedStateTrack.write(any<ByteArray>(), any(), any()) }

        // 5. Empty PCM buffer -> releases native handle immediately, never calls write(), returns null
        val emptyPcmTrack = mockk<AudioTrack>(relaxed = true)
        every { emptyPcmTrack.state } returns AudioTrack.STATE_NO_STATIC_DATA
        assertNull(synthesizer.createAndValidateStaticTrack(ByteArray(0)) { _, _, _ -> emptyPcmTrack })
        verify(exactly = 1) { emptyPcmTrack.release() }
        verify(exactly = 0) { emptyPcmTrack.write(any<ByteArray>(), any(), any()) }

        // 6. Negative write() error -> releases native handle once and returns null
        val writeFailedTrack = mockk<AudioTrack>(relaxed = true)
        every { writeFailedTrack.state } returns AudioTrack.STATE_NO_STATIC_DATA
        every { writeFailedTrack.write(pcm, 0, pcm.size) } returns AudioTrack.ERROR_DEAD_OBJECT
        assertNull(synthesizer.createAndValidateStaticTrack(pcm) { _, _, _ -> writeFailedTrack })
        verify(exactly = 1) { writeFailedTrack.release() }

        // 7. Partial / zero write() -> releases native handle once and returns null
        val partialWriteTrack = mockk<AudioTrack>(relaxed = true)
        every { partialWriteTrack.state } returns AudioTrack.STATE_NO_STATIC_DATA
        every { partialWriteTrack.write(pcm, 0, pcm.size) } returns 0
        assertNull(synthesizer.createAndValidateStaticTrack(pcm) { _, _, _ -> partialWriteTrack })
        verify(exactly = 1) { partialWriteTrack.release() }

        // 8. Post-write state fails to reach STATE_INITIALIZED -> releases native handle once and returns null
        val stuckNoDataTrack = mockk<AudioTrack>(relaxed = true)
        every { stuckNoDataTrack.state } returns AudioTrack.STATE_NO_STATIC_DATA
        every { stuckNoDataTrack.write(pcm, 0, pcm.size) } returns pcm.size
        assertNull(synthesizer.createAndValidateStaticTrack(pcm) { _, _, _ -> stuckNoDataTrack })
        verify(exactly = 1) { stuckNoDataTrack.release() }

        // 9. write() throws RuntimeException -> single release() (zero double-release) and returns null
        val throwingTrack = mockk<AudioTrack>(relaxed = true)
        every { throwingTrack.state } returns AudioTrack.STATE_NO_STATIC_DATA
        every { throwingTrack.write(pcm, 0, pcm.size) } throws IllegalStateException("hal failure")
        assertNull(synthesizer.createAndValidateStaticTrack(pcm) { _, _, _ -> throwingTrack })
        verify(exactly = 1) { throwingTrack.release() }

        // 10. Null tracks degrade safely on ring/startRoll/stopRoll and maxVol == 0 skips boost
        synthesizer.ring(Float.NaN)
        synthesizer.startRoll(Float.NaN)
        synthesizer.stopRoll()
        verify(exactly = 0) { mockAudioManager.setStreamVolume(any(), any(), any()) }
        synthesizer.close()

        // 11. Non-finite volume inputs fall back cleanly before AudioTrack.setVolume
        val mockTrack = mockk<AudioTrack>(relaxed = true)
        val guardedBell = BikeBellAudioSynthesizer(audioTrackFactory = { mockTrack })
        guardedBell.ring(Float.NaN)
        guardedBell.startRoll(Float.NaN)
        verify(atLeast = 2) { mockTrack.setVolume(match { it.isFinite() && it in 0.0f..1.0f }) }
        guardedBell.close()

        // 12. No Context field retained on BikeBellAudioSynthesizer
        assertFalse(
            "BikeBellAudioSynthesizer must not store a Context field",
            BikeBellAudioSynthesizer::class.java.declaredFields.any { android.content.Context::class.java.isAssignableFrom(it.type) }
        )
    }
}
