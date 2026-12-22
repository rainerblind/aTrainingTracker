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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

/**
 * Types of permission and setup rationale supported by the Just-in-Time flow (REQ-PRI-003, ATT-2075).
 */
enum class RationaleType {
    FOREGROUND,
    NOTIFICATION,
    BLUETOOTH,
    BACKGROUND_LOCATION,
    BATTERY_OPTIMIZATION
}

/**
 * Modern Material 3 permission rationale bottom sheet educating the athlete on the athletic
 * necessity of location, bluetooth sensors, background recording, and battery optimization
 * (REQ-PRI-003, TST-PRI-002, ATT-2075).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionRationaleSheet(
    modifier: Modifier = Modifier,
    rationaleType: RationaleType = RationaleType.FOREGROUND,
    isPermanentlyDenied: Boolean = false,
    isCoarseOnly: Boolean = false,
    showBluetoothRationaleCard: Boolean = false,
    subtitleOverride: String? = null,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    onContinue: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismissRequest: () -> Unit
) {
    AppModalBottomSheet(
        title = resolveRationaleTitle(rationaleType),
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        iconPainter = painterResource(id = resolveRationaleIconRes(rationaleType)),
        scrollable = true
    ) {
        PermissionRationaleContent(
            rationaleType = rationaleType,
            isPermanentlyDenied = isPermanentlyDenied,
            isCoarseOnly = isCoarseOnly,
            showBluetoothRationaleCard = showBluetoothRationaleCard,
            subtitleOverride = subtitleOverride,
            includeHeader = false,
            enableVerticalScroll = false,
            applyNavigationBarsPadding = false,
            onContinue = onContinue,
            onOpenSettings = onOpenSettings,
            onDismissRequest = onDismissRequest
        )
    }
}

private fun resolveRationaleIconRes(rationaleType: RationaleType): Int = when (rationaleType) {
    RationaleType.FOREGROUND -> R.drawable.my_locations
    RationaleType.NOTIFICATION -> R.drawable.ic_lap_timer
    RationaleType.BLUETOOTH -> R.drawable.ic_my_paired_devices
    RationaleType.BACKGROUND_LOCATION -> R.drawable.ic_location
    RationaleType.BATTERY_OPTIMIZATION -> R.drawable.ic_battery_full
}

@Composable
private fun resolveRationaleTitle(rationaleType: RationaleType): String = when (rationaleType) {
    RationaleType.FOREGROUND -> stringResource(id = R.string.permission_rationale_title)
    RationaleType.NOTIFICATION -> stringResource(id = R.string.permission_rationale_notification_title)
    RationaleType.BLUETOOTH -> stringResource(id = R.string.permission_rationale_bluetooth_title)
    RationaleType.BACKGROUND_LOCATION -> stringResource(id = R.string.background_location_permission_title)
    RationaleType.BATTERY_OPTIMIZATION -> stringResource(id = R.string.battery_optimization_title)
}

@Composable
fun PermissionRationaleContent(
    modifier: Modifier = Modifier,
    rationaleType: RationaleType = RationaleType.FOREGROUND,
    isPermanentlyDenied: Boolean = false,
    isCoarseOnly: Boolean = false,
    showBluetoothRationaleCard: Boolean = false,
    subtitleOverride: String? = null,
    includeHeader: Boolean = true,
    enableVerticalScroll: Boolean = true,
    applyNavigationBarsPadding: Boolean = true,
    onContinue: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismissRequest: () -> Unit
) {
    val contentModifier = modifier
        .fillMaxWidth()
        .then(if (includeHeader) Modifier.padding(horizontal = 24.dp) else Modifier)
        .then(if (enableVerticalScroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
        .then(if (applyNavigationBarsPadding) Modifier.navigationBarsPadding() else Modifier)
        .padding(bottom = if (includeHeader) 24.dp else 4.dp)

    Column(
        modifier = contentModifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (includeHeader) {
            Icon(
                painter = painterResource(id = resolveRationaleIconRes(rationaleType)),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp)
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = resolveRationaleTitle(rationaleType),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(8.dp))
        }

        Text(
            text = resolveRationaleSubtitle(
                rationaleType = rationaleType,
                isPermanentlyDenied = isPermanentlyDenied,
                isCoarseOnly = isCoarseOnly,
                subtitleOverride = subtitleOverride
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(20.dp))

        RationaleValueCardSection(
            rationaleType = rationaleType,
            isPermanentlyDenied = isPermanentlyDenied,
            showBluetoothRationaleCard = showBluetoothRationaleCard
        )

        Spacer(modifier = Modifier.height(24.dp))

        PermissionRationaleActions(
            showOpenSettings = isPermanentlyDenied && rationaleType != RationaleType.BATTERY_OPTIMIZATION,
            onContinue = onContinue,
            onOpenSettings = onOpenSettings,
            onDismissRequest = onDismissRequest
        )
    }
}

@Composable
private fun resolveRationaleSubtitle(
    rationaleType: RationaleType,
    isPermanentlyDenied: Boolean,
    isCoarseOnly: Boolean,
    subtitleOverride: String?
): String = when (rationaleType) {
    RationaleType.FOREGROUND -> when {
        isPermanentlyDenied -> stringResource(id = R.string.permission_rationale_settings_explanation)
        isCoarseOnly -> stringResource(id = R.string.permission_rationale_precise_location_explanation)
        else -> subtitleOverride ?: stringResource(id = R.string.permission_rationale_subtitle)
    }
    RationaleType.NOTIFICATION ->
        subtitleOverride ?: stringResource(id = R.string.permission_rationale_notification_subtitle)
    RationaleType.BLUETOOTH -> subtitleOverride ?: stringResource(id = R.string.permission_rationale_bluetooth_subtitle)
    RationaleType.BACKGROUND_LOCATION -> if (isPermanentlyDenied) {
        stringResource(id = R.string.background_location_settings_guide_subtitle)
    } else {
        subtitleOverride ?: stringResource(id = R.string.background_location_rationale_subtitle)
    }
    RationaleType.BATTERY_OPTIMIZATION ->
        subtitleOverride ?: stringResource(id = R.string.battery_optimization_rationale_subtitle)
}

@Composable
private fun RationaleValueCardSection(
    rationaleType: RationaleType,
    isPermanentlyDenied: Boolean,
    showBluetoothRationaleCard: Boolean
) {
    when (rationaleType) {
        RationaleType.FOREGROUND -> {
            if (isPermanentlyDenied) {
                RationaleValueItem(
                    iconRes = R.drawable.ic_location,
                    title = stringResource(id = R.string.permission_rationale_settings_steps_title),
                    description = stringResource(id = R.string.foreground_location_settings_guide_steps)
                )
            } else {
                RationaleValueItem(
                    iconRes = R.drawable.ic_location,
                    title = stringResource(id = R.string.permission_rationale_location_title),
                    description = stringResource(id = R.string.permission_rationale_location_desc)
                )
                if (showBluetoothRationaleCard) {
                    Spacer(modifier = Modifier.height(12.dp))
                    RationaleValueItem(
                        iconRes = R.drawable.ic_my_paired_devices,
                        title = stringResource(id = R.string.permission_rationale_bluetooth_title),
                        description = stringResource(id = R.string.permission_rationale_bluetooth_desc)
                    )
                }
            }
        }
        RationaleType.NOTIFICATION -> RationaleValueItem(
            iconRes = R.drawable.ic_lap_timer,
            title = stringResource(id = R.string.permission_rationale_notification_title),
            description = stringResource(id = R.string.permission_rationale_notification_desc)
        )
        RationaleType.BLUETOOTH -> RationaleValueItem(
            iconRes = R.drawable.ic_my_paired_devices,
            title = stringResource(id = R.string.permission_rationale_bluetooth_title),
            description = stringResource(id = R.string.permission_rationale_bluetooth_desc)
        )
        RationaleType.BACKGROUND_LOCATION -> if (isPermanentlyDenied) {
            RationaleValueItem(
                iconRes = R.drawable.my_locations,
                title = stringResource(id = R.string.permission_rationale_settings_steps_title),
                description = stringResource(id = R.string.background_location_settings_guide_steps)
            )
        } else {
            RationaleValueItem(
                iconRes = R.drawable.my_locations,
                title = stringResource(id = R.string.background_location_select_always_title),
                description = stringResource(id = R.string.background_location_permission_text)
            )
        }
        RationaleType.BATTERY_OPTIMIZATION -> RationaleValueItem(
            iconRes = R.drawable.ic_battery_full,
            title = stringResource(id = R.string.battery_optimization_title),
            description = stringResource(id = R.string.battery_optimization_text)
        )
    }
}

@Composable
private fun PermissionRationaleActions(
    showOpenSettings: Boolean,
    onContinue: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismissRequest: () -> Unit
) {
    // Stacked full-width buttons prevent wrapping/clipping on long German CTAs (Rule 73, §2.8)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Button(
            onClick = if (showOpenSettings) onOpenSettings else onContinue,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(
                text = if (showOpenSettings) {
                    stringResource(id = R.string.permission_rationale_open_settings)
                } else {
                    stringResource(id = R.string.permission_rationale_continue)
                },
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }

        TextButton(
            onClick = onDismissRequest,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = stringResource(id = R.string.permission_rationale_not_now),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RationaleValueItem(
    iconRes: Int,
    title: String,
    description: String,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                painter = painterResource(id = iconRes),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .size(28.dp)
                    .padding(top = 2.dp)
            )

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// --- Previews ---

@Preview(name = "Light Mode", showBackground = true)
@Composable
private fun PreviewPermissionRationaleContentLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface {
            PermissionRationaleContent(
                rationaleType = RationaleType.FOREGROUND,
                isPermanentlyDenied = false,
                onContinue = {},
                onOpenSettings = {},
                onDismissRequest = {}
            )
        }
    }
}

@Preview(name = "Dark Mode", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun PreviewPermissionRationaleContentDark() {
    ATrainingTrackerTheme(darkTheme = true) {
        Surface {
            PermissionRationaleContent(
                rationaleType = RationaleType.FOREGROUND,
                isPermanentlyDenied = false,
                onContinue = {},
                onOpenSettings = {},
                onDismissRequest = {}
            )
        }
    }
}

@Preview(name = "Background Location Rationale", showBackground = true)
@Composable
private fun PreviewPermissionRationaleContentBgLocation() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface {
            PermissionRationaleContent(
                rationaleType = RationaleType.BACKGROUND_LOCATION,
                isPermanentlyDenied = false,
                onContinue = {},
                onOpenSettings = {},
                onDismissRequest = {}
            )
        }
    }
}

@Preview(name = "Battery Optimization Rationale", showBackground = true)
@Composable
private fun PreviewPermissionRationaleContentBattery() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface {
            PermissionRationaleContent(
                rationaleType = RationaleType.BATTERY_OPTIMIZATION,
                isPermanentlyDenied = false,
                onContinue = {},
                onOpenSettings = {},
                onDismissRequest = {}
            )
        }
    }
}

@Preview(name = "Settings Explanation Mode", showBackground = true)
@Composable
private fun PreviewPermissionRationaleContentDenied() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface {
            PermissionRationaleContent(
                rationaleType = RationaleType.FOREGROUND,
                isPermanentlyDenied = true,
                onContinue = {},
                onOpenSettings = {},
                onDismissRequest = {}
            )
        }
    }
}

@Preview(name = "Notification Rationale", showBackground = true)
@Composable
private fun PreviewPermissionRationaleContentNotification() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface {
            PermissionRationaleContent(
                rationaleType = RationaleType.NOTIFICATION,
                isPermanentlyDenied = false,
                onContinue = {},
                onOpenSettings = {},
                onDismissRequest = {}
            )
        }
    }
}

@Preview(name = "Bluetooth Rationale", showBackground = true)
@Composable
private fun PreviewPermissionRationaleContentBluetooth() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface {
            PermissionRationaleContent(
                rationaleType = RationaleType.BLUETOOTH,
                isPermanentlyDenied = false,
                onContinue = {},
                onOpenSettings = {},
                onDismissRequest = {}
            )
        }
    }
}

