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

package com.atrainingtracker.trainingtracker.ui.tracking.controltracking

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Lock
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource

private const val DROPDOWN_SELECTED_ALPHA = 0.35f
private const val DIVIDER_ALPHA = 0.4f
private val SUB_SPORT_MENU_INDENT = 12.dp
private val MENU_MAIN_ICON_SIZE = 22.dp
private val MENU_STATE_ICON_SIZE = 16.dp
private val BADGE_STATE_ICON_SIZE = 14.dp
private val BADGE_CORNER_RADIUS = 8.dp
private val SPORT_ICON_SIZE = 48.dp
private val LOCK_INDICATOR_SIZE = 12.dp
private val CHEVRON_ICON_SIZE = 16.dp

private data class SportItemSpec(
    val sport: BSportType,
    val iconRes: Int,
    val fallbackVector: ImageVector,
    val labelRes: Int
)

private val BASE_SPORT_SPECS = listOf(
    SportItemSpec(
        BSportType.BIKE,
        R.drawable.bsport_bike,
        Icons.AutoMirrored.Filled.DirectionsBike,
        R.string.sport_type_bike
    ),
    SportItemSpec(
        BSportType.RUN,
        R.drawable.bsport_run,
        Icons.AutoMirrored.Filled.DirectionsRun,
        R.string.sport_type_run
    ),
    SportItemSpec(
        BSportType.UNKNOWN,
        R.drawable.bsport_other,
        Icons.Default.FitnessCenter,
        R.string.sport_type_other
    )
)

private fun resolveOptionsForSport(
    sport: BSportType,
    subSportsByBaseSport: Map<BSportType, List<SimpleSportTypeInfo>>,
    fallbackSubSports: List<SimpleSportTypeInfo>
): List<SimpleSportTypeInfo> =
    subSportsByBaseSport[sport] ?: fallbackSubSports.filter { it.bSportType == sport }

private fun resolveActiveSubSport(
    currentSport: BSportType,
    activeOptions: List<SimpleSportTypeInfo>,
    activeSportTypeId: Long?,
    explicitUserSportTypeId: Long?
): SimpleSportTypeInfo? {
    val activeDetailId = explicitUserSportTypeId ?: activeSportTypeId ?: return null
    val canonicalBaseId = SportTypesRepository.getSportTypeId(currentSport)
    return if (activeDetailId == canonicalBaseId) null else activeOptions.find { it.id == activeDetailId }
}

/**
 * Sport type selection bar ordered left-to-right as Bike, Run, Other (`docs/design_guidelines.md` §1.2,
 * `REQ-UI-375`, `REQ-TRK-104`).
 *
 * Tapping a base sport icon with more than one active non-placeholder sport opens an icon-anchored
 * Material 3 [DropdownMenu] distinguishing the main sport above its sub-types; icons with one or fewer
 * active sports select directly without opening a menu. Active non-base sub-sports remain visibly
 * indicated in a compact closed-state badge below the icons.
 */
@Composable
fun SportTypeSelector(
    currentSport: BSportType,
    onSportSelected: (BSportType) -> Unit,
    modifier: Modifier = Modifier,
    isUserSportLocked: Boolean = false,
    subSports: List<SimpleSportTypeInfo> = emptyList(),
    subSportsByBaseSport: Map<BSportType, List<SimpleSportTypeInfo>> = emptyMap(),
    activeSportTypeId: Long? = null,
    explicitUserSportTypeId: Long? = null,
    onDetailedSportSelected: (Long) -> Unit = {}
) {
    var expandedSport by remember { mutableStateOf<BSportType?>(null) }
    val activeOptions = resolveOptionsForSport(currentSport, subSportsByBaseSport, subSports)
    val activeSubSport = resolveActiveSubSport(
        currentSport,
        activeOptions,
        activeSportTypeId,
        explicitUserSportTypeId
    )

    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BASE_SPORT_SPECS.forEach { spec ->
                val sportOptions = resolveOptionsForSport(spec.sport, subSportsByBaseSport, subSports)
                BaseSportAnchor(
                    spec = spec,
                    options = sportOptions,
                    isSelected = currentSport == spec.sport,
                    isUserSportLocked = isUserSportLocked,
                    isExpanded = expandedSport == spec.sport,
                    activeSportTypeId = activeSportTypeId,
                    explicitUserSportTypeId = explicitUserSportTypeId,
                    onExpand = { expandedSport = spec.sport },
                    onDismiss = { expandedSport = null },
                    onSportSelected = { expandedSport = null; onSportSelected(spec.sport) },
                    onDetailedSportSelected = { id -> expandedSport = null; onDetailedSportSelected(id) }
                )
            }
        }
        if (activeSubSport != null) {
            Spacer(modifier = Modifier.height(4.dp))
            ActiveSubSportBadge(
                sport = activeSubSport,
                isExplicitlyLocked = explicitUserSportTypeId == activeSubSport.id,
                canOpenMenu = activeOptions.size > 1,
                onClick = { if (activeOptions.size > 1) expandedSport = currentSport }
            )
        }
    }
}

@Composable
private fun BaseSportAnchor(
    spec: SportItemSpec,
    options: List<SimpleSportTypeInfo>,
    isSelected: Boolean,
    isUserSportLocked: Boolean,
    isExpanded: Boolean,
    activeSportTypeId: Long?,
    explicitUserSportTypeId: Long?,
    onExpand: () -> Unit,
    onDismiss: () -> Unit,
    onSportSelected: () -> Unit,
    onDetailedSportSelected: (Long) -> Unit
) {
    val hasSubTypes = options.size > 1
    Box {
        SportItem(
            spec = spec,
            isSelected = isSelected,
            isLocked = isUserSportLocked && isSelected,
            hasSubTypes = hasSubTypes,
            onClick = { if (hasSubTypes) onExpand() else onSportSelected() }
        )
        if (hasSubTypes) {
            SubSportDropdownMenu(
                expanded = isExpanded,
                spec = spec,
                options = options,
                isBaseSelected = isSelected,
                isUserSportLocked = isUserSportLocked,
                activeSportTypeId = activeSportTypeId,
                explicitUserSportTypeId = explicitUserSportTypeId,
                onDismiss = onDismiss,
                onMainSportSelected = onSportSelected,
                onDetailedSportSelected = onDetailedSportSelected
            )
        }
    }
}

@Composable
private fun SubSportDropdownMenu(
    expanded: Boolean,
    spec: SportItemSpec,
    options: List<SimpleSportTypeInfo>,
    isBaseSelected: Boolean,
    isUserSportLocked: Boolean,
    activeSportTypeId: Long?,
    explicitUserSportTypeId: Long?,
    onDismiss: () -> Unit,
    onMainSportSelected: () -> Unit,
    onDetailedSportSelected: (Long) -> Unit
) {
    val canonicalBaseId = SportTypesRepository.getSportTypeId(spec.sport)
    val mainLabel = options.find { it.id == canonicalBaseId }?.name ?: stringResource(spec.labelRes)
    val subTypeEntries = options.filter { it.id != canonicalBaseId }
    val isMainLocked = isBaseSelected && isUserSportLocked &&
        (explicitUserSportTypeId == null || explicitUserSportTypeId == canonicalBaseId)
    val isMainAutoDetected = isBaseSelected && !isUserSportLocked &&
        (activeSportTypeId == null || activeSportTypeId == canonicalBaseId)

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("sub_sport_dropdown_menu_${spec.sport.name.lowercase()}")
    ) {
        MainSportMenuItem(
            spec = spec,
            label = mainLabel,
            isBaseSelected = isBaseSelected,
            isLocked = isMainLocked,
            isAutoDetected = isMainAutoDetected,
            onClick = onMainSportSelected
        )
        if (subTypeEntries.isNotEmpty()) {
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 4.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = DIVIDER_ALPHA)
            )
            subTypeEntries.forEach { subSport ->
                val isSubLocked = isBaseSelected && explicitUserSportTypeId == subSport.id
                val isSubAutoDetected = isBaseSelected && !isSubLocked && activeSportTypeId == subSport.id
                SubTypeMenuItem(
                    subSport = subSport,
                    isLocked = isSubLocked,
                    isAutoDetected = isSubAutoDetected,
                    onClick = { onDetailedSportSelected(subSport.id) }
                )
            }
        }
    }
}

@Composable
private fun MainSportMenuItem(
    spec: SportItemSpec,
    label: String,
    isBaseSelected: Boolean,
    isLocked: Boolean,
    isAutoDetected: Boolean,
    onClick: () -> Unit
) {
    val isHighlighted = isLocked || isAutoDetected
    val stateDesc = when {
        isLocked -> stringResource(R.string.sport_type_lock_tap_to_auto_cd)
        isAutoDetected -> stringResource(R.string.sport_type_sub_auto_detected_cd)
        else -> null
    }
    val unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium)
    val textColor = if (isHighlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    DropdownMenuItem(
        text = {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = textColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        },
        leadingIcon = {
            Icon(
                painter = safePainterResource(id = spec.iconRes, fallback = spec.fallbackVector),
                contentDescription = null,
                tint = if (isBaseSelected) Color.Unspecified else unselectedColor,
                modifier = Modifier.size(MENU_MAIN_ICON_SIZE)
            )
        },
        trailingIcon = menuStateIcon(isLocked = isLocked, isAutoDetected = isAutoDetected),
        onClick = onClick,
        modifier = Modifier
            .then(selectedHighlightModifier(isHighlighted))
            .testTag("sub_sport_menu_main_${spec.sport.name.lowercase()}")
            .semantics { if (stateDesc != null) stateDescription = stateDesc }
    )
}

@Composable
private fun SubTypeMenuItem(
    subSport: SimpleSportTypeInfo,
    isLocked: Boolean,
    isAutoDetected: Boolean,
    onClick: () -> Unit
) {
    val isHighlighted = isLocked || isAutoDetected
    val stateDesc = when {
        isLocked -> stringResource(R.string.sport_type_sub_locked_tap_to_clear_cd)
        isAutoDetected -> stringResource(R.string.sport_type_sub_auto_detected_cd)
        else -> null
    }
    val textColor = if (isHighlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    DropdownMenuItem(
        text = {
            Text(
                text = subSport.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isHighlighted) FontWeight.SemiBold else FontWeight.Normal,
                color = textColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = SUB_SPORT_MENU_INDENT)
            )
        },
        trailingIcon = menuStateIcon(isLocked = isLocked, isAutoDetected = isAutoDetected),
        onClick = onClick,
        modifier = Modifier
            .then(selectedHighlightModifier(isHighlighted))
            .testTag("sub_sport_menu_item_${subSport.id}")
            .semantics { if (stateDesc != null) stateDescription = stateDesc }
    )
}

@Composable
private fun selectedHighlightModifier(isHighlighted: Boolean): Modifier =
    if (isHighlighted) {
        Modifier.background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = DROPDOWN_SELECTED_ALPHA))
    } else {
        Modifier
    }

private fun menuStateIcon(isLocked: Boolean, isAutoDetected: Boolean): (@Composable () -> Unit)? = when {
    isLocked -> {
        {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(MENU_STATE_ICON_SIZE).testTag("sub_sport_lock_indicator")
            )
        }
    }
    isAutoDetected -> {
        {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(MENU_STATE_ICON_SIZE).testTag("sub_sport_auto_indicator")
            )
        }
    }
    else -> null
}

@Composable
private fun ActiveSubSportBadge(
    sport: SimpleSportTypeInfo,
    isExplicitlyLocked: Boolean,
    canOpenMenu: Boolean,
    onClick: () -> Unit
) {
    val stateDescRes = if (isExplicitlyLocked) {
        R.string.sport_type_sub_locked_tap_to_clear_cd
    } else {
        R.string.sport_type_sub_auto_detected_cd
    }
    val stateDesc = stringResource(stateDescRes)
    val openMenuLabel = if (canOpenMenu) stringResource(R.string.sport_type_open_sub_sports_cd) else null
    val scheme = MaterialTheme.colorScheme
    val containerColor = if (isExplicitlyLocked) scheme.secondaryContainer else scheme.surfaceContainerHigh
    val contentColor = if (isExplicitlyLocked) scheme.onSecondaryContainer else scheme.onSurfaceVariant
    val stateIcon = if (isExplicitlyLocked) Icons.Default.Lock else Icons.Default.Check
    val stateTag = if (isExplicitlyLocked) "sub_sport_lock_indicator" else "sub_sport_auto_indicator"

    Surface(
        shape = RoundedCornerShape(BADGE_CORNER_RADIUS),
        color = containerColor,
        modifier = Modifier
            .clip(RoundedCornerShape(BADGE_CORNER_RADIUS))
            .testTag("active_sub_sport_badge")
            .semantics { stateDescription = stateDesc }
            .clickable(enabled = canOpenMenu, onClickLabel = openMenuLabel, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = stateIcon,
                contentDescription = null,
                tint = if (isExplicitlyLocked) scheme.primary else contentColor,
                modifier = Modifier.size(BADGE_STATE_ICON_SIZE).testTag(stateTag)
            )
            Text(
                text = sport.name,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (isExplicitlyLocked) FontWeight.SemiBold else FontWeight.Normal,
                color = contentColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            if (canOpenMenu) {
                Icon(
                    imageVector = Icons.Default.ArrowDropDown,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(CHEVRON_ICON_SIZE)
                )
            }
        }
    }
}

@Composable
private fun SportItem(
    spec: SportItemSpec,
    isSelected: Boolean,
    isLocked: Boolean,
    hasSubTypes: Boolean,
    onClick: () -> Unit
) {
    val sportTag = spec.sport.name.lowercase()
    val lockedDescription = if (isLocked) stringResource(R.string.sport_type_lock_tap_to_auto_cd) else null
    val openMenuLabel = if (hasSubTypes) stringResource(R.string.sport_type_open_sub_sports_cd) else null
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .testTag("sport_item_$sportTag")
            .semantics { if (lockedDescription != null) stateDescription = lockedDescription }
            .clickable(onClickLabel = openMenuLabel, onClick = onClick)
            .padding(4.dp)
    ) {
        val unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium)
        Icon(
            painter = safePainterResource(id = spec.iconRes, fallback = spec.fallbackVector),
            contentDescription = null,
            tint = if (isSelected) Color.Unspecified else unselectedColor,
            modifier = Modifier.size(SPORT_ICON_SIZE)
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            if (isLocked) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(LOCK_INDICATOR_SIZE).testTag("sport_lock_indicator")
                )
            }
            Text(
                text = stringResource(id = spec.labelRes),
                style = MaterialTheme.typography.labelMedium,
                color = if (isSelected) MaterialTheme.colorScheme.onSurface else unselectedColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            if (hasSubTypes) {
                val chevronColor = if (isSelected) MaterialTheme.colorScheme.onSurfaceVariant else unselectedColor
                Icon(
                    imageVector = Icons.Default.ArrowDropDown,
                    contentDescription = null,
                    tint = chevronColor,
                    modifier = Modifier.size(CHEVRON_ICON_SIZE).testTag("sport_dropdown_chevron_$sportTag")
                )
            }
        }
    }
}

// --- Previews ---

private const val PREVIEW_OTHER_ID = 1L
private const val PREVIEW_RUN_ID = 2L
private const val PREVIEW_BIKE_ID = 3L
private const val PREVIEW_WALK_ID = 4L
private const val PREVIEW_MTB_ID = 5L
private const val PREVIEW_GRAVEL_ID = 6L
private const val PREVIEW_HIKE_ID = 7L

private val PREVIEW_SUB_SPORTS_BY_BASE = mapOf(
    BSportType.BIKE to listOf(
        SimpleSportTypeInfo(PREVIEW_BIKE_ID, "Bike", BSportType.BIKE),
        SimpleSportTypeInfo(PREVIEW_GRAVEL_ID, "Gravel", BSportType.BIKE),
        SimpleSportTypeInfo(PREVIEW_MTB_ID, "MTB", BSportType.BIKE)
    ),
    BSportType.RUN to listOf(
        SimpleSportTypeInfo(PREVIEW_RUN_ID, "Run", BSportType.RUN),
        SimpleSportTypeInfo(PREVIEW_HIKE_ID, "Hike", BSportType.RUN),
        SimpleSportTypeInfo(PREVIEW_WALK_ID, "Walk", BSportType.RUN)
    ),
    BSportType.UNKNOWN to listOf(SimpleSportTypeInfo(PREVIEW_OTHER_ID, "Other", BSportType.UNKNOWN))
)

@Preview(showBackground = true, name = "Sport Selector - Bike Sub-Sport Active (Light)")
@Preview(
    showBackground = true,
    name = "Sport Selector - Bike Sub-Sport Active (Dark)",
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun PreviewSportTypeSelectorBikeSubSports() {
    ATrainingTrackerTheme {
        Surface {
            SportTypeSelector(
                currentSport = BSportType.BIKE,
                isUserSportLocked = true,
                subSportsByBaseSport = PREVIEW_SUB_SPORTS_BY_BASE,
                activeSportTypeId = PREVIEW_GRAVEL_ID,
                explicitUserSportTypeId = PREVIEW_GRAVEL_ID,
                onSportSelected = {},
                onDetailedSportSelected = {}
            )
        }
    }
}

@Preview(showBackground = true, name = "Sport Selector - Other Selected")
@Composable
private fun PreviewSportTypeSelectorOther() {
    ATrainingTrackerTheme {
        Surface {
            SportTypeSelector(
                currentSport = BSportType.UNKNOWN,
                subSportsByBaseSport = PREVIEW_SUB_SPORTS_BY_BASE,
                onSportSelected = {}
            )
        }
    }
}
