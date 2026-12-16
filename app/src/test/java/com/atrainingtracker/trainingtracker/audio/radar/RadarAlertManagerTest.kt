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

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.VibrationEffect
import android.os.Vibrator
import com.atrainingtracker.banalservice.devices.radar.RadarAudioSnoozeMode
import com.atrainingtracker.banalservice.devices.radar.RadarConnectionState
import com.atrainingtracker.banalservice.devices.radar.RadarLightMode
import com.atrainingtracker.banalservice.devices.radar.RadarSnoozeController
import com.atrainingtracker.banalservice.devices.radar.RadarState
import com.atrainingtracker.banalservice.devices.radar.RadarStateRepository
import com.atrainingtracker.banalservice.devices.radar.RadarTarget
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.trainingtracker.settings.RadarAudioAlertMode
import com.atrainingtracker.trainingtracker.settings.RadarAudioRoute
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit tests for [RadarAlertManager] (TST-TRK-063.1, TST-TRK-063.3, TST-TRK-063.4).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@OptIn(ExperimentalCoroutinesApi::class)
class RadarAlertManagerTest {

    private lateinit var mockContext: Context
    private lateinit var mockDataStore: TuningPreferencesDataStore
    private lateinit var mockSynthesizer: RadarAudioSynthesizer
    private lateinit var mockAudioManager: AudioManager
    private lateinit var mockVibrator: Vibrator
    private lateinit var mockHandler: Handler
    private val testScope = TestScope()

    private var currentConfig = TuningConfig()
    private var mockCurrentTimeMs = 10_000L

    @Before
    fun setup() {
        RadarStateRepository.reset()
        mockContext = mockk(relaxed = true)
        mockDataStore = mockk(relaxed = true)
        mockSynthesizer = mockk(relaxed = true)
        mockAudioManager = mockk(relaxed = true)
        mockVibrator = mockk(relaxed = true)
        mockHandler = mockk(relaxed = true)
        mockCurrentTimeMs = 10_000L
        RadarSnoozeController.reset()
        RadarSnoozeController.setTimeProvider { mockCurrentTimeMs }

        every { mockDataStore.getTuningConfig() } answers { currentConfig }
        every { mockAudioManager.getStreamVolume(AudioManager.STREAM_MUSIC) } returns 3
        every { mockAudioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) } returns 15
        every { mockSynthesizer.isHeadphonesOrBluetoothConnected() } returns true
    }

    @After
    fun tearDown() {
        RadarAlertManager.activeInstance = null
        RadarAlertManager.resetPreviewTestHooks()
        RadarSnoozeController.reset()
        RadarStateRepository.reset()
    }

    private fun createManager(): RadarAlertManager {
        return RadarAlertManager(
            context = mockContext,
            tuningDataStore = mockDataStore,
            audioSynthesizer = mockSynthesizer,
            audioManager = mockAudioManager,
            vibrator = mockVibrator,
            handler = mockHandler,
            coroutineScope = testScope,
            timeProvider = { mockCurrentTimeMs }
        )
    }

    @Test
    fun onRadarStateUpdated_approachTransition_triggersApproachChimeAndHaptic() {
        val manager = createManager()
        val state1 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.NONE)
        val state2 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.APPROACHING)

        manager.onRadarStateUpdated(state1)
        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(state2)

        verify(exactly = 1) { mockSynthesizer.playApproach(any(), any()) }
        verify(atLeast = 1) { mockVibrator.vibrate(any<VibrationEffect>()) }

        manager.release()
    }

    @Test
    fun onRadarStateUpdated_fastApproachEscalation_triggersFastThreatChime() {
        val manager = createManager()
        val state1 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.APPROACHING)
        val state2 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.FAST_APPROACHING)

        manager.onRadarStateUpdated(state1)
        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(state2)

        verify(exactly = 1) { mockSynthesizer.playFastThreat(any(), any()) }

        manager.release()
    }

    @Test
    fun onRadarStateUpdated_fastApproachEscalationWithinDebounceCooldown_triggersFastThreatChime() {
        val manager = createManager()
        val state1 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.NONE)
        val state2 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.APPROACHING)
        val state3 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.FAST_APPROACHING)

        manager.onRadarStateUpdated(state1)
        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(state2)
        verify(exactly = 1) { mockSynthesizer.playApproach(any(), any()) }

        // Escalation occurs only 250ms later (< 800ms debounce cooldown)
        mockCurrentTimeMs += 250L
        manager.onRadarStateUpdated(state3)

        // Safety invariant (REQ-TRK-063.1, ATT-6705): FAST_APPROACHING must NEVER be suppressed by routine debounce
        verify(exactly = 1) { mockSynthesizer.playFastThreat(any(), any()) }

        manager.release()
    }

    @Test
    fun onRadarStateUpdated_allClearTransition_triggersAllClearChime() {
        currentConfig = currentConfig.copy(radarAudioAlertMode = RadarAudioAlertMode.ALL_ALERTS)
        val manager = createManager()
        val state1 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.APPROACHING)
        val state2 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.NONE)

        manager.onRadarStateUpdated(state1)
        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(state2)

        verify(exactly = 1) { mockSynthesizer.playAllClear(any(), any()) }

        manager.release()
    }

    @Test
    fun onRadarStateUpdated_disconnectError_triggersDisconnectChimeAndLongVibration() {
        val manager = createManager()
        val state1 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.NONE)
        val state2 = RadarState(connectionState = RadarConnectionState.DISCONNECTED_ERROR, overallThreatLevel = ThreatLevel.NONE)

        manager.onRadarStateUpdated(state1)
        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(state2)

        verify(exactly = 1) { mockSynthesizer.playDisconnect(any(), any()) }
        verify(atLeast = 1) { mockVibrator.vibrate(any<VibrationEffect>()) }

        manager.release()
    }

    @Test
    fun onRadarStateUpdated_rapidOscillationWithinDebounceWindow_isDebounced() {
        currentConfig = currentConfig.copy(radarAudioAlertMode = RadarAudioAlertMode.ALL_ALERTS)
        val manager = createManager()
        val state1 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.NONE)
        val state2 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.APPROACHING)
        val state3 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.NONE)

        manager.onRadarStateUpdated(state1)
        manager.onRadarStateUpdated(state2)
        mockCurrentTimeMs += 200L // Rapid flutter (200ms < 800ms cooldown)
        manager.onRadarStateUpdated(state3)

        // All clear must be suppressed because 200ms < 800ms
        verify(exactly = 0) { mockSynthesizer.playAllClear(any(), any()) }

        manager.release()
    }

    @Test
    fun onRadarStateUpdated_debouncing_preventsRepeatedAlertsOnContinuousTelemetry() {
        val manager = createManager()
        val stateApproaching = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.APPROACHING)

        // Simulate 8 Hz telemetry frames for the same threat level
        for (i in 0 until 10) {
            manager.onRadarStateUpdated(stateApproaching)
        }

        verify(exactly = 1) { mockSynthesizer.playApproach(any(), any()) }

        manager.release()
    }

    @Test
    fun alertMode_muted_suppressesAudioChimes() {
        currentConfig = currentConfig.copy(radarAudioAlertMode = RadarAudioAlertMode.MUTED)
        val manager = createManager()

        val state1 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.NONE)
        val state2 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.APPROACHING)
        val state3 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.FAST_APPROACHING)

        manager.onRadarStateUpdated(state1)
        manager.onRadarStateUpdated(state2)
        manager.onRadarStateUpdated(state3)

        verify(exactly = 0) { mockSynthesizer.playApproach(any(), any()) }
        verify(exactly = 0) { mockSynthesizer.playFastThreat(any(), any()) }

        manager.release()
    }

    @Test
    fun speakerBoost_boostsVolumeDuringChimeAndRestoresAfterwards() {
        currentConfig = currentConfig.copy(
            radarAudioRoute = RadarAudioRoute.FORCE_SPEAKER,
            radarSpeakerBoost = true,
            radarAlertVolume = 90
        )
        val runnableSlot = slot<Runnable>()
        every { mockHandler.postDelayed(capture(runnableSlot), any()) } returns true

        val manager = createManager()
        val state1 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.NONE)
        val state2 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.APPROACHING)

        manager.onRadarStateUpdated(state1)
        manager.onRadarStateUpdated(state2)

        // 90% of 15 max volume = ~14
        verify { mockAudioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 14, 0) }

        // Execute scheduled restore runnable
        runnableSlot.captured.run()

        // Restores to original volume (3)
        verify { mockAudioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 3, 0) }

        manager.release()
    }

    @Test
    fun speakerBoost_onSystemDefaultWithoutHeadphones_boostsVolumeAndRestoresAfterwards() {
        every { mockSynthesizer.isHeadphonesOrBluetoothConnected() } returns false
        currentConfig = currentConfig.copy(
            radarAudioRoute = RadarAudioRoute.SYSTEM_DEFAULT,
            radarSpeakerBoost = true,
            radarAlertVolume = 90
        )
        val runnableSlot = slot<Runnable>()
        every { mockHandler.postDelayed(capture(runnableSlot), any()) } returns true

        val manager = createManager()
        val state1 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.NONE)
        val state2 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.APPROACHING)

        manager.onRadarStateUpdated(state1)
        manager.onRadarStateUpdated(state2)

        // 90% of 15 max volume = ~14
        verify { mockAudioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 14, 0) }

        // Execute scheduled restore runnable
        runnableSlot.captured.run()

        // Restores to original volume (3)
        verify { mockAudioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 3, 0) }

        manager.release()
    }

    @Test
    fun speakerBoost_onSystemDefaultWithHeadphones_doesNotBoostSpeakerVolume() {
        every { mockSynthesizer.isHeadphonesOrBluetoothConnected() } returns true
        currentConfig = currentConfig.copy(
            radarAudioRoute = RadarAudioRoute.SYSTEM_DEFAULT,
            radarSpeakerBoost = true,
            radarAlertVolume = 90
        )

        val manager = createManager()
        val state1 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.NONE)
        val state2 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.APPROACHING)

        manager.onRadarStateUpdated(state1)
        manager.onRadarStateUpdated(state2)

        // Must not boost phone speaker when headphones are connected on SYSTEM_DEFAULT
        verify(exactly = 0) { mockAudioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 14, any()) }

        manager.release()
    }

    @Test
    fun stop_cleansUpPendingVolumeRestoreRunnableAndRestoresVolume() {
        currentConfig = currentConfig.copy(
            radarAudioRoute = RadarAudioRoute.FORCE_SPEAKER,
            radarSpeakerBoost = true,
            radarAlertVolume = 90
        )
        val runnableSlot = slot<Runnable>()
        every { mockHandler.postDelayed(capture(runnableSlot), any()) } returns true

        val manager = createManager()
        val state1 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.NONE)
        val state2 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.APPROACHING)

        manager.onRadarStateUpdated(state1)
        manager.onRadarStateUpdated(state2)

        // Volume was boosted
        verify { mockAudioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 14, 0) }

        // Stop manager before runnable fires
        manager.stop()

        // Must remove pending runnable and restore volume immediately (REQ-TRK-063.3, REQ-TRK-063.6)
        verify { mockHandler.removeCallbacks(runnableSlot.captured) }
        verify { mockAudioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 3, 0) }

        manager.release()
    }

    @Test
    fun hapticDisabled_suppressesVibration() {
        currentConfig = currentConfig.copy(radarHapticAlert = false)
        val manager = createManager()

        val state1 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.NONE)
        val state2 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.APPROACHING)

        manager.onRadarStateUpdated(state1)
        manager.onRadarStateUpdated(state2)

        verify(exactly = 0) { mockVibrator.vibrate(any<VibrationEffect>()) }

        manager.release()
    }

    @Test
    fun snooze_15m_suppressesRoutineAlerts_andAutoExpires() {
        val manager = createManager()
        manager.snooze(RadarAudioSnoozeMode.SNOOZE_15M)

        val snoozeState = RadarStateRepository.getState().audioSnoozeState
        assertTrue(snoozeState.isSnoozed)
        assertEquals(RadarAudioSnoozeMode.SNOOZE_15M, snoozeState.mode)

        // NONE -> APPROACHING while snoozed
        val state1 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.NONE)
        val state2 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.APPROACHING)
        manager.onRadarStateUpdated(state1)
        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(state2)

        verify(exactly = 0) { mockSynthesizer.playApproach(any(), any()) }

        // Advance beyond 15m (15 * 60 * 1000L = 900_000L)
        mockCurrentTimeMs += 900_000L + 1000L
        val state3 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.NONE)
        val state4 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.APPROACHING)
        manager.onRadarStateUpdated(state3)
        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(state4)

        // After expiry, approach alert must play
        verify(exactly = 1) { mockSynthesizer.playApproach(any(), any()) }
        assertFalse(RadarStateRepository.getState().audioSnoozeState.isSnoozed)

        manager.release()
    }

    @Test
    fun snooze_fastOnly_suppressesRoutineAlerts_butPlaysFastThreat() {
        val manager = createManager()
        manager.snooze(RadarAudioSnoozeMode.FAST_ONLY)

        val state1 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.NONE)
        val state2 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.APPROACHING)
        val state3 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.FAST_APPROACHING)

        manager.onRadarStateUpdated(state1)
        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(state2)

        // Routine approach alert suppressed
        verify(exactly = 0) { mockSynthesizer.playApproach(any(), any()) }

        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(state3)

        // High-threat escalation MUST sound
        verify(exactly = 1) { mockSynthesizer.playFastThreat(any(), any()) }

        manager.release()
    }

    @Test
    fun snooze_restOfRide_suppressesAllAlerts_untilResumeAudioCalled() {
        val manager = createManager()
        manager.snooze(RadarAudioSnoozeMode.REST_OF_RIDE)

        val state1 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.NONE)
        val state2 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.APPROACHING)

        manager.onRadarStateUpdated(state1)
        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(state2)

        verify(exactly = 0) { mockSynthesizer.playApproach(any(), any()) }

        manager.resumeAudio()
        assertFalse(RadarStateRepository.getState().audioSnoozeState.isSnoozed)

        val state3 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.NONE)
        val state4 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.APPROACHING)
        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(state3)
        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(state4)

        verify(exactly = 1) { mockSynthesizer.playApproach(any(), any()) }

        manager.release()
    }

    @Test
    fun toggleRadarAudioSnooze_togglesBetweenSnooze15mAndResume() {
        val manager = createManager()
        RadarAlertManager.activeInstance = manager

        assertFalse(RadarStateRepository.getState().audioSnoozeState.isSnoozed)

        RadarAlertManager.toggleRadarAudioSnooze()
        assertTrue(RadarStateRepository.getState().audioSnoozeState.isSnoozed)
        assertEquals(RadarAudioSnoozeMode.SNOOZE_15M, RadarStateRepository.getState().audioSnoozeState.mode)

        RadarAlertManager.toggleRadarAudioSnooze()
        assertFalse(RadarStateRepository.getState().audioSnoozeState.isSnoozed)
        assertEquals(RadarAudioSnoozeMode.NONE, RadarStateRepository.getState().audioSnoozeState.mode)

        manager.release()
    }

    @Test
    fun snooze_preservesHaptics_whenAudioMuted() {
        currentConfig = currentConfig.copy(radarHapticAlert = true)
        val manager = createManager()
        RadarAlertManager.snooze(RadarAudioSnoozeMode.SNOOZE_15M)

        val state1 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.NONE)
        val state2 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.APPROACHING)
        manager.onRadarStateUpdated(state1)
        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(state2)

        // Audio chime is silenced
        verify(exactly = 0) { mockSynthesizer.playApproach(any(), any()) }
        // BUT haptic vibration MUST still be triggered
        verify(atLeast = 1) { mockVibrator.vibrate(any<VibrationEffect>()) }

        manager.release()
    }

    @Test
    fun resumeAudio_overridesPelotonMute_allowingApproachChime() {
        currentConfig = currentConfig.copy(radarPelotonAudioSync = true)
        val manager = createManager()

        val statePeloton1 = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.NONE,
            lightMode = RadarLightMode.PELOTON
        )
        manager.onRadarStateUpdated(statePeloton1)
        assertTrue(RadarSnoozeController.getSnoozeState().isPelotonSyncActive)

        // Rider explicitly taps "Resume Audio"
        RadarAlertManager.resumeAudio()
        assertTrue(RadarSnoozeController.isManualResumeOverridingAutoMute())
        assertFalse(RadarSnoozeController.getSnoozeState().isSnoozed)

        // Transition to APPROACHING with same PELOTON light mode
        mockCurrentTimeMs += 1000L
        val statePeloton2 = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            lightMode = RadarLightMode.PELOTON
        )
        manager.onRadarStateUpdated(statePeloton2)

        // Approach chime should now play because manual resume overrode peloton auto-mute
        verify(exactly = 1) { mockSynthesizer.playApproach(any(), any()) }

        manager.release()
    }

    @Test
    fun urbanCongestion_warmupPreserved_whenSinglePassingVehicleDetected() {
        currentConfig = currentConfig.copy(radarSmartUrbanMute = true)
        val manager = createManager()

        // 3 slow vehicles approaching
        val slowTargets = listOf(
            RadarTarget(targetId = 1, rangeMeters = 50f, approachSpeedMps = 3.0f, threatLevel = ThreatLevel.APPROACHING),
            RadarTarget(targetId = 2, rangeMeters = 60f, approachSpeedMps = 2.5f, threatLevel = ThreatLevel.APPROACHING),
            RadarTarget(targetId = 3, rangeMeters = 70f, approachSpeedMps = 4.0f, threatLevel = ThreatLevel.APPROACHING)
        )
        val stateSlow = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = slowTargets
        )

        manager.onRadarStateUpdated(stateSlow)

        // Advance 15s (halfway through 30s warmup)
        mockCurrentTimeMs += 15_000L

        // Single passing vehicle at 8.0 m/s joins (now 2 slow + 1 fast vehicle = 3 total)
        val mixedTargets = listOf(
            RadarTarget(targetId = 1, rangeMeters = 30f, approachSpeedMps = 3.0f, threatLevel = ThreatLevel.APPROACHING),
            RadarTarget(targetId = 2, rangeMeters = 40f, approachSpeedMps = 2.5f, threatLevel = ThreatLevel.APPROACHING),
            RadarTarget(targetId = 4, rangeMeters = 80f, approachSpeedMps = 8.0f, threatLevel = ThreatLevel.APPROACHING)
        )
        val stateMixed = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = mixedTargets
        )

        manager.onRadarStateUpdated(stateMixed)

        // Advance another 16s (total 31s elapsed since initial slow traffic)
        mockCurrentTimeMs += 16_000L
        manager.onRadarStateUpdated(stateMixed)

        // Urban mute should now be ACTIVE because warmup timer was preserved
        assertTrue(RadarSnoozeController.getSnoozeState().isUrbanMuteActive)

        manager.release()
    }

    @Test
    fun pelotonModeSync_whenEnabled_suppressesApproach_andPreservesFastThreat() {
        currentConfig = currentConfig.copy(radarPelotonAudioSync = true)
        val manager = createManager()

        val statePeloton1 = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.NONE,
            lightMode = RadarLightMode.PELOTON
        )
        val statePeloton2 = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            lightMode = RadarLightMode.PELOTON
        )
        val statePeloton3 = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            lightMode = RadarLightMode.PELOTON
        )

        manager.onRadarStateUpdated(statePeloton1)
        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(statePeloton2)

        // Routine approach chime suppressed in Peloton light mode
        verify(exactly = 0) { mockSynthesizer.playApproach(any(), any()) }
        assertTrue(RadarStateRepository.getState().audioSnoozeState.isPelotonSyncActive)

        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(statePeloton3)

        // High-threat escalation MUST sound even in Peloton light mode
        verify(exactly = 1) { mockSynthesizer.playFastThreat(any(), any()) }

        // Switch back to DAY_FLASH
        val stateDayFlash1 = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.NONE,
            lightMode = RadarLightMode.DAY_FLASH
        )
        val stateDayFlash2 = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            lightMode = RadarLightMode.DAY_FLASH
        )
        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(stateDayFlash1)
        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(stateDayFlash2)

        verify(exactly = 1) { mockSynthesizer.playApproach(any(), any()) }
        assertFalse(RadarStateRepository.getState().audioSnoozeState.isPelotonSyncActive)

        manager.release()
    }

    @Test
    fun pelotonModeSync_whenDisabled_doesNotSuppressApproach() {
        currentConfig = currentConfig.copy(radarPelotonAudioSync = false)
        val manager = createManager()

        val state1 = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.NONE,
            lightMode = RadarLightMode.PELOTON
        )
        val state2 = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            lightMode = RadarLightMode.PELOTON
        )

        manager.onRadarStateUpdated(state1)
        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(state2)

        // Peloton sync disabled -> normal approach chime plays
        verify(exactly = 1) { mockSynthesizer.playApproach(any(), any()) }

        manager.release()
    }

    @Test
    fun smartUrbanCongestionFilter_suppressesApproachAfterCongestionWindow_andPreservesFastThreat() {
        currentConfig = currentConfig.copy(radarSmartUrbanMute = true)
        val manager = createManager()

        val slowTargets = listOf(
            RadarTarget(targetId = 0, rangeMeters = 20f, approachSpeedMps = 3.0f, threatLevel = ThreatLevel.APPROACHING),
            RadarTarget(targetId = 1, rangeMeters = 30f, approachSpeedMps = 3.5f, threatLevel = ThreatLevel.APPROACHING),
            RadarTarget(targetId = 2, rangeMeters = 40f, approachSpeedMps = 4.0f, threatLevel = ThreatLevel.APPROACHING)
        )

        // Frame 1: Queue starts
        val stateCongested1 = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = slowTargets
        )
        manager.onRadarStateUpdated(stateCongested1)
        // First approach alert sounds before congestion window elapsed
        verify(exactly = 1) { mockSynthesizer.playApproach(any(), any(), any(), any(), any()) }

        // Advance 30 seconds into congestion
        mockCurrentTimeMs += 30_000L
        manager.onRadarStateUpdated(stateCongested1)
        assertTrue(RadarStateRepository.getState().audioSnoozeState.isUrbanMuteActive)

        // Now, subsequent approach alert within urban congestion is suppressed
        val stateClearTraffic = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.NONE,
            targets = slowTargets
        )
        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(stateClearTraffic)

        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(stateCongested1)
        // No additional approach chime (still exactly 1 from start)
        verify(exactly = 1) { mockSynthesizer.playApproach(any(), any(), any(), any(), any()) }

        // Fast threat escalation MUST sound even during urban mute
        val stateFastThreat = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = slowTargets
        )
        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(stateFastThreat)
        verify(exactly = 1) { mockSynthesizer.playFastThreat(any(), any(), any(), any(), any()) }

        // Exit congestion: clear queue for 20 seconds
        val emptyTargets = emptyList<RadarTarget>()
        val stateNoTargets = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.NONE,
            targets = emptyTargets
        )
        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(stateNoTargets)

        // Advance 20s
        mockCurrentTimeMs += 20_000L
        manager.onRadarStateUpdated(stateNoTargets)
        assertFalse(RadarStateRepository.getState().audioSnoozeState.isUrbanMuteActive)

        // Now normal approach chime works again
        val stateNewVehicle = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(RadarTarget(targetId = 5, rangeMeters = 50f, approachSpeedMps = 10f, threatLevel = ThreatLevel.APPROACHING))
        )
        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(stateNewVehicle)
        verify(exactly = 2) { mockSynthesizer.playApproach(any(), any(), any(), any(), any()) }

        manager.release()
    }

    @Test
    fun onRadarStateUpdated_withPassingTarget_computesStereoPanningAndPitch() {
        val manager = createManager()
        val passingTarget = RadarTarget(
            targetId = 1,
            rangeMeters = 35f,
            approachSpeedMps = 16.5f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = -2.0f
        )
        val stateNone = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.NONE)
        val stateApproach = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(passingTarget)
        )

        manager.onRadarStateUpdated(stateNone)
        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(stateApproach)

        // RHT vehicle at x = -2.0m pans left (1.0f, 0.20f), 16.5 m/s scales to 1.15x pitch
        verify(exactly = 1) {
            mockSynthesizer.playApproach(
                any(),
                any(),
                eq(1.0f),
                match { kotlin.math.abs(it - 0.20f) < 0.01f },
                match { kotlin.math.abs(it - 1.15f) < 0.01f }
            )
        }

        manager.release()
    }

    @Test
    fun onRadarStateUpdated_whenLaneChangeOccurs_triggersLaneChangeTickCue() {
        val manager = createManager()
        val inLaneTarget = RadarTarget(
            targetId = 2,
            rangeMeters = 30f,
            approachSpeedMps = 10f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = 0.0f
        )
        val shiftedPassingTarget = inLaneTarget.copy(lateralOffsetMeters = -2.0f)

        val state1 = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(inLaneTarget)
        )
        val state2 = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(shiftedPassingTarget)
        )

        manager.onRadarStateUpdated(state1)
        mockCurrentTimeMs += 200L
        manager.onRadarStateUpdated(state2)

        // Transitioning from 0.0m to -2.0m triggers lane-change tick panned to left (1.0f, 0.20f)
        verify(exactly = 1) {
            mockSynthesizer.playLaneChangeTick(
                any(),
                any(),
                eq(1.0f),
                match { kotlin.math.abs(it - 0.20f) < 0.01f }
            )
        }

        manager.release()
    }

    @Test
    fun onRadarStateUpdated_whenSpeakerRouteSelected_collapsesToCenteredStereo() {
        currentConfig = currentConfig.copy(radarAudioRoute = RadarAudioRoute.FORCE_SPEAKER)
        val manager = createManager()
        val passingTarget = RadarTarget(
            targetId = 3,
            rangeMeters = 25f,
            approachSpeedMps = 3.0f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = -2.0f
        )
        val stateNone = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.NONE)
        val stateApproach = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(passingTarget)
        )

        manager.onRadarStateUpdated(stateNone)
        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(stateApproach)

        // Force Phone Speaker collapses gains to (1.0f, 1.0f) (TST-TRK-065.4)
        verify(exactly = 1) {
            mockSynthesizer.playApproach(
                any(),
                eq(RadarAudioRoute.FORCE_SPEAKER),
                eq(1.0f),
                eq(1.0f),
                match { kotlin.math.abs(it - 0.95f) < 0.01f }
            )
        }

        manager.release()
    }

    @Test
    fun playPreview_executesPreviewsCorrectly() {
        val manager = createManager()
        manager.playPreview(RadarAudioPreviewType.CENTERED)
        verify(atLeast = 1) { mockSynthesizer.playApproach(any(), any()) }

        manager.playPreview(RadarAudioPreviewType.PASSING)
        verify(atLeast = 1) { mockSynthesizer.playApproach(any(), any(), any(), any(), any()) }

        manager.playPreview(RadarAudioPreviewType.LANE_CHANGE)
        verify(atLeast = 1) { mockSynthesizer.playLaneChangeTick(any(), any(), any(), any()) }

        manager.release()
    }

    @Test
    fun onRadarStateUpdated_fastThreatEscalation_selectsFastApproachingTargetKinematics() {
        val manager = createManager()
        val slowTrailingCar = RadarTarget(
            targetId = 1,
            rangeMeters = 25f,
            approachSpeedMps = 4.0f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = 0.0f
        )
        val fastApproachingThreat = RadarTarget(
            targetId = 2,
            rangeMeters = 85f,
            approachSpeedMps = 25.0f,
            threatLevel = ThreatLevel.FAST_APPROACHING,
            lateralOffsetMeters = -2.0f
        )

        val stateInitial = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(slowTrailingCar)
        )
        val stateEscalation = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(slowTrailingCar, fastApproachingThreat)
        )

        manager.onRadarStateUpdated(stateInitial)
        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(stateEscalation)

        // Verifies fast threat alert uses target 2's kinematics (25 m/s -> ~1.28x pitch, x = -2.0m -> left pan 1.0f, 0.20f)
        // rather than the closer slow car (4 m/s -> ~0.96x pitch, centered 1.0f, 1.0f)
        verify(exactly = 1) {
            mockSynthesizer.playFastThreat(
                any(),
                any(),
                eq(1.0f),
                match { kotlin.math.abs(it - 0.20f) < 0.01f },
                match { it > 1.25f }
            )
        }

        manager.release()
    }

    @Test
    fun onRadarStateUpdated_whenSystemDefaultWithoutHeadphones_collapsesToCenteredStereo() {
        every { mockSynthesizer.isHeadphonesOrBluetoothConnected() } returns false
        currentConfig = currentConfig.copy(radarAudioRoute = RadarAudioRoute.SYSTEM_DEFAULT)
        val manager = createManager()
        val passingTarget = RadarTarget(
            targetId = 3,
            rangeMeters = 25f,
            approachSpeedMps = 15.0f,
            threatLevel = ThreatLevel.APPROACHING,
            lateralOffsetMeters = -2.0f
        )
        val stateNone = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.NONE)
        val stateApproach = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(passingTarget)
        )

        manager.onRadarStateUpdated(stateNone)
        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(stateApproach)

        // SYSTEM_DEFAULT without headphones collapses gains to (1.0f, 1.0f) (REQ-TRK-065.1, ATT-6709)
        verify(exactly = 1) {
            mockSynthesizer.playApproach(
                any(),
                eq(RadarAudioRoute.SYSTEM_DEFAULT),
                eq(1.0f),
                eq(1.0f),
                any()
            )
        }

        manager.release()
    }

    @Test
    fun onRadarStateUpdated_laneChangeCooldownAndMultiCar_preventsFlutterAndTracksAllTargets() {
        val manager = createManager()
        val car1InLane = RadarTarget(1, 30f, 10f, ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f)
        val car2InLane = RadarTarget(2, 45f, 12f, ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f)

        val state1 = RadarState(RadarConnectionState.CONNECTED, ThreatLevel.APPROACHING, listOf(car1InLane, car2InLane))
        manager.onRadarStateUpdated(state1)

        // Car 1 changes lane to passing (x = -2.0m) -> first cue
        mockCurrentTimeMs += 200L
        val car1Passing = car1InLane.copy(lateralOffsetMeters = -2.0f)
        manager.onRadarStateUpdated(state1.copy(targets = listOf(car1Passing, car2InLane)))
        verify(exactly = 1) { mockSynthesizer.playLaneChangeTick(any(), any(), eq(1.0f), any()) }

        // Car 1 jitters laterally between -1.4m and -1.8m within cooldown (< 3000 ms) -> zero additional ticks
        mockCurrentTimeMs += 300L
        val car1Jitter = car1InLane.copy(lateralOffsetMeters = -1.6f)
        manager.onRadarStateUpdated(state1.copy(targets = listOf(car1Jitter, car2InLane)))
        verify(exactly = 1) { mockSynthesizer.playLaneChangeTick(any(), any(), any(), any()) }

        // Car 2 changes lane to passing (x = 2.0m in LHT or -2.0m in RHT) -> second car triggers independent tick!
        mockCurrentTimeMs += 200L
        val car2Passing = car2InLane.copy(lateralOffsetMeters = -2.0f)
        manager.onRadarStateUpdated(state1.copy(targets = listOf(car1Jitter, car2Passing)))
        verify(exactly = 2) { mockSynthesizer.playLaneChangeTick(any(), any(), eq(1.0f), any()) }

        manager.release()
    }

    @Test
    fun releasePreviewSynthesizer_releasesPreviewSynthesizerCleanly() {
        // Calling releasePreviewSynthesizer when not initialized shouldn't throw
        RadarAlertManager.releasePreviewSynthesizer()
    }

    @Test
    fun reactiveConfigCaching_updatesConfigFromFlowWithoutSynchronousPerFrameQueries() {
        val configFlow = MutableStateFlow(currentConfig)
        every { mockDataStore.tuningConfigFlow } returns configFlow

        val manager = createManager()

        // Initial config alert mode is ALL_ALERTS
        val state1 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.NONE)
        val state2 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.APPROACHING)
        manager.onRadarStateUpdated(state1)
        manager.onRadarStateUpdated(state2)
        verify(exactly = 1) { mockSynthesizer.playApproach(any(), any()) }

        // Update flow to MUTED
        configFlow.value = currentConfig.copy(radarAudioAlertMode = RadarAudioAlertMode.MUTED)
        testScope.advanceUntilIdle()

        mockCurrentTimeMs += 1000L
        val state3 = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.FAST_APPROACHING)
        manager.onRadarStateUpdated(state3)

        // Muted mode must be respected from cache
        verify(exactly = 0) { mockSynthesizer.playFastThreat(any(), any()) }

        manager.release()
    }

    /**
     * TST-TRK-063.1: Verify default time provider is strictly positive and non-decreasing without throwing in JVM tests.
     */
    @Test
    fun testDefaultTimeProvider_usesMonotonicClock() {
        val time1 = RadarAlertManager.DEFAULT_TIME_PROVIDER()
        assertTrue("DEFAULT_TIME_PROVIDER must return positive timestamp", time1 > 0L)
        val time2 = RadarAlertManager.DEFAULT_TIME_PROVIDER()
        assertTrue("Monotonic clock must be non-decreasing", time2 >= time1)

        val manager = RadarAlertManager(mockContext, mockDataStore, mockSynthesizer, mockAudioManager, mockVibrator, mockHandler)
        manager.release()
    }

    /**
     * TST-TRK-063.1: Verify debounce cooldown is unaffected by backward wall-clock shifts (NTP / timezone).
     */
    @Test
    fun testDebounceCooldown_unaffectedByWallClockTimeShift() {
        var simulatedMonotonicMs = 100_000L
        val manager = RadarAlertManager(
            context = mockContext,
            tuningDataStore = mockDataStore,
            audioSynthesizer = mockSynthesizer,
            audioManager = mockAudioManager,
            vibrator = mockVibrator,
            handler = mockHandler,
            coroutineScope = testScope,
            timeProvider = { simulatedMonotonicMs }
        )

        val stateNone = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.NONE)
        val stateApproach = RadarState(connectionState = RadarConnectionState.CONNECTED, overallThreatLevel = ThreatLevel.APPROACHING)

        manager.onRadarStateUpdated(stateNone)
        manager.onRadarStateUpdated(stateApproach)
        verify(exactly = 1) { mockSynthesizer.playApproach(any(), any()) }

        // Monotonic clock advances by 850 ms (>= 800 ms debounce window)
        simulatedMonotonicMs += 850L
        manager.onRadarStateUpdated(stateNone)

        // Monotonic clock advances by another 850 ms (>= 800 ms debounce window)
        simulatedMonotonicMs += 850L
        manager.onRadarStateUpdated(stateApproach)

        // Must emit approach chime without being blocked by debounce
        verify(exactly = 2) { mockSynthesizer.playApproach(any(), any()) }

        manager.release()
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-TRK-105.3")
    fun laneStateHysteresis_smoothPullOutTickFiringRearmHysteresisAndThreeSiteStereoPanning_tstTrk105_3() {
        val manager = createManager()

        // 1. Smooth 6-Hz Kalman-filtered pull-out across 1.0..1.5 m intermediate frames MUST still fire lane-change tick once!
        val frames = listOf(
            RadarTarget(10, 28f, 12f, ThreatLevel.APPROACHING, lateralOffsetMeters = -0.10f, laneState = com.atrainingtracker.banalservice.devices.radar.LaneState.IN_RIDER_LANE),
            RadarTarget(10, 26f, 12f, ThreatLevel.APPROACHING, lateralOffsetMeters = -0.60f, laneState = com.atrainingtracker.banalservice.devices.radar.LaneState.IN_RIDER_LANE),
            RadarTarget(10, 24f, 12f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.25f, laneState = com.atrainingtracker.banalservice.devices.radar.LaneState.CHANGING_LANE),
            RadarTarget(10, 22f, 12f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.75f, laneState = com.atrainingtracker.banalservice.devices.radar.LaneState.CHANGING_LANE),
            RadarTarget(10, 20f, 12f, ThreatLevel.APPROACHING, lateralOffsetMeters = -2.05f, laneState = com.atrainingtracker.banalservice.devices.radar.LaneState.PASSING_LANE)
        )
        for (frame in frames) {
            mockCurrentTimeMs += 166L
            manager.onRadarStateUpdated(
                RadarState(RadarConnectionState.CONNECTED, ThreatLevel.APPROACHING, listOf(frame))
            )
        }
        verify(exactly = 1) { mockSynthesizer.playLaneChangeTick(any(), any(), eq(1.0f), match { kotlin.math.abs(it - 0.20f) < 0.01f }) }

        // 2. Boundary flutter at -0.95 m while laneState remains CHANGING_LANE (hysteresis dead-band) MUST NOT re-arm tick!
        mockCurrentTimeMs += 3_500L // past 3000 ms cooldown
        manager.onRadarStateUpdated(
            RadarState(
                RadarConnectionState.CONNECTED,
                ThreatLevel.APPROACHING,
                listOf(RadarTarget(10, 18f, 12f, ThreatLevel.APPROACHING, lateralOffsetMeters = -0.95f, laneState = com.atrainingtracker.banalservice.devices.radar.LaneState.CHANGING_LANE))
            )
        )
        mockCurrentTimeMs += 200L
        manager.onRadarStateUpdated(
            RadarState(
                RadarConnectionState.CONNECTED,
                ThreatLevel.APPROACHING,
                listOf(RadarTarget(10, 16f, 12f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.80f, laneState = com.atrainingtracker.banalservice.devices.radar.LaneState.CHANGING_LANE))
            )
        )
        verify(exactly = 1) { mockSynthesizer.playLaneChangeTick(any(), any(), any(), any()) }

        // 3. Genuine return to IN_RIDER_LANE (< 0.80 m) re-arms hasTriggeredTick cleanly -> next pull-out fires 2nd tick!
        mockCurrentTimeMs += 200L
        manager.onRadarStateUpdated(
            RadarState(
                RadarConnectionState.CONNECTED,
                ThreatLevel.APPROACHING,
                listOf(RadarTarget(10, 15f, 12f, ThreatLevel.APPROACHING, lateralOffsetMeters = -0.60f, laneState = com.atrainingtracker.banalservice.devices.radar.LaneState.IN_RIDER_LANE))
            )
        )
        mockCurrentTimeMs += 200L
        manager.onRadarStateUpdated(
            RadarState(
                RadarConnectionState.CONNECTED,
                ThreatLevel.APPROACHING,
                listOf(RadarTarget(10, 13f, 12f, ThreatLevel.APPROACHING, lateralOffsetMeters = -1.85f, laneState = com.atrainingtracker.banalservice.devices.radar.LaneState.CHANGING_LANE))
            )
        )
        verify(exactly = 2) { mockSynthesizer.playLaneChangeTick(any(), any(), any(), any()) }

        // 4. Approach & Fast-Threat stereo panning sites honor IN_RIDER_LANE hysteresis (centered 1.0/1.0 even at -1.15 m)
        mockCurrentTimeMs += 1_500L
        manager.onRadarStateUpdated(RadarState(RadarConnectionState.CONNECTED, ThreatLevel.NONE, emptyList()))
        mockCurrentTimeMs += 1_000L
        val inLaneDeadBandApproach = RadarTarget(
            11, 35f, 12f, ThreatLevel.APPROACHING,
            lateralOffsetMeters = -1.15f,
            laneState = com.atrainingtracker.banalservice.devices.radar.LaneState.IN_RIDER_LANE
        )
        manager.onRadarStateUpdated(RadarState(RadarConnectionState.CONNECTED, ThreatLevel.APPROACHING, listOf(inLaneDeadBandApproach)))
        verify(atLeast = 1) { mockSynthesizer.playApproach(any(), any(), eq(1.0f), eq(1.0f), any()) }

        mockCurrentTimeMs += 1_000L
        val inLaneDeadBandFast = RadarTarget(
            11, 20f, 22f, ThreatLevel.FAST_APPROACHING,
            lateralOffsetMeters = -1.15f,
            laneState = com.atrainingtracker.banalservice.devices.radar.LaneState.IN_RIDER_LANE
        )
        manager.onRadarStateUpdated(RadarState(RadarConnectionState.CONNECTED, ThreatLevel.FAST_APPROACHING, listOf(inLaneDeadBandFast)))
        verify(atLeast = 1) { mockSynthesizer.playFastThreat(any(), any(), eq(1.0f), eq(1.0f), any()) }

        manager.release()
    }

    @Test
    @Tst("TST-TRK-065.3")
    fun restoreRunnable_350msAfterChime_preservesLaneTrackStatesAndCooldown_tstTrk065_3() {
        val runnableSlot = slot<Runnable>()
        every { mockHandler.postDelayed(capture(runnableSlot), any()) } returns true
        val manager = createManager()

        val inLane = RadarTarget(7, 30f, 10f, ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f)
        val passing = inLane.copy(lateralOffsetMeters = -2.0f)
        manager.onRadarStateUpdated(RadarState(RadarConnectionState.CONNECTED, ThreatLevel.APPROACHING, listOf(inLane)))
        mockCurrentTimeMs += 200L
        manager.onRadarStateUpdated(RadarState(RadarConnectionState.CONNECTED, ThreatLevel.APPROACHING, listOf(passing)))
        verify(exactly = 1) { mockSynthesizer.playLaneChangeTick(any(), any(), eq(1.0f), any()) }
        assertTrue("Restore runnable must be scheduled after chime", runnableSlot.isCaptured)

        // Simulate 350ms post-chime restore firing while target 7 is still active
        mockCurrentTimeMs += RadarAlertManager.CHIME_DURATION_MS
        runnableSlot.captured.run()
        assertEquals("restoreRunnable must NOT wipe active laneTrackStates", 1, manager.laneTrackStateCount())

        // Lateral jitter within 3000ms cooldown must NOT trigger a duplicate tick
        mockCurrentTimeMs += 200L
        manager.onRadarStateUpdated(
            RadarState(RadarConnectionState.CONNECTED, ThreatLevel.APPROACHING, listOf(inLane.copy(lateralOffsetMeters = -0.5f)))
        )
        mockCurrentTimeMs += 200L
        manager.onRadarStateUpdated(
            RadarState(RadarConnectionState.CONNECTED, ThreatLevel.APPROACHING, listOf(inLane.copy(lateralOffsetMeters = -2.0f)))
        )
        verify(exactly = 1) { mockSynthesizer.playLaneChangeTick(any(), any(), any(), any()) }

        // Target departure prunes state via retainAll; stop() clears any remaining entries
        mockCurrentTimeMs += 200L
        manager.onRadarStateUpdated(RadarState(RadarConnectionState.CONNECTED, ThreatLevel.NONE, emptyList()))
        assertEquals(0, manager.laneTrackStateCount())

        manager.onRadarStateUpdated(RadarState(RadarConnectionState.CONNECTED, ThreatLevel.APPROACHING, listOf(inLane)))
        assertEquals(1, manager.laneTrackStateCount())
        manager.stop()
        assertEquals(0, manager.laneTrackStateCount())

        manager.release()
    }

    @Test
    @Tst("TST-TRK-063.3")
    fun speakerBoost_whenMaxVolumeZero_skipsBoostWithoutThrowing_tstTrk063_3() {
        every { mockAudioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) } returns 0
        currentConfig = currentConfig.copy(
            radarAudioRoute = RadarAudioRoute.FORCE_SPEAKER,
            radarSpeakerBoost = true,
            radarAlertVolume = 90
        )
        val manager = createManager()
        manager.onRadarStateUpdated(RadarState(RadarConnectionState.CONNECTED, ThreatLevel.NONE))
        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(RadarState(RadarConnectionState.CONNECTED, ThreatLevel.APPROACHING))

        verify(exactly = 1) { mockSynthesizer.playApproach(any(), any()) }
        verify(exactly = 0) { mockAudioManager.setStreamVolume(AudioManager.STREAM_MUSIC, any(), any()) }

        val controller = RadarAudioFocusBoostController(mockAudioManager, mockHandler)
        val attrs = RadarAudioSynthesizer.createAudioAttributes()
        assertTrue(controller.prepareAndScheduleRestore(controller.currentEpoch(), attrs, true, 90))
        assertFalse("Boost flag must remain false when maxVol == 0", controller.isBoostedForTest())
        verify(exactly = 0) { mockAudioManager.setStreamVolume(AudioManager.STREAM_MUSIC, any(), any()) }

        manager.release()
    }

    @Test
    @Tst("TST-TRK-063.6")
    fun configCollector_rethrowsCancellation_andAlertIpcRunsOutsideStateLockWithEpochGuard_tstTrk063_6() {
        // 1. CancellationException thrown by tuningConfigFlow must propagate so configJob ends cancelled (not swallowed)
        every { mockDataStore.tuningConfigFlow } returns flow {
            emit(currentConfig)
            throw CancellationException("structured cancel")
        }
        val cancelScope = TestScope()
        val cancelMgr = RadarAlertManager(
            context = mockContext,
            tuningDataStore = mockDataStore,
            audioSynthesizer = mockSynthesizer,
            audioManager = mockAudioManager,
            vibrator = mockVibrator,
            handler = mockHandler,
            coroutineScope = cancelScope,
            timeProvider = { mockCurrentTimeMs }
        )
        cancelScope.advanceUntilIdle()
        assertTrue(
            "configJob must be cancelled when CancellationException is thrown (not swallowed)",
            cancelMgr.isConfigJobCancelled()
        )
        cancelMgr.release()

        // 2. Binder IPC (Vibrator, AudioManager, AudioTrack) runs strictly outside stateLock
        val configFlow = MutableStateFlow(
            currentConfig.copy(
                radarAudioRoute = RadarAudioRoute.FORCE_SPEAKER,
                radarSpeakerBoost = true,
                radarHapticAlert = true
            )
        )
        every { mockDataStore.tuningConfigFlow } returns configFlow
        every { mockDataStore.getTuningConfig() } answers { configFlow.value }

        val manager = createManager()
        var lockHeldInVibrate = true
        var lockHeldInAudioManager = true
        var lockHeldInSynthesizer = true
        every { mockVibrator.vibrate(any<VibrationEffect>()) } answers {
            lockHeldInVibrate = manager.isStateLockHeld()
        }
        every { mockAudioManager.setStreamVolume(AudioManager.STREAM_MUSIC, any(), any()) } answers {
            lockHeldInAudioManager = manager.isStateLockHeld()
        }
        every { mockSynthesizer.playApproach(any(), any()) } answers {
            lockHeldInSynthesizer = manager.isStateLockHeld()
        }

        manager.onRadarStateUpdated(RadarState(RadarConnectionState.CONNECTED, ThreatLevel.NONE))
        mockCurrentTimeMs += 1000L
        manager.onRadarStateUpdated(RadarState(RadarConnectionState.CONNECTED, ThreatLevel.APPROACHING))

        assertFalse("stateLock must NOT be held during Vibrator IPC", lockHeldInVibrate)
        assertFalse("stateLock must NOT be held during AudioManager IPC", lockHeldInAudioManager)
        assertFalse("stateLock must NOT be held during AudioTrack playback", lockHeldInSynthesizer)

        // 3. Epoch guard suppresses racing boost/chime when stop() runs mid-dispatch (e.g. during vibrate)
        val raceAudioManager = mockk<AudioManager>(relaxed = true)
        every { raceAudioManager.getStreamVolume(AudioManager.STREAM_MUSIC) } returns 3
        every { raceAudioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) } returns 15
        val raceSynth = mockk<RadarAudioSynthesizer>(relaxed = true)
        val raceVibrator = mockk<Vibrator>(relaxed = true)
        lateinit var raceManager: RadarAlertManager
        every { raceVibrator.vibrate(any<VibrationEffect>()) } answers {
            raceManager.stop()
        }
        raceManager = RadarAlertManager(
            context = mockContext,
            tuningDataStore = mockDataStore,
            audioSynthesizer = raceSynth,
            audioManager = raceAudioManager,
            vibrator = raceVibrator,
            handler = mockHandler,
            coroutineScope = testScope,
            timeProvider = { mockCurrentTimeMs }
        )
        raceManager.onRadarStateUpdated(RadarState(RadarConnectionState.CONNECTED, ThreatLevel.NONE))
        mockCurrentTimeMs += 1000L
        raceManager.onRadarStateUpdated(RadarState(RadarConnectionState.CONNECTED, ThreatLevel.APPROACHING))
        verify(exactly = 0) { raceAudioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 14, any()) }
        verify(exactly = 0) { raceSynth.playApproach(any(), any()) }
        raceManager.release()

        manager.release()
    }

    @Test
    @Tst("TST-TRK-065.4")
    fun playAudioPreview_standaloneUsesAppContextFocusBoostRestoreAndHandlesDisposalRace_tstTrk065_4() {
        val mockActivityContext = mockk<Context>(relaxed = true)
        val mockAppContext = mockk<Context>(relaxed = true)
        every { mockActivityContext.applicationContext } returns mockAppContext

        val previewAudioManager = mockk<AudioManager>(relaxed = true)
        every { previewAudioManager.getStreamVolume(AudioManager.STREAM_MUSIC) } returns 3
        every { previewAudioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) } returns 15
        every { previewAudioManager.requestAudioFocus(any<AudioFocusRequest>()) } returns AudioManager.AUDIOFOCUS_REQUEST_GRANTED

        val previewHandler = mockk<Handler>(relaxed = true)
        val previewRestoreSlot = slot<Runnable>()
        every { previewHandler.postDelayed(capture(previewRestoreSlot), any()) } returns true

        val previewSynth = mockk<RadarAudioSynthesizer>(relaxed = true)
        every { previewSynth.audioAttributes } returns RadarAudioSynthesizer.createAudioAttributes()
        every { previewSynth.isHeadphonesOrBluetoothConnected() } returns false

        var capturedSynthCtx: Context? = null
        var capturedAmCtx: Context? = null
        RadarAlertManager.previewAudioManagerProvider = { ctx ->
            capturedAmCtx = ctx
            previewAudioManager
        }
        RadarAlertManager.previewSynthesizerFactory = { ctx, _ ->
            capturedSynthCtx = ctx
            previewSynth
        }
        RadarAlertManager.previewHandlerProvider = { previewHandler }

        val previewConfig = TuningConfig(
            radarAudioRoute = RadarAudioRoute.FORCE_SPEAKER,
            radarSpeakerBoost = true,
            radarAlertVolume = 90
        )

        // 1. Standalone preview (activeInstance == null) binds strictly to applicationContext and boosts + ducks
        RadarAlertManager.activeInstance = null
        RadarAlertManager.playAudioPreview(mockActivityContext, RadarAudioPreviewType.CENTERED, previewConfig)

        assertSame("Synthesizer must receive applicationContext, never Activity", mockAppContext, capturedSynthCtx)
        assertSame("AudioManager lookup must receive applicationContext", mockAppContext, capturedAmCtx)
        verify(exactly = 1) { previewAudioManager.requestAudioFocus(any<AudioFocusRequest>()) }
        verify(exactly = 1) { previewAudioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 14, 0) }
        verify(exactly = 1) { previewSynth.playApproach(any(), eq(RadarAudioRoute.FORCE_SPEAKER)) }
        assertTrue("Preview restore runnable must be scheduled", previewRestoreSlot.isCaptured)

        // 2. Executing 350ms restore runnable restores volume and abandons audio focus
        previewRestoreSlot.captured.run()
        verify(exactly = 1) { previewAudioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 3, 0) }
        verify(exactly = 1) { previewAudioManager.abandonAudioFocusRequest(any()) }

        // 3. releasePreviewSynthesizer() mid-boost immediately restores volume, abandons focus, and closes synth
        RadarAlertManager.playAudioPreview(mockActivityContext, RadarAudioPreviewType.FAST, previewConfig)
        RadarAlertManager.releasePreviewSynthesizer()
        verify(exactly = 2) { previewAudioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 3, 0) }
        verify(exactly = 1) { previewSynth.close() }

        // 4. previewGeneration disposal race: releasePreviewSynthesizer() during synthesis closes stale synth & skips playback
        val racedSynth = mockk<RadarAudioSynthesizer>(relaxed = true)
        every { racedSynth.audioAttributes } returns RadarAudioSynthesizer.createAudioAttributes()
        RadarAlertManager.previewSynthesizerFactory = { _, _ ->
            RadarAlertManager.releasePreviewSynthesizer()
            racedSynth
        }
        RadarAlertManager.playAudioPreview(mockActivityContext, RadarAudioPreviewType.CENTERED, previewConfig)
        verify(exactly = 1) { racedSynth.close() }
        verify(exactly = 0) { racedSynth.playApproach(any(), any()) }
    }
}
