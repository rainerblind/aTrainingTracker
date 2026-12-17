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

import com.atrainingtracker.banalservice.devices.radar.RadarLightMode
import com.atrainingtracker.trainingtracker.climbs.ClimbScoringFormula
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldVariant
import com.atrainingtracker.trainingtracker.ui.tracking.typography.CockpitFontFamily
import com.atrainingtracker.trainingtracker.ui.tracking.typography.CockpitFontWeight

/**
 * Encapsulates battle-tested factory defaults and safety clamping bounds for advanced tuning.
 */
object TuningPreferencesDefaults {
    val ELEVATION_X_AXIS_DOMAIN = ProfileXAxisDomain.DISTANCE
    val TELEMETRY_X_AXIS_DOMAIN = ProfileXAxisDomain.TIME
    val PROFILE_X_AXIS_DOMAIN = ELEVATION_X_AXIS_DOMAIN
    val COCKPIT_FONT_FAMILY = CockpitFontFamily.SYSTEM_DEFAULT
    val COCKPIT_FONT_WEIGHT = CockpitFontWeight.SEMI_BOLD
    val SENSOR_FIELD_VARIANT = SensorFieldVariant.CLASSIC_SEAMLESS
    val RADAR_OVERLAY_MODE = RadarOverlayMode.COMPACT_STRIP
    val RADAR_EDGE_SIDE = RadarEdgeSide.RIGHT
    val RADAR_FULL_SCREEN_MARKER_STYLE = RadarFullScreenMarkerStyle.COMPACT_BADGE
    val RADAR_CLEAR_MODE = RadarClearMode.SLIM_RAIL
    val RADAR_AUDIO_ALERT_MODE = RadarAudioAlertMode.ALL_ALERTS
    const val RADAR_ALERT_VOLUME = 90
    const val RADAR_SPEAKER_BOOST = true
    val RADAR_AUDIO_ROUTE = RadarAudioRoute.SYSTEM_DEFAULT
    const val RADAR_HAPTIC_ALERT = true
    val RADAR_LIGHT_DEFAULT_MODE = RadarLightMode.DAY_FLASH
    val RADAR_LIGHT_CONTROL_MODE = RadarLightControlMode.SMART_AUTOMATION
    const val RADAR_LIGHT_AUTO_MODE = true
    const val RADAR_AUTO_LIGHT_CONTROL = false
    const val RADAR_SMART_LIGHT_AUTOMATION = true
    const val RADAR_BRAKE_LIGHT_ENABLED = true
    const val RADAR_PELOTON_AUDIO_SYNC = true
    const val RADAR_SMART_URBAN_MUTE = false
    const val RADAR_SPATIAL_AUDIO_ENABLED = true
    const val RADAR_SPEED_PITCH_MODULATION = true
    val RADAR_TRAFFIC_ORIENTATION = RadarTrafficOrientation.RIGHT_HAND
    const val RADAR_LANE_CHANGE_TICK_ENABLED = true
    const val RADAR_CLOSE_PASS_THRESHOLD_M = 1.5f
    const val FULL_DIM_FACTOR = 0.25f
    const val MEDIUM_DIM_FACTOR = 0.50f
    const val SLOPE_FLAT_THRESHOLD = 2.0f
    const val SLOPE_STEEP_THRESHOLD = 5.0f
    const val WAKEUP_DURATION_SEC = 15
    const val DOWNWARD_DELAY_SEC = 3
    const val GPS_ACCURACY_THRESHOLD_M = 50.0f
    const val ALTITUDE_FILTER_WINDOW_SEC = 21
    const val SLOPE_MIN_SPEED_MPS = 0.5f
    const val DEFAULT_POST_WORKOUT_ERTS_SMOOTHING_ENABLED = false
    val RAW_SENSOR_RETENTION_POLICY = RawSensorRetentionPolicy.DAYS_30
    const val DEFAULT_RECORD_SMARTPHONE_RAW_TELEMETRY_ENABLED = false

    /** Live car-driving alert reminder defaults (`REQ-TRK-100.4` / `ATT-9836`). */
    const val DEFAULT_CAR_DRIVING_REMINDER_ENABLED = true
    const val DEFAULT_CAR_DRIVING_REMINDER_AUDIO_ENABLED = true

    const val MIN_FULL_DIM_FACTOR = 0.05f
    const val MAX_FULL_DIM_FACTOR = 0.50f
    const val MIN_MEDIUM_DIM_FACTOR = 0.20f
    const val MAX_MEDIUM_DIM_FACTOR = 0.90f
    const val MIN_SLOPE_FLAT = 0.0f
    const val MAX_SLOPE_FLAT = 5.0f
    const val MIN_SLOPE_STEEP = 2.0f
    const val MAX_SLOPE_STEEP = 15.0f
    const val MIN_WAKEUP_SEC = 5
    const val MAX_WAKEUP_SEC = 60
    const val MIN_DOWNWARD_DELAY_SEC = 1
    const val MAX_DOWNWARD_DELAY_SEC = 15
    const val MIN_GPS_ACCURACY_M = 10.0f
    const val MAX_GPS_ACCURACY_M = 500.0f
    const val MIN_ALTITUDE_WINDOW_SEC = 5
    const val MAX_ALTITUDE_WINDOW_SEC = 60
    const val MIN_SLOPE_SPEED_MPS = 0.2f
    const val MAX_SLOPE_SPEED_MPS = 2.0f

    const val DEFAULT_PACE_CEILING_MIN_KM = 3.0f
    const val MIN_PACE_CEILING_MIN_KM = 2.0f
    const val MAX_PACE_CEILING_MIN_KM = 6.0f

    const val SHOW_LIVE_CLIMBS = true
    const val CLIMB_MIN_LENGTH_METERS = 500.0f
    const val CLIMB_MIN_GRADIENT_PERCENT = 3.0f
    val DEFAULT_CLIMB_SCORING_FORMULA = ClimbScoringFormula.FIETS

    const val TURN_PROMPTS_ENABLED = true
    const val TURN_AUDIO_ALERTS_ENABLED = true
    const val TURN_CUE_COUNTDOWN_DISTANCE_METERS = 100.0f
    const val MIN_TURN_CUE_COUNTDOWN_DISTANCE_METERS = 30.0f
    const val MAX_TURN_CUE_COUNTDOWN_DISTANCE_METERS = 300.0f
    const val OFF_ROUTE_CORRIDOR_THRESHOLD_METERS = 50.0f
    const val MIN_OFF_ROUTE_CORRIDOR_THRESHOLD_METERS = 20.0f
    const val MAX_OFF_ROUTE_CORRIDOR_THRESHOLD_METERS = 200.0f

    const val SENSOR_FIELD_CORNER_RADIUS = 0.0f
    const val MIN_SENSOR_FIELD_CORNER_RADIUS = 0.0f
    const val MAX_SENSOR_FIELD_CORNER_RADIUS = 20.0f

    const val SENSOR_FIELD_BORDER_THICKNESS = 1.0f
    const val MIN_SENSOR_FIELD_BORDER_THICKNESS = 0.0f
    const val MAX_SENSOR_FIELD_BORDER_THICKNESS = 4.0f

    const val SENSOR_FIELD_BORDER_CONTRAST = 0.0f
    const val MIN_SENSOR_FIELD_BORDER_CONTRAST = 0.0f
    const val MAX_SENSOR_FIELD_BORDER_CONTRAST = 1.0f

    const val DEFAULT_ROUTE_SELECTION_RADIUS_KM = 1.0f
    const val MIN_ROUTE_SELECTION_RADIUS_KM = 0.5f
    const val MAX_ROUTE_SELECTION_RADIUS_KM = 10.0f

    @Deprecated("Navigation cue overlays are permanently solid (1.0f) per REQ-UI-287 / ATT-3322")
    const val DEFAULT_NAVIGATION_CUE_TRANSPARENCY = 1.00f
    @Deprecated("Navigation cue overlays are permanently solid (1.0f) per REQ-UI-287 / ATT-3322")
    const val MIN_NAVIGATION_CUE_TRANSPARENCY = 0.20f
    @Deprecated("Navigation cue overlays are permanently solid (1.0f) per REQ-UI-287 / ATT-3322")
    const val MAX_NAVIGATION_CUE_TRANSPARENCY = 1.00f
    @Deprecated("Navigation cue overlays are permanently solid (1.0f) per REQ-UI-287 / ATT-3322")
    const val STEP_NAVIGATION_CUE_TRANSPARENCY = 0.05f

    const val DEFAULT_NAVIGATION_CUE_DISMISS_DURATION_SEC = 4
    const val MIN_NAVIGATION_CUE_DISMISS_DURATION_SEC = 1
    const val MAX_NAVIGATION_CUE_DISMISS_DURATION_SEC = 10
    const val STEP_NAVIGATION_CUE_DISMISS_DURATION_SEC = 1
    val NAVIGATION_CUE_DISMISS_OPTIONS =
        (MIN_NAVIGATION_CUE_DISMISS_DURATION_SEC..MAX_NAVIGATION_CUE_DISMISS_DURATION_SEC).toList()

    const val DEFAULT_ELEVATION_SMOOTHING_SIGMA_METERS = 21.0f
    const val MIN_ELEVATION_SMOOTHING_SIGMA_METERS = 10.0f
    const val MAX_ELEVATION_SMOOTHING_SIGMA_METERS = 50.0f
    const val STEP_ELEVATION_SMOOTHING_SIGMA_METERS = 1.0f

    const val DEFAULT_MAP_FOLLOW_ME_INITIAL_ZOOM = 20.0f
    const val MIN_MAP_FOLLOW_ME_INITIAL_ZOOM = 15.0f
    const val MAX_MAP_FOLLOW_ME_INITIAL_ZOOM = 21.0f
    const val STEP_MAP_FOLLOW_ME_INITIAL_ZOOM = 0.5f

    const val DEFAULT_MAP_FOLLOW_ME_SPEED_ZOOM_ENABLED = true

    const val DEFAULT_MAP_FOLLOW_ME_CRUISING_ZOOM = 18.0f
    const val DEFAULT_MAP_FOLLOW_ME_MIN_ZOOM = 16.0f
    const val MIN_MAP_FOLLOW_ME_CRUISING_ZOOM = 14.0f
    const val MAX_MAP_FOLLOW_ME_CRUISING_ZOOM = 19.5f
    const val STEP_MAP_FOLLOW_ME_CRUISING_ZOOM = 0.5f

    const val DEFAULT_MAP_FOLLOW_ME_TILT_ANGLE = 70.0f
    const val MIN_MAP_FOLLOW_ME_TILT_ANGLE = 0.0f
    const val MAX_MAP_FOLLOW_ME_TILT_ANGLE = 70.0f
    const val STEP_MAP_FOLLOW_ME_TILT_ANGLE = 5.0f

    const val DEFAULT_MAP_FOLLOW_ME_LOOKAHEAD_PADDING_PERCENT = 30.0f
    const val MIN_MAP_FOLLOW_ME_LOOKAHEAD_PADDING_PERCENT = 10.0f
    const val MAX_MAP_FOLLOW_ME_LOOKAHEAD_PADDING_PERCENT = 50.0f
    const val STEP_MAP_FOLLOW_ME_LOOKAHEAD_PADDING_PERCENT = 5.0f

    const val DEFAULT_MAP_FOLLOW_ME_SPEED_SMOOTHING_ALPHA = 0.10f
    const val MIN_MAP_FOLLOW_ME_SPEED_SMOOTHING_ALPHA = 0.02f
    const val MAX_MAP_FOLLOW_ME_SPEED_SMOOTHING_ALPHA = 0.50f
    const val STEP_MAP_FOLLOW_ME_SPEED_SMOOTHING_ALPHA = 0.02f

    const val DEFAULT_MAP_FOLLOW_ME_BEARING_SMOOTHING_ALPHA = 0.15f
    const val MIN_MAP_FOLLOW_ME_BEARING_SMOOTHING_ALPHA = 0.05f
    const val MAX_MAP_FOLLOW_ME_BEARING_SMOOTHING_ALPHA = 0.50f
    const val STEP_MAP_FOLLOW_ME_BEARING_SMOOTHING_ALPHA = 0.05f

    const val SUPPRESS_ANT_MISSING_ADAPTER_DIALOG = false
    const val DEFAULT_AUTO_FOLLOW_UNIQUE_ROUTE_ENABLED = true

    const val CLUSTER_TOL_ENDPOINTS = 200.0f
    const val MIN_CLUSTER_TOL_ENDPOINTS = 10.0f
    const val MAX_CLUSTER_TOL_ENDPOINTS = 500.0f

    const val CLUSTER_TOL_APEX = 400.0f
    const val MIN_CLUSTER_TOL_APEX = 10.0f
    const val MAX_CLUSTER_TOL_APEX = 500.0f

    const val CLUSTER_TOL_DISTANCE = 0.20f
    const val MIN_CLUSTER_TOL_DISTANCE = 0.01f
    const val MAX_CLUSTER_TOL_DISTANCE = 0.20f

    const val CLUSTER_TOL_ALTITUDE_POS = 400.0f
    const val MIN_CLUSTER_TOL_ALTITUDE_POS = 10.0f
    const val MAX_CLUSTER_TOL_ALTITUDE_POS = 500.0f

    const val CLUSTER_USE_SPORT_TYPE = true
    const val CLUSTER_USE_ALTITUDE_POS = true

    const val CLUSTER_SCORE_THRESHOLD = 1.2f
    const val MIN_CLUSTER_SCORE_THRESHOLD = 0.5f
    const val MAX_CLUSTER_SCORE_THRESHOLD = 2.5f
    const val STEP_CLUSTER_SCORE_THRESHOLD = 0.1f

    const val CLUSTER_ASK_ON_NEW_DURING_IMPORT = false

    /**
     * Shared minimum-starts visibility threshold for Favorite Locations (Lieblingsorte)
     * across Main Map, list & filters (ATT-10326 / REQ-SET-075).
     */
    const val DEFAULT_KNOWN_LOCATIONS_MIN_STARTS = 5
    const val MIN_KNOWN_LOCATIONS_MIN_STARTS = 1
    const val MAX_KNOWN_LOCATIONS_MIN_STARTS = 20
    const val STEP_KNOWN_LOCATIONS_MIN_STARTS = 1

    /** First-time stop tracking coachmark banner acknowledgement default (REQ-UI-367 / ATT-3387). */
    const val DEFAULT_HAS_SEEN_STOP_TRACKING_HINT = false

    /** First-install permission onboarding flow completion default (REQ-PRI-007 / ATT-4455). */
    const val DEFAULT_HAS_COMPLETED_PERMISSION_ONBOARDING = false

    /** Post-workout screen-off background reliability prompt dismissal default (REQ-PRI-007 / ATT-9638). */
    const val DEFAULT_HAS_DISMISSED_BACKGROUND_RELIABILITY_PROMPT = false

    const val DEFAULT_AUTO_PAUSE_BIKE_ENABLED = true
    const val DEFAULT_AUTO_PAUSE_RUN_ENABLED = false
    const val DEFAULT_AUTO_PAUSE_OTHER_ENABLED = false
    const val DEFAULT_START_IN_AUTO_PAUSE_ENABLED = false

    const val MIN_AUTO_PAUSE_SPEED_THRESHOLD = 1
    const val MAX_AUTO_PAUSE_SPEED_THRESHOLD = 5
    const val STEP_AUTO_PAUSE_SPEED_THRESHOLD = 1

    const val DEFAULT_AUTO_PAUSE_BIKE_SPEED_THRESHOLD_METRIC = 3
    const val DEFAULT_AUTO_PAUSE_BIKE_SPEED_THRESHOLD_IMPERIAL = 2
    const val DEFAULT_AUTO_PAUSE_BIKE_DEBOUNCE_SEC = 2
    const val MIN_AUTO_PAUSE_BIKE_DEBOUNCE_SEC = 1
    const val MAX_AUTO_PAUSE_BIKE_DEBOUNCE_SEC = 20
    const val DEFAULT_AUTO_PAUSE_BIKE_RESUME_DEBOUNCE_SEC = 2
    const val MIN_AUTO_PAUSE_BIKE_RESUME_DEBOUNCE_SEC = 1
    const val MAX_AUTO_PAUSE_BIKE_RESUME_DEBOUNCE_SEC = 20

    const val DEFAULT_AUTO_PAUSE_RUN_SPEED_THRESHOLD_METRIC = 2
    const val DEFAULT_AUTO_PAUSE_RUN_SPEED_THRESHOLD_IMPERIAL = 1
    const val DEFAULT_AUTO_PAUSE_RUN_DEBOUNCE_SEC = 5
    const val MIN_AUTO_PAUSE_RUN_DEBOUNCE_SEC = 1
    const val MAX_AUTO_PAUSE_RUN_DEBOUNCE_SEC = 20
    const val DEFAULT_AUTO_PAUSE_RUN_RESUME_DEBOUNCE_SEC = 5
    const val MIN_AUTO_PAUSE_RUN_RESUME_DEBOUNCE_SEC = 1
    const val MAX_AUTO_PAUSE_RUN_RESUME_DEBOUNCE_SEC = 20

    const val DEFAULT_AUTO_PAUSE_OTHER_SPEED_THRESHOLD_METRIC = 1
    const val DEFAULT_AUTO_PAUSE_OTHER_SPEED_THRESHOLD_IMPERIAL = 1
    const val DEFAULT_AUTO_PAUSE_OTHER_DEBOUNCE_SEC = 10
    const val MIN_AUTO_PAUSE_OTHER_DEBOUNCE_SEC = 1
    const val MAX_AUTO_PAUSE_OTHER_DEBOUNCE_SEC = 60
    const val DEFAULT_AUTO_PAUSE_OTHER_RESUME_DEBOUNCE_SEC = 10
    const val MIN_AUTO_PAUSE_OTHER_RESUME_DEBOUNCE_SEC = 1
    const val MAX_AUTO_PAUSE_OTHER_RESUME_DEBOUNCE_SEC = 60

    // Legacy compatibility constants
    const val DEFAULT_AUTO_PAUSE_SPEED_THRESHOLD_KMH = 1.5f
    const val MIN_AUTO_PAUSE_SPEED_THRESHOLD_KMH = 0.5f
    const val MAX_AUTO_PAUSE_SPEED_THRESHOLD_KMH = 5.0f
    const val STEP_AUTO_PAUSE_SPEED_THRESHOLD_KMH = 0.1f
    const val DEFAULT_AUTO_PAUSE_DEBOUNCE_SEC = 2
    const val MIN_AUTO_PAUSE_DEBOUNCE_SEC = 1
    const val MAX_AUTO_PAUSE_DEBOUNCE_SEC = 5
    const val STEP_AUTO_PAUSE_DEBOUNCE_SEC = 1

    const val DEFAULT_ENABLE_COGGAN_POWER_METRICS = true
    const val DEFAULT_SHOW_COGGAN_POWER_IN_WORKOUT_SUMMARY = true
    const val DEFAULT_ENABLE_PMC_MODEL = false
    const val DEFAULT_ENABLE_AEROBIC_EFFICIENCY_MODEL = false
    const val DEFAULT_SHOW_AEROBIC_EFFICIENCY_IN_WORKOUT_SUMMARY = true
    const val DEFAULT_ENABLE_CRITICAL_POWER_MODEL = false
    const val DEFAULT_SHOW_CRITICAL_POWER_IN_WORKOUT_SUMMARY = true
    const val DEFAULT_ENABLE_CARDIO_POWER_DYNAMICS = false
    const val DEFAULT_SHOW_CARDIO_POWER_IN_WORKOUT_SUMMARY = true

    const val DEFAULT_ENABLE_MORNING_SLEEP_AND_WELLNESS = false
    const val DEFAULT_ENABLE_SLEEP_DURATION_AND_QUALITY = true
    val DEFAULT_SLEEP_INPUT_MODE = SleepInputMode.BEDTIME_AND_WAKE
    const val DEFAULT_LAST_SLEEP_BEDTIME_MIN = 23 * 60 // 23:00
    const val DEFAULT_LAST_SLEEP_WAKE_MIN = 6 * 60 + 30 // 06:30
    const val DEFAULT_ENABLE_MORNING_ENERGY = true
    const val DEFAULT_ENABLE_MUSCLE_SORENESS = false
    const val DEFAULT_ENABLE_CONTEXT_TAGS = false

    const val DEFAULT_DFA_A1_THRESHOLD_T1 = 0.75f
    const val DEFAULT_DFA_A1_THRESHOLD_T2 = 0.50f
    const val MIN_DFA_A1_THRESHOLD = 0.20f
    const val MAX_DFA_A1_THRESHOLD = 1.50f
    const val MIN_DFA_A1_THRESHOLD_GAP = 0.05f

    const val DEFAULT_HRV_ARTIFACT_GATE_THRESHOLD_PERCENT = 5.0f
    const val MIN_HRV_ARTIFACT_GATE_THRESHOLD_PERCENT = 3.0f
    const val MAX_HRV_ARTIFACT_GATE_THRESHOLD_PERCENT = 5.0f

    const val DEFAULT_SHOW_MORNING_CHECK_ON_START_SCREEN = true
    const val DEFAULT_MORNING_CHECK_CUTOFF_HOUR = 8
    const val MIN_MORNING_CHECK_CUTOFF_HOUR = 6
    const val MAX_MORNING_CHECK_CUTOFF_HOUR = 11

    const val DEFAULT_POOL_LENGTH_METERS = 25.0f
    const val MIN_POOL_LENGTH_METERS = 10.0f
    const val MAX_POOL_LENGTH_METERS = 100.0f
    const val POOL_LENGTH_25M = 25.0f
    const val POOL_LENGTH_50M = 50.0f
    const val POOL_LENGTH_25YD_METERS = 22.86f
    val DEFAULT_POOL_LENGTH_UNIT = PoolLengthUnit.METERS

    /** Running Dynamics per-metric display visibility defaults (`REQ-SET-152.1` / `ATT-10486`). */
    const val DEFAULT_SHOW_STEP_LENGTH = true
    const val DEFAULT_SHOW_VERTICAL_OSCILLATION = true
    const val DEFAULT_SHOW_GROUND_CONTACT_TIME = false
    const val DEFAULT_SHOW_VERTICAL_RATIO = false
    const val DEFAULT_SHOW_GROUND_CONTACT_BALANCE = false

    /** RearVue 820 per-category hardware threat-flash policy defaults (`REQ-CON-077.2` / `ATT-10606`). */
    const val RADAR_HARDWARE_THREAT_FLASH_IN_OFF = false
    const val RADAR_HARDWARE_THREAT_FLASH_IN_AUTO = false
    const val RADAR_HARDWARE_THREAT_FLASH_IN_FIXED = true
}
