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
import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.preference.PreferenceManager
import com.atrainingtracker.trainingtracker.monetization.GarageLeague
import com.atrainingtracker.trainingtracker.monetization.GarageNudgeCooldownState
import kotlin.math.round

private const val FTP_ESTIMATE_DIVISOR = 1.05
private const val ZONE5_FTP_MULTIPLIER = 1.20
private const val ZONE6_FTP_MULTIPLIER = 1.50
private const val MIN_ESTIMATED_FTP_WATTS = 50
private const val MIN_ZONE_GAP_WATTS = 10
private const val IDX_ZONE4 = 3
private const val IDX_ZONE5 = 4
private const val IDX_ZONE6 = 5

internal data class ZoneDisplayKeys(
    val bgKey: Preferences.Key<Boolean>,
    val leftBarKey: Preferences.Key<Boolean>,
    val rightBarKey: Preferences.Key<Boolean>,
    val textColorKey: Preferences.Key<Boolean>,
    val gaugeKey: Preferences.Key<Boolean>,
    val thresholdMarkersKey: Preferences.Key<Boolean>
)

internal data class GarageNudgeKeys(
    val legacyKey: Preferences.Key<Boolean>,
    val countKey: Preferences.Key<Int>,
    val timestampKey: Preferences.Key<Long>,
    val workoutCountKey: Preferences.Key<Int>
)

/**
 * Shared DataStore key declarations inherited by [SettingsDataStore.Companion] (`REQ-ARC-012.3`).
 */
@Suppress("VariableNaming")
open class SettingsPreferencesKeys {
    internal val DEFAULT_HR_RUN_ZONES = listOf(132, 145, 158, 171)
    internal val DEFAULT_HR_BIKE_ZONES = listOf(127, 140, 153, 166)
    internal val DEFAULT_PWR_BIKE_ZONES = listOf(149, 203, 243, 284, 324, 405)

    internal val HR_RUN_ZONE1_MAX = intPreferencesKey("hr_run_zone1_max")
    internal val HR_RUN_ZONE2_MAX = intPreferencesKey("hr_run_zone2_max")
    internal val HR_RUN_ZONE3_MAX = intPreferencesKey("hr_run_zone3_max")
    internal val HR_RUN_ZONE4_MAX = intPreferencesKey("hr_run_zone4_max")

    internal val HR_BIKE_ZONE1_MAX = intPreferencesKey("hr_bike_zone1_max")
    internal val HR_BIKE_ZONE2_MAX = intPreferencesKey("hr_bike_zone2_max")
    internal val HR_BIKE_ZONE3_MAX = intPreferencesKey("hr_bike_zone3_max")
    internal val HR_BIKE_ZONE4_MAX = intPreferencesKey("hr_bike_zone4_max")

    internal val PWR_BIKE_ZONE1_MAX = intPreferencesKey("pwr_bike_zone1_max")
    internal val PWR_BIKE_ZONE2_MAX = intPreferencesKey("pwr_bike_zone2_max")
    internal val PWR_BIKE_ZONE3_MAX = intPreferencesKey("pwr_bike_zone3_max")
    internal val PWR_BIKE_ZONE4_MAX = intPreferencesKey("pwr_bike_zone4_max")
    internal val PWR_BIKE_ZONE5_MAX = intPreferencesKey("pwr_bike_zone5_max")
    internal val PWR_BIKE_ZONE6_MAX = intPreferencesKey("pwr_bike_zone6_max")

    internal val HR_RUN_ZONE_SHOW_BACKGROUND = booleanPreferencesKey("hr_run_zone_show_background")
    internal val HR_RUN_ZONE_SHOW_LEFT_BAR = booleanPreferencesKey("hr_run_zone_show_left_bar")
    internal val HR_RUN_ZONE_SHOW_RIGHT_BAR = booleanPreferencesKey("hr_run_zone_show_right_bar")
    internal val HR_RUN_ZONE_SHOW_TEXT_COLOR = booleanPreferencesKey("hr_run_zone_show_text_color")
    internal val HR_RUN_ZONE_SHOW_GAUGE = booleanPreferencesKey("hr_run_zone_show_gauge")
    internal val HR_RUN_ZONE_SHOW_THRESHOLD_MARKERS = booleanPreferencesKey("hr_run_zone_show_threshold_markers")

    internal val HR_BIKE_ZONE_SHOW_BACKGROUND = booleanPreferencesKey("hr_bike_zone_show_background")
    internal val HR_BIKE_ZONE_SHOW_LEFT_BAR = booleanPreferencesKey("hr_bike_zone_show_left_bar")
    internal val HR_BIKE_ZONE_SHOW_RIGHT_BAR = booleanPreferencesKey("hr_bike_zone_show_right_bar")
    internal val HR_BIKE_ZONE_SHOW_TEXT_COLOR = booleanPreferencesKey("hr_bike_zone_show_text_color")
    internal val HR_BIKE_ZONE_SHOW_GAUGE = booleanPreferencesKey("hr_bike_zone_show_gauge")
    internal val HR_BIKE_ZONE_SHOW_THRESHOLD_MARKERS = booleanPreferencesKey("hr_bike_zone_show_threshold_markers")

    internal val PWR_BIKE_ZONE_SHOW_BACKGROUND = booleanPreferencesKey("pwr_bike_zone_show_background")
    internal val PWR_BIKE_ZONE_SHOW_LEFT_BAR = booleanPreferencesKey("pwr_bike_zone_show_left_bar")
    internal val PWR_BIKE_ZONE_SHOW_RIGHT_BAR = booleanPreferencesKey("pwr_bike_zone_show_right_bar")
    internal val PWR_BIKE_ZONE_SHOW_TEXT_COLOR = booleanPreferencesKey("pwr_bike_zone_show_text_color")
    internal val PWR_BIKE_ZONE_SHOW_GAUGE = booleanPreferencesKey("pwr_bike_zone_show_gauge")
    internal val PWR_BIKE_ZONE_SHOW_THRESHOLD_MARKERS = booleanPreferencesKey("pwr_bike_zone_show_threshold_markers")

    internal val HRV_DFA_A1_ZONE_SHOW_BACKGROUND = booleanPreferencesKey("hrv_dfa_a1_zone_show_background")
    internal val HRV_DFA_A1_ZONE_SHOW_LEFT_BAR = booleanPreferencesKey("hrv_dfa_a1_zone_show_left_bar")
    internal val HRV_DFA_A1_ZONE_SHOW_RIGHT_BAR = booleanPreferencesKey("hrv_dfa_a1_zone_show_right_bar")
    internal val HRV_DFA_A1_ZONE_SHOW_TEXT_COLOR = booleanPreferencesKey("hrv_dfa_a1_zone_show_text_color")
    internal val HRV_DFA_A1_ZONE_SHOW_GAUGE = booleanPreferencesKey("hrv_dfa_a1_zone_show_gauge")

    internal val W_PRIME_ZONE_SHOW_BACKGROUND = booleanPreferencesKey("w_prime_zone_show_background")
    internal val W_PRIME_ZONE_SHOW_LEFT_BAR = booleanPreferencesKey("w_prime_zone_show_left_bar")
    internal val W_PRIME_ZONE_SHOW_RIGHT_BAR = booleanPreferencesKey("w_prime_zone_show_right_bar")
    internal val W_PRIME_ZONE_SHOW_TEXT_COLOR = booleanPreferencesKey("w_prime_zone_show_text_color")

    val KEY_ZONE_CALC_VERSION = intPreferencesKey("zone_calc_version")
    val KEY_CYCLING_FTP = intPreferencesKey("cycling_ftp")
    val KEY_CYCLING_FTP_UPDATED_AT = longPreferencesKey("cycling_ftp_updated_at")
    val KEY_PWR_BIKE_ZONES_CUSTOMIZED = booleanPreferencesKey("pwr_bike_zones_customized")
    val KEY_HR_RUN_ZONES_CUSTOMIZED = booleanPreferencesKey("hr_run_zones_customized")
    val KEY_HR_BIKE_ZONES_CUSTOMIZED = booleanPreferencesKey("hr_bike_zones_customized")
    val KEY_HR_MAX = intPreferencesKey("hr_max")
    val KEY_HR_REST = intPreferencesKey("hr_rest")
    val KEY_HR_CALC_METHOD = stringPreferencesKey("hr_calc_method")
    val KEY_IS_HR_ZONES_CONFIGURED = booleanPreferencesKey("is_hr_zones_configured")
    val KEY_IS_PWR_ZONES_CONFIGURED = booleanPreferencesKey("is_pwr_zones_configured")
    val KEY_ZONE_HISTORY_SEEDED = booleanPreferencesKey("zone_history_seeded")

    val KEY_IS_PIONEER_EARLY_ADOPTER = booleanPreferencesKey("is_pioneer_early_adopter")
    val KEY_PIONEER_SINCE_YEAR = intPreferencesKey("pioneer_since_year")
    val KEY_SUPPORTER_TIER = stringPreferencesKey("supporter_tier")
    val KEY_SUPPORTER_TIER_OVERRIDE = stringPreferencesKey("supporter_tier_override")
    val KEY_HARDWARE_VOTE = stringPreferencesKey("hardware_vote")
    val KEY_HAS_SHOWN_FIRST_JUBILEE_PROMPT = booleanPreferencesKey("has_shown_first_jubilee_prompt")
    val KEY_HAS_SHOWN_GOLD_GARAGE_NUDGE = booleanPreferencesKey("has_shown_gold_garage_nudge")
    val KEY_HAS_SHOWN_DIAMOND_GARAGE_NUDGE = booleanPreferencesKey("has_shown_diamond_garage_nudge")
    val KEY_GOLD_GARAGE_NUDGE_COUNT = intPreferencesKey("gold_garage_nudge_count")
    val KEY_LAST_GOLD_GARAGE_NUDGE_TIMESTAMP_MS = longPreferencesKey("last_gold_garage_nudge_timestamp_ms")
    val KEY_LAST_GOLD_GARAGE_NUDGE_WORKOUT_COUNT = intPreferencesKey("last_gold_garage_nudge_workout_count")
    val KEY_DIAMOND_GARAGE_NUDGE_COUNT = intPreferencesKey("diamond_garage_nudge_count")
    val KEY_LAST_DIAMOND_GARAGE_NUDGE_TIMESTAMP_MS = longPreferencesKey("last_diamond_garage_nudge_timestamp_ms")
    val KEY_LAST_DIAMOND_GARAGE_NUDGE_WORKOUT_COUNT = intPreferencesKey("last_diamond_garage_nudge_workout_count")

    val KEY_RADAR_V1_ONLY_OVERRIDE = booleanPreferencesKey("radar_v1_only_override")
    val KEY_DEVICE_SORT_ORDER = stringPreferencesKey("device_sort_order")

    val KEY_ATHLETE_WEIGHT_KG = floatPreferencesKey("athlete_weight_kg")
    val KEY_ATHLETE_METRICS_SEEDED = booleanPreferencesKey("athlete_metrics_seeded")
    val KEY_SPORT_HR_MAX_SEEDED = booleanPreferencesKey("sport_hr_max_seeded")
    val KEY_HISTORICAL_POWER_PEAK_BACKFILL_V1 = booleanPreferencesKey("historical_power_peak_backfill_v1")
    val KEY_HISTORICAL_POWER_PEAK_BACKFILL_V2 = booleanPreferencesKey("historical_power_peak_backfill_v2")
    val KEY_CLIMBS_WORKOUT_BACKFILL_V1 = booleanPreferencesKey("climbs_workout_backfill_v1")
    val KEY_CLIMBS_WORKOUT_CLEANUP_V2 = booleanPreferencesKey("climbs_workout_cleanup_v2")
    val KEY_CLIMBS_WORKOUT_DEDUPLICATION_V3 = booleanPreferencesKey("climbs_workout_deduplication_v3")
    val KEY_PERIOD_SUMMARIES_DB_DECOMMISSIONED_CLEANED =
        booleanPreferencesKey("period_summaries_db_decommissioned_cleaned")

    internal val LEGACY_MAINTENANCE_FLAG_KEYS: List<Preferences.Key<Boolean>> = listOf(
        KEY_CLIMBS_WORKOUT_BACKFILL_V1,
        KEY_CLIMBS_WORKOUT_CLEANUP_V2,
        KEY_CLIMBS_WORKOUT_DEDUPLICATION_V3,
        KEY_PERIOD_SUMMARIES_DB_DECOMMISSIONED_CLEANED
    )

    val KEY_MMP_DENSITY_HEATMAP_ENABLED = booleanPreferencesKey("mmp_density_heatmap_enabled")
    val KEY_HRV_TREND_SHOW_RESTING_HR = booleanPreferencesKey("hrv_trend_show_resting_hr")
    val KEY_PMC_SHOW_CHRONIC_28D_OVERLAY = booleanPreferencesKey("pmc_show_chronic_28d_overlay")
    val KEY_MMP_PR_REFERENCE_WINDOW = stringPreferencesKey("mmp_pr_reference_window")
    val KEY_CYCLING_CP_WATTS = intPreferencesKey("cycling_cp_watts")
    val KEY_CYCLING_W_PRIME_KJ = floatPreferencesKey("cycling_w_prime_kj")
    val KEY_HR_MAX_RUN = intPreferencesKey("hr_max_run")
    val KEY_HR_MAX_BIKE = intPreferencesKey("hr_max_bike")
    val KEY_LTHR_RUN = intPreferencesKey("lthr_run")
    val KEY_LTHR_BIKE = intPreferencesKey("lthr_bike")
    val KEY_LT1_HR_RUN = intPreferencesKey("lt1_hr_run")
    val KEY_LT1_HR_BIKE = intPreferencesKey("lt1_hr_bike")
    val KEY_LT1_PWR_BIKE = intPreferencesKey("lt1_pwr_bike")
}

/**
 * Pure snapshot mapper, zone math helpers, and legacy maintenance-flag migration extracted from
 * [SettingsDataStore] (`REQ-ARC-012.3`).
 */
internal object SettingsDataStoreCodec {

    private val keys = SettingsDataStore

    fun getKey(zoneType: SettingsDataStore.ZoneType, zone: SettingsDataStore.Zone): Preferences.Key<Int>? =
        when (zoneType) {
            SettingsDataStore.ZoneType.HR_RUN -> when (zone) {
                SettingsDataStore.Zone.ZONE_1 -> keys.HR_RUN_ZONE1_MAX
                SettingsDataStore.Zone.ZONE_2 -> keys.HR_RUN_ZONE2_MAX
                SettingsDataStore.Zone.ZONE_3 -> keys.HR_RUN_ZONE3_MAX
                SettingsDataStore.Zone.ZONE_4 -> keys.HR_RUN_ZONE4_MAX
                else -> null
            }
            SettingsDataStore.ZoneType.HR_BIKE -> when (zone) {
                SettingsDataStore.Zone.ZONE_1 -> keys.HR_BIKE_ZONE1_MAX
                SettingsDataStore.Zone.ZONE_2 -> keys.HR_BIKE_ZONE2_MAX
                SettingsDataStore.Zone.ZONE_3 -> keys.HR_BIKE_ZONE3_MAX
                SettingsDataStore.Zone.ZONE_4 -> keys.HR_BIKE_ZONE4_MAX
                else -> null
            }
            SettingsDataStore.ZoneType.PWR_BIKE -> when (zone) {
                SettingsDataStore.Zone.ZONE_1 -> keys.PWR_BIKE_ZONE1_MAX
                SettingsDataStore.Zone.ZONE_2 -> keys.PWR_BIKE_ZONE2_MAX
                SettingsDataStore.Zone.ZONE_3 -> keys.PWR_BIKE_ZONE3_MAX
                SettingsDataStore.Zone.ZONE_4 -> keys.PWR_BIKE_ZONE4_MAX
                SettingsDataStore.Zone.ZONE_5 -> keys.PWR_BIKE_ZONE5_MAX
                SettingsDataStore.Zone.ZONE_6 -> keys.PWR_BIKE_ZONE6_MAX
            }
        }

    fun getHrZoneKeys(zoneType: SettingsDataStore.ZoneType): List<Preferences.Key<Int>> =
        if (zoneType == SettingsDataStore.ZoneType.HR_BIKE) {
            listOf(keys.HR_BIKE_ZONE1_MAX, keys.HR_BIKE_ZONE2_MAX, keys.HR_BIKE_ZONE3_MAX, keys.HR_BIKE_ZONE4_MAX)
        } else {
            listOf(keys.HR_RUN_ZONE1_MAX, keys.HR_RUN_ZONE2_MAX, keys.HR_RUN_ZONE3_MAX, keys.HR_RUN_ZONE4_MAX)
        }

    fun getZoneDisplayKeys(zoneType: SettingsDataStore.ZoneType): ZoneDisplayKeys = when (zoneType) {
        SettingsDataStore.ZoneType.HR_RUN -> ZoneDisplayKeys(
            keys.HR_RUN_ZONE_SHOW_BACKGROUND,
            keys.HR_RUN_ZONE_SHOW_LEFT_BAR,
            keys.HR_RUN_ZONE_SHOW_RIGHT_BAR,
            keys.HR_RUN_ZONE_SHOW_TEXT_COLOR,
            keys.HR_RUN_ZONE_SHOW_GAUGE,
            keys.HR_RUN_ZONE_SHOW_THRESHOLD_MARKERS
        )
        SettingsDataStore.ZoneType.HR_BIKE -> ZoneDisplayKeys(
            keys.HR_BIKE_ZONE_SHOW_BACKGROUND,
            keys.HR_BIKE_ZONE_SHOW_LEFT_BAR,
            keys.HR_BIKE_ZONE_SHOW_RIGHT_BAR,
            keys.HR_BIKE_ZONE_SHOW_TEXT_COLOR,
            keys.HR_BIKE_ZONE_SHOW_GAUGE,
            keys.HR_BIKE_ZONE_SHOW_THRESHOLD_MARKERS
        )
        SettingsDataStore.ZoneType.PWR_BIKE -> ZoneDisplayKeys(
            keys.PWR_BIKE_ZONE_SHOW_BACKGROUND,
            keys.PWR_BIKE_ZONE_SHOW_LEFT_BAR,
            keys.PWR_BIKE_ZONE_SHOW_RIGHT_BAR,
            keys.PWR_BIKE_ZONE_SHOW_TEXT_COLOR,
            keys.PWR_BIKE_ZONE_SHOW_GAUGE,
            keys.PWR_BIKE_ZONE_SHOW_THRESHOLD_MARKERS
        )
    }

    fun nudgeKeysFor(league: GarageLeague): GarageNudgeKeys? = when (league) {
        GarageLeague.GOLD -> GarageNudgeKeys(
            legacyKey = keys.KEY_HAS_SHOWN_GOLD_GARAGE_NUDGE,
            countKey = keys.KEY_GOLD_GARAGE_NUDGE_COUNT,
            timestampKey = keys.KEY_LAST_GOLD_GARAGE_NUDGE_TIMESTAMP_MS,
            workoutCountKey = keys.KEY_LAST_GOLD_GARAGE_NUDGE_WORKOUT_COUNT
        )
        GarageLeague.DIAMOND -> GarageNudgeKeys(
            legacyKey = keys.KEY_HAS_SHOWN_DIAMOND_GARAGE_NUDGE,
            countKey = keys.KEY_DIAMOND_GARAGE_NUDGE_COUNT,
            timestampKey = keys.KEY_LAST_DIAMOND_GARAGE_NUDGE_TIMESTAMP_MS,
            workoutCountKey = keys.KEY_LAST_DIAMOND_GARAGE_NUDGE_WORKOUT_COUNT
        )
        GarageLeague.NONE -> null
    }

    fun readGarageNudgeState(prefs: Preferences, league: GarageLeague): GarageNudgeCooldownState {
        val nudgeKeys = nudgeKeysFor(league) ?: return GarageNudgeCooldownState()
        return GarageNudgeCooldownState(
            nudgeCount = prefs[nudgeKeys.countKey] ?: 0,
            lastNudgeTimestampMs = prefs[nudgeKeys.timestampKey] ?: 0L,
            lastNudgeWorkoutCount = prefs[nudgeKeys.workoutCountKey] ?: 0,
            legacyHasShown = prefs[nudgeKeys.legacyKey] ?: false
        )
    }

    fun calculateProportionalPowerDefaults(z4Max: Int): Pair<Int, Int> {
        if (z4Max <= 0) {
            return Pair(keys.DEFAULT_PWR_BIKE_ZONES[IDX_ZONE5], keys.DEFAULT_PWR_BIKE_ZONES[IDX_ZONE6])
        }
        val estimatedFtp = maxOf(MIN_ESTIMATED_FTP_WATTS, round(z4Max / FTP_ESTIMATE_DIVISOR).toInt())
        val defaultZ5 = maxOf(z4Max + MIN_ZONE_GAP_WATTS, round(estimatedFtp * ZONE5_FTP_MULTIPLIER).toInt())
        val defaultZ6 = maxOf(defaultZ5 + MIN_ZONE_GAP_WATTS, round(estimatedFtp * ZONE6_FTP_MULTIPLIER).toInt())
        return Pair(defaultZ5, defaultZ6)
    }

    fun validatePowerZones(z1: Int, z2: Int, z3: Int, z4: Int, z5: Int, z6: Int): Boolean =
        z1 > 0 && z2 > z1 && z3 > z2 && z4 > z3 && z5 > z4 && z6 > z5

    fun resolveEffectiveHrMax(prefs: Preferences): Int? =
        listOfNotNull(
            prefs[keys.KEY_HR_MAX_RUN]?.takeIf { it > 0 },
            prefs[keys.KEY_HR_MAX_BIKE]?.takeIf { it > 0 }
        ).maxOrNull() ?: prefs[keys.KEY_HR_MAX]?.takeIf { it > 0 }

    fun readZoneDisplayOptions(prefs: Preferences, zoneType: SettingsDataStore.ZoneType): ZoneDisplayOptions {
        val displayKeys = getZoneDisplayKeys(zoneType)
        return ZoneDisplayOptions(
            showBackground = prefs[displayKeys.bgKey] ?: true,
            showLeftBar = prefs[displayKeys.leftBarKey] ?: true,
            showRightBar = prefs[displayKeys.rightBarKey] ?: true,
            showTextColor = prefs[displayKeys.textColorKey] ?: false,
            showGauge = prefs[displayKeys.gaugeKey] ?: false,
            showThresholdMarkers = prefs[displayKeys.thresholdMarkersKey] ?: false
        )
    }

    fun mapSettingsSnapshot(prefs: Preferences): SettingsSnapshot {
        val hrRunZoneMax = listOf(
            prefs[keys.HR_RUN_ZONE1_MAX] ?: keys.DEFAULT_HR_RUN_ZONES[0],
            prefs[keys.HR_RUN_ZONE2_MAX] ?: keys.DEFAULT_HR_RUN_ZONES[1],
            prefs[keys.HR_RUN_ZONE3_MAX] ?: keys.DEFAULT_HR_RUN_ZONES[2],
            prefs[keys.HR_RUN_ZONE4_MAX] ?: keys.DEFAULT_HR_RUN_ZONES[IDX_ZONE4]
        )
        val hrBikeZoneMax = listOf(
            prefs[keys.HR_BIKE_ZONE1_MAX] ?: keys.DEFAULT_HR_BIKE_ZONES[0],
            prefs[keys.HR_BIKE_ZONE2_MAX] ?: keys.DEFAULT_HR_BIKE_ZONES[1],
            prefs[keys.HR_BIKE_ZONE3_MAX] ?: keys.DEFAULT_HR_BIKE_ZONES[2],
            prefs[keys.HR_BIKE_ZONE4_MAX] ?: keys.DEFAULT_HR_BIKE_ZONES[IDX_ZONE4]
        )
        val pwrBikeZoneMax = resolvePowerBikeZoneMax(prefs)

        return SettingsSnapshot(
            hrRunZoneMax = hrRunZoneMax,
            hrBikeZoneMax = hrBikeZoneMax,
            pwrBikeZoneMax = pwrBikeZoneMax,
            ftp = prefs[keys.KEY_CYCLING_FTP]?.takeIf { it > 0 },
            athleteWeightKg = prefs[keys.KEY_ATHLETE_WEIGHT_KG] ?: SettingsDataStore.DEFAULT_ATHLETE_WEIGHT_KG,
            cpWatts = prefs[keys.KEY_CYCLING_CP_WATTS]?.takeIf { it > 0 },
            wPrimeKj = prefs[keys.KEY_CYCLING_W_PRIME_KJ]?.takeIf { it > 0.0f },
            hrRunDisplayOptions = readZoneDisplayOptions(prefs, SettingsDataStore.ZoneType.HR_RUN),
            hrBikeDisplayOptions = readZoneDisplayOptions(prefs, SettingsDataStore.ZoneType.HR_BIKE),
            pwrBikeDisplayOptions = readZoneDisplayOptions(prefs, SettingsDataStore.ZoneType.PWR_BIKE),
            hrvDisplayOptions = readHrvDisplayOptions(prefs),
            wPrimeDisplayOptions = readWPrimeDisplayOptions(prefs),
            isRadarV1OnlyOverrideEnabled = prefs[keys.KEY_RADAR_V1_ONLY_OVERRIDE] ?: false,
            hrRest = prefs[keys.KEY_HR_REST]?.takeIf { it > 0 },
            hrMax = resolveEffectiveHrMax(prefs),
            hrMaxRun = prefs[keys.KEY_HR_MAX_RUN]?.takeIf { it > 0 },
            hrMaxBike = prefs[keys.KEY_HR_MAX_BIKE]?.takeIf { it > 0 },
            lthrRun = prefs[keys.KEY_LTHR_RUN]?.takeIf { it > 0 },
            lthrBike = prefs[keys.KEY_LTHR_BIKE]?.takeIf { it > 0 },
            lt1HrRun = prefs[keys.KEY_LT1_HR_RUN]?.takeIf { it > 0 },
            lt1HrBike = prefs[keys.KEY_LT1_HR_BIKE]?.takeIf { it > 0 },
            lt1PwrBike = prefs[keys.KEY_LT1_PWR_BIKE]?.takeIf { it > 0 },
            hasShownFirstJubileePrompt = prefs[keys.KEY_HAS_SHOWN_FIRST_JUBILEE_PROMPT] ?: false
        )
    }

    private fun resolvePowerBikeZoneMax(prefs: Preferences): List<Int> {
        val z1 = prefs[keys.PWR_BIKE_ZONE1_MAX] ?: keys.DEFAULT_PWR_BIKE_ZONES[0]
        val z2 = prefs[keys.PWR_BIKE_ZONE2_MAX] ?: keys.DEFAULT_PWR_BIKE_ZONES[1]
        val z3 = prefs[keys.PWR_BIKE_ZONE3_MAX] ?: keys.DEFAULT_PWR_BIKE_ZONES[2]
        val z4 = prefs[keys.PWR_BIKE_ZONE4_MAX] ?: keys.DEFAULT_PWR_BIKE_ZONES[IDX_ZONE4]
        val hasZ4 = prefs.contains(keys.PWR_BIKE_ZONE4_MAX)
        val z5 = when {
            prefs.contains(keys.PWR_BIKE_ZONE5_MAX) -> prefs[keys.PWR_BIKE_ZONE5_MAX]
                ?: keys.DEFAULT_PWR_BIKE_ZONES[IDX_ZONE5]
            hasZ4 -> calculateProportionalPowerDefaults(z4).first
            else -> keys.DEFAULT_PWR_BIKE_ZONES[IDX_ZONE5]
        }
        val z6 = when {
            prefs.contains(keys.PWR_BIKE_ZONE6_MAX) -> prefs[keys.PWR_BIKE_ZONE6_MAX]
                ?: keys.DEFAULT_PWR_BIKE_ZONES[IDX_ZONE6]
            hasZ4 -> calculateProportionalPowerDefaults(z4).second
            else -> keys.DEFAULT_PWR_BIKE_ZONES[IDX_ZONE6]
        }
        return listOf(z1, z2, z3, z4, z5, z6)
    }

    fun readHrvDisplayOptions(prefs: Preferences): ZoneDisplayOptions = ZoneDisplayOptions(
        showBackground = prefs[keys.HRV_DFA_A1_ZONE_SHOW_BACKGROUND] ?: true,
        showLeftBar = prefs[keys.HRV_DFA_A1_ZONE_SHOW_LEFT_BAR] ?: true,
        showRightBar = prefs[keys.HRV_DFA_A1_ZONE_SHOW_RIGHT_BAR] ?: true,
        showTextColor = prefs[keys.HRV_DFA_A1_ZONE_SHOW_TEXT_COLOR] ?: false,
        showGauge = prefs[keys.HRV_DFA_A1_ZONE_SHOW_GAUGE] ?: false
    )

    fun readWPrimeDisplayOptions(prefs: Preferences): ZoneDisplayOptions = ZoneDisplayOptions(
        showBackground = prefs[keys.W_PRIME_ZONE_SHOW_BACKGROUND] ?: true,
        showLeftBar = prefs[keys.W_PRIME_ZONE_SHOW_LEFT_BAR] ?: true,
        showRightBar = prefs[keys.W_PRIME_ZONE_SHOW_RIGHT_BAR] ?: true,
        showTextColor = prefs[keys.W_PRIME_ZONE_SHOW_TEXT_COLOR] ?: false
    )

    @Suppress("DEPRECATION")
    fun createLegacyMaintenanceFlagsMigration(
        context: Context? = null,
        sharedPreferencesProvider: (() -> SharedPreferences?)? = null
    ): DataMigration<Preferences> {
        val resolveSp: () -> SharedPreferences? = {
            runCatching {
                sharedPreferencesProvider?.invoke()
                    ?: context?.let { PreferenceManager.getDefaultSharedPreferences(it.applicationContext ?: it) }
            }.getOrNull()
        }
        return object : DataMigration<Preferences> {
            override suspend fun shouldMigrate(currentData: Preferences): Boolean {
                val sp = resolveSp() ?: return false
                return keys.LEGACY_MAINTENANCE_FLAG_KEYS.any { key ->
                    !currentData.contains(key) && sp.contains(key.name)
                }
            }

            override suspend fun migrate(currentData: Preferences): Preferences {
                val sp = resolveSp() ?: return currentData
                val mutable = currentData.toMutablePreferences()
                for (key in keys.LEGACY_MAINTENANCE_FLAG_KEYS) {
                    if (!mutable.contains(key) && sp.contains(key.name)) {
                        mutable[key] = sp.getBoolean(key.name, false)
                    }
                }
                return mutable.toPreferences()
            }

            override suspend fun cleanUp() {
                val sp = resolveSp() ?: return
                val keysToRemove = keys.LEGACY_MAINTENANCE_FLAG_KEYS.filter { sp.contains(it.name) }
                if (keysToRemove.isEmpty()) return
                val editor = sp.edit()
                keysToRemove.forEach { editor.remove(it.name) }
                editor.apply()
            }
        }
    }

    internal fun readPeriodSummariesDecommissionedBlocking(store: SettingsDataStore): Boolean = runCatching {
        kotlinx.coroutines.runBlocking { store.isPeriodSummariesDbDecommissionedCleaned() }
    }.getOrDefault(false)

    internal fun writePeriodSummariesDecommissionedBlocking(store: SettingsDataStore, completed: Boolean) {
        runCatching {
            kotlinx.coroutines.runBlocking { store.setPeriodSummariesDbDecommissionedCleaned(completed) }
        }
    }
}
