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

import android.content.Context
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
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.AttFusedAltitudePreferences
import com.atrainingtracker.banalservice.devices.AttFusedPreferences
import com.atrainingtracker.banalservice.devices.DeviceType

private const val EDUCATION_SURFACE_ALPHA = 0.5f
private const val DIVIDER_PRIMARY_ALPHA = 0.6f
private const val DIVIDER_ROW_ALPHA = 0.4f
private const val DISABLED_TITLE_ALPHA = 0.38f
private const val DISABLED_SUBTITLE_ALPHA = 0.5f
private const val HINT_SURFACE_ALPHA = 0.6f
private const val SUBORDINATE_SWITCH_SCALE = 0.85f

/**
 * Splits a localized toggle label of the form `"Primary Title (Detail)"` (supporting both ASCII
 * and full-width parentheses) into a concise title and secondary subtitle so long compound labels
 * never crowd or collide with the trailing Material 3 [Switch] (`ATT-8112`).
 */
internal fun splitToggleTitleAndSubtitle(rawLabel: String): Pair<String, String?> {
    val trimmed = rawLabel.trim()
    val closeChar = when {
        trimmed.endsWith(")") -> ')'
        trimmed.endsWith("）") -> '）'
        else -> return trimmed to null
    }
    val openChar = if (closeChar == ')') '(' else '（'
    val openIdx = trimmed.lastIndexOf(openChar)
    if (openIdx <= 0) return trimmed to null
    val main = trimmed.substring(0, openIdx).trim()
    val detail = trimmed.substring(openIdx + 1, trimmed.length - 1).trim()
    return if (main.isNotEmpty() && detail.isNotEmpty()) main to detail else trimmed to null
}

/**
 * Direct hardware and runtime-permission availability snapshot for the unified `DeviceType.ATT_FUSED`
 * configuration UI (`REQ-FIL-066.3`, `ATT-9861`). Evaluates `Sensor.TYPE_PRESSURE` and
 * `ACCESS_FINE_LOCATION` directly without requiring legacy Barometer/DEM virtual devices to be paired.
 */
internal data class AttFusedHardwareAvailability(
    val gnssAvailable: Boolean,
    val wheelAvailable: Boolean,
    val gyroAvailable: Boolean,
    val autoCalibAvailable: Boolean,
    val baroAvailable: Boolean,
    val demAvailable: Boolean,
    val gpsAvailable: Boolean,
    val speedAvailable: Boolean
) {
    companion object {
        fun resolve(context: Context): AttFusedHardwareAvailability = AttFusedHardwareAvailability(
            gnssAvailable = AttFusedPreferences.isGnssAvailable(context),
            wheelAvailable = AttFusedPreferences.isWheelAvailable(context),
            gyroAvailable = AttFusedPreferences.isGyroAvailable(context),
            autoCalibAvailable = AttFusedPreferences.isAutoCalibAvailable(context),
            baroAvailable = AttFusedAltitudePreferences.isDirectBarometerAvailable(context),
            demAvailable = AttFusedAltitudePreferences.isDirectDemAvailable(context),
            gpsAvailable = AttFusedAltitudePreferences.isDirectGpsAvailable(context),
            speedAvailable = AttFusedAltitudePreferences.isSpeedAvailable(context)
        )
    }
}

/**
 * Display model for a single guarded child source toggle inside [AttFusedSourcesCard]
 * (`ATT-8112`, `ATT-9861`, `REQ-FIL-066.2`).
 */
internal data class AttFusedSourceToggleItem(
    val title: String,
    val subtitle: String? = null,
    val checked: Boolean,
    val enabled: Boolean,
    val showDisabledHint: Boolean = !enabled,
    val disabledHint: String,
    val switchTestTag: String? = null,
    val onCheckedChange: (Boolean) -> Unit
)

/**
 * Stateless M3 card rendering the **Position & Speed Fusion** section with its master toggle
 * (`isPositionFusionEnabled`) and 4 guarded child source toggles (`REQ-FIL-066.2`, `ATT-9861`).
 */
@Composable
internal fun AttFusedOdometrySourcesCard(
    draft: AttFusedDraftConfig,
    gnssAvailable: Boolean,
    wheelAvailable: Boolean,
    gyroAvailable: Boolean,
    autoCalibAvailable: Boolean,
    onGnssChanged: (Boolean) -> Unit,
    onWheelChanged: (Boolean) -> Unit,
    onGyroChanged: (Boolean) -> Unit,
    onAutoCalibChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onPositionFusionChanged: (Boolean) -> Unit = {}
) {
    val masterOn = draft.positionFusionEnabled
    val items = listOf(
        AttFusedSourceToggleItem(
            title = stringResource(R.string.device_att_fused_toggle_gnss),
            checked = draft.gnssEnabled,
            enabled = masterOn && gnssAvailable,
            showDisabledHint = masterOn && !gnssAvailable,
            disabledHint = stringResource(R.string.device_att_fused_toggle_gnss_hint_disabled),
            switchTestTag = "att_fused_odo_switch_gnss",
            onCheckedChange = onGnssChanged
        ),
        AttFusedSourceToggleItem(
            title = stringResource(R.string.device_att_fused_toggle_wheel),
            checked = draft.wheelEnabled,
            enabled = masterOn && wheelAvailable,
            showDisabledHint = masterOn && !wheelAvailable,
            disabledHint = stringResource(R.string.device_att_fused_toggle_wheel_hint_disabled),
            switchTestTag = "att_fused_odo_switch_wheel",
            onCheckedChange = onWheelChanged
        ),
        AttFusedSourceToggleItem(
            title = stringResource(R.string.device_att_fused_toggle_gyro),
            checked = draft.gyroEnabled,
            enabled = masterOn && gyroAvailable,
            showDisabledHint = masterOn && !gyroAvailable,
            disabledHint = stringResource(R.string.device_att_fused_toggle_gyro_hint_disabled),
            switchTestTag = "att_fused_odo_switch_gyro",
            onCheckedChange = onGyroChanged
        ),
        AttFusedSourceToggleItem(
            title = stringResource(R.string.device_att_fused_toggle_autocalib),
            checked = draft.autoCalibEnabled,
            enabled = masterOn && autoCalibAvailable,
            showDisabledHint = masterOn && !autoCalibAvailable,
            disabledHint = stringResource(R.string.device_att_fused_toggle_autocalib_hint_disabled),
            switchTestTag = "att_fused_odo_switch_autocalib",
            onCheckedChange = onAutoCalibChanged
        )
    )
    AttFusedSourcesCard(
        title = stringResource(R.string.device_att_fused_section_position_title),
        icon = Icons.Default.MyLocation,
        masterChecked = masterOn,
        masterSwitchTestTag = "att_fused_master_position",
        onMasterCheckedChange = onPositionFusionChanged,
        items = items,
        modifier = modifier.testTag("att_fused_odometry_sources_card")
    )
}

/**
 * Stateless M3 card rendering the **Altitude & Slope Fusion** section with its master toggle
 * (`isAltitudeFusionEnabled`) and 4 direct hardware/permission-guarded child source toggles
 * (`REQ-FIL-066.2`, `REQ-FIL-066.3`, `ATT-9861`).
 */
@Composable
internal fun AttFusedAltitudeSourcesCard(
    draft: AttFusedAltitudeDraftConfig,
    baroAvailable: Boolean,
    demAvailable: Boolean,
    gpsAvailable: Boolean,
    speedAvailable: Boolean,
    onBaroChanged: (Boolean) -> Unit,
    onDemChanged: (Boolean) -> Unit,
    onGpsChanged: (Boolean) -> Unit,
    onSpeedChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onAltitudeFusionChanged: (Boolean) -> Unit = {}
) {
    val masterOn = draft.altitudeFusionEnabled
    val (baroTitle, baroSub) = splitToggleTitleAndSubtitle(stringResource(R.string.device_att_fused_alt_toggle_baro))
    val (demTitle, demSub) = splitToggleTitleAndSubtitle(stringResource(R.string.device_att_fused_alt_toggle_dem))
    val (gpsTitle, gpsSub) = splitToggleTitleAndSubtitle(stringResource(R.string.device_att_fused_alt_toggle_gps))
    val (speedTitle, speedSub) = splitToggleTitleAndSubtitle(
        stringResource(R.string.device_att_fused_alt_toggle_speed)
    )

    val items = listOf(
        AttFusedSourceToggleItem(
            title = baroTitle,
            subtitle = baroSub,
            checked = draft.barometerEnabled,
            enabled = masterOn && baroAvailable,
            showDisabledHint = masterOn && !baroAvailable,
            disabledHint = stringResource(R.string.device_att_fused_alt_toggle_baro_hint_disabled),
            switchTestTag = "att_fused_alt_switch_baro",
            onCheckedChange = onBaroChanged
        ),
        AttFusedSourceToggleItem(
            title = demTitle,
            subtitle = demSub,
            checked = draft.demEnabled,
            enabled = masterOn && demAvailable,
            showDisabledHint = masterOn && !demAvailable,
            disabledHint = stringResource(R.string.device_att_fused_alt_toggle_dem_hint_disabled),
            switchTestTag = "att_fused_alt_switch_dem",
            onCheckedChange = onDemChanged
        ),
        AttFusedSourceToggleItem(
            title = gpsTitle,
            subtitle = gpsSub,
            checked = draft.gpsEnabled,
            enabled = masterOn && gpsAvailable,
            showDisabledHint = masterOn && !gpsAvailable,
            disabledHint = stringResource(R.string.device_att_fused_alt_toggle_gps_hint_disabled),
            switchTestTag = "att_fused_alt_switch_gps",
            onCheckedChange = onGpsChanged
        ),
        AttFusedSourceToggleItem(
            title = speedTitle,
            subtitle = speedSub,
            checked = draft.speedEnabled,
            enabled = masterOn && speedAvailable,
            showDisabledHint = masterOn && !speedAvailable,
            disabledHint = stringResource(R.string.device_att_fused_alt_toggle_speed_hint_disabled),
            switchTestTag = "att_fused_alt_switch_speed",
            onCheckedChange = onSpeedChanged
        )
    )
    AttFusedSourcesCard(
        title = stringResource(R.string.device_att_fused_section_altitude_title),
        icon = Icons.Default.Terrain,
        masterChecked = masterOn,
        masterSwitchTestTag = "att_fused_master_altitude",
        onMasterCheckedChange = onAltitudeFusionChanged,
        items = items,
        modifier = modifier.testTag("att_fused_altitude_sources_card")
    )
}

@Composable
internal fun AttFusedEducationCard(
    howItWorksText: String,
    prosConsText: String,
    modifier: Modifier = Modifier
) {
    OutlinedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = EDUCATION_SURFACE_ALPHA)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = stringResource(R.string.device_altitude_explanation_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            EducationSubBlock(
                header = stringResource(R.string.device_altitude_how_it_works_header),
                body = howItWorksText
            )
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = DIVIDER_PRIMARY_ALPHA)
            )
            EducationSubBlock(
                header = stringResource(R.string.device_altitude_pros_cons_header),
                body = prosConsText
            )
        }
    }
}

@Composable
private fun EducationSubBlock(header: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = header,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AttFusedSourcesCard(
    title: String,
    icon: ImageVector,
    masterChecked: Boolean,
    masterSwitchTestTag: String,
    onMasterCheckedChange: (Boolean) -> Unit,
    items: List<AttFusedSourceToggleItem>,
    modifier: Modifier = Modifier
) {
    OutlinedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = if (masterChecked) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = masterChecked,
                    onCheckedChange = onMasterCheckedChange,
                    modifier = Modifier.testTag(masterSwitchTestTag)
                )
            }

            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = DIVIDER_PRIMARY_ALPHA)
            )

            if (!masterChecked) {
                AttFusedHintBanner(
                    text = stringResource(R.string.device_att_fused_section_disabled_hint),
                    modifier = Modifier.testTag("${masterSwitchTestTag}_disabled_hint")
                )
            }

            items.forEachIndexed { index, item ->
                AttFusedToggleRow(
                    title = item.title,
                    subtitle = item.subtitle,
                    checked = item.checked,
                    enabled = item.enabled,
                    showDisabledHint = item.showDisabledHint,
                    disabledHint = item.disabledHint,
                    switchTestTag = item.switchTestTag,
                    onCheckedChange = item.onCheckedChange
                )
                if (index < items.lastIndex) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = DIVIDER_ROW_ALPHA)
                    )
                }
            }
        }
    }
}

/**
 * Reusable guarded child toggle row with two-tier typography (title + optional subtitle),
 * guaranteed `12.dp` spacing before the trailing subordinate Material 3 [Switch], and an optional
 * tonal prerequisite hint banner when [showDisabledHint] is `true` (`ATT-8112`, `ATT-9861`).
 */
@Composable
internal fun AttFusedToggleRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    disabledHint: String,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    switchTestTag: String? = null,
    showDisabledHint: Boolean = !enabled
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (enabled) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = DISABLED_TITLE_ALPHA)
                    }
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (enabled) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = DISABLED_SUBTITLE_ALPHA)
                        }
                    )
                }
            }
            Switch(
                checked = checked && enabled,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
                modifier = Modifier
                    .scale(SUBORDINATE_SWITCH_SCALE)
                    .then(if (switchTestTag != null) Modifier.testTag(switchTestTag) else Modifier)
            )
        }
        if (showDisabledHint) {
            AttFusedHintBanner(text = disabledHint)
        }
    }
}

@Composable
private fun AttFusedHintBanner(
    text: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = HINT_SURFACE_ALPHA))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Info,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * Returns `true` exclusively for ATT-Fused sensors that benefit from post-workout Extended
 * Rauch-Tung-Striebel (`ERTS`) smoothing (`REQ-FIL-017.5`, `ATT-8113`, `ATT-9861`).
 */
internal fun shouldShowPostWorkoutErtsToggle(deviceType: DeviceType): Boolean =
    deviceType.canonical() == DeviceType.ATT_FUSED

/**
 * Stateful section binding the Post-Workout ERTS smoothing switch to [EditDeviceViewModel]
 * draft/persisted state backed by `TuningPreferencesDataStore.KEY_POST_WORKOUT_ERTS_SMOOTHING`
 * (`REQ-FIL-017.5`, `REQ-UI-2799.2`, `ATT-8113`).
 */
@Composable
internal fun PostWorkoutErtsSmoothingSection(
    viewModel: EditDeviceViewModel,
    modifier: Modifier = Modifier
) {
    val persistedEnabled by viewModel.postWorkoutErtsPersisted.collectAsStateWithLifecycle()
    val draftEnabled by viewModel.postWorkoutErtsDraft.collectAsStateWithLifecycle()
    val effectiveEnabled = draftEnabled ?: persistedEnabled

    PostWorkoutErtsSmoothingCard(
        checked = effectiveEnabled,
        onCheckedChange = viewModel::onPostWorkoutErtsSmoothingChanged,
        modifier = modifier
    )
}

/**
 * Stateless Material 3 card exposing the global Post-Workout ERTS smoothing toggle inside
 * [EditDeviceDialog] for ATT Fused sensors, matching the shared preference in
 * `SensorsGpsFilterSection` (`REQ-FIL-017.5`, `ATT-8113`).
 */
@Composable
internal fun PostWorkoutErtsSmoothingCard(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("edit_device_post_workout_erts_card"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surface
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
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.tuning_post_workout_erts_smoothing_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                    modifier = Modifier.testTag("edit_device_post_workout_erts_switch")
                )
            }
            Text(
                text = stringResource(R.string.tuning_post_workout_erts_smoothing_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
