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

package com.atrainingtracker.trainingtracker.ui.hrv

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.hrv.HrvContextTagCodec
import com.atrainingtracker.trainingtracker.database.hrv.StructuredHrvTagDetails
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

/**
 * Resolves the localized severity string resource for a severity level (`1..3`, `REQ-HRV-054`).
 */
@StringRes
internal fun hrvTagSeverityLabelRes(severity: Int): Int = when (severity) {
    HrvContextTagCodec.SEVERITY_MODERATE -> R.string.morning_hrv_tag_severity_moderate
    HrvContextTagCodec.SEVERITY_SEVERE -> R.string.morning_hrv_tag_severity_severe
    else -> R.string.morning_hrv_tag_severity_mild
}

/**
 * Resolves the localized string resource for a canonical `Injured` body-region key (`REQ-HRV-054`).
 */
@StringRes
internal fun injuredRegionLabelRes(regionKey: String): Int = when (regionKey) {
    HrvContextTagCodec.REGION_KNEE -> R.string.morning_hrv_injured_region_knee
    HrvContextTagCodec.REGION_CALF -> R.string.morning_hrv_injured_region_calf
    HrvContextTagCodec.REGION_ACHILLES -> R.string.morning_hrv_injured_region_achilles
    HrvContextTagCodec.REGION_FOOT_ANKLE -> R.string.morning_hrv_injured_region_foot_ankle
    HrvContextTagCodec.REGION_HAMSTRING -> R.string.morning_hrv_injured_region_hamstring
    HrvContextTagCodec.REGION_QUAD -> R.string.morning_hrv_injured_region_quad
    HrvContextTagCodec.REGION_HIP_GLUTE -> R.string.morning_hrv_injured_region_hip_glute
    HrvContextTagCodec.REGION_BACK -> R.string.morning_hrv_injured_region_back
    HrvContextTagCodec.REGION_SHOULDER -> R.string.morning_hrv_injured_region_shoulder
    else -> R.string.morning_hrv_tag_detail_other
}

/**
 * Resolves the localized string resource for a canonical `Sick` symptom key (`REQ-HRV-054`).
 */
@StringRes
internal fun sickSymptomLabelRes(symptomKey: String): Int = when (symptomKey) {
    HrvContextTagCodec.SYMPTOM_COLD_RESPIRATORY -> R.string.morning_hrv_sick_symptom_cold_respiratory
    HrvContextTagCodec.SYMPTOM_SORE_THROAT -> R.string.morning_hrv_sick_symptom_sore_throat
    HrvContextTagCodec.SYMPTOM_FEVER -> R.string.morning_hrv_sick_symptom_fever
    HrvContextTagCodec.SYMPTOM_GI_STOMACH -> R.string.morning_hrv_sick_symptom_gi_stomach
    HrvContextTagCodec.SYMPTOM_HEADACHE -> R.string.morning_hrv_sick_symptom_headache
    HrvContextTagCodec.SYMPTOM_FATIGUE -> R.string.morning_hrv_sick_symptom_fatigue
    else -> R.string.morning_hrv_tag_detail_other
}

/**
 * Progressive-disclosure detail panel rendered strictly when `Injured` or `Sick` is selected
 * (`REQ-HRV-054`, `ATT-9978`, `design_guidelines.md §1.2/§1.4`).
 *
 * Displays:
 * 1. A compact `SingleChoiceSegmentedButtonRow` (`icon = {}`, `maxLines = 1`) for severity
 *    (`Mild` / `Moderate` / `Severe`),
 * 2. A wrapping multi-select `FilterChip` `FlowRow` for canonical body regions or symptoms
 *    (with `Other` positioned on the far right),
 * 3. An optional single-line short note field.
 */
private data class StructuredTagPanelSpec(
    val isInjured: Boolean,
    val tagPrefix: String,
    @StringRes val titleRes: Int,
    @StringRes val chipsLabelRes: Int,
    @StringRes val placeholderRes: Int,
    val canonicalKeys: List<String>
)

private fun resolvePanelSpec(tagKey: String): StructuredTagPanelSpec {
    val isInjured = tagKey.equals(HrvContextTagCodec.TAG_INJURED, ignoreCase = true)
    return if (isInjured) {
        StructuredTagPanelSpec(
            isInjured = true,
            tagPrefix = "injured",
            titleRes = R.string.morning_hrv_injured_details_title,
            chipsLabelRes = R.string.morning_hrv_injured_regions_label,
            placeholderRes = R.string.morning_hrv_injured_note_placeholder,
            canonicalKeys = HrvContextTagCodec.INJURED_REGION_KEYS
        )
    } else {
        StructuredTagPanelSpec(
            isInjured = false,
            tagPrefix = "sick",
            titleRes = R.string.morning_hrv_sick_details_title,
            chipsLabelRes = R.string.morning_hrv_sick_symptoms_label,
            placeholderRes = R.string.morning_hrv_sick_note_placeholder,
            canonicalKeys = HrvContextTagCodec.SICK_SYMPTOM_KEYS
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StructuredContextTagDetailPanel(
    tagKey: String,
    details: StructuredHrvTagDetails,
    onDetailsChange: (StructuredHrvTagDetails) -> Unit,
    modifier: Modifier = Modifier
) {
    val spec = resolvePanelSpec(tagKey)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .testTag("morning_hrv_${spec.tagPrefix}_details_panel")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(spec.titleRes),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("morning_hrv_${spec.tagPrefix}_details_title")
            )
            StructuredTagSeveritySelector(
                tagPrefix = spec.tagPrefix,
                selectedSeverity = details.normalizedSeverity,
                onSelectSeverity = { level -> onDetailsChange(details.copy(severity = level)) }
            )
            StructuredTagDetailChipsRow(
                tagPrefix = spec.tagPrefix,
                labelRes = spec.chipsLabelRes,
                isInjured = spec.isInjured,
                canonicalKeys = spec.canonicalKeys,
                selectedKeys = details.detailKeys,
                onToggleKey = { key ->
                    val updated = if (key in details.detailKeys) {
                        details.detailKeys - key
                    } else {
                        details.detailKeys + key
                    }
                    onDetailsChange(details.copy(detailKeys = updated))
                }
            )
            StructuredTagNoteField(
                tagPrefix = spec.tagPrefix,
                note = details.note,
                placeholderRes = spec.placeholderRes,
                onNoteChange = { sanitized -> onDetailsChange(details.copy(note = sanitized)) }
            )
        }
    }
}

@Composable
private fun StructuredTagNoteField(
    tagPrefix: String,
    note: String,
    @StringRes placeholderRes: Int,
    onNoteChange: (String) -> Unit
) {
    OutlinedTextField(
        value = note,
        onValueChange = { raw -> onNoteChange(HrvContextTagCodec.sanitizeNoteInput(raw)) },
        singleLine = true,
        shape = RoundedCornerShape(8.dp),
        textStyle = MaterialTheme.typography.bodyMedium,
        label = {
            Text(
                text = stringResource(R.string.morning_hrv_tag_note_label),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        placeholder = {
            Text(
                text = stringResource(placeholderRes),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        modifier = Modifier
            .fillMaxWidth()
            .testTag("morning_hrv_${tagPrefix}_note_field")
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StructuredTagSeveritySelector(
    tagPrefix: String,
    selectedSeverity: Int,
    onSelectSeverity: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.morning_hrv_tag_severity_label),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .testTag("morning_hrv_${tagPrefix}_severity_selector")
        ) {
            val options = HrvContextTagCodec.SEVERITY_OPTIONS
            options.forEachIndexed { index, level ->
                val isSelected = selectedSeverity == level
                SegmentedButton(
                    selected = isSelected,
                    onClick = { onSelectSeverity(level) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                    icon = {},
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier.testTag("morning_hrv_${tagPrefix}_severity_$level")
                ) {
                    Text(
                        text = stringResource(hrvTagSeverityLabelRes(level)),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun StructuredTagDetailChipsRow(
    tagPrefix: String,
    @StringRes labelRes: Int,
    isInjured: Boolean,
    canonicalKeys: List<String>,
    selectedKeys: Set<String>,
    onToggleKey: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("morning_hrv_${tagPrefix}_details_flow_row")
        ) {
            for (key in canonicalKeys) {
                val labelResId = if (isInjured) injuredRegionLabelRes(key) else sickSymptomLabelRes(key)
                FilterChip(
                    selected = key in selectedKeys,
                    onClick = { onToggleKey(key) },
                    label = {
                        Text(
                            text = stringResource(labelResId),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    modifier = Modifier.testTag("morning_hrv_${tagPrefix}_detail_$key")
                )
            }
        }
    }
}

@Preview(name = "Structured Injured Panel - Light", showBackground = true)
@Composable
private fun StructuredInjuredDetailPanelLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface {
            Column(modifier = Modifier.padding(16.dp)) {
                StructuredContextTagDetailPanel(
                    tagKey = HrvContextTagCodec.TAG_INJURED,
                    details = StructuredHrvTagDetails(
                        severity = HrvContextTagCodec.SEVERITY_MODERATE,
                        detailKeys = setOf(HrvContextTagCodec.REGION_KNEE, HrvContextTagCodec.DETAIL_OTHER),
                        note = "left outer knee, stairs"
                    ),
                    onDetailsChange = {}
                )
            }
        }
    }
}

@Preview(name = "Structured Sick Panel - Dark", showBackground = true)
@Composable
private fun StructuredSickDetailPanelDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true) {
        Surface {
            Column(modifier = Modifier.padding(16.dp)) {
                StructuredContextTagDetailPanel(
                    tagKey = HrvContextTagCodec.TAG_SICK,
                    details = StructuredHrvTagDetails(
                        severity = HrvContextTagCodec.SEVERITY_MILD,
                        detailKeys = setOf(
                            HrvContextTagCodec.SYMPTOM_SORE_THROAT,
                            HrvContextTagCodec.SYMPTOM_FATIGUE
                        ),
                        note = "mild chills"
                    ),
                    onDetailsChange = {}
                )
            }
        }
    }
}

@Preview(name = "Structured Injured & Sick Panels - AMOLED", showBackground = true)
@Composable
private fun StructuredPanelsAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                StructuredContextTagDetailPanel(
                    tagKey = HrvContextTagCodec.TAG_INJURED,
                    details = StructuredHrvTagDetails(
                        severity = HrvContextTagCodec.SEVERITY_SEVERE,
                        detailKeys = setOf(HrvContextTagCodec.REGION_CALF),
                        note = "right soleus"
                    ),
                    onDetailsChange = {}
                )
                HrvContextTagBadgesRow(contextTags = "Injured:s=2;d=calf,Sick:s=1;d=fever,Travel")
            }
        }
    }
}
