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
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import com.atrainingtracker.banalservice.ui.devices.devicelist.DeviceSortOrder
import com.atrainingtracker.trainingtracker.database.MmpPrReferenceWindow
import com.atrainingtracker.trainingtracker.monetization.GarageLeague
import com.atrainingtracker.trainingtracker.monetization.GarageNudgeCooldownState
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.monetization.SupporterTierOverride
import com.atrainingtracker.trainingtracker.zones.ValidationResult
import com.atrainingtracker.trainingtracker.zones.ZoneCalculationMath
import com.atrainingtracker.trainingtracker.zones.ZoneValidator
import com.atrainingtracker.util.safeEnumValueOfOrNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val HR_ZONE_COUNT = 5
private const val HR_BOUNDARY_COUNT = 4
private const val PWR_ZONE_COUNT = 7
private const val PWR_BOUNDARY_COUNT = 6
private const val ZONE_INDEX_3 = 3
private const val ZONE_INDEX_4 = 4
private const val ZONE_INDEX_5 = 5
private const val ZONE_INDEX_6 = 6
private const val IDX_ZONE4 = 3
private const val IDX_ZONE5 = 4
private const val IDX_ZONE6 = 5

private val Context.backingDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "user_settings",
    scope = safeDataStoreScope(Dispatchers.IO, "SettingsDataStore"),
    produceMigrations = { context ->
        listOf(
            TuningPreferencesDataStore.createPreferencesMigration(context),
            SettingsDataStore.createLegacyMaintenanceFlagsMigration(context)
        )
    }
)

val Context.dataStore: DataStore<Preferences>
    get() = resolveSafePreferencesDataStore(applicationContext ?: this) { it.backingDataStore }

class SettingsDataStore private constructor(
    context: Context,
    private val dataStore: DataStore<Preferences> = (context.applicationContext ?: context).dataStore,
    private val appScope: CoroutineScope = safeDataStoreScope(Dispatchers.Default, "SettingsDataStore")
) {
    private val context: Context = context.applicationContext ?: context

    enum class ZoneType(val id: Int, val zoneCount: Int, val boundaryCount: Int) {
        HR_RUN(0, HR_ZONE_COUNT, HR_BOUNDARY_COUNT),
        HR_BIKE(1, HR_ZONE_COUNT, HR_BOUNDARY_COUNT),
        PWR_BIKE(2, PWR_ZONE_COUNT, PWR_BOUNDARY_COUNT);

        companion object {
            fun fromId(id: Int): ZoneType = entries.find { it.id == id } ?: HR_RUN
        }
    }

    enum class Zone(val index: Int) {
        ZONE_1(1),
        ZONE_2(2),
        ZONE_3(ZONE_INDEX_3),
        ZONE_4(ZONE_INDEX_4),
        ZONE_5(ZONE_INDEX_5),
        ZONE_6(ZONE_INDEX_6)
    }

    companion object : SettingsPreferencesKeys() {
        const val CURRENT_ZONE_CALC_VERSION = 1
        const val DEFAULT_ATHLETE_WEIGHT_KG = 0.0f
        const val MIN_ATHLETE_WEIGHT_KG = 30.0f
        const val MAX_ATHLETE_WEIGHT_KG = 300.0f
        const val MIN_ATHLETE_WEIGHT_LBS = 66.0f
        const val MAX_ATHLETE_WEIGHT_LBS = 660.0f
        const val LBS_PER_KG = 2.20462262185f
        const val DEFAULT_CYCLING_FTP = 270
        const val DEFAULT_HR_MAX = 185
        const val DEFAULT_HR_REST = 55
        const val MIN_CP_WATTS = 50
        const val MAX_CP_WATTS = 1000
        const val MIN_W_PRIME_KJ = 5.0f
        const val MAX_W_PRIME_KJ = 60.0f
        const val DEFAULT_W_PRIME_KJ = 20.0f

        @Volatile
        private var INSTANCE: SettingsDataStore? = null

        @JvmStatic
        fun getInstance(context: Context): SettingsDataStore {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: SettingsDataStore(context.applicationContext ?: context).also {
                    INSTANCE = it
                }
            }
        }

        @VisibleForTesting
        internal fun createForTesting(
            context: Context,
            dataStore: DataStore<Preferences> = (context.applicationContext ?: context).dataStore,
            testScope: CoroutineScope = safeDataStoreScope(Dispatchers.Default, "SettingsDataStore")
        ): SettingsDataStore = SettingsDataStore(context.applicationContext ?: context, dataStore, testScope)

        @VisibleForTesting
        fun setInstanceForTesting(instance: SettingsDataStore?) {
            synchronized(this) {
                INSTANCE = instance
            }
        }

        @VisibleForTesting
        fun createLegacyMaintenanceFlagsMigration(
            context: Context? = null,
            sharedPreferencesProvider: (() -> SharedPreferences?)? = null
        ): DataMigration<Preferences> =
            SettingsDataStoreCodec.createLegacyMaintenanceFlagsMigration(context, sharedPreferencesProvider)
    }

    fun getDefaultValue(zoneType: ZoneType, zone: Zone): Int = when (zoneType) {
        ZoneType.HR_RUN -> DEFAULT_HR_RUN_ZONES.getOrElse(zone.index - 1) { 0 }
        ZoneType.HR_BIKE -> DEFAULT_HR_BIKE_ZONES.getOrElse(zone.index - 1) { 0 }
        ZoneType.PWR_BIKE -> DEFAULT_PWR_BIKE_ZONES.getOrElse(zone.index - 1) { 0 }
    }

    fun calculateProportionalPowerDefaults(z4Max: Int): Pair<Int, Int> =
        SettingsDataStoreCodec.calculateProportionalPowerDefaults(z4Max)

    fun validatePowerZones(z1: Int, z2: Int, z3: Int, z4: Int, z5: Int, z6: Int): Boolean =
        SettingsDataStoreCodec.validatePowerZones(z1, z2, z3, z4, z5, z6)

    private fun isProportionalPowerFallbackEligible(
        zoneType: ZoneType,
        zone: Zone,
        prefs: Preferences
    ): Boolean {
        val isUpperPowerZone = zoneType == ZoneType.PWR_BIKE && (zone == Zone.ZONE_5 || zone == Zone.ZONE_6)
        return isUpperPowerZone && prefs.contains(PWR_BIKE_ZONE4_MAX)
    }

    fun getZoneMaxFlow(zoneType: ZoneType, zone: Zone): Flow<Int> {
        val key = SettingsDataStoreCodec.getKey(zoneType, zone)
        val defaultVal = getDefaultValue(zoneType, zone)
        return dataStore.data.map { prefs ->
            val stored = key?.let { prefs[it] }
            when {
                key == null -> defaultVal
                stored != null -> stored
                isProportionalPowerFallbackEligible(zoneType, zone, prefs) -> {
                    val z4Max = prefs[PWR_BIKE_ZONE4_MAX] ?: DEFAULT_PWR_BIKE_ZONES[IDX_ZONE4]
                    val (propZ5, propZ6) = calculateProportionalPowerDefaults(z4Max)
                    if (zone == Zone.ZONE_5) propZ5 else propZ6
                }
                else -> defaultVal
            }
        }
    }

    fun getZone1MaxFlow(zoneType: ZoneType) = getZoneMaxFlow(zoneType, Zone.ZONE_1)
    fun getZone2MaxFlow(zoneType: ZoneType) = getZoneMaxFlow(zoneType, Zone.ZONE_2)
    fun getZone3MaxFlow(zoneType: ZoneType) = getZoneMaxFlow(zoneType, Zone.ZONE_3)
    fun getZone4MaxFlow(zoneType: ZoneType) = getZoneMaxFlow(zoneType, Zone.ZONE_4)
    fun getZone5MaxFlow(zoneType: ZoneType) = getZoneMaxFlow(zoneType, Zone.ZONE_5)
    fun getZone6MaxFlow(zoneType: ZoneType) = getZoneMaxFlow(zoneType, Zone.ZONE_6)

    fun getCustomizedKey(zoneType: ZoneType): Preferences.Key<Boolean> = when (zoneType) {
        ZoneType.HR_RUN -> KEY_HR_RUN_ZONES_CUSTOMIZED
        ZoneType.HR_BIKE -> KEY_HR_BIKE_ZONES_CUSTOMIZED
        ZoneType.PWR_BIKE -> KEY_PWR_BIKE_ZONES_CUSTOMIZED
    }

    val ftpFlow: Flow<Int?> = dataStore.data.map { it[KEY_CYCLING_FTP]?.takeIf { v -> v > 0 } }
    val ftpUpdatedAtFlow: Flow<Long?> = dataStore.data.map { it[KEY_CYCLING_FTP_UPDATED_AT]?.takeIf { v -> v > 0L } }
    val hrMaxFlow: Flow<Int?> = dataStore.data.map { SettingsDataStoreCodec.resolveEffectiveHrMax(it) }
    val legacyHrMaxRawFlow: Flow<Int?> = dataStore.data.map { it[KEY_HR_MAX]?.takeIf { v -> v > 0 } }
    val hrMaxRunFlow: Flow<Int?> = dataStore.data.map { it[KEY_HR_MAX_RUN]?.takeIf { v -> v > 0 } }
    val hrMaxBikeFlow: Flow<Int?> = dataStore.data.map { it[KEY_HR_MAX_BIKE]?.takeIf { v -> v > 0 } }
    val lthrRunFlow: Flow<Int?> = dataStore.data.map { it[KEY_LTHR_RUN]?.takeIf { v -> v > 0 } }
    val lthrBikeFlow: Flow<Int?> = dataStore.data.map { it[KEY_LTHR_BIKE]?.takeIf { v -> v > 0 } }
    val lt1HrRunFlow: Flow<Int?> = dataStore.data.map { it[KEY_LT1_HR_RUN]?.takeIf { v -> v > 0 } }
    val lt1HrBikeFlow: Flow<Int?> = dataStore.data.map { it[KEY_LT1_HR_BIKE]?.takeIf { v -> v > 0 } }
    val lt1PwrBikeFlow: Flow<Int?> = dataStore.data.map { it[KEY_LT1_PWR_BIKE]?.takeIf { v -> v > 0 } }
    val hrRestFlow: Flow<Int?> = dataStore.data.map { it[KEY_HR_REST]?.takeIf { v -> v > 0 } }
    val hrCalcMethodFlow: Flow<String?> = dataStore.data.map { it[KEY_HR_CALC_METHOD] }

    fun isZoneCustomizedFlow(zoneType: ZoneType): Flow<Boolean> =
        dataStore.data.map { it[getCustomizedKey(zoneType)] ?: false }

    val zoneCalcVersionFlow: Flow<Int> = dataStore.data.map { it[KEY_ZONE_CALC_VERSION] ?: CURRENT_ZONE_CALC_VERSION }

    val athleteWeightKgFlow: Flow<Float> = dataStore.data.map { it[KEY_ATHLETE_WEIGHT_KG] ?: DEFAULT_ATHLETE_WEIGHT_KG }

    suspend fun setAthleteWeightKg(weightKg: Float) {
        dataStore.edit { prefs ->
            prefs[KEY_ATHLETE_WEIGHT_KG] = if (weightKg <= 0.0f) {
                DEFAULT_ATHLETE_WEIGHT_KG
            } else {
                weightKg.coerceIn(MIN_ATHLETE_WEIGHT_KG, MAX_ATHLETE_WEIGHT_KG)
            }
        }
    }

    val athleteMetricsSeededFlow: Flow<Boolean> = dataStore.data.map { it[KEY_ATHLETE_METRICS_SEEDED] ?: false }

    suspend fun setAthleteMetricsSeeded(seeded: Boolean) {
        dataStore.edit { it[KEY_ATHLETE_METRICS_SEEDED] = seeded }
    }

    val sportHrMaxSeededFlow: Flow<Boolean> = dataStore.data.map { it[KEY_SPORT_HR_MAX_SEEDED] ?: false }

    suspend fun setSportHrMaxSeeded(seeded: Boolean) {
        dataStore.edit { it[KEY_SPORT_HR_MAX_SEEDED] = seeded }
    }

    val zoneHistorySeededFlow: Flow<Boolean> = dataStore.data.map { it[KEY_ZONE_HISTORY_SEEDED] ?: false }

    suspend fun setZoneHistorySeeded(seeded: Boolean) {
        dataStore.edit { it[KEY_ZONE_HISTORY_SEEDED] = seeded }
    }

    private suspend fun setBoundedIntPref(key: Preferences.Key<Int>, value: Int?, minVal: Int, maxVal: Int) {
        dataStore.edit { prefs ->
            if (value == null || value <= 0) prefs.remove(key) else prefs[key] = value.coerceIn(minVal, maxVal)
        }
    }

    private suspend fun setSportHrMax(key: Preferences.Key<Int>, hrMax: Int?) {
        dataStore.edit { prefs ->
            if (hrMax == null || hrMax <= 0) {
                prefs.remove(key)
            } else {
                prefs[key] = hrMax.coerceIn(ZoneCalculationMath.MIN_HR_MAX, ZoneCalculationMath.MAX_HR_MAX)
            }
            val syncedMax = listOfNotNull(
                prefs[KEY_HR_MAX_RUN]?.takeIf { it > 0 },
                prefs[KEY_HR_MAX_BIKE]?.takeIf { it > 0 }
            ).maxOrNull()
            if (syncedMax != null) prefs[KEY_HR_MAX] = syncedMax else prefs.remove(KEY_HR_MAX)
        }
    }

    suspend fun setHrMaxRun(hrMax: Int?) = setSportHrMax(KEY_HR_MAX_RUN, hrMax)
    suspend fun setHrMaxBike(hrMax: Int?) = setSportHrMax(KEY_HR_MAX_BIKE, hrMax)
    suspend fun setLthrRun(lthr: Int?) =
        setBoundedIntPref(KEY_LTHR_RUN, lthr, ZoneCalculationMath.MIN_LTHR, ZoneCalculationMath.MAX_LTHR)
    suspend fun setLthrBike(lthr: Int?) =
        setBoundedIntPref(KEY_LTHR_BIKE, lthr, ZoneCalculationMath.MIN_LTHR, ZoneCalculationMath.MAX_LTHR)
    suspend fun setLt1HrRun(lt1: Int?) =
        setBoundedIntPref(KEY_LT1_HR_RUN, lt1, ZoneCalculationMath.MIN_LT1_HR, ZoneCalculationMath.MAX_LT1_HR)
    suspend fun setLt1HrBike(lt1: Int?) =
        setBoundedIntPref(KEY_LT1_HR_BIKE, lt1, ZoneCalculationMath.MIN_LT1_HR, ZoneCalculationMath.MAX_LT1_HR)
    suspend fun setLt1PwrBike(lt1: Int?) =
        setBoundedIntPref(KEY_LT1_PWR_BIKE, lt1, ZoneCalculationMath.MIN_LT1_PWR, ZoneCalculationMath.MAX_LT1_PWR)

    suspend fun setHrRest(hrRest: Int?) =
        setBoundedIntPref(KEY_HR_REST, hrRest, ZoneCalculationMath.MIN_HR_REST, ZoneCalculationMath.MAX_HR_REST)

    suspend fun setFtp(ftp: Int?, updatedAtMillis: Long = System.currentTimeMillis()) {
        dataStore.edit { prefs ->
            if (ftp == null || ftp <= 0) {
                prefs.remove(KEY_CYCLING_FTP)
                prefs.remove(KEY_CYCLING_FTP_UPDATED_AT)
            } else {
                prefs[KEY_CYCLING_FTP] = ftp.coerceIn(ZoneCalculationMath.MIN_FTP, ZoneCalculationMath.MAX_FTP)
                if (updatedAtMillis > 0L) {
                    prefs[KEY_CYCLING_FTP_UPDATED_AT] = updatedAtMillis
                }
            }
        }
    }

    val cpWattsFlow: Flow<Int?> = dataStore.data.map { it[KEY_CYCLING_CP_WATTS]?.takeIf { v -> v > 0 } }
    val wPrimeKjFlow: Flow<Float?> = dataStore.data.map { it[KEY_CYCLING_W_PRIME_KJ]?.takeIf { v -> v > 0.0f } }

    suspend fun setCpWatts(cpWatts: Int?) = setBoundedIntPref(KEY_CYCLING_CP_WATTS, cpWatts, MIN_CP_WATTS, MAX_CP_WATTS)

    suspend fun setWPrimeKj(wPrimeKj: Float?) {
        dataStore.edit { prefs ->
            if (wPrimeKj == null || wPrimeKj <= 0.0f) {
                prefs.remove(KEY_CYCLING_W_PRIME_KJ)
            } else {
                prefs[KEY_CYCLING_W_PRIME_KJ] = wPrimeKj.coerceIn(MIN_W_PRIME_KJ, MAX_W_PRIME_KJ)
            }
        }
    }

    val isHrZonesConfigured: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_IS_HR_ZONES_CONFIGURED] ?: run {
            val hrMax = SettingsDataStoreCodec.resolveEffectiveHrMax(prefs)
            val hrRunCustomized = prefs[KEY_HR_RUN_ZONES_CUSTOMIZED] ?: false
            val hrBikeCustomized = prefs[KEY_HR_BIKE_ZONES_CUSTOMIZED] ?: false
            (hrMax != null && hrMax > 0) || hrRunCustomized || hrBikeCustomized
        }
    }

    val isPwrZonesConfigured: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_IS_PWR_ZONES_CONFIGURED] ?: run {
            val ftp = prefs[KEY_CYCLING_FTP]
            val pwrCustomized = prefs[KEY_PWR_BIKE_ZONES_CUSTOMIZED] ?: false
            (ftp != null && ftp > 0) || pwrCustomized
        }
    }

    suspend fun setHrZonesConfigured(configured: Boolean) {
        dataStore.edit { it[KEY_IS_HR_ZONES_CONFIGURED] = configured }
    }

    suspend fun setPwrZonesConfigured(configured: Boolean) {
        dataStore.edit { it[KEY_IS_PWR_ZONES_CONFIGURED] = configured }
    }

    val isPioneerEarlyAdopter: Flow<Boolean> = dataStore.data.map { it[KEY_IS_PIONEER_EARLY_ADOPTER] ?: false }

    suspend fun setIsPioneerEarlyAdopter(isPioneer: Boolean) {
        dataStore.edit { it[KEY_IS_PIONEER_EARLY_ADOPTER] = isPioneer }
    }

    val pioneerSinceYear: Flow<Int?> = dataStore.data.map { it[KEY_PIONEER_SINCE_YEAR] }

    suspend fun setPioneerSinceYear(year: Int?) {
        dataStore.edit { prefs ->
            if (year != null) prefs[KEY_PIONEER_SINCE_YEAR] = year else prefs.remove(KEY_PIONEER_SINCE_YEAR)
        }
    }

    val supporterTier: Flow<SupporterTier> = dataStore.data.map { prefs ->
        safeEnumValueOfOrNull<SupporterTier>(prefs[KEY_SUPPORTER_TIER]) ?: SupporterTier.FREE
    }

    suspend fun setSupporterTier(tier: SupporterTier) {
        dataStore.edit { it[KEY_SUPPORTER_TIER] = tier.name }
    }

    val supporterTierOverride: Flow<SupporterTierOverride> = dataStore.data.map { prefs ->
        safeEnumValueOfOrNull<SupporterTierOverride>(prefs[KEY_SUPPORTER_TIER_OVERRIDE]) ?: SupporterTierOverride.AUTO
    }

    suspend fun setSupporterTierOverride(override: SupporterTierOverride) {
        dataStore.edit { it[KEY_SUPPORTER_TIER_OVERRIDE] = override.name }
    }

    val hardwareVote: Flow<String?> = dataStore.data.map { it[KEY_HARDWARE_VOTE] }

    suspend fun setHardwareVote(vote: String?) {
        dataStore.edit { prefs ->
            if (vote != null) prefs[KEY_HARDWARE_VOTE] = vote else prefs.remove(KEY_HARDWARE_VOTE)
        }
    }

    val hasShownFirstJubileePrompt: Flow<Boolean> =
        dataStore.data.map { it[KEY_HAS_SHOWN_FIRST_JUBILEE_PROMPT] ?: false }

    suspend fun setHasShownFirstJubileePrompt(hasShown: Boolean) {
        dataStore.edit { it[KEY_HAS_SHOWN_FIRST_JUBILEE_PROMPT] = hasShown }
    }

    val goldGarageNudgeState: Flow<GarageNudgeCooldownState> =
        dataStore.data.map { SettingsDataStoreCodec.readGarageNudgeState(it, GarageLeague.GOLD) }

    val diamondGarageNudgeState: Flow<GarageNudgeCooldownState> =
        dataStore.data.map { SettingsDataStoreCodec.readGarageNudgeState(it, GarageLeague.DIAMOND) }

    val hasShownGoldGarageNudge: Flow<Boolean> = dataStore.data.map { it[KEY_HAS_SHOWN_GOLD_GARAGE_NUDGE] ?: false }

    suspend fun setHasShownGoldGarageNudge(hasShown: Boolean = true) {
        dataStore.edit { it[KEY_HAS_SHOWN_GOLD_GARAGE_NUDGE] = hasShown }
    }

    val hasShownDiamondGarageNudge: Flow<Boolean> =
        dataStore.data.map { it[KEY_HAS_SHOWN_DIAMOND_GARAGE_NUDGE] ?: false }

    suspend fun setHasShownDiamondGarageNudge(hasShown: Boolean = true) {
        dataStore.edit { it[KEY_HAS_SHOWN_DIAMOND_GARAGE_NUDGE] = hasShown }
    }

    suspend fun recordGarageNudgeShown(league: GarageLeague, timestampMs: Long, workoutCount: Int) {
        val nudgeKeys = SettingsDataStoreCodec.nudgeKeysFor(league) ?: return
        dataStore.edit { prefs ->
            val currentCount = prefs[nudgeKeys.countKey] ?: 0
            val legacyCount = if (currentCount == 0 && (prefs[nudgeKeys.legacyKey] == true)) 1 else currentCount
            prefs[nudgeKeys.legacyKey] = true
            prefs[nudgeKeys.countKey] = legacyCount + 1
            prefs[nudgeKeys.timestampKey] = timestampMs
            prefs[nudgeKeys.workoutCountKey] = workoutCount
        }
    }

    suspend fun seedLegacyGarageNudgeBaseline(league: GarageLeague, timestampMs: Long, workoutCount: Int) {
        val nudgeKeys = SettingsDataStoreCodec.nudgeKeysFor(league) ?: return
        dataStore.edit { prefs ->
            if ((prefs[nudgeKeys.countKey] ?: 0) == 0 && (prefs[nudgeKeys.legacyKey] == true)) {
                prefs[nudgeKeys.countKey] = 1
                prefs[nudgeKeys.timestampKey] = timestampMs
                prefs[nudgeKeys.workoutCountKey] = workoutCount
            }
        }
    }

    suspend fun resetGarageNudgeFlags() {
        dataStore.edit { prefs ->
            for (league in listOf(GarageLeague.GOLD, GarageLeague.DIAMOND)) {
                val nudgeKeys = SettingsDataStoreCodec.nudgeKeysFor(league) ?: continue
                prefs[nudgeKeys.legacyKey] = false
                prefs[nudgeKeys.countKey] = 0
                prefs[nudgeKeys.timestampKey] = 0L
                prefs[nudgeKeys.workoutCountKey] = 0
            }
        }
    }

    val isRadarV1OnlyOverrideEnabled: Flow<Boolean> = dataStore.data.map { it[KEY_RADAR_V1_ONLY_OVERRIDE] ?: false }

    suspend fun setRadarV1OnlyOverride(enabled: Boolean) {
        dataStore.edit { it[KEY_RADAR_V1_ONLY_OVERRIDE] = enabled }
    }

    val deviceSortOrderFlow: Flow<DeviceSortOrder> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { prefs ->
            safeEnumValueOfOrNull<DeviceSortOrder>(prefs[KEY_DEVICE_SORT_ORDER]) ?: DeviceSortOrder.ALPHABETICAL
        }

    suspend fun setDeviceSortOrder(order: DeviceSortOrder) {
        dataStore.edit { it[KEY_DEVICE_SORT_ORDER] = order.name }
    }

    val snapshotFlow: Flow<SettingsSnapshot> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { SettingsDataStoreCodec.mapSettingsSnapshot(it) }

    val snapshotStateFlow: StateFlow<SettingsSnapshot> by lazy {
        snapshotFlow.stateIn(
            scope = appScope,
            started = SharingStarted.Eagerly,
            initialValue = SettingsSnapshot.DEFAULT
        )
    }

    fun getZoneMaxSync(zoneType: ZoneType, zoneIndex: Int): Int {
        val snapshot = snapshotStateFlow.value
        return when (zoneType) {
            ZoneType.HR_RUN -> snapshot.hrRunZoneMax.getOrElse(zoneIndex - 1) { 0 }
            ZoneType.HR_BIKE -> snapshot.hrBikeZoneMax.getOrElse(zoneIndex - 1) { 0 }
            ZoneType.PWR_BIKE -> snapshot.pwrBikeZoneMax.getOrElse(zoneIndex - 1) { 0 }
        }
    }

    fun getZoneDisplayOptionsSync(zoneType: ZoneType): ZoneDisplayOptions {
        val snapshot = snapshotStateFlow.value
        return when (zoneType) {
            ZoneType.HR_RUN -> snapshot.hrRunDisplayOptions
            ZoneType.HR_BIKE -> snapshot.hrBikeDisplayOptions
            ZoneType.PWR_BIKE -> snapshot.pwrBikeDisplayOptions
        }
    }

    fun getHrvZoneDisplayOptionsSync(): ZoneDisplayOptions = snapshotStateFlow.value.hrvDisplayOptions
    fun getWPrimeZoneDisplayOptionsSync(): ZoneDisplayOptions = snapshotStateFlow.value.wPrimeDisplayOptions
    fun getFtpSync(): Int? = snapshotStateFlow.value.ftp
    fun getAthleteWeightKgSync(): Float = snapshotStateFlow.value.athleteWeightKg
    fun getCpWattsSync(): Int? = snapshotStateFlow.value.cpWatts
    fun getWPrimeKjSync(): Float? = snapshotStateFlow.value.wPrimeKj
    fun getHrRestSync(): Int? = snapshotStateFlow.value.hrRest
    fun getHrMaxSync(): Int? = snapshotStateFlow.value.hrMax
    fun getHrMaxRunSync(): Int? = snapshotStateFlow.value.hrMaxRun
    fun getHrMaxBikeSync(): Int? = snapshotStateFlow.value.hrMaxBike
    fun getLthrRunSync(): Int? = snapshotStateFlow.value.lthrRun
    fun getLthrBikeSync(): Int? = snapshotStateFlow.value.lthrBike
    fun getLt1HrRunSync(): Int? = snapshotStateFlow.value.lt1HrRun
    fun getLt1HrBikeSync(): Int? = snapshotStateFlow.value.lt1HrBike
    fun getLt1PwrBikeSync(): Int? = snapshotStateFlow.value.lt1PwrBike
    fun isRadarV1OnlyOverrideEnabledSync(): Boolean = snapshotStateFlow.value.isRadarV1OnlyOverrideEnabled
    fun hasShownFirstJubileePromptSync(): Boolean = snapshotStateFlow.value.hasShownFirstJubileePrompt

    fun launchSetAthleteWeightKg(weightKg: Float) {
        appScope.launch { setAthleteWeightKg(weightKg) }
    }

    suspend fun saveHrZoneMax(zoneType: ZoneType, zone: Zone, value: Int) {
        val key = SettingsDataStoreCodec.getKey(zoneType, zone) ?: return
        val customizedKey = getCustomizedKey(zoneType)
        dataStore.edit { prefs ->
            prefs[key] = value
            prefs[customizedKey] = true
            if (zoneType == ZoneType.PWR_BIKE) {
                prefs[KEY_IS_PWR_ZONES_CONFIGURED] = true
            } else {
                prefs[KEY_IS_HR_ZONES_CONFIGURED] = true
            }
        }
    }

    suspend fun saveZoneProfile(profile: ZoneProfileState) {
        val customizedKey = getCustomizedKey(profile.type)
        dataStore.edit { prefs ->
            prefs[customizedKey] = true
            if (profile.type == ZoneType.PWR_BIKE) {
                prefs[KEY_IS_PWR_ZONES_CONFIGURED] = true
                prefs[PWR_BIKE_ZONE1_MAX] = profile.z1
                prefs[PWR_BIKE_ZONE2_MAX] = profile.z2
                prefs[PWR_BIKE_ZONE3_MAX] = profile.z3
                prefs[PWR_BIKE_ZONE4_MAX] = profile.z4
                prefs[PWR_BIKE_ZONE5_MAX] = profile.z5
                prefs[PWR_BIKE_ZONE6_MAX] = profile.z6
            } else {
                prefs[KEY_IS_HR_ZONES_CONFIGURED] = true
                val hrKeys = SettingsDataStoreCodec.getHrZoneKeys(profile.type)
                prefs[hrKeys[0]] = profile.z1
                prefs[hrKeys[1]] = profile.z2
                prefs[hrKeys[2]] = profile.z3
                prefs[hrKeys[IDX_ZONE4]] = profile.z4
            }
            val displayKeys = SettingsDataStoreCodec.getZoneDisplayKeys(profile.type)
            prefs[displayKeys.bgKey] = profile.displayOptions.showBackground
            prefs[displayKeys.leftBarKey] = profile.displayOptions.showLeftBar
            prefs[displayKeys.rightBarKey] = profile.displayOptions.showRightBar
            prefs[displayKeys.textColorKey] = profile.displayOptions.showTextColor
            prefs[displayKeys.gaugeKey] = profile.displayOptions.showGauge
            prefs[displayKeys.thresholdMarkersKey] = profile.displayOptions.showThresholdMarkers
        }
    }

    suspend fun applyLatestZoneBoundaries(zoneType: ZoneType, boundaries: List<Int>) {
        if (boundaries.size != zoneType.boundaryCount) return
        val customizedKey = getCustomizedKey(zoneType)
        dataStore.edit { prefs ->
            prefs[customizedKey] = true
            if (zoneType == ZoneType.PWR_BIKE) {
                prefs[KEY_IS_PWR_ZONES_CONFIGURED] = true
                prefs[PWR_BIKE_ZONE1_MAX] = boundaries[0]
                prefs[PWR_BIKE_ZONE2_MAX] = boundaries[1]
                prefs[PWR_BIKE_ZONE3_MAX] = boundaries[2]
                prefs[PWR_BIKE_ZONE4_MAX] = boundaries[IDX_ZONE4]
                prefs[PWR_BIKE_ZONE5_MAX] = boundaries[IDX_ZONE5]
                prefs[PWR_BIKE_ZONE6_MAX] = boundaries[IDX_ZONE6]
            } else {
                prefs[KEY_IS_HR_ZONES_CONFIGURED] = true
                val hrKeys = SettingsDataStoreCodec.getHrZoneKeys(zoneType)
                prefs[hrKeys[0]] = boundaries[0]
                prefs[hrKeys[1]] = boundaries[1]
                prefs[hrKeys[2]] = boundaries[2]
                prefs[hrKeys[IDX_ZONE4]] = boundaries[IDX_ZONE4]
            }
        }
    }

    suspend fun loadZoneProfile(type: ZoneType): ZoneProfileState {
        checkAndMigratePowerZones()
        return ZoneProfileState(
            type = type,
            z1 = getZone1MaxFlow(type).first(),
            z2 = getZone2MaxFlow(type).first(),
            z3 = getZone3MaxFlow(type).first(),
            z4 = getZone4MaxFlow(type).first(),
            z5 = if (type == ZoneType.PWR_BIKE) getZone5MaxFlow(type).first() else 0,
            z6 = if (type == ZoneType.PWR_BIKE) getZone6MaxFlow(type).first() else 0,
            displayOptions = getZoneDisplayOptionsFlow(type).first()
        )
    }

    suspend fun loadAllZoneProfiles(): List<ZoneProfileState> {
        checkAndMigratePowerZones()
        return listOf(ZoneType.HR_RUN, ZoneType.HR_BIKE, ZoneType.PWR_BIKE).map { loadZoneProfile(it) }
    }

    suspend fun saveCalculatedPowerZones(ftp: Int, cutoffs: List<Int>) {
        require(ZoneValidator.validateFtp(ftp) is ValidationResult.Valid) {
            "FTP must be between ${ZoneCalculationMath.MIN_FTP} and ${ZoneCalculationMath.MAX_FTP} W, received: $ftp"
        }
        ZoneValidator.validatePowerZoneStack(cutoffs)
        dataStore.edit { prefs ->
            prefs[KEY_CYCLING_FTP] = ftp
            prefs[KEY_CYCLING_FTP_UPDATED_AT] = System.currentTimeMillis()
            prefs[KEY_PWR_BIKE_ZONES_CUSTOMIZED] = false
            prefs[KEY_IS_PWR_ZONES_CONFIGURED] = true
            prefs[KEY_ZONE_CALC_VERSION] = CURRENT_ZONE_CALC_VERSION
            prefs[PWR_BIKE_ZONE1_MAX] = cutoffs[0]
            prefs[PWR_BIKE_ZONE2_MAX] = cutoffs[1]
            prefs[PWR_BIKE_ZONE3_MAX] = cutoffs[2]
            prefs[PWR_BIKE_ZONE4_MAX] = cutoffs[IDX_ZONE4]
            prefs[PWR_BIKE_ZONE5_MAX] = cutoffs[IDX_ZONE5]
            prefs[PWR_BIKE_ZONE6_MAX] = cutoffs[IDX_ZONE6]
        }
    }

    suspend fun saveCalculatedHeartRateZones(
        zoneType: ZoneType,
        hrMax: Int,
        hrRest: Int?,
        method: String,
        cutoffs: List<Int>
    ) {
        require(zoneType != ZoneType.PWR_BIKE) { "Heart rate calculation cannot be applied to PWR_BIKE profile" }
        require(ZoneValidator.validateHrBaselines(hrMax, hrRest) is ValidationResult.Valid) {
            "Invalid HR baselines: hrMax=$hrMax, hrRest=$hrRest"
        }
        ZoneValidator.validateHeartRateZoneStack(cutoffs)

        val customizedKey = getCustomizedKey(zoneType)
        val hrKeys = SettingsDataStoreCodec.getHrZoneKeys(zoneType)
        dataStore.edit { prefs ->
            val sportKey = if (zoneType == ZoneType.HR_RUN) KEY_HR_MAX_RUN else KEY_HR_MAX_BIKE
            prefs[sportKey] = hrMax
            val syncedMax = listOfNotNull(
                prefs[KEY_HR_MAX_RUN]?.takeIf { it > 0 },
                prefs[KEY_HR_MAX_BIKE]?.takeIf { it > 0 }
            ).maxOrNull() ?: hrMax
            prefs[KEY_HR_MAX] = syncedMax
            if (hrRest != null && hrRest > 0) {
                prefs[KEY_HR_REST] = hrRest
            }
            prefs[KEY_HR_CALC_METHOD] = method
            prefs[customizedKey] = false
            prefs[KEY_IS_HR_ZONES_CONFIGURED] = true
            prefs[KEY_ZONE_CALC_VERSION] = CURRENT_ZONE_CALC_VERSION
            prefs[hrKeys[0]] = cutoffs[0]
            prefs[hrKeys[1]] = cutoffs[1]
            prefs[hrKeys[2]] = cutoffs[2]
            prefs[hrKeys[IDX_ZONE4]] = cutoffs[IDX_ZONE4]
        }
    }

    suspend fun checkAndMigratePowerZones() {
        dataStore.edit { prefs ->
            if (!prefs.contains(PWR_BIKE_ZONE5_MAX) || !prefs.contains(PWR_BIKE_ZONE6_MAX)) {
                val z1 = prefs[PWR_BIKE_ZONE1_MAX] ?: DEFAULT_PWR_BIKE_ZONES[0]
                val z2 = prefs[PWR_BIKE_ZONE2_MAX] ?: DEFAULT_PWR_BIKE_ZONES[1]
                val z3 = prefs[PWR_BIKE_ZONE3_MAX] ?: DEFAULT_PWR_BIKE_ZONES[2]
                val z4 = prefs[PWR_BIKE_ZONE4_MAX] ?: DEFAULT_PWR_BIKE_ZONES[IDX_ZONE4]
                val (migratedZ5, migratedZ6) = calculateProportionalPowerDefaults(z4)
                if (validatePowerZones(z1, z2, z3, z4, migratedZ5, migratedZ6)) {
                    prefs[PWR_BIKE_ZONE5_MAX] = migratedZ5
                    prefs[PWR_BIKE_ZONE6_MAX] = migratedZ6
                } else {
                    prefs[PWR_BIKE_ZONE1_MAX] = DEFAULT_PWR_BIKE_ZONES[0]
                    prefs[PWR_BIKE_ZONE2_MAX] = DEFAULT_PWR_BIKE_ZONES[1]
                    prefs[PWR_BIKE_ZONE3_MAX] = DEFAULT_PWR_BIKE_ZONES[2]
                    prefs[PWR_BIKE_ZONE4_MAX] = DEFAULT_PWR_BIKE_ZONES[IDX_ZONE4]
                    prefs[PWR_BIKE_ZONE5_MAX] = DEFAULT_PWR_BIKE_ZONES[IDX_ZONE5]
                    prefs[PWR_BIKE_ZONE6_MAX] = DEFAULT_PWR_BIKE_ZONES[IDX_ZONE6]
                }
            }
        }
    }

    suspend fun resetToDefaults(zoneType: ZoneType) {
        dataStore.edit { prefs ->
            prefs[getCustomizedKey(zoneType)] = false
            if (zoneType == ZoneType.PWR_BIKE) {
                prefs[PWR_BIKE_ZONE1_MAX] = DEFAULT_PWR_BIKE_ZONES[0]
                prefs[PWR_BIKE_ZONE2_MAX] = DEFAULT_PWR_BIKE_ZONES[1]
                prefs[PWR_BIKE_ZONE3_MAX] = DEFAULT_PWR_BIKE_ZONES[2]
                prefs[PWR_BIKE_ZONE4_MAX] = DEFAULT_PWR_BIKE_ZONES[IDX_ZONE4]
                prefs[PWR_BIKE_ZONE5_MAX] = DEFAULT_PWR_BIKE_ZONES[IDX_ZONE5]
                prefs[PWR_BIKE_ZONE6_MAX] = DEFAULT_PWR_BIKE_ZONES[IDX_ZONE6]
            } else {
                val hrKeys = SettingsDataStoreCodec.getHrZoneKeys(zoneType)
                val defaults = if (zoneType == ZoneType.HR_BIKE) DEFAULT_HR_BIKE_ZONES else DEFAULT_HR_RUN_ZONES
                prefs[hrKeys[0]] = defaults[0]
                prefs[hrKeys[1]] = defaults[1]
                prefs[hrKeys[2]] = defaults[2]
                prefs[hrKeys[IDX_ZONE4]] = defaults[IDX_ZONE4]
            }
        }
    }

    fun getZoneDisplayOptionsFlow(zoneType: ZoneType): Flow<ZoneDisplayOptions> =
        dataStore.data.map { SettingsDataStoreCodec.readZoneDisplayOptions(it, zoneType) }

    suspend fun saveZoneDisplayOptions(zoneType: ZoneType, options: ZoneDisplayOptions) {
        val displayKeys = SettingsDataStoreCodec.getZoneDisplayKeys(zoneType)
        dataStore.edit { prefs ->
            prefs[displayKeys.bgKey] = options.showBackground
            prefs[displayKeys.leftBarKey] = options.showLeftBar
            prefs[displayKeys.rightBarKey] = options.showRightBar
            prefs[displayKeys.textColorKey] = options.showTextColor
            prefs[displayKeys.gaugeKey] = options.showGauge
            prefs[displayKeys.thresholdMarkersKey] = options.showThresholdMarkers
        }
    }

    val hrvZoneDisplayOptionsFlow: Flow<ZoneDisplayOptions> =
        dataStore.data.map { SettingsDataStoreCodec.readHrvDisplayOptions(it) }

    suspend fun saveHrvZoneDisplayOptions(options: ZoneDisplayOptions) {
        dataStore.edit { prefs ->
            prefs[HRV_DFA_A1_ZONE_SHOW_BACKGROUND] = options.showBackground
            prefs[HRV_DFA_A1_ZONE_SHOW_LEFT_BAR] = options.showLeftBar
            prefs[HRV_DFA_A1_ZONE_SHOW_RIGHT_BAR] = options.showRightBar
            prefs[HRV_DFA_A1_ZONE_SHOW_TEXT_COLOR] = options.showTextColor
            prefs[HRV_DFA_A1_ZONE_SHOW_GAUGE] = options.showGauge
        }
    }

    val wPrimeZoneDisplayOptionsFlow: Flow<ZoneDisplayOptions> =
        dataStore.data.map { SettingsDataStoreCodec.readWPrimeDisplayOptions(it) }

    suspend fun saveWPrimeZoneDisplayOptions(options: ZoneDisplayOptions) {
        dataStore.edit { prefs ->
            prefs[W_PRIME_ZONE_SHOW_BACKGROUND] = options.showBackground
            prefs[W_PRIME_ZONE_SHOW_LEFT_BAR] = options.showLeftBar
            prefs[W_PRIME_ZONE_SHOW_RIGHT_BAR] = options.showRightBar
            prefs[W_PRIME_ZONE_SHOW_TEXT_COLOR] = options.showTextColor
        }
    }

    /**
     * Atomically persists [ZoneDisplayOptions] across all 5 zone profiles in one DataStore edit (`REQ-UI-2783`).
     */
    suspend fun saveAllZoneDisplayOptions(
        hrRun: ZoneDisplayOptions,
        hrBike: ZoneDisplayOptions,
        pwrBike: ZoneDisplayOptions,
        hrv: ZoneDisplayOptions,
        wPrime: ZoneDisplayOptions = ZoneDisplayOptions(
            showBackground = pwrBike.showBackground,
            showLeftBar = pwrBike.showLeftBar,
            showRightBar = pwrBike.showRightBar,
            showTextColor = pwrBike.showTextColor
        )
    ) {
        dataStore.edit { prefs ->
            listOf(ZoneType.HR_RUN to hrRun, ZoneType.HR_BIKE to hrBike, ZoneType.PWR_BIKE to pwrBike)
                .forEach { (zoneType, options) ->
                    val displayKeys = SettingsDataStoreCodec.getZoneDisplayKeys(zoneType)
                    prefs[displayKeys.bgKey] = options.showBackground
                    prefs[displayKeys.leftBarKey] = options.showLeftBar
                    prefs[displayKeys.rightBarKey] = options.showRightBar
                    prefs[displayKeys.textColorKey] = options.showTextColor
                    prefs[displayKeys.gaugeKey] = options.showGauge
                    prefs[displayKeys.thresholdMarkersKey] = options.showThresholdMarkers
                }
            prefs[HRV_DFA_A1_ZONE_SHOW_BACKGROUND] = hrv.showBackground
            prefs[HRV_DFA_A1_ZONE_SHOW_LEFT_BAR] = hrv.showLeftBar
            prefs[HRV_DFA_A1_ZONE_SHOW_RIGHT_BAR] = hrv.showRightBar
            prefs[HRV_DFA_A1_ZONE_SHOW_TEXT_COLOR] = hrv.showTextColor
            prefs[HRV_DFA_A1_ZONE_SHOW_GAUGE] = hrv.showGauge
            prefs[W_PRIME_ZONE_SHOW_BACKGROUND] = wPrime.showBackground
            prefs[W_PRIME_ZONE_SHOW_LEFT_BAR] = wPrime.showLeftBar
            prefs[W_PRIME_ZONE_SHOW_RIGHT_BAR] = wPrime.showRightBar
            prefs[W_PRIME_ZONE_SHOW_TEXT_COLOR] = wPrime.showTextColor
        }
    }

    suspend fun isHistoricalPowerPeakBackfillCompleted(): Boolean =
        readBooleanFlag(KEY_HISTORICAL_POWER_PEAK_BACKFILL_V2)

    suspend fun setHistoricalPowerPeakBackfillCompleted(completed: Boolean) =
        writeBooleanFlag(KEY_HISTORICAL_POWER_PEAK_BACKFILL_V2, completed)

    val mmpDensityHeatmapEnabledFlow: Flow<Boolean> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { it[KEY_MMP_DENSITY_HEATMAP_ENABLED] ?: true }

    suspend fun setMmpDensityHeatmapEnabled(enabled: Boolean) =
        writeBooleanFlag(KEY_MMP_DENSITY_HEATMAP_ENABLED, enabled)

    val hrvTrendShowRestingHrFlow: Flow<Boolean> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { it[KEY_HRV_TREND_SHOW_RESTING_HR] ?: false }

    suspend fun setHrvTrendShowRestingHr(enabled: Boolean) =
        writeBooleanFlag(KEY_HRV_TREND_SHOW_RESTING_HR, enabled)

    val pmcShowChronic28dOverlayFlow: Flow<Boolean> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { it[KEY_PMC_SHOW_CHRONIC_28D_OVERLAY] ?: false }

    suspend fun setPmcShowChronic28dOverlay(enabled: Boolean) =
        writeBooleanFlag(KEY_PMC_SHOW_CHRONIC_28D_OVERLAY, enabled)

    val mmpPrReferenceWindowFlow: Flow<MmpPrReferenceWindow> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { MmpPrReferenceWindow.fromStoredName(it[KEY_MMP_PR_REFERENCE_WINDOW]) }

    suspend fun setMmpPrReferenceWindow(window: MmpPrReferenceWindow) {
        dataStore.edit { it[KEY_MMP_PR_REFERENCE_WINDOW] = window.name }
    }

    suspend fun isClimbsWorkoutBackfillV1Completed(): Boolean = readBooleanFlag(KEY_CLIMBS_WORKOUT_BACKFILL_V1)
    suspend fun setClimbsWorkoutBackfillV1Completed(completed: Boolean) =
        writeBooleanFlag(KEY_CLIMBS_WORKOUT_BACKFILL_V1, completed)

    suspend fun isClimbsWorkoutCleanupV2Completed(): Boolean = readBooleanFlag(KEY_CLIMBS_WORKOUT_CLEANUP_V2)
    suspend fun setClimbsWorkoutCleanupV2Completed(completed: Boolean) =
        writeBooleanFlag(KEY_CLIMBS_WORKOUT_CLEANUP_V2, completed)

    suspend fun isClimbsWorkoutDeduplicationV3Completed(): Boolean =
        readBooleanFlag(KEY_CLIMBS_WORKOUT_DEDUPLICATION_V3)

    suspend fun setClimbsWorkoutDeduplicationV3Completed(completed: Boolean) =
        writeBooleanFlag(KEY_CLIMBS_WORKOUT_DEDUPLICATION_V3, completed)

    suspend fun isPeriodSummariesDbDecommissionedCleaned(): Boolean =
        readBooleanFlag(KEY_PERIOD_SUMMARIES_DB_DECOMMISSIONED_CLEANED)

    suspend fun setPeriodSummariesDbDecommissionedCleaned(completed: Boolean) =
        writeBooleanFlag(KEY_PERIOD_SUMMARIES_DB_DECOMMISSIONED_CLEANED, completed)

    fun isPeriodSummariesDbDecommissionedCleanedBlocking(): Boolean =
        SettingsDataStoreCodec.readPeriodSummariesDecommissionedBlocking(this)

    fun setPeriodSummariesDbDecommissionedCleanedBlocking(completed: Boolean) =
        SettingsDataStoreCodec.writePeriodSummariesDecommissionedBlocking(this, completed)

    private suspend fun readBooleanFlag(key: Preferences.Key<Boolean>): Boolean =
        dataStore.data.catch { emit(emptyPreferences()) }.first()[key] ?: false

    private suspend fun writeBooleanFlag(key: Preferences.Key<Boolean>, value: Boolean) {
        dataStore.edit { it[key] = value }
    }
}
