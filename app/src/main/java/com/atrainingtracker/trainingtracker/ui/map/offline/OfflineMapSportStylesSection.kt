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

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha

/**
 * Returns a localized, title-cased display label for [bSportType] (e.g. `"Bike"`, `"Run"`,
 * `"Other"` in English, `"Radeln"`, `"Laufen"`, `"Andere"` in German) (`REQ-MAP-084.1`,
 * `REQ-MAP-084.2`).
 */
@Composable
fun bSportDisplayLabel(bSportType: BSportType): String {
    val raw = stringResource(bSportType.stringResId)
    val configuration = LocalConfiguration.current
    val fallbackLocale = LocalLocale.current.platformLocale
    val currentLocale = configuration.locales.let { if (it.isEmpty) fallbackLocale else it[0] }
    return raw.replaceFirstChar { ch ->
        if (ch.isLowerCase()) ch.titlecase(currentLocale) else ch.toString()
    }
}

/**
 * Active sport-type entry projected into the `OfflineMapsScreen` Sport Map Styles hierarchy
 * (`REQ-MAP-084.2`).
 */
data class SportMapStyleEntry(
    val id: Long,
    val name: String,
    val bSportType: BSportType,
    val isLockedBaseSport: Boolean = false,
    val osmRenderTheme: OfflineMapRenderTheme? = null
)

/**
 * Deterministic semantics test tags for [OfflineMapSportStylesSection] (`REQ-MAP-084.2`,
 * `TST-MAP-084.2`).
 */
object OfflineMapSportStylesTestTags {
    const val SECTION = "sport_map_styles_section"
    const val HIERARCHY_CONTAINER = "sport_map_styles_hierarchy"
    fun bSportRow(bSportType: BSportType): String = "sport_style_bsport_row_${bSportType.name}"
    fun bSportValue(bSportType: BSportType): String = "sport_style_bsport_value_${bSportType.name}"
    fun bSportBadge(bSportType: BSportType): String = "sport_style_bsport_badge_${bSportType.name}"
    fun bSportMenu(bSportType: BSportType): String = "sport_style_bsport_menu_${bSportType.name}"
    fun bSportInheritOption(bSportType: BSportType): String =
        "sport_style_bsport_option_${bSportType.name}_INHERIT"
    fun bSportPresetOption(bSportType: BSportType, theme: OfflineMapRenderTheme): String =
        "sport_style_bsport_option_${bSportType.name}_${theme.name}"

    fun sportRow(sportTypeId: Long): String = "sport_style_sport_row_$sportTypeId"
    fun sportValue(sportTypeId: Long): String = "sport_style_sport_value_$sportTypeId"
    fun sportBadge(sportTypeId: Long): String = "sport_style_sport_badge_$sportTypeId"
    fun sportMenu(sportTypeId: Long): String = "sport_style_sport_menu_$sportTypeId"
    fun sportInheritOption(sportTypeId: Long): String =
        "sport_style_sport_option_${sportTypeId}_INHERIT"
    fun sportPresetOption(sportTypeId: Long, theme: OfflineMapRenderTheme): String =
        "sport_style_sport_option_${sportTypeId}_${theme.name}"
}

/** Canonical `BSportType` group order with `Other` (`UNKNOWN`) always last (`Design Guidelines §1.2`). */
internal val CANONICAL_BSPORT_STYLE_GROUPS: List<BSportType> = listOf(
    BSportType.BIKE,
    BSportType.RUN,
    BSportType.UNKNOWN
)

private const val SPORT_STYLE_DIVIDER_ALPHA = 0.4f
private const val SPORT_STYLE_OVERRIDE_RAIL_ALPHA = 0.65f
private const val SPORT_STYLE_INHERIT_RAIL_ALPHA = 0.35f

private const val PREVIEW_OTHER_ID = 1L
private const val PREVIEW_RUN_ID = 2L
private const val PREVIEW_BIKE_ID = 3L
private const val PREVIEW_WALK_ID = 4L
private const val PREVIEW_MTB_ID = 5L
private const val PREVIEW_GRAVEL_ID = 6L

/**
 * Sport Map Styles configuration section for `OfflineMapsScreen` (`REQ-MAP-084.2`, `REQ-MAP-084.3`).
 */
@Composable
fun OfflineMapSportStylesSection(
    globalTheme: OfflineMapRenderTheme,
    bSportThemes: Map<BSportType, OfflineMapRenderTheme?>,
    sportStyleEntries: List<SportMapStyleEntry>,
    onSelectGlobalTheme: (OfflineMapRenderTheme) -> Unit,
    onSelectBSportTheme: (BSportType, OfflineMapRenderTheme?) -> Unit,
    onSelectSportTheme: (Long, OfflineMapRenderTheme?) -> Unit,
    modifier: Modifier = Modifier
) {
    val entriesByBSport = remember(sportStyleEntries) {
        sportStyleEntries.groupBy { entry ->
            if (entry.bSportType == BSportType.CONFLICT) BSportType.UNKNOWN else entry.bSportType
        }
    }
    val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = SPORT_STYLE_DIVIDER_ALPHA)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag(OfflineMapSportStylesTestTags.SECTION),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SportMapStylesHeaderRow()
        OfflineMapThemeSettingsSection(
            selectedTheme = globalTheme,
            onSelectTheme = onSelectGlobalTheme,
            headerText = stringResource(R.string.offline_map_global_fallback_label)
        )
        SportMapStylesHierarchyContainer(
            globalTheme = globalTheme,
            bSportThemes = bSportThemes,
            entriesByBSport = entriesByBSport,
            dividerColor = dividerColor,
            onSelectBSportTheme = onSelectBSportTheme,
            onSelectSportTheme = onSelectSportTheme
        )
    }
}

@Composable
private fun SportMapStylesHeaderRow() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Palette,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = stringResource(R.string.offline_map_sport_styles_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SportMapStylesHierarchyContainer(
    globalTheme: OfflineMapRenderTheme,
    bSportThemes: Map<BSportType, OfflineMapRenderTheme?>,
    entriesByBSport: Map<BSportType, List<SportMapStyleEntry>>,
    dividerColor: Color,
    onSelectBSportTheme: (BSportType, OfflineMapRenderTheme?) -> Unit,
    onSelectSportTheme: (Long, OfflineMapRenderTheme?) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, dividerColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(OfflineMapSportStylesTestTags.HIERARCHY_CONTAINER)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            CANONICAL_BSPORT_STYLE_GROUPS.forEachIndexed { groupIndex, bSportType ->
                if (groupIndex > 0) {
                    HorizontalDivider(color = dividerColor)
                }
                val bSportOverride = bSportThemes[bSportType]
                BSportStyleGroupHeaderRow(
                    bSportType = bSportType,
                    bSportOverride = bSportOverride,
                    effectiveTheme = bSportOverride ?: globalTheme,
                    globalTheme = globalTheme,
                    dividerColor = dividerColor,
                    onSelectTheme = { selected -> onSelectBSportTheme(bSportType, selected) }
                )
                entriesByBSport[bSportType].orEmpty().forEach { entry ->
                    HorizontalDivider(color = dividerColor)
                    SportTypeStyleChildRow(
                        entry = entry,
                        bSportType = bSportType,
                        bSportThemes = bSportThemes,
                        globalTheme = globalTheme,
                        dividerColor = dividerColor,
                        onSelectTheme = { selected -> onSelectSportTheme(entry.id, selected) }
                    )
                }
            }
        }
    }
}

@Composable
private fun BSportStyleGroupHeaderRow(
    bSportType: BSportType,
    bSportOverride: OfflineMapRenderTheme?,
    effectiveTheme: OfflineMapRenderTheme,
    globalTheme: OfflineMapRenderTheme,
    dividerColor: Color,
    onSelectTheme: (OfflineMapRenderTheme?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val inheritGlobalLabel = stringResource(
        R.string.offline_map_inherit_global_format,
        offlineMapRenderThemeLabel(globalTheme)
    )

    Box(modifier = Modifier.fillMaxWidth()) {
        BSportStyleGroupHeaderContent(
            bSportType = bSportType,
            isOverride = bSportOverride != null,
            effectiveTheme = effectiveTheme,
            onClick = { expanded = true }
        )
        InlineThemeSelectionMenu(
            expanded = expanded,
            onDismiss = { expanded = false },
            menuTag = OfflineMapSportStylesTestTags.bSportMenu(bSportType),
            inheritLabel = inheritGlobalLabel,
            inheritOptionTag = OfflineMapSportStylesTestTags.bSportInheritOption(bSportType),
            presetOptionTag = { preset ->
                OfflineMapSportStylesTestTags.bSportPresetOption(bSportType, preset)
            },
            selectedOverride = bSportOverride,
            dividerColor = dividerColor,
            onSelect = { selected ->
                expanded = false
                onSelectTheme(selected)
            }
        )
    }
}

@Composable
private fun BSportStyleGroupHeaderContent(
    bSportType: BSportType,
    isOverride: Boolean,
    effectiveTheme: OfflineMapRenderTheme,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag(OfflineMapSportStylesTestTags.bSportRow(bSportType)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            painter = painterResource(bSportType.iconResId),
            contentDescription = null,
            modifier = Modifier.size(22.dp),
            tint = Color.Unspecified
        )
        StyleRowSummaryColumn(
            title = bSportDisplayLabel(bSportType),
            titleStyle = MaterialTheme.typography.titleSmall,
            titleWeight = FontWeight.SemiBold,
            isOverride = isOverride,
            effectiveTheme = effectiveTheme,
            valueWeight = if (isOverride) FontWeight.SemiBold else FontWeight.Normal,
            badgeTag = OfflineMapSportStylesTestTags.bSportBadge(bSportType),
            valueTag = OfflineMapSportStylesTestTags.bSportValue(bSportType),
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = Icons.Default.ArrowDropDown,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun SportTypeStyleChildRow(
    entry: SportMapStyleEntry,
    bSportType: BSportType,
    bSportThemes: Map<BSportType, OfflineMapRenderTheme?>,
    globalTheme: OfflineMapRenderTheme,
    dividerColor: Color,
    onSelectTheme: (OfflineMapRenderTheme?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val resolved = remember(entry.osmRenderTheme, bSportType, bSportThemes, globalTheme) {
        OfflineMapThemeResolver.resolveRenderThemeWithSource(
            sportTypeOverride = entry.osmRenderTheme,
            bSportType = bSportType,
            bSportOverrides = bSportThemes,
            globalFallback = globalTheme
        )
    }
    val inheritedTheme = remember(bSportType, bSportThemes, globalTheme) {
        OfflineMapThemeResolver.resolveRenderTheme(
            sportTypeOverride = null,
            bSportType = bSportType,
            bSportOverrides = bSportThemes,
            globalFallback = globalTheme
        )
    }
    val displayName = if (entry.isLockedBaseSport) bSportDisplayLabel(entry.bSportType) else entry.name
    val inheritOptionLabel = stringResource(
        R.string.offline_map_inherit_from_sport_format,
        bSportDisplayLabel(bSportType),
        offlineMapRenderThemeLabel(inheritedTheme)
    )

    Box(modifier = Modifier.fillMaxWidth()) {
        SportTypeStyleChildContent(
            entryId = entry.id,
            displayName = displayName,
            isOverride = entry.osmRenderTheme != null,
            effectiveTheme = resolved.effectiveTheme,
            onClick = { expanded = true }
        )
        InlineThemeSelectionMenu(
            expanded = expanded,
            onDismiss = { expanded = false },
            menuTag = OfflineMapSportStylesTestTags.sportMenu(entry.id),
            inheritLabel = inheritOptionLabel,
            inheritOptionTag = OfflineMapSportStylesTestTags.sportInheritOption(entry.id),
            presetOptionTag = { preset ->
                OfflineMapSportStylesTestTags.sportPresetOption(entry.id, preset)
            },
            selectedOverride = entry.osmRenderTheme,
            dividerColor = dividerColor,
            onSelect = { selected ->
                expanded = false
                onSelectTheme(selected)
            }
        )
    }
}

@Composable
private fun SportTypeStyleChildContent(
    entryId: Long,
    displayName: String,
    isOverride: Boolean,
    effectiveTheme: OfflineMapRenderTheme,
    onClick: () -> Unit
) {
    val railColor = if (isOverride) {
        MaterialTheme.colorScheme.primary.copy(alpha = SPORT_STYLE_OVERRIDE_RAIL_ALPHA)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = SPORT_STYLE_INHERIT_RAIL_ALPHA)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clickable(onClick = onClick)
            .testTag(OfflineMapSportStylesTestTags.sportRow(entryId)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .padding(start = 16.dp)
                .width(3.dp)
                .fillMaxHeight()
                .background(railColor)
        )
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StyleRowSummaryColumn(
                title = displayName,
                titleStyle = MaterialTheme.typography.bodyMedium,
                titleWeight = if (isOverride) FontWeight.SemiBold else FontWeight.Normal,
                isOverride = isOverride,
                effectiveTheme = effectiveTheme,
                valueWeight = if (isOverride) FontWeight.Medium else FontWeight.Normal,
                badgeTag = OfflineMapSportStylesTestTags.sportBadge(entryId),
                valueTag = OfflineMapSportStylesTestTags.sportValue(entryId),
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.Default.ArrowDropDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun StyleRowSummaryColumn(
    title: String,
    titleStyle: androidx.compose.ui.text.TextStyle,
    titleWeight: FontWeight,
    isOverride: Boolean,
    effectiveTheme: OfflineMapRenderTheme,
    valueWeight: FontWeight,
    badgeTag: String,
    valueTag: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = title,
                style = titleStyle,
                fontWeight = titleWeight,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            StyleInheritanceBadge(isOverride = isOverride, tag = badgeTag)
        }
        Text(
            text = offlineMapRenderThemeLabel(effectiveTheme),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = valueWeight,
            color = if (isOverride) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag(valueTag)
        )
    }
}

@Composable
private fun StyleInheritanceBadge(
    isOverride: Boolean,
    tag: String
) {
    val containerColor = if (isOverride) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = if (isOverride) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val label = stringResource(
        if (isOverride) {
            R.string.offline_map_style_badge_override
        } else {
            R.string.offline_map_style_badge_inherited
        }
    )
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = containerColor
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (isOverride) FontWeight.SemiBold else FontWeight.Normal,
            color = contentColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(horizontal = 6.dp, vertical = 2.dp)
                .testTag(tag)
        )
    }
}

@Composable
private fun InlineThemeSelectionMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    menuTag: String,
    inheritLabel: String,
    inheritOptionTag: String,
    presetOptionTag: (OfflineMapRenderTheme) -> String,
    selectedOverride: OfflineMapRenderTheme?,
    dividerColor: Color,
    onSelect: (OfflineMapRenderTheme?) -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(menuTag)
    ) {
        InlineThemeSelectionMenuItem(
            title = inheritLabel,
            subtitle = null,
            isSelected = selectedOverride == null,
            tag = inheritOptionTag,
            onClick = { onSelect(null) }
        )
        HorizontalDivider(color = dividerColor)
        val presets = OfflineMapRenderTheme.BUILT_IN_PRESETS
        presets.forEachIndexed { index, preset ->
            InlineThemeSelectionMenuItem(
                title = offlineMapRenderThemeLabel(preset),
                subtitle = offlineMapRenderThemeSubtitle(preset),
                isSelected = selectedOverride == preset,
                tag = presetOptionTag(preset),
                onClick = { onSelect(preset) }
            )
            if (index < presets.lastIndex) {
                HorizontalDivider(color = dividerColor)
            }
        }
    }
}

@Composable
private fun InlineThemeSelectionMenuItem(
    title: String,
    subtitle: String?,
    isSelected: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = {
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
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
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        onClick = onClick,
        modifier = Modifier
            .then(
                if (isSelected) {
                    Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = TTAlpha.Subtle))
                } else {
                    Modifier
                }
            )
            .semantics { selected = isSelected }
            .testTag(tag)
    )
}

internal fun previewSportStyleEntries(): List<SportMapStyleEntry> = listOf(
    SportMapStyleEntry(
        id = PREVIEW_BIKE_ID,
        name = "Bike",
        bSportType = BSportType.BIKE,
        isLockedBaseSport = true,
        osmRenderTheme = OfflineMapRenderTheme.MAPSFORGE_BIKER
    ),
    SportMapStyleEntry(
        id = PREVIEW_MTB_ID,
        name = "MTB",
        bSportType = BSportType.BIKE,
        osmRenderTheme = OfflineMapRenderTheme.HIKING_TRAIL
    ),
    SportMapStyleEntry(
        id = PREVIEW_GRAVEL_ID,
        name = "Gravel",
        bSportType = BSportType.BIKE,
        osmRenderTheme = null
    ),
    SportMapStyleEntry(
        id = PREVIEW_RUN_ID,
        name = "Run",
        bSportType = BSportType.RUN,
        isLockedBaseSport = true,
        osmRenderTheme = null
    ),
    SportMapStyleEntry(
        id = PREVIEW_WALK_ID,
        name = "Walk",
        bSportType = BSportType.RUN,
        osmRenderTheme = null
    ),
    SportMapStyleEntry(
        id = PREVIEW_OTHER_ID,
        name = "Other",
        bSportType = BSportType.UNKNOWN,
        isLockedBaseSport = true,
        osmRenderTheme = null
    )
)

@Preview(name = "Sport Map Styles Light", showBackground = true)
@Composable
private fun OfflineMapSportStylesSectionLightPreview() =
    ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
        Surface {
            OfflineMapSportStylesSection(
                globalTheme = OfflineMapRenderTheme.CYCLING_GRAVEL,
                bSportThemes = mapOf(
                    BSportType.BIKE to OfflineMapRenderTheme.CYCLING_GRAVEL,
                    BSportType.RUN to OfflineMapRenderTheme.HIKING_TRAIL,
                    BSportType.UNKNOWN to null
                ),
                sportStyleEntries = previewSportStyleEntries(),
                onSelectGlobalTheme = {},
                onSelectBSportTheme = { _, _ -> },
                onSelectSportTheme = { _, _ -> },
                modifier = Modifier.padding(16.dp)
            )
        }
    }

@Preview(name = "Sport Map Styles Dark", showBackground = true)
@Composable
private fun OfflineMapSportStylesSectionDarkPreview() =
    ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
        Surface {
            OfflineMapSportStylesSection(
                globalTheme = OfflineMapRenderTheme.CYCLING_GRAVEL,
                bSportThemes = mapOf(
                    BSportType.BIKE to OfflineMapRenderTheme.CYCLING_GRAVEL,
                    BSportType.RUN to OfflineMapRenderTheme.MINIMAL_COURSE,
                    BSportType.UNKNOWN to null
                ),
                sportStyleEntries = previewSportStyleEntries(),
                onSelectGlobalTheme = {},
                onSelectBSportTheme = { _, _ -> },
                onSelectSportTheme = { _, _ -> },
                modifier = Modifier.padding(16.dp)
            )
        }
    }

@Preview(name = "Sport Map Styles AMOLED", showBackground = true)
@Composable
private fun OfflineMapSportStylesSectionAmoledPreview() =
    ATrainingTrackerTheme(darkTheme = true, amoled = true, setWindowColors = false) {
        Surface {
            OfflineMapSportStylesSection(
                globalTheme = OfflineMapRenderTheme.CYCLING_GRAVEL,
                bSportThemes = mapOf(
                    BSportType.BIKE to OfflineMapRenderTheme.CYCLING_GRAVEL,
                    BSportType.RUN to OfflineMapRenderTheme.HIKING_TRAIL,
                    BSportType.UNKNOWN to null
                ),
                sportStyleEntries = previewSportStyleEntries(),
                onSelectGlobalTheme = {},
                onSelectBSportTheme = { _, _ -> },
                onSelectSportTheme = { _, _ -> },
                modifier = Modifier.padding(16.dp)
            )
        }
    }
