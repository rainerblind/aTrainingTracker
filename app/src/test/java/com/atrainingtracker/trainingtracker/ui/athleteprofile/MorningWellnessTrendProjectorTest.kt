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

package com.atrainingtracker.trainingtracker.ui.athleteprofile

import com.atrainingtracker.trainingtracker.testing.Tst

import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Pure-JVM unit tests for [MorningWellnessTrendProjector] and [MorningWellnessTrendModel]
 * (`REQ-HRV-056`, `TST-HRV-056.1`–`.4`).
 */
class MorningWellnessTrendProjectorTest {

    private val endDate = LocalDate.of(2026, 12, 1)

    private val allEnabled = MorningWellnessVisibilityConfig(
        showSleepDurationAndQuality = true,
        showMorningEnergy = true,
        showMuscleSoreness = true,
        showContextTags = true
    )

    private fun pureWellnessEntry(
        id: Long = 1L,
        date: LocalDate = endDate,
        isPrimary: Boolean = true,
        timestampMs: Long = 1_764_000_000_000L + id * 1_000L,
        sleepMin: Int? = 450,
        bedMin: Int? = 23 * 60,
        wakeMin: Int? = 6 * 60 + 30,
        sleepQual: Int? = 4,
        energy: Int? = 4,
        soreness: Int? = 2,
        contextTags: String? = null
    ) = HrvReadinessEntry(
        id = id,
        timestampMs = timestampMs,
        dateIso = date.toString(),
        timezoneId = "UTC",
        restingHrBpm = null,
        rmssdMs = null,
        lnRmssd = null,
        posture = HrvPosture.SUPINE,
        isPrimaryForDay = isPrimary,
        sleepDurationMin = sleepMin,
        sleepBedtimeMin = bedMin,
        sleepWakeMin = wakeMin,
        sleepQuality1To5 = sleepQual,
        morningEnergy1To5 = energy,
        muscleSoreness1To5 = soreness,
        contextTags = contextTags
    )

    @Test
    @Tst("TST-HRV-056.1")
    fun `buildSeries generates exact 7d, 14d, and 28d calendar slots with sparse gaps (TST-HRV-056_2, TST-HRV-056_3)`() {
        val entries = listOf(
            pureWellnessEntry(id = 1L, date = endDate.minusDays(5), sleepMin = 420, energy = 3),
            pureWellnessEntry(id = 2L, date = endDate, sleepMin = 480, energy = 5)
        )

        val series7 = MorningWellnessTrendProjector.buildSeries(entries, WellnessTimeRange.DAYS_7, allEnabled, endDate)
        val series14 = MorningWellnessTrendProjector.buildSeries(entries, WellnessTimeRange.DAYS_14, allEnabled, endDate)
        val series28 = MorningWellnessTrendProjector.buildSeries(entries, WellnessTimeRange.WEEKS_4, allEnabled, endDate)

        assertEquals(7, series7.days.size)
        assertEquals(14, series14.days.size)
        assertEquals(28, series28.days.size)
        assertEquals(2, series7.loggedDayCount)
        assertEquals(6, series7.defaultSelectedIndex)
        assertEquals(endDate.minusDays(6).toString(), series7.days.first().dateIso)
        assertEquals(endDate.toString(), series7.days.last().dateIso)
        assertTrue(series7.days[1].hasData)
        assertFalse("Unlogged intermediate days must render as clean gaps", series7.days[2].hasData)
        assertNull(series7.days[2].sleepDurationMin)
        assertNull(series7.days[2].morningEnergy1To5)
        assertTrue(series7.days[6].hasData)
    }

    @Test
    @Tst("TST-HRV-056.1")
    fun `pure wellness entries without HRV sensor fields are projected and detected (TST-HRV-056_3)`() {
        val entry = pureWellnessEntry(
            id = 10L,
            date = endDate.minusDays(1),
            sleepMin = 455,
            bedMin = 22 * 60 + 45,
            wakeMin = 6 * 60 + 20,
            sleepQual = 5,
            energy = 4,
            soreness = 1,
            contextTags = "Rest"
        )
        assertNull(entry.rmssdMs)
        assertNull(entry.lnRmssd)
        assertTrue(MorningWellnessTrendProjector.hasVisibleWellnessData(entry, allEnabled))
        assertTrue(MorningWellnessTrendProjector.hasAnyWellnessEntries(listOf(entry), allEnabled))

        val series = MorningWellnessTrendProjector.buildSeries(listOf(entry), WellnessTimeRange.DAYS_7, allEnabled, endDate)
        assertEquals(1, series.loggedDayCount)
        val day = series.days[5]
        assertTrue(day.hasData)
        assertEquals(455, day.sleepDurationMin)
        assertEquals(22 * 60 + 45, day.sleepBedtimeMin)
        assertEquals(6 * 60 + 20, day.sleepWakeMin)
        assertEquals(5, day.sleepQuality1To5)
        assertEquals(4, day.morningEnergy1To5)
        assertEquals(5, day.muscleFeel1To5)
        assertTrue(day.hasRest)
    }

    @Test
    @Tst("TST-HRV-056.1")
    fun `settings visibility filters disabled lanes and metrics out cleanly (TST-HRV-056_3)`() {
        val entry = pureWellnessEntry(
            date = endDate,
            sleepMin = 460,
            sleepQual = 4,
            energy = 5,
            soreness = 3,
            contextTags = "Alcohol:2,Sick"
        )
        val energyOnly = MorningWellnessVisibilityConfig(
            showSleepDurationAndQuality = false,
            showMorningEnergy = true,
            showMuscleSoreness = false,
            showContextTags = false
        )

        assertFalse(energyOnly.showSleepLane)
        assertTrue(energyOnly.showRatingsLane)
        assertFalse(energyOnly.showContextLane)

        val series = MorningWellnessTrendProjector.buildSeries(listOf(entry), WellnessTimeRange.DAYS_7, energyOnly, endDate)
        val day = series.days.last()
        assertTrue(day.hasData)
        assertNull("Disabled sleep duration must be filtered out", day.sleepDurationMin)
        assertNull("Disabled sleep quality must be filtered out", day.sleepQuality1To5)
        assertEquals(5, day.morningEnergy1To5)
        assertNull("Disabled muscle feel must be filtered out", day.muscleFeel1To5)
        assertFalse("Disabled context tags must be filtered out", day.hasAlcohol)
        assertFalse(day.hasSick)
        assertNull(day.rawContextTags)

        val noneEnabled = MorningWellnessVisibilityConfig(false, false, false, false)
        assertFalse(noneEnabled.hasAnyEnabled)
        assertFalse(MorningWellnessTrendProjector.hasVisibleWellnessData(entry, noneEnabled))
    }

    @Test
    @Tst("TST-HRV-056.1")
    fun `daily deduplication prefers primary wellness entry over HRV-only stub on same day (TST-HRV-056_3)`() {
        val hrvOnlyPrimary = HrvReadinessEntry(
            id = 1L,
            timestampMs = 1_764_000_000_000L,
            dateIso = endDate.toString(),
            timezoneId = "UTC",
            rmssdMs = 68.0,
            lnRmssd = 4.22,
            posture = HrvPosture.OVERNIGHT_WEARABLE,
            isPrimaryForDay = true
        )
        val morningWellness = pureWellnessEntry(
            id = 2L,
            date = endDate,
            isPrimary = false,
            sleepMin = 445,
            sleepQual = 4,
            energy = 5,
            contextTags = "Travel"
        )

        val series = MorningWellnessTrendProjector.buildSeries(
            entries = listOf(hrvOnlyPrimary, morningWellness),
            timeRange = WellnessTimeRange.DAYS_7,
            visibility = allEnabled,
            endDate = endDate
        )
        val day = series.days.last()
        assertTrue(day.hasData)
        assertEquals(445, day.sleepDurationMin)
        assertEquals(5, day.morningEnergy1To5)
        assertTrue(day.hasTravel)
    }

    @Test
    @Tst("TST-HRV-056.1")
    fun `alcohol portion counts 1 to 4+ and legacy Alcohol map to mild, moderate, high tiers (TST-HRV-056_4)`() {
        val entries = listOf(
            pureWellnessEntry(id = 1L, date = endDate.minusDays(4), contextTags = "Alcohol"),
            pureWellnessEntry(id = 2L, date = endDate.minusDays(3), contextTags = "Alcohol:1,Rest"),
            pureWellnessEntry(id = 3L, date = endDate.minusDays(2), contextTags = "Alcohol:2,Travel"),
            pureWellnessEntry(id = 4L, date = endDate.minusDays(1), contextTags = "Alcohol:3"),
            pureWellnessEntry(id = 5L, date = endDate, contextTags = "Alcohol:4+,Sick")
        )

        val series = MorningWellnessTrendProjector.buildSeries(entries, WellnessTimeRange.DAYS_7, allEnabled, endDate)

        val dLegacy = series.days[2]
        assertTrue(dLegacy.hasAlcohol)
        assertNull(dLegacy.alcoholPortions)
        assertEquals(AlcoholIntensity.MILD, dLegacy.alcoholIntensity)
        assertEquals("•", dLegacy.alcoholBadgeLabel)

        val d1 = series.days[3]
        assertEquals(1, d1.alcoholPortions)
        assertEquals(AlcoholIntensity.MILD, d1.alcoholIntensity)
        assertEquals("1", d1.alcoholBadgeLabel)
        assertTrue(d1.hasRest)

        val d2 = series.days[4]
        assertEquals(2, d2.alcoholPortions)
        assertEquals(AlcoholIntensity.MODERATE, d2.alcoholIntensity)
        assertEquals("2", d2.alcoholBadgeLabel)
        assertTrue(d2.hasTravel)

        val d3 = series.days[5]
        assertEquals(3, d3.alcoholPortions)
        assertEquals(AlcoholIntensity.HIGH, d3.alcoholIntensity)
        assertEquals("3", d3.alcoholBadgeLabel)

        val d4Plus = series.days[6]
        assertEquals(4, d4Plus.alcoholPortions)
        assertTrue(d4Plus.alcoholIsPlus)
        assertEquals(AlcoholIntensity.HIGH, d4Plus.alcoholIntensity)
        assertEquals("4+", d4Plus.alcoholBadgeLabel)
        assertTrue(d4Plus.hasSick)
    }

    @Test
    @Tst("TST-HRV-056.1")
    fun `slot hit-testing, X-axis ticks, and dynamic sleep Y-axis ceiling behave cleanly (TST-HRV-056_2, TST-HRV-056_4)`() {
        assertEquals(0, MorningWellnessTrendProjector.findSlotIndexForX(touchX = 0f, leftPad = 40f, plotWidth = 280f, dayCount = 7))
        assertEquals(0, MorningWellnessTrendProjector.findSlotIndexForX(touchX = 45f, leftPad = 40f, plotWidth = 280f, dayCount = 7))
        assertEquals(3, MorningWellnessTrendProjector.findSlotIndexForX(touchX = 180f, leftPad = 40f, plotWidth = 280f, dayCount = 7))
        assertEquals(6, MorningWellnessTrendProjector.findSlotIndexForX(touchX = 400f, leftPad = 40f, plotWidth = 280f, dayCount = 7))
        assertNull(MorningWellnessTrendProjector.findSlotIndexForX(touchX = 100f, leftPad = 40f, plotWidth = 280f, dayCount = 0))

        assertEquals(listOf(0, 2, 4, 6), MorningWellnessTrendProjector.resolveXAxisTickIndices(WellnessTimeRange.DAYS_7, 7))
        assertEquals(listOf(0, 4, 8, 13), MorningWellnessTrendProjector.resolveXAxisTickIndices(WellnessTimeRange.DAYS_14, 14))
        assertEquals(listOf(0, 9, 18, 27), MorningWellnessTrendProjector.resolveXAxisTickIndices(WellnessTimeRange.WEEKS_4, 28))

        val longSleep = pureWellnessEntry(date = endDate, sleepMin = 11 * 60)
        val series = MorningWellnessTrendProjector.buildSeries(listOf(longSleep), WellnessTimeRange.DAYS_7, allEnabled, endDate)
        assertEquals(12f, series.sleepMaxHours, 0.01f)
    }

    @Test
    @Tst("TST-HRV-056.1")
    fun `muscleFeel projects upward-is-better with legacy soreness inversion (TST-HRV-056_3, TST-HRV-056_4)`() {
        // ATT-10009 Criterion 2 & 3: muscle_soreness_1_5 = 1 (no soreness) -> muscleFeel1To5 = 5 (top),
        // muscle_soreness_1_5 = 5 (severe soreness) -> muscleFeel1To5 = 1 (bottom).
        val freshDay = pureWellnessEntry(
            id = 101L,
            date = endDate.minusDays(1),
            sleepQual = 5,
            energy = 5,
            soreness = 1
        )
        val soreDay = pureWellnessEntry(
            id = 102L,
            date = endDate,
            sleepQual = 2,
            energy = 1,
            soreness = 5
        )
        val series = MorningWellnessTrendProjector.buildSeries(
            entries = listOf(freshDay, soreDay),
            timeRange = WellnessTimeRange.DAYS_7,
            visibility = allEnabled,
            endDate = endDate
        )
        val projectedFresh = series.days[5]
        assertEquals(5, projectedFresh.sleepQuality1To5)
        assertEquals(5, projectedFresh.morningEnergy1To5)
        assertEquals(5, projectedFresh.muscleFeel1To5)

        val projectedSore = series.days[6]
        assertEquals(2, projectedSore.sleepQuality1To5)
        assertEquals(1, projectedSore.morningEnergy1To5)
        assertEquals(1, projectedSore.muscleFeel1To5)
    }

    @Test
    @Tst("TST-HRV-056.1", "TST-HRV-060.4")
    fun `structured Injured tag projects hasInjured and hasAnyContextTag including Injured-only days (TST-HRV-060_4)`() {
        val injuredOnly = pureWellnessEntry(
            id = 201L,
            date = endDate.minusDays(1),
            sleepMin = null,
            bedMin = null,
            wakeMin = null,
            sleepQual = null,
            energy = null,
            soreness = null,
            contextTags = "Injured:s=2;d=knee;n=stairs"
        )
        val allFourTags = pureWellnessEntry(
            id = 202L,
            date = endDate,
            contextTags = "Alcohol:2,Sick:s=1;d=fatigue,Injured:s=3;d=calf,Travel,Rest"
        )

        val series = MorningWellnessTrendProjector.buildSeries(
            entries = listOf(injuredOnly, allFourTags),
            timeRange = WellnessTimeRange.DAYS_7,
            visibility = allEnabled,
            endDate = endDate
        )

        val dayInjuredOnly = series.days[5]
        assertTrue(dayInjuredOnly.hasData)
        assertTrue("Injured-only day must set hasInjured=true", dayInjuredOnly.hasInjured)
        assertTrue("Injured-only day must set hasAnyContextTag=true", dayInjuredOnly.hasAnyContextTag)
        assertFalse(dayInjuredOnly.hasSick)
        assertFalse(dayInjuredOnly.hasTravel)
        assertFalse(dayInjuredOnly.hasRest)

        val dayAllFour = series.days[6]
        assertTrue(dayAllFour.hasAlcohol)
        assertTrue(dayAllFour.hasSick)
        assertTrue(dayAllFour.hasInjured)
        assertTrue(dayAllFour.hasTravel)
        assertTrue(dayAllFour.hasRest)

        // When context tags are disabled in visibility config, hasInjured must be filtered out
        val tagsHidden = allEnabled.copy(showContextTags = false)
        val filteredSeries = MorningWellnessTrendProjector.buildSeries(
            entries = listOf(allFourTags),
            timeRange = WellnessTimeRange.DAYS_7,
            visibility = tagsHidden,
            endDate = endDate
        )
        assertFalse(filteredSeries.days[6].hasInjured)
        assertFalse(filteredSeries.days[6].hasAnyContextTag)
    }

    @Test
    @Tst("TST-PER-039.4")
    fun `overnight wearable sleep renders on unlogged days while waking Morning Check wins same-day collision (TST-PER-039_4)`() {
        val overnightOnlyDay = endDate.minusDays(2)
        val collisionDay = endDate
        val overnightPrev = HrvReadinessEntry(
            id = 301L,
            timestampMs = 1_764_390_000_000L,
            dateIso = overnightOnlyDay.toString(),
            timezoneId = "UTC",
            restingHrBpm = 50,
            rmssdMs = null,
            lnRmssd = null,
            posture = HrvPosture.OVERNIGHT_WEARABLE,
            isPrimaryForDay = true,
            notes = "HealthConnect:fi.polar.polarflow",
            sleepDurationMin = 465,
            sleepBedtimeMin = 22 * 60 + 45,
            sleepWakeMin = 6 * 60 + 30
        )
        val overnightToday = overnightPrev.copy(
            id = 302L,
            timestampMs = 1_764_570_000_000L,
            dateIso = collisionDay.toString(),
            sleepDurationMin = 420
        )
        val wakingToday = pureWellnessEntry(
            id = 303L,
            date = collisionDay,
            isPrimary = false,
            timestampMs = 1_764_560_000_000L,
            sleepMin = 480,
            energy = 5
        )

        val series = MorningWellnessTrendProjector.buildSeries(
            entries = listOf(overnightPrev, overnightToday, wakingToday),
            timeRange = WellnessTimeRange.DAYS_7,
            visibility = allEnabled,
            endDate = endDate
        )

        val unloggedDayPoint = series.days.first { it.dateIso == overnightOnlyDay.toString() }
        assertTrue("Overnight wearable sleep must populate unlogged wellness days", unloggedDayPoint.hasData)
        assertEquals(465, unloggedDayPoint.sleepDurationMin)

        val collisionPoint = series.days.first { it.dateIso == collisionDay.toString() }
        assertEquals("Waking entry must win same-day collision over OVERNIGHT_WEARABLE", 480, collisionPoint.sleepDurationMin)
        assertEquals(5, collisionPoint.morningEnergy1To5)
    }
}
