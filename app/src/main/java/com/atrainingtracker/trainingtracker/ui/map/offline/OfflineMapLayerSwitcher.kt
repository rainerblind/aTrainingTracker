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

package com.atrainingtracker.trainingtracker.ui.map.offline

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Map
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha

/**
 * Navigation hook provided at app root (`ATrainingTrackerApp`) so every map `Layers` menu and
 * sheet can offer 1-tap navigation to `OfflineMapsScreen` (`REQ-MAP-073.3`).
 */
val LocalOpenOfflineMaps = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * Deterministic semantics test tags for the in-map base-map source switcher and Offline Maps
 * custom XML render theme settings (`REQ-MAP-073.3`, `TST-MAP-076.3`).
 */
object OfflineMapLayerSwitcherTestTags {
    const val BASE_SOURCE_ROW = "offline_switcher_base_source_row"
    fun baseSourceOption(source: MapBaseSource): String = "offline_switcher_source_${source.name}"
    const val THEME_ROW = "offline_switcher_theme_row"
    const val THEME_DROPDOWN = "offline_switcher_theme_dropdown"
    const val THEME_DROPDOWN_FIELD = "offline_switcher_theme_dropdown_field"
    fun themeOption(theme: OfflineMapRenderTheme): String = "offline_switcher_theme_${theme.name}"
    const val THEME_AUTO_SUMMARY = "offline_switcher_theme_auto_summary"
    const val THEME_CUSTOM_ACTIVE = "offline_switcher_theme_custom_active"
    const val NO_MAPS_PROMPT = "offline_switcher_no_maps_prompt"
    const val NO_MAPS_CTA = "offline_switcher_no_maps_cta"
    const val MANAGE_OFFLINE_MAPS = "offline_switcher_manage_offline_maps"
    const val COCKPIT_LAYERS_BUTTON = "cockpit_map_layers_button"
    const val COCKPIT_LAYERS_MENU = "cockpit_map_layers_menu"
}

/**
 * Reusable orthogonal Base-Map Source (`Google Maps` vs. `Offline OSM`) and zero-maps 1-tap
 * onboarding prompt section (`REQ-MAP-073.3`).
 *
 * Built-in Offline OSM themes follow Light vs. Dark/AMOLED mode automatically (including
 * tracking-tab `CockpitThemeMode.ALWAYS_DARK` override) without a manual AMOLED/Cycling picker.
 * Strictly orthogonal to `WorkoutBaseMapType`: toggling between `GOOGLE` and `OFFLINE_OSM` never
 * mutates the persisted Google map style (`NORMAL` / `TERRAIN` / `SATELLITE` / `HYBRID`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineMapBaseSourceSection(
    baseSource: MapBaseSource,
    onSelectBaseSource: (MapBaseSource) -> Unit,
    installedMapCount: Int,
    onOpenOfflineMaps: (() -> Unit)?,
    modifier: Modifier = Modifier,
    showManageShortcut: Boolean = true,
    compact: Boolean = false
) {
    val sectionSpacing = if (compact) 6.dp else 8.dp
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(sectionSpacing)
    ) {
        Text(
            text = stringResource(R.string.offline_maps_base_source_label),
            style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        val sources = listOf(MapBaseSource.GOOGLE, MapBaseSource.OFFLINE_OSM)
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(OfflineMapLayerSwitcherTestTags.BASE_SOURCE_ROW)
        ) {
            sources.forEachIndexed { index, source ->
                val label = when (source) {
                    MapBaseSource.GOOGLE -> stringResource(R.string.offline_map_source_google)
                    MapBaseSource.OFFLINE_OSM -> stringResource(R.string.offline_map_source_osm)
                }
                SegmentedButton(
                    selected = baseSource == source,
                    onClick = { onSelectBaseSource(source) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = sources.size),
                    icon = {},
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier.testTag(OfflineMapLayerSwitcherTestTags.baseSourceOption(source))
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (baseSource == MapBaseSource.OFFLINE_OSM) {
            if (installedMapCount <= 0) {
                OfflineMapZeroMapsPrompt(
                    onOpenOfflineMaps = onOpenOfflineMaps,
                    compact = compact
                )
            } else if (showManageShortcut && onOpenOfflineMaps != null) {
                OutlinedButton(
                    onClick = onOpenOfflineMaps,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(OfflineMapLayerSwitcherTestTags.MANAGE_OFFLINE_MAPS)
                ) {
                    Icon(
                        imageVector = Icons.Default.Map,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.offline_maps_menu_shortcut),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Offline Maps settings render theme preset selector (`REQ-MAP-073.2`, `REQ-MAP-073.3`, `ATT-9865`).
 *
 * Uses a Material 3 `ExposedDropdownMenuBox` (`docs/design_guidelines.md §1.3`, `> 4` options)
 * exposing all 6 built-in offline presets (each following Light <-> AMOLED Dark automatically per
 * `ATT-9772`) plus the 7th [OfflineMapRenderTheme.CUSTOM] option whenever a `.zip` / `.xml` theme
 * package is imported.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineMapThemeSettingsSection(
    selectedTheme: OfflineMapRenderTheme,
    customThemeFileName: String?,
    onSelectTheme: (OfflineMapRenderTheme) -> Unit,
    modifier: Modifier = Modifier
) {
    val hasCustomTheme = !customThemeFileName.isNullOrBlank()
    val effectiveSelection = if (selectedTheme == OfflineMapRenderTheme.CUSTOM && !hasCustomTheme) {
        OfflineMapRenderTheme.DEFAULT
    } else {
        selectedTheme
    }
    val options = remember(hasCustomTheme) {
        if (hasCustomTheme) {
            OfflineMapRenderTheme.BUILT_IN_PRESETS + OfflineMapRenderTheme.CUSTOM
        } else {
            OfflineMapRenderTheme.BUILT_IN_PRESETS
        }
    }
    var expanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = stringResource(R.string.offline_map_theme_header),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = !expanded },
            modifier = Modifier
                .fillMaxWidth()
                .testTag(OfflineMapLayerSwitcherTestTags.THEME_DROPDOWN)
        ) {
            OutlinedTextField(
                value = offlineMapRenderThemeLabel(effectiveSelection, customThemeFileName),
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                textStyle = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .fillMaxWidth()
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                    .testTag(OfflineMapLayerSwitcherTestTags.THEME_DROPDOWN_FIELD)
            )
            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                options.forEach { option ->
                    val isSelected = effectiveSelection == option
                    DropdownMenuItem(
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = offlineMapRenderThemeLabel(option, customThemeFileName),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = offlineMapRenderThemeSubtitle(option, customThemeFileName),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        },
                        trailingIcon = if (isSelected) {
                            {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        } else {
                            null
                        },
                        onClick = {
                            expanded = false
                            onSelectTheme(option)
                        },
                        modifier = Modifier.testTag(OfflineMapLayerSwitcherTestTags.themeOption(option))
                    )
                }
            }
        }

        if (hasCustomTheme && effectiveSelection == OfflineMapRenderTheme.CUSTOM) {
            Text(
                text = stringResource(
                    R.string.offline_map_theme_custom_active_format,
                    OfflineMapThemeManager.formatCustomThemeDisplayName(customThemeFileName)
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag(OfflineMapLayerSwitcherTestTags.THEME_CUSTOM_ACTIVE)
            )
        } else {
            Text(
                text = stringResource(R.string.offline_map_theme_auto_summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag(OfflineMapLayerSwitcherTestTags.THEME_AUTO_SUMMARY)
            )
        }
    }
}

@Composable
internal fun offlineMapRenderThemeLabel(
    theme: OfflineMapRenderTheme,
    customThemeFileName: String?
): String = when (theme) {
    OfflineMapRenderTheme.CYCLING_GRAVEL ->
        stringResource(R.string.offline_map_theme_cycling_gravel)
    OfflineMapRenderTheme.HIKING_TRAIL ->
        stringResource(R.string.offline_map_theme_hiking_trail)
    OfflineMapRenderTheme.MINIMAL_COURSE ->
        stringResource(R.string.offline_map_theme_minimal_course)
    OfflineMapRenderTheme.STANDARD_STREET ->
        stringResource(R.string.offline_map_theme_standard_street)
    OfflineMapRenderTheme.MAPSFORGE_BIKER ->
        stringResource(R.string.offline_map_theme_mapsforge_biker)
    OfflineMapRenderTheme.ROAD_TOURING ->
        stringResource(R.string.offline_map_theme_road_touring)
    OfflineMapRenderTheme.CUSTOM -> {
        val displayName = OfflineMapThemeManager.formatCustomThemeDisplayName(customThemeFileName)
        if (displayName.isNotBlank()) {
            stringResource(R.string.offline_map_theme_custom_active_format, displayName)
        } else {
            stringResource(R.string.offline_map_theme_custom)
        }
    }
}

@Composable
private fun offlineMapRenderThemeSubtitle(
    theme: OfflineMapRenderTheme,
    customThemeFileName: String?
): String = when (theme) {
    OfflineMapRenderTheme.CYCLING_GRAVEL ->
        stringResource(R.string.offline_map_theme_cycling_gravel_subtitle)
    OfflineMapRenderTheme.HIKING_TRAIL ->
        stringResource(R.string.offline_map_theme_hiking_trail_subtitle)
    OfflineMapRenderTheme.MINIMAL_COURSE ->
        stringResource(R.string.offline_map_theme_minimal_course_subtitle)
    OfflineMapRenderTheme.STANDARD_STREET ->
        stringResource(R.string.offline_map_theme_standard_street_subtitle)
    OfflineMapRenderTheme.MAPSFORGE_BIKER ->
        stringResource(R.string.offline_map_theme_mapsforge_biker_subtitle)
    OfflineMapRenderTheme.ROAD_TOURING ->
        stringResource(R.string.offline_map_theme_road_touring_subtitle)
    OfflineMapRenderTheme.CUSTOM -> {
        val displayName = OfflineMapThemeManager.formatCustomThemeDisplayName(customThemeFileName)
        if (displayName.isNotBlank()) {
            displayName
        } else {
            stringResource(R.string.offline_map_theme_custom)
        }
    }
}

@Composable
private fun OfflineMapZeroMapsPrompt(
    onOpenOfflineMaps: (() -> Unit)?,
    compact: Boolean
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(OfflineMapLayerSwitcherTestTags.NO_MAPS_PROMPT)
    ) {
        Column(
            modifier = Modifier.padding(if (compact) 10.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.offline_map_no_maps_prompt),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
            if (onOpenOfflineMaps != null) {
                Button(
                    onClick = onOpenOfflineMaps,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(OfflineMapLayerSwitcherTestTags.NO_MAPS_CTA)
                ) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.offline_map_no_maps_cta),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Stateful convenience block for map `DropdownMenu`s (`MapScreenWithTrack`, `TrackOnMapScreen`,
 * `RouteOnMapScreen`, `CockpitMapLayersButton`) that binds directly to [OfflineMapPreferences]
 * and [LocalOpenOfflineMaps] (`REQ-MAP-073.3`).
 */
@Composable
fun OfflineMapDropdownSourceBlock(
    onDismissMenu: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenOfflineMapsOverride: (() -> Unit)? = null,
    showManageShortcut: Boolean = true
) {
    val context = LocalContext.current
    val baseSourceFlow = remember(context) { OfflineMapPreferences.observeBaseSource(context) }
    val baseSource by baseSourceFlow.collectAsStateWithLifecycle()
    val installedMapCount = remember(context, baseSource) {
        OfflineMapStorage.listInstalledMapFiles(context).size
    }
    val localOpenOfflineMaps = LocalOpenOfflineMaps.current
    val openOfflineMaps = onOpenOfflineMapsOverride ?: localOpenOfflineMaps

    OfflineMapBaseSourceSection(
        baseSource = baseSource,
        onSelectBaseSource = { source ->
            OfflineMapPreferences.setBaseSource(context, source)
        },
        installedMapCount = installedMapCount,
        onOpenOfflineMaps = openOfflineMaps?.let { navigate ->
            {
                onDismissMenu()
                navigate()
            }
        },
        showManageShortcut = showManageShortcut,
        compact = true,
        modifier = modifier
            .widthIn(min = 248.dp, max = 300.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    )
}

/**
 * Compact floating circular `Layers` button for the live Cockpit Map (`TrackingMapContainer` in
 * `SensorGridScreen.kt`), enabling 2-tap Google Maps <-> Offline OSM switching on the handlebar
 * (`REQ-MAP-073.3`).
 */
@Composable
fun CockpitMapLayersButton(
    modifier: Modifier = Modifier,
    onOpenOfflineMapsOverride: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val baseSourceFlow = remember(context) { OfflineMapPreferences.observeBaseSource(context) }
    val baseSource by baseSourceFlow.collectAsStateWithLifecycle()
    var showMenu by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Surface(
            onClick = { showMenu = true },
            modifier = Modifier
                .size(40.dp)
                .testTag(OfflineMapLayerSwitcherTestTags.COCKPIT_LAYERS_BUTTON),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surface.copy(alpha = TTAlpha.Overlay),
            shadowElevation = 6.dp,
            tonalElevation = 2.dp
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.Layers,
                    contentDescription = stringResource(R.string.map_layers),
                    modifier = Modifier.size(20.dp),
                    tint = if (baseSource == MapBaseSource.OFFLINE_OSM) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
            }
        }

        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false },
            modifier = Modifier.testTag(OfflineMapLayerSwitcherTestTags.COCKPIT_LAYERS_MENU)
        ) {
            OfflineMapDropdownSourceBlock(
                onDismissMenu = { showMenu = false },
                onOpenOfflineMapsOverride = onOpenOfflineMapsOverride,
                showManageShortcut = true
            )
        }
    }
}

@Preview(name = "Base Switcher - Google Light", showBackground = true)
@Preview(name = "Base Switcher - Google Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun OfflineMapBaseSourceSectionGooglePreview() {
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            OfflineMapBaseSourceSection(
                baseSource = MapBaseSource.GOOGLE,
                onSelectBaseSource = {},
                installedMapCount = 1,
                onOpenOfflineMaps = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(name = "Base Switcher - Offline OSM (0 Maps) Light", showBackground = true)
@Preview(name = "Base Switcher - Offline OSM (0 Maps) Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun OfflineMapBaseSourceSectionZeroMapsPreview() {
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            OfflineMapBaseSourceSection(
                baseSource = MapBaseSource.OFFLINE_OSM,
                onSelectBaseSource = {},
                installedMapCount = 0,
                onOpenOfflineMaps = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(name = "Theme Settings - Built-in Preset Light", showBackground = true)
@Preview(
    name = "Theme Settings - Built-in Preset Dark",
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun OfflineMapThemeSettingsAutoPreview() {
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            OfflineMapThemeSettingsSection(
                selectedTheme = OfflineMapRenderTheme.CYCLING_GRAVEL,
                customThemeFileName = null,
                onSelectTheme = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(name = "Theme Settings - Custom Package Light", showBackground = true)
@Preview(
    name = "Theme Settings - Custom Package Dark",
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun OfflineMapThemeSettingsCustomPreview() {
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            OfflineMapThemeSettingsSection(
                selectedTheme = OfflineMapRenderTheme.CUSTOM,
                customThemeFileName = "elevate/Elevate.xml",
                onSelectTheme = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}
