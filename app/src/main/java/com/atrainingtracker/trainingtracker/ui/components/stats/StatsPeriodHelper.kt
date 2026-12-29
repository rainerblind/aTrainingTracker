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

package com.atrainingtracker.trainingtracker.ui.components.stats

import android.content.Context
import com.atrainingtracker.R
import java.util.Calendar
import java.util.TimeZone

object StatsPeriodHelper {
    internal const val MIN_VALID_STATS_YEAR = 2000
    private const val MILLIS_PER_SECOND = 1000L
    private const val ISO_MIN_DAYS_IN_FIRST_WEEK = 4
    private const val END_OF_DAY_HOUR = 23
    private const val END_OF_DAY_MINUTE_SECOND = 59
    private const val END_OF_DAY_MILLIS = 999
    private const val ISO_MONDAY_OFFSET = 5
    private const val DAYS_IN_WEEK = 7
    private const val LAST_DAY_OF_WEEK_OFFSET = 6
    private const val LAST_DAY_OF_DECEMBER = 31

    fun getDetailedStats(
        context: Context,
        firstUsageDate: String?,
        fetchPeriod: (title: String, startS: Long, endS: Long) -> StatsData
    ): List<StatsData> = getDetailedStats(
        context = context,
        firstUsageDate = firstUsageDate,
        nowMillis = System.currentTimeMillis(),
        timeZone = TimeZone.getDefault(),
        fetchPeriod = fetchPeriod
    )

    internal fun getDetailedStats(
        context: Context,
        firstUsageDate: String?,
        nowMillis: Long,
        timeZone: TimeZone,
        fetchPeriod: (title: String, startS: Long, endS: Long) -> StatsData
    ): List<StatsData> {
        val statsList = mutableListOf<StatsData>()
        val nowS = nowMillis / MILLIS_PER_SECOND

        // Base calendar anchored to explicit timestamp and time zone (REQ-UI-2816.1)
        val cal = Calendar.getInstance(timeZone).apply {
            timeInMillis = nowMillis
            firstDayOfWeek = Calendar.MONDAY
            minimalDaysInFirstWeek = ISO_MIN_DAYS_IN_FIRST_WEEK
        }

        // --- 1. THIS WEEK (ISO Monday 00:00:00 to Now) ---
        val thisWeekStart = (cal.clone() as Calendar).apply {
            moveToStartOfIsoWeek()
        }.toEpochSeconds()
        statsList.add(fetchPeriod(context.getString(R.string.stats_this_week), thisWeekStart, nowS))

        // --- 2. LAST WEEK (Previous full ISO Mon-Sun) ---
        val (lastWeekStart, lastWeekEnd) = computeLastWeekRange(cal)
        statsList.add(fetchPeriod(context.getString(R.string.stats_last_week), lastWeekStart, lastWeekEnd))

        // --- 3. THIS MONTH (1st to Now) ---
        val thisMonthStart = (cal.clone() as Calendar).apply {
            set(Calendar.DAY_OF_MONTH, 1)
            toStartOfDay()
        }.toEpochSeconds()
        statsList.add(fetchPeriod(context.getString(R.string.stats_this_month), thisMonthStart, nowS))

        // --- 4. LAST MONTH (Previous full 1st to End of Month) ---
        val (lastMonthStart, lastMonthEnd) = computeLastMonthRange(cal)
        statsList.add(fetchPeriod(context.getString(R.string.stats_last_month), lastMonthStart, lastMonthEnd))

        // --- 5. YEARLY STATS (Current Year + Bounded Previous Years) ---
        appendYearlyStats(context, cal, firstUsageDate, fetchPeriod, statsList)

        // Return only periods with actual workouts.
        return statsList.distinctBy { it.secondaryTitle }.filter { it.totalWorkouts > 0 }
    }

    private fun computeLastWeekRange(cal: Calendar): Pair<Long, Long> =
        (cal.clone() as Calendar).run {
            moveToStartOfIsoWeek()
            add(Calendar.DAY_OF_MONTH, -DAYS_IN_WEEK)
            val start = toEpochSeconds()

            add(Calendar.DAY_OF_MONTH, LAST_DAY_OF_WEEK_OFFSET)
            toEndOfDay()
            Pair(start, toEpochSeconds())
        }

    private fun computeLastMonthRange(cal: Calendar): Pair<Long, Long> =
        (cal.clone() as Calendar).run {
            add(Calendar.MONTH, -1)
            set(Calendar.DAY_OF_MONTH, 1)
            toStartOfDay()
            val start = toEpochSeconds()

            set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH))
            toEndOfDay()
            Pair(start, toEpochSeconds())
        }

    private fun appendYearlyStats(
        context: Context,
        cal: Calendar,
        firstUsageDate: String?,
        fetchPeriod: (title: String, startS: Long, endS: Long) -> StatsData,
        statsList: MutableList<StatsData>
    ) {
        val currentYear = cal.get(Calendar.YEAR)
        val minYear = minOf(MIN_VALID_STATS_YEAR, currentYear)
        // Extract year from "yyyy-MM-dd HH:mm:ss" and bound to prevent unbounded loops on corrupt dates
        val startYear = (firstUsageDate?.substringBefore("-")?.toIntOrNull() ?: currentYear)
            .coerceIn(minYear, currentYear)

        for (year in currentYear downTo startYear) {
            val yearStart = (cal.clone() as Calendar).apply {
                set(Calendar.YEAR, year)
                set(Calendar.MONTH, Calendar.JANUARY)
                set(Calendar.DAY_OF_MONTH, 1)
                toStartOfDay()
            }.toEpochSeconds()

            val yearEnd = (cal.clone() as Calendar).apply {
                set(Calendar.YEAR, year)
                set(Calendar.MONTH, Calendar.DECEMBER)
                set(Calendar.DAY_OF_MONTH, LAST_DAY_OF_DECEMBER)
                toEndOfDay()
            }.toEpochSeconds()

            val title = if (year == currentYear) {
                context.getString(R.string.stats_this_year)
            } else {
                year.toString()
            }
            statsList.add(fetchPeriod(title, yearStart, yearEnd))
        }
    }

    private fun Calendar.toEpochSeconds(): Long = timeInMillis / MILLIS_PER_SECOND

    private fun Calendar.toStartOfDay() {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }

    private fun Calendar.toEndOfDay() {
        set(Calendar.HOUR_OF_DAY, END_OF_DAY_HOUR)
        set(Calendar.MINUTE, END_OF_DAY_MINUTE_SECOND)
        set(Calendar.SECOND, END_OF_DAY_MINUTE_SECOND)
        set(Calendar.MILLISECOND, END_OF_DAY_MILLIS)
    }

    private fun Calendar.moveToStartOfIsoWeek() {
        // Calendar.SUNDAY=1..SATURDAY=7 -> Monday offset 0, Tuesday 1, ..., Sunday 6
        val daysSinceMonday = (get(Calendar.DAY_OF_WEEK) + ISO_MONDAY_OFFSET) % DAYS_IN_WEEK
        add(Calendar.DAY_OF_MONTH, -daysSinceMonday)
        toStartOfDay()
    }
}
