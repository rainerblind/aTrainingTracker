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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.banalservice.ui.devices.editdevice

import android.content.Context
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineGattCoordinator
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha

/** Returns true if [data] identifies a BLE Polar H10 chest strap (`REQ-CON-049.4`). */
@JvmOverloads
fun isPolarH10Device(data: DeviceUiData, context: Context? = null, macAddress: String? = null): Boolean =
    data.protocol == Protocol.BLUETOOTH_LE &&
        PolarOfflineGattCoordinator.isPolarH10Device(context, data.deviceName, data.manufacturer, macAddress)

/** Returns true if [data] identifies a BLE Polar Verity Sense / OH1 optical HR sensor (`REQ-CON-049.4`). */
@JvmOverloads
fun isPolarVeritySenseDevice(data: DeviceUiData, context: Context? = null, macAddress: String? = null): Boolean =
    data.protocol == Protocol.BLUETOOTH_LE &&
        PolarOfflineGattCoordinator.isPolarVeritySenseDevice(context, data.deviceName, data.manufacturer, macAddress)

@Composable
internal fun PolarOfflineDeviceSection(
    data: DeviceUiData, persistedIdentity: DeviceUiData, viewModel: EditDeviceViewModel
) {
    if (data.protocol != Protocol.BLUETOOTH_LE || persistedIdentity.protocol != Protocol.BLUETOOTH_LE) return
    val polarMac = remember(persistedIdentity.id) {
        runCatching { viewModel.getBluetoothMacAddress(persistedIdentity.id) }.getOrNull()
    }
    PolarOfflineDeviceSectionContent(
        data = data, persistedIdentity = persistedIdentity, polarMac = polarMac,
        onOfflineRecordingChanged = viewModel::onPolarH10OfflineRecordingChanged,
        onLiveImuEnabledChanged = viewModel::onPolarLiveImuEnabledChanged,
        onPpiEnabledChanged = viewModel::onPolarPpiEnabledChanged
    )
}

/**
 * Stateless Polar backup, Verity Sense optical PPI, and live-IMU toggle section gated strictly on
 * `Protocol.BLUETOOTH_LE` and [persistedIdentity] (`REQ-CON-049.4`, `REQ-SET-155.5`).
 */
@Composable
internal fun PolarOfflineDeviceSectionContent(
    data: DeviceUiData,
    persistedIdentity: DeviceUiData,
    polarMac: String?,
    onOfflineRecordingChanged: (Boolean) -> Unit,
    onLiveImuEnabledChanged: (Boolean) -> Unit,
    onPpiEnabledChanged: (Boolean) -> Unit = {},
    isAndroid13PlusOverride: Boolean? = null
) {
    if (data.protocol != Protocol.BLUETOOTH_LE || persistedIdentity.protocol != Protocol.BLUETOOTH_LE) return
    val dialogContext = LocalContext.current
    val isH10 = isPolarH10Device(persistedIdentity, dialogContext, polarMac)
    val isVeritySense = !isH10 && isPolarVeritySenseDevice(persistedIdentity, dialogContext, polarMac)
    if (!isH10 && !isVeritySense) return

    val isAndroid13Plus = isAndroid13PlusOverride
        ?: (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PolarBackupRecordingCard(
            data.polarH10OfflineRecording, isVeritySense, isAndroid13Plus, onOfflineRecordingChanged
        )
        if (isVeritySense) {
            PolarOpticalPpiCard(data.polarPpiEnabled, isAndroid13Plus, onPpiEnabledChanged, showDisabledHint = false)
            PolarLiveImuCard(
                data.polarLiveImuEnabled, true, isAndroid13Plus, onLiveImuEnabledChanged, showDisabledHint = false
            )
            PolarVerityStreamingNoticeCard(isAndroid13Plus = isAndroid13Plus)
        } else {
            PolarLiveImuCard(data.polarLiveImuEnabled, false, isAndroid13Plus, onLiveImuEnabledChanged)
        }
    }
}

/** Polar H10 / Verity Sense internal backup recording toggle card (`REQ-SET-104`, `REQ-SET-108`). */
@Composable
fun PolarBackupRecordingCard(
    checked: Boolean,
    isVeritySense: Boolean,
    isAndroid13Plus: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val titleRes = if (isVeritySense) R.string.device_polar_verity_backup_recording_title
    else R.string.device_polar_h10_backup_recording_title
    val descRes = if (isVeritySense) R.string.device_polar_verity_backup_recording_desc
    else R.string.device_polar_h10_backup_recording_desc
    PolarFeatureToggleCard(
        titleRes = titleRes, descRes = descRes,
        disabledHintRes = R.string.device_polar_h10_backup_recording_requires_android_13,
        checked = checked, enabled = isAndroid13Plus, cardTestTag = "polar_backup_recording_card",
        switchTestTag = "polar_backup_recording_switch", onCheckedChange = onCheckedChange
    )
}

/** Verity Sense resting optical PPI toggle card rendered above [PolarLiveImuCard] (`REQ-SET-155.5`). */
@Composable
fun PolarOpticalPpiCard(
    checked: Boolean,
    isAndroid13Plus: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    showDisabledHint: Boolean = !isAndroid13Plus
) = PolarFeatureToggleCard(
    titleRes = R.string.device_polar_verity_optical_ppi_title, descRes = R.string.device_polar_verity_optical_ppi_desc,
    disabledHintRes = R.string.device_polar_live_imu_requires_android_13, checked = checked, enabled = isAndroid13Plus,
    cardTestTag = "polar_optical_ppi_card", switchTestTag = "polar_optical_ppi_switch",
    showDisabledHint = showDisabledHint, onCheckedChange = onCheckedChange
)

/** Polar H10 / Verity Sense live PMD IMU streaming opt-in toggle card (`REQ-SET-112.1`, `REQ-SET-155.5`). */
@Composable
fun PolarLiveImuCard(
    checked: Boolean,
    isVeritySense: Boolean,
    isAndroid13Plus: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    showDisabledHint: Boolean = !isAndroid13Plus
) = PolarFeatureToggleCard(
    titleRes = R.string.device_polar_live_imu_title,
    descRes = if (isVeritySense) R.string.device_polar_verity_live_imu_desc
    else R.string.device_polar_h10_live_imu_desc,
    disabledHintRes = R.string.device_polar_live_imu_requires_android_13, checked = checked, enabled = isAndroid13Plus,
    cardTestTag = "polar_live_imu_card", switchTestTag = "polar_live_imu_switch",
    showDisabledHint = showDisabledHint, onCheckedChange = onCheckedChange
)

/** Single notice shared by [PolarOpticalPpiCard] and [PolarLiveImuCard] (`REQ-SET-155.5`). */
@Composable
internal fun PolarVerityStreamingNoticeCard(isAndroid13Plus: Boolean, modifier: Modifier = Modifier) {
    val textRes = if (isAndroid13Plus) R.string.device_polar_verity_streaming_notice
    else R.string.device_polar_live_imu_requires_android_13
    val cs = MaterialTheme.colorScheme
    Card(
        modifier = modifier.fillMaxWidth().testTag("polar_verity_streaming_notice"),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = cs.surfaceVariant.copy(alpha = 0.6f)),
        border = BorderStroke(1.dp, cs.outlineVariant)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Default.Info, null, Modifier.padding(top = 2.dp).size(16.dp), tint = cs.onSurfaceVariant)
            Text(
                stringResource(textRes), style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant, modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun PolarFeatureToggleCard(
    titleRes: Int, descRes: Int, disabledHintRes: Int, checked: Boolean, enabled: Boolean,
    cardTestTag: String, switchTestTag: String, onCheckedChange: (Boolean) -> Unit, showDisabledHint: Boolean = !enabled
) {
    val cs = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth().testTag(cardTestTag),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = cs.surfaceVariant.copy(alpha = 0.5f)),
        border = BorderStroke(1.dp, cs.outlineVariant)
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AttFusedToggleRow(
                title = stringResource(titleRes), checked = checked, enabled = enabled,
                disabledHint = stringResource(disabledHintRes), switchTestTag = switchTestTag,
                showDisabledHint = showDisabledHint, onCheckedChange = onCheckedChange
            )
            Text(
                stringResource(descRes), style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant.copy(alpha = TTAlpha.Medium)
            )
        }
    }
}

@Preview(name = "Verity Sense API 33+ Light & Legacy Dark", showBackground = true)
@Composable
private fun PolarVeritySectionPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface(modifier = Modifier.padding(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PolarOpticalPpiCard(true, isAndroid13Plus = true, onCheckedChange = {}, showDisabledHint = false)
                PolarLiveImuCard(false, true, isAndroid13Plus = true, onCheckedChange = {}, showDisabledHint = false)
                PolarVerityStreamingNoticeCard(isAndroid13Plus = true)
            }
        }
    }
}
