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

import androidx.compose.runtime.Immutable
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import com.atrainingtracker.banalservice.devices.radar.RadarLightMode
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.climbs.ClimbScoringFormula

/**
 * Selectable horizontal X-axis domain for Aftermath elevation profile and scrubbing (`REQ-UI-201`).
 */
enum class ProfileXAxisDomain {
    DISTANCE,
    TIME
}

/**
 * Cycling radar live overlay presentation mode (`REQ-TRK-062.5`, `ATT-9815`).
 */
enum class RadarOverlayMode {
    COMPACT_STRIP,
    SMART_OVERLAY
}

/**
 * Curated 2-way vehicle style for Smart Overlay radar markers (`REQ-TRK-062.5`, `REQ-TRK-098`).
 */
enum class RadarSmartOverlayVehicleStyle {
    TOP_DOWN_VEHICLES,
    RETRO_PIXEL
}

/**
 * Radar edge overlay positioning on screen (`REQ-TRK-062.5`).
 */
enum class RadarEdgeSide {
    LEFT,
    FULL_SCREEN,
    RIGHT
}

/**
 * Radar audio alert mode filtering threat level transitions (`REQ-TRK-063.6`).
 */
enum class RadarAudioAlertMode {
    ALL_ALERTS,
    APPROACH_AND_FAST,
    FAST_ONLY,
    MUTED
}

/**
 * Radar audio output route preference (`REQ-TRK-063.6`).
 */
enum class RadarAudioRoute {
    SYSTEM_DEFAULT,
    FORCE_SPEAKER
}

/**
 * Rearview radar tail light control mode (`REQ-CON-034.7`).
 */
enum class RadarLightControlMode {
    MANUAL,
    FIXED_WORKOUT_MODE,
    SMART_AUTOMATION
}

/**
 * Display unit for configured swimming pool length (`REQ-SET-107.3`).
 */
enum class PoolLengthUnit {
    METERS,
    YARDS
}

/**
 * Resolved follow-me camera preferences slice (`REQ-MAP-050`).
 */
data class FollowMeCameraPreferences(
    val initialZoom: Float,
    val speedZoomEnabled: Boolean,
    val cruisingZoom: Float,
    val tiltAngle: Float,
    val lookaheadPaddingPercent: Float,
    val speedSmoothingAlpha: Float,
    val bearingSmoothingAlpha: Float,
    val minZoom: Float
)

/**
 * Resolved sport-specific auto-pause preferences slice.
 */
data class AutoPausePreferences(
    val bikeEnabled: Boolean,
    val runEnabled: Boolean,
    val otherEnabled: Boolean,
    val startInAutoPauseEnabled: Boolean = TuningPreferencesDefaults.DEFAULT_START_IN_AUTO_PAUSE_ENABLED,
    val bikeSpeedThreshold: Int,
    val bikeDebounceSec: Int,
    val bikeResumeDebounceSec: Int,
    val runSpeedThreshold: Int,
    val runDebounceSec: Int,
    val runResumeDebounceSec: Int,
    val otherSpeedThreshold: Int,
    val otherDebounceSec: Int,
    val otherResumeDebounceSec: Int
)

/**
 * Declarative descriptor pairing a DataStore preference key with its factory default and inclusive clamping bounds.
 */
internal class BoundedPref<T : Comparable<T>>(
    val key: Preferences.Key<T>,
    val default: T,
    val min: T,
    val max: T
) {
    fun clamp(value: T): T = value.coerceIn(min, max)
    fun read(prefs: Preferences, fallback: T = default): T = clamp(prefs[key] ?: fallback)
    fun write(prefs: MutablePreferences, value: T) {
        prefs[key] = clamp(value)
    }
}

/**
 * Immutable snapshot of active tuning preferences (`REQ-ARC-012.3`).
 */
@Immutable
data class TuningConfig(
    val elevationXAxisDomain: ProfileXAxisDomain = TuningPreferencesDefaults.ELEVATION_X_AXIS_DOMAIN,
    val telemetryXAxisDomain: ProfileXAxisDomain = TuningPreferencesDefaults.TELEMETRY_X_AXIS_DOMAIN,
    val cockpitFontFamily: CockpitFontFamily = TuningPreferencesDefaults.COCKPIT_FONT_FAMILY,
    val cockpitFontWeight: CockpitFontWeight = TuningPreferencesDefaults.COCKPIT_FONT_WEIGHT,
    val sensorFieldVariant: SensorFieldVariant = TuningPreferencesDefaults.SENSOR_FIELD_VARIANT,
    val fullDimFactor: Float = TuningPreferencesDefaults.FULL_DIM_FACTOR,
    val mediumDimFactor: Float = TuningPreferencesDefaults.MEDIUM_DIM_FACTOR,
    val slopeFlatThreshold: Float = TuningPreferencesDefaults.SLOPE_FLAT_THRESHOLD,
    val slopeSteepThreshold: Float = TuningPreferencesDefaults.SLOPE_STEEP_THRESHOLD,
    val wakeupDurationSec: Int = TuningPreferencesDefaults.WAKEUP_DURATION_SEC,
    val downwardDelaySec: Int = TuningPreferencesDefaults.DOWNWARD_DELAY_SEC,
    val gpsAccuracyThresholdMeters: Float = TuningPreferencesDefaults.GPS_ACCURACY_THRESHOLD_M,
    val altitudeFilterWindowSec: Int = TuningPreferencesDefaults.ALTITUDE_FILTER_WINDOW_SEC,
    val slopeMinSpeedMps: Float = TuningPreferencesDefaults.SLOPE_MIN_SPEED_MPS,
    val postWorkoutErtsSmoothingEnabled: Boolean =
        TuningPreferencesDefaults.DEFAULT_POST_WORKOUT_ERTS_SMOOTHING_ENABLED,
    val rawSensorRetentionPolicy: RawSensorRetentionPolicy = TuningPreferencesDefaults.RAW_SENSOR_RETENTION_POLICY,
    val recordSmartphoneRawTelemetryEnabled: Boolean =
        TuningPreferencesDefaults.DEFAULT_RECORD_SMARTPHONE_RAW_TELEMETRY_ENABLED,
    val paceCeilingMinKm: Float = TuningPreferencesDefaults.DEFAULT_PACE_CEILING_MIN_KM,
    val showLiveClimbs: Boolean = TuningPreferencesDefaults.SHOW_LIVE_CLIMBS,
    val climbMinLengthMeters: Float = TuningPreferencesDefaults.CLIMB_MIN_LENGTH_METERS,
    val climbMinGradientPercent: Float = TuningPreferencesDefaults.CLIMB_MIN_GRADIENT_PERCENT,
    val climbScoringFormula: ClimbScoringFormula = TuningPreferencesDefaults.DEFAULT_CLIMB_SCORING_FORMULA,
    val turnPromptsEnabled: Boolean = TuningPreferencesDefaults.TURN_PROMPTS_ENABLED,
    val turnAudioAlertsEnabled: Boolean = TuningPreferencesDefaults.TURN_AUDIO_ALERTS_ENABLED,
    val turnCueCountdownDistanceMeters: Float = TuningPreferencesDefaults.TURN_CUE_COUNTDOWN_DISTANCE_METERS,
    val offRouteCorridorThresholdMeters: Float = TuningPreferencesDefaults.OFF_ROUTE_CORRIDOR_THRESHOLD_METERS,
    val sensorFieldCornerRadius: Float = TuningPreferencesDefaults.SENSOR_FIELD_CORNER_RADIUS,
    val sensorFieldBorderThickness: Float = TuningPreferencesDefaults.SENSOR_FIELD_BORDER_THICKNESS,
    val sensorFieldBorderContrast: Float = TuningPreferencesDefaults.SENSOR_FIELD_BORDER_CONTRAST,
    val routeSelectionRadiusKm: Float = TuningPreferencesDefaults.DEFAULT_ROUTE_SELECTION_RADIUS_KM,
    @Suppress("DEPRECATION")
    @Deprecated("Navigation cue overlays are permanently solid (1.0f) per REQ-UI-287 / ATT-3322")
    val navigationCueTransparency: Float = TuningPreferencesDefaults.DEFAULT_NAVIGATION_CUE_TRANSPARENCY,
    val navigationCueDismissDurationSec: Int = TuningPreferencesDefaults.DEFAULT_NAVIGATION_CUE_DISMISS_DURATION_SEC,
    val elevationSmoothingSigmaMeters: Float = TuningPreferencesDefaults.DEFAULT_ELEVATION_SMOOTHING_SIGMA_METERS,
    val mapFollowMeInitialZoom: Float = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_INITIAL_ZOOM,
    val mapFollowMeSpeedZoomEnabled: Boolean = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_SPEED_ZOOM_ENABLED,
    val mapFollowMeCruisingZoom: Float = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_CRUISING_ZOOM,
    val mapFollowMeTiltAngle: Float = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_TILT_ANGLE,
    val mapFollowMeLookaheadPaddingPercent: Float =
        TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_LOOKAHEAD_PADDING_PERCENT,
    val mapFollowMeSpeedSmoothingAlpha: Float = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_SPEED_SMOOTHING_ALPHA,
    val mapFollowMeBearingSmoothingAlpha: Float =
        TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_BEARING_SMOOTHING_ALPHA,
    val suppressAntMissingAdapterDialog: Boolean = TuningPreferencesDefaults.SUPPRESS_ANT_MISSING_ADAPTER_DIALOG,
    val autoFollowUniqueRouteEnabled: Boolean = TuningPreferencesDefaults.DEFAULT_AUTO_FOLLOW_UNIQUE_ROUTE_ENABLED,
    val clusterTolEndpoints: Float = TuningPreferencesDefaults.CLUSTER_TOL_ENDPOINTS,
    val clusterTolApex: Float = TuningPreferencesDefaults.CLUSTER_TOL_APEX,
    val clusterTolDistance: Float = TuningPreferencesDefaults.CLUSTER_TOL_DISTANCE,
    val clusterTolAltitudePos: Float = TuningPreferencesDefaults.CLUSTER_TOL_ALTITUDE_POS,
    val clusterUseSportType: Boolean = TuningPreferencesDefaults.CLUSTER_USE_SPORT_TYPE,
    val clusterUseAltitudePos: Boolean = TuningPreferencesDefaults.CLUSTER_USE_ALTITUDE_POS,
    val clusterScoreThreshold: Float = TuningPreferencesDefaults.CLUSTER_SCORE_THRESHOLD,
    val askOnNewClusterDuringImport: Boolean = TuningPreferencesDefaults.CLUSTER_ASK_ON_NEW_DURING_IMPORT,
    val knownLocationsMinStarts: Int = TuningPreferencesDefaults.DEFAULT_KNOWN_LOCATIONS_MIN_STARTS,
    val autoPauseBikeEnabled: Boolean = TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_BIKE_ENABLED,
    val autoPauseRunEnabled: Boolean = TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_RUN_ENABLED,
    val autoPauseOtherEnabled: Boolean = TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_OTHER_ENABLED,
    val startInAutoPauseEnabled: Boolean = TuningPreferencesDefaults.DEFAULT_START_IN_AUTO_PAUSE_ENABLED,
    val autoPauseBikeSpeedThreshold: Int = TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_BIKE_SPEED_THRESHOLD_METRIC,
    val autoPauseBikeDebounceSec: Int = TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_BIKE_DEBOUNCE_SEC,
    val autoPauseBikeResumeDebounceSec: Int = TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_BIKE_RESUME_DEBOUNCE_SEC,
    val autoPauseRunSpeedThreshold: Int = TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_RUN_SPEED_THRESHOLD_METRIC,
    val autoPauseRunDebounceSec: Int = TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_RUN_DEBOUNCE_SEC,
    val autoPauseRunResumeDebounceSec: Int = TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_RUN_RESUME_DEBOUNCE_SEC,
    val autoPauseOtherSpeedThreshold: Int = TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_OTHER_SPEED_THRESHOLD_METRIC,
    val autoPauseOtherDebounceSec: Int = TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_OTHER_DEBOUNCE_SEC,
    val autoPauseOtherResumeDebounceSec: Int = TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_OTHER_RESUME_DEBOUNCE_SEC,
    val autoPauseSpeedThresholdKmh: Float = autoPauseBikeSpeedThreshold.toFloat(),
    val autoPauseDebounceSec: Int = autoPauseBikeDebounceSec,
    val enableCogganPowerMetrics: Boolean = TuningPreferencesDefaults.DEFAULT_ENABLE_COGGAN_POWER_METRICS,
    val showCogganPowerInWorkoutSummary: Boolean =
        TuningPreferencesDefaults.DEFAULT_SHOW_COGGAN_POWER_IN_WORKOUT_SUMMARY,
    val enablePmcModel: Boolean = TuningPreferencesDefaults.DEFAULT_ENABLE_PMC_MODEL,
    val enableAerobicEfficiencyModel: Boolean = TuningPreferencesDefaults.DEFAULT_ENABLE_AEROBIC_EFFICIENCY_MODEL,
    val showAerobicEfficiencyInWorkoutSummary: Boolean =
        TuningPreferencesDefaults.DEFAULT_SHOW_AEROBIC_EFFICIENCY_IN_WORKOUT_SUMMARY,
    val enableCriticalPowerModel: Boolean = TuningPreferencesDefaults.DEFAULT_ENABLE_CRITICAL_POWER_MODEL,
    val showCriticalPowerInWorkoutSummary: Boolean =
        TuningPreferencesDefaults.DEFAULT_SHOW_CRITICAL_POWER_IN_WORKOUT_SUMMARY,
    val enableCardioPowerDynamics: Boolean = TuningPreferencesDefaults.DEFAULT_ENABLE_CARDIO_POWER_DYNAMICS,
    val showCardioPowerInWorkoutSummary: Boolean =
        TuningPreferencesDefaults.DEFAULT_SHOW_CARDIO_POWER_IN_WORKOUT_SUMMARY,
    val enableMorningSleepAndWellness: Boolean = TuningPreferencesDefaults.DEFAULT_ENABLE_MORNING_SLEEP_AND_WELLNESS,
    val enableSleepDurationAndQuality: Boolean = TuningPreferencesDefaults.DEFAULT_ENABLE_SLEEP_DURATION_AND_QUALITY,
    val sleepInputMode: SleepInputMode = TuningPreferencesDefaults.DEFAULT_SLEEP_INPUT_MODE,
    val enableMorningEnergy: Boolean = TuningPreferencesDefaults.DEFAULT_ENABLE_MORNING_ENERGY,
    val enableMuscleSoreness: Boolean = TuningPreferencesDefaults.DEFAULT_ENABLE_MUSCLE_SORENESS,
    val enableContextTags: Boolean = TuningPreferencesDefaults.DEFAULT_ENABLE_CONTEXT_TAGS,
    val showMorningCheckOnStartScreen: Boolean = TuningPreferencesDefaults.DEFAULT_SHOW_MORNING_CHECK_ON_START_SCREEN,
    val morningCheckCutoffHour: Int = TuningPreferencesDefaults.DEFAULT_MORNING_CHECK_CUTOFF_HOUR,
    val dfaA1ThresholdT1: Float = TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T1,
    val dfaA1ThresholdT2: Float = TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T2,
    val hrvArtifactGateThresholdPercent: Float =
        TuningPreferencesDefaults.DEFAULT_HRV_ARTIFACT_GATE_THRESHOLD_PERCENT,
    val radarOverlayMode: RadarOverlayMode = TuningPreferencesDefaults.RADAR_OVERLAY_MODE,
    val radarEdgeSide: RadarEdgeSide = TuningPreferencesDefaults.RADAR_EDGE_SIDE,
    val radarSmartOverlayVehicleStyle: RadarSmartOverlayVehicleStyle =
        TuningPreferencesDefaults.RADAR_SMART_OVERLAY_VEHICLE_STYLE,
    val radarAudioAlertMode: RadarAudioAlertMode = TuningPreferencesDefaults.RADAR_AUDIO_ALERT_MODE,
    val radarAlertVolume: Int = TuningPreferencesDefaults.RADAR_ALERT_VOLUME,
    val radarSpeakerBoost: Boolean = TuningPreferencesDefaults.RADAR_SPEAKER_BOOST,
    val radarAudioRoute: RadarAudioRoute = TuningPreferencesDefaults.RADAR_AUDIO_ROUTE,
    val radarHapticAlert: Boolean = TuningPreferencesDefaults.RADAR_HAPTIC_ALERT,
    val radarLightDefaultMode: RadarLightMode = TuningPreferencesDefaults.RADAR_LIGHT_DEFAULT_MODE,
    val radarLightControlMode: RadarLightControlMode = TuningPreferencesDefaults.RADAR_LIGHT_CONTROL_MODE,
    val radarHardwareThreatFlashInOff: Boolean = TuningPreferencesDefaults.RADAR_HARDWARE_THREAT_FLASH_IN_OFF,
    val radarHardwareThreatFlashInAuto: Boolean = TuningPreferencesDefaults.RADAR_HARDWARE_THREAT_FLASH_IN_AUTO,
    val radarHardwareThreatFlashInFixed: Boolean = TuningPreferencesDefaults.RADAR_HARDWARE_THREAT_FLASH_IN_FIXED,
    val radarBrakeLightEnabled: Boolean = TuningPreferencesDefaults.RADAR_BRAKE_LIGHT_ENABLED,
    val radarPelotonAudioSync: Boolean = TuningPreferencesDefaults.RADAR_PELOTON_AUDIO_SYNC,
    val radarSmartUrbanMute: Boolean = TuningPreferencesDefaults.RADAR_SMART_URBAN_MUTE,
    val radarSpatialAudioEnabled: Boolean = TuningPreferencesDefaults.RADAR_SPATIAL_AUDIO_ENABLED,
    val radarSpeedPitchModulation: Boolean = TuningPreferencesDefaults.RADAR_SPEED_PITCH_MODULATION,
    val radarTrafficOrientation: RadarTrafficOrientation = TuningPreferencesDefaults.RADAR_TRAFFIC_ORIENTATION,
    val radarLaneChangeTickEnabled: Boolean = TuningPreferencesDefaults.RADAR_LANE_CHANGE_TICK_ENABLED,
    val radarClosePassThresholdM: Float = TuningPreferencesDefaults.RADAR_CLOSE_PASS_THRESHOLD_M,
    val defaultPoolLengthMeters: Float = TuningPreferencesDefaults.DEFAULT_POOL_LENGTH_METERS,
    val defaultPoolLengthUnit: PoolLengthUnit = TuningPreferencesDefaults.DEFAULT_POOL_LENGTH_UNIT,
    val carDrivingReminderEnabled: Boolean = TuningPreferencesDefaults.DEFAULT_CAR_DRIVING_REMINDER_ENABLED,
    val carDrivingReminderAudioEnabled: Boolean = TuningPreferencesDefaults.DEFAULT_CAR_DRIVING_REMINDER_AUDIO_ENABLED,
    val showStepLength: Boolean = TuningPreferencesDefaults.DEFAULT_SHOW_STEP_LENGTH,
    val showVerticalOscillation: Boolean = TuningPreferencesDefaults.DEFAULT_SHOW_VERTICAL_OSCILLATION,
    val showGroundContactTime: Boolean = TuningPreferencesDefaults.DEFAULT_SHOW_GROUND_CONTACT_TIME,
    val showVerticalRatio: Boolean = TuningPreferencesDefaults.DEFAULT_SHOW_VERTICAL_RATIO,
    val showGroundContactBalance: Boolean = TuningPreferencesDefaults.DEFAULT_SHOW_GROUND_CONTACT_BALANCE
) {
    /**
     * Returns whether [sensorType] is enabled for UI display (`REQ-SET-152.1`).
     * Non-Running-Dynamics sensors always return `true`.
     */
    fun isRunningDynamicsSensorVisible(sensorType: SensorType): Boolean = when (sensorType) {
        SensorType.STEP_LENGTH -> showStepLength
        SensorType.VERTICAL_OSCILLATION -> showVerticalOscillation
        SensorType.GROUND_CONTACT_TIME -> showGroundContactTime
        SensorType.VERTICAL_RATIO -> showVerticalRatio
        SensorType.GROUND_CONTACT_BALANCE -> showGroundContactBalance
        else -> true
    }

    val showAntMissingAdapterWarnings: Boolean
        get() = !suppressAntMissingAdapterDialog

    /** Derived from canonical [radarLightControlMode] (`REQ-CON-056.1`). */
    val radarLightAutoMode: Boolean
        get() = radarLightControlMode == RadarLightControlMode.SMART_AUTOMATION

    /** Derived from canonical [radarLightControlMode] (`REQ-CON-056.1`). */
    val radarAutoLightControl: Boolean
        get() = radarLightControlMode == RadarLightControlMode.FIXED_WORKOUT_MODE

    /** Derived from canonical [radarLightControlMode] (`REQ-CON-056.1`). */
    val radarSmartLightAutomation: Boolean
        get() = radarLightControlMode == RadarLightControlMode.SMART_AUTOMATION

    @Deprecated("Use elevationXAxisDomain or telemetryXAxisDomain", ReplaceWith("elevationXAxisDomain"))
    val profileXAxisDomain: ProfileXAxisDomain
        get() = elevationXAxisDomain

    @Deprecated("Use constructor with elevationXAxisDomain and telemetryXAxisDomain")
    constructor(
        profileXAxisDomain: ProfileXAxisDomain,
        cockpitFontFamily: CockpitFontFamily = TuningPreferencesDefaults.COCKPIT_FONT_FAMILY,
        cockpitFontWeight: CockpitFontWeight = TuningPreferencesDefaults.COCKPIT_FONT_WEIGHT,
        fullDimFactor: Float = TuningPreferencesDefaults.FULL_DIM_FACTOR,
        mediumDimFactor: Float = TuningPreferencesDefaults.MEDIUM_DIM_FACTOR,
        slopeFlatThreshold: Float = TuningPreferencesDefaults.SLOPE_FLAT_THRESHOLD,
        slopeSteepThreshold: Float = TuningPreferencesDefaults.SLOPE_STEEP_THRESHOLD,
        wakeupDurationSec: Int = TuningPreferencesDefaults.WAKEUP_DURATION_SEC,
        downwardDelaySec: Int = TuningPreferencesDefaults.DOWNWARD_DELAY_SEC,
        gpsAccuracyThresholdMeters: Float = TuningPreferencesDefaults.GPS_ACCURACY_THRESHOLD_M,
        altitudeFilterWindowSec: Int = TuningPreferencesDefaults.ALTITUDE_FILTER_WINDOW_SEC,
        slopeMinSpeedMps: Float = TuningPreferencesDefaults.SLOPE_MIN_SPEED_MPS,
        paceCeilingMinKm: Float = TuningPreferencesDefaults.DEFAULT_PACE_CEILING_MIN_KM
    ) : this(
        elevationXAxisDomain = profileXAxisDomain,
        telemetryXAxisDomain = profileXAxisDomain,
        cockpitFontFamily = cockpitFontFamily,
        cockpitFontWeight = cockpitFontWeight,
        fullDimFactor = fullDimFactor,
        mediumDimFactor = mediumDimFactor,
        slopeFlatThreshold = slopeFlatThreshold,
        slopeSteepThreshold = slopeSteepThreshold,
        wakeupDurationSec = wakeupDurationSec,
        downwardDelaySec = downwardDelaySec,
        gpsAccuracyThresholdMeters = gpsAccuracyThresholdMeters,
        altitudeFilterWindowSec = altitudeFilterWindowSec,
        slopeMinSpeedMps = slopeMinSpeedMps,
        paceCeilingMinKm = paceCeilingMinKm
    )
}
