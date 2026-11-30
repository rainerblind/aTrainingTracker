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

package com.atrainingtracker.trainingtracker.tracker

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Looper
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.odometry.MultisportTelemetryAnchor
import com.atrainingtracker.banalservice.odometry.VehicleDrivingBridge
import com.atrainingtracker.banalservice.odometry.VehicleDrivingEvent
import com.atrainingtracker.banalservice.odometry.VehicleDrivingTriggerReason
import com.atrainingtracker.trainingtracker.settings.InMemoryPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * Unit & integration verification suite for [VehicleDrivingAlertManager] and
 * [VehicleDrivingAlertStateRepository] (`REQ-TRK-100.1`..`REQ-TRK-100.4`, `TST-TRK-100.1`..`TST-TRK-100.4`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VehicleDrivingAlertManagerTest {

    private lateinit var context: Context
    private lateinit var testScope: TestScope
    private lateinit var tuningDataStore: TuningPreferencesDataStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        testScope = TestScope(UnconfinedTestDispatcher())
        tuningDataStore = TuningPreferencesDataStore.createForTesting(
            context = context,
            testScope = testScope,
            dataStoreOverride = InMemoryPreferencesDataStore()
        )
        TuningPreferencesDataStore.setInstanceForTesting(tuningDataStore)
        VehicleDrivingAlertStateRepository.clearAlert()
        VehicleDrivingAlertManager.activeInstance = null
    }

    @After
    fun tearDown() {
        VehicleDrivingAlertManager.activeInstance?.close()
        VehicleDrivingAlertManager.activeInstance = null
        VehicleDrivingAlertStateRepository.clearAlert()
        TuningPreferencesDataStore.setInstanceForTesting(null)
    }

    private fun advanceChimeToTtsDelay() {
        Shadows.shadowOf(Looper.getMainLooper())
            .idleFor(Duration.ofMillis(VehicleDrivingAlertManager.TTS_AFTER_CHIME_DELAY_MS))
    }

    private fun sampleEvent(): VehicleDrivingEvent {
        val exitAnchor = MultisportTelemetryAnchor(1_700_000_000_000L, 1800, 1830, 8200.0)
        val confirmedAnchor = MultisportTelemetryAnchor(1_700_000_030_000L, 1830, 1860, 8650.0)
        return VehicleDrivingEvent(
            preDriveExitAnchor = exitAnchor,
            confirmedAnchor = confirmedAnchor,
            detectedSpeedMps = 14.5,
            triggerReason = VehicleDrivingTriggerReason.RUN_EXCEEDED_SPEED_CEILING,
            observedGradePercent = 0.2,
            hadPriorActiveBikeHardware = false
        )
    }

    @Test
    fun testDrivingDetected_whenEnabledAndTracking_postsHighPriorityNotificationAudioTtsAndBanner_tstTrk100_1() {
        val audioManager = mockk<AudioManager>(relaxed = true)
        every { audioManager.ringerMode } returns AudioManager.RINGER_MODE_NORMAL
        every { audioManager.requestAudioFocus(any<android.media.AudioFocusRequest>()) } returns
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED

        val vibrator = mockk<Vibrator>(relaxed = true)
        every { vibrator.hasVibrator() } returns true

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val postedNotifications = mutableListOf<Notification>()
        var cancelCount = 0
        var stopBroadcastCount = 0
        var chimeCount = 0
        var spokenPrompt: String? = null
        var ttsCompletionCallback: (() -> Unit)? = null

        val manager = VehicleDrivingAlertManager(
            context = context,
            tuningDataStore = tuningDataStore,
            audioManager = audioManager,
            vibrator = vibrator,
            notificationManager = nm,
            coroutineScope = testScope,
            isTrackingProvider = { true },
            stopTrackingDispatcher = { stopBroadcastCount++ },
            dismissDetectorAction = {},
            isDetectorDismissedProvider = { false },
            chimePlayer = { chimeCount++ },
            ttsSpeaker = { prompt, onDone ->
                spokenPrompt = prompt
                ttsCompletionCallback = onDone
            },
            notificationPoster = { postedNotifications.add(it) },
            notificationCanceller = { cancelCount++ },
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )

        manager.start()
        manager.handleBroadcastIntent(VehicleDrivingBridge.toIntent(sampleEvent(), context.packageName))

        assertHighPriorityLockScreenNotification(nm, postedNotifications)
        assertTrue(VehicleDrivingAlertStateRepository.alertState.value.isActive)
        assertEquals(1, chimeCount)
        assertNull("TTS must be sequenced after the attention chime finishes", spokenPrompt)
        verify(exactly = 1) { vibrator.vibrate(any<android.os.VibrationEffect>()) }
        verify(exactly = 1) { audioManager.requestAudioFocus(any<android.media.AudioFocusRequest>()) }
        assertEquals("Alert-only: must never silently stop tracking", 0, stopBroadcastCount)

        advanceChimeToTtsDelay()
        assertEquals(context.getString(R.string.vehicle_driving_tts_prompt), spokenPrompt)

        assertNotNull(ttsCompletionCallback)
        ttsCompletionCallback?.invoke()
        verify(exactly = 1) { audioManager.abandonAudioFocusRequest(any()) }

        manager.close()
        assertTrue(cancelCount >= 1)
    }

    private fun assertHighPriorityLockScreenNotification(
        nm: NotificationManager,
        postedNotifications: List<Notification>
    ) {
        val channel = nm.getNotificationChannel(VehicleDrivingAlertManager.NOTIFICATION_CHANNEL_VEHICLE_DRIVING_ALERT)
        assertNotNull("Dedicated high-priority notification channel must exist", channel)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        assertEquals(Notification.VISIBILITY_PUBLIC, channel.lockscreenVisibility)
        assertNull("Channel sound must be silent so manager gates audio/DND", channel.sound)
        assertFalse("Channel vibration must be disabled so manager gates haptics/DND", channel.shouldVibrate())

        assertEquals(1, postedNotifications.size)
        val notification = postedNotifications.single()
        assertSilentReminderNotification(notification)
        // sampleEvent() carries an eligible pre-drive exit anchor (1830s >= 30s) -> 3 actions (REQ-WKO-041.4)
        assertEquals(3, notification.actions.size)
        assertEquals(
            context.getString(R.string.vehicle_driving_action_stop_and_trim),
            notification.actions[0].title.toString()
        )
        assertEquals(
            context.getString(R.string.vehicle_driving_action_stop_only),
            notification.actions[1].title.toString()
        )
        assertEquals(
            context.getString(R.string.vehicle_driving_action_not_driving),
            notification.actions[2].title.toString()
        )
    }

    @Suppress("DEPRECATION")
    private fun assertSilentReminderNotification(notification: Notification) {
        assertEquals(NotificationCompat.VISIBILITY_PUBLIC, notification.visibility)
        assertEquals(NotificationCompat.CATEGORY_REMINDER, notification.category)
        assertNull("Notification must not emit its own sound", notification.sound)
        assertNull("Notification must not emit its own vibration pattern", notification.vibrate)
        assertEquals("Notification must not set DEFAULT_SOUND/DEFAULT_VIBRATE", 0, notification.defaults)
    }

    @Test
    fun testDrivingDetected_respectsDoNotDisturbMutedRingerAndAudioSubToggle_tstTrk100_1() = runTest {
        val audioManager = mockk<AudioManager>(relaxed = true)
        val vibrator = mockk<Vibrator>(relaxed = true)
        every { vibrator.hasVibrator() } returns true
        val mockNm = mockk<NotificationManager>(relaxed = true)

        var chimeCount = 0
        var ttsCount = 0
        val posted = mutableListOf<Notification>()

        val manager = VehicleDrivingAlertManager(
            context = context,
            tuningDataStore = tuningDataStore,
            audioManager = audioManager,
            vibrator = vibrator,
            notificationManager = mockNm,
            coroutineScope = testScope,
            isTrackingProvider = { true },
            stopTrackingDispatcher = {},
            dismissDetectorAction = {},
            isDetectorDismissedProvider = { false },
            chimePlayer = { chimeCount++ },
            ttsSpeaker = { _, onDone ->
                ttsCount++
                onDone()
            },
            notificationPoster = { posted.add(it) },
            notificationCanceller = {},
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )

        // Case A: System Do-Not-Disturb active -> suppresses audio, TTS, and vibration; silent CATEGORY_REMINDER
        every { mockNm.currentInterruptionFilter } returns NotificationManager.INTERRUPTION_FILTER_PRIORITY
        every { audioManager.ringerMode } returns AudioManager.RINGER_MODE_NORMAL
        manager.onVehicleDrivingDetected(sampleEvent())
        advanceChimeToTtsDelay()
        assertEquals(1, posted.size)
        assertSilentReminderNotification(posted.last())
        assertEquals(0, chimeCount)
        assertEquals(0, ttsCount)
        verify(exactly = 0) { vibrator.vibrate(any<android.os.VibrationEffect>()) }

        // Case B: DND off + Vibrate ringer -> vibrates, suppresses chime & TTS
        every { mockNm.currentInterruptionFilter } returns NotificationManager.INTERRUPTION_FILTER_ALL
        every { audioManager.ringerMode } returns AudioManager.RINGER_MODE_VIBRATE
        manager.onVehicleDrivingDetected(sampleEvent())
        advanceChimeToTtsDelay()
        assertEquals(2, posted.size)
        assertSilentReminderNotification(posted.last())
        assertEquals(0, chimeCount)
        assertEquals(0, ttsCount)
        verify(exactly = 1) { vibrator.vibrate(any<android.os.VibrationEffect>()) }

        // Case C: Audio & Voice Prompt sub-toggle disabled -> silent notification + banner only
        every { audioManager.ringerMode } returns AudioManager.RINGER_MODE_NORMAL
        tuningDataStore.updateCarDrivingReminderAudioEnabled(false)
        manager.onVehicleDrivingDetected(sampleEvent())
        advanceChimeToTtsDelay()
        assertEquals(3, posted.size)
        assertSilentReminderNotification(posted.last())
        assertEquals(0, chimeCount)
        assertEquals(0, ttsCount)
        verify(exactly = 1) { vibrator.vibrate(any<android.os.VibrationEffect>()) }

        manager.close()
    }

    @Test
    fun testStopTrackingActionAndManualStop_clearBannerCancelNotificationAndDispatchStop_tstTrk100_2() {
        val audioManager = mockk<AudioManager>(relaxed = true)
        every { audioManager.ringerMode } returns AudioManager.RINGER_MODE_NORMAL
        every { audioManager.requestAudioFocus(any<android.media.AudioFocusRequest>()) } returns
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED

        var cancelCount = 0
        var stopBroadcastCount = 0

        val manager = VehicleDrivingAlertManager(
            context = context,
            tuningDataStore = tuningDataStore,
            audioManager = audioManager,
            vibrator = mockk(relaxed = true),
            notificationManager = mockk(relaxed = true),
            coroutineScope = testScope,
            isTrackingProvider = { true },
            stopTrackingDispatcher = { stopBroadcastCount++ },
            dismissDetectorAction = {},
            isDetectorDismissedProvider = { false },
            chimePlayer = {},
            ttsSpeaker = { _, _ -> /* keep focus held until user acts */ },
            notificationPoster = {},
            notificationCanceller = { cancelCount++ },
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )

        manager.start()
        manager.onVehicleDrivingDetected(sampleEvent())
        assertTrue(VehicleDrivingAlertStateRepository.alertState.value.isActive)

        // Criterion 2a: Tap "Stop Tracking" via notification PendingIntent broadcast
        manager.handleBroadcastIntent(Intent(VehicleDrivingAlertManager.ACTION_STOP_TRACKING_FROM_ALERT))
        assertFalse(VehicleDrivingAlertStateRepository.alertState.value.isActive)
        assertEquals(1, cancelCount)
        assertEquals(1, stopBroadcastCount)
        verify(exactly = 1) { audioManager.abandonAudioFocusRequest(any()) }

        // Criterion 2b: Manual workout stop auto-cancels notification and banner
        manager.onVehicleDrivingDetected(sampleEvent())
        assertTrue(VehicleDrivingAlertStateRepository.alertState.value.isActive)
        manager.onTrackingStopped()
        assertFalse(VehicleDrivingAlertStateRepository.alertState.value.isActive)
        assertEquals(2, cancelCount)

        manager.close()
    }

    @Test
    fun testDismissNotDrivingAction_suppressesRemainderOfWorkoutWithoutStoppingTracking_tstTrk100_3() {
        var cancelCount = 0
        var stopBroadcastCount = 0
        var dismissDetectorCount = 0
        val posted = mutableListOf<Notification>()

        val manager = VehicleDrivingAlertManager(
            context = context,
            tuningDataStore = tuningDataStore,
            audioManager = mockk(relaxed = true),
            vibrator = mockk(relaxed = true),
            notificationManager = mockk(relaxed = true),
            coroutineScope = testScope,
            isTrackingProvider = { true },
            stopTrackingDispatcher = { stopBroadcastCount++ },
            dismissDetectorAction = { dismissDetectorCount++ },
            isDetectorDismissedProvider = { false },
            chimePlayer = {},
            ttsSpeaker = { _, onDone -> onDone() },
            notificationPoster = { posted.add(it) },
            notificationCanceller = { cancelCount++ },
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )

        manager.start()
        manager.onVehicleDrivingDetected(sampleEvent())
        assertEquals(1, posted.size)
        assertTrue(VehicleDrivingAlertStateRepository.alertState.value.isActive)

        // Criterion 3: Tap "I'm not driving" (synchronized banner/notification path)
        VehicleDrivingAlertManager.handleDismissNotDrivingAction(context)
        assertFalse(VehicleDrivingAlertStateRepository.alertState.value.isActive)
        assertEquals(1, cancelCount)
        assertEquals(1, dismissDetectorCount)
        assertEquals("Dismissing must NEVER stop tracking", 0, stopBroadcastCount)

        // Further driving events in the SAME workout are suppressed
        manager.onVehicleDrivingDetected(sampleEvent())
        assertEquals(1, posted.size)
        assertFalse(VehicleDrivingAlertStateRepository.alertState.value.isActive)

        // Starting a fresh workout after onTrackingStopped() re-enables alerts
        manager.onTrackingStopped()
        manager.onVehicleDrivingDetected(sampleEvent())
        assertEquals(2, posted.size)
        assertTrue(VehicleDrivingAlertStateRepository.alertState.value.isActive)

        manager.close()
    }

    @Test
    fun testSettingsOptOut_disabledReminderSuppressesNotificationsAudioAndBanner_tstTrk100_4() = runTest {
        tuningDataStore.updateCarDrivingReminderEnabled(false)

        val posted = mutableListOf<Notification>()
        var chimeCount = 0
        var ttsCount = 0

        val manager = VehicleDrivingAlertManager(
            context = context,
            tuningDataStore = tuningDataStore,
            audioManager = mockk(relaxed = true),
            vibrator = mockk(relaxed = true),
            notificationManager = mockk(relaxed = true),
            coroutineScope = testScope,
            isTrackingProvider = { true },
            stopTrackingDispatcher = {},
            dismissDetectorAction = {},
            isDetectorDismissedProvider = { false },
            chimePlayer = { chimeCount++ },
            ttsSpeaker = { _, onDone ->
                ttsCount++
                onDone()
            },
            notificationPoster = { posted.add(it) },
            notificationCanceller = {},
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )

        manager.start()
        val intent = VehicleDrivingBridge.toIntent(sampleEvent(), context.packageName)
        manager.handleBroadcastIntent(intent)

        // Criterion 4: Zero notifications, audio/TTS, or Cockpit banner
        assertTrue(posted.isEmpty())
        assertEquals(0, chimeCount)
        assertEquals(0, ttsCount)
        assertFalse(VehicleDrivingAlertStateRepository.alertState.value.isActive)

        manager.close()
    }

    @Test
    fun testDismissBeforeChimeDelay_cancelsPendingDelayedTtsAndAbandonsAudioFocus_tstTrk100_3() {
        val audioManager = mockk<AudioManager>(relaxed = true)
        every { audioManager.ringerMode } returns AudioManager.RINGER_MODE_NORMAL
        every { audioManager.requestAudioFocus(any<android.media.AudioFocusRequest>()) } returns
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED

        var chimeCount = 0
        var ttsCount = 0
        val manager = VehicleDrivingAlertManager(
            context = context,
            tuningDataStore = tuningDataStore,
            audioManager = audioManager,
            vibrator = mockk(relaxed = true),
            notificationManager = mockk(relaxed = true),
            coroutineScope = testScope,
            isTrackingProvider = { true },
            stopTrackingDispatcher = {},
            dismissDetectorAction = {},
            isDetectorDismissedProvider = { false },
            chimePlayer = { chimeCount++ },
            ttsSpeaker = { _, onDone ->
                ttsCount++
                onDone()
            },
            notificationPoster = {},
            notificationCanceller = {},
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )

        manager.start()
        manager.onVehicleDrivingDetected(sampleEvent())
        assertEquals(1, chimeCount)
        assertEquals(0, ttsCount)

        manager.onUserDismissNotDrivingRequested()
        verify(exactly = 1) { audioManager.abandonAudioFocusRequest(any()) }

        advanceChimeToTtsDelay()
        assertEquals("Dismissing before chime delay completes must cancel queued TTS", 0, ttsCount)

        manager.close()
    }

    @Test
    fun testTtsInitError_releasesFailedTtsAndAbandonsAudioFocusImmediately_tstTrk100_1() {
        val audioManager = mockk<AudioManager>(relaxed = true)
        every { audioManager.ringerMode } returns AudioManager.RINGER_MODE_NORMAL
        every { audioManager.requestAudioFocus(any<android.media.AudioFocusRequest>()) } returns
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED

        val firstTts = mockk<TextToSpeech>(relaxed = true)
        val secondTts = mockk<TextToSpeech>(relaxed = true)
        every { secondTts.setLanguage(any()) } returns TextToSpeech.LANG_AVAILABLE
        every { secondTts.speak(any(), any(), any(), any()) } returns TextToSpeech.SUCCESS

        val initListeners = mutableListOf<TextToSpeech.OnInitListener>()
        val createdInstances = listOf(firstTts, secondTts)
        var factoryCalls = 0

        val manager = VehicleDrivingAlertManager(
            context = context,
            tuningDataStore = tuningDataStore,
            audioManager = audioManager,
            vibrator = mockk(relaxed = true),
            notificationManager = mockk(relaxed = true),
            coroutineScope = testScope,
            isTrackingProvider = { true },
            stopTrackingDispatcher = {},
            dismissDetectorAction = {},
            isDetectorDismissedProvider = { false },
            chimePlayer = {},
            ttsFactory = { _, listener ->
                initListeners.add(listener)
                createdInstances[factoryCalls++]
            },
            chimeToTtsDelayMs = 0L,
            notificationPoster = {},
            notificationCanceller = {},
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )

        manager.start()
        manager.onVehicleDrivingDetected(sampleEvent())
        assertEquals(1, factoryCalls)
        assertTrue(manager.hasAllocatedTts())

        // Simulate TextToSpeech engine init failure -> must release failed instance & abandon audio focus immediately
        initListeners[0].onInit(TextToSpeech.ERROR)
        verify(exactly = 1) { firstTts.shutdown() }
        assertFalse("Failed TextToSpeech instance must be released immediately", manager.hasAllocatedTts())
        verify(exactly = 1) { audioManager.abandonAudioFocusRequest(any()) }

        // Subsequent alert retries cleanly with a fresh TextToSpeech instance
        manager.onVehicleDrivingDetected(sampleEvent())
        assertEquals(2, factoryCalls)
        assertTrue(manager.hasAllocatedTts())
        initListeners[1].onInit(TextToSpeech.SUCCESS)
        verify(exactly = 1) {
            secondTts.speak(
                context.getString(R.string.vehicle_driving_tts_prompt),
                TextToSpeech.QUEUE_FLUSH,
                any(),
                any()
            )
        }

        manager.close()
    }

    @Test
    fun testInit_loadsInitialConfigOnceWithoutDuplicateDataStoreRead_tstTrk100_4() {
        val mockStore = mockk<TuningPreferencesDataStore>(relaxed = true)
        every { mockStore.getTuningConfig() } returns com.atrainingtracker.trainingtracker.settings.TuningConfig()
        every { mockStore.tuningConfigFlow } returns kotlinx.coroutines.flow.emptyFlow()

        val manager = VehicleDrivingAlertManager(
            context = context,
            tuningDataStore = mockStore,
            audioManager = mockk(relaxed = true),
            vibrator = mockk(relaxed = true),
            notificationManager = mockk(relaxed = true),
            coroutineScope = testScope,
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )

        verify(exactly = 1) { mockStore.getTuningConfig() }
        manager.close()
    }

    @Test
    fun testDrivingDetected_ineligibleAnchorPostsTwoActionNotification_tstWko041_4() {
        val posted = mutableListOf<Notification>()
        val manager = VehicleDrivingAlertManager(
            context = context,
            tuningDataStore = tuningDataStore,
            audioManager = mockk(relaxed = true),
            vibrator = mockk(relaxed = true),
            notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager,
            coroutineScope = testScope,
            isTrackingProvider = { true },
            stopTrackingDispatcher = {},
            dismissDetectorAction = {},
            isDetectorDismissedProvider = { false },
            chimePlayer = {},
            ttsSpeaker = { _, done -> done() },
            notificationPoster = { posted.add(it) },
            notificationCanceller = {},
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )

        val ineligible = VehicleDrivingEvent(
            preDriveExitAnchor = MultisportTelemetryAnchor(1_700_000_000_000L, 10, 10, 80.0),
            confirmedAnchor = MultisportTelemetryAnchor(1_700_000_030_000L, 40, 40, 500.0),
            detectedSpeedMps = 18.0,
            triggerReason = VehicleDrivingTriggerReason.RUN_EXCEEDED_SPEED_CEILING,
            observedGradePercent = 0.0,
            hadPriorActiveBikeHardware = false
        )
        manager.start()
        manager.onVehicleDrivingDetected(ineligible)

        assertEquals(1, posted.size)
        val notification = posted.single()
        assertEquals(2, notification.actions.size)
        assertEquals(
            context.getString(R.string.vehicle_driving_action_stop_tracking),
            notification.actions[0].title.toString()
        )
        assertEquals(
            context.getString(R.string.vehicle_driving_action_not_driving),
            notification.actions[1].title.toString()
        )
        assertFalse(VehicleDrivingAlertStateRepository.alertState.value.canStopAndTrim)
        manager.close()
    }

    @Test
    fun testStopAndTrimBroadcastAndClose_armsAndClearsPendingTrimAnchor_tstWko041_2() {
        var stopCount = 0
        VehicleDrivingStopTrimCoordinator.onSessionStarted(42)

        val manager = VehicleDrivingAlertManager(
            context = context,
            tuningDataStore = tuningDataStore,
            audioManager = mockk(relaxed = true),
            vibrator = mockk(relaxed = true),
            notificationManager = mockk(relaxed = true),
            coroutineScope = testScope,
            isTrackingProvider = { true },
            stopTrackingDispatcher = { stopCount++ },
            dismissDetectorAction = {},
            isDetectorDismissedProvider = { false },
            chimePlayer = {},
            ttsSpeaker = { _, done -> done() },
            notificationPoster = {},
            notificationCanceller = {},
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        manager.start()
        val evt = sampleEvent()
        manager.onVehicleDrivingDetected(evt)
        assertTrue(VehicleDrivingAlertStateRepository.alertState.value.canStopAndTrim)

        manager.handleBroadcastIntent(Intent(VehicleDrivingStopTrimCoordinator.ACTION_STOP_AND_TRIM_FROM_ALERT))
        assertEquals(1, stopCount)
        assertFalse(VehicleDrivingAlertStateRepository.alertState.value.isActive)
        assertEquals(evt.preDriveExitAnchor, VehicleDrivingStopTrimCoordinator.peekPendingTrimRequest()?.anchor)

        // Closing manager clears any remaining unconsumed pending trim anchor
        manager.close()
        assertNull(VehicleDrivingStopTrimCoordinator.peekPendingTrimRequest())
    }
}
