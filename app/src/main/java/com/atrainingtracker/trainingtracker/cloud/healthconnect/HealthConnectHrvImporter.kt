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

import android.content.Context
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.repositories.HrvReadinessRepository
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.reflect.KClass

/**
 * Attributed nocturnal sleep session extracted from Android Health Connect (`REQ-PER-031.2`).
 */
internal data class AttributedOvernightSleep(
    val dateIso: String,
    val durationMin: Int,
    val bedtimeMin: Int,
    val wakeMin: Int,
    val endTimeMs: Long,
    val endZoneOffsetId: String?,
    val sourcePackageName: String
)

private data class SignalFetchResult<T : Record>(
    val records: List<T>,
    val error: Exception? = null
)

private data class NightRecoveryPayload(
    val dateIso: String,
    val timestampMs: Long,
    val timezoneId: String,
    val restingHrBpm: Int?,
    val rmssdMs: Double?,
    val lnRmssd: Double?,
    val hrvScore100: Double?,
    val durationSec: Int?,
    val sleepDurationMin: Int?,
    val sleepBedtimeMin: Int?,
    val sleepWakeMin: Int?,
    val sourcePackages: List<String>
)

/**
 * Multi-signal ingestion service for nocturnal HRV, resting heart rate, and overnight sleep
 * records from Android Health Connect (`REQ-PER-031`, `REQ-SET-153.6`).
 *
 * Inspects granted recovery read permissions individually, paginates only granted record types
 * under bounded cycle-safe guards, excludes own-package exports across all three record types,
 * and upserts aggregated daily rows into [HrvReadinessRepository] under the isolated
 * [HrvPosture.OVERNIGHT_WEARABLE] cohort without requiring HRV records.
 */
object HealthConnectHrvImporter {

    private const val TAG = "HealthConnectHrvImport"
    private const val DEFAULT_BACKFILL_DAYS = 60
    private const val DEFAULT_RECENT_DAYS = 14
    private const val MAX_PAGINATION_PAGES = 100
    private const val NOCTURNAL_EVENING_START_HOUR = 18
    private const val NOCTURNAL_MORNING_END_HOUR = 12
    private const val MINUTES_PER_HOUR = 60
    private const val MIN_HRV_DURATION_SEC = 60
    private const val MS_PER_SECOND = 1_000L
    private const val HRV_SCORE_SCALE = 20.0
    private const val RMSSD_DIFF_EPSILON = 1e-6
    private const val HEALTH_CONNECT_PREFIX = "HealthConnect"

    private val backfillExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e(TAG, "Uncaught exception during Health Connect HRV backfill", throwable)
    }

    private val backfillScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + backfillExceptionHandler)

    @VisibleForTesting
    var backfillAsyncDelegate: ((Context, Int) -> Job?)? = null

    @VisibleForTesting
    fun resetForTesting() {
        backfillAsyncDelegate = null
    }

    /**
     * Launches a recent Health Connect recovery backfill on an application-lifetime background scope
     * (`Dispatchers.IO`) so UI dialog dismissal never cancels an in-flight backfill (`REQ-SET-156.3`).
     */
    @JvmStatic
    @JvmOverloads
    fun launchRecentHrvBackfill(context: Context, daysBack: Int = DEFAULT_BACKFILL_DAYS): Job? {
        val appContext = context.applicationContext ?: context
        backfillAsyncDelegate?.let { return it.invoke(appContext, daysBack) }
        return backfillScope.launch { importRecentHrv(appContext, daysBack = daysBack) }
    }

    /**
     * Determines waking date attribution for nocturnal HRV and Resting HR records (`REQ-PER-031.2`).
     *
     * - Records from 18:00 to 23:59 attribute to the following calendar day (waking date).
     * - Records from 00:00 to 11:59 attribute to the current calendar day (waking date).
     * - Daytime records (12:00 to 17:59) fall outside the nocturnal sleep window and return null.
     */
    @JvmStatic
    fun attributeDate(instant: Instant, zoneOffset: ZoneOffset?): LocalDate? {
        val offset = zoneOffset ?: ZoneId.systemDefault().rules.getOffset(instant)
        val localDateTime = instant.atOffset(offset).toLocalDateTime()
        val hour = localDateTime.hour
        return when {
            hour >= NOCTURNAL_EVENING_START_HOUR -> localDateTime.toLocalDate().plusDays(1L)
            hour < NOCTURNAL_MORNING_END_HOUR -> localDateTime.toLocalDate()
            else -> null
        }
    }

    /**
     * Attributes an overnight [SleepSessionRecord] to its waking `dateIso` while computing
     * DST-safe elapsed duration (`Instant` delta) and local bedtime/wake minutes since midnight
     * (`0..1439`), rejecting non-positive durations and daytime afternoon naps (`REQ-PER-031.2`).
     */
    @JvmStatic
    @JvmOverloads
    internal fun attributeSleepSession(
        record: SleepSessionRecord,
        defaultZone: ZoneId = ZoneId.systemDefault()
    ): AttributedOvernightSleep? {
        val durationMin = ChronoUnit.MINUTES.between(record.startTime, record.endTime).toInt()
        if (durationMin <= 0) return null

        val startOffset = record.startZoneOffset ?: defaultZone.rules.getOffset(record.startTime)
        val endOffset = record.endZoneOffset ?: defaultZone.rules.getOffset(record.endTime)
        val startLocal = record.startTime.atOffset(startOffset).toLocalDateTime()
        val endLocal = record.endTime.atOffset(endOffset).toLocalDateTime()

        val wakingDate = when {
            endLocal.hour < NOCTURNAL_MORNING_END_HOUR -> endLocal.toLocalDate()
            endLocal.hour >= NOCTURNAL_EVENING_START_HOUR -> endLocal.toLocalDate().plusDays(1L)
            startLocal.toLocalDate().isBefore(endLocal.toLocalDate()) ||
                startLocal.hour < NOCTURNAL_MORNING_END_HOUR -> endLocal.toLocalDate()
            else -> null
        }

        return wakingDate?.let { date ->
            AttributedOvernightSleep(
                dateIso = date.format(DateTimeFormatter.ISO_LOCAL_DATE),
                durationMin = durationMin,
                bedtimeMin = startLocal.hour * MINUTES_PER_HOUR + startLocal.minute,
                wakeMin = endLocal.hour * MINUTES_PER_HOUR + endLocal.minute,
                endTimeMs = record.endTime.toEpochMilli(),
                endZoneOffsetId = record.endZoneOffset?.id,
                sourcePackageName = record.metadata.dataOrigin.packageName
            )
        }
    }

    /**
     * Computes log-normal mean of logs and geometric mean rMSSD for multi-epoch readings (`REQ-PER-031.2`):
     * `ln_rmssd = (1/M) * sum(ln(rmssd_i))`, `rmssd_ms = exp(ln_rmssd)`.
     */
    @JvmStatic
    fun computeLogNormalRmssd(rmssdValues: List<Double>): Pair<Double, Double>? {
        val validValues = rmssdValues.filter { it.isFinite() && it > 0.0 }
        if (validValues.isEmpty()) return null
        val lnSum = validValues.sumOf { ln(it) }
        val lnRmssd = lnSum / validValues.size
        val rmssdMs = exp(lnRmssd)
        return Pair(lnRmssd, rmssdMs)
    }

    /**
     * Imports recent overnight recovery records (HRV, Resting HR, and Sleep) from Health Connect (`REQ-PER-031`).
     */
    suspend fun importRecentHrv(
        context: Context,
        daysBack: Int = DEFAULT_RECENT_DAYS,
        repository: HrvReadinessRepository = HrvReadinessRepository.getInstance(context),
        clientOverride: HealthConnectClient? = null
    ): Result<Int> {
        val endTime = Instant.now()
        val startTime = endTime.minus(daysBack.toLong(), ChronoUnit.DAYS)
        return importHrvRange(context, startTime, endTime, repository, clientOverride)
    }

    /**
     * Synchronously imports granted recovery records within `[startTime, endTime]` on [Dispatchers.IO].
     */
    @Suppress("TooGenericExceptionCaught")
    suspend fun importHrvRange(
        context: Context,
        startTime: Instant,
        endTime: Instant,
        repository: HrvReadinessRepository = HrvReadinessRepository.getInstance(context),
        clientOverride: HealthConnectClient? = null
    ): Result<Int> = withContext(Dispatchers.IO) {
        if (!TrainingApplication.isHealthConnectHrvImportEnabled()) {
            Log.d(TAG, "Health Connect recovery import is disabled in user preferences")
            return@withContext Result.success(0)
        }
        if (!HealthConnectManager.isAvailable(context)) {
            Log.d(TAG, "Health Connect SDK is not available on this device")
            return@withContext Result.success(0)
        }

        try {
            val client = clientOverride ?: HealthConnectManager.getClient(context)
            val granted = client.permissionController.getGrantedPermissions()
            val hasHrvPerm = HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class) in granted
            val hasRhrPerm = HealthPermission.getReadPermission(RestingHeartRateRecord::class) in granted
            val hasSleepPerm = HealthPermission.getReadPermission(SleepSessionRecord::class) in granted

            if (!hasHrvPerm && !hasRhrPerm && !hasSleepPerm) {
                Log.w(TAG, "No Health Connect recovery read permissions granted")
                return@withContext Result.success(0)
            }

            val ownPackageName = context.packageName.orEmpty()
            val hrvFetch = readIfGranted(
                hasHrvPerm, client, HeartRateVariabilityRmssdRecord::class, startTime, endTime, ownPackageName
            )
            val rhrFetch = readIfGranted(
                hasRhrPerm, client, RestingHeartRateRecord::class, startTime, endTime, ownPackageName
            )
            val sleepFetch = readIfGranted(
                hasSleepPerm, client, SleepSessionRecord::class, startTime, endTime, ownPackageName
            )

            val grantedCount = listOf(hasHrvPerm, hasRhrPerm, hasSleepPerm).count { it }
            val errors = listOfNotNull(hrvFetch.error, rhrFetch.error, sleepFetch.error)
            if (errors.size == grantedCount && errors.isNotEmpty()) return@withContext Result.failure(errors.first())

            val payloads = buildNightPayloads(hrvFetch.records, rhrFetch.records, sleepFetch.records)
            if (payloads.isEmpty()) return@withContext Result.success(0)

            val writtenCount = payloads.count { upsertOvernightPayload(repository, it) }
            Log.i(TAG, "Successfully ingested $writtenCount overnight recovery entries from Health Connect")
            Result.success(writtenCount)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.e(TAG, "Error importing Health Connect recovery records: ${e.message}", e)
            Result.failure(e)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun <T : Record> readIfGranted(
        isGranted: Boolean,
        client: HealthConnectClient,
        recordType: KClass<T>,
        startTime: Instant,
        endTime: Instant,
        ownPackageName: String
    ): SignalFetchResult<T> {
        if (!isGranted) return SignalFetchResult(emptyList())
        return try {
            val records = readAllExternalRecords(client, recordType, startTime, endTime, ownPackageName)
            SignalFetchResult(records)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "Could not read ${recordType.simpleName} from Health Connect: ${e.message}")
            SignalFetchResult(emptyList(), error = e)
        }
    }

    private suspend fun <T : Record> readAllExternalRecords(
        client: HealthConnectClient,
        recordType: KClass<T>,
        startTime: Instant,
        endTime: Instant,
        ownPackageName: String
    ): List<T> {
        val records = mutableListOf<T>()
        val visitedTokens = HashSet<String>()
        var pageToken: String? = null
        var pagesRead = 0

        while (pagesRead < MAX_PAGINATION_PAGES) {
            val filter = TimeRangeFilter.between(startTime, endTime)
            val request = ReadRecordsRequest(recordType, filter, pageToken = pageToken)
            val response = client.readRecords(request)
            records.addAll(filterExternalRecords(response.records, ownPackageName))
            pagesRead++
            val nextToken = response.pageToken
            if (nextToken.isNullOrBlank() || !visitedTokens.add(nextToken)) break
            pageToken = nextToken
        }
        return records
    }

    private fun attributeDateIso(instant: Instant, zoneOffset: ZoneOffset?): String? =
        attributeDate(instant, zoneOffset)?.format(DateTimeFormatter.ISO_LOCAL_DATE)

    private fun buildNightPayloads(
        hrvRecords: List<HeartRateVariabilityRmssdRecord>,
        rhrRecords: List<RestingHeartRateRecord>,
        sleepRecords: List<SleepSessionRecord>
    ): List<NightRecoveryPayload> {
        val hrvByDate = hrvRecords
            .mapNotNull { r -> attributeDateIso(r.time, r.zoneOffset)?.let { it to r } }
            .groupBy({ it.first }, { it.second })
        val rhrByDate = rhrRecords
            .filter { it.beatsPerMinute > 0L }
            .mapNotNull { r -> attributeDateIso(r.time, r.zoneOffset)?.let { it to r } }
            .groupBy({ it.first }, { it.second })
        val sleepByDate = mutableMapOf<String, AttributedOvernightSleep>()
        for (sleep in sleepRecords) {
            val attributed = attributeSleepSession(sleep) ?: continue
            val existing = sleepByDate[attributed.dateIso]
            if (existing == null || isLongerOrNewerSleep(attributed, existing)) {
                sleepByDate[attributed.dateIso] = attributed
            }
        }
        val allDates = (hrvByDate.keys + rhrByDate.keys + sleepByDate.keys).toSortedSet()
        return allDates.mapNotNull { dateIso ->
            assembleNightPayload(
                dateIso,
                hrvByDate[dateIso].orEmpty(),
                rhrByDate[dateIso].orEmpty(),
                sleepByDate[dateIso]
            )
        }
    }

    private fun isLongerOrNewerSleep(
        candidate: AttributedOvernightSleep,
        current: AttributedOvernightSleep
    ): Boolean = candidate.durationMin > current.durationMin ||
        (candidate.durationMin == current.durationMin && candidate.endTimeMs > current.endTimeMs)

    private fun assembleNightPayload(
        dateIso: String,
        dayHrv: List<HeartRateVariabilityRmssdRecord>,
        dayRhr: List<RestingHeartRateRecord>,
        daySleep: AttributedOvernightSleep?
    ): NightRecoveryPayload? {
        val agg = computeLogNormalRmssd(dayHrv.map { it.heartRateVariabilityMillis })
        val restingHrBpm = dayRhr.takeIf { it.isNotEmpty() }
            ?.let { (it.sumOf { r -> r.beatsPerMinute.toDouble() } / it.size).roundToInt().takeIf { bpm -> bpm > 0 } }
        if (agg == null && restingHrBpm == null && daySleep == null) return null

        val hrvMinTs = dayHrv.minOfOrNull { it.time.toEpochMilli() }
        val hrvMaxTs = dayHrv.maxOfOrNull { it.time.toEpochMilli() }
        val rhrMaxTs = dayRhr.maxOfOrNull { it.time.toEpochMilli() }
        val timestampMs = listOfNotNull(hrvMaxTs, rhrMaxTs, daySleep?.endTimeMs).max()
        val durationSec = if (agg != null && hrvMinTs != null && hrvMaxTs != null) {
            ((hrvMaxTs - hrvMinTs) / MS_PER_SECOND).toInt().coerceAtLeast(MIN_HRV_DURATION_SEC)
        } else null
        val timezoneId = dayHrv.lastOrNull()?.zoneOffset?.id
            ?: daySleep?.endZoneOffsetId
            ?: dayRhr.lastOrNull()?.zoneOffset?.id
            ?: ZoneId.systemDefault().id
        val packages = (
            dayHrv.map { it.metadata.dataOrigin.packageName } +
                dayRhr.map { it.metadata.dataOrigin.packageName } +
                listOfNotNull(daySleep?.sourcePackageName)
            ).filter { it.isNotBlank() }.distinct().sorted()

        return NightRecoveryPayload(
            dateIso = dateIso,
            timestampMs = timestampMs,
            timezoneId = timezoneId,
            restingHrBpm = restingHrBpm,
            rmssdMs = agg?.second,
            lnRmssd = agg?.first,
            hrvScore100 = agg?.first?.let { HRV_SCORE_SCALE * it },
            durationSec = durationSec,
            sleepDurationMin = daySleep?.durationMin,
            sleepBedtimeMin = daySleep?.bedtimeMin,
            sleepWakeMin = daySleep?.wakeMin,
            sourcePackages = packages
        )
    }

    private suspend fun upsertOvernightPayload(
        repository: HrvReadinessRepository,
        payload: NightRecoveryPayload
    ): Boolean {
        val existingEntries = repository.getEntriesForDate(payload.dateIso, HrvPosture.OVERNIGHT_WEARABLE)
        return when {
            existingEntries.isEmpty() -> {
                repository.insertEntry(newOvernightEntry(payload))
                true
            }
            existingEntries.any { !isHealthConnectProvenance(it.notes) } -> false
            else -> {
                val merged = mergeHealthConnectEntry(existingEntries.first(), payload)
                if (merged != null) {
                    repository.updateEntry(merged)
                    true
                } else {
                    false
                }
            }
        }
    }

    private fun newOvernightEntry(payload: NightRecoveryPayload): HrvReadinessEntry = HrvReadinessEntry(
        timestampMs = payload.timestampMs,
        dateIso = payload.dateIso,
        timezoneId = payload.timezoneId,
        restingHrBpm = payload.restingHrBpm,
        rmssdMs = payload.rmssdMs,
        lnRmssd = payload.lnRmssd,
        hrvScore100 = payload.hrvScore100,
        sdnnMs = null,
        artifactRatePct = null,
        durationSec = payload.durationSec,
        posture = HrvPosture.OVERNIGHT_WEARABLE,
        isPrimaryForDay = true,
        notes = formatProvenanceNotes(payload.sourcePackages),
        sleepDurationMin = payload.sleepDurationMin,
        sleepBedtimeMin = payload.sleepBedtimeMin,
        sleepWakeMin = payload.sleepWakeMin
    )

    private fun hasNewerOrAddedHrv(existing: HrvReadinessEntry, payload: NightRecoveryPayload): Boolean =
        payload.rmssdMs?.let { incoming ->
            val current = existing.rmssdMs
            current == null ||
                payload.timestampMs > existing.timestampMs ||
                abs(current - incoming) > RMSSD_DIFF_EPSILON
        } == true

    private fun hasChangedSleep(existing: HrvReadinessEntry, payload: NightRecoveryPayload): Boolean =
        payload.sleepDurationMin != null && (
            existing.sleepDurationMin != payload.sleepDurationMin ||
                existing.sleepBedtimeMin != payload.sleepBedtimeMin ||
                existing.sleepWakeMin != payload.sleepWakeMin
            )

    private fun mergeHealthConnectEntry(
        existing: HrvReadinessEntry,
        payload: NightRecoveryPayload
    ): HrvReadinessEntry? {
        val existingPackages = extractHealthConnectPackages(existing.notes)
        val mergedPackages = (existingPackages + payload.sourcePackages).distinct().sorted()
        val packagesChanged = mergedPackages != existingPackages
        val hrvChanged = hasNewerOrAddedHrv(existing, payload)
        val existingValidRhr = existing.restingHrBpm?.takeIf { it > 0 }
        val rhrChanged = payload.restingHrBpm != null && existingValidRhr != payload.restingHrBpm
        val sleepChanged = hasChangedSleep(existing, payload)

        if (!listOf(hrvChanged, rhrChanged, sleepChanged, packagesChanged).any { it }) return null

        val effectiveNotes = if (packagesChanged) formatProvenanceNotes(mergedPackages) else existing.notes
        return existing.copy(
            timestampMs = maxOf(existing.timestampMs, payload.timestampMs),
            timezoneId = payload.timezoneId,
            restingHrBpm = payload.restingHrBpm ?: existingValidRhr,
            rmssdMs = if (hrvChanged) payload.rmssdMs else existing.rmssdMs,
            lnRmssd = if (hrvChanged) payload.lnRmssd else existing.lnRmssd,
            hrvScore100 = if (hrvChanged) payload.hrvScore100 else existing.hrvScore100,
            durationSec = if (hrvChanged) payload.durationSec else existing.durationSec,
            sleepDurationMin = payload.sleepDurationMin ?: existing.sleepDurationMin,
            sleepBedtimeMin = payload.sleepBedtimeMin ?: existing.sleepBedtimeMin,
            sleepWakeMin = payload.sleepWakeMin ?: existing.sleepWakeMin,
            notes = effectiveNotes
        )
    }

    private fun isHealthConnectProvenance(notes: String?): Boolean =
        notes?.trim()?.startsWith(HEALTH_CONNECT_PREFIX, ignoreCase = true) == true

    private fun extractHealthConnectPackages(notes: String?): List<String> =
        notes?.takeIf { isHealthConnectProvenance(it) }
            ?.trim()?.substringAfter(':', "")?.substringBefore(':')
            ?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct()?.sorted()
            .orEmpty()

    private fun formatProvenanceNotes(packages: List<String>): String =
        if (packages.isEmpty()) HEALTH_CONNECT_PREFIX else "$HEALTH_CONNECT_PREFIX:${packages.joinToString(",")}"

    private fun <T : Record> filterExternalRecords(records: List<T>, ownPackageName: String): List<T> =
        if (ownPackageName.isBlank()) records
        else records.filterNot { it.metadata.dataOrigin.packageName.equals(ownPackageName, ignoreCase = true) }
}
