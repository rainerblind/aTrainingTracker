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
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.WarningAmber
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
import com.atrainingtracker.banalservice.devices.radar.RadarV2BondingPromptMode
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

private class LastVisiblePromptModeHolder(
    var mode: RadarV2BondingPromptMode = RadarV2BondingPromptMode.PAIR_REQUIRED
)

private data class BondingPromptPalette(
    val container: androidx.compose.ui.graphics.Color,
    val content: androidx.compose.ui.graphics.Color,
    val border: androidx.compose.ui.graphics.Color,
    val icon: androidx.compose.ui.graphics.Color,
    val buttonContainer: androidx.compose.ui.graphics.Color,
    val buttonContent: androidx.compose.ui.graphics.Color
)

private fun dismissPromptMode(mode: RadarV2BondingPromptMode, address: String?) {
    when (mode) {
        RadarV2BondingPromptMode.BONDING_FAILED -> RadarStateRepository.dismissV2BondingFailure(address)
        RadarV2BondingPromptMode.PAIR_REQUIRED -> RadarStateRepository.consumeV2BondingPromptIfPending(address)
        RadarV2BondingPromptMode.NONE -> Unit
    }
}

@Composable
private fun resolveBondingPromptPalette(isFailure: Boolean): BondingPromptPalette {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < DARK_SURFACE_LUMINANCE_THRESHOLD
    return when {
        isFailure -> BondingPromptPalette(
            MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer,
            MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.error,
            MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError
        )
        isDark -> BondingPromptPalette(
            DarkWarningContainer, DarkOnWarningContainer, DarkWarning,
            DarkWarning, DarkWarningAction, DarkWarningContainer
        )
        else -> BondingPromptPalette(
            LightWarningContainer, LightOnWarningContainer, LightWarningBorder,
            LightWarning, LightWarningAction, LightWarningContainer
        )
    }
}

private class PromptShownTracker {
    var hasBeenShown: Boolean = false
    var address: String? = null
    var mode: RadarV2BondingPromptMode = RadarV2BondingPromptMode.NONE
    fun reset() { hasBeenShown = false; address = null; mode = RadarV2BondingPromptMode.NONE }
    fun sync(isAllowedToShow: Boolean, prompt: com.atrainingtracker.banalservice.devices.radar.RadarV2BondingStatus) {
        when {
            isAllowedToShow && prompt.promptMode != RadarV2BondingPromptMode.NONE -> {
                hasBeenShown = true; address = prompt.deviceAddress; mode = prompt.promptMode
            }
            !isAllowedToShow && hasBeenShown -> { dismissPromptMode(mode, address); reset() }
            prompt.promptMode == RadarV2BondingPromptMode.NONE -> reset()
        }
    }
}

/**
 * Persistent, theme-matched, dismissible floating overlay alerting the cyclist when a V2-capable
 * BLE radar falls back to legacy V1 (`PAIR_REQUIRED`) or fails bonding (`BONDING_FAILED`)
 * (`REQ-CON-061.3`, `ATT-9813`, `ATT-10687`).
 */
@Composable
fun RadarV2BondingPromptOverlay(
    isAllowedToShow: Boolean,
    modifier: Modifier = Modifier,
    onPairAction: (Context, String?) -> Unit = { ctx, mac ->
        RadarBluetoothBondingHelper.requestBondOrOpenSettings(ctx, mac)
    },
    onOpenSettingsAction: (Context) -> Unit = { ctx ->
        RadarBluetoothBondingHelper.openBluetoothSettings(ctx)
    }
) {
    val context = LocalContext.current
    val currentOnPairAction by rememberUpdatedState(onPairAction)
    val currentOnOpenSettingsAction by rememberUpdatedState(onOpenSettingsAction)
    val pendingPrompt by remember { RadarStateRepository.observePendingV2BondingPrompt() }
        .collectAsState(initial = RadarStateRepository.getPendingV2BondingPrompt())
    val shownTracker = remember { PromptShownTracker() }
    val lastVisibleMode = remember { LastVisiblePromptModeHolder() }
    if (pendingPrompt.promptMode != RadarV2BondingPromptMode.NONE) lastVisibleMode.mode = pendingPrompt.promptMode
    val bannerMode = pendingPrompt.promptMode
        .takeIf { it != RadarV2BondingPromptMode.NONE } ?: lastVisibleMode.mode
    val isVisible = isAllowedToShow && pendingPrompt.promptMode != RadarV2BondingPromptMode.NONE

    LaunchedEffect(isAllowedToShow, pendingPrompt) { shownTracker.sync(isAllowedToShow, pendingPrompt) }

    AnimatedVisibility(
        visible = isVisible,
        modifier = modifier,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 }
    ) {
        RadarV2BondingPromptBanner(
            promptMode = bannerMode,
            onPairClick = {
                val target = pendingPrompt.deviceAddress
                shownTracker.reset()
                if (RadarStateRepository.consumeV2BondingPromptIfPending(target)) currentOnPairAction(context, target)
            },
            onOpenSettingsClick = {
                val target = pendingPrompt.deviceAddress
                shownTracker.reset()
                if (RadarStateRepository.dismissV2BondingFailure(target)) currentOnOpenSettingsAction(context)
            },
            onDismissClick = {
                val target = pendingPrompt.deviceAddress
                val currentMode = pendingPrompt.promptMode
                shownTracker.reset()
                dismissPromptMode(currentMode, target)
            }
        )
    }
}

/**
 * Stateless, theme-matched Material 3 warning/error banner harmonized across Light, Dark, and
 * AMOLED themes (`REQ-CON-061.3`, `ATT-9813`, `ATT-10687`).
 */
@Composable
internal fun RadarV2BondingPromptBanner(
    onPairClick: () -> Unit,
    onDismissClick: () -> Unit,
    modifier: Modifier = Modifier,
    promptMode: RadarV2BondingPromptMode = RadarV2BondingPromptMode.PAIR_REQUIRED,
    onOpenSettingsClick: () -> Unit = {}
) {
    val isFailure = promptMode == RadarV2BondingPromptMode.BONDING_FAILED
    val palette = resolveBondingPromptPalette(isFailure)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .testTag("RadarV2BondingPromptBanner"),
        shape = RoundedCornerShape(12.dp),
        color = palette.container,
        contentColor = palette.content,
        tonalElevation = 0.dp,
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 6.dp, end = 4.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RadarV2BondingPromptHeaderRow(isFailure, palette, onDismissClick)
            RadarV2BondingPromptActionRow(isFailure, palette, onPairClick, onOpenSettingsClick)
        }
    }
}

@Composable
private fun RadarV2BondingPromptHeaderRow(
    isFailure: Boolean,
    palette: BondingPromptPalette,
    onDismissClick: () -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Icon(
            imageVector = if (isFailure) Icons.Default.WarningAmber else Icons.Default.Bluetooth,
            contentDescription = null,
            modifier = Modifier.padding(top = 8.dp).size(20.dp),
            tint = palette.icon
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(
            modifier = Modifier.weight(1f).padding(top = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = stringResource(
                    if (isFailure) R.string.radar_v2_bonding_failed_title else R.string.radar_v2_bonding_hint_title
                ),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = palette.content
            )
            Text(
                text = stringResource(
                    if (isFailure) R.string.radar_v2_bonding_failed_message
                    else R.string.radar_v2_bonding_snackbar_message
                ),
                style = MaterialTheme.typography.bodySmall,
                color = palette.content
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
                tint = palette.content,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun RadarV2BondingPromptActionRow(
    isFailure: Boolean,
    palette: BondingPromptPalette,
    onPairClick: () -> Unit,
    onOpenSettingsClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(end = 8.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Button(
            onClick = if (isFailure) onOpenSettingsClick else onPairClick,
            modifier = Modifier
                .defaultMinSize(minHeight = 40.dp)
                .testTag(
                    if (isFailure) "RadarV2BondingPromptSettingsButton" else "RadarV2BondingPromptPairButton"
                ),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = palette.buttonContainer,
                contentColor = palette.buttonContent
            )
        ) {
            Icon(
                imageVector = if (isFailure) Icons.Default.Settings else Icons.Default.Bluetooth,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(
                    if (isFailure) R.string.radar_v2_bonding_open_settings_action
                    else R.string.radar_v2_bonding_pair_action
                ),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Preview(showBackground = true, name = "Radar V2 Bonding Prompt Light")
@Composable
private fun RadarV2BondingPromptBannerLightPreview() = ATrainingTrackerTheme(darkTheme = false) {
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.padding(vertical = 12.dp)) {
        RadarV2BondingPromptBanner(onPairClick = {}, onDismissClick = {})
    }
}

@Preview(showBackground = true, name = "Radar V2 Bonding Prompt Dark")
@Composable
private fun RadarV2BondingPromptBannerDarkPreview() = ATrainingTrackerTheme(darkTheme = true) {
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.padding(vertical = 12.dp)) {
        RadarV2BondingPromptBanner(onPairClick = {}, onDismissClick = {})
    }
}

@Preview(showBackground = true, name = "Radar V2 Bonding Prompt AMOLED")
@Composable
private fun RadarV2BondingPromptBannerAmoledPreview() = ATrainingTrackerTheme(darkTheme = true, amoled = true) {
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.padding(vertical = 12.dp)) {
        RadarV2BondingPromptBanner(onPairClick = {}, onDismissClick = {})
    }
}

@Preview(showBackground = true, name = "Radar V2 Bonding Failed Light")
@Composable
private fun RadarV2BondingFailedBannerLightPreview() = ATrainingTrackerTheme(darkTheme = false) {
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.padding(vertical = 12.dp)) {
        RadarV2BondingPromptBanner(
            promptMode = RadarV2BondingPromptMode.BONDING_FAILED,
            onPairClick = {},
            onOpenSettingsClick = {},
            onDismissClick = {}
        )
    }
}

@Preview(showBackground = true, name = "Radar V2 Bonding Failed Dark")
@Composable
private fun RadarV2BondingFailedBannerDarkPreview() = ATrainingTrackerTheme(darkTheme = true) {
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.padding(vertical = 12.dp)) {
        RadarV2BondingPromptBanner(
            promptMode = RadarV2BondingPromptMode.BONDING_FAILED,
            onPairClick = {},
            onOpenSettingsClick = {},
            onDismissClick = {}
        )
    }
}
