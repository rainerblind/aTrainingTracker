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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource

private data class SportItemSpec(
    val sport: BSportType,
    val iconRes: Int,
    val fallbackVector: ImageVector,
    val labelRes: Int
)

/**
 * Sport type selection bar for Run, Bike, and Other activities, with an optional compact
 * horizontally scrollable sub-sport chip strip beneath the base icons whenever the active
 * [BSportType] has more than one active non-placeholder detailed sport (`REQ-UI-375`, `REQ-TRK-104`).
 *
 * Renders scalable multi-color vector drawables (`R.drawable.bsport_run`, `R.drawable.bsport_bike`,
 * `R.drawable.bsport_other`) compiled directly from the Xfig 3.2 master geometry (`REQ-UI-375`) with
 * `Color.Unspecified` when selected and theme-aware `onSurfaceVariant` desaturation when unselected.
 */
@Composable
fun SportTypeSelector(
    currentSport: BSportType,
    onSportSelected: (BSportType) -> Unit,
    modifier: Modifier = Modifier,
    isUserSportLocked: Boolean = false,
    subSports: List<SimpleSportTypeInfo> = emptyList(),
    activeSportTypeId: Long? = null,
    explicitUserSportTypeId: Long? = null,
    onDetailedSportSelected: (Long) -> Unit = {}
) {
    val sports = listOf(
        SportItemSpec(
            BSportType.RUN,
            R.drawable.bsport_run,
            Icons.AutoMirrored.Filled.DirectionsRun,
            R.string.sport_type_run
        ),
        SportItemSpec(
            BSportType.BIKE,
            R.drawable.bsport_bike,
            Icons.AutoMirrored.Filled.DirectionsBike,
            R.string.sport_type_bike
        ),
        SportItemSpec(
            BSportType.UNKNOWN,
            R.drawable.bsport_other,
            Icons.Default.FitnessCenter,
            R.string.sport_type_other
        )
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            sports.forEach { spec ->
                SportItem(
                    isSelected = currentSport == spec.sport,
                    isLocked = isUserSportLocked && currentSport == spec.sport,
                    iconRes = spec.iconRes,
                    fallbackVector = spec.fallbackVector,
                    labelRes = spec.labelRes,
                    onClick = { onSportSelected(spec.sport) }
                )
            }
        }
        if (subSports.size > 1) {
            Spacer(modifier = Modifier.height(4.dp))
            SubSportChipRow(
                subSports = subSports,
                activeSportTypeId = activeSportTypeId,
                explicitUserSportTypeId = explicitUserSportTypeId,
                onDetailedSportSelected = onDetailedSportSelected
            )
        }
    }
}

@Composable
private fun SubSportChipRow(
    subSports: List<SimpleSportTypeInfo>,
    activeSportTypeId: Long?,
    explicitUserSportTypeId: Long?,
    onDetailedSportSelected: (Long) -> Unit
) {
    val lockedDescription = stringResource(R.string.sport_type_sub_locked_tap_to_clear_cd)
    val autoDetectedDescription = stringResource(R.string.sport_type_sub_auto_detected_cd)
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sub_sport_selector_row"),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        contentPadding = PaddingValues(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items(items = subSports, key = { it.id }) { sport ->
            val isExplicitlyLocked = explicitUserSportTypeId == sport.id
            val isAutoDetected = !isExplicitlyLocked && activeSportTypeId == sport.id
            val isSelected = isExplicitlyLocked || isAutoDetected
            val stateDesc = when {
                isExplicitlyLocked -> lockedDescription
                isAutoDetected -> autoDetectedDescription
                else -> null
            }
            FilterChip(
                selected = isSelected,
                onClick = { onDetailedSportSelected(sport.id) },
                modifier = Modifier
                    .testTag("sub_sport_chip_${sport.id}")
                    .semantics { if (stateDesc != null) stateDescription = stateDesc },
                label = {
                    Text(
                        text = sport.name,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false
                    )
                },
                leadingIcon = if (isSelected) {
                    {
                        val indicatorTag = if (isExplicitlyLocked) {
                            "sub_sport_lock_indicator"
                        } else {
                            "sub_sport_auto_indicator"
                        }
                        Icon(
                            imageVector = if (isExplicitlyLocked) Icons.Default.Lock else Icons.Default.Check,
                            contentDescription = null,
                            modifier = Modifier
                                .size(16.dp)
                                .testTag(indicatorTag)
                        )
                    }
                } else {
                    null
                }
            )
        }
    }
}

@Composable
private fun SportItem(
    isSelected: Boolean,
    isLocked: Boolean,
    iconRes: Int,
    fallbackVector: ImageVector,
    labelRes: Int,
    onClick: () -> Unit
) {
    val lockedDescription = if (isLocked) stringResource(R.string.sport_type_lock_tap_to_auto_cd) else null
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .semantics { if (lockedDescription != null) stateDescription = lockedDescription }
            .clickable(onClick = onClick)
            .padding(4.dp)
    ) {
        val unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium)
        Icon(
            painter = safePainterResource(id = iconRes, fallback = fallbackVector),
            contentDescription = null,
            tint = if (isSelected) Color.Unspecified else unselectedColor,
            modifier = Modifier.size(48.dp)
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (isLocked) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(12.dp)
                        .testTag("sport_lock_indicator")
                )
            }
            Text(
                text = stringResource(id = labelRes),
                style = MaterialTheme.typography.labelMedium,
                color = if (isSelected) MaterialTheme.colorScheme.onSurface else unselectedColor
            )
        }
    }
}

// --- Previews ---

@Preview(showBackground = true, name = "Sport Selector - Bike Selected")
@Composable
private fun PreviewSportTypeSelectorBike() {
    ATrainingTrackerTheme {
        Surface {
            SportTypeSelector(
                currentSport = BSportType.BIKE,
                onSportSelected = {}
            )
        }
    }
}

@Preview(showBackground = true, name = "Sport Selector - Run Selected")
@Composable
private fun PreviewSportTypeSelectorRun() {
    ATrainingTrackerTheme {
        Surface {
            SportTypeSelector(
                currentSport = BSportType.RUN,
                onSportSelected = {}
            )
        }
    }
}

private const val PREVIEW_BIKE_ID = 3L
private const val PREVIEW_MTB_ID = 5L
private const val PREVIEW_GRAVEL_ID = 6L

@Preview(showBackground = true, name = "Sport Selector - Bike Sub-Sports (Light)")
@Preview(
    showBackground = true,
    name = "Sport Selector - Bike Sub-Sports (Dark)",
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun PreviewSportTypeSelectorBikeSubSports() {
    ATrainingTrackerTheme {
        Surface {
            SportTypeSelector(
                currentSport = BSportType.BIKE,
                isUserSportLocked = true,
                subSports = listOf(
                    SimpleSportTypeInfo(PREVIEW_BIKE_ID, "Bike", BSportType.BIKE),
                    SimpleSportTypeInfo(PREVIEW_GRAVEL_ID, "Gravel", BSportType.BIKE),
                    SimpleSportTypeInfo(PREVIEW_MTB_ID, "MTB", BSportType.BIKE)
                ),
                activeSportTypeId = PREVIEW_MTB_ID,
                explicitUserSportTypeId = PREVIEW_MTB_ID,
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
                onSportSelected = {}
            )
        }
    }
}

