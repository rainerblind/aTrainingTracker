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

package com.atrainingtracker.trainingtracker.ui.tracking.tracking

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.WorkoutNavigationEvents
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.DarkOnWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarning
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightOnWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningBorder
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningContainer

internal const val TPMS_ALERT_SWIPE_BOX_TAG = "tpms_alert_swipe_box"
internal const val TPMS_ALERT_BANNER_TAG = "tpms_alert_banner"
internal const val TPMS_ALERT_ICON_TAG = "tpms_alert_icon"
internal const val TPMS_ALERT_TITLE_TAG = "tpms_alert_title"
internal const val TPMS_ALERT_MESSAGE_TAG = "tpms_alert_message"
internal const val TPMS_ALERT_DISMISS_BUTTON_TAG = "tpms_alert_dismiss_button"

private const val DARK_SURFACE_LUMINANCE_THRESHOLD = 0.5f
private val BannerCornerRadius = 16.dp
private val BannerBorderWidth = 2.dp
private val BannerShadowElevation = 6.dp
private val BannerOuterHorizontalPadding = 12.dp
private val BannerOuterVerticalPadding = 6.dp
private val BannerContentStartPadding = 12.dp
private val BannerContentEndPadding = 4.dp
private val BannerContentVerticalPadding = 12.dp
private val BannerIconSize = 40.dp
private val BannerIconTextSpacing = 12.dp
private val BannerTextDismissSpacing = 4.dp
private val BannerTextLineSpacing = 4.dp
private val BannerDismissTargetSize = 56.dp
private val BannerDismissIconSize = 30.dp

private data class TpmsAlertPalette(
    val containerColor: Color,
    val contentColor: Color,
    val borderColor: Color
)

private class TpmsDismissGuard(var dispatched: Boolean = false)

/**
 * Glanceable, glove-friendly cockpit alert banner for indirect tire pressure monitoring (iTPMS)
 * warnings and slow puncture alerts (`REQ-TRK-050.5`, `ATT-4880`, `ATT-9950`).
 *
 * Ergonomic & visual invariants:
 * - Enlarged handlebar-legible typography (`titleLarge` >= 20 sp bold, `bodyLarge` >= 16 sp).
 * - Dedicated ISO-style tire-pressure warning icon (`R.drawable.ic_tpms_warning`, `40.dp`).
 * - Large `56.dp × 56.dp` dismiss button (`Icons.Rounded.Close`) protected from clipping via
 *   `Modifier.weight(1f)` on the text column.
 * - Bidirectional horizontal swipe-to-dismiss via Material 3 [SwipeToDismissBox], keyed per
 *   [alert] and guarded so [onDismiss] fires cleanly at most once.
 */
@Composable
fun TpmsAlertBanner(
    alert: WorkoutNavigationEvents.TpmsAlert,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = resolveTpmsAlertPalette(alert.severity)
    val currentOnDismiss by rememberUpdatedState(onDismiss)

    key(alert) {
        val dismissState = rememberSwipeToDismissBoxState()
        val dismissGuard = remember { TpmsDismissGuard() }
        val handleDismiss = remember {
            {
                if (!dismissGuard.dispatched) {
                    dismissGuard.dispatched = true
                    currentOnDismiss()
                }
            }
        }
        val handleSwipeDismiss = remember {
            { _: SwipeToDismissBoxValue -> handleDismiss() }
        }

        SwipeToDismissBox(
            state = dismissState,
            modifier = modifier
                .fillMaxWidth()
                .testTag(TPMS_ALERT_SWIPE_BOX_TAG),
            enableDismissFromStartToEnd = true,
            enableDismissFromEndToStart = true,
            onDismiss = handleSwipeDismiss,
            backgroundContent = {}
        ) {
            TpmsAlertBannerCard(
                alert = alert,
                palette = palette,
                onDismiss = handleDismiss
            )
        }
    }
}

@Composable
private fun resolveTpmsAlertPalette(
    severity: WorkoutNavigationEvents.TpmsAlertSeverity
): TpmsAlertPalette {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < DARK_SURFACE_LUMINANCE_THRESHOLD
    return when (severity) {
        WorkoutNavigationEvents.TpmsAlertSeverity.CRITICAL -> TpmsAlertPalette(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            borderColor = MaterialTheme.colorScheme.error
        )
        WorkoutNavigationEvents.TpmsAlertSeverity.WARNING -> TpmsAlertPalette(
            containerColor = if (isDark) DarkWarningContainer else LightWarningContainer,
            contentColor = if (isDark) DarkOnWarningContainer else LightOnWarningContainer,
            borderColor = if (isDark) DarkWarning else LightWarningBorder
        )
    }
}

@Composable
private fun TpmsAlertBannerCard(
    alert: WorkoutNavigationEvents.TpmsAlert,
    palette: TpmsAlertPalette,
    onDismiss: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(BannerCornerRadius),
        color = palette.containerColor,
        contentColor = palette.contentColor,
        border = BorderStroke(BannerBorderWidth, palette.borderColor),
        tonalElevation = 0.dp,
        shadowElevation = BannerShadowElevation,
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = BannerOuterHorizontalPadding,
                vertical = BannerOuterVerticalPadding
            )
            .testTag(TPMS_ALERT_BANNER_TAG)
    ) {
        TpmsAlertBannerRow(
            alert = alert,
            contentColor = palette.contentColor,
            onDismiss = onDismiss
        )
    }
}

@Composable
private fun TpmsAlertBannerRow(
    alert: WorkoutNavigationEvents.TpmsAlert,
    contentColor: Color,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = BannerContentStartPadding,
                end = BannerContentEndPadding,
                top = BannerContentVerticalPadding,
                bottom = BannerContentVerticalPadding
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_tpms_warning),
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier
                .size(BannerIconSize)
                .testTag(TPMS_ALERT_ICON_TAG)
        )
        Spacer(modifier = Modifier.width(BannerIconTextSpacing))
        TpmsAlertBannerText(
            title = alert.title,
            message = alert.message,
            contentColor = contentColor,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(BannerTextDismissSpacing))
        TpmsAlertDismissButton(
            contentColor = contentColor,
            onDismiss = onDismiss
        )
    }
}

@Composable
private fun TpmsAlertBannerText(
    title: String,
    message: String,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(BannerTextLineSpacing)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.Bold,
                lineBreak = LineBreak.Heading
            ),
            color = contentColor,
            modifier = Modifier.testTag(TPMS_ALERT_TITLE_TAG)
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = contentColor,
            modifier = Modifier.testTag(TPMS_ALERT_MESSAGE_TAG)
        )
    }
}

@Composable
private fun TpmsAlertDismissButton(
    contentColor: Color,
    onDismiss: () -> Unit
) {
    IconButton(
        onClick = onDismiss,
        modifier = Modifier
            .size(BannerDismissTargetSize)
            .testTag(TPMS_ALERT_DISMISS_BUTTON_TAG)
    ) {
        Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = stringResource(R.string.itpms_alert_dismiss),
            tint = contentColor,
            modifier = Modifier.size(BannerDismissIconSize)
        )
    }
}

@Preview(name = "TPMS Warning & Critical - Light", showBackground = true, widthDp = 360)
@Composable
private fun TpmsAlertBannerLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, amoled = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TpmsAlertBanner(
                    alert = WorkoutNavigationEvents.TpmsAlert(
                        title = "Low Tire Pressure",
                        message = "Wheel circumference is 0.8% below pumped baseline. Consider pumping your tires.",
                        severity = WorkoutNavigationEvents.TpmsAlertSeverity.WARNING,
                        dropPercentage = 0.8
                    ),
                    onDismiss = {}
                )
                TpmsAlertBanner(
                    alert = WorkoutNavigationEvents.TpmsAlert(
                        title = "Slow Puncture Detected",
                        message = "Effective wheel circumference dropped by 1.4%. Check tire pressure immediately.",
                        severity = WorkoutNavigationEvents.TpmsAlertSeverity.CRITICAL,
                        dropPercentage = 1.4
                    ),
                    onDismiss = {}
                )
            }
        }
    }
}

@Preview(name = "TPMS Warning & Critical - Dark", showBackground = true, widthDp = 360)
@Composable
private fun TpmsAlertBannerDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TpmsAlertBanner(
                    alert = WorkoutNavigationEvents.TpmsAlert(
                        title = "Low Tire Pressure",
                        message = "Wheel circumference is 0.8% below pumped baseline. Consider pumping your tires.",
                        severity = WorkoutNavigationEvents.TpmsAlertSeverity.WARNING,
                        dropPercentage = 0.8
                    ),
                    onDismiss = {}
                )
                TpmsAlertBanner(
                    alert = WorkoutNavigationEvents.TpmsAlert(
                        title = "Slow Puncture Detected",
                        message = "Effective wheel circumference dropped by 1.4%. Check tire pressure immediately.",
                        severity = WorkoutNavigationEvents.TpmsAlertSeverity.CRITICAL,
                        dropPercentage = 1.4
                    ),
                    onDismiss = {}
                )
            }
        }
    }
}

@Preview(name = "TPMS Warning & Critical - AMOLED", showBackground = true, widthDp = 360)
@Composable
private fun TpmsAlertBannerAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TpmsAlertBanner(
                    alert = WorkoutNavigationEvents.TpmsAlert(
                        title = "Low Tire Pressure",
                        message = "Wheel circumference is 0.8% below pumped baseline. Consider pumping your tires.",
                        severity = WorkoutNavigationEvents.TpmsAlertSeverity.WARNING,
                        dropPercentage = 0.8
                    ),
                    onDismiss = {}
                )
                TpmsAlertBanner(
                    alert = WorkoutNavigationEvents.TpmsAlert(
                        title = "Slow Puncture Detected",
                        message = "Effective wheel circumference dropped by 1.4%. Check tire pressure immediately.",
                        severity = WorkoutNavigationEvents.TpmsAlertSeverity.CRITICAL,
                        dropPercentage = 1.4
                    ),
                    onDismiss = {}
                )
            }
        }
    }
}
