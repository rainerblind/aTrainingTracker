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
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.preference.PreferenceManager
import com.atrainingtracker.banalservice.devices.radar.RadarLightMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.climbs.ClimbScoringFormula
import com.atrainingtracker.util.safeEnumValueOf
import kotlin.math.roundToInt

/**
 * Shared DataStore keys, bounded preference descriptors, and legacy migration constants for
 * [TuningPreferencesDataStore] (`REQ-ARC-012.3`).
 */
@Suppress("DEPRECATION", "VariableNaming")
open class TuningPreferencesKeys {
    val KEY_ELEVATION_X_AXIS_DOMAIN: Preferences.Key<String> =
        stringPreferencesKey("tuning_elevation_x_axis_domain")
    val KEY_TELEMETRY_X_AXIS_DOMAIN: Preferences.Key<String> =
        stringPreferencesKey("tuning_telemetry_x_axis_domain")

    @Deprecated("Use KEY_ELEVATION_X_AXIS_DOMAIN or KEY_TELEMETRY_X_AXIS_DOMAIN")
    val KEY_PROFILE_X_AXIS_DOMAIN: Preferences.Key<String> =
        stringPreferencesKey("tuning_profile_x_axis_domain")
    val KEY_COCKPIT_FONT_FAMILY: Preferences.Key<String> =
        stringPreferencesKey("tuning_cockpit_font_family")
    val KEY_COCKPIT_FONT_WEIGHT: Preferences.Key<String> =
        stringPreferencesKey("tuning_cockpit_font_weight")
    val KEY_SENSOR_FIELD_VARIANT: Preferences.Key<String> =
        stringPreferencesKey("tuning_sensor_field_variant")
    val KEY_FULL_DIM_FACTOR: Preferences.Key<Float> =
        floatPreferencesKey("tuning_battery_saver_full_dim")
    val KEY_MEDIUM_DIM_FACTOR: Preferences.Key<Float> =
        floatPreferencesKey("tuning_battery_saver_medium_dim")
    val KEY_SLOPE_FLAT: Preferences.Key<Float> =
        floatPreferencesKey("tuning_battery_saver_slope_flat")
    val KEY_SLOPE_STEEP: Preferences.Key<Float> =
        floatPreferencesKey("tuning_battery_saver_slope_steep")
    val KEY_WAKEUP_DURATION_SEC: Preferences.Key<Int> =
        intPreferencesKey("tuning_battery_saver_wakeup_sec")
    val KEY_DOWNWARD_DELAY_SEC: Preferences.Key<Int> =
        intPreferencesKey("tuning_battery_saver_downward_delay_sec")
    val KEY_GPS_ACCURACY_THRESHOLD: Preferences.Key<Float> =
        floatPreferencesKey("tuning_gps_accuracy_threshold")
    val KEY_ALTITUDE_FILTER_WINDOW: Preferences.Key<Int> =
        intPreferencesKey("tuning_altitude_filter_window")
    val KEY_SLOPE_MIN_SPEED: Preferences.Key<Float> =
        floatPreferencesKey("tuning_slope_min_speed")
    val KEY_POST_WORKOUT_ERTS_SMOOTHING: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_post_workout_erts_smoothing")
    val KEY_RAW_SENSOR_RETENTION_POLICY: Preferences.Key<String> =
        stringPreferencesKey("tuning_raw_sensor_retention_policy")
    val KEY_RECORD_SMARTPHONE_RAW_TELEMETRY: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_record_smartphone_raw_telemetry")
    val KEY_PACE_CEILING_MIN_KM: Preferences.Key<Float> =
        floatPreferencesKey("tuning_pace_ceiling_min_km")
    val KEY_SHOW_LIVE_CLIMBS: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_show_live_climbs")
    val KEY_CLIMB_MIN_LENGTH_METERS: Preferences.Key<Float> =
        floatPreferencesKey("tuning_climb_min_length_meters")
    val KEY_CLIMB_MIN_GRADIENT_PERCENT: Preferences.Key<Float> =
        floatPreferencesKey("tuning_climb_min_gradient_percent")
    val KEY_CLIMB_SCORING_FORMULA: Preferences.Key<String> =
        stringPreferencesKey("tuning_climb_scoring_formula")
    val KEY_TURN_PROMPTS_ENABLED: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_turn_prompts_enabled")
    val KEY_TURN_AUDIO_ALERTS_ENABLED: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_turn_audio_alerts_enabled")
    val KEY_TURN_CUE_COUNTDOWN_DISTANCE: Preferences.Key<Float> =
        floatPreferencesKey("tuning_turn_cue_countdown_distance")
    val KEY_OFF_ROUTE_CORRIDOR_THRESHOLD: Preferences.Key<Float> =
        floatPreferencesKey("tuning_off_route_corridor_threshold")
    val KEY_SENSOR_FIELD_CORNER_RADIUS: Preferences.Key<Float> =
        floatPreferencesKey("tuning_sensor_field_corner_radius")
    val KEY_SENSOR_FIELD_BORDER_THICKNESS: Preferences.Key<Float> =
        floatPreferencesKey("tuning_sensor_field_border_thickness")
    val KEY_SENSOR_FIELD_BORDER_CONTRAST: Preferences.Key<Float> =
        floatPreferencesKey("tuning_sensor_field_border_contrast")
    val KEY_ROUTE_SELECTION_RADIUS_KM: Preferences.Key<Float> =
        floatPreferencesKey("tuning_route_selection_radius_km")

    @Deprecated("Navigation cue overlays are permanently solid (1.0f) per REQ-UI-287 / ATT-3322")
    val KEY_NAVIGATION_CUE_TRANSPARENCY: Preferences.Key<Float> =
        floatPreferencesKey("tuning_navigation_cue_transparency")
    val KEY_NAVIGATION_CUE_DISMISS_DURATION_SEC: Preferences.Key<Int> =
        intPreferencesKey("tuning_navigation_cue_dismiss_duration_sec")
    val KEY_ELEVATION_SMOOTHING_SIGMA_METERS: Preferences.Key<Float> =
        floatPreferencesKey("tuning_elevation_smoothing_sigma_meters")

    @Deprecated("Map camera follow-me parameters are hardcoded per ATT-3581 / REQ-MAP-050")
    val KEY_MAP_FOLLOW_ME_INITIAL_ZOOM: Preferences.Key<Float> =
        floatPreferencesKey("tuning_map_follow_me_initial_zoom")

    @Deprecated("Map camera follow-me parameters are hardcoded per ATT-3581 / REQ-MAP-050")
    val KEY_MAP_FOLLOW_ME_SPEED_ZOOM_ENABLED: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_map_follow_me_speed_zoom_enabled")

    @Deprecated("Map camera follow-me parameters are hardcoded per ATT-3581 / REQ-MAP-050")
    val KEY_MAP_FOLLOW_ME_CRUISING_ZOOM: Preferences.Key<Float> =
        floatPreferencesKey("tuning_map_follow_me_cruising_zoom")

    @Deprecated("Map camera follow-me parameters are hardcoded per ATT-3581 / REQ-MAP-050")
    val KEY_MAP_FOLLOW_ME_TILT_ANGLE: Preferences.Key<Float> =
        floatPreferencesKey("tuning_map_follow_me_tilt_angle")

    @Deprecated("Map camera follow-me parameters are hardcoded per ATT-3581 / REQ-MAP-050")
    val KEY_MAP_FOLLOW_ME_LOOKAHEAD_PADDING_PERCENT: Preferences.Key<Float> =
        floatPreferencesKey("tuning_map_follow_me_lookahead_padding_percent")

    @Deprecated("Map camera follow-me parameters are hardcoded per ATT-3581 / REQ-MAP-050")
    val KEY_MAP_FOLLOW_ME_SPEED_SMOOTHING_ALPHA: Preferences.Key<Float> =
        floatPreferencesKey("tuning_map_follow_me_speed_smoothing_alpha")

    @Deprecated("Map camera follow-me parameters are hardcoded per ATT-3581 / REQ-MAP-050")
    val KEY_MAP_FOLLOW_ME_BEARING_SMOOTHING_ALPHA: Preferences.Key<Float> =
        floatPreferencesKey("tuning_map_follow_me_bearing_smoothing_alpha")

    val LEGACY_MAP_CAMERA_KEYS = listOf(
        KEY_MAP_FOLLOW_ME_INITIAL_ZOOM,
        KEY_MAP_FOLLOW_ME_SPEED_ZOOM_ENABLED,
        KEY_MAP_FOLLOW_ME_CRUISING_ZOOM,
        KEY_MAP_FOLLOW_ME_TILT_ANGLE,
        KEY_MAP_FOLLOW_ME_LOOKAHEAD_PADDING_PERCENT,
        KEY_MAP_FOLLOW_ME_SPEED_SMOOTHING_ALPHA,
        KEY_MAP_FOLLOW_ME_BEARING_SMOOTHING_ALPHA
    )

    val KEY_SUPPRESS_ANT_MISSING_ADAPTER_DIALOG: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_suppress_ant_missing_adapter_dialog")
    val KEY_AUTO_FOLLOW_UNIQUE_ROUTE_ENABLED: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_auto_follow_unique_route_enabled")
    val KEY_CLUSTER_TOL_ENDPOINTS: Preferences.Key<Float> =
        floatPreferencesKey("tuning_cluster_tol_endpoints")
    val KEY_CLUSTER_TOL_APEX: Preferences.Key<Float> =
        floatPreferencesKey("tuning_cluster_tol_apex")
    val KEY_CLUSTER_TOL_DISTANCE: Preferences.Key<Float> =
        floatPreferencesKey("tuning_cluster_tol_distance")
    val KEY_CLUSTER_TOL_ALTITUDE_POS: Preferences.Key<Float> =
        floatPreferencesKey("tuning_cluster_tol_altitude_pos")
    val KEY_CLUSTER_USE_SPORT_TYPE: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_cluster_use_sport_type")
    val KEY_CLUSTER_USE_ALTITUDE_POS: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_cluster_use_altitude_pos")
    val KEY_CLUSTER_SCORE_THRESHOLD: Preferences.Key<Float> =
        floatPreferencesKey("tuning_cluster_score_threshold")
    val KEY_CLUSTER_ASK_ON_NEW_DURING_IMPORT: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_cluster_ask_on_new_during_import")
    val KEY_KNOWN_LOCATIONS_MIN_STARTS: Preferences.Key<Int> =
        intPreferencesKey("tuning_known_locations_min_starts")
    val KEY_HAS_SEEN_STOP_TRACKING_HINT: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_has_seen_stop_tracking_hint")
    val KEY_HAS_COMPLETED_PERMISSION_ONBOARDING: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_has_completed_permission_onboarding")
    val KEY_HAS_DISMISSED_BACKGROUND_RELIABILITY_PROMPT: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_has_dismissed_background_reliability_prompt")
    val KEY_AUTO_PAUSE_BIKE_ENABLED: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_auto_pause_bike_enabled")
    val KEY_AUTO_PAUSE_RUN_ENABLED: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_auto_pause_run_enabled")
    val KEY_AUTO_PAUSE_OTHER_ENABLED: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_auto_pause_other_enabled")
    val KEY_START_IN_AUTO_PAUSE_ENABLED: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_start_in_auto_pause_enabled")
    val KEY_AUTO_PAUSE_BIKE_SPEED_THRESHOLD: Preferences.Key<Int> =
        intPreferencesKey("tuning_auto_pause_bike_speed_threshold")
    val KEY_AUTO_PAUSE_BIKE_DEBOUNCE_SEC: Preferences.Key<Int> =
        intPreferencesKey("tuning_auto_pause_bike_debounce_sec")
    val KEY_AUTO_PAUSE_BIKE_RESUME_DEBOUNCE_SEC: Preferences.Key<Int> =
        intPreferencesKey("tuning_auto_pause_bike_resume_debounce_sec")
    val KEY_AUTO_PAUSE_RUN_SPEED_THRESHOLD: Preferences.Key<Int> =
        intPreferencesKey("tuning_auto_pause_run_speed_threshold")
    val KEY_AUTO_PAUSE_RUN_DEBOUNCE_SEC: Preferences.Key<Int> =
        intPreferencesKey("tuning_auto_pause_run_debounce_sec")
    val KEY_AUTO_PAUSE_RUN_RESUME_DEBOUNCE_SEC: Preferences.Key<Int> =
        intPreferencesKey("tuning_auto_pause_run_resume_debounce_sec")
    val KEY_AUTO_PAUSE_OTHER_SPEED_THRESHOLD: Preferences.Key<Int> =
        intPreferencesKey("tuning_auto_pause_other_speed_threshold")
    val KEY_AUTO_PAUSE_OTHER_DEBOUNCE_SEC: Preferences.Key<Int> =
        intPreferencesKey("tuning_auto_pause_other_debounce_sec")
    val KEY_AUTO_PAUSE_OTHER_RESUME_DEBOUNCE_SEC: Preferences.Key<Int> =
        intPreferencesKey("tuning_auto_pause_other_resume_debounce_sec")
    val KEY_AUTO_PAUSE_SPEED_THRESHOLD_KMH: Preferences.Key<Float> =
        floatPreferencesKey("tuning_auto_pause_speed_threshold_kmh")
    val KEY_AUTO_PAUSE_DEBOUNCE_SEC: Preferences.Key<Int> =
        intPreferencesKey("tuning_auto_pause_debounce_sec")
    val KEY_ENABLE_COGGAN_POWER_METRICS: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_enable_coggan_power_metrics")
    val KEY_SHOW_COGGAN_POWER_IN_WORKOUT_SUMMARY: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_show_coggan_power_in_workout_summary")
    val KEY_ENABLE_PMC_MODEL: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_enable_pmc_model")
    val KEY_ENABLE_AEROBIC_EFFICIENCY_MODEL: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_enable_aerobic_efficiency_model")
    val KEY_SHOW_AEROBIC_EFFICIENCY_IN_WORKOUT_SUMMARY: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_show_aerobic_efficiency_in_workout_summary")
    val KEY_ENABLE_CRITICAL_POWER_MODEL: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_enable_critical_power_model")
    val KEY_SHOW_CRITICAL_POWER_IN_WORKOUT_SUMMARY: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_show_critical_power_in_workout_summary")
    val KEY_ENABLE_CARDIO_POWER_DYNAMICS: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_enable_cardio_power_dynamics")
    val KEY_SHOW_CARDIO_POWER_IN_WORKOUT_SUMMARY: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_show_cardio_power_in_workout_summary")
    val KEY_ENABLE_MORNING_SLEEP_AND_WELLNESS: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_enable_morning_sleep_and_wellness")
    val KEY_ENABLE_SLEEP_DURATION_AND_QUALITY: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_enable_sleep_duration_and_quality")
    val KEY_SLEEP_INPUT_MODE: Preferences.Key<String> =
        stringPreferencesKey("tuning_sleep_input_mode")
    val KEY_LAST_SLEEP_BEDTIME_MIN: Preferences.Key<Int> =
        intPreferencesKey("tuning_last_sleep_bedtime_min")
    val KEY_LAST_SLEEP_WAKE_MIN: Preferences.Key<Int> =
        intPreferencesKey("tuning_last_sleep_wake_min")
    val KEY_ENABLE_MORNING_ENERGY: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_enable_morning_energy")
    val KEY_ENABLE_MUSCLE_SORENESS: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_enable_muscle_soreness")
    val KEY_ENABLE_CONTEXT_TAGS: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_enable_context_tags")
    val KEY_SHOW_MORNING_CHECK_ON_START_SCREEN: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_show_morning_check_on_start_screen")
    val KEY_MORNING_CHECK_CUTOFF_HOUR: Preferences.Key<Int> =
        intPreferencesKey("tuning_morning_check_cutoff_hour")
    val KEY_DFA_A1_THRESHOLD_T1: Preferences.Key<Float> =
        floatPreferencesKey("tuning_dfa_a1_threshold_t1")
    val KEY_DFA_A1_THRESHOLD_T2: Preferences.Key<Float> =
        floatPreferencesKey("tuning_dfa_a1_threshold_t2")
    val KEY_HRV_ARTIFACT_GATE_THRESHOLD_PERCENT: Preferences.Key<Float> =
        floatPreferencesKey("tuning_hrv_artifact_gate_threshold_percent")
    val KEY_RADAR_OVERLAY_MODE: Preferences.Key<String> =
        stringPreferencesKey("tuning_radar_overlay_mode")
    val KEY_RADAR_EDGE_SIDE: Preferences.Key<String> =
        stringPreferencesKey("tuning_radar_edge_side")
    val KEY_RADAR_SMART_OVERLAY_VEHICLE_STYLE: Preferences.Key<String> =
        stringPreferencesKey("tuning_radar_smart_overlay_vehicle_style")

    internal val LEGACY_KEY_RADAR_FULL_SCREEN_MARKER_STYLE: Preferences.Key<String> =
        stringPreferencesKey("tuning_radar_full_screen_marker_style")
    internal val LEGACY_KEY_RADAR_CLEAR_MODE: Preferences.Key<String> =
        stringPreferencesKey("tuning_radar_clear_mode")

    val KEY_RADAR_AUDIO_ALERT_MODE: Preferences.Key<String> =
        stringPreferencesKey("tuning_radar_audio_alert_mode")
    val KEY_RADAR_ALERT_VOLUME: Preferences.Key<Int> =
        intPreferencesKey("tuning_radar_alert_volume")
    val KEY_RADAR_SPEAKER_BOOST: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_radar_speaker_boost")
    val KEY_RADAR_AUDIO_ROUTE: Preferences.Key<String> =
        stringPreferencesKey("tuning_radar_audio_route")
    val KEY_RADAR_HAPTIC_ALERT: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_radar_haptic_alert")
    val KEY_RADAR_LIGHT_DEFAULT_MODE: Preferences.Key<String> =
        stringPreferencesKey("tuning_radar_light_default_mode")
    val KEY_RADAR_LIGHT_CONTROL_MODE: Preferences.Key<String> =
        stringPreferencesKey("tuning_radar_light_control_mode")
    val KEY_RADAR_HW_THREAT_FLASH_IN_OFF: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_radar_hw_threat_flash_in_off")
    val KEY_RADAR_HW_THREAT_FLASH_IN_AUTO: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_radar_hw_threat_flash_in_auto")
    val KEY_RADAR_HW_THREAT_FLASH_IN_FIXED: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_radar_hw_threat_flash_in_fixed")

    @Deprecated("Consolidated into KEY_RADAR_LIGHT_CONTROL_MODE (REQ-CON-056.1)")
    val KEY_RADAR_LIGHT_AUTO_MODE: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_radar_light_auto_mode")

    @Deprecated("Consolidated into KEY_RADAR_LIGHT_CONTROL_MODE (REQ-CON-056.1)")
    val KEY_RADAR_AUTO_LIGHT_CONTROL: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_radar_auto_light_control")

    @Deprecated("Consolidated into KEY_RADAR_LIGHT_CONTROL_MODE (REQ-CON-056.1)")
    val KEY_RADAR_SMART_LIGHT_AUTOMATION: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_radar_smart_light_automation")

    val LEGACY_RADAR_LIGHT_KEYS: List<Preferences.Key<*>> = listOf(
        KEY_RADAR_LIGHT_AUTO_MODE,
        KEY_RADAR_AUTO_LIGHT_CONTROL,
        KEY_RADAR_SMART_LIGHT_AUTOMATION
    )
    val KEY_RADAR_BRAKE_LIGHT_ENABLED: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_radar_brake_light_enabled")
    val KEY_RADAR_PELOTON_AUDIO_SYNC: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_radar_peloton_audio_sync")
    val KEY_RADAR_SMART_URBAN_MUTE: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_radar_smart_urban_mute")
    val KEY_RADAR_SPATIAL_AUDIO_ENABLED: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_radar_spatial_audio_enabled")
    val KEY_RADAR_SPEED_PITCH_MODULATION: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_radar_speed_pitch_modulation")
    val KEY_RADAR_TRAFFIC_ORIENTATION: Preferences.Key<String> =
        stringPreferencesKey("tuning_radar_traffic_orientation")
    val KEY_RADAR_LANE_CHANGE_TICK_ENABLED: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_radar_lane_change_tick_enabled")
    val KEY_RADAR_CLOSE_PASS_THRESHOLD: Preferences.Key<Float> =
        floatPreferencesKey("tuning_radar_close_pass_threshold_m")
    val KEY_DEFAULT_POOL_LENGTH_METERS: Preferences.Key<Float> =
        floatPreferencesKey("tuning_default_pool_length_meters")
    val KEY_DEFAULT_POOL_LENGTH_UNIT: Preferences.Key<String> =
        stringPreferencesKey("tuning_default_pool_length_unit")
    val KEY_CAR_DRIVING_REMINDER_ENABLED: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_car_driving_reminder_enabled")
    val KEY_CAR_DRIVING_REMINDER_AUDIO_ENABLED: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_car_driving_reminder_audio_enabled")
    val KEY_SHOW_STEP_LENGTH: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_show_step_length")
    val KEY_SHOW_VERTICAL_OSCILLATION: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_show_vertical_oscillation")
    val KEY_SHOW_GROUND_CONTACT_TIME: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_show_ground_contact_time")
    val KEY_SHOW_VERTICAL_RATIO: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_show_vertical_ratio")
    val KEY_SHOW_GROUND_CONTACT_BALANCE: Preferences.Key<Boolean> =
        booleanPreferencesKey("tuning_show_ground_contact_balance")

    internal val PREF_RADAR_ALERT_VOLUME = BoundedPref(
        KEY_RADAR_ALERT_VOLUME,
        TuningPreferencesDefaults.RADAR_ALERT_VOLUME,
        10,
        100
    )
    internal val PREF_DEFAULT_POOL_LENGTH_METERS = BoundedPref(
        KEY_DEFAULT_POOL_LENGTH_METERS,
        TuningPreferencesDefaults.DEFAULT_POOL_LENGTH_METERS,
        TuningPreferencesDefaults.MIN_POOL_LENGTH_METERS,
        TuningPreferencesDefaults.MAX_POOL_LENGTH_METERS
    )
    internal val PREF_FULL_DIM_FACTOR = BoundedPref(
        KEY_FULL_DIM_FACTOR,
        TuningPreferencesDefaults.FULL_DIM_FACTOR,
        TuningPreferencesDefaults.MIN_FULL_DIM_FACTOR,
        TuningPreferencesDefaults.MAX_FULL_DIM_FACTOR
    )
    internal val PREF_MEDIUM_DIM_FACTOR = BoundedPref(
        KEY_MEDIUM_DIM_FACTOR,
        TuningPreferencesDefaults.MEDIUM_DIM_FACTOR,
        TuningPreferencesDefaults.MIN_MEDIUM_DIM_FACTOR,
        TuningPreferencesDefaults.MAX_MEDIUM_DIM_FACTOR
    )
    internal val PREF_SLOPE_FLAT = BoundedPref(
        KEY_SLOPE_FLAT,
        TuningPreferencesDefaults.SLOPE_FLAT_THRESHOLD,
        TuningPreferencesDefaults.MIN_SLOPE_FLAT,
        TuningPreferencesDefaults.MAX_SLOPE_FLAT
    )
    internal val PREF_SLOPE_STEEP = BoundedPref(
        KEY_SLOPE_STEEP,
        TuningPreferencesDefaults.SLOPE_STEEP_THRESHOLD,
        TuningPreferencesDefaults.MIN_SLOPE_STEEP,
        TuningPreferencesDefaults.MAX_SLOPE_STEEP
    )
    internal val PREF_WAKEUP_DURATION_SEC = BoundedPref(
        KEY_WAKEUP_DURATION_SEC,
        TuningPreferencesDefaults.WAKEUP_DURATION_SEC,
        TuningPreferencesDefaults.MIN_WAKEUP_SEC,
        TuningPreferencesDefaults.MAX_WAKEUP_SEC
    )
    internal val PREF_DOWNWARD_DELAY_SEC = BoundedPref(
        KEY_DOWNWARD_DELAY_SEC,
        TuningPreferencesDefaults.DOWNWARD_DELAY_SEC,
        TuningPreferencesDefaults.MIN_DOWNWARD_DELAY_SEC,
        TuningPreferencesDefaults.MAX_DOWNWARD_DELAY_SEC
    )
    internal val PREF_GPS_ACCURACY_THRESHOLD = BoundedPref(
        KEY_GPS_ACCURACY_THRESHOLD,
        TuningPreferencesDefaults.GPS_ACCURACY_THRESHOLD_M,
        TuningPreferencesDefaults.MIN_GPS_ACCURACY_M,
        TuningPreferencesDefaults.MAX_GPS_ACCURACY_M
    )
    internal val PREF_ALTITUDE_FILTER_WINDOW = BoundedPref(
        KEY_ALTITUDE_FILTER_WINDOW,
        TuningPreferencesDefaults.ALTITUDE_FILTER_WINDOW_SEC,
        TuningPreferencesDefaults.MIN_ALTITUDE_WINDOW_SEC,
        TuningPreferencesDefaults.MAX_ALTITUDE_WINDOW_SEC
    )
    internal val PREF_SLOPE_MIN_SPEED = BoundedPref(
        KEY_SLOPE_MIN_SPEED,
        TuningPreferencesDefaults.SLOPE_MIN_SPEED_MPS,
        TuningPreferencesDefaults.MIN_SLOPE_SPEED_MPS,
        TuningPreferencesDefaults.MAX_SLOPE_SPEED_MPS
    )
    internal val PREF_PACE_CEILING_MIN_KM = BoundedPref(
        KEY_PACE_CEILING_MIN_KM,
        TuningPreferencesDefaults.DEFAULT_PACE_CEILING_MIN_KM,
        TuningPreferencesDefaults.MIN_PACE_CEILING_MIN_KM,
        TuningPreferencesDefaults.MAX_PACE_CEILING_MIN_KM
    )
    internal val PREF_TURN_CUE_COUNTDOWN_DISTANCE = BoundedPref(
        KEY_TURN_CUE_COUNTDOWN_DISTANCE,
        TuningPreferencesDefaults.TURN_CUE_COUNTDOWN_DISTANCE_METERS,
        TuningPreferencesDefaults.MIN_TURN_CUE_COUNTDOWN_DISTANCE_METERS,
        TuningPreferencesDefaults.MAX_TURN_CUE_COUNTDOWN_DISTANCE_METERS
    )
    internal val PREF_OFF_ROUTE_CORRIDOR_THRESHOLD = BoundedPref(
        KEY_OFF_ROUTE_CORRIDOR_THRESHOLD,
        TuningPreferencesDefaults.OFF_ROUTE_CORRIDOR_THRESHOLD_METERS,
        TuningPreferencesDefaults.MIN_OFF_ROUTE_CORRIDOR_THRESHOLD_METERS,
        TuningPreferencesDefaults.MAX_OFF_ROUTE_CORRIDOR_THRESHOLD_METERS
    )
    internal val PREF_SENSOR_FIELD_CORNER_RADIUS = BoundedPref(
        KEY_SENSOR_FIELD_CORNER_RADIUS,
        TuningPreferencesDefaults.SENSOR_FIELD_CORNER_RADIUS,
        TuningPreferencesDefaults.MIN_SENSOR_FIELD_CORNER_RADIUS,
        TuningPreferencesDefaults.MAX_SENSOR_FIELD_CORNER_RADIUS
    )
    internal val PREF_SENSOR_FIELD_BORDER_THICKNESS = BoundedPref(
        KEY_SENSOR_FIELD_BORDER_THICKNESS,
        TuningPreferencesDefaults.SENSOR_FIELD_BORDER_THICKNESS,
        TuningPreferencesDefaults.MIN_SENSOR_FIELD_BORDER_THICKNESS,
        TuningPreferencesDefaults.MAX_SENSOR_FIELD_BORDER_THICKNESS
    )
    internal val PREF_SENSOR_FIELD_BORDER_CONTRAST = BoundedPref(
        KEY_SENSOR_FIELD_BORDER_CONTRAST,
        TuningPreferencesDefaults.SENSOR_FIELD_BORDER_CONTRAST,
        TuningPreferencesDefaults.MIN_SENSOR_FIELD_BORDER_CONTRAST,
        TuningPreferencesDefaults.MAX_SENSOR_FIELD_BORDER_CONTRAST
    )
    internal val PREF_ROUTE_SELECTION_RADIUS_KM = BoundedPref(
        KEY_ROUTE_SELECTION_RADIUS_KM,
        TuningPreferencesDefaults.DEFAULT_ROUTE_SELECTION_RADIUS_KM,
        TuningPreferencesDefaults.MIN_ROUTE_SELECTION_RADIUS_KM,
        TuningPreferencesDefaults.MAX_ROUTE_SELECTION_RADIUS_KM
    )
    internal val PREF_NAVIGATION_CUE_TRANSPARENCY = BoundedPref(
        KEY_NAVIGATION_CUE_TRANSPARENCY,
        TuningPreferencesDefaults.DEFAULT_NAVIGATION_CUE_TRANSPARENCY,
        TuningPreferencesDefaults.MIN_NAVIGATION_CUE_TRANSPARENCY,
        TuningPreferencesDefaults.MAX_NAVIGATION_CUE_TRANSPARENCY
    )
    internal val PREF_NAVIGATION_CUE_DISMISS_DURATION_SEC = BoundedPref(
        KEY_NAVIGATION_CUE_DISMISS_DURATION_SEC,
        TuningPreferencesDefaults.DEFAULT_NAVIGATION_CUE_DISMISS_DURATION_SEC,
        TuningPreferencesDefaults.MIN_NAVIGATION_CUE_DISMISS_DURATION_SEC,
        TuningPreferencesDefaults.MAX_NAVIGATION_CUE_DISMISS_DURATION_SEC
    )
    internal val PREF_ELEVATION_SMOOTHING_SIGMA_METERS = BoundedPref(
        KEY_ELEVATION_SMOOTHING_SIGMA_METERS,
        TuningPreferencesDefaults.DEFAULT_ELEVATION_SMOOTHING_SIGMA_METERS,
        TuningPreferencesDefaults.MIN_ELEVATION_SMOOTHING_SIGMA_METERS,
        TuningPreferencesDefaults.MAX_ELEVATION_SMOOTHING_SIGMA_METERS
    )
    internal val PREF_CLUSTER_TOL_ENDPOINTS = BoundedPref(
        KEY_CLUSTER_TOL_ENDPOINTS,
        TuningPreferencesDefaults.CLUSTER_TOL_ENDPOINTS,
        TuningPreferencesDefaults.MIN_CLUSTER_TOL_ENDPOINTS,
        TuningPreferencesDefaults.MAX_CLUSTER_TOL_ENDPOINTS
    )
    internal val PREF_CLUSTER_TOL_APEX = BoundedPref(
        KEY_CLUSTER_TOL_APEX,
        TuningPreferencesDefaults.CLUSTER_TOL_APEX,
        TuningPreferencesDefaults.MIN_CLUSTER_TOL_APEX,
        TuningPreferencesDefaults.MAX_CLUSTER_TOL_APEX
    )
    internal val PREF_CLUSTER_TOL_DISTANCE = BoundedPref(
        KEY_CLUSTER_TOL_DISTANCE,
        TuningPreferencesDefaults.CLUSTER_TOL_DISTANCE,
        TuningPreferencesDefaults.MIN_CLUSTER_TOL_DISTANCE,
        TuningPreferencesDefaults.MAX_CLUSTER_TOL_DISTANCE
    )
    internal val PREF_CLUSTER_TOL_ALTITUDE_POS = BoundedPref(
        KEY_CLUSTER_TOL_ALTITUDE_POS,
        TuningPreferencesDefaults.CLUSTER_TOL_ALTITUDE_POS,
        TuningPreferencesDefaults.MIN_CLUSTER_TOL_ALTITUDE_POS,
        TuningPreferencesDefaults.MAX_CLUSTER_TOL_ALTITUDE_POS
    )
    internal val PREF_CLUSTER_SCORE_THRESHOLD = BoundedPref(
        KEY_CLUSTER_SCORE_THRESHOLD,
        TuningPreferencesDefaults.CLUSTER_SCORE_THRESHOLD,
        TuningPreferencesDefaults.MIN_CLUSTER_SCORE_THRESHOLD,
        TuningPreferencesDefaults.MAX_CLUSTER_SCORE_THRESHOLD
    )
    internal val PREF_KNOWN_LOCATIONS_MIN_STARTS = BoundedPref(
        KEY_KNOWN_LOCATIONS_MIN_STARTS,
        TuningPreferencesDefaults.DEFAULT_KNOWN_LOCATIONS_MIN_STARTS,
        TuningPreferencesDefaults.MIN_KNOWN_LOCATIONS_MIN_STARTS,
        TuningPreferencesDefaults.MAX_KNOWN_LOCATIONS_MIN_STARTS
    )
    internal val PREF_MORNING_CHECK_CUTOFF_HOUR = BoundedPref(
        KEY_MORNING_CHECK_CUTOFF_HOUR,
        TuningPreferencesDefaults.DEFAULT_MORNING_CHECK_CUTOFF_HOUR,
        TuningPreferencesDefaults.MIN_MORNING_CHECK_CUTOFF_HOUR,
        TuningPreferencesDefaults.MAX_MORNING_CHECK_CUTOFF_HOUR
    )
    internal val PREF_DFA_A1_THRESHOLD_T1 = BoundedPref(
        KEY_DFA_A1_THRESHOLD_T1,
        TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T1,
        TuningPreferencesDefaults.MIN_DFA_A1_THRESHOLD,
        TuningPreferencesDefaults.MAX_DFA_A1_THRESHOLD
    )
    internal val PREF_DFA_A1_THRESHOLD_T2 = BoundedPref(
        KEY_DFA_A1_THRESHOLD_T2,
        TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T2,
        TuningPreferencesDefaults.MIN_DFA_A1_THRESHOLD,
        TuningPreferencesDefaults.MAX_DFA_A1_THRESHOLD
    )
    internal val PREF_HRV_ARTIFACT_GATE_THRESHOLD_PERCENT = BoundedPref(
        KEY_HRV_ARTIFACT_GATE_THRESHOLD_PERCENT,
        TuningPreferencesDefaults.DEFAULT_HRV_ARTIFACT_GATE_THRESHOLD_PERCENT,
        TuningPreferencesDefaults.MIN_HRV_ARTIFACT_GATE_THRESHOLD_PERCENT,
        TuningPreferencesDefaults.MAX_HRV_ARTIFACT_GATE_THRESHOLD_PERCENT
    )
    internal val PREF_AUTO_PAUSE_BIKE_SPEED_THRESHOLD = BoundedPref(
        KEY_AUTO_PAUSE_BIKE_SPEED_THRESHOLD,
        TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_BIKE_SPEED_THRESHOLD_METRIC,
        TuningPreferencesDefaults.MIN_AUTO_PAUSE_SPEED_THRESHOLD,
        TuningPreferencesDefaults.MAX_AUTO_PAUSE_SPEED_THRESHOLD
    )
    internal val PREF_AUTO_PAUSE_BIKE_DEBOUNCE_SEC = BoundedPref(
        KEY_AUTO_PAUSE_BIKE_DEBOUNCE_SEC,
        TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_BIKE_DEBOUNCE_SEC,
        TuningPreferencesDefaults.MIN_AUTO_PAUSE_BIKE_DEBOUNCE_SEC,
        TuningPreferencesDefaults.MAX_AUTO_PAUSE_BIKE_DEBOUNCE_SEC
    )
    internal val PREF_AUTO_PAUSE_BIKE_RESUME_DEBOUNCE_SEC = BoundedPref(
        KEY_AUTO_PAUSE_BIKE_RESUME_DEBOUNCE_SEC,
        TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_BIKE_RESUME_DEBOUNCE_SEC,
        TuningPreferencesDefaults.MIN_AUTO_PAUSE_BIKE_RESUME_DEBOUNCE_SEC,
        TuningPreferencesDefaults.MAX_AUTO_PAUSE_BIKE_RESUME_DEBOUNCE_SEC
    )
    internal val PREF_AUTO_PAUSE_RUN_SPEED_THRESHOLD = BoundedPref(
        KEY_AUTO_PAUSE_RUN_SPEED_THRESHOLD,
        TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_RUN_SPEED_THRESHOLD_METRIC,
        TuningPreferencesDefaults.MIN_AUTO_PAUSE_SPEED_THRESHOLD,
        TuningPreferencesDefaults.MAX_AUTO_PAUSE_SPEED_THRESHOLD
    )
    internal val PREF_AUTO_PAUSE_RUN_DEBOUNCE_SEC = BoundedPref(
        KEY_AUTO_PAUSE_RUN_DEBOUNCE_SEC,
        TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_RUN_DEBOUNCE_SEC,
        TuningPreferencesDefaults.MIN_AUTO_PAUSE_RUN_DEBOUNCE_SEC,
        TuningPreferencesDefaults.MAX_AUTO_PAUSE_RUN_DEBOUNCE_SEC
    )
    internal val PREF_AUTO_PAUSE_RUN_RESUME_DEBOUNCE_SEC = BoundedPref(
        KEY_AUTO_PAUSE_RUN_RESUME_DEBOUNCE_SEC,
        TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_RUN_RESUME_DEBOUNCE_SEC,
        TuningPreferencesDefaults.MIN_AUTO_PAUSE_RUN_RESUME_DEBOUNCE_SEC,
        TuningPreferencesDefaults.MAX_AUTO_PAUSE_RUN_RESUME_DEBOUNCE_SEC
    )
    internal val PREF_AUTO_PAUSE_OTHER_SPEED_THRESHOLD = BoundedPref(
        KEY_AUTO_PAUSE_OTHER_SPEED_THRESHOLD,
        TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_OTHER_SPEED_THRESHOLD_METRIC,
        TuningPreferencesDefaults.MIN_AUTO_PAUSE_SPEED_THRESHOLD,
        TuningPreferencesDefaults.MAX_AUTO_PAUSE_SPEED_THRESHOLD
    )
    internal val PREF_AUTO_PAUSE_OTHER_DEBOUNCE_SEC = BoundedPref(
        KEY_AUTO_PAUSE_OTHER_DEBOUNCE_SEC,
        TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_OTHER_DEBOUNCE_SEC,
        TuningPreferencesDefaults.MIN_AUTO_PAUSE_OTHER_DEBOUNCE_SEC,
        TuningPreferencesDefaults.MAX_AUTO_PAUSE_OTHER_DEBOUNCE_SEC
    )
    internal val PREF_AUTO_PAUSE_OTHER_RESUME_DEBOUNCE_SEC = BoundedPref(
        KEY_AUTO_PAUSE_OTHER_RESUME_DEBOUNCE_SEC,
        TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_OTHER_RESUME_DEBOUNCE_SEC,
        TuningPreferencesDefaults.MIN_AUTO_PAUSE_OTHER_RESUME_DEBOUNCE_SEC,
        TuningPreferencesDefaults.MAX_AUTO_PAUSE_OTHER_RESUME_DEBOUNCE_SEC
    )
    internal val PREF_AUTO_PAUSE_SPEED_THRESHOLD_KMH = BoundedPref(
        KEY_AUTO_PAUSE_SPEED_THRESHOLD_KMH,
        TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_SPEED_THRESHOLD_KMH,
        TuningPreferencesDefaults.MIN_AUTO_PAUSE_SPEED_THRESHOLD_KMH,
        TuningPreferencesDefaults.MAX_AUTO_PAUSE_SPEED_THRESHOLD_KMH
    )
    internal val PREF_AUTO_PAUSE_DEBOUNCE_SEC = BoundedPref(
        KEY_AUTO_PAUSE_DEBOUNCE_SEC,
        TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_DEBOUNCE_SEC,
        TuningPreferencesDefaults.MIN_AUTO_PAUSE_DEBOUNCE_SEC,
        TuningPreferencesDefaults.MAX_AUTO_PAUSE_DEBOUNCE_SEC
    )

    internal val ALL_KEYS: List<Preferences.Key<*>> = listOf(
        KEY_ELEVATION_X_AXIS_DOMAIN,
        KEY_TELEMETRY_X_AXIS_DOMAIN,
        KEY_PROFILE_X_AXIS_DOMAIN,
        KEY_COCKPIT_FONT_FAMILY,
        KEY_COCKPIT_FONT_WEIGHT,
        KEY_SENSOR_FIELD_VARIANT,
        KEY_FULL_DIM_FACTOR,
        KEY_MEDIUM_DIM_FACTOR,
        KEY_SLOPE_FLAT,
        KEY_SLOPE_STEEP,
        KEY_WAKEUP_DURATION_SEC,
        KEY_DOWNWARD_DELAY_SEC,
        KEY_GPS_ACCURACY_THRESHOLD,
        KEY_ALTITUDE_FILTER_WINDOW,
        KEY_SLOPE_MIN_SPEED,
        KEY_POST_WORKOUT_ERTS_SMOOTHING,
        KEY_RAW_SENSOR_RETENTION_POLICY,
        KEY_RECORD_SMARTPHONE_RAW_TELEMETRY,
        KEY_PACE_CEILING_MIN_KM,
        KEY_SHOW_LIVE_CLIMBS,
        KEY_CLIMB_MIN_LENGTH_METERS,
        KEY_CLIMB_MIN_GRADIENT_PERCENT,
        KEY_CLIMB_SCORING_FORMULA,
        KEY_TURN_PROMPTS_ENABLED,
        KEY_TURN_AUDIO_ALERTS_ENABLED,
        KEY_TURN_CUE_COUNTDOWN_DISTANCE,
        KEY_OFF_ROUTE_CORRIDOR_THRESHOLD,
        KEY_SENSOR_FIELD_CORNER_RADIUS,
        KEY_SENSOR_FIELD_BORDER_THICKNESS,
        KEY_SENSOR_FIELD_BORDER_CONTRAST,
        KEY_ROUTE_SELECTION_RADIUS_KM,
        KEY_NAVIGATION_CUE_TRANSPARENCY,
        KEY_NAVIGATION_CUE_DISMISS_DURATION_SEC,
        KEY_ELEVATION_SMOOTHING_SIGMA_METERS,
        KEY_MAP_FOLLOW_ME_INITIAL_ZOOM,
        KEY_MAP_FOLLOW_ME_SPEED_ZOOM_ENABLED,
        KEY_MAP_FOLLOW_ME_CRUISING_ZOOM,
        KEY_MAP_FOLLOW_ME_TILT_ANGLE,
        KEY_MAP_FOLLOW_ME_LOOKAHEAD_PADDING_PERCENT,
        KEY_MAP_FOLLOW_ME_SPEED_SMOOTHING_ALPHA,
        KEY_MAP_FOLLOW_ME_BEARING_SMOOTHING_ALPHA,
        KEY_SUPPRESS_ANT_MISSING_ADAPTER_DIALOG,
        KEY_AUTO_FOLLOW_UNIQUE_ROUTE_ENABLED,
        KEY_CLUSTER_TOL_ENDPOINTS,
        KEY_CLUSTER_TOL_APEX,
        KEY_CLUSTER_TOL_DISTANCE,
        KEY_CLUSTER_TOL_ALTITUDE_POS,
        KEY_CLUSTER_USE_SPORT_TYPE,
        KEY_CLUSTER_USE_ALTITUDE_POS,
        KEY_CLUSTER_SCORE_THRESHOLD,
        KEY_CLUSTER_ASK_ON_NEW_DURING_IMPORT,
        KEY_KNOWN_LOCATIONS_MIN_STARTS,
        KEY_HAS_SEEN_STOP_TRACKING_HINT,
        KEY_HAS_COMPLETED_PERMISSION_ONBOARDING,
        KEY_HAS_DISMISSED_BACKGROUND_RELIABILITY_PROMPT,
        KEY_AUTO_PAUSE_BIKE_ENABLED,
        KEY_AUTO_PAUSE_RUN_ENABLED,
        KEY_AUTO_PAUSE_OTHER_ENABLED,
        KEY_START_IN_AUTO_PAUSE_ENABLED,
        KEY_AUTO_PAUSE_BIKE_SPEED_THRESHOLD,
        KEY_AUTO_PAUSE_BIKE_DEBOUNCE_SEC,
        KEY_AUTO_PAUSE_BIKE_RESUME_DEBOUNCE_SEC,
        KEY_AUTO_PAUSE_RUN_SPEED_THRESHOLD,
        KEY_AUTO_PAUSE_RUN_DEBOUNCE_SEC,
        KEY_AUTO_PAUSE_RUN_RESUME_DEBOUNCE_SEC,
        KEY_AUTO_PAUSE_OTHER_SPEED_THRESHOLD,
        KEY_AUTO_PAUSE_OTHER_DEBOUNCE_SEC,
        KEY_AUTO_PAUSE_OTHER_RESUME_DEBOUNCE_SEC,
        KEY_AUTO_PAUSE_SPEED_THRESHOLD_KMH,
        KEY_AUTO_PAUSE_DEBOUNCE_SEC,
        KEY_ENABLE_COGGAN_POWER_METRICS,
        KEY_SHOW_COGGAN_POWER_IN_WORKOUT_SUMMARY,
        KEY_ENABLE_PMC_MODEL,
        KEY_ENABLE_AEROBIC_EFFICIENCY_MODEL,
        KEY_SHOW_AEROBIC_EFFICIENCY_IN_WORKOUT_SUMMARY,
        KEY_ENABLE_CRITICAL_POWER_MODEL,
        KEY_SHOW_CRITICAL_POWER_IN_WORKOUT_SUMMARY,
        KEY_ENABLE_CARDIO_POWER_DYNAMICS,
        KEY_SHOW_CARDIO_POWER_IN_WORKOUT_SUMMARY,
        KEY_ENABLE_MORNING_SLEEP_AND_WELLNESS,
        KEY_ENABLE_SLEEP_DURATION_AND_QUALITY,
        KEY_SLEEP_INPUT_MODE,
        KEY_LAST_SLEEP_BEDTIME_MIN,
        KEY_LAST_SLEEP_WAKE_MIN,
        KEY_ENABLE_MORNING_ENERGY,
        KEY_ENABLE_MUSCLE_SORENESS,
        KEY_ENABLE_CONTEXT_TAGS,
        KEY_SHOW_MORNING_CHECK_ON_START_SCREEN,
        KEY_MORNING_CHECK_CUTOFF_HOUR,
        KEY_DFA_A1_THRESHOLD_T1,
        KEY_DFA_A1_THRESHOLD_T2,
        KEY_RADAR_OVERLAY_MODE,
        KEY_RADAR_EDGE_SIDE,
        KEY_RADAR_SMART_OVERLAY_VEHICLE_STYLE,
        KEY_RADAR_AUDIO_ALERT_MODE,
        KEY_RADAR_ALERT_VOLUME,
        KEY_RADAR_SPEAKER_BOOST,
        KEY_RADAR_AUDIO_ROUTE,
        KEY_RADAR_HAPTIC_ALERT,
        KEY_RADAR_LIGHT_DEFAULT_MODE,
        KEY_RADAR_LIGHT_CONTROL_MODE,
        KEY_RADAR_HW_THREAT_FLASH_IN_OFF,
        KEY_RADAR_HW_THREAT_FLASH_IN_AUTO,
        KEY_RADAR_HW_THREAT_FLASH_IN_FIXED,
        KEY_RADAR_BRAKE_LIGHT_ENABLED,
        KEY_RADAR_PELOTON_AUDIO_SYNC,
        KEY_RADAR_SMART_URBAN_MUTE,
        KEY_RADAR_SPATIAL_AUDIO_ENABLED,
        KEY_RADAR_SPEED_PITCH_MODULATION,
        KEY_RADAR_TRAFFIC_ORIENTATION,
        KEY_RADAR_LANE_CHANGE_TICK_ENABLED,
        KEY_RADAR_CLOSE_PASS_THRESHOLD,
        KEY_DEFAULT_POOL_LENGTH_METERS,
        KEY_DEFAULT_POOL_LENGTH_UNIT,
        KEY_CAR_DRIVING_REMINDER_ENABLED,
        KEY_CAR_DRIVING_REMINDER_AUDIO_ENABLED,
        KEY_SHOW_STEP_LENGTH,
        KEY_SHOW_VERTICAL_OSCILLATION,
        KEY_SHOW_GROUND_CONTACT_TIME,
        KEY_SHOW_VERTICAL_RATIO,
        KEY_SHOW_GROUND_CONTACT_BALANCE
    )

    internal val LEGACY_CLUSTER_SP_KEYS = listOf(
        TrainingApplication.SP_CLUSTER_TOL_ENDPOINTS,
        TrainingApplication.SP_CLUSTER_TOL_APEX,
        TrainingApplication.SP_CLUSTER_TOL_DISTANCE,
        TrainingApplication.SP_CLUSTER_TOL_ALTITUDE_POS,
        TrainingApplication.SP_CLUSTER_USE_SPORT_TYPE,
        TrainingApplication.SP_CLUSTER_USE_ALTITUDE_POS,
        TrainingApplication.SP_CLUSTER_SCORE_THRESHOLD
    )
}

/**
 * Pure DataStore codec, migration logic, and validation clamps extracted from
 * [TuningPreferencesDataStore] (`REQ-ARC-012.3`).
 */
@Suppress("DEPRECATION")
internal object TuningConfigCodec {

    private val keys = TuningPreferencesDataStore

    fun clampMediumDim(raw: Float, clampedFullDim: Float): Float =
        raw.coerceIn(clampedFullDim, TuningPreferencesDefaults.MAX_MEDIUM_DIM_FACTOR)

    fun clampSlopeSteep(raw: Float, clampedSlopeFlat: Float): Float =
        raw.coerceIn(clampedSlopeFlat, TuningPreferencesDefaults.MAX_SLOPE_STEEP)

    fun clampNavCueDismiss(durationSec: Int): Int =
        if (durationSec == 0) {
            TuningPreferencesDefaults.DEFAULT_NAVIGATION_CUE_DISMISS_DURATION_SEC
        } else {
            keys.PREF_NAVIGATION_CUE_DISMISS_DURATION_SEC.clamp(durationSec)
        }

    fun clampDfaA1Pair(t1: Float, t2: Float): Pair<Float, Float> {
        var clampedT1 = keys.PREF_DFA_A1_THRESHOLD_T1.clamp(t1)
        var clampedT2 = keys.PREF_DFA_A1_THRESHOLD_T2.clamp(t2)
        val gap = TuningPreferencesDefaults.MIN_DFA_A1_THRESHOLD_GAP
        if (clampedT1 < clampedT2 + gap) {
            if (clampedT2 + gap <= TuningPreferencesDefaults.MAX_DFA_A1_THRESHOLD) {
                clampedT1 = clampedT2 + gap
            } else {
                clampedT2 = (clampedT1 - gap).coerceAtLeast(TuningPreferencesDefaults.MIN_DFA_A1_THRESHOLD)
            }
        }
        return clampedT1 to clampedT2
    }

    fun resolveRadarOverlayMode(prefs: Preferences): RadarOverlayMode {
        val rawMode = prefs[keys.KEY_RADAR_OVERLAY_MODE]
        return when {
            rawMode != null -> safeEnumValueOf(rawMode, TuningPreferencesDefaults.RADAR_OVERLAY_MODE)
            safeEnumValueOf(
                prefs[keys.KEY_RADAR_EDGE_SIDE],
                TuningPreferencesDefaults.RADAR_EDGE_SIDE
            ) == RadarEdgeSide.FULL_SCREEN -> RadarOverlayMode.SMART_OVERLAY
            else -> TuningPreferencesDefaults.RADAR_OVERLAY_MODE
        }
    }

    fun resolveRadarEdgeSide(prefs: Preferences): RadarEdgeSide {
        val parsed = safeEnumValueOf(prefs[keys.KEY_RADAR_EDGE_SIDE], TuningPreferencesDefaults.RADAR_EDGE_SIDE)
        return if (parsed == RadarEdgeSide.FULL_SCREEN) TuningPreferencesDefaults.RADAR_EDGE_SIDE else parsed
    }

    fun resolveRadarSmartOverlayVehicleStyle(prefs: Preferences): RadarSmartOverlayVehicleStyle =
        safeEnumValueOf(
            prefs[keys.KEY_RADAR_SMART_OVERLAY_VEHICLE_STYLE],
            TuningPreferencesDefaults.RADAR_SMART_OVERLAY_VEHICLE_STYLE
        )

    fun resolveRadarLightControlMode(prefs: Preferences): RadarLightControlMode {
        val rawControlModeStr = prefs[keys.KEY_RADAR_LIGHT_CONTROL_MODE]
        return if (rawControlModeStr != null) {
            safeEnumValueOf(rawControlModeStr, TuningPreferencesDefaults.RADAR_LIGHT_CONTROL_MODE)
        } else {
            TuningPreferencesDefaults.RADAR_LIGHT_CONTROL_MODE
        }
    }

    fun resolveRadarLightAutoMode(prefs: Preferences): Boolean =
        resolveRadarLightControlMode(prefs) == RadarLightControlMode.SMART_AUTOMATION

    fun resolveRadarLightDefaultMode(prefs: Preferences): RadarLightMode {
        val raw = prefs[keys.KEY_RADAR_LIGHT_DEFAULT_MODE]
        return when {
            raw != null -> safeEnumValueOf(raw, TuningPreferencesDefaults.RADAR_LIGHT_DEFAULT_MODE)
            resolveRadarLightControlMode(prefs) == RadarLightControlMode.MANUAL -> RadarLightMode.OFF
            else -> TuningPreferencesDefaults.RADAR_LIGHT_DEFAULT_MODE
        }
    }

    fun migrateLegacyRadarLightPreferences(prefs: MutablePreferences) {
        if (keys.LEGACY_RADAR_LIGHT_KEYS.none { prefs.contains(it) }) return
        val resolvedControlMode = resolveLegacyRadarControlMode(prefs)
        prefs[keys.KEY_RADAR_LIGHT_CONTROL_MODE] = resolvedControlMode.name
        if (prefs[keys.KEY_RADAR_LIGHT_DEFAULT_MODE] == null &&
            resolvedControlMode == RadarLightControlMode.MANUAL
        ) {
            prefs[keys.KEY_RADAR_LIGHT_DEFAULT_MODE] = RadarLightMode.OFF.name
        }
        keys.LEGACY_RADAR_LIGHT_KEYS.forEach { prefs.remove(it) }
    }

    private fun resolveLegacyRadarControlMode(prefs: MutablePreferences): RadarLightControlMode {
        val rawControl = prefs[keys.KEY_RADAR_LIGHT_CONTROL_MODE]
        if (rawControl != null) {
            return safeEnumValueOf(rawControl, TuningPreferencesDefaults.RADAR_LIGHT_CONTROL_MODE)
        }
        val legacyAutoMode = prefs[keys.KEY_RADAR_LIGHT_AUTO_MODE]
        return when {
            legacyAutoMode == true -> RadarLightControlMode.SMART_AUTOMATION
            legacyAutoMode == false -> RadarLightControlMode.FIXED_WORKOUT_MODE
            prefs[keys.KEY_RADAR_SMART_LIGHT_AUTOMATION] == true -> RadarLightControlMode.SMART_AUTOMATION
            prefs[keys.KEY_RADAR_AUTO_LIGHT_CONTROL] == false -> RadarLightControlMode.MANUAL
            else -> RadarLightControlMode.FIXED_WORKOUT_MODE
        }
    }

    fun purgeLegacyMapCameraKeys(prefs: MutablePreferences) {
        keys.LEGACY_MAP_CAMERA_KEYS.forEach { prefs.remove(it) }
    }

    fun mapFollowMePreferences(): FollowMeCameraPreferences = FollowMeCameraPreferences(
        initialZoom = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_INITIAL_ZOOM,
        speedZoomEnabled = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_SPEED_ZOOM_ENABLED,
        cruisingZoom = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_CRUISING_ZOOM,
        tiltAngle = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_TILT_ANGLE,
        lookaheadPaddingPercent = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_LOOKAHEAD_PADDING_PERCENT,
        speedSmoothingAlpha = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_SPEED_SMOOTHING_ALPHA,
        bearingSmoothingAlpha = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_BEARING_SMOOTHING_ALPHA,
        minZoom = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_MIN_ZOOM
    )

    fun mapAutoPausePreferences(prefs: Preferences): AutoPausePreferences {
        val legacyThreshold = prefs[keys.KEY_AUTO_PAUSE_SPEED_THRESHOLD_KMH]?.roundToInt()
        val legacyDebounce = prefs[keys.KEY_AUTO_PAUSE_DEBOUNCE_SEC]
        return AutoPausePreferences(
            bikeEnabled = prefs[keys.KEY_AUTO_PAUSE_BIKE_ENABLED]
                ?: TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_BIKE_ENABLED,
            runEnabled = prefs[keys.KEY_AUTO_PAUSE_RUN_ENABLED]
                ?: TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_RUN_ENABLED,
            otherEnabled = prefs[keys.KEY_AUTO_PAUSE_OTHER_ENABLED]
                ?: TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_OTHER_ENABLED,
            startInAutoPauseEnabled = prefs[keys.KEY_START_IN_AUTO_PAUSE_ENABLED]
                ?: TuningPreferencesDefaults.DEFAULT_START_IN_AUTO_PAUSE_ENABLED,
            bikeSpeedThreshold = keys.PREF_AUTO_PAUSE_BIKE_SPEED_THRESHOLD.read(
                prefs,
                legacyThreshold ?: keys.PREF_AUTO_PAUSE_BIKE_SPEED_THRESHOLD.default
            ),
            bikeDebounceSec = keys.PREF_AUTO_PAUSE_BIKE_DEBOUNCE_SEC.read(
                prefs,
                legacyDebounce ?: keys.PREF_AUTO_PAUSE_BIKE_DEBOUNCE_SEC.default
            ),
            bikeResumeDebounceSec = keys.PREF_AUTO_PAUSE_BIKE_RESUME_DEBOUNCE_SEC.read(prefs),
            runSpeedThreshold = keys.PREF_AUTO_PAUSE_RUN_SPEED_THRESHOLD.read(
                prefs,
                legacyThreshold ?: keys.PREF_AUTO_PAUSE_RUN_SPEED_THRESHOLD.default
            ),
            runDebounceSec = keys.PREF_AUTO_PAUSE_RUN_DEBOUNCE_SEC.read(
                prefs,
                legacyDebounce ?: keys.PREF_AUTO_PAUSE_RUN_DEBOUNCE_SEC.default
            ),
            runResumeDebounceSec = keys.PREF_AUTO_PAUSE_RUN_RESUME_DEBOUNCE_SEC.read(prefs),
            otherSpeedThreshold = keys.PREF_AUTO_PAUSE_OTHER_SPEED_THRESHOLD.read(
                prefs,
                legacyThreshold ?: keys.PREF_AUTO_PAUSE_OTHER_SPEED_THRESHOLD.default
            ),
            otherDebounceSec = keys.PREF_AUTO_PAUSE_OTHER_DEBOUNCE_SEC.read(
                prefs,
                legacyDebounce ?: keys.PREF_AUTO_PAUSE_OTHER_DEBOUNCE_SEC.default
            ),
            otherResumeDebounceSec = keys.PREF_AUTO_PAUSE_OTHER_RESUME_DEBOUNCE_SEC.read(prefs)
        )
    }

    @VisibleForTesting
    fun createPreferencesMigration(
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
                val hasLegacyDataStoreKey = keys.LEGACY_RADAR_LIGHT_KEYS.any { currentData.contains(it) } ||
                    keys.LEGACY_MAP_CAMERA_KEYS.any { currentData.contains(it) } ||
                    currentData.contains(keys.LEGACY_KEY_RADAR_CLEAR_MODE) ||
                    currentData.contains(keys.LEGACY_KEY_RADAR_FULL_SCREEN_MARKER_STYLE)
                return hasLegacyDataStoreKey ||
                    (resolveSp()?.let { sp -> keys.LEGACY_CLUSTER_SP_KEYS.any { sp.contains(it) } } == true)
            }

            override suspend fun migrate(currentData: Preferences): Preferences {
                val mutable = currentData.toMutablePreferences()
                migrateLegacyRadarLightPreferences(mutable)
                purgeLegacyMapCameraKeys(mutable)
                mutable.remove(keys.LEGACY_KEY_RADAR_CLEAR_MODE)
                mutable.remove(keys.LEGACY_KEY_RADAR_FULL_SCREEN_MARKER_STYLE)
                resolveSp()?.let { migrateLegacyClusterPrefs(mutable, it) }
                return mutable.toPreferences()
            }

            override suspend fun cleanUp() {
                val sp = resolveSp() ?: return
                if (keys.LEGACY_CLUSTER_SP_KEYS.none { sp.contains(it) }) return
                val editor = sp.edit()
                keys.LEGACY_CLUSTER_SP_KEYS.forEach { editor.remove(it) }
                editor.apply()
            }
        }
    }

    private fun migrateLegacyClusterPrefs(mutable: MutablePreferences, sp: SharedPreferences) {
        migrateFloatPref(
            mutable,
            sp,
            keys.PREF_CLUSTER_TOL_ENDPOINTS,
            TrainingApplication.SP_CLUSTER_TOL_ENDPOINTS,
            TuningPreferencesDefaults.CLUSTER_TOL_ENDPOINTS
        )
        migrateFloatPref(
            mutable,
            sp,
            keys.PREF_CLUSTER_TOL_APEX,
            TrainingApplication.SP_CLUSTER_TOL_APEX,
            TuningPreferencesDefaults.CLUSTER_TOL_APEX
        )
        migrateFloatPref(
            mutable,
            sp,
            keys.PREF_CLUSTER_TOL_DISTANCE,
            TrainingApplication.SP_CLUSTER_TOL_DISTANCE,
            TuningPreferencesDefaults.CLUSTER_TOL_DISTANCE
        )
        migrateFloatPref(
            mutable,
            sp,
            keys.PREF_CLUSTER_TOL_ALTITUDE_POS,
            TrainingApplication.SP_CLUSTER_TOL_ALTITUDE_POS,
            TuningPreferencesDefaults.CLUSTER_TOL_ALTITUDE_POS
        )
        migrateFloatPref(
            mutable,
            sp,
            keys.PREF_CLUSTER_SCORE_THRESHOLD,
            TrainingApplication.SP_CLUSTER_SCORE_THRESHOLD,
            TuningPreferencesDefaults.CLUSTER_SCORE_THRESHOLD
        )
        migrateBooleanPref(
            mutable,
            sp,
            keys.KEY_CLUSTER_USE_SPORT_TYPE,
            TrainingApplication.SP_CLUSTER_USE_SPORT_TYPE,
            TuningPreferencesDefaults.CLUSTER_USE_SPORT_TYPE
        )
        migrateBooleanPref(
            mutable,
            sp,
            keys.KEY_CLUSTER_USE_ALTITUDE_POS,
            TrainingApplication.SP_CLUSTER_USE_ALTITUDE_POS,
            TuningPreferencesDefaults.CLUSTER_USE_ALTITUDE_POS
        )
    }

    private fun migrateFloatPref(
        mutable: MutablePreferences,
        sp: SharedPreferences,
        pref: BoundedPref<Float>,
        legacyKey: String,
        defaultValue: Float
    ) {
        if (!mutable.contains(pref.key) && sp.contains(legacyKey)) {
            pref.write(mutable, sp.getFloat(legacyKey, defaultValue))
        }
    }

    private fun migrateBooleanPref(
        mutable: MutablePreferences,
        sp: SharedPreferences,
        key: Preferences.Key<Boolean>,
        legacyKey: String,
        defaultValue: Boolean
    ) {
        if (!mutable.contains(key) && sp.contains(legacyKey)) {
            mutable[key] = sp.getBoolean(legacyKey, defaultValue)
        }
    }

    fun mapPreferencesToConfig(prefs: Preferences): TuningConfig {
        val base = mapCoreAndCockpitConfig(prefs)
        val withNav = applyNavigationAndAutoPauseConfig(base, prefs)
        val withCluster = applyClusterAndPowerConfig(withNav, prefs)
        val withWellness = applyWellnessAndHrvConfig(withCluster, prefs)
        val withRadar = applyRadarAudioAndLightConfig(withWellness, prefs)
        return applyRadarAssistAndSportConfig(withRadar, prefs)
    }

    private fun mapCoreAndCockpitConfig(prefs: Preferences): TuningConfig {
        val clampedFullDim = keys.PREF_FULL_DIM_FACTOR.read(prefs)
        val clampedSlopeFlat = keys.PREF_SLOPE_FLAT.read(prefs)
        val rawElevation = prefs[keys.KEY_ELEVATION_X_AXIS_DOMAIN] ?: prefs[keys.KEY_PROFILE_X_AXIS_DOMAIN]
        return TuningConfig(
            elevationXAxisDomain = safeEnumValueOf(rawElevation, TuningPreferencesDefaults.ELEVATION_X_AXIS_DOMAIN),
            telemetryXAxisDomain = safeEnumValueOf(
                prefs[keys.KEY_TELEMETRY_X_AXIS_DOMAIN],
                TuningPreferencesDefaults.TELEMETRY_X_AXIS_DOMAIN
            ),
            cockpitFontFamily = safeEnumValueOf(
                prefs[keys.KEY_COCKPIT_FONT_FAMILY],
                TuningPreferencesDefaults.COCKPIT_FONT_FAMILY
            ),
            cockpitFontWeight = safeEnumValueOf(
                prefs[keys.KEY_COCKPIT_FONT_WEIGHT],
                TuningPreferencesDefaults.COCKPIT_FONT_WEIGHT
            ),
            sensorFieldVariant = SensorFieldVariant.fromStorage(prefs[keys.KEY_SENSOR_FIELD_VARIANT]),
            fullDimFactor = clampedFullDim,
            mediumDimFactor = clampMediumDim(
                prefs[keys.KEY_MEDIUM_DIM_FACTOR] ?: keys.PREF_MEDIUM_DIM_FACTOR.default,
                clampedFullDim
            ),
            slopeFlatThreshold = clampedSlopeFlat,
            slopeSteepThreshold = clampSlopeSteep(
                prefs[keys.KEY_SLOPE_STEEP] ?: keys.PREF_SLOPE_STEEP.default,
                clampedSlopeFlat
            ),
            wakeupDurationSec = keys.PREF_WAKEUP_DURATION_SEC.read(prefs),
            downwardDelaySec = keys.PREF_DOWNWARD_DELAY_SEC.read(prefs),
            gpsAccuracyThresholdMeters = keys.PREF_GPS_ACCURACY_THRESHOLD.read(prefs),
            altitudeFilterWindowSec = keys.PREF_ALTITUDE_FILTER_WINDOW.read(prefs),
            slopeMinSpeedMps = keys.PREF_SLOPE_MIN_SPEED.read(prefs),
            postWorkoutErtsSmoothingEnabled = prefs[keys.KEY_POST_WORKOUT_ERTS_SMOOTHING]
                ?: TuningPreferencesDefaults.DEFAULT_POST_WORKOUT_ERTS_SMOOTHING_ENABLED,
            rawSensorRetentionPolicy = safeEnumValueOf(
                prefs[keys.KEY_RAW_SENSOR_RETENTION_POLICY],
                TuningPreferencesDefaults.RAW_SENSOR_RETENTION_POLICY
            ),
            recordSmartphoneRawTelemetryEnabled = prefs[keys.KEY_RECORD_SMARTPHONE_RAW_TELEMETRY]
                ?: TuningPreferencesDefaults.DEFAULT_RECORD_SMARTPHONE_RAW_TELEMETRY_ENABLED,
            paceCeilingMinKm = keys.PREF_PACE_CEILING_MIN_KM.read(prefs),
            sensorFieldCornerRadius = keys.PREF_SENSOR_FIELD_CORNER_RADIUS.read(prefs),
            sensorFieldBorderThickness = keys.PREF_SENSOR_FIELD_BORDER_THICKNESS.read(prefs),
            sensorFieldBorderContrast = keys.PREF_SENSOR_FIELD_BORDER_CONTRAST.read(prefs),
            suppressAntMissingAdapterDialog = prefs[keys.KEY_SUPPRESS_ANT_MISSING_ADAPTER_DIALOG]
                ?: TuningPreferencesDefaults.SUPPRESS_ANT_MISSING_ADAPTER_DIALOG
        )
    }

    private fun applyNavigationAndAutoPauseConfig(base: TuningConfig, prefs: Preferences): TuningConfig {
        val autoPause = mapAutoPausePreferences(prefs)
        return base.copy(
            showLiveClimbs = prefs[keys.KEY_SHOW_LIVE_CLIMBS] ?: TuningPreferencesDefaults.SHOW_LIVE_CLIMBS,
            climbMinLengthMeters = prefs[keys.KEY_CLIMB_MIN_LENGTH_METERS]
                ?: TuningPreferencesDefaults.CLIMB_MIN_LENGTH_METERS,
            climbMinGradientPercent = prefs[keys.KEY_CLIMB_MIN_GRADIENT_PERCENT]
                ?: TuningPreferencesDefaults.CLIMB_MIN_GRADIENT_PERCENT,
            climbScoringFormula = safeEnumValueOf(
                prefs[keys.KEY_CLIMB_SCORING_FORMULA],
                TuningPreferencesDefaults.DEFAULT_CLIMB_SCORING_FORMULA
            ),
            turnPromptsEnabled = prefs[keys.KEY_TURN_PROMPTS_ENABLED]
                ?: TuningPreferencesDefaults.TURN_PROMPTS_ENABLED,
            turnAudioAlertsEnabled = prefs[keys.KEY_TURN_AUDIO_ALERTS_ENABLED]
                ?: TuningPreferencesDefaults.TURN_AUDIO_ALERTS_ENABLED,
            turnCueCountdownDistanceMeters = keys.PREF_TURN_CUE_COUNTDOWN_DISTANCE.read(prefs),
            offRouteCorridorThresholdMeters = keys.PREF_OFF_ROUTE_CORRIDOR_THRESHOLD.read(prefs),
            routeSelectionRadiusKm = keys.PREF_ROUTE_SELECTION_RADIUS_KM.read(prefs),
            navigationCueTransparency = keys.PREF_NAVIGATION_CUE_TRANSPARENCY.read(prefs),
            navigationCueDismissDurationSec = clampNavCueDismiss(
                prefs[keys.KEY_NAVIGATION_CUE_DISMISS_DURATION_SEC]
                    ?: keys.PREF_NAVIGATION_CUE_DISMISS_DURATION_SEC.default
            ),
            elevationSmoothingSigmaMeters = keys.PREF_ELEVATION_SMOOTHING_SIGMA_METERS.read(prefs),
            autoFollowUniqueRouteEnabled = prefs[keys.KEY_AUTO_FOLLOW_UNIQUE_ROUTE_ENABLED]
                ?: TuningPreferencesDefaults.DEFAULT_AUTO_FOLLOW_UNIQUE_ROUTE_ENABLED,
            autoPauseBikeEnabled = autoPause.bikeEnabled,
            autoPauseRunEnabled = autoPause.runEnabled,
            autoPauseOtherEnabled = autoPause.otherEnabled,
            startInAutoPauseEnabled = autoPause.startInAutoPauseEnabled,
            autoPauseBikeSpeedThreshold = autoPause.bikeSpeedThreshold,
            autoPauseBikeDebounceSec = autoPause.bikeDebounceSec,
            autoPauseBikeResumeDebounceSec = autoPause.bikeResumeDebounceSec,
            autoPauseRunSpeedThreshold = autoPause.runSpeedThreshold,
            autoPauseRunDebounceSec = autoPause.runDebounceSec,
            autoPauseRunResumeDebounceSec = autoPause.runResumeDebounceSec,
            autoPauseOtherSpeedThreshold = autoPause.otherSpeedThreshold,
            autoPauseOtherDebounceSec = autoPause.otherDebounceSec,
            autoPauseOtherResumeDebounceSec = autoPause.otherResumeDebounceSec,
            autoPauseSpeedThresholdKmh = autoPause.bikeSpeedThreshold.toFloat(),
            autoPauseDebounceSec = autoPause.bikeDebounceSec
        )
    }

    private fun applyClusterAndPowerConfig(base: TuningConfig, prefs: Preferences): TuningConfig = base.copy(
        clusterTolEndpoints = keys.PREF_CLUSTER_TOL_ENDPOINTS.read(prefs),
        clusterTolApex = keys.PREF_CLUSTER_TOL_APEX.read(prefs),
        clusterTolDistance = keys.PREF_CLUSTER_TOL_DISTANCE.read(prefs),
        clusterTolAltitudePos = keys.PREF_CLUSTER_TOL_ALTITUDE_POS.read(prefs),
        clusterUseSportType = prefs[keys.KEY_CLUSTER_USE_SPORT_TYPE]
            ?: TuningPreferencesDefaults.CLUSTER_USE_SPORT_TYPE,
        clusterUseAltitudePos = prefs[keys.KEY_CLUSTER_USE_ALTITUDE_POS]
            ?: TuningPreferencesDefaults.CLUSTER_USE_ALTITUDE_POS,
        clusterScoreThreshold = keys.PREF_CLUSTER_SCORE_THRESHOLD.read(prefs),
        askOnNewClusterDuringImport = prefs[keys.KEY_CLUSTER_ASK_ON_NEW_DURING_IMPORT]
            ?: TuningPreferencesDefaults.CLUSTER_ASK_ON_NEW_DURING_IMPORT,
        knownLocationsMinStarts = keys.PREF_KNOWN_LOCATIONS_MIN_STARTS.read(prefs),
        enableCogganPowerMetrics = prefs[keys.KEY_ENABLE_COGGAN_POWER_METRICS]
            ?: TuningPreferencesDefaults.DEFAULT_ENABLE_COGGAN_POWER_METRICS,
        showCogganPowerInWorkoutSummary = prefs[keys.KEY_SHOW_COGGAN_POWER_IN_WORKOUT_SUMMARY]
            ?: TuningPreferencesDefaults.DEFAULT_SHOW_COGGAN_POWER_IN_WORKOUT_SUMMARY,
        enablePmcModel = prefs[keys.KEY_ENABLE_PMC_MODEL] ?: TuningPreferencesDefaults.DEFAULT_ENABLE_PMC_MODEL,
        enableAerobicEfficiencyModel = prefs[keys.KEY_ENABLE_AEROBIC_EFFICIENCY_MODEL]
            ?: TuningPreferencesDefaults.DEFAULT_ENABLE_AEROBIC_EFFICIENCY_MODEL,
        showAerobicEfficiencyInWorkoutSummary = prefs[keys.KEY_SHOW_AEROBIC_EFFICIENCY_IN_WORKOUT_SUMMARY]
            ?: TuningPreferencesDefaults.DEFAULT_SHOW_AEROBIC_EFFICIENCY_IN_WORKOUT_SUMMARY,
        enableCriticalPowerModel = prefs[keys.KEY_ENABLE_CRITICAL_POWER_MODEL]
            ?: TuningPreferencesDefaults.DEFAULT_ENABLE_CRITICAL_POWER_MODEL,
        showCriticalPowerInWorkoutSummary = prefs[keys.KEY_SHOW_CRITICAL_POWER_IN_WORKOUT_SUMMARY]
            ?: TuningPreferencesDefaults.DEFAULT_SHOW_CRITICAL_POWER_IN_WORKOUT_SUMMARY,
        enableCardioPowerDynamics = prefs[keys.KEY_ENABLE_CARDIO_POWER_DYNAMICS]
            ?: TuningPreferencesDefaults.DEFAULT_ENABLE_CARDIO_POWER_DYNAMICS,
        showCardioPowerInWorkoutSummary = prefs[keys.KEY_SHOW_CARDIO_POWER_IN_WORKOUT_SUMMARY]
            ?: TuningPreferencesDefaults.DEFAULT_SHOW_CARDIO_POWER_IN_WORKOUT_SUMMARY
    )

    private fun applyWellnessAndHrvConfig(base: TuningConfig, prefs: Preferences): TuningConfig = base.copy(
        enableMorningSleepAndWellness = prefs[keys.KEY_ENABLE_MORNING_SLEEP_AND_WELLNESS]
            ?: TuningPreferencesDefaults.DEFAULT_ENABLE_MORNING_SLEEP_AND_WELLNESS,
        enableSleepDurationAndQuality = prefs[keys.KEY_ENABLE_SLEEP_DURATION_AND_QUALITY]
            ?: TuningPreferencesDefaults.DEFAULT_ENABLE_SLEEP_DURATION_AND_QUALITY,
        sleepInputMode = SleepInputMode.fromNameOrDefault(prefs[keys.KEY_SLEEP_INPUT_MODE]),
        enableMorningEnergy = prefs[keys.KEY_ENABLE_MORNING_ENERGY]
            ?: TuningPreferencesDefaults.DEFAULT_ENABLE_MORNING_ENERGY,
        enableMuscleSoreness = prefs[keys.KEY_ENABLE_MUSCLE_SORENESS]
            ?: TuningPreferencesDefaults.DEFAULT_ENABLE_MUSCLE_SORENESS,
        enableContextTags = prefs[keys.KEY_ENABLE_CONTEXT_TAGS]
            ?: TuningPreferencesDefaults.DEFAULT_ENABLE_CONTEXT_TAGS,
        showMorningCheckOnStartScreen = prefs[keys.KEY_SHOW_MORNING_CHECK_ON_START_SCREEN]
            ?: TuningPreferencesDefaults.DEFAULT_SHOW_MORNING_CHECK_ON_START_SCREEN,
        morningCheckCutoffHour = keys.PREF_MORNING_CHECK_CUTOFF_HOUR.read(prefs),
        dfaA1ThresholdT1 = prefs[keys.KEY_DFA_A1_THRESHOLD_T1]
            ?: TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T1,
        dfaA1ThresholdT2 = prefs[keys.KEY_DFA_A1_THRESHOLD_T2]
            ?: TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T2,
        hrvArtifactGateThresholdPercent = prefs[keys.KEY_HRV_ARTIFACT_GATE_THRESHOLD_PERCENT]
            ?: TuningPreferencesDefaults.DEFAULT_HRV_ARTIFACT_GATE_THRESHOLD_PERCENT
    )

    private fun applyRadarAudioAndLightConfig(base: TuningConfig, prefs: Preferences): TuningConfig = base.copy(
        radarOverlayMode = resolveRadarOverlayMode(prefs),
        radarEdgeSide = resolveRadarEdgeSide(prefs),
        radarSmartOverlayVehicleStyle = resolveRadarSmartOverlayVehicleStyle(prefs),
        radarAudioAlertMode = safeEnumValueOf(
            prefs[keys.KEY_RADAR_AUDIO_ALERT_MODE],
            TuningPreferencesDefaults.RADAR_AUDIO_ALERT_MODE
        ),
        radarAlertVolume = keys.PREF_RADAR_ALERT_VOLUME.read(prefs),
        radarSpeakerBoost = prefs[keys.KEY_RADAR_SPEAKER_BOOST] ?: TuningPreferencesDefaults.RADAR_SPEAKER_BOOST,
        radarAudioRoute = safeEnumValueOf(
            prefs[keys.KEY_RADAR_AUDIO_ROUTE],
            TuningPreferencesDefaults.RADAR_AUDIO_ROUTE
        ),
        radarHapticAlert = prefs[keys.KEY_RADAR_HAPTIC_ALERT] ?: TuningPreferencesDefaults.RADAR_HAPTIC_ALERT,
        radarLightDefaultMode = resolveRadarLightDefaultMode(prefs),
        radarLightControlMode = resolveRadarLightControlMode(prefs),
        radarHardwareThreatFlashInOff = prefs[keys.KEY_RADAR_HW_THREAT_FLASH_IN_OFF]
            ?: TuningPreferencesDefaults.RADAR_HARDWARE_THREAT_FLASH_IN_OFF,
        radarHardwareThreatFlashInAuto = prefs[keys.KEY_RADAR_HW_THREAT_FLASH_IN_AUTO]
            ?: TuningPreferencesDefaults.RADAR_HARDWARE_THREAT_FLASH_IN_AUTO,
        radarHardwareThreatFlashInFixed = prefs[keys.KEY_RADAR_HW_THREAT_FLASH_IN_FIXED]
            ?: TuningPreferencesDefaults.RADAR_HARDWARE_THREAT_FLASH_IN_FIXED,
        radarBrakeLightEnabled = prefs[keys.KEY_RADAR_BRAKE_LIGHT_ENABLED]
            ?: TuningPreferencesDefaults.RADAR_BRAKE_LIGHT_ENABLED
    )

    private fun applyRadarAssistAndSportConfig(base: TuningConfig, prefs: Preferences): TuningConfig = base.copy(
        radarPelotonAudioSync = prefs[keys.KEY_RADAR_PELOTON_AUDIO_SYNC]
            ?: TuningPreferencesDefaults.RADAR_PELOTON_AUDIO_SYNC,
        radarSmartUrbanMute = prefs[keys.KEY_RADAR_SMART_URBAN_MUTE]
            ?: TuningPreferencesDefaults.RADAR_SMART_URBAN_MUTE,
        radarSpatialAudioEnabled = prefs[keys.KEY_RADAR_SPATIAL_AUDIO_ENABLED]
            ?: TuningPreferencesDefaults.RADAR_SPATIAL_AUDIO_ENABLED,
        radarSpeedPitchModulation = prefs[keys.KEY_RADAR_SPEED_PITCH_MODULATION]
            ?: TuningPreferencesDefaults.RADAR_SPEED_PITCH_MODULATION,
        radarTrafficOrientation = safeEnumValueOf(
            prefs[keys.KEY_RADAR_TRAFFIC_ORIENTATION],
            TuningPreferencesDefaults.RADAR_TRAFFIC_ORIENTATION
        ),
        radarLaneChangeTickEnabled = prefs[keys.KEY_RADAR_LANE_CHANGE_TICK_ENABLED]
            ?: TuningPreferencesDefaults.RADAR_LANE_CHANGE_TICK_ENABLED,
        radarClosePassThresholdM = prefs[keys.KEY_RADAR_CLOSE_PASS_THRESHOLD]
            ?: TuningPreferencesDefaults.RADAR_CLOSE_PASS_THRESHOLD_M,
        defaultPoolLengthMeters = keys.PREF_DEFAULT_POOL_LENGTH_METERS.read(prefs),
        defaultPoolLengthUnit = safeEnumValueOf(
            prefs[keys.KEY_DEFAULT_POOL_LENGTH_UNIT],
            TuningPreferencesDefaults.DEFAULT_POOL_LENGTH_UNIT
        ),
        carDrivingReminderEnabled = prefs[keys.KEY_CAR_DRIVING_REMINDER_ENABLED]
            ?: TuningPreferencesDefaults.DEFAULT_CAR_DRIVING_REMINDER_ENABLED,
        carDrivingReminderAudioEnabled = prefs[keys.KEY_CAR_DRIVING_REMINDER_AUDIO_ENABLED]
            ?: TuningPreferencesDefaults.DEFAULT_CAR_DRIVING_REMINDER_AUDIO_ENABLED,
        showStepLength = prefs[keys.KEY_SHOW_STEP_LENGTH]
            ?: TuningPreferencesDefaults.DEFAULT_SHOW_STEP_LENGTH,
        showVerticalOscillation = prefs[keys.KEY_SHOW_VERTICAL_OSCILLATION]
            ?: TuningPreferencesDefaults.DEFAULT_SHOW_VERTICAL_OSCILLATION,
        showGroundContactTime = prefs[keys.KEY_SHOW_GROUND_CONTACT_TIME]
            ?: TuningPreferencesDefaults.DEFAULT_SHOW_GROUND_CONTACT_TIME,
        showVerticalRatio = prefs[keys.KEY_SHOW_VERTICAL_RATIO]
            ?: TuningPreferencesDefaults.DEFAULT_SHOW_VERTICAL_RATIO,
        showGroundContactBalance = prefs[keys.KEY_SHOW_GROUND_CONTACT_BALANCE]
            ?: TuningPreferencesDefaults.DEFAULT_SHOW_GROUND_CONTACT_BALANCE
    )

    fun writeConfigToPreferences(prefs: MutablePreferences, config: TuningConfig) {
        writeCoreAndCockpitPreferences(prefs, config)
        writeClusterAutoPauseAndPhysiologyPreferences(prefs, config)
        writeRadarAndSportPreferences(prefs, config)
    }

    private fun writeCoreAndCockpitPreferences(prefs: MutablePreferences, config: TuningConfig) {
        val clampedFullDim = keys.PREF_FULL_DIM_FACTOR.clamp(config.fullDimFactor)
        val clampedSlopeFlat = keys.PREF_SLOPE_FLAT.clamp(config.slopeFlatThreshold)
        prefs[keys.KEY_ELEVATION_X_AXIS_DOMAIN] = config.elevationXAxisDomain.name
        prefs[keys.KEY_TELEMETRY_X_AXIS_DOMAIN] = config.telemetryXAxisDomain.name
        prefs[keys.KEY_PROFILE_X_AXIS_DOMAIN] = config.elevationXAxisDomain.name
        prefs[keys.KEY_COCKPIT_FONT_FAMILY] = config.cockpitFontFamily.name
        prefs[keys.KEY_COCKPIT_FONT_WEIGHT] = config.cockpitFontWeight.name
        prefs[keys.KEY_SENSOR_FIELD_VARIANT] = config.sensorFieldVariant.name
        prefs[keys.KEY_FULL_DIM_FACTOR] = clampedFullDim
        prefs[keys.KEY_MEDIUM_DIM_FACTOR] = clampMediumDim(config.mediumDimFactor, clampedFullDim)
        prefs[keys.KEY_SLOPE_FLAT] = clampedSlopeFlat
        prefs[keys.KEY_SLOPE_STEEP] = clampSlopeSteep(config.slopeSteepThreshold, clampedSlopeFlat)
        keys.PREF_WAKEUP_DURATION_SEC.write(prefs, config.wakeupDurationSec)
        keys.PREF_DOWNWARD_DELAY_SEC.write(prefs, config.downwardDelaySec)
        keys.PREF_GPS_ACCURACY_THRESHOLD.write(prefs, config.gpsAccuracyThresholdMeters)
        keys.PREF_ALTITUDE_FILTER_WINDOW.write(prefs, config.altitudeFilterWindowSec)
        keys.PREF_SLOPE_MIN_SPEED.write(prefs, config.slopeMinSpeedMps)
        prefs[keys.KEY_POST_WORKOUT_ERTS_SMOOTHING] = config.postWorkoutErtsSmoothingEnabled
        prefs[keys.KEY_RAW_SENSOR_RETENTION_POLICY] = config.rawSensorRetentionPolicy.name
        prefs[keys.KEY_RECORD_SMARTPHONE_RAW_TELEMETRY] = config.recordSmartphoneRawTelemetryEnabled
        keys.PREF_PACE_CEILING_MIN_KM.write(prefs, config.paceCeilingMinKm)
        prefs[keys.KEY_SHOW_LIVE_CLIMBS] = config.showLiveClimbs
        prefs[keys.KEY_CLIMB_MIN_LENGTH_METERS] = config.climbMinLengthMeters
        prefs[keys.KEY_CLIMB_MIN_GRADIENT_PERCENT] = config.climbMinGradientPercent
        prefs[keys.KEY_CLIMB_SCORING_FORMULA] = config.climbScoringFormula.name
        prefs[keys.KEY_TURN_PROMPTS_ENABLED] = config.turnPromptsEnabled
        prefs[keys.KEY_TURN_AUDIO_ALERTS_ENABLED] = config.turnAudioAlertsEnabled
        keys.PREF_TURN_CUE_COUNTDOWN_DISTANCE.write(prefs, config.turnCueCountdownDistanceMeters)
        keys.PREF_OFF_ROUTE_CORRIDOR_THRESHOLD.write(prefs, config.offRouteCorridorThresholdMeters)
        keys.PREF_SENSOR_FIELD_CORNER_RADIUS.write(prefs, config.sensorFieldCornerRadius)
        keys.PREF_SENSOR_FIELD_BORDER_THICKNESS.write(prefs, config.sensorFieldBorderThickness)
        keys.PREF_SENSOR_FIELD_BORDER_CONTRAST.write(prefs, config.sensorFieldBorderContrast)
        keys.PREF_ROUTE_SELECTION_RADIUS_KM.write(prefs, config.routeSelectionRadiusKm)
        keys.PREF_NAVIGATION_CUE_TRANSPARENCY.write(prefs, config.navigationCueTransparency)
        prefs[keys.KEY_NAVIGATION_CUE_DISMISS_DURATION_SEC] = clampNavCueDismiss(config.navigationCueDismissDurationSec)
        keys.PREF_ELEVATION_SMOOTHING_SIGMA_METERS.write(prefs, config.elevationSmoothingSigmaMeters)
        prefs[keys.KEY_SUPPRESS_ANT_MISSING_ADAPTER_DIALOG] = config.suppressAntMissingAdapterDialog
        prefs[keys.KEY_AUTO_FOLLOW_UNIQUE_ROUTE_ENABLED] = config.autoFollowUniqueRouteEnabled
    }

    private fun writeClusterAutoPauseAndPhysiologyPreferences(prefs: MutablePreferences, config: TuningConfig) {
        val (clampedDfaA1T1, clampedDfaA1T2) = clampDfaA1Pair(config.dfaA1ThresholdT1, config.dfaA1ThresholdT2)
        keys.PREF_CLUSTER_TOL_ENDPOINTS.write(prefs, config.clusterTolEndpoints)
        keys.PREF_CLUSTER_TOL_APEX.write(prefs, config.clusterTolApex)
        keys.PREF_CLUSTER_TOL_DISTANCE.write(prefs, config.clusterTolDistance)
        keys.PREF_CLUSTER_TOL_ALTITUDE_POS.write(prefs, config.clusterTolAltitudePos)
        prefs[keys.KEY_CLUSTER_USE_SPORT_TYPE] = config.clusterUseSportType
        prefs[keys.KEY_CLUSTER_USE_ALTITUDE_POS] = config.clusterUseAltitudePos
        keys.PREF_CLUSTER_SCORE_THRESHOLD.write(prefs, config.clusterScoreThreshold)
        prefs[keys.KEY_CLUSTER_ASK_ON_NEW_DURING_IMPORT] = config.askOnNewClusterDuringImport
        keys.PREF_KNOWN_LOCATIONS_MIN_STARTS.write(prefs, config.knownLocationsMinStarts)
        prefs[keys.KEY_AUTO_PAUSE_BIKE_ENABLED] = config.autoPauseBikeEnabled
        prefs[keys.KEY_AUTO_PAUSE_RUN_ENABLED] = config.autoPauseRunEnabled
        prefs[keys.KEY_AUTO_PAUSE_OTHER_ENABLED] = config.autoPauseOtherEnabled
        prefs[keys.KEY_START_IN_AUTO_PAUSE_ENABLED] = config.startInAutoPauseEnabled
        keys.PREF_AUTO_PAUSE_BIKE_SPEED_THRESHOLD.write(prefs, config.autoPauseBikeSpeedThreshold)
        keys.PREF_AUTO_PAUSE_BIKE_DEBOUNCE_SEC.write(prefs, config.autoPauseBikeDebounceSec)
        keys.PREF_AUTO_PAUSE_BIKE_RESUME_DEBOUNCE_SEC.write(prefs, config.autoPauseBikeResumeDebounceSec)
        keys.PREF_AUTO_PAUSE_RUN_SPEED_THRESHOLD.write(prefs, config.autoPauseRunSpeedThreshold)
        keys.PREF_AUTO_PAUSE_RUN_DEBOUNCE_SEC.write(prefs, config.autoPauseRunDebounceSec)
        keys.PREF_AUTO_PAUSE_RUN_RESUME_DEBOUNCE_SEC.write(prefs, config.autoPauseRunResumeDebounceSec)
        keys.PREF_AUTO_PAUSE_OTHER_SPEED_THRESHOLD.write(prefs, config.autoPauseOtherSpeedThreshold)
        keys.PREF_AUTO_PAUSE_OTHER_DEBOUNCE_SEC.write(prefs, config.autoPauseOtherDebounceSec)
        keys.PREF_AUTO_PAUSE_OTHER_RESUME_DEBOUNCE_SEC.write(prefs, config.autoPauseOtherResumeDebounceSec)
        prefs[keys.KEY_ENABLE_COGGAN_POWER_METRICS] = config.enableCogganPowerMetrics
        prefs[keys.KEY_SHOW_COGGAN_POWER_IN_WORKOUT_SUMMARY] = config.showCogganPowerInWorkoutSummary
        prefs[keys.KEY_ENABLE_PMC_MODEL] = config.enablePmcModel
        prefs[keys.KEY_ENABLE_AEROBIC_EFFICIENCY_MODEL] = config.enableAerobicEfficiencyModel
        prefs[keys.KEY_SHOW_AEROBIC_EFFICIENCY_IN_WORKOUT_SUMMARY] = config.showAerobicEfficiencyInWorkoutSummary
        prefs[keys.KEY_ENABLE_CRITICAL_POWER_MODEL] = config.enableCriticalPowerModel
        prefs[keys.KEY_SHOW_CRITICAL_POWER_IN_WORKOUT_SUMMARY] = config.showCriticalPowerInWorkoutSummary
        prefs[keys.KEY_ENABLE_CARDIO_POWER_DYNAMICS] = config.enableCardioPowerDynamics
        prefs[keys.KEY_SHOW_CARDIO_POWER_IN_WORKOUT_SUMMARY] = config.showCardioPowerInWorkoutSummary
        prefs[keys.KEY_ENABLE_MORNING_SLEEP_AND_WELLNESS] = config.enableMorningSleepAndWellness
        prefs[keys.KEY_ENABLE_SLEEP_DURATION_AND_QUALITY] = config.enableSleepDurationAndQuality
        prefs[keys.KEY_SLEEP_INPUT_MODE] = config.sleepInputMode.name
        prefs[keys.KEY_ENABLE_MORNING_ENERGY] = config.enableMorningEnergy
        prefs[keys.KEY_ENABLE_MUSCLE_SORENESS] = config.enableMuscleSoreness
        prefs[keys.KEY_ENABLE_CONTEXT_TAGS] = config.enableContextTags
        prefs[keys.KEY_SHOW_MORNING_CHECK_ON_START_SCREEN] = config.showMorningCheckOnStartScreen
        keys.PREF_MORNING_CHECK_CUTOFF_HOUR.write(prefs, config.morningCheckCutoffHour)
        prefs[keys.KEY_DFA_A1_THRESHOLD_T1] = clampedDfaA1T1
        prefs[keys.KEY_DFA_A1_THRESHOLD_T2] = clampedDfaA1T2
        keys.PREF_HRV_ARTIFACT_GATE_THRESHOLD_PERCENT.write(prefs, config.hrvArtifactGateThresholdPercent)
    }

    private fun writeRadarAndSportPreferences(prefs: MutablePreferences, config: TuningConfig) {
        val effectiveOverlayMode = if (config.radarEdgeSide == RadarEdgeSide.FULL_SCREEN) {
            RadarOverlayMode.SMART_OVERLAY
        } else {
            config.radarOverlayMode
        }
        val effectiveEdgeSide = if (config.radarEdgeSide == RadarEdgeSide.FULL_SCREEN) {
            TuningPreferencesDefaults.RADAR_EDGE_SIDE
        } else {
            config.radarEdgeSide
        }
        prefs[keys.KEY_RADAR_OVERLAY_MODE] = effectiveOverlayMode.name
        prefs[keys.KEY_RADAR_EDGE_SIDE] = effectiveEdgeSide.name
        prefs[keys.KEY_RADAR_SMART_OVERLAY_VEHICLE_STYLE] = config.radarSmartOverlayVehicleStyle.name
        prefs.remove(keys.LEGACY_KEY_RADAR_FULL_SCREEN_MARKER_STYLE)
        prefs.remove(keys.LEGACY_KEY_RADAR_CLEAR_MODE)
        prefs[keys.KEY_RADAR_AUDIO_ALERT_MODE] = config.radarAudioAlertMode.name
        keys.PREF_RADAR_ALERT_VOLUME.write(prefs, config.radarAlertVolume)
        prefs[keys.KEY_RADAR_SPEAKER_BOOST] = config.radarSpeakerBoost
        prefs[keys.KEY_RADAR_AUDIO_ROUTE] = config.radarAudioRoute.name
        prefs[keys.KEY_RADAR_HAPTIC_ALERT] = config.radarHapticAlert
        prefs[keys.KEY_RADAR_LIGHT_DEFAULT_MODE] = config.radarLightDefaultMode.name
        prefs[keys.KEY_RADAR_LIGHT_CONTROL_MODE] = config.radarLightControlMode.name
        prefs[keys.KEY_RADAR_HW_THREAT_FLASH_IN_OFF] = config.radarHardwareThreatFlashInOff
        prefs[keys.KEY_RADAR_HW_THREAT_FLASH_IN_AUTO] = config.radarHardwareThreatFlashInAuto
        prefs[keys.KEY_RADAR_HW_THREAT_FLASH_IN_FIXED] = config.radarHardwareThreatFlashInFixed
        prefs[keys.KEY_RADAR_BRAKE_LIGHT_ENABLED] = config.radarBrakeLightEnabled
        prefs[keys.KEY_RADAR_PELOTON_AUDIO_SYNC] = config.radarPelotonAudioSync
        prefs[keys.KEY_RADAR_SMART_URBAN_MUTE] = config.radarSmartUrbanMute
        prefs[keys.KEY_RADAR_SPATIAL_AUDIO_ENABLED] = config.radarSpatialAudioEnabled
        prefs[keys.KEY_RADAR_SPEED_PITCH_MODULATION] = config.radarSpeedPitchModulation
        prefs[keys.KEY_RADAR_TRAFFIC_ORIENTATION] = config.radarTrafficOrientation.name
        prefs[keys.KEY_RADAR_LANE_CHANGE_TICK_ENABLED] = config.radarLaneChangeTickEnabled
        prefs[keys.KEY_RADAR_CLOSE_PASS_THRESHOLD] = config.radarClosePassThresholdM
        keys.PREF_DEFAULT_POOL_LENGTH_METERS.write(prefs, config.defaultPoolLengthMeters)
        prefs[keys.KEY_DEFAULT_POOL_LENGTH_UNIT] = config.defaultPoolLengthUnit.name
        prefs[keys.KEY_CAR_DRIVING_REMINDER_ENABLED] = config.carDrivingReminderEnabled
        prefs[keys.KEY_CAR_DRIVING_REMINDER_AUDIO_ENABLED] = config.carDrivingReminderAudioEnabled
        prefs[keys.KEY_SHOW_STEP_LENGTH] = config.showStepLength
        prefs[keys.KEY_SHOW_VERTICAL_OSCILLATION] = config.showVerticalOscillation
        prefs[keys.KEY_SHOW_GROUND_CONTACT_TIME] = config.showGroundContactTime
        prefs[keys.KEY_SHOW_VERTICAL_RATIO] = config.showVerticalRatio
        prefs[keys.KEY_SHOW_GROUND_CONTACT_BALANCE] = config.showGroundContactBalance
    }
}
