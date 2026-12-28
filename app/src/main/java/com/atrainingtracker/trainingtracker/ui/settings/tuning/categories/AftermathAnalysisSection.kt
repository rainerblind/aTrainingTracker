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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.settings.ProfileXAxisDomain
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.ui.settings.tuning.TuningPaceCeilingFormatter
import com.atrainingtracker.trainingtracker.ui.settings.tuning.TuningSegmentedButtonRow
import com.atrainingtracker.trainingtracker.ui.settings.tuning.TuningSliderItem

import kotlin.math.roundToInt

/**
 * Aftermath telemetry & elevation analysis tuning category composable (REQ-UI-262, REQ-UI-297).
 * Encapsulates independent X-axis domain chips, pace ceiling slider (15 discrete steps),
 * and elevation profile smoothing sigma slider (39 discrete steps, 10m-50m).
 */
@Composable
fun AftermathAnalysisSection(
    elevationXAxisDomain: ProfileXAxisDomain,
    onElevationDomainChange: (ProfileXAxisDomain) -> Unit,
    telemetryXAxisDomain: ProfileXAxisDomain,
    onTelemetryDomainChange: (ProfileXAxisDomain) -> Unit,
    paceCeilingMinKm: Float = TuningPreferencesDefaults.DEFAULT_PACE_CEILING_MIN_KM,
    onPaceCeilingChange: (Float) -> Unit = {},
    elevationSmoothingSigmaMeters: Float = TuningPreferencesDefaults.DEFAULT_ELEVATION_SMOOTHING_SIGMA_METERS,
    onElevationSmoothingSigmaChange: (Float) -> Unit = {}
) {
    val context = LocalContext.current
    val isMetric = remember { TrainingApplication.getUnit() == MyUnits.METRIC }
    val distanceFormatter = remember { DistanceFormatter() }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Minimum Pace Ceiling (defaults to 3:00 min/km)
        TuningSliderItem(
            title = stringResource(R.string.tuning_pace_ceiling_title),
            valueText = TuningPaceCeilingFormatter.formatPaceCeiling(paceCeilingMinKm, isMetric, context),
            helperText = stringResource(R.string.tuning_pace_ceiling_desc),
            defaultText = stringResource(
                R.string.tuning_default_format,
                TuningPaceCeilingFormatter.formatPaceCeiling(
                    TuningPreferencesDefaults.DEFAULT_PACE_CEILING_MIN_KM,
                    isMetric,
                    context
                )
            ),
            value = paceCeilingMinKm,
            onValueChange = onPaceCeilingChange,
            valueRange = TuningPreferencesDefaults.MIN_PACE_CEILING_MIN_KM..TuningPreferencesDefaults.MAX_PACE_CEILING_MIN_KM,
            steps = 15
        )

        // Elevation Profile Smoothing Sigma (defaults to 21 m) (ATT-2746 / REQ-UI-297)
        val sigmaMeters = elevationSmoothingSigmaMeters.roundToInt()
        TuningSliderItem(
            title = stringResource(R.string.tuning_elevation_smoothing_sigma_title),
            valueText = distanceFormatter.format_with_units(sigmaMeters.toDouble()),
            helperText = stringResource(R.string.tuning_elevation_smoothing_sigma_desc),
            defaultText = stringResource(
                R.string.tuning_default_format,
                distanceFormatter.format_with_units(
                    TuningPreferencesDefaults.DEFAULT_ELEVATION_SMOOTHING_SIGMA_METERS.roundToInt().toDouble()
                )
            ),
            value = elevationSmoothingSigmaMeters,
            onValueChange = onElevationSmoothingSigmaChange,
            valueRange = TuningPreferencesDefaults.MIN_ELEVATION_SMOOTHING_SIGMA_METERS..TuningPreferencesDefaults.MAX_ELEVATION_SMOOTHING_SIGMA_METERS,
            steps = 39
        )

        // Elevation Profile X-Axis Domain (defaults to Distance, REQ-UI-262.5 / ATT-7539)
        TuningSegmentedButtonRow(
            title = stringResource(R.string.tuning_profile_x_axis_title),
            options = listOf(ProfileXAxisDomain.DISTANCE, ProfileXAxisDomain.TIME),
            selectedOption = elevationXAxisDomain,
            onOptionSelected = onElevationDomainChange,
            labelProvider = { domain ->
                when (domain) {
                    ProfileXAxisDomain.DISTANCE -> stringResource(R.string.tuning_profile_x_axis_distance)
                    ProfileXAxisDomain.TIME -> stringResource(R.string.tuning_profile_x_axis_time)
                }
            },
            helperText = stringResource(R.string.tuning_profile_x_axis_desc)
        )

        // Telemetry Graphs X-Axis Domain (defaults to Time, REQ-UI-262.5 / ATT-7539)
        TuningSegmentedButtonRow(
            title = stringResource(R.string.tuning_telemetry_x_axis_title),
            options = listOf(ProfileXAxisDomain.DISTANCE, ProfileXAxisDomain.TIME),
            selectedOption = telemetryXAxisDomain,
            onOptionSelected = onTelemetryDomainChange,
            labelProvider = { domain ->
                when (domain) {
                    ProfileXAxisDomain.DISTANCE -> stringResource(R.string.tuning_profile_x_axis_distance)
                    ProfileXAxisDomain.TIME -> stringResource(R.string.tuning_profile_x_axis_time)
                }
            },
            helperText = stringResource(R.string.tuning_telemetry_x_axis_desc)
        )
    }
}

@Deprecated("Use overload accepting elevationXAxisDomain and telemetryXAxisDomain")
@Composable
fun AftermathAnalysisSection(
    profileXAxisDomain: ProfileXAxisDomain,
    onDomainChange: (ProfileXAxisDomain) -> Unit
) {
    AftermathAnalysisSection(
        elevationXAxisDomain = profileXAxisDomain,
        onElevationDomainChange = onDomainChange,
        telemetryXAxisDomain = profileXAxisDomain,
        onTelemetryDomainChange = onDomainChange
    )
}
