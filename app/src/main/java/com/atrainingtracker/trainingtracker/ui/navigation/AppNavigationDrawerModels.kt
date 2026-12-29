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

import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.atrainingtracker.BuildConfig
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.cloud.googledrive.GoogleDriveAuthManager

/**
 * Configuration model representing a single item in the navigation drawer.
 *
 * @property id Android resource ID associated with the navigation destination.
 * @property iconRes Drawable resource ID for the item's leading icon.
 * @property titleRes String resource ID for the item's localized display label.
 * @property tintIcon Whether the icon should adapt with theme-aware contrast tinting.
 */
data class DrawerItemConfig(
    val id: Int,
    val iconRes: Int,
    val titleRes: Int,
    val tintIcon: Boolean = true
)

/**
 * Configuration model representing a logical section/group of items in the navigation drawer.
 *
 * @property titleRes String resource ID for the category section header.
 * @property items List of [DrawerItemConfig] entries belonging to this category.
 * @property collapsible Whether this section defaults to collapsed unless an item inside is active.
 */
data class DrawerGroup(
    val titleRes: Int,
    val items: List<DrawerItemConfig>,
    val collapsible: Boolean = false
)

/**
 * Controller holding reactive state for [AppNavigationDrawer].
 */
class NavigationDrawerController(
    initialSelectedItemId: Int = R.id.drawer_start_tracking,
    initialStartTrackingTitleRes: Int = R.string.tab_start
) {
    var selectedItemId: Int by mutableIntStateOf(initialSelectedItemId)
    var startTrackingTitleRes: Int by mutableIntStateOf(initialStartTrackingTitleRes)
    var activeBottomSheet: SettingsBottomSheetType? by mutableStateOf(null)

    private var _unboundIsDrawerOpen by mutableStateOf(false)
    private var openDrawerAction: (() -> Unit)? = null
    private var closeDrawerAction: (() -> Unit)? = null
    private var isDrawerOpenProvider: (() -> Boolean)? = null

    val isDrawerOpen: Boolean
        get() = isDrawerOpenProvider?.invoke() ?: _unboundIsDrawerOpen

    fun openDrawer() {
        val action = openDrawerAction
        if (action != null) action.invoke() else _unboundIsDrawerOpen = true
    }

    fun closeDrawer() {
        val action = closeDrawerAction
        if (action != null) action.invoke() else _unboundIsDrawerOpen = false
    }

    fun bindDrawer(open: () -> Unit, close: () -> Unit, isOpen: () -> Boolean) {
        openDrawerAction = open
        closeDrawerAction = close
        isDrawerOpenProvider = isOpen
    }

    fun unbindDrawer() {
        openDrawerAction = null
        closeDrawerAction = null
        isDrawerOpenProvider = null
    }
}

/**
 * Evaluates whether a drawer item should be highlighted as selected for a given [selectedItemId],
 * including backward-compatible deep-link aliases (REQ-UI-397.1, REQ-UI-397.2).
 */
@VisibleForTesting
fun isDrawerItemSelected(itemId: Int, selectedItemId: Int): Boolean = when (itemId) {
    R.id.drawer_equipment -> selectedItemId == R.id.drawer_equipment ||
        selectedItemId == R.id.drawer_bikes ||
        selectedItemId == R.id.drawer_shoes
    R.id.drawer_backup_restore -> selectedItemId == R.id.drawer_backup_restore ||
        selectedItemId == R.id.drawer_export
    else -> itemId == selectedItemId
}

/**
 * Determines whether a [DrawerGroup] should be initially expanded when rendered (REQ-UI-397.3).
 */
@VisibleForTesting
fun isDrawerGroupInitiallyExpanded(group: DrawerGroup, selectedItemId: Int): Boolean =
    !group.collapsible || group.items.any { isDrawerItemSelected(it.id, selectedItemId) }

/**
 * Creates the list of [DrawerGroup] objects defining the drawer layout and items
 * (REQ-UI-397, REQ-UI-405, REQ-UI-422).
 */
@VisibleForTesting
fun createDrawerGroups(
    startTrackingTitleRes: Int,
    isDebug: Boolean = BuildConfig.DEBUG
): List<DrawerGroup> = listOf(
    createTrainingDrawerGroup(startTrackingTitleRes),
    createMapsDrawerGroup(),
    createMyStuffDrawerGroup(),
    createOnlineCommunitiesDrawerGroup(),
    createSettingsDrawerGroup(isDebug),
    createInfoSupportDrawerGroup()
)

private fun createTrainingDrawerGroup(startTrackingTitleRes: Int): DrawerGroup = DrawerGroup(
    titleRes = R.string.drawer__training,
    collapsible = false,
    items = listOf(
        DrawerItemConfig(R.id.drawer_start_tracking, R.drawable.control_start, startTrackingTitleRes),
        DrawerItemConfig(R.id.drawer_workouts, R.drawable.workout_list, R.string.tab_workouts),
        DrawerItemConfig(R.id.drawer_periods, R.drawable.ic_calendar_month, R.string.workout_periods__periods),
        DrawerItemConfig(R.id.drawer_athlete_profile, R.drawable.ic_athlete_profile, R.string.drawer_athlete_profile),
        DrawerItemConfig(R.id.drawer_races_epics, R.drawable.ic_races_epics, R.string.drawer_races_epics)
    )
)

private fun createMapsDrawerGroup(): DrawerGroup = DrawerGroup(
    titleRes = R.string.drawer__maps,
    collapsible = false,
    items = listOf(
        DrawerItemConfig(R.id.drawer_map, R.drawable.ic_map, R.string.tab_map),
        DrawerItemConfig(R.id.drawer_segments, R.drawable.ic_segment, R.string.segments),
        DrawerItemConfig(R.id.drawer_routes, R.drawable.ic_route, R.string.routes),
        DrawerItemConfig(R.id.drawer_my_locations, R.drawable.ic_favorite_route, R.string.my_locations),
        DrawerItemConfig(R.id.drawer_start_locations, R.drawable.my_locations, R.string.drawer_start_locations)
    )
)

private fun createMyStuffDrawerGroup(): DrawerGroup = DrawerGroup(
    titleRes = R.string.drawer__my_stuff,
    collapsible = true,
    items = listOf(
        DrawerItemConfig(R.id.drawer_my_sensors, R.drawable.ic_my_paired_devices, R.string.devices_myRemoteDevices),
        DrawerItemConfig(R.id.drawer_equipment, R.drawable.ic_equipment_combined, R.string.equipment_management_title)
    )
)

private fun createOnlineCommunitiesDrawerGroup(): DrawerGroup = DrawerGroup(
    titleRes = R.string.prefsOnlineCommunities,
    collapsible = true,
    items = buildList {
        add(
            DrawerItemConfig(
                R.id.drawer_strava,
                R.drawable.logo_square_strava,
                R.string.Strava,
                tintIcon = false
            )
        )
        add(
            DrawerItemConfig(
                R.id.drawer_dropbox,
                R.drawable.dropbox_logo_blue,
                R.string.Dropbox,
                tintIcon = false
            )
        )
        if (GoogleDriveAuthManager.isSupported) {
            add(
                DrawerItemConfig(
                    R.id.drawer_google_drive,
                    R.drawable.ic_google_drive,
                    R.string.google_drive,
                    tintIcon = false
                )
            )
        }
        add(
            DrawerItemConfig(
                R.id.drawer_health_connect,
                R.drawable.ic_health_connect,
                R.string.health_connect_title,
                tintIcon = false
            )
        )
        add(
            DrawerItemConfig(
                R.id.drawer_backup_restore,
                R.drawable.ic_save_to_disc,
                R.string.import_backup
            )
        )
    }
)

private fun createSettingsDrawerGroup(isDebug: Boolean): DrawerGroup = DrawerGroup(
    titleRes = R.string.drawer__settings,
    collapsible = true,
    items = buildList {
        add(DrawerItemConfig(R.id.drawer_training_zones, R.drawable.ic_speed, R.string.prefs_training_zones))
        add(DrawerItemConfig(R.id.drawer_sport_types, R.drawable.ic_sports_combined, R.string.sport_types))
        add(
            DrawerItemConfig(
                R.id.drawer_tracking_layouts,
                R.drawable.ic_table_edit,
                R.string.prefsConfigureDisplaysTitle
            )
        )
        add(DrawerItemConfig(R.id.drawer_display_settings, R.drawable.ic_display_settings, R.string.Display))
        add(DrawerItemConfig(R.id.drawer_offline_maps, R.drawable.ic_map, R.string.offline_maps_title))
        add(DrawerItemConfig(R.id.drawer_auto_pause, R.drawable.ic_pause_circle, R.string.auto_pause_title))
        add(DrawerItemConfig(R.id.drawer_units, R.drawable.ic_square_foot, R.string.prefsUnitsTitle))
        add(DrawerItemConfig(R.id.drawer_advanced_tuning, R.drawable.ic_tune, R.string.advanced_tuning_title))
        if (isDebug) {
            add(DrawerItemConfig(R.id.drawer_developer_menu, R.drawable.ic_settings_24, R.string.developer_menu_title))
        }
    }
)

private fun createInfoSupportDrawerGroup(): DrawerGroup = DrawerGroup(
    titleRes = R.string.drawer__info_support,
    collapsible = true,
    items = listOf(
        DrawerItemConfig(R.id.drawer_supporter, R.drawable.ic_crown, R.string.drawer_supporter),
        DrawerItemConfig(R.id.drawer_tips_guide, R.drawable.ic_tips_and_updates, R.string.drawer_tips_guide),
        DrawerItemConfig(R.id.drawer_privacy_policy, R.drawable.ic_privacy, R.string.privacy_policy)
    )
)
