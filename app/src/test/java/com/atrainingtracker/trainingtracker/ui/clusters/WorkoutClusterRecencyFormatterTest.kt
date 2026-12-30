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
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Verifies calendar-day boundary semantics in [WorkoutClusterRecencyFormatter] (`REQ-DAT-055.4`,
 * `TST-DAT-055.3`, `ATT-10139`).
 */
class WorkoutClusterRecencyFormatterTest {

    private val zone = ZoneId.of("Europe/Berlin")

    private fun mockContext(): Context = mockk<Context>().apply {
        every { getString(R.string.cluster_stats_today) } returns "Today"
        every { getString(R.string.cluster_stats_yesterday) } returns "Yesterday"
        every { getString(R.string.cluster_stats_days_ago, any()) } answers {
            val args = secondArg<Array<Any>>()
            "${args[0]}d ago"
        }
        every { getString(R.string.cluster_stats_weeks_ago, any()) } answers {
            val args = secondArg<Array<Any>>()
            "${args[0]}w ago"
        }
    }

    private fun epochSec(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(zone).toEpochSecond()

    @Test
    @Tst("TST-DAT-055.3")
    fun lateNightYesterdayEvaluatedNextMorning_returnsYesterdayNotToday() {
        val ctx = mockContext()
        val lastHitS = epochSec(2026, 12, 28, 23, 0)
        val nowS = epochSec(2026, 12, 29, 8, 0)

        val formatted = WorkoutClusterRecencyFormatter.formatRelativeRecency(ctx, lastHitS, nowS, zone)
        assertTrue(
            "23:00 yesterday evaluated at 08:00 today must format as Yesterday (9h across midnight): $formatted",
            formatted.endsWith("(Yesterday)"),
        )
    }

    @Test
    @Tst("TST-DAT-055.3")
    fun recencyBuckets_coverNullTodayDaysAndWeeks() {
        val ctx = mockContext()
        val nowS = epochSec(2026, 12, 29, 12, 0)

        assertEquals("", WorkoutClusterRecencyFormatter.formatRelativeRecency(ctx, null, nowS, zone))
        assertTrue(
            WorkoutClusterRecencyFormatter.formatRelativeRecency(ctx, epochSec(2026, 12, 29, 6, 0), nowS, zone)
                .endsWith("(Today)"),
        )
        assertTrue(
            WorkoutClusterRecencyFormatter.formatRelativeRecency(ctx, epochSec(2026, 12, 25, 22, 0), nowS, zone)
                .endsWith("(4d ago)"),
        )
        assertTrue(
            WorkoutClusterRecencyFormatter.formatRelativeRecency(ctx, epochSec(2026, 12, 15, 10, 0), nowS, zone)
                .endsWith("(2w ago)"),
        )
    }

    @Test
    @Tst("TST-DAT-055.3")
    fun formatRelativeRecency_usesPassedZoneIdForDateStringAcrossMidnight() {
        val ctx = mockContext()
        val originalTz = java.util.TimeZone.getDefault()
        try {
            // Host JVM in America/Los_Angeles (UTC-8), caller asks for Asia/Tokyo (UTC+9):
            // 2026-12-28T23:30:00Z is Dec 28 15:30 in LA, but Dec 29 08:30 in Tokyo.
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("America/Los_Angeles"))
            val tokyo = ZoneId.of("Asia/Tokyo")
            val hitS = java.time.Instant.parse("2026-12-28T23:30:00Z").epochSecond
            val nowS = java.time.Instant.parse("2026-12-29T02:00:00Z").epochSecond // Dec 29 11:00 in Tokyo

            val formatted = WorkoutClusterRecencyFormatter.formatRelativeRecency(ctx, hitS, nowS, tokyo)
            val expectedDate = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM)
                .apply { timeZone = java.util.TimeZone.getTimeZone(tokyo) }
                .format(java.util.Date(hitS * 1_000L))
            assertEquals("$expectedDate (Today)", formatted)
        } finally {
            java.util.TimeZone.setDefault(originalTz)
        }
    }
}
