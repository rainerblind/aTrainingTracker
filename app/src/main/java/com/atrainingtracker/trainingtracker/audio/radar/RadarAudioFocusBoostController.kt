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
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.util.Log
import androidx.annotation.VisibleForTesting
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/**
 * Shared leaf-locked controller for transient radar audio focus ducking, temporary hardware
 * speaker volume boost (`maxVol > 0` guarded), and delayed auto-restore (REQ-TRK-063.3/.4, REQ-TRK-065.5.5).
 *
 * Strictly owns [audioLock] as a leaf lock (never nested with `RadarAlertManager.stateLock`,
 * `previewLock`, `synthesizer.lock`, or `RadarSnoozeController.lock`) and uses a lock-free
 * [AtomicLong] [epoch] so `cancelAndRestore()` atomically invalidates racing in-flight chimes.
 */
internal class RadarAudioFocusBoostController(
    private val audioManager: AudioManager?,
    private val handler: Handler?,
    private val chimeDurationMs: Long = RadarAlertManager.CHIME_DURATION_MS
) {

    companion object {
        private const val TAG = "RadarAudioFocusBoost"
        private const val PERCENT_DIVISOR = 100.0f
        private const val MIN_BOOST_VOLUME = 1
        private const val NO_FLAGS = 0
    }

    private val audioLock = Any()
    private val epoch = AtomicLong(0L)
    private var savedStreamVolume: Int? = null
    private var isVolumeBoosted: Boolean = false
    private var activeFocusRequest: AudioFocusRequest? = null
    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { /* transient ducking listener */ }

    @VisibleForTesting
    internal val restoreRunnable: Runnable = Runnable {
        synchronized(audioLock) {
            restoreSpeakerVolumeLocked()
            abandonAudioFocusLocked()
        }
    }

    /** Lock-free read of the current session epoch for guarding racing audio/haptic side effects. */
    fun currentEpoch(): Long = epoch.get()

    /**
     * Requests transient audio ducking, optionally boosts `STREAM_MUSIC` speaker volume
     * (`maxVol > 0` guarded), and schedules delayed auto-restore unless [expectedEpoch] is stale.
     */
    fun prepareAndScheduleRestore(
        expectedEpoch: Long,
        audioAttributes: AudioAttributes,
        shouldBoostSpeaker: Boolean,
        volumePercent: Int
    ): Boolean {
        synchronized(audioLock) {
            if (epoch.get() != expectedEpoch) return false
            requestTransientDuckingLocked(audioAttributes)
            if (shouldBoostSpeaker) boostSpeakerVolumeLocked(volumePercent)
            handler?.removeCallbacks(restoreRunnable)
            handler?.postDelayed(restoreRunnable, chimeDurationMs)
            return true
        }
    }

    /** Cancels pending restore, restores boosted volume, and abandons audio focus synchronously. */
    fun cancelAndRestore(bumpEpoch: Boolean = true) {
        synchronized(audioLock) {
            if (bumpEpoch) epoch.incrementAndGet()
            handler?.removeCallbacks(restoreRunnable)
            restoreSpeakerVolumeLocked()
            abandonAudioFocusLocked()
        }
    }

    @VisibleForTesting
    internal fun isBoostedForTest(): Boolean = synchronized(audioLock) { isVolumeBoosted }

    @Suppress("TooGenericExceptionCaught")
    private fun requestTransientDuckingLocked(audioAttributes: AudioAttributes) {
        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                requestAudioFocusApi26Locked(am, audioAttributes)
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

    private fun requestAudioFocusApi26Locked(am: AudioManager, audioAttributes: AudioAttributes) {
        if (activeFocusRequest != null) return
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(audioAttributes)
            .setOnAudioFocusChangeListener(focusChangeListener)
            .build()
        if (am.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            activeFocusRequest = request
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun abandonAudioFocusLocked() {
        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                activeFocusRequest?.let { request ->
                    am.abandonAudioFocusRequest(request)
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

    @Suppress("TooGenericExceptionCaught")
    private fun boostSpeakerVolumeLocked(targetPercent: Int) {
        val am = audioManager ?: return
        try {
            if (savedStreamVolume == null && !isVolumeBoosted) {
                val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                if (maxVol <= 0) return
                val currentVol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                val targetVol = (maxVol * (targetPercent / PERCENT_DIVISOR))
                    .roundToInt()
                    .coerceIn(MIN_BOOST_VOLUME, maxVol)
                if (currentVol < targetVol) {
                    savedStreamVolume = currentVol
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, NO_FLAGS)
                }
                isVolumeBoosted = true
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to boost STREAM_MUSIC volume", t)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun restoreSpeakerVolumeLocked() {
        val original = savedStreamVolume
        try {
            if (original != null) audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, original, NO_FLAGS)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to restore STREAM_MUSIC volume", t)
        } finally {
            savedStreamVolume = null
            isVolumeBoosted = false
        }
    }
}
