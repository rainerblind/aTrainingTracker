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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Map
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
 * Deterministic semantics test tags for the in-map base-map source & render theme switcher
 * (`REQ-MAP-073.3`, `TST-MAP-076.3`).
 */
object OfflineMapLayerSwitcherTestTags {
    const val BASE_SOURCE_ROW = "offline_switcher_base_source_row"
    fun baseSourceOption(source: MapBaseSource): String = "offline_switcher_source_${source.name}"
    const val THEME_ROW = "offline_switcher_theme_row"
    fun themeOption(theme: OfflineMapRenderTheme): String = "offline_switcher_theme_${theme.name}"
    const val NO_MAPS_PROMPT = "offline_switcher_no_maps_prompt"
    const val NO_MAPS_CTA = "offline_switcher_no_maps_cta"
    const val MANAGE_OFFLINE_MAPS = "offline_switcher_manage_offline_maps"
    const val COCKPIT_LAYERS_BUTTON = "cockpit_map_layers_button"
    const val COCKPIT_LAYERS_MENU = "cockpit_map_layers_menu"
}

/**
 * Reusable orthogonal Base-Map Source (`Google Maps` vs. `Offline OSM`), Mapsforge Render Theme,
 * and zero-maps 1-tap onboarding prompt section (`REQ-MAP-073.3`).
 *
 * Strictly orthogonal to `WorkoutBaseMapType`: toggling between `GOOGLE` and `OFFLINE_OSM` never
 * mutates the persisted Google map style (`NORMAL` / `TERRAIN` / `SATELLITE` / `HYBRID`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineMapBaseSourceSection(
    baseSource: MapBaseSource,
    onSelectBaseSource: (MapBaseSource) -> Unit,
    renderTheme: OfflineMapRenderTheme,
    onSelectRenderTheme: (OfflineMapRenderTheme) -> Unit,
    customThemeFileName: String?,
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
            OfflineMapThemeSelector(
                selectedTheme = renderTheme,
                customThemeFileName = customThemeFileName,
                onSelectTheme = onSelectRenderTheme,
                compact = compact
            )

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
 * Compact segmented selector for Mapsforge render theme (`Auto`, `Cycling`, `AMOLED`, plus `Custom`
 * when a SAF XML theme is imported) (`REQ-MAP-073.1`, `REQ-MAP-073.2`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineMapThemeSelector(
    selectedTheme: OfflineMapRenderTheme,
    customThemeFileName: String?,
    onSelectTheme: (OfflineMapRenderTheme) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val hasCustomTheme = !customThemeFileName.isNullOrBlank()
    val themes = remember(hasCustomTheme) {
        if (hasCustomTheme) {
            listOf(
                OfflineMapRenderTheme.AUTO,
                OfflineMapRenderTheme.OUTDOOR_CYCLING_TOPO,
                OfflineMapRenderTheme.AMOLED_OUTDOOR_DARK,
                OfflineMapRenderTheme.CUSTOM
            )
        } else {
            listOf(
                OfflineMapRenderTheme.AUTO,
                OfflineMapRenderTheme.OUTDOOR_CYCLING_TOPO,
                OfflineMapRenderTheme.AMOLED_OUTDOOR_DARK
            )
        }
    }
    val effectiveSelection = if (selectedTheme == OfflineMapRenderTheme.CUSTOM && !hasCustomTheme) {
        OfflineMapRenderTheme.AUTO
    } else {
        selectedTheme
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = stringResource(R.string.offline_map_theme_header),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(OfflineMapLayerSwitcherTestTags.THEME_ROW)
        ) {
            themes.forEachIndexed { index, theme ->
                val label = when (theme) {
                    OfflineMapRenderTheme.AUTO -> stringResource(R.string.offline_map_theme_auto)
                    OfflineMapRenderTheme.OUTDOOR_CYCLING_TOPO -> stringResource(R.string.offline_map_theme_cycling)
                    OfflineMapRenderTheme.AMOLED_OUTDOOR_DARK -> stringResource(R.string.offline_map_theme_dark)
                    OfflineMapRenderTheme.CUSTOM -> stringResource(R.string.offline_map_theme_custom)
                }
                SegmentedButton(
                    selected = effectiveSelection == theme,
                    onClick = { onSelectTheme(theme) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = themes.size),
                    icon = {},
                    contentPadding = PaddingValues(horizontal = if (compact) 4.dp else 6.dp, vertical = 0.dp),
                    modifier = Modifier.testTag(OfflineMapLayerSwitcherTestTags.themeOption(theme))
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
        if (hasCustomTheme && effectiveSelection == OfflineMapRenderTheme.CUSTOM) {
            Text(
                text = stringResource(
                    R.string.offline_map_theme_custom_active_format,
                    OfflineMapThemeManager.formatCustomThemeDisplayName(customThemeFileName)
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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
    val themeFlow = remember(context) { OfflineMapPreferences.observeRenderTheme(context) }
    val renderTheme by themeFlow.collectAsStateWithLifecycle()
    val customThemeFlow = remember(context) { OfflineMapPreferences.observeCustomThemeFileName(context) }
    val customThemeFileName by customThemeFlow.collectAsStateWithLifecycle()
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
        renderTheme = renderTheme,
        onSelectRenderTheme = { theme ->
            OfflineMapPreferences.setRenderTheme(context, theme)
        },
        customThemeFileName = customThemeFileName,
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
 * `SensorGridScreen.kt`), enabling 2-tap Google Maps <-> Offline OSM + theme switching on the
 * handlebar (`REQ-MAP-073.3`).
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
                renderTheme = OfflineMapRenderTheme.AUTO,
                onSelectRenderTheme = {},
                customThemeFileName = null,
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
                renderTheme = OfflineMapRenderTheme.AUTO,
                onSelectRenderTheme = {},
                customThemeFileName = null,
                installedMapCount = 0,
                onOpenOfflineMaps = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(name = "Base Switcher - Offline OSM Custom Theme Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun OfflineMapBaseSourceSectionCustomThemePreview() {
    ATrainingTrackerTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            OfflineMapBaseSourceSection(
                baseSource = MapBaseSource.OFFLINE_OSM,
                onSelectBaseSource = {},
                renderTheme = OfflineMapRenderTheme.CUSTOM,
                onSelectRenderTheme = {},
                customThemeFileName = "elevate_v5.xml",
                installedMapCount = 2,
                onOpenOfflineMaps = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}
