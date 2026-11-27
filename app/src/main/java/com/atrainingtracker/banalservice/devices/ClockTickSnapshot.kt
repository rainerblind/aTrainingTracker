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

package com.atrainingtracker.banalservice.devices

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Immutable atomic snapshot emitted by [ClockDevice] on every 1-Hz monotonic tick
 * (`REQ-TRK-099.1`, `REQ-TRK-099.2`, `ATT-9788`).
 */
data class ClockTickSnapshot(
    val tickSequence: Long,
    val timeTotalSeconds: Int,
    val timeActiveSeconds: Int,
    val timeLapSeconds: Int,
    val lapNr: Int,
    val activeAtTick: Boolean,
    val timeOfDayFormatted: String,
    val sampleUtcTimestamp: String,
    val tickWallTimeMs: Long,
    val tickElapsedRealtimeMs: Long
)

/**
 * Callback interface invoked by [ClockDevice] immediately after advancing its 1-Hz clock sensors
 * (`REQ-TRK-099.2`, `ATT-9788`). Implementations MUST NOT block the clock timer thread.
 */
fun interface ClockTickListener {
    fun onClockTick(snapshot: ClockTickSnapshot)
}

/**
 * Thread-safe, zero-per-tick-allocation UTC timestamp formatter matching SQLite's
 * `CURRENT_TIMESTAMP` format (`yyyy-MM-dd HH:mm:ss` in UTC) (`REQ-TRK-099.3`, `ATT-9788`).
 */
object SampleUtcTimestampFormatter {
    private val utcFormat: ThreadLocal<SimpleDateFormat> = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat {
            return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
        }
    }

    private val reusableDate: ThreadLocal<Date> = object : ThreadLocal<Date>() {
        override fun initialValue(): Date = Date()
    }

    /** Formats [epochMs] in explicit UTC as `yyyy-MM-dd HH:mm:ss`. */
    @JvmStatic
    fun formatUtcTimestamp(epochMs: Long): String {
        val date = reusableDate.get() ?: Date().also { reusableDate.set(it) }
        date.time = epochMs
        val formatter = utcFormat.get()
            ?: SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
                utcFormat.set(this)
            }
        return formatter.format(date)
    }
}
