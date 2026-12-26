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
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutStatsSummary
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Unit tests for [StatsData] (`AltitudeFormatter` ascent formatting) and [StatsPeriodHelper]
 * (locale-independent ISO Monday-to-Sunday weeks & bounded year window)
 * (REQ-UI-2816.1 / TST-UI-2816.1 / ATT-10260).
 */
class StatsDataAndPeriodHelperTest {

    private lateinit var originalLocale: Locale

    @Before
    fun setUp() {
        originalLocale = Locale.getDefault()
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getUnit() } returns MyUnits.METRIC
        every { TrainingApplication.getAppContext() } returns null
    }

    @After
    fun tearDown() {
        Locale.setDefault(originalLocale)
        unmockkStatic(TrainingApplication::class)
    }

    private fun stubContext(): Context = mockk(relaxed = true) {
        every { getString(R.string.stats_this_week) } returns "This Week"
        every { getString(R.string.stats_last_week) } returns "Last Week"
        every { getString(R.string.stats_this_month) } returns "This Month"
        every { getString(R.string.stats_last_month) } returns "Last Month"
        every { getString(R.string.stats_this_year) } returns "This Year"
    }

    private fun fakeStats(title: String, startS: Long, endS: Long) = StatsData(
        primaryTitle = "Bike",
        secondaryTitle = title,
        totalWorkouts = 1,
        totalDistanceWithUnits = "10 km",
        timeWithUnits = "1h",
        totalAscentWithUnits = "100 m",
        startTimeS = startS,
        endTimeS = endS
    )

    @Test
    @Tst("TST-UI-2816.1")
    fun statsDataFromDatabase_formatsAscentWithAltitudeFormatterInMetricAndImperial() {
        Locale.setDefault(Locale.US)
        val summary = WorkoutStatsSummary(
            totalDistanceM = 15400.0,
            totalActiveTimeS = 3600,
            totalAscentM = 15400,
            firstUsage = "2024-01-01 08:00:00",
            lastUsage = "2026-12-25 10:00:00",
            count = 12
        )

        every { TrainingApplication.getUnit() } returns MyUnits.METRIC
        val metric = StatsData.fromDatabase("Road Bike", "All Time", summary)
        assertTrue("Ascent must use meters, got: ${metric.totalAscentWithUnits}", metric.totalAscentWithUnits.endsWith(" m"))
        assertFalse("Ascent must never format as km", metric.totalAscentWithUnits.contains("km"))
        assertEquals("15,400 m", metric.totalAscentWithUnits)

        every { TrainingApplication.getUnit() } returns MyUnits.IMPERIAL
        val imperial = StatsData.fromDatabase("Road Bike", "All Time", summary)
        assertTrue("Imperial ascent must use ft, got: ${imperial.totalAscentWithUnits}", imperial.totalAscentWithUnits.endsWith(" ft"))
        assertFalse("Imperial ascent must never format as mi", imperial.totalAscentWithUnits.contains("mi"))
    }

    @Test
    @Tst("TST-UI-2816.1")
    fun statsPeriodHelper_onSundayAcrossUsAndDeLocales_computesIsoMondayToSundayRanges() {
        val utc = TimeZone.getTimeZone("UTC")
        // Sunday 2026-12-27 14:30:00 UTC -> ISO week started Monday 2026-12-21 00:00:00 UTC
        val sundayCal = Calendar.getInstance(utc).apply {
            set(2026, Calendar.DECEMBER, 27, 14, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val expectedThisWeekStartS = Calendar.getInstance(utc).apply {
            set(2026, Calendar.DECEMBER, 21, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis / 1000L
        val expectedLastWeekStartS = Calendar.getInstance(utc).apply {
            set(2026, Calendar.DECEMBER, 14, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis / 1000L
        val expectedLastWeekEndS = Calendar.getInstance(utc).apply {
            set(2026, Calendar.DECEMBER, 20, 23, 59, 59)
            set(Calendar.MILLISECOND, 999)
        }.timeInMillis / 1000L

        for (locale in listOf(Locale.US, Locale.GERMANY)) {
            Locale.setDefault(locale)
            val periods = mutableMapOf<String, Pair<Long, Long>>()
            StatsPeriodHelper.getDetailedStats(
                context = stubContext(),
                firstUsageDate = "2026-01-01 00:00:00",
                nowMillis = sundayCal.timeInMillis,
                timeZone = utc
            ) { title, startS, endS ->
                periods[title] = startS to endS
                fakeStats(title, startS, endS)
            }

            assertEquals("This Week start ($locale)", expectedThisWeekStartS, periods["This Week"]?.first)
            assertEquals("This Week end ($locale)", sundayCal.timeInMillis / 1000L, periods["This Week"]?.second)
            assertEquals("Last Week start ($locale)", expectedLastWeekStartS, periods["Last Week"]?.first)
            assertEquals("Last Week end ($locale)", expectedLastWeekEndS, periods["Last Week"]?.second)
        }
    }

    @Test
    @Tst("TST-UI-2816.1")
    fun statsPeriodHelper_corruptOrOutOfRangeFirstUsageDate_clampsYearLoopCleanly() {
        val utc = TimeZone.getTimeZone("UTC")
        val now2026 = Calendar.getInstance(utc).apply {
            set(2026, Calendar.DECEMBER, 25, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        // Corrupt epoch year "0001-01-01" must clamp at MIN_VALID_STATS_YEAR (2000), yielding 27 yearly queries (2026..2000)
        val queriedYearsCorrupt = mutableListOf<String>()
        StatsPeriodHelper.getDetailedStats(
            context = stubContext(),
            firstUsageDate = "0001-01-01 00:00:00",
            nowMillis = now2026,
            timeZone = utc
        ) { title, startS, endS ->
            if (title == "This Year" || title.toIntOrNull() != null) queriedYearsCorrupt.add(title)
            fakeStats(title, startS, endS)
        }
        assertEquals(2026 - StatsPeriodHelper.MIN_VALID_STATS_YEAR + 1, queriedYearsCorrupt.size)
        assertEquals("2000", queriedYearsCorrupt.last())

        // Future year "9999-01-01" or null must clamp cleanly to currentYear (1 yearly query)
        for (badDate in listOf("9999-01-01 00:00:00", null, "not-a-date")) {
            val queried = mutableListOf<String>()
            StatsPeriodHelper.getDetailedStats(
                context = stubContext(),
                firstUsageDate = badDate,
                nowMillis = now2026,
                timeZone = utc
            ) { title, startS, endS ->
                if (title == "This Year" || title.toIntOrNull() != null) queried.add(title)
                fakeStats(title, startS, endS)
            }
            assertEquals(listOf("This Year"), queried)
        }

        // Pre-2000 device clock (1998) must not throw via minOf(MIN_VALID_STATS_YEAR, currentYear)
        val now1998 = Calendar.getInstance(utc).apply {
            set(1998, Calendar.JUNE, 15, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val queried1998 = mutableListOf<String>()
        StatsPeriodHelper.getDetailedStats(
            context = stubContext(),
            firstUsageDate = "1990-01-01 00:00:00",
            nowMillis = now1998,
            timeZone = utc
        ) { title, startS, endS ->
            if (title == "This Year" || title.toIntOrNull() != null) queried1998.add(title)
            fakeStats(title, startS, endS)
        }
        assertEquals(listOf("This Year"), queried1998)
    }
}
