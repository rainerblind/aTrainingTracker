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

package com.atrainingtracker.trainingtracker.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.VisibleForTesting
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.preference.PreferenceManager
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.radar.RadarLightMode
import com.atrainingtracker.trainingtracker.climbs.ClimbScoringFormula
import com.atrainingtracker.util.safeEnumValueOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

private const val MINUTES_PER_DAY = 1440

/**
 * DataStore repository managing expert tuning preferences with strict parameter validation,
 * observer-based downstream notifications (`REQ-ARC-012.2`), and atomic factory reset
 * (`REQ-SET-073`, `REQ-SET-121`, `REQ-ARC-012.3`).
 */
@Suppress("DEPRECATION")
class TuningPreferencesDataStore private constructor(
    context: Context,
    private val appScope: CoroutineScope,
    dataStoreOverride: DataStore<Preferences>? = null
) {
    private val context: Context = context.applicationContext ?: context
    private val dataStore: DataStore<Preferences> =
        dataStoreOverride ?: resolveSafePreferencesDataStore(this.context) { it.dataStore }
    private val isRealDataStore: Boolean = (dataStoreOverride == null) && hasUsableFilesDir(this.context)

    companion object : TuningPreferencesKeys() {
        private val configObservers = CopyOnWriteArrayList<(TuningConfig) -> Unit>()

        @Volatile
        private var INSTANCE: TuningPreferencesDataStore? = null

        /**
         * Registers a domain observer notified whenever the cached [TuningConfig] changes (`REQ-ARC-012.2`).
         * If an instance is already initialized, the observer is immediately invoked with its current snapshot.
         */
        @JvmStatic
        fun registerConfigObserver(observer: (TuningConfig) -> Unit) {
            configObservers.addIfAbsent(observer)
            INSTANCE?.getTuningConfig()?.let { observer(it) }
        }

        /** Unregisters a previously registered [TuningConfig] observer (`REQ-ARC-012.2`). */
        @JvmStatic
        fun unregisterConfigObserver(observer: (TuningConfig) -> Unit) {
            configObservers.remove(observer)
        }

        @VisibleForTesting
        fun clearConfigObserversForTesting() {
            configObservers.clear()
        }

        @VisibleForTesting
        fun resolveRadarLightControlMode(prefs: Preferences): RadarLightControlMode =
            TuningConfigCodec.resolveRadarLightControlMode(prefs)

        @VisibleForTesting
        fun resolveRadarLightAutoMode(prefs: Preferences): Boolean =
            TuningConfigCodec.resolveRadarLightAutoMode(prefs)

        @VisibleForTesting
        fun resolveRadarLightDefaultMode(prefs: Preferences): RadarLightMode =
            TuningConfigCodec.resolveRadarLightDefaultMode(prefs)

        @VisibleForTesting
        internal fun migrateLegacyRadarLightPreferences(prefs: MutablePreferences) =
            TuningConfigCodec.migrateLegacyRadarLightPreferences(prefs)

        @VisibleForTesting
        fun createPreferencesMigration(
            context: Context? = null,
            sharedPreferencesProvider: (() -> SharedPreferences?)? = null
        ): DataMigration<Preferences> =
            TuningConfigCodec.createPreferencesMigration(context, sharedPreferencesProvider)

        fun mapAutoPausePreferences(prefs: Preferences): AutoPausePreferences =
            TuningConfigCodec.mapAutoPausePreferences(prefs)

        fun mapFollowMePreferences(@Suppress("UNUSED_PARAMETER") prefs: Preferences): FollowMeCameraPreferences =
            TuningConfigCodec.mapFollowMePreferences()

        fun purgeLegacyMapCameraKeys(prefs: MutablePreferences) =
            TuningConfigCodec.purgeLegacyMapCameraKeys(prefs)

        @JvmStatic
        fun getInstance(context: Context): TuningPreferencesDataStore {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: TuningPreferencesDataStore(
                    context.applicationContext ?: context,
                    safeDataStoreScope(Dispatchers.Default, "TuningPreferencesDataStore")
                ).also { INSTANCE = it }
            }
        }

        @VisibleForTesting
        fun createForTesting(
            context: Context,
            testScope: CoroutineScope = safeDataStoreScope(Dispatchers.Default, "TuningPreferencesDataStore"),
            dataStoreOverride: DataStore<Preferences>? = null
        ): TuningPreferencesDataStore =
            TuningPreferencesDataStore(context.applicationContext ?: context, testScope, dataStoreOverride)

        @VisibleForTesting
        fun setInstanceForTesting(instance: TuningPreferencesDataStore?) {
            synchronized(this) {
                INSTANCE = instance
            }
        }

        @JvmStatic
        fun hasInitializedInstance(): Boolean = INSTANCE != null
    }

    private fun resolveColdStartMirrorPrefs(): SharedPreferences? {
        if (!isRealDataStore) return null
        return runCatching { PreferenceManager.getDefaultSharedPreferences(this.context) }.getOrNull()
    }

    private fun readColdStartRawTelemetryMirror(): Boolean {
        val sp = resolveColdStartMirrorPrefs()
            ?: return TuningPreferencesDefaults.DEFAULT_RECORD_SMARTPHONE_RAW_TELEMETRY_ENABLED
        return runCatching {
            sp.getBoolean(
                KEY_RECORD_SMARTPHONE_RAW_TELEMETRY.name,
                TuningPreferencesDefaults.DEFAULT_RECORD_SMARTPHONE_RAW_TELEMETRY_ENABLED
            )
        }.getOrDefault(TuningPreferencesDefaults.DEFAULT_RECORD_SMARTPHONE_RAW_TELEMETRY_ENABLED)
    }

    private fun writeColdStartRawTelemetryMirror(enabled: Boolean) {
        val sp = resolveColdStartMirrorPrefs() ?: return
        runCatching {
            val current = sp.getBoolean(
                KEY_RECORD_SMARTPHONE_RAW_TELEMETRY.name,
                TuningPreferencesDefaults.DEFAULT_RECORD_SMARTPHONE_RAW_TELEMETRY_ENABLED
            )
            if (current != enabled) {
                sp.edit().putBoolean(KEY_RECORD_SMARTPHONE_RAW_TELEMETRY.name, enabled).apply()
            }
        }
    }

    private val initialRecordSmartphoneRawTelemetry: Boolean = readColdStartRawTelemetryMirror()

    private val _tuningConfigStateFlow = MutableStateFlow(
        TuningConfig(recordSmartphoneRawTelemetryEnabled = initialRecordSmartphoneRawTelemetry)
    )
    val tuningConfigStateFlow: StateFlow<TuningConfig> = _tuningConfigStateFlow.asStateFlow()

    private val _recordSmartphoneRawTelemetryEnabled = MutableStateFlow(initialRecordSmartphoneRawTelemetry)
    val recordSmartphoneRawTelemetryEnabled: StateFlow<Boolean> = _recordSmartphoneRawTelemetryEnabled.asStateFlow()

    fun getTuningConfig(): TuningConfig = tuningConfigStateFlow.value

    private val syncLock = Any()
    private val activeEdits = AtomicInteger(0)
    private val completedEdits = AtomicLong(0L)
    private val pendingCollectResync = AtomicBoolean(false)

    private fun syncCachedConfig(cfg: TuningConfig) {
        _tuningConfigStateFlow.value = cfg
        _recordSmartphoneRawTelemetryEnabled.value = cfg.recordSmartphoneRawTelemetryEnabled
        writeColdStartRawTelemetryMirror(cfg.recordSmartphoneRawTelemetryEnabled)
        for (observer in configObservers) {
            observer(cfg)
        }
    }

    private suspend inline fun editAndSync(crossinline transform: (MutablePreferences) -> Unit) {
        activeEdits.incrementAndGet()
        try {
            val updated = dataStore.edit { prefs -> transform(prefs) }
            val cfg = mapPreferencesToConfig(updated)
            synchronized(syncLock) {
                completedEdits.incrementAndGet()
                syncCachedConfig(cfg)
            }
        } finally {
            if (activeEdits.decrementAndGet() == 0 && pendingCollectResync.compareAndSet(true, false)) {
                withContext(NonCancellable) {
                    val latest = mapPreferencesToConfig(dataStore.data.first())
                    synchronized(syncLock) {
                        if (activeEdits.get() == 0) {
                            syncCachedConfig(latest)
                        }
                    }
                }
            }
        }
    }

    val tuningConfigFlow: Flow<TuningConfig> = dataStore.data.map { prefs -> mapPreferencesToConfig(prefs) }

    @VisibleForTesting
    internal fun mapPreferencesToConfig(prefs: Preferences): TuningConfig =
        TuningConfigCodec.mapPreferencesToConfig(prefs)

    init {
        appScope.launch {
            dataStore.safeData("TuningPreferencesDataStore").collect { initialPrefs ->
                val editsBefore = completedEdits.get()
                if (activeEdits.get() > 0) {
                    pendingCollectResync.set(true)
                    return@collect
                }
                val cfg = mapPreferencesToConfig(initialPrefs)
                synchronized(syncLock) {
                    if (activeEdits.get() == 0 && completedEdits.get() == editsBefore) {
                        syncCachedConfig(cfg)
                    } else if (activeEdits.get() > 0) {
                        pendingCollectResync.set(true)
                    }
                }
            }
        }
    }

    val enableCogganPowerMetricsFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_ENABLE_COGGAN_POWER_METRICS] ?: TuningPreferencesDefaults.DEFAULT_ENABLE_COGGAN_POWER_METRICS
    }

    val enablePmcModelFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_ENABLE_PMC_MODEL] ?: TuningPreferencesDefaults.DEFAULT_ENABLE_PMC_MODEL
    }

    val enableAerobicEfficiencyModelFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_ENABLE_AEROBIC_EFFICIENCY_MODEL] ?: TuningPreferencesDefaults.DEFAULT_ENABLE_AEROBIC_EFFICIENCY_MODEL
    }

    val enableCriticalPowerModelFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_ENABLE_CRITICAL_POWER_MODEL] ?: TuningPreferencesDefaults.DEFAULT_ENABLE_CRITICAL_POWER_MODEL
    }

    val enableCardioPowerDynamicsFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_ENABLE_CARDIO_POWER_DYNAMICS] ?: TuningPreferencesDefaults.DEFAULT_ENABLE_CARDIO_POWER_DYNAMICS
    }

    val enableMorningSleepAndWellnessFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_ENABLE_MORNING_SLEEP_AND_WELLNESS]
            ?: TuningPreferencesDefaults.DEFAULT_ENABLE_MORNING_SLEEP_AND_WELLNESS
    }

    suspend fun setEnableMorningSleepAndWellness(enabled: Boolean) {
        dataStore.edit { it[KEY_ENABLE_MORNING_SLEEP_AND_WELLNESS] = enabled }
    }

    val showMorningCheckOnStartScreenFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_SHOW_MORNING_CHECK_ON_START_SCREEN]
            ?: TuningPreferencesDefaults.DEFAULT_SHOW_MORNING_CHECK_ON_START_SCREEN
    }

    suspend fun setShowMorningCheckOnStartScreen(enabled: Boolean) {
        dataStore.edit { it[KEY_SHOW_MORNING_CHECK_ON_START_SCREEN] = enabled }
    }

    val morningCheckCutoffHourFlow: Flow<Int> = dataStore.data.map { PREF_MORNING_CHECK_CUTOFF_HOUR.read(it) }

    suspend fun setMorningCheckCutoffHour(hour: Int) {
        dataStore.edit { PREF_MORNING_CHECK_CUTOFF_HOUR.write(it, hour) }
    }

    val lastSleepTimesFlow: Flow<Pair<Int, Int>> = dataStore.data.map { prefs ->
        val bed = Math.floorMod(
            prefs[KEY_LAST_SLEEP_BEDTIME_MIN] ?: TuningPreferencesDefaults.DEFAULT_LAST_SLEEP_BEDTIME_MIN,
            MINUTES_PER_DAY
        )
        val wake = Math.floorMod(
            prefs[KEY_LAST_SLEEP_WAKE_MIN] ?: TuningPreferencesDefaults.DEFAULT_LAST_SLEEP_WAKE_MIN,
            MINUTES_PER_DAY
        )
        bed to wake
    }

    suspend fun saveLastSleepTimes(bedtimeMin: Int, wakeTimeMin: Int) {
        dataStore.edit { prefs ->
            prefs[KEY_LAST_SLEEP_BEDTIME_MIN] = Math.floorMod(bedtimeMin, MINUTES_PER_DAY)
            prefs[KEY_LAST_SLEEP_WAKE_MIN] = Math.floorMod(wakeTimeMin, MINUTES_PER_DAY)
        }
    }

    suspend fun setEnableCardioPowerDynamics(enabled: Boolean) {
        dataStore.edit { it[KEY_ENABLE_CARDIO_POWER_DYNAMICS] = enabled }
    }

    suspend fun setEnableCogganPowerMetrics(enabled: Boolean) {
        dataStore.edit { it[KEY_ENABLE_COGGAN_POWER_METRICS] = enabled }
    }

    suspend fun setEnablePmcModel(enabled: Boolean) {
        dataStore.edit { it[KEY_ENABLE_PMC_MODEL] = enabled }
    }

    suspend fun setEnableAerobicEfficiencyModel(enabled: Boolean) {
        dataStore.edit { it[KEY_ENABLE_AEROBIC_EFFICIENCY_MODEL] = enabled }
    }

    suspend fun setEnableCriticalPowerModel(enabled: Boolean) {
        dataStore.edit { it[KEY_ENABLE_CRITICAL_POWER_MODEL] = enabled }
    }

    val dfaA1ThresholdT1Flow: Flow<Float> = dataStore.data.map { prefs ->
        prefs[KEY_DFA_A1_THRESHOLD_T1] ?: TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T1
    }

    val dfaA1ThresholdT2Flow: Flow<Float> = dataStore.data.map { prefs ->
        prefs[KEY_DFA_A1_THRESHOLD_T2] ?: TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T2
    }

    val hrvArtifactGateThresholdPercentFlow: Flow<Float> = dataStore.data.map { prefs ->
        prefs[KEY_HRV_ARTIFACT_GATE_THRESHOLD_PERCENT]
            ?: TuningPreferencesDefaults.DEFAULT_HRV_ARTIFACT_GATE_THRESHOLD_PERCENT
    }

    suspend fun setHrvArtifactGateThresholdPercent(percent: Float) {
        dataStore.edit { PREF_HRV_ARTIFACT_GATE_THRESHOLD_PERCENT.write(it, percent) }
    }

    suspend fun setDfaA1ThresholdT1(threshold: Float) {
        dataStore.edit { prefs ->
            val currentT2 = prefs[KEY_DFA_A1_THRESHOLD_T2] ?: TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T2
            val minT1 = (currentT2 + TuningPreferencesDefaults.MIN_DFA_A1_THRESHOLD_GAP)
                .coerceAtMost(TuningPreferencesDefaults.MAX_DFA_A1_THRESHOLD)
            prefs[KEY_DFA_A1_THRESHOLD_T1] = threshold.coerceIn(minT1, TuningPreferencesDefaults.MAX_DFA_A1_THRESHOLD)
        }
    }

    suspend fun setDfaA1ThresholdT2(threshold: Float) {
        dataStore.edit { prefs ->
            val currentT1 = prefs[KEY_DFA_A1_THRESHOLD_T1] ?: TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T1
            val maxT2 = (currentT1 - TuningPreferencesDefaults.MIN_DFA_A1_THRESHOLD_GAP)
                .coerceAtLeast(TuningPreferencesDefaults.MIN_DFA_A1_THRESHOLD)
            prefs[KEY_DFA_A1_THRESHOLD_T2] = threshold.coerceIn(TuningPreferencesDefaults.MIN_DFA_A1_THRESHOLD, maxT2)
        }
    }

    suspend fun setDfaA1Thresholds(t1: Float, t2: Float) {
        val (clampedT1, clampedT2) = TuningConfigCodec.clampDfaA1Pair(t1, t2)
        dataStore.edit { prefs ->
            prefs[KEY_DFA_A1_THRESHOLD_T1] = clampedT1
            prefs[KEY_DFA_A1_THRESHOLD_T2] = clampedT2
        }
    }

    suspend fun saveTuningConfig(config: TuningConfig) {
        editAndSync { prefs -> TuningConfigCodec.writeConfigToPreferences(prefs, config) }
    }

    suspend fun updateCarDrivingReminderEnabled(enabled: Boolean) {
        editAndSync { it[KEY_CAR_DRIVING_REMINDER_ENABLED] = enabled }
    }

    suspend fun updateCarDrivingReminderAudioEnabled(enabled: Boolean) {
        editAndSync { it[KEY_CAR_DRIVING_REMINDER_AUDIO_ENABLED] = enabled }
    }

    val knownLocationsMinStartsFlow: Flow<Int> = dataStore.data.map { PREF_KNOWN_LOCATIONS_MIN_STARTS.read(it) }

    suspend fun updateKnownLocationsMinStarts(minStarts: Int) {
        editAndSync { PREF_KNOWN_LOCATIONS_MIN_STARTS.write(it, minStarts) }
    }

    suspend fun updateClusterTuning(
        endpointTol: Float? = null,
        apexTol: Float? = null,
        distTol: Float? = null,
        altPosTol: Float? = null,
        useSport: Boolean? = null,
        useAlt: Boolean? = null,
        scoreThreshold: Float? = null,
        askOnNewDuringImport: Boolean? = null
    ) {
        editAndSync { prefs ->
            endpointTol?.let { PREF_CLUSTER_TOL_ENDPOINTS.write(prefs, it) }
            apexTol?.let { PREF_CLUSTER_TOL_APEX.write(prefs, it) }
            distTol?.let { PREF_CLUSTER_TOL_DISTANCE.write(prefs, it) }
            altPosTol?.let { PREF_CLUSTER_TOL_ALTITUDE_POS.write(prefs, it) }
            useSport?.let { prefs[KEY_CLUSTER_USE_SPORT_TYPE] = it }
            useAlt?.let { prefs[KEY_CLUSTER_USE_ALTITUDE_POS] = it }
            scoreThreshold?.let { PREF_CLUSTER_SCORE_THRESHOLD.write(prefs, it) }
            askOnNewDuringImport?.let { prefs[KEY_CLUSTER_ASK_ON_NEW_DURING_IMPORT] = it }
        }
    }

    suspend fun updateShowLiveClimbs(show: Boolean) {
        dataStore.edit { it[KEY_SHOW_LIVE_CLIMBS] = show }
    }

    suspend fun updateClimbScoringFormula(formula: ClimbScoringFormula) {
        dataStore.edit { it[KEY_CLIMB_SCORING_FORMULA] = formula.name }
    }

    suspend fun updateSensorFieldVariant(variant: SensorFieldVariant) {
        dataStore.edit { it[KEY_SENSOR_FIELD_VARIANT] = variant.name }
    }

    suspend fun updateRouteSelectionRadiusKm(radiusKm: Float) {
        dataStore.edit { PREF_ROUTE_SELECTION_RADIUS_KM.write(it, radiusKm) }
    }

    @Deprecated("Navigation cue overlays are permanently solid (1.0f) per REQ-UI-287 / ATT-3322")
    suspend fun updateNavigationCueTransparency(transparency: Float) {
        dataStore.edit { PREF_NAVIGATION_CUE_TRANSPARENCY.write(it, transparency) }
    }

    suspend fun updateNavigationCueDismissDurationSec(durationSec: Int) {
        dataStore.edit {
            it[KEY_NAVIGATION_CUE_DISMISS_DURATION_SEC] = TuningConfigCodec.clampNavCueDismiss(durationSec)
        }
    }

    suspend fun updateElevationSmoothingSigmaMeters(sigma: Float) {
        dataStore.edit { PREF_ELEVATION_SMOOTHING_SIGMA_METERS.write(it, sigma) }
    }

    @Deprecated("Camera parameters are permanently hardcoded to calibrated defaults per ATT-3581 / REQ-MAP-050")
    suspend fun updateMapFollowMeInitialZoom(@Suppress("UNUSED_PARAMETER") zoom: Float) {
        dataStore.edit { it.remove(KEY_MAP_FOLLOW_ME_INITIAL_ZOOM) }
    }

    @Deprecated("Camera parameters are permanently hardcoded to calibrated defaults per ATT-3581 / REQ-MAP-050")
    suspend fun updateMapFollowMeSpeedZoomEnabled(@Suppress("UNUSED_PARAMETER") enabled: Boolean) {
        dataStore.edit { it.remove(KEY_MAP_FOLLOW_ME_SPEED_ZOOM_ENABLED) }
    }

    @Deprecated("Camera parameters are permanently hardcoded to calibrated defaults per ATT-3581 / REQ-MAP-050")
    suspend fun updateMapFollowMeCruisingZoom(@Suppress("UNUSED_PARAMETER") zoom: Float) {
        dataStore.edit { it.remove(KEY_MAP_FOLLOW_ME_CRUISING_ZOOM) }
    }

    @Deprecated("Camera parameters are permanently hardcoded to calibrated defaults per ATT-3581 / REQ-MAP-050")
    suspend fun updateMapFollowMeTiltAngle(@Suppress("UNUSED_PARAMETER") angle: Float) {
        dataStore.edit { it.remove(KEY_MAP_FOLLOW_ME_TILT_ANGLE) }
    }

    @Deprecated("Camera parameters are permanently hardcoded to calibrated defaults per ATT-3581 / REQ-MAP-050")
    suspend fun updateMapFollowMeLookaheadPaddingPercent(@Suppress("UNUSED_PARAMETER") percent: Float) {
        dataStore.edit { it.remove(KEY_MAP_FOLLOW_ME_LOOKAHEAD_PADDING_PERCENT) }
    }

    val suppressAntMissingAdapterDialogFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_SUPPRESS_ANT_MISSING_ADAPTER_DIALOG] ?: TuningPreferencesDefaults.SUPPRESS_ANT_MISSING_ADAPTER_DIALOG
    }

    val postWorkoutErtsSmoothingFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_POST_WORKOUT_ERTS_SMOOTHING] ?: TuningPreferencesDefaults.DEFAULT_POST_WORKOUT_ERTS_SMOOTHING_ENABLED
    }

    val rawSensorRetentionPolicyFlow: Flow<RawSensorRetentionPolicy> = dataStore.data.map { prefs ->
        safeEnumValueOf(prefs[KEY_RAW_SENSOR_RETENTION_POLICY], TuningPreferencesDefaults.RAW_SENSOR_RETENTION_POLICY)
    }

    val rawSensorRetentionPolicy: StateFlow<RawSensorRetentionPolicy> by lazy {
        rawSensorRetentionPolicyFlow.stateIn(
            scope = appScope,
            started = SharingStarted.Eagerly,
            initialValue = TuningPreferencesDefaults.RAW_SENSOR_RETENTION_POLICY
        )
    }

    suspend fun updateRawSensorRetentionPolicy(policy: RawSensorRetentionPolicy) {
        dataStore.edit { it[KEY_RAW_SENSOR_RETENTION_POLICY] = policy.name }
    }

    val recordSmartphoneRawTelemetryFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_RECORD_SMARTPHONE_RAW_TELEMETRY]
            ?: TuningPreferencesDefaults.DEFAULT_RECORD_SMARTPHONE_RAW_TELEMETRY_ENABLED
    }

    suspend fun updateRecordSmartphoneRawTelemetryEnabled(enabled: Boolean) {
        editAndSync { it[KEY_RECORD_SMARTPHONE_RAW_TELEMETRY] = enabled }
    }

    suspend fun updatePostWorkoutErtsSmoothingEnabled(enabled: Boolean) {
        editAndSync { it[KEY_POST_WORKOUT_ERTS_SMOOTHING] = enabled }
    }

    suspend fun setSuppressAntMissingAdapterDialog(suppress: Boolean) {
        dataStore.edit { it[KEY_SUPPRESS_ANT_MISSING_ADAPTER_DIALOG] = suppress }
    }

    suspend fun updateAutoFollowUniqueRouteEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_AUTO_FOLLOW_UNIQUE_ROUTE_ENABLED] = enabled }
    }

    suspend fun updateTurnCueCountdownDistanceMeters(distanceMeters: Float) {
        dataStore.edit { PREF_TURN_CUE_COUNTDOWN_DISTANCE.write(it, distanceMeters) }
    }

    val radarOverlayModeFlow: Flow<RadarOverlayMode> =
        dataStore.data.map { TuningConfigCodec.resolveRadarOverlayMode(it) }

    val radarEdgeSideFlow: Flow<RadarEdgeSide> =
        dataStore.data.map { TuningConfigCodec.resolveRadarEdgeSide(it) }

    val radarSmartOverlayVehicleStyleFlow: Flow<RadarSmartOverlayVehicleStyle> =
        dataStore.data.map { TuningConfigCodec.resolveRadarSmartOverlayVehicleStyle(it) }

    suspend fun updateRadarSmartOverlayVehicleStyle(style: RadarSmartOverlayVehicleStyle) {
        editAndSync { it[KEY_RADAR_SMART_OVERLAY_VEHICLE_STYLE] = style.name }
    }

    suspend fun updateRadarOverlayMode(mode: RadarOverlayMode) {
        editAndSync { prefs ->
            prefs[KEY_RADAR_OVERLAY_MODE] = mode.name
            if (prefs[KEY_RADAR_EDGE_SIDE] == RadarEdgeSide.FULL_SCREEN.name) {
                prefs[KEY_RADAR_EDGE_SIDE] = TuningPreferencesDefaults.RADAR_EDGE_SIDE.name
            }
        }
    }

    suspend fun updateRadarEdgeSide(side: RadarEdgeSide) {
        editAndSync { prefs ->
            if (side == RadarEdgeSide.FULL_SCREEN) {
                prefs[KEY_RADAR_OVERLAY_MODE] = RadarOverlayMode.SMART_OVERLAY.name
                if (prefs[KEY_RADAR_EDGE_SIDE] == null ||
                    prefs[KEY_RADAR_EDGE_SIDE] == RadarEdgeSide.FULL_SCREEN.name
                ) {
                    prefs[KEY_RADAR_EDGE_SIDE] = TuningPreferencesDefaults.RADAR_EDGE_SIDE.name
                }
            } else {
                if (prefs[KEY_RADAR_OVERLAY_MODE] == null &&
                    prefs[KEY_RADAR_EDGE_SIDE] == RadarEdgeSide.FULL_SCREEN.name
                ) {
                    prefs[KEY_RADAR_OVERLAY_MODE] = RadarOverlayMode.SMART_OVERLAY.name
                }
                prefs[KEY_RADAR_EDGE_SIDE] = side.name
            }
        }
    }

    val radarAudioAlertModeFlow: Flow<RadarAudioAlertMode> = dataStore.data.map { prefs ->
        safeEnumValueOf(prefs[KEY_RADAR_AUDIO_ALERT_MODE], TuningPreferencesDefaults.RADAR_AUDIO_ALERT_MODE)
    }

    val radarAlertVolumeFlow: Flow<Int> = dataStore.data.map { PREF_RADAR_ALERT_VOLUME.read(it) }

    val radarSpeakerBoostFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_RADAR_SPEAKER_BOOST] ?: TuningPreferencesDefaults.RADAR_SPEAKER_BOOST
    }

    val radarAudioRouteFlow: Flow<RadarAudioRoute> = dataStore.data.map { prefs ->
        safeEnumValueOf(prefs[KEY_RADAR_AUDIO_ROUTE], TuningPreferencesDefaults.RADAR_AUDIO_ROUTE)
    }

    val radarHapticAlertFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_RADAR_HAPTIC_ALERT] ?: TuningPreferencesDefaults.RADAR_HAPTIC_ALERT
    }

    suspend fun updateRadarAudioAlertMode(mode: RadarAudioAlertMode) {
        dataStore.edit { it[KEY_RADAR_AUDIO_ALERT_MODE] = mode.name }
    }

    suspend fun updateRadarAlertVolume(volume: Int) {
        dataStore.edit { PREF_RADAR_ALERT_VOLUME.write(it, volume) }
    }

    suspend fun updateRadarSpeakerBoost(boost: Boolean) {
        dataStore.edit { it[KEY_RADAR_SPEAKER_BOOST] = boost }
    }

    suspend fun updateRadarAudioRoute(route: RadarAudioRoute) {
        dataStore.edit { it[KEY_RADAR_AUDIO_ROUTE] = route.name }
    }

    suspend fun updateRadarHapticAlert(haptic: Boolean) {
        dataStore.edit { it[KEY_RADAR_HAPTIC_ALERT] = haptic }
    }

    val radarLightDefaultModeFlow: Flow<RadarLightMode> = dataStore.data.map { resolveRadarLightDefaultMode(it) }

    val radarLightAutoModeFlow: Flow<Boolean> = dataStore.data.map { resolveRadarLightAutoMode(it) }

    val radarLightControlModeFlow: Flow<RadarLightControlMode> =
        dataStore.data.map { resolveRadarLightControlMode(it) }

    val radarAutoLightControlFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        resolveRadarLightControlMode(prefs) == RadarLightControlMode.FIXED_WORKOUT_MODE
    }

    val radarSmartLightAutomationFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        resolveRadarLightControlMode(prefs) == RadarLightControlMode.SMART_AUTOMATION
    }

    suspend fun updateRadarLightDefaultMode(mode: RadarLightMode) {
        editAndSync { it[KEY_RADAR_LIGHT_DEFAULT_MODE] = mode.name }
    }

    suspend fun updateRadarLightAutoMode(autoMode: Boolean) {
        editAndSync { prefs ->
            prefs[KEY_RADAR_LIGHT_CONTROL_MODE] = if (autoMode) {
                RadarLightControlMode.SMART_AUTOMATION.name
            } else {
                RadarLightControlMode.FIXED_WORKOUT_MODE.name
            }
        }
    }

    suspend fun updateRadarLightSelection(isAuto: Boolean, mode: RadarLightMode? = null) {
        editAndSync { prefs ->
            if (mode != null) {
                prefs[KEY_RADAR_LIGHT_DEFAULT_MODE] = mode.name
            }
            prefs[KEY_RADAR_LIGHT_CONTROL_MODE] = if (isAuto) {
                RadarLightControlMode.SMART_AUTOMATION.name
            } else {
                RadarLightControlMode.FIXED_WORKOUT_MODE.name
            }
        }
    }

    suspend fun updateRadarHardwareThreatFlashPolicy(inOff: Boolean, inAuto: Boolean, inFixed: Boolean) {
        editAndSync { prefs ->
            prefs[KEY_RADAR_HW_THREAT_FLASH_IN_OFF] = inOff
            prefs[KEY_RADAR_HW_THREAT_FLASH_IN_AUTO] = inAuto
            prefs[KEY_RADAR_HW_THREAT_FLASH_IN_FIXED] = inFixed
        }
    }

    suspend fun updateRadarLightAndThreatFlashConfig(
        isAuto: Boolean?,
        mode: RadarLightMode?,
        inOff: Boolean?,
        inAuto: Boolean?,
        inFixed: Boolean?
    ) {
        editAndSync { prefs ->
            if (mode != null) prefs[KEY_RADAR_LIGHT_DEFAULT_MODE] = mode.name
            if (isAuto != null) {
                prefs[KEY_RADAR_LIGHT_CONTROL_MODE] = if (isAuto) {
                    RadarLightControlMode.SMART_AUTOMATION.name
                } else {
                    RadarLightControlMode.FIXED_WORKOUT_MODE.name
                }
            }
            if (inOff != null) prefs[KEY_RADAR_HW_THREAT_FLASH_IN_OFF] = inOff
            if (inAuto != null) prefs[KEY_RADAR_HW_THREAT_FLASH_IN_AUTO] = inAuto
            if (inFixed != null) prefs[KEY_RADAR_HW_THREAT_FLASH_IN_FIXED] = inFixed
        }
    }

    suspend fun updateRadarLightControlMode(mode: RadarLightControlMode) {
        editAndSync { it[KEY_RADAR_LIGHT_CONTROL_MODE] = mode.name }
    }

    suspend fun updateRadarAutoLightControl(enabled: Boolean) {
        editAndSync { prefs ->
            prefs[KEY_RADAR_LIGHT_CONTROL_MODE] = if (enabled) {
                RadarLightControlMode.FIXED_WORKOUT_MODE.name
            } else {
                RadarLightControlMode.MANUAL.name
            }
        }
    }

    suspend fun updateRadarSmartLightAutomation(enabled: Boolean) {
        editAndSync { prefs ->
            prefs[KEY_RADAR_LIGHT_CONTROL_MODE] = if (enabled) {
                RadarLightControlMode.SMART_AUTOMATION.name
            } else {
                val current = resolveRadarLightControlMode(prefs)
                if (current == RadarLightControlMode.FIXED_WORKOUT_MODE) {
                    RadarLightControlMode.FIXED_WORKOUT_MODE.name
                } else {
                    RadarLightControlMode.MANUAL.name
                }
            }
        }
    }

    val radarBrakeLightEnabledFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_RADAR_BRAKE_LIGHT_ENABLED] ?: TuningPreferencesDefaults.RADAR_BRAKE_LIGHT_ENABLED
    }

    suspend fun updateRadarBrakeLightEnabled(enabled: Boolean) {
        editAndSync { it[KEY_RADAR_BRAKE_LIGHT_ENABLED] = enabled }
    }

    val radarPelotonAudioSyncFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_RADAR_PELOTON_AUDIO_SYNC] ?: TuningPreferencesDefaults.RADAR_PELOTON_AUDIO_SYNC
    }

    val radarSmartUrbanMuteFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_RADAR_SMART_URBAN_MUTE] ?: TuningPreferencesDefaults.RADAR_SMART_URBAN_MUTE
    }

    suspend fun updateRadarPelotonAudioSync(enabled: Boolean) {
        dataStore.edit { it[KEY_RADAR_PELOTON_AUDIO_SYNC] = enabled }
    }

    suspend fun updateRadarSmartUrbanMute(enabled: Boolean) {
        dataStore.edit { it[KEY_RADAR_SMART_URBAN_MUTE] = enabled }
    }

    val radarSpatialAudioEnabledFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_RADAR_SPATIAL_AUDIO_ENABLED] ?: TuningPreferencesDefaults.RADAR_SPATIAL_AUDIO_ENABLED
    }

    val radarSpeedPitchModulationFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_RADAR_SPEED_PITCH_MODULATION] ?: TuningPreferencesDefaults.RADAR_SPEED_PITCH_MODULATION
    }

    val radarTrafficOrientationFlow: Flow<RadarTrafficOrientation> = dataStore.data.map { prefs ->
        safeEnumValueOf(prefs[KEY_RADAR_TRAFFIC_ORIENTATION], TuningPreferencesDefaults.RADAR_TRAFFIC_ORIENTATION)
    }

    val radarLaneChangeTickEnabledFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_RADAR_LANE_CHANGE_TICK_ENABLED] ?: TuningPreferencesDefaults.RADAR_LANE_CHANGE_TICK_ENABLED
    }

    val radarClosePassThresholdFlow: Flow<Float> = dataStore.data.map { prefs ->
        prefs[KEY_RADAR_CLOSE_PASS_THRESHOLD] ?: TuningPreferencesDefaults.RADAR_CLOSE_PASS_THRESHOLD_M
    }

    suspend fun updateRadarSpatialAudioEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_RADAR_SPATIAL_AUDIO_ENABLED] = enabled }
    }

    suspend fun updateRadarSpeedPitchModulation(enabled: Boolean) {
        dataStore.edit { it[KEY_RADAR_SPEED_PITCH_MODULATION] = enabled }
    }

    suspend fun updateRadarTrafficOrientation(orientation: RadarTrafficOrientation) {
        dataStore.edit { it[KEY_RADAR_TRAFFIC_ORIENTATION] = orientation.name }
    }

    suspend fun updateRadarLaneChangeTickEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_RADAR_LANE_CHANGE_TICK_ENABLED] = enabled }
    }

    suspend fun updateRadarClosePassThreshold(thresholdM: Float) {
        dataStore.edit { it[KEY_RADAR_CLOSE_PASS_THRESHOLD] = thresholdM }
    }

    val defaultPoolLengthMetersFlow: Flow<Float> = dataStore.data.map { PREF_DEFAULT_POOL_LENGTH_METERS.read(it) }

    val defaultPoolLengthUnitFlow: Flow<PoolLengthUnit> = dataStore.data.map { prefs ->
        safeEnumValueOf(prefs[KEY_DEFAULT_POOL_LENGTH_UNIT], TuningPreferencesDefaults.DEFAULT_POOL_LENGTH_UNIT)
    }

    suspend fun updateDefaultPoolLength(lengthMeters: Float, unit: PoolLengthUnit) {
        dataStore.edit { prefs ->
            PREF_DEFAULT_POOL_LENGTH_METERS.write(prefs, lengthMeters)
            prefs[KEY_DEFAULT_POOL_LENGTH_UNIT] = unit.name
        }
    }

    val hasSeenStopTrackingHintFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_HAS_SEEN_STOP_TRACKING_HINT] ?: TuningPreferencesDefaults.DEFAULT_HAS_SEEN_STOP_TRACKING_HINT
    }

    suspend fun setHasSeenStopTrackingHint(seen: Boolean) {
        dataStore.edit { it[KEY_HAS_SEEN_STOP_TRACKING_HINT] = seen }
    }

    val hasCompletedPermissionOnboardingFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_HAS_COMPLETED_PERMISSION_ONBOARDING]
            ?: TuningPreferencesDefaults.DEFAULT_HAS_COMPLETED_PERMISSION_ONBOARDING
    }

    suspend fun setHasCompletedPermissionOnboarding(completed: Boolean) {
        dataStore.edit { it[KEY_HAS_COMPLETED_PERMISSION_ONBOARDING] = completed }
    }

    val hasDismissedBackgroundReliabilityPromptFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_HAS_DISMISSED_BACKGROUND_RELIABILITY_PROMPT]
            ?: TuningPreferencesDefaults.DEFAULT_HAS_DISMISSED_BACKGROUND_RELIABILITY_PROMPT
    }

    suspend fun setHasDismissedBackgroundReliabilityPrompt(dismissed: Boolean) {
        dataStore.edit { it[KEY_HAS_DISMISSED_BACKGROUND_RELIABILITY_PROMPT] = dismissed }
    }

    suspend fun updateStartInAutoPauseEnabled(enabled: Boolean) {
        editAndSync { it[KEY_START_IN_AUTO_PAUSE_ENABLED] = enabled }
    }

    suspend fun updateAutoPauseBikeEnabled(enabled: Boolean) {
        editAndSync { it[KEY_AUTO_PAUSE_BIKE_ENABLED] = enabled }
    }

    suspend fun updateAutoPauseRunEnabled(enabled: Boolean) {
        editAndSync { it[KEY_AUTO_PAUSE_RUN_ENABLED] = enabled }
    }

    suspend fun updateAutoPauseOtherEnabled(enabled: Boolean) {
        editAndSync { it[KEY_AUTO_PAUSE_OTHER_ENABLED] = enabled }
    }

    suspend fun updateAutoPauseSpeedThresholdKmh(thresholdKmh: Float) {
        editAndSync { PREF_AUTO_PAUSE_SPEED_THRESHOLD_KMH.write(it, thresholdKmh) }
    }

    suspend fun updateAutoPauseDebounceSec(debounceSec: Int) {
        editAndSync { PREF_AUTO_PAUSE_DEBOUNCE_SEC.write(it, debounceSec) }
    }

    suspend fun updateAutoPauseBikeSpeedThreshold(threshold: Int) {
        val clamped = PREF_AUTO_PAUSE_BIKE_SPEED_THRESHOLD.clamp(threshold)
        editAndSync { prefs ->
            prefs[KEY_AUTO_PAUSE_BIKE_SPEED_THRESHOLD] = clamped
            prefs[KEY_AUTO_PAUSE_SPEED_THRESHOLD_KMH] = clamped.toFloat()
        }
    }

    suspend fun updateAutoPauseBikeDebounceSec(debounceSec: Int) {
        val clamped = PREF_AUTO_PAUSE_BIKE_DEBOUNCE_SEC.clamp(debounceSec)
        editAndSync { prefs ->
            prefs[KEY_AUTO_PAUSE_BIKE_DEBOUNCE_SEC] = clamped
            prefs[KEY_AUTO_PAUSE_DEBOUNCE_SEC] = clamped
        }
    }

    suspend fun updateAutoPauseBikeResumeDebounceSec(debounceSec: Int) {
        editAndSync { PREF_AUTO_PAUSE_BIKE_RESUME_DEBOUNCE_SEC.write(it, debounceSec) }
    }

    suspend fun updateAutoPauseRunSpeedThreshold(threshold: Int) {
        editAndSync { PREF_AUTO_PAUSE_RUN_SPEED_THRESHOLD.write(it, threshold) }
    }

    suspend fun updateAutoPauseRunDebounceSec(debounceSec: Int) {
        editAndSync { PREF_AUTO_PAUSE_RUN_DEBOUNCE_SEC.write(it, debounceSec) }
    }

    suspend fun updateAutoPauseRunResumeDebounceSec(debounceSec: Int) {
        editAndSync { PREF_AUTO_PAUSE_RUN_RESUME_DEBOUNCE_SEC.write(it, debounceSec) }
    }

    suspend fun updateAutoPauseOtherSpeedThreshold(threshold: Int) {
        editAndSync { PREF_AUTO_PAUSE_OTHER_SPEED_THRESHOLD.write(it, threshold) }
    }

    suspend fun updateAutoPauseOtherDebounceSec(debounceSec: Int) {
        editAndSync { PREF_AUTO_PAUSE_OTHER_DEBOUNCE_SEC.write(it, debounceSec) }
    }

    suspend fun updateAutoPauseOtherResumeDebounceSec(debounceSec: Int) {
        editAndSync { PREF_AUTO_PAUSE_OTHER_RESUME_DEBOUNCE_SEC.write(it, debounceSec) }
    }

    suspend fun resetAutoPausePreferences(sportType: BSportType? = null) {
        editAndSync { prefs ->
            when (sportType) {
                BSportType.BIKE -> removeBikeAutoPauseKeys(prefs)
                BSportType.RUN -> removeRunAutoPauseKeys(prefs)
                BSportType.UNKNOWN, BSportType.CONFLICT -> removeOtherAutoPauseKeys(prefs)
                null -> {
                    prefs.remove(KEY_START_IN_AUTO_PAUSE_ENABLED)
                    removeBikeAutoPauseKeys(prefs)
                    removeRunAutoPauseKeys(prefs)
                    removeOtherAutoPauseKeys(prefs)
                }
            }
        }
    }

    private fun removeBikeAutoPauseKeys(prefs: MutablePreferences) {
        prefs.remove(KEY_AUTO_PAUSE_BIKE_ENABLED)
        prefs.remove(KEY_AUTO_PAUSE_BIKE_SPEED_THRESHOLD)
        prefs.remove(KEY_AUTO_PAUSE_BIKE_DEBOUNCE_SEC)
        prefs.remove(KEY_AUTO_PAUSE_BIKE_RESUME_DEBOUNCE_SEC)
        prefs.remove(KEY_AUTO_PAUSE_SPEED_THRESHOLD_KMH)
        prefs.remove(KEY_AUTO_PAUSE_DEBOUNCE_SEC)
    }

    private fun removeRunAutoPauseKeys(prefs: MutablePreferences) {
        prefs.remove(KEY_AUTO_PAUSE_RUN_ENABLED)
        prefs.remove(KEY_AUTO_PAUSE_RUN_SPEED_THRESHOLD)
        prefs.remove(KEY_AUTO_PAUSE_RUN_DEBOUNCE_SEC)
        prefs.remove(KEY_AUTO_PAUSE_RUN_RESUME_DEBOUNCE_SEC)
    }

    private fun removeOtherAutoPauseKeys(prefs: MutablePreferences) {
        prefs.remove(KEY_AUTO_PAUSE_OTHER_ENABLED)
        prefs.remove(KEY_AUTO_PAUSE_OTHER_SPEED_THRESHOLD)
        prefs.remove(KEY_AUTO_PAUSE_OTHER_DEBOUNCE_SEC)
        prefs.remove(KEY_AUTO_PAUSE_OTHER_RESUME_DEBOUNCE_SEC)
    }

    suspend fun resetToDefaults() {
        editAndSync { prefs ->
            ALL_KEYS.forEach { prefs.remove(it) }
            LEGACY_RADAR_LIGHT_KEYS.forEach { prefs.remove(it) }
            prefs.remove(LEGACY_KEY_RADAR_CLEAR_MODE)
            prefs.remove(LEGACY_KEY_RADAR_FULL_SCREEN_MARKER_STYLE)
            purgeLegacyMapCameraKeys(prefs)
        }
    }
}
