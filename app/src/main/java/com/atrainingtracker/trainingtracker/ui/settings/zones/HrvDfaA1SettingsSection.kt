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

package com.atrainingtracker.trainingtracker.ui.settings.zones

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import com.atrainingtracker.trainingtracker.ui.components.core.FactoryResetConfirmationDialog
import com.atrainingtracker.trainingtracker.ui.settings.ZoneDisplayOptionsToggleList
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.tracking.HrvInfoBottomSheet
import com.atrainingtracker.trainingtracker.ui.tracking.HrvZoneIndicator
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldState
import com.atrainingtracker.trainingtracker.ui.tracking.ViewSize
import kotlinx.coroutines.launch
import java.util.Locale

private const val BAND_AEROBIC = 2
private const val BAND_TRANSITION = 3
private const val BAND_ANAEROBIC = 4
private const val T1_MIN = 0.60f
private const val T1_MAX = 1.20f
private const val T2_MIN = 0.30f
private const val T2_MAX = 0.80f
private const val PREVIEW_AEROBIC_DELTA = 0.15f
private const val PREVIEW_AEROBIC_MAX = 1.10f
private const val PREVIEW_ANAEROBIC_DELTA = 0.10f
private const val HRV_OPTIONS_CARD_ALPHA = 0.4f
private const val HRV_BADGE_BG_ALPHA = 0.25f

/**
 * Settings content for the dedicated HRV DFA a1 physiological zones tab
 * (`REQ-TRK-061.4`, `REQ-SET-157.3`, `REQ-SET-158.2`, `REQ-SET-159.3`).
 */
@Composable
fun HrvDfaA1SettingsContent(
    tuningPreferencesDataStore: TuningPreferencesDataStore? = null,
    settingsDataStore: SettingsDataStore? = null,
    onOpenHrvTest: (() -> Unit)? = null,
    onSliderGestureActiveChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val dataStore = tuningPreferencesDataStore ?: remember { TuningPreferencesDataStore.getInstance(context) }
    val appSettingsDataStore = settingsDataStore ?: remember { SettingsDataStore.getInstance(context) }
    val scope = rememberCoroutineScope()

    val t1 by dataStore.dfaA1ThresholdT1Flow.collectAsState(
        initial = TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T1
    )
    val t2 by dataStore.dfaA1ThresholdT2Flow.collectAsState(
        initial = TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T2
    )
    val displayOptions by appSettingsDataStore.hrvZoneDisplayOptionsFlow.collectAsState(
        initial = appSettingsDataStore.getHrvZoneDisplayOptionsSync()
    )

    var showInfoSheet by rememberSaveable { mutableStateOf(false) }
    var showResetConfirmDialog by rememberSaveable { mutableStateOf(false) }
    var selectedPreviewBand by rememberSaveable { mutableIntStateOf(BAND_AEROBIC) }

    HrvDfaA1ScrollColumn(
        t1 = t1,
        t2 = t2,
        displayOptions = displayOptions,
        selectedPreviewBand = selectedPreviewBand,
        onShowInfo = { showInfoSheet = true },
        onOpenHrvTest = onOpenHrvTest,
        onRequestReset = { showResetConfirmDialog = true },
        onThresholdsChange = { newT1, newT2 -> scope.launch { dataStore.setDfaA1Thresholds(newT1, newT2) } },
        onT1Change = { clamped -> scope.launch { dataStore.setDfaA1ThresholdT1(clamped) } },
        onT2Change = { clamped -> scope.launch { dataStore.setDfaA1ThresholdT2(clamped) } },
        onSelectPreviewBand = { selectedPreviewBand = it },
        onUpdateDisplayOptions = { updated ->
            scope.launch { appSettingsDataStore.saveHrvZoneDisplayOptions(updated) }
        },
        onSliderGestureActiveChange = onSliderGestureActiveChange,
        modifier = modifier
    )

    HrvDfaA1SettingsDialogs(
        showInfoSheet = showInfoSheet,
        showResetConfirmDialog = showResetConfirmDialog,
        t1 = t1,
        t2 = t2,
        onDismissInfoSheet = { showInfoSheet = false },
        onDismissResetDialog = { showResetConfirmDialog = false },
        onConfirmReset = {
            showResetConfirmDialog = false
            scope.launch {
                dataStore.setDfaA1Thresholds(
                    TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T1,
                    TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T2
                )
            }
        }
    )
}

@Suppress("LongParameterList")
@Composable
private fun HrvDfaA1ScrollColumn(
    t1: Float,
    t2: Float,
    displayOptions: ZoneDisplayOptions,
    selectedPreviewBand: Int,
    onShowInfo: () -> Unit,
    onOpenHrvTest: (() -> Unit)?,
    onRequestReset: () -> Unit,
    onThresholdsChange: (Float, Float) -> Unit,
    onT1Change: (Float) -> Unit,
    onT2Change: (Float) -> Unit,
    onSelectPreviewBand: (Int) -> Unit,
    onUpdateDisplayOptions: (ZoneDisplayOptions) -> Unit,
    onSliderGestureActiveChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("HrvDfaA1SettingsScrollColumn")
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HrvDfaA1HeaderSection(onShowInfo = onShowInfo, onOpenHrvTest = onOpenHrvTest)
        HrvZoneBandsSection(t1 = t1, t2 = t2)
        Spacer(modifier = Modifier.height(12.dp))
        HrvThresholdControlsSection(
            t1 = t1,
            t2 = t2,
            onRequestReset = onRequestReset,
            onThresholdsChange = onThresholdsChange,
            onT1Change = onT1Change,
            onT2Change = onT2Change,
            onSliderGestureActiveChange = onSliderGestureActiveChange
        )
        Spacer(modifier = Modifier.height(12.dp))
        HrvZoneDisplayAndPreviewSection(
            t1 = t1,
            t2 = t2,
            displayOptions = displayOptions,
            selectedPreviewBand = selectedPreviewBand,
            onSelectPreviewBand = onSelectPreviewBand,
            onUpdateDisplayOptions = onUpdateDisplayOptions
        )
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun HrvDfaA1SettingsDialogs(
    showInfoSheet: Boolean,
    showResetConfirmDialog: Boolean,
    t1: Float,
    t2: Float,
    onDismissInfoSheet: () -> Unit,
    onDismissResetDialog: () -> Unit,
    onConfirmReset: () -> Unit
) {
    if (showInfoSheet) {
        HrvInfoBottomSheet(
            onDismissRequest = onDismissInfoSheet,
            dfaA1ThresholdT1 = t1,
            dfaA1ThresholdT2 = t2
        )
    }
    if (showResetConfirmDialog) {
        FactoryResetConfirmationDialog(
            title = stringResource(R.string.hrv_dfa_a1_reset_defaults_dialog_title),
            message = stringResource(R.string.hrv_dfa_a1_reset_defaults_dialog_message),
            onConfirm = onConfirmReset,
            onDismiss = onDismissResetDialog
        )
    }
}

@Composable
private fun HrvDfaA1HeaderSection(
    onShowInfo: () -> Unit,
    onOpenHrvTest: (() -> Unit)?
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.hrv_info_zones_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        )
        IconButton(onClick = onShowInfo) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = stringResource(R.string.hrv_info_title),
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
    Text(
        text = stringResource(R.string.hrv_zones_guidance_desc),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    if (onOpenHrvTest != null) {
        OutlinedButton(
            onClick = onOpenHrvTest,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("HrvGuidedThresholdTestCta"),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Icon(Icons.AutoMirrored.Filled.TrendingUp, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.hrv_start_guided_ramp_test), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    } else {
        Spacer(modifier = Modifier.height(4.dp))
    }
}

@Composable
private fun HrvZoneBandsSection(t1: Float, t2: Float) {
    HrvZoneBandCard(
        zoneLabel = stringResource(R.string.hrv_zone_aerobic_base_label),
        rangeDescription = String.format(Locale.US, "α1 > %.2f", t1),
        guidance = stringResource(R.string.hrv_zone_aerobic_base_desc),
        containerColor = TTColor.Zone2
    )
    HrvZoneBandCard(
        zoneLabel = stringResource(R.string.hrv_zone_threshold_transition_label),
        rangeDescription = String.format(Locale.US, "%.2f ≤ α1 ≤ %.2f", t2, t1),
        guidance = stringResource(R.string.hrv_zone_threshold_transition_desc),
        containerColor = TTColor.Zone3
    )
    HrvZoneBandCard(
        zoneLabel = stringResource(R.string.hrv_zone_anaerobic_label),
        rangeDescription = String.format(Locale.US, "α1 < %.2f", t2),
        guidance = stringResource(R.string.hrv_zone_anaerobic_desc),
        containerColor = TTColor.Zone4
    )
}

@Composable
private fun HrvThresholdControlsSection(
    t1: Float,
    t2: Float,
    onRequestReset: () -> Unit,
    onThresholdsChange: (Float, Float) -> Unit,
    onT1Change: (Float) -> Unit,
    onT2Change: (Float) -> Unit,
    onSliderGestureActiveChange: (Boolean) -> Unit
) {
    val gap = TuningPreferencesDefaults.MIN_DFA_A1_THRESHOLD_GAP
    HrvThresholdSectionHeader(onRequestReset = onRequestReset)
    HrvDfaA1RangeSlider(
        t1 = t1,
        t2 = t2,
        onThresholdsChange = onThresholdsChange,
        onSliderGestureActiveChange = onSliderGestureActiveChange
    )
    Spacer(modifier = Modifier.height(8.dp))
    HrvThresholdControlRow(
        title = stringResource(R.string.hrv_t1_aerobic_threshold_label),
        value = t1,
        onValueChange = { newVal -> onT1Change(roundAlpha1(newVal).coerceIn(t2 + gap, T1_MAX)) },
        valueRange = T1_MIN..T1_MAX,
        minAllowed = t2 + gap,
        maxAllowed = T1_MAX,
        helperText = stringResource(R.string.hrv_t1_aerobic_threshold_desc),
        showSlider = false,
        onSliderGestureActiveChange = onSliderGestureActiveChange
    )
    Spacer(modifier = Modifier.height(4.dp))
    HrvThresholdControlRow(
        title = stringResource(R.string.hrv_t2_anaerobic_threshold_label),
        value = t2,
        onValueChange = { newVal -> onT2Change(roundAlpha1(newVal).coerceIn(T2_MIN, t1 - gap)) },
        valueRange = T2_MIN..T2_MAX,
        minAllowed = T2_MIN,
        maxAllowed = t1 - gap,
        helperText = stringResource(R.string.hrv_t2_anaerobic_threshold_desc),
        showSlider = false,
        onSliderGestureActiveChange = onSliderGestureActiveChange
    )
}

@Composable
private fun HrvThresholdSectionHeader(onRequestReset: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.title_edit_zones),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(vertical = 4.dp)
        )
        TextButton(
            onClick = onRequestReset,
            modifier = Modifier.weight(1f, fill = false),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Icon(imageVector = Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = stringResource(R.string.reset_to_defaults),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 2,
                softWrap = true,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun HrvZoneDisplayAndPreviewSection(
    t1: Float,
    t2: Float,
    displayOptions: ZoneDisplayOptions,
    selectedPreviewBand: Int,
    onSelectPreviewBand: (Int) -> Unit,
    onUpdateDisplayOptions: (ZoneDisplayOptions) -> Unit
) {
    Text(
        text = stringResource(R.string.zone_display_title),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
    )
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = HRV_OPTIONS_CARD_ALPHA)
        )
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
            ZoneDisplayOptionsToggleList(
                displayOptions = displayOptions,
                onUpdateDisplayOptions = onUpdateDisplayOptions,
                showGaugeToggle = false
            ) { label, checked, onCheckedChange ->
                ZoneDisplayToggleRow(label = label, checked = checked, onCheckedChange = onCheckedChange)
            }
        }
    }
    Spacer(modifier = Modifier.height(12.dp))
    HrvZoneLivePreviewTile(
        t1 = t1,
        t2 = t2,
        displayOptions = displayOptions,
        selectedPreviewBand = selectedPreviewBand,
        onSelectPreviewBand = onSelectPreviewBand
    )
}

@Composable
private fun HrvZoneLivePreviewTile(
    t1: Float,
    t2: Float,
    displayOptions: ZoneDisplayOptions,
    selectedPreviewBand: Int,
    onSelectPreviewBand: (Int) -> Unit
) {
    Text(
        text = stringResource(R.string.zone_display_preview_title),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
    )
    HrvPreviewBandPillRow(
        selectedPreviewBand = selectedPreviewBand,
        onSelectPreviewBand = onSelectPreviewBand
    )
    Spacer(modifier = Modifier.height(8.dp))
    ZoneLivePreviewTileCard(
        fieldState = rememberHrvPreviewFieldState(
            t1 = t1,
            t2 = t2,
            displayOptions = displayOptions,
            selectedPreviewBand = selectedPreviewBand
        )
    )
}

@Composable
private fun HrvPreviewBandPillRow(
    selectedPreviewBand: Int,
    onSelectPreviewBand: (Int) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ZonePreviewPill(
            label = stringResource(R.string.hrv_preview_pill_aerobic),
            zoneColor = TTColor.Zone2,
            selected = selectedPreviewBand == BAND_AEROBIC,
            onClick = { onSelectPreviewBand(BAND_AEROBIC) },
            modifier = Modifier.weight(1f)
        )
        ZonePreviewPill(
            label = stringResource(R.string.hrv_preview_pill_transition),
            zoneColor = TTColor.Zone3,
            selected = selectedPreviewBand == BAND_TRANSITION,
            onClick = { onSelectPreviewBand(BAND_TRANSITION) },
            modifier = Modifier.weight(1f)
        )
        ZonePreviewPill(
            label = stringResource(R.string.hrv_preview_pill_anaerobic),
            zoneColor = TTColor.Zone4,
            selected = selectedPreviewBand == BAND_ANAEROBIC,
            onClick = { onSelectPreviewBand(BAND_ANAEROBIC) },
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun rememberHrvPreviewFieldState(
    t1: Float,
    t2: Float,
    displayOptions: ZoneDisplayOptions,
    selectedPreviewBand: Int
): SensorFieldState {
    val previewAlpha1 = when (selectedPreviewBand) {
        BAND_AEROBIC -> (t1 + PREVIEW_AEROBIC_DELTA).coerceAtMost(PREVIEW_AEROBIC_MAX).toDouble()
        BAND_TRANSITION -> (t1 + t2) / 2.0
        else -> (t2 - PREVIEW_ANAEROBIC_DELTA).coerceAtLeast(T2_MIN).toDouble()
    }
    val previewZoneColor = when (selectedPreviewBand) {
        BAND_AEROBIC -> TTColor.Zone2
        BAND_TRANSITION -> TTColor.Zone3
        else -> TTColor.Zone4
    }
    val localizedHrvLabels = listOf(
        stringResource(R.string.hrv_preview_pill_aerobic),
        stringResource(R.string.hrv_preview_pill_transition),
        stringResource(R.string.hrv_preview_pill_anaerobic)
    )
    val previewGaugeState = HrvZoneIndicator.calculateZoneGaugeState(
        alpha1 = previewAlpha1,
        t1 = t1,
        t2 = t2,
        zoneLabels = localizedHrvLabels
    )
    return SensorFieldState(
        configHash = 0,
        sensorFieldId = 0,
        rowNr = 0,
        colNr = 0,
        viewSize = ViewSize.NORMAL,
        label = stringResource(R.string.hrv_dfa_a1),
        filterDescription = "",
        value = String.format(Locale.US, "%.2f", previewAlpha1),
        units = "",
        zoneColor = previewZoneColor,
        zoneDisplayOptions = displayOptions,
        zoneGaugeState = previewGaugeState,
        showValue = true,
        showBar = true
    )
}

/**
 * Renders an inverse-intensity physiological band card with a solid left indicator strip
 * and semantic [TTColor] background tint (`REQ-TRK-061.4`).
 */
@Composable
fun HrvZoneBandCard(
    zoneLabel: String,
    rangeDescription: String,
    guidance: String,
    containerColor: Color
) {
    val tintAlpha = TTColor.resolveZoneBackgroundTintAlpha(MaterialTheme.colorScheme)
    Card(
        colors = CardDefaults.cardColors(
            containerColor = containerColor.copy(alpha = tintAlpha)
                .compositeOver(MaterialTheme.colorScheme.surface)
        ),
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium
    ) {
        Row(modifier = Modifier.height(IntrinsicSize.Min)) {
            Spacer(
                modifier = Modifier
                    .width(6.dp)
                    .fillMaxHeight()
                    .background(containerColor)
            )
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = zoneLabel,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = containerColor.copy(alpha = HRV_BADGE_BG_ALPHA)
                    ) {
                        Text(
                            text = rangeDescription,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = guidance,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Preview(name = "HrvZoneBandCard - Light", showBackground = true)
@Preview(name = "HrvZoneBandCard - Dark AMOLED", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun HrvZoneBandCardPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface {
            HrvZoneBandCard(
                zoneLabel = stringResource(R.string.hrv_zone_aerobic_base_label),
                rangeDescription = "α1 > 0.75",
                guidance = stringResource(R.string.hrv_zone_aerobic_base_desc),
                containerColor = TTColor.Zone2
            )
        }
    }
}
