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

package com.atrainingtracker.trainingtracker.ui.settings.radar

import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AssistChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.audio.radar.RadarAlertManager
import com.atrainingtracker.trainingtracker.audio.radar.RadarAudioPreviewType
import com.atrainingtracker.trainingtracker.settings.RadarAudioAlertMode
import com.atrainingtracker.trainingtracker.settings.RadarAudioRoute
import com.atrainingtracker.trainingtracker.settings.RadarEdgeSide
import com.atrainingtracker.trainingtracker.settings.RadarOverlayMode
import com.atrainingtracker.trainingtracker.settings.RadarSmartOverlayVehicleStyle
import com.atrainingtracker.trainingtracker.settings.RadarTrafficOrientation
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.ui.settings.tuning.SubordinateTuningToggleItem
import com.atrainingtracker.trainingtracker.ui.settings.tuning.TuningSegmentedButtonRow
import com.atrainingtracker.trainingtracker.ui.settings.tuning.TuningSliderItem
import com.atrainingtracker.trainingtracker.ui.settings.tuning.TuningToggleItem
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

internal const val RADAR_ADVANCED_AUDIO_HEADER_TAG = "RadarAdvancedAudioOptionsHeader"
private const val DIVIDER_ALPHA = 0.4f
private const val ADVANCED_HEADER_SURFACE_ALPHA = 0.35f
private const val ADVANCED_HEADER_BORDER_ALPHA = 0.5f
private const val CHEVRON_EXPANDED_DEGREES = 180f
private const val CHEVRON_COLLAPSED_DEGREES = 0f
private const val RADAR_VOLUME_MIN = 10f
private const val RADAR_VOLUME_MAX = 100f
private const val RADAR_VOLUME_STEPS = 8
private const val CLOSE_PASS_1_0_M = 1.0f
private const val CLOSE_PASS_1_5_M = 1.5f
private const val CLOSE_PASS_2_0_M = 2.0f
private const val CLOSE_PASS_EPSILON = 0.01f

private typealias RadarConfigMutator =
    ((TuningConfig) -> TuningConfig, suspend (TuningPreferencesDataStore) -> Unit) -> Unit

/**
 * Settings composable for cycling radar edge overlay, audio/haptic alerts, brake light, and Strava summary
 * (`REQ-TRK-062.5`, `REQ-SET-157.2`, `REQ-RAD-007.1`).
 */
@Composable
fun RadarSettingsSection(
    modifier: Modifier = Modifier,
    tuningDataStore: TuningPreferencesDataStore? = null,
    previewDispatcher: CoroutineDispatcher = Dispatchers.Default,
    stagedConfig: TuningConfig? = null,
    onStagedConfigChange: ((TuningConfig) -> Unit)? = null,
    stagedStravaRadarSummary: Boolean? = null,
    onStagedStravaRadarSummaryChange: ((Boolean) -> Unit)? = null
) {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext ?: context }
    val isStagedMode = stagedConfig != null && onStagedConfigChange != null
    val actualDataStore = if (isStagedMode) null else remember(tuningDataStore, appContext) {
        tuningDataStore ?: TuningPreferencesDataStore.getInstance(appContext)
    }
    val tuningConfig = if (isStagedMode) {
        requireNotNull(stagedConfig)
    } else {
        val store = requireNotNull(actualDataStore)
        store.tuningConfigFlow.collectAsState(initial = remember(store) { store.getTuningConfig() }).value
    }
    val coroutineScope = rememberCoroutineScope()
    val latestConfig by rememberUpdatedState(tuningConfig)
    val latestOnStagedConfigChange by rememberUpdatedState(onStagedConfigChange)
    val mutateConfig: RadarConfigMutator = { transform, persistImmediate ->
        val stagedHandler = latestOnStagedConfigChange
        if (isStagedMode && stagedHandler != null) {
            stagedHandler(transform(latestConfig))
        } else {
            actualDataStore?.let { store -> coroutineScope.launch { persistImmediate(store) } }
        }
    }
    val launchPreview: (RadarAudioPreviewType) -> Unit = { type ->
        val configSnapshot = latestConfig
        coroutineScope.launch(previewDispatcher) {
            RadarAlertManager.playAudioPreview(appContext, type, configSnapshot)
        }
    }

    DisposableEffect(Unit) {
        onDispose { RadarAlertManager.releasePreviewSynthesizer() }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        RadarOverlaySettingsSubsection(tuningConfig = tuningConfig, mutateConfig = mutateConfig)
        RadarSectionDivider()
        RadarAudioSettingsSubsection(
            tuningConfig = tuningConfig,
            mutateConfig = mutateConfig,
            onPreview = launchPreview
        )
        RadarSectionDivider()
        RadarTailLightSubsection(tuningConfig = tuningConfig, mutateConfig = mutateConfig)
        RadarSectionDivider()
        RadarClosePassSubsection(tuningConfig = tuningConfig, mutateConfig = mutateConfig)
        RadarSectionDivider()
        RadarStravaSummarySubsection(
            stagedStravaRadarSummary = stagedStravaRadarSummary,
            onStagedStravaRadarSummaryChange = onStagedStravaRadarSummaryChange
        )
    }
}

@Composable
private fun RadarSectionDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = DIVIDER_ALPHA))
}

@Composable
private fun RadarOverlaySettingsSubsection(
    tuningConfig: TuningConfig,
    mutateConfig: RadarConfigMutator
) {
    Text(
        text = stringResource(R.string.radar_overlay_settings_title),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface
    )
    val effectiveOverlayMode = if (tuningConfig.radarEdgeSide == RadarEdgeSide.FULL_SCREEN) {
        RadarOverlayMode.SMART_OVERLAY
    } else {
        tuningConfig.radarOverlayMode
    }
    val effectiveEdgeSide = if (tuningConfig.radarEdgeSide == RadarEdgeSide.LEFT) {
        RadarEdgeSide.LEFT
    } else {
        RadarEdgeSide.RIGHT
    }

    TuningSegmentedButtonRow(
        title = stringResource(R.string.radar_overlay_mode_title),
        options = listOf(RadarOverlayMode.COMPACT_STRIP, RadarOverlayMode.SMART_OVERLAY),
        selectedOption = effectiveOverlayMode,
        onOptionSelected = { mode ->
            mutateConfig(
                { cfg ->
                    val normalizedEdge = if (cfg.radarEdgeSide == RadarEdgeSide.FULL_SCREEN) {
                        RadarEdgeSide.RIGHT
                    } else {
                        cfg.radarEdgeSide
                    }
                    cfg.copy(radarOverlayMode = mode, radarEdgeSide = normalizedEdge)
                },
                { it.updateRadarOverlayMode(mode) }
            )
        },
        helperText = when (effectiveOverlayMode) {
            RadarOverlayMode.COMPACT_STRIP -> stringResource(R.string.radar_overlay_mode_compact_strip_desc)
            RadarOverlayMode.SMART_OVERLAY -> stringResource(R.string.radar_overlay_mode_smart_overlay_desc)
        },
        labelProvider = { mode ->
            when (mode) {
                RadarOverlayMode.COMPACT_STRIP -> stringResource(R.string.radar_overlay_mode_compact_strip)
                RadarOverlayMode.SMART_OVERLAY -> stringResource(R.string.radar_overlay_mode_fullscreen)
            }
        }
    )

    RadarOverlayEdgeAndStyleControls(
        effectiveOverlayMode = effectiveOverlayMode,
        effectiveEdgeSide = effectiveEdgeSide,
        vehicleStyle = tuningConfig.radarSmartOverlayVehicleStyle,
        mutateConfig = mutateConfig
    )
}

@Composable
private fun RadarOverlayEdgeAndStyleControls(
    effectiveOverlayMode: RadarOverlayMode,
    effectiveEdgeSide: RadarEdgeSide,
    vehicleStyle: RadarSmartOverlayVehicleStyle,
    mutateConfig: RadarConfigMutator
) {
    TuningSegmentedButtonRow(
        title = stringResource(R.string.radar_overlay_edge_side),
        options = listOf(RadarEdgeSide.LEFT, RadarEdgeSide.RIGHT),
        selectedOption = effectiveEdgeSide,
        onOptionSelected = { side ->
            mutateConfig(
                { cfg -> cfg.copy(radarEdgeSide = side) },
                { it.updateRadarEdgeSide(side) }
            )
        },
        helperText = if (effectiveOverlayMode == RadarOverlayMode.SMART_OVERLAY) {
            stringResource(R.string.radar_overlay_edge_smart_overlay_desc)
        } else {
            null
        },
        labelProvider = { side ->
            when (side) {
                RadarEdgeSide.LEFT -> stringResource(R.string.radar_overlay_edge_left)
                RadarEdgeSide.RIGHT, RadarEdgeSide.FULL_SCREEN -> stringResource(R.string.radar_overlay_edge_right)
            }
        }
    )

    if (effectiveOverlayMode == RadarOverlayMode.SMART_OVERLAY) {
        TuningSegmentedButtonRow(
            title = stringResource(R.string.radar_smart_overlay_vehicle_style_title),
            options = listOf(
                RadarSmartOverlayVehicleStyle.TOP_DOWN_VEHICLES,
                RadarSmartOverlayVehicleStyle.RETRO_PIXEL
            ),
            selectedOption = vehicleStyle,
            onOptionSelected = { style ->
                mutateConfig(
                    { cfg -> cfg.copy(radarSmartOverlayVehicleStyle = style) },
                    { it.updateRadarSmartOverlayVehicleStyle(style) }
                )
            },
            labelProvider = { style ->
                when (style) {
                    RadarSmartOverlayVehicleStyle.TOP_DOWN_VEHICLES ->
                        stringResource(R.string.radar_smart_overlay_vehicle_style_top_down)
                    RadarSmartOverlayVehicleStyle.RETRO_PIXEL ->
                        stringResource(R.string.radar_smart_overlay_vehicle_style_retro_pixel)
                }
            }
        )
    }
}

@Composable
private fun RadarTailLightSubsection(
    tuningConfig: TuningConfig,
    mutateConfig: RadarConfigMutator
) {
    Text(
        text = stringResource(R.string.radar_light_settings_title),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface
    )
    TuningToggleItem(
        title = stringResource(R.string.radar_brake_light_title),
        isChecked = tuningConfig.radarBrakeLightEnabled,
        onCheckedChange = { checked ->
            mutateConfig(
                { cfg -> cfg.copy(radarBrakeLightEnabled = checked) },
                { it.updateRadarBrakeLightEnabled(checked) }
            )
        },
        summary = stringResource(R.string.radar_brake_light_desc)
    )
}

@Composable
private fun RadarClosePassSubsection(
    tuningConfig: TuningConfig,
    mutateConfig: RadarConfigMutator
) {
    val thresholdPresets = listOf(CLOSE_PASS_1_0_M, CLOSE_PASS_1_5_M, CLOSE_PASS_2_0_M)
    val currentThreshold = thresholdPresets.firstOrNull {
        abs(tuningConfig.radarClosePassThresholdM - it) < CLOSE_PASS_EPSILON
    } ?: CLOSE_PASS_1_5_M

    TuningSegmentedButtonRow(
        title = stringResource(R.string.radar_close_pass_threshold_title),
        options = thresholdPresets,
        selectedOption = currentThreshold,
        onOptionSelected = { threshold ->
            mutateConfig(
                { cfg -> cfg.copy(radarClosePassThresholdM = threshold) },
                { it.updateRadarClosePassThreshold(threshold) }
            )
        },
        helperText = stringResource(R.string.radar_close_pass_threshold_summary),
        labelProvider = { threshold ->
            when (threshold) {
                CLOSE_PASS_1_0_M -> stringResource(R.string.radar_close_pass_threshold_1_0m)
                CLOSE_PASS_2_0_M -> stringResource(R.string.radar_close_pass_threshold_2_0m)
                else -> stringResource(R.string.radar_close_pass_threshold_1_5m)
            }
        }
    )
}

@Composable
private fun RadarStravaSummarySubsection(
    stagedStravaRadarSummary: Boolean?,
    onStagedStravaRadarSummaryChange: ((Boolean) -> Unit)?
) {
    val isStravaStaged = stagedStravaRadarSummary != null && onStagedStravaRadarSummaryChange != null
    val stravaSummaryEnabled: Boolean
    val onStravaSummaryChange: (Boolean) -> Unit
    if (isStravaStaged) {
        stravaSummaryEnabled = requireNotNull(stagedStravaRadarSummary)
        onStravaSummaryChange = requireNotNull(onStagedStravaRadarSummaryChange)
    } else {
        var localStravaSummaryEnabled by remember {
            mutableStateOf(TrainingApplication.uploadStravaRadarSummary())
        }
        stravaSummaryEnabled = localStravaSummaryEnabled
        onStravaSummaryChange = { checked ->
            localStravaSummaryEnabled = checked
            TrainingApplication.setUploadStravaRadarSummary(checked)
        }
    }

    TuningToggleItem(
        title = stringResource(R.string.radar_strava_summary_title),
        isChecked = stravaSummaryEnabled,
        onCheckedChange = onStravaSummaryChange,
        summary = stringResource(R.string.radar_strava_summary_desc)
    )
}

/**
 * Mode-aware Audio & Haptic Alerts subsection (`REQ-TRK-063.6`, `ATT-10869`).
 */
@Composable
private fun RadarAudioSettingsSubsection(
    tuningConfig: TuningConfig,
    mutateConfig: RadarConfigMutator,
    onPreview: (RadarAudioPreviewType) -> Unit
) {
    var advancedAudioExpanded by rememberSaveable { mutableStateOf(false) }

    Text(
        text = stringResource(R.string.radar_alerts_settings_title),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface
    )

    RadarAudioAlertModeSelector(
        selectedMode = tuningConfig.radarAudioAlertMode,
        onModeSelected = { mode ->
            mutateConfig(
                { cfg -> cfg.copy(radarAudioAlertMode = mode) },
                { it.updateRadarAudioAlertMode(mode) }
            )
        }
    )

    TuningToggleItem(
        title = stringResource(R.string.radar_alert_haptic_title),
        isChecked = tuningConfig.radarHapticAlert,
        onCheckedChange = { checked ->
            mutateConfig(
                { cfg -> cfg.copy(radarHapticAlert = checked) },
                { it.updateRadarHapticAlert(checked) }
            )
        },
        summary = stringResource(R.string.radar_alert_haptic_desc)
    )

    AnimatedVisibility(
        visible = tuningConfig.radarAudioAlertMode != RadarAudioAlertMode.MUTED,
        enter = expandVertically(),
        exit = shrinkVertically()
    ) {
        RadarAudibleControlsColumn(
            tuningConfig = tuningConfig,
            mutateConfig = mutateConfig,
            onPreview = onPreview,
            advancedAudioExpanded = advancedAudioExpanded,
            onToggleAdvancedExpanded = { advancedAudioExpanded = !advancedAudioExpanded }
        )
    }
}

@Composable
private fun RadarAudibleControlsColumn(
    tuningConfig: TuningConfig,
    mutateConfig: RadarConfigMutator,
    onPreview: (RadarAudioPreviewType) -> Unit,
    advancedAudioExpanded: Boolean,
    onToggleAdvancedExpanded: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TuningSliderItem(
            title = stringResource(R.string.radar_alert_volume_title),
            valueText = "${tuningConfig.radarAlertVolume}%",
            helperText = "",
            defaultText = "",
            value = tuningConfig.radarAlertVolume.toFloat(),
            onValueChange = { newValue ->
                val roundedVolume = newValue.roundToInt()
                mutateConfig(
                    { cfg -> cfg.copy(radarAlertVolume = roundedVolume) },
                    { it.updateRadarAlertVolume(roundedVolume) }
                )
            },
            valueRange = RADAR_VOLUME_MIN..RADAR_VOLUME_MAX,
            steps = RADAR_VOLUME_STEPS
        )
        RadarAudioPreviewChips(onPreview = onPreview)
        RadarAdvancedAudioOptions(
            tuningConfig = tuningConfig,
            mutateConfig = mutateConfig,
            isExpanded = advancedAudioExpanded,
            onToggleExpanded = onToggleAdvancedExpanded
        )
    }
}

@Composable
private fun RadarAudioAlertModeSelector(
    selectedMode: RadarAudioAlertMode,
    onModeSelected: (RadarAudioAlertMode) -> Unit
) {
    TuningSegmentedButtonRow(
        title = stringResource(R.string.radar_alert_mode_title),
        options = listOf(
            RadarAudioAlertMode.ALL_ALERTS,
            RadarAudioAlertMode.APPROACH_AND_FAST,
            RadarAudioAlertMode.FAST_ONLY,
            RadarAudioAlertMode.MUTED
        ),
        selectedOption = selectedMode,
        onOptionSelected = onModeSelected,
        helperText = when (selectedMode) {
            RadarAudioAlertMode.ALL_ALERTS -> stringResource(R.string.radar_alert_mode_all_desc)
            RadarAudioAlertMode.APPROACH_AND_FAST -> stringResource(R.string.radar_alert_mode_approach_fast_desc)
            RadarAudioAlertMode.FAST_ONLY -> stringResource(R.string.radar_alert_mode_fast_only_desc)
            RadarAudioAlertMode.MUTED -> stringResource(R.string.radar_alert_mode_muted_desc)
        },
        labelProvider = { mode ->
            when (mode) {
                RadarAudioAlertMode.ALL_ALERTS -> stringResource(R.string.radar_alert_mode_all)
                RadarAudioAlertMode.APPROACH_AND_FAST -> stringResource(R.string.radar_alert_mode_approach_fast)
                RadarAudioAlertMode.FAST_ONLY -> stringResource(R.string.radar_alert_mode_fast_only)
                RadarAudioAlertMode.MUTED -> stringResource(R.string.radar_alert_mode_muted)
            }
        }
    )
}

@Composable
private fun RadarAdvancedAudioOptions(
    tuningConfig: TuningConfig,
    mutateConfig: RadarConfigMutator,
    isExpanded: Boolean,
    onToggleExpanded: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        RadarAdvancedAudioHeader(
            isExpanded = isExpanded,
            onToggleExpanded = onToggleExpanded
        )
        AnimatedVisibility(
            visible = isExpanded,
            enter = expandVertically(),
            exit = shrinkVertically()
        ) {
            RadarAdvancedAudioControlsBody(
                tuningConfig = tuningConfig,
                mutateConfig = mutateConfig
            )
        }
    }
}

@Composable
private fun RadarAdvancedAudioHeader(
    isExpanded: Boolean,
    onToggleExpanded: () -> Unit
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) CHEVRON_EXPANDED_DEGREES else CHEVRON_COLLAPSED_DEGREES,
        label = "radarAdvancedAudioChevronRotation"
    )
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onToggleExpanded)
            .testTag(RADAR_ADVANCED_AUDIO_HEADER_TAG),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = ADVANCED_HEADER_SURFACE_ALPHA),
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = ADVANCED_HEADER_BORDER_ALPHA)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.radar_advanced_audio_options_title),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            )
            Icon(
                imageVector = Icons.Default.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(24.dp)
                    .rotate(chevronRotation)
            )
        }
    }
}

@Composable
private fun RadarAdvancedAudioControlsBody(
    tuningConfig: TuningConfig,
    mutateConfig: RadarConfigMutator
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TuningSegmentedButtonRow(
            title = stringResource(R.string.radar_alert_route_title),
            options = listOf(RadarAudioRoute.SYSTEM_DEFAULT, RadarAudioRoute.FORCE_SPEAKER),
            selectedOption = tuningConfig.radarAudioRoute,
            onOptionSelected = { route ->
                mutateConfig(
                    { cfg -> cfg.copy(radarAudioRoute = route) },
                    { it.updateRadarAudioRoute(route) }
                )
            },
            labelProvider = { route ->
                when (route) {
                    RadarAudioRoute.SYSTEM_DEFAULT -> stringResource(R.string.radar_alert_route_default)
                    RadarAudioRoute.FORCE_SPEAKER -> stringResource(R.string.radar_alert_route_speaker)
                }
            }
        )
        SubordinateTuningToggleItem(
            title = stringResource(R.string.radar_alert_speaker_boost),
            isChecked = tuningConfig.radarSpeakerBoost,
            onCheckedChange = { checked ->
                mutateConfig(
                    { cfg -> cfg.copy(radarSpeakerBoost = checked) },
                    { it.updateRadarSpeakerBoost(checked) }
                )
            },
            modifier = Modifier.padding(top = 2.dp, bottom = 4.dp)
        )
        if (tuningConfig.radarAudioAlertMode == RadarAudioAlertMode.ALL_ALERTS ||
            tuningConfig.radarAudioAlertMode == RadarAudioAlertMode.APPROACH_AND_FAST
        ) {
            RadarApproachSuppressionControls(tuningConfig = tuningConfig, mutateConfig = mutateConfig)
        }
        RadarSpatialAndPitchControls(tuningConfig = tuningConfig, mutateConfig = mutateConfig)
    }
}

@Composable
private fun RadarApproachSuppressionControls(
    tuningConfig: TuningConfig,
    mutateConfig: RadarConfigMutator
) {
    TuningToggleItem(
        title = stringResource(R.string.radar_peloton_audio_sync_title),
        isChecked = tuningConfig.radarPelotonAudioSync,
        onCheckedChange = { checked ->
            mutateConfig(
                { cfg -> cfg.copy(radarPelotonAudioSync = checked) },
                { it.updateRadarPelotonAudioSync(checked) }
            )
        },
        summary = stringResource(R.string.radar_peloton_audio_sync_desc)
    )
    TuningToggleItem(
        title = stringResource(R.string.radar_smart_urban_mute_title),
        isChecked = tuningConfig.radarSmartUrbanMute,
        onCheckedChange = { checked ->
            mutateConfig(
                { cfg -> cfg.copy(radarSmartUrbanMute = checked) },
                { it.updateRadarSmartUrbanMute(checked) }
            )
        },
        summary = stringResource(R.string.radar_smart_urban_mute_desc)
    )
}

@Composable
private fun RadarSpatialAndPitchControls(
    tuningConfig: TuningConfig,
    mutateConfig: RadarConfigMutator
) {
    TuningToggleItem(
        title = stringResource(R.string.radar_spatial_audio_title),
        isChecked = tuningConfig.radarSpatialAudioEnabled,
        onCheckedChange = { checked ->
            mutateConfig(
                { cfg -> cfg.copy(radarSpatialAudioEnabled = checked) },
                { it.updateRadarSpatialAudioEnabled(checked) }
            )
        },
        summary = stringResource(R.string.radar_spatial_audio_desc)
    )
    if (tuningConfig.radarSpatialAudioEnabled) {
        TuningSegmentedButtonRow(
            title = stringResource(R.string.radar_traffic_orientation_title),
            options = listOf(RadarTrafficOrientation.RIGHT_HAND, RadarTrafficOrientation.LEFT_HAND),
            selectedOption = tuningConfig.radarTrafficOrientation,
            onOptionSelected = { orientation ->
                mutateConfig(
                    { cfg -> cfg.copy(radarTrafficOrientation = orientation) },
                    { it.updateRadarTrafficOrientation(orientation) }
                )
            },
            labelProvider = { orientation ->
                when (orientation) {
                    RadarTrafficOrientation.RIGHT_HAND -> stringResource(R.string.radar_traffic_orientation_rht)
                    RadarTrafficOrientation.LEFT_HAND -> stringResource(R.string.radar_traffic_orientation_lht)
                }
            }
        )
        SubordinateTuningToggleItem(
            title = stringResource(R.string.radar_lane_change_tick_title),
            isChecked = tuningConfig.radarLaneChangeTickEnabled,
            onCheckedChange = { checked ->
                mutateConfig(
                    { cfg -> cfg.copy(radarLaneChangeTickEnabled = checked) },
                    { it.updateRadarLaneChangeTickEnabled(checked) }
                )
            },
            modifier = Modifier.padding(top = 2.dp, bottom = 4.dp)
        )
    }
    TuningToggleItem(
        title = stringResource(R.string.radar_speed_pitch_title),
        isChecked = tuningConfig.radarSpeedPitchModulation,
        onCheckedChange = { checked ->
            mutateConfig(
                { cfg -> cfg.copy(radarSpeedPitchModulation = checked) },
                { it.updateRadarSpeedPitchModulation(checked) }
            )
        },
        summary = stringResource(R.string.radar_speed_pitch_desc)
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RadarAudioPreviewChips(onPreview: (RadarAudioPreviewType) -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = stringResource(R.string.radar_preview_title),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        val previewItems = listOf(
            RadarAudioPreviewType.CENTERED to R.string.radar_preview_centered,
            RadarAudioPreviewType.PASSING to R.string.radar_preview_passing,
            RadarAudioPreviewType.SLOW to R.string.radar_preview_slow,
            RadarAudioPreviewType.FAST to R.string.radar_preview_fast,
            RadarAudioPreviewType.LANE_CHANGE to R.string.radar_preview_lane_change
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for ((type, labelRes) in previewItems) {
                AssistChip(
                    onClick = { onPreview(type) },
                    label = {
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                )
            }
        }
    }
}

@Preview(name = "RadarSettingsSection - Light", showBackground = true)
@Preview(name = "RadarSettingsSection - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun RadarSettingsSectionPreview() {
    ATrainingTrackerTheme {
        Surface {
            RadarSettingsSection(
                stagedConfig = TuningConfig(),
                onStagedConfigChange = {},
                stagedStravaRadarSummary = false,
                onStagedStravaRadarSummaryChange = {}
            )
        }
    }
}
