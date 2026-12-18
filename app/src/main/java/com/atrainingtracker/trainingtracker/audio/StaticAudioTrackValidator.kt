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

import android.media.AudioTrack
import android.util.Log

/** Validates the AOSP [AudioTrack.MODE_STATIC] lifecycle (REQ-TRK-063.2.3, ATT-10647). */
internal object StaticAudioTrackValidator {
    @Suppress("TooGenericExceptionCaught")
    fun validateAndLoad(track: AudioTrack, pcmData: ByteArray, tag: String): AudioTrack? {
        val failureMessage = try {
            resolveValidationFailure(track, pcmData)
        } catch (t: Throwable) {
            "AudioTrack validation failed: ${t.message}"
        }
        return if (failureMessage != null) {
            Log.w(tag, "$failureMessage; releasing handle")
            runCatching { track.release() }
            null
        } else {
            track
        }
    }
    private fun resolveValidationFailure(track: AudioTrack, pcmData: ByteArray): String? {
        val pre = track.state
        val validPre = pre == AudioTrack.STATE_NO_STATIC_DATA || pre == AudioTrack.STATE_INITIALIZED
        return when {
            !validPre -> "AudioTrack entered unexpected pre-write state $pre"
            pcmData.isEmpty() -> "AudioTrack static PCM buffer is empty"
            else -> validateWriteAndPostState(track, pcmData)
        }
    }

    private fun validateWriteAndPostState(track: AudioTrack, pcmData: ByteArray): String? {
        val written = track.write(pcmData, 0, pcmData.size)
        val post = if (written == pcmData.size) track.state else null
        return when {
            written != pcmData.size -> "AudioTrack.write wrote $written/${pcmData.size} bytes"
            post != AudioTrack.STATE_INITIALIZED -> "AudioTrack failed post-write init (state=$post)"
            else -> null
        }
    }
}
