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

package com.atrainingtracker.trainingtracker.audio.radar

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioTrack
import com.atrainingtracker.trainingtracker.settings.RadarAudioRoute
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit tests for [RadarAudioSynthesizer] (TST-TRK-063.2, TST-TRK-063.5).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RadarAudioSynthesizerTest {

    @Test
    fun pcmSynthesis_generatesValid16BitPcmByteArrays() {
        val approach = RadarAudioSynthesizer.synthesizeApproachPcm()
        assertTrue("Approach PCM byte array must not be empty", approach.isNotEmpty())
        assertEquals("Approach PCM size must be 16-bit aligned", 0, approach.size % 2)

        val fastThreat = RadarAudioSynthesizer.synthesizeFastThreatPcm()
        assertTrue("Fast threat PCM byte array must not be empty", fastThreat.isNotEmpty())
        assertEquals("Fast threat PCM size must be 16-bit aligned", 0, fastThreat.size % 2)

        val allClear = RadarAudioSynthesizer.synthesizeAllClearPcm()
        assertTrue("All-clear PCM byte array must not be empty", allClear.isNotEmpty())
        assertEquals("All-clear PCM size must be 16-bit aligned", 0, allClear.size % 2)

        val disconnect = RadarAudioSynthesizer.synthesizeDisconnectPcm()
        assertTrue("Disconnect PCM byte array must not be empty", disconnect.isNotEmpty())
        assertEquals("Disconnect PCM size must be 16-bit aligned", 0, disconnect.size % 2)

        val laneChange = RadarAudioSynthesizer.synthesizeLaneChangeTickPcm()
        assertTrue("Lane-change tick PCM byte array must not be empty", laneChange.isNotEmpty())
        assertEquals("Lane-change tick PCM size must be 16-bit aligned", 0, laneChange.size % 2)
    }

    @Test
    fun audioAttributes_configuresUsageMedia() {
        val attrs = RadarAudioSynthesizer.createAudioAttributes()
        assertEquals(AudioAttributes.USAGE_MEDIA, attrs.usage)
        assertEquals(AudioAttributes.CONTENT_TYPE_SONIFICATION, attrs.contentType)
    }

    @Test
    fun playback_executesWarmModeStaticReplayWithoutCallingStop() {
        val mockTrack = mockk<AudioTrack>(relaxed = true)
        val synthesizer = RadarAudioSynthesizer(
            audioTrackFactory = { mockTrack }
        )

        synthesizer.playApproach(0.85f, RadarAudioRoute.SYSTEM_DEFAULT)

        verifyOrder {
            mockTrack.setVolume(0.85f)
            mockTrack.pause()
            mockTrack.playbackHeadPosition = 0
            mockTrack.play()
        }

        // Coding standard §3.4 strictly prohibits track.stop() on persistent static tracks (ATT-5649)
        verify(exactly = 0) { mockTrack.stop() }

        synthesizer.close()
    }

    @Test
    fun applyAudioRoute_configuresPreferredDeviceForSpeakerAndDefault() {
        val mockTrack = mockk<AudioTrack>(relaxed = true)
        val mockAudioManager = mockk<AudioManager>(relaxed = true)
        val mockSpeakerDevice = mockk<AudioDeviceInfo> {
            every { type } returns AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        }
        every { mockAudioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS) } returns arrayOf(mockSpeakerDevice)

        val synthesizer = RadarAudioSynthesizer(
            audioManager = mockAudioManager,
            audioTrackFactory = { mockTrack }
        )

        // Force Phone Speaker
        synthesizer.applyAudioRoute(mockTrack, RadarAudioRoute.FORCE_SPEAKER)
        verify { mockTrack.setPreferredDevice(mockSpeakerDevice) }

        // System Default
        synthesizer.applyAudioRoute(mockTrack, RadarAudioRoute.SYSTEM_DEFAULT)
        verify { mockTrack.setPreferredDevice(null) }

        synthesizer.close()
    }

    @Test
    fun close_releasesAllAudioTracksCleanly() {
        val mockTrack = mockk<AudioTrack>(relaxed = true)
        val synthesizer = RadarAudioSynthesizer(
            audioTrackFactory = { mockTrack }
        )

        synthesizer.close()

        verify(atLeast = 1) { mockTrack.pause() }
        verify(atLeast = 1) { mockTrack.flush() }
        verify(atLeast = 1) { mockTrack.release() }
    }

    @Test
    fun isHeadphonesOrBluetoothConnected_detectsConnectedHeadphones() {
        val mockAudioManager = mockk<AudioManager>(relaxed = true)
        val mockHeadphones = mockk<AudioDeviceInfo> {
            every { type } returns AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
        }
        val mockSpeaker = mockk<AudioDeviceInfo> {
            every { type } returns AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        }

        every { mockAudioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS) } returns arrayOf(mockHeadphones, mockSpeaker)
        val synthWithHeadphones = RadarAudioSynthesizer(audioManager = mockAudioManager, audioTrackFactory = { mockk(relaxed = true) })
        assertTrue("Must detect connected Bluetooth A2DP headphones", synthWithHeadphones.isHeadphonesOrBluetoothConnected())
        synthWithHeadphones.close()

        every { mockAudioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS) } returns arrayOf(mockSpeaker)
        val synthSpeakerOnly = RadarAudioSynthesizer(audioManager = mockAudioManager, audioTrackFactory = { mockk(relaxed = true) })
        org.junit.Assert.assertFalse("Must return false when only built-in speaker is present", synthSpeakerOnly.isHeadphonesOrBluetoothConnected())
        synthSpeakerOnly.close()
    }

    @Test
    fun playTrack_setsAsymmetricStereoVolumeToPreserveSpatialPanning() {
        val mockTrack = mockk<AudioTrack>(relaxed = true)
        val synthesizer = RadarAudioSynthesizer(audioTrackFactory = { mockTrack })

        // Asymmetric stereo gains (1.0f vs 0.2f)
        synthesizer.playApproach(0.8f, RadarAudioRoute.SYSTEM_DEFAULT, leftGain = 1.0f, rightGain = 0.2f)

        // Verifies setStereoVolume is called with asymmetrically panned channel gains (0.8f vs 0.16f)
        @Suppress("DEPRECATION")
        verify {
            mockTrack.setStereoVolume(
                match { kotlin.math.abs(it - 0.8f) < 1e-4f },
                match { kotlin.math.abs(it - 0.16f) < 1e-4f }
            )
        }

        synthesizer.close()
    }

    @Test
    @Tst("TST-TRK-063.2")
    fun createAndValidateStaticTrack_aospModeStaticLifecycleAndFailureCleanup_tstTrk063_2() {
        val pcm = RadarAudioSynthesizer.synthesizeLaneChangeTickPcm()
        val synthesizer = RadarAudioSynthesizer(audioTrackFactory = { null })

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

        // 6. Negative write() error code from STATE_NO_STATIC_DATA -> releases native handle once and returns null
        val writeFailedTrack = mockk<AudioTrack>(relaxed = true)
        every { writeFailedTrack.state } returns AudioTrack.STATE_NO_STATIC_DATA
        every { writeFailedTrack.write(pcm, 0, pcm.size) } returns AudioTrack.ERROR_INVALID_OPERATION
        assertNull(synthesizer.createAndValidateStaticTrack(pcm) { _, _, _ -> writeFailedTrack })
        verify(exactly = 1) { writeFailedTrack.release() }

        // 7. Partial / zero write() from STATE_NO_STATIC_DATA -> releases native handle once and returns null
        val partialWriteTrack = mockk<AudioTrack>(relaxed = true)
        every { partialWriteTrack.state } returns AudioTrack.STATE_NO_STATIC_DATA
        every { partialWriteTrack.write(pcm, 0, pcm.size) } returns pcm.size / 2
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
        every { throwingTrack.write(pcm, 0, pcm.size) } throws IllegalStateException("dead audio server")
        assertNull(synthesizer.createAndValidateStaticTrack(pcm) { _, _, _ -> throwingTrack })
        verify(exactly = 1) { throwingTrack.release() }

        // 10. Null tracks degrade safely without crashing
        synthesizer.playApproach()
        synthesizer.playFastThreat()
        synthesizer.playAllClear()
        synthesizer.playDisconnect()
        synthesizer.playLaneChangeTick()
        synthesizer.close()

        // 11. Non-finite volume/gain/pitch inputs are guarded before AudioTrack setters
        val mockTrack = mockk<AudioTrack>(relaxed = true)
        val guardedSynth = RadarAudioSynthesizer(audioTrackFactory = { mockTrack })
        guardedSynth.playApproach(Float.NaN, RadarAudioRoute.SYSTEM_DEFAULT, Float.NaN, Float.POSITIVE_INFINITY, Float.NaN)
        verify { mockTrack.setVolume(match { it.isFinite() && it in 0.0f..1.0f }) }
        guardedSynth.close()

        // 12. No Context field retained on RadarAudioSynthesizer (prevents Activity leaks)
        assertFalse(
            "RadarAudioSynthesizer must not store a Context field",
            RadarAudioSynthesizer::class.java.declaredFields.any { android.content.Context::class.java.isAssignableFrom(it.type) }
        )
    }
}
