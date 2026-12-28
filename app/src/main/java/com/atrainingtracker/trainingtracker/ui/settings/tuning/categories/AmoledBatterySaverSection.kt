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

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.ui.settings.AppLanguageSettingsHelper
import com.atrainingtracker.trainingtracker.ui.settings.tuning.TuningSliderItem
import kotlin.math.roundToInt

private const val PERCENT_SCALE = 100

/**
 * AMOLED battery saver & brightness tuning category composable (REQ-UI-262).
 * Encapsulates dimming factors, slope thresholds, wakeup duration, and downward delays.
 */
@Composable
fun AmoledBatterySaverSection(
    fullDimFactor: Float,
    onFullDimChange: (Float) -> Unit,
    mediumDimFactor: Float,
    onMediumDimChange: (Float) -> Unit,
    slopeFlat: Float,
    onSlopeFlatChange: (Float) -> Unit,
    slopeSteep: Float,
    onSlopeSteepChange: (Float) -> Unit,
    wakeupSec: Int,
    onWakeupSecChange: (Int) -> Unit,
    downwardDelaySec: Int,
    onDownwardDelayChange: (Int) -> Unit
) {
    val currentLocale = AppLanguageSettingsHelper.resolvePrimaryLocale(LocalConfiguration.current)
    val percentScale = PERCENT_SCALE
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        TuningSliderItem(
            title = stringResource(R.string.tuning_full_dim_factor_title),
            valueText = String.format(currentLocale, "%d%%", (fullDimFactor * percentScale).roundToInt()),
            helperText = stringResource(R.string.tuning_full_dim_factor_desc),
            defaultText = stringResource(
                R.string.tuning_default_format,
                String.format(
                    currentLocale,
                    "%d%%",
                    (TuningPreferencesDefaults.FULL_DIM_FACTOR * percentScale).roundToInt()
                )
            ),
            value = fullDimFactor,
            onValueChange = {
                onFullDimChange(it)
                if (it > mediumDimFactor) {
                    onMediumDimChange(it)
                }
            },
            valueRange = TuningPreferencesDefaults.MIN_FULL_DIM_FACTOR..TuningPreferencesDefaults.MAX_FULL_DIM_FACTOR,
            steps = 45
        )

        TuningSliderItem(
            title = stringResource(R.string.tuning_medium_dim_factor_title),
            valueText = String.format(currentLocale, "%d%%", (mediumDimFactor * percentScale).roundToInt()),
            helperText = stringResource(R.string.tuning_medium_dim_factor_desc),
            defaultText = stringResource(
                R.string.tuning_default_format,
                String.format(
                    currentLocale,
                    "%d%%",
                    (TuningPreferencesDefaults.MEDIUM_DIM_FACTOR * percentScale).roundToInt()
                )
            ),
            value = mediumDimFactor,
            onValueChange = {
                onMediumDimChange(it)
                if (it < fullDimFactor) {
                    onFullDimChange(it)
                }
            },
            valueRange = TuningPreferencesDefaults.MIN_MEDIUM_DIM_FACTOR..TuningPreferencesDefaults.MAX_MEDIUM_DIM_FACTOR,
            steps = 70
        )

        TuningSliderItem(
            title = stringResource(R.string.tuning_slope_flat_title),
            valueText = String.format(currentLocale, "%.1f%%", slopeFlat),
            helperText = stringResource(R.string.tuning_slope_flat_desc),
            defaultText = stringResource(
                R.string.tuning_default_format,
                String.format(currentLocale, "%.1f%%", TuningPreferencesDefaults.SLOPE_FLAT_THRESHOLD)
            ),
            value = slopeFlat,
            onValueChange = {
                onSlopeFlatChange(it)
                if (it > slopeSteep) {
                    onSlopeSteepChange(it)
                }
            },
            valueRange = TuningPreferencesDefaults.MIN_SLOPE_FLAT..TuningPreferencesDefaults.MAX_SLOPE_FLAT,
            steps = 10
        )

        TuningSliderItem(
            title = stringResource(R.string.tuning_slope_steep_title),
            valueText = String.format(currentLocale, "%.1f%%", slopeSteep),
            helperText = stringResource(R.string.tuning_slope_steep_desc),
            defaultText = stringResource(
                R.string.tuning_default_format,
                String.format(currentLocale, "%.1f%%", TuningPreferencesDefaults.SLOPE_STEEP_THRESHOLD)
            ),
            value = slopeSteep,
            onValueChange = {
                onSlopeSteepChange(it)
                if (it < slopeFlat) {
                    onSlopeFlatChange(it)
                }
            },
            valueRange = TuningPreferencesDefaults.MIN_SLOPE_STEEP..TuningPreferencesDefaults.MAX_SLOPE_STEEP,
            steps = 26
        )

        TuningSliderItem(
            title = stringResource(R.string.tuning_wakeup_duration_title),
            valueText = stringResource(R.string.tuning_seconds_value_format, wakeupSec),
            helperText = stringResource(R.string.tuning_wakeup_duration_desc),
            defaultText = stringResource(
                R.string.tuning_default_format,
                stringResource(R.string.tuning_seconds_value_format, TuningPreferencesDefaults.WAKEUP_DURATION_SEC)
            ),
            value = wakeupSec.toFloat(),
            onValueChange = { onWakeupSecChange(it.roundToInt()) },
            valueRange = TuningPreferencesDefaults.MIN_WAKEUP_SEC.toFloat()..TuningPreferencesDefaults.MAX_WAKEUP_SEC.toFloat(),
            steps = 55
        )

        TuningSliderItem(
            title = stringResource(R.string.tuning_downward_delay_title),
            valueText = stringResource(R.string.tuning_seconds_value_format, downwardDelaySec),
            helperText = stringResource(R.string.tuning_downward_delay_desc),
            defaultText = stringResource(
                R.string.tuning_default_format,
                stringResource(R.string.tuning_seconds_value_format, TuningPreferencesDefaults.DOWNWARD_DELAY_SEC)
            ),
            value = downwardDelaySec.toFloat(),
            onValueChange = { onDownwardDelayChange(it.roundToInt()) },
            valueRange = TuningPreferencesDefaults.MIN_DOWNWARD_DELAY_SEC.toFloat()..TuningPreferencesDefaults.MAX_DOWNWARD_DELAY_SEC.toFloat(),
            steps = 14
        )
    }
}
