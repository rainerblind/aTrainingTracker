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

package com.atrainingtracker.trainingtracker.ui.navigation

import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.cloud.googledrive.GoogleDriveAuthManager
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Types of settings modal bottom sheets hosted in the single-activity architecture (REQ-UI-159).
 */
enum class SettingsBottomSheetType {
    STRAVA,
    DROPBOX,
    GOOGLE_DRIVE,
    UNITS,
    DISPLAY,
    SEARCH,
    ACTIVITY_TYPE,
    HEALTH_CONNECT
}

/**
 * Type-safe route identifiers and drawer ID mapping for Jetpack Compose Navigation (REQ-UI-159).
 */
object NavRoutes {
    const val START_TRACKING = "start_tracking"
    const val WORKOUTS = "workouts"
    const val ARG_WORKOUT_ID = "workoutId"
    const val WORKOUTS_PATTERN = "workouts?pushed={pushed}&workoutId={workoutId}"
    const val RACES_EPICS = "races_epics"
    const val ARG_PUSHED = "pushed"
    const val PERIODS = "periods"
    const val MORNING_HRV = "morning_hrv"
    const val ARG_FORCE_FULL_HRV = "forceFullHrv"
    const val MORNING_HRV_PATTERN = "morning_hrv?forceFullHrv={forceFullHrv}"
    const val HRV_TEST = "hrv_test"
    const val MAP = "map"
    const val MAP_PATTERN = "map?locationId={locationId}"
    const val ARG_LOCATION_ID = "locationId"
    const val OFFLINE_MAPS = "offline_maps"
    const val OFFLINE_MAPS_PATTERN = "offline_maps?pushed={pushed}"
    const val SEGMENTS = "segments"
    const val ROUTES = "routes"
    const val START_LOCATIONS = "start_locations"
    const val LOCATIONS = "locations"
    const val LOCATIONS_PATTERN = "locations?clusterId={clusterId}"
    const val ARG_CLUSTER_ID = "clusterId"
    const val SENSORS = "sensors"
    const val EQUIPMENT = "equipment"
    const val BIKES = "bikes"
    const val SHOES = "shoes"
    const val SPORT_TYPES = "sport_types"
    const val AUTO_PAUSE = "auto_pause"
    const val TRAINING_ZONES = "training_zones"
    const val TRAINING_ZONES_PATTERN =
        "training_zones?initialTab={initialTab}&promptReason={promptReason}&pushed={pushed}"
    const val ARG_INITIAL_TAB = "initialTab"
    const val ARG_PROMPT_REASON = "promptReason"
    const val ATHLETE_PROFILE = "athlete_profile"
    const val ARG_TAB = "tab"
    const val ATHLETE_PROFILE_PATTERN = "athlete_profile?tab={tab}"
    const val ATHLETE_PROFILE_TAB_HRV = "hrv"
    const val BACKUP_RESTORE = "backup_restore"
    const val ADVANCED_SETTINGS = "advanced_settings"
    const val ADVANCED_SETTINGS_PATTERN = "advanced_settings?pushed={pushed}"
    const val TIPS_GUIDE = "tips_guide"
    const val TIPS_GUIDE_PATTERN = "tips_guide?pushed={pushed}"
    const val TRACKING_LAYOUTS = "tracking_layouts"
    const val SUPPORTER = "supporter"
    const val ARG_PLAN_ID = "planId"
    const val SUPPORTER_PATTERN = "supporter?planId={planId}&pushed={pushed}"
    const val SPORTING_JOURNEY = "sporting_journey"
    const val SPORTING_JOURNEY_PATTERN = "sporting_journey?pushed={pushed}"
    const val DEVELOPER_MENU = "developer_menu"
    const val DEVELOPER_MENU_PATTERN = "developer_menu?pushed={pushed}"

    /**
     * Builds a navigation route to the full-screen My Sporting Journey destination (`REQ-SPT-001`, `ATT-9835`).
     */
    fun sportingJourney(pushed: Boolean = true): String =
        if (pushed) "$SPORTING_JOURNEY?$ARG_PUSHED=true" else SPORTING_JOURNEY

    private fun encodeQueryParam(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")

    /**
     * Builds a navigation route to the Supporter screen, optionally pre-selecting a base plan
     * (REQ-SET-088.5, REQ-STB-056.3).
     */
    fun supporter(planId: String? = null, pushed: Boolean = false): String {
        val base = if (planId != null) "$SUPPORTER?$ARG_PLAN_ID=${encodeQueryParam(planId)}" else SUPPORTER
        return if (pushed) {
            if (base.contains("?")) "$base&$ARG_PUSHED=true" else "$base?$ARG_PUSHED=true"
        } else {
            base
        }
    }

    /**
     * Builds a navigation route to the Advanced Settings screen, optionally marking it as pushed contextual navigation.
     */
    fun advancedSettings(pushed: Boolean = false): String =
        if (pushed) "$ADVANCED_SETTINGS?$ARG_PUSHED=true" else ADVANCED_SETTINGS

    /**
     * Builds a navigation route to the Offline Maps Manager screen, optionally marking it as
     * pushed contextual navigation (REQ-MAP-072.4, ATT-9862).
     */
    fun offlineMaps(pushed: Boolean = false): String =
        if (pushed) "$OFFLINE_MAPS?$ARG_PUSHED=true" else OFFLINE_MAPS

    /**
     * Builds a navigation route to the Tips & Guide screen, optionally marking it as pushed contextual navigation.
     */
    fun tipsGuide(pushed: Boolean = false): String =
        if (pushed) "$TIPS_GUIDE?$ARG_PUSHED=true" else TIPS_GUIDE

    /**
     * Builds a navigation route to the Developer Menu screen, optionally marking it as pushed
     * contextual navigation (ATT-7659 / REQ-SET-087.2).
     */
    fun developerMenu(pushed: Boolean = false): String =
        if (pushed) "$DEVELOPER_MENU?$ARG_PUSHED=true" else DEVELOPER_MENU

    /**
     * Builds a navigation route to Training Zones, optionally parameterized with an initial tab
     * and onboarding prompt reason (REQ-UI-374.3).
     */
    fun trainingZones(initialTab: Int = 0, promptReason: String? = null, pushed: Boolean = false): String {
        val base = if (initialTab != 0 || promptReason != null) {
            val reasonParam = promptReason?.let { "&promptReason=${encodeQueryParam(it)}" } ?: ""
            "training_zones?$ARG_INITIAL_TAB=$initialTab$reasonParam"
        } else {
            TRAINING_ZONES
        }
        return if (pushed) {
            if (base.contains("?")) "$base&$ARG_PUSHED=true" else "$base?$ARG_PUSHED=true"
        } else {
            base
        }
    }

    /**
     * Builds a navigation route to the Morning HRV Check screen, optionally forcing the full HRV
     * measurement UI regardless of the Start Screen toggle (e.g., when opened from Athlete
     * Profile -> HRV tab; REQ-HRV-045.1).
     */
    fun morningHrv(forceFullHrv: Boolean = false): String =
        if (forceFullHrv) "$MORNING_HRV?$ARG_FORCE_FULL_HRV=true" else MORNING_HRV

    /**
     * Builds a navigation route to Fitness & Physiology (`AthleteProfileScreen`), optionally
     * targeting a semantic tab key such as [ATHLETE_PROFILE_TAB_HRV] (`REQ-HRV-058.1`, `ATT-10430`).
     */
    fun athleteProfile(tab: String? = null): String {
        val normalizedTab = tab?.trim()?.takeIf { it.isNotEmpty() }
        return if (normalizedTab != null) {
            "$ATHLETE_PROFILE?$ARG_TAB=${encodeQueryParam(normalizedTab)}"
        } else {
            ATHLETE_PROFILE
        }
    }

    /**
     * Builds a navigation route to the Workouts destination, optionally marking it as pushed contextual navigation
     * and optionally opening a specific [workoutId] directly in Workout Details (`REQ-SET-138.4`).
     */
    fun workouts(pushed: Boolean = false, workoutId: Long? = null): String {
        val validWorkoutId = workoutId?.takeIf { it > 0L }
        return when {
            pushed && validWorkoutId != null -> "$WORKOUTS?$ARG_PUSHED=true&$ARG_WORKOUT_ID=$validWorkoutId"
            validWorkoutId != null -> "$WORKOUTS?$ARG_WORKOUT_ID=$validWorkoutId"
            pushed -> "$WORKOUTS?$ARG_PUSHED=true"
            else -> WORKOUTS
        }
    }

    /**
     * Builds a navigation route to the central map, optionally parameterized with a target location ID.
     */
    fun map(locationId: Long? = null): String =
        if (locationId != null && locationId > 0) "map?$ARG_LOCATION_ID=$locationId" else MAP

    /**
     * Builds a navigation route to the cluster destination, optionally parameterized with a target cluster ID.
     */
    fun locations(clusterId: Long? = null): String =
        if (clusterId != null && clusterId > 0) "locations?$ARG_CLUSTER_ID=$clusterId" else LOCATIONS

    /**
     * Resolves a drawer item resource ID to its primary Compose navigation route.
     * Returns null if the item ID corresponds to a bottom sheet, dialog, or external intent.
     */
    fun fromDrawerItemId(itemId: Int): String? = when (itemId) {
        R.id.drawer_start_tracking -> START_TRACKING
        R.id.drawer_workouts -> WORKOUTS
        R.id.drawer_races_epics -> RACES_EPICS
        R.id.drawer_periods -> PERIODS
        R.id.drawer_morning_hrv -> MORNING_HRV
        R.id.drawer_map -> MAP
        R.id.drawer_offline_maps -> OFFLINE_MAPS
        R.id.drawer_segments -> SEGMENTS
        R.id.drawer_routes -> ROUTES
        R.id.drawer_start_locations -> START_LOCATIONS
        R.id.drawer_my_locations -> LOCATIONS
        R.id.drawer_my_sensors -> SENSORS
        R.id.drawer_equipment -> EQUIPMENT
        R.id.drawer_bikes -> BIKES
        R.id.drawer_shoes -> SHOES
        R.id.drawer_sport_types -> SPORT_TYPES
        R.id.drawer_auto_pause -> AUTO_PAUSE
        R.id.drawer_training_zones -> TRAINING_ZONES
        R.id.drawer_athlete_profile -> ATHLETE_PROFILE
        R.id.drawer_export, R.id.drawer_backup_restore -> BACKUP_RESTORE
        R.id.drawer_advanced_tuning -> ADVANCED_SETTINGS
        R.id.drawer_tips_guide -> TIPS_GUIDE
        R.id.drawer_supporter -> SUPPORTER
        R.id.drawer_developer_menu -> DEVELOPER_MENU
        else -> null
    }

    /**
     * Resolves a Compose route to its corresponding drawer navigation menu resource ID.
     */
    fun toDrawerItemId(route: String?): Int = when (route?.substringBefore("?")?.substringBefore("/")) {
        START_TRACKING -> R.id.drawer_start_tracking
        WORKOUTS -> R.id.drawer_workouts
        RACES_EPICS -> R.id.drawer_races_epics
        PERIODS, SPORTING_JOURNEY -> R.id.drawer_periods
        MORNING_HRV -> R.id.drawer_morning_hrv
        MAP -> R.id.drawer_map
        OFFLINE_MAPS -> R.id.drawer_offline_maps
        SEGMENTS -> R.id.drawer_segments
        ROUTES -> R.id.drawer_routes
        START_LOCATIONS -> R.id.drawer_start_locations
        LOCATIONS -> R.id.drawer_my_locations
        SENSORS -> R.id.drawer_my_sensors
        EQUIPMENT -> R.id.drawer_equipment
        BIKES -> R.id.drawer_bikes
        SHOES -> R.id.drawer_shoes
        SPORT_TYPES -> R.id.drawer_sport_types
        AUTO_PAUSE -> R.id.drawer_auto_pause
        TRAINING_ZONES, HRV_TEST -> R.id.drawer_training_zones
        ATHLETE_PROFILE -> R.id.drawer_athlete_profile
        BACKUP_RESTORE -> R.id.drawer_backup_restore
        ADVANCED_SETTINGS -> R.id.drawer_advanced_tuning
        TIPS_GUIDE -> R.id.drawer_tips_guide
        TRACKING_LAYOUTS -> R.id.drawer_tracking_layouts
        SUPPORTER -> R.id.drawer_supporter
        DEVELOPER_MENU -> R.id.drawer_developer_menu
        else -> R.id.drawer_start_tracking
    }

    /**
     * Resolves a drawer item resource ID to a settings bottom sheet type, or null if not a sheet.
     */
    fun toBottomSheetType(itemId: Int): SettingsBottomSheetType? = when (itemId) {
        R.id.drawer_strava -> SettingsBottomSheetType.STRAVA
        R.id.drawer_dropbox -> SettingsBottomSheetType.DROPBOX
        R.id.drawer_google_drive ->
            if (GoogleDriveAuthManager.isSupported) SettingsBottomSheetType.GOOGLE_DRIVE else null
        R.id.drawer_health_connect -> SettingsBottomSheetType.HEALTH_CONNECT
        R.id.drawer_units -> SettingsBottomSheetType.UNITS
        R.id.drawer_display_settings -> SettingsBottomSheetType.DISPLAY
        R.id.drawer_tracking_layouts -> SettingsBottomSheetType.ACTIVITY_TYPE
        else -> null
    }

    fun toSettingsBottomSheetType(itemId: Int): SettingsBottomSheetType? = toBottomSheetType(itemId)
}
