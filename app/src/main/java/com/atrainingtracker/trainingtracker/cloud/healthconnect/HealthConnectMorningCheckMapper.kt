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
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * Reusable wellness export snapshot mapped to Android Health Connect records (`REQ-SET-153.2`,
 * `REQ-SET-153.3`). Designed for Morning Check exports and future wearable wellness exporters
 * such as Polar Loop (`ATT-9616`).
 */
data class HealthConnectWellnessSnapshot(
    val clientIdPrefix: String,
    val timestampMs: Long,
    val dateIso: String,
    val timezoneId: String,
    val rmssdMs: Double? = null,
    val restingHrBpm: Int? = null,
    val sleepDurationMin: Int? = null,
    val sleepBedtimeMin: Int? = null,
    val sleepWakeMin: Int? = null,
    val sleepNotes: String? = null,
    val isActiveSensorMeasurement: Boolean = true,
    val isManualSleep: Boolean = true
)

/**
 * Pure-JVM mapper transforming [HrvReadinessEntry] and reusable [HealthConnectWellnessSnapshot]
 * payloads into validated Health Connect `1.1.0` records (`REQ-SET-153.2`, `REQ-SET-153.3`,
 * `REQ-SET-153.5`).
 */
object HealthConnectMorningCheckMapper {

    const val MIN_HRV_RMSSD_MS = 1.0
    const val MAX_HRV_RMSSD_MS = 200.0
    const val MIN_RESTING_HR_BPM = 1
    const val MAX_RESTING_HR_BPM = 300
    const val MINUTES_PER_HOUR = 60
    const val MINUTES_PER_DAY = 24 * MINUTES_PER_HOUR
    private const val CLIENT_ID_PREFIX_BASE = "att_morning_check_"
    private const val HEALTH_CONNECT_NOTE_PREFIX = "HealthConnect"

    /**
     * Builds a deterministic client record ID prefix for [entry] (`REQ-SET-153.5`).
     * Uses persisted primary key `entry.id` whenever available so subsequent edits update
     * the exact same Health Connect records in place.
     */
    @JvmStatic
    fun buildClientIdPrefix(entry: HrvReadinessEntry): String {
        val entryKey = if (entry.id > 0L) "entry_${entry.id}" else "${entry.dateIso}_${entry.timestampMs}"
        return "$CLIENT_ID_PREFIX_BASE$entryKey"
    }

    /**
     * Converts a Morning Check [HrvReadinessEntry] into a reusable [HealthConnectWellnessSnapshot].
     * When [includeSleep] is `false` (e.g., unedited external Health Connect sleep prefill),
     * sleep fields are cleared to prevent sleep echo-loops (`REQ-SET-153.6`).
     */
    @JvmStatic
    fun fromMorningCheckEntry(
        entry: HrvReadinessEntry,
        includeSleep: Boolean = true
    ): HealthConnectWellnessSnapshot = HealthConnectWellnessSnapshot(
        clientIdPrefix = buildClientIdPrefix(entry),
        timestampMs = entry.timestampMs,
        dateIso = entry.dateIso,
        timezoneId = entry.timezoneId,
        rmssdMs = entry.rmssdMs,
        restingHrBpm = entry.restingHrBpm,
        sleepDurationMin = if (includeSleep) entry.sleepDurationMin else null,
        sleepBedtimeMin = if (includeSleep) entry.sleepBedtimeMin else null,
        sleepWakeMin = if (includeSleep) entry.sleepWakeMin else null,
        sleepNotes = if (includeSleep) sanitizeUserNotes(entry.notes) else null,
        isActiveSensorMeasurement = true,
        isManualSleep = true
    )

    /**
     * Maps all valid measurements in [snapshot] into Health Connect records carrying deterministic
     * `clientRecordId`s and the supplied monotonic [clientRecordVersion].
     */
    @JvmStatic
    fun buildRecords(
        snapshot: HealthConnectWellnessSnapshot,
        clientRecordVersion: Long
    ): List<Record> {
        val zoneId = resolveZoneId(snapshot.timezoneId)
        val measurementInstant = Instant.ofEpochMilli(snapshot.timestampMs)
        val measurementOffset = zoneId.rules.getOffset(measurementInstant)

        return buildList {
            buildHrvRecord(snapshot, measurementInstant, measurementOffset, clientRecordVersion)?.let(::add)
            buildRestingHrRecord(snapshot, measurementInstant, measurementOffset, clientRecordVersion)?.let(::add)
            buildSleepRecord(snapshot, zoneId, measurementInstant, clientRecordVersion)?.let(::add)
        }
    }

    private fun buildHrvRecord(
        snapshot: HealthConnectWellnessSnapshot,
        instant: Instant,
        offset: ZoneOffset,
        version: Long
    ): HeartRateVariabilityRmssdRecord? {
        val rmssd = snapshot.rmssdMs?.takeIf { it.isFinite() && it in MIN_HRV_RMSSD_MS..MAX_HRV_RMSSD_MS }
            ?: return null
        return HeartRateVariabilityRmssdRecord(
            time = instant,
            zoneOffset = offset,
            heartRateVariabilityMillis = rmssd,
            metadata = createBiometricMetadata(
                clientRecordId = "${snapshot.clientIdPrefix}_hrv",
                clientRecordVersion = version,
                isActiveMeasurement = snapshot.isActiveSensorMeasurement
            )
        )
    }

    private fun buildRestingHrRecord(
        snapshot: HealthConnectWellnessSnapshot,
        instant: Instant,
        offset: ZoneOffset,
        version: Long
    ): RestingHeartRateRecord? {
        val bpm = snapshot.restingHrBpm?.takeIf { it in MIN_RESTING_HR_BPM..MAX_RESTING_HR_BPM }
            ?: return null
        return RestingHeartRateRecord(
            time = instant,
            zoneOffset = offset,
            beatsPerMinute = bpm.toLong(),
            metadata = createBiometricMetadata(
                clientRecordId = "${snapshot.clientIdPrefix}_rhr",
                clientRecordVersion = version,
                isActiveMeasurement = snapshot.isActiveSensorMeasurement
            )
        )
    }

    private fun buildSleepRecord(
        snapshot: HealthConnectWellnessSnapshot,
        zoneId: ZoneId,
        measurementInstant: Instant,
        version: Long
    ): SleepSessionRecord? {
        val interval = resolveSleepInterval(snapshot, zoneId, measurementInstant) ?: return null
        val metadata = if (snapshot.isManualSleep) {
            Metadata.manualEntry(
                clientRecordId = "${snapshot.clientIdPrefix}_sleep",
                clientRecordVersion = version
            )
        } else {
            Metadata.autoRecorded(
                device = Device(type = Device.TYPE_WATCH),
                clientRecordId = "${snapshot.clientIdPrefix}_sleep",
                clientRecordVersion = version
            )
        }
        return SleepSessionRecord(
            startTime = interval.startTime,
            startZoneOffset = interval.startOffset,
            endTime = interval.endTime,
            endZoneOffset = interval.endOffset,
            metadata = metadata,
            notes = sanitizeUserNotes(snapshot.sleepNotes)
        )
    }

    private data class ResolvedSleepInterval(
        val startTime: Instant,
        val startOffset: ZoneOffset,
        val endTime: Instant,
        val endOffset: ZoneOffset
    )

    private fun resolveSleepInterval(
        snapshot: HealthConnectWellnessSnapshot,
        zoneId: ZoneId,
        measurementInstant: Instant
    ): ResolvedSleepInterval? {
        val bedRaw = snapshot.sleepBedtimeMin
        val wakeRaw = snapshot.sleepWakeMin
        val interval = if (bedRaw != null && wakeRaw != null) {
            resolveBedtimeWakeInterval(bedRaw, wakeRaw, snapshot.dateIso, zoneId, measurementInstant)
        } else {
            resolveDurationOnlyInterval(snapshot.sleepDurationMin, zoneId, measurementInstant)
        }
        return interval?.takeIf { it.startTime.isBefore(it.endTime) }
    }

    private fun resolveBedtimeWakeInterval(
        bedRaw: Int,
        wakeRaw: Int,
        dateIso: String,
        zoneId: ZoneId,
        measurementInstant: Instant
    ): ResolvedSleepInterval {
        val bedMin = Math.floorMod(bedRaw, MINUTES_PER_DAY)
        val wakeMin = Math.floorMod(wakeRaw, MINUTES_PER_DAY)
        val wakeDate = resolveLocalDate(dateIso, measurementInstant, zoneId)
        val bedDate = if (bedMin > wakeMin) wakeDate.minusDays(1L) else wakeDate
        val bedZdt = ZonedDateTime.of(
            bedDate,
            LocalTime.of(bedMin / MINUTES_PER_HOUR, bedMin % MINUTES_PER_HOUR),
            zoneId
        )
        val wakeZdt = ZonedDateTime.of(
            wakeDate,
            LocalTime.of(wakeMin / MINUTES_PER_HOUR, wakeMin % MINUTES_PER_HOUR),
            zoneId
        )
        return ResolvedSleepInterval(
            startTime = bedZdt.toInstant(),
            startOffset = bedZdt.offset,
            endTime = wakeZdt.toInstant(),
            endOffset = wakeZdt.offset
        )
    }

    private fun resolveDurationOnlyInterval(
        durationMin: Int?,
        zoneId: ZoneId,
        measurementInstant: Instant
    ): ResolvedSleepInterval? {
        val validDuration = durationMin?.takeIf { it > 0 } ?: return null
        val startInstant = measurementInstant.minus(validDuration.toLong(), ChronoUnit.MINUTES)
        return ResolvedSleepInterval(
            startTime = startInstant,
            startOffset = zoneId.rules.getOffset(startInstant),
            endTime = measurementInstant,
            endOffset = zoneId.rules.getOffset(measurementInstant)
        )
    }

    private fun createBiometricMetadata(
        clientRecordId: String,
        clientRecordVersion: Long,
        isActiveMeasurement: Boolean
    ): Metadata = if (isActiveMeasurement) {
        Metadata.activelyRecorded(
            device = Device(type = Device.TYPE_PHONE),
            clientRecordId = clientRecordId,
            clientRecordVersion = clientRecordVersion
        )
    } else {
        Metadata.autoRecorded(
            device = Device(type = Device.TYPE_WATCH),
            clientRecordId = clientRecordId,
            clientRecordVersion = clientRecordVersion
        )
    }

    private fun resolveZoneId(timezoneId: String): ZoneId =
        runCatching { ZoneId.of(timezoneId) }.getOrElse { ZoneId.systemDefault() }

    private fun resolveLocalDate(dateIso: String, fallbackInstant: Instant, zoneId: ZoneId): LocalDate =
        runCatching { LocalDate.parse(dateIso) }.getOrElse { fallbackInstant.atZone(zoneId).toLocalDate() }

    private fun sanitizeUserNotes(notes: String?): String? = notes?.trim()?.takeIf { trimmed ->
        trimmed.isNotEmpty() && !trimmed.startsWith(HEALTH_CONNECT_NOTE_PREFIX, ignoreCase = true)
    }
}
