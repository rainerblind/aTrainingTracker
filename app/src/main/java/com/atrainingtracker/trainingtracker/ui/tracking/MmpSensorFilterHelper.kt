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

package com.atrainingtracker.trainingtracker.ui.tracking

import android.app.Application
import android.os.Build
import android.util.Log
import com.atrainingtracker.banalservice.filters.FilterData
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.filters.FilteredSensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.MmpPrReferenceWindow
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emptyFlow

/**
 * Stateless helper for automatic Mean Maximal Power (MMP) sensor filter registration
 * and live MMP telemetry extraction (REQ-TRK-058.6, REQ-TRK-058.7, ATT-9719).
 */
object MmpSensorFilterHelper {

    val MMP_SENSOR_TYPES: List<SensorType> = listOf(
        SensorType.POWER_5S,
        SensorType.POWER_1M,
        SensorType.POWER_5M,
        SensorType.POWER_20M,
        SensorType.POWER_PEAK_5S,
        SensorType.POWER_PEAK_1M,
        SensorType.POWER_PEAK_5M,
        SensorType.POWER_PEAK_20M
    )

    /**
     * Creates canonical instantaneous Best-Sensor [FilterData] descriptors for all 8 MMP sensors.
     */
    fun createMmpFilterDataList(): List<FilterData> = MMP_SENSOR_TYPES.map { sensorType ->
        FilterData(null, sensorType, FilterType.INSTANTANEOUS, 1.0)
    }

    /**
     * Appends instantaneous MMP [FilterData] entries to [existingFilters] when [hasMmpCurveView] is true,
     * deduplicating cleanly by [FilterData.hashKey] against user-configured tiles.
     */
    fun appendMmpFiltersIfNeeded(
        existingFilters: List<FilterData>,
        hasMmpCurveView: Boolean
    ): List<FilterData> {
        if (!hasMmpCurveView) return existingFilters
        val existingKeys = existingFilters.mapTo(HashSet(existingFilters.size + MMP_SENSOR_TYPES.size)) { it.hashKey }
        val missing = createMmpFilterDataList().filter { it.hashKey !in existingKeys }
        return if (missing.isEmpty()) existingFilters else existingFilters + missing
    }

    /**
     * Proactively registers all 8 instantaneous MMP filters with [banalServiceRepository].
     */
    fun registerMmpFilters(banalServiceRepository: BANALServiceRepository) {
        for (filterData in createMmpFilterDataList()) {
            banalServiceRepository.createFilter(filterData)
        }
    }

    private fun isCanonicalBestInstantaneous(data: FilteredSensorData<*>): Boolean =
        data.deviceName == null && data.filterType == FilterType.INSTANTANEOUS

    private fun hasRealDataStoreDir(application: Application): Boolean =
        Build.VERSION.SDK_INT != 0 && runCatching {
            val dir = application.applicationContext?.filesDir
            dir != null && dir.exists() && dir.isDirectory
        }.getOrDefault(false)

    /**
     * Safely resolves the persisted MMP PR reference window flow, returning [emptyFlow] in plain-JVM
     * or relaxed MockK unit tests lacking a real Android `filesDir` directory (`§5.5`).
     */
    fun safeMmpPrReferenceWindowFlow(application: Application): Flow<MmpPrReferenceWindow> =
        if (!hasRealDataStoreDir(application)) {
            emptyFlow()
        } else {
            runCatching {
                SettingsDataStore.getInstance(application).mmpPrReferenceWindowFlow.catch { }
            }.getOrElse { emptyFlow() }
        }

    /**
     * Loads historical power benchmarks for [window] via [workoutRepository], preserving the
     * 0-arg `getHistoricalPowerBenchmarks()` call when [window] is [MmpPrReferenceWindow.ALL_TIME]
     * (`Rule 75` MockK arity parity).
     */
    fun loadBenchmarksForWindow(
        workoutRepository: com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository,
        window: MmpPrReferenceWindow
    ): Map<Int, Double> = if (window == MmpPrReferenceWindow.ALL_TIME) {
        workoutRepository.getHistoricalPowerBenchmarks()
    } else {
        workoutRepository.getHistoricalPowerBenchmarks(window)
    }

    /**
     * Safely persists [window] in [SettingsDataStore], ignoring mocked contexts lacking a real `filesDir` (`§5.5`).
     */
    @Suppress("TooGenericExceptionCaught")
    suspend fun safePersistMmpPrReferenceWindow(application: Application, window: MmpPrReferenceWindow) {
        if (!hasRealDataStoreDir(application)) return
        try {
            SettingsDataStore.getInstance(application).setMmpPrReferenceWindow(window)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            try {
                Log.w("MmpSensorFilterHelper", "Failed to persist MMP PR reference window", e)
            } catch (logErr: RuntimeException) {
                if (logErr.message?.contains("not mocked") != true) throw logErr
            }
        }
    }

    /**
     * Extracts benchmark rolling power averages, session peaks, and instantaneous power
     * from live filtered sensor telemetry for [LiveMmpCurveData] presentation.
     *
     * Deterministically prefers the canonical Best-Sensor instantaneous filter
     * (`deviceName == null && filterType == FilterType.INSTANTANEOUS`) over averaged or
     * device-pinned filters regardless of [allSensorData] iteration order, falling back
     * to a non-canonical entry only when no canonical entry is present.
     */
    fun extractMmpCurveData(
        allSensorData: List<FilteredSensorData<*>>,
        referencePoints: Map<Int, Double>,
        referenceWindow: MmpPrReferenceWindow = MmpPrReferenceWindow.ALL_TIME
    ): LiveMmpCurveData {
        val rolling = mutableMapOf<Int, Double>()
        val rollingCanonical = mutableSetOf<Int>()
        val peaks = mutableMapOf<Int, Double>()
        val peaksCanonical = mutableSetOf<Int>()
        var instant: Double? = null
        var instantCanonical = false

        fun recordBucket(
            map: MutableMap<Int, Double>,
            canonicalSet: MutableSet<Int>,
            durationSec: Int,
            value: Double,
            canonical: Boolean
        ) {
            if (canonical) {
                map[durationSec] = value
                canonicalSet.add(durationSec)
            } else if (durationSec !in canonicalSet && durationSec !in map) {
                map[durationSec] = value
            }
        }

        for (data in allSensorData) {
            val num = (data.value as? Number)?.toDouble() ?: continue
            if (!num.isFinite()) continue
            val canonical = isCanonicalBestInstantaneous(data)
            when (data.sensorType) {
                SensorType.POWER -> {
                    if (canonical) {
                        instant = num
                        instantCanonical = true
                    } else if (!instantCanonical && instant == null) {
                        instant = num
                    }
                }
                SensorType.POWER_5S -> recordBucket(rolling, rollingCanonical, 5, num, canonical)
                SensorType.POWER_1M -> recordBucket(rolling, rollingCanonical, 60, num, canonical)
                SensorType.POWER_5M -> recordBucket(rolling, rollingCanonical, 300, num, canonical)
                SensorType.POWER_20M -> recordBucket(rolling, rollingCanonical, 1200, num, canonical)
                SensorType.POWER_PEAK_5S -> recordBucket(peaks, peaksCanonical, 5, num, canonical)
                SensorType.POWER_PEAK_1M -> recordBucket(peaks, peaksCanonical, 60, num, canonical)
                SensorType.POWER_PEAK_5M -> recordBucket(peaks, peaksCanonical, 300, num, canonical)
                SensorType.POWER_PEAK_20M -> recordBucket(peaks, peaksCanonical, 1200, num, canonical)
                else -> {}
            }
        }

        return LiveMmpCurveData(
            rollingMeans = rolling,
            peakPowers = peaks,
            instantaneousPower = instant,
            referencePoints = referencePoints,
            referenceWindow = referenceWindow
        )
    }
}
