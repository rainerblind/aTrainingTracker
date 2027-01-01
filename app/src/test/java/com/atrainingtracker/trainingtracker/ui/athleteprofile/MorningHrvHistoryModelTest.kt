/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2027 Rainer Blind <rainer.blind@gmail.com>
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

import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests (`Rule 8.10.4` Lean Testing Pyramid, zero Robolectric) for
 * [MorningHrvHistoryModel.kt] (`REQ-HRV-040.4`, `REQ-HRV-041.5`, `TST-HRV-040`, `TST-HRV-041`,
 * `ATT-11132`).
 */
class MorningHrvHistoryModelTest {

    private fun entry(
        id: Long,
        dateIso: String,
        timestampMs: Long,
        posture: HrvPosture = HrvPosture.SEATED,
        rmssdMs: Double? = 45.0,
        lnRmssd: Double? = 3.81,
        restingHrBpm: Int? = 55,
        notes: String? = null,
        sleepDurationMin: Int? = 420
    ): HrvReadinessEntry = HrvReadinessEntry(
        id = id,
        timestampMs = timestampMs,
        dateIso = dateIso,
        timezoneId = "Europe/Berlin",
        restingHrBpm = restingHrBpm,
        rmssdMs = rmssdMs,
        lnRmssd = lnRmssd,
        posture = posture,
        notes = notes,
        sleepDurationMin = sleepDurationMin
    )

    @Test
    @Tst("TST-HRV-040")
    fun groupHrvHistoryByDay_emptyInput_returnsEmptyList() {
        assertTrue(groupHrvHistoryByDay(emptyList()).isEmpty())
    }

    @Test
    @Tst("TST-HRV-040")
    fun groupHrvHistoryByDay_groupsByCalendarDayNewestFirst_withWakingBeforeWearableAndDeterministicTieBreaks() {
        // Wearable on 2027-01-01 has a LATER timestamp than the waking SEATED check (sleep ended at 08:36 vs check at 08:00),
        // yet waking check must still appear first within the day card.
        val wakingJan01 = entry(
            id = 10L,
            dateIso = "2027-01-01",
            timestampMs = 1_798_786_800_000L,
            posture = HrvPosture.SEATED
        )
        val wearableJan01 = entry(
            id = 11L,
            dateIso = "2027-01-01",
            timestampMs = 1_798_788_960_000L,
            posture = HrvPosture.OVERNIGHT_WEARABLE,
            rmssdMs = null,
            lnRmssd = null,
            restingHrBpm = null,
            notes = "HealthConnect:fi.polar.polarflow"
        )
        val wakingDec31Earlier = entry(
            id = 20L,
            dateIso = "2026-12-31",
            timestampMs = 1_798_700_000_000L,
            posture = HrvPosture.SUPINE
        )
        val wakingDec31Later = entry(
            id = 21L,
            dateIso = "2026-12-31",
            timestampMs = 1_798_701_000_000L,
            posture = HrvPosture.SEATED
        )
        val wearableDec31LowId = entry(
            id = 22L,
            dateIso = "2026-12-31",
            timestampMs = 1_798_702_000_000L,
            posture = HrvPosture.OVERNIGHT_WEARABLE
        )
        val wearableDec31HighId = entry(
            id = 23L,
            dateIso = "2026-12-31",
            timestampMs = 1_798_702_000_000L,
            posture = HrvPosture.OVERNIGHT_WEARABLE
        )
        val singleDec30 = entry(
            id = 30L,
            dateIso = "2026-12-30",
            timestampMs = 1_798_614_000_000L,
            posture = HrvPosture.STANDING
        )

        val groups = groupHrvHistoryByDay(
            listOf(
                singleDec30,
                wearableJan01,
                wakingDec31Earlier,
                wearableDec31LowId,
                wakingJan01,
                wearableDec31HighId,
                wakingDec31Later
            )
        )

        assertEquals(listOf("2027-01-01", "2026-12-31", "2026-12-30"), groups.map { it.dateIso })
        assertEquals(listOf(10L, 11L), groups[0].entries.map { it.id })
        assertEquals(listOf(21L, 20L, 23L, 22L), groups[1].entries.map { it.id })
        assertEquals(listOf(30L), groups[2].entries.map { it.id })
    }

    @Test
    @Tst("TST-HRV-040")
    fun extractVisibleHrvHistoryMetrics_handlesFullPartialAndEmptyEntriesCleanly() {
        val full = extractVisibleHrvHistoryMetrics(
            entry(id = 1L, dateIso = "2027-01-01", timestampMs = 1L, rmssdMs = 17.9, lnRmssd = 2.89, restingHrBpm = 70)
        )
        assertTrue(full.hasAnyMetric)
        assertTrue(full.hasAllThreeMetrics)
        assertEquals(2.89, full.lnRmssd!!, 1e-6)
        assertEquals(17.9, full.rmssdMs!!, 1e-6)
        assertEquals(70, full.restingHrBpm)

        val rhrOnly = extractVisibleHrvHistoryMetrics(
            entry(id = 2L, dateIso = "2027-01-01", timestampMs = 2L, rmssdMs = null, lnRmssd = null, restingHrBpm = 51)
        )
        assertTrue(rhrOnly.hasAnyMetric)
        assertFalse(rhrOnly.hasAllThreeMetrics)
        assertNull(rhrOnly.lnRmssd)
        assertNull(rhrOnly.rmssdMs)
        assertEquals(51, rhrOnly.restingHrBpm)

        val hrvOnly = extractVisibleHrvHistoryMetrics(
            entry(id = 3L, dateIso = "2027-01-01", timestampMs = 3L, rmssdMs = 62.0, lnRmssd = 4.13, restingHrBpm = null)
        )
        assertTrue(hrvOnly.hasAnyMetric)
        assertFalse(hrvOnly.hasAllThreeMetrics)
        assertEquals(4.13, hrvOnly.lnRmssd!!, 1e-6)
        assertEquals(62.0, hrvOnly.rmssdMs!!, 1e-6)
        assertNull(hrvOnly.restingHrBpm)

        val sleepOnly = extractVisibleHrvHistoryMetrics(
            entry(id = 4L, dateIso = "2027-01-01", timestampMs = 4L, rmssdMs = null, lnRmssd = null, restingHrBpm = null)
        )
        assertFalse(sleepOnly.hasAnyMetric)
        assertFalse(sleepOnly.hasAllThreeMetrics)

        val legacyInvalid = extractVisibleHrvHistoryMetrics(
            entry(
                id = 5L,
                dateIso = "2027-01-01",
                timestampMs = 5L,
                rmssdMs = 0.0,
                lnRmssd = Double.NaN,
                restingHrBpm = 0
            )
        )
        assertFalse(legacyInvalid.hasAnyMetric)

        val infiniteAndNegative = extractVisibleHrvHistoryMetrics(
            entry(
                id = 6L,
                dateIso = "2027-01-01",
                timestampMs = 6L,
                rmssdMs = -5.0,
                lnRmssd = Double.POSITIVE_INFINITY,
                restingHrBpm = -1
            )
        )
        assertFalse(infiniteAndNegative.hasAnyMetric)
    }

    @Test
    @Tst("TST-HRV-041")
    fun formatHealthConnectProvenanceOrNull_parsesSingleMultiBareAndNonHealthConnectNotes() {
        assertNull(formatHealthConnectProvenanceOrNull(null))
        assertNull(formatHealthConnectProvenanceOrNull(""))
        assertNull(formatHealthConnectProvenanceOrNull("morning note"))
        assertEquals("Health Connect", formatHealthConnectProvenanceOrNull("HealthConnect"))
        assertEquals(
            "Health Connect (Polar)",
            formatHealthConnectProvenanceOrNull("HealthConnect:fi.polar.polarflow")
        )
        assertEquals(
            "Health Connect (Oura / Polar)",
            formatHealthConnectProvenanceOrNull("HealthConnect:com.ouraring.oura,fi.polar.polarflow")
        )
        assertEquals(
            "Health Connect (Garmin)",
            formatHealthConnectProvenanceOrNull("HealthConnect:com.garmin.android.apps.connectmobile")
        )
    }
}
