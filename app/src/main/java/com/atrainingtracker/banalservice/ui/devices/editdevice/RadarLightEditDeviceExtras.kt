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

package com.atrainingtracker.banalservice.ui.devices.editdevice

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.radar.RadarHardwareCapability
import com.atrainingtracker.banalservice.devices.radar.RadarHardwareCapabilityStore
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

/**
 * Capability gate deciding whether RearVue 820 hardware threat-flash controls should be rendered
 * inside `EditDeviceDialog` (`REQ-CON-077.4`, `ATT-10606`).
 *
 * Strictly requires `Protocol.BLUETOOTH_LE`, non-StVZO hardware, and either live `6a4e2f11`
 * support (online), cached MAC capability (offline), or an uncached non-StVZO RearVue persisted
 * name (covering truncated BLE advertisement names such as `"RearVue8"`).
 */
internal fun shouldShowHardwareThreatFlashControls(
    protocol: Protocol,
    isConnected: Boolean,
    liveSupportsHardwareThreatFlash: Boolean,
    isStvzo: Boolean,
    persistedDeviceName: String?,
    cachedCapability: RadarHardwareCapability?
): Boolean = when {
    protocol != Protocol.BLUETOOTH_LE || isStvzo -> false
    isConnected -> liveSupportsHardwareThreatFlash
    cachedCapability != null -> cachedCapability.supportsHardwareThreatFlash
    else -> RadarHardwareCapabilityStore.isLikelyNonStvzoRearVueName(persistedDeviceName)
}

/** Tonal offline status hint banner for [RadarLightControlSectionContent] (`REQ-CON-048`). */
@Composable
internal fun RadarLightOfflineHintBanner() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("RadarLightOfflineHint"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Info,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = stringResource(R.string.radar_light_offline_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * Compact explanatory card placed below `RadarLightModeGrid` in `EditDeviceDialog` describing
 * Smart Auto day vs. night/dusk/tunnel escalation and anti-glare behavior (`REQ-CON-077.4`).
 */
@Composable
internal fun RadarLightAutomationInfoCard(
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("RadarLightAutomationInfoCard"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(R.string.radar_light_auto_info_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = stringResource(R.string.radar_light_auto_info_day),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = stringResource(R.string.radar_light_auto_info_night),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * RearVue 820 hardware threat-flash policy card exposing three per-category switches
 * (`Off (Radar Only)`, `Smart Auto`, `Fixed Modes`) staged in `EditDeviceViewModel`
 * (`REQ-CON-077.2`, `REQ-CON-077.4`, `ATT-10606`).
 */
@Composable
internal fun RadarHardwareThreatFlashCard(
    inOff: Boolean,
    inAuto: Boolean,
    inFixed: Boolean,
    onInOffChanged: (Boolean) -> Unit,
    onInAutoChanged: (Boolean) -> Unit,
    onInFixedChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("RadarHardwareThreatFlashSection"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.radar_light_threat_flash_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(R.string.radar_light_threat_flash_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            AttFusedToggleRow(
                title = stringResource(R.string.radar_light_threat_flash_off),
                checked = inOff,
                enabled = true,
                disabledHint = "",
                onCheckedChange = onInOffChanged,
                switchTestTag = "RadarThreatFlashSwitch_OFF",
                showDisabledHint = false
            )
            AttFusedToggleRow(
                title = stringResource(R.string.radar_light_threat_flash_auto),
                checked = inAuto,
                enabled = true,
                disabledHint = "",
                onCheckedChange = onInAutoChanged,
                switchTestTag = "RadarThreatFlashSwitch_AUTO",
                showDisabledHint = false
            )
            AttFusedToggleRow(
                title = stringResource(R.string.radar_light_threat_flash_fixed),
                checked = inFixed,
                enabled = true,
                disabledHint = "",
                onCheckedChange = onInFixedChanged,
                switchTestTag = "RadarThreatFlashSwitch_FIXED",
                showDisabledHint = false
            )
        }
    }
}

@Preview(name = "RadarLightEditDeviceExtras - Light", showBackground = true)
@Composable
private fun RadarLightEditDeviceExtrasPreviewLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                RadarLightAutomationInfoCard()
                RadarHardwareThreatFlashCard(false, false, true, {}, {}, {})
            }
        }
    }
}

@Preview(name = "RadarLightEditDeviceExtras - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun RadarLightEditDeviceExtrasPreviewDark() {
    ATrainingTrackerTheme(darkTheme = true) {
        Surface {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                RadarLightAutomationInfoCard()
                RadarHardwareThreatFlashCard(false, true, true, {}, {}, {})
            }
        }
    }
}

@Preview(name = "RadarLightEditDeviceExtras - StVZO Info Only", showBackground = true)
@Composable
private fun RadarLightEditDeviceExtrasPreviewStvzo() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface { Column(Modifier.padding(16.dp)) { RadarLightAutomationInfoCard() } }
    }
}
