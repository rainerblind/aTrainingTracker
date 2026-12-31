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
import android.os.Build
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.BuildConfig
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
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
import kotlinx.coroutines.flow.update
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
    private val isOpenSourceBuild: Boolean = BuildConfig.IS_OPEN_SOURCE_BUILD,
    private val nowMillisProvider: () -> Long = System::currentTimeMillis
) {
    private val context: Context = context.applicationContext ?: context

    /** `null` = pending/cancelled, `true` = persisted/workout Pioneer confirmed, `false` = checked non-Pioneer. */
    private val _pioneerCheckState = MutableStateFlow<Boolean?>(null)
    private val _recheckGeneration = MutableStateFlow(0)
    private val initialPioneerCheckJob: Job = checkAndPersistPioneerEligibility()

    /** Returns true while [nowMillis] is on or before `PIONEER_CUTOFF_TIMESTAMP` UTC. */
    fun isBeforePioneerCutoff(nowMillis: Long = nowMillisProvider()): Boolean =
        nowMillis <= PIONEER_CUTOFF_EPOCH_MILLIS

    private fun unhydratedFallbackTier(): SupporterTier = when {
        isOpenSourceBuild -> SupporterTier.OPEN_SOURCE
        isBeforePioneerCutoff() -> SupporterTier.PIONEER
        else -> SupporterTier.FREE
    }

    /** Checks historical SQLite workouts on [ioDispatcher] for Pioneer eligibility (REQ-SET-085, REQ-SET-150.3). */
    fun checkAndPersistPioneerEligibility(): Job = coroutineScope.launch(ioDispatcher) {
        try {
            val alreadyPioneer = settingsDataStore.isPioneerEarlyAdopter.first()
            val isPioneer = alreadyPioneer || workoutSummariesDatabaseManager.hasPioneerEarlyAdopterWorkout().also {
                if (it) settingsDataStore.setIsPioneerEarlyAdopter(true)
            }
            _pioneerCheckState.value = isPioneer
            _recheckGeneration.update { it + 1 }
            if (isPioneer && settingsDataStore.pioneerSinceYear.first() == null) {
                workoutSummariesDatabaseManager.getEarliestWorkoutYear()?.let {
                    settingsDataStore.setPioneerSinceYear(it)
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (_pioneerCheckState.value == null) _pioneerCheckState.value = false
            _recheckGeneration.update { it + 1 }
            runCatching { Log.w(TAG, "Pioneer eligibility check deferred: ${e.message}") }
        }
    }

    /** Reactive StateFlow emitting the athlete's earliest workout year for Pioneer recognition (REQ-SET-085.3). */
    val pioneerSinceYear: StateFlow<Int?> = settingsDataStore.pioneerSinceYear.stateIn(
        scope = coroutineScope, started = SharingStarted.Eagerly, initialValue = null
    )

    /** Atomic hydrated Pioneer state (`null` until DataStore and [initialPioneerCheckJob] complete; REQ-SET-085.9). */
    val hydratedIsPioneerActive: StateFlow<Boolean?> = combine(
        settingsDataStore.supporterTierOverride,
        settingsDataStore.isPioneerEarlyAdopter,
        _pioneerCheckState,
        _recheckGeneration
    ) { override, isPioneer, checkedPioneer, _ ->
        if (checkedPioneer == null) {
            null
        } else {
            resolveIsPioneerActive(
                override = override,
                isPioneer = isPioneer || checkedPioneer,
                isDebug = isDebugBuild,
                isOpenSourceBuild = isOpenSourceBuild,
                isBeforePioneerCutoff = isBeforePioneerCutoff()
            )
        }
    }.stateIn(scope = coroutineScope, started = SharingStarted.Eagerly, initialValue = null)

    /** Reactive StateFlow emitting whether Pioneer mode is active (persisted, workout-backed, or pre-cutoff). */
    val isPioneerActive: StateFlow<Boolean> = hydratedIsPioneerActive
        .map { it ?: (!isOpenSourceBuild && isBeforePioneerCutoff()) }
        .stateIn(
            scope = coroutineScope,
            started = SharingStarted.Eagerly,
            initialValue = !isOpenSourceBuild && isBeforePioneerCutoff()
        )

    /**
     * Atomic hydrated permanent workout-backed Pioneer state (`null` until DataStore and
     * [initialPioneerCheckJob] complete; `true` iff persisted/workout-backed Pioneer or `FORCE_PIONEER`,
     * `false` for temporary 0-workout pre-cutoff Pioneer or `FORCE_FREE`; REQ-SET-085.12).
     */
    val hydratedIsPermanentPioneer: StateFlow<Boolean?> = combine(
        settingsDataStore.supporterTierOverride,
        settingsDataStore.isPioneerEarlyAdopter,
        _pioneerCheckState,
        _recheckGeneration
    ) { override, isPioneer, checkedPioneer, _ ->
        if (checkedPioneer == null) {
            null
        } else {
            resolveIsPermanentPioneer(
                override = override,
                isPioneer = isPioneer || checkedPioneer,
                isDebug = isDebugBuild,
                isOpenSourceBuild = isOpenSourceBuild
            )
        }
    }.stateIn(scope = coroutineScope, started = SharingStarted.Eagerly, initialValue = null)

    /** Reactive StateFlow emitting whether Pioneer status is permanently workout-backed (REQ-SET-085.12). */
    val isPermanentPioneer: StateFlow<Boolean> = hydratedIsPermanentPioneer
        .map { it ?: false }
        .stateIn(
            scope = coroutineScope,
            started = SharingStarted.Eagerly,
            initialValue = false
        )

    /** Atomic hydrated supporter tier (`null` until DataStore and [initialPioneerCheckJob] complete; REQ-SET-150.1). */
    val hydratedEffectiveTier: StateFlow<SupporterTier?> = combine(
        settingsDataStore.supporterTierOverride,
        settingsDataStore.isPioneerEarlyAdopter,
        settingsDataStore.supporterTier,
        _pioneerCheckState,
        _recheckGeneration
    ) { override, isPioneer, subscriptionTier, checkedPioneer, _ ->
        if (checkedPioneer == null) {
            null
        } else {
            resolveEffectiveTier(
                override = override,
                isPioneer = isPioneer || checkedPioneer,
                subscriptionTier = subscriptionTier,
                isDebug = isDebugBuild,
                isOpenSourceBuild = isOpenSourceBuild,
                isBeforePioneerCutoff = isBeforePioneerCutoff()
            )
        }
    }.stateIn(scope = coroutineScope, started = SharingStarted.Eagerly, initialValue = null)

    /** Effective tier (debug override > Open Source > higher Play tier > Pioneer > Play tier > FREE). */
    val effectiveTier: StateFlow<SupporterTier> = hydratedEffectiveTier
        .map { it ?: unhydratedFallbackTier() }
        .stateIn(
            scope = coroutineScope,
            started = SharingStarted.Eagerly,
            initialValue = unhydratedFallbackTier()
        )

    /** Reactive StateFlow emitting whether Pro privileges (unlimited sensor pairing, exclusive badge) are active. */
    val isProActive: StateFlow<Boolean> = effectiveTier
        .map { it.isPro }
        .stateIn(
            scope = coroutineScope,
            started = SharingStarted.Eagerly,
            initialValue = unhydratedFallbackTier().isPro
        )

    /** Suspends on [ioDispatcher] until Pioneer check and DataStore hydrate (REQ-SET-150.1, REQ-SET-150.3). */
    suspend fun awaitHydratedEffectiveTier(): SupporterTier = withContext(ioDispatcher) {
        initialPioneerCheckJob.join()
        val override = settingsDataStore.supporterTierOverride.first()
        val isPioneer = settingsDataStore.isPioneerEarlyAdopter.first() || (_pioneerCheckState.value == true)
        val subscriptionTier = settingsDataStore.supporterTier.first()
        resolveEffectiveTier(
            override = override,
            isPioneer = isPioneer,
            subscriptionTier = subscriptionTier,
            isDebug = isDebugBuild,
            isOpenSourceBuild = isOpenSourceBuild,
            isBeforePioneerCutoff = isBeforePioneerCutoff()
        )
    }

    /** Suspends on [ioDispatcher] until Pioneer check and DataStore hydrate and returns effective Pioneer state. */
    suspend fun awaitHydratedIsPioneerActive(): Boolean = withContext(ioDispatcher) {
        initialPioneerCheckJob.join()
        val override = settingsDataStore.supporterTierOverride.first()
        val isPioneer = settingsDataStore.isPioneerEarlyAdopter.first() || (_pioneerCheckState.value == true)
        resolveIsPioneerActive(
            override = override,
            isPioneer = isPioneer,
            isDebug = isDebugBuild,
            isOpenSourceBuild = isOpenSourceBuild,
            isBeforePioneerCutoff = isBeforePioneerCutoff()
        )
    }

    /** Suspends on [ioDispatcher] until Pioneer check and DataStore hydrate and returns permanent Pioneer state. */
    suspend fun awaitHydratedIsPermanentPioneer(): Boolean = withContext(ioDispatcher) {
        initialPioneerCheckJob.join()
        val override = settingsDataStore.supporterTierOverride.first()
        val isPioneer = settingsDataStore.isPioneerEarlyAdopter.first() || (_pioneerCheckState.value == true)
        resolveIsPermanentPioneer(
            override = override,
            isPioneer = isPioneer,
            isDebug = isDebugBuild,
            isOpenSourceBuild = isOpenSourceBuild
        )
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

        private const val FALLBACK_PIONEER_CUTOFF_SECOND_MILLIS = 1801439999_000L
        private const val END_OF_SECOND_OFFSET_MILLIS = 999L

        /** UTC epoch millis for end of `PIONEER_CUTOFF_TIMESTAMP` (`2027-01-31 23:59:59.999 UTC`). */
        internal val PIONEER_CUTOFF_EPOCH_MILLIS: Long = parsePioneerCutoffEndMillis()

        private fun parsePioneerCutoffEndMillis(): Long {
            val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
                isLenient = false
            }
            val startOfCutoffSecond = sdf.parse(WorkoutSummariesDatabaseManager.PIONEER_CUTOFF_TIMESTAMP)?.time
                ?: FALLBACK_PIONEER_CUTOFF_SECOND_MILLIS
            return startOfCutoffSecond + END_OF_SECOND_OFFSET_MILLIS
        }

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

        /**
         * Re-evaluates Pioneer eligibility after a native TRACKED workout is created/finalized or an
         * `.attbackup` restore reconciles (REQ-SET-085.10, ATT-11052).
         * Plain-JVM test safe when [context] lacks an Android runtime (`SDK_INT == 0`, unbacked `filesDir`).
         */
        @JvmStatic
        fun notifyWorkoutPersisted(context: Context) {
            val appContext = context.applicationContext ?: context
            if (instance == null && Build.VERSION.SDK_INT == 0) {
                val dir = runCatching { appContext.filesDir }.getOrNull()
                if (dir == null || dir.path.isEmpty()) return
            }
            runCatching { getInstance(appContext).checkAndPersistPioneerEligibility() }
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
            isOpenSourceBuild: Boolean = false,
            nowMillisProvider: () -> Long = System::currentTimeMillis
        ): ProFeatureManager {
            val appContext = context.applicationContext ?: context
            return ProFeatureManager(
                context = appContext,
                settingsDataStore = settingsDataStore ?: SettingsDataStore.getInstance(appContext),
                workoutSummariesDatabaseManager = workoutSummariesDatabaseManager ?: WorkoutSummariesDatabaseManager.getInstance(appContext),
                coroutineScope = coroutineScope,
                isDebugBuild = isDebugBuild,
                ioDispatcher = ioDispatcher,
                isOpenSourceBuild = isOpenSourceBuild,
                nowMillisProvider = nowMillisProvider
            )
        }

        @VisibleForTesting
        @Synchronized
        fun setInstanceForTesting(manager: ProFeatureManager?) {
            instance = manager
        }

        /**
         * Pure deterministic resolution function mapping preference state, Pioneer window, and build flavor
         * to the effective [SupporterTier] (REQ-SET-085.9, REQ-SET-151.3).
         */
        @VisibleForTesting
        fun resolveEffectiveTier(
            override: SupporterTierOverride,
            isPioneer: Boolean,
            subscriptionTier: SupporterTier,
            isDebug: Boolean,
            isOpenSourceBuild: Boolean = BuildConfig.IS_OPEN_SOURCE_BUILD,
            isBeforePioneerCutoff: Boolean = false
        ): SupporterTier {
            val forcedTier = if (isDebug) override.toSupporterTier() else null
            val sanitizedSubTier = if (subscriptionTier == SupporterTier.OPEN_SOURCE) {
                SupporterTier.FREE
            } else {
                subscriptionTier
            }
            val pioneerQualified = isPioneer || isBeforePioneerCutoff
            return when {
                forcedTier != null -> forcedTier
                isOpenSourceBuild -> SupporterTier.OPEN_SOURCE
                pioneerQualified && sanitizedSubTier.rank <= SupporterTier.PIONEER.rank -> SupporterTier.PIONEER
                else -> sanitizedSubTier
            }
        }

        /**
         * Pure deterministic resolution function mapping preference state, Pioneer window, and debug override
         * to effective Pioneer activation (REQ-SET-085.9).
         */
        @VisibleForTesting
        fun resolveIsPioneerActive(
            override: SupporterTierOverride,
            isPioneer: Boolean,
            isDebug: Boolean,
            isOpenSourceBuild: Boolean = BuildConfig.IS_OPEN_SOURCE_BUILD,
            isBeforePioneerCutoff: Boolean = false
        ): Boolean {
            val forcedTier = if (isDebug) override.toSupporterTier() else null
            return when {
                forcedTier != null -> forcedTier == SupporterTier.PIONEER
                isOpenSourceBuild -> false
                else -> isPioneer || isBeforePioneerCutoff
            }
        }

        /**
         * Pure deterministic resolution function distinguishing permanent workout-backed Pioneer status
         * from temporary 0-workout pre-cutoff Pioneer access (REQ-SET-085.12).
         */
        @VisibleForTesting
        fun resolveIsPermanentPioneer(
            override: SupporterTierOverride,
            isPioneer: Boolean,
            isDebug: Boolean,
            isOpenSourceBuild: Boolean = BuildConfig.IS_OPEN_SOURCE_BUILD
        ): Boolean {
            val forcedTier = if (isDebug) override.toSupporterTier() else null
            return when {
                forcedTier != null -> forcedTier == SupporterTier.PIONEER
                isOpenSourceBuild -> false
                else -> isPioneer
            }
        }
    }
}
