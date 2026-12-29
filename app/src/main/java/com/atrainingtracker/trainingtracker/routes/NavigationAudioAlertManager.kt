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

package com.atrainingtracker.trainingtracker.routes

import android.media.AudioManager
import android.media.ToneGenerator
import android.util.Log

/**
 * Auditory feedback controller for turn-by-turn navigation alerts (REQ-MAP-028.6 / ATT-1450, ATT-10223).
 *
 * Emits distinct audio chimes on [AudioManager.STREAM_MUSIC] (§3.4 outdoor audibility) for approaching
 * turns, immediate execution, off-route warnings, and corridor re-entry with thread-safe [ToneGenerator]
 * lifecycle management.
 */
class NavigationAudioAlertManager internal constructor(
    private val toneGeneratorFactory: (streamType: Int, volume: Int) -> ToneGenerator?
) {
    constructor(toneGeneratorProvider: (() -> ToneGenerator?)? = null) : this(
        toneGeneratorFactory = if (toneGeneratorProvider != null) {
            { _, _ -> toneGeneratorProvider.invoke() }
        } else {
            { streamType, volume -> ToneGenerator(streamType, volume) }
        }
    )

    companion object {
        private const val TAG = "NavAudioAlertManager"
        internal const val AUDIO_STREAM_TYPE = AudioManager.STREAM_MUSIC
        internal const val TONE_VOLUME = 80
    }

    private val lock = Any()
    private var toneGenerator: ToneGenerator? = null
    private var isInitialized: Boolean = false
    private var isReleased: Boolean = false

    private fun getOrCreateToneGeneratorLocked(): ToneGenerator? {
        if (isReleased) return null
        if (!isInitialized) {
            isInitialized = true
            toneGenerator = try {
                toneGeneratorFactory.invoke(AUDIO_STREAM_TYPE, TONE_VOLUME)
            } catch (e: Exception) {
                runCatching { Log.w(TAG, "Failed to initialize ToneGenerator", e) }
                null
            }
        }
        return toneGenerator
    }

    /**
     * Plays two-tone chime when athlete approaches an upcoming turn cue within countdown distance.
     */
    fun playApproachAlert() {
        playTone(ToneGenerator.TONE_PROP_BEEP, 150)
    }

    /**
     * Plays assertive chime when athlete reaches execution zone (<= 25m).
     */
    fun playTurnNowAlert() {
        playTone(ToneGenerator.TONE_PROP_BEEP2, 250)
    }

    /**
     * Plays low warning tone when athlete deviates outside corridor threshold for 3 consecutive fixes.
     */
    fun playOffRouteAlert() {
        playTone(ToneGenerator.TONE_PROP_NACK, 300)
    }

    /**
     * Plays confirmation tone when athlete re-enters route corridor.
     */
    fun playBackOnRouteAlert() {
        playTone(ToneGenerator.TONE_PROP_ACK, 200)
    }

    private fun playTone(toneType: Int, durationMs: Int) {
        synchronized(lock) {
            if (isReleased) return
            try {
                getOrCreateToneGeneratorLocked()?.startTone(toneType, durationMs)
            } catch (e: Exception) {
                runCatching { Log.w(TAG, "Error playing navigation tone $toneType", e) }
            }
        }
    }

    /**
     * Releases audio hardware resources idempotently and prevents subsequent playback.
     */
    fun release() {
        synchronized(lock) {
            isReleased = true
            isInitialized = true
            val generator = toneGenerator
            toneGenerator = null
            if (generator != null) {
                try {
                    generator.release()
                } catch (e: Exception) {
                    runCatching { Log.w(TAG, "Error releasing ToneGenerator", e) }
                }
            }
        }
    }
}
