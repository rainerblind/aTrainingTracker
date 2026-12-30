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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Pool
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabConfig
import com.atrainingtracker.trainingtracker.ui.settings.radar.RadarSettingsSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.AftermathAnalysisSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.AmoledBatterySaverSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.ClusterTuningSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.CockpitTypographySection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.MorningCheckSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.NavigationSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.PhysiologyModelsSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.RunningDynamicsSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.SensorSearchTuningSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.SensorsGpsFilterSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.SwimmingSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.WorkoutMasksAndCardsSection

/**
 * Accordion category groups extracted from [AdvancedTuningScreen] (`REQ-SET-159.3`).
 */
@Composable
internal fun CockpitAndTrackingAccordions(
    context: Context,
    stateHolder: AdvancedTuningStateHolder,
    expandedSections: Set<String>,
    onToggleSection: (TuningSection) -> Unit
) {
    TuningGroupSubheader(R.string.tuning_group_cockpit_tracking)
    CockpitTypographyAccordion(context, stateHolder, expandedSections, onToggleSection)
    NavigationAccordion(context, stateHolder, expandedSections, onToggleSection)
    BatterySaverAccordion(context, stateHolder, expandedSections, onToggleSection)
    SwimmingAccordion(context, stateHolder, expandedSections, onToggleSection)
}

@Composable
private fun CockpitTypographyAccordion(
    context: Context,
    stateHolder: AdvancedTuningStateHolder,
    expandedSections: Set<String>,
    onToggleSection: (TuningSection) -> Unit
) {
    val cfg = stateHolder.draftConfig
    TuningAccordionSection(
        icon = Icons.Default.TextFields,
        title = stringResource(R.string.tuning_cat_cockpit_typography),
        subtitle = TuningSubtitleFormatter.formatCockpitSubtitle(
            cfg.cockpitFontFamily,
            cfg.cockpitFontWeight,
            cfg.sensorFieldVariant,
            context
        ),
        isExpanded = expandedSections.contains(TuningSection.COCKPIT_TYPOGRAPHY.name),
        onToggle = { onToggleSection(TuningSection.COCKPIT_TYPOGRAPHY) }
    ) {
        CockpitTypographySection(
            cockpitFontFamily = cfg.cockpitFontFamily,
            onFontFamilyChange = { v -> stateHolder.updateConfig { it.copy(cockpitFontFamily = v) } },
            cockpitFontWeight = cfg.cockpitFontWeight,
            onFontWeightChange = { v -> stateHolder.updateConfig { it.copy(cockpitFontWeight = v) } },
            sensorFieldVariant = cfg.sensorFieldVariant,
            onSensorFieldVariantChange = { v -> stateHolder.updateConfig { it.copy(sensorFieldVariant = v) } },
            sensorFieldCornerRadius = cfg.sensorFieldCornerRadius,
            onCornerRadiusChange = { v -> stateHolder.updateConfig { it.copy(sensorFieldCornerRadius = v) } },
            sensorFieldBorderThickness = cfg.sensorFieldBorderThickness,
            onBorderThicknessChange = { v -> stateHolder.updateConfig { it.copy(sensorFieldBorderThickness = v) } },
            sensorFieldBorderContrast = cfg.sensorFieldBorderContrast,
            onBorderContrastChange = { v -> stateHolder.updateConfig { it.copy(sensorFieldBorderContrast = v) } }
        )
    }
}

@Composable
private fun NavigationAccordion(
    context: Context,
    stateHolder: AdvancedTuningStateHolder,
    expandedSections: Set<String>,
    onToggleSection: (TuningSection) -> Unit
) {
    val cfg = stateHolder.draftConfig
    TuningAccordionSection(
        icon = Icons.Default.Navigation,
        title = stringResource(R.string.tuning_cat_navigation),
        subtitle = TuningSubtitleFormatter.formatNavigationSubtitle(
            cfg.routeSelectionRadiusKm,
            cfg.navigationCueDismissDurationSec,
            context
        ),
        isExpanded = expandedSections.contains(TuningSection.NAVIGATION.name),
        onToggle = { onToggleSection(TuningSection.NAVIGATION) }
    ) {
        NavigationSection(
            routeSelectionRadiusKm = cfg.routeSelectionRadiusKm,
            onRadiusChange = { v -> stateHolder.updateConfig { it.copy(routeSelectionRadiusKm = v) } },
            navigationCueDismissDurationSec = cfg.navigationCueDismissDurationSec,
            onDismissDurationChange = { v ->
                stateHolder.updateConfig { it.copy(navigationCueDismissDurationSec = v) }
            },
            autoFollowUniqueRouteEnabled = cfg.autoFollowUniqueRouteEnabled,
            onAutoFollowUniqueRouteEnabledChange = { v ->
                stateHolder.updateConfig { it.copy(autoFollowUniqueRouteEnabled = v) }
            },
            turnCueCountdownDistanceMeters = cfg.turnCueCountdownDistanceMeters,
            onTurnCueCountdownDistanceChange = { v ->
                stateHolder.updateConfig { it.copy(turnCueCountdownDistanceMeters = v) }
            },
            climbScoringFormula = cfg.climbScoringFormula,
            onClimbScoringFormulaChange = { v -> stateHolder.updateConfig { it.copy(climbScoringFormula = v) } }
        )
    }
}

@Composable
private fun BatterySaverAccordion(
    context: Context,
    stateHolder: AdvancedTuningStateHolder,
    expandedSections: Set<String>,
    onToggleSection: (TuningSection) -> Unit
) {
    val cfg = stateHolder.draftConfig
    TuningAccordionSection(
        icon = Icons.Default.BrightnessMedium,
        title = stringResource(R.string.tuning_cat_battery_saver),
        subtitle = TuningSubtitleFormatter.formatBatterySaverSubtitle(
            cfg.fullDimFactor,
            cfg.mediumDimFactor,
            cfg.slopeFlatThreshold,
            cfg.slopeSteepThreshold,
            context
        ),
        isExpanded = expandedSections.contains(TuningSection.BATTERY_SAVER.name),
        onToggle = { onToggleSection(TuningSection.BATTERY_SAVER) }
    ) {
        AmoledBatterySaverSection(
            fullDimFactor = cfg.fullDimFactor,
            onFullDimChange = { v -> stateHolder.updateConfig { it.copy(fullDimFactor = v) } },
            mediumDimFactor = cfg.mediumDimFactor,
            onMediumDimChange = { v -> stateHolder.updateConfig { it.copy(mediumDimFactor = v) } },
            slopeFlat = cfg.slopeFlatThreshold,
            onSlopeFlatChange = { v -> stateHolder.updateConfig { it.copy(slopeFlatThreshold = v) } },
            slopeSteep = cfg.slopeSteepThreshold,
            onSlopeSteepChange = { v -> stateHolder.updateConfig { it.copy(slopeSteepThreshold = v) } },
            wakeupSec = cfg.wakeupDurationSec,
            onWakeupSecChange = { v -> stateHolder.updateConfig { it.copy(wakeupDurationSec = v) } },
            downwardDelaySec = cfg.downwardDelaySec,
            onDownwardDelayChange = { v -> stateHolder.updateConfig { it.copy(downwardDelaySec = v) } }
        )
    }
}

@Composable
private fun SwimmingAccordion(
    context: Context,
    stateHolder: AdvancedTuningStateHolder,
    expandedSections: Set<String>,
    onToggleSection: (TuningSection) -> Unit
) {
    val cfg = stateHolder.draftConfig
    TuningAccordionSection(
        icon = Icons.Default.Pool,
        title = stringResource(R.string.tuning_cat_swimming),
        subtitle = TuningSubtitleFormatter.formatSwimmingSubtitle(
            isSwimActivated = stateHolder.isSwimActivated,
            poolLengthMeters = cfg.defaultPoolLengthMeters,
            poolLengthUnit = cfg.defaultPoolLengthUnit,
            context = context
        ),
        isExpanded = expandedSections.contains(TuningSection.SWIMMING.name),
        onToggle = { onToggleSection(TuningSection.SWIMMING) }
    ) {
        SwimmingSection(
            isSwimActivated = stateHolder.isSwimActivated,
            onSwimActivatedChange = { stateHolder.isSwimActivated = it },
            selectedPreset = stateHolder.selectedPoolLengthPreset,
            onPresetSelected = stateHolder::selectPoolLengthPreset,
            defaultPoolLengthMeters = cfg.defaultPoolLengthMeters,
            onCustomPoolLengthMetersChange = stateHolder::updateCustomPoolLengthMeters,
            isActivationToggleEnabled = !stateHolder.persistedSwimActivated
        )
    }
}

@Composable
internal fun SensorsAndGpsAccordions(
    context: Context,
    stateHolder: AdvancedTuningStateHolder,
    tuningDataStore: TuningPreferencesDataStore,
    expandedSections: Set<String>,
    onToggleSection: (TuningSection) -> Unit
) {
    TuningGroupSubheader(R.string.tuning_group_sensors_gps)
    SensorSearchAccordion(context, stateHolder, expandedSections, onToggleSection)
    SensorsGpsFilterAccordion(context, stateHolder, expandedSections, onToggleSection)
    CyclingRadarAccordion(context, stateHolder, tuningDataStore, expandedSections, onToggleSection)
}

@Composable
private fun SensorSearchAccordion(
    context: Context,
    stateHolder: AdvancedTuningStateHolder,
    expandedSections: Set<String>,
    onToggleSection: (TuningSection) -> Unit
) {
    val cfg = stateHolder.draftConfig
    val search = stateHolder.sensorSearchPrefs
    TuningAccordionSection(
        icon = Icons.Default.Search,
        title = stringResource(R.string.tuning_cat_sensor_search),
        subtitle = TuningSubtitleFormatter.formatSensorSearchSubtitle(
            search.numberOfSearchTries,
            search.startSearchWhenAppStarts,
            search.startSearchWhenResumeFromPaused,
            search.startSearchWhenUserChangesSport,
            search.startSearchWhenTrackingStarts,
            context
        ),
        isExpanded = expandedSections.contains(TuningSection.SENSOR_SEARCH.name),
        onToggle = { onToggleSection(TuningSection.SENSOR_SEARCH) }
    ) {
        SensorSearchTuningSection(
            prefs = search,
            onPrefsChange = { stateHolder.sensorSearchPrefs = it },
            showAntMissingAdapterWarnings = cfg.showAntMissingAdapterWarnings,
            onShowAntMissingAdapterWarningsChange = { show ->
                stateHolder.updateConfig { it.copy(suppressAntMissingAdapterDialog = !show) }
            }
        )
    }
}

@Composable
private fun SensorsGpsFilterAccordion(
    context: Context,
    stateHolder: AdvancedTuningStateHolder,
    expandedSections: Set<String>,
    onToggleSection: (TuningSection) -> Unit
) {
    val cfg = stateHolder.draftConfig
    TuningAccordionSection(
        icon = Icons.Default.LocationOn,
        title = stringResource(R.string.tuning_cat_sensors_gps),
        subtitle = TuningSubtitleFormatter.formatSensorsGpsSubtitle(
            cfg.gpsAccuracyThresholdMeters,
            cfg.altitudeFilterWindowSec,
            cfg.slopeMinSpeedMps,
            context
        ),
        isExpanded = expandedSections.contains(TuningSection.SENSORS_GPS.name),
        onToggle = { onToggleSection(TuningSection.SENSORS_GPS) }
    ) {
        SensorsGpsFilterSection(
            gpsAccuracy = cfg.gpsAccuracyThresholdMeters,
            onGpsAccuracyChange = { v -> stateHolder.updateConfig { it.copy(gpsAccuracyThresholdMeters = v) } },
            altitudeWindowSec = cfg.altitudeFilterWindowSec,
            onAltitudeWindowChange = { v -> stateHolder.updateConfig { it.copy(altitudeFilterWindowSec = v) } },
            slopeMinSpeed = cfg.slopeMinSpeedMps,
            onSlopeMinSpeedChange = { v -> stateHolder.updateConfig { it.copy(slopeMinSpeedMps = v) } },
            postWorkoutErtsSmoothingEnabled = cfg.postWorkoutErtsSmoothingEnabled,
            onPostWorkoutErtsSmoothingChange = { v ->
                stateHolder.updateConfig { it.copy(postWorkoutErtsSmoothingEnabled = v) }
            },
            hrvArtifactGateThresholdPercent = cfg.hrvArtifactGateThresholdPercent,
            onHrvArtifactGateThresholdPercentChange = { v ->
                stateHolder.updateConfig { it.copy(hrvArtifactGateThresholdPercent = v) }
            },
            rawSensorRetentionPolicy = cfg.rawSensorRetentionPolicy,
            onRawSensorRetentionPolicyChange = { v ->
                stateHolder.updateConfig { it.copy(rawSensorRetentionPolicy = v) }
            },
            recordSmartphoneRawTelemetryEnabled = cfg.recordSmartphoneRawTelemetryEnabled,
            onRecordSmartphoneRawTelemetryChange = { v ->
                stateHolder.updateConfig { it.copy(recordSmartphoneRawTelemetryEnabled = v) }
            },
            carDrivingReminderEnabled = cfg.carDrivingReminderEnabled,
            onCarDrivingReminderChange = { v -> stateHolder.updateConfig { it.copy(carDrivingReminderEnabled = v) } },
            carDrivingReminderAudioEnabled = cfg.carDrivingReminderAudioEnabled,
            onCarDrivingReminderAudioChange = { v ->
                stateHolder.updateConfig { it.copy(carDrivingReminderAudioEnabled = v) }
            }
        )
    }
}

@Composable
private fun CyclingRadarAccordion(
    context: Context,
    stateHolder: AdvancedTuningStateHolder,
    tuningDataStore: TuningPreferencesDataStore,
    expandedSections: Set<String>,
    onToggleSection: (TuningSection) -> Unit
) {
    val cfg = stateHolder.draftConfig
    TuningAccordionSection(
        icon = Icons.Default.Sensors,
        title = stringResource(R.string.tuning_cat_cycling_radar),
        subtitle = TuningSubtitleFormatter.formatCyclingRadarSubtitle(cfg, context),
        isExpanded = expandedSections.contains(TuningSection.CYCLING_RADAR.name),
        onToggle = { onToggleSection(TuningSection.CYCLING_RADAR) }
    ) {
        RadarSettingsSection(
            tuningDataStore = tuningDataStore,
            stagedConfig = cfg,
            onStagedConfigChange = { updated -> stateHolder.updateConfig { updated } },
            stagedStravaRadarSummary = stateHolder.stagedStravaRadarSummary,
            onStagedStravaRadarSummaryChange = { stateHolder.stagedStravaRadarSummary = it }
        )
    }
}

@Composable
internal fun AnalysisAndModelsAccordions(
    context: Context,
    stateHolder: AdvancedTuningStateHolder,
    expandedSections: Set<String>,
    onToggleSection: (TuningSection) -> Unit
) {
    TuningGroupSubheader(R.string.tuning_group_analysis_models)
    WorkoutMasksAndAftermathAccordions(context, stateHolder, expandedSections, onToggleSection)
    PhysiologyAndRunningAccordions(context, stateHolder, expandedSections, onToggleSection)
    MorningCheckAndClusteringAccordions(context, stateHolder, expandedSections, onToggleSection)
}

@Composable
private fun WorkoutMasksAndAftermathAccordions(
    context: Context,
    stateHolder: AdvancedTuningStateHolder,
    expandedSections: Set<String>,
    onToggleSection: (TuningSection) -> Unit
) {
    val cfg = stateHolder.draftConfig
    TuningAccordionSection(
        icon = Icons.AutoMirrored.Filled.ViewList,
        title = stringResource(R.string.tuning_cat_workout_masks_cards),
        subtitle = TuningSubtitleFormatter.formatWorkoutMatrixSubtitle(
            stateHolder.workoutCardPrefs,
            stateHolder.workoutDetailTabs,
            context
        ),
        isExpanded = expandedSections.contains(TuningSection.WORKOUT_MASKS_CARDS.name),
        onToggle = { onToggleSection(TuningSection.WORKOUT_MASKS_CARDS) }
    ) {
        WorkoutMasksAndCardsSection(
            workoutCardPrefs = stateHolder.workoutCardPrefs,
            onWorkoutCardPrefsChange = { stateHolder.workoutCardPrefs = it },
            workoutDetailPrefs = stateHolder.workoutDetailPrefs,
            onWorkoutDetailPrefsChange = { stateHolder.workoutDetailPrefs = it },
            workoutSectionsOrder = stateHolder.workoutSectionsOrder,
            onWorkoutSectionsOrderChange = { stateHolder.workoutSectionsOrder = it },
            detailTabs = stateHolder.workoutDetailTabs,
            onDetailTabsChange = { stateHolder.workoutDetailTabs = it },
            onResetDetailTabs = { stateHolder.workoutDetailTabs = WorkoutDetailTabConfig.DEFAULT_TABS }
        )
    }

    TuningAccordionSection(
        icon = Icons.AutoMirrored.Filled.ShowChart,
        title = stringResource(R.string.tuning_cat_aftermath),
        subtitle = TuningSubtitleFormatter.formatAftermathSubtitle(
            cfg.elevationXAxisDomain,
            cfg.telemetryXAxisDomain,
            context,
            cfg.elevationSmoothingSigmaMeters
        ),
        isExpanded = expandedSections.contains(TuningSection.AFTERMATH_ANALYSIS.name),
        onToggle = { onToggleSection(TuningSection.AFTERMATH_ANALYSIS) }
    ) {
        AftermathAnalysisSection(
            elevationXAxisDomain = cfg.elevationXAxisDomain,
            onElevationDomainChange = { v -> stateHolder.updateConfig { it.copy(elevationXAxisDomain = v) } },
            telemetryXAxisDomain = cfg.telemetryXAxisDomain,
            onTelemetryDomainChange = { v -> stateHolder.updateConfig { it.copy(telemetryXAxisDomain = v) } },
            paceCeilingMinKm = cfg.paceCeilingMinKm,
            onPaceCeilingChange = { v -> stateHolder.updateConfig { it.copy(paceCeilingMinKm = v) } },
            elevationSmoothingSigmaMeters = cfg.elevationSmoothingSigmaMeters,
            onElevationSmoothingSigmaChange = { v ->
                stateHolder.updateConfig { it.copy(elevationSmoothingSigmaMeters = v) }
            }
        )
    }
}

@Composable
private fun PhysiologyAndRunningAccordions(
    context: Context,
    stateHolder: AdvancedTuningStateHolder,
    expandedSections: Set<String>,
    onToggleSection: (TuningSection) -> Unit
) {
    PhysiologyModelsAccordion(context, stateHolder, expandedSections, onToggleSection)
    RunningDynamicsAccordion(context, stateHolder, expandedSections, onToggleSection)
}

@Composable
private fun PhysiologyModelsAccordion(
    context: Context,
    stateHolder: AdvancedTuningStateHolder,
    expandedSections: Set<String>,
    onToggleSection: (TuningSection) -> Unit
) {
    val cfg = stateHolder.draftConfig
    TuningAccordionSection(
        icon = Icons.Default.MonitorHeart,
        title = stringResource(R.string.tuning_cat_physiology_models),
        subtitle = TuningSubtitleFormatter.formatPhysiologyModelsSubtitle(
            cfg.enableCogganPowerMetrics,
            cfg.enablePmcModel,
            cfg.enableAerobicEfficiencyModel,
            cfg.enableCriticalPowerModel,
            cfg.enableCardioPowerDynamics,
            context
        ),
        isExpanded = expandedSections.contains(TuningSection.PHYSIOLOGY_MODELS.name),
        onToggle = { onToggleSection(TuningSection.PHYSIOLOGY_MODELS) }
    ) {
        PhysiologyModelsSection(
            enableCogganPowerMetrics = cfg.enableCogganPowerMetrics,
            onEnableCogganPowerMetricsChange = { v ->
                stateHolder.updateConfig { it.copy(enableCogganPowerMetrics = v) }
            },
            showCogganPowerInWorkoutSummary = cfg.showCogganPowerInWorkoutSummary,
            onShowCogganPowerInWorkoutSummaryChange = { v ->
                stateHolder.updateConfig { it.copy(showCogganPowerInWorkoutSummary = v) }
            },
            enablePmcModel = cfg.enablePmcModel,
            onEnablePmcModelChange = { v -> stateHolder.updateConfig { it.copy(enablePmcModel = v) } },
            enableAerobicEfficiencyModel = cfg.enableAerobicEfficiencyModel,
            onEnableAerobicEfficiencyModelChange = { v ->
                stateHolder.updateConfig { it.copy(enableAerobicEfficiencyModel = v) }
            },
            showAerobicEfficiencyInWorkoutSummary = cfg.showAerobicEfficiencyInWorkoutSummary,
            onShowAerobicEfficiencyInWorkoutSummaryChange = { v ->
                stateHolder.updateConfig { it.copy(showAerobicEfficiencyInWorkoutSummary = v) }
            },
            enableCriticalPowerModel = cfg.enableCriticalPowerModel,
            onEnableCriticalPowerModelChange = { v ->
                stateHolder.updateConfig { it.copy(enableCriticalPowerModel = v) }
            },
            showCriticalPowerInWorkoutSummary = cfg.showCriticalPowerInWorkoutSummary,
            onShowCriticalPowerInWorkoutSummaryChange = { v ->
                stateHolder.updateConfig { it.copy(showCriticalPowerInWorkoutSummary = v) }
            },
            enableCardioPowerDynamics = cfg.enableCardioPowerDynamics,
            onEnableCardioPowerDynamicsChange = { v ->
                stateHolder.updateConfig { it.copy(enableCardioPowerDynamics = v) }
            },
            showCardioPowerInWorkoutSummary = cfg.showCardioPowerInWorkoutSummary,
            onShowCardioPowerInWorkoutSummaryChange = { v ->
                stateHolder.updateConfig { it.copy(showCardioPowerInWorkoutSummary = v) }
            },
            showRpeAndFeel = stateHolder.workoutCardPrefs.showRpeAndFeel,
            onShowRpeAndFeelChange = { v ->
                stateHolder.workoutCardPrefs = stateHolder.workoutCardPrefs.copy(showRpeAndFeel = v)
            }
        )
    }
}

@Composable
private fun RunningDynamicsAccordion(
    context: Context,
    stateHolder: AdvancedTuningStateHolder,
    expandedSections: Set<String>,
    onToggleSection: (TuningSection) -> Unit
) {
    val cfg = stateHolder.draftConfig
    TuningAccordionSection(
        icon = Icons.AutoMirrored.Filled.DirectionsRun,
        title = stringResource(R.string.tuning_cat_running_dynamics),
        subtitle = TuningSubtitleFormatter.formatRunningDynamicsSubtitle(
            showStepLength = cfg.showStepLength,
            showVerticalOscillation = cfg.showVerticalOscillation,
            showGroundContactTime = cfg.showGroundContactTime,
            showVerticalRatio = cfg.showVerticalRatio,
            showGroundContactBalance = cfg.showGroundContactBalance,
            context = context
        ),
        isExpanded = expandedSections.contains(TuningSection.RUNNING_DYNAMICS.name),
        onToggle = { onToggleSection(TuningSection.RUNNING_DYNAMICS) },
        modifier = Modifier.testTag("tuning_section_running_dynamics")
    ) {
        RunningDynamicsSection(
            showStepLength = cfg.showStepLength,
            onShowStepLengthChange = { v -> stateHolder.updateConfig { it.copy(showStepLength = v) } },
            showVerticalOscillation = cfg.showVerticalOscillation,
            onShowVerticalOscillationChange = { v ->
                stateHolder.updateConfig { it.copy(showVerticalOscillation = v) }
            },
            showGroundContactTime = cfg.showGroundContactTime,
            onShowGroundContactTimeChange = { v -> stateHolder.updateConfig { it.copy(showGroundContactTime = v) } },
            showVerticalRatio = cfg.showVerticalRatio,
            onShowVerticalRatioChange = { v -> stateHolder.updateConfig { it.copy(showVerticalRatio = v) } },
            showGroundContactBalance = cfg.showGroundContactBalance,
            onShowGroundContactBalanceChange = { v ->
                stateHolder.updateConfig { it.copy(showGroundContactBalance = v) }
            }
        )
    }
}

@Composable
private fun MorningCheckAndClusteringAccordions(
    context: Context,
    stateHolder: AdvancedTuningStateHolder,
    expandedSections: Set<String>,
    onToggleSection: (TuningSection) -> Unit
) {
    MorningCheckAccordion(context, stateHolder, expandedSections, onToggleSection)
    RouteClusteringAccordion(context, stateHolder, expandedSections, onToggleSection)
}

@Composable
private fun MorningCheckAccordion(
    context: Context,
    stateHolder: AdvancedTuningStateHolder,
    expandedSections: Set<String>,
    onToggleSection: (TuningSection) -> Unit
) {
    val cfg = stateHolder.draftConfig
    TuningAccordionSection(
        icon = Icons.Default.WbSunny,
        title = stringResource(R.string.tuning_cat_morning_check),
        subtitle = TuningSubtitleFormatter.formatMorningCheckSubtitle(
            enableMorningSleepAndWellness = cfg.enableMorningSleepAndWellness,
            showMorningCheckOnStartScreen = cfg.showMorningCheckOnStartScreen,
            morningCheckCutoffHour = cfg.morningCheckCutoffHour,
            context = context
        ),
        isExpanded = expandedSections.contains(TuningSection.MORNING_CHECK.name),
        onToggle = { onToggleSection(TuningSection.MORNING_CHECK) }
    ) {
        MorningCheckSection(
            enableMorningSleepAndWellness = cfg.enableMorningSleepAndWellness,
            onEnableMorningSleepAndWellnessChange = { v ->
                stateHolder.updateConfig { it.copy(enableMorningSleepAndWellness = v) }
            },
            enableSleepDurationAndQuality = cfg.enableSleepDurationAndQuality,
            onEnableSleepDurationAndQualityChange = { v ->
                stateHolder.updateConfig { it.copy(enableSleepDurationAndQuality = v) }
            },
            sleepInputMode = cfg.sleepInputMode,
            onSleepInputModeChange = { v -> stateHolder.updateConfig { it.copy(sleepInputMode = v) } },
            enableMorningEnergy = cfg.enableMorningEnergy,
            onEnableMorningEnergyChange = { v -> stateHolder.updateConfig { it.copy(enableMorningEnergy = v) } },
            enableMuscleSoreness = cfg.enableMuscleSoreness,
            onEnableMuscleSorenessChange = { v -> stateHolder.updateConfig { it.copy(enableMuscleSoreness = v) } },
            enableContextTags = cfg.enableContextTags,
            onEnableContextTagsChange = { v -> stateHolder.updateConfig { it.copy(enableContextTags = v) } },
            showMorningCheckOnStartScreen = cfg.showMorningCheckOnStartScreen,
            onShowMorningCheckOnStartScreenChange = { v ->
                stateHolder.updateConfig { it.copy(showMorningCheckOnStartScreen = v) }
            },
            morningCheckCutoffHour = cfg.morningCheckCutoffHour,
            onMorningCheckCutoffHourChange = { v ->
                stateHolder.updateConfig { it.copy(morningCheckCutoffHour = v) }
            }
        )
    }
}

@Composable
private fun RouteClusteringAccordion(
    context: Context,
    stateHolder: AdvancedTuningStateHolder,
    expandedSections: Set<String>,
    onToggleSection: (TuningSection) -> Unit
) {
    val cfg = stateHolder.draftConfig
    val isImperial = TrainingApplication.getUnit() == MyUnits.IMPERIAL
    TuningAccordionSection(
        icon = Icons.Default.Hub,
        title = stringResource(R.string.tuning_cat_route_clustering),
        subtitle = TuningSubtitleFormatter.appendKnownLocationsMinStartsSubtitle(
            base = TuningSubtitleFormatter.formatClusterTuningSubtitle(
                cfg.clusterTolEndpoints,
                cfg.clusterTolApex,
                cfg.clusterTolDistance,
                cfg.clusterTolAltitudePos,
                cfg.clusterUseSportType,
                cfg.clusterUseAltitudePos,
                isImperial,
                context
            ),
            minStarts = cfg.knownLocationsMinStarts,
            context = context
        ),
        isExpanded = expandedSections.contains(TuningSection.ROUTE_CLUSTERING.name),
        onToggle = { onToggleSection(TuningSection.ROUTE_CLUSTERING) }
    ) {
        ClusterTuningSection(
            endpointTolerance = cfg.clusterTolEndpoints,
            onEndpointToleranceChange = { v -> stateHolder.updateConfig { it.copy(clusterTolEndpoints = v) } },
            apexTolerance = cfg.clusterTolApex,
            onApexToleranceChange = { v -> stateHolder.updateConfig { it.copy(clusterTolApex = v) } },
            distanceTolerance = cfg.clusterTolDistance,
            onDistanceToleranceChange = { v -> stateHolder.updateConfig { it.copy(clusterTolDistance = v) } },
            altitudePositionTolerance = cfg.clusterTolAltitudePos,
            onAltitudePositionToleranceChange = { v ->
                stateHolder.updateConfig { it.copy(clusterTolAltitudePos = v) }
            },
            useSportTypeForClustering = cfg.clusterUseSportType,
            onUseSportTypeChange = { v -> stateHolder.updateConfig { it.copy(clusterUseSportType = v) } },
            useAltitudePosForClustering = cfg.clusterUseAltitudePos,
            onUseAltitudePosChange = { v -> stateHolder.updateConfig { it.copy(clusterUseAltitudePos = v) } },
            clusterScoreThreshold = cfg.clusterScoreThreshold,
            onClusterScoreThresholdChange = { v -> stateHolder.updateConfig { it.copy(clusterScoreThreshold = v) } },
            askOnNewClusterDuringImport = cfg.askOnNewClusterDuringImport,
            onAskOnNewClusterDuringImportChange = { v ->
                stateHolder.updateConfig { it.copy(askOnNewClusterDuringImport = v) }
            },
            knownLocationsMinStarts = cfg.knownLocationsMinStarts,
            onKnownLocationsMinStartsChange = { v ->
                stateHolder.updateConfig { it.copy(knownLocationsMinStarts = v) }
            }
        )
    }
}
