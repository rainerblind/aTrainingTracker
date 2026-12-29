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

package com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.DarkOnWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarning
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightOnWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningBorder
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningContainer

private const val STACKED_BUTTONS_FONT_SCALE_THRESHOLD = 1.25f
private const val NARROW_SCREEN_STACK_WIDTH_DP = 340
private const val DARK_SURFACE_LUMINANCE_THRESHOLD = 0.5f

const val VEHICLE_DRIVING_OVERLAY_Z_INDEX = 3f
const val VEHICLE_DRIVING_BANNER_TAG = "vehicle_driving_alert_banner"
const val VEHICLE_DRIVING_STOP_AND_TRIM_BUTTON_TAG = "vehicle_driving_stop_and_trim_button"
const val VEHICLE_DRIVING_STOP_BUTTON_TAG = "vehicle_driving_stop_tracking_button"
const val VEHICLE_DRIVING_DISMISS_BUTTON_TAG = "vehicle_driving_not_driving_button"

/**
 * Animated overlay host for [VehicleDrivingAlertBanner] inside `TrackingTabsScreen`
 * (`REQ-TRK-100.5`, `REQ-WKO-041.4`).
 */
@Composable
fun VehicleDrivingAlertOverlay(
    visible: Boolean,
    onStopTracking: () -> Unit,
    onNotDriving: () -> Unit,
    modifier: Modifier = Modifier,
    canStopAndTrim: Boolean = false,
    onStopAndTrim: () -> Unit = {}
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically()
    ) {
        VehicleDrivingAlertBanner(
            onStopTracking = onStopTracking,
            onNotDriving = onNotDriving,
            canStopAndTrim = canStopAndTrim,
            onStopAndTrim = onStopAndTrim
        )
    }
}

/**
 * Non-blocking, high-contrast semantic warning banner displayed in the live tracking Cockpit
 * whenever motorized car driving is confirmed (`REQ-TRK-100.1`, `REQ-TRK-100.5`, `REQ-WKO-041.4`,
 * `ATT-9836`, `ATT-9837`).
 *
 * Visual & Ergonomic Invariants (`docs/design_guidelines.md` §2.8, §5.4, §5.7):
 * - 100% opaque semantic amber warning container (`LightWarningContainer` / `DarkWarningContainer`)
 *   for outdoor sunlight and AMOLED legibility; never uses primary blue.
 * - When [canStopAndTrim] is `true`, renders a full-width primary `"Stop & Trim"` button above a
 *   balanced 2-action secondary row (`"Stop Only"` + `"Not driving"`). When `false`, preserves the
 *   2-action `"Stop Tracking"` + `"Not driving"` layout.
 * - Every action enforces `48.dp` minimum touch height and single-line non-wrapping labels
 *   (`maxLines = 1`, `softWrap = false`), stacking vertically at `fontScale >= 1.25x` or `< 340dp`.
 */
@Composable
fun VehicleDrivingAlertBanner(
    onStopTracking: () -> Unit,
    onNotDriving: () -> Unit,
    modifier: Modifier = Modifier,
    canStopAndTrim: Boolean = false,
    onStopAndTrim: () -> Unit = {}
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < DARK_SURFACE_LUMINANCE_THRESHOLD
    val containerColor = if (isDark) DarkWarningContainer else LightWarningContainer
    val contentColor = if (isDark) DarkOnWarningContainer else LightOnWarningContainer
    val borderColor = if (isDark) DarkWarning else LightWarningBorder
    val config = LocalConfiguration.current
    val stackActionsVertically =
        config.fontScale >= STACKED_BUTTONS_FONT_SCALE_THRESHOLD || config.screenWidthDp < NARROW_SCREEN_STACK_WIDTH_DP

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag(VEHICLE_DRIVING_BANNER_TAG),
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        contentColor = contentColor,
        tonalElevation = 0.dp,
        shadowElevation = 6.dp,
        border = BorderStroke(1.5.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            VehicleDrivingAlertHeader(contentColor = contentColor)
            val palette = AlertButtonPalette(contentColor = contentColor, borderColor = borderColor)
            if (canStopAndTrim) {
                VehicleDrivingTrimActions(
                    stackSecondary = stackActionsVertically,
                    palette = palette,
                    onStopAndTrim = onStopAndTrim,
                    onStopTracking = onStopTracking,
                    onNotDriving = onNotDriving
                )
            } else {
                VehicleDrivingStandardActions(
                    stackVertically = stackActionsVertically,
                    palette = palette,
                    onStopTracking = onStopTracking,
                    onNotDriving = onNotDriving
                )
            }
        }
    }
}

private data class AlertButtonPalette(
    val contentColor: androidx.compose.ui.graphics.Color,
    val borderColor: androidx.compose.ui.graphics.Color
)

@Composable
private fun VehicleDrivingAlertHeader(contentColor: androidx.compose.ui.graphics.Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Default.DirectionsCar,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(24.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = stringResource(R.string.vehicle_driving_alert_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stringResource(R.string.vehicle_driving_alert_body),
                style = MaterialTheme.typography.bodySmall,
                color = contentColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun VehicleDrivingTrimActions(
    stackSecondary: Boolean,
    palette: AlertButtonPalette,
    onStopAndTrim: () -> Unit,
    onStopTracking: () -> Unit,
    onNotDriving: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        PrimaryErrorActionButton(
            labelRes = R.string.vehicle_driving_action_stop_and_trim,
            testTag = VEHICLE_DRIVING_STOP_AND_TRIM_BUTTON_TAG,
            onClick = onStopAndTrim,
            modifier = Modifier.fillMaxWidth()
        )
        if (stackSecondary) {
            SecondaryWarningActionButton(
                labelRes = R.string.vehicle_driving_action_stop_only,
                testTag = VEHICLE_DRIVING_STOP_BUTTON_TAG,
                palette = palette,
                onClick = onStopTracking,
                modifier = Modifier.fillMaxWidth()
            )
            SecondaryWarningActionButton(
                labelRes = R.string.vehicle_driving_action_not_driving,
                testTag = VEHICLE_DRIVING_DISMISS_BUTTON_TAG,
                palette = palette,
                onClick = onNotDriving,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SecondaryWarningActionButton(
                    labelRes = R.string.vehicle_driving_action_stop_only,
                    testTag = VEHICLE_DRIVING_STOP_BUTTON_TAG,
                    palette = palette,
                    onClick = onStopTracking,
                    modifier = Modifier.weight(1f)
                )
                SecondaryWarningActionButton(
                    labelRes = R.string.vehicle_driving_action_not_driving,
                    testTag = VEHICLE_DRIVING_DISMISS_BUTTON_TAG,
                    palette = palette,
                    onClick = onNotDriving,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun VehicleDrivingStandardActions(
    stackVertically: Boolean,
    palette: AlertButtonPalette,
    onStopTracking: () -> Unit,
    onNotDriving: () -> Unit
) {
    if (stackVertically) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PrimaryErrorActionButton(
                labelRes = R.string.vehicle_driving_action_stop_tracking,
                testTag = VEHICLE_DRIVING_STOP_BUTTON_TAG,
                onClick = onStopTracking,
                modifier = Modifier.fillMaxWidth()
            )
            SecondaryWarningActionButton(
                labelRes = R.string.vehicle_driving_action_not_driving,
                testTag = VEHICLE_DRIVING_DISMISS_BUTTON_TAG,
                palette = palette,
                onClick = onNotDriving,
                modifier = Modifier.fillMaxWidth()
            )
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PrimaryErrorActionButton(
                labelRes = R.string.vehicle_driving_action_stop_tracking,
                testTag = VEHICLE_DRIVING_STOP_BUTTON_TAG,
                onClick = onStopTracking,
                modifier = Modifier.weight(1f)
            )
            SecondaryWarningActionButton(
                labelRes = R.string.vehicle_driving_action_not_driving,
                testTag = VEHICLE_DRIVING_DISMISS_BUTTON_TAG,
                palette = palette,
                onClick = onNotDriving,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun PrimaryErrorActionButton(
    labelRes: Int,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .testTag(testTag),
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError
        )
    ) {
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SecondaryWarningActionButton(
    labelRes: Int,
    testTag: String,
    palette: AlertButtonPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .testTag(testTag),
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        border = BorderStroke(1.dp, palette.borderColor),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.contentColor)
    ) {
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Preview(name = "Vehicle Driving Banner - Light", showBackground = true, widthDp = 360)
@Composable
private fun VehicleDrivingAlertBannerLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, amoled = false) {
        VehicleDrivingAlertBanner(onStopTracking = {}, onNotDriving = {})
    }
}

@Preview(name = "Vehicle Driving Banner - Stop & Trim Light", showBackground = true, widthDp = 360)
@Composable
private fun VehicleDrivingAlertBannerTrimLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, amoled = false) {
        VehicleDrivingAlertBanner(
            onStopTracking = {},
            onNotDriving = {},
            canStopAndTrim = true,
            onStopAndTrim = {}
        )
    }
}

@Preview(name = "Vehicle Driving Banner - Stop & Trim Dark", showBackground = true, widthDp = 360)
@Composable
private fun VehicleDrivingAlertBannerTrimDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = false) {
        VehicleDrivingAlertBanner(
            onStopTracking = {},
            onNotDriving = {},
            canStopAndTrim = true,
            onStopAndTrim = {}
        )
    }
}

@Preview(name = "Vehicle Driving Banner - Stop & Trim AMOLED", showBackground = true, widthDp = 360)
@Composable
private fun VehicleDrivingAlertBannerTrimAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        VehicleDrivingAlertBanner(
            onStopTracking = {},
            onNotDriving = {},
            canStopAndTrim = true,
            onStopAndTrim = {}
        )
    }
}
