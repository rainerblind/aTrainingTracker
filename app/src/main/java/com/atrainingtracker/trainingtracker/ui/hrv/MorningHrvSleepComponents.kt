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

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.ui.common.safePrimaryLocale
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import java.util.Locale

private enum class SleepTimePickerTarget {
    BEDTIME,
    WAKE
}

/**
 * Shared localized formatter for persisted Morning Check sleep duration and optional
 * bedtime–wake-up range summaries (`REQ-HRV-055.4`).
 */
object SleepSummaryFormatter {

    /**
     * Formats [entry]'s sleep duration and optional bedtime–wake-up range (e.g.
     * `"Sleep: 7h 30m (23:05 – 06:35)"`), or returns `null` when no sleep duration is recorded.
     */
    fun formatSleepSummary(
        entry: HrvReadinessEntry,
        context: Context,
        locale: Locale = Locale.getDefault()
    ): String? {
        val durationMin = entry.sleepDurationMin ?: return null
        val durationText = SleepScheduleMath.formatDuration(durationMin, locale)
        val bedMin = entry.sleepBedtimeMin
        val wakeMin = entry.sleepWakeMin
        return if (bedMin != null && wakeMin != null) {
            context.getString(
                R.string.morning_hrv_sleep_summary_with_range,
                durationText,
                SleepScheduleMath.formatTimeHHMM(bedMin, locale),
                SleepScheduleMath.formatTimeHHMM(wakeMin, locale)
            )
        } else {
            context.getString(R.string.morning_hrv_sleep_summary_duration_only, durationText)
        }
    }
}

/**
 * Compact summary row rendering recorded sleep duration and optional bedtime–wake-up range
 * (`23:05 – 06:35`) in Morning Check results and Athlete Profile HRV history (`REQ-HRV-055.4`).
 */
@Composable
fun HrvSleepSummaryRow(
    entry: HrvReadinessEntry,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.safePrimaryLocale()
    val summary = SleepSummaryFormatter.formatSleepSummary(entry, context, locale) ?: return

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
    ) {
        Icon(
            imageVector = Icons.Default.Bedtime,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = summary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Interactive Bedtime & Wake-up sleep input section with `-5m` / `[ HH:MM ]` / `+5m` steppers,
 * live calculated duration header, and tap-to-open Material 3 [TimePicker] hosted in
 * [AppModalBottomSheet] (`REQ-HRV-055.5`, `design_guidelines.md §5.3/§5.8`).
 */
@Composable
internal fun SleepBedtimeWakeInputSection(
    bedtimeMinutes: Int,
    wakeMinutes: Int,
    durationMinutes: Int,
    onBedtimeChange: (Int) -> Unit,
    onWakeChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var activePickerTarget by remember { mutableStateOf<SleepTimePickerTarget?>(null) }
    val locale = LocalConfiguration.current.safePrimaryLocale()
    val durationText = SleepScheduleMath.formatDuration(durationMinutes, locale)

    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("morning_hrv_sleep_bedtime_wake_section")
    ) {
        Text(
            text = stringResource(R.string.morning_hrv_sleep_duration_label, durationText),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.testTag("morning_hrv_sleep_duration_header")
        )

        SleepTimeStepperRow(
            label = stringResource(R.string.morning_hrv_sleep_bedtime_label),
            icon = Icons.Default.Bedtime,
            timeMinutes = bedtimeMinutes,
            locale = locale,
            tagPrefix = "bedtime",
            onStep = { delta -> onBedtimeChange(SleepScheduleMath.stepMinutes(bedtimeMinutes, delta)) },
            onOpenPicker = { activePickerTarget = SleepTimePickerTarget.BEDTIME }
        )

        SleepTimeStepperRow(
            label = stringResource(R.string.morning_hrv_sleep_wakeup_label),
            icon = Icons.Default.WbSunny,
            timeMinutes = wakeMinutes,
            locale = locale,
            tagPrefix = "wakeup",
            onStep = { delta -> onWakeChange(SleepScheduleMath.stepMinutes(wakeMinutes, delta)) },
            onOpenPicker = { activePickerTarget = SleepTimePickerTarget.WAKE }
        )
    }

    val target = activePickerTarget
    if (target != null) {
        SleepTimePickerOverlay(
            target = target,
            bedtimeMinutes = bedtimeMinutes,
            wakeMinutes = wakeMinutes,
            onBedtimeChange = onBedtimeChange,
            onWakeChange = onWakeChange,
            onDismiss = { activePickerTarget = null }
        )
    }
}

@Composable
private fun SleepTimePickerOverlay(
    target: SleepTimePickerTarget,
    bedtimeMinutes: Int,
    wakeMinutes: Int,
    onBedtimeChange: (Int) -> Unit,
    onWakeChange: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val isBedtime = target == SleepTimePickerTarget.BEDTIME
    SleepTimePickerBottomSheet(
        title = stringResource(
            if (isBedtime) R.string.morning_hrv_sleep_picker_bedtime_title
            else R.string.morning_hrv_sleep_picker_wakeup_title
        ),
        icon = if (isBedtime) Icons.Default.Bedtime else Icons.Default.WbSunny,
        initialMinutes = if (isBedtime) bedtimeMinutes else wakeMinutes,
        onDismiss = onDismiss,
        onConfirm = { pickedMinutes ->
            if (isBedtime) onBedtimeChange(pickedMinutes) else onWakeChange(pickedMinutes)
            onDismiss()
        }
    )
}

@Composable
private fun SleepTimeStepperRow(
    label: String,
    icon: ImageVector,
    timeMinutes: Int,
    locale: Locale,
    tagPrefix: String,
    onStep: (Int) -> Unit,
    onOpenPicker: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SleepStepButton(
                label = stringResource(R.string.morning_hrv_sleep_step_minus_5m),
                tag = "morning_hrv_sleep_${tagPrefix}_minus",
                onClick = { onStep(-SleepScheduleMath.STEP_MINUTES) }
            )
            FilledTonalButton(
                onClick = onOpenPicker,
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("morning_hrv_sleep_${tagPrefix}_time")
            ) {
                Text(
                    text = SleepScheduleMath.formatTimeHHMM(timeMinutes, locale),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
            SleepStepButton(
                label = stringResource(R.string.morning_hrv_sleep_step_plus_5m),
                tag = "morning_hrv_sleep_${tagPrefix}_plus",
                onClick = { onStep(SleepScheduleMath.STEP_MINUTES) }
            )
        }
    }
}

@Composable
private fun SleepStepButton(label: String, tag: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag(tag)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Material 3 [TimePicker] hosted inside [AppModalBottomSheet] for exact-minute bedtime/wake-up
 * selection (`REQ-HRV-055.5`, `design_guidelines.md §5.3/§5.8`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SleepTimePickerBottomSheet(
    title: String,
    icon: ImageVector,
    initialMinutes: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    val context = LocalContext.current
    val normalized = SleepScheduleMath.normalizeMinutes(initialMinutes)
    val pickerState = rememberTimePickerState(
        initialHour = normalized / SleepScheduleMath.MINUTES_PER_HOUR,
        initialMinute = normalized % SleepScheduleMath.MINUTES_PER_HOUR,
        is24Hour = DateFormat.is24HourFormat(context)
    )

    AppModalBottomSheet(
        title = title,
        icon = icon,
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("morning_hrv_sleep_time_picker_sheet"),
        actions = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("morning_hrv_sleep_time_picker_cancel")
            ) {
                Text(
                    text = stringResource(R.string.cancel),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Button(
                onClick = {
                    val picked = pickerState.hour * SleepScheduleMath.MINUTES_PER_HOUR + pickerState.minute
                    onConfirm(SleepScheduleMath.normalizeMinutes(picked))
                },
                modifier = Modifier.testTag("morning_hrv_sleep_time_picker_confirm")
            ) {
                Text(
                    text = stringResource(R.string.save),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            TimePicker(
                state = pickerState,
                modifier = Modifier.testTag("morning_hrv_sleep_time_picker")
            )
        }
    }
}

