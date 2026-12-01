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

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.odometry.VehicleDrivingBridge
import com.atrainingtracker.banalservice.odometry.VehicleDrivingEvent
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.settings.safeDataStoreScope
import com.atrainingtracker.util.LifecycleUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/**
 * Coordinates live car-driving alerts during active workouts (`REQ-TRK-100`, `REQ-WKO-044.5`):
 * retains strictly `applicationContext`, starts config collection on [start], rethrows
 * [CancellationException], uses monotonic TTS utterance IDs and generation guards, executes all
 * Binder IPC outside [lock], and releases audio resources on [onTrackingStopped] and [close].
 */
@Suppress("TooGenericExceptionCaught")
class VehicleDrivingAlertManager @JvmOverloads constructor(
    context: Context,
    private val tuningDataStore: TuningPreferencesDataStore? = null,
    audioManager: AudioManager? = null,
    vibrator: Vibrator? = null,
    notificationManager: NotificationManager? = null,
    handler: Handler? = null,
    private val coroutineScope: CoroutineScope = safeDataStoreScope(Dispatchers.Default, TAG),
    private val isTrackingProvider: () -> Boolean = { TrainingApplication.isTracking() },
    private val stopTrackingDispatcher: (() -> Unit)? = null,
    private val dismissDetectorAction: () -> Unit = {
        BANALService.dismissActiveVehicleDrivingAlertForCurrentWorkout()
    },
    private val isDetectorDismissedProvider: () -> Boolean = { BANALService.isActiveVehicleDrivingAlertDismissed() },
    private val chimePlayer: (() -> Unit)? = null,
    private val ttsSpeaker: ((String, () -> Unit) -> Unit)? = null,
    private val ttsFactory: ((Context, TextToSpeech.OnInitListener) -> TextToSpeech)? = null,
    private val chimeToTtsDelayMs: Long = TTS_AFTER_CHIME_DELAY_MS,
    private val notificationPoster: ((Notification) -> Unit)? = null,
    private val notificationCanceller: (() -> Unit)? = null,
    private val sdkInt: Int = Build.VERSION.SDK_INT
) : AutoCloseable {

    companion object {
        private const val TAG = "VehicleDrivingAlertMgr"

        const val NOTIFICATION_CHANNEL_VEHICLE_DRIVING_ALERT = "vehicle_driving_alert"
        const val NOTIFICATION_ID_VEHICLE_DRIVING_ALERT = 8050

        const val ACTION_STOP_TRACKING_FROM_ALERT =
            "com.atrainingtracker.trainingtracker.VEHICLE_DRIVING_STOP_TRACKING"
        const val ACTION_DISMISS_NOT_DRIVING =
            "com.atrainingtracker.trainingtracker.VEHICLE_DRIVING_NOT_DRIVING"

        private const val CHIME_VOLUME = 90
        private const val CHIME_DURATION_MS = 250
        internal const val TTS_AFTER_CHIME_DELAY_MS = 300L
        private const val AUDIO_FOCUS_SAFETY_TIMEOUT_MS = 10_000L
        private const val TTS_UTTERANCE_PREFIX = "att_vehicle_driving_alert_"

        @Volatile
        @JvmStatic
        var activeInstance: VehicleDrivingAlertManager? = null
            internal set

        /** Safe lifecycle hook for `TrackerService.onCreate()`, closing on `start()` failure (`REQ-WKO-044.5`). */
        @JvmStatic
        fun createAndStart(context: Context): VehicleDrivingAlertManager? {
            var manager: VehicleDrivingAlertManager? = null
            return try {
                manager = VehicleDrivingAlertManager(context)
                manager.start()
                manager
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to initialize VehicleDrivingAlertManager", t)
                runCatching { manager?.close() }
                null
            }
        }

        /** Safe lifecycle hook for `TrackerService.stopTrackingControllersAndTransientState()`. */
        @JvmStatic
        fun onTrackerServiceStopped(manager: VehicleDrivingAlertManager?, fromOnDestroy: Boolean) {
            if (manager == null) return
            try { if (fromOnDestroy) manager.close() else manager.onTrackingStopped() }
            catch (t: Throwable) { Log.w(TAG, "Error stopping VehicleDrivingAlertManager", t) }
        }

        /** Synchronized `"Stop Tracking"` entry point for Cockpit banner & ViewModels (`REQ-TRK-100.2`). */
        @JvmStatic
        fun handleStopTrackingAction(context: Context) {
            VehicleDrivingStopTrimCoordinator.clearPendingTrimAnchor()
            dispatchStopActionInternal(context)
        }

        /** Synchronized `"Stop & Trim"` stop dispatch preserving the armed pending anchor (`REQ-WKO-041.2`). */
        @JvmStatic
        internal fun handleStopAndTrimAction(context: Context) = dispatchStopActionInternal(context)

        private fun dispatchStopActionInternal(context: Context) {
            activeInstance?.let { it.onUserStopKeepingPendingTrim(); return }
            VehicleDrivingAlertStateRepository.clearAlert()
            cancelNotificationSafe(context)
            dispatchStopTrackingBroadcast(context)
        }

        /** Synchronized `"I'm not driving"` entry point for Cockpit banner & ViewModels (`REQ-TRK-100.3`). */
        @JvmStatic
        fun handleDismissNotDrivingAction(context: Context) {
            VehicleDrivingStopTrimCoordinator.clearPendingTrimAnchor()
            activeInstance?.let { it.onUserDismissNotDrivingRequested(); return }
            VehicleDrivingAlertStateRepository.clearAlert()
            cancelNotificationSafe(context)
            BANALService.dismissActiveVehicleDrivingAlertForCurrentWorkout()
        }

        internal fun ensureNotificationChannel(
            context: Context,
            notificationManager: NotificationManager?,
            sdkInt: Int = Build.VERSION.SDK_INT
        ) = VehicleDrivingAlertPlatformHelper.ensureNotificationChannel(context, notificationManager, sdkInt)

        private fun dispatchStopTrackingBroadcast(context: Context) {
            try {
                val appCtx = context.applicationContext ?: context
                appCtx.sendBroadcast(Intent(TrainingApplication.REQUEST_STOP_TRACKING).setPackage(appCtx.packageName))
            } catch (t: Throwable) { Log.w(TAG, "Failed to dispatch REQUEST_STOP_TRACKING broadcast", t) }
        }

        private fun cancelNotificationSafe(context: Context) {
            try { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_VEHICLE_DRIVING_ALERT) }
            catch (t: Throwable) { Log.w(TAG, "Failed to cancel vehicle driving alert notification", t) }
        }
    }

    private val appContext: Context = context.applicationContext ?: context
    private val lock = Any()
    private val utteranceSeq = AtomicLong(0L)
    private var isStarted = false
    private var isClosed = false
    private var isReceiverRegistered = false
    private var isDismissedForCurrentSession = false
    private var latestEvent: VehicleDrivingEvent? = null

    private val actualDataStore: TuningPreferencesDataStore? by lazy {
        tuningDataStore ?: safeGet { TuningPreferencesDataStore.getInstance(appContext) }
    }

    @Volatile
    private var reminderEnabled: Boolean = TuningPreferencesDefaults.DEFAULT_CAR_DRIVING_REMINDER_ENABLED

    @Volatile
    private var audioEnabled: Boolean = TuningPreferencesDefaults.DEFAULT_CAR_DRIVING_REMINDER_AUDIO_ENABLED

    private var configJob: Job? = null

    private val audioManager: AudioManager? =
        audioManager ?: safeGet { appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }

    @Suppress("DEPRECATION")
    private val vibrator: Vibrator? =
        vibrator ?: safeGet { appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator }

    private val notificationManager: NotificationManager? = notificationManager
        ?: safeGet { appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager }

    private val handler: Handler? = handler ?: safeGet { Handler(Looper.getMainLooper()) }

    private inline fun <T> safeGet(block: () -> T): T? = try { block() } catch (_: Throwable) { null }

    private var activeFocusRequest: AudioFocusRequest? = null
    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { /* transient ducking */ }
    private var toneGenerator: ToneGenerator? = null
    private var textToSpeech: TextToSpeech? = null
    private var isTtsReady = false
    private var pendingTtsInitReady = false
    private var ttsGeneration = 0L
    private var activeUtteranceId: String? = null
    private var pendingTtsPrompt: String? = null
    private var pendingDelayedTtsRunnable: Runnable? = null

    private val abandonFocusRunnable = Runnable { clearAudioFocus() }

    private val alertReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) { handleBroadcastIntent(intent) }
    }

    init {
        val initialConfig = loadInitialConfig()
        reminderEnabled = initialConfig.carDrivingReminderEnabled
        audioEnabled = initialConfig.carDrivingReminderAudioEnabled
    }

    /** Registers internal broadcast receiver and starts config collection outside [lock] IPC (`REQ-WKO-044.5`). */
    fun start() {
        val shouldRegister = synchronized(lock) {
            if (isClosed || isStarted) return
            isStarted = true
            isDismissedForCurrentSession = false
            activeInstance = this
            startConfigCollectionLocked()
            !isReceiverRegistered && sdkInt != 0
        }
        ensureNotificationChannel(appContext, notificationManager, sdkInt)
        if (shouldRegister) {
            registerInternalReceiver()
        }
    }

    private fun startConfigCollectionLocked() {
        if (configJob != null) return
        val store = actualDataStore ?: return
        configJob = coroutineScope.launch {
            try {
                store.tuningConfigFlow.collect { cfg ->
                    reminderEnabled = cfg.carDrivingReminderEnabled
                    audioEnabled = cfg.carDrivingReminderAudioEnabled
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "Error collecting car-driving reminder settings", t)
            }
        }
    }

    /** Clears notification/banner and releases TTS, ToneGenerator & audio focus (`REQ-TRK-100.2`, `REQ-WKO-044.5`). */
    fun onTrackingStopped() {
        val resources = synchronized(lock) {
            isDismissedForCurrentSession = false
            detachAlertAndAudioLocked(releaseEngine = true)
        }
        cleanupDetachedResources(resources)
    }

    /** Releases receivers, notification, TTS, ToneGenerator, audio focus, and coroutine scope. */
    override fun close() {
        val (resources, jobToCancel, shouldUnregister) = synchronized(lock) {
            if (isClosed) return
            isClosed = true
            isStarted = false
            if (activeInstance === this) activeInstance = null
            VehicleDrivingStopTrimCoordinator.clearPendingTrimAnchor()
            val detached = detachAlertAndAudioLocked(releaseEngine = true)
            val job = configJob
            configJob = null
            val wasRegistered = isReceiverRegistered
            isReceiverRegistered = false
            Triple(detached, job, wasRegistered)
        }
        cleanupDetachedResources(resources)
        if (shouldUnregister) {
            LifecycleUtils.safeUnregisterReceiver(appContext, alertReceiver, TAG)
        }
        jobToCancel?.cancel()
        coroutineScope.cancel()
    }

    /** Processes an incoming broadcast intent (`VEHICLE_DRIVING_DETECTED_INTENT` or action buttons). */
    fun handleBroadcastIntent(intent: Intent?) {
        when (intent?.action) {
            BANALService.VEHICLE_DRIVING_DETECTED_INTENT -> {
                val event = VehicleDrivingBridge.fromIntent(intent) ?: return
                onVehicleDrivingDetected(event)
            }
            ACTION_STOP_TRACKING_FROM_ALERT -> onUserStopTrackingRequested()
            VehicleDrivingStopTrimCoordinator.ACTION_STOP_AND_TRIM_FROM_ALERT -> onUserStopAndTrimRequested()
            ACTION_DISMISS_NOT_DRIVING -> onUserDismissNotDrivingRequested()
        }
    }

    /**
     * Handles a confirmed [VehicleDrivingEvent] while tracking (`REQ-TRK-100.1`, `REQ-WKO-044.5`).
     * Never auto-stops or discards the active workout; performs all Binder IPC outside [lock].
     */
    fun onVehicleDrivingDetected(event: VehicleDrivingEvent) {
        val shouldProceed = synchronized(lock) {
            val skip = isClosed ||
                !isTrackingProvider() ||
                !isReminderEnabledNow() ||
                isDismissedForCurrentSession ||
                isDetectorDismissedProvider()
            if (!skip) {
                latestEvent = event
            }
            !skip
        }
        if (!shouldProceed) return

        VehicleDrivingAlertStateRepository.showAlert(event)
        postAlertNotification(event)
        triggerAudioHapticsAndTts()
    }

    /** Handles user tap on `"Stop Tracking"` from notification or Cockpit banner (`REQ-TRK-100.2`). */
    fun onUserStopTrackingRequested() {
        VehicleDrivingStopTrimCoordinator.clearPendingTrimAnchor()
        onUserStopKeepingPendingTrim()
    }

    /** Handles user tap on `"Stop & Trim"` from notification (`REQ-WKO-041.2`). */
    fun onUserStopAndTrimRequested() {
        val eventSnapshot = synchronized(lock) {
            latestEvent ?: VehicleDrivingAlertStateRepository.alertState.value.event
        }
        VehicleDrivingStopTrimCoordinator.armIfEligible(eventSnapshot)
        onUserStopKeepingPendingTrim()
    }

    private fun onUserStopKeepingPendingTrim() {
        val detached = synchronized(lock) {
            if (isClosed) return
            detachAlertAndAudioLocked(releaseEngine = false)
        }
        cleanupDetachedResources(detached)
        stopTrackingDispatcher?.invoke() ?: dispatchStopTrackingBroadcast(appContext)
    }

    /** Handles user tap on `"I'm not driving"` from notification or Cockpit banner (`REQ-TRK-100.3`). */
    fun onUserDismissNotDrivingRequested() {
        VehicleDrivingStopTrimCoordinator.clearPendingTrimAnchor()
        val detached = synchronized(lock) {
            if (isClosed) return
            isDismissedForCurrentSession = true
            detachAlertAndAudioLocked(releaseEngine = false)
        }
        cleanupDetachedResources(detached)
        dismissDetectorAction()
    }

    internal fun buildAlertNotification(eventOverride: VehicleDrivingEvent? = null): Notification {
        val event = eventOverride ?: synchronized(lock) { latestEvent }
        return VehicleDrivingAlertPlatformHelper.buildAlertNotification(appContext, notificationManager, event, sdkInt)
    }

    internal fun shouldPlayAudioAndTts(): Boolean =
        isAudioEnabledNow() && !isDoNotDisturbActive() && resolveRingerMode() == AudioManager.RINGER_MODE_NORMAL

    internal fun shouldVibrate(): Boolean =
        isAudioEnabledNow() && !isDoNotDisturbActive() && resolveRingerMode() != AudioManager.RINGER_MODE_SILENT

    private fun resolveRingerMode(): Int = try {
        audioManager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
    } catch (_: Throwable) {
        AudioManager.RINGER_MODE_NORMAL
    }

    @SuppressLint("NewApi")
    private fun isDoNotDisturbActive(): Boolean {
        val nm = notificationManager
        val canQuery = nm != null && sdkInt >= Build.VERSION_CODES.M
        return canQuery && try {
            val filter = nm.currentInterruptionFilter
            filter != NotificationManager.INTERRUPTION_FILTER_ALL &&
                filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
        } catch (_: Throwable) {
            false
        }
    }

    private fun isReminderEnabledNow(): Boolean =
        actualDataStore?.getTuningConfig()?.carDrivingReminderEnabled ?: reminderEnabled

    private fun isAudioEnabledNow(): Boolean =
        actualDataStore?.getTuningConfig()?.carDrivingReminderAudioEnabled ?: audioEnabled

    private fun loadInitialConfig(): TuningConfig = try {
        actualDataStore?.getTuningConfig() ?: TuningConfig(
            carDrivingReminderEnabled = TuningPreferencesDefaults.DEFAULT_CAR_DRIVING_REMINDER_ENABLED,
            carDrivingReminderAudioEnabled = TuningPreferencesDefaults.DEFAULT_CAR_DRIVING_REMINDER_AUDIO_ENABLED
        )
    } catch (_: Throwable) {
        TuningConfig()
    }

    private fun postAlertNotification(event: VehicleDrivingEvent) {
        val poster = notificationPoster
        if (poster != null) {
            poster(buildAlertNotification(event))
            return
        }
        if (!hasNotificationPermission()) {
            Log.w(TAG, "Skipping vehicle driving notification: POST_NOTIFICATIONS not granted")
            return
        }
        try {
            NotificationManagerCompat.from(appContext).notify(
                NOTIFICATION_ID_VEHICLE_DRIVING_ALERT,
                buildAlertNotification(event)
            )
        } catch (se: SecurityException) {
            Log.w(TAG, "POST_NOTIFICATIONS denied while posting vehicle driving alert", se)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to post vehicle driving alert notification", t)
        }
    }

    @SuppressLint("NewApi")
    private fun hasNotificationPermission(): Boolean {
        if (sdkInt < Build.VERSION_CODES.TIRAMISU) return true
        return try {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }
    }

    private fun triggerAudioHapticsAndTts() {
        if (shouldVibrate()) {
            VehicleDrivingAlertPlatformHelper.vibrateAttentionPattern(vibrator, sdkInt)
        }
        if (!shouldPlayAudioAndTts()) return

        requestTransientAudioFocus()
        handler?.removeCallbacks(abandonFocusRunnable)
        handler?.postDelayed(abandonFocusRunnable, AUDIO_FOCUS_SAFETY_TIMEOUT_MS)

        playAttentionChime()
        val prompt = appContext.getString(R.string.vehicle_driving_tts_prompt)
        scheduleTtsAfterChime(prompt)
    }

    private fun scheduleTtsAfterChime(prompt: String) {
        val dispatchTask = Runnable {
            val closed = synchronized(lock) {
                pendingDelayedTtsRunnable = null
                isClosed
            }
            if (!closed) {
                invokeTtsSpeaker(prompt)
            }
        }
        val activeHandler = handler
        val prev = synchronized(lock) {
            val old = pendingDelayedTtsRunnable
            pendingDelayedTtsRunnable = if (activeHandler != null && chimeToTtsDelayMs > 0L) dispatchTask else null
            old
        }
        if (prev != null) activeHandler?.removeCallbacks(prev)
        if (activeHandler != null && chimeToTtsDelayMs > 0L) {
            activeHandler.postDelayed(dispatchTask, chimeToTtsDelayMs)
        } else {
            invokeTtsSpeaker(prompt)
        }
    }

    private fun invokeTtsSpeaker(prompt: String) {
        val customSpeaker = ttsSpeaker
        if (customSpeaker != null) {
            val uttId = synchronized(lock) { nextUtteranceIdLocked() }
            customSpeaker(prompt) { onTtsUtteranceFinished(uttId) }
        } else {
            speakPromptViaSystemTts(prompt)
        }
    }

    private fun nextUtteranceIdLocked(): String {
        val id = "$TTS_UTTERANCE_PREFIX${utteranceSeq.incrementAndGet()}"
        activeUtteranceId = id
        return id
    }

    private fun clearAudioFocus() {
        handler?.removeCallbacks(abandonFocusRunnable)
        val reqToAbandon = synchronized(lock) {
            activeUtteranceId = null
            val req = activeFocusRequest
            activeFocusRequest = null
            req
        }
        VehicleDrivingAlertPlatformHelper.abandonAudioFocus(audioManager, sdkInt, reqToAbandon, focusChangeListener)
    }

    private fun playAttentionChime() {
        val customChime = chimePlayer
        if (customChime != null) {
            customChime()
            return
        }
        try {
            if (synchronized(lock) { toneGenerator == null }) {
                val created = ToneGenerator(AudioManager.STREAM_MUSIC, CHIME_VOLUME)
                val releaseCreated = synchronized(lock) {
                    if (isClosed || toneGenerator != null) true else {
                        toneGenerator = created
                        false
                    }
                }
                if (releaseCreated) runCatching { created.release() }
            }
            val activeGen = synchronized(lock) { if (isClosed) null else toneGenerator } ?: return
            activeGen.startTone(ToneGenerator.TONE_PROP_BEEP2, CHIME_DURATION_MS)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to play vehicle driving alert chime", t)
        }
    }

    private fun speakPromptViaSystemTts(prompt: String) {
        val readyDispatch = synchronized(lock) {
            when {
                isClosed -> null
                isTtsReady && textToSpeech != null -> Triple(textToSpeech, nextUtteranceIdLocked(), -1L)
                textToSpeech != null -> {
                    pendingTtsPrompt = prompt
                    null
                }
                else -> {
                    pendingTtsPrompt = prompt
                    pendingTtsInitReady = false
                    Triple(null, null, ++ttsGeneration)
                }
            }
        } ?: return
        val existingTts = readyDispatch.first
        val existingUttId = readyDispatch.second
        if (existingTts != null && existingUttId != null) {
            dispatchTtsUtterance(existingTts, prompt, existingUttId)
        } else {
            allocateAndBindSystemTts(readyDispatch.third)
        }
    }

    private fun allocateAndBindSystemTts(expectedGen: Long) {
        try {
            val listener = TextToSpeech.OnInitListener { status -> onTtsInitialized(status, expectedGen) }
            val created = ttsFactory?.invoke(appContext, listener) ?: TextToSpeech(appContext, listener)
            val action = synchronized(lock) {
                if (isClosed || ttsGeneration != expectedGen || textToSpeech != null) {
                    pendingTtsInitReady = false
                    TtsInitAction(shutdownTts = created)
                } else {
                    textToSpeech = created
                    if (pendingTtsInitReady) {
                        pendingTtsInitReady = false
                        buildReadyTtsActionLocked(created)
                    } else {
                        TtsInitAction()
                    }
                }
            }
            executeTtsInitAction(action)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to initialize TextToSpeech", t)
            synchronized(lock) { detachTtsOnlyLocked() }?.let { shutdownTtsSafe(it) }
            clearAudioFocus()
        }
    }

    internal fun hasAllocatedTts(): Boolean = synchronized(lock) { textToSpeech != null }

    internal fun onTtsInitialized(status: Int) = onTtsInitialized(status, expectedGeneration = null)

    internal fun onTtsInitialized(status: Int, expectedGeneration: Long?) {
        val action = synchronized(lock) {
            val stale = expectedGeneration != null && expectedGeneration != ttsGeneration
            if (isClosed || stale) {
                return@synchronized TtsInitAction(shutdownTts = if (isClosed) detachTtsOnlyLocked() else null)
            }
            if (status != TextToSpeech.SUCCESS) {
                Log.w(TAG, "TextToSpeech init failed with status=$status")
                return@synchronized TtsInitAction(shutdownTts = detachTtsOnlyLocked(), clearFocus = true)
            }
            val tts = textToSpeech
            if (tts == null) {
                pendingTtsInitReady = true
                TtsInitAction()
            } else {
                buildReadyTtsActionLocked(tts)
            }
        }
        executeTtsInitAction(action)
    }

    private fun buildReadyTtsActionLocked(tts: TextToSpeech): TtsInitAction {
        isTtsReady = true
        val queued = pendingTtsPrompt
        pendingTtsPrompt = null
        val uttId = if (!queued.isNullOrBlank()) nextUtteranceIdLocked() else null
        return TtsInitAction(configureAndSpeakTts = tts, queuedPrompt = queued, utteranceId = uttId)
    }

    private fun executeTtsInitAction(action: TtsInitAction) {
        action.shutdownTts?.let { shutdownTtsSafe(it) }
        if (action.clearFocus) { clearAudioFocus(); return }
        val tts = action.configureAndSpeakTts ?: return
        VehicleDrivingAlertPlatformHelper.configureTts(appContext, tts, sdkInt, ::onTtsUtteranceFinished)
        val prompt = action.queuedPrompt
        val uttId = action.utteranceId
        if (!prompt.isNullOrBlank() && uttId != null) dispatchTtsUtterance(tts, prompt, uttId)
    }

    private data class TtsInitAction(
        val shutdownTts: TextToSpeech? = null,
        val clearFocus: Boolean = false,
        val configureAndSpeakTts: TextToSpeech? = null,
        val queuedPrompt: String? = null,
        val utteranceId: String? = null
    )

    private fun dispatchTtsUtterance(tts: TextToSpeech, prompt: String, utteranceId: String) {
        try {
            val params = Bundle().apply { putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId) }
            if (tts.speak(prompt, TextToSpeech.QUEUE_FLUSH, params, utteranceId) != TextToSpeech.SUCCESS) {
                onTtsUtteranceFinished(utteranceId)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to speak vehicle driving TTS prompt", t)
            onTtsUtteranceFinished(utteranceId)
        }
    }

    private fun onTtsUtteranceFinished(utteranceId: String?) {
        val shouldClear = synchronized(lock) {
            val matches = utteranceId == null || activeUtteranceId == null || utteranceId == activeUtteranceId
            if (matches) activeUtteranceId = null
            matches
        }
        if (shouldClear) clearAudioFocus()
    }

    @SuppressLint("NewApi")
    private fun requestTransientAudioFocus() {
        val am = audioManager ?: return
        try {
            if (sdkInt >= Build.VERSION_CODES.O) {
                requestAudioFocusApi26(am)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(
                    focusChangeListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                )
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to request transient audio focus", t)
        }
    }

    @SuppressLint("NewApi")
    private fun requestAudioFocusApi26(am: AudioManager) {
        if (synchronized(lock) { activeFocusRequest != null }) return
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(VehicleDrivingAlertPlatformHelper.buildGuidanceAudioAttributes())
            .setOnAudioFocusChangeListener(focusChangeListener)
            .build()
        if (am.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        val abandonImmediately = synchronized(lock) {
            if (isClosed || activeFocusRequest != null) true else {
                activeFocusRequest = request
                false
            }
        }
        if (abandonImmediately) am.abandonAudioFocusRequest(request)
    }

    private data class DetachedResources(
        val delayedTtsRunnable: Runnable?,
        val focusRequest: AudioFocusRequest?,
        val ttsToStop: TextToSpeech?,
        val ttsToShutdown: TextToSpeech?,
        val toneToRelease: ToneGenerator?
    )

    private fun detachAlertAndAudioLocked(releaseEngine: Boolean): DetachedResources {
        latestEvent = null
        val delayed = pendingDelayedTtsRunnable
        pendingDelayedTtsRunnable = null
        pendingTtsPrompt = null
        activeUtteranceId = null
        val focusReq = activeFocusRequest
        activeFocusRequest = null
        val ttsShutdown = if (releaseEngine) detachTtsOnlyLocked() else null
        val ttsStop = if (!releaseEngine) textToSpeech else null
        val tone = if (releaseEngine) toneGenerator.also { toneGenerator = null } else null
        return DetachedResources(delayed, focusReq, ttsStop, ttsShutdown, tone)
    }

    private fun detachTtsOnlyLocked(): TextToSpeech? {
        ttsGeneration++
        val tts = textToSpeech
        textToSpeech = null
        isTtsReady = false
        pendingTtsInitReady = false
        pendingTtsPrompt = null
        activeUtteranceId = null
        return tts
    }

    private fun cleanupDetachedResources(resources: DetachedResources) {
        VehicleDrivingAlertStateRepository.clearAlert()
        resources.delayedTtsRunnable?.let { handler?.removeCallbacks(it) }
        handler?.removeCallbacks(abandonFocusRunnable)
        resources.ttsToStop?.let { tts ->
            try { tts.stop() } catch (t: Throwable) { Log.w(TAG, "Failed to stop TextToSpeech", t) }
        }
        resources.ttsToShutdown?.let { shutdownTtsSafe(it) }
        resources.toneToRelease?.let { tone ->
            try { tone.release() } catch (t: Throwable) { Log.w(TAG, "Failed to release ToneGenerator", t) }
        }
        VehicleDrivingAlertPlatformHelper.abandonAudioFocus(
            audioManager, sdkInt, resources.focusRequest, focusChangeListener
        )
        notificationCanceller?.invoke() ?: cancelNotificationSafe(appContext)
    }

    private fun shutdownTtsSafe(tts: TextToSpeech) {
        try {
            tts.stop()
            tts.shutdown()
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to shut down TextToSpeech", t)
        }
    }

    private fun registerInternalReceiver() {
        try {
            val filter = IntentFilter().apply {
                addAction(BANALService.VEHICLE_DRIVING_DETECTED_INTENT)
                addAction(ACTION_STOP_TRACKING_FROM_ALERT)
                addAction(VehicleDrivingStopTrimCoordinator.ACTION_STOP_AND_TRIM_FROM_ALERT)
                addAction(ACTION_DISMISS_NOT_DRIVING)
            }
            ContextCompat.registerReceiver(appContext, alertReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            val closedDuringRegister = synchronized(lock) {
                if (isClosed) {
                    true
                } else {
                    isReceiverRegistered = true
                    false
                }
            }
            if (closedDuringRegister) {
                LifecycleUtils.safeUnregisterReceiver(appContext, alertReceiver, TAG)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to register vehicle driving alert receiver", t)
        }
    }
}
