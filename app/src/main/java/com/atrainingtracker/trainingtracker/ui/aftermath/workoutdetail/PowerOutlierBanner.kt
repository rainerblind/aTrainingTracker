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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.VisibilityOff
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.physiology.PowerOutlierState
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.DarkOnWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarning
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightOnWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningBorder
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningContainer

private const val DARK_SURFACE_LUMINANCE_THRESHOLD = 0.5f
private const val DARK_BORDER_ALPHA = 0.7f

/**
 * Semantic test tags for [PowerOutlierBanner] (`TST-DAT-053.9`, `ATT-10641`).
 */
object PowerOutlierBannerTestTags {
    const val HARD_OUTLIER_BANNER = "workout_power_outlier_hard_banner"
    const val INCLUDE_ANYWAY_BUTTON = "workout_power_outlier_include_anyway_btn"
    const val SOFT_ANOMALY_BANNER = "workout_power_outlier_soft_banner"
    const val EXCLUDE_FROM_PRS_BUTTON = "workout_power_outlier_exclude_btn"
    const val DISMISS_SOFT_BUTTON = "workout_power_outlier_dismiss_btn"
}

private data class OutlierBannerPalette(
    val isDark: Boolean,
    val container: Color,
    val content: Color,
    val border: Color
)

/**
 * Calm Material 3 workout-level power outlier banner mounted in `WorkoutDetailTabbedContent`
 * (`REQ-DAT-053.8`, `ATT-10641`).
 *
 * - **Tier 1 (`AUTO_EXCLUDED_HARD` + `isExcludedFromPrs == true`)**: Explains automatic exclusion
 *   and offers a 1-tap **"Include anyway"** CTA persisting `USER_INCLUDED`.
 * - **Tier 2 (`NONE` + `!isExcludedFromPrs` + `isSoftPowerAnomaly == true`)**: Non-destructive
 *   suggestion with responsive **"Exclude from PRs"** and **"Dismiss"** actions (`§2.8`, `Rule 8.5`).
 */
@Composable
fun PowerOutlierBanner(
    isExcludedFromPrs: Boolean,
    powerOutlierState: PowerOutlierState,
    isSoftPowerAnomaly: Boolean,
    onIncludeAnyway: (() -> Unit)?,
    onExcludeFromPrs: (() -> Unit)?,
    onDismissSoftAnomaly: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val showTier1 = isExcludedFromPrs && powerOutlierState == PowerOutlierState.AUTO_EXCLUDED_HARD
    val showTier2 = !isExcludedFromPrs && powerOutlierState == PowerOutlierState.NONE && isSoftPowerAnomaly
    if (!showTier1 && !showTier2) return

    val isDark = MaterialTheme.colorScheme.surface.luminance() < DARK_SURFACE_LUMINANCE_THRESHOLD
    val palette = OutlierBannerPalette(
        isDark = isDark,
        container = if (isDark) DarkWarningContainer else LightWarningContainer,
        content = if (isDark) DarkOnWarningContainer else LightOnWarningContainer,
        border = if (isDark) DarkWarning.copy(alpha = DARK_BORDER_ALPHA) else LightWarningBorder
    )
    val bannerTag = if (showTier1) {
        PowerOutlierBannerTestTags.HARD_OUTLIER_BANNER
    } else {
        PowerOutlierBannerTestTags.SOFT_ANOMALY_BANNER
    }

    Surface(
        color = palette.container,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, palette.border),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .testTag(bannerTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PowerOutlierBannerHeader(showTier1 = showTier1, contentColor = palette.content)
            if (showTier1 && onIncludeAnyway != null) {
                PowerOutlierTier1Actions(palette = palette, onIncludeAnyway = onIncludeAnyway)
            } else if (showTier2) {
                PowerOutlierTier2Actions(
                    palette = palette,
                    onExcludeFromPrs = onExcludeFromPrs,
                    onDismissSoftAnomaly = onDismissSoftAnomaly
                )
            }
        }
    }
}

@Composable
private fun PowerOutlierBannerHeader(showTier1: Boolean, contentColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = if (showTier1) Icons.Default.VisibilityOff else Icons.Default.Info,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(18.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (showTier1) {
                Text(
                    text = stringResource(R.string.workout_power_outlier_hard_banner_title),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = contentColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = stringResource(
                    if (showTier1) {
                        R.string.workout_power_outlier_hard_banner_message
                    } else {
                        R.string.workout_power_outlier_soft_banner_message
                    }
                ),
                style = MaterialTheme.typography.bodySmall,
                color = contentColor,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PowerOutlierTier1Actions(
    palette: OutlierBannerPalette,
    onIncludeAnyway: () -> Unit
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        OutlinedButton(
            onClick = onIncludeAnyway,
            border = BorderStroke(1.dp, palette.border),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.content),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            modifier = Modifier.testTag(PowerOutlierBannerTestTags.INCLUDE_ANYWAY_BUTTON)
        ) {
            Text(
                text = stringResource(R.string.workout_power_outlier_include_anyway),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PowerOutlierTier2Actions(
    palette: OutlierBannerPalette,
    onExcludeFromPrs: (() -> Unit)?,
    onDismissSoftAnomaly: (() -> Unit)?
) {
    if (onExcludeFromPrs == null && onDismissSoftAnomaly == null) return
    // Gate 3 guardrail #6 / Design Guidelines §2.8: FlowRow wraps cleanly at 360.dp / 1.3x
    // so German/Polish CTA buttons never clip or mid-word wrap.
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (onDismissSoftAnomaly != null) {
            OutlinedButton(
                onClick = onDismissSoftAnomaly,
                border = BorderStroke(1.dp, palette.border),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.content),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                modifier = Modifier.testTag(PowerOutlierBannerTestTags.DISMISS_SOFT_BUTTON)
            ) {
                Text(
                    text = stringResource(R.string.workout_power_outlier_dismiss_action),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (onExcludeFromPrs != null) {
            Button(
                onClick = onExcludeFromPrs,
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.border,
                    contentColor = if (palette.isDark) DarkWarningContainer else LightOnWarningContainer
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                modifier = Modifier.testTag(PowerOutlierBannerTestTags.EXCLUDE_FROM_PRS_BUTTON)
            ) {
                Text(
                    text = stringResource(R.string.workout_power_outlier_exclude_action),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Preview(name = "Tier 1 Hard Outlier - Light", showBackground = true)
@Composable
private fun PowerOutlierHardBannerLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        PowerOutlierBanner(
            isExcludedFromPrs = true,
            powerOutlierState = PowerOutlierState.AUTO_EXCLUDED_HARD,
            isSoftPowerAnomaly = false,
            onIncludeAnyway = {},
            onExcludeFromPrs = {},
            onDismissSoftAnomaly = {}
        )
    }
}

@Preview(name = "Tier 2 Soft Anomaly - Dark", showBackground = true)
@Composable
private fun PowerOutlierSoftBannerDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true) {
        PowerOutlierBanner(
            isExcludedFromPrs = false,
            powerOutlierState = PowerOutlierState.NONE,
            isSoftPowerAnomaly = true,
            onIncludeAnyway = {},
            onExcludeFromPrs = {},
            onDismissSoftAnomaly = {}
        )
    }
}

@Preview(name = "Tier 1 Hard Outlier - AMOLED", showBackground = true)
@Composable
private fun PowerOutlierHardBannerAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        PowerOutlierBanner(
            isExcludedFromPrs = true,
            powerOutlierState = PowerOutlierState.AUTO_EXCLUDED_HARD,
            isSoftPowerAnomaly = false,
            onIncludeAnyway = {},
            onExcludeFromPrs = {},
            onDismissSoftAnomaly = {}
        )
    }
}
