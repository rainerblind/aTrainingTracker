/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.settings

import com.atrainingtracker.banalservice.devices.radar.RadarLightMode
import com.atrainingtracker.trainingtracker.climbs.ClimbScoringFormula
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [TuningConfig] and [TuningPreferencesDefaults] (TST-SET-062).
 * Verifies default parameter values, clamping boundaries, and safety invariants.
 */
// Linked test specs: TST-SET-063
class TuningConfigTest {

    @Test
    fun defaultValues_conformToEstablishedBehavior() {
        val config = TuningConfig()
        assertEquals(0.25f, config.fullDimFactor, 0.001f)
        assertEquals(0.50f, config.mediumDimFactor, 0.001f)
        assertEquals(2.0f, config.slopeFlatThreshold, 0.001f)
        assertEquals(5.0f, config.slopeSteepThreshold, 0.001f)
        assertEquals(15, config.wakeupDurationSec)
        assertEquals(3, config.downwardDelaySec)
        assertEquals(50.0f, config.gpsAccuracyThresholdMeters, 0.001f)
        assertEquals(50.0f, TuningPreferencesDefaults.GPS_ACCURACY_THRESHOLD_M, 0.001f)
        assertEquals(21, config.altitudeFilterWindowSec)
        assertEquals(0.5f, config.slopeMinSpeedMps, 0.001f)
        assertEquals(1.0f, config.routeSelectionRadiusKm, 0.001f)
        assertEquals(1.0f, TuningPreferencesDefaults.DEFAULT_ROUTE_SELECTION_RADIUS_KM, 0.001f)
        assertEquals(1.00f, config.navigationCueTransparency, 0.001f)
        assertEquals(1.00f, TuningPreferencesDefaults.DEFAULT_NAVIGATION_CUE_TRANSPARENCY, 0.001f)
        assertEquals(4, config.navigationCueDismissDurationSec)
        assertEquals(4, TuningPreferencesDefaults.DEFAULT_NAVIGATION_CUE_DISMISS_DURATION_SEC)
        assertEquals(false, config.suppressAntMissingAdapterDialog)
        assertEquals(false, TuningPreferencesDefaults.SUPPRESS_ANT_MISSING_ADAPTER_DIALOG)
        assertEquals(true, config.showAntMissingAdapterWarnings)
        assertEquals(0.10f, config.mapFollowMeSpeedSmoothingAlpha, 0.001f)
        assertEquals(0.10f, TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_SPEED_SMOOTHING_ALPHA, 0.001f)
        assertEquals(0.15f, config.mapFollowMeBearingSmoothingAlpha, 0.001f)
        assertEquals(0.15f, TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_BEARING_SMOOTHING_ALPHA, 0.001f)
        assertEquals(true, config.autoFollowUniqueRouteEnabled)
        assertEquals(true, TuningPreferencesDefaults.DEFAULT_AUTO_FOLLOW_UNIQUE_ROUTE_ENABLED)
        assertEquals(100.0f, config.turnCueCountdownDistanceMeters, 0.001f)
        assertEquals(100.0f, TuningPreferencesDefaults.TURN_CUE_COUNTDOWN_DISTANCE_METERS, 0.001f)
        assertEquals(200.0f, config.clusterTolEndpoints, 0.001f)
        assertEquals(200.0f, TuningPreferencesDefaults.CLUSTER_TOL_ENDPOINTS, 0.001f)
        assertEquals(400.0f, config.clusterTolApex, 0.001f)
        assertEquals(400.0f, TuningPreferencesDefaults.CLUSTER_TOL_APEX, 0.001f)
        assertEquals(0.20f, config.clusterTolDistance, 0.001f)
        assertEquals(0.20f, TuningPreferencesDefaults.CLUSTER_TOL_DISTANCE, 0.001f)
        assertEquals(400.0f, config.clusterTolAltitudePos, 0.001f)
        assertEquals(400.0f, TuningPreferencesDefaults.CLUSTER_TOL_ALTITUDE_POS, 0.001f)
        assertEquals(true, config.clusterUseSportType)
        assertEquals(true, TuningPreferencesDefaults.CLUSTER_USE_SPORT_TYPE)
        assertEquals(true, config.clusterUseAltitudePos)
        assertEquals(true, TuningPreferencesDefaults.CLUSTER_USE_ALTITUDE_POS)
        assertEquals(RadarOverlayMode.SMART_OVERLAY, config.radarOverlayMode)
        assertEquals(RadarOverlayMode.SMART_OVERLAY, TuningPreferencesDefaults.RADAR_OVERLAY_MODE)
        assertEquals(RadarEdgeSide.RIGHT, config.radarEdgeSide)
        assertEquals(RadarEdgeSide.RIGHT, TuningPreferencesDefaults.RADAR_EDGE_SIDE)
        assertEquals(RadarSmartOverlayVehicleStyle.TOP_DOWN_VEHICLES, config.radarSmartOverlayVehicleStyle)
        assertEquals(
            RadarSmartOverlayVehicleStyle.TOP_DOWN_VEHICLES,
            TuningPreferencesDefaults.RADAR_SMART_OVERLAY_VEHICLE_STYLE
        )
        assertEquals(RadarAudioAlertMode.ALL_ALERTS, config.radarAudioAlertMode)
        assertEquals(RadarAudioAlertMode.ALL_ALERTS, TuningPreferencesDefaults.RADAR_AUDIO_ALERT_MODE)
        assertEquals(90, config.radarAlertVolume)
        assertEquals(90, TuningPreferencesDefaults.RADAR_ALERT_VOLUME)
        assertEquals(true, config.radarSpeakerBoost)
        assertEquals(true, TuningPreferencesDefaults.RADAR_SPEAKER_BOOST)
        assertEquals(RadarAudioRoute.SYSTEM_DEFAULT, config.radarAudioRoute)
        assertEquals(RadarAudioRoute.SYSTEM_DEFAULT, TuningPreferencesDefaults.RADAR_AUDIO_ROUTE)
        assertEquals(true, config.radarHapticAlert)
        assertEquals(true, TuningPreferencesDefaults.RADAR_HAPTIC_ALERT)
        assertEquals(RadarLightMode.DAY_FLASH, config.radarLightDefaultMode)
        assertEquals(RadarLightMode.DAY_FLASH, TuningPreferencesDefaults.RADAR_LIGHT_DEFAULT_MODE)
        assertEquals(RadarLightControlMode.SMART_AUTOMATION, config.radarLightControlMode)
        assertEquals(RadarLightControlMode.SMART_AUTOMATION, TuningPreferencesDefaults.RADAR_LIGHT_CONTROL_MODE)
        assertEquals(false, config.radarAutoLightControl)
        assertEquals(false, TuningPreferencesDefaults.RADAR_AUTO_LIGHT_CONTROL)
        assertEquals(true, config.radarPelotonAudioSync)
        assertEquals(true, TuningPreferencesDefaults.RADAR_PELOTON_AUDIO_SYNC)
        assertEquals(false, config.radarSmartUrbanMute)
        assertEquals(false, TuningPreferencesDefaults.RADAR_SMART_URBAN_MUTE)
        assertEquals(true, config.radarSmartLightAutomation)
        assertEquals(true, TuningPreferencesDefaults.RADAR_SMART_LIGHT_AUTOMATION)
        assertEquals(true, config.radarSpatialAudioEnabled)
        assertEquals(true, TuningPreferencesDefaults.RADAR_SPATIAL_AUDIO_ENABLED)
        assertEquals(true, config.radarSpeedPitchModulation)
        assertEquals(true, TuningPreferencesDefaults.RADAR_SPEED_PITCH_MODULATION)
        assertEquals(RadarTrafficOrientation.RIGHT_HAND, config.radarTrafficOrientation)
        assertEquals(RadarTrafficOrientation.RIGHT_HAND, TuningPreferencesDefaults.RADAR_TRAFFIC_ORIENTATION)
        assertEquals(true, config.radarLaneChangeTickEnabled)
        assertEquals(true, TuningPreferencesDefaults.RADAR_LANE_CHANGE_TICK_ENABLED)
        assertEquals(ClimbScoringFormula.FIETS, config.climbScoringFormula)
        assertEquals(ClimbScoringFormula.FIETS, TuningPreferencesDefaults.DEFAULT_CLIMB_SCORING_FORMULA)
        // TST-UI-525.1
        assertEquals(true, config.showMorningCheckOnStartScreen)
        assertEquals(true, TuningPreferencesDefaults.DEFAULT_SHOW_MORNING_CHECK_ON_START_SCREEN)
        assertEquals(8, config.morningCheckCutoffHour)
        assertEquals(8, TuningPreferencesDefaults.DEFAULT_MORNING_CHECK_CUTOFF_HOUR)
    }

    @Test
    fun defaultsConstants_matchExpectedBounds() {
        assertEquals(0.05f, TuningPreferencesDefaults.MIN_FULL_DIM_FACTOR, 0.001f)
        assertEquals(0.50f, TuningPreferencesDefaults.MAX_FULL_DIM_FACTOR, 0.001f)
        assertEquals(0.20f, TuningPreferencesDefaults.MIN_MEDIUM_DIM_FACTOR, 0.001f)
        assertEquals(0.90f, TuningPreferencesDefaults.MAX_MEDIUM_DIM_FACTOR, 0.001f)

        assertEquals(0.5f, TuningPreferencesDefaults.MIN_ROUTE_SELECTION_RADIUS_KM, 0.001f)
        assertEquals(10.0f, TuningPreferencesDefaults.MAX_ROUTE_SELECTION_RADIUS_KM, 0.001f)

        assertEquals(0.20f, TuningPreferencesDefaults.MIN_NAVIGATION_CUE_TRANSPARENCY, 0.001f)
        assertEquals(1.00f, TuningPreferencesDefaults.MAX_NAVIGATION_CUE_TRANSPARENCY, 0.001f)
        assertEquals((1..10).toList(), TuningPreferencesDefaults.NAVIGATION_CUE_DISMISS_OPTIONS)
        assertEquals(30.0f, TuningPreferencesDefaults.MIN_TURN_CUE_COUNTDOWN_DISTANCE_METERS, 0.001f)
        assertEquals(300.0f, TuningPreferencesDefaults.MAX_TURN_CUE_COUNTDOWN_DISTANCE_METERS, 0.001f)

        assertEquals(0.0f, TuningPreferencesDefaults.MIN_SLOPE_FLAT, 0.001f)
        assertEquals(5.0f, TuningPreferencesDefaults.MAX_SLOPE_FLAT, 0.001f)
        assertEquals(2.0f, TuningPreferencesDefaults.MIN_SLOPE_STEEP, 0.001f)
        assertEquals(15.0f, TuningPreferencesDefaults.MAX_SLOPE_STEEP, 0.001f)

        assertEquals(5, TuningPreferencesDefaults.MIN_WAKEUP_SEC)
        assertEquals(60, TuningPreferencesDefaults.MAX_WAKEUP_SEC)
        assertEquals(1, TuningPreferencesDefaults.MIN_DOWNWARD_DELAY_SEC)
        assertEquals(15, TuningPreferencesDefaults.MAX_DOWNWARD_DELAY_SEC)

        assertEquals(10.0f, TuningPreferencesDefaults.MIN_GPS_ACCURACY_M, 0.001f)
        assertEquals(500.0f, TuningPreferencesDefaults.MAX_GPS_ACCURACY_M, 0.001f)
        assertEquals(5, TuningPreferencesDefaults.MIN_ALTITUDE_WINDOW_SEC)
        assertEquals(60, TuningPreferencesDefaults.MAX_ALTITUDE_WINDOW_SEC)
        assertEquals(0.2f, TuningPreferencesDefaults.MIN_SLOPE_SPEED_MPS, 0.001f)
        assertEquals(2.0f, TuningPreferencesDefaults.MAX_SLOPE_SPEED_MPS, 0.001f)
        // TST-UI-525.1
        assertEquals(6, TuningPreferencesDefaults.MIN_MORNING_CHECK_CUTOFF_HOUR)
        assertEquals(11, TuningPreferencesDefaults.MAX_MORNING_CHECK_CUTOFF_HOUR)
    }

    @Test
    fun relationalInvariants_holdForDefaults() {
        val config = TuningConfig()
        assertTrue("mediumDimFactor must be >= fullDimFactor", config.mediumDimFactor >= config.fullDimFactor)
        assertTrue("slopeSteepThreshold must be >= slopeFlatThreshold", config.slopeSteepThreshold >= config.slopeFlatThreshold)
        assertTrue("fullDimFactor must be >= 0.05 safety floor", config.fullDimFactor >= 0.05f)
        assertTrue("slopeMinSpeedMps must be >= 0.2 m/s floor", config.slopeMinSpeedMps >= 0.2f)
    }

    @Test
    fun clampingSimulation_enforcesBoundsAndCrossRelations() {
        // Test lower out-of-bounds
        val rawFullDim = 0.01f
        val clampedFullDim = rawFullDim.coerceIn(
            TuningPreferencesDefaults.MIN_FULL_DIM_FACTOR,
            TuningPreferencesDefaults.MAX_FULL_DIM_FACTOR
        )
        assertEquals(0.05f, clampedFullDim, 0.001f)

        // Test medium dim clamped above full dim
        val rawMediumDim = 0.03f
        val clampedMediumDim = rawMediumDim.coerceIn(
            clampedFullDim,
            TuningPreferencesDefaults.MAX_MEDIUM_DIM_FACTOR
        )
        assertEquals(0.05f, clampedMediumDim, 0.001f)

        // Test upper out-of-bounds
        val rawWakeup = 120
        val clampedWakeup = rawWakeup.coerceIn(
            TuningPreferencesDefaults.MIN_WAKEUP_SEC,
            TuningPreferencesDefaults.MAX_WAKEUP_SEC
        )
        assertEquals(60, clampedWakeup)

        val rawDownward = 0
        val clampedDownward = rawDownward.coerceIn(
            TuningPreferencesDefaults.MIN_DOWNWARD_DELAY_SEC,
            TuningPreferencesDefaults.MAX_DOWNWARD_DELAY_SEC
        )
        assertEquals(1, clampedDownward)

        val rawSlopeFlat = 6.0f
        val clampedSlopeFlat = rawSlopeFlat.coerceIn(
            TuningPreferencesDefaults.MIN_SLOPE_FLAT,
            TuningPreferencesDefaults.MAX_SLOPE_FLAT
        )
        assertEquals(5.0f, clampedSlopeFlat, 0.001f)

        val rawSlopeSteep = 3.0f // lower than flat 5.0f
        val clampedSlopeSteep = rawSlopeSteep.coerceIn(
            clampedSlopeFlat,
            TuningPreferencesDefaults.MAX_SLOPE_STEEP
        )
        assertEquals(5.0f, clampedSlopeSteep, 0.001f)

        val rawSlopeSpeed = 0.05f
        val clampedSlopeSpeed = rawSlopeSpeed.coerceIn(
            TuningPreferencesDefaults.MIN_SLOPE_SPEED_MPS,
            TuningPreferencesDefaults.MAX_SLOPE_SPEED_MPS
        )
        assertEquals(0.2f, clampedSlopeSpeed, 0.001f)

        val rawCutoffLow = 4
        val clampedCutoffLow = rawCutoffLow.coerceIn(
            TuningPreferencesDefaults.MIN_MORNING_CHECK_CUTOFF_HOUR,
            TuningPreferencesDefaults.MAX_MORNING_CHECK_CUTOFF_HOUR
        )
        assertEquals(6, clampedCutoffLow)

        // TST-UI-525.1: clamp persisted legacy >11 and out-of-range values into 6..11
        for (rawCutoffHigh in listOf(12, 23, 25)) {
            val clampedCutoffHigh = rawCutoffHigh.coerceIn(
                TuningPreferencesDefaults.MIN_MORNING_CHECK_CUTOFF_HOUR,
                TuningPreferencesDefaults.MAX_MORNING_CHECK_CUTOFF_HOUR
            )
            assertEquals(11, clampedCutoffHigh)
        }
    }

    @Test
    fun testDefaultPoolLength_defaultsBoundsAndPresetResolution() {
        val defaultConfig = TuningConfig()
        assertEquals(25.0f, defaultConfig.defaultPoolLengthMeters, 0.001f)
        assertEquals(PoolLengthUnit.METERS, defaultConfig.defaultPoolLengthUnit)

        assertTrue(
            "KEY_DEFAULT_POOL_LENGTH_METERS must be in ALL_KEYS",
            TuningPreferencesDataStore.ALL_KEYS.contains(TuningPreferencesDataStore.KEY_DEFAULT_POOL_LENGTH_METERS)
        )
        assertTrue(
            "KEY_DEFAULT_POOL_LENGTH_UNIT must be in ALL_KEYS",
            TuningPreferencesDataStore.ALL_KEYS.contains(TuningPreferencesDataStore.KEY_DEFAULT_POOL_LENGTH_UNIT)
        )

        val clampedLow = 2.0f.coerceIn(
            TuningPreferencesDefaults.MIN_POOL_LENGTH_METERS,
            TuningPreferencesDefaults.MAX_POOL_LENGTH_METERS
        )
        assertEquals(10.0f, clampedLow, 0.001f)

        val clampedHigh = 250.0f.coerceIn(
            TuningPreferencesDefaults.MIN_POOL_LENGTH_METERS,
            TuningPreferencesDefaults.MAX_POOL_LENGTH_METERS
        )
        assertEquals(100.0f, clampedHigh, 0.001f)
    }
}
