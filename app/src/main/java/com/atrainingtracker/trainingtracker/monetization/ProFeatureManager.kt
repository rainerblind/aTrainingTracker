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

package com.atrainingtracker.trainingtracker.monetization

import android.content.Context
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.BuildConfig
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Manages Pro feature access, Supporter tiers, Pioneer early adopter eligibility,
 * and diagnostic debug overrides (REQ-SET-085, REQ-SET-086, REQ-SET-087, REQ-SET-150).
 *
 * Direct [WorkoutSummariesDatabaseManager] usage is cross-referenced to `ATT-10139` for
 * broader repository encapsulation.
 */
class ProFeatureManager private constructor(
    context: Context,
    private val settingsDataStore: SettingsDataStore,
    private val workoutSummariesDatabaseManager: WorkoutSummariesDatabaseManager,
    private val coroutineScope: CoroutineScope = defaultCoroutineScope(),
    private val isDebugBuild: Boolean = BuildConfig.DEBUG,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val isOpenSourceBuild: Boolean = BuildConfig.IS_OPEN_SOURCE_BUILD
) {
    private val context: Context = context.applicationContext ?: context

    /** `null` = pending/cancelled, `true` = Pioneer confirmed, `false` = checked non-Pioneer. */
    private val _pioneerCheckState = MutableStateFlow<Boolean?>(null)
    private val initialPioneerCheckJob: Job = checkAndPersistPioneerEligibility()

    /** Checks historical SQLite workouts on [ioDispatcher] for Pioneer eligibility (REQ-SET-085, REQ-SET-150.3). */
    fun checkAndPersistPioneerEligibility(): Job = coroutineScope.launch(ioDispatcher) {
        try {
            val alreadyPioneer = settingsDataStore.isPioneerEarlyAdopter.first()
            val isPioneer = alreadyPioneer || workoutSummariesDatabaseManager.hasPioneerEarlyAdopterWorkout().also {
                if (it) settingsDataStore.setIsPioneerEarlyAdopter(true)
            }
            _pioneerCheckState.value = isPioneer
            if (settingsDataStore.pioneerSinceYear.first() == null) {
                workoutSummariesDatabaseManager.getEarliestWorkoutYear()?.let {
                    settingsDataStore.setPioneerSinceYear(it)
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (_pioneerCheckState.value == null) _pioneerCheckState.value = false
            runCatching { Log.w(TAG, "Pioneer eligibility check deferred: ${e.message}") }
        }
    }

    /** Reactive StateFlow emitting the athlete's earliest workout year for Pioneer recognition (REQ-SET-085.3). */
    val pioneerSinceYear: StateFlow<Int?> = settingsDataStore.pioneerSinceYear.stateIn(
        scope = coroutineScope, started = SharingStarted.Eagerly, initialValue = null
    )

    /** Atomic hydrated supporter tier (`null` until DataStore and [initialPioneerCheckJob] complete; REQ-SET-150.1). */
    val hydratedEffectiveTier: StateFlow<SupporterTier?> = combine(
        settingsDataStore.supporterTierOverride,
        settingsDataStore.isPioneerEarlyAdopter,
        settingsDataStore.supporterTier,
        _pioneerCheckState
    ) { override, isPioneer, subscriptionTier, checkedPioneer ->
        if (checkedPioneer == null) {
            null
        } else {
            resolveEffectiveTier(
                override = override,
                isPioneer = isPioneer || checkedPioneer,
                subscriptionTier = subscriptionTier,
                isDebug = isDebugBuild,
                isOpenSourceBuild = isOpenSourceBuild
            )
        }
    }.stateIn(scope = coroutineScope, started = SharingStarted.Eagerly, initialValue = null)

    /** Effective tier (debug override > Open Source > higher Play tier > Pioneer > Play tier > FREE). */
    val effectiveTier: StateFlow<SupporterTier> = hydratedEffectiveTier
        .map { it ?: if (isOpenSourceBuild) SupporterTier.OPEN_SOURCE else SupporterTier.FREE }
        .stateIn(
            scope = coroutineScope,
            started = SharingStarted.Eagerly,
            initialValue = if (isOpenSourceBuild) SupporterTier.OPEN_SOURCE else SupporterTier.FREE
        )

    /** Reactive StateFlow emitting whether Pro privileges (unlimited sensor pairing, exclusive badge) are active. */
    val isProActive: StateFlow<Boolean> = effectiveTier
        .map { it.isPro }
        .stateIn(scope = coroutineScope, started = SharingStarted.Eagerly, initialValue = isOpenSourceBuild)

    /** Suspends on [ioDispatcher] until Pioneer check and DataStore hydrate (REQ-SET-150.1, REQ-SET-150.3). */
    suspend fun awaitHydratedEffectiveTier(): SupporterTier = withContext(ioDispatcher) {
        initialPioneerCheckJob.join()
        val override = settingsDataStore.supporterTierOverride.first()
        val isPioneer = settingsDataStore.isPioneerEarlyAdopter.first() || (_pioneerCheckState.value == true)
        val subscriptionTier = settingsDataStore.supporterTier.first()
        resolveEffectiveTier(override, isPioneer, subscriptionTier, isDebugBuild, isOpenSourceBuild)
    }

    /** Suspends until entitlement state is hydrated and returns whether Pro privileges are active (REQ-SET-150.1). */
    suspend fun awaitHydratedIsProActive(): Boolean = awaitHydratedEffectiveTier().isPro

    /**
     * Evaluates whether pairing another external (BLE/ANT+) device is permitted under the current quota
     * (REQ-SET-083, ATT-9931). Internal smartphone sensors are never subject to this limit.
     *
     * @param currentPairedExternalCount External BLE/ANT+ devices currently marked paired in SQLite.
     * @return true if pairing is allowed, false if external-sensor quota is reached on Free tier.
     */
    fun isDevicePairingAllowed(currentPairedExternalCount: Int): Boolean {
        if (effectiveTier.value.isPro) {
            return true
        }
        return currentPairedExternalCount < SensorQuotaReconciliationManager.MAX_FREE_EXTERNAL_PAIRED_DEVICES
    }

    companion object {
        private const val TAG = "ProFeatureManager"

        private fun defaultCoroutineScope(): CoroutineScope = CoroutineScope(
            SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, throwable ->
                runCatching { Log.e(TAG, "Unhandled ProFeatureManager coroutine error", throwable) }
            }
        )

        @Volatile
        private var instance: ProFeatureManager? = null

        @JvmStatic
        @Synchronized
        fun getInstance(context: Context): ProFeatureManager {
            val appContext = context.applicationContext ?: context
            return instance ?: ProFeatureManager(
                context = appContext,
                settingsDataStore = SettingsDataStore.getInstance(appContext),
                workoutSummariesDatabaseManager = WorkoutSummariesDatabaseManager.getInstance(appContext)
            ).also {
                instance = it
            }
        }

        @VisibleForTesting
        internal fun createForTesting(
            context: Context,
            settingsDataStore: SettingsDataStore? = null,
            workoutSummariesDatabaseManager: WorkoutSummariesDatabaseManager? = null,
            coroutineScope: CoroutineScope = defaultCoroutineScope(),
            isDebugBuild: Boolean = BuildConfig.DEBUG,
            ioDispatcher: CoroutineDispatcher =
                (coroutineScope.coroutineContext[ContinuationInterceptor] as? CoroutineDispatcher)
                    ?.takeIf { it != Dispatchers.Default } ?: Dispatchers.IO,
            isOpenSourceBuild: Boolean = false
        ): ProFeatureManager {
            val appContext = context.applicationContext ?: context
            return ProFeatureManager(
                context = appContext,
                settingsDataStore = settingsDataStore ?: SettingsDataStore.getInstance(appContext),
                workoutSummariesDatabaseManager = workoutSummariesDatabaseManager ?: WorkoutSummariesDatabaseManager.getInstance(appContext),
                coroutineScope = coroutineScope,
                isDebugBuild = isDebugBuild,
                ioDispatcher = ioDispatcher,
                isOpenSourceBuild = isOpenSourceBuild
            )
        }

        @VisibleForTesting
        @Synchronized
        fun setInstanceForTesting(manager: ProFeatureManager?) {
            instance = manager
        }

        /**
         * Pure deterministic resolution function mapping preference state and build flavor
         * to the effective [SupporterTier] (REQ-SET-151.3).
         */
        @VisibleForTesting
        fun resolveEffectiveTier(
            override: SupporterTierOverride,
            isPioneer: Boolean,
            subscriptionTier: SupporterTier,
            isDebug: Boolean,
            isOpenSourceBuild: Boolean = BuildConfig.IS_OPEN_SOURCE_BUILD
        ): SupporterTier {
            val forcedTier = if (isDebug) override.toSupporterTier() else null
            val sanitizedSubTier = if (subscriptionTier == SupporterTier.OPEN_SOURCE) {
                SupporterTier.FREE
            } else {
                subscriptionTier
            }
            return when {
                forcedTier != null -> forcedTier
                isOpenSourceBuild -> SupporterTier.OPEN_SOURCE
                isPioneer && sanitizedSubTier.rank <= SupporterTier.PIONEER.rank -> SupporterTier.PIONEER
                else -> sanitizedSubTier
            }
        }
    }
}
