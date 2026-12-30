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

package com.atrainingtracker.trainingtracker.ui.clusters

import android.content.Context
import com.atrainingtracker.R
import java.text.DateFormat
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Date
import java.util.TimeZone

/**
 * UI-layer calendar-day recency formatter for cluster hit timestamps (`REQ-SET-068`, `REQ-DAT-055.4`,
 * `ATT-10139`).
 *
 * Computes relative day delta using local calendar dates ([ChronoUnit.DAYS] in [zoneId]) rather than
 * raw 86,400-second elapsed divisions so an activity recorded at 23:00 yesterday evaluated at 08:00
 * today accurately formats as "Yesterday".
 */
object WorkoutClusterRecencyFormatter {

    private const val MILLIS_PER_SECOND = 1_000L
    private const val DAYS_PER_WEEK = 7
    private const val MAX_DAYS_BEFORE_WEEKS = 6

    @JvmStatic
    @JvmOverloads
    fun formatRelativeRecency(
        context: Context,
        timestampS: Long?,
        nowS: Long = System.currentTimeMillis() / MILLIS_PER_SECOND,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        if (timestampS == null || timestampS <= 0L) return ""
        val dateStr = DateFormat.getDateInstance(DateFormat.MEDIUM)
            .apply { timeZone = TimeZone.getTimeZone(zoneId) }
            .format(Date(timestampS * MILLIS_PER_SECOND))
        val hitDate = Instant.ofEpochSecond(timestampS).atZone(zoneId).toLocalDate()
        val nowDate = Instant.ofEpochSecond(nowS).atZone(zoneId).toLocalDate()
        val days = ChronoUnit.DAYS.between(hitDate, nowDate).coerceAtLeast(0L).toInt()

        val relativeStr = when {
            days == 0 -> context.getString(R.string.cluster_stats_today)
            days == 1 -> context.getString(R.string.cluster_stats_yesterday)
            days in 2..MAX_DAYS_BEFORE_WEEKS -> context.getString(R.string.cluster_stats_days_ago, days)
            else -> {
                val weeks = maxOf(1, days / DAYS_PER_WEEK)
                context.getString(R.string.cluster_stats_weeks_ago, weeks)
            }
        }
        return "$dateStr ($relativeStr)"
    }
}
