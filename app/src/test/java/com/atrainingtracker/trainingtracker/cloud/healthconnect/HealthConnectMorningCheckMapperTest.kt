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

package com.atrainingtracker.trainingtracker.cloud.healthconnect

import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.metadata.Metadata
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime

/**
 * Pure-JVM unit test suite for [HealthConnectMorningCheckMapper]
 * (`REQ-SET-153.2`, `REQ-SET-153.3`, `REQ-SET-153.5`, `TST-SET-153.2`, `TST-SET-153.3`).
 */
class HealthConnectMorningCheckMapperTest {

    private fun sampleEntry(
        id: Long = 42L,
        timestampMs: Long = Instant.parse("2026-12-22T06:30:00Z").toEpochMilli(),
        dateIso: String = "2026-12-22",
        timezoneId: String = "Europe/Berlin",
        rmssdMs: Double? = 68.4,
        restingHrBpm: Int? = 49,
        sleepDurationMin: Int? = 450,
        sleepBedtimeMin: Int? = 23 * 60 + 15,
        sleepWakeMin: Int? = 6 * 60 + 45,
        notes: String? = "Rested well"
    ) = HrvReadinessEntry(
        id = id,
        timestampMs = timestampMs,
        dateIso = dateIso,
        timezoneId = timezoneId,
        restingHrBpm = restingHrBpm,
        rmssdMs = rmssdMs,
        lnRmssd = rmssdMs?.takeIf { it > 0.0 }?.let { kotlin.math.ln(it) },
        hrvScore100 = 84.5,
        posture = HrvPosture.SUPINE,
        isPrimaryForDay = true,
        notes = notes,
        sleepDurationMin = sleepDurationMin,
        sleepBedtimeMin = sleepBedtimeMin,
        sleepWakeMin = sleepWakeMin
    )

    @Tst("TST-SET-153.2")
    @Test
    fun buildRecords_mapsValidHrvAndRestingHrWithExactOffsetAndDeterministicIds_tstSet153_2() {
        val entry = sampleEntry(
            id = 42L,
            timestampMs = Instant.parse("2026-12-22T06:30:00Z").toEpochMilli(),
            timezoneId = "Europe/Berlin",
            rmssdMs = 68.4,
            restingHrBpm = 49,
            sleepDurationMin = null,
            sleepBedtimeMin = null,
            sleepWakeMin = null
        )

        val snapshot = HealthConnectMorningCheckMapper.fromMorningCheckEntry(entry)
        val records = HealthConnectMorningCheckMapper.buildRecords(snapshot, clientRecordVersion = 1001L)

        assertEquals(2, records.size)
        val hrv = records.filterIsInstance<HeartRateVariabilityRmssdRecord>().single()
        assertEquals(Instant.parse("2026-12-22T06:30:00Z"), hrv.time)
        assertEquals(ZoneOffset.ofHours(1), hrv.zoneOffset)
        assertEquals(68.4, hrv.heartRateVariabilityMillis, 1e-6)
        assertEquals("att_morning_check_entry_42_hrv", hrv.metadata.clientRecordId)
        assertEquals(1001L, hrv.metadata.clientRecordVersion)
        assertEquals(Metadata.RECORDING_METHOD_ACTIVELY_RECORDED, hrv.metadata.recordingMethod)

        val rhr = records.filterIsInstance<RestingHeartRateRecord>().single()
        assertEquals(Instant.parse("2026-12-22T06:30:00Z"), rhr.time)
        assertEquals(ZoneOffset.ofHours(1), rhr.zoneOffset)
        assertEquals(49L, rhr.beatsPerMinute)
        assertEquals("att_morning_check_entry_42_rhr", rhr.metadata.clientRecordId)
        assertEquals(1001L, rhr.metadata.clientRecordVersion)
    }

    @Tst("TST-SET-153.2")
    @Test
    fun buildRecords_omitsInvalidOutOfRangeAndNonFiniteHrvAndRhrCleanly_tstSet153_2() {
        val invalidCases = listOf(
            sampleEntry(rmssdMs = null, restingHrBpm = null, sleepDurationMin = null, sleepBedtimeMin = null, sleepWakeMin = null),
            sampleEntry(rmssdMs = Double.NaN, restingHrBpm = 0, sleepDurationMin = null, sleepBedtimeMin = null, sleepWakeMin = null),
            sampleEntry(rmssdMs = Double.POSITIVE_INFINITY, restingHrBpm = -5, sleepDurationMin = null, sleepBedtimeMin = null, sleepWakeMin = null),
            sampleEntry(rmssdMs = 0.99, restingHrBpm = 301, sleepDurationMin = null, sleepBedtimeMin = null, sleepWakeMin = null),
            sampleEntry(rmssdMs = 200.01, restingHrBpm = 0, sleepDurationMin = null, sleepBedtimeMin = null, sleepWakeMin = null)
        )

        for (entry in invalidCases) {
            val records = HealthConnectMorningCheckMapper.buildRecords(
                HealthConnectMorningCheckMapper.fromMorningCheckEntry(entry),
                clientRecordVersion = 1L
            )
            assertTrue("Out-of-range/null entry must produce 0 records: $entry", records.isEmpty())
        }

        // Exact Health Connect boundary values (1.0..200.0 ms and 1..300 bpm) must succeed
        val minBoundary = HealthConnectMorningCheckMapper.buildRecords(
            HealthConnectMorningCheckMapper.fromMorningCheckEntry(
                sampleEntry(rmssdMs = 1.0, restingHrBpm = 1, sleepDurationMin = null, sleepBedtimeMin = null, sleepWakeMin = null)
            ),
            clientRecordVersion = 2L
        )
        assertEquals(2, minBoundary.size)

        val maxBoundary = HealthConnectMorningCheckMapper.buildRecords(
            HealthConnectMorningCheckMapper.fromMorningCheckEntry(
                sampleEntry(rmssdMs = 200.0, restingHrBpm = 300, sleepDurationMin = null, sleepBedtimeMin = null, sleepWakeMin = null)
            ),
            clientRecordVersion = 3L
        )
        assertEquals(2, maxBoundary.size)
    }

    @Tst("TST-SET-153.3")
    @Test
    fun buildRecords_mapsOvernightBedtimeWakeRolloverSameDayAndDstAccurately_tstSet153_3() {
        // 1. Overnight rollover: 23:15 on 2026-12-21 -> 06:45 on 2026-12-22 in Europe/Berlin (+01:00)
        val overnight = sampleEntry(
            dateIso = "2026-12-22",
            timezoneId = "Europe/Berlin",
            rmssdMs = null,
            restingHrBpm = null,
            sleepBedtimeMin = 23 * 60 + 15,
            sleepWakeMin = 6 * 60 + 45,
            notes = "Deep sleep"
        )
        val sleep = HealthConnectMorningCheckMapper.buildRecords(
            HealthConnectMorningCheckMapper.fromMorningCheckEntry(overnight),
            clientRecordVersion = 10L
        ).filterIsInstance<SleepSessionRecord>().single()

        assertEquals(ZonedDateTime.parse("2026-12-21T23:15:00+01:00").toInstant(), sleep.startTime)
        assertEquals(ZoneOffset.ofHours(1), sleep.startZoneOffset)
        assertEquals(ZonedDateTime.parse("2026-12-22T06:45:00+01:00").toInstant(), sleep.endTime)
        assertEquals(ZoneOffset.ofHours(1), sleep.endZoneOffset)
        assertEquals(450L, Duration.between(sleep.startTime, sleep.endTime).toMinutes())
        assertEquals("Deep sleep", sleep.notes)
        assertEquals("att_morning_check_entry_42_sleep", sleep.metadata.clientRecordId)
        assertEquals(Metadata.RECORDING_METHOD_MANUAL_ENTRY, sleep.metadata.recordingMethod)

        // 2. Same-day sleep (01:00 -> 07:30 on 2026-12-22)
        val sameDay = overnight.copy(sleepBedtimeMin = 60, sleepWakeMin = 7 * 60 + 30)
        val sameDaySleep = HealthConnectMorningCheckMapper.buildRecords(
            HealthConnectMorningCheckMapper.fromMorningCheckEntry(sameDay),
            clientRecordVersion = 11L
        ).filterIsInstance<SleepSessionRecord>().single()
        assertEquals(ZonedDateTime.parse("2026-12-22T01:00:00+01:00").toInstant(), sameDaySleep.startTime)
        assertEquals(ZonedDateTime.parse("2026-12-22T07:30:00+01:00").toInstant(), sameDaySleep.endTime)

        // 3. DST spring-forward night in Europe/Berlin (2026-03-29: 23:00 +01:00 -> 07:00 +02:00 = 7h)
        val dstNight = overnight.copy(
            dateIso = "2026-03-29",
            sleepBedtimeMin = 23 * 60,
            sleepWakeMin = 7 * 60
        )
        val dstSleep = HealthConnectMorningCheckMapper.buildRecords(
            HealthConnectMorningCheckMapper.fromMorningCheckEntry(dstNight),
            clientRecordVersion = 12L
        ).filterIsInstance<SleepSessionRecord>().single()
        assertEquals(ZoneOffset.ofHours(1), dstSleep.startZoneOffset)
        assertEquals(ZoneOffset.ofHours(2), dstSleep.endZoneOffset)
        assertEquals(420L, Duration.between(dstSleep.startTime, dstSleep.endTime).toMinutes())
    }

    @Tst("TST-SET-153.3")
    @Test
    fun buildRecords_handlesDurationOnlyEqualClockTimesInvalidTzDateAndReusableSnapshot_tstSet153_3() {
        // 1. Duration-only fallback anchored at timestampMs
        val ts = Instant.parse("2026-12-22T07:00:00Z")
        val durationOnly = sampleEntry(
            timestampMs = ts.toEpochMilli(),
            timezoneId = "UTC",
            rmssdMs = null,
            restingHrBpm = null,
            sleepDurationMin = 420,
            sleepBedtimeMin = null,
            sleepWakeMin = null,
            notes = "   "
        )
        val sleep = HealthConnectMorningCheckMapper.buildRecords(
            HealthConnectMorningCheckMapper.fromMorningCheckEntry(durationOnly),
            clientRecordVersion = 20L
        ).filterIsInstance<SleepSessionRecord>().single()
        assertEquals(ts.minusSeconds(420L * 60L), sleep.startTime)
        assertEquals(ts, sleep.endTime)
        assertNull("Blank notes must map to null", sleep.notes)

        // 2. Equal bedtime == wake produces 0m interval -> omitted cleanly without throwing
        val equalClock = sampleEntry(
            rmssdMs = null,
            restingHrBpm = null,
            sleepBedtimeMin = 360,
            sleepWakeMin = 360
        )
        assertTrue(
            HealthConnectMorningCheckMapper.buildRecords(
                HealthConnectMorningCheckMapper.fromMorningCheckEntry(equalClock),
                clientRecordVersion = 21L
            ).isEmpty()
        )

        // 3. Defensive fallback on malformed timezoneId and dateIso (Gate 3 Note #3)
        val malformed = sampleEntry(
            id = 0L,
            timezoneId = "Invalid/Timezone",
            dateIso = "not-a-date",
            sleepBedtimeMin = 23 * 60,
            sleepWakeMin = 7 * 60
        )
        val malformedRecords = HealthConnectMorningCheckMapper.buildRecords(
            HealthConnectMorningCheckMapper.fromMorningCheckEntry(malformed),
            clientRecordVersion = 22L
        )
        assertEquals(3, malformedRecords.size)
        assertTrue(malformedRecords.first().metadata.clientRecordId!!.startsWith("att_morning_check_not-a-date_"))

        // 4. includeSleep = false omits Sleep while preserving HRV & RHR
        val withoutSleep = HealthConnectMorningCheckMapper.buildRecords(
            HealthConnectMorningCheckMapper.fromMorningCheckEntry(sampleEntry(), includeSleep = false),
            clientRecordVersion = 23L
        )
        assertEquals(2, withoutSleep.size)
        assertTrue(withoutSleep.none { it is SleepSessionRecord })

        // 5. Reusable HealthConnectWellnessSnapshot for passive wearable export (ATT-9616)
        val wearableSnapshot = HealthConnectWellnessSnapshot(
            clientIdPrefix = "polar_loop_2026-12-22",
            timestampMs = ts.toEpochMilli(),
            dateIso = "2026-12-22",
            timezoneId = "UTC",
            rmssdMs = 55.0,
            restingHrBpm = 48,
            sleepDurationMin = 480,
            isActiveSensorMeasurement = false,
            isManualSleep = false
        )
        val wearableRecords = HealthConnectMorningCheckMapper.buildRecords(wearableSnapshot, clientRecordVersion = 24L)
        assertEquals(3, wearableRecords.size)
        assertTrue(wearableRecords.all { it.metadata.recordingMethod == Metadata.RECORDING_METHOD_AUTOMATICALLY_RECORDED })
    }
}
