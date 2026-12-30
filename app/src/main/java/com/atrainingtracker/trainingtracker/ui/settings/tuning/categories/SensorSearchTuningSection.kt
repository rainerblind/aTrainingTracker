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

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.settings.SensorSearchSettings
import com.atrainingtracker.trainingtracker.ui.settings.tuning.TuningSegmentedButtonRow
import com.atrainingtracker.trainingtracker.ui.settings.tuning.TuningSliderItem
import com.atrainingtracker.trainingtracker.ui.settings.tuning.TuningToggleItem
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import kotlin.math.roundToInt

private const val SEARCH_TRIES_MIN = 1f
private const val SEARCH_TRIES_MAX = 5f
private const val SEARCH_TRIES_STEPS = 3
private const val BTLE_PERIOD_MIN = 3f
private const val BTLE_PERIOD_MAX = 15f
private const val BTLE_PERIOD_STEPS = 11
private const val RESEARCH_PERIOD_15S = 15
private const val RESEARCH_PERIOD_30S = 30
private const val RESEARCH_PERIOD_60S = 60
private const val RESEARCH_PERIOD_120S = 120

/**
 * SharedPreferences keys matching [TrainingApplication] sensor search preferences (`REQ-SET-159.1`).
 */
internal object SensorSearchPreferenceKeys {
    const val START_SEARCH_WHEN_APP_STARTS = "startSearchWhenAppStarts"
    const val START_SEARCH_WHEN_RESUME_FROM_PAUSED = "startSearchWhenResumeFromPaused"
    const val START_SEARCH_WHEN_USER_CHANGES_SPORT = "startSearchWhenUserChangesSport"
    const val START_SEARCH_WHEN_TRACKING_STARTS = "startSearchWhenTrackingStarts"
    const val SEARCH_ONLY_FOR_SPORT_SPECIFIC_DEVICES = "searchOnlyForSportSpecificDevices"
    const val CHANGE_SPORT_WHEN_DEVICE_GETS_LOST = "changeSportWhenDeviceGetsLost"
}

/**
 * Single source of truth for Sensor Search tuning state & persistence (`ATT-2780`, `REQ-SET-159.1`).
 */
data class SensorSearchPreferences(
    val numberOfSearchTries: Int = DEFAULT_NUMBER_OF_SEARCH_TRIES,
    val btleSearchPeriodSec: Int = DEFAULT_BTLE_SEARCH_PERIOD_SEC,
    val startSearchWhenAppStarts: Boolean = true,
    val startSearchWhenResumeFromPaused: Boolean = true,
    val startSearchWhenUserChangesSport: Boolean = true,
    val startSearchWhenTrackingStarts: Boolean = false,
    val searchOnlyForSportSpecificDevices: Boolean = true,
    val changeSportWhenDeviceGetsLost: Boolean = true,
    val periodicResearchEnabled: Boolean = DEFAULT_PERIODIC_RESEARCH_ENABLED,
    val periodicResearchFinalPeriodSec: Int = DEFAULT_PERIODIC_RESEARCH_FINAL_PERIOD_SEC
) {
    companion object {
        const val DEFAULT_NUMBER_OF_SEARCH_TRIES = 3
        const val DEFAULT_BTLE_SEARCH_PERIOD_SEC = TrainingApplication.DEFAULT_BTLE_SEARCH_PERIOD_SEC
        const val DEFAULT_PERIODIC_RESEARCH_ENABLED = SensorSearchSettings.DEFAULT_PERIODIC_RESEARCH_ENABLED
        const val DEFAULT_PERIODIC_RESEARCH_FINAL_PERIOD_SEC = SensorSearchSettings.DEFAULT_FINAL_PERIOD_SEC

        fun load(context: Context): SensorSearchPreferences {
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)
            return SensorSearchPreferences(
                numberOfSearchTries = prefs.getInt(
                    TrainingApplication.SP_NUMBER_OF_SEARCH_TRIES_INT,
                    DEFAULT_NUMBER_OF_SEARCH_TRIES
                ),
                btleSearchPeriodSec = prefs.getInt(
                    TrainingApplication.SP_BTLE_SEARCH_PERIOD_SEC,
                    DEFAULT_BTLE_SEARCH_PERIOD_SEC
                ).coerceIn(
                    TrainingApplication.MIN_BTLE_SEARCH_PERIOD_SEC,
                    TrainingApplication.MAX_BTLE_SEARCH_PERIOD_SEC
                ),
                startSearchWhenAppStarts = prefs.getBoolean(
                    SensorSearchPreferenceKeys.START_SEARCH_WHEN_APP_STARTS,
                    true
                ),
                startSearchWhenResumeFromPaused = prefs.getBoolean(
                    SensorSearchPreferenceKeys.START_SEARCH_WHEN_RESUME_FROM_PAUSED,
                    true
                ),
                startSearchWhenUserChangesSport = prefs.getBoolean(
                    SensorSearchPreferenceKeys.START_SEARCH_WHEN_USER_CHANGES_SPORT,
                    true
                ),
                startSearchWhenTrackingStarts = prefs.getBoolean(
                    SensorSearchPreferenceKeys.START_SEARCH_WHEN_TRACKING_STARTS,
                    false
                ),
                searchOnlyForSportSpecificDevices = prefs.getBoolean(
                    SensorSearchPreferenceKeys.SEARCH_ONLY_FOR_SPORT_SPECIFIC_DEVICES,
                    true
                ),
                changeSportWhenDeviceGetsLost = prefs.getBoolean(
                    SensorSearchPreferenceKeys.CHANGE_SPORT_WHEN_DEVICE_GETS_LOST,
                    true
                ),
                periodicResearchEnabled = SensorSearchSettings.isPeriodicResearchEnabled(context),
                periodicResearchFinalPeriodSec = SensorSearchSettings.getPeriodicResearchFinalPeriodSec(context)
            )
        }

        fun save(context: Context, prefs: SensorSearchPreferences) {
            PreferenceManager.getDefaultSharedPreferences(context)
                .edit()
                .putInt(TrainingApplication.SP_NUMBER_OF_SEARCH_TRIES_INT, prefs.numberOfSearchTries)
                .putInt(TrainingApplication.SP_BTLE_SEARCH_PERIOD_SEC, prefs.btleSearchPeriodSec)
                .putBoolean(
                    SensorSearchPreferenceKeys.START_SEARCH_WHEN_APP_STARTS,
                    prefs.startSearchWhenAppStarts
                )
                .putBoolean(
                    SensorSearchPreferenceKeys.START_SEARCH_WHEN_RESUME_FROM_PAUSED,
                    prefs.startSearchWhenResumeFromPaused
                )
                .putBoolean(
                    SensorSearchPreferenceKeys.START_SEARCH_WHEN_USER_CHANGES_SPORT,
                    prefs.startSearchWhenUserChangesSport
                )
                .putBoolean(
                    SensorSearchPreferenceKeys.START_SEARCH_WHEN_TRACKING_STARTS,
                    prefs.startSearchWhenTrackingStarts
                )
                .putBoolean(
                    SensorSearchPreferenceKeys.SEARCH_ONLY_FOR_SPORT_SPECIFIC_DEVICES,
                    prefs.searchOnlyForSportSpecificDevices
                )
                .putBoolean(
                    SensorSearchPreferenceKeys.CHANGE_SPORT_WHEN_DEVICE_GETS_LOST,
                    prefs.changeSportWhenDeviceGetsLost
                )
                .putBoolean(SensorSearchSettings.SP_PERIODIC_RESEARCH_ENABLED, prefs.periodicResearchEnabled)
                .putInt(
                    SensorSearchSettings.SP_PERIODIC_RESEARCH_FINAL_PERIOD_SEC,
                    SensorSearchSettings.normalizeFinalPeriodSec(prefs.periodicResearchFinalPeriodSec)
                )
                .apply()
        }

        fun reset(context: Context) {
            save(context, SensorSearchPreferences())
        }
    }
}

/**
 * Sensor Search & Behavior tuning category composable (`REQ-UI-314`, `REQ-UI-353`, `REQ-SET-159.1`).
 * Shared across `AdvancedTuningScreen` and `SearchSettingsDialog` so all 10 sensor-search controls
 * have a single UI and persistence source of truth.
 */
@Composable
fun SensorSearchTuningSection(
    prefs: SensorSearchPreferences,
    onPrefsChange: (SensorSearchPreferences) -> Unit,
    showAntMissingAdapterWarnings: Boolean = true,
    onShowAntMissingAdapterWarningsChange: (Boolean) -> Unit = {},
    showAntMissingAdapterWarningsToggle: Boolean = true,
    periodicResearchToggleTestTag: String = "tuning_periodic_research_toggle",
    periodicResearchPeriodTestTagProvider: ((Int) -> String)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SensorSearchSlidersSubsection(
            numberOfSearchTries = prefs.numberOfSearchTries,
            onNumberOfSearchTriesChange = { onPrefsChange(prefs.copy(numberOfSearchTries = it)) },
            btleSearchPeriodSec = prefs.btleSearchPeriodSec,
            onBtleSearchPeriodSecChange = { onPrefsChange(prefs.copy(btleSearchPeriodSec = it)) }
        )

        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

        SensorSearchTriggersSubsection(
            startSearchWhenAppStarts = prefs.startSearchWhenAppStarts,
            onStartSearchWhenAppStartsChange = { onPrefsChange(prefs.copy(startSearchWhenAppStarts = it)) },
            startSearchWhenResumeFromPaused = prefs.startSearchWhenResumeFromPaused,
            onStartSearchWhenResumeFromPausedChange = {
                onPrefsChange(prefs.copy(startSearchWhenResumeFromPaused = it))
            },
            startSearchWhenUserChangesSport = prefs.startSearchWhenUserChangesSport,
            onStartSearchWhenUserChangesSportChange = {
                onPrefsChange(prefs.copy(startSearchWhenUserChangesSport = it))
            },
            startSearchWhenTrackingStarts = prefs.startSearchWhenTrackingStarts,
            onStartSearchWhenTrackingStartsChange = { onPrefsChange(prefs.copy(startSearchWhenTrackingStarts = it)) }
        )

        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

        SensorSearchBehaviorSubsection(
            searchOnlyForSportSpecificDevices = prefs.searchOnlyForSportSpecificDevices,
            onSearchOnlyForSportSpecificDevicesChange = {
                onPrefsChange(prefs.copy(searchOnlyForSportSpecificDevices = it))
            },
            changeSportWhenDeviceGetsLost = prefs.changeSportWhenDeviceGetsLost,
            onChangeSportWhenDeviceGetsLostChange = { onPrefsChange(prefs.copy(changeSportWhenDeviceGetsLost = it)) },
            showAntMissingAdapterWarningsToggle = showAntMissingAdapterWarningsToggle,
            showAntMissingAdapterWarnings = showAntMissingAdapterWarnings,
            onShowAntMissingAdapterWarningsChange = onShowAntMissingAdapterWarningsChange,
            periodicResearchEnabled = prefs.periodicResearchEnabled,
            onPeriodicResearchEnabledChange = { onPrefsChange(prefs.copy(periodicResearchEnabled = it)) },
            periodicResearchFinalPeriodSec = prefs.periodicResearchFinalPeriodSec,
            onPeriodicResearchFinalPeriodSecChange = {
                onPrefsChange(prefs.copy(periodicResearchFinalPeriodSec = it))
            },
            periodicResearchToggleTestTag = periodicResearchToggleTestTag,
            periodicResearchPeriodTestTagProvider = periodicResearchPeriodTestTagProvider
        )
    }
}

@Suppress("LongParameterList")
@Composable
fun SensorSearchTuningSection(
    numberOfSearchTries: Int,
    onNumberOfSearchTriesChange: (Int) -> Unit,
    btleSearchPeriodSec: Int = SensorSearchPreferences.DEFAULT_BTLE_SEARCH_PERIOD_SEC,
    onBtleSearchPeriodSecChange: (Int) -> Unit = {},
    startSearchWhenAppStarts: Boolean,
    onStartSearchWhenAppStartsChange: (Boolean) -> Unit,
    startSearchWhenResumeFromPaused: Boolean,
    onStartSearchWhenResumeFromPausedChange: (Boolean) -> Unit,
    startSearchWhenUserChangesSport: Boolean,
    onStartSearchWhenUserChangesSportChange: (Boolean) -> Unit,
    startSearchWhenTrackingStarts: Boolean,
    onStartSearchWhenTrackingStartsChange: (Boolean) -> Unit,
    searchOnlyForSportSpecificDevices: Boolean,
    onSearchOnlyForSportSpecificDevicesChange: (Boolean) -> Unit,
    changeSportWhenDeviceGetsLost: Boolean,
    onChangeSportWhenDeviceGetsLostChange: (Boolean) -> Unit,
    periodicResearchEnabled: Boolean = SensorSearchPreferences.DEFAULT_PERIODIC_RESEARCH_ENABLED,
    onPeriodicResearchEnabledChange: (Boolean) -> Unit = {},
    periodicResearchFinalPeriodSec: Int = SensorSearchPreferences.DEFAULT_PERIODIC_RESEARCH_FINAL_PERIOD_SEC,
    onPeriodicResearchFinalPeriodSecChange: (Int) -> Unit = {},
    showAntMissingAdapterWarnings: Boolean = true,
    onShowAntMissingAdapterWarningsChange: (Boolean) -> Unit = {}
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SensorSearchSlidersSubsection(
            numberOfSearchTries = numberOfSearchTries,
            onNumberOfSearchTriesChange = onNumberOfSearchTriesChange,
            btleSearchPeriodSec = btleSearchPeriodSec,
            onBtleSearchPeriodSecChange = onBtleSearchPeriodSecChange
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
        SensorSearchTriggersSubsection(
            startSearchWhenAppStarts = startSearchWhenAppStarts,
            onStartSearchWhenAppStartsChange = onStartSearchWhenAppStartsChange,
            startSearchWhenResumeFromPaused = startSearchWhenResumeFromPaused,
            onStartSearchWhenResumeFromPausedChange = onStartSearchWhenResumeFromPausedChange,
            startSearchWhenUserChangesSport = startSearchWhenUserChangesSport,
            onStartSearchWhenUserChangesSportChange = onStartSearchWhenUserChangesSportChange,
            startSearchWhenTrackingStarts = startSearchWhenTrackingStarts,
            onStartSearchWhenTrackingStartsChange = onStartSearchWhenTrackingStartsChange
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
        SensorSearchBehaviorSubsection(
            searchOnlyForSportSpecificDevices = searchOnlyForSportSpecificDevices,
            onSearchOnlyForSportSpecificDevicesChange = onSearchOnlyForSportSpecificDevicesChange,
            changeSportWhenDeviceGetsLost = changeSportWhenDeviceGetsLost,
            onChangeSportWhenDeviceGetsLostChange = onChangeSportWhenDeviceGetsLostChange,
            showAntMissingAdapterWarningsToggle = true,
            showAntMissingAdapterWarnings = showAntMissingAdapterWarnings,
            onShowAntMissingAdapterWarningsChange = onShowAntMissingAdapterWarningsChange,
            periodicResearchEnabled = periodicResearchEnabled,
            onPeriodicResearchEnabledChange = onPeriodicResearchEnabledChange,
            periodicResearchFinalPeriodSec = periodicResearchFinalPeriodSec,
            onPeriodicResearchFinalPeriodSecChange = onPeriodicResearchFinalPeriodSecChange,
            periodicResearchToggleTestTag = "tuning_periodic_research_toggle",
            periodicResearchPeriodTestTagProvider = null
        )
    }
}

@Composable
private fun SensorSearchSlidersSubsection(
    numberOfSearchTries: Int,
    onNumberOfSearchTriesChange: (Int) -> Unit,
    btleSearchPeriodSec: Int,
    onBtleSearchPeriodSecChange: (Int) -> Unit
) {
    TuningSliderItem(
        title = stringResource(R.string.prefsNumberOfSearchTriesTitle),
        valueText = numberOfSearchTries.toString(),
        helperText = "",
        defaultText = stringResource(
            R.string.tuning_default_format,
            SensorSearchPreferences.DEFAULT_NUMBER_OF_SEARCH_TRIES.toString()
        ),
        value = numberOfSearchTries.toFloat(),
        onValueChange = { onNumberOfSearchTriesChange(it.roundToInt()) },
        valueRange = SEARCH_TRIES_MIN..SEARCH_TRIES_MAX,
        steps = SEARCH_TRIES_STEPS
    )

    TuningSliderItem(
        title = stringResource(R.string.prefs_btle_search_period_title),
        valueText = stringResource(R.string.tuning_seconds_value_format, btleSearchPeriodSec),
        helperText = stringResource(R.string.prefs_btle_search_period_summary),
        defaultText = stringResource(
            R.string.tuning_default_format,
            stringResource(
                R.string.tuning_seconds_value_format,
                SensorSearchPreferences.DEFAULT_BTLE_SEARCH_PERIOD_SEC
            )
        ),
        value = btleSearchPeriodSec.toFloat(),
        onValueChange = { onBtleSearchPeriodSecChange(it.roundToInt()) },
        valueRange = BTLE_PERIOD_MIN..BTLE_PERIOD_MAX,
        steps = BTLE_PERIOD_STEPS
    )
}

@Composable
private fun SensorSearchTriggersSubsection(
    startSearchWhenAppStarts: Boolean,
    onStartSearchWhenAppStartsChange: (Boolean) -> Unit,
    startSearchWhenResumeFromPaused: Boolean,
    onStartSearchWhenResumeFromPausedChange: (Boolean) -> Unit,
    startSearchWhenUserChangesSport: Boolean,
    onStartSearchWhenUserChangesSportChange: (Boolean) -> Unit,
    startSearchWhenTrackingStarts: Boolean,
    onStartSearchWhenTrackingStartsChange: (Boolean) -> Unit
) {
    Text(
        text = stringResource(R.string.prefStartSearchTitle),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary
    )
    TuningToggleItem(
        title = stringResource(R.string.prefsStartSearchWhenAppStartsTitle),
        isChecked = startSearchWhenAppStarts,
        onCheckedChange = onStartSearchWhenAppStartsChange
    )
    TuningToggleItem(
        title = stringResource(R.string.prefsStartSearchWhenResumeFromPausedTitle),
        isChecked = startSearchWhenResumeFromPaused,
        onCheckedChange = onStartSearchWhenResumeFromPausedChange
    )
    TuningToggleItem(
        title = stringResource(R.string.prefsStartSearchWhenUserChangesSportTitle),
        isChecked = startSearchWhenUserChangesSport,
        onCheckedChange = onStartSearchWhenUserChangesSportChange
    )
    TuningToggleItem(
        title = stringResource(R.string.prefsStartSearchWhenTrackingStartsTitle),
        isChecked = startSearchWhenTrackingStarts,
        onCheckedChange = onStartSearchWhenTrackingStartsChange
    )
}

@Suppress("LongParameterList")
@Composable
private fun SensorSearchBehaviorSubsection(
    searchOnlyForSportSpecificDevices: Boolean,
    onSearchOnlyForSportSpecificDevicesChange: (Boolean) -> Unit,
    changeSportWhenDeviceGetsLost: Boolean,
    onChangeSportWhenDeviceGetsLostChange: (Boolean) -> Unit,
    showAntMissingAdapterWarningsToggle: Boolean,
    showAntMissingAdapterWarnings: Boolean,
    onShowAntMissingAdapterWarningsChange: (Boolean) -> Unit,
    periodicResearchEnabled: Boolean,
    onPeriodicResearchEnabledChange: (Boolean) -> Unit,
    periodicResearchFinalPeriodSec: Int,
    onPeriodicResearchFinalPeriodSecChange: (Int) -> Unit,
    periodicResearchToggleTestTag: String,
    periodicResearchPeriodTestTagProvider: ((Int) -> String)?
) {
    Text(
        text = stringResource(R.string.prefs_search_behavior_title),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary
    )
    TuningToggleItem(
        title = stringResource(R.string.prefsSearchOnlyForSportSpecificDevicesTitle),
        isChecked = searchOnlyForSportSpecificDevices,
        onCheckedChange = onSearchOnlyForSportSpecificDevicesChange,
        summary = stringResource(R.string.prefsSearchOnlyForSportSpecificDevicesSummary)
    )
    TuningToggleItem(
        title = stringResource(R.string.prefsChangeSportWhenDeviceGetsLostTitle),
        isChecked = changeSportWhenDeviceGetsLost,
        onCheckedChange = onChangeSportWhenDeviceGetsLostChange,
        summary = stringResource(R.string.prefsChangeSportWhenDeviceGetsLostSummary)
    )
    if (showAntMissingAdapterWarningsToggle) {
        TuningToggleItem(
            title = stringResource(R.string.tuning_show_ant_missing_adapter_warnings_title),
            isChecked = showAntMissingAdapterWarnings,
            onCheckedChange = onShowAntMissingAdapterWarningsChange,
            summary = stringResource(R.string.tuning_show_ant_missing_adapter_warnings_desc)
        )
    }
    TuningToggleItem(
        title = stringResource(R.string.prefs_periodic_research_enabled_title),
        isChecked = periodicResearchEnabled,
        onCheckedChange = onPeriodicResearchEnabledChange,
        summary = stringResource(R.string.prefs_periodic_research_enabled_summary),
        modifier = Modifier.testTag(periodicResearchToggleTestTag)
    )
    TuningSegmentedButtonRow(
        title = stringResource(R.string.prefs_periodic_research_final_period_title),
        options = SensorSearchSettings.FINAL_PERIOD_OPTIONS_SEC,
        selectedOption = periodicResearchFinalPeriodSec,
        onOptionSelected = onPeriodicResearchFinalPeriodSecChange,
        labelProvider = { optionSec -> periodOptionLabel(optionSec) },
        helperText = stringResource(R.string.prefs_periodic_research_final_period_summary),
        enabled = periodicResearchEnabled,
        optionTestTagProvider = periodicResearchPeriodTestTagProvider,
        modifier = Modifier.testTag("tuning_periodic_research_period_row")
    )
}

@Composable
private fun periodOptionLabel(optionSec: Int): String = when (optionSec) {
    RESEARCH_PERIOD_15S -> stringResource(R.string.prefs_research_period_15s)
    RESEARCH_PERIOD_30S -> stringResource(R.string.prefs_research_period_30s)
    RESEARCH_PERIOD_60S -> stringResource(R.string.prefs_research_period_1m)
    RESEARCH_PERIOD_120S -> stringResource(R.string.prefs_research_period_2m)
    else -> stringResource(R.string.prefs_research_period_1m)
}

@Preview(name = "SensorSearchTuningSection - Light", showBackground = true)
@Preview(name = "SensorSearchTuningSection - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun SensorSearchTuningSectionPreview() {
    ATrainingTrackerTheme {
        Surface {
            SensorSearchTuningSection(
                prefs = SensorSearchPreferences(),
                onPrefsChange = {}
            )
        }
    }
}
