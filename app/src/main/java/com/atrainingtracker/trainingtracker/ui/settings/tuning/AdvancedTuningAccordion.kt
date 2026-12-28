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

package com.atrainingtracker.trainingtracker.ui.settings.tuning

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.devices.radar.RadarLightMode
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.banalservice.sensor.formater.SpeedFormatter
import com.atrainingtracker.trainingtracker.EditWorkoutFieldPreferences
import com.atrainingtracker.trainingtracker.WorkoutCardSectionPreferences
import com.atrainingtracker.trainingtracker.WorkoutDetailPreferences
import com.atrainingtracker.trainingtracker.settings.ProfileXAxisDomain
import com.atrainingtracker.trainingtracker.settings.RadarAudioAlertMode
import com.atrainingtracker.trainingtracker.settings.RadarEdgeSide
import com.atrainingtracker.trainingtracker.settings.RadarOverlayMode
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailSectionType
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutSectionType
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldVariant
import com.atrainingtracker.trainingtracker.ui.tracking.typography.CockpitFontFamily
import com.atrainingtracker.trainingtracker.ui.tracking.typography.CockpitFontWeight
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Enumeration of the canonical, semantic subsections of Advanced Settings in athletic lifecycle sequence (REQ-UI-357).
 */
enum class TuningSection {
    NAVIGATION,
    COCKPIT_TYPOGRAPHY,
    BATTERY_SAVER,
    SENSOR_SEARCH,
    SENSORS_GPS,
    CYCLING_RADAR,
    WORKOUT_MASKS_CARDS,
    PHYSIOLOGY_MODELS,
    MORNING_CHECK,
    ROUTE_CLUSTERING,
    AFTERMATH_ANALYSIS,
    SWIMMING,
    RUNNING_DYNAMICS
}

/**
 * Pure, deterministic subtitle formatters generating live active-value summary strings
 * for collapsed and expanded accordion section headers (REQ-UI-222, REQ-UI-258, REQ-UI-403).
 */
object TuningSubtitleFormatter {

    private const val METERS_PER_YARD = 0.9144
    private const val MAX_FORMATTABLE_POOL_LENGTH_METERS = 10_000f

    /**
     * Single source of truth counting active summary card sections across all 14
     * [WorkoutSectionType] flags (including `showHrv`, `REQ-SET-157.4`).
     */
    fun countActiveWorkoutCardSections(cardPrefs: WorkoutCardSectionPreferences): Int = listOf(
        cardPrefs.showRpeAndFeel, cardPrefs.showDetails, cardPrefs.showDescription,
        cardPrefs.showExtrema, cardPrefs.showLaps, cardPrefs.showStrava,
        cardPrefs.showMapPreview, cardPrefs.showElevationProfile, cardPrefs.showTelemetryCharts,
        cardPrefs.showZoneAnalysis, cardPrefs.showGradeDistribution, cardPrefs.showHrv,
        cardPrefs.showExportStatus, cardPrefs.showPhotos
    ).count { it }

    fun formatCockpitSubtitle(
        family: CockpitFontFamily, weight: CockpitFontWeight, variant: SensorFieldVariant, context: Context
    ): String = "${context.getString(family.getDisplayNameRes())}, ${context.getString(weight.getDisplayNameRes())} · ${context.getString(variant.titleResId)}"

    @Deprecated("Use formatCockpitSubtitle(family, weight, variant, context)")
    fun formatCockpitSubtitle(family: CockpitFontFamily, weight: CockpitFontWeight, context: Context): String =
        "${context.getString(family.getDisplayNameRes())}, ${context.getString(weight.getDisplayNameRes())}"

    fun formatBatterySaverSubtitle(
        fullDim: Float, mediumDim: Float, flatSlope: Float, steepSlope: Float, context: Context? = null
    ): String {
        val flatLabel = context?.getString(R.string.tuning_battery_saver_flat_short) ?: "Flat"
        val steepLabel = context?.getString(R.string.tuning_battery_saver_steep_short) ?: "Steep"
        return "${(fullDim * 100).roundToInt()}% / ${(mediumDim * 100).roundToInt()}%, $flatLabel: ${String.format(Locale.getDefault(), "%.1f%%", flatSlope)}, $steepLabel: ${String.format(Locale.getDefault(), "%.1f%%", steepSlope)}"
    }

    fun formatNavigationSubtitle(
        radiusKm: Float,
        dismissSec: Int = TuningPreferencesDefaults.DEFAULT_NAVIGATION_CUE_DISMISS_DURATION_SEC,
        context: Context? = null
    ): String {
        val effectiveDismiss = if (dismissSec in TuningPreferencesDefaults.NAVIGATION_CUE_DISMISS_OPTIONS) dismissSec else TuningPreferencesDefaults.DEFAULT_NAVIGATION_CUE_DISMISS_DURATION_SEC
        val secText = context?.getString(R.string.tuning_seconds_value_format, effectiveDismiss)
            ?: "$effectiveDismiss s"
        return "$secText, ${DistanceFormatter().format_with_units((radiusKm * 1000f).toDouble())}"
    }

    fun formatSensorsGpsSubtitle(
        gpsAccuracy: Float, altitudeWindowSec: Int, slopeMinSpeed: Float, context: Context? = null
    ): String {
        val altLabel = context?.getString(R.string.tuning_sensors_alt_short) ?: "Alt"
        val speedLabel = context?.getString(R.string.tuning_sensors_speed_short) ?: "Speed"
        val gpsText = DistanceFormatter().format_with_units(gpsAccuracy.roundToInt().toDouble())
        val altSecText = context?.getString(R.string.tuning_seconds_value_format, altitudeWindowSec)
            ?: "$altitudeWindowSec s"
        val speedText = SpeedFormatter().format_with_units(slopeMinSpeed.toDouble())
        return "GPS: $gpsText, $altLabel: $altSecText, $speedLabel: $speedText"
    }

    fun formatSensorSearchSubtitle(
        numberOfSearchTries: Int, startSearchWhenAppStarts: Boolean, startSearchWhenResumeFromPaused: Boolean,
        startSearchWhenUserChangesSport: Boolean, startSearchWhenTrackingStarts: Boolean, context: Context
    ): String {
        val anyAutoSearch = startSearchWhenAppStarts || startSearchWhenResumeFromPaused || startSearchWhenUserChangesSport || startSearchWhenTrackingStarts
        val autoSearchStatus = context.getString(if (anyAutoSearch) R.string.tuning_sensor_search_active else R.string.tuning_sensor_search_disabled)
        return context.getString(R.string.tuning_sensor_search_subtitle, numberOfSearchTries, autoSearchStatus)
    }

    fun formatPhysiologyModelsSubtitle(
        enableCogganPowerMetrics: Boolean, enablePmcModel: Boolean, enableAerobicEfficiencyModel: Boolean,
        enableCriticalPowerModel: Boolean, enableCardioPowerDynamics: Boolean = false, context: Context
    ): String {
        val activeModels = buildList {
            if (enableCogganPowerMetrics) add(context.getString(R.string.tuning_physiology_coggan_short))
            if (enablePmcModel) add(context.getString(R.string.tuning_physiology_pmc_short))
            if (enableAerobicEfficiencyModel) add(context.getString(R.string.tuning_physiology_ef_short))
            if (enableCriticalPowerModel) add(context.getString(R.string.tuning_physiology_cp_short))
            if (enableCardioPowerDynamics) add(context.getString(R.string.cardio_power_domain_label))
        }
        return activeModels.ifEmpty { listOf(context.getString(R.string.tuning_physiology_none_enabled)) }.joinToString(", ")
    }

    fun formatPhysiologyModelsSubtitle(
        enableCogganPowerMetrics: Boolean, enablePmcModel: Boolean, enableAerobicEfficiencyModel: Boolean,
        enableCriticalPowerModel: Boolean, context: Context
    ): String = formatPhysiologyModelsSubtitle(enableCogganPowerMetrics, enablePmcModel, enableAerobicEfficiencyModel, enableCriticalPowerModel, false, context)

    /**
     * Formats live Morning Checks & Wellness summary subtitle (REQ-SET-113.2, ATT-8117).
     */
    fun formatMorningCheckSubtitle(
        enableMorningSleepAndWellness: Boolean,
        showMorningCheckOnStartScreen: Boolean,
        morningCheckCutoffHour: Int,
        context: Context
    ): String {
        val activeItems = buildList {
            if (enableMorningSleepAndWellness) add(context.getString(R.string.tuning_morning_sleep_wellness_short))
            if (showMorningCheckOnStartScreen) add(context.getString(R.string.tuning_morning_check_start_short, morningCheckCutoffHour))
        }
        return activeItems.ifEmpty { listOf(context.getString(R.string.tuning_morning_check_none_enabled)) }.joinToString(", ")
    }

    fun formatAftermathSubtitle(
        elevationDomain: ProfileXAxisDomain, telemetryDomain: ProfileXAxisDomain, context: Context,
        smoothingSigma: Float = TuningPreferencesDefaults.DEFAULT_ELEVATION_SMOOTHING_SIGMA_METERS
    ): String {
        val elevStr = context.getString(if (elevationDomain == ProfileXAxisDomain.DISTANCE) R.string.tuning_profile_x_axis_distance else R.string.tuning_profile_x_axis_time)
        val telemStr = context.getString(if (telemetryDomain == ProfileXAxisDomain.DISTANCE) R.string.tuning_profile_x_axis_distance else R.string.tuning_profile_x_axis_time)
        val sigmaStr = DistanceFormatter().format_with_units(smoothingSigma.roundToInt().toDouble())
        val elevTitle = context.getString(R.string.tuning_profile_x_axis_title)
        val telemTitle = context.getString(R.string.tuning_telemetry_x_axis_title)
        return "$elevTitle: $elevStr | $telemTitle: $telemStr | \u03c3: $sigmaStr"
    }

    @Deprecated("Use formatAftermathSubtitle(elevationDomain, telemetryDomain, context)")
    fun formatAftermathSubtitle(domain: ProfileXAxisDomain, context: Context): String {
        val domainName = context.getString(if (domain == ProfileXAxisDomain.DISTANCE) R.string.tuning_profile_x_axis_distance else R.string.tuning_profile_x_axis_time)
        return "${context.getString(R.string.tuning_profile_x_axis_title)}: $domainName"
    }

    fun formatWorkoutMatrixSubtitle(
        cardPrefs: WorkoutCardSectionPreferences, detailPrefs: WorkoutDetailPreferences, context: Context
    ): String {
        val listCount = countActiveWorkoutCardSections(cardPrefs)
        val detailCount = listOf(detailPrefs.showDescription, detailPrefs.showExtrema, detailPrefs.showLaps, detailPrefs.showStrava, detailPrefs.showMap, detailPrefs.showElevationProfile, detailPrefs.showTelemetryCharts, detailPrefs.showZoneAnalysis).count { it }
        return context.getString(R.string.tuning_summary_matrix_format, listCount, detailCount)
    }

    /**
     * Formats the Workout Cards & Details accordion subtitle using authoritative [detailTabs] (`REQ-UI-2787.4`).
     */
    fun formatWorkoutMatrixSubtitle(
        cardPrefs: WorkoutCardSectionPreferences,
        detailTabs: List<WorkoutDetailTabConfig>,
        context: Context
    ): String {
        val listCount = countActiveWorkoutCardSections(cardPrefs)
        val listTotal = WorkoutSectionType.entries.size
        val tabCount = detailTabs.size
        val detailSectionCount = WorkoutDetailTabConfig.countDistinctSections(detailTabs)
        val detailTotal = WorkoutDetailSectionType.entries.size
        return context.getString(
            R.string.tuning_summary_matrix_tabs_format,
            listCount,
            listTotal,
            tabCount,
            detailSectionCount,
            detailTotal
        )
    }

    fun formatWorkoutMasksSubtitle(cardPrefs: WorkoutCardSectionPreferences, context: Context): String {
        val activeCards = countActiveWorkoutCardSections(cardPrefs)
        return context.getString(R.string.tuning_summary_masks_cards_format, activeCards)
    }

    @Deprecated("Use formatWorkoutMasksSubtitle(cardPrefs, context)")
    fun formatWorkoutMasksSubtitle(
        cardPrefs: WorkoutCardSectionPreferences, editPrefs: EditWorkoutFieldPreferences, context: Context
    ): String = formatWorkoutMasksSubtitle(cardPrefs, context)

    fun formatClusterTuningSubtitle(
        endpointTolerance: Float, apexTolerance: Float, distanceTolerance: Float, altitudePositionTolerance: Float,
        useSportTypeForClustering: Boolean, useAltitudePosForClustering: Boolean, isImperial: Boolean, context: Context
    ): String {
        val locale = Locale.getDefault()
        fun formatTolerance(meters: Float): String = if (isImperial) {
            String.format(locale, "%.3f%s", meters * (1.0 / BANALService.METER_PER_MILE).toFloat(), context.getString(R.string.units_distance_imperial))
        } else if (meters <= 1000f) {
            "${meters.roundToInt()} ${context.getString(R.string.units_distance_basic)}"
        } else {
            String.format(locale, "%.3f%s", meters * 0.001f, context.getString(R.string.units_distance_metric))
        }
        val endStr = formatTolerance(endpointTolerance)
        val apexStr = formatTolerance(apexTolerance)
        val distPctStr = "${(distanceTolerance * 100).roundToInt()}%"
        return if (useAltitudePosForClustering) {
            "${context.getString(R.string.tuning_cluster_end_short)}: $endStr · ${context.getString(R.string.tuning_cluster_apex_short)}: $apexStr · ${context.getString(R.string.tuning_cluster_dist_short)}: $distPctStr · ${context.getString(R.string.tuning_cluster_alt_short)}: ${formatTolerance(altitudePositionTolerance)}"
        } else {
            "${context.getString(R.string.tuning_cluster_end_short)}: $endStr · ${context.getString(R.string.tuning_cluster_apex_short)}: $apexStr · ${context.getString(R.string.tuning_cluster_dist_short)}: $distPctStr"
        }
    }

    fun appendKnownLocationsMinStartsSubtitle(base: String, minStarts: Int, context: Context): String =
        "$base · ${context.getString(R.string.filter_min_starts_chip_format, minStarts)}"

    /**
     * Formats active Radar overlay mode, alert mode, and tail light mode subtitle (REQ-UI-512, ATT-6702, ATT-9815).
     */
    fun formatCyclingRadarSubtitle(
        edgeSide: RadarEdgeSide,
        alertMode: RadarAudioAlertMode,
        lightMode: RadarLightMode,
        context: Context,
        overlayMode: RadarOverlayMode = if (edgeSide == RadarEdgeSide.FULL_SCREEN) {
            RadarOverlayMode.SMART_OVERLAY
        } else {
            RadarOverlayMode.COMPACT_STRIP
        }
    ): String {
        val modeStr = when (overlayMode) {
            RadarOverlayMode.SMART_OVERLAY -> context.getString(R.string.radar_overlay_mode_fullscreen)
            RadarOverlayMode.COMPACT_STRIP -> {
                val edgeStr = when (edgeSide) {
                    RadarEdgeSide.LEFT -> context.getString(R.string.radar_overlay_edge_left)
                    RadarEdgeSide.RIGHT, RadarEdgeSide.FULL_SCREEN -> context.getString(R.string.radar_overlay_edge_right)
                }
                "${context.getString(R.string.radar_overlay_mode_compact_strip)} ($edgeStr)"
            }
        }
        val alertStr = when (alertMode) {
            RadarAudioAlertMode.ALL_ALERTS -> context.getString(R.string.radar_alert_mode_all)
            RadarAudioAlertMode.APPROACH_AND_FAST -> context.getString(R.string.radar_alert_mode_approach_fast)
            RadarAudioAlertMode.FAST_ONLY -> context.getString(R.string.radar_alert_mode_fast_only)
            RadarAudioAlertMode.MUTED -> context.getString(R.string.radar_alert_mode_muted)
        }
        return "$modeStr · $alertStr · ${context.getString(lightMode.titleResId)}"
    }

    fun formatCyclingRadarSubtitle(config: TuningConfig, context: Context): String =
        formatCyclingRadarSubtitle(
            edgeSide = config.radarEdgeSide,
            alertMode = config.radarAudioAlertMode,
            lightMode = config.radarLightDefaultMode,
            context = context,
            overlayMode = if (config.radarEdgeSide == RadarEdgeSide.FULL_SCREEN) {
                RadarOverlayMode.SMART_OVERLAY
            } else {
                config.radarOverlayMode
            }
        )

    /**
     * Formats Swimming & Pool activation and default pool length subtitle (`REQ-SET-107.3`, `REQ-SET-157.4`).
     */
    fun formatSwimmingSubtitle(
        isSwimActivated: Boolean,
        poolLengthMeters: Float,
        poolLengthUnit: com.atrainingtracker.trainingtracker.settings.PoolLengthUnit,
        context: Context
    ): String {
        val safeMeters = if (
            poolLengthMeters.isFinite() &&
            poolLengthMeters > 0f &&
            poolLengthMeters <= MAX_FORMATTABLE_POOL_LENGTH_METERS
        ) {
            poolLengthMeters
        } else {
            TuningPreferencesDefaults.DEFAULT_POOL_LENGTH_METERS
        }
        val poolStr = if (poolLengthUnit == com.atrainingtracker.trainingtracker.settings.PoolLengthUnit.YARDS) {
            val yards = (safeMeters.toDouble() / METERS_PER_YARD).roundToInt().coerceAtLeast(1)
            "$yards ${context.getString(R.string.units_distance_yards)}"
        } else {
            "${safeMeters.roundToInt().coerceAtLeast(1)} ${context.getString(R.string.units_distance_basic)}"
        }
        return if (isSwimActivated) {
            context.getString(R.string.tuning_swim_subtitle_active, poolStr)
        } else {
            context.getString(R.string.tuning_swim_subtitle_inactive, poolStr)
        }
    }

    /**
     * Formats active Running Dynamics display toggles summary subtitle (`REQ-SET-152.2`, `ATT-10486`).
     */
    fun formatRunningDynamicsSubtitle(
        showStepLength: Boolean,
        showVerticalOscillation: Boolean,
        showGroundContactTime: Boolean,
        showVerticalRatio: Boolean,
        showGroundContactBalance: Boolean,
        context: Context
    ): String {
        val activeMetrics = buildList {
            if (showStepLength) add(context.getString(R.string.step_length_short))
            if (showVerticalOscillation) add(context.getString(R.string.vertical_oscillation_short))
            if (showGroundContactTime) add(context.getString(R.string.ground_contact_time_short))
            if (showVerticalRatio) add(context.getString(R.string.vertical_ratio_short))
            if (showGroundContactBalance) add(context.getString(R.string.ground_contact_balance_short))
        }
        return activeMetrics.ifEmpty { listOf(context.getString(R.string.tuning_rd_none_enabled)) }.joinToString(", ")
    }
}

/**
 * Reusable, collapsible Material 3 accordion container for Advanced Settings (REQ-UI-222).
 */
@Composable
fun TuningAccordionSection(
    icon: ImageVector,
    title: String,
    subtitle: String,
    isExpanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        label = "accordionChevronRotation"
    )

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Icon(
                    imageVector = Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(24.dp)
                        .rotate(chevronRotation)
                )
            }

            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically(),
                exit = shrinkVertically()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp, top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    content()
                }
            }
        }
    }
}

/**
 * Thematic group subheader separating accordion blocks in Expert Settings (ATT-5670 / REQ-UI-463).
 */
@Composable
fun TuningGroupSubheader(
    @StringRes titleRes: Int,
    modifier: Modifier = Modifier
) {
    Text(
        text = stringResource(titleRes),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp)
    )
}
