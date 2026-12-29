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

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.core.app.NotificationCompat
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.odometry.VehicleDrivingEvent
import com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation
import java.util.Locale

/**
 * Stateless Android platform IPC helper for [VehicleDrivingAlertManager] handling notification
 * construction, vibration, TTS configuration, and audio focus teardown strictly off internal
 * synchronization locks (`REQ-WKO-044.5`).
 */
@Suppress("TooGenericExceptionCaught")
internal object VehicleDrivingAlertPlatformHelper {

    private const val TAG = "VehicleDrivingAlertMgr"
    private const val REQ_CODE_CONTENT = 80500
    private const val REQ_CODE_STOP_TRACKING = 80501
    private const val REQ_CODE_NOT_DRIVING = 80502
    private val VIBRATION_PATTERN_MS = longArrayOf(0L, 280L, 140L, 280L)

    @SuppressLint("NewApi")
    fun ensureNotificationChannel(
        context: Context,
        notificationManager: NotificationManager?,
        sdkInt: Int = Build.VERSION.SDK_INT
    ) {
        if (sdkInt < Build.VERSION_CODES.O || notificationManager == null) return
        try {
            val channelId = VehicleDrivingAlertManager.NOTIFICATION_CHANNEL_VEHICLE_DRIVING_ALERT
            if (notificationManager.getNotificationChannel(channelId) != null) return
            val channel = NotificationChannel(
                channelId,
                context.getString(R.string.vehicle_driving_channel_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.vehicle_driving_channel_description)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                enableVibration(false)
                setSound(null, null)
            }
            notificationManager.createNotificationChannel(channel)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to create vehicle driving notification channel", t)
        }
    }

    fun buildAlertNotification(
        appContext: Context,
        notificationManager: NotificationManager?,
        event: VehicleDrivingEvent?,
        sdkInt: Int
    ): Notification {
        ensureNotificationChannel(appContext, notificationManager, sdkInt)
        val contentIntent = PendingIntent.getActivity(
            appContext,
            REQ_CODE_CONTENT,
            Intent(appContext, MainActivityWithNavigation::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPendingIntent = buildBroadcastPendingIntent(
            appContext,
            REQ_CODE_STOP_TRACKING,
            VehicleDrivingAlertManager.ACTION_STOP_TRACKING_FROM_ALERT
        )
        val notDrivingPendingIntent = buildBroadcastPendingIntent(
            appContext,
            REQ_CODE_NOT_DRIVING,
            VehicleDrivingAlertManager.ACTION_DISMISS_NOT_DRIVING
        )
        val body = appContext.getString(R.string.vehicle_driving_alert_body)
        val builder = NotificationCompat.Builder(
            appContext,
            VehicleDrivingAlertManager.NOTIFICATION_CHANNEL_VEHICLE_DRIVING_ALERT
        )
            .setSmallIcon(R.drawable.ic_stat_notify_logo)
            .setContentTitle(appContext.getString(R.string.vehicle_driving_alert_title))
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
            builder, appContext, event, stopPendingIntent, notDrivingPendingIntent
        ).build()
    }

    private fun buildBroadcastPendingIntent(appContext: Context, reqCode: Int, action: String): PendingIntent =
        PendingIntent.getBroadcast(
            appContext,
            reqCode,
            Intent(action).setPackage(appContext.packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    @SuppressLint("NewApi")
    fun vibrateAttentionPattern(vibrator: Vibrator?, sdkInt: Int) {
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

    @SuppressLint("NewApi")
    fun buildGuidanceAudioAttributes(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    @SuppressLint("NewApi")
    fun configureTts(
        appContext: Context,
        tts: TextToSpeech,
        sdkInt: Int,
        onFinished: (String?) -> Unit
    ) {
        try {
            val locale = resolveAppLocale(appContext, sdkInt)
            val langResult = tts.setLanguage(locale)
            if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts.setLanguage(Locale.ENGLISH)
            }
            if (sdkInt >= Build.VERSION_CODES.LOLLIPOP) {
                tts.setAudioAttributes(buildGuidanceAudioAttributes())
            }
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) { /* no-op */ }
                override fun onDone(utteranceId: String?) { onFinished(utteranceId) }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { onFinished(utteranceId) }

                override fun onError(utteranceId: String?, errorCode: Int) { onFinished(utteranceId) }
            })
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to configure TextToSpeech", t)
        }
    }

    @SuppressLint("NewApi")
    fun abandonAudioFocus(
        audioManager: AudioManager?,
        sdkInt: Int,
        request: AudioFocusRequest?,
        listener: AudioManager.OnAudioFocusChangeListener
    ) {
        val am = audioManager ?: return
        try {
            if (sdkInt >= Build.VERSION_CODES.O) {
                request?.let { am.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(listener)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to abandon audio focus", t)
        }
    }

    @SuppressLint("NewApi")
    private fun resolveAppLocale(appContext: Context, sdkInt: Int): Locale = try {
        if (sdkInt >= Build.VERSION_CODES.N) {
            val locales = appContext.resources.configuration.locales
            if (!locales.isEmpty) locales[0] else Locale.getDefault()
        } else {
            @Suppress("DEPRECATION")
            appContext.resources.configuration.locale ?: Locale.getDefault()
        }
    } catch (_: Throwable) {
        Locale.getDefault()
    }
}
