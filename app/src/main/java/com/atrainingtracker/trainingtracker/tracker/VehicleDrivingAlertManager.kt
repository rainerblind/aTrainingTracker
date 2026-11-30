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
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.odometry.VehicleDrivingBridge
import com.atrainingtracker.banalservice.odometry.VehicleDrivingEvent
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.settings.safeDataStoreScope
import com.atrainingtracker.util.LifecycleUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Coordinates live car-driving alerts during active workouts (`REQ-TRK-100`, `ATT-9836`):
 * - Listens for package-scoped [BANALService.VEHICLE_DRIVING_DETECTED_INTENT] while tracking.
 * - Posts high-priority lock-screen notification [NOTIFICATION_ID_VEHICLE_DRIVING_ALERT] with
 *   `"Stop Tracking"` and `"I'm not driving"` [PendingIntent] actions.
 * - Plays an attention chime, haptic vibration pattern, and localized [TextToSpeech] prompt
 *   using transient audio ducking ([AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK]), respecting
 *   system Do-Not-Disturb / muted audio preferences and guaranteeing focus release.
 * - Synchronizes state with [VehicleDrivingAlertStateRepository] for the live Cockpit banner.
 * - Alert-only: NEVER silently stops or discards a workout without explicit user action.
 */
@Suppress("TooGenericExceptionCaught")
class VehicleDrivingAlertManager @JvmOverloads constructor(
    private val context: Context,
    private val tuningDataStore: TuningPreferencesDataStore? = null,
    audioManager: AudioManager? = null,
    vibrator: Vibrator? = null,
    notificationManager: NotificationManager? = null,
    handler: Handler? = null,
    private val coroutineScope: CoroutineScope = safeDataStoreScope(Dispatchers.Default, TAG),
    private val isTrackingProvider: () -> Boolean = { TrainingApplication.isTracking() },
    private val stopTrackingDispatcher: () -> Unit = { dispatchStopTrackingBroadcast(context) },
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

        private const val REQ_CODE_CONTENT = 80500
        private const val REQ_CODE_STOP_TRACKING = 80501
        private const val REQ_CODE_NOT_DRIVING = 80502

        private const val CHIME_VOLUME = 90
        private const val CHIME_DURATION_MS = 250
        internal const val TTS_AFTER_CHIME_DELAY_MS = 300L
        private const val AUDIO_FOCUS_SAFETY_TIMEOUT_MS = 10_000L
        private const val TTS_UTTERANCE_ID = "att_vehicle_driving_alert"
        private val VIBRATION_PATTERN_MS = longArrayOf(0L, 280L, 140L, 280L)

        @Volatile
        @JvmStatic
        var activeInstance: VehicleDrivingAlertManager? = null
            internal set

        /** Safe lifecycle hook for `TrackerService.onCreate()`. */
        @JvmStatic
        fun createAndStart(context: Context): VehicleDrivingAlertManager? = try {
            VehicleDrivingAlertManager(context).also { it.start() }
        } catch (t: Throwable) { Log.w(TAG, "Failed to initialize VehicleDrivingAlertManager", t); null }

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

        @SuppressLint("NewApi")
        internal fun ensureNotificationChannel(
            context: Context,
            notificationManager: NotificationManager?,
            sdkInt: Int = Build.VERSION.SDK_INT
        ) {
            if (sdkInt < Build.VERSION_CODES.O || notificationManager == null) return
            try {
                if (notificationManager.getNotificationChannel(NOTIFICATION_CHANNEL_VEHICLE_DRIVING_ALERT) != null) return
                val channel = NotificationChannel(
                    NOTIFICATION_CHANNEL_VEHICLE_DRIVING_ALERT,
                    context.getString(R.string.vehicle_driving_channel_name),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = context.getString(R.string.vehicle_driving_channel_description)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    enableVibration(false); setSound(null, null)
                }
                notificationManager.createNotificationChannel(channel)
            } catch (t: Throwable) { Log.w(TAG, "Failed to create vehicle driving notification channel", t) }
        }

        private fun dispatchStopTrackingBroadcast(context: Context) {
            try {
                context.sendBroadcast(Intent(TrainingApplication.REQUEST_STOP_TRACKING).setPackage(context.packageName))
            } catch (t: Throwable) { Log.w(TAG, "Failed to dispatch REQUEST_STOP_TRACKING broadcast", t) }
        }

        private fun cancelNotificationSafe(context: Context) {
            try { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_VEHICLE_DRIVING_ALERT) }
            catch (t: Throwable) { Log.w(TAG, "Failed to cancel vehicle driving alert notification", t) }
        }
    }

    private val lock = Any()
    private var isStarted = false
    private var isClosed = false
    private var isReceiverRegistered = false
    private var isDismissedForCurrentSession = false
    private var latestEvent: VehicleDrivingEvent? = null

    private val actualDataStore: TuningPreferencesDataStore? by lazy {
        tuningDataStore ?: safeGet { TuningPreferencesDataStore.getInstance(context) }
    }

    @Volatile
    private var reminderEnabled: Boolean = TuningPreferencesDefaults.DEFAULT_CAR_DRIVING_REMINDER_ENABLED

    @Volatile
    private var audioEnabled: Boolean = TuningPreferencesDefaults.DEFAULT_CAR_DRIVING_REMINDER_AUDIO_ENABLED

    private var configJob: Job? = null

    private val audioManager: AudioManager? =
        audioManager ?: safeGet { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }

    @Suppress("DEPRECATION")
    private val vibrator: Vibrator? =
        vibrator ?: safeGet { context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator }

    private val notificationManager: NotificationManager? = notificationManager
        ?: safeGet { context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager }

    private val handler: Handler? = handler ?: safeGet { Handler(Looper.getMainLooper()) }

    private inline fun <T> safeGet(block: () -> T): T? = try {
        block()
    } catch (_: Throwable) {
        null
    }

    private var activeFocusRequest: AudioFocusRequest? = null
    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { /* transient ducking */ }
    private var toneGenerator: ToneGenerator? = null
    private var textToSpeech: TextToSpeech? = null
    private var isTtsReady = false
    private var pendingTtsPrompt: String? = null
    private var pendingDelayedTtsRunnable: Runnable? = null

    private val abandonFocusRunnable = Runnable {
        synchronized(lock) {
            abandonAudioFocusLocked()
        }
    }

    private val alertReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            handleBroadcastIntent(intent)
        }
    }

    init {
        val initialConfig = loadInitialConfig()
        reminderEnabled = initialConfig.carDrivingReminderEnabled
        audioEnabled = initialConfig.carDrivingReminderAudioEnabled
        actualDataStore?.let { store ->
            configJob = coroutineScope.launch {
                try {
                    store.tuningConfigFlow.collect { cfg ->
                        reminderEnabled = cfg.carDrivingReminderEnabled
                        audioEnabled = cfg.carDrivingReminderAudioEnabled
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "Error collecting car-driving reminder settings", t)
                }
            }
        }
    }

    /** Registers internal broadcast receiver for driving events and notification actions. */
    fun start() {
        synchronized(lock) {
            if (isClosed || isStarted) return
            isStarted = true
            isDismissedForCurrentSession = false
            activeInstance = this
            ensureNotificationChannel(context, notificationManager, sdkInt)
            registerInternalReceiverLocked()
        }
    }

    /** Clears active notification, banner, TTS, and audio focus when tracking stops (`REQ-TRK-100.2`). */
    fun onTrackingStopped() {
        synchronized(lock) {
            isDismissedForCurrentSession = false
            clearActiveAlertLocked()
        }
    }

    /** Releases receivers, notification, TTS, ToneGenerator, audio focus, and coroutine scope. */
    override fun close() {
        synchronized(lock) {
            if (isClosed) return
            isClosed = true
            isStarted = false
            if (activeInstance === this) activeInstance = null
            VehicleDrivingStopTrimCoordinator.clearPendingTrimAnchor()
            clearActiveAlertLocked()
            unregisterInternalReceiverLocked()
            releaseAudioResourcesLocked()
            configJob?.cancel()
            configJob = null
            coroutineScope.cancel()
        }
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
     * Handles a confirmed [VehicleDrivingEvent] while tracking (`REQ-TRK-100.1`, `REQ-TRK-100.4`).
     * Never auto-stops or discards the active workout.
     */
    fun onVehicleDrivingDetected(event: VehicleDrivingEvent) {
        synchronized(lock) {
            val shouldSkip = isClosed ||
                !isTrackingProvider() ||
                !isReminderEnabledNow() ||
                isDismissedForCurrentSession ||
                isDetectorDismissedProvider()
            if (shouldSkip) return

            latestEvent = event
            VehicleDrivingAlertStateRepository.showAlert(event)
            postAlertNotificationLocked()
            triggerAudioHapticsAndTtsLocked()
        }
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
        synchronized(lock) {
            if (isClosed) return
            clearActiveAlertLocked()
        }
        stopTrackingDispatcher()
    }

    /** Handles user tap on `"I'm not driving"` from notification or Cockpit banner (`REQ-TRK-100.3`). */
    fun onUserDismissNotDrivingRequested() {
        VehicleDrivingStopTrimCoordinator.clearPendingTrimAnchor()
        synchronized(lock) {
            if (isClosed) return
            isDismissedForCurrentSession = true
            clearActiveAlertLocked()
        }
        dismissDetectorAction()
    }

    internal fun buildAlertNotification(): Notification {
        ensureNotificationChannel(context, notificationManager, sdkInt)
        val contentIntent = PendingIntent.getActivity(
            context,
            REQ_CODE_CONTENT,
            Intent(context, MainActivityWithNavigation::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPendingIntent = buildBroadcastPendingIntent(REQ_CODE_STOP_TRACKING, ACTION_STOP_TRACKING_FROM_ALERT)
        val notDrivingPendingIntent = buildBroadcastPendingIntent(REQ_CODE_NOT_DRIVING, ACTION_DISMISS_NOT_DRIVING)
        val body = context.getString(R.string.vehicle_driving_alert_body)
        val builder = NotificationCompat.Builder(context, NOTIFICATION_CHANNEL_VEHICLE_DRIVING_ALERT)
            .setSmallIcon(R.drawable.ic_stat_notify_logo)
            .setContentTitle(context.getString(R.string.vehicle_driving_alert_title))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSilent(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(false)
            .setContentIntent(contentIntent)
        return VehicleDrivingStopTrimCoordinator.addNotificationActions(
            builder, context, latestEvent, stopPendingIntent, notDrivingPendingIntent
        ).build()
    }

    private fun buildBroadcastPendingIntent(reqCode: Int, action: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        reqCode,
        Intent(action).setPackage(context.packageName),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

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

    private fun isReminderEnabledNow(): Boolean {
        val store = actualDataStore
        return store?.getTuningConfig()?.carDrivingReminderEnabled ?: reminderEnabled
    }

    private fun isAudioEnabledNow(): Boolean {
        val store = actualDataStore
        return store?.getTuningConfig()?.carDrivingReminderAudioEnabled ?: audioEnabled
    }

    private fun loadInitialConfig(): TuningConfig = try {
        actualDataStore?.getTuningConfig() ?: TuningConfig(
            carDrivingReminderEnabled = TuningPreferencesDefaults.DEFAULT_CAR_DRIVING_REMINDER_ENABLED,
            carDrivingReminderAudioEnabled = TuningPreferencesDefaults.DEFAULT_CAR_DRIVING_REMINDER_AUDIO_ENABLED
        )
    } catch (_: Throwable) {
        TuningConfig()
    }

    private fun postAlertNotificationLocked() {
        val poster = notificationPoster
        if (poster != null) {
            poster(buildAlertNotification())
            return
        }
        if (!hasNotificationPermission()) {
            Log.w(TAG, "Skipping vehicle driving notification: POST_NOTIFICATIONS not granted")
            return
        }
        try {
            NotificationManagerCompat.from(context).notify(
                NOTIFICATION_ID_VEHICLE_DRIVING_ALERT,
                buildAlertNotification()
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
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }
    }

    private fun triggerAudioHapticsAndTtsLocked() {
        if (shouldVibrate()) {
            vibrateAttentionPatternLocked()
        }
        if (!shouldPlayAudioAndTts()) return

        requestTransientAudioFocusLocked()
        handler?.removeCallbacks(abandonFocusRunnable)
        handler?.postDelayed(abandonFocusRunnable, AUDIO_FOCUS_SAFETY_TIMEOUT_MS)

        playAttentionChimeLocked()
        val prompt = context.getString(R.string.vehicle_driving_tts_prompt)
        scheduleTtsAfterChimeLocked(prompt)
    }

    private fun scheduleTtsAfterChimeLocked(prompt: String) {
        cancelPendingDelayedTtsLocked()
        val dispatchTask = Runnable {
            synchronized(lock) {
                pendingDelayedTtsRunnable = null
                if (isClosed) return@synchronized
                invokeTtsSpeakerLocked(prompt)
            }
        }
        val activeHandler = handler
        if (activeHandler != null && chimeToTtsDelayMs > 0L) {
            pendingDelayedTtsRunnable = dispatchTask
            activeHandler.postDelayed(dispatchTask, chimeToTtsDelayMs)
        } else {
            invokeTtsSpeakerLocked(prompt)
        }
    }

    private fun invokeTtsSpeakerLocked(prompt: String) {
        val customSpeaker = ttsSpeaker
        if (customSpeaker != null) {
            customSpeaker(prompt) { synchronized(lock) { clearAudioFocusLocked() } }
        } else {
            speakPromptViaSystemTtsLocked(prompt)
        }
    }

    private fun cancelPendingDelayedTtsLocked() {
        pendingDelayedTtsRunnable?.let { runnable ->
            handler?.removeCallbacks(runnable)
            pendingDelayedTtsRunnable = null
        }
    }

    private fun clearAudioFocusLocked() {
        handler?.removeCallbacks(abandonFocusRunnable)
        abandonAudioFocusLocked()
    }

    @SuppressLint("NewApi")
    private fun vibrateAttentionPatternLocked() {
        val vib = vibrator ?: return
        try {
            if (!vib.hasVibrator()) return
            if (sdkInt >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createWaveform(VIBRATION_PATTERN_MS, -1))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(VIBRATION_PATTERN_MS, -1)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to vibrate for vehicle driving alert", t)
        }
    }

    private fun playAttentionChimeLocked() {
        val customChime = chimePlayer
        if (customChime != null) {
            customChime()
            return
        }
        try {
            val gen = toneGenerator ?: ToneGenerator(AudioManager.STREAM_MUSIC, CHIME_VOLUME).also {
                toneGenerator = it
            }
            gen.startTone(ToneGenerator.TONE_PROP_BEEP2, CHIME_DURATION_MS)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to play vehicle driving alert chime", t)
        }
    }

    private fun speakPromptViaSystemTtsLocked(prompt: String) {
        if (isTtsReady && textToSpeech != null) {
            dispatchTtsUtteranceLocked(prompt)
            return
        }
        pendingTtsPrompt = prompt
        if (textToSpeech != null) return
        try {
            val appCtx = context.applicationContext ?: context
            val listener = TextToSpeech.OnInitListener { status -> onTtsInitialized(status) }
            textToSpeech = ttsFactory?.invoke(appCtx, listener) ?: TextToSpeech(appCtx, listener)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to initialize TextToSpeech", t)
            releaseTtsLocked()
            clearAudioFocusLocked()
        }
    }

    internal fun hasAllocatedTts(): Boolean = synchronized(lock) { textToSpeech != null }

    internal fun onTtsInitialized(status: Int) {
        synchronized(lock) {
            if (isClosed) {
                releaseTtsLocked()
                return
            }
            if (status != TextToSpeech.SUCCESS) {
                Log.w(TAG, "TextToSpeech init failed with status=$status")
                releaseTtsLocked()
                clearAudioFocusLocked()
                return
            }
            isTtsReady = true
            configureTtsLocked()
            val queued = pendingTtsPrompt
            pendingTtsPrompt = null
            if (!queued.isNullOrBlank()) dispatchTtsUtteranceLocked(queued)
        }
    }

    @SuppressLint("NewApi")
    private fun configureTtsLocked() {
        val tts = textToSpeech ?: return
        try {
            val locale = resolveAppLocale()
            val langResult = tts.setLanguage(locale)
            if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts.setLanguage(Locale.ENGLISH)
            }
            if (sdkInt >= Build.VERSION_CODES.LOLLIPOP) {
                tts.setAudioAttributes(buildGuidanceAudioAttributes())
            }
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) { /* no-op */ }
                override fun onDone(utteranceId: String?) { onTtsUtteranceFinished() }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { onTtsUtteranceFinished() }

                override fun onError(utteranceId: String?, errorCode: Int) { onTtsUtteranceFinished() }
            })
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to configure TextToSpeech", t)
        }
    }

    private fun dispatchTtsUtteranceLocked(prompt: String) {
        val tts = textToSpeech ?: return
        try {
            val params = Bundle().apply { putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, TTS_UTTERANCE_ID) }
            if (tts.speak(prompt, TextToSpeech.QUEUE_FLUSH, params, TTS_UTTERANCE_ID) != TextToSpeech.SUCCESS) {
                clearAudioFocusLocked()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to speak vehicle driving TTS prompt", t)
            clearAudioFocusLocked()
        }
    }

    private fun onTtsUtteranceFinished() {
        synchronized(lock) { clearAudioFocusLocked() }
    }

    @SuppressLint("NewApi")
    private fun resolveAppLocale(): Locale = try {
        if (sdkInt >= Build.VERSION_CODES.N) {
            val locales = context.resources.configuration.locales
            if (!locales.isEmpty) locales[0] else Locale.getDefault()
        } else {
            @Suppress("DEPRECATION")
            context.resources.configuration.locale ?: Locale.getDefault()
        }
    } catch (_: Throwable) {
        Locale.getDefault()
    }

    @SuppressLint("NewApi")
    private fun buildGuidanceAudioAttributes(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    @SuppressLint("NewApi")
    private fun requestTransientAudioFocusLocked() {
        val am = audioManager ?: return
        try {
            if (sdkInt >= Build.VERSION_CODES.O) {
                requestAudioFocusApi26Locked(am)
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
    private fun requestAudioFocusApi26Locked(am: AudioManager) {
        if (activeFocusRequest != null) return
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(buildGuidanceAudioAttributes())
            .setOnAudioFocusChangeListener(focusChangeListener)
            .build()
        if (am.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            activeFocusRequest = request
        }
    }

    @SuppressLint("NewApi")
    private fun abandonAudioFocusLocked() {
        val am = audioManager ?: return
        try {
            if (sdkInt >= Build.VERSION_CODES.O) {
                activeFocusRequest?.let { req ->
                    am.abandonAudioFocusRequest(req)
                    activeFocusRequest = null
                }
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(focusChangeListener)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to abandon audio focus", t)
        }
    }

    private fun clearActiveAlertLocked() {
        latestEvent = null
        VehicleDrivingAlertStateRepository.clearAlert()
        cancelPendingDelayedTtsLocked()
        pendingTtsPrompt = null
        try {
            textToSpeech?.stop()
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to stop TextToSpeech", t)
        }
        clearAudioFocusLocked()
        notificationCanceller?.invoke() ?: cancelNotificationSafe(context)
    }

    private fun releaseAudioResourcesLocked() {
        releaseTtsLocked()
        try {
            toneGenerator?.release()
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to release ToneGenerator", t)
        } finally {
            toneGenerator = null
        }
    }

    private fun releaseTtsLocked() {
        try {
            textToSpeech?.stop()
            textToSpeech?.shutdown()
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to shut down TextToSpeech", t)
        } finally {
            textToSpeech = null
            isTtsReady = false
            pendingTtsPrompt = null
        }
    }

    private fun registerInternalReceiverLocked() {
        if (isReceiverRegistered || sdkInt == 0) return
        try {
            val filter = IntentFilter().apply {
                addAction(BANALService.VEHICLE_DRIVING_DETECTED_INTENT)
                addAction(ACTION_STOP_TRACKING_FROM_ALERT)
                addAction(VehicleDrivingStopTrimCoordinator.ACTION_STOP_AND_TRIM_FROM_ALERT)
                addAction(ACTION_DISMISS_NOT_DRIVING)
            }
            ContextCompat.registerReceiver(context, alertReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            isReceiverRegistered = true
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to register vehicle driving alert receiver", t)
        }
    }

    private fun unregisterInternalReceiverLocked() {
        if (!isReceiverRegistered) return
        isReceiverRegistered = false
        LifecycleUtils.safeUnregisterReceiver(context, alertReceiver, TAG)
    }
}
