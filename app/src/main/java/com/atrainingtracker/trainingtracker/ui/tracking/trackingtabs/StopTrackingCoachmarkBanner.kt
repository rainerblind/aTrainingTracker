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

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

/**
 * First-time non-blocking onboarding coachmark banner displayed on the cockpit telemetry tabs
 * (`Page >= 1`) during an active workout to guide the athlete on swiping right or tapping the
 * leftmost tab (`Control` / `Steuerung`) to pause or stop recording (REQ-UI-367 / ATT-3387,
 * refined by REQ-UI-2812 / ATT-10683).
 *
 * Architectural & UI Invariants:
 * - Overlaid inside the constant-weight `HorizontalPager` container `Box` at `Alignment.TopCenter`
 *   so appearing or disappearing never causes the underlying `HorizontalPager` to jump or resize.
 * - Uses a compact two-row Material 3 banner layout (Row 1: directional icon + full-width wrapping
 *   hint text + `48.dp` dismiss icon; Row 2: end-aligned `48.dp` control-tab action button) bounded
 *   at `heightIn(max = 160.dp)` so long localized copy across all 9 locales and up to `130%` font
 *   scale renders cleanly without mid-word ellipsization (`"...auf den e..."`).
 * - Both the quick-navigate `TextButton` and dismiss `IconButton` enforce `48.dp` minimum touch
 *   targets (`defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)`).
 * - Uses `tonalElevation = 0.dp` for AMOLED and high-contrast outdoor legibility.
 *
 * @param onShowControlTab Callback invoked when the user taps the quick-navigation button to scroll to `Page 0`.
 * @param onDismiss Callback invoked when the user taps the close button to dismiss the coachmark.
 * @param modifier Optional [Modifier] applied to the outer [Surface].
 */
@Composable
fun StopTrackingCoachmarkBanner(
    onShowControlTab: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .wrapContentHeight()
            .heightIn(max = 160.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("stop_tracking_coachmark_banner"),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        tonalElevation = 0.dp,
        shadowElevation = 4.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 4.dp, end = 4.dp, bottom = 0.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.coachmark_stop_tracking_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 4.dp)
                        .testTag("stop_tracking_coachmark_hint_text")
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag("stop_tracking_coachmark_dismiss_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.coachmark_stop_tracking_dismiss),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 4.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onShowControlTab,
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag("stop_tracking_coachmark_show_tab_button"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.primary
                    )
                ) {
                    Text(
                        text = stringResource(R.string.coachmark_stop_tracking_show_tab),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("stop_tracking_coachmark_show_tab_text")
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun StopTrackingCoachmarkBannerLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        StopTrackingCoachmarkBanner(onShowControlTab = {}, onDismiss = {})
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun StopTrackingCoachmarkBannerAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        StopTrackingCoachmarkBanner(onShowControlTab = {}, onDismiss = {})
    }
}
