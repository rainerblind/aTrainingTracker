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

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.AthleteMetricType
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore.ZoneType
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.zones.ValidationResult
import com.atrainingtracker.trainingtracker.zones.ZoneNumberParser
import com.atrainingtracker.trainingtracker.zones.ZoneValidator
import java.util.Locale
import kotlin.math.abs

private const val W_PRIME_SYNC_EPSILON = 0.05

/**
 * Snapshot of current threshold values rendered inside [PhysiologicalThresholdsCard] (`REQ-SET-136.1`).
 */
data class ZoneThresholdsValues(
    val ftp: Int? = null,
    val cp: Int? = null,
    val wPrimeKj: Float? = null,
    val lt1PwrBike: Int? = null,
    val hrMax: Int? = null,
    val hrRest: Int? = null,
    val lthr: Int? = null,
    val lt1Hr: Int? = null
)

@Stable
private class ThresholdCardDraftState(
    val zoneType: ZoneType,
    initialValues: ZoneThresholdsValues
) {
    var ftpText by mutableStateOf(initialValues.ftp?.toString() ?: "")
    var cpText by mutableStateOf(initialValues.cp?.toString() ?: "")
    var wPrimeText by mutableStateOf(initialValues.wPrimeKj?.let(::formatDecimal) ?: "")
    var lt1PwrText by mutableStateOf(initialValues.lt1PwrBike?.toString() ?: "")
    var hrMaxText by mutableStateOf(initialValues.hrMax?.toString() ?: "")
    var hrRestText by mutableStateOf(initialValues.hrRest?.toString() ?: "")
    var lthrText by mutableStateOf(initialValues.lthr?.toString() ?: "")
    var lt1HrText by mutableStateOf(initialValues.lt1Hr?.toString() ?: "")

    val pendingEdits = LinkedHashMap<AthleteMetricType, Double>()
    val hrMaxMetricType: AthleteMetricType =
        if (zoneType == ZoneType.HR_RUN) AthleteMetricType.HR_MAX_RUN_BPM else AthleteMetricType.HR_MAX_BIKE_BPM
    val lthrMetricType: AthleteMetricType =
        if (zoneType == ZoneType.HR_RUN) AthleteMetricType.LTHR_RUN_BPM else AthleteMetricType.LTHR_BIKE_BPM
    val lt1HrMetricType: AthleteMetricType =
        if (zoneType == ZoneType.HR_RUN) AthleteMetricType.LT1_HR_RUN_BPM else AthleteMetricType.LT1_HR_BIKE_BPM

    fun textFor(metricType: AthleteMetricType): String = when (metricType) {
        AthleteMetricType.FTP_WATTS -> ftpText
        AthleteMetricType.CP_WATTS -> cpText
        AthleteMetricType.W_PRIME_KJ -> wPrimeText
        AthleteMetricType.LT1_PWR_BIKE_WATTS -> lt1PwrText
        AthleteMetricType.HR_MAX_RUN_BPM, AthleteMetricType.HR_MAX_BIKE_BPM -> hrMaxText
        AthleteMetricType.HR_REST_BPM -> hrRestText
        AthleteMetricType.LTHR_RUN_BPM, AthleteMetricType.LTHR_BIKE_BPM -> lthrText
        AthleteMetricType.LT1_HR_RUN_BPM, AthleteMetricType.LT1_HR_BIKE_BPM -> lt1HrText
        AthleteMetricType.WEIGHT_KG -> ""
    }

    fun isFieldTextInvalid(type: AthleteMetricType, text: String): Boolean =
        text.isNotBlank() && (parseDecimal(text)?.let { !type.isValidMetricValue(it) } ?: true)

    fun computeCrossFieldErrorResId(): Int? = if (zoneType == ZoneType.PWR_BIKE) {
        (ZoneValidator.validatePowerThresholds(
            ftp = ZoneNumberParser.parseIntOrNull(ftpText),
            cp = ZoneNumberParser.parseIntOrNull(cpText),
            wPrimeKj = parseDecimal(wPrimeText),
            lt1Power = ZoneNumberParser.parseIntOrNull(lt1PwrText)
        ) as? ValidationResult.Invalid)?.errorResId
    } else {
        (ZoneValidator.validateHeartRateThresholds(
            hrMax = ZoneNumberParser.parseIntOrNull(hrMaxText),
            hrRest = ZoneNumberParser.parseIntOrNull(hrRestText),
            lthr = ZoneNumberParser.parseIntOrNull(lthrText),
            lt1Hr = ZoneNumberParser.parseIntOrNull(lt1HrText)
        ) as? ValidationResult.Invalid)?.errorResId
    }

    fun onFieldEdited(
        metricType: AthleteMetricType,
        raw: String,
        onSaveThreshold: (AthleteMetricType, Double) -> Unit
    ) {
        when (metricType) {
            AthleteMetricType.FTP_WATTS -> ftpText = raw
            AthleteMetricType.CP_WATTS -> cpText = raw
            AthleteMetricType.W_PRIME_KJ -> wPrimeText = raw
            AthleteMetricType.LT1_PWR_BIKE_WATTS -> lt1PwrText = raw
            AthleteMetricType.HR_MAX_RUN_BPM, AthleteMetricType.HR_MAX_BIKE_BPM -> hrMaxText = raw
            AthleteMetricType.HR_REST_BPM -> hrRestText = raw
            AthleteMetricType.LTHR_RUN_BPM, AthleteMetricType.LTHR_BIKE_BPM -> lthrText = raw
            AthleteMetricType.LT1_HR_RUN_BPM, AthleteMetricType.LT1_HR_BIKE_BPM -> lt1HrText = raw
            AthleteMetricType.WEIGHT_KG -> return
        }
        val parsed = if (metricType == AthleteMetricType.W_PRIME_KJ) {
            parseDecimal(raw)
        } else {
            ZoneNumberParser.parseIntOrNull(raw)?.toDouble()
        }
        if (parsed != null && metricType.isValidMetricValue(parsed)) {
            pendingEdits[metricType] = parsed
        } else {
            pendingEdits.remove(metricType)
        }
        tryFlushEdits(onSaveThreshold)
    }

    fun applyEstimatedCpAndWPrime(estCp: Int, estWPrime: Double) {
        pendingEdits.remove(AthleteMetricType.CP_WATTS)
        pendingEdits.remove(AthleteMetricType.W_PRIME_KJ)
        cpText = estCp.toString()
        wPrimeText = formatDecimal(estWPrime.toFloat())
    }

    fun syncIntIfUnedited(metricType: AthleteMetricType, incoming: Int?, current: String, setter: (String) -> Unit) {
        if (metricType !in pendingEdits && incoming != null && ZoneNumberParser.parseIntOrNull(current) != incoming) {
            setter(incoming.toString())
        }
    }

    fun syncWPrimeIfUnedited(incoming: Float?) {
        if (AthleteMetricType.W_PRIME_KJ in pendingEdits || incoming == null) return
        val currentParsed = parseDecimal(wPrimeText)
        val differs = currentParsed == null || abs(currentParsed - incoming) > W_PRIME_SYNC_EPSILON
        if (differs) {
            wPrimeText = formatDecimal(incoming)
        }
    }

    private fun tryFlushEdits(onSaveThreshold: (AthleteMetricType, Double) -> Unit) {
        val isValid = if (zoneType == ZoneType.PWR_BIKE) {
            val hasParseError = isFieldTextInvalid(AthleteMetricType.FTP_WATTS, ftpText) ||
                isFieldTextInvalid(AthleteMetricType.CP_WATTS, cpText) ||
                isFieldTextInvalid(AthleteMetricType.W_PRIME_KJ, wPrimeText) ||
                isFieldTextInvalid(AthleteMetricType.LT1_PWR_BIKE_WATTS, lt1PwrText)
            !hasParseError && computeCrossFieldErrorResId() == null
        } else {
            val hasParseError = isFieldTextInvalid(hrMaxMetricType, hrMaxText) ||
                isFieldTextInvalid(AthleteMetricType.HR_REST_BPM, hrRestText) ||
                isFieldTextInvalid(lthrMetricType, lthrText) ||
                isFieldTextInvalid(lt1HrMetricType, lt1HrText)
            !hasParseError && computeCrossFieldErrorResId() == null
        }
        if (isValid) {
            val toCommit = pendingEdits.entries.toList()
            pendingEdits.clear()
            toCommit.forEach { (metric, value) -> onSaveThreshold(metric, value) }
        }
    }

    private fun parseDecimal(raw: String): Double? = raw.trim().replace(',', '.').toDoubleOrNull()
    private fun formatDecimal(value: Float): String = String.format(Locale.getDefault(), "%.1f", value)
}

/**
 * Pure gating & ordering helper resolving which physiological threshold inputs are visible
 * and in strictly ascending left-to-right order (low -> high) (`REQ-SET-136.1`, `ATT-9767`, `ATT-9807`).
 */
fun resolveVisibleThresholdFields(
    zoneType: ZoneType,
    tuningConfig: TuningConfig,
    showAdvancedThresholds: Boolean = false,
    hasStoredLthr: Boolean = false
): List<AthleteMetricType> = when (zoneType) {
    ZoneType.PWR_BIKE -> buildList {
        val hasCorePower = tuningConfig.enableCogganPowerMetrics || tuningConfig.enableCriticalPowerModel
        if (showAdvancedThresholds && hasCorePower) {
            add(AthleteMetricType.LT1_PWR_BIKE_WATTS)
        }
        if (tuningConfig.enableCogganPowerMetrics) add(AthleteMetricType.FTP_WATTS)
        if (tuningConfig.enableCriticalPowerModel) {
            add(AthleteMetricType.CP_WATTS)
            add(AthleteMetricType.W_PRIME_KJ)
        }
    }
    ZoneType.HR_RUN,
    ZoneType.HR_BIKE -> buildList {
        val isRun = zoneType == ZoneType.HR_RUN
        val hrMaxType = if (isRun) AthleteMetricType.HR_MAX_RUN_BPM else AthleteMetricType.HR_MAX_BIKE_BPM
        val lt1Type = if (isRun) AthleteMetricType.LT1_HR_RUN_BPM else AthleteMetricType.LT1_HR_BIKE_BPM
        val lthrType = if (isRun) AthleteMetricType.LTHR_RUN_BPM else AthleteMetricType.LTHR_BIKE_BPM
        add(AthleteMetricType.HR_REST_BPM)
        add(hrMaxType)
        if (showAdvancedThresholds) {
            add(lt1Type)
            add(lthrType)
        } else if (tuningConfig.enablePmcModel || hasStoredLthr) {
            add(lthrType)
        }
    }
}

/**
 * Resolves the localized label resource for [metricType] given [visibleFields] (`REQ-SET-136.1`, `ATT-9807`).
 */
fun resolveThresholdFieldLabelRes(
    metricType: AthleteMetricType,
    visibleFields: List<AthleteMetricType>
): Int = when (metricType) {
    AthleteMetricType.FTP_WATTS -> R.string.zone_thresholds_field_ftp
    AthleteMetricType.CP_WATTS -> R.string.zone_thresholds_field_cp
    AthleteMetricType.W_PRIME_KJ -> R.string.zone_thresholds_field_w_prime
    AthleteMetricType.LT1_PWR_BIKE_WATTS -> R.string.zone_thresholds_field_lt1_pwr
    AthleteMetricType.HR_MAX_RUN_BPM,
    AthleteMetricType.HR_MAX_BIKE_BPM -> R.string.zone_thresholds_field_hr_max
    AthleteMetricType.HR_REST_BPM -> R.string.zone_thresholds_field_hr_rest
    AthleteMetricType.LTHR_RUN_BPM ->
        if (AthleteMetricType.LT1_HR_RUN_BPM in visibleFields) {
            R.string.zone_thresholds_field_lthr
        } else {
            R.string.zone_thresholds_field_lthr_only
        }
    AthleteMetricType.LTHR_BIKE_BPM ->
        if (AthleteMetricType.LT1_HR_BIKE_BPM in visibleFields) {
            R.string.zone_thresholds_field_lthr
        } else {
            R.string.zone_thresholds_field_lthr_only
        }
    AthleteMetricType.LT1_HR_RUN_BPM,
    AthleteMetricType.LT1_HR_BIKE_BPM -> R.string.zone_thresholds_field_lt1_hr
    AthleteMetricType.WEIGHT_KG -> R.string.athlete_profile_metric_weight
}

/**
 * Unified Expert-gated **Physiological Thresholds** card embedded at the top of each Zones tab
 * (`REQ-SET-136.1`–`.3`, `REQ-SET-159.3`).
 */
@Composable
fun PhysiologicalThresholdsCard(
    zoneType: ZoneType,
    tuningConfig: TuningConfig,
    values: ZoneThresholdsValues,
    onSaveThreshold: (AthleteMetricType, Double) -> Unit,
    onSaveCpAndWPrime: (Int, Double) -> Unit,
    onOpenRecalculateDialog: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hasStoredLt1 = if (zoneType == ZoneType.PWR_BIKE) values.lt1PwrBike != null else values.lt1Hr != null
    val hasStoredLthr = zoneType != ZoneType.PWR_BIKE && values.lthr != null
    var userToggledAdvanced by remember(zoneType) { mutableStateOf(false) }
    var showAdvancedThresholds by remember(zoneType) { mutableStateOf(hasStoredLt1) }
    LaunchedEffect(zoneType, hasStoredLt1) {
        if (!userToggledAdvanced && hasStoredLt1 && !showAdvancedThresholds) {
            showAdvancedThresholds = true
        }
    }

    val visibleFields = remember(zoneType, tuningConfig, showAdvancedThresholds, hasStoredLthr) {
        resolveVisibleThresholdFields(zoneType, tuningConfig, showAdvancedThresholds, hasStoredLthr)
    }
    if (visibleFields.isEmpty()) return

    val draft = remember(zoneType) { ThresholdCardDraftState(zoneType, values) }
    SyncThresholdDraftEffects(draft = draft, values = values)

    var showCpEstimatorDialog by remember { mutableStateOf(false) }
    var showThresholdsInfoSheet by remember { mutableStateOf(false) }
    val isLtVisible = remember(visibleFields) { visibleFields.any(::isLt1Metric) }

    PhysiologicalThresholdsCardBody(
        zoneType = zoneType,
        tuningConfig = tuningConfig,
        visibleFields = visibleFields,
        draft = draft,
        isLtVisible = isLtVisible,
        showAdvancedThresholds = showAdvancedThresholds,
        onToggleAdvanced = {
            userToggledAdvanced = true
            showAdvancedThresholds = !showAdvancedThresholds
        },
        onSaveThreshold = onSaveThreshold,
        onOpenInfoSheet = { showThresholdsInfoSheet = true },
        onOpenCpEstimator = { showCpEstimatorDialog = true },
        onOpenRecalculateDialog = onOpenRecalculateDialog,
        modifier = modifier
    )
    PhysiologicalThresholdsCardDialogs(
        zoneType = zoneType,
        showCpEstimatorDialog = showCpEstimatorDialog,
        showThresholdsInfoSheet = showThresholdsInfoSheet,
        onDismissCpEstimator = { showCpEstimatorDialog = false },
        onApplyCpEstimator = { estCp, estWPrime ->
            draft.applyEstimatedCpAndWPrime(estCp, estWPrime)
            onSaveCpAndWPrime(estCp, estWPrime)
            showCpEstimatorDialog = false
        },
        onDismissInfoSheet = { showThresholdsInfoSheet = false }
    )
}

@Composable
private fun PhysiologicalThresholdsCardBody(
    zoneType: ZoneType,
    tuningConfig: TuningConfig,
    visibleFields: List<AthleteMetricType>,
    draft: ThresholdCardDraftState,
    isLtVisible: Boolean,
    showAdvancedThresholds: Boolean,
    onToggleAdvanced: () -> Unit,
    onSaveThreshold: (AthleteMetricType, Double) -> Unit,
    onOpenInfoSheet: () -> Unit,
    onOpenCpEstimator: () -> Unit,
    onOpenRecalculateDialog: () -> Unit,
    modifier: Modifier = Modifier
) {
    val crossFieldErrorResId = draft.computeCrossFieldErrorResId()
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("PhysiologicalThresholdsCard_${zoneType.name}"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ThresholdsCardHeader(onInfoClick = onOpenInfoSheet)
            ThresholdsFieldsGrid(
                visibleFields = visibleFields,
                draft = draft,
                crossFieldErrorResId = crossFieldErrorResId,
                onSaveThreshold = onSaveThreshold
            )
            if (isLtVisible) {
                ThresholdsLtInfoBanner(zoneType = zoneType)
            }
            ThresholdsAdvancedToggleRow(
                zoneType = zoneType,
                expanded = showAdvancedThresholds,
                onToggle = onToggleAdvanced
            )
            if (crossFieldErrorResId != null) {
                ThresholdValidationErrorText(errorResId = crossFieldErrorResId)
            }
            ThresholdsActionButtons(
                showCpEstimator = zoneType == ZoneType.PWR_BIKE && tuningConfig.enableCriticalPowerModel,
                onOpenCpEstimator = onOpenCpEstimator,
                onOpenRecalculateDialog = onOpenRecalculateDialog
            )
        }
    }
}

@Composable
private fun PhysiologicalThresholdsCardDialogs(
    zoneType: ZoneType,
    showCpEstimatorDialog: Boolean,
    showThresholdsInfoSheet: Boolean,
    onDismissCpEstimator: () -> Unit,
    onApplyCpEstimator: (Int, Double) -> Unit,
    onDismissInfoSheet: () -> Unit
) {
    if (showCpEstimatorDialog) {
        CpWPrimeEstimatorDialog(
            onDismiss = onDismissCpEstimator,
            onApply = onApplyCpEstimator
        )
    }
    if (showThresholdsInfoSheet) {
        ThresholdsInfoBottomSheet(zoneType = zoneType, onDismiss = onDismissInfoSheet)
    }
}

private fun isLt1Metric(type: AthleteMetricType): Boolean =
    type == AthleteMetricType.LT1_HR_RUN_BPM ||
        type == AthleteMetricType.LT1_HR_BIKE_BPM ||
        type == AthleteMetricType.LT1_PWR_BIKE_WATTS

@Composable
private fun SyncThresholdDraftEffects(
    draft: ThresholdCardDraftState,
    values: ZoneThresholdsValues
) {
    LaunchedEffect(values.ftp) {
        draft.syncIntIfUnedited(AthleteMetricType.FTP_WATTS, values.ftp, draft.ftpText) { draft.ftpText = it }
    }
    LaunchedEffect(values.cp) {
        draft.syncIntIfUnedited(AthleteMetricType.CP_WATTS, values.cp, draft.cpText) { draft.cpText = it }
    }
    LaunchedEffect(values.wPrimeKj) { draft.syncWPrimeIfUnedited(values.wPrimeKj) }
    LaunchedEffect(values.lt1PwrBike) {
        draft.syncIntIfUnedited(AthleteMetricType.LT1_PWR_BIKE_WATTS, values.lt1PwrBike, draft.lt1PwrText) {
            draft.lt1PwrText = it
        }
    }
    LaunchedEffect(values.hrMax) {
        draft.syncIntIfUnedited(draft.hrMaxMetricType, values.hrMax, draft.hrMaxText) { draft.hrMaxText = it }
    }
    LaunchedEffect(values.hrRest) {
        draft.syncIntIfUnedited(AthleteMetricType.HR_REST_BPM, values.hrRest, draft.hrRestText) {
            draft.hrRestText = it
        }
    }
    LaunchedEffect(values.lthr) {
        draft.syncIntIfUnedited(draft.lthrMetricType, values.lthr, draft.lthrText) { draft.lthrText = it }
    }
    LaunchedEffect(values.lt1Hr) {
        draft.syncIntIfUnedited(draft.lt1HrMetricType, values.lt1Hr, draft.lt1HrText) { draft.lt1HrText = it }
    }
}

@Composable
private fun ThresholdsCardHeader(onInfoClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = stringResource(R.string.zone_thresholds_card_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stringResource(R.string.zone_thresholds_card_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        IconButton(
            onClick = onInfoClick,
            modifier = Modifier.testTag("thresholds_info_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                contentDescription = stringResource(R.string.zone_thresholds_info_cd),
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun ThresholdsFieldsGrid(
    visibleFields: List<AthleteMetricType>,
    draft: ThresholdCardDraftState,
    crossFieldErrorResId: Int?,
    onSaveThreshold: (AthleteMetricType, Double) -> Unit
) {
    visibleFields.chunked(2).forEach { rowFields ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            rowFields.forEach { metricType ->
                val textVal = draft.textFor(metricType)
                val fieldInvalid = draft.isFieldTextInvalid(metricType, textVal)
                ThresholdNumericField(
                    metricType = metricType,
                    labelRes = resolveThresholdFieldLabelRes(metricType, visibleFields),
                    value = textVal,
                    onValueChange = { raw -> draft.onFieldEdited(metricType, raw, onSaveThreshold) },
                    isError = fieldInvalid || (crossFieldErrorResId != null && textVal.isNotBlank()),
                    modifier = Modifier.weight(1f)
                )
            }
            if (rowFields.size == 1) {
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ThresholdsLtInfoBanner(zoneType: ZoneType) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("thresholds_lt_info_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(16.dp)
            )
            Text(
                text = stringResource(
                    if (zoneType == ZoneType.PWR_BIKE) {
                        R.string.zone_thresholds_lt_hint_pwr
                    } else {
                        R.string.zone_thresholds_lt_hint_hr
                    }
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ThresholdsAdvancedToggleRow(
    zoneType: ZoneType,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onToggle)
            .defaultMinSize(minHeight = 48.dp)
            .padding(horizontal = 4.dp, vertical = 6.dp)
            .testTag("toggle_advanced_thresholds"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = stringResource(
                if (zoneType == ZoneType.PWR_BIKE) {
                    R.string.zone_thresholds_advanced_toggle_pwr
                } else {
                    R.string.zone_thresholds_advanced_toggle_hr
                }
            ),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun ThresholdValidationErrorText(errorResId: Int) {
    val rangeMetric = when (errorResId) {
        R.string.zone_calc_error_ftp_range -> AthleteMetricType.FTP_WATTS
        R.string.zone_thresholds_error_cp_range -> AthleteMetricType.CP_WATTS
        R.string.zone_thresholds_error_lt1_pwr_range -> AthleteMetricType.LT1_PWR_BIKE_WATTS
        R.string.zone_calc_error_hr_max_range -> AthleteMetricType.HR_MAX_RUN_BPM
        R.string.zone_calc_error_hr_rest_range -> AthleteMetricType.HR_REST_BPM
        R.string.zone_calc_error_lthr_range -> AthleteMetricType.LTHR_RUN_BPM
        R.string.zone_calc_error_lt1_hr_range -> AthleteMetricType.LT1_HR_RUN_BPM
        else -> null
    }
    val errorText = if (rangeMetric != null) {
        stringResource(errorResId, rangeMetric.minMetricValue.toInt(), rangeMetric.maxMetricValue.toInt())
    } else {
        stringResource(errorResId)
    }
    Text(
        text = errorText,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.testTag("threshold_validation_error")
    )
}

@Composable
private fun ThresholdsActionButtons(
    showCpEstimator: Boolean,
    onOpenCpEstimator: () -> Unit,
    onOpenRecalculateDialog: () -> Unit
) {
    if (showCpEstimator) {
        OutlinedButton(
            onClick = onOpenCpEstimator,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("open_cp_estimator_button")
        ) {
            Icon(imageVector = Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.zone_thresholds_open_cp_estimator),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
    FilledTonalButton(
        onClick = onOpenRecalculateDialog,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("recalculate_zones_cta")
    ) {
        Icon(imageVector = Icons.Default.Calculate, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.zone_thresholds_recalculate_cta),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ThresholdNumericField(
    metricType: AthleteMetricType,
    labelRes: Int,
    value: String,
    onValueChange: (String) -> Unit,
    isError: Boolean,
    modifier: Modifier = Modifier
) {
    val unitText = when (metricType) {
        AthleteMetricType.FTP_WATTS,
        AthleteMetricType.CP_WATTS,
        AthleteMetricType.LT1_PWR_BIKE_WATTS -> stringResource(R.string.unit_watt)
        AthleteMetricType.W_PRIME_KJ -> stringResource(R.string.athlete_profile_unit_kj)
        else -> stringResource(R.string.units_heart_rate)
    }
    val keyboardType = if (metricType == AthleteMetricType.W_PRIME_KJ) KeyboardType.Decimal else KeyboardType.Number

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = {
            Text(
                text = stringResource(labelRes),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        suffix = { Text(unitText) },
        singleLine = true,
        isError = isError,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = modifier.testTag("threshold_input_${metricType.name}")
    )
}

@Preview(showBackground = true, name = "PhysiologicalThresholds - Power All Models Light")
@Composable
private fun PhysiologicalThresholdsPowerLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        PhysiologicalThresholdsCard(
            zoneType = ZoneType.PWR_BIKE,
            tuningConfig = TuningConfig(enableCogganPowerMetrics = true, enableCriticalPowerModel = true),
            values = ZoneThresholdsValues(ftp = 280, cp = 272, wPrimeKj = 19.5f, lt1PwrBike = 215),
            onSaveThreshold = { _, _ -> },
            onSaveCpAndWPrime = { _, _ -> },
            onOpenRecalculateDialog = {}
        )
    }
}

@Preview(showBackground = true, name = "PhysiologicalThresholds - HR Run PMC Default Light")
@Composable
private fun PhysiologicalThresholdsHrPmcDefaultLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        PhysiologicalThresholdsCard(
            zoneType = ZoneType.HR_RUN,
            tuningConfig = TuningConfig(enablePmcModel = true),
            values = ZoneThresholdsValues(hrMax = 192, hrRest = 50, lthr = 172, lt1Hr = null),
            onSaveThreshold = { _, _ -> },
            onSaveCpAndWPrime = { _, _ -> },
            onOpenRecalculateDialog = {}
        )
    }
}

@Preview(showBackground = true, name = "PhysiologicalThresholds - HR Run Expanded Dark AMOLED")
@Composable
private fun PhysiologicalThresholdsHrDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        PhysiologicalThresholdsCard(
            zoneType = ZoneType.HR_RUN,
            tuningConfig = TuningConfig(enablePmcModel = true),
            values = ZoneThresholdsValues(hrMax = 192, hrRest = 50, lthr = 172, lt1Hr = 148),
            onSaveThreshold = { _, _ -> },
            onSaveCpAndWPrime = { _, _ -> },
            onOpenRecalculateDialog = {}
        )
    }
}
