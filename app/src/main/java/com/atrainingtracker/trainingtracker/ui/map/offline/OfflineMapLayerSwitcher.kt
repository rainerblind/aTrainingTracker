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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.elevation.OfflineDemStorage
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha

/**
 * Navigation hook provided at app root (`ATrainingTrackerApp`) so every map `Layers` menu and
 * sheet can offer 1-tap navigation to `OfflineMapsScreen` (`REQ-MAP-073.3`).
 */
val LocalOpenOfflineMaps = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * Deterministic semantics test tags for the in-map base-map source switcher and Offline Maps
 * built-in render theme preset settings (`REQ-MAP-073.3`, `TST-MAP-076.3`).
 */
object OfflineMapLayerSwitcherTestTags {
    const val BASE_SOURCE_ROW = "offline_switcher_base_source_row"
    fun baseSourceOption(source: MapBaseSource): String = "offline_switcher_source_${source.name}"
    const val THEME_ROW = "offline_switcher_theme_row"
    const val THEME_DROPDOWN = "offline_switcher_theme_dropdown"
    const val THEME_DROPDOWN_FIELD = "offline_switcher_theme_dropdown_field"
    fun themeOption(theme: OfflineMapRenderTheme): String = "offline_switcher_theme_${theme.name}"
    fun themeDivider(index: Int): String = "offline_switcher_theme_divider_$index"
    const val THEME_AUTO_SUMMARY = "offline_switcher_theme_auto_summary"
    const val SESSION_THEME_ROW = "offline_switcher_session_theme_row"
    const val SESSION_THEME_HINT = "offline_switcher_session_theme_hint"
    fun sessionThemeOption(theme: OfflineMapRenderTheme): String =
        "offline_switcher_session_theme_${theme.name}"
    fun sessionThemeDivider(index: Int): String = "offline_switcher_session_theme_divider_$index"
    const val NO_MAPS_PROMPT = "offline_switcher_no_maps_prompt"
    const val NO_MAPS_CTA = "offline_switcher_no_maps_cta"
    const val HILLSHADING_ROW = "offline_switcher_hillshading_row"
    const val HILLSHADING_SWITCH = "offline_switcher_hillshading_switch"
    const val MANAGE_OFFLINE_MAPS = "offline_switcher_manage_offline_maps"
    const val COCKPIT_LAYERS_BUTTON = "cockpit_map_layers_button"
    const val COCKPIT_LAYERS_MENU = "cockpit_map_layers_menu"
}

private const val COMPACT_HILLSHADING_SWITCH_SCALE = 0.8f
private const val THEME_MENU_DIVIDER_ALPHA = 0.4f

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
    compact: Boolean = false,
    hillshadingEnabled: Boolean = OfflineMapPreferences.DEFAULT_HILLSHADING_ENABLED,
    hasDemTiles: Boolean = false,
    onToggleHillshading: ((Boolean) -> Unit)? = null,
    selectedRenderTheme: OfflineMapRenderTheme? = null,
    onSelectRenderTheme: ((OfflineMapRenderTheme) -> Unit)? = null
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

        OfflineMapBaseSourceSegmentedRow(
            baseSource = baseSource,
            onSelectBaseSource = onSelectBaseSource
        )

        if (baseSource == MapBaseSource.OFFLINE_OSM) {
            OfflineMapActiveControls(
                installedMapCount = installedMapCount,
                compact = compact,
                showManageShortcut = showManageShortcut,
                hillshadingEnabled = hillshadingEnabled,
                hasDemTiles = hasDemTiles,
                onToggleHillshading = onToggleHillshading,
                onOpenOfflineMaps = onOpenOfflineMaps,
                selectedRenderTheme = selectedRenderTheme,
                onSelectRenderTheme = onSelectRenderTheme
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OfflineMapBaseSourceSegmentedRow(
    baseSource: MapBaseSource,
    onSelectBaseSource: (MapBaseSource) -> Unit
) {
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
}

@Composable
private fun OfflineMapActiveControls(
    installedMapCount: Int,
    compact: Boolean,
    showManageShortcut: Boolean,
    hillshadingEnabled: Boolean,
    hasDemTiles: Boolean,
    onToggleHillshading: ((Boolean) -> Unit)?,
    onOpenOfflineMaps: (() -> Unit)?,
    selectedRenderTheme: OfflineMapRenderTheme? = null,
    onSelectRenderTheme: ((OfflineMapRenderTheme) -> Unit)? = null
) {
    if (installedMapCount <= 0) {
        OfflineMapZeroMapsPrompt(onOpenOfflineMaps = onOpenOfflineMaps, compact = compact)
    } else {
        if (selectedRenderTheme != null && onSelectRenderTheme != null) {
            OfflineMapSessionStylePicker(
                selectedRenderTheme = selectedRenderTheme,
                onSelectRenderTheme = onSelectRenderTheme
            )
        }
        if (onToggleHillshading != null) {
            OfflineMapHillshadingRow(
                hillshadingEnabled = hillshadingEnabled,
                hasDemTiles = hasDemTiles,
                onToggleHillshading = onToggleHillshading
            )
        }
        if (showManageShortcut && onOpenOfflineMaps != null) {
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

/**
 * Compact collapsible inline 6-preset render style picker for per-map-session overrides
 * (`REQ-MAP-082.6`). Expands inline inside the host `DropdownMenu` (zero nested `Popup`s) and
 * never writes to persisted `SportType.db` or `OfflineMapPreferences`.
 */
@Composable
private fun OfflineMapSessionStylePicker(
    selectedRenderTheme: OfflineMapRenderTheme,
    onSelectRenderTheme: (OfflineMapRenderTheme) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = THEME_MENU_DIVIDER_ALPHA)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        OfflineMapSessionStyleHeader(
            selectedRenderTheme = selectedRenderTheme,
            expanded = expanded,
            dividerColor = dividerColor,
            onToggleExpanded = { expanded = !expanded }
        )
        AnimatedVisibility(visible = expanded) {
            OfflineMapSessionStyleOptionsList(
                selectedRenderTheme = selectedRenderTheme,
                dividerColor = dividerColor,
                onSelectOption = { option ->
                    expanded = false
                    onSelectRenderTheme(option)
                }
            )
        }
    }
}

@Composable
private fun OfflineMapSessionStyleHeader(
    selectedRenderTheme: OfflineMapRenderTheme,
    expanded: Boolean,
    dividerColor: androidx.compose.ui.graphics.Color,
    onToggleExpanded: () -> Unit
) {
    Surface(
        onClick = onToggleExpanded,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, dividerColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(OfflineMapLayerSwitcherTestTags.SESSION_THEME_ROW)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Palette,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = offlineMapRenderThemeLabel(selectedRenderTheme),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.offline_map_session_style_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag(OfflineMapLayerSwitcherTestTags.SESSION_THEME_HINT)
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun OfflineMapSessionStyleOptionsList(
    selectedRenderTheme: OfflineMapRenderTheme,
    dividerColor: androidx.compose.ui.graphics.Color,
    onSelectOption: (OfflineMapRenderTheme) -> Unit
) {
    val options = OfflineMapRenderTheme.BUILT_IN_PRESETS
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, dividerColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, option ->
                OfflineMapSessionStyleOptionRow(
                    option = option,
                    isSelected = option == selectedRenderTheme,
                    onClick = { onSelectOption(option) }
                )
                if (index < options.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.testTag(
                            OfflineMapLayerSwitcherTestTags.sessionThemeDivider(index)
                        ),
                        color = dividerColor
                    )
                }
            }
        }
    }
}

@Composable
private fun OfflineMapSessionStyleOptionRow(
    option: OfflineMapRenderTheme,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelected) {
                    Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = TTAlpha.Subtle))
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick)
            .semantics { selected = isSelected }
            .testTag(OfflineMapLayerSwitcherTestTags.sessionThemeOption(option))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = offlineMapRenderThemeLabel(option),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (isSelected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (isSelected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun OfflineMapHillshadingRow(
    hillshadingEnabled: Boolean,
    hasDemTiles: Boolean,
    onToggleHillshading: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(OfflineMapLayerSwitcherTestTags.HILLSHADING_ROW),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Terrain,
            contentDescription = null,
            tint = if (hillshadingEnabled && hasDemTiles) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.size(18.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.offline_map_hillshading_title),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            if (!hasDemTiles) {
                Text(
                    text = stringResource(R.string.offline_map_hillshading_no_dem_short),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Switch(
            checked = hillshadingEnabled,
            onCheckedChange = onToggleHillshading,
            modifier = Modifier
                .scale(COMPACT_HILLSHADING_SWITCH_SCALE)
                .testTag(OfflineMapLayerSwitcherTestTags.HILLSHADING_SWITCH)
        )
    }
}

/**
 * Offline Maps settings render theme preset selector (`REQ-MAP-073.2`, `REQ-MAP-073.3`, `ATT-9865`,
 * `ATT-10048`).
 *
 * Uses a Material 3 `ExposedDropdownMenuBox` (`docs/design_guidelines.md §1.3`, `> 4` options)
 * exposing all 6 built-in offline presets (each following Light <-> AMOLED Dark automatically per
 * `ATT-9772`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineMapThemeSettingsSection(
    selectedTheme: OfflineMapRenderTheme,
    onSelectTheme: (OfflineMapRenderTheme) -> Unit,
    modifier: Modifier = Modifier,
    headerText: String = stringResource(R.string.offline_map_theme_header)
) {
    val options = OfflineMapRenderTheme.BUILT_IN_PRESETS
    var expanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = headerText,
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
                value = offlineMapRenderThemeLabel(selectedTheme),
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
                options.forEachIndexed { index, option ->
                    OfflineMapThemeOptionItem(
                        option = option,
                        isSelected = selectedTheme == option,
                        showDivider = index < options.lastIndex,
                        dividerIndex = index,
                        onClick = {
                            expanded = false
                            onSelectTheme(option)
                        }
                    )
                }
            }
        }

        Text(
            text = stringResource(R.string.offline_map_theme_auto_summary),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag(OfflineMapLayerSwitcherTestTags.THEME_AUTO_SUMMARY)
        )
    }
}

@Composable
private fun OfflineMapThemeOptionItem(
    option: OfflineMapRenderTheme,
    isSelected: Boolean,
    showDivider: Boolean,
    dividerIndex: Int,
    onClick: () -> Unit
) {
    val itemModifier = Modifier
        .then(
            if (isSelected) {
                Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = TTAlpha.Subtle))
            } else {
                Modifier
            }
        )
        .semantics { selected = isSelected }
        .testTag(OfflineMapLayerSwitcherTestTags.themeOption(option))

    DropdownMenuItem(
        text = { OfflineMapThemeOptionText(option = option, isSelected = isSelected) },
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
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        onClick = onClick,
        modifier = itemModifier
    )
    if (showDivider) {
        HorizontalDivider(
            modifier = Modifier.testTag(OfflineMapLayerSwitcherTestTags.themeDivider(dividerIndex)),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = THEME_MENU_DIVIDER_ALPHA)
        )
    }
}

@Composable
private fun OfflineMapThemeOptionText(
    option: OfflineMapRenderTheme,
    isSelected: Boolean
) {
    Column {
        Text(
            text = offlineMapRenderThemeLabel(option),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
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
            text = offlineMapRenderThemeSubtitle(option),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun offlineMapRenderThemeLabel(
    theme: OfflineMapRenderTheme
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
}

@Composable
fun offlineMapRenderThemeSubtitle(
    theme: OfflineMapRenderTheme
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
    showManageShortcut: Boolean = true,
    selectedRenderTheme: OfflineMapRenderTheme? = null,
    onSelectRenderTheme: ((OfflineMapRenderTheme) -> Unit)? = null
) {
    val context = LocalContext.current
    val baseSourceFlow = remember(context) { OfflineMapPreferences.observeBaseSource(context) }
    val baseSource by baseSourceFlow.collectAsStateWithLifecycle()
    val hillshadingFlow = remember(context) { OfflineMapPreferences.observeHillshadingEnabled(context) }
    val hillshadingEnabled by hillshadingFlow.collectAsStateWithLifecycle()
    val demRevision by OfflineDemStorage.revisionFlow.collectAsStateWithLifecycle()
    val installedMapCount = remember(context, baseSource) {
        OfflineMapStorage.listInstalledMapFiles(context).size
    }
    val hasDemTiles = remember(context, demRevision) {
        OfflineDemStorage.listInstalledTiles(context).isNotEmpty()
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
        hillshadingEnabled = hillshadingEnabled,
        hasDemTiles = hasDemTiles,
        onToggleHillshading = { enabled ->
            OfflineMapPreferences.setHillshadingEnabled(context, enabled)
            if (enabled && !hasDemTiles && installedMapCount > 0) {
                OfflineDemDownloadWorker.enqueueForInstalledMapsAsync(
                    context = context,
                    wifiOnly = OfflineMapPreferences.isWifiOnlyDownloads(context)
                )
            }
        },
        selectedRenderTheme = selectedRenderTheme,
        onSelectRenderTheme = onSelectRenderTheme,
        modifier = modifier
            .widthIn(min = 248.dp, max = 300.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    )
}

/**
 * Compact floating circular `Layers` button for the live Cockpit Map (`TrackingMapContainer` in
 * `SensorGridScreen.kt`), enabling 2-tap Google Maps <-> Offline OSM switching on the handlebar
 * (`REQ-MAP-073.3`, `REQ-MAP-082.6`).
 */
@Composable
fun CockpitMapLayersButton(
    modifier: Modifier = Modifier,
    onOpenOfflineMapsOverride: (() -> Unit)? = null,
    selectedRenderTheme: OfflineMapRenderTheme? = null,
    onSelectRenderTheme: ((OfflineMapRenderTheme) -> Unit)? = null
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
                showManageShortcut = true,
                selectedRenderTheme = selectedRenderTheme,
                onSelectRenderTheme = onSelectRenderTheme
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
@Preview(
    name = "Base Switcher - Offline OSM (0 Maps) Dark",
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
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
                onSelectTheme = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}
