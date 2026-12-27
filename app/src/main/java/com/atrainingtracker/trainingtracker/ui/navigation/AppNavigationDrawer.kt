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

import android.content.res.Resources
import android.util.Log
import com.atrainingtracker.BuildConfig
import com.atrainingtracker.trainingtracker.cloud.googledrive.GoogleDriveAuthManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.annotation.VisibleForTesting
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.monetization.ProFeatureManager
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.ui.branding.LauncherIconVariant
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.LightPrimary
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource
import com.google.accompanist.drawablepainter.rememberDrawablePainter

/**
 * Configuration model representing a single item in the navigation drawer.
 *
 * @property id Android resource ID associated with the navigation destination (e.g. `R.id.drawer_start_tracking`).
 * @property iconRes Drawable resource ID for the item's leading icon.
 * @property titleRes String resource ID for the item's localized display label.
 * @property tintIcon Whether the icon should adapt with theme-aware contrast tinting. Set false for multi-colored brand assets.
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
 * @property collapsible Whether this section is a collapsible accordion defaulting to collapsed unless an item inside it is active (REQ-UI-397.3).
 */
data class DrawerGroup(
    val titleRes: Int,
    val items: List<DrawerItemConfig>,
    val collapsible: Boolean = false
)

/**
 * Controller holding reactive state for [AppNavigationDrawer].
 *
 * Exposes observable state properties that trigger Compose recomposition when mutated from Java or Kotlin.
 *
 * @property selectedItemId Currently selected navigation item ID.
 * @property startTrackingTitleRes String resource ID for the top tracking drawer item ("Start", "Tracking", or "Pause").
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
 * including backward-compatible deep-link aliases for consolidated destinations (REQ-UI-397.1, REQ-UI-397.2).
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
 * Determines whether a [DrawerGroup] should be initially expanded when rendered.
 * Primary sections (`collapsible = false`) are always expanded; secondary sections (`collapsible = true`)
 * default to collapsed unless the active [selectedItemId] belongs to that group (REQ-UI-397.3).
 */
@VisibleForTesting
fun isDrawerGroupInitiallyExpanded(group: DrawerGroup, selectedItemId: Int): Boolean =
    !group.collapsible || group.items.any { isDrawerItemSelected(it.id, selectedItemId) }

/**
 * Creates the list of [DrawerGroup] objects defining the drawer layout and items (REQ-UI-397, REQ-UI-405, REQ-UI-422).
 */
@VisibleForTesting
fun createDrawerGroups(
    startTrackingTitleRes: Int,
    isDebug: Boolean = BuildConfig.DEBUG
): List<DrawerGroup> {
    return listOf(
        DrawerGroup(
            titleRes = R.string.drawer__training,
            collapsible = false,
            items = listOf(
                DrawerItemConfig(R.id.drawer_start_tracking, R.drawable.control_start, startTrackingTitleRes),
                DrawerItemConfig(R.id.drawer_workouts, R.drawable.workout_list, R.string.tab_workouts),
                DrawerItemConfig(R.id.drawer_periods, R.drawable.ic_calendar_month, R.string.workout_periods__periods),
                DrawerItemConfig(R.id.drawer_athlete_profile, R.drawable.ic_athlete_profile, R.string.drawer_athlete_profile),
                DrawerItemConfig(R.id.drawer_races_epics, R.drawable.ic_races_epics, R.string.drawer_races_epics)
            )
        ),
        DrawerGroup(
            titleRes = R.string.drawer__maps,
            collapsible = false,
            items = listOf(
                DrawerItemConfig(R.id.drawer_map, R.drawable.ic_map, R.string.tab_map),
                DrawerItemConfig(R.id.drawer_segments, R.drawable.ic_segment, R.string.segments),
                DrawerItemConfig(R.id.drawer_routes, R.drawable.ic_route, R.string.routes),
                DrawerItemConfig(R.id.drawer_my_locations, R.drawable.ic_favorite_route, R.string.my_locations),
                DrawerItemConfig(R.id.drawer_start_locations, R.drawable.my_locations, R.string.drawer_start_locations)
            )
        ),
        DrawerGroup(
            titleRes = R.string.drawer__my_stuff,
            collapsible = true,
            items = listOf(
                DrawerItemConfig(R.id.drawer_my_sensors, R.drawable.ic_my_paired_devices, R.string.devices_myRemoteDevices),
                DrawerItemConfig(R.id.drawer_equipment, R.drawable.ic_equipment_combined, R.string.equipment_management_title)
            )
        ),
        DrawerGroup(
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
                add(DrawerItemConfig(R.id.drawer_backup_restore, R.drawable.ic_save_to_disc, R.string.import_backup))
            }
        ),
        DrawerGroup(
            titleRes = R.string.drawer__settings,
            collapsible = true,
            items = buildList {
                add(DrawerItemConfig(R.id.drawer_training_zones, R.drawable.ic_speed, R.string.prefs_training_zones))
                add(DrawerItemConfig(R.id.drawer_sport_types, R.drawable.ic_sports_combined, R.string.sport_types))
                add(DrawerItemConfig(R.id.drawer_tracking_layouts, R.drawable.ic_table_edit, R.string.prefsConfigureDisplaysTitle))
                add(DrawerItemConfig(R.id.drawer_display_settings, R.drawable.ic_display_settings, R.string.Display))
                add(DrawerItemConfig(R.id.drawer_offline_maps, R.drawable.ic_map, R.string.offline_maps_title))
                add(DrawerItemConfig(R.id.drawer_auto_pause, R.drawable.ic_pause_circle, R.string.auto_pause_title))
                add(DrawerItemConfig(R.id.drawer_units, R.drawable.ic_square_foot, R.string.prefsUnitsTitle))
                add(DrawerItemConfig(R.id.drawer_advanced_tuning, R.drawable.ic_tune, R.string.advanced_tuning_title))
                if (isDebug) {
                    add(DrawerItemConfig(R.id.drawer_developer_menu, R.drawable.ic_settings_24, R.string.developer_menu_title))
                }
            }
        ),
        DrawerGroup(
            titleRes = R.string.drawer__info_support,
            collapsible = true,
            items = listOf(
                DrawerItemConfig(R.id.drawer_supporter, R.drawable.ic_crown, R.string.drawer_supporter),
                DrawerItemConfig(R.id.drawer_tips_guide, R.drawable.ic_tips_and_updates, R.string.drawer_tips_guide),
                DrawerItemConfig(R.id.drawer_privacy_policy, R.drawable.ic_privacy, R.string.privacy_policy)
            )
        )
    )
}

/**
 * Declarative Jetpack Compose Navigation Drawer replacing the legacy `NavigationView`.
 *
 * Delivers compact item density (ATT-243), deterministic non-reflective UI layout (ATT-516),
 * and reactive tracking state updates.
 *
 * @param selectedItemId ID of the currently selected destination.
 * @param startTrackingTitleRes Localized string resource ID for the dynamic tracking state label.
 * @param onItemSelected Callback invoked when a navigation drawer row is selected.
 */
@Composable
fun AppNavigationDrawer(
    selectedItemId: Int,
    startTrackingTitleRes: Int,
    onItemSelected: (Int) -> Unit
) {
    val groups = remember(startTrackingTitleRes) {
        createDrawerGroups(startTrackingTitleRes)
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            DrawerHeader()

            groups.forEachIndexed { index, group ->
                DrawerGroupView(
                    group = group,
                    selectedItemId = selectedItemId,
                    onItemSelected = onItemSelected
                )
                if (index < groups.size - 1) {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                    )
                }
            }
            Spacer(modifier = Modifier.navigationBarsPadding().height(24.dp))
        }
    }
}

/**
 * Top header displaying application branding, icon, and title over the landscape background image.
 */
@Composable
fun DrawerHeader() {
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val statusBarHeight = if (topInset > 0.dp) topInset else 36.dp

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(76.dp + statusBarHeight)
    ) {
        val context = LocalContext.current
        val headerDrawable = remember(context) {
            try {
                ContextCompat.getDrawable(context, R.drawable.menu_header_background)
            } catch (e: Throwable) {
                Log.w("AppNavigationDrawer", "Failed to load menu_header_background, falling back to styled background", e)
                null
            }
        }

        if (headerDrawable != null) {
            Image(
                painter = rememberDrawablePainter(drawable = headerDrawable),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.FillWidth,
                alignment = Alignment.BottomCenter
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            )
        }
        val proFeatureManager = remember(context) { ProFeatureManager.getInstance(context.applicationContext) }
        val effectiveTier by proFeatureManager.effectiveTier.collectAsState()
        val activeVariant = LauncherIconVariant.fromTier(effectiveTier)

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 16.dp, end = 16.dp, top = statusBarHeight, bottom = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start
        ) {
            Box(
                modifier = Modifier.size(46.dp),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = if (activeVariant == LauncherIconVariant.STANDARD) {
                        safePainterResource(
                            id = R.drawable.logo_512,
                            fallback = Icons.AutoMirrored.Filled.DirectionsRun
                        )
                    } else {
                        safePainterResource(
                            id = activeVariant.foregroundRes,
                            fallback = Icons.AutoMirrored.Filled.DirectionsRun
                        )
                    },
                    contentDescription = null,
                    modifier = if (activeVariant == LauncherIconVariant.STANDARD) {
                        Modifier.size(46.dp)
                    } else {
                        Modifier
                            .size(46.dp)
                            .graphicsLayer {
                                scaleX = 1.81f
                                scaleY = 1.81f
                            }
                    },
                    contentScale = ContentScale.Fit
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = stringResource(id = R.string.TrainingTracker),
                color = LightPrimary,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/**
 * Section view rendering a category header and its child navigation rows.
 * Supports collapsible accordion sections for secondary categories (REQ-UI-397.3).
 */
@Composable
fun DrawerGroupView(
    group: DrawerGroup,
    selectedItemId: Int,
    onItemSelected: (Int) -> Unit
) {
    var isExpanded by remember(group.titleRes) {
        mutableStateOf(isDrawerGroupInitiallyExpanded(group, selectedItemId))
    }

    LaunchedEffect(selectedItemId) {
        if (group.collapsible && group.items.any { isDrawerItemSelected(it.id, selectedItemId) }) {
            isExpanded = true
        }
    }

    val headerColor = MaterialTheme.colorScheme.primary

    Column {
        if (group.collapsible) {
            DrawerCollapsibleGroupHeader(
                title = stringResource(id = group.titleRes),
                isExpanded = isExpanded,
                headerColor = headerColor,
                onToggle = { isExpanded = !isExpanded }
            )
        } else {
            Text(
                text = stringResource(id = group.titleRes),
                color = headerColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp)
            )
        }
        if (isExpanded) {
            group.items.forEach { item ->
                DrawerItemView(
                    item = item,
                    isSelected = isDrawerItemSelected(item.id, selectedItemId),
                    onClick = { onItemSelected(item.id) }
                )
            }
        }
    }
}

@Composable
private fun DrawerCollapsibleGroupHeader(
    title: String,
    isExpanded: Boolean,
    headerColor: Color,
    onToggle: () -> Unit
) {
    val stateDesc = stringResource(
        id = if (isExpanded) {
            R.string.accessibility_state_expanded
        } else {
            R.string.accessibility_state_collapsed
        }
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                stateDescription = stateDesc
            }
            .clickable(onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = headerColor,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
        Icon(
            imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            contentDescription = null,
            tint = headerColor,
            modifier = Modifier.size(20.dp)
        )
    }
}

/**
 * Single navigation item row configured for compact density (ATT-243: 40dp height).
 */
@Composable
fun DrawerItemView(
    item: DrawerItemConfig,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val selectedColor = MaterialTheme.colorScheme.primary
    val unselectedColor = MaterialTheme.colorScheme.onSurface
    val contentColor = if (isSelected) selectedColor else unselectedColor
    val backgroundColor = if (isSelected) selectedColor.copy(alpha = 0.12f) else Color.Transparent

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp) // ATT-243: Denser items
            .clickable(onClick = onClick)
            .background(backgroundColor)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val context = LocalContext.current
        val configuration = LocalConfiguration.current
        val drawable = remember(item.iconRes, context, configuration) {
            try {
                if (item.iconRes != 0) {
                    ContextCompat.getDrawable(context, item.iconRes)
                } else {
                    null
                }
            } catch (e: Resources.NotFoundException) {
                Log.w("AppNavigationDrawer", "Resource not found for drawer icon 0x${Integer.toHexString(item.iconRes)}", e)
                null
            } catch (e: Throwable) {
                Log.w("AppNavigationDrawer", "Failed to load drawer icon 0x${Integer.toHexString(item.iconRes)}", e)
                null
            }
        }
        if (drawable != null) {
            Image(
                painter = rememberDrawablePainter(drawable),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                colorFilter = if (item.tintIcon) ColorFilter.tint(contentColor) else null
            )
        } else {
            Spacer(modifier = Modifier.size(24.dp))
        }
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = stringResource(id = item.titleRes),
            fontSize = 14.sp,
            color = contentColor,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Interoperability helper method to bind the Compose navigation drawer to a [ComposeView].
 *
 * Configures the [ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed] strategy
 * and attaches the root theme and composable tree.
 *
 * @param composeView The host ComposeView from the activity layout.
 * @param controller State controller containing selected item and tracking status state.
 * @param onItemSelected Callback invoked with the selected item's resource ID.
 */
fun setupComposeNavigationDrawer(
    composeView: ComposeView,
    controller: NavigationDrawerController,
    onItemSelected: (Int) -> Unit
) {
    composeView.apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            ATrainingTrackerTheme {
                AppNavigationDrawer(
                    selectedItemId = controller.selectedItemId,
                    startTrackingTitleRes = controller.startTrackingTitleRes,
                    onItemSelected = onItemSelected
                )
            }
        }
    }
}
