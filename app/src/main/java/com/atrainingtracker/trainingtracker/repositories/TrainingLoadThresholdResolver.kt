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

package com.atrainingtracker.trainingtracker.repositories

import android.content.Context
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.AthleteMetricEntry
import com.atrainingtracker.trainingtracker.database.AthleteMetricType
import com.atrainingtracker.trainingtracker.database.AthleteMetricsDatabaseManager
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import com.atrainingtracker.trainingtracker.physiology.ResolvedTrainingLoad
import com.atrainingtracker.trainingtracker.physiology.WorkoutThresholds
import com.atrainingtracker.trainingtracker.physiology.WorkoutTrainingLoadSample
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDataMapper
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation

/**
 * Fallback heart-rate thresholds read from [SettingsDataStore] when historical
 * [AthleteMetricsDatabaseManager] entries are absent (`REQ-WKO-047.2`, `ATT-10896`).
 */
data class HrThresholdFallbacks(
    val hrRestBpm: Double? = null,
    val hrMaxBpm: Double? = null,
    val hrMaxRunBpm: Double? = null,
    val hrMaxBikeBpm: Double? = null,
    val lthrRunBpm: Double? = null,
    val lthrBikeBpm: Double? = null
)

/**
 * Shared sport- and date-specific HR threshold hydration and Training Load resolver matching
 * *Fitness & Ermüdung* (PMC) across [BatchMetadataLoader] and [WorkoutDataMapper]
 * (`REQ-WKO-047.2`, `ATT-10896`).
 */
internal object TrainingLoadThresholdResolver {

    private const val TAG = "LoadThresholdResolver"
    private const val MILLIS_PER_SECOND = 1000L

    data class HrMetricEntries(
        val hrRest: List<AthleteMetricEntry> = emptyList(),
        val hrMaxRun: List<AthleteMetricEntry> = emptyList(),
        val hrMaxBike: List<AthleteMetricEntry> = emptyList(),
        val lthrRun: List<AthleteMetricEntry> = emptyList(),
        val lthrBike: List<AthleteMetricEntry> = emptyList()
    )

    fun loadHrMetricEntries(db: AthleteMetricsDatabaseManager?): HrMetricEntries {
        if (db == null) return HrMetricEntries()
        return HrMetricEntries(
            hrRest = safeQuery(AthleteMetricType.HR_REST_BPM) {
                db.getEntriesByType(AthleteMetricType.HR_REST_BPM)
            },
            hrMaxRun = safeQuery(AthleteMetricType.HR_MAX_RUN_BPM) {
                db.getEntriesByType(AthleteMetricType.HR_MAX_RUN_BPM)
            },
            hrMaxBike = safeQuery(AthleteMetricType.HR_MAX_BIKE_BPM) {
                db.getEntriesByType(AthleteMetricType.HR_MAX_BIKE_BPM)
            },
            lthrRun = safeQuery(AthleteMetricType.LTHR_RUN_BPM) {
                db.getEntriesByType(AthleteMetricType.LTHR_RUN_BPM)
            },
            lthrBike = safeQuery(AthleteMetricType.LTHR_BIKE_BPM) {
                db.getEntriesByType(AthleteMetricType.LTHR_BIKE_BPM)
            }
        )
    }

    @Suppress("TooGenericExceptionCaught")
    fun readSettingsFallbacks(context: Context): HrThresholdFallbacks = try {
        val store = SettingsDataStore.getInstance(context)
        HrThresholdFallbacks(
            hrRestBpm = store.getHrRestSync().toPositiveDouble(),
            hrMaxBpm = store.getHrMaxSync().toPositiveDouble(),
            hrMaxRunBpm = store.getHrMaxRunSync().toPositiveDouble(),
            hrMaxBikeBpm = store.getHrMaxBikeSync().toPositiveDouble(),
            lthrRunBpm = store.getLthrRunSync().toPositiveDouble(),
            lthrBikeBpm = store.getLthrBikeSync().toPositiveDouble()
        )
    } catch (e: Exception) {
        e.rethrowIfCancellation()
        runCatching { Log.w(TAG, "Failed to read HR threshold fallbacks from SettingsDataStore", e) }
        HrThresholdFallbacks()
    }

    fun resolveHrThresholdsAt(
        entries: HrMetricEntries,
        bSportType: BSportType,
        timestampMs: Long,
        fallbacks: HrThresholdFallbacks
    ): WorkoutThresholds {
        val hrRest = findEffectivePositive(entries.hrRest, timestampMs)
            ?: fallbacks.hrRestBpm.cleanPositive()
        val hrMax = resolveHrMaxAt(entries, bSportType, timestampMs, fallbacks)
        val lthr = resolveLthrAt(entries, bSportType, timestampMs, fallbacks)
        return WorkoutThresholds(hrRestBpm = hrRest, hrMaxBpm = hrMax, lthrBpm = lthr)
    }

    @Suppress("TooGenericExceptionCaught")
    fun resolveEffectiveFtpAndWeight(
        context: Context,
        startTimeS: Long,
        athleteMetric: WorkoutDataMapper.AthleteMetricsInfo?
    ): Pair<Double, Double> {
        val tsMs = startTimeS * MILLIS_PER_SECOND
        val ftp = athleteMetric?.effectiveFtpWatts ?: try {
            com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
                .resolveEffectiveFtpAt(context, tsMs)?.toDouble() ?: 0.0
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            runCatching { Log.w(TAG, "Failed to resolve effective FTP at $tsMs", e) }
            0.0
        }
        val weight = athleteMetric?.effectiveWeightKg ?: try {
            com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
                .resolveEffectiveWeightKgAt(context, tsMs).toDouble()
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            runCatching { Log.w(TAG, "Failed to resolve effective weight at $tsMs", e) }
            0.0
        }
        return ftp to weight
    }

    fun resolveForSnapshot(
        context: Context,
        snapshot: WorkoutDataMapper.RawCursorSnapshot,
        bSportType: BSportType,
        extrema: List<WorkoutSummariesDatabaseManager.ExtremaRecord>,
        athleteMetric: WorkoutDataMapper.AthleteMetricsInfo?,
        effectiveFtpWatts: Double
    ): ResolvedTrainingLoad? {
        val sample = buildSample(
            timestampMs = snapshot.startTimeS * MILLIS_PER_SECOND,
            activeTimeSec = snapshot.activeTimeSec,
            extrema = extrema,
            rpe = snapshot.rpe,
            bSportType = bSportType
        )
        return resolveForWorkout(context, sample, athleteMetric, effectiveFtpWatts)
    }

    /**
     * Recomputes [ResolvedTrainingLoad] after a workout metadata edit (`saveWorkoutWithRaceResult`)
     * whenever `rpe`, `bSportType`, or `sportId` changed (`REQ-WKO-047.2`, `ATT-10896`).
     */
    @Suppress("TooGenericExceptionCaught")
    fun resolveAfterEdit(
        context: Context,
        summariesManager: WorkoutSummariesDatabaseManager,
        oldWorkout: WorkoutData?,
        editedWorkout: WorkoutData
    ): ResolvedTrainingLoad? {
        val loadInputsUnchanged = oldWorkout != null &&
            oldWorkout.rpe == editedWorkout.rpe &&
            oldWorkout.bSportType == editedWorkout.bSportType &&
            oldWorkout.sportId == editedWorkout.sportId
        if (loadInputsUnchanged) return oldWorkout?.trainingLoad

        val startTimeS = oldWorkout?.startTimeS ?: editedWorkout.startTimeS
        val activeTimeSec = oldWorkout?.activeTimeSec ?: editedWorkout.activeTimeSec
        val timestampMs = startTimeS * MILLIS_PER_SECOND
        val extrema = try {
            summariesManager.getExtremaForWorkouts(listOf(editedWorkout.id)).orEmpty()
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            runCatching { Log.w(TAG, "Failed to load extrema for workout ${editedWorkout.id}", e) }
            emptyList()
        }
        val db = try {
            AthleteMetricsDatabaseManager.getInstance(context)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            runCatching { Log.w(TAG, "AthleteMetricsDatabaseManager unavailable during resolveAfterEdit", e) }
            null
        }
        val hrThresholds = resolveHrThresholdsAt(
            entries = loadHrMetricEntries(db),
            bSportType = editedWorkout.bSportType,
            timestampMs = timestampMs,
            fallbacks = readSettingsFallbacks(context)
        )
        val effectiveFtp = resolveEffectiveFtpAndWeight(context, startTimeS, athleteMetric = null).first
        val athleteMetric = WorkoutDataMapper.AthleteMetricsInfo(
            effectiveFtpWatts = effectiveFtp,
            effectiveWeightKg = 0.0,
            effectiveHrRestBpm = hrThresholds.hrRestBpm,
            effectiveHrMaxBpm = hrThresholds.hrMaxBpm,
            effectiveLthrBpm = hrThresholds.lthrBpm
        )
        val sample = buildSample(
            timestampMs = timestampMs,
            activeTimeSec = activeTimeSec,
            extrema = extrema,
            rpe = editedWorkout.rpe,
            bSportType = editedWorkout.bSportType
        )
        return resolveForWorkout(context, sample, athleteMetric, effectiveFtp)
    }

    private fun buildSample(
        timestampMs: Long,
        activeTimeSec: Long,
        extrema: List<WorkoutSummariesDatabaseManager.ExtremaRecord>,
        rpe: Int?,
        bSportType: BSportType
    ): WorkoutTrainingLoadSample {
        fun positiveExtrema(sensor: SensorType, type: ExtremaType): Double? =
            extrema.asSequence()
                .filter { it.sensorType == sensor && it.extremaType == type }
                .mapNotNull { it.value.cleanPositive() }
                .firstOrNull()

        return WorkoutTrainingLoadSample(
            timestampMs = timestampMs,
            activeTimeSeconds = activeTimeSec.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
            powerTss = positiveExtrema(SensorType.TSS, ExtremaType.END)
                ?: positiveExtrema(SensorType.TSS, ExtremaType.MAX)
                ?: positiveExtrema(SensorType.TSS, ExtremaType.AVG),
            normalizedPowerWatts = positiveExtrema(SensorType.NORMALIZED_POWER, ExtremaType.END)
                ?: positiveExtrema(SensorType.NORMALIZED_POWER, ExtremaType.AVG),
            avgPowerWatts = positiveExtrema(SensorType.POWER, ExtremaType.AVG),
            avgHrBpm = positiveExtrema(SensorType.HR, ExtremaType.AVG),
            rpe = rpe,
            bSportType = bSportType
        )
    }

    fun resolveForWorkout(
        context: Context,
        sample: WorkoutTrainingLoadSample,
        athleteMetric: WorkoutDataMapper.AthleteMetricsInfo?,
        effectiveFtpWatts: Double
    ): ResolvedTrainingLoad? {
        val fallback = if (athleteMetric == null) readSettingsFallbacks(context) else null
        val hrRest = athleteMetric?.effectiveHrRestBpm
            ?: fallback?.hrRestBpm.cleanPositive()
        val hrMax = athleteMetric?.effectiveHrMaxBpm
            ?: fallback?.let { resolveFallbackHrMax(sample.bSportType, it) }
        val lthr = athleteMetric?.effectiveLthrBpm
            ?: fallback?.let { resolveFallbackLthr(sample.bSportType, it) }
        val ftpForLoad = if (sample.bSportType == BSportType.RUN) {
            null
        } else {
            effectiveFtpWatts.takeIf { it.isFinite() && it > 0.0 }
        }
        return PowerPhysiologyCalculator.resolveWorkoutTrainingLoadDetails(
            sample = sample,
            ftpWatts = ftpForLoad,
            hrRestBpm = hrRest,
            hrMaxBpm = hrMax,
            lthrBpm = lthr
        )
    }

    private fun resolveHrMaxAt(
        entries: HrMetricEntries,
        bSportType: BSportType,
        timestampMs: Long,
        fallbacks: HrThresholdFallbacks
    ): Double? = when (bSportType) {
        BSportType.RUN -> findEffectivePositive(entries.hrMaxRun, timestampMs)
            ?: fallbacks.hrMaxRunBpm.cleanPositive()
            ?: fallbacks.hrMaxBpm.cleanPositive()
        BSportType.BIKE -> findEffectivePositive(entries.hrMaxBike, timestampMs)
            ?: fallbacks.hrMaxBikeBpm.cleanPositive()
            ?: fallbacks.hrMaxBpm.cleanPositive()
        else -> listOfNotNull(
            findEffectivePositive(entries.hrMaxRun, timestampMs),
            findEffectivePositive(entries.hrMaxBike, timestampMs)
        ).maxOrNull() ?: fallbacks.hrMaxBpm.cleanPositive()
    }

    private fun resolveLthrAt(
        entries: HrMetricEntries,
        bSportType: BSportType,
        timestampMs: Long,
        fallbacks: HrThresholdFallbacks
    ): Double? = when (bSportType) {
        BSportType.RUN -> findEffectivePositive(entries.lthrRun, timestampMs)
            ?: fallbacks.lthrRunBpm.cleanPositive()
        BSportType.BIKE -> findEffectivePositive(entries.lthrBike, timestampMs)
            ?: fallbacks.lthrBikeBpm.cleanPositive()
        else -> null
    }

    private fun resolveFallbackHrMax(
        bSportType: BSportType,
        fallbacks: HrThresholdFallbacks
    ): Double? = when (bSportType) {
        BSportType.RUN -> fallbacks.hrMaxRunBpm.cleanPositive() ?: fallbacks.hrMaxBpm.cleanPositive()
        BSportType.BIKE -> fallbacks.hrMaxBikeBpm.cleanPositive() ?: fallbacks.hrMaxBpm.cleanPositive()
        else -> fallbacks.hrMaxBpm.cleanPositive()
    }

    private fun resolveFallbackLthr(
        bSportType: BSportType,
        fallbacks: HrThresholdFallbacks
    ): Double? = when (bSportType) {
        BSportType.RUN -> fallbacks.lthrRunBpm.cleanPositive()
        BSportType.BIKE -> fallbacks.lthrBikeBpm.cleanPositive()
        else -> null
    }

    private fun findEffectivePositive(
        entriesDesc: List<AthleteMetricEntry>,
        timestampMs: Long
    ): Double? {
        if (entriesDesc.isEmpty() || timestampMs <= 0L) return null
        val entry = entriesDesc.firstOrNull { it.timestampMs <= timestampMs } ?: entriesDesc.firstOrNull()
        return entry?.value.cleanPositive()
    }

    @Suppress("TooGenericExceptionCaught")
    private fun safeQuery(
        metricType: AthleteMetricType,
        block: () -> List<AthleteMetricEntry>
    ): List<AthleteMetricEntry> = try {
        block()
    } catch (e: Exception) {
        e.rethrowIfCancellation()
        runCatching { Log.w(TAG, "Failed to query athlete metric $metricType", e) }
        emptyList()
    }

    private fun Int?.toPositiveDouble(): Double? = this?.takeIf { it > 0 }?.toDouble()
    private fun Double?.cleanPositive(): Double? = this?.takeIf { it.isFinite() && it > 0.0 }
}
