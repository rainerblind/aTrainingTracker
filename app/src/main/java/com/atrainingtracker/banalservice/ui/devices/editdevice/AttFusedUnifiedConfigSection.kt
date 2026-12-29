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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.AttFusedAltitudePreferences
import com.atrainingtracker.banalservice.devices.AttFusedPreferences
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

/**
 * Stateful unified two-section configuration UI for canonical `DeviceType.ATT_FUSED` inside
 * [EditDeviceDialog] (`REQ-FIL-066.2`, `REQ-FIL-066.3`, `ATT-9861`).
 *
 * Stages both horizontal (Position & Speed) and vertical (Altitude & Slope) master and sub-toggles
 * in [EditDeviceViewModel] draft state so Cancel writes nothing and Save persists both sections
 * atomically.
 */
@Composable
internal fun AttFusedUnifiedConfigSection(
    viewModel: EditDeviceViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val posDraftState by viewModel.attFusedDraft.collectAsStateWithLifecycle()
    val altDraftState by viewModel.attFusedAltitudeDraft.collectAsStateWithLifecycle()

    val effectivePosDraft = posDraftState ?: remember(context) {
        AttFusedDraftConfig(
            positionFusionEnabled = AttFusedPreferences.isPositionFusionEnabled(context),
            gnssEnabled = AttFusedPreferences.isGnssEnabled(context),
            wheelEnabled = AttFusedPreferences.isWheelEnabled(context),
            gyroEnabled = AttFusedPreferences.isGyroEnabled(context),
            autoCalibEnabled = AttFusedPreferences.isAutoCalibEnabled(context)
        )
    }
    val effectiveAltDraft = altDraftState ?: remember(context) {
        AttFusedAltitudeDraftConfig(
            altitudeFusionEnabled = AttFusedAltitudePreferences.isAltitudeFusionEnabled(context),
            barometerEnabled = AttFusedAltitudePreferences.isBarometerEnabled(context),
            demEnabled = AttFusedAltitudePreferences.isDemEnabled(context),
            gpsEnabled = AttFusedAltitudePreferences.isGpsEnabled(context),
            speedEnabled = AttFusedAltitudePreferences.isSpeedEnabled(context)
        )
    }
    val availability = remember(context) { AttFusedHardwareAvailability.resolve(context) }

    AttFusedUnifiedConfigContent(
        positionDraft = effectivePosDraft,
        altitudeDraft = effectiveAltDraft,
        availability = availability,
        onPositionDraftChanged = viewModel::onAttFusedConfigChanged,
        onAltitudeDraftChanged = viewModel::onAttFusedAltitudeConfigChanged,
        modifier = modifier
    )
}

/**
 * Stateless unified layout rendering one 3D sensor overview card followed by the
 * **Position & Speed Fusion** and **Altitude & Slope Fusion** cards (`REQ-FIL-066.2`, `ATT-9861`).
 */
@Composable
internal fun AttFusedUnifiedConfigContent(
    positionDraft: AttFusedDraftConfig,
    altitudeDraft: AttFusedAltitudeDraftConfig,
    availability: AttFusedHardwareAvailability,
    onPositionDraftChanged: ((AttFusedDraftConfig) -> AttFusedDraftConfig) -> Unit,
    onAltitudeDraftChanged: ((AttFusedAltitudeDraftConfig) -> AttFusedAltitudeDraftConfig) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.testTag("att_fused_unified_config_root"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AttFusedEducationCard(
            howItWorksText = stringResource(R.string.device_att_fused_how_it_works),
            prosConsText = stringResource(R.string.device_att_fused_pros_cons)
        )

        AttFusedOdometrySourcesCard(
            draft = positionDraft,
            gnssAvailable = availability.gnssAvailable,
            wheelAvailable = availability.wheelAvailable,
            gyroAvailable = availability.gyroAvailable,
            autoCalibAvailable = availability.autoCalibAvailable,
            onPositionFusionChanged = { enabled ->
                onPositionDraftChanged { it.copy(positionFusionEnabled = enabled) }
            },
            onGnssChanged = { enabled -> onPositionDraftChanged { it.copy(gnssEnabled = enabled) } },
            onWheelChanged = { enabled -> onPositionDraftChanged { it.copy(wheelEnabled = enabled) } },
            onGyroChanged = { enabled -> onPositionDraftChanged { it.copy(gyroEnabled = enabled) } },
            onAutoCalibChanged = { enabled -> onPositionDraftChanged { it.copy(autoCalibEnabled = enabled) } }
        )

        AttFusedAltitudeSourcesCard(
            draft = altitudeDraft,
            baroAvailable = availability.baroAvailable,
            demAvailable = availability.demAvailable,
            gpsAvailable = availability.gpsAvailable,
            speedAvailable = availability.speedAvailable,
            onAltitudeFusionChanged = { enabled ->
                onAltitudeDraftChanged { it.copy(altitudeFusionEnabled = enabled) }
            },
            onBaroChanged = { enabled -> onAltitudeDraftChanged { it.copy(barometerEnabled = enabled) } },
            onDemChanged = { enabled -> onAltitudeDraftChanged { it.copy(demEnabled = enabled) } },
            onGpsChanged = { enabled -> onAltitudeDraftChanged { it.copy(gpsEnabled = enabled) } },
            onSpeedChanged = { enabled -> onAltitudeDraftChanged { it.copy(speedEnabled = enabled) } }
        )
    }
}

@Composable
private fun AttFusedUnifiedPreviewFixture(
    positionEnabled: Boolean = true,
    altitudeEnabled: Boolean = true,
    baroAvailable: Boolean = true,
    demAvailable: Boolean = true
) {
    Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AttFusedUnifiedConfigContent(
            positionDraft = AttFusedDraftConfig(
                positionFusionEnabled = positionEnabled,
                gnssEnabled = true,
                wheelEnabled = false,
                gyroEnabled = true,
                autoCalibEnabled = false
            ),
            altitudeDraft = AttFusedAltitudeDraftConfig(
                altitudeFusionEnabled = altitudeEnabled,
                barometerEnabled = true,
                demEnabled = true,
                gpsEnabled = false,
                speedEnabled = true
            ),
            availability = AttFusedHardwareAvailability(
                gnssAvailable = true,
                wheelAvailable = false,
                gyroAvailable = true,
                autoCalibAvailable = false,
                baroAvailable = baroAvailable,
                demAvailable = demAvailable,
                gpsAvailable = demAvailable,
                speedAvailable = true
            ),
            onPositionDraftChanged = {},
            onAltitudeDraftChanged = {}
        )
        PostWorkoutErtsSmoothingCard(checked = true, onCheckedChange = {})
    }
}

@Preview(name = "ATT-Fused Unified Light (EN)", showBackground = true)
@Composable
private fun AttFusedUnifiedLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, amoled = false) {
        Surface { AttFusedUnifiedPreviewFixture() }
    }
}

@Preview(
    name = "ATT-Fused Unified Dark (EN)",
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true
)
@Composable
private fun AttFusedUnifiedDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = false) {
        Surface { AttFusedUnifiedPreviewFixture(baroAvailable = false) }
    }
}

@Preview(
    name = "ATT-Fused Unified AMOLED (EN)",
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true
)
@Composable
private fun AttFusedUnifiedAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface { AttFusedUnifiedPreviewFixture(positionEnabled = false, altitudeEnabled = true) }
    }
}

@Preview(
    name = "ATT-Fused Unified Light (DE 130%)",
    locale = "de",
    fontScale = 1.3f,
    showBackground = true
)
@Composable
private fun AttFusedUnifiedGermanStressPreview() {
    ATrainingTrackerTheme(darkTheme = false, amoled = false) {
        Surface { AttFusedUnifiedPreviewFixture(baroAvailable = false, demAvailable = false) }
    }
}

@Preview(
    name = "ATT-Fused Unified Dark (PL 130%)",
    locale = "pl",
    fontScale = 1.3f,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true
)
@Composable
private fun AttFusedUnifiedPolishStressPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = false) {
        Surface { AttFusedUnifiedPreviewFixture(positionEnabled = true, altitudeEnabled = false) }
    }
}
