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

package com.atrainingtracker.trainingtracker.ui.settings.tuning

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.atrainingtracker.trainingtracker.MyPreferenceManager
import com.atrainingtracker.trainingtracker.WorkoutCardSectionPreferences
import com.atrainingtracker.trainingtracker.WorkoutDetailPreferences
import com.atrainingtracker.trainingtracker.settings.PoolLengthUnit
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutSectionType
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.PoolLengthPreset
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.SensorSearchPreferences
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.resolvePoolLengthPreset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * State holder hoisted out of [AdvancedTuningScreen] (`REQ-SET-159.3`, `REQ-SET-157.1`–`.3`).
 *
 * Replaces 50+ individual `remember` variables with a single staged [TuningConfig] draft plus
 * companion workout/detail/sensor-search/Strava-radar drafts, Frame-0 hydration gating, atomic
 * persistence, and confirmed factory-reset logic.
 */
@Stable
class AdvancedTuningStateHolder {
    var draftConfig by mutableStateOf(TuningConfig())
        private set
    var persistedSwimActivated by mutableStateOf(false)
        private set
    var isSwimActivated by mutableStateOf(false)
    var selectedPoolLengthPreset by mutableStateOf(PoolLengthPreset.M_25)
        private set
    var sensorSearchPrefs by mutableStateOf(SensorSearchPreferences())
    var stagedStravaRadarSummary by mutableStateOf(false)
    var workoutCardPrefs by mutableStateOf(WorkoutCardSectionPreferences())
    var workoutDetailPrefs by mutableStateOf(WorkoutDetailPreferences())
    var workoutSectionsOrder by mutableStateOf(WorkoutSectionType.DEFAULT_ORDER)
    var workoutDetailTabs by mutableStateOf(WorkoutDetailTabConfig.DEFAULT_TABS)

    var isConfigHydrated by mutableStateOf(false)
        private set
    var isCardPrefsHydrated by mutableStateOf(false)
        private set
    var isDetailPrefsHydrated by mutableStateOf(false)
        private set
    var isSectionsOrderHydrated by mutableStateOf(false)
        private set
    var isDetailTabsHydrated by mutableStateOf(false)
        private set
    var isIoPrefsHydrated by mutableStateOf(false)
        private set
    var isSaving by mutableStateOf(false)
        private set

    val isAllHydrated: Boolean
        get() = isConfigHydrated &&
            isCardPrefsHydrated &&
            isDetailPrefsHydrated &&
            isSectionsOrderHydrated &&
            isDetailTabsHydrated &&
            isIoPrefsHydrated

    val canSave: Boolean
        get() = isAllHydrated && !isSaving

    fun updateConfig(transform: (TuningConfig) -> TuningConfig) {
        draftConfig = transform(draftConfig)
    }

    fun selectPoolLengthPreset(preset: PoolLengthPreset) {
        selectedPoolLengthPreset = preset
        when (preset) {
            PoolLengthPreset.M_25 -> updateConfig {
                it.copy(
                    defaultPoolLengthMeters = TuningPreferencesDefaults.POOL_LENGTH_25M,
                    defaultPoolLengthUnit = PoolLengthUnit.METERS
                )
            }
            PoolLengthPreset.M_50 -> updateConfig {
                it.copy(
                    defaultPoolLengthMeters = TuningPreferencesDefaults.POOL_LENGTH_50M,
                    defaultPoolLengthUnit = PoolLengthUnit.METERS
                )
            }
            PoolLengthPreset.YD_25 -> updateConfig {
                it.copy(
                    defaultPoolLengthMeters = TuningPreferencesDefaults.POOL_LENGTH_25YD_METERS,
                    defaultPoolLengthUnit = PoolLengthUnit.YARDS
                )
            }
            PoolLengthPreset.CUSTOM -> updateConfig {
                it.copy(defaultPoolLengthUnit = PoolLengthUnit.METERS)
            }
        }
    }

    fun updateCustomPoolLengthMeters(meters: Float) {
        updateConfig {
            it.copy(
                defaultPoolLengthMeters = meters,
                defaultPoolLengthUnit = PoolLengthUnit.METERS
            )
        }
    }

    fun hydrateConfig(config: TuningConfig) {
        if (!isConfigHydrated) {
            applyConfig(config)
            isConfigHydrated = true
        }
    }

    fun hydrateWorkoutCardPrefs(prefs: WorkoutCardSectionPreferences) {
        if (!isCardPrefsHydrated) {
            workoutCardPrefs = prefs
            isCardPrefsHydrated = true
        }
    }

    fun hydrateWorkoutDetailPrefs(prefs: WorkoutDetailPreferences) {
        if (!isDetailPrefsHydrated) {
            workoutDetailPrefs = prefs
            isDetailPrefsHydrated = true
        }
    }

    fun hydrateWorkoutSectionsOrder(order: List<WorkoutSectionType>) {
        if (!isSectionsOrderHydrated) {
            workoutSectionsOrder = order
            isSectionsOrderHydrated = true
        }
    }

    fun hydrateWorkoutDetailTabs(tabs: List<WorkoutDetailTabConfig>) {
        if (!isDetailTabsHydrated) {
            workoutDetailTabs = tabs
            isDetailTabsHydrated = true
        }
    }

    suspend fun hydrateIoPrefs(
        appContext: Context,
        ioDispatcher: CoroutineDispatcher,
        swimActivatedLoader: (Context) -> Boolean,
        sensorSearchLoader: (Context) -> SensorSearchPreferences,
        stravaRadarSummaryLoader: () -> Boolean
    ) {
        val (swimActive, loadedSearchPrefs, loadedStravaRadar) = withContext(ioDispatcher) {
            Triple(
                safeLoad(false) { swimActivatedLoader(appContext) },
                safeLoad(SensorSearchPreferences()) { sensorSearchLoader(appContext) },
                safeLoad(false) { stravaRadarSummaryLoader() }
            )
        }
        persistedSwimActivated = swimActive
        isSwimActivated = swimActive
        sensorSearchPrefs = loadedSearchPrefs
        stagedStravaRadarSummary = loadedStravaRadar
        isIoPrefsHydrated = true
    }

    @Suppress("LongParameterList")
    suspend fun save(
        appContext: Context,
        tuningDataStore: TuningPreferencesDataStore,
        preferenceManager: MyPreferenceManager,
        ioDispatcher: CoroutineDispatcher,
        swimActivator: (Context) -> Unit,
        sensorSearchSaver: (Context, SensorSearchPreferences) -> Unit,
        stravaRadarSummarySaver: (Boolean) -> Unit
    ): Boolean {
        if (!canSave) return false
        isSaving = true
        val configToSave = draftConfig
        val cardPrefsToSave = workoutCardPrefs
        val detailPrefsToSave = workoutDetailPrefs
        val orderToSave = workoutSectionsOrder
        val tabsToSave = workoutDetailTabs
        val searchPrefsToSave = sensorSearchPrefs
        val stravaSummaryToSave = stagedStravaRadarSummary
        val shouldActivateSwim = isSwimActivated && !persistedSwimActivated
        try {
            tuningDataStore.saveTuningConfig(configToSave)
            preferenceManager.setWorkoutCardPreferences(cardPrefsToSave)
            preferenceManager.setWorkoutDetailPreferences(detailPrefsToSave)
            preferenceManager.setWorkoutSectionsOrder(orderToSave)
            preferenceManager.setWorkoutDetailTabs(tabsToSave)
            withContext(ioDispatcher) {
                if (shouldActivateSwim) swimActivator(appContext)
                sensorSearchSaver(appContext, searchPrefsToSave)
                stravaRadarSummarySaver(stravaSummaryToSave)
            }
            if (shouldActivateSwim) {
                persistedSwimActivated = true
            }
            return true
        } finally {
            isSaving = false
        }
    }

    @Suppress("LongParameterList")
    suspend fun resetToDefaults(
        appContext: Context,
        tuningDataStore: TuningPreferencesDataStore,
        preferenceManager: MyPreferenceManager,
        ioDispatcher: CoroutineDispatcher,
        sensorSearchResetter: (Context) -> Unit,
        stravaRadarSummarySaver: (Boolean) -> Unit
    ): Boolean {
        if (isSaving) return false
        isSaving = true
        try {
            tuningDataStore.resetToDefaults()
            preferenceManager.setWorkoutCardPreferences(WorkoutCardSectionPreferences())
            workoutCardPrefs = WorkoutCardSectionPreferences()
            preferenceManager.setWorkoutDetailPreferences(WorkoutDetailPreferences())
            workoutDetailPrefs = WorkoutDetailPreferences()
            preferenceManager.setWorkoutSectionsOrder(WorkoutSectionType.DEFAULT_ORDER)
            workoutSectionsOrder = WorkoutSectionType.DEFAULT_ORDER
            preferenceManager.resetWorkoutDetailTabs()
            workoutDetailTabs = WorkoutDetailTabConfig.DEFAULT_TABS
            withContext(ioDispatcher) {
                sensorSearchResetter(appContext)
                stravaRadarSummarySaver(false)
            }
            sensorSearchPrefs = SensorSearchPreferences()
            stagedStravaRadarSummary = false
            isSwimActivated = persistedSwimActivated
            applyConfig(TuningConfig())
            isConfigHydrated = true
            isCardPrefsHydrated = true
            isDetailPrefsHydrated = true
            isSectionsOrderHydrated = true
            isDetailTabsHydrated = true
            isIoPrefsHydrated = true
            return true
        } finally {
            isSaving = false
        }
    }

    private fun applyConfig(config: TuningConfig) {
        draftConfig = config
        selectedPoolLengthPreset = resolvePoolLengthPreset(
            config.defaultPoolLengthMeters,
            config.defaultPoolLengthUnit
        )
    }

    private fun <T> safeLoad(default: T, loader: () -> T): T = try {
        loader()
    } catch (e: CancellationException) {
        throw e
    } catch (_: IOException) {
        default
    } catch (_: RuntimeException) {
        default
    }
}
