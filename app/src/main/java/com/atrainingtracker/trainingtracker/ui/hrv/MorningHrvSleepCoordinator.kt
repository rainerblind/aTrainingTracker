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

package com.atrainingtracker.trainingtracker.ui.hrv

import android.app.Application
import android.util.Log
import com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectManager
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.settings.SleepInputMode
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Coordinates Morning Check sleep bedtime/wake-up defaults, Health Connect prefill, today-entry
 * hydration, and last-used time persistence under strict precedence
 * (`Manual Edit > Hydrated Entry > HC Prefill > Smart Default`, `REQ-HRV-055.2`, `REQ-HRV-055.3`).
 */
internal class MorningHrvSleepCoordinator(
    private val uiState: MutableStateFlow<MorningHrvUiState>,
    private val tuningDataStore: TuningPreferencesDataStore,
    private val localTimeProvider: () -> LocalTime
) {
    private val hasUserEditedSleep = AtomicBoolean(false)
    private val hasHydratedEntrySleep = AtomicBoolean(false)
    private val hasAppliedHealthConnectSleep = AtomicBoolean(false)
    private val lock = Any()
    private val lastSavedSleepTimes = AtomicReference(
        TuningPreferencesDefaults.DEFAULT_LAST_SLEEP_BEDTIME_MIN to
            TuningPreferencesDefaults.DEFAULT_LAST_SLEEP_WAKE_MIN
    )
    @Volatile
    private var latestMorningCutoffHour: Int = TuningPreferencesDefaults.DEFAULT_MORNING_CHECK_CUTOFF_HOUR
    @Volatile
    private var latestSleepInputMode: SleepInputMode = TuningPreferencesDefaults.DEFAULT_SLEEP_INPUT_MODE

    fun onTuningConfigUpdated(cutoffHour: Int, sleepInputMode: SleepInputMode) = synchronized(lock) {
        latestMorningCutoffHour = cutoffHour
        latestSleepInputMode = sleepInputMode
        applySmartDefaultsIfEligibleLocked()
    }

    @Suppress("TooGenericExceptionCaught")
    fun launchInitialLoads(
        scope: CoroutineScope,
        application: Application,
        mainDispatcher: CoroutineDispatcher,
        ioDispatcher: CoroutineDispatcher
    ) {
        scope.launch(mainDispatcher) {
            val savedTimes = try {
                tuningDataStore.lastSleepTimesFlow.firstOrNull()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Reading last sleep times omitted: ${e.message}")
                null
            }
            synchronized(lock) {
                if (savedTimes != null) {
                    lastSavedSleepTimes.set(
                        SleepScheduleMath.normalizeMinutes(savedTimes.first) to
                            SleepScheduleMath.normalizeMinutes(savedTimes.second)
                    )
                }
                applySmartDefaultsIfEligibleLocked()
            }
        }
        scope.launch(ioDispatcher) { applyHealthConnectPrefill(application) }
    }

    /**
     * Hydrates today's persisted sleep fields (`BEDTIME_AND_WAKE` or duration-only `DURATION_SLIDER`)
     * while preserving any manual sleep edit made before async hydration finishes
     * (`REQ-HRV-041.6`, `REQ-HRV-055.2`, `ATT-10902`).
     */
    fun hydrateFromTodayEntry(entry: HrvReadinessEntry) = synchronized(lock) {
        hydrateFromEntryLocked(entry, forceOverrideManual = false)
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun applyHealthConnectPrefill(application: Application) {
        try {
            val session = HealthConnectManager.getLastNightSleepSession(application)
            if (session != null && session.durationMinutes > 0) {
                val ownPackage = application.packageName.orEmpty()
                val isExternalOrigin = session.sourcePackageName == null ||
                    ownPackage.isBlank() ||
                    !session.sourcePackageName.equals(ownPackage, ignoreCase = true)
                synchronized(lock) {
                    if (!hasUserEditedSleep.get() && !hasHydratedEntrySleep.get()) {
                        hasAppliedHealthConnectSleep.set(true)
                        uiState.update {
                            it.copy(
                                sleepBedtimeMinutes = SleepScheduleMath.normalizeMinutes(session.bedtimeMin),
                                sleepWakeMinutes = SleepScheduleMath.normalizeMinutes(session.wakeTimeMin),
                                sleepDurationMinutes = session.durationMinutes,
                                isSleepPrefilledFromExternalHealthConnect = isExternalOrigin
                            )
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Health Connect sleep prefill omitted: ${e.message}")
        }
    }

    private fun applySmartDefaultsIfEligibleLocked() {
        if (hasUserEditedSleep.get() || hasHydratedEntrySleep.get() || hasAppliedHealthConnectSleep.get()) {
            return
        }
        if (latestSleepInputMode == SleepInputMode.BEDTIME_AND_WAKE) {
            val (savedBed, savedWake) = lastSavedSleepTimes.get()
            val resolvedWake = SleepScheduleMath.resolveSmartDefaultWakeMin(
                localTimeProvider(),
                latestMorningCutoffHour,
                savedBed,
                savedWake
            )
            uiState.update {
                it.copy(
                    sleepBedtimeMinutes = savedBed,
                    sleepWakeMinutes = resolvedWake,
                    sleepDurationMinutes = SleepScheduleMath.computeDurationMinutes(savedBed, resolvedWake)
                )
            }
        } else {
            uiState.update {
                it.copy(sleepDurationMinutes = SleepScheduleMath.DEFAULT_SLEEP_DURATION_MIN)
            }
        }
    }

    private fun hydrateFromEntryLocked(entry: HrvReadinessEntry, forceOverrideManual: Boolean) {
        val canApply = forceOverrideManual || !hasUserEditedSleep.get()
        if (!canApply) return
        val bed = entry.sleepBedtimeMin
        val wake = entry.sleepWakeMin
        val storedDuration = entry.sleepDurationMin
        if (bed != null && wake != null) {
            val normBed = SleepScheduleMath.normalizeMinutes(bed)
            val normWake = SleepScheduleMath.normalizeMinutes(wake)
            hasHydratedEntrySleep.set(true)
            if (forceOverrideManual) hasUserEditedSleep.set(true)
            val duration = storedDuration ?: SleepScheduleMath.computeDurationMinutes(normBed, normWake)
            uiState.update {
                it.copy(
                    sleepBedtimeMinutes = normBed,
                    sleepWakeMinutes = normWake,
                    sleepDurationMinutes = duration,
                    isSleepPrefilledFromExternalHealthConnect = false
                )
            }
        } else if (storedDuration != null) {
            hasHydratedEntrySleep.set(true)
            if (forceOverrideManual) hasUserEditedSleep.set(true)
            uiState.update {
                it.copy(
                    sleepDurationMinutes = storedDuration,
                    isSleepPrefilledFromExternalHealthConnect = false
                )
            }
        }
    }

    fun loadExistingEntrySleepTimes(entry: HrvReadinessEntry) = synchronized(lock) {
        hydrateFromEntryLocked(entry, forceOverrideManual = true)
    }

    fun setSleepDurationMinutes(minutes: Int) = synchronized(lock) {
        hasUserEditedSleep.set(true)
        uiState.update {
            it.copy(
                sleepDurationMinutes = minutes,
                isSleepPrefilledFromExternalHealthConnect = false,
                hasUserEditedWellness = true,
                isWellnessSaved = false,
                wellnessAutoSavedNoticeResId = null
            )
        }
    }

    fun setSleepBedtimeMinutes(minutes: Int) = synchronized(lock) {
        val norm = SleepScheduleMath.normalizeMinutes(minutes)
        hasUserEditedSleep.set(true)
        uiState.update {
            it.copy(
                sleepBedtimeMinutes = norm,
                sleepDurationMinutes = SleepScheduleMath.computeDurationMinutes(norm, it.sleepWakeMinutes),
                isSleepPrefilledFromExternalHealthConnect = false,
                hasUserEditedWellness = true,
                isWellnessSaved = false,
                wellnessAutoSavedNoticeResId = null
            )
        }
    }

    fun setSleepWakeMinutes(minutes: Int) = synchronized(lock) {
        val norm = SleepScheduleMath.normalizeMinutes(minutes)
        hasUserEditedSleep.set(true)
        uiState.update {
            it.copy(
                sleepWakeMinutes = norm,
                sleepDurationMinutes = SleepScheduleMath.computeDurationMinutes(it.sleepBedtimeMinutes, norm),
                isSleepPrefilledFromExternalHealthConnect = false,
                hasUserEditedWellness = true,
                isWellnessSaved = false,
                wellnessAutoSavedNoticeResId = null
            )
        }
    }

    @Suppress("TooGenericExceptionCaught")
    suspend fun persistLastSleepTimesIfApplicable(state: MorningHrvUiState) {
        if (!state.enableSleepDurationAndQuality || state.sleepInputMode != SleepInputMode.BEDTIME_AND_WAKE) {
            return
        }
        val normBed = SleepScheduleMath.normalizeMinutes(state.sleepBedtimeMinutes)
        val normWake = SleepScheduleMath.normalizeMinutes(state.sleepWakeMinutes)
        lastSavedSleepTimes.set(normBed to normWake)
        try {
            tuningDataStore.saveLastSleepTimes(normBed, normWake)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Persisting last sleep times omitted: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "MorningHrvSleepCoord"
    }
}
