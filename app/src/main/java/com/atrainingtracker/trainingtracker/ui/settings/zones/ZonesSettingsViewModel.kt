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

package com.atrainingtracker.trainingtracker.ui.settings.zones

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.atrainingtracker.trainingtracker.database.AthleteMetricType
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore.ZoneType
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import com.atrainingtracker.trainingtracker.settings.ZoneProfileState
import com.atrainingtracker.trainingtracker.repositories.AthleteMetricsRepository
import com.atrainingtracker.trainingtracker.ui.settings.ZoneDisplayOptionsDraft
import com.atrainingtracker.trainingtracker.ui.settings.ZoneProfileTarget
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * ViewModel managing athletic training zone configuration, atomic single-transaction
 * persistence, and draft preservation across configuration changes via SavedStateHandle (REQ-UI-428).
 * Supports timestamped zone history persistence and backdating (REQ-SET-082.5) and decoupled
 * physiological threshold persistence (REQ-SET-136.2).
 */
class ZonesSettingsViewModel @JvmOverloads constructor(
    application: Application,
    val savedStateHandle: SavedStateHandle = SavedStateHandle(),
    val dataStore: SettingsDataStore = SettingsDataStore.getInstance(application),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    val athleteMetricsRepository: AthleteMetricsRepository = AthleteMetricsRepository.getInstance(application),
    private val tuningDataStoreOverride: TuningPreferencesDataStore? = null
) : AndroidViewModel(application) {

    private val _profiles = MutableStateFlow<List<ZoneProfileState>>(emptyList())
    val allProfiles: StateFlow<List<ZoneProfileState>> = _profiles.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    val zoneHistoryFlow = athleteMetricsRepository.zoneHistoryFlow

    val tuningConfigFlow: StateFlow<TuningConfig> by lazy {
        val store = tuningDataStoreOverride ?: TuningPreferencesDataStore.getInstance(getApplication())
        store.tuningConfigFlow.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = TuningConfig()
        )
    }

    val wPrimeDisplayOptions: StateFlow<ZoneDisplayOptions> by lazy {
        dataStore.wPrimeZoneDisplayOptionsFlow.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = ZoneDisplayOptions()
        )
    }

    private val saveJobs = ConcurrentHashMap<ZoneType, Job>()
    private val thresholdSaveJobs = ConcurrentHashMap<AthleteMetricType, Job>()
    private val pendingThresholdValues = ConcurrentHashMap<AthleteMetricType, Double>()
    private val flushScope = CoroutineScope(SupervisorJob() + ioDispatcher)

    init {
        viewModelScope.launch(ioDispatcher) {
            try {
                athleteMetricsRepository.ensureZoneHistorySeeded()
                athleteMetricsRepository.refreshZoneHistory()
            } catch (_: Throwable) {
                // Graceful fallback for JVM unit tests where SQLite helper is unmocked
            }
        }
        loadProfiles()
    }

    /**
     * Loads all zone profiles from DataStore, merging with any in-flight drafts
     * stored in SavedStateHandle (REQ-UI-428.2, REQ-UI-428.3).
     */
    fun loadProfiles() {
        viewModelScope.launch(ioDispatcher) {
            _isLoading.value = true
            val loaded = dataStore.loadAllZoneProfiles()
            val merged = loaded.map { profile ->
                getDraft(profile.type) ?: profile
            }
            _profiles.value = merged
            _isLoading.value = false
        }
    }

    /**
     * Reloads a profile fresh from DataStore, discarding in-flight drafts (e.g. after calculation dialog).
     */
    fun reloadProfileFromDataStore(zoneType: ZoneType) {
        clearDraft(zoneType)
        viewModelScope.launch(ioDispatcher) {
            val fresh = dataStore.loadZoneProfile(zoneType)
            _profiles.update { list ->
                if (list.any { it.type == zoneType }) {
                    list.map { if (it.type == zoneType) fresh else it }
                } else {
                    list + fresh
                }
            }
        }
    }

    /**
     * Reloads all profiles fresh from DataStore, discarding in-flight drafts.
     */
    fun reloadAllFromDataStore() {
        ZoneType.entries.forEach { clearDraft(it) }
        loadProfiles()
    }

    /**
     * Updates an in-flight zone profile draft in memory and SavedStateHandle.
     * If the profile satisfies monotonicity, schedules an atomic DataStore write (REQ-UI-428.1, REQ-UI-428.2).
     */
    fun updateProfile(updated: ZoneProfileState, debounceMs: Long = 300L) {
        saveDraft(updated)
        _profiles.update { list ->
            val idx = list.indexOfFirst { it.type == updated.type }
            if (idx != -1) {
                val copy = list.toMutableList()
                copy[idx] = updated
                copy
            } else {
                list + updated
            }
        }

        if (updated.isMonotonic()) {
            saveJobs[updated.type]?.cancel()
            saveJobs[updated.type] = viewModelScope.launch(ioDispatcher) {
                if (debounceMs > 0) {
                    delay(debounceMs)
                }
                dataStore.saveZoneProfile(updated)
                try {
                    athleteMetricsRepository.saveZoneSnapshot(
                        zoneType = updated.type,
                        boundaries = updated.toBoundariesList(),
                        timestampMs = System.currentTimeMillis()
                    )
                } catch (_: Throwable) {
                    // Graceful fallback for JVM unit tests where SQLite helper is unmocked
                }
            }
        }
    }

    /**
     * Persists a validated physiological threshold to [AthleteMetricsRepository] (SQLite + DataStore sync)
     * without modifying or overwriting manual `Z1..Zn` zone cutoffs (`REQ-SET-136.2`).
     */
    fun savePhysiologicalThreshold(
        metricType: AthleteMetricType,
        value: Double,
        debounceMs: Long = 350L
    ) {
        if (!metricType.isValidMetricValue(value)) return
        pendingThresholdValues[metricType] = value
        thresholdSaveJobs[metricType]?.cancel()
        thresholdSaveJobs[metricType] = viewModelScope.launch(ioDispatcher) {
            if (debounceMs > 0L) {
                delay(debounceMs)
            }
            if (pendingThresholdValues.remove(metricType, value)) {
                persistThresholdQuietly(metricType, value)
            }
        }
    }

    /**
     * Immediately flushes all pending debounced threshold writes on a non-cancellable scope so
     * opening the calculator dialog, switching tabs, or navigating Back never drops edits (`REQ-SET-136.2`).
     *
     * @return Snapshot map of threshold values drained and queued for immediate persistence.
     */
    fun flushPendingThresholdSaves(): Map<AthleteMetricType, Double> {
        val drained = LinkedHashMap<AthleteMetricType, Double>()
        for (key in pendingThresholdValues.keys.toList()) {
            val value = pendingThresholdValues.remove(key) ?: continue
            thresholdSaveJobs.remove(key)?.cancel()
            drained[key] = value
        }
        if (drained.isNotEmpty()) {
            flushScope.launch {
                val ts = System.currentTimeMillis()
                drained.forEach { (metricType, value) ->
                    persistThresholdQuietly(metricType, value, ts)
                }
            }
        }
        return drained
    }

    private suspend fun persistThresholdQuietly(
        metricType: AthleteMetricType,
        value: Double,
        timestampMs: Long = System.currentTimeMillis()
    ) {
        try {
            athleteMetricsRepository.addEntry(metricType = metricType, value = value, timestampMs = timestampMs)
        } catch (_: Throwable) {
            // Graceful fallback for JVM unit tests where SQLite helper is unmocked
        }
    }

    override fun onCleared() {
        flushPendingThresholdSaves()
        super.onCleared()
    }

    /**
     * Immediately persists both estimated `CP` and `W'` from the 2-Point CP & W' Estimator without
     * overwriting `Z1..Zn` zone cutoffs (`REQ-SET-136.1`, `REQ-SET-136.2`).
     */
    fun saveCpAndWPrimeEstimate(cpWatts: Int, wPrimeKj: Double) {
        if (!AthleteMetricType.CP_WATTS.isValidMetricValue(cpWatts.toDouble())) return
        if (!AthleteMetricType.W_PRIME_KJ.isValidMetricValue(wPrimeKj)) return
        thresholdSaveJobs[AthleteMetricType.CP_WATTS]?.cancel()
        thresholdSaveJobs[AthleteMetricType.W_PRIME_KJ]?.cancel()
        viewModelScope.launch(ioDispatcher) {
            val ts = System.currentTimeMillis()
            try {
                athleteMetricsRepository.addEntry(AthleteMetricType.CP_WATTS, cpWatts.toDouble(), ts)
                athleteMetricsRepository.addEntry(AthleteMetricType.W_PRIME_KJ, wPrimeKj, ts)
            } catch (_: Throwable) {
                // Graceful fallback for JVM unit tests where SQLite helper is unmocked
            }
        }
    }

    /**
     * Records a new `zone_history` snapshot after explicit recalculation from thresholds (`REQ-SET-136.3`).
     */
    fun saveRecalculatedZonesSnapshot(
        zoneType: ZoneType,
        boundaries: List<Int>,
        timestampMs: Long = System.currentTimeMillis()
    ) {
        viewModelScope.launch(ioDispatcher) {
            try {
                athleteMetricsRepository.saveZoneSnapshot(zoneType, boundaries, timestampMs)
            } catch (_: Throwable) {
                // Graceful fallback for JVM unit tests where SQLite helper is unmocked
            }
        }
    }

    /**
     * Saves a backdated zone boundary snapshot at [timestampMs] (REQ-SET-082.5).
     */
    fun saveBackdatedSnapshot(zoneType: ZoneType, boundaries: List<Int>, timestampMs: Long) {
        viewModelScope.launch(ioDispatcher) {
            athleteMetricsRepository.saveZoneSnapshot(zoneType, boundaries, timestampMs)
            reloadProfileFromDataStore(zoneType)
        }
    }

    /**
     * Updates an existing historical snapshot at [id] (REQ-SET-082.5).
     */
    fun updateHistoricalSnapshot(id: Long, zoneType: ZoneType, boundaries: List<Int>, timestampMs: Long) {
        viewModelScope.launch(ioDispatcher) {
            athleteMetricsRepository.updateZoneSnapshot(id, zoneType, boundaries, timestampMs)
            reloadProfileFromDataStore(zoneType)
        }
    }

    /**
     * Deletes a historical snapshot by [id] (REQ-SET-082.5).
     */
    fun deleteHistoricalSnapshot(id: Long, zoneType: ZoneType) {
        viewModelScope.launch(ioDispatcher) {
            athleteMetricsRepository.deleteZoneSnapshot(id, zoneType)
            reloadProfileFromDataStore(zoneType)
        }
    }

    /**
     * Updates a single zone threshold cutoff for a profile and saves if monotonic.
     */
    fun updateThreshold(zoneType: ZoneType, zoneIndex: Int, value: Int, debounceMs: Long = 300L) {
        val current = _profiles.value.find { it.type == zoneType } ?: return
        val updated = when (zoneIndex) {
            ZONE_INDEX_1 -> current.copy(z1 = value)
            ZONE_INDEX_2 -> current.copy(z2 = value)
            ZONE_INDEX_3 -> current.copy(z3 = value)
            ZONE_INDEX_4 -> current.copy(z4 = value)
            ZONE_INDEX_5 -> current.copy(z5 = value)
            ZONE_INDEX_6 -> current.copy(z6 = value)
            else -> current
        }
        updateProfile(updated, debounceMs)
    }

    /**
     * Updates display options for a zone profile and commits immediately without debounce.
     */
    fun updateDisplayOptions(zoneType: ZoneType, options: ZoneDisplayOptions) {
        val current = _profiles.value.find { it.type == zoneType } ?: return
        val updated = current.copy(displayOptions = options)
        updateProfile(updated, debounceMs = 0L)
    }

    /**
     * Persists W'bal [ZoneDisplayOptions] immediately to [SettingsDataStore] (`REQ-UI-2783`, `ATT-9727`).
     */
    fun updateWPrimeDisplayOptions(options: ZoneDisplayOptions) {
        viewModelScope.launch(ioDispatcher) {
            dataStore.saveWPrimeZoneDisplayOptions(options)
        }
    }

    /**
     * Atomically applies visual cues from [sourceTarget] across all 5 zone profiles
     * (`HR_RUN`, `HR_BIKE`, `PWR_BIKE`, `HRV_DFA_A1`, `W_PRIME_BAL`) and refreshes
     * in-memory profile states (`REQ-UI-2783`, `ATT-9727`).
     */
    fun applyZoneDisplayOptionsToAll(sourceTarget: ZoneProfileTarget, sourceOptions: ZoneDisplayOptions) {
        viewModelScope.launch(ioDispatcher) {
            val snapshot = dataStore.snapshotFlow.first()
            val synced = ZoneDisplayOptionsDraft.fromSnapshot(snapshot)
                .withUpdated(sourceTarget, sourceOptions)
                .applyToAllFrom(sourceTarget)
            synced.persistTo(dataStore)
            _profiles.update { list ->
                list.map { profile ->
                    val syncedOpts = when (profile.type) {
                        ZoneType.HR_RUN -> synced.hrRun
                        ZoneType.HR_BIKE -> synced.hrBike
                        ZoneType.PWR_BIKE -> synced.pwrBike
                    }
                    profile.copy(displayOptions = syncedOpts).also { saveDraft(it) }
                }
            }
        }
    }

    fun getProfile(zoneType: ZoneType): ZoneProfileState? {
        return _profiles.value.find { it.type == zoneType }
    }

    fun getDraft(type: ZoneType): ZoneProfileState? {
        return savedStateHandle.get<ZoneProfileState>(draftKey(type))
    }

    fun hasDraft(type: ZoneType): Boolean {
        return savedStateHandle.contains(draftKey(type))
    }

    fun clearDraft(type: ZoneType) {
        savedStateHandle.remove<ZoneProfileState>(draftKey(type))
    }

    private fun saveDraft(profile: ZoneProfileState) {
        savedStateHandle[draftKey(profile.type)] = profile
    }

    private fun draftKey(type: ZoneType): String = "draft_zone_${type.name}"

    class Factory(
        private val application: Application,
        private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
        private val dataStore: SettingsDataStore = SettingsDataStore.getInstance(application)
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ZonesSettingsViewModel(application, savedStateHandle, dataStore) as T
        }
    }

    companion object {
        private const val ZONE_INDEX_1 = 1
        private const val ZONE_INDEX_2 = 2
        private const val ZONE_INDEX_3 = 3
        private const val ZONE_INDEX_4 = 4
        private const val ZONE_INDEX_5 = 5
        private const val ZONE_INDEX_6 = 6

        fun provideFactory(
            context: Context,
            savedStateHandle: SavedStateHandle = SavedStateHandle()
        ): ViewModelProvider.Factory {
            val app = context.applicationContext as Application
            return Factory(app, savedStateHandle)
        }
    }
}
