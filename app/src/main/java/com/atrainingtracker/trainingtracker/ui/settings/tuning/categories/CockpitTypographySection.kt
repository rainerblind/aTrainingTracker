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

package com.atrainingtracker.trainingtracker.ui.settings.tuning.categories

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CardElevation
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.MyHelper
import com.atrainingtracker.trainingtracker.ui.settings.AppLanguageSettingsHelper
import com.atrainingtracker.trainingtracker.ui.settings.tuning.TuningSegmentedButtonRow
import com.atrainingtracker.trainingtracker.ui.settings.tuning.TuningSliderItem
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldStyle
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldVariant
import com.atrainingtracker.trainingtracker.ui.tracking.typography.CockpitFontFamily
import com.atrainingtracker.trainingtracker.ui.tracking.typography.CockpitFontWeight
import com.atrainingtracker.trainingtracker.ui.tracking.typography.asFontWeight
import com.atrainingtracker.trainingtracker.ui.tracking.typography.CockpitTypography
import java.util.Locale

private const val PREVIEW_SPEED_KMH = 28.5
private const val PERCENT_SCALE = 100f
private const val CORNER_RADIUS_MAX = 20.0f
private const val CORNER_RADIUS_STEPS = 19
private const val BORDER_THICKNESS_MAX = 4.0f
private const val BORDER_THICKNESS_STEPS = 7
private const val BORDER_CONTRAST_STEPS = 9
private const val PREVIEW_CARD_ALPHA = 0.5f
private const val LONG_VALUE_LENGTH_THRESHOLD = 5

/**
 * Cockpit typography & tile design tuning category composable
 * (`REQ-UI-262`, `REQ-UI-258`, `REQ-UI-276`, `REQ-SET-159.4`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CockpitTypographySection(
    cockpitFontFamily: CockpitFontFamily,
    onFontFamilyChange: (CockpitFontFamily) -> Unit,
    cockpitFontWeight: CockpitFontWeight,
    onFontWeightChange: (CockpitFontWeight) -> Unit,
    sensorFieldVariant: SensorFieldVariant = SensorFieldVariant.CLASSIC_SEAMLESS,
    onSensorFieldVariantChange: (SensorFieldVariant) -> Unit = {},
    sensorFieldCornerRadius: Float = 0.0f,
    onCornerRadiusChange: (Float) -> Unit = {},
    sensorFieldBorderThickness: Float = 1.0f,
    onBorderThicknessChange: (Float) -> Unit = {},
    sensorFieldBorderContrast: Float = 0.0f,
    onBorderContrastChange: (Float) -> Unit = {}
) {
    val currentLocale = AppLanguageSettingsHelper.resolvePrimaryLocale(LocalConfiguration.current)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        CockpitFontFamilyDropdown(
            cockpitFontFamily = cockpitFontFamily,
            cockpitFontWeight = cockpitFontWeight,
            onFontFamilyChange = onFontFamilyChange
        )

        TuningSegmentedButtonRow(
            title = stringResource(R.string.tuning_cockpit_font_weight_title),
            options = CockpitFontWeight.entries,
            selectedOption = cockpitFontWeight,
            onOptionSelected = onFontWeightChange,
            labelProvider = { weight -> stringResource(weight.getDisplayNameRes()) }
        )

        SensorFieldVariantDropdown(
            sensorFieldVariant = sensorFieldVariant,
            onVariantSelected = { variant ->
                onSensorFieldVariantChange(variant)
                val baseline = SensorFieldStyle.forVariant(variant)
                onCornerRadiusChange(baseline.cornerRadius.value)
                onBorderThicknessChange(baseline.borderThickness.value)
                onBorderContrastChange(baseline.borderContrast)
            }
        )

        CockpitGeometrySliders(
            currentLocale = currentLocale,
            sensorFieldCornerRadius = sensorFieldCornerRadius,
            onCornerRadiusChange = onCornerRadiusChange,
            sensorFieldBorderThickness = sensorFieldBorderThickness,
            onBorderThicknessChange = onBorderThicknessChange,
            sensorFieldBorderContrast = sensorFieldBorderContrast,
            onBorderContrastChange = onBorderContrastChange
        )

        CockpitLivePreviewCard(
            currentLocale = currentLocale,
            cockpitFontFamily = cockpitFontFamily,
            cockpitFontWeight = cockpitFontWeight,
            sensorFieldVariant = sensorFieldVariant,
            sensorFieldCornerRadius = sensorFieldCornerRadius,
            sensorFieldBorderThickness = sensorFieldBorderThickness,
            sensorFieldBorderContrast = sensorFieldBorderContrast
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CockpitFontFamilyDropdown(
    cockpitFontFamily: CockpitFontFamily,
    cockpitFontWeight: CockpitFontWeight,
    onFontFamilyChange: (CockpitFontFamily) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = stringResource(R.string.tuning_cockpit_font_family_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        var expanded by remember { mutableStateOf(false) }
        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = !expanded }
        ) {
            OutlinedTextField(
                value = stringResource(cockpitFontFamily.getDisplayNameRes()),
                onValueChange = {},
                readOnly = true,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                modifier = Modifier
                    .fillMaxWidth()
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled = true),
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    fontFamily = CockpitTypography.resolveFontFamily(cockpitFontFamily),
                    fontWeight = cockpitFontWeight.asFontWeight()
                )
            )
            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.heightIn(max = 360.dp)
            ) {
                CockpitFontFamily.entries.forEach { family ->
                    val itemFontFamily = remember(family) { CockpitTypography.resolveFontFamily(family) }
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(family.getDisplayNameRes()),
                                fontFamily = itemFontFamily,
                                fontWeight = cockpitFontWeight.asFontWeight()
                            )
                        },
                        onClick = {
                            onFontFamilyChange(family)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SensorFieldVariantDropdown(
    sensorFieldVariant: SensorFieldVariant,
    onVariantSelected: (SensorFieldVariant) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = stringResource(R.string.tuning_sensor_field_variant_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        var variantExpanded by remember { mutableStateOf(false) }
        ExposedDropdownMenuBox(
            expanded = variantExpanded,
            onExpandedChange = { variantExpanded = !variantExpanded }
        ) {
            OutlinedTextField(
                value = stringResource(sensorFieldVariant.titleResId),
                onValueChange = {},
                readOnly = true,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = variantExpanded) },
                modifier = Modifier
                    .fillMaxWidth()
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled = true)
            )
            ExposedDropdownMenu(
                expanded = variantExpanded,
                onDismissRequest = { variantExpanded = false },
                modifier = Modifier.heightIn(max = 360.dp)
            ) {
                SensorFieldVariant.entries.forEach { variant ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(variant.titleResId),
                                fontWeight = if (sensorFieldVariant == variant) {
                                    FontWeight.Bold
                                } else {
                                    FontWeight.Normal
                                }
                            )
                        },
                        onClick = {
                            onVariantSelected(variant)
                            variantExpanded = false
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun CockpitGeometrySliders(
    currentLocale: Locale,
    sensorFieldCornerRadius: Float,
    onCornerRadiusChange: (Float) -> Unit,
    sensorFieldBorderThickness: Float,
    onBorderThicknessChange: (Float) -> Unit,
    sensorFieldBorderContrast: Float,
    onBorderContrastChange: (Float) -> Unit
) {
    TuningSliderItem(
        title = stringResource(R.string.tuning_sensor_field_corner_radius_title),
        valueText = String.format(currentLocale, "%.0f dp", sensorFieldCornerRadius),
        helperText = stringResource(R.string.tuning_sensor_field_corner_radius_desc),
        defaultText = stringResource(R.string.tuning_sensor_field_corner_radius_default),
        value = sensorFieldCornerRadius,
        onValueChange = onCornerRadiusChange,
        valueRange = 0.0f..CORNER_RADIUS_MAX,
        steps = CORNER_RADIUS_STEPS
    )
    TuningSliderItem(
        title = stringResource(R.string.tuning_sensor_field_border_thickness_title),
        valueText = String.format(currentLocale, "%.1f dp", sensorFieldBorderThickness),
        helperText = stringResource(R.string.tuning_sensor_field_border_thickness_desc),
        defaultText = stringResource(R.string.tuning_sensor_field_border_thickness_default),
        value = sensorFieldBorderThickness,
        onValueChange = onBorderThicknessChange,
        valueRange = 0.0f..BORDER_THICKNESS_MAX,
        steps = BORDER_THICKNESS_STEPS
    )
    TuningSliderItem(
        title = stringResource(R.string.tuning_sensor_field_border_contrast_title),
        valueText = String.format(currentLocale, "%.0f%%", sensorFieldBorderContrast * PERCENT_SCALE),
        helperText = stringResource(R.string.tuning_sensor_field_border_contrast_desc),
        defaultText = stringResource(R.string.tuning_sensor_field_border_contrast_default),
        value = sensorFieldBorderContrast,
        onValueChange = onBorderContrastChange,
        valueRange = 0.0f..1.0f,
        steps = BORDER_CONTRAST_STEPS
    )
}

@Composable
private fun CockpitLivePreviewCard(
    currentLocale: Locale,
    cockpitFontFamily: CockpitFontFamily,
    cockpitFontWeight: CockpitFontWeight,
    sensorFieldVariant: SensorFieldVariant,
    sensorFieldCornerRadius: Float,
    sensorFieldBorderThickness: Float,
    sensorFieldBorderContrast: Float
) {
    val previewFamily = remember(cockpitFontFamily) { CockpitTypography.resolveFontFamily(cockpitFontFamily) }
    val previewWeight = cockpitFontWeight.asFontWeight()
    val isDarkTheme = isSystemInDarkTheme()
    val baseStyle = remember(sensorFieldVariant) { SensorFieldStyle.forVariant(sensorFieldVariant) }
    val tileShape = remember(sensorFieldCornerRadius) { SensorFieldStyle.resolveShape(sensorFieldCornerRadius.dp) }
    val tileBorder = remember(sensorFieldBorderThickness, sensorFieldBorderContrast, isDarkTheme) {
        SensorFieldStyle.resolveBorder(sensorFieldBorderThickness.dp, sensorFieldBorderContrast, isDarkTheme)
    }
    val tileElevation = CardDefaults.cardElevation(
        defaultElevation = if (baseStyle.defaultElevation > 0.dp) baseStyle.defaultElevation else 0.dp
    )
    val effectiveSpacing = remember(sensorFieldVariant, sensorFieldCornerRadius, sensorFieldBorderThickness) {
        SensorFieldStyle.resolveGridSpacing(
            variant = sensorFieldVariant,
            cornerRadius = sensorFieldCornerRadius.dp,
            borderThickness = sensorFieldBorderThickness.dp
        )
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = PREVIEW_CARD_ALPHA)
        ),
        shape = RoundedCornerShape(10.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.tuning_cockpit_preview_title),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            CockpitPreviewTilesRow(
                currentLocale = currentLocale,
                effectiveSpacing = effectiveSpacing,
                tileShape = tileShape,
                tileBorder = tileBorder,
                borderThickness = sensorFieldBorderThickness.dp,
                tileElevation = tileElevation,
                previewFamily = previewFamily,
                previewWeight = previewWeight
            )
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun CockpitPreviewTilesRow(
    currentLocale: Locale,
    effectiveSpacing: Dp,
    tileShape: Shape,
    tileBorder: BorderStroke?,
    borderThickness: Dp,
    tileElevation: CardElevation,
    previewFamily: FontFamily,
    previewWeight: FontWeight
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (effectiveSpacing > 0.dp) {
            Arrangement.spacedBy(effectiveSpacing, Alignment.CenterHorizontally)
        } else {
            Arrangement.Center
        },
        verticalAlignment = Alignment.CenterVertically
    ) {
        val hrUnit = stringResource(R.string.units_heart_rate)
        val speedUnit = stringResource(MyHelper.getShortUnitsId(SensorType.SPEED_mps))
        val timeUnit = stringResource(R.string.tuning_cockpit_preview_time_unit)
        PreviewCockpitTile(
            modifier = Modifier.weight(1f),
            shape = tileShape,
            border = tileBorder,
            borderThickness = borderThickness,
            elevation = tileElevation,
            value = "148",
            unit = hrUnit,
            previewFamily = previewFamily,
            previewWeight = previewWeight
        )
        PreviewCockpitTile(
            modifier = Modifier.weight(1f),
            shape = tileShape,
            border = tileBorder,
            borderThickness = borderThickness,
            elevation = tileElevation,
            value = String.format(currentLocale, "%.1f", PREVIEW_SPEED_KMH),
            unit = speedUnit,
            previewFamily = previewFamily,
            previewWeight = previewWeight
        )
        PreviewCockpitTile(
            modifier = Modifier.weight(1f),
            shape = tileShape,
            border = tileBorder,
            borderThickness = borderThickness,
            elevation = tileElevation,
            value = "1:24:35",
            unit = timeUnit,
            previewFamily = previewFamily,
            previewWeight = previewWeight
        )
    }
}

@Composable
private fun PreviewCockpitTile(
    modifier: Modifier = Modifier,
    shape: Shape,
    border: BorderStroke?,
    borderThickness: Dp = 1.dp,
    elevation: CardElevation,
    value: String,
    unit: String,
    previewFamily: FontFamily,
    previewWeight: FontWeight
) {
    Card(
        modifier = modifier,
        shape = shape,
        border = border,
        elevation = elevation,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        val hPadding = (4.dp + borderThickness / 2f).coerceAtLeast(4.dp)
        val vPadding = (8.dp + borderThickness / 2f).coerceAtLeast(8.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = vPadding, horizontal = hPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = value,
                fontFamily = previewFamily,
                fontWeight = previewWeight,
                fontSize = if (value.length > LONG_VALUE_LENGTH_THRESHOLD) 18.sp else 22.sp,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = unit,
                fontFamily = previewFamily,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Preview(name = "CockpitTypographySection - Light", showBackground = true)
@Preview(name = "CockpitTypographySection - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun CockpitTypographySectionPreview() {
    ATrainingTrackerTheme {
        Surface {
            CockpitTypographySection(
                cockpitFontFamily = CockpitFontFamily.SYSTEM_DEFAULT,
                onFontFamilyChange = {},
                cockpitFontWeight = CockpitFontWeight.BOLD,
                onFontWeightChange = {}
            )
        }
    }
}
