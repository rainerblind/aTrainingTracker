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

package com.atrainingtracker.banalservice.ui.devices.radar

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.radar.RadarBluetoothBondingHelper
import com.atrainingtracker.banalservice.devices.radar.RadarStateRepository
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.DarkOnWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarning
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarningAction
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightOnWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightWarning
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningAction
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningBorder
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningContainer

private const val DARK_SURFACE_LUMINANCE_THRESHOLD = 0.5f

/**
 * Persistent, theme-matched, dismissible floating prompt alerting the cyclist when a V2-capable
 * BLE radar falls back to legacy V1 due to missing Android Bluetooth bonding (`REQ-CON-061.3`,
 * `ATT-9813`).
 *
 * Rendered independently from `SnackbarHostState` so persistent display never blocks urgent
 * transient alerts (such as critical low-battery warnings, Polar PMD alerts, or new-sensor
 * discovery toasts). Stays visible indefinitely until one of:
 * 1. The user explicitly taps the close (`×`) button.
 * 2. The user taps the Pair action button.
 * 3. Bonding completes (`BOND_BONDED`) or the radar disconnects.
 * 4. [isAllowedToShow] transitions to `false` (e.g. `READY -> TRACKING`/`PAUSED`).
 *
 * When [isAllowedToShow] starts `false` (`TRACKING`/`PAUSED`), the prompt remains hidden without
 * burning the repository session latch so it still appears once the ride finishes.
 */
@Composable
fun RadarV2BondingPromptOverlay(
    isAllowedToShow: Boolean,
    modifier: Modifier = Modifier,
    onPairAction: (Context, String?) -> Unit = { ctx, mac ->
        RadarBluetoothBondingHelper.requestBondOrOpenSettings(ctx, mac)
    }
) {
    val context = LocalContext.current
    val currentOnPairAction by rememberUpdatedState(onPairAction)
    val pendingPrompt by remember { RadarStateRepository.observePendingV2BondingPrompt() }
        .collectAsState(initial = RadarStateRepository.getPendingV2BondingPrompt())

    // Tracks whether this overlay actually showed the prompt while allowed, so READY -> TRACKING
    // consumes the session latch without burning it if the prompt was suppressed during TRACKING.
    var activeShownAddress by remember { mutableStateOf<String?>(null) }
    var hasBeenShownInAllowedState by remember { mutableStateOf(false) }

    val isVisible = isAllowedToShow && pendingPrompt.isRequired

    LaunchedEffect(isAllowedToShow, pendingPrompt) {
        when {
            isAllowedToShow && pendingPrompt.isRequired -> {
                hasBeenShownInAllowedState = true
                activeShownAddress = pendingPrompt.deviceAddress
            }
            !isAllowedToShow && hasBeenShownInAllowedState -> {
                RadarStateRepository.consumeV2BondingPromptIfPending(activeShownAddress)
                hasBeenShownInAllowedState = false
                activeShownAddress = null
            }
            !pendingPrompt.isRequired -> {
                hasBeenShownInAllowedState = false
                activeShownAddress = null
            }
        }
    }

    AnimatedVisibility(
        visible = isVisible,
        modifier = modifier,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 }
    ) {
        RadarV2BondingPromptBanner(
            onPairClick = {
                val targetAddress = pendingPrompt.deviceAddress
                hasBeenShownInAllowedState = false
                activeShownAddress = null
                if (RadarStateRepository.consumeV2BondingPromptIfPending(targetAddress)) {
                    currentOnPairAction(context, targetAddress)
                }
            },
            onDismissClick = {
                val targetAddress = pendingPrompt.deviceAddress
                hasBeenShownInAllowedState = false
                activeShownAddress = null
                RadarStateRepository.consumeV2BondingPromptIfPending(targetAddress)
            }
        )
    }
}

/**
 * Stateless, theme-matched Material 3 warning banner harmonized across Light, Dark, and AMOLED
 * themes using centralized WCAG 2.1 AAA warning tokens from `Color.kt` (`REQ-CON-061.3`,
 * `ATT-9813`).
 */
@Composable
internal fun RadarV2BondingPromptBanner(
    onPairClick: () -> Unit,
    onDismissClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < DARK_SURFACE_LUMINANCE_THRESHOLD
    val containerColor = if (isDark) DarkWarningContainer else LightWarningContainer
    val contentColor = if (isDark) DarkOnWarningContainer else LightOnWarningContainer
    val borderColor = if (isDark) DarkWarning else LightWarningBorder
    val iconColor = if (isDark) DarkWarning else LightWarning
    val buttonContainerColor = if (isDark) DarkWarningAction else LightWarningAction
    val buttonContentColor = if (isDark) DarkWarningContainer else LightWarningContainer

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .testTag("RadarV2BondingPromptBanner"),
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        contentColor = contentColor,
        tonalElevation = 0.dp,
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 6.dp, end = 4.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    imageVector = Icons.Default.Bluetooth,
                    contentDescription = null,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .size(20.dp),
                    tint = iconColor
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(top = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = stringResource(R.string.radar_v2_bonding_hint_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = contentColor
                    )
                    Text(
                        text = stringResource(R.string.radar_v2_bonding_snackbar_message),
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor
                    )
                }
                IconButton(
                    onClick = onDismissClick,
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag("RadarV2BondingPromptDismissButton")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.close),
                        tint = contentColor,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onPairClick,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 40.dp)
                        .testTag("RadarV2BondingPromptPairButton"),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = buttonContainerColor,
                        contentColor = buttonContentColor
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.Bluetooth,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.radar_v2_bonding_pair_action),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true, name = "Radar V2 Bonding Prompt Light")
@Composable
private fun RadarV2BondingPromptBannerLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.padding(vertical = 12.dp)) {
            RadarV2BondingPromptBanner(onPairClick = {}, onDismissClick = {})
        }
    }
}

@Preview(showBackground = true, name = "Radar V2 Bonding Prompt Dark")
@Composable
private fun RadarV2BondingPromptBannerDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.padding(vertical = 12.dp)) {
            RadarV2BondingPromptBanner(onPairClick = {}, onDismissClick = {})
        }
    }
}

@Preview(showBackground = true, name = "Radar V2 Bonding Prompt AMOLED")
@Composable
private fun RadarV2BondingPromptBannerAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.padding(vertical = 12.dp)) {
            RadarV2BondingPromptBanner(onPairClick = {}, onDismissClick = {})
        }
    }
}
